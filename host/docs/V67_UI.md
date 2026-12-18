# 星域 v67 界面检查

2026-12-12。以 v66 现有工作树为基线，测试版版本码 67，版本名 `5.7.0-v34.4.20-archive`。沿用星球插画、星轨转场、快捷方式和可拖动底栏。插件 ID、路由、宿主调用协议和官方插件包保持不变。

## 页面清单

5 个星图和 36 个功能入口均从 [catalog.dart](../android/flutter_ui/lib/observatory/catalog.dart) 枚举。测试通过模拟宿主通道进入页面，并检查功能标题、登录和错误状态。下表按入口列出检查范围。没有连接 Android 手机。

| 页面 | 覆盖内容 | 检查重点 |
|---|---|---|
| 星域与搜索 | 首页、星卡展开、快捷功能、同名结果 | 提供管理入口，搜索结果注明来源，保留星轨与底栏拖动 |
| 我的与管理 | 账号概览、外观、动效、快捷方式重置、底栏排序、插件目录、更多菜单、导入、扩展权限 | 管理按钮移到页首，筛选期间保留导入，清除后恢复列表。启停、移除与恢复使用模拟宿主 |
| 五个星图 | 慧生活、一休门锁、喜鹊儿、蔚来校园、到梦空间 | 状态、数值与快捷入口分区，窄屏下按钮可换行，功能说明完整显示 |
| 慧生活 · 5 | 立即取水、我的设备、钱包与账单、积分任务、账户管理 | 设备名、余额、默认设备、任务入口、取水状态与停水入口 |
| 一休门锁 · 2 | 宿舍开门、最近记录 | 主操作与管理分区，区分绑定状态和回执耗时 |
| 喜鹊儿 · 12 | 我的课表、学业成绩、考试安排、课程签到、消息通知、校历、作息时间、空闲教室、等级考试、培养方案、账号管理、数据同步 | 日程和周视图切换，宽课表横向滚动，重叠课程、异常节次、通知全文和指标换行 |
| 蔚来校园 · 11 | 扫码使用、附近设备、使用控制、我的订单、校园钱包、余额充值、消费统计、常用设备、消息通知、账号管理、客服帮助 | 设备筛选、手动编号、设备详情、费用确认、下单确认、待核对订单与收银台。只使用测试数据 |
| 到梦空间 · 6 | 公开活动、我的活动、学分查询、消息通知、个人信息、账号核验 | 本校活动搜索、活动详情、个人活动、报名确认与网页核验入口 |
| 共用子页面与状态 | 三个登录表单、学校选择、密码显隐、未登录、加载、读取失败、重试、列表详情 | 键盘操作、错误可见性、刷新层级、返回原入口、长文本阅读 |

## 原生页面

对照 AndroidManifest、Activity 入口和组件源码检查。Compose 统一主题、正文与返回按钮，设备详情和校园登录增加输入法避让，NFC 提示支持滚动，桌面组件选择和第三方页面不可用提示改用宿主主题。已检查宿主账号、登录、设备添加与详情、钱包、积分、门禁及设置页面，蔚来扫码和收银台沿用原生外壳。NFC 唤起为转发入口。第三方插件自带网页、外部支付内容、系统授权与第三方扫码器由各自提供方呈现。

原生部分以源码、编译和 JVM 测试为证据。图册只包含 Flutter 模拟截图，不能代替实机交互、无障碍读屏、系统键盘、权限窗口、相机、蓝牙、NFC、支付、真实账号、覆盖升级和动画帧率验收。

## 复查方法

在 `host/android/flutter_ui` 运行。预览使用本机字体和虚构数据，输出留在 build 目录。常规预览覆盖两套主题。窄屏检查覆盖 320 dp、1.6 倍字号、浅色主题下的五个星图和 36 项功能。

```powershell
flutter analyze --no-pub lib test benchmark design_preview
flutter test --no-pub --concurrency=2 --reporter expanded test
flutter test --no-pub --reporter expanded benchmark/module_list_test.dart
$env:WW_ALL_PAGES = '1'
$env:WW_COMPACT = '0'
$env:WW_PREVIEW_OUT = 'build/v67-preview'
flutter test --no-pub --reporter expanded design_preview/screens_test.dart
$env:WW_COMPACT = '1'
$env:WW_PREVIEW_OUT = 'build/v67-compact'
flutter test --no-pub --reporter expanded design_preview/screens_test.dart --name 'audit .* light'
```

[界面入口](../android/flutter_ui/README.md) · [官方包检查](OFFICIAL_PLUGINS.md) · [版本验收](STAR_FIELD.md)
