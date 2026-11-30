package com.jasmeet.pixeldrop.ridgerunner

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class RidgeRunnerEngineTest {
    private fun engine() = RidgeRunnerEngine(randomInt = { 0 })

    /** Runs [totalMs] of simulation in [stepMs] slices (each within the 100 ms clamp). */
    private fun run(engine: RidgeRunnerEngine, totalMs: Long, stepMs: Long = 10L) {
        repeat((totalMs / stepMs).toInt()) { engine.tick(stepMs) }
    }

    /** A rock sitting on the runner's column. */
    private fun rockOnRunner(id: Int = 1, x: Float = RIDGE_RUNNER_X - 4f) =
        Obstacle(id, ObstacleKind.Rock, x, RIDGE_ROCK_W)

    /** Engine with spawning parked far away so tests only see what they place. */
    private fun quietEngine(): RidgeRunnerEngine = engine().also { it.forceForTest(pendingGapPx = 1_000_000f) }

    private fun maxSpeed() = RIDGE_LEVELS.last().speedPxPerSec * (1f + RIDGE_NUDGE_SPEED_FRACTION)

    @Test fun `fresh run has three lives level one full glide meter and is running`() {
        val s = engine().state
        assertEquals(3, s.lives); assertEquals(1, s.level); assertEquals(RIDGE_GLIDE_METER_MAX, s.glideMeter, 0f)
        assertEquals(RidgeRunnerPhase.Running, s.phase); assertTrue(s.grounded)
    }

    @Test fun `full hold jump reaches the physics apex and lands after the air time`() {
        val e = quietEngine()
        e.forceForTest(glideMeter = 0f) // no glide, pure ballistic arc
        assertTrue(e.pressJump())
        var apex = 0f
        var ms = 0L
        while (!e.state.grounded || ms == 0L) {
            e.tick(5); ms += 5
            apex = maxOf(apex, e.state.heightPx)
            if (ms > 2_000) break
        }
        val expectedApex = RIDGE_JUMP_VELOCITY * RIDGE_JUMP_VELOCITY / (2f * RIDGE_GRAVITY)
        assertEquals(expectedApex, apex, 1.5f)
        assertEquals(RIDGE_JUMP_AIR_MS, ms.toFloat(), 40f)
    }

    @Test fun `releasing A early gives a lower jump than holding`() {
        fun apexWith(releaseAfterMs: Long?): Float {
            val e = quietEngine()
            e.forceForTest(glideMeter = 0f)
            e.pressJump()
            var apex = 0f
            var t = 0L
            while (t < 1_500L) {
                e.tick(5); t += 5
                if (releaseAfterMs != null && t == releaseAfterMs) e.releaseJump()
                apex = maxOf(apex, e.state.heightPx)
                if (e.state.grounded) break
            }
            return apex
        }
        val full = apexWith(null)
        val tap = apexWith(70L)
        assertTrue("tap $tap should be well below full $full", tap < full - 5f)
        assertTrue("a tap must still clear a rock ($tap)", tap > RIDGE_ROCK_H + 4f)
    }

    @Test fun `jump is accepted only on the ground and never while paused or game over`() {
        val e = quietEngine()
        assertTrue(e.pressJump())
        assertFalse("second press in the air is not a new jump", e.pressJump())
        assertEquals(1, e.state.jumpsMade)

        val paused = quietEngine()
        paused.pause()
        val before = paused.state
        assertFalse(paused.pressJump()); assertFalse(paused.duck()); assertFalse(paused.nudge(1))
        assertEquals(before, paused.state)

        val dead = quietEngine()
        dead.forceForTest(lives = 1, obstacles = listOf(rockOnRunner()))
        run(dead, 600)
        assertTrue(dead.isGameOver())
        val over = dead.state
        assertFalse(dead.pressJump()); assertFalse(dead.duck()); assertFalse(dead.nudge(-1))
        assertEquals(over, dead.state)
    }

    @Test fun `a press just before landing while held jumps on touch down`() {
        val e = quietEngine()
        e.forceForTest(heightPx = 2f, velY = -100f, glideMeter = 0f)
        assertFalse(e.pressJump())
        run(e, 60, 5)
        assertEquals(1, e.state.jumpsMade)
        assertTrue(e.state.velY > 0f || e.state.heightPx > 0f)
    }

    @Test fun `holding A while falling glides slower and burns the meter`() {
        val glide = quietEngine().also { it.forceForTest(heightPx = 60f, velY = -200f, aHeld = true) }
        glide.tick(16)
        assertTrue(glide.state.gliding)
        assertEquals(-RIDGE_GLIDE_FALL, glide.state.velY, 0.01f)
        assertTrue(glide.state.glideMeter < RIDGE_GLIDE_METER_MAX)

        val drop = quietEngine().also { it.forceForTest(heightPx = 60f, velY = -200f, aHeld = false) }
        drop.tick(16)
        assertFalse(drop.state.gliding)
        assertTrue(drop.state.velY < -200f)
        assertEquals(RIDGE_GLIDE_METER_MAX, drop.state.glideMeter, 0f)
    }

    @Test fun `glide stops when the meter runs dry and never goes negative`() {
        val e = quietEngine()
        e.forceForTest(heightPx = 200f, velY = 0f, aHeld = true, glideMeter = 1f)
        run(e, 200)
        assertEquals(0f, e.state.glideMeter, 0f)
        assertFalse(e.state.gliding)
        assertTrue(e.state.velY < -RIDGE_GLIDE_FALL)
    }

    @Test fun `releasing A ends the glide`() {
        val e = quietEngine()
        e.forceForTest(heightPx = 100f, velY = 0f, aHeld = true)
        run(e, 50)
        assertTrue(e.state.gliding)
        e.releaseJump()
        e.tick(16)
        assertFalse(e.state.gliding)
    }

    @Test fun `a tight pass refills the glide meter scores and raises the combo`() {
        val e = quietEngine()
        // Gliding just above a rock: closest approach is a couple of pixels.
        e.forceForTest(
            heightPx = 16f, velY = 0f, aHeld = true, glideMeter = 10f,
            obstacles = listOf(Obstacle(1, ObstacleKind.Rock, RIDGE_RUNNER_X - 2f, RIDGE_ROCK_W)),
        )
        var guard = 0
        while (e.state.nearMisses == 0 && guard++ < 100) e.tick(10)
        assertEquals(1, e.state.nearMisses)
        assertEquals(1, e.state.combo)
        assertEquals(3, e.state.lives)
        assertTrue("meter ${e.state.glideMeter}", e.state.glideMeter > 25f)
        assertTrue(e.state.score >= RIDGE_NEAR_MISS_SCORE)
    }

    @Test fun `a wide berth over a rock is not a near miss`() {
        val e = quietEngine()
        e.forceForTest(
            heightPx = 26f, velY = 0f, aHeld = true,
            obstacles = listOf(Obstacle(1, ObstacleKind.Rock, RIDGE_RUNNER_X - 2f, RIDGE_ROCK_W)),
        )
        run(e, 400)
        assertEquals(0, e.state.nearMisses); assertEquals(3, e.state.lives)
    }

    @Test fun `hitting a rock costs a life freezes the world then grants invulnerability`() {
        val e = quietEngine()
        e.forceForTest(obstacles = listOf(rockOnRunner()))
        e.tick(16)
        assertEquals(2, e.state.lives)
        assertEquals(RIDGE_HIT_FREEZE_MS, e.state.hitFreezeMs)
        assertEquals(RunnerPose.Hit, e.state.pose())
        val distance = e.state.distancePx
        e.tick(100); e.tick(100)
        assertEquals("world frozen on the collision", distance, e.state.distancePx, 0f)
        e.tick(100)
        assertEquals(0L, e.state.hitFreezeMs)
        assertEquals(RIDGE_INVULN_MS, e.state.invulMs)
        assertTrue("killer removed after the freeze", e.state.obstacles.none { it.id == 1 })
        e.tick(100)
        assertEquals(RIDGE_INVULN_MS - 100, e.state.invulMs)
    }

    @Test fun `no hit lands while invulnerable`() {
        val e = quietEngine()
        e.forceForTest(invulMs = 1_000L, obstacles = listOf(rockOnRunner()))
        run(e, 300)
        assertEquals(3, e.state.lives); assertEquals(0, e.state.hits)
    }

    @Test fun `a shield absorbs one hit without costing a life`() {
        val e = quietEngine()
        e.forceForTest(shield = true, obstacles = listOf(rockOnRunner()))
        e.tick(16)
        assertEquals(3, e.state.lives); assertFalse(e.state.shield)
        assertEquals(0L, e.state.hitFreezeMs)
        assertEquals(RIDGE_SHIELD_INVULN_MS, e.state.invulMs)
        assertTrue(e.state.obstacles.isEmpty())
    }

    @Test fun `losing the last life ends the game exactly once after the freeze`() {
        val e = quietEngine()
        e.forceForTest(lives = 1, obstacles = listOf(rockOnRunner()))
        e.tick(16)
        assertEquals(0, e.state.lives)
        assertEquals("still showing the killing collision", RidgeRunnerPhase.Running, e.state.phase)
        run(e, 400, 20)
        assertTrue(e.isGameOver())
        val over = e.state
        run(e, 1_000)
        assertEquals("nothing changes after game over", over, e.state)
        assertEquals(1, e.state.hits)
        assertEquals(ObstacleKind.Rock, e.state.lastHitKind)
    }

    @Test fun `ducking passes under a branch and standing hits it`() {
        val branch = Obstacle(1, ObstacleKind.Branch, RIDGE_RUNNER_X - 6f, RIDGE_BRANCH_W)
        val ducker = quietEngine()
        ducker.forceForTest(obstacles = listOf(branch))
        assertTrue(ducker.duck())
        assertTrue(ducker.state.isDucking)
        repeat(40) { ducker.duck(); ducker.tick(10) } // the shell's auto-repeat keeps the latch alive
        assertEquals(3, ducker.state.lives)

        val stander = quietEngine()
        stander.forceForTest(obstacles = listOf(branch))
        stander.tick(16)
        assertEquals(2, stander.state.lives)
    }

    @Test fun `duck in the air fast falls and cancels the glide`() {
        val e = quietEngine()
        e.forceForTest(heightPx = 60f, velY = 0f, aHeld = true)
        run(e, 30)
        assertTrue(e.state.gliding)
        assertTrue(e.duck())
        assertEquals(-RIDGE_FAST_FALL, e.state.velY, 0.01f)
        e.tick(16)
        assertFalse(e.state.gliding)
    }

    @Test fun `duck latch expires when the button is no longer repeating`() {
        val e = quietEngine()
        e.duck()
        run(e, RIDGE_DUCK_HOLD_MS + 50)
        assertFalse(e.state.isDucking)
    }

    @Test fun `speed nudge changes scroll speed and distance score then expires`() {
        fun distanceAfter(dir: Int): Float {
            val e = quietEngine()
            if (dir != 0) e.nudge(dir)
            run(e, 250)
            return e.state.distancePx
        }
        val base = distanceAfter(0)
        assertEquals(base * (1f + RIDGE_NUDGE_SPEED_FRACTION), distanceAfter(1), 0.5f)
        assertEquals(base * (1f - RIDGE_NUDGE_SPEED_FRACTION), distanceAfter(-1), 0.5f)

        val e = quietEngine()
        e.nudge(1)
        run(e, RIDGE_NUDGE_HOLD_MS + 50)
        assertEquals(0, e.state.nudgeDir)

        val fast = quietEngine().also { it.nudge(1); run(it, 300) }
        val slow = quietEngine().also { it.nudge(-1); run(it, 300) }
        assertTrue(fast.state.score > slow.state.score)
    }

    @Test fun `a pit cannot be crossed by jumping alone but can with a glide`() {
        fun pitRun(meter: Float, hold: Boolean): Int {
            val e = quietEngine()
            e.forceForTest(level = 3, glideMeter = meter)
            val width = RIDGE_PIT_WIDTH_MS * levelSpec(3).speedPxPerSec / 1000f
            e.forceForTest(obstacles = listOf(Obstacle(1, ObstacleKind.Pit, RIDGE_RUNNER_X + 12f, width)))
            e.pressJump()
            if (!hold) e.releaseJump()
            run(e, 2_500, 5)
            return e.state.lives
        }
        assertEquals("jump + glide clears the pit", 3, pitRun(RIDGE_GLIDE_METER_MAX, hold = true))
        assertEquals("jump alone falls in", 2, pitRun(0f, hold = true))
        assertEquals("a tap falls in", 2, pitRun(RIDGE_GLIDE_METER_MAX, hold = false))
    }

    @Test fun `first hazard spawns off screen so its edge warning can show`() {
        val e = engine()
        var guard = 0
        while (e.state.obstacles.isEmpty() && guard++ < 1_000) e.tick(16)
        val first = e.state.obstacles.first()
        assertTrue("spawned at x=${first.x}", first.x > RIDGE_WORLD_W)
    }

    @Test fun `level one only ever spawns rocks`() {
        val e = RidgeRunnerEngine(randomInt = Random(11)::nextInt)
        e.forceForTest(lives = 1_000)
        val seen = mutableSetOf<ObstacleKind>()
        repeat(1_000) {
            e.tick(20)
            if (e.state.level == 1) e.state.obstacles.forEach { seen += it.kind }
        }
        assertEquals(setOf(ObstacleKind.Rock), seen)
    }

    @Test fun `reaction window at the fastest speed and nudge stays above the minimum`() {
        for (spec in RIDGE_LEVELS) {
            val speed = spec.speedPxPerSec * (1f + RIDGE_NUDGE_SPEED_FRACTION)
            val windowMs = (RIDGE_SPAWN_X - RIDGE_RUNNER_X - RIDGE_RUNNER_HALF_W) / speed * 1000f
            assertTrue("window $windowMs ms at ${spec.speedPxPerSec}", windowMs >= RIDGE_MIN_REACTION_MS)
        }
        val fastest = (RIDGE_SPAWN_X - RIDGE_RUNNER_X - RIDGE_RUNNER_HALF_W) / maxSpeed() * 1000f
        assertTrue(fastest >= RIDGE_MIN_REACTION_MS)
    }

    @Test fun `every spawn gap leaves time to land and react even at the fastest nudge`() {
        val needMs = RIDGE_JUMP_AIR_MS + RIDGE_MIN_REACTION_MS
        val fastestFactor = 1f + RIDGE_NUDGE_SPEED_FRACTION
        val gaps = RIDGE_LEVELS.flatMap { listOf(it.gapMinMs, it.gapMaxMs) } +
            listOf(RIDGE_STORM_GAP_MIN_MS, RIDGE_STORM_GAP_MAX_MS, RIDGE_PAIR_GAP_MS)
        for (gap in gaps) {
            assertTrue("gap $gap", gap >= RIDGE_MIN_FAIR_GAP_MS)
            assertTrue("gap $gap shrinks to ${gap / fastestFactor}", gap / fastestFactor >= needMs)
        }
    }

    @Test fun `pits are wide enough to need a glide yet always answerable`() {
        val riseS = RIDGE_JUMP_VELOCITY / RIDGE_GRAVITY
        val apex = RIDGE_JUMP_VELOCITY * RIDGE_JUMP_VELOCITY / (2f * RIDGE_GRAVITY)
        val glideAirMs = (riseS + apex / RIDGE_GLIDE_FALL) * 1000f
        for (spec in RIDGE_LEVELS.filter { ObstacleKind.Pit in it.kinds }) {
            val width = RIDGE_PIT_WIDTH_MS * spec.speedPxPerSec / 1000f
            val fallZone = width - 2f * RIDGE_PIT_EDGE_FORGIVE
            val nominalMs = fallZone / spec.speedPxPerSec * 1000f
            val slowestMs = fallZone / (spec.speedPxPerSec * (1f - RIDGE_NUDGE_SPEED_FRACTION)) * 1000f
            assertTrue("jump alone must not cross ($nominalMs)", nominalMs > RIDGE_JUMP_AIR_MS)
            assertTrue("glide must cross ($slowestMs)", slowestMs <= glideAirMs - 100f)
        }
    }

    @Test fun `difficulty is monotonic and capped at the last row`() {
        for (i in 1 until RIDGE_LEVELS.size) {
            val a = RIDGE_LEVELS[i - 1]; val b = RIDGE_LEVELS[i]
            assertTrue(b.speedPxPerSec >= a.speedPxPerSec)
            assertTrue(b.gapMinMs <= a.gapMinMs); assertTrue(b.gapMaxMs <= a.gapMaxMs)
            assertTrue(b.pairPercent >= a.pairPercent)
            assertTrue(b.kinds.containsAll(a.kinds))
        }
        assertEquals(RIDGE_LEVELS.last(), levelSpec(RIDGE_MAX_LEVEL))
        assertEquals(RIDGE_LEVELS.last(), levelSpec(99))
        assertEquals(listOf(ObstacleKind.Rock), levelSpec(1).kinds)
        assertTrue(ObstacleKind.Branch in levelSpec(2).kinds)
        assertTrue(ObstacleKind.Pit in levelSpec(3).kinds)
        assertTrue(ObstacleKind.Bat in levelSpec(5).kinds)
        assertEquals(0, levelSpec(5).pairPercent); assertTrue(levelSpec(6).pairPercent > 0)
    }

    @Test fun `every fourth level opens with a ridge storm that then ends`() {
        val e = quietEngine()
        e.forceForTest(level = 3, levelDistancePx = 0f)
        assertFalse(e.state.stormActive)
        e.forceForTest(level = 4, levelDistancePx = 0f)
        assertTrue(e.state.stormActive)
        e.forceForTest(levelDistancePx = RIDGE_STORM_LENGTH_PX + 1f)
        assertFalse(e.state.stormActive)
        e.forceForTest(level = 8, levelDistancePx = 10f)
        assertTrue(e.state.stormActive)
    }

    @Test fun `storm gaps are denser than the level row but stay fair`() {
        assertTrue(RIDGE_STORM_GAP_MAX_MS < levelSpec(4).gapMaxMs)
        assertTrue(RIDGE_STORM_GAP_MIN_MS >= RIDGE_MIN_FAIR_GAP_MS)
    }

    @Test fun `finishing a level raises the level pays a bonus and stretches the next gap`() {
        val e = quietEngine()
        e.forceForTest(levelDistancePx = RIDGE_LEVEL_LENGTH_PX - 1f, pendingGapPx = 5f)
        e.tick(50)
        assertEquals(2, e.state.level); assertEquals(1, e.state.levelUps)
        assertTrue(e.state.score >= RIDGE_LEVEL_UP_SCORE)
        assertTrue(e.state.levelBannerMs > 0L)
        val breatherPx = RIDGE_LEVEL_BREATHER_MS * levelSpec(2).speedPxPerSec / 1000f
        assertTrue("pending ${e.state.pendingGapPx}", e.state.pendingGapPx >= breatherPx - 10f)
        assertTrue("no hazard spawned during the breather", e.state.obstacles.isEmpty())
    }

    @Test fun `combo decays one step when its window lapses and resets on a hit`() {
        val e = quietEngine()
        e.forceForTest(combo = 3, comboMs = 100L)
        e.tick(60); e.tick(60)
        assertEquals(2, e.state.combo)
        assertEquals(RIDGE_COMBO_STEP_MS, e.state.comboMs)

        e.forceForTest(combo = 4, obstacles = listOf(rockOnRunner()))
        e.tick(16)
        assertEquals(0, e.state.combo)
    }

    @Test fun `combo multiplier scales distance points`() {
        val plain = quietEngine().also { run(it, 1_000) }
        val combo = quietEngine().also { it.forceForTest(combo = RIDGE_COMBO_MAX, comboMs = 60_000L); run(it, 1_000) }
        assertTrue("${combo.state.score} vs ${plain.state.score}", combo.state.score >= plain.state.score * 5)
    }

    @Test fun `shard pays points times the multiplier and a shield pickup arms the shield`() {
        val e = quietEngine()
        e.forceForTest(
            combo = 1, comboMs = 60_000L,
            pickups = listOf(
                RidgePickup(1, RidgePickupKind.Shard, RIDGE_RUNNER_X - 2f, 2f),
                RidgePickup(2, RidgePickupKind.Shield, RIDGE_RUNNER_X - 2f, 2f),
            ),
        )
        e.tick(16)
        assertEquals(2, e.state.pickupsCollected)
        assertTrue(e.state.score >= RIDGE_SHARD_SCORE * 2)
        assertTrue(e.state.shield)
        assertTrue(e.state.pickups.isEmpty())
    }

    @Test fun `pause freezes timers particles and the world and resume continues`() {
        val e = quietEngine()
        e.pressJump(); run(e, 100)
        e.forceForTest(obstacles = listOf(Obstacle(1, ObstacleKind.Rock, 120f, RIDGE_ROCK_W)))
        e.pause()
        val before = e.state
        val particles = e.particles.activeCount()
        run(e, 2_000)
        assertEquals(before, e.state)
        assertEquals(particles, e.particles.activeCount())
        e.resume()
        e.tick(50)
        assertNotEquals(before, e.state)
    }

    @Test fun `animation frames advance from simulation time only`() {
        val e = quietEngine()
        val frames = mutableSetOf<Int>()
        repeat(60) { e.tick(20); frames += e.state.runFrame() }
        assertEquals(setOf(0, 1, 2, 3), frames)
        e.pause()
        val frame = e.state.runFrame()
        run(e, 1_000)
        assertEquals(frame, e.state.runFrame())
    }

    @Test fun `pose follows rise fall glide duck and run`() {
        val e = quietEngine()
        assertEquals(RunnerPose.Run, e.state.pose())
        e.duck(); assertEquals(RunnerPose.Duck, e.state.pose())
        val jumper = quietEngine()
        jumper.pressJump(); jumper.tick(20)
        assertEquals(RunnerPose.Rise, jumper.state.pose())
        jumper.forceForTest(velY = -50f, glideMeter = 0f, aHeld = false, heightPx = 20f)
        jumper.tick(20)
        assertEquals(RunnerPose.Fall, jumper.state.pose())
        val glider = quietEngine()
        glider.forceForTest(heightPx = 40f, velY = -10f, aHeld = true)
        glider.tick(20)
        assertEquals(RunnerPose.Glide, glider.state.pose())
    }

    @Test fun `tick delta is clamped to one hundred milliseconds`() {
        val e = quietEngine()
        e.tick(10_000)
        assertEquals(RIDGE_MAX_DELTA_MS, e.state.animMs)
        assertTrue(e.state.distancePx <= levelSpec(1).speedPxPerSec * 0.1f + 0.01f)
    }

    @Test fun `reset returns to a state equal to a fresh engine and clears particles`() {
        val e = engine()
        e.pressJump(); run(e, 800)
        e.forceForTest(obstacles = listOf(rockOnRunner()))
        run(e, 600)
        assertTrue(e.particles.activeCount() > 0)
        e.reset()
        assertEquals(engine().state, e.state)
        assertEquals(0, e.particles.activeCount())
    }

    @Test fun `same injected random and inputs give identical runs`() {
        fun play(): RidgeRunnerState {
            val e = RidgeRunnerEngine(randomInt = Random(7)::nextInt)
            e.forceForTest(lives = 50)
            repeat(600) { i ->
                if (i % 40 == 0) e.pressJump()
                if (i % 40 == 15) e.releaseJump()
                if (i % 90 == 0) e.duck()
                e.tick(16)
            }
            return e.state
        }
        assertEquals(play(), play())
    }

    @Test fun `particle pool never exceeds capacity recycles the oldest and clears`() {
        val pool = ParticlePool(8)
        repeat(20) { pool.emit(it.toFloat(), 0f, 0f, 0f, 0f, 500f, 1, ParticlePool.PARTICLE_INK) }
        assertEquals(8, pool.activeCount())
        assertTrue("oldest recycled", pool.x.all { it >= 12f })
        pool.step(1f)
        assertEquals(0, pool.activeCount())
        pool.emit(1f, 1f, 0f, 0f, 0f, 500f, 1, ParticlePool.PARTICLE_PAPER)
        pool.clear()
        assertEquals(0, pool.activeCount())
    }
}
