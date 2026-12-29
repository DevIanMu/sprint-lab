# Sprint 项目交接与当前状态

更新时间：2026-12-29（任务导向首页/记录/场地 UI 重排，已在 vivo X100 完成全量仪器与 UI 走查；B4 60fps 仍未修复）

## 1. 当前阶段摘要

Sprint 是原生 Android 单手机短跑分段测速 App（包名 `com.sprint`，桌面名 SprintLab）。最新一轮已完成**任务导向 UI 重排**并在 vivo X100（`10ADBX01L30024E`）真机验证：
- 首页改为单标题“测速”与设置入口，以当前场地/协议和“开始测试”为主任务，同条件 PB 位于主按钮之后，诊断与场地管理退出首页。
- 记录页历史列表先于趋势，筛选默认折叠；默认速度趋势，少于 3 个有效点不绘图，空历史、查询失败、无协议与记录不足分别表达。首页/历史中的“人工复核”统一为“人工已确认”，质量提示不再被误读为待复核状态。
- 场地卡以“使用”为主动作，编辑/复制/删除收进带无障碍名称的 `⋯` 菜单；标题用分段距离区分同名模板，删除二次确认保留。
- 首页与历史使用共享大数字+单位组件和两位小数列表展示；详情保留真实 PTS，并为自动建议起终点补齐原始微秒值。门线确认、拍摄待机快门、测量核心、Room schema、PB 查询与离线权限未改变。

本轮设计、计划与报告：
- `docs/superpowers/specs/2026-12-29-task-focused-ui-design.md`
- `docs/superpowers/plans/2026-12-29-task-focused-ui.md`
- `docs/validation/2026-12-29-task-focused-ui.md`（最终 APK 哈希、271 项 JVM、73 项 instrument、全部 UI 证据）。
- 前序相机/帧率报告：`docs/validation/2026-12-29-fix-verification.md`（B4 根因数据与黑帧回滚经过）、`docs/validation/2026-12-29-x100-device-test.md`（SOP 与踩坑细节）。

## 2. 继续新对话时先读

1. `docs/PROJECT_STATUS.md`（本文件）
2. `docs/validation/2026-12-29-task-focused-ui.md`（最新任务导向 UI 验证）与 `docs/validation/2026-12-29-fix-verification.md`（前序相机修复与 B4 诊断数据）
3. `AGENTS.md`（构建/测试纪律、vivo SOP、更新后的第 8 节方向与存储页 testTag 规则）
4. `docs/validation/2026-12-29-x100-device-test.md`（首轮完整踩坑：UTP 卸载风险、vivo 后台弹出权限、uiautomator/Compose 测试陷阱）
5. `docs/superpowers/specs/2026-12-28-sprint-speed-app-design.md`、`docs/DESIGN-visual.md`

## 3. 最终构建产物与验证状态

- 主 APK（任务导向 UI 重排版，本地与手机已安装包哈希一致）：`app/build/outputs/apk/debug/app-debug.apk`
  - SHA-256：`7aaaec58194d0659190d815ae80c19f479964f2b53cd99fb8e880ad36b2fb38e`
- 测试 APK：`app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk`
  - SHA-256：`278b22ea6c5932de286d55c97670717f7be206ec959114a2297549fe9c7cb89e`
- 干净构建 `./gradlew.bat clean testDebugUnitTest assembleDebug assembleDebugAndroidTest --console=plain` 成功，日志 `build/task-focused-ui-final-build.log`。
- **JVM**：57 个套件、**271 项全部通过（0 failures / 0 errors / 0 skipped）**，解析自 `app/build/test-results/testDebugUnitTest/*.xml`。
- **真机 `am instrument`**（直接运行，非 UTP）：73 项 = **70 通过 / 0 失败 / 3 缺样本合法跳过**。最终原始输出 `docs/validation/evidence-2026-12-29-task-focused-ui/instrument-full-final.txt`。
- **真机 UI 走查**：首页、记录列表与趋势提示、场地及更多菜单、横屏模板确认、拍摄待机、返回竖屏均已人工查看截图，证据目录 `docs/validation/evidence-2026-12-29-task-focused-ui/`。
- 权限合规：合并 Manifest 与 APK 均不含 `INTERNET`、`ACCESS_NETWORK_STATE`、`datatransport`；`pose_landmarker_lite.task` SHA-256 未变。
- 规格符合性与代码质量审查均通过（`SPEC_PASS` / `QUALITY_PASS`）；首轮仪器暴露的测试代码问题已修复并完成最终全量回归。

## 4. 前序已验证能力（本轮未改其核心逻辑）

- **B7 方向**：`ShootingOrientation.kt` 的 `screenOrientationPolicy` 把 4 个横屏目的地映射为 `SensorLandscape`（`SCREEN_ORIENTATION_SENSOR_LANDSCAPE`），其余非横屏目的地映射为 `Portrait`（`SCREEN_ORIENTATION_PORTRAIT`）。`SprintNavHost` 顶层用 `DisposableEffect(orientationPolicy, activity)` 写当前方向，另用 `DisposableEffect(activity)` 在整体卸载时恢复初始方向。在人为污染 `user_rotation=3` 的竖屏锁定下实测 Home/Analysis/Result 方向链均正确回竖屏。
- **草稿重进**：存储页每张未完成草稿卡片新增「继续分析/复核」（tag `storageOpenDraft_<id>`），进入该草稿冻结配置的 `Analysis`；旧 `20122818`（437 帧）草稿实测打开后真实解码推进（26→167 帧无错误）。
- **孤儿录像恢复/清理**：
  - `CaptureRecordingBridge` 分配输出文件后、`prepare` 前通过回调写同名 `files/captures/capture_<uuid>.json` 侧车（`reason=PendingCapture`、`gatesVerified=false`），已实测录像中双文件同时存在。
  - `data/OrphanCaptureRecovery.kt` 负责严格命名/canonical 父目录/15s 冷却校验的孤儿扫描、无主侧车自清、安全删除和带回滚的恢复。真机实测：
    - 有侧车孤儿恢复后原字节迁入 `files/videos/`，DB 为 `INCOMPLETE` 且快照 `reason=OrphanRecovered`、`gatesVerified=false`，自动进入 30m/5m 原协议的「真实帧门线标定」页（不验证门线不允许直接出正式成绩）。
    - 无侧车孤儿显示「无可用配置侧车」、不显示恢复按钮，只能经确认弹窗「删除残留录像」（实测确认后仅删目标文件，`files/videos/` 原封不动）。
- **B5 解码/MediaPipe/人工复核**（上一轮已验证，本轮未改解码代码）：无 Surface 解码无 `0x7f000010` 错误、真实帧数与 MP4 一致、人工复核真实帧出图与设点即时重算正常；旧 437 帧草稿重进也能正常解码。
- **B2/B3**（上一轮已验证）：Setup 自动弹权限一次/拒绝不循环/Banner 指引正常；授权后预览画面正常非暗块（本轮最终 APK 录像预览亮度 mean≈85.9/std≈53.4 再次确认正常）。

## 5. 未解决 / 未验证清单（不要写成通过）

1. **B4 60fps 录像实际仍为 30.00fps（未解决）**：主摄普通会话被 HAL 锁在 33.35ms 帧间隔；`CONTROL_AE_TARGET_FPS_RANGE` 在请求层和会话参数层都无效。**严禁再对整个 `createCaptureRequest` 调用 `setSessionParameters`（会录黑屏且无效）**。后续若继续攻关：先研究 MTK `hfps`（`availableHfpsModes`）公开/文档化途径，或用高速会话（`id=0` 有 1080p 120fps 声明）做对照实验，并用 `SensorFrameRateDiagnostics` + OpenCV 像素均值验证真实帧率与画面内容。
2. **3 项仪器测试按 assumption 跳过**：缺 `app/src/androidTest/assets/sprint_two_candidates.mp4`（双正向 2 候选/0 反向、解码帧数一致性、髋部检出仍未由该样本证明）。
3. **未验证事项**：
   - 户外实景 A/B/C 真人跑动与多候选选本人；自动与人工选帧一致性（无计时灯不宣称绝对精度）。
   - 孤儿恢复后点「保存门线快照并重新分析」走完全部复核保存链路（已验证到强制进入标定且 `gatesVerified=false`；保存链路本身为既有逻辑）。
   - 120fps 录制的完整自动分析跑完、以及 120fps 下真人冲刺过门识别/测速精度（120fps 拍摄本身与 MP4 帧率已实测通过）。
   - 时间覆盖重新手工修改生效与全局准备秒数手工深度输入拼接复测（本轮只读回正常值）。

## 6. 手机当前保留状态（已恢复原状）

- `stay_on_while_plugged_in=0`；`accelerometer_rotation=1`、`user_rotation=0`；`screen_off_timeout=60000`。
- `CAMERA` 已授予；vivo「后台弹出界面」`com.sprint` 为 `currentstate=0`。
- App 已停止并退回桌面，无 `com.sprint` 运行进程、无残留 `app_process`。
- 最新 UI 走查时首页同协议 PB 为 `0.53s · 9.38m/s`；历史页显示 2 条同协议正式记录，趋势区正确提示再完成 1 条后显示。当前选中模板为「标准跑道 · 5m」。
- 本轮只走查页面与模板确认/拍摄待机，未启动录像；未对真实视频样本、户外测速精度或 B4 帧率作新验证。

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
