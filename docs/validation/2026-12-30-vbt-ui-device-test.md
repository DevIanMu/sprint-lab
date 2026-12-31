# 2026-12-30 VBT 风格极简 UI + 默认 120fps 真机验证报告（中段用户拿走手机暂停，明日续）

日期：2026-12-30 傍晚
设备：vivo X100（V2309A，序列号 `10ADBX01L30024E`）
状态：**已全部完成真机验证并装好最终包**（2026-12-30 晚中途用户拿走手机暂停 → 2026-12-31 早上重连收尾完成，最终收尾结果见 **§5**）

## 1. 已验证结果（严格分层）

### 1.1 仪器测试（`am instrument`，未用 UTP）

| 轮次 | 代码/包状态 | 结果（按 `INSTRUMENTATION_STATUS_CODE` 逐方法汇总） | 证据文件 |
|---|---|---|---|
| 首轮（`phase1`） | 主包 `246a7857…` + 测试包 `97161bc3…`（参数 `-e class` 误放在组件名后，被该机 `am` 忽略，实际跑了全量） | 唯一方法 84 项：78 过 / 3 基线跳过 / 3 失败（失败全部是测试代码自身写法问题，见 §1.2） | `evidence-2026-12-30-vbt-ui/phase1-four-classes-instrument.txt`、`phase1-four-classes-status.json` |
| 第二轮四类（`phase2`） | 测试包更新至 `3f377b8c…`，主包 `246a7857…`（`-e class` 移到组件名前，过滤生效） | **40 / 40 全部通过（0 失败 / 0 跳过）**，`Time: 45.232`、`OK (40 tests)`、`INSTRUMENTATION_CODE: -1` | `phase2-four-classes-instrument.txt`、`phase2-four-classes-status.json` |
| 第二轮全量（`full-regression`） | 同上（全量不带 `-e class`） | **92 项 = 89 通过 / 0 失败 / 3 assumption 跳过**，`Time: 118.433`、`OK (92 tests)` | `full-regression-instrument.txt`、`full-regression-status.json` |
| 第三次四类（`final-four-classes`，打磨版包） | 主包 `1e8339c0…`（已装手机并核对设备端 SHA-256 一致）+ 测试包 `1e393b64…`（一致） | **40 / 40 全部通过（0 失败 / 0 跳过）**，`Time: 47.086`、`OK (40 tests)` | `final-four-classes-instrument.txt`、`final-four-classes-status.json` |

- 3 个跳过项与历史基线完全一致（均因缺样本文件 `sprint_two_candidates.mp4` 触发 `assumeTrue` `-4` 跳过，**未计入通过**）：
  1. `com.sprint.analysis.CodecVideoFrameDecoderTest.realSampleDecodesEveryExtractorFrameInPresentationOrder`
  2. `com.sprint.analysis.MediaPipePoseEngineTest.realSampleProducesVisibleHipAndResourcesCloseIdempotently`
  3. `com.sprint.analysis.SprintAnalyzerTest.realSampleReturnsTwoForwardCandidatesAndNoReverseCandidates`
- 4 个本轮目标测试类为 `com.sprint.ui.HomeScreenTest`、`com.sprint.ui.HistoryScreenTest`、`com.sprint.ui.SiteLibraryScreenTest`、`com.sprint.ui.SiteSetupScreenTest`（共 40 项，含新增的单勾双态断言、双勾选回归 `setupFps60/120` 与 `confirmFps60/120`、记录卡不含徽标断言、按天均值切换与展开、协议 Tab + 周期联动）。
- 本地 JVM 单测：最新干净构建 `./gradlew.bat clean testDebugUnitTest assembleDebug assembleDebugAndroidTest` 退出码 0，XML 汇总 **362 项 = 0 failures / 0 errors / 0 skipped**（日志 `build/vbt-ui-final2-build.log`）。

### 1.2 首轮 3 个失败的原因与处置（均为测试写法问题，非产品代码 bug）

1. `HomeScreenTest.validConfirmedPb...` 方法末尾改成 `.performClick()` 使 `runBlocking` 返回 `SemanticsNodeInteraction` 而非 `Unit`，JUnit 抛 `Method ... should be void` → 末尾补 `Unit`。
2. `HistoryScreenTest` 趋势/行像素 Y 比较受 `boundsInRoot` 视口裁剪影响（屏外节点裁剪到同一边界导致 top 相等）→ 去掉脆弱的像素比较，改由存在性断言 + 真机截图人工确认布局顺序。
3. 协议 Tab 在嵌套 `horizontalScroll` 内，页面纵向已滚到底时 `performScrollTo()` 只横向滚动未纵向露出 Tab，`performClick()` 点坐标未命中 → 测试内改用 `SemanticsActions.OnClick` 语义动作（`clickViaSemantics()`）。
- 另确认：该机 `am instrument` 的 `-e class ...` 参数**必须放在组件名 `com.sprint.test/...` 之前**，放在组件名后会被忽略并执行全量。

### 1.3 UI 真机走查（截图在 `docs/validation/evidence-2026-12-30-vbt-ui/`，已逐张肉眼复核）

- **首页**（`01-home.png`）：当前场地卡只有「标准跑道 · 5m 分段」与「更换」，无助跑/减速/fps；同条件最佳 `8.05 m/s · 耗时 0.62s` 与「上次测试」摘要（含与最佳差值）独立成卡；「开始测试」（珊瑚实心）+「导入视频」（次级）固定在底部 Tab 上方拇指区。
- **记录页**（`02/03/05/06` 截图）：协议 Tab（`5m · 助跑30m`）+ 周期胶囊 + 结论卡（真数据近30天算得「有所回落 -8.2%」，「近90天」样本不足时显示「本期 5 次 / 上期 0 次，暂不判断趋势」）+ 趋势图 + 明细；逐次卡只有时间、分段时长（`分段 0.73 s`）和速度大数字 + `›`，**无任何徽标、警告、置信度、缩略图或协议长行**；按天均值显示「MM-dd · 基于 N 次测试的平均值」，点击可展开当天记录。
- **详情页承接**（`07/08/09` 截图与 uiautomator 文本）：点开列表行后详情完整显示 `人工已确认`、`识别置信度`、`质量警告`、原始 PTS 与冻结快照，移出卡片的字段归宿完整。
- **场地模板库**（`10/11/24` 截图）：默认收起只显示「标准跑道 · 5m / 详情 / 使用 / ⋯」；点「详情」展开目标类型、助跑/减速、fps、准备/窗口、方向、默认场地徽标与最近使用。临时模板已用 UI 二次确认删除，删除后恢复为原 2 个模板。
- **默认 120fps 与帧率单勾**（`16/17/18` 截图）：新建场地 Setup 顶栏即 `10m · 120fps`，抽屉帧率 120 选中且只有 **1 个 `✓`**；选中 60 变为 `✓ 60`（1 个勾）并出现橙色提示「实测本机 60fps 普通档录像实际为 30fps（HAL 限制），建议选 120 高速档」；切回 120 正常。Confirm 页同步生效（`TemplateConfirmScreen` 共用 `FpsSelector`，40 项测试内含 `confirmFps` 单勾断言）。

### 1.4 120fps 短窗口实拍 MP4 核验（已在真机录制并本地解析通过）

- 临时新建 120fps 模板，测试短窗口约 10s，拍摄页从待机点红快门 → 准备倒计时 → `REC`（截图 `22-capture-120-recording.png`）→ 自动停录进入分析页（截图 `23-after-120-window.png`，真实处理帧计数文案正常）。
- 产出 MP4：`files/videos/210958a9-a0a2-4673-ac20-c6bc53849e7e.mp4`（57,048,883 字节，**按数据安全原则保留在手机中未删除**，本地解析副本移至 gitignored 的 `build/rec-120-test.mp4`（不入库；元数据已存 `rec-120-meta.json`））。
- `stts`/`stsz` 解析（`rec-120-meta.json`）：**1100 帧、时长 9.161s、`avg_fps_stts = 120.1`（`avg_fps_mdhd = 120.08`）、主 delta = `749 / 90000s`（约 8.34ms 帧间隔，实时帧率非慢放拉伸）、1920×1080**。
- OpenCV 抽帧亮度：`idx 0/50/300/600/1000` 均值亮度 `148.8 / 149.8 / 148.3 / 159.4 / 154.7`、std `44.8~47.3` —— 画面明亮实景，无黑帧。
- 仅录到分析开始后即结束该段观察（长片全量分析耗时与跨段 seek 长尾是已知未修项，未在本轮宣称改善）；该录制产生 1 条 `INCOMPLETE` 草稿/测试视频，不影响 PB 与正式历史（用户可在存储页自行处理）。

## 2. 打磨项与「最后一处未装机微调」状态

真机走查中做了两处小打磨并已打进 **`1e8339c0…` 主包（已装机且 40/40 通过）**：
- 周期内点不足 3 但全协议够 3 条时，`historyTrendNotice` 显示「当前周期内有效记录不足 3 条（本协议共 5 条），可切换「全部」查看趋势」（已在手机真数据上确认显示，见 `observe-current.png`；JVM 单测 `trendInsufficientNotice` 覆盖）。
- 趋势图虚线改为展示点真实均值参考线（替代原先无业务含义的 50% 中位线）。

随后看最终截图 `32-final-history-all-chart.png` 发现**末点标签 `6.82` 与底部日期 `12-25` 重叠**。已修改 `TrendChart` 布局修复（`padBottom` 调为 `52.dp` 留出独立数值行，最低末点标签放在点下方居中独立区、其他点在点上方，左右边界钳制）：
- 该修复已包含在**本地最新干净构建**主 APK：`app/build/outputs/apk/debug/app-debug.apk`，SHA-256 **`9776092aa5c09d87fcc6bb6592fca13875a947be78f63e15df849f2f19400795`**（84,266,161 字节）。
- 对应本地测试 APK：`app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk`，SHA-256 **`1e393b6452c467b4f55f563c5f390df82796234cf5aa2a142eb2f3574a5cf1b7`**（**与手机上现装测试包哈希完全相同**）。
- **本地 JVM 362 项全过、`assembleDebug`/`assembleDebugAndroidTest` 通过；但 `9776092a…` 主包尚未装上手机、未做真机运行与标签截图复核**（安装时手机已断开）。手机上当前安装的主包仍是 **`1e8339c0…`**（其上 4 个 UI 类 40/40 通过、全量回归在功能等价代码 `246a78…` 上为 89 过/0 败/3 跳过）。

## 3. 手机断开前现场与恢复状态（已在断开前读回确认）

- 临时 120fps 模板已删除（场地恢复为原 `标准跑道 · 5m` 与 `标准跑道 · 10m` 两个模板）；默认选中场地已恢复为 **`标准跑道 · 5m 分段`**，同条件最佳仍 `8.05 m/s`（截图 `31-home-restored-final.png`）。
- 「本次测试（临时覆盖）」已清除：`sessionConfig` 来自内存 `SavedStateHandle`，持久化 `sprint_settings.preferences_pb` 中无 `session_timing_config` 键，进程重启后无残留 10/10 覆盖。
- 系统设置已恢复：`accelerometer_rotation=1`、`user_rotation=0`、`stay_on_while_plugged_in=0`（`svc power stayon false`）、`screen_off_timeout=60000`；`uiautomator` 临时文件 `/sdcard/ui.xml` 已删除；无残留 `app_process` / instrument 进程。
- 未做 `git commit` / `git push`，未执行 `adb uninstall` / UTP。

## 4. 明天回来后接着做（预计 3 分钟内收尾）

1. 连接手机后先 `adb devices -l` 确认序列号并 `wm dismiss-keyguard`、`svc power stayon true`（结束仍要恢复 `accelerometer_rotation=1`/`user_rotation=0`/`svc power stayon false`）。
2. 确认本地主包哈希未变（若重编过以新算哈希为准）后**只覆盖安装一次主包**（测试包哈希 `1e393b64…` 已与手机一致，无需重装）：
   - `adb -s <serial> install -r app/build/outputs/apk/debug/app-debug.apk`（超时 ≥180s），核对 `sha256sum` 为 `9776092aa5c09d87fcc6bb6592fca13875a947be78f63e15df849f2f19400795`。
3. 复跑最终主/测包组合的验证：
   - 4 个目标 UI 类：`am instrument -w -r -e class com.sprint.ui.HomeScreenTest,com.sprint.ui.HistoryScreenTest,com.sprint.ui.SiteLibraryScreenTest,com.sprint.ui.SiteSetupScreenTest com.sprint.test/androidx.test.runner.AndroidJUnitRunner`（注意 `-e` 在组件名前；可复用 `build/run_instrument.py`，它已用正确顺序和流式落盘）。预期 40 项全过。
   - 建议再补跑一次全量 `am instrument`（最终包）：预期在基线上为 **92 项 = 89 过 / 0 败 / 3 基线跳过**。
4. 肉眼/截图确认「记录 → 全部」趋势图末点 `6.82` 位于底部独立数值行、与 `12-25` 日期不重叠。
5. 恢复 `svc power stayon false`、`accelerometer_rotation=1`、`user_rotation=0`，删除 `/sdcard/ui.xml`，并在本报告与 `docs/PROJECT_STATUS.md` 把最后一项标为「已在真机验证」。

## 5. 2026-12-31 重连收尾结果（最终包组合全部实测通过）

- 手机 `10ADBX01L30024E` 重连后一次性 `adb install -r` 覆盖安装主包成功（测试包哈希本已与手机一致未重装），**设备端 SHA-256 与本地干净构建逐字节一致**：
  - 主 APK `app/build/outputs/apk/debug/app-debug.apk`：**`9776092aa5c09d87fcc6bb6592fca13875a947be78f63e15df849f2f19400795`**（84,266,161 字节，手机现已安装此版本）。
  - 测试 APK `app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk`：**`1e393b6452c467b4f55f563c5f390df82796234cf5aa2a142eb2f3574a5cf1b7`**（2,904,583 字节，手机已装）。
- 上述最终包组合真机实测（原始输出与状态 JSON 均在 `evidence-2026-12-30-vbt-ui/`）：
  - `final-wrap-four-classes`（4 个目标 UI 测试类）：**40 / 40 全部通过（0 失败 / 0 跳过）**，`Time: 68.829`、`OK (40 tests)`、`INSTRUMENTATION_CODE: -1`。
  - `final-wrap-full`（全量 `am instrument`）：**92 项 = 89 通过 / 0 失败 / 3 assumption 跳过（code=-4）**，`Time: 159.734`、`OK (92 tests)`；3 个跳过仍是基线缺 `sprint_two_candidates.mp4` 的三项（`CodecVideoFrameDecoderTest`、`MediaPipePoseEngineTest`、`SprintAnalyzerTest`），未算作通过。
- 最终包权限复核：`aapt dump permissions` 仅 `CAMERA`、`RECORD_AUDIO` 与动态广播权限，**无 `INTERNET` / `ACCESS_NETWORK_STATE`**。
- 标签微调截图复核：`33-final-fixed-chart.png` 中趋势图均值参考虚线位置正确（7.45 m/s 对应高度）、峰值 `8.08` 与末点 `7.50`（高于均值走点上方分支）标签清晰无重叠、起止日期 `11-07`/`12-25` 无碰撞；低于均值走点下方独立分区的分支基线与日期基线相距 22dp（大于 11sp 行高），代码层几何不重叠（当次数据集末点高于均值未走到该分支，如实说明）。首页最终截图 `34-final-home.png` 显示底部固定主行动区与极简卡片正常。
- 用户数据变化说明：本次重连后首页 PB 为 `8.08 m/s`、该协议正式记录共 6 条（昨晚暂停时为 8.05 / 5 条），属于暂停期间用户在手机上的测试/复核活动，本流程未删除或改写任何正式记录；昨晚留下的 120fps 测试视频仍保留未删。
- 测试结束现场恢复（已读回核对）：`accelerometer_rotation=1`、`user_rotation=0`、`stay_on_while_plugged_in=0`、`screen_off_timeout=60000`；前台停在 `MainActivity` 首页；无残留 `app_process` / instrument 进程；`/sdcard/ui.xml` 已删。全程未 `uninstall`、未用 UTP、未做 `git commit`/`push`。
