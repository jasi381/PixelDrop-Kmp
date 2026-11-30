package com.jasmeet.pixeldrop.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import kotlin.math.floor

/*
 * Motion helpers for the game-over entrance. The maths is pure (JVM-tested); the
 * only Compose piece is the single clock every element derives its progress from.
 */

/** 0..1 progress of [v] through [from, to], clamped. */
internal fun goProgress(v: Float, from: Float, to: Float): Float =
    if (to <= from) (if (v >= to) 1f else 0f) else ((v - from) / (to - from)).coerceIn(0f, 1f)

/** Quantises [p] to [steps] discrete levels (0, 1/n, ... 1): pixel-step reveals, not fades. */
internal fun stepped(p: Float, steps: Int): Float =
    if (p >= 1f) 1f else if (p <= 0f) 0f else floor(p * steps) / steps

/** Ease-out: fast start, settles without overshoot. */
internal fun easeOutCubic(p: Float): Float {
    val q = 1f - p.coerceIn(0f, 1f)
    return 1f - q * q * q
}

/** Score shown at progress [p]; lands exactly on [target] and never overshoots it. */
internal fun countUp(target: Int, p: Float): Int =
    if (target <= 0) 0 else if (p >= 1f) target else (target * easeOutCubic(p)).toInt().coerceIn(0, target)

/** Staggered entrance schedule in ms; everything is settled by [TOTAL_MS]. */
internal object GameOverTimeline {
    const val TOTAL_MS = 900f
    /** Delay before the shared NEW BEST banner starts so it lands on a settled screen. */
    const val BEST_DELAY_MS = 450

    fun headline(ms: Float) = stepped(goProgress(ms, 0f, 260f), 5)
    fun detail(ms: Float) = stepped(goProgress(ms, 140f, 380f), 5)
    /** Raw 0..1 for the per-game art, which steps its own pieces. */
    fun art(ms: Float) = goProgress(ms, 200f, 800f)
    fun stat(ms: Float, index: Int) = stepped(goProgress(ms, 300f + 70f * index, 500f + 70f * index), 4)
    fun scoreCount(ms: Float) = goProgress(ms, 300f, 800f)
    fun record(ms: Float) = stepped(goProgress(ms, 520f, 720f), 4)
    /** 0 hidden, 0.5 outlines only, 1 full. */
    fun actions(ms: Float) = stepped(goProgress(ms, 620f, TOTAL_MS), 2)
}

/** True when the platform asks for reduced motion (shared with the console shell). */
@Composable
internal fun rememberReducedMotion(): Boolean = com.jasmeet.pixeldrop.ui.theme.rememberReducedMotion()

/** Elapsed entrance time in ms, 0..[GameOverTimeline.TOTAL_MS]; jumps to the end for reduced motion. */
@Composable
internal fun rememberGameOverClock(): State<Float> {
    val reduced = rememberReducedMotion()
    val clock = remember { Animatable(if (reduced) GameOverTimeline.TOTAL_MS else 0f) }
    LaunchedEffect(reduced) {
        if (reduced) {
            clock.snapTo(GameOverTimeline.TOTAL_MS)
        } else {
            clock.animateTo(
                GameOverTimeline.TOTAL_MS,
                tween(GameOverTimeline.TOTAL_MS.toInt(), easing = LinearEasing),
            )
        }
    }
    return clock.asState()
}
