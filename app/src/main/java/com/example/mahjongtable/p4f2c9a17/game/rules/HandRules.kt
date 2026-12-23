package com.example.mahjongtable.p4f2c9a17.game.rules

import com.example.mahjongtable.p4f2c9a17.game.model.Suit
import com.example.mahjongtable.p4f2c9a17.game.model.Tile

/**
 * 麻将核心规则：胡牌判定、听牌（待牌）判定、七对判定。
 *
 * 纯函数、无状态、不依赖 Android，可在 JVM 上单元测试。
 *
 * 成都血战到底的胡牌牌型（108 张、无字牌、无花牌）：
 * - 标准型：4 组面子（顺子/刻子/杠）+ 1 对将
 * - 七对：7 个互不相同的对子
 * - **附加前提**：缺门已打完，即整副牌（含副露）只剩**两门以内**花色
 */
object HandRules {

    /** 计数数组长度（含字牌位，血战里字牌恒为 0；保持 34 以兼容既有数组分配）。 */
    const val TYPE_COUNT = 34

    /** 血战到底实际可玩的牌型数：27 张数字牌（无字牌）。 */
    const val PLAYABLE_TYPE_COUNT = 27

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

    /**
     * 七对：7 个对子。
     *
     * 某种牌出现 **4 次**时算两对（即"龙七对"），因此这里一并接受，
     * 用 [isLongSevenPairs] 区分是否为龙七对。
     */
    fun isSevenPairs(counts: IntArray): Boolean {
        if (counts.sum() != WINNING_SIZE) return false
        var pairs = 0
        for (count in counts) {
            when (count) {
                0 -> Unit
                2 -> pairs++
                4 -> pairs += 2
                else -> return false
            }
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
     *
     * 血战到底口径：只考虑 27 种数字牌，且必须满足**两门以内**（缺门已打完）才叫听。
     * 若手牌本身已经胡牌，返回空列表。
     *
     * @param typeCount 计数牌型数：27 = 无字牌（四川），34 = 含字牌（广东）
     * @param bloodRules 是否附加「两门以内」前提（需定缺的玩法为 true）
     */
    fun winningWaits(
        hand: Collection<Tile>,
        typeCount: Int = PLAYABLE_TYPE_COUNT,
        bloodRules: Boolean = true,
    ): List<Tile> {
        if (hand.size != WINNING_SIZE - 1) return emptyList()
        if (hand.any { it.index >= typeCount }) return emptyList() // 字牌局外不该出现的牌
        val counts = toCounts(hand)
        return (0 until typeCount)
            .asSequence()
            .filter { counts[it] < 4 } // 牌池里还剩这张牌才可能摸到
            .map { Tile.fromIndex(it) }
            .filter { !bloodRules || isBloodWinningHand(hand + it) }
            .filter { bloodRules || isWinningHand(hand + it) }
            .distinctBy { it.index }
            .sortedBy { it.index }
            .toList()
    }

    /** 手牌是否听牌（至少有一张待牌）。 */
    fun isTenpai(hand: Collection<Tile>): Boolean = winningWaits(hand).isNotEmpty()

    /**
     * 按牌型集/两门前提判定听牌：广东推倒胡用 34 型且不加两门前提。
     */
    fun isTenpai(
        hand: Collection<Tile>,
        typeCount: Int,
        bloodRules: Boolean,
    ): Boolean = winningWaits(hand, typeCount, bloodRules).isNotEmpty()

    /**
     * 缺门约束下的听牌：缺门花色还没打干净，就不算听（不能胡）。
     *
     * @param voidSuit 该玩家定的缺门；null 表示还没定缺（不做限制）
     */
    fun isTenpai(hand: Collection<Tile>, voidSuit: Suit?): Boolean {
        if (voidSuit != null && hand.any { it.suit == voidSuit }) return false
        return isTenpai(hand)
    }

    /**
     * 整副牌（含副露）是否只剩**两门以内**花色 —— 血战到底胡牌的附加前提，
     * 也就是"缺门已经打完"。
     */
    fun hasAtMostTwoSuits(tiles: Collection<Tile>): Boolean =
        tiles.asSequence().map { it.suit }.distinct().count() <= 2

    /** 胡牌判定 + 两门前提（血战到底的完整胡牌条件）。 */
    fun isBloodWinningHand(tiles: Collection<Tile>): Boolean =
        isWinningHand(tiles) && hasAtMostTwoSuits(tiles)

    /**
     * 是否全部由**刻子**组成（碰碰胡的暗手部分）。
     *
     * 副露在血战里只可能是碰/杠（不能吃），天然都是刻子，因此只需检查暗手：
     * 任选一个对子做将后，剩余每种牌的张数都必须是 3 的倍数。
     */
    fun isAllTriplets(counts: IntArray): Boolean {
        for (i in counts.indices) {
            if (counts[i] < 2) continue
            val rest = counts.copyOf()
            rest[i] -= 2
            if (rest.all { it % 3 == 0 }) return true
        }
        return false
    }

    /** 龙七对：七对且其中至少一种牌出现 4 次（一个四张算两对）。 */
    fun isLongSevenPairs(counts: IntArray): Boolean =
        isSevenPairs(counts) && counts.any { it == 4 }

    /** 清一色：整副牌只有一种花色。 */
    fun isPureOneSuit(tiles: Collection<Tile>): Boolean =
        tiles.isNotEmpty() && tiles.asSequence().map { it.suit }.distinct().count() == 1

    /** 手里是否有两张与 [tile] 相同（可碰）。 */
    fun canPeng(hand: Collection<Tile>, tile: Tile): Boolean = toCounts(hand)[tile.index] >= 2

    /** 手里是否有三张与 [tile] 相同（可明杠）。 */
    fun canMingGang(hand: Collection<Tile>, tile: Tile): Boolean = toCounts(hand)[tile.index] >= 3

    /**
     * [hand] 与 [tile] 组成的全部顺子搭子（吃用），每组是手牌里的两张。
     *
     * 只考虑同花色数字牌：顺子 [start, start+1, start+2]（1..7 开头），打出的 tile 必须在其中。
     */
    fun chiOptions(hand: Collection<Tile>, tile: Tile): List<Pair<Tile, Tile>> {
        if (tile.isHonor) return emptyList()
        val options = mutableListOf<Pair<Tile, Tile>>()
        for (start in 1..7) {
            if (tile.rank !in start..start + 2) continue
            val needed = listOf(start, start + 1, start + 2).filterNot { it == tile.rank }
            if (needed.size != 2) continue
            val a = hand.firstOrNull { it.suit == tile.suit && it.rank == needed[0] } ?: continue
            val b = hand.firstOrNull { it.suit == tile.suit && it.rank == needed[1] } ?: continue
            options += Pair(a, b)
        }
        return options
    }
}
