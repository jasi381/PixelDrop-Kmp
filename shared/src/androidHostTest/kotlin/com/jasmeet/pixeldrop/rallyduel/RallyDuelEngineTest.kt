package com.jasmeet.pixeldrop.rallyduel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class RallyDuelEngineTest {

    // ---- Basics ----

    @Test fun `fresh run starts on the first intro card against ROOKIE`() {
        val s = rdEngine().state
        assertEquals(RallyDuelPhase.Running, s.phase)
        assertEquals(RallyStage.Intro, s.stage)
        assertEquals(1, s.matchNo)
        assertEquals("ROOKIE", s.opp.name)
        assertEquals(0, s.score); assertEquals(0, s.playerPts); assertEquals(0, s.botPts)
        assertEquals(1, s.introsShown)
        assertTrue(s.balls.isEmpty())
    }

    @Test fun `regular intro card runs 1_6 s then the serve countdown starts`() {
        val e = rdEngine()
        e.run(RD_INTRO_MS - 50L)
        assertEquals(RallyStage.Intro, e.state.stage)
        e.run(100L)
        assertEquals(RallyStage.Serve, e.state.stage)
    }

    @Test fun `A skips a regular intro only after a short guard`() {
        val e = rdEngine()
        assertFalse(e.skipIntro())
        e.run(RD_INTRO_SKIP_MIN_MS + 10L)
        assertTrue(e.skipIntro())
        assertEquals(RallyStage.Serve, e.state.stage)
        assertFalse("not an intro any more", e.skipIntro())
    }

    @Test fun `serve countdown is 700 ms with three ticks then the ball launches at 110 px per s`() {
        val e = rdEngine()
        e.run(RD_INTRO_MS + 20L)
        assertEquals(RallyStage.Serve, e.state.stage)
        e.run(RD_SERVE_MS - 100L)
        assertEquals(3, e.state.serveStep)
        assertEquals(3, e.state.serveTicks)
        assertTrue(e.state.balls.isEmpty())
        e.run(200L)
        assertEquals(RallyStage.Play, e.state.stage)
        val b = e.state.balls.single()
        assertEquals(e.state.opp.serveSpeed, b.speedOf(), 0.5f)
    }

    @Test fun `serve angle stays within 25 degrees and heads for the receiver`() {
        for (roll in listOf(0, 10, 25, 40, 50)) {
            val e = rdEngine { roll }
            e.forceForTest(stage = RallyStage.Serve)
            e.run(RD_SERVE_MS + 40L)
            val b = e.state.balls.single()
            assertTrue("angle ${b.angleDeg()}", abs(b.angleDeg()) <= 25.5f)
            assertTrue("player serves toward the bot", b.vx > 0f)
        }
        val bot = rdEngine { 25 }
        bot.forceForTest(stage = RallyStage.Serve, server = RD_BOT)
        bot.run(RD_SERVE_MS + 40L)
        assertTrue("bot serves toward the player", bot.state.balls.single().vx < 0f)
    }

    @Test fun `the server alternates after every point`() {
        val e = playEngine(balls = listOf(toPlayer(10f, 88f, 200f)), playerY = 40f)
        assertEquals(RD_PLAYER, e.state.server)
        e.run(300L)
        assertEquals(1, e.state.botPts)
        e.run(RD_POINT_PAUSE_MS + 20L)
        assertEquals(RD_BOT, e.state.server)
        assertEquals(RallyStage.Serve, e.state.stage)
    }

    @Test fun `reset equals a fresh engine`() {
        val e = rdEngine()
        e.forceForTest(matchNo = 5, playerPts = 4, botPts = 2, score = 900, windBanked = 1)
        e.forceForTest(stage = RallyStage.Play, balls = listOf(toBot(60f, 80f, 150f)))
        e.run(500L)
        e.moveUp(true)
        e.smash()
        e.reset()
        assertEquals(rdEngine().state, e.state)
        assertTrue(e.particles.activeCount() == 0)
    }

    // ---- Ball physics ----

    private fun returnFrom(offset: Float, speed: Float = 100f): RallyBall {
        val e = playEngine(balls = listOf(toPlayer(40f, 88f + offset * 13f, speed)), playerY = 88f)
        assertTrue(e.until(1_500L) { it.balls.isNotEmpty() && it.balls[0].vx > 0f })
        return e.state.balls[0]
    }

    @Test fun `return angle follows the contact offset and is monotonic and bounded to 55 degrees`() {
        var last = -100f
        for (o in listOf(-1f, -0.6f, -0.2f, 0f, 0.3f, 0.7f, 1f)) {
            val a = returnFrom(o).let { Math.toDegrees(kotlin.math.atan2(it.vy.toDouble(), it.vx.toDouble())).toFloat() }
            assertTrue("offset $o gave $a", a >= last - 0.01f)
            assertTrue(abs(a) <= RD_MAX_ANGLE_DEG + 0.5f)
            last = a
        }
        assertEquals(0f, returnFrom(0f).vy, 0.5f)
        assertEquals(RD_MAX_ANGLE_DEG, returnFrom(1f).angleDeg(), 1.5f)
    }

    @Test fun `each return speeds the ball up by the opponent's ramp`() {
        val r = RD_LADDER[0].ramp
        val b = returnFrom(0f, 100f)
        assertEquals(100f * r, b.speedOf(), 0.5f)
        val c = returnFrom(0f, 120f)
        assertEquals(120f * r, c.speedOf(), 0.5f)
    }

    @Test fun `ball speed is capped at the opponent's cap, gentler for early ranks`() {
        val b = returnFrom(0f, 258f)
        assertEquals(RD_LADDER[0].ballCap, b.speedOf(), 0.5f)
        assertTrue("rank 1 is gentler than the global cap", RD_LADDER[0].ballCap < RD_BALL_CAP)
        assertTrue("caps never fall as ranks climb", RD_LADDER.zipWithNext().all { (a, c) -> a.ballCap <= c.ballCap })
    }

    @Test fun `top and bottom walls reflect the ball and count a bounce`() {
        val e = playEngine(balls = listOf(RallyBall(1, 80f, 33f, 40f, -120f)))
        e.run(200L)
        val b = e.state.balls.single()
        assertTrue("bounced downward", b.vy > 0f)
        assertEquals(1, e.state.wallBounces)
        assertTrue(b.y >= RD_COURT_T + RD_BALL_R - 0.01f)
    }

    @Test fun `a 300 px per s ball never tunnels through the paddle at any step up to 100 ms`() {
        for (dt in listOf(100L, 80L, 50L, 33L, 16L, 8L, 3L)) {
            for (y in listOf(75f, 88f, 100f)) {
                val e = playEngine(balls = listOf(RallyBall(1, 40f, y, -300f, 0f, lastTouch = RD_BOT)), playerY = 88f)
                var t = 0L
                while (t < 300L) { e.tick(dt); t += dt }
                val b = e.state.balls.singleOrNull()
                assertNotNull("dt=$dt y=$y ball was lost", b)
                assertEquals("dt=$dt y=$y returned once", 1, e.state.hitsPlayer)
                assertTrue("dt=$dt y=$y heads away", b!!.vx > 0f)
                assertEquals("no point", 0, e.state.botPts)
            }
        }
    }

    @Test fun `a 300 px per s ball also cannot tunnel through the bot paddle`() {
        for (dt in listOf(100L, 50L, 16L)) {
            val e = playEngine(balls = listOf(RallyBall(1, 120f, 88f, 300f, 0f, lastTouch = RD_PLAYER)), botY = 88f)
            e.forceForTest(mind = BotMind(approaching = true, thinkMs = 10_000L))
            var t = 0L
            while (t < 400L) { e.tick(dt); t += dt }
            assertEquals("dt=$dt player must not score through the bot", 0, e.state.playerPts)
        }
    }

    @Test fun `a ball that goes past your paddle scores for the bot`() {
        val e = playEngine(balls = listOf(toPlayer(60f, 130f, 200f)), playerY = 40f)
        e.run(500L)
        assertEquals(1, e.state.botPts)
        assertEquals(1, e.state.pointsLost)
        assertEquals(RallyStage.PointPause, e.state.stage)
    }

    @Test fun `tick is clamped to 100 ms of simulation`() {
        val a = playEngine(balls = listOf(toBot(40f, 88f, 100f)))
        val b = playEngine(balls = listOf(toBot(40f, 88f, 100f)))
        a.tick(60_000L)
        b.tick(100L)
        assertEquals(b.state.balls[0].x, a.state.balls[0].x, 1e-3f)
    }

    // ---- Smash and curve ----

    private fun armThenHit(contactInMs: Long, kind: (RallyDuelEngine) -> Boolean): RallyDuelEngine {
        val x = RD_PLAYER_FACE + RD_BALL_R + 200f * contactInMs / 1000f
        val e = playEngine(balls = listOf(toPlayer(x, 88f, 200f)), playerY = 88f)
        assertTrue(kind(e))
        assertTrue(e.until(2_000L) { it.hitsPlayer > 0 })
        return e
    }

    @Test fun `a smash pressed within 120 ms before contact multiplies the speed by 1_4 and flattens it`() {
        val e = armThenHit(100L) { it.smash() }
        val b = e.state.balls.single()
        assertEquals(1, e.state.smashHits)
        assertEquals(RD_HIT_SMASH, e.state.lastPlayerHitKind)
        assertEquals(kotlin.math.min(RD_LADDER[0].ballCap, 200f * RD_LADDER[0].ramp) * 1.4f, b.speedOf(), 1.5f)
        assertTrue(b.smashed)
    }

    @Test fun `a smash pressed too early expires and the return is plain`() {
        val e = armThenHit(240L) { it.smash() }
        assertEquals(0, e.state.smashHits)
        assertEquals(kotlin.math.min(RD_LADDER[0].ballCap, 200f * RD_LADDER[0].ramp), e.state.balls.single().speedOf(), 1.5f)
        assertEquals(1, e.state.smashesWhiffed)
    }

    @Test fun `a smash can exceed the cap to 300 for that shot only`() {
        val x = RD_PLAYER_FACE + RD_BALL_R + 20f
        val e = playEngine(matchNo = 7, balls = listOf(toPlayer(x, 88f, 255f)), playerY = 88f)
        e.smash()
        e.until(1_000L) { it.hitsPlayer > 0 }
        assertEquals(RD_SMASH_CAP, e.state.balls.single().speedOf(), 0.5f)
    }

    @Test fun `smash cooldown is 2 s and a second press inside it is rejected`() {
        val e = playEngine(balls = listOf(RallyBall(1, 80f, 88f, 0f, 0f)))
        assertTrue(e.smash())
        assertFalse(e.smash())
        e.run(1_900L)
        assertFalse(e.smash())
        e.run(150L)
        assertTrue(e.smash())
    }

    @Test fun `a smash pressed just after your return upgrades that ball`() {
        val e = armThenHit(30L) { true }
        assertEquals(0, e.state.smashHits)
        val before = e.state.balls.single().speedOf()
        e.run(50L)
        assertTrue(e.smash())
        assertEquals(1, e.state.smashHits)
        assertEquals(before * 1.4f, e.state.balls.single().speedOf(), before * 0.05f)
        assertTrue(e.state.balls.single().smashed)
    }

    @Test fun `a smash pressed long after contact only arms for the next one`() {
        val e = armThenHit(30L) { true }
        e.run(400L)
        assertTrue(e.smash())
        assertEquals(0, e.state.smashHits)
        assertTrue(e.state.smashArmMs > 0L)
    }

    @Test fun `curve applies lateral acceleration for 600 ms only when B was pressed`() {
        val plain = armThenHit(100L) { true }
        assertEquals(0L, plain.state.balls.single().curveMs)
        val e = armThenHit(100L) { it.curve() }
        val b = e.state.balls.single()
        assertEquals(1, e.state.curveHits)
        assertEquals(RD_CURVE_MS, b.curveMs)
        assertEquals(RD_CURVE_ACCEL, abs(b.curveAcc), 0.01f)
        assertTrue(b.curved)
        val vy0 = b.vy
        e.run(RD_CURVE_MS + 20L)
        val after = e.state.balls.single()
        assertEquals(0L, after.curveMs)
        assertEquals(RD_CURVE_ACCEL * RD_CURVE_MS / 1000f, abs(after.vy - vy0), 6f)
    }

    @Test fun `curve bends toward the paddle motion`() {
        val up = playEngine(balls = listOf(toPlayer(30f, 88f, 200f)), playerY = 88f)
        up.moveUp(true)
        up.curve()
        up.until(1_000L) { it.hitsPlayer > 0 }
        assertTrue("moving up curves up", up.state.balls.single().curveAcc < 0f)
        val down = playEngine(balls = listOf(toPlayer(30f, 88f, 200f)), playerY = 88f)
        down.moveDown(true)
        down.curve()
        down.until(1_000L) { it.hitsPlayer > 0 }
        assertTrue("moving down curves down", down.state.balls.single().curveAcc > 0f)
    }

    @Test fun `curve cooldown is 1_2 s`() {
        val e = playEngine(balls = listOf(RallyBall(1, 80f, 88f, 0f, 0f)))
        assertTrue(e.curve())
        assertFalse(e.curve())
        e.run(1_150L)
        assertFalse(e.curve())
        e.run(100L)
        assertTrue(e.curve())
    }

    @Test fun `shot buttons are rejected outside play`() {
        val e = rdEngine()
        assertFalse(e.smash()); assertFalse(e.curve())
        e.forceForTest(stage = RallyStage.Serve)
        assertFalse(e.smash()); assertFalse(e.curve())
        e.forceForTest(stage = RallyStage.PointPause)
        assertFalse(e.smash()); assertFalse(e.curve())
    }

    // ---- Scoring ----

    @Test fun `rally multiplier bands`() {
        assertEquals(listOf(1, 1, 2, 2, 3, 3, 4, 4, 5, 5), listOf(0, 4, 5, 9, 10, 14, 15, 19, 20, 99).map(::rallyMultiplier))
        assertEquals(100, pointValue(0)); assertEquals(500, pointValue(25))
    }

    @Test fun `winning a point scores 100 times the rally multiplier`() {
        val e = playEngine(balls = listOf(toBot(150f, 20f + 10f, 200f)), botY = 140f, rally = 10)
        e.forceForTest(mind = BotMind(approaching = true, thinkMs = 99_999L))
        e.run(300L)
        assertEquals(1, e.state.playerPts)
        assertEquals(300, e.state.score)
    }

    @Test fun `a sweet spot return within 3 px of the paddle centre earns 10`() {
        val sweet = playEngine(balls = listOf(toPlayer(40f, 90f, 100f)), playerY = 88f)
        sweet.until(1_000L) { it.hitsPlayer > 0 }
        assertEquals(10, sweet.state.score); assertEquals(1, sweet.state.sweetSpots)
        val off = playEngine(balls = listOf(toPlayer(40f, 93f, 100f)), playerY = 88f)
        off.until(1_000L) { it.hitsPlayer > 0 }
        assertEquals(0, off.state.score)
    }

    @Test fun `winning a point with a smash adds 50`() {
        val b = RallyBall(1, 140f, 40f, 250f, 0f, lastTouch = RD_PLAYER, smashed = true)
        val e = playEngine(balls = listOf(b), botY = 140f)
        e.forceForTest(mind = BotMind(approaching = true, thinkMs = 99_999L))
        e.run(300L)
        assertEquals(1, e.state.smashWins)
        assertEquals(150, e.state.score)
    }

    // ---- Match rules ----

    private fun winPoint(e: RallyDuelEngine) {
        e.forceForTest(stage = RallyStage.Play, balls = listOf(toBot(140f, 40f, 250f)), botY = 140f)
        e.forceForTest(mind = BotMind(approaching = true, thinkMs = 99_999L))
        e.run(200L)
    }

    private fun losePoint(e: RallyDuelEngine) {
        e.forceForTest(stage = RallyStage.Play, balls = listOf(toPlayer(20f, 40f, 250f)), playerY = 140f)
        e.run(200L)
    }

    @Test fun `first to 7 wins and the match ends exactly once`() {
        val e = playEngine(playerPts = 6)
        winPoint(e)
        assertEquals(7, e.state.playerPts)
        assertEquals(RD_RESULT_WON, e.state.matchResult)
        e.run(RD_POINT_PAUSE_MS + 20L)
        assertEquals(1, e.state.matchesWonCount)
        assertEquals(1, e.state.matchWins)
        assertEquals(RallyStage.MatchWon, e.state.stage)
        e.run(RD_MATCH_WON_MS + 20L)
        assertEquals(1, e.state.matchesWonCount)
    }

    @Test fun `7-6 is not a win and the match goes on`() {
        val e = playEngine(playerPts = 6, botPts = 6)
        winPoint(e)
        assertEquals(RD_RESULT_NONE, e.state.matchResult)
        assertEquals(RallyStage.PointPause, e.state.stage)
    }

    @Test fun `a two point lead after 7 wins and the cap ends it at 9`() {
        val e = playEngine(playerPts = 7, botPts = 6)
        winPoint(e)
        assertEquals(RD_RESULT_WON, e.state.matchResult)
        val cap = playEngine(playerPts = 8, botPts = 8)
        winPoint(cap)
        assertEquals(9, cap.state.playerPts)
        assertEquals(RD_RESULT_WON, cap.state.matchResult)
    }

    @Test fun `matchWinner pure rules`() {
        assertEquals(RD_NONE, matchWinner(6, 5, 7)); assertEquals(RD_NONE, matchWinner(7, 6, 7))
        assertEquals(RD_PLAYER, matchWinner(7, 5, 7)); assertEquals(RD_BOT, matchWinner(3, 7, 7))
        assertEquals(RD_NONE, matchWinner(8, 8, 7)); assertEquals(RD_PLAYER, matchWinner(9, 8, 7)); assertEquals(RD_BOT, matchWinner(8, 9, 7))
        assertEquals(RD_NONE, matchWinner(10, 9, 9)); assertEquals(RD_PLAYER, matchWinner(11, 10, 9))
    }

    @Test fun `a won match banks a 500 times rank bonus and moves to the ladder strip`() {
        val e = playEngine(matchNo = 3, playerPts = 6)
        winPoint(e)
        val before = e.state.score
        e.run(RD_POINT_PAUSE_MS + 20L)
        assertEquals(before + 1_500, e.state.score)
        e.run(RD_MATCH_WON_MS + 20L)
        assertEquals(RallyStage.Strip, e.state.stage)
        e.run(RD_STRIP_MS + 20L)
        assertEquals(4, e.state.matchNo)
        assertEquals(RallyStage.Intro, e.state.stage)
        assertEquals(0, e.state.playerPts)
    }

    // ---- Second wind ----

    @Test fun `a second wind is earned every 2 match wins and never exceeds one`() {
        val e = playEngine(playerPts = 6)
        winPoint(e); e.run(RD_POINT_PAUSE_MS + 20L)
        assertEquals(0, e.state.windBanked)
        e.forceForTest(matchNo = 2, playerPts = 6, stage = RallyStage.Play)
        winPoint(e); e.run(RD_POINT_PAUSE_MS + 20L)
        assertEquals(2, e.state.matchWins)
        assertEquals(1, e.state.windBanked)
        e.forceForTest(matchNo = 3, playerPts = 6, stage = RallyStage.Play)
        winPoint(e); e.run(RD_POINT_PAUSE_MS + 20L)
        e.forceForTest(matchNo = 4, playerPts = 6, stage = RallyStage.Play)
        winPoint(e); e.run(RD_POINT_PAUSE_MS + 20L)
        assertEquals(1, e.state.windBanked)
    }

    @Test fun `a lost match with a second wind replays from 3-3 with your serve`() {
        val e = playEngine(matchNo = 2, playerPts = 2, botPts = 6, windBanked = 1)
        e.forceForTest(server = RD_BOT)
        losePoint(e)
        assertEquals(RD_RESULT_LOST, e.state.matchResult)
        e.run(RD_POINT_PAUSE_MS + 20L)
        val s = e.state
        assertEquals(RallyStage.SecondWind, s.stage)
        assertEquals(3, s.playerPts); assertEquals(3, s.botPts)
        assertEquals(RD_PLAYER, s.server)
        assertEquals(0, s.windBanked)
        assertEquals(1, s.secondWindsUsed)
        assertEquals(2, s.matchNo)
        e.run(RD_SECOND_WIND_MS + 20L)
        assertEquals(RallyStage.Serve, e.state.stage)
    }

    @Test fun `a lost match without a second wind ends the run once`() {
        val e = playEngine(playerPts = 2, botPts = 6)
        losePoint(e)
        e.run(RD_POINT_PAUSE_MS + 20L)
        assertEquals(RallyStage.RunOver, e.state.stage)
        assertEquals(RallyDuelPhase.Running, e.state.phase)
        e.run(RD_RUN_OVER_MS + 20L)
        assertEquals(RallyDuelPhase.GameOver, e.state.phase)
        assertTrue(e.isGameOver())
    }

    // ---- Pause and input gating ----

    @Test fun `pause freezes ball timers particles and the bot`() {
        val e = playEngine(balls = listOf(toBot(60f, 80f, 150f)))
        e.smash()
        e.run(200L)
        e.pause()
        val frozen = e.state
        val active = e.particles.activeCount()
        e.run(2_000L)
        assertEquals(frozen, e.state)
        assertEquals(active, e.particles.activeCount())
        e.resume()
        e.run(100L)
        assertTrue(e.state.balls[0].x > frozen.balls[0].x)
    }

    @Test fun `no input has any effect while paused or on the game over screen`() {
        val e = playEngine(balls = listOf(toBot(60f, 80f, 150f)))
        e.pause()
        val s = e.state
        assertFalse(e.moveUp(true)); assertFalse(e.moveDown(true)); assertFalse(e.smash()); assertFalse(e.curve()); assertFalse(e.skipIntro())
        assertEquals(s, e.state)
        val over = playEngine(playerPts = 2, botPts = 6)
        losePoint(over)
        over.run(RD_POINT_PAUSE_MS + RD_RUN_OVER_MS + 100L)
        assertTrue(over.isGameOver())
        val g = over.state
        assertFalse(over.moveUp(true)); assertFalse(over.smash()); assertFalse(over.curve())
        over.tick(100L)
        assertEquals(g, over.state)
    }

    @Test fun `pause clears the paddle latches`() {
        val e = playEngine()
        e.moveUp(true)
        e.pause()
        assertFalse(e.state.upHeld)
    }

    // ---- Paddles ----

    @Test fun `the paddle moves up and down at 150 px per s after a 90 ms ramp`() {
        val e = playEngine(playerY = 88f)
        e.moveUp(true)
        e.run(250L)
        val travelled = 88f - e.state.playerY
        assertEquals(150f * 0.25f - 150f * 0.045f, travelled, 3f)
        e.moveUp(false)
        e.run(300L)
        val rest = e.state.playerY
        e.run(300L)
        assertEquals(rest, e.state.playerY, 0.01f)
    }

    @Test fun `the paddle never leaves the court`() {
        val e = playEngine()
        e.moveUp(true)
        e.run(3_000L)
        assertEquals(RD_COURT_T + e.state.playerHalf, e.state.playerY, 0.01f)
        e.moveUp(false); e.moveDown(true)
        e.run(3_000L)
        assertEquals(RD_COURT_B - e.state.playerHalf, e.state.playerY, 0.01f)
    }

    // ---- Power-ups ----

    @Test fun `a power-up spawns at the court centre between 12 and 18 s and never within 3 s of a serve`() {
        val e = playEngine(balls = listOf(RallyBall(1, 80f, 88f, 0f, 0f)))
        e.forceForTest(puSpawnMs = 100L, sinceLaunchMs = 0L)
        e.run(2_500L)
        assertNull(e.state.pickup)
        e.run(700L)
        val p = e.state.pickup
        assertNotNull(p)
        assertEquals(80f, p!!.x, 0.01f)
    }

    @Test fun `spawn interval is 12 to 18 s`() {
        val lo = rdEngine { 0 }.state.puSpawnMs
        val hi = rdEngine { it - 1 }.state.puSpawnMs
        assertEquals(12_000L, lo); assertEquals(18_000L, hi)
    }

    @Test fun `only one power-up is on court at a time`() {
        val e = playEngine(balls = listOf(RallyBall(1, 80f, 140f, 0f, 0f)))
        e.forceForTest(puSpawnMs = 0L, sinceLaunchMs = 4_000L)
        e.run(300L)
        val first = e.state.pickup
        assertNotNull(first)
        e.forceForTest(puSpawnMs = 0L)
        e.run(300L)
        assertEquals(first!!.kind, e.state.pickup!!.kind)
    }

    @Test fun `rank unlocks decide which power-ups can spawn`() {
        assertEquals(listOf(RallyPowerUp.Big), unlockedPowerUps(1))
        assertEquals(setOf(RallyPowerUp.Big, RallyPowerUp.Multi), unlockedPowerUps(2).toSet())
        assertTrue(RallyPowerUp.Shrink in unlockedPowerUps(3))
        assertTrue(RallyPowerUp.Slow in unlockedPowerUps(4))
        assertFalse(RallyPowerUp.Freeze in unlockedPowerUps(5))
        assertEquals(RallyPowerUp.entries.toSet(), unlockedPowerUps(6).toSet())
    }

    private fun pickupOn(kind: RallyPowerUp, touch: Int, matchNo: Int = 6): RallyDuelEngine {
        val e = playEngine(matchNo = matchNo, balls = listOf(RallyBall(1, 80f, 88f, 0f, 0f, lastTouch = touch)))
        e.forceForTest(pickup = Pickup(kind, 80f, 88f, 0f, 0L))
        e.tick(8L)
        return e
    }

    @Test fun `the last player to touch the ball takes the pickup`() {
        val mine = pickupOn(RallyPowerUp.Big, RD_PLAYER)
        assertTrue(mine.state.playerBigMs > 0L); assertEquals(0L, mine.state.botBigMs)
        assertEquals(1, mine.state.powerUpsGained); assertNull(mine.state.pickup)
        val theirs = pickupOn(RallyPowerUp.Big, RD_BOT)
        assertTrue(theirs.state.botBigMs > 0L); assertEquals(0L, theirs.state.playerBigMs)
    }

    @Test fun `an untouched serve takes nothing`() {
        val e = pickupOn(RallyPowerUp.Big, RD_NONE)
        assertNotNull(e.state.pickup)
        assertEquals(0, e.state.powerUpsGained)
    }

    @Test fun `BIG makes the paddle 30 percent longer for 10 s and expires`() {
        val e = pickupOn(RallyPowerUp.Big, RD_PLAYER)
        assertEquals(RD_PADDLE_H * 1.3f / 2f, e.state.playerHalf, 0.01f)
        e.forceForTest(balls = emptyList())
        e.run(10_100L)
        assertEquals(RD_PADDLE_H / 2f, e.state.playerHalf, 0.01f)
    }

    @Test fun `SHRINK from you shrinks the bot but from the bot it shrinks you`() {
        val mine = pickupOn(RallyPowerUp.Shrink, RD_PLAYER)
        assertTrue(mine.state.botShrinkMs > 0L)
        assertEquals(RD_PADDLE_H * 0.7f, mine.state.botLength, 0.01f)
        val theirs = pickupOn(RallyPowerUp.Shrink, RD_BOT)
        assertTrue(theirs.state.playerShrinkMs > 0L)
        assertEquals(RD_PADDLE_H * 0.7f / 2f, theirs.state.playerHalf, 0.01f)
    }

    @Test fun `SLOW takes 25 percent off the ball for 6 s and mirrors onto your paddle when the bot takes it`() {
        val mine = pickupOn(RallyPowerUp.Slow, RD_PLAYER)
        assertEquals(0.75f, mine.state.ballFactor, 0f)
        val x0 = mine.state.balls[0].x
        mine.forceForTest(balls = listOf(toBot(60f, 88f, 100f)))
        mine.tick(100L)
        assertEquals(60f + 100f * 0.1f * 0.75f, mine.state.balls[0].x, 0.3f)
        mine.forceForTest(balls = emptyList())
        mine.run(6_100L)
        assertEquals(1f, mine.state.ballFactor, 0f)
        val theirs = pickupOn(RallyPowerUp.Slow, RD_BOT)
        assertEquals(RD_PLAYER_SPEED * 0.75f, theirs.state.playerSpeed, 0.01f)
        assertTrue(x0 >= 0f)
    }

    @Test fun `FREEZE holds the bot for 1_2 s and a bot pickup freezes you`() {
        val mine = pickupOn(RallyPowerUp.Freeze, RD_PLAYER)
        assertTrue(mine.state.botFrozen)
        mine.forceForTest(balls = emptyList(), botY = 60f)
        mine.forceForTest(mind = BotMind(targetY = 130f))
        mine.run(1_000L)
        assertEquals(60f, mine.state.botY, 0.01f)
        mine.run(400L)
        assertFalse(mine.state.botFrozen)
        val theirs = pickupOn(RallyPowerUp.Freeze, RD_BOT)
        assertTrue(theirs.state.playerFrozen)
    }

    @Test fun `MULTI adds a second ball for 8 s then removes it`() {
        val e = pickupOn(RallyPowerUp.Multi, RD_PLAYER)
        assertEquals(2, e.state.balls.size)
        e.forceForTest(balls = e.state.balls.map { it.copy(vx = 0f, vy = 0f) })
        e.run(7_900L)
        assertEquals(2, e.state.balls.size)
        e.run(300L)
        assertEquals(1, e.state.balls.size)
    }

    @Test fun `with MULTI each ball that leaves the court scores its own point`() {
        val a = toBot(140f, 40f, 250f, id = 1)
        val b = toBot(140f, 60f, 250f, id = 2)
        val e = playEngine(balls = listOf(a, b), botY = 140f)
        e.forceForTest(multiMs = 8_000L, mind = BotMind(approaching = true, thinkMs = 99_999L))
        e.run(300L)
        assertEquals(2, e.state.playerPts)
        assertEquals(RallyStage.PointPause, e.state.stage)
    }

    @Test fun `with MULTI the rally goes on while one ball is still in flight`() {
        val a = toBot(140f, 40f, 250f, id = 1)
        val b = RallyBall(2, 60f, 90f, 0f, 20f)
        val e = playEngine(balls = listOf(a, b), botY = 140f)
        e.forceForTest(multiMs = 8_000L, mind = BotMind(approaching = true, thinkMs = 99_999L))
        e.run(300L)
        assertEquals(1, e.state.playerPts)
        assertEquals(RallyStage.Play, e.state.stage)
        assertEquals(1, e.state.balls.size)
    }

    // ---- Determinism and AI sanity ----

    @Test fun `identical seeds give identical simulations`() {
        fun trace(): List<RallyDuelState> {
            val e = RallyDuelEngine(seeded(7))
            e.forceForTest(matchNo = 5, stage = RallyStage.Serve)
            val out = ArrayList<RallyDuelState>()
            repeat(400) { e.tick(16L); if (it % 20 == 0) out.add(e.state) }
            return out
        }
        assertEquals(trace(), trace())
    }

    @Test fun `the bot paddle never moves faster than its speed`() {
        val e = playEngine(matchNo = 1, balls = listOf(toBot(20f, 40f, 150f, vy = 60f)), botY = 88f)
        var last = e.state.botY
        repeat(100) {
            e.tick(16L)
            val d = abs(e.state.botY - last)
            assertTrue("moved $d in 16 ms", d <= 90f * 0.016f * 1.05f + 0.01f)
            last = e.state.botY
        }
    }

    @Test fun `bot returns fire the bot hit counter and head back to the player`() {
        val e = playEngine(balls = listOf(toBot(130f, 88f, 120f)), botY = 88f)
        e.until(2_000L) { it.hitsBot > 0 }
        assertEquals(1, e.state.hitsBot)
        assertTrue(e.state.balls.single().vx < 0f)
        assertEquals(RD_BOT, e.state.balls.single().lastTouch)
    }

    @Test fun `milestones count at rally 10 and 20`() {
        val e = playEngine(balls = listOf(toPlayer(40f, 88f, 100f)), rally = 9)
        e.until(1_000L) { it.hitsPlayer > 0 }
        assertEquals(1, e.state.milestones)
        val f = playEngine(balls = listOf(toPlayer(40f, 88f, 100f)), rally = 19)
        f.until(1_000L) { it.hitsPlayer > 0 }
        assertEquals(1, f.state.milestones)
        val g = playEngine(balls = listOf(toPlayer(40f, 88f, 100f)), rally = 4)
        g.until(1_000L) { it.hitsPlayer > 0 }
        assertEquals(0, g.state.milestones)
    }

    @Test fun `best rally is tracked across the run`() {
        val e = playEngine(balls = listOf(toPlayer(40f, 88f, 100f)), rally = 11)
        e.until(1_000L) { it.hitsPlayer > 0 }
        assertEquals(12, e.state.bestRally)
    }
}
