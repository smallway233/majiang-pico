package com.example.mahjongtable.p4f2c9a17.game.engine

import com.example.mahjongtable.p4f2c9a17.game.rules.FanResult

/** 结算事由。 */
enum class PayReason(val label: String) {
    /** 点炮（一炮多响时对每个胡家各一笔）。 */
    DEAL_IN("点炮"),

    /** 自摸（所有还在打的玩家各付一笔）。 */
    SELF_DRAW("自摸"),

    /** 直杠：引杠者单独付。 */
    MING_GANG("直杠"),

    /** 补杠（面下杠）：引杠者付；被抢杠则此笔不成立。 */
    BU_GANG("补杠"),

    /** 暗杠：其余未胡玩家各付一笔。 */
    AN_GANG("暗杠"),

    /** 查大叫：流局时未听牌者赔给已听牌者。 */
    BIG_CALL("查大叫"),

    /** 查花猪：花猪赔给其他家。 */
    PIG("查花猪"),
}

/** 一笔支付：[from] 付给 [to] 共 [amount]。 */
data class Payment(val from: Int, val to: Int, val amount: Int, val reason: PayReason) {
    init {
        require(amount > 0) { "支付金额必须为正：$this" }
        require(from != to) { "不能自己付给自己：$this" }
    }
}

/**
 * 一局血战到底的结算结果。
 *
 * @param playerCount 玩家数（用于生成 [deltas]）
 * @param payments 全部支付明细
 * @param fanByPlayer 每位胡牌者的番型结果（供 UI 展示）
 * @param drawnOut 是否牌墙摸完（流局）—— 查大叫只在流局时结算
 */
data class Settlement(
    val playerCount: Int,
    val payments: List<Payment>,
    val fanByPlayer: Map<Int, FanResult>,
    val drawnOut: Boolean,
) {
    /** 每家净变化，正 = 赢，负 = 输。 */
    val deltas: IntArray = IntArray(playerCount).also { delta ->
        for (p in payments) {
            delta[p.from] -= p.amount
            delta[p.to] += p.amount
        }
    }

    fun deltaOf(player: Int): Int = deltas[player]

    /** 某玩家一共收了多少。 */
    fun receivedBy(player: Int): Int = payments.filter { it.to == player }.sumOf { it.amount }

    /** 某玩家一共付了多少。 */
    fun paidBy(player: Int): Int = payments.filter { it.from == player }.sumOf { it.amount }

    /** 按事由分组，便于 UI 分段展示。 */
    fun paymentsOf(reason: PayReason): List<Payment> = payments.filter { it.reason == reason }
}
