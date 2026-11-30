package com.jasmeet.pixeldrop.ridgerunner

enum class RidgeRunnerPhase { Running, Paused, GameOver }

/** Hazard families. Each demands a different answer: jump, duck, jump + glide,
 *  or duck / high jump. */
enum class ObstacleKind { Rock, Branch, Pit, Bat }

enum class RidgePickupKind { Shard, Shield }

/** Sprite pose the renderer picks; derived from state so pause freezes it. */
enum class RunnerPose { Run, Rise, Fall, Glide, Duck, Hit }

/**
 * One hazard on the ridge. [x] is the left edge in virtual px, [width] its
 * footprint. [minSep] is the smallest vertical gap (vpx) the runner has had
 * while overlapping it horizontally; a clean pass with a small value earns the
 * near-miss. [resolved] latches once the obstacle has been judged.
 */
data class Obstacle(
    val id: Int,
    val kind: ObstacleKind,
    val x: Float,
    val width: Float,
    /** Bat bob clock, ms. */
    val phaseMs: Long = 0L,
    val minSep: Float = Float.MAX_VALUE,
    val resolved: Boolean = false,
)

data class RidgePickup(
    val id: Int,
    val kind: RidgePickupKind,
    val x: Float,
    /** Bottom edge above the ground, vpx. */
    val heightPx: Float,
)

data class RidgeRunnerState(
    val score: Int,
    /** Total scroll in vpx; HUD/game-over show it as meters (/10). */
    val distancePx: Float,
    /** 1-based, uncapped. Difficulty caps at [RIDGE_MAX_LEVEL] via [levelSpec]. */
    val level: Int,
    val levelDistancePx: Float,
    val lives: Int,
    /** Runner feet above the ground, vpx (0 = standing). */
    val heightPx: Float,
    /** Vertical speed in px/s, positive = rising. */
    val velY: Float,
    /** Whether A is physically down (drives variable jump + glide). */
    val aHeld: Boolean,
    val jumpAgeMs: Long,
    val jumpBufferMs: Long,
    val duckMs: Long,
    val fastFalling: Boolean,
    val gliding: Boolean,
    val glideMeter: Float,
    /** -1 slower, 0 none, +1 faster; latched for [RIDGE_NUDGE_HOLD_MS]. */
    val nudgeDir: Int,
    val nudgeMs: Long,
    val combo: Int,
    val comboMs: Long,
    val bestCombo: Int,
    val shield: Boolean,
    val invulMs: Long,
    /** While positive the world is frozen on the killing collision. */
    val hitFreezeMs: Long,
    val hitObstacleId: Int,
    val lastHitKind: ObstacleKind?,
    val obstacles: List<Obstacle>,
    val pickups: List<RidgePickup>,
    /** Scroll still needed before the next group spawns, vpx. */
    val pendingGapPx: Float,
    val groupsSpawned: Int,
    /** Simulated-time clock for sprite frames and tufts; frozen by pause and hit-freeze. */
    val animMs: Long,
    // Visual timers: keep counting through the hit freeze so the impact plays.
    val shakeMs: Long,
    val flashMs: Long,
    val levelBannerMs: Long,
    // Monotonic one-shot counters: the host fires SFX on increments.
    val jumpsMade: Int,
    val nearMisses: Int,
    val hits: Int,
    val pickupsCollected: Int,
    val levelUps: Int,
    val phase: RidgeRunnerPhase = RidgeRunnerPhase.Running,
) {
    val grounded: Boolean get() = heightPx <= 0f && velY <= 0f
    val isDucking: Boolean get() = grounded && duckMs > 0L
    /** Score multiplier: x1 at combo 0 up to x6 at [RIDGE_COMBO_MAX]. */
    val multiplier: Int get() = 1 + combo
    /** Ridge storm: the opening stretch of every 4th level. */
    val stormActive: Boolean
        get() = level % RIDGE_STORM_EVERY == 0 && levelDistancePx < RIDGE_STORM_LENGTH_PX
    val distanceMeters: Int get() = (distancePx / 10f).toInt()
}

/** Pose from state alone so pause and hit-freeze freeze the animation too. */
fun RidgeRunnerState.pose(): RunnerPose = when {
    hitFreezeMs > 0L -> RunnerPose.Hit
    !grounded -> when {
        gliding -> RunnerPose.Glide
        velY > 0f -> RunnerPose.Rise
        else -> RunnerPose.Fall
    }
    isDucking -> RunnerPose.Duck
    else -> RunnerPose.Run
}

/** Run-cycle frame 0..3 advanced by simulated time. */
fun RidgeRunnerState.runFrame(): Int = ((animMs / RIDGE_RUN_FRAME_MS) % RIDGE_RUN_FRAMES).toInt()

/** One row of the difficulty table; the whole curve is data. */
data class LevelSpec(
    val speedPxPerSec: Float,
    val gapMinMs: Long,
    val gapMaxMs: Long,
    val kinds: List<ObstacleKind>,
    /** Chance (0..100) that a non-pit group is followed by a second hazard. */
    val pairPercent: Int,
)

private val K1 = listOf(ObstacleKind.Rock)
private val K2 = listOf(ObstacleKind.Rock, ObstacleKind.Branch)
private val K3 = listOf(ObstacleKind.Rock, ObstacleKind.Branch, ObstacleKind.Pit)
private val K5 = listOf(ObstacleKind.Rock, ObstacleKind.Branch, ObstacleKind.Pit, ObstacleKind.Bat)

/** Difficulty by level (row 0 = level 1). Capped at the last row. */
val RIDGE_LEVELS: List<LevelSpec> = listOf(
    LevelSpec(62f, 2_600, 3_400, K1, 0),
    LevelSpec(68f, 2_400, 3_200, K2, 0),
    LevelSpec(74f, 2_200, 3_000, K3, 0),
    LevelSpec(80f, 2_000, 2_700, K3, 0),
    LevelSpec(86f, 1_900, 2_500, K5, 0),
    LevelSpec(92f, 1_800, 2_400, K5, 20),
    LevelSpec(98f, 1_700, 2_300, K5, 25),
    LevelSpec(104f, 1_600, 2_100, K5, 30),
    LevelSpec(110f, 1_500, 2_000, K5, 35),
    LevelSpec(114f, 1_450, 1_900, K5, 40),
    LevelSpec(118f, 1_400, 1_850, K5, 40),
    LevelSpec(122f, 1_350, 1_800, K5, 40),
)

const val RIDGE_MAX_LEVEL = 12

fun levelSpec(level: Int): LevelSpec = RIDGE_LEVELS[(level.coerceAtLeast(1) - 1).coerceAtMost(RIDGE_MAX_LEVEL - 1)]

// ---- World (virtual px, 160 x 150) ----
const val RIDGE_WORLD_W = 160f
const val RIDGE_WORLD_H = 150f
const val RIDGE_GROUND_Y = 118f
/** Fixed runner column (center x). */
const val RIDGE_RUNNER_X = 38f
const val RIDGE_RUNNER_HALF_W = 3.5f
const val RIDGE_STAND_H = 13f
const val RIDGE_DUCK_H = 7f
/** Hazards appear this far past the right edge; the edge warning tick shows meanwhile. */
const val RIDGE_TELEGRAPH_LEAD = 24f
const val RIDGE_SPAWN_X = RIDGE_WORLD_W + RIDGE_TELEGRAPH_LEAD

// ---- Obstacle geometry (vpx) ----
const val RIDGE_ROCK_W = 9f
const val RIDGE_ROCK_H = 8f
const val RIDGE_BRANCH_W = 14f
/** Height of the underside of a hanging branch above the ground. */
const val RIDGE_BRANCH_BOTTOM = 12f
const val RIDGE_BRANCH_TOP = 200f
const val RIDGE_BAT_W = 10f
const val RIDGE_BAT_H = 6f
const val RIDGE_BAT_LOW = 11f
const val RIDGE_BAT_BOB = 6f
const val RIDGE_BAT_PERIOD_MS = 900L
/** Pit width in ms of running at the level's own speed. */
const val RIDGE_PIT_WIDTH_MS = 740f
/** Pit edge forgiveness: feet must be this far inside the pit to fall. */
const val RIDGE_PIT_EDGE_FORGIVE = 3f
const val RIDGE_PICKUP_SIZE = 6f

// ---- Runner physics ----
/** px/s^2 */
const val RIDGE_GRAVITY = 640f
/** px/s */
const val RIDGE_JUMP_VELOCITY = 190f
const val RIDGE_JUMP_CUT_MULT = 2.8f
const val RIDGE_JUMP_MIN_HOLD_MS = 60L
const val RIDGE_JUMP_BUFFER_MS = 100L
/** Terminal fall speed while gliding, px/s. */
const val RIDGE_GLIDE_FALL = 34f
const val RIDGE_FAST_FALL = 260f
const val RIDGE_GLIDE_METER_MAX = 100f
/** Meter units per second while gliding. */
const val RIDGE_GLIDE_BURN_PER_SEC = 40f
const val RIDGE_GLIDE_REFILL_NEAR_MISS = 30f
const val RIDGE_GLIDE_GROUND_REGEN_PER_SEC = 12f
const val RIDGE_DUCK_HOLD_MS = 360L
const val RIDGE_NUDGE_HOLD_MS = 330L
const val RIDGE_NUDGE_SPEED_FRACTION = 0.18f
const val RIDGE_NUDGE_SCORE_FAST = 1.5f
const val RIDGE_NUDGE_SCORE_SLOW = 0.75f

// ---- Fairness ----
const val RIDGE_MIN_REACTION_MS = 300L
/** Lowest allowed spawn gap anywhere in the game, ms at the level's speed. */
const val RIDGE_MIN_FAIR_GAP_MS = 1_150L
const val RIDGE_PAIR_GAP_MS = 1_200L
const val RIDGE_STORM_EVERY = 4
const val RIDGE_STORM_LENGTH_PX = 900f
const val RIDGE_STORM_GAP_MIN_MS = 1_400L
const val RIDGE_STORM_GAP_MAX_MS = 1_800L
const val RIDGE_STORM_BREATHER_MS = 3_000L
const val RIDGE_LEVEL_BREATHER_MS = 2_600L
const val RIDGE_FIRST_GAP_MS = 1_000L
const val RIDGE_LEVEL_LENGTH_PX = 1_500f

// ---- Lives / hits ----
const val RIDGE_START_LIVES = 3
const val RIDGE_HIT_FREEZE_MS = 300L
const val RIDGE_INVULN_MS = 1_500L
const val RIDGE_SHIELD_INVULN_MS = 900L

// ---- Scoring ----
/** Scrolled vpx per distance point. */
const val RIDGE_PX_PER_POINT = 8f
const val RIDGE_NEAR_MISS_PX = 4f
const val RIDGE_NEAR_MISS_SCORE = 50
const val RIDGE_SHARD_SCORE = 25
const val RIDGE_LEVEL_UP_SCORE = 100
const val RIDGE_COMBO_MAX = 5
const val RIDGE_COMBO_STEP_MS = 4_000L
const val RIDGE_SHARD_CHANCE_PERCENT = 55
const val RIDGE_SHIELD_EVERY_GROUPS = 8

// ---- Timing / feel ----
const val RIDGE_MAX_DELTA_MS = 100L
const val RIDGE_RUN_FRAME_MS = 90L
const val RIDGE_RUN_FRAMES = 4L
const val RIDGE_SHAKE_MS = 350L
const val RIDGE_FLASH_MS = 120L
const val RIDGE_LEVEL_FLASH_MS = 100L
const val RIDGE_LEVEL_BANNER_MS = 1_400L
const val RIDGE_PARTICLE_CAPACITY = 96

/** Full-hold jump air time in ms, derived from the physics constants. */
const val RIDGE_JUMP_AIR_MS = 2f * RIDGE_JUMP_VELOCITY / RIDGE_GRAVITY * 1000f
