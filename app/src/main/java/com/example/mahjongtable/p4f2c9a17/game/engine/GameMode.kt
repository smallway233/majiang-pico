package com.example.mahjongtable.p4f2c9a17.game.engine

/**
 * 可选玩法。引擎（[MahjongGame]）与 UI 都按这里的开关分支，避免散落的模式判断。
 *
 * - [BLOOD_WAR]：成都血战到底（默认，现行为）
 * - [BLOOD_FLOW]：血流成河 —— 与血战同规则，但**胡牌者继续玩**、可重复胡，只有牌墙摸完才结束
 * - [GUANGDONG]：广东推倒胡 —— 136 张含字牌、可吃、无换三张/定缺、首个胡牌即结束
 * - [PRACTICE]：练习模式（自由牌局）—— 规则同血战，但无 AI、四家都由玩家点牌
 *
 * @param label 玩法名（选择页主标题）
 * @param subtitle 选择页副标题
 * @param hasSwap 是否有换三张
 * @param hasVoid 是否有定缺（同时决定查大叫/查花猪是否计入结算 —— 它们是四川规则）
 * @param allowChi 是否能吃（仅上家打出的牌）
 * @param wallSize 牌墙总张数（108 = 无字牌，136 = 含字牌）
 * @param typeCount 听牌/胡牌判定用的牌型数（27 = 无字牌，34 = 含字牌）
 * @param endsOnFirstWin 首个胡牌是否立即结束（广东推倒胡"推倒胡"即胡即止）
 */
enum class GameMode(
    val label: String,
    val subtitle: String,
    val hasSwap: Boolean,
    val hasVoid: Boolean,
    val allowChi: Boolean,
    val wallSize: Int,
    val typeCount: Int,
    val endsOnFirstWin: Boolean,
) {
    BLOOD_WAR(
        label = "成都血战到底",
        subtitle = "108 张 · 换三张 · 定缺 · 血战到底",
        hasSwap = true,
        hasVoid = true,
        allowChi = false,
        wallSize = 108,
        typeCount = 27,
        endsOnFirstWin = false,
    ),

    BLOOD_FLOW(
        label = "血流成河",
        subtitle = "108 张 · 换三张 · 定缺 · 胡后继续玩",
        hasSwap = true,
        hasVoid = true,
        allowChi = false,
        wallSize = 108,
        typeCount = 27,
        endsOnFirstWin = false,
    ),

    GUANGDONG(
        label = "广东推倒胡",
        subtitle = "136 张 · 含字牌 · 可吃碰杠 · 首胡即止",
        hasSwap = false,
        hasVoid = false,
        allowChi = true,
        wallSize = 136,
        typeCount = 34,
        endsOnFirstWin = true,
    ),

    PRACTICE(
        label = "练习模式",
        subtitle = "自由牌局 · 无 AI · 四家随你操控",
        hasSwap = true,
        hasVoid = true,
        allowChi = false,
        wallSize = 108,
        typeCount = 27,
        endsOnFirstWin = false,
    );

    /** 是否有开局前置工序（换三张/定缺）。 */
    val usesSetup: Boolean get() = hasSwap || hasVoid

    /** 胡牌后是否继续玩（血流成河）。 */
    val continuesAfterWin: Boolean get() = this == BLOOD_FLOW

    /** 结算是否计入查大叫/查花猪（四川规则，需定缺）。 */
    val hasChajiao: Boolean get() = hasVoid
}
