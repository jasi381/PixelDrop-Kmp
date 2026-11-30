package com.jasmeet.pixeldrop.ridgerunner

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.math.sin
import kotlin.random.Random

/** Underside of a bat at [phaseMs]: bobs between [RIDGE_BAT_LOW] and low + [RIDGE_BAT_BOB]. */
fun ridgeBatBottom(phaseMs: Long): Float =
    RIDGE_BAT_LOW + RIDGE_BAT_BOB * (0.5f + 0.5f * sin(6.2831855f * (phaseMs % RIDGE_BAT_PERIOD_MS) / RIDGE_BAT_PERIOD_MS))

/**
 * RIDGE RUNNER: endless side-scroll jumper. The world scrolls past a fixed
 * runner column; jump early for a long safe arc, late for the tight arc that
 * scores near-misses, and hold A in the air to glide on a meter that only
 * near-misses refill. Pure simulation: no drawing, no audio. Time enters only
 * through [tick], randomness only through [randomInt].
 *
 * All positions are virtual px in the 160 x 150 field (see GAME_08_DESIGN.md).
 * Input methods return whether the action was accepted; sound is the host's job.
 */
class RidgeRunnerEngine(
    private val randomInt: (Int) -> Int = { Random.Default.nextInt(it) },
) {
    private var nextId = 1
    /** Fractional distance points not yet paid out. */
    private var scoreCarry = 0f

    /** Pooled fx particles; ticked here so pause freezes them. Read-only for the renderer. */
    val particles = ParticlePool(RIDGE_PARTICLE_CAPACITY)

    var state: RidgeRunnerState by mutableStateOf(initialState())
        private set

    fun isGameOver(): Boolean = state.phase == RidgeRunnerPhase.GameOver

    fun pause() {
        if (state.phase == RidgeRunnerPhase.Running) state = state.copy(phase = RidgeRunnerPhase.Paused)
    }

    fun resume() {
        if (state.phase == RidgeRunnerPhase.Paused) state = state.copy(phase = RidgeRunnerPhase.Running)
    }

    fun reset() {
        nextId = 1
        scoreCarry = 0f
        particles.clear()
        state = initialState()
    }

    /**
     * A pressed. Grounded: jumps (true). In the air: arms the jump buffer and
     * glide hold (false, nothing new happened). Ignored unless Running.
     */
    fun pressJump(): Boolean {
        val s = state
        if (s.phase != RidgeRunnerPhase.Running) return false
        if (s.hitFreezeMs > 0L) {
            state = s.copy(aHeld = true)
            return false
        }
        if (!s.grounded) {
            state = s.copy(aHeld = true, jumpBufferMs = RIDGE_JUMP_BUFFER_MS)
            return false
        }
        state = startJump(s)
        emitDust(RIDGE_RUNNER_X, RIDGE_GROUND_Y, 3)
        return true
    }

    /** A released: ends the variable-height rise and any glide. Safe in any phase. */
    fun releaseJump() {
        if (state.aHeld) state = state.copy(aHeld = false)
    }

    /**
     * D-pad DOWN. Grounded: ducks for [RIDGE_DUCK_HOLD_MS]. Airborne: fast-fall,
     * which also cancels glide until landing. False when nothing changed.
     */
    fun duck(): Boolean {
        val s = state
        if (s.phase != RidgeRunnerPhase.Running || s.hitFreezeMs > 0L) return false
        if (s.grounded) {
            state = s.copy(duckMs = RIDGE_DUCK_HOLD_MS)
            return true
        }
        val accelerated = s.velY > -RIDGE_FAST_FALL
        state = s.copy(
            velY = minOf(s.velY, -RIDGE_FAST_FALL),
            fastFalling = true,
            gliding = false,
            duckMs = RIDGE_DUCK_HOLD_MS,
        )
        return accelerated
    }

    /** D-pad LEFT (-1) / RIGHT (+1): latched speed nudge. */
    fun nudge(direction: Int): Boolean {
        val s = state
        if (s.phase != RidgeRunnerPhase.Running || s.hitFreezeMs > 0L || direction == 0) return false
        state = s.copy(nudgeDir = if (direction > 0) 1 else -1, nudgeMs = RIDGE_NUDGE_HOLD_MS)
        return true
    }

    fun tick(deltaMs: Long) {
        val s = state
        if (s.phase != RidgeRunnerPhase.Running) return
        // Clamped so an app-switch can't replay seconds of ridge in one frame.
        val dtMs = deltaMs.coerceIn(0L, RIDGE_MAX_DELTA_MS)
        if (dtMs == 0L) return
        val dt = dtMs / 1000f
        particles.step(dt)

        val shakeMs = (s.shakeMs - dtMs).coerceAtLeast(0L)
        val flashMs = (s.flashMs - dtMs).coerceAtLeast(0L)
        val bannerMs = (s.levelBannerMs - dtMs).coerceAtLeast(0L)

        if (s.hitFreezeMs > 0L) {
            tickFreeze(s, dtMs, shakeMs, flashMs, bannerMs)
            return
        }

        val spec = levelSpec(s.level)
        val animMs = s.animMs + dtMs

        // ---- Speed and scroll ----
        val nudgeMs = (s.nudgeMs - dtMs).coerceAtLeast(0L)
        val nudgeDir = if (nudgeMs > 0L) s.nudgeDir else 0
        val speed = spec.speedPxPerSec * (1f + nudgeDir * RIDGE_NUDGE_SPEED_FRACTION)
        val dx = speed * dt

        // ---- Runner vertical motion ----
        var h = s.heightPx
        var v = s.velY
        var jumpAge = s.jumpAgeMs
        var buffer = (s.jumpBufferMs - dtMs).coerceAtLeast(0L)
        var duckMs = (s.duckMs - dtMs).coerceAtLeast(0L)
        var meter = s.glideMeter
        var gliding = false
        var fastFall = s.fastFalling
        var jumps = s.jumpsMade
        var landed = false
        val wasGrounded = s.grounded
        if (!wasGrounded) {
            jumpAge += dtMs
            var g = RIDGE_GRAVITY
            if (v > 0f && !s.aHeld && jumpAge >= RIDGE_JUMP_MIN_HOLD_MS) g *= RIDGE_JUMP_CUT_MULT
            if (s.aHeld && v <= 0f && meter > 0f && !fastFall) {
                gliding = true
                meter = (meter - RIDGE_GLIDE_BURN_PER_SEC * dt).coerceAtLeast(0f)
            }
            v -= g * dt
            if (gliding && v < -RIDGE_GLIDE_FALL) v = -RIDGE_GLIDE_FALL
            h += v * dt
            if (h <= 0f) {
                h = 0f; v = 0f; landed = true; fastFall = false; gliding = false
            }
        } else {
            meter = (meter + RIDGE_GLIDE_GROUND_REGEN_PER_SEC * dt).coerceAtMost(RIDGE_GLIDE_METER_MAX)
        }
        if (landed) {
            emitDust(RIDGE_RUNNER_X, RIDGE_GROUND_Y, 4)
            if (buffer > 0L && s.aHeld) {
                v = RIDGE_JUMP_VELOCITY; jumpAge = 0L; buffer = 0L; duckMs = 0L; jumps++
            }
        }
        val grounded = h <= 0f && v <= 0f
        val ducking = grounded && duckMs > 0L
        val hitH = if (ducking) RIDGE_DUCK_H else RIDGE_STAND_H
        if (gliding && (animMs / GLIDE_PUFF_MS) != (s.animMs / GLIDE_PUFF_MS)) {
            particles.emit(RIDGE_RUNNER_X - 5f, RIDGE_GROUND_Y - h - 8f, -speed * 0.3f, 4f, 0f, 260f, 1, ParticlePool.PARTICLE_PAPER)
        }
        if (grounded && !landed && (animMs / RUN_DUST_MS) != (s.animMs / RUN_DUST_MS)) {
            particles.emit(RIDGE_RUNNER_X - 4f, RIDGE_GROUND_Y - 1f, -speed * 0.35f, -10f, 50f, 260f, 1, ParticlePool.PARTICLE_INK)
        }

        // ---- Obstacles: scroll, collide, judge near-misses ----
        val runnerL = RIDGE_RUNNER_X - RIDGE_RUNNER_HALF_W
        val runnerR = RIDGE_RUNNER_X + RIDGE_RUNNER_HALF_W
        var invulMs = (s.invulMs - dtMs).coerceAtLeast(0L)
        var nearMissEvents = 0
        var hitObstacle: Obstacle? = null
        val obstacles = ArrayList<Obstacle>(s.obstacles.size + 2)
        for (o0 in s.obstacles) {
            val nx = o0.x - dx
            if (nx + o0.width < -OFFSCREEN_MARGIN) continue
            var o = o0.copy(x = nx, phaseMs = if (o0.kind == ObstacleKind.Bat) o0.phaseMs + dtMs else o0.phaseMs)
            val overlapsX = runnerL < nx + o.width && runnerR > nx
            if (o.kind == ObstacleKind.Pit) {
                val fallLeft = nx + RIDGE_PIT_EDGE_FORGIVE
                val fallRight = nx + o.width - RIDGE_PIT_EDGE_FORGIVE
                if (grounded && invulMs == 0L && hitObstacle == null && RIDGE_RUNNER_X > fallLeft && RIDGE_RUNNER_X < fallRight) {
                    hitObstacle = o
                }
                if (!o.resolved) {
                    if (landed && RIDGE_RUNNER_X >= fallRight && RIDGE_RUNNER_X <= fallRight + RIDGE_NEAR_MISS_PX) {
                        nearMissEvents++
                        o = o.copy(resolved = true)
                    } else if (nx + o.width <= runnerL) {
                        o = o.copy(resolved = true)
                    }
                }
            } else {
                if (overlapsX) {
                    val sep = verticalSeparation(o, h, hitH)
                    if (sep < 0f) {
                        if (invulMs == 0L && hitObstacle == null) hitObstacle = o
                        o = o.copy(minSep = -1f)
                    } else if (o.minSep >= 0f && sep < o.minSep) {
                        o = o.copy(minSep = sep)
                    }
                }
                if (!o.resolved && nx + o.width <= runnerL) {
                    if (o.minSep in 0f..RIDGE_NEAR_MISS_PX) nearMissEvents++
                    o = o.copy(resolved = true)
                }
            }
            obstacles.add(o)
        }

        // ---- Pickups ----
        var scoreGain = 0
        var combo = s.combo
        var comboMs = (s.comboMs - dtMs).coerceAtLeast(0L)
        if (comboMs == 0L && combo > 0) {
            combo -= 1
            comboMs = if (combo > 0) RIDGE_COMBO_STEP_MS else 0L
        }
        var shield = s.shield
        var pickupsCollected = s.pickupsCollected
        val pickups = ArrayList<RidgePickup>(s.pickups.size + 2)
        for (p0 in s.pickups) {
            val nx = p0.x - dx
            if (nx + RIDGE_PICKUP_SIZE < -OFFSCREEN_MARGIN) continue
            val hitsX = runnerL < nx + RIDGE_PICKUP_SIZE && runnerR > nx
            val hitsY = h < p0.heightPx + RIDGE_PICKUP_SIZE && h + hitH > p0.heightPx
            if (hitsX && hitsY) {
                pickupsCollected++
                when (p0.kind) {
                    RidgePickupKind.Shard -> scoreGain += RIDGE_SHARD_SCORE * (1 + combo)
                    RidgePickupKind.Shield -> shield = true
                }
                particles.burst(nx + 3f, RIDGE_GROUND_Y - p0.heightPx - 3f, 5, 34f, 8f, 60f, 300f, 1, ParticlePool.PARTICLE_PAPER)
            } else {
                pickups.add(p0.copy(x = nx))
            }
        }

        // ---- Near-misses ----
        var meterAfter = meter
        var bestCombo = s.bestCombo
        var nearMisses = s.nearMisses
        repeat(nearMissEvents) {
            combo = (combo + 1).coerceAtMost(RIDGE_COMBO_MAX)
            comboMs = RIDGE_COMBO_STEP_MS
            bestCombo = maxOf(bestCombo, combo)
            nearMisses++
            scoreGain += RIDGE_NEAR_MISS_SCORE * (1 + combo)
            meterAfter = (meterAfter + RIDGE_GLIDE_REFILL_NEAR_MISS).coerceAtMost(RIDGE_GLIDE_METER_MAX)
            particles.burst(RIDGE_RUNNER_X + 2f, RIDGE_GROUND_Y - h - hitH / 2f, 7, 60f, 20f, 120f, 320f, 2, ParticlePool.PARTICLE_PAPER)
        }

        // ---- Distance, score, level ----
        val nudgeScore = when (nudgeDir) {
            1 -> RIDGE_NUDGE_SCORE_FAST
            -1 -> RIDGE_NUDGE_SCORE_SLOW
            else -> 1f
        }
        scoreCarry += dx * nudgeScore * (1 + combo) / RIDGE_PX_PER_POINT
        val whole = scoreCarry.toInt()
        if (whole > 0) {
            scoreCarry -= whole
            scoreGain += whole
        }
        val distancePx = s.distancePx + dx
        var level = s.level
        var levelDistance = s.levelDistancePx + dx
        var levelUps = s.levelUps
        var newBanner = bannerMs
        var newFlash = flashMs
        var leveledUp = false
        if (levelDistance >= RIDGE_LEVEL_LENGTH_PX) {
            levelDistance -= RIDGE_LEVEL_LENGTH_PX
            level++
            levelUps++
            leveledUp = true
            scoreGain += RIDGE_LEVEL_UP_SCORE
            newBanner = RIDGE_LEVEL_BANNER_MS
            newFlash = maxOf(newFlash, RIDGE_LEVEL_FLASH_MS)
        }
        val stormEnded = s.level == level && s.level % RIDGE_STORM_EVERY == 0 &&
            s.levelDistancePx < RIDGE_STORM_LENGTH_PX && levelDistance >= RIDGE_STORM_LENGTH_PX

        // ---- Spawning ----
        var pending = s.pendingGapPx - dx
        var groups = s.groupsSpawned
        val nowSpec = levelSpec(level)
        if (leveledUp) pending = maxOf(pending, RIDGE_LEVEL_BREATHER_MS * nowSpec.speedPxPerSec / 1000f)
        if (stormEnded) pending = maxOf(pending, RIDGE_STORM_BREATHER_MS * nowSpec.speedPxPerSec / 1000f)
        if (pending <= 0f) {
            val storm = level % RIDGE_STORM_EVERY == 0 && levelDistance < RIDGE_STORM_LENGTH_PX
            pending = spawnGroup(nowSpec, storm, -pending, groups, obstacles, pickups, shield)
            groups++
        }

        // ---- Resolve a hit ----
        var lives = s.lives
        var hitFreeze = 0L
        var hitId = s.hitObstacleId
        var lastHit = s.lastHitKind
        var hits = s.hits
        var shake = shakeMs
        var flash = newFlash
        var vOut = v
        var hOut = h
        val hit = hitObstacle
        if (hit != null) {
            hits++
            lastHit = hit.kind
            combo = 0
            comboMs = 0L
            shake = RIDGE_SHAKE_MS
            flash = RIDGE_FLASH_MS
            particles.burst(RIDGE_RUNNER_X, RIDGE_GROUND_Y - h - hitH / 2f, 12, 90f, 30f, 240f, 480f, 2, ParticlePool.PARTICLE_INK)
            if (shield) {
                shield = false
                invulMs = RIDGE_SHIELD_INVULN_MS
                // The shield eats the hazard outright; no freeze, no life lost.
                obstacles.removeAll { it.id == hit.id }
            } else {
                lives--
                invulMs = RIDGE_INVULN_MS
                hitFreeze = RIDGE_HIT_FREEZE_MS
                hitId = hit.id
                if (hit.kind == ObstacleKind.Pit) { hOut = 0f; vOut = 0f }
            }
        }

        state = s.copy(
            score = s.score + scoreGain,
            distancePx = distancePx,
            level = level,
            levelDistancePx = levelDistance,
            lives = lives,
            heightPx = hOut,
            velY = vOut,
            jumpAgeMs = jumpAge,
            jumpBufferMs = buffer,
            duckMs = duckMs,
            fastFalling = fastFall,
            gliding = gliding,
            glideMeter = meterAfter,
            nudgeDir = nudgeDir,
            nudgeMs = nudgeMs,
            combo = combo,
            comboMs = comboMs,
            bestCombo = bestCombo,
            shield = shield,
            invulMs = invulMs,
            hitFreezeMs = hitFreeze,
            hitObstacleId = hitId,
            lastHitKind = lastHit,
            obstacles = obstacles,
            pickups = pickups,
            pendingGapPx = pending,
            groupsSpawned = groups,
            animMs = animMs,
            shakeMs = shake,
            flashMs = flash,
            levelBannerMs = newBanner,
            jumpsMade = jumps,
            nearMisses = nearMisses,
            hits = hits,
            pickupsCollected = pickupsCollected,
            levelUps = levelUps,
        )
    }

    /** World stays frozen on the killing collision; when it ends the run either
     *  continues (invulnerability starts counting) or goes GameOver, once. */
    private fun tickFreeze(s: RidgeRunnerState, dtMs: Long, shakeMs: Long, flashMs: Long, bannerMs: Long) {
        val freeze = s.hitFreezeMs - dtMs
        if (freeze > 0L) {
            state = s.copy(hitFreezeMs = freeze, shakeMs = shakeMs, flashMs = flashMs, levelBannerMs = bannerMs)
            return
        }
        val remaining = s.obstacles.filterNot { it.id == s.hitObstacleId }
        state = s.copy(
            hitFreezeMs = 0L,
            hitObstacleId = -1,
            obstacles = remaining,
            shakeMs = shakeMs,
            flashMs = flashMs,
            levelBannerMs = bannerMs,
            phase = if (s.lives <= 0) RidgeRunnerPhase.GameOver else s.phase,
        )
    }

    private fun startJump(s: RidgeRunnerState): RidgeRunnerState = s.copy(
        velY = RIDGE_JUMP_VELOCITY,
        jumpAgeMs = 0L,
        jumpBufferMs = 0L,
        duckMs = 0L,
        aHeld = true,
        fastFalling = false,
        jumpsMade = s.jumpsMade + 1,
    )

    /**
     * Places one hazard group (optionally a pair) and pickups at the spawn
     * edge, offset back by [overshoot] so a big frame doesn't bunch spawns.
     * Returns the scroll needed before the next group.
     */
    private fun spawnGroup(
        spec: LevelSpec,
        storm: Boolean,
        overshoot: Float,
        groupIndex: Int,
        obstacles: ArrayList<Obstacle>,
        pickups: ArrayList<RidgePickup>,
        shieldActive: Boolean,
    ): Float {
        val speed = spec.speedPxPerSec
        val startX = RIDGE_SPAWN_X - overshoot
        val kind = spec.kinds[randomInt(spec.kinds.size)]
        val width = widthOf(kind, speed)
        obstacles.add(Obstacle(nextId++, kind, startX, width))
        var groupRight = startX + width

        if (kind != ObstacleKind.Pit && spec.pairPercent > 0 && randomInt(100) < spec.pairPercent) {
            val pairKinds = spec.kinds.filter { it != ObstacleKind.Pit }
            val second = pairKinds[randomInt(pairKinds.size)]
            val x2 = groupRight + RIDGE_PAIR_GAP_MS * speed / 1000f
            val w2 = widthOf(second, speed)
            obstacles.add(Obstacle(nextId++, second, x2, w2))
            groupRight = x2 + w2
        }

        // Pickups: greedy shards ride above rocks and along pit arcs.
        if (randomInt(100) < RIDGE_SHARD_CHANCE_PERCENT) {
            when (kind) {
                ObstacleKind.Rock ->
                    pickups.add(RidgePickup(nextId++, RidgePickupKind.Shard, startX + width / 2f - RIDGE_PICKUP_SIZE / 2f, 22f))
                ObstacleKind.Pit -> {
                    pickups.add(RidgePickup(nextId++, RidgePickupKind.Shard, startX + width * 0.35f, 14f))
                    pickups.add(RidgePickup(nextId++, RidgePickupKind.Shard, startX + width * 0.65f, 14f))
                }
                else -> Unit
            }
        }

        val gapMin = if (storm) RIDGE_STORM_GAP_MIN_MS else spec.gapMinMs
        val gapMax = if (storm) RIDGE_STORM_GAP_MAX_MS else spec.gapMaxMs
        val gapMs = gapMin + randomInt((gapMax - gapMin + 1).toInt())
        val gapPx = gapMs * speed / 1000f

        if ((groupIndex + 1) % RIDGE_SHIELD_EVERY_GROUPS == 0 && !shieldActive) {
            pickups.add(RidgePickup(nextId++, RidgePickupKind.Shield, groupRight + gapPx / 2f, 2f))
        }
        return groupRight - startX + gapPx - overshoot
    }

    private fun widthOf(kind: ObstacleKind, speed: Float): Float = when (kind) {
        ObstacleKind.Rock -> RIDGE_ROCK_W
        ObstacleKind.Branch -> RIDGE_BRANCH_W
        ObstacleKind.Bat -> RIDGE_BAT_W
        ObstacleKind.Pit -> RIDGE_PIT_WIDTH_MS * speed / 1000f
    }

    /** Vertical gap between the runner box and the hazard span: positive = clear,
     *  negative = overlapping (a hit). */
    private fun verticalSeparation(o: Obstacle, feet: Float, boxH: Float): Float {
        val bottom: Float
        val top: Float
        when (o.kind) {
            ObstacleKind.Rock -> { bottom = 0f; top = RIDGE_ROCK_H }
            ObstacleKind.Branch -> { bottom = RIDGE_BRANCH_BOTTOM; top = RIDGE_BRANCH_TOP }
            ObstacleKind.Bat -> { bottom = ridgeBatBottom(o.phaseMs); top = bottom + RIDGE_BAT_H }
            ObstacleKind.Pit -> return Float.MAX_VALUE
        }
        val runnerTop = feet + boxH
        return when {
            runnerTop <= bottom -> bottom - runnerTop
            feet >= top -> feet - top
            else -> -1f
        }
    }

    private fun emitDust(x: Float, y: Float, count: Int) {
        particles.burst(x - 3f, y - 1f, count, 26f, 12f, 90f, 320f, 1, ParticlePool.PARTICLE_INK)
    }

    /** Test-only escape hatch to pin situations honest play can't set up exactly. */
    internal fun forceForTest(
        obstacles: List<Obstacle>? = null,
        pickups: List<RidgePickup>? = null,
        lives: Int? = null,
        heightPx: Float? = null,
        velY: Float? = null,
        glideMeter: Float? = null,
        invulMs: Long? = null,
        combo: Int? = null,
        comboMs: Long? = null,
        shield: Boolean? = null,
        level: Int? = null,
        levelDistancePx: Float? = null,
        pendingGapPx: Float? = null,
        aHeld: Boolean? = null,
        duckMs: Long? = null,
        jumpAgeMs: Long? = null,
        score: Int? = null,
    ) {
        state = state.copy(
            obstacles = obstacles ?: state.obstacles,
            pickups = pickups ?: state.pickups,
            lives = lives ?: state.lives,
            heightPx = heightPx ?: state.heightPx,
            velY = velY ?: state.velY,
            glideMeter = glideMeter ?: state.glideMeter,
            invulMs = invulMs ?: state.invulMs,
            combo = combo ?: state.combo,
            comboMs = comboMs ?: state.comboMs,
            shield = shield ?: state.shield,
            level = level ?: state.level,
            levelDistancePx = levelDistancePx ?: state.levelDistancePx,
            pendingGapPx = pendingGapPx ?: state.pendingGapPx,
            aHeld = aHeld ?: state.aHeld,
            duckMs = duckMs ?: state.duckMs,
            jumpAgeMs = jumpAgeMs ?: state.jumpAgeMs,
            score = score ?: state.score,
        )
    }

    private fun initialState(): RidgeRunnerState = RidgeRunnerState(
        score = 0,
        distancePx = 0f,
        level = 1,
        levelDistancePx = 0f,
        lives = RIDGE_START_LIVES,
        heightPx = 0f,
        velY = 0f,
        aHeld = false,
        jumpAgeMs = 0L,
        jumpBufferMs = 0L,
        duckMs = 0L,
        fastFalling = false,
        gliding = false,
        glideMeter = RIDGE_GLIDE_METER_MAX,
        nudgeDir = 0,
        nudgeMs = 0L,
        combo = 0,
        comboMs = 0L,
        bestCombo = 0,
        shield = false,
        invulMs = 0L,
        hitFreezeMs = 0L,
        hitObstacleId = -1,
        lastHitKind = null,
        obstacles = emptyList(),
        pickups = emptyList(),
        pendingGapPx = RIDGE_FIRST_GAP_MS * levelSpec(1).speedPxPerSec / 1000f,
        groupsSpawned = 0,
        animMs = 0L,
        shakeMs = 0L,
        flashMs = 0L,
        levelBannerMs = 0L,
        jumpsMade = 0,
        nearMisses = 0,
        hits = 0,
        pickupsCollected = 0,
        levelUps = 0,
    )

    private companion object {
        /** Sprites need to fully leave the screen before they are dropped. */
        const val OFFSCREEN_MARGIN = 24f
        const val GLIDE_PUFF_MS = 120L
        const val RUN_DUST_MS = 150L
    }
}
