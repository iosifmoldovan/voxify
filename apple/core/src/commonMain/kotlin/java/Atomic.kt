package java.util.concurrent.atomic

class AtomicBoolean(first: Boolean = false) {
    private val value = kotlinx.atomicfu.atomic(first)
    fun get() = value.value
    fun set(v: Boolean) { value.value = v }
}
