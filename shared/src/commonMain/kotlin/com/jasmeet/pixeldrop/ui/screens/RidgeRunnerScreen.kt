package com.jasmeet.pixeldrop.ui.screens

import com.jasmeet.pixeldrop.ui.components.retroPad
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.lerp
import com.jasmeet.pixeldrop.ridgerunner.ObstacleKind
import com.jasmeet.pixeldrop.ridgerunner.ParticlePool
import com.jasmeet.pixeldrop.ridgerunner.RIDGE_BAT_H
import com.jasmeet.pixeldrop.ridgerunner.RIDGE_BRANCH_BOTTOM
import com.jasmeet.pixeldrop.ridgerunner.RIDGE_COMBO_STEP_MS
import com.jasmeet.pixeldrop.ridgerunner.RIDGE_GLIDE_METER_MAX
import com.jasmeet.pixeldrop.ridgerunner.RIDGE_GROUND_Y
import com.jasmeet.pixeldrop.ridgerunner.RIDGE_LEVEL_BANNER_MS
import com.jasmeet.pixeldrop.ridgerunner.RIDGE_MAX_LEVEL
import com.jasmeet.pixeldrop.ridgerunner.RIDGE_RUNNER_X
import com.jasmeet.pixeldrop.ridgerunner.RIDGE_SHAKE_MS
import com.jasmeet.pixeldrop.ridgerunner.RIDGE_START_LIVES
import com.jasmeet.pixeldrop.ridgerunner.RIDGE_STORM_EVERY
import com.jasmeet.pixeldrop.ridgerunner.RIDGE_WORLD_H
import com.jasmeet.pixeldrop.ridgerunner.RIDGE_WORLD_W
import com.jasmeet.pixeldrop.ridgerunner.RidgePickupKind
import com.jasmeet.pixeldrop.ridgerunner.RidgeRunnerState
import com.jasmeet.pixeldrop.ridgerunner.RunnerPose
import com.jasmeet.pixeldrop.ridgerunner.pose
import com.jasmeet.pixeldrop.ridgerunner.ridgeBatBottom
import com.jasmeet.pixeldrop.ridgerunner.runFrame
import com.jasmeet.pixeldrop.ui.components.drawPixelGlyph
import com.jasmeet.pixeldrop.ui.components.drawPixelInt
import com.jasmeet.pixeldrop.ui.components.drawPixelText
import com.jasmeet.pixeldrop.ui.theme.PixelDropColors
import kotlin.math.PI
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/** Tone set for one look of the LCD; every colour derives from the theme tokens. */
private class Tones(
    val sky: Color,
    val far: Color,
    val mid: Color,
    val ground: Color,
    val ink: Color,
    /** Detail colour used for eyes / highlights inside ink shapes. */
    val paper: Color,
    val hole: Color,
    val speck: Color,
)

private fun flipped(t: Tones) = Tones(
    sky = t.ink,
    far = lerp(t.ink, t.sky, 0.15f),
    mid = lerp(t.ink, t.sky, 0.32f),
    ground = lerp(t.ink, t.sky, 0.5f),
    ink = t.sky,
    paper = t.ink,
    hole = t.ink,
    speck = t.sky,
)

private val DAY = PixelDropColors.LcdGreenBright.let { sky ->
    Tones(
        sky = sky,
        far = lerp(sky, PixelDropColors.LcdDark, 0.16f),
        mid = lerp(sky, PixelDropColors.LcdDark, 0.36f),
        ground = lerp(sky, PixelDropColors.LcdDark, 0.55f),
        ink = PixelDropColors.LcdDark,
        paper = sky,
        hole = PixelDropColors.LcdDark,
        speck = sky,
    )
}
private val DUSK = PixelDropColors.LcdGreen.let { sky ->
    Tones(
        sky = sky,
        far = lerp(sky, PixelDropColors.LcdDark, 0.20f),
        mid = lerp(sky, PixelDropColors.LcdDark, 0.42f),
        ground = lerp(sky, PixelDropColors.LcdDark, 0.62f),
        ink = PixelDropColors.LcdDark,
        paper = PixelDropColors.LcdGreenBright,
        hole = PixelDropColors.LcdDark,
        speck = PixelDropColors.LcdGreenBright,
    )
}
private val NIGHT = lerp(PixelDropColors.LcdOff, PixelDropColors.LcdDark, 0.15f).let { sky ->
    val ground = lerp(PixelDropColors.LcdOff, PixelDropColors.LcdDark, 0.45f)
    Tones(
        sky = sky,
        far = lerp(sky, PixelDropColors.LcdDark, 0.30f),
        mid = lerp(sky, PixelDropColors.LcdDark, 0.60f),
        ground = ground,
        ink = PixelDropColors.LcdGreenBright,
        paper = PixelDropColors.LcdDark,
        hole = PixelDropColors.LcdDark,
        speck = lerp(ground, PixelDropColors.LcdGreenBright, 0.35f),
    )
}

/** Day, dusk, night, then the same three palette-flipped (hit / level-up flashes). */
private val TONE_SETS = arrayOf(DAY, DUSK, NIGHT, flipped(DAY), flipped(DUSK), flipped(NIGHT))

/** Sky stage 0..2: days for levels 1-4, dusk 5-8, night 9+. A storm shows the
 *  next stage early, so the darker sky foreshadows the coming level. */
private fun skyStage(level: Int, storm: Boolean): Int {
    val base = when {
        level < 5 -> 0
        level < 9 -> 1
        else -> 2
    }
    return if (storm) min(2, base + 1) else base
}

/** Precomputed silhouettes: periodic in their table length, so scrolling never shows a seam. */
private object RidgeTables {
    const val FAR_COLS = 48
    const val MID_COLS = 40
    const val COL_W = 4
    val far = IntArray(FAR_COLS) { i ->
        val a = 2.0 * PI * i / FAR_COLS
        (10 + 6 * sin(2 * a) + 4 * sin(5 * a + 1.0) + 3 * sin(11 * a + 2.0)).roundToInt().coerceAtLeast(2)
    }
    val mid = IntArray(MID_COLS) { i ->
        val a = 2.0 * PI * i / MID_COLS
        (7 + 5 * sin(3 * a) + 3 * sin(7 * a + 0.5)).roundToInt().coerceAtLeast(2)
    }
    /** Pine x positions over one 160 px mid-layer period, and their tier count. */
    val pineX = intArrayOf(6, 27, 41, 63, 88, 104, 129, 147)
    val pineTiers = intArrayOf(3, 2, 4, 3, 2, 4, 3, 2)
    val tuftX = intArrayOf(5, 22, 40, 51, 74, 90, 101, 119)
    val streakX = intArrayOf(4, 31, 57, 82, 108)
    val cloudX = intArrayOf(20, 78, 130)
    val cloudY = intArrayOf(38, 46, 36)
    val sunRows = intArrayOf(4, 6, 8, 10, 10, 10, 10, 8, 6, 4)
    val starX = intArrayOf(14, 40, 66, 93, 121, 148, 27, 105)
    val starY = intArrayOf(36, 44, 34, 50, 40, 46, 56, 60)
}

private const val HUD_BOTTOM = 34f
private const val GLIDE_BAR_X = 15f
private const val GLIDE_BAR_W = 44f

/**
 * RIDGE RUNNER LCD. Layers, back to front: sky / sun-moon / clouds, far ridge,
 * mid hills + pines, ground (tufts, streaks, pits), hazards, pickups, runner,
 * particles, storm rain, then screen-space HUD, edge warnings and level banner
 * (which never shake). The painter is remembered once; everything in the draw
 * pass reuses its fields and static tables, so nothing allocates per frame.
 */
@Composable
fun RidgeRunnerScreen(state: RidgeRunnerState, particles: ParticlePool, modifier: Modifier = Modifier) {
    val painter = remember { RidgePainter() }
    Canvas(modifier.fillMaxSize()) {
        with(painter) { render(state, particles) }
    }
}

private class RidgePainter {
    private var scale = 1f
    private var baseOx = 0f
    private var baseOy = 0f
    private var ox = 0f
    private var oy = 0f
    private lateinit var t: Tones

    /** Snapped virtual-pixel rect: edges are floored on the device grid, so
     *  neighbouring rects never leave seams and pixels stay crisp. */
    private fun DrawScope.r(c: Color, x: Float, y: Float, w: Float, h: Float) {
        val l = floor(ox + x * scale)
        val tp = floor(oy + y * scale)
        val rt = floor(ox + (x + w) * scale)
        val bt = floor(oy + (y + h) * scale)
        drawRect(c, Offset(l, tp), Size(maxOf(rt - l, 1f), maxOf(bt - tp, 1f)))
    }

    private fun DrawScope.spr(sp: Sprite, x: Float, y: Float) {
        for (row in 0 until sp.height) {
            val cs = sp.cells[row]
            var c = 0
            while (c < sp.width) {
                val ch = cs[c]
                if (ch == '.') { c++; continue }
                var e = c + 1
                while (e < sp.width && cs[e] == ch) e++
                val color = when (ch) {
                    '#' -> t.ink
                    'o' -> t.paper
                    else -> t.mid
                }
                r(color, x + c, y + row, (e - c).toFloat(), 1f)
                c = e
            }
        }
    }

    fun DrawScope.render(s: RidgeRunnerState, p: ParticlePool) {
        scale = min(size.width / RIDGE_WORLD_W, size.height / RIDGE_WORLD_H)
        baseOx = floor((size.width - RIDGE_WORLD_W * scale) / 2f)
        baseOy = floor((size.height - RIDGE_WORLD_H * scale) / 2f)

        // A palette flip (not an alpha fade) marks hits and level-ups.
        val flip = s.flashMs > 0L && (s.flashMs / FLASH_STEP_MS) % 2L == 0L
        t = TONE_SETS[skyStage(s.level, s.stormActive) + if (flip) 3 else 0]

        drawRect(t.sky, Offset.Zero, size)
        // Camera shake: a decaying integer offset applied to the world only.
        val amp = (s.shakeMs * 3L / RIDGE_SHAKE_MS).toInt()
        ox = baseOx + if ((s.shakeMs / 35L) % 2L == 0L) amp * scale else -amp * scale
        oy = baseOy + if ((s.shakeMs / 50L) % 2L == 0L) (amp / 2) * scale else 0f

        drawSky(s)
        drawFarRidge(s)
        drawMidHills(s)
        drawGround(s)
        drawHazards(s)
        drawPickups(s)
        drawRunner(s)
        drawParticles(p)
        if (s.stormActive) drawRain(s)

        // Screen space: HUD, edge warnings and banner do not shake.
        ox = baseOx
        oy = baseOy
        drawEdgeWarnings(s)
        drawHud(s)
        drawBanner(s)
    }

    // ---- Background layers ----

    private fun DrawScope.drawSky(s: RidgeRunnerState) {
        val stage = skyStage(s.level, s.stormActive)
        val bodyY = 36f + min(s.level, RIDGE_MAX_LEVEL) * 3.5f
        val cx = 118f
        if (stage == 2) {
            // Moon: light disc with a sky-coloured bite, plus twinkling stars.
            discRows(cx, bodyY - 12f, t.ink)
            discRows(cx + 3f, bodyY - 14f, t.sky)
            for (i in RidgeTables.starX.indices) {
                if (((s.animMs / 420L) + i) % 4L != 0L) r(t.ink, RidgeTables.starX[i].toFloat(), RidgeTables.starY[i].toFloat(), 1f, 1f)
            }
        } else {
            discRows(cx, bodyY, t.far)
        }
        val shift = floor(s.distancePx * 0.05f).toInt()
        for (i in RidgeTables.cloudX.indices) {
            val x = (((RidgeTables.cloudX[i] - shift) % 200 + 200) % 200 - 30).toFloat()
            val y = RidgeTables.cloudY[i].toFloat()
            r(t.far, x + 3f, y, 12f, 2f)
            r(t.far, x, y + 2f, 18f, 2f)
            r(t.far, x + 6f, y - 2f, 7f, 2f)
        }
    }

    private fun DrawScope.discRows(cx: Float, top: Float, color: Color) {
        for (i in RidgeTables.sunRows.indices) {
            val w = RidgeTables.sunRows[i]
            r(color, cx - w / 2f, top + i, w.toFloat(), 1f)
        }
    }

    private fun DrawScope.drawFarRidge(s: RidgeRunnerState) {
        val shift = floor(s.distancePx * 0.12f).toInt()
        val startCol = shift / RidgeTables.COL_W
        val rem = shift % RidgeTables.COL_W
        val base = RIDGE_GROUND_Y - 30f
        for (k in -1 until 42) {
            val h = RidgeTables.far[((startCol + k) % RidgeTables.FAR_COLS + RidgeTables.FAR_COLS) % RidgeTables.FAR_COLS]
            val x = (k * RidgeTables.COL_W - rem).toFloat()
            r(t.far, x, base - h, RidgeTables.COL_W.toFloat(), RIDGE_GROUND_Y - (base - h))
        }
    }

    private fun DrawScope.drawMidHills(s: RidgeRunnerState) {
        val shift = floor(s.distancePx * 0.35f).toInt()
        val period = RidgeTables.MID_COLS * RidgeTables.COL_W
        val startCol = (shift / RidgeTables.COL_W) % RidgeTables.MID_COLS
        val rem = shift % RidgeTables.COL_W
        val base = RIDGE_GROUND_Y - 12f
        for (k in -1 until 42) {
            val h = RidgeTables.mid[(startCol + k + RidgeTables.MID_COLS) % RidgeTables.MID_COLS]
            val x = (k * RidgeTables.COL_W - rem).toFloat()
            r(t.mid, x, base - h, RidgeTables.COL_W.toFloat(), RIDGE_GROUND_Y - (base - h))
        }
        // Pines ride the same layer; two copies cover the seam.
        val pineShift = shift % period
        for (copy in 0..1) {
            for (i in RidgeTables.pineX.indices) {
                val px = (RidgeTables.pineX[i] - pineShift + copy * period).toFloat()
                if (px < -10f || px > RIDGE_WORLD_W + 4f) continue
                drawPine(px, base - 2f, RidgeTables.pineTiers[i])
            }
        }
    }

    private fun DrawScope.drawPine(cx: Float, baseY: Float, tiers: Int) {
        r(t.mid, cx - 1f, baseY - 2f, 2f, 3f)
        for (i in 0 until tiers) {
            val w = 3 + 2 * (tiers - 1 - i)
            val y = baseY - 2f - (i + 1) * 3f
            r(t.mid, cx - w / 2f, y, w.toFloat(), 3f)
        }
        // A darker crown line keeps the silhouette readable against the hill.
        r(t.far, cx, baseY - 2f - tiers * 3f - 1f, 1f, 1f)
    }

    private fun DrawScope.drawGround(s: RidgeRunnerState) {
        val shift = floor(s.distancePx).toInt()
        val top = RIDGE_GROUND_Y
        r(t.ground, -8f, top, RIDGE_WORLD_W + 16f, RIDGE_WORLD_H - top + 8f)
        // Below the world (letterbox) the ground colour continues unshaken.
        val belowY = floor(baseOy + RIDGE_WORLD_H * scale)
        if (belowY < size.height) drawRect(t.ground, Offset(0f, belowY), Size(size.width, size.height - belowY))
        r(t.ink, -8f, top, RIDGE_WORLD_W + 16f, 2f)

        // Grass tufts on the line: period 128 so the loop is seamless.
        for (copy in 0..2) {
            for (i in RidgeTables.tuftX.indices) {
                val x = (((RidgeTables.tuftX[i] - shift) % 128) + 128) % 128 + copy * 128 - 128
                val fx = x.toFloat()
                if (fx < -4f || fx > RIDGE_WORLD_W + 4f) continue
                r(t.ink, fx, top - 2f, 1f, 2f)
                r(t.ink, fx - 1f, top - 1f, 1f, 1f)
                r(t.ink, fx + 1f, top - 1f, 1f, 1f)
            }
        }
        // Streaks and pebbles in the soil scroll at ground speed.
        for (row in 0 until 3) {
            val y = top + 7f + row * 8f
            for (copy in 0..2) {
                for (i in RidgeTables.streakX.indices) {
                    val x = (((RidgeTables.streakX[i] + row * 13 - shift) % 80) + 80) % 80 + copy * 80 - 80
                    r(t.speck, x.toFloat(), y, 5f - row, 1f)
                }
            }
        }
    }

    // ---- Entities ----

    private fun DrawScope.drawHazards(s: RidgeRunnerState) {
        val list = s.obstacles
        for (i in list.indices) {
            val o = list[i]
            if (o.x > RIDGE_WORLD_W + 4f) continue
            when (o.kind) {
                ObstacleKind.Rock -> spr(RidgeSprites.ROCK, floor(o.x), RIDGE_GROUND_Y - 8f)
                ObstacleKind.Branch -> {
                    val x = floor(o.x)
                    val spriteTop = RIDGE_GROUND_Y - RIDGE_BRANCH_BOTTOM - RidgeSprites.BRANCH.height
                    // Vine down from a limb overhead so the hazard reads as hanging.
                    r(t.ink, x - 6f, HUD_BOTTOM, 26f, 2f)
                    r(t.ink, x + 6f, HUD_BOTTOM + 2f, 2f, spriteTop - HUD_BOTTOM - 2f)
                    spr(RidgeSprites.BRANCH, x, spriteTop)
                }
                ObstacleKind.Bat -> {
                    val bottom = ridgeBatBottom(o.phaseMs)
                    val sp = if ((o.phaseMs / 110L) % 2L == 0L) RidgeSprites.BAT_UP else RidgeSprites.BAT_DOWN
                    spr(sp, floor(o.x), floor(RIDGE_GROUND_Y - bottom - RIDGE_BAT_H))
                }
                ObstacleKind.Pit -> drawPit(floor(o.x), floor(o.width))
            }
        }
    }

    private fun DrawScope.drawPit(x: Float, w: Float) {
        r(t.hole, x, RIDGE_GROUND_Y, w, RIDGE_WORLD_H - RIDGE_GROUND_Y + 8f)
        r(t.ink, x - 1f, RIDGE_GROUND_Y, 2f, 5f)
        r(t.ink, x + w - 1f, RIDGE_GROUND_Y, 2f, 5f)
        // Teeth along the bottom of the gap.
        var tx = x + 3f
        while (tx < x + w - 4f) {
            r(t.mid, tx, RIDGE_GROUND_Y + 22f, 2f, 1f)
            r(t.mid, tx - 1f, RIDGE_GROUND_Y + 23f, 4f, 1f)
            tx += 7f
        }
    }

    private fun DrawScope.drawPickups(s: RidgeRunnerState) {
        val list = s.pickups
        val bob = if ((s.animMs / 220L) % 2L == 0L) 0f else 1f
        for (i in list.indices) {
            val pk = list[i]
            if (pk.x > RIDGE_WORLD_W + 4f) continue
            val sp = if (pk.kind == RidgePickupKind.Shard) RidgeSprites.SHARD else RidgeSprites.SHIELD
            spr(sp, floor(pk.x), floor(RIDGE_GROUND_Y - pk.heightPx - 6f - bob))
        }
    }

    private fun DrawScope.drawRunner(s: RidgeRunnerState) {
        val cx = RIDGE_RUNNER_X
        val feetY = floor(RIDGE_GROUND_Y - s.heightPx)
        val pose = s.pose()
        // Contact shadow shrinks with height: the read on how high you are.
        val shadowW = maxOf(3f, 10f - s.heightPx / 4f)
        r(t.hole, floor(cx - shadowW / 2f), RIDGE_GROUND_Y + 2f, floor(shadowW), 1f)

        val blinkOff = s.hitFreezeMs == 0L && s.invulMs > 0L && (s.invulMs / 100L) % 2L == 0L
        if (!blinkOff) {
            if (s.nudgeDir > 0) {
                // Speed streaks while pushing forward.
                val len = 6f + (s.animMs / 60L) % 3L * 3f
                r(t.mid, cx - 8f - len, feetY - 10f, len, 1f)
                r(t.mid, cx - 8f - len + 3f, feetY - 6f, len - 3f, 1f)
                r(t.mid, cx - 8f - len + 1f, feetY - 3f, len - 1f, 1f)
            }
            when (pose) {
                RunnerPose.Run -> {
                    val frame = s.runFrame()
                    spr(if (frame % 2 == 0) RidgeSprites.RUN_TOP_A else RidgeSprites.RUN_TOP_B, cx - 5f, feetY - 14f)
                    spr(RidgeSprites.RUN_LEGS[frame], cx - 5f, feetY - 4f)
                }
                RunnerPose.Rise -> spr(RidgeSprites.RISE, cx - 5f, feetY - 14f)
                RunnerPose.Fall -> spr(RidgeSprites.FALL, cx - 5f, feetY - 14f)
                RunnerPose.Glide -> spr(RidgeSprites.GLIDE, cx - 8f, feetY - 11f)
                RunnerPose.Duck -> spr(RidgeSprites.DUCK, cx - 6f, feetY - 8f)
                RunnerPose.Hit -> spr(RidgeSprites.HIT, cx - 5f, feetY - 14f)
            }
        }
        if (s.shield && (s.animMs / 180L) % 4L != 3L) {
            val top = feetY - 17f
            r(t.ink, cx - 8f, top, 16f, 1f)
            r(t.ink, cx - 8f, feetY + 1f, 16f, 1f)
            r(t.ink, cx - 8f, top, 1f, 19f)
            r(t.ink, cx + 7f, top, 1f, 19f)
        }
    }

    private fun DrawScope.drawParticles(p: ParticlePool) {
        for (i in 0 until p.capacity) {
            val life = p.lifeMs[i]
            if (life <= 0f) continue
            val sz = p.size[i].toFloat()
            val color: Color
            if (p.tone[i] == ParticlePool.PARTICLE_INK) {
                color = if (life > p.maxLifeMs[i] * 0.5f) t.ink else t.mid
            } else {
                // Sparkles twinkle instead of fading.
                if ((life.toInt() / 50) % 2 != 0) continue
                color = t.ink
            }
            r(color, floor(p.x[i]), floor(p.y[i]), sz, sz)
        }
    }

    private fun DrawScope.drawRain(s: RidgeRunnerState) {
        for (i in 0 until 24) {
            val y = ((i * 29 + s.animMs / 4L) % 150L).toInt()
            val x = ((((i * 47 - y / 3) % 160) + 160) % 160)
            r(t.mid, x.toFloat(), y.toFloat(), 1f, 4f)
        }
    }

    // ---- Screen space ----

    /** Blinking edge tick for hazards that have not scrolled fully on-screen yet. */
    private fun DrawScope.drawEdgeWarnings(s: RidgeRunnerState) {
        if ((s.animMs / 90L) % 3L == 2L) return
        val list = s.obstacles
        for (i in list.indices) {
            val o = list[i]
            if (o.x <= RIDGE_WORLD_W - 12f) continue
            val x = RIDGE_WORLD_W - 10f
            when (o.kind) {
                ObstacleKind.Rock -> spr(RidgeSprites.WARN_JUMP, x, RIDGE_GROUND_Y - 22f)
                ObstacleKind.Branch -> spr(RidgeSprites.WARN_DUCK, x, RIDGE_GROUND_Y - 36f)
                ObstacleKind.Bat -> spr(RidgeSprites.WARN_DUCK, x, RIDGE_GROUND_Y - 30f)
                ObstacleKind.Pit -> spr(RidgeSprites.WARN_GAP, x, RIDGE_GROUND_Y + 6f)
            }
        }
    }

    private fun DrawScope.drawHud(s: RidgeRunnerState) {
        val px1 = maxOf(1f, scale.roundToInt().toFloat())
        val px2 = maxOf(2f, (scale * 2f).roundToInt().toFloat())
        val ink = t.ink

        // Score is the loudest element.
        drawPixelInt(minOf(s.score, 999_999), 6, floor(baseOx + 5f * scale), floor(baseOy + 5f * scale), px2, ink)

        // Lives: filled hearts, hollow for lost ones.
        for (i in 0 until RIDGE_START_LIVES) {
            val sp = if (i < s.lives) RidgeSprites.HEART else RidgeSprites.HEART_EMPTY
            spr(sp, RIDGE_WORLD_W - 5f - (RIDGE_START_LIVES - i) * 9f + 2f, 6f)
        }

        // Glide meter: wing icon + outlined bar; blinks when nearly dry.
        spr(RidgeSprites.WING, 5f, 22f)
        r(ink, GLIDE_BAR_X, 21f, GLIDE_BAR_W, 1f)
        r(ink, GLIDE_BAR_X, 27f, GLIDE_BAR_W, 1f)
        r(ink, GLIDE_BAR_X, 21f, 1f, 7f)
        r(ink, GLIDE_BAR_X + GLIDE_BAR_W - 1f, 21f, 1f, 7f)
        val frac = (s.glideMeter / RIDGE_GLIDE_METER_MAX).coerceIn(0f, 1f)
        val lowBlink = frac < 0.25f && (s.animMs / 150L) % 2L != 0L
        if (!lowBlink) r(ink, GLIDE_BAR_X + 2f, 23f, floor((GLIDE_BAR_W - 4f) * frac), 3f)

        // Combo chip with a decay underline; hidden at x1.
        if (s.combo > 0) {
            r(ink, 66f, 21f, 15f, 9f)
            val gx = floor(baseOx + 68f * scale)
            val gy = floor(baseOy + 22f * scale)
            drawPixelGlyph('X', gx, gy, px1, t.paper)
            drawPixelGlyph('0' + s.multiplier, gx + 6f * px1, gy, px1, t.paper)
            val decay = (s.comboMs.toFloat() / RIDGE_COMBO_STEP_MS).coerceIn(0f, 1f)
            r(ink, 66f, 31f, floor(15f * decay), 1f)
        }

        // Level, right aligned.
        val right = baseOx + (RIDGE_WORLD_W - 5f) * scale
        val ly = floor(baseOy + 22f * scale)
        val lx = floor(right - 29f * px1)
        drawPixelText("LV", Offset(lx, ly), px1, ink)
        drawPixelInt(s.level, 2, lx + 18f * px1, ly, px1, ink)
    }

    private fun DrawScope.drawBanner(s: RidgeRunnerState) {
        if (s.levelBannerMs <= 0L) return
        val elapsed = RIDGE_LEVEL_BANNER_MS - s.levelBannerMs
        // Ease-out drop in over 180 ms, a quicker 160 ms lift out.
        val enter = (elapsed / 180f).coerceIn(0f, 1f)
        val exit = (s.levelBannerMs / 160f).coerceIn(0f, 1f)
        val open = minOf(enter, exit)
        val slide = 1f - (1f - open) * (1f - open) * (1f - open)
        val pxB = maxOf(2f, (scale * 1.5f).roundToInt().toFloat())
        val storm = s.level % RIDGE_STORM_EVERY == 0
        val boxW = 59f * pxB
        val boxH = if (storm) 24f * pxB else 15f * pxB
        val boxX = floor(size.width / 2f - boxW / 2f)
        val restY = baseOy + 40f * scale
        val boxY = floor(restY - (1f - slide) * (boxH + 44f * scale))
        drawRect(t.ink, Offset(boxX, boxY), Size(boxW, boxH))
        // Inner rules give the banner a printed-label feel without any alpha.
        drawRect(t.paper, Offset(boxX + pxB, boxY + pxB), Size(boxW - 2f * pxB, 1f))
        drawRect(t.paper, Offset(boxX + pxB, boxY + boxH - pxB - 1f), Size(boxW - 2f * pxB, 1f))
        val tx = floor(size.width / 2f - 47f * pxB / 2f)
        drawPixelText("LEVEL", Offset(tx, boxY + 4f * pxB), pxB, t.paper)
        drawPixelInt(s.level, 2, tx + 36f * pxB, boxY + 4f * pxB, pxB, t.paper)
        if (storm) {
            val stormPx = maxOf(1f, scale.roundToInt().toFloat())
            drawPixelText("RIDGE STORM", Offset(floor(size.width / 2f - 65f * stormPx / 2f), boxY + 14.5f * pxB), stormPx, t.paper)
        }
    }

    private companion object {
        const val FLASH_STEP_MS = 40L
    }
}

/**
 * Game-over LCD: cause-specific headline, staggered pixel-step entrance with a
 * score count-up, and the runner-tumbles-short-of-the-hazard motif.
 */
@Composable
fun RidgeRunnerGameOverScreen(
    state: RidgeRunnerState,
    modifier: Modifier = Modifier,
    highScore: Int = 0,
    isNewHighScore: Boolean = false,
) {
    val highScoreReveal = rememberHighScoreReveal(isNewHighScore, GameOverTimeline.BEST_DELAY_MS)
    val clock = rememberGameOverClock()
    val headline = remember(state.lastHitKind) { ridgeRunnerHeadline(state.lastHitKind) }
    val bestText = remember(highScore) { "BEST " + retroPad(highScore, 6) }
    val distText = remember(state.distancePx) { retroPad(state.distanceMeters, 4) + "M" }
    val levelText = remember(state.level) { retroPad(state.level, 2) }
    val comboText = remember(state.bestCombo) { "X${state.bestCombo + 1}" }
    val transition = rememberInfiniteTransition(label = "ridge-gameover-blink")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1100, easing = LinearEasing)),
        label = "blink",
    )
    Canvas(modifier.fillMaxSize()) {
        val ms = clock.value
        drawGameOverHeader(
            "RIDGE RUNNER / FINAL RUN", headline.top, headline.bottom, headline.detail,
            reveal = GameOverTimeline.headline(ms), detailReveal = GameOverTimeline.detail(ms),
        )
        drawRidgeGameOverArt(state.lastHitKind, GameOverTimeline.art(ms), phase)
        drawHighScoreRecord(bestText, GameOverTimeline.record(ms))
        if (isNewHighScore && highScoreReveal > 0f) drawNewHighScoreCelebration(highScoreReveal)
        drawGameOverStatInt(0, 4, "SCORE", countUp(state.score, GameOverTimeline.scoreCount(ms)), 6, GameOverTimeline.stat(ms, 0))
        drawGameOverStat(1, 4, "DIST", distText, GameOverTimeline.stat(ms, 1))
        drawGameOverStat(2, 4, "LEVEL", levelText, GameOverTimeline.stat(ms, 2))
        drawGameOverStat(3, 4, "COMBO", comboText, GameOverTimeline.stat(ms, 3))
        drawGameOverActions("A RUN AGAIN", phase < 0.62f, GameOverTimeline.actions(ms))
    }
}
