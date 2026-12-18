package com.example.mahjongtable.p4f2c9a17.content

import android.util.Log
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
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
import com.example.mahjongtable.p4f2c9a17.game.engine.Claim
import com.example.mahjongtable.p4f2c9a17.game.engine.MahjongGame
import com.example.mahjongtable.p4f2c9a17.game.engine.Phase
import com.example.mahjongtable.p4f2c9a17.game.engine.effectiveTiles
import com.example.mahjongtable.p4f2c9a17.game.model.Tile
import com.example.mahjongtable.p4f2c9a17.game.rules.HandRules
import com.pico.spatial.ui.design.Button
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import kotlinx.coroutines.delay

/**
 * HUD 浮窗的内容：牌局状态、鸣牌按钮、听牌提示、终局结算。
 *
 * **HUD 必须待在独立的 WindowContainer 里**（见 `mainApp`）。之前 HUD 与 3D 牌桌同处一个窗口，
 * 铺满整窗的 2D 面板会截断空间射线 —— 表现为「点手牌没反应」，把 HUD 隐藏掉就恢复正常。
 * 拆成两个窗口后，牌桌窗口里只剩 3D 内容，射线可以正常打到手牌上。
 */
@Composable
fun MahjongHudWindow() {
    MahjongHud(
        game = TableState.game,
        revision = TableState.revision,
        ready = TableState.ready,
        onReady = TableState::start,
        onClaim = TableState::claim,
        onPass = TableState::pass,
        onSelfDraw = TableState::selfDraw,
    )
}

/**
 * 牌局 HUD。
 *
 * 项目硬规则：2D UI 只用 SpatialUI。所有文字用 `style = PicoTheme.typography.<role>`
 * 选取主题字号（**不写死 fontSize**），颜色完全走主题默认（不传 color）。
 *
 * [revision] 是对局状态版本号：引擎是原地修改的普通对象，Compose 感知不到变化，
 * 由驱动循环递增该值来触发**重组**（只重组、不销毁节点 —— 千万别再用 `key(revision)` 包裹）。
 */
@Composable
fun MahjongHud(
    game: MahjongGame,
    revision: Int,
    ready: Boolean,
    onReady: () -> Unit,
    onClaim: (Claim) -> Unit,
    onPass: () -> Unit,
    onSelfDraw: () -> Unit,
) {
    // 注意：**不要**用 key(revision) 包裹本体 —— key 在每次 revision 变化时销毁并重建整棵节点，
    // 而 revision 在等待期间每 120ms 递增一次，按钮会在按压过程中被重建，
    // 导致 onClick 永远不触发（实测：按钮有按压阴影反馈，但点了没反应）。
    // 直接用 revision 作参数即可触发重组：参数变化只重组、不销毁节点。
    // 自刷新计时器：每 300ms 触发一次重组。
    // **不依赖驱动循环是否通知** —— 之前只要漏掉一次通知，状态文案就会永远停在旧值
    // （实测卡在"轮到你摸牌…"，真实状态却是"轮到你出牌"）。
    var refreshTick by remember { mutableStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(300)
            refreshTick++
        }
    }

    val claims = if (ready && game.phase == Phase.CLAIM) game.claimsFor(0) else emptyList<Claim>()
    val myTurn = ready && game.phase == Phase.DISCARD && game.current == 0
    val waits = if (ready) playerWaits(game) else emptyList()
    val status = if (ready) statusText(game, claims.isNotEmpty()) else "点「准备」开始对局"
    // 读取 refreshTick 以建立重组依赖：计时器每跳一次，上面的 status 就重算一次
    @Suppress("UNUSED_VARIABLE") val forceRecompose = refreshTick

    // 只在状态文案真正变化时打一条（低频，不会冲掉其它日志）
    LaunchedEffect(status) {
        Log.i("MahjongHud", "status -> $status (phase=${game.phase} cur=${game.current})")
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // ---- 状态（大字，玩家必看）----
        Row(
            modifier = Modifier
                .fillMaxWidth()
                // 底色取主题的 fillPrimary 并把 alpha 锁满：HUD 背后是透出来的房间与牌桌，
                // 半透明底色会透出背景，必须不透明。
                // **不要加 backgroundMaterial(...)**：系统材质会在整窗铺一层
                // 看不见的输入面，把空间射线的点击全部吃掉，表现为"点手牌没反应"。
                .clip(RoundedCornerShape(percent = 50))
                .background(PicoTheme.colorScheme.fillPrimary.copy(alpha = 1f))
                .padding(horizontal = 24.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(status, style = PicoTheme.typography.headlineLarge)
            Spacer(Modifier.weight(1f))
            if (ready) {
                // 准备之后：庄家（谁坐庄由开局骰子决定）+ 牌墙剩余
                Text(tableInfoText(game), style = PicoTheme.typography.titleMedium)
            } else {
                Button(onClick = onReady) {
                    Text("准备", style = PicoTheme.typography.titleLarge)
                }
            }
        }

        // ---- 鸣牌按钮：紧跟状态行，保证在视线内 ----
        if (claims.isNotEmpty()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                claims.forEach { claim ->
                    Button(onClick = { onClaim(claim) }) {
                        Text(claimLabel(claim), style = PicoTheme.typography.titleLarge)
                    }
                }
                Button(onClick = onPass) {
                    Text("过", style = PicoTheme.typography.titleLarge)
                }
            }
        } else if (myTurn && canSelfDraw(game)) {
            Button(onClick = onSelfDraw) {
                Text("胡", style = PicoTheme.typography.titleLarge)
            }
        }

        // ---- 提示文字：听牌 / 出牌提示 / 骰子点数 ----
        val middle = when {
            !ready -> null
            game.isOver -> resultText(game)
            waits.isNotEmpty() -> "听：" + waits.joinToString("、") { it.displayName }
            myTurn -> "未听 —— 点击自己的手牌出牌"
            // 别人的回合时，把开局骰子的点数显示出来（3D 里骰子就在桌面中心）
            else -> "骰子 ${game.dice.joinToString(" + ")} = ${game.diceTotal}"
        }
        if (middle != null) {
            Text(
                text = middle,
                modifier = Modifier
                    .clip(RoundedCornerShape(percent = 50))
                    .background(PicoTheme.colorScheme.fillPrimary.copy(alpha = 1f))
                    .padding(horizontal = 24.dp, vertical = 12.dp),
                style = if (game.isOver) {
                    PicoTheme.typography.headlineMedium
                } else {
                    PicoTheme.typography.titleLarge
                },
            )
        }
    }
}

/** 状态行右侧：谁坐庄 + 牌墙剩余张数。 */
private fun tableInfoText(game: MahjongGame): String =
    (if (game.dealer == 0) "你坐庄" else "${game.dealer + 1} 号坐庄") +
        " · 墙 ${game.wall.size}"

/** 玩家的听牌列表（含副露后的有效张数）。 */
private fun playerWaits(game: MahjongGame): List<Tile> {
    if (game.isOver) return emptyList()
    val effective = game.melds[0].flatMap { it.effectiveTiles }
    val concealed = game.handOf(0)
    if (effective.size + concealed.size != HandRules.WINNING_SIZE - 1) return emptyList()
    return HandRules.winningWaits(effective + concealed)
}

/** 玩家当前能否自摸胡牌。 */
private fun canSelfDraw(game: MahjongGame): Boolean {
    if (game.phase != Phase.DISCARD || game.current != 0) return false
    val effective = game.melds[0].flatMap { it.effectiveTiles }
    return HandRules.isWinningHand(effective + game.handOf(0))
}

private fun statusText(game: MahjongGame, hasClaim: Boolean): String = when {
    game.isOver -> "本局结束"
    hasClaim -> "轮到你：可以吃 / 碰 / 杠 / 胡"
    // 你刚出完牌、在等别人鸣牌：此时 current 仍是 0，容易被误读成"1 号位在思考"
    game.phase == Phase.CLAIM && game.current == 0 -> "等待其他家响应你的出牌…"
    game.phase == Phase.DISCARD && game.current == 0 -> "轮到你出牌"
    game.phase == Phase.DRAW && game.current == 0 -> "轮到你摸牌…"
    else -> "AI 思考中…（${game.current + 1} 号位）"
}

private fun resultText(game: MahjongGame): String = when {
    game.winner == 0 -> "你胡了！"
    game.winner != null -> "${game.winner!! + 1} 号位胡牌"
    else -> "流局"
}

private fun claimLabel(claim: Claim): String = when (claim) {
    is Claim.Hu -> "胡"
    is Claim.Peng -> "碰"
    is Claim.MingGang -> "杠"
    is Claim.Chi -> "吃"
}
