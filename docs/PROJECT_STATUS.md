# Sprint 项目交接与当前状态

更新时间：2026-12-29（原生相机式模板/拍摄页 UI + 人工选帧底部滑杆手势冲突修复，均已在 vivo X100 验证；B4 60fps 仍未修复）

## 1. 当前阶段摘要

Sprint 是原生 Android 单手机短跑分段测速 App（包名 `com.sprint`，桌面名 SprintLab）。最新一轮已完成**模板设置与拍摄页原生相机 UI 重设计**并在 vivo X100（`10ADBX01L30024E`）真机实测验证：
- `SiteSetupScreen`（场地模板标定）、`TemplateConfirmScreen`（模板确认）、`CaptureScreen`（拍摄页）统一改为全屏沉浸式取景（预览铺满 2800×1260 含挖孔短边区域、无左侧 120px 黑边，隐藏系统栏并在退出时恢复），门线（起点绿/终点珊瑚）为画面核心，配极淡九宫格线与贴近门线的标签。
- 横屏右侧**只有一枚无文字圆形按钮**：拍摄页为双态红快门（白外圈+红圆 = 开始；白外圈+红色圆角方块 = 结束），标定/确认页为珊瑚圆钮+对勾。左上为返回与抽屉图标圆钮。
- 门线数值精调、协议距离、三级时间、镜头/帧率/方向、参考构图、模拟人员经过与诊断全部收进右侧深色卡片分组抽屉。
- 拍摄页进入后为待机 `Idle`（不再自动倒计时）：点一次红钮开始准备倒计时（保留最后 10 秒语音，到 0 自动开录；倒计时中点红钮不跳过），录像中再点红钮手动停止并保存草稿进入分析。拍摄页门线只读展示以保证与冻结快照一致。
- 前序已完成 B7 横屏退出回竖屏修复、存储页草稿「继续分析/复核」与 `files/captures/` 孤儿录像侧车/恢复/删除闭环（均已验证）。

**帧率能力最新结论（用户已追问确认）**：
- **120fps 可以真实拍摄**：最终 APK（`adc7d2d0...`）实测 120fps 受限高速会话录出的 MP4 为 `1920×1080`、**3495 帧 / 29.106s / `stts` 平均 120.09fps（主 delta≈749/90000）**，`SensorFrameRateDiagnostics` 录像阶段持续报告 `measuredFps=120.08`（`sensorFrameDurationNs=8,337,500` ≈ 8.34ms），画面明亮实景非黑帧，且时长与 30s 真实窗口一致（实时时间戳非慢动作拉伸）。预览在 120fps 下正常连接可见。证据：`docs/validation/evidence-2026-12-29-fix-verify/fps120-mp4-verification.txt`、`fps120-diagnostics-logcat.txt`。注意：120fps 全量自动分析（3495 帧按约 5–8 帧/秒推理）预计要数分钟到约 10 分钟量级，本轮只验证到分析前 42 帧正常后退出保留视频，未跑完全部分析。
- **60fps 可以选、可以走拍摄流程，但录出的 MP4 实际只有 30.00fps（B4 未解决）**：普通会话下 `SENSOR_TIMESTAMP` 间隔与 `SENSOR_FRAME_DURATION` 均为 33.35ms。请求层 AE 区间、preview RECORD 模板、`SessionConfiguration`+`STREAM_USE_CASE_VIDEO_RECORD`、`MediaRecorder` 参数顺序修正、以及 `setSessionParameters` 都无法让主摄普通会话输出 60fps。主摄只有高速会话路径（`isHighSpeedCapture(>=120)`）才真正切到了高帧率传感器模式（120fps 走 `createConstrainedHighSpeedCaptureSession` 成功）。

- **本轮最重要的踩坑（后续严禁重蹈）**：曾尝试 `SessionConfiguration.setSessionParameters(device.createCaptureRequest(TEMPLATE_RECORD)...)` 传入帧率区间，结果模板 builder 自带的默认键值一起作为会话参数下发，**把 X100 预览和录像全部变成黑帧（MP4 像素 mean≈10/std≈2），且帧率仍无变化**。已从最终代码中彻底移除该逻辑，最终版实测 MP4 像素 mean≈140/std≈21（明亮实景），预览也正常。排查证据见报告第 4 节 OpenCV 逐帧像素对比表。
- **必读最新修复验证报告：`docs/validation/2026-12-29-fix-verification.md`**（含 APK 哈希、测试数字、全部真机证据文件索引、B4 根因数据与黑帧回滚经过）。
- 前两轮报告：`docs/validation/2026-12-29-x100-retest.md`、`docs/validation/2026-12-29-x100-device-test.md`（SOP 与踩坑细节仍有效）。
- 工作区不是 Git 仓库，未执行 Git 初始化或提交。
- **手机上安装的主 APK 与本地当前源码一致**（SHA-256 `9dc3faff...`，已从手机 `/data/app/.../base.apk` 拉回哈希核对一致）。

## 2. 继续新对话时先读

1. `docs/PROJECT_STATUS.md`（本文件）
2. `docs/validation/2026-12-29-fix-verification.md`（最新修复验证与 B4 诊断数据）
3. `AGENTS.md`（构建/测试纪律、vivo SOP、更新后的第 8 节方向与存储页 testTag 规则）
4. `docs/validation/2026-12-29-x100-device-test.md`（首轮完整踩坑：UTP 卸载风险、vivo 后台弹出权限、uiautomator/Compose 测试陷阱）
5. `docs/superpowers/specs/2026-12-28-sprint-speed-app-design.md`、`docs/DESIGN-visual.md`

## 3. 最终构建产物与验证状态

- 主 APK（原生相机式 UI + 复核滑杆修复版，当前与本地源码及手机已安装包一致）：`app/build/outputs/apk/debug/app-debug.apk`
  - SHA-256：`9dc3faff860a1de9ade788bf150b95c79fd53b4ba3ceb979c112d3435c633704`（已安装到手机）
- 测试 APK：`app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk`
  - SHA-256：`516bea0708f7636eb1f22271075dda99cbc6ba51c3c6108c0cf43eacb63f02f9`（已安装到手机）
- **人工选帧底部滑杆手势冲突修复（本轮已真机验证）**：原因原底部栏 70dp 中逐帧按钮占 44dp，滑杆仅剩 22dp 且紧贴屏幕底边，横滑被 OriginOS 底部全面屏手势（返回/桌面/多任务）抢走。修复：复核页也启用沉浸隐藏系统栏（`ImmersiveCameraEffect(allowCutout = false)`，退出恢复）；底部控制区改 112dp，滑杆移到逐帧按钮**上方**，触摸热区 44dp、距屏幕底边约 60dp 净距、左右内缩 28dp 避开侧边返回手势，按下即定位帧、拖动即时跟手，手柄放大为白圈珊瑚圆点。`ReviewScreenTest` 新增安全间距与拖动断言。真机用 `input swipe` 带 35px 上滑漂移横拖滑杆：帧号从 `0` 准确变到 `129/201`，前台仍为 `com.sprint/.MainActivity`（未触发系统手势）；截图 `docs/validation/evidence-2026-12-29-native-camera-ui/09-review-lifted-timeline.png`（拖动前）与 `10-review-after-drag.png`（拖动后），全量仪器输出 `instrument-full-review-fix.txt`。
- **原生相机式 UI 验证（本轮已真机实测）**：
  - 干净构建 `./gradlew.bat clean testDebugUnitTest assembleDebug assembleDebugAndroidTest --console=plain` 成功；**JVM 264 项全过（0 failures / 0 errors / 0 skipped，新增 2 项手动快门单测）**；合并 Manifest 无 `INTERNET`/`ACCESS_NETWORK_STATE`/`datatransport`；模型 SHA-256 未变。
  - 最新最终安装 APK 上 `am instrument -w -r`：**48 项 = 45 通过 / 0 失败 / 3 缺样本合法跳过**（跳过项仍是缺 `sprint_two_candidates.mp4` 的 3 项）。最新原始输出见 `docs/validation/evidence-2026-12-29-native-camera-ui/instrument-full-review-fix.txt`。
  - 真机 UI 走查截图（均在 `docs/validation/evidence-2026-12-29-native-camera-ui/`）：`01-setup-fullscreen.png`（标定全屏无黑边）、`02-setup-drawer.png`（标定抽屉）、`03-confirm-fullscreen.png`（确认全屏）、`04-confirm-drawer.png`（确认抽屉）、`05-capture-idle.png`（拍摄待机红圆快门）、`06-capture-preparing.png`（倒计时 10s 胶囊+红圆钮）、`07-capture-recording.png`（录像中红圆角停止钮+REC 计时）、`08-after-stop-analysis.png`（停止后回竖屏分析页、系统栏恢复、真实解码中）。
  - 本轮走查录制 MP4 `6f173347-...mp4` 经 OpenCV 验证 `1920×1080`、266 帧、中间帧 `mean=109.3/std=19.2`（明亮实景非黑帧，验证记录 `mp4-check.txt`）；`PROJECT_STATUS.md` 此前所述「手机上主 APK 为 adc7d2d0 / 33dd0cb」等旧哈希已被本条取代。
- **应用名称与图标（已改并在真机验证）**：显示名改为 `SprintLab`（新增 `res/values/strings.xml` 的 `app_name`，Manifest `android:label="@string/app_name"`，首页左上角品牌字改为 `SprintLab`）；包名仍为 `com.sprint`，用 `adb install -r` 覆盖安装，数据、权限、`start_bg_activity=0` 均保留。图标参考 GeFeiSites `brand_set` 的「正方形 SVG 母版（简单字母 + 品牌底色）→ 按各平台尺寸派生 PNG/自适应资源」做法：母版为 `#E34432` 珊瑚红底 + 前倾白色 `S` 字母，源文件与本地零新增依赖生成脚本在 `docs/design/icon/`（Chrome headless 把 SVG 渲染成 PNG，Pillow LANCZOS 降采样到 5 档密度；含 `mipmap-anydpi-v26` 自适应图标背景/前景/单色 VectorDrawable 层与圆角回退 PNG）。重生成命令：`python docs/design/icon/generate_icons.py`。
- 真机验证证据（`docs/validation/evidence-2026-12-29-fix-verify/`）：`brand-03-launcher-icon-sprintlab.png`（桌面圆形图标 + `SprintLab` 名称实拍）、`brand-02-system-app-details-sprintlab.png`（系统应用信息页 `SprintLab` 与新图标）、`brand-01-app-home-sprintlab.png`（首页 `SprintLab`）。`aapt2 dump badging` 显示 `application-label:'SprintLab'`。
- 干净构建 `./gradlew.bat clean testDebugUnitTest assembleDebug assembleDebugAndroidTest --console=plain`：`BUILD SUCCESSFUL`（名称/图标本轮日志 `build/icon-build.log`）。
- **JVM 单测**：56 个套件、**264 项测试全部通过（0 failures / 0 errors / 0 skipped）**，解析自 `app/build/test-results/testDebugUnitTest/*.xml`。
- **真机 `am instrument`**（直接运行，非 UTP）：48 项 = **45 通过 / 0 失败 / 3 缺样本合法跳过**（含复核滑杆修复最终版实测）。
- 权限合规：合并 Manifest 与 APK 均不含 `INTERNET`、`ACCESS_NETWORK_STATE`、`datatransport`；`pose_landmarker_lite.task` 未改动。

## 4. 已实现并在本轮真机验证的内容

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
- 本轮 UI 走查未新增/修改任何 `CONFIRMED` 正式成绩（首页当前显示已有同协议 PB `0.533 s · 9.38 m/s`）；「标准跑道」模板协议保留 30m/5m/20m/请求60fps/准备 15s 窗口 25s、门线中心仍为起点 30% / 终点 72%（走查时执行过一次原样保存，参考构图帧可能已刷新）。
- `files/videos/` 现有 12 个 MP4（本轮走查前已存在 11 个，均未改动；本轮新增 1 个手动停止的 INCOMPLETE 录像 `6f173347-d632-48e3-8826-7f6b524cd726.mp4`，对应草稿可在 App 存储页自行删除）。当前选中模板为 `标准跑道`。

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
