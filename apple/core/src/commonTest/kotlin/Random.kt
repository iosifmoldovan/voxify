package java.util

class Random(seed: Long) {
    private val of = kotlin.random.Random(seed)
    fun nextInt(n: Int) = of.nextInt(n)
    fun nextFloat() = of.nextFloat()
    fun nextDouble() = of.nextDouble()
    fun nextBoolean() = of.nextBoolean()
}
