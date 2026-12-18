package com.example.mahjongtable.p4f2c9a17.game

import com.example.mahjongtable.p4f2c9a17.game.model.Suit
import com.example.mahjongtable.p4f2c9a17.game.model.Tile

/**
 * 测试用的简谱记牌法：
 *
 * - `m` = 万，`p` = 筒，`s` = 条，`z` = 字（东=1 南=2 西=3 北=4 中=5 发=6 白=7）
 * - 例：`"123m456p11z"` 表示 一二三万、四五六筒、一对东风
 */
fun hand(spec: String): List<Tile> {
    val out = mutableListOf<Tile>()
    val pending = mutableListOf<Int>()
    for (ch in spec) {
        when {
            ch.isDigit() -> pending += ch - '0'
            ch.isWhitespace() -> Unit
            else -> {
                val suit = when (ch) {
                    'm' -> Suit.WAN
                    'p' -> Suit.TONG
                    's' -> Suit.TIAO
                    'z' -> Suit.HONOR
                    else -> error("无法识别的花色: '$ch'（$spec）")
                }
                require(pending.isNotEmpty()) { "花色前缺点数: $spec" }
                // 连续的数字逐个出牌：1111m = 四张一万
                for (rank in pending) out += Tile(suit, rank)
                pending.clear()
            }
        }
    }
    require(pending.isEmpty()) { "末尾缺点数对应的花色: $spec" }
    return out
}
