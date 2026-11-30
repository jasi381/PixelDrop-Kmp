package com.jasmeet.pixeldrop.ui.screens

import com.jasmeet.pixeldrop.game.GameId
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin

/*
 * Pure, allocation-free frame logic for the live menu previews.
 *
 * Every demo is a deterministic function of a loop phase t in [0, 1) that emits
 * rectangles, in preview-grid units (1.0 = one cell of the 9x16 field), into a
 * [DemoSink]. No Compose, no Android: the JVM tests record the rectangles and
 * check loops, bounds and coverage. Positions are stepped/snapped (whole cells,
 * or quarter cells for the road and quarter-cell sprites for Ridge Runner) so the
 * motion reads like an LCD, not a tween.
 */

internal const val DEMO_COLS = 9
internal const val DEMO_ROWS = 16

/** One loop of every demo. A multiple of 900 ms so the chevron blink still wraps cleanly. */
internal const val DEMO_LOOP_MS = 3600

/** Loop phase held when the system animator scale is 0 (reduced motion): mid-action in every demo. */
internal const val DEMO_STILL_T = 0.55f

/** Stepped ink tones: full, then three alpha steps, then the LCD paper for cut-outs. */
internal const val TONE_FULL = 0
internal const val TONE_MID = 1
internal const val TONE_LOW = 2
internal const val TONE_FAINT = 3
internal const val TONE_PAPER = 4

internal interface DemoSink {
    /** Rect in cell units; the sink decides how to snap it to device pixels. */
    fun rect(x: Float, y: Float, w: Float, h: Float, tone: Int)
}

/** Clips to the 9x16 field so demos may overhang the edges (cars, meteors, sprites). */
internal fun DemoSink.box(x: Float, y: Float, w: Float, h: Float, tone: Int) {
    val x1 = if (x < 0f) 0f else x
    val y1 = if (y < 0f) 0f else y
    val x2 = if (x + w > DEMO_COLS) DEMO_COLS.toFloat() else x + w
    val y2 = if (y + h > DEMO_ROWS) DEMO_ROWS.toFloat() else y + h
    if (x2 <= x1 || y2 <= y1) return
    rect(x1, y1, x2 - x1, y2 - y1, tone)
}

private const val CELL_GAP = 0.08f

/** One LCD cell with the usual hairline gap; out-of-field cells are skipped. */
internal fun DemoSink.cell(r: Int, c: Int, tone: Int = TONE_FULL) {
    if (r < 0 || r >= DEMO_ROWS || c < 0 || c >= DEMO_COLS) return
    rect(c + CELL_GAP, r + CELL_GAP, 1f - 2f * CELL_GAP, 1f - 2f * CELL_GAP, tone)
}

/** Draws the live demo for [game] at loop phase [t]. Exhaustive over [GameId]. */
internal fun renderDemo(game: GameId, t: Float, out: DemoSink) = when (game) {
    GameId.PixelDrop -> demoPixelDrop(t, out)
    GameId.PixelTrail -> demoPixelTrail(t, out)
    GameId.BrickPulse -> demoBrickPulse(t, out)
    GameId.OrbitBlaster -> demoOrbitBlaster(t, out)
    GameId.MeteorDodge -> demoMeteorDodge(t, out)
    GameId.PixelRacer -> demoPixelRacer(t, out)
    GameId.BombGrid -> demoBombGrid(t, out)
    GameId.RidgeRunner -> demoRidgeRunner(t, out)
    GameId.TowerStack -> demoTowerStack(t, out)
    GameId.RallyDuel -> demoRallyDuel(t, out)
}

// ---- small helpers -------------------------------------------------------

/** 0..1 progress of [t] through [a, b], clamped. */
private fun seg(t: Float, a: Float, b: Float): Float = ((t - a) / (b - a)).coerceIn(0f, 1f)

/** Square-wave blink at [rate] on/off pairs per loop unit. */
private fun blinkOn(t: Float, rate: Float): Boolean = ((t * rate).toInt() and 1) == 0

private fun mask(vararg cols: Int): Int {
    var m = 0
    for (c in cols) m = m or (1 shl c)
    return m
}

private fun DemoSink.maskRow(row: Int, m: Int, tone: Int = TONE_FULL) {
    for (c in 0 until DEMO_COLS) if (((m shr c) and 1) == 1) cell(row, c, tone)
}

// ---- PIXEL DROP: piece falls, locks, the line flashes and clears ----------

private val DROP_INIT = IntArray(DEMO_ROWS).also {
    it[13] = mask(0, 8)
    it[14] = mask(0, 1, 7, 8)
    it[15] = mask(0, 1, 2, 5, 6, 7, 8)
}
private val DROP_POST = IntArray(DEMO_ROWS).also {
    it[14] = mask(0, 8)
    it[15] = mask(0, 1, 3, 4, 7, 8)
}

private fun DemoSink.dropStack(rows: IntArray, skipRow: Int = -1) {
    for (r in 12 until DEMO_ROWS) if (r != skipRow) maskRow(r, rows[r])
}

private fun DemoSink.dropPiece(top: Int) {
    cell(top, 3); cell(top, 4); cell(top + 1, 3); cell(top + 1, 4)
}

private fun demoPixelDrop(t: Float, out: DemoSink) {
    when {
        t < 0.5f -> {
            out.dropStack(DROP_INIT)
            // Ghost of the landing spot, then the piece falling one row per step.
            out.cell(14, 3, TONE_FAINT); out.cell(14, 4, TONE_FAINT)
            out.cell(15, 3, TONE_FAINT); out.cell(15, 4, TONE_FAINT)
            out.dropPiece((seg(t, 0f, 0.5f) * 15f).toInt())
        }
        t < 0.6f -> {
            out.dropStack(DROP_INIT)
            out.dropPiece(14)
        }
        t < 0.8f -> {
            // Locked: the bottom row is complete and flashes.
            out.dropStack(DROP_INIT, skipRow = 15)
            out.cell(14, 3); out.cell(14, 4)
            if (blinkOn(t - 0.6f, 40f)) {
                out.maskRow(15, DROP_INIT[15]); out.cell(15, 3); out.cell(15, 4)
            }
        }
        t < 0.9f -> out.dropStack(DROP_POST)
        else -> out.dropStack(DROP_INIT)
    }
}

// ---- PIXEL TRAIL: trail moves, eats the dot, grows ------------------------

private const val TRAIL_LEN = 26

/** Closed circuit rows 4..11 x cols 1..7, packed as row * DEMO_COLS + col. */
private val TRAIL_PATH: IntArray = IntArray(TRAIL_LEN).also {
    var i = 0
    for (c in 1..7) it[i++] = 4 * DEMO_COLS + c
    for (r in 5..11) it[i++] = r * DEMO_COLS + 7
    for (c in 6 downTo 1) it[i++] = 11 * DEMO_COLS + c
    for (r in 10 downTo 5) it[i++] = r * DEMO_COLS + 1
}
private const val TRAIL_FOOD_STEP = 13

private fun demoPixelTrail(t: Float, out: DemoSink) {
    val step = (t * TRAIL_LEN).toInt().coerceAtMost(TRAIL_LEN - 1)
    val eaten = step >= TRAIL_FOOD_STEP
    val len = if (eaten) 6 else 5
    if (blinkOn(t, 24f)) {
        if (eaten) out.cell(7, 4) else {
            val p = TRAIL_PATH[TRAIL_FOOD_STEP]
            out.cell(p / DEMO_COLS, p % DEMO_COLS)
        }
    }
    for (k in 0 until len) {
        val p = TRAIL_PATH[((step - k) % TRAIL_LEN + TRAIL_LEN) % TRAIL_LEN]
        val r = p / DEMO_COLS
        val c = p % DEMO_COLS
        out.cell(r, c, if (k == len - 1) TONE_MID else TONE_FULL)
        if (k == 0) out.box(c + 0.55f, r + 0.3f, 0.2f, 0.2f, TONE_PAPER)
    }
}

// ---- BRICK PULSE: ball bounces, brick pops, paddle tracks -----------------

private const val BRICK_HIT_COL = 6

private fun demoBrickPulse(t: Float, out: DemoSink) {
    // The struck brick is gone from the hit until the wall rebuilds at the end.
    val hitGone = t >= 0.5f && t < 0.9f
    val rebuilding = t >= 0.9f && t < 0.95f
    for (c in 0 until DEMO_COLS) {
        out.cell(2, c)
        if (c == BRICK_HIT_COL) {
            if (!hitGone && (!rebuilding || blinkOn(t, 60f))) out.cell(3, c, TONE_MID)
        } else out.cell(3, c, TONE_MID)
    }
    if (t >= 0.5f && t < 0.62f) {
        // Pop: sparks fly out sideways, then drift down a row.
        val drift = if (t < 0.56f) 0 else 1
        out.cell(4 + drift, BRICK_HIT_COL - 1, TONE_MID)
        out.cell(4 + drift, BRICK_HIT_COL + 1, TONE_MID)
        if (blinkOn(t, 60f)) out.cell(3, BRICK_HIT_COL, TONE_FULL)
    }
    // Ball: up 8 rows / 4 cols, then back down to where it started.
    val ballRow: Int
    val ballCol: Int
    val trailRow: Int
    val trailCol: Int
    if (t < 0.5f) {
        val k = (seg(t, 0f, 0.5f) * 8f).toInt()
        ballRow = 12 - k; ballCol = 2 + k / 2
        trailRow = ballRow + 1; trailCol = 2 + (k - 1).coerceAtLeast(0) / 2
    } else {
        val k = (seg(t, 0.5f, 1f) * 8f).toInt()
        ballRow = 4 + k; ballCol = 6 - k / 2
        trailRow = ballRow - 1; trailCol = 6 - (k - 1).coerceAtLeast(0) / 2
    }
    out.cell(trailRow, trailCol, TONE_FAINT)
    out.cell(ballRow, ballCol)
    // Paddle mirrors the ball's column, clamped so all three cells stay on the field.
    val pc = ballCol.coerceIn(1, DEMO_COLS - 2)
    out.cell(13, pc - 1); out.cell(13, pc); out.cell(13, pc + 1)
}

// ---- ORBIT BLASTER: ship slides, shot fires, target bursts ----------------

private val ORBIT_COLS = intArrayOf(1, 4, 7)

/** Enemy at [col]: dead from [deadFrom] to [respawn]; a burst plays for the first stretch. */
private fun DemoSink.orbitEnemy(t: Float, col: Int, deadFrom: Float, respawn: Float, alt: Boolean) {
    val dead = t >= deadFrom && t < respawn
    val respawning = t >= respawn && t < respawn + 0.05f
    if (!dead && (!respawning || blinkOn(t, 60f))) {
        cell(1, col)
        cell(2, col)
        if (alt) { cell(2, col - 1); cell(2, col + 1) }
    }
    if (t >= deadFrom && t < deadFrom + 0.15f) {
        val stage = seg(t, deadFrom, deadFrom + 0.15f)
        if (stage < 0.5f) {
            cell(1, col - 1, TONE_MID); cell(1, col + 1, TONE_MID)
            cell(3, col - 1, TONE_MID); cell(3, col + 1, TONE_MID)
            cell(2, col)
        } else {
            cell(0, col - 2, TONE_LOW); cell(0, col + 2, TONE_LOW)
            cell(4, col - 2, TONE_LOW); cell(4, col + 2, TONE_LOW)
            cell(2, col - 2, TONE_LOW); cell(2, col + 2, TONE_LOW)
        }
    }
}

private fun DemoSink.orbitShot(t: Float, col: Int, fireT: Float, hitT: Float) {
    if (t < fireT || t >= hitT) return
    val k = (seg(t, fireT, hitT) * 10f).toInt()
    cell(13 - k, col)
    cell(14 - k, col, TONE_FAINT)
}

private fun demoOrbitBlaster(t: Float, out: DemoSink) {
    val alt = ((t * 8f).toInt() and 1) == 1
    out.orbitEnemy(t, ORBIT_COLS[0], 2f, 3f, alt)          // never shot: stays alive
    out.orbitEnemy(t, ORBIT_COLS[1], 0.72f, 0.93f, alt)
    out.orbitEnemy(t, ORBIT_COLS[2], 0.45f, 0.85f, alt)
    out.orbitShot(t, 7, 0.25f, 0.45f)
    out.orbitShot(t, 4, 0.52f, 0.72f)
    // Ship glides side to side, stepping cell by cell.
    val col = (4f + 3f * sin(2.0 * PI * t).toFloat()).roundToInt()
    out.cell(14, col)
    out.cell(15, col - 1); out.cell(15, col); out.cell(15, col + 1)
}

// ---- METEOR DODGE: meteors fall, ship sidesteps, near-miss spark ----------

private const val METEOR_TRAVEL = 20 // rows per loop, from 3 above the field to 17 below it

private fun DemoSink.meteor(t: Float, col: Int, phase: Float) {
    var u = t + phase
    if (u >= 1f) u -= 1f
    val r = (u * METEOR_TRAVEL).toInt() - 3
    cell(r, col); cell(r - 1, col); cell(r + 1, col); cell(r, col - 1); cell(r, col + 1)
}

private fun demoMeteorDodge(t: Float, out: DemoSink) {
    out.meteor(t, 7, 0f)
    out.meteor(t, 4, 0.3f)
    out.meteor(t, 1, 0.6f)
    val ship = when {
        t < 0.40f -> 4
        t < 0.43f -> 5
        t < 0.46f -> 6
        t < 0.72f -> 7
        t < 0.75f -> 6
        t < 0.78f -> 5
        else -> 4
    }
    out.cell(14, ship)
    out.cell(15, ship - 1); out.cell(15, ship); out.cell(15, ship + 1)
    // Near-miss: the middle meteor grazes past the ship's wing.
    if (t >= 0.48f && t < 0.62f && blinkOn(t, 50f)) {
        out.cell(13, 6, TONE_MID)
        out.cell(15, 5, TONE_MID)
    }
}

// ---- PIXEL RACER: lanes scroll, car changes lane past traffic -------------

private val RACER_LANE_X = floatArrayOf(1.75f, 4.5f, 7.25f)

private fun DemoSink.racerCar(cx: Float, top: Float) {
    box(cx - 0.5f, top, 1f, 2f, TONE_FULL)
    box(cx - 0.25f, top + 0.5f, 0.5f, 0.5f, TONE_PAPER)
    box(cx - 0.75f, top + 0.25f, 0.25f, 0.5f, TONE_FULL)
    box(cx + 0.5f, top + 0.25f, 0.25f, 0.5f, TONE_FULL)
    box(cx - 0.75f, top + 1.25f, 0.25f, 0.5f, TONE_FULL)
    box(cx + 0.5f, top + 1.25f, 0.25f, 0.5f, TONE_FULL)
}

/** Traffic car: top edge moves in quarter-row steps, 22 rows per loop, slower than the road. */
private fun DemoSink.racerTraffic(t: Float, lane: Int, phase: Float) {
    var u = t + phase
    if (u >= 1f) u -= 1f
    racerCar(RACER_LANE_X[lane], (u * 88f).toInt() * 0.25f - 4f)
}

private fun demoPixelRacer(t: Float, out: DemoSink) {
    // Shoulders, then two dashed lane dividers scrolling in quarter-row steps.
    out.box(0f, 0f, 0.5f, DEMO_ROWS.toFloat(), TONE_FULL)
    out.box(8.5f, 0f, 0.5f, DEMO_ROWS.toFloat(), TONE_FULL)
    val scroll = ((t * 128f).toInt() % 8) * 0.25f
    for (k in -1 until 9) {
        val y = 2f * k + scroll
        out.box(2.875f, y, 0.25f, 1f, TONE_MID)
        out.box(5.875f, y, 0.25f, 1f, TONE_MID)
    }
    out.racerTraffic(t, 2, 0.55f)
    out.racerTraffic(t, 1, 0.31f)
    out.racerTraffic(t, 0, 0.86f)
    // Player: hold lane 2, slide left past the oncoming car, slide back.
    val px = when {
        t < 0.22f -> RACER_LANE_X[1]
        t < 0.30f -> RACER_LANE_X[1] - (RACER_LANE_X[1] - RACER_LANE_X[0]) * ((seg(t, 0.22f, 0.30f) * 11f).toInt() / 11f)
        t < 0.60f -> RACER_LANE_X[0]
        t < 0.68f -> RACER_LANE_X[0] + (RACER_LANE_X[1] - RACER_LANE_X[0]) * ((seg(t, 0.60f, 0.68f) * 11f).toInt() / 11f)
        else -> RACER_LANE_X[1]
    }
    out.racerCar(px, 12.5f)
}

// ---- BOMB GRID: walk, drop, fuse quickens, cross blast, chain, score ------

/** Border plus every even/even pillar, packed row * DEMO_COLS + col. */
private val BOMB_WALLS: IntArray = run {
    var n = 0
    for (r in 0 until DEMO_ROWS) for (c in 0 until DEMO_COLS) if (isBombWall(r, c)) n++
    val a = IntArray(n)
    var i = 0
    for (r in 0 until DEMO_ROWS) for (c in 0 until DEMO_COLS) if (isBombWall(r, c)) a[i++] = r * DEMO_COLS + c
    a
}

private fun isBombWall(r: Int, c: Int) =
    r == 0 || r == DEMO_ROWS - 1 || c == 0 || c == DEMO_COLS - 1 || (r % 2 == 0 && c % 2 == 0)

/** Crates that never break in the demo: row, col pairs. */
private val BOMB_STATIC_CRATES = intArrayOf(9, 7, 11, 5, 3, 7, 13, 7, 12, 1)

/** Blast cells as row, col, kind (0 centre, 1 horizontal arm, 2 vertical arm). */
private val BOMB_BLAST_1 = intArrayOf(
    7, 3, 0, 7, 2, 1, 7, 1, 1, 7, 4, 1, 7, 5, 1, 6, 3, 2, 5, 3, 2, 8, 3, 2, 9, 3, 2,
)
private val BOMB_BLAST_2 = intArrayOf(
    5, 3, 0, 5, 2, 1, 5, 1, 1, 5, 4, 1, 5, 5, 1, 4, 3, 2, 3, 3, 2, 6, 3, 2, 7, 3, 2,
)

private const val BOMB_DROP_T = 0.18f
private const val BOMB_BLAST_1_T = 0.60f
private const val BOMB_BLAST_2_T = 0.64f
private const val BOMB_BLAST_LEN = 0.10f
private const val BOMB_RESET_T = 0.88f

private fun DemoSink.bombCrate(r: Int, c: Int) {
    cell(r, c)
    box(c + 0.15f, r + 0.45f, 0.7f, 0.1f, TONE_PAPER)
    box(c + 0.45f, r + 0.15f, 0.1f, 0.7f, TONE_PAPER)
}

/** Fuse blink: a chirp, so the pulse rate climbs as the fuse burns down. */
private fun DemoSink.bombFuse(r: Int, c: Int, age: Float) {
    val big = ((age * (4f + 14f * age)).toInt() and 1) == 0
    if (big) {
        box(c + 0.15f, r + 0.25f, 0.7f, 0.7f, TONE_FULL)
        box(c + 0.6f, r + 0.02f, 0.25f, 0.25f, TONE_FULL)
    } else {
        box(c + 0.25f, r + 0.35f, 0.5f, 0.5f, TONE_FULL)
    }
}

private fun DemoSink.bombBlast(cells: IntArray, tone: Int) {
    var i = 0
    while (i < cells.size) {
        val r = cells[i]; val c = cells[i + 1]
        when (cells[i + 2]) {
            0 -> { box(c.toFloat(), r.toFloat(), 1f, 1f, TONE_FULL); box(c + 0.35f, r + 0.35f, 0.3f, 0.3f, TONE_PAPER) }
            1 -> box(c.toFloat(), r + 0.3f, 1f, 0.4f, tone)
            else -> box(c + 0.3f, r.toFloat(), 0.4f, 1f, tone)
        }
        i += 3
    }
}

private fun DemoSink.bombAsh(cells: IntArray) {
    var i = 0
    while (i < cells.size) { cell(cells[i], cells[i + 1], TONE_FAINT); i += 3 }
}

private fun demoBombGrid(t: Float, out: DemoSink) {
    for (p in BOMB_WALLS) out.cell(p / DEMO_COLS, p % DEMO_COLS, TONE_MID)
    // Score meter along the top wall ticks up as things break.
    val meter = when {
        t < BOMB_BLAST_1_T -> 0
        t < BOMB_BLAST_2_T -> 3
        t < 0.68f -> 5
        t < BOMB_RESET_T -> 7
        else -> 0
    }
    for (c in 1..meter) out.cell(0, c)

    // After the reset instant the level "rebuilds" with a short flicker.
    val rebuilt = t >= BOMB_RESET_T
    val show = !rebuilt || t >= 0.94f || blinkOn(t, 50f)

    var i = 0
    while (i < BOMB_STATIC_CRATES.size) { out.bombCrate(BOMB_STATIC_CRATES[i], BOMB_STATIC_CRATES[i + 1]); i += 2 }
    if (t < BOMB_BLAST_1_T || (rebuilt && show)) out.bombCrate(7, 5)
    if (t < BOMB_BLAST_2_T || (rebuilt && show)) { out.bombCrate(5, 5); out.bombCrate(3, 3) }

    // The pre-placed bomb the chain reaction will catch, and the one the player drops.
    if (t < BOMB_BLAST_2_T) out.bombFuse(5, 3, seg(t, 0f, BOMB_BLAST_2_T))
    else if (rebuilt && show) out.bombFuse(5, 3, 0f)
    if (t >= BOMB_DROP_T && t < BOMB_BLAST_1_T) out.bombFuse(7, 3, seg(t, BOMB_DROP_T, BOMB_BLAST_1_T))

    // Hunter climbs the column toward the bomb and is caught by the blast.
    if (t < BOMB_BLAST_1_T) {
        val row = 14 - (t / 0.12f).toInt().coerceAtMost(5)
        out.cell(row, 3); out.hunterEyes(row, 3)
    } else if (rebuilt && show) {
        out.cell(14, 3); out.hunterEyes(14, 3)
    }

    // Blasts, then ash.
    if (t >= BOMB_BLAST_1_T && t < BOMB_BLAST_1_T + BOMB_BLAST_LEN) out.bombBlast(BOMB_BLAST_1, TONE_FULL)
    if (t >= BOMB_BLAST_2_T && t < BOMB_BLAST_2_T + BOMB_BLAST_LEN) out.bombBlast(BOMB_BLAST_2, TONE_FULL)
    if (t >= BOMB_BLAST_1_T + BOMB_BLAST_LEN && t < BOMB_RESET_T) {
        if (t >= BOMB_BLAST_2_T + BOMB_BLAST_LEN) { out.bombAsh(BOMB_BLAST_1); out.bombAsh(BOMB_BLAST_2) }
    }

    // Player: walks in, drops the bomb, retreats round the corner, walks back.
    val pr: Int
    val pc: Int
    when {
        t < 0.10f -> { pr = 7; pc = 1 }
        t < 0.16f -> { pr = 7; pc = 2 }
        t < 0.22f -> { pr = 7; pc = 3 }
        t < 0.27f -> { pr = 7; pc = 2 }
        t < 0.32f -> { pr = 7; pc = 1 }
        t < 0.37f -> { pr = 8; pc = 1 }
        t < 0.90f -> { pr = 9; pc = 1 }
        t < 0.94f -> { pr = 8; pc = 1 }
        else -> { pr = 7; pc = 1 }
    }
    out.cell(pr, pc)
    out.box(pc + 0.55f, pr + 0.3f, 0.2f, 0.2f, TONE_PAPER)
}

private fun DemoSink.hunterEyes(r: Int, c: Int) {
    box(c + 0.2f, r + 0.3f, 0.2f, 0.2f, TONE_PAPER)
    box(c + 0.6f, r + 0.3f, 0.2f, 0.2f, TONE_PAPER)
}

// ---- RIDGE RUNNER: parallax, run cycle, boulder, jump, glide, shard -------

/** Ridge Runner draws on a sub-grid: 4 sprite pixels per preview cell (36 x 64). */
private const val RIDGE_SUB = 4f
private const val RIDGE_GY = 46
private const val RIDGE_RUNNER_LEFT = 5
private const val RIDGE_SCROLL_PER_LOOP = 72

/** Far ridge: 2px-wide columns, period 18px. Mid hills: period 36px. */
private val RIDGE_FAR_H = intArrayOf(9, 11, 14, 12, 10, 13, 15, 12, 10)
private val RIDGE_MID_H = intArrayOf(5, 6, 8, 10, 9, 7, 6, 5, 6, 8, 9, 11, 10, 8, 6, 5, 4, 5)

private const val RIDGE_JUMP_T = 0.40f
private const val RIDGE_APEX_T = 0.48f
private const val RIDGE_GLIDE_END_T = 0.68f
private const val RIDGE_LAND_T = 0.74f
private const val RIDGE_SHARD_T = 0.55f

private fun DemoSink.vpx(x: Int, y: Int, w: Int, h: Int, tone: Int) =
    box(x / RIDGE_SUB, y / RIDGE_SUB, w / RIDGE_SUB, h / RIDGE_SUB, tone)

/** Draws a real Ridge Runner sprite, merging equal horizontal runs like the game does. */
private fun DemoSink.ridgeSprite(sp: Sprite, x: Int, y: Int) {
    for (row in 0 until sp.height) {
        val cs = sp.cells[row]
        var c = 0
        while (c < sp.width) {
            val ch = cs[c]
            if (ch == '.') { c++; continue }
            var e = c + 1
            while (e < sp.width && cs[e] == ch) e++
            val tone = when (ch) { '#' -> TONE_FULL; 'o' -> TONE_PAPER; else -> TONE_MID }
            vpx(x + c, y + row, e - c, 1, tone)
            c = e
        }
    }
}

private fun demoRidgeRunner(t: Float, out: DemoSink) {
    val gy = RIDGE_GY
    // Parallax: far ridge slowest, mid hills next, ground fastest (matches the boulder).
    val farOff = (t * 9f).toInt()
    for (i in 0 until 18) out.vpx(i * 2, gy - 4 - RIDGE_FAR_H[(i + farOff) % 9], 2, RIDGE_FAR_H[(i + farOff) % 9], TONE_FAINT)
    val midOff = (t * 18f).toInt()
    for (i in 0 until 18) out.vpx(i * 2, gy - RIDGE_MID_H[(i + midOff) % 18], 2, RIDGE_MID_H[(i + midOff) % 18], TONE_LOW)
    val world = (t * RIDGE_SCROLL_PER_LOOP).toInt()
    out.vpx(0, gy, 36, 1, TONE_FULL)
    out.vpx(0, gy + 1, 36, 64 - gy - 1, TONE_FAINT)
    val tuftShift = world % 12
    for (k in -1 until 4) {
        out.vpx(k * 12 + 3 - tuftShift, gy + 4, 3, 1, TONE_MID)
        out.vpx(k * 12 + 9 - tuftShift, gy + 9, 2, 1, TONE_LOW)
    }

    // Boulder scrolls in from the right at ground speed.
    out.ridgeSprite(RidgeSprites.ROCK, 46 - world, gy - RidgeSprites.ROCK.height)

    // Shard hangs where the glide will reach it; it pops when collected.
    if (t < RIDGE_SHARD_T) {
        val bob = if (((t * 16f).toInt() and 1) == 0) 0 else 1
        out.ridgeSprite(RidgeSprites.SHARD, 54 - world, gy - 23 + bob)
    } else if (t < RIDGE_SHARD_T + 0.08f) {
        val k = ((t - RIDGE_SHARD_T) / 0.02f).toInt()
        out.vpx(14 - k, gy - 25 - k, 1, 1, TONE_FULL)
        out.vpx(19 + k, gy - 25 - k, 1, 1, TONE_FULL)
        out.vpx(14 - k, gy - 21 + k, 1, 1, TONE_MID)
        out.vpx(19 + k, gy - 21 + k, 1, 1, TONE_MID)
    }

    // Runner: run cycle, rise, glide over the boulder, fall, land.
    val h: Int = when {
        t < RIDGE_JUMP_T -> 0
        t < RIDGE_APEX_T -> {
            val s = seg(t, RIDGE_JUMP_T, RIDGE_APEX_T)
            (18f * (1f - (1f - s) * (1f - s))).roundToInt()
        }
        t < RIDGE_GLIDE_END_T -> (18f - 6f * seg(t, RIDGE_APEX_T, RIDGE_GLIDE_END_T)).roundToInt()
        t < RIDGE_LAND_T -> {
            val s = seg(t, RIDGE_GLIDE_END_T, RIDGE_LAND_T)
            (12f * (1f - s * s)).roundToInt()
        }
        else -> 0
    }
    val feetY = gy - h
    val shadowW = maxOf(3, 10 - h / 4)
    out.vpx(RIDGE_RUNNER_LEFT + 5 - shadowW / 2, gy + 2, shadowW, 1, TONE_LOW)
    when {
        t < RIDGE_JUMP_T || t >= RIDGE_LAND_T -> {
            val frame = (t * 40f).toInt() and 3
            out.ridgeSprite(if (frame % 2 == 0) RidgeSprites.RUN_TOP_A else RidgeSprites.RUN_TOP_B, RIDGE_RUNNER_LEFT, feetY - 14)
            out.ridgeSprite(RidgeSprites.RUN_LEGS[frame], RIDGE_RUNNER_LEFT, feetY - 4)
        }
        t < RIDGE_APEX_T -> out.ridgeSprite(RidgeSprites.RISE, RIDGE_RUNNER_LEFT, feetY - 14)
        t < RIDGE_GLIDE_END_T -> out.ridgeSprite(RidgeSprites.GLIDE, RIDGE_RUNNER_LEFT - 3, feetY - 11)
        else -> out.ridgeSprite(RidgeSprites.FALL, RIDGE_RUNNER_LEFT, feetY - 14)
    }
    // Landing dust.
    if (t >= RIDGE_LAND_T && t < RIDGE_LAND_T + 0.07f) {
        val k = ((t - RIDGE_LAND_T) / 0.024f).toInt()
        out.vpx(3 - k, gy - 2, 2, 1, TONE_LOW)
        out.vpx(1 - k, gy - 3 - k / 2, 1, 1, TONE_MID)
    }
}

// ---- TOWER STACK: swing, trimmed drop, perfect drop + regrow, camera rise ----

/** Same 4-sub-pixel-per-cell grid as Ridge Runner (36 x 64); a block is 3 sub px tall. */
private const val TOWER_BH = 3
private const val TOWER_TOP_Y = 22
private const val TOWER_BASE_BLOCKS = 15
private const val TOWER_DROP1_T = 0.30f
private const val TOWER_DROP2_T = 0.66f

/** Stepped ease-out lift of the camera by one block (0..3 sub px). */
private fun towerLift(p: Float): Int = (3f * (1f - (1f - p) * (1f - p))).roundToInt()

/** One tower block with a lit top edge and window dots; [flip] is the PERFECT palette flip. */
private fun DemoSink.towerBlock(x: Int, y: Int, w: Int, flip: Boolean = false) {
    if (flip) {
        vpx(x, y, w, TOWER_BH, TONE_FULL)
        vpx(x + 1, y + 1, w - 2, 1, TONE_PAPER)
        return
    }
    vpx(x, y, w, 1, TONE_MID)
    vpx(x, y + 1, w, TOWER_BH - 1, TONE_FULL)
    var wx = x + 2
    while (wx < x + w - 1) {
        vpx(wx, y + 1, 1, 1, TONE_PAPER)
        wx += 3
    }
}

private fun demoTowerStack(t: Float, out: DemoSink) {
    val cam = towerLift(seg(t, 0.34f, 0.44f)) + towerLift(seg(t, 0.74f, 0.84f))

    // Sky: clouds drift down at half the camera speed (parallax).
    out.vpx(2, 10 + cam / 2, 8, 2, TONE_FAINT)
    out.vpx(24, 30 + cam / 2, 9, 2, TONE_FAINT)
    out.vpx(6, 4 + cam / 2, 5, 1, TONE_FAINT)

    // A tall tower: the ground is far below the frame, so the loop seam only shows the top blocks.
    for (j in 0 until TOWER_BASE_BLOCKS) out.towerBlock(11, TOWER_TOP_Y + TOWER_BH * j + cam, 14)

    // Swing 1: the first block sweeps right, back, then drops 4 px too far right.
    if (t < TOWER_DROP1_T) {
        val x = if (t < 0.15f) (22f * t / 0.15f).toInt() else (22f - 7f * (t - 0.15f) / 0.15f).toInt()
        out.towerBlock(x, 15, 14)
    } else if (t < TOWER_DROP1_T + 0.03f) {
        out.towerBlock(15, if (t < TOWER_DROP1_T + 0.015f) 17 else 19, 14)
    } else {
        // Trimmed to the 10 px that overlap; the 4 px overhang tumbles away in stepped tones.
        out.towerBlock(15, 19 + cam, 10)
        val p = seg(t, 0.33f, 0.55f)
        if (p < 1f) {
            val px = 25 + (p * 9f).toInt()
            val py = 19 + (p * p * 44f).toInt() + cam
            val tone = if (p < 0.35f) TONE_FULL else if (p < 0.6f) TONE_MID else if (p < 0.85f) TONE_LOW else TONE_FAINT
            if (((p * 6f).toInt() and 1) == 0) out.vpx(px, py, 4, 3, tone) else out.vpx(px, py, 3, 4, tone)
        }
    }

    // Swing 2: a 10 px block sweeps out and homes in exactly on the tower: PERFECT.
    if (t >= 0.44f && t < TOWER_DROP2_T) {
        val x = if (t < 0.55f) (26f * (t - 0.44f) / 0.11f).toInt() else (26f - 11f * (t - 0.55f) / 0.11f).toInt()
        out.towerBlock(x, 12 + 3, 10)
    } else if (t >= TOWER_DROP2_T && t < TOWER_DROP2_T + 0.03f) {
        out.towerBlock(15, if (t < TOWER_DROP2_T + 0.015f) 14 + cam else 16 + cam, 10)
    } else if (t >= TOWER_DROP2_T + 0.03f) {
        val landed = TOWER_DROP2_T + 0.03f
        val flip = t < landed + 0.045f && (((t - landed) * 80f).toInt() and 1) == 0
        // Regrow: +4 px at the third perfect, the block widens around its centre.
        val grown = t >= landed + 0.04f
        val bx = if (grown) 13 else 15
        val bw = if (grown) 14 else 10
        out.towerBlock(bx, 16 + cam, bw, flip)
        // Expanding ring and sparks around the landing.
        val k = ((t - landed) / 0.035f).toInt()
        if (k in 0..3) {
            val tone = if (k < 2) TONE_LOW else TONE_FAINT
            val rl = 13 - k * 2
            val rr = 29 + k * 2
            val rt = 14 - k * 2 + cam
            val rb = 22 + k * 2 + cam
            out.vpx(rl, rt, rr - rl, 1, tone)
            out.vpx(rl, rb, rr - rl, 1, tone)
            out.vpx(rl, rt, 1, rb - rt, tone)
            out.vpx(rr - 1, rt, 1, rb - rt, tone)
            out.vpx(19 - k * 3, 13 - k * 2 + cam, 1, 1, TONE_FULL)
            out.vpx(21 + k * 3, 13 - k * 2 + cam, 1, 1, TONE_FULL)
        }
    }

    // Swing 3: the next block slides in from the left edge, ready for the loop to restart.
    if (t >= 0.90f) out.towerBlock(-14 + (14f * seg(t, 0.90f, 1f)).toInt(), 15, 14)
}

// ---- RALLY DUEL: serve, curved return, smash past the bot, point flash, countdown ----

private const val RALLY_SMASH_T = 0.52f
private const val RALLY_POINT_T = 0.64f

private fun rallyLerp(a: Int, b: Int, p: Float): Int = (a + (b - a) * p).toInt()

/** Ball centre (top-left of the 2 px ball) on the curved return, p = 0..1 from the bot to the player. */
private fun rallyCurveX(p: Float): Int = rallyLerp(27, 7, p)
private fun rallyCurveY(p: Float): Int = rallyLerp(26, 38, p) - (6f * sin(PI.toFloat() * p)).toInt()

private fun demoRallyDuel(t: Float, out: DemoSink) {
    // Walls, goal dots and the dashed centre line.
    out.vpx(1, 16, 34, 1, TONE_MID)
    out.vpx(1, 46, 34, 1, TONE_MID)
    for (k in 0 until 7) out.vpx(17, 18 + k * 4, 1, 2, TONE_FAINT)
    for (k in 0 until 7) {
        out.vpx(1, 18 + k * 4, 1, 2, TONE_FAINT)
        out.vpx(34, 18 + k * 4, 1, 2, TONE_FAINT)
    }

    // Scoreboard pips: you on the left (one more after the point), the bot on the right.
    val mine = 2 + if (t >= RALLY_POINT_T) 1 else 0
    for (i in 0 until mine) out.vpx(4 + i * 4, 9, 3, 3, TONE_FULL)
    for (i in 0 until 2) out.vpx(26 + i * 4, 9, 3, 3, TONE_FULL)
    if (t >= RALLY_POINT_T && t < RALLY_POINT_T + 0.08f && blinkOn(t, 40f)) {
        out.vpx(3 + (mine - 1) * 4, 8, 5, 5, TONE_MID)
        out.vpx(33, 18, 2, 28, TONE_MID)
    }

    // Paddles track the ball with a lag and settle back to centre for the loop seam.
    val playerY = when {
        t < 0.30f -> 31
        t < 0.50f -> rallyLerp(31, 38, seg(t, 0.30f, 0.50f))
        t < 0.58f -> 38
        else -> rallyLerp(38, 31, seg(t, 0.58f, 0.90f))
    }
    val botY = when {
        t < 0.06f -> 31
        t < 0.28f -> rallyLerp(31, 26, seg(t, 0.06f, 0.28f))
        t < 0.52f -> 26
        t < RALLY_POINT_T -> rallyLerp(26, 30, seg(t, 0.52f, RALLY_POINT_T))
        else -> rallyLerp(30, 31, seg(t, RALLY_POINT_T, 0.90f))
    }
    val kick = if (t >= RALLY_SMASH_T && t < RALLY_SMASH_T + 0.03f) 1 else 0
    out.vpx(4 - kick, playerY - 4, 2, 8, TONE_FULL)
    out.vpx(30 + if (t >= 0.28f && t < 0.32f) 1 else 0, botY - 4, 2, 8, TONE_FULL)

    // Ball.
    when {
        t >= 0.94f || t < 0.06f -> out.vpx(17, 30, 2, 2, TONE_FULL)
        t < 0.30f -> {
            val p = seg(t, 0.06f, 0.30f)
            out.vpx(rallyLerp(17, 27, p), rallyLerp(30, 26, p), 2, 2, TONE_FULL)
        }
        t < RALLY_SMASH_T -> {
            val p = seg(t, 0.30f, RALLY_SMASH_T)
            // Curved trail in three stepped tones.
            for (k in 3 downTo 1) {
                val q = (p - 0.045f * k).coerceAtLeast(0f)
                out.vpx(rallyCurveX(q), rallyCurveY(q), 2, 2, if (k == 1) TONE_MID else if (k == 2) TONE_LOW else TONE_FAINT)
            }
            out.vpx(rallyCurveX(p), rallyCurveY(p), 2, 2, TONE_FULL)
        }
        t < RALLY_POINT_T -> {
            val p = seg(t, RALLY_SMASH_T, RALLY_POINT_T)
            val x = rallyLerp(7, 33, p)
            // Smash flash and streak lines behind the fast ball.
            if (p < 0.2f) out.vpx(4, 33, 8, 10, TONE_LOW)
            out.vpx(x - 8, 37, 8, 1, TONE_MID)
            out.vpx(x - 6, 39, 6, 1, TONE_LOW)
            out.vpx(x - 6, 35, 6, 1, TONE_LOW)
            out.vpx(x, 37, 2, 2, TONE_FULL)
        }
        else -> Unit
    }

    // Serve countdown dots under the centre.
    if (t >= 0.72f && t < 0.94f) {
        val n = ((t - 0.72f) / 0.074f).toInt() + 1
        for (k in 0 until minOf(n, 3)) out.vpx(14 + k * 4, 36, 2, 2, TONE_MID)
    }
}
