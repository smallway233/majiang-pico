package com.example.mahjongtable.p4f2c9a17.game.rules

import com.example.mahjongtable.p4f2c9a17.game.hand
import com.example.mahjongtable.p4f2c9a17.game.model.Suit
import com.example.mahjongtable.p4f2c9a17.game.model.Tile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HandRulesTest {

    // ---------- 胡牌判定 ----------

    @Test
    fun `标准型 - 顺子加将 - 胡牌`() {
        // 123m 456m 789m 123p 55p
        assertTrue(HandRules.isWinningHand(hand("123m456m789m123p55p")))
    }

    @Test
    fun `标准型 - 全刻子加将 - 胡牌`() {
        // 111m 222m 333m 444m 55p
        assertTrue(HandRules.isWinningHand(hand("111m222m333m444m55p")))
    }

    @Test
    fun `标准型 - 混合顺子刻子 - 胡牌`() {
        // 111m 234m 567m 123s 99s
        assertTrue(HandRules.isWinningHand(hand("111m234m567m123s99s")))
    }

    @Test
    fun `字牌做将 - 胡牌`() {
        // 123m 456m 789m 123p 中中
        assertTrue(HandRules.isWinningHand(hand("123m456m789m123p55z")))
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
        // 123m 456m 789m 123p + 1p2p（不是对子）
        assertFalse(HandRules.isWinningHand(hand("123m456m789m123p12p")))
    }

    @Test
    fun `七对 - 胡牌`() {
        assertTrue(HandRules.isWinningHand(hand("11m22m33m44m55m66m77m")))
    }

    @Test
    fun `七对 - 混合花色 - 胡牌`() {
        assertTrue(HandRules.isWinningHand(hand("11m22m33p44p55s66s77z")))
    }

    @Test
    fun `七对 - 有散牌 - 不胡`() {
        // 123m 456m 789m + 7p8p（两个单张）
        assertFalse(HandRules.isWinningHand(hand("11m22m33m44m55m66m78p")))
    }

    @Test
    fun `同一张牌出现四张以上 - 不胡`() {
        // 1111m 22m 33m 44m 55m：4 张 1m 无法拆成 4 面子 + 将
        assertFalse(HandRules.isWinningHand(hand("1111m22m33m44m55m")))
    }

    // ---------- 听牌判定 ----------

    @Test
    fun `听牌 - 单骑听将`() {
        // 123m 456m 789m 123p 5p → 听 5p
        val waits = HandRules.winningWaits(hand("123m456m789m123p5p"))
        assertEquals(listOf(Tile(Suit.TONG, 5)), waits)
    }

    @Test
    fun `听牌 - 双面听`() {
        // 123m 456m 789m 11p 56p → 听 4p、7p
        val waits = HandRules.winningWaits(hand("123m456m789m11p56p"))
        assertEquals(listOf(Tile(Suit.TONG, 4), Tile(Suit.TONG, 7)), waits)
    }

    @Test
    fun `听牌 - 七对单吊`() {
        // 11m 22m 33m 44m 55m 66m 7p → 听 7p
        val waits = HandRules.winningWaits(hand("11m22m33m44m55m66m7p"))
        assertEquals(listOf(Tile(Suit.TONG, 7)), waits)
    }

    @Test
    fun `听牌 - 已胡的手牌没有待牌`() {
        val waits = HandRules.winningWaits(hand("123m456m789m123p55p"))
        assertTrue(waits.isEmpty())
    }

    @Test
    fun `未听牌 - 返回空`() {
        // 123m 456m 789m 13p 56s：4 张散牌凑不出「一副面子 + 一对」
        assertTrue(HandRules.winningWaits(hand("123m456m789m13p56s")).isEmpty())
        assertFalse(HandRules.isTenpai(hand("123m456m789m13p56s")))
    }

    @Test
    fun `不是 13 张 - 不做听牌判定`() {
        assertTrue(HandRules.winningWaits(hand("123m456m789m123p")).isEmpty())
        assertTrue(HandRules.winningWaits(hand("123m456m789m123p55p")).isEmpty())
        assertTrue(HandRules.winningWaits(emptyList()).isEmpty())
    }

    // ---------- 吃碰杠判定 ----------

    @Test
    fun `吃 - 三种搭子都能凑`() {
        // 手里 12m，打出 3m → 只能用 1m2m
        val options = HandRules.chiOptions(hand("12m5566p"), Tile(Suit.WAN, 3))
        assertEquals(listOf(Tile(Suit.WAN, 1) to Tile(Suit.WAN, 2)), options)
    }

    @Test
    fun `吃 - 嵌张`() {
        // 手里 1m3m，打出 2m → (1m,3m)
        val options = HandRules.chiOptions(hand("13m5566p"), Tile(Suit.WAN, 2))
        assertEquals(listOf(Tile(Suit.WAN, 1) to Tile(Suit.WAN, 3)), options)
    }

    @Test
    fun `吃 - 边张`() {
        // 手里 8m9m，打出 7m → (8m,9m)
        val options = HandRules.chiOptions(hand("89m5566p"), Tile(Suit.WAN, 7))
        assertEquals(listOf(Tile(Suit.WAN, 8) to Tile(Suit.WAN, 9)), options)
    }

    @Test
    fun `吃 - 字牌不能吃`() {
        assertTrue(HandRules.chiOptions(hand("12m5566p"), Tile(Suit.HONOR, 1)).isEmpty())
    }

    @Test
    fun `吃 - 手里没有搭子`() {
        assertTrue(HandRules.chiOptions(hand("12m5566p"), Tile(Suit.TONG, 9)).isEmpty())
    }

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
    fun `一副牌 - 136 张、每种 4 张`() {
        val wall = Tile.fullWall()
        assertEquals(136, wall.size)
        val counts = HandRules.toCounts(wall)
        assertEquals(Tile.allTypes().size, counts.size)
        assertTrue(counts.all { it == 4 })
        assertEquals(34, counts.size)
    }

    @Test
    fun `牌型索引 - 与顺序一一对应`() {
        val types = Tile.allTypes()
        assertEquals(34, types.size)
        assertEquals(types, types.sortedBy { it.index })
        assertEquals(0, types.first().index)
        assertEquals(33, types.last().index)
        // 字牌不可吃
        assertTrue(types.drop(27).all { it.isHonor })
    }

    @Test
    fun `记牌法 - 连续数字要逐张解析`() {
        // 1111m 是四张一万，不是一张
        assertEquals(4, hand("1111m").size)
        assertEquals(14, hand("123m456m789m123p55p").size)
        assertEquals(13, hand("1111m123p456p789s").size)
        assertEquals(14, hand("11m22m33m44m55m66m77m").size)
    }
}
