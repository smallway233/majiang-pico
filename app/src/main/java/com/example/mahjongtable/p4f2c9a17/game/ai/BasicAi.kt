package com.example.mahjongtable.p4f2c9a17.game.ai

import com.example.mahjongtable.p4f2c9a17.game.engine.Claim
import com.example.mahjongtable.p4f2c9a17.game.engine.MahjongGame
import com.example.mahjongtable.p4f2c9a17.game.engine.Meld
import com.example.mahjongtable.p4f2c9a17.game.engine.effectiveTiles
import com.example.mahjongtable.p4f2c9a17.game.model.Suit
import com.example.mahjongtable.p4f2c9a17.game.model.Tile
import com.example.mahjongtable.p4f2c9a17.game.rules.HandRules
import kotlin.math.abs

/**
 * 保守型 AI：够用来跑通单机对局与自动化测试，不追求牌力。
 *
 * 血战到底策略：
 * - 出牌：**先把定缺的花色打干净**（缺门不清不能碰/杠/胡），再按「最没用」的那张打
 * - 鸣牌：只在**鸣完仍听牌**（且缺门已清）时才碰/杠，否则过；胡牌必胡
 */
object BasicAi {

    /**
     * 选一张打出的牌。
     *
     * @param hand 当前手牌
     * @param melds 已有的副露（只影响展示，不参与打牌评估）
     * @param voidSuit 该玩家定的缺门；给定时优先把缺门花色打干净
     */
    fun chooseDiscard(hand: List<Tile>, melds: List<Meld> = emptyList(), voidSuit: Suit? = null): Tile {
        require(hand.isNotEmpty()) { "手牌为空" }
        val counts = HandRules.toCounts(hand)

        // 定缺优先：缺门的牌无论长什么样都要先处理掉
        if (voidSuit != null) {
            val voidTiles = hand.filter { it.suit == voidSuit }
            if (voidTiles.isNotEmpty()) {
                return voidTiles
                    .distinctBy { it.index }
                    .minWithOrNull(compareBy({ usefulness(counts, it.index) }, { -it.index }))
                    ?: voidTiles.first()
            }
        }

        return hand
            .distinctBy { it.index }
            .minWithOrNull(compareBy({ usefulness(counts, it.index) }, { -it.index }))
            ?: hand.first()
    }

    /**
     * 对最近打出的牌，AI 决定是否鸣牌。
     *
     * @return 要执行的鸣牌；null 表示过。
     */
    fun bestClaim(game: MahjongGame, player: Int): Claim? {
        val claims = game.claimsFor(player)
        if (claims.isEmpty()) return null

        // 胡牌无脑要
        claims.firstOrNull { it is Claim.Hu }?.let { return it }

        val hand = game.handOf(player)
        val effectiveMelds = game.melds[player].flatMap { it.effectiveTiles }
        val discarded = game.lastDiscard ?: return null

        for (claim in claims) {
            val remaining = applyClaimToHand(hand, claim, discarded) ?: continue
            // 杠：扣 3 张后补 1 张，净手牌不变，直接用剩余手牌判听；
            // 碰/吃：扣完还要打一张，所以逐张试打
            val candidates: List<List<Tile>> = when (claim) {
                is Claim.MingGang -> listOf(remaining)
                else -> remaining.map { remaining - it }
            }
            val canTenpaiAfter = candidates.any { after ->
                after.size + effectiveMelds.size == HandRules.WINNING_SIZE - 1 &&
                    HandRules.isTenpai(effectiveMelds + after, game.voidSuitOf(player))
            }
            if (canTenpaiAfter) return claim
        }
        return null
    }

    /** 把鸣牌消耗的手牌扣掉，返回剩余手牌（鸣牌不合法返回 null）。 */
    private fun applyClaimToHand(hand: List<Tile>, claim: Claim, discarded: Tile): List<Tile>? {
        val remaining = hand.toMutableList()
        val consume: List<Tile> = when (claim) {
            is Claim.Peng -> List(2) { discarded }
            is Claim.MingGang -> List(3) { discarded }
            is Claim.Chi -> listOf(claim.tiles.first, claim.tiles.second)
            is Claim.Hu -> return null
        }
        for (tile in consume) {
            val idx = remaining.indexOfFirst { it == tile }
            if (idx < 0) return null
            remaining.removeAt(idx)
        }
        return remaining
    }

    /**
     * 牌的「有用度」：越大越该留在手里。
     *
     * - 成对/成刻价值最高
     * - 数字牌看邻张支持（隔一张也算搭子）
     * - 孤张字牌最该打
     */
    private fun usefulness(counts: IntArray, index: Int): Int {
        var score = counts[index] * 10
        if (index < 27) {
            val suitBase = (index / 9) * 9
            val rank = index % 9
            for (delta in intArrayOf(-2, -1, 1, 2)) {
                val j = index + delta
                if (j < suitBase || j >= suitBase + 9) continue
                score += counts[j] * (if (abs(delta) == 1) 6 else 3)
            }
            if (rank == 0 || rank == 8) score -= 2 // 幺九稍弱
        } else if (counts[index] == 1) {
            score -= 6 // 孤张字牌
        }
        return score
    }
}
