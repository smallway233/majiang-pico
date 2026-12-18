package com.example.mahjongtable.p4f2c9a17.content

import android.util.Log
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.example.mahjongtable.p4f2c9a17.game.engine.Claim
import com.example.mahjongtable.p4f2c9a17.game.engine.MahjongGame
import com.pico.spatial.ui.platform.containers.LocalSpatialNavigator
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** 应用的两个顶层页面。 */
private enum class Screen { HOME, GAME }

/** HUD 浮窗的容器 id（容器本身在 `mainApp` 里声明）。 */
const val HUD_CONTAINER_ID = "MahjongHudWindow"

/** 打开 HUD 浮窗时带的 tag。非空即"复用模式"：重复打开只是把已有窗口提到前台，不会开新窗口。 */
private const val HUD_TAG = "hud"

/** 开窗后等多久再进牌局页（毫秒）：给 HUD 浮窗的 Activity 留出启动 + 拿到焦点的时间。 */
private const val HUD_WINDOW_SETTLE_MS = 1_500L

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
}

/**
 * 首屏容器：先显示 [HomeScreen] 首页，点「AI 对战」才进入 [AiGameScreen]。
 *
 * 进入牌局时同时打开 HUD 浮窗：HUD 不能和 3D 牌桌待在同一个窗口里 ——
 * 铺满整窗的 2D 面板会截断空间射线，表现为「点手牌没反应」。
 */
@Composable
fun HomeVolume() {
    val navigator = LocalSpatialNavigator.current
    val scope = rememberCoroutineScope()
    var screen by remember { mutableStateOf(Screen.HOME) }

    when (screen) {
        Screen.HOME -> HomeScreen(
            onStartAi = {
                TableState.reset()
                navigator.openWindowContainer(HUD_CONTAINER_ID, HUD_TAG)
                // 先让 HUD 浮窗把自己那个 Activity 启动起来（它要等主线程派发 FocusEvent），
                // 再切到牌局页去搭 3D 场景。场景构建在主线程要跑一两秒，
                // 和开窗抢主线程会让 FocusEvent 超时 5s —— 实测会弹「应用无响应」。
                scope.launch {
                    delay(HUD_WINDOW_SETTLE_MS)
                    screen = Screen.GAME
                }
            },
        )
        Screen.GAME -> AiGameScreen()
    }
}

/**
 * AI 对战页：**只放 3D 牌桌**，2D HUD 在独立的 HUD 浮窗里（见 [MahjongHudWindow]）。
 *
 * 牌桌窗口里不要再叠任何 2D 层：哪怕是一层透明的全屏 Box，也会截断空间射线，
 * 让 `detectSpatialTapGesture` 一次都不回调。
 */
@Composable
private fun AiGameScreen() {
    Box(modifier = Modifier.fillMaxSize()) {
        MahjongTableScene(
            game = TableState.game,
            ready = TableState.ready,
            onStateChanged = TableState::touch,
            onRoundOver = TableState::restart,
        )
    }
}
