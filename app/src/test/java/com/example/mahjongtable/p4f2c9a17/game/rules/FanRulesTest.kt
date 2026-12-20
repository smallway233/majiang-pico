package com.example.mahjongtable.p4f2c9a17.game.rules

import com.example.mahjongtable.p4f2c9a17.game.hand
import com.example.mahjongtable.p4f2c9a17.game.model.Tile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 番型与封顶单测：平胡 / 碰碰胡 / 七对 / 龙七对 / 清一色 / 金钩钓 /
 * 杠上花 / 杠上炮 / 抢杠胡 / 天胡 / 地胡，以及封顶 6 倍。
 */
class FanRulesTest {

    private fun ctx(
        all: List<Tile>,
        concealed: List<Tile> = all,
        selfDraw: Boolean = false,
        fromKongDraw: Boolean = false,
        discardAfterKong: Boolean = false,
        robbedKong: Boolean = false,
        isDealer: Boolean = false,
        discardCount: Int = 0,
        playerCount: Int = 4,
    ) = WinContext(
        allTiles = all,
        concealedWithWin = concealed,
        selfDraw = selfDraw,
        fromKongDraw = fromKongDraw,
        discardAfterKong = discardAfterKong,
        robbedKong = robbedKong,
        isDealer = isDealer,
        discardCount = discardCount,
        playerCount = playerCount,
    )

    @Test
    fun `平胡 - 四组顺刻加将`() {
        val r = FanRules.evaluate(ctx(hand("123m456m789m123p55p")))
        assertEquals(listOf(FanPattern.PING_HU), r.patterns)
        assertEquals(1, r.baseFan)
        assertEquals(1, r.multiplier)
    }

    @Test
    fun `碰碰胡 - 全刻子`() {
        val r = FanRules.evaluate(ctx(hand("111m222m333m444m55p")))
        assertEquals(listOf(FanPattern.PENG_PENG_HU), r.patterns)
        assertEquals(2, r.baseFan)
        assertEquals(2, r.multiplier)
    }

    @Test
    fun `七对 - 七个对子`() {
        // 两门花色，避免被算成清一色
        val r = FanRules.evaluate(ctx(hand("11m22m33m44m55m66p77p")))
        assertEquals(listOf(FanPattern.QI_DUI), r.patterns)
        assertEquals(2, r.baseFan)
        assertEquals(2, r.multiplier)
    }

    @Test
    fun `龙七对 - 七对里有一张四张`() {
        // 1111m + 22m 33m 44m（万）+ 55p 66p（筒）= 7 对且含一张四张
        val r = FanRules.evaluate(ctx(hand("1111m22m33m44m55p66p")))
        assertEquals(listOf(FanPattern.LONG_QI_DUI), r.patterns)
        assertTrue("龙七对不该再算普通七对", r.patterns.none { it == FanPattern.QI_DUI })
        assertEquals(4, r.baseFan)
        assertEquals(4, r.multiplier)
    }

    @Test
    fun `清一色 - 在和牌型之上叠加`() {
        val r = FanRules.evaluate(ctx(hand("123m456m789m123m55m")))
        assertTrue(r.patterns.contains(FanPattern.QING_YI_SE))
        assertEquals(listOf(FanPattern.PING_HU, FanPattern.QING_YI_SE), r.patterns)
        assertEquals(5, r.baseFan)
        assertEquals(5, r.multiplier)
    }

    @Test
    fun `金钩钓 - 暗手只剩一对`() {
        // 副露占 12 张（有效张），暗手只剩一对将
        val r = FanRules.evaluate(
            ctx(all = hand("111m222m333m444m55p"), concealed = hand("55p")),
        )
        assertTrue(r.patterns.contains(FanPattern.JIN_GOU_DIAO))
        assertTrue("金钩钓的暗手全是刻子 → 也是碰碰胡", r.patterns.contains(FanPattern.PENG_PENG_HU))
        assertEquals(6, r.baseFan)
        assertEquals(6, r.multiplier)
    }

    @Test
    fun `杠上花 - 杠后补的那张自摸`() {
        // discardCount 给到 99 是为了避免顺带算成"地胡"（本例只关心杠上花）
        val r = FanRules.evaluate(
            ctx(hand("123m456m789m123p55p"), selfDraw = true, fromKongDraw = true, discardCount = 99),
        )
        assertTrue(r.patterns.contains(FanPattern.GANG_SHANG_HUA))
        assertEquals(2, r.baseFan)
        assertEquals(2, r.multiplier)
    }

    @Test
    fun `杠上炮 - 杠完打出的那张放炮`() {
        val r = FanRules.evaluate(ctx(hand("123m456m789m123p55p"), discardAfterKong = true))
        assertTrue(r.patterns.contains(FanPattern.GANG_SHANG_PAO))
        assertEquals(2, r.baseFan)
    }

    @Test
    fun `抢杠胡 - 被抢的那张`() {
        val r = FanRules.evaluate(ctx(hand("123m456m789m123p55p"), robbedKong = true))
        assertTrue(r.patterns.contains(FanPattern.QIANG_GANG_HU))
        assertEquals(2, r.baseFan)
    }

    @Test
    fun `天胡 - 庄家开局自摸`() {
        val r = FanRules.evaluate(
            ctx(hand("123m456m789m123p55p"), selfDraw = true, isDealer = true, discardCount = 0),
        )
        assertTrue(r.patterns.contains(FanPattern.TIAN_HU))
        assertEquals("平胡1 + 天胡8", 9, r.baseFan)
        assertEquals("封顶后 6 倍", FanRules.MAX_MULTIPLIER, r.multiplier)
    }

    @Test
    fun `地胡 - 闲家第一轮内自摸`() {
        val r = FanRules.evaluate(
            ctx(hand("123m456m789m123p55p"), selfDraw = true, isDealer = false, discardCount = 3),
        )
        assertTrue(r.patterns.contains(FanPattern.DI_HU))
        assertEquals(9, r.baseFan)
        assertEquals(FanRules.MAX_MULTIPLIER, r.multiplier)
    }

    @Test
    fun `地胡 - 绕回庄家之后就不算`() {
        val r = FanRules.evaluate(
            ctx(hand("123m456m789m123p55p"), selfDraw = true, isDealer = false, discardCount = 4),
        )
        assertFalse(r.patterns.contains(FanPattern.DI_HU))
        assertEquals(1, r.baseFan)
    }

    @Test
    fun `封顶 - 番数合计超过 6 按 6 倍算`() {
        // 清一色4 + 平胡1 + 杠上花1 + 抢杠胡1 = 7 → 封顶 6
        //（discardCount=99 避免顺带算成地胡，本例只关心封顶）
        val r = FanRules.evaluate(
            ctx(
                hand("123m456m789m123m55m"),
                selfDraw = true,
                fromKongDraw = true,
                robbedKong = true,
                discardCount = 99,
            ),
        )
        assertEquals(7, r.baseFan)
        assertEquals(6, r.multiplier)
        assertEquals(FanRules.MAX_MULTIPLIER, r.multiplier)
    }

    @Test
    fun `封顶 - 6 以内不打折`() {
        val r = FanRules.evaluate(ctx(hand("123m456m789m123m55m")))
        assertEquals(5, r.baseFan)
        assertEquals(5, r.multiplier)
    }
}
