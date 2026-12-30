# SprintLab 导入训练视频测速 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [x]`) syntax for tracking.

**Goal:** 首页新增“导入视频”入口，从手机相册导入既有训练视频，在横屏模板设置式界面基于视频第一帧确认分段起终点门线（默认 5m 分段）后直接自动分析，并复用候选、人工选帧与正式保存流程；FPS 按真实 PTS 解析，成绩日期归属视频创建时间（训练时间）。

**Architecture:** SAF `OpenDocument` 选片复制到 App 私有 `files/videos/<draftId>.mp4`，先落 `INCOMPLETE` 草稿（`gatesVerified=false`）保护恢复能力；新增横屏路由 `ImportSetup` 复用 `SiteSetupScreen` 的静态首帧模式，确认后同步持久化 `gatesVerified=true` 快照与 Room 协议列并 `replaceCurrent(Analysis)`。`RecordEntity.createdAtEpochMs` 直接承载训练时间（无 Room schema 迁移）；新增 `DraftConfigSnapshot` 可选 provenance 字段记录来源。帧率用 PTS 时间戳估算，与计时插值同样基于真实 PTS。

**Tech Stack:** Kotlin、Jetpack Compose、Material3、Room（version 2，仅加 DAO 查询）、SAF (`ActivityResultContracts.OpenDocument`)、MediaExtractor/MediaCodec、JUnit4、AndroidX Test、Compose UI Test。

---

## 执行规则

- 设计规格：`docs/superpowers/specs/2026-12-29-import-video-analysis-design.md`。
- 主 agent 负责文档同步、文件边界划分、集成审查、统一构建与 JVM 测试、vivo 真机验证和状态文档更新。
- 实现子任务按互不重叠文件边界并行；子任务**不得运行 Gradle、不得安装 APK、不得执行 Git 写操作**（遵守 `AGENTS.md` 第 5、9 节）。子任务先写测试再写最小实现，未运行的测试如实报告“未运行”。
- 主 agent 统一执行干净构建与 JVM 测试，子任务声称未运行的测试不得写成通过。
- 不执行 `git commit`、`git push`、`git reset`、`git rebase`。

### Task 1：文档落盘与规范同步（主 agent）

**Files:**
- Create: `docs/superpowers/specs/2026-12-29-import-video-analysis-design.md`
- Create: `docs/superpowers/plans/2026-12-29-import-video-analysis.md`
- Modify: `AGENTS.md`（第 8 节横屏列表与 `ImportSetup` 约定）
- Modify: `docs/DESIGN-visual.md`（第 5 节导入首帧标定与首页次级导入按钮说明）

- [x] 写设计文档和实施计划。
- [x] `AGENTS.md` 横屏集合加入 `ImportSetup`，记录静态首帧复用契约与新增 testTag。
- [x] `DESIGN-visual.md` 记录首页“导入视频”为次级描边按钮、导入首帧标定沿用深色全屏壳与右侧唯一珊瑚圆钮。

### Task 2：纯逻辑与数据层（子任务 A，K3.1 Pro）

**Files（仅允许改这些，不碰 NavHost / Screen / 测试 UI 文件）:**
- Create: `app/src/main/java/com/sprint/analysis/VideoTimingProbe.kt`
- Create: `app/src/main/java/com/sprint/data/VideoCreationTime.kt`
- Create: `app/src/main/java/com/sprint/data/ImportedVideoImporter.kt`
- Modify: `app/src/main/java/com/sprint/data/DraftConfigSnapshot.kt`
- Modify: `app/src/main/java/com/sprint/data/SprintDatabase.kt`（仅 DAO `@Query` + Repository 接口所需声明，version 保持 2）
- Modify: `app/src/main/java/com/sprint/data/SprintRepository.kt`
- Modify: `app/src/main/java/com/sprint/analysis/SprintAnalyzer.kt`（`AnalysisResult` 增 `measuredFrameRate`）
- Create/Modify 对应 JVM 测试：`app/src/test/java/com/sprint/analysis/VideoTimingProbeTest.kt`、`app/src/test/java/com/sprint/data/VideoCreationTimeTest.kt`、`app/src/test/java/com/sprint/data/DraftConfigSnapshotTest.kt`、导入快照纯函数测试、fake `RecordDao` 的 `SprintRepository` 测试（若现有 `SprintRepositoryTest` 用 fake 实现 `RecordDao`，新增接口方法需同步补齐 fake，允许改 `app/src/test/**/SprintRepository*Test.kt` 内的 fake）。

- [x] `estimateMeasuredFrameRateFromTimestampsUs`（纯函数）+ `probeImportedVideo(File)`（`MediaExtractor` sampleTime 扫描，标称 FPS/时长/upright 尺寸/旋转）。
- [x] `Mp4MvhdCreationTimeReader`（`RandomAccessFile`/字节数组接口，seek 跳大 box，v0/v1，1904 epoch→Unix ms）+ 文件名时间解析 + 四级优先级回退 + 合理窗口校验 + lastModified 秒/毫秒归一（时间相关纯函数 JVM 可测，不依赖 Android 类在 JVM 中执行）。
- [x] `DraftConfigSnapshot` 新增 5 个可选字段，codec 与 canonical、`applyGateCalibrationToMeasurement` 全部保留；旧 JSON 兼容。
- [x] `RecordDao` / `SprintRepository` 增 `updateDraftMeasurementConfig`（仅 `status != 'CONFIRMED'`，同步 `target/runUpCm/distanceMm/configSnapshotJson` 并回读校验）。排查 `app/src/test` 与 `app/src/androidTest` 中所有 `RecordDao` 手动实现/fake，若是接口新增方法有默认抛错实现可不破坏编译；优先给 DAO 方法只加 `@Query`（抽象方法），同步修复所有实现它的 fake（`RecordDao` 实现方在 `androidTest` 也要找出来补齐）。
- [x] `SprintAnalyzer` `AnalysisResult` 增 `measuredFrameRate: Double? = null` 并填充（保持 `actualFrameRate` 原行为）。
- [x] `ImportedVideoImporter`：SAF 元数据读取、staging 复制与空间检查、`VideoStore.finalizeVideo`、首帧解码可读验证（`ReviewFrameDecoderSession.leaseFrame(0L)`）、probe、训练时间解析、初始快照（默认 5m、`gatesVerified=false`、`reason="ImportedVideo"`、provenance 字段）写侧车+建 `INCOMPLETE` 草稿（`createdAtEpochMs=训练时间`）；失败只清理未绑定成功的私有临时/副本文件，不碰原文件。提供确认门线时的纯函数 `buildConfirmedImportedResolved(base: ResolvedDraftMeasurement, state: SiteSetupUiState, ...)` 或在纯 Kotlin 文件提供快照更新函数供 NavHost 调用。
- [x] 自审并报告修改文件清单、新增测试名和未运行声明。

### Task 3：UI 静态首帧复用与路由接线（子任务 B，K3.2 Flash 或 K3.1 Pro）

**Files（仅允许改这些；不碰 Task 2 的数据/分析文件，也不改 androidTest 共享测试文件以免冲突）:**
- Modify: `app/src/main/java/com/sprint/ui/ShootingOrientation.kt`
- Modify: `app/src/main/java/com/sprint/ui/setup/SiteSetupScreen.kt`
- Modify: `app/src/main/java/com/sprint/ui/SprintNavHost.kt`
- Modify: `app/src/main/java/com/sprint/ui/analysis/AnalysisScreen.kt`（仅第 538 行帧率文案用 `measuredFrameRate` 优先）
- Modify: `app/src/main/java/com/sprint/ui/result/ResultScreen.kt`（仅第 614 行 `actualFps` 用 `measuredFrameRate ?: actualFrameRate`）

- [x] `SprintDestination.ImportSetup(draftId, videoPath, siteId?, entryId)` + codec `"IS|..."` + round-trip + 横屏 policy。
- [x] `HomeScreen` 增 `onImportVideo: () -> Unit = {}` 与 `homeImportVideoButton`（放在 `homePrimaryCta` 下、`HomePbSection` 上方；空态同样提供），另加可选参数 `importStatusMessage: String? = null`、`importInProgress: Boolean = false`（默认参数保证现有测试源码调用兼容；状态文案 tag `homeImportStatus`）。
- [x] `Home` 分支注册 `rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument())`（`arrayOf("video/*")`），调 `ImportedVideoImporter`（IO 协程），维护导入中/错误状态；成功后 `navigate(ImportSetup(...))`。
- [x] `SiteSetupScreen` 增 `staticPreviewFrame: Bitmap? = null` 与 `staticPreviewMeta: StaticPreviewMeta? = null`（参数默认 null 时现有逻辑零变化）；静态模式关相机副作用、不 PixelCopy、`VideoAspectFrame` 内 `Image` + `GateOverlay` 对齐、抽屉按设计裁剪并展示视频信息卡 tags、分段距离默认由 VM 传 `5.0` 显示 `5`、确认回调 `onDone(template)` 不 `upsertSiteTemplate`。
- [x] `ImportSetup` 分支加载草稿/侧车与首帧（`ReviewFrameDecoderSession` lease 生命周期安全释放）、构造 `SiteSetupViewModel`（`viewModel(key=...)`，`initialTemplate` copy `distanceMeters=5.0`、`referenceImagePath=null`）、渲染 `SiteSetupScreen(useSurfacePreview=false, ...)`；确认后持久化校准快照+Room 协议/JSON 同步（回读校验），一致后 `replaceCurrent(Analysis(...))`，失败显示可读错误不启动分析。
- [x] 自审 Composition 生命周期（协程取消、Bitmap/lease 回收、抽屉覆盖）、testTag 兼容，报告修改文件与未运行声明。

### Task 4：测试补齐与本地干净构建（主 agent）

**Files:**
- Modify: `app/src/test/java/com/sprint/ui/ShootingOrientationTest.kt`
- Modify: `app/src/test/java/com/sprint/ui/SprintNavHostTest.kt`
- Modify: `app/src/androidTest/java/com/sprint/ui/HomeScreenTest.kt`
- Modify: `app/src/androidTest/java/com/sprint/ui/SiteSetupScreenTest.kt`（或新建 `ImportVideoSetupScreenTest.kt`）
- Modify/Create: `app/src/androidTest/java/com/sprint/data/` 下 DAO 测试（若已有 `SprintDatabaseTest` 或 Repository 仪器测试则就近扩展）

- [x] 补齐 JVM 路由 round-trip、横屏集合测试。
- [x] 补齐 Compose 测试：首页导入按钮与顺序、静态首帧模式无权限 Banner/无镜头项、默认 `segmentDistance=5`、视频信息卡 tag、抽屉开关圆钮位置不变、确认回调 `distanceMeters=5.0`。
- [x] 执行 `./gradlew.bat clean testDebugUnitTest assembleDebug assembleDebugAndroidTest --console=plain`（日志写 `build/import-video-build.log`，检查真实退出码，禁止 `| tail`）。
- [x] 解析 `app/build/test-results/testDebugUnitTest/*.xml` 汇总 tests/failures/errors/skipped，0 失败才进入装机。
- [x] 核对合并 Manifest 与 APK 权限不含 `INTERNET`/`ACCESS_NETWORK_STATE`，模型 SHA-256 未变。

### Task 5：真机验证、审查与收尾（主 agent）

- [x] 规格符合性与代码质量审查（可用 `kimi-code/k3.1-pro` 子任务只读审查）。
- [x] vivo X100 SOP：`adb devices -l` 确认序列号 → 亮屏 + `svc power stayon true` + `wm dismiss-keyguard` → `adb install -r` 主 APK 与测试 APK（超时 ≥150s，一次装齐，绝不 uninstall/UTP）→ 直接 `am instrument` 跑全量或目标测试集并按 `INSTRUMENTATION_STATUS_CODE` 汇总。
- [x] 真实训练视频 SAF 导入端到端走查（横屏、首帧非黑、默认 5m、门线拖动、自动分析推进、PTS 实测 FPS、候选/人工选帧/复核/保存正式成绩、记录日期=训练时间、相册原视频未变）；抽测 `orientation=90` 样本。
- [x] 恢复手机状态（`svc power stayon false`、`accelerometer_rotation=1`、`user_rotation=0`），清理残留 `app_process`。
- [x] 证据存 `docs/validation/evidence-2026-12-29-import-video/`，写 `docs/validation/2026-12-29-import-video.md`，更新 `docs/PROJECT_STATUS.md`（新 APK SHA-256、测试数字、已验证与待复测清单）。
