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
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.lerp
import com.jasmeet.pixeldrop.ridgerunner.ParticlePool
import com.jasmeet.pixeldrop.towerstack.FallingPieces
import com.jasmeet.pixeldrop.towerstack.TS_BASE_X
import com.jasmeet.pixeldrop.towerstack.TS_BASE_W
import com.jasmeet.pixeldrop.towerstack.TS_BLOCK_H
import com.jasmeet.pixeldrop.towerstack.TS_FIELD_H
import com.jasmeet.pixeldrop.towerstack.TS_FIELD_W
import com.jasmeet.pixeldrop.towerstack.TS_GROUND_Y
import com.jasmeet.pixeldrop.towerstack.TS_HOVER
import com.jasmeet.pixeldrop.towerstack.TS_LAND_MS
import com.jasmeet.pixeldrop.towerstack.TS_LEVEL_BANNER_MS
import com.jasmeet.pixeldrop.towerstack.TS_POP_MS
import com.jasmeet.pixeldrop.towerstack.TS_RING_MS
import com.jasmeet.pixeldrop.towerstack.TS_SHAKE_MS
import com.jasmeet.pixeldrop.towerstack.TS_SLAB_H
import com.jasmeet.pixeldrop.towerstack.TowerPowerUp
import com.jasmeet.pixeldrop.towerstack.TowerSkin
import com.jasmeet.pixeldrop.towerstack.TowerStackState
import com.jasmeet.pixeldrop.towerstack.towerSkin
import com.jasmeet.pixeldrop.ui.components.drawPixelGlyph
import com.jasmeet.pixeldrop.ui.components.drawPixelInt
import com.jasmeet.pixeldrop.ui.components.drawPixelText
import com.jasmeet.pixeldrop.ui.theme.PixelDropColors
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** Tone set for one sky band; every colour derives from the LCD palette. */
private class TowerTones(
    val sky: Color,
    val skyLow: Color,
    val far: Color,
    val mid: Color,
    val ground: Color,
    val ink: Color,
    val paper: Color,
    /** Block tones: lit top edge, face, shaded side, joint line. */
    val hi: Color,
    val face: Color,
    val side: Color,
    val edge: Color,
    /** Window colour: dark glass by day, lit at night. */
    val win: Color,
    val star: Color,
    val glow: Color,
)

private val LCD_D = PixelDropColors.LcdDark
private val LCD_G = PixelDropColors.LcdGreen
private val LCD_B = PixelDropColors.LcdGreenBright
private val LCD_O = PixelDropColors.LcdOff

private val DAY = LCD_B.let { sky ->
    TowerTones(
        sky = sky, skyLow = lerp(sky, LCD_D, 0.08f), far = lerp(sky, LCD_D, 0.16f), mid = lerp(sky, LCD_D, 0.32f),
        ground = lerp(sky, LCD_D, 0.55f), ink = LCD_D, paper = sky,
        hi = lerp(sky, LCD_D, 0.28f), face = lerp(sky, LCD_D, 0.50f), side = lerp(sky, LCD_D, 0.72f), edge = LCD_D,
        win = lerp(sky, LCD_D, 0.82f), star = sky, glow = lerp(sky, LCD_D, 0.30f),
    )
}
private val DUSK = LCD_G.let { sky ->
    TowerTones(
        sky = sky, skyLow = lerp(sky, LCD_D, 0.10f), far = lerp(sky, LCD_D, 0.20f), mid = lerp(sky, LCD_D, 0.42f),
        ground = lerp(sky, LCD_D, 0.62f), ink = LCD_D, paper = LCD_B,
        hi = lerp(sky, LCD_D, 0.22f), face = lerp(sky, LCD_D, 0.52f), side = lerp(sky, LCD_D, 0.76f), edge = LCD_D,
        win = LCD_B, star = LCD_B, glow = lerp(sky, LCD_D, 0.35f),
    )
}
private val NIGHT = lerp(LCD_O, LCD_D, 0.15f).let { sky ->
    TowerTones(
        sky = sky, skyLow = lerp(sky, LCD_O, 0.30f), far = lerp(sky, LCD_D, 0.30f), mid = lerp(sky, LCD_D, 0.60f),
        ground = lerp(LCD_O, LCD_D, 0.45f), ink = LCD_B, paper = LCD_D,
        hi = lerp(sky, LCD_B, 0.88f), face = lerp(sky, LCD_B, 0.52f), side = lerp(sky, LCD_B, 0.28f), edge = LCD_D,
        win = LCD_B, star = LCD_B, glow = lerp(sky, LCD_B, 0.40f),
    )
}
private val SPACE = LCD_D.let { sky ->
    TowerTones(
        sky = sky, skyLow = lerp(sky, LCD_O, 0.28f), far = lerp(sky, LCD_O, 0.40f), mid = lerp(sky, LCD_O, 0.70f),
        ground = lerp(sky, LCD_O, 0.5f), ink = LCD_B, paper = LCD_D,
        hi = LCD_B, face = lerp(sky, LCD_B, 0.58f), side = lerp(sky, LCD_B, 0.32f), edge = LCD_D,
        win = LCD_B, star = LCD_B, glow = lerp(sky, LCD_B, 0.42f),
    )
}

private val BANDS = arrayOf(DAY, DUSK, NIGHT, SPACE)

private const val HUD_ROW2 = 19f
private const val CLOUD_PERIOD = 260f

/**
 * TOWER STACK LCD. Layers, back to front: banded sky, stars / moon / planet,
 * shooting stars, parallax clouds, distant skyline, flyers (birds, plane, UFO),
 * best-floor ghost line, ground + base slab, net mesh, streak glow, tower, falling
 * overhangs, the swinging block and its power-up visuals, particles, ring, pops,
 * wind streaks, then screen-space HUD, warnings and the level banner (which never
 * shake). The painter is remembered once and every draw reuses its fields and
 * static tables, so nothing allocates per frame.
 */
@Composable
fun TowerStackScreen(
    state: TowerStackState,
    particles: ParticlePool,
    pieces: FallingPieces,
    bestFloor: Int,
    modifier: Modifier = Modifier,
) {
    val painter = remember { TowerPainter() }
    Canvas(modifier.fillMaxSize()) {
        with(painter) { render(state, particles, pieces, bestFloor) }
    }
}

private class TowerPainter {
    private var scale = 1f
    private var baseOx = 0f
    private var baseOy = 0f
    private var ox = 0f
    private var oy = 0f
    private var cam = 0f
    private var anim = 0L
    private var swayLevel = 0f
    private lateinit var t: TowerTones

    /** Snapped virtual-pixel rect: edges are floored on the device grid so neighbours never leave seams. */
    private fun DrawScope.r(c: Color, x: Float, y: Float, w: Float, h: Float) {
        val l = floor(ox + x * scale)
        val tp = floor(oy + y * scale)
        val rt = floor(ox + (x + w) * scale)
        val bt = floor(oy + (y + h) * scale)
        drawRect(c, Offset(l, tp), Size(maxOf(rt - l, 1f), maxOf(bt - tp, 1f)))
    }

    private fun DrawScope.spr(sp: Sprite, x: Float, y: Float, ink: Color, detail: Color) {
        for (row in 0 until sp.height) {
            val cs = sp.cells[row]
            var c = 0
            while (c < sp.width) {
                val ch = cs[c]
                if (ch == '.') { c++; continue }
                var e = c + 1
                while (e < sp.width && cs[e] == ch) e++
                r(if (ch == 'o') detail else ink, x + c, y + row, (e - c).toFloat(), 1f)
                c = e
            }
        }
    }

    /** Screen y of world height [h] (px above the ground line), for this frame's camera. */
    private fun sy(h: Float): Float = TS_GROUND_Y + cam - h

    private fun sway(hTop: Float): Float {
        if (swayLevel <= 0f) return 0f
        val hs = ((hTop - cam).coerceIn(0f, 140f)) / 140f
        return floor(swayLevel * (0.6f + 2.2f * hs) * sin(anim * 0.0055f + hTop * 0.02f))
    }

    fun DrawScope.render(s: TowerStackState, p: ParticlePool, pc: FallingPieces, bestFloor: Int) {
        scale = min(size.width / TS_FIELD_W, size.height / TS_FIELD_H)
        baseOx = floor((size.width - TS_FIELD_W * scale) / 2f)
        baseOy = floor((size.height - TS_FIELD_H * scale) / 2f)
        t = BANDS[s.skyBand]
        cam = s.cameraY
        anim = s.animMs
        swayLevel = s.windLevel

        // Sky: three tone bands across the full canvas (letterbox included).
        drawRect(t.sky, Offset.Zero, size)
        val bandA = floor(baseOy + 62f * scale)
        val bandB = floor(baseOy + 112f * scale)
        drawRect(lerp(t.sky, t.skyLow, 0.5f), Offset(0f, bandA), Size(size.width, bandB - bandA))
        drawRect(t.skyLow, Offset(0f, bandB), Size(size.width, size.height - bandB))

        // Camera shake: decaying integer offset on the world only (miss / net).
        val amp = (s.shakeMs * 3L / TS_SHAKE_MS).toInt()
        ox = baseOx + if ((s.shakeMs / 35L) % 2L == 0L) amp * scale else -amp * scale
        oy = baseOy + if ((s.shakeMs / 50L) % 2L == 0L) (amp / 2) * scale else 0f

        drawSpace(s)
        drawClouds(s)
        drawSkyline(s)
        drawFlyers(s)
        drawGhostLine(s, bestFloor)
        drawGround(s)
        if (s.netArmed) drawNet(s)
        drawGlow(s)
        drawTower(s)
        drawPieces(pc)
        drawSwinging(s)
        drawParticles(p)
        drawRingAndPops(s)
        if (s.windLevel > 0.15f) drawWind(s)

        // Screen space: HUD, warnings and banner do not shake.
        ox = baseOx
        oy = baseOy
        drawWarnings(s)
        drawHud(s)
        drawBanner(s)
    }

    // ---- Sky ----

    private fun DrawScope.drawSpace(s: TowerStackState) {
        val band = s.skyBand
        if (band < 2) return
        val shift = cam * 0.06f
        val allStars = band == 3
        for (i in TowerSprites.STAR_X.indices) {
            if (!allStars && i % 2 == 1) continue
            if (((anim / 320L) + i) % 5L == 0L) continue
            val y = ((TowerSprites.STAR_Y[i] + shift) % TS_FIELD_H)
            val x = TowerSprites.STAR_X[i].toFloat()
            r(t.star, x, floor(y), 1f, 1f)
            if (allStars && i % 4 == 0) {
                r(t.star, x - 1f, floor(y), 3f, 1f)
                r(t.star, x, floor(y) - 1f, 1f, 3f)
            }
        }
        // Moon.
        val my = 26f + min(cam * 0.03f, 30f)
        val rows = TowerSprites.MOON_ROWS
        for (i in rows.indices) {
            r(t.ink, 72f - rows[i] / 2f, my + i, rows[i].toFloat(), 1f)
        }
        for (i in 1 until rows.size - 1) {
            r(t.sky, 74f - rows[i] / 2f + 1f, my + i, (rows[i] - 2).coerceAtLeast(1).toFloat(), 1f)
        }
        if (allStars) {
            // Planet limb rising from the bottom-left: a big disc with a bright rim.
            val radius = 60f
            val cx = 6f
            val cy = 204f - min(cam * 0.02f, 20f)
            var row = 0
            while (row < 26) {
                val y = cy - radius + row
                val dy = y - cy
                val half = sqrt((radius * radius - dy * dy).coerceAtLeast(0f))
                val left = maxOf(0f, cx - half)
                val right = min(TS_FIELD_W, cx + half)
                if (y < TS_FIELD_H && right > left) r(if (row < 2) t.ink else t.mid, left, floor(y), right - left, 1f)
                row++
            }
            // Shooting stars.
            for (k in 0..1) {
                val cycle = 2400L + k * 700L
                val ph = (anim + k * 1300L) % cycle
                if (ph < 380L) {
                    val x = 84f - ph * 0.18f - k * 38f
                    val y = 18f + ph * 0.09f + k * 34f
                    for (i in 0..4) r(if (i < 2) t.ink else t.mid, floor(x + i), floor(y - i * 0.5f), 1f, 1f)
                }
            }
        }
    }

    private fun DrawScope.drawClouds(s: TowerStackState) {
        val band = s.skyBand
        if (band == 3) return
        val far = if (band == 2) t.skyLow else t.far
        val near = if (band == 2) t.far else t.mid
        for (i in TowerSprites.CLOUD_X.indices) {
            val nearLayer = i >= 4
            val par = if (nearLayer) 0.36f else 0.18f
            val m = ((TowerSprites.CLOUD_H[i] - cam * par) % CLOUD_PERIOD + CLOUD_PERIOD) % CLOUD_PERIOD
            val y = floor(170f - m)
            if (y < -6f || y > TS_FIELD_H) continue
            val drift = floor((anim * (if (nearLayer) 0.004f else 0.002f)) % 130f)
            val x = ((TowerSprites.CLOUD_X[i] + drift) % 130f) - 20f
            val c = if (nearLayer) near else far
            r(c, x + 3f, y, 12f, 2f)
            r(c, x, y + 2f, 18f, 2f)
            r(c, x + 6f, y - 2f, 7f, 2f)
        }
    }

    private fun DrawScope.drawSkyline(s: TowerStackState) {
        val base = TS_GROUND_Y + cam * 0.3f
        if (base - 4f > TS_FIELD_H || s.skyBand == 3) return
        var x = 0f
        var k = 0
        val lit = s.skyBand >= 1
        while (x < TS_FIELD_W) {
            val i = k % TowerSprites.SKY_W.size
            val w = TowerSprites.SKY_W[i].toFloat()
            val h = TowerSprites.SKY_H[i].toFloat()
            r(t.far, x, base - h, w, h)
            // A few windows; they light up from dusk on.
            if (lit && h > 12f) {
                var wy = base - h + 3f
                while (wy < base - 3f) {
                    if (((anim / 700L) + i + wy.toInt()) % 7L != 0L) r(t.win, x + 2f, wy, 1f, 1f)
                    if (w > 8f && ((wy.toInt() + i) and 1) == 0) r(t.win, x + w - 3f, wy, 1f, 1f)
                    wy += 4f
                }
            }
            x += w + 1f
            k++
        }
    }

    private fun DrawScope.drawFlyers(s: TowerStackState) {
        val band = s.skyBand
        // Bird flocks at fixed heights (floors ~14, ~28, ~42): three birds in a loose V.
        if (band < 3) {
            for (g in 0..2) {
                val h = 95f + g * 130f
                val y = sy(h)
                if (y < -6f || y > TS_FIELD_H) continue
                val x0 = ((anim * 0.012f + g * 41f) % 140f) - 20f
                for (b in 0..2) {
                    val wing = if (((anim / 170L) + b) % 2L == 0L) TowerSprites.BIRD_UP else TowerSprites.BIRD_DOWN
                    spr(wing, floor(x0 - b * 7f), floor(y + b * 3f + (if (b == 1) 2f else 0f)), t.ink, t.ink)
                }
            }
        }
        // Plane with a fading contrail (height ~210, floors ~34).
        val py = sy(210f)
        if (band in 1..2 && py > -6f && py < TS_FIELD_H) {
            val px = ((anim * 0.02f) % 170f) - 40f
            spr(TowerSprites.PLANE, floor(px), floor(py), t.ink, t.ink)
            r(t.mid, floor(px) - 10f, py + 2f, 4f, 1f)
            r(t.far, floor(px) - 18f, py + 2f, 4f, 1f)
        }
        // UFO with a blinking tractor beam (height ~400, floors ~65).
        val uy = sy(400f)
        if (band == 3 && uy > -8f && uy < TS_FIELD_H) {
            val ux = 48f + 30f * sin(anim * 0.0007f)
            val bob = if (((anim / 300L) and 1L) == 0L) 0f else 1f
            spr(TowerSprites.UFO, floor(ux) - 5f, floor(uy + bob), t.ink, t.paper)
            if ((anim / 1500L) % 3L == 0L) {
                for (i in 0 until 5) r(t.mid, floor(ux) - 3f - i, uy + 6f + i * 3f, 6f + i * 2f, 1f)
            }
        }
    }

    /** Dashed line at the previous best floor. */
    private fun DrawScope.drawGhostLine(s: TowerStackState, bestFloor: Int) {
        if (bestFloor <= 0) return
        val y = floor(sy(TS_SLAB_H + bestFloor * TS_BLOCK_H))
        if (y < 0f || y > TS_FIELD_H) return
        val passed = s.floors >= bestFloor
        var x = 0f
        while (x < TS_FIELD_W) {
            r(if (passed) t.mid else t.ink, x, y, 3f, 1f)
            x += 6f
        }
        drawPixelText("BEST", Offset(floor(baseOx + 70f * scale), floor(baseOy + (y - 8f) * scale)), maxOf(1f, scale.roundToInt().toFloat()), if (passed) t.mid else t.ink)
    }

    // ---- Ground, base slab, net ----

    private fun DrawScope.drawGround(s: TowerStackState) {
        val gy = TS_GROUND_Y + cam
        if (gy > TS_FIELD_H + 2f) return
        r(t.ground, -8f, gy, TS_FIELD_W + 16f, TS_FIELD_H - gy + 8f)
        val belowY = floor(baseOy + TS_FIELD_H * scale)
        if (belowY < size.height) drawRect(t.ground, Offset(0f, belowY), Size(size.width, size.height - belowY))
        r(t.ink, -8f, gy, TS_FIELD_W + 16f, 1f)
        // Tufts and soil specks.
        var x = 5f
        var i = 0
        while (x < TS_FIELD_W) {
            r(t.ink, x, gy - 2f, 1f, 2f)
            r(t.ink, x - 1f, gy - 1f, 1f, 1f)
            r(t.ink, x + 1f, gy - 1f, 1f, 1f)
            r(t.mid, x + 6f, gy + 4f + (i % 3) * 3f, 3f, 1f)
            x += 13f
            i++
        }
        // Base slab: wider foundation, 4-tone shaded, the logical top surface lit.
        val top = gy - TS_SLAB_H
        r(t.edge, TS_BASE_X - 8f, top, TS_BASE_W + 16f, TS_SLAB_H)
        r(t.face, TS_BASE_X - 7f, top + 1f, TS_BASE_W + 14f, TS_SLAB_H - 2f)
        r(t.hi, TS_BASE_X - 7f, top + 1f, TS_BASE_W + 14f, 1f)
        r(t.paper, TS_BASE_X, top, TS_BASE_W, 1f)
        r(t.side, TS_BASE_X - 7f, top + TS_SLAB_H - 3f, TS_BASE_W + 14f, 2f)
        var px = TS_BASE_X - 3f
        while (px < TS_BASE_X + TS_BASE_W) {
            r(t.side, px, top + 2f, 1f, 3f)
            px += 12f
        }
    }

    /** Safety net: a diamond mesh strung across the field at the tower top. */
    private fun DrawScope.drawNet(s: TowerStackState) {
        val y = floor(sy(s.topHeight)) + 2f
        if (y > TS_FIELD_H || y < -8f) return
        val pulse = ((anim / 200L) and 1L) == 0L
        val c = if (pulse) t.ink else t.mid
        var x = 0f
        while (x < TS_FIELD_W) {
            r(c, x, y, 1f, 1f)
            r(c, x + 1f, y + 1f, 1f, 1f)
            r(c, x + 2f, y + 2f, 1f, 1f)
            r(c, x + 3f, y + 1f, 1f, 1f)
            r(c, x + 4f, y, 1f, 1f)
            r(c, x + 2f, y + 3f, 1f, 1f)
            x += 4f
        }
        r(t.mid, 0f, y + 4f, TS_FIELD_W, 1f)
    }

    // ---- Tower ----

    /** Rings of glow around the top of the tower that grow with the streak. */
    private fun DrawScope.drawGlow(s: TowerStackState) {
        if (s.streak < 3 || s.tower.isEmpty()) return
        val top = s.tower.last()
        val level = min(4, s.streak / 3)
        val y = sy(TS_SLAB_H + top.floor * TS_BLOCK_H) - 3f
        val x = top.x + sway(TS_SLAB_H + top.floor * TS_BLOCK_H)
        val blink = ((anim / 90L) and 1L) == 0L
        val h = TS_BLOCK_H * 5f + 3f
        if (level >= 3) r(t.far, x - level - 2f, y - 1f, top.width + 2f * level + 4f, h + 2f)
        r(if (blink) t.glow else t.far, x - level, y, top.width + 2f * level, h)
    }

    private fun DrawScope.drawTower(s: TowerStackState) {
        val list = s.tower
        val night = s.skyBand >= 2
        for (i in list.indices) {
            val b = list[i]
            val hTop = TS_SLAB_H + b.floor * TS_BLOCK_H
            val top = floor(sy(hTop))
            if (top > TS_FIELD_H || top < -TS_BLOCK_H) continue
            val x = b.x + sway(hTop)
            val isTop = i == list.lastIndex
            if (isTop && s.landMs > 0L) {
                // Landing squash: a wider, flatter block for the first half of the impact.
                val pad = if (s.landMs > TS_LAND_MS / 2) 1f else 0f
                block(x - pad, top + pad, b.width + 2f * pad, towerSkin(b.floor), b.floor, false, night, b.star)
            } else {
                val flip = isTop && s.flashMs > 0L && (s.flashMs / 40L) % 2L == 0L
                block(x, top, b.width, towerSkin(b.floor), b.floor, flip, night, b.star)
            }
        }
    }

    /**
     * One block: joint-line outline, lit top row, face, shaded lower row and right
     * column (4 tones), then per-skin detail. [flip] is the PERFECT palette flip.
     */
    private fun DrawScope.block(x: Float, top: Float, w: Float, skin: TowerSkin, seed: Int, flip: Boolean, night: Boolean, star: Boolean) {
        val edge = if (flip) t.ink else t.edge
        var hi = if (flip) t.ink else t.hi
        var face = if (flip) t.paper else t.face
        val side = if (flip) t.far else t.side
        if (!flip) {
            when (skin) {
                TowerSkin.Concrete -> face = lerp(t.face, t.hi, 0.5f)
                TowerSkin.Glass -> { face = t.hi; hi = t.paper }
                TowerSkin.Gold -> { face = t.hi; hi = t.paper }
                TowerSkin.Brick -> Unit
            }
        }
        r(edge, x, top, w, TS_BLOCK_H)
        r(face, x + 1f, top + 1f, w - 2f, 4f)
        r(hi, x + 1f, top + 1f, w - 2f, 1f)
        r(side, x + 1f, top + 4f, w - 2f, 1f)
        r(side, x + w - 2f, top + 1f, 1f, 4f)
        if (flip || w < 8f) return
        val win = if (night) t.win else t.side
        when (skin) {
            TowerSkin.Brick -> {
                var k = 2 + seed % 6
                while (k < w - 3f) {
                    r(side, x + k, top + 2f, 1f, 1f)
                    r(side, x + k + 3f, top + 3f, 1f, 1f)
                    k += 6
                }
                var wk = 3 + seed % 3
                while (wk < w - 4f) {
                    r(win, x + wk, top + 2f, 1f, 2f)
                    wk += 8
                }
            }
            TowerSkin.Concrete -> {
                r(side, x + 2f + (seed * 7) % (w - 5f), top + 2f, 1f, 1f)
                r(side, x + 2f + (seed * 13) % (w - 5f), top + 3f, 1f, 1f)
                var wk = 4
                while (wk < w - 5f) {
                    r(win, x + wk, top + 2f, 2f, 2f)
                    wk += 8
                }
            }
            TowerSkin.Glass -> {
                var wk = 2
                while (wk < w - 4f) {
                    r(win, x + wk, top + 2f, 3f, 2f)
                    wk += 6
                }
                r(t.paper, x + 2f + ((anim / 90L + seed * 5) % (w - 4f).toLong()), top + 1f, 1f, 2f)
            }
            TowerSkin.Gold -> {
                r(t.paper, x + 1f + ((anim / 110L + seed * 11) % (w - 3f).toLong()), top + 2f, 1f, 1f)
                r(t.side, x + 1f, top + 3f, w - 3f, 1f)
            }
        }
        if (star) {
            // A block that once carried a power-up keeps a small sparkle.
            val cx = floor(x + w / 2f)
            r(t.paper, cx, top + 1f, 1f, 4f)
            r(t.paper, cx - 1f, top + 2f, 3f, 1f)
        }
    }

    private fun DrawScope.drawPieces(pc: FallingPieces) {
        for (i in 0 until pc.capacity) {
            val life = pc.lifeMs[i]
            if (life <= 0f) continue
            val w = pc.width[i]
            val x = pc.x[i]
            val y = TS_GROUND_Y + cam + pc.y[i]
            if (y > TS_FIELD_H + 12f) continue
            val frac = life / pc.maxLifeMs[i]
            // Stepped fade toward the sky, never an alpha ramp.
            val face = if (frac > 0.6f) t.face else if (frac > 0.3f) t.side else t.far
            val edge = if (frac > 0.6f) t.edge else if (frac > 0.3f) t.mid else t.far
            val a = floor(pc.angle[i] / 15f) * 15f
            val cx = ox + (x + w / 2f) * scale
            val cy = oy + (y + TS_BLOCK_H / 2f) * scale
            rotate(a, Offset(cx, cy)) {
                drawRect(edge, Offset(ox + x * scale, oy + y * scale), Size(w * scale, TS_BLOCK_H * scale))
                drawRect(face, Offset(ox + (x + 1f) * scale, oy + (y + 1f) * scale), Size(maxOf(w - 2f, 0.5f) * scale, 4f * scale))
            }
        }
    }

    // ---- Swinging block and power-up visuals ----

    private fun DrawScope.drawSwinging(s: TowerStackState) {
        val b = s.block ?: return
        val hBottom = s.topHeight + TS_HOVER
        val top = floor(sy(hBottom + TS_BLOCK_H))
        val x = b.x + sway(hBottom)
        val night = s.skyBand >= 2
        val flashWarn = s.burstWarnMs > 0L && (s.burstWarnMs / 50L) % 2L == 0L

        // Burst: speed lines trail behind while it lasts.
        if (s.burstMs > 0L) {
            val tx = if (b.dir > 0) x - 8f else x + b.width + 2f
            r(t.mid, tx, top + 1f, 7f, 1f)
            r(t.mid, tx + 2f, top + 3f, 6f, 1f)
            r(t.mid, tx + 1f, top + 5f, 5f, 1f)
        }
        // SLOW: frosted ghost trail and drifting frost flecks.
        if (s.slowActive) {
            val back = -b.dir.toFloat()
            r(t.far, x + back * 4f, top + 1f, b.width, 4f)
            r(t.mid, x + back * 8f, top + 2f, b.width, 2f)
            for (i in 0..2) {
                if (((anim / 220L) + i) % 3L != 0L) r(t.paper, x + 3f + i * (b.width / 3f), top - 3f - (i % 2), 1f, 1f)
            }
        }
        // SNAP: dashed crosshair guide from the block down to the landing surface.
        if (s.snapArmed) {
            val cx = x + b.width / 2f
            val ty = floor(sy(s.topHeight))
            var yy = top + TS_BLOCK_H + 1f
            while (yy < ty - 1f) {
                r(t.ink, floor(cx), yy, 1f, 2f)
                yy += 4f
            }
            val tcx = floor(s.topX + s.topWidth / 2f)
            if (((anim / 160L) and 1L) == 0L) {
                r(t.ink, tcx - 3f, ty - 1f, 7f, 1f)
                r(t.ink, tcx, ty - 4f, 1f, 7f)
            }
        }
        // Star: pulsing halo behind the block.
        if (b.star != null) {
            val pulse = ((anim / 240L) and 1L) == 0L
            r(if (pulse) t.glow else t.far, x - 2f, top - 2f, b.width + 4f, 10f)
        }
        block(x, top, b.width, towerSkin(b.floor), b.floor, flashWarn, night, false)
        if (b.star != null) {
            // Face plate with the type icon, and a shimmer column sweeping across.
            val icon = TowerSprites.ICON5[b.star.ordinal]
            r(t.ink, x + b.width / 2f - 3f, top + 0.5f, 6f, 5f)
            spr(icon, floor(x + b.width / 2f - 2.5f), top + 0.5f, t.paper, t.paper)
            r(t.paper, x + 1f + ((anim / 45L) % (b.width - 2f).toLong().coerceAtLeast(1L)), top + 1f, 1f, 4f)
            if (((anim / 180L) % 3L) == 0L) {
                r(t.ink, x - 3f, top - 1f, 1f, 1f); r(t.ink, x + b.width + 2f, top + 6f, 1f, 1f)
            }
        }
        // WIDE: growing brackets at both ends.
        if (s.wideArmed) {
            val g = ((anim / 140L) % 4L).toFloat()
            val lx = x - 3f - g
            val rx = x + b.width + 2f + g
            r(t.ink, lx, top - 1f, 1f, 8f); r(t.ink, lx, top - 1f, 2f, 1f); r(t.ink, lx, top + 6f, 2f, 1f)
            r(t.ink, rx, top - 1f, 1f, 8f); r(t.ink, rx - 1f, top - 1f, 2f, 1f); r(t.ink, rx - 1f, top + 6f, 2f, 1f)
        }
        // Burst warning: chevrons blink on the side the block is heading to.
        if (flashWarn) {
            val cx = if (b.dir > 0) TS_FIELD_W - 6f else 2f
            r(t.ink, cx, top - 3f, 1f, 3f); r(t.ink, cx + 2f, top - 3f, 1f, 3f)
        }
    }

    private fun DrawScope.drawParticles(p: ParticlePool) {
        for (i in 0 until p.capacity) {
            val life = p.lifeMs[i]
            if (life <= 0f) continue
            val sz = p.size[i].toFloat()
            val color: Color
            if (p.tone[i] == ParticlePool.PARTICLE_INK) {
                color = if (life > p.maxLifeMs[i] * 0.5f) t.mid else t.far
            } else {
                if ((life.toInt() / 50) % 2 != 0) continue
                color = t.ink
            }
            r(color, floor(p.x[i]), floor(TS_GROUND_Y + cam + p.y[i]), sz, sz)
        }
    }

    /** PERFECT ring around the landed block, rising pops, and the near-miss spark. */
    private fun DrawScope.drawRingAndPops(s: TowerStackState) {
        val top = s.tower.lastOrNull() ?: return
        val hTop = TS_SLAB_H + top.floor * TS_BLOCK_H
        val ty = sy(hTop)
        val tx = top.x + sway(hTop)
        if (s.ringMs > 0L) {
            val k = ((TS_RING_MS - s.ringMs) / 70L).toInt()
            val c = if (k < 3) t.ink else t.mid
            val l = tx - 1f - k * 2f
            val rt = ty - 1f - k * 2f
            val w = top.width + 2f + k * 4f
            val h = TS_BLOCK_H + 2f + k * 4f
            r(c, l, rt, w, 1f); r(c, l, rt + h - 1f, w, 1f)
            r(c, l, rt, 1f, h); r(c, l + w - 1f, rt, 1f, h)
        }
        val px1 = maxOf(1f, scale.roundToInt().toFloat())
        if (s.popMs > 0L) {
            val age = TS_POP_MS - s.popMs
            val rise = min(age, 500L) * 0.028f
            val cx = (tx + top.width / 2f).coerceIn(24f, TS_FIELD_W - 24f)
            val y = ty - 12f - rise
            if (age > 60L || (age / 30L) % 2L == 0L) {
                drawPixelText("PERFECT", Offset(floor(baseOx + (cx - 20.5f) * scale), floor(baseOy + y * scale)), px1, t.ink)
            }
            if (s.multiplier > 1) {
                val gx = floor(baseOx + (cx - 6f) * scale)
                val gy = floor(baseOy + (y + 9f) * scale)
                drawPixelGlyph('X', gx, gy, px1, t.ink)
                drawPixelGlyph('0' + s.multiplier, gx + 6f * px1, gy, px1, t.ink)
            }
        }
        if (s.nearMissMs > 0L && ((s.nearMissMs / 60L) and 1L) == 0L) {
            val cx = (tx + top.width / 2f).coerceIn(20f, TS_FIELD_W - 20f)
            drawPixelText("ALMOST", Offset(floor(baseOx + (cx - 17f) * scale), floor(baseOy + (ty - 12f) * scale)), px1, t.mid)
            r(t.ink, tx - 2f, ty - 2f, 1f, 1f); r(t.ink, tx + top.width + 1f, ty - 2f, 1f, 1f)
        }
    }

    private fun DrawScope.drawWind(s: TowerStackState) {
        val dir = 1
        for (i in 0 until 10) {
            val x = ((i * 37 + anim * 0.10f * dir) % 116f) - 10f
            val y = ((i * 29 + 44 + (anim / 40L) * 0f) % 112f) + 20f
            val len = 6f + (i % 3) * 4f
            r(t.mid, floor(x), floor(y), len, 1f)
            if (i % 2 == 0) r(t.far, floor(x) + len + 2f, floor(y), 3f, 1f)
        }
    }

    // ---- Screen space ----

    private fun DrawScope.drawWarnings(s: TowerStackState) {
        val blink = (anim / 160L) % 2L == 0L
        val px1 = maxOf(1f, scale.roundToInt().toFloat())
        if (s.gustWarning && blink) {
            drawPixelText("WIND", Offset(floor(baseOx + 37f * scale), floor(baseOy + 42f * scale)), px1, t.ink)
        } else if (s.gustActive && s.windLevel > 0.5f && s.stage == com.jasmeet.pixeldrop.towerstack.TowerStage.Swinging && blink) {
            drawPixelText("GUST", Offset(floor(baseOx + 38f * scale), floor(baseOy + 42f * scale)), px1, t.mid)
        }
        if (s.burstWarnMs > 0L && (s.burstWarnMs / 50L) % 2L == 0L) {
            r(t.ink, 0f, 0f, 2f, TS_FIELD_H)
            r(t.ink, TS_FIELD_W - 2f, 0f, 2f, TS_FIELD_H)
        }
    }

    private fun DrawScope.drawHud(s: TowerStackState) {
        val px1 = maxOf(1f, scale.roundToInt().toFloat())
        val px2 = maxOf(2f, (scale * 2f).roundToInt().toFloat())
        val ink = t.ink
        // Score is the loudest element.
        drawPixelInt(minOf(s.score, 999_999), 5, floor(baseOx + 4f * scale), floor(baseOy + 4f * scale), px2, ink)
        // Floor count.
        drawPixelText("FL", Offset(floor(baseOx + 4f * scale), floor(baseOy + HUD_ROW2 * scale)), px1, ink)
        drawPixelInt(s.floors, 3, floor(baseOx + 18f * scale), floor(baseOy + HUD_ROW2 * scale), px1, ink)

        // Streak / multiplier chip with a decaying pip row.
        if (s.streak > 0) {
            r(ink, 4f, 29f, 17f, 9f)
            val gx = floor(baseOx + 6f * scale)
            val gy = floor(baseOy + 30f * scale)
            drawPixelGlyph('X', gx, gy, px1, t.paper)
            drawPixelGlyph('0' + s.multiplier, gx + 6f * px1, gy, px1, t.paper)
            drawPixelInt(minOf(s.streak, 99), 2, floor(baseOx + 24f * scale), floor(baseOy + 30f * scale), px1, ink)
        }

        // Stored power-up: framed icon, short label under it.
        val stored = s.stored
        val fx = 81f
        val flashFill = s.grantMs > 0L && ((s.grantMs / 80L) and 1L) == 0L
        if (flashFill) r(ink, fx, 4f, 11f, 11f) else {
            val frame = if (stored != null) ink else t.mid
            r(frame, fx, 4f, 11f, 1f); r(frame, fx, 14f, 11f, 1f)
            r(frame, fx, 4f, 1f, 11f); r(frame, fx + 10f, 4f, 1f, 11f)
        }
        if (stored != null) {
            val active = s.useFlashMs > 0L
            spr(TowerSprites.ICON7[stored.ordinal], fx + 2f, 6f, if (flashFill) t.paper else ink, if (flashFill) t.paper else ink)
            val label = stored.label
            val lw = label.length * 6 * px1
            drawPixelText(label, Offset(floor(baseOx + (fx + 11f) * scale) - lw + px1, floor(baseOy + HUD_ROW2 * scale)), px1, if (active) t.mid else ink)
        } else {
            r(t.mid, fx + 4f, 8f, 3f, 3f)
        }
    }

    private fun DrawScope.drawBanner(s: TowerStackState) {
        if (s.levelBannerMs <= 0L) return
        val elapsed = TS_LEVEL_BANNER_MS - s.levelBannerMs
        val enter = (elapsed / 180f).coerceIn(0f, 1f)
        val exit = (s.levelBannerMs / 160f).coerceIn(0f, 1f)
        val open = minOf(enter, exit)
        val slide = 1f - (1f - open) * (1f - open) * (1f - open)
        val pxB = maxOf(2f, (scale * 1.5f).roundToInt().toFloat())
        val reward = s.rewardMs > 0L
        val boxW = 59f * pxB
        val boxH = if (reward) 24f * pxB else 15f * pxB
        val boxX = floor(size.width / 2f - boxW / 2f)
        val restY = baseOy + 62f * scale
        val boxY = floor(restY - (1f - slide) * (boxH + 70f * scale))
        drawRect(t.ink, Offset(boxX, boxY), Size(boxW, boxH))
        drawRect(t.paper, Offset(boxX + pxB, boxY + pxB), Size(boxW - 2f * pxB, 1f))
        drawRect(t.paper, Offset(boxX + pxB, boxY + boxH - pxB - 1f), Size(boxW - 2f * pxB, 1f))
        val tx = floor(size.width / 2f - 47f * pxB / 2f)
        drawPixelText("LEVEL", Offset(tx, boxY + 4f * pxB), pxB, t.paper)
        drawPixelInt(s.level, 2, tx + 36f * pxB, boxY + 4f * pxB, pxB, t.paper)
        if (reward) {
            val sp = maxOf(1f, scale.roundToInt().toFloat())
            drawPixelText("WIND CLEARED", Offset(floor(size.width / 2f - 71f * sp / 2f), boxY + 14.5f * pxB), sp, t.paper)
        }
    }
}

/**
 * Game-over LCD: cause-specific headline (TIPPED / TOPPLED), staggered
 * pixel-step entrance with a score count-up, and the tower motif: the last
 * block slides off and the top falls with dust.
 */
@Composable
fun TowerStackGameOverScreen(
    state: TowerStackState,
    modifier: Modifier = Modifier,
    highScore: Int = 0,
    isNewHighScore: Boolean = false,
) {
    val highScoreReveal = rememberHighScoreReveal(isNewHighScore, GameOverTimeline.BEST_DELAY_MS)
    val clock = rememberGameOverClock()
    val headline = remember(state.cause) { towerStackHeadline(state.cause) }
    val bestText = remember(highScore) { "BEST " + retroPad(highScore, 6) }
    val transition = rememberInfiniteTransition(label = "tower-gameover-blink")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1100, easing = LinearEasing)),
        label = "blink",
    )
    Canvas(modifier.fillMaxSize()) {
        val ms = clock.value
        drawGameOverHeader(
            "TOWER STACK / FINAL RUN", headline.top, headline.bottom, headline.detail,
            reveal = GameOverTimeline.headline(ms), detailReveal = GameOverTimeline.detail(ms),
        )
        drawTowerStackGameOverArt(state.cause, state.floors, GameOverTimeline.art(ms), phase)
        drawHighScoreRecord(bestText, GameOverTimeline.record(ms))
        if (isNewHighScore && highScoreReveal > 0f) drawNewHighScoreCelebration(highScoreReveal)
        drawGameOverStatInt(0, 3, "SCORE", countUp(state.score, GameOverTimeline.scoreCount(ms)), 6, GameOverTimeline.stat(ms, 0))
        drawGameOverStatInt(1, 3, "FLOORS", state.floors, 3, GameOverTimeline.stat(ms, 1))
        drawGameOverStatInt(2, 3, "BEST COMBO", state.bestCombo, 2, GameOverTimeline.stat(ms, 2))
        drawGameOverActions("A STACK AGAIN", phase < 0.62f, GameOverTimeline.actions(ms))
    }
}
