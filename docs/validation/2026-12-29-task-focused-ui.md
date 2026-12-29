# SprintLab 任务导向 UI 重排验证报告

日期：2026-12-29
设备：vivo X100（`10ADBX01L30024E`）

## 1. 范围与依据

- 设计：`docs/superpowers/specs/2026-12-29-task-focused-ui-design.md`
- 实施计划：`docs/superpowers/plans/2026-12-29-task-focused-ui.md`
- 视觉规范：`docs/DESIGN-visual.md`

本轮只重排首页、记录、场地及共享数字展示。门线确认、拍摄待机快门、测量核心、Room schema、PB 查询、相机参数和离线权限保持原边界。

## 2. 实现摘要

- 首页改为单标题“测速”与设置入口，场地摘要和“开始测试”成为主任务；PB 位于主按钮之后，场地管理集中到场地页。
- PB 使用共享大数字+单位组件，显示两位小数耗时、人工已确认和友好日期；加载、查询失败、无成绩和有效 PB 分别展示，切换场地时不沿用旧 PB。
- 记录页历史列表先于趋势，筛选默认折叠；默认速度趋势，少于 3 个有效点不绘图，达到 3 个后展示。空历史、筛选无结果、列表失败、趋势失败和实际加载分别表达。
- 首页与历史中的“人工复核”统一为“人工已确认”；只有自动识别不完整类警告才使用“自动识别不完整，结果经人工确认”，光线等其他质量提示保留事实。
- 场地标题增加分段距离，每张卡保留“使用”和带场地名无障碍说明的更多菜单；编辑、复制、删除进入菜单，删除二次确认保留。
- 历史详情为自动建议起终点补充原始微秒 PTS，与正式起终点和人工偏移共同展示。

## 3. 最终构建与自动测试

最终干净构建命令：

```bash
./gradlew.bat clean testDebugUnitTest assembleDebug assembleDebugAndroidTest --console=plain
```

结果：`BUILD SUCCESSFUL`。日志：`build/task-focused-ui-final-build.log`。

| 检查 | 结果 |
|---|---|
| JVM | 57 个套件，271 项；0 failures / 0 errors / 0 skipped |
| 真机 instrument | 73 项 = 70 通过 / 0 失败 / 3 按 assumption 跳过 |
| 跳过原因 | 缺 `sprint_two_candidates.mp4` 真实样本 |
| 合并 Manifest / APK 权限 | 无 `INTERNET`、`ACCESS_NETWORK_STATE`、`datatransport` |
| MediaPipe 模型 | SHA-256 保持 `59929e1d1ee95287735ddd833b19cf4ac46d29bc7afddbbf6753c459690d574a` |
| 规格审查 / 代码质量审查 | `SPEC_PASS` / `QUALITY_PASS` |

原始最终 instrument 输出：`docs/validation/evidence-2026-12-29-task-focused-ui/instrument-full-final.txt`。

仪器首轮曾暴露测试代码问题：非 void JUnit 方法、同名节点断言、Room 关闭不能稳定制造失败、嵌套滚动未把趋势按钮带入视口。分别修正后完成最终全量回归；详情自动建议原始 PTS 展示也按测试暴露的证据缺口补齐。最终报告只以最后一次全量结果为准。

## 4. 最终 APK

| 产物 | SHA-256 |
|---|---|
| `app/build/outputs/apk/debug/app-debug.apk` | `7aaaec58194d0659190d815ae80c19f479964f2b53cd99fb8e880ad36b2fb38e` |
| `app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk` | `278b22ea6c5932de286d55c97670717f7be206ec959114a2297549fe9c7cb89e` |

主 APK 已通过 `adb install -r` 安装，手机 `/data/app/.../base.apk` 的 SHA-256 与本地最终主 APK 完全一致。未卸载主包，未使用 UTP。

## 5. 真机 UI 走查

证据目录：`docs/validation/evidence-2026-12-29-task-focused-ui/`

| 文件 | 已观察内容 |
|---|---|
| `01-home.png` | 单标题、当前协议、开始测试、同条件 PB、人工已确认和更换场地；数字与单位未拆行 |
| `02-history-top.png` | 历史列表先于趋势，速度/耗时、场地日期、PB 和人工确认标签清晰 |
| `03-history-trend.png` | 两个同协议有效点时显示“再完成 1 条…”，无单点/双点大图 |
| `04-sites.png` | 同名 5m/10m 模板可区分，“使用”为主动作，管理按钮降为 `⋯` |
| `05-site-menu.png` | 编辑标定、复制模板、删除模板菜单正常显示 |
| `06-confirm.png` | 横屏全屏模板确认、门线和圆形确认按钮保持原交互 |
| `07-capture-idle.png` | 横屏拍摄待机、只读门线、红色快门和方向正常 |
| `08-home-return.png` | 从拍摄返回后首页恢复竖屏，PB 与协议保持正确 |

未在本轮走查中启动录像或执行户外测速精度验证。走查时历史页显示 2 条同协议正式记录，趋势区按当前数据正确提示还差 1 条。

## 6. 保留的未解决/未验证项

- B4：选择 60fps 时实际录像仍为 30fps 的旧问题本轮未修改、未复测。
- 3 个真实视频样本相关测试仍为合法跳过，不宣称双候选过滤、解码帧数一致性或髋部检出得到新证明。
- 未进行户外真人 A/B/C、多候选选本人、绝对计时精度、120fps 全量分析验证。
- 相邻帧号持久化、镜头友好名称、拍摄页细化和户外门线对比度属于后续 P2。

## 7. 设备恢复

- `stay_on_while_plugged_in=0`，即已执行 `svc power stayon false`。
- `com.sprint` 与 `com.sprint.test` 均已停止，无残留测试进程。
- App 已退回，未执行 `adb uninstall`。
