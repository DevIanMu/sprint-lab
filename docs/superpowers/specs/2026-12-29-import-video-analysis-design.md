# SprintLab 导入训练视频测速设计

日期：2026-12-29
状态：已实施并通过本地与 vivo X100 真机验证（见 `docs/validation/2026-12-29-import-video.md`）
范围：首页导入口、SAF 视频导入与私有副本、横屏视频首帧门线标定、PTS 实测帧率、视频创建时间归属、与既有自动分析/候选/复核/正式成绩链路衔接

## 1. 背景与目标

现场 A/B/C 跑道实测安排在两天后的训练中，但手机相册里已有不少同场地训练视频。本轮增加“导入视频”能力，让用户用既有训练视频提前验证自动关键帧识别、候选过滤与人工选帧，同时让导入视频产出的成绩带上训练发生的时间，而不是导入或确认的时间。

目标：

1. 首页在“开始测试”（实时拍摄）之外提供次级入口“导入视频”，不破坏首页唯一珊瑚色主按钮原则。
2. 导入后进入横屏工作区，复用模板设置（`SiteSetupScreen`）的门线拖动、端点微调、数值精调、方向与协议编辑能力；背景改为视频第一帧真实解码画面。
3. 分段距离默认 5m，可调整；用户确认门线后把门线快照与协议写入草稿并立即开始完整视频自动分析。
4. 后续候选选择、反向排除、人工选帧（`ReviewScreen`）、结果保存与实时拍摄完全一致。
5. 视频帧率由视频 PTS/元数据解析得出并如实展示，不依赖场地模板中配置的 60/120fps 拍摄请求值。
6. 正式成绩、历史、趋势和 PB 的日期归属到视频创建时间（训练时间）。

## 2. 已核实的现状与真机元数据证据

### 2.1 代码现状

- 门线模型只有 `GatePair(start, finish)` 两条线，即“分段起点/终点”；没有中间分段门线列表。`distanceMeters` 是成绩换算距离输入，`runUpMeters`/`decelMeters` 属于协议元数据。
- 计时精度来自真实解码 PTS：`CodecVideoFrameDecoder` 读取 `presentationTimeUs` 并严格递增排序，`CandidateFinder` 用相邻帧髋部位置对过线时刻做 PTS 线性插值。因此帧率标称值不影响计时公式本身，但影响界面展示和帧间隔预期。
- `CodecVideoFrameDecoder.actualFrameRate` 当前只返回 `MediaFormat.KEY_FRAME_RATE`（容器/格式头标称帧率）；`SprintAnalyzer` 已收集完整 `frameTimeline: List<FrameTime>`（真实帧号+PTS）。
- `AnalysisDestination` 在 `resolved.gatesVerified == true` 时自动执行 `startOrRetry`；`gatesVerified == false` 时强制进入竖屏 `GateCalibrationWorkspace`，且 `startOrRetry` 自身也拒绝未验证门线。
- `SiteSetupViewModel` 提供完整的门线拖动/端点拖动/X% 微调/角度微调、方向交换、协议修改和 `validateGates` 校验。`SiteSetupScreen` 使用 `CameraSingleScreenShell` 全屏沉浸壳 + `GateOverlay` + 右侧抽屉 + 右侧珊瑚圆钮 `setupPrimaryButton`。
- `TemplateConfirmScreen.onConfirm` 回调无模板参数且 NavHost 会重新从模板库读取 `dest.site` 后跳转 `Capture`，不适合直接承接离线视频；因此复用 `SiteSetupScreen`（`onDone: (SiteTemplate) -> Unit` 能拿回当前编辑后的协议与门线状态对应的模板）。
- `VideoStore` 把视频收归到 `files/videos/<id>.mp4`，只管理该目录内安全命名的直接子文件。`OrphanCaptureRecovery` 只扫描 `files/captures/capture_*.mp4`。
- `RecordEntity.createdAtEpochMs` 已存在，且：
  - `SprintRepository.createDraft(..., createdAtEpochMs)` 支持显式传入；
  - `SprintRepository.confirm` / `ResultSaveController.save` 对已有草稿只更新 `status/startUs/finishUs/speedMps/updatedAtEpochMs` 等字段，**不覆盖 `createdAtEpochMs`**；
  - 历史列表、同协议历史、趋势点、PB 同速 tie-break 排序和首页 PB 日期、历史卡片/详情“创建时间”、存储页日期全部读取 `createdAtEpochMs`。
  - 因此把草稿的 `createdAtEpochMs` 设为视频创建时间即可让正式成绩自动归属训练日期，**不需要 Room schema 迁移（保持 version 2）**。
- 注意两个既有读取优先级陷阱：
  1. `resolveDraftMeasurement` 计算协议距离时优先读 `draft.runUpCm` / `draft.distanceMm`（Room 列），再看快照 JSON；只更新快照 JSON 不同步 Room 协议列会导致抽屉改距离后失效。
  2. `ResultSaveController.save` 会比对 `existing` Room 行的协议与 `request.protocol`，不一致会拒绝 `confirm`。
  因此确认门线时必须同时原子语义地同步侧车快照 JSON 和 Room 非正式草稿行的 `target/runUpCm/distanceMm/configSnapshotJson`。

### 2.2 vivo X100 真机相册抽样实测（2026-12-29）

设备：`10ADBX01L30024E`（V2309A / PD2309），`DCIM/Camera` 共 605 个 MP4。只读抽样结果：

| 文件 | MediaStore `date_taken` | `mvhd` `creation_time` 换算北京时间 | 文件修改时间 | 轨道/帧率特征 | `orientation` |
|---|---|---|---|---|---|
| `video_20261228_191406.mp4` | `0` | `2026-12-28 19:13:33`（UTC `11:13:33Z`） | `2026-12-28 19:13` | 1.766s，53 帧，`stts` delta 2970/3060 @ timescale 90000，均值 30.01fps | 0（1920×1080） |
| `video_20261226_123003.mp4` | `0` | `2026-12-26 12:30:44`（UTC `04:30:44Z`） | `2026-12-26 12:30` | 38.666s，1162 帧，`stts` delta 2995/2986/3004 等交替，均值 30.05fps | 90（存储 1920×1080） |

结论：

1. **不能依赖 MediaStore `date_taken`**：这批 vivo 相机 MP4 的 `date_taken` 为 0。
2. **MP4 `mvhd` `creation_time` 是可靠的 UTC 秒**（1904-01-01 纪元），减 `2_082_844_800` 秒得到 Unix UTC 秒，用本地时区 `ZoneId.systemDefault()` 格式化即为正确北京时间。vivo 的 `mvhd` 写入时刻接近封装/收尾时刻，与文件名起始时刻相差约 0.5–1 分钟内，格式化到分钟（`HH:mm`）一致。
3. **样本含 VFR 约 30fps**：`KEY_FRAME_RATE` 即使给 30，帧间隔也有 33.0ms/34.0ms 抖动；用 PTS 时间跨度估算的平均帧率才是真实可验证的数值。
4. **样本含旋转元数据 90°**：`CodecVideoFrameDecoder` 已按 `KEY_ROTATION` 用 `Matrix.postRotate` 旋转成 upright 位图，门线坐标和 MediaPipe 输入都在同一 upright 坐标系。竖幅视频（如旋转后 1080×1920）放进横屏工作区时需按比例居中显示，不能拉伸铺满或让门线叠层越出视频边界。

## 3. 总体流程与状态机

```text
首页（竖屏，唯一珊瑚主按钮“开始测试”）
  └─ 次级按钮「导入视频」（tag: homeImportVideoButton）
       ↓ SAF OpenDocument("video/*")（取消则不动作）
  IO 协程复制并预检（首页显示导入中状态 homeImportStatus，禁止重复发起）
    1. 读取 SAF displayName / lastModified
    2. 复制到 files/import_staging/import_<draftId>.mp4
    3. VideoStore.finalizeVideo(draftId, staging) → files/videos/<draftId>.mp4
    4. ReviewFrameDecoderSession 解码首帧验证可读；MediaExtractor 扫描 sampleTime 探测 PTS 帧率
    5. 解析视频创建时间（mvhd → 文件名 → SAF lastModified → 导入时间兜底）
    6. 写侧车快照（gatesVerified=false, reason="ImportedVideo", 默认分段 5m）
       + createDraft(createdAtEpochMs = 训练时间) + markIncomplete(draftId)
       ↓ 成功（任一步失败：只清理本次未绑定成功的私有临时/副本文件，原视频绝不动）
  导入首帧标定 ImportSetup（横屏 SensorLandscape）
    背景 = 视频首帧 upright 位图（VideoAspectFrame 等比居中）
    叠层 = GateOverlay（起点绿/终点珊瑚，可拖整线、拖端点）
    默认分段距离 = 5m；初始门线/方向/助跑/减速沿用当前选中场地模板（无模板用默认）
       ↓ 点击右侧珊瑚确认圆钮 setupPrimaryButton（门线几何+方向校验通过）
  持久化门线确认快照（gatesVerified=true）+ 同步 Room target/runUpCm/distanceMm/configSnapshotJson
    侧车与 DB 回读核对一致后才 replaceCurrent(Analysis(draftId, videoPath, siteId))
       ↓（Analysis 与实时拍摄一致为竖屏锁定；Back 回首页，不回旧标定页）
  自动分析（完整视频逐帧解码 + MediaPipe + 轨迹分离 + 正向/反向候选）
    → 单候选/多候选选择/人工选帧 ReviewScreen（横屏）→ ResultScreen 保存正式成绩
    → createdAtEpochMs 保持训练时间，进入历史、趋势与同协议 PB
```

关键不变量：

- **门线验证**：落地草稿 `gatesVerified=false`、`INCOMPLETE`；只有用户在导入视频真实首帧上点击确认并持久化成功后才变为 `gatesVerified=true`。`gatesVerified` 只是进入分析的门槛，结果保存仍沿用 `ResultSaveController` 的低置信度必须复核、协议一致、起终点顺序和 `CONFIRMED` 不可覆盖检查。
- **退出与恢复**：在 `ImportSetup` 按返回键回首页，草稿保留为 `INCOMPLETE` 且 `gatesVerified=false`，视频与侧车保留；存储页该草稿的“继续分析/复核”进入既有 `Analysis`，因 `gatesVerified=false` 自动进入真实帧门线标定兜底，不会卡死或丢视频。
- **原视频安全**：相册原文件只通过 SAF 只读流读取一次，从不写入、移动或删除。测试或导入失败清理也只针对 App 私有 `files/import_staging/` 和本次新建的 `files/videos/<draftId>.mp4`（且仅在与未确认草稿绑定安全时走 `VideoStore` 规则），绝不删除相册原文件。

## 4. 首页与横屏导入标定界面设计

### 4.1 首页（遵循 `docs/DESIGN-visual.md`）

已有场地时卡片顺序：

```text
测速                                                       设置

当前场地
标准跑道 · 5m 分段
助跑 30m · 减速 20m
60fps · 方向 左→右

[ 开始测试 ]              ← 唯一珊瑚色主按钮，tag homePrimaryCta

[ 导入视频 ]              ← 次级描边按钮，tag homeImportVideoButton（高度 ≥44dp，整宽）

同条件最佳（PB）           ← tag homePbSummary
...

[ 更换场地 ]              ← tag homeChangeSiteButton
```

- 导入按钮放在 `homePrimaryCta` 与 `HomePbSection` 之间：既紧邻实时拍摄入口表达两种入口并列，又保持既有 `ctaTop < pbTop < changeSiteTop` 位置断言成立。
- 无场地空态同样在“创建场地并标定”下方提供“导入视频”（导入不强制先建场地模板）。空态不显示 PB 和“更换场地”的既有规则不变。
- 导入进行中在卡片内显示状态文本（`homeImportStatus`，如“正在复制并读取视频…”），禁用导入按钮防并发；失败显示错误文案（含“相册原视频未改动”）。

### 4.2 复用 `SiteSetupScreen` 的静态首帧模式

给 `SiteSetupScreen` 增加可选参数（默认 `null` 时与现有实时相机标定行为完全一致）：

- `staticPreviewFrame: Bitmap? = null`：非空时进入静态帧预览模式。
- `staticPreviewMeta: StaticPreviewMeta? = null`：数据类包含 `displayName`、`createdAtText`、`fpsText`、`resolutionAndDurationText`、`sourceNote` 等预格式化字符串。

静态帧模式契约：

1. **相机副作用隔离**：不调用 `bridge.sync` 连接相机，`useSurfacePreview` 传 `false`，不弹相机权限请求、不渲染 `PermissionBanner`、不执行 `PixelCopy` 参考帧捕获、不显示 `ReferenceImageOverlay`（模板 `referenceImagePath` 也置空）。
2. **等比画面对齐**：
   - `previewContent` 根 Box 保持 `Modifier.fillMaxSize().background(SprintColors.CameraCanvas)`（保证 `previewArea` 全屏测试不回归），内容居中放 `VideoAspectFrame(bitmap.width, bitmap.height)`。
   - 在 `VideoAspectFrame` 子 Box 内叠放 `Image(bitmap.asImageBitmap(), contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())` 与 `GateOverlay(..., modifier = Modifier.fillMaxSize(), editable = true)`。
   - 这样 0..1 归一化门线坐标在画面任意位置都与分析时解码位图坐标系 1:1 对应。
3. **主控与 testTag**：沿用壳的左上角返回 `setupBackButton`（或既有 backTag）与 `drawerToggle`，右侧唯一 `CameraConfirmCircleButton`（tag `setupPrimaryButton`，`enabled = state.gateValidation.isValid`）。抽屉内字段沿用 `startGateXField`/`finishGateXField`、`segmentDistance`（默认显示 `5`）、`runUpDistance`、`targetMaxSpeed`、`toggleDirection`、`startGate`、`finishGate` 等既有 tag。
4. **抽屉裁剪**：静态模式只保留：
   - 视频信息卡（`importVideoInfoCard`）：文件名、训练时间及其来源标签（`importVideoCreatedAtText`）、实测帧率（`importVideoFpsText`）、分辨率与时长、提示“将分析完整视频；请确认起终点对应实际卷尺距离”。
   - 门线数值微调（既有 `GateNudgeRow` ×2）。
   - 测试目标与距离协议（`targetGeneral`/`targetMaxSpeed`/`runUpDistance`/`segmentDistance`/`decelDistance`）。导入模式隐藏“场地名称”输入框以免误解为新建场地模板（或保留均可，确认时不写模板库——为简洁隐藏）。
   - 方向（`toggleDirection`）。
   - 隐藏：三级准备/窗口时间（离线分析整段解码，窗口秒数不限制分析长度）、镜头切换、拍摄帧率选择、相机状态与权限 Banner。
5. **确认页 topMeta / topStatus**：
   - `topMeta`：`"${distance}m · ${fpsText}"`（例如 `5m · 30.0fps`）。
   - `topStatus`：`"导入视频首帧 · 拖动门线对齐分段起终点 · $dirText"`。
6. **VM 与旋转恢复**：`ImportSetup` 分支用 `viewModel(key = "import-setup-${dest.entryId}") { SiteSetupViewModel(...) }` 创建 ViewModel；旋转（如传感器横屏正反切换）后 VM 保留、已拖动的门线不丢失。

## 5. 路由、返回栈与方向

新增目的地：

```kotlin
data class ImportSetup(
    val draftId: String,
    val videoPath: String,
    val siteId: String? = null,
    override val entryId: String = UUID.randomUUID().toString(),
) : SprintDestination
```

- `ShootingOrientation.kt`：`is ImportSetup -> true`，映射 `SensorLandscape`；非横屏锁定集合不变。方向仍只在 `SprintNavHost` 顶层 `DisposableEffect` 管理。
- `encodeDestination` 编码为 `"IS|${entryId}|${draftId}|${nullable(videoPath)}|${nullable(siteId)}"`（字符串用既有 Base64 URL-safe helper），`decodeDestination` 用 `parts.getOrNull(n)` 解析并支持 round-trip。
- 确认门线成功后用 `replaceCurrent(Analysis(...))` 替换 `ImportSetup`，避免从 `Analysis` 返回时退到已消费的标定页。返回键在 `Analysis` 沿用既有 `onExit` 行为（回到首页）。

## 6. FPS 解析与展示规则

### 6.1 纯函数估算

新增纯 Kotlin 函数 `estimateMeasuredFrameRateFromTimestampsUs(timestampsUs: List<Long>): Double?`：

- 少于 2 个时间戳直接返回 `null`。
- 取相邻差值 `dt = t[i] - t[i-1]` 中 `dt > 0` 的样本，计算间隔中位数 `medianDt`；过滤超出 `[0.5*medianDt, 2.5*medianDt]` 的异常间隔（排除长暂停/丢帧段），对保留区间累计 `Σdt` 与对应间隔数 `k`，返回 `k * 1_000_000.0 / Σdt`。
- 若过滤后无有效间隔，退回全部正间隔的 `(count)/(Σdt)`；总跨度 ≤0 时返回 `null`。
- 纯 JVM 测试覆盖：精确 30/60fps CFR、vivo 2970/3060 ticks 交替 VFR（≈30fps）、个别丢帧间隔不被拉低、空表/单帧/非递增输入返回 null 或合理回退。

### 6.2 导入探测与完整分析后校准

- 导入复制完成后 `probeImportedVideo(file: File)` 用 `MediaExtractor`：
  - 找到第一条 `video/*` 轨，读取 `KEY_FRAME_RATE`（标称，可空）、`KEY_DURATION`（us，可空）、`KEY_WIDTH/KEY_HEIGHT`、`KEY_ROTATION`（默认 0，归一 0..359）。
  - 只调用 `extractor.sampleTime` 与 `extractor.advance()` 扫描样本 PTS（不读取像素/样本数据，开销很小），上限为前 60 秒或前 3000 个样本；把样本时间（乘 1000 转 us，注意 `MediaExtractor.sampleTime` 单位是 us）交给上述纯函数估算 `measuredFps`。
  - upright 宽高：旋转角 %180 != 0 时宽高互换；帧尺寸优先以首帧解码 `Bitmap.width/height` 再校验（两者比例一致）。
- `SprintAnalyzer` 保留现有 `actualFrameRate`（`session.actualFrameRate`，保护既有单测对 59.94 的断言），在 `AnalysisResult` 新增 `measuredFrameRate: Double? = null`，用完整 `frameTimeline.map { it.timestampUs }` 计算。
- UI 展示：
  - 导入标定页：优先显示 `measuredFps`（四舍五入到 1 位小数展示，如 `30.0fps（PTS实测）`；若只有 `KEY_FRAME_RATE` 则显示 `30fps（标称）`）。
  - 分析成功卡片：优先 `measuredFrameRate`（`%.2f fps`），回退 `actualFrameRate`。
  - 保存结果：`ResultSaveRequest.actualFps` 传 `cachedAnalysis?.measuredFrameRate ?: cachedAnalysis?.actualFrameRate`，沿用 `ResultSaveController.enrichSnapshot` 写入快照 `actualFps`，历史详情“实际分析帧率”同步受益。

## 7. 视频创建时间解析与成绩时间归属

### 7.1 MP4 `mvhd` 解析器（纯 JVM 可测）

新增 `Mp4MvhdCreationTimeReader`：

- 输入抽象为按位置读取字节的接口，提供 `RandomAccessFile` 实现与 `ByteArray` 测试实现；**只读 box 头，遇到大 `mdat` 直接 seek 跳过**，因此 `moov` 在文件尾部的 MP4 也只需几次 seek，不把几百 MB 视频读入内存。
- 解析顶层 atom 找 `moov`（处理 `size==1` 的 64 位 `largesize` 与 `size==0` 延展到 EOF；非法 `size < header` 立即中止），在 `moov` 子 box 中找 `mvhd`。
- `mvhd` version 0：version/flags 4 字节后 `creation_time: UInt32`（大端）；version 1：`creation_time: UInt64`（超过 Long 上限视为无效）。
- 转 epoch ms：`(creationSec - 2_082_844_800L) * 1_000L`（避免整数溢出先检查范围）。
- 合理性窗口：`2010-01-01T00:00:00Z`（`1_262_304_000_000L`）至 `nowMs + 48h`，拒绝 1904 零值、1904 附近伪值、未来离谱值。

### 7.2 回退优先级与来源标签

`resolveVideoCreatedTime(...)` 纯函数（传入 `mvhdEpochMs`、`fileName`、`safLastModifiedRaw`、`nowMs`）按顺序选择：

1. `mvhd` 合理值 → `source = "mvhd"`，展示来源文案“文件头创建时间”。
2. 文件名时间戳：支持 `yyyyMMdd_HHmmss`、`yyyyMMdd-HHmmss`、`yyyyMMddHHmmss`（如 vivo 的 `video_20261226_123003.mp4`），按本地时区 `ZoneId.systemDefault()` 解析并校验同一合理窗口 → `source = "filename"`，文案“文件名时间”。
3. SAF `DocumentsContract.Document.COLUMN_LAST_MODIFIED`（查询 `contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE, DocumentsContract.Document.COLUMN_LAST_MODIFIED), null, null, null)` 获得；若值 `< 100_000_000_000L` 按秒处理乘 1000，否则按毫秒）合理值 → `source = "lastModified"`，文案“原文件修改时间”。
4. 兜底 `nowMs`（导入时刻）→ `source = "importFallback"`，文案“导入时间（未识别到创建时间，请核对）”，并向快照 `qualityWarnings` 写入一条明确提示，绝不伪装成精确训练时间。

所有分支都记录精确到毫秒的 `videoCreatedAtEpochMs`（来源毫秒精度是什么就存什么，不人为截断伪造精度）。

### 7.3 快照 provenance 字段与历史展示

`DraftConfigSnapshot` 新增可选字段（默认 `null`，不影响旧 JSON 解码与现有构造调用）：

- `videoCreatedAtEpochMs: Long? = null`
- `videoCreatedAtSource: String? = null`
- `sourceVideoName: String? = null`
- `videoDurationUs: Long? = null`
- `nominalFps: Double? = null`

必须同步修改三处构造点，确保任何标定/解析转换都不丢这些字段：

1. `DraftConfigSnapshotCodec.encode` / `decode`（key 名与字段名一致，Long/Double 按既有 `Number` 规则读写）。
2. `resolveDraftMeasurement` 的 `canonical = DraftConfigSnapshot(...)`。
3. `applyGateCalibrationToMeasurement` 的 `updatedSnapshot = DraftConfigSnapshot(...)`（从 `previous` 继承新字段）。

`HistoryScreen` 详情现有“创建时间：yyyy-MM-dd HH:mm:ss · 修改时间：…”会自动显示训练时间（`createdAtEpochMs`）；草稿在确认保存时 `updatedAtEpochMs` 记为实际确认/修改时间。首页 PB 与历史列表的 `formatFriendlyDateTime` 也自动使用训练日期。

## 8. 导入器事务与回滚边界

新增 `ImportedVideoImporter`（Android 文件/内容解析层，核心纯逻辑拆为可 JVM 测函数）：

1. 生成 `draftId = UUID.randomUUID().toString()`。检查 `VideoStore` 可用空间：若 SAF `OpenableColumns.SIZE` 已知且大于可用空间（或剩余不足源大小+64MB 余量），直接报错且不写半成品。
2. 在 `files/import_staging/` 创建 `import_<draftId>.mp4`，用 `contentResolver.openInputStream(uri)` 缓冲复制并累计字节数；0 字节或 IOException 则删除 staging 并报错（原视频未动）。
3. `videoStore.finalizeVideo(draftId, staging)` 移动到 `files/videos/<draftId>.mp4`。此后 staging 目录如空可删。
4. 解码首帧验证可读（`ReviewFrameDecoderSession(videoPath).leaseFrame(0L)` 用后即释放）+ `probeImportedVideo` + `Mp4MvhdCreationTimeReader` + SAF 元数据解析创建时间。
5. 组装初始 `DraftConfigSnapshot`：
   - `siteId = selectedTemplate?.id ?: "imported_video"`（非空；协议字段在快照中显式写全，不依赖回退 site 距离）
   - `target = selectedTemplate?.target ?: TestTarget.MaxSpeed`
   - `runUpMeters`（默认 30）与 `runUpCm`、`distanceMeters = 5.0` 与 `distanceMm = 5000` 成对一致
   - `decelMeters`（默认 20）、`direction`（默认 `LeftToRight`）
   - `gates = selectedTemplate?.gates ?: defaultGatePair()`、`gatesVerified = false`（显式！）
   - `reason = "ImportedVideo"`、`fps = measuredFps?.roundToInt() ?: nominalFps?.roundToInt()`、`actualFps = measuredFps ?: nominalFps`
   - `videoWidth/videoHeight` 为 upright 尺寸，及上述 provenance 字段和 `qualityWarnings`（仅当创建时间走兜底时加入提示）。
6. 写侧车 `configStore.write(draftId, json)` → `sprintRepo.createDraft(protocol, videoPath, json, id = draftId, createdAtEpochMs = videoCreatedAtEpochMs)` → `sprintRepo.markIncomplete(draftId)`。
7. 若第 5–6 步任一步抛异常：删除侧车、`videoStore.deleteOwnedFile(videoPath)` 删除本次新建的私有受管副本（相册原文件完好），向上抛出可读错误供首页展示。

确认门线时（NavHost `ImportSetup` `onDone`）：

1. 基于当前 `SiteSetupUiState` 构造 `protocol = ProtocolKey(state.target, (state.runUpMeters*100).roundToInt(), (state.distanceMeters*1000).roundToInt())` 和 `ResolvedDraftMeasurement` base（`gates = state.gates`、`direction = state.direction`、`runUpCm/distanceMm` 与 protocol 一致）。
2. 调 `applyGateCalibrationToMeasurement(base, state.gates, frameLoaded = true, nowEpochMs = maxOf(System.currentTimeMillis(), prevSnapshotUpdatedAtMs))`；内部已做 `validateGateCalibrationForSave`，失败返回 null 则不继续。
3. 将返回快照中的 `fps`/`actualFps` 更新为探测到的实测值（保留导入 provenance 字段），编码 JSON。
4. 写侧车 `configStore.write(draftId, json)`；若成功，调用新增的 `sprintRepo.updateDraftMeasurementConfig(draftId, target.name, runUpCm, distanceMm, json)` 同步 Room 非正式行并回读；两者都成功且内容一致后才 `replaceCurrent(Analysis(...))`。任何失败都在标定页显示错误并保留草稿/视频供重试。

## 9. 新增 DAO/Repository 方法（无 schema 变更）

`RecordDao` 增加：

```kotlin
@Query("UPDATE records SET target = :target, runUpCm = :runUpCm, distanceMm = :distanceMm, configSnapshotJson = :configSnapshotJson WHERE id = :id AND status != 'CONFIRMED'")
suspend fun updateDraftMeasurementConfig(id: String, target: String, runUpCm: Int, distanceMm: Int, configSnapshotJson: String): Int
```

`SprintRepository.updateDraftMeasurementConfig(id, protocol: ProtocolKey, configSnapshotJson: String)` 执行后回读 `byId(id)` 并校验行存在、字段等于传入值（未更新或已是 `CONFIRMED` 不一致则返回 null/抛错由调用方判定）。数据库版本保持 `2`，不新增列。

## 10. 测试与验收计划

### 10.1 本地 JVM（JUnit4）

- `VideoTimingProbeTest`：CFR、VFR（2970/3060）、含单段暂停、少于 2 帧回退。
- `VideoCreationTimeTest`：mvhd version 0/1、`moov` 位于尾部、`size==1` 64 位 size、`size==0`、UTC 换算毫秒、1904 零值/超未来拒绝；文件名三种模式解析；四级优先级回退；lastModified 秒/毫秒归一。
- `DraftConfigSnapshotTest` 扩展：新增字段 encode/decode round-trip、旧 JSON（无新字段）解码兼容、canonical 与 `applyGateCalibrationToMeasurement` 保留 provenance 字段。
- `SprintNavHostTest` 扩展：`ImportSetup` codec round-trip（含中文/特殊字符 `siteId`）。
- `ShootingOrientationTest` 扩展：`ImportSetup` 属于横屏 `SensorLandscape` 集合，其余路由不变。
- 快照/导入协议构建纯函数测试：默认 `distanceMm=5000`、`gatesVerified=false`、协议 runUp/distance/target 成对一致。

### 10.2 仪器测试（vivo X100，直接 `am instrument`）

- `HomeScreenTest`：新增导入按钮点击回调、`homePrimaryCta` 仍是唯一珊瑚主 CTA、既有 PB 顺序断言保持通过。
- `SiteSetupScreenTest`（或新增 `ImportVideoSetupScreenTest`）：`useSurfacePreview = false` + `staticPreviewFrame`（`Bitmap.createBitmap` 纯色/渐变图）+ `staticPreviewMeta`，验证：
  - 不显示相机权限 Banner 与镜头切换（`cycleLensButton`）；
  - 打开抽屉后 `segmentDistance` 默认值为 `5`、存在 `importVideoInfoCard`/`importVideoFpsText`/`importVideoCreatedAtText`；
  - `previewArea` 全屏、`startGate`/`finishGate` 无滚动直接 `assertIsDisplayed()`；
  - 抽屉开关前后 `setupPrimaryButton` 位置不变；
  - 点击 `setupPrimaryButton` 回调的 `SiteTemplate.distanceMeters == 5.0`。
- Room 内存库 DAO/Repository 测试：`updateDraftMeasurementConfig` 同步 `DRAFT`/`INCOMPLETE` 行的协议列和 JSON，拒绝修改 `CONFIRMED` 行。

### 10.3 真机端到端（既有训练视频）

- 从首页进入 SAF 选真实训练视频 → 横屏首帧标定（首帧截图非黑、默认 5m、门线可拖）→ 确认进入自动分析（真实帧数推进、展示 PTS 实测 FPS）→ 候选/人工复核 → 保存正式成绩。
- 验证保存记录 `createdAtEpochMs` 对应本地训练日期（与该视频 mvhd 时间一致），历史卡片/详情和首页同协议 PB 日期显示训练日期，详情实际分析帧率与 PTS 实测一致。
- 抽测 `orientation=90` 样本确认竖幅首帧在横屏壳内等比居中且门线对齐。
- 验证相册原视频仍存在且大小/mtime 未变；测试产生的临时记录按应用内确认流程清理或明确汇报保留。
- 无计时灯参照时只报告自动与人工选帧一致性，不宣称绝对测速精度。

## 11. 明确边界

- 本需求不引入多中间分段门线，不改 `CandidateFinder` 候选算法，不改 `ReviewScreen` 选帧交互，不做视频转码。
- 不保证支持容器非 MP4 或设备不支持硬解的编码（如部分特殊 HEVC/10bit 变体）：首帧解码探测失败即如实报错且不创建草稿，原视频不动；若分析中途解码失败，沿用既有分析失败保留视频与草稿逻辑。
- 长合集视频若包含多趟完整跑动，当前一草稿对应一成绩、每轨迹最多一候选；确认页提示导入单趟清晰视频或自行挑选目标视频，不在本轮做多段自动切分。
- 若用户视频为慢动作变速导出（播放 PTS 已被拉慢），PTS 计出来的是视频播放时间而非物理实时，本轮不做慢动作倍率反推（界面与文档不做超出证据的精度承诺）。
