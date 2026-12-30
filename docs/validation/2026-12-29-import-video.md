# 导入本地训练视频测速验证报告

日期：2026-12-29
设备：vivo X100（`10ADBX01L30024E`，V2309A / PD2309）
设计规格：`docs/superpowers/specs/2026-12-29-import-video-analysis-design.md`
实施计划：`docs/superpowers/plans/2026-12-29-import-video-analysis.md`
规格/质量复审结论：`SPEC_PASS` / `QUALITY_PASS`（首轮审查 1 Blocker + 3 Major + 2 Minor 全部修复并复审通过）

## 1. 功能交付摘要

- **首页入口**：在“开始测试”（唯一珊瑚色主按钮 `homePrimaryCta`）下方、“同条件最佳”上方新增整宽次级按钮“导入视频”（`homeImportVideoButton`）；无场地空态也提供。导入中显示进度文案（`homeImportStatus`）并防并发重复发起。
- **SAF 选片与私有副本**：`ActivityResultContracts.OpenDocument`（`video/*`）选片；在 vivo X100 上系统打开的是 OriginOS `com.android.filemanager` 视频选择器（带“安全访问文件”隐私横幅与预选 1 项行为）。文件字节被复制到 App 暂存目录并经 `VideoStore.finalizeVideo` 落入 `files/videos/<draftId>.mp4`，相册原文件只读、不修改不删除。未新增任何 Manifest 权限。
- **落地草稿保护**：导入复制成功后立即写侧车与 Room `INCOMPLETE` 草稿（默认 `MaxSpeed` / 助跑沿用当前场地模板（默认 30m）/ **分段固定默认 5m（`distanceMm=5000`）** / `reason="ImportedVideo"` / 显式 `gatesVerified=false`），`createdAtEpochMs` 直接写入视频创建时间。未确认前退出/返回也保留草稿与视频，存储页可继续分析或删除。
- **横屏首帧标定**：新路由 `SprintDestination.ImportSetup`（`SensorLandscape`，codec `"IS|..."`，`viewModel(key="import-setup-<entryId>")` 保证旋转不丢门线）。复用 `SiteSetupScreen` 新增的静态首帧模式（`staticPreviewFrame` + `StaticPreviewMeta`）：
  - 不连相机、不弹相机权限、不 PixelCopy、不显示参考构图叠层；
  - `VideoAspectFrame` 内叠放 `Image` 与 `GateOverlay`，门线归一化坐标与画面像素 1:1 对应，支持整线拖动、端点倾斜拖动与抽屉数值/角度微调；
  - 抽屉显示视频信息卡（`importVideoInfoCard` / `importVideoCreatedAtText` / `importVideoFpsText`）与文件名、训练时间及来源、帧率来源（`PTS 实测` / `标称帧率`）、分辨率与时长；隐藏镜头/拍摄帧率/三级准备窗口/场地名称等离线无关项；分段距离字段 `segmentDistance` 默认 `5` 可改。
- **确认与自动分析衔接**：确认后先算 `buildConfirmedImportedSnapshot`（含 `validateGateCalibrationForSave`），在 `NonCancellable + Dispatchers.IO` 原子段内完成侧车写入、`updateDraftMeasurementConfig`（同步 Room `target/runUpCm/distanceMm/configSnapshotJson` 且仅作用非 `CONFIRMED` 行）与回读核对；失败尝试恢复原侧车 JSON 并在 `importGateSaveError` 提示，绝不带不一致协议启动分析。成功后 `replaceCurrent(Analysis)`（且仅当当前页仍是该 `ImportSetup` entryId）直达自动分析，跳过二次标定，随后走既有候选选择、多候选选本人、`ReviewScreen` 人工复核、`ResultScreen` 保存正式成绩与 PB/历史链路。门线确认不写全局场地模板库。

## 2. 最终构建产物与本地测试

- 干净构建命令：`./gradlew.bat clean testDebugUnitTest assembleDebug assembleDebugAndroidTest --console=plain`，退出码 0（日志 `build/import-video-final-build.log`）。
- 主 APK：`app/build/outputs/apk/debug/app-debug.apk`
  - SHA-256：`7eb621f85a064da030bd2b8129f98576dca9e55b919de0f2f43614a4cf73bdf9`
  - 已核对手机当前安装的 `base.apk` 拉取哈希与该值**完全一致**。
- 测试 APK：`app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk`
  - SHA-256：`7b0a926b9adcb8edaea41878aa902dcff9b1e45112b82b264bfe986156321a71`
- `pose_landmarker_lite.task` SHA-256：`59929e1d1ee95287735ddd833b19cf4ac46d29bc7afddbbf6753c459690d574a`（未变）。
- **离线权限**：最终合并 Manifest 与 APK `aapt dump permissions` 均不含 `INTERNET`、`ACCESS_NETWORK_STATE`（亦无 `READ_MEDIA_VIDEO` 等存储权限）。
- **JVM 单测**（解析 `app/build/test-results/testDebugUnitTest/*.xml`）：**63 个套件，300 项通过，0 failures / 0 errors / 0 skipped**。新增覆盖：PTS 帧率估算（CFR/VFR/长暂停/异常输入）、`AnalysisResult.measuredFrameRate`、MP4 `mvhd` v0/v1 与 1904 epoch 换算（含 `moov` 在尾部、64 位 size、`size==0`、非法值拒绝）、文件名时间与四级优先级回退、lastModified 秒/毫秒归一、快照新 provenance 字段 codec/canonical/标定保留、默认 5m 与 `gatesVerified=false`、确认快照协议与减速/帧率回退、DAO fake 与 `SprintRepository.updateDraftMeasurementConfig`、侧车 `delete` 安全校验、`ImportSetup` 路由编解码 round-trip 与横屏策略。
- Room 数据库 **version 保持 2 不变**（只新增一条 `UPDATE` DAO 查询，无 schema 迁移）。

## 3. vivo X100 仪器测试（直接 `am instrument`，非 UTP）

- 安装方式：只使用 `adb install -r`（装前亮屏、`wm dismiss-keyguard`、`svc power stayon true`），主/测试包各一次安装成功；未使用 `uninstall` 或 UTP。
- 运行命令：`am instrument -w -r com.sprint.test/androidx.test.runner.AndroidJUnitRunner`。
- 最终结果（针对上面精确哈希的安装包）：**共 77 项 = 74 通过 / 0 失败 / 3 按 assumption 跳过**（按每个测试方法 `INSTRUMENTATION_STATUS_CODE` 汇总；`INSTRUMENTATION_CODE: -1` 为 instrument 结束码）。
- 原始输出证据：`docs/validation/evidence-2026-12-29-import-video/instrument-full-final.txt`。
- 3 项跳过与基线一致，均为缺 `app/src/androidTest/assets/sprint_two_candidates.mp4` 样本的 `AssumptionViolatedException`：
  - `CodecVideoFrameDecoderTest.realSampleDecodesEveryExtractorFrameInPresentationOrder`
  - `MediaPipePoseEngineTest.realSampleProducesVisibleHipAndResourcesCloseIdempotently`
  - `SprintAnalyzerTest.realSampleReturnsTwoForwardCandidatesAndNoReverseCandidates`
- 新增仪器测试覆盖：`HomeScreenTest` 导入次级入口与空态/有场地兼容、`ImportVideoSetupScreenTest` 静态首帧无权限 Banner/无镜头项/默认 5m/抽屉开关圆钮位置不变/确认回调、默认 5m 编辑与错误卡展示、`DraftMeasurementConfigUpdateDaoTest` 真实 Room 内存库协议列同步与 `CONFIRMED` 拒绝更新、`HomeScreenTest` 既有 `ctaTop < pbTop < changeSiteTop` 断言保持通过。

## 4. 真机端到端验证（真实训练视频导入 → 分析 → 复核 → 正式成绩与日期归属）

### 4.1 已验证链路（手机实测）

1. 首页点“导入视频”进入 vivo 文件选择器，选定相册既有视频后 App 自动切到横屏 `ImportSetup`：
   - 首帧真实解码非黑，按比例居中，绿起点线与珊瑚终点线（含端点手柄、圆环、方向徽章）叠在画面上，右侧唯一白描边珊瑚圆钮；
   - 顶栏显示 `5m · 30.0fps`，状态提示“导入视频首帧 · 拖动门线对齐分段起终点”。
   - 截图：`manual-import-setup-landscape.png`（节点摘要 `manual-import-setup-nodes.txt`）。
2. 确认门线后进入 `Analysis`（竖屏），直接自动分析，不进入二次标定页；进度页如实显示“正在本地离线分析 / 当前阶段：提取髋部轨迹 / 已解码并处理 11 帧（仅显示真实阶段与处理帧数，不伪造百分比）”（截图 `manual-import-analysis.png`）。分析成功页右上角显示 PTS 实测 **`30.01 fps`**（而非模板里的 60fps），示例单次识别输出“识别到 1 个正向候选 / 分段 0.700 s / 7.14 m/s”（截图 `03-analysis-candidate-measured-fps.png`）。
3. 多链路进入 `ReviewScreen`（横屏）人工复核：真实解码帧出图、起终点门线与髋部参考点叠加、时间轴与逐帧按钮可用（截图 `04-review-screen.png`），点击“确认复核结果”进入结果页并“保存成绩”写入 `CONFIRMED`。
4. 历史页与详情核对：
   - 历史列表按训练日期倒序排列：导入 `2026-12-20` 的记录排在 `今天 18:07`、`今天 15:28` 两条之后，卡片显示 **`标准跑道 · 12月20日 13:15`**（截图 `08-history-imported-12-20-visible.png`）；
   - 同协议趋势按 `createdAtEpochMs` 排布，导入记录参与时间序列（当时截图文案 `共 3 条同协议记录 · 7.843 → 9.375 → 5.395 m/s`）。
   - 注意：历史卡整卡点击对自动化脚本中直接点内部 `Text` 坐标偶有不响应，未影响卡片展示、排序与数据库断言（详情 `createdAt` 已由 Room DB 直接精确验证）。

### 4.2 数据库 + WAL 最终核对（4 条不同源视频正式成绩）

为拿到最新提交，把 `sprint.db`、`sprint.db-wal`、`sprint.db-shm` 一起只读拷出用 SQLite 打开（只读 `cat` 主库会漏掉 WAL 未 checkpoint 的新提交——这是本次实测踩到的读取坑）。原始摘要保存在 `evidence-2026-12-29-import-video/imported-db-records-final.txt`。

| 源视频（相册原文件未变） | 状态 | 成绩/速度 | 人工已确认 | 自动建议起终点 PTS（µs） | 确认后保存 PTS（µs） | `createdAtEpochMs` 本地时间 | 快照 `videoCreatedAtEpochMs` 一致 | `actualFps`（PTS 实测） |
|---|---|---|---|---|---|---|---|---|
| `video_20261220_131656.mp4` | `CONFIRMED` | 0.63752s / 7.84 m/s | 是 | `503341` / `1203520` | `566000` / `1203520` | `2026-12-20 13:15:49` | 完全一致 | `30.0081` |
| `video_20261225_175452.mp4` | `CONFIRMED` | 0.733s / 6.82 m/s | 是 | `500000` / `1233000` | `500000` / `1233000` | `2026-12-25 17:53:40` | 完全一致 | `30.0058` |
| `video_20261128_130925.mp4` | `CONFIRMED` | 0.624137s / 8.01 m/s | 是 | `314647` / `938784` | `314647` / `938784` | `2026-11-28 13:08:40` | 完全一致 | `30.0043` |
| `video_20261128_130118.mp4` | `CONFIRMED` | 0.633s / 7.90 m/s | 是 | `533000` / `1166000` | `533000` / `1166000` | `2026-11-28 13:00:50` | 完全一致 | `30.0107` |

- 4 条正式成绩均满足：**Room `createdAtEpochMs` == 导入草稿初始 `createdAtEpochMs` == 快照 `videoCreatedAtEpochMs`（MP4 `mvhd` 创建时间，来源标签 `mvhd`）**；保存后 `confirm` 没有把时间覆盖成今天。相册原文件大小与 mtime 未变（例：`video_20261220_131656.mp4` `2227746` 字节 `2026-12-20 13:15`；`video_20261225_175452.mp4` `2931226` 字节 `2026-12-25 17:53`）。
- 自动与人工一致性（**非绝对精度声明**）：4 条已保存成绩中 **3 条自动建议起终点与最终保存 PTS 完全相同**；第 1 条为人工在复核页将起点后移了 `62,659 µs`（约 63ms）后确认。没有计时灯同步参照，**不宣称绝对测速精度**；且导入门线默认位置未经现场卷尺标定对齐，上述速度数值只用于验证流程与字段正确性，不代表真实跑速测量精度。
- 全部 4 个文件的 `videoCreatedAtSource` 均为 `mvhd`，没有触发兜底；PTS 实测帧率均约 `30.004–30.011 fps`（对应 vivo 的 30fps VFR 录像），验证了帧率解析不依赖模板 60fps 配置。

### 4.3 手机当前保留状态与测试产物

- 系统设置已恢复：`stay_on_while_plugged_in=0`、`accelerometer_rotation=1`、`user_rotation=0`（`screen_off_timeout` 原值 60000 未改）；无残留测试 `app_process` 进程。
- 手机上未卸载或清除任何 App 数据。除了原有的正式记录与草稿外，保留了验证期间产生的导入草稿/记录和私有视频副本（其中 **4 条 `CONFIRMED` 导入正式记录**，以及若干用户重复导入或中途返回留下的 `INCOMPLETE` 导入草稿——这些草稿在存储页可见，可按需“继续分析/复核”或在存储页手动删除草稿）。原相册文件全部完好。
- 电脑端验证时临时拉取的 4 个用户视频副本和临时 DB 副本已从 `build/` 删除。

## 5. 未验证 / 注意事项与踩坑记录

1. **B4 60fps 未修复**：本功能离线分析导入视频，与 Camera2 拍摄帧率无关，不触碰 B4 状态（X100 普通会话仍锁约 30fps；导入相册视频恰好实测约 30fps，用户两天后的实拍验证仍需注意 B4）。
2. **`orientation=90` 旋转元数据样本未单独跑端到端**：导入分析链路的旋转与比例对齐复用 `CodecVideoFrameDecoder.orient`（`Matrix.postRotate`）与 `VideoAspectFrame`（代码审查通过），本机抽样到 `video_20261226_123003.mp4` 带 `orientation=90` 元数据，但本轮 4 条端到端保存的视频均为 `orientation=0` 横屏画面；竖幅/90° 旋转视频可在用户后续使用中顺手验证。
3. **vivo 文件选择器自动化坑（记录供后续 SOP 参考）**：
   - SAF `OpenDocument` 打开的是 `com.android.filemanager`，网格视图滑动会触发滑选，进入时可能预选 1 项；单选点击结果有时直接回调返回，有时停在待点“完成”状态。
   - 在搜索框用 adb `input text` 注入 `video_20261226_122844` 会被 vivo 输入法自动纠错/插入破折号变成 `Video61226—m—122844`，导致搜索 `找到 0项文件`——**这只是外部 `adb input text` 输入法的坑，真人手动选文件不受任何影响**。
   - 读取 Room 数据库验证必须连同 `-wal`/`-shm` 一起读取，否则读到的是旧主库快照。
4. **长时间/多趟合集边界**：分析对整段视频逐帧解码跑 MediaPipe（`windowSeconds` 不限制导入分析长度）；单草稿对应一条正式成绩、每轨迹最多一个候选。慢动作变速导出的视频按播放 PTS 计时（不做倍率反推）。
5. **绝对精度**：无计时灯同步参照，本轮不宣称绝对测速精度；两天后的现场 A/B/C 真人跑动与户外参考比对仍在待验证清单。
