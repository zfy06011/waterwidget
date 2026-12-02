# WaterWidget Flutter 星域界面

`ConfigActivity` 通过 Flutter add-to-app 启动 `lib/main.dart`。Flutter 使用 `waterwidget/archive` MethodChannel 获取宿主状态、插件目录和偏好，并调用原生取水、登录、充值、门禁功能。

| 路径 | 职责 |
| --- | --- |
| [lib/star_field.dart](lib/star_field.dart) | 星域、插件展开与详情、搜索、底栏和「我的」 |
| [lib/star_field_transitions.dart](lib/star_field_transitions.dart) · [lib/star_field_trace.dart](lib/star_field_trace.dart) | 星体和功能标题转场、星轨绘制 |
| [lib/star_field_services.dart](lib/star_field_services.dart) | 慧生活和门禁的功能页 |
| [lib/catalog_controller.dart](lib/catalog_controller.dart) | 宿主桥接、插件状态和偏好的读写 |
| [lib/archive_app.dart](lib/archive_app.dart) · [lib/archive/](lib/archive/) | 共用插件管理、书架来源的组件和旧布局 |
| [test/star_field_test.dart](test/star_field_test.dart) · [test/widget_test.dart](test/widget_test.dart) | 路由、星轨、快捷功能、业务桥接及插件管理回归 |

## 构建与检查

使用 Flutter 3.47.7 / Dart 3.13.5。在本目录执行：

```powershell
flutter pub get
flutter analyze --no-pub lib test
flutter test --no-pub
```

签名的独立测试包可在项目根目录用 `pwsh -File .\build.ps1 -ArchiveUi` 构建。业务状态由 Flutter 界面测试模拟，离屏预览和真机验收见[星域构建与验收](../../docs/STAR_FIELD.md)。

## 来源与许可

书架与部分视觉组件来自 Wenku8 Flutter 固定提交 `e3f82709f562808e66cb6ee0ed5fddad28f4b507`。本地适配、对应源码及组件与字体许可见 [视觉源码与许可](assets/licenses/WaterWidget-archive.txt)。
