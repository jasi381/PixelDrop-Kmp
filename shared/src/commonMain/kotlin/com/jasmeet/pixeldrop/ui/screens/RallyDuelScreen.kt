package com.jasmeet.pixeldrop.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.lerp
import com.jasmeet.pixeldrop.rallyduel.BallTrail
import com.jasmeet.pixeldrop.rallyduel.BossKind
import com.jasmeet.pixeldrop.rallyduel.RD_BALL_R
import com.jasmeet.pixeldrop.rallyduel.RD_BOSS_DEFEAT_MS
import com.jasmeet.pixeldrop.rallyduel.RD_BOT_X
import com.jasmeet.pixeldrop.rallyduel.RD_COURT_B
import com.jasmeet.pixeldrop.rallyduel.RD_COURT_L
import com.jasmeet.pixeldrop.rallyduel.RD_COURT_R
import com.jasmeet.pixeldrop.rallyduel.RD_COURT_T
import com.jasmeet.pixeldrop.rallyduel.RD_CURVE_COOLDOWN_MS
import com.jasmeet.pixeldrop.rallyduel.RD_FIELD_H
import com.jasmeet.pixeldrop.rallyduel.RD_FIELD_W
import com.jasmeet.pixeldrop.rallyduel.RD_FIGHT_LOCK_MS
import com.jasmeet.pixeldrop.rallyduel.RD_LADDER_RANKS
import com.jasmeet.pixeldrop.rallyduel.RD_MOOD_NEUTRAL
import com.jasmeet.pixeldrop.rallyduel.RD_PLAYER_X
import com.jasmeet.pixeldrop.rallyduel.RD_PU_BOX
import com.jasmeet.pixeldrop.rallyduel.RD_PU_LIFETIME_MS
import com.jasmeet.pixeldrop.rallyduel.RD_SMASH_COOLDOWN_MS
import com.jasmeet.pixeldrop.rallyduel.RD_WARNING_MS
import com.jasmeet.pixeldrop.rallyduel.RD_WEAK_SPOT_PX
import com.jasmeet.pixeldrop.rallyduel.RallyBall
import com.jasmeet.pixeldrop.rallyduel.RallyDuelState
import com.jasmeet.pixeldrop.rallyduel.RallyPowerUp
import com.jasmeet.pixeldrop.rallyduel.RallyStage
import com.jasmeet.pixeldrop.rallyduel.opponentFor
import com.jasmeet.pixeldrop.ridgerunner.ParticlePool
import com.jasmeet.pixeldrop.ui.components.GLYPH_ADVANCE
import com.jasmeet.pixeldrop.ui.components.drawPixelGlyph
import com.jasmeet.pixeldrop.ui.components.drawPixelInt
import com.jasmeet.pixeldrop.ui.components.drawPixelText
import com.jasmeet.pixeldrop.ui.components.drawPixelTextCentered
import com.jasmeet.pixeldrop.ui.components.drawPixelTextRightAligned
import com.jasmeet.pixeldrop.ui.components.pixelIntDigits
import com.jasmeet.pixeldrop.ui.theme.PixelDropColors
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

private val INK = PixelDropColors.LcdDark
private val PAPER = PixelDropColors.LcdGreenBright
private val COURT = PixelDropColors.LcdGreen
private val MID = lerp(PAPER, INK, 0.55f)
private val LOW = lerp(PAPER, INK, 0.32f)
private val FAINT = lerp(PAPER, INK, 0.14f)
private val BAND = lerp(COURT, INK, 0.07f)

/** World shake: decaying integer offset. */
private const val SHAKE_FULL_MS = 200L
private const val HUD_ROW2 = 12f
private const val HUD_ROW3 = 21f

/**
 * RALLY DUEL LCD. World layers, back to front: court paper with scanline bands,
 * walls, goal dots, pulsing centre line, power-up pickup, trail, balls, both
 * paddles (boss skins, weak spot, core, twin gap), cooldown pips, smash streaks,
 * particles and the flash overlay; all of that shakes. Screen-space on top (never
 * shaking): the scoreboard / HUD, serve and phase banners and the match-flow cards
 * (intro, ladder strip, second wind, boss defeat). Everything reads simulated
 * timers from [RallyDuelState], so pause freezes it; the painter is remembered once
 * and the draw path indexes static tables only (no per-frame allocation).
 */
@Composable
fun RallyDuelScreen(
    state: RallyDuelState,
    particles: ParticlePool,
    trail: BallTrail,
    modifier: Modifier = Modifier,
    /** Stored best score: the LADDER CLEARED screen shows NEW BEST when the run already beats it. */
    highScore: Int = 0,
) {
    val reducedMotion = rememberReducedMotion()
    if (state.stage == RallyStage.Victory) {
        RallyDuelVictoryScreen(state, particles, highScore, reducedMotion, modifier)
        return
    }
    val painter = remember { RallyPainter() }
    Canvas(modifier.fillMaxSize()) {
        with(painter) { render(state, particles, trail) }
    }
}

private class RallyPainter {
    private var scale = 1f
    private var baseOx = 0f
    private var baseOy = 0f
    private var ox = 0f
    private var oy = 0f
    private var anim = 0L
    private var px1 = 1f
    private var px2 = 2f
    private var px3 = 3f

    /** Snapped virtual-pixel rect (floored on the device grid so neighbours never leave seams). */
    private fun DrawScope.r(c: Color, x: Float, y: Float, w: Float, h: Float) {
        val l = floor(ox + x * scale)
        val tp = floor(oy + y * scale)
        val rt = floor(ox + (x + w) * scale)
        val bt = floor(oy + (y + h) * scale)
        drawRect(c, Offset(l, tp), Size(maxOf(rt - l, 1f), maxOf(bt - tp, 1f)))
    }

    private fun DrawScope.spr(sp: Sprite, x: Float, y: Float, unit: Float, ink: Color, detail: Color, mid: Color) {
        for (row in 0 until sp.height) {
            val cs = sp.cells[row]
            var c = 0
            while (c < sp.width) {
                val ch = cs[c]
                if (ch == '.') { c++; continue }
                var e = c + 1
                while (e < sp.width && cs[e] == ch) e++
                r(if (ch == 'o') detail else if (ch == '+') mid else ink, x + c * unit, y + row * unit, (e - c) * unit, unit)
                c = e
            }
        }
    }

    private fun DrawScope.text(str: String, x: Float, y: Float, px: Float, c: Color, reveal: Float = 1f) =
        drawPixelText(str, Offset(floor(baseOx + x * scale), floor(baseOy + y * scale)), px, c, reveal)

    private fun DrawScope.textC(str: String, y: Float, px: Float, c: Color, reveal: Float = 1f) =
        drawPixelTextCentered(str, floor(baseOx + RD_FIELD_W / 2f * scale), floor(baseOy + y * scale), px, c, reveal)

    fun DrawScope.render(s: RallyDuelState, p: ParticlePool, trail: BallTrail) {
        scale = min(size.width / RD_FIELD_W, size.height / RD_FIELD_H)
        baseOx = floor((size.width - RD_FIELD_W * scale) / 2f)
        baseOy = floor((size.height - RD_FIELD_H * scale) / 2f)
        px1 = maxOf(1f, scale.roundToInt().toFloat())
        px2 = maxOf(2f, (scale * 2f).roundToInt().toFloat())
        px3 = maxOf(3f, (scale * 3f).roundToInt().toFloat())
        anim = s.animMs
        ox = baseOx
        oy = baseOy
        drawRect(COURT, Offset.Zero, size)

        when (s.stage) {
            RallyStage.Intro -> {
                if (s.isBossMatch) drawBossIntro(s) else drawIntro(s)
                return
            }
            RallyStage.Strip -> {
                drawStrip(s)
                return
            }
            else -> Unit
        }

        // World, shaken.
        val amp = (s.shakeMs * 3L / SHAKE_FULL_MS).toInt()
        ox = baseOx + if ((s.shakeMs / 35L) % 2L == 0L) amp * scale else -amp * scale
        oy = baseOy + if ((s.shakeMs / 50L) % 2L == 0L) (amp / 2) * scale else 0f
        drawCourt(s)
        drawPickup(s)
        drawTrailAndBalls(s, trail)
        drawPlayerPaddle(s)
        drawBotPaddle(s)
        drawStreaks(s)
        drawParticles(p)
        if (s.flashMs > 0L) {
            r(INK.copy(alpha = 0.10f + 0.30f * (s.flashMs / 200f).coerceIn(0f, 1f)), 0f, 0f, RD_FIELD_W, RD_FIELD_H)
        }
        // Screen space: nothing below shakes.
        ox = baseOx
        oy = baseOy
        drawHud(s)
        when (s.stage) {
            RallyStage.Serve -> drawServe(s)
            RallyStage.Play -> if (s.rally >= 10 && s.rally % 10 < 2 && s.sincePlayerHitMs < 400L) drawMilestone(s)
            RallyStage.PhaseBanner -> drawPhaseBanner(s)
            RallyStage.MatchWon -> drawBanner("MATCH WON", "BONUS 500 X RANK", s)
            RallyStage.BossDefeat -> drawDefeat(s)
            RallyStage.SecondWind -> drawBanner("SECOND WIND", "REPLAY FROM 3-3", s)
            RallyStage.RunOver -> drawBanner("RUN OVER", "THE LADDER ENDS HERE", s)
            // LADDER CLEARED has its own screen (RallyDuelVictoryScreen); the court is never drawn under it.
            RallyStage.Victory -> Unit
            RallyStage.PointPause -> drawPointPause(s)
            else -> Unit
        }
    }

    // ---- Court ----

    private fun DrawScope.drawCourt(s: RallyDuelState) {
        r(COURT, RD_COURT_L, RD_COURT_T, RD_COURT_R - RD_COURT_L, RD_COURT_B - RD_COURT_T)
        // Scanline tone bands.
        var k = 1
        while (k < 20) {
            r(BAND, RD_COURT_L, RD_COURT_T + k * 6f, RD_COURT_R - RD_COURT_L, 6f)
            k += 2
        }
        // Walls (two px) and match-point glow.
        val glow = s.matchPoint
        val wallColor = if (glow && (anim / 160L) % 2L == 0L) MID else INK
        r(wallColor, RD_COURT_L - 1f, RD_COURT_T - 2f, RD_COURT_R - RD_COURT_L + 2f, 2f)
        r(wallColor, RD_COURT_L - 1f, RD_COURT_B, RD_COURT_R - RD_COURT_L + 2f, 2f)
        if (glow) {
            val pulse = 0.5f + 0.5f * sin(anim * 0.012f)
            r(INK.copy(alpha = 0.10f + 0.12f * pulse), RD_COURT_L, RD_COURT_T, 2f, RD_COURT_B - RD_COURT_T)
            r(INK.copy(alpha = 0.10f + 0.12f * pulse), RD_COURT_R - 2f, RD_COURT_T, 2f, RD_COURT_B - RD_COURT_T)
        }
        // Goal dots.
        var y = RD_COURT_T + 2f
        while (y < RD_COURT_B - 1f) {
            r(LOW, RD_COURT_L, y, 1f, 2f)
            r(LOW, RD_COURT_R - 1f, y, 1f, 2f)
            y += 4f
        }
        // Dashed centre line: pulses faster and stronger as the rally multiplier climbs.
        val mult = s.multiplier
        val pulse = 0.5f + 0.5f * sin(anim * (0.004f + 0.003f * mult))
        val line = lerp(LOW, if (mult >= 3) INK else MID, pulse)
        y = RD_COURT_T + 2f
        while (y < RD_COURT_B - 4f) {
            r(line, 79f, y, 2f, 4f)
            y += 8f
        }
    }

    // ---- Pickups ----

    private fun DrawScope.drawPickup(s: RallyDuelState) {
        val p = s.pickup ?: return
        // Blinks while about to expire.
        if (p.ageMs > RD_PU_LIFETIME_MS - 2_000L && (anim / 120L) % 2L == 0L) return
        val shimmer = (anim / 150L) % 2L == 0L
        val x = p.x - RD_PU_BOX / 2f
        val y = p.y - RD_PU_BOX / 2f
        r(INK, x, y, RD_PU_BOX, RD_PU_BOX)
        r(if (shimmer) PAPER else COURT, x + 1f, y + 1f, RD_PU_BOX - 2f, RD_PU_BOX - 2f)
        val icon = RallySprites.ICON7[p.kind.ordinal]
        spr(icon, x + 0.5f, y + 0.5f, 1f, INK, INK, MID)
        // Sparkle ticks.
        val k = ((anim / 90L) % 4L).toInt()
        r(INK, x - 2f + k, y - 2f, 1f, 1f)
        r(INK, x + RD_PU_BOX + 1f - k, y + RD_PU_BOX + 1f, 1f, 1f)
    }

    // ---- Ball and trail ----

    private fun DrawScope.drawTrailAndBalls(s: RallyDuelState, trail: BallTrail) {
        for (slot in s.balls.indices) {
            val b = s.balls[slot]
            val n = trail.count[slot]
            // Stepped-tone trail; a curving ball also wobbles its tail in a swirl.
            for (age in 1 until min(n, 5)) {
                val tone = if (age <= 1) MID else if (age <= 3) LOW else FAINT
                val size = if (age <= 2) 3f else 2f
                var tx = trail.sampleX(slot, age)
                var ty = trail.sampleY(slot, age)
                if (b.curved && b.curveMs > 0L) ty += if ((age + (anim / 70L).toInt()) % 2 == 0) 1.5f else -1.5f
                r(tone, tx - size / 2f, ty - size / 2f, size, size)
            }
            drawBall(b, slot)
        }
    }

    private fun DrawScope.drawBall(b: RallyBall, slot: Int) {
        val x = b.x - RD_BALL_R
        val y = b.y - RD_BALL_R
        if (slot > 0) {
            // MULTI ball: hollow.
            r(INK, x, y, 4f, 4f)
            r(COURT, x + 1f, y + 1f, 2f, 2f)
        } else {
            r(INK, x, y, 4f, 4f)
            r(PAPER, x + 0.5f, y + 0.5f, 1f, 1f)
        }
        if (b.smashed) {
            r(INK, x - 1f, y - 1f, 6f, 1f)
            r(INK, x - 1f, y + 4f, 6f, 1f)
        }
    }

    // ---- Paddles ----

    private fun DrawScope.drawPlayerPaddle(s: RallyDuelState) {
        val half = s.playerHalf
        val kick = (s.playerKickMs / 140f).coerceIn(0f, 1f)
        val flip = s.playerKickMs > 90L
        val len = 2f * half - 2f * kick
        val x = RD_PLAYER_X - 2f - 1.5f * kick
        val top = s.playerY - len / 2f
        if (flip) {
            r(INK, x - 0.5f, top - 0.5f, 5f, len + 1f)
            r(PAPER, x + 0.5f, top + 0.5f, 3f, len - 1f)
        } else {
            r(INK, x, top, 4f, len)
            r(MID, x + 1f, top + 1f, 1f, len - 2f)
        }
        // Effects around the paddle.
        if (s.playerBigMs > 0L) {
            r(INK, x - 1f, top - 2f, 6f, 1f)
            r(INK, x - 1f, top + len + 1f, 6f, 1f)
        }
        if (s.playerShrinkMs > 0L) {
            var yy = top
            while (yy < top + len) { r(PAPER, x + 1f, yy, 2f, 1f); yy += 4f }
        }
        if (s.playerFrozen) {
            var yy = top + ((anim / 100L) % 3L)
            while (yy < top + len) { r(PAPER, x, yy, 4f, 1f); yy += 3f }
        }
        if (s.playerSlowMs > 0L && (anim / 100L) % 2L == 0L) r(MID, x - 3f, s.playerY - 1f, 2f, 2f)
        // Cooldown pips: smash (top) and curve (bottom) fill as they recharge.
        drawPip(6f, s.playerY - 8f, 1f - s.smashCdMs / RD_SMASH_COOLDOWN_MS.toFloat(), s.smashReady)
        drawPip(6f, s.playerY + 2f, 1f - s.curveCdMs / RD_CURVE_COOLDOWN_MS.toFloat(), s.curveReady)
    }

    private fun DrawScope.drawPip(x: Float, y: Float, fill: Float, ready: Boolean) {
        r(INK, x, y, 4f, 6f)
        r(COURT, x + 1f, y + 1f, 2f, 4f)
        val h = (4f * fill.coerceIn(0f, 1f)).toInt().toFloat()
        if (h > 0f) r(if (ready) INK else MID, x + 1f, y + 5f - h, 2f, h)
    }

    private fun DrawScope.drawBotPaddle(s: RallyDuelState) {
        val kick = (s.botKickMs / 140f).coerceIn(0f, 1f)
        val flip = s.botKickMs > 90L
        val x = RD_BOT_X - 2f + 1.5f * kick
        val stunned = s.stunMs > 0L
        val flash = s.bossFlashMs > 0L && (anim / 60L) % 2L == 0L
        val ink = if (flash) PAPER else INK
        val face = if (flash) INK else if (flip) PAPER else MID
        if (s.twinPaddles) {
            drawTwin(s, x, ink, face)
        } else {
            val len = s.botLength - 2f * kick
            val top = s.botY - len / 2f
            r(ink, x, top, 4f, len)
            r(face, x + 1f, top + 1f, 1f, len - 2f)
            if (s.opp.boss == BossKind.Mid) drawIronPlating(s, x, top, len)
            else if (s.isFinalBoss) drawZenithSingle(s, x, top, len)
            else if (s.opp.paddleScale > 1.1f) {
                r(PAPER, x + 2f, top + 2f, 1f, len - 4f)
            }
        }
        if (s.botBigMs > 0L) {
            r(INK, x - 1f, s.botY - s.botHalf - 2f, 6f, 1f)
            r(INK, x - 1f, s.botY + s.botHalf + 1f, 6f, 1f)
        }
        if (s.botFrozen && !stunned) {
            var yy = s.botY - s.botHalf + ((anim / 100L) % 3L)
            while (yy < s.botY + s.botHalf) { r(PAPER, x, yy, 4f, 1f); yy += 3f }
        }
        if (stunned) drawStunStars(s, x)
        if (s.recoverSlow()) r(MID, x + 5f, s.botY - 1f, 2f, 2f)
    }

    private fun RallyDuelState.recoverSlow(): Boolean = botRecoverMs > 0L && (animMs / 120L) % 2L == 0L

    private fun DrawScope.drawStunStars(s: RallyDuelState, x: Float) {
        val k = ((anim / 90L) % 4L).toInt()
        val cy = s.botY - s.botHalf - 5f
        r(INK, x - 4f + k * 2f, cy + (k % 2), 2f, 2f)
        r(INK, x + 6f - k * 2f, cy + ((k + 1) % 2), 2f, 2f)
        r(MID, x + 1f, cy - 2f + (k % 2), 2f, 2f)
    }

    /** BULWARK: riveted iron plates, the glowing 8 px weak spot, telegraph and crack. */
    private fun DrawScope.drawIronPlating(s: RallyDuelState, x: Float, top: Float, len: Float) {
        var yy = top + 5f
        while (yy < top + len - 3f) {
            r(PAPER, x + 1f, yy, 2f, 1f)
            yy += 6f
        }
        r(PAPER, x + 3f, top + 1f, 1f, 1f)
        r(PAPER, x + 3f, top + len - 2f, 1f, 1f)
        // Weak spot segment (top or bottom end), plus the 400 ms telegraph on the other end.
        val spotLen = minOf(RD_WEAK_SPOT_PX, len / 2f)
        val spotTop = if (s.weakTop) top else top + len - spotLen
        val glow = (anim / 100L) % 2L == 0L
        r(if (glow) PAPER else COURT, x - 1f, spotTop, 6f, spotLen)
        r(INK, x - 1f, spotTop, 6f, 1f)
        r(INK, x - 1f, spotTop + spotLen - 1f, 6f, 1f)
        r(INK, x - 1f, spotTop, 1f, spotLen)
        if (s.weakTelegraph && (anim / 70L) % 2L == 0L) {
            val nextTop = if (s.weakTop) top + len - spotLen else top
            r(MID, x - 3f, nextTop, 2f, spotLen)
            r(MID, x + 5f, nextTop, 2f, spotLen)
        }
        if (s.crackMs > 0L) {
            // Crack lines, zig-zagging across the plate.
            var cy = top + 3f
            var k = 0
            while (cy < top + len - 3f) {
                r(PAPER, x + (if (k % 2 == 0) 0f else 2f), cy, 2f, 1f)
                cy += 3f; k++
            }
        }
    }

    /** ZENITH: glowing edge, and the core diamond when it is open. */
    private fun DrawScope.drawZenithSingle(s: RallyDuelState, x: Float, top: Float, len: Float) {
        val glow = (anim / 120L) % 2L == 0L
        r(if (glow) PAPER else MID, x - 1f, top + 1f, 1f, len - 2f)
        if (s.bossPhase == 3) {
            // Overdrive flames trail behind the paddle; the heat bar is in the HUD.
            val k = ((anim / 70L) % 3L).toFloat()
            r(MID, x + 5f, top + 2f + k, 2f, 2f)
            r(MID, x + 5f, top + len - 4f - k, 2f, 2f)
        }
        if (s.coreOpen) drawCore(s.botY, x - 2f, glow)
    }

    private fun DrawScope.drawCore(cy: Float, x: Float, glow: Boolean) {
        val c = if (glow) PAPER else COURT
        r(INK, x - 1f, cy - 5f, 8f, 10f)
        r(c, x, cy - 4f, 6f, 8f)
        r(INK, x + 2f, cy - 2f, 2f, 4f)
    }

    /** ZENITH phase 2: two 14 px paddles with a hole between them; the core sits on the inner edges. */
    private fun DrawScope.drawTwin(s: RallyDuelState, x: Float, ink: Color, face: Color) {
        val g = s.twinGap / 2f
        val upTop = s.botY - g - 14f
        val loTop = s.botY + g
        r(ink, x, upTop, 4f, 14f)
        r(face, x + 1f, upTop + 1f, 1f, 12f)
        r(ink, x, loTop, 4f, 14f)
        r(face, x + 1f, loTop + 1f, 1f, 12f)
        val glow = (anim / 120L) % 2L == 0L
        r(if (glow) PAPER else MID, x - 1f, upTop + 1f, 1f, 12f)
        r(if (glow) PAPER else MID, x - 1f, loTop + 1f, 1f, 12f)
        // Gap markers: little arrows pointing into the hole.
        r(MID, x + 5f, s.botY - 1f, 2f, 2f)
        if (s.coreOpen) {
            val c = if (glow) PAPER else COURT
            r(INK, x - 2f, s.botY - g - 8f, 8f, 8f)
            r(c, x - 1f, s.botY - g - 7f, 6f, 6f)
            r(INK, x - 2f, s.botY + g, 8f, 8f)
            r(c, x - 1f, s.botY + g + 1f, 6f, 6f)
        }
    }

    // ---- Streaks and particles ----

    private fun DrawScope.drawStreaks(s: RallyDuelState) {
        if (s.smashFlashMs <= 0L) return
        val t = 1f - s.smashFlashMs / 160f
        val len = 8f + 28f * t
        val x0 = s.lastHitX
        val dir = if (s.lastHitX < 80f) 1f else -1f
        val y = s.lastHitY
        for (k in -1..1) {
            val sx = if (dir > 0f) x0 + 3f else x0 - 3f - len
            r(MID, sx, y + k * 4f, len, 1f)
        }
    }

    private fun DrawScope.drawParticles(p: ParticlePool) {
        for (i in 0 until p.capacity) {
            val life = p.lifeMs[i]
            if (life <= 0f) continue
            val a = (life / p.maxLifeMs[i]).coerceIn(0f, 1f)
            val base = if (p.tone[i] == ParticlePool.PARTICLE_INK) INK else PAPER
            val c = if (a > 0.5f) base else base.copy(alpha = 0.35f + a)
            val sz = p.size[i].toFloat()
            r(c, p.x[i] - sz / 2f, p.y[i] - sz / 2f, sz, sz)
        }
    }

    // ---- HUD ----

    private fun DrawScope.drawHud(s: RallyDuelState) {
        // Left column: score, rally counter with multiplier chip, power-up bar and second-wind pip.
        drawPixelInt(minOf(s.score, 999_999), 6, floor(baseOx + 3f * scale), floor(baseOy + 3f * scale), px1, INK)
        text("R", 3f, HUD_ROW2, px1, INK)
        drawPixelInt(minOf(s.rally, 99), 2, floor(baseOx + 10f * scale), floor(baseOy + HUD_ROW2 * scale), px1, INK)
        if (s.rally >= 5) {
            r(INK, 25f, HUD_ROW2 - 1f, 12f, 9f)
            val gx = floor(baseOx + 26.5f * scale)
            val gy = floor(baseOy + HUD_ROW2 * scale)
            drawPixelGlyph('X', gx, gy, px1 * 0.9f, PAPER)
            drawPixelGlyph('0' + s.multiplier, gx + 6f * px1 * 0.9f, gy, px1 * 0.9f, PAPER)
        }
        drawPowerBar(s)
        if (s.windBanked > 0) {
            r(INK, 3f, HUD_ROW3, 9f, 5f)
            r(PAPER, 4f, HUD_ROW3 + 1f, 3f, 3f)
            r(PAPER, 8f, HUD_ROW3 + 1f, 3f, 3f)
        }
        // Centre: the big scoreboard, you : bot.
        val pw = (pixelIntDigits(s.playerPts) * GLYPH_ADVANCE - 1) * px3
        val flashOn = s.pointFlashMs <= 0L || (s.pointFlashMs / 70L) % 2L == 0L
        val digitColor = if (flashOn) INK else MID
        drawPixelInt(s.playerPts, 1, floor(baseOx + 72f * scale) - pw, floor(baseOy + 3f * scale), px3, digitColor)
        drawPixelGlyph(':', floor(baseOx + 75f * scale), floor(baseOy + 3f * scale), px3, INK)
        drawPixelInt(s.botPts, 1, floor(baseOx + 86f * scale), floor(baseOy + 3f * scale), px3, digitColor)
        // Right corner: portrait mini with 2-frame reactions, rank, name and boss marks.
        r(INK, 139f, 0f, 18f, 18f)
        r(COURT, 140f, 1f, 16f, 16f)
        val bob = if (s.mood != RD_MOOD_NEUTRAL && (anim / 140L) % 2L == 0L) 1f else 0f
        spr(RallySprites.portrait(s.opp.rank, s.mood), 140f, 1f - bob, 1f, INK, PAPER, MID)
        drawPixelTextRightAligned(s.opp.name, floor(baseOx + 157f * scale), floor(baseOy + 19f * scale), px1, INK)
        val rankW = (pixelIntDigits(s.matchNo) * GLYPH_ADVANCE - 1) * px1
        drawPixelInt(s.matchNo, 1, floor(baseOx + 136f * scale) - rankW, floor(baseOy + 3f * scale), px1, INK)
        drawPixelGlyph('R', floor(baseOx + 136f * scale) - rankW - GLYPH_ADVANCE * px1, floor(baseOy + 3f * scale), px1, INK)
        if (s.isBossMatch) {
            spr(if (s.isFinalBoss) RallySprites.CROWN else RallySprites.SHIELD, 126f, 12f, 1f, INK, INK, MID)
            if (s.isFinalBoss) {
                // Phase pips and the overheat bar sit in the court corner.
                for (i in 0 until 3) {
                    r(INK, 127f + i * 5f, 30f, 4f, 4f)
                    if (i >= s.bossPhase) r(COURT, 128f + i * 5f, 31f, 2f, 2f)
                }
                if (s.bossPhase == 3) {
                    r(INK, 127f, 36f, 28f, 4f)
                    r(COURT, 128f, 37f, 26f, 2f)
                    r(INK, 128f, 37f, (26f * s.bossHeat).toInt().toFloat(), 2f)
                }
            }
        }
    }

    private fun DrawScope.drawPowerBar(s: RallyDuelState) {
        val kind = s.lastPowerUp ?: return
        val left = when (kind) {
            RallyPowerUp.Big -> maxOf(s.playerBigMs, s.botBigMs)
            RallyPowerUp.Multi -> s.multiMs
            RallyPowerUp.Shrink -> maxOf(s.playerShrinkMs, s.botShrinkMs)
            RallyPowerUp.Slow -> maxOf(s.ballSlowMs, s.playerSlowMs)
            RallyPowerUp.Freeze -> maxOf(s.botFreezeMs, s.playerFreezeMs)
        }
        if (left <= 0L) return
        spr(RallySprites.ICON7[kind.ordinal], 15f, HUD_ROW3 - 2f, 1f, INK, INK, MID)
        val w = 34f
        r(INK, 24f, HUD_ROW3, w, 4f)
        r(COURT, 25f, HUD_ROW3 + 1f, w - 2f, 2f)
        r(INK, 25f, HUD_ROW3 + 1f, ((w - 2f) * left / s.lastPowerUpTotalMs.coerceAtLeast(1L)).toInt().toFloat(), 2f)
    }

    // ---- Banners ----

    private fun DrawScope.drawServe(s: RallyDuelState) {
        val go = s.serveStep >= 3
        val label = if (go) "GO" else "READY"
        val pop = ((s.stageMs % 233L) / 233f)
        textC(label, 60f - 3f * (1f - pop), if (go) px3 * 1.4f else px3, INK)
        // Three countdown dots.
        for (i in 0 until 3) {
            r(if (i < s.serveStep) INK else MID, 71f + i * 6f, 84f, 4f, 4f)
        }
        // Serve direction hint: the serving side blinks.
        val serverLeft = s.server == 1
        if ((anim / 150L) % 2L == 0L) r(INK, if (serverLeft) 22f else 134f, RD_COURT_T + 56f, 4f, 4f)
    }

    private fun DrawScope.drawMilestone(s: RallyDuelState) {
        val b = if (s.rally >= 20) "RALLY 20" else "RALLY 10"
        r(INK, 52f, 36f, 56f, 11f)
        textC(b, 38f, px1, PAPER)
    }

    private fun DrawScope.drawPointPause(s: RallyDuelState) {
        if ((anim / 100L) % 2L == 0L) return
        val scored = s.mood == 2
        r(INK, if (scored) 112f else 20f, RD_COURT_T + 2f, 28f, 9f)
        text(if (scored) "POINT" else "MISS", if (scored) 115f else 23f, RD_COURT_T + 3f, px1, PAPER)
    }

    private fun DrawScope.drawBanner(title: String, sub: String, s: RallyDuelState) {
        val t = (s.stageMs / 180f).coerceIn(0f, 1f)
        val boxW = 124f
        val boxH = 30f
        val bx = (RD_FIELD_W - boxW) / 2f
        val by = 60f - boxH / 2f * t
        r(INK, bx, by, boxW, boxH * t.coerceAtLeast(0.2f))
        if (t > 0.6f) {
            r(PAPER, bx + 2f, by + 2f, boxW - 4f, 1f)
            r(PAPER, bx + 2f, by + boxH * t - 3f, boxW - 4f, 1f)
            textC(title, by + 6f, px2, PAPER)
            textC(sub, by + 20f, px1, PAPER)
        }
    }

    private fun DrawScope.drawPhaseBanner(s: RallyDuelState) {
        val ms = s.stageMs
        // Flash on the beat, then a held banner.
        if (ms < 240L) r(INK.copy(alpha = 0.45f * (1f - ms / 240f)), 0f, 0f, RD_FIELD_W, RD_FIELD_H)
        val boxW = 132f
        val boxH = 36f
        val bx = (RD_FIELD_W - boxW) / 2f
        val by = 56f
        r(INK, bx, by, boxW, boxH)
        r(PAPER, bx + 2f, by + 2f, boxW - 4f, 1f)
        r(PAPER, bx + 2f, by + boxH - 3f, boxW - 4f, 1f)
        textC("PHASE", by + 6f, px2, PAPER)
        drawPixelInt(s.bossPhase, 1, floor(baseOx + 118f * scale), floor(baseOy + (by + 6f) * scale), px2, PAPER)
        val line = if (s.bossPhase == 2) "TWIN PADDLES" else "OVERDRIVE"
        textC(line, by + 22f, px1, PAPER)
        // Slow-motion beat: horizontal speed lines for the first 600 ms.
        if (s.slowMoMs > 0L) {
            var y = 30f + (anim / 40L) % 8L
            while (y < 140f) { r(MID, 4f, y, 18f, 1f); r(MID, 138f, y, 18f, 1f); y += 16f }
        }
    }

    private fun DrawScope.drawDefeat(s: RallyDuelState) {
        val t = s.stageMs.toFloat() / RD_BOSS_DEFEAT_MS
        // Strobing explosion rings around the fallen boss.
        val k = ((s.stageMs / 120L) % 5L).toFloat()
        val rr = 4f + k * 5f
        val bx = RD_BOT_X
        r(MID, bx - rr, s.botY - 1f, rr * 2f, 2f)
        r(MID, bx - 1f, s.botY - rr, 2f, rr * 2f)
        if ((s.stageMs / 90L) % 2L == 0L) r(INK.copy(alpha = 0.25f), 0f, 0f, RD_FIELD_W, RD_FIELD_H)
        if (t > 0.15f) drawBanner("BOSS DOWN", "BONUS 1000 X RANK", s)
    }

    // ---- Intro cards ----

    /** 0..1 progress of [t] through [start, start + span], for staged reveals (no lambda, no allocation). */
    private fun rev(t: Long, start: Long, span: Long): Float = ((t - start).toFloat() / span).coerceIn(0f, 1f)

    private fun DrawScope.arrow(up: Boolean, x: Float, y: Float, c: Color) {
        spr(if (up) RallySprites.ARROW_UP else RallySprites.ARROW_DOWN, x, y, 1f, c, c, c)
    }

    private fun DrawScope.drawIntro(s: RallyDuelState) {
        val o = s.opp
        val reveal = (s.stageMs / 260f).coerceIn(0f, 1f)
        r(INK, 0f, 0f, RD_FIELD_W, 14f)
        text("MATCH", 6f, 4f, px1, PAPER)
        drawPixelInt(s.matchNo, 1, floor(baseOx + 38f * scale), floor(baseOy + 4f * scale), px1, PAPER)
        text("FIRST TO", 96f, 4f, px1, PAPER)
        drawPixelInt(o.target, 1, floor(baseOx + 146f * scale), floor(baseOy + 4f * scale), px1, PAPER)
        // Portrait 16 x 16 at 3x with a frame.
        r(INK, 5f, 28f, 54f, 54f)
        r(COURT, 6f, 29f, 52f, 52f)
        spr(RallySprites.portrait(o.rank, RD_MOOD_NEUTRAL), 8f, 31f, 3f, INK, PAPER, MID)
        text(o.name, 66f, 30f, px2, INK, reveal)
        text(o.title, 66f, 48f, px1, MID, reveal)
        arrow(true, 66f, 62f, INK)
        text(o.strong[0], 74f, 62f, px1, INK, reveal)
        arrow(false, 66f, 76f, INK)
        text(o.weak[0], 74f, 76f, px1, INK, reveal)
        textC(o.tip, 98f, px1, INK, reveal)
        r(MID, 6f, 112f, 148f, 1f)
        val blink = (anim / 400L) % 2L == 0L
        textC("A: SKIP", 126f, px1, if (blink) INK else MID)
    }

    private fun DrawScope.drawBossIntro(s: RallyDuelState) {
        val o = s.opp
        val ms = s.stageMs
        if (ms < RD_WARNING_MS) {
            // Flashing WARNING banner with the siren.
            val on = (ms / 140L) % 2L == 0L
            drawRect(if (on) INK else COURT, Offset.Zero, size)
            val c = if (on) PAPER else INK
            var x = -((ms / 30L) % 16L).toFloat()
            while (x < RD_FIELD_W) { r(c, x, 14f, 8f, 4f); r(c, x + 8f, 132f, 8f, 4f); x += 16f }
            textC("WARNING", 52f, px3, c)
            textC(if (o.boss == BossKind.Final) "FINAL BOSS" else "MID BOSS", 82f, px2, c)
            textC("APPROACHING", 102f, px1, c)
            return
        }
        val t = ms - RD_WARNING_MS
        r(INK, 0f, 0f, RD_FIELD_W, 12f)
        text("MATCH", 4f, 3f, px1, PAPER)
        drawPixelInt(s.matchNo, 1, floor(baseOx + 36f * scale), floor(baseOy + 3f * scale), px1, PAPER)
        text(if (o.boss == BossKind.Final) "FINAL BOSS" else "MID BOSS", 96f, 3f, px1, PAPER)
        // Portrait 32 x 32.
        val pr = rev(t, 0L, 300L)
        if (pr > 0f) {
            r(INK, 4f, 15f, 36f, 36f)
            r(COURT, 5f, 16f, 34f, 34f)
            val mood = if ((anim / 500L) % 2L == 0L) RD_MOOD_NEUTRAL else 1
            spr(RallySprites.bossPortrait(o.rank, mood), 6f, 17f, 1f, INK, PAPER, MID)
        }
        text(o.name, 46f, 17f, px2, INK, rev(t, 100L, 300L))
        text(o.title, 46f, 34f, px1, MID, rev(t, 250L, 300L))
        // ADVANTAGES (up arrows) and WEAKNESSES (down arrows).
        val advR = rev(t, 400L, 300L)
        r(INK, 4f, 54f, 152f, 9f)
        text("ADVANTAGES", 18f, 55f, px1, PAPER, advR)
        arrow(true, 7f, 56f, PAPER)
        for (i in o.strong.indices) {
            arrow(true, 7f, 66f + i * 9f, INK)
            text(o.strong[i], 16f, 65f + i * 9f, px1, INK, advR)
        }
        val weakR = rev(t, 700L, 300L)
        r(INK, 4f, 86f, 152f, 9f)
        text("WEAKNESSES", 18f, 87f, px1, PAPER, weakR)
        arrow(false, 7f, 88f, PAPER)
        for (i in o.weak.indices) {
            arrow(false, 7f, 98f + i * 9f, INK)
            text(o.weak[i], 16f, 97f + i * 9f, px1, INK, weakR)
        }
        textC(o.tip, 119f, px1, INK, rev(t, 1000L, 300L))
        // A: FIGHT is dimmed until the read-time lock ends.
        val unlocked = t >= RD_FIGHT_LOCK_MS
        val blink = (anim / 350L) % 2L == 0L
        if (unlocked) {
            if (blink) r(INK, 44f, 130f, 72f, 12f) else r(MID, 44f, 130f, 72f, 12f)
            textC("A: FIGHT", 133f, px1, PAPER)
        } else {
            r(FAINT, 44f, 130f, 72f, 12f)
            textC("A: FIGHT", 133f, px1, MID)
        }
    }

    // ---- Ladder strip ----

    private fun DrawScope.drawStrip(s: RallyDuelState) {
        r(INK, 0f, 0f, RD_FIELD_W, 14f)
        textC("LADDER", 4f, px1, PAPER)
        val reached = minOf(s.matchNo, RD_LADDER_RANKS)
        for (i in 0 until RD_LADDER_RANKS) {
            val rank = i + 1
            val x = 5f + 19f * i
            val boss = rank == 4 || rank == 8
            val done = rank <= reached && s.matchNo >= rank
            val current = rank == s.matchNo
            r(INK, x - 1f, 39f, 18f, 18f)
            r(COURT, x, 40f, 16f, 16f)
            if (done) {
                val flash = current && (anim / 140L) % 2L == 0L
                spr(RallySprites.portrait(rank, RD_MOOD_NEUTRAL), x, 40f, 1f, if (flash) MID else INK, PAPER, MID)
            } else {
                spr(RallySprites.UNKNOWN, x, 40f, 1f, MID, MID, MID)
            }
            if (boss) {
                spr(if (rank == 8) RallySprites.CROWN else RallySprites.SHIELD, x + 4.5f, 31f, 1f, INK, INK, MID)
                text("BOSS", x - 3f, 60f, px1 * 0.6f, INK)
            }
            drawPixelInt(rank, 1, floor(baseOx + (x + 5.5f) * scale), floor(baseOy + 68f * scale), px1, if (done) INK else MID)
        }
        val next = opponentFor(s.matchNo + 1)
        if (s.matchNo > RD_LADDER_RANKS) {
            textC("ENDLESS CUP", 20f, px1, INK)
        }
        text("NEXT", 8f, 86f, px1, MID)
        text(next.name, 36f, 86f, px2, INK)
        text(next.title, 8f, 103f, px1, MID)
        if (next.isBoss) {
            val blink = (anim / 250L) % 2L == 0L
            textC(if (next.boss == BossKind.Final) "FINAL BOSS AHEAD" else "MID BOSS AHEAD", 118f, px1, if (blink) INK else MID)
        }
        if (s.windBanked > 0) {
            r(INK, 4f, 132f, 152f, 11f)
            textC("SECOND WIND READY", 134f, px1, PAPER)
        }
    }
}
