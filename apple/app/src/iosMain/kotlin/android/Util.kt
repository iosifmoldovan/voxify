@file:Suppress("unused", "UNUSED_PARAMETER")

package android.util

import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized

/** Keeps what was used last, up to a size. */
open class LruCache<K : Any, V : Any>(private val most: Int) {
    private val lock = SynchronizedObject()
    private val map = LinkedHashMap<K, V>()
    private var size = 0
    protected open fun sizeOf(key: K, value: V): Int = 1
    fun get(key: K): V? = synchronized(lock) { map.remove(key)?.also { map[key] = it } }
    fun put(key: K, value: V): V? = synchronized(lock) {
        val old = map.remove(key)?.also { size -= sizeOf(key, it) }
        map[key] = value
        size += sizeOf(key, value)
        while (size > most && map.size > 1) map.entries.first().let { (k, v) -> map.remove(k); size -= sizeOf(k, v) }
        old
    }
    fun remove(key: K): V? = synchronized(lock) { map.remove(key)?.also { size -= sizeOf(key, it) } }
    fun evictAll() = synchronized(lock) { map.clear(); size = 0 }
}

object Base64 {
    const val DEFAULT = 0; const val NO_PADDING = 1; const val NO_WRAP = 2; const val URL_SAFE = 8
    fun encodeToString(b: ByteArray, flags: Int): String = (if (flags and URL_SAFE != 0) java.util.Base64.getUrlEncoder() else java.util.Base64.getEncoder()).let { if (flags and NO_PADDING != 0) it.withoutPadding() else it }.encodeToString(b)
    fun decode(s: String, flags: Int): ByteArray = (if (flags and URL_SAFE != 0) java.util.Base64.getUrlDecoder() else java.util.Base64.getDecoder()).decode(s.filterNot { it.isWhitespace() })
}
