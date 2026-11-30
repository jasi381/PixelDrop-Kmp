package com.jasmeet.pixeldrop.towerstack

/**
 * Fixed pool of trimmed overhang pieces falling away from the tower. Same idea
 * as the particle pool: parallel arrays, no allocation after construction, ticked
 * by the engine so pause freezes it and reset clears it. Coordinates are world
 * space with y growing DOWN (a piece at world height h has y = -h), so gravity
 * is positive.
 */
class FallingPieces(val capacity: Int) {
    /** Left edge, top edge, width (vpx). */
    val x = FloatArray(capacity)
    val y = FloatArray(capacity)
    val width = FloatArray(capacity)
    /** Tilt in degrees; the renderer snaps it to 15 degree steps. */
    val angle = FloatArray(capacity)
    /** Remaining life in ms; <= 0 means the slot is free. */
    val lifeMs = FloatArray(capacity)
    val maxLifeMs = FloatArray(capacity)
    /** Skin ordinal of the block it was cut from. */
    val skin = IntArray(capacity)

    private val vx = FloatArray(capacity)
    private val vy = FloatArray(capacity)
    private val spin = FloatArray(capacity)
    private var head = 0

    fun clear() {
        lifeMs.fill(0f)
        head = 0
    }

    fun activeCount(): Int {
        var n = 0
        for (i in 0 until capacity) if (lifeMs[i] > 0f) n++
        return n
    }

    /** [dir] is -1 when the piece hangs off the left edge, +1 off the right; it kicks away that way. */
    fun spawn(px: Float, pyTop: Float, pw: Float, dir: Int, pskin: Int, kick: Float = 22f, life: Float = LIFE_MS) {
        val i = head
        head = (head + 1) % capacity
        x[i] = px; y[i] = pyTop; width[i] = pw
        angle[i] = 0f
        vx[i] = dir * kick
        vy[i] = -12f
        spin[i] = dir * 130f
        lifeMs[i] = life; maxLifeMs[i] = life
        skin[i] = pskin
    }

    fun step(dt: Float) {
        val ms = dt * 1000f
        for (i in 0 until capacity) {
            if (lifeMs[i] <= 0f) continue
            lifeMs[i] -= ms
            vy[i] += GRAVITY * dt
            x[i] += vx[i] * dt
            y[i] += vy[i] * dt
            angle[i] += spin[i] * dt
        }
    }

    companion object {
        const val GRAVITY = 320f
        const val LIFE_MS = 950f
    }
}
