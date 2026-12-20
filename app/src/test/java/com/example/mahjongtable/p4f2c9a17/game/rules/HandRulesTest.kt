package com.example.mahjongtable.p4f2c9a17.game.rules

import com.example.mahjongtable.p4f2c9a17.game.hand
import com.example.mahjongtable.p4f2c9a17.game.model.Suit
import com.example.mahjongtable.p4f2c9a17.game.model.Tile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 血战到底的规则单测：牌库 108 张、不能吃、两门前提、番型基础。
 *
 * 注意：血战里**没有字牌**，所以这里的记牌法只用 `m`(万) `p`(筒) `s`(条)。
 */
class HandRulesTest {

    // ---------- 胡牌判定 ----------

    @Test
    fun `标准型 - 顺子加将 - 胡牌`() {
        // 123m 456m 789m 123p 55p（两门，符合血战前提）
        assertTrue(HandRules.isBloodWinningHand(hand("123m456m789m123p55p")))
    }

    @Test
    fun `标准型 - 全刻子加将 - 胡牌`() {
        // 111m 222m 333m 444m 55p
        assertTrue(HandRules.isBloodWinningHand(hand("111m222m333m444m55p")))
    }

    @Test
    fun `标准型 - 混合顺子刻子 - 胡牌`() {
        // 111m 234m 567m 123m 99m（清一色，也是合法牌型）
        assertTrue(HandRules.isBloodWinningHand(hand("111m234m567m123m99m")))
    }

    @Test
    fun `数字牌做将 - 胡牌`() {
        // 123m 456m 789m 123p 55s（三门 → 牌型能胡，但不满足血战两门前提）
        assertTrue(HandRules.isWinningHand(hand("123m456m789m123p55s")))
        assertFalse(HandRules.isBloodWinningHand(hand("123m456m789m123p55s")))
    }

    @Test
    fun `少一张 - 不胡`() {
        assertFalse(HandRules.isWinningHand(hand("123m456m789m123p5p")))
    }

    @Test
    fun `多一张 - 不胡`() {
        assertFalse(HandRules.isWinningHand(hand("123m456m789m123p555p")))
    }

    @Test
    fun `四组面子但没有将 - 不胡`() {
        assertFalse(HandRules.isWinningHand(hand("123m456m789m123p12p")))
    }

    @Test
    fun `七对 - 胡牌`() {
        assertTrue(HandRules.isWinningHand(hand("11m22m33m44m55m66m77m")))
        assertTrue(HandRules.isBloodWinningHand(hand("11m22m33m44m55m66m77m")))
    }

    @Test
    fun `七对 - 混合花色（两门）- 胡牌`() {
        // 11m 22m 33m + 44p 55p 66p 77p
        assertTrue(HandRules.isBloodWinningHand(hand("11m22m33m44p55p66p77p")))
    }

    @Test
    fun `七对 - 有散牌 - 不胡`() {
        assertFalse(HandRules.isWinningHand(hand("11m22m33m44m55m66m78p")))
    }

    @Test
    fun `同一张牌出现四张以上 - 不胡`() {
        assertFalse(HandRules.isWinningHand(hand("1111m22m33m44m55m")))
    }

    // ---------- 血战前提：两门以内 ----------

    @Test
    fun `两门前提 - 两门花色算通过`() {
        assertTrue(HandRules.hasAtMostTwoSuits(hand("123m456m789m123p55p")))
    }

    @Test
    fun `两门前提 - 三门花色不通过`() {
        assertFalse(HandRules.hasAtMostTwoSuits(hand("123m456p789s123p55s")))
    }

    @Test
    fun `血战胡牌 - 牌型对但留着三门不算胡`() {
        // 顺子加将完全合法，但 m/p/s 三门都在 → 缺门没打完
        val tiles = hand("123m456p789s123p55s")
        assertTrue(HandRules.isWinningHand(tiles))
        assertFalse(HandRules.isBloodWinningHand(tiles))
    }

    // ---------- 听牌判定 ----------

    @Test
    fun `听牌 - 单骑听将`() {
        val waits = HandRules.winningWaits(hand("123m456m789m123p5p"))
        assertEquals(listOf(Tile(Suit.TONG, 5)), waits)
    }

    @Test
    fun `听牌 - 双面听`() {
        val waits = HandRules.winningWaits(hand("123m456m789m11p56p"))
        assertEquals(listOf(Tile(Suit.TONG, 4), Tile(Suit.TONG, 7)), waits)
    }

    @Test
    fun `听牌 - 七对单吊`() {
        val waits = HandRules.winningWaits(hand("11m22m33m44m55m66m7p"))
        assertEquals(listOf(Tile(Suit.TONG, 7)), waits)
    }

    @Test
    fun `听牌 - 已胡的手牌没有待牌`() {
        assertTrue(HandRules.winningWaits(hand("123m456m789m123p55p")).isEmpty())
    }

    @Test
    fun `听牌 - 只考虑27 种数字牌，不会返回字牌`() {
        // 123m 456m 789m 123p 5p → 听 5p，绝不会出现"东/南/西"之类的待牌
        val waits = HandRules.winningWaits(hand("123m456m789m123p5p"))
        assertTrue(waits.none { it.isHonor })
    }

    @Test
    fun `未听牌 - 返回空`() {
        assertTrue(HandRules.winningWaits(hand("123m456m789m13p56s")).isEmpty())
        assertFalse(HandRules.isTenpai(hand("123m456m789m13p56s")))
    }

    @Test
    fun `不是 13 张 - 不做听牌判定`() {
        assertTrue(HandRules.winningWaits(hand("123m456m789m123p")).isEmpty())
        assertTrue(HandRules.winningWaits(hand("123m456m789m123p55p")).isEmpty())
        assertTrue(HandRules.winningWaits(emptyList()).isEmpty())
    }

    @Test
    fun `缺门听牌 - 缺门还没打干净就不算听`() {
        // 手里还有筒（缺门），虽然牌型上听 5p，但不能胡
        val hand = hand("123m456m789m123p5p")
        assertTrue(HandRules.isTenpai(hand))
        assertFalse(HandRules.isTenpai(hand, Suit.TONG))
        // 缺门是条（手里没有条）→ 算听
        assertTrue(HandRules.isTenpai(hand, Suit.TIAO))
        // 还没定缺 → 不限制
        assertTrue(HandRules.isTenpai(hand, null))
    }

    // ---------- 番型基础判定 ----------

    @Test
    fun `碰碰胡 - 全刻子`() {
        assertTrue(HandRules.isAllTriplets(HandRules.toCounts(hand("111m222m333m444m55p"))))
        assertFalse(HandRules.isAllTriplets(HandRules.toCounts(hand("123m456m789m123p55p"))))
    }

    @Test
    fun `龙七对 - 七对里有一张四张`() {
        // 1111m 22m 33m 44m 55m 66m = 4 + 5×2 = 14 张，7 对
        val counts = HandRules.toCounts(hand("1111m22m33m44m55m66m"))
        assertTrue(HandRules.isSevenPairs(counts))
        assertTrue(HandRules.isLongSevenPairs(counts))

        val plain = HandRules.toCounts(hand("11m22m33m44m55m66m77m"))
        assertTrue(HandRules.isSevenPairs(plain))
        assertFalse(HandRules.isLongSevenPairs(plain))
    }

    @Test
    fun `清一色 - 只有一种花色`() {
        assertTrue(HandRules.isPureOneSuit(hand("123m456m789m123m55m")))
        assertFalse(HandRules.isPureOneSuit(hand("123m456m789m123p55p")))
        assertFalse(HandRules.isPureOneSuit(emptyList()))
    }

    // ---------- 碰杠判定 ----------

    @Test
    fun `碰 - 两张即可`() {
        assertTrue(HandRules.canPeng(hand("11m234p567p89s"), Tile(Suit.WAN, 1)))
        assertFalse(HandRules.canPeng(hand("12m234p567p89s"), Tile(Suit.WAN, 1)))
    }

    @Test
    fun `明杠 - 需要三张`() {
        assertTrue(HandRules.canMingGang(hand("111m234p567p89s"), Tile(Suit.WAN, 1)))
        assertFalse(HandRules.canMingGang(hand("11m234p567p89s"), Tile(Suit.WAN, 1)))
    }

    // ---------- 牌型基础 ----------

    @Test
    fun `血战牌库 - 108 张、无字牌、每种数字牌 4 张`() {
        val wall = Tile.sichuanWall()
        assertEquals(108, wall.size)
        assertTrue("血战到底不能有字牌", wall.none { it.isHonor })

        val counts = HandRules.toCounts(wall)
        assertEquals(HandRules.TYPE_COUNT, counts.size)
        assertTrue("27 种数字牌各 4 张", counts.take(HandRules.PLAYABLE_TYPE_COUNT).all { it == 4 })
        assertTrue("字牌恒为 0", counts.drop(HandRules.PLAYABLE_TYPE_COUNT).all { it == 0 })
    }

    @Test
    fun `牌型索引 - 与顺序一一对应`() {
        val types = Tile.allTypes()
        assertEquals(34, types.size)
        assertEquals(types, types.sortedBy { it.index })
        assertEquals(0, types.first().index)
        assertEquals(33, types.last().index)
        // 类型表仍保留字牌位（血战不发牌，但索引体系不变）
        assertTrue(types.drop(27).all { it.isHonor })
    }

    @Test
    fun `记牌法 - 连续数字要逐张解析`() {
        assertEquals(4, hand("1111m").size)
        assertEquals(14, hand("123m456m789m123p55p").size)
        assertEquals(13, hand("1111m123p456p789s").size)
        assertEquals(14, hand("11m22m33m44m55m66m77m").size)
    }
}
