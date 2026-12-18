import 'dart:async';
import 'dart:convert';

import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:flutter_ui/observatory/catalog.dart';
import 'package:flutter_ui/observatory/observatory.dart';

import 'fixtures/function_catalog.dart';

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();
  const channel = MethodChannel('waterwidget/archive');
  late bool logged;
  bool functions = false;
  bool needsActivityAccess = false;
  String? consent;
  final calls = <Map<dynamic, dynamic>>[];
  late String? saved;
  late String owner;
  late List<String> ops;
  late DateTime now;
  late String method, checkinReply, verifyReply, checkinCaption;
  late List<Map<dynamic, dynamic>> courseArgs;
  late bool missingTimes, duplicateCourse;
  Completer<Map<String, dynamic>>? submitting;
  late int noticeCount;
  late List<Map<dynamic, dynamic>> deviceReads;
  late List<int> cancelledReads;
  Completer<Map<String, dynamic>>? unfilteredDevices;
  Completer<Map<String, dynamic>>? camera;
  PlatformException? commitFailure;
  bool unresolved = false, failNextPage = false;
  String? acknowledged;
  void lifecycleRoundTrip(WidgetTester t) {
    for (final state in [
      AppLifecycleState.inactive,
      AppLifecycleState.hidden,
      AppLifecycleState.paused,
      AppLifecycleState.hidden,
      AppLifecycleState.inactive,
      AppLifecycleState.resumed,
    ]) {
      t.binding.handleAppLifecycleStateChanged(state);
    }
  }

  Future<void> paint(WidgetTester t) async {
    await t.pump();
    await t.pump(const Duration(milliseconds: 350));
    await t.pump();
  }

  Future<void> press(WidgetTester t, Finder finder) async {
    final f = finder.hitTestable().evaluate().isNotEmpty
        ? finder.hitTestable().first
        : finder.first;
    await t.ensureVisible(f);
    await t.tap(f);
    await paint(t);
  }

  Finder dock(String id) => find.byKey(ValueKey('dock-$id'));
  Future<void> back(WidgetTester t, {bool toolbar = false}) async {
    if (toolbar) {
      await press(t, find.bySemanticsLabel('返回'));
    } else {
      await t.binding.handlePopRoute();
      await paint(t);
    }
  }

  Future<void> launch(WidgetTester t, String route) async {
    await t.pumpWidget(const SizedBox());
    await t.pump();
    saved = jsonEncode({
      'order': ['stars', 'mine', route],
    });
    await t.pumpWidget(ObservatoryApp(timetableClock: () => now));
    await paint(t);
  }

  Map<String, dynamic> list(String title, List<Map<String, dynamic>> rows) => {
    'loggedIn': true,
    'value': title,
    'section': '服务端明细',
    'rows': rows,
  };
  setUp(() {
    functions = false;
    needsActivityAccess = false;
    consent = null;
    calls.clear();
    logged = false;
    now = DateTime(2026, 12, 2, 10, 12);
    method = 'location';
    checkinCaption = '2026-11-30';
    checkinReply = '服务端已受理 · 该节次仍无考勤记录（落库可能有延迟）';
    verifyReply = '考勤已落库';
    courseArgs = [];
    missingTimes = duplicateCourse = false;
    submitting = null;
    owner = 'owner-A';
    saved = null;
    ops = [];
    noticeCount = 1;
    deviceReads = [];
    cancelledReads = [];
    unfilteredDevices = null;
    camera = null;
    commitFailure = null;
    unresolved = false;
    failNextPage = false;
    acknowledged = null;
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(channel, (call) async {
          final args = call.arguments as Map? ?? {};
          switch (call.method) {
            case 'bootstrap':
              return {
                'books': [],
                'favorites': [],
                'theme': 'light',
                'reduced': true,
                'snapshot': {
                  'door': {'bound': false},
                  if (functions) ...functionSnapshot,
                },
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
                    'publisher': 'WW',
                    'official': true,
                    'status': '已启用',
                    'code': 'EXT',
                    'enabled': true,
                    'wplug': true,
                    'features': [],
                  },
                {
                  'id': 'org.example.notes',
                  'title': '扩展测试',
                  'publisher': '测试发布者',
                  'code': 'EXT',
                  'status': '已启用',
                  'enabled': true,
                  'wplug': true,
                  'features': [],
                },
              ];
            case 'starCards':
              expect(args['id'], 'org.example.notes');
              return [
                {'id': 'receipt', 'title': '扩展卡片', 'description': '测试内容'},
              ];
            case 'dockRead':
              return saved;
            case 'dockSave':
              saved = args['value'] as String;
              return null;
            case 'observatorySessions':
              return {
                for (final p in ['weilai', 'xiqueer', 'daomeng']) p: logged,
                'owners': {
                  for (final p in ['weilai', 'xiqueer', 'daomeng'])
                    p: logged ? owner : null,
                },
              };
            case 'observatoryFeature':
              final route = args['route'];
              if (route == 'daomeng/my' && needsActivityAccess) {
                throw PlatformException(
                  code: 'backend_web_session',
                  message: '活动授权已过期',
                );
              }
              if (functions) {
                return demoFunction(
                  route as String,
                  type: args['filter'] as String,
                  building: args['selection'] as String,
                  item: args['item'] as String,
                );
              }
              if (route == 'weilai/buildings') {
                return list('楼栋', [
                  {'title': '教学楼', 'id': 'building-1'},
                ]);
              }
              if (route == 'weilai/devices' && unfilteredDevices != null) {
                deviceReads.add(Map.of(args));
                if (args['selection'] == '') return unfilteredDevices!.future;
                return list('已筛选的设备', [
                  {'title': '教学楼洗衣机', 'id': 'machine-1', 'note': '一楼洗衣房'},
                  {'title': '教学楼洗衣机 2', 'id': 'machine-2', 'note': '一楼洗衣房'},
                ]);
              }
              if (route == 'weilai/recharge') {
                return {
                  ...list('校园充值', [
                    {'title': '校园档位', 'id': 'plan-1'},
                  ]),
                  'rechargeEnabled': true,
                };
              }
              if (route == 'xiqueer/schedule' && missingTimes) {
                return list('节次', [
                  {'title': '第 2 节', 'value': '10:10–11:45'},
                ]);
              }
              if (route == 'xiqueer/checkin') {
                return {
                  ...list('本周课表', [
                    for (final name in ['服务端课程', if (duplicateCourse) '重复课程'])
                      {
                        'title': name,
                        'id': 'subject',
                        'day': '3',
                        'start': '2',
                        if (!missingTimes) 'time': '10:10–11:45',
                      },
                    {
                      'title': '其他日期',
                      'id': 'subject',
                      'day': '4',
                      'start': '2',
                      'time': '10:10–11:45',
                    },
                  ]),
                  'week': 12,
                  'caption': checkinCaption,
                };
              }
              if (route == 'xiqueer/messages' && noticeCount > 1) {
                return list('通知', [
                  for (var i = 0; i < noticeCount; i++)
                    {'title': '通知第 $i 条', 'value': '测试记录'},
                ]);
              }
              return list('模块数据', [
                {'title': '接口记录', 'value': '查询结果', 'id': 'record'},
              ]);
            case 'cancelObservatoryFeature':
              cancelledReads.add(args['request'] as int);
              return null;
            case 'moduleAction':
              final op = args['op'] as String;
              if (functions) calls.add(args);
              ops.add(op);
              switch (op) {
                case 'authorizeActivities':
                  expect(args['route'], 'daomeng/my');
                  expect(args['input']['owner'], owner);
                  consent = args['input']['activityConsent'];
                  if (consent == 'yes') needsActivityAccess = false;
                  return {'verified': true};
                case 'favorite':
                  return {'favorite': false};
                case 'login':
                  consent = args['input']['activityConsent'];
                  if (consent == 'yes') needsActivityAccess = false;
                  logged = true;
                  return {'message': '已登录'};
                case 'logout':
                  logged = false;
                  return {'message': '已退出'};
                case 'scan':
                  return await camera!.future;
                case 'pending':
                  if (unresolved) {
                    return {
                      'orders': ['123456780', '123456781'],
                      'scene': 'charge',
                      'unresolved': 'unconfirmed-id',
                    };
                  }
                  return <String, dynamic>{};
                case 'device':
                  return {
                    ...list('扫描到的设备', [
                      {'title': '按次计费', 'id': 'mode'},
                    ]),
                    'canStart': true,
                  };
                case 'quote':
                  return {
                    ...list('真实档位信息', []),
                    'ticket': 'once',
                    if (unresolved) 'unresolved': 'unconfirmed-id',
                    'amount': '9.99',
                  };
                case 'commit':
                  acknowledged = args['input']['acknowledged'] as String?;
                  if (commitFailure case final failure?) throw failure;
                  return {'order': '123456780', 'scene': 'charge'};
                case 'cashier':
                  return {
                    ...list('真实订单收银台', [
                      {'title': '校园余额', 'enabled': 'true', 'id': 'balance'},
                    ]),
                    'paid': false,
                  };
                case 'pay':
                  return {...list('已支付', []), 'paid': true};
                case 'campusList':
                  if (failNextPage && args['input']['page'] == 2) {
                    throw PlatformException(
                      code: 'backend_timeout',
                      message: '加载超时',
                    );
                  }
                  return {
                    ...list('可报名的活动', [
                      {'title': '校内活动测试', 'id': 'activity-1'},
                    ]),
                    'hasMore': true,
                  };
                case 'campusEvent':
                  return {...list('校内活动测试', []), 'join': true};
                case 'course':
                  courseArgs.add(args['input'] as Map);
                  return {
                    ...list('服务端课程', [
                      {
                        'title': '签到状态',
                        'value': method == 'none' ? '未发起' : '签到中',
                      },
                      {'title': '考勤记录', 'value': '未知'},
                    ]),
                    'method': method,
                    'submit': method != 'none',
                  };
                case 'checkin':
                  courseArgs.add(args['input'] as Map);
                  if (submitting != null) return submitting!.future;
                  return {'message': checkinReply};
                case 'verify':
                  courseArgs.add(args['input'] as Map);
                  return {'message': verifyReply};
                case 'sync':
                  return list('同步回执', [
                    {'title': '成绩', 'value': '已更新'},
                  ]);
                default:
                  return {'message': '已更新'};
              }
            case 'observatoryOpen':
            case 'open':
              fail('Unexpected launch of an aggregate plugin page');
          }
          return null;
        });
  });
  tearDown(
    () => TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(channel, null),
  );

  testWidgets(
    'all 29 module login routes return directly to the feature and its calling tab',
    (t) async {
      for (final plugin in starPlugins.where(
        (p) => ['weilai', 'xiqueer', 'daomeng'].contains(p.id),
      )) {
        for (final feature in plugin.features) {
          final route = '${plugin.id}/${feature.id}';
          await launch(t, route);
          await press(t, dock('mine'));
          await press(t, dock(route));
          await press(t, find.text('登录${plugin.name}'));
          expect(
            find.byKey(const ValueKey('module-secret')),
            findsOneWidget,
            reason: route,
          );
          await back(t, toolbar: feature.id == 'account');
          expect(find.text('登录${plugin.name}'), findsOneWidget, reason: route);
          expect(find.byKey(const ValueKey('module-secret')), findsNothing);
          await back(t);
          expect(
            find.text('夜间模式').hitTestable(),
            findsOneWidget,
            reason: route,
          );
        }
      }
      expect(ops, isEmpty);
      expect(t.takeException(), isNull);
      await t.pumpWidget(const SizedBox());
    },
  );

  testWidgets(
    'every signed-in module opens its record and backs to the same list',
    (t) async {
      logged = true;
      List<Page<dynamic>> pages() => t
          .widgetList<Navigator>(find.byType(Navigator))
          .singleWhere((navigator) => navigator.pages.isNotEmpty)
          .pages;
      for (final plugin in starPlugins.where(
        (p) => ['weilai', 'xiqueer', 'daomeng'].contains(p.id),
      )) {
        for (final feature in plugin.features) {
          final route = '${plugin.id}/${feature.id}';
          final row = switch (route) {
            'weilai/recharge' => '校园档位',
            'xiqueer/checkin' => '服务端课程',
            _ => '接口记录',
          };
          await launch(t, route);
          await press(t, dock(route));
          final origin = pages().map((page) => page.key).toList();
          // The summary and the actionable record may show the same title.
          final record =
              {
                'xiqueer/level',
                'weilai/control',
                'weilai/orders',
              }.contains(route)
              ? find.text(row).last
              : find.text(row);
          if (record.evaluate().isEmpty) {
            await t.scrollUntilVisible(
              record,
              180,
              scrollable: find
                  .descendant(
                    of: find.byType(CustomScrollView),
                    matching: find.byType(Scrollable),
                  )
                  .first,
            );
          }
          await Scrollable.ensureVisible(
            t.element(record.first),
            alignment: .38,
          );
          await paint(t);
          await press(t, record);
          final detail = pages().map((page) => page.key).toList();
          if (route == 'xiqueer/grades' ||
              route == 'xiqueer/exams' ||
              route == 'xiqueer/checkin') {
            expect(detail, orderedEquals(origin));
            expect(find.byType(BottomSheet), findsOneWidget);
            expect(
              find.text(
                route == 'xiqueer/exams'
                    ? '考试详情'
                    : route == 'xiqueer/checkin'
                    ? '签到详情'
                    : '课程详情',
              ),
              findsOneWidget,
            );
          } else {
            expect(detail.length, origin.length + 1, reason: route);
            expect(
              detail.take(origin.length),
              orderedEquals(origin),
              reason: route,
            );
            expect(detail.last, isNot(origin.last), reason: route);
          }
          await back(t);
          expect(
            pages().map((page) => page.key),
            orderedEquals(origin),
            reason: route,
          );
          expect(find.text(row), findsWidgets, reason: route);
        }
      }
      await t.pumpWidget(const SizedBox());
    },
  );
  testWidgets(
    'a long module list builds nearby rows and retains its scroll position on back',
    (t) async {
      logged = true;
      noticeCount = 600;
      await launch(t, 'xiqueer/messages');
      await press(t, dock('xiqueer/messages'));
      expect(find.text('通知第 599 条'), findsNothing);
      expect(
        find.textContaining(RegExp(r'^通知第')).evaluate().length,
        lessThan(20),
      );
      final target = find.text('通知第 30 条');
      await t.scrollUntilVisible(target, 220);
      await Scrollable.ensureVisible(t.element(target), alignment: .38);
      await paint(t);
      await press(t, target);
      expect(find.text('详情'), findsOneWidget);
      await back(t);
      expect(target.hitTestable(), findsOneWidget);
      await t.pumpWidget(const SizedBox());
    },
  );
  testWidgets(
    'the production plugin directory retrieves imported plugin cards and returns',
    (t) async {
      await launch(t, 'weilai/scan');
      await press(t, dock('mine'));
      await press(t, find.widgetWithText(InkWell, '管理'));
      await press(t, find.text('扩展测试'));
      expect(find.text('扩展卡片'), findsOneWidget);
      await back(t);
      expect(find.text('已导入插件'), findsOneWidget);
      await t.pumpWidget(const SizedBox());
    },
  );
  testWidgets(
    'nearby response keeps filters mounted and the last device opens and returns',
    (t) async {
      logged = true;
      unfilteredDevices = Completer();
      t.view.devicePixelRatio = 1;
      t.view.physicalSize = const Size(390, 844);
      addTearDown(t.view.resetPhysicalSize);
      addTearDown(t.view.resetDevicePixelRatio);
      await launch(t, 'weilai/devices');
      await press(t, dock('weilai/devices'));
      final filter = find.byTooltip('设备类型');
      final building = find.text('全部楼栋');
      final originalFilter = t.element(filter);
      final originalBuilding = t.element(building);
      final originalPosition = Scrollable.of(originalBuilding).position;
      await press(t, filter);
      unfilteredDevices!.complete({
        ...list('279 台设备', [
          for (var i = 0; i < 30; i++)
            {
              'title': '设备 $i',
              'note': '洗衣房 ${i ~/ 5}',
              'value': '可使用',
              'id': 'machine-$i',
            },
        ]),
        'page': 1,
        'pages': 10,
      });
      await paint(t);
      expect(
        find.ancestor(
          of: find.text('烘干机'),
          matching: find.byType(CheckedPopupMenuItem<String>),
        ),
        findsOneWidget,
      );
      expect(find.text('烘干机'), findsNWidgets(2));
      await back(t);
      expect(t.element(filter), same(originalFilter));
      expect(t.element(building), same(originalBuilding));
      expect(Scrollable.of(originalBuilding).position, same(originalPosition));
      expect(find.text('设备 0').hitTestable(), findsOneWidget);
      expect(find.text('洗衣房 0'), findsOneWidget);
      final last = find.text('设备 29');
      expect(last, findsNothing);
      await t.scrollUntilVisible(last, 250);
      await Scrollable.ensureVisible(t.element(last), alignment: .4);
      await paint(t);
      expect(find.text('1 / 10'), findsOneWidget);
      await press(t, last);
      expect(find.text('设备详情'), findsOneWidget);
      await back(t);
      expect(last.hitTestable(), findsOneWidget);
      expect(deviceReads, hasLength(1));
      expect(t.takeException(), isNull);
      await t.pumpWidget(const SizedBox());
    },
  );
  testWidgets(
    'nearby devices can narrow a slow request and ignore its late result',
    (t) async {
      logged = true;
      unfilteredDevices = Completer();
      await launch(t, 'weilai/devices');
      await press(t, dock('weilai/devices'));
      expect(find.text('读取中…'), findsOneWidget);
      final old = deviceReads.single['request'];
      await press(t, find.text('全部楼栋'));
      await press(t, find.text('教学楼'));
      expect(find.text('教学楼洗衣机'), findsOneWidget);
      expect(find.text('教学楼洗衣机 2'), findsOneWidget);
      expect(find.text('一楼洗衣房'), findsOneWidget);
      expect(deviceReads.last['selection'], 'building-1');
      expect(cancelledReads, contains(old));
      unfilteredDevices!.completeError(
        PlatformException(code: 'feature_cancelled'),
      );
      await paint(t);
      expect(find.text('教学楼洗衣机'), findsOneWidget);
      expect(find.text('暂时无法读取'), findsNothing);
      unfilteredDevices = Completer();
      await press(t, find.byTooltip('设备类型'));
      await press(
        t,
        find.ancestor(
          of: find.text('烘干机'),
          matching: find.byType(CheckedPopupMenuItem<String>),
        ),
      );
      expect(deviceReads.last['filter'], 'DRYER');
      expect(deviceReads.last['selection'], '');
      expect(find.text('全部楼栋'), findsOneWidget);
      unfilteredDevices!.complete(list('0 台设备', []));
      await paint(t);
      await t.pumpWidget(const SizedBox());
    },
  );
  testWidgets(
    'a stalled nearby response times out with a working refresh button',
    (t) async {
      logged = true;
      unfilteredDevices = Completer();
      await launch(t, 'weilai/devices');
      await press(t, dock('weilai/devices'));
      final old = deviceReads.single['request'];
      await t.pump(const Duration(seconds: 76));
      await paint(t);
      expect(find.text('读取超时，请稍后重试'), findsOneWidget);
      expect(cancelledReads, contains(old));
      final earlier = unfilteredDevices!;
      unfilteredDevices = Completer();
      await press(t, find.text('重新加载'));
      expect(deviceReads.last['fresh'], true);
      expect(deviceReads.last['request'], isNot(old));
      earlier.complete(<String, dynamic>{});
      unfilteredDevices!.complete(list('已恢复设备', []));
      await paint(t);
      expect(find.text('已恢复设备'), findsOneWidget);
      await t.pumpWidget(const SizedBox());
    },
  );
  testWidgets(
    'login success restores the calling credit page with real bridge data',
    (t) async {
      await launch(t, 'daomeng/credits');
      await press(t, dock('daomeng/credits'));
      await press(t, find.text('登录到梦空间'));
      await t.enterText(
        find.byKey(const ValueKey('module-account')),
        'test-account',
      );
      await t.enterText(
        find.byKey(const ValueKey('module-secret')),
        'test-only',
      );
      await press(t, find.text('登录'));
      expect(ops.where((v) => v == 'login').length, 1);
      expect(find.byKey(const ValueKey('module-secret')), findsNothing);
      expect(find.text('接口记录'), findsOneWidget);
      await back(t);
      expect(find.text('官方插件'), findsOneWidget);
      await t.pumpWidget(const SizedBox());
    },
  );
  testWidgets(
    'v74 activity access uses current account only after explicit consent',
    (t) async {
      logged = true;
      needsActivityAccess = true;
      await launch(t, 'daomeng/my');
      await press(t, dock('daomeng/my'));
      expect(ops, isEmpty);
      expect(find.text('改用官方 App 扫码'), findsOneWidget);
      await press(t, find.text('使用当前账号授权'));
      await paint(t);
      expect(ops, ['authorizeActivities']);
      expect(consent, 'yes');
      expect(find.text('接口记录'), findsOneWidget);
      await t.pumpWidget(const SizedBox());
    },
  );
  testWidgets(
    'v74 password login into My Activities requests authorization and returns directly',
    (t) async {
      needsActivityAccess = true;
      await launch(t, 'daomeng/my');
      await press(t, dock('daomeng/my'));
      await press(t, find.text('登录到梦空间'));
      await t.enterText(
        find.byKey(const ValueKey('module-account')),
        'test-account',
      );
      await t.enterText(
        find.byKey(const ValueKey('module-secret')),
        'test-only',
      );
      await press(t, find.text('登录并授权我的活动'));
      await paint(t);
      expect(ops, ['login']);
      expect(consent, 'yes');
      expect(find.text('接口记录'), findsOneWidget);
      expect(find.byKey(const ValueKey('module-secret')), findsNothing);
      await t.pumpWidget(const SizedBox());
    },
  );
  testWidgets('system camera cancel and return never insert a plugin home', (
    t,
  ) async {
    logged = true;
    await launch(t, 'weilai/scan');
    await press(t, dock('weilai/scan'));
    camera = Completer();
    await press(t, find.text('打开扫码相机'));
    camera!.complete({});
    await paint(t);
    expect(find.text('打开扫码相机'), findsOneWidget);
    camera = Completer();
    await press(t, find.text('打开扫码相机'));
    lifecycleRoundTrip(t);
    await paint(t);
    camera!.complete({'device': 'W-1'});
    await paint(t);
    expect(find.text('扫描到的设备'), findsOneWidget);
    expect(ops, contains('device'));
    lifecycleRoundTrip(t);
    await paint(t);
    expect(find.text('扫描到的设备'), findsOneWidget);
    await back(t, toolbar: true);
    expect(find.text('打开扫码相机'), findsOneWidget);
    await t.pumpWidget(const SizedBox());
  });
  testWidgets(
    'recharge confirmation is consumed once and cashier backs directly to recharge',
    (t) async {
      logged = true;
      await launch(t, 'weilai/recharge');
      await press(t, dock('weilai/recharge'));
      await press(t, find.text('校园档位'));
      expect(ops, contains('quote'));
      expect(ops, isNot(contains('commit')));
      await press(t, find.text('确认创建订单'));
      await press(t, find.text('取消'));
      expect(ops, isNot(contains('commit')));
      await press(t, find.text('确认创建订单'));
      await press(t, find.widgetWithText(FilledButton, '确认'));
      expect(find.text('真实订单收银台'), findsOneWidget);
      expect(ops.where((s) => s == 'commit').length, 1);
      expect(ops, isNot(contains('pay')));
      await back(t);
      expect(find.text('校园档位'), findsOneWidget);
      await t.pumpWidget(const SizedBox());
    },
  );
  testWidgets(
    'expired recharge quote can be reread and needs separate confirmation',
    (t) async {
      logged = true;
      commitFailure = PlatformException(
        code: 'quote_expired',
        message: '费用确认已失效',
      );
      await launch(t, 'weilai/recharge');
      await press(t, dock('weilai/recharge'));
      await press(t, find.text('校园档位'));
      await press(t, find.text('确认创建订单'));
      await press(t, find.widgetWithText(FilledButton, '确认'));
      expect(find.text('费用确认已失效'), findsOneWidget);
      expect(find.text('已提交'), findsNothing);
      expect(find.text('确认创建订单'), findsNothing);
      expect(ops.where((op) => op == 'commit'), hasLength(1));

      commitFailure = null;
      await press(t, find.text('重新获取费用'));
      expect(ops.where((op) => op == 'quote'), hasLength(2));
      expect(ops.where((op) => op == 'commit'), hasLength(1));
      await press(t, find.text('确认创建订单'));
      await press(t, find.widgetWithText(FilledButton, '确认'));
      expect(ops.where((op) => op == 'commit'), hasLength(2));
      expect(find.text('真实订单收银台'), findsOneWidget);
      await t.pumpWidget(const SizedBox());
    },
  );
  testWidgets(
    'unconfirmed recharge offers wallet review without resubmission',
    (t) async {
      logged = true;
      commitFailure = PlatformException(
        code: 'order_unconfirmed',
        message: '请核对充值记录',
      );
      await launch(t, 'weilai/recharge');
      await press(t, dock('weilai/recharge'));
      await press(t, find.text('校园档位'));
      await press(t, find.text('确认创建订单'));
      await press(t, find.widgetWithText(FilledButton, '确认'));
      expect(find.text('请核对充值记录'), findsOneWidget);
      expect(find.text('已提交'), findsNothing);
      expect(find.text('确认创建订单'), findsNothing);
      expect(find.text('重新获取费用'), findsNothing);
      await press(t, find.text('查看校园钱包'));
      expect(find.text('校园钱包'), findsOneWidget);
      expect(ops.where((op) => op == 'commit'), hasLength(1));
      await t.pumpWidget(const SizedBox());
    },
  );
  testWidgets(
    'recovered orders remain separate and a prior unknown result requires acknowledgement',
    (t) async {
      logged = true;
      unresolved = true;
      await launch(t, 'weilai/recharge');
      await press(t, dock('weilai/recharge'));
      expect(find.text('核对订单 123456780'), findsOneWidget);
      expect(find.text('核对订单 123456781'), findsOneWidget);
      await press(t, find.text('校园档位'));
      await press(t, find.text('确认创建订单'));
      expect(find.text('上次下单结果待核对'), findsOneWidget);
      await press(t, find.text('取消'));
      expect(ops, isNot(contains('commit')));
      await press(t, find.text('确认创建订单'));
      await press(t, find.widgetWithText(FilledButton, '确认'));
      expect(ops, isNot(contains('commit')));
      await press(t, find.widgetWithText(FilledButton, '确认'));
      expect(acknowledged, 'unconfirmed-id');
      expect(ops.where((s) => s == 'commit'), hasLength(1));
      expect(ops, isNot(contains('pay')));
      await t.pumpWidget(const SizedBox());
    },
  );
  testWidgets('campus events retain page and rows when next page fails', (
    t,
  ) async {
    logged = true;
    failNextPage = true;
    await launch(t, 'daomeng/events');
    await press(t, dock('daomeng/events'));
    await press(t, find.text('本校可报名活动'));
    await press(t, find.text('下一页'));
    expect(find.text('加载超时'), findsOneWidget);
    expect(find.text('第 1 页'), findsOneWidget);
    expect(find.text('校内活动测试'), findsOneWidget);
    failNextPage = false;
    await press(t, find.text('下一页'));
    expect(find.text('第 2 页'), findsOneWidget);
    await t.pumpWidget(const SizedBox());
  });
  testWidgets(
    'campus events and check-in have their own detail and cancel paths',
    (t) async {
      logged = true;
      await launch(t, 'daomeng/events');
      await press(t, dock('daomeng/events'));
      await press(t, find.text('本校可报名活动'));
      await press(t, find.text('校内活动测试'));
      expect(find.text('报名参加'), findsOneWidget);
      await press(t, find.text('报名参加'));
      await press(t, find.text('取消'));
      expect(ops, isNot(contains('signup')));
      await back(t);
      expect(find.text('可报名的活动'), findsOneWidget);
      await back(t, toolbar: true);
      expect(find.text('本校可报名活动'), findsOneWidget);
      await launch(t, 'xiqueer/checkin');
      await press(t, dock('xiqueer/checkin'));
      await press(t, find.text('服务端课程'));
      expect(
        find.descendant(
          of: find.byType(BottomSheet),
          matching: find.text('使用当前位置签到'),
        ),
        findsOneWidget,
      );
      await back(t);
      expect(find.text('服务端课程'), findsWidgets);
      expect(ops, isNot(contains('checkin')));
      await t.pumpWidget(const SizedBox());
    },
  );
  Future<void> feature(WidgetTester t, String route) async {
    functions = logged = true;
    now = DateTime(2026, 12, 13, 13, 42);
    await launch(t, route);
    await press(t, dock(route));
    await paint(t);
  }

  testWidgets(
    'v72 devices filter the displayed page and favorite only the tapped code',
    (t) async {
      await feature(t, 'weilai/devices');
      expect(find.text('空闲'), findsNWidgets(3));
      expect(find.text('使用中'), findsOneWidget);
      await press(t, find.text('仅看空闲'));
      expect(find.text('使用中'), findsNothing);
      await press(t, find.byTooltip('列表视图'));
      await press(t, find.byTooltip('取消收藏0301'));
      expect(find.byTooltip('收藏0301'), findsOneWidget);
      expect(calls.single['input'], {'item': '0301', 'owner': 'owner-A'});
      expect(ops, ['favorite']);
      await press(t, find.text('烘干机'));
      expect(find.byTooltip('网格视图'), findsOneWidget);
      await t.pumpWidget(const SizedBox());
    },
  );
  testWidgets(
    'v73 floor sections retain raw codes and filter without re-numbering',
    (t) async {
      t.view.devicePixelRatio = 1;
      t.view.physicalSize = const Size(404, 972);
      addTearDown(t.view.resetPhysicalSize);
      addTearDown(t.view.resetDevicePixelRatio);
      await feature(t, 'weilai/devices');
      final first = find.text('东区 3 号楼 · 1层'),
          second = find.text('东区 3 号楼 · 2层');
      expect(first, findsOneWidget);
      expect(second, findsOneWidget);
      expect(t.getTopLeft(first).dy, lessThan(t.getTopLeft(second).dy));
      for (final id in ['0301', 'WL01468', 'WLX10015', '000427']) {
        expect(find.text(id), findsOneWidget);
      }
      expect(find.text('号机'), findsNothing);
      await press(t, find.text('仅看空闲'));
      expect(find.text('WL01468'), findsNothing);
      expect(find.text('000427'), findsOneWidget);
      await press(t, find.byTooltip('列表视图'));
      await press(t, find.text('000427'));
      expect(calls.last['input']['item'], '000427');
      await back(t);
      expect(find.text('000427'), findsOneWidget);
      await t.pumpWidget(const SizedBox());
    },
  );
  testWidgets('v72 monthly bill filters and privacy extend to details', (
    t,
  ) async {
    await feature(t, 'weilai/wallet');
    expect(find.text('本页支出 ¥9.00'), findsOneWidget);
    await press(t, find.text('收入'));
    expect(find.text('+20.00'), findsOneWidget);
    expect(find.text('−4.00'), findsNothing);
    await press(t, find.text('可用余额'));
    expect(find.text('28.50'), findsNothing);
    expect(find.text('+20.00'), findsNothing);
    await press(t, find.text('余额充值'));
    expect(find.text('••••'), findsWidgets);
    expect(find.text('+20.00'), findsNothing);
    await back(t);
    await press(t, find.text('2026 年 12 月账单'));
    await press(t, find.text('2026 年 11 月'));
    await press(t, find.text('可用余额'));
    expect(find.text('本页支出 ¥3.00'), findsOneWidget);
    expect(ops, isNot(contains('commit')));
    await t.pumpWidget(const SizedBox());
  });
  testWidgets(
    'v72 recent water consumption is not a complete recharge history',
    (t) async {
      await feature(t, 'water/wallet');
      expect(find.text('近期支出 ¥1.27'), findsOneWidget);
      await press(t, find.text('充值').last);
      expect(find.text('钱包与充值'), findsOneWidget);
      expect(ops, isEmpty);
      await t.pumpWidget(const SizedBox());
    },
  );
  testWidgets('v72 move notice original and saved list are account scoped', (
    t,
  ) async {
    await feature(t, 'xiqueer/messages');
    expect(find.text('C302'), findsOneWidget);
    expect(find.text('B305'), findsOneWidget);
    await press(t, find.text('调课'));
    await press(t, find.text('数据结构上课地点调整'));
    expect(find.textContaining('上课时间和任课教师不变'), findsWidgets);
    await press(t, find.text('收藏通知'));
    await back(t);
    await press(t, find.text('收藏'));
    expect(find.text('数据结构上课地点调整'), findsOneWidget);
    owner = 'owner-B';
    lifecycleRoundTrip(t);
    await paint(t);
    await paint(t);
    await press(t, find.text('收藏'));
    expect(find.text('还没有收藏的通知'), findsOneWidget);
    await t.pumpWidget(const SizedBox());
  });
  testWidgets(
    'v72 school calendar uses the academic week, schedule uses actual slots',
    (t) async {
      await feature(t, 'xiqueer/calendar');
      expect(find.text('第 13 周'), findsOneWidget);
      await t.tap(find.byTooltip('上个月'));
      await paint(t);
      expect(find.text('2026 年 11 月'), findsOneWidget);
      await t.tap(find.text('回到今天'));
      await paint(t);
      expect(find.text('第 13 周'), findsOneWidget);
      await t.scrollUntilVisible(
        find.text('作息时间'),
        150,
        scrollable: find
            .descendant(
              of: find.byType(CustomScrollView),
              matching: find.byType(Scrollable),
            )
            .first,
      );
      await Scrollable.ensureVisible(
        t.element(find.text('作息时间')),
        alignment: .4,
      );
      await paint(t);
      await press(t, find.text('作息时间'));
      expect(find.text('距上课 18 分钟'), findsOneWidget);
      await press(t, find.text('上午'));
      expect(find.text('08:00'), findsOneWidget);
      await t.pumpWidget(const SizedBox());
    },
  );
  testWidgets(
    'v72 water requires explicit confirmation and cancel dispatches nothing',
    (t) async {
      await feature(t, 'water/start');
      await press(t, find.text('开始取水'));
      expect(find.text('确认取水'), findsOneWidget);
      await press(t, find.text('取消'));
      expect(ops, isEmpty);
      await press(t, find.text('开始取水'));
      await press(t, find.text('确认取水'));
      expect(ops, ['startWater']);
      await t.pumpWidget(const SizedBox());
    },
  );
  testWidgets('v72 rooms preserve capacity and do not invent free times', (
    t,
  ) async {
    await feature(t, 'xiqueer/classrooms');
    await press(t, find.text('实验楼'));
    expect(find.text('C205'), findsOneWidget);
    expect(find.text('A203'), findsNothing);
    expect(find.text('可容纳 60 人'), findsOneWidget);
    expect(find.text('14:00–15:35'), findsNothing);
    await t.pumpWidget(const SizedBox());
  });
  testWidgets('v72 public activities group by start date without submitting', (
    t,
  ) async {
    await feature(t, 'daomeng/events');
    expect(find.text('16'), findsOneWidget);
    expect(find.text('周三'), findsOneWidget);
    await press(t, find.text('校园观星夜'));
    expect(find.text('活动安排'), findsOneWidget);
    expect(find.text('天文台 · 屋顶平台'), findsOneWidget);
    expect(ops, isEmpty);
    await t.pumpWidget(const SizedBox());
  });
  Future<void> attendance(WidgetTester t) async {
    logged = true;
    await launch(t, 'xiqueer/checkin');
    await press(t, dock('xiqueer/checkin'));
    await paint(t);
  }

  testWidgets('checkin defaults to today, week and other days are read only', (
    t,
  ) async {
    await attendance(t);
    expect(find.text('今日课程'), findsOneWidget);
    expect(ops, ['course']);
    await press(t, find.text('本周课程'));
    await press(t, find.text('3'));
    await press(t, find.text('其他日期'));
    expect(find.text('课程信息'), findsOneWidget);
    expect(find.text('核对考勤记录'), findsNothing);
    expect(ops, ['course']);
    await press(t, find.text('查看今日课程'));
    expect(find.text('今日课程'), findsOneWidget);
    await press(t, find.text('使用当前位置签到'));
    await press(t, find.text('取消'));
    expect(ops, ['course']);
    await t.pumpWidget(const SizedBox());
  });
  testWidgets(
    'checkin confirmed once, pending survives refresh, verify never submits',
    (t) async {
      missingTimes = true;
      await attendance(t);
      expect(find.text('签到中 · 定位'), findsOneWidget);
      await press(t, find.text('使用当前位置签到'));
      expect(ops, ['course']);
      await press(t, find.text('确认签到'));
      expect(find.text('已受理'), findsOneWidget);
      expect(find.text('已核实'), findsNothing);
      await press(t, find.text('刷新状态'));
      expect(find.text('使用当前位置签到'), findsNothing);
      await press(
        t,
        find.descendant(
          of: find.byType(BottomSheet),
          matching: find.text('核对考勤记录'),
        ),
      );
      expect(find.text('正常'), findsOneWidget);
      await back(t);
      expect(find.text('考勤正常 · 已核实'), findsOneWidget);
      expect(ops, ['course', 'checkin', 'course', 'verify']);
      for (final input in courseArgs) {
        expect(input, {
          'day': 3,
          'start': 2,
          'week': 12,
          'item': 'subject',
          'owner': 'owner-A',
        });
      }
      await t.pumpWidget(const SizedBox());
    },
  );
  testWidgets(
    'checkin receipt survives location permission lifecycle and repeated taps',
    (t) async {
      submitting = Completer();
      await attendance(t);
      await press(t, find.text('使用当前位置签到'));
      await t.tap(find.text('确认签到'));
      await t.tap(find.text('确认签到'));
      await paint(t);
      lifecycleRoundTrip(t);
      await paint(t);
      await paint(t);
      submitting!.complete({'message': '服务端已受理 · 考勤已落库'});
      await paint(t);
      expect(ops.where((op) => op == 'checkin'), hasLength(1));
      expect(find.text('考勤正常 · 已核实'), findsOneWidget);
      await t.pumpWidget(const SizedBox());
    },
  );
  testWidgets('checkin unclear reply or late attendance cannot imply normal', (
    t,
  ) async {
    checkinReply = '签到成功';
    verifyReply = '考勤记录为「迟到」';
    await attendance(t);
    await press(t, find.text('使用当前位置签到'));
    await press(t, find.text('确认签到'));
    expect(find.text('已核实'), findsNothing);
    expect(find.text('使用当前位置签到'), findsNothing);
    await press(
      t,
      find.descendant(
        of: find.byType(BottomSheet),
        matching: find.text('核对考勤记录'),
      ),
    );
    expect(find.text('迟到'), findsWidgets);
    expect(find.text('已核实'), findsNothing);
    expect(ops, ['course', 'checkin', 'verify']);
    await t.pumpWidget(const SizedBox());
  });
  testWidgets(
    'checkin location denial can be refreshed without another submission',
    (t) async {
      submitting = Completer();
      await attendance(t);
      await press(t, find.text('使用当前位置签到'));
      await press(t, find.text('确认签到'));
      submitting!.completeError(
        PlatformException(code: 'archive', message: '定位签到需要本次使用时的精确位置权限'),
      );
      await paint(t);
      expect(find.textContaining('精确位置权限'), findsWidgets);
      await press(t, find.text('刷新状态'));
      expect(find.text('使用当前位置签到'), findsWidgets);
      expect(ops, ['course', 'checkin', 'course']);
      await t.pumpWidget(const SizedBox());
    },
  );
  for (final m in ['qrcode', 'gesture', 'none']) {
    testWidgets('checkin $m is read only even with bad submit flag', (t) async {
      method = m;
      await attendance(t);
      expect(find.text('使用当前位置签到'), findsNothing);
      await press(t, find.text('服务端课程'));
      expect(find.text('使用当前位置签到'), findsNothing);
      if (m != 'none') expect(find.textContaining('请按老师现场要求'), findsOneWidget);
      await press(t, find.text('核对考勤记录'));
      expect(ops, ['course', 'verify']);
      await t.pumpWidget(const SizedBox());
    });
  }
  testWidgets('checkin invalid week and duplicate identity have no actions', (
    t,
  ) async {
    checkinCaption = '2026-11-23';
    await attendance(t);
    expect(find.text('使用当前位置签到'), findsNothing);
    checkinCaption = '2026-11-30';
    duplicateCourse = true;
    await attendance(t);
    await press(t, find.text('服务端课程'));
    expect(find.text('核对考勤记录'), findsNothing);
    expect(ops, isEmpty);
    await t.pumpWidget(const SizedBox());
  });
  testWidgets(
    'checkin drops confirmation on account change and prevents cross-date actions',
    (t) async {
      await attendance(t);
      await press(t, find.text('使用当前位置签到'));
      owner = 'owner-B';
      lifecycleRoundTrip(t);
      await paint(t);
      await paint(t);
      expect(find.byType(BottomSheet), findsNothing);
      await press(t, find.text('使用当前位置签到'));
      now = DateTime(2026, 12, 3);
      await press(t, find.text('确认签到'));
      expect(ops, isNot(contains('checkin')));
      await t.pumpWidget(const SizedBox());
    },
  );
  testWidgets(
    'switching account drops previous private detail but retains its feature',
    (t) async {
      logged = true;
      await launch(t, 'xiqueer/grades');
      await press(t, dock('xiqueer/grades'));
      await press(t, find.text('接口记录'));
      expect(find.text('课程详情'), findsOneWidget);
      owner = 'owner-B';
      lifecycleRoundTrip(t);
      await paint(t);
      expect(find.text('课程详情'), findsNothing);
      expect(find.byType(BottomSheet), findsNothing);
      expect(find.text('接口记录'), findsOneWidget);
      await t.pumpWidget(const SizedBox());
    },
  );
  testWidgets(
    'closing a school picker dismisses the sheet without leaving the login module',
    (t) async {
      await launch(t, 'xiqueer/account');
      await press(t, dock('xiqueer/account'));
      await press(t, find.text('登录喜鹊儿'));
      await press(t, find.text('选择学校'));
      expect(find.text('搜索学校'), findsOneWidget);
      await back(t);
      expect(find.text('搜索学校'), findsNothing);
      expect(find.byKey(const ValueKey('module-account')), findsOneWidget);
      await back(t);
      expect(find.text('登录喜鹊儿'), findsOneWidget);
      await t.pumpWidget(const SizedBox());
    },
  );

  testWidgets(
    'from plugin management the system back restores the actual calling page',
    (t) async {
      await launch(t, 'weilai/scan');
      await press(t, dock('mine'));
      await press(t, find.widgetWithText(InkWell, '管理'));
      expect(find.text('已导入插件'), findsOneWidget);
      await press(t, find.text('蔚来校园'));
      expect(find.text('快捷功能'), findsOneWidget);
      await back(t);
      expect(find.text('已导入插件'), findsOneWidget);
      await back(t);
      expect(find.widgetWithText(InkWell, '管理').hitTestable(), findsOneWidget);
      expect(find.text('已导入插件'), findsNothing);
      await t.pumpWidget(const SizedBox());
    },
  );
}
