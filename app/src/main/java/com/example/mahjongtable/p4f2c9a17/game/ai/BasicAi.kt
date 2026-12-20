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
 * 血战到底 AI：**按收益评估决定鸣牌**，而不是"只在鸣完能听牌时才碰"。
 *
 * 策略（按优先级）：
 * 1. **胡必胡** —— 点炮 / 自摸 / 抢杠胡（抢杠挂起时 `claimsFor` 只会返回 [Claim.Hu]）
 * 2. **定缺优先** —— 缺门花色的牌先打干净；缺门未清时不给碰/杠建议（规则层也强制）
 * 3. **碰**：算收益分 —— 能听牌是最大收益；顺出碰碰胡/清一色有方向收益；
 *    未听牌就鸣牌要付"手牌变少、防御变弱"的代价 → **无收益且更不安全就不碰**
 * 4. **杠**：直杠收益最高（引杠者付钱 + 补一张）；暗杠不可抢、收益确定；
 *    **补杠可被抢** → 场上有对手听牌时放弃
 * 5. **防守**（[chooseDiscard] 带牌局态的重载）：自己要打的牌若正好是某听牌对手的和牌张 → 换打安全张
 *
 * 阈值是启发式的，测试用具体牌型锁住行为（见 `BasicAiTest`）。
 */
object BasicAi {

    // ---- 鸣牌收益参数（可读阈值，测试依赖其相对大小）----

    /** 鸣牌收益阈值：得分低于此就过。 */
    const val CLAIM_THRESHOLD = 25

    /** 打完就能听牌的基准分。 */
    private const val SCORE_TENPAI = 100

    /** 每多一张听牌张的加分（听得越宽越值得）。 */
    private const val SCORE_WAIT = 3

    /** 顺出「碰碰胡」方向的加分（牌基本都在对/刻里）。 */
    private const val SCORE_ALL_TRIPLETS = 40

    /** 顺出「清一色」方向的加分。 */
    private const val SCORE_PURE_ONE_SUIT = 40

    /** 未听牌就鸣牌的固定代价：手牌变少、防御变弱。 */
    private const val COST_NOT_TENPAI = -10

    /** 直杠：即时收益（引杠者付钱）+ 杠后补一张，优先级高于同局面的碰。 */
    private const val SCORE_MING_GANG = 150

    // ------------------------------------------------------------------

    /**
     * 选一张打出的牌（**无牌局态**版本，只看自己的手牌）。
     *
     * @param hand 当前手牌
     * @param melds 已有的副露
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
     * 选一张打出的牌（**带牌局态**版本）：在 [chooseDiscard] 的基础上加**防守**。
     *
     * 若"最没用的那张"正好是某个听牌对手的和牌张，就改打**安全张**；
     * 手里全是危险张时只能照常打。
     */
    fun chooseDiscard(game: MahjongGame, player: Int): Tile {
        val hand = game.handOf(player)
        require(hand.isNotEmpty()) { "手牌为空" }
        val base = chooseDiscard(hand, game.melds[player], game.voidSuitOf(player))

        val danger = opponentWaitingTiles(game, player)
        if (base !in danger) return base

        // 避让：在非危险张里挑"最没用"的
        val safe = hand.filter { it !in danger }
        if (safe.isEmpty()) return base
        val counts = HandRules.toCounts(hand)
        return safe
            .distinctBy { it.index }
            .minWithOrNull(compareBy({ usefulness(counts, it.index) }, { -it.index }))
            ?: base
    }

    /**
     * 对最近打出的牌，AI 决定是否鸣牌（碰 / 直杠 / 胡；血战禁吃）。
     *
     * @return 要执行的鸣牌；null 表示过。
     */
    fun bestClaim(game: MahjongGame, player: Int): Claim? {
        val claims = game.claimsFor(player)
        if (claims.isEmpty()) return null

        // 1) 胡必胡（点炮 / 自摸 / 抢杠胡）
        claims.firstOrNull { it is Claim.Hu }?.let { return it }

        // 2) 定缺没清不能碰/杠（规则层已挡，这里兜底，避免给出无效建议）
        val void = game.voidSuitOf(player)
        if (void != null && !game.isVoidCleared(player)) return null

        var best: Claim? = null
        var bestScore = Int.MIN_VALUE
        for (claim in claims) {
            if (claim is Claim.Chi) continue // 血战禁吃
            val score = claimScore(game, player, claim)
            if (score > bestScore) {
                bestScore = score
                best = claim
            }
        }
        return if (best != null && bestScore >= CLAIM_THRESHOLD) best else null
    }

    /**
     * 补杠（面下杠）要不要做。
     *
     * **补杠可被抢**：抢杠胡会让杠失效还要赔钱。只要场上还有对手听牌，
     * 就有被抢风险 → 放弃；牌墙空了补不出牌也放弃。
     */
    fun shouldBuGang(game: MahjongGame, player: Int, tile: Tile): Boolean {
        val void = game.voidSuitOf(player)
        if (void != null && !game.isVoidCleared(player)) return false
        if (game.wall.isEmpty()) return false
        if (game.handOf(player).count { it == tile } < 4) return false
        return opponentWaitingTiles(game, player).isEmpty()
    }

    /**
     * 暗杠要不要做。
     *
     * 暗杠**不可被抢**、且向其余未胡玩家收钱，收益确定 —— 只要手里真有四张、
     * 牌墙还有牌、定缺已清，就做。
     */
    fun shouldAnKong(game: MahjongGame, player: Int, tile: Tile): Boolean {
        val void = game.voidSuitOf(player)
        if (void != null && !game.isVoidCleared(player)) return false
        if (game.wall.isEmpty()) return false
        return game.handOf(player).count { it == tile } >= 4
    }

    // ---- 内部评估 ----

    /** 场上所有"还没胡、且正在听牌"的对手的和牌张。 */
    private fun opponentWaitingTiles(game: MahjongGame, player: Int): Set<Tile> =
        (0 until game.playerCount)
            .filter { it != player && it !in game.winners && game.isTenpai(it) }
            .flatMap { game.waitsFor(it) }
            .toSet()

    /** 一次鸣牌的收益分。 */
    private fun claimScore(game: MahjongGame, player: Int, claim: Claim): Int {
        val hand = game.handOf(player)
        val void = game.voidSuitOf(player)
        val discarded = game.lastDiscard ?: return Int.MIN_VALUE
        val remaining = applyClaimToHand(hand, claim, discarded) ?: return Int.MIN_VALUE

        // 鸣完多出的一组（碰=3 张、杠=4 张，按胡牌口径都算 3 张）
        val newMelds = game.melds[player].flatMap { it.effectiveTiles } + meldTilesFor(claim, discarded)

        // 杠不用再打一张；碰要打一张 → 逐张试打，取最好的结果
        val candidates: List<List<Tile>> = when (claim) {
            is Claim.MingGang -> listOf(remaining)
            else -> remaining.map { remaining - it }
        }

        var best = Int.MIN_VALUE
        for (after in candidates) {
            // 鸣完 + 打完必须正好 13 张（4 组面子 + 一对将的"还差一张"形态）
            if (after.size + newMelds.size != HandRules.WINNING_SIZE - 1) continue
            val full = newMelds + after
            if (HandRules.isTenpai(full, void)) {
                best = maxOf(best, SCORE_TENPAI + waitCount(full, void) * SCORE_WAIT)
            } else {
                var score = COST_NOT_TENPAI
                if (isAllTripletsDirection(full)) score += SCORE_ALL_TRIPLETS
                if (HandRules.isPureOneSuit(full)) score += SCORE_PURE_ONE_SUIT
                best = maxOf(best, score)
            }
        }
        // 形状不合法（例如手里根本凑不出 13 张）
        if (best == Int.MIN_VALUE) return Int.MIN_VALUE

        return if (claim is Claim.MingGang) maxOf(best, SCORE_MING_GANG) else best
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

    /** 这次鸣牌新增的那组面子（碰/杠）。 */
    private fun meldTilesFor(claim: Claim, tile: Tile): List<Tile> = when (claim) {
        is Claim.Peng -> Meld.Peng(List(3) { tile }).effectiveTiles
        is Claim.MingGang -> Meld.Gang(List(4) { tile }).effectiveTiles
        else -> emptyList()
    }

    /** 听牌张数（扣掉缺门 —— 缺门没清不能胡）。 */
    private fun waitCount(full: List<Tile>, voidSuit: Suit?): Int {
        if (!HandRules.hasAtMostTwoSuits(full)) return 0
        return HandRules.winningWaits(full).count { it.suit != voidSuit }
    }

    /**
     * 是否在往「碰碰胡」方向走：≥70% 的牌已经成对/成刻。
     * （血战里碰碰胡是常见大牌，值得为它鸣牌。）
     */
    private fun isAllTripletsDirection(full: List<Tile>): Boolean {
        val counts = HandRules.toCounts(full)
        // IntArray 没有带 selector 的 sum()（那是 Iterable 的），用 fold 累加
        val grouped = counts.fold(0) { acc, n -> acc + (if (n >= 2) n else 0) }
        return grouped * 10 >= full.size * 7
    }

    /**
     * 牌的「有用度」：越大越该留在手里。
     *
     * - 成对/成刻价值最高
     * - 数字牌看邻张支持（隔一张也算搭子）
     * - 孤张最该打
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
