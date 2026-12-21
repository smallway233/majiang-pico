package com.example.mahjongtable.p4f2c9a17.game.ai

import com.example.mahjongtable.p4f2c9a17.game.engine.Claim
import com.example.mahjongtable.p4f2c9a17.game.engine.MahjongGame
import com.example.mahjongtable.p4f2c9a17.game.engine.Meld
import com.example.mahjongtable.p4f2c9a17.game.engine.Phase
import com.example.mahjongtable.p4f2c9a17.game.model.Suit
import com.example.mahjongtable.p4f2c9a17.game.model.Tile
import com.example.mahjongtable.p4f2c9a17.game.rules.HandRules
import com.example.mahjongtable.p4f2c9a17.game.hand
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * AI 决策单测（TODO-2：从"几乎不鸣牌"升级为按收益决策）。
 *
 * 造局手法与 [MahjongGameTest] 一致：骰子 1+4=5 → 庄家 0 号，走完换三张 + 定缺，
 * 再直接覆盖手牌、由 0 号打出一张进入 `Phase.CLAIM`。
 *
 * 手牌都是**手工推导**的固定牌型（不含字牌，符合血战 108 张），并尽量断言
 * "前提成立"（例如对手确实已听、该手确实没听），避免测试静默测错对象。
 */
class BasicAiTest {

    // ---------- 脚手架 ----------

    private fun started(
        seed: Long = 7L,
        dice: List<Int> = listOf(1, 4),
        voids: List<Suit> = List(4) { Suit.TIAO },
    ): MahjongGame {
        val g = MahjongGame(seed = seed, diceValues = dice)
        for (p in 0 until g.playerCount) {
            assertTrue("换三张选牌失败：$p", g.selectSwap(p, g.handOf(p).take(3)))
        }
        assertTrue(g.commitSwap())
        for (p in 0 until g.playerCount) {
            assertTrue("定缺失败：$p", g.chooseVoid(p, voids[p]))
        }
        assertTrue(g.isSetupComplete)
        return g
    }

    private fun setHand(g: MahjongGame, player: Int, spec: String) {
        val tiles = hand(spec)
        g.hands[player].clear()
        g.hands[player].addAll(tiles)
    }

    /** 让 0 号（庄家）打出 [spec] 里指定的那张牌，进入 CLAIM。 */
    private fun discardAsDealer(g: MahjongGame, handSpec: String, tile: Tile) {
        setHand(g, 0, handSpec)
        assertEquals(Phase.DISCARD, g.phase)
        assertEquals(0, g.current)
        assertTrue("庄家应能打出 $tile", g.discard(tile))
        assertEquals(Phase.CLAIM, g.phase)
    }

    /**
     * 把回合正常推进到 [target] 的**出牌阶段**。
     *
     * `current`/`phase` 是私有 setter，只能靠真实回合走：出牌方向是逆时针
     * （0 → 3 → 2 → 1），所以推进到 1 号要经过 3 家摸打。
     * **要在推进之后再覆盖手牌**，否则刚摸打过的牌会把构造好的牌型破坏掉。
     */
    private fun advanceToCurrentDiscard(g: MahjongGame, target: Int) {
        var guard = 0
        while (!(g.current == target && g.phase == Phase.DISCARD)) {
            require(guard++ < 30) { "推进超时：current=${g.current} phase=${g.phase}" }
            when (g.phase) {
                Phase.DRAW -> require(g.draw() != null) { "牌墙摸完了" }
                Phase.DISCARD -> require(g.discard(g.handOf(g.current).first())) { "出牌失败" }
                Phase.CLAIM -> for (p in 0 until g.playerCount) if (p != g.lastDiscarder) g.pass(p)
                Phase.OVER -> error("对局已结束")
            }
        }
    }

    // ---------- 出牌 ----------

    @Test
    fun `出牌 - 缺门花色优先打光`() {
        val h = hand("1m 3m 5m 7m 9m 1p 3p 5p 7p 9p 2s 4s 6s")
        assertEquals(13, h.size)
        // 定缺条子 → 手里的三张条子必须先走
        val pick = BasicAi.chooseDiscard(h, emptyList(), Suit.TIAO)
        assertEquals("缺门未清时必须打缺门", Suit.TIAO, pick.suit)
    }

    @Test
    fun `出牌 - 无危险时风险策略与基础策略一致`() {
        val g = started()
        val spec = "1m 3m 5m 7m 9m 1p 3p 5p 7p 9p 2m 4m 6m"
        setHand(g, 0, spec)
        val base = BasicAi.chooseDiscard(g.handOf(0), g.melds[0], g.voidSuitOf(0))
        val risky = BasicAi.chooseDiscardWithRisk(g, 0)
        assertEquals("没人听牌时不该改变选择", base, risky)
    }

    @Test
    fun `出牌 - 风险评估不打已听对手的听口`() {
        val g = started()
        // 123m 456m 789m + 一对将 + 23p 顺子半成品 → 听 1p / 4p
        setHand(g, 1, "123m456m789m11p23p")
        assertTrue("前提：1 号应已听（1p/4p）", g.isTenpai(1))
        assertTrue("1p 应是听口", g.waitsFor(1).any { it == Tile(Suit.TONG, 1) })

        // 自己手牌里同时有危险牌 1p 和安全牌
        setHand(g, 0, "1m 3m 5m 7m 9m 2p 4p 6p 8p 3p 5p 9p 1p")
        val pick = BasicAi.chooseDiscardWithRisk(g, 0)
        assertFalse("不该打 1p（有人在等）", pick == Tile(Suit.TONG, 1))
    }

    // ---------- 碰 ----------

    @Test
    fun `鸣牌 - 鸣完能听牌就该碰`() {
        val g = started()
        // 1 号：11m 234m 567m 11p + 9m9p9p → 碰 1m 后打 9m 即听 1p/9p
        setHand(g, 1, "11m234m567m11p9m9p9p")
        assertEquals(13, g.handOf(1).size)
        discardAsDealer(g, "1m2m3m4m5m6m7m8m9m1p2p3p4p5p", Tile(Suit.WAN, 1))

        val claims = g.claimsFor(1)
        assertTrue("应可碰：$claims", claims.contains(Claim.Peng))
        assertEquals(Claim.Peng, BasicAi.bestClaim(g, 1))
    }

    @Test
    fun `鸣牌 - 无收益且降安全度时不碰`() {
        val g = started()
        // 一对 1m + 一堆散牌：碰完既不听、也凑不出碰碰胡/清一色
        val spec = "11m 3m 5m 7m 2p 4p 6p 8p 1p 3p 5p 7p"
        assertEquals(13, hand(spec).size)
        setHand(g, 1, spec)
        assertFalse("前提：这手不该听", HandRules.isTenpai(g.handOf(1), g.voidSuitOf(1)))

        discardAsDealer(g, "1m2m3m4m5m6m7m8m9m1p2p3p4p5p", Tile(Suit.WAN, 1))

        assertTrue("规则层应允许碰", g.claimsFor(1).contains(Claim.Peng))
        assertNull("没收益就不该碰", BasicAi.bestClaim(g, 1))
    }

    @Test
    fun `鸣牌 - 朝碰碰胡方向也会碰（收益评估的新行为）`() {
        val g = started()
        // 5 对 + 3 张散牌：不听，但碰完后副露1组 + 4 对 = 朝碰碰胡走
        val spec = "55m 22p 44p 66m 88m 3m 7m 9p"
        assertEquals(13, hand(spec).size)
        setHand(g, 1, spec)
        assertFalse("前提：这手不该听", HandRules.isTenpai(g.handOf(1), g.voidSuitOf(1)))

        discardAsDealer(g, "5m1m2m3m4m6m7m8m9m1p2p3p4p5p", Tile(Suit.WAN, 5))

        assertTrue("规则层应允许碰", g.claimsFor(1).contains(Claim.Peng))
        assertEquals("朝碰碰胡走应该碰", Claim.Peng, BasicAi.bestClaim(g, 1))
    }

    @Test
    fun `鸣牌 - 缺门没清不鸣`() {
        val g = started()
        // 手里还留着条子（缺门）→ claimsFor 直接为空
        setHand(g, 1, "11m234m567m11p9m9s9s")
        assertFalse(g.isVoidCleared(1))

        discardAsDealer(g, "1m2m3m4m5m6m7m8m9m1p2p3p4p5p", Tile(Suit.WAN, 1))

        assertTrue("缺门没清不该有鸣牌机会", g.claimsFor(1).isEmpty())
        assertNull(BasicAi.bestClaim(g, 1))
    }

    // ---------- 杠 ----------

    @Test
    fun `鸣牌 - 直杠有即时收益，优先于碰`() {
        val g = started()
        // 555m + 散牌：碰与杠都能做，但碰完不听（−30）、杠有引杠者付钱（+45）
        val spec = "555m 1m 3m 7m 9m 1p 3p 5p 7p 2m 4m"
        assertEquals(13, hand(spec).size)
        setHand(g, 1, spec)
        assertFalse("前提：这手不该听", HandRules.isTenpai(g.handOf(1), g.voidSuitOf(1)))

        discardAsDealer(g, "5m1m2m3m4m6m7m8m9m1p2p3p4p5p", Tile(Suit.WAN, 5))

        val claims = g.claimsFor(1)
        assertTrue("应同时可杠可碰：$claims", claims.contains(Claim.MingGang) && claims.contains(Claim.Peng))
        assertEquals("杠的收益更高", Claim.MingGang, BasicAi.bestClaim(g, 1))
    }

    @Test
    fun `补杠 - 场上有对手已听时放弃`() {
        val g = started()
        // 对手 2 号听 5m
        setHand(g, 2, "123m456m789m11p46m")
        assertTrue("前提：2 号应已听 5m", g.waitsFor(2).any { it == Tile(Suit.WAN, 5) })

        // 自己碰过 5m，手里又有第 4 张
        g.melds[1].add(Meld.Peng(List(3) { Tile(Suit.WAN, 5) }, source = 0))
        setHand(g, 1, "5m 123p 456p 789p 1m 2m 3m")
        assertEquals(13, g.handOf(1).size)
        assertTrue("前提：自己缺门已清", g.isVoidCleared(1))
        assertEquals("应可补杠", listOf(Tile(Suit.WAN, 5)), g.availableKongs(1))

        assertNull("有人听牌 → 补杠可被抢，放弃", BasicAi.bestBuKong(g, 1))
    }

    @Test
    fun `补杠 - 无人听牌时正常补杠`() {
        val g = started()
        // 对手 2 号是一手散牌（不听）
        setHand(g, 2, "1m 3m 5m 7m 9m 2p 4p 6p 8p 1p 3p 5p 7p")
        assertEquals(13, g.handOf(2).size)
        assertFalse("前提：2 号不该听", g.isTenpai(2))

        g.melds[1].add(Meld.Peng(List(3) { Tile(Suit.WAN, 5) }, source = 0))
        setHand(g, 1, "5m 123p 456p 789p 1m 2m 3m")
        assertTrue(g.isVoidCleared(1))

        assertEquals("无人听牌 → 正常补杠", Tile(Suit.WAN, 5), BasicAi.bestBuKong(g, 1))
    }

    @Test
    fun `暗杠 - 缺门没清不杠`() {
        val g = started()
        setHand(g, 1, "9999m 1m 3m 5m 7m 2p 4p 6p 8p 1p 4s")
        assertFalse("前提：缺门没清", g.isVoidCleared(1))
        assertEquals("手里确实有四张 9m", listOf(Tile(Suit.WAN, 9)), g.availableAnKongs(1))
        assertNull(BasicAi.bestAnKong(g, 1))
    }

    @Test
    fun `暗杠 - 自己正在听牌时不动手`() {
        val g = started()
        // 七对听牌（4 张算两对 → 1111m 算两对）：6 对 + 6p 单张 → 听 6p
        // 同时手里 1m 有四张，可暗杠
        val spec = "1111m 22p 33p 44p 55p 6p"
        assertEquals(13, hand(spec).size)
        setHand(g, 1, spec)
        assertTrue("前提：自己已听 6p", g.waitsFor(1).any { it == Tile(Suit.TONG, 6) })
        assertEquals("手里 1m 有四张可暗杠", listOf(Tile(Suit.WAN, 1)), g.availableAnKongs(1))

        assertNull("保住现成听口，不暗杠", BasicAi.bestAnKong(g, 1))
    }

    @Test
    fun `暗杠 - 不听且缺门已清时暗杠`() {
        val g = started()
        val spec = "9999m 1m 3m 5m 7m 2p 4p 6p 8p 1p"
        assertEquals(13, hand(spec).size)
        setHand(g, 1, spec)
        assertTrue("前提：缺门已清", g.isVoidCleared(1))
        assertFalse("前提：不该听", g.isTenpai(1))
        assertEquals(listOf(Tile(Suit.WAN, 9)), g.availableAnKongs(1))

        assertEquals(Tile(Suit.WAN, 9), BasicAi.bestAnKong(g, 1))
    }

    // ---------- 胡 / 抢杠胡 ----------

    @Test
    fun `鸣牌 - 胡必胡`() {
        val g = started()
        // 123m 456m 789m + 一对将 11m/22m → 加 1m 成 111m 即胡
        setHand(g, 1, "123m456m789m11m22m")
        assertTrue("前提：这手加 1m 能胡", HandRules.isBloodWinningHand(g.handOf(1) + Tile(Suit.WAN, 1)))

        discardAsDealer(g, "1m2m3m4m5m6m7m8m9m1p2p3p4p5p", Tile(Suit.WAN, 1))

        assertTrue("应可胡", g.claimsFor(1).contains(Claim.Hu))
        assertEquals("能胡必胡", Claim.Hu, BasicAi.bestClaim(g, 1))
    }

    @Test
    fun `抢杠胡 - 补杠被抢时只给胡且 AI 必胡`() {
        val g = started()
        // 对手 2 号听 5m
        setHand(g, 2, "123m456m789m11p46m")
        assertTrue("前提：2 号听 5m", g.waitsFor(2).any { it == Tile(Suit.WAN, 5) })

        // 先把回合正常推进到 1 号的出牌阶段（current/phase 是私有 setter，只能真实走回合）
        advanceToCurrentDiscard(g, 1)
        assertEquals(Phase.DISCARD, g.phase)
        assertEquals(1, g.current)

        // 再覆盖 1/2 号的手牌（避免被刚才的摸打破坏）
        g.melds[1].add(Meld.Peng(List(3) { Tile(Suit.WAN, 5) }, source = 0))
        setHand(g, 1, "5m 123p 456p 789p 1m 2m 3m")
        setHand(g, 2, "123m456m789m11p46m")
        assertTrue("前提：2 号听 5m", g.waitsFor(2).any { it == Tile(Suit.WAN, 5) })

        assertTrue("补杠应被抢", g.addKong(Tile(Suit.WAN, 5)))
        assertTrue("应进入抢杠挂起", g.isRobKongPending)

        val claims = g.claimsFor(2)
        assertEquals("抢杠挂起时只能胡", listOf(Claim.Hu), claims)
        assertEquals("AI 必胡", Claim.Hu, BasicAi.bestClaim(g, 2))
    }
}
