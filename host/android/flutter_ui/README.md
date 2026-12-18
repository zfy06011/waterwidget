# WaterWidget Flutter 星域界面

`ConfigActivity` 通过 Flutter add-to-app 启动 `lib/main.dart`。Flutter 使用 `waterwidget/archive` MethodChannel 获取宿主状态、插件目录和偏好，并调用原生取水、登录、充值、门禁功能。

| 路径 | 职责 |
| --- | --- |
| [lib/observatory/observatory.dart](lib/observatory/observatory.dart) | 星域、底栏、Flutter 导航和账号状态 |
| [lib/observatory/live.dart](lib/observatory/live.dart) · [lib/observatory/module_pages.dart](lib/observatory/module_pages.dart) | 业务列表、详情和操作页 |
| [lib/observatory/dock.dart](lib/observatory/dock.dart) · [lib/star_field_motion.dart](lib/star_field_motion.dart) | 底栏转场和背景动效 |
| [lib/catalog_controller.dart](lib/catalog_controller.dart) | 宿主桥接、插件状态和偏好的读写 |
| [lib/observatory/catalog.dart](lib/observatory/catalog.dart) | 五个插件、36 个功能、默认快捷方式与分组。生成官方包时也会读取此表 |
| [test/plugin_directory_test.dart](test/plugin_directory_test.dart) | 五包启停、移除、重装、搜索及旧版重复入口回归 |
| [lib/plugin_directory.dart](lib/plugin_directory.dart) | 插件目录、导入、授权和扩展详情 |
| [test/module_navigation_test.dart](test/module_navigation_test.dart) · [test/observatory_test.dart](test/observatory_test.dart) | 星域正式入口的模块、导航和底栏回归 |
| [test/fixtures/legacy/](test/fixtures/legacy/) | 书架和旧星域测试所用的历史实现 |

## v74 会话与成绩

[生命周期](lib/observatory/observatory.dart) 仅在真正进入后台后恢复时刷新目录、核对账号。短暂失焦只暂停动效，恢复时不重新加载。账号发生变化仍关闭旧账号详情并重建对应页面。

[成绩](lib/observatory/grades.dart) 查询失败时保留学期选择与重试入口，已有成绩在对比失败时保留。登录态、权限拒绝和业务错误分别处理。只有明确返回空数组才按空成绩显示。

[我的活动](lib/observatory/functions.dart) 由本人点击「使用当前账号授权」，或通过[登录页](lib/observatory/module_pages.dart)点击「登录并授权我的活动」。授权归属于本机当前账号，服务端确认后才保存。换号、授权失效或用户拒绝时不展示其他账号的数据。保留官方扫码入口。测试使用模拟数据，线上结果仍需本人核验。

## v73 附近设备

[蔚来校园](lib/observatory/function_campus.dart) 网格和列表直接显示插件传来的完整设备编码，详情与收藏沿用同一个编码。蔚来校园 3.0.1 在原缓存中先分楼栋与楼层，再按每页最多 30 台划分。超大楼层可跨页，空闲筛选和数量按当前页计算。旧包沿用地址分组兼容路径。

用 `flutter test --no-pub test/module_navigation_test.dart --name 'v73|nearby'` 复查。运行 `flutter test --no-pub design_preview/screens_test.dart --name 'v73'` 获取两种主题及筛选截图。

## v72 插件功能页

[业务入口](lib/observatory/live.dart) 为 32 个功能页使用[独立布局](lib/observatory/functions.dart)。星域首页、插件详情和底栏沿用 v71。课表、成绩、考试安排和课程签到继续使用各自原有的视图。图册外部的页面选择器和主题选择器仅用于设计预览。

| 范围 | 实现 |
| --- | --- |
| 慧生活 5 页及一休门锁 2 页 | [取水、账号、钱包、门锁](lib/observatory/function_life.dart) |
| 喜鹊儿 8 页 | [通知、校历、作息、教室、等级考试、培养方案、同步](lib/observatory/function_study.dart) 与账号页 |
| 蔚来校园 11 页 | [设备、订单、钱包、充值、服务](lib/observatory/function_campus.dart) |
| 到梦空间 6 页及共用账号 | [活动、学分、账号、资料](lib/observatory/function_events.dart) |
| 页面绘制与详情 | [饮水、设备与账单纹理](lib/observatory/function_art.dart) · [业务子页](lib/observatory/module_pages.dart) |

通知收藏、已读标记在当前应用进程内按登录会话隔离。设备收藏走原插件。取水在本人确认后核对账号、默认设备与会话状态。付款、报名、门锁均保留原确认与校验。账单统计范围随已加载记录变化，水费只收录近期消费。空闲教室只展示学校返回的楼栋和容量。活动按服务端返回的本地时间排列显示，分类和地点仅在有明确字段时展示。

[测试数据](test/fixtures/function_catalog.dart) 为虚构内容。使用 [截图测试](design_preview/screens_test.dart) 和 [交互测试](test/module_navigation_test.dart) 复查。首次截图为标准字号，第二次截图为 320 dp、1.6 倍字号。

```powershell
flutter test --no-pub --reporter expanded test/module_navigation_test.dart --name 'v72'
$env:WW_PREVIEW_OUT = 'build/v72-final'
$env:WW_COMPACT = '0'
flutter test --no-pub --reporter expanded design_preview/screens_test.dart --name 'v72 '
$env:WW_PREVIEW_OUT = 'build/v72-compact'
$env:WW_COMPACT = '1'
flutter test --no-pub --reporter expanded design_preview/screens_test.dart --name 'v72 '
$env:WW_COMPACT = '0'
```

## v71 喜鹊儿课程签到

[签到视图](lib/observatory/checkin.dart) 默认显示今日课程。点右上角「本周课程」按日查看，点「今日签到」返回。点时间线、置顶卡或本周课程条目可看详情。由 [课表模型](lib/observatory/course_week.dart) 解析周一日期、星期和节次，作息时间缺失时读取学校节次表。当天有且只有一门正在上课时，自动读取该课状态。课程冲突或缺少上课时间时由用户选择。非当天只显示课表。

沿用 v70 插件的 course、checkin、verify 三种操作。课程参数包括账号标识、课程 ID、教学周、星期和起始节次。签到须由本人确认并经宿主获取本次实际位置。二维码和手势只能在官方客户端完成。只在教务返回正常考勤或明确核对成功时显示「已核实」。同一账号、日期、课程和起始节次的提交及待核实状态在宿主页面内存中保留，切换账号时清除。

[专项测试](test/module_navigation_test.dart) 使用模拟通道，覆盖跨日、权限拒绝、重复点击、账号改变及考勤延迟等情形。[截图测试](design_preview/screens_test.dart) 使用虚构数据，模拟时间为 2026 年 12 月 2 日 10:12。测试先打开线性代数和物理实验的详情，再截取已查状态的今日课程与周视图。

```powershell
flutter test --no-pub --reporter expanded test/module_navigation_test.dart --name 'checkin'
$env:WW_PREVIEW_OUT = 'build/v71-gallery'
flutter test --no-pub --reporter expanded design_preview/screens_test.dart --name 'v71'
```

## v70 喜鹊儿考试安排

[考试视图](lib/observatory/exams.dart) 默认显示清单。点右上角「月历」查看有考试的月份。点日期显示当日场次，点「下一场」回到最近待考日。清单的日期栏和详情也可直达月历。下拉刷新仍经由宿主的账号校验和原有取消机制。切换视图、查看详情、切换主题和倒计时更新均不额外读教务接口。

[考试数据](lib/observatory/exam_schedule.dart) 读取 v69 喜鹊儿插件的当前学期数据。插件将日期、开考时刻、考场及座位组成一行，缺失字段会省略。无法判断归属的单独数字等内容保留在「教务原文」。日期或开考时刻不完整时显示为待定。按设备本地时间每分钟更新，已过仅表示开考时间已过。前端不推测考试结束时间，也不把同日多场认作时间冲突。

[专项测试](test/exams_test.dart) 包括时间边界、跨月、跨年、待定或空学期、无重复请求、切换账号清空详情及窄屏大字。[预览数据](test/fixtures/exam_catalog.dart) 使用 2026 年 12 月 13 日 18:30 的模拟时钟和虚构考场。以下命令重新生成 24 张截图，文件名以 exams- 开头。

```powershell
$env:WW_PREVIEW_OUT = 'build/v70-gallery'
flutter test --no-pub --reporter expanded design_preview/screens_test.dart --name 'v70'
```

## v69 喜鹊儿学业成绩

[成绩视图](lib/observatory/grades.dart) 默认进入学期总览。点击右上角「对比」才读取参照学期，可分别选学期或交换。总览的排序菜单与对比表头共用排序状态。眼睛按钮隐藏两页的成绩、绩点、汇总、差值和详情权重，课程学分仍可见。隐藏期间按原顺序显示。下拉刷新当前显示的学期。

[成绩数据](lib/observatory/grade_report.dart) 读取官方插件的 options、selected、metrics 及 rows。学期汇总采用服务端数据和原插件统计。均分权重按有效数字成绩的学分计算。缺失绩点不补算，等级成绩保留原文。不同学期使用同一账号标识发起读取，取消被替代的请求，拒绝将回退学期的数据当作目标学期展示。读取结果仅在该页面内存中复用。

[专项测试](test/grades_test.dart) 覆盖成绩类型、换学期、重试、排序、隐私及迟到响应。[导航测试](test/module_navigation_test.dart) 覆盖更换账号后关闭旧详情。使用[模拟数据](test/fixtures/grade_catalog.dart)复查两套主题和 320 dp 页面。

```powershell
$env:WW_PREVIEW_OUT = 'build/v69-gallery'
flutter test --no-pub --reporter expanded design_preview/screens_test.dart --name 'v69'
```

## v68 喜鹊儿课表

[课表视图](lib/observatory/timetable.dart) 默认展示整周，点日期进入单日时间轴。点周次跳周或刷新，下拉也可刷新。周末有课时自动展开。冲突详情采用按需构建的列表，保留未能定位的记录。窄屏大字可横向滚动查看整周。

[课程数据](lib/observatory/course_week.dart) 以学校下发的周一日期和节次为准。按学期首周日期推测春秋学期。课表缺少时刻时补读同账号的作息，失败时保留节次。单独收到无法区分教室和教师的说明时，详情显示原始信息。倒计时使用设备时间，每分钟更新。截图夹具独立注入模拟时钟，正式入口使用系统时钟。

课表回归见 [数据测试](test/course_week_test.dart) 和 [交互测试](test/observatory_test.dart)。在本目录执行以下命令可重新渲染 18 张模拟截图。

```powershell
$env:WW_PREVIEW_OUT = 'build/v68-preview'
flutter test --no-pub --reporter expanded design_preview/screens_test.dart --name 'v68'
```

## 构建与检查

使用 Flutter 3.47.7 / Dart 3.13.5。在本目录执行以下命令。

```powershell
flutter pub get
flutter analyze --no-pub lib test benchmark design_preview
flutter test --no-pub --concurrency=2 --reporter expanded test
flutter test --no-pub design_preview/screens_test.dart --plain-name "plugin directory"
flutter test --no-pub --reporter expanded benchmark/module_list_test.dart
```

预览和界面测试使用模拟数据。可从「星域 → 插件管理」或「我的 → 管理」进入目录，点「⋮」查看操作菜单。从星域移除官方插件后，目录保留「重新安装」，已保存的底栏入口可引导用户返回管理页。

[v67 页面清单与全量预览](../../docs/V67_UI.md) 包含窄屏检查命令。v67 沿用已校验的 v66 官方插件包。[官方插件打包](../../docs/OFFICIAL_PLUGINS.md#构建) · [星域验收](../../docs/STAR_FIELD.md) · [v49 历史性能审查](../../docs/V49_ENGINEERING_REVIEW.md)

## 来源与许可

书架与部分视觉组件来自 Wenku8 Flutter 固定提交 `e3f82709f562808e66cb6ee0ed5fddad28f4b507`。本地适配、对应源码及组件与字体许可见 [视觉源码与许可](assets/licenses/WaterWidget-archive.txt)。
