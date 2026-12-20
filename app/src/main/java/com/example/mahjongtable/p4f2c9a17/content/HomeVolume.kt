package com.example.mahjongtable.p4f2c9a17.content

import android.util.Log
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.example.mahjongtable.p4f2c9a17.game.engine.Claim
import com.example.mahjongtable.p4f2c9a17.game.engine.MahjongGame
import com.example.mahjongtable.p4f2c9a17.game.engine.MahjongGame.Companion.SWAP_COUNT
import com.example.mahjongtable.p4f2c9a17.game.model.Suit
import com.example.mahjongtable.p4f2c9a17.game.model.Tile
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import kotlinx.coroutines.delay

/** 应用的两个顶层页面。 */
private enum class Screen { HOME, GAME }

/**
 * 对局状态容器。
 *
 * 做成单例：牌桌（默认窗口）和 HUD（独立浮窗）是**两棵独立的 composition**，
 * 用 `remember` 持有的状态无法共享，所以状态必须放在组合树之外。
 *
 * - [game] 用 Compose 状态持有：换局时替换实例，驱动 `LaunchedEffect(game)` 重开
 * - [revision] 是状态版本号：引擎是原地修改的普通对象，Compose 感知不到变化，
 *   由场景驱动循环递增该值来触发 HUD 重组（**只重组、不销毁节点**）
 * - [ready] 是否已准备：未准备时牌墙与桌沿平行且对局不推进；每局重新准备
 */
object TableState {
    var game by mutableStateOf(MahjongGame(seed = System.currentTimeMillis()))
        private set
    var revision by mutableStateOf(0)
        private set
    var ready by mutableStateOf(false)
        private set

    fun touch() {
        revision++
    }

    fun start() {
        ready = true
        revision++
    }

    /** 换一局：进入牌局页时调用，同时把牌墙恢复成未准备的平行姿态。 */
    fun reset() {
        game = MahjongGame(seed = System.currentTimeMillis())
        ready = false
        revision++
    }

    /** 一局结束后自动开新局（保持在牌局页，需要重新点「准备」）。 */
    fun restart() {
        game = MahjongGame(seed = System.currentTimeMillis())
        ready = false
        revision++
    }

    fun claim(claim: Claim) {
        val before = game.phase
        val ok = game.claim(0, claim)
        Log.i("MahjongHud", "onClaim ${claim::class.simpleName} ok=$ok phase=$before -> ${game.phase}")
        if (ok) touch()
    }

    fun pass() {
        game.pass(0)
        Log.i("MahjongHud", "onPass phase=${game.phase}")
        touch()
    }

    fun selfDraw() {
        val ok = game.selfDrawWin()
        Log.i("MahjongHud", "onSelfDraw ok=$ok")
        if (ok) touch()
    }

    // ------------------------------------------------------------ 换三张

    /**
     * 玩家正在勾选的换出牌。
     *
     * 引擎的 `selectSwap` **只接受正好 3 张**，所以勾选过程先攒在这里，
     * 凑满 3 张才交给引擎记录。
     */
    var swapPick by mutableStateOf(emptyList<Tile>())
        private set

    /** 点手牌：在换三张阶段把它加入/移出勾选（最多 3 张）。 */
    fun toggleSwap(tile: Tile): Boolean {
        if (game.isSwapCommitted) return false
        val cur = swapPick.toMutableList()
        val at = cur.indexOfFirst { it == tile }
        if (at >= 0) {
            cur.removeAt(at)
        } else {
            if (cur.size >= SWAP_COUNT) return false
            cur.add(tile)
        }
        swapPick = cur
        if (cur.size == SWAP_COUNT) game.selectSwap(0, cur)
        touch()
        return true
    }

    /**
     * 交出换三张。
     *
     * 引擎要求**四家都选满 3 张**才交收，而 AI 不会自己选 ——
     * 所以这里顺手替三家随机选满，再一次性交收。
     */
    fun commitSwap(): Boolean {
        if (swapPick.size != SWAP_COUNT) return false
        for (p in 1 until game.playerCount) {
            if (game.swapSelectionOf(p).size != SWAP_COUNT) {
                game.selectSwap(p, game.handOf(p).shuffled().take(SWAP_COUNT))
            }
        }
        val ok = game.commitSwap()
        Log.i("MahjongHud", "commitSwap ok=$ok dir=${game.swapDirection.label}")
        if (ok) swapPick = emptyList()
        touch()
        return ok
    }

    // ------------------------------------------------------------ 定缺

    /** 选定缺门（换三张完成后才允许）。 */
    fun chooseVoid(suit: Suit): Boolean {
        if (!game.isSwapCommitted) return false
        // AI 三家自己定缺：挑手牌里张数最少的那门（最容易打干净）
        for (p in 1 until game.playerCount) {
            if (game.voidSuitOf(p) == null) {
                val pick = Suit.entries
                    .filter { !it.isHonor }
                    .minByOrNull { s -> game.handOf(p).count { it.suit == s } } ?: Suit.WAN
                game.chooseVoid(p, pick)
            }
        }
        val ok = game.chooseVoid(0, suit)
        Log.i("MahjongHud", "chooseVoid ${suit.name} ok=$ok complete=${game.isSetupComplete}")
        touch()
        return ok
    }

    // ------------------------------------------------------------ 杠

    /** 补杠（碰过、手里有第 4 张）。 */
    fun kong(tile: Tile): Boolean {
        val ok = game.addKong(tile)
        Log.i("MahjongHud", "addKong ${tile.displayName} ok=$ok")
        if (ok) touch()
        return ok
    }

    /** 暗杠（手里 4 张）。 */
    fun anKong(tile: Tile): Boolean {
        val ok = game.concealedKong(tile)
        Log.i("MahjongHud", "anKong ${tile.displayName} ok=$ok")
        if (ok) touch()
        return ok
    }
}

/**
 * 首屏容器：先显示 [HomeScreen] 首页，点「AI 对战」才进入 [AiGameScreen]。
 *
 * **单窗口**：HUD 不再是第二个浮窗，而是挂在 3D 实体上的两个面板
 * （悬浮信息面板 + 桌沿 dock 面板，见 `MahjongTableScene`）。
 */
@Composable
fun HomeVolume() {
    var screen by remember { mutableStateOf(Screen.HOME) }

    when (screen) {
        Screen.HOME -> HomeScreen(
            onStartAi = {
                TableState.reset()
                screen = Screen.GAME
            },
        )
        Screen.GAME -> AiGameScreen()
    }
}

/**
 * AI 对战页：3D 牌桌 + 挂载在实体上的两个 HUD 面板。
 *
 * 牌桌窗口里**不要**再叠任何整窗 2D 层：哪怕一层透明的全屏 Box，
 * 也会截断空间射线，让 `detectSpatialTapGesture` 一次都不回调。
 */
@Composable
private fun AiGameScreen() {
    // 进游戏的加载门：
    //   1) 先让出**一帧**，把加载指示画出来（否则 build() 在主线程跑 1~2s，UI 冻结无反馈）
    //   2) 再挂载场景触发 build()
    //   3) build() 完成 → onBuilt() 撤掉加载指示
    // 用状态门而不是写死延时（项目里当初为这个加过 1.5s delay，合并双窗口时已删）
    var sceneMounted by remember { mutableStateOf(false) }
    var building by remember { mutableStateOf(true) }

    LaunchedEffect(Unit) {
        withFrameNanos { } // 挂起到下一帧：加载指示先渲染出第一帧，再开始建场景
        sceneMounted = true
    }

    Box(modifier = Modifier.fillMaxSize()) {
        if (sceneMounted) {
            MahjongTableScene(
                game = TableState.game,
                ready = TableState.ready,
                onStateChanged = TableState::touch,
                onRoundOver = TableState::restart,
                // 换三张选中的牌 → 3D 里抬高 1/3 牌高 + 四边亮杆
                swapSelected = TableState.swapPick,
                onBuilt = { building = false },
            )
        }
        if (building) {
            // 加载指示本身**不铺满窗口**（wrapContentSize 居中），避免吃掉空间射线
            LoadingIndicator(Modifier.wrapContentSize(Alignment.Center))
        }
    }
}

/**
 * 进游戏的加载指示。
 *
 * 约束：**不能用 `fillMaxSize` / `fillMaxWidth`** —— 会把 2D View 撑到整窗，
 * 进而截断空间射线（点手牌没反应）。因此这里尺寸完全由内容决定，
 * 再用 `wrapContentSize(Alignment.Center)` 只做"居中偏移"，不改变自身大小。
 */
@Composable
private fun LoadingIndicator(modifier: Modifier = Modifier) {
    var dots by remember { mutableStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(420)
            dots = (dots + 1) % 4
        }
    }
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(26.dp))
            .background(PicoTheme.colorScheme.fillPrimary)
            .padding(horizontal = 44.dp, vertical = 30.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            "正在摆好牌桌" + ".".repeat(dots + 1),
            style = PicoTheme.typography.titleLarge,
        )
        Spacer(Modifier.height(10.dp))
        Text("四家的牌墙与手牌就位中", style = PicoTheme.typography.bodyMedium)
    }
}
