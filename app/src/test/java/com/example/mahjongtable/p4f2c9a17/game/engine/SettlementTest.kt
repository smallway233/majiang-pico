package com.example.mahjongtable.p4f2c9a17.game.engine

import com.example.mahjongtable.p4f2c9a17.game.hand
import com.example.mahjongtable.p4f2c9a17.game.model.Suit
import com.example.mahjongtable.p4f2c9a17.game.model.Tile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 结算单测：点炮 / 自摸 / 三种杠 / 查大叫 / 查花猪，以及支付明细的汇总。
 *
 * 金额口径（见 [MahjongGame.buildSettlement]）：
 * - 点炮、自摸 = 胡家番数（封顶 6）
 * - 直杠、补杠 = 引杠者付 1；暗杠 = 其余未胡每家付 1
 * - 查大叫（仅流局）= 未听者付给已听者 1；查花猪 = 花猪付给其他家 1
 */
class SettlementTest {

    // ---------- 脚手架 ----------

    private fun started(
        seed: Long = 1L,
        dice: List<Int> = listOf(1, 4),
        voids: List<Suit> = List(4) { Suit.TIAO },
    ): MahjongGame {
        val g = MahjongGame(seed = seed, diceValues = dice)
        for (p in 0 until 4) assertTrue(g.selectSwap(p, g.handOf(p).take(3)))
        assertTrue(g.commitSwap())
        for (p in 0 until 4) assertTrue(g.chooseVoid(p, voids[p]))
        assertTrue(g.isSetupComplete)
        return g
    }

    private fun setHand(g: MahjongGame, player: Int, spec: String) {
        g.hands[player].clear()
        g.hands[player].addAll(hand(spec))
    }

    // ---------- 数据结构 ----------

    @Test
    fun `支付明细 - 净变化按收支汇总`() {
        val s = Settlement(
            playerCount = 4,
            payments = listOf(
                Payment(from = 0, to = 1, amount = 3, reason = PayReason.DEAL_IN),
                Payment(from = 2, to = 1, amount = 2, reason = PayReason.SELF_DRAW),
            ),
            fanByPlayer = emptyMap(),
            drawnOut = false,
        )
        assertEquals(-3, s.deltaOf(0))
        assertEquals(5, s.deltaOf(1))
        assertEquals(-2, s.deltaOf(2))
        assertEquals(0, s.deltaOf(3))
        assertEquals(5, s.receivedBy(1))
        assertEquals(3, s.paidBy(0))
        assertEquals(listOf(PayReason.DEAL_IN), s.paymentsOf(PayReason.DEAL_IN).map { it.reason })
    }

    // ---------- 点炮 / 自摸 ----------

    @Test
    fun `结算 - 点炮由放炮者单独付`() {
        val g = started()
        setHand(g, 0, "111m234m567m123p11p") // 0 号出 1 筒
        setHand(g, 1, "123m456m789m123m1p") // 1 号 +1 筒即胡
        assertTrue(g.discard(Tile(Suit.TONG, 1)))
        assertTrue(g.claim(1, Claim.Hu))

        val s = g.buildSettlement()
        val dealIns = s.paymentsOf(PayReason.DEAL_IN)
        assertEquals(1, dealIns.size)
        assertEquals(0, dealIns[0].from)
        assertEquals(1, dealIns[0].to)
        assertEquals(g.wins[0].fan.multiplier, dealIns[0].amount)
        assertEquals("点炮不该有自摸", 0, s.paymentsOf(PayReason.SELF_DRAW).size)
        assertEquals(mapOf(1 to g.wins[0].fan), s.fanByPlayer)
    }

    @Test
    fun `结算 - 自摸由还在打的每家各付一笔`() {
        val g = started()
        setHand(g, 0, "123m456m789m123m55m") // 庄家 14 张，自摸
        assertTrue(g.selfDrawWin())

        val s = g.buildSettlement()
        val selfDraws = s.paymentsOf(PayReason.SELF_DRAW)
        assertEquals(3, selfDraws.size)
        assertTrue(selfDraws.all { it.to == 0 })
        assertEquals(setOf(1, 2, 3), selfDraws.map { it.from }.toSet())
        assertTrue("自摸不该有点炮", s.paymentsOf(PayReason.DEAL_IN).isEmpty())
        // 金额 = 胡家番数（这手是平胡1 + 清一色4 + 天胡8 = 13 → 封顶 6）
        assertEquals(g.wins[0].fan.multiplier, selfDraws.first().amount)
        assertEquals("庄家首摸自摸会叠上天胡，按封顶 6 倍付", 6, selfDraws.first().amount)
    }

    // ---------- 杠 ----------

    @Test
    fun `结算 - 直杠由引杠者付`() {
        val g = started(voids = listOf(Suit.TIAO, Suit.WAN, Suit.TIAO, Suit.WAN))
        setHand(g, 0, "111m456m789m123p11p")
        setHand(g, 1, "111p234s567s89s12s")
        assertTrue(g.discard(Tile(Suit.TONG, 1)))
        assertTrue(g.claim(1, Claim.MingGang))

        val s = g.buildSettlement()
        val ming = s.paymentsOf(PayReason.MING_GANG)
        assertEquals(1, ming.size)
        assertEquals(0, ming[0].from)
        assertEquals(1, ming[0].to)
        assertEquals(1, ming[0].amount)
    }

    @Test
    fun `结算 - 补杠由碰牌来源（引杠者）付`() {
        val g = started()
        setHand(g, 0, "456m789m123p456p1m")
        g.melds[0].clear()
        g.melds[0].add(Meld.Peng(List(3) { Tile(Suit.WAN, 1) }, source = 2))
        setHand(g, 1, "23m456m789m123p11p") // 13 张，+1 万即胡

        // 没人能抢（1 号的胡牌依赖 1 万，但它已经碰走 3 张 + 0 号手里 1 张 = 全部用完，
        // 这里 1 号仍能胡 → 直接让它过，验证"全过后补杠生效且引杠者付钱"
        assertTrue(g.addKong(Tile(Suit.WAN, 1)))
        if (g.isRobKongPending) {
            for (p in listOf(1, 2, 3)) g.pass(p)
        }
        assertTrue(g.kongEvents.isNotEmpty())

        val s = g.buildSettlement()
        val bu = s.paymentsOf(PayReason.BU_GANG)
        assertEquals(1, bu.size)
        assertEquals("补杠的引杠者是碰牌来源 2 号", 2, bu[0].from)
        assertEquals(0, bu[0].to)
        assertEquals(1, bu[0].amount)
    }

    @Test
    fun `结算 - 暗杠向其余未胡玩家逐家收`() {
        val g = started()
        setHand(g, 0, "1111m234m567m789m1p")
        assertTrue(g.concealedKong(Tile(Suit.WAN, 1)))

        val s = g.buildSettlement()
        val an = s.paymentsOf(PayReason.AN_GANG)
        assertEquals(3, an.size)
        assertEquals(setOf(1, 2, 3), an.map { it.from }.toSet())
        assertTrue(an.all { it.to == 0 })
        assertTrue(an.all { it.amount == 1 })
    }

    // ---------- 查大叫 / 查花猪 ----------

    @Test
    fun `流局结算 - 查大叫与查花猪都开`() {
        val g = started()
        setHand(g, 0, "123m456m789m123p5p1p") // 庄家 14 张，出 1 筒后听 5 筒
        setHand(g, 1, "1357m1357p1357s1m") // 13 张：三门都在 → 花猪，且不听
        setHand(g, 2, "123m456m789m123p6p") // 听 6 筒
        setHand(g, 3, "123m456m789m123p7p") // 听 7 筒

        assertTrue(g.discard(Tile(Suit.TONG, 1)))
        g.wall.clear()
        for (p in listOf(1, 2, 3)) g.pass(p)

        assertTrue("牌墙摸完应流局", g.isOver)
        assertTrue(g.isDrawGame)
        assertEquals(13, g.handOf(0).size)
        assertTrue("0 号听牌", g.isTenpai(0))
        assertTrue("1 号不听", !g.isTenpai(1))
        assertTrue("1 号是花猪", g.isPig(1))
        assertFalse("2 号不是花猪", g.isPig(2))

        val s = g.buildSettlement()
        assertTrue(s.drawnOut)

        // 查大叫：未听的 1 号赔给三个听牌的
        val bigCalls = s.paymentsOf(PayReason.BIG_CALL)
        assertEquals(3, bigCalls.size)
        assertTrue(bigCalls.all { it.from == 1 })
        assertEquals(setOf(0, 2, 3), bigCalls.map { it.to }.toSet())
        assertTrue(bigCalls.all { it.amount == 1 })

        // 查花猪：花猪赔给其他三家
        val pigs = s.paymentsOf(PayReason.PIG)
        assertEquals(3, pigs.size)
        assertTrue(pigs.all { it.from == 1 })
        assertEquals(setOf(0, 2, 3), pigs.map { it.to }.toSet())
        assertTrue(pigs.all { it.amount == 1 })

        // 汇总：1 号共付 6
        assertEquals(-6, s.deltaOf(1))
        assertEquals(2, s.deltaOf(0))
    }
}
