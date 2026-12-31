---
version: "Sprint Visual Design Specification v1.0"
name: Sprint Visual Design Specification
basedOn: "Macros & Max Visual Design Specification — Macros & Max Edition v1.0"
analyzedBy: getdesign.md (adapted from Todoist Analysis)
source: "https://getdesign.md/design-md/todoist"
license: "getdesign.md License — https://getdesign.md/license"
# Adapted from the Todoist design-language analysis for the Sprint personal speed tool.
# Retains required attribution lines per getdesign.md license. This file is the single source of truth for all UI iterations.

description: "A calm, precise personal training-tool design system for Sprint — off-white information pages, a tactile coral primary action, sage protocol cues, hairline cards, Figtree/Inter typography with Chinese system fallbacks, and distraction-free dark camera and frame-review workspaces."
---

# Sprint 视觉设计规范（后续迭代唯一标准）

## 1. 设计原则

1. **先给工具，再讲故事**：首屏直接呈现当前场地、最近成绩和“开始测试”，不使用营销 Banner。
2. **一屏一个珊瑚红主动作**：`primary` 只用于当前视图唯一主 CTA；次要操作使用灰色、描边或文字按钮。
3. **测量证据优先**：成绩必须能回到起终点关键帧、门线和视频，不用装饰性图表取代原始证据。
4. **用色块表达选中，用发丝线表达结构**：选项使用低饱和底色，卡片与表格使用 1px 细线，避免重阴影和花哨渐变。
5. **信息页温暖平静，拍摄页克制深色**：首页、历史和场地沿用暖白画布；标定、录像和复核使用深色工作区，减少对视频判断的干扰。
6. **状态不只靠颜色**：起点、终点、警告、PB 和人工复核均同时提供文字或图标。

## 2. 色彩 Tokens

```yaml
colors:
  primary: "#e34432"
  primary-compact: "#d63a27"
  on-primary: "#ffffff"
  primary-lip: "#ffb399"
  link-blue: "#0f66ae"
  accent-coral: "#ee6449"
  accent-sage: "#78a271"
  accent-teal: "#6b9fa0"
  accent-orange: "#e87600"
  tag-orange: "#fdf0e4"
  tag-sage: "#f0f6df"
  tag-sage-ink: "#4c7a45"
  canvas: "#fefdfc"
  canvas-peach: "#fff6f0"
  surface: "#ffffff"
  tint-mint: "#ebf5f0"
  tint-peach: "#ffefe5"
  tint-butter: "#fff5db"
  surface-idle: "#f9f7f6"
  fill-subtle: "#f0efef"
  hairline: "#d8d7d6"
  hairline-soft: "#e4e4e4"
  ink: "#25221e"
  ink-muted: "#6f6c69"
  camera-canvas: "#151312"
  camera-surface: "#25221e"
  camera-surface-elevated: "#302b27"
  camera-ink: "#ffffff"
  camera-ink-muted: "#c9c4bf"
  camera-hairline: "#4a4440"
  gate-start: "#78a271"
  gate-finish: "#ee6449"
  focus: "#0f66ae"
```

使用规则：

- `primary` 用于大号开始、保存等唯一主 CTA；紧凑按钮使用对比度更高的 `primary-compact`。
- `accent-sage` 表示成功、有效和起点；`accent-coral` 表示终点，不单独表示错误。
- `accent-orange` 表示低置信度、降级和质量警告。
- 门线使用 `gate-start` 与 `gate-finish`，并叠加“起点/终点”文字和不同图标。
- 深色视频工作区中的文字使用 `camera-ink`，次级信息使用 `camera-ink-muted`。

## 3. 字体与数字

```yaml
typography:
  display:
    fontFamily: Figtree
    fontSize: 38px
    fontWeight: 700
    lineHeight: 44px
    letterSpacing: -0.4px
    mobileFontSize: 28px
  heading-lg:
    fontFamily: Figtree
    fontSize: 30px
    fontWeight: 600
    lineHeight: 38px
  heading-md:
    fontFamily: Figtree
    fontSize: 24px
    fontWeight: 600
    lineHeight: 32px
  heading-sm:
    fontFamily: Figtree
    fontSize: 19px
    fontWeight: 600
    lineHeight: 26px
  stat-xl:
    fontFamily: Figtree
    fontSize: 48px
    fontWeight: 700
    lineHeight: 52px
    letterSpacing: -0.6px
    fontVariantNumeric: tabular-nums
  stat-lg:
    fontFamily: Figtree
    fontSize: 36px
    fontWeight: 700
    lineHeight: 40px
    fontVariantNumeric: tabular-nums
  stat:
    fontFamily: Figtree
    fontSize: 22px
    fontWeight: 600
    lineHeight: 28px
    fontVariantNumeric: tabular-nums
  lead:
    fontFamily: Inter
    fontSize: 18px
    fontWeight: 400
    lineHeight: 29px
  protocol-note:
    fontFamily: Zilla Slab
    fontSize: 17px
    fontWeight: 400
    fontStyle: italic
    lineHeight: 27px
  button:
    fontFamily: Inter
    fontSize: 16px
    fontWeight: 600
    lineHeight: 22px
  body-lg:
    fontFamily: Inter
    fontSize: 17px
    fontWeight: 400
    lineHeight: 28px
  body:
    fontFamily: Inter
    fontSize: 16px
    fontWeight: 400
    lineHeight: 25.6px
  body-medium:
    fontFamily: Inter
    fontSize: 15.5px
    fontWeight: 500
    lineHeight: 23px
  data-number:
    fontFamily: Inter
    fontSize: 15.5px
    fontWeight: 500
    fontVariantNumeric: tabular-nums
  kicker:
    fontFamily: Inter
    fontSize: 13px
    fontWeight: 700
    lineHeight: 18px
    letterSpacing: 0.6px
    textTransform: uppercase
  caption:
    fontFamily: Inter
    fontSize: 14px
    fontWeight: 400
    lineHeight: 21px
  badge:
    fontFamily: Inter
    fontSize: 12px
    fontWeight: 600
    lineHeight: 18px
```

- Web 演示可加载 `Figtree:wght@600;700`、`Inter:wght@400;500;600;700`、`Zilla+Slab:ital,wght@1,400;1,500`，并使用 `display=swap`。
- 中文字体回退为 `-apple-system, BlinkMacSystemFont, "Segoe UI", "PingFang SC", "Noto Sans CJK SC", "Microsoft YaHei", sans-serif`。
- 时间、速度、帧率、距离和帧号使用 `font-variant-numeric: tabular-nums`。
- 成绩页主时间或速度使用 `stat-xl`，单位与说明不得与数字争夺视觉层级。

## 4. 圆角与间距

```yaml
rounded:
  none: 0px
  xs: 6px
  sm: 8px
  md: 12px
  lg: 15px
  full: 9999px

spacing:
  xxs: 4px
  xs: 8px
  sm: 12px
  md: 16px
  lg: 24px
  xl: 32px
  xxl: 48px
  section: 64px
```

## 5. 布局与响应式

- 产品以移动 App 结构为主，信息页使用底部三导航“测速 / 记录 / 场地”。
- 手机信息页单列，左右 `20px` padding；表单和设置内容最大宽度 `760px`。
- 桌面浏览器演示可使用居中设备画布；展示响应式页面时，内容容器最大宽度 `1080px`。
- `≥960px` 的成绩详情可采用 `340px 总览卡 + 1fr 证据与复核详情`，小屏堆叠为单列。
- 标定、录像和复核优先横屏工作区；控制条不遮挡门线、髋部参考点和过线区域。
- 场地模板标定（`SiteSetupScreen`）、模板确认（`TemplateConfirmScreen`）、导入视频首帧标定（`ImportSetup` 复用 `SiteSetupScreen` 静态首帧模式）与拍摄页（`CaptureScreen`）采用原生相机式全屏沉浸取景：预览铺满全屏（含挖孔短边区域，隐藏系统状态/导航栏，退出恢复），页面自身无垂直滚动，起点/终点两条门线为画面核心视觉元素（配极淡九宫格辅助线，标签贴近门线且不压顶部控件）。导入首帧标定的视频位图按原始宽高比 `VideoAspectFrame` 等比居中，门线叠层与画面同坐标框；首页“开始测试”仍为唯一珊瑚色主按钮，“导入视频”为整宽次级描边按钮（`homeImportVideoButton`）。
- 横屏相机页右侧只放一个圆形主控按钮（无文字）：拍摄页为双态红快门（未录像：白外圈+实心红圆；录像中：白外圈+红色圆角方块），模板标定/确认页为白描边珊瑚圆钮+对勾图标。抽屉入口与返回按钮放在左上角，右侧不得堆放其他按钮或文字标签。
- 关键帧复核使用固定网格：轻量标题、中部视频与实时成绩、底部时间轴和逐帧按钮、右侧确认操作同屏呈现，页面自身无垂直滚动。
- 次级参数和辅助操作（协议距离、时间、镜头/帧率、方向、参考构图、门线数值精调、模拟人员经过与诊断等）全部收纳进右侧悬浮抽屉，抽屉独立滚动、覆盖而不挤压拍摄区，不改变右侧圆形主按钮位置。**例外**：导入视频脚过线标定的参考帧选帧滑杆/逐帧/播放与「①起点 / ②终点 / 标出脚点」属于主流程操作，常驻主画面底部贴边细条（抽屉外、不遮挡脚底过线区），无需打开抽屉即可选帧和点脚，避免抽屉挡住画面右侧跑者。
- 拍摄控制区使用 `camera-canvas`，返回信息页后恢复 `canvas` 与系统栏，避免整款产品始终处于暗色。

## 6. 核心组件

### 6.1 按钮

```yaml
button-primary-lg:
  backgroundColor: "{colors.primary}"
  textColor: "{colors.on-primary}"
  rounded: "{rounded.lg}"
  padding: 14px 24px
  height: 52px
  boxShadow: "0 3px 0 {colors.primary-lip}"
button-primary-sm:
  backgroundColor: "{colors.primary-compact}"
  textColor: "{colors.on-primary}"
  rounded: "{rounded.sm}"
  padding: 10px 16px
  height: 42px
button-secondary:
  backgroundColor: "{colors.fill-subtle}"
  textColor: "{colors.ink}"
  rounded: "{rounded.sm}"
  padding: 10px 16px
  height: 44px
button-ghost:
  backgroundColor: "transparent"
  textColor: "{colors.link-blue}"
  rounded: "{rounded.sm}"
  padding: 6px 10px
  height: 36px
```

- 蜜桃底座主按钮 `:active` 时下移 `2px`，阴影减为 `1px`。
- 所有按钮提供 `:focus-visible` 的 `2px solid #0f66ae` 外描边。
- 深色拍摄页右侧快门按钮仅用形状区分开始/停止（红圆 vs 红圆角方块，无文字），状态文字说明放在顶部居中轻量 HUD 胶囊，不与保存成绩按钮共用样式。

### 6.2 选择与输入

```yaml
choice-tile-idle:
  backgroundColor: "{colors.surface-idle}"
  border: "1px solid {colors.hairline-soft}"
  rounded: "{rounded.md}"
  minHeight: 48px
  padding: 12px 16px
choice-tile-selected-mint:
  backgroundColor: "{colors.tint-mint}"
  border: "1px solid {colors.accent-sage}"
choice-tile-selected-butter:
  backgroundColor: "{colors.tint-butter}"
  border: "1px solid #e5d28a"
choice-tile-selected-peach:
  backgroundColor: "{colors.tint-peach}"
  border: "1px solid #f0c4ac"
segmented-control:
  backgroundColor: "{colors.fill-subtle}"
  rounded: "{rounded.full}"
  padding: 3px
  height: 36px
input-field:
  backgroundColor: "{colors.surface}"
  border: "1px solid {colors.hairline}"
  rounded: "{rounded.sm}"
  height: 48px
  padding: 12px 14px
```

准备时间、录像窗口、助跑距离和分段距离使用明确标签与单位，不仅显示数字。

### 6.3 卡片与提示

```yaml
card-panel:
  backgroundColor: "{colors.surface}"
  border: "1px solid {colors.hairline-soft}"
  rounded: "{rounded.md}"
  padding: 24px
  boxShadow: "0 1px 2px rgba(37,34,30,0.04)"
protocol-note-box:
  backgroundColor: "{colors.canvas-peach}"
  rounded: "{rounded.md}"
  padding: 16px 20px
  borderLeft: "3px solid {colors.primary-lip}"
badge-sage:
  backgroundColor: "{colors.tag-sage}"
  textColor: "{colors.tag-sage-ink}"
  rounded: "{rounded.xs}"
  padding: 4px 8px
badge-warning:
  backgroundColor: "{colors.tag-orange}"
  textColor: "{colors.accent-orange}"
  rounded: "{rounded.xs}"
  padding: 4px 8px
```

`protocol-note-box` 用于助跑协议、准备流程和安全提示，不使用营销式 Coach's Note 文案。

**卡片极简通用原则**：卡片只放识别场景所需的最短名称与主指标数值；次级参数、来源状态标签（人工确认、置信度、质量警告、缩略图、协议参数长行等）统一放详情页或默认收起的折叠区，不在列表卡片上堆叠徽标和说明长句。查询异常用页面/区块级的一行提示显式报告「不可比较」，不靠逐卡贴错误徽标。

### 6.4 测速专用组件

- **测速首页**：单标题“测速”与设置入口；当前场地卡只展示「场地名称 · X m 分段」和轻量“更换”入口；同协议最佳/上次测试成绩独立成区（速度大数字、耗时、友好日期，不含人工确认标签），PB 的加载、失败（不可比较）、空态和有效状态必须可区分。“开始测试”是唯一珊瑚主 CTA，与次级“导入视频”固定在底部导航上方的拇指行动区（`bottomBar`），不随上方内容滚动。诊断、镜头 ID、分辨率、助跑/减速/fps 参数、场地编辑/新建不占首页卡片。
- **场地卡**：默认收起态只展示「场地名称 · 分段距离」（`siteCardTitle`）、“详情/收起”展开按钮、“使用”和带场地名无障碍说明的 `⋯`；测试目标、助跑/减速、帧率、准备/窗口、方向、最近使用与“默认场地”徽标全部放进默认不渲染的折叠详情区（`siteDetails_<id>`）。卡片根容器不加 `.clickable` 以免合并子按钮语义。页面级“新建场地模板”是唯一珊瑚主 CTA，删除模板保留二次确认和历史保护说明。
- **成绩总览卡**：大号时间或速度、同协议差值、PB 和“人工已确认”标记；质量提示是来源说明，不表示待复核。
- **视频工作区**：深色背景、等比视频、门线和髋部参考点，不使用装饰性渐变覆盖视频。
- **门线控制**：起点绿色实线，终点红色实线；选中时增加节点和文字标签，触控热区不小于 44px。
- **倒计时**：使用 `display` 或 `stat-xl`，同时显示当前阶段“准备 / 等待起跑 / 录像中”。
- **单屏相机工作区**：拍摄区全屏铺满（含挖孔短边区域、沉浸隐藏系统栏），左上为返回与抽屉图标圆钮+紧凑参数胶囊，顶部居中为轻量状态/倒计时/REC HUD，右侧居中为唯一圆形主控钮，底部左下为紧凑状态胶囊；页面无滚动条。
- **悬浮抽屉**：右侧覆盖、宽度约 330px 且不超过屏幕 88%，深色半透明表面、原生相机设置卡片分组（小节标题+圆角卡片）、独立滚动、带遮罩和右上角圆形关闭按钮；用于门线数值精调、协议、时间、镜头、方向、帧率及诊断操作。
- **候选卡**：人物缩略图、进入起点时间、分段成绩和片段播放入口；选中使用薄荷色底，不使用排名样式。
- **逐帧时间轴**：深色工作区、等距帧刻度、起终点标记和大号白圈珊瑚游标手柄；人工复核页同样进入横屏沉浸隐藏系统栏（退出恢复），时间轴拖动条放在逐帧按钮**上方**，触摸热区高 ≥44dp、底部与屏幕下沿保持 ≥56dp 净距（不得贴屏幕底边触发全面屏手势），轨道两端左右各内缩 ≥28dp 避开侧边返回手势热区；按下即选中帧、拖动即时跟手。
- **历史记录与趋势**：最新信息架构以 `docs/superpowers/specs/2026-12-30-vbt-inspired-training-ui-design.md` 为准，顺序固定为：协议横滑 Tab（同协议 `ProtocolKey`，标签精简，选中态 `tint-peach` 底 + `primary` 细描边 + `primary-compact` 字）→ 周期胶囊（近7天/近30天/近90天/全部，默认近30天且近30天为空但更早有数据时未手动改过周期则自动回退全部）→「当前状态」结论卡（前后等长周期均值对比，`|deltaPct| < 0.5%` 为基本持平；总点 ≥3 且各窗口 ≥2 才判方向，否则显示样本不足；全部模式只给概览；查询异常显式「不可比较」）→ 同协议趋势图（约 180dp 高，自绘 Canvas 细线，首尾/最高点数值标注、参考虚线、起止日期与单位标注，同协议有效点少于 3 个只显示剩余条数提示）→ 明细区「逐次 / 按天均值」切换。周期同时作用于趋势、结论与明细。逐次记录卡只显示测试时间、分段时长（`分段 x.xx s`）和速度大数字（`Stat` + `m/s` + `›`），PB 徽标、人工已确认、置信度、质量警告、缩略图、视频已删除与协议长行全部只在详情页展示（PB 查询异常由区块级 `historyPbUnavailable` 整行提示）。按天均值卡显示「MM-dd · 基于 N 次测试的平均值」+ 均值速度，只在同一协议内聚合、点击展开当天逐次行，不影响 PB 统计。列表耗时/速度保留两位小数，详情保留原始 PTS、自动建议和人工偏移；加载、查询失败、无协议与记录不足分别表达。

## 7. 动效与反馈

- 页面转换和按钮反馈简短克制，不使用速度线、闪烁霓虹或夸张庆祝动画。
- PB 可使用一次性薄荷色高亮，不阻塞保存和复核。
- 分析阶段使用真实阶段文字与轻量进度，不伪造精确百分比。
- 支持 `prefers-reduced-motion: reduce`；逐帧操作不依赖动画完成。

## 8. 无障碍

- 所有触控目标不小于 `44×44px`。
- 输入框字号至少 `16px`，避免移动端聚焦自动缩放。
- 正文与背景对比度满足可读性要求；白字紧凑主按钮使用 `primary-compact`。
- 分析完成、候选数量变化、成绩更新和错误提示使用 `aria-live`。
- 门线、PB、警告和人工复核均提供文字或图标冗余。
- 键盘可操作门线、候选卡、逐帧按钮和弹窗，焦点顺序与视觉顺序一致。

## 9. 适用边界

- 本规范适用于测速首页、场地、标定、倒计时、录像、候选选择、成绩、复核、历史和设置。
- 原 Macros & Max 的宏量圆环、杠铃装片器、登录付费弹窗、餐单打印和推荐位不属于 Sprint 组件。
- 后续新增组件必须复用本文件 Tokens 和“工具优先、证据可追溯、一屏一个主动作”的原则。
