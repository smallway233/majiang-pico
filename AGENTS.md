<!-- pico-cli:plugin-context:pico-spatial-agentic-tools:start -->
## Plugin Context

### Spatial Accessibility Runtime Fast Path

For gameplay or a business goal, load the `spatial-accessibility` Skill directly.
Reject requests requiring real-time reactions before code, device queries or dispatch.
Unknown scenes fail closed. A supplied source-proven static initial state uses one goal
call without an extra setup query; cosmetic NPC movement alone does not reject the task.

For a clear single action, when project instructions already declare the CLI entry, device,
package, target and action arguments, use this fast path:
- execute exactly one declared `interact act` command, one `interact route` command for a
  Contract-declared cross-surface target, or one `interact batch` command for multiple
  ordered actions;
- do not read additional plugin context, invoke a Skill, inspect source, query first, call
  `--help`, or repeat a performed mutation;
- use `--action <string-key>` and `--arguments '<json-object>'`; never use `--args`,
  `--key`, or put JSON after `--action`;
- append `--refresh never --compact --format json` for local transform actions;
- return dispatch results separately from application goal completion; `performed` is not
  completion evidence.

Exact single-action shape:

```bash
pico-cli interact act --device <serial> --package <package> \
  --semantic-id <semantic-id> --action <string-key> \
  --arguments '<json-object>' --refresh never --compact --format json
```

Exact cross-surface shape:

```bash
pico-cli interact route --device <serial> --project <app-project> \
  --component <contract-id> --action <string-key> \
  --arguments '<json-object>' --compact --format json
```

For development, authoring, audit, unknown targets or arguments, ambiguity, or runtime failure, read `./PICO-SPATIAL-AGENTIC-TOOLS.AGENTS.md` for the full PICO Spatial plugin guidance.
<!-- pico-cli:plugin-context:pico-spatial-agentic-tools:end -->

<!-- pico-cli:spatial-onboarding:start -->
## Spatial Onboarding — MahjongTable（麻将游戏 · PICO Spatial）

### 这个项目当前做什么

单机麻将游戏（玩家 + 3 个 AI 对手）的 PICO Spatial SDK 应用，目前处于**规则引擎已就绪、3D 桌面未开始**的阶段：

- ✅ 由 `pico-cli project create --sdk-type spatial --template volumetric` 生成，能编译、能出包
- ✅ `game/` 规则引擎（纯 Kotlin，41 个 JVM 单测全绿）：发牌、摸打、吃/碰/明杠/暗杠、点炮与自摸胡牌、
  七对、听牌判定、流局，以及保守型 `BasicAi`（只在鸣完能听牌时才鸣，胡必胡）
- ✅ M2 第一版 3D 牌桌场景（`MahjongTableScene.kt`）：桌沿 + 毛毡桌面 + 四家牌墙（68 张）+ 四家手牌（52 张），
  共 177 个实体，**已在模拟器首启验证通过**（绿色桌面、四家排布可见）
- ✅ **牌面绘制**：手牌牌体素色，正面挂一块零厚度单面平面承载贴图；贴图由 `faceBitmap()` 用 Android Canvas 现画
  （34 种牌型各一张 160×224 贴图，按牌型索引缓存材质），牌墙只露牌背
- ✅ **规则联动**（`MahjongTableScene`）：`LaunchedEffect` 驱动 `BasicAi` 自动摸打（每步 500ms），
  每步后 `sync(game)` 把状态推到 3D —— 牌墙按剩余牌数隐藏实体（84 = 4×21）、牌河按出牌追加、
  手牌按牌型签名重建；一局结束 4 秒后自动重开。**已用 scene-inspector 与肉眼双重验证**
- ✅ **玩家接管**：0 号座位由玩家点选（`detectSpatialTapGesture` + `TargetEntity`）出牌；
  手牌挂 `CollisionComponent`（包围盒比牌体厚 2mm 以覆盖牌面片）+ `InteractableComponent`；
  轮到玩家时驱动循环停下等待，鸣牌 12s 无操作自动"过"
- ✅ **首页**（`HomeScreen.kt`）：进应用先看首页，点「**AI 对战**」才进牌局；「**多人对战**」
  `enabled = false` 置灰暂不做；内容装在**圆角卡片**里（`RoundedCornerShape(28.dp)` + `fillPrimary`）
- ✅ **SpatialUI HUD**（`MahjongHud.kt`）：状态、牌墙剩余、听牌提示、终局结算，
  以及**吃/碰/杠/胡/过**按钮与自摸"胡"按钮；字号走 `PicoTheme.typography.headlineLarge/titleLarge`；
  文字底衬是**药丸**（`RoundedCornerShape(50%)` + `fillPrimary`），**只包住文字**、不铺整窗
- ✅ **手势拖拽出牌**：`detectSpatialDragGesture`（独立 `pointerInput`），捏住手牌拖 ≥5cm 出牌，
  不够则 `resetPlayerHandLayout()` 回位；位移用 `LocalPhysicalLengthConverter.dpToLength(..., Meters)` 换算
- ✅ **动画与音效**（`Sounds.kt`）：牌河/副露新牌 0.18s 缩放入场（`TweenAnimation` + `bindScale`）；
  出牌/鸣牌/胡牌三种音效由代码合成 WAV 写入 `cacheDir` 后 `AudioResource.load(file://)` 加载
- ✅ **牌面精细化**：筒=传统点位圆圈、条=绿色竹节、万=黑数字+红"万"、白板=蓝框；
  牌墙改用**深绿菱形牌背**贴图（`backBitmap()`）
- ⬜ 性能与交付、Spatial Editor 制景、真机验证 —— 尚未开始

`DefaultWindowContainer` + `PicoTheme` 里现在是 `HomeVolume()` → `MahjongTableScene(game)`。

### 为什么选这个结构和实现路径

- **模板 `volumetric`（体积容器）**：麻将是「3D 牌桌 + 少量 2D HUD」，体积容器最贴合；
  需要手部抓牌的物理接触/环境感知摆放时，按模板 playbook 的既定路径 `VolumetricWindowContainer → FullStage`
  迁移到 `stage`（房间尺度），不要在早期就上 FullStage。
- **渲染/逻辑走 `SpatialView + ECS`（不是 `SpatialModelView`）**：牌要翻转、移动、缩放、被选中，
  AI 要驱动实体行为，属于 playbook「需要实体行为/交互/物理」的分支。
- **规则引擎独立成纯 Kotlin 模块**：发牌、吃/碰/杠/胡判定、听牌提示与 UI 完全解耦，可单元测试。
  这是本项目最值钱、也最容易出错的部分。
- **包名** `com.example.mahjongtable.p4f2c9a17` 是 agent 派生的**临时演示身份**。
  正式发布前必须定死包名；换包名会断升级链、丢 app-local 存档，并可能波及 deep link、
  provider authority 等以包名为键的集成。

### 关键文件与职责

| 路径 | 职责 |
| --- | --- |
| `app/src/main/java/.../Main.kt` | 入口 `mainApp(scope)`：`DefaultWindowContainer { PicoTheme { ... } }` |
| `app/src/main/java/.../content/HomeVolume.kt` | **页面路由**：`HomeScreen`（首页）↔ `AiGameScreen`（牌局） |
| `app/src/main/java/.../content/HomeScreen.kt` | 首页：标题 + 「AI 对战」/「多人对战（置灰）」，圆角卡片 |
| `app/src/main/java/.../content/MahjongHud.kt` | 2D HUD：状态药丸、听牌提示、吃/碰/杠/胡/过按钮、终局结算 |
| `app/src/main/java/.../content/MahjongTableScene.kt` | 3D 牌桌场景：资源注册表、实体搭建、**运行时边界自适应缩放**、`stepGame()` 对局驱动、`sync()` 状态同步 |
| `app/src/debug/AndroidManifest.xml` | **临时**：debug 构建的 `INTERNET` 权限（Scene Inspector 的 WebSocket 需要），不进提交 |
| `app/src/main/java/.../game/model/Tile.kt` | 牌型：`Suit` + `Tile`，34 种牌型索引、136 张牌墙、简谱展示名 |
| `app/src/main/java/.../game/rules/HandRules.kt` | 规则核心：胡牌/七对/听牌/吃碰杠判定（纯函数，无 Android 依赖） |
| `app/src/main/java/.../game/engine/MahjongGame.kt` | 对局流程：牌墙、发牌、摸打、鸣牌、牌河、流局；`Meld`/`Claim`/`Phase` |
| `app/src/main/java/.../game/ai/BasicAi.kt` | 保守型 AI：按「有用度」打牌，只在鸣完能听牌时才鸣 |
| `app/src/test/java/.../game/` | 41 个单测；`TestHands.kt` 提供简谱记牌法 `hand("123m456p11z")` |
| `app/src/main/java/.../platform/LaunchActivity.kt` | 启动 Activity |
| `app/src/main/java/.../platform/SpatialApplication.kt` | Application 入口 |
| `app/src/main/assets/box.usdz` | 模板自带的占位 3D 资源，可替换 |
| `app/build.gradle.kts` | compileSdk/minSdk/targetSdk 35，Spatial BOM，`arm64-v8a` only |
| `docs/` | 模板生成的参考资料 |
| `AGENTS.md` / `PICO-SPATIAL-AGENTIC-TOOLS.AGENTS.md` | 项目 agent 指引与插件上下文 |

### 已用到的 Spatial SDK 能力

- 容器：`DefaultWindowContainer`（体积窗口容器）
- 主题/控件：`com.pico.spatial.ui.design.*`（`PicoTheme`、`Text`）
- ECS 起点：`com.pico.spatial.core.ecs`（`Entity`、`TransformComponent`）、`core.math`（`Vector3`、`EulerAngles`）
- 规划中的能力（尚未接入）：`SpatialView`、手势 `SpatialDragGesture`、`HandTrackingProvider` 手部追踪、
  物理、空间音频

### 本项目的硬规则：2D UI 只能用 SpatialUI

**所有 2D UI 必须基于 SpatialUI + `PicoTheme`，禁止 Material/Material3。**

- 组件来自 `com.pico.spatial.ui.design.*`（含 `.windows.*` / `.menu.*`），优先用内置组件再考虑自定义 Composable
- 根节点必须 `PicoTheme { ... }` 包裹；每个 `WindowContainer`/`Stage` 树都要包
- 颜色/字体走 `PicoTheme.colorScheme.<role>` 与 `PicoTheme.typography.<role>`，
  **不得写死 `Color(0x...)` 或 `TextStyle(fontSize = ...)`**
- 禁止 `androidx.compose.material`、`androidx.compose.material3`、`MaterialTheme`、`Scaffold`
  及任何 Material 组件/主题；依赖若被拉进来也要移除，然后重新编译验证

### 文档查阅约定（用户指定）

**开发时优先走 PICO 官方 llms.txt 索引**：

- 索引：`https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/llms.txt`（文档集合 6.3，中文）
- 需要某篇正文时按索引里的相对链接精确抓取：
  `https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/<文件名>.md`
- 本机 `pico-dev-knowledge` 图谱用于"哪个概念在哪"的检索；官方索引用于取权威原文；两者同为 6.3 基线，互补使用
- 索引自身声明的约束必须遵守：**版本基线不统一**（更新说明/升级指南=6.3.4，SpatialML 指南与示例=BOM 6.2.8，复制接口前核对项目实际 BOM）、单个目录不能独立证明完整接口或真机行为、**模拟器不等于真机**（传感器/权限/性能/SpatialML 输出需真机验证）

### 最自然的下一步演进路径

1. 麻将 3D 内容（牌桌、牌、牌墙、骰子、动画）→ `spatial-sdk-scene-builder`（Kotlin/ECS 代码建实体）
2. 材质、灯光、环境、视觉调优 → `spatial-editor`（编辑器制景，需要时先 `pico-cli editor install -y`）
3. 手势出牌 → `SpatialDragGesture`；真实抓牌/物理堆叠 → `HandTrackingProvider` + 物理（届时考虑迁 `stage`）
4. 规则引擎 → 纯 Kotlin + 单元测试，与 UI 解耦
5. 性能与交付 → `spatial-app-performance-workflow`、`spatial-quality-review`、`release-to-vibelab`

### 已知坑（实战踩出来的，别再踩）

1. **SpatialView 有裁剪半径，超出就"看不见"而不是报错。** 半径用 SDK 坐标换算实测：
   `content.convertPosition(Vector3.ZERO, ViewCoordinateSpace.Local, content.localSpatialCoordinateSpace)` 的绝对值就是三轴半径。
   本项目实测为 **0.384m**（视窗近乎立方体），而最初场景半径 0.385m，**只超 0.001m 就整体被裁掉**，
   表现为"空间一片空白"。解法：`placementOwner → fittedSceneRoot` 层级 + 运行时等比缩放（见 `fitIfNeeded()`）。
   **不得**用 dp/density 自行换算。
2. **`Entity.clone()` 不会复制网格/材质引用。** 克隆出来的 `ModelComponent.mesh` 是 `resourceId=0, isValid=false`，
   渲染为空。120 张牌一度全是空壳。解法：用 `ModelEntity(sharedMesh, sharedMaterial)` 直接建实体，
   共享资源靠 `Resource.toGlobal()` 持久化，场景销毁时再 `close()`。
3. **构造器是私有的，材质要用工厂方法。** `UnlitMaterial()` 编译不过，必须 `UnlitMaterial.create()`（可带 `BlendingMode`）；
   `PhysicallyBasedMaterial.create()` 同理。颜色用 `setBaseColor(Color4(r,g,b,a))`（0..1）。
4. **几何叠放会互相遮挡。** 桌沿盒子曾比毛毡更高，把绿色毛毡从上方完全盖住，用户看到的是"灰桌"。
   修法：毛毡顶面必须高于桌沿顶面（`FELT_Y` 高出 `FRAME_Y` 一截），从上方看才见得到绿色。
5. **判断"没渲染"要看像素，不能只看命令成功。** 本会话无法直接看图，靠解码后像素统计 + 让用户肉眼复核才定位到
   "渲染正常、颜色被遮挡"。截图工具本身也有限制：普通截图漏 spatial 图层、`--layer-id` 在本 ROM 报 `-1010`，
   只能用全 FOV `--spatial --size`。
6. **设备侧环境**：`PICO_HOME` 必须指向 `F:\文档\PICO\sdk`（bundle 与 PICO_HOME 同根才发现得到）；
   `pico-cli emulator start` 会因中文路径编码报"可执行文件不匹配"，但模拟器**实际已启动**，看 `emulator status` 即可；
   本机内存只有 13.9 GB，模拟器 6GB + Android Studio + Gradle 并存会 OOM，构建前先释放内存。
7. **盒体贴图会贴满六个面。** `MeshResource.createBox` 的 UV 六面共用一张图，直接给牌体贴图会导致
   正面、背面、侧面全都有字。解法：牌体用素色材质，正面另挂一块**零厚度单面平面**
   （`MeshResource.createPlane`，背面剔除）承载贴图；若用薄盒做面片，侧棱上是被挤压的贴图，
   从斜角看像"字反了"。
8. **座位偏航角要让牌脸朝各自的玩家。** 坐标 +Z 面向用户：0 号玩家在 +Z → 0°，1 号在 +X → **+90°**，
   2 号在 -Z → 180°，3 号在 -X → **-90°**。把 1/3 写反时，左右两家的牌脸朝桌心，
   相机看到的是面片侧棱，表现为"左右方向反了"。
9. **贴图尺寸要与牌面同比例**（牌 0.020×0.028 → 贴图 160×224，即 5:7），否则文字被拉伸。
10. **HUD 别用 `weight(1f)` 把关键控件推到窗口底部。** 鸣牌按钮最初放在 `Spacer(weight(1f))` 之后（窗口最底），
    结果玩家只看到顶部状态、看不到按钮。**关键操作控件要紧跟状态行**。同理，窗口底部内容容易出视野。
11. **字号走主题角色，不要用默认值。** SpatialUI `Text` 默认字号在 960dp 窗口里偏小，
    官方用法是 `Text(text, style = PicoTheme.typography.titleLarge / headlineLarge)`；
    主题角色见 `Typography`（display/headline/title/body/label 各有 Large/Medium/Small）。
12. **`LaunchedEffect` 不要放进 `key(revision)` 里**：`key` 每次 revision 变化都会重建作用域，
    导致 effect 每 120ms 重跑、日志刷满 logcat 缓冲区（仅 100 行），把真正有用的日志冲掉。
13. **位置参数陷阱**：`MahjongGame(seed)` 会把 `Long` 传给第一个形参 `playerCount: Int` 编译失败，
    必须写 `MahjongGame(seed = ...)`。
14. **绝对不要用 `key(stateVersion)` 包裹需要响应点击的 UI。** `key` 在参数变化时**销毁并重建**子树；
    本项目 `revision` 在等待期间每 120ms 递增，导致按钮在按压过程中被重建 ——
    **表现为"按钮有按压阴影、但 onClick 永不触发"**（阴影是按下瞬间渲染的，松开时按钮已不是同一个节点）。
    正确做法：把版本号作为普通参数传入（参数变化只触发重组、不销毁节点）。
15. **构建成功的判定必须看 `BUILD SUCCESSFUL`，不能只 grep `e:` 错误行。**
    PowerShell 会把 Gradle 的 stderr 包装成错误记录，`^\s*e:` 正则匹配不到 → 误报 "BUILD OK" →
    装的一直是旧 APK，浪费了好几轮排查（症状：改了代码但行为完全没变、日志对不上）。
16. **`detectSpatialDragGesture` 的回调签名与直觉相反**：`onDragStart = { _, _ -> }` 是**双参数**
    `(Offset3D, SpatialDragValue)`，`onDragEnd = { dragValue -> }` 是**单参数** `SpatialDragValue`。
    传错会报 `Function0/Function2 mismatch`，照文档示例抄会踩坑（示例里省略了参数）。
17. **`@Composable` 属性不能在 `pointerInput {}` 里读**（如 `LocalDensity.current`、
    `LocalPhysicalLengthConverter.current`）—— 会报 `@Composable invocations can only happen from
    the context of a @Composable function`。必须在组合体里取好，再由 lambda 捕获。
18. **项目没有音频素材时可用代码合成**：把 16-bit PCM WAV 写进 `cacheDir`，再
    `AudioResource.load(name, Uri.fromFile(file), context)`（官方支持 `file://` scheme），
    最后 `entity.playAudio(resource)` 播放。
19. **窗口底色用 manifest `pico.spatial.windowcontainer.materialbackground`，但它是全局的、无法按页面缩放。**
    模板默认给 `0`（透明）；设 `1` 是 PICO 默认的 `Material.Regular`，可它在牌局页会变成一整块突兀的底板。
    本项目取 `0`，**底色由页面自己画**：首页圆角卡片、牌局文字药丸 —— 这样两种版式互不影响。
20. **6.3 配色是语义角色体系**（release notes：已从 `accent/onAccent` + Vibrant 迁移到
    `fillPrimary / labelPrimary …`，组件颜色统一由语义角色驱动）。老文档里的 `colorScheme.accent`
    已是旧写法；**表面色用 `fillPrimary`，文字用主题默认色**，别自己再指定 color 否则容易配色打架。
21. **HUD 文案"卡住"多半是"等待期间不通知重组"，不是引擎卡死。** 驱动循环原本只在状态真正推进后
    才 `onStateChanged()`，玩家等待期间一次都不通知 → 一旦等待开始时文案是旧值，就永远停在那里
    （实测卡在"轮到你摸牌…"，而真实状态是"轮到你出牌"）。解法：**等待分支里节流补通知**
    （每 10 拍 ≈1.2s 一次）。排查手法：给 `touch()` 和每次重组各打一条日志，把
    `rev / status / phase / cur` 并排打印，一眼看出是"算错"还是"没重组"。
22. **HUD 状态文案改自刷新（不依赖驱动通知）**：`LaunchedEffect(Unit){ while(true){ delay(300); tick++ } }`
    + 组合体内读一次该 tick，即"每 300ms 重算一次状态"。与 21 的节流通知叠加，彻底杜绝文案滞留。
23. **`spatial-editor-workflow` 的 Agent 桥要这样配**（本机实测，已写入 HKCU）：
    `PICO_WORKFLOW_DEEPSEEK_HARNESS_ACP_PATH = C:\Users\lizey\.dsh\acp-wrapper.mjs`。
    坑有三层：① 桌面版 `dsh.cmd` 是命令壳，PICO 明确拒绝；② npm 包 `@deepseek-ai/dsh` 的
    `lib/bin.js` 靠 `import.meta.main` 执行，在 Node 22.16 下为假 → 所有命令**静默退出（exit 0、零输出）**；
    ③ 正确解是预置的 **`acp` profile**（`@deepseek-ai/dsh-acp-app` bundle，
    "automation-only JSON-RPC stdio over dsh-base"）。wrapper 直接调其导出的 `runCli()` 并固定
    `--profile acp`；**stdout 属于 ACP，不能有任何额外输出**。
    验证：`pico-cli workflow doctor --agent-tool deepseek-harness --probe session` → `status=HEALTHY`。
    模型用 Host 广告值 `--agent-model deepseek-v4-flash`（本会话的 `mimo/auto-router` 不在 acp profile 里）。

### 如何编译、安装、运行

```bash
# 编译（Gradle 8.13 wrapper；本机 wrapper 下载超时时，用本机已装的同版本 Gradle）
./gradlew.bat assembleDebug

# 产物
app/build/outputs/apk/debug/app-debug.apk

# 安装到已连接的 PICO 设备（设备/模拟器操作交给 pico-emulator-usage Skill）
adb -s <serial> install -r app/build/outputs/apk/debug/app-debug.apk
```

JDK：用 JDK 17（`C:\Users\lizey\.jdks\ms-17.0.16`）跑构建 —— Gradle 8.13 不支持 JDK 24；
Android Studio 2025.2 可直接打开本工程。
<!-- pico-cli:spatial-onboarding:end -->
