# Sprint 修复与真机验证报告（B7 方向、草稿/孤儿恢复、B4 排查）

日期：2026-12-29（第二轮复测后执行修复并验证）
设备：vivo X100（V2309A，PD2309，Android 16），序列号 `10ADBX01L30024E`。
证据目录：`docs/validation/evidence-2026-12-29-fix-verify/`

## 1. 最终交付源码对应的构建产物与验证结论速览

- 最终主 APK：`app/build/outputs/apk/debug/app-debug.apk`
  - SHA-256：`adc7d2d0bc5c49abacbdad32b736e164f914c24a360b591ff820f5145dfdfbff`
  - **已覆盖安装到手机**（`adb install -r`，未卸载、未清数据）。
- 最终测试 APK：`app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk`
  - SHA-256：`42713184d486aaa0ef9138a827345466ae64c42040c19a92380b1abf2a41f209`
  - 已安装到手机（该哈希自子任务改完测试后未变，后续几轮主代码修改时测试 APK 二进制保持一致，均重装核对过）。
- 本地干净构建命令（主 agent 亲自统一执行）：
  `./gradlew.bat clean testDebugUnitTest assembleDebug assembleDebugAndroidTest --console=plain`
  - 结果：`BUILD SUCCESSFUL`（构建日志 `build/fix-retest-build5.log`）。
  - JVM 单测 XML 统计：**56 个套件、262 项测试，0 failures / 0 errors / 0 skipped**（较修复前 240 项净增 22 项：方向策略、孤儿扫描/安全删除/恢复回滚、MediaRecorder 参数、Camera2 会话与模板决策等）。
  - 权限合规：合并 Manifest 与 APK 二进制 `AndroidManifest.xml` 均**不含** `INTERNET`、`ACCESS_NETWORK_STATE`、`datatransport`。MediaPipe 模型资产未改动。
- 最终 APK 真机仪器回归（`am instrument`，非 UTP）：**46 项 = 43 通过 / 0 失败 / 3 缺样本合法跳过**，`Time: 58.26s`，无卡死、无残留进程。证据：`final-all-instrument.txt`、`final-all-instrument-summary.txt`。

| 项目 | 最终状态 |
|---|---|
| **B7 离开横屏页后非横屏页（含首页）卡在横屏** | **已修复并已在 X100 真机实测通过** |
| **草稿「继续分析/复核」重进入口缺失** | **已修复并已在 X100 真机实测通过** |
| **录像中强杀产生 `files/captures/` 孤儿录像的恢复/删除** | **已实现安全闭环并在 X100 真机实测通过**（预写侧车快照、`gatesVerified=false` 强制真实帧标定、确认删除） |
| **B4 60fps 请求实际 MP4 仍 30fps** | **仍未修复（如实报告）**。已排除 App 侧参数顺序、预览模板、会话 `OutputConfiguration`、use case 及标准会话参数 AE 区间；用 `SENSOR_TIMESTAMP`/`SENSOR_FRAME_DURATION` 实证是 HAL 传感器档位仍锁在 30fps（33.35ms）。过程中发现并**回滚/移除了导致黑帧的 `setSessionParameters` 试验**，最终版 MP4 与预览画面像素均验证为正常明亮实景。 |

## 2. B7 方向修复（已在真机验证）

### 改动内容
- `ui/ShootingOrientation.kt`：新增 `ScreenOrientationPolicy { SensorLandscape, Portrait }` 与 `screenOrientationPolicy(destination)` 纯函数映射。4 个拍摄/复核目的地 → `SensorLandscape`；其余 9 个信息/分析/成绩目的地 → `Portrait`。
- `ui/SprintNavHost.kt`：在顶层集中管理方向：
  - `DisposableEffect(orientationPolicy, activity)` 按 policy 写入 `SCREEN_ORIENTATION_SENSOR_LANDSCAPE` 或显式 `SCREEN_ORIENTATION_PORTRAIT`（`onDispose` 不回写旧值，消除路由切换时的覆盖竞态）；
  - 独立 `DisposableEffect(activity)` 在整个 `SprintNavHost` 卸载时恢复进入前的 `requestedOrientation`；
  - 找不到 `Activity` 时安全跳过。
- 明确不用 `UNSPECIFIED`：X100 在 `SENSOR_LANDSCAPE` 下会把系统 `user_rotation` 写成横屏值（1 或 3），竖屏锁定下 `UNSPECIFIED` 会跟随它停在横屏。已同步更新 `AGENTS.md` 第 8 节。

### 真机证据
- 人为把系统设为竖屏锁定且 `user_rotation=3`（模拟污染状态）：
  - 冷启动 `Home`：`mCurrentRotation=ROTATION_0`、`requestedOrientation=SCREEN_ORIENTATION_PORTRAIT`（截图 `b7-01-home-portrait-despite-userrot3.png`）。
  - 进 `Setup`：`ROTATION_90` / `SENSOR_LANDSCAPE`；按返回回 `Home`：恢复 `ROTATION_0` / `PORTRAIT`。
- 完整录像进 `Analysis`：稳定 `ROTATION_0` / `SCREEN_ORIENTATION_PORTRAIT`（截图 `b7-03-analysis-after-60fps-attempt.png`）。
- `Analysis` 返回 → `Confirm`（横屏设计目的地 `ROTATION_90`）→ 再返回 → `Home`：`Home` 回到 `ROTATION_0`（截图 `b7-04-home-after-back-chain.png`）。

## 3. 草稿重进与孤儿录像恢复闭环（已在真机验证）

### 改动内容
- `data/OrphanCaptureRecovery.kt`（新增，纯 JVM 可测逻辑 + 数据类）：
  - `pendingCaptureSnapshotJson(...)`：生成冻结快照 JSON，`reason="PendingCapture"`、`gatesVerified=false`（保留场地真实分段/门线/协议快照字段，不用默认 10m 顶替）。
  - `PendingCaptureSidecar` / `OrphanCaptureRecovery`：扫描 `files/captures/` 直接子文件中符合 `capture_*.mp4`、非空、停止写入冷却 >15s 的孤儿文件；严格 canonical 父目录与正则匹配防路径穿越。无同名 MP4 且超过冷却期的无主 `capture_*.json` 侧车自动清理（正常搬入 `videos/` 后的遗留侧车由此自清）。
  - `delete(fileName)`：校验安全直接子文件、冷却期后删除该 MP4 及同名 `.json` 侧车。
  - `OrphanCaptureAdopter.adopt(...)`：将有效侧车孤儿 MP4 经 `videoStore.finalizeVideo` 迁入 `files/videos/<newDraftId>.mp4`，快照改为 `reason="OrphanRecovered"`、强制 `gatesVerified=false`、清空 `selectedTrackId`，写配置快照，`repository.createDraft` + `markIncomplete`（**绝不调用 confirm、绝不进入 PB**），删除原侧车。配置或 DB 写入失败时尝试把 MP4 回滚回原位置并报告真实保留路径，不删除视频字节。
- `ui/capture/CaptureRecordingBridge.kt` + `ui/capture/CaptureScreen.kt`：
  - Bridge 新增可选回调，在分配 `capture_<uuid>.mp4` 输出后、`c.prepare(...)` 之前调用一次（`sidecarNotifiedOutput` 防重）。
  - `CaptureScreen` 通过 `rememberUpdatedState` 把 `SprintNavHost` 传入的快照生成器绑定到 Bridge（用 `latest` lambda 避免闭包捕获旧参数），把侧车写到 `files/captures/capture_<uuid>.json`。
- `ui/settings/StorageManagementScreen.kt` + `SprintNavHost.kt` 的 Storage 分支：
  - 未完成草稿新增「继续分析/复核」按钮（`storageOpenDraft_${draft.id}`），原「删除此草稿」（`storageDeleteDraft_${draft.id}`）及确认弹窗原样保留。点击后用 `analysisDestinationForDraft`（对比 DB 与侧车快照 `updatedAtEpochMs` 取新快照 `siteId`）进入 `Analysis` 目的地，复用草稿冻结配置加载（缺失时阻止默认门线回退）。
  - 新增「中断残留录像（files/captures）」区块：按 `hasSidecar` 区分展示「恢复为草稿并分析」（`storageAdoptOrphan_<fileName>`）或「无可用配置侧车」提示；所有孤儿提供「删除残留录像」（`storageDeleteOrphan_<fileName>`）+ 明确确认弹窗（`storageConfirmDeleteOrphanButton` / 保留按钮）。已同步更新 `AGENTS.md`。

### 真机验证证据
1. **侧车预写**：在 Capture 录像进行中查 `files/captures/` 同时存在 `capture_<uuid>.mp4` 与 `capture_<uuid>.json`，读出 JSON 内容为 `reason=PendingCapture`、`gatesVerified=false`（仅 515B，不干扰视频文件）。正常停止迁入 `files/videos/` 后留下的无同名 MP4 侧车，在 Storage 扫描时被自动清理（未误删正在写入的配对文件）。
2. **存储页展示区分**：真机截图 `draft-orphan-01-storage-section.png`：
   - 草稿卡片显示「继续分析/复核」与说明「不进入 PB；需重新完成分析与确认」；
   - 新强杀孤儿 `capture_30dd96d3-...mp4`（16.2 MB）显示「已找到冻结配置侧车」+「恢复为草稿并分析」；
   - 首轮遗留无侧车孤儿 `capture_bb5721c4-...mp4`（49.0 MB）显示「无可用配置侧车」，只有「删除残留录像」（不套用默认门线建草稿）。
3. **孤儿恢复为草稿并分析（实测）**：
   - 点击「恢复为草稿并分析」后：16,939,706 字节 MP4 原字节数不变地迁入 `files/videos/17c3b417-...mp4`；`files/captures/` 中该 MP4 与侧车均已移除；DB 新行 `status=INCOMPLETE`、快照含 `"reason":"OrphanRecovered"` 和 `"gatesVerified":false`，全部 `CONFIRMED` 记录仍为 **0 条**。
   - 随后自动进入 `Analysis` 时因 `gatesVerified=false` 进入「真实帧门线标定」工作区（截图 `draft-orphan-02-after-adopt-analysis.png`）：显示 `协议 30.0m 助跑 / 5.0m 分段`（精确恢复侧车协议而非默认 10m），明确提示「草稿快照门线未标记确认…不生成正式成绩」。其首帧图像在该截图中呈黑，后续用 OpenCV 直接解码该 MP4 证实是**当时那一版包录出的视频内容本身就是黑帧**（见第 4 节），并非标定工作区渲染问题。
4. **孤儿确认删除（实测）**：
   - 对无侧车的 `capture_bb5721c4` 点「删除残留录像」弹出确认框（截图 `draft-orphan-05-delete-confirm-dialog.png`：`确认删除这一个残留录像？`、说明只删 `files/captures/` 下该文件及同名侧车）；点确认后 `files/captures/` 下 MP4 全部清空，`files/videos/` 下 7 个文件完好未动，页面显示「已删除残留录像…」提示。
5. **旧草稿「继续分析/复核」（实测）**：
   - 在存储页点开首轮旧草稿 `20122818-...`（`11:39 · INCOMPLETE`）的「继续分析/复核」，成功进入「本地分析与候选确认」并自动开始真实分析，处理帧数持续推进 `26 → 74 → 120 → 167` 帧（截图 `draft-reopen-01-old-1139-draft.png`），未出现格式错误，也未套错协议。随后点返回可干净回到存储页。
   - 注：首版修复时曾临时加上 `setSessionParameters` 导致新录 MP4 内容变黑，因此后来强杀产生的孤儿 `17c3b417` 录的内容本身是黑画面（解码与标定页如实显示黑帧）；最终版已移除该错误改动并实测恢复明亮实景。

## 4. B4（60fps 请求 MP4 只有 30fps）深度排查与最终结论

### 最终保留的安全改进（已在真机验证画面正常）
`camera/CapturePipeline.kt`：
1. `MediaRecorderSprintRecorder.configure` 参数顺序修正：`setVideoSource` → `setOutputFormat` → `setVideoSize` → `setVideoEncodingBitRate` → `setVideoFrameRate(config.fps)` → `setVideoEncoder(H264)` → `setOutputFile` → `prepare`。绝不调用 `setCaptureRate`（避免慢动作时间轴造假）。参数计算抽为 `mediaRecorderEncodingParameters` 纯函数并有单测。
2. 普通会话用标准 `SessionConfiguration` + `OutputConfiguration` 替代已弃用的 `createCaptureSession(List<Surface>)`；在 API 33+ 且镜头声明支持 `SCALER_AVAILABLE_STREAM_USE_CASES_VIDEO_RECORD` 时给录像输出 `setStreamUseCase`。
3. 60fps 普通会话的 preview 请求模板改为 `TEMPLATE_RECORD`（`previewRequestTemplate` 纯策略：30fps 与 >=120fps 高速路径保持 `PREVIEW` 模板不变；高速会话仍走 `createConstrainedHighSpeedCaptureSession` + `createHighSpeedRequestList` + `setRepeatingBurst`，由 `SprintCameraControllerTest` 真机回归覆盖 5/5 通过）。`buildRequest` 显式设 `CONTROL_AE_MODE_ON` 与锁定 `AE_TARGET_FPS_RANGE`。
4. 新增节流诊断 `SensorFrameRateDiagnostics`（`CameraCaptureSession.CaptureCallback`）：每 60 个 `onCaptureCompleted` 汇总一次相邻 `SENSOR_TIMESTAMP` 均值换算的 `measuredFps`、`SENSOR_FRAME_DURATION` 与当前 `AE_TARGET_FPS_RANGE` 输出到 `SensorFrameRateDiagnostics` tag，在 `stopRepeating`/`close`/启动失败时停用，不阻塞回调线程。

### 传感器级实测数据（为什么判定仍未修复）
- 新录 25s MP4 经 `mp4_meta`（解析 MP4 `stsz`/`stts`/`mdhd`）核对：仍为 **749 样本 / 24.965s / 平均 30.00fps**（`stts` 主 delta 3000/90000），旧 25s 片为 748 帧 / 24.932s。
- `SensorFrameRateDiagnostics` 实测（`sensor-frame-rate-logcat.txt`、`sensor-frame-rate-logcat-session-params.txt`）：
  - preview 与 record 请求层均为 `AE_TARGET_FPS_RANGE=[60, 60]`，但 `onCaptureCompleted` 连续窗口报告 `measuredFps=30.00, sensorFrameDurationNs=33350000`（33.35ms 固定帧间隔）。
  - 说明**帧间隔在传感器/HAL 输出端就已经是 33.35ms**，不是 MediaRecorder 丢帧、也不是 MP4 封装或显示帧率标签问题。
- 尝试过的参数层路线（均无效或被淘汰）：
  1. 仅请求层 AE `[60,60]`（上轮）：30fps。
  2. `MediaRecorder` 顺序修正 + preview 用 RECORD 模板 + `SessionConfiguration` + `STREAM_USE_CASE_VIDEO_RECORD`（记为 NEW1）：MP4 仍为 30fps（但像素明亮正常，见下）。
  3. 在 NEW1 之上加 `SessionConfiguration.setSessionParameters` 传 AE `[60,60]`（记为 NEW2）：传感器实测仍 `measuredFps=30.00` / `33350000ns`、MP4 仍 30fps，**且新录 MP4 全部变黑帧**。

### 黑帧回归的根因排查与回滚（用像素数据闭环证明）
用主机 OpenCV（`cv2.VideoCapture`）直接解码各阶段 MP4 抽第 0/30/100/120 帧统计像素均值/标准差（汇总表见 `mp4-pixel-and-meta-comparison.txt`）：

| MP4 来源 | 录制代码 | 像素 mean / std | `stts` 帧率 |
|---|---|---|---|
| `0f4460e8`（14:02，首轮修复前 APK） | 旧 APK | mean ≈154 / std ≈21（正常实景） | 30.00 |
| `capture-smoke1`（首轮 30fps 基准） | 首版 APK | mean ≈150 / std ≈19 | 30.00 |
| `b45b4513`（14:37，NEW1） | 最终保留的会话/参数顺序方案 | mean ≈121.6 / **std ≈45.9**（正常明亮实景纹理） | 30.00 |
| `7b62bf01`（14:45，NEW2） | NEW1 + `setSessionParameters` | **mean ≈10.1 / std ≈2.0（纯黑）** | 30.00 |

- 根因：`buildSessionParameters` 用 `device.createCaptureRequest(TEMPLATE_RECORD)` 创建 request，模板 builder 自带了一批默认键值，未清理就调用 `SessionConfiguration.setSessionParameters(request)`，把无关模板默认值一起作为会话参数下发，覆盖了 HAL 会话级 3A/曝光默认行为，导致预览和录像同时黑帧（REC 截图 `b4-session-param-rec.png` 预览中心亮度也降到 30.5）。
- 由于 session 参数对帧率**零收益且引入黑帧**，最终版彻底移除 `setSessionParameters` 及相关函数和 2 个测试，回到 NEW1 方案重新 clean build（SHA-256 `adc7d2d0...`）并上机验证。
- **最终 APK 实测确认画面恢复正常**：最终录制的 `79e54cd2-...mp4` 经 OpenCV 抽第 0/30/100/300 帧，像素 mean ≈ **140.3** / std ≈ **21.0**（明亮实景纹理，非黑帧）；REC 期间屏幕预览中心区域亮度 mean **85.86** / std **53.38**（截图 `final-rec-preview-bright.png`）；落盘后立即进入分析并正常开始解码帧处理（证据 `final-b4-pixel-and-preview-check.txt`）。

### B4 下一步可能方向（供后续专项调研，本轮未盲目试厂商私有值）
- X100 主摄在普通 Camera2 会话下忽略标准 `CONTROL_AE_TARGET_FPS_RANGE=[60,60]`（请求层与允许时的会话层都试过）把传感器锁在 33.35ms 档；可能原因涉及 MTK `hfps`（静态特征里有 `com.mediatek.streamingfeature.availableHfpsModes=[0,1]`）或 vivo 私有的传感器模式/会话特性（`availableSessionKeys` 中还有私有 `forceSensorMode` 等键）。不建议在缺乏公开值域定义的情况下盲猜 vendor tag 强塞进 request/session。
- 另一条更透明的对照实验：主摄 `id=0` 声明了 `1920×1080` 高速 120fps 档位，可在单独验证任务里用 `SensorFrameRateDiagnostics` 核对受限高速会话（`isHighSpeedCapture(120)`）录像的实际 `SENSOR_TIMESTAMP` 间隔与 MP4 `stts` 帧率，明确高速会话路径在 X100 上能否真正输出 >30fps 视频帧（本轮未重测 120fps MP4，不能写成已验证）。

## 4.5 补充实测：当前最终 APK 的 120fps 拍摄能力（真机已验证）

用户追问「现在能否使用 60FPS 和 120FPS 拍摄」，因此在**未改代码、未重编译**的前提下，直接用手机上已装的最终 APK（`adc7d2d0...`）补测了 120fps 完整拍摄窗口（临时建一个 120fps 模板测试，测后已在 UI 确认弹窗删除该临时模板并恢复原 `标准跑道` 5m/60fps 模板选中）。

### 结论：120fps 可以真实拍摄，且录出的 MP4 确实是约 120fps（实时时间戳，非慢动作拉伸）
- **预览与进入**：Setup 选 `120 fps` 后显示 `Camera2 实时预览已连接（1920×1080 @ 120 fps）`、`请求 120 fps · 实际锁定 120 fps`。Confirm 字幕 `后置镜头 0 · 120 fps`，预览已连接。
- **录制过程**：Capture 正常进入 `REC`（截图 `120fps-rec-screen.png` 显示 `REC 已录 00:03 · 剩余窗口 27 秒`、`120 fps`），预览画面在录像期间实时可见且明亮（中心区域亮度 mean≈77.4 / std≈48.8，非黑块），完整录像窗口自然结束自动停录并保存 MP4、进入 Analysis 正常开始解码。
- **传感器级帧率**：`SensorFrameRateDiagnostics` 在 `record` 阶段从 `completed=60` 一直持续到 `completed=3480`，连续 50 多个统计窗口均为 **`measuredFps=120.08`、`sensorFrameDurationNs=8337500`**（8.34ms 帧间隔，120fps）。证据：`fps120-diagnostics-logcat.txt`。
- **MP4 容器级帧率与像素内容**：新 MP4 `7dd5fb23-1b15-49eb-917b-815e4431183a.mp4` 解析（`fps120-mp4-verification.txt`）：
  - 样本数（总帧数）**3495 帧**，媒体时长 **29.106s**（对应窗口配置 30s，时长与真实录像时间一致，说明时间戳是实时时间、不是 4 倍慢动作拉伸时间轴）；
  - `stts` 平均 **120.09 fps**、`mdhd` 平均 **120.08 fps**，`stts` 主 delta 为 **749/90000**（约 8.32ms，伴随 742/757 等真实 PTS 微抖动）；
  - OpenCV `cv2` 独立复核：`frameCount=3495`、`fps=120.09`、抽帧像素 mean ≈ **133.2** / std ≈ **41.8**（明亮实景纹理，非黑帧）。
- **一个观测到的预览细节（如实记录）**：在尚未开始录像的纯预览阶段，`SensorFrameRateDiagnostics` 里 `preview` 完成回调约每 2 秒 60 个（`measuredFps≈30.02`），尽管 `sensorFrameDurationNs=8.34ms`（传感器管线已处于 8.34ms 模式）——即预览界面实时画面可见，但预览结果回调约 30/s；一旦进入 `REC`，录制 target 结果回调与 MP4 帧率均为实打实的 120fps。
- **未验证边界（不要扩大结论）**：
  - 120fps 下**全量自动分析未跑完**：这段 120fps MP4 有 **3495 帧**，在 Analysis 页跑到 42 帧解码/姿态处理正常后由脚本退出保留视频。按之前实测约 5–8 帧/秒的处理速度估算，120fps 录 30s（约 3500 帧）做全量 MediaPipe 姿态分析可能需要**数分钟到约 10 分钟量级**，用户日常使用时要有预期。
  - 120fps 下的真人冲刺过门识别、候选计数与测速成绩尚未用真实跑动样本验证；绝对精度仍需计时灯同步参照。

## 5. 严格分类汇总

### 已在 vivo X100 真机实测验证
- 最终主 APK（`adc7d2d0...`）覆盖安装、无数据丢失、`start_bg_activity` 权限保持 `currentstate=0`；APK 无网络权限/datatransport。
- 最终 APK 仪器测试 **43 通过 / 0 失败 / 3 跳过**（58.26s，`SprintCameraControllerTest` 5/5 通过）。
- B7：污染 `user_rotation=3` 的竖屏锁定下 Home 仍竖屏、Setup 进横屏回 Home 回竖屏、Analysis 竖屏、返回链回 Home 竖屏。
- 草稿「继续分析/复核」打开旧 437 帧草稿并重跑解码（26→167 帧持续推进无错误）。
- 录像侧车预写（`PendingCapture` / `gatesVerified=false`）、存储页孤儿区分展示、带侧车孤儿恢复（原字节迁入 `videos/`、`INCOMPLETE`、`OrphanRecovered`、`gatesVerified=false`、5m 协议保留并强制进真实帧门线标定）、孤儿确认删除（确认弹窗后仅删目标文件，`files/videos/` 不受影响）、无主旧侧车自动清理。
- 最终保留 Camera2/MediaRecorder 配置下预览与录像画面均为真实明亮图像（OpenCV 像素 mean/std 验证 MP4 内容，非仅看 UI 状态文字）；25s 录像窗口完整自然停止保存；新 MP4 分析可正常开始解码帧。

### 本地编译与 JVM 单测通过
- 262 项 JVM 测试全部通过（0 失败/0 跳过），覆盖新增方向策略、孤儿路径安全/冷却/配对/侧车清理、孤儿恢复快照与回滚、MediaRecorder 参数、预览模板/会话模式/帧间隔换算等纯逻辑。所有新增纯测试均已执行并通过（非未跑状态）。

### 仍未通过 / 未修复
- **B4 60fps 录像实际帧率**：仍为 30.00fps（传感器帧间隔 33.35ms）。修复未完成，如实保留为后续专项。

### 按 assumption 跳过
- 3 项依赖 `app/src/androidTest/assets/sprint_two_candidates.mp4` 的仪器测试继续跳过（`status=-4`）。

### 未执行 / 未验证
- 真实户外双正向候选样本验证、户外 A/B/C 真人跑动验证、自动与人工选帧一致性/计时灯精度验证（未做，不宣称）。
- 孤儿恢复后用户在门线标定页点「保存门线快照并重新分析」并走完正式成绩保存的全链路（本轮只验证到进入真实帧门线标定、确认 `gatesVerified=false` 阻断直存与取消返回保留视频；门线标定保存后分析链路为既有已测代码）。
- 孤儿 adopter 在 DB 写入中途失败时的真实设备故障注入（已在纯 JVM 单测用 fake repository/configStore 覆盖回滚路径）。
- 120fps 视频的**完整全量分析跑完**及 120fps 下真人冲刺过门/测速准确性（120fps 拍摄本身已验证为真实 120fps；120fps 录像只跑到分析第 42 帧验证可正常解码后退出保留视频）。

## 6. 测试结束后手机状态（已核查恢复）

- `stay_on_while_plugged_in=0`（`svc power stayon false` 已执行）；`accelerometer_rotation=1`（自动旋转开）、`user_rotation=0`（均恢复原值）；`screen_off_timeout=60000`。
- `CAMERA` 权限已授予；vivo「后台弹出界面」`com.sprint` 为 `currentstate=0`。
- App 已 `am force-stop` 退回桌面，无运行中的 `com.sprint` 进程，无残留 `app_process`；`/sdcard/ui.xml` 临时文件已删除。
- `CONFIRMED` 正式记录为 **0 条**（`status` 统计仅 `INCOMPLETE`），PB 与正式历史未被污染。
- 手机里现存草稿与视频（均为未确认草稿，未替用户删除）：
  - `files/videos/` 下 **9 个 MP4** 及对应 **9 条 `INCOMPLETE` 草稿**：首轮 `20122818`、上一轮 `0f4460e8`/`393383a6`/`656a24f3`、本轮 bright NEW1 `b45b4513`、黑帧回归期产生的 `7b62bf01` 与恢复出来的 `17c3b417`（这两段内容偏黑）、最终验证版明亮录像 `79e54cd2`、以及 120fps 实测录像 `7dd5fb23-1b15-49eb-917b-815e4431183a.mp4`（3495 帧、120.09fps，已保留供用户查看）。临时新建的 120fps 场地模板已在「场地」页经确认弹窗删除，首页恢复原 `标准跑道`（5m 分段 / 60fps / 准备 15s / 窗口 25s）为选中模板。
  - 上述草稿现在都可以在 App「设置 → 存储占用与批量清理 → 未完成草稿」里用「删除此草稿」由用户自行删除（黑帧的两段也可直接删除）。
  - `files/captures/` 下目前只剩一个 515B 的无主侧车 `capture_424e0ee8-...json`（最后一段正常录像搬走后留下，拍摄后即测冷却没有 15s 且未再打开存储页）；它会在下次打开存储页且停止写入超过 15 秒时被自动清理逻辑安全清掉（已实测同类清理有效）。`files/captures/` 下已无孤儿 MP4（旧的已测删除、新的已恢复或搬走）。
