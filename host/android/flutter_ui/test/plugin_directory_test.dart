import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:flutter_ui/catalog_controller.dart';
import 'package:flutter_ui/observatory/observatory.dart';

import 'fixtures/directory_catalog.dart';

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();
  late DirectoryCatalog data;
  late List<String> changes;
  late List<String> reads;
  final messenger =
      TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger;

  setUp(() {
    data = DirectoryCatalog();
    changes = [];
    reads = [];
    messenger.setMockMethodCallHandler(CatalogController.channel, (call) async {
      final args = call.arguments as Map? ?? {};
      switch (call.method) {
        case 'bootstrap':
          return {'books': [], 'reduced': true, 'favorites': []};
        case 'catalog':
          return data.all;
        case 'dockRead':
          return '{"order":["stars","mine","xiqueer/timetable"]}';
        case 'observatorySessions':
          final on = !data.disabled.contains('builtin.xiqueer');
          return {
            'xiqueer': on,
            'owners': {'xiqueer': on ? 'active' : null},
          };
        case 'observatoryFeature':
          reads.add(args['route'] as String);
          return {'value': '学期', 'rows': []};
        case 'enable':
          final id = args['id'] as String;
          changes.add(id);
          if (args['value'] == true) {
            data.disabled.remove(id);
          } else {
            data.disabled.add(id);
          }
          return null;
        case 'wplug.remove':
          data.removed.add(args['id'] as String);
          return null;
        case 'wplug.restore':
          data.removed.remove(args['id'] as String);
          return null;
        default:
          return null;
      }
    });
  });
  tearDown(
    () => messenger.setMockMethodCallHandler(CatalogController.channel, null),
  );

  Future<void> tap(WidgetTester t, Finder f) async {
    await t.ensureVisible(f);
    await t.pump();
    await t.tap(f);
    await t.pumpAndSettle();
  }

  Future<void> open(WidgetTester t, {double width = 400}) async {
    t.view.devicePixelRatio = 1;
    t.view.physicalSize = Size(width, 890);
    addTearDown(t.view.resetPhysicalSize);
    addTearDown(t.view.resetDevicePixelRatio);
    await t.pumpWidget(const ObservatoryApp());
    await t.pumpAndSettle();
    await tap(t, find.byKey(const ValueKey('dock-mine')));
    await tap(t, find.widgetWithText(InkWell, '管理'));
  }

  Finder toggle(String id) => find.descendant(
    of: find.byKey(ValueKey('plugin-$id')),
    matching: find.byType(Switch),
  );

  testWidgets(
    'each of the five aligned plugins can be removed and installed again',
    (t) async {
      await open(t);
      expect(find.text('官方插件'), findsOneWidget);
      expect(find.text('已导入插件'), findsNothing);
      expect(find.byType(Switch), findsNWidgets(5));
      expect(find.text('已启用'), findsNWidgets(5));
      expect(find.text('到梦空间'), findsOneWidget);
      expect(find.text('宿舍门禁'), findsNothing);
      final names = ['慧生活', '一休门锁', '喜鹊儿', '蔚来校园', '到梦空间'];
      final positions = [
        for (final name in names) t.getCenter(find.byTooltip('管理$name')),
      ];
      expect(positions.map((p) => p.dx).toSet(), hasLength(1));
      for (var i = 1; i < positions.length; i++) {
        expect(positions[i].dy, greaterThan(positions[i - 1].dy));
      }
      for (final name in names) {
        await tap(t, find.byTooltip('管理$name'));
        expect(find.text('管理旧版扩展'), findsNothing);
        expect(find.text('从文件更新'), findsOneWidget);
        await tap(t, find.text('移除插件'));
        await tap(t, find.text('移除'));
        expect(data.removed, hasLength(1));
        expect(find.byType(Switch), findsNWidgets(4));
        await tap(t, find.text('重新安装'));
        expect(data.removed, isEmpty);
        expect(find.byType(Switch), findsNWidgets(5));
      }
      await t.pumpWidget(const SizedBox());
    },
  );

  testWidgets(
    'disabled timetable survives restart and resumes reading only after re-enable',
    (t) async {
      await open(t);
      await tap(t, toggle('builtin.xiqueer'));
      expect(find.text('已停用'), findsOneWidget);
      await t.pumpWidget(const SizedBox());
      await t.pumpWidget(const ObservatoryApp());
      await t.pumpAndSettle();
      final timetable = find.byKey(const ValueKey('dock-xiqueer/timetable'));
      await tap(t, timetable);
      expect(find.text('管理插件'), findsOneWidget);
      expect(reads, isEmpty);
      await tap(t, find.text('管理插件'));
      await tap(t, toggle('builtin.xiqueer'));
      await t.binding.handlePopRoute();
      await t.pumpAndSettle();
      expect(reads, ['xiqueer/timetable']);
      expect(find.text('管理插件'), findsNothing);
      await t.pumpWidget(const SizedBox());
    },
  );

  testWidgets(
    'compact screen supports package ID search and has no legacy duplicates',
    (t) async {
      await open(t, width: 320);
      final input = find.byType(TextField);
      await t.enterText(input, 'builtin.daomeng');
      await t.pumpAndSettle();
      expect(find.text('到梦空间'), findsOneWidget);
      await t.enterText(input, 'org.waterwidget.daomeng');
      await t.pumpAndSettle();
      expect(find.text('没有匹配的插件'), findsOneWidget);
      await t.enterText(input, '到梦');
      await t.pumpAndSettle();
      expect(find.byType(Switch), findsOneWidget);
      await t.pumpWidget(const SizedBox());
    },
  );
  testWidgets(
    'management is reachable above the fold and filtering keeps both imports',
    (t) async {
      t.view.devicePixelRatio = 1;
      t.view.physicalSize = const Size(320, 680);
      addTearDown(t.view.resetPhysicalSize);
      addTearDown(t.view.resetDevicePixelRatio);
      await t.pumpWidget(const ObservatoryApp());
      await t.pumpAndSettle();
      expect(find.text('插件管理').hitTestable(), findsOneWidget);
      await tap(t, find.text('插件管理'));
      await t.enterText(find.byType(TextField), '到梦');
      await t.pumpAndSettle();
      expect(find.byType(Switch), findsOneWidget);
      expect(find.text('本地导入'), findsOneWidget);
      expect(find.text('GitHub 导入'), findsOneWidget);
      await tap(t, find.byTooltip('清除搜索'));
      expect(find.byType(Switch), findsNWidgets(5));
      await t.binding.handlePopRoute();
      await t.pumpAndSettle();
      await tap(t, find.byKey(const ValueKey('dock-mine')));
      expect(find.text('管理').hitTestable(), findsOneWidget);
      await t.pumpWidget(const SizedBox());
    },
  );
}
