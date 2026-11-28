# WaterWidget Flutter 档案前端

本模块通过 Flutter add-to-app 接入 Android 宿主。`ConfigActivity` 在档案版启动时转入原生 `ShelfPreviewActivity`。Dart 从 `lib/main.dart` 启动，通过 `waterwidget/archive` MethodChannel 读取插件目录和收藏，调用原生业务页面。

| 路径 | 职责 |
| --- | --- |
| [lib/archive_app.dart](lib/archive_app.dart) | 书架、插件详情、检索、收藏首页和外观页 |
| [lib/catalog_controller.dart](lib/catalog_controller.dart) | 读取宿主数据、插件状态与偏好，分发页面导航 |
| [lib/archive/](lib/archive/) | 立体书架、纸面转场、档案排版和玻璃控件 |
| [test/widget_test.dart](test/widget_test.dart) | 几何、聚焦、导航、收藏、设置与插件管理测试 |

## 构建与测试

使用 Flutter 3.47.7 / Dart 3.13.5。在本目录执行以下检查：

```powershell
flutter pub get --offline
flutter analyze --no-pub lib test
flutter test --no-pub
```

在项目根目录用 `pwsh -File .\build.ps1 -ArchiveUi` 构建签名 APK。2026-11-28 Flutter 静态检查通过，15 项测试通过。Widget 测试通过模拟宿主验证 UI 行为，离屏截图使用玻璃降级渲染。真机折射、帧耗时和系统业务仍待验收。[项目入口](../../README.md) · [实施与验收](../../docs/PLAN.md)

## 界面来源

书架与视觉组件来自 Wenku8 Flutter 固定提交 `e3f82709f562808e66cb6ee0ed5fddad28f4b507`。本地适配、对应源码和许可信息见模块内声明。[视觉源码与许可](assets/licenses/WaterWidget-archive.txt)
