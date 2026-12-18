package com.example.mahjongtable.p4f2c9a17.game.engine

import com.example.mahjongtable.p4f2c9a17.game.ai.BasicAi
import com.example.mahjongtable.p4f2c9a17.game.hand
import com.example.mahjongtable.p4f2c9a17.game.model.Suit
import com.example.mahjongtable.p4f2c9a17.game.model.Tile
import com.example.mahjongtable.p4f2c9a17.game.rules.HandRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MahjongGameTest {

    // ---------- 发牌 ----------

    @Test
    fun `发牌 - 4 家各 13 张，牌墙 84 张`() {
        val g = MahjongGame(seed = 1L)
        assertEquals(4, g.hands.size)
        g.hands.forEach { assertEquals(13, it.size) }
        assertEquals(136 - 13 * 4, g.wall.size)
        assertEquals(Phase.DRAW, g.phase)
        // 第一个行动的是庄家（庄家开局先摸第 14 张）
        assertEquals(g.dealer, g.current)
    }

    // ---------- 掷骰子定庄 ----------

    @Test
    fun `掷骰子 - 两枚点数各在 1 到 6 之间，庄家由点数和顺数得出`() {
        repeat(20) { seed ->
            val g = MahjongGame(seed = seed.toLong())
            assertEquals(2, g.dice.size)
            g.dice.forEach { assertTrue("点数越界：${g.dice}", it in 1..6) }
            assertEquals(g.dice.sum(), g.diceTotal)
            assertEquals("seed=$seed dice=${g.dice}", (g.diceTotal - 1) % 4, g.dealer)
            assertTrue(g.dealer in 0..3)
        }
    }

    @Test
    fun `掷骰子 - 同一 seed 骰子可复现，不同 seed 会变`() {
        val a = MahjongGame(seed = 1234L)
        val b = MahjongGame(seed = 1234L)
        assertEquals(a.dice, b.dice)
        // 20 个 seed 里骰子不应全部相同（否则随机源没接上）
        val distinct = (0 until 20).map { MahjongGame(seed = it.toLong()).dice }.distinct()
        assertTrue("骰子组合过于单一：$distinct", distinct.size > 1)
    }

    @Test
    fun `掷骰子 - 庄家首轮摸到 14 张并先出牌`() {
        val g = MahjongGame(seed = 7L)
        val dealer = g.dealer
        assertEquals(dealer, g.current)
        assertEquals(13, g.hands[dealer].size)
        assertNotNull(g.draw())
        assertEquals(14, g.hands[dealer].size)
        assertEquals(Phase.DISCARD, g.phase)
        assertEquals(83, g.wall.size)
        assertTilesConserved(g, "dealer 首摸后")
    }

    @Test
    fun `发牌 - 手牌有序且无重复超量`() {
        val g = MahjongGame(seed = 2L)
        for (hand in g.hands) {
            assertEquals(hand, hand.sorted())
        }
        assertTilesConserved(g, "seed=2")
    }

    // ---------- 摸打流程 ----------

    /**
     * 让 0 号位坐庄的一局：骰子 1+4=5 → (5-1)%4 = 0。
     * 下面这些用例都按"玩家 0 先摸先打"编排手牌，必须固定庄家才有意义。
     */
    private fun game(seed: Long): MahjongGame =
        MahjongGame(seed = seed, diceValues = listOf(1, 4))

    @Test
    fun `摸牌出牌 - 阶段推进正确`() {
        val g = game(3L)
        val drawn = g.draw()
        assertNotNull(drawn)
        assertEquals(14, g.hands[0].size)
        assertEquals(Phase.DISCARD, g.phase)

        val tile = g.hands[0].first()
        assertTrue(g.discard(tile))
        assertEquals(1, g.discards[0].size)
        assertEquals(13, g.hands[0].size)
        assertEquals(Phase.CLAIM, g.phase)
        assertEquals(tile, g.lastDiscard)
        assertEquals(0, g.lastDiscarder)
    }

    @Test
    fun `出牌 - 手里没有的牌打不出`() {
        val g = game(4L)
        g.draw()
        val missing = Tile(Suit.HONOR, 7).takeIf { g.hands[0].none { t -> t == it } }
        if (missing != null) {
            assertFalse(g.discard(missing))
            assertEquals(Phase.DISCARD, g.phase)
        }
    }

    @Test
    fun `摸牌 - 新牌追加到最右侧且总数守恒`() {
        val g = game(31L)
        val before = g.handOf(0)

        val drawn = g.draw()

        assertNotNull(drawn)
        assertEquals(before, g.hands[0].dropLast(1))
        assertEquals(drawn, g.hands[0].last())
        assertTilesConserved(g, "摸牌后")
    }

    @Test
    fun `出牌 - 打出其他牌后新牌随余牌重新排序`() {
        val g = game(32L)
        val before = g.handOf(0)
        val drawn = g.draw()!!
        val discarded = before.first { it != drawn }

        assertTrue(g.discard(discarded))

        assertTrue(g.hands[0].contains(drawn))
        assertEquals(g.hands[0].sorted(), g.hands[0])
        assertTilesConserved(g, "打出其他牌后")
    }

    @Test
    fun `出牌 - 打出新牌后剩余手牌重新排序`() {
        val g = game(33L)
        val drawn = g.draw()!!

        assertTrue(g.discard(drawn))

        assertEquals(g.hands[0].sorted(), g.hands[0])
        assertTilesConserved(g, "打出新牌后")
    }

    @Test
    fun `摸牌 - 刚摸的牌可识别且打出后清除`() {
        val g = game(34L)
        val drawn = g.draw()!!
        assertEquals(drawn, g.drawnTile)

        assertTrue(g.discard(drawn))
        assertEquals(null, g.drawnTile)
    }

    @Test
    fun `摸牌 - 牌墙摸完直接流局`() {
        val g = MahjongGame(seed = 5L)
        g.wall.clear()
        val drawn = g.draw()
        assertEquals(null, drawn)
        assertTrue(g.isOver)
        assertTrue(g.isDrawGame)
    }

    // ---------- 鸣牌 ----------

    @Test
    fun `碰 - 消耗两张并进入出牌阶段`() {
        val g = game(6L)
        g.hands[0].clear(); g.hands[0].addAll(hand("123m456m789m123p1p"))
        g.hands[1].clear(); g.hands[1].addAll(hand("11m234p567p123s1z2z"))
        g.draw()
        val one = Tile(Suit.WAN, 1)
        assertTrue(g.discard(one))

        val claims = g.claimsFor(1)
        assertTrue("1 号应可碰：$claims", claims.any { it is Claim.Peng })

        assertTrue(g.claim(1, Claim.Peng))
        assertEquals(null, g.drawnTile) // 碰牌者没有摸牌，不应有"刚摸的牌"
        assertEquals(1, g.melds[1].size)
        assertEquals(11, g.hands[1].size)
        assertEquals(1, g.current)
        assertEquals(Phase.DISCARD, g.phase)
        // 被碰走的牌要从牌河里消失
        assertEquals(0, g.discards[0].size)
    }

    @Test
    fun `吃 - 只有上家能吃`() {
        val g = game(7L)
        g.hands[0].clear(); g.hands[0].addAll(hand("123m456m789m123p1p"))
        g.hands[1].clear(); g.hands[1].addAll(hand("23m123p456p789s11z"))
        g.hands[2].clear(); g.hands[2].addAll(hand("56m123p456p789s11z"))
        g.hands[3].clear(); g.hands[3].addAll(hand("23m123p456p789s11z"))
        g.draw()
        val four = Tile(Suit.WAN, 4)
        assertTrue(g.discard(four))

        // 1 号是 0 号的下家（上家关系上可以吃 0 号打出的牌）
        assertTrue("1 号应可吃：${g.claimsFor(1)}", g.claimsFor(1).any { it is Claim.Chi })
        // 2、3 号虽然手里有搭子，但不是上家，不能吃
        assertFalse("2 号不能吃", g.claimsFor(2).any { it is Claim.Chi })
        assertFalse("3 号不能吃", g.claimsFor(3).any { it is Claim.Chi })
    }

    @Test
    fun `吃 - 执行后进入出牌阶段`() {
        val g = game(8L)
        g.hands[0].clear(); g.hands[0].addAll(hand("123m456m789m123p1p"))
        g.hands[1].clear(); g.hands[1].addAll(hand("23m123p456p789s11z"))
        g.draw()
        val four = Tile(Suit.WAN, 4)
        assertTrue(g.discard(four))

        val chi = g.claimsFor(1).filterIsInstance<Claim.Chi>().first()
        assertTrue(g.claim(1, chi))
        assertEquals(1, g.melds[1].size)
        assertEquals(11, g.hands[1].size)
        assertEquals(1, g.current)
        assertEquals(Phase.DISCARD, g.phase)
        assertEquals(listOf(Tile(Suit.WAN, 2), Tile(Suit.WAN, 3), four).sorted(), g.melds[1].first().tiles)
    }

    @Test
    fun `全员过 - 轮到下家摸牌`() {
        val g = game(9L)
        g.hands[0].clear(); g.hands[0].addAll(hand("123m456m789m123p1p"))
        g.draw()
        assertTrue(g.discard(Tile(Suit.WAN, 9)))

        g.pass(1)
        assertEquals(Phase.CLAIM, g.phase)
        g.pass(2)
        g.pass(3)

        assertEquals(Phase.DRAW, g.phase)
        assertEquals(1, g.current)
        assertEquals(null, g.lastDiscard)
    }

    @Test
    fun `点炮 - 胡牌者与胡的牌记录正确`() {
        val g = game(10L)
        g.hands[0].clear(); g.hands[0].addAll(hand("123m456m789m123p1p"))
        // 1 号手牌 + 1m 正好是 4 面子 + 将
        g.hands[1].clear(); g.hands[1].addAll(hand("23m456m789m123p55s"))
        g.draw()
        val one = Tile(Suit.WAN, 1)
        assertTrue(g.discard(one))

        val claims = g.claimsFor(1)
        assertTrue("1 号应可胡：$claims", claims.any { it is Claim.Hu })
        assertTrue(g.claim(1, Claim.Hu))
        assertTrue(g.isOver)
        assertEquals(1, g.winner)
        assertEquals(one, g.winTile)
        assertFalse(g.winBySelfDraw)
    }

    @Test
    fun `暗杠 - 杠后补一张牌`() {
        val g = game(11L)
        g.hands[0].clear(); g.hands[0].addAll(hand("1111m123p456p789s"))
        assertEquals(13, g.hands[0].size)
        g.draw()
        assertEquals(14, g.hands[0].size)

        assertTrue(g.concealedKong(Tile(Suit.WAN, 1)))
        assertEquals(1, g.melds[0].size)
        assertEquals(11, g.hands[0].size) // 14 - 4 + 补牌
        assertEquals(Phase.DISCARD, g.phase)
    }

    @Test
    fun `杠 - 胡牌判定只按 3 张算`() {
        val gang = Meld.Gang(List(4) { Tile(Suit.WAN, 1) })
        assertEquals(3, gang.effectiveTiles.size)
        val peng = Meld.Peng(List(3) { Tile(Suit.WAN, 1) })
        assertEquals(3, peng.effectiveTiles.size)
    }

    // ---------- AI 对局 ----------

    @Test
    fun `AI 对局 - 多个种子都能正常结束且牌数守恒`() {
        for (seed in listOf(1L, 7L, 42L, 1234L, 20260101L)) {
            val g = playFullGame(seed)
            assertTrue("seed=$seed 应有赢家或流局", g.winner != null || g.isDrawGame)
            assertTilesConserved(g, "seed=$seed")
        }
    }

    /** 驱动一整局 AI 对局直到结束。 */
    private fun playFullGame(seed: Long): MahjongGame {
        val g = MahjongGame(seed = seed)
        var steps = 0
        while (!g.isOver && steps < 20_000) {
            steps++
            when (g.phase) {
                Phase.DRAW -> g.draw() // 牌墙摸完会直接置为流局

                Phase.DISCARD -> {
                    if (!g.selfDrawWin()) {
                        val tile = BasicAi.chooseDiscard(g.handOf(g.current), g.melds[g.current])
                        check(g.discard(tile)) { "AI 打出的牌不在手上：$tile" }
                    }
                }

                Phase.CLAIM -> {
                    val from = g.lastDiscarder!!
                    val claimant = (0 until g.playerCount).firstOrNull {
                        it != from && BasicAi.bestClaim(g, it) != null
                    }
                    if (claimant != null) {
                        val claim = BasicAi.bestClaim(g, claimant)!!
                        check(g.claim(claimant, claim)) { "鸣牌失败：$claim" }
                    } else {
                        var p = g.nextOf(from)
                        repeat(g.playerCount - 1) {
                            g.pass(p)
                            p = g.nextOf(p)
                        }
                    }
                }

                Phase.OVER -> break
            }
            assertTilesConserved(g, "seed=$seed step=$steps phase=${g.phase}")
        }
        check(g.isOver) { "seed=$seed 的对局在 $steps 步内没有结束" }
        return g
    }

    /** 牌数守恒：手牌 + 牌河 + 副露 + 牌墙 = 136，且每种牌恰好 4 张。 */
    private fun assertTilesConserved(g: MahjongGame, tag: String) {
        val counts = IntArray(HandRules.TYPE_COUNT)
        g.hands.forEach { hand -> hand.forEach { counts[it.index]++ } }
        g.discards.forEach { pile -> pile.forEach { counts[it.index]++ } }
        g.melds.forEach { list -> list.forEach { meld -> meld.tiles.forEach { counts[it.index]++ } } }
        g.wall.forEach { counts[it.index]++ }

        assertEquals("$tag 牌数不守恒", 136, counts.sum())
        assertTrue("$tag 每种牌都必须恰好 4 张", counts.all { it == 4 })
    }
}
