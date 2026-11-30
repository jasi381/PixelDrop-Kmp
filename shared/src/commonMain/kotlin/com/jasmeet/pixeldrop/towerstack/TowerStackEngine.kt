package com.jasmeet.pixeldrop.towerstack

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.jasmeet.pixeldrop.ridgerunner.ParticlePool
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

/**
 * TOWER STACK: one-button timing stacker. A block swings above the tower, A
 * drops it, the overhang is trimmed and falls away, a drop within tolerance is
 * PERFECT (no trim, streak builds, block regrows) and a total miss ends the run.
 * Pure simulation: no drawing, no audio. Time enters only through [tick],
 * randomness only through [randomInt]. See GAME_09_DESIGN.md for every number.
 *
 * Input methods return whether the action was accepted; sound and haptics are
 * the host's job and key off the monotonic counters in [TowerStackState].
 */
class TowerStackEngine(
    private val randomInt: (Int) -> Int = { Random.Default.nextInt(it) },
) {
    /** Pooled fx particles (world space, y down); ticked here so pause freezes them. */
    val particles = ParticlePool(TS_PARTICLE_CAPACITY)

    /** Trimmed overhangs falling away; read-only for the renderer. */
    val pieces = FallingPieces(TS_PIECE_CAPACITY)

    var state: TowerStackState by mutableStateOf(initialState())
        private set

    fun isGameOver(): Boolean = state.phase == TowerStackPhase.GameOver

    fun pause() {
        val s = state
        if (s.phase == TowerStackPhase.Running) state = s.copy(phase = TowerStackPhase.Paused, aDown = false)
    }

    fun resume() {
        val s = state
        if (s.phase == TowerStackPhase.Paused) state = s.copy(phase = TowerStackPhase.Running, aDown = false)
    }

    fun reset() {
        particles.clear()
        pieces.clear()
        state = initialState()
    }

    /**
     * A pressed. Accepted (true) only while a block is swinging, at least
     * [TS_DEBOUNCE_MS] after the previous drop, and only for a fresh press: a
     * finger held down (auto-repeat) is ignored until [releaseDrop].
     */
    fun pressDrop(): Boolean {
        val s = state
        if (s.phase != TowerStackPhase.Running) return false
        if (s.aDown) return false
        state = s.copy(aDown = true)
        val block = s.block ?: return false
        if (s.stage != TowerStage.Swinging) return false
        if (s.sinceDropMs < TS_DEBOUNCE_MS) return false
        state = land(state, block)
        return true
    }

    /** A released: re-arms the next press. Safe in any phase. */
    fun releaseDrop() {
        val s = state
        if (s.aDown) state = s.copy(aDown = false)
    }

    /**
     * B pressed: spends the stored power-up. False when the slot is empty, the
     * run is not Running, or the tower is already toppling.
     */
    fun usePowerUp(): Boolean {
        val s = state
        if (s.phase != TowerStackPhase.Running || s.stage == TowerStage.Toppling) return false
        val p = s.stored ?: return false
        state = s.copy(
            stored = null,
            lastUsed = p,
            slowDrops = if (p == TowerPowerUp.Slow) TS_SLOW_DROPS else s.slowDrops,
            wideArmed = s.wideArmed || p == TowerPowerUp.Wide,
            snapArmed = s.snapArmed || p == TowerPowerUp.Snap,
            netArmed = s.netArmed || p == TowerPowerUp.Net,
            powerUpsUsed = s.powerUpsUsed + 1,
            useFlashMs = TS_USE_FLASH_MS,
        )
        return true
    }

    fun tick(deltaMs: Long) {
        val s = state
        if (s.phase != TowerStackPhase.Running) return
        // Clamped so an app-switch can't replay seconds of swing in one frame.
        val dtMs = deltaMs.coerceIn(0L, TS_MAX_DELTA_MS)
        if (dtMs == 0L) return
        val dt = dtMs / 1000f
        particles.step(dt)
        pieces.step(dt)

        var t = s.copy(
            animMs = s.animMs + dtMs,
            landMs = dec(s.landMs, dtMs),
            flashMs = dec(s.flashMs, dtMs),
            ringMs = dec(s.ringMs, dtMs),
            popMs = dec(s.popMs, dtMs),
            nearMissMs = dec(s.nearMissMs, dtMs),
            shakeMs = dec(s.shakeMs, dtMs),
            levelBannerMs = dec(s.levelBannerMs, dtMs),
            useFlashMs = dec(s.useFlashMs, dtMs),
            grantMs = dec(s.grantMs, dtMs),
            rewardMs = dec(s.rewardMs, dtMs),
            sinceDropMs = min(s.sinceDropMs + dtMs, SINCE_DROP_CAP_MS),
        )
        t = when (t.stage) {
            TowerStage.Swinging -> tickSwing(t, dtMs, dt)
            TowerStage.Settling -> tickSettle(t, dtMs)
            TowerStage.Toppling -> tickTopple(t, dtMs)
        }
        state = tickWindAndCamera(t, dtMs, dt)
    }

    // ---- Swing ----

    private fun tickSwing(s: TowerStackState, dtMs: Long, dt: Float): TowerStackState {
        val b = s.block ?: return s
        val n = b.floor
        val travel = TS_FIELD_W - b.width

        // Burst scheduler (floor 40+): cooldown -> 400 ms warning -> 600 ms burst -> cooldown.
        var cd = s.burstCooldownMs
        var warn = s.burstWarnMs
        var burst = s.burstMs
        if (floorSpec(n).burst) {
            if (burst > 0L) {
                burst -= dtMs
                if (burst <= 0L) {
                    burst = 0L
                    cd = TS_BURST_GAP_MIN_MS + randomInt(TS_BURST_GAP_SPAN_MS.toInt())
                }
            } else if (warn > 0L) {
                warn -= dtMs
                if (warn <= 0L) {
                    warn = 0L
                    burst = TS_BURST_MS
                }
            } else {
                cd -= dtMs
                if (cd <= 0L) {
                    cd = 0L
                    warn = TS_BURST_WARN_MS
                }
            }
        }

        val clock = s.swingClockMs + dtMs
        val progress = if (travel <= 0f) 0f else if (b.dir > 0) b.x / travel else 1f - b.x / travel
        val cruise = towerCruiseSpeed(n, clock, s.sweeps, progress)
        val speed = towerSwingSpeed(cruise, s.slowDrops > 0, burst > 0L)
        var x = b.x + b.dir * speed * dt
        var dir = b.dir
        var sweeps = s.sweeps
        if (x >= travel) {
            x = travel - (x - travel)
            dir = -1
            sweeps++
        } else if (x <= 0f) {
            x = -x
            dir = 1
            sweeps++
        }
        x = x.coerceIn(0f, travel.coerceAtLeast(0f))
        return s.copy(
            block = b.copy(x = x, dir = dir),
            swingClockMs = clock,
            sweeps = sweeps,
            burstCooldownMs = cd,
            burstWarnMs = warn,
            burstMs = burst,
        )
    }

    private fun tickSettle(s: TowerStackState, dtMs: Long): TowerStackState {
        val ms = s.stageMs - dtMs
        if (ms > 0L) return s.copy(stageMs = ms)
        return spawn(s)
    }

    /** The run ends here, exactly once: the phase leaves Running and never returns. */
    private fun tickTopple(s: TowerStackState, dtMs: Long): TowerStackState {
        val ms = s.stageMs - dtMs
        if (ms > 0L) return s.copy(stageMs = ms)
        return s.copy(stageMs = 0L, phase = TowerStackPhase.GameOver, aDown = false)
    }

    private fun tickWindAndCamera(s: TowerStackState, dtMs: Long, dt: Float): TowerStackState {
        val gust = s.gustActive && s.stage != TowerStage.Toppling
        val level = (s.windLevel + (if (gust) 1f else -1f) * dtMs / TS_WIND_RAMP_MS).coerceIn(0f, 1f)
        var accum = s.windAccumMs
        var pulses = s.gustPulses
        var windPulses = s.windPulses
        if (gust) {
            accum += dtMs
            if (accum >= TS_WIND_PULSE_MS) {
                accum -= TS_WIND_PULSE_MS
                if (pulses < TS_WIND_MAX_PULSES) {
                    pulses++
                    windPulses++
                }
            }
        } else {
            accum = 0L
            pulses = 0
        }

        // Critically damped spring: eases out, never jerks, never overshoots.
        val target = max(0f, s.topHeight - (TS_GROUND_Y - TS_TOP_TARGET_Y))
        val omega = 2f / TS_CAMERA_SMOOTH_S
        val x = omega * dt
        val e = 1f / (1f + x + 0.48f * x * x + 0.235f * x * x * x)
        val change = s.cameraY - target
        val temp = (s.cameraVel + omega * change) * dt
        var vel = (s.cameraVel - omega * temp) * e
        var cam = target + (change + temp) * e
        if ((target - s.cameraY > 0f) == (cam > target) && cam != target) {
            // Would pass the target: stop on it.
            cam = target
            vel = 0f
        }
        if (abs(cam - target) < 0.01f && abs(vel) < 0.5f) {
            cam = target
            vel = 0f
        }
        return s.copy(
            windLevel = level,
            windAccumMs = accum,
            gustPulses = pulses,
            windPulses = windPulses,
            cameraY = max(0f, cam),
            cameraVel = vel,
        )
    }

    // ---- Spawning ----

    /** Puts the next block on its edge (odd floors start left, even right), star chosen by schedule. */
    private fun spawn(s: TowerStackState): TowerStackState {
        val n = s.floors + 1
        val width = s.topWidth
        var star: TowerPowerUp? = null
        var next = s.nextStarFloor
        var last = s.lastStarType
        if (s.retry) {
            star = s.retryStar
        } else if (n >= next) {
            star = towerStarChoice(n, s.stored, last, randomInt)
            if (star != null) {
                next = n + TS_STAR_GAP_MIN + randomInt(TS_STAR_GAP_SPAN)
                last = star
            } else {
                next = n + 1
            }
        }
        val fromLeft = n % 2 == 1
        return s.copy(
            block = SwingBlock(n, if (fromLeft) 0f else TS_FIELD_W - width, width, if (fromLeft) 1 else -1, star),
            stage = TowerStage.Swinging,
            stageMs = 0L,
            swingClockMs = 0L,
            sweeps = 0,
            nextStarFloor = next,
            lastStarType = last,
            retry = false,
            retryStar = null,
        )
    }

    // ---- Landing ----

    private fun land(s: TowerStackState, blk: SwingBlock): TowerStackState {
        val n = blk.floor
        val topX = s.topX
        val topW = s.topWidth
        val topCenter = topX + topW / 2f
        val offset = blk.x + blk.width / 2f - topCenter
        val absOff = abs(offset)
        val tol = perfectTolerance(n)
        val snapped = s.snapArmed && absOff <= TS_SNAP_FRACTION * blk.width
        val perfect = snapped || absOff <= tol
        val left = max(blk.x, topX)
        val right = min(blk.x + blk.width, topX + topW)
        val overlap = right - left
        val drops = s.drops + 1
        val slow = (s.slowDrops - 1).coerceAtLeast(0)
        val topH = s.topHeight
        val skinOrd = s.skin.ordinal

        if (!perfect && overlap < TS_MIN_OVERLAP) {
            val base = s.copy(
                block = null,
                drops = drops,
                slowDrops = slow,
                snapArmed = false,
                streak = 0,
                sinceDropMs = 0L,
                lastOffsetPx = offset,
                lastTrimPx = 0f,
                lastTrimFraction = 0f,
                lastDropX = blk.x,
                lastDropW = blk.width,
                shakeMs = TS_SHAKE_MS,
            )
            if (s.netArmed) {
                // The safety net catches the block; it bounces back for a retry.
                particles.burst(blk.x + blk.width / 2f, -topH, 8, 40f, 24f, 140f, 380f, 1, ParticlePool.PARTICLE_PAPER)
                return base.copy(
                    stage = TowerStage.Settling,
                    stageMs = TS_NET_SETTLE_MS,
                    retry = true,
                    retryStar = blk.star,
                    netArmed = false,
                    netSaves = s.netSaves + 1,
                    lastOutcome = DropOutcome.NetSave,
                )
            }
            val dir = if (blk.x + blk.width / 2f < topCenter) -1 else 1
            pieces.spawn(blk.x, -(topH + TS_BLOCK_H), blk.width, dir, skinOrd, kick = 30f)
            particles.burst(blk.x + blk.width / 2f, -topH, 10, 46f, 18f, 130f, 460f, 2, ParticlePool.PARTICLE_INK)
            return base.copy(
                stage = TowerStage.Toppling,
                stageMs = TS_TOPPLE_MS,
                misses = s.misses + 1,
                lastOutcome = DropOutcome.Miss,
                cause = if (overlap > 0f) TowerCause.Tipped else TowerCause.Toppled,
            )
        }

        // ---- The block stays ----
        val streak = if (perfect) s.streak + 1 else 0
        val centerX: Float
        var width: Float
        if (perfect) {
            centerX = topCenter
            width = blk.width
        } else {
            centerX = (left + right) / 2f
            width = overlap
        }
        val trimPx = if (perfect) 0f else max(0f, blk.width - overlap)
        val trimFraction = if (blk.width > 0f) trimPx / blk.width else 0f
        if (perfect && streak % TS_REGROW_EVERY == 0) width = min(TS_START_W, width + TS_REGROW_PX)
        if (s.wideArmed) width = min(TS_START_W, width + TS_WIDE_PX)
        val placedX = (centerX - width / 2f).coerceIn(0f, TS_FIELD_W - width)

        if (!perfect) {
            val leftPiece = left - blk.x
            val rightPiece = blk.x + blk.width - right
            if (leftPiece > 0.01f) pieces.spawn(blk.x, -(topH + TS_BLOCK_H), leftPiece, -1, skinOrd)
            if (rightPiece > 0.01f) pieces.spawn(right, -(topH + TS_BLOCK_H), rightPiece, 1, skinOrd)
        }

        // Score: floor x multiplier, perfect bonus, star bonus, milestone.
        val mult = if (perfect) towerMultiplier(streak) else 1
        var gain = TS_FLOOR_SCORE * mult
        if (perfect) gain += TS_PERFECT_BONUS * mult

        // Star block: >= 60% overlap grants the power-up (swaps the stored one).
        var stored = s.stored
        var gained = s.powerUpsGained
        var swaps = s.swaps
        var grantMs = s.grantMs
        val star = blk.star
        val overlapFraction = if (perfect) 1f else overlap / blk.width
        if (star != null && overlapFraction >= TS_STAR_MIN_OVERLAP) {
            if (stored != null && stored != star) swaps++
            stored = star
            gained++
            grantMs = TS_GRANT_MS
            if (perfect) gain += TS_STAR_PERFECT_BONUS
            particles.burst(placedX + width / 2f, -(topH + TS_BLOCK_H), 8, 44f, 26f, 100f, 420f, 1, ParticlePool.PARTICLE_PAPER)
        }

        val floors = s.floors + 1
        gain += milestoneBonus(floors)

        // Level-up + wind reward on every 10th floor.
        var levelUps = s.levelUps
        var banner = s.levelBannerMs
        var windRewards = s.windRewards
        var rewardMs = s.rewardMs
        if (floors % TS_LEVEL_FLOORS == 0) {
            levelUps++
            banner = TS_LEVEL_BANNER_MS
            windRewards++
            rewardMs = TS_REWARD_MS
            gain += TS_WIND_REWARD
            if (stored == null) {
                stored = TowerPowerUp.Wide
                gained++
                grantMs = TS_GRANT_MS
            } else {
                gain += TS_WIND_REWARD_FULL_SLOT
            }
        }

        // Effects.
        val nearMiss = !perfect && absOff <= tol * TS_NEAR_MISS_FACTOR
        val edgeL = placedX
        val edgeR = placedX + width
        particles.burst(edgeL, -(topH + 1f), 3, 24f, 10f, 90f, 320f, 1, ParticlePool.PARTICLE_INK)
        particles.burst(edgeR, -(topH + 1f), 3, 24f, 10f, 90f, 320f, 1, ParticlePool.PARTICLE_INK)
        if (perfect) {
            particles.burst(placedX + width / 2f, -(topH + TS_BLOCK_H / 2f), 5 + min(streak, 8), 58f, 22f, 110f, 420f, 1, ParticlePool.PARTICLE_PAPER)
        }

        val placed = PlacedBlock(n, placedX, width, perfect, star != null)
        val tower = (s.tower + placed).let { if (it.size > TS_TOWER_KEEP) it.takeLast(TS_TOWER_KEEP) else it }
        return s.copy(
            score = s.score + gain,
            floors = floors,
            streak = streak,
            bestCombo = max(s.bestCombo, streak),
            tower = tower,
            block = null,
            stage = TowerStage.Settling,
            stageMs = TS_SETTLE_MS,
            stored = stored,
            slowDrops = slow,
            wideArmed = false,
            snapArmed = false,
            sinceDropMs = 0L,
            lastOutcome = if (perfect) DropOutcome.Perfect else DropOutcome.Trimmed,
            lastOffsetPx = offset,
            lastTrimPx = trimPx,
            lastTrimFraction = trimFraction,
            lastDropX = blk.x,
            lastDropW = blk.width,
            landMs = TS_LAND_MS,
            flashMs = if (perfect) TS_FLASH_MS else s.flashMs,
            ringMs = if (perfect) TS_RING_MS else s.ringMs,
            popMs = if (perfect) TS_POP_MS else s.popMs,
            popStreak = if (perfect) streak else s.popStreak,
            nearMissMs = if (nearMiss) TS_NEAR_MS else s.nearMissMs,
            levelBannerMs = banner,
            grantMs = grantMs,
            rewardMs = rewardMs,
            drops = drops,
            perfects = if (perfect) s.perfects + 1 else s.perfects,
            trims = if (perfect) s.trims else s.trims + 1,
            nearMisses = if (nearMiss) s.nearMisses + 1 else s.nearMisses,
            powerUpsGained = gained,
            swaps = swaps,
            levelUps = levelUps,
            windRewards = windRewards,
        )
    }

    private fun dec(v: Long, dtMs: Long): Long = if (v <= 0L) 0L else (v - dtMs).coerceAtLeast(0L)

    /** Test-only escape hatch to pin situations honest play can't set up exactly. */
    internal fun forceForTest(
        floors: Int? = null,
        topX: Float? = null,
        topW: Float? = null,
        blockX: Float? = null,
        blockWidth: Float? = null,
        blockDir: Int? = null,
        star: TowerPowerUp? = null,
        streak: Int? = null,
        stored: TowerPowerUp? = null,
        clearStored: Boolean = false,
        slowDrops: Int? = null,
        wideArmed: Boolean? = null,
        snapArmed: Boolean? = null,
        netArmed: Boolean? = null,
        score: Int? = null,
        nextStarFloor: Int? = null,
        lastStarType: TowerPowerUp? = null,
        sinceDropMs: Long? = null,
        stage: TowerStage? = null,
        stageMs: Long? = null,
        sweeps: Int? = null,
        swingClockMs: Long? = null,
        burstCooldownMs: Long? = null,
    ) {
        var s = state
        if (floors != null) {
            val w = topW ?: TS_START_W
            val x = topX ?: (TS_FIELD_W / 2f - w / 2f)
            val count = min(floors, TS_TOWER_KEEP)
            val tower = List(count) { i -> PlacedBlock(floors - count + 1 + i, x, w, false, false) }
            val fromLeft = (floors + 1) % 2 == 1
            val target = max(0f, (TS_SLAB_H + floors * TS_BLOCK_H) - (TS_GROUND_Y - TS_TOP_TARGET_Y))
            s = s.copy(
                floors = floors,
                tower = tower,
                block = SwingBlock(floors + 1, if (fromLeft) 0f else TS_FIELD_W - w, w, if (fromLeft) 1 else -1, null),
                stage = TowerStage.Swinging,
                cameraY = target,
                cameraVel = 0f,
            )
        } else if (topX != null || topW != null) {
            val last = s.tower.lastOrNull()
            if (last != null) {
                val w = topW ?: last.width
                s = s.copy(tower = s.tower.dropLast(1) + last.copy(x = topX ?: last.x, width = w))
            }
        }
        val b = s.block
        if (b != null && (blockX != null || blockWidth != null || blockDir != null || star != null)) {
            s = s.copy(
                block = b.copy(
                    x = blockX ?: b.x,
                    width = blockWidth ?: b.width,
                    dir = blockDir ?: b.dir,
                    star = star ?: b.star,
                ),
            )
        }
        state = s.copy(
            streak = streak ?: s.streak,
            stored = if (clearStored) null else stored ?: s.stored,
            slowDrops = slowDrops ?: s.slowDrops,
            wideArmed = wideArmed ?: s.wideArmed,
            snapArmed = snapArmed ?: s.snapArmed,
            netArmed = netArmed ?: s.netArmed,
            score = score ?: s.score,
            nextStarFloor = nextStarFloor ?: s.nextStarFloor,
            lastStarType = lastStarType ?: s.lastStarType,
            sinceDropMs = sinceDropMs ?: s.sinceDropMs,
            stage = stage ?: s.stage,
            stageMs = stageMs ?: s.stageMs,
            sweeps = sweeps ?: s.sweeps,
            swingClockMs = swingClockMs ?: s.swingClockMs,
            burstCooldownMs = burstCooldownMs ?: s.burstCooldownMs,
        )
    }

    private fun initialState(): TowerStackState = TowerStackState(
        score = 0,
        floors = 0,
        streak = 0,
        bestCombo = 0,
        tower = emptyList(),
        block = SwingBlock(1, 0f, TS_START_W, 1, null),
        stage = TowerStage.Swinging,
        stageMs = 0L,
        cameraY = 0f,
        cameraVel = 0f,
        swingClockMs = 0L,
        sweeps = 0,
        burstCooldownMs = TS_BURST_GAP_MIN_MS,
        burstWarnMs = 0L,
        burstMs = 0L,
        windLevel = 0f,
        windAccumMs = 0L,
        gustPulses = 0,
        stored = null,
        lastUsed = null,
        slowDrops = 0,
        wideArmed = false,
        snapArmed = false,
        netArmed = false,
        lastStarType = null,
        nextStarFloor = TS_FIRST_STAR_FLOOR,
        retry = false,
        retryStar = null,
        aDown = false,
        sinceDropMs = TS_DEBOUNCE_MS,
        lastOutcome = DropOutcome.None,
        lastOffsetPx = 0f,
        lastTrimPx = 0f,
        lastTrimFraction = 0f,
        lastDropX = 0f,
        lastDropW = 0f,
        cause = null,
        animMs = 0L,
        landMs = 0L,
        flashMs = 0L,
        ringMs = 0L,
        popMs = 0L,
        popStreak = 0,
        nearMissMs = 0L,
        shakeMs = 0L,
        levelBannerMs = 0L,
        useFlashMs = 0L,
        grantMs = 0L,
        rewardMs = 0L,
        drops = 0,
        perfects = 0,
        trims = 0,
        misses = 0,
        nearMisses = 0,
        powerUpsGained = 0,
        swaps = 0,
        powerUpsUsed = 0,
        levelUps = 0,
        netSaves = 0,
        windPulses = 0,
        windRewards = 0,
    )

    private companion object {
        const val SINCE_DROP_CAP_MS = 10_000L
    }
}
