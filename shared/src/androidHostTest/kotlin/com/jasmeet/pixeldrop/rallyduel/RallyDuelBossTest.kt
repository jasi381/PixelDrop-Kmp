package com.jasmeet.pixeldrop.rallyduel

import com.jasmeet.pixeldrop.ui.components.pixelTextSupports
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class RallyDuelBossTest {

    // ---- Ladder data ----

    @Test fun `the ladder is ROOKIE WALL BOLT BULWARK SPIN TRICK SAGE ZENITH`() {
        assertEquals(
            listOf("ROOKIE", "WALL", "BOLT", "BULWARK", "SPIN", "TRICK", "SAGE", "ZENITH"),
            RD_LADDER.map { it.name },
        )
        assertEquals((1..8).toList(), RD_LADDER.map { it.rank })
        assertEquals(BossKind.Mid, RD_LADDER[3].boss); assertEquals(BossKind.Final, RD_LADDER[7].boss)
        assertEquals(6, RD_LADDER.count { !it.isBoss })
    }

    @Test fun `regular ranks get faster and quicker and ZENITH tops them`() {
        val regular = RD_LADDER.filter { !it.isBoss }
        for (i in 1 until regular.size) {
            assertTrue(regular[i].speed >= regular[i - 1].speed)
            assertTrue(regular[i].reactionMs <= regular[i - 1].reactionMs)
        }
        val zenith = RD_LADDER[7]
        assertTrue(regular.all { zenith.speed >= it.speed && zenith.reactionMs <= it.reactionMs })
    }

    @Test fun `every rank and the endless cup respects the fairness floors`() {
        for (m in 1..80) {
            val o = opponentFor(m)
            assertTrue("$m reaction", o.reactionMs >= RD_MIN_REACTION_MS)
            assertTrue("$m aim", o.aimError >= RD_MIN_AIM_ERROR)
            assertTrue("$m speed", o.speed <= RD_ENDLESS_SPEED_MAX || m <= 8)
            for (curved in listOf(false, true)) for (smashed in listOf(false, true)) {
                assertTrue(OpponentAi.reaction(o, smashed) >= RD_MIN_REACTION_MS)
                assertTrue(OpponentAi.aimError(o, curved, smashed) >= RD_MIN_AIM_ERROR)
            }
            assertTrue("$m overdrive stays bounded", OpponentAi.speed(o, 3) <= RD_ENDLESS_SPEED_MAX * RD_OVERDRIVE_SPEED + 0.01f)
        }
    }

    @Test fun `the endless cup alternates scaled BULWARK and ZENITH remixes`() {
        assertEquals("BULWARK", opponentFor(9).name); assertEquals("ZENITH", opponentFor(10).name)
        assertEquals("BULWARK", opponentFor(11).name); assertEquals("ZENITH", opponentFor(12).name)
        assertEquals(RD_LADDER[3].speed + 6f, opponentFor(9).speed, 0.01f)
        assertEquals(RD_LADDER[7].speed + 6f, opponentFor(10).speed, 0.01f)
        assertEquals(RD_LADDER[7].speed + 12f, opponentFor(12).speed, 0.01f)
        assertEquals(RD_LADDER[3].reactionMs - 4L, opponentFor(9).reactionMs)
        assertEquals(RD_MIN_REACTION_MS, opponentFor(40).reactionMs)
        assertEquals(RD_ENDLESS_SPEED_MAX, opponentFor(60).speed, 0f)
        assertEquals(BossKind.Mid, opponentFor(9).boss); assertEquals(BossKind.Final, opponentFor(10).boss)
        assertEquals(9, opponentFor(10).target)
    }

    @Test fun `intro card lines are present short and glyph safe`() {
        for (o in RD_LADDER) {
            assertTrue("${o.name} strong", o.strong.isNotEmpty()); assertTrue("${o.name} weak", o.weak.isNotEmpty())
            val lines = o.strong + o.weak + o.title + o.name
            for (l in lines) {
                assertTrue("'$l' glyphs", pixelTextSupports(l))
                assertTrue("'$l' too long", l.length <= 22)
            }
            assertTrue("'${o.tip}' glyphs", pixelTextSupports(o.tip)); assertTrue(o.tip.length <= 25)
            if (o.isBoss) { assertEquals(2, o.strong.size); assertEquals(2, o.weak.size) } else { assertEquals(1, o.strong.size); assertEquals(1, o.weak.size) }
        }
    }

    // ---- Regular opponents: every weakness is real ----

    @Test fun `BOLT is weaker against curves`() {
        val o = RD_LADDER[2]
        assertTrue(OpponentAi.aimError(o, true, false) > OpponentAi.aimError(o, false, false) * 1.5f)
    }

    @Test fun `SPIN reacts slowly to a smashed ball and SAGE is thrown by speed changes`() {
        val spin = RD_LADDER[4]
        assertTrue(OpponentAi.reaction(spin, true) > OpponentAi.reaction(spin, false) * 1.5)
        val sage = RD_LADDER[6]
        assertTrue(OpponentAi.aimError(sage, false, true) > OpponentAi.aimError(sage, false, false) * 1.5f)
        assertTrue(OpponentAi.reaction(sage, true) > OpponentAi.reaction(sage, false) * 2)
    }

    @Test fun `TRICK freezes for a while after its own smash`() {
        val e = playEngine(matchNo = 6, balls = listOf(toBot(130f, 88f, 150f)), botY = 88f)
        e.forceForTest(mind = BotMind(approaching = true, thinkMs = 99_999L, wantSmash = true))
        e.until(1_000L) { it.hitsBot > 0 }
        assertTrue(e.state.botRecoverMs > 0L)
        assertTrue(e.state.botFrozen)
        e.forceForTest(balls = emptyList())
        e.run(1_200L)
        assertFalse(e.state.botFrozen)
    }

    @Test fun `ROOKIE and WALL have wider paddles`() {
        assertTrue(RD_LADDER[0].paddleScale > 1f && RD_LADDER[1].paddleScale > RD_LADDER[0].paddleScale)
    }

    private fun missRate(matchNo: Int, smashed: Boolean, speed: Float, n: Int = 200, seedBase: Int = 1): Float {
        var misses = 0
        val rng = Random(seedBase)
        for (i in 0 until n) {
            val e = RallyDuelEngine(seeded(i * 13 + seedBase))
            e.forceForTest(matchNo = matchNo)
            val ang = Math.toRadians((rng.nextInt(61) - 30).toDouble())
            val vy = (speed * Math.sin(ang)).toFloat()
            val ball = RallyBall(1, 18f, 40f + rng.nextInt(96), (speed * Math.cos(ang)).toFloat(), vy, lastTouch = RD_PLAYER, smashed = smashed)
            e.forceForTest(stage = RallyStage.Play, balls = listOf(ball), playerY = 88f, botY = 41f + rng.nextInt(94), puSpawnMs = 1_000_000L)
            e.until(4_000L) { it.hitsBot > 0 || it.playerPts > 0 }
            if (e.state.hitsBot == 0) misses++
        }
        return misses / n.toFloat()
    }

    @Test fun `measured SPIN misses far more smashed balls than plain ones`() {
        val plain = missRate(5, false, 300f)
        val smashed = missRate(5, true, 300f)
        assertTrue("plain $plain smashed $smashed", smashed > plain + 0.2f)
    }

    @Test fun `measured ROOKIE and WALL drop a real share of ordinary rallies so a beginner can win points`() {
        val rookie = missRate(1, false, 110f)
        val wall = missRate(2, false, 120f)
        val bolt = missRate(3, false, 140f)
        assertTrue("rookie $rookie", rookie >= 0.35f)
        assertTrue("wall $wall", wall >= 0.25f)
        assertTrue("easy ranks stay easier than the next ones: rookie $rookie wall $wall bolt $bolt", rookie >= wall && wall >= bolt - 0.02f)
    }

    @Test fun `measured the ladder gets harder to beat with plain smashes`() {
        val rookie = missRate(1, true, 300f)
        val sage = missRate(7, false, 300f)
        val zenith = missRate(8, true, 300f)
        assertTrue("rookie $rookie zenith $zenith", rookie > zenith)
        assertTrue("sage unflagged $sage", sage < 0.3f)
        assertTrue("even ZENITH can be beaten by a smash ($zenith)", zenith > 0.02f)
        assertTrue("but ZENITH still returns most shots ($zenith)", zenith < 0.5f)
    }

    // ---- BULWARK ----

    private fun bulwark(botY: Float = 88f): RallyDuelEngine {
        val e = playEngine(matchNo = 4, botY = botY, playerPts = 3, botPts = 2)
        e.forceForTest(botFreezeMs = 60_000L)
        return e
    }

    @Test fun `BULWARK has the boss numbers`() {
        val o = RD_LADDER[3]
        assertEquals(80f, o.speed, 0f); assertEquals(260L, o.reactionMs); assertEquals(1.6f, o.paddleScale, 0f)
        assertEquals(1.1f, o.returnBonus, 0f); assertEquals(2f, o.aimMulCurve, 0f); assertEquals(7, o.target)
        assertEquals(RD_PADDLE_H * 1.6f, bulwark().state.botLength, 0.01f)
    }

    @Test fun `BULWARK returns are 10 percent faster than a regular bot's`() {
        val b = playEngine(random = { 99 }, matchNo = 4, botY = 88f)
        b.forceForTest(balls = listOf(toBot(130f, 88f, 100f)))
        b.until(1_000L) { it.hitsBot > 0 }
        assertEquals(100f * RD_LADDER[3].ramp * 1.1f, b.state.balls.single().speedOf(), 0.6f)
        val r = playEngine(matchNo = 1, balls = listOf(toBot(130f, 88f, 100f)), botY = 88f)
        r.until(1_000L) { it.hitsBot > 0 }
        assertEquals(100f * RD_LADDER[0].ramp, r.state.balls.single().speedOf(), 0.6f)
    }

    @Test fun `the weak spot swaps ends every 2_5 s and telegraphs 400 ms before moving`() {
        val e = bulwark()
        assertTrue(e.state.weakTop)
        e.run(2_000L)
        assertTrue(e.state.weakTop); assertFalse(e.state.weakTelegraph)
        e.run(50L)
        assertTrue(e.state.weakTop); assertFalse(e.state.weakTelegraph)
        e.run(70L)
        assertTrue("telegraph window open", e.state.weakTelegraph); assertTrue(e.state.weakTop)
        e.run(400L)
        assertFalse("moved", e.state.weakTop); assertFalse(e.state.weakTelegraph)
        e.run(2_500L)
        assertTrue(e.state.weakTop)
        assertEquals(8f, RD_WEAK_SPOT_PX, 0f)
    }

    private fun smashAt(e: RallyDuelEngine, y: Float, smashed: Boolean = true) {
        e.forceForTest(balls = listOf(RallyBall(1, 130f, y, 250f, 0f, lastTouch = RD_PLAYER, smashed = smashed)))
        e.until(1_000L) { it.hitsBot > 0 }
    }

    @Test fun `a smash on the weak spot cracks the wall`() {
        val e = bulwark()
        smashAt(e, 70f)
        val s = e.state
        assertEquals(1, s.weakBreaks)
        assertEquals(1, s.botPts)
        assertTrue(s.crackMs > 0L && s.bossFlashMs > 0L)
        assertEquals(RD_PADDLE_H * 1.6f * 0.6f, s.botLength, 0.01f)
    }

    @Test fun `the crack shrinks the paddle 40 percent for 8 s then heals`() {
        val e = bulwark()
        smashAt(e, 70f)
        e.forceForTest(balls = emptyList())
        e.run(7_800L)
        assertEquals(RD_PADDLE_H * 1.6f * 0.6f, e.state.botLength, 0.01f)
        e.run(400L)
        assertEquals(RD_PADDLE_H * 1.6f, e.state.botLength, 0.01f)
    }

    @Test fun `the crack never takes the boss below zero points`() {
        val e = playEngine(matchNo = 4, botY = 88f, botPts = 0)
        e.forceForTest(botFreezeMs = 60_000L)
        smashAt(e, 70f)
        assertEquals(0, e.state.botPts)
        assertEquals(1, e.state.weakBreaks)
    }

    @Test fun `only a smash on the glowing end cracks it`() {
        val plain = bulwark(); smashAt(plain, 70f, smashed = false)
        assertEquals(0, plain.state.weakBreaks)
        val middle = bulwark(); smashAt(middle, 88f)
        assertEquals(0, middle.state.weakBreaks)
        val wrongEnd = bulwark(); smashAt(wrongEnd, 106f)
        assertEquals("weak spot is on top", 0, wrongEnd.state.weakBreaks)
        val bottom = bulwark(); bottom.forceForTest(weakTop = false); smashAt(bottom, 106f)
        assertEquals(1, bottom.state.weakBreaks)
    }

    private fun nearMissRate(curved: Boolean): Float {
        var misses = 0
        val rng = Random(5)
        for (i in 0 until 300) {
            val e = RallyDuelEngine(seeded(i * 17 + 3))
            e.forceForTest(matchNo = 4)
            val vy = (rng.nextInt(61) - 30).toFloat()
            val acc = if (rng.nextBoolean()) 90f else -90f
            val ball = RallyBall(
                1, 18f, 88f, 150f, vy, curveMs = if (curved) 600L else 0L, curveAcc = if (curved) acc else 0f,
                lastTouch = RD_PLAYER, curved = curved,
            )
            e.forceForTest(stage = RallyStage.Play, balls = listOf(ball), playerY = 88f, botY = 88f + vy * 0.9f, puSpawnMs = 1_000_000L)
            e.until(4_000L) { it.hitsBot > 0 || it.playerPts > 0 }
            if (e.state.hitsBot == 0) misses++
        }
        return misses / 300f
    }

    @Test fun `measured BULWARK is curve-blind and misses curved balls far more than straight ones`() {
        val straight = nearMissRate(false)
        val curved = nearMissRate(true)
        assertTrue("straight $straight stays near its blunder rate", straight <= RD_LADDER[3].blunderPct / 100f + 0.05f)
        assertTrue("curved $curved vs straight $straight", curved > straight + 0.08f)
    }

    // ---- ZENITH ----

    private fun zenith(playerPts: Int = 0, botPts: Int = 0): RallyDuelEngine {
        val e = playEngine(matchNo = 8, playerPts = playerPts, botPts = botPts, botY = 88f)
        e.forceForTest(botFreezeMs = 60_000L)
        return e
    }

    @Test fun `ZENITH is the final boss to 9 with three phases by your points`() {
        val o = RD_LADDER[7]
        assertEquals(BossKind.Final, o.boss); assertEquals(9, o.target); assertEquals(11, o.winCap)
        assertEquals(185f, o.speed, 0f); assertEquals(150L, o.reactionMs); assertEquals(40, o.smashPct)
        assertEquals(listOf(1, 1, 1, 2, 2, 2, 3, 3, 3), (0..8).map(::zenithPhaseFor))
        assertEquals(1, zenith(2).state.bossPhase); assertEquals(2, zenith(3).state.bossPhase); assertEquals(3, zenith(6).state.bossPhase)
    }

    @Test fun `ZENITH matches go to 9 and win by two up to 11`() {
        assertEquals(RD_NONE, matchWinner(9, 8, 9)); assertEquals(RD_PLAYER, matchWinner(10, 8, 9))
        assertEquals(RD_NONE, matchWinner(10, 10, 9)); assertEquals(RD_PLAYER, matchWinner(11, 10, 9)); assertEquals(RD_BOT, matchWinner(10, 11, 9))
    }

    private fun scoreOnZenith(e: RallyDuelEngine) {
        e.forceForTest(balls = listOf(toBot(140f, 40f, 250f)), botY = 140f, botFreezeMs = 60_000L)
        e.run(200L)
    }

    @Test fun `crossing a phase threshold plays a banner with a flash and a slow-motion beat`() {
        val e = zenith(playerPts = 2)
        scoreOnZenith(e)
        assertEquals(3, e.state.playerPts)
        assertEquals(1, e.state.bossPhase)
        e.run(RD_POINT_PAUSE_MS + 20L)
        val s = e.state
        assertEquals(RallyStage.PhaseBanner, s.stage)
        assertEquals(2, s.bossPhase); assertEquals(1, s.phaseChanges)
        assertTrue(s.flashMs > 0L && s.slowMoMs > 0L)
        e.run(RD_PHASE_BANNER_MS + 20L)
        assertEquals(RallyStage.Serve, e.state.stage)
        assertEquals(2, e.state.bossPhase)
    }

    @Test fun `phase 3 starts at 6 points and a point within a phase changes nothing`() {
        val e = zenith(playerPts = 5)
        scoreOnZenith(e)
        e.run(RD_POINT_PAUSE_MS + 20L)
        assertEquals(RallyStage.PhaseBanner, e.state.stage); assertEquals(3, e.state.bossPhase)
        val f = zenith(playerPts = 0)
        scoreOnZenith(f)
        f.run(RD_POINT_PAUSE_MS + 20L)
        assertEquals(RallyStage.Serve, f.state.stage); assertEquals(0, f.state.phaseChanges)
    }

    @Test fun `phase 2 splits the paddle into two 14 px halves with an 18 px hole`() {
        val e = zenith(playerPts = 3)
        assertTrue(e.state.twinPaddles)
        assertEquals(18f, e.state.twinGap, 0f)
        assertEquals((2 * 14f + 18f) / 2f, e.state.botHalf, 0f)
        assertFalse(zenith(playerPts = 0).state.twinPaddles); assertFalse(zenith(playerPts = 7).state.twinPaddles)
    }

    @Test fun `a ball through the gap scores and is counted`() {
        val e = zenith(playerPts = 3)
        e.forceForTest(balls = listOf(toBot(130f, 88f, 220f)))
        e.run(300L)
        assertEquals(4, e.state.playerPts)
        assertEquals(1, e.state.gapScores)
        assertEquals(0, e.state.hitsBot)
    }

    @Test fun `a ball on either twin paddle is returned`() {
        for (y in listOf(70f, 106f)) {
            val e = zenith(playerPts = 3)
            e.forceForTest(balls = listOf(toBot(130f, y, 220f)))
            e.run(300L)
            assertEquals("y=$y", 1, e.state.hitsBot)
            assertEquals(3, e.state.playerPts)
        }
    }

    @Test fun `a smash that lands knocks the twins apart and they take 1_5 s to re-merge`() {
        val e = zenith(playerPts = 3)
        smashAt(e, 70f)
        assertEquals(RD_TWIN_SPLIT_MS, e.state.splitMs)
        assertEquals(RD_TWIN_SPLIT_GAP, e.state.twinGap, 0.01f)
        e.forceForTest(balls = emptyList())
        e.run(750L)
        assertEquals(24f, e.state.twinGap, 0.5f)
        e.run(800L)
        assertEquals(RD_TWIN_GAP, e.state.twinGap, 0.01f)
    }

    @Test fun `overdrive adds 20 percent speed and 60 percent smash use`() {
        val o = RD_LADDER[7]
        assertEquals(185f, OpponentAi.speed(o, 1), 0f); assertEquals(185f, OpponentAi.speed(o, 2), 0f)
        assertEquals(185f * 1.2f, OpponentAi.speed(o, 3), 0.01f)
        assertEquals(40, OpponentAi.smashChance(o, 1)); assertEquals(60, OpponentAi.smashChance(o, 3))
    }

    @Test fun `after each boss smash in overdrive ZENITH overheats and freezes for 1_5 s`() {
        val e = playEngine(matchNo = 8, playerPts = 6, botY = 88f, balls = listOf(toBot(130f, 88f, 150f)))
        e.forceForTest(mind = BotMind(approaching = true, thinkMs = 99_999L, wantSmash = true))
        e.until(1_000L) { it.hitsBot > 0 }
        assertEquals(1, e.state.overheats)
        assertEquals(RD_OVERHEAT_MS, e.state.overheatMs)
        assertTrue(e.state.botFrozen); assertEquals(1f, e.state.bossHeat, 0.01f)
        e.forceForTest(balls = emptyList())
        e.run(1_400L)
        assertTrue(e.state.botFrozen)
        e.run(200L)
        assertFalse(e.state.botFrozen)
    }

    @Test fun `no overheat before phase 3`() {
        val e = playEngine(matchNo = 8, playerPts = 0, botY = 88f, balls = listOf(toBot(130f, 88f, 150f)))
        e.forceForTest(mind = BotMind(approaching = true, thinkMs = 99_999L, wantSmash = true))
        e.until(1_000L) { it.hitsBot > 0 }
        assertEquals(0, e.state.overheats)
    }

    @Test fun `the core opens after a rally of 6 for 3 s`() {
        val e = playEngine(matchNo = 8, rally = 5, balls = listOf(toPlayer(40f, 88f, 100f)), botY = 88f)
        e.forceForTest(botFreezeMs = 60_000L)
        assertFalse(e.state.coreOpen)
        e.until(1_000L) { it.hitsPlayer > 0 }
        assertEquals(6, e.state.rally)
        assertTrue(e.state.coreOpen); assertEquals(RD_CORE_MS, e.state.coreMs)
        e.forceForTest(balls = emptyList())
        e.run(2_900L)
        assertTrue(e.state.coreOpen)
        e.run(200L)
        assertFalse(e.state.coreOpen)
        val other = playEngine(matchNo = 3, rally = 5, balls = listOf(toPlayer(40f, 88f, 100f)))
        other.until(1_000L) { it.hitsPlayer > 0 }
        assertFalse("only the final boss has a core", other.state.coreOpen)
    }

    @Test fun `a smash on the open core costs the boss a point and stuns it`() {
        val e = zenith(playerPts = 0, botPts = 3)
        e.forceForTest(coreMs = 2_000L)
        smashAt(e, 89f)
        val s = e.state
        assertEquals(1, s.coreHits); assertEquals(2, s.botPts)
        assertEquals(RD_STUN_MS, s.stunMs); assertEquals(1, s.stuns)
        assertEquals(0L, s.coreMs)
        assertTrue(s.botFrozen)
        e.forceForTest(balls = emptyList())
        e.run(1_100L)
        assertTrue(e.state.stunMs > 0L)
        e.run(200L)
        assertEquals(0L, e.state.stunMs)
    }

    @Test fun `a plain return or a closed core does no damage`() {
        val plain = zenith(botPts = 3); plain.forceForTest(coreMs = 2_000L); smashAt(plain, 89f, smashed = false)
        assertEquals(0, plain.state.coreHits); assertEquals(3, plain.state.botPts)
        val closed = zenith(botPts = 3); smashAt(closed, 89f)
        assertEquals(0, closed.state.coreHits); assertEquals(3, closed.state.botPts)
        val offCore = zenith(botPts = 3); offCore.forceForTest(coreMs = 2_000L); smashAt(offCore, 99f)
        assertEquals(0, offCore.state.coreHits)
    }

    @Test fun `a stunned boss cannot move`() {
        val e = zenith()
        e.forceForTest(botFreezeMs = 0L, coreMs = 3_000L)
        smashAt(e, 89f)
        e.forceForTest(balls = emptyList(), mind = BotMind(targetY = 130f))
        val y = e.state.botY
        e.run(1_000L)
        assertEquals(y, e.state.botY, 0.01f)
    }

    // ---- Player boon and rewards ----

    @Test fun `power-ups come 1_5 times as often in both boss fights`() {
        val normal = rdEngine { 0 }.also { it.forceForTest(matchNo = 3) }.state.puSpawnMs
        val mid = rdEngine { 0 }.also { it.forceForTest(matchNo = 4) }.state.puSpawnMs
        val final = rdEngine { 0 }.also { it.forceForTest(matchNo = 8) }.state.puSpawnMs
        assertEquals(12_000L, normal)
        assertEquals((12_000 / 1.5f).toLong(), mid); assertEquals(mid, final)
        val slowest = rdEngine { it - 1 }.also { it.forceForTest(matchNo = 4) }.state.puSpawnMs
        assertEquals(12_000L, slowest)
        assertEquals(1.5f, RD_PU_BOSS_FREQ, 0f)
    }

    private fun defeatBulwark(): RallyDuelEngine {
        val e = playEngine(matchNo = 4, playerPts = 6, botY = 140f)
        e.forceForTest(balls = listOf(toBot(140f, 40f, 250f)), botFreezeMs = 60_000L)
        e.run(200L)
        e.run(RD_POINT_PAUSE_MS + 20L)
        return e
    }

    @Test fun `defeating a boss pays 1000 times the rank and grants a second wind`() {
        val e = defeatBulwark()
        val s = e.state
        assertEquals(RallyStage.BossDefeat, s.stage)
        assertEquals(1, s.bossDefeats); assertEquals(1, s.matchesWonCount)
        assertEquals(100 + 4_000, s.score)
        assertEquals("a boss grants the wind even on the first win", 1, s.windBanked)
        e.run(RD_BOSS_DEFEAT_MS + 20L)
        assertEquals(RallyStage.Strip, e.state.stage)
        assertEquals(1, e.state.bossDefeats)
    }

    @Test fun `the second wind from a boss never exceeds one`() {
        val e = playEngine(matchNo = 4, playerPts = 6, botY = 140f, windBanked = 1)
        e.forceForTest(balls = listOf(toBot(140f, 40f, 250f)), botFreezeMs = 60_000L)
        e.run(200L); e.run(RD_POINT_PAUSE_MS + 20L)
        assertEquals(1, e.state.windBanked)
    }

    @Test fun `the defeat sequence fires explosion particles`() {
        val e = defeatBulwark()
        e.run(400L)
        assertTrue(e.particles.activeCount() > 0)
    }

    @Test fun `a regular win pays 500 times the rank and not the boss bonus`() {
        val e = playEngine(matchNo = 3, playerPts = 6, botY = 140f)
        e.forceForTest(balls = listOf(toBot(140f, 40f, 250f)), botFreezeMs = 60_000L)
        e.run(200L); e.run(RD_POINT_PAUSE_MS + 20L)
        assertEquals(RallyStage.MatchWon, e.state.stage)
        assertEquals(100 + 1_500, e.state.score)
        assertEquals(0, e.state.bossDefeats)
    }

    // ---- Boss intro card ----

    @Test fun `a boss match opens on a warning card that counts one siren and no regular intro`() {
        val e = rdEngine()
        e.forceForTest(matchNo = 3, stage = RallyStage.Strip, stageMs = RD_STRIP_MS - 8L)
        e.run(30L)
        assertEquals(RallyStage.Intro, e.state.stage)
        assertEquals(4, e.state.matchNo)
        assertEquals(1, e.state.bossWarnings)
        assertEquals(1, e.state.introsShown)
    }

    @Test fun `A cannot start a boss fight before the warning and read time are over`() {
        val e = rdEngine()
        e.forceForTest(matchNo = 8, stage = RallyStage.Intro)
        e.run(RD_WARNING_MS + RD_FIGHT_LOCK_MS - 100L)
        assertFalse(e.skipIntro())
        assertEquals(RallyStage.Intro, e.state.stage)
        e.run(200L)
        assertTrue(e.skipIntro())
        assertEquals(RallyStage.Serve, e.state.stage)
    }

    @Test fun `a boss card waits for A and does not auto-start like a regular card`() {
        val e = rdEngine()
        e.forceForTest(matchNo = 4, stage = RallyStage.Intro)
        e.run(RD_INTRO_MS + 2_000L)
        assertEquals(RallyStage.Intro, e.state.stage)
        e.run(RD_BOSS_INTRO_TIMEOUT_MS - RD_INTRO_MS - 2_100L)
        assertEquals(RallyStage.Intro, e.state.stage)
        e.run(200L)
        assertEquals(RallyStage.Serve, e.state.stage)
    }

    @Test fun `a second wind on ZENITH replays at 3-3 which is phase 2`() {
        val e = playEngine(matchNo = 8, playerPts = 2, botPts = 8, botY = 88f, windBanked = 1)
        e.forceForTest(balls = listOf(toPlayer(20f, 40f, 250f)), playerY = 140f)
        e.run(200L)
        e.run(RD_POINT_PAUSE_MS + 20L)
        assertEquals(RallyStage.SecondWind, e.state.stage)
        assertEquals(2, e.state.bossPhase)
        assertEquals(3, e.state.playerPts); assertEquals(3, e.state.botPts)
    }
}
