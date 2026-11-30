package com.jasmeet.pixeldrop.rallyduel

enum class RallyDuelPhase { Running, Paused, GameOver }

/**
 * Where the run is inside the match flow. Only [Play] simulates the ball.
 * [Victory] is the LADDER CLEARED screen: entered once per run after the first ZENITH
 * (rank 8) boss-defeat sequence and left by A (ENDLESS CUP) or B (finish the run as a win).
 */
enum class RallyStage { Intro, Serve, Play, PointPause, PhaseBanner, BossDefeat, MatchWon, Strip, SecondWind, RunOver, Victory }

/** Who touched / owns something. */
const val RD_NONE = 0
const val RD_PLAYER = 1
const val RD_BOT = 2

enum class BossKind { None, Mid, Final }

/** Mid-match pick-ups. [unlockRank] is the first ladder rank that can spawn it. */
enum class RallyPowerUp(val label: String, val unlockRank: Int, val durationMs: Long) {
    Big("BIG", 1, 10_000L),
    Multi("MULTI", 2, 8_000L),
    Shrink("SHRINK", 3, 10_000L),
    Slow("SLOW", 4, 6_000L),
    Freeze("FREEZE", 6, 1_200L),
}

/** Portrait mood of the opponent corner mini. */
const val RD_MOOD_NEUTRAL = 0
const val RD_MOOD_SMIRK = 1
const val RD_MOOD_WINCE = 2

/** [RallyDuelState.lastPlayerHitKind]. */
const val RD_HIT_NORMAL = 0
const val RD_HIT_SMASH = 1
const val RD_HIT_CURVE = 2
const val RD_HIT_BOTH = 3

/** [RallyDuelState.matchResult]. */
const val RD_RESULT_NONE = 0
const val RD_RESULT_WON = 1
const val RD_RESULT_LOST = 2

/**
 * One opponent. Everything the bot does and every line the intro card prints
 * come from this data, so the ladder is tested as a table. [strong]/[weak]
 * are the intro-card lines; each one is backed by a real mechanic named in its
 * comment in [RD_LADDER].
 */
data class OpponentSpec(
    val rank: Int,
    val name: String,
    val title: String,
    val speed: Float,
    val reactionMs: Long,
    val aimError: Float,
    val smashPct: Int,
    val curvePct: Int,
    val strong: List<String>,
    val weak: List<String>,
    val tip: String,
    val boss: BossKind = BossKind.None,
    /** Bot paddle length multiplier. */
    val paddleScale: Float = 1f,
    /** Extra ball speed on this bot's returns (1.1 = +10%). */
    val returnBonus: Float = 1f,
    /** Aim error multiplier against a curving ball. */
    val aimMulCurve: Float = 1f,
    /** Aim error multiplier against a smashed ball. */
    val aimMulSmash: Float = 1f,
    /** Reaction delay multiplier against a smashed ball. */
    val reactMulSmash: Float = 1f,
    /** The bot cannot move this long after one of its own smashes. */
    val ownSmashRecoverMs: Long = 0L,
    /** Points to win the match (cap is [RD_WIN_MARGIN] more). */
    val target: Int = RD_MATCH_POINTS,
    /** Chance (percent) per approach that the bot misjudges the ball and aims clean off its paddle. */
    val blunderPct: Int = 0,
    /** Ball speed gain per return, the cap and the serve speed for this match (early ranks are gentler). */
    val ramp: Float = RD_SPEED_RAMP,
    val ballCap: Float = RD_BALL_CAP,
    val serveSpeed: Float = RD_SERVE_SPEED,
) {
    val isBoss: Boolean get() = boss != BossKind.None
    val winCap: Int get() = target + RD_WIN_MARGIN
}

// ---- Field (virtual px, 160 x 150) ----
const val RD_FIELD_W = 160f
const val RD_FIELD_H = 150f
const val RD_COURT_L = 4f
const val RD_COURT_R = 156f
const val RD_COURT_T = 28f
const val RD_COURT_B = 148f
const val RD_COURT_MID_Y = (RD_COURT_T + RD_COURT_B) / 2f
const val RD_PLAYER_X = 14f
const val RD_BOT_X = 146f
const val RD_PADDLE_W = 4f
const val RD_PADDLE_H = 26f
const val RD_BALL_SIZE = 4f
const val RD_BALL_R = RD_BALL_SIZE / 2f
/** Where the ball turns around: the paddle faces. */
const val RD_PLAYER_FACE = RD_PLAYER_X + RD_PADDLE_W / 2f
const val RD_BOT_FACE = RD_BOT_X - RD_PADDLE_W / 2f

// ---- Ball ----
const val RD_SERVE_SPEED = 110f
const val RD_BALL_CAP = 260f
const val RD_SMASH_CAP = 300f
const val RD_SPEED_RAMP = 1.06f
const val RD_MAX_ANGLE_DEG = 55f
const val RD_SERVE_ANGLE_DEG = 25
const val RD_SMASH_MULT = 1.4f
const val RD_SMASH_FLATTEN = 0.5f
const val RD_SMASH_WINDOW_MS = 120L
const val RD_SMASH_COOLDOWN_MS = 2_000L
const val RD_CURVE_ARM_MS = 350L
const val RD_CURVE_RETRO_MS = 120L
const val RD_CURVE_MS = 600L
const val RD_CURVE_ACCEL = 90f
const val RD_CURVE_COOLDOWN_MS = 1_200L
const val RD_SWEET_PX = 3f
const val RD_SWEET_BONUS = 10
const val RD_SMASH_WIN_BONUS = 50
const val RD_POINT_SCORE = 100
const val RD_MATCH_BONUS = 500
const val RD_BOSS_BONUS = 1_000

// ---- Paddle ----
const val RD_PLAYER_SPEED = 150f
const val RD_PADDLE_ACCEL_MS = 90f
const val RD_MAX_DELTA_MS = 100L
const val RD_STEP_MS = 8L
const val RD_BIG_FACTOR = 1.3f
const val RD_SHRINK_FACTOR = 0.7f
const val RD_SLOW_FACTOR = 0.75f
const val RD_MIN_PADDLE_H = 10f

// ---- Match flow ----
const val RD_MATCH_POINTS = 7
const val RD_WIN_MARGIN = 2
const val RD_SERVE_MS = 700L
const val RD_SERVE_STEP_MS = 233L
const val RD_POINT_PAUSE_MS = 800L
const val RD_INTRO_MS = 1_600L
const val RD_INTRO_SKIP_MIN_MS = 150L
const val RD_WARNING_MS = 1_400L
const val RD_FIGHT_LOCK_MS = 1_500L
const val RD_BOSS_INTRO_TIMEOUT_MS = 20_000L
const val RD_MATCH_WON_MS = 1_400L
const val RD_BOSS_DEFEAT_MS = 2_400L
const val RD_STRIP_MS = 1_800L
/** The LADDER CLEARED screen ignores A / B for this long, so a button mash during the explosion cannot skip it. */
const val RD_VICTORY_LOCK_MS = 1_200L
/** Bosses on the ladder (BULWARK and ZENITH): the "BOSSES DOWN n/2" stat. */
const val RD_LADDER_BOSSES = 2
const val RD_SECOND_WIND_MS = 1_400L
const val RD_RUN_OVER_MS = 1_100L
const val RD_PHASE_BANNER_MS = 1_300L
const val RD_SLOWMO_MS = 600L
const val RD_SLOWMO_SCALE = 0.35f
const val RD_WINS_PER_WIND = 2
const val RD_WIND_REPLAY_POINTS = 3
const val RD_LADDER_RANKS = 8
const val RD_MILESTONE_A = 10
const val RD_MILESTONE_B = 20

// ---- Power-ups ----
const val RD_PU_SPAWN_MIN_MS = 12_000
const val RD_PU_SPAWN_SPAN_MS = 6_000
const val RD_PU_NO_SPAWN_AFTER_SERVE_MS = 3_000L
const val RD_PU_LIFETIME_MS = 10_000L
const val RD_PU_BOX = 8f
const val RD_PU_DRIFT = 6f
/** Boss fights: the player's power-ups come this much more often. */
const val RD_PU_BOSS_FREQ = 1.5f

// ---- Fairness floors (bots) ----
const val RD_MIN_REACTION_MS = 140L
const val RD_MIN_AIM_ERROR = 3f
const val RD_ENDLESS_SPEED_STEP = 6f
const val RD_ENDLESS_REACTION_STEP = 4L
const val RD_ENDLESS_SPEED_MAX = 230f

// ---- BULWARK (mid boss) ----
const val RD_WEAK_SPOT_PX = 8f
const val RD_WEAK_PERIOD_MS = 2_500L
const val RD_WEAK_TELEGRAPH_MS = 400L
const val RD_CRACK_MS = 8_000L
const val RD_CRACK_FACTOR = 0.6f
const val RD_CRACK_STUN_FLASH_MS = 500L

// ---- ZENITH (final boss) ----
const val RD_TWIN_H = 14f
const val RD_TWIN_GAP = 18f
const val RD_TWIN_SPLIT_GAP = 30f
const val RD_TWIN_SPLIT_MS = 1_500L
const val RD_CORE_RALLY = 6
const val RD_CORE_MS = 3_000L
const val RD_CORE_HALF = 4f
const val RD_CORE_TWIN_DEPTH = 7f
const val RD_STUN_MS = 1_200L
const val RD_OVERHEAT_MS = 1_500L
const val RD_OVERDRIVE_SPEED = 1.2f
const val RD_PHASE2_AT = 3
const val RD_PHASE3_AT = 6
const val RD_ZENITH_RANK = 8
const val RD_BULWARK_RANK = 4

/** Boss phase (1..3) from the player's points; 0 outside ZENITH. */
fun zenithPhaseFor(playerPts: Int): Int = if (playerPts >= RD_PHASE3_AT) 3 else if (playerPts >= RD_PHASE2_AT) 2 else 1

/** Rally length multiplier bands: 0-4 x1, 5-9 x2, 10-14 x3, 15-19 x4, 20+ x5. */
fun rallyMultiplier(rally: Int): Int = (rally.coerceAtLeast(0) / 5 + 1).coerceAtMost(5)

/** Points of a won point: base x multiplier. Smash and sweet-spot bonuses are added separately. */
fun pointValue(rally: Int): Int = RD_POINT_SCORE * rallyMultiplier(rally)

/**
 * Who has won a match at [mine]:[theirs], or [RD_NONE]. First to [target]
 * wins by two, capped: the first to [target] + [RD_WIN_MARGIN] wins outright.
 */
fun matchWinner(playerPts: Int, botPts: Int, target: Int): Int {
    val cap = target + RD_WIN_MARGIN
    return when {
        playerPts >= cap -> RD_PLAYER
        botPts >= cap -> RD_BOT
        playerPts >= target && playerPts - botPts >= 2 -> RD_PLAYER
        botPts >= target && botPts - playerPts >= 2 -> RD_BOT
        else -> RD_NONE
    }
}

private fun line(vararg l: String): List<String> = l.toList()

/**
 * The ladder as data (ranks 1..8). Mechanics behind the intro-card lines:
 *  ROOKIE  strong: paddle x1.2; weak: speed 90.
 *  WALL    strong: paddle x1.25; weak: reaction 280 ms.
 *  BOLT    strong: 25% smash, flat and fast; weak: aim error x1.8 against a curving ball.
 *  BULWARK strong: paddle x1.6, returns +10% speed; weak: speed 80, reaction 260, aim x2 vs curves, glowing weak spot.
 *  SPIN    strong: 40% curve returns; weak: reaction x1.8 against a smashed ball.
 *  TRICK   strong: smash plus curve mix; weak: cannot move for 1.1 s after its own smash.
 *  SAGE    strong: aim error 4; weak: aim x1.8 and reaction x2.2 against a smashed (sped-up) ball.
 *  ZENITH  see the boss comments in the engine (twin paddles, overdrive, core).
 */
val RD_LADDER: List<OpponentSpec> = listOf(
    OpponentSpec(
        1, "ROOKIE", "FRESH OUT OF THE BOX", 75f, 380L, 18f, 0, 0,
        strong = line("WIDE PADDLE"), weak = line("SLOW LEGS"), tip = "TIP: KEEP THE RALLY GOING",
        paddleScale = 1.2f, blunderPct = 45, ramp = 1.025f, ballCap = 150f, serveSpeed = 80f,
    ),
    OpponentSpec(
        2, "WALL", "RETURNS EVERYTHING", 110f, 300L, 10f, 0, 0,
        strong = line("TALL PADDLE"), weak = line("SLOW EYES"), tip = "TIP: USE THE STEEP ANGLES",
        paddleScale = 1.25f, blunderPct = 35, ramp = 1.035f, ballCap = 175f, serveSpeed = 90f,
    ),
    OpponentSpec(
        3, "BOLT", "FLAT AND FAST", 135f, 240L, 9f, 25, 0,
        strong = line("FAST FLAT SMASHES"), weak = line("BLIND TO CURVES"), tip = "TIP: BEND IT WITH B",
        aimMulCurve = 1.8f, blunderPct = 22, ramp = 1.045f, ballCap = 205f, serveSpeed = 100f,
    ),
    OpponentSpec(
        4, "BULWARK", "THE IRON WALL", 80f, 260L, 14f, 10, 0,
        strong = line("TALL IRON PADDLE", "FASTER RETURNS"),
        weak = line("SLOW LEGS AND EYES", "BLIND TO CURVES"),
        tip = "TIP: CURVE PAST THE WALL",
        boss = BossKind.Mid, paddleScale = 1.6f, returnBonus = 1.1f, aimMulCurve = 2f,
        blunderPct = 10, ramp = 1.05f, ballCap = 230f, serveSpeed = 105f,
    ),
    OpponentSpec(
        5, "SPIN", "BENDS EVERY RETURN", 138f, 230L, 8f, 0, 40,
        strong = line("BENDING RETURNS"), weak = line("SLOW VS SMASHES"), tip = "TIP: SMASH IT WITH A",
        reactMulSmash = 1.8f, blunderPct = 10, ramp = 1.055f, ballCap = 240f,
    ),
    OpponentSpec(
        6, "TRICK", "MIXES IT ALL UP", 150f, 210L, 7f, 20, 35,
        strong = line("SMASH PLUS CURVE"), weak = line("SLOW AFTER SMASHING"), tip = "TIP: RETURN IT QUICKLY",
        ownSmashRecoverMs = 1_100L, blunderPct = 8, ramp = 1.06f, ballCap = 250f,
    ),
    OpponentSpec(
        7, "SAGE", "READS YOUR PADDLE", 170f, 165L, 4f, 30, 40,
        strong = line("FEW MISTAKES"), weak = line("WEAK VS SPEED-UPS"), tip = "TIP: CHANGE THE SPEED",
        aimMulSmash = 1.8f, reactMulSmash = 2.2f, blunderPct = 5,
    ),
    OpponentSpec(
        8, "ZENITH", "THE FINAL CHAMPION", 185f, 150L, 4f, 40, 40,
        strong = line("TWIN PADDLES IN P2", "OVERDRIVE SPEED IN P3"),
        weak = line("GAP BETWEEN THE TWINS", "HEATS UP AFTER SMASH"),
        tip = "TIP: SMASH THE CORE",
        boss = BossKind.Final, target = 9,
    ),
)

/**
 * The opponent for match [matchNo] (1-based). After rank 8 the ENDLESS CUP
 * alternates scaled remixes of BULWARK and ZENITH: each full pair of extra
 * wins adds [RD_ENDLESS_SPEED_STEP] px/s and removes [RD_ENDLESS_REACTION_STEP]
 * ms, never below the fairness floors and never above [RD_ENDLESS_SPEED_MAX].
 */
fun opponentFor(matchNo: Int): OpponentSpec {
    if (matchNo <= RD_LADDER_RANKS) return RD_LADDER[(matchNo - 1).coerceAtLeast(0)]
    val extra = matchNo - RD_LADDER_RANKS
    val base = if (extra % 2 == 1) RD_LADDER[RD_BULWARK_RANK - 1] else RD_LADDER[RD_LADDER_RANKS - 1]
    val level = (extra + 1) / 2
    return OpponentSpec(
        rank = matchNo, name = base.name, title = "ENDLESS CUP",
        speed = (base.speed + RD_ENDLESS_SPEED_STEP * level).coerceAtMost(RD_ENDLESS_SPEED_MAX),
        reactionMs = (base.reactionMs - RD_ENDLESS_REACTION_STEP * level).coerceAtLeast(RD_MIN_REACTION_MS),
        aimError = base.aimError.coerceAtLeast(RD_MIN_AIM_ERROR),
        smashPct = base.smashPct, curvePct = base.curvePct,
        strong = base.strong, weak = base.weak, tip = base.tip, boss = base.boss,
        paddleScale = base.paddleScale, returnBonus = base.returnBonus,
        aimMulCurve = base.aimMulCurve, aimMulSmash = base.aimMulSmash, reactMulSmash = base.reactMulSmash,
        ownSmashRecoverMs = base.ownSmashRecoverMs, target = base.target,
        blunderPct = base.blunderPct, ramp = base.ramp, ballCap = base.ballCap, serveSpeed = base.serveSpeed,
    )
}

/** Ladder rank whose power-ups are unlocked at [matchNo]. */
fun unlockedPowerUps(matchNo: Int): List<RallyPowerUp> = RallyPowerUp.entries.filter { it.unlockRank <= matchNo }

data class RallyBall(
    val id: Int,
    val x: Float,
    val y: Float,
    val vx: Float,
    val vy: Float,
    /** Remaining curve time and signed lateral acceleration (px/s^2, y down). */
    val curveMs: Long = 0L,
    val curveAcc: Float = 0f,
    val lastTouch: Int = RD_NONE,
    val smashed: Boolean = false,
    /** True from a curved return until someone returns it again. */
    val curved: Boolean = false,
) {
    val speed: Float get() = kotlin.math.sqrt(vx * vx + vy * vy)
}

data class Pickup(val kind: RallyPowerUp, val x: Float, val y: Float, val vy: Float, val ageMs: Long)

/** The bot's short-term plan. Pure data: [OpponentAi] produces the next one. */
data class BotMind(
    val targetY: Float = RD_COURT_MID_Y,
    /** Time left before the bot re-reads the ball. */
    val thinkMs: Long = 0L,
    val approaching: Boolean = false,
    val wantSmash: Boolean = false,
    val wantCurve: Boolean = false,
    /** 1 when this approach is a blunder: the bot aims clean off its paddle, away from the nearest wall. */
    val blunder: Int = 0,
)

data class RallyDuelState(
    val opp: OpponentSpec,
    // ---- run ----
    val score: Int,
    val matchNo: Int,
    val bestRank: Int,
    val matchWins: Int,
    val bestRally: Int,
    val windBanked: Int,
    val windsUsed: Int,
    // ---- match ----
    val playerPts: Int,
    val botPts: Int,
    val server: Int,
    val matchResult: Int,
    val stage: RallyStage,
    val stageMs: Long,
    val serveStep: Int,
    // ---- ball ----
    val balls: List<RallyBall>,
    val nextBallId: Int,
    val rally: Int,
    val sinceLaunchMs: Long,
    val sincePlayerHitMs: Long,
    val lastPlayerHitBallId: Int,
    // ---- paddles ----
    val playerY: Float,
    val playerVy: Float,
    val botY: Float,
    val botVy: Float,
    val upHeld: Boolean,
    val downHeld: Boolean,
    val lastDir: Int,
    // ---- shots ----
    val smashArmMs: Long,
    val smashCdMs: Long,
    val curveArmMs: Long,
    val curveCdMs: Long,
    val botSmashCdMs: Long,
    val botCurveCdMs: Long,
    val mind: BotMind,
    // ---- power-ups ----
    val pickup: Pickup?,
    val puSpawnMs: Long,
    val playerBigMs: Long,
    val playerShrinkMs: Long,
    val botBigMs: Long,
    val botShrinkMs: Long,
    val playerSlowMs: Long,
    val ballSlowMs: Long,
    val playerFreezeMs: Long,
    val botFreezeMs: Long,
    val multiMs: Long,
    val lastPowerUp: RallyPowerUp?,
    val lastPowerUpTotalMs: Long,
    // ---- bosses ----
    val bossPhase: Int,
    val weakTop: Boolean,
    val weakClockMs: Long,
    val coreMs: Long,
    val stunMs: Long,
    val overheatMs: Long,
    val crackMs: Long,
    val splitMs: Long,
    val botRecoverMs: Long,
    val phaseBannerMs: Long,
    val slowMoMs: Long,
    val pendingPhase: Int,
    val bossFlashMs: Long,
    // ---- visual timers (simulated ms; frozen by pause) ----
    val animMs: Long,
    val shakeMs: Long,
    val flashMs: Long,
    val smashFlashMs: Long,
    val playerKickMs: Long,
    val botKickMs: Long,
    val pointFlashMs: Long,
    val moodMs: Long,
    val mood: Int,
    val lastHitY: Float,
    val lastHitX: Float,
    // ---- monotonic one-shot counters: the host fires SFX / haptics on increments ----
    val hitsPlayer: Int,
    val hitsBot: Int,
    val lastHitSpeed: Float,
    val lastPlayerHitKind: Int,
    val wallBounces: Int,
    val smashHits: Int,
    val curveHits: Int,
    val pointsWon: Int,
    val pointsLost: Int,
    val milestones: Int,
    val powerUpsGained: Int,
    val sweetSpots: Int,
    val smashWins: Int,
    val matchesWonCount: Int,
    val secondWindsUsed: Int,
    val introsShown: Int,
    val serveTicks: Int,
    val bossWarnings: Int,
    val weakBreaks: Int,
    val coreHits: Int,
    val stuns: Int,
    val phaseChanges: Int,
    val bossDefeats: Int,
    val overheats: Int,
    val gapScores: Int,
    val smashesWhiffed: Int,
    /** Times the LADDER CLEARED screen started (0 or 1 per run); the host fires the fanfare and haptic on the increment. */
    val victories: Int,
    /** True once ZENITH (rank 8) has fallen in this run; later ZENITH remixes never trigger [RallyStage.Victory] again. */
    val ladderCleared: Boolean,
    /** True when the run ended by finishing from the victory screen (B): the game-over result is a win, not a defeat. */
    val runWon: Boolean,
    val phase: RallyDuelPhase = RallyDuelPhase.Running,
) {
    val isBossMatch: Boolean get() = opp.isBoss
    val isFinalBoss: Boolean get() = opp.boss == BossKind.Final
    /** The victory screen accepts A / B (the lock has run out). */
    val victoryReady: Boolean get() = stage == RallyStage.Victory && stageMs >= RD_VICTORY_LOCK_MS
    val matchPoint: Boolean
        get() = stage == RallyStage.Play &&
            (matchWinner(playerPts + 1, botPts, opp.target) == RD_PLAYER || matchWinner(playerPts, botPts + 1, opp.target) == RD_BOT)
    val multiplier: Int get() = rallyMultiplier(rally)
    val smashReady: Boolean get() = smashCdMs <= 0L
    val curveReady: Boolean get() = curveCdMs <= 0L
    val twinPaddles: Boolean get() = isFinalBoss && bossPhase == 2
    /** Gap between the twin paddles right now (widened after a smash, re-merging over [RD_TWIN_SPLIT_MS]). */
    val twinGap: Float
        get() = RD_TWIN_GAP + (RD_TWIN_SPLIT_GAP - RD_TWIN_GAP) * (splitMs.toFloat() / RD_TWIN_SPLIT_MS).coerceIn(0f, 1f)
    val weakTelegraph: Boolean
        get() = opp.boss == BossKind.Mid && weakClockMs >= RD_WEAK_PERIOD_MS - RD_WEAK_TELEGRAPH_MS
    val coreOpen: Boolean get() = isFinalBoss && coreMs > 0L
    val botFrozen: Boolean get() = botFreezeMs > 0L || stunMs > 0L || overheatMs > 0L || botRecoverMs > 0L
    val playerFrozen: Boolean get() = playerFreezeMs > 0L
    /** Half the length of the player's paddle (vpx). */
    val playerHalf: Float
        get() = (RD_PADDLE_H * sizeFactor(playerBigMs > 0L, playerShrinkMs > 0L)).coerceAtLeast(RD_MIN_PADDLE_H) / 2f
    /** Half the extent of the bot's paddle unit: its length, or the twin pair including the gap. */
    val botHalf: Float
        get() = if (twinPaddles) (2f * RD_TWIN_H + twinGap) / 2f else botLength / 2f
    val botLength: Float
        get() = (RD_PADDLE_H * opp.paddleScale * sizeFactor(botBigMs > 0L, botShrinkMs > 0L) *
            (if (crackMs > 0L) RD_CRACK_FACTOR else 1f)).coerceAtLeast(RD_MIN_PADDLE_H)
    val playerSpeed: Float get() = if (playerSlowMs > 0L) RD_PLAYER_SPEED * RD_SLOW_FACTOR else RD_PLAYER_SPEED
    val ballFactor: Float get() = if (ballSlowMs > 0L) RD_SLOW_FACTOR else 1f
    /** Leading (fastest approaching) ball speed, or 0. */
    val topBallSpeed: Float get() = balls.maxOfOrNull { it.speed } ?: 0f
    val bossHeat: Float get() = (overheatMs.toFloat() / RD_OVERHEAT_MS).coerceIn(0f, 1f)
}

private fun sizeFactor(big: Boolean, shrink: Boolean): Float =
    1f + (if (big) RD_BIG_FACTOR - 1f else 0f) - (if (shrink) 1f - RD_SHRINK_FACTOR else 0f)
