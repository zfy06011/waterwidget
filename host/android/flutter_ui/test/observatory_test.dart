import 'dart:convert';

import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:flutter_ui/observatory/catalog.dart';
import 'package:flutter_ui/observatory/observatory.dart';
import 'package:flutter_ui/star_field_motion.dart' show DockOrbitPainter;

const channel = MethodChannel('waterwidget/archive');
void main() {
  TestWidgetsFlutterBinding.ensureInitialized();
  String? saved;
  late List<MethodCall> calls;
  bool signedIn = false, reduced = false, lowPower = false;
  bool campusEnabled = true;
  bool takingWater = false;
  int notices = 0, overlappingCourses = 0;
  String theme = 'light';
  bool schoolClock = false;
  DateTime? testTime;
  setUp(() {
    saved = null;
    calls = [];
    signedIn = false;
    schoolClock = false;
    testTime = null;
    reduced = false;
    lowPower = false;
    campusEnabled = true;
    takingWater = false;
    notices = 0;
    overlappingCourses = 0;
    theme = 'light';
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(channel, (call) async {
          calls.add(call);
          switch (call.method) {
            case 'bootstrap':
              return {
                'books': [],
                'favorites': [],
                'theme': theme,
                'snapshot': {
                  'hasAppToken': signedIn,
                  'hostOwners': {'water': 'water-owner', 'door': 'door-owner'},
                  'door': {'bound': signedIn},
                  if (takingWater)
                    'session': {'device': '测试饮水机', 'starting': false},
                },
                'reduced': reduced,
                'starPower': lowPower,
              };
            case 'catalog':
              return [
                for (final id in [
                  'water',
                  'door',
                  'weilai',
                  'xiqueer',
                  'daomeng',
                ])
                  {
                    'id': 'builtin.$id',
                    'title': id,
                    'publisher': 'WaterWidget',
                    'status': '已启用',
                    'code': 'EXT',
                    'enabled': id != 'weilai' || campusEnabled,
                    'wplug': true,
                    'features': [],
                  },
              ];
            case 'observatorySessions':
              return {
                'xiqueer': signedIn,
                'weilai': signedIn,
                'daomeng': signedIn,
              };
            case 'dockRead':
              return saved;
            case 'dockSave':
              saved = call.arguments['value'] as String;
              return null;
            case 'observatoryFeature':
              if (call.arguments['route'] == 'xiqueer/schedule' &&
                  schoolClock) {
                return {
                  'rows': [
                    {'title': '第1节', 'value': '08:30–09:15'},
                    {'title': '第2节', 'value': '09:20–10:05'},
                    {'title': '第6节', 'value': '13:30–14:15'},
                    {'title': '第7节', 'value': '14:20–15:05'},
                  ],
                };
              }
              if (call.arguments['route'] == 'xiqueer/timetable') {
                final week = call.arguments['week'] as int;
                return {
                  'loggedIn': true,
                  'value': '第 ${week == 0 ? 12 : week} 周',
                  'week': week == 0 ? '12' : week,
                  'caption': '2026-11-30',
                  'rows': [
                    {'title': '下午课', 'day': '1', 'start': '6', 'end': '7'},
                    {'title': '早课', 'day': '1', 'start': '1', 'end': '2'},
                    {'title': '跨界课程', 'day': 2, 'start': 25, 'end': 26},
                    {'title': '未安排课程', 'day': 0, 'start': 0},
                    for (var i = 0; i < overlappingCourses; i++)
                      {
                        'title': '重叠课程 $i',
                        'day': 1,
                        'start': 1,
                        'end': 2,
                        'note': '实验楼 $i',
                        1: '忽略无效字段',
                      },
                  ],
                };
              }
              if (call.arguments['route'] == 'xiqueer/messages') {
                return {
                  'loggedIn': true,
                  'section': '通知列表',
                  'rows': [
                    for (var i = 1; i <= notices; i++)
                      {'title': '通知第 $i 条', 'value': '内容'},
                  ],
                };
              }
              return {
                'loggedIn': true,
                'value': '教务返回值',
                'section': '成绩明细',
                'rows': [
                  {'title': '接口返回课程', 'value': '88'},
                ],
              };
            default:
              return null;
          }
        });
  });
  tearDown(
    () => TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(channel, null),
  );
  Future<void> draw(WidgetTester t, [int ms = 650]) async {
    await t.pump();
    await t.pump(Duration(milliseconds: ms));
    await t.pump();
  }

  Future<void> launch(WidgetTester t, {double width = 390}) async {
    t.view.devicePixelRatio = 1;
    t.view.physicalSize = Size(width, 844);
    addTearDown(t.view.resetPhysicalSize);
    addTearDown(t.view.resetDevicePixelRatio);
    await t.pumpWidget(
      ObservatoryApp(timetableClock: testTime == null ? null : () => testTime!),
    );
    await draw(t);
  }

  Future<void> press(WidgetTester t, Finder f) async {
    await t.ensureVisible(f.first);
    await t.tap(f.first);
    await draw(t);
  }

  Finder tab(String id) => find.byKey(ValueKey('dock-$id'));
  final dockFlight = find.byKey(const ValueKey('dynamic-dock-flight'));
  final dockPlate = find.byKey(const ValueKey('dynamic-plate'));
  final dockEntrance = find.byKey(const ValueKey('dock-page-entrance'));
  Offset starHead(WidgetTester t) {
    final painter =
        t.widget<CustomPaint>(dockFlight).painter! as DockOrbitPainter;
    return painter.headAt(t.getSize(dockFlight));
  }

  Finder grab(String id) =>
      find.byWidgetPredicate((w) => w is Draggable<String> && w.data == id);
  Future<void> drag(WidgetTester t, String id) async {
    final f = grab(id);
    await t.ensureVisible(f);
    final gesture = await t.startGesture(t.getCenter(f));
    await t.pump(const Duration(milliseconds: 261));
    await gesture.moveBy(const Offset(0, 21));
    await t.pump();
    await gesture.moveTo(t.getCenter(tab('mine')));
    await t.pump();
    await gesture.up();
    await draw(t);
  }

  testWidgets(
    'plugin and feature drops persist, reject duplicates and enforce five total slots',
    (t) async {
      await launch(t);
      expect(find.text('官方插件'), findsOneWidget);
      await drag(t, 'water');
      expect(tab('water'), findsOneWidget);
      await drag(t, 'water');
      expect(jsonDecode(saved!)['order'], ['stars', 'mine', 'water']);
      await press(t, tab('water'));
      await drag(t, 'water/wallet');
      expect(tab('water/wallet'), findsOneWidget);
      await drag(t, 'water/start');
      await drag(t, 'water/devices');
      expect(jsonDecode(saved!)['order'], [
        'stars',
        'mine',
        'water',
        'water/wallet',
        'water/start',
      ]);
      await press(t, tab('water/wallet'));
      expect(find.text('登录慧生活'), findsOneWidget);
      await t.pumpWidget(const SizedBox());
      await t.pump();
      await t.pumpWidget(const ObservatoryApp());
      await draw(t);
      expect(tab('water/wallet'), findsOneWidget);
      await press(t, tab('mine'));
      await press(t, find.byTooltip('上移钱包与账单'));
      expect(jsonDecode(saved!)['order'], [
        'stars',
        'mine',
        'water/wallet',
        'water',
        'water/start',
      ]);
      await press(t, find.byTooltip('移除钱包与账单'));
      expect(tab('water/wallet'), findsNothing);
      await press(t, find.text('恢复默认'));
      expect(jsonDecode(saved!)['order'], ['stars', 'mine']);
      expect(t.takeException(), isNull);
      await t.pumpWidget(const SizedBox());
    },
  );
  testWidgets(
    'v46 board compresses before travel and reverses from the current shape',
    (t) async {
      await launch(t);
      final marker = dockPlate;
      final start = t.getCenter(marker).dx;
      final initialSize = t.getRect(marker).size;
      await t.tap(tab('mine'));
      await t.pump();
      await t.pump(const Duration(milliseconds: 81));
      expect(find.text('官方插件').hitTestable(), findsOneWidget);
      await t.pump(const Duration(milliseconds: 1));
      await t.pump();
      expect(find.text('夜间模式').hitTestable(), findsOneWidget);
      expect(t.widget<Opacity>(dockEntrance).opacity, closeTo(.88, .01));
      await t.pump(const Duration(milliseconds: 111));
      expect(t.getCenter(marker).dx, closeTo(start, 1));
      expect(t.getRect(marker).width, lessThan(initialSize.width));
      await t.pump(const Duration(milliseconds: 62));
      expect(t.getRect(marker).width, closeTo(initialSize.width * .82, 1));
      expect(t.getRect(marker).height, closeTo(initialSize.height * .78, 1));
      final mid = t.getCenter(marker).dx;
      expect(mid, greaterThan(start + 5));
      final head = starHead(t);
      await t.tap(tab('stars'));
      await t.pump();
      expect((starHead(t) - head).distance, lessThan(.1));
      expect(t.getCenter(marker).dx, closeTo(mid, .5));
      await draw(t, 81);
      final before = t.getRect(marker);
      final beforeBorder =
          (t.widget<DecoratedBox>(marker).decoration as BoxDecoration)
              .borderRadius!;
      await draw(t, 1);
      final after = t.getRect(marker);
      final afterBorder =
          (t.widget<DecoratedBox>(marker).decoration as BoxDecoration)
              .borderRadius!;
      expect((after.center - before.center).distance, lessThan(2));
      expect(after.width, closeTo(before.width, 1));
      expect(
        (afterBorder as BorderRadius).topLeft.x,
        closeTo((beforeBorder as BorderRadius).topLeft.x, 1),
      );
      await draw(t, 510);
      expect(t.getCenter(marker).dx, closeTo(start, .2));
      await t.pumpWidget(const SizedBox());
    },
  );

  testWidgets(
    'three rapid taps fly from the last head and commit only the final page',
    (t) async {
      saved = jsonEncode({
        'order': ['stars', 'mine', 'weilai/devices'],
      });
      await launch(t);
      await t.tap(tab('mine'));
      await t.pump();
      await t.pump(const Duration(milliseconds: 35));
      final firstHead = starHead(t);
      await t.tap(tab('weilai/devices'));
      await t.pump();
      expect((starHead(t) - firstHead).distance, lessThan(.1));
      await t.pump(const Duration(milliseconds: 25));
      final secondHead = starHead(t);
      await t.tap(tab('mine'));
      await t.pump();
      expect((starHead(t) - secondHead).distance, lessThan(.1));
      await t.pump(const Duration(milliseconds: 81));
      expect(find.text('官方插件').hitTestable(), findsOneWidget);
      expect(find.text('登录蔚来校园'), findsNothing);
      await draw(t, 1);
      expect(find.text('夜间模式').hitTestable(), findsOneWidget);
      await draw(t, 268);
      final beforeLanding =
          t.widget<CustomPaint>(dockFlight).painter! as DockOrbitPainter;
      expect(beforeLanding.progress, lessThan(1));
      expect(t.widget<Opacity>(dockEntrance).opacity, closeTo(1, .001));
      await draw(t, 150);
      final landed =
          t.widget<CustomPaint>(dockFlight).painter! as DockOrbitPainter;
      expect(landed.progress, 1);
      expect(find.text('夜间模式').hitTestable(), findsOneWidget);
      expect(t.takeException(), isNull);
      await t.pumpWidget(const SizedBox());
    },
  );

  testWidgets(
    'returning to the selected plugin from its feature still hands off at 82 ms',
    (t) async {
      saved = jsonEncode({
        'order': ['stars', 'mine', 'water'],
      });
      await launch(t);
      await press(t, tab('water'));
      await press(t, find.text('账户管理'));
      expect(find.text('登录慧生活').hitTestable(), findsOneWidget);
      await t.tap(tab('water'));
      await t.pump();
      await t.pump(const Duration(milliseconds: 81));
      expect(find.text('登录慧生活').hitTestable(), findsOneWidget);
      await draw(t, 1);
      expect(find.text('星图档案').hitTestable(), findsOneWidget);
      expect(t.widget<Opacity>(dockEntrance).opacity, closeTo(.88, .01));
      await t.pumpWidget(const SizedBox());
    },
  );
  testWidgets(
    'all 36 signed-out destinations open to the matching empty state',
    (t) async {
      expect(starPlugins.expand((p) => p.features).length, 36);
      for (final p in starPlugins) {
        for (final f in p.features) {
          final route = '${p.id}/${f.id}';
          saved = jsonEncode({
            'order': ['stars', 'mine', route],
          });
          await t.pumpWidget(const SizedBox());
          await t.pump();
          await t.pumpWidget(const ObservatoryApp());
          await draw(t);
          await press(t, tab(route));
          expect(find.text(f.title), findsWidgets, reason: route);
          expect(
            find.text(p.id == 'door' ? '登录并绑定' : '登录${p.name}'),
            findsOneWidget,
            reason: route,
          );
          expect(t.takeException(), isNull, reason: route);
        }
      }
      expect(calls.where((e) => e.method == 'observatoryFeature'), isEmpty);
      await t.pumpWidget(const SizedBox());
    },
  );
  testWidgets(
    'logged-in academic page renders plugin output and opens its row',
    (t) async {
      signedIn = true;
      saved = jsonEncode({
        'order': ['stars', 'mine', 'xiqueer/grades'],
      });
      await launch(t);
      await press(t, tab('xiqueer/grades'));
      expect(find.text('接口返回课程'), findsOneWidget);
      expect(find.text('88'), findsOneWidget);
      await press(t, find.text('接口返回课程'));
      expect(find.text('课程详情'), findsOneWidget);
      expect(
        calls.where(
          (e) =>
              e.method == 'observatoryFeature' &&
              e.arguments['route'] == 'xiqueer/grades',
        ),
        isNotEmpty,
      );
      await t.pumpWidget(const SizedBox());
    },
  );
  for (final width in [320.0, 390.0, 768.0, 1280.0]) {
    testWidgets('layout at $width dp supports five tabs and search', (t) async {
      saved = jsonEncode({
        'order': ['stars', 'mine', 'door', 'daomeng', 'xiqueer/timetable'],
      });
      await launch(t, width: width);
      expect(tab('daomeng'), findsOneWidget);
      await t.enterText(find.byType(TextField), '学业成绩');
      await draw(t);
      expect(find.text('1 项匹配'), findsOneWidget);
      await press(
        t,
        find.byKey(const ValueKey('search-result:xiqueer/grades')),
      );
      expect(find.text('登录喜鹊儿'), findsOneWidget);
      expect(t.takeException(), isNull);
      await t.pumpWidget(const SizedBox());
    });
  }
  testWidgets('home starts with search and keeps plugin status on large text', (
    t,
  ) async {
    signedIn = true;
    campusEnabled = false;
    t.platformDispatcher.textScaleFactorTestValue = 2;
    addTearDown(t.platformDispatcher.clearTextScaleFactorTestValue);
    await launch(t, width: 320);
    final search = find.byType(TextField);
    expect(search.hitTestable(), findsOneWidget);
    expect(t.getTopLeft(search).dy, lessThan(80));
    expect(find.text('校园服务中枢'), findsNothing);
    expect(find.bySemanticsLabel('切换深浅主题').hitTestable(), findsOneWidget);
    expect(find.text('常用'), findsNothing);
    expect(find.text('已停用'), findsOneWidget);
    expect(find.text('五个插件均已就绪，可直接进入操作。'), findsNothing);
    await press(t, find.bySemanticsLabel('切换深浅主题'));
    expect(Theme.of(t.element(search)).brightness, Brightness.dark);
    expect(t.takeException(), isNull);
    await t.pumpWidget(const SizedBox());
  });

  testWidgets('planet and card stay in sync through a fast reversal', (
    t,
  ) async {
    await launch(t);
    final section = find.byKey(const ValueKey('star-expansion:water'));
    final cardTitle = find.text('慧生活').hitTestable().first;
    final focus = find
        .descendant(
          of: find.byWidgetPredicate(
            (w) => w is Hero && w.tag == 'globe:water',
          ),
          matching: find.byType(FadeTransition),
        )
        .last;
    double focusOpacity() => t.widget<FadeTransition>(focus).opacity.value;

    expect(focusOpacity(), 0);
    await t.tap(cardTitle);
    await t.pump();
    await t.pump(const Duration(milliseconds: 45));
    final height = t.getSize(section).height;
    final opacity = focusOpacity();
    expect(height, greaterThan(0));
    expect(opacity, inExclusiveRange(0.0, 1.0));
    expect(find.text('查看全部功能').hitTestable(), findsNothing);
    await t.tap(cardTitle);
    await t.pump();
    expect(t.getSize(section).height, closeTo(height, 1));
    expect(focusOpacity(), closeTo(opacity, .001));
    await t.pump(const Duration(milliseconds: 12));
    expect(focusOpacity(), greaterThan(opacity));
    expect(
      t.getSize(section).height / focusOpacity(),
      closeTo(height / opacity, 1),
    );
    await t.pump(const Duration(milliseconds: 400));
    expect(section, findsNothing);
    expect(focusOpacity(), 0);
    expect(t.takeException(), isNull);
    await t.pumpWidget(const SizedBox());
  });

  testWidgets('plugin and feature transitions have distinct shared flights', (
    t,
  ) async {
    await launch(t);
    final wake = find.byKey(const ValueKey('shared-element-wake'));
    await press(t, find.text('慧生活').hitTestable());
    await t.tap(find.text('查看全部功能').hitTestable());
    await t.pump();
    await t.pump(const Duration(milliseconds: 120));
    expect(wake, findsOneWidget);
    final atlas = find.text('星图档案').hitTestable();
    expect(
      ModalRoute.of(t.element(atlas))!.transitionDuration.inMilliseconds,
      610,
    );
    await draw(t);
    expect(wake, findsNothing);
    final feature = find.text('账户管理').first;
    await t.ensureVisible(feature);
    await t.pump();
    await t.tap(feature);
    await t.pump();
    await t.pump(const Duration(milliseconds: 120));
    expect(wake, findsOneWidget);
    final heading = find.text('账户管理').hitTestable();
    expect(
      ModalRoute.of(t.element(heading))!.transitionDuration.inMilliseconds,
      460,
    );
    await draw(t);
    expect(wake, findsNothing);
    expect(find.text('登录慧生活').hitTestable(), findsOneWidget);
    await t.binding.handlePopRoute();
    await t.pump();
    await t.pump(const Duration(milliseconds: 120));
    expect(wake, findsOneWidget);
    await draw(t);
    expect(find.text('账户管理').hitTestable(), findsOneWidget);
    await t.ensureVisible(find.text('星图档案'));
    await t.pump();
    await t.binding.handlePopRoute();
    await t.pump();
    await t.pump(const Duration(milliseconds: 120));
    expect(wake, findsOneWidget);
    await draw(t);
    expect(find.text('查看全部功能').hitTestable(), findsOneWidget);
    expect(t.takeException(), isNull);
    await t.pumpWidget(const SizedBox());
  });

  testWidgets(
    'timetable reads school hours once and switches day and night without fetching again',
    (t) async {
      signedIn = true;
      reduced = true;
      schoolClock = true;
      testTime = DateTime(2026, 11, 30, 8, 5);
      saved = jsonEncode({
        'order': ['stars', 'mine', 'xiqueer/timetable'],
      });
      await launch(t);
      await press(t, tab('xiqueer/timetable'));
      expect(find.text('下一节 · 25 分钟后'), findsOneWidget);
      expect(find.byKey(const ValueKey('calendar-day-7')), findsNothing);
      testTime = DateTime(2026, 11, 30, 8, 6);
      await t.pump(const Duration(minutes: 1));
      expect(find.text('下一节 · 24 分钟后'), findsOneWidget);
      await press(t, find.text('显示周末'));
      await press(t, find.byKey(const ValueKey('calendar-day-7')));
      expect(find.text('这天没有课'), findsOneWidget);
      await press(t, find.byKey(const ValueKey('calendar-day-1')));
      expect(find.text('今日课程'), findsOneWidget);
      expect(find.text('空档 3 小时 25 分钟'), findsOneWidget);
      await press(t, find.bySemanticsLabel('切换深浅主题'));
      expect(find.text('今日课程'), findsOneWidget);
      await press(t, find.text('早课'));
      expect(find.text('08:30–10:05'), findsOneWidget);
      await t.binding.handlePopRoute();
      await draw(t);
      expect(find.text('课程详情'), findsNothing);
      expect(find.text('今日课程'), findsOneWidget);
      expect(
        calls
            .where((c) => c.method == 'observatoryFeature')
            .map((c) => c.arguments['route']),
        orderedEquals(['xiqueer/timetable', 'xiqueer/schedule']),
      );
      await t.pumpWidget(const SizedBox());
    },
  );
  testWidgets('timetable shows one week label and can turn and refresh it', (
    t,
  ) async {
    testTime = DateTime(2026, 12, 2, 9, 45);
    signedIn = true;
    reduced = true;
    saved = jsonEncode({
      'order': ['stars', 'mine', 'xiqueer/timetable'],
    });
    t.platformDispatcher.textScaleFactorTestValue = 1.5;
    addTearDown(t.platformDispatcher.clearTextScaleFactorTestValue);
    await launch(t, width: 320);
    await press(t, tab('xiqueer/timetable'));
    expect(find.text('第 12 周'), findsOneWidget);
    final monday = find.byKey(const ValueKey('calendar-day-1'));
    expect(monday, findsOneWidget);
    expect(find.byKey(const ValueKey('slot-1-1')), findsOneWidget);
    expect(
      t.getTopLeft(find.byKey(const ValueKey('slot-1-1'))).dy,
      lessThan(t.getTopLeft(find.byKey(const ValueKey('slot-1-6'))).dy),
    );
    final reads = calls.where((c) => c.method == 'observatoryFeature').length;
    await press(t, monday);
    expect(find.text('当日课程'), findsOneWidget);
    expect(find.text('早课'), findsOneWidget);
    expect(
      t.getTopLeft(find.text('早课')).dy,
      lessThan(t.getTopLeft(find.text('下午课')).dy),
    );
    expect(find.text('其他课程'), findsOneWidget);
    expect(find.text('跨界课程'), findsOneWidget);
    expect(find.text('未安排课程'), findsOneWidget);
    await press(t, find.text('周表'));
    expect(
      calls.where((c) => c.method == 'observatoryFeature'),
      hasLength(reads),
    );
    await press(t, find.byTooltip('下一周'));
    expect(find.text('第 13 周'), findsOneWidget);
    await press(t, find.text('第 13 周'));
    await press(t, find.text('刷新课表'));
    final call = calls.lastWhere(
      (c) =>
          c.method == 'observatoryFeature' &&
          c.arguments['route'] == 'xiqueer/timetable',
    );
    expect(call.arguments['week'], 13);
    expect(call.arguments['fresh'], true);
    await t.pumpWidget(const SizedBox());
  });

  testWidgets('a dense week grid opens every overlapping course lazily', (
    t,
  ) async {
    signedIn = true;
    reduced = true;
    overlappingCourses = 48;
    saved = jsonEncode({
      'order': ['stars', 'mine', 'xiqueer/timetable'],
    });
    await launch(t, width: 320);
    await press(t, tab('xiqueer/timetable'));
    expect(t.takeException(), isNull);
    await press(t, find.byKey(const ValueKey('slot-1-1')));
    expect(find.text('49 门课程时间重叠'), findsOneWidget);
    final row = find.text('重叠课程 47');
    final scrollable = find.descendant(
      of: find.byType(BottomSheet),
      matching: find.byType(Scrollable),
    );
    await t.scrollUntilVisible(row.hitTestable(), 200, scrollable: scrollable);
    await press(t, row);
    expect(find.text('课程详情'), findsOneWidget);
    expect(find.text('实验楼 47'), findsOneWidget);
    expect(t.takeException(), isNull);
    await t.pumpWidget(const SizedBox());
  });

  testWidgets(
    'water and door actions use the same module channel with their own owner',
    (t) async {
      signedIn = true;
      reduced = true;
      saved = jsonEncode({
        'order': ['stars', 'mine', 'water/devices', 'door/open'],
      });
      await launch(t);
      await press(t, tab('water/devices'));
      await press(t, find.text('同步设备'));
      await press(t, tab('door/open'));
      await press(t, find.text('管理绑定'));
      final actions = calls.where((c) => c.method == 'moduleAction').toList();
      expect(actions.map((call) => call.arguments['route']), [
        'water/devices',
        'door/open',
      ]);
      expect(actions.map((call) => call.arguments['op']), [
        'refresh',
        'doorBinding',
      ]);
      expect(actions.map((call) => call.arguments['input']['owner']), [
        'water-owner',
        'door-owner',
      ]);
      expect(calls.where((c) => c.method == 'starAction'), isEmpty);
      await t.pumpWidget(const SizedBox());
    },
  );

  for (final pinned in [false, true]) {
    testWidgets(
      'running water leaves the last record tappable, pinned=$pinned',
      (t) async {
        signedIn = true;
        takingWater = true;
        reduced = true;
        notices = 22;
        saved = jsonEncode({
          'order': ['stars', 'mine', if (pinned) 'xiqueer/messages'],
        });
        if (pinned) {
          t.platformDispatcher.textScaleFactorTestValue = 1.5;
          addTearDown(t.platformDispatcher.clearTextScaleFactorTestValue);
          t.view.padding = const FakeViewPadding(bottom: 24);
          addTearDown(t.view.resetPadding);
        }
        await launch(t, width: 360);
        if (pinned) {
          await press(t, tab('xiqueer/messages'));
        } else {
          await t.enterText(find.byType(TextField), '消息通知');
          await draw(t);
          await press(
            t,
            find.byKey(const ValueKey('search-result:xiqueer/messages')),
          );
        }
        final scroll = find.descendant(
          of: find.byType(CustomScrollView),
          matching: find.byType(Scrollable),
        );
        final position = t.state<ScrollableState>(scroll).position;
        position.jumpTo(position.maxScrollExtent);
        await draw(t);
        // Building the final rows can refine the lazy list's estimated length.
        position.jumpTo(position.maxScrollExtent);
        await draw(t);
        expect(position.pixels, closeTo(position.maxScrollExtent, 1));
        final lastNotice = find.text('通知第 22 条');
        expect(lastNotice.hitTestable(), findsOneWidget);
        expect(find.text('停止取水').hitTestable(), findsOneWidget);
        await t.tap(find.text('停止取水').hitTestable());
        await draw(t);
        final stop = calls.lastWhere((c) => c.method == 'moduleAction');
        expect(stop.arguments['route'], 'water/start');
        expect(stop.arguments['op'], 'stopWater');
        await t.tap(lastNotice);
        await draw(t);
        expect(find.text('状态 / 数值'), findsOneWidget);
        await t.pumpWidget(const SizedBox());
      },
    );
  }
  for (final mode in ['reduced', 'power']) {
    testWidgets(
      'dark theme with $mode motion switches with no pending 82 ms delay',
      (t) async {
        reduced = mode == 'reduced';
        lowPower = mode == 'power';
        theme = 'dark';
        await launch(t);
        await t.tap(tab('mine'));
        await t.pump();
        await t.pump();
        expect(find.text('夜间模式').hitTestable(), findsOneWidget);
        expect(
          Theme.of(t.element(find.text('夜间模式'))).brightness,
          Brightness.dark,
        );
        expect(find.text('夜间'), findsNothing);
        expect(t.takeException(), isNull);
        await t.pumpWidget(const SizedBox());
      },
    );
  }
  testWidgets(
    'an unauthenticated login button opens a Flutter form and returns to the calling module',
    (t) async {
      saved = jsonEncode({
        'order': ['stars', 'mine', 'daomeng/credits'],
      });
      await launch(t);
      await press(t, tab('daomeng/credits'));
      expect(calls.where((c) => c.method == 'observatoryOpen'), isEmpty);
      await press(t, find.text('登录到梦空间'));
      expect(find.byKey(const ValueKey('module-account')), findsOneWidget);
      expect(calls.where((c) => c.method == 'observatoryOpen'), isEmpty);
      await t.binding.handlePopRoute();
      await draw(t);
      expect(find.text('登录到梦空间'), findsOneWidget);
      expect(find.byKey(const ValueKey('module-account')), findsNothing);
      await t.pumpWidget(const SizedBox());
    },
  );

  testWidgets(
    'search distinguishes notifications and detail values stay untruncated',
    (t) async {
      reduced = true;
      signedIn = true;
      notices = 1;
      await launch(t, width: 320);
      await t.enterText(find.byType(TextField), '消息通知');
      await draw(t);
      for (final plugin in ['喜鹊儿', '蔚来校园', '到梦空间']) {
        expect(find.textContaining('$plugin · '), findsOneWidget);
      }
      await press(
        t,
        find.byKey(const ValueKey('search-result:xiqueer/messages')),
      );
      await press(t, find.text('通知第 1 条'));
      expect(t.widget<Text>(find.text('内容')).maxLines, isNull);
      await t.pumpWidget(const SizedBox());
    },
  );
  testWidgets('password toggle is local and starts masked', (t) async {
    reduced = true;
    saved = jsonEncode({
      'order': ['stars', 'mine', 'daomeng/credits'],
    });
    await launch(t, width: 320);
    await press(t, tab('daomeng/credits'));
    await press(t, find.text('登录到梦空间'));
    final field = find.byKey(const ValueKey('module-secret'));
    expect(t.widget<TextField>(field).obscureText, isTrue);
    await press(t, find.byTooltip('显示密码'));
    expect(t.widget<TextField>(field).obscureText, isFalse);
    await press(t, find.byTooltip('隐藏密码'));
    expect(t.widget<TextField>(field).obscureText, isTrue);
    expect(calls.where((call) => call.method == 'moduleAction'), isEmpty);
    await t.pumpWidget(const SizedBox());
  });
}
