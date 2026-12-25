package java.util.concurrent

import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized

class ConcurrentHashMap<K : Any, V : Any> {
    private val lock = SynchronizedObject()
    private val map = HashMap<K, V>()
    operator fun get(key: K): V? = synchronized(lock) { map[key] }
    operator fun set(key: K, value: V) { synchronized(lock) { map[key] = value } }
    fun remove(key: K): V? = synchronized(lock) { map.remove(key) }
    fun getOrPut(key: K, make: () -> V): V = get(key) ?: make().also { set(key, it) }
    fun put(key: K, value: V): V? = synchronized(lock) { map.put(key, value) }
    /** Made while others wait, so that nothing is made twice. */
    fun computeIfAbsent(key: K, make: (K) -> V): V = synchronized(lock) { map.getOrPut(key) { make(key) } }
    val entries: Set<Map.Entry<K, V>> get() = synchronized(lock) { map.toMap().entries }
    fun clear() = synchronized(lock) { map.clear() }
    val keys: Set<K> get() = synchronized(lock) { map.keys.toSet() }
    val values: List<V> get() = synchronized(lock) { map.values.toList() }
    fun containsKey(key: K) = get(key) != null
    val size get() = synchronized(lock) { map.size }
}
