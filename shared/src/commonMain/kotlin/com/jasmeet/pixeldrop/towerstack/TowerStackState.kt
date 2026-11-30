package com.jasmeet.pixeldrop.towerstack

enum class TowerStackPhase { Running, Paused, GameOver }

/** Stored / active power-ups. Ordinal doubles as the index into the unlock and weight tables. */
enum class TowerPowerUp(val label: String, val unlockFloor: Int, val weight: Int) {
    Slow("SLOW", 5, 30),
    Wide("WIDE", 8, 30),
    Snap("SNAP", 15, 22),
    Net("NET", 20, 18),
}

/** What the current block is doing. Input is accepted only while [Swinging]. */
enum class TowerStage { Swinging, Settling, Toppling }

/** Result of the most recent accepted drop, for effects and haptics. */
enum class DropOutcome { None, Perfect, Trimmed, Miss, NetSave }

/** Why the run ended: a sliver too thin to hold ([Tipped]) or nothing under the block at all ([Toppled]). */
enum class TowerCause { Tipped, Toppled }

/** Block look by height band; the renderer maps it to tones. */
enum class TowerSkin { Brick, Concrete, Glass, Gold }

/** One settled block. [x] is the left edge in virtual px. */
data class PlacedBlock(
    val floor: Int,
    val x: Float,
    val width: Float,
    val perfect: Boolean,
    val star: Boolean,
)

/** The block swinging above the tower for [floor]. [dir] is +1 right, -1 left. */
data class SwingBlock(
    val floor: Int,
    val x: Float,
    val width: Float,
    val dir: Int,
    val star: TowerPowerUp?,
)

data class TowerStackState(
    val score: Int,
    val floors: Int,
    val streak: Int,
    val bestCombo: Int,
    val tower: List<PlacedBlock>,
    val block: SwingBlock?,
    val stage: TowerStage,
    val stageMs: Long,
    val cameraY: Float,
    val cameraVel: Float,
    val swingClockMs: Long,
    val sweeps: Int,
    val burstCooldownMs: Long,
    val burstWarnMs: Long,
    val burstMs: Long,
    val windLevel: Float,
    val windAccumMs: Long,
    val gustPulses: Int,
    val stored: TowerPowerUp?,
    val lastUsed: TowerPowerUp?,
    val slowDrops: Int,
    val wideArmed: Boolean,
    val snapArmed: Boolean,
    val netArmed: Boolean,
    val lastStarType: TowerPowerUp?,
    val nextStarFloor: Int,
    val retry: Boolean,
    val retryStar: TowerPowerUp?,
    val aDown: Boolean,
    val sinceDropMs: Long,
    val lastOutcome: DropOutcome,
    val lastOffsetPx: Float,
    val lastTrimPx: Float,
    val lastTrimFraction: Float,
    val lastDropX: Float,
    val lastDropW: Float,
    val cause: TowerCause?,
    // ---- visual timers (simulated ms; frozen by pause) ----
    val animMs: Long,
    val landMs: Long,
    val flashMs: Long,
    val ringMs: Long,
    val popMs: Long,
    val popStreak: Int,
    val nearMissMs: Long,
    val shakeMs: Long,
    val levelBannerMs: Long,
    val useFlashMs: Long,
    val grantMs: Long,
    val rewardMs: Long,
    // ---- monotonic one-shot counters: the host fires SFX / haptics on increments ----
    val drops: Int,
    val perfects: Int,
    val trims: Int,
    val misses: Int,
    val nearMisses: Int,
    val powerUpsGained: Int,
    val swaps: Int,
    val powerUpsUsed: Int,
    val levelUps: Int,
    val netSaves: Int,
    val windPulses: Int,
    val windRewards: Int,
    val phase: TowerStackPhase = TowerStackPhase.Running,
) {
    /** 1-based level; every 10 floors is a level. */
    val level: Int get() = floors / TS_LEVEL_FLOORS + 1
    val multiplier: Int get() = towerMultiplier(streak)
    /** World height of the top of the tower (slab included), px. */
    val topHeight: Float get() = TS_SLAB_H + floors * TS_BLOCK_H
    /** Left edge and width of the surface the next block lands on. */
    val topX: Float get() = tower.lastOrNull()?.x ?: TS_BASE_X
    val topWidth: Float get() = tower.lastOrNull()?.width ?: TS_BASE_W
    /** Floor number of the block being (or about to be) swung. */
    val nextFloor: Int get() = floors + 1
    val gustActive: Boolean get() = isGustFloor(nextFloor)
    val gustWarning: Boolean get() = isGustWarningFloor(nextFloor)
    val slowActive: Boolean get() = slowDrops > 0
    val burstWarning: Boolean get() = burstWarnMs > 0L
    val burstActive: Boolean get() = burstMs > 0L
    val skin: TowerSkin get() = towerSkin(floors)
    val skyBand: Int get() = towerSkyBand(floors)
}

// ---- World (virtual px, 96 x 160) ----
const val TS_FIELD_W = 96f
const val TS_FIELD_H = 160f
const val TS_BLOCK_H = 6f
const val TS_START_W = 44f
/** Ground line, screen y at camera 0. */
const val TS_GROUND_Y = 148f
const val TS_SLAB_H = 8f
const val TS_BASE_W = 44f
const val TS_BASE_X = (TS_FIELD_W - TS_BASE_W) / 2f
/** Where the top block sits on screen: 65% of the field height up from the bottom. */
const val TS_TOP_TARGET_Y = TS_FIELD_H * 0.35f
/** Gap between the swinging block and the tower top. */
const val TS_HOVER = 4f
const val TS_TOWER_KEEP = 48
const val TS_LEVEL_FLOORS = 10

// ---- Difficulty ----
const val TS_TABLE_FLOORS = 60
const val TS_SPEED_START = 55f
const val TS_SPEED_END = 108f
/** Hard clamp of every cruise (non-burst) speed, px/s. */
const val TS_SWING_CAP = 130f
const val TS_BURST_CAP = 200f
const val TS_TOL_START = 3.0f
const val TS_TOL_END = 1.5f
const val TS_TOL_END_FLOOR = 40
const val TS_TOL_MIN = 1.0f
const val TS_FAIR_WINDOW_MS = 35L
const val TS_MIN_OVERLAP = 2f
const val TS_WOBBLE_FLOOR = 12
const val TS_EDGE_FLOOR = 25
const val TS_BURST_FLOOR = 40
const val TS_WOBBLE_AMP = 0.15f
const val TS_WOBBLE_PERIOD_MS = 1_400L
const val TS_EDGE_ACCEL = 0.20f
const val TS_BURST_MULT = 1.7f
const val TS_BURST_WARN_MS = 400L
const val TS_BURST_MS = 600L
const val TS_BURST_GAP_MIN_MS = 2_500L
const val TS_BURST_GAP_SPAN_MS = 2_000L
const val TS_BREATHER_MULT = 0.7f
const val TS_SLOW_MULT = 0.5f
const val TS_GUST_PEAK = 0.20f

/** One row of the difficulty table; the whole curve is data. */
data class FloorSpec(
    val floor: Int,
    val baseSpeed: Float,
    /** Nominal perfect half-window in px (the fairness floor may widen it). */
    val nominalTolerance: Float,
    val wobble: Boolean,
    val edgeAccel: Boolean,
    val burst: Boolean,
)

/** Difficulty by floor (row 0 = floor 1), clamped to the last row past floor 60. */
val TS_FLOOR_TABLE: List<FloorSpec> = List(TS_TABLE_FLOORS) { i ->
    val f = i + 1
    val speedT = i / (TS_TABLE_FLOORS - 1f)
    val tolT = ((f - 1) / (TS_TOL_END_FLOOR - 1f)).coerceAtMost(1f)
    FloorSpec(
        floor = f,
        baseSpeed = TS_SPEED_START + (TS_SPEED_END - TS_SPEED_START) * speedT,
        nominalTolerance = maxOf(TS_TOL_MIN, TS_TOL_START + (TS_TOL_END - TS_TOL_START) * tolT),
        wobble = f >= TS_WOBBLE_FLOOR,
        edgeAccel = f >= TS_EDGE_FLOOR,
        burst = f >= TS_BURST_FLOOR,
    )
}

fun floorSpec(floor: Int): FloorSpec = TS_FLOOR_TABLE[floor.coerceIn(1, TS_TABLE_FLOORS) - 1]

/** Every 10th floor closes a level with a wind gust: the blocks for floors 8, 9 and 10 of each level. */
fun isGustFloor(floor: Int): Boolean = floor >= 8 && (floor % 10 == 8 || floor % 10 == 9 || floor % 10 == 0)

/** The block before the gust (floor 7 of each level) flashes a WIND warning. */
fun isGustWarningFloor(floor: Int): Boolean = floor >= 7 && floor % 10 == 7

/** First block of a level after the first: swings slower for one floor. */
fun isBreatherFloor(floor: Int): Boolean = floor > 1 && floor % 10 == 1

/** Two incommensurate sines, bounded to [0.8, 1.2]; the swing clock keeps it deterministic. */
fun gustJitter(clockMs: Long): Float {
    val a = 6.2831855f * (clockMs % 520L) / 520f
    val b = 6.2831855f * (clockMs % 230L) / 230f
    return 1f + 0.12f * kotlin.math.sin(a) + 0.08f * kotlin.math.sin(b)
}

/**
 * Cruise swing speed (px/s) of the block for [floor]: base speed times the
 * cumulative pattern multipliers, hard-clamped to [TS_SWING_CAP]. [progress]
 * is how far the block is through its current sweep (0 at the start edge).
 */
fun towerCruiseSpeed(floor: Int, clockMs: Long, sweeps: Int, progress: Float): Float {
    val spec = floorSpec(floor)
    var m = 1f
    if (spec.wobble) {
        m *= 1f + TS_WOBBLE_AMP * kotlin.math.sin(6.2831855f * (clockMs % TS_WOBBLE_PERIOD_MS) / TS_WOBBLE_PERIOD_MS)
    }
    if (spec.edgeAccel && sweeps % 2 == 1) m *= 1f + TS_EDGE_ACCEL * progress.coerceIn(0f, 1f)
    if (isGustFloor(floor)) m *= gustJitter(clockMs)
    if (isBreatherFloor(floor)) m *= TS_BREATHER_MULT
    return minOf(spec.baseSpeed * m, TS_SWING_CAP)
}

/** Final speed after the slow power-up and a burst; a burst may exceed the cruise cap up to [TS_BURST_CAP]. */
fun towerSwingSpeed(cruise: Float, slow: Boolean, burst: Boolean): Float {
    var v = cruise
    if (slow) v *= TS_SLOW_MULT
    if (burst) v *= TS_BURST_MULT
    return minOf(v, if (burst) TS_BURST_CAP else TS_SWING_CAP)
}

/** Upper bound of [towerCruiseSpeed] for [floor] over every clock/sweep/progress value. */
fun maxCruiseSpeed(floor: Int): Float {
    val spec = floorSpec(floor)
    var m = 1f
    if (spec.wobble) m *= 1f + TS_WOBBLE_AMP
    if (spec.edgeAccel) m *= 1f + TS_EDGE_ACCEL
    if (isGustFloor(floor)) m *= 1f + TS_GUST_PEAK
    if (isBreatherFloor(floor)) m *= TS_BREATHER_MULT
    return minOf(spec.baseSpeed * m, TS_SWING_CAP)
}

/**
 * Effective perfect half-window in px: the nominal table value, widened just
 * enough that the block crosses the whole window (both sides) for at least
 * [TS_FAIR_WINDOW_MS] at its fastest cruise speed. Never below 1 px.
 */
fun perfectTolerance(floor: Int): Float {
    val fairness = maxCruiseSpeed(floor) * (TS_FAIR_WINDOW_MS / 2000f)
    return maxOf(floorSpec(floor).nominalTolerance, fairness, TS_TOL_MIN)
}

/** Milliseconds the block spends inside the full perfect window at its fastest cruise speed. */
fun perfectWindowMs(floor: Int): Float = 2f * perfectTolerance(floor) / maxCruiseSpeed(floor) * 1000f

// ---- Combo ----
const val TS_REGROW_EVERY = 3
const val TS_REGROW_PX = 2f
const val TS_WIDE_PX = 8f
const val TS_SNAP_FRACTION = 0.4f
const val TS_STAR_MIN_OVERLAP = 0.6f
const val TS_NEAR_MISS_FACTOR = 2f

/** Score multiplier by streak band: 0-2 x1, 3-5 x2, 6-8 x3, 9-11 x4, 12+ x5. */
fun towerMultiplier(streak: Int): Int = (streak.coerceAtLeast(0) / 3 + 1).coerceAtMost(5)

/** Streaks that pay the long resonant haptic. */
fun isStreakMilestone(streak: Int): Boolean = streak == 3 || streak == 6 || streak == 9 || streak == 12

// ---- Scoring ----
const val TS_FLOOR_SCORE = 10
const val TS_PERFECT_BONUS = 25
const val TS_STAR_PERFECT_BONUS = 50
const val TS_WIND_REWARD = 150
const val TS_WIND_REWARD_FULL_SLOT = 100
val TS_MILESTONE_FLOORS = intArrayOf(10, 25, 50, 75, 100)

fun milestoneBonus(floor: Int): Int = if (TS_MILESTONE_FLOORS.contains(floor)) floor * 10 else 0

// ---- Power-ups ----
const val TS_FIRST_STAR_FLOOR = 5
const val TS_STAR_GAP_MIN = 6
const val TS_STAR_GAP_SPAN = 3
const val TS_SLOW_DROPS = 5

/**
 * Star block type for [floor]: weighted over the unlocked types, never the type
 * already stored, and (when another type remains) never the last one offered.
 * Null means nothing is eligible, so the star is skipped.
 */
fun towerStarChoice(floor: Int, stored: TowerPowerUp?, last: TowerPowerUp?, randomInt: (Int) -> Int): TowerPowerUp? {
    var pool = TowerPowerUp.entries.filter { it.unlockFloor <= floor && it != stored }
    if (pool.size > 1 && last != null) pool = pool.filter { it != last }
    if (pool.isEmpty()) return null
    var total = 0
    for (p in pool) total += p.weight
    var roll = randomInt(total)
    for (p in pool) {
        if (roll < p.weight) return p
        roll -= p.weight
    }
    return pool.last()
}

// ---- Bands ----
/** Sky band 0..3: day (floors 0-19), dusk (20-39), night (40-59), space (60+). */
fun towerSkyBand(floors: Int): Int = (floors / 20).coerceAtMost(3)

/** Skin: brick under 20, concrete 20-39, glass 40-49, gold from 50. */
fun towerSkin(floors: Int): TowerSkin = when {
    floors < 20 -> TowerSkin.Brick
    floors < 40 -> TowerSkin.Concrete
    floors < 50 -> TowerSkin.Glass
    else -> TowerSkin.Gold
}

// ---- Timing / feel ----
const val TS_MAX_DELTA_MS = 100L
const val TS_DEBOUNCE_MS = 40L
const val TS_SETTLE_MS = 180L
const val TS_NET_SETTLE_MS = 320L
const val TS_TOPPLE_MS = 650L
const val TS_LAND_MS = 160L
const val TS_FLASH_MS = 160L
const val TS_RING_MS = 420L
const val TS_POP_MS = 800L
const val TS_NEAR_MS = 300L
const val TS_SHAKE_MS = 350L
const val TS_LEVEL_BANNER_MS = 1_400L
const val TS_USE_FLASH_MS = 320L
const val TS_GRANT_MS = 600L
const val TS_REWARD_MS = 1_400L
const val TS_WIND_PULSE_MS = 350L
const val TS_WIND_MAX_PULSES = 8
const val TS_WIND_RAMP_MS = 600f
const val TS_CAMERA_SMOOTH_S = 0.35f
const val TS_PARTICLE_CAPACITY = 96
const val TS_PIECE_CAPACITY = 12
