# Sprint Android 单手机分段测速 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 构建一款在 vivo X100 上离线运行的原生 Android App，完成固定场地标定、完整窗口录像、多人员候选分析、髋部过线计时、人工复核和同协议历史追踪。

**Architecture:** 单 App 模块内按边界分包：纯 Kotlin 测量核心不依赖 Android；Camera2 负责能力探测与录像；MediaCodec/MediaExtractor 负责按显示顺序解码；MediaPipe Pose Landmarker VIDEO 模式负责端侧姿态；Room/DataStore 与 app-specific 文件目录负责本地数据。Compose UI 通过状态机串联草稿、候选、复核和正式记录，禁止网络依赖。

**Tech Stack:** Kotlin、Jetpack Compose、Camera2、MediaRecorder、MediaExtractor/MediaCodec、MediaPipe Tasks Vision、Room、DataStore、JUnit4、AndroidX Test、Compose UI Test。

---

## 执行约束与里程碑

- 当前工作区没有 Android 工程或 Git 仓库。Task 1 先建立标准工程；后续任务在隔离 worktree/分支执行，提交命令仅在用户要求 Git 提交时运行。
- **里程碑 A（Task 1～4）**：测量核心、协议、候选识别和本地持久化可通过单元测试。
- **里程碑 B（Task 5～8）**：X100 可枚举镜头、录制真实视频、解码并完成端侧多人姿态分析。
- **里程碑 C（Task 9～13）**：完整 UI、复核、历史与实机验证闭环。
- 产品规格：`docs/superpowers/specs/2026-12-28-sprint-speed-app-design.md`。
- 视觉规范：`docs/DESIGN-visual.md`。
- 技术调研：`docs/research/2026-12-28-single-phone-sprint-timing.md`。
- 交互参考：`prototype/sprint-flow/Sprint Flow Demo.html`。该文件由用户自行检查，尚未运行浏览器自动验证。

## 文件结构

```text
app/src/main/java/com/sprint/
├── SprintApplication.kt                 # 手动依赖装配与数据库初始化
├── core/measurement/
│   ├── Geometry.kt                     # 点、二维门线、有符号距离、插值
│   ├── MeasurementModels.kt            # 协议、样本、事件、成绩类型
│   ├── CandidateFinder.kt              # 分轨迹状态机与多候选输出
│   └── ProtocolPolicy.kt               # 时间配置与同协议比较键
├── core/session/
│   └── RecordingSession.kt             # 准备/等待/完成纯状态机
├── data/
│   ├── SprintDatabase.kt               # Room 实体、DAO、数据库
│   ├── SprintRepository.kt             # 草稿、正式记录、PB、场地快照
│   ├── SettingsRepository.kt           # 全局/场地/本次三级时间配置
│   └── VideoStore.kt                   # 原子写入、保留与删除边界
├── camera/
│   ├── CameraCapabilities.kt           # 镜头/尺寸/帧率模型
│   ├── Camera2Probe.kt                 # Camera2 枚举
│   └── SprintCameraController.kt       # 预览、锁定配置、录像与停止
├── analysis/
│   ├── VideoFrame.kt                   # 解码帧和时间戳
│   ├── VideoFrameDecoder.kt            # 解码接口
│   ├── CodecVideoFrameDecoder.kt       # Android 解码实现
│   ├── PoseEngine.kt                   # 姿态引擎接口
│   ├── MediaPipePoseEngine.kt          # VIDEO 同步逐帧适配
│   └── SprintAnalyzer.kt               # 解码→姿态→轨迹→候选管线
├── ui/
│   ├── SprintNavHost.kt                # 页面路由和草稿状态
│   ├── theme/SprintTheme.kt            # 视觉 Tokens
│   ├── setup/SiteSetupScreen.kt        # 首次标定与模板确认
│   ├── capture/CaptureScreen.kt        # 倒计时与完整窗口录像
│   ├── analysis/AnalysisScreen.kt      # 阶段与候选选择
│   ├── result/ResultScreen.kt          # 成绩与置信度分流
│   ├── review/ReviewScreen.kt          # 逐帧复核
│   ├── history/HistoryScreen.kt        # 同协议趋势和 PB
│   └── settings/SettingsScreen.kt      # 时间、存储与诊断
└── assets/pose_landmarker_lite.task    # 官方模型，来源和哈希留档
```

### Task 1: 建立 Android 工程与纯 Kotlin 测试基线

**Files:**
- Create: `settings.gradle.kts`
- Create: `build.gradle.kts`
- Create: `app/build.gradle.kts`
- Create: `app/src/main/AndroidManifest.xml`
- Create: `app/src/test/java/com/sprint/core/measurement/GeometryTest.kt`

- [ ] **Step 1: 用 Android Studio 当前稳定版 Empty Activity 模板建立工程**

设置：

```text
Application name: Sprint
Package name: com.sprint
Language: Kotlin
UI: Jetpack Compose
Minimum SDK: 30
Build config: 保留模板生成的 testDebugUnitTest 和 connectedDebugAndroidTest
```

`AndroidManifest.xml` 增加实际所需权限，不申请网络：

```xml
<uses-permission android:name="android.permission.CAMERA" />
<uses-permission android:name="android.permission.RECORD_AUDIO" />
<uses-feature android:name="android.hardware.camera.any" android:required="true" />
<application android:theme="@style/Theme.Sprint" android:label="Sprint">
    <activity android:name=".MainActivity" android:exported="true">
        <intent-filter>
            <action android:name="android.intent.action.MAIN" />
            <category android:name="android.intent.category.LAUNCHER" />
        </intent-filter>
    </activity>
</application>
```

- [ ] **Step 2: 运行模板测试，确认基线**

Run: `./gradlew testDebugUnitTest`
Expected: `BUILD SUCCESSFUL`，模板单元测试 0 failures。

- [ ] **Step 3: 写第一个失败测试**

```kotlin
package com.sprint.core.measurement

import org.junit.Assert.assertEquals
import org.junit.Test

class GeometryTest {
    @Test fun `signedSide changes sign across gate`() {
        val gate = Gate(Point(100f, 0f), Point(100f, 200f))
        assertEquals(20000f, signedSide(gate, Point(0f, 100f)), 0.0001f)
        assertEquals(-20000f, signedSide(gate, Point(200f, 100f)), 0.0001f)
    }
}
```

- [ ] **Step 4: 验证失败并最小实现**

Run: `./gradlew testDebugUnitTest --tests '*GeometryTest*'`
Expected: FAIL，`Gate` 未定义。

Create `Geometry.kt`：

```kotlin
package com.sprint.core.measurement

data class Point(val x: Float, val y: Float)
data class Gate(val a: Point, val b: Point)

fun signedSide(gate: Gate, point: Point): Float =
    (gate.b.x - gate.a.x) * (point.y - gate.a.y) -
        (gate.b.y - gate.a.y) * (point.x - gate.a.x)
```

Run same test. Expected: PASS。

- [ ] **Step 5: Commit（仅用户要求时）**

```bash
git add app build.gradle.kts settings.gradle.kts gradle gradlew gradlew.bat
 git commit -m "build: bootstrap Sprint Android app"
```

### Task 2: 门线插值、成绩与协议比较键

**Files:**
- Create: `app/src/main/java/com/sprint/core/measurement/MeasurementModels.kt`
- Modify: `app/src/main/java/com/sprint/core/measurement/Geometry.kt`
- Create: `app/src/main/java/com/sprint/core/measurement/ProtocolPolicy.kt`
- Test: `app/src/test/java/com/sprint/core/measurement/MeasurementTest.kt`

- [ ] **Step 1: 写插值和成绩失败测试**

```kotlin
package com.sprint.core.measurement

import org.junit.Assert.assertEquals
import org.junit.Test

class MeasurementTest {
    private val gate = Gate(Point(100f, 200f), Point(100f, 0f))

    @Test fun `crossing uses real timestamps`() {
        val before = TimedPoint(10, 1_000_000, Point(90f, 100f))
        val after = TimedPoint(11, 1_020_000, Point(110f, 100f))
        val event = interpolateCrossing(gate, before, after)!!
        assertEquals(1_010_000, event.timestampUs)
        assertEquals(1_010_000.0 / 1_000_000.0, event.timestampUs / 1e6, 0.0)
    }

    @Test fun `score uses known distance`() {
        val result = SprintResult.fromDistance(5.0, 1_000_000, 1_625_000)
        assertEquals(0.625, result.segmentSeconds, 0.000001)
        assertEquals(8.0, result.speedMps, 0.000001)
    }

    @Test fun `different runups do not share protocol`() {
        val a = ProtocolKey(MaxSpeed, 3000, 500)
        val b = a.copy(runUpCm = 4000)
        assertEquals(false, a.sameComparableProtocol(b))
    }
}
```

- [ ] **Step 2: 验证失败**

Run: `./gradlew testDebugUnitTest --tests '*MeasurementTest*'`
Expected: FAIL，测量类型未定义。

- [ ] **Step 3: 实现模型与计算**

`MeasurementModels.kt`：

```kotlin
package com.sprint.core.measurement

data class TimedPoint(val frameIndex: Long, val timestampUs: Long, val point: Point)
data class CrossingEvent(val frameBefore: Long, val frameAfter: Long, val timestampUs: Long)
data class SprintResult(val segmentSeconds: Double, val speedMps: Double) {
    companion object {
        fun fromDistance(distanceM: Double, startUs: Long, finishUs: Long): SprintResult {
            require(distanceM > 0) { "distanceM must be positive" }
            require(finishUs > startUs) { "finish must follow start" }
            val seconds = (finishUs - startUs) / 1_000_000.0
            return SprintResult(seconds, distanceM / seconds)
        }
    }
}

enum class TestTarget { GeneralFlying, MaxSpeed }
val MaxSpeed = TestTarget.MaxSpeed

data class ProtocolKey(val target: TestTarget, val runUpCm: Int, val distanceMm: Int) {
    init { require(runUpCm >= 0 && distanceMm > 0) }
    fun sameComparableProtocol(other: ProtocolKey): Boolean = this == other
}
```

Append to `Geometry.kt`：

```kotlin
fun interpolateCrossing(gate: Gate, before: TimedPoint, after: TimedPoint): CrossingEvent? {
    val d0 = signedSide(gate, before.point)
    val d1 = signedSide(gate, after.point)
    if (d0 >= 0 || d1 < 0 || d1 == d0) return null
    val alpha = (-d0 / (d1 - d0)).toDouble()
    val timestamp = before.timestampUs + ((after.timestampUs - before.timestampUs) * alpha).toLong()
    return CrossingEvent(before.frameIndex, after.frameIndex, timestamp)
}
```

门线端点必须按预期跑动方向定向，使过线前 `signedSide < 0`、过线后 `signedSide >= 0`；交换跑动方向时同时交换每条门线的端点，不能只翻转 UI 箭头。

- [ ] **Step 4: 实现可编辑时间配置**

`ProtocolPolicy.kt`：

```kotlin
package com.sprint.core.measurement

data class TimingConfig(val prepSeconds: Int = 60, val windowSeconds: Int = 60) {
    init {
        require(prepSeconds >= 5) { "prepSeconds must be at least 5" }
        require(windowSeconds >= 10) { "windowSeconds must be at least 10" }
    }
    fun forSite(site: TimingConfig) = copy(prepSeconds = site.prepSeconds, windowSeconds = site.windowSeconds)
    fun forSession(session: TimingConfig) = session
}
```

Add test：

```kotlin
@Test fun `session timing overrides site and global`() {
    val global = TimingConfig(60, 60)
    val site = TimingConfig(45, 75)
    val session = TimingConfig(90, 120)
    assertEquals(session, global.forSite(site).forSession(session))
}
```

- [ ] **Step 5: 运行测试并提交**

Run: `./gradlew testDebugUnitTest --tests '*MeasurementTest*'`
Expected: PASS。

```bash
git add app/src/main/java/com/sprint/core app/src/test/java/com/sprint/core
 git commit -m "feat: add sprint measurement geometry and protocols"
```

### Task 3: 多人员轨迹候选状态机

**Files:**
- Create: `app/src/main/java/com/sprint/core/measurement/CandidateFinder.kt`
- Modify: `app/src/main/java/com/sprint/core/measurement/MeasurementModels.kt`
- Test: `app/src/test/java/com/sprint/core/measurement/CandidateFinderTest.kt`

- [ ] **Step 1: 写正反向与多候选测试**

```kotlin
package com.sprint.core.measurement

import org.junit.Assert.assertEquals
import org.junit.Test

class CandidateFinderTest {
    private val gates = GatePair(
        Gate(Point(100f, 300f), Point(100f, 0f)),
        Gate(Point(500f, 300f), Point(500f, 0f))
    )

    private fun sample(track: Long, frame: Long, x: Float) = PoseSample(
        trackId = track,
        timed = TimedPoint(frame, frame * 10_000, Point(x, 150f)),
        confidence = 0.9f
    )

    @Test fun `reverse track is ignored and two forward tracks remain candidates`() {
        val samples = buildList {
            listOf(550f, 450f, 350f, 250f, 150f, 50f).forEachIndexed { i, x -> add(sample(9, i.toLong(), x)) }
            listOf(50f, 150f, 250f, 350f, 450f, 550f).forEachIndexed { i, x -> add(sample(1, 10L + i, x)) }
            listOf(50f, 150f, 250f, 350f, 450f, 550f).forEachIndexed { i, x -> add(sample(2, 30L + i, x)) }
        }
        val candidates = CandidateFinder(gates, 5.0).find(samples)
        assertEquals(listOf(1L, 2L), candidates.map { it.trackId })
    }
}
```

- [ ] **Step 2: 验证失败**

Run: `./gradlew testDebugUnitTest --tests '*CandidateFinderTest*'`
Expected: FAIL，`CandidateFinder` 未定义。

- [ ] **Step 3: 实现候选类型和状态机**

Append models：

```kotlin
data class GatePair(val start: Gate, val finish: Gate)
data class PoseSample(val trackId: Long, val timed: TimedPoint, val confidence: Float)
data class AttemptCandidate(
    val trackId: Long,
    val start: CrossingEvent,
    val finish: CrossingEvent,
    val confidence: Float,
    val result: SprintResult
)
```

Create `CandidateFinder.kt`：

```kotlin
package com.sprint.core.measurement

class CandidateFinder(
    private val gates: GatePair,
    private val distanceM: Double,
    private val minConfidence: Float = 0.5f
) {
    fun find(samples: List<PoseSample>): List<AttemptCandidate> = samples
        .sortedWith(compareBy<PoseSample> { it.timed.timestampUs }.thenBy { it.trackId })
        .groupBy { it.trackId }
        .mapNotNull { (trackId, track) -> findForTrack(trackId, track.sortedBy { it.timed.timestampUs }) }

    private fun findForTrack(trackId: Long, track: List<PoseSample>): AttemptCandidate? {
        var previous: PoseSample? = null
        var start: CrossingEvent? = null
        val confidences = mutableListOf<Float>()
        for (current in track) {
            val prev = previous
            if (current.confidence >= minConfidence) {
                confidences += current.confidence
                if (prev != null && current.timed.frameIndex - prev.timed.frameIndex <= 3) {
                    if (start == null) {
                        start = interpolateCrossing(gates.start, prev.timed, current.timed)
                    } else {
                        val finish = interpolateCrossing(gates.finish, prev.timed, current.timed)
                        if (finish != null && finish.timestampUs > start.timestampUs) {
                            return AttemptCandidate(trackId, start, finish, confidences.min(),
                                SprintResult.fromDistance(distanceM, start.timestampUs, finish.timestampUs))
                        }
                    }
                }
                previous = current
            }
        }
        return null
    }
}
```

`ponytail:` 首版只插值最多 3 帧缺口；更长缺口进入人工复核，升级路径是带不确定度的轨迹补全。

- [ ] **Step 4: 增加缺失终点测试并运行**

```kotlin
@Test fun `missing finish returns no candidate`() {
    val samples = listOf(50f, 150f, 250f, 350f).mapIndexed { i, x -> sample(1, i.toLong(), x) }
    assertEquals(0, CandidateFinder(gates, 5.0).find(samples).size)
}
```

Run: `./gradlew testDebugUnitTest --tests '*CandidateFinderTest*'`
Expected: 2 tests PASS。

- [ ] **Step 5: Commit（仅用户要求时）**

```bash
git add app/src/main/java/com/sprint/core/measurement app/src/test/java/com/sprint/core/measurement
 git commit -m "feat: detect multiple sprint candidates by track"
```

### Task 4: 草稿、正式记录和三级配置持久化

**Files:**
- Create: `app/src/main/java/com/sprint/data/SprintDatabase.kt`
- Create: `app/src/main/java/com/sprint/data/SprintRepository.kt`
- Create: `app/src/main/java/com/sprint/data/VideoStore.kt`
- Create: `app/src/main/java/com/sprint/data/SettingsRepository.kt`
- Test: `app/src/androidTest/java/com/sprint/data/SprintRepositoryTest.kt`

- [ ] **Step 1: 添加 Room/DataStore 并写数据库失败测试**

使用工程版本目录加入 AndroidX 当前稳定 Room、DataStore 和 `room-testing`，通过 KSP 配置编译器。测试只依赖公开行为：

```kotlin
@Test fun draftDoesNotAffectPbUntilConfirmed() = runTest {
    val draft = repository.createDraft(videoUri, protocol, timing)
    assertNull(repository.best(protocol))
    repository.confirm(draft.id, candidate, reviewed = false)
    assertEquals(candidate.result.speedMps, repository.best(protocol)!!.speedMps, 0.0001)
}
```

- [ ] **Step 2: 验证测试无法通过**

Run: `./gradlew connectedDebugAndroidTest --tests '*SprintRepositoryTest*'`（连接 X100）
Expected: FAIL，`SprintRepository` 未实现。

- [ ] **Step 3: 定义持久化边界**

`SprintDatabase.kt` 必须包含：

```kotlin
@Entity data class RecordEntity(
    @PrimaryKey val id: String,
    val status: String, // DRAFT / CONFIRMED / INCOMPLETE
    val createdAtEpochMs: Long,
    val target: String,
    val runUpCm: Int,
    val distanceMm: Int,
    val videoUri: String,
    val startUs: Long?,
    val finishUs: Long?,
    val speedMps: Double?,
    val reviewed: Boolean,
    val candidateCount: Int,
    val configSnapshotJson: String
)

@Dao interface RecordDao {
    @Insert suspend fun insert(record: RecordEntity)
    @Query("SELECT * FROM RecordEntity WHERE id = :id") suspend fun byId(id: String): RecordEntity?
    @Query("SELECT * FROM RecordEntity WHERE status = 'CONFIRMED' AND target = :target AND runUpCm = :runUpCm AND distanceMm = :distanceMm ORDER BY speedMps DESC LIMIT 1")
    suspend fun best(target: String, runUpCm: Int, distanceMm: Int): RecordEntity?
    @Query("UPDATE RecordEntity SET status = 'CONFIRMED', startUs = :startUs, finishUs = :finishUs, speedMps = :speedMps, reviewed = :reviewed WHERE id = :id")
    suspend fun confirm(id: String, startUs: Long, finishUs: Long, speedMps: Double, reviewed: Boolean)
}

@Database(entities = [RecordEntity::class], version = 1)
abstract class SprintDatabase : RoomDatabase() { abstract fun records(): RecordDao }
```

- [ ] **Step 4: 实现原子视频存储**

`VideoStore.kt`：

```kotlin
class VideoStore(private val directory: File) {
    fun finalize(temp: File, id: String): File {
        require(temp.isFile && temp.length() > 0) { "Recording is empty" }
        val destination = File(directory, "$id.mp4")
        check(!destination.exists()) { "Record already exists" }
        if (!temp.renameTo(destination)) {
            temp.copyTo(destination)
            if (!temp.delete()) temp.deleteOnExit()
        }
        return destination
    }
    fun deleteOwned(id: String): Boolean = File(directory, "$id.mp4").delete()
}
```

- [ ] **Step 5: 实现 Repository 并验证**

`SprintRepository.createDraft` 先写入 `DRAFT`，`confirm` 只更新同一条记录；`best` 必须按 `ProtocolKey` 三个字段查询。`SettingsRepository` 分别保存全局和场地 `TimingConfig`，本次值只保留在 `SavedStateHandle`，不覆盖模板。

Run: `./gradlew connectedDebugAndroidTest --tests '*SprintRepositoryTest*'`
Expected: PASS；杀进程重开后草稿仍存在。

- [ ] **Step 6: Commit（仅用户要求时）**

```bash
git add app/src/main/java/com/sprint/data app/src/androidTest/java/com/sprint/data app/build.gradle.kts
 git commit -m "feat: persist drafts records and timing configuration"
```

### Task 5: X100 Camera2 能力探测与诊断页

**Files:**
- Create: `app/src/main/java/com/sprint/camera/CameraCapabilities.kt`
- Create: `app/src/main/java/com/sprint/camera/Camera2Probe.kt`
- Create: `app/src/androidTest/java/com/sprint/camera/Camera2ProbeTest.kt`
- Create: `app/src/main/java/com/sprint/ui/settings/CameraDiagnosticsScreen.kt`

- [ ] **Step 1: 写能力模型测试**

```kotlin
@Test fun fpsLabelsUseActualAdvertisedRanges() {
    val capability = CameraCapability("0", "主摄", listOf(Size(1920, 1080)), listOf(FpsRange(30, 60)), listOf(HighSpeedMode(Size(1280, 720), FpsRange(120, 120))))
    assertEquals("1280×720 @ 120 fps", capability.highSpeed.single().label)
}
```

- [ ] **Step 2: 实现数据模型**

```kotlin
data class FpsRange(val min: Int, val max: Int)
data class HighSpeedMode(val size: Size, val range: FpsRange) {
    val label get() = "${size.width}×${size.height} @ ${range.max} fps"
}
data class CameraCapability(
    val id: String,
    val displayName: String,
    val sizes: List<Size>,
    val normalFps: List<FpsRange>,
    val highSpeed: List<HighSpeedMode>
)
```

- [ ] **Step 3: 实现 Camera2Probe**

对每个 `cameraManager.cameraIdList` 读取：

```kotlin
val c = manager.getCameraCharacteristics(id)
val map = c.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
val normal = c.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES).orEmpty()
val highSpeed = map?.highSpeedVideoSizes.orEmpty().flatMap { size ->
    map!!.getHighSpeedVideoFpsRangesFor(size).map { range ->
        HighSpeedMode(size, FpsRange(range.lower, range.upper))
    }
}
```

使用 `LENS_INFO_AVAILABLE_FOCAL_LENGTHS` 和实机预览建立镜头显示名；不能硬编码“主摄支持 240 fps”。

- [ ] **Step 4: 在 X100 运行探测并保存诊断输出**

Run: `./gradlew connectedDebugAndroidTest --tests '*Camera2ProbeTest*'`
Expected: PASS，测试只断言后置摄像头存在；日志列出所有镜头、尺寸和帧率，不断言未确认规格。

将实际输出保存为 `docs/validation/x100-camera-capabilities.txt`，并注明系统版本和日期。

- [ ] **Step 5: 诊断 UI 验证**

诊断页逐项显示 `displayName`、普通范围、高速模式和选中状态；超广角与主摄分别展示。截图保存为 `docs/validation/x100-camera-diagnostics.png`。

- [ ] **Step 6: Commit（仅用户要求时）**

```bash
git add app/src/main/java/com/sprint/camera app/src/main/java/com/sprint/ui/settings app/src/androidTest/java/com/sprint/camera docs/validation
 git commit -m "feat: probe actual camera capabilities"
```

### Task 6: 可恢复录像与准备/等待窗口状态机

**Files:**
- Create: `app/src/main/java/com/sprint/core/session/RecordingSession.kt`
- Create: `app/src/main/java/com/sprint/camera/SprintCameraController.kt`
- Test: `app/src/test/java/com/sprint/core/session/RecordingSessionTest.kt`
- Test: `app/src/androidTest/java/com/sprint/camera/SprintCameraControllerTest.kt`

- [ ] **Step 1: 写“他人经过不停止”状态测试**

```kotlin
@Test fun peopleCrossingNeverEndsRecording() {
    var state: RecordingState = RecordingState.Preparing(60)
    state = reduce(state, RecordingEvent.CountdownFinished)
    repeat(4) { state = reduce(state, RecordingEvent.PersonCrossed) }
    assertEquals(RecordingState.Recording, state)
    state = reduce(state, RecordingEvent.WindowFinished)
    assertEquals(RecordingState.ReadyToAnalyze, state)
}
```

- [ ] **Step 2: 实现纯状态机**

```kotlin
sealed interface RecordingState {
    data class Preparing(val secondsLeft: Int) : RecordingState
    data object Recording : RecordingState
    data object ReadyToAnalyze : RecordingState
    data object Cancelled : RecordingState
}
sealed interface RecordingEvent {
    data object CountdownFinished : RecordingEvent
    data object PersonCrossed : RecordingEvent
    data object UserStopped : RecordingEvent
    data object WindowFinished : RecordingEvent
}
fun reduce(state: RecordingState, event: RecordingEvent): RecordingState = when {
    state is RecordingState.Preparing && event is RecordingEvent.CountdownFinished -> RecordingState.Recording
    state == RecordingState.Recording && event is RecordingEvent.PersonCrossed -> state
    state == RecordingState.Recording && event is RecordingEvent.UserStopped -> RecordingState.ReadyToAnalyze
    state == RecordingState.Recording && event is RecordingEvent.WindowFinished -> RecordingState.ReadyToAnalyze
    else -> state
}
```

- [ ] **Step 3: 实现 Camera2 录像控制器**

`SprintCameraController` 的公开接口固定为：

```kotlin
interface CameraController {
    suspend fun prepare(config: CaptureConfig, preview: Surface, output: File)
    suspend fun startRecording()
    suspend fun stopRecording(): RecordedVideo
    fun close()
}
data class CaptureConfig(val cameraId: String, val size: Size, val fps: Int, val stabilization: Boolean)
data class RecordedVideo(val file: File, val width: Int, val height: Int, val frameRate: Int)
```

普通 60 fps 使用正常 session；`>=120 fps` 只使用 `CameraConstrainedHighSpeedCaptureSession` 和枚举出的尺寸/FPS。预览与编码 Surface 必须符合高速会话限制。录像期间锁定 `cameraId`、尺寸和 FPS；失败时关闭 session 并保留非空临时文件用于诊断。

- [ ] **Step 4: 实机验证完整窗口**

在 X100 设置准备 5 秒、窗口 15 秒，安排正向和反向人员经过。Expected: 只有倒计时结束触发录像，人员经过不停止；15 秒到达或手动停止后才进入分析；输出 MP4 可播放且时间戳单调。

- [ ] **Step 5: 运行测试并提交**

Run: `./gradlew testDebugUnitTest connectedDebugAndroidTest --tests '*RecordingSessionTest*' --tests '*SprintCameraControllerTest*'`
Expected: 0 failures。

```bash
git add app/src/main/java/com/sprint/core/session app/src/main/java/com/sprint/camera app/src/test app/src/androidTest
 git commit -m "feat: record complete sprint windows with camera2"
```

### Task 7: 顺序解码与 MediaPipe VIDEO 姿态引擎

**Files:**
- Create: `app/src/main/java/com/sprint/analysis/VideoFrame.kt`
- Create: `app/src/main/java/com/sprint/analysis/VideoFrameDecoder.kt`
- Create: `app/src/main/java/com/sprint/analysis/CodecVideoFrameDecoder.kt`
- Create: `app/src/main/java/com/sprint/analysis/PoseEngine.kt`
- Create: `app/src/main/java/com/sprint/analysis/MediaPipePoseEngine.kt`
- Create: `app/src/main/assets/pose_landmarker_lite.task`
- Test: `app/src/androidTest/java/com/sprint/analysis/MediaPipePoseEngineTest.kt`

- [ ] **Step 1: 固定模型与依赖**

下载官方 lite 模型：

```bash
curl --fail -L 'https://storage.googleapis.com/mediapipe-models/pose_landmarker/pose_landmarker_lite/float16/1/pose_landmarker_lite.task' -o app/src/main/assets/pose_landmarker_lite.task
sha256sum app/src/main/assets/pose_landmarker_lite.task > docs/validation/pose-model.sha256
```

Gradle 使用 `implementation("com.google.mediapipe:tasks-vision:0.10.32")`，构建后将实际解析版本与模型来源记录在 `docs/validation/dependencies.md`。参考：[Pose Landmarker Android 官方指南](https://ai.google.dev/edge/mediapipe/solutions/vision/pose_landmarker/android)。

- [ ] **Step 2: 写时间戳顺序测试**

```kotlin
@Test fun videoFramesRequireStrictlyIncreasingTimestamps() {
    val clock = VideoTimestampValidator()
    clock.accept(0)
    clock.accept(17)
    assertFailsWith<IllegalArgumentException> { clock.accept(17) }
}
```

- [ ] **Step 3: 定义解码和姿态接口**

```kotlin
data class VideoFrame(val index: Long, val timestampUs: Long, val bitmap: Bitmap) : Closeable {
    override fun close() { if (!bitmap.isRecycled) bitmap.recycle() }
}
interface VideoFrameDecoder : Closeable {
    fun next(): VideoFrame?
    val actualFrameRate: Double?
}
class VideoTimestampValidator(private var previousMs: Long = -1) {
    fun accept(timestampMs: Long) {
        require(timestampMs > previousMs) { "VIDEO timestamps must strictly increase" }
        previousMs = timestampMs
    }
}
data class PoseObservation(val trackHint: Int, val leftHip: Point?, val rightHip: Point?, val confidence: Float)
interface PoseEngine : Closeable { fun detect(frame: VideoFrame): List<PoseObservation> }
```

`CodecVideoFrameDecoder` 使用 `MediaExtractor` 选择视频轨、`MediaCodec` 解码到 `ImageReader`，按 `presentationTimeUs` 输出，不用 `getFrameAtTime` 猜测帧号。所有 `Image`、buffer 和 bitmap 在 `use` 块释放。

- [ ] **Step 4: 实现 MediaPipe 适配**

```kotlin
class MediaPipePoseEngine(context: Context) : PoseEngine {
    private val validator = VideoTimestampValidator()
    private val landmarker = PoseLandmarker.createFromOptions(context,
        PoseLandmarker.PoseLandmarkerOptions.builder()
            .setBaseOptions(BaseOptions.builder().setModelAssetPath("pose_landmarker_lite.task").build())
            .setRunningMode(RunningMode.VIDEO)
            .setNumPoses(4)
            .setMinPoseDetectionConfidence(0.5f)
            .setMinPosePresenceConfidence(0.5f)
            .build())

    override fun detect(frame: VideoFrame): List<PoseObservation> {
        val timestampMs = frame.timestampUs / 1000
        validator.accept(timestampMs)
        val result = landmarker.detectForVideo(BitmapImageBuilder(frame.bitmap).build(), timestampMs)
        return result.landmarks().mapIndexed { index, pose ->
            val left = pose[23]
            val right = pose[24]
            PoseObservation(index,
                Point(left.x(), left.y()).takeIf { left.visibility().orElse(0f) >= 0.5f },
                Point(right.x(), right.y()).takeIf { right.visibility().orElse(0f) >= 0.5f },
                minOf(left.visibility().orElse(0f), right.visibility().orElse(0f)))
        }
    }
    override fun close() = landmarker.close()
}
```

- [ ] **Step 5: 用真实样本验证无丢帧**

将 X100 录制样本复制为 `app/src/androidTest/assets/sprint_two_candidates.mp4`。运行：

Run: `./gradlew connectedDebugAndroidTest --tests '*MediaPipePoseEngineTest*'`
Expected: 每帧时间戳严格递增，解码帧数与 ffprobe `nb_read_frames` 一致，模型至少输出一个包含髋部的姿态；测试不预设未实测的分析耗时。

- [ ] **Step 6: Commit（仅用户要求时）**

```bash
git add app/src/main/java/com/sprint/analysis app/src/main/assets app/src/androidTest app/build.gradle.kts docs/validation
 git commit -m "feat: analyze decoded poses on device"
```

### Task 8: 完整分析管线与候选身份确认

**Files:**
- Create: `app/src/main/java/com/sprint/analysis/SprintAnalyzer.kt`
- Create: `app/src/main/java/com/sprint/analysis/TrackAssembler.kt`
- Test: `app/src/test/java/com/sprint/analysis/TrackAssemblerTest.kt`
- Test: `app/src/androidTest/java/com/sprint/analysis/SprintAnalyzerTest.kt`

- [ ] **Step 1: 写轨迹 ID 不切换测试**

```kotlin
@Test fun crossingTracksDoNotReuseActiveIds() {
    val assembler = TrackAssembler(maxGapFrames = 3)
    val first = assembler.update(0, listOf(observationBox(0.1f), observationBox(0.9f)))
    val second = assembler.update(1, listOf(observationBox(0.11f), observationBox(0.89f)))
    assertEquals(first.map { it.trackId }, second.map { it.trackId })
}
```

- [ ] **Step 2: 实现 TrackAssembler**

以归一化中心欧氏距离和框 IoU 的加权和做逐帧贪心匹配；已匹配检测不能复用，超过 3 帧的轨迹关闭。输出 `PoseSample`，双髋有效取均值，单髋有效使用该点并将 confidence 乘以 0.7，双髋缺失不输出样本。

- [ ] **Step 3: 实现 SprintAnalyzer**

```kotlin
data class AnalysisResult(
    val candidates: List<AttemptCandidate>,
    val allTrackCount: Int,
    val discardedReverseTrackIds: List<Long>,
    val actualFrameRate: Double?,
    val warnings: List<String>
)

class SprintAnalyzer(private val decoderFactory: () -> VideoFrameDecoder, private val pose: PoseEngine) {
    fun analyze(gates: GatePair, distanceM: Double): AnalysisResult {
        val decoder = decoderFactory()
        decoder.use { d ->
            val observations = mutableListOf<List<PoseObservation>>()
            while (true) {
                val frame = d.next() ?: break
                frame.use { observations += pose.detect(it) }
            }
            val samples = TrackAssembler().assemble(observations)
            val candidates = CandidateFinder(gates, distanceM).find(samples)
            val reverseIds = CandidateFinder(GatePair(gates.finish, gates.start), distanceM)
                .find(samples).map { it.trackId }
            return AnalysisResult(candidates, samples.map { it.trackId }.distinct().size, reverseIds,
                d.actualFrameRate, if (candidates.isEmpty()) listOf("未找到完整候选") else emptyList())
        }
    }
}
```

`TrackAssembler.assemble` 逐帧调用同一个 `update`，最后返回全部 `PoseSample`；其签名固定为 `fun assemble(frames: List<List<PoseObservation>>): List<PoseSample>`。反向轨迹使用交换起终点后的 `CandidateFinder` 识别，输出 `discardedReverseTrackIds`，不得写死计数。分析结果只有 1 个候选时可建议，多个候选必须全部交给 UI。

- [ ] **Step 4: 实机三场景验证**

```text
A：仅本人正向通过 → 1 个候选
B：反方向人员＋本人正向通过 → 1 个候选
C：另一同向跑者＋本人正向通过 → 2 个候选，均不自动更新 PB
```

Run: `./gradlew testDebugUnitTest connectedDebugAndroidTest --tests '*TrackAssemblerTest*' --tests '*SprintAnalyzerTest*'`
Expected: A/B/C 均符合，失败样本保留在 app-specific 诊断目录。

- [ ] **Step 5: Commit（仅用户要求时）**

```bash
git add app/src/main/java/com/sprint/analysis app/src/test app/src/androidTest
 git commit -m "feat: build track aware sprint analysis pipeline"
```

### Task 9: 场地标定、三级时间配置与录像 UI

**Files:**
- Create: `app/src/main/java/com/sprint/ui/theme/SprintTheme.kt`
- Create: `app/src/main/java/com/sprint/ui/setup/SiteSetupScreen.kt`
- Create: `app/src/main/java/com/sprint/ui/capture/CaptureScreen.kt`
- Create: `app/src/main/java/com/sprint/ui/SprintNavHost.kt`
- Test: `app/src/androidTest/java/com/sprint/ui/SiteSetupScreenTest.kt`

- [ ] **Step 1: 将视觉 Tokens 固化为 Compose Theme**

颜色必须直接采用 `docs/DESIGN-visual.md`：珊瑚主按钮、暖白信息页、深色相机工作区、鼠尾草起点、珊瑚终点、44dp 最小触控、表格数字 `FontFeatureSetting("tnum")`。不在组件内新增临时色值。

- [ ] **Step 2: 写可编辑字段 UI 测试**

```kotlin
@Test fun prepAndWindowAreEditableAtAllLevels() {
    composeRule.setContent { SiteSetupScreen(viewModel = fakeViewModel(), onDone = {}) }
    composeRule.onNodeWithTag("globalPrep").performTextReplacement("75")
    composeRule.onNodeWithTag("sitePrep").performTextReplacement("50")
    composeRule.onNodeWithTag("sessionPrep").performTextReplacement("90")
    assertEquals(90, fakeViewModel().sessionTiming.value.prepSeconds)
    assertEquals(50, fakeViewModel().siteTiming.value.prepSeconds)
}
```

- [ ] **Step 3: 实现标定交互**

`SiteSetupScreen` 包含：测试目标、助跑/分段/减速距离、镜头与帧率、可拖动二维门线、方向切换、参考构图、全局/场地/本次时间字段。门线用 `pointerInput` 记录拖动并保存归一化视频坐标；使用 `semantics { contentDescription = "起点门线，可拖动" }`，同时提供数值微调作为无障碍替代。

- [ ] **Step 4: 实现准备与录像页面**

`CaptureScreen` 显示实际倒计时、最后 10 秒语音提示、剩余窗口和手动停止。模板确认与录像页使用无页面滚动的固定单屏：拍摄区与底部唯一主按钮始终可见，协议、时间、镜头、方向和诊断事件放入可独立滚动的右侧悬浮抽屉。到达 0 时只开始录像，不触发成绩；人员轨迹事件只更新提示，不调用停止。用户离开页面时草稿和视频仍保留。

- [ ] **Step 5: 运行 UI 测试与人工走查**

Run: `./gradlew connectedDebugAndroidTest --tests '*SiteSetupScreenTest*'`
Expected: PASS；横屏门线不与系统导航重叠，所有触控目标至少 44dp，两个时长均可在三级编辑；模板确认和录像页无页面滚动条，开关抽屉前后拍摄区和唯一主按钮位置不变。

- [ ] **Step 6: Commit（仅用户要求时）**

```bash
git add app/src/main/java/com/sprint/ui app/src/androidTest/java/com/sprint/ui
 git commit -m "feat: add guided site setup and capture flow"
```

### Task 10: 候选、成绩与逐帧复核闭环

**Files:**
- Create: `app/src/main/java/com/sprint/ui/analysis/AnalysisScreen.kt`
- Create: `app/src/main/java/com/sprint/ui/result/ResultScreen.kt`
- Create: `app/src/main/java/com/sprint/ui/review/ReviewScreen.kt`
- Create: `app/src/main/java/com/sprint/ui/review/ReviewViewModel.kt`
- Test: `app/src/androidTest/java/com/sprint/ui/ReviewScreenTest.kt`

- [ ] **Step 1: 写多候选不更新 PB 测试**

```kotlin
@Test fun candidateSelectionIsRequiredBeforeConfirmation() {
    composeRule.setContent { AnalysisScreen(candidates = twoCandidates(), onSelected = { selected = it }) }
    composeRule.onNodeWithTag("confirmCandidate").assertIsNotEnabled()
    composeRule.onNodeWithTag("candidate-2").performClick()
    composeRule.onNodeWithTag("confirmCandidate").assertIsEnabled()
    assertEquals(0, repository.confirmedCount())
}
```

- [ ] **Step 2: 实现候选选择**

每个候选显示缩略图、起点时间、分段时间、速度和片段播放入口；反向轨迹只显示在“已排除”摘要。选择“都不是”进入人工选帧，不删除视频。

- [ ] **Step 3: 实现 ReviewViewModel**

```kotlin
class ReviewViewModel(private val distanceM: Double) : ViewModel() {
    var startUs by mutableStateOf<Long?>(null); private set
    var finishUs by mutableStateOf<Long?>(null); private set
    val result: SprintResult? get() = if (startUs != null && finishUs != null && finishUs!! > startUs!!)
        SprintResult.fromDistance(distanceM, startUs!!, finishUs!!) else null
    fun setStart(value: Long) { if (finishUs == null || value < finishUs!!) startUs = value }
    fun setFinish(value: Long) { if (startUs == null || value > startUs!!) finishUs = value }
}
```

- [ ] **Step 4: 实现逐帧复核**

使用解码帧时间轴、前后一帧、慢放、门线与髋部叠加。复核页采用固定单屏网格，视频、实时成绩、时间轴、逐帧按钮和确认操作同屏可见，页面自身无垂直滚动。修改后立即调用同一 `SprintResult.fromDistance`，避免 UI 另写速度公式。低置信度必须复核后才能正式保存；保存时写 `reviewed=true`。

- [ ] **Step 5: 验证保存与数据安全**

Run: `./gradlew connectedDebugAndroidTest --tests '*ReviewScreenTest*'`
Expected: 修改起点/终点即时更新时间速度；复核页无页面滚动条且视频与确认按钮同屏；多候选未确认、低置信度未复核均不更新 PB；旋转和进程恢复后视频仍存在。

- [ ] **Step 6: Commit（仅用户要求时）**

```bash
git add app/src/main/java/com/sprint/ui app/src/androidTest/java/com/sprint/ui
 git commit -m "feat: complete candidate review and score confirmation"
```

### Task 11: 历史、场地、设置与存储管理

**Files:**
- Create: `app/src/main/java/com/sprint/ui/history/HistoryScreen.kt`
- Modify: `app/src/main/java/com/sprint/ui/settings/SettingsScreen.kt`
- Test: `app/src/androidTest/java/com/sprint/ui/HistoryScreenTest.kt`

- [ ] **Step 1: 写协议隔离测试**

```kotlin
@Test fun runupChangeCreatesSeparateTrendAndPb() {
    val thirty = protocol(runUpCm = 3000)
    val forty = protocol(runUpCm = 4000)
    repository.confirm(record(thirty, speed = 8.0))
    repository.confirm(record(forty, speed = 8.4))
    assertEquals(8.0, repository.best(thirty)!!.speedMps, 0.0)
    assertEquals(1, repository.history(thirty).size)
}
```

- [ ] **Step 2: 实现历史与详情**

筛选维度固定为测试目标、助跑距离、分段距离；趋势仅查询同协议正式记录。详情展示视频、候选数、关键帧、时间戳、配置快照、镜头/帧率、置信度、人工复核和质量警告。

- [ ] **Step 3: 实现删除边界**

删除场地只删除模板；删除视频必须二次确认并保留一条“视频已删除”的元数据状态；批量清理只处理用户选中的正式视频，不自动删除未完成草稿的唯一副本。

- [ ] **Step 4: 验证并提交**

Run: `./gradlew connectedDebugAndroidTest --tests '*HistoryScreenTest*'`
Expected: 20/30/40 米助跑记录隔离，场地删除不影响历史，批量清理有明确范围。

```bash
git add app/src/main/java/com/sprint/ui app/src/androidTest/java/com/sprint/ui
 git commit -m "feat: add protocol aware history and storage controls"
```

### Task 12: 原型检查与完整端到端验证

**Files:**
- Create: `docs/validation/2026-12-28-x100-smoke-test.md`
- Create: `docs/validation/measurement-fixtures.md`
- Modify: `prototype/sprint-flow/Sprint Flow Demo.html`（仅修复检查发现的问题）

- [ ] **Step 1: 经用户同意后验证 HTML 原型**

运行浏览器截图、控制台错误检查和完整点击：模板确认→时间编辑→录像干扰→候选选择→修改终点帧→保存→历史更新。Expected: `pageerror = 0`，关键帧修改同步改变成绩，保存后出现新历史记录。用户自行反馈的问题也记录到同一检查清单。

- [ ] **Step 2: 构建并运行全部自动测试**

Run:

```bash
./gradlew clean testDebugUnitTest assembleDebug
./gradlew connectedDebugAndroidTest
```

Expected: `BUILD SUCCESSFUL`，单元、仪器和 Compose 测试均 0 failures；APK 位于 `app/build/outputs/apk/debug/app-debug.apk`。

- [ ] **Step 3: X100 完整人工场景**

```text
首次创建最高速度场地：30 m 助跑、5 m 分段、20 m 减速余量
全局/场地/本次时间分别设为不同值并验证覆盖顺序
倒计时期间走到助跑起点，录像后等待跑道安全
反向行人经过、同向慢跑者经过、本人冲刺
出现两个同向快速候选，选择本人
修改终点一帧并确认成绩重算
保存并检查同协议历史/PB
杀进程重开，检查视频、草稿和正式记录
```

Expected: 所有步骤符合产品规格；实际配置、分析耗时、掉帧和失败样本写入 smoke-test 文档。

- [ ] **Step 4: 测量精度验证**

至少使用计时灯同步采集 5 米和 10 米、不同速度、1×/0.6×、可用帧率和光照条件。每次保留人工标注帧与自动帧。报告起终点帧误差、时间偏差、速度偏差、95% 一致性界限、自动失败率和人工修正率。没有计时灯时只报告“自动与人工选帧一致性”，不宣称绝对精度。

- [ ] **Step 5: 清理交付目录并提交**

删除测试运行产生的临时日志、崩溃转储和无用构建输出；保留明确需要的 `docs/validation` 证据。`git status` 只显示计划内文件。

```bash
git add app docs prototype
 git commit -m "test: validate Sprint measurement flow on vivo X100"
```

### Task 13: 最终规格自审与交付

**Files:**
- Modify: `docs/validation/2026-12-28-x100-smoke-test.md`

- [ ] **Step 1: 对照规格逐项勾选**

确认普通/最高速度协议、可编辑三级时间、正反干扰、多候选、双髋/单髋置信度、逐帧复核、同协议 PB、草稿恢复、场地删除边界和无远程后端均有实现与验证证据。

- [ ] **Step 2: 记录未验证限制**

分别列出 Camera2 未开放模式、模型吞吐量、超广角高速能力、遮挡场景和绝对测速精度。已失败或未执行的项目保持未完成，不用理论帧率替代实测。

- [ ] **Step 3: 最终交付**

交付 APK、源代码、测试输出摘要、X100 能力清单、样本验证记录和已知限制。原型与生产 App 的模拟/真实数据边界必须清晰。
