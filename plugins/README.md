# 星域插件源码目录

v66 有五个官方后端。每个插件的 `official/src/Entry.kt` 负责接入宿主。修改源码时从下表的入口进入。安装包里的 `.wplug` 由这些源码生成。

| 插件 | 文件 | 功能数 | 主要入口与业务实现 |
|---|---|---:|---|
| 慧生活 | `water.wplug` | 5 | [页面数据与设备操作](huilife/official/src/Entry.kt) |
| 一休门锁（宿舍门禁） | `door.wplug` | 2 | [门锁状态与操作回执](dorm-door/official/src/Entry.kt) |
| 喜鹊儿 | `xiqueer.wplug` | 12 | [入口](xiqueer/official/src/Entry.kt) · [教务模块](xiqueer/official/src/flutter/AcademicModule.kt) · [接口和缓存](xiqueer/official/src/plugin/xiqueer/) |
| 蔚来校园 | `weilai.wplug` | 11 | [入口](weilai-campus/official/src/Entry.kt) · [设备与订单](weilai-campus/official/src/flutter/CampusModule.kt) · [业务仓库](weilai-campus/official/src/plugin/weilai/repository/) |
| 到梦空间 | `daomeng.wplug` | 6 | [入口](daomeng-space/official/src/Entry.kt) · [活动与学分](daomeng-space/official/src/flutter/DreamModule.kt) · [账号与会话](daomeng-space/official/src/plugin/daomeng/auth/) |

## 跨目录改动

- 修改功能名称或分组时，核对 [Flutter 功能表](../host/android/flutter_ui/lib/observatory/catalog.dart) 与 [Android 路由表](../host/android/src/main/kotlin/com/water/widget/flutter/BuiltinModuleRoutes.kt)。保持既有 ID，避免影响已保存的快捷入口。
- 修改安装、重装或迁移逻辑时，查看 [WplugOfficial](../host/android/src/main/kotlin/com/water/widget/wplug/WplugOfficial.kt) 和 [WplugStore](../host/android/src/main/kotlin/com/water/widget/wplug/WplugStore.kt)。更新后用[签名包测试](../host/android/src/test/kotlin/com/water/widget/wplug/OfficialPackagesTest.kt)核对回滚和停用状态。
- 修改加载或跨插件调度时，查看 [OfficialEntry](../host/android/src/main/kotlin/com/water/widget/flutter/OfficialEntry.kt)、[OfficialPackages](../host/android/src/main/kotlin/com/water/widget/flutter/OfficialPackages.kt) 和 [ModuleRuntime](../host/android/src/main/kotlin/com/water/widget/flutter/ModuleRuntime.kt)。打包前核对[共享接口与发布步骤](../host/docs/OFFICIAL_PLUGINS.md)。

## 历史协议与示例

`v1/`、`v2/` 和 `aidl-sample/` 保留原协议实现。第三方脚本开发可从[扫码笔记示例](scan-journal/v2/)和[开发指南](../host/docs/PLUGIN_DEVELOPMENT.md)开始。旧版到梦空间的 `org.waterwidget.daomeng` 已由官方插件接替，v66 不再支持导入该旧包。
