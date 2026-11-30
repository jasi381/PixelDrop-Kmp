package com.jasmeet.pixeldrop.rallyduel

import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.random.Random

/** Shared helpers for the RALLY DUEL tests. */
internal fun rdEngine(random: (Int) -> Int = { 0 }) = RallyDuelEngine(random)

internal fun RallyDuelEngine.run(totalMs: Long, stepMs: Long = 10L) {
    repeat((totalMs / stepMs).toInt()) { tick(stepMs) }
}

/** Puts the engine in Play for [matchNo] with the given balls (default none). */
internal fun playEngine(
    random: (Int) -> Int = { 0 },
    matchNo: Int = 1,
    playerPts: Int = 0,
    botPts: Int = 0,
    balls: List<RallyBall> = emptyList(),
    playerY: Float = 88f,
    botY: Float = 88f,
    rally: Int = 0,
    windBanked: Int = 0,
): RallyDuelEngine {
    val e = RallyDuelEngine(random)
    e.forceForTest(matchNo = matchNo, playerPts = playerPts, botPts = botPts)
    e.forceForTest(stage = RallyStage.Play, sinceLaunchMs = 0L, balls = balls, playerY = playerY, botY = botY, puSpawnMs = 1_000_000L, rally = rally, windBanked = windBanked)
    return e
}

/** A ball heading to the player's paddle. */
internal fun toPlayer(x: Float, y: Float, speed: Float, vy: Float = 0f, id: Int = 1, touch: Int = RD_BOT) =
    RallyBall(id, x, y, -kotlin.math.sqrt(speed * speed - vy * vy), vy, lastTouch = touch)

/** A ball heading to the bot's paddle. */
internal fun toBot(x: Float, y: Float, speed: Float, vy: Float = 0f, id: Int = 1, touch: Int = RD_PLAYER) =
    RallyBall(id, x, y, kotlin.math.sqrt(speed * speed - vy * vy), vy, lastTouch = touch)

/** Ticks until [cond] or [limitMs]; returns true when the condition held. */
internal fun RallyDuelEngine.until(limitMs: Long = 3_000L, stepMs: Long = 4L, cond: (RallyDuelState) -> Boolean): Boolean {
    var t = 0L
    while (t < limitMs) {
        if (cond(state)) return true
        tick(stepMs)
        t += stepMs
    }
    return cond(state)
}

internal fun RallyBall.angleDeg(): Float = Math.toDegrees(atan2(vy.toDouble(), kotlin.math.abs(vx).toDouble())).toFloat()

internal fun RallyBall.speedOf(): Float = hypot(vx, vy)

/** Deterministic Random-backed injector. */
internal fun seeded(seed: Int): (Int) -> Int {
    val r = Random(seed)
    return { r.nextInt(it) }
}
