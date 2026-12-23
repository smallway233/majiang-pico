package com.example.mahjongtable.p4f2c9a17.game.engine

import com.example.mahjongtable.p4f2c9a17.game.ai.BasicAi
import com.example.mahjongtable.p4f2c9a17.game.hand
import com.example.mahjongtable.p4f2c9a17.game.model.Suit
import com.example.mahjongtable.p4f2c9a17.game.model.Tile
import com.example.mahjongtable.p4f2c9a17.game.rules.HandRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 成都血战到底的引擎单测。
 *
 * 覆盖：108 张牌墙、开牌数量、换三张、定缺限制、禁吃、三种杠（含抢杠）、
 * 一炮多响、血战继续、庄家轮转、牌数守恒。
 *
 * 血战里没有字牌，记牌法只用 `m`(万) `p`(筒) `s`(条)。
 */
class MahjongGameTest {

    // ---------- 测试脚手架 ----------

    /** 庄家固定为 0 号（骰子 1+4=5 → (5-1)%4=0）的一局，并走完换三张 + 定缺。 */
    private fun started(
        seed: Long = 1L,
        dice: List<Int> = listOf(1, 4),
        voids: List<Suit> = List(4) { Suit.TIAO },
    ): MahjongGame {
        val g = MahjongGame(seed = seed, diceValues = dice)
        finishSetup(g, voids)
        return g
    }

    /** 走完开局两道工序：换三张 → 定缺。 */
    private fun finishSetup(g: MahjongGame, voids: List<Suit>) {
        assertFalse("还没换三张就该不能定缺", g.isSetupComplete)
        for (p in 0 until g.playerCount) {
            assertTrue("换三张选牌失败：$p", g.selectSwap(p, g.handOf(p).take(3)))
        }
        assertTrue(g.commitSwap())
        for (p in 0 until g.playerCount) {
            assertTrue("定缺失败：$p", g.chooseVoid(p, voids[p]))
        }
        assertTrue(g.isSetupComplete)
        assertEquals(Phase.DISCARD, g.phase)
        assertEquals(g.dealer, g.current)
    }

    /**
     * 直接覆盖某家手牌（测试用）。
     *
     * 这些手牌是为单个用例的**逻辑**构造的，不保证全局牌数守恒 ——
     * 牌数守恒由「AI 整局」用例覆盖（那一局用的是真实发出来的牌）。
     */
    private fun setHand(g: MahjongGame, player: Int, spec: String) {
        g.hands[player].clear()
        g.hands[player].addAll(hand(spec))
    }

    /** 出一张牌并让其余三家都过，回到"下家摸牌"的 DRAW 阶段。 */
    private fun discardAndAllPass(g: MahjongGame, tile: Tile) {
        assertTrue(g.discard(tile))
        for (p in listOf(1, 2, 3)) g.pass(p)
        assertEquals(Phase.DRAW, g.phase)
    }

    // ---------- 牌库与开牌 ----------

    @Test
    fun `牌库 - 108 张且没有字牌`() {
        val g = MahjongGame(seed = 1L)
        val total = g.wall.size + g.hands.sumOf { it.size }
        assertEquals("牌墙 + 手牌应为 108", 108, total)
        val counts = g.allHandsCounts()
        assertTrue("血战到底不该有字牌", counts.drop(HandRules.PLAYABLE_TYPE_COUNT).all { it == 0 })
        assertTrue("牌墙也不能有字牌", g.wall.none { it.isHonor })
    }

    @Test
    fun `开牌 - 庄家 14 张、闲家 13 张`() {
        for (seed in 1L..8L) {
            val g = MahjongGame(seed = seed)
            assertEquals("seed=$seed 庄家", 14, g.hands[g.dealer].size)
            for (p in 0 until g.playerCount) {
                if (p == g.dealer) continue
                assertEquals("seed=$seed 闲家$p", 13, g.hands[p].size)
            }
            assertEquals(108, g.wall.size + g.hands.sumOf { it.size })
            g.hands.forEach { assertEquals(it, it.sorted()) }
        }
    }

    @Test
    fun `开牌 - 从开门家起逆时针拿牌`() {
        val g = MahjongGame(seed = 4L)
        assertEquals(g.openingSeat, g.dealOrder.first())
        for (i in 1 until g.dealOrder.size) {
            assertEquals(g.nextOf(g.dealOrder[i - 1]), g.dealOrder[i])
        }
        // 跳过的墩数 = 两颗骰子中较小的点数（1 墩 = 2 张）
        assertEquals(minOf(g.dice[0], g.dice[1]), g.skipStacks)
    }

    @Test
    fun `出牌方向 - 逆时针轮转`() {
        val g = started()
        assertEquals(3, g.nextOf(0))
        assertEquals(2, g.nextOf(3))
        assertEquals(1, g.nextOf(2))
        assertEquals(0, g.nextOf(1))
    }

    // ---------- 换三张 ----------

    @Test
    fun `换三张 - 方向每局随机三选一`() {
        val directions = (0 until 24).map { MahjongGame(seed = it.toLong()).swapDirection }.toSet()
        assertTrue("换三张方向至少要出现两种：$directions", directions.size > 1)
        assertEquals(SwapDirection.entries.toSet(), directions)
    }

    @Test
    fun `换三张 - 交接收后各家拿到对家送来的牌`() {
        val g = MahjongGame(seed = 7L, diceValues = listOf(1, 4))
        val before = (0 until 4).map { g.handOf(it) }
        val outgoing = before.map { it.take(3) }

        for (p in 0 until 4) assertTrue(g.selectSwap(p, outgoing[p]))
        assertTrue(g.isSwapReady)
        assertTrue(g.commitSwap())
        assertTrue(g.isSwapCommitted)

        for (p in 0 until 4) {
            val expectedTarget = when (g.swapDirection) {
                SwapDirection.LEFT -> (p + 3) % 4
                SwapDirection.RIGHT -> (p + 1) % 4
                SwapDirection.OPPOSITE -> (p + 2) % 4
            }
            assertEquals(expectedTarget, g.swapTargetOf(p))
        }

        // 严格校验：目标家 = 原手牌 - 自己换出的 + 收到的
        for (t in 0 until 4) {
            val sender = (0 until 4).first { g.swapTargetOf(it) == t }
            val expected = (before[t] - outgoing[t]) + outgoing[sender]
            assertEquals("t=$t 收到的牌不对", expected.sorted(), g.hands[t].sorted())
        }

        assertEquals(14, g.hands[g.dealer].size)
        for (p in 0 until 4) if (p != g.dealer) assertEquals(13, g.hands[p].size)
    }

    @Test
    fun `换三张 - 未走完不能定缺也不能开局`() {
        val g = MahjongGame(seed = 3L, diceValues = listOf(1, 4))
        assertFalse(g.isSetupComplete)
        assertFalse("没换完不能定缺", g.chooseVoid(0, Suit.TONG))
        assertNull("没换完不能摸牌", g.draw())
        assertFalse("没换完不能出牌", g.discard(g.handOf(0).first()))

        for (p in 0 until 4) assertTrue(g.selectSwap(p, g.handOf(p).take(3)))
        assertTrue(g.commitSwap())
        assertFalse("换完但没定缺仍不能开局", g.isSetupComplete)

        for (p in 0 until 4) assertTrue(g.chooseVoid(p, Suit.TIAO))
        assertTrue(g.isSetupComplete)
        assertEquals(Phase.DISCARD, g.phase)
        assertEquals(g.dealer, g.current)
        assertEquals(14, g.hands[g.dealer].size)
    }

    // ---------- 定缺限制 ----------

    @Test
    fun `定缺 - 缺门没打完不能碰也不能杠`() {
        val g = started(voids = listOf(Suit.TIAO, Suit.TONG, Suit.WAN, Suit.TIAO))
        setHand(g, 0, "111m456m789m123p11p") // 14 张，出 1 筒
        setHand(g, 1, "111p234p567p89p11m") // 13 张，缺门是筒 → 还没清
        setHand(g, 2, "111p234s567s89s11s") // 13 张，缺门是万 → 已清
        assertTrue(g.discard(Tile(Suit.TONG, 1)))

        // 1 号手里有 111p，本来能杠也能碰，但缺门（筒）没清 → 一个都不给
        assertEquals(3, g.handOf(1).count { it == Tile(Suit.TONG, 1) })
        assertFalse("缺门未清不能碰/杠：${g.claimsFor(1)}", g.claimsFor(1).isNotEmpty())

        // 2 号缺门（万）已清 → 正常给碰与杠
        val claims2 = g.claimsFor(2)
        assertTrue("2 号应可碰：$claims2", claims2.any { it is Claim.Peng })
        assertTrue("2 号应可杠：$claims2", claims2.any { it is Claim.MingGang })
    }

    @Test
    fun `定缺 - 缺门没打完不能胡`() {
        // 手牌：123m 456m 789m 123m + 单张 1筒 → 加 1 筒即胡（对倒）
        val winHand = "123m456m789m123m1p"

        // 缺筒且手里还有筒 → 不给胡
        val g = started(voids = listOf(Suit.TIAO, Suit.TONG, Suit.TIAO, Suit.TIAO))
        setHand(g, 0, "111m456m789m123p11p")
        setHand(g, 1, winHand)
        assertTrue(g.discard(Tile(Suit.TONG, 1)))
        assertFalse("缺门未清不能胡：${g.claimsFor(1)}", g.claimsFor(1).any { it is Claim.Hu })

        // 缺条（手里没有条）→ 可以胡
        val h = started(voids = List(4) { Suit.TIAO })
        setHand(h, 0, "111m456m789m123p11p")
        setHand(h, 1, winHand)
        assertTrue(h.discard(Tile(Suit.TONG, 1)))
        assertTrue("缺门已清应可胡：${h.claimsFor(1)}", h.claimsFor(1).any { it is Claim.Hu })
    }

    @Test
    fun `花猪 - 结束时还留三门花色`() {
        val g = started()
        setHand(g, 0, "111m456m789m123p11p") // 只有万+筒 → 不是花猪
        setHand(g, 1, "123m456p789s12p11s") // 万+筒+条三门都在 → 花猪
        assertFalse(g.isPig(0))
        assertTrue(g.isPig(1))
    }

    @Test
    fun `听牌 - 定缺没清就不算听`() {
        val g = started(voids = listOf(Suit.TIAO, Suit.TONG, Suit.TIAO, Suit.TIAO))
        setHand(g, 1, "123m456m789m123p5p") // 听 5 筒，但缺门（筒）没清
        assertFalse(g.isTenpai(1))
        g.hands[1].clear()
        g.hands[1].addAll(hand("123m456m789m123s5s")) // 缺门已清（没有筒）→ 听 5 条
        assertTrue(g.isTenpai(1))
        assertEquals(listOf(Tile(Suit.TIAO, 5)), g.waitsFor(1))
    }

    // ---------- 禁吃 ----------

    @Test
    fun `禁吃 - 打出的牌谁都不能吃，但碰仍然可用`() {
        // 3 号手里有 23m，标准规则下能吃 1m；同时有 11m 时也能碰
        val g = started()
        setHand(g, 0, "111m456m789m123p11p")
        setHand(g, 3, "23m456m789m123m11p")
        assertTrue(g.discard(Tile(Suit.WAN, 1)))
        for (p in listOf(1, 2, 3)) {
            assertFalse("$p 号不该有吃：${g.claimsFor(p)}", g.claimsFor(p).any { it is Claim.Chi })
        }

        // 只保留 11m（有碰、没 23m）→ 碰通道正常
        val h = started()
        setHand(h, 0, "111m456m789m123p11p")
        setHand(h, 3, "11m456m789m123m11p")
        assertTrue(h.discard(Tile(Suit.WAN, 1)))
        assertTrue("碰仍然可用：${h.claimsFor(3)}", h.claimsFor(3).any { it is Claim.Peng })
        assertFalse(h.claimsFor(3).any { it is Claim.Chi })
    }

    // ---------- 摸牌来源 ----------

    @Test
    fun `摸牌来源 - 普通从牌墙头部正摸，杠补从牌墙尾倒摸`() {
        val a = started(seed = 13L)
        discardAndAllPass(a, a.handOf(0).first())
        val headList = a.wall.toList()
        assertEquals(headList.first(), a.draw())
        assertEquals("从头部抽走后顺序不变", headList.drop(1), a.wall.toList())

        val b = started(seed = 13L)
        discardAndAllPass(b, b.handOf(0).first())
        val tailList = b.wall.toList()
        assertEquals(tailList.last(), b.draw(fromTail = true))
        assertEquals("从尾部抽走后前段不变", tailList.dropLast(1), b.wall.toList())
    }

    // ---------- 三种杠 ----------

    @Test
    fun `直杠 - 别人打出三张可杠，杠后从牌墙尾补一张`() {
        val g = started(voids = listOf(Suit.TIAO, Suit.WAN, Suit.TIAO, Suit.WAN))
        setHand(g, 0, "111m456m789m123p11p") // 14 张，出 1 筒
        setHand(g, 1, "111p234s567s89s12s") // 13 张，有 111p，缺门万已清

        val wallBefore = g.wall.size
        val tailBefore = g.wall.last()
        assertTrue(g.discard(Tile(Suit.TONG, 1)))

        val claims = g.claimsFor(1)
        assertTrue("1 号应可直杠：$claims", claims.any { it is Claim.MingGang })
        assertTrue(g.claim(1, Claim.MingGang))

        assertEquals(1, g.melds[1].size)
        val gang = g.melds[1].single() as Meld.Gang
        assertEquals(4, gang.tiles.size)
        assertEquals("引杠者是 0 号", 0, gang.source)

        val event = g.kongEvents.single()
        assertEquals(KongKind.MING, event.kind)
        assertEquals(1, event.player)
        assertEquals(0, event.payer)

        // 杠后岭上补牌：暗手 13-3+1=11，牌墙少 1 张且那张来自牌墙末尾
        assertEquals(11, g.hands[1].size)
        assertEquals(wallBefore - 1, g.wall.size)
        assertTrue("补的应是牌墙最后一张", g.handOf(1).contains(tailBefore))
        assertEquals(Phase.DISCARD, g.phase)
        assertEquals(1, g.current)
    }

    /** 造一局"0 号已碰 1 万、手里还有第 4 张"，而 1 号加 1 万即可胡。 */
    private fun preparedForBuGang(): MahjongGame {
        val g = started()
        setHand(g, 0, "456m789m123p1p1m") // 暗手 11 张 + 碰 3 张 = 14
        g.melds[0].clear()
        g.melds[0].add(Meld.Peng(List(3) { Tile(Suit.WAN, 1) }, source = 1))
        setHand(g, 1, "23m456m789m123p11p") // 13 张，+1 万即胡（手里不占 1 万）
        return g
    }

    @Test
    fun `补杠 - 可被抢杠，被抢则杠失效`() {
        val g = preparedForBuGang()
        assertTrue(g.availableKongs(0).contains(Tile(Suit.WAN, 1)))

        assertTrue(g.addKong(Tile(Suit.WAN, 1)))
        assertTrue("应挂起抢杠", g.isRobKongPending)
        assertEquals(Phase.CLAIM, g.phase)
        assertEquals(0, g.lastDiscarder)

        val robClaims = g.claimsFor(1)
        assertTrue("1 号应可抢杠胡：$robClaims", robClaims.any { it is Claim.Hu })

        assertTrue(g.claim(1, Claim.Hu))
        assertEquals(listOf(1), g.winners)
        assertTrue(g.wins.single().robbedKong)
        assertFalse(g.isOver) // 还剩 2 家没胡，血战继续

        // 杠失效：仍是碰，且没有杠事件
        assertEquals(1, g.melds[0].size)
        assertTrue("杠失效后应仍是碰", g.melds[0].single() is Meld.Peng)
        assertTrue("抢杠不该产生杠事件", g.kongEvents.isEmpty())
        // 第 4 张被胡走：0 号手里没有 1 万了
        assertEquals(0, g.handOf(0).count { it == Tile(Suit.WAN, 1) })
        assertTrue("被胡走的牌要单独记账", g.detachedTiles.contains(Tile(Suit.WAN, 1)))
    }

    @Test
    fun `补杠 - 全部过掉才生效，杠后从牌墙尾补一张`() {
        val g = preparedForBuGang()
        val wallBefore = g.wall.size
        val tailBefore = g.wall.last()

        assertTrue(g.addKong(Tile(Suit.WAN, 1)))
        assertTrue(g.isRobKongPending)
        assertEquals(Phase.CLAIM, g.phase)

        for (p in listOf(1, 2, 3)) g.pass(p)

        assertFalse(g.isRobKongPending)
        assertEquals(1, g.kongEvents.size)
        assertEquals(KongKind.BU, g.kongEvents.single().kind)
        assertEquals("补杠的引杠者是碰牌来源", 1, g.kongEvents.single().payer)
        assertEquals(1, g.melds[0].size)
        assertTrue(g.melds[0].single() is Meld.Gang)

        // 暗手 11 - 1 + 补牌 = 11
        assertEquals(11, g.hands[0].size)
        assertEquals(wallBefore - 1, g.wall.size)
        assertTrue(g.handOf(0).contains(tailBefore))
        assertEquals(Phase.DISCARD, g.phase)
        assertEquals(0, g.current)
    }

    @Test
    fun `暗杠 - 手里四张直接杠，且不能被抢`() {
        val g = started()
        setHand(g, 0, "1111m234m567m789m1p") // 14 张，含四张 1 万
        setHand(g, 1, "23m456m789m123p11p") // 1 号 +1 万就能胡 —— 若可抢必然会触发

        assertTrue(g.availableAnKongs(0).contains(Tile(Suit.WAN, 1)))
        assertTrue(g.concealedKong(Tile(Suit.WAN, 1)))

        assertEquals(1, g.melds[0].size)
        assertTrue(g.melds[0].single() is Meld.AnGang)
        val event = g.kongEvents.single()
        assertEquals(KongKind.AN, event.kind)
        assertNull("暗杠没有引杠者", event.payer)

        // 暗杠不进入抢杠阶段
        assertFalse(g.isRobKongPending)
        assertEquals(Phase.DISCARD, g.phase)
        assertEquals(0, g.current)
        // 暗手 14 - 4 + 补牌 = 11
        assertEquals(11, g.hands[0].size)
    }

    // ---------- 血战到底 ----------

    @Test
    fun `一炮多响 - 同一张牌两家都能胡`() {
        val g = started()
        setHand(g, 0, "111m234m567m123p11p") // 14 张，出 1 筒
        setHand(g, 1, "123m456m789m123m1p") // +1 筒 → 四组面子 + 对倒
        setHand(g, 2, "111m234m567m789m1p") // +1 筒 → 四组面子 + 对倒
        assertTrue(g.discard(Tile(Suit.TONG, 1)))

        assertTrue("1 号可胡", g.claimsFor(1).any { it is Claim.Hu })
        assertTrue("2 号可胡", g.claimsFor(2).any { it is Claim.Hu })

        assertTrue(g.claim(1, Claim.Hu))
        assertEquals(listOf(1), g.winners)
        assertFalse("两家胡还没打完，不能结束", g.isOver)
        assertEquals(Phase.CLAIM, g.phase)

        assertTrue(g.claim(2, Claim.Hu))
        assertEquals(listOf(1, 2), g.winners)
        assertEquals(2, g.wins.size)
        assertFalse("还剩 2 家没胡，血战继续", g.isOver)
        assertEquals("两次都是 0 号放炮", listOf(0, 0), g.wins.map { it.discarder })
        assertFalse("自摸标志应为 false", g.winBySelfDraw)
    }

    @Test
    fun `血战到底 - 一家胡后其余人继续打`() {
        val g = started()
        setHand(g, 0, "111m234m567m123p11p")
        setHand(g, 1, "123m456m789m123m1p")
        assertTrue(g.discard(Tile(Suit.TONG, 1)))
        assertTrue(g.claim(1, Claim.Hu))

        assertEquals(listOf(1), g.winners)
        assertFalse(g.isOver)

        // 其余两家过 → 继续打，且跳过已经胡了的 1 号
        g.pass(2)
        g.pass(3)
        assertEquals(Phase.DRAW, g.phase)
        assertEquals("应跳过已胡的 1 号", 3, g.current)
        assertFalse(g.isOver)
        assertFalse("胡了的不能再行动", g.isTurnOf(1))
        assertTrue("轮到 3 号", g.isTurnOf(3))
    }

    @Test
    fun `血战到底 - 打到只剩一家没胡才结束`() {
        val g = started()
        setHand(g, 0, "111m234m567m123p11p") // 0 号出 1 筒
        setHand(g, 1, "123m456m789m123m1p")
        setHand(g, 2, "111m234m567m789m1p")
        setHand(g, 3, "123m456m789m123m1p")
        assertTrue(g.discard(Tile(Suit.TONG, 1)))

        // 三家依次胡同一张（一炮多响）
        assertTrue(g.claim(1, Claim.Hu))
        assertFalse("还剩 2 家，继续", g.isOver)
        assertTrue(g.claim(2, Claim.Hu))
        assertFalse("还剩 1 家，继续", g.isOver)
        assertTrue(g.claim(3, Claim.Hu))

        assertTrue("只剩 0 号没胡 → 结束", g.isOver)
        assertEquals(listOf(1, 2, 3), g.winners)
        assertEquals(1, g.winner)
    }

    // ---------- 庄家轮转 ----------

    @Test
    fun `庄家轮转 - 流局连庄、首胡坐庄、一炮多响放炮者坐庄`() {
        // 流局 → 连庄
        assertEquals(2, DealerRules.nextDealer(emptyList(), null, isDraw = true, currentDealer = 2))
        // 单人胡牌 → 第一个（也是唯一一个）胡的坐庄
        assertEquals(1, DealerRules.nextDealer(listOf(1), 0, isDraw = false, currentDealer = 0))
        // 一炮多响 → 放炮者坐庄
        assertEquals(3, DealerRules.nextDealer(listOf(1, 2), 3, isDraw = false, currentDealer = 0))
        assertEquals(0, DealerRules.nextDealer(listOf(1, 2, 3), 0, isDraw = false, currentDealer = 0))
        assertEquals(0, DealerRules.nextDealer(listOf(0), null, isDraw = false, currentDealer = 3))
    }

    // ---------- 摸打基本流程 ----------

    @Test
    fun `摸牌出牌 - 阶段推进正确`() {
        val g = started()
        assertEquals(14, g.hands[0].size)
        assertEquals(Phase.DISCARD, g.phase)

        val tile = g.hands[0].first()
        assertTrue(g.discard(tile))
        assertEquals(1, g.discards[0].size)
        assertEquals(13, g.hands[0].size)
        assertEquals(Phase.CLAIM, g.phase)
        assertEquals(tile, g.lastDiscard)
        assertEquals(0, g.lastDiscarder)
        assertEquals(1, g.discardCount)
    }

    @Test
    fun `出牌 - 手里没有的牌打不出`() {
        val g = started()
        val missing = Tile(Suit.TONG, 9).takeIf { g.hands[0].none { t -> t == it } }
        if (missing != null) assertFalse(g.discard(missing))
        assertEquals(Phase.DISCARD, g.phase)
    }

    @Test
    fun `摸牌 - 刚摸的牌可识别且打出后清除`() {
        val g = started()
        discardAndAllPass(g, g.handOf(0).first())
        assertEquals(3, g.current)

        val tile = g.draw()
        assertEquals(tile, g.drawnTile)
        assertTrue(g.discard(tile!!))
        assertNull(g.drawnTile)
    }

    @Test
    fun `全员过 - 轮到下家摸牌`() {
        val g = started()
        assertTrue(g.discard(g.handOf(0).first()))
        g.pass(1)
        assertEquals(Phase.CLAIM, g.phase)
        g.pass(2)
        g.pass(3)
        assertEquals(Phase.DRAW, g.phase)
        assertEquals(g.nextOf(0), g.current)
        assertNull(g.lastDiscard)
    }

    @Test
    fun `牌墙摸完 - 直接流局`() {
        val g = started()
        discardAndAllPass(g, g.handOf(0).first())
        g.wall.clear()
        assertNull(g.draw())
        assertTrue(g.isOver)
        assertTrue(g.isDrawGame)
    }

    // ---------- AI 整局 ----------

    @Test
    fun `AI 对局 - 多个种子都能打到结束且牌数守恒`() {
        for (seed in listOf(1L, 7L, 42L, 1234L, 20260101L)) {
            val g = playFullGame(seed)
            assertTrue("seed=$seed 应结束", g.isOver)
            assertTrue("seed=$seed 要么流局要么至少胡一家", g.isDrawGame || g.winners.isNotEmpty())
            assertTilesConserved(g, "seed=$seed")
        }
    }

    /** 驱动一整局 AI 对局（含换三张、定缺、暗杠/补杠）直到结束。 */
    private fun playFullGame(seed: Long): MahjongGame {
        val g = MahjongGame(seed = seed)
        finishSetup(g, List(g.playerCount) { Suit.TIAO })

        var steps = 0
        while (!g.isOver && steps < 50_000) {
            steps++
            when (g.phase) {
                Phase.DRAW -> {
                    val drawn = g.draw()
                    if (drawn == null && !g.isOver) {
                        error("seed=$seed 摸牌失败但未结束：current=${g.current} winners=${g.winners}")
                    }
                }

                Phase.DISCARD -> {
                    if (!g.selfDrawWin()) {
                        val p = g.current
                        // AI 优先暗杠 / 补杠（补杠可能被抢，会转进 CLAIM）
                        val an = g.availableAnKongs(p).firstOrNull()
                        if (an != null && g.concealedKong(an)) continue
                        val bu = g.availableKongs(p).firstOrNull()
                        if (bu != null && g.addKong(bu)) continue
                        val tile = BasicAi.chooseDiscard(g.handOf(p), g.melds[p], g.voidSuitOf(p))
                        check(g.discard(tile)) { "AI 打出的牌不在手上：$tile" }
                    }
                }

                Phase.CLAIM -> {
                    val from = g.lastDiscarder ?: error("CLAIM 阶段缺少出牌者")
                    val claimant = (0 until g.playerCount).firstOrNull {
                        it != from && BasicAi.bestClaim(g, it) != null
                    }
                    val claim = claimant?.let { BasicAi.bestClaim(g, it) }
                    val ok = claimant != null && claim != null && g.claim(claimant, claim)
                    if (!ok) {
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

    /**
     * 牌数守恒：手牌 + 牌河 + 副露 + 牌墙 + 被单独记账的牌 = 108。
     *
     * 被单独记账的牌目前只有"抢杠胡被拿走的那张"（它已从杠者手里扣除）。
     */
    private fun assertTilesConserved(g: MahjongGame, tag: String) {
        val counts = IntArray(HandRules.TYPE_COUNT)
        g.hands.forEach { hand -> hand.forEach { counts[it.index]++ } }
        g.discards.forEach { pile -> pile.forEach { counts[it.index]++ } }
        g.melds.forEach { list -> list.forEach { meld -> meld.tiles.forEach { counts[it.index]++ } } }
        g.wall.forEach { counts[it.index]++ }
        g.detachedTiles.forEach { counts[it.index]++ }

        assertEquals("$tag 牌数不守恒", 108, counts.sum())
        assertTrue(
            "$tag 每种数字牌必须恰好 4 张：${counts.take(27).toList()}",
            counts.take(HandRules.PLAYABLE_TYPE_COUNT).all { it == 4 },
        )
        assertTrue("$tag 不该出现字牌", counts.drop(HandRules.PLAYABLE_TYPE_COUNT).all { it == 0 })
    }

    // ---------- 广东推倒胡 ----------

    @Test
    fun `广东推倒胡 - 136张牌墙、无换三张定缺、开局即可出牌`() {
        val g = MahjongGame(mode = GameMode.GUANGDONG, seed = 1L, diceValues = listOf(1, 4))
        // 没有换三张与定缺：构造完直接进入庄家出牌阶段
        assertTrue(g.isSetupComplete)
        assertEquals(Phase.DISCARD, g.phase)
        assertEquals(0, g.current)
        assertEquals(14, g.handOf(0).size)
        assertEquals(83, g.remaining)
        val all = g.wall + g.hands.flatten()
        assertEquals(136, all.size)
        assertTrue("136 张牌墙含字牌", all.any { it.isHonor })
        // 换三张 / 定缺已被玩法关掉
        assertFalse(g.selectSwap(0, g.handOf(0).take(3)))
        assertFalse(g.chooseVoid(0, Suit.WAN))
    }

    @Test
    fun `广东推倒胡 - 只有上家可吃`() {
        val g = MahjongGame(mode = GameMode.GUANGDONG, seed = 3L, diceValues = listOf(1, 4))
        setHand(g, 0, "111p234p567p89p1m1z1z") // 14 张，打 1 万
        setHand(g, 1, "123m456m789m123m1z")    // 13 张（手里有 1 万，但 0 号不是它的上家）
        setHand(g, 2, "123m456m789m234m5z")    // 13 张（同上，上家是 3 号）
        setHand(g, 3, "23m456m789m123p11p")    // 13 张，有 23m 且 0 号正是上家
        assertTrue(g.discard(Tile(Suit.WAN, 1)))

        // 吃只看上家：3 号能吃，1/2 号不能
        val chi = g.claimsFor(3).filterIsInstance<Claim.Chi>().single()
        assertFalse(g.claimsFor(1).any { it is Claim.Chi })
        assertFalse(g.claimsFor(2).any { it is Claim.Chi })

        assertTrue(g.claim(3, chi))
        assertEquals(1, g.melds[3].size)
        assertTrue(g.melds[3].single() is Meld.Chi)
        assertEquals(3, g.current)
        assertEquals(Phase.DISCARD, g.phase)
        assertEquals(11, g.handOf(3).size) // 13 - 2 张吃牌
    }

    @Test
    fun `广东推倒胡 - 首家胡牌立即结束`() {
        val g = MahjongGame(mode = GameMode.GUANGDONG, seed = 4L, diceValues = listOf(1, 4))
        setHand(g, 0, "111p234p567p89p1z1z1z") // 14 张，打 1 东
        setHand(g, 1, "123m456m789m123m1z")    // 13 张，等 1 东
        assertTrue(g.discard(Tile(Suit.HONOR, 1)))
        assertTrue(g.claim(1, Claim.Hu))
        assertEquals(listOf(1), g.winners)
        assertTrue("广东推倒胡首胡即止", g.isOver)
        assertEquals(Phase.OVER, g.phase)
        // 点炮结算：0 号付给 1 号
        val s = g.buildSettlement()
        assertTrue(s.payments.any { it.from == 0 && it.to == 1 && it.reason == PayReason.DEAL_IN })
    }

    // ---------- 血流成河 ----------

    @Test
    fun `血流成河 - 胡后继续玩、可重复胡、牌墙摸完才结束`() {
        val g = MahjongGame(mode = GameMode.BLOOD_FLOW, seed = 2L, diceValues = listOf(1, 4))
        finishSetup(g, List(4) { Suit.TIAO })
        setHand(g, 0, "111m234m567m123p11p") // 14 张
        setHand(g, 1, "123m456m789m123m1p")   // 13 张，等 1 筒
        setHand(g, 3, "111p234p567p89p11p")   // 13 张

        // 第一次胡：0 号点炮
        assertTrue(g.discard(Tile(Suit.TONG, 1)))
        assertTrue(g.claim(1, Claim.Hu))
        assertEquals(listOf(1), g.winners)
        assertFalse("血流成河一家胡不结束", g.isOver)

        // 其余家过 → 继续摸打（turn 顺序 0→3→2→1）
        g.pass(2)
        g.pass(3)
        assertEquals(Phase.DRAW, g.phase)
        assertEquals(3, g.current)

        // 3 号摸牌打出 1 筒 → 1 号（已胡）**再胡一次**
        g.draw()
        assertEquals(Phase.DISCARD, g.phase)
        assertTrue(g.discard(Tile(Suit.TONG, 1)))
        assertTrue(g.claim(1, Claim.Hu))
        assertEquals(listOf(1, 1), g.winners)
        assertFalse("血流成河允许重复胡，不因此结束", g.isOver)

        // 过完这一轮 → 只有牌墙摸完才结束
        g.pass(0)
        g.pass(2)
        assertEquals(2, g.current)
        g.wall.clear()
        assertNull(g.draw())
        assertTrue(g.isOver)
        assertFalse("有人胡过，不算流局", g.isDrawGame)
    }

    @Test
    fun `血流成河 - 自摸后留在出牌阶段继续玩`() {
        val g = MahjongGame(mode = GameMode.BLOOD_FLOW, seed = 3L, diceValues = listOf(1, 4))
        finishSetup(g, List(4) { Suit.TIAO })
        setHand(g, 0, "111m234m567m123p11p") // 庄家 14 张已是胡牌型
        assertTrue(g.selfDrawWin())
        assertEquals(listOf(0), g.winners)
        assertFalse(g.isOver)
        // 赢家留在出牌阶段：打掉第 14 张再继续
        assertEquals(Phase.DISCARD, g.phase)
        assertEquals(0, g.current)
        assertTrue(g.discard(Tile(Suit.TONG, 1)))
    }

    // ---------- 练习模式 ----------

    @Test
    fun `练习模式 - 定缺后任意座位可摸打`() {
        val g = MahjongGame(mode = GameMode.PRACTICE, seed = 6L, diceValues = listOf(1, 4))
        // 练习模式与血战同流程：换三张 + 定缺后进入牌局
        finishSetup(g, List(4) { Suit.TIAO })
        assertEquals(55, g.remaining)
        assertEquals(108, g.remaining + g.allHandsCounts().sum())

        // 四家手牌摆好，避免随机牌产生意外鸣牌
        setHand(g, 0, "111p234p567p89p1m1z1z") // 14 张，打 1 东（无人能碰/胡）
        setHand(g, 1, "123m456m789m123m2z")
        setHand(g, 2, "111m234m567m123p1p")
        setHand(g, 3, "111s456s789s123s3z")

        // 0 号出牌 → 三家都过 → 轮到 3 号
        assertTrue(g.discard(Tile(Suit.HONOR, 1)))
        g.pass(1)
        g.pass(2)
        g.pass(3)
        assertEquals(Phase.DRAW, g.phase)
        assertEquals(3, g.current)

        // 3 号也能摸打（练习模式：任何座位都由玩家代打）
        g.draw()
        assertEquals(14, g.handOf(3).size)
        assertEquals(Phase.DISCARD, g.phase)
        assertTrue(g.discard(g.handOf(3).first()))
        assertEquals(3, g.lastDiscarder)
        g.pass(0)
        g.pass(1)
        g.pass(2)
        assertEquals(Phase.DRAW, g.phase)
        assertEquals(2, g.current)
    }
}
