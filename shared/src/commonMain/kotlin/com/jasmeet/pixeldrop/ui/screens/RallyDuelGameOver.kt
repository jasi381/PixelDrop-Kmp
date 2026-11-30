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
import androidx.compose.ui.graphics.drawscope.DrawScope
import com.jasmeet.pixeldrop.rallyduel.BossKind
import com.jasmeet.pixeldrop.rallyduel.OpponentSpec
import com.jasmeet.pixeldrop.rallyduel.RD_MOOD_NEUTRAL
import com.jasmeet.pixeldrop.rallyduel.RD_MOOD_SMIRK
import com.jasmeet.pixeldrop.rallyduel.RallyDuelState
import com.jasmeet.pixeldrop.ui.theme.PixelDropColors
import kotlin.math.floor

/**
 * Headline by cause. Bosses name themselves ("BEATEN BY" / name), a smash-heavy bot
 * OUTGUNNED you, a fast one OUTSPUN you, anyone else just beat you.
 */
internal fun rallyDuelHeadline(opp: OpponentSpec): GameOverHeadline = when {
    opp.boss != BossKind.None -> GameOverHeadline("BEATEN BY", opp.name, opp.title)
    opp.smashPct >= 25 -> GameOverHeadline("OUTGUNNED", null, "${opp.name} HIT YOU WITH SMASHES")
    opp.speed >= 145f -> GameOverHeadline("OUTSPUN", null, "${opp.name} WAS TOO QUICK")
    else -> GameOverHeadline("BEATEN BY", opp.name, opp.title)
}

/** Headline of a run finished from the LADDER CLEARED screen: a win, not a defeat. */
internal fun rallyDuelWinHeadline(): GameOverHeadline = GameOverHeadline("LADDER CLEARED", "CHAMPION", "YOU BEAT ZENITH")

/**
 * Win art: the crown rises over the court floor and sparkles blink around it. Whole art units only.
 */
internal fun DrawScope.drawRallyDuelWinArt(p: Float, phase: Float) {
    val w = size.width
    val h = size.height
    val solid = PixelDropColors.LcdDark
    val mid = solid.copy(alpha = 0.55f)
    val faint = solid.copy(alpha = 0.20f)
    val u = floor(h * 0.0115f).coerceAtLeast(2f)
    val groundY = floor(h * 0.675f)
    drawRect(solid, Offset(w * 0.09f, groundY), Size(w * 0.82f, h * 0.008f))
    val sp = RallySprites.CROWN
    val unit = u * 2.5f
    val rise = easeOutCubic(goProgress(p, 0.1f, 0.7f))
    val cx = floor((w - sp.width * unit) / 2f)
    val top = floor(groundY - 6f * u - sp.height * unit * rise - 2f * u)
    val rows = (rise * sp.height).toInt().coerceIn(1, sp.height)
    for (row in 0 until rows) {
        val cs = sp.cells[row]
        var c = 0
        while (c < sp.width) {
            if (cs[c] == '.') { c++; continue }
            var e = c + 1
            while (e < sp.width && cs[e] != '.') e++
            drawRect(if (row == 0) mid else solid, Offset(cx + c * unit, top + row * unit), Size((e - c) * unit, unit))
            c = e
        }
    }
    if (p >= 1f) {
        for (i in 0 until 6) {
            val t = (phase + i / 6f) % 1f
            val sx = floor(w * (0.16f + 0.136f * i))
            val sy = floor(top - u * (1f + (i % 3) * 3f) - t * 2f * u)
            drawRect(if (t < 0.5f) mid else faint, Offset(sx, sy), Size(u, u))
        }
    }
}

/**
 * Game-over LCD: the ball rolls past your paddle into the goal while the opponent
 * portrait celebrates. Everything moves in whole art units.
 */
internal fun DrawScope.drawRallyDuelGameOverArt(rank: Int, p: Float, phase: Float) {
    val w = size.width
    val h = size.height
    val solid = PixelDropColors.LcdDark
    val paper = PixelDropColors.LcdGreenBright
    val mid = solid.copy(alpha = 0.55f)
    val low = solid.copy(alpha = 0.38f)
    val faint = solid.copy(alpha = 0.20f)
    val u = floor(h * 0.0115f).coerceAtLeast(2f)
    val groundY = floor(h * 0.675f)
    val midY = floor(h * 0.57f)

    // Court floor and the dashed goal line on the left.
    drawRect(solid, Offset(w * 0.09f, groundY), Size(w * 0.82f, h * 0.008f))
    val goalX = floor(w * 0.10f)
    var gy = midY - 11f * u
    while (gy < midY + 9f * u) {
        drawRect(low, Offset(goalX, gy), Size(u, u * 2f))
        gy += u * 4f
    }
    // Your paddle stands high; the ball goes under it.
    val padX = floor(w * 0.24f)
    drawRect(solid, Offset(padX, midY - 12f * u), Size(2f * u, 9f * u))
    drawRect(mid, Offset(padX + u, midY - 11f * u), Size(u, 7f * u))

    // Ball rolls left past the paddle in whole-unit steps, trailing three stepped tones.
    val roll = easeOutCubic(goProgress(p, 0.05f, 0.65f))
    val startX = floor(w * 0.58f)
    val endX = goalX + 2f * u
    val bx = floor((startX + (endX - startX) * roll) / u) * u
    val by = midY + u
    for (i in 3 downTo 1) {
        val tx = bx + i * 3f * u
        if (tx < startX + u) drawRect(if (i == 1) mid else if (i == 2) low else faint, Offset(tx, by + u / 2f), Size(2f * u, u))
    }
    drawRect(solid, Offset(bx, by), Size(3f * u, 3f * u))
    // A four-step puff when it crosses the line.
    if (p >= 0.65f && p < 1f) {
        val stage = (goProgress(p, 0.65f, 1f) * 4f).toInt()
        val reach = (2 + 2 * stage) * u
        drawRect(mid, Offset(goalX - u, by - reach), Size(u, u))
        drawRect(mid, Offset(goalX - u, by + reach), Size(u, u))
        drawRect(low, Offset(goalX + reach, by + u), Size(u, u))
    }

    // Opponent portrait pops in on the right, then celebrates: bobbing and switching smirk frames.
    val show = goProgress(p, 0.30f, 0.55f)
    if (show > 0f) {
        val px = floor(w * 0.74f)
        val rows = (show * 16f).toInt().coerceIn(1, 16)
        val celebrating = p >= 1f
        val mood = if (celebrating && (phase * 4f).toInt() % 2 == 0) RD_MOOD_SMIRK else RD_MOOD_NEUTRAL
        val bob = if (celebrating && (phase * 4f).toInt() % 2 == 1) u else 0f
        val sp = RallySprites.portrait(rank, mood)
        val top = groundY - 17f * u - bob
        for (row in 0 until minOf(rows, sp.height)) {
            val cs = sp.cells[row]
            var c = 0
            while (c < sp.width) {
                val ch = cs[c]
                if (ch == '.') { c++; continue }
                var e = c + 1
                while (e < sp.width && cs[e] == ch) e++
                drawRect(
                    if (ch == 'o') paper else if (ch == '+') mid else solid,
                    Offset(px + c * u, top + row * u), Size((e - c) * u, u),
                )
                c = e
            }
        }
        if (celebrating) {
            // Confetti ticks over the head.
            for (i in 0 until 4) {
                val t = (phase + i / 4f) % 1f
                drawRect(if (t < 0.5f) mid else faint, Offset(px + (2f + i * 4f) * u, top - (1f + t * 4f) * u), Size(u, u))
            }
        }
    }
}

/**
 * Game-over LCD for RALLY DUEL: cause headline by opponent, staggered entrance
 * with a score count-up, the rolling-ball motif, and the shared NEW BEST banner.
 * Stats: SCORE, RANK, BEST RALLY, MATCH WINS.
 */
@Composable
fun RallyDuelGameOverScreen(
    state: RallyDuelState,
    modifier: Modifier = Modifier,
    highScore: Int = 0,
    isNewHighScore: Boolean = false,
) {
    val highScoreReveal = rememberHighScoreReveal(isNewHighScore, GameOverTimeline.BEST_DELAY_MS)
    val clock = rememberGameOverClock()
    val headline = remember(state.opp, state.runWon) {
        if (state.runWon) rallyDuelWinHeadline() else rallyDuelHeadline(state.opp)
    }
    val bestText = remember(highScore) { "BEST " + retroPad(highScore, 6) }
    val transition = rememberInfiniteTransition(label = "rally-gameover-blink")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1100, easing = LinearEasing)),
        label = "blink",
    )
    Canvas(modifier.fillMaxSize()) {
        val ms = clock.value
        drawGameOverHeader(
            if (state.runWon) "RALLY DUEL / CHAMPION" else "RALLY DUEL / FINAL RUN", headline.top, headline.bottom, headline.detail,
            reveal = GameOverTimeline.headline(ms), detailReveal = GameOverTimeline.detail(ms),
        )
        if (state.runWon) drawRallyDuelWinArt(GameOverTimeline.art(ms), phase)
        else drawRallyDuelGameOverArt(state.opp.rank, GameOverTimeline.art(ms), phase)
        drawHighScoreRecord(bestText, GameOverTimeline.record(ms))
        if (isNewHighScore && highScoreReveal > 0f) drawNewHighScoreCelebration(highScoreReveal)
        drawGameOverStatInt(0, 4, "SCORE", countUp(state.score, GameOverTimeline.scoreCount(ms)), 6, GameOverTimeline.stat(ms, 0))
        drawGameOverStatInt(1, 4, "RANK", state.bestRank, 1, GameOverTimeline.stat(ms, 1))
        drawGameOverStatInt(2, 4, "BEST RALLY", state.bestRally, 2, GameOverTimeline.stat(ms, 2))
        drawGameOverStatInt(3, 4, "MATCH WINS", state.matchWins, 2, GameOverTimeline.stat(ms, 3))
        drawGameOverActions("A RUN AGAIN", phase < 0.62f, GameOverTimeline.actions(ms))
    }
}
