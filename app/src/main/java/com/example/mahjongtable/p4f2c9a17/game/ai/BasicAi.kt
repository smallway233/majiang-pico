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
 * 单机对手 AI。
 *
 * **血战到底策略**（TODO-2：从"几乎不鸣牌"升级为按收益决策）：
 *
 * - **出牌**：先把定缺花色打干净；其余按「最没用」打；[chooseDiscardWithRisk] 额外避开已听对手的听口
 * - **鸣牌**（[bestClaim]）：按**收益评分**取分最高且过阈值的鸣牌，不再"只在能听牌时才鸣"
 *   - 胡必胡（含抢杠胡 —— 规则层在抢杠挂起时只给 `Claim.Hu`）
 *   - 碰：听牌 +60、碰碰胡/清一色方向各 +45；碰后没听 −30（手牌变少、防御变弱）
 *   - 直杠：即时收益（引杠者付钱）+45
 *   - 把现成听口打没了 −60（宁可不鸣）
 * - **补杠**（[bestBuKong]）：缺门已清 **且场上没有已听对手** 才补（补杠可被抢杠）
 * - **暗杠**（[bestAnKong]）：缺门已清、**且自己没在听牌** 才暗杠（不可抢、收三家）
 *
 * ⚠️ 防守判断读了对手手牌（`waitsFor`）—— 这是**上帝视角**。本项目是"玩家 vs 3 个 AI"的
 * 单机娱乐局，用它换"AI 不会随手点炮"的体验；若要改成公平对局，把 [dangerMap] 换成
 * 基于牌河/副露的推断即可，评分逻辑不用动。
 */
object BasicAi {

    /** 鸣牌收益阈值：得分低于此分宁可过（"不要为了碰而碰"）。 */
    const val CLAIM_THRESHOLD = 10

    // ---- 收益/成本常数（改这些就能整体调 AI 的激进程度）----
    private const val TENPAI_BONUS = 60           // 鸣完听牌
    private const val TENPAI_WAIT_PER = 5         // 每多一个听口
    private const val PATTERN_BONUS = 45          // 碰碰胡方向 / 清一色方向（可叠加）
    private const val KONG_MONEY_BONUS = 45       // 直杠的即时收益（引杠者付钱）
    private const val PENG_DEFENSE_COST = 30      // 碰完没听：手牌变少、防御变弱
    private const val BREAK_TENPAI_COST = 60      // 把现成听口打没了

    // ---------------------------------------------------------------- 出牌

    /**
     * 选一张打出的牌（**不带风险评估**，签名保持兼容）。
     *
     * @param hand 当前手牌
     * @param melds 已有副露（不参与评估，仅保持签名兼容）
     * @param voidSuit 定的缺门；给定时**先把缺门花色打干净**（缺门不清不能碰/杠/胡）
     */
    fun chooseDiscard(hand: List<Tile>, melds: List<Meld> = emptyList(), voidSuit: Suit? = null): Tile {
        require(hand.isNotEmpty()) { "手牌为空" }
        val counts = HandRules.toCounts(hand)
        val pool = voidPool(hand, voidSuit) ?: hand
        return pool
            .distinctBy { it.index }
            .minWithOrNull(compareBy({ usefulness(counts, it.index) }, { -it.index }))
            ?: hand.first()
    }

    /**
     * **带风险评估**的出牌：优先打缺门；同池里优先打「没有对手在等」的牌。
     *
     * 供场景侧调用（场景目前传的是 [chooseDiscard]，换成本方法即可获得防守能力）。
     *
     * @return 打出的牌
     */
    fun chooseDiscardWithRisk(game: MahjongGame, player: Int): Tile {
        val hand = game.handOf(player)
        require(hand.isNotEmpty()) { "手牌为空" }
        val voidSuit = game.voidSuitOf(player)
        val counts = HandRules.toCounts(hand)
        val pool = voidPool(hand, voidSuit) ?: hand
        val danger = dangerMap(game, player)
        if (danger.isEmpty()) {
            return pool.distinctBy { it.index }
                .minWithOrNull(compareBy({ usefulness(counts, it.index) }, { -it.index }))
                ?: hand.first()
        }
        // 同池内：先按"被几家等"升序（0 最安全），再按有用度由低到高
        return pool.distinctBy { it.index }.minWithOrNull(
            compareBy(
                { danger[it.index] ?: 0 },
                { usefulness(counts, it.index) },
                { -it.index },
            ),
        ) ?: hand.first()
    }

    /** 缺门还没打干净 → 池子限定为缺门花色；否则返回 null 表示不限池。 */
    private fun voidPool(hand: List<Tile>, voidSuit: Suit?): List<Tile>? {
        if (voidSuit == null) return null
        val voidTiles = hand.filter { it.suit == voidSuit }
        return voidTiles.ifEmpty { null }
    }

    /**
     * 危险牌表：`牌型索引 -> 有几家在等这张`。
     *
     * 只统计**还没胡**的对手（血战里胡了的退出摸打，不会再点你）。
     * 依赖 [MahjongGame.waitsFor]，即上面说的上帝视角。
     */
    private fun dangerMap(game: MahjongGame, player: Int): Map<Int, Int> {
        val map = mutableMapOf<Int, Int>()
        for (other in 0 until game.playerCount) {
            // 血战里胡了的退出摸打、不会再点你；血流成河里胡了的继续玩，危险照旧
            if (other == player || (other in game.winners && !game.mode.continuesAfterWin)) continue
            for (wait in game.waitsFor(other)) {
                map[wait.index] = (map[wait.index] ?: 0) + 1
            }
        }
        return map
    }

    // ---------------------------------------------------------------- 鸣牌

    /**
     * 对最近打出的牌决定是否鸣牌（碰 / 直杠 / 胡）。
     *
     * 规则层 [MahjongGame.claimsFor] 已经保证：
     * 缺门没清返回空、抢杠挂起只给胡、血战不给吃 —— 这里只负责**收益评估**。
     *
     * @return 要执行的鸣牌；null 表示过
     */
    fun bestClaim(game: MahjongGame, player: Int): Claim? {
        val claims = game.claimsFor(player)
        if (claims.isEmpty()) return null

        // 1) 胡必胡（点炮 / 抢杠胡）
        claims.firstOrNull { it is Claim.Hu }?.let { return it }

        // 2) 双保险：缺门没清绝不鸣（规则层已挡）
        if (!game.isVoidCleared(player)) return null

        val hand = game.handOf(player)
        val effectiveMelds = game.melds[player].flatMap { it.effectiveTiles }
        val discarded = game.lastDiscard ?: return null
        val voidSuit = game.voidSuitOf(player)
        val nowTenpai = modeTenpai(game, effectiveMelds + hand)

        var best: Claim? = null
        var bestScore = Int.MIN_VALUE
        for (claim in claims) {
            if (claim is Claim.Hu) continue
            val score = evaluateClaim(
                game = game,
                player = player,
                claim = claim,
                hand = hand,
                effectiveMelds = effectiveMelds,
                discarded = discarded,
                voidSuit = voidSuit,
                nowTenpai = nowTenpai,
            )
            if (score >= CLAIM_THRESHOLD && score > bestScore) {
                best = claim
                bestScore = score
            }
        }
        return best
    }

    /**
     * 单个鸣牌候选的收益评分（分值口径见 [CLAIM_THRESHOLD] 与类注释）。
     *
     * 分两步：
     * 1. 算"鸣完之后最顺的一手"（碰要再打一张 → 逐张试打，取听口最多的那张）
     * 2. 按听牌 / 番型方向 / 即时收益 / 防御成本 打分
     */
    private fun evaluateClaim(
        game: MahjongGame,
        player: Int,
        claim: Claim,
        hand: List<Tile>,
        effectiveMelds: List<Tile>,
        discarded: Tile,
        voidSuit: Suit?,
        nowTenpai: Boolean,
    ): Int {
        val remaining = applyClaimToHand(hand, claim, discarded) ?: return Int.MIN_VALUE / 4

        // 碰/杠/吃都会新增一组**有效副露 3 张**（杠算一组面子，判定只取 3 张）。
        // 少了这 3 张，"鸣完之后还差几张才听牌"的尺寸判定永远差一截。
        val newMeldTiles: List<Tile> = when (claim) {
            is Claim.Peng, is Claim.MingGang, is Claim.Chi -> List(3) { discarded }
            else -> emptyList()
        }
        val eff = effectiveMelds + newMeldTiles

        // 候选终局暗手：杠不需要再打牌；碰/吃要逐张试打
        val candidates: List<List<Tile>> = when (claim) {
            is Claim.MingGang -> listOf(remaining)
            else -> remaining.map { remaining - it }
        }

        var bestAfter: List<Tile>? = null
        var bestWaits = 0
        for (after in candidates) {
            if (after.size + eff.size != HandRules.WINNING_SIZE - 1) continue
            if (!modeTenpai(game, eff + after)) continue
            val waits =
                HandRules.winningWaits(eff + after, game.mode.typeCount, bloodRules = game.mode.hasVoid).size
            if (waits > bestWaits) {
                bestWaits = waits
                bestAfter = after
            }
        }
        val tenpaiAfter = bestAfter != null

        // 没听时用"打掉最没用的那张"这一手来评估牌型方向
        val shape = bestAfter ?: discardWorst(remaining)

        var score = 0
        if (tenpaiAfter) score += TENPAI_BONUS + TENPAI_WAIT_PER * bestWaits
        if (!tenpaiAfter && nowTenpai) score -= BREAK_TENPAI_COST

        // 番型方向：清一色（碰后全部只剩一门）、碰碰胡（副露+对子/刻子 ≥ 3 组）
        val meldTiles = game.melds[player].flatMap { it.tiles } + when (claim) {
            is Claim.Peng -> List(3) { discarded }
            is Claim.MingGang -> List(4) { discarded }
            is Claim.Chi -> List(3) { discarded }
            else -> emptyList()
        }
        if ((meldTiles + shape).map { it.suit }.toSet().size == 1) score += PATTERN_BONUS
        val meldCount = game.melds[player].size + when (claim) {
            is Claim.Peng, is Claim.MingGang -> 1
            else -> 0
        }
        if (tripletProgress(shape, meldCount) >= 3) score += PATTERN_BONUS

        // 直杠：刮风下雨有即时收益（引杠者付钱）
        if (claim is Claim.MingGang) score += KONG_MONEY_BONUS

        // 碰/吃完没听：手牌变少、防御变弱
        if ((claim is Claim.Peng || claim is Claim.Chi) && !tenpaiAfter) score -= PENG_DEFENSE_COST

        return score
    }

    /** 按玩法的牌型集/定缺前提判定听牌（广东推倒胡含字牌 34 型、无两门前提）。 */
    private fun modeTenpai(game: MahjongGame, tiles: List<Tile>): Boolean =
        HandRules.isTenpai(tiles, game.mode.typeCount, bloodRules = game.mode.hasVoid)

    /** 碰碰胡方向的进度：副露组数 + 暗手里对子/刻子的组数，≥3 才算"朝碰碰胡走"。 */
    private fun tripletProgress(shape: List<Tile>, meldCount: Int): Int {
        val counts = HandRules.toCounts(shape)
        var groups = meldCount
        for (c in counts) {
            if (c >= 3 || c == 2) groups += 1
        }
        return groups
    }

    /** 没有听牌候选时，把暗手里最没用的那张打掉，作为评估牌型的代理。 */
    private fun discardWorst(remaining: List<Tile>): List<Tile> {
        if (remaining.isEmpty()) return remaining
        val counts = HandRules.toCounts(remaining)
        val worst = remaining.distinctBy { it.index }
            .minWithOrNull(compareBy({ usefulness(counts, it.index) }, { -it.index }))
            ?: return remaining
        return remaining - worst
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

    // ---------------------------------------------------------------- 杠（补杠 / 暗杠）

    /**
     * **补杠（面下杠）**：碰过、自己摸到第 4 张。
     *
     * 补杠**可以被抢杠胡**，所以：
     * - 缺门没清 → 不补（规则也挡）
     * - **场上已有对手听牌 → 放弃**（被抢的代价大于刮风下雨的收益）
     *
     * @return 要补的牌；放弃返回 null
     */
    fun bestBuKong(game: MahjongGame, player: Int): Tile? {
        if (!game.isSetupComplete || game.isOver) return null
        if (!game.isVoidCleared(player)) return null
        if (hasRobRisk(game, player)) return null
        return game.availableKongs(player).firstOrNull()
    }

    /**
     * **暗杠**：手里四张相同，不能被抢、向其余未胡玩家收钱。
     *
     * - 缺门没清 → 不杠
     * - **自己正在听牌 → 不杠**（保住现成听口，别为了钱把听打乱）
     *
     * @return 要暗杠的牌；放弃返回 null
     */
    fun bestAnKong(game: MahjongGame, player: Int): Tile? {
        if (!game.isSetupComplete || game.isOver) return null
        if (!game.isVoidCleared(player)) return null
        if (game.isTenpai(player)) return null
        return game.availableAnKongs(player).firstOrNull()
    }

    /** 补杠被抢的风险：还有没胡的对手**已经听牌**（血流成河里胡了的也算）。 */
    private fun hasRobRisk(game: MahjongGame, player: Int): Boolean =
        (0 until game.playerCount).any { other ->
            other != player &&
                (other !in game.winners || game.mode.continuesAfterWin) &&
                game.isTenpai(other)
        }

    // ---------------------------------------------------------------- 评估工具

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
