package com.example.mahjongtable.p4f2c9a17.game.engine

import com.example.mahjongtable.p4f2c9a17.game.model.Suit
import com.example.mahjongtable.p4f2c9a17.game.model.Tile
import com.example.mahjongtable.p4f2c9a17.game.rules.FanResult
import com.example.mahjongtable.p4f2c9a17.game.rules.FanRules
import com.example.mahjongtable.p4f2c9a17.game.rules.HandRules
import com.example.mahjongtable.p4f2c9a17.game.rules.WinContext
import kotlin.random.Random

/** 回合阶段。 */
enum class Phase {
    /** 当前玩家摸牌。 */
    DRAW,
    /** 当前玩家出牌。 */
    DISCARD,
    /** 牌河里刚出的牌等待别家鸣牌。 */
    CLAIM,
    /** 一局结束（血战打到只剩一家没胡，或牌墙摸完）。 */
    OVER,
}

/** 换三张的传递方向（每局随机三选一）。 */
enum class SwapDirection(val label: String) {
    /** 传给左手边的下家（即出牌方向的下一位）。 */
    LEFT("左传"),

    /** 传给右手边的上家。 */
    RIGHT("右传"),

    /** 传给对家。 */
    OPPOSITE("对传"),
}

/** 副露（碰/杠；血战到底不能吃，[Meld.Chi] 仅为保留类型而存在）。 */
sealed class Meld {
    abstract val tiles: List<Tile>

    /** 吃：上家打出的牌与手牌组成顺子（血战到底不使用）。 */
    data class Chi(override val tiles: List<Tile>) : Meld()

    /** 碰：任意一家打出的牌与手牌两张相同。[source] 是供出这张牌的玩家（补杠时的"引杠者"）。 */
    data class Peng(override val tiles: List<Tile>, val source: Int? = null) : Meld()

    /** 直杠（明杠）/ 补杠：[source] 是引杠者。 */
    data class Gang(override val tiles: List<Tile>, val source: Int? = null) : Meld()

    /** 暗杠：手里四张相同，不能被抢。 */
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

/** 对刚出的牌（或杠尝试）可以发起的鸣牌。 */
sealed class Claim {
    /** 胡（点炮 / 抢杠胡）。 */
    data object Hu : Claim()

    /** 碰。 */
    data object Peng : Claim()

    /** 明杠（直杠）。 */
    data object MingGang : Claim()

    /** 吃：[tiles] 是手牌里用于凑顺子的两张（血战到底不使用）。 */
    data class Chi(val tiles: Pair<Tile, Tile>) : Claim()
}

/** 一次杠及其付款方。 */
enum class KongKind(val label: String) {
    /** 直杠：别人打出，手里 3 张。 */
    MING("直杠"),

    /** 补杠（面下杠）：碰过之后摸到第 4 张。 */
    BU("补杠"),

    /** 暗杠：手里 4 张。 */
    AN("暗杠"),
}

/**
 * 杠事件（用于结算）。
 *
 * @param payer 直杠/补杠的引杠者；暗杠为 null（表示向其余未胡玩家逐家收）
 */
data class KongEvent(val kind: KongKind, val player: Int, val payer: Int?, val tile: Tile)

/** 一次胡牌记录。 */
data class WinRecord(
    val player: Int,
    val tile: Tile,
    val selfDraw: Boolean,
    /** 点炮者（自摸为 null；抢杠胡时是那位杠者）。 */
    val discarder: Int?,
    val robbedKong: Boolean,
    val fan: FanResult,
)

/**
 * 一局**成都血战到底**的引擎：108 张牌、无字牌、不能吃、定缺、换三张、
 * 三种杠（补杠可被抢）、一炮多响、打到只剩一家没胡。
 *
 * 只管流程与合法性，不含 AI 与 UI；所有状态变更都通过公开方法进行，
 * 便于单元测试和后续替换为 ECS 驱动的桌面表现。
 *
 * **本层不含 UI**：换三张与定缺是开局的两道前置工序（[selectSwap]/[commitSwap] → [chooseVoid]），
 * 未完成前 [draw]/[discard]/[selfDrawWin] 都不会推进，UI 层负责驱动这两步。
 */
class MahjongGame(
    /** 玩法（决定牌墙、换三张/定缺、能否吃、结束条件等）。 */
    val mode: GameMode = GameMode.BLOOD_WAR,
    val playerCount: Int = 4,
    seed: Long = 0L,
    /** 指定骰子点数；不传则开局随机掷出（用于复现某一局）。 */
    diceValues: List<Int>? = null,
) {
    companion object {
        /** 开局掷几枚骰子。 */
        const val DICE_COUNT = 2

        /** 换三张每人换几张。 */
        const val SWAP_COUNT = 3

        /** 血战到底的封顶倍数（见 [FanRules.MAX_MULTIPLIER]）。 */
        const val MAX_MULTIPLIER = FanRules.MAX_MULTIPLIER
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
     * 首局庄家：骰子比大小（随机）。
     *
     * 后续每局的庄家轮转不在本类内 —— 一局是一个独立对象，
     * 由 [DealerRules.nextDealer] 依据本局结果算出下一局庄家。
     */
    val dealer: Int = (diceTotal - 1) % playerCount

    /**
     * 开门家：庄家掷骰后按点数和**逆时针**数到的位置（庄家自己算第 1 点）。
     */
    val openingSeat: Int = run {
        var seat = dealer
        repeat(diceTotal - 1) { seat = (seat - 1 + playerCount) % playerCount }
        seat
    }

    /** 开牌时要跳过的墩数（1 墩 = 2 张），取两颗骰子中较小的点数。 */
    val skipStacks: Int = minOf(dice[0], dice[1])

    /** 换三张方向，每局随机三选一（同 seed 可复现）。 */
    val swapDirection: SwapDirection = SwapDirection.entries[rng.nextInt(SwapDirection.entries.size)]

    /** 牌墙：按玩法取 108 张（无字牌）或 136 张（含字牌），开局按开牌规则发完后的部分。 */
    val wall: MutableList<Tile> =
        (if (mode.wallSize >= 136) Tile.allWall() else Tile.sichuanWall()).toMutableList()

    /** 各家手牌（暗手）。 */
    val hands: List<MutableList<Tile>> = List(playerCount) { mutableListOf() }

    /** 各家牌河（按出牌顺序）。 */
    val discards: List<MutableList<Tile>> = List(playerCount) { mutableListOf() }

    /** 各家副露。 */
    val melds: List<MutableList<Meld>> = List(playerCount) { mutableListOf() }

    /** 开牌拿牌的座位顺序（从开门家起逆时针）。 */
    val dealOrder: List<Int> = run {
        val order = mutableListOf<Int>()
        var seat = openingSeat
        repeat(playerCount) {
            order += seat
            seat = (seat - 1 + playerCount) % playerCount
        }
        order
    }

    /** 当前行动的玩家。 */
    var current: Int = dealer
        private set

    var phase: Phase = Phase.DRAW
        private set

    /** 最近一次打出的牌（抢杠时是被尝试杠的那张）。 */
    var lastDiscard: Tile? = null
        private set

    /** 最近一次出牌的玩家（抢杠时是那位杠者）。 */
    var lastDiscarder: Int? = null
        private set

    /** 当前玩家刚摸到、还没打出的牌（DISCARD 阶段位于手牌最右侧）。 */
    var drawnTile: Tile? = null
        private set

    /** 已经出过的牌的张数（天胡/地胡的判定依据）。 */
    var discardCount: Int = 0
        private set

    /** 本局全部胡牌记录（按胡的先后）。 */
    val wins: MutableList<WinRecord> = mutableListOf()

    /** 已胡的玩家（血战到底里他们退出摸打）。 */
    val winners: List<Int> get() = wins.map { it.player }

    /** 首个胡牌者；流局为 null（供 UI 结算展示用）。 */
    val winner: Int? get() = wins.firstOrNull()?.player

    /** 首个胡的那张牌。 */
    val winTile: Tile? get() = wins.firstOrNull()?.tile

    /** 首个胡是否自摸。 */
    val winBySelfDraw: Boolean get() = wins.firstOrNull()?.selfDraw == true

    /** 本局发生过的杠（用于结算直杠/补杠/暗杠）。 */
    val kongEvents: MutableList<KongEvent> = mutableListOf()

    /**
     * 被单独记账的牌：既不在任何人的手牌/牌河/副露里、也不在牌墙里。
     *
     * 目前只有**抢杠胡**那张 —— 它从杠者手里被扣走、作为胡牌归属，
     * 所以做牌数守恒校验时要把它算上（点炮的那张则保留在出牌者的牌河里）。
     */
    val detachedTiles: MutableList<Tile> = mutableListOf()

    /** 换三张：各家已选但尚未交出的牌。 */
    private val swapSelection: List<MutableList<Tile>> = List(playerCount) { mutableListOf() }

    /** 换三张是否已经完成交收（无换三张的玩法视为已完成）。 */
    private var swapCommitted = false

    val isSwapCommitted: Boolean get() = !mode.hasSwap || swapCommitted

    /** 各家定的缺门（null = 还没定）。 */
    private val voidSuit: MutableList<Suit?> = MutableList(playerCount) { null }

    /** 换三张 + 定缺是否都已完成（完成后牌局才真正开始；无前置工序的玩法恒为 true）。 */
    val isSetupComplete: Boolean
        get() = isSwapCommitted && isVoidChosen

    /** 本轮宣告过「过」的玩家。 */
    private val passed = mutableSetOf<Int>()

    /** 本张牌是否已被某人胡走（一炮多响期间阻止碰/杠）。 */
    private var huTaken = false

    /** 最近一次摸牌是否为杠后岭上补牌（杠上花）。 */
    private var lastDrawFromKong = false

    /** 最近一次出牌是否紧跟在杠后补牌之后（杠上炮）。 */
    private var discardAfterKongFlag = false

    /** 补杠被抢的挂起状态。 */
    private var robKongPending = false
    private var pendingKongPlayer = -1
    private var pendingKongTile: Tile? = null
    private var pendingPengIndex = -1

    init {
        deal()
        // 无前置工序的玩法（广东推倒胡）在这里直接进入出牌阶段
        checkSetup()
    }

    // ---------------------------------------------------------------- 开牌

    /**
     * 开牌（规则约定）：
     * 1. 洗牌后按较小点数跳过对应墩数（1 墩 = 2 张），从下一墩开始拿，跳过的牌留到牌墙末尾
     * 2. 从**开门家**起**逆时针**轮流拿，每次 4 张（两墩），共 3 轮 → 每人 12 张
     * 3. 再每人拿 1 张 → 13 张；**庄家再多拿 1 张 → 14 张**
     *
     * 结果：108 - 53 = 55 张留在牌墙（4 人局）。
     */
    private fun deal() {
        wall.shuffle(rng)

        // 跳过较小点数对应的墩数：把开头那几墩挪到牌墙末尾（最后才会被摸到）
        val skip = (skipStacks * 2).coerceIn(0, wall.size - 1)
        if (skip > 0) {
            val skipped = wall.subList(0, skip).toList()
            wall.subList(0, skip).clear()
            wall.addAll(skipped)
        }

        // 3 轮 × 每人 4 张
        repeat(3) {
            for (seat in dealOrder) repeat(4) { hands[seat].add(wall.removeAt(0)) }
        }
        // 每人补 1 张 → 13
        for (seat in dealOrder) hands[seat].add(wall.removeAt(0))
        // 庄家再补 1 张 → 14
        hands[dealer].add(wall.removeAt(0))

        hands.forEach { it.sort() }
    }

    // ---------------------------------------------------------------- 换三张

    /** 换三张时 [player] 该把牌传给谁。 */
    fun swapTargetOf(player: Int): Int = when (swapDirection) {
        SwapDirection.LEFT -> (player - 1 + playerCount) % playerCount
        SwapDirection.RIGHT -> (player + 1) % playerCount
        SwapDirection.OPPOSITE -> (player + 2) % playerCount
    }

    /** [player] 当前已选出的换出牌。 */
    fun swapSelectionOf(player: Int): List<Tile> = swapSelection[player].toList()

    /** 四家是否都已选满 3 张（可以交收）。 */
    val isSwapReady: Boolean
        get() = swapSelection.all { it.size == SWAP_COUNT }

    /**
     * 选择要换出的 3 张牌（只记录，不改手牌）。
     *
     * @return 是否成功；数量不对或牌不在手上返回 false
     */
    fun selectSwap(player: Int, tiles: List<Tile>): Boolean {
        if (isSwapCommitted) return false
        if (player !in 0 until playerCount) return false
        if (tiles.size != SWAP_COUNT) return false
        val rest = hands[player].toMutableList()
        for (tile in tiles) {
            val idx = rest.indexOfFirst { it == tile }
            if (idx < 0) return false
            rest.removeAt(idx)
        }
        swapSelection[player].clear()
        swapSelection[player].addAll(tiles)
        return true
    }

    /**
     * 四家同时交出/接收：按 [swapDirection] 一次完成。
     *
     * @return 是否成功（需四家都已选满）
     */
    fun commitSwap(): Boolean {
        if (isSwapCommitted || !isSwapReady) return false
        val outgoing = swapSelection.map { it.toList() }

        // 先全部扣出，再全部发入，保证交换是"同时"的
        for (seat in 0 until playerCount) {
            for (tile in outgoing[seat]) {
                val idx = hands[seat].indexOfFirst { it == tile }
                check(idx >= 0) { "换出的牌不在手牌里：$tile" }
                hands[seat].removeAt(idx)
            }
        }
        for (seat in 0 until playerCount) {
            val target = swapTargetOf(seat)
            hands[target].addAll(outgoing[seat])
        }
        hands.forEach { it.sort() }
        swapCommitted = true
        checkSetup()
        return true
    }

    // ---------------------------------------------------------------- 定缺

    /** [player] 定的缺门；null 表示还没定。 */
    fun voidSuitOf(player: Int): Suit? = voidSuit[player]

    /** 各家缺门（只读）。 */
    fun voidSuits(): List<Suit?> = voidSuit.toList()

    /**
     * 选定缺门（必须在换三张完成之后；开牌前可重复改选）。
     *
     * @return 是否成功
     */
    fun chooseVoid(player: Int, suit: Suit): Boolean {
        if (isSetupComplete) return false
        if (!isSwapCommitted) return false
        if (player !in 0 until playerCount) return false
        if (suit.isHonor) return false
        voidSuit[player] = suit
        checkSetup()
        return true
    }

    /** 四家是否都已定缺（无定缺的玩法恒为 true）。 */
    val isVoidChosen: Boolean get() = !mode.hasVoid || voidSuit.all { it != null }

    private fun checkSetup() {
        if (!isSetupComplete || phase != Phase.DRAW) return
        // 开局：庄家手里已经是 14 张，直接进入出牌阶段
        phase = Phase.DISCARD
        current = dealer
    }

    /** 缺门是否已经打干净（手牌与副露里都没有缺门花色）；无定缺的玩法恒为 true。 */
    fun isVoidCleared(player: Int): Boolean {
        if (!mode.hasVoid) return true
        val suit = voidSuit[player] ?: return false
        if (hands[player].any { it.suit == suit }) return false
        return melds[player].none { meld -> meld.tiles.any { it.suit == suit } }
    }

    /** 当前玩法的胡牌判定：定缺玩法加「两门以内」前提，广东推倒胡用标准胡。 */
    private fun canWin(tiles: Collection<Tile>): Boolean =
        if (mode.hasVoid) HandRules.isBloodWinningHand(tiles) else HandRules.isWinningHand(tiles)

    // ---------------------------------------------------------------- 基础查询

    /** 牌墙剩余张数。 */
    val remaining: Int get() = wall.size

    /** 是否已经流局（牌墙摸完且无人胡牌）。 */
    val isDrawGame: Boolean get() = phase == Phase.OVER && winner == null

    /** 一局是否结束。 */
    val isOver: Boolean get() = phase == Phase.OVER

    /** 是否牌墙摸完（结算时区分"流局"与"打到只剩一家"）。 */
    val isWallEmpty: Boolean get() = wall.isEmpty()

    /**
     * 下一位行动的玩家 —— **出牌方向：逆时针**（0 → 3 → 2 → 1，即你左手边的下一位）。
     *
     * 「摸顺打逆」里两条方向是分开的：
     * - **出牌方向**由这里决定（谁接着出牌 / 谁是下家）
     * - **摸牌方向**由牌墙消耗顺序决定（普通从头部正摸、杠补从尾部倒摸，见 [draw]）
     */
    fun nextOf(player: Int): Int = (player - 1 + playerCount) % playerCount

    /** 下一位行动的玩家。血战到底里胡了的退出摸打；血流成河里胡了的继续玩。 */
    fun nextActive(from: Int): Int {
        if (mode.continuesAfterWin) return nextOf(from)
        var seat = from
        repeat(playerCount) {
            seat = nextOf(seat)
            if (seat !in winners) return seat
        }
        return seat
    }

    /** 当前玩家的手牌副本（只读用途）。 */
    fun handOf(player: Int): List<Tile> = hands[player].toList()

    /**
     * 当前玩家是否轮到行动（出牌，或对刚出的牌做鸣牌/过）。
     *
     * 供 UI 判断"该不该轮到我"。
     */
    fun isTurnOf(player: Int): Boolean {
        if (!isSetupComplete || player !in 0 until playerCount) return false
        if (player in winners && !mode.continuesAfterWin) return false
        return when (phase) {
            // 摸牌与出牌都是"当前玩家自己的回合"
            Phase.DRAW, Phase.DISCARD -> current == player
            Phase.CLAIM -> player != lastDiscarder && player in pendingClaimants()
            Phase.OVER -> false
        }
    }

    /** [player] 的听牌列表（含缺门前提）；没定缺或缺门没清返回空。 */
    fun waitsFor(player: Int): List<Tile> {
        if (player in winners && !mode.continuesAfterWin) return emptyList()
        if (!isVoidCleared(player)) return emptyList()
        val effective = melds[player].flatMap { it.effectiveTiles }
        val tiles = effective + hands[player]
        if (tiles.size != HandRules.WINNING_SIZE - 1) return emptyList()
        return HandRules.winningWaits(tiles, mode.typeCount, bloodRules = mode.hasVoid)
    }

    /** [player] 是否听牌（含缺门前提）。 */
    fun isTenpai(player: Int): Boolean = waitsFor(player).isNotEmpty()

    /**
     * 是否**花猪**：结束时手里还留着三门花色。
     *
     * 定缺没打完通常就会踩到这条（缺门 + 另外两门都在手上）。
     */
    fun isPig(player: Int): Boolean {
        if (player in winners) return false
        val all = hands[player] + melds[player].flatMap { it.tiles }
        return all.map { it.suit }.distinct().size == 3
    }

    /** [player] 当前可以补杠的牌（碰过、手里又有第 4 张）。 */
    fun availableKongs(player: Int): List<Tile> =
        melds[player].filterIsInstance<Meld.Peng>()
            .map { it.tiles.first() }
            .filter { tile -> hands[player].any { it == tile } }
            .distinctBy { it.index }

    /** [player] 当前可以暗杠的牌（手里 4 张）。 */
    fun availableAnKongs(player: Int): List<Tile> =
        hands[player].groupingBy { it }.eachCount()
            .filterValues { it >= 4 }
            .keys
            .sortedBy { it.index }

    /** 是否存在抢杠胡机会（补杠挂起且有人能胡）。 */
    val isRobKongPending: Boolean get() = robKongPending

    // ---------------------------------------------------------------- 摸打

    /**
     * 当前玩家摸一张牌。
     *
     * 摸牌来源方向：
     * - **普通摸牌**：从牌墙**头部**正着摸（顺摸）
     * - **杠牌补牌**：从牌墙**末尾**倒着摸一张（岭上牌），其余玩家随后继续从头部正摸
     *
     * @param fromTail true = 杠后岭上补牌，取牌墙最后一张
     * @return 摸到的牌；换三张/定缺未完成时返回 null（不推进）；牌墙摸完时返回 null 并流局
     */
    fun draw(fromTail: Boolean = false): Tile? {
        if (!isSetupComplete) return null
        check(phase == Phase.DRAW) { "当前阶段 $phase 不能摸牌" }
        if (current in winners && !mode.continuesAfterWin) return null
        if (wall.isEmpty()) {
            phase = Phase.OVER
            return null
        }
        val tile = if (fromTail) wall.removeAt(wall.lastIndex) else wall.removeAt(0)
        hands[current].add(tile)
        drawnTile = tile
        lastDrawFromKong = fromTail
        phase = Phase.DISCARD
        return tile
    }

    /**
     * 当前玩家自摸胡牌（需在摸牌后的 DISCARD 阶段调用）。
     *
     * 血战到底：胡牌后**不一定结束**，只有打到只剩一家没胡或牌墙摸完才结束。
     *
     * @return 是否成立（无论是否结束本局都返回 true）
     */
    fun selfDrawWin(): Boolean {
        if (!isSetupComplete || phase != Phase.DISCARD) return false
        val player = current
        if (player in winners && !mode.continuesAfterWin) return false
        if (!isVoidCleared(player)) return false

        val effective = melds[player].flatMap { it.effectiveTiles }
        if (!canWin(effective + hands[player])) return false

        val winTileDrawn = drawnTile ?: hands[player].lastOrNull() ?: return false
        if (!recordWin(
                player = player,
                tile = winTileDrawn,
                selfDraw = true,
                discarder = null,
                robbedKong = false,
                fromKongDraw = lastDrawFromKong,
                discardAfterKong = false,
            )
        ) return false

        drawnTile = null
        lastDrawFromKong = false
        if (endIfNeeded()) return true
        if (mode.continuesAfterWin) {
            // 血流成河：赢家继续玩 —— 留在出牌阶段，把手里的 14 张打掉一张再继续
            return true
        }
        // 继续打：轮到下一位没胡的玩家
        current = nextActive(player)
        phase = Phase.DRAW
        return true
    }

    /**
     * 当前玩家打出一张手牌。
     *
     * @return 是否成功；牌不在手上、不在出牌阶段或换三张/定缺未完成会返回 false
     */
    fun discard(tile: Tile): Boolean {
        if (!isSetupComplete) return false
        if (phase != Phase.DISCARD) return false
        if (current in winners && !mode.continuesAfterWin) return false
        val hand = hands[current]
        val idx = hand.indexOfFirst { it == tile }
        if (idx < 0) return false

        hand.removeAt(idx)
        hand.sort()
        discardAfterKongFlag = lastDrawFromKong
        lastDrawFromKong = false
        drawnTile = null
        discards[current].add(tile)
        lastDiscard = tile
        lastDiscarder = current
        passed.clear()
        huTaken = false
        discardCount++

        phase = Phase.CLAIM
        // 没有可鸣牌的人（其余都已胡）→ 直接推进
        if (pendingClaimants().isEmpty()) advanceAfterClaim()
        return true
    }

    /** 还没对这张牌表过态、且没胡的玩家（不含出牌者；血流成河里胡了的继续参与）。 */
    private fun pendingClaimants(): List<Int> {
        val from = lastDiscarder ?: return emptyList()
        return (0 until playerCount).filter {
            it != from && (mode.continuesAfterWin || it !in winners) && it !in passed
        }
    }

    /**
     * 某玩家对最近打出的牌（或挂起的补杠）可以做的鸣牌。
     *
     * 血战到底的限制：
     * - **不能吃**（川麻标志）
     * - **缺门没打完不能碰/杠/胡**
     * - 已胡的玩家、已经宣告过「过」的玩家不能再鸣
     * - 补杠被抢期间只有「胡」
     */
    fun claimsFor(player: Int): List<Claim> {
        val tile = lastDiscard ?: return emptyList()
        val from = lastDiscarder ?: return emptyList()
        if (player == from || player !in 0 until playerCount) return emptyList()
        if (phase != Phase.CLAIM) return emptyList()
        if ((player in winners && !mode.continuesAfterWin) || player in passed) return emptyList()
        if (!isVoidCleared(player)) return emptyList()

        val hand = hands[player]
        val effective = melds[player].flatMap { it.effectiveTiles }
        val claims = mutableListOf<Claim>()

        if (robKongPending) {
            // 抢杠胡：只有胡，不能碰/杠
            if (canWin(effective + hand + tile)) claims += Claim.Hu
            return claims
        }

        if (canWin(effective + hand + tile)) claims += Claim.Hu
        if (HandRules.canMingGang(hand, tile)) claims += Claim.MingGang
        if (HandRules.canPeng(hand, tile)) claims += Claim.Peng
        // 吃：只能吃**上家**打出的牌（广东推倒胡）
        if (mode.allowChi && from == (player + 1) % playerCount) {
            for (pair in HandRules.chiOptions(hand, tile)) claims += Claim.Chi(pair)
        }
        return claims
    }

    /**
     * 玩家宣告「过」。所有还没胡、且没出牌的人都过之后，推进到下一家。
     */
    fun pass(player: Int) {
        if (phase != Phase.CLAIM) return
        if (player == lastDiscarder) return
        passed += player
        if (pendingClaimants().isEmpty()) advanceAfterClaim()
    }

    /**
     * 执行鸣牌（碰 / 直杠 / 胡，含抢杠胡）。
     *
     * 血战到底：胡牌后若还有人能胡同一张（一炮多响），仍停在 [Phase.CLAIM] 等他们表态。
     *
     * @return 是否成功；候选不合法返回 false
     */
    fun claim(player: Int, claim: Claim): Boolean {
        if (phase != Phase.CLAIM) return false
        if (claim !in claimsFor(player)) return false
        val tile = lastDiscard!!
        val from = lastDiscarder!!
        val hand = hands[player]

        when (claim) {
            is Claim.Hu -> {
                val robbed = robKongPending
                if (!recordWin(
                        player = player,
                        tile = tile,
                        selfDraw = false,
                        discarder = from,
                        robbedKong = robbed,
                        fromKongDraw = false,
                        discardAfterKong = discardAfterKongFlag,
                    )
                ) return false

                if (robbed) {
                    // 杠失效：第 4 张被胡走 → 从杠者手牌扣除并单独记账（碰的副露保留）
                    robKongPending = false
                    val konger = pendingKongPlayer
                    val robbed = pendingKongTile
                    if (konger in 0 until playerCount && robbed != null) {
                        val i = hands[konger].indexOfFirst { it == robbed }
                        if (i >= 0) {
                            hands[konger].removeAt(i)
                            hands[konger].sort()
                            detachedTiles += robbed
                        }
                    }
                    pendingKongPlayer = -1
                    pendingKongTile = null
                    pendingPengIndex = -1
                }
                // 点炮：那张牌就留在出牌者的牌河里（河里最后一张正是胡的那张）
                huTaken = true
                // 血流成河：赢家已对这张牌表过态，防止对同一张反复胡
                passed += player

                if (endIfNeeded()) return true
                // 一炮多响：还有人能胡同一张就继续等；否则推进
                if (pendingClaimants().isEmpty()) advanceAfterClaim()
                return true
            }

            is Claim.Peng -> {
                removeN(hand, tile, 2)
                melds[player] += Meld.Peng(listOf(tile, tile, tile), source = from)
                takeFromRiver(from, tile)
                enterDiscardPhase(player)
                return true
            }

            is Claim.MingGang -> {
                removeN(hand, tile, 3)
                melds[player] += Meld.Gang(List(4) { tile }, source = from)
                takeFromRiver(from, tile)
                kongEvents += KongEvent(KongKind.MING, player, payer = from, tile = tile)
                // 杠后岭上补牌：从牌墙末尾倒着摸一张
                if (wall.isEmpty()) {
                    phase = Phase.OVER
                } else {
                    current = player
                    phase = Phase.DRAW
                    draw(fromTail = true)
                }
                return true
            }

            is Claim.Chi -> {
                // 吃（广东推倒胡）：上家打出的牌 + 手里两张组成顺子
                val (a, b) = claim.tiles
                removeN(hand, a, 1)
                removeN(hand, b, 1)
                melds[player] += Meld.Chi(listOf(a, b, tile))
                takeFromRiver(from, tile)
                enterDiscardPhase(player)
                return true
            }
        }
    }

    /**
     * 当前玩家**补杠（面下杠）**：碰过之后手里又有第 4 张。
     *
     * 若其余还没胡的玩家里有人能胡这张 → 进入**抢杠**挂起（[Phase.CLAIM]），
     * 杠先不生效；全部过掉才补牌，被人胡走则杠失效。
     *
     * @return 是否发起成功
     */
    fun addKong(tile: Tile): Boolean {
        if (!isSetupComplete || phase != Phase.DISCARD) return false
        val player = current
        if ((player in winners && !mode.continuesAfterWin) || !isVoidCleared(player)) return false
        if (hands[player].none { it == tile }) return false

        val pengIdx = melds[player].indexOfFirst { it is Meld.Peng && it.tiles.first() == tile }
        if (pengIdx < 0) return false

        val canRob = (0 until playerCount).any { other ->
            other != player &&
                (mode.continuesAfterWin || other !in winners) &&
                isVoidCleared(other) &&
                canWin(
                    melds[other].flatMap { it.effectiveTiles } + hands[other] + tile,
                )
        }

        if (canRob) {
            robKongPending = true
            pendingKongPlayer = player
            pendingKongTile = tile
            pendingPengIndex = pengIdx
            huTaken = false
            passed.clear()
            lastDiscard = tile
            lastDiscarder = player
            discardAfterKongFlag = false
            phase = Phase.CLAIM
            return true
        }
        return finishAddKong(player, tile, pengIdx)
    }

    /** 全部过掉之后把挂起的补杠落地。 */
    private fun completePendingKong() {
        val player = pendingKongPlayer
        val tile = pendingKongTile
        val pengIdx = pendingPengIndex
        robKongPending = false
        pendingKongPlayer = -1
        pendingKongTile = null
        pendingPengIndex = -1
        lastDiscard = null
        lastDiscarder = null
        passed.clear()
        huTaken = false
        if (player in 0 until playerCount && tile != null && pengIdx >= 0) {
            finishAddKong(player, tile, pengIdx)
        }
    }

    private fun finishAddKong(player: Int, tile: Tile, pengIdx: Int): Boolean {
        val idx = hands[player].indexOfFirst { it == tile }
        if (idx < 0) return false
        val source = (melds[player][pengIdx] as? Meld.Peng)?.source
        hands[player].removeAt(idx)
        hands[player].sort()
        melds[player][pengIdx] = Meld.Gang(List(4) { tile }, source = source)
        kongEvents += KongEvent(KongKind.BU, player, payer = source, tile = tile)
        lastDrawFromKong = false
        drawnTile = null
        if (wall.isEmpty()) {
            phase = Phase.OVER
            return true
        }
        current = player
        phase = Phase.DRAW
        // 杠后岭上补牌：从牌墙末尾倒着摸一张
        draw(fromTail = true)
        return true
    }

    /** 当前玩家**暗杠**（手里四张相同），成功后补一张牌；暗杠不能被抢。 */
    fun concealedKong(tile: Tile): Boolean {
        if (!isSetupComplete || phase != Phase.DISCARD) return false
        val player = current
        if ((player in winners && !mode.continuesAfterWin) || !isVoidCleared(player)) return false
        val hand = hands[player]
        if (hand.count { it == tile } < 4) return false

        removeN(hand, tile, 4)
        melds[player] += Meld.AnGang(List(4) { tile })
        kongEvents += KongEvent(KongKind.AN, player, payer = null, tile = tile)
        lastDrawFromKong = false
        drawnTile = null
        if (wall.isEmpty()) {
            phase = Phase.OVER
            return true
        }
        phase = Phase.DRAW
        // 杠后岭上补牌：从牌墙末尾倒着摸一张
        draw(fromTail = true)
        return true
    }

    // ---------------------------------------------------------------- 胡牌与结算

    private fun recordWin(
        player: Int,
        tile: Tile,
        selfDraw: Boolean,
        discarder: Int?,
        robbedKong: Boolean,
        fromKongDraw: Boolean,
        discardAfterKong: Boolean,
    ): Boolean {
        // 血战：一个玩家只能胡一次；血流成河：允许反复胡
        if (player in winners && !mode.continuesAfterWin) return false
        val effective = melds[player].flatMap { it.effectiveTiles }
        val concealed = if (selfDraw) hands[player] else hands[player] + tile
        val ctx = WinContext(
            allTiles = effective + concealed,
            concealedWithWin = concealed,
            selfDraw = selfDraw,
            fromKongDraw = fromKongDraw,
            discardAfterKong = discardAfterKong,
            robbedKong = robbedKong,
            isDealer = player == dealer,
            discardCount = discardCount,
            playerCount = playerCount,
        )
        val fan = FanRules.evaluate(ctx)
        wins += WinRecord(player, tile, selfDraw, discarder, robbedKong, fan)
        return true
    }

    /**
     * 血战到底的结束判定：打到只剩 1 家没胡就结束。
     *
     * @return 是否已结束
     */
    private fun endIfNeeded(): Boolean {
        // 广东推倒胡：首个胡牌立即结束（简化：接受一炮单响，不支持一炮多响）
        if (mode.endsOnFirstWin && wins.isNotEmpty()) {
            phase = Phase.OVER
            return true
        }
        // 血战到底：剩一家没胡才结束；血流成河不在此结束，只有牌墙摸完才结束
        if (!mode.continuesAfterWin && wins.size >= playerCount - 1) {
            phase = Phase.OVER
            return true
        }
        return false
    }

    /** 所有玩家手牌的牌型索引计数（测试用一致性校验）。 */
    fun allHandsCounts(): IntArray {
        val counts = IntArray(HandRules.TYPE_COUNT)
        for (hand in hands) for (tile in hand) counts[tile.index]++
        return counts
    }

    /**
     * 计算本局结算（可随时调用；查大叫/查花猪只在**本局已结束**时计入）。
     *
     * 金额口径：
     * - **点炮**：放炮者单独付给胡家 = 胡家番数（封顶 6）；一炮多响则付给每一个胡家
     * - **自摸**：所有还在打的玩家各付给胡家 = 胡家番数
     * - **直杠 / 补杠**：引杠者付 1；**暗杠**：其余未胡玩家各付 1
     * - **查大叫**（仅流局）：未听牌者付给已听牌者 1
     * - **查花猪**：花猪付给其他家 1
     */
    fun buildSettlement(): Settlement {
        val payments = mutableListOf<Payment>()
        val fanByPlayer = wins.associate { it.player to it.fan }

        // 1) 胡牌
        for (w in wins) {
            val amount = w.fan.multiplier
            if (w.selfDraw) {
                for (p in 0 until playerCount) {
                    // 血战：其余已胡的不参与付钱；血流成河：赢家继续玩、照付
                    if (p == w.player || (p in winners && !mode.continuesAfterWin)) continue
                    payments += Payment(p, w.player, amount, PayReason.SELF_DRAW)
                }
            } else {
                val from = w.discarder
                if (from == null || from !in 0 until playerCount || from == w.player) continue
                payments += Payment(from, w.player, amount, PayReason.DEAL_IN)
            }
        }

        // 2) 杠
        for (k in kongEvents) {
            val payer = k.payer
            when (k.kind) {
                KongKind.MING -> if (payer != null && payer != k.player) {
                    payments += Payment(payer, k.player, 1, PayReason.MING_GANG)
                }

                KongKind.BU -> if (payer != null && payer != k.player) {
                    payments += Payment(payer, k.player, 1, PayReason.BU_GANG)
                }

                KongKind.AN -> for (p in 0 until playerCount) {
                    if (p == k.player || (p in winners && !mode.continuesAfterWin)) continue
                    payments += Payment(p, k.player, 1, PayReason.AN_GANG)
                }
            }
        }

        // 本局还没结束时只结算已发生的胡与杠（查叫/查花猪是终局罚分）
        // 查大叫/查花猪是四川规则（需定缺），广东推倒胡不计
        if (isOver && mode.hasChajiao) {
            // 血流成河里赢家继续玩，同样纳入查叫；查花猪对已胡的由 isPig 自行排除
            val active = (0 until playerCount).filter { mode.continuesAfterWin || it !in winners }

            // 3) 查大叫：只在流局（牌墙摸完）时开
            if (wall.isEmpty()) {
                val tenpai = active.filter { isTenpai(it) }
                for (u in active.filter { it !in tenpai }) {
                    for (t in tenpai) payments += Payment(u, t, 1, PayReason.BIG_CALL)
                }
            }

            // 4) 查花猪
            val pigs = active.filter { isPig(it) }
            for (pig in pigs) {
                for (other in active.filter { it != pig }) {
                    payments += Payment(pig, other, 1, PayReason.PIG)
                }
            }
        }

        return Settlement(playerCount, payments, fanByPlayer, drawnOut = wall.isEmpty())
    }

    // ---------------------------------------------------------------- 内部推进

    private fun enterDiscardPhase(player: Int) {
        current = player
        drawnTile = null
        lastDrawFromKong = false
        lastDiscard = null
        lastDiscarder = null
        passed.clear()
        huTaken = false
        phase = Phase.DISCARD
    }

    private fun advanceAfterClaim() {
        if (robKongPending) {
            // 没人抢 → 补杠生效
            completePendingKong()
            return
        }
        val from = lastDiscarder ?: return
        lastDiscard = null
        lastDiscarder = null
        passed.clear()
        huTaken = false
        discardAfterKongFlag = false
        lastDrawFromKong = false
        if (endIfNeeded()) return
        current = nextActive(from)
        phase = if (wall.isEmpty()) Phase.OVER else Phase.DRAW
    }

    /** 被鸣走的牌要从出牌者的牌河里拿走（它进了副露）。 */
    private fun takeFromRiver(player: Int, tile: Tile) {
        if (player !in 0 until playerCount) return
        val pile = discards[player]
        val idx = pile.indexOfLast { it == tile }
        if (idx >= 0) pile.removeAt(idx)
    }

    private fun removeN(hand: MutableList<Tile>, tile: Tile, n: Int) {
        repeat(n) {
            val idx = hand.indexOfFirst { it == tile }
            check(idx >= 0) { "手牌不足 $n 张 $tile" }
            hand.removeAt(idx)
        }
        hand.sort()
    }
}

/**
 * 庄家轮转规则（每局结束后调用，算出下一局庄家）。
 *
 * - **流局**：庄家连庄
 * - **一炮多响**（同一张牌被多家胡）：放炮者坐庄
 * - 其余：第一个胡牌的人坐庄
 */
object DealerRules {
    fun nextDealer(
        firstWinners: List<Int>,
        discarderOfFirstWin: Int?,
        isDraw: Boolean,
        currentDealer: Int,
        playerCount: Int = 4,
    ): Int = when {
        isDraw -> currentDealer
        firstWinners.isEmpty() -> currentDealer
        firstWinners.size > 1 && discarderOfFirstWin != null -> discarderOfFirstWin
        else -> firstWinners.first()
    }
}
