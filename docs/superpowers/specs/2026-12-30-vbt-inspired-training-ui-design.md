# SprintLab 借鉴 VBT 的训练感与卡片极简设计（含默认 120fps 与帧率双勾修复）

日期：2026-12-30
状态：已确认，进入实施（先落本文档与 `DESIGN-visual.md`，再开发；本次本地自测，真机验证次日执行）
范围：首页（`HomeScreen`）、场地模板库（`SiteLibraryScreen`）、历史与趋势页（`HistoryScreen`）、场地设置/确认页帧率选择（`FpsSelector`）与默认拍摄帧率；不含数据库 schema、录像会话与测量核心改动

## 1. 背景与目标

用户提供了 VBT（杠铃/跳跃速度力量训练）App 的 4 张截图（洞察趋势详情、总体趋势、动作历史占比、训练主页），认为其 UI 和交互比 SprintLab 更简洁明了、重点突出、更像一个训练 App。经对照 `HomeScreen`、`HistoryScreen`、`SiteLibraryScreen` 代码与既有设计规范评估，VBT 的优势核心是：**单一强调色、大数字层级、每屏只回答一个问题、把数据翻译成状态结论、主行动按钮固定在拇指热区**。

同时用户在评审中提出三条硬要求：

1. 本期只做核心改造（不做占比分布条、不做底部导航图标化改造），并且卡片信息进一步做减法：协议/场地卡只看「场地名称 + 分段长度」就能识别场景；逐次记录卡核心只有速度，其次是分段时长、测试时间，人工确认/置信度/警告等标签全部放详情。
2. 方案先落到设计文档再开始执行；本次先开发并在本地自测，次日接手机再做真机测试。
3. 补充两个需求：
   - 若「默认 60fps 实际录 30fps」无法解决，则默认改为 120fps；
   - 修复场地模板设置里选中一个帧率出现两个 `✓` 的 UI bug。

本方案与 `2026-12-29-task-focused-ui-design.md` 的关系：上一份方案解决了「首页/记录/场地按任务排布、去掉底层参数墙」的第一阶段问题，让场地卡展示了完整协议参数、记录卡展示人工确认与警告；本轮根据真实使用反馈进一步收敛卡片信息密度，并引入协议维度趋势洞察与固定底部主行动区。两处规则冲突时以本文档和同步更新后的 `DESIGN-visual.md` 为准。

## 2. 学什么、不学什么

### 2.1 采纳的 VBT 做法

- **图 4 训练主页**：上次表现前置、近期状态可见、底部拇指区固定主行动按钮。
- **图 1 洞察**：顶部一级维度横滑 Tab（对应 VBT 的 SJ/CMJ/POGO，映射到 SprintLab 的同协议 `ProtocolKey`）+ 周期胶囊（近 7 天/近 30 天/近 90 天/全部）+ 「当前状态」结论卡（本期均值对比上一等长周期均值，给出一句克制的下一步关注）+ 只画一条主线并直接标数值的趋势大图 + 「逐次 / 按天均值」切换与「MM-dd · 基于 N 次测试的平均值」明细卡。
- **视觉层级而非配色**：选中态胶囊采用低饱和浅蜜桃底（`TintPeach`）+ 品牌珊瑚细描边（`Primary`）+ 深珊瑚字（`PrimaryCompact`），替代多处混杂的薄荷绿胶囊选中样式。

### 2.2 明确不照搬的做法

- **不把信息页改成全局深色**：保留 `DESIGN-visual.md` 的「暖白信息页 + 深色拍摄/复核工作区」原则（户外强光可读性与视觉一致性）。
- **不做周历打卡条**：短跑测速非每日高频行为，空日期格子多、信息密度低；用「周期概览/结论」替代。
- **不写营销催促文案、不做生成海报**：如「今天还没训练，抓紧动起来」违反规范「不使用营销式 Coach's Note 文案」；状态提示只用事实数据。
- **不套负荷 kg / 功率 W / LVP 档案**：SprintLab 无外部杠铃负重数据，核心指标仍是分段速度（m/s）、分段时长（s）与同协议 PB。
- **本期不做**图 3 的训练占比堆叠条和底部导航图标+短指示条改造（保留后续可选扩展空间）。

## 3. 信息架构与线框

### 3.1 首页 `HomeScreen`

```text
测速                                                       [设置]

┌──────────────────────────────────────────────────────────────┐
│ 极限速度 · 10m 分段                                  [更换]   │
└──────────────────────────────────────────────────────────────┘

┌──────────────────────────────────────────────────────────────┐
│ 同条件最佳                                                    │
│ 8.92 m/s                                                      │
│ 耗时 1.12s · 12月30日 15:20                                   │
│                                                               │
│ 上次测试：8.75 m/s · 耗时 1.14s · 12月30日 14:05               │
│ （或：距最佳 +0.05 m/s；查询异常时显示「PB/记录暂不可比较」）    │
└──────────────────────────────────────────────────────────────┘
  ↑ 内容区可滚动；以下区域固定在底部 Tab 栏上方，不随内容滚动
┌──────────────────────────────────────────────────────────────┐
│ [        开始测试（唯一珊瑚主按钮）        ]                    │
│ [        导入视频（次级描边/灰底按钮）     ]                    │
│ （导入状态提示 homeImportStatus 如有则显示于此）               │
├──────────────────────────────────────────────────────────────┤
│   测速            记录            场地                        │
└──────────────────────────────────────────────────────────────┘
```

规则：

- 当前场地卡只含「场地名 · Xm 分段」与「更换」（`homeChangeSiteButton`）；助跑、减速、fps、方向参数从首页卡片移除（在场地页折叠详情和标定抽屉可见）。
- 「同条件最佳」PB 区保留 `homePbSummary` / `homePbDetails`（`homePbDetails` 只含耗时与友好日期，不再拼「人工已确认」），并保留读取中、查询异常「PB 查询异常，暂不可比较」、无 PB 空态三种非成功状态。
- 「上次测试」摘要行（`homeLatestSummary`）展示同协议最近一次 `CONFIRMED` 成绩的速度、耗时与日期，或相对 PB 差值；查询异常显式提示不可比较，不伪装成无记录。
- 无场地模板空态保持原提示文案与「创建场地并标定」主按钮（固定在底部行动区），「导入视频」仍可用；此态不渲染 `homePbSummary` 与 `homeChangeSiteButton`。
- 保留 tag：`homeTitle`、`homeSettingsButton`、`homePrimaryCta`、`homeImportVideoButton`、`homeImportStatus`、`homePbSummary`、`homePbDetails`、`homeChangeSiteButton`，新增 `homeLatestSummary`。

### 3.2 场地模板库卡片 `SiteLibraryScreen`

收起态（默认）：

```text
┌──────────────────────────────────────────────────────────────┐
│ 极限速度 · 10m 分段                         [详情]           │
│ [        使用        ]   [⋯]                                 │
└──────────────────────────────────────────────────────────────┘
```

展开态（点 `siteDetailsToggle_<id>` 切换）：

```text
┌──────────────────────────────────────────────────────────────┐
│ 极限速度 · 10m 分段                         [收起]           │
│ 最高速度分段 · 助跑30m · 分段10m · 减速20m                    │
│ 120fps · 准备60s · 窗口60s · 左→右                            │
│ [默认场地]（仅当为当前默认模板时）                            │
│ 最近使用：今天 15:20（siteLastUsed_<id>）                     │
│ [        使用        ]   [⋯]                                 │
└──────────────────────────────────────────────────────────────┘
```

规则：

- 标题文案保持 `${template.name} · ${formatTimingNumber(template.distanceMeters)}m`（纯函数 `siteCardTitle`），详情参数行抽为纯函数 `siteDetailLines(template)` 供展开区使用，JVM 单测验证标题不含「助跑 / 减速 / fps」。
- 折叠区 tag `siteDetails_<id>`，仅在展开时组合；展开按钮 tag `siteDetailsToggle_<id>`。
- **不给卡片根容器加 `.clickable`**，避免 Compose 把子按钮合并进卡片语义节点导致 `siteMore_` / `siteReuse_` 交互异常。
- `siteReuse_<id>`、`siteMore_<id>`（contentDescription 仍为 `${name}更多操作`）、菜单项 `siteEdit_`/`siteCopy_`/`siteDelete_`、删除二次确认弹窗及「新建场地模板」主 CTA 全部保持不变。

### 3.3 历史与趋势页 `HistoryScreen`

```text
记录                                              [筛选]
全部协议 / 当前筛选摘要（historyFilterSummary）· 共 N 条已确认记录
（筛选展开区保持原有目标/助跑/分段筛选能力）

[10m·助跑30m]  [5m·助跑30m]  [10m·助跑40m]   ← 协议横滑 Tab（对应 ProtocolKey）
[近7天] [近30天] [近90天] [全部]              ← 周期胶囊（默认近30天，自动回退规则见下）

┌──────────────────────────────────────────────────────────────┐
│ 当前状态（结论卡 historyInsightCard）                         │
│ 表现上升 +2.3%                                                │
│ 近30天均值 8.85 m/s · 前30天均值 8.65 m/s                     │
│ 下一步：在下一次同协议测试中确认这种变化是否延续。              │
└──────────────────────────────────────────────────────────────┘

同协议趋势
当前比较协议：最高速度 · 助跑 30m · 分段 10m（historyTrendProtocolLabel）
┌──────────────────────────────────────────────────────────────┐
│ 单位：m/s                                          单位标签    │
│        8.65 ──────────────── 最佳/参考虚线                     │
│     ● 8.62 ──────────────● 8.90 ────● 8.95（首尾/最高点标值）  │
│ 12-01                                          12-28         │
└──────────────────────────────────────────────────────────────┘
本周期 N 条 · 均值 8.85 m/s · 最佳 8.95 m/s（historyTrendSummary）

明细   [逐次] [按天均值]      ← historyViewByRecords / historyViewByDay

逐次模式（每张卡只有时间、分段时长、速度，无徽标无缩略图无警告行）：
┌──────────────────────────────────────────────────────────────┐
│ 12月30日 15:20                         8.92 m/s  ›           │
│ 分段 1.12 s                                                    │
└──────────────────────────────────────────────────────────────┘

按天均值模式：
┌──────────────────────────────────────────────────────────────┐
│ 12-30                                  8.85 m/s  ›           │
│ 基于 3 次测试的平均值                                         │
└──────────────────────────────────────────────────────────────┘
（点击某天卡片内联展开该天逐次极简行，每行仍可点进详情）
```

规则细节：

- **协议 Tab 与筛选/趋势联动**：Tab 列表来自当前可用协议（`result.protocols` 或 `HistoryLogic.protocols`）；标签精简为 `${分段}m · 助跑${助跑}m`（目标不同时加目标前缀区分，如「启动 10m · 助跑30m」与「极速 10m · 助跑30m」）。选中 Tab 时 `onFilterChange(HistoryFilter(protocol = p))`（利用 `HistoryLogic.filter` 已有的 `protocol` 优先语义，同时清空单维 target/runUp/distance）并同步 `onTrendProtocolChange(p)`；当外部筛选使 `filter.protocol` 不匹配当前趋势协议时由 `resolveTrendProtocol` 收敛。`historyTrendProtocolLabel` 继续显示完整「目标 · 助跑 Xm · 分段 Ym」文本。
- **周期过滤范围**：周期胶囊同时作用于趋势图展示点、结论卡统计与下方明细列表（`filterByPeriod(records, periodDays, now)` 纯函数，`periodDays = null` 为全部）。
- **默认近 30 天自动回退**：首次加载或切换筛选后，若 `periodDays` 为默认 30 且未由用户手动改过周期，而近 30 天无记录、更早记录非空，则自动回退到 `periodDays = null`（全部）胶囊高亮并如实显示；一旦用户手动点过周期胶囊则尊重用户选择不再自动改。
- **结论卡 `evaluatePeriodInsight`**：
  - 周期模式（`periodDays` 为 7/30/90）：当前窗口 `[now - periodDays*DAY, now]`（含端点，上限取 `now`），上一窗口 `[now - 2*periodDays*DAY, now - periodDays*DAY)`（右开区间，保证窗口边界点不重复计数）。样本门槛：过滤后趋势有效点总数 ≥ `HistoryLogic.MIN_TREND_POINTS`（3）且当前窗口点数 ≥2、上一窗口点数 ≥2；不满足时返回 `INSUFFICIENT`，标题「样本不足」，正文如实写「本期 X 次 / 上期 Y 次，暂不判断趋势」（不硬判涨跌）。满足门槛时：速度均值相对差 `deltaPct = (curAvg - prevAvg) / prevAvg * 100`，`|deltaPct| < 0.5%` 为 `FLAT`（「基本持平」），`>= +0.5%` 为 `UP`（「表现上升」），`<= -0.5%` 为 `DOWN`（「有所回落」）；同时展示 m/s 差值与两窗口均值。
  - 全部模式（`periodDays == null`）：返回 `OVERVIEW_ONLY`，标题「全部记录概览」，展示累计次数、均值速度与最佳速度，不做前后周期涨跌判断；点数 < 1 时显示「暂无可比较记录」。
  - 趋势查询失败时结论卡位置显式显示「查询异常，趋势暂不可比较（不等于无记录）」并沿用 `historyTrendError`。
- **PB 不可比较整体提示**：若 `result.pbByProtocol` 中存在 `failed == true`（或当前协议 PB 查询失败），在趋势卡上方/内部显示整行橙色提示（tag `historyPbUnavailable`）：「PB 查询异常，暂不可比较（不等于无记录）」，替代原先贴在每张卡上的 `PB 不可比较` 徽标。PB 徽标本身不在列表卡显示（PB 可在详情与首页查看）。
- **逐次卡极简展示模型**（`HistoryRowDisplay`）：
  - 纯数据类只含 4 个字符串字段：`timeText`（`formatFriendlyDateTime(createdAtEpochMs)`，tag `historyMeta_<id>`）、`secondsText`（形如 `分段 1.25 s`，`segmentSeconds` 为 null 时 `分段 —` 或 `耗时不可用`，tag `historyDuration_<id>`）、`speedValue`（`%.2f`，无效时 `—`，tag `historySpeed_<id>` 数值部分）、`speedUnit = "m/s"`。类型层面不含 `reviewed / PB / warnings / confidence / thumbnail / protocol` 字段。
  - 卡片根节点保留 `historyRow_<id>` 与 `.clickable(onOpenDetail)`，右侧加 `›` 提示可进入；卡片内部不再组合 `historyThumb_`、`historyProtocol_`、`historyPb_`、`historyReviewed_`、`historyVideoDeleted_`、`historyWarning_`、`historyNoWarning_`。
  - 详情页 `HistoryDetailScreen` 已核实包含「人工已确认」状态（约 545 行）、「识别置信度」（606 行）、「质量警告」（612 行）、PB 与原始 PTS 证据，承接所有移出字段，无需改详情页结构（仅核对展示完整）。
- **按天均值**（`dailyAverages`）：只在同一 `ProtocolKey` 内聚合（函数内部以 `HistoryLogic.protocolOf(record)` 分组防御跨协议混入，仅取当前选中协议组）；按本地时区日期分组、日期倒序，计算 `avgSpeedMps`（仅统计 `speedMps` 有限且 >0 的记录）与 `count`（有效速度次数）与 `bestSpeedMps`；卡片 tag `historyDailyRow_<dayKey>`（`dayKey = yyyy-MM-dd`）。PB 查询与 `CONFIRMED` 最优规则完全不受日均值影响。

## 4. 新增需求：默认 120fps 与双勾修复

### 4.1 为什么 60fps 归「无法解决」分支

依据项目已沉淀的真机验证档案（`docs/PROJECT_STATUS.md` §3.6 B4、`docs/validation/2026-12-29-fix-verification.md` §4 与 §4.5）：

- X100 后置主摄（`id=0`）普通 Camera2 会话被 MTK HAL 锁在 33.35ms 传感器帧间隔（`SENSOR_FRAME_DURATION=33350000ns`），MP4 `stts` 实测均为 30.00fps。
- 已排除并实测无效的 App 侧手段：① 仅请求层 `CONTROL_AE_TARGET_FPS_RANGE=[60,60]`；② preview 模板改 `TEMPLATE_RECORD` + `SessionConfiguration` + `STREAM_USE_CASE_VIDEO_RECORD`；③ 会话参数 `setSessionParameters` 传 AE `[60,60]`（不仅无效还会录出全黑帧，规范严禁再用）。
- 受限高速会话 120fps 已真机实测可行：录制阶段 `measuredFps=120.08`、`sensorFrameDurationNs=8337500`，MP4 3495 帧、`~120.09fps`（实时时间戳非慢放），预览正常明亮。

因此按用户指示执行「默认到 120fps」：

- 在 `data/SiteTemplate.kt` 定义 `const val DEFAULT_CAPTURE_FPS = 120`；`SiteTemplate.fps` 默认值改为 `DEFAULT_CAPTURE_FPS`。
- `SiteSetupViewModel` 的 `initialRequestedFps` 默认值改为 `initialTemplate?.fps ?: DEFAULT_CAPTURE_FPS`（Setup 路由与 Confirm 路由未显式传该参数，自动生效；导入视频路由显式按视频自身 fps 传入，保持原行为）。
- `FpsSelector` 可选项仍为 `30 / 60 / 120`（不剥夺用户选择权），仅改默认选中项。
- 显式传入 `fps=60` 的已存模板保持其保存值（不静默篡改数据库）；但在 `FpsSelector` 选中 60 时下方显示提示（tag `fpsSixtyHalHint`）：「实测本机 60fps 普通档录像实际为 30fps（HAL 限制），建议选 120 高速档」。
- 不支持 120fps 的镜头（前置、超广角未声明高速）继续走 `resolveCaptureConfig` 既有显式降级并显示 `fpsDegradedBadge` 与降级原因文案，不伪造支持 120。

已知代价（如实告知用户并记入验证预期）：

- 120fps 录像单帧时间分辨率更高（8.34ms vs 33.35ms），但 30s 窗口约产生 3500 帧；全量 MediaPipe 姿态分析按既有速度估算需数分钟量级。
- 120fps 长片的跨段随机 seek 在复核页存在已测长尾（`PROJECT_STATUS` §3.5）；次日真机验收优先验证「短窗口 120fps 拍摄 + MP4 真实帧率解析 + 预览与 UI 交互」，全量长片自动分析单独安排，不混为一谈。

### 4.2 双 `✓` 根因与修复

- 根因：`SiteSetupScreen.kt` 私有 `FpsSelector` 给 `SprintChoiceTile` 传 `text = if (requestedFps == fps) "✓ $fps" else "$fps"`；而 `SprintChoiceTile`（`SprintCommonComponents.kt:148-150`）在 `selected == true` 时已经在文字前渲染独立的 `Text("✓")`。最终选中项同时出现组件画的 `✓` 和文本里的 `✓`，显示两个勾。
- 影响范围：`setupFps`（标定抽屉）与 `confirmFps`（确认页抽屉）两处共用 `FpsSelector`，一并修复。已全局 Grep `SprintChoiceTile`，无其他调用方在文本里手拼 `✓`。
- 修复：`FpsSelector` 中改为 `text = "$fps"`，`selected` 逻辑不变。在 `FpsSelector` 外层改为 `Column` 以便在选中 60 时挂 `fpsSixtyHalHint` 提示文本。
- 回归断言：选中 `setupFps60` 的合并语义节点 `SemanticsProperties.Text` 列表修复前为 `["✓", "✓ 60"]`，修复后应为 `["✓", "60"]`（包含 `"60"`，且没有任何元素包含 `"✓"` 字符）。

## 5. 测试迁移与本地/真机验证边界

### 5.1 JVM 单测（今晚本地执行）

- 新建 `app/src/test/java/com/sprint/ui/history/HistoryInsightsTest.kt`：窗口边界归属（上期右开区间、本期含端点）、UP/FLAT/DOWN 阈值（0.5% 边界）、样本不足各组合（总点 <3、本期 <2、上期 <2）、全部模式概览不判涨跌、周期过滤 `filterByPeriod`、按天聚合次数/均值/最佳与跨协议防御、逐次展示模型字段（时长缺失回退、速度无效回退）、PB 差值文案。
- 场地标题/详情纯函数单测：标题只含名称与分段长度，不含「助跑 / 减速 / fps」；详情行包含完整参数。
- 默认帧率单测：`SiteTemplate().fps == 120`；`SiteSetupViewModel().uiState.value.requestedFps == 120`；显式 `SiteTemplate(fps = 60)` 的 ViewModel 保持 60。
- 更新受默认值变化影响的既有 JVM 测试（若有断言默认 60fps 的用例，先 Grep 再按语义调整，不盲改数值测试）。

### 5.2 androidTest Compose 测试（今晚只改代码并编译，明天上机跑）

- `HomeScreenTest`：首页卡片不再出现助跑/减速/120fps/右→左参数文本（断言 `assertDoesNotExist()`），PB 区不含「人工已确认」；主 CTA 固定在底部导航上方且可点击；PB 测试原 `ctaTop < pbTop < changeSiteTop` 顺序断言改为验证 PB 区在上、固定底栏主 CTA 在下且不与 `navTab_home` 重叠。
- `HistoryScreenTest`：列表卡断言 `historySpeed_`/`historyDuration_`/`historyMeta_` 存在，`historyPb_`/`historyReviewed_`/`historyWarning_`/`historyNoWarning_`/`historyThumb_`/`historyProtocol_` 不存在；「助跑 30m」「分段 10m」改在 `historyTrendProtocolLabel` / 协议 Tab 断言；PB 不可比较改断言 `historyPbUnavailable`；新增协议 Tab 切换联动、周期切换、样本不足结论卡、按天均值切换展开、卡片不含「人工已确认」文本的用例。注意 `SprintCardSurface` 根 `.clickable` 会合并子 Text 语义：列表卡根带 `historyRow_<id>`，子文本 tag 查找在必要时传 `useUnmergedTree = true`（现有 `HistoryRowCard` 根也是 clickable，原测试混用两种写法，统一核对后调整）。
- `SiteLibraryScreenTest`：默认收起时 `siteLastUsed_<id>` 不存在、卡片不含「助跑」「fps」；点击 `siteDetailsToggle_<id>` 后 `siteLastUsed_<id>` 与参数可见；原有 `siteReuse_`/`siteMore_`/删除二次确认流程不变。
- `SiteSetupScreenTest`：新增 `setupFps60`/`setupFps120` 单勾语义断言与 `fpsSixtyHalHint` 出现/消失断言（抽屉字段先开 `drawerToggle`）。

### 5.3 诚实状态分层

- 今晚交付只声称：设计文档已先行落地、本地 JVM 单测通过（给 XML 统计数）、`assembleDebug` 与 `assembleDebugAndroidTest` 编译通过、合并 Manifest 无 `INTERNET`/`ACCESS_NETWORK_STATE`。
- androidTest Compose 用例一律标为「已更新并编译通过，未在真机执行」；60/120fps 新默认的实际录像帧率标为「待明天真机录 MP4 解析验证」。

## 6. 明日真机验收清单（次日接手机后执行）

1. `adb devices -l` 确认设备序列号（历史 X100 为 `10ADBX01L30024E`，以实测为准）；`svc power stayon true` + `wm dismiss-keyguard`。
2. 一次性 `adb install -r` 覆盖安装主 APK 与测试 APK（绝不 `uninstall`、不用 UTP、避免短时频繁重装触发 vivo 超级守护）。
3. 直接运行 `am instrument -w -r com.sprint.test/androidx.test.runner.AndroidJUnitRunner`（按类跑本轮改动的 4 个测试类 + 详情页/相机相关回归，再按需全量），按 `INSTRUMENTATION_STATUS_CODE` 统计通过/失败/跳过；结束后 `svc power stayon false`。
4. 人工 UI 检查：
   - 首页卡片只显示场地名+分段、PB/上次测试与底部固定开始测试/导入视频；开始测试进入流程正常。
   - 历史页协议 Tab、周期胶囊、结论卡、趋势图、按天均值展开可用；列表卡干净无标签，进详情可看到人工确认、置信度与质量警告。
   - 场地页模板卡收起只显示名称与分段，点详情展开参数正常；`⋯` 菜单与使用按钮无合并点击问题。
   - Setup 抽屉选中 30/60/120 各自只有 1 个 `✓`；选 60 出现 HAL 提示。
5. 实拍验证：新建模板确认默认 120fps；把常用旧模板切到 120 后用短窗口（如窗口 10s）录一段明亮实景，拉取 MP4 解析 `stsz`/`stts` 确认实测平均帧率接近 120（≥110fps）且无慢放拉伸、画面明亮非黑帧；如默认窗口仍为 60s，可在抽屉把窗口临时调短测试后恢复或按需保留。
