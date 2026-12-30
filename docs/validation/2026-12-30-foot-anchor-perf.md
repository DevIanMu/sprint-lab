# 导入参考帧脚点标定与复核/分析性能优化 — 阶段验证报告

日期：2026-12-30
状态：**最终干净测试包全量 instrument、预缩小/流水 A/B 基准与新导入工作台真机 UI 端到端均已在手机重连后补验完成。A/B 结论：`poseInputMaxWidth` 保持默认 `null`（两档预缩小精度均超门槛）；同时实测发现跨段 seek 长尾（P95 8.38s）与 120fps 长片随机 seek 超慢的性能瓶颈（详见第 4 节）。工作区仍未 `git commit` / `git push`。**
设计文档：`docs/superpowers/specs/2026-12-30-import-foot-anchor-and-performance-design.md`
上一轮完整验证并已推送 GitHub 的稳定基线：提交 `653f978`（`origin/main`），报告见 `docs/validation/2026-12-29-import-video.md`。**本轮改动尚未 `git commit` / `git push`。**

## 1. 本轮交付内容

1. **导入标定双模式与参考帧脚点标定**（`ImportFootAnchorWorkspace`，横屏 `ImportSetup` 默认入口）：
   - `FootPathAnchor`（抽屉可切 `按脚过线位置画线`，默认模式）：抽屉内播放/0.25× 慢放、上一帧/下一帧、滑杆（真实 PTS 显示）、首帧/起点/终点参考帧跳转；分“设起点位置 → 设终点位置”两步，可手点画面脚落地位置（`importAnchorPickOverlay` 位于 `VideoAspectFrame` 内，坐标与画幅 1:1）或点“标出本帧脚部点”后从候选按钮/画面吸附选点；两点生成两条共享角度、严格过锚点的平行竖门线并自动跳回首帧叠层确认。
   - `DirectFirstFrame`（`首帧直接画线`）：切回首帧沿用直接拖门线。
   - 确认前置条件：门线几何校验通过 + 已显示帧号等于目标参考帧号（`frame.frameIndex == requestedFrameIndex`）+ 脚过线模式下两锚点已生成平行门线；确认前关闭 IMAGE 足部引擎再走既有 `NonCancellable` 侧车/Room 同步直达 `Analysis`。快照新增可选 provenance 字段 `gateAnchorMethod`、`gateAnchorFrameTimestampsUs`（仅作来源证据；成绩计时仍按骨盆中心过线 PTS，PB 口径不变）。Room schema 保持 version 2。
2. **足部关键点复用 MediaPipe 现有模型**：`MediaPipePoseEngine` 加 `runningMode`/`numPoses` 可选参数，`IMAGE` 模式不跑时间戳递增校验器；`PoseObservation` 加可选 `FootLandmarks`（索引 27–32，visibility≥0.5 过滤）。纯逻辑 `FootAnchorLogic` 做 0.05 吸附半径与回退手点（不强行吸到别人脚上）、脚掌放平度候选排序。
3. **浏览/复核帧解码与显示提速**：
   - `ReviewFrameDecoderSession`（保留类名与 `leaseFrame` 签名）内部改为关键帧 `MediaExtractor.seekTo` + 窗口 LRU 缓存（默认 24 条，回跳**不清缓存**）+ 最新请求序号合并 + `skipNextFrame` 跳过中间帧像素转换；新增 `loadTimeline()`。
   - `readVideoTimelineIndex` / `buildPresentationTimeline` 用 `MediaExtractor` 只读 PTS 并按展示 PTS 升序排列生成序号（B 帧安全），替代复核页无缓存时全片解码出图读 PTS。
   - `CodecVideoFrameDecoder` 加 `startPtsUs` 构造参数、`nextPreview(maxWidth)` 直接输出 upright 缩略位图（YUV 逆映射直采，不生成 1080p 中间 Bitmap）与 `skipNextFrame()`。
   - `ReviewScreen` 新帧到达后再替换并释放旧 lease（拖动不清屏闪烁），`setStartButton`/`setFinishButton` 在画面未对齐目标帧时禁用且只写 `displayedTimestampUs`（屏幕实际显示帧的真实 PTS）。
4. **候选即时重算与分析流水线**：
   - `recomputeCandidatesFromSamples` 与 `SprintAnalyzer` 共用同一个候选组装函数 `buildAnalysisResultFromSamples`；`AnalysisDestination` 门线标定保存后若 `DraftAnalysisSessionCache` 有轨迹样本则只重算 `CandidateFinder` 秒级出新候选，否则回退全量分析；`AnalysisScreen` 增加 `调整门线快速重算` 入口（`analysisAdjustGatesButton`），`重新分析` 仍走完整全量分析。
   - `SprintAnalyzer` 对真实 `DecoderAnalysisSession` 走容量 2 有界队列的解码-推理流水并行（FIFO 顺序不变，调用线程触发进度回调）；非流水测试 session 保持原顺序循环。**MediaPipe 预缩小参数 `poseInputMaxWidth` 默认 `null`（未开启预缩小，等真机 A/B 精度门槛测量）**。

## 2. 本地构建与 JVM 测试（已执行，通过）

- 干净构建命令：`./gradlew.bat clean testDebugUnitTest assembleDebug assembleDebugAndroidTest --console=plain`（在已删除全部临时探针与临时诊断方法后执行），退出码 **0**，日志 `build/foot-anchor-clean-final-build.log`。
- JVM 单测（解析 `app/build/test-results/testDebugUnitTest/*.xml`）：**73 个套件，330 项通过（0 failures / 0 errors / 0 skipped）**，其中本轮新增约 30 项覆盖平行门线几何、脚点吸附回退、足部点可见性过滤、YUV 直采四向旋转映射、B 帧时间轴排序、seek 规划、候选重算等价、流水分析器线程/异常清理、快照新字段兼容与保留等。
- 构建产物 SHA-256：
  - 主 APK：`app/build/outputs/apk/debug/app-debug.apk` = `51a6a5a20d34a29d1f6af82b3ec8d442903f70b278e801ec7ff05ca6cd8baf9b`
  - 干净测试 APK（清理临时探针后构建）：`app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk` = `8c3cabd048ef76ab8da22c65591defafce41b3433755cec05f8b375ca4064ea0`
  - `pose_landmarker_lite.task` SHA-256：`59929e1d1ee95287735ddd833b19cf4ac46d29bc7afddbbf6753c459690d574a`（未变）。
- 合并 Manifest `INTERNET`/`ACCESS_NETWORK_STATE` 均为 False（APK 权限上一轮已用 `aapt` 核对无新增网络权限，本轮未改 Manifest/依赖）。
- 规格与代码质量静态复审：首轮 3 项问题（B 帧时间轴排序与 seek PTS 精确匹配、IMAGE 足部引擎关闭/检测竞态与销毁后重建、确认时参考帧未对齐）修复后复审结论 **`SPEC_PASS` / `QUALITY_PASS`**。

## 3. 已在 vivo X100 实测验证（手机断连前已完成）

设备 `10ADBX01L30024E`。验证时安装的主 APK 哈希正是 **`51a6a5a...`**（与当前干净构建主 APK 完全一致，主代码自那以后未再改动）；当时的测试包含 3 个永久集成方法外加 1 个临时诊断方法（该临时方法随后已删除，最终干净测试包哈希 `8c3cabd0...` 未装机跑全量）。

按 `INSTRUMENTATION_STATUS_CODE` 与 `OK (N tests)` / `INSTRUMENTATION_CODE: -1` 逐方法核对原始输出（证据目录 `docs/validation/evidence-2026-12-30-foot-anchor-perf/`）：

| 原始证据文件 | 结果 | 覆盖内容 |
|---|---|---|
| `instrument-seek-foot-integration-4pass.txt` | `OK (4 tests)`，0 失败 0 跳过（其中 3 个为保留的永久测试，1 个为后来删除的诊断方法） | ① `seekSessionMatchesSequentialPtsAcrossJumpsAndReusesCache`：受管真实视频顺序全解码 PTS 与 `loadTimeline` 逐项一致、跨段/回跳 `leaseFrame` 返回帧号与真实 PTS 完全匹配预期、重复 lease 命中同一缓存 Bitmap 实例、重复 `close` 安全；② `imageModePoseEngineAllowsArbitraryOrderAndMapsFootLandmarksSafely`：IMAGE 模式乱序/重复时间戳调用不触发递增异常、足部点坐标有限且在合理归一化范围，**两次/多次 `detect` 后调用方 Bitmap `isRecycled == false`**；③ `pipelinedAnalyzerMatchesSequentialOnRealVideoAndMediaPipe`：真实视频与真实 MediaPipe 下，流水 `SprintAnalyzer` 与顺序分析 `frameTimeline`、轨迹样本数、候选起终点 PTS、`discardedReverseTrackIds`、`warnings` 完全一致。 |
| `instrument-setup-ui-6pass.txt` | `OK (6 tests)`，全过 | `ImportVideoSetupScreenTest` 3 项（含新增插槽与 `primaryActionEnabled` 门控、5m 默认值、抽屉裁剪、确认回调）+ `SiteSetupScreenTest` 3 项无回归。 |
| `instrument-review-ui-6pass.txt` | `OK (6 tests)`，全过 | `ReviewFrameActionGatingTest`（未对齐禁用按钮，对齐后只用显示帧 PTS 设起终点）+ `ReviewScreenTest` 5 项无回归。 |
| `instrument-analysis-ui-9pass.txt` | `OK (9 tests)`，全过 | `AnalysisScreenTest` 6 项 + `GateCalibrationWorkspaceTest` 3 项无回归。 |

合计：**24 个保留的测试方法已在真机实测通过（另 1 个临时诊断方法也通过并已移除）**。

### 真机排障中实锤并已修复/记录的重大问题（证据齐全）

1. **MediaPipe 回收调用方输入 Bitmap（导致 native SIGSEGV 的隐患）**：
   - 现象：IMAGE 模式测试进程 SIGSEGV（`tombstone_12`，栈在 `Graph.nativeMovePacketToInputStream`），崩溃前 logcat 明确报 `Called getConfig() on a recycle()'d bitmap!` 和 `AndroidBitmap_lockPixels() failed with result code -2`。
   - 根因（`javap -c` 反汇编证实）：`BitmapImageContainer.close()` 无条件调用 `Bitmap.recycle()`，原 `MediaPipePoseEngine.detect` 用 `BitmapImageBuilder(frame.bitmap).build().use {}` 导致每次 `detect` 返回就回收输入 Bitmap。若带入工作台脚点检测，会把缓存里正在显示的预览 Bitmap 回收。
   - 修复：`MediaPipePoseEngine.detect` 不再 close `MPImage`（`MPImage` 与 `BitmapImageContainer` 仅含纯 Java 字段、无 native 指针，不 close 不泄 native 资源），并加 `check(!closed)` 与 `check(!frame.bitmap.isRecycled)` Java 层快速失败保护。修复后真机测试证实多次检测不回收输入 Bitmap、重复检测正常。
2. **vivo `fast_freezer` 冻结非 UI 测试进程导致“假解码卡死”**：
   - 现象：HEVC 视频顺序 `decoder.next()` 解到第 20～25 帧后不再前进，连进程内 10 秒看护线程也没写出栈快照，进程未死也未崩，ADB instrument 一直等待。
   - 证据：进程存活且处于 `cpu:/foreground`，但 `/sys/fs/cgroup/apps/uid_10409/pid_<pid>/cgroup.freeze = 1`；`logcat -b events` 对应每次测试时刻出现 `am_app_frozen: [0,10409,com.sprint,from fast_freezer]`。纯非 UI 测试不启动 Activity，App 进程在后台被 vivo 整进程冻结。
   - 解决：给非 UI 的 `SeekAndFootIntegrationTest` 加 `ActivityScenario.launch(MainActivity::class.java)` 保持前台 resumed 后，HEVC 38 帧顺序解码和全部测试立即正常跑完（见第 3 节 4/4 通过）。临时诊断方法已按 SOP 删除并重新做干净构建。
3. **其他已记录 SOP 踩坑（已写入 `AGENTS.md`）**：
   - vivo logd 过滤 `android.util.Log` 自定义 tag 而保留 `System.out`，且系统通知日志约 2 秒滚一屏——诊断用文件直写或持续 logcat 落盘；
   - vivo「超级守护」频繁装 `.test` 后拦截安装：蓝色超链接「授权本次安装」在屏幕约 `(600,1188)`，点它弹 `com.bbk.account` vivo 密码框（由用户本人手输，Agent 未代填密码）；主包+测试包不同包名不能用 `install-multiple`（报 `Split null was defined multiple times`）。

## 4. 手机重连后补验结果（2026-12-30 下午已执行）

设备 `10ADBX01L30024E`。本轮补验前临时加过 1 个只存在于 `androidTest` 的基准测试类（生产代码零改动），基准跑完后已删除该类并重新执行干净构建：
- `./gradlew.bat clean testDebugUnitTest assembleDebug assembleDebugAndroidTest --console=plain` 退出码 0（日志 `build/foot-anchor-resume-clean-build.log`）；JVM **73 套件 330 项全部通过（0 failures / 0 errors / 0 skipped）**。
- 重新构建出的两个 APK SHA-256 与断连前干净构建**逐字节相同**：主包 `51a6a5a20d34a29d1f6af82b3ec8d442903f70b278e801ec7ff05ca6cd8baf9b`、测试包 `8c3cabd048ef76ab8da22c65591defafce41b3433755cec05f8b375ca4064ea0`，证明临时基准探针已完全移除。模型 SHA-256 未变；`aapt dump permissions` 核对主包与测试包均无 `INTERNET` / `ACCESS_NETWORK_STATE`。
- 手机主包原本已是 `51a6a5a…`（未重装主包）；干净测试包 `8c3cabd0…` 用 `adb install -r` 覆盖安装（触发过一次 vivo 超级守护，自动点蓝链 `(630,1161)` 后由用户本人在手机输入 vivo 密码，95.4s 安装成功），安装后设备端 `sha256sum` 与本地完全一致。补验结束后再核对手机两个包哈希仍分别为 `51a6a5a…` 与 `8c3cabd0…`。

### 4.1 干净测试包全量 `am instrument` 回归（通过）

直接运行 `am instrument -w -r com.sprint.test/androidx.test.runner.AndroidJUnitRunner`（非 UTP、非卸载），前置 `svc power stayon true` + `wm dismiss-keyguard`，后台弹窗权限 `currentstate=0`。耗时 152.7s（instrument `Time: 150.556`），结束行 `OK (82 tests)`、`INSTRUMENTATION_CODE: -1`。

按每个测试方法 `INSTRUMENTATION_STATUS_CODE` 序列解析（原始输出 `instrument-full-final-clean.txt`，汇总 `instrument-full-final-clean-summary.json`）：

- **共 82 个方法：79 通过（结束码 `0`）、0 失败（无 `-2`）、3 跳过（结束码 `-4`）**，无遗留未结束方法（注：JUnit4 runner 结尾的 `OK (82 tests)` 把 assumption 跳过计入总数，逐方法码统计以 79/0/3 为准）。
- 3 个跳过项为既有基线项（缺 `sprint_two_candidates.mp4`）：`CodecVideoFrameDecoderTest.realSampleDecodesEveryExtractorFrameInPresentationOrder`、`MediaPipePoseEngineTest.realSampleProducesVisibleHipAndResourcesCloseIdempotently`、`SprintAnalyzerTest.realSampleReturnsTwoForwardCandidatesAndNoReverseCandidates`。**这 3 项仍未被证明，不计入通过。**
- 本轮新增的 `SeekAndFootIntegrationTest` 3 个永久方法与 `ReviewFrameActionGatingTest` 均在全量干净包内通过；全量期间 `cgroup.freeze` 监控为 0 次冻结干预（无干预日志文件产生）。

### 4.2 全量分析顺序 vs 流水与 `poseInputMaxWidth` A/B（结论：保持默认 `null`）

样本选择说明：首次从 `files/videos` 随机挑的 3 条较长片段（`17c3b417` 5.3s、`6f173347` 8.9s、`20122818` 14.6s）实为之前自动化测试录的室内空场景（`ManualStop`/`WindowTimeout`/`OrphanRecovered`），MediaPipe 全程 0 髋部样本，跑至 v3 流水时主动停止并清理，不计为轨迹等价证据（其中 159 帧、266 帧已完成的顺序/流水耗时只作纯解码+推理计时参考：33.90s→30.41s 即 1.11×、68.07s→52.34s 即 1.30×）。随后改用数据库中已有 `CONFIRMED` 成绩、含真人跑动且来自 3 个不同日期源视频的导入片段：

| 代号 | 受管文件（前缀） | 来源视频 | 时长 / 帧数 | 基准门线 |
|---|---|---|---|---|
| V1 | `54b68f5a` | `video_20261220_131656.mp4` | 1.27s / 38 帧 @30fps | 测试统一门线 x=0.12→0.85、5m |
| V2 | `a5a462b2` | `video_20261225_175452.mp4` | 1.77s / 53 帧 @30fps | 同上 |
| V3 | `e94880f3` | `video_20261128_130925.mp4` | 2.37s / 71 帧 @30fps | 同上 |

每条视频跑 5 种配置各一次完整全片分析（基准测试每 run 用 `ActivityScenario` 保持前台、每条结果即时写 JSON+样本 CSV，原始数据在 `bench-results/`，汇总计算见 `runner_precision_analysis.json`）：

**顺序 vs 流水（同为原尺寸 `poseInputMaxWidth=null`）**：
- 3 条视频的 `trackSamples` **逐点、逐浮点位（`toRawBits`）完全一致**，`frameTimeline` 帧数一致（38/53/71），候选 `(trackId, startUs, finishUs)` 完全一致，反向排除与 `warnings` 一致。加上此前 `SeekAndFootIntegrationTest` 通过，流水等价性在含非空轨迹的真实视频上也成立。
- 耗时：V1 顺序 11,545.7ms → 流水 8,425.7ms（**1.37×**）；V2 14,778.2ms → 11,637.7ms（**1.27×**）；V3 19,690.9ms → 16,751.1ms（**1.18×**）。注意本实现 `DecoderAnalysisSession` 解码仍走 `decoder.next()` 全尺寸 upright Bitmap，提速来自解码与 MediaPipe 推理并行（流水生产/消费重叠），而非直采小位图。

**预缩小 `poseInputMaxWidth`（相对流水原尺寸基线；误差为匹配 `(trackId, timestampUs)` 样本的髋部中心点距离折算物理像素 1920×1080）**：

| 视频 | 档位 | 耗时 / 相对原尺寸流水 | 解码帧数一致 | 基线样本匹配率 | 髋部误差中位 / P95 / 最大（px） | 轨迹数（基线→本档） | 测试门线候选数（基线→本档）与 Δms |
|---|---|---|---|---|---|---|---|
| V1 (38f) | 1920 | 8,556.9ms / 0.99× | 是 (38) | 100% | 0.00 / 0.00 / 0.00 | 2→2 | 1→1，起终 Δ=0ms |
| V1 | 1280 | 7,945.4ms / 1.06× | 是 (38) | 100% | 2.39 / **8.83** / 13.91 | 2→2 | 1→1，起 Δ1.35ms / 终 Δ3.74ms |
| V1 | 960 | 8,617.3ms / 0.98× | 是 (38) | 94.3% | 3.04 / **36.82** / 50.10 | 2→2 | 1→1，起 Δ0.07ms / 终 Δ5.66ms |
| V2 (53f) | 1920 | 11,738.1ms / 0.99× | 是 (53) | 100% | 0.00 / 0.00 / 0.00 | 2→2 | 0→0 |
| V2 | 1280 | 11,769.2ms / 0.99× | 是 (53) | 57.9% | 11.15 / **203.27** / 203.27 | 2→2 | 0→0（轨迹点对应关系明显变化） |
| V2 | 960 | 12,679.3ms / 0.92×（更慢） | 是 (53) | 15.8% | 20.07 / **30.14** / 30.14 | 2→2 | 0→0 |
| V3 (71f) | 1920 | 16,832.2ms / 1.00× | 是 (71) | 100% | 0.00 / 0.00 / 0.00 | 1→1 | 1→1，Δ=0ms |
| V3 | 1280 | 15,555.9ms / 1.08× | 是 (71) | 51.9% | 3.26 / **13.01** / 13.01 | **1→4（轨迹分裂）** | **1→0（丢自动候选）** |
| V3 | 960 | 15,626.9ms / 1.07× | 是 (71) | 100%（另有新 track） | 2.21 / **9.66** / 12.51 | 1→2 | 1→1，起 Δ0.56ms / 终 Δ1.56ms |

- 1920 档在 1920 宽源上满足 `width > maxWidth` 为 false（不缩放），与 `null` 结果完全一致，耗时也证实同配置波动约 1%。
- **精度门槛判定（规格 §7.3：匹配轨迹髋部坐标折算 1920 宽 P95 ≤ 2px）**：1280 档三条分别 8.83 / 203.27 / 13.01px，960 档三条分别 36.82 / 30.14 / 9.66px，**两档三条全部超标**，且 V2 样本匹配率仅 57.9%/15.8%、V3 在 1280 下出现轨迹分裂并丢自动候选。若同时看全样本轨迹质量，不宜只看「匹配上的那部分点的 P95」，报告已同时列出匹配率与轨迹分裂。
- 速度收益方面：1280 档仅 0.99～1.08×（V2 还 0.99× 无收益），960 档 0.92～1.07×。原因是当前 `SprintAnalyzer.analyzeFrame`（`SprintAnalyzer.kt:169-188`）先用 `decoder.next()` 产出全尺寸 1920×1080 位图、再用 `copyScaledBitmap` 事后缩小，并未省掉全分辨率解码与全尺寸位图分配/旋转，只给 MediaPipe 输入多了一次缩放，MediaPipe 内部推理输入尺寸又固定，因此几乎省不到时间。
- **最终决定**：按规格「都超标则保持原尺寸只享受流水并行」，`poseInputMaxWidth` **继续保持默认 `null`**，生产代码未做任何修改。

### 4.3 浏览/复核会话延迟、重算与内存实测（发现跨段 seek 长尾瓶颈）

**门线候选即时重算（纯计算部分）**：V3（27 个 `trackSamples`）跑 `recomputeCandidatesFromSamples`（起点/终点平移到 0.15/0.88、5m），预热 3 次后测 30 次：中位 **0ms**、P95 **1ms**、最大 **1ms**，30 次结果完全一致（`consistentAcrossRuns=true`），纯计算远低于 0.5s 目标（不含 Compose 重组/绘制帧耗时；样本规模 27 个轨迹点，较小，如实说明）。原始 JSON：`bench-results/recompute_v3_71f.json`。

**`ReviewFrameDecoderSession`（maxWidth=960）滑杆/浏览序列实测**（临时测试内顺序 `await` 每次 `leaseFrame` 计时，不经过 Compose 渲染合成；非真实手指事件到屏幕帧时间，报告口径如实区分）：

- **24.93s / 748 帧 30fps 长片**（`0f4460e8`，结果 JSON `bench-results/seek_long30fps_748f.json`，测试通过 `OK (1 test)`）：
  - 冷启动 `loadTimeline()`（只读 `MediaExtractor` PTS 索引）= **179.8ms**（748 帧，未做全片位图解码）。
  - 热缓存重复读取（16 个热帧、64 次循环命中）：中位 **1ms**、P95 **1ms**、最大 **2ms**，远优于缓存命中 <50ms 目标。
  - 跨段跳序列（`50%→20%→50%→80%→10%→90%` 循环 6 个位置共 36 次跳；注意重复跳同 6 个点使较多请求命中缓存，因此中位 0ms）：min 0ms、median 0ms、**P95 = 8,381ms（8.38s）**、**max = 16,360ms（16.36s）**、mean 1,027ms。
  - 局部微调序列（150 次 `+2/-3/+5/-5/±1/±15/+7/-4` 小步移动）：median 1ms、**P95 = 6,528ms（6.53s）**、max 10,509ms（10.51s）、mean 876ms。
  - 正确性：全部顺序 lease 的 `frameIndex` 与 `timestampUs` 与 `timeline[target]` **0 次不一致**（`mismatchCount=0`），无 recycled Bitmap 交付；50 次快速目标覆盖 latest-wins 合并压测 `ok=true`（末帧就位总耗时 3,697ms）。
  - 内存与泄漏：Native 分配堆 29.8MB（前）→ 92.0MB（250+ 次 lease 循环后）→ **29.4MB（`close()`+GC 后）**，Native 侧完全回落到基线，未见 MediaCodec/Bitmap native 泄漏；Java 已用堆 9.5MB → 38.0MB → 38.0MB（GC 后未回落到 9.5MB，可能含前台 Activity/运行库分配或堆保留，未单独归因，如实记录数值）。
- **29.11s / 3495 帧 120fps 长片**（`7dd5fb23`）：同一 266-lease 序列第一次跑满 300s 单方法主机超时被清理；第二次给 900s 预算重跑，跑到约 585～590s 仍未完成，此时 `cgroup.freeze=0`、`/proc/<pid>/stat` 的 `utime+stime` 5 秒内增加 1008 tick（约 10 CPU 秒，进程 CPU 占用约 200%，累计 CPU TIME 19 分钟），证实是**多核满负荷持续解码而非冻结或死锁**，为进入干净回归主动停止（耗时约 9.8 分钟未完成）。两个样本均未达到规格 §8.3 的「跨段 seek P95 300～500ms」目标，**如实记为未达标**。
- 原报告提到的「38.7s 长视频」当前不在 App `files/videos/` 中（目录里最长为 29.11s@120fps 与多条 24.93～24.97s 片段），故用上述两条实际存在的受管长视频测量，未伪造 38.7s 样本数据。

**跨段/未命中长尾根因（已从源码核实，非猜测）**：
1. `ReviewFrameDecoderSession.decodeTarget`（`ReviewFrameDecoderSession.kt:98-123`）：凡是不走 `FORWARD_SEQUENTIAL`（阈值 40 帧）或向后跳，就 `closeDecoder()` 后重建全新 `CodecVideoFrameDecoder`（每次冷开 `MediaCodec` + configure）。
2. `seekAndDecodeByPts`（`:126-159`）对关键帧到目标之间的**每个中间帧调用 `nextPreview`**（会做 YUV→预览 Bitmap 转换）而不是 `skipNextFrame`（只过解码不出图）。实测 24.93s 该片 `stss`/`stts` 关键帧间隔固定 **2.0s**（30fps 约 60 帧；120fps 下同 2s GOP 达约 240 帧），跨段一次就要先转换最多一整个 GOP 的预览位图，120fps 片代价放大 4 倍。
3. `:142-148` 对解码帧 PTS 用**严格相等** `frame.timestampUs == targetPtsUs` 判断：一旦因 seek/解码器输出出现大于目标的越界 PTS 就返回 null，回退到 `:119-123` 的 `openDecoder(0L)` 从第 0 帧重新 `decodeForward` 到目标（几百帧解码/skip），这是单次冷 seek 冲到 16.36s、小步回跳 P95 到 6.53s 的来源。
- 以上属于本轮验证发现的未解决性能问题；因用户本次要求是「继续没跑完的测试」且规格要求默认参数未达标不得硬开，未顺手改动 `ReviewFrameDecoderSession` 行为。`ReviewScreen` 真实手指拖动的端到端屏幕出图流畅度仍未实测（本轮测的是会话 `leaseFrame` 调用层延迟）。

### 4.4 `ImportFootAnchorWorkspace` 真机 UI 端到端（已走通；自动分析 0 候选已如实记录）

在主包 `51a6a5a…` 上用 Python `adb`（`uiautomator` + 坐标点击/滑动 + 截图人工看图确认脚位）分步实测；截图、XML dump、DB 与核验 JSON 均在 `docs/validation/evidence-2026-12-30-foot-anchor-perf/e2e/`：

1. **SAF 导入**：把受管真实训练视频 `e94880f3`（原 `video_20261128_130925.mp4` 字节，4,078,264 B）复制投放到 `/sdcard/Movies/sprint_e2e_anchor_src.mp4` 并触发媒体扫描（不碰相册原文件），首页点「导入视频」进入 OriginOS `com.android.filemanager`（`SelectorHomeActivity`）。首屏「今天」分组下恰好只有这一条（时长徽标 `00:02`），点击首格缩略图后底部显示 `共 4.08 MB (1/1)`，点黄色「完成」按钮（避免 `adb input text` 搜索输入法坑）→ 复制入私有目录并落 `INCOMPLETE` 草稿 `e8bd8fb6-3379-4c96-a6b5-0ca70caf22f9`，进入横屏 `ImportSetup`。
2. **首屏与双模式**：横屏逻辑尺寸 2800×1260，`VideoAspectFrame` 内 `导入视频第一帧` bounds `(280,0,2520,1260)`（严格 16:9），默认 `5m · 30.0fps`、默认 `按脚过线位置画线` 选中，初始顶栏 `① 找到脚过起点红线的帧…` 且右侧确认圆钮为半透明禁用态。切换「首帧直接画线」→ 顶栏变为 `导入视频首帧 · 拖动门线对齐分段起终点 · 左→右`，再切回脚过线模式正常。
3. **参考帧浏览**：开抽屉（`drawerToggle` 位置），「首帧」→ `帧 0 / 约 71 · PTS 0.000s`；滑杆点击（SeekBar bounds 内）→ `帧 8 · PTS 0.266s`；点一次「下一帧」→ `帧 9 · PTS 0.300s`；速度按钮在 `0.25× ↔ 1×` 间切换成功；1× 速度从帧 3 播放约 2.5s 后到末尾 `帧 70 / 约 71 · PTS 2.333s` 自动停回「播放」态（说明播完自动停止符合预期；抽屉顶部视口裁掉滑杆下方帧号文本，需下滑抽屉才能看到 `帧 N`）。
4. **起点取点（自动脚点候选按钮路径）**：第 9 帧（画面跑者支撑脚清晰可见）点「设/重设起点」→ 出现提示 `请直接点画面中起点脚的落地位置`；点「标出本帧脚部点」→ IMAGE 模式 MediaPipe 报 `识别到 4 个脚部候选点，点下方按钮或在画面脚边点击确认`，预览上青色候选圆点准确落在双脚处。点候选按钮 `左脚踝 (10%, 75%)` → 起点锚点写入（`AutoFoot` 来源、标签左脚踝），自动进入第 ② 步；抽屉摘要核对到 `起点锚点：✓ 已取（帧 9 · 0.300s · 左脚踝）`。注意点「设/重设起点」后新增提示行会把下方按钮下移，自动化必须每次重新按文字查 bounds（本次首次按旧坐标点空，改实时查父容器后成功）。
5. **终点取点（画布手点 + 吸附路径）**：滑杆跳到 `帧 31 / 约 71 · PTS 1.033s` → 「设/重设终点」→「标出本帧脚部点」识别 4 个候选 → 关闭抽屉（拾取态保留）在全画幅 `importAnchorPickOverlay` 对应区域点支撑脚像素 `(2230,975)`（`placeWithFootSnap`）→ 两锚点派生两条严格平行竖门线（起点 x≈`0.1087`、终点 x≈`0.8742`），自动 `browseIndex=0` 跳回首帧，顶栏显示 `两条竖门线已按你的跑动位置生成 · 可切回首帧看叠层并确认`（无 `对齐中…`），确认圆钮 `enabled=true`。
6. **确认与自动分析**：点确认圆钮（desc `确认门线并开始分析`）→ 原子同步直达 `Analysis`，真实进度推进（`已解码并处理 19 帧` → `46 帧`，提示「仅显示真实阶段与处理帧数，不伪造百分比」），实测显示 `30.00 fps`。这组脚线（0.1087→0.8742）在该样本下自动分析结果为 **0 个正向候选**（`识别到 0 个正向候选` / `未找到自动候选，可全人工选帧`，排除反向 0、局部或非冲刺干扰轨迹 1 条）——**不宣称这组派生门线自动测速成功**，按设计进入人工复核。
7. **人工复核与保存**：点 `进入人工选帧（保留视频）` → 横屏 `Review`：点「后一帧」到 `帧 7 (8/71) · 0.233` 点「设为起点」（`起 0.233 · 终 --`、速度 `--`），再前进到 `帧 34 (35/71) · 1.133` 点「设为终点」→ `起 0.233 · 终 1.133`（精确等于屏幕显示帧 PTS 0.233s/1.133s），实时算出 `0.900 s` 与 `5.56 m/s`。点「确认复核结果」→ `ResultScreen` 显示 `已人工复核`、`0.900 s`、`平均速度 5.56 m/s · 20.00 km/h`、`PB 对比：未超当前 PB（9.38 m/s）` → 下滑点「保存成绩」→ 显示 `记录已确认（CONFIRMED）`、`PB 结果：已保存正式成绩（非当前 PB）`。
8. **DB + WAL + 快照核验**（连同 `-wal`/`-shm` 拉取只读打开，证据 `e2e/db_after_save/record_verification.json`）：新记录 `id = e8bd8fb6-3379-4c96-a6b5-0ca70caf22f9`、`status=CONFIRMED`、`startUs=233000`、`finishUs=1133000`（时长精确 0.900s，速度 `5.5556 m/s`）、`reviewed=1`、`createdAtEpochMs=1795842520000`（与受管副本 MP4 `mvhd` 解析出的 epoch 完全一致，来源 `mvhd`）；快照 `gatesVerified=true`、`gateAnchorMethod="FootCrossingPositions"`、`gateAnchorFrameTimestampsUs=[300000, 1033000]`（恰好为帧 9 与帧 31 的真实 PTS）、`actualFps=30.004286`；受管视频 4,078,264 字节完好未损。
9. **历史页与 PB**：重启进首页点底部「记录」→ 总数由 6 变 **7 条已确认记录**，下滑找到该卡显示 `5.56 m/s`、`标准跑道 · 11月28日 13:08`（按 MP4 训练时间展示，不是导入当天 12月30日）、`人工已确认`、`自动识别不完整，结果经人工确认`（截图 `e2e/37_history_our_record.png`）；PB 徽章仍在原有 9.38 m/s 记录上，未被覆盖。

### 4.5 本轮新增遗留与仍未验证清单（不计入通过）

1. **跨段 seek 长尾与 120fps 随机 seek 未达标（新发现，未修代码）**：748 帧片会话层跨段 P95 8.38s、局部步进 P95 6.53s；120fps 3495 帧片 266-lease 序列跑超约 9.8 分钟未完成（非冻结）。需要后续单独优化解码会话（例如不在 seek 时关闭重建 codec、seek 后对中间帧用 `skipNextFrame` 免位图转换、PTS 匹配改为容差/最近帧映射而非严格相等失败后整片从 0 回退）。`ReviewScreen` 真实手指滑动的端到端屏幕延迟未测。
2. **`poseInputMaxWidth` 保持 `null`**：已按 A/B 证据闭环（不启用预缩小）；预缩小在现有「先出全尺寸图再缩放」实现下本就无速度收益。
3. **脚点派生门线未跑出自动候选**：本组门线（0.1087→0.8742）在 E2E 样本上自动分析为 0 正向候选，最终成绩由人工复核真实帧产生；自动候选→直接成绩页在脚点派生门线下的组合未在这条样本上走成（自动候选链路本身在 12-29 版本已验）。
4. 既有未解决项照旧未验证/未通过：B4 60fps 实际仍锁 30fps；缺 `sprint_two_candidates.mp4` 导致的 3 项仪器 assumption 跳过；`sprint_two_candidates.mp4` 对应的双候选/反向排除与髋部样本测试未证明；现场卷尺对齐门线 + 计时灯 A/B/C 精度验证；`orientation=90` 旋转元数据导入端到端；长合集多趟与慢动作变速导出导入行为；孤儿恢复后「保存门线快照并重新分析」走完整复核保存；120fps 录制的完整自动分析跑完与精度；时间覆盖手工修改与准备秒数深度输入拼接。
5. **手机状态已恢复并留存记录说明**：已删除投放到 `/sdcard/Movies/sprint_e2e_anchor_src.mp4` 的临时副本及其媒体索引（相册原有视频零改动）；App 两个包均已 `am force-stop`，设备上无 `com.sprint`/`com.sprint.test`/`app_process` 残留进程；`stay_on_while_plugged_in=0`（注：重连时实测原值为 15，已按项目 SOP 用 `svc power stayon false` 恢复为 0）、`accelerometer_rotation=1`、`user_rotation=0`、`screen_off_timeout=60000`、屏幕方向竖屏 rotation 0。手机内新增了 1 条本轮 E2E 正式记录 `e8bd8fb6-3379-4c96-a6b5-0ca70caf22f9`（5.56 m/s、训练日期 11月28日 13:08，非 PB，可在 App 内按需手动删除），其余原有草稿/记录未删除。


## 5. 用户反馈修复：选参考帧被抽屉遮挡 & 点 ✅ 无反应（2026-12-30 晚已真机复验）

用户反馈：①选参考帧必须开右侧抽屉，人在画面右侧时被抽屉挡住选不准参考帧；②在页面上确定好起点门和终点门后点【✅】没反应。

### 根因（结合用户现场语义树 + 代码追踪确认）
- 用户在抽屉打开时把滑杆拖到 `帧 30 · PTS 1.000s`，跑者正处于画面右侧被抽屉遮挡处；`CameraSingleScreenShell` 中 `drawerScrim`/`sideDrawer` 画在 `rightAction`（✅）与 `overlayContent`（校验警告/保存错误）**上层**，抽屉一开 ✅ 和提示都被盖住或变暗。
- `ImportFootAnchorWorkspace` 顶栏写「在画面点脚位置」，但 `pickingOnCanvas` 初始为 `false`，首屏直接在画面点脚不生效；而画布上的绿/红门线始终可拖，用户直接在页面拖门线不会生成 `startAnchor`/`finishAnchor`，但脚过线模式的 `primaryActionEnabled` 又强制要求两锚点齐全。
- 不满足条件时 `CameraConfirmCircleButton` 用 `.clickable(enabled=false)` 静默吞掉点击，页面零反馈；抽屉打开点画布取点也会点到 `drawerScrim` 变成只关抽屉。

### 修改内容（未改测量数学与默认 `poseInputMaxWidth=null`）
1. **主画面底部常驻 54dp 选帧/取点条**（新增 `CameraSingleScreenShell(bottomControlContent)` 与 `SiteSetupScreen(staticBottomContent)` 插槽，位于壳层抽屉遮罩之下、抽屉关闭时完整露出，顶边在 y≈1050 不挡脚底）：
   - 包含 `①起点`/`②终点`/`标出脚点`（`importPickStartAnchor`/`importPickFinishAnchor`/`detectFootPointsButton`）、`上一帧`/滑杆/`下一帧`（`importBrowsePrevFrame`/`importBrowseSlider`/`importBrowseNextFrame`）、帧号与 PTS 文案、`播放`（`importBrowsePlayPause`）、`首帧`（`importJumpFirstFrame`）——以上 tag 移出抽屉在底部条各保留唯一一份实例；抽屉保留模式切换、共享角度、交换/清除锚点、足部候选标签按钮与慢放/起点帧/终点帧跳转。
2. **首屏画布点脚默认可用**：`pickingOnCanvas` 初始 `true`；取到起点后暂关画布拾取防误触并高亮/提示点底部 `②终点`（`②终点` 按钮打开终点拾取），两点齐全自动生成平行门线跳回第 0 帧。
3. **手拖门线合法可确认且来源诚实**：`SiteSetupScreen(onManualGateChange)` 捕获用户拖动门线/端点置 `manualGateEdit=true`；纯函数 `evaluateImportConfirmReadiness`（`ui/setup/ImportConfirmReadiness.kt`）统一判定：两锚点且未手改 → `gateAnchorMethod="FootCrossingPositions"` + 两点真实 PTS；有手拖门线且几何有效/帧对齐 → 允许确认并记 `gateAnchorMethod="ManualGateAdjustment"`、时间戳空列表；首帧模式记 `ManualFirstFrame`。
4. **✅ 永不静默吞点击**：`CameraConfirmCircleButton` 新增 `onDisabledClick`（`.pointerInput` 仅在 `!enabled` 时注册点击，启用态不双触发，同时保留 `Disabled` 语义供 `assertIsNotEnabled` 使用），点击禁用态立即在底部左下 `importGateSaveError` 橙色横幅显示具体原因（几何未就绪、帧未对齐、正在识别脚点或尚未定门线），并在用户修改门线/取点后自动清除；壳层 `overlayContent` 移到抽屉遮罩之后绘制，抽屉开着也能看清错误提示。
5. `docs/DESIGN-visual.md` §5 与 `AGENTS.md` §8 已同步上述底部主流程控制条例外与 tag/插槽约定。

### 测试与真机复验（最终装机包）
- JVM：新增 `ImportConfirmReadinessTest` 8 项，全套 `./gradlew.bat testDebugUnitTest assembleDebug assembleDebugAndroidTest` **74 套件 338 项 0 失败/0 跳过**（日志 `build/ux-fix-final-build.log`）。
- 最终 APK SHA-256（手机端 `sha256sum` 已核对一致）：
  - 主包 `cecfeb3df1c76a107daacdd588f12ff95f26acdec63d737d0d684542e86e99a7`
  - 测试包 `2c3f8b0a537506e131db13f13256304da503e63bdd70c15aa296d16a9864f826`
- 全量 `am instrument`：**84 个方法 = 81 通过 / 0 失败 / 3 assumption 跳过**（既有缺样本 3 项跳过；新增 `ImportVideoSetupScreenTest` 两个触摸测试验证禁用 `assertIsNotEnabled` 下 `performTouchInput` 触发原因、启用 `performTouchInput` 只触发一次 `onDone`），原始输出 `instrument-ux-fix-full-final.txt`（`Time: 146.775`）。此前针对性跑 `ImportVideoSetupScreenTest`+`SiteSetupScreenTest`+`CaptureScreenTest` 12/12 通过（`instrument-ux-fix-shell-ui.txt`）。
- 真机场景 A（用户手拖门线路径）：抽屉全程关闭 → 未动门线点禁用 ✅ 立即弹出原因横幅（截图 `e2e/ux02_disabled_reason.png`）→ 在画面拖动绿/红门线后 ✅ 变 `enabled=true`（`e2e/uxb02_after_manual_drag.png`）→ 点 ✅ 成功进入 `Analysis` 自动分析，侧车 `gatesVerified=true`、`gateAnchorMethod="ManualGateAdjustment"`、`gateAnchorFrameTimestampsUs=[]`（`e2e/ux_manual_gate_confirm_verify.json`，草稿 `ed85a7d7-a3ff-42b2-b3b9-9bf9912be996`）。
- 真机场景 B（不开抽屉选右侧跑者参考帧点脚路径）：抽屉全程未开，点底部滑杆跳帧 → `帧 27/71 · 0.900s` 跑者在画面右侧完全无遮挡且双脚位于底条上方（截图 `e2e/uxc02_frame28_unobstructed.png`）→ 回起点参考帧点 `①起点` 再点画面脚位（`起点✓`）→ 底部滑杆到终点参考帧点 `②终点` 再点画面脚位 → 生成两条平行竖门线并回第 0 帧、`起点✓`/`终点✓`、✅ 珊瑚红可用（截图 `e2e/uxc06_gates_derived_no_drawer.png`）→ 点 ✅ 直达 `Analysis`，侧车 `gateAnchorMethod="FootCrossingPositions"`、`gateAnchorFrameTimestampsUs=[200000, 833000]`（`e2e/ux_no_drawer_foot_confirm_verify.json`，草稿 `5c25aa82-2c4f-45ab-bf4a-002a202bb9ef`）。
- 收尾：两条确认测试只走到 `Analysis` 未保存正式成绩（对应草稿保持 `INCOMPLETE`、不影响 PB 与历史；另有早期 UX 验证草稿可在存储页手动删除）；投放到 `Movies/sprint_e2e_ux_src.mp4` 的临时视频副本与媒体索引已删除；手机已恢复 `stay_on=0`、`accelerometer_rotation=1`、`user_rotation=0`、`screen_off_timeout=60000`，App 已停止且无 `com.sprint`/`app_process` 残留进程。工作区改动未 `git commit`/`push`。
