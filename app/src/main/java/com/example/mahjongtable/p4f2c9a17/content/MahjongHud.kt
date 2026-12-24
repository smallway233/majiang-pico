package com.example.mahjongtable.p4f2c9a17.content

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.TextStyle
import kotlinx.coroutines.delay
import com.example.mahjongtable.p4f2c9a17.game.engine.Claim
import com.example.mahjongtable.p4f2c9a17.game.engine.GameMode
import com.example.mahjongtable.p4f2c9a17.game.engine.MahjongGame
import com.example.mahjongtable.p4f2c9a17.game.engine.MahjongGame.Companion.SWAP_COUNT
import com.example.mahjongtable.p4f2c9a17.game.engine.PayReason
import com.example.mahjongtable.p4f2c9a17.game.engine.Phase
import com.example.mahjongtable.p4f2c9a17.game.engine.Settlement
import com.example.mahjongtable.p4f2c9a17.game.engine.effectiveTiles
import com.example.mahjongtable.p4f2c9a17.game.model.Suit
import com.example.mahjongtable.p4f2c9a17.game.model.Tile
import com.example.mahjongtable.p4f2c9a17.game.rules.HandRules
import com.pico.spatial.ui.design.Button
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text

/**
 * **悬浮信息面板**的内容（贴在牌桌上方、朝向玩家）：状态文案、庄家/牌墙、
 * 听牌与缺门提示、血战座位与终局结算。
 *
 * 与 [DockPanelContent] 分居两个挂载面板（锚点与挂载见 `MahjongTableScene`）。
 *
 * ## 为什么不再用整窗 2D 面板
 * 与 3D 牌桌同窗时，**铺满整窗的 2D 面板（哪怕一层透明全屏 Box）会截断空间射线** ——
 * `detectSpatialTapGesture` 一次都不回调、点手牌没反应；`backgroundMaterial(...)` 也会在
 * 整窗铺一层看不见的输入面，同样吃掉射线。挂载面板是世界空间里的**小区域**，
 * 且**不带碰撞体**，射线照常穿过打到手牌上。
 *
 * ## 刷新方式
 * 官方 Caution：改 `AttachmentPanelComponent` 的 content **不会自动刷新**，
 * 必须显式重置 `content { ... }`。因此由 `MahjongTableScene` 每 300ms 调
 * `refreshPanels()` 重建两个面板的内容 —— 这里**不再需要** 300ms 自刷新计时器。
 */
@Composable
fun InfoPanelContent() {
    // 面板是**独立的 Compose 视图**：靠"读 revision + 300ms 自刷新"来更新。
    // 官方 Caution 是"改 content 不会自动刷新" —— 我们不改 content，改的是状态读取，
    // 因此视图会随 Compose 状态自动重组（引擎是原地改的普通对象，必须靠 revision 才能感知）。
    val revision = TableState.revision
    var refreshTick by remember { mutableStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(300)
            refreshTick++
        }
    }
    @Suppress("UNUSED_VARIABLE") val forceRecompose = revision + refreshTick

    val game = TableState.game
    val ready = TableState.ready
    val swapPick = TableState.swapPick
    // 练习模式由玩家代任意座位操作：鸣牌看**哪家能鸣**，回合看 game.current；
    // 其余玩法固定 0 号（玩家自己）
    val practice = game.mode == GameMode.PRACTICE
    val claimSeat = if (ready && game.phase == Phase.CLAIM) {
        if (practice) {
            (0 until game.playerCount).firstOrNull { game.claimsFor(it).isNotEmpty() }
        } else {
            0.takeIf { game.claimsFor(0).isNotEmpty() }
        }
    } else null
    val claims = claimSeat?.let { game.claimsFor(it) } ?: emptyList<Claim>()
    val activeSeat = if (practice) game.current else 0
    val myTurn = ready && game.isSetupComplete && game.isTurnOf(activeSeat)
    val canDiscard = myTurn && game.phase == Phase.DISCARD
    val waits = if (ready && game.isSetupComplete) game.waitsFor(activeSeat) else emptyList()
    val status = statusText(game, ready, claimSeat)

    Column(
        modifier = Modifier
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // ---- 状态（大字）+ 庄家/牌墙 ----
        Row(
            modifier = Modifier
                // 收缩宽度：面板尺寸必须由内容决定。**任何 fillMaxSize/fillMaxWidth 都会把
                // 面板 View 撑到窗口大小，进而整片吃掉空间射线**（= 点手牌没反应）
                // 底色取主题 fillPrimary 并锁满 alpha：面板背后是牌桌与房间，半透明会透出背景
                .clip(RoundedCornerShape(percent = 50))
                .background(PicoTheme.colorScheme.fillPrimary.copy(alpha = 1f))
                .padding(horizontal = 20.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(status, style = PicoTheme.typography.headlineLarge)
            Spacer(Modifier.weight(1f))
            if (ready) {
                Text(tableInfoText(game), style = PicoTheme.typography.titleMedium)
            } else {
                Text(game.mode.subtitle, style = PicoTheme.typography.titleMedium)
            }
        }

        // ---- 提示 / 终局结算 ----
        if (game.isOver && ready) {
            SettlementBlock(game = game)
        } else {
            val middle = middleText(game, ready, swapPick, waits, canDiscard, activeSeat)
            if (middle != null) {
                Pill(middle, PicoTheme.typography.titleLarge)
            }
        }
    }
}

/**
 * **桌沿 dock 面板**的内容（贴在 0 号玩家一侧的桌沿）：所有**可点击的操作**。
 *
 * 分工原则：数据看信息面板，操作按这里 —— 与"信息悬浮在牌桌上、按钮放在桌沿"的诉求一致。
 * 按钮 onClick 由 [TableState] 提供；面板本身无碰撞体，不会挡住手牌射线。
 */
@Composable
fun DockPanelContent(onExit: () -> Unit = {}) {
    // 同 InfoPanelContent：读 revision + 300ms 自刷新，保证按钮可用性跟着状态走
    val revision = TableState.revision
    var refreshTick by remember { mutableStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(300)
            refreshTick++
        }
    }
    @Suppress("UNUSED_VARIABLE") val forceRecompose = revision + refreshTick

    val game = TableState.game
    val ready = TableState.ready
    val swapPick = TableState.swapPick
    // 座位泛化同 InfoPanelContent：练习模式代任意座位操作，其余玩法固定 0 号
    val practice = game.mode == GameMode.PRACTICE
    val claimSeat = if (ready && game.phase == Phase.CLAIM) {
        if (practice) {
            (0 until game.playerCount).firstOrNull { game.claimsFor(it).isNotEmpty() }
        } else {
            0.takeIf { game.claimsFor(0).isNotEmpty() }
        }
    } else null
    val claims = claimSeat?.let { game.claimsFor(it) } ?: emptyList<Claim>()
    val activeSeat = if (practice) game.current else 0
    val myTurn = ready && game.isSetupComplete && game.isTurnOf(activeSeat)
    val canDiscard = myTurn && game.phase == Phase.DISCARD

    Column(
        modifier = Modifier
            .padding(horizontal = 18.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // ---- 未开局：操作按钮（退出）靠左，「准备」放最右侧 ----
        if (!ready) {
            DockRow {
                Text("点「准备」开始对局", style = PicoTheme.typography.titleLarge)
                Button(onClick = onExit) {
                    Text("退出到首页", style = PicoTheme.typography.titleLarge)
                }
                Spacer(Modifier.weight(1f))
                Button(onClick = { TableState.start() }) {
                    Text("准备", style = PicoTheme.typography.titleLarge)
                }
            }
            return@Column
        }

        // ---- 开局阶段一：换三张（点手牌选 3 张 → 送出）----
        if (!game.isSwapCommitted) {
            DockRow {
                Button(
                    onClick = { TableState.commitSwap() },
                    enabled = swapPick.size == SWAP_COUNT,
                ) {
                    Text("送出", style = PicoTheme.typography.titleLarge)
                }
                Spacer(Modifier.weight(1f))
                Text(
                    text = if (swapPick.isEmpty()) "点手牌选 $SWAP_COUNT 张换出"
                    else "已选 ${swapPick.size}/$SWAP_COUNT：" + swapPick.joinToString("、") { it.displayName },
                    style = PicoTheme.typography.titleLarge,
                )
            }
        }

        // ---- 开局阶段二：定缺 ----
        if (game.isSwapCommitted && !game.isSetupComplete) {
            DockRow {
                Suit.entries.filter { !it.isHonor }.forEach { suit ->
                    Button(onClick = { TableState.chooseVoid(suit) }) {
                        Text(voidLabel(suit), style = PicoTheme.typography.titleLarge)
                    }
                }
                Spacer(Modifier.weight(1f))
                Text("定缺：挑一门打完", style = PicoTheme.typography.titleLarge)
            }
        }

        // ---- 行牌：鸣牌（碰 / 杠 / 胡 / 过）----
        if (game.isSetupComplete && claims.isNotEmpty()) {
            DockRow {
                claims.forEach { claim ->
                    Button(onClick = { TableState.claim(claim, claimSeat ?: 0) }) {
                        Text(claimLabel(claim), style = PicoTheme.typography.titleLarge)
                    }
                }
                Button(onClick = { TableState.pass(claimSeat ?: 0) }) {
                    Text("过", style = PicoTheme.typography.titleLarge)
                }
            }
        } else if (canDiscard) {
            // ---- 当前回合座位：补杠 / 暗杠 / 自摸 ----
            val buKongs = game.availableKongs(activeSeat)
            val anKongs = game.availableAnKongs(activeSeat)
            val selfDraw = canSelfDraw(game, activeSeat)
            if (buKongs.isNotEmpty() || anKongs.isNotEmpty() || selfDraw) {
                DockRow {
                    buKongs.forEach { tile ->
                        Button(onClick = { TableState.kong(tile) }) {
                            Text("补杠·${tile.displayName}", style = PicoTheme.typography.titleLarge)
                        }
                    }
                    anKongs.forEach { tile ->
                        Button(onClick = { TableState.anKong(tile) }) {
                            Text("暗杠·${tile.displayName}", style = PicoTheme.typography.titleLarge)
                        }
                    }
                    if (selfDraw) {
                        Button(onClick = { TableState.selfDraw() }) {
                            Text("自摸", style = PicoTheme.typography.titleLarge)
                        }
                    }
                }
            }
        }

        // ---- 练习模式：随时重开（自由牌局，不做局间自动重开）；操作按钮同样靠左 ----
        if (practice) {
            DockRow {
                Button(onClick = { TableState.restart() }) {
                    Text("重开一局", style = PicoTheme.typography.titleLarge)
                }
                Spacer(Modifier.weight(1f))
                Text("练习模式 · 点任意一家手牌代打", style = PicoTheme.typography.titleLarge)
            }
        }

        // ---- 退出到首页：开局后不可中途退出，**练习模式与人机练习除外**；一局结束可退出 ----
        val canExit = game.isOver || practice
        DockRow {
            Button(onClick = onExit, enabled = canExit) {
                Text(
                    text = if (canExit) "退出到首页" else "对局中不可退出",
                    style = PicoTheme.typography.titleLarge,
                )
            }
        }
    }
}

/** dock 里的一行：横排、居中、按钮间距统一。 */
@Composable
private fun DockRow(content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit) {
    Row(
        modifier = Modifier.wrapContentWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

/** 统一的药丸底衬（不透明 fillPrimary）。 */
@Composable
private fun Pill(text: String, style: TextStyle) {
    Text(
        text = text,
        modifier = Modifier
            .clip(RoundedCornerShape(percent = 50))
            .background(PicoTheme.colorScheme.fillPrimary.copy(alpha = 1f))
            .padding(horizontal = 24.dp, vertical = 12.dp),
        style = style,
    )
}

/**
 * 终局结算：按事由分段列出支付明细 + 每家净变化。
 *
 * 血战到底一局可能同时有多个胡家，所以用 [Settlement] 而不是单个 winner。
 * 这里**不用 `remember(revision)`**：面板内容每次被显式重置即整段重算，
 * 依赖 remember 反而可能吃到旧缓存。
 */
@Composable
private fun SettlementBlock(game: MahjongGame) {
    val settlement = runCatching { game.buildSettlement() }.getOrNull()
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Pill(resultText(game), PicoTheme.typography.headlineMedium)
        if (settlement == null) return@Column

        // 每家净变化（正 = 赢）
        val nets = (0 until game.playerCount).joinToString("   ") { p ->
            val d = settlement.deltaOf(p)
            "${p + 1}号 ${if (d >= 0) "+$d" else d.toString()}"
        }
        Text(nets, style = PicoTheme.typography.titleLarge)

        // 按事由分段；最多 4 行，避免结算把面板撑得过高
        PayReason.entries
            .mapNotNull { reason -> settlement.paymentsOf(reason).takeIf { it.isNotEmpty() } }
            .take(4)
            .forEach { list ->
                val reason = list.first().reason
                val detail = list.joinToString("、") { "${it.from + 1}→${it.to + 1} ×${it.amount}" }
                Text("${reason.label}：$detail", style = PicoTheme.typography.titleMedium)
            }

        // 花猪标记（结束时还留三门花色的那家）
        val pigs = (0 until game.playerCount).filter { game.isPig(it) }
        if (pigs.isNotEmpty()) {
            Text("花猪：" + pigs.joinToString("、") { "${it + 1}号" }, style = PicoTheme.typography.titleMedium)
        }
    }
}

/** 状态行右侧：谁坐庄 + 牌墙剩余张数。 */
private fun tableInfoText(game: MahjongGame): String =
    (if (game.dealer == 0) "你坐庄" else "${game.dealer + 1} 号坐庄") +
        " · 墙 ${game.wall.size}"

private fun statusText(game: MahjongGame, ready: Boolean, claimSeat: Int?): String = when {
    !ready -> "点「准备」开始对局"
    !game.isSwapCommitted ->
        "换三张 · ${game.swapDirection.label} → 传给 ${game.swapTargetOf(0) + 1} 号家"
    !game.isVoidChosen -> "定缺：选一门花色（万 / 筒 / 条）"
    game.isOver -> "本局结束"
    claimSeat != null && claimSeat != 0 -> "轮到 ${claimSeat + 1} 号位：可鸣牌"
    claimSeat != null -> "轮到你：可碰 / 杠 / 胡"
    // 练习模式下非 0 号位的回合由玩家代打，不能显示"AI 思考中"
    game.mode == GameMode.PRACTICE && game.phase == Phase.DISCARD && game.current != 0 ->
        "点 ${game.current + 1} 号位的手牌出牌"
    game.mode == GameMode.PRACTICE && game.phase == Phase.DRAW ->
        "摸牌中…（${game.current + 1} 号位）"
    // 你刚出完牌、在等别人鸣牌：此时 current 仍是 0，容易被误读成"1 号位在思考"
    game.phase == Phase.CLAIM && game.current == 0 -> "等待其他家响应你的出牌…"
    game.isTurnOf(0) && game.phase == Phase.DISCARD -> "轮到你出牌"
    game.isTurnOf(0) && game.phase == Phase.DRAW -> "轮到你摸牌…"
    // 血流成河胡后继续玩；血战/广东胡后只能观战
    0 in game.winners && game.mode.continuesAfterWin -> "你已胡牌 · 继续玩"
    0 in game.winners -> "你已胡牌 · 观战中"
    else -> "AI 思考中…（${game.current + 1} 号位）"
}

/** 提示文字（null = 不显示）。[seat] = 当前操作座位（练习模式可能非 0）。 */
private fun middleText(
    game: MahjongGame,
    ready: Boolean,
    swapPick: List<Tile>,
    waits: List<Tile>,
    canDiscard: Boolean,
    seat: Int,
): String? = when {
    !ready -> null
    !game.isSwapCommitted -> "方向已定，按提示点手牌换牌；四家都交齐后自动交收"
    !game.isVoidChosen -> "各家缺门：" + voidInfo(game)
    waits.isNotEmpty() -> "听：" + waits.joinToString("、") { it.displayName }
    canDiscard && !game.isVoidCleared(seat) -> "先打缺门：${voidLabel(game.voidSuitOf(seat))}"
    canDiscard && seat != 0 -> "点 ${seat + 1} 号位的手牌出牌"
    canDiscard -> "未听 —— 点击自己的手牌出牌"
    else -> "缺 ${voidLabel(game.voidSuitOf(seat))} · 骰 ${game.dice.joinToString(" + ")} = ${game.diceTotal}"
}

/** 各家缺门一览（血战里缺门是明牌信息，方便玩家判断能不能碰杠胡）。 */
private fun voidInfo(game: MahjongGame): String =
    game.voidSuits().mapIndexed { p, suit -> "${p + 1}号:${voidLabel(suit)}" }.joinToString("  ")

private fun voidLabel(suit: Suit?): String = when (suit) {
    Suit.WAN -> "万"
    Suit.TONG -> "筒"
    Suit.TIAO -> "条"
    null -> "—"
    Suit.HONOR -> "字"
}

/** [seat] 座位当前能否自摸（含定缺前提：缺门已打完）。 */
private fun canSelfDraw(game: MahjongGame, seat: Int): Boolean {
    if (!game.isTurnOf(seat) || game.phase != Phase.DISCARD) return false
    if (game.voidSuitOf(seat) != null && !game.isVoidCleared(seat)) return false
    val effective = game.melds[seat].flatMap { it.effectiveTiles }
    val tiles = effective + game.handOf(seat)
    if (tiles.size != HandRules.WINNING_SIZE) return false
    // 血战/血流用无字牌的简化胡型，广东（136 张）含字牌、走标准胡型
    return if (game.mode.hasVoid) HandRules.isBloodWinningHand(tiles)
    else HandRules.isWinningHand(tiles)
}

private fun resultText(game: MahjongGame): String = when {
    game.winners.isEmpty() -> "流局"
    game.winners.size == 1 && game.winners[0] == 0 -> "你胡了！"
    else -> "胡牌：" + game.winners.joinToString("、") { "${it + 1} 号" }
}

private fun claimLabel(claim: Claim): String = when (claim) {
    is Claim.Hu -> "胡"
    is Claim.Peng -> "碰"
    is Claim.MingGang -> "杠"
    is Claim.Chi -> "吃"
}
