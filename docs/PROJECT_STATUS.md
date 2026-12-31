# Sprint 项目交接与当前状态

更新时间：2026-12-30（最新批次「训练记录管理补充：详情页删除记录保留视频、详情页重新复核校准、首页重复导入提示复核」叠加在前序脚点标定与性能优化批次之上，已一并提交并推送到 GitHub `origin/main`——干净构建通过、JVM 351 项全过、vivo X100 全量 `am instrument` 89 项中 86 过/0 败/3 基线 assumption 跳过，三大功能真机 UI E2E 通过，手机已装最新包；B4 60fps 与跨段 seek 长尾仍未修复，详见第 **3.6** 节与第 **3.5** 节）

> **最新工作批次提示（2026-12-31 上午已收尾完成并装机验证）**：「借鉴 VBT 的极简 UI 重构 + 默认 120fps + 帧率双勾修复」批次**已在 vivo X100 完成全部真机验证并安装最终包**（未提交 git）。当前手机安装主包 SHA-256 **`9776092aa5c09d87fcc6bb6592fca13875a947be78f63e15df849f2f19400795`**、测试包 **`1e393b6452c467b4f55f563c5f390df82796234cf5aa2a142eb2f3574a5cf1b7`**（均核对设备端一致）。该精确组合真机 4 个 UI 测试类 **40/40 全过**、全量 `am instrument` **92 项 = 89 过 / 0 败 / 3 基线跳过**；120fps 实拍 MP4 `stts` 实测 **120.1fps** 且画面明亮非黑帧；默认 120fps、帧率单勾与 60fps HAL 提示均实测通过。系统设置已恢复（`accel=1`/`rotation=0`/`stay_on=0`）。完整证据见 `docs/validation/2026-12-30-vbt-ui-device-test.md`（§5 为最终收尾）与 `docs/validation/evidence-2026-12-30-vbt-ui/`。

> **当前工作区状态提示（2026-12-30）**：脚过线位置两步锚定工作台、关键帧 seek 浏览会话、复核帧动作门控、轨迹复用候选即时重算、分析流水并行，以及训练记录管理补充（删除记录保留视频、详情页重新复核、重复导入提示复核）均已提交推送到 `origin/main`（具体提交哈希见 `git log`）。已验/未验边界见第 **3.5** 与 **3.6** 节及 `docs/validation/2026-12-30-foot-anchor-perf.md`、`docs/validation/2026-12-30-history-manage.md`。下方第 3 节描述的是更早一轮推送 `653f978` 的 APK 与验证数据（历史参考）。

## 1. 当前阶段摘要

Sprint 是原生 Android 单手机短跑分段测速 App（包名 `com.sprint`，桌面名 SprintLab）。最新一轮已完成**导入本地训练视频测速**并在 vivo X100（`10ADBX01L30024E`）真机验证（含用户手动多次导入测试）：
- 首页在“开始测试”（唯一珊瑚主按钮）下方新增次级按钮“导入视频”（`homeImportVideoButton`），经 SAF `OpenDocument`（`video/*`）选片，复制到 App 私有 `files/videos/<draftId>.mp4`（相册原文件只读不动、无新增权限），先落 `INCOMPLETE` 草稿（默认分段 5m、`reason="ImportedVideo"`、`gatesVerified=false`），中断可在存储页恢复。
- 新横屏路由 `ImportSetup` 复用 `SiteSetupScreen` 静态首帧模式（`VideoAspectFrame` 内 `Image`+`GateOverlay` 1:1 对齐、不连相机/权限/参考图），用户拖门线/调协议（分段默认 5m 可改）后点右侧唯一珊瑚圆钮确认；确认快照与 Room 协议列在 `NonCancellable` 原子段同步（`updateDraftMeasurementConfig`，Room version 仍为 2），成功直达 `Analysis` 自动分析，候选、人工复核、正式保存与实时拍摄一致。
- 帧率优先用真实 PTS 时间戳估算（`estimateMeasuredFrameRateFromTimestampsUs`，`AnalysisResult.measuredFrameRate` 写入保存快照 `actualFps`），不依赖模板 60fps 配置。
- 成绩时间归属视频创建时间：主来源为 MP4 `mvhd` `creation_time`（UTC epoch，本机验证 vivo `date_taken=0` 不可用而 `mvhd` 正确），回退文件名时间/原文件修改时间/导入时间（兜底有明示警告）；写入草稿 `createdAtEpochMs` 并在 `confirm` 保留，历史/趋势/首页 PB 日期自动按训练时间显示。
- 前序任务导向 UI 重排细节与证据见 `docs/superpowers/specs/2026-12-29-task-focused-ui-design.md`、`docs/validation/2026-12-29-task-focused-ui.md`。

本轮设计、计划与报告：
- `docs/superpowers/specs/2026-12-29-import-video-analysis-design.md`
- `docs/superpowers/plans/2026-12-29-import-video-analysis.md`
- `docs/validation/2026-12-29-import-video.md`（最终 APK 哈希、300 项 JVM、77 项 instrument、4 条不同源视频导入正式成绩的 DB+WAL 证据与截图）。
- 前序相机/帧率报告：`docs/validation/2026-12-29-fix-verification.md`（B4 根因数据与黑帧回滚经过）、`docs/validation/2026-12-29-x100-device-test.md`（SOP 与踩坑细节）。

## 2. 继续新对话时先读

1. `docs/PROJECT_STATUS.md`（本文件，先看顶部工作区提示与第 3.5 节）
2. `docs/validation/2026-12-30-foot-anchor-perf.md`（本轮未提交批次的已验/未验清单、MediaPipe Bitmap 回收与 vivo `fast_freezer` 实锤根因）与 `docs/superpowers/specs/2026-12-30-import-foot-anchor-and-performance-design.md`
3. `AGENTS.md`（构建/测试纪律、最新 vivo 冻结/超级守护/MediaPipe 所有权 SOP、第 8 节路由与抽屉 testTag 规则）
4. `docs/validation/2026-12-29-x100-device-test.md`（首轮完整踩坑：UTP 卸载风险、vivo 后台弹出权限、uiautomator/Compose 测试陷阱）
5. `docs/superpowers/specs/2026-12-28-sprint-speed-app-design.md`、`docs/DESIGN-visual.md`

## 3. 最终构建产物与验证状态

- 主 APK（导入视频版，本地与手机已安装包哈希一致）：`app/build/outputs/apk/debug/app-debug.apk`
  - SHA-256：`7eb621f85a064da030bd2b8129f98576dca9e55b919de0f2f43614a4cf73bdf9`
- 测试 APK：`app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk`
  - SHA-256：`7b0a926b9adcb8edaea41878aa902dcff9b1e45112b82b264bfe986156321a71`
- 干净构建 `./gradlew.bat clean testDebugUnitTest assembleDebug assembleDebugAndroidTest --console=plain` 成功，日志 `build/import-video-final-build.log`。
- **JVM**：63 个套件、**300 项全部通过（0 failures / 0 errors / 0 skipped）**，解析自 `app/build/test-results/testDebugUnitTest/*.xml`。
- **真机 `am instrument`**（直接运行，非 UTP）：77 项 = **74 通过 / 0 失败 / 3 缺样本合法跳过**（跳过项与基线相同，均因缺 `sprint_two_candidates.mp4`）。最终原始输出 `docs/validation/evidence-2026-12-29-import-video/instrument-full-final.txt`。
- **真机端到端走查**：首页导入按钮、vivo 文件选择器（`com.android.filemanager`）、横屏首帧门线标定与拖门线、确认直达自动分析（PTS 实测约 30.01fps）、候选与人工复核、保存正式成绩、历史按训练日期排序与趋势归属均已验证，证据目录 `docs/validation/evidence-2026-12-29-import-video/`。
- 权限合规：合并 Manifest 与 APK 均不含 `INTERNET`、`ACCESS_NETWORK_STATE`、`datatransport`，无新增存储权限；`pose_landmarker_lite.task` SHA-256 未变。
- 规格符合性与代码质量审查均通过（复审 `SPEC_PASS` / `QUALITY_PASS`）。

## 3.5 新一轮未提交批次：脚过线参考帧标定与性能优化（已补验全量回归、A/B 与 UI 端到端；遗留 seek 长尾）

- 设计文档：`docs/superpowers/specs/2026-12-30-import-foot-anchor-and-performance-design.md`；验证报告与证据：`docs/validation/2026-12-30-foot-anchor-perf.md`（含第 4 节重连后补验详情）、`docs/validation/evidence-2026-12-30-foot-anchor-perf/`（含 `instrument-full-final-clean.txt`、`bench-results/`、`e2e/`）。未 commit / 未 push。
- **当前最终本地产物（含用户反馈后的选帧/✅ UX 修复，2026-12-30 下午最新已装手机）**：`./gradlew.bat testDebugUnitTest assembleDebug assembleDebugAndroidTest` 退出码 0，**JVM 74 套件 338 项全部通过（0 失败/0 跳过）**，日志 `build/ux-fix-final-build.log`：
  - 主 APK `app/build/outputs/apk/debug/app-debug.apk` SHA-256 **`cecfeb3df1c76a107daacdd588f12ff95f26acdec63d737d0d684542e86e99a7`**（已装机核对设备端哈希一致）。
  - 测试 APK `app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk` SHA-256 **`2c3f8b0a537506e131db13f13256304da503e63bdd70c15aa296d16a9864f826`**（已装机核对一致；注：此前无 UX 修复的干净构建哈希为 `51a6a5a…` / `8c3cabd0…`，已被本次 UX 修复取代）。
  - 合并 Manifest 与模型 SHA-256 合规未变。
- **当前全量 `am instrument` 已通过（实测，针对上述 `cecfeb3d` + `2c3f8b0a` 包）**：**84 个方法 = 81 通过 / 0 失败 / 3 assumption 跳过**（新增 2 个触摸点击测试后比上轮 82 多 2 个），`Time: 146.775`、`OK (84 tests)`、`INSTRUMENTATION_CODE: -1`；原始输出 `docs/validation/evidence-2026-12-30-foot-anchor-perf/instrument-ux-fix-full-final.txt`（此前 `8c3cabd` 干净包的 82 项 79 过 0 败 3 跳记录仍保存在 `instrument-full-final-clean.txt`）。
- **参考帧遮挡与 ✅ 点击无反应 UX 修复（用户反馈，已修复并真机实测）**：根因是①选帧控件只在抽屉里、抽屉遮挡右侧跑者且遮罩盖住 ✅ 与提示层；②`pickingOnCanvas` 初始 false 导致首屏点脚无效；③手拖画面门线不置锚点，而脚过线模式 ✅ 强制要两锚点，且禁用态静默吞点击。修复：底部 54dp 常驻选帧取点条（抽屉外、避脚底）、首屏即可点脚、手拖门线也可确认且快照如实记 `gateAnchorMethod="ManualGateAdjustment"`（脚点派生仍为 `FootCrossingPositions`）、✅ 禁用点击弹明确原因横幅。真机实测两条路径均无需开抽屉直达 `Analysis`（证据 `e2e/ux*` 截图与 `ux_manual_gate_confirm_verify.json` / `ux_no_drawer_foot_confirm_verify.json`），详情见验证报告 §5。
- **A/B 基准已完成并决定 `poseInputMaxWidth` 保持默认 `null`**：在 3 条不同日期源的真实跑步导入视频（38/53/71 帧）上，顺序 vs 原尺寸流水 `trackSamples` 逐浮点位与候选完全一致，流水提速 **1.37× / 1.27× / 1.18×**。预缩小 1280 髋部误差 P95 为 8.83 / 203.27 / 13.01px，960 为 36.82 / 30.14 / 9.66px，**两档三条全部超 P95 ≤ 2px 门槛**，且 V2 匹配率仅 57.9%/15.8%、V3 在 1280 下轨迹 1→4 分裂并丢候选；同时预缩小在现实现（先全尺寸解码出图再 `copyScaledBitmap`）下几乎无速度收益（约 0.92～1.08×），故生产默认不改。
- **新工作台 `ImportFootAnchorWorkspace` 真机 UI 端到端已走通**：SAF 导入 → 双模式切换/播放/慢放/滑杆/逐帧/首帧跳转 → 起点用自动足部候选按钮（识别 4 候选，选「左脚踝 (10%, 75%)」）、终点用画布手点吸附 → 两条平行竖门线并自动回第 0 帧、确认钮启用 → 确认直达自动分析（侧车 `gatesVerified=true`、`gateAnchorMethod=FootCrossingPositions`、`gateAnchorFrameTimestampsUs=[300000,1033000]`）。**边界**：这组脚线（0.109→0.874）下自动分析为 **0 正向候选**，随后经「进入人工选帧」在真实显示帧 0.233s/1.133s 设点（0.900s / 5.56 m/s）复核保存为 `CONFIRMED`（记录/草稿/受管视频 ID `e8bd8fb6-3379-4c96-a6b5-0ca70caf22f9`），`createdAtEpochMs` 与 MP4 `mvhd` 完全一致，历史按训练日期 `11月28日 13:08` 展示，PB 仍为 9.38 m/s。
- **新发现的未修性能瓶颈（实测）**：候选纯重算中位 0ms / P95 1ms（27 样本）、`loadTimeline` 179.8ms（748 帧）、会话热缓存命中 P95 1ms；但 `ReviewFrameDecoderSession` 跨段冷 seek 长尾严重（748 帧片跨段序列 P95 **8.38s**、max **16.36s**，局部步进 P95 **6.53s**；120fps 3495 帧片 266-lease 序列跑约 9.8 分钟仍满核解码未完成、非冻结），未达 0.3～0.5s 目标。根因已定位：非顺序前进每次关闭重建 `MediaCodec`、`seekAndDecodeByPts` 对关键帧到目标间每个中间帧做 `nextPreview` 位图转换而非 `skipNextFrame`、PTS 严格相等失败即回退从第 0 帧顺序解码。`ReviewScreen` 真实手指到屏幕出图延迟未测。
- **重要已修复隐患与 SOP**：① `MediaPipePoseEngine.detect` 不再 close `MPImage`（防 `BitmapImageContainer.close()` 回收调用方 Bitmap），已真机验证；② 非 UI 长测试用 `ActivityScenario` 保持前台防 vivo `fast_freezer`；③ vivo「超级守护」蓝链实测在 `(630,1161)` 附近（应以 uiautomator 实时 bounds 为准），vivo 密码须用户本人手输；④ 抽屉点「设/重设起点/终点」会新增提示行下推按钮，外置 UI 自动化每次须重新按文字查可点击父容器中心。

## 3.6 最新批次：训练记录管理补充（已在 vivo X100 实测验证并推送 `origin/main`，取代 §3.5 的旧 APK 哈希）

- 完整验证报告与证据：`docs/validation/2026-12-30-history-manage.md`、`docs/validation/evidence-2026-12-30-history-manage/`（含 `instrument-full-final.txt`、各阶段截图/XML/DB 校验 JSON 与复现脚本）。已提交并推送到 GitHub `origin/main`（哈希见 `git log`）。
- **当前最新已装手机且设备端哈希核对一致的产物**：
  - 主 APK `app/build/outputs/apk/debug/app-debug.apk` SHA-256 **`8b7b61bc3e0b109098ce52b5881f94257046ee187cb52523a6d9b750948ac5dd`**
  - 测试 APK `app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk` SHA-256 **`2f75f2b29b582331bbf2e53133bae7b97549071c879e31ea8a5e016282ac9d21`**
  - 干净构建 `./gradlew.bat clean testDebugUnitTest assembleDebug assembleDebugAndroidTest` 退出码 0；**JVM 77 套件 351 项全过（0 失败/0 跳过）**；全量 `am instrument` **89 项 = 86 过 / 0 败 / 3 基线 assumption 跳过**（`OK (89 tests)`）。Room version 保持 2；合并 Manifest/APK 无网络权限；模型哈希未变。
- **三项新功能与约定**：
  1. **删除正式记录**：只放 `HistoryDetailScreen`「记录管理」卡（`historyDeleteRecordButton` + 确认弹窗 `historyConfirmDeleteRecordButton`），调 `SprintRepository.deleteConfirmedRecord` → `RecordDao.deleteConfirmedById`（仅 `CONFIRMED`）。**只删 DB 行，绝不删原视频 MP4 或侧车 JSON**；列表卡片不加任何按钮。真机实测删除后行数 32→31 且其余 ID 不变、MP4 SHA-256 前后完全一致、侧车仍在。
  2. **重新复核校准**：只放详情页（`historyReReviewButton`，原视频可读且 `gatesVerified` 才启用），经 `SprintDestination.Review.reReviewRecordId` 模式进原视频横屏复核页；确认后走独立 `reconfirmReviewed` 原地更新 `startUs/finishUs/speedMps/reviewed=true/videoDeleted=false/updatedAtEpochMs` 并保留 `id`/协议/`createdAtEpochMs`/`autoStartUs/autoFinishUs`。普通 `confirm` 的「不可覆盖 CONFIRMED」保护不变。真机实测起点 233000→266000 µs、速度 5.5556→5.7670 m/s 精确重算并返回详情页刷新。
  3. **重复导入提示**：`ImportedVideoImporter` 拆 `stageFromUri`（暂存+SHA-256+mvhd）与 `commitStaged`；落库前用 `VideoDuplicateMatcher` 匹配已有 `CONFIRMED` 记录（可用文件按 SHA-256、已删视频按创建时间+源文件名回退），命中弹「该视频已经有记录了」（`importDuplicateDialog`）询问是否复核，提供「复核已有记录」（`importDuplicateReReviewButton`）、「仍作为新记录导入」（`importDuplicateImportAnywayButton`）、「取消」（`importDuplicateCancelButton`）三键。三键均已在真机实测通过（取消与复核未确认前 DB 零变化、暂存目录清空）。
- **未真机覆盖边界**：原视频已删的记录用重导暂存副本复核并保存恢复 `videoUri`（Case B）的完整真机链路未跑；同内容多条 CONFIRMED 时的自动择优仅单测覆盖；同协议 PB 归属变化后的首页 PB 展示未做 UI 实测（仅单测/仪器测试验证查询层）。
- **手机记录变动与恢复**：按 SOP 已恢复 `stay_on=0`、方向设置 1/0、无残留进程，投放的临时 Movies 视频与媒体索引已删。E2E 删除了测试记录 `e8bd8fb6-3379-4c96-a6b5-0ca70caf22f9`（其 MP4 与侧车保留在磁盘），新增 1 条 `INCOMPLETE` 草稿 `d8306275-1e27-4660-9996-96f0364e2f6f`（不影响 PB/历史，可在存储页删除）；同协议 PB 仍为 `9.375 m/s`。注意下方 §6 提到的「手机含 `e8bd8fb6` 正式记录、7 条 CONFIRMED」是更早轮次的历史快照描述，以本节为准。

## 3.7 最新批次：借鉴 VBT 的极简 UI 重构 + 默认 120fps + 帧率双勾修复（主体已在 X100 真机验证，最后一处图表标签微调已本地构建待装机收尾）

> **2026-12-31 上午最终收尾状态（覆盖下方旧过程描述）**：最终主包 **`9776092a…`** + 测试包 **`1e393b64…`** 已装手机并核对哈希一致；4 类 40/40 全过、全量 92 项 89 过/0 败/3 基线跳过均在该精确包组合实测通过；末点标签重叠修复截图已确认（`33-final-fixed-chart.png`）。手机系统设置已恢复。下方旧段落中的过程哈希与「待明天装机」字样为昨晚暂停时的记录，以本段和报告 §5 为准。
> **2026-12-30 傍晚真机实测记录**：完整验证报告与证据见 `docs/validation/2026-12-30-vbt-ui-device-test.md` 和 `docs/validation/evidence-2026-12-30-vbt-ui/`。用户中途拿走手机（`adb` 报 device not found），已停止设备操作；手机断开前已确认恢复系统设置（`accelerometer_rotation=1`、`user_rotation=0`、`stay_on_while_plugged_in=0`）与默认场地 `标准跑道 · 5m`，临时模板已删、临时时间覆盖已清。
> - **已装机且验证过的主/测包**：主 APK SHA-256 **`1e8339c05a8c51ad83da6f04a2ff6361898a394945c187e6e9b54252f7614b3c`** + 测试 APK **`1e393b6452c467b4f55f563c5f390df82796234cf5aa2a142eb2f3574a5cf1b7`**（均核对设备端哈希一致）。4 个目标 UI 测试类 **40/40 全过**；更早等价代码（主包 `246a7857…`）全量 `am instrument` **92 项 = 89 过 / 0 败 / 3 基线 assumption 跳过**。
> - **120fps 实拍已验证**：新建默认即 120fps、选中只有 1 个 `✓`；短窗口实拍 MP4 `stts` 实测 **`avg_fps_stts = 120.1`（1100 帧 / 9.161s，主 delta 749/90000，非慢放）**、OpenCV 抽帧亮度 148~159 明亮非黑帧。60fps 选中提示已显示；首页/记录极简卡/按天均值/详情字段承接均经截图人工复核通过。
> - **唯一待明天收尾项**：看最终截图发现趋势图末点 `6.82` 与底部日期 `12-25` 轻微重叠，已改好布局并本地 `clean` 构建通过（JVM **362 项全过**），新本地主 APK 哈希 **`9776092aa5c09d87fcc6bb6592fca13875a947be78f63e15df849f2f19400795`**（测试包哈希仍 `1e393b64…` 与手机现装一致）——**该主包尚未装上手机**。明天回来按验证报告 §4 一次 `adb install -r` 装主包、跑 4 类（及补一次全量）+ 截图确认标签间距后恢复系统设置即可。下方 §3.7 旧哈希清单仅作过程记录，勿用旧哈希当最新。

- **状态总览（诚实分层）**：
  - 已落文档（先于代码完成）：专项设计方案 `docs/superpowers/specs/2026-12-30-vbt-inspired-training-ui-design.md`；视觉唯一标准 `docs/DESIGN-visual.md` 已同步（6.3 卡片极简通用原则、6.4 测速首页/场地卡/历史记录与趋势）。
  - **已完成本地自测**：`./gradlew.bat clean testDebugUnitTest assembleDebug assembleDebugAndroidTest --console=plain` 退出码 **0**（日志 `build/vbt-ui-clean-build.log`）；JVM 单测 XML 汇总 **361 项全过（0 failures / 0 errors / 0 skipped）**；合并 Manifest 与 `aapt dump permissions` 对 APK 二进制均确认**无 `INTERNET` / `ACCESS_NETWORK_STATE`**（仅 CAMERA、RECORD_AUDIO 及动态广播权限）；`pose_landmarker_lite.task` 未改动；Room version 仍为 2；未做任何 `git commit` / `git push` / `adb` 操作。
  - **尚未执行 / 未验证**：本批次 **APK 未安装到手机**（手机仍是上一批已装机版本）；所有 `androidTest` Compose 测试（含本轮更新的 `HomeScreenTest`、`HistoryScreenTest`、`SiteLibraryScreenTest` 与新增 `SiteSetupScreenTest` 双勾用例）**仅编译通过、未在任何真机或模拟器上运行**；新模板默认 120fps 在本批次 APK 上尚未重新实拍核 MP4 帧率。跨段 seek 长尾与 120fps 长片全量分析耗时问题本轮未改代码。
- **本批次 APK（本地最新，尚未装机）**：
  - 主 APK：`app/build/outputs/apk/debug/app-debug.apk`（84,266,161 字节）SHA-256 **`246a78571a273754144c20bb74d1c6917b1f5d4810eda803c12a3447989413b0`**
  - 测试 APK：`app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk`（2,903,911 字节）SHA-256 **`97161bc3d61715737bc611c479a3782c6eb3cffdab6c33ab3a86f88e403c1477`**
  - 注：若明天装机前又改代码重新构建，须重新计算 SHA-256 并更新本节，不要沿用上面哈希。
- **改动内容与 testTag 契约（明天上机/脚本定位用）**：
  1. **首页 `HomeScreen`**：当前场地卡只剩「场地名 · X m 分段」与「更换」（`homeChangeSiteButton`），助跑/减速/fps/方向不再上首页；同协议最佳（`homePbSummary`/`homePbDetails` 仅耗时+日期，无「人工已确认」）与「上次测试」摘要（`homeLatestSummary`，含速度/耗时/日期及相对最佳差值，查询异常显式提示不可比较）独立成卡；「开始测试 / 创建场地并标定」（`homePrimaryCta`）与「导入视频」（`homeImportVideoButton`）放在 `InfoPageShell` 新增的 `bottomBar`（位于滚动内容区与底部 Tab 之间，**不在 `verticalScroll` 内，测试不要对其 `performScrollTo()`**）。导入状态 `homeImportStatus` 也在 `bottomBar` 内。
  2. **场地模板库 `SiteLibraryScreen`**：卡片根无 `.clickable`；默认只显示 `siteCardTitle`（`名称 · Xm`）和「详情/收起」（`siteDetailsToggle_<id>`）、「使用」（`siteReuse_<id>`）、`⋯`（`siteMore_<id>`）。展开区 `siteDetails_<id>` 默认不组合，含参数行、`默认场地` 徽标与 `siteLastUsed_<id>`。纯函数在 `ui/setup/SiteCardModel.kt`（JVM 单测覆盖）。
  3. **历史/趋势页 `HistoryScreen`**：
     - 顺序：标题/筛选（保留 `historyFilterToggle`/`historyFilterSummary` 等）→ 协议横滑 Tab（`historyProtocolTab_<target>_<runUpCm>_<distanceMm>`，选中 `TintPeach`+`Primary` 描边；点击同时 `onFilterChange(HistoryFilter(protocol=p))` 与 `onTrendProtocolChange(p)`）→ 周期胶囊（`historyPeriod_7`/`historyPeriod_30`/`historyPeriod_90`/`historyPeriod_all`，默认近30天；未手动改过周期且近30天为空但更早有记录时自动回退全部，`resolveEffectivePeriodDays`）→ 结论卡 `historyInsightCard`（`historyInsightHeadline`/`historyInsightDetail`；`evaluatePeriodInsight` 比较 `[now-period, now]` 与上一等长窗口 `[now-2*period, now-period)`，各窗口 ≥2 次才判方向，`|deltaPct|<0.5%` 为基本持平；全部模式只给概览）→ 趋势卡（`historyTrendProtocolLabel` 保留「助跑 X m · 分段 Y m」说明、180dp 自绘 `TrendChart` 带首尾/最高点数值与参考虚线/日期/单位，`historyTrendChart`/`historyTrendNotice`/`historyTrendSummary` 文案改为「本周期共 N 条 · 均值 … · 最佳 …」）→ 明细「逐次 / 按天均值」切换（`historyViewByRecords`/`historyViewByDay`）。
     - **周期同时过滤趋势展示点、结论统计与下方明细列表**（`filterByPeriod`）；趋势查询 `loadTrend` 仍取该协议全部有效点供前后周期对比。`HistoryQueryService.loadList` 的 `protocols` 改为来自全部 `CONFIRMED` 记录（防 Tab 栏选中后被筛选塌缩成单个 Tab），`pbByProtocol` 对应也覆盖全部协议。
     - **逐次极简卡 `HistoryRowCard`**：根 `historyRow_<id>` 带 `.clickable`（合并子 Text 语义，查子节点用 `onNodeWithTag(tag, useUnmergedTree = true)` 或查根文本）；只含 `historyMeta_<id>`（友好时间）、`historyDuration_<id>`（`分段 x.xx s`，不可用时 `耗时不可用`）、`historySpeed_<id>`（`xx.xx` + `m/s`）和 `›`。**已彻底移除**卡上的 `historyThumb_`/`historyProtocol_`/`historyPb_`/`historyReviewed_`/`historyVideoDeleted_`/`historyWarning_`/`historyNoWarning_` 及 `rowWarnings`/`HistoryThumbnail`；PB 失败改由区块级整行 `historyPbUnavailable` 提示。详情页已核实仍完整展示人工确认（`historyDetailManual`）、置信度（`historyDetailConfidence`）、质量警告（`historyDetailWarnings`）。
     - 按天均值卡 `historyDailyRow_<yyyy-MM-dd>`（点击内联展开当天各次 `historyRow_<id>`），显示 `MM-dd` 与「基于 N 次测试的平均值」及均值速度；只在同一 `ProtocolKey` 内聚合（`dailyAverages`），不影响 PB。
     - 新增纯逻辑与 JVM 单测：`ui/history/HistoryInsights.kt`（`HistoryInsightsTest` 8 个测试方法）与 `ui/setup/SiteCardModel.kt`（`SiteCardModelTest` 2 个测试方法，含默认 120fps 单测）。
  4. **默认帧率改 120fps**：`data/SiteTemplate.kt` 新增 `const val DEFAULT_CAPTURE_FPS = 120`，`SiteTemplate.fps` 默认改用它；`SiteSetupViewModel` 的 `initialRequestedFps` 默认改为 `initialTemplate?.fps ?: DEFAULT_CAPTURE_FPS`（Setup 与 Confirm 路由自动生效）。已保存的 `fps=60` 旧模板不静默改写；导入视频路径显式传视频自身 fps 不变；`TimingConfig` 秒数不变；不支持 120 的镜头继续由 `resolveCaptureConfig` 显式降级并显示 `fpsDegradedBadge`。
  5. **帧率双勾修复 + 60fps 提示**：`SiteSetupScreen.kt` 私有 `FpsSelector`（`setupFps` 与 `confirmFps` 共用）的 tile 文本由 `"✓ $fps"` 改为 `"$fps"`（消除 `SprintChoiceTile` 自身 `✓` 叠加），并在选中 60 时显示提示 `fpsSixtyHalHint`。选中 tile 合并语义 `assertTextEquals` 期望值：`setupFps60` 为 `("✓", "60")`、未选中 `setupFps60` 为 `("60",)`。

### 3.7.1 明日连机真机测试 SOP 与执行清单（明天回来接手机后按序执行）

前置环境（每个新 Bash 会话先 export）：

```bash
export JAVA_HOME='C:\Users\youyu\.android-app-building\toolchain\jdk-17'
export ANDROID_HOME='C:\Users\youyu\.android-app-building\toolchain\sdk'
export PATH="$JAVA_HOME/bin:$ANDROID_HOME/platform-tools:$PATH"
ADB="$ANDROID_HOME/platform-tools/adb.exe"
export MSYS_NO_PATHCONV=1
```

1. **确认设备与状态**：`"$ADB" devices -l` 确认序列号（历史 X100 为 `10ADBX01L30024E`，以现场为准）；后续命令显式带 `-s <serial>`。亮屏解锁：`"$ADB" -s <serial> shell wm dismiss-keyguard` 与 `svc power stayon true`。
2. **检查 vivo「后台弹出界面」权限**：确认 `content://com.vivo.permissionmanager.provider.permission/start_bg_activity` 中 `com.sprint` 行 `setbyuser=1, currentstate=0`（值语义反直觉，`0` 允许、`1` 禁止）。若被重置则按 `AGENTS.md` §6.4 打开权限页开启，否则 `ActivityScenario` 会永久卡死。
3. **一次性覆盖安装（禁止 uninstall / 禁止 UTP / 避免短时反复重装）**：用 Python `subprocess.run`（避免 MSYS 路径转换和 GBK 解码问题，输出按 `.decode('utf-8', errors='replace')` 写文件），`install` 超时给足 150~300s，装前亮屏解锁；若触发超级守护 `PackageInterceptActivity`，蓝链位置以 `uiautomator dump` 实时 bounds 为准，vivo 账号密码只能请用户本人手输。
   - 主包：`"$ADB" -s <serial> install -r app/build/outputs/apk/debug/app-debug.apk`
   - 测试包：`"$ADB" -s <serial> install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk`
   - 装后用 `pm path` 或哈希核对手机包与本地一致。
4. **跑仪器测试（直接 `am instrument`，不用 UTP；建议 Python `subprocess.Popen` 流式落盘防超时丢输出，且前台跑防止 `fast_freezer`）**：
   - 本轮改动重点四类：
     `"$ADB" -s <serial> shell am instrument -w -r com.sprint.test/androidx.test.runner.AndroidJUnitRunner -e class com.sprint.ui.HomeScreenTest,com.sprint.ui.HistoryScreenTest,com.sprint.ui.SiteLibraryScreenTest,com.sprint.ui.SiteSetupScreenTest`
     （若 `-e class` 逗号分隔不被旧 runner 接受，逐个类分别运行）
   - 随后按需跑全量 `am instrument -w -r com.sprint.test/androidx.test.runner.AndroidJUnitRunner`。
   - **结果判定铁律**：进程退出码 0 不代表测试通过；按每个测试方法 `INSTRUMENTATION_STATUS_CODE` 汇总（`1` 开始、`0` 单次成功结束、`-4` assumption 跳过、`-2` 失败），末尾 `INSTRUMENTATION_CODE: -1` 只是 instrument 结束码。跳过项如实报跳过。基线预期原有 3 项因缺 `sprint_two_candidates.mp4` assumption 跳过。
   - **全部测试结束后务必执行** `"$ADB" -s <serial> shell svc power stayon false`，并恢复屏幕方向/清理临时文件；不要卸载主包。
5. **UI 人工走查与截图核对**：
   - 首页：场地卡只有名称+分段；PB/上次测试显示正确；底部「开始测试」「导入视频」固定不随内容滚动且不被系统手势条遮挡；点击「开始测试」正常进入模板确认。
   - 历史页：协议 Tab 切换趋势与明细同步；周期胶囊切换（重点试旧记录自动回退「全部」）；样本不足/上升/持平文案合理；趋势图首尾/最高点数字清晰不重叠；「按天均值」显示「基于 N 次测试的平均值」且点击可展开当天记录；逐次卡无任何徽标/警告/缩略图；点卡片进详情能看到「人工已确认」、置信度与质量警告。
   - 场地页：默认收起卡无参数；点「详情」展开参数与最近使用；「使用」与 `⋯` 菜单（复制/编辑/删除二次确认）点击正常。
   - Setup 抽屉：选中 30/60/120 各只有 **1 个 `✓`**；选 60 显示橙色 HAL 提示。
6. **120fps 实拍验证（短窗口优先）**：新建模板确认抽屉里默认选中 120；另把常用旧模板（如 `标准跑道` 5m/60fps）经 UI 改为 120 或新建 120 模板，在抽屉把录像窗口临时调短（如 10~12s）录一段光线充足实景并正常结束，用 `adb exec-out run-as com.sprint cat files/videos/<file>.mp4` 拉取后用 Python/FFprobe 解析 `stsz`/`stts` 核对平均帧率接近 120（≥110fps，而非慢放拉伸）、抽帧亮度正常（非黑帧）。同时记录全量分析耗时与复核 seek 体验（已知 120fps 3500 帧全量分析需数分钟、跨段 seek 有长尾，属未修既有性能项，不要误报为新回归）。

## 4. 前序已验证能力（本轮未改其核心逻辑）

- **B7 方向**：`ShootingOrientation.kt` 的 `screenOrientationPolicy` 把 4 个横屏目的地映射为 `SensorLandscape`（`SCREEN_ORIENTATION_SENSOR_LANDSCAPE`），其余非横屏目的地映射为 `Portrait`（`SCREEN_ORIENTATION_PORTRAIT`）。`SprintNavHost` 顶层用 `DisposableEffect(orientationPolicy, activity)` 写当前方向，另用 `DisposableEffect(activity)` 在整体卸载时恢复初始方向。在人为污染 `user_rotation=3` 的竖屏锁定下实测 Home/Analysis/Result 方向链均正确回竖屏。
- **草稿重进**：存储页每张未完成草稿卡片新增「继续分析/复核」（tag `storageOpenDraft_<id>`），进入该草稿冻结配置的 `Analysis`；旧 `20122818`（437 帧）草稿实测打开后真实解码推进（26→167 帧无错误）。
- **孤儿录像恢复/清理**：
  - `CaptureRecordingBridge` 分配输出文件后、`prepare` 前通过回调写同名 `files/captures/capture_<uuid>.json` 侧车（`reason=PendingCapture`、`gatesVerified=false`），已实测录像中双文件同时存在。
  - `data/OrphanCaptureRecovery.kt` 负责严格命名/canonical 父目录/15s 冷却校验的孤儿扫描、无主侧车自清、安全删除和带回滚的恢复。真机实测：
    - 有侧车孤儿恢复后原字节迁入 `files/videos/`，DB 为 `INCOMPLETE` 且快照 `reason=OrphanRecovered`、`gatesVerified=false`，自动进入 30m/5m 原协议的「真实帧门线标定」页（不验证门线不允许直接出正式成绩）。
    - 无侧车孤儿显示「无可用配置侧车」、不显示恢复按钮，只能经确认弹窗「删除残留录像」（实测确认后仅删目标文件，`files/videos/` 原封不动）。
- **B5 解码/MediaPipe/人工复核**（上一轮已验证，本轮未改解码代码）：无 Surface 解码无 `0x7f000010` 错误、真实帧数与 MP4 一致、人工复核真实帧出图与设点即时重算正常；旧 437 帧草稿重进也能正常解码。
- **B2/B3**（上一轮已验证）：Setup 自动弹权限一次/拒绝不循环/Banner 指引正常；授权后预览画面正常非暗块。
- **导入视频链路**（本轮已在 vivo X100 实测验证）：SAF 导入复制为私有受管副本、草稿 `INCOMPLETE` 保护、横屏首帧标定默认 5m、门线确认原子同步侧车与 Room 协议列直达分析、PTS 实测帧率展示与写入快照、MP4 `mvhd` 训练时间写入 `createdAtEpochMs` 并进入历史/趋势排序。4 条不同源视频（11月28日×2、12月20日、12月25日）均保存为 `CONFIRMED` 且 `createdAtEpochMs` 与 `videoCreatedAtEpochMs` 完全一致；其中 3 条自动建议起终点与人工最终确认 PTS 相同，1 条为人工在复核页把起点后移约 63ms。无计时灯参照，不宣称绝对精度（门线位置未按卷尺现场对齐）。

## 5. 未解决 / 未验证清单（不要写成通过）

1. **B4 60fps 录像实际仍为 30.00fps（HAL 根因未解决；产品默认已于 §3.7 改为 120fps）**：主摄普通会话被 HAL 锁在 33.35ms 帧间隔；`CONTROL_AE_TARGET_FPS_RANGE` 在请求层和会话参数层都无效。**严禁再对整个 `createCaptureRequest` 调用 `setSessionParameters`（会录黑屏且无效）**。2026-12-30 晚间批次起：新建模板与新 `SiteSetupViewModel` 默认请求 `120fps`（受限高速会话已实测可录真实 ~120fps），显式选 60 时抽屉显示 `fpsSixtyHalHint` 提示，已存 60 模板不静默改写；该默认改动在最新包上的实拍复核见 §3.7.1 明日清单。
2. **跨段 seek 长尾与 120fps 随机 seek 慢（本轮新实测确认，未修代码）**：见 §3.5 与验证报告 §4.3；`ReviewFrameDecoderSession` 未命中 seek 时重建解码器、中间帧做预览位图转换、PTS 严格相等失败回退从 0 解码所致。
3. **3 项仪器测试按 assumption 跳过**：缺 `app/src/androidTest/assets/sprint_two_candidates.mp4`（双正向 2 候选/0 反向、解码帧数一致性、髋部检出仍未由该样本证明）。
4. **未验证事项**：
   - 两天后的现场实景 A/B/C 真人跑动与多候选选本人、卷尺实测对齐门线后的自动与人工选帧一致性（无计时灯不宣称绝对精度）。
   - 脚点派生门线组合下的自动候选直接出成绩链路（本轮 E2E 脚线自动候选为 0，走的是人工复核保存）。
   - 导入 `orientation=90` 旋转元数据或竖幅视频的完整端到端（代码复用解码器旋转与 `VideoAspectFrame`，已验证样本均为 `orientation=0`）。
   - 导入长合集多趟跑动或慢动作变速导出视频的行为（模型仍是一草稿一成绩、PTS 计时）。
   - 孤儿恢复后点「保存门线快照并重新分析」走完全部复核保存链路（已验证到强制进入标定且 `gatesVerified=false`）。
   - 120fps 录制的完整自动分析跑完与测速精度（120fps 拍摄本身与 MP4 帧率已实测通过；本轮另测得 120fps 长片随机 seek 超慢）。
   - 时间覆盖重新手工修改生效与全局准备秒数手工深度输入拼接复测。

## 6. 手机当前保留状态（2026-12-30 补验后已恢复原状）

- `stay_on_while_plugged_in=0`（补验前重连时原值为 15，结束时按 SOP `svc power stayon false` 恢复为 0）；`accelerometer_rotation=1`、`user_rotation=0`；`screen_off_timeout=60000`；屏幕竖屏 `rotation=0`。
- `CAMERA` 已授予；vivo「后台弹出界面」`com.sprint` 为 `currentstate=0`（允许）。
- App 已 `am force-stop` 退回桌面，无 `com.sprint`、`com.sprint.test` 或 `app_process` 残留进程；无冻结干预残留。
- 手机已安装 APK 即当前最终（含选帧/✅ UX 修复）产物：主包 `cecfeb3d…`、测试包 `2c3f8b0a…`（设备端 `sha256sum` 已核对一致）。
- UX 修复真机验证另留下 2 条 `INCOMPLETE` 草稿（`ed85a7d7…`、`5c25aa82…`）及 1 条早期验证草稿，均未保存正式成绩、不影响 PB 与历史，可在存储页手动删除。
- 手机未清除数据：保留原有正式记录与草稿（含此前 4 条导入 `CONFIRMED`），并新增本轮 E2E 人工复核保存的 1 条 `CONFIRMED` 记录 `e8bd8fb6-3379-4c96-a6b5-0ca70caf22f9`（`5.56 m/s`、训练日期 `2026-11-28 13:08`，非 PB；可在 App 内按需手动删除）。当前已确认正式记录总数为 7 条，同协议 PB 仍为 `0.53s · 9.38m/s`。
- 补验投放的 `/sdcard/Movies/sprint_e2e_anchor_src.mp4` 及其媒体索引已删除；相册原有视频全部完好未修改。

## 7. 工具链与测试速查（含新踩坑）

```bash
export JAVA_HOME='C:\Users\youyu\.android-app-building\toolchain\jdk-17'
export ANDROID_HOME='C:\Users\youyu\.android-app-building\toolchain\sdk'
export PATH="$JAVA_HOME/bin:$ANDROID_HOME/platform-tools:$PATH"
export MSYS_NO_PATHCONV=1
ADB="$ANDROID_HOME/platform-tools/adb.exe"
```

- 安装只用 `install -r`（一次一个、超时 ≥150s），绝不 `uninstall` 主包、不走 UTP `connectedDebugAndroidTest`。测试前 `stayon true` + `wm dismiss-keyguard`，测后 `stayon false` 并恢复 `accelerometer_rotation=1`/`user_rotation=0`。
- 仪器结果按 `INSTRUMENTATION_STATUS_CODE` 统计（0 过 / -4 跳 / -2 败），Python `.decode('utf-8', errors='replace')` + 控制台 `PYTHONIOENCODING=utf-8`。
- **本机验证录像内容是否黑帧**：可用 Windows 已装的 Python `cv2`（OpenCV，`cv2.VideoCapture` 抽帧看 `mean`/`std`，正常实景 mean≈120–155 / std≈20–46，纯黑帧 mean≈10 / std≈2）——不要只看 MP4 文件大小或码率判断（CBR 黑帧文件也可以很大），也不要只看 `onCaptureCompleted` 帧数判断画面正常。用完 `cap.release()` 再删临时文件以免 Windows 文件锁报错。
- UI 自动化：横屏 `2800×1260`，抽屉滚动区安全滑动坐标 `(2150, 860→450)`；`uiautomator dump` 在旋转瞬间偶发空树需重试；一次 dump 约 2–3s，循环务必限制次数与总时长避免脚本超时转后台抢手机；含 `11:39` 的底部草稿卡要向下翻页（手指上滑 swipe 高位→低位）才能滑到。

## 8. 关键源码位置

```text
app/src/main/java/com/sprint/camera/CapturePipeline.kt     Camera2 会话/请求、MediaRecorder 配置与 SensorFrameRateDiagnostics
app/src/main/java/com/sprint/camera/SprintCameraController.kt
app/src/main/java/com/sprint/ui/SprintNavHost.kt           顶层方向策略、Storage 草稿/孤儿接线
app/src/main/java/com/sprint/ui/ShootingOrientation.kt     横屏/竖屏 policy 纯映射
app/src/main/java/com/sprint/data/OrphanCaptureRecovery.kt 侧车快照、孤儿扫描/删除/回滚恢复
app/src/main/java/com/sprint/ui/settings/StorageManagementScreen.kt
app/src/main/java/com/sprint/ui/capture/CaptureRecordingBridge.kt
app/src/main/java/com/sprint/ui/components/CameraSingleScreenShell.kt 全屏沉浸相机壳、双态红快门、圆形确认钮、右侧抽屉
app/src/main/java/com/sprint/ui/setup/SiteSetupScreen.kt            模板标定/模板确认全屏相机页
app/src/main/java/com/sprint/ui/capture/CaptureScreen.kt            拍摄全屏相机页（右侧唯一双态红快门）
app/src/main/java/com/sprint/analysis/CodecVideoFrameDecoder.kt  无 Surface 解码（B5 已验证）
app/src/main/assets/pose_landmarker_lite.task              MediaPipe lite 模型（勿动）
```
