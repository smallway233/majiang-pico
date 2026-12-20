package com.example.mahjongtable.p4f2c9a17.game.ai

import com.example.mahjongtable.p4f2c9a17.game.engine.Claim
import com.example.mahjongtable.p4f2c9a17.game.engine.MahjongGame
import com.example.mahjongtable.p4f2c9a17.game.engine.Phase
import com.example.mahjongtable.p4f2c9a17.game.hand
import com.example.mahjongtable.p4f2c9a17.game.model.Suit
import com.example.mahjongtable.p4f2c9a17.game.model.Tile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 血战到底 AI 的决策单测。
 *
 * 覆盖：碰（有收益会碰 / 无收益不碰）、杠（直杠优先、暗杠会做、补杠看被抢风险）、
 * 胡必胡、定缺优先、防守（不打对手的听牌张）。
 *
 * 血战里没有字牌，记牌法只用 `m`(万) `p`(筒) `s`(条)。
 */
class BasicAiTest {

    // ---------- 测试脚手架 ----------

    /**
     * 庄家固定为 0 号（骰子 1+4=5 → (5-1)%4=0）的一局，并走完 换三张 + 定缺。
     *
     * 注意：换三张会改动手牌，所以**先开局、后 [setHand]**。
     */
    private fun started(
        seed: Long = 1L,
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
        assertEquals(Phase.DISCARD, g.phase)
        assertEquals(g.dealer, g.current)
        return g
    }

    /** 直接覆盖某家手牌（测试用；不保证全局牌数守恒）。 */
    private fun setHand(g: MahjongGame, player: Int, spec: String) {
        g.hands[player].clear()
        g.hands[player].addAll(hand(spec))
    }

    /** 由庄家打出一张牌，进入 CLAIM 阶段（供 bestClaim 判定）。 */
    private fun discardAs(g: MahjongGame, spec: String, tile: Tile) {
        setHand(g, 0, spec)
        assertTrue("庄家手里必须有这张牌", g.handOf(0).contains(tile))
        assertTrue(g.discard(tile))
        assertEquals(Phase.CLAIM, g.phase)
    }

    // ---------- 碰 ----------

    @Test
    fun `碰 - 鸣完能听牌时会碰`() {
        val g = started()
        // 111m234m567p9p9p5p6p（13 张）：碰 9p 后打 6p 即听（等 9p）
        discardAs(g, "111m234m567p88p9p", Tile(Suit.TONG, 9))
        setHand(g, 1, "111m234m567p9p9p5p6p")

        assertEquals(Claim.Peng, BasicAi.bestClaim(g, 1))
    }

    @Test
    fun `碰 - 无收益且更不安全时不碰`() {
        val g = started()
        // 一整把孤张：碰完既听不了牌、也没顺出碰碰胡/清一色 → 应当过
        discardAs(g, "111m234m567p88p1p", Tile(Suit.TONG, 1))
        setHand(g, 1, "113579m2468p1p1p5p")

        assertEquals(null, BasicAi.bestClaim(g, 1))
    }

    // ---------- 杠 ----------

    @Test
    fun `杠 - 手里有三张时直杠优先于碰`() {
        val g = started()
        // 手里 5p 三张：碰也能听，但直杠有即时收益 + 补一张，分数更高
        discardAs(g, "111m234m567p88p5p", Tile(Suit.TONG, 5))
        setHand(g, 1, "111m234m567p9p5p5p5p")

        assertEquals(Claim.MingGang, BasicAi.bestClaim(g, 1))
    }

    @Test
    fun `暗杠 -手里有四张且缺门已清时会杠`() {
        val g = started() // 缺门 TIAO，手牌只有万筒 → 已清
        setHand(g, 0, "111m234m567p5p5p5p5p")

        assertTrue(BasicAi.shouldAnKong(g, 0, Tile(Suit.TONG, 5)))
    }

    @Test
    fun `暗杠 - 缺门没打完时不杠`() {
        val g = started(voids = List(4) { Suit.WAN }) // 缺门万，手里还有万
        setHand(g, 0, "111m234m567p5p5p5p5p")

        assertFalse(BasicAi.shouldAnKong(g, 0, Tile(Suit.TONG, 5)))
    }

    @Test
    fun `补杠 - 场上有对手听牌时放弃（会被抢杠胡）`() {
        val g = started(voids = List(4) { Suit.WAN })
        setHand(g, 0, "111p234s567s5p5p5p5p") // 缺门已清、手里 4 张 5p
        setHand(g, 1, "111p234s567s88s56s")   // 听牌（等 4s/7s）

        assertFalse(BasicAi.shouldBuGang(g, 0, Tile(Suit.TONG, 5)))
    }

    @Test
    fun `补杠 - 没人听牌时可以杠`() {
        val g = started(voids = List(4) { Suit.WAN })
        setHand(g, 0, "111p234s567s5p5p5p5p")
        setHand(g, 1, "13579m13579p357s") // 孤张牌，不可能听牌

        assertTrue(BasicAi.shouldBuGang(g, 0, Tile(Suit.TONG, 5)))
    }

    // ---------- 胡 ----------

    @Test
    fun `胡 - 能胡必胡`() {
        val g = started()
        // 手里 9p9p，再碰上打出来的 9p 就是 111m234m567p9p9p9p5p5p → 胡
        discardAs(g, "111m234m567p88p9p", Tile(Suit.TONG, 9))
        setHand(g, 1, "111m234m567p9p9p5p5p")

        assertEquals(Claim.Hu, BasicAi.bestClaim(g, 1))
    }

    // ---------- 定缺 ----------

    @Test
    fun `定缺 - 优先打缺门花色`() {
        val g = started() // 缺门 TIAO
        setHand(g, 0, "111m234m567p1s")

        val fromState = BasicAi.chooseDiscard(g, 0)
        val fromHand = BasicAi.chooseDiscard(g.handOf(0), g.melds[0], g.voidSuitOf(0))

        assertEquals(Suit.TIAO, fromState.suit)
        assertEquals(Suit.TIAO, fromHand.suit)
    }

    // ---------- 防守 ----------

    @Test
    fun `防守 - 不打对手的听牌张`() {
        val g = started(voids = List(4) { Suit.WAN })
        // 1 号听 4s/7s；其余两家给孤张牌，保证不会额外产生危险张
        setHand(g, 1, "111p234s567s88s56s")
        setHand(g, 2, "13579m13579p357s")
        setHand(g, 3, "2468m2468p2468s6s")
        // 0 号手里最没用的正是 4s（孤张），但它正好是 1 号的和牌张
        setHand(g, 0, "11p22p33p44p55p66p4s")

        val danger = setOf(Tile(Suit.TIAO, 4), Tile(Suit.TIAO, 7))
        val picked = BasicAi.chooseDiscard(g, 0)

        assertFalse("打出了对手的和牌张：$picked", picked in danger)
        // 没有危险张可打时的基准行为也顺带锁住（用无对手听牌的对照局）
        val safe = started(voids = List(4) { Suit.WAN })
        setHand(safe, 0, "11p22p33p44p55p66p4s")
        setHand(safe, 1, "13579m13579p357s")
        assertEquals(Suit.TIAO, BasicAi.chooseDiscard(safe, 0).suit)
    }
}
