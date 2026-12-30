# SprintLab 导入视频脚点参考标定与复核/分析性能优化设计

日期：2026-12-30
状态：已确认复用边界，进入实施（上一轮已验证基线提交 `653f978` 已推送 `origin/main`）
范围：
1. 导入视频标定增加“参考帧浏览 + 脚经过地面箭头线位置定竖直门线”模式，解决无地面标记物历史训练视频画不准门线横向位置的问题；
2. 当前参考帧足部关键点自动标出/吸附辅助 + 手点兜底（不强制先画地面线，预留可选地面参照线给后续全自动找帧）；
3. 人工复核页与导入参考帧浏览共用的高性能 seek 解码、窗口缓存与滑杆合并，消除拖动卡顿；
4. 轨迹样本复用的门线/距离即时重算，以及分批推进的全量自动分析提速（带精度回归门槛）。

---

## 1. 背景与问题定义

### 1.1 透视下的几何结论（本轮已讨论确认）

- 起终点地面红线 `L_s` 向上竖直延伸成空间竖直平面 `Π_s`；跑者地面跑动路线 `R` 向上竖直延伸成空间平面 `Π_R`；两平面交线 `v_s = Π_s ∩ Π_R` 是过地面交点 `G_s = R ∩ L_s` 的空间竖线。
- 骨盆沿 `Π_R` 运动时，穿过起终点平面 `Π_s` 的瞬间必落在空间竖线 `v_s` 上。透视投影保持共线关系，因此 `v_s` 在画面中的投影是一条直线 `l_s`；骨盆竖直起伏只让投影点**沿 `l_s` 滑动**，不改变 `signedSide(l_s, hip)`，故不改变过线时刻。
- **锚点必须取“脚在地面红线上的位置”而不是“同帧骨盆位置”**：脚触线瞬间骨盆通常相对脚前后偏 10～20cm；按脚在地面线上的点立竖线后，骨盆在相邻几帧穿过该竖线的时刻才是骨盆过线时刻（自动候选与人工复核都仍按骨盆标准计时）。
- 不能沿地面红箭头画斜门线：当前 `signedSide` 计算的是无限延长直线，斜线（如 ±50°～58°）与近似水平的髋部轨迹接近平行，交点落在远端延长线上且随髋高起伏横移（`ΔX ≈ ΔY × tanθ`）；竖直方向（`θ≈0°`）把该项压缩到亚像素级。
- **PB 口径保护**：脚过线帧/点**只用于确定门线位置**，正式成绩的起终点时间仍来自骨盆中心穿过门线的 PTS（自动候选或人工复核 `setStartToCurrentFrame`/`setFinishToCurrentFrame`）。禁止把脚触线两帧 PTS 直接当成绩保存到 `ProtocolKey`（避免与实时髋部计时混同协议 PB）。

### 1.2 现有实现的三个瓶颈（代码已核实）

#### A. 历史视频没有标记物，首帧画不出横向正确位置
- 当前 `ImportSetup` 用 `SiteSetupScreen` 静态模式只显示**第 0 帧**（`SprintNavHost.kt` `ImportSetup` 分支 `LaunchedEffect` 解码首帧一次），没有切帧浏览能力。
- 历史视频无水瓶，首帧人常在画面外或远离箭头线，用户无法知道跑者横向跑在两条红线的哪个位置。
- `validateGates`（`SiteSetupViewModel.kt:437-469`）不检查门线角度；`interpolateCrossing` 用无限直线，斜画贴地红线也能通过确认。

#### B. 人工复核页拖滑杆出图慢
- **回退即清缓存从 0 重解**：`ReviewFrameDecoderSession.kt:92-110` 的 `openDecoderFor` 在 `targetFrameIndex < lastDecodedIndex` 时直接 `decoder?.close()` + `cache.clear()` + `lastDecodedIndex = -1`，从第 0 帧顺序解到目标帧。往右拖到 500 再回退 2 帧，要重解近 500 帧。
- **缓存太浅**：`maxCacheSize = 6`（`ReviewFrameDecoderSession.kt:32`），手滑跨十几帧基本 miss，且回跳即全清。
- **无 seek 顺序解码**：向前跳也顺序解码中间所有帧；而 `CodecVideoFrameDecoder.next()` 对每一帧都执行全尺寸 YUV→ARGB、`Bitmap.createBitmap` 1080p 位图、`Matrix.postRotate` 再建一张旋转大图，最后 `leaseFrame` 才 `copyScaledBitmap` 缩到 960 宽（每张预览在内存里反复分配/拷贝多块约 8MB 位图）。
- **滑杆高频请求未合并**：`ReviewScreen.kt:399-410` 每次 pointerEvent 都改 `currentFrame`，`ReviewScreen.kt:629-637` `LaunchedEffect(currentFrame)` 逐次触发 `session.leaseFrame`；`leaseFrame` 在 `lock.withLock` 内循环解码，后续请求排队等锁。
- **每次请求清屏闪烁**：`ReviewFrameBindingState.beginRequest`（`ReviewFrameBindingState.kt:21-26`）立即置 `displayedFrame = null`，`ReviewScreen.kt:631-635` 在请求前释放上一张 lease，导致拖动时每帧先清屏再出图。
- **无缓存进复核白解码整片**：`DraftAnalysisSessionCache` 未命中时 `loadTimeline` 调 `decodeVideoTimelineTimestamps`（`VideoFrameSnapshots.kt:78-91`），把整片每帧都解码成位图再丢弃只为取 `timestampUs`。而解码器输入 PTS 就是 `extractor.sampleTime`（`CodecVideoFrameDecoder.kt:121`），只读提取器索引毫秒级即可拿到。

#### C. 全量分析慢、改门线重跑全量
- `SprintAnalyzer.kt:47-55` 单循环串行执行“解码→全尺寸 YUV 转 ARGB→旋转大图→MediaPipe `detectForVideo`（`MediaPipePoseEngine.kt:33-34` 直接喂 1080p 原图）”，硬解与推理互不重叠。
- **`gates` 与 `distanceM` 在 `SprintAnalyzer` 内只传给两次 `CandidateFinder`**（第 57 行与第 59–64 行），不参与解码、MediaPipe 和 `TrackAssembler` 轨迹关联。因此同一份真实 `trackSamples` 用新 `GatePair`/`distanceM` 重跑 `CandidateFinder`，结果与重解码全视频重跑 MediaPipe **严格等价**。`trackSamples` 已存在内存 `DraftAnalysisSessionCache` 中，但现在改门线仍走 `vm.startOrRetry` 全量重跑。
- `CandidateFinder.kt:23-24, 42` 置信度取**全程所有帧最小值**；只要中途一帧单髋可见（`TrackAssembler.kt:159-163` 单髋置信度×0.7），或一帧模糊低于 0.8，整趟候选就被判低置信强制复核。

---

## 1.3 组件复用清单与“少造轮子”原则（确认版）

**0 新增依赖、0 模型改动、0 自研识别模型、0 自研解码器、0 自研跟踪器。** 组件分为直接复用、扩展复用和纯新写薄层三类：

### A. 直接复用（不改源码）

- `CameraSingleScreenShell`（深色全屏壳、`previewContent`/`topMeta`/`topStatus`/`overlayContent`/`drawerContent` 插槽、`CameraConfirmCircleButton`）、`VideoAspectFrame`、`GateOverlay`（含全部既有门线 testTag）。
- 抽屉公共组件：`CameraDrawerSectionTitle`、`CameraDrawerCard`、`SprintNumberField`、`SprintChoiceTile`、`SprintSecondaryButton`；参考帧滑杆用项目已有 Material3 BOM 内的标准 `Slider`（首次在本项目引入 `Slider`，配 44dp 高度与 testTag）。
- `ImportSetup` 路由、`IS` 编解码、横屏 `SensorLandscape` 策略、`buildConfirmedImportedSnapshot` + `NonCancellable` 侧车/Room 同步 + `replaceCurrent(Analysis)` 持久化链路。
- `CandidateFinder`、`SprintResult`、`GatePair`/`Gate`/`Point` 与现有 `validateGates` 几何检查。
- `OwnedResourceCache` + `OwnedResourceLease`（现成引用计数 LRU 缓存，lease 未释放不回收 Bitmap）：`ReviewFrameDecoderSession` 直接按固定缩略图宽度换算条目数（`maxEntries` 默认约 24 条，约 50MB 内存）实例化使用，**不改 `OwnedResourceCache` 源码**。

### B. 扩展/改造复用（保留公开接口或加默认参数，保护既有测试）

- `MediaPipePoseEngine`：**不新写独立检测器类**。构造函数增加可选参数 `runningMode: RunningMode = RunningMode.VIDEO` 和 `numPoses: Int = 4`；`VIDEO` 模式保持 `VideoTimestampValidator` + `detectForVideo` 原行为，`IMAGE` 模式调 `landmarker.detect(image)` 且不走时间戳校验器。两种模式都填充 `FootLandmarks`（索引 27–32）。
- `CodecVideoFrameDecoder`：保留 `constructor(file: File)` 与 `VideoFrameDecoder.next()` 行为；新增默认参数 `startPtsUs: Long = 0L`（构造时 `extractor.seekTo` 关键帧）及两个预览方法（见 §6.2）。
- `YuvToBitmapConverter`：把单像素颜色矩阵/range 换算抽成共用 internal 小函数，原全尺寸 `convertToArgb` 与新增目标尺寸逆映射直采函数**共用同一颜色公式函数**，防止两套颜色公式漂移产生色差。
- `ReviewFrameDecoderSession`：**换内脏、留外壳**。全项目仅 `ReviewScreen` 与 `GateCalibrationWorkspace` 两处使用且无测试直接实例化；保留类名、`LeasedFrame` 字段与 `leaseFrame(targetFrameIndex): LeasedFrame?`、`close()` 签名，内部换成关键帧 seek + latest-wins 合并槽 + 窗口 LRU 缓存。两个页面（含孤儿恢复真实帧标定）自动一起提速。新增 `suspend fun loadTimeline(): List<FrameTime>` 供参考帧滑杆使用。
- `ReviewFrameBindingState.kt` 类源码不改（保护现有单测）；“保留上一张画面不清屏”放在 `ReviewScreen` 层延迟释放/替换 lease 实现，动作门控在 Screen 层保证。
- `SprintAnalyzer`：把第 57–74 行“正/反向 `CandidateFinder` + `warnings` + 组装 `AnalysisResult`”**抽取成共用内部纯函数**，`SprintAnalyzer.analyze` 与轨迹复用即时重算调同一个函数（结构性保证重算结果与全量重算一致，而不是写两套逻辑）。
- 时间轴快速读取：`MediaExtractor` 遍历 `sampleTime` 的循环复用 `VideoTimingProbe.kt` 同款模式封装成 `readVideoTimelineIndex`。

### C. 真正新写的薄层（4 块）

1. `ImportAnchorGeometry.kt`（纯函数，`com.sprint.ui.setup`）：`GroundAnchor`、`deriveParallelGatesFromAnchors` 平行门线派生与共享角度重派生。
2. `FootAnchorLogic.kt`（纯函数，`com.sprint.ui.setup`，依赖 `FootLandmarks` 纯数据类）：`FootCandidate` 展开、0.05 半径吸附或回退手点、脚掌放平度排序、候选按钮列表生成。
3. `SeekPlanLogic.kt`（纯状态机，`com.sprint.ui.review`，供解码会话调度外壳用）：latest-wins 最新目标覆盖槽纯逻辑 + 给定目标索引/缓存状态选择“顺序前进 / 关键帧 seek”的最短路径规划纯函数（JVM 可测），与 `ReviewFrameDecoderSession` 内单 worker 调度外壳配合。
4. `ImportFootAnchorWorkspace.kt`（`ui/setup` 新文件）与少量 `SiteSetupScreen` 插槽/参数：封装双模式切换、参考帧会话、IMAGE 模式 `MediaPipePoseEngine` 生命周期、两步锚点向导状态与抽屉卡片 Composable、足部候选 `Canvas` 小圆点叠层。

`SiteSetupScreen.kt` 新增全部带默认值的通用插槽参数：`staticDrawerHeader: (@Composable ColumnScope.() -> Unit)? = null`（插到静态模式抽屉最顶部）与 `staticPreviewExtraOverlay: (@Composable BoxScope.() -> Unit)? = null`（放在 `VideoAspectFrame` 内 `GateOverlay` 上方，供足部候选点和拾取层叠放）以及 `staticTopStatus: String? = null`（覆盖静态模式顶栏胶囊文字），其余向导逻辑全部在 `ImportFootAnchorWorkspace.kt` 内部实现，避免 `SiteSetupScreen` 膨胀出一堆专用参数。

---

## 2. 设计目标与硬性约束

### 2.1 目标

1. 导入历史视频时，用户能在横屏标定页浏览视频找到“脚经过左/右地面箭头线”的两个参考帧并确定两个地面点，一键生成两条平行竖直门线，叠层确认后进入既有自动分析。
2. 参考帧上提供当前帧 MediaPipe 足部关键点标出/吸附辅助（不强制先画地面线），手点永远可用兜底。
3. 复核页与导入参考帧浏览拖动跟手：保留上一张画面直到新帧就绪、回退优先命中缓存、跨段用关键帧 seek、进复核快速读 PTS。
4. 已有轨迹样本时，改门线/距离毫秒级重算候选且数学结果与全量重跑严格等价；全量分析本身通过解码优化和流水线并行提速，精度改动须真机 A/B 验证。

### 2.2 不得违背的硬约束

- 离线零网络：合并 Manifest 与 APK 不得出现 `INTERNET`、`ACCESS_NETWORK_STATE`；不新增存储权限（继续 SAF `OpenDocument`）。
- `pose_landmarker_lite.task` 不替换、不修改（SHA-256 `59929e1d1ee95287735ddd833b19cf4ac46d29bc7afddbbf6753c459690d574a`），不新增任何第三方依赖。
- Room schema `version = 2` 不变；新增元数据只走 `DraftConfigSnapshot` JSON map 可选字段。
- 相册原视频只读不改不删；分析中途取消/失败保留私有受管副本与草稿。
- 门线确认 `gatesVerified=true` 才可进入自动分析与保存正式成绩；低置信必须复核；`CONFIRMED` 不覆盖；同协议 PB 口径（骨盆中心过线）不变。
- 计时与成绩永远取**解码器实际输出帧的真实 PTS**（`ReviewFrameBindingState` / `CandidateFinder`），不拿滑杆推算 PTS 或预期时间戳当成绩。
- 视觉遵循 `docs/DESIGN-visual.md` 与 `AGENTS.md` §8：横屏深色全屏壳 `CameraSingleScreenShell`，右侧唯一 `CameraConfirmCircleButton`（`setupPrimaryButton`），抽屉覆盖不挤压预览，方向只在 `SprintNavHost` 顶层控制（`ImportSetup` 保持 `SensorLandscape`），现有 testTag 与既有仪器测试不破坏。
- 诚实进度与精度：全量分析仍显示真实阶段与已处理真实帧数，不伪造百分比；优化前后的延迟与精度对比如实测量记录，不凭感觉汇报。

---

## 3. 总体架构与文件分层

新增/修改按以下模块划分，核心几何与状态机全部抽为**不依赖 Android 实例的纯 Kotlin 文件**，便于 JVM 单测：

```text
core/measurement 或 ui/setup（纯逻辑，无 Android 类）
  ├─ ImportAnchorGeometry.kt          由地面锚点派生平行门线、锚点直线方程、方向交换/重置、门线校验扩展纯函数
  ├─ FootAnchorLogic.kt               足部候选点构建、最近点吸附半径判定、脚掌放平度与候选排序规则
  └─ TrackCandidateRecomputer.kt      从已有 List<PoseSample> 按新 GatePair/distanceM 重算 AnalysisResult（纯函数）

analysis（解码、YUV 直采、时间轴索引、MediaPipe 足部关键点与单帧检测）
  ├─ YuvToBitmapConverter.kt          增加 YUV 直接采样输出目标小尺寸 ARGB（可选旋转坐标逆映射）纯像素函数
  ├─ CodecVideoFrameDecoder.kt        支持可选起始 seek PTS（构造参数默认 0）与“解码但不生成 Bitmap”的跳过模式/seek 目标解码接口
  ├─ VideoTimelineIndex.kt            用 MediaExtractor 只读 sampleTime 快速生成时间轴索引（不创建 Bitmap）
  ├─ PoseEngine.kt                    PoseObservation 增加可选 FootKeypoints 字段（默认 null）
  └─ MediaPipePoseEngine.kt            提取索引 27–32 足部关键点；新增独立 IMAGE 模式单帧检测能力（或与分析引擎隔离的实例类）

ui/review + 共用浏览会话（抽在 ui/review 或 ui/components）
  ├─ SeekableFrameSession.kt          单线程串行解码 worker + latest-wins 合并队列 + 窗口 LRU 缓存（字节预算）+ 关键帧 seek
  └─ ReviewScreen.kt / ReviewFrameBindingState.kt  拖动保留旧图原子切换、滑杆目标合并、松手精确定位

ui/setup / ui/analysis / data / ui/SprintNavHost.kt
  ├─ SiteSetupScreen.kt               静态预览支持当前参考帧 Bitmap（已有 staticPreviewFrame 参数天然支持换帧）+ 新增模式控件插槽/参数与拾取点击层
  ├─ FootCandidateOverlay（放 setup 组件内）  当前帧候选脚踝/脚跟点提示圆点（可点选/确认）
  ├─ DraftAnalysisController.kt / AnalysisScreen.kt / DraftConfigSnapshot.kt / ResultScreen.kt / SprintNavHost.kt
```

---

## 4. 功能设计一：导入标定双模式与参考帧浏览

### 4.1 两种模式

在 `ImportSetup` 复用的 `SiteSetupScreen` 中增加参数（均带默认值，不破坏现有测试源码）：

- `importCalibrationMode: ImportCalibrationMode = ImportCalibrationMode.DirectFirstFrame`
  - `DirectFirstFrame`：**直接首帧画线模式**（默认，兼容现有场景：现场有水瓶标记物、或首帧就能看清地面位置）。行为与当前完全一致。
  - `FootPathAnchor`：**按跑动位置定线模式**（面向历史无标记物视频；抽屉顶部可一键切入，首轮默认是否切到此模式见 §4.6 决策）。此模式下抽屉显示参考帧浏览与两步锚点向导；预览背景切换为当前浏览帧 Bitmap。
- 模式切换不重建 `SiteSetupViewModel`（保留已调好的角度/距离等状态），但切入 `FootPathAnchor` 时若尚未派生门线，保留当前门线作为草稿预览直到两个锚点就绪覆盖。

### 4.2 参考帧状态与 UI 布局

`FootPathAnchor` 模式状态机（纯 Kotlin 可测）`ImportFootAnchorUiState`：

```kotlin
enum class AnchorStep { PickStartFoot, PickFinishFoot, ReviewGeneratedGates }

data class GroundAnchor(
    val x: Float,             // 归一化 0..1，相对视频 upright 画面
    val y: Float,             // 归一化 0..1
    val frameIndex: Long,     // 来自实际解码帧 index
    val frameTimestampUs: Long, // 实际解码帧 PTS（仅作来源证据，不作成绩时间）
    val origin: String,       // "ManualTap" | "AutoFoot"
    val footLabel: String? = null, // 例如 "左脚踝" / "右脚踝"
)

data class ImportFootAnchorState(
    val step: AnchorStep = AnchorStep.PickStartFoot,
    val currentFrameIndex: Long = 0L,
    val currentFrameTimestampUs: Long? = null,
    val totalFrameCount: Int? = null,       // 来自 MediaExtractor PTS 索引；未知则滑杆禁用仅逐帧
    val startAnchor: GroundAnchor? = null,
    val finishAnchor: GroundAnchor? = null,
    val previewFrameRole: String = "CurrentBrowse", // "StartAnchor" / "FinishAnchor" / "FirstFrame" / "CurrentBrowse"
    val pickingOnCanvas: Boolean = false,   // 是否处于“点按画面放置当前步骤锚点”拾取态
    val footAngleOverrideDeg: Float = 0f,   // 两条派生线共享的角度
)
```

UI 位置安排（不破坏壳与既有测试）：

1. **画面背景**：`staticPreviewFrame` 传当前浏览帧（或预览角色选中的参考帧）Bitmap。沿用现有 `VideoAspectFrame` + `Image` + `GateOverlay` 结构，保证叠层与视频坐标 1:1。
2. **浏览控件全部放右侧抽屉顶部“参考帧浏览”卡**（抽屉覆盖不挤压预览、不改变右侧圆钮位置；`previewArea` 仍满幅，`setupPrimaryButton` 位置恒定）。包含：
   - 播放/暂停按钮（1× / 0.25× 慢放切换，复用真实帧 PTS 间隔播放而非定时器乱切）、`上一帧` / `下一帧`（步进 1 帧）；
   - 帧位置滑杆（`totalFrameCount` 已知时可拖；显示“帧 X / 约 N · PTS x.xxx s”，N 来自提取器 sample 数，文案标明“时间按真实 PTS”）；
   - 快捷跳帧小按钮组（同一行紧凑小按钮）：`首帧` / `起点参考帧`（有 startAnchor 时启用）/ `终点参考帧`（有 finishAnchor 时启用），让用户设完点后立刻回看定位帧。
3. **顶部状态胶囊 `topStatus`**：随模式与步骤变化：
   - `PickStartFoot`：“① 找到脚过起点红线的帧 · 点‘取脚部点’或在画面点脚位置”
   - `PickFinishFoot`：“② 找到脚过终点红线的帧 · 同样取第二个地面点”
   - `ReviewGeneratedGates`：“两条竖门线已按你的跑动位置生成 · 可切回首帧看叠层并确认”
4. **向导操作卡（抽屉内，紧跟参考帧浏览卡）**：
   - 显示当前步骤进度摘要：起点锚点 `✓ 已取（帧 42 · 0.71s）` / 未取；终点同理。
   - 当前步骤主按钮（深色抽屉内次级/描边珊瑚小按钮，非右侧主圆钮）：
     - `拾取态开关`：“在画面上点脚位置”（点击进入 `pickingOnCanvas = true`，提示“请直接点画面中脚落地的位置”）。
     - `标出脚部点（本帧检测）`：对当前已显示参考帧调用单帧 IMAGE 模式检测器，把识别到的脚踝/脚跟候选点画到画面上（见 §5），自动吸附用户后续点击。
   - 辅助小按钮：`重选起点`、`交换起终点锚点`（两锚点都齐时）、`清除全部锚点`；生成门线后的微调仍复用抽屉里现有 `startGateXField` / `finishGateXField` 与共享角度微调行（`angleSharedField` 同时改两条线角度，区别于单线角度字段）。
5. **画面拾取层与拖线手势隔离**：
   - 仅在 `pickingOnCanvas == true` 时，在预览 `Box` 最上层覆盖一个透明拾取 `Box`（带 `testTag("importAnchorPickOverlay")` 与 `pointerInput` 的 `detectTapGestures`）：把点击位置按当前 `VideoAspectFrame` 画幅换算成**视频帧归一化坐标**（关键点：点击回调发生在最外层全屏 Box 上时，必须按 `VideoAspectFrame` 的实际 offset 和宽高换算，不能直接用全屏 width/height，否则左右黑边会导致 X 偏移！做法：把拾取 `Box` 放在 `VideoAspectFrame` 内部与 `Image`/`GateOverlay` 同级叠放，这样 `size.width/height` 天然就是视频画幅尺寸，零换算误差——设计中强制规定“拾取层放在 VideoAspectFrame 内”）。
   - 拾取 `Box` 只在开启“点按放置”时存在并消费点击；平时不存在，不影响原有 `startGate`/`finishGate` 拖动测试与手感。点击一次成功放置当前步骤锚点后自动退出拾取态、自动前进到下一步（若两点都齐则进入 `ReviewGeneratedGates` 并切回首帧预览门线叠层）。

### 4.3 由两个地面锚点派生平行竖门线（纯几何，JVM 可测）

`ImportAnchorGeometry.kt` 提供纯函数 `deriveParallelGatesFromAnchors(...)`：

- 输入：`startAnchor: GroundAnchor`、`finishAnchor: GroundAnchor`、`direction: RunningDirection`、`angleDeg: Float = 0f`（偏离竖直的角度，约定 0° 竖直、`gateAngleDegrees` 同义：`dx/dy` 关系满足 `atan2(dx, -dy) = angleDeg`）。
- 直线方程严格过锚点（**不用线段中点近似直线位置**，否则斜角下直线会偏离锚点）：
  - 单位方向向量（自下而上）：`u = (sin(angleRad), -cos(angleRad))`（与 `gateAngleDegrees` 中 `b.y < a.y` 方向一致：`b - a` 对应 `(sinθ, -cosθ)`）。
  - 每个锚点 `P` 向上取长度 `L_up`、向下取余量 `L_down`，得到下端点 `a = P + L_down * (-u)`、上端点 `b = P + L_up * u`：
    - 默认希望底端点贴近锚点 `P`（脚所在地面点）：`L_down` 取很小值（如 `0.01`，允许略低于锚点以覆盖贴地脚点），`L_up` 取到画面安全上边界（`0.05`）为止的长度（上限如 `0.75`），并保证总长度 ≥ `0.25`（远超 `validateGates` 的 0.12 下限），且所有坐标钳制在 `MIN_COORD..MAX_COORD`（`0.05..0.95`）。
    - 若向上延伸会超出 `0.95` 安全区（例如锚点本身就点在 0.90 高处），自适应缩短 `L_up` 并保留线段不越界。
  - 门线线段方向 `b - a` 平行于 `u` 且线段所在无限直线严格经过锚点 `P`（误差 ≤ 浮点精度）。
- **方向与顺序一致性**：派生后调用现有 `validateGates(gates, direction)` 检查 `LeftToRight` 要求 `startCenterX < finishCenterX` 等。若用户选的起点 X 在终点右侧（例如左右方向理解反了），不静默交换锚点，返回 `GateValidation` 警告并提示“起点位于终点右侧，请点抽屉方向交换或检查是否把起点/终点选反”；点击交换按钮时交换两个 `GroundAnchor` 重新派生并同步方向为匹配项（明确用户动作，不隐式改成绩方向语义）。
- **与 `SiteSetupViewModel` 衔接**：给 `SiteSetupViewModel` 新增最小方法 `applyDerivedGatePair(gates: GatePair, direction: RunningDirection)`（更新 `_uiState` 的 `gates`、`direction` 并用现有 `validateGates` 重算 `gateValidation`）。
- **共享角度调整原则（简化且几何严格）**：向导状态里始终保留 `startAnchor` 与 `finishAnchor` 两个 `GroundAnchor`；用户调“共享倾斜角度”时，**直接拿保存的两个原始锚点 + 新角度重新调 `deriveParallelGatesFromAnchors` 生成门线**再 `applyDerivedGatePair`，从而保证无论角度改成多少，两条线都严格平行且都严格穿过各自的锚点（避免绕中心旋转后直线偏离地面锚点）。用户在派生后再用 `startGateXField` 做单线横向微调属于其显式微调行为。

### 4.4 取消/确认/持久化链路衔接

- 切到 `ReviewGeneratedGates` 后，确认主按钮仍是 `setupPrimaryButton`（`SiteSetupScreen` 现有 `onDone(template)` 回调，`ImportSetup` 分支走现有的 `buildConfirmedImportedSnapshot` + `NonCancellable` 原子侧车/Room 同步 + `replaceCurrent(Analysis)` 链路，**不需要改数据库或快照协议字段**）。
- 在快照 JSON 增加可选 provenance 字段（默认 `null`）记录标定来源供追溯：`gateAnchorMethod: String? = null`（`"ManualFirstFrame"` / `"FootCrossingPositions"`）、`gateAnchorFrameTimestampsUs: List<Long>? = null`（两锚点所在参考帧的真实解码 PTS，仅作标定来源证据）。同步更新 `DraftConfigSnapshotCodec`、`resolveDraftMeasurement` canonical 与 `applyGateCalibrationToMeasurement` 保留逻辑（沿用本轮已建立的同步清单模式）。`qualityWarnings` 不因标定方法本身报警告。
- 确认页/快照提示文案显式写明：“门线位置取自脚经过地面标线的位置；成绩时间仍按骨盆中心过门线计算”。存储页恢复未完成草稿时照旧走既有兜底（未确认 `gatesVerified=false` 进真实帧标定）。

### 4.5 非固定机位与失败边界提示

- 抽屉向导卡固定一行提示：“跨参考帧取点需手机固定机位拍摄；跟拍、变焦或大幅移动的视频建议直接人工复核并谨慎使用。”不自动承诺手持运动补偿。
- 浏览参考帧解码失败时：保留当前已成功显示的画面与已设锚点，显示可重试错误提示，绝不把 `startAnchor`/`finishAnchor` 意外清空，也不崩溃。
- 方向建议按模板默认（当前模板左→右则默认左→右），不自动从单脚点猜测左右方向。

### 4.6 默认模式决策

- 为了用户切到导入历史视频时少一步操作，同时不破坏现有测试：
  - 路由 `ImportSetup` 从首页新导入进入时默认传 **`FootPathAnchor`（按跑动位置定线）** 还是 `DirectFirstFrame`？**选定默认 `FootPathAnchor`**，理由：本轮核心诉求就是解决无水瓶历史视频；有水瓶用户抽屉顶部一点即可切回“直接画线模式”，而首帧有水瓶时点水瓶位置同样可以直接在 `FootPathAnchor` 第一步取点（取水瓶位置同样适用！）。
  - 但 `SiteSetupScreen` 组件默认参数仍为 `DirectFirstFrame`，使现有 `ImportVideoSetupScreenTest` 与 `SiteSetupScreenTest` 的静态首帧测试完全不用改、不回归；`ImportSetup` 路由显式传 `FootPathAnchor`。

---

## 5. 功能设计二：足部关键点接入与单帧辅助（不训练新模型）

### 5.1 关键点来源（复用现有模型）

MediaPipe BlazePose 33 点在 `MediaPipePoseEngine.kt:36-41` 已全量遍历，只需在 `PoseObservation` 增加嵌套可选字段（默认 `null`，所有现有测试和构造调用无需改动）：

```kotlin
data class FootLandmarks(
    val leftAnkle: Point? = null,      // 27
    val rightAnkle: Point? = null,     // 28
    val leftHeel: Point? = null,       // 29
    val rightHeel: Point? = null,      // 30
    val leftFootIndex: Point? = null,  // 31
    val rightFootIndex: Point? = null, // 32
)

// PoseObservation 增加：
val feet: FootLandmarks? = null
```

- 与髋部一致：坐标为 0..1 归一化 upright 图像坐标；仅当 landmark `visibility` ≥ `0.5f` 时保留对应 `Point`（visibility 门槛常量化与 `MIN_HIP_VISIBILITY` 一致或独立命名 `MIN_FOOT_VISIBILITY = 0.45f`——选定与髋部一致 `0.5f` 并写入文档常量，单测覆盖低 visibility 丢弃）。若左右全部足部点都不可见，`feet` 为 `null` 或空对象均可，约定全 null 时返回 `null`。
- `MediaPipePoseEngine` 在 `detect` 中填充 `feet`；髋部 `confidence` 计算、轨迹关联、`CandidateFinder` 完全不变（足部字段**绝不参与**现有髋部轨迹与计时，只用于标定辅助候选）。

### 5.2 单帧检测器与现有 VIDEO 引擎隔离（按确认版复用：扩展 `MediaPipePoseEngine`）

- 现有 `MediaPipePoseEngine` 默认 `RunningMode.VIDEO` 且用 `VideoTimestampValidator` 强制时间戳严格递增，用户浏览参考帧乱跳不能直接复用 VIDEO 实例。
- **不新增独立检测器类**，直接给 `MediaPipePoseEngine` 构造函数加可选参数：
  `class MediaPipePoseEngine(context: Context, private val runningMode: RunningMode = RunningMode.VIDEO, private val numPoses: Int = 4) : PoseEngine`
  - `runningMode == VIDEO`：照旧用 `VideoTimestampValidator` 与 `landmarker.detectForVideo(image, timestampMs)`（默认行为零变化）；
  - `runningMode == IMAGE`：`builder.setRunningMode(RunningMode.IMAGE)`，调用 `landmarker.detect(image)`（无时间戳校验），多人 `setNumPoses(numPoses)` 与阈值 `0.5` 一致；
  - 两种模式都调用共用的 landmark 映射填充 `FootLandmarks`。
- 生命周期（由 `ImportFootAnchorWorkspace` 管理）：在用户第一次点击“标出脚部点”时惰性创建 `MediaPipePoseEngine(context, runningMode = RunningMode.IMAGE, numPoses = 4)`，页面 `DisposableEffect` dispose 时 `close()`（用 `OwnedResource`/remember holder 保证只 close 一次）；点击确认进入全量分析前也先关闭该 IMAGE 实例，保证主全量分析的 VIDEO MediaPipe 实例工作时内存中只有一份模型。

### 5.3 足部候选点与吸附逻辑（纯函数 JVM 可测）

`FootAnchorLogic.kt` 提供纯函数：

1. **把一帧的多人 `List<PoseObservation>` 展开成候选锚点列表 `List<FootCandidate>`**：
   - 每只可见脚最多提供 **2 个候选点**：
     - 首选 `Ankle`：对应 `leftAnkle`/`rightAnkle`（脚踝横向稳定性最好，立竖线看 X）；
     - 辅助 `FootBase`：当脚跟与脚尖同时可见时，取 `heel/foot_index` 在画面投影的中点或竖直投影点（供用户想选更靠脚底地面位置时使用）。
   - 每个 `FootCandidate` 记录：`x, y`（归一化）、`partLabel`（如“左脚踝”“右脚尖”）、`personSlot`（本次帧返回序号 0..3）、`stanceFlatnessScore`（纯几何：若脚跟和脚尖均可见，`|heel.y - footIndex.y|` 越小越接近脚掌水平放平，得分越高；缺数据时给中性分，不伪造）。
2. **吸附函数 `resolveFootAnchor(tapNorm: Point, candidates: List<FootCandidate>, maxSnapDistance: Float = 0.05f)`**：
   - 在全部候选点中找与 `tapNorm` 的欧氏距离最近者：若距离 ≤ `0.05f`（约为画面宽 5% 的吸附半径），返回 `SelectedAnchor(point = candidate.point, origin = "AutoFoot", footLabel = candidate.partLabel, snapped = true)`；
   - 若距离 > `0.05f`（用户刻意点在远离识别点的地方，例如识别错了或人要选地面标记），**返回用户手点坐标本身**，`origin = "ManualTap"`，`snapped = false`——绝不强行把用户点吸附到旁边别人的脚或错误点上。这条规则同时保证“纯手点零模型依赖也能用”。
3. **画面候选标注展示（非拾取态点击吸附预览）**：
   - 用户点击抽屉“标出脚部点（本帧检测）”后，在当前显示帧上画半透明小圆点（`FootCandidateOverlay` 画在 `VideoAspectFrame` 内，颜色用 `camera-ink`/`accent-teal` 区别于绿/珊瑚门线，半径 ~8dp，旁边小字标 `L踝`/`R踝`）；
   - 用户直接点画面脚部（可在拾取态下点）即可触发上述吸附；若想让用户能切换“用左脚还是右脚”，在抽屉同时列出检测到的候选按钮（如“候选 1：左脚踝 (x=32%, y=68%)”可点选直接设为当前步骤锚点），最多列前 6 个按位置排列，直观可选，不依赖小圆点精确触控。

### 5.4 明确不在第一版做的事

- 不做“必须先画两条斜地面线 → 全自动搜出两帧”的全自动链路；但 `DraftConfigSnapshot` 结构无需预留复杂几何字段，UI/状态机把 `GroundAnchor` 设计成通用 `Point + frameIndex + timestampUs`，后续加“用户画地面红线方程 + 全轨迹脚踝求交”时可直接复用输出两个 `GroundAnchor` 喂给同一个 `deriveParallelGatesFromAnchors`。
- 不做脚踝替换骨盆参与正式计时（PB 口径不变）。

---

## 6. 性能设计一：复核与浏览共用的快速帧会话（Seek + 合并队列 + 窗口缓存）

### 6.1 架构：单解码 worker + latest-wins 请求槽，消除 Mutex 排队追赶

新增 `SeekableFrameSession`（供 `ReviewFrameDecoderSession` 内部替换或复用，公开 `leaseFrame(targetFrameIndex): LeasedFrame?` 接口与现有调用方保持兼容，另增 `leaseFrameByIndexOrPts` 若需 PTS 对齐）：

- **内部单线程解码执行器**（专用单线程 `Executor` 或 `CoroutineScope(SupervisorJob() + Dispatchers.Default.limitedParallelism(1))`）串行拥有 `MediaExtractor` 和 `MediaCodec` 解码状态，外部任何协程不得并发直接调用同一 decoder。
- **请求合并（conflation）**：外部 `leaseFrame(target)` 提交目标到“当前待处理槽位”（Atomic 最新目标 + 唤醒信号），立即挂起等待结果。worker 每完成一个目标（或正在解码的过程中每解一帧检查是否有更新的请求覆盖当前槽位）就查看槽位：
  - 若槽位已变成更新的 `frameIndex`，**立即中止当前旧目标的解码过程**，直接处理最新目标（不在队列里排一串中间帧请求）；
  - 已经取消的旧调用方收到 CancellationException/跳过（外层 Compose `LaunchedEffect` 取消已处理 `binding.completeRequest` 的防串扰逻辑仍保留双保险）。
- **缓存命中优先**：worker 收到目标先查窗口缓存（`OwnedResourceCache` 已支持 lease 引用计数 `acquire`/`release`，命中缓存则 `refs+1` 不重复解码，也不回收正在显示的 Bitmap），命中立即返回（典型 0～5ms）。**任何路径都不执行 `cache.clear()` 来迁就回跳**。

### 6.2 解码器关键帧 seek 与“跳过帧不转像素”优化（锁定公开接口）

`CodecVideoFrameDecoder` 新增能力，保持 `VideoFrameDecoder.next(): VideoFrame?` 与既有行为不变：

- 构造改为 `constructor(file: File, startPtsUs: Long = 0L)`（默认 0 完全兼容所有现有调用）：`openVideoSource` 在选好轨道、`MediaCodec` configure/start 之前执行 `if (startPtsUs > 0) extractor.seekTo(startPtsUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)`。
- 新增两个公开预览方法（供 `ReviewFrameDecoderSession` 调用，P-A 与 P-B 以此签名为跨模块契约）：
  1. `fun skipNextFrame(): Boolean`：推进一次 codec 输入输出解码流程，对取出的非 `codecConfig` 输出 buffer **不 `decodeYuv`、不建任何 Bitmap**，仅 `releaseOutputBuffer` 并**照常调用 `sequencer.accept(bufferInfo.presentationTimeUs)` 更新序号与严格递增校验**；消费到一个真实呈现帧返回 `true`，遇到 EOF 返回 `false`。这样跳过的中间帧序号与全量 `next()` 完全一致。
  2. `fun nextPreview(maxWidth: Int): VideoFrame?`：解码并返回一帧 `VideoFrame(index = 经 sequencer 分配的连续序号, timestampUs = 真实 PTS, bitmap = 宽不超过 maxWidth 的 upright 小位图)`。位图由 `YuvToBitmapConverter` 新增的 `convertToArgbTarget` 纯函数**逆映射（含旋转与缩放）直采到小像素数组**一次 `setPixels` 生成，**不创建 1080p 中间位图，也不做二次缩放**。
  - `nextPreview` 的 `VideoFrame.close()` 释放小位图（`VideoFrame` 现有 `.close()` 回收 `bitmap` 逻辑直接复用），调用方拿到后 `vf.use { copy 或持有? }` 注意：`ReviewFrameDecoderSession` 放进 `OwnedResourceCache` 的是小位图，**不要在小位图上再 `copyScaledBitmap` 后立刻关 lease 导致复用回收**——沿用现有 `copyScaledBitmap(vf.bitmap, maxWidth)` 复制进缓存所有权也可（小图再 copy 仅约 2MB 拷贝一次，简单安全、保证缓存位图生命周期独立，第一版允许这一次小图拷贝以保证零 use-after-recycle 风险；或直接把 `vf.bitmap` 所有权从 `VideoFrame` 拆出交给缓存并避免 `vf.close()` recycle，实现时选后者更省但必须确保无二次回收，配测试验证）。

`YuvToBitmapConverter` 新增纯函数签名（P-A 实现并 JVM 测试）：
`fun convertToArgbTarget(y: YuvPlane, u: YuvPlane, v: YuvPlane, width: Int, height: Int, crop: YuvCropRect, outWidth: Int, outHeight: Int, rotationDegrees: Int, colorStandard: YuvColorStandard, colorRange: YuvColorRange, output: IntArray): IntArray`
- `rotationDegrees` 取源 `KEY_ROTATION` 归一化到 0/90/180/270（与现有 `orient` 顺时针旋转一致）；
- 目标尺寸 `(outWidth, outHeight)` 是旋转后的 upright 尺寸（90/270 时 `outWidth/outHeight` 相对 crop 宽高互换或按比例缩放）；
- 对目标像素 `(tx, ty)`（按像素中心 `(tx + 0.5)/outWidth * rotatedCropW - 0.5`）先按旋转反变换回未旋转 crop 内浮点坐标 `(sx, sy)`，**取最近邻像素**（`round(sx).coerceIn(...)`）读取 YUV 并调共用的单像素颜色换算函数；只写 `outWidth * outHeight` 个像素进 `output`（调用方复用 `IntArray`），零中间大图。用最近邻+中心对齐作为本轮确定规则，保证纯函数测试精确可断言。

### 6.3 窗口 LRU 缓存（字节预算，回跳不清空）

- 使用带引用计数 lease 的 LRU 缓存（复用 `OwnedResourceCache` 或轻量扩展支持字节预算 `maxBytes` 的兄弟类，保持 `OwnedResourceCache` 原签名兼容现有测试）：默认预算 **48MB**（960×540 ARGB 一张约 2.07MB，约可缓存 23 张；复核显示区在横屏壳内若取 maxWidth 960 已足够清晰；若缓存条目宽度固定 960，23 张覆盖约 23 帧滑窗，足以覆盖滑杆来回微调 10～20 帧范围）。
- 淘汰只按最久未使用 LRU 淘汰且跳过当前仍有外部 lease 引用（`refs > 1`）的 Bitmap——`OwnedResourceCache` 现有淘汰逻辑会在 `refs == 0` 时才释放位图，但 `entries.size > maxEntries` 会从 `entries` map 移除正在被 lease 的条目导致后续无法命中但原图不回收（安全）；字节预算版本保持同样“lease 未释放不 recycle 位图”的安全不变量。
- 对**连续往前顺序**解码（用户慢放看脚落地）：worker 沿当前解码器顺序逐帧推进最划算，每解出一帧更新缓存并把非 lease 中间帧（用户滑杆跳过的）及时回收，只缓存最近窗口内的帧。

### 6.4 `ReviewScreen` 拖动交互与无清屏原子换图

1. **滑杆事件区分“拖动中目标”与“解码请求”**：
   - `ReviewViewModel.seekToPosition` 继续立即更新 `currentFrame`（UI 帧号标签即时跟手）；在 `ReviewScreen` 的 `LaunchedEffect(viewModel.currentFrame)` 内对解码请求做**滑动窗口节流合并**：值变化后若处于连续快速变化（距上次请求完成 <40ms 且持续有变更）只发最新目标给 `SeekableFrameSession`（其内部槽位本身已 conflated，因此即使每个 `currentFrame` 都调 `leaseFrame`，旧协程取消 + 槽位覆盖也不会排队重解中间帧——**双重保险：以 `SeekableFrameSession` 内 conflated 槽位为主，Compose 侧仍保持简单直接调用 `leaseFrame` + 保留 lease 直到新 lease 到手**）。
2. **原子换图，不清屏闪烁**：
   - 修改 `ReviewScreen` 持有 lease 的顺序为**“先 `leaseFrame` 拿到新 lease 并完成 `binding.completeRequest` 成功绑定后，再释放旧 lease 并替换显示”**，请求期间旧图继续显示（不黑屏、不闪加载块），`topStatus` 或帧号旁显示轻量“对齐中…”小提示。
   - 配合调整 `ReviewFrameBindingState`（新增 `beginRequestKeepingOldDisplay` 或调整状态字段分离 `requestedFrame` 与 `lastDisplayed`）：
     - 画面展示：继续显示 `lastDisplayedBitmap`；
     - 动作安全：`canBindFrameActions = isFrameReady`（只有 `displayedFrame == requestedFrame` 即当前显示图已是对齐目标帧时才允许“设为起点/终点”），手指刚按下或拖动途中图未对齐时按钮短暂禁用（或视觉降透明），**绝不允许用旧图的 PTS 冒充新帧 PTS**。松手后帧到位立即恢复可用。现有 `ReviewFrameBindingState` 单元测试若断言 `beginRequest` 清空 `displayedFrame`，可保留原类方法语义不动，在 `ReviewDestination`/`ReviewScreen` 外层维护 `lastDeliveredLease` 显示位图与独立动作就绪判定（优先选不破坏现有单测的实现路径：保留 `ReviewFrameBindingState` 接口不变，把“保持上一张画面渲染”放在 Screen 的 `previousBitmap` 回退显示上，但动作按钮就绪仍用 `binding.canBindFrameActions` 与 `binding.displayedTimestampUs`，此时 `displayedTimestampUs` 在加载期间为 null，动作天然被拦截——同时满足“画面不断流 + 动作不误触”！检查现有 `ReviewScreen` 按钮 `enabled` 绑定是否含 `canBindFrameActions`/`displayedTimestampUs`：文档中列为实现前必查项，若原按钮仅检查 `frameBoundForActions` 或 `startUs != null` 需补上 `isFrameReady` 门控以守住证据原则）。这一点务必在实现时写明测试用例覆盖“加载未完成时点击设为起点不写入旧 PTS/禁用按钮”。

### 6.5 时间轴 PTS 快速索引（消灭全片解码读 PTS）

新增 `readVideoTimelineIndex(file: File): List<FrameTime>`（纯读取 `MediaExtractor`，不实例化 `MediaCodec`）：
- 遍历选中 `video/*` 轨 `sampleTime` 顺序收集，映射为 `FrameTime(frameIndex = ordinal, timestampUs = sampleTime)`。
- `SprintNavHost` `Review` 分支 `loadTimeline` 从 `decodeVideoTimelineTimestamps` 改为调用该快速索引（原函数保留但不再在复核进页路径使用）。
- **正确性校验**：若用快速索引作为 `ReviewViewModel.timeline` 帧号顺序，`leaseFrame(frameIndex)` 的帧号必须与解码器输出的 `VideoFrame.index` 对齐（`DecodedFrameSequencer` 从 0 顺序编号解码输出帧，`MediaExtractor` sample 顺序也是解码器输入顺序，正常 H.264 一一对应）。为防止极端编码有 B 帧重排或首帧偏移导致 `index` 错位：
  - 浏览/复核以 **PTS 对齐为金标准**：`SeekableFrameSession` 目标索引若按 extractor 序号给出，解码器 seek 到 `extractorPts[index]` 后用 `bufferInfo.presentationTimeUs >= targetPts`（或序号到达）选帧，并用实际解码出的 `timestampUs` 回写 `ReviewViewModel.setCurrentFrame(actualIndex, actualPts)`，且 `ReviewFrameBindingState.completeRequest` 用真实 `timestampUs`；加仪器/真机抽样测试验证“快速索引第 N 帧的 PTS == 顺序全解码第 N 帧 PTS”（可用真机一条现有训练视频在仪器测试外或脚本验证）。

---

## 7. 性能设计二：候选即时重算与全量分析提速

### 7.1 轨迹样本复用的候选即时重算（第一批，零精度风险）

纯函数 `recomputeCandidatesFromSamples(base: AnalysisResult, newGates: GatePair, distanceM: Double): AnalysisResult`：
- 用 `base.trackSamples`（真实 MediaPipe 姿态轨迹）跑：
  - `forward = CandidateFinder(newGates, distanceM).find(samples)`
  - `reverse = CandidateFinder(reversedGates(newGates), distanceM).find(samples)` 得到 `discardedReverseTrackIds`
  - `warnings = if (forward.isEmpty()) listOf("未找到完整候选") else emptyList()`（与 `SprintAnalyzer.kt:72` 保持一致）
  - 其余字段（`allTrackCount`、`trackSamples`、`frameTimeline`、`measuredFrameRate`）直接沿用 `base`（因为 `trackSamples`、`allTrackCount` 与门线无关；`measuredFrameRate` 只与 `frameTimeline` 有关）。
- 单元测试用 fake session 跑 `SprintAnalyzer.analyze(gatesA, dA)` 得 `base`，再用不同 `gatesB/dB` 分别跑“完整 `SprintAnalyzer.analyze`（同一组输入帧保证 MediaPipe 输出确定性）”与 `recomputeCandidatesFromSamples`，断言 `candidates`、`discardedReverseTrackIds`、`warnings` 完全一致（对真实 MediaPipe 不假设两次独立推理逐位相同，测试中用固定帧序列的确定性 stub `PoseEngine`）。

接入点与诚实边界：
- **能省的是什么**：第一次对某段视频的自动分析**仍需真实解码和 MediaPipe**（无法凭空知道轨迹）；省下的是**同一次会话中随后所有门线调整、分段距离调整、方向调整后的重算**（从几十秒变成几十毫秒级）。
- 接入流程：
  1. `AnalysisDestination` 或 `GateCalibrationWorkspace` 确认新门线后，如果 `DraftAnalysisSessionCache.get(videoPath)` 非空且包含 `trackSamples`（注意 cache key 当前只用 `videoPath`，需要额外确认缓存里 `trackSamples` 非空且对应同一段视频文件长度/mtime），直接对 controller 执行 `applyRecomputedCandidates(recomputed)`（在 `DraftAnalysisController` 新增纯内存方法更新 `state.result`、`candidates` 派生字段、选中候选逻辑沿用单候选自动选/多候选需手选、`phase = Success`），**不启动解码协程**。
  2. 抽屉或结果区保留显式按钮“完整重新分析（重新跑画面识别）”走原有 `startOrRetry` 全量重跑，满足用户怀疑识别质量或换环境重试的诉求。
  3. 进程重启/存储页重进导致内存 `trackSamples` 丢失时自动回退全量 `startOrRetry`（行为与现在一致，无回归）。

### 7.2 解码层直采缩小对全量分析的意义

- §6.2 的 YUV 直采输出目标尺寸（合并旋转逆映射）本身就是 `SprintAnalyzer` 提速的抓手：若姿态输入缩到目标宽（见 §7.3），直接由解码器在像素转换阶段产出小尺寸 upright 位图，省掉生成 1080p Bitmap + 旋转 Bitmap + 缩放 Bitmap 的三连分配。

### 7.3 全量分析流水并行与 MediaPipe 输入预缩小（流水并行随本轮实现并做同分辨率等价测试；预缩小参数经真机 A/B 门槛后决定默认值）

锁定 `SprintAnalyzer` 构造签名保持向后兼容：新增可选参数 `poseInputMaxWidth: Int? = null`（默认 `null` 不预缩小）。`AnalysisSession` 新增内部子接口 `PipelinedAnalysisSession : AnalysisSession`（提供 `fun nextDecoded(): VideoFrame?` 与 `fun analyzeFrame(frame: VideoFrame): AnalyzedFrame`），真实 `DecoderAnalysisSession` 实现该接口走有界队列流水并行；普通 `AnalysisSession`（含全部既有测试的 `FakeAnalysisSession`）继续走原顺序循环，保证 `InvalidatingAnalysisSession` 等既有测试不改即过。流水并行路径同样遵守“先消费/关闭当前帧、严格 FIFO 送 MediaPipe、onProgress 只在调用线程触发且末阶段为 `ComputingResult`、失败与取消时排空队列回收 Bitmap 并关闭 session”。

1. **解码与推理流水并行（不改变任何数学输入，纯并发调度收益）**：
   - 生产者协程（`Dispatchers.Default`）：循环 `decoder.next()` 解码出 upright 位图帧，按顺序放入容量 `capacity = 2` 的有界 `Channel<VideoFrame>`（`Channel` 的 `send` 提供背压挂起，生产者最多领先 2 帧，内存峰值可控）；channel 内传递的是所有权转移（消费者 `frame.use {}` 负责关闭回收，取消时对 channel 里剩余未消费帧逐个 `close()` 防泄漏）。
   - 消费者协程（单线程串行）：按 FIFO 顺序 `channel.receive()`，调用同一实例的 `MediaPipePoseEngine.detect(frame)`（内部 `RunningMode.VIDEO` 顺序与 `VideoTimestampValidator` 严格递增完全不变），并更新 `TrackAssembler` 和 `frameTimeline`（都只在消费者单线程写，无并发写冲突）。
   - 取消：任一协程抛异常或外部取消时，`coroutineScope` 取消两子协程，`channel.cancel()`，解码器关闭、生产者不再解码、消费者不再推理；`MediaPipePoseEngine` 由外层 `.use {}` 在统一 `finally` 中关闭一次。`DraftAnalysisFlowViewModel.startOrRetry` 已有 `ioScope.ensureActive()` 和 `MediaPipePoseEngine(context).use {}` 模式，替换进 `SprintAnalyzer` 或提供 `analyzeParallel` 内部实现并保持对外 `analyze` 签名不变（`onProgress` 回调切回主/UI 线程执行保证 Compose state 安全）。
   - **门槛**：MediaPipe 输入分辨率保持原尺寸时，并行前后产出的 `trackSamples` 坐标与 `CandidateFinder` 结果应严格一致（仅推理输入顺序相同），用真机同视频对比验证帧数、轨迹数、候选 PTS 一致，并记录全量耗时对比。
2. **MediaPipe 输入预缩小（需 A/B 精度验收，参数不达标不默认启用）**：
   - 在解码侧产出的 upright Bitmap 上用单次 Matrix `postScale` 缩到目标宽度（候选档位 `1280` 和 `960` 宽，横屏即 1280×720 或 960×540），再送 `pose.detect`。输出坐标是 0～1 归一化，后续所有逻辑无需修改。
   - **真机验收门槛（写进验证报告，不过门槛不默认开）**：用用户 3 条不同源训练视频对比原尺寸 vs 1280 vs 960：
     - 解码总帧数一致；
     - 匹配轨迹上髋部归一化坐标差折算回 1920 像素的中位数与 P95（目标 P95 ≤ 2px 于 1920 宽）；
     - 自动候选 `startUs`/`finishUs` 与原尺寸差异（报告绝对毫秒差，结合 30fps 一帧 33ms 判断差异是否远小于人工复核帧粒度）；
     - 若 960 超标而 1280 达标，默认取 1280；都超标则保持原尺寸只享受流水并行和直采优化。

### 7.4 候选置信度 `min` 过敏问题（本轮不改行为，仅记录）

`CandidateFinder` 取全程 `confidences.min()` 导致一帧单髋即整趟强制复核。本轮**明确不改** `CandidateFinder` 行为与测试，保持低置信分流口径稳定；仅在验证报告中记录为后续待确认优化项。

---

## 8. 测试与性能验收计划

### 8.1 JVM 纯函数单测（JUnit4，无 Robolectric）

- `ImportAnchorGeometryTest`：
  - `θ=0°` 与任意角度（如 5°、-4°）下，`deriveParallelGatesFromAnchors` 生成的两条门线**方向相同**（平行）且 `signedSide` 在各自锚点处约为 0（验证直线严格过锚点而非中点近似）；
  - 坐标全部在 `0.05..0.95`、长度 ≥0.12，满足 `validateGates` 几何部分；方向左右顺序冲突时不静默交换并给出提示；交换锚点后顺序匹配。
- `FootAnchorLogicTest`：
  - 构造不同 visibility 的 `FootLandmarks` 经纯转换函数过滤（低 visibility 丢弃）；
  - 多个人多个脚候选中吸附到离 `tap` 最近者；距离 > `0.05` 时不强行吸附返回手点坐标（`ManualTap`）；`origin` 字段如实记录。
- `TrackCandidateRecomputerTest`：固定 `PoseEngine` 输入序列跑 `SprintAnalyzer` 对比直接 `CandidateFinder` 重算，多个不同 `GatePair`/`distanceM` 下 `candidates`、`discardedReverseTrackIds`、`warnings` 完全相等。
- `SeekConflationLogicTest`（把“当前待处理目标槽 + 是否仍在解码”抽成纯状态机）：连续提交 `[10, 20, 30, 25]` 时中间过期目标被跳过、只处理最新目标，已完成的旧目标回调不影响新目标；回退不清空缓存窗口决策纯逻辑测试。
- `YuvScaledConvertTest`：用合成小尺寸 YUV plane（例如 8×8 YUV 纯色/棋盘格，旋转 90°/180° 后输出 4×4），断言 `convertCropToTarget` 输出尺寸、旋转方向与 `YuvToBitmapConverter` 全尺寸后 Matrix 旋转结果对齐（像素误差在色度采样允许范围内），且边界 crop 不越界。
- 快照新字段 `gateAnchorMethod` / `gateAnchorFrameTimestampsUs` codec round-trip 与 canonical/标定保留测试。

### 8.2 Compose / 仪器测试（vivo X100，`useSurfacePreview = false`）

- 扩展 `ImportVideoSetupScreenTest`（或新测试类）：
  - `DirectFirstFrame` 模式保持现有测试断言（默认 5m、无权限 Banner/镜头项、确认回调）；
  - `FootPathAnchor` 模式下：抽屉含参考帧浏览控件（`importBrowsePrevFrame`、`importBrowseNextFrame`、`importBrowsePlayPause`、`importBrowseSlider`、快捷 `importJumpFirstFrame`），`startGate`/`finishGate` 仍 `assertIsDisplayed()`，`setupPrimaryButton` 抽屉开关位置不变；
  - 测试传入 `staticPreviewFrame` 与可控“参考帧提供器/模拟帧加载回调”（将参考帧加载逻辑抽成可注入参数或测试 hook，使 Compose 测试不依赖真实视频文件）点击下一步切换步骤；开启拾取态后点击 `importAnchorPickOverlay` 在对应位置设置 `startAnchor`、再设 `finishAnchor`，验证自动派生出两条平行竖线并进入 `ReviewGeneratedGates`，点 `setupPrimaryButton` 回调拿到对应派生门线快照/模板。
  - `setupPrimaryButton` 在角度或两点未齐导致门线校验失败时禁用，成功后可用。
- `ReviewFrameBinding` 动作安全测试：构造请求未完成状态，断言 `canBindFrameActions == false`，画面回退显示旧 Bitmap 时“设为起点/终点”不会写入未对齐帧的时间。
- 现有 `ReviewScreenTest`（如有）、`SiteSetupScreenTest`、`HomeScreenTest` 全量回归。

### 8.3 vivo X100 性能基线与优化后测量（写入验证报告）

用用户相册两条不同长度真实训练视频（短条约 4s，长条约 20～38s）测量：
1. **全量分析总耗时**：优化前基线 vs 流水线并行后（若做预缩小再附 1920/1280/960 三档 A/B）；同时记录实际解码帧数一致。
2. **改门线/改距离重算耗时**：从点确认新门线到候选页更新（轨迹缓存命中时）——预期从“全量分析耗时”降到 <0.5s（目标毫秒级纯计算 + UI 帧）。
3. **复核页进页时间轴加载耗时**（模拟清掉缓存后进入复核）：记录从进入到滑杆可用耗时，验证不再全片解码生成 Bitmap。
4. **滑杆拖动出图延迟**：脚本或测试注入模拟拖动序列（跨段跳 50% → 20% → 50%，以及连续左右来回微调），记录从 `currentFrame` 变更到 `binding.displayedFrame == currentFrame`（画面实际对齐目标帧）的延迟 P50 / P95，与优化前同序列对比（目标：缓存命中微调 <50ms，跨段 seek P95 <300～500ms 视视频关键帧间隔而定，如实报实测值）。
5. **内存与泄漏**：连续拖动/切帧 200 次观察 `dumpsys meminfo com.sprint` 或 Android Profiler/Heap 峰值无持续增长，`OwnedResourceCache.activeEntryCount()` 不超上限，无泄漏 MediaCodec 实例（`dumpsys media.player` 或 logcat codec release 检查），退出复核/标定页后无残留解码协程。
6. **合规复查**：合并 Manifest 与 APK 无 `INTERNET`/`ACCESS_NETWORK_STATE`，模型 SHA-256 未变，`clean testDebugUnitTest assembleDebug assembleDebugAndroidTest` 全绿，直接 `am instrument` 全量 0 失败，vivo SOP（`install -r`、不 UTP、测后恢复 `stay_on` 与旋转）严格执行。

---

## 9. 分阶段实施边界（供后续拆计划）

### 第一批：参考帧标定 + 复核拖动提速 + 轨迹重算（全部零计时口径改变）

1. 数据与纯逻辑：`PoseObservation.FootLandmarks` 接入（髋部路径零行为变化）、`ImportAnchorGeometry`、`FootAnchorLogic`、`TrackCandidateRecomputer`、快照 provenance 字段。
2. 解码与时间轴：`CodecVideoFrameDecoder` 起始关键帧 seek 与非目标帧不产 Bitmap 跳过、`YuvToBitmapConverter` 目标尺寸逆映射直采、`readVideoTimelineIndex` 替代复核全片解码读 PTS。
3. `SeekableFrameSession`（单 worker conflated + 字节预算窗口 LRU 缓存）与 `ReviewScreen` 原子换图不清屏 + 动作帧就绪保护；同时供导入参考帧浏览复用。
4. `ImagePoseFrameDetector`（`RunningMode.IMAGE` 隔离实例，离开标定页释放）+ `SiteSetupScreen` 的 `FootPathAnchor` 模式 UI（抽屉浏览卡、两步锚点卡、共享角度、拾取层在 `VideoAspectFrame` 内、足部候选圆点标注）与 `ImportSetup` 路由接线。
5. `AnalysisDestination` / `DraftAnalysisController` 接入轨迹样本缓存命中时的即时候选重算（保留“完整重新分析”全量兜底）。

### 第二批：全量自动分析流水并行与预缩小（需精度 A/B 验收后合并）

1. `SprintAnalyzer` 解码生产 + 单消费者 MediaPipe 推理的有界 Channel 流水并行（同分辨率下结果等价性验证）。
2. MediaPipe 输入预缩小真机三档 A/B 对比，达 §7.3 精度门槛才设默认宽度，否则保留原尺寸。
3. 可选的候选置信度窗口分位优化（单独确认后实施）。

---

## 10. 主要风险与应对

| 风险 | 影响 | 应对设计 |
|---|---|---|
| 历史视频非固定机位（手持跟拍/变焦），两帧取点不在同一坐标系 | 跨帧锚点偏离导致门线偏 | 抽屉固定明示“需固定机位”；手持机位建议直接人工复核；不承诺运动补偿 |
| 足部关键点受运动模糊/深色鞋裤影响抖动或漏检 | 自动标出脚点偏移或候选为空 | 吸附半径上限 0.05 超出回退手点；候选列表可直选；始终支持纯手点；脚踝 X 优先于脚尖 |
| `RunningMode.IMAGE` 检测器与全量分析 VIDEO 引擎同时驻留导致内存峰值高或冲突 | 标定页切分析 OOM 或状态污染 | 两实例完全分开；IMAGE 检测器惰性创建并在进入分析前/页面 dispose 时关闭；`@Synchronized` 串行调用 |
| 快速 `MediaExtractor` 时间轴索引与特殊编码解码输出帧序错位 | 滑杆帧号与画面 PTS 偏移 | 始终以实际解码帧 `timestampUs` 回写显示与动作（`ReviewFrameBindingState` 绑定真实 PTS）；真机抽样核对索引第 N 项与顺序解码第 N 帧 PTS 相等 |
| 有界 Channel 流水并行取消时残留已解码未消费 Bitmap | 内存泄漏 | Channel 所有权约定 + `finally` 排空并 `close()` 队列内剩余 `VideoFrame`，外层 `use` 统一关闭引擎与 decoder |
| 轨迹复用即时重算误用旧视频/旧模型轨迹 | 结果对应错视频 | 缓存绑定 `videoPath` 受管私有文件（一经创建不覆写）+ 记录文件长度/`lastModified` 校验，进程销毁自动回退全量 |
