import 'dart:io';
import 'dart:ui' as ui;

import 'package:flutter/material.dart';
import 'package:flutter/rendering.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';

import 'fixtures/legacy/archive_app.dart';

import 'package:flutter_ui/catalog_controller.dart';

import 'fixtures/legacy/shelf_view.dart';

const a = ShelfEntry(id: 'water', title: '慧生活', publisher: '慧生活798');
const b = ShelfEntry(id: 'door', title: '宿舍门禁', publisher: '校园服务');
const c = ShelfEntry(id: 'local', title: '资料夹', publisher: '本地');
const frameKey = ValueKey('captured-app');
final messenger =
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger;

Future<void> layout(WidgetTester tester, Widget child) async {
  tester.view.devicePixelRatio = 2;
  tester.view.physicalSize = const Size(780, 1688);
  tester.view.padding = const FakeViewPadding(top: 76, bottom: 32);
  tester.view.viewPadding = const FakeViewPadding(top: 76, bottom: 32);
  addTearDown(tester.view.resetPadding);
  addTearDown(tester.view.resetViewPadding);
  addTearDown(tester.view.resetPhysicalSize);
  addTearDown(tester.view.resetDevicePixelRatio);
  await tester.pumpWidget(RepaintBoundary(key: frameKey, child: child));
  await tester.pumpAndSettle();
}

Future<void> saveFrame(WidgetTester tester, String name) async {
  final folder = Platform.environment['WW_UI_CAPTURES'];
  if (folder == null) return;
  final boundary = tester.renderObject<RenderRepaintBoundary>(
    find.byKey(frameKey),
  );
  await tester.runAsync(() async {
    final picture = await boundary.toImage(pixelRatio: 2);
    try {
      final bytes = await picture.toByteData(format: ui.ImageByteFormat.png);
      final dir = Directory(folder)..createSync(recursive: true);
      File('${dir.path}/$name.png')
          .writeAsBytesSync(bytes!.buffer.asUint8List());
    } finally {
      picture.dispose();
    }
  });
}

class HostFixture {
  String theme = 'light';
  List<String> favorites = [];
  final opened = <String>[];
  bool reduced = false;
  bool pendingRecharge = false;
  bool includeExternal = false;
  bool externalEnabled = false;
  bool includeCapabilities = false;
  bool externalNetworkGranted = false;
  int capabilityUpdates = 0;
  int imports = 0;
  int githubImports = 0;
  List<Map<String, Object>> modules = [
    {
      'id': 'builtin.water',
      'title': '慧生活',
      'publisher': '慧生活798',
      'code': 'WW-00001',
      'status': '已内置',
      'features': [
        {'id': 'water.start', 'title': '立即取水', 'description': '选择饮水设备，开始或停止取水'},
        {
          'id': 'water.devices',
          'title': '我的设备',
          'description': '添加设备、设置别名与默认设备',
        },
        {'id': 'water.wallet', 'title': '钱包与账单', 'description': '查看余额、充值和待查订单'},
        {'id': 'water.tasks', 'title': '积分任务', 'description': '每日任务、执行进度与积分记录'},
        {'id': 'water.account', 'title': '账户管理'},
      ],
    },
    {
      'id': 'builtin.door',
      'title': '宿舍门禁',
      'publisher': '校园服务',
      'code': 'WW-00002',
      'status': '已内置',
      'features': [
        {'id': 'door.open', 'title': '宿舍开门', 'description': '查看已绑定门锁并进入门禁控制'},
        {'id': 'door.history', 'title': '最近记录', 'description': '查看最近操作的回执和耗时'},
      ],
    },
  ];
  void install() {
    messenger.setMockMethodCallHandler(CatalogController.channel, (call) async {
      final args = call.arguments as Map? ?? {};
      switch (call.method) {
        case 'bootstrap':
          return {
            'books': modules,
            'favorites': favorites,
            'theme': theme,
            'reduced': reduced,
            'water': false,
            'pendingRecharge': pendingRecharge,
            'version': '5.7.0-archive',
          };
        case 'catalog':
          return [
            if (includeExternal)
              {
                'id': 'ext.demo',
                'title': '校园日历',
                'publisher': 'ext.demo',
                'status': externalEnabled ? '已启用' : '已停用',
                'enabled': externalEnabled,
                'wplug': true,
                'code': 'EXT',
                if (includeCapabilities)
                  'capabilities': [
                    {
                      'id': 'host.network.request',
                      'title': '宿主网络请求',
                      'description': '通过宿主网络代理发起请求',
                      'risk': '中',
                      'granted': externalNetworkGranted,
                      'grantable': true,
                    },
                    {
                      'id': 'device.door.unlock',
                      'title': '门禁开锁',
                      'description': '高风险能力',
                      'risk': '极高',
                      'granted': false,
                      'grantable': false,
                    },
                  ],
              },
          ];
        case 'favorites':
          favorites = List<String>.from(args['ids'] as List);
          return null;
        case 'open':
          opened.add(args['id'] as String);
          return null;
        case 'theme':
          theme = args['value'] as String;
          return null;
        case 'motion':
          reduced = args['value'] as bool;
          return null;
        case 'enable':
          externalEnabled = args['value'] as bool;
          return null;
        case 'setCapability':
          capabilityUpdates++;
          externalNetworkGranted = args['granted'] as bool;
          return null;
        case 'import':
          imports++;
          return null;
        case 'importGitHub':
          githubImports++;
          return null;
        case 'watch':
          return null;
        default:
          throw PlatformException(code: 'unhandled', message: call.method);
      }
    });
    addTearDown(
      () => messenger.setMockMethodCallHandler(CatalogController.channel, null),
    );
  }
}

Finder get openBook => find.byKey(const ValueKey('archive-shelf-open'));
Future<void> tap(WidgetTester tester, Finder f) async {
  await tester.ensureVisible(f.first);
  await tester.tap(f.first);
  await tester.pumpAndSettle();
}

Future<void> shelf(
  WidgetTester t,
  List<ShelfEntry> entries, {
  String? focus,
  bool reduced = false,
  ValueChanged<String>? onSelection,
  ValueChanged<String>? onOpen,
  VoidCallback? manage,
}) => layout(
  t,
  MaterialApp(
    home: Scaffold(
      body: MediaQuery(
        data: MediaQueryData(disableAnimations: reduced),
        child: SingleChildScrollView(
          child: ShelfView(
            entries: entries,
            focusedId: focus,
            onFocusedChange: onSelection,
            onOpen: (book, _) => onOpen?.call(book.id),
            onManage: manage ?? () {},
          ),
        ),
      ),
    ),
  ),
);

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();
  setUpAll(() async {
    final fonts = FontLoader('Source Han Serif')
      ..addFont(rootBundle.load('assets/fonts/SourceHanSerifCN-Regular.otf'))
      ..addFont(rootBundle.load('assets/fonts/SourceHanSerifCN-Bold.otf'));
    await fonts.load();
    final mono = FontLoader('Archive Mono')
      ..addFont(rootBundle.load('assets/fonts/IBMPlexMono-Regular.ttf'));
    await mono.load();
    final icons = FontLoader('packages/cupertino_icons/CupertinoIcons')
      ..addFont(
        rootBundle.load('packages/cupertino_icons/assets/CupertinoIcons.ttf'),
      );
    await icons.load();
    final material = FontLoader('MaterialIcons')
      ..addFont(rootBundle.load('fonts/MaterialIcons-Regular.otf'));
    await material.load();
  });

  test('upstream shelf equations at a 390 logical-pixel viewport', () {
    expect(ShelfGeometry.spineFor(390), closeTo(16.77, .001));
    expect(ShelfGeometry.coverFor(390), closeTo(124.8, .001));
    expect(ShelfGeometry.pitchFor(390), closeTo(27.77, .001));
  });
  testWidgets('empty shelf keeps install entry available', (t) async {
    var hit = false;
    await shelf(t, [], manage: () => hit = true);
    await tap(t, find.text('添加插件'));
    expect(hit, isTrue);
  });
  testWidgets('single book is never duplicated and opens exactly once', (
    t,
  ) async {
    final calls = <String>[];
    await shelf(t, [a, a], onOpen: calls.add);
    expect(find.byTooltip('下一份档案'), findsNothing);
    await tap(t, openBook);
    expect(calls, ['water']);
  });
  testWidgets(
    'previous and next snap, wrap and never execute a business action',
    (t) async {
      final focus = <String>[], opens = <String>[];
      await shelf(t, [a, b, c], onSelection: focus.add, onOpen: opens.add);
      expect(
        find.descendant(of: openBook, matching: find.text('慧生活')),
        findsOneWidget,
      );
      await tap(t, find.byTooltip('上一份档案'));
      expect(focus.last, 'local');
      await tap(t, find.byTooltip('下一份档案'));
      expect(focus.last, 'water');
      expect(opens, isEmpty);
    },
  );
  testWidgets('reduced motion and external focus target the same plugin', (
    t,
  ) async {
    final calls = <String>[];
    await shelf(t, [a, b], focus: b.id, reduced: true, onOpen: calls.add);
    await tap(t, openBook);
    expect(calls, [b.id]);
  });
  testWidgets('horizontal swiping moves focus without opening a route', (
    t,
  ) async {
    final calls = <String>[], changes = <String>[];
    await shelf(t, [a, b, c], onOpen: calls.add, onSelection: changes.add);
    await t.drag(
      find.byKey(const ValueKey('archive-file-carousel')),
      const Offset(-83, 0),
    );
    await t.pumpAndSettle();
    expect(changes, isNotEmpty);
    expect(calls, isEmpty);
  });
  testWidgets('reordering live data keeps the focused business identity', (
    t,
  ) async {
    final books = ValueNotifier([a, b, c]);
    addTearDown(books.dispose);
    final calls = <String>[];
    await layout(
      t,
      MaterialApp(
        home: Scaffold(
          body: ValueListenableBuilder(
            valueListenable: books,
            builder: (context, items, _) => ShelfView(
              entries: items,
              onOpen: (e, _) => calls.add(e.id),
              onManage: () {},
            ),
          ),
        ),
      ),
    );
    await tap(t, find.byTooltip('下一份档案'));
    books.value = [c, a, b];
    await t.pumpAndSettle();
    await tap(t, openBook);
    expect(calls, [b.id]);
  });
  testWidgets('real shell loads the two builtin volumes, light and dark', (
    t,
  ) async {
    final host = HostFixture()..install();
    await layout(t, const ArchiveApp());
    expect(openBook, findsOneWidget);
    expect(find.text('首页'), findsNothing);
    expect(host.opened, isEmpty);
    await saveFrame(t, '01-shelf-light');
    host.theme = 'dark';
    t.binding.handleAppLifecycleStateChanged(AppLifecycleState.paused);
    t.binding.handleAppLifecycleStateChanged(AppLifecycleState.resumed);
    await t.pumpAndSettle();
    expect(Theme.of(t.element(openBook)).brightness, Brightness.dark);
    await saveFrame(t, '04-shelf-dark');
  });
  testWidgets(
    'open, bookmark, return, remove last favorite and restore two tabs',
    (t) async {
      final host = HostFixture()..install();
      await layout(t, const ArchiveApp());
      await tap(t, openBook);
      expect(find.text('服务目录'), findsOneWidget);
      expect(host.opened, isEmpty);
      await saveFrame(t, '02-water-plugin');
      await tap(t, find.byTooltip('收藏钱包与账单'));
      expect(host.favorites, ['builtin.water|water.wallet']);
      await tap(t, find.text('钱包与账单'));
      expect(host.opened, ['water.wallet']);
      await tap(t, find.byTooltip('返回'));
      await tap(t, find.text('首页').last);
      expect(find.text('常用'), findsOneWidget);
      await saveFrame(t, '05-home');
      await tap(t, find.byTooltip('管理常用项'));
      await tap(t, find.text('移除收藏'));
      expect(host.favorites, isEmpty);
      expect(openBook, findsOneWidget);
    },
  );
  testWidgets(
    'door opens its correct feature page only after an explicit selection',
    (t) async {
      final host = HostFixture()..install();
      await layout(t, const ArchiveApp());
      await tap(t, find.byTooltip('下一份档案'));
      await tap(t, openBook);
      expect(host.opened, isEmpty);
      expect(find.text('电量'), findsNothing);
      expect(find.text('绑定状态'), findsNothing);
      await saveFrame(t, '06-door-plugin');
      for (final pair in [('宿舍开门', 'door.open'), ('最近记录', 'door.history')]) {
        await tap(t, find.text(pair.$1));
        expect(host.opened.last, pair.$2);
      }
      await tap(t, find.byTooltip('返回'));
      expect(
        find.descendant(of: openBook, matching: find.text('宿舍门禁')),
        findsOneWidget,
      );
    },
  );
  testWidgets('profile contains only appearance and about controls', (t) async {
    final host = HostFixture()..install();
    await layout(t, const ArchiveApp());
    await tap(t, find.text('我的').last);
    expect(find.text('显示偏好'), findsOneWidget);
    await saveFrame(t, '03-profile');
    await tap(t, find.byType(Switch));
    expect(host.reduced, isTrue);
    for (final text in ['账号管理', '登录与验证', '积分与消费记录', '业务设置', '账户与服务']) {
      expect(find.text(text), findsNothing);
    }
    expect(find.text('开源许可'), findsOneWidget);
    expect(host.opened, isEmpty);
  });
  testWidgets('water service rows keep actions and show only contextual copy', (
    t,
  ) async {
    final host = HostFixture()
      ..pendingRecharge = true
      ..install();
    await layout(t, const ArchiveApp());
    await tap(t, openBook);
    expect(find.text('选择饮水设备，开始或停止取水'), findsNothing);
    expect(find.text('01 / CONTENTS'), findsNothing);
    expect(find.text('待查订单'), findsOneWidget);
    await tap(t, find.text('账户管理'));
    expect(host.opened, ['water.account']);
  });

  testWidgets('narrow detail at large text retains route labels and back', (
    t,
  ) async {
    final host = HostFixture()..install();
    await layout(t, const ArchiveApp());
    t.view.physicalSize = const Size(640, 1280);
    t.platformDispatcher.textScaleFactorTestValue = 1.6;
    addTearDown(t.platformDispatcher.clearTextScaleFactorTestValue);
    await t.pumpAndSettle();
    await tap(t, openBook);
    await tap(t, find.text('账户管理'));
    expect(host.opened, ['water.account']);
    expect(t.takeException(), isNull);
    await tap(t, find.byTooltip('返回'));
    expect(openBook, findsOneWidget);
  });

  testWidgets(
    'directory supports discovery, enable, search and document import',
    (t) async {
      final host = HostFixture()
        ..includeExternal = true
        ..install();
      await layout(t, const ArchiveApp());
      await tap(t, find.byTooltip('管理插件'));
      expect(find.text('校园日历'), findsOneWidget);
      await tap(
        t,
        find.descendant(
          of: find.byKey(const ValueKey('plugin-ext.demo')),
          matching: find.byType(Switch),
        ),
      );
      expect(host.externalEnabled, isTrue);
      await t.enterText(find.byType(TextField), '日历');
      await t.pumpAndSettle();
      expect(find.text('慧生活'), findsNothing);
      expect(find.text('校园日历'), findsOneWidget);
      await tap(t, find.text('本地导入'));
      expect(host.imports, 1);
      await tap(t, find.text('GitHub 导入'));
      await t.enterText(
        find.widgetWithText(TextField, 'GitHub 链接'),
        'https://github.com/example/campus-calendar',
      );
      await tap(t, find.text('继续'));
      expect(host.githubImports, 1);
    },
  );
  testWidgets(
    'plugin detail shows host capabilities and blocks dangerous requests',
    (t) async {
      final host = HostFixture()
        ..includeExternal = true
        ..includeCapabilities = true
        ..install();
      await layout(t, const ArchiveApp());
      await tap(t, find.byTooltip('管理插件'));
      await tap(t, find.text('校园日历'));
      expect(find.text('插件能力与权限'), findsOneWidget);
      expect(find.text('宿主网络请求'), findsOneWidget);
      expect(find.text('门禁开锁'), findsOneWidget);
      expect(find.text('禁止授权'), findsOneWidget);
      await tap(t, find.byType(Switch));
      expect(host.externalNetworkGranted, isTrue);
      expect(host.capabilityUpdates, 1);
      expect(t.takeException(), isNull);
    },
  );

  testWidgets(
    'persisted favorite restores home and links directly to its business page',
    (t) async {
      final host = HostFixture()
        ..favorites = ['builtin.water|water.wallet']
        ..install();
      await layout(t, const ArchiveApp());
      expect(find.text('常用'), findsOneWidget);
      await tap(t, find.text('钱包与账单'));
      expect(host.opened, ['water.wallet']);
    },
  );
}
