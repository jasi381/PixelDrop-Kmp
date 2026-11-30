package com.jasmeet.pixeldrop.rallyduel

/**
 * Fixed ring of recent ball positions per ball slot (parallel arrays, no
 * allocation after construction). Ticked by the engine, so pause freezes it and
 * reset clears it. Slot 0 is the first ball, slot 1 the MULTI ball.
 */
class BallTrail {
    val x = FloatArray(SLOTS * LEN)
    val y = FloatArray(SLOTS * LEN)
    /** Valid samples per slot, newest first once read through [sampleX]/[sampleY]. */
    val count = IntArray(SLOTS)
    private val head = IntArray(SLOTS)
    private val clock = IntArray(SLOTS)

    fun clear() {
        count.fill(0)
        head.fill(0)
        clock.fill(0)
    }

    /** Records the ball position every [SAMPLE_MS] of simulated time. */
    fun record(slot: Int, px: Float, py: Float, stepMs: Long) {
        if (slot !in 0 until SLOTS) return
        clock[slot] += stepMs.toInt()
        if (clock[slot] < SAMPLE_MS && count[slot] > 0) return
        clock[slot] = 0
        val h = (head[slot] + 1) % LEN
        head[slot] = h
        x[slot * LEN + h] = px
        y[slot * LEN + h] = py
        if (count[slot] < LEN) count[slot]++
    }

    /** Forget a slot (its ball is gone). */
    fun drop(slot: Int) {
        if (slot in 0 until SLOTS) count[slot] = 0
    }

    /** [age] 0 = newest sample. */
    fun sampleX(slot: Int, age: Int): Float = x[slot * LEN + ((head[slot] - age) % LEN + LEN) % LEN]
    fun sampleY(slot: Int, age: Int): Float = y[slot * LEN + ((head[slot] - age) % LEN + LEN) % LEN]

    companion object {
        const val SLOTS = 2
        const val LEN = 6
        const val SAMPLE_MS = 14
    }
}
