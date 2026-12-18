package com.example.mahjongtable.p4f2c9a17.game.rules

import com.example.mahjongtable.p4f2c9a17.game.model.Tile

/**
 * 麻将核心规则：胡牌判定、听牌（待牌）判定、七对判定。
 *
 * 纯函数、无状态、不依赖 Android，可在 JVM 上单元测试。
 *
 * 胡牌牌型（136 张、无花牌）：
 * - 标准型：4 组面子（顺子/刻子）+ 1 对将
 * - 七对：7 个互不相同的对子
 */
object HandRules {

    /** 牌型总数：27 张数字牌 + 7 张字牌。 */
    const val TYPE_COUNT = 34

    /** 标准胡牌需要的张数：4 组面子 + 1 对将。 */
    const val WINNING_SIZE = 14

    /** 把牌列表转成 34 长度的计数数组。 */
    fun toCounts(tiles: Collection<Tile>): IntArray {
        val counts = IntArray(TYPE_COUNT)
        for (tile in tiles) counts[tile.index]++
        return counts
    }

    /**
     * 是否是胡牌（14 张）。
     *
     * 手牌张数必须是 `3n + 2`，先试七对，再试「对子 + 4 组面子」的标准分解。
     */
    fun isWinningHand(tiles: Collection<Tile>): Boolean {
        if (tiles.size != WINNING_SIZE) return false
        val counts = toCounts(tiles)
        if (counts.any { it > 4 }) return false
        if (isSevenPairs(counts)) return true
        return hasFourSetsAndPair(counts)
    }

    /** 七对：恰好 7 个对子（每种牌型出现且仅出现 2 次）。 */
    fun isSevenPairs(counts: IntArray): Boolean {
        if (counts.sum() != WINNING_SIZE) return false
        var pairs = 0
        for (count in counts) {
            if (count == 0) continue
            if (count != 2) return false
            pairs++
        }
        return pairs == 7
    }

    /** 标准型：尝试每一种「对子做将」，剩下的牌能否全部拆成面子。 */
    private fun hasFourSetsAndPair(counts: IntArray): Boolean {
        for (i in 0 until TYPE_COUNT) {
            if (counts[i] < 2) continue
            counts[i] -= 2
            val ok = decomposeSets(counts)
            counts[i] += 2
            if (ok) return true
        }
        return false
    }

    /**
     * 贪心递归分解：取最小索引的牌，优先当刻子，数字牌也可当顺子的头。
     * 每条分支结束都恢复现场，因此调用后 [counts] 保持不变。
     */
    private fun decomposeSets(counts: IntArray): Boolean {
        var i = 0
        while (i < TYPE_COUNT && counts[i] == 0) i++
        if (i == TYPE_COUNT) return true // 全部分解完毕

        // 刻子
        if (counts[i] >= 3) {
            counts[i] -= 3
            val ok = decomposeSets(counts)
            counts[i] += 3
            if (ok) return true
        }

        // 顺子（只有数字牌，且不是 7/8/9 开头）
        val rank = i % 9
        if (i < 27 && rank <= 6 && counts[i + 1] > 0 && counts[i + 2] > 0) {
            counts[i]--
            counts[i + 1]--
            counts[i + 2]--
            val ok = decomposeSets(counts)
            counts[i]++
            counts[i + 1]++
            counts[i + 2]++
            if (ok) return true
        }

        return false
    }

    /**
     * 听牌判定：给 13 张手牌，返回所有能让它胡牌的牌型（已按 index 排序、去重）。
     * 若手牌本身已经胡牌，返回空列表。
     */
    fun winningWaits(hand: Collection<Tile>): List<Tile> {
        if (hand.size != WINNING_SIZE - 1) return emptyList()
        val counts = toCounts(hand)
        return (0 until TYPE_COUNT)
            .asSequence()
            .filter { counts[it] < 4 } // 牌池里还剩这张牌才可能摸到
            .map { Tile.fromIndex(it) }
            .filter { isWinningHand(hand + it) }
            .distinctBy { it.index }
            .sortedBy { it.index }
            .toList()
    }

    /** 手牌是否听牌（至少有一张待牌）。 */
    fun isTenpai(hand: Collection<Tile>): Boolean = winningWaits(hand).isNotEmpty()

    /**
     * 单张牌能否和手牌组成顺子/刻子，返回可用的另外两张（用于吃/碰判定）。
     * 只返回手牌里实际存在的组合。
     */
    fun chiOptions(hand: Collection<Tile>, tile: Tile): List<Pair<Tile, Tile>> {
        if (tile.isHonor) return emptyList()
        val counts = toCounts(hand)
        val options = mutableListOf<Pair<Tile, Tile>>()
        val r = tile.rank
        // (r-2, r-1)
        if (r >= 3) {
            val a = Tile(tile.suit, r - 2)
            val b = Tile(tile.suit, r - 1)
            if (counts[a.index] > 0 && counts[b.index] > 0) options += a to b
        }
        // (r-1, r+1)
        if (r in 2..8) {
            val a = Tile(tile.suit, r - 1)
            val b = Tile(tile.suit, r + 1)
            if (counts[a.index] > 0 && counts[b.index] > 0) options += a to b
        }
        // (r+1, r+2)
        if (r <= 7) {
            val a = Tile(tile.suit, r + 1)
            val b = Tile(tile.suit, r + 2)
            if (counts[a.index] > 0 && counts[b.index] > 0) options += a to b
        }
        return options
    }

    /** 手里是否有两张与 [tile] 相同（可碰）。 */
    fun canPeng(hand: Collection<Tile>, tile: Tile): Boolean = toCounts(hand)[tile.index] >= 2

    /** 手里是否有三张与 [tile] 相同（可明杠）。 */
    fun canMingGang(hand: Collection<Tile>, tile: Tile): Boolean = toCounts(hand)[tile.index] >= 3
}
