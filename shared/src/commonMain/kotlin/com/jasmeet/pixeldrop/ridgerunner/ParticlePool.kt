package com.jasmeet.pixeldrop.ridgerunner

/**
 * Fixed-capacity particle pool in parallel arrays: no allocation after
 * construction. Emitting past capacity overwrites the oldest slot (ring). It is
 * simulation state ticked by the engine, so pause freezes it and reset clears
 * it. Uses its own tiny deterministic generator so particle bursts never
 * disturb the engine's injected randomness.
 */
class ParticlePool(val capacity: Int) {
    val x = FloatArray(capacity)
    val y = FloatArray(capacity)
    private val vx = FloatArray(capacity)
    private val vy = FloatArray(capacity)
    private val gravity = FloatArray(capacity)
    /** Remaining life in ms; <= 0 means the slot is free. */
    val lifeMs = FloatArray(capacity)
    val maxLifeMs = FloatArray(capacity)
    /** Visual size in vpx (1..3). */
    val size = IntArray(capacity)
    /** [PARTICLE_INK] or [PARTICLE_PAPER]; fades toward the other with age. */
    val tone = IntArray(capacity)

    private var head = 0
    private var seed = SEED

    fun clear() {
        lifeMs.fill(0f)
        head = 0
        seed = SEED
    }

    fun activeCount(): Int {
        var n = 0
        for (i in 0 until capacity) if (lifeMs[i] > 0f) n++
        return n
    }

    fun emit(px: Float, py: Float, pvx: Float, pvy: Float, pgravity: Float, life: Float, psize: Int, ptone: Int) {
        val i = head
        head = (head + 1) % capacity
        x[i] = px; y[i] = py; vx[i] = pvx; vy[i] = pvy; gravity[i] = pgravity
        lifeMs[i] = life; maxLifeMs[i] = life; size[i] = psize; tone[i] = ptone
    }

    /** Radial spray; [spread] px/s scales the random velocity. */
    fun burst(cx: Float, cy: Float, count: Int, spread: Float, up: Float, pgravity: Float, life: Float, psize: Int, ptone: Int) {
        for (n in 0 until count) {
            val ang = nextFloat() * 6.2831855f
            val sp = spread * (0.35f + 0.65f * nextFloat())
            emit(
                cx, cy,
                kotlin.math.cos(ang) * sp, kotlin.math.sin(ang) * sp - up,
                pgravity, life * (0.7f + 0.3f * nextFloat()), psize, ptone,
            )
        }
    }

    fun step(dt: Float) {
        val ms = dt * 1000f
        for (i in 0 until capacity) {
            if (lifeMs[i] <= 0f) continue
            lifeMs[i] -= ms
            vy[i] += gravity[i] * dt
            x[i] += vx[i] * dt
            y[i] += vy[i] * dt
        }
    }

    private fun nextFloat(): Float {
        // xorshift32
        var s = seed
        s = s xor (s shl 13)
        s = s xor (s ushr 17)
        s = s xor (s shl 5)
        seed = s
        return (s ushr 8) / 16_777_216f
    }

    companion object {
        const val PARTICLE_INK = 0
        const val PARTICLE_PAPER = 1
        private const val SEED = 0x2545F491
    }
}
