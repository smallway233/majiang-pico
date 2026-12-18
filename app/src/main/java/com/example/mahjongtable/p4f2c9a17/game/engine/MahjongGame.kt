package com.example.mahjongtable.p4f2c9a17.game.engine

import com.example.mahjongtable.p4f2c9a17.game.model.Tile
import com.example.mahjongtable.p4f2c9a17.game.rules.HandRules
import kotlin.random.Random

/** 回合阶段。 */
enum class Phase {
    /** 当前玩家摸牌。 */
    DRAW,
    /** 当前玩家出牌。 */
    DISCARD,
    /** 牌河里刚出的牌等待别家鸣牌。 */
    CLAIM,
    /** 一局结束（有人胡牌或牌墙摸完）。 */
    OVER,
}

/** 副露（吃/碰/杠）。 */
sealed class Meld {
    abstract val tiles: List<Tile>

    /** 吃：上家打出的牌与手牌组成顺子。 */
    data class Chi(override val tiles: List<Tile>) : Meld()

    /** 碰：任意一家打出的牌与手牌两张相同。 */
    data class Peng(override val tiles: List<Tile>) : Meld()

    /** 明杠：别人打出的牌与手牌三张相同。 */
    data class Gang(override val tiles: List<Tile>) : Meld()

    /** 暗杠：手里四张相同。 */
    data class AnGang(override val tiles: List<Tile>) : Meld()
}

/**
 * 副露在「4 组面子 + 1 对将」判定里占的张数。
 *
 * 杠占 4 张牌，但只算一组面子，因此判定胡牌/听牌时只取 3 张。
 */
val Meld.effectiveTiles: List<Tile>
    get() = when (this) {
        is Meld.Gang, is Meld.AnGang -> tiles.take(3)
        else -> tiles
    }

/** 对刚出的牌可以发起的鸣牌。 */
sealed class Claim {
    /** 胡（点炮）。 */
    data object Hu : Claim()

    /** 碰。 */
    data object Peng : Claim()

    /** 明杠。 */
    data object MingGang : Claim()

    /** 吃：[tiles] 是手牌里用于凑顺子的两张。 */
    data class Chi(val tiles: Pair<Tile, Tile>) : Claim()
}

/**
 * 一局麻将的引擎：牌墙、发牌、摸打、鸣牌、流局。
 *
 * 只管流程与合法性，不含 AI 与 UI；所有状态变更都通过公开方法进行，
 * 便于单元测试和后续替换为 ECS 驱动的桌面表现。
 *
 * 规则取常见国标简化版：4 人、136 张、无花牌、吃只限上家。
 * 开局自动掷两枚骰子定庄（见 [dice] / [dealer]），庄家先摸第 14 张再出牌。
 */
class MahjongGame(
    val playerCount: Int = 4,
    seed: Long = 0L,
    /** 指定骰子点数；不传则开局随机掷出（用于复现某一局）。 */
    diceValues: List<Int>? = null,
) {
    companion object {
        /** 开局掷几枚骰子。 */
        const val DICE_COUNT = 2
    }

    init {
        require(playerCount in 2..4) { "playerCount 必须在 2..4" }
        require(diceValues == null || diceValues.size == DICE_COUNT) {
            "骰子必须是 ${DICE_COUNT} 枚"
        }
        require(diceValues == null || diceValues.all { it in 1..6 }) { "骰子点数必须在 1..6" }
    }

    private val rng = Random(seed)

    /** 开局的骰子点数（1..6），先掷骰再洗牌，因此 seed 相同则整局可复现。 */
    val dice: List<Int> = diceValues ?: List(DICE_COUNT) { rng.nextInt(6) + 1 }

    /** 骰子点数和。 */
    val diceTotal: Int get() = dice.sum()

    /**
     * 庄家座位：从 0 号位起按点数和顺数，数到谁谁坐庄（1 起算，故减一后取模）。
     *
     * 庄家开局多一张牌（13 + 1 = 14 张）并先出牌 —— 这一点由 [phase] 初始为
     * [Phase.DRAW]、[current] 初始为庄家自然得到：第一步摸牌就是庄家的第 14 张。
     */
    val dealer: Int = (diceTotal - 1) % playerCount

    /** 牌墙，从头摸牌。 */
    val wall: MutableList<Tile> = Tile.fullWall().toMutableList()

    /** 各家手牌（手牌数量始终为 3n+2 或 3n+1）。 */
    val hands: List<MutableList<Tile>> = List(playerCount) { mutableListOf() }

    /** 各家牌河（按出牌顺序）。 */
    val discards: List<MutableList<Tile>> = List(playerCount) { mutableListOf() }

    /** 各家副露。 */
    val melds: List<MutableList<Meld>> = List(playerCount) { mutableListOf() }

    /** 当前行动的玩家。 */
    var current: Int = dealer
        private set

    var phase: Phase = Phase.DRAW
        private set

    /** 最近一次打出的牌。 */
    var lastDiscard: Tile? = null
        private set

    /** 最近一次出牌的玩家。 */
    var lastDiscarder: Int? = null
        private set

    /** 当前玩家刚摸到、还没打出的牌（DISCARD 阶段位于手牌最右侧）；打出或被吃/碰接管后清空。 */
    var drawnTile: Tile? = null
        private set

    /** 胡牌者；流局或未结束为 null。 */
    var winner: Int? = null
        private set

    /** 胡的那张牌（点炮时是别人打出的，自摸时是自己摸到的）。 */
    var winTile: Tile? = null
        private set

    /** 是否自摸。 */
    var winBySelfDraw: Boolean = false
        private set

    /** 本轮已宣告「过」的玩家（用于推进鸣牌阶段）。 */
    private val passed = mutableSetOf<Int>()

    init {
        wall.shuffle(rng)
        repeat(13) {
            for (player in 0 until playerCount) {
                hands[player].add(wall.removeAt(wall.lastIndex))
            }
        }
        hands.forEach { it.sort() }
    }

    /** 牌墙剩余张数。 */
    val remaining: Int get() = wall.size

    /** 是否已经流局（牌墙摸完且无人胡牌）。 */
    val isDrawGame: Boolean get() = phase == Phase.OVER && winner == null

    /** 一局是否结束。 */
    val isOver: Boolean get() = phase == Phase.OVER

    /** 下一位玩家。 */
    fun nextOf(player: Int): Int = (player + 1) % playerCount

    /** 当前玩家的手牌副本（只读用途）。 */
    fun handOf(player: Int): List<Tile> = hands[player].toList()

    /**
     * 当前玩家摸一张牌。
     *
     * @return 摸到的牌；牌墙摸完时返回 null 并直接流局。
     */
    fun draw(): Tile? {
        check(phase == Phase.DRAW) { "当前阶段 $phase 不能摸牌" }
        if (wall.isEmpty()) {
            phase = Phase.OVER
            return null
        }
        val tile = wall.removeAt(wall.lastIndex)
        // 新摸的牌先固定放在最右侧；打出任意一张后再统一整理手牌。
        hands[current].add(tile)
        drawnTile = tile
        phase = Phase.DISCARD
        return tile
    }

    /**
     * 当前玩家自摸胡牌（需在摸牌后的 DISCARD 阶段调用）。
     *
     * @return 是否成立并已结束本局。
     */
    fun selfDrawWin(): Boolean {
        if (phase != Phase.DISCARD) return false
        val effective = melds[current].flatMap { it.effectiveTiles }
        if (!HandRules.isWinningHand(effective + hands[current])) return false
        winner = current
        winTile = hands[current].lastOrNull()
        winBySelfDraw = true
        phase = Phase.OVER
        return true
    }

    /**
     * 当前玩家打出一张手牌。
     *
     * @return 是否成功；牌不在手上或不在出牌阶段会返回 false。
     */
    fun discard(tile: Tile): Boolean {
        if (phase != Phase.DISCARD) return false
        val hand = hands[current]
        val idx = hand.indexOfFirst { it == tile }
        if (idx < 0) return false
        hand.removeAt(idx)
        hand.sort()
        drawnTile = null
        discards[current].add(tile)
        lastDiscard = tile
        lastDiscarder = current
        passed.clear()
        phase = Phase.CLAIM
        return true
    }

    /**
     * 某玩家对最近打出的牌可以做的鸣牌（不含自己）。
     * 返回按优先级排序的候选：胡 > 杠 > 碰 > 吃。
     */
    fun claimsFor(player: Int): List<Claim> {
        val tile = lastDiscard ?: return emptyList()
        val from = lastDiscarder ?: return emptyList()
        if (player == from || player !in 0 until playerCount) return emptyList()
        if (phase != Phase.CLAIM) return emptyList()

        val hand = hands[player]
        val effective = melds[player].flatMap { it.effectiveTiles }
        val claims = mutableListOf<Claim>()
        // 胡：副露 + 手牌 + 这张牌正好 14 张且成牌
        if (HandRules.isWinningHand(effective + hand + tile)) claims += Claim.Hu
        if (HandRules.canMingGang(hand, tile)) claims += Claim.MingGang
        if (HandRules.canPeng(hand, tile)) claims += Claim.Peng
        // 吃只限上家
        if (nextOf(from) == player) {
            for (pair in HandRules.chiOptions(hand, tile)) claims += Claim.Chi(pair)
        }
        return claims
    }

    /**
     * 玩家宣告「过」。所有非出牌者都过之后，轮到下家摸牌。
     */
    fun pass(player: Int) {
        if (phase != Phase.CLAIM) return
        if (player == lastDiscarder) return
        passed += player
        if (passed.size >= playerCount - 1) advanceAfterClaim()
    }

    /**
     * 执行鸣牌。
     *
     * @return 是否成功；候选不合法返回 false。
     */
    fun claim(player: Int, claim: Claim): Boolean {
        if (phase != Phase.CLAIM) return false
        if (claim !in claimsFor(player)) return false
        val tile = lastDiscard!!
        val from = lastDiscarder!!
        val hand = hands[player]

        when (claim) {
            is Claim.Hu -> {
                winner = player
                winTile = tile
                winBySelfDraw = false
                phase = Phase.OVER
                return true
            }

            is Claim.Peng -> {
                removeN(hand, tile, 2)
                melds[player] += Meld.Peng(listOf(tile, tile, tile))
                takeFromRiver(from, tile)
                enterDiscardPhase(player)
                return true
            }

            is Claim.MingGang -> {
                removeN(hand, tile, 3)
                melds[player] += Meld.Gang(listOf(tile, tile, tile, tile))
                takeFromRiver(from, tile)
                // 杠后补牌
                if (wall.isEmpty()) {
                    phase = Phase.OVER
                } else {
                    current = player
                    phase = Phase.DRAW
                    draw()
                }
                return true
            }

            is Claim.Chi -> {
                val (a, b) = claim.tiles
                removeN(hand, a, 1)
                removeN(hand, b, 1)
                val tiles = listOf(a, b, tile).sorted()
                melds[player] += Meld.Chi(tiles)
                takeFromRiver(from, tile)
                enterDiscardPhase(player)
                return true
            }
        }
    }

    /** 当前玩家暗杠（手里四张相同），成功后补一张牌。 */
    fun concealedKong(tile: Tile): Boolean {
        if (phase != Phase.DISCARD) return false
        val hand = hands[current]
        if (hand.count { it == tile } < 4) return false
        removeN(hand, tile, 4)
        melds[current] += Meld.AnGang(List(4) { tile })
        if (wall.isEmpty()) {
            phase = Phase.OVER
            return true
        }
        phase = Phase.DRAW
        draw()
        return true
    }

    /** 所有玩家手牌的牌型索引计数（测试用一致性校验）。 */
    fun allHandsCounts(): IntArray {
        val counts = IntArray(HandRules.TYPE_COUNT)
        for (hand in hands) for (tile in hand) counts[tile.index]++
        return counts
    }

    private fun enterDiscardPhase(player: Int) {
        current = player
        drawnTile = null
        lastDiscard = null
        lastDiscarder = null
        phase = Phase.DISCARD
    }

    private fun advanceAfterClaim() {
        val from = lastDiscarder ?: return
        lastDiscard = null
        lastDiscarder = null
        current = nextOf(from)
        phase = if (wall.isEmpty()) Phase.OVER else Phase.DRAW
    }

    /** 被鸣走的牌要从出牌者的牌河里拿走（它进了副露）。 */
    private fun takeFromRiver(player: Int, tile: Tile) {
        val pile = discards[player]
        val idx = pile.indexOfLast { it == tile }
        if (idx >= 0) pile.removeAt(idx)
    }

    private fun removeN(hand: MutableList<Tile>, tile: Tile, n: Int) {        repeat(n) {
            val idx = hand.indexOfFirst { it == tile }
            check(idx >= 0) { "手牌不足 $n 张 $tile" }
            hand.removeAt(idx)
        }
        hand.sort()
    }
}
