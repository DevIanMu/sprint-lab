# SprintLab 任务导向 UI 重排 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 在不改变测量、门线、PB 和拍摄行为的前提下，重排首页、记录和场地页的信息层级，并统一成绩文案与数字展示。

**Architecture:** 保留现有单模块 Compose 结构。首页继续使用 `SprintNavHost` 的路由与 Repository 查询，记录页复用 `HistoryQueryService` 的正式成绩与趋势数据，场地页复用 `SettingsRepository` 的模板操作。共享组件只增加最小数字展示能力；无新依赖、无 schema 变化。

**Tech Stack:** Kotlin、Jetpack Compose、Material3、Room、DataStore、JUnit4、AndroidX Test、Compose UI Test。

---

## 执行规则

- 设计规格：`docs/superpowers/specs/2026-12-29-task-focused-ui-design.md`。
- 主 agent 负责文档、测试文件预拆分、集成、构建、真机验证和状态更新。
- 三个实现子任务使用 `kimi-code/k3.2-flash`，按文件边界并行；子任务不得运行 Gradle、安装 APK 或执行 Git 写操作。
- 子任务先更新/新增能表达目标行为的测试，再写最小实现；主 agent 统一运行测试。不得把未运行写成通过。
- 最终规格符合性与代码质量审查使用 `kimi-code/k3.1-pro`。
- 不执行 `git commit`、`git push`、`git reset`、`git rebase`。

### Task 1：预拆分场地测试（主 agent）

**Files:**
- Modify: `app/src/androidTest/java/com/sprint/ui/HistoryScreenTest.kt`
- Create: `app/src/androidTest/java/com/sprint/ui/SiteLibraryScreenTest.kt`

- [ ] 将 `sitesShowLastUsedAndConfirmCopyAndDelete` 及其专用 imports 移到 `SiteLibraryScreenTest.kt`。
- [ ] 保持测试内容与原断言一致，确保 Task 3 和 Task 4 不共享测试文件。

### Task 2：首页与共享数字组件（K3.2 Flash）

**Files:**
- Modify: `app/src/main/java/com/sprint/ui/SprintNavHost.kt`
- Modify: `app/src/main/java/com/sprint/ui/components/SprintCommonComponents.kt`
- Create: `app/src/androidTest/java/com/sprint/ui/HomeScreenTest.kt`
- Create only when needed: `app/src/test/java/com/sprint/ui/components/MeasurementFormattingTest.kt`

- [ ] 先写首页空态、已有场地、PB 状态、开始/更换场地行为的 Compose 测试，以及共享数字格式测试。
- [ ] 将首页改为单标题“测速”和设置入口；移除首页诊断、双标题、Camera2 枚举、长期协议说明、编辑/新建按钮和整排场地切换按钮。
- [ ] 场地卡保留场地名、分段、助跑/减速、方向、帧率摘要，主 CTA 位于 PB 之前。
- [ ] PB 按加载/失败/空/有效四种状态展示；有效 PB 显示速度、两位小数耗时、人工已确认和友好日期。
- [ ] “更换场地”使用 `homeChangeSiteButton` 进入场地 Tab；无场地空态继续 `homePrimaryCta` 创建标定。
- [ ] 在共享组件中实现最小的大数字+单位同行展示与紧凑格式，供首页和记录页复用。
- [ ] 清理 HomeScreen 不再使用的参数和调用，保留稳定 testTag。
- [ ] 自审空态、错误态、长文本、单位换行和路由，报告修改文件及未运行测试。

### Task 3：记录页重排（K3.2 Flash）

**Files:**
- Modify: `app/src/main/java/com/sprint/ui/history/HistoryScreen.kt`
- Modify when needed: `app/src/main/java/com/sprint/ui/history/HistoryModels.kt`
- Modify: `app/src/test/java/com/sprint/ui/history/HistoryFeatureTest.kt`
- Modify: `app/src/androidTest/java/com/sprint/ui/HistoryScreenTest.kt`

- [ ] 先更新测试：列表在趋势前、筛选默认折叠、人工已确认、1/2/3 条趋势阈值、加载/失败/空态、列表两位小数、详情原始 PTS。
- [ ] 将页面顺序改为标题与筛选入口 → 协议/记录数 → 历史列表 → 趋势。
- [ ] 筛选通过 `historyFilterToggle` 展开，激活条件有摘要；复用原筛选和清除逻辑。
- [ ] 记录卡以速度为主，辅以耗时、场地、友好日期、PB 和人工确认；人工确认且有警告时使用规格指定文案。
- [ ] 默认 SPEED，移除时间/速度切换 UI，保留底层 TIME 计算。
- [ ] 有效点少于 3 个时用 `historyTrendNotice` 显示剩余条数；达到 3 个才绘制图。错误状态优先于阈值提示。
- [ ] 复用 Task 2 的共享数字组件/格式，不重复制造第二套格式。
- [ ] 自审语义合并、滚动点击、错误态和原始证据详情，报告修改文件及未运行测试。

### Task 4：场地卡动作收敛（K3.2 Flash）

**Files:**
- Modify: `app/src/main/java/com/sprint/ui/setup/SiteLibraryScreen.kt`
- Modify: `app/src/androidTest/java/com/sprint/ui/SiteLibraryScreenTest.kt`

- [ ] 先更新测试：标题包含分段距离、“使用”路由、更多菜单中的编辑/复制/删除、删除确认和空态。
- [ ] 标题按“场地名 · 分段距离”展示，不写回模板名称。
- [ ] 每张卡保留次级样式“使用”，沿用 `siteReuse_<id>`；`⋯` 使用 `siteMore_<id>` 展开管理菜单。
- [ ] 菜单项沿用 `siteEdit_<id>`、`siteCopy_<id>`、`siteDelete_<id>`；删除确认逻辑保持原义。
- [ ] 顶部说明改为“修改或删除模板，不影响已保存的历史成绩”。
- [ ] 协议参数使用紧凑数字单位格式；页面只保留“新建场地模板”一个珊瑚色主 CTA。
- [ ] 自审菜单关闭、滚动、长场地名、同名不同协议和 testTag，报告修改文件及未运行测试。

### Task 5：集成与两阶段审查（主 agent + K3.1 Pro）

- [ ] 主 agent 审查全部 diff 和文件边界，解决共享格式、测试 fixture、imports 与路由集成问题。
- [ ] K3.1 Pro 做规格符合性审查：逐条覆盖设计规格，检查遗漏与额外行为。
- [ ] 修复规格问题后，K3.1 Pro 做代码质量审查：Compose 状态、语义树、滚动、日期/数字、本地化、死参数、注释同步、最小实现。
- [ ] 所有 Critical/Important 问题修复并复审；Minor 项记录，不隐瞒。

### Task 6：统一构建和 JVM 验证（主 agent）

- [ ] 设置项目规定 JAVA_HOME、ANDROID_HOME、ADB 环境。
- [ ] 执行 `./gradlew.bat clean testDebugUnitTest assembleDebug assembleDebugAndroidTest --console=plain > build/task-focused-ui-build.log 2>&1` 并检查退出码，禁止用管道尾部命令掩盖失败。
- [ ] 解析 `app/build/test-results/testDebugUnitTest/*.xml` 的 tests/failures/errors/skipped。
- [ ] 检查合并 Manifest/APK 无 `INTERNET` 和 `ACCESS_NETWORK_STATE`，模型 SHA-256 保持 `59929e1d1ee95287735ddd833b19cf4ac46d29bc7afddbbf6753c459690d574a`。

### Task 7：真机验证（主 agent）

- [ ] `adb devices -l` 确认设备与序列号，先完成环境检查。
- [ ] 按 vivo SOP 亮屏、`stayon true`、dismiss keyguard，一次 `install -r` 安装主 APK 和测试 APK，绝不卸载主包、绝不走 UTP。
- [ ] 直接 `am instrument -w -r` 运行全部测试，按每个方法状态码统计通过/失败/跳过；失败时退出码也可能为 0。
- [ ] 走查首页、记录、场地和相邻的模板确认/拍摄页，验证路由、方向、滚动、单位、菜单、筛选与趋势阈值。
- [ ] 截图与原始 instrument 输出保存到 `docs/validation/evidence-2026-12-29-task-focused-ui/`。
- [ ] 测试结束执行 `svc power stayon false`，停止 App 并清理本轮临时文件；保留证据。

### Task 8：文档收尾（主 agent）

- [ ] 更新 `docs/DESIGN-visual.md` 的首页、历史、场地组件规范，使其与最终实现一致。
- [ ] 更新 `docs/PROJECT_STATUS.md` 的当前阶段、APK/哈希、测试数字和未验证项；不写死到 `AGENTS.md`。
- [ ] 新增本轮验证报告，链接真机证据；真实样本、60fps、户外精度等旧未解决项保持原状。
- [ ] `git status --short` 检查构建产生的不必要文件，保留用户文件，清理仅由本轮创建且无需交付的临时文件。
- [ ] 最终汇报修改、实测证据、跳过项和未验证项；不执行 Git 提交或推送。
