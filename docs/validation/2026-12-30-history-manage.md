# 训练记录管理补充验证报告（删除记录保留视频、详情页重新复核、重复导入提示复核）

日期：2026-12-30
设备：vivo X100（序列号 `10ADBX01L30024E`，系统版本同前次验证）
提交状态：已按用户要求与前序脚点标定/性能优化批次一并提交并推送到 GitHub `origin/main`（具体哈希见 `git log`）。

## 1. 需求落地范围

1. **删除测试记录（按用户确认：只删记录、不删原视频；入口只放详情页）**
   - 入口：`HistoryDetailScreen` 底部新增「记录管理」卡 →「删除这条记录（保留原视频）」按钮（tag `historyDeleteRecordButton`）。历史列表页 `HistoryScreen` 与 `HistoryRowCard` 签名和卡片内容完全不变，无卡片内按钮。
   - 二次确认弹窗（tag `historyDeleteRecordDialog`）明确文案：只删除这条成绩记录，从历史/趋势/同协议 PB 统计移除，原视频文件保留在设备中不删除（确认 `historyConfirmDeleteRecordButton` / 取消 `historyCancelDeleteRecordButton`）。
   - 实现链路：`RecordDao.deleteConfirmedById`（`DELETE FROM records WHERE id = :id AND status = 'CONFIRMED'`）→ `SprintRepository.deleteConfirmedRecord`（先查存在且 `CONFIRMED` 才删）。**全程不调用任何文件删除 API**，受管 MP4、侧车 JSON、其他记录行的 `videoDeleted` 一律不动。返回历史页后列表与趋势自动重查刷新。
2. **已保存记录「重新复核」校准起终点（按用户确认：只放详情页）**
   - 入口：详情页「记录管理」卡 →「重新复核（校准起终点）」按钮（tag `historyReReviewButton`）。仅在记录 `CONFIRMED`、`detail.videoAvailable` 为 true、快照门线存在且 `gatesVerified=true` 时启用；否则禁用并显示原因提示（tag `historyReReviewDisabledHint`，提示可从首页重新导入同一视频并在重复提示里选择复核该记录）。
   - 实现链路：独立路由参数 `SprintDestination.Review.reReviewRecordId` / `reReviewStagedVideoPath`（已接入 `encodeDestination`/`decodeDestination` 尾部可选字段，兼容旧编码）。进入原视频横屏 `ReviewScreen`（冷启动经 `readVideoTimelineIndex` + `nearestFrameToTimestamp` 定位到最接近原 `startUs` 的真实帧），确认按钮沿用「确认复核结果」。确认后在 `NonCancellable + Dispatchers.IO` 中：
     - 校验当前行仍为 `CONFIRMED`；
     - 用冻结距离 `SprintResult.fromDistance` 重算速度；
     - 走独立新 DAO/Repo 方法 `reconfirmReviewed`（SQL `WHERE id = :id AND status = 'CONFIRMED'`）原地更新 `startUs/finishUs/speedMps/reviewed=true/videoUri/videoDeleted=0/updatedAtEpochMs/configSnapshotJson`，`updatedAtEpochMs` 保证单调递增；保留原记录 `id`、`createdAtEpochMs`、协议三列、`autoStartUs/autoFinishUs`、`candidateCount` 与置信度；best-effort 同步侧车 JSON。
     - **普通 `SprintRepository.confirm` / `ResultSaveController.save` 对 `CONFIRMED` 不可覆盖的原有保护未改**。
     - 成功后返回该记录详情页并自动刷新显示新时间/速度与新的「修改时间」；失败留在复核页顶部显示 `reReviewSaveError` 横幅，原成绩不改、可重试。
3. **重复导入同一视频提示已有记录并询问是否复核**
   - `ImportedVideoImporter` 拆为 `stageFromUri`（复制到 `files/import_staging/` 并流式算 SHA-256、读 `mvhd` 时间）与 `commitStaged`（原落受管文件+侧车+`INCOMPLETE` 草稿流程），原 `importFromUri` 签名不变、内部顺序调用二者。
   - 在**写侧车/建草稿/落受管目录之前**用 `VideoDuplicateMatcher.findMatchingConfirmedRecord` 比对 `sprintRepo.history()`（仅 `CONFIRMED`）：可用本地视频按 SHA-256 精确匹配（带 `VideoSha256Cache` LRU 缓存）；原视频已删/缺失的记录用 `videoCreatedAtEpochMs + sourceVideoName` 回退匹配；多命中优先视频可用且最近更新的一条。
   - 命中时首页弹出 `importDuplicateDialog`（标题「该视频已经有记录了」），展示训练日期、已保存耗时/速度和记录编号前 8 位，询问「是否需要重新复核已有记录？」，三个按钮均真机验证：
     - 「复核已有记录」（`importDuplicateReReviewButton`）：原视频可用则丢弃暂存文件直接复核原视频（Case A）；原视频已删/缺失则保留暂存副本作复核源（`reReviewStagedVideoPath`），复核确认保存时才 `finalizeVideo` 成新受管副本并把 `videoUri`/`videoDeleted=false` 写回原记录；未保存退出由 `DisposableEffect` 或回滚逻辑清理暂存文件（Case B）。
     - 「仍作为新记录导入」（`importDuplicateImportAnywayButton`）：调用 `commitStaged` 走原链路直达 `ImportSetup`，训练时间沿用视频创建时间。
     - 「取消」与弹窗 dismiss：清理暂存文件，DB 与受管目录零变化。

## 2. 构建、静态检查与 JVM 结果

- 干净构建命令（`GRADLE_RC=0`，72 tasks 全部执行）：`./gradlew.bat clean testDebugUnitTest assembleDebug assembleDebugAndroidTest --console=plain`，日志 `build/history-rereview-build.log`；随后测试代码断言修正后的增量 `assembleDebug assembleDebugAndroidTest` 退出码 0，主 APK 内容未变。
- **JVM 单测**（解析 `app/build/test-results/testDebugUnitTest/*.xml`）：**77 个套件、351 项测试，0 failures / 0 errors / 0 skipped**（基线 338 项 + 新增 13 项：`RecordDeleteAndReconfirmTest`、`VideoDuplicateMatcherTest`、`ReReviewTest`、`SprintNavHostTest` 新用例）。
- **权限与模型合规**：合并 Manifest 与 `aapt2 dump permissions` 均**无 `INTERNET`、无 `ACCESS_NETWORK_STATE`**、无新增存储权限（仅原有 CAMERA / RECORD_AUDIO / DYNAMIC_RECEIVER_NOT_EXPORTED）；`pose_landmarker_lite.task` SHA-256 仍为 `59929e1d1ee95287735ddd833b19cf4ac46d29bc7afddbbf6753c459690d574a`；Room version 保持 `2` 无迁移变更。
- **最终 APK 与 vivo X100 设备端 `sha256sum` 完全一致**：
  - 主 APK `app/build/outputs/apk/debug/app-debug.apk` SHA-256 **`8b7b61bc3e0b109098ce52b5881f94257046ee187cb52523a6d9b750948ac5dd`**
  - 测试 APK `app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk` SHA-256 **`2f75f2b29b582331bbf2e53133bae7b97549071c879e31ea8a5e016282ac9d21`**

## 3. 真机仪器测试（直接 `am instrument`，未用 UTP）

- 安装方式：仅 `adb install -r`（主包与测试包分别覆盖安装，成功无「超级守护」拦截）；测试前 `KEYCODE_WAKEUP` + `wm dismiss-keyguard` + `svc power stayon true`，测试后恢复 `svc power stayon false`（stay_on=0）、`accelerometer_rotation=1`、`user_rotation=0`、`screen_off_timeout=60000`。
- vivo `com.sprint`「后台弹出界面」权限保持 `setbyuser=1, currentstate=0`（允许）。
- 最终结果（`am instrument -w -r com.sprint.test/androidx.test.runner.AndroidJUnitRunner`）：
  - **共 89 个测试方法：86 通过 / 0 失败 / 3 按 assumption 跳过**（3 个跳过均为基线缺 `sprint_two_candidates.mp4` 的既有跳过项），`Time: 155.855`，`OK (89 tests)`，结尾 `INSTRUMENTATION_CODE: -1`（instrument 结束码，非单测失败码）。
  - 原始输出：`docs/validation/evidence-2026-12-30-history-manage/instrument-full-final.txt`。
  - 新增覆盖：`SprintRepositoryTest.reconfirmReviewedUpdatesOnlyConfirmedRowAndClearsVideoDeleted`、`SprintRepositoryTest.deleteConfirmedRecordDeletesOnlyConfirmedRow`（真实 SQLite）；`HistoryScreenTest` 新增 3 项详情页删除弹窗取消/确认、视频删除时复核禁用、列表卡片无新按钮。
  - 诚实记录：前两次中间运行曾因新测试代码自身写法问题失败（一处测试期望值未算 `maxOf`、一处同用例调两次 `setContent`、一处提示文本未 `performScrollTo`），修复测试代码后全量通过；生产代码自首次干净构建后未改动。中间失败原始文件已清理，避免与最终报告混淆。

## 4. 真机 UI 端到端实测（均通过，证据在 `docs/validation/evidence-2026-12-30-history-manage/`）

1. **详情页「重新复核」校准（Phase 1）**：对专门指定的验证测试记录 `e8bd8fb6-3379-4c96-a6b5-0ca70caf22f9`（原 `startUs=233000`、`finishUs=1133000`、`5.5556 m/s`），历史列表点入详情 → 点「重新复核（校准起终点）」→ 横屏复核页自动定位起点附近帧 → 点「后一帧 ›」再点「设为起点」→「确认复核结果」：
   - 自动返回该记录详情页，详情页展示更新后的 `0.867 s · 5.77 m/s` 与起点 `0.266000 s`、新「修改时间」。
   - DB 实测（`run-as` 只读拉取 DB+WAL 校验）：`startUs` 变为 `266000`（恰好 1 个 30fps 帧间隔），`speedMps=5.7670126874`（与 `5 / ((1133000-266000)/1e6)` 精确一致），`reviewed=1`，`updatedAtEpochMs` 增大，`createdAtEpochMs`/`autoStartUs`（233000）/协议三列均不变，总记录数不变。证据 `phase1_rereview_result.json`、`phase1_detail_after_rereview.png`。
2. **详情页「删除这条记录」（Phase 2）**：同一记录详情页点删除 → 弹窗文案确认「原视频文件保留」→ 先点「取消」DB 不变 → 再点删除并「确认删除记录」：
   - 自动返回历史列表页；DB 行 `e8bd8fb6…` 已删除，行数 `32→31`，其余所有行 ID 集合逐一比对完全不变。
   - **原视频 `files/videos/e8bd8fb6-….mp4` 仍在磁盘且 SHA-256 前后完全相同**（`2beb74b69a8c7395911cef3b420956664a007ae634718dd8c2a37f0b8a2578b2`），侧车 `files/draft_configs/e8bd8fb6-….json` 也仍在。证据 `phase2_delete_result.json`、`phase2_delete_confirm_dialog.png`。
3. **首页重复导入弹窗三按钮（Phase 3）**：把唯一对应正式记录 `54b68f5a…` 的受管视频（2,227,746 B）投放到 `/sdcard/Movies/sprint_dup_e2e_src.mp4` 并触发媒体扫描，经 SAF 选择器重导：
   - 三次均弹出 `该视频已经有记录了` 弹窗，正文正确显示记录 `54b68f5a`、训练日期 `12月20日 13:15`、成绩 `0.638 s · 7.84 m/s`。
   - **取消**：DB 行数不变（31），`files/import_staging` 无残留暂存文件。
   - **复核已有记录**：直达 `54b68f5a` 的横屏复核页；未点确认前 DB 完全不变（行数、`startUs`/`finishUs`/`updatedAtEpochMs` 不变），暂存文件已清空；按返回键回到首页。
   - **仍作为新记录导入**：新建 1 条 `INCOMPLETE` 草稿 `d8306275-1e27-4660-9996-96f0364e2f6f` 并进入导入标定页，其 `createdAtEpochMs=1797743749000` 与原视频 `mvhd` 创建时间完全一致。
   - 证据：`phase3_duplicate_result.json`、`phase3_duplicate_dialog.png`、`phase3_dup_to_review_screen.png`、`phase3_import_anyway_to_setup.png` 及复现脚本。

## 5. 本次未做真机端到端覆盖的边界（如实声明）

- **Case B（原视频已删/缺失的记录，重导后用新暂存副本复核并保存以恢复 `videoUri`/`videoDeleted=false`）**：代码与分支已实现，但只真机测了「原视频可读」的 Case A；Case B 的完整复核保存恢复链路未在真机跑通。
- **同一内容已保存成多条 `CONFIRMED` 记录时的多候选取舍**：仅单测覆盖「优先有可用文件且最近更新的一条」，真机重复导入用的是唯一对应正式记录 `54b68f5a`。
- **同协议非 PB 记录重新复核为 PB 时的首页 PB 展示**：`reconfirmReviewed` 更新后 PB 查询与首页重组合刷新逻辑已经单测/Room 仪器测试覆盖，但真机 UI 走查改的是非 PB 记录且未改变其 PB 归属；删除的是非 PB 记录，同协议 PB（`9.375 m/s`）保持不变。
- **历史详情页关键帧缩略图**：Phase 1 刚返回详情页约 2 秒的截图中两张关键帧仍显示「无帧预览」（异步解码尚未完成或回退），未单独排查是否仅为加载时序；不影响本次三项功能的成绩与时间戳正确性。

## 6. 手机最终保留状态（已按 SOP 收尾）

- 已安装主/测试包即第 2 节哈希对应包（设备端哈希已核对一致）。
- 设置已恢复：`stay_on_while_plugged_in=0`、`accelerometer_rotation=1`、`user_rotation=0`、`screen_off_timeout=60000`；无 `com.sprint`、`com.sprint.test`、`app_process` 残留进程；App 已退回首页（竖屏）。
- 投放的 `/sdcard/Movies/sprint_dup_e2e_src.mp4` 及对应 MediaStore 行已删除；相册原有视频未改动；`files/import_staging` 无残留。
- **DB 变动说明**：删除了测试验证用正式记录 `e8bd8fb6-3379-4c96-a6b5-0ca70caf22f9`（其 MP4 与侧车按功能语义保留在磁盘）；新增 1 条 Phase 3「仍作为新记录导入」产生的 `INCOMPLETE` 草稿 `d8306275-1e27-4660-9996-96f0364e2f6f`（不影响 PB 与历史，可在存储页删除）；`54b68f5a` 未做任何修改。其余原有记录均保留，同协议 PB 仍为 `9.375 m/s`（约 `9.38 m/s`）。
