package com.example.mahjongtable.p4f2c9a17.content

import android.content.Context
import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.Typeface
import android.os.SystemClock
import android.util.Log
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import com.example.mahjongtable.p4f2c9a17.game.ai.BasicAi
import com.example.mahjongtable.p4f2c9a17.game.engine.GameMode
import com.example.mahjongtable.p4f2c9a17.game.engine.MahjongGame
import com.example.mahjongtable.p4f2c9a17.game.engine.Meld
import com.example.mahjongtable.p4f2c9a17.game.engine.Phase
import com.example.mahjongtable.p4f2c9a17.game.model.Suit
import com.example.mahjongtable.p4f2c9a17.game.model.Tile
import com.pico.spatial.core.ecs.animation.AnimationBindTarget
import com.pico.spatial.core.ecs.animation.EaseType
import com.pico.spatial.core.ecs.animation.TweenAnimation
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.AttachmentPanelComponent
import com.pico.spatial.core.ecs.CollisionComponent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.InteractableComponent
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.ViewCoordinateSpace
import com.pico.spatial.core.ecs.resource.AnimationResource
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.BoxOption
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.PhysicsMaterialResource
import com.pico.spatial.core.ecs.resource.PrimitiveBoxTopology
import com.pico.spatial.core.ecs.resource.Resource
import com.pico.spatial.core.ecs.resource.ShapeResource
import com.pico.spatial.core.ecs.resource.TextureResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.ui.foundation.content.SpatialView
import com.pico.spatial.ui.foundation.gesture.TargetEntity
import com.pico.spatial.ui.foundation.gesture.detectSpatialDragGesture
import com.pico.spatial.ui.foundation.gesture.detectSpatialTapGesture
import com.pico.spatial.ui.platform.LengthUnit
import com.pico.spatial.ui.platform.LocalPhysicalLengthConverter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.sin

private const val TAG = "MahjongScene"

/** 分帧构建的总阶段数（见 `MahjongSceneState.buildStage`）。 */
private const val BUILD_STAGES = 7

// ---- 阶段动画参数（全部由 sync tick 推进，绝不让对局驱动 delay 等动画）----
/** 换三张飞牌总时长（毫秒）。 */
private const val SWAP_FLY_MS = 620L
/** 杠牌弹起高度（米）与下落时长。 */
private const val JUMP_LIFT = 0.05f
private const val JUMP_MS = 360L
/** 定缺标记停留时长与缩小消失时长。 */
private const val VOID_MARKER_MS = 1400L
private const val VOID_MARKER_FADE_MS = 320L
/** 发牌：每**组**的间隔（毫秒）。手牌**四张四张**地多起来（对应麻将"每次拿两墩 = 4 张"）。 */
private const val DEAL_GROUP_MS = 400f
/** 发牌：一组几张。 */
private const val DEAL_GROUP_SIZE = 4
/** 发牌：四家之间的错开，让发牌有先后感。 */
private const val DEAL_SEAT_STAGGER_MS = 80L
/** 发牌动画总时长（毫秒）：到点后收尾（手牌全显）。14 张 = 4 组 ≈ 1.2s + 座位错开 ≈ 1.5s。 */
private const val DEAL_TOTAL_MS = 2000L

/** HUD 面板刷新节流：等待分支每 120ms 走一次，全量重建 content 太频繁。 */
private const val PANEL_REFRESH_MS = 300L

/**
 * 抓起手牌后"算出牌"的高度：牌底相对正常手牌位抬高这么多（米）即视为打出。
 * 松手时高于它 → 出牌；低于它 → 回位。
 */
private const val GRAB_LIFT_THRESHOLD = 0.06f

/** 抓起高亮（四条亮杆）的子实体名前缀，便于增删。 */
private const val GRAB_GLOW = "grabGlow"

/** 指示箭头每帧最大转角（度）：32ms 一帧 → 约 220°/s，360° 最多 1.7s 转完。 */
private const val POINTER_STEP_DEG = 7f

/** 每步（摸/打/鸣）之间的间隔，便于肉眼观察牌局推进。 */
private const val STEP_MS = 500L

/**
 * 麻将牌桌场景：静态桌面 + 随 [MahjongGame] 状态变化的动态部分（牌墙 / 手牌 / 牌河）。
 *
 * @param ready 是否已准备：未准备时牌墙与桌沿平行、对局不推进；准备后牌墙转 20°，
 *   先掷骰子定庄，再开始摸打。
 * - [onStateChanged]：每次状态变化回调一次，驱动 HUD 重组
 * - [onRoundOver]：一局结束后回调（由调用方决定是否重开新局）
 */
@Composable
fun MahjongTableScene(
    game: MahjongGame,
    ready: Boolean,
    onStateChanged: () -> Unit = {},
    onRoundOver: () -> Unit = {},
    /** 换三张阶段已勾选的**手牌下标**；选中的那张牌在 3D 里抬高并做边缘高亮。 */
    swapIndices: List<Int> = emptyList(),
    /** 退出到首页（由 HUD 的「退出」按钮触发；是否允许由 HUD 按对局状态判定）。 */
    onExit: () -> Unit = {},
    /** 场景构建完成 —— 用于让进游戏时的加载指示在 `build()` 跑完后消失。 */
    onBuilt: () -> Unit = {},
) {
    val scene = remember { MahjongSceneState() }
    val context = LocalContext.current
    // 换三张选中变化 → 强制重建 0 号手牌（选中牌抬高 + 边缘高亮）
    LaunchedEffect(swapIndices) { scene.setSwapSelection(swapIndices) }
    // @Composable 属性只能在组合上下文里读，必须在 pointerInput 之外取好再捕获
    val converter = LocalPhysicalLengthConverter.current
    val density = LocalDensity.current

    SpatialView(
        modifier = Modifier
            .fillMaxSize()
            // 点击自己的手牌出牌。手势必须各自独占一个 pointerInput（SDK 内部互斥）。
            .pointerInput(Unit) {
                detectSpatialTapGesture(
                    context = context,
                    targetedToEntity = TargetEntity.any { entity ->
                        val name = entity.getName()
                        val isHand = name.startsWith("hand") || name.startsWith("face")
                        // 练习模式四家都由玩家操控（座位解析与越权拒绝在 onPlayerTileTapped 里做）；
                        // 其他玩法只点得动 0 号座位
                        isHand && (game.mode == GameMode.PRACTICE ||
                            name.startsWith("hand0-") || name.startsWith("face0-"))
                    },
                ) { value ->
                    val target = value.targetEntity ?: return@detectSpatialTapGesture
                    Log.i(TAG, "tap target=${target.getName()}")
                    if (scene.onPlayerTileTapped(game, target)) onStateChanged()
                }
            }
            // 抓起手牌任意移动：举过阈值（牌边亮起）后松手 = 打出，没举过则自动回位
            // （手势必须各自独占一个 pointerInput，SDK 内部互斥）
            .pointerInput(Unit) {
                var target: Entity? = null
                detectSpatialDragGesture(
                    context = context,
                    targetedToEntity = TargetEntity.any { it.getName().startsWith("hand0-") },
                    onDragStart = { _, _ -> target = null },
                    // onDragStart 是双参数 (Offset3D, SpatialDragValue)；onDragEnd 只有 SpatialDragValue
                    onDragEnd = { dragValue ->
                        val t = dragValue.targetEntity ?: target
                        target = null
                        if (t != null && scene.endHandDrag(game, t)) onStateChanged()
                    },
                ) { dragValue ->
                    val t = dragValue.targetEntity ?: return@detectSpatialDragGesture
                    target = t
                    val dx = with(density) {
                        converter.dpToLength(dragValue.dragAmount.x.toDp(), LengthUnit.Meters)
                    }
                    val dy = with(density) {
                        converter.dpToLength(dragValue.dragAmount.y.toDp(), LengthUnit.Meters)
                    }
                    // 0 号座位 yaw=0，局部坐标与世界一致；屏幕 Y 向下为正，故取反 → 向上拖即抬高
                    scene.dragHandTile(t, dx, -dy)
                }
            },
        // 两个 HUD 面板（SpatialView 的 attachments 参数，Method 2）：
        // 面板是**世界空间里的小区域**、不带碰撞体，所以既合并回单窗口、又不截断手牌射线
        attachments = {
            AttachmentPanel("infoPanel") { InfoPanelContent() }
            AttachmentPanel("dockPanel") { DockPanelContent(onExit) }
        },
        initial = { content, attachment ->
            // 只做阶段1：资源 + 层级 + **转牌** + 面板锚点（这一帧内转牌就能出现）
            scene.build(content, game, context)
            // 锚点在阶段1 已就位，因此面板可以立刻挂上
            scene.attachPanels(attachment.entity("infoPanel"), attachment.entity("dockPanel"))
        },
        update = { content, _ ->
            scene.fitIfNeeded(content)
            Unit // update 的返回类型是 Unit?，测量结果只写日志
        },
    )

    // 分帧增量构建：每让出一帧就补一批，把"一次建完 ~280 个实体导致主线程冻结 1~2 秒"
    // 拆成"第 1 帧出转牌 → 之后牌桌、四家牌墙逐步长出来"。
    // 用 withFrameNanos 而不是固定 delay：严格按帧推进，渲染出当前已建部分再继续。
    LaunchedEffect(scene) {
        while (!scene.isBuildComplete) {
            withFrameNanos { }
            scene.advanceBuildStage()
        }
        onBuilt()
        // 牌面贴图预热：每帧建 2 张（模拟器上约 50ms/张），把首次建贴图的卡顿
        // 摊在加载阶段，点「准备」后的首帧同步就只剩建实体（很快），发牌动画能立刻开始
        while (scene.prewarmNextFaceMaterials(2)) {
            withFrameNanos { }
        }
    }

    // 牌墙倾角：未准备时平行桌沿（0°），准备后与桌沿成 20° 夹角
    LaunchedEffect(ready) {
        scene.animateWallTilt(if (ready) Layout.WALL_TILT_READY else 0f)
        // 未准备前不发牌（四家手牌不渲染），准备后才把已发的牌显示出来
        scene.setReady(ready)
    }

    // 加载/待机：发财牌在 3D 桌面正中央自转（**不用 2D 窗口**）。
    // 只在未准备时转；点准备后本 effect 因 key(ready) 变化被取消 → 自动停。
    LaunchedEffect(ready) {
        if (ready) {
            scene.setLoadSpinnerVisible(false)
        } else {
            while (true) {
                scene.rotateLoadSpinner(6f) // 6°/32ms ≈ 187°/s
                delay(32)
            }
        }
    }

    // 指示箭头：准备后每 32ms 推进一步转向（走最短弧，360° 约 1.7s），对局驱动不参与
    LaunchedEffect(ready) {
        if (!ready) return@LaunchedEffect
        while (true) {
            scene.tickPointer()
            delay(32)
        }
    }

    // 对局驱动：准备后先掷骰子定庄，再轮到玩家时等待输入，否则由 AI 摸打；每步后把状态同步到 3D 场景
    LaunchedEffect(game, ready) {
        if (!ready) return@LaunchedEffect
        var waitTicks = 0
        var lastBeatMs = SystemClock.elapsedRealtime()
        try {
            scene.playDiceIntro(game) // 开局掷骰子（结束后骰子留在桌面中心）
            onStateChanged()
            while (!game.isOver) {
                // 心跳：每 5s 打一条。HUD 卡住时用来区分"驱动死了"与"只是没重组"
                val nowMs = SystemClock.elapsedRealtime()
                if (nowMs - lastBeatMs >= 5_000L) {
                    lastBeatMs = nowMs
                    Log.i(TAG, "driver alive: phase=${game.phase} cur=${game.current} wall=${game.wall.size}")
                }
                // 开局门禁：换三张 / 定缺没走完时不能摸打 —— 引擎此时 draw/discard 会直接拒绝，
                // 继续 stepGame 只会空转；改成交给 UI（HUD 的换三张/定缺按钮）推进
                if (!game.isSetupComplete) {
                    scene.sync(game)
                    scene.refreshPanels()
                    delay(120)
                    waitTicks++
                    if (waitTicks % 10 == 0) onStateChanged()
                    continue
                }
                if (scene.isWaitingForPlayer(game)) {
                    scene.sync(game)
                    scene.refreshPanels()
                    delay(120)
                    // 等待期间也节流通知（约每 1.2s 一次），避免状态文案停留在旧值
                    waitTicks++
                    if (waitTicks % 10 == 0) onStateChanged()
                } else {
                    waitTicks = 0
                    // 练习模式没有 AI：只解析不依赖决策的机械动作（摸牌 / 无人可鸣时的过牌），
                    // 出牌、鸣牌、杠、胡全部等玩家自己点
                    if (game.mode == GameMode.PRACTICE) scene.stepPractice(game)
                    else scene.stepGame(game)
                    scene.sync(game)
                    scene.refreshPanels()
                    delay(STEP_MS)
                    // 只在状态真正推进后通知 HUD 重组；等待期间不通知，避免每 120ms 空转
                    onStateChanged()
                }
            }
            scene.sync(game) // 终局状态（胡牌/流局）
            scene.refreshPanels()
            scene.onRoundFinished(game)
            onStateChanged()
            Log.i(TAG, "round over: winner=${game.winner} draw=${game.isDrawGame}")
            delay(4_000)
            onRoundOver()
        } catch (c: CancellationException) {
            throw c // 换局/离开页面导致的取消不是错误
        } catch (t: Throwable) {
            // 静默吞掉会让牌局"无声停住"；记下现场便于定位（不直接崩溃，避免丢日志）
            Log.e(TAG, "driver failed: phase=${game.phase} cur=${game.current} wall=${game.wall.size}", t)
        }
    }

    DisposableEffect(Unit) {
        onDispose { scene.destroy() }
    }
}

/** 牌桌布局常量（米）。 */
private object Layout {
    const val TABLE = 0.72f          // 毛毡（桌面）边长
    const val TABLE_THICK = 0.03f    // 毛毡厚度
    const val TABLE_CORNER = 0.012f  // 毛毡圆角，小于厚度的一半
    const val FRAME_SIZE = TABLE + 0.05f // 桌沿（外框）边长，比毛毡大一圈
    const val FRAME_THICK = 0.054f   // 桌沿高度
    const val FRAME_CORNER = 0.018f  // 木框圆角
    const val FRAME_Y = -0.225f      // 桌沿中心 → 上表面 -0.198、下表面 -0.252
    const val FELT_Y = -0.188f       // 毛毡中心 → 上表面 -0.173，**高出桌沿顶面**，从上方才看得见

    const val TRIM_WIDTH = 0.008f    // 金属包边宽度
    const val TRIM_HEIGHT = 0.004f
    const val TRIM_OFFSET = 0.3725f  // 位于毛毡（半宽 0.36）与桌沿（半宽 0.385）之间
    const val TRIM_Y = FRAME_Y + FRAME_THICK / 2f + TRIM_HEIGHT / 2f - 0.0005f

    const val LEG_SIZE = 0.046f
    const val LEG_HEIGHT = 0.096f
    const val LEG_OFFSET = 0.30f
    const val LEG_Y = FRAME_Y - FRAME_THICK / 2f - LEG_HEIGHT / 2f
    const val FOOT_SIZE = LEG_SIZE + 0.004f
    const val FOOT_HEIGHT = 0.010f
    const val FOOT_Y = FRAME_Y - FRAME_THICK / 2f - LEG_HEIGHT - FOOT_HEIGHT / 2f

    const val TILE_W = 0.020f        // 牌宽
    const val TILE_H = 0.028f        // 牌高（立起时的上下方向）
    const val TILE_D = 0.016f        // 牌厚

    /** 素白牌身罩片：厚度占牌体的 3/4，剩下的 1/4（牌背侧）露出牌体本身的红色 #941315。 */
    const val SHELL_RATIO = 0.75f
    /** 罩片在宽/高方向比牌体各外扩 0.4mm，避开与牌体侧面的共面闪烁。 */
    const val SHELL_INFLATE = 0.0004f

    /** 牌体棱角圆角半径：STANDARD 拓扑下 12 条棱与 8 个角都按这个半径倒圆。 */
    const val TILE_CORNER = 0.0016f

    /**
     * 牌面/牌背贴片：贴在牌体平面区域内（宽高 = 牌宽高各减去两侧圆角），
     * 贴片自身再按 [PLATE_MASK_RATIO] 削圆角，于是图案正好落在牌体的平面上，不会探出圆角。
     * 宽高比固定 5:7 与素材一致，避免拉伸。
     */
    const val PLATE_W = 0.0168f
    const val PLATE_H = 0.02352f
    /** 贴片圆角半径 = 牌体圆角的一半，保证图案在平面区内不露直角。 */
    const val PLATE_MASK_RATIO = 0.75f
    /**
     * 贴片层面：必须比素白罩片正面（TILE_D/2 - TILE_D*0.25 + 0.0002 = 8.2mm）再往外一点，
     * 否则牌面贴图会被罩片整个盖住 → 牌面一片空白。这里取 8.3mm（高出罩片 0.1mm）。
     */
    const val PLATE_Z = TILE_D / 2f + 0.0003f

    /** 牌背贴片：贴在牌体背面的同一块平面（绕 Y 轴转 180°，法线朝 -Z）。 */
    const val PLATE_BACK_Z = -PLATE_Z

    const val WALL_OFFSET = 0.22f    // 牌墙到桌面中心的距离
    const val MELD_OFFSET = 0.26f    // 副露（碰/吃/杠）到桌面中心的距离：夹在牌墙(0.22)与手牌(0.31)之间
    const val HAND_OFFSET = 0.31f    // 手牌到桌面中心的距离
    const val RIVER_OFFSET = 0.10f   // 牌河到桌面中心的距离
    const val STEP = 0.022f          // 相邻牌的间距

    /** 摸牌与已整理手牌的额外间距：使两牌之间空出约半张牌宽（0.010m）的空隙。 */
    const val DRAWN_GAP = 0.5f * TILE_W - (STEP - TILE_W)

    /**
     * 开局发走 53 张（庄 14 + 闲 13×3）后牌墙的**剩余张数**：
     * 四川系（108 张）剩 **55**，广东推倒胡（136 张）剩 **83**。
     *
     * 把剩余牌按 [wallSizeOf] 切成四段，**从 `openingSeat` 起分给各家** ——
     * 开牌就是从开门那家的墙开始取，所以第 0 段归开门家。
     *
     * 注意：引擎 `deal()` 会先把较小骰点对应的墩挪到牌墙末尾再发牌，
     * 因此"牌墙的第几张"只对**剩余牌**有意义；牌是扣着的，物理上是哪张无所谓。
     */
    fun wallTotal(mode: GameMode): Int = if (mode.wallSize >= 136) 83 else 55

    /**
     * 四段长度，下标 k 对应 `order[k] = (openingSeat + k) % 4`：
     * - 四川系：**13** + 14 + 14 + 14 = 55
     * - 广东：21 + 21 + 21 + **20** = 83
     *
     * **奇数段必须放第 0 段**（归开门家）：这样"发完牌后只剩一张"的那摞孤张，
     * 恰好是整面牌墙里**第一张被摸走**的牌 —— 与"从孤张那摞开始摸"一致。
     * （原来是 `14,14,14,13`，孤张在段尾，反而最后才被摸走，与规则相反。）
     */
    fun wallSizeOf(mode: GameMode): IntArray =
        if (mode.wallSize >= 136) intArrayOf(21, 21, 21, 20) else intArrayOf(13, 14, 14, 14)

    /** 各段在剩余牌墙中的起点下标（前缀和：四川 0/13/27/41，广东 0/21/42/63）。 */
    fun wallPrefixOf(mode: GameMode): IntArray {
        val sizes = wallSizeOf(mode)
        return IntArray(sizes.size) { k -> sizes.take(k).sum() }
    }

    /**
     * 段内第 [i] 张牌落在第几摞、第几层（0 = 下层、1 = 上层）。
     *
     * - **偶数段（14）**：两两成摞 —— `stack = i / 2`、`layer = i % 2`
     * - **奇数段（13）**：`i = 0` **单独成摞放在段首**，从 `i = 1` 起再两两成摞 ——
     *   `stack = 1 + (i - 1) / 2`、`layer = (i - 1) % 2`
     *
     * **为什么孤张必须落在 `i = 0`**：引擎 `draw()` 从牌墙**头部**正摸（`wall.removeAt(0)`），
     * `syncWall` 判可见性时段内也是**下标小的先消失** —— 孤张若排在段尾就会变成
     * "最后一张才被摸走"，与"发完牌从孤张那摞开始摸"完全相反。
     *
     * 摞数 = `ceil(size/2)`（13 → 7、14 → 7），两态一致，居中基准相同（见 `layoutWallSeats`）。
     */
    fun stackAndLayer(i: Int, size: Int): Pair<Int, Int> {
        // **一摞两张时，上层那张编号更小**：引擎从牌墙头部正摸（下标小的先消失），
        // 先摸走上层、后摸走下层，才不会出现"下面的被摸走后上面的悬空"。
        // 曾经上层是 `i % 2`（偶数在下、奇数在上），摸牌就变成先抽底下那张。
        if (size % 2 == 0) return (i / 2) to (1 - i % 2)
        if (i == 0) return 0 to 0 // 孤张只有一张，只能落在桌面上
        return (1 + (i - 1) / 2) to (1 - (i - 1) % 2)
    }

    /**
     * 每家**未准备时**的牌墙实体数（张）：**28 / 28 / 26 / 26 = 108 张**。
     *
     * 必须**全是偶数** —— 27 张是奇数，两层叠放必然多出一张孤零零的下层牌
     * （"单独的一个麻将在下方"）。按约定把多出来的两张匀给另外两家，
     * 凑成 28/28/26/26，这样**每摞都正好上下两张**。
     */
    val WALL_ENTITIES_BY_SEAT = intArrayOf(28, 28, 26, 26)

    /** 实体数组长度取各家中最大值；只有 26 张的那家最后两个槽位为 null（`?: continue` 跳过）。 */
    const val WALL_ENTITIES = 28

    const val HAND_COUNT = 13        // 每家手牌的张数
    const val RIVER_COLS = 6         // 牌河每行张数
    const val RIVER_ROW_GAP = 0.032f // 牌河行距（牌长 0.028 + 间隙）
    const val RIVER_COL_GAP = 0.024f // 牌河列距（牌宽 0.020 + 间隙）

    /**
     * 准备后牌墙与桌沿的夹角（度）。
     *
     * 每边牌墙绕**自身中心**转，四边各自倾斜、互不重叠：
     * 端头沿径向最远只到 0.299m，仍在玩家手牌那一行（0.31m）之内，
     * 相邻两边端头间距约 4.5cm —— 都在毛毡（半宽 0.36m）内，也不会压到手牌。
     * 曾用 30°，端头会甩到 0.336m，从玩家视角看直接盖在手牌上，故收到 20°。
     */
    const val WALL_TILT_READY = 20f

    const val DICE_SIZE = 0.019f     // 骰子边长
    const val DICE_DROP = 0.075f     // 掷骰子的下落高度

    /** 场景在 X/Z 方向的最大半径（桌沿 0.77m 的一半）。 */
    const val MAX_XZ = 0.385f

    /** 场景在 -Y 方向的最大距离（金属桌脚下表面 -0.358m，取整留余量）。 */
    const val MAX_Y = 0.36f

    /** 牌所在的桌面高度（毛毡上表面）。 */
    val tableTopY: Float get() = FELT_Y + TABLE_THICK / 2f
    val flatTileY: Float get() = tableTopY + TILE_D / 2f
    val standTileY: Float get() = tableTopY + TILE_H / 2f

    /**
     * 四个座位（0=玩家/近处，1=右，2=对家，3=左）的朝向（偏航角，度）。
     *
     * 牌面（本地 +Z）必须朝**各自的玩家**：
     * 0 号玩家在 +Z → 0°；1 号在 +X → +90°；2 号在 -Z → 180°；3 号在 -X → -90°。
     * （曾经把 1/3 写反，导致左右两家的牌脸朝桌心。）
     */
    fun seatYaw(seat: Int): Float = when (seat) {
        0 -> 0f
        1 -> 90f
        2 -> 180f
        else -> -90f
    }

    /** 该座位"横向排牌"的方向：0/2 沿 X，1/3 沿 Z。 */
    fun seatAlongX(seat: Int): Boolean = seat == 0 || seat == 2

    /** 该座位到桌面中心的偏移向量。 */
    fun seatAxis(seat: Int, offset: Float): Vector3 = when (seat) {
        0 -> Vector3(0f, 0f, offset)
        1 -> Vector3(offset, 0f, 0f)
        2 -> Vector3(0f, 0f, -offset)
        else -> Vector3(-offset, 0f, 0f)
    }
}

/**
 * 场景生命周期内的资源注册表与实体引用。
 *
 * 遵循 `spatial-sdk-scene-builder` 的 primitive-scene-resources 约定：
 * 网格按几何规格、材质按视觉定义各建一次；实体只是摆放实例。
 */
private class MahjongSceneState {
    private var root: Entity? = null
    private var placementOwner: Entity? = null
    private var fittedRoot: Entity? = null
    private var resourcesCreated = false
    private var lastScale = -1f
    private lateinit var assets: AssetManager

    // 资源注册表（场景生命周期内只创建一次）
    private lateinit var tableMesh: MeshResource
    private lateinit var edgeMesh: MeshResource
    private lateinit var trimXMesh: MeshResource
    private lateinit var trimZMesh: MeshResource
    private lateinit var legMesh: MeshResource
    private lateinit var footMesh: MeshResource
    private lateinit var flatTileMesh: MeshResource
    private lateinit var standTileMesh: MeshResource
    private lateinit var facePlateMesh: MeshResource
    private lateinit var diceMesh: MeshResource
    private lateinit var dicePipMesh: MeshResource
    private lateinit var feltTexture: TextureResource
    private lateinit var woodTexture: TextureResource
    private lateinit var feltMaterial: UnlitMaterial
    private lateinit var edgeMaterial: UnlitMaterial
    private lateinit var brassMaterial: UnlitMaterial
    private lateinit var diceBodyMaterial: UnlitMaterial

    /** 骰子点数片：1..6 各一套材质（透明底黑点，叠在象牙白骰体顶面）。 */
    private val dicePipMaterials = mutableMapOf<Int, UnlitMaterial>()
    private val dicePipTextures = mutableListOf<TextureResource>()

    /**
     * 玩家手牌的碰撞形状（所有手牌共用一份，且必须 `toGlobal()` 持久化）。
     *
     * 形状/材质这类 Resource 是按引用计数释放的：只在内联构造里造一个、不持久化，
     * 可能已经被回收 → 碰撞体失效 → 点牌没有任何回调（连 `tap target` 日志都不会出现）。
     */
    private lateinit var handTileShape: ShapeResource
    private lateinit var handTilePhysics: PhysicsMaterialResource

    /** 素白牌身罩片材质（花色由正面的牌面片承担，牌身侧面的白由这层罩片露出来）。 */
    private lateinit var handBodyMaterial: UnlitMaterial

    /** 牌体本身染成的红色 #941315：罩片只盖住牌面侧 3/4，剩下牌背侧 1/4 就露出一圈红。 */
    private lateinit var tileRedMaterial: UnlitMaterial

    /** 素白罩片网格：平放牌（厚度在 Y）/ 立起牌（厚度在 Z），厚度均为牌体的 3/4。 */
    private lateinit var shellFlatMesh: MeshResource
    private lateinit var shellStandMesh: MeshResource

    /** 牌背贴图与材质：所有牌型共用一张圣诞树素材（见 assets/xmas_tree_cutout.png）。 */
    private lateinit var backTexture: TextureResource
    private lateinit var backMaterial: UnlitMaterial
    /** 换三张选中态：牌体四条竖边的细杆网格 + 亮色材质（凸出棱线约 1mm）。 */
    private lateinit var highlightEdgeMesh: MeshResource
    private lateinit var highlightMaterial: UnlitMaterial

    /** 桌面中央"当前出牌者"指示箭头：**2D 贴图平面**平贴桌面（与牌面同一套贴图方案）。 */
    private lateinit var pointerMesh: MeshResource
    private lateinit var pointerMaterial: UnlitMaterial
    private var pointerTexture: TextureResource? = null
    /** 箭头根节点（局部 +Z 即指向方向）。 */
    private var pointerRoot: Entity? = null
    /** 箭头当前朝向 / 目标朝向（度，`Layout.seatYaw` 语义）。 */
    private var pointerYawDeg = 0f
    private var pointerTargetDeg = 0f
    /**
     * 0 号手牌里已勾选要换出的**手牌下标**集合（**不是牌型索引**）。
     *
     * `Tile` 是 data class、值相等 —— 存 `tile.index` 会让**两张同名牌一起亮**；
     * 手牌下标唯一，只有被点的那张会被抬高 + 描边。
     */
    private var swapSelected: Set<Int> = emptySet()
    /** 是否已点「准备」。**未准备前不发牌** —— 四家手牌一律不渲染。 */
    private var isReady: Boolean = false
    /**
     * 分帧构建进度：0=未开始；1=资源+层级+转牌+面板锚点；2=牌桌；
     * 3..6=四家座位（含牌墙）；7=完成。
     *
     * `build()` 只做阶段1（这一帧内让转牌出现），其余由 `advanceBuildStage()`
     * 每帧推进一批 —— 否则 ~280 个实体一次性创建会把主线程冻住 1~2 秒。
     */
    private var buildStage = 0
    /** 场景是否已全部建完；未建完不测边界（否则会按半成品算出错误的 fit 缩放）。 */
    val isBuildComplete: Boolean get() = buildStage >= BUILD_STAGES
    /** 应用 Context：音效改为懒加载，不占首帧。 */
    private var appContext: Context? = null

    // ---- 阶段动画状态（全部由 sync tick 推进，不阻塞对局驱动）----

    /** 换三张飞牌：四家交出的牌从自家手牌区飞向接收方。 */
    private var swapFly: SwapFlyState? = null
    /** 杠牌"弹起后落回"的下落动画。 */
    private val dropJumps = mutableListOf<DropJump>()
    /** 定缺标记（浮出 → 缩小消失）。 */
    private val voidMarkers = mutableListOf<VoidMarker>()
    /**
     * 发牌动画状态。
     *
     * - [dealArmed]：点了准备、等四家手牌全部建好；此时手牌一律隐藏
     * - [dealStartMs]：四家手牌都建好后的**统一**起算时刻；`Long.MIN_VALUE` = 不在发牌
     *
     * **起算点必须在全部手牌建好之后记**：首帧 sync 要同步构建 53 张手牌，
     * 新牌型首次创建贴图在模拟器上约 200ms/张，整轮要 5~6 秒；若按"某家建好"起算，
     * 等其余三家建完 elapsed 已超 3 秒 → 可见数量直接跳满 14 张 → 表现为"没有发牌动画"。
     */
    private var dealArmed: Boolean = false
    private var dealStartMs = Long.MIN_VALUE
    /** 各家上次打日志时的可见张数（只在变化时打一条，避免每 120ms 刷屏）。 */
    private val dealVisibleLogged = IntArray(4) { -1 }
    /** 上一帧的换三张/定缺状态，用于检测"刚发生"。 */
    private var swapWasCommitted = false
    private var voidWasChosen = false
    /** 上一帧的抢杠挂起状态（进入/解除各打一条日志，便于定位复现）。 */
    private var robWasPending = false
    /** 加载/待机指示：发财牌漂在桌面正中央自转（**3D，不用 2D 窗口**）。 */
    private var loadSpinner: Entity? = null
    private var loadSpinnerYaw = 0f

    private class SwapFlyState(
        val startMs: Long,
        val entities: List<Entity>,
        val from: List<Vector3>,
        val to: List<Vector3>,
    )

    /** [base] 是牌的落点（含 x/z），动画只改 y：先抬到 base.y + [lift] 再落回。 */
    private class DropJump(val entity: Entity, val startMs: Long, val base: Vector3, val lift: Float)

    private class VoidMarker(val entity: Entity, val startMs: Long, var fading: Boolean = false, var destroyAtMs: Long = 0L)
    /** 最近一次同步的对局；供 `setReady()` 在没有 game 参数时也能重摆牌墙。 */
    private var lastGame: MahjongGame? = null
    /** 牌墙布局指纹（状态 + 开门家）。相同则跳过重摆，避免每 tick 白算 108 次 setPosition。 */
    private var lastWallLayoutKey: String? = null

    /** 手牌牌面：按牌型索引（0..33）各一套材质，材质内嵌该牌型的贴图。 */
    private val faceMaterials = mutableMapOf<Int, UnlitMaterial>()
    private val faceTextures = mutableListOf<TextureResource>()

    /** 音效（运行时合成 WAV 后从 file:// 加载）。 */
    private var sounds: Sounds? = null

    // ---- 动态部分（随对局状态同步）----
    /** 每个座位一个 root：位置=座位偏移，偏航=座位朝向，子实体只用局部坐标。 */
    private val wallRoots = arrayOfNulls<Entity>(4)
    private val handRoots = arrayOfNulls<Entity>(4)
    private val riverRoots = arrayOfNulls<Entity>(4)
    private val meldRoots = arrayOfNulls<Entity>(4)
    private val wallTileEntities = Array(4) { arrayOfNulls<Entity>(Layout.WALL_ENTITIES) }

    /** 骰子容器（桌面中心，开局掷出的两枚骰子留在里面）。 */
    private var diceRoot: Entity? = null

    // ---- HUD 挂载面板（单窗口方案，取代原来的第二个浮窗）----
    /** 信息面板锚点：悬浮在牌桌上方、朝向玩家（数据看这里）。 */
    private var infoAnchor: Entity? = null
    /** dock 面板锚点：贴在玩家一侧桌沿（操作按钮看这里）。 */
    private var dockAnchor: Entity? = null
    /** 由 `SpatialView(attachments = ...)` 创建的两个面板实体。 */
    private var infoPanelEntity: Entity? = null
    private var dockPanelEntity: Entity? = null
    /** 面板刷新节流（ms）：等待分支每 120ms 走一次，全量重建太频繁。 */
    private var lastPanelRefreshMs = 0L

    /** 牌墙当前倾角（度）：0 = 平行桌沿，未准备态；30 = 准备态。 */
    private var wallTiltDeg = 0f

    /** 上次同步时的签名，避免每帧重建实体。 */
    private var handSignature = arrayOfNulls<List<Int>>(4)
    private var riverSignature = arrayOfNulls<List<Int>>(4)
    private var meldSignature = arrayOfNulls<List<List<Int>>>(4)

    /** 玩家手牌实体 → 牌型（点选出牌时用实体 UUID 反查）。 */
    private val tileByEntity = mutableMapOf<Long, Tile>()

    /** 当前被抓起且已举过"打出高度"的牌（挂着亮杆），松手或落回时清掉。 */
    private var grabbedTile: Entity? = null
    /**
     * 实体 UUID → **手牌下标**（仅 0 号家）。
     *
     * 换三张勾选必须按"实例"追踪：`Tile` 是 data class、值相等，
     * 只存牌值会把**两张相同的牌判成一张**（点第二张一万反而取消了第一张）。
     */
    private val handIndexByEntity = mutableMapOf<Long, Int>()

    /** 等待玩家鸣牌的起始时间（超时自动"过"，避免牌局卡死）。 */
    private var claimWaitStartMs = 0L

    /** 本次 CLAIM 阶段是否已打过日志（避免每 120ms 刷屏）。 */
    private var claimLogged = false

    /** 玩家出牌等待是否已打过日志。 */
    private var discardLogged = false

    /** 一次性构建整个场景。 */
    fun build(content: SpatialViewContent, game: MahjongGame, context: Context) {
        if (root != null) return // 幂等：重组或重复调用不重复建场景
        lastGame = game
        assets = context.assets
        appContext = context

        // 音效改**懒加载**：合成 WAV 是纯 IO，放在首帧会拖慢转牌出现（见 playSound）
        // 1. 资源：网格与材质先持久化，供所有实体共享
        tableMesh = MeshResource.createBox(
            Vector3(Layout.TABLE, Layout.TABLE_THICK, Layout.TABLE),
            cornerRadius = Layout.TABLE_CORNER,
        ).persisted()
        edgeMesh = MeshResource.createBox(
            Vector3(Layout.FRAME_SIZE, Layout.FRAME_THICK, Layout.FRAME_SIZE),
            cornerRadius = Layout.FRAME_CORNER,
        ).persisted()
        trimXMesh = MeshResource.createBox(
            Vector3(Layout.FRAME_SIZE - 0.024f, Layout.TRIM_HEIGHT, Layout.TRIM_WIDTH),
            cornerRadius = 0.0015f,
        ).persisted()
        trimZMesh = MeshResource.createBox(
            Vector3(Layout.TRIM_WIDTH, Layout.TRIM_HEIGHT, Layout.FRAME_SIZE - 0.024f),
            cornerRadius = 0.0015f,
        ).persisted()
        legMesh = MeshResource.createBox(
            Vector3(Layout.LEG_SIZE, Layout.LEG_HEIGHT, Layout.LEG_SIZE),
            cornerRadius = 0.008f,
        ).persisted()
        footMesh = MeshResource.createBox(
            Vector3(Layout.FOOT_SIZE, Layout.FOOT_HEIGHT, Layout.FOOT_SIZE),
            cornerRadius = 0.003f,
        ).persisted()
        flatTileMesh = tileMeshBox(Vector3(Layout.TILE_W, Layout.TILE_D, Layout.TILE_H))
        standTileMesh = tileMeshBox(Vector3(Layout.TILE_W, Layout.TILE_H, Layout.TILE_D))
        facePlateMesh = MeshResource.createPlane(Layout.PLATE_W, Layout.PLATE_H).persisted()
        diceMesh = MeshResource.createBox(
            Vector3(Layout.DICE_SIZE, Layout.DICE_SIZE, Layout.DICE_SIZE),
            cornerRadius = 0.0025f,
        ).persisted()
        dicePipMesh = MeshResource.createPlane(
            Layout.DICE_SIZE * 0.9f,
            Layout.DICE_SIZE * 0.9f,
        ).persisted()
        // 手牌碰撞盒比牌体厚 2mm，好让凸出牌面 0.5mm 的牌面片也在可点范围内
        handTileShape = ShapeResource.createBox(
            Vector3(Layout.TILE_W, Layout.TILE_H, Layout.TILE_D + 0.002f)
        ).persisted()
        handTilePhysics = PhysicsMaterialResource().persisted()

        feltTexture = TextureResource(feltBitmap()).persisted()
        woodTexture = TextureResource(woodBitmap()).persisted()
        backTexture = TextureResource(tileBackBitmap(assets)).persisted()
        feltMaterial = UnlitMaterial.create().apply { setBaseColorTexture(feltTexture) }.persisted()
        edgeMaterial = UnlitMaterial.create().apply { setBaseColorTexture(woodTexture) }.persisted()
        brassMaterial = UnlitMaterial.create().apply { setBaseColor(Color4(0.62f, 0.43f, 0.16f, 1f)) }.persisted()
        handBodyMaterial = UnlitMaterial.create().apply { setBaseColor(Color4(0.93f, 0.91f, 0.83f, 1f)) }.persisted()
        // 牌体本身是 #941315：靠牌面 3/4 被素白罩片盖住，靠牌背 1/4 露出红色，红色沿牌体绕一周
        tileRedMaterial = UnlitMaterial.create()
            .apply { setBaseColor(Color4(148 / 255f, 19 / 255f, 21 / 255f, 1f)) }
            .persisted()
        // 罩片宽度/高度比牌体各大 0.4mm，避免与牌体侧面共面打架（凸出量在 2cm 牌上不可见）
        shellFlatMesh = tileMeshBox(
            Vector3(
                Layout.TILE_W + Layout.SHELL_INFLATE,
                Layout.TILE_D * Layout.SHELL_RATIO,
                Layout.TILE_H + Layout.SHELL_INFLATE,
            ),
        )
        shellStandMesh = tileMeshBox(
            Vector3(
                Layout.TILE_W + Layout.SHELL_INFLATE,
                Layout.TILE_H + Layout.SHELL_INFLATE,
                Layout.TILE_D * Layout.SHELL_RATIO,
            ),
        )
        backMaterial = UnlitMaterial.create(BlendingMode.TRANSPARENT)
            .apply { setBaseColorTexture(backTexture) }
            .persisted()

        // 换三张选中态的边缘高亮：细杆贴着牌体四条竖边，材质用亮黄（无光照，不受打光影响）
        highlightEdgeMesh = MeshResource.createBox(
            Vector3(0.0022f, Layout.TILE_H, 0.0022f),
        ).persisted()
        highlightMaterial = UnlitMaterial.create()
            .apply { setBaseColor(Color4(1f, 0.86f, 0.15f, 1f)) }
            .persisted()
        // 指示箭头：**2D 贴图平面**，平贴在毛毡上（pitch -90 朝上，透明贴图，跟牌面同一套做法）。
        // 长 8.4cm：箭尖止于牌河内侧（RIVER_OFFSET 0.10 - 半张牌 0.014），不会被牌河压住
        pointerMesh = MeshResource.createPlane(0.07f, 0.084f).persisted()
        pointerTexture = TextureResource(pointerBitmap()).persisted()
        pointerMaterial = UnlitMaterial.create(BlendingMode.TRANSPARENT)
            .apply { setBaseColorTexture(pointerTexture!!) }
            .persisted()
        diceBodyMaterial = UnlitMaterial.create().apply { setBaseColor(Color4(0.97f, 0.96f, 0.93f, 1f)) }.persisted()
        resourcesCreated = true

        // 2. 规范层级：SpatialView -> placementOwner(恒等) -> fittedSceneRoot(唯一外层 fit 变换)
        //    placementOwner 负责安全区域与最终包围盒证据，fittedSceneRoot 只负责缩放
        val owner = Entity().also { it.setName("MahjongPlacementOwner") }
        val sceneRoot = Entity().also { it.setName("MahjongSceneRoot") }
        placementOwner = owner
        fittedRoot = sceneRoot
        root = owner
        content.addEntity(owner)
        owner.addChild(sceneRoot)

        // 加载/待机指示：发财牌漂在桌面正中央（未准备时可见，点准备后隐藏）。
        // **必须在阶段1 就建出来** —— 用户"点进牌局瞬间要看到的"就是它
        buildLoadSpinner(sceneRoot)

        // 桌面中央的"当前出牌者"指示箭头：**2D 平面平贴在毛毡上**，尾端落在圆心、箭尖朝外，
        // 就像牌面上印的 `=>`。平面法线朝上（pitch -90），贴图"上"经 yaw 180 后指向 +Z，
        // 因此根节点 yaw 直接取 `Layout.seatYaw(current)` 即可指向该家。
        // 未准备时隐藏（中央留给加载转牌），准备后由 setReady 打开。
        pointerRoot = Entity().also { it.setName("turnPointer") }
            .place(0f, Layout.tableTopY + 0.002f, 0f)
            .also { root0 ->
                // 平面长 0.084 → 中心外移 0.042，使尾端正好压在圆心（骰子下方，不影响读数）
                root0.addChild(
                    ModelEntity(pointerMesh, pointerMaterial)
                        .place(0f, 0f, 0.042f, yawDeg = 180f, pitchDeg = -90f)
                        .also { it.setName("turnPointerPlate") }
                )
                setPointerVisible(root0, false)
                sceneRoot.addChild(root0)
            }

        // 5.5 HUD 挂载面板的锚点（信息面板在牌桌上方悬浮、dock 面板在玩家侧桌沿上方）
        //    注意：面板是世界空间里的**小区域**、不带碰撞体，因此不会截断空间射线 ——
        //    这正是"单窗口 + 挂载面板"能取代"HUD 独立浮窗"的原因。
        //    **两个约束一起满足**：
        //    ① 必须落在窗口内容裁剪半径内（实测 0.384m，缩放后还要留余量）——
        //       早先 dock 放在 z=0.385/0.40，超半径后被整体裁掉，玩家根本看不到「准备」按钮；
        //    ② 必须高于桌面，否则俯视时被桌面板压住。
        //    所以 dock 取 z=0.33（半径内）、y 抬高 9cm，悬在玩家侧桌沿上方，既不裁剪也不遮挡。
        infoAnchor = Entity().also { it.setName("infoPanelAnchor") }
            .place(0f, Layout.tableTopY + 0.19f, -0.05f, yawDeg = 0f, pitchDeg = -15f)
        // dock 平铺到桌面上：pitch=-88° 几乎水平躺在毛毡上（比毛毡高 6mm），
        // 射线从它上方掠过打到手牌 → 不再挡手牌；z=0.245 落在手牌（0.31）与牌河之间，也不压住牌。
        dockAnchor = Entity().also { it.setName("dockPanelAnchor") }
            .place(0f, Layout.tableTopY + 0.006f, 0.245f, yawDeg = 0f, pitchDeg = -88f)
        sceneRoot.addChild(infoAnchor!!)
        sceneRoot.addChild(dockAnchor!!)

        // 阶段1 到此完成：转牌与面板锚点已就位，其余交给 advanceBuildStage() 逐帧补齐
        buildStage = 1
    }

    /**
     * **分帧推进场景构建** —— 由 composable 里的 `LaunchedEffect` 每让出一帧调一次。
     *
     * 目的：`build()` 原本在主线程一次跑完（~280 个实体 + 资源 ≈ 1~2 秒），
     * 期间**什么都渲染不出来**（SDK 限制：`SpatialView.initial`/`update` 都在主线程，
     * 文档 `spatial-sdk_performance-&-debugging_troubleshoot-common-bottlenecks-and-issues.md`
     * 明确要求"避免在 initial/update 里做长时间阻塞"）。拆开后：
     * 第 1 帧出转牌 → 之后每帧补一批，牌桌与牌墙**逐步长出来**。
     *
     * 线程约束（文档结论）：**实体/组件操作必须在主线程**，只有"加载"类 IO 可以放
     * `Dispatchers.IO`（`spatial-sdk_resource-management_model.md`：模型加载后
     * "all entity/component-related operations must be performed on the main thread"）。
     * 因此这里**不切线程**，只做分帧。
     */
    fun advanceBuildStage() {
        if (buildStage <= 0 || buildStage >= BUILD_STAGES) return
        val game = lastGame ?: return
        val sceneRoot = fittedRoot ?: return
        when (buildStage) {
            1 -> stageTable(sceneRoot)
            // 阶段 3..6 = 四家座位（每帧一家，牌墙逐步出现）
            in 2..5 -> buildSeat(buildStage - 2, sceneRoot)
            6 -> {
                // 手牌 / 牌河完全由对局状态驱动；放最后一帧，避免半成品被 sync 读到
                sync(game)
                buildStage = BUILD_STAGES
            }
        }
    }

    /** 阶段2：静态牌桌（木框/毛毡/包边/桌脚）+ 骰子容器。 */
    private fun stageTable(sceneRoot: Entity) {
        buildTable(sceneRoot)
        // 骰子容器：桌面中心的空位（四家牌河还没铺到这里）
        diceRoot = Entity().also { it.setName("diceRoot") }.place(0f, 0f, 0f)
        sceneRoot.addChild(diceRoot!!)
        buildStage = 2
    }

    /** 阶段3~6：一家座位的 root（牌墙/手牌/牌河/副露）+ 该家牌墙实体，一家一帧。 */
    private fun buildSeat(seat: Int, sceneRoot: Entity) {
        val yaw = Layout.seatYaw(seat)
        val wallBase = Layout.seatAxis(seat, Layout.WALL_OFFSET)
        val handBase = Layout.seatAxis(seat, Layout.HAND_OFFSET)
        val riverBase = Layout.seatAxis(seat, Layout.RIVER_OFFSET)
        val meldBase = Layout.seatAxis(seat, Layout.MELD_OFFSET)

        val wallRoot = Entity().also { it.setName("wallRoot$seat") }
            .place(wallBase.x, 0f, wallBase.z, yaw)
        val handRoot = Entity().also { it.setName("handRoot$seat") }
            .place(handBase.x, 0f, handBase.z, yaw)
        val riverRoot = Entity().also { it.setName("riverRoot$seat") }
            .place(riverBase.x, 0f, riverBase.z, yaw)
        val meldRoot = Entity().also { it.setName("meldRoot$seat") }
            .place(meldBase.x, 0f, meldBase.z, yaw)

        sceneRoot.addChild(wallRoot)
        sceneRoot.addChild(handRoot)
        sceneRoot.addChild(riverRoot)
        sceneRoot.addChild(meldRoot)
        wallRoots[seat] = wallRoot
        handRoots[seat] = handRoot
        riverRoots[seat] = riverRoot
        meldRoots[seat] = meldRoot

        // 牌墙实体一次性建好，之后只切可见性（避免每步重建）
        // 上下两层叠放；每家张数不同（28/28/26/26），摞数与居中按这家自己算，
        // 全为偶数 → 每摞正好上下两张，不会出现"孤零零一张下层牌"
        val seatCount = Layout.WALL_ENTITIES_BY_SEAT[seat]
        val seatStacks = seatCount / 2 // 28 → 14、26 → 13 摞（未准备态全为偶数段）
        for (i in 0 until seatCount) {
            // 与 layoutWallSeats **共用同一套映射**（未准备态 seatCount 为偶数，
            // 结果与旧的 i/2、i%2 完全一致，108 张整副墙不受影响）
            val (stack, layer) = Layout.stackAndLayer(i, seatCount)
            val x = (stack - (seatStacks - 1) / 2f) * Layout.STEP
            val y = Layout.flatTileY + layer * Layout.TILE_D
            val entity = ModelEntity(flatTileMesh, tileRedMaterial)
                .place(x, y, 0f)
                .also { it.setName("wall$seat-$i") }
            // 牌墙的牌扣着：牌面朝 -Y，素白罩片盖下面 3/4，朝上的 1/4 露出红色
            attachBodyShell(entity, flat = true, faceSign = -1f)
            // 牌墙的牌是扣着的，朝上那一面就是牌背，贴牌背素材
            entity.addChild(
                ModelEntity(facePlateMesh, backMaterial)
                    .place(0f, Layout.TILE_D / 2f + 0.0005f, 0f, pitchDeg = -90f)
                    .also { it.setName("wallBack$seat-$i") }
            )
            wallRoot.addChild(entity)
            wallTileEntities[seat][i] = entity
        }
        buildStage = 3 + seat
    }

    /** 静态牌桌：毛毡嵌入木框，包边贴在木框顶面，桌脚与桌沿底面接触。 */
    private fun buildTable(parent: Entity) {
        parent.addChild(
            ModelEntity(edgeMesh, edgeMaterial)
                .place(0f, Layout.FRAME_Y, 0f)
                .also { it.setName("tableFrame") }
        )
        parent.addChild(
            ModelEntity(tableMesh, feltMaterial)
                .place(0f, Layout.FELT_Y, 0f)
                .also { it.setName("tableFelt") }
        )

        var trimIndex = 0
        for (sign in floatArrayOf(-1f, 1f)) {
            parent.addChild(
                ModelEntity(trimXMesh, brassMaterial)
                    .place(0f, Layout.TRIM_Y, sign * Layout.TRIM_OFFSET)
                    .also { it.setName("tableTrim${trimIndex++}") }
            )
            parent.addChild(
                ModelEntity(trimZMesh, brassMaterial)
                    .place(sign * Layout.TRIM_OFFSET, Layout.TRIM_Y, 0f)
                    .also { it.setName("tableTrim${trimIndex++}") }
            )
        }

        var legIndex = 0
        for (xSign in floatArrayOf(-1f, 1f)) {
            for (zSign in floatArrayOf(-1f, 1f)) {
                val x = xSign * Layout.LEG_OFFSET
                val z = zSign * Layout.LEG_OFFSET
                parent.addChild(
                    ModelEntity(legMesh, edgeMaterial)
                        .place(x, Layout.LEG_Y, z)
                        .also { it.setName("tableLeg$legIndex") }
                )
                parent.addChild(
                    ModelEntity(footMesh, brassMaterial)
                        .place(x, Layout.FOOT_Y, z)
                        .also { it.setName("tableFoot$legIndex") }
                )
                legIndex++
            }
        }
    }

    /**
     * 测量 SpatialView 的裁剪半径，并把整个场景等比缩放进安全区域。
     *
     * SpatialView 内含独立的 culling 节点，超出其米制半径的内容会被裁掉（不报错、只是看不见）。
     * 半径用 SDK 的坐标换算得出，**不得**用 dp/density 自己算。
     * 幂等：只有缩放真正变化时才写入。
     */
    fun fitIfNeeded(content: SpatialViewContent): String {
        val target = fittedRoot ?: return "no-fitted-root"
        // 分帧构建未完成时**不能测边界**：半成品的包围盒算出来的 fit 缩放是错的
        if (!isBuildComplete) return "building"

        val topLeftBack = content.convertPosition(
            Vector3.ZERO,
            ViewCoordinateSpace.Local,
            content.localSpatialCoordinateSpace,
        )
        val half = Vector3(
            abs(topLeftBack.x),
            abs(topLeftBack.y),
            abs(topLeftBack.z),
        )
        if (half.x <= 0f || half.y <= 0f || half.z <= 0f) {
            return "invalid-half-extent=$half"
        }

        // 等比缩放：同时满足 X/Z 与 -Y 两个方向的边界，留 10% 余量
        val scale = 0.9f * minOf(
            half.x / Layout.MAX_XZ,
            half.z / Layout.MAX_XZ,
            half.y / Layout.MAX_Y,
        )
        if (abs(scale - lastScale) < 0.001f) return "half=$half scale=$scale (unchanged)"
        lastScale = scale

        val transform = target.components[TransformComponent::class.java]
            ?: return "missing-TransformComponent"
        transform.setScaleVector(Vector3(scale, scale, scale))
        Log.i(TAG, "fit: SpatialView half=$half -> scale=$scale")
        return "half=$half scale=$scale"
    }

    // ---- 准备态：牌墙倾角 与 开局掷骰子 ----

    /**
     * 牌墙倾角动画（挂起约 0.3s）。
     *
     * 未准备 0°：牌墙与桌沿平行；准备后 [Layout.WALL_TILT_READY]（20°）：与桌沿成夹角。
     * 每边牌墙绕自身中心旋转，四边各自倾斜、互不重叠。
     */
    suspend fun animateWallTilt(targetDeg: Float) {
        val from = wallTiltDeg
        if (abs(from - targetDeg) < 0.01f) return
        val frames = 12
        for (frame in 1..frames) {
            val t = frame / frames.toFloat()
            val eased = t * t * (3f - 2f * t) // smoothstep：起停两端都不突兀
            applyWallTilt(from + (targetDeg - from) * eased)
            delay(22L)
        }
        applyWallTilt(targetDeg)
    }

    private fun applyWallTilt(deg: Float) {
        wallTiltDeg = deg
        for (seat in 0 until 4) {
            wallRoots[seat]?.let { root ->
                root.components[TransformComponent::class.java]
                    ?.setEulerAngles(EulerAngles(0f, Layout.seatYaw(seat) + deg, 0f))
            }
        }
    }

    /**
     * 开局掷骰子：两枚骰子从空中落到桌面中心，顶面显示本局点数（挂起约 0.5s）。
     *
     * 位置/朝向的复合运动用手写帧循环（SDK 的 TweenAnimation 只适合单个属性的补间）；
     * 骰子只绕 Y 轴转，顶面点数始终朝上，落定后一眼能读出点数。
     */
    suspend fun playDiceIntro(game: MahjongGame) {
        val root = diceRoot ?: return
        root.destroyChildren()
        // 落点与最终朝向：都在桌面中心（四家牌河铺不到这里）
        val landings = listOf(
            Triple(-0.021f, 0.010f, 14f),
            Triple(0.020f, -0.013f, -22f),
        )
        val diceY = Layout.tableTopY + Layout.DICE_SIZE / 2f
        val bodies = game.dice.mapIndexed { index, value ->
            makeDie(index, value).also { root.addChild(it) }
        }
        val frames = 24
        for (frame in 1..frames) {
            val t = frame / frames.toFloat()
            val fall = t * t // 自由落体：越接近桌面越快
            for ((index, body) in bodies.withIndex()) {
                val (x, z, yaw) = landings[index]
                body.components[TransformComponent::class.java]?.apply {
                    setPosition(Vector3(x, diceY + Layout.DICE_DROP * (1f - fall), z))
                    setEulerAngles(EulerAngles(0f, yaw + 720f * (1f - fall), 0f))
                }
            }
            delay(20L)
        }
        // 落定：位置与朝向回到最终值（避免累积误差）
        for ((index, body) in bodies.withIndex()) {
            val (x, z, yaw) = landings[index]
            body.components[TransformComponent::class.java]?.apply {
                setPosition(Vector3(x, diceY, z))
                setEulerAngles(EulerAngles(0f, yaw, 0f))
            }
        }
    }

    /** 一枚骰子：象牙白骰体 + 顶面点数片（点数片绕 X 轴 -90°，法线朝上）。 */
    private fun makeDie(index: Int, value: Int): Entity {
        val body = ModelEntity(diceMesh, diceBodyMaterial)
            .place(0f, Layout.tableTopY + Layout.DICE_SIZE / 2f, 0f)
            .also { it.setName("dice$index:$value") }
        dicePipMaterialFor(value).let { material ->
            body.addChild(
                ModelEntity(dicePipMesh, material)
                    .place(0f, Layout.DICE_SIZE / 2f + 0.0004f, 0f, pitchDeg = -90f)
                    .also { it.setName("dicePip$index:$value") }
            )
        }
        return body
    }

    /** 骰子点数材质：按点数（1..6）各缓存一份（透明底黑点，叠在骰体顶面）。 */
    private fun dicePipMaterialFor(value: Int): UnlitMaterial =
        dicePipMaterials.getOrPut(value) {
            val texture = TextureResource(dicePipBitmap(value)).persisted()
            dicePipTextures += texture
            UnlitMaterial.create(BlendingMode.TRANSPARENT)
                .apply { setBaseColorTexture(texture) }
                .persisted()
        }

    // ---- 对局推进与状态同步 ----


    /**
     * 推进一步对局：摸 / 打 / 鸣。逻辑全部交给 [BasicAi]，本方法只负责驱动引擎。
     *
     * @return 是否发生了推进（终局返回 false）
     */
    fun stepGame(game: MahjongGame): Boolean {
        if (game.isOver) return false
        return when (game.phase) {
            Phase.DRAW -> {
                game.draw()
                true
            }

            Phase.DISCARD -> {
                if (game.selfDrawWin()) return true
                // AI 主动杠（两个接口都要求 phase == DISCARD，只能在出牌这一步调）：
                // 暗杠不可抢、自己没听才做；补杠可被抢、场上有听牌对手就放弃 —— 决策都在 AI 里
                val anKong = BasicAi.bestAnKong(game, game.current)
                if (anKong != null && game.concealedKong(anKong)) {
                    playSound(SoundKind.CLAIM)
                    return true
                }
                val buKong = BasicAi.bestBuKong(game, game.current)
                if (buKong != null && game.addKong(buKong)) {
                    playSound(SoundKind.CLAIM)
                    return true
                }
                // 血战：AI 缺门优先 + 防守（不打已听对手的听口）
                val tile = BasicAi.chooseDiscardWithRisk(game, game.current)
                val ok = game.discard(tile)
                if (ok) playSound(SoundKind.DISCARD)
                ok
            }

            Phase.CLAIM -> {
                val from = game.lastDiscarder ?: return false
                val claimant = (0 until game.playerCount).firstOrNull {
                    it != from && BasicAi.bestClaim(game, it) != null
                }
                if (claimant != null) {
                    val ok = game.claim(claimant, BasicAi.bestClaim(game, claimant)!!)
                    if (ok) playSound(SoundKind.CLAIM)
                    ok
                } else {
                    var p = game.nextOf(from)
                    repeat(game.playerCount - 1) {
                        game.pass(p)
                        p = game.nextOf(p)
                    }
                    true
                }
            }

            Phase.OVER -> false
        }
    }

    /**
     * 练习模式的一步：**绝不调 AI**，只自动解析不依赖玩家决策的机械动作。
     *
     * - [Phase.DRAW] → 自动摸牌（摸完进 DISCARD，等玩家点当前座位的手牌出牌）
     * - [Phase.CLAIM] 且**没人能鸣** → 与 [stepGame] 相同地逐家「过」，推进回合
     * - [Phase.CLAIM] 有人能鸣 → 返回 false，等玩家在 dock 上代各家表态（不设超时）
     * - [Phase.DISCARD] → 返回 false，等玩家点手牌（出牌、自摸、杠都由玩家自己按）
     *
     * @return 是否发生了推进（true 走 500ms 节奏，false 走 120ms 等待节拍）
     */
    fun stepPractice(game: MahjongGame): Boolean {
        if (game.isOver) return false
        return when (game.phase) {
            Phase.DRAW -> game.draw() != null

            Phase.CLAIM -> {
                val anyClaims = (0 until game.playerCount).any { game.claimsFor(it).isNotEmpty() }
                if (anyClaims) {
                    false // 等玩家点按钮
                } else {
                    val from = game.lastDiscarder ?: return false
                    var p = game.nextOf(from)
                    repeat(game.playerCount - 1) {
                        game.pass(p)
                        p = game.nextOf(p)
                    }
                    true
                }
            }

            else -> false
        }
    }

    /**
     * 是否正在等待玩家操作（点手牌出牌 / 选择吃碰杠胡或过）。
     *
     * 玩家出牌不设超时（回合制游戏由玩家掌控节奏）；
     * 鸣牌等待 30 秒后自动「过」，防止玩家离开时牌局永久卡住。
     *
     * **练习模式**：任何座位轮到出牌、或任何一家能鸣，都等玩家代打，**不设超时**
     * （自由牌局、无计时压力）。
     */
    fun isWaitingForPlayer(game: MahjongGame): Boolean {
        val practice = game.mode == GameMode.PRACTICE
        val claimSeat = when {
            game.phase != Phase.CLAIM -> null
            practice -> (0 until game.playerCount).firstOrNull { game.claimsFor(it).isNotEmpty() }
            else -> 0.takeIf { game.claimsFor(0).isNotEmpty() }
        }
        val waiting = when {
            game.phase == Phase.DISCARD && (practice || game.current == 0) -> true
            claimSeat != null -> true
            else -> false
        }
        if (!waiting) {
            claimWaitStartMs = 0L
            return false
        }
        if (game.phase == Phase.CLAIM) {
            val claims = claimSeat?.let { game.claimsFor(it) } ?: return false
            if (!claimLogged) {
                claimLogged = true
                Log.i(TAG, "CLAIM phase, seat($claimSeat) claims=${claims.map { it::class.simpleName }}")
            }
            if (practice) return true // 练习模式不自动过：随时可操作，无计时压力
            val now = SystemClock.elapsedRealtime()
            if (claimWaitStartMs == 0L) claimWaitStartMs = now
            if (now - claimWaitStartMs > 30_000L) {
                claimWaitStartMs = 0L
                Log.i(TAG, "claim wait timeout -> pass")
                game.pass(0)
                return false
            }
            return true
        }
        claimLogged = false
        claimWaitStartMs = 0L
        return when {
            game.phase == Phase.DISCARD && (practice || game.current == 0) -> {
                if (!discardLogged) {
                    discardLogged = true
                    Log.i(TAG, "waiting for discard, seat=${game.current} hand=${game.handOf(game.current).size}")
                }
                true
            }
            else -> {
                discardLogged = false
                false
            }
        }
    }

    /**
     * 玩家点了**某家**的手牌 → 出牌。
     *
     * 练习模式四家都由玩家操控；其他玩法只认 0 号座位（AI 的手牌点不动）。
     *
     * @return 是否成功出牌（非该座位回合、或点到别人的牌时返回 false）
     */
    fun onPlayerTileTapped(game: MahjongGame, entity: Entity): Boolean {
        val practice = game.mode == GameMode.PRACTICE
        // 实体名 `hand<seat>-<index>:<牌名>` 解析座位；解析不出时按 0 号 UUID 表兜底
        val seat = seatOf(entity.getName())
            ?: if (entity.getUUID() in tileByEntity) 0 else null
        if (seat == null) return false
        if (!practice && seat != 0) {
            Log.i(TAG, "tap ignored: 非练习模式不能点 ${seat} 号位手牌")
            return false
        }

        // ---- 换三张阶段：点手牌 = 勾选 / 取消勾选要换出的牌（只有 0 号座位，其余三家代选）----
        if (!game.isSetupComplete && !game.isSwapCommitted) {
            val handIndex = handIndexOf(entity, game) ?: return false
            val ok = TableState.toggleSwap(handIndex)
            Log.i(
                TAG,
                "swap pick #$handIndex ok=$ok picked=${TableState.swapIndices.size}" +
                    " (${TableState.swapPick.joinToString("、") { it.displayName }})",
            )
            return ok
        }

        if (game.phase != Phase.DISCARD || game.current != seat) {
            Log.i(TAG, "tap ignored: 不是 $seat 号位的回合 (phase=${game.phase} cur=${game.current})")
            return false
        }
        val tile = playerTileFor(entity, game)
        if (tile == null) {
            Log.i(TAG, "tap miss: ${entity.getName()} 既不在反查表也不在手牌名里")
            return false
        }
        val ok = game.discard(tile)
        if (ok) {
            Log.i(TAG, "seat($seat) discarded ${tile.displayName}")
            playSound(SoundKind.DISCARD)
        }
        return ok
    }

    /**
     * 抓牌拖拽：牌体跟着手走（水平 + 垂直），举过 [GRAB_LIFT_THRESHOLD] 时挂亮杆提示"松手即打出"。
     *
     * @param dx 水平位移（米，右为正）
     * @param dyUp 垂直位移（米，**上为正**）
     * @return 当前是否已举过出牌高度
     */
    fun dragHandTile(entity: Entity, dx: Float, dyUp: Float): Boolean {
        val tr = entity.components[TransformComponent::class.java] ?: return false
        val p = tr.position
        val next = Vector3(p.x + dx, p.y + dyUp, p.z)
        tr.setPosition(next)
        val lifted = next.y >= Layout.standTileY + GRAB_LIFT_THRESHOLD
        setGrabGlow(entity, lifted)
        return lifted
    }

    /**
     * 松手：举过高度 → 出牌（走与点选同一条路径，含座位/回合校验）；没举过 → 回位。
     *
     * @return 是否真的把牌打了出去
     */
    fun endHandDrag(game: MahjongGame, entity: Entity): Boolean {
        val y = entity.components[TransformComponent::class.java]?.position?.y ?: Layout.standTileY
        val lifted = y >= Layout.standTileY + GRAB_LIFT_THRESHOLD
        setGrabGlow(entity, false)
        if (!lifted) {
            resetPlayerHandLayout()
            return false
        }
        val ok = onPlayerTileTapped(game, entity)
        // 没打出去（不是自己回合、或还在换三张阶段）也要回位，否则牌会停在空中
        if (!ok) resetPlayerHandLayout()
        return ok
    }

    /**
     * 抓起高亮：举过阈值时给牌体四条竖边挂亮杆（与换三张选中同一套亮边），落回时摘掉。
     */
    private fun setGrabGlow(body: Entity, on: Boolean) {
        if (on) {
            if (grabbedTile === body) return
            clearGrabGlow()
            grabbedTile = body
            val hw = Layout.TILE_W / 2f
            val hd = Layout.TILE_D / 2f
            for (sx in floatArrayOf(-1f, 1f)) {
                for (sz in floatArrayOf(-1f, 1f)) {
                    body.addChild(
                        ModelEntity(highlightEdgeMesh, highlightMaterial)
                            .place(sx * hw, 0f, sz * hd)
                            .also { it.setName(GRAB_GLOW) }
                    )
                }
            }
        } else if (grabbedTile === body) {
            clearGrabGlow()
        }
    }

    /** 摘掉抓手高亮。牌体可能已被 `sync` 重建销毁，因此只按名字删子实体、并清引用。 */
    private fun clearGrabGlow() {
        grabbedTile?.getChildren()?.toList()?.forEach { child ->
            if (child?.getName() == GRAB_GLOW) child.destroy(recursively = true)
        }
        grabbedTile = null
    }

    // ---------------------------------------------------------------- 指示箭头

    /** 切换指示箭头（及其子实体）的可见性：未准备时隐藏，准备后才出现。 */
    private fun setPointerVisible(entity: Entity, visible: Boolean) {
        entity.components[ModelComponent::class.java]?.let {
            if (it.isVisible != visible) it.isVisible = visible
        }
        entity.getChildren().toList().forEach { child ->
            val model = child?.components?.get(ModelComponent::class.java) ?: return@forEach
            if (model.isVisible != visible) model.isVisible = visible
        }
    }

    /**
     * 指示箭头**平滑转向**当前出牌者（由组合层的 32ms 循环驱动，不占对局驱动）。
     *
     * 走最短弧：`delta` 归一到 (-180, 180]，因此 0 号 ↔ 3 号之间不会绕远路，
     * 每帧最多转 [POINTER_STEP_DEG]°，360° 约 1.7s。
     */
    fun tickPointer() {
        val root = pointerRoot ?: return
        if (!isReady) return
        var delta = pointerTargetDeg - pointerYawDeg
        delta = ((delta + 540f) % 360f) - 180f
        pointerYawDeg = if (abs(delta) <= POINTER_STEP_DEG) {
            pointerTargetDeg
        } else {
            pointerYawDeg + delta.coerceIn(-POINTER_STEP_DEG, POINTER_STEP_DEG)
        }
        root.components[TransformComponent::class.java]
            ?.setEulerAngles(EulerAngles(0f, pointerYawDeg, 0f))
    }

    /** 目标朝向 = 当前该出牌的座位（换三张/定缺阶段即庄家）。 */
    private fun updatePointerTarget(game: MahjongGame) {
        pointerTargetDeg = Layout.seatYaw(game.current).toFloat()
    }

    /**
     * 实体名 → 座位号：`hand<seat>-<index>:<牌名>` / `face<seat>-<index>:<牌名>`。
     *
     * 不是手牌实体（如 `handRoot0`、牌墙、牌河）返回 null。
     */
    private fun seatOf(name: String): Int? {
        val rest = when {
            name.startsWith("hand") -> name.removePrefix("hand")
            name.startsWith("face") -> name.removePrefix("face")
            else -> return null
        }
        val digits = rest.takeWhile { it.isDigit() }
        if (digits.isEmpty() || digits.length >= rest.length || rest[digits.length] != '-') return null
        return digits.toIntOrNull()
    }

    /**
     * 射线打到的实体 → 玩家的**第几张手牌**（实例下标）。
     *
     * 换三张勾选必须用下标：`Tile` 值相等，用牌值会把两张相同牌判成一张。
     * 先按 UUID 查反查表；查不到再按实体名（`hand0-<index>:<牌名>` / `face0-<index>:...`）兜底。
     */
    private fun handIndexOf(entity: Entity, game: MahjongGame): Int? {
        handIndexByEntity[entity.getUUID()]?.let { return it }
        val name = entity.getName()
        if (!name.startsWith("hand0-") && !name.startsWith("face0-")) return null
        val index = name.substringAfter('-').substringBefore(':').toIntOrNull() ?: return null
        // 兜底路径要确认这个下标真的属于当前手牌（重建后旧 UUID/旧名可能残留）
        if (index !in 0 until game.handOf(0).size) return null
        return index
    }

    /**
     * 射线打到的实体 → **该座位**的哪张手牌。
     *
     * 0 号座位先按 UUID 查反查表（只登记了 0 号）；其余座位（练习模式）按实体名解析。
     * 名字兜底是必要的：射线最先打到的是凸出牌体 0.5mm 的**牌面片**（子实体，名字以 `face<seat>-` 开头），
     * 以及手牌重建后残留的旧 UUID —— 只认牌体 UUID 时，点牌面就会"点了没反应"。
     */
    private fun playerTileFor(entity: Entity, game: MahjongGame): Tile? {
        val name = entity.getName()
        val seat = seatOf(name) ?: return null
        if (seat == 0) tileByEntity[entity.getUUID()]?.let { return it }
        val index = name.substringAfter('-').substringBefore(':').toIntOrNull() ?: return null
        return game.handOf(seat).getOrNull(index)
    }

    /**
     * 把对局状态同步到 3D 场景（幂等：签名一致就跳过，不重建实体）。
     *
     * - 牌墙：可见张数 = 剩余牌数，均匀分到四家（发完牌 84 = 4×21）
     * - 手牌：牌型序列变了才重建该家手牌
     * - 牌河：张数/牌型变了才重建该家牌河
     */
    fun sync(game: MahjongGame) {
        if (!resourcesCreated) return
        lastGame = game
        syncWall(game)
        for (seat in 0 until 4) {
            syncHand(seat, game)
            syncRiver(seat, game)
            syncMelds(seat, game)
        }
        // 状态/开门家变了就重摆牌墙（有指纹去重，正常每 tick 只做一次字符串比较）
        layoutWallSeats(game)
        // 指示箭头：目标朝向跟着当前出牌者走（真正转动由 tickPointer 平滑推进）
        updatePointerTarget(game)
        // 发牌动画：四家手牌全部建好后统一起算，之后每 tick 按"四张一组"推进可见数量
        advanceDeal()
        // 推进换三张飞牌 / 杠牌下落 / 定缺标记等阶段动画（帧驱动，不阻塞对局）
        advanceAnimations(game)
    }

    /**
     * 牌墙可见性：**两态**。
     *
     * - **未准备** → 整副 **108 张全显示**（每家 27 个实体、两层 14 摞），看起来就是"还没发牌"
     * - **准备后** → 只显示**剩余牌**（开局已发走 53 张）：四川系 **55 张**、广东 **83 张**
     *   （广东 136 张、实体仍按 108 建，段长上限会多隐藏一批实体）
     *
     * 准备后的判定（这段刚修过"摸牌牌堆不减"的 bug，**别改判定方式**）：
     * - 第 k 段归 `order[k] = (openingSeat + k) % 4`（开牌从开门家的墙开始取）
     * - 剩余是一段连续区间 `[head, wallTotal - tail)`：`removed = wallTotal - wall.size`、
     *   `tail = kongEvents.size`（杠后从尾部倒摸）、`head = removed - tail`（普通从头部正摸）
     * - 段内第 i 张的全局号是 `lo + i`，**逐张判它是否落在区间内** —— 不能用
     *   "最后一张序号+1"当数量（那样段头被取走后仍全显示，摸牌牌堆不减）
     * - 再叠一层段长上限 `i < size`：超出本段的实体恒隐藏
     *
     * 可见性要同时切子实体"牌背片"的 `ModelComponent.isVisible`，否则贴图会留在原地。
     */
    private fun syncWall(game: MahjongGame) {
        // 未准备 = 整副 108 张全显示
        if (!isReady) {
            for (seat in 0 until 4) {
                val row = wallTileEntities[seat] ?: continue
                for (entity in row) {
                    if (entity != null) setWallEntityVisible(entity, visible = true)
                }
            }
            return
        }

        val total = game.wall.size
        val wallTotal = Layout.wallTotal(game.mode)
        val removed = wallTotal - total
        if (removed < 0) return // 尚未按本玩法的牌墙初始化（理论不会发生）

        // 尾部取走的张数：每杠一次补一张；墙已空时补不出，所以封顶在 removed 内
        val tail = game.kongEvents.size.coerceIn(0, removed)
        val head = removed - tail

        // 第 k 段归 order[k]，order 从开门家起（开牌就从开门家的墙开始取）
        val order = (0 until 4).map { (game.openingSeat + it) % 4 }
        val prefix = Layout.wallPrefixOf(game.mode)
        val sizes = Layout.wallSizeOf(game.mode)
        for (k in order.indices) {
            val seat = order[k]
            val lo = prefix[k]
            val size = sizes[k]
            val row = wallTileEntities[seat] ?: continue
            for (i in row.indices) {
                val entity = row[i] ?: continue
                val global = lo + i
                // ① 段长上限：准备后只用前 size 个实体 ② 落在剩余区间内才显示
                val shouldShow = i < size && global >= head && global < wallTotal - tail
                setWallEntityVisible(entity, visible = shouldShow)
            }
        }
    }

    /** 切换一张牌墙实体（及其"牌背片"子实体）的可见性。 */
    private fun setWallEntityVisible(entity: Entity, visible: Boolean) {
        val model = entity.components[ModelComponent::class.java] ?: return
        if (model.isVisible != visible) model.isVisible = visible
        // 子实体"牌背片"有自己独立的 ModelComponent，**不会**跟着父级隐藏，
        // 不同步切换就会出现"牌墙摸走了，那张贴图还留在原地"
        entity.getChildren().forEach { child ->
            val childModel = child.components[ModelComponent::class.java] ?: return@forEach
            if (childModel.isVisible != visible) childModel.isVisible = visible
        }
    }

    // ---------------------------------------------------------------- 阶段动画

    /**
     * 推进所有阶段动画。每 tick 由 [sync] 调一次 —— **帧驱动，绝不让对局驱动 `delay` 等动画**。
     */
    private fun advanceAnimations(game: MahjongGame) {
        val now = SystemClock.elapsedRealtime()

        // 换三张刚交收 → 四家交出的牌飞向接收方
        if (game.isSwapCommitted != swapWasCommitted) {
            if (game.isSwapCommitted) startSwapFly(game, now)
            swapWasCommitted = game.isSwapCommitted
        }
        // 定缺刚完成 → 各家手牌区浮出"缺X"标记
        if (game.isVoidChosen != voidWasChosen) {
            if (game.isVoidChosen) spawnVoidMarkers(game, now)
            voidWasChosen = game.isVoidChosen
        }
        // 抢杠挂起：进入/解除各打一条，logcat 里 grep `robKong` 即可复现定位
        if (game.isRobKongPending != robWasPending) {
            robWasPending = game.isRobKongPending
            Log.i(TAG, "robKong pending=${game.isRobKongPending} winners=${game.winners} kongs=${game.kongEvents.size}")
        }

        // ① 换三张飞牌
        swapFly?.let { fly ->
            val t = (now - fly.startMs).toFloat() / SWAP_FLY_MS
            if (t >= 1f) {
                fly.entities.forEach { it.destroy(recursively = true) }
                swapFly = null
            } else {
                val k = t * t * (3f - 2f * t) // smoothstep：起步与收尾都缓
                for (i in fly.entities.indices) {
                    val a = fly.from[i]
                    val b = fly.to[i]
                    fly.entities[i].components[TransformComponent::class.java]?.setPosition(
                        Vector3(a.x + (b.x - a.x) * k, a.y + (b.y - a.y) * k, a.z + (b.z - a.z) * k),
                    )
                }
            }
        }

        // ② 杠牌"弹起 → 落回"
        val jumpIt = dropJumps.iterator()
        while (jumpIt.hasNext()) {
            val j = jumpIt.next()
            val tr = j.entity.components[TransformComponent::class.java]
            val t = (now - j.startMs).toFloat() / JUMP_MS
            if (t >= 1f) {
                tr?.setPosition(j.base)
                jumpIt.remove()
            } else {
                tr?.setPosition(Vector3(j.base.x, j.base.y + j.lift * (1f - t), j.base.z))
            }
        }

        // ③ 定缺标记：停留 → 缩小消失 → 销毁（不留下常驻实体）
        val markerIt = voidMarkers.iterator()
        while (markerIt.hasNext()) {
            val m = markerIt.next()
            val elapsed = now - m.startMs
            if (elapsed >= VOID_MARKER_MS && !m.fading) {
                m.fading = true
                m.destroyAtMs = now + VOID_MARKER_FADE_MS
                playScaleOut(m.entity, VOID_MARKER_FADE_MS / 1000f)
            }
            if (m.fading && now >= m.destroyAtMs) {
                m.entity.destroy(recursively = true)
                markerIt.remove()
            }
        }
    }

    /** 换三张：四家交出的牌从各自手牌区飞向接收方（世界空间，挂在 `fittedRoot` 下）。 */
    private fun startSwapFly(game: MahjongGame, now: Long) {
        val parent = fittedRoot ?: return
        val entities = mutableListOf<Entity>()
        val from = mutableListOf<Vector3>()
        val to = mutableListOf<Vector3>()
        for (seat in 0 until 4) {
            val outgoing = game.swapSelectionOf(seat)
            if (outgoing.isEmpty()) continue
            val handPos = handRoots[seat]?.components?.get(TransformComponent::class.java)?.position ?: continue
            val targetPos = handRoots[game.swapTargetOf(seat)]
                ?.components?.get(TransformComponent::class.java)?.position ?: continue
            for ((i, tile) in outgoing.withIndex()) {
                val offset = (i - (outgoing.size - 1) / 2f) * Layout.STEP
                val start = Vector3(handPos.x + offset, Layout.standTileY, handPos.z)
                val end = Vector3(targetPos.x + offset, Layout.standTileY, targetPos.z)
                val body = ModelEntity(standTileMesh, tileRedMaterial).also {
                    it.setName("swapFly$seat-$i:${tile.displayName}")
                    parent.addChild(it)
                }
                attachBodyShell(body, flat = false, faceSign = 1f)
                faceMaterialFor(tile)?.let { material ->
                    body.addChild(
                        ModelEntity(facePlateMesh, material)
                            .place(0f, 0f, Layout.PLATE_Z)
                            .also { it.setName("swapFlyFace$seat-$i") },
                    )
                }
                body.components[TransformComponent::class.java]?.setPosition(start)
                playPopIn(body)
                entities += body
                from += start
                to += end
            }
        }
        if (entities.isEmpty()) return
        swapFly = SwapFlyState(now, entities, from, to)
    }

    /** 定缺：在各家手牌区上方浮出"缺X"标记（世界空间，朝向玩家；停留后缩小消失）。 */
    private fun spawnVoidMarkers(game: MahjongGame, now: Long) {
        val parent = fittedRoot ?: return
        for (seat in 0 until 4) {
            val suit = game.voidSuitOf(seat) ?: continue
            val material = voidMarkerMaterialFor(suit) ?: continue
            val mesh = voidMarkerMesh ?: continue
            val handPos = handRoots[seat]?.components?.get(TransformComponent::class.java)?.position ?: continue
            val marker = ModelEntity(mesh, material).also {
                it.setName("void$seat:${suit.name}")
                parent.addChild(it)
            }
            marker.components[TransformComponent::class.java]?.setPosition(
                Vector3(handPos.x, Layout.standTileY + 0.075f, handPos.z),
            )
            playPopIn(marker)
            voidMarkers += VoidMarker(marker, now)
        }
    }

    /** 缩小到 0（"淡出"的近似）：走 SDK 自带动画，不阻塞 tick。 */
    private fun playScaleOut(target: Entity, durationSec: Float) {
        runCatching {
            target.playAnimation(
                AnimationResource.generateWithTweenAnimation(
                    TweenAnimation.createTweenAnimation(
                        bindTarget = AnimationBindTarget.bindScale(),
                        from = Vector3(1f, 1f, 1f),
                        to = Vector3(0.01f, 0.01f, 0.01f),
                        duration = durationSec,
                        easeType = EaseType.EASE_IN,
                    )
                )
            )
        }
    }

    /** 定缺标记：每种花色一份材质，四个座位共用；网格只建一次。 */
    private var voidMarkerMesh: MeshResource? = null
    private val voidMarkerMaterials = mutableMapOf<Suit, UnlitMaterial>()

    private fun voidMarkerMaterialFor(suit: Suit): UnlitMaterial? {
        voidMarkerMaterials[suit]?.let { return it }
        if (voidMarkerMesh == null) {
            voidMarkerMesh = MeshResource.createPlane(0.052f, 0.024f).persisted()
        }
        val texture = TextureResource(voidMarkerBitmap(suit)).persisted()
        faceTextures += texture // 复用"待释放贴图"清单，destroy 时统一 close
        val material = UnlitMaterial.create().apply { setBaseColorTexture(texture) }.persisted()
        voidMarkerMaterials[suit] = material
        return material
    }

    /**
     * "缺X"标记贴图：Canvas 现画（与牌面素材同一套路）。
     * 位图不参与 Compose 主题，故这里用固定色而非 `PicoTheme`。
     */
    private fun voidMarkerBitmap(suit: Suit): Bitmap {
        val w = 208
        val h = 96
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(android.graphics.Color.rgb(28, 30, 36))
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
            typeface = Typeface.DEFAULT_BOLD
        }
        paint.color = android.graphics.Color.rgb(238, 238, 238)
        paint.textSize = 54f
        canvas.drawText("缺", w * 0.31f, h * 0.72f, paint)
        paint.color = when (suit) {
            Suit.WAN -> android.graphics.Color.rgb(235, 96, 96)
            Suit.TONG -> android.graphics.Color.rgb(121, 168, 245)
            Suit.TIAO -> android.graphics.Color.rgb(128, 203, 132)
            Suit.HONOR -> android.graphics.Color.rgb(220, 220, 220)
        }
        paint.textSize = 60f
        val label = when (suit) {
            Suit.WAN -> "万"
            Suit.TONG -> "筒"
            Suit.TIAO -> "条"
            Suit.HONOR -> "字"
        }
        canvas.drawText(label, w * 0.71f, h * 0.74f, paint)
        return bitmap
    }

    private fun syncHand(seat: Int, game: MahjongGame) {
        val root = handRoots[seat] ?: return
        if (!isReady) {
            // 未准备 = 不发牌：清空这家手牌并记住"已清"，避免每次 sync 都反复销毁重建
            if (handSignature[seat]?.isNotEmpty() != false) {
                root.destroyChildren()
                handSignature[seat] = emptyList()
                if (seat == 0) {
                    tileByEntity.clear()
                    handIndexByEntity.clear()
                }
            }
            return
        }
        val hand = game.handOf(seat)
        val signature = hand.map { it.index }
        if (signature == handSignature[seat]) return
        handSignature[seat] = signature
        root.destroyChildren()
        if (seat == 0) {
            // 玩家手牌实体已销毁，反查表必须同步失效
            tileByEntity.clear()
            handIndexByEntity.clear()
        }
        // 刚摸的牌固定在最右侧，与前面已整理的手牌空出半张牌的距离
        val drawnAtEnd = seat == game.current && game.phase == Phase.DISCARD &&
            hand.isNotEmpty() && hand.last() == game.drawnTile
        for (i in hand.indices) {
            val x = handTileX(i, hand.size, drawnAtEnd)
            root.addChild(makeHandTile(seat, i, hand[i], x))
        }
    }

    /**
     * 发牌动画推进：**四家手牌全部建好之后统一起算**，再按时间逐组显示。
     *
     * 为什么不能在 `syncHand` 里按"该家手牌建好"起算：
     * 点准备后的第一帧 `sync` 会同步构建四家共 53 张手牌，其中每个**新牌型**首次创建
     * `TextureResource` 在模拟器上约 200ms/张 → 整轮阻塞 5~6 秒（主线程冻结、不出帧）。
     * 如果 0 号座位建好就起算，等其余三家建完时 `elapsed` 已经超过 3 秒，下一次 tick
     * 算出的可见数量直接跳满 14 张 —— 用户看到的就是"没有发牌动画、手牌瞬间全出"。
     *
     * 现在：`dealArmed` 期间手牌一律隐藏；四家都建好后记一次统一的 [dealStartMs]，
     * 之后每个 tick 按"四张一组 + 座位错开"推进可见数量；超过 [DEAL_TOTAL_MS] 收尾。
     */
    private fun advanceDeal() {
        if (!isReady) return
        val now = SystemClock.elapsedRealtime()
        if (dealArmed) {
            val allBuilt = (0 until 4).all { handRoots[it] != null && handSignature[it] != null }
            if (allBuilt) {
                dealArmed = false
                dealStartMs = now
                Log.i(TAG, "deal start (all hands built)")
            }
        }
        if (dealStartMs != Long.MIN_VALUE && now - dealStartMs >= DEAL_TOTAL_MS) {
            dealStartMs = Long.MIN_VALUE
            Log.i(TAG, "deal done")
        }
        for (seat in 0 until 4) {
            val root = handRoots[seat] ?: continue
            val count = handSignature[seat]?.size ?: 0
            applyDealVisibility(seat, root, count, now)
        }
    }

    /**
     * 发牌逐**组**出现：把这家手牌的**可见数量**按时间推进（不重建实体，只切可见性）。
     *
     * - 未准备 / 等待起算（[dealArmed]）→ 隐藏
     * - 不在发牌窗口内（`dealStartMs == MIN_VALUE`）→ 全显
     * - 发牌窗口内：**四张一组**地出现 —— 组数 = `floor(elapsed / DEAL_GROUP_MS) + 1`，
     *   可见数 = `组数 × 4`（末组补齐到 `count`）。14 张 = 4 组 ≈ 1.2s，四家错开约 1.5s 出完
     * - 四家有 [DEAL_SEAT_STAGGER_MS] 的先后错开，看起来像"按顺序发牌"
     * - 新露出的牌补一个 [playPopIn]；隐藏与露出都要同步子实体（牌面片/牌背片/亮杆），
     *   否则贴图会留在原地（本项目已踩过）
     */
    private fun applyDealVisibility(seat: Int, root: Entity, count: Int, now: Long) {
        val visible = when {
            !isReady -> count                       // 未准备（此时手牌本就被清空）
            dealArmed -> 0                          // 等四家手牌全部建好，先不显示
            dealStartMs == Long.MIN_VALUE -> count  // 发牌结束（或未开始）→ 全显
            else -> {
                val elapsed = now - dealStartMs - seat * DEAL_SEAT_STAGGER_MS
                if (elapsed <= 0L) {
                    0
                } else {
                    val groups = (elapsed / DEAL_GROUP_MS).toInt() + 1
                    (groups * DEAL_GROUP_SIZE).coerceIn(0, count)
                }
            }
        }
        // 可见张数变化时打一条（每家长度 5 条：0/4/8/12/14），用来验证发牌节奏
        if (visible != dealVisibleLogged[seat]) {
            dealVisibleLogged[seat] = visible
            Log.i(TAG, "deal visible seat=$seat $visible/$count")
        }
        val children = root.getChildren()
        for (i in children.indices) {
            val body = children[i] ?: continue
            val model = body.components[ModelComponent::class.java] ?: continue
            val show = i < visible
            if (model.isVisible == show) continue
            model.isVisible = show
            if (show) playPopIn(body) // 到点才出现的牌弹一下
            body.getChildren().forEach { child ->
                val cm = child.components[ModelComponent::class.java] ?: return@forEach
                if (cm.isVisible != show) cm.isVisible = show
            }
        }
    }

    /**
     * 手牌第 index 张的横向位置。
     *
     * - 无刚摸的牌：整手牌整体居中。
     * - 有刚摸的牌：已整理的 (count-1) 张整体居中，摸牌附在最右侧，中心距多出 [Layout.DRAWN_GAP]
     *   （两牌之间的空隙恰为半张牌宽）；之后打出任意一张，余牌位置不变。
     */
    private fun handTileX(index: Int, count: Int, drawnAtEnd: Boolean): Float {
        if (drawnAtEnd) {
            if (index == count - 1) {
                return ((count - 2) / 2f) * Layout.STEP + Layout.STEP + Layout.DRAWN_GAP
            }
            return (index - (count - 2) / 2f) * Layout.STEP
        }
        return (index - (count - 1) / 2f) * Layout.STEP
    }

    private fun syncRiver(seat: Int, game: MahjongGame) {
        val root = riverRoots[seat] ?: return
        val pile = game.discards[seat]
        val signature = pile.map { it.index }
        if (signature == riverSignature[seat]) return
        riverSignature[seat] = signature
        root.destroyChildren()
        for (i in pile.indices) root.addChild(makeRiverTile(seat, i, pile[i]))
    }

    /** 手牌：立起，正面挂牌面片（牌体素色，花色只在正面）。 */
    private fun makeHandTile(seat: Int, index: Int, tile: Tile, x: Float): Entity {
        // 换三张选中：整张牌抬高 1/3 牌高，并给四条竖边加亮杆（"边缘高亮"）
        // 换三张选中按**手牌下标**判定 —— 同名牌的另一张不会跟着亮
        val selected = seat == 0 && index in swapSelected
        val y = Layout.standTileY + if (selected) Layout.TILE_H / 3f else 0f
        // 练习模式：其余三家的手牌牌面转朝 0 号玩家（世界 +Z），四家手牌都看得清、点得到
        val faceYaw = if (lastGame?.mode == GameMode.PRACTICE && seat != 0) -Layout.seatYaw(seat) else 0f
        val body = ModelEntity(standTileMesh, tileRedMaterial)
            .place(x, y, 0f, yawDeg = faceYaw)
            .also { it.setName("hand$seat-$index:${tile.displayName}") }
        // 立起的牌：牌面朝 +Z（练习模式转朝玩家时整体 yaw，罩片作为子节点跟着转）
        attachBodyShell(body, flat = false, faceSign = 1f)
        val face = faceMaterialFor(tile)?.let { material ->
            ModelEntity(facePlateMesh, material)
                .place(0f, 0f, Layout.PLATE_Z)
                .also { it.setName("face$seat-$index:${tile.displayName}") }
        }
        face?.let { body.addChild(it) }
        // 牌背：同一块平面贴在背面并转 180°，法线朝 -Z（其他三家看到的就是这张牌背）
        body.addChild(
            ModelEntity(facePlateMesh, backMaterial)
                .place(0f, 0f, Layout.PLATE_BACK_Z, yawDeg = 180f)
                .also { it.setName("back$seat-$index:${tile.displayName}") }
        )

        if (selected) addHighlightEdges(body)

        // 常规玩法只给 0 号座位挂交互（AI 的手牌点不动）；练习模式四家都由玩家操控 → 全部可点。
        // UUID 反查表仍只登记 0 号：换三张勾选、牌面反查都按座位名解析兜底，避免重建后残留旧条目。
        val tappable = seat == 0 || lastGame?.mode == GameMode.PRACTICE
        if (tappable) {
            // 交互的两个前提缺一不可：碰撞体（几何边界）+ 可交互组件（交互开关）。
            // 碰撞盒比牌体厚 2mm，好让凸出牌面 0.5mm 的牌面片也在可点范围内。
            body.components.set(
                CollisionComponent(
                    collisionShape = listOf(handTileShape),
                    physicsMaterial = handTilePhysics,
                )
            )
            body.components.set(InteractableComponent())
        }
        if (seat == 0) {
            // 牌面片凸出牌体 0.5mm，射线最先打到的其实是**牌面**而不是牌体；
            // 两个实体都要登记，否则点牌面会查不到牌型，表现为"点了没反应"。
            tileByEntity[body.getUUID()] = tile
            face?.let { tileByEntity[it.getUUID()] = tile }
            // 换三张勾选还要知道"第几张手牌"（实例），否则两张同名牌分不开
            handIndexByEntity[body.getUUID()] = index
            face?.let { handIndexByEntity[it.getUUID()] = index }
        }
        return body
    }

    /**
     * 选中牌的**边缘高亮**：四条竖边各贴一根细杆。
     *
     * 杆宽 2.2mm、棱线处只凸出约 1.1mm，因此只看得到一圈亮边，不会糊住牌面；
     * 杆高与牌高相同（网格以牌体中心为原点，故局部 y = 0 即可对齐）。
     */
    private fun addHighlightEdges(body: Entity) {
        val hw = Layout.TILE_W / 2f
        val hd = Layout.TILE_D / 2f
        for (sx in floatArrayOf(-1f, 1f)) {
            for (sz in floatArrayOf(-1f, 1f)) {
                body.addChild(
                    ModelEntity(highlightEdgeMesh, highlightMaterial)
                        .place(sx * hw, 0f, sz * hd)
                        .also { it.setName("hl${if (sx < 0) "L" else "R"}${if (sz < 0) "B" else "F"}") }
                )
            }
        }
    }

    /**
     * 副露（吃/碰/明杠/暗杠）：平放、面朝上，横向排在牌墙与手牌之间。
     *
     * 没有这一步的话，碰完只是手牌少了两张，玩家看不到任何结果，看起来像"功能没实现"。
     */
    private fun syncMelds(seat: Int, game: MahjongGame) {
        val root = meldRoots[seat] ?: return
        val melds = game.melds[seat]
        val signature = melds.map { meld -> meld.tiles.map { it.index } }
        if (signature == meldSignature[seat]) return
        val previous = meldSignature[seat]
        meldSignature[seat] = signature
        root.destroyChildren()

        val total = melds.sumOf { it.tiles.size }
        val gaps = (melds.size - 1).coerceAtLeast(0)
        val slots = total + gaps
        var slot = 0
        for ((meldIndex, meld) in melds.withIndex()) {
            // 暗杠要"盖起来"（显示牌背）以区别明杠/补杠（都亮牌面）
            val faceUp = meld !is Meld.AnGang
            // 新增或由碰转杠的杠：四张牌"弹起后落回"，看得出刚杠了
            val isNewGang = (meld is Meld.Gang || meld is Meld.AnGang) &&
                meldIndex == melds.lastIndex &&
                previous?.lastOrNull() != meld
            for (tile in meld.tiles) {
                val x = (slot - (slots - 1) / 2f) * Layout.STEP
                val entity = makeFlatFacedTile("meld$seat-$slot:${tile.displayName}", tile, x, 0f, faceUp = faceUp)
                root.addChild(entity)
                if (isNewGang) {
                    val base = entity.components[TransformComponent::class.java]?.position
                    if (base != null) {
                        entity.components[TransformComponent::class.java]
                            ?.setPosition(Vector3(base.x, base.y + JUMP_LIFT, base.z))
                        dropJumps += DropJump(entity, SystemClock.elapsedRealtime(), base, JUMP_LIFT)
                    }
                }
                slot++
            }
            slot++ // 牌组之间留一格空隙，便于区分吃/碰/杠
        }
    }

    /** 牌河：平放、面朝上，按 6 列分行，从靠近玩家一侧往桌心排。 */
    private fun makeRiverTile(seat: Int, index: Int, tile: Tile): Entity {
        val row = index / Layout.RIVER_COLS
        val col = index % Layout.RIVER_COLS
        val x = (col - (Layout.RIVER_COLS - 1) / 2f) * Layout.RIVER_COL_GAP
        val z = 0.02f - row * Layout.RIVER_ROW_GAP
        return makeFlatFacedTile("river$seat-$index:${tile.displayName}", tile, x, z)
    }

    /**
     * 牌体网格：STANDARD 拓扑 + 圆角半径。
     *
     * 原来的 `createBox(size, cornerRadius)` 只把四条长棱倒圆，牌的**八个角**仍是硬棱角；
     * 换成 STANDARD 拓扑后 12 条棱、8 个角全部按 [Layout.TILE_CORNER] 倒成弧面。
     */
    private fun tileMeshBox(size: Vector3): MeshResource =
        MeshResource.createBox(
            BoxOption(size)
                .setTopology(PrimitiveBoxTopology.STANDARD)
                .setCornerRadius(Layout.TILE_CORNER),
        ).persisted()

    /**
     * 给牌体加一层素白罩片，让侧面呈"牌面侧 3/4 白 + 牌背侧 1/4 红"（红即牌体本色的 #941315，绕牌一周）。
     *
     * 罩片厚 [Layout.SHELL_RATIO]（3/4 牌厚），沿牌面方向顶到牌面那一侧：
     * 牌面在 +Z（立起牌）时罩片中心 z = +(1/8)牌厚，牌面在 -Y（平放扣着）时中心 y = -(1/8)牌厚。
     *
     * @param flat true = 平放牌（厚度在 Y 轴）；false = 立起牌（厚度在 Z 轴）
     * @param faceSign 牌面朝向的正负号（+1 = +Y/+Z，-1 = -Y/-Z）
     */
    private fun attachBodyShell(body: Entity, flat: Boolean, faceSign: Float) {
        val shell = ModelEntity(if (flat) shellFlatMesh else shellStandMesh, handBodyMaterial)
            .also { it.setName("bodyShell") }
        // 再往牌面外顶 0.2mm，避免罩片正面与牌体正面共面；牌面片在 0.5mm 外，不会被挡住
        val offset = faceSign * (Layout.TILE_D * 0.125f + 0.0002f)
        if (flat) {
            shell.place(0f, offset, 0f)
        } else {
            shell.place(0f, 0f, offset)
        }
        body.addChild(shell)
    }

    /**
     * 平放的牌 + 朝上的牌面（牌面平面绕 X 轴 -90°，法线朝 +Y），并做入场缩放动画。
     *
     * @param faceUp false = **盖起来显示牌背**（暗杠用，以区别亮牌面的明杠/补杠）
     */
    private fun makeFlatFacedTile(name: String, tile: Tile, x: Float, z: Float, faceUp: Boolean = true): Entity {
        val body = ModelEntity(flatTileMesh, tileRedMaterial)
            .place(x, Layout.flatTileY, z)
            .also { it.setName(name) }
        // 平放：牌面朝上时罩片盖的是上面 3/4，扣着（暗杠）时反过来
        attachBodyShell(body, flat = true, faceSign = if (faceUp) 1f else -1f)
        val plateMaterial = if (faceUp) faceMaterialFor(tile) else backMaterial
        plateMaterial?.let { material ->
            body.addChild(
                ModelEntity(facePlateMesh, material)
                    .place(0f, Layout.TILE_D / 2f + 0.0005f, 0f, pitchDeg = -90f)
                    .also { it.setName("${name}Face") }
            )
        }
        playPopIn(body)
        return body
    }

    /** 入场动画：0.18 秒从 0 放大到 1（只用于牌河/副露这类新出现的牌）。 */
    private fun playPopIn(target: Entity) {
        runCatching {
            val animation = AnimationResource.generateWithTweenAnimation(
                TweenAnimation.createTweenAnimation(
                    bindTarget = AnimationBindTarget.bindScale(),
                    from = Vector3(0.01f, 0.01f, 0.01f),
                    to = Vector3(1f, 1f, 1f),
                    duration = 0.18f,
                    easeType = EaseType.EASE_OUT,
                )
            )
            target.playAnimation(animation)
        }
    }

    /**
     * 销毁全部子实体。
     *
     * **必须 `recursively = true`**：牌体上挂着牌面片/牌背片这个子实体，
     * 非递归销毁会把子实体变成孤儿留在世界里 —— 实测现象就是
     * "牌打出去后，那张贴图还在原地"。
     */
    private fun Entity.destroyChildren() {
        getChildren().forEach { it.destroy(recursively = true) }
    }

    /**
     * 播放音效。失败静默忽略 —— 音效缺失绝不能影响牌局。
     */
    private fun playSound(kind: SoundKind) {
        val ctx = appContext ?: return
        // 懒加载：合成 WAV（写文件 + 解码）是纯 IO，放在首帧会拖慢转牌出现
        if (sounds == null) sounds = runCatching { Sounds(ctx) }.getOrNull()
        val res = sounds?.resource(kind) ?: return
        val target = fittedRoot ?: return
        runCatching { target.playAudio(res) }
    }

    /** 一局结束：有人胡牌时放胜利音效。 */
    fun onRoundFinished(game: MahjongGame) {
        if (game.winner != null) playSound(SoundKind.WIN)
    }

    /**
     * 加载/待机指示：一张**发财**牌漂在桌面正中央，由外层 ticker 驱动自转。
     *
     * 用 3D 实体而不是 2D 窗口浮层 —— 用户明确要求"进游戏加载不要用窗口"，
     * 而且 3D 实体不带碰撞体、不截断空间射线。
     * 只在**未准备**时可见（此时桌上没手牌，正中央正好是空的）。
     */
    private fun buildLoadSpinner(parent: Entity) {
        val body = ModelEntity(standTileMesh, tileRedMaterial)
            .also { it.setName("loadSpinner") }
        attachBodyShell(body, flat = false, faceSign = 1f)
        // 发财 = HONOR rank 6 → faces/green.png（字牌素材里就有）
        faceMaterialFor(Tile(Suit.HONOR, 6))?.let { material ->
            body.addChild(
                ModelEntity(facePlateMesh, material)
                    .place(0f, 0f, Layout.PLATE_Z)
                    .also { it.setName("loadSpinnerFace") },
            )
        }
        body.addChild(
            ModelEntity(facePlateMesh, backMaterial)
                .place(0f, 0f, Layout.PLATE_BACK_Z, yawDeg = 180f)
                .also { it.setName("loadSpinnerBack") },
        )
        // 漂在桌面正中央、离桌 8cm
        body.components[TransformComponent::class.java]
            ?.setPosition(Vector3(0f, Layout.standTileY + 0.08f, 0f))
        parent.addChild(body)
        loadSpinner = body
        setLoadSpinnerVisible(!isReady)
    }

    /** 显示/隐藏加载牌（连同它的牌面片/牌背片子实体一起切，避免贴图残留）。 */
    fun setLoadSpinnerVisible(visible: Boolean) {
        val entity = loadSpinner ?: return
        val model = entity.components[ModelComponent::class.java] ?: return
        if (model.isVisible != visible) model.isVisible = visible
        entity.getChildren().forEach { child ->
            val cm = child.components[ModelComponent::class.java] ?: return@forEach
            if (cm.isVisible != visible) cm.isVisible = visible
        }
    }

    /** 让加载牌自转（每 tick 调一次；实体未建好时安全 no-op）。 */
    fun rotateLoadSpinner(deg: Float) {
        val entity = loadSpinner ?: return
        loadSpinnerYaw = (loadSpinnerYaw + deg) % 360f
        entity.components[TransformComponent::class.java]
            ?.setEulerAngles(EulerAngles(0f, loadSpinnerYaw, 0f))
    }

    /**
     * 「准备」开关 —— **没准备前不能发牌**。
     *
     * 发牌本身是规则层在 `MahjongGame` 构造时完成的（涉及 108 牌墙、庄14/闲13、测试都依赖它），
     * 所以这里从**表现层**收口：未准备时场景**不渲染任何手牌**、牌墙保持满的 55 张，
     * 看起来就是"还没发牌"；点准备后重置四家手牌签名让其重建。每局 `restart()` 会把
     * ready 置回 false，因此新一局也从"未发牌"开始。
     */
    fun setReady(value: Boolean) {
        if (value == isReady) return
        isReady = value
        // 点准备 → 收起中央的加载牌 + 挂起发牌动画（等四家手牌都建好再统一起算）；退回未准备 → 反向
        setLoadSpinnerVisible(!value)
        // 指示箭头与加载牌互斥：准备后才指向当前出牌者
        pointerRoot?.let { setPointerVisible(it, value) }
        dealArmed = value
        dealStartMs = Long.MIN_VALUE
        for (i in dealVisibleLogged.indices) dealVisibleLogged[i] = -1
        // 新一局的换三张/定缺都还没发生，把上一帧状态对齐，避免误触发飞牌/标记动画
        swapWasCommitted = lastGame?.isSwapCommitted ?: false
        voidWasChosen = lastGame?.isVoidChosen ?: false
        for (i in handSignature.indices) handSignature[i] = null
        // 一次到位：削牌（syncWall）+ 重新居中（layoutWallSeats）；夹角由 LaunchedEffect(ready)
        // 里的 animateWallTilt 负责，两者都只写各自的分量，互不覆盖
        layoutWallSeats(lastGame)
    }

    /**
     * 按当前状态重摆四面牌墙的**水平位置**，让可见部分始终居中。
     *
     * - **未准备**：每家 27 张 → `shownStacks = 14` 摞（整副居中）
     * - **准备后**：按段长 `wallSizeOf(mode)[k]`（四川 13/14/14/14、广东 21/21/21/20）
     *   → `ceil(size/2)` 摞（13→7、21→11）
     *
     * 可见摞数变了就必须重算 x，否则从 27 张（14 摞）切到 14 张（7 摞）后牌墙会偏在一边。
     * **只写 position**（`setPosition`），不碰欧拉角 —— 牌墙 20° 夹角由 `applyWallTilt`
     * 写在 `wallRoots` 上，而这里动的是它的子实体，两者互不覆盖。
     */
    private fun layoutWallSeats(game: MahjongGame?) {
        if (!resourcesCreated) return
        val openingSeat = game?.openingSeat ?: 0
        val mode = game?.mode ?: GameMode.BLOOD_WAR
        // mode 也进 key：广东（段长 21/21/21/20）与四川（13/14/14/14）的居中基准不同，
        // 换玩法开新局时必须重摆
        val key = "${if (isReady) 1 else 0}:$openingSeat:${mode.name}"
        if (key == lastWallLayoutKey) return
        lastWallLayoutKey = key

        val order = (0 until 4).map { (openingSeat + it) % 4 }
        val sizes = Layout.wallSizeOf(mode)
        for (k in order.indices) {
            val seat = order[k]
            val size = if (isReady) sizes[k] else Layout.WALL_ENTITIES_BY_SEAT[seat]
            val shownStacks = (size + 1) / 2 // ceil(size/2)
            val row = wallTileEntities[seat] ?: continue
            for (i in row.indices) {
                val entity = row[i] ?: continue
                // 与建墙循环**共用同一套映射**（奇数段的孤张在段首 i=0）
                val (stack, layer) = Layout.stackAndLayer(i, size)
                val x = (stack - (shownStacks - 1) / 2f) * Layout.STEP
                val y = Layout.flatTileY + layer * Layout.TILE_D
                entity.components[TransformComponent::class.java]
                    ?.setPosition(Vector3(x, y, 0f))
            }
        }
    }

    /**
     * 换三张选中态：更新选中的**手牌下标**，并强制下次 `sync` 重建 0 号手牌。
     *
     * 选中的牌会**抬高 1/3 牌高**、**四条竖边加亮杆**，让玩家一眼看出哪三张要换出。
     *
     * **按下标而非牌型索引**：`Tile` 值相等，按 `tile.index` 会让两张同名牌一起亮。
     */
    fun setSwapSelection(indices: List<Int>) {
        val selected = indices.toSet()
        if (selected == swapSelected) return
        swapSelected = selected
        handSignature[0] = null
    }

    /**
     * 把两个 HUD 面板挂到锚点上（面板由 `SpatialView(attachments = ...)` 创建）。
     *
     * 必须在 `build()` 之后调用（此时锚点才存在）；挂完立刻强刷一次，拿到正确首屏文案。
     */
    fun attachPanels(info: Entity?, dock: Entity?) {
        info?.let {
            infoPanelEntity = it
            infoAnchor?.addChild(it)
        }
        dock?.let {
            dockPanelEntity = it
            dockAnchor?.addChild(it)
        }
        lastPanelRefreshMs = 0L
        refreshPanels(force = true)
    }

    /**
     * 面板刷新（占位）。
     *
     * 官方 Caution 说"改 content 不会自动刷新"，但本 SDK 的 `AttachmentPanelComponent.content`
     * 是 `View?`（没有 Compose 版 `content { }` 重置口）。因此改用**状态驱动**：
     * `InfoPanelContent` / `DockPanelContent` 内部读 `TableState.revision` 并自带 300ms 自刷新，
     * 视图会随 Compose 状态自动重组 —— 不需要在这里重置 content。
     *
     * 保留这个空实现只为让驱动循环的调用点无需改动。
     */
    @Suppress("UNUSED_PARAMETER")
    fun refreshPanels(force: Boolean = false) = Unit

    /** 拖拽没拖够时，让玩家手牌回到原始位置（强制下次 sync 重建）。 */
    fun resetPlayerHandLayout() {
        handSignature[0] = null
    }

    /** 场景销毁：先销毁实体树，再释放持久化的资源。 */
    fun destroy() {
        root?.destroy(recursively = true)
        root = null
        runCatching { sounds?.release() }
        sounds = null
        // 面板实体随 root 一起销毁，这里只丢引用（避免留下已销毁实体的句柄）
        infoPanelEntity = null
        dockPanelEntity = null
        infoAnchor = null
        dockAnchor = null
        pointerRoot = null
        // build() 可能中途失败，只在确实创建过资源后才释放
        if (!resourcesCreated) return
        resourcesCreated = false
        // 分帧构建被中途销毁：进度归零，避免下次 build() 被 advanceBuildStage 直接跳过
        buildStage = 0
        listOf(
            tableMesh, edgeMesh, trimXMesh, trimZMesh, legMesh, footMesh,
            flatTileMesh, standTileMesh, facePlateMesh, diceMesh, dicePipMesh,
            shellFlatMesh, shellStandMesh,
            feltTexture, woodTexture, backTexture,
            feltMaterial, edgeMaterial, brassMaterial, handBodyMaterial, tileRedMaterial,
            diceBodyMaterial, backMaterial,
            highlightEdgeMesh, highlightMaterial,
            pointerMesh, pointerMaterial,
            handTileShape, handTilePhysics,
        ).forEach { it.close() }
        faceMaterials.values.forEach { it.close() }
        faceMaterials.clear()
        faceTextures.forEach { it.close() }
        faceTextures.clear()
        pointerTexture?.close()
        pointerTexture = null
        dicePipMaterials.values.forEach { it.close() }
        dicePipMaterials.clear()
        dicePipTextures.forEach { it.close() }
        dicePipTextures.clear()
        // 定缺标记的网格与各花色材质
        voidMarkerMaterials.values.forEach { it.close() }
        voidMarkerMaterials.clear()
        voidMarkerMesh?.close()
        voidMarkerMesh = null
        loadSpinner = null
        diceRoot = null
    }

    // ---- 小工具 ----

    /**
     * 取（或按需创建）某牌型的牌面材质。
     *
     * 一张牌型 = 一张贴图 + 一个 UnlitMaterial，按牌型索引缓存（34 种牌型共 34 份，不是 120 份）。
     * 贴图与材质都要 `toGlobal()` 持久化，否则随实体一起被释放。
     */
    /**
     * 牌面材质：透明底花色叠在素色牌体正面上（白板无图形，返回 null）。
     *
     * 必须用 alpha 混合，否则贴图透明区会按 RGBA(0,0,0,0) 渲染成黑块，把整个牌面盖黑。
     */
    private fun faceMaterialFor(tile: Tile): UnlitMaterial? {
        if (tile.isHonor && tile.rank == 7) return null // 白板：传统制式就是空白牌面
        return faceMaterials.getOrPut(tile.index) {
            val texture = TextureResource(faceBitmap(assets, tile)).persisted()
            faceTextures += texture
            UnlitMaterial.create(BlendingMode.TRANSPARENT)
                .apply { setBaseColorTexture(texture) }
                .persisted()
        }
    }

    /** 牌面材质预热游标（按牌型索引 0..33 推进）。 */
    private var prewarmIndex = 0

    /**
     * 预热下一批牌面材质，返回是否还有剩余。
     *
     * 首次创建 `TextureResource` 在模拟器上约 50ms/张；若等到点「准备」后的首帧 `sync`
     * 才一次性建 30 张新牌型贴图，主线程会被卡住 1.5~2 秒（发牌动画起不来）。
     * 这里在加载阶段每帧建几张把卡顿摊平；即使没预热完就点了准备，也只是剩余几张现建。
     */
    fun prewarmNextFaceMaterials(batch: Int = 2): Boolean {
        if (!resourcesCreated) return false
        val types = Tile.allTypes()
        var done = 0
        while (prewarmIndex < types.size && done < batch) {
            faceMaterialFor(types[prewarmIndex++])
            done++
        }
        return prewarmIndex < types.size
    }

    /** 把实体摆到父局部空间的指定位置与偏航/俯仰角。 */
    private fun Entity.place(
        x: Float,
        y: Float,
        z: Float,
        yawDeg: Float = 0f,
        pitchDeg: Float = 0f,
    ): Entity {
        val transform = components[TransformComponent::class.java]
            ?: error("实体缺少 TransformComponent")
        transform.setPosition(Vector3(x, y, z))
        if (yawDeg != 0f || pitchDeg != 0f) {
            transform.setEulerAngles(EulerAngles(pitchDeg, yawDeg, 0f))
        }
        return this
    }

    private fun <T : Resource> T.persisted(): T {
        toGlobal()
        return this
    }
}

/**
 * 指示箭头贴图：透明底 + 实心 `=>`（尾部在画布底边、箭尖在顶部）。
 *
 * 平面平贴桌面时贴图"上"朝外，所以画布 y 轴（向下）的底边正好落在桌面圆心；
 * 箭头占满画布上半部分，杆略窄、三角头宽，远看是一根清晰的实心箭头。
 */
private fun pointerBitmap(): Bitmap {
    val width = 200
    val height = 240
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.rgb(255, 96, 12)
    }
    // 杆：从底部（桌面圆心）往上，与三角头重叠一段，避免接缝
    canvas.drawRoundRect(
        RectF(width / 2f - 17f, 86f, width / 2f + 17f, height.toFloat()),
        10f, 10f, paint,
    )
    // 实心三角箭尖
    val head = Path().apply {
        moveTo(width / 2f, 6f)
        lineTo(width / 2f + 76f, 104f)
        lineTo(width / 2f - 76f, 104f)
        close()
    }
    canvas.drawPath(head, paint)
    return bitmap
}

/** 骰子点数贴图：透明底 + 黑色圆点，叠在象牙白骰体顶面（透明区不能是纯黑，必须 alpha=0）。 */
private fun dicePipBitmap(value: Int): Bitmap {
    val size = 128
    val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.rgb(32, 30, 28)
    }
    val radius = size * 0.085f
    val near = 0.28f
    val mid = 0.5f
    val far = 0.72f
    val points = when (value) {
        1 -> listOf(mid to mid)
        2 -> listOf(near to near, far to far)
        3 -> listOf(near to near, mid to mid, far to far)
        4 -> listOf(near to near, far to near, near to far, far to far)
        5 -> listOf(near to near, far to near, mid to mid, near to far, far to far)
        6 -> listOf(near to near, far to near, near to mid, far to mid, near to far, far to far)
        else -> error("骰子点数必须在 1..6：$value")
    }
    for ((u, v) in points) canvas.drawCircle(u * size, v * size, radius, paint)
    return bitmap
}

/** 木质纹理：横向深浅纹路叠加确定性细噪声，只需一张 512×512 共享贴图。 */

private fun woodBitmap(): Bitmap {
    val width = 512
    val height = 512
    val pixels = IntArray(width * height)
    for (y in 0 until height) {
        for (x in 0 until width) {
            val slowGrain = sin(y.toDouble() * 0.045 + sin(x.toDouble() * 0.012) * 1.8)
            val fineGrain = sin(y.toDouble() * 0.22 + x.toDouble() * 0.008)
            val noise = (((x * 31 + y * 17) xor (x * 13 - y * 7)) and 7) - 3
            val shade = (slowGrain * 12 + fineGrain * 3).toInt() + noise
            pixels[y * width + x] = android.graphics.Color.rgb(
                (112 + shade).coerceIn(0, 255),
                (72 + shade * 3 / 4).coerceIn(0, 255),
                (42 + shade / 2).coerceIn(0, 255),
            )
        }
    }
    return Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply {
        setPixels(pixels, 0, width, 0, 0, width, height)
    }
}

/** 毛毡纹理：柔和中心色差与细密织纹，避免桌面成为一块纯绿色平板。 */
private fun feltBitmap(): Bitmap {
    val width = 512
    val height = 512
    val pixels = IntArray(width * height)
    for (y in 0 until height) {
        for (x in 0 until width) {
            val nx = (x - width / 2f) / (width / 2f)
            val ny = (y - height / 2f) / (height / 2f)
            val edgeShade = ((nx * nx + ny * ny) * 4).toInt()
            val noise = (((x * 13 + y * 29) xor (x * 7 - y * 11)) and 7) - 3
            val weave = if ((x + y) % 4 == 0) 1 else 0
            val light = noise + weave - edgeShade
            pixels[y * width + x] = android.graphics.Color.rgb(
                (27 + light / 2).coerceIn(0, 255),
                (113 + light * 2).coerceIn(0, 255),
                (61 + light).coerceIn(0, 255),
            )
        }
    }
    return Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply {
        setPixels(pixels, 0, width, 0, 0, width, height)
    }
}

/** 中文数字（牌面用）。 */
private val CN_DIGITS = listOf("一", "二", "三", "四", "五", "六", "七", "八", "九")

/**
 * 把贴片四周削成圆角（圆角半径按牌体 [Layout.TILE_CORNER] 换算到贴图像素）。
 *
 * 牌体是圆角立方体，贴片是矩形平面；不削圆角的话图案的四个直角会探出牌体棱角之外，
 * 看起来像"另外浮了一层 2D 图"。削圆后图案边界与牌体平面区完全贴合，像是直接印在牌背/牌面上。
 */
private fun roundedTileDecal(bitmap: Bitmap): Bitmap {
    val target = if (bitmap.isMutable) {
        bitmap
    } else {
        requireNotNull(bitmap.copy(Bitmap.Config.ARGB_8888, true)) { "牌面贴图无法转为可变位图" }
    }
    val radiusPx = target.width / Layout.PLATE_W * Layout.TILE_CORNER * Layout.PLATE_MASK_RATIO
    val canvas = Canvas(target)
    val paint = Paint().apply {
        isAntiAlias = true
        xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
    }
    canvas.drawRoundRect(
        RectF(0f, 0f, target.width.toFloat(), target.height.toFloat()),
        radiusPx,
        radiusPx,
        paint,
    )
    if (target !== bitmap) bitmap.recycle()
    return target
}

/**
 * 从 mahjong_graphic 的默认风格竖版素材加载牌面。
 * 原图 272×389；[Layout.PLATE_W] / [Layout.PLATE_H] 使用相同比例。
 */
/**
 * 读取牌面素材（透明背景的纯花色图）。
 *
 * 素材来自 lietxia/mahjong_graphic 的 SVG（透明背景）目录，已光栅化为 448×627：
 * 万/筒/条为 `wan1..9`、`tong1..9`、`tiao1..9`，字牌为 east/south/west/north/red(中)/green(发)。
 * 白板在原素材中本就是空白面，故不提供图形文件。
 */
private fun faceBitmap(assets: AssetManager, tile: Tile): Bitmap {
    val fileName = when (tile.suit) {
        Suit.WAN -> "wan${tile.rank}"
        Suit.TONG -> "tong${tile.rank}"
        Suit.TIAO -> "tiao${tile.rank}"
        Suit.HONOR -> when (tile.rank) {
            1 -> "east"
            2 -> "south"
            3 -> "west"
            4 -> "north"
            5 -> "red"
            6 -> "green"
            else -> error("白板没有牌面图形")
        }
    }
    val decoded = assets.open("faces/$fileName.png").use { stream ->
        requireNotNull(BitmapFactory.decodeStream(stream)) { "无法解码牌面素材 $fileName" }
    }
    // 素材是 448×627，牌面在 19×27mm 的牌上远不需要这么高分辨率；
    // 缩到 160×224（5:7）再交给 TextureResource，贴图创建耗时约降一个数量级
    if (decoded.width == 160 && decoded.height == 224) {
        val copy = roundedTileDecal(decoded)
        return copy
    }
    val scaled = Bitmap.createScaledBitmap(decoded, 160, 224, true)
    decoded.recycle()
    return roundedTileDecal(scaled)
}

/**
 * 牌背贴图：把 `assets/xmas_tree_cutout.png`（透明背景的圣诞树）铺在 #941315 底色上，牌背尺寸 160×224（5:7，与牌面同比例）。
 *
 * 原素材是 1080×1918 的竖图，直接贴到 5:7 的牌背平面上会被拉伸；
 * 这里先按 1/4 采样解码（270×479，解码快、够用），再等比缩放**完整居中**绘制，
 * 两侧留出的空白就是要求的背景色 #941315。
 */
private fun tileBackBitmap(assets: AssetManager): Bitmap {
    val width = 160
    val height = 224
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    canvas.drawColor(0xFF941315.toInt())
    val options = BitmapFactory.Options().apply { inSampleSize = 4 }
    val tree = assets.open("xmas_tree_cutout.png").use { stream ->
        requireNotNull(BitmapFactory.decodeStream(stream, null, options)) {
            "无法解码牌背素材 xmas_tree_cutout.png"
        }
    }
    val scale = minOf(width.toFloat() / tree.width, height.toFloat() / tree.height)
    val drawW = tree.width * scale
    val drawH = tree.height * scale
    val left = (width - drawW) / 2f
    val top = (height - drawH) / 2f
    val paint = Paint().apply { isFilterBitmap = true }
    canvas.drawBitmap(tree, null, RectF(left, top, left + drawW, top + drawH), paint)
    tree.recycle()
    // 削圆角后四角透明：牌背贴片边界与牌体圆角完全重合，看起来是牌体自身的一面
    return roundedTileDecal(bitmap)
}

/** 万子：黑色中文数字 + 红色"万"。 */
private fun drawWan(
    canvas: Canvas, paint: Paint, rank: Int, width: Int, height: Int, ink: Int, red: Int,
) {
    paint.color = ink
    paint.textSize = 80f
    canvas.drawText(CN_DIGITS[rank - 1], width / 2f, 96f, paint)

    paint.color = red
    paint.textSize = 84f
    canvas.drawText("万", width / 2f, 194f, paint)
}

/** 字牌：单个大字；白板画蓝色边框（传统白板无字）。 */
private fun drawHonor(
    canvas: Canvas, paint: Paint, rank: Int, width: Int, height: Int,
    ivory: Int, ink: Int, red: Int, green: Int, blue: Int,
) {
    if (rank == 7) {
        // 白板：蓝框
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 12f
            color = blue
        }
        val inset = 34f
        canvas.drawRoundRect(
            RectF(inset, inset + 14f, width - inset, height - inset - 14f),
            18f, 18f, stroke,
        )
        return
    }
    val (label, color) = when (rank) {
        1 -> "东" to ink
        2 -> "南" to ink
        3 -> "西" to ink
        4 -> "北" to ink
        5 -> "中" to red
        else -> "发" to green
    }
    paint.color = color
    paint.textSize = 118f
    canvas.drawText(label, width / 2f, height / 2f + 42f, paint)
}

/** 筒子：按传统点位排布的圆圈（外圈花色色 + 内圈象牙白）。 */
private fun drawDots(
    canvas: Canvas, rank: Int, width: Int, height: Int, ivory: Int, blue: Int, red: Int,
) {
    val layout = DOT_LAYOUT[rank] ?: return
    val radius = if (rank == 1) width * 0.28f else width * 0.115f
    val outer = Paint(Paint.ANTI_ALIAS_FLAG)
    val inner = Paint(Paint.ANTI_ALIAS_FLAG)
    for ((u, v) in layout) {
        val x = u * width
        val y = v * height
        outer.color = if (rank == 1) red else blue
        canvas.drawCircle(x, y, radius, outer)
        inner.color = ivory
        canvas.drawCircle(x, y, radius * 0.52f, inner)
        if (rank == 1) {
            outer.color = blue
            canvas.drawCircle(x, y, radius * 0.26f, outer)
        }
    }
}

/** 条子：按同样点位排布的绿色竹节（圆角竖条 + 中间象牙节）。 */
private fun drawBamboo(
    canvas: Canvas, rank: Int, width: Int, height: Int, green: Int, ivory: Int,
) {
    val layout = DOT_LAYOUT[rank] ?: return
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    val node = Paint(Paint.ANTI_ALIAS_FLAG)
    val stickW = width * 0.085f
    val stickH = if (rank == 1) height * 0.30f else height * 0.165f
    for ((u, v) in layout) {
        val x = u * width
        val y = v * height
        paint.color = green
        canvas.drawRoundRect(
            RectF(x - stickW / 2, y - stickH / 2, x + stickW / 2, y + stickH / 2),
            stickW / 2, stickW / 2, paint,
        )
        node.color = ivory
        canvas.drawCircle(x, y, stickW * 0.3f, node)
    }
}

/** 筒/条的点位排布（u,v ∈ 0..1，对应贴图宽高比例）。 */
private val DOT_LAYOUT: Map<Int, List<Pair<Float, Float>>> = mapOf(
    1 to listOf(0.5f to 0.5f),
    2 to listOf(0.5f to 0.28f, 0.5f to 0.72f),
    3 to listOf(0.26f to 0.24f, 0.5f to 0.5f, 0.74f to 0.76f),
    4 to listOf(0.32f to 0.3f, 0.68f to 0.3f, 0.32f to 0.7f, 0.68f to 0.7f),
    5 to listOf(0.3f to 0.26f, 0.7f to 0.26f, 0.5f to 0.5f, 0.3f to 0.74f, 0.7f to 0.74f),
    6 to listOf(0.32f to 0.2f, 0.68f to 0.2f, 0.32f to 0.5f, 0.68f to 0.5f, 0.32f to 0.8f, 0.68f to 0.8f),
    7 to listOf(0.5f to 0.16f, 0.28f to 0.46f, 0.5f to 0.46f, 0.72f to 0.46f, 0.28f to 0.8f, 0.5f to 0.8f, 0.72f to 0.8f),
    8 to listOf(0.32f to 0.14f, 0.68f to 0.14f, 0.32f to 0.38f, 0.68f to 0.38f, 0.32f to 0.62f, 0.68f to 0.62f, 0.32f to 0.86f, 0.68f to 0.86f),
    9 to listOf(0.24f to 0.2f, 0.5f to 0.2f, 0.76f to 0.2f, 0.24f to 0.5f, 0.5f to 0.5f, 0.76f to 0.5f, 0.24f to 0.8f, 0.5f to 0.8f, 0.76f to 0.8f),
)
