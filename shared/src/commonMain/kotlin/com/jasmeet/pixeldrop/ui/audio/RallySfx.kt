package com.jasmeet.pixeldrop.ui.audio

import com.jasmeet.pixeldrop.rallyduel.RallyDuelPhase
import com.jasmeet.pixeldrop.rallyduel.RallyDuelState
import com.jasmeet.pixeldrop.rallyduel.RallyStage

/** One bit per RALLY DUEL clip. */
object RallySfx {
    const val HIT = 1 shl 0
    const val HIT_BOT = 1 shl 1
    const val WALL = 1 shl 2
    const val SMASH = 1 shl 3
    const val CURVE = 1 shl 4
    const val READY = 1 shl 5
    const val GO = 1 shl 6
    const val POINT_WIN = 1 shl 7
    const val POINT_LOSE = 1 shl 8
    const val MATCH_WIN = 1 shl 9
    const val POWERUP = 1 shl 10
    const val MILESTONE = 1 shl 11
    const val SECOND_WIND = 1 shl 12
    const val INTRO = 1 shl 13
    const val BOSS_WARNING = 1 shl 14
    const val BOSS_BREAK = 1 shl 15
    const val BOSS_PHASE = 1 shl 16
    const val BOSS_DEFEAT = 1 shl 17
    const val VICTORY = 1 shl 18
}

/**
 * Which clips the step [prev] -> [cur] earns; empty unless both snapshots are
 * Running (nothing on pause or game over, nothing for rejected input because only
 * accepted events move the engine's counters). One clip per event: a smash that
 * connects replaces the plain hit sound, a curve likewise; a boss break replaces the
 * bot's return tick and a boss defeat replaces the match-win fanfare. The serve
 * countdown fires READY twice and then GO, only during the countdown.
 */
fun rallySfxMask(prev: RallyDuelState, cur: RallyDuelState): Int {
    if (prev.phase != RallyDuelPhase.Running || cur.phase != RallyDuelPhase.Running) return 0
    var m = 0
    if (cur.smashHits > prev.smashHits) m = m or RallySfx.SMASH
    else if (cur.curveHits > prev.curveHits) m = m or RallySfx.CURVE
    else if (cur.hitsPlayer > prev.hitsPlayer) m = m or RallySfx.HIT
    if (cur.hitsBot > prev.hitsBot) m = m or RallySfx.HIT_BOT
    if (cur.wallBounces > prev.wallBounces) m = m or RallySfx.WALL
    if (cur.serveTicks > prev.serveTicks && cur.stage == RallyStage.Serve) {
        m = m or if (cur.serveStep >= 3) RallySfx.GO else RallySfx.READY
    }
    if (cur.pointsWon > prev.pointsWon) m = m or RallySfx.POINT_WIN
    if (cur.pointsLost > prev.pointsLost) m = m or RallySfx.POINT_LOSE
    if (cur.matchesWonCount > prev.matchesWonCount) {
        m = m or if (cur.bossDefeats > prev.bossDefeats) RallySfx.BOSS_DEFEAT else RallySfx.MATCH_WIN
    }
    if (cur.powerUpsGained > prev.powerUpsGained) m = m or RallySfx.POWERUP
    if (cur.milestones > prev.milestones) m = m or RallySfx.MILESTONE
    if (cur.secondWindsUsed > prev.secondWindsUsed) m = m or RallySfx.SECOND_WIND
    if (cur.introsShown > prev.introsShown) m = m or RallySfx.INTRO
    if (cur.bossWarnings > prev.bossWarnings) m = m or RallySfx.BOSS_WARNING
    if (cur.weakBreaks > prev.weakBreaks || cur.coreHits > prev.coreHits) {
        m = (m and RallySfx.HIT_BOT.inv()) or RallySfx.BOSS_BREAK
    }
    if (cur.phaseChanges > prev.phaseChanges) m = m or RallySfx.BOSS_PHASE
    // The ZENITH explosion keeps its own clip; the fanfare comes when the victory screen starts.
    if (cur.victories > prev.victories) m = m or RallySfx.VICTORY
    return m
}

/**
 * Whether the boss loop should be the gameplay music: boss matches, except that the LADDER
 * CLEARED screen is silent under its fanfare (the host stops the music there) and the strip that
 * follows it (A: ENDLESS CUP) goes back to the regular loop.
 */
fun rallyBossMusic(s: RallyDuelState): Boolean =
    s.isBossMatch && s.stage != RallyStage.Victory && !(s.ladderCleared && s.stage == RallyStage.Strip)
