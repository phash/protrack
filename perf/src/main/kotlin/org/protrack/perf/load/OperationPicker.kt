package org.protrack.perf.load

import java.util.SplittableRandom

/** Draws operation names by weight; the same seed gives the same sequence. Not thread-safe: one picker per virtual user. */
class OperationPicker(
    mix: Map<String, Int>,
    seed: Long,
) {
    private val names: List<String>
    private val bounds: IntArray
    private val total: Int
    private val random = SplittableRandom(seed)

    init {
        require(mix.isNotEmpty()) { "operation mix must not be empty" }
        mix.forEach { (name, weight) -> require(weight > 0) { "weight of operation $name must be positive, was $weight" } }
        names = mix.keys.toList()
        var sum = 0
        bounds = IntArray(names.size) { i -> (sum + mix.getValue(names[i])).also { sum = it } }
        total = sum
    }

    fun next(): String {
        val draw = random.nextInt(total)
        return names[bounds.indexOfFirst { draw < it }]
    }
}
