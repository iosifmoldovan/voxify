package kotlin.collections

/** Puts [value], or what [join] makes of it and the value already there. */
fun <K, V : Any> MutableMap<K, V>.merge(key: K, value: V, join: (V, V) -> V?): V? {
    val old = this[key]
    val new = if (old == null) value else join(old, value)
    if (new == null) remove(key) else this[key] = new
    return new
}

fun <K, V> Map<K, V>.toSortedMap(order: Comparator<in K>): Map<K, V> = entries.sortedWith { a, b -> order.compare(a.key, b.key) }.associate { it.key to it.value }
