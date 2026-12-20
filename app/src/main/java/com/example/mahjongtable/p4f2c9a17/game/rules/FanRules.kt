package com.example.mahjongtable.p4f2c9a17.game.rules

import com.example.mahjongtable.p4f2c9a17.game.model.Tile
import kotlin.math.min

/**
 * 血战到底番型表（值取自约定的番数表）。
 *
 * 和牌型三选一（平胡/碰碰胡/七对或龙七对）+ 附加番（清一色、金钩钓）
 * + 情境番（杠上花、杠上炮、抢杠胡、天胡、地胡），**全部相加后封顶 6 倍**。
 */
enum class FanPattern(val value: Int, val label: String) {
    PING_HU(1, "平胡"),
    PENG_PENG_HU(2, "碰碰胡"),
    QI_DUI(2, "七对"),
    QING_YI_SE(4, "清一色"),
    LONG_QI_DUI(4, "龙七对"),
    JIN_GOU_DIAO(4, "金钩钓"),
    GANG_SHANG_HUA(1, "杠上花"),
    GANG_SHANG_PAO(1, "杠上炮"),
    QIANG_GANG_HU(1, "抢杠胡"),
    TIAN_HU(8, "天胡"),
    DI_HU(8, "地胡"),
}

/**
 * 胡牌时的上下文，供 [FanRules.evaluate] 判定番型。
 *
 * @param allTiles 副露有效张 + 暗手 + 胡的那张，共 14 张
 * @param concealedWithWin 暗手 + 胡的那张（金钩钓看它是否只剩一对）
 * @param selfDraw 是否自摸
 * @param fromKongDraw 杠上花：胡的是杠后补的那张
 * @param discardAfterKong 杠上炮：放炮者刚杠完就打出的那张
 * @param robbedKong 抢杠胡
 * @param isDealer 是否庄家（天胡前提）
 * @param discardCount 全局已出过的牌张数（天胡/地胡前提）
 * @param playerCount 玩家数（地胡按"第一轮、还没绕回庄家"判定）
 */
data class WinContext(
    val allTiles: List<Tile>,
    val concealedWithWin: List<Tile>,
    val selfDraw: Boolean,
    val fromKongDraw: Boolean = false,
    val discardAfterKong: Boolean = false,
    val robbedKong: Boolean = false,
    val isDealer: Boolean = false,
    val discardCount: Int = 0,
    val playerCount: Int = 4,
)

/** 一次胡牌的番型结果。 */
data class FanResult(
    val patterns: List<FanPattern>,
    /** 封顶前的番数合计。 */
    val baseFan: Int,
    /** 封顶后的番数，即结算用的倍数（血战到底最多 [FanRules.MAX_MULTIPLIER] 倍）。 */
    val multiplier: Int,
) {
    val labels: List<String> get() = patterns.map { it.label }

    override fun toString(): String = "${labels.joinToString(" + ")} = ${multiplier}倍"
}

object FanRules {

    /** 封顶倍数。 */
    const val MAX_MULTIPLIER = 6

    /** 依据胡牌上下文计算番型与倍数。 */
    fun evaluate(ctx: WinContext): FanResult {
        val patterns = mutableListOf<FanPattern>()
        val allCounts = HandRules.toCounts(ctx.allTiles)

        // 和牌型（互斥）：龙七对 > 七对；否则碰碰胡 / 平胡
        when {
            HandRules.isSevenPairs(allCounts) && HandRules.isLongSevenPairs(allCounts) ->
                patterns += FanPattern.LONG_QI_DUI

            HandRules.isSevenPairs(allCounts) ->
                patterns += FanPattern.QI_DUI

            HandRules.isAllTriplets(HandRules.toCounts(ctx.concealedWithWin)) ->
                patterns += FanPattern.PENG_PENG_HU

            else -> patterns += FanPattern.PING_HU
        }

        // 附加番
        if (HandRules.isPureOneSuit(ctx.allTiles)) patterns += FanPattern.QING_YI_SE
        if (ctx.concealedWithWin.size == 2) patterns += FanPattern.JIN_GOU_DIAO

        // 情境番
        if (ctx.fromKongDraw) patterns += FanPattern.GANG_SHANG_HUA
        if (ctx.discardAfterKong) patterns += FanPattern.GANG_SHANG_PAO
        if (ctx.robbedKong) patterns += FanPattern.QIANG_GANG_HU

        // 天胡：庄家还没人出过牌就自摸；地胡：闲家在第一轮内（还没绕回庄家）自摸
        if (ctx.selfDraw && ctx.isDealer && ctx.discardCount == 0) {
            patterns += FanPattern.TIAN_HU
        } else if (ctx.selfDraw && !ctx.isDealer && ctx.discardCount < ctx.playerCount) {
            patterns += FanPattern.DI_HU
        }

        val base = patterns.sumOf { it.value }
        return FanResult(patterns, base, min(base, MAX_MULTIPLIER))
    }
}
