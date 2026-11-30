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
import com.jasmeet.pixeldrop.rallyduel.RD_FIELD_H
import com.jasmeet.pixeldrop.rallyduel.RD_FIELD_W
import com.jasmeet.pixeldrop.rallyduel.RD_LADDER_BOSSES
import com.jasmeet.pixeldrop.rallyduel.RD_VICTORY_LOCK_MS
import com.jasmeet.pixeldrop.rallyduel.RallyDuelState
import com.jasmeet.pixeldrop.ridgerunner.ParticlePool
import com.jasmeet.pixeldrop.ui.components.GLYPH_ADVANCE
import com.jasmeet.pixeldrop.ui.components.drawPixelGlyph
import com.jasmeet.pixeldrop.ui.components.drawPixelInt
import com.jasmeet.pixeldrop.ui.components.drawPixelText
import com.jasmeet.pixeldrop.ui.components.drawPixelTextCentered
import com.jasmeet.pixeldrop.ui.components.pixelIntDigits
import com.jasmeet.pixeldrop.ui.theme.PixelDropColors
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.roundToInt

/** Every string the LADDER CLEARED screen prints (glyph-checked by a unit test). */
internal object RallyVictoryCopy {
    const val HEADLINE = "LADDER CLEARED"
    const val SUB = "YOU ARE THE CHAMPION"
    const val SCORE = "SCORE"
    const val MATCHES = "MATCHES WON"
    const val BOSSES = "BOSSES DOWN"
    const val RALLY = "BEST RALLY"
    const val NEW_BEST = "NEW BEST"
    const val PROMPT_A = "A: ENDLESS CUP"
    const val PROMPT_B = "B: FINISH"
    const val THANKS = "THANKS FOR PLAYING CANVAS CLASSICS"
    const val BOSS_SLASH_TOTAL = "/2"

    val ALL = listOf(HEADLINE, SUB, SCORE, MATCHES, BOSSES, RALLY, NEW_BEST, PROMPT_A, PROMPT_B, THANKS, BOSS_SLASH_TOTAL)
}

/**
 * Entrance schedule of the LADDER CLEARED screen in simulated stage ms (so pause freezes
 * it): crown, headline, sub-headline, stat panel and rows with the score count-up,
 * NEW BEST, thank-you line, then the prompt row, which turns solid exactly when the
 * engine starts accepting A / B ([RD_VICTORY_LOCK_MS]).
 */
internal object RallyVictoryTimeline {
    /** Everything but the prompts has settled by here. */
    const val SETTLED_MS = 1_600L

    fun crown(ms: Long) = stepped(goProgress(ms.toFloat(), 0f, 400f), 5)
    fun headline(ms: Long) = stepped(goProgress(ms.toFloat(), 200f, 700f), 5)
    fun sub(ms: Long) = stepped(goProgress(ms.toFloat(), 500f, 900f), 5)
    fun panel(ms: Long) = stepped(goProgress(ms.toFloat(), 650f, 850f), 4)
    fun row(ms: Long, index: Int) = stepped(goProgress(ms.toFloat(), 800f + 130f * index, 1000f + 130f * index), 4)
    fun scoreCount(ms: Long) = goProgress(ms.toFloat(), 800f, 1_500f)
    fun newBest(ms: Long) = goProgress(ms.toFloat(), 1_100f, 1_500f)
    fun thanks(ms: Long) = stepped(goProgress(ms.toFloat(), 1_000f, 1_400f), 5)

    /** 0 hidden, 0.5 locked outlines, 1 solid and live. */
    fun prompts(ms: Long): Float = if (ms >= RD_VICTORY_LOCK_MS) 1f else if (ms >= 900L) 0.5f else 0f
}

/** True when the run's score beats the stored best (the NEW BEST banner of the victory screen). */
internal fun rallyVictoryNewBest(score: Int, highScore: Int): Boolean = score > 0 && score > highScore

/**
 * LADDER CLEARED: the screen shown after the first ZENITH defeat of a run. Confetti falls from the
 * engine's particle pool (ticked by the engine, so pause freezes it); with reduced motion the
 * entrance, count-up, sparkles and confetti are skipped and the settled screen shows at once.
 */
@Composable
fun RallyDuelVictoryScreen(
    state: RallyDuelState,
    particles: ParticlePool,
    highScore: Int,
    reducedMotion: Boolean,
    modifier: Modifier = Modifier,
) {
    val painter = remember { VictoryPainter() }
    Canvas(modifier.fillMaxSize()) {
        with(painter) { render(state, particles, highScore, reducedMotion) }
    }
}

private val INK = PixelDropColors.LcdDark
private val PAPER = PixelDropColors.LcdGreenBright
private val COURT = PixelDropColors.LcdGreen
private val MID = lerp(PAPER, INK, 0.55f)
private val LOW = lerp(PAPER, INK, 0.32f)
private val FAINT = lerp(PAPER, INK, 0.14f)

private class VictoryPainter {
    private var scale = 1f
    private var ox = 0f
    private var oy = 0f
    private var px1 = 1f

    /** Snapped virtual-pixel rect (floored on the device grid so neighbours never leave seams). */
    private fun DrawScope.r(c: Color, x: Float, y: Float, w: Float, h: Float) {
        val l = floor(ox + x * scale)
        val tp = floor(oy + y * scale)
        val rt = floor(ox + (x + w) * scale)
        val bt = floor(oy + (y + h) * scale)
        drawRect(c, Offset(l, tp), Size(maxOf(rt - l, 1f), maxOf(bt - tp, 1f)))
    }

    private fun DrawScope.textC(str: String, y: Float, px: Float, c: Color, reveal: Float = 1f) =
        drawPixelTextCentered(str, floor(ox + RD_FIELD_W / 2f * scale), floor(oy + y * scale), px, c, reveal)

    private fun DrawScope.text(str: String, x: Float, y: Float, px: Float, c: Color, reveal: Float = 1f) =
        drawPixelText(str, Offset(floor(ox + x * scale), floor(oy + y * scale)), px, c, reveal)

    fun DrawScope.render(s: RallyDuelState, p: ParticlePool, highScore: Int, reduced: Boolean) {
        scale = min(size.width / RD_FIELD_W, size.height / RD_FIELD_H)
        ox = floor((size.width - RD_FIELD_W * scale) / 2f)
        oy = floor((size.height - RD_FIELD_H * scale) / 2f)
        px1 = maxOf(1f, scale.roundToInt().toFloat())
        val pxHead = maxOf(2f, floor(scale * 1.5f))
        // Reduced motion: the entrance and count-up are skipped, but the prompts still follow the real input lock.
        val ms = if (reduced) maxOf(s.stageMs, RallyVictoryTimeline.SETTLED_MS) else s.stageMs
        val anim = s.animMs

        drawRect(COURT, Offset.Zero, size)
        // Frame.
        r(INK, 2f, 2f, RD_FIELD_W - 4f, 1f)
        r(INK, 2f, RD_FIELD_H - 3f, RD_FIELD_W - 4f, 1f)
        r(INK, 2f, 2f, 1f, RD_FIELD_H - 4f)
        r(INK, RD_FIELD_W - 3f, 2f, 1f, RD_FIELD_H - 4f)

        if (!reduced) drawConfetti(p)
        drawCrown(ms, anim, reduced)

        val head = RallyVictoryTimeline.headline(ms)
        textC(RallyVictoryCopy.HEADLINE, 23f, pxHead, INK, head)
        textC(RallyVictoryCopy.SUB, 37f, px1, INK, RallyVictoryTimeline.sub(ms))

        drawStats(s, ms)

        if (rallyVictoryNewBest(s.score, highScore)) drawNewBest(RallyVictoryTimeline.newBest(ms), anim, reduced)

        val thanksPx = maxOf(1f, floor(scale * 0.7f))
        textC(RallyVictoryCopy.THANKS, 106f, thanksPx, INK, RallyVictoryTimeline.thanks(ms))

        drawPrompts(s.stageMs, anim, reduced)
    }

    private fun DrawScope.drawConfetti(p: ParticlePool) {
        for (i in 0 until p.capacity) {
            val life = p.lifeMs[i]
            if (life <= 0f) continue
            val y = p.y[i]
            if (y < 0f || y > RD_FIELD_H) continue
            val a = (life / p.maxLifeMs[i]).coerceIn(0f, 1f)
            val base = if (p.tone[i] == ParticlePool.PARTICLE_INK) INK else PAPER
            val c = if (a > 0.3f) base else base.copy(alpha = 0.35f + a)
            val sz = p.size[i].toFloat()
            r(c, p.x[i] - sz / 2f, y - sz / 2f, sz, sz)
        }
    }

    /** CROWN sprite at 3x, bobbing one whole unit, with four blinking sparkles. */
    private fun DrawScope.drawCrown(ms: Long, anim: Long, reduced: Boolean) {
        val rows = (RallyVictoryTimeline.crown(ms) * RallySprites.CROWN.height).toInt()
        if (rows <= 0) return
        val u = 3f
        val sp = RallySprites.CROWN
        val bob = if (!reduced && (anim / 320L) % 2L == 1L) 1f else 0f
        val x0 = (RD_FIELD_W - sp.width * u) / 2f
        val y0 = 6f + bob
        for (row in 0 until minOf(rows, sp.height)) {
            val cs = sp.cells[row]
            var c = 0
            while (c < sp.width) {
                if (cs[c] == '.') { c++; continue }
                var e = c + 1
                while (e < sp.width && cs[e] != '.') e++
                // Jewels: the crown points carry the lighter tone.
                r(if (row == 0) MID else INK, x0 + c * u, y0 + row * u, (e - c) * u, u)
                c = e
            }
        }
        // Gem pip in the band.
        r(PAPER, x0 + 3f * u + 1f, y0 + 1f * u + 1f, 1f, 1f)
        if (rows >= sp.height) {
            for (i in 0 until 4) {
                val on = reduced || ((anim / 180L + i * 2) % 4L) < 2L
                if (!on) continue
                val sx = if (i % 2 == 0) x0 - 9f - i * 2f else x0 + sp.width * u + 6f + (i - 1) * 2f
                val sy = 8f + (i / 2) * 9f
                r(INK, sx, sy + 1f, 3f, 1f)
                r(INK, sx + 1f, sy, 1f, 3f)
            }
        }
    }

    private fun DrawScope.drawStats(s: RallyDuelState, ms: Long) {
        val panel = RallyVictoryTimeline.panel(ms)
        if (panel <= 0f) return
        val top = 48f
        val h = 44f
        r(INK, 12f, top, 136f, h * panel)
        if (panel < 1f) return
        r(PAPER, 14f, top + 2f, 132f, 1f)
        r(PAPER, 14f, top + h - 3f, 132f, 1f)
        val right = 142f
        for (i in 0 until 4) {
            val reveal = RallyVictoryTimeline.row(ms, i)
            if (reveal <= 0f) continue
            val y = top + 5f + i * 9.5f
            val label = when (i) {
                0 -> RallyVictoryCopy.SCORE
                1 -> RallyVictoryCopy.MATCHES
                2 -> RallyVictoryCopy.BOSSES
                else -> RallyVictoryCopy.RALLY
            }
            text(label, 17f, y, px1, PAPER, reveal)
            if (reveal < 1f) continue
            val bx = floor(ox + right * scale)
            val by = floor(oy + y * scale)
            when (i) {
                0 -> valueInt(countUp(minOf(s.score, 999_999), RallyVictoryTimeline.scoreCount(ms)), 6, bx, by)
                1 -> valueInt(s.matchWins, 1, bx, by)
                2 -> {
                    // "n/2": the total is a fixed two-glyph string, the count is drawn digit by digit.
                    val tw = (RallyVictoryCopy.BOSS_SLASH_TOTAL.length * GLYPH_ADVANCE - 1) * px1
                    drawPixelText(RallyVictoryCopy.BOSS_SLASH_TOTAL, Offset(bx - tw, by), px1, PAPER)
                    valueInt(minOf(s.bossDefeats, RD_LADDER_BOSSES), 1, bx - tw - GLYPH_ADVANCE * px1, by)
                }
                else -> valueInt(s.bestRally, 1, bx, by)
            }
        }
    }

    /** Right-aligned integer ending at device x [right]; no string is built. */
    private fun DrawScope.valueInt(value: Int, minDigits: Int, right: Float, top: Float) {
        val width = (pixelIntDigits(value, minDigits) * GLYPH_ADVANCE - 1) * px1
        drawPixelInt(value, minDigits, right - width, top, px1, PAPER)
    }

    private fun DrawScope.drawNewBest(p: Float, anim: Long, reduced: Boolean) {
        if (p <= 0f) return
        val wipe = (p / 0.35f).coerceIn(0f, 1f)
        val textReveal = ((p - 0.3f) / 0.5f).coerceIn(0f, 1f)
        val lit = reduced || (anim / 300L) % 2L == 0L
        val x = 44f
        val w = 72f
        r(INK, x, 94f, w * wipe, 10f)
        if (textReveal > 0f) {
            textC(RallyVictoryCopy.NEW_BEST, 97f, px1, if (lit) PAPER else MID, textReveal)
        }
    }

    private fun DrawScope.drawPrompts(stageMs: Long, anim: Long, reduced: Boolean) {
        val k = RallyVictoryTimeline.prompts(stageMs)
        if (k <= 0f) return
        val ay = 114f
        val by = 127f
        if (k < 1f) {
            // Locked: dim outlines only, so a mash during the explosion visibly does nothing.
            outline(ay)
            outline(by)
            return
        }
        r(INK, 20f, ay, 120f, 11f)
        r(INK, 20f, by, 120f, 11f)
        textC(RallyVictoryCopy.PROMPT_A, ay + 2f, px1, PAPER)
        textC(RallyVictoryCopy.PROMPT_B, by + 2f, px1, PAPER)
        // A blinking pointer marks the main choice.
        if (reduced || (anim / 400L) % 2L == 0L) {
            drawPixelGlyph('>', floor(ox + 11f * scale), floor(oy + (ay + 2f) * scale), px1, INK)
        }
    }

    private fun DrawScope.outline(y: Float) {
        r(LOW, 20f, y, 120f, 1f)
        r(LOW, 20f, y + 10f, 120f, 1f)
        r(LOW, 20f, y, 1f, 11f)
        r(LOW, 139f, y, 1f, 11f)
        r(FAINT, 22f, y + 3f, 116f, 5f)
    }
}
