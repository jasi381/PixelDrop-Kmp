package com.jasmeet.pixeldrop.rallyduel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RallyDuelVictoryTest {

    /** Wins match [rank] (a boss) by scoring the deciding point against a frozen bot. */
    private fun defeat(e: RallyDuelEngine, rank: Int) {
        val pts = opponentFor(rank).target - 1
        e.forceForTest(matchNo = rank, playerPts = pts, botPts = 0)
        e.forceForTest(
            stage = RallyStage.Play, sinceLaunchMs = 0L, balls = listOf(toBot(140f, 40f, 250f)),
            playerY = 88f, botY = 140f, puSpawnMs = 1_000_000L, botFreezeMs = 60_000L,
        )
        // Run until the explosion starts, so every caller measures from the same stage time.
        assertTrue(e.until(5_000L) { it.stage == RallyStage.BossDefeat })
    }

    /** A run that beat BULWARK then ZENITH and is sitting at the start of the victory screen. */
    private fun victoryEngine(random: (Int) -> Int = { 0 }): RallyDuelEngine {
        val e = rdEngine(random)
        defeat(e, RD_BULWARK_RANK)
        e.run(RD_BOSS_DEFEAT_MS + 20L)
        defeat(e, RD_ZENITH_RANK)
        e.run(RD_BOSS_DEFEAT_MS + 20L)
        return e
    }

    private fun RallyDuelEngine.unlock() = run(RD_VICTORY_LOCK_MS + 20L)

    // ---- Entry ----

    @Test fun `the first ZENITH clear ends the explosion in the victory stage`() {
        val e = rdEngine()
        defeat(e, RD_ZENITH_RANK)
        assertEquals(0, e.state.victories)
        e.run(RD_BOSS_DEFEAT_MS - 100L)
        assertEquals("still exploding", RallyStage.BossDefeat, e.state.stage)
        e.run(200L)
        assertEquals(RallyStage.Victory, e.state.stage)
        assertEquals(1, e.state.victories)
        assertTrue(e.state.ladderCleared)
        assertFalse(e.state.runWon)
        assertEquals(RallyDuelPhase.Running, e.state.phase)
    }

    @Test fun `victory shows both bosses down and the run totals`() {
        val e = victoryEngine()
        val s = e.state
        assertEquals(RD_LADDER_BOSSES, s.bossDefeats)
        assertEquals(2, s.matchesWonCount)
        assertEquals(RD_BULWARK_RANK * RD_BOSS_BONUS + RD_ZENITH_RANK * RD_BOSS_BONUS + 2 * RD_POINT_SCORE, s.score)
    }

    @Test fun `later ZENITH remixes in the endless cup keep the old flow`() {
        val e = victoryEngine()
        e.unlock()
        assertTrue(e.victoryContinue())
        for (rank in listOf(10, 12)) {
            defeat(e, rank)
            e.run(RD_BOSS_DEFEAT_MS + 20L)
            assertEquals("rank $rank", RallyStage.Strip, e.state.stage)
            assertEquals(1, e.state.victories)
        }
    }

    @Test fun `ZENITH at rank 8 after the ladder is already cleared goes to the strip`() {
        val e = rdEngine()
        defeat(e, RD_ZENITH_RANK)
        e.forceForTest(ladderCleared = true)
        e.run(RD_BOSS_DEFEAT_MS + 20L)
        assertEquals(RallyStage.Strip, e.state.stage)
        assertEquals(0, e.state.victories)
    }

    @Test fun `a mid boss never reaches the victory stage`() {
        val e = rdEngine()
        defeat(e, RD_BULWARK_RANK)
        e.run(RD_BOSS_DEFEAT_MS + 20L)
        assertEquals(RallyStage.Strip, e.state.stage)
        assertEquals(0, e.state.victories)
    }

    // ---- Input lock ----

    @Test fun `A and B are ignored during the explosion and the first 1_2 seconds of victory`() {
        val e = rdEngine()
        defeat(e, RD_ZENITH_RANK)
        assertFalse(e.victoryContinue()); assertFalse(e.victoryFinish())
        e.run(RD_BOSS_DEFEAT_MS + 20L)
        assertEquals(RallyStage.Victory, e.state.stage)
        val before = e.state
        assertFalse(e.victoryContinue()); assertFalse(e.victoryFinish())
        assertEquals(before, e.state)
        e.run(RD_VICTORY_LOCK_MS - 100L)
        assertFalse("mashing during the lock does nothing", e.victoryContinue() || e.victoryFinish())
        assertEquals(RallyStage.Victory, e.state.stage)
        assertFalse(e.state.victoryReady)
        e.run(200L)
        assertTrue(e.state.victoryReady)
    }

    @Test fun `smash curve and intro skip do nothing in the victory stage`() {
        val e = victoryEngine()
        e.unlock()
        val before = e.state
        assertFalse(e.smash()); assertFalse(e.curve()); assertFalse(e.skipIntro())
        assertEquals(before, e.state)
    }

    @Test fun `A and B are rejected outside the victory stage`() {
        val e = playEngine()
        assertFalse(e.victoryContinue()); assertFalse(e.victoryFinish())
        assertEquals(RallyDuelPhase.Running, e.state.phase)
    }

    // ---- A: continue ----

    @Test fun `A continues into the endless cup with the run intact`() {
        val e = victoryEngine()
        e.unlock()
        val before = e.state
        assertTrue(e.victoryContinue())
        val s = e.state
        assertEquals(RallyStage.Strip, s.stage)
        assertEquals(before.score, s.score)
        assertEquals(before.matchWins, s.matchWins)
        assertEquals(before.windBanked, s.windBanked)
        assertEquals(before.bossDefeats, s.bossDefeats)
        assertEquals(before.bestRally, s.bestRally)
        assertEquals(RallyDuelPhase.Running, s.phase)
        assertEquals("the confetti is gone", 0, e.particles.activeCount())
        assertFalse("a second press is rejected", e.victoryContinue())
        e.run(RD_STRIP_MS + 20L)
        assertEquals(9, e.state.matchNo)
        assertEquals(RallyStage.Intro, e.state.stage)
        assertEquals("BULWARK", e.state.opp.name)
        assertEquals("ENDLESS CUP", e.state.opp.title)
        assertEquals(before.score, e.state.score)
        assertEquals(1, e.state.victories)
    }

    // ---- B: finish ----

    @Test fun `B ends the run as a win exactly once`() {
        val e = victoryEngine()
        e.unlock()
        val before = e.state
        assertTrue(e.victoryFinish())
        val s = e.state
        assertEquals(RallyDuelPhase.GameOver, s.phase)
        assertTrue(e.isGameOver())
        assertTrue(s.runWon)
        assertEquals(before.score, s.score)
        assertEquals(before.bestRank, s.bestRank)
        assertFalse("no second finish", e.victoryFinish())
        assertFalse(e.victoryContinue())
        val frozen = e.state
        e.run(3_000L)
        assertEquals("game over never ticks again", frozen, e.state)
    }

    @Test fun `finishing does not trigger run over or consume a second wind`() {
        val e = victoryEngine()
        e.forceForTest(windBanked = 1)
        e.unlock()
        e.victoryFinish()
        val s = e.state
        assertEquals(1, s.windBanked)
        assertEquals(0, s.windsUsed)
        assertEquals(0, s.secondWindsUsed)
        assertNotEquals(RallyStage.RunOver, s.stage)
        assertNotEquals(RallyStage.SecondWind, s.stage)
    }

    @Test fun `a fresh engine is not a win`() {
        val s = rdEngine().state
        assertFalse(s.runWon)
        assertEquals(0, s.victories)
        assertFalse(s.ladderCleared)
    }

    // ---- Reset, pause, determinism ----

    @Test fun `reset after a victory equals a fresh engine`() {
        val e = victoryEngine()
        e.unlock()
        e.victoryFinish()
        e.reset()
        assertEquals(rdEngine().state, e.state)
        assertEquals(0, e.particles.activeCount())
        assertFalse(e.state.ladderCleared); assertFalse(e.state.runWon); assertEquals(0, e.state.victories)
    }

    @Test fun `a second run can clear the ladder again after reset`() {
        val e = victoryEngine()
        e.reset()
        defeat(e, RD_ZENITH_RANK)
        e.run(RD_BOSS_DEFEAT_MS + 20L)
        assertEquals(RallyStage.Victory, e.state.stage)
        assertEquals(1, e.state.victories)
    }

    @Test fun `pause freezes the victory timers and the lock`() {
        val e = victoryEngine()
        e.run(500L)
        e.pause()
        val frozen = e.state
        assertEquals(RallyDuelPhase.Paused, frozen.phase)
        val dots = e.particles.activeCount()
        e.run(5_000L)
        assertEquals(frozen, e.state)
        assertEquals(dots, e.particles.activeCount())
        assertFalse(e.victoryContinue()); assertFalse(e.victoryFinish())
        e.resume()
        assertFalse("the lock only counts running time", e.victoryContinue())
        e.run(RD_VICTORY_LOCK_MS)
        assertTrue(e.victoryContinue())
    }

    @Test fun `confetti falls inside the fixed pool and does not use the injected rng`() {
        val a = victoryEngine { 0 }
        val b = victoryEngine { 0 }
        a.run(2_000L); b.run(2_000L)
        assertTrue(a.particles.activeCount() in 1..RD_PARTICLE_CAPACITY)
        assertEquals(a.particles.activeCount(), b.particles.activeCount())
        for (i in 0 until a.particles.capacity) {
            assertEquals(a.particles.x[i], b.particles.x[i], 0f)
            assertEquals(a.particles.y[i], b.particles.y[i], 0f)
        }
        assertTrue("pieces keep falling", (0 until a.particles.capacity).any { a.particles.lifeMs[it] > 0f && a.particles.y[it] > 20f })
    }

    @Test fun `the whole victory flow is deterministic`() {
        val a = victoryEngine(seeded(5)); a.unlock(); a.victoryContinue(); a.run(RD_STRIP_MS + 500L)
        val b = victoryEngine(seeded(5)); b.unlock(); b.victoryContinue(); b.run(RD_STRIP_MS + 500L)
        assertEquals(a.state, b.state)
    }
}
