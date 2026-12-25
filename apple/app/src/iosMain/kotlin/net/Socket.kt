@file:Suppress("unused", "UNUSED_PARAMETER")

package java.net

import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.sizeOf
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import platform.posix.AF_INET
import platform.posix.POLLIN
import platform.posix.SOCK_STREAM
import platform.posix.accept
import platform.posix.bind
import platform.posix.close
import platform.posix.getsockname
import platform.posix.listen
import platform.posix.poll
import platform.posix.pollfd
import platform.posix.recv
import platform.posix.send
import platform.posix.sockaddr_in
import platform.posix.socket
import platform.posix.socklen_tVar

class SocketTimeoutException : IOException("Nobody came")
class InetAddress private constructor() { companion object { fun getByName(name: String) = InetAddress() } }

private fun ready(fd: Int, ms: Int): Boolean = memScoped { val p = alloc<pollfd>(); p.fd = fd; p.events = POLLIN.convert(); poll(p.ptr, 1u, ms) > 0 }

/** Listens on this device only. */
class ServerSocket(port: Int, backlog: Int, address: InetAddress) : AutoCloseable {
    private val fd = socket(AF_INET, SOCK_STREAM, 0)
    var soTimeout = 0
    val localPort: Int

    init {
        if (fd < 0) throw IOException("No socket")
        localPort = memScoped {
            val a = alloc<sockaddr_in>()
            a.sin_family = AF_INET.convert()
            a.sin_port = 0u
            // 127.0.0.1, in the order of the network.
            a.sin_addr.s_addr = 0x0100007Fu
            val size = alloc<socklen_tVar>().apply { value = sizeOf<sockaddr_in>().convert() }
            if (bind(fd, a.ptr.reinterpret(), size.value) != 0 || listen(fd, backlog) != 0 || getsockname(fd, a.ptr.reinterpret(), size.ptr) != 0) { close(fd); throw IOException("Cannot listen") }
            a.sin_port.toInt().let { (it and 0xFF shl 8) or (it shr 8) }
        }
    }
    fun accept(): Socket { if (!ready(fd, soTimeout)) throw SocketTimeoutException(); val c = accept(fd, null, null); if (c < 0) throw IOException("Lost"); return Socket(c) }
    override fun close() { platform.posix.close(fd) }
}

class Socket internal constructor(private val fd: Int) : AutoCloseable {
    var soTimeout = 0
    fun getInputStream(): InputStream = object : InputStream() {
        override fun read(): Int { val one = ByteArray(1); return if (read(one, 0, 1) < 0) -1 else one[0].toInt() and 0xFF }
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (!ready(fd, soTimeout)) throw SocketTimeoutException()
            val n = b.usePinned { recv(fd, it.addressOf(off), len.convert(), 0).toInt() }
            return if (n <= 0) -1 else n
        }
    }
    fun getOutputStream(): OutputStream = object : OutputStream() {
        override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)
        override fun write(b: ByteArray, off: Int, len: Int) { var at = off; while (at < off + len) { val n = b.usePinned { send(fd, it.addressOf(at), (off + len - at).convert(), 0).toInt() }; if (n <= 0) throw IOException("Lost"); at += n } }
    }
    override fun close() { platform.posix.close(fd) }
}
