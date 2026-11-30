package com.jasmeet.pixeldrop.ui.screens

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import com.jasmeet.pixeldrop.ridgerunner.ObstacleKind
import com.jasmeet.pixeldrop.towerstack.TowerCause
import com.jasmeet.pixeldrop.ui.theme.PixelDropColors
import kotlin.math.floor

/*
 * Animated game-over motifs for Bomb Grid and Ridge Runner. Both take the art
 * progress p (0..1 over the entrance) plus the looping blink phase (0..1) that
 * keeps a little life in the settled screen. Every piece moves in whole art
 * pixels (one unit u / px), never in sub-pixel tweens, and tone comes from
 * stepped ink alpha, never a fade. Lookup tables are top-level so nothing is
 * allocated per frame.
 */

private val BOMB_DISC_HALF_WIDTH = intArrayOf(2, 3, 4, 4, 4, 3, 2)
private val FUSE_DX = intArrayOf(1, 2, 2, 3)
private val FUSE_DY = intArrayOf(-1, -2, -3, -4)
private val SMOKE_DX = intArrayOf(0, 1, -1)

private fun DrawScope.blk(color: Color, x: Float, y: Float, wUnits: Float, hUnits: Float, u: Float) {
    drawRect(color, Offset(x, y), Size(wUnits * u, hUnits * u))
}

/**
 * Bomb Grid: a scorch cross burns into the ground, the last bomb drops in, its
 * lit fuse burns down and fizzles out, then a stub ember and smoke idle.
 */
internal fun DrawScope.drawBombGridGameOverArt(p: Float, phase: Float) {
    val w = size.width
    val h = size.height
    val ink = PixelDropColors.LcdDark
    val paper = PixelDropColors.LcdGreen
    val mid = ink.copy(alpha = 0.38f)
    val faint = ink.copy(alpha = 0.20f)
    val u = floor(w * 0.0115f).coerceAtLeast(2f)
    val groundY = floor(h * 0.675f)
    val cx = floor(w * 0.5f)

    drawRect(ink, Offset(w * 0.09f, groundY), Size(w * 0.82f, h * 0.008f))

    // Scorch: the blast arm grows along the ground in four steps; ash blots sit under it.
    val scorch = stepped(goProgress(p, 0f, 0.35f), 4)
    if (scorch > 0f) {
        val arm = floor(scorch * 18f) * u
        drawRect(mid, Offset(cx - arm, groundY - u), Size(arm * 2f, u))
        val ash = floor(arm * 0.7f / u) * u
        drawRect(faint, Offset(cx - ash, groundY + u * 1.2f), Size(ash * 2f, u))
        val ash2 = floor(arm * 0.4f / u) * u
        drawRect(faint, Offset(cx - ash2, groundY + u * 3.2f), Size(ash2 * 2f, u))
    }

    // The bomb drops in with a single ease-out, snapped to whole units.
    val dropP = goProgress(p, 0.12f, 0.45f)
    if (dropP <= 0f) return
    val lift = floor((1f - easeOutCubic(dropP)) * 9f) * u
    val top = groundY - 7f * u - lift
    for (row in BOMB_DISC_HALF_WIDTH.indices) {
        val hw = BOMB_DISC_HALF_WIDTH[row] * u
        drawRect(ink, Offset(cx - hw, top + row * u), Size(hw * 2f, u))
    }
    blk(paper, cx - 2f * u, top + u, 1f, 1f, u)

    // Fuse: the hot tip walks down the fuse, then dies two pixels above the bomb.
    val burn = goProgress(p, 0.5f, 0.85f)
    val sparkIdx = 3 - (burn * 2.99f).toInt()
    val dead = p >= 0.85f
    val lastInk = if (dead) sparkIdx else sparkIdx - 1
    for (k in 0..lastInk) blk(ink, cx + FUSE_DX[k] * u, top + FUSE_DY[k] * u, 1f, 1f, u)
    val sx = cx + FUSE_DX[sparkIdx] * u
    val sy = top + FUSE_DY[sparkIdx] * u
    if (!dead) {
        if (((p * 24f).toInt() and 1) == 0) {
            blk(ink, sx, sy, 1f, 1f, u)
            blk(ink, sx - u, sy, 1f, 1f, u); blk(ink, sx + u, sy, 1f, 1f, u)
            blk(ink, sx, sy - u, 1f, 1f, u); blk(ink, sx, sy + u, 1f, 1f, u)
        } else {
            blk(ink, sx - u, sy - u, 1f, 1f, u); blk(ink, sx + u, sy - u, 1f, 1f, u)
            blk(ink, sx - u, sy + u, 1f, 1f, u); blk(ink, sx + u, sy + u, 1f, 1f, u)
        }
        if (p >= 0.5f) {
            val s = (p * 24f).toInt() % 3 + 2
            blk(mid, sx + s * u, sy - s * u, 1f, 1f, u)
            blk(mid, sx - s * u, sy - (s - 1) * u, 1f, 1f, u)
        }
    } else {
        val f = goProgress(p, 0.85f, 1f)
        if (f < 0.34f) {
            blk(ink, sx, sy - u, 1f, 3f, u)
        } else if (f < 0.67f) {
            blk(ink, sx, sy, 1f, 1f, u)
        } else if (p >= 1f) {
            // Settled: a stub ember blinks and smoke curls up from it.
            if (phase < 0.3f) blk(mid, sx, sy, 1f, 1f, u)
            for (i in SMOKE_DX.indices) {
                val t = (phase + i / 3f) % 1f
                val step = (t * 8f).toInt()
                val jitter = if (step % 2 == 0) SMOKE_DX[i] else 0
                blk(if (t < 0.5f) mid else faint, sx + jitter * u, sy - (2 + step) * u, 1f, 1f, u)
            }
        }
    }
}

// ---- Ridge Runner ----

private val RIDGE_SILHOUETTE = floatArrayOf(0.66f, 0.62f, 0.58f, 0.61f, 0.56f, 0.52f, 0.57f, 0.61f, 0.65f, 0.60f, 0.64f, 0.66f, 0.63f, 0.67f)
private val DIZZY_DX = intArrayOf(-2, 0, 2, 0)
private val DIZZY_DY = intArrayOf(0, -1, 0, 1)

/** Draws [sp] turned by [rot] quarter turns clockwise, one art pixel per sprite pixel. */
private fun DrawScope.drawSpriteRot(sp: Sprite, rot: Int, left: Float, top: Float, px: Float, ink: Color, paper: Color, mid: Color) {
    val sw = sp.width
    val sh = sp.height
    for (r in 0 until sh) {
        val cs = sp.cells[r]
        for (c in 0 until sw) {
            val ch = cs[c]
            if (ch == '.') continue
            val dr: Int
            val dc: Int
            when (rot and 3) {
                0 -> { dr = r; dc = c }
                1 -> { dr = c; dc = sh - 1 - r }
                2 -> { dr = sh - 1 - r; dc = sw - 1 - c }
                else -> { dr = sw - 1 - c; dc = r }
            }
            drawRect(
                if (ch == '#') ink else if (ch == 'o') paper else mid,
                Offset(left + dc * px, top + dr * px),
                Size(px, px),
            )
        }
    }
}

/**
 * Ridge Runner: the ridge builds behind, the runner leaps at the hazard, hits it,
 * tumbles back and lands short with a dust puff; afterwards two dizzy stars orbit.
 * The hazard follows what actually ended the run.
 */
internal fun DrawScope.drawRidgeGameOverArt(kind: ObstacleKind?, p: Float, phase: Float) {
    val w = size.width
    val h = size.height
    val solid = PixelDropColors.LcdDark
    val paper = PixelDropColors.LcdGreen
    val mid = solid.copy(alpha = 0.55f)
    val low = solid.copy(alpha = 0.38f)
    val ridgeInk = solid.copy(alpha = 0.28f)
    val px = floor(w * 0.0085f).coerceAtLeast(2f)
    val hz = floor(px * 1.3f).coerceAtLeast(px)
    val groundY = floor(h * 0.675f)
    val hazardX = floor(w * 0.64f)

    // Ridge behind: builds left to right in whole columns.
    val step = w * 0.06f
    val columns = (goProgress(p, 0f, 0.4f) * RIDGE_SILHOUETTE.size).toInt()
    for (i in 0 until columns) {
        val x = w * 0.09f + i * step * 0.98f
        val top = h * RIDGE_SILHOUETTE[i]
        drawRect(ridgeInk, Offset(x, top), Size(step * 0.92f, groundY - top))
    }

    // Ground strip; a pit leaves a gap where the hazard would be.
    val stripH = h * 0.008f
    if (kind == ObstacleKind.Pit) {
        val pitW = 9f * hz
        drawRect(solid, Offset(w * 0.09f, groundY), Size(hazardX - w * 0.09f, stripH))
        drawRect(solid, Offset(hazardX + pitW, groundY), Size(w * 0.91f - hazardX - pitW, stripH))
        drawRect(low, Offset(hazardX, groundY), Size(pitW, h * 0.03f))
    } else {
        drawRect(solid, Offset(w * 0.09f, groundY), Size(w * 0.82f, stripH))
    }

    // Hazard pops in early so the eye has a target.
    if (p >= 0.05f) {
        when (kind) {
            ObstacleKind.Pit -> Unit
            ObstacleKind.Bat -> drawSpriteRot(
                if (((phase * 4f).toInt() and 1) == 0) RidgeSprites.BAT_UP else RidgeSprites.BAT_DOWN,
                0, hazardX, groundY - 16f * px, px, solid, paper, mid,
            )
            ObstacleKind.Branch -> {
                drawRect(solid, Offset(hazardX + 6f * px, groundY - 26f * px), Size(px * 2f, px * 4f))
                drawSpriteRot(RidgeSprites.BRANCH, 0, hazardX - 2f * px, groundY - 22f * px, px, solid, paper, mid)
            }
            ObstacleKind.Rock, null ->
                drawSpriteRot(RidgeSprites.ROCK, 0, hazardX, groundY - 8f * hz, hz, solid, paper, mid)
        }
    }

    // Runner: run-in, leap (rising), impact, tumble, rest lying on its back.
    val startX = floor(w * 0.22f)
    val touchX = hazardX - 11f * px
    val q = goProgress(p, 0.10f, 0.85f)
    val lift = floor(4f * q * (1f - q) * 7f) * px
    val runnerX = when {
        p < 0.10f -> startX
        p < 0.50f -> floor((startX + (touchX - startX) * easeOutCubic(goProgress(p, 0.10f, 0.50f))) / px) * px
        else -> touchX - floor(3f * goProgress(p, 0.50f, 0.90f)) * px
    }
    val centerX = runnerX + 5f * px
    val feetY = groundY - lift
    when {
        p < 0.10f -> {
            drawSpriteRot(RidgeSprites.RUN_TOP_A, 0, runnerX, feetY - 14f * px, px, solid, paper, mid)
            drawSpriteRot(RidgeSprites.RUN_LEGS[0], 0, runnerX, feetY - 4f * px, px, solid, paper, mid)
        }
        p < 0.50f -> drawSpriteRot(RidgeSprites.RISE, 0, runnerX, feetY - 14f * px, px, solid, paper, mid)
        else -> {
            val rot = if (p >= 0.85f) 1 else (((p - 0.50f) / 0.0875f).toInt() + 1) and 3
            val sp = RidgeSprites.HIT
            val quarter = (rot and 1) == 1
            val dispW = (if (quarter) sp.height else sp.width) * px
            val dispH = (if (quarter) sp.width else sp.height) * px
            drawSpriteRot(sp, rot, floor(centerX - dispW / 2f), feetY - dispH, px, solid, paper, mid)
        }
    }

    // Landing dust: a four-step puff that clears by the end of the entrance.
    if (p >= 0.80f && p < 1f) {
        val stage = (goProgress(p, 0.80f, 1f) * 4f).toInt()
        val reach = (3 + 2 * stage) * px
        val rise = (2 + stage) * px
        drawRect(low, Offset(centerX - reach, groundY - rise), Size(px, px))
        drawRect(low, Offset(centerX + reach, groundY - rise), Size(px, px))
        drawRect(mid, Offset(centerX, groundY - (3 + stage) * px), Size(px, px))
    }

    // Settled: two dizzy stars orbit the fallen runner in four steps.
    if (p >= 1f) {
        val a = (phase * 4f).toInt() and 3
        val b = (a + 2) and 3
        val y = groundY - 14f * px
        drawRect(mid, Offset(centerX + DIZZY_DX[a] * px * 2f, y + DIZZY_DY[a] * px * 2f), Size(px, px))
        drawRect(mid, Offset(centerX + DIZZY_DX[b] * px * 2f, y + DIZZY_DY[b] * px * 2f), Size(px, px))
    }
}

// ---- Tower Stack ----

/** Widths (in art units) of the little tower, bottom to top, and each block's sideways nudge. */
private val TOWER_ART_W = intArrayOf(24, 22, 21, 19, 18, 16)
private val TOWER_ART_DX = intArrayOf(0, 1, -1, 2, 0, -1)
private val TOWER_STAR_X = floatArrayOf(0.12f, 0.22f, 0.78f, 0.88f, 0.34f, 0.66f)
private val TOWER_STAR_Y = floatArrayOf(0.50f, 0.58f, 0.47f, 0.60f, 0.53f, 0.49f)

/**
 * Tower Stack: the tower builds block by block, the next block slides off the
 * top (a sliver of contact for TIPPED, clear air for TOPPLED), falls tumbling in
 * stepped tones, and lands in a four-step dust puff; afterwards dust curls up
 * and stars blink. All movement is in whole art units.
 */
internal fun DrawScope.drawTowerStackGameOverArt(cause: TowerCause?, floors: Int, p: Float, phase: Float) {
    val w = size.width
    val h = size.height
    val solid = PixelDropColors.LcdDark
    val paper = PixelDropColors.LcdGreen
    val mid = solid.copy(alpha = 0.55f)
    val low = solid.copy(alpha = 0.38f)
    val faint = solid.copy(alpha = 0.20f)
    val u = floor(minOf(w * 0.0085f, h * 0.0058f)).coerceAtLeast(2f)
    val groundY = floor(h * 0.675f)
    val cx = floor(w * 0.44f)
    val blockH = 4f * u
    val n = TOWER_ART_W.size

    drawRect(solid, Offset(w * 0.09f, groundY), Size(w * 0.82f, h * 0.008f))

    // Stars blink over the skyline (a few more once the tower was tall).
    val stars = if (floors >= 20) 6 else 4
    for (i in 0 until stars) {
        if (((phase * 6f).toInt() + i) % 3 == 0) continue
        drawRect(faint, Offset(w * TOWER_STAR_X[i], h * TOWER_STAR_Y[i]), Size(u, u))
    }

    // The tower builds upward one whole block at a time.
    val built = (goProgress(p, 0f, 0.35f) * (n + 1)).toInt().coerceAtMost(n)
    for (i in 0 until built) {
        val bw = TOWER_ART_W[i] * u
        val bx = floor(cx - bw / 2f + TOWER_ART_DX[i] * u)
        val by = groundY - (i + 1) * blockH
        blk(solid, bx, by, TOWER_ART_W[i].toFloat(), 4f, u)
        blk(mid, bx + u, by + u, TOWER_ART_W[i] - 2f, 1f, u)
        var wx = 3
        while (wx < TOWER_ART_W[i] - 3) {
            blk(paper, bx + wx * u, by + 2f * u, 2f, 1f, u)
            wx += 5
        }
    }
    if (built < n) return

    // The overshooting block: slides sideways off the top, then falls.
    val topY = groundY - n * blockH
    val bw = 16f * u
    val slideP = easeOutCubic(goProgress(p, 0.30f, 0.55f))
    val reach = if (cause == TowerCause.Tipped) 13f else 21f
    val slide = floor(slideP * reach) * u
    val startX = floor(cx - bw / 2f - 1f * u)
    val fallP = goProgress(p, 0.55f, 0.85f)
    val landed = p >= 0.85f
    val hoverY = topY - blockH - 2f * u
    val fallDist = groundY - blockH - hoverY
    val drop = floor(fallP * fallP * fallDist / u) * u
    val bx = startX + slide + floor(fallP * 5f) * u
    val by = hoverY + drop
    val tone = if (landed) low else if (fallP > 0.7f) mid else solid
    if (landed) {
        // Lying flat on the ground, tilted one unit.
        blk(tone, bx, groundY - 4f * u, 16f, 4f, u)
        blk(paper, bx + 2f * u, groundY - 3f * u, 2f, 1f, u)
        blk(paper, bx + 8f * u, groundY - 3f * u, 2f, 1f, u)
    } else if (fallP <= 0f) {
        blk(solid, bx, by, 16f, 4f, u)
        blk(paper, bx + 2f * u, by + 2f * u, 2f, 1f, u)
    } else {
        // Tumbling: quarter turns swap the block's width and height.
        val quarter = ((fallP * 5f).toInt() and 1) == 1
        if (quarter) blk(tone, bx + 6f * u, by - 6f * u, 4f, 16f, u) else blk(tone, bx, by, 16f, 4f, u)
    }

    // Landing dust: a four-step puff on the ground, then curls of dust from the rubble.
    val landX = startX + slide + 5f * u + 8f * u
    if (p >= 0.80f && p < 1f) {
        val stage = (goProgress(p, 0.80f, 1f) * 4f).toInt()
        val reachD = (4 + 2 * stage) * u
        val rise = (2 + stage) * u
        drawRect(low, Offset(landX - reachD, groundY - rise), Size(u, u))
        drawRect(low, Offset(landX + reachD, groundY - rise), Size(u, u))
        drawRect(mid, Offset(landX, groundY - (3 + stage) * u), Size(u, u))
    } else if (p >= 1f) {
        for (i in 0 until 3) {
            val t = (phase + i / 3f) % 1f
            val step = (t * 6f).toInt()
            val jitter = if (step % 2 == 0) i - 1 else 0
            drawRect(if (t < 0.5f) mid else faint, Offset(landX + (jitter * 2f + (i - 1) * 3f) * u, groundY - (3 + step) * u), Size(u, u))
        }
    }
}
