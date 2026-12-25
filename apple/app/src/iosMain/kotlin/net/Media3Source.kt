@file:Suppress("unused", "UNUSED_PARAMETER")

package androidx.media3.datasource

import android.net.Uri

interface TransferListener

/** An address, and once it was opened the file that stands behind it. */
class DataSpec private constructor(val uri: Uri, private val first: DataSpec?) {
    constructor(uri: Uri) : this(uri, null)
    var found: Uri? = null
    fun buildUpon() = Builder(this)
    class Builder(private val of: DataSpec) { private var uri = of.uri; fun setUri(u: Uri) = apply { uri = u }; fun build(): DataSpec { of.found = uri; return DataSpec(uri, of) } }
}

interface DataSource {
    fun addTransferListener(listener: TransferListener)
    fun open(spec: DataSpec): Long
    fun read(buffer: ByteArray, offset: Int, length: Int): Int
    fun getUri(): Uri?
    fun close()
    fun interface Factory { fun createDataSource(): DataSource }
}

/** Apple reads the file by itself, so it is only looked at. */
class FileDataSource : DataSource {
    override fun addTransferListener(listener: TransferListener) {}
    override fun open(spec: DataSpec): Long = java.io.File(spec.uri.path!!).let { if (it.exists()) it.length() else throw java.io.IOException("No file") }
    override fun read(buffer: ByteArray, offset: Int, length: Int) = -1
    override fun getUri(): Uri? = null
    override fun close() {}
}
