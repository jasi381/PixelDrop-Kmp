package com.jasmeet.pixeldrop.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import com.jasmeet.pixeldrop.ridgerunner.ObstacleKind
import com.jasmeet.pixeldrop.ui.components.GLYPH_ADVANCE
import com.jasmeet.pixeldrop.ui.components.drawPixelInt
import com.jasmeet.pixeldrop.ui.components.drawPixelText
import com.jasmeet.pixeldrop.ui.components.drawPixelTextCentered
import com.jasmeet.pixeldrop.ui.components.pixelIntDigits
import com.jasmeet.pixeldrop.ui.components.pixelTextCellWidth
import com.jasmeet.pixeldrop.ui.theme.PixelDropColors
import kotlin.math.floor

private val BrickPulsePoints = floatArrayOf(0.09f, 0.29f, 0.34f, 0.38f, 0.42f, 0.47f, 0.55f, 0.67f, 0.72f, 0.76f, 0.80f, 0.91f)
private val BrickPulseLevels = floatArrayOf(0f, 0f, -0.045f, 0.055f, -0.025f, 0f, 0f, 0f, -0.03f, 0.045f, 0f, 0f)

private fun fittedPixel(text: String, preferred: Float, maxWidth: Float): Float =
    minOf(preferred, maxWidth / pixelTextCellWidth(text).coerceAtLeast(1))

/** One-shot LCD reveal progress for a newly beaten record. */
@Composable
internal fun rememberHighScoreReveal(isNewHighScore: Boolean, delayMs: Int = 0): Float {
    val progress = remember { Animatable(if (isNewHighScore) 0f else 1f) }
    LaunchedEffect(isNewHighScore) {
        if (isNewHighScore) {
            progress.snapTo(0f)
            progress.animateTo(1f, tween(1050, delayMillis = delayMs))
        } else {
            progress.snapTo(1f)
        }
    }
    return progress.value
}

private fun DrawScope.drawPixelOutline(color: Color, topLeft: Offset, size: Size, thickness: Float) {
    drawRect(color, topLeft, Size(size.width, thickness))
    drawRect(color, Offset(topLeft.x, topLeft.y + size.height - thickness), Size(size.width, thickness))
    drawRect(color, topLeft, Size(thickness, size.height))
    drawRect(color, Offset(topLeft.x + size.width - thickness, topLeft.y), Size(thickness, size.height))
}

private fun DrawScope.drawPixelRing(center: Offset, radius: Float, thickness: Float, color: Color) {
    drawCircle(color, radius, center)
    drawCircle(PixelDropColors.LcdGreen, radius - thickness, center)
}

/** Shared, procedural game-over layout. No bitmap or image resources are used. */
internal fun DrawScope.drawGameOverHeader(
    game: String,
    headlineTop: String,
    headlineBottom: String? = null,
    detail: String,
    /** Dot-dissolve reveal of the label and headline; 1 = fully drawn (siblings never animate it). */
    reveal: Float = 1f,
    detailReveal: Float = reveal,
) {
    val w = size.width
    val h = size.height
    val ink = PixelDropColors.LcdDark
    val left = w * 0.09f
    val textWidth = w * 0.82f
    drawCornerMarks()
    drawPixelText(game, Offset(left, h * 0.07f), fittedPixel(game, w / 145f, textWidth), ink.copy(alpha = 0.72f), reveal)
    drawPixelText(headlineTop, Offset(left, h * 0.15f), fittedPixel(headlineTop, w / 78f, textWidth), ink, reveal)
    if (headlineBottom != null) {
        drawPixelText(headlineBottom, Offset(left, h * 0.265f), fittedPixel(headlineBottom, w / 78f, textWidth), ink, reveal)
    }
    val detailY = if (headlineBottom == null) h * 0.34f else h * 0.385f
    drawPixelText(detail, Offset(left, detailY), fittedPixel(detail, w / 145f, textWidth), ink.copy(alpha = 0.82f), detailReveal)
}

internal fun DrawScope.drawGameOverStat(
    column: Int,
    columns: Int,
    label: String,
    value: String,
    reveal: Float = 1f,
) {
    if (reveal <= 0f) return
    val w = size.width
    val h = size.height
    val left = w * 0.09f
    val right = w * 0.91f
    val gap = w * 0.025f
    val width = (right - left - gap * (columns - 1)) / columns
    val x = left + column * (width + gap)
    val y = h * 0.70f
    val ink = PixelDropColors.LcdDark
    drawRect(ink, Offset(x, y), Size(width, h * 0.006f))
    drawPixelText(label, Offset(x, y + h * 0.024f), fittedPixel(label, w / 180f, width), ink.copy(alpha = 0.78f), reveal)
    val valuePreferred = if (columns >= 4) w / 150f else w / 125f
    drawPixelText(value, Offset(x, y + h * 0.075f), fittedPixel(value, valuePreferred, width), ink, reveal)
}

/**
 * Same cell as [drawGameOverStat] for a number that counts up: digits are drawn
 * straight from the Int (no String.format per frame).
 */
internal fun DrawScope.drawGameOverStatInt(
    column: Int,
    columns: Int,
    label: String,
    value: Int,
    minDigits: Int,
    reveal: Float = 1f,
) {
    if (reveal <= 0f) return
    val w = size.width
    val h = size.height
    val left = w * 0.09f
    val right = w * 0.91f
    val gap = w * 0.025f
    val width = (right - left - gap * (columns - 1)) / columns
    val x = left + column * (width + gap)
    val y = h * 0.70f
    val ink = PixelDropColors.LcdDark
    drawRect(ink, Offset(x, y), Size(width, h * 0.006f))
    drawPixelText(label, Offset(x, y + h * 0.024f), fittedPixel(label, w / 180f, width), ink.copy(alpha = 0.78f), reveal)
    val valuePreferred = if (columns >= 4) w / 150f else w / 125f
    val cells = (pixelIntDigits(value, minDigits) * GLYPH_ADVANCE - 1).coerceAtLeast(1)
    drawPixelInt(value, minDigits, x, y + h * 0.075f, minOf(valuePreferred, width / cells), ink)
}

/** [reveal]: 0 hidden, below 1 outlines only (the buttons "power up"), 1 full. */
internal fun DrawScope.drawGameOverActions(primaryLabel: String, blinkOn: Boolean, reveal: Float = 1f) {
    if (reveal <= 0f) return
    val w = size.width
    val h = size.height
    val ink = PixelDropColors.LcdDark
    val screen = PixelDropColors.LcdGreen
    val left = w * 0.09f
    val gap = w * 0.025f
    val y = h * 0.885f
    val buttonH = h * 0.085f
    val primaryW = w * 0.53f
    val secondaryX = left + primaryW + gap
    val secondaryW = w * 0.82f - primaryW - gap

    if (reveal < 1f) {
        drawPixelOutline(ink.copy(alpha = 0.45f), Offset(left, y), Size(primaryW, buttonH), w * 0.006f)
        drawPixelOutline(ink.copy(alpha = 0.45f), Offset(secondaryX, y), Size(secondaryW, buttonH), w * 0.006f)
        return
    }
    if (blinkOn) {
        drawRect(ink, Offset(left, y), Size(primaryW, buttonH))
        drawPixelTextCentered(primaryLabel, left + primaryW / 2f, y + buttonH * 0.32f, fittedPixel(primaryLabel, w / 150f, primaryW * 0.9f), screen)
    } else {
        drawPixelOutline(ink, Offset(left, y), Size(primaryW, buttonH), w * 0.006f)
        drawPixelTextCentered(primaryLabel, left + primaryW / 2f, y + buttonH * 0.32f, fittedPixel(primaryLabel, w / 150f, primaryW * 0.9f), ink)
    }
    drawPixelOutline(ink, Offset(secondaryX, y), Size(secondaryW, buttonH), w * 0.006f)
    drawPixelTextCentered("B GAMES", secondaryX + secondaryW / 2f, y + buttonH * 0.32f, fittedPixel("B GAMES", w / 155f, secondaryW * 0.86f), ink)
}

/** Persistent record readout shown on every game-over screen. */
internal fun DrawScope.drawHighScoreRecord(bestLabel: String, reveal: Float = 1f) {
    if (reveal <= 0f) return
    val w = size.width
    val h = size.height
    val ink = PixelDropColors.LcdDark.copy(alpha = 0.78f)
    drawPixelText(
        text = bestLabel,
        topLeft = Offset(w * 0.09f, h * 0.842f),
        pixel = fittedPixel(bestLabel, w / 220f, w * 0.40f),
        color = ink,
        reveal = reveal,
    )
}

/** Pixel wipe + record marquee; remains visible after the entrance completes. */
internal fun DrawScope.drawNewHighScoreCelebration(progress: Float) {
    val w = size.width
    val h = size.height
    val ink = PixelDropColors.LcdDark
    val screen = PixelDropColors.LcdGreen
    val left = w * 0.17f
    val top = h * 0.435f
    val bannerW = w * 0.66f
    val bannerH = h * 0.082f
    val wipe = (progress / 0.30f).coerceIn(0f, 1f)
    val textReveal = ((progress - 0.28f) / 0.50f).coerceIn(0f, 1f)

    drawRect(screen, Offset(left - w * 0.02f, top - h * 0.012f), Size(bannerW + w * 0.04f, bannerH + h * 0.024f))
    drawRect(ink, Offset(left, top), Size(bannerW * wipe, bannerH))
    if (textReveal > 0f) {
        drawPixelTextCentered(
            text = "NEW HIGH SCORE",
            centerX = w / 2f,
            top = top + bannerH * 0.30f,
            pixel = fittedPixel("NEW HIGH SCORE", w / 150f, bannerW * 0.88f),
            color = screen,
            reveal = textReveal,
        )
    }
    val sparks = (progress * 16f).toInt().coerceAtMost(16)
    val cell = w * 0.009f
    for (i in 0 until sparks) {
        val side = if (i % 2 == 0) -1f else 1f
        val x = w / 2f + side * (bannerW * 0.38f + (i % 4) * cell * 1.8f)
        val y = top + bannerH * ((i * 7 % 10) / 10f)
        drawRect(ink, Offset(x, y), Size(cell, cell))
    }
}

internal fun DrawScope.drawStackedOutArt(seed: Int) {
    val w = size.width
    val h = size.height
    val ink = PixelDropColors.LcdDark
    val cell = w * 0.061f
    val gap = w * 0.007f
    val baseY = h * 0.665f
    for (column in 0 until 11) {
        val height = 1 + ((column * 7 + seed * 3) % 3)
        for (row in 0 until height) {
            val x = w * 0.09f + column * (cell + gap)
            val y = baseY - (row + 1) * (cell + gap)
            drawRect(ink, Offset(x, y), Size(cell, cell))
            drawRect(PixelDropColors.LcdGreen, Offset(x + gap, y + gap), Size(cell - gap * 2f, cell - gap * 2f))
        }
    }
}

internal fun DrawScope.drawBrokenTrailArt() {
    val w = size.width
    val h = size.height
    val ink = PixelDropColors.LcdDark.copy(alpha = 0.55f)
    val step = w * 0.052f
    var x = w * 0.10f
    var y = h * 0.58f
    for (i in 0 until 11) {
        drawRect(ink, Offset(x, y), Size(step * 0.72f, step * 0.72f))
        if (i < 4) x += step else if (i < 6) y -= step else x += step
    }
    val crossX = x + step * 0.2f
    val crossY = y + step * 0.2f
    drawLine(PixelDropColors.LcdDark, Offset(crossX - step, crossY - step), Offset(crossX + step, crossY + step), w * 0.012f)
    drawLine(PixelDropColors.LcdDark, Offset(crossX + step, crossY - step), Offset(crossX - step, crossY + step), w * 0.012f)
}

internal fun DrawScope.drawBrickPulseArt() {
    val w = size.width
    val h = size.height
    val ink = PixelDropColors.LcdDark
    val left = w * 0.09f
    val top = h * 0.46f
    val gap = w * 0.009f
    val brickW = w * 0.105f
    val brickH = h * 0.045f
    for (row in 0 until 3) {
        for (column in 0 until 7) {
            val x = left + column * (brickW + gap)
            val y = top + row * (brickH + gap)
            if (row == 0 && column == 3) {
                drawRect(ink, Offset(x + gap, y + gap), Size(brickW - gap, brickH - gap))
                drawRect(ink, Offset(x - gap * 1.5f, y + brickH), Size(gap, gap))
            } else {
                drawPixelOutline(ink, Offset(x, y), Size(brickW, brickH), w * 0.006f)
            }
        }
    }
    val pulseY = h * 0.64f
    for (i in 0 until BrickPulsePoints.lastIndex) {
        drawLine(ink, Offset(w * BrickPulsePoints[i], pulseY + h * BrickPulseLevels[i]), Offset(w * BrickPulsePoints[i + 1], pulseY + h * BrickPulseLevels[i + 1]), w * 0.007f)
    }
    val ball = Offset(w * 0.70f, h * 0.67f)
    drawLine(ink.copy(alpha = 0.65f), Offset(w * 0.59f, h * 0.625f), ball, w * 0.006f)
    drawCircle(ink, w * 0.016f, ball)
    drawRect(ink, Offset(w * 0.39f, h * 0.67f), Size(w * 0.22f, h * 0.015f))
}

internal fun DrawScope.drawOrbitLostArt() {
    val w = size.width
    val h = size.height
    val ink = PixelDropColors.LcdDark.copy(alpha = 0.42f)
    val center = Offset(w * 0.70f, h * 0.57f)
    val radius = w * 0.11f
    drawPixelRing(center, radius, w * 0.007f, ink)
    drawPixelRing(center, radius * 0.58f, w * 0.006f, ink)
    drawLine(ink, Offset(center.x - radius, center.y), Offset(center.x + radius, center.y), w * 0.005f)
    drawLine(ink, Offset(center.x, center.y - radius), Offset(center.x, center.y + radius), w * 0.005f)
    val ship = Offset(center.x - radius * 0.35f, center.y + radius * 0.18f)
    val solid = PixelDropColors.LcdDark
    drawRect(solid, Offset(ship.x - w * 0.012f, ship.y - h * 0.032f), Size(w * 0.024f, h * 0.055f))
    drawRect(solid, Offset(ship.x - w * 0.026f, ship.y), Size(w * 0.052f, h * 0.018f))
    drawLine(solid, Offset(ship.x + w * 0.05f, ship.y - h * 0.05f), Offset(ship.x + w * 0.09f, ship.y - h * 0.09f), w * 0.009f)
    drawLine(solid, Offset(ship.x + w * 0.09f, ship.y - h * 0.05f), Offset(ship.x + w * 0.05f, ship.y - h * 0.09f), w * 0.009f)
}

internal fun DrawScope.drawMeteorImpactArt() {
    val w = size.width
    val h = size.height
    val ink = PixelDropColors.LcdDark.copy(alpha = 0.48f)
    val center = Offset(w * 0.70f, h * 0.57f)
    drawPixelRing(center, w * 0.11f, w * 0.014f, ink)
    drawPixelRing(Offset(center.x - w * 0.015f, center.y + h * 0.008f), w * 0.042f, w * 0.009f, ink)
    for (i in 0 until 8) {
        val horizontal = i % 2 == 0
        val signX = if (i == 0 || i == 1 || i == 7) 1f else -1f
        val signY = if (i < 4) -1f else 1f
        val dx = if (horizontal) w * 0.18f else w * 0.12f
        val dy = if (horizontal) h * 0.075f else h * 0.12f
        drawLine(ink, Offset(center.x + signX * w * 0.11f, center.y + signY * h * 0.055f), Offset(center.x + signX * dx, center.y + signY * dy), w * 0.007f)
    }
}

internal fun DrawScope.drawRacerWreckArt() {
    val w = size.width
    val h = size.height
    val ink = PixelDropColors.LcdDark.copy(alpha = 0.42f)
    val top = h * 0.46f
    val bottom = h * 0.675f
    drawLine(ink, Offset(w * 0.44f, top), Offset(w * 0.27f, bottom), w * 0.009f)
    drawLine(ink, Offset(w * 0.56f, top), Offset(w * 0.73f, bottom), w * 0.009f)
    for (i in 0 until 4) {
        val y1 = top + (bottom - top) * (i / 4f)
        val y2 = top + (bottom - top) * ((i + 0.48f) / 4f)
        drawLine(ink, Offset(w * 0.50f, y1), Offset(w * 0.50f, y2), w * 0.006f)
    }
    val solid = PixelDropColors.LcdDark
    val car = Offset(w * 0.63f, h * 0.55f)
    drawRect(solid, Offset(car.x - w * 0.025f, car.y - h * 0.045f), Size(w * 0.05f, h * 0.09f))
    drawRect(PixelDropColors.LcdGreen, Offset(car.x - w * 0.012f, car.y - h * 0.024f), Size(w * 0.024f, h * 0.025f))
    drawLine(solid, Offset(car.x - w * 0.06f, car.y - h * 0.055f), Offset(car.x - w * 0.035f, car.y - h * 0.025f), w * 0.008f)
    drawLine(solid, Offset(car.x + w * 0.055f, car.y + h * 0.045f), Offset(car.x + w * 0.08f, car.y + h * 0.065f), w * 0.008f)
}

