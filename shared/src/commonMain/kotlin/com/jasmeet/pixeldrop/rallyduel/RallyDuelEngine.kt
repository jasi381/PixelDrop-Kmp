package com.jasmeet.pixeldrop.rallyduel

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.jasmeet.pixeldrop.ridgerunner.ParticlePool
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

const val RD_PARTICLE_CAPACITY = 96
private const val DEG = 0.017453292f
private const val KICK_MS = 140L
private const val SMASH_FLASH_MS = 160L
private const val SHAKE_MS = 200L
private const val POINT_FLASH_MS = 420L
private const val MOOD_MS = 1_100L
private const val BIG_AGE = 1_000_000L
private const val CONFETTI_EVERY_MS = 70L
private const val CONFETTI_LIFE_MS = 4_200f

/**
 * RALLY DUEL: a head-to-head paddle duel against a ladder of bots. Pure
 * simulation: no drawing, no audio. Time enters only through [tick] (clamped
 * to [RD_MAX_DELTA_MS] and cut into [RD_STEP_MS] sub-steps whose ball motion
 * is swept against the paddle faces, so a 300 px/s ball can never tunnel),
 * randomness only through [randomInt]. See GAME_10_DESIGN.md for every number.
 *
 * Input methods return whether the action was accepted; sound and haptics are
 * the host's job and key off the monotonic counters in [RallyDuelState].
 */
class RallyDuelEngine(
    private val randomInt: (Int) -> Int = { Random.Default.nextInt(it) },
) {
    /** Pooled fx particles (court space, y down); ticked here so pause freezes them. */
    val particles = ParticlePool(RD_PARTICLE_CAPACITY)

    /** Recent ball positions for the stepped-tone trail. */
    val trail = BallTrail()

    var state: RallyDuelState by mutableStateOf(initialState())
        private set

    /** Working copy while [tick] runs; always equal to [state] between calls. */
    private var w: RallyDuelState = state

    /** Confetti pieces emitted so far in the current victory screen. */
    private var confetti = 0

    fun isGameOver(): Boolean = state.phase == RallyDuelPhase.GameOver

    fun pause() {
        val s = state
        if (s.phase == RallyDuelPhase.Running) {
            state = s.copy(phase = RallyDuelPhase.Paused, upHeld = false, downHeld = false)
        }
    }

    fun resume() {
        val s = state
        if (s.phase == RallyDuelPhase.Paused) state = s.copy(phase = RallyDuelPhase.Running)
    }

    fun reset() {
        particles.clear()
        trail.clear()
        confetti = 0
        state = initialState()
        w = state
    }

    // ---- Input -----------------------------------------------------------------------------------------------------

    /** D-pad UP down ([pressed]) or up. Latched until released, so auto-repeat presses are harmless. */
    fun moveUp(pressed: Boolean): Boolean {
        val s = state
        if (s.phase != RallyDuelPhase.Running) return false
        state = s.copy(upHeld = pressed, lastDir = if (pressed) -1 else s.lastDir)
        return true
    }

    fun moveDown(pressed: Boolean): Boolean {
        val s = state
        if (s.phase != RallyDuelPhase.Running) return false
        state = s.copy(downHeld = pressed, lastDir = if (pressed) 1 else s.lastDir)
        return true
    }

    /**
     * A while the intro card is up. Regular cards accept it after
     * [RD_INTRO_SKIP_MIN_MS]; a boss card only once the warning and the
     * [RD_FIGHT_LOCK_MS] read time are over (A: FIGHT).
     */
    fun skipIntro(): Boolean {
        val s = state
        if (s.phase != RallyDuelPhase.Running || s.stage != RallyStage.Intro) return false
        if (s.stageMs < introUnlockMs(s)) return false
        w = s
        beginServe()
        state = w
        return true
    }

    /**
     * A in play: arms a smash for [RD_SMASH_WINDOW_MS] before contact, or, when
     * pressed within that window after your return, upgrades that ball. True when
     * accepted (the cooldown starts); false while cooling down or off court.
     */
    fun smash(): Boolean {
        val s = state
        if (s.phase != RallyDuelPhase.Running || s.stage != RallyStage.Play || s.smashCdMs > 0L) return false
        val ball = s.balls.firstOrNull { it.id == s.lastPlayerHitBallId }
        val retro = ball != null && s.sincePlayerHitMs <= RD_SMASH_WINDOW_MS && ball.lastTouch == RD_PLAYER &&
            !ball.smashed && ball.vx > 0f
        if (!retro || ball == null) {
            state = s.copy(smashArmMs = RD_SMASH_WINDOW_MS, smashCdMs = RD_SMASH_COOLDOWN_MS)
            return true
        }
        val sp = min(RD_SMASH_CAP, ball.speed * RD_SMASH_MULT)
        val ang = kotlin.math.atan2(ball.vy * RD_SMASH_FLATTEN, ball.vx)
        val up = ball.copy(vx = sp * cos(ang), vy = sp * sin(ang), smashed = true)
        val kind = s.lastPlayerHitKind or RD_HIT_SMASH
        state = s.copy(
            balls = s.balls.map { if (it.id == ball.id) up else it },
            smashCdMs = RD_SMASH_COOLDOWN_MS, smashHits = s.smashHits + 1, lastPlayerHitKind = kind,
            lastHitSpeed = sp, smashFlashMs = SMASH_FLASH_MS, shakeMs = SHAKE_MS, flashMs = SMASH_FLASH_MS,
        )
        emitSmash(ball.x, ball.y)
        return true
    }

    /** B in play: arms a curve for [RD_CURVE_ARM_MS] before contact, or bends the ball you just returned. */
    fun curve(): Boolean {
        val s = state
        if (s.phase != RallyDuelPhase.Running || s.stage != RallyStage.Play || s.curveCdMs > 0L) return false
        val ball = s.balls.firstOrNull { it.id == s.lastPlayerHitBallId }
        val retro = ball != null && s.sincePlayerHitMs <= RD_CURVE_RETRO_MS && ball.lastTouch == RD_PLAYER &&
            !ball.curved && ball.vx > 0f
        if (!retro || ball == null) {
            state = s.copy(curveArmMs = RD_CURVE_ARM_MS, curveCdMs = RD_CURVE_COOLDOWN_MS)
            return true
        }
        val dir = curveDir(s.playerVy, 0f)
        val up = ball.copy(curveMs = RD_CURVE_MS, curveAcc = dir * RD_CURVE_ACCEL, curved = true)
        state = s.copy(
            balls = s.balls.map { if (it.id == ball.id) up else it },
            curveCdMs = RD_CURVE_COOLDOWN_MS, curveHits = s.curveHits + 1,
            lastPlayerHitKind = s.lastPlayerHitKind or RD_HIT_CURVE,
        )
        return true
    }

    // ---- Simulation ------------------------------------------------------------------------------------------------

    fun tick(deltaMs: Long) {
        if (state.phase != RallyDuelPhase.Running) return
        var left = deltaMs.coerceIn(0L, RD_MAX_DELTA_MS)
        if (left == 0L) return
        w = state
        while (left > 0L && w.phase == RallyDuelPhase.Running) {
            val ms = min(RD_STEP_MS, left)
            left -= ms
            step(ms)
        }
        state = w
    }

    private fun dec(v: Long, ms: Long): Long = if (v > ms) v - ms else 0L

    private fun step(ms: Long) {
        val dt = ms / 1000f
        var s = w
        particles.step(if (s.slowMoMs > 0L) dt * RD_SLOWMO_SCALE else dt)
        s = s.copy(
            animMs = s.animMs + ms,
            shakeMs = dec(s.shakeMs, ms), flashMs = dec(s.flashMs, ms), smashFlashMs = dec(s.smashFlashMs, ms),
            playerKickMs = dec(s.playerKickMs, ms), botKickMs = dec(s.botKickMs, ms),
            pointFlashMs = dec(s.pointFlashMs, ms), bossFlashMs = dec(s.bossFlashMs, ms),
            slowMoMs = dec(s.slowMoMs, ms),
            moodMs = dec(s.moodMs, ms),
            mood = if (s.moodMs <= ms) RD_MOOD_NEUTRAL else s.mood,
            stageMs = s.stageMs + ms,
        )
        w = s
        when (s.stage) {
            RallyStage.Intro -> stepIntro()
            RallyStage.Serve -> {
                movePaddles(ms, null)
                stepServe()
            }
            RallyStage.Play -> stepPlay(ms)
            RallyStage.PointPause -> {
                movePaddles(ms, null)
                if (w.stageMs >= RD_POINT_PAUSE_MS) afterPoint()
            }
            RallyStage.PhaseBanner -> if (w.stageMs >= RD_PHASE_BANNER_MS) beginServe()
            RallyStage.BossDefeat -> {
                if (w.stageMs % 160L < ms) explodeBoss()
                if (w.stageMs >= RD_BOSS_DEFEAT_MS) {
                    if (w.matchNo == RD_ZENITH_RANK && !w.ladderCleared) beginVictory() else enter(RallyStage.Strip)
                }
            }
            RallyStage.Victory -> stepVictory(ms)
            RallyStage.MatchWon -> if (w.stageMs >= RD_MATCH_WON_MS) enter(RallyStage.Strip)
            RallyStage.Strip -> if (w.stageMs >= RD_STRIP_MS) startNextMatch()
            RallyStage.SecondWind -> if (w.stageMs >= RD_SECOND_WIND_MS) beginServe()
            RallyStage.RunOver -> if (w.stageMs >= RD_RUN_OVER_MS) w = w.copy(phase = RallyDuelPhase.GameOver)
        }
    }

    private fun enter(stage: RallyStage) {
        w = w.copy(stage = stage, stageMs = 0L)
    }

    /** First ZENITH clear of the run: the LADDER CLEARED screen, with a confetti burst. */
    private fun beginVictory() {
        enter(RallyStage.Victory)
        w = w.copy(victories = w.victories + 1, ladderCleared = true, flashMs = 0L, shakeMs = 0L)
        confetti = 0
        particles.clear()
        particles.burst(RD_FIELD_W / 2f, 36f, 24, 120f, 40f, 90f, 1_600f, 2, ParticlePool.PARTICLE_PAPER)
    }

    /** Pixel confetti falls from above in a fixed, rng-free pattern: one piece per [CONFETTI_EVERY_MS]. */
    private fun stepVictory(ms: Long) {
        val due = (w.stageMs / CONFETTI_EVERY_MS).toInt()
        while (confetti < due) {
            val k = confetti++
            val x = RD_COURT_L + ((k * 53) % 150)
            val sway = ((k % 5) - 2) * 6f
            particles.emit(
                x, -2f, sway, 24f + (k % 4) * 6f, 14f, CONFETTI_LIFE_MS, if (k % 3 == 0) 2 else 1,
                if (k % 2 == 0) ParticlePool.PARTICLE_PAPER else ParticlePool.PARTICLE_INK,
            )
        }
    }

    /**
     * A on the victory screen: carry on into the ENDLESS CUP exactly as the ladder strip
     * always did (score, wins, records and second wind are untouched). False while the
     * [RD_VICTORY_LOCK_MS] lock runs, off the screen, or while paused.
     */
    fun victoryContinue(): Boolean {
        val s = state
        if (s.phase != RallyDuelPhase.Running || !s.victoryReady) return false
        w = s
        particles.clear()
        enter(RallyStage.Strip)
        state = w
        return true
    }

    /**
     * B on the victory screen: the run ends here as a WIN. One transition into the game-over
     * phase ([RallyDuelState.runWon]); the host's single game-over path records the score.
     * No second wind is consumed and nothing is lost.
     */
    fun victoryFinish(): Boolean {
        val s = state
        if (s.phase != RallyDuelPhase.Running || !s.victoryReady) return false
        state = s.copy(phase = RallyDuelPhase.GameOver, runWon = true, upHeld = false, downHeld = false)
        return true
    }

    private fun introUnlockMs(s: RallyDuelState): Long =
        if (s.isBossMatch) RD_WARNING_MS + RD_FIGHT_LOCK_MS else RD_INTRO_SKIP_MIN_MS

    private fun stepIntro() {
        val s = w
        if (s.isBossMatch) {
            if (s.stageMs >= RD_BOSS_INTRO_TIMEOUT_MS) beginServe()
        } else if (s.stageMs >= RD_INTRO_MS) {
            beginServe()
        }
    }

    /** New serve countdown. Cooldowns and effects keep their value; the ball appears when it ends. */
    private fun beginServe() {
        val s = w
        w = s.copy(
            stage = RallyStage.Serve, stageMs = 0L, serveStep = 0, balls = emptyList(),
            rally = 0, sinceLaunchMs = 0L, matchResult = RD_RESULT_NONE,
            mind = BotMind(), smashArmMs = 0L, curveArmMs = 0L,
        )
        trail.clear()
    }

    private fun stepServe() {
        val s = w
        val step = if (s.stageMs >= 2 * RD_SERVE_STEP_MS) 3 else if (s.stageMs >= RD_SERVE_STEP_MS) 2 else 1
        if (step > s.serveStep) w = s.copy(serveStep = step, serveTicks = s.serveTicks + 1)
        if (s.stageMs >= RD_SERVE_MS) launch()
    }

    private fun launch() {
        val s = w
        val deg = (randomInt(2 * RD_SERVE_ANGLE_DEG + 1) - RD_SERVE_ANGLE_DEG) * DEG
        val dir = if (s.server == RD_PLAYER) 1f else -1f
        val ball = RallyBall(
            id = s.nextBallId, x = (RD_COURT_L + RD_COURT_R) / 2f, y = RD_COURT_MID_Y,
            vx = dir * s.opp.serveSpeed * cos(deg), vy = s.opp.serveSpeed * sin(deg),
        )
        w = s.copy(
            stage = RallyStage.Play, stageMs = 0L, balls = listOf(ball), nextBallId = s.nextBallId + 1,
            rally = 0, sinceLaunchMs = 0L, sincePlayerHitMs = BIG_AGE,
        )
        trail.clear()
    }

    private fun stepPlay(ms: Long) {
        val dt = ms / 1000f
        w = w.copy(sinceLaunchMs = w.sinceLaunchMs + ms, sincePlayerHitMs = min(BIG_AGE, w.sincePlayerHitMs + ms))
        tickTimers(ms)
        movePaddles(ms, trackedBall())
        // Balls: swept motion and paddle / wall / goal events.
        val src = w.balls
        val out = ArrayList<RallyBall>(src.size)
        var scored = false
        for (b0 in src) {
            if (w.matchResult != RD_RESULT_NONE) break
            val nb = moveBall(b0, ms, dt)
            if (nb == null) scored = true else out.add(nb)
        }
        w = w.copy(balls = out)
        for (i in out.indices) trail.record(i, out[i].x, out[i].y, ms)
        for (i in out.size until BallTrail.SLOTS) trail.drop(i)
        stepPickup(ms, dt)
        if (w.matchResult != RD_RESULT_NONE || (scored && out.isEmpty())) endRally()
    }

    private fun tickTimers(ms: Long) {
        var s = w
        // Cooldowns and shot arms; an arm that runs out unused is a whiff.
        val smashWhiff = s.smashArmMs in 1..ms
        s = s.copy(
            smashArmMs = dec(s.smashArmMs, ms), curveArmMs = dec(s.curveArmMs, ms),
            smashCdMs = dec(s.smashCdMs, ms), curveCdMs = dec(s.curveCdMs, ms),
            botSmashCdMs = dec(s.botSmashCdMs, ms), botCurveCdMs = dec(s.botCurveCdMs, ms),
            smashesWhiffed = s.smashesWhiffed + if (smashWhiff) 1 else 0,
            playerBigMs = dec(s.playerBigMs, ms), playerShrinkMs = dec(s.playerShrinkMs, ms),
            botBigMs = dec(s.botBigMs, ms), botShrinkMs = dec(s.botShrinkMs, ms),
            playerSlowMs = dec(s.playerSlowMs, ms), ballSlowMs = dec(s.ballSlowMs, ms),
            playerFreezeMs = dec(s.playerFreezeMs, ms), botFreezeMs = dec(s.botFreezeMs, ms),
            coreMs = dec(s.coreMs, ms), stunMs = dec(s.stunMs, ms), overheatMs = dec(s.overheatMs, ms),
            crackMs = dec(s.crackMs, ms), splitMs = dec(s.splitMs, ms), botRecoverMs = dec(s.botRecoverMs, ms),
        )
        // Extra balls only live as long as MULTI.
        val multiLeft = dec(s.multiMs, ms)
        s = s.copy(multiMs = multiLeft)
        if (s.multiMs == 0L && s.balls.size > 1) {
            s = s.copy(balls = listOf(s.balls.minByOrNull { it.id }!!))
        }
        if (s.opp.boss == BossKind.Mid) {
            var clock = s.weakClockMs + ms
            var top = s.weakTop
            if (clock >= RD_WEAK_PERIOD_MS) {
                clock -= RD_WEAK_PERIOD_MS
                top = !top
            }
            s = s.copy(weakClockMs = clock, weakTop = top)
        }
        w = s
    }

    private fun trackedBall(): RallyBall? {
        var best: RallyBall? = null
        for (b in w.balls) {
            val cur = best
            if (cur == null || (b.vx > 0f && (cur.vx <= 0f || b.x > cur.x))) best = b
        }
        return best
    }

    /** Player and bot paddle motion for one step; [ball] is what the bot is watching (null: nothing). */
    private fun movePaddles(ms: Long, ball: RallyBall?) {
        var s = w
        val dt = ms / 1000f
        // Player: latched direction, 90 ms ramp to speed.
        val dir = if (s.playerFrozen) 0 else when {
            s.upHeld && !s.downHeld -> -1
            s.downHeld && !s.upHeld -> 1
            s.upHeld && s.downHeld -> s.lastDir
            else -> 0
        }
        val pHalf = s.playerHalf
        var pvy = OpponentAi.paddleVelocity(s.playerY, s.playerVy, s.playerY + dir * 1000f, s.playerSpeed, dt, dir == 0)
        var py = s.playerY + pvy * dt
        val pLo = RD_COURT_T + pHalf
        val pHi = RD_COURT_B - pHalf
        if (py < pLo) { py = pLo; pvy = 0f } else if (py > pHi) { py = pHi; pvy = 0f }
        // Bot: reads the ball through its brain, then chases the target within its speed.
        val view = BotView(
            hasBall = ball != null, ballX = ball?.x ?: 0f, ballY = ball?.y ?: 0f,
            ballVx = ball?.vx ?: 0f, ballVy = ball?.vy ?: 0f,
            ballSmashed = ball?.smashed ?: false, ballCurved = ball?.curved ?: false,
            playerY = s.playerY, botHalf = s.botHalf,
        )
        val mind = OpponentAi.step(s.mind, s.opp, s.bossPhase, view, ms, randomInt)
        val maxSp = OpponentAi.speed(s.opp, s.bossPhase)
        var bvy = OpponentAi.paddleVelocity(s.botY, s.botVy, mind.targetY, maxSp, dt, s.botFrozen)
        var by = s.botY + bvy * dt
        val bHalf = s.botHalf
        val bLo = RD_COURT_T + bHalf
        val bHi = RD_COURT_B - bHalf
        if (by < bLo) { by = bLo; bvy = 0f } else if (by > bHi) { by = bHi; bvy = 0f }
        w = s.copy(playerY = py, playerVy = pvy, botY = by, botVy = bvy, mind = mind)
    }

    private fun curveDir(paddleVy: Float, offset: Float): Float = when {
        paddleVy > 1f -> 1f
        paddleVy < -1f -> -1f
        offset > 0f -> 1f
        offset < 0f -> -1f
        else -> 1f
    }

    /** Moves [b0] one sub-step. Null when the ball left the court (point recorded). */
    private fun moveBall(b0: RallyBall, ms: Long, dt: Float): RallyBall? {
        var vy = b0.vy
        var curveMs = b0.curveMs
        if (curveMs > 0L) {
            vy += b0.curveAcc * dt
            curveMs = dec(curveMs, ms)
        }
        val bf = w.ballFactor
        val nx = b0.x + b0.vx * dt * bf
        var ny = b0.y + vy * dt * bf
        var vyN = vy
        val lo = RD_COURT_T + RD_BALL_R
        val hi = RD_COURT_B - RD_BALL_R
        if (ny < lo) {
            ny = 2f * lo - ny; vyN = abs(vy); w = w.copy(wallBounces = w.wallBounces + 1)
        } else if (ny > hi) {
            ny = 2f * hi - ny; vyN = -abs(vy); w = w.copy(wallBounces = w.wallBounces + 1)
        }
        val moved = b0.copy(x = nx, y = ny, vy = vyN, curveMs = curveMs)
        if (b0.vx < 0f) {
            val prevL = b0.x - RD_BALL_R
            val newL = nx - RD_BALL_R
            // Swept test: the face plane is crossed inside this step, at fraction t.
            if (prevL >= RD_PLAYER_FACE && newL < RD_PLAYER_FACE) {
                val t = (prevL - RD_PLAYER_FACE) / (prevL - newL)
                val yAt = b0.y + (ny - b0.y) * t
                if (abs(yAt - w.playerY) <= w.playerHalf + RD_BALL_R) return playerHit(moved, yAt)
            }
            if (nx < RD_COURT_L) {
                scorePoint(RD_BOT, moved)
                return null
            }
        } else if (b0.vx > 0f) {
            val prevR = b0.x + RD_BALL_R
            val newR = nx + RD_BALL_R
            if (prevR <= RD_BOT_FACE && newR > RD_BOT_FACE) {
                val t = (RD_BOT_FACE - prevR) / (newR - prevR)
                val yAt = b0.y + (ny - b0.y) * t
                val d = yAt - w.botY
                if (botCovers(d)) return botHit(moved, yAt, d)
                if (w.twinPaddles && abs(d) < w.botHalf) w = w.copy(gapScores = w.gapScores + 1)
            }
            if (nx > RD_COURT_R) {
                scorePoint(RD_PLAYER, moved)
                return null
            }
        }
        return moved
    }

    /** True when a ball centred [d] px from the bot's centre touches one of its paddles (twin pair: not the gap). */
    private fun botCovers(d: Float): Boolean {
        val half = w.botHalf
        if (!w.twinPaddles) return abs(d) <= half + RD_BALL_R
        val g = w.twinGap / 2f
        val upper = d + RD_BALL_R >= -half && d - RD_BALL_R <= -g
        val lower = d + RD_BALL_R >= g && d - RD_BALL_R <= half
        return upper || lower
    }

    private fun playerHit(b: RallyBall, yAt: Float): RallyBall {
        var s = w
        val half = s.playerHalf
        val off = ((yAt - s.playerY) / half).coerceIn(-1f, 1f)
        val smash = s.smashArmMs > 0L
        val curve = s.curveArmMs > 0L
        var sp = min(s.opp.ballCap, b.speed * s.opp.ramp)
        var ang = off * RD_MAX_ANGLE_DEG * DEG
        if (smash) {
            sp = min(RD_SMASH_CAP, sp * RD_SMASH_MULT)
            ang *= RD_SMASH_FLATTEN
        }
        val dirC = curveDir(s.playerVy, off)
        val nb = RallyBall(
            id = b.id, x = RD_PLAYER_FACE + RD_BALL_R, y = yAt.coerceIn(RD_COURT_T + RD_BALL_R, RD_COURT_B - RD_BALL_R),
            vx = sp * cos(ang), vy = sp * sin(ang),
            curveMs = if (curve) RD_CURVE_MS else 0L, curveAcc = if (curve) dirC * RD_CURVE_ACCEL else 0f,
            lastTouch = RD_PLAYER, smashed = smash, curved = curve,
        )
        val sweet = abs(yAt - s.playerY) <= RD_SWEET_PX
        val rally = s.rally + 1
        val kind = (if (smash) RD_HIT_SMASH else 0) or (if (curve) RD_HIT_CURVE else 0)
        s = s.copy(
            rally = rally, bestRally = max(s.bestRally, rally),
            hitsPlayer = s.hitsPlayer + 1, lastHitSpeed = sp, lastPlayerHitKind = kind,
            smashHits = s.smashHits + if (smash) 1 else 0, curveHits = s.curveHits + if (curve) 1 else 0,
            smashArmMs = 0L, curveArmMs = 0L, sincePlayerHitMs = 0L, lastPlayerHitBallId = b.id,
            playerKickMs = KICK_MS, lastHitX = nb.x, lastHitY = nb.y,
            score = s.score + if (sweet) RD_SWEET_BONUS else 0,
            sweetSpots = s.sweetSpots + if (sweet) 1 else 0,
            milestones = s.milestones + if (rally == RD_MILESTONE_A || rally == RD_MILESTONE_B) 1 else 0,
            coreMs = if (s.isFinalBoss && rally == RD_CORE_RALLY) RD_CORE_MS else s.coreMs,
        )
        if (smash) {
            s = s.copy(smashFlashMs = SMASH_FLASH_MS, shakeMs = SHAKE_MS, flashMs = SMASH_FLASH_MS)
        }
        w = s
        if (smash) emitSmash(nb.x, nb.y) else emitHit(nb.x, nb.y, 1f)
        return nb
    }

    private fun botHit(b: RallyBall, yAt: Float, d: Float): RallyBall {
        var s = w
        val half = s.botHalf
        val off = (d / half).coerceIn(-1f, 1f)
        val spec = s.opp
        var sp = min(spec.ballCap, b.speed * spec.ramp * spec.returnBonus)
        // Weak spot (BULWARK) and core (ZENITH): only a smash that connects counts.
        var cracked = false
        var coreHit = false
        if (b.smashed) {
            if (spec.boss == BossKind.Mid) {
                val seg = if (s.weakTop) d in (-half - RD_BALL_R)..(-half + RD_WEAK_SPOT_PX + RD_BALL_R)
                else d in (half - RD_WEAK_SPOT_PX - RD_BALL_R)..(half + RD_BALL_R)
                cracked = seg
            } else if (spec.boss == BossKind.Final && s.coreMs > 0L) {
                coreHit = if (s.twinPaddles) {
                    val g = s.twinGap / 2f
                    abs(d) >= g - RD_BALL_R && abs(d) <= g + RD_CORE_TWIN_DEPTH
                } else abs(d) <= RD_CORE_HALF + RD_BALL_R
            }
        }
        val smashNow = s.mind.wantSmash && s.botSmashCdMs <= 0L
        val curveNow = s.mind.wantCurve && s.botCurveCdMs <= 0L
        var ang = off * RD_MAX_ANGLE_DEG * DEG
        if (smashNow) {
            sp = min(RD_SMASH_CAP, sp * RD_SMASH_MULT)
            ang *= RD_SMASH_FLATTEN
        }
        val dirC = curveDir(s.botVy, off)
        val nb = RallyBall(
            id = b.id, x = RD_BOT_FACE - RD_BALL_R, y = yAt.coerceIn(RD_COURT_T + RD_BALL_R, RD_COURT_B - RD_BALL_R),
            vx = -sp * cos(ang), vy = sp * sin(ang),
            curveMs = if (curveNow) RD_CURVE_MS else 0L, curveAcc = if (curveNow) dirC * RD_CURVE_ACCEL else 0f,
            lastTouch = RD_BOT, smashed = smashNow, curved = curveNow,
        )
        var rally = s.rally + 1
        s = s.copy(
            rally = rally, bestRally = max(s.bestRally, rally),
            hitsBot = s.hitsBot + 1, lastHitSpeed = sp, botKickMs = KICK_MS,
            lastHitX = nb.x, lastHitY = nb.y,
            milestones = s.milestones + if (rally == RD_MILESTONE_A || rally == RD_MILESTONE_B) 1 else 0,
            coreMs = if (s.isFinalBoss && rally == RD_CORE_RALLY && s.coreMs <= 0L) RD_CORE_MS else s.coreMs,
            mind = s.mind.copy(wantSmash = false, wantCurve = false),
            botSmashCdMs = if (smashNow) RD_SMASH_COOLDOWN_MS else s.botSmashCdMs,
            botCurveCdMs = if (curveNow) RD_CURVE_COOLDOWN_MS else s.botCurveCdMs,
        )
        if (smashNow) {
            s = s.copy(smashFlashMs = SMASH_FLASH_MS, shakeMs = SHAKE_MS)
            if (spec.boss == BossKind.Final && s.bossPhase == 3) {
                s = s.copy(overheatMs = RD_OVERHEAT_MS, overheats = s.overheats + 1)
            }
            if (spec.ownSmashRecoverMs > 0L) s = s.copy(botRecoverMs = spec.ownSmashRecoverMs)
        }
        if (b.smashed && s.twinPaddles) s = s.copy(splitMs = RD_TWIN_SPLIT_MS)
        if (cracked) {
            s = s.copy(
                crackMs = RD_CRACK_MS, botPts = max(0, s.botPts - 1), weakBreaks = s.weakBreaks + 1,
                bossFlashMs = RD_CRACK_STUN_FLASH_MS, shakeMs = SHAKE_MS, flashMs = SMASH_FLASH_MS,
            )
        }
        if (coreHit) {
            s = s.copy(
                coreMs = 0L, stunMs = RD_STUN_MS, botPts = max(0, s.botPts - 1), coreHits = s.coreHits + 1,
                stuns = s.stuns + 1, bossFlashMs = RD_CRACK_STUN_FLASH_MS, shakeMs = SHAKE_MS, flashMs = SMASH_FLASH_MS,
            )
        }
        w = s
        if (cracked || coreHit) emitSmash(nb.x, nb.y) else emitHit(nb.x, nb.y, -1f)
        return nb
    }

    private fun scorePoint(by: Int, ball: RallyBall) {
        var s = w
        if (s.matchResult != RD_RESULT_NONE) return
        if (by == RD_PLAYER) {
            val smashWin = ball.smashed && ball.lastTouch == RD_PLAYER
            s = s.copy(
                playerPts = s.playerPts + 1, pointsWon = s.pointsWon + 1,
                score = s.score + pointValue(s.rally) + if (smashWin) RD_SMASH_WIN_BONUS else 0,
                smashWins = s.smashWins + if (smashWin) 1 else 0,
                mood = RD_MOOD_WINCE, moodMs = MOOD_MS,
            )
        } else {
            s = s.copy(botPts = s.botPts + 1, pointsLost = s.pointsLost + 1, mood = RD_MOOD_SMIRK, moodMs = MOOD_MS)
        }
        s = s.copy(pointFlashMs = POINT_FLASH_MS, lastHitX = ball.x, lastHitY = ball.y)
        val win = matchWinner(s.playerPts, s.botPts, s.opp.target)
        if (win != RD_NONE) s = s.copy(matchResult = if (win == RD_PLAYER) RD_RESULT_WON else RD_RESULT_LOST)
        w = s
        emitGoal(ball.x, ball.y, by)
    }

    /** All balls are gone: pause on the score, then the next serve (or match result). */
    private fun endRally() {
        var s = w
        var pending = 0
        if (s.isFinalBoss && s.matchResult == RD_RESULT_NONE) {
            val np = zenithPhaseFor(s.playerPts)
            if (np != s.bossPhase) pending = np
        }
        s = s.copy(stage = RallyStage.PointPause, stageMs = 0L, balls = emptyList(), pendingPhase = pending, upHeld = s.upHeld)
        w = s
        for (i in 0 until BallTrail.SLOTS) trail.drop(i)
    }

    private fun afterPoint() {
        val s = w
        when (s.matchResult) {
            RD_RESULT_WON -> winMatch()
            RD_RESULT_LOST -> loseMatch()
            else -> {
                w = s.copy(server = if (s.server == RD_PLAYER) RD_BOT else RD_PLAYER)
                if (w.pendingPhase != 0) {
                    w = w.copy(
                        bossPhase = w.pendingPhase, pendingPhase = 0, phaseChanges = w.phaseChanges + 1,
                        stage = RallyStage.PhaseBanner, stageMs = 0L, flashMs = 400L, slowMoMs = RD_SLOWMO_MS,
                        bossFlashMs = 600L, shakeMs = SHAKE_MS,
                    )
                } else {
                    beginServe()
                }
            }
        }
    }

    private fun winMatch() {
        val s = w
        val boss = s.isBossMatch
        val wins = s.matchWins + 1
        var wind = s.windBanked
        if (boss || wins % RD_WINS_PER_WIND == 0) wind = 1
        w = s.copy(
            matchWins = wins, windBanked = wind,
            score = s.score + (if (boss) RD_BOSS_BONUS else RD_MATCH_BONUS) * s.matchNo,
            matchesWonCount = s.matchesWonCount + 1, bossDefeats = s.bossDefeats + if (boss) 1 else 0,
            stage = if (boss) RallyStage.BossDefeat else RallyStage.MatchWon, stageMs = 0L,
            flashMs = if (boss) 500L else 0L, shakeMs = if (boss) 400L else 0L,
        )
    }

    private fun loseMatch() {
        val s = w
        if (s.windBanked > 0) {
            // Replay the lost match from 3-3 with your serve.
            w = freshMatch(s, s.matchNo, RD_WIND_REPLAY_POINTS, RD_WIND_REPLAY_POINTS).copy(
                windBanked = s.windBanked - 1, windsUsed = s.windsUsed + 1,
                secondWindsUsed = s.secondWindsUsed + 1,
                stage = RallyStage.SecondWind, stageMs = 0L,
            )
        } else {
            w = s.copy(stage = RallyStage.RunOver, stageMs = 0L, flashMs = 300L, shakeMs = 300L)
        }
    }

    private fun startNextMatch() {
        val s = w
        w = intro(freshMatch(s, s.matchNo + 1, 0, 0))
    }

    private fun intro(s: RallyDuelState): RallyDuelState =
        s.copy(
            stage = RallyStage.Intro, stageMs = 0L, serveStep = 0,
            introsShown = s.introsShown + if (s.isBossMatch) 0 else 1,
            bossWarnings = s.bossWarnings + if (s.isBossMatch) 1 else 0,
        )

    /** Fields that restart with every match (or a second-wind replay): scores, effects, boss state, spawn timer. */
    private fun freshMatch(s: RallyDuelState, matchNo: Int, playerPts: Int, botPts: Int): RallyDuelState {
        val opp = opponentFor(matchNo)
        return s.copy(
            opp = opp, matchNo = matchNo, bestRank = max(s.bestRank, matchNo),
            playerPts = playerPts, botPts = botPts, server = RD_PLAYER, matchResult = RD_RESULT_NONE,
            balls = emptyList(), rally = 0, sinceLaunchMs = 0L, sincePlayerHitMs = BIG_AGE, lastPlayerHitBallId = 0,
            playerY = RD_COURT_MID_Y, playerVy = 0f, botY = RD_COURT_MID_Y, botVy = 0f,
            smashArmMs = 0L, smashCdMs = 0L, curveArmMs = 0L, curveCdMs = 0L, botSmashCdMs = 0L, botCurveCdMs = 0L,
            mind = BotMind(),
            pickup = null, puSpawnMs = nextSpawnMs(opp),
            playerBigMs = 0L, playerShrinkMs = 0L, botBigMs = 0L, botShrinkMs = 0L, playerSlowMs = 0L,
            ballSlowMs = 0L, playerFreezeMs = 0L, botFreezeMs = 0L, multiMs = 0L, lastPowerUp = null,
            lastPowerUpTotalMs = 0L,
            bossPhase = if (opp.boss == BossKind.Final) zenithPhaseFor(playerPts) else 0,
            weakTop = true, weakClockMs = 0L, coreMs = 0L, stunMs = 0L, overheatMs = 0L, crackMs = 0L,
            splitMs = 0L, botRecoverMs = 0L, phaseBannerMs = 0L, slowMoMs = 0L, pendingPhase = 0, bossFlashMs = 0L,
            mood = RD_MOOD_NEUTRAL, moodMs = 0L,
        )
    }

    private fun nextSpawnMs(opp: OpponentSpec): Long {
        val base = RD_PU_SPAWN_MIN_MS + randomInt(RD_PU_SPAWN_SPAN_MS + 1)
        return if (opp.isBoss) (base / RD_PU_BOSS_FREQ).toLong() else base.toLong()
    }

    // ---- Power-ups -------------------------------------------------------------------------------------------------

    private fun stepPickup(ms: Long, dt: Float) {
        var s = w
        val p = s.pickup
        if (p == null) {
            val left = dec(s.puSpawnMs, ms)
            s = s.copy(puSpawnMs = left)
            if (left == 0L && s.sinceLaunchMs >= RD_PU_NO_SPAWN_AFTER_SERVE_MS && s.balls.isNotEmpty()) {
                val pool = unlockedPowerUps(s.matchNo)
                val kind = pool[randomInt(pool.size)]
                val vy = if (randomInt(2) == 0) RD_PU_DRIFT else -RD_PU_DRIFT
                s = s.copy(
                    pickup = Pickup(kind, (RD_COURT_L + RD_COURT_R) / 2f, RD_COURT_MID_Y, vy, 0L),
                    puSpawnMs = nextSpawnMs(s.opp),
                )
            }
            w = s
            return
        }
        val lo = RD_COURT_T + RD_PU_BOX
        val hi = RD_COURT_B - RD_PU_BOX
        var py = p.y + p.vy * dt
        var pvy = p.vy
        if (py < lo) { py = lo; pvy = abs(pvy) } else if (py > hi) { py = hi; pvy = -abs(pvy) }
        val age = p.ageMs + ms
        if (age >= RD_PU_LIFETIME_MS) {
            w = s.copy(pickup = null)
            return
        }
        val moved = p.copy(y = py, vy = pvy, ageMs = age)
        w = s.copy(pickup = moved)
        // The last player to touch the ball takes it; a fresh serve nobody has touched takes nothing.
        val reach = RD_BALL_R + RD_PU_BOX / 2f
        for (b in s.balls) {
            if (b.lastTouch != RD_NONE && abs(b.x - moved.x) <= reach && abs(b.y - moved.y) <= reach) {
                applyPowerUp(moved.kind, b.lastTouch)
                return
            }
        }
    }

    private fun applyPowerUp(kind: RallyPowerUp, by: Int) {
        var s = w
        val dur = kind.durationMs
        val mine = by == RD_PLAYER
        s = when (kind) {
            RallyPowerUp.Big -> if (mine) s.copy(playerBigMs = dur) else s.copy(botBigMs = dur)
            RallyPowerUp.Multi -> s.copy(multiMs = dur)
            RallyPowerUp.Shrink -> if (mine) s.copy(botShrinkMs = dur) else s.copy(playerShrinkMs = dur)
            RallyPowerUp.Slow -> if (mine) s.copy(ballSlowMs = dur) else s.copy(playerSlowMs = dur)
            RallyPowerUp.Freeze -> if (mine) s.copy(botFreezeMs = dur) else s.copy(playerFreezeMs = dur)
        }
        if (kind == RallyPowerUp.Multi && s.balls.size == 1) {
            val p0 = s.balls[0]
            val vy = if (abs(p0.vy) < 30f) 40f else -p0.vy
            val extra = RallyBall(
                id = s.nextBallId, x = p0.x, y = (p0.y + 10f).coerceIn(RD_COURT_T + RD_BALL_R, RD_COURT_B - RD_BALL_R),
                vx = p0.vx, vy = vy, lastTouch = p0.lastTouch,
            )
            s = s.copy(balls = s.balls + extra, nextBallId = s.nextBallId + 1)
        }
        w = s.copy(
            pickup = null, powerUpsGained = s.powerUpsGained + 1, lastPowerUp = kind, lastPowerUpTotalMs = dur,
        )
        particles.burst(s.pickup?.x ?: RD_FIELD_W / 2f, s.pickup?.y ?: RD_COURT_MID_Y, 8, 90f, 0f, 0f, 420f, 2, ParticlePool.PARTICLE_PAPER)
    }

    private fun emitHit(x: Float, y: Float, dir: Float) {
        particles.burst(x, y, 5, 70f, 0f, 0f, 260f, 1, ParticlePool.PARTICLE_PAPER)
    }

    private fun emitSmash(x: Float, y: Float) {
        particles.burst(x, y, 12, 130f, 0f, 0f, 380f, 2, ParticlePool.PARTICLE_PAPER)
        particles.burst(x, y, 6, 70f, 0f, 0f, 300f, 1, ParticlePool.PARTICLE_INK)
    }

    private fun emitGoal(x: Float, y: Float, by: Int) {
        particles.burst(if (by == RD_PLAYER) RD_COURT_R else RD_COURT_L, y, 10, 110f, 0f, 0f, 420f, 2, ParticlePool.PARTICLE_PAPER)
    }

    private fun explodeBoss() {
        val s = w
        val ox = RD_BOT_X + (randomInt(9) - 4)
        val oy = s.botY + (randomInt(41) - 20)
        particles.burst(ox, oy, 10, 150f, 20f, 60f, 520f, 2, ParticlePool.PARTICLE_PAPER)
        particles.burst(ox, oy, 6, 90f, 0f, 40f, 460f, 1, ParticlePool.PARTICLE_INK)
    }

    // ---- Test seam -------------------------------------------------------------------------------------------------

    internal fun forceForTest(
        matchNo: Int? = null,
        playerPts: Int? = null,
        botPts: Int? = null,
        stage: RallyStage? = null,
        stageMs: Long? = null,
        balls: List<RallyBall>? = null,
        playerY: Float? = null,
        botY: Float? = null,
        rally: Int? = null,
        score: Int? = null,
        windBanked: Int? = null,
        matchWins: Int? = null,
        server: Int? = null,
        sinceLaunchMs: Long? = null,
        puSpawnMs: Long? = null,
        pickup: Pickup? = null,
        clearPickup: Boolean = false,
        smashCdMs: Long? = null,
        curveCdMs: Long? = null,
        playerBigMs: Long? = null,
        botBigMs: Long? = null,
        playerShrinkMs: Long? = null,
        botShrinkMs: Long? = null,
        ballSlowMs: Long? = null,
        multiMs: Long? = null,
        weakTop: Boolean? = null,
        weakClockMs: Long? = null,
        coreMs: Long? = null,
        bossPhase: Int? = null,
        mind: BotMind? = null,
        botSmashCdMs: Long? = null,
        botFreezeMs: Long? = null,
        ladderCleared: Boolean? = null,
    ) {
        var s = state
        if (matchNo != null) {
            s = freshMatch(s, matchNo, playerPts ?: 0, botPts ?: 0).copy(stage = s.stage, stageMs = s.stageMs)
        }
        if (playerPts != null && matchNo == null) s = s.copy(playerPts = playerPts)
        if (botPts != null && matchNo == null) s = s.copy(botPts = botPts)
        if (stage != null) s = s.copy(stage = stage, stageMs = 0L, serveStep = 0)
        if (stageMs != null) s = s.copy(stageMs = stageMs)
        if (balls != null) s = s.copy(balls = balls, nextBallId = max(s.nextBallId, (balls.maxOfOrNull { it.id } ?: 0) + 1))
        if (playerY != null) s = s.copy(playerY = playerY, playerVy = 0f)
        if (botY != null) s = s.copy(botY = botY, botVy = 0f)
        if (rally != null) s = s.copy(rally = rally)
        if (score != null) s = s.copy(score = score)
        if (windBanked != null) s = s.copy(windBanked = windBanked)
        if (matchWins != null) s = s.copy(matchWins = matchWins)
        if (server != null) s = s.copy(server = server)
        if (sinceLaunchMs != null) s = s.copy(sinceLaunchMs = sinceLaunchMs)
        if (puSpawnMs != null) s = s.copy(puSpawnMs = puSpawnMs)
        if (pickup != null) s = s.copy(pickup = pickup)
        if (clearPickup) s = s.copy(pickup = null)
        if (smashCdMs != null) s = s.copy(smashCdMs = smashCdMs)
        if (curveCdMs != null) s = s.copy(curveCdMs = curveCdMs)
        if (playerBigMs != null) s = s.copy(playerBigMs = playerBigMs)
        if (botBigMs != null) s = s.copy(botBigMs = botBigMs)
        if (playerShrinkMs != null) s = s.copy(playerShrinkMs = playerShrinkMs)
        if (botShrinkMs != null) s = s.copy(botShrinkMs = botShrinkMs)
        if (ballSlowMs != null) s = s.copy(ballSlowMs = ballSlowMs)
        if (multiMs != null) s = s.copy(multiMs = multiMs)
        if (weakTop != null) s = s.copy(weakTop = weakTop)
        if (weakClockMs != null) s = s.copy(weakClockMs = weakClockMs)
        if (coreMs != null) s = s.copy(coreMs = coreMs)
        if (bossPhase != null) s = s.copy(bossPhase = bossPhase)
        if (mind != null) s = s.copy(mind = mind)
        if (botSmashCdMs != null) s = s.copy(botSmashCdMs = botSmashCdMs)
        if (botFreezeMs != null) s = s.copy(botFreezeMs = botFreezeMs)
        if (ladderCleared != null) s = s.copy(ladderCleared = ladderCleared)
        state = s
        w = s
    }

    // ---- State factory ---------------------------------------------------------------------------------------------

    private fun initialState(): RallyDuelState {
        val opp = opponentFor(1)
        val blank = RallyDuelState(
            opp = opp, score = 0, matchNo = 1, bestRank = 1, matchWins = 0, bestRally = 0, windBanked = 0, windsUsed = 0,
            playerPts = 0, botPts = 0, server = RD_PLAYER, matchResult = RD_RESULT_NONE, stage = RallyStage.Intro,
            stageMs = 0L, serveStep = 0, balls = emptyList(), nextBallId = 1, rally = 0, sinceLaunchMs = 0L,
            sincePlayerHitMs = BIG_AGE, lastPlayerHitBallId = 0,
            playerY = RD_COURT_MID_Y, playerVy = 0f, botY = RD_COURT_MID_Y, botVy = 0f,
            upHeld = false, downHeld = false, lastDir = 0,
            smashArmMs = 0L, smashCdMs = 0L, curveArmMs = 0L, curveCdMs = 0L, botSmashCdMs = 0L, botCurveCdMs = 0L,
            mind = BotMind(),
            pickup = null, puSpawnMs = 0L, playerBigMs = 0L, playerShrinkMs = 0L, botBigMs = 0L, botShrinkMs = 0L,
            playerSlowMs = 0L, ballSlowMs = 0L, playerFreezeMs = 0L, botFreezeMs = 0L, multiMs = 0L,
            lastPowerUp = null, lastPowerUpTotalMs = 0L,
            bossPhase = 0, weakTop = true, weakClockMs = 0L, coreMs = 0L, stunMs = 0L, overheatMs = 0L, crackMs = 0L,
            splitMs = 0L, botRecoverMs = 0L, phaseBannerMs = 0L, slowMoMs = 0L, pendingPhase = 0, bossFlashMs = 0L,
            animMs = 0L, shakeMs = 0L, flashMs = 0L, smashFlashMs = 0L, playerKickMs = 0L, botKickMs = 0L,
            pointFlashMs = 0L, moodMs = 0L, mood = RD_MOOD_NEUTRAL, lastHitY = RD_COURT_MID_Y, lastHitX = 0f,
            hitsPlayer = 0, hitsBot = 0, lastHitSpeed = 0f, lastPlayerHitKind = RD_HIT_NORMAL, wallBounces = 0,
            smashHits = 0, curveHits = 0, pointsWon = 0, pointsLost = 0, milestones = 0, powerUpsGained = 0,
            sweetSpots = 0, smashWins = 0, matchesWonCount = 0, secondWindsUsed = 0, introsShown = 0, serveTicks = 0,
            bossWarnings = 0, weakBreaks = 0, coreHits = 0, stuns = 0, phaseChanges = 0,
            bossDefeats = 0, overheats = 0, gapScores = 0, smashesWhiffed = 0,
            victories = 0, ladderCleared = false, runWon = false,
        )
        return intro(blank.copy(puSpawnMs = nextSpawnMs(opp)))
    }
}
