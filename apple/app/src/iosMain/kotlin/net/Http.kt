@file:Suppress("unused", "UNUSED_PARAMETER")

package okhttp3

import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import okio.Buffer
import okio.BufferedSink
import okio.BufferedSource
import okio.Source
import okio.Timeout
import okio.buffer
import platform.Foundation.NSCondition
import platform.Foundation.NSData
import platform.Foundation.NSError
import platform.Foundation.NSHTTPURLResponse
import platform.Foundation.NSMutableURLRequest
import platform.Foundation.NSURL
import platform.Foundation.NSURLResponse
import platform.Foundation.NSURLSession
import platform.Foundation.NSURLSessionConfiguration
import platform.Foundation.NSURLSessionDataDelegateProtocol
import platform.Foundation.NSURLSessionDataTask
import platform.Foundation.NSURLSessionResponseAllow
import platform.Foundation.NSURLSessionResponseDisposition
import platform.Foundation.NSURLSessionTask
import platform.Foundation.create
import platform.Foundation.dataTaskWithRequest
import platform.Foundation.setHTTPBody
import platform.Foundation.setHTTPMethod
import platform.Foundation.setValue
import platform.darwin.NSObject

/** As much of this library as Voxify uses, carried out by the network of the system. */
class OkHttpClient private constructor(private val idle: Double, private val whole: Double) {
    class Builder {
        private var idle = 60.0
        private var whole = 600.0
        fun connectTimeout(n: Long, unit: TimeUnit) = this
        fun readTimeout(n: Long, unit: TimeUnit) = apply { idle = unit.toSeconds(n).toDouble() }
        fun callTimeout(n: Long, unit: TimeUnit) = apply { whole = unit.toSeconds(n).toDouble() }
        fun build() = OkHttpClient(idle, whole)
    }
    fun newCall(request: Request) = Call(request, NSURLSessionConfiguration.ephemeralSessionConfiguration.apply { timeoutIntervalForRequest = idle; timeoutIntervalForResource = whole })
}

class MediaType internal constructor(private val text: String) {
    override fun toString() = text
    companion object { fun String.toMediaType() = MediaType(this) }
}

abstract class RequestBody {
    abstract fun contentType(): MediaType?
    open fun contentLength(): Long = -1
    abstract fun writeTo(sink: BufferedSink)
    companion object {
        fun String.toRequestBody(type: MediaType? = null): RequestBody = encodeToByteArray().let { bytes ->
            object : RequestBody() {
                override fun contentType() = type
                override fun contentLength() = bytes.size.toLong()
                override fun writeTo(sink: BufferedSink) { sink.write(bytes) }
            }
        }
    }
}

class FormBody private constructor(private val text: String) : RequestBody() {
    override fun contentType() = MediaType("application/x-www-form-urlencoded")
    override fun writeTo(sink: BufferedSink) { sink.writeUtf8(text) }
    class Builder {
        private val all = ArrayList<String>()
        fun add(key: String, value: String) = apply { all += java.net.URLEncoder.encode(key, "UTF-8") + "=" + java.net.URLEncoder.encode(value, "UTF-8") }
        fun build() = FormBody(all.joinToString("&"))
    }
}

class Address internal constructor(private val text: String) { override fun toString() = text }

class Request private constructor(val url: Address, internal val headers: Map<String, String>, internal val body: RequestBody?) {
    class Builder {
        private var url = ""
        private val headers = LinkedHashMap<String, String>()
        private var body: RequestBody? = null
        fun url(url: String) = apply { if (NSURL.URLWithString(url)?.host == null) throw IllegalArgumentException(url); this.url = url }
        fun header(key: String, value: String) = apply { headers[key] = value }
        fun post(body: RequestBody) = apply { this.body = body }
        fun build() = Request(Address(url), headers, body)
    }
    internal fun at(url: String) = Request(Address(url), headers, body)
}

class ResponseBody internal constructor(private val source: BufferedSource) {
    fun source() = source
    fun string(): String = source.readUtf8()
    fun bytes(): ByteArray = source.readByteArray()
}

class Response internal constructor(val request: Request, val code: Int, private val headers: Map<String, String>, val body: ResponseBody, private val call: Call) : AutoCloseable {
    val isSuccessful get() = code in 200..299
    fun header(name: String): String? = headers[name.lowercase()]
    override fun close() = call.cancel()
}

interface Callback { fun onFailure(call: Call, e: IOException); fun onResponse(call: Call, response: Response) }

class Call internal constructor(private val request: Request, private val config: NSURLSessionConfiguration) {
    private val wake = NSCondition()
    private val parts = ArrayDeque<ByteArray>()
    private var answer: NSHTTPURLResponse? = null
    private var error: String? = null
    private var done = false
    private var task: NSURLSessionDataTask? = null
    private var session: NSURLSession? = null

    private fun <T> locked(block: () -> T): T { wake.lock(); try { return block() } finally { wake.unlock() } }

    private val delegate = object : NSObject(), NSURLSessionDataDelegateProtocol {
        override fun URLSession(session: NSURLSession, dataTask: NSURLSessionDataTask, didReceiveResponse: NSURLResponse, completionHandler: (NSURLSessionResponseDisposition) -> Unit) {
            locked { answer = didReceiveResponse as? NSHTTPURLResponse; wake.broadcast() }
            completionHandler(NSURLSessionResponseAllow)
        }
        override fun URLSession(session: NSURLSession, dataTask: NSURLSessionDataTask, didReceiveData: NSData) {
            val bytes = didReceiveData.toBytes()
            locked { parts.addLast(bytes); wake.broadcast() }
        }
        override fun URLSession(session: NSURLSession, task: NSURLSessionTask, didCompleteWithError: NSError?) = locked { error = didCompleteWithError?.localizedDescription; done = true; wake.broadcast() }
    }

    private fun start() {
        val r = NSMutableURLRequest(uRL = NSURL(string = request.url.toString()))
        request.headers.forEach { (k, v) -> r.setValue(v, forHTTPHeaderField = k) }
        request.body?.let { b ->
            r.setHTTPMethod("POST")
            b.contentType()?.let { r.setValue(it.toString(), forHTTPHeaderField = "Content-Type") }
            r.setHTTPBody(Buffer().also(b::writeTo).readByteArray().toData())
        }
        val s = NSURLSession.sessionWithConfiguration(config, delegate, null)
        session = s
        task = s.dataTaskWithRequest(r).also { it.resume() }
    }

    fun cancel() { task?.cancel(); session?.finishTasksAndInvalidate(); locked { if (!done) { error = "Stopped"; done = true }; wake.broadcast() } }

    fun execute(): Response {
        start()
        val got = locked { while (answer == null && !done) wake.wait(); answer } ?: throw IOException(error ?: "No answer").also { session?.finishTasksAndInvalidate() }
        val headers = got.allHeaderFields.entries.associate { (k, v) -> k.toString().lowercase() to v.toString() }
        val body = object : Source {
            private val held = Buffer()
            override fun read(sink: Buffer, byteCount: Long): Long {
                if (held.exhausted()) {
                    val part = locked { while (parts.isEmpty() && !done) wake.wait(); parts.removeFirstOrNull() }
                    if (part == null) { error?.let { throw IOException(it) }; return -1 }
                    held.write(part)
                }
                return held.read(sink, byteCount)
            }
            override fun timeout() = Timeout.NONE
            override fun close() {}
        }.buffer()
        return Response(request.at(got.URL?.absoluteString ?: request.url.toString()), got.statusCode.toInt(), headers, ResponseBody(body), this)
    }

    fun enqueue(callback: Callback) {
        platform.darwin.dispatch_async(platform.darwin.dispatch_get_global_queue(0, 0u)) {
            val r = try { execute() } catch (e: IOException) { callback.onFailure(this, e); return@dispatch_async }
            callback.onResponse(this, r)
        }
    }
}

fun NSData.toBytes(): ByteArray = ByteArray(length.toInt()).also { out -> if (out.isNotEmpty()) out.usePinned { platform.posix.memcpy(it.addressOf(0), bytes, length) } }
fun ByteArray.toData(): NSData = if (isEmpty()) NSData() else usePinned { NSData.create(bytes = it.addressOf(0), length = size.toULong()) }
