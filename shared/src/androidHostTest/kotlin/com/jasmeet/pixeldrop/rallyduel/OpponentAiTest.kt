package com.jasmeet.pixeldrop.rallyduel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class OpponentAiTest {
    private fun view(by: Float = 60f, vx: Float = 150f, vy: Float = 0f, smashed: Boolean = false, curved: Boolean = false, playerY: Float = 60f) =
        BotView(true, 60f, by, vx, vy, smashed, curved, playerY, 13f)

    @Test fun `the same seed gives the same plan and different seeds can differ`() {
        val spec = RD_LADDER[2]
        fun plan(seed: Int): BotMind {
            val rnd = seeded(seed)
            var m = BotMind()
            repeat(40) { m = OpponentAi.step(m, spec, 0, view(by = 50f + it, vy = 20f), 16L, rnd) }
            return m
        }
        assertEquals(plan(3), plan(3))
        assertTrue((1..20).map { plan(it).targetY }.toSet().size > 1)
    }

    @Test fun `the bot waits out its reaction delay before it re-reads the ball`() {
        val spec = RD_LADDER[0]
        var m = OpponentAi.step(BotMind(), spec, 0, view(), 16L) { 0 }
        assertTrue(m.approaching)
        val first = m.targetY
        assertEquals(RD_COURT_MID_Y, first, 0.01f)
        var t = 16L
        while (t < spec.reactionMs - 40L) {
            m = OpponentAi.step(m, spec, 0, view(by = 150f), 16L) { 0 }
            t += 16L
            assertEquals("still blind at $t ms", first, m.targetY, 0.01f)
        }
        repeat(6) { m = OpponentAi.step(m, spec, 0, view(by = 150f), 16L) { 0 } }
        assertNotEquals(first, m.targetY)
    }

    @Test fun `prediction unfolds wall bounces and clamps to its lookahead`() {
        val straight = OpponentAi.predict(80f, 88f, 100f, 0f, RD_BOT_FACE)
        assertEquals(88f, straight, 0.01f)
        val bounce = OpponentAi.predict(80f, 40f, 130f, -120f, RD_BOT_FACE)
        assertTrue(bounce in (RD_COURT_T + RD_BALL_R)..(RD_COURT_B - RD_BALL_R))
        val far = OpponentAi.predict(0f, 88f, 5f, 40f, RD_BOT_FACE)
        val capped = OpponentAi.predict(0f, 88f, 5f, 40f, RD_BOT_FACE + 500f)
        assertEquals(far, capped, 0.01f)
        assertTrue(abs(far - 88f) < 40f * 1.5f + 1f)
    }

    @Test fun `smash and curve intent come straight from the ladder table`() {
        val bolt = RD_LADDER[2]
        assertTrue(OpponentAi.step(BotMind(), bolt, 0, view(), 16L) { 0 }.wantSmash)
        assertFalse(OpponentAi.step(BotMind(), bolt, 0, view(), 16L) { 99 }.wantSmash)
        assertFalse("BOLT never curves", OpponentAi.step(BotMind(), bolt, 0, view(), 16L) { 0 }.wantCurve)
        val rookie = RD_LADDER[0]
        assertFalse(OpponentAi.step(BotMind(), rookie, 0, view(), 16L) { 0 }.wantSmash)
        val spin = RD_LADDER[4]
        assertTrue(OpponentAi.step(BotMind(), spin, 0, view(), 16L) { 0 }.wantCurve)
        assertFalse(OpponentAi.step(BotMind(), spin, 0, view(), 16L) { 50 }.wantCurve)
        val hits = (0 until 100).count { OpponentAi.step(BotMind(), bolt, 0, view(), 16L) { _ -> it }.wantSmash }
        assertEquals(25, hits)
    }

    @Test fun `aim error is bounded by the table and the bot aims at the far side from you`() {
        val spec = RD_LADDER[0]
        val aim = OpponentAi.aimError(spec, false, false)
        var m = BotMind(approaching = true, thinkMs = 0L)
        var lo = Float.MAX_VALUE; var hi = -Float.MAX_VALUE
        for (r in 0..2000 step 50) {
            m = OpponentAi.step(BotMind(approaching = true, thinkMs = 0L), spec, 0, view(by = 88f, playerY = 40f), 16L) { r }
            lo = minOf(lo, m.targetY); hi = maxOf(hi, m.targetY)
        }
        assertTrue(hi - lo <= 2f * aim + 0.1f)
        // Player high -> aim the return low: contact below the paddle centre means the target sits above the ball.
        val high = OpponentAi.step(BotMind(approaching = true, thinkMs = 0L), spec, 0, view(by = 88f, playerY = 40f), 16L) { 1000 }
        val low = OpponentAi.step(BotMind(approaching = true, thinkMs = 0L), spec, 0, view(by = 88f, playerY = 140f), 16L) { 1000 }
        assertTrue(high.targetY < low.targetY)
    }

    @Test fun `paddle velocity respects the speed cap the ramp and freezes`() {
        var v = 0f
        for (i in 1..40) {
            v = OpponentAi.paddleVelocity(0f, v, 500f, 90f, 0.008f, false)
            assertTrue(abs(v) <= 90.01f)
        }
        assertEquals(90f, v, 0.01f)
        assertEquals(0f, OpponentAi.paddleVelocity(0f, 50f, 500f, 90f, 1f, true), 0.01f)
        val ramp = OpponentAi.paddleVelocity(0f, 0f, 500f, 90f, 0.009f, false)
        assertEquals(90f * 0.1f, ramp, 0.5f)
        assertEquals(0f, OpponentAi.paddleVelocity(10f, 0f, 10.5f, 90f, 0.1f, false), 0.01f)
    }

    @Test fun `the bot only reaches balls inside its speed and delay`() {
        // ROOKIE needs to cross 90 px but can move ~90 px/s after 320 ms: a 0.4 s ball is out of reach.
        val e = playEngine(matchNo = 1, botY = 41f)
        val ball = RallyBall(1, 100f, 130f, 100f, 0f, lastTouch = RD_PLAYER)
        e.forceForTest(balls = listOf(ball))
        e.until(2_000L) { it.hitsBot > 0 || it.playerPts > 0 }
        assertEquals(0, e.state.hitsBot)
        assertEquals(1, e.state.playerPts)
    }

    @Test fun `effective values only ever get worse through weaknesses`() {
        for (o in RD_LADDER) {
            assertTrue(OpponentAi.reaction(o, true) >= OpponentAi.reaction(o, false))
            assertTrue(OpponentAi.aimError(o, true, true) >= OpponentAi.aimError(o, false, false))
        }
    }
}
