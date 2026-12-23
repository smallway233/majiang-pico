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
import com.example.mahjongtable.p4f2c9a17.game.engine.GameMode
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

/** 应用的三个顶层页面：首页 → 玩法选择 → 牌局。 */
private enum class Screen { HOME, MODE_SELECT, GAME }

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

    /** 换一局**指定玩法**：玩法选择页选定后调用，同时把牌墙恢复成未准备的平行姿态。 */
    fun reset(mode: GameMode = GameMode.BLOOD_WAR) {
        game = MahjongGame(mode = mode, seed = System.currentTimeMillis())
        ready = false
        // 换局后手牌整体换掉，旧的勾选下标会错位/越界 → 必须清空
        swapIndices = emptyList()
        revision++
    }

    /** 一局结束后自动开新局（**保持当前玩法**，只换牌序；需要重新点「准备」）。 */
    fun restart() {
        game = MahjongGame(mode = game.mode, seed = System.currentTimeMillis())
        ready = false
        // 同 reset：新一局手牌不同，勾选下标一律作废
        swapIndices = emptyList()
        revision++
    }

    /** 玩家选择「碰 / 杠 / 胡」。练习模式由玩家代任意座位出招，故带座位号（默认 0 号）。 */
    fun claim(claim: Claim, seat: Int = 0) {
        val before = game.phase
        val ok = game.claim(seat, claim)
        Log.i("MahjongHud", "onClaim seat=$seat ${claim::class.simpleName} ok=$ok phase=$before -> ${game.phase}")
        if (ok) touch()
    }

    /** 玩家选择「过」（座位号同 [claim]）。 */
    fun pass(seat: Int = 0) {
        game.pass(seat)
        Log.i("MahjongHud", "onPass seat=$seat phase=${game.phase}")
        touch()
    }

    fun selfDraw() {
        val ok = game.selfDrawWin()
        Log.i("MahjongHud", "onSelfDraw ok=$ok")
        if (ok) touch()
    }

    // ------------------------------------------------------------ 换三张

    /**
     * 玩家正在勾选的换出牌 —— **按手牌下标（实例），不按牌值**。
     *
     * `Tile` 是 `data class`、按值相等：用牌值做集合会把「两张相同的牌」判成一张 ——
     * 点第二张一万反而命中 `indexOfFirst { it == tile }` 走**移除**分支，选中数不增反减。
     * 手牌下标唯一，同名牌互不干扰。
     *
     * 引擎的 `selectSwap` **只接受正好 3 张**，所以勾选过程先攒在这里，
     * 凑满 3 张才交给引擎记录。
     */
    var swapIndices by mutableStateOf(emptyList<Int>())
        private set

    /**
     * 由下标派生出牌值列表（**允许同名牌重复出现**），供引擎与 HUD 使用。
     *
     * 越界下标（手牌变短后）会被 `mapNotNull` 丢掉，天然失效。
     */
    val swapPick: List<Tile>
        get() = swapIndices.mapNotNull { i -> game.handOf(0).getOrNull(i) }

    /** 点手牌：按**手牌下标**加入/移出勾选（最多 3 张）。 */
    fun toggleSwap(handIndex: Int): Boolean {
        if (game.isSwapCommitted) return false
        if (handIndex !in 0 until game.handOf(0).size) return false
        val cur = swapIndices.toMutableList()
        val at = cur.indexOf(handIndex)
        if (at >= 0) {
            cur.removeAt(at)
        } else {
            if (cur.size >= SWAP_COUNT) return false
            cur.add(handIndex)
        }
        swapIndices = cur
        if (cur.size == SWAP_COUNT) game.selectSwap(0, swapPick)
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
        if (swapIndices.size != SWAP_COUNT) return false
        for (p in 1 until game.playerCount) {
            if (game.swapSelectionOf(p).size != SWAP_COUNT) {
                game.selectSwap(p, game.handOf(p).shuffled().take(SWAP_COUNT))
            }
        }
        val ok = game.commitSwap()
        Log.i("MahjongHud", "commitSwap ok=$ok dir=${game.swapDirection.label}")
        if (ok) swapIndices = emptyList()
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
 * 首屏容器：首页 [HomeScreen] → 点「AI 对战」进玩法选择页 [ModeSelectScreen] →
 * 选定玩法后进入牌局 [AiGameScreen]。
 *
 * **单窗口**：HUD 不再是第二个浮窗，而是挂在 3D 实体上的两个面板
 * （悬浮信息面板 + 桌沿 dock 面板，见 `MahjongTableScene`）。
 */
@Composable
fun HomeVolume() {
    var screen by remember { mutableStateOf(Screen.HOME) }

    when (screen) {
        Screen.HOME -> HomeScreen(
            onChooseMode = { screen = Screen.MODE_SELECT },
        )
        Screen.MODE_SELECT -> ModeSelectScreen(
            onSelectMode = { mode ->
                TableState.reset(mode)
                screen = Screen.GAME
            },
            onBack = { screen = Screen.HOME },
        )
        Screen.GAME -> AiGameScreen(onExit = { screen = Screen.HOME })
    }
}

/**
 * AI 对战页：3D 牌桌 + 挂载在实体上的两个 HUD 面板。
 *
 * 牌桌窗口里**不要**再叠任何整窗 2D 层：哪怕一层透明的全屏 Box，
 * 也会截断空间射线，让 `detectSpatialTapGesture` 一次都不回调。
 */
@Composable
private fun AiGameScreen(onExit: () -> Unit = {}) {
    // 状态门：先让出**一帧**让 Compose 把本屏画完，再挂载场景触发 build()
    // （build() 在主线程跑 1~2s，这是 SDK 限制，无法在期间刷新 UI）
    var sceneMounted by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        withFrameNanos { }
        sceneMounted = true
    }

    // 加载指示用 **3D 发财牌在桌面正中央自转**（见 MahjongTableScene.buildLoadSpinner），
    // 不再放任何 2D 窗口浮层 —— 用户明确要求"进游戏加载不要用窗口"
    Box(modifier = Modifier.fillMaxSize()) {
        if (sceneMounted) {
            MahjongTableScene(
                game = TableState.game,
                ready = TableState.ready,
                onStateChanged = TableState::touch,
                onRoundOver = TableState::restart,
                // 换三张选中的**手牌下标** → 3D 里抬高 1/3 牌高 + 四边亮杆
                // （按下标而非牌值：两张同名牌不会被一起高亮）
                swapIndices = TableState.swapIndices,
                onExit = onExit,
            )
        }
    }
}
