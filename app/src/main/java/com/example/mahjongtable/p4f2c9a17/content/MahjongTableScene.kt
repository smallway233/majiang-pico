package com.example.mahjongtable.p4f2c9a17.content

import android.content.Context
import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.os.SystemClock
import android.util.Log
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import com.example.mahjongtable.p4f2c9a17.game.ai.BasicAi
import com.example.mahjongtable.p4f2c9a17.game.engine.MahjongGame
import com.example.mahjongtable.p4f2c9a17.game.engine.Phase
import com.example.mahjongtable.p4f2c9a17.game.model.Suit
import com.example.mahjongtable.p4f2c9a17.game.model.Tile
import com.pico.spatial.core.ecs.animation.AnimationBindTarget
import com.pico.spatial.core.ecs.animation.EaseType
import com.pico.spatial.core.ecs.animation.TweenAnimation
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.CollisionComponent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.InteractableComponent
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.ViewCoordinateSpace
import com.pico.spatial.core.ecs.resource.AnimationResource
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.PhysicsMaterialResource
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
import kotlin.math.hypot

private const val TAG = "MahjongScene"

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
) {
    val scene = remember { MahjongSceneState() }
    val context = LocalContext.current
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
                        name.startsWith("hand0-") || name.startsWith("face0-")
                    },
                ) { value ->
                    val target = value.targetEntity ?: return@detectSpatialTapGesture
                    Log.i(TAG, "tap target=${target.getName()}")
                    if (scene.onPlayerTileTapped(game, target)) onStateChanged()
                }
            }
            // 捏住手牌拖动 → 出牌：拖够 5cm 才算出牌，否则让牌自动回位
            // （手势必须各自独占一个 pointerInput，SDK 内部互斥）
            .pointerInput(Unit) {
                var distance = 0f
                var target: Entity? = null
                detectSpatialDragGesture(
                    context = context,
                    targetedToEntity = TargetEntity.any { it.getName().startsWith("hand0-") },
                    onDragStart = { _, _ ->
                        distance = 0f
                        target = null
                    },
                    // onDragStart 是双参数 (Offset3D, SpatialDragValue)；onDragEnd 只有 SpatialDragValue
                    onDragEnd = { dragValue ->
                        val t = dragValue.targetEntity ?: target
                        target = null
                        if (t != null && distance >= 0.05f) {
                            if (scene.onPlayerTileTapped(game, t)) onStateChanged()
                        } else {
                            scene.resetPlayerHandLayout()
                        }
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
                    distance += hypot(dx, dy)
                    // 0 号座位 yaw=0，局部坐标与世界一致；屏幕 Y 向下为正，故取反
                    t.components[TransformComponent::class.java]?.let { tr ->
                        val p = tr.position
                        tr.setPosition(Vector3(p.x + dx, p.y - dy, p.z))
                    }
                }
            },
        initial = { content, _ -> scene.build(content, game, context) },
        update = { content, _ ->
            scene.fitIfNeeded(content)
            Unit // update 的返回类型是 Unit?，测量结果只写日志
        },
    )

    // 牌墙倾角：未准备时平行桌沿（0°），准备后与桌沿成 20° 夹角
    LaunchedEffect(ready) {
        scene.animateWallTilt(if (ready) Layout.WALL_TILT_READY else 0f)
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
                if (scene.isWaitingForPlayer(game)) {
                    scene.sync(game)
                    delay(120)
                    // 等待期间也节流通知（约每 1.2s 一次），避免状态文案停留在旧值
                    waitTicks++
                    if (waitTicks % 10 == 0) onStateChanged()
                } else {
                    waitTicks = 0
                    scene.stepGame(game)
                    scene.sync(game)
                    delay(STEP_MS)
                    // 只在状态真正推进后通知 HUD 重组；等待期间不通知，避免每 120ms 空转
                    onStateChanged()
                }
            }
            scene.sync(game) // 终局状态（胡牌/流局）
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

    /** 牌面：单面平面（零厚度、背面剔除），贴在牌体正面 0.5mm 处。用盒体会产生侧棱，侧棱上是被挤压的贴图。 */
    const val PLATE_W = 0.0192f
    const val PLATE_H = 0.0269f     // 与素材 448×627 同比例（5:7），避免牌面被拉伸
    const val PLATE_Z = TILE_D / 2f + 0.0005f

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
     * 每家牌墙 21 张 = 84 张，正好等于发完牌后 `MahjongGame.wall` 的剩余量，
     * 所以"牌墙随摸牌变短"可以一一对应地隐藏实体。
     */
    const val WALL_COUNT = 21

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

    /** 手牌与牌墙牌体共用的素色材质（花色由正面的牌面片承担；牌墙只露素色背面）。 */
    private lateinit var handBodyMaterial: UnlitMaterial

    /** 牌背贴图与材质：所有牌型共用一张圣诞卡素材（见 assets/tile_back.png）。 */
    private lateinit var backTexture: TextureResource
    private lateinit var backMaterial: UnlitMaterial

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
    private val wallTileEntities = Array(4) { arrayOfNulls<Entity>(Layout.WALL_COUNT) }

    /** 骰子容器（桌面中心，开局掷出的两枚骰子留在里面）。 */
    private var diceRoot: Entity? = null

    /** 牌墙当前倾角（度）：0 = 平行桌沿，未准备态；30 = 准备态。 */
    private var wallTiltDeg = 0f

    /** 上次同步时的签名，避免每帧重建实体。 */
    private var handSignature = arrayOfNulls<List<Int>>(4)
    private var riverSignature = arrayOfNulls<List<Int>>(4)
    private var meldSignature = arrayOfNulls<List<List<Int>>>(4)

    /** 玩家手牌实体 → 牌型（点选出牌时用实体 UUID 反查）。 */
    private val tileByEntity = mutableMapOf<Long, Tile>()

    /** 等待玩家鸣牌的起始时间（超时自动"过"，避免牌局卡死）。 */
    private var claimWaitStartMs = 0L

    /** 本次 CLAIM 阶段是否已打过日志（避免每 120ms 刷屏）。 */
    private var claimLogged = false

    /** 玩家出牌等待是否已打过日志。 */
    private var discardLogged = false

    /** 一次性构建整个场景。 */
    fun build(content: SpatialViewContent, game: MahjongGame, context: Context) {
        if (root != null) return // 幂等：重组或重复调用不重复建场景
        assets = context.assets

        // 音效：运行时合成 WAV 并从 file:// 加载（项目无随包音频素材）
        sounds = runCatching { Sounds(context) }.getOrNull()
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
        flatTileMesh = MeshResource.createBox(
            Vector3(Layout.TILE_W, Layout.TILE_D, Layout.TILE_H),
            cornerRadius = 0.0035f,
        ).persisted()
        standTileMesh = MeshResource.createBox(
            Vector3(Layout.TILE_W, Layout.TILE_H, Layout.TILE_D),
            cornerRadius = 0.0035f,
        ).persisted()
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
        backMaterial = UnlitMaterial.create().apply { setBaseColorTexture(backTexture) }.persisted()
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

        // 3. 牌桌：木框、毛毡、金属包边与桌脚共享少量网格和材质
        buildTable(sceneRoot)

        // 4. 三个动态区域的 root：位置=座位偏移、偏航=座位朝向，子实体只用局部坐标
        for (seat in 0 until 4) {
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
            for (i in 0 until Layout.WALL_COUNT) {
                val x = (i - (Layout.WALL_COUNT - 1) / 2f) * Layout.STEP
                val entity = ModelEntity(flatTileMesh, handBodyMaterial)
                    .place(x, Layout.flatTileY, 0f)
                    .also { it.setName("wall$seat-$i") }
                // 牌墙的牌是扣着的，朝上那一面就是牌背，贴牌背素材
                entity.addChild(
                    ModelEntity(facePlateMesh, backMaterial)
                        .place(0f, Layout.TILE_D / 2f + 0.0005f, 0f, pitchDeg = -90f)
                        .also { it.setName("wallBack$seat-$i") }
                )
                wallRoot.addChild(entity)
                wallTileEntities[seat][i] = entity
            }
        }

        // 5. 骰子容器：桌面中心的空位（四家牌河还没铺到这里）
        diceRoot = Entity().also { it.setName("diceRoot") }.place(0f, 0f, 0f)
        sceneRoot.addChild(diceRoot!!)

        // 6. 手牌 / 牌河完全由对局状态驱动
        sync(game)

        // 7. 场景已挂载；实际缩放放到 fitIfNeeded() 里按实测边界做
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
        if (!resourcesCreated) return "no-resources"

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
                val tile = BasicAi.chooseDiscard(game.handOf(game.current), game.melds[game.current])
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
     * 是否正在等待玩家操作（点手牌出牌 / 选择吃碰杠胡或过）。
     *
     * 玩家出牌不设超时（回合制游戏由玩家掌控节奏）；
     * 鸣牌等待 12 秒后自动"过"，防止玩家离开时牌局永久卡住。
     */
    fun isWaitingForPlayer(game: MahjongGame): Boolean {
        val waiting = when {
            game.phase == Phase.DISCARD && game.current == 0 -> true
            game.phase == Phase.CLAIM && game.claimsFor(0).isNotEmpty() -> true
            else -> false
        }
        if (!waiting) {
            claimWaitStartMs = 0L
            return false
        }
        if (game.phase == Phase.CLAIM) {
            val claims = game.claimsFor(0)
            if (!claimLogged) {
                claimLogged = true
                Log.i(TAG, "CLAIM phase, player(0) claims=${claims.map { it::class.simpleName }}")
            }
            if (claims.isEmpty()) return false // 玩家没有可鸣的牌 → 交给 AI/过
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
            game.phase == Phase.DISCARD && game.current == 0 -> {
                if (!discardLogged) {
                    discardLogged = true
                    Log.i(TAG, "waiting for player discard, hand=${game.handOf(0).size}")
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
     * 玩家点了自己的手牌 → 出牌。
     *
     * @return 是否成功出牌（非自己的回合、或点到别人的牌时返回 false）
     */
    fun onPlayerTileTapped(game: MahjongGame, entity: Entity): Boolean {
        if (game.phase != Phase.DISCARD || game.current != 0) {
            Log.i(TAG, "tap ignored: not player's turn (phase=${game.phase} cur=${game.current})")
            return false
        }
        val tile = playerTileFor(entity, game)
        if (tile == null) {
            Log.i(TAG, "tap miss: ${entity.getName()} 既不在反查表也不在手牌名里")
            return false
        }
        val ok = game.discard(tile)
        if (ok) {
            Log.i(TAG, "player discarded ${tile.displayName}")
            playSound(SoundKind.DISCARD)
        }
        return ok
    }

    /**
     * 射线打到的实体 → 玩家的哪张手牌。
     *
     * 先按 UUID 查反查表；查不到再按实体名兜底解析序号。
     * 兜底是必要的：射线最先打到的是凸出牌体 0.5mm 的**牌面片**（子实体，名字以 `face0-` 开头），
     * 以及手牌重建后残留的旧 UUID —— 只认牌体 UUID 时，点牌面就会"点了没反应"。
     */
    private fun playerTileFor(entity: Entity, game: MahjongGame): Tile? {
        tileByEntity[entity.getUUID()]?.let { return it }
        val name = entity.getName()
        if (!name.startsWith("hand0-") && !name.startsWith("face0-")) return null
        val index = name.substringAfter('-').substringBefore(':').toIntOrNull() ?: return null
        return game.handOf(0).getOrNull(index)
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
        syncWall(game)
        for (seat in 0 until 4) {
            syncHand(seat, game)
            syncRiver(seat, game)
            syncMelds(seat, game)
        }
    }

    private fun syncWall(game: MahjongGame) {
        val total = game.wall.size
        val perSide = total / 4
        val extra = total % 4
        for (seat in 0 until 4) {
            val visible = perSide + if (seat < extra) 1 else 0
            for (i in 0 until Layout.WALL_COUNT) {
                val entity = wallTileEntities[seat][i] ?: continue
                val model = entity.components[ModelComponent::class.java] ?: continue
                val shouldShow = i < visible
                if (model.isVisible != shouldShow) model.isVisible = shouldShow
            }
        }
    }

    private fun syncHand(seat: Int, game: MahjongGame) {
        val root = handRoots[seat] ?: return
        val hand = game.handOf(seat)
        val signature = hand.map { it.index }
        if (signature == handSignature[seat]) return
        handSignature[seat] = signature
        root.destroyChildren()
        if (seat == 0) tileByEntity.clear() // 玩家手牌实体已销毁，反查表必须同步失效
        // 刚摸的牌固定在最右侧，与前面已整理的手牌空出半张牌的距离
        val drawnAtEnd = seat == game.current && game.phase == Phase.DISCARD &&
            hand.isNotEmpty() && hand.last() == game.drawnTile
        for (i in hand.indices) {
            val x = handTileX(i, hand.size, drawnAtEnd)
            root.addChild(makeHandTile(seat, i, hand[i], x))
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
        val body = ModelEntity(standTileMesh, handBodyMaterial)
            .place(x, Layout.standTileY, 0f)
            .also { it.setName("hand$seat-$index:${tile.displayName}") }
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

        if (seat == 0) {
            // 交互的两个前提缺一不可：碰撞体（几何边界）+ 可交互组件（交互开关）。
            // 碰撞盒比牌体厚 2mm，好让凸出牌面 0.5mm 的牌面片也在可点范围内。
            body.components.set(
                CollisionComponent(
                    collisionShape = listOf(handTileShape),
                    physicsMaterial = handTilePhysics,
                )
            )
            body.components.set(InteractableComponent())
            // 牌面片凸出牌体 0.5mm，射线最先打到的其实是**牌面**而不是牌体；
            // 两个实体都要登记，否则点牌面会查不到牌型，表现为"点了没反应"。
            tileByEntity[body.getUUID()] = tile
            face?.let { tileByEntity[it.getUUID()] = tile }
        }
        return body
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
        meldSignature[seat] = signature
        root.destroyChildren()

        val total = melds.sumOf { it.tiles.size }
        val gaps = (melds.size - 1).coerceAtLeast(0)
        val slots = total + gaps
        var slot = 0
        for (meld in melds) {
            for (tile in meld.tiles) {
                val x = (slot - (slots - 1) / 2f) * Layout.STEP
                root.addChild(
                    makeFlatFacedTile("meld$seat-$slot:${tile.displayName}", tile, x, 0f)
                )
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

    /** 平放的牌 + 朝上的牌面（牌面平面绕 X 轴 -90°，法线朝 +Y），并做入场缩放动画。 */
    private fun makeFlatFacedTile(name: String, tile: Tile, x: Float, z: Float): Entity {
        val body = ModelEntity(flatTileMesh, handBodyMaterial)
            .place(x, Layout.flatTileY, z)
            .also { it.setName(name) }
        faceMaterialFor(tile)?.let { material ->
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

    /** 销毁全部子实体（只 detach 不够，会留下孤儿与资源引用）。 */
    private fun Entity.destroyChildren() {
        getChildren().forEach { it.destroy() }
    }

    /**
     * 播放音效。失败静默忽略 —— 音效缺失绝不能影响牌局。
     */
    private fun playSound(kind: SoundKind) {
        val res = sounds?.resource(kind) ?: return
        val target = fittedRoot ?: return
        runCatching { target.playAudio(res) }
    }

    /** 一局结束：有人胡牌时放胜利音效。 */
    fun onRoundFinished(game: MahjongGame) {
        if (game.winner != null) playSound(SoundKind.WIN)
    }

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
        // build() 可能中途失败，只在确实创建过资源后才释放
        if (!resourcesCreated) return
        resourcesCreated = false
        listOf(
            tableMesh, edgeMesh, trimXMesh, trimZMesh, legMesh, footMesh,
            flatTileMesh, standTileMesh, facePlateMesh, diceMesh, dicePipMesh,
            feltTexture, woodTexture, backTexture,
            feltMaterial, edgeMaterial, brassMaterial, handBodyMaterial, diceBodyMaterial, backMaterial,
            handTileShape, handTilePhysics,
        ).forEach { it.close() }
        faceMaterials.values.forEach { it.close() }
        faceMaterials.clear()
        faceTextures.forEach { it.close() }
        faceTextures.clear()
        dicePipMaterials.values.forEach { it.close() }
        dicePipMaterials.clear()
        dicePipTextures.forEach { it.close() }
        dicePipTextures.clear()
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
    return assets.open("faces/$fileName.png").use { stream ->
        requireNotNull(BitmapFactory.decodeStream(stream)) { "无法解码牌面素材 $fileName" }
    }
}

/** 牌背贴图：assets/tile_back.png（用户提供的圣诞卡素材），所有牌型共用一张。 */
private fun tileBackBitmap(assets: AssetManager): Bitmap =
    assets.open("tile_back.png").use { stream ->
        requireNotNull(BitmapFactory.decodeStream(stream)) { "无法解码牌背素材 tile_back.png" }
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
