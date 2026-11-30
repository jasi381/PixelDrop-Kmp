package com.jasmeet.pixeldrop.rallyduel

import kotlin.math.abs

/**
 * What the bot is allowed to see this step: the ball it is tracking (already
 * chosen by the engine), where the player's paddle is, and its own paddle.
 * It never sees future ball state beyond [OpponentAi.predict]'s bounded
 * projection, and it does not model curves or the player's pick-ups.
 */
class BotView(
    val hasBall: Boolean,
    val ballX: Float,
    val ballY: Float,
    val ballVx: Float,
    val ballVy: Float,
    val ballSmashed: Boolean,
    val ballCurved: Boolean,
    val playerY: Float,
    val botHalf: Float,
)

/**
 * Pure bot brain: reaction delay, bounded-prediction intercept, aim error and
 * smash / curve decisions straight from the [OpponentSpec]. Deterministic for
 * a given injected `random`. Never perfect: it re-reads the ball only every
 * `reaction` ms, aims with a random error, cannot predict curves and moves at
 * a finite speed (see [paddleStep]).
 */
object OpponentAi {
    /** Prediction horizon: the bot looks at most this far ahead. */
    const val LOOKAHEAD_MS = 1_500L

    /** Boss-aware effective values, applying phase, fairness floors and weakness multipliers. */
    fun speed(spec: OpponentSpec, bossPhase: Int): Float =
        if (spec.boss == BossKind.Final && bossPhase == 3) spec.speed * RD_OVERDRIVE_SPEED else spec.speed

    fun smashChance(spec: OpponentSpec, bossPhase: Int): Int =
        if (spec.boss == BossKind.Final && bossPhase == 3) 60 else spec.smashPct

    fun curveChance(spec: OpponentSpec): Int = spec.curvePct

    /** Reaction delay against this ball; weaknesses only ever lengthen it, and it never drops below the floor. */
    fun reaction(spec: OpponentSpec, ballSmashed: Boolean): Long {
        val base = if (ballSmashed) (spec.reactionMs * spec.reactMulSmash).toLong() else spec.reactionMs
        return base.coerceAtLeast(RD_MIN_REACTION_MS)
    }

    /** Aim error (px, plus-minus) against this ball, floored at [RD_MIN_AIM_ERROR]. */
    fun aimError(spec: OpponentSpec, ballCurved: Boolean, ballSmashed: Boolean): Float {
        var e = spec.aimError
        if (ballCurved) e *= spec.aimMulCurve
        if (ballSmashed) e *= spec.aimMulSmash
        return e.coerceAtLeast(RD_MIN_AIM_ERROR)
    }

    /**
     * Where a ball at ([bx], [by]) moving ([vx], [vy]) will be when it reaches
     * [faceX], unfolding wall bounces; the lookahead is capped at [LOOKAHEAD_MS].
     * Ignores curve acceleration on purpose.
     */
    fun predict(bx: Float, by: Float, vx: Float, vy: Float, faceX: Float): Float {
        val lo = RD_COURT_T + RD_BALL_R
        val hi = RD_COURT_B - RD_BALL_R
        val span = hi - lo
        val t = if (abs(vx) < 1e-3f) LOOKAHEAD_MS / 1000f
        else ((faceX - bx) / vx).coerceIn(0f, LOOKAHEAD_MS / 1000f)
        val raw = by - lo + vy * t
        val period = 2f * span
        var m = raw % period
        if (m < 0f) m += period
        return lo + (if (m > span) period - m else m)
    }

    /**
     * Next plan. Re-reads the ball only when [BotMind.thinkMs] runs out; on a
     * new approach it rolls its smash / curve intent from the table.
     * [random] gives a uniform Int in 0 until n.
     */
    fun step(
        mind: BotMind, spec: OpponentSpec, bossPhase: Int, v: BotView, dtMs: Long, random: (Int) -> Int,
    ): BotMind {
        val approaching = v.hasBall && v.ballVx > 0f
        var m = mind
        if (approaching != m.approaching) {
            m = if (approaching) {
                m.copy(
                    approaching = true,
                    thinkMs = reaction(spec, v.ballSmashed),
                    wantSmash = random(100) < smashChance(spec, bossPhase),
                    wantCurve = random(100) < curveChance(spec),
                    blunder = if (random(100) >= 100 - spec.blunderPct) 1 else 0,
                )
            } else {
                m.copy(approaching = false, thinkMs = spec.reactionMs, wantSmash = false, wantCurve = false, blunder = 0)
            }
        }
        val think = m.thinkMs - dtMs
        if (think > 0L) return if (think == m.thinkMs) m else m.copy(thinkMs = think)
        return if (approaching) {
            val pred = predict(v.ballX, v.ballY, v.ballVx, v.ballVy, RD_BOT_FACE)
            val err = (random(2001) - 1000) / 1000f * aimError(spec, v.ballCurved, v.ballSmashed)
            // Aim the return at the far side from the player: contact below the centre sends it down.
            val side = if (v.playerY <= RD_COURT_MID_Y) 1f else -1f
            // A blunder drops the aim clean off the paddle (half height + ball + margin) on one side.
            val missSide = if (pred < RD_COURT_MID_Y) 1f else -1f // away from the nearest wall, so the paddle can really go there
            val miss = m.blunder * missSide * (v.botHalf + RD_BALL_R + BLUNDER_MARGIN)
            val target = pred - side * AIM_OFFSET * v.botHalf + err + miss
            m.copy(targetY = target, thinkMs = reaction(spec, v.ballSmashed))
        } else {
            val drift = (random(2001) - 1000) / 1000f * 10f
            m.copy(targetY = RD_COURT_MID_Y + drift, thinkMs = spec.reactionMs * 2L)
        }
    }

    /** One paddle motion step: velocity chases the capped desired speed over [RD_PADDLE_ACCEL_MS]. Returns the new velocity. */
    fun paddleVelocity(y: Float, vy: Float, targetY: Float, maxSpeed: Float, dtSec: Float, frozen: Boolean): Float {
        val want = if (frozen) 0f else {
            val d = targetY - y
            if (abs(d) < DEAD_ZONE) 0f else (d * 8f).coerceIn(-maxSpeed, maxSpeed)
        }
        val accel = maxSpeed / (RD_PADDLE_ACCEL_MS / 1000f)
        val dv = want - vy
        val maxDv = accel * dtSec
        return if (abs(dv) <= maxDv) want else vy + maxDv * (if (dv > 0f) 1f else -1f)
    }

    private const val AIM_OFFSET = 0.45f
    private const val DEAD_ZONE = 1.5f
    private const val BLUNDER_MARGIN = 10f
}
