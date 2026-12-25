package org.junit

typealias Test = kotlin.test.Test

object Assert {
    fun assertEquals(a: Any?, b: Any?) = kotlin.test.assertEquals(a, b)
    /** Whole numbers of different sizes are the same number to JUnit. */
    fun assertEquals(a: Long, b: Long) = kotlin.test.assertEquals(a, b)
    fun assertEquals(message: String, a: Any?, b: Any?) = kotlin.test.assertEquals(a, b, message)
    fun assertEquals(a: Float, b: Float, near: Float) = kotlin.test.assertEquals(a, b, near)
    fun assertEquals(a: Double, b: Double, near: Double) = kotlin.test.assertEquals(a, b, near)
    fun assertEquals(message: String, a: Float, b: Float, near: Float) = kotlin.test.assertEquals(a, b, near, message)
    fun assertTrue(yes: Boolean) = kotlin.test.assertTrue(yes)
    fun assertTrue(message: String, yes: Boolean) = kotlin.test.assertTrue(yes, message)
    fun assertFalse(yes: Boolean) = kotlin.test.assertFalse(yes)
    fun assertFalse(message: String, yes: Boolean) = kotlin.test.assertFalse(yes, message)
    fun assertNull(v: Any?) = kotlin.test.assertNull(v)
    fun assertNull(message: String, v: Any?) = kotlin.test.assertNull(v, message)
    fun assertNotNull(v: Any?) { kotlin.test.assertNotNull(v) }
    fun assertThrows(kind: kotlin.reflect.KClass<out Throwable>, block: () -> Unit) { kotlin.test.assertFailsWith(kind) { block() } }
    fun assertArrayEquals(a: ByteArray, b: ByteArray) = kotlin.test.assertContentEquals(a, b)
}
