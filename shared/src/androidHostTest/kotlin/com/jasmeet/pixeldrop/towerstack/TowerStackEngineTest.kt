package com.jasmeet.pixeldrop.towerstack

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class TowerStackEngineTest {
    private fun engine(random: (Int) -> Int = { 0 }) = TowerStackEngine(random)

    private fun run(e: TowerStackEngine, totalMs: Long, stepMs: Long = 10L) {
        repeat((totalMs / stepMs).toInt()) { e.tick(stepMs) }
    }

    private fun settle(e: TowerStackEngine) = run(e, TS_SETTLE_MS + 40L)

    /** Places the swinging block [offset] px (centre to centre) off the tower top and drops it. */
    private fun TowerStackEngine.drop(offset: Float): Boolean {
        val s = state
        val b = s.block
        if (b != null) forceForTest(blockX = s.topX + s.topWidth / 2f + offset - b.width / 2f)
        val ok = pressDrop()
        releaseDrop()
        return ok
    }

    private fun TowerStackEngine.dropAndSettle(offset: Float): Boolean = drop(offset).also { settle(this) }

    private val tol1 get() = perfectTolerance(1)

    // ---- Basics ----

    @Test fun `fresh run is running with a swinging block on floor one`() {
        val s = engine().state
        assertEquals(TowerStackPhase.Running, s.phase)
        assertEquals(0, s.floors); assertEquals(0, s.score); assertEquals(0, s.streak)
        assertEquals(TowerStage.Swinging, s.stage)
        assertEquals(1, s.block!!.floor); assertEquals(TS_START_W, s.block!!.width, 0f)
        assertEquals(TS_BASE_X, s.topX, 0f); assertEquals(TS_BASE_W, s.topWidth, 0f)
    }

    @Test fun `blocks spawn from alternating edges`() {
        val e = engine()
        assertEquals(1, e.state.block!!.dir); assertEquals(0f, e.state.block!!.x, 0f)
        e.dropAndSettle(0f)
        val b = e.state.block!!
        assertEquals(2, b.floor); assertEquals(-1, b.dir)
        assertEquals(TS_FIELD_W - b.width, b.x, 3f)
    }

    @Test fun `drop is rejected while the block settles and accepted again once swinging`() {
        val e = engine()
        assertTrue(e.drop(0f))
        assertEquals(TowerStage.Settling, e.state.stage)
        assertFalse(e.drop(0f))
        assertEquals(1, e.state.drops)
        settle(e)
        assertEquals(TowerStage.Swinging, e.state.stage)
        assertTrue(e.drop(0f))
        assertEquals(2, e.state.drops)
    }

    // ---- Trim math ----

    @Test fun `a drop within tolerance is perfect keeps its width and snaps onto the tower`() {
        val e = engine()
        assertTrue(e.drop(tol1 - 0.1f))
        val s = e.state
        assertEquals(DropOutcome.Perfect, s.lastOutcome)
        assertEquals(1, s.streak); assertEquals(1, s.perfects); assertEquals(0, s.trims)
        val top = s.tower.last()
        assertEquals(TS_START_W, top.width, 0f)
        assertEquals(TS_BASE_X, top.x, 0.001f) // snapped exactly onto the slab
        assertEquals(0f, s.lastTrimPx, 0f)
        assertEquals(0, e.pieces.activeCount())
    }

    @Test fun `just outside tolerance trims instead`() {
        val e = engine()
        e.drop(tol1 + 0.5f)
        assertEquals(DropOutcome.Trimmed, e.state.lastOutcome)
        assertEquals(TS_START_W - (tol1 + 0.5f), e.state.tower.last().width, 0.001f)
    }

    @Test fun `right overhang is trimmed and falls away`() {
        val e = engine()
        e.drop(10f)
        val top = e.state.tower.last()
        assertEquals(34f, top.width, 0.001f)
        assertEquals(TS_BASE_X + 10f, top.x, 0.001f)
        assertEquals(10f, e.state.lastTrimPx, 0.001f)
        assertEquals(10f / 44f, e.state.lastTrimFraction, 0.001f)
        assertEquals(1, e.pieces.activeCount())
        assertEquals(1, e.state.trims)
    }

    @Test fun `left overhang is trimmed and keeps the slab edge`() {
        val e = engine()
        e.drop(-10f)
        val top = e.state.tower.last()
        assertEquals(34f, top.width, 0.001f)
        assertEquals(TS_BASE_X, top.x, 0.001f)
        assertEquals(1, e.pieces.activeCount())
    }

    @Test fun `a sliver over the minimum overlap still lands with exactly that width`() {
        val e = engine()
        e.drop(TS_START_W - 2.5f)
        assertEquals(DropOutcome.Trimmed, e.state.lastOutcome)
        assertEquals(2.5f, e.state.tower.last().width, 0.001f)
        assertEquals(TowerStage.Settling, e.state.stage)
    }

    @Test fun `under the minimum overlap the block tips off and the run ends`() {
        val e = engine()
        e.drop(TS_START_W - 1.5f)
        assertEquals(DropOutcome.Miss, e.state.lastOutcome)
        assertEquals(TowerStage.Toppling, e.state.stage)
        assertEquals(TowerCause.Tipped, e.state.cause)
    }

    // ---- Total miss ----

    @Test fun `a total miss ends the run exactly once after the topple`() {
        val e = engine()
        assertTrue(e.drop(80f))
        var s = e.state
        assertEquals(TowerCause.Toppled, s.cause)
        assertEquals(1, s.misses)
        assertEquals(TowerStackPhase.Running, s.phase) // topple plays first
        assertNull(s.block)
        run(e, TS_TOPPLE_MS + 50L)
        s = e.state
        assertEquals(TowerStackPhase.GameOver, s.phase)
        assertTrue(e.isGameOver())
        val frozen = s
        run(e, 2_000L)
        assertEquals(frozen, e.state) // nothing moves after game over
        assertEquals(1, e.state.misses)
    }

    @Test fun `input is dead while toppling and after game over`() {
        val e = engine()
        e.drop(80f)
        assertFalse(e.pressDrop())
        assertFalse(e.usePowerUp())
        run(e, TS_TOPPLE_MS + 50L)
        e.releaseDrop()
        assertFalse(e.pressDrop())
        assertFalse(e.usePowerUp())
        assertEquals(1, e.state.drops)
    }

    // ---- Combo ----

    @Test fun `every third perfect regrows the block by two pixels`() {
        val e = engine()
        e.forceForTest(floors = 3, topW = 30f, streak = 2)
        assertEquals(30f, e.state.block!!.width, 0f)
        e.drop(0f)
        assertEquals(3, e.state.streak)
        assertEquals(32f, e.state.tower.last().width, 0.001f)
    }

    @Test fun `regrow never exceeds the starting width`() {
        val e = engine()
        e.forceForTest(floors = 3, streak = 2)
        e.drop(0f)
        assertEquals(TS_START_W, e.state.tower.last().width, 0f)
        val e2 = engine()
        e2.forceForTest(floors = 3, topW = 43f, streak = 5)
        e2.drop(0f)
        assertEquals(TS_START_W, e2.state.tower.last().width, 0f)
    }

    @Test fun `perfects that are not the third do not regrow`() {
        val e = engine()
        e.forceForTest(floors = 3, topW = 30f, streak = 0)
        e.drop(0f)
        assertEquals(30f, e.state.tower.last().width, 0.001f)
    }

    @Test fun `an imperfect drop resets the streak and keeps only the trimmed width`() {
        val e = engine()
        repeat(3) { e.dropAndSettle(0f) }
        assertEquals(3, e.state.streak); assertEquals(3, e.state.bestCombo)
        e.drop(6f)
        assertEquals(0, e.state.streak)
        assertEquals(3, e.state.bestCombo) // best combo survives
        assertEquals(TS_START_W - 6f, e.state.tower.last().width, 0.001f)
    }

    @Test fun `multiplier follows the streak bands`() {
        val bands = listOf(0 to 1, 2 to 1, 3 to 2, 5 to 2, 6 to 3, 8 to 3, 9 to 4, 11 to 4, 12 to 5, 40 to 5)
        for ((streak, mult) in bands) assertEquals("streak $streak", mult, towerMultiplier(streak))
    }

    @Test fun `perfect scores floor plus bonus times the multiplier and imperfect scores plain`() {
        val e = engine()
        e.forceForTest(floors = 3, streak = 2)
        e.drop(0f) // streak 3 -> x2
        assertEquals(TS_FLOOR_SCORE * 2 + TS_PERFECT_BONUS * 2, e.state.score)
        val e2 = engine()
        e2.forceForTest(floors = 3, streak = 8)
        e2.drop(8f)
        assertEquals(TS_FLOOR_SCORE, e2.state.score)
    }

    @Test fun `near miss sparks only just outside the tolerance`() {
        val e = engine()
        e.drop(tol1 * 1.5f)
        assertEquals(1, e.state.nearMisses); assertTrue(e.state.nearMissMs > 0L)
        val e2 = engine()
        e2.drop(tol1 * 3f)
        assertEquals(0, e2.state.nearMisses)
    }

    // ---- Difficulty tables ----

    @Test fun `nominal tolerance table is monotonic and never below one pixel`() {
        assertEquals(TS_TOL_START, floorSpec(1).nominalTolerance, 1e-4f)
        assertEquals(TS_TOL_END, floorSpec(TS_TOL_END_FLOOR).nominalTolerance, 1e-4f)
        var prev = Float.MAX_VALUE
        for (spec in TS_FLOOR_TABLE) {
            assertTrue("floor ${spec.floor}", spec.nominalTolerance <= prev + 1e-6f)
            assertTrue(spec.nominalTolerance >= 1f)
            prev = spec.nominalTolerance
        }
        for (f in 1..150) assertTrue(perfectTolerance(f) >= 1f)
    }

    @Test fun `base swing speed climbs monotonically to the cap`() {
        assertEquals(TS_SPEED_START, floorSpec(1).baseSpeed, 1e-4f)
        var prev = 0f
        for (spec in TS_FLOOR_TABLE) {
            assertTrue(spec.baseSpeed >= prev)
            assertTrue(spec.baseSpeed <= TS_SWING_CAP)
            prev = spec.baseSpeed
        }
        assertEquals(floorSpec(TS_TABLE_FLOORS).baseSpeed, floorSpec(300).baseSpeed, 0f)
    }

    @Test fun `no cruise pattern ever exceeds the speed cap`() {
        for (floor in 1..120) for (clock in 0L..3_000L step 37L) for (sweeps in 0..3) for (i in 0..10) {
            val v = towerCruiseSpeed(floor, clock, sweeps, i / 10f)
            assertTrue("floor $floor speed $v", v <= TS_SWING_CAP + 1e-3f && v > 0f)
            assertTrue(v <= maxCruiseSpeed(floor) + 1e-3f)
        }
        assertTrue(towerSwingSpeed(TS_SWING_CAP, slow = false, burst = true) <= TS_BURST_CAP)
        assertEquals(TS_SWING_CAP * TS_SLOW_MULT, towerSwingSpeed(TS_SWING_CAP, slow = true, burst = false), 1e-3f)
    }

    @Test fun `the perfect window lasts at least 35 ms at every floor including the cap`() {
        for (floor in 1..150) {
            val ms = perfectWindowMs(floor)
            assertTrue("floor $floor window $ms ms", ms >= TS_FAIR_WINDOW_MS - 0.01f)
            assertTrue(perfectTolerance(floor) >= floorSpec(floor).nominalTolerance)
        }
        val capFloor = TS_TABLE_FLOORS
        assertEquals(TS_SWING_CAP, maxCruiseSpeed(capFloor), 1e-3f)
        assertTrue(2f * perfectTolerance(capFloor) / TS_SWING_CAP * 1000f >= 35f - 0.01f)
    }

    @Test fun `patterns unlock on their floors`() {
        assertFalse(floorSpec(11).wobble); assertTrue(floorSpec(12).wobble)
        assertFalse(floorSpec(24).edgeAccel); assertTrue(floorSpec(25).edgeAccel)
        assertFalse(floorSpec(39).burst); assertTrue(floorSpec(40).burst)
        assertEquals(
            floorSpec(30).baseSpeed * 0f + towerCruiseSpeed(30, 0, 0, 1f),
            towerCruiseSpeed(30, 0, 2, 1f), 1e-4f
        )
        assertTrue(towerCruiseSpeed(30, 0, 1, 1f) > towerCruiseSpeed(30, 0, 0, 1f))
    }

    @Test fun `wobble and edge patterns are deterministic and stay inside the field`() {
        fun play(): List<TowerStackState> {
            val e = engine(Random(7).let { r -> { n: Int -> r.nextInt(n) } })
            e.forceForTest(floors = 44)
            val out = ArrayList<TowerStackState>()
            repeat(3_000) {
                e.tick(16L)
                val b = e.state.block!!
                assertTrue("x ${b.x}", b.x >= 0f && b.x <= TS_FIELD_W - b.width + 1e-3f)
                if (it % 300 == 0) out += e.state
            }
            return out
        }
        assertEquals(play(), play())
    }

    @Test fun `burst is telegraphed 400 ms before it starts`() {
        val e = engine()
        e.forceForTest(floors = 44, burstCooldownMs = 100L)
        run(e, 100L)
        assertEquals(TS_BURST_WARN_MS, e.state.burstWarnMs)
        assertEquals(0L, e.state.burstMs)
        run(e, TS_BURST_WARN_MS - 10L)
        assertEquals(0L, e.state.burstMs)
        assertTrue(e.state.burstWarning)
        run(e, 30L)
        assertTrue(e.state.burstMs > 0L)
        assertEquals(0L, e.state.burstWarnMs)
        // The next burst waits 2500..4500 ms and is deterministic given the random.
        run(e, TS_BURST_MS + 20L)
        assertEquals(0L, e.state.burstMs)
        assertTrue(e.state.burstCooldownMs in (TS_BURST_GAP_MIN_MS - 100L)..TS_BURST_GAP_MIN_MS)
    }

    @Test fun `no burst below floor 40`() {
        val e = engine()
        e.forceForTest(floors = 30, burstCooldownMs = 10L)
        run(e, 2_000L)
        assertEquals(0L, e.state.burstWarnMs); assertEquals(0L, e.state.burstMs)
    }

    // ---- Power-ups ----

    @Test fun `first star block is guaranteed by floor five and carries slow`() {
        val e = engine()
        repeat(4) { e.dropAndSettle(0f) }
        val b = e.state.block!!
        assertEquals(5, b.floor)
        assertEquals(TowerPowerUp.Slow, b.star)
        // Then roughly every seven floors: 5 + 6 + rand(3).
        assertEquals(5 + TS_STAR_GAP_MIN, e.state.nextStarFloor)
    }

    @Test fun `power-ups unlock on their floors`() {
        for (p in TowerPowerUp.entries) {
            assertNull(towerStarChoice(p.unlockFloor - 1, null, null) { it - 1 }?.takeIf { it == p })
        }
        for (floor in 5..7) for (roll in 0 until 100) {
            assertEquals(TowerPowerUp.Slow, towerStarChoice(floor, null, null) { roll % it })
        }
        val seen8 = (0 until 200).mapNotNull { r -> towerStarChoice(8, null, null) { r % it } }.toSet()
        assertEquals(setOf(TowerPowerUp.Slow, TowerPowerUp.Wide), seen8)
        val seen20 = (0 until 200).mapNotNull { r -> towerStarChoice(20, null, null) { r % it } }.toSet()
        assertEquals(TowerPowerUp.entries.toSet(), seen20)
        assertEquals(listOf(5, 8, 15, 20), TowerPowerUp.entries.map { it.unlockFloor })
    }

    @Test fun `a star never repeats the last offer and never matches the stored one`() {
        for (r in 0 until 300) {
            assertTrue(towerStarChoice(25, null, TowerPowerUp.Snap) { r % it } != TowerPowerUp.Snap)
            assertTrue(towerStarChoice(25, TowerPowerUp.Wide, null) { r % it } != TowerPowerUp.Wide)
        }
        // With one eligible type the anti-repeat rule yields to availability.
        assertEquals(TowerPowerUp.Slow, towerStarChoice(6, null, TowerPowerUp.Slow) { 0 })
        // Nothing eligible: the star is skipped.
        assertNull(towerStarChoice(6, TowerPowerUp.Slow, null) { 0 })
    }

    @Test fun `landing a star with enough overlap grants it and swaps the single slot`() {
        val e = engine()
        e.forceForTest(star = TowerPowerUp.Wide, stored = TowerPowerUp.Slow)
        e.drop(0f)
        val s = e.state
        assertEquals(TowerPowerUp.Wide, s.stored)
        assertEquals(1, s.powerUpsGained); assertEquals(1, s.swaps)
        assertEquals(TS_FLOOR_SCORE + TS_PERFECT_BONUS + TS_STAR_PERFECT_BONUS, s.score)
    }

    @Test fun `a star needs at least 60 percent overlap`() {
        val good = engine()
        good.forceForTest(star = TowerPowerUp.Slow)
        good.drop(TS_START_W * 0.3f) // 70% overlap
        assertEquals(TowerPowerUp.Slow, good.state.stored)
        assertEquals(0, good.state.swaps)
        val bad = engine()
        bad.forceForTest(star = TowerPowerUp.Slow)
        bad.drop(TS_START_W * 0.5f) // 50% overlap
        assertNull(bad.state.stored)
        assertEquals(0, bad.state.powerUpsGained)
    }

    @Test fun `B needs a stored power-up and spends it`() {
        val e = engine()
        assertFalse(e.usePowerUp())
        assertEquals(0, e.state.powerUpsUsed)
        e.forceForTest(stored = TowerPowerUp.Wide)
        assertTrue(e.usePowerUp())
        assertNull(e.state.stored)
        assertTrue(e.state.wideArmed)
        assertEquals(1, e.state.powerUpsUsed)
        assertFalse(e.usePowerUp())
    }

    @Test fun `slow halves the swing for five drops then expires`() {
        val plain = engine(); val slow = engine()
        slow.forceForTest(stored = TowerPowerUp.Slow)
        assertTrue(slow.usePowerUp())
        assertEquals(TS_SLOW_DROPS, slow.state.slowDrops)
        plain.tick(50L); slow.tick(50L)
        assertEquals(plain.state.block!!.x * TS_SLOW_MULT, slow.state.block!!.x, 0.001f)
        repeat(TS_SLOW_DROPS) { slow.dropAndSettle(0f) }
        assertEquals(0, slow.state.slowDrops)
        assertFalse(slow.state.slowActive)
    }

    @Test fun `wide restores eight pixels on the next landing and is then consumed`() {
        val e = engine()
        e.forceForTest(floors = 3, topW = 30f, wideArmed = true)
        e.drop(5f)
        assertEquals(25f + TS_WIDE_PX, e.state.tower.last().width, 0.001f)
        assertFalse(e.state.wideArmed)
        settle(e)
        val before = e.state.tower.last().width
        e.drop(5f)
        assertEquals(before - 5f, e.state.tower.last().width, 0.001f) // no second restore
    }

    @Test fun `wide is capped at the starting width`() {
        val e = engine()
        e.forceForTest(wideArmed = true)
        e.drop(5f)
        assertEquals(TS_START_W, e.state.tower.last().width, 0f)
    }

    @Test fun `snap aligns a drop within 40 percent and is spent either way`() {
        val near = engine()
        near.forceForTest(snapArmed = true)
        near.drop(TS_START_W * 0.35f)
        assertEquals(DropOutcome.Perfect, near.state.lastOutcome)
        assertEquals(TS_BASE_X, near.state.tower.last().x, 0.001f)
        assertFalse(near.state.snapArmed)

        val far = engine()
        far.forceForTest(snapArmed = true)
        far.drop(TS_START_W * 0.45f)
        assertEquals(DropOutcome.Trimmed, far.state.lastOutcome)
        assertFalse(far.state.snapArmed)
        assertEquals(TS_START_W * 0.55f, far.state.tower.last().width, 0.001f)
    }

    @Test fun `net forgives exactly one miss then is consumed`() {
        val e = engine()
        e.forceForTest(star = TowerPowerUp.Snap, netArmed = true)
        e.drop(80f)
        var s = e.state
        assertEquals(TowerStackPhase.Running, s.phase)
        assertEquals(TowerStage.Settling, s.stage)
        assertEquals(DropOutcome.NetSave, s.lastOutcome)
        assertEquals(1, s.netSaves); assertEquals(0, s.misses)
        assertFalse(s.netArmed); assertEquals(0, s.streak)
        run(e, TS_NET_SETTLE_MS + 40L)
        s = e.state
        assertEquals(TowerStage.Swinging, s.stage)
        assertEquals(1, s.block!!.floor) // same floor: a retry
        assertEquals(TowerPowerUp.Snap, s.block!!.star) // same star block
        e.drop(80f)
        assertEquals(1, e.state.misses)
        assertEquals(TowerStage.Toppling, e.state.stage)
    }

    // ---- Setpiece, levels, camera ----

    @Test fun `the wind gust covers the last three floors of every level`() {
        val gust = (1..40).filter { isGustFloor(it) }
        assertEquals(listOf(8, 9, 10, 18, 19, 20, 28, 29, 30, 38, 39, 40), gust)
        assertTrue(isGustWarningFloor(7) && isGustWarningFloor(17) && !isGustWarningFloor(8))
        assertTrue(isBreatherFloor(11) && isBreatherFloor(21) && !isBreatherFloor(1) && !isBreatherFloor(12))
    }

    @Test fun `gust eases in and rumble pulses every 350 ms capped per gust`() {
        val e = engine()
        e.forceForTest(floors = 7)
        assertTrue(e.state.gustActive)
        run(e, 1_000L)
        assertEquals(2, e.state.windPulses)
        assertEquals(1f, e.state.windLevel, 0f)
        run(e, 8_000L)
        assertEquals(TS_WIND_MAX_PULSES, e.state.windPulses)
        // No gust on a calm floor: no level, no pulses.
        val calm = engine()
        calm.forceForTest(floors = 3)
        run(calm, 2_000L)
        assertEquals(0, calm.state.windPulses); assertEquals(0f, calm.state.windLevel, 0f)
    }

    @Test fun `gust jitter stays inside its band`() {
        for (c in 0L..3_000L step 13L) assertTrue(gustJitter(c) in 0.8f..1.2f)
    }

    @Test fun `the tenth floor pays the wind reward with a free wide power-up`() {
        val e = engine()
        e.forceForTest(floors = 9)
        e.drop(0f)
        val s = e.state
        assertEquals(10, s.floors)
        assertEquals(1, s.windRewards); assertEquals(TowerPowerUp.Wide, s.stored)
        assertEquals(TS_FLOOR_SCORE + TS_PERFECT_BONUS + milestoneBonus(10) + TS_WIND_REWARD, s.score)
    }

    @Test fun `a full slot keeps its power-up and takes extra points instead of the reward`() {
        val e = engine()
        e.forceForTest(floors = 9, stored = TowerPowerUp.Snap)
        e.drop(0f)
        assertEquals(TowerPowerUp.Snap, e.state.stored)
        assertEquals(
            TS_FLOOR_SCORE + TS_PERFECT_BONUS + milestoneBonus(10) + TS_WIND_REWARD + TS_WIND_REWARD_FULL_SLOT,
            e.state.score,
        )
    }

    @Test fun `every tenth floor is a level up with a banner and a slower next block`() {
        val e = engine()
        e.forceForTest(floors = 9)
        assertEquals(1, e.state.level)
        e.drop(0f)
        assertEquals(2, e.state.level); assertEquals(1, e.state.levelUps)
        assertEquals(TS_LEVEL_BANNER_MS, e.state.levelBannerMs)
        settle(e)
        assertEquals(11, e.state.block!!.floor)
        assertEquals(floorSpec(11).baseSpeed * TS_BREATHER_MULT, towerCruiseSpeed(11, 0L, 0, 0f), 1e-3f)
        assertTrue(towerCruiseSpeed(11, 0L, 0, 0f) < floorSpec(11).baseSpeed)
    }

    @Test fun `milestone floors pay a bonus`() {
        assertEquals(listOf(100, 250, 500, 750, 1000), listOf(10, 25, 50, 75, 100).map(::milestoneBonus))
        assertEquals(0, milestoneBonus(11))
    }

    @Test fun `bands and skins follow the height`() {
        assertEquals(TowerSkin.Brick, towerSkin(19)); assertEquals(TowerSkin.Concrete, towerSkin(20))
        assertEquals(TowerSkin.Glass, towerSkin(40)); assertEquals(TowerSkin.Gold, towerSkin(50))
        assertEquals(listOf(0, 0, 1, 2, 3, 3), listOf(0, 19, 20, 40, 60, 500).map(::towerSkyBand))
    }

    @Test fun `camera keeps the top block at 65 percent height`() {
        val e = engine()
        e.forceForTest(floors = 30)
        run(e, 100L)
        val topScreen = TS_GROUND_Y + e.state.cameraY - e.state.topHeight
        assertEquals(TS_FIELD_H * 0.35f, topScreen, 0.6f)
    }

    @Test fun `low towers do not move the camera`() {
        val e = engine()
        e.forceForTest(floors = 5)
        run(e, 500L)
        assertEquals(0f, e.state.cameraY, 0f)
    }

    @Test fun `camera eases up after a landing without jerking or overshooting`() {
        val e = engine()
        e.forceForTest(floors = 20)
        e.drop(0f)
        val target = e.state.topHeight - (TS_GROUND_Y - TS_TOP_TARGET_Y)
        var prev = e.state.cameraY
        var prevStep = 0f
        var maxStep = 0f
        repeat(120) {
            e.tick(16L)
            val cam = e.state.cameraY
            assertTrue("monotonic", cam >= prev - 1e-4f)
            assertTrue("no overshoot $cam > $target", cam <= target + 1e-3f)
            val step = cam - prev
            // Acceleration is smooth: the per-frame step never jumps by more than a few tenths of a pixel.
            assertTrue("jerk ${step - prevStep}", kotlin.math.abs(step - prevStep) < 0.6f)
            maxStep = maxOf(maxStep, step)
            prevStep = step
            prev = cam
        }
        assertEquals(target, e.state.cameraY, 0.05f)
        assertTrue(maxStep < 1.5f)
    }

    @Test fun `the tower list stays bounded`() {
        val e = engine()
        e.forceForTest(floors = 100)
        assertEquals(TS_TOWER_KEEP, e.state.tower.size)
        assertEquals(100, e.state.tower.last().floor)
        e.drop(0f)
        assertEquals(TS_TOWER_KEEP, e.state.tower.size)
        assertEquals(101, e.state.tower.last().floor)
    }

    // ---- Pause, input, determinism ----

    @Test fun `pause freezes swing timers and particles`() {
        val e = engine()
        e.drop(9f)
        run(e, 60L)
        e.pause()
        val frozen = e.state
        val life = e.particles.lifeMs.sum()
        val pieceLife = e.pieces.lifeMs.sum()
        assertTrue(life > 0f && pieceLife > 0f)
        run(e, 2_000L)
        assertEquals(frozen, e.state)
        assertEquals(life, e.particles.lifeMs.sum(), 0f)
        assertEquals(pieceLife, e.pieces.lifeMs.sum(), 0f)
        e.resume()
        run(e, 50L)
        assertTrue(e.state.animMs > frozen.animMs)
    }

    @Test fun `input has no effect while paused`() {
        val e = engine()
        e.forceForTest(stored = TowerPowerUp.Slow)
        e.pause()
        val before = e.state
        assertFalse(e.pressDrop())
        assertFalse(e.usePowerUp())
        assertEquals(before, e.state)
    }

    @Test fun `pausing and resuming twice is safe`() {
        val e = engine()
        e.pause(); e.pause()
        assertEquals(TowerStackPhase.Paused, e.state.phase)
        e.resume(); e.resume()
        assertEquals(TowerStackPhase.Running, e.state.phase)
    }

    @Test fun `debounce rejects a drop inside 40 ms of the previous one`() {
        val e = engine()
        e.forceForTest(sinceDropMs = 0L)
        assertFalse(e.pressDrop()); e.releaseDrop()
        e.tick(30L)
        assertFalse(e.pressDrop()); e.releaseDrop()
        e.tick(10L)
        assertTrue(e.pressDrop())
    }

    @Test fun `a held finger is ignored until it is released`() {
        val e = engine()
        assertTrue(e.pressDrop())
        settle(e)
        assertEquals(TowerStage.Swinging, e.state.stage)
        assertFalse(e.pressDrop()) // auto-repeat / still held
        assertEquals(1, e.state.drops)
        e.releaseDrop()
        assertTrue(e.pressDrop())
        assertEquals(2, e.state.drops)
    }

    @Test fun `rejected input never counts as a drop`() {
        val e = engine()
        e.pause()
        e.pressDrop(); e.pressDrop()
        assertEquals(0, e.state.drops)
    }

    @Test fun `tick delta is clamped to 100 ms`() {
        val e = engine()
        e.tick(10_000L)
        val moved = e.state.block!!.x
        assertTrue(moved > 0f)
        assertEquals(floorSpec(1).baseSpeed * 0.1f, moved, 0.01f)
        e.tick(0L); e.tick(-5L)
        assertEquals(moved, e.state.block!!.x, 0f)
    }

    @Test fun `reset equals a fresh engine`() {
        val e = engine()
        e.forceForTest(stored = TowerPowerUp.Net)
        repeat(6) { e.dropAndSettle(if (it % 2 == 0) 0f else 7f) }
        e.usePowerUp()
        run(e, 700L)
        e.reset()
        assertEquals(engine().state, e.state)
        assertEquals(0, e.particles.activeCount()); assertEquals(0, e.pieces.activeCount())
    }

    @Test fun `runs are deterministic given the injected random and the same inputs`() {
        fun play(): TowerStackState {
            val rnd = Random(42)
            val e = engine { rnd.nextInt(it) }
            for (step in 0 until 4_000) {
                e.tick(16L)
                if (step % 37 == 0) { e.pressDrop(); e.releaseDrop() }
                if (step % 211 == 0) e.usePowerUp()
            }
            return e.state
        }
        assertEquals(play(), play())
    }

    @Test fun `every accepted drop bumps exactly one outcome counter`() {
        val e = engine()
        e.dropAndSettle(0f); e.dropAndSettle(9f); e.dropAndSettle(0f)
        val s = e.state
        assertEquals(3, s.drops)
        assertEquals(s.perfects + s.trims, s.drops)
        assertNotNull(s.lastOutcome)
    }
}
