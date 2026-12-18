# WW v64 五插件后端审查

2026-12-12，基于 v63 交付工作树检查 Android 宿主、原生业务仓库、Flutter 通道和实际功能入口。本次统一范围为星域内置的五个插件。外部导入的 WPlug 包沿用签名、权限和沙箱机制。

## 架构结论

v63 有两条操作路径。慧生活和一休门锁通过 starAction 直接调用 Activity，另外三个插件由 ModuleRuntime 调度。v64 将五个插件注册到同一运行时，星域使用 moduleAction 提交操作。老版本 starAction 和历史卡片链接也转到统一路由。已逐项对照 Flutter 目录和 Kotlin 路由表，36 个功能标识一致。[入口](../android/src/main/kotlin/com/water/widget/flutter/StarFieldBridge.kt) · [统一运行时](../android/src/main/kotlin/com/water/widget/flutter/ModuleRuntime.kt) · [路由](../android/src/main/kotlin/com/water/widget/flutter/BuiltinModuleRoutes.kt)

| 插件 | 功能数 | v64 数据与执行方式 |
| --- | ---: | --- |
| 慧生活 | 5 | HostModule 适配 DashboardViewModel 和取水服务，实时推送设备及会话状态 |
| 一休门锁 | 2 | HostModule 适配 DormDoorViewModel，系统权限、绑定选择和 BLE 操作由原生处理 |
| 蔚来校园 | 11 | CampusModule 负责设备、订单、钱包和收银台，沿用流式解析、分页和短时缓存 |
| 喜鹊儿 | 12 | AcademicModule 负责学校、教务会话、课表、成绩和考勤 |
| 到梦空间 | 6 | DreamModule 负责 App 和网页会话、活动、学分和扫码核验 |

运行时统一处理插件路由、启用状态、会话归属、并发控制与错误返回。宿主模块使用内存快照读取，网络模块在后台按需发起请求。App 登录、校园绑定和网页核验沿用各自服务的身份凭据。停止进行中的取水可以直接交给宿主处理，避免排队等待网络读取或其他写操作。

## 源码发现与处理

| 优先级 | 触发条件及影响 | v64 处理 |
| --- | --- | --- |
| 高 | 到梦空间切换 UID 时，旧实现会在网页归属与旧 UID 相等时提前返回，可能把旧网页凭据用于新账号。每次新建会话对象也会让已核验状态退回待核验。 | 同账号续期保留已核验网页会话，换号时在同一批存储写入中撤销旧凭据。读网页信息时成对校验账号与凭据，扫码响应落盘前复核账号和有效期。进程内共用会话对象。[会话](../android/src/main/kotlin/com/water/widget/plugin/daomeng/auth/SessionManager.kt) |
| 高 | 一休门锁订阅了开门进度，但用于计算操作状态的 unlockSnapshot 没有随进度和结果更新。确认窗口打开后切换绑定也可能操作另一扇门。 | 从协调器同步处理中及终态，切换绑定清理旧状态。确认时核对最初显示的绑定，重建页面后需要重新确认。[状态](../android/src/main/kotlin/com/water/widget/ble/DormDoorViewModel.kt) |
| 高 | 慧生活换号后，未完成的设备同步可能写回旧会话。较早的刷新回调也可能提前结束较新的加载提示。 | 设备响应回写前同时验证账号、凭据和请求代次，换号失效在途同步。上传给 Flutter 的会话标记参与本地操作检查。[宿主](../android/src/main/kotlin/com/water/widget/ConfigActivity.kt) |
| 高 | 蔚来校园分别读取密文和 IV，并发换号或系统密钥库短暂不可用时可能误删登录记录。收银台的业务场景与发起模块缺少交叉校验。 | 多实例共用存储锁，解密失败保留加密记录。设备单与充值单校验允许的来源页及订单号。收藏写入失败向页面返回错误。[存储](../android/src/main/kotlin/com/water/widget/plugin/weilai/auth/SessionStore.kt) · [业务](../android/src/main/kotlin/com/water/widget/flutter/CampusModule.kt) |
| 高 | 喜鹊儿缓存写入使用回包时的活跃账号。登录或退出与旧请求交错时，课表、考试或成绩摘要可能写入错误分区。 | 在登录互斥锁内复核发起账号后再写缓存。退出清除内存资料，拒绝缺失用户标识或凭据的登录回包，学期列表接入现有续期机制。[仓库](../android/src/main/kotlin/com/water/widget/plugin/xiqueer/repository/XiqueerRepository.kt) |
| 中 | 原先宿主操作以操作名分发，无法统一验证来源页。账号或门锁切换后，旧页面仍可能向宿主发送操作。 | 宿主动作按路由校验，带设备或账号标识的操作验证必填项。停用后隐藏私有字段，保留取水停止入口。相同快照跳过重复推送。[适配器](../android/src/main/kotlin/com/water/widget/flutter/HostModule.kt) |

## 仍需关注

1. **支付状态契约。** 当前代码把 0 和 12 以外的非空整数当成支付成功，底层模型对 12 的等待语义与收银台关闭语义还存在差异。需取得服务方完整状态表或可核验回执，重点覆盖取消、退款、未知状态和对账。缺失服务端订单号时，客户端只能保留待核对记录。[支付模型](../android/src/main/kotlin/com/water/widget/plugin/weilai/model/Payment.kt)
2. **系统窗口恢复。** 相机、定位授权和收银台在进程内通过等待中的回调交接。系统杀进程后，需通过服务端查询恢复业务状态。真机验收应覆盖切换账号、撤销授权、扫码取消和支付后进程重建。[系统窗口](../android/src/main/kotlin/com/water/widget/flutter/ModuleSystemScreens.kt)
3. **启动与耗时。** 账号和权限状态仍依赖本地存储，部分旧原生生命周期路径仍同步检查插件。设备首次读取的网络开销取决于学校数据量。后续应基于真机采集首帧、账号核验、网络和解码的分段时延，再决定缓存或迁移范围。
4. **边界契约。** 现有 MethodChannel 使用 Map。路由一致性可以自动检查，但第三方响应里的字段和业务状态还要逐类验证。优先为订单回执、账号标记和分页响应增加版本化的数据结构。

## 验证

| 检查 | 结果 |
| --- | --- |
| Flutter 目录对照 Kotlin 路由 | 36 项逐个相符，含慧生活 5 项、一休门锁 2 项、蔚来校园 11 项、喜鹊儿 12 项、到梦空间 6 项 |
| Flutter 组件和导航 | 80 项通过，覆盖宿主动作所属插件及会话、跨页停止取水、详情返回、旧入口、底栏和星体动画 |
| Kotlin 与 Java 单元测试 | 655 项通过，失败 0，跳过 0。含内存会话、延迟返回、停用、重新绑定、旧入口和大设备响应测试 |
| Flutter 静态分析 | lib、test 和 benchmark 均通过。Android 编译仍有旧 Activity 回调接口弃用提示 |
| 真机与服务 | 本次 ADB 无已连接设备。尚未验证系统权限、密钥库故障恢复、真实账号切换和外部收银台。测试使用模拟会话和本地响应，未执行真实开门、取水、支付或签到 |

主要回归用例见 [宿主适配](../android/src/test/kotlin/com/water/widget/flutter/HostModuleTest.kt)、[到梦空间账号](../android/src/test/kotlin/com/water/widget/plugin/daomeng/auth/DreamAccountTest.kt)、[喜鹊儿登录](../android/src/test/kotlin/com/water/widget/plugin/xiqueer/api/AcademicSessionTest.kt) 和 [Flutter 通道](../android/flutter_ui/test/observatory_test.dart)。
