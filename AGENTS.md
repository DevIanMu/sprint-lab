# Sprint 项目 Agent 工作指南

本文件是给后续接手本项目的 AI Agent 的稳定工作规范。**易变的当前进度、最新 APK 哈希、手机已验证与待复测项不要写死在本文件里**，统一维护在 `docs/PROJECT_STATUS.md` 和最新验证报告中，避免两处不一致。

## 1. 项目概览与必读顺序

- **SprintLab**（桌面显示名 `app_name = SprintLab`，包名/applicationId 仍为 `com.sprint`）是一款原生 Android 单手机短跑分段测速 App。核心能力：固定场地与二维门线标定、行进间协议（默认 30m 助跑、5/10m 分段、减速余量）、三级准备/窗口时间、Camera2 录像、MediaCodec 解码 + MediaPipe 姿态估计、多人轨迹与候选选择、门线验证、逐帧复核与即时重算、同协议 PB 与历史、草稿与异常恢复、存储清理。启动图标源 SVG 与生成脚本在 `docs/design/icon/`（改图标后运行 `python docs/design/icon/generate_icons.py` 重生成各尺寸 PNG 与自适应/单色层资源）。
- 工作区已是 **Git 仓库**，远端为 GitHub 私有仓库 `https://github.com/DevIanMu/sprint-lab`（主分支 `main`）。在功能验证通过的节点做提交以保留可回退基线；但 Agent 与子任务**未经用户明确要求，不要执行 `git commit`、`git push`、`git rebase`、`git reset` 等写历史或远端操作**，也不要把 `build/`、`.gradle/`、`.kotlin/`、`local.properties` 等已忽略目录强制加入版本管理。
- 新对话或新接手任务先按顺序阅读：
  1. `docs/PROJECT_STATUS.md`（当前阶段、最新 APK 位置/哈希、未验证清单）
  2. 最新的 `docs/validation/` 真机验证报告（例如 `2026-12-29-x100-device-test.md`，含 X100 实机踩坑和重连 SOP）
  3. 视觉与交互标准：`docs/DESIGN-visual.md`（视觉唯一标准）与已确认原型 `prototype/sprint-flow/Sprint Flow Demo.html`
  4. 产品与方案规格：`docs/superpowers/specs/2026-12-28-sprint-speed-app-design.md`
- 若修改了本文件或项目规范文档中描述的结构、命令、规则，同步更新对应文档。

## 2. 平台与技术栈

- 平台已明确固定为**原生 Android**（不要改做网页、小程序或跨平台方案）。使用 `mobile-app-building:android-app-building` skill；创建或修改可见 UI/交互时加载 `app-ui-theme` 并严格对齐 `docs/DESIGN-visual.md`。
- 版本与配置（见 `app/build.gradle.kts`、`gradle/libs.versions.toml`）：
  - Gradle `8.11.1`、AGP `8.9.1`、Kotlin `2.0.21`、KSP `2.0.21-1.0.28`、JDK/JVM target `17`
  - `compileSdk = 34`、`targetSdk = 34`、`minSdk = 30`、`namespace/applicationId = "com.sprint"`、version `0.1.0`
  - Compose BOM `2024.10.01`、Material3、Room `2.6.1`、DataStore Preferences `1.1.1`、Coroutines `1.8.1`、MediaPipe `tasks-vision 0.10.32`
  - 测试：JVM 单测**只有 JUnit 4.13.2**（无 Robolectric/Mockito/MockK）；仪器测试用 `AndroidJUnitRunner` + `androidx.test` + `ui-test-junit4` + Espresso。

## 3. 硬性产品与架构约束（改动不得违背）

1. **纯本地离线、零网络**：不依赖账号和后端。`AndroidManifest.xml` 中 `INTERNET`、`ACCESS_NETWORK_STATE` 用 `tools:node="remove"` 移除，相关 datatransport 调度组件也已移除。**合并 Manifest 与 APK 中不得重新引入 `INTERNET` / `ACCESS_NETWORK_STATE`**（构建或加依赖后应复查合并清单与 APK）。
2. **证据与诚实原则**：不伪造解码百分比、成绩或帧时间戳；成绩来自真实帧 PTS 插值与已知距离。自动测速百分比用真实阶段和已处理帧数表达。
3. **完整窗口录像**：人员正向、反向或局部经过都保留在完整窗口录像中，绝不因人员经过提前停录；轨迹在跑后本地分析分离。
4. **门线验证与候选规则**：起点/终点门线必须经本次快照确认（`gatesVerified`）才允许保存正式成绩/更新 PB。反向经过者不生成有效候选；正向快速候选不能仅凭方向认定为本人，多候选需用户选定；低置信度需复核。
5. **PB 与历史**：草稿不影响 PB 与历史；PB 只来自同协议（目标类型、助跑距离、分段距离等）`CONFIRMED` 正式记录；查询异常必须显式报告「不可比较」，不能伪装成「无历史/无 PB」。更改起终点后即时重算并保留人工复核标记。
6. **数据与视频安全**：默认保留唯一视频副本，异常取消/退出/分析失败也不删原视频；受控视频删除要有明确确认且不删受保护草稿边界；清理临时文件前确认文件归属。
7. **MediaPipe 模型**：`app/src/main/assets/pose_landmarker_lite.task`（SHA-256 `59929e1d1ee95287735ddd833b19cf4ac46d29bc7afddbbf6753c459690d574a`），不要误删或替换未验证模型。
8. 代码风格贴合周边现有 Kotlin/Compose 代码与命名；默认少写解释性代码注释；行为改变时同步更新旧注释、docstring 和相关 `AGENTS.md`/文档说明。不要未经确认新增依赖。

## 4. 源码与测试结构

```text
app/src/main/java/com/sprint/
  MainActivity.kt                  入口 Activity（持有 compose setContent）
  ui/SprintNavHost.kt              全部页面路由、backStack、rememberSaveable 状态恢复、方向统一控制
  ui/ShootingOrientation.kt        默认横屏路由判断纯函数（Setup/Confirm/Capture/Review）
  ui/theme/SprintTheme.kt          视觉 Tokens（颜色、字体、尺寸、圆角）
  core/measurement/                纯逻辑几何门线、PTS 成绩计算、协议/时间覆盖、候选与过滤（JVM 重点覆盖）
  core/session/                    录像窗口状态机（准备/录像/停止，人员经过不停）
  camera/                          Camera2 探测/选择/控制器/CapturePipeline/MediaRecorder/固定帧率策略
  analysis/                        MediaCodec 解码器（CodecVideoFrameDecoder）、YUV 转换、MediaPipe 引擎、轨迹与分析器
  data/                            Room 数据库与迁移、Repository、DataStore 设置、配置快照、VideoStore、文件与存储清理
  ui/setup/ ui/capture/ ui/analysis/ ui/review/ ui/result/ ui/history/ ui/settings/
  ui/components/                   CameraSingleScreenShell（全屏沉浸壳 + 右侧单圆形主钮 + 右侧抽屉）、CameraPreviewSurface、公共组件
app/src/main/assets/pose_landmarker_lite.task
app/src/test/java/com/sprint/       纯 JVM 单测（结果 XML 在 app/build/test-results/testDebugUnitTest/）
app/src/androidTest/java/com/sprint/ 仪器测试与 Compose UI 测试（app/build/outputs/apk/androidTest/）
```

## 5. 构建与测试（Windows + Git Bash 环境）

工具链在插件独立目录（`adb` 不在默认 PATH），每次新开 Bash 先设置环境：

```bash
export JAVA_HOME='C:\Users\youyu\.android-app-building\toolchain\jdk-17'
export ANDROID_HOME='C:\Users\youyu\.android-app-building\toolchain\sdk'
export PATH="$JAVA_HOME/bin:$ANDROID_HOME/platform-tools:$PATH"
ADB="$ANDROID_HOME/platform-tools/adb.exe"
```

- 标准干净构建与 JVM 测试：
  ```bash
  ./gradlew.bat clean testDebugUnitTest assembleDebug assembleDebugAndroidTest --console=plain
  ```
- 只跑 JVM 测试：`./gradlew.bat testDebugUnitTest --console=plain`。
- JVM 单测结果统计：解析 `app/build/test-results/testDebugUnitTest/*.xml` 的 `tests/failures/errors/skipped`（不要只看 Gradle 输出是否 BUILD SUCCESSFUL 而忽略具体数字）。
- **Bash 纪律（实测踩坑）**：
  - **严禁用 `./gradlew ... | tail` 掩盖 Gradle 退出码**（管道默认返回 `tail` 的 0，导致构建失败被当成成功并继续跑旧 APK）。正确做法：`./gradlew ... > build/xxx.log 2>&1; RC=$?`，非 0 时打印日志错误并 `exit $RC`；或使用 `set -o pipefail`。
  - **`Edit` 文件与构建必须在不同轮次串行执行**，不要在同一并行工具块里同时 `Edit` 某源码和 `Bash` 运行 Gradle 编译它（构建会跑在写入之前）。同理不要并行两个同一项目的 Gradle 构建任务。
  - Git Bash 操作带 `/sdcard/...` 等远端路径的 adb 参数时加 `export MSYS_NO_PATHCONV=1`，或直接用 Python `subprocess.run([adb, ...])` 传参数列表（推荐 Python，完全避免路径转换与引号被多层 shell 吞掉）。

## 6. 真机测试规则（vivo X100 重点，详细 SOP 见最新验证报告）

**任何真机操作前先 `adb devices -l` 确认设备连接与序列号**（曾经用过的 vivo X100 序列号是 `10ADBX01L30024E`，换机或重连后先用 `devices -l` 重新确认，所有命令显式带 `-s <serial>`）。用户可能手动确认安装弹窗，也可能中途拔线暂停任务：

1. **禁止频繁安装/反复编译试探**：vivo 每次 `adb install` 都可能弹人工安装确认框，用户需要手动点「允许」；弹窗超时会报 `INSTALL_FAILED_ABORTED: User rejected permissions`。每轮先改完、本地编译通过后一次安装到位，`install` 超时给足时间（如 150s），装前亮屏 `wm dismiss-keyguard`。
2. **绝不用 `adb uninstall` 卸载主包**（清数据且丢失 vivo 权限配置）：只用 `adb install -r` 覆盖安装。
3. **不要使用默认 UTP `./gradlew.bat connectedDebugAndroidTest`**：它会携带 `uninstall_after_test: true` 自行重装主/测试 APK 并卡在 vivo 安装/账号弹窗上，中断后清理逻辑还会卸载主包清掉权限。改为：
   - 手动 `adb install -r` 主 APK 与测试 APK；
   - 直接运行 `"$ADB" -s <serial> shell am instrument -w -r com.sprint.test/androidx.test.runner.AndroidJUnitRunner`（按类可加 `-e class com.sprint.ui.XxxTest`）。
4. **仪器测试卡死三件套排查**（本项目都真实遇到过）：
   - **屏幕必须亮屏且不在锁屏界面**（屏幕超时锁屏会把测试 Activity 压在锁屏后造成永久等待）：测试前 `svc power stayon true` + `wm dismiss-keyguard`，**所有测试结束后务必执行 `svc power stayon false`** 恢复原状。
   - **vivo「后台弹出界面」权限必须为开启**：`com.sprint` 默认被 vivo 禁止后台启动 Activity，系统返回内部 `START_ABORTED` 并对外伪装成 `START_SUCCESS(0)`，使 `ActivityScenario`/`startActivitySync` 永久卡住。开启后 provider `content://com.vivo.permissionmanager.provider.permission/start_bg_activity` 里 `com.sprint` 行是 `setbyuser=1, currentstate=0`（该字段值语义反直觉：`0` 允许、`1` 禁止）。若被重置为 1，打开权限页开启：
     `am start -a permission.intent.action.softPermissionDetail -n com.vivo.permissionmanager/.activity.SoftPermissionDetailActivity --es packagename com.sprint`（点击「后台弹出界面」标签附近宽度最小的 `Switch` 节点中心，避开外层宽容器）。
   - **残留 `am instrument` / `app_process` 进程**：卡住时用 Python `subprocess.run(..., timeout=N)` 限时，超时后清理设备端遗留 `app_process` 并 `am force-stop com.sprint`；不要用 MSYS `/usr/bin/timeout` 杀原生 `adb.exe`（容易留残留进程）；避免并行跑多个 instrument。
5. **结果解析与日志**：
   - `am instrument -w -r` **测试失败时进程退出码也可能是 0**。必须按测试方法汇总其 `INSTRUMENTATION_STATUS_CODE` 序列（`1` 是开始标记、`0` 是该次成功结束标记、`-4` 是 assumption 跳过如缺真实样本、`-2` 为失败；结尾单独一行 `INSTRUMENTATION_CODE: -1` 是 instrument 结束码而非单测结果）。跳过项如实报跳过，绝不写成通过。
   - Windows Python `subprocess.run(..., capture_output=True)` 后用原始字节 `.decode('utf-8', errors='replace')` 处理并写文件（不要用 `text=True` 默认 GBK 解码 UTF-8 中文输出导致乱码）。控制台打印中文设 `PYTHONIOENCODING=utf-8`。
   - App `println`/`System.out`（含 `Camera2ProbeTest` 的 `CAMERA_CAPABILITY`）在 logcat `System.out`（I 级）可见；`system_server` 的文本 `Slog`/`VSlog` 在该 vivo 上被 `logd` 策略过滤不可见，但二进制事件缓冲（`logcat -b events` 的 `am_*`/`wm_*`）和 App 日志可见。长时间驻留后台 `adb logcat` 管道可能提前中断，建议分段 `logcat -d -b all` 落盘。
   - 外部驱动 App UI（非仪器测试内）注意：项目未开 `testTagsAsResourceId`，`uiautomator dump` 里 Compose `testTag` 不会出现在 `resource-id`，只能用 `text`/`content-desc`/`bounds` 定位；输入框受控范围校验（如 `TimingConfig` 准备秒 5–3600、窗口 ≥10）清空字符串会回弹，不要用简单全删再输，采用读回值逐步校验的方式。避免在屏幕外坐标 `input tap` 盲按（可能点到桌面图标）；不要给 `SurfaceView` 设不透明背景色。
6. **测试现场清理**：临时写过的 `StackProbeTest` 之类诊断探针必须在交付前删除并重新构建干净 `androidTest` 包；大体积临时反汇编文件（几百 MB dump、拉取的 jar/apk）测试完清理，有用证据（截图、摘要日志、原始 instrument 输出、MP4 元数据）存到 `docs/validation/evidence-*/`。

## 7. Compose 与仪器测试写作陷阱（本项目已踩过并修复）

- `composeRule.onNodeWithTag(...)` 默认 `useUnmergedTree = false`。当卡片/行根布局带 `.clickable` 时，Compose 会把**非按钮子节点合并进卡片语义节点**（只存在于 unmerged 树）。查找这类子节点 tag 时用位置参数或对应参数传 `useUnmergedTree = true`（例如 `onNodeWithTag("candidateSpeed-7", true)`）。注意 `assertIsDisplayed()` 在找不到节点时只报笼统的 `The component is not displayed!`，排查时看 `fetchOneOrThrow` 的具体提示。
- `assertTextContains(value, substring = false, ...)` 的**默认 `substring` 是 `false`（整串精确相等）**，不是“包含子串”；子串匹配必须显式写 `substring = true`。没有 `assertTextNotContains` API，断言「不包含某子串」用 `.assert(hasText("...", substring = true).not())`。
- `performClick()` 不保证把屏幕外/滚动容器外的按钮滚进可见区：对滚动容器中的按钮统一用 `.performScrollTo().performClick()`；对 `assertIsDisplayed()` 的子节点也先 `performScrollTo()`。
- 测试中用于驱动 Compose 重组的局部状态必须写 `var x by mutableStateOf(...)`，普通 `var x = false` 修改后 `waitForIdle()` 不会重组（计数型 lambda 回调结果变量除外）。
- `androidTest` 中 `CaptureScreen` / `SiteSetupScreen` / `TemplateConfirmScreen` 的 Compose 测试必须传 `useSurfacePreview = false`（现有测试均如此），避免触发自动相机权限弹窗或真实硬件占用；`androidTest` 中不要依赖真实样本一定存在（真实视频样本测试沿用 `assumeTrue`）。
- 纯 JVM 测试不能实例化 `android.graphics.Bitmap`、调用 Android `Context`/`MediaCodec`（JVM stub 会抛 `RuntimeException("Stub!")` 或不可用）；把 YUV 像素数学、配置选择、方向映射、状态机迁移抽成不依赖 Android 实例的纯函数写单测。暂时没有的样本/硬件路径不强行造假通过。

## 8. 方向、单屏与抽屉约定

- 默认横屏页面由 `ui/ShootingOrientation.kt` 的 `isLandscapeShootingDestination` / `screenOrientationPolicy` 集中定义：`Setup`、`Confirm`、`Capture`、`ImportSetup`（导入视频首帧门线标定）、`Review` 横屏（`SCREEN_ORIENTATION_SENSOR_LANDSCAPE`）；`Home`、`Sites`、`History`、`HistoryDetail`、`Storage`、`Settings`、`Diagnostics`、`Analysis`、`Result` 为非横屏锁定（`SCREEN_ORIENTATION_PORTRAIT`）。**非横屏页不要设 `UNSPECIFIED`**：vivo/Android 16 在 `SENSOR_LANDSCAPE` 期间会把系统 `user_rotation` 改写成横屏值，竖屏锁定下 `UNSPECIFIED` 会停在横屏（B7 已实测踩坑）。
- 方向只在 `SprintNavHost` 顶层集中管理（`DisposableEffect(orientationPolicy, activity)` 写入当前目标方向，`DisposableEffect(activity)` 在整个 `SprintNavHost` 卸载时恢复进入前的 `requestedOrientation`），**不要在各子页面分支各自写方向 effect**。预览环境找不到 `Activity` 时安全跳过。
- `SiteSetupScreen`、`TemplateConfirmScreen` 和 `CaptureScreen` 使用 `CameraSingleScreenShell` 全屏沉浸壳：预览 `fillMaxSize()` 铺满屏幕（壳内 `ImmersiveCameraEffect` 隐藏系统栏并设 `LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS` 消除挖孔黑边，退出恢复系统栏、cutout 模式与 decor fits），页面自身无垂直滚动。横屏右侧只有一枚圆形无文字主钮（拍摄页 `CameraShutterButton` 双态：未录像白圈红圆 / 录像中白圈红色圆角方块，tag `capturePrimaryButton`；标定/确认页 `CameraConfirmCircleButton` 珊瑚圆钮+对勾，tag `setupPrimaryButton` / `confirmPrimaryButton`）。返回与抽屉图标在左上角（`cameraBack` / `setupBackButton`、`drawerToggle`）。协议、时间、镜头/方向、门线数值精调、参考构图、模拟人员经过、诊断等全部放右侧悬浮抽屉（`sideDrawer` / `sideDrawerScroll` / `closeDrawer` / `drawerScrim`），抽屉覆盖而不挤压预览、不改变右侧主钮位置。
- 拍摄页进入后处于待机 `CapturePhase.Idle`（路由传入 `autoStartCountdown = false`；`CaptureViewModel` 构造参数默认 `true` 兼容旧单测）：点一次红快门进入准备倒计时（最后 10 秒语音播报，倒计时到 0 自动开录），**倒计时中点红钮不做跳过**；录像中点红钮 `stopManually()` 结束并进入分析。拍摄页门线只读展示（与冻结快照 `site.gates` 一致），门线编辑只在标定/确认页。抽屉字段（如 `sessionPrep`、`targetMaxSpeed` 等）仅在抽屉打开时存在于语义树；测试操作这些字段须先点 `drawerToggle`，而全屏下的 `startGate`/`finishGate` 无滚动父容器，直接 `assertIsDisplayed()` 不要再 `performScrollTo()`。修改壳或页面时保持上述 testTag 与 `ReviewScreen` 的 `testTag` 不破坏 `app/src/androidTest/` 测试。
- 导入视频首帧标定路由 `SprintDestination.ImportSetup`（横屏）：首页 `homeImportVideoButton` 经 SAF `OpenDocument` 选片，由 `ImportedVideoImporter` 复制到 `files/videos/<draftId>.mp4` 并先落 `INCOMPLETE` 草稿（默认分段 5m、快照 `reason="ImportedVideo"`、`gatesVerified=false`、`createdAtEpochMs=视频创建时间`）。`SiteSetupScreen` 在传入 `staticPreviewFrame`（非空 `Bitmap`）与 `staticPreviewMeta` 时进入静态首帧模式：不连接相机/权限/PixelCopy/参考图叠层，`VideoAspectFrame` 内叠放 `Image` 与 `GateOverlay` 保持坐标 1:1，隐藏镜头/拍摄帧率/三级时间抽屉项，展示视频信息卡 `importVideoInfoCard`/`importVideoFpsText`/`importVideoCreatedAtText`；确认钮仍为 `setupPrimaryButton`，确认后同步侧车快照与 Room 协议列（`updateDraftMeasurementConfig`）并 `replaceCurrent(Analysis)` 直达自动分析，不写全局场地模板库。导入视频帧率优先用 PTS 时间戳估算（`estimateMeasuredFrameRateFromTimestampsUs`），训练时间优先取 MP4 `mvhd` `creation_time`（UTC→本地）。
- 人工选帧页 `ReviewScreen` 调用 `ImmersiveCameraEffect(allowCutout = false)` 隐藏系统栏（退出恢复）；底部控制区固定 112dp：上方是 `reviewTimeline` 滑杆（触摸高 44dp、左右内缩避开侧滑返回手势、距屏幕底边约 60dp 净距、按下即选中帧），下方是 `prevFrameButton`/`nextFrameButton` 行。不要把滑杆贴到屏幕底边，否则横滑会被 OriginOS 底部全面屏手势（返回/桌面/多任务）抢走。
- 存储页草稿与孤儿录像恢复（`StorageManagementScreen`）：未完成草稿带「继续分析/复核」（`storageOpenDraft_<draftId>`，保留原 `storageDeleteDraft_<draftId>`）；`files/captures/` 孤儿录像（冷却 15s）按有无有效侧车快照提供「恢复为草稿并分析」（`storageAdoptOrphan_<fileName>`）或仅「删除残留录像」（`storageDeleteOrphan_<fileName>` / 确认按钮 `storageConfirmDeleteOrphanButton`）。孤儿恢复与录像前预写侧车快照一律 `gatesVerified=false`（恢复 reason 为 `OrphanRecovered`），强制 `INCOMPLETE` 草稿且必须经真实帧门线标定确认后才可保存正式成绩；孤儿恢复失败不删除原 MP4。

## 9. 混合子任务与审查约定

- 子任务模型分配（延续项目约定）：
  - **K3.2 Flash**（`kimi-code/k3.2-flash`）：普通 UI、数据层、模板与机械修复。
  - **K3.1 Pro**（`kimi-code/k3.1-pro`）：测量核心、Camera2、解码、并发、MediaPipe、复杂审查与实机疑难问题。
- **并行子任务必须事先划分互不重叠的文件边界**：例如一个改解码器（`analysis`），另一个改预览/权限/录像参数（`camera` + 指定 UI 文件），第三个改路由方向（`SprintNavHost`）和 `ReviewScreen`。明确禁止每个子任务去改同一个文件，或让子任务并行执行同一项目 Gradle 构建。
- 子任务完成后主 agent 必须亲自统一执行构建和测试验证（子任务声称未运行的测试不能写成通过）；交付前按项目惯例做规格符合性审查和代码质量审查。
- **诚实汇报底线**：严格区分四类状态——「已在真机实测验证」「仅本地编译与 JVM 单测通过、待真机复测」「按 assumption 跳过」「未执行/未验证」。没有计时灯同步参照时只报告自动与人工选帧一致性，不宣称绝对测速精度；真实样本缺失时不宣称双候选过滤、解码帧数一致性或髋部检出已被证明。
