package com.jasmeet.pixeldrop.ui.haptics

import com.jasmeet.pixeldrop.bombgrid.BombGridPhase
import com.jasmeet.pixeldrop.bombgrid.BombGridState
import com.jasmeet.pixeldrop.brickpulse.BrickPulsePhase
import com.jasmeet.pixeldrop.brickpulse.BrickPulseState
import com.jasmeet.pixeldrop.game.GamePhase
import com.jasmeet.pixeldrop.game.GameState
import com.jasmeet.pixeldrop.meteordodge.MeteorDodgePhase
import com.jasmeet.pixeldrop.meteordodge.MeteorDodgeState
import com.jasmeet.pixeldrop.orbitblaster.OrbitBlasterPhase
import com.jasmeet.pixeldrop.orbitblaster.OrbitBlasterState
import com.jasmeet.pixeldrop.pixelracer.PixelRacerPhase
import com.jasmeet.pixeldrop.pixelracer.PixelRacerState
import com.jasmeet.pixeldrop.pixeltrail.PixelTrailPhase
import com.jasmeet.pixeldrop.pixeltrail.PixelTrailState
import com.jasmeet.pixeldrop.rallyduel.RallyDuelPhase
import com.jasmeet.pixeldrop.rallyduel.RallyDuelState
import com.jasmeet.pixeldrop.rallyduel.RallyStage
import com.jasmeet.pixeldrop.ridgerunner.RIDGE_JUMP_AIR_MS
import com.jasmeet.pixeldrop.ridgerunner.RidgeRunnerPhase
import com.jasmeet.pixeldrop.ridgerunner.RidgeRunnerState
import com.jasmeet.pixeldrop.towerstack.TowerStackPhase
import com.jasmeet.pixeldrop.towerstack.TowerStackState
import kotlin.math.abs

/**
 * Pure "previous state -> current state => haptic" rules, one per game, in the
 * same spirit as the host's sound triggers (monotonic counters and life/level
 * diffs) so haptics and sound stay in sync without touching any engine.
 *
 * Every function returns at most ONE event per state change (the strongest),
 * and returns null unless both snapshots are in the Running phase. That
 * single guard means: nothing while paused, nothing on the game-over screen,
 * and nothing on the reset jump from a finished/paused run to a fresh one.
 * The final, run-ending hit is deliberately silent here: [gameEndHaptic]
 * covers it once.
 */
object GameHaptics {

    /** PIXEL DROP: rotate/move none, lock light, line clear scaled by lines, level-up bumps it. */
    fun pixelDrop(prev: GameState, cur: GameState): HapticEvent? {
        if (prev.phase != GamePhase.Running || cur.phase != GamePhase.Running) return null
        val lines = cur.lines - prev.lines
        val leveledUp = cur.level > prev.level
        if (lines > 0) return lineClearHaptic(lines, leveledUp)
        // Board is rebuilt only when a piece locks.
        if (cur.board !== prev.board) return HapticEvent.Light
        return null
    }

    /** PIXEL TRAIL: dot eaten light. Death is the run-ending hit, so game-over covers it. */
    fun pixelTrail(prev: PixelTrailState, cur: PixelTrailState): HapticEvent? {
        if (prev.phase != PixelTrailPhase.Running || cur.phase != PixelTrailPhase.Running) return null
        return if (cur.foodCollected > prev.foodCollected) HapticEvent.Light else null
    }

    /** BRICK PULSE: brick light, power-up / level clear success, life lost impact. */
    fun brickPulse(prev: BrickPulseState, cur: BrickPulseState): HapticEvent? {
        if (prev.phase != BrickPulsePhase.Running || cur.phase != BrickPulsePhase.Running) return null
        val lifeLost = cur.lives < prev.lives
        // A catch shows as a new/refreshed effect, an extra life, or an extra ball.
        val caught = cur.lives > prev.lives ||
            cur.balls.size > prev.balls.size ||
            cur.activeEffects.any { e ->
                val before = prev.activeEffects.firstOrNull { it.type == e.type }
                before == null || e.remainingMs > before.remainingMs
            }
        return strongestHaptic(
            if (lifeLost) HapticEvent.Impact else null,
            if (caught || cur.level > prev.level) HapticEvent.Success else null,
            if (cur.bricksBroken > prev.bricksBroken) HapticEvent.Light else null,
        )
    }

    /** ORBIT BLASTER: shots none, kill light, wave clear success, hit impact (shield block medium). */
    fun orbitBlaster(prev: OrbitBlasterState, cur: OrbitBlasterState): HapticEvent? {
        if (prev.phase != OrbitBlasterPhase.Running || cur.phase != OrbitBlasterPhase.Running) return null
        val hit = cur.lives < prev.lives
        // A shield block spends the shield and grants grace without costing a life.
        val blocked = !hit && prev.shieldMs > 0L && cur.shieldMs == 0L && cur.invulnerableMs > prev.invulnerableMs
        return strongestHaptic(
            if (hit) HapticEvent.Impact else null,
            if (blocked) HapticEvent.Medium else null,
            if (cur.wave > prev.wave) HapticEvent.Success else null,
            if (cur.enemiesKilled > prev.enemiesKilled) HapticEvent.Light else null,
        )
    }

    /** METEOR DODGE: near-miss warning, bonus success, shield-eaten hit impact. */
    fun meteorDodge(prev: MeteorDodgeState, cur: MeteorDodgeState): HapticEvent? {
        if (prev.phase != MeteorDodgePhase.Running || cur.phase != MeteorDodgePhase.Running) return null
        val shieldSpent = prev.shieldActive && !cur.shieldActive && cur.bonusesCollected == prev.bonusesCollected
        return strongestHaptic(
            if (shieldSpent) HapticEvent.Impact else null,
            if (cur.bonusesCollected > prev.bonusesCollected) HapticEvent.Success else null,
            if (meteorNearMiss(prev, cur)) HapticEvent.Warning else null,
        )
    }

    /** Half the ship's hitbox width; mirrors MeteorDodgeEngine.PLAYER_HITBOX_WIDTH / 2. */
    private const val METEOR_HITBOX_HALF_W = 2.5f
    /** A rock that clears the hitbox by no more than this (field units) is a near miss. */
    const val METEOR_NEAR_MISS_MARGIN = 3f

    /**
     * A rock counts once, on the frame its centre crosses the ship's row, when
     * it passed beside the hitbox without touching it. State-only: MeteorDodge
     * has no near-miss counter and its engine is left alone.
     */
    fun meteorNearMiss(prev: MeteorDodgeState, cur: MeteorDodgeState): Boolean {
        for (m in cur.meteors) {
            val before = prev.meteors.firstOrNull { it.id == m.id } ?: continue
            if (before.y < cur.playerY && m.y >= cur.playerY) {
                val gap = abs(m.x - cur.playerX) - m.radius - METEOR_HITBOX_HALF_W
                if (gap > 0f && gap <= METEOR_NEAR_MISS_MARGIN) return true
            }
        }
        return false
    }

    /** PIXEL RACER: near-miss / low fuel warning, coin+fuel light, power-up success, crash impact. */
    fun pixelRacer(prev: PixelRacerState, cur: PixelRacerState): HapticEvent? {
        if (prev.phase != PixelRacerPhase.Running || cur.phase != PixelRacerPhase.Running) return null
        return strongestHaptic(
            if (cur.crashes > prev.crashes) HapticEvent.Impact else null,
            if (cur.powerupsCollected > prev.powerupsCollected) HapticEvent.Success else null,
            if (cur.nearMisses > prev.nearMisses || cur.lowFuelWarnings > prev.lowFuelWarnings) HapticEvent.Warning else null,
            if (cur.coinsCollected > prev.coinsCollected || cur.fuelCollected > prev.fuelCollected) HapticEvent.Light else null,
        )
    }

    /**
     * BOMB GRID: bomb placed light, blast medium scaled by chain (capped at 3
     * pulses), enemy destroyed / grid cleared success, hit impact (shield medium).
     */
    fun bombGrid(prev: BombGridState, cur: BombGridState): HapticEvent? {
        if (prev.phase != BombGridPhase.Running || cur.phase != BombGridPhase.Running) return null
        val hit = cur.lives < prev.lives
        val shieldBlocked = cur.shieldHits < prev.shieldHits && cur.grid == prev.grid
        val chainSteps = if (cur.currentChain > prev.currentChain) cur.currentChain - prev.currentChain else 0
        return strongestHaptic(
            if (hit) HapticEvent.Impact else null,
            if (shieldBlocked) HapticEvent.Medium else null,
            if (cur.enemiesDestroyed > prev.enemiesDestroyed || cur.grid > prev.grid) HapticEvent.Success else null,
            if (chainSteps > 0) chainHaptic(chainSteps) else null,
            if (cur.bombsPlaced > prev.bombsPlaced) HapticEvent.Light else null,
        )
    }

    /** Fraction of the full-hold air time that counts as a "full jump" for the landing tap. */
    private const val FULL_JUMP_FRACTION = 0.6f

    /**
     * RIDGE RUNNER: jump light, landing very light (full jumps only), near-miss
     * warning, shard light, level-up success, hit impact. A hit that ends the
     * run (lives 0) is left to the game-over haptic.
     */
    fun ridgeRunner(prev: RidgeRunnerState, cur: RidgeRunnerState): HapticEvent? {
        if (prev.phase != RidgeRunnerPhase.Running || cur.phase != RidgeRunnerPhase.Running) return null
        val hit = cur.hits > prev.hits && cur.lives > 0
        val landedFullJump = !prev.grounded && cur.grounded && cur.hits == prev.hits &&
            cur.jumpsMade == prev.jumpsMade && prev.jumpAgeMs >= RIDGE_JUMP_AIR_MS * FULL_JUMP_FRACTION
        return strongestHaptic(
            if (hit) HapticEvent.Impact else null,
            if (cur.levelUps > prev.levelUps) HapticEvent.Success else null,
            if (cur.nearMisses > prev.nearMisses) HapticEvent.Warning else null,
            if (cur.pickupsCollected > prev.pickupsCollected || cur.jumpsMade > prev.jumpsMade) HapticEvent.Light else null,
            if (landedFullJump) HapticEvent.VeryLight else null,
        )
    }

    /**
     * TOWER STACK: every accepted drop maps to exactly one event (the strongest):
     * miss thud (hands off to game over), net bounce, level-up, perfect ramp by
     * streak (milestones 3/6/9/12 ring longer), power-up gained, trim scaled by
     * the trimmed fraction, else the landing thud. Then B use and the wind
     * rumble. The run-ending game-over transition itself is [gameEndHaptic]'s.
     */
    fun towerStack(prev: TowerStackState, cur: TowerStackState): HapticEvent? {
        if (prev.phase != TowerStackPhase.Running || cur.phase != TowerStackPhase.Running) return null
        val dropped = cur.drops > prev.drops
        val perfect = cur.perfects > prev.perfects
        val outcome = strongestHaptic(
            if (cur.misses > prev.misses) HapticEvent.StackMiss else null,
            if (cur.netSaves > prev.netSaves) HapticEvent.StackNet else null,
            if (cur.levelUps > prev.levelUps) HapticEvent.StackLevelUp else null,
            if (perfect) stackPerfectOrMilestoneHaptic(cur.streak) else null,
            if (cur.powerUpsGained > prev.powerUpsGained) HapticEvent.StackPowerUp else null,
        )
        val shape = strongestHaptic(
            if (cur.trims > prev.trims) stackTrimHaptic(cur.lastTrimFraction) else null,
            if (dropped) HapticEvent.StackLand else null,
            if (cur.powerUpsUsed > prev.powerUpsUsed) HapticEvent.StackUse else null,
            if (cur.windPulses > prev.windPulses) HapticEvent.StackWind else null,
        )
        return strongestHaptic(outcome, shape)
    }

    /**
     * RALLY DUEL: every accepted event maps to one pulse, the strongest of any that landed
     * in the same step. Needs both snapshots Running (nothing on pause or game over). Serve
     * ticks only fire during the countdown and the boss warning only on the intro card.
     * The run-ending thud is [rallyEndHaptic], played by the host at the game-over transition.
     */
    fun rallyDuel(prev: RallyDuelState, cur: RallyDuelState): HapticEvent? {
        if (prev.phase != RallyDuelPhase.Running || cur.phase != RallyDuelPhase.Running) return null
        val boss = strongestHaptic(
            if (cur.bossDefeats > prev.bossDefeats) HapticEvent.BossDefeat else null,
            if (cur.bossWarnings > prev.bossWarnings && cur.stage == RallyStage.Intro) HapticEvent.BossWarning else null,
            if (cur.phaseChanges > prev.phaseChanges) HapticEvent.BossPhase else null,
            if (cur.weakBreaks > prev.weakBreaks || cur.coreHits > prev.coreHits) HapticEvent.BossBreak else null,
            if (cur.stuns > prev.stuns) HapticEvent.BossStun else null,
        )
        val flow = strongestHaptic(
            if (cur.matchesWonCount > prev.matchesWonCount) HapticEvent.RallyMatchWin else null,
            if (cur.secondWindsUsed > prev.secondWindsUsed) HapticEvent.RallySecondWind else null,
            if (cur.pointsLost > prev.pointsLost) HapticEvent.RallyPointLose else null,
            if (cur.pointsWon > prev.pointsWon) HapticEvent.RallyPointWin else null,
            if (cur.milestones > prev.milestones) HapticEvent.RallyMilestone else null,
        )
        val play = strongestHaptic(
            if (cur.smashHits > prev.smashHits) HapticEvent.RallySmash else null,
            if (cur.curveHits > prev.curveHits) HapticEvent.RallyCurve else null,
            if (cur.hitsPlayer > prev.hitsPlayer) rallyHitHaptic(cur.lastHitSpeed) else null,
            if (cur.hitsBot > prev.hitsBot) HapticEvent.RallyHitBot else null,
            if (cur.powerUpsGained > prev.powerUpsGained) HapticEvent.RallyPowerUp else null,
        )
        val light = strongestHaptic(
            if (cur.wallBounces > prev.wallBounces) HapticEvent.RallyWall else null,
            if (cur.serveTicks > prev.serveTicks && cur.stage == RallyStage.Serve) rallyServeHaptic(cur.serveStep) else null,
        )
        val victory = if (cur.victories > prev.victories) HapticEvent.RallyVictory else null
        return strongestHaptic(strongestHaptic(victory, boss, flow), strongestHaptic(play, light))
    }
}

/** The physical controls, for press feedback. */
enum class ConsoleButton { Up, Down, Left, Right, A, B, Start, Power }

/** What the LCD is doing, from the haptics point of view. */
enum class ShellMode {
    /** Games menu. */
    Menu,
    /** A round is actually running: game events, not presses, carry the feedback. */
    GameRunning,
    /** Pause menu or game-over screen. */
    GameIdle,
    /** Boot / coming-soon / powering off. */
    Other,
    /** Console is off. Waking it has its own haptic. */
    Off,
}

/**
 * Feedback for pressing a physical button, or null for silence. One press
 * yields at most one haptic, and input that does nothing yields none.
 * During a running round the D-pad / A / B stay silent: the game's own event
 * (a jump, a lock, a bomb) is the feedback, so an action never buzzes twice
 * and mashing the D-pad is never a constant hum.
 */
fun buttonHaptic(mode: ShellMode, button: ConsoleButton): HapticEvent? = when (mode) {
    ShellMode.Off -> null
    ShellMode.GameRunning -> when (button) {
        ConsoleButton.Start -> HapticEvent.Tick // pause
        ConsoleButton.Power -> HapticEvent.Medium
        else -> null
    }
    ShellMode.Menu -> when (button) {
        ConsoleButton.Up, ConsoleButton.Down -> HapticEvent.Select
        ConsoleButton.A, ConsoleButton.Start -> HapticEvent.Medium // confirm / launch
        ConsoleButton.Power -> HapticEvent.Medium
        ConsoleButton.Left, ConsoleButton.Right, ConsoleButton.B -> null // nothing happens
    }
    ShellMode.GameIdle -> when (button) {
        ConsoleButton.Up, ConsoleButton.Down -> HapticEvent.Select
        ConsoleButton.A, ConsoleButton.B, ConsoleButton.Start -> HapticEvent.Tick
        ConsoleButton.Power -> HapticEvent.Medium
        ConsoleButton.Left, ConsoleButton.Right -> null
    }
    ShellMode.Other -> when (button) {
        ConsoleButton.Power -> HapticEvent.Medium
        ConsoleButton.Start, ConsoleButton.A -> HapticEvent.Tick
        else -> null
    }
}
