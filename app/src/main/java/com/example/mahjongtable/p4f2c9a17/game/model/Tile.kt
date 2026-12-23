package com.example.mahjongtable.p4f2c9a17.game.model

/**
 * 麻将牌的花色。
 *
 * 采用 136 张牌的标准牌型（无花牌）：万/筒/条 各 1-9，字牌 东南西北中发白。
 */
enum class Suit(val isHonor: Boolean) {
    WAN(false),
    TONG(false),
    TIAO(false),
    HONOR(true),
}

/**
 * 一张牌。[rank] 对数字牌为 1..9，对字牌为 1..7（东=1 南=2 西=3 北=4 中=5 发=6 白=7）。
 *
 * [index] 是 0..33 的全局牌型索引，用于计数数组与规则判定。
 */
data class Tile(val suit: Suit, val rank: Int) : Comparable<Tile> {

    init {
        val max = if (suit.isHonor) 7 else 9
        require(rank in 1..max) { "$suit 的 rank 必须在 1..$max，实际 $rank" }
    }

    /** 0..33 的牌型索引：万 0-8，筒 9-17，条 18-26，字 27-33。 */
    val index: Int = when (suit) {
        Suit.WAN -> rank - 1
        Suit.TONG -> 9 + rank - 1
        Suit.TIAO -> 18 + rank - 1
        Suit.HONOR -> 27 + rank - 1
    }

    val isHonor: Boolean get() = suit.isHonor

    /** 展示名，例如「一万」「五筒」「东」「中」。 */
    val displayName: String
        get() = if (isHonor) HONOR_NAMES[rank - 1] else "${CN_NUMBERS[rank - 1]}${SUIT_SUFFIX[suit]}"

    /** 数字牌的点数，字牌返回 null（不能组成顺子）。 */
    val number: Int? get() = if (isHonor) null else rank

    override fun compareTo(other: Tile): Int = index.compareTo(other.index)

    override fun toString(): String = displayName

    companion object {
        private val CN_NUMBERS = listOf("一", "二", "三", "四", "五", "六", "七", "八", "九")
        private val SUIT_SUFFIX = mapOf(Suit.WAN to "万", Suit.TONG to "筒", Suit.TIAO to "条")
        private val HONOR_NAMES = listOf("东", "南", "西", "北", "中", "发", "白")

        /** 全部 34 种牌型，按 [index] 排序。 */
        fun allTypes(): List<Tile> =
            buildList {
                for (suit in Suit.entries) {
                    val max = if (suit.isHonor) 7 else 9
                    for (rank in 1..max) add(Tile(suit, rank))
                }
            }.sortedBy { it.index }

        /** 由 0..33 的索引还原牌型。 */
        fun fromIndex(index: Int): Tile = allTypes()[index]

        /**
         * **标准 136 张牌墙**（广东推倒胡等）：万/筒/条 各 1-9、字牌 7 种，每种 4 张。
         *
         * 136 = 34 种牌型 × 4。
         */
        fun allWall(): List<Tile> = allTypes()
            .flatMap { tile -> List(4) { tile } }

        /**
         * **成都血战到底的 108 张牌墙**：万/筒/条 各 1-9、每种 4 张，**无风无花**（不含字牌）。
         *
         * 108 = 27 种数字牌 × 4。
         */
        fun sichuanWall(): List<Tile> = allTypes()
            .filter { !it.isHonor }
            .flatMap { tile -> List(4) { tile } }
    }
}
