# 桌面对决 · 麻将（PICO Spatial）

基于 **PICO Spatial SDK 6.3** 的单机麻将游戏：真人玩家 + 3 名 AI 对手，运行在 PICO 头显（PICO OS 6）上。

当前玩法规则为 **成都 · 血战到底**，并内置 SpatialUI HUD、3D 动画与音效。

---

## 特性

### 玩法规则（成都血战到底）

- **108 张牌**：万 / 筒 / 条 各 1–9，每种 4 张；**无风牌、无花牌**
- **禁吃**（川麻标志性规则），**可碰、可杠**
- **开牌**：庄家掷两颗骰子，点数和逆时针数到开门家，按较小点数跳墩取牌；
  逆时针轮流拿牌，三轮后庄家多拿一张 → **庄家 14 张、闲家各 13 张**
- **换三张**：开局每人选 3 张按**随机方向**（左传 / 右传 / 对传）交换
- **定缺**：每人选定一门缺门花色；缺门没打完**不能碰、杠、胡**；
  结束时仍保留三门花色即 **花猪**，流局要赔付
- **三种杠**
  | 杠型 | 说明 | 抢杠 |
  |---|---|---|
  | 直杠（明杠） | 别人打出，手里 3 张 | — |
  | 补杠（面下杠） | 碰过后摸到第 4 张 | **可被抢杠胡，杠失效** |
  | 暗杠 | 手里 4 张，向其余未胡玩家收钱 | **不可抢** |
  - 杠后一律从**牌墙末尾倒着补一张**（岭上牌），其余玩家继续从牌头正摸
- **血战到底**：一家胡牌后**继续打**，一炮多响允许，打到只剩一家未胡或流局
- **胡牌**：4 组（顺 / 刻 / 杠）+ 一对将，或七对；**前提是缺门已打完**
- **庄家轮转**：首局掷骰定庄；之后第一个胡牌者坐庄；一炮多响由放炮者坐庄；流局连庄
- **结算**：封顶 **6 倍**；点炮单付、自摸三家付；
  番型含 平胡1 · 碰碰胡2 · 七对2 · 清一色4 · 龙七对4 · 金钩钓4，
  杠上花 / 杠上炮 / 抢杠胡 各 +1，天胡 / 地胡 8
- **流局结算**：查大叫（未听牌者赔付）+ 查花猪（花猪赔付）

### 交互

- **单窗口架构**：牌桌与 HUD 在同一个窗口内，HUD 用**世界空间挂载面板**呈现
  - 桌面上方**悬浮信息面板**：状态、庄家/牌墙、听牌/缺门、终局结算
  - 桌沿 **dock 面板**：准备、换三张送出、定缺三选一、碰/杠/胡/过、补杠、暗杠、自摸
- **手势**：点选手牌出牌；捏住手牌拖动 ≥5cm 出牌，未达距离自动回位
- **换三张选中态**：选中的牌**抬高 1/3 牌高**并**四边亮黄描边**
- **准备门禁**：未点「准备」不发牌 —— 四面显示**整副 108 张牌墙**；
  点准备后削到 55 张、重新居中、牌墙转 20° 夹角

### 视觉与动画

- 牌面贴图来自 `app/src/main/assets/faces/`（27 种数字牌 + 字牌备用），牌背 `assets/tile_back.png`
- 进游戏：牌桌中央 **3D 发财牌自转**作为加载指示（不带碰撞体、不挡射线）
- 发牌：四家手牌**分组弹出**（4 张 / 批，约 1s 出完，四家错开）
- 换三张：被换的牌**飞向接收方**（0.62s smoothstep 插值）
- 定缺：各家手牌上方浮出「缺X」标记，停留后缩小消失
- 杠：杠牌**抬起后落回**；暗杠盖牌背以区别明杠/补杠
- 骰子：开局掷骰下落动画，点数留在桌面中央，HUD 同步显示
- 音效：出牌 / 鸣牌 / 胡牌 —— 由代码**运行时合成 WAV**（项目无随包音频素材）

---

## 技术栈

| 层 | 技术 |
|---|---|
| 平台 | PICO Spatial SDK 6.3.4（BOM `com.pico.spatial:bom`） |
| 语言 | Kotlin · Android（compileSdk 35，`arm64-v8a`） |
| 场景 | `SpatialView` + Spatial ECS（`ModelEntity` / `TransformComponent` / 资源生命周期） |
| 2D UI | **SpatialUI**（`com.pico.spatial.ui.design.*`）+ `PicoTheme`（**禁用 Material / Material3**） |
| 交互 | `detectSpatialTapGesture` / `detectSpatialDragGesture`、`CollisionComponent` + `InteractableComponent` |
| 规则引擎 | 纯 Kotlin，无 Android 依赖，JVM 单测覆盖 |
| 构建 | Gradle 8.13 · JDK 17 |

---

## 项目结构

```text
app/src/main/java/.../p4f2c9a17/
├── Main.kt                      # 入口：DefaultWindowContainer { PicoTheme { HomeVolume() } }
├── content/
│   ├── HomeVolume.kt            # 页面路由 + TableState 单例（跨场景共享的对局状态）
│   ├── HomeScreen.kt            # 首页：AI 对战 / 多人对战（置灰）
│   ├── MahjongTableScene.kt     # 3D 牌桌：建场景、边界自适应、对局驱动、状态同步、动画
│   ├── MahjongHud.kt            # 挂载面板内容：悬浮信息面板 + 桌沿 dock
│   └── Sounds.kt                # 运行时合成 WAV 音效
├── game/                        # 规则引擎（纯 Kotlin，可 JVM 单测）
│   ├── model/Tile.kt            # 牌型、108 张牌墙、索引体系
│   ├── rules/HandRules.kt       # 胡牌 / 七对 / 听牌 / 定缺判定
│   ├── rules/FanRules.kt        # 番型判定与封顶
│   ├── engine/MahjongGame.kt    # 开牌 / 换三张 / 定缺 / 行牌 / 三种杠 / 血战 / 庄家轮转
│   ├── engine/Settlement.kt     # 点炮 / 自摸 / 杠 / 查大叫 / 查花猪 支付明细
│   └── ai/BasicAi.kt            # AI：出牌与鸣牌决策
└── platform/                    # 启动 Activity 与 Application
```

---

## 构建与运行

```bash
# 需要 JDK 17（Gradle 8.13 不支持更高版本）
export JAVA_HOME=/path/to/jdk-17

# 构建（成功判定看 BUILD SUCCESSFUL）
./gradlew.bat assembleDebug

# 单测
./gradlew.bat testDebugUnitTest

# 产物
app/build/outputs/apk/debug/app-debug.apk
```

安装与运行到设备/模拟器请使用 `pico-cli`：

```bash
pico-cli emulator start --avd <AVD 名> --version 6.3.1 -y
pico-cli app install app/build/outputs/apk/debug/app-debug.apk --replace
pico-cli app launch com.example.mahjongtable.p4f2c9a17
```

> 模拟器启动命令在**中文安装路径**下会打印 `does not match ...` 的**误报**，
> 该提示可忽略，以 `pico-cli emulator status` 与 `sys.boot_completed=1` 为准。

---

## 开发约定（硬规则）

1. **2D UI 只能用 SpatialUI**：禁用 `androidx.compose.material` / `material3`；
   颜色与字号一律走 `PicoTheme.colorScheme.*` / `PicoTheme.typography.*`，**不写死 `Color` 与 `fontSize`**
2. **面板/2D 内容禁止 `fillMaxSize` / `fillMaxWidth`** —— 会把面板撑成整窗 View、
   截断空间射线，表现为「点手牌没反应」
3. **不要用 `key(revision)` 包裹需要点击的 UI** —— `key` 在参数变化时会销毁并重建子树，
   按钮在按压过程中被重建会导致 `onClick` 永不触发
4. **构建成功的判定必须看 `BUILD SUCCESSFUL`**，不能只 grep `e:` 错误行
5. 规则引擎与 UI 解耦：`game/` 纯 Kotlin，任何改动都应有单测兜底
6. 素材与临时文件不进仓库：`app/src/debug/AndroidManifest.xml`（Scene Inspector 调试用
   INTERNET 权限）已在 `.gitignore` 中排除

---

## 已知限制

- 牌背贴图 `assets/tile_back.png` 为 272×360（比 0.756），而牌面片按 5:7（0.714）制作 → **约 6% 拉伸**
- 场景 `build()` 在主线程执行约 1~2 秒，该期间无法渲染（进游戏会有短暂空白）
- 「多人对战」入口保留但置灰（未实现）
- 各家缺门在 HUD 公开显示（按"缺门明牌"的常见约定）

---

## 文档

- 项目内部约定与踩坑记录见 [`AGENTS.md`](./AGENTS.md)
- 策划案见 [`docs/麻将游戏策划案.md`](./docs/麻将游戏策划案.md)
