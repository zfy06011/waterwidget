// 设计预览：用虚构的示例数据渲染主要页面，输出 PNG 供改版前后对照。
// 数据全部为占位内容，不含任何真实账号或业务信息。
// 不属于回归测试，默认的 `flutter test` 不会运行本目录。
//
// 用法（在 flutter_ui 目录）：
//   $env:WW_PREVIEW_OUT = 'D:\out'; flutter test --no-pub design_preview
import 'dart:async';
import 'dart:convert';
import 'dart:io';
import 'dart:ui' as ui;

import 'package:flutter/material.dart';
import 'package:flutter/rendering.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:flutter_ui/observatory/observatory.dart';
import 'package:flutter_ui/observatory/catalog.dart';

import '../test/fixtures/directory_catalog.dart';
import '../test/fixtures/grade_catalog.dart';
import '../test/fixtures/exam_catalog.dart';
import '../test/fixtures/function_catalog.dart';

const channel = MethodChannel('waterwidget/archive');

Future<void> _font(String family, List<String> files) async {
  final loader = FontLoader(family);
  for (final f in files) {
    loader.addFont(
      Future.value(ByteData.sublistView(File(f).readAsBytesSync())),
    );
  }
  await loader.load();
}

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();
  final out = Directory(
    Platform.environment['WW_PREVIEW_OUT'] ?? 'build/design_preview',
  )..createSync(recursive: true);
  final directory = DirectoryCatalog();
  late bool signed;
  late String theme;
  late String? saved;
  late String mode;
  late Completer<Object?> loadingReply;

  setUpAll(() async {
    // 安卓系统中文字体为思源黑体，这里用同源的 Noto Sans SC 近似。
    await _font('Roboto', [r'C:\Windows\Fonts\NotoSansSC-VF.ttf']);
    await _font('Source Han Serif', [
      'assets/fonts/SourceHanSerifCN-Regular.otf',
      'assets/fonts/SourceHanSerifCN-Bold.otf',
    ]);
    await _font('Archive Mono', ['assets/fonts/IBMPlexMono-Regular.ttf']);
    final icons = FontLoader('packages/cupertino_icons/CupertinoIcons')
      ..addFont(
        rootBundle.load('packages/cupertino_icons/assets/CupertinoIcons.ttf'),
      );
    await icons.load();
    final flutter =
        Platform.environment['FLUTTER_ROOT'] ?? r'C:\flutter';
    await _font('MaterialIcons', [
      '$flutter\\bin\\cache\\artifacts\\material_fonts\\MaterialIcons-Regular.otf',
    ]);
  });

  Map<String, dynamic> list(
    String value,
    String section,
    List<Map<String, dynamic>> rows, [
    Map<String, dynamic> extra = const {},
  ]) => {
    'loggedIn': true,
    'value': value,
    'section': section,
    'rows': rows,
    ...extra,
  };

  Object? feature(String route, int requestWeek) {
    final week = requestWeek == 0 ? 12 : requestWeek;
    if (mode == 'loading') return loadingReply.future;
    if (mode == 'error') {
      throw PlatformException(code: 'x', message: '示例错误：服务暂时无法连接');
    }
    // 页面检查只使用虚构数据，标题与字段覆盖不同长度和业务状态。
    const samples = {
      'xiqueer/messages': (
        '教务通知',
        '通知列表',
        '高等数学调课通知',
        '本周四的课程调整至周五下午，教室改为综合教学楼 B 区三层 305 室，请提前到场。',
        '12-09',
      ),
      'xiqueer/calendar': (
        '秋季学期',
        '教学周',
        '第 12 周',
        '11 月 30 日至 12 月 6 日',
        '上课',
      ),
      'xiqueer/schedule': ('冬季作息', '节次安排', '第一节', '上午', '08:00 – 08:45'),
      'xiqueer/classrooms': ('12 间空闲', '综合教学楼', 'A 区 205', '第 3 至 4 节', '60 座'),
      'xiqueer/level': ('等级考试', '考试记录', '大学英语四级', '2026 年 6 月', '526'),
      'xiqueer/training': (
        '修读进度',
        '课程模块',
        '专业必修课',
        '培养方案 · 2024 级',
        '32 / 60 学分',
      ),
      'xiqueer/account': ('演示同学', '学籍信息', '专业', '计算机科学与技术', '2024 级'),
      'xiqueer/sync': ('同步完成', '本地数据', '课表', '今天 08:20', '已更新'),
      'weilai/scan': ('扫码或输入编号', '最近使用', '洗衣机 01', '东区 3 号楼', '空闲'),
      'weilai/control': ('1 台使用中', '当前设备', '洗衣机 01', '标准洗', '剩余 25 分钟'),
      'weilai/orders': ('12 月', '使用记录', '标准洗', '今天 14:30 · 东区 3 号楼', '已完成'),
      'weilai/recharge': ('¥ 26.80', '选择金额', '充值 20 元', '校园钱包', '¥20.00'),
      'weilai/stats': ('¥ 36.00', '本月消费', '洗衣机', '共 8 笔', '¥32.00'),
      'weilai/favorites': ('1 台设备', '常用设备', '吹风机 02', '北区宿舍一层', '空闲'),
      'weilai/messages': ('系统消息', '服务通知', '洗衣程序已完成', '请及时取回衣物', '14:30'),
      'weilai/account': ('校园账号', '账号信息', '学校', '示例大学', '已认证'),
      'weilai/support': (
        '帮助中心',
        '常见问题',
        '设备未启动怎么办？',
        '进入订单后查看使用状态，保留订单编号以便联系服务人员。',
        '',
      ),
      'daomeng/my': ('已报名 3 项', '活动记录', '校园观星夜', '周六 19:00 · 天文台', '已报名'),
      'daomeng/credits': ('8.5 学分', '学分分类', '志愿服务', '本学期', '2 学分'),
      'daomeng/messages': ('活动通知', '我的消息', '活动场地变更', '摄影展移至图书馆一楼', '周二'),
      'daomeng/profile': ('演示同学', '个人资料', '院系', '信息工程学院', '2024 级'),
      'daomeng/account': ('账号已登录', '账号状态', '网页会话', '可核验同一账号', '待核验'),
    };
    if (samples[route] case final sample?) {
      final (value, section, title, note, status) = sample;
      return list(
        value,
        section,
        [
          {'title': title, 'note': note, 'id': 'r', 'value': status},
        ],
        {if (route == 'weilai/recharge') 'rechargeEnabled': true},
      );
    }
    return switch (route) {
      'xiqueer/timetable' || 'xiqueer/checkin' => list(
        '第 $week 周',
        '本周课程',
        [
          for (final (d, s, t, time, room, teacher) in [
            (1, 1, '高等数学', '08:00–09:35', '第一教学楼 A203', '陈老师'),
            (1, 3, '大学英语', '10:10–11:45', '第二教学楼 B106', '周老师'),
            (1, 7, '体育', '16:00–17:35', '东区田径场', '江老师'),
            (2, 3, '数据结构', '10:10–11:45', '实验楼 C302', '林老师'),
            (2, 5, '大学物理', '14:00–15:35', '第一教学楼 A305', '郑老师'),
            (3, 1, '线性代数', '08:00–09:35', '第二教学楼 B204', '黄老师'),
            (3, 3, '数据结构', '10:10–11:45', '实验楼 C302', '林老师'),
            if (week.isEven) (3, 5, '物理实验', '14:00–15:35', '实验楼 C205', '徐老师'),
            (3, 9, '艺术鉴赏', '19:00–20:35', '艺术楼 D101', '叶老师'),
            (4, 1, '高等数学', '08:00–09:35', '第一教学楼 A203', '陈老师'),
            (4, 5, '程序设计', '14:00–15:35', '计算中心 C408', '韩老师'),
            (4, 7, '离散数学', '16:00–17:35', '第一教学楼 A401', '沈老师'),
            (5, 3, '大学英语', '10:10–11:45', '第二教学楼 B106', '周老师'),
            (5, 5, '大学物理', '14:00–15:35', '第一教学楼 A305', '郑老师'),
            (5, 5, '离散数学', '14:00–15:35', '第一教学楼 A401', '沈老师'),
            if (week.isOdd) (6, 1, '物理实验', '08:00–09:35', '实验楼 C205', '徐老师'),
          ])
            {
              'title': t,
              'day': '$d',
              'start': '$s',
              'end': '${s + 1}',
              'id': '$d-$s-$t',
              'time': time,
              'note': '$room · $teacher',
              'value': '第 $s–${s + 1} 节',
            },
        ],
        {
          'week': week,
          'maxWeek': 20,
          'caption': DateTime.utc(
            2026,
            11,
            30 + (week - 12) * 7,
          ).toIso8601String().substring(0, 10),
        },
      ),
      'daomeng/events' => list(
        '3 项',
        '活动列表',
        [
          for (final (t, n, v) in [
            ('校园观星夜', '周六 19:00 · 天文台', '可报名'),
            ('图书馆志愿服务', '周五 14:00 · 北馆', '已满'),
            ('秋季校园摄影展', '下周一 10:00 · 艺术中心', '可报名'),
          ])
            {'title': t, 'note': n, 'value': v, 'id': t},
        ],
        {'caption': '示例说明文字'},
      ),
      'weilai/devices' => list('3 台设备', '附近设备', [
        for (final (name, location, state) in [
          ('洗衣机 01', '东区 3 号楼 · 一楼洗衣房', '可使用'),
          ('洗衣机 02', '东区 3 号楼 · 一楼洗衣房', '使用中'),
          ('洗衣机 03', '东区 5 号楼 · 一楼洗衣房', '可使用'),
        ])
          {'title': name, 'note': location, 'value': state, 'id': name},
      ]),
      'weilai/wallet' => list(
        '¥ 00.00',
        '最近流水',
        [
          {'title': '示例流水一', 'note': '示例时间', 'value': '-¥0.00'},
          {'title': '示例流水二', 'note': '示例时间', 'value': '+¥0.00'},
        ],
        {
          'metrics': [
            {'title': '示例指标', 'value': '0'},
            {'title': '示例指标', 'value': '0'},
          ],
        },
      ),
      _ => list('示例数值', '示例列表', [
        {'title': '示例记录', 'note': '示例说明', 'value': '示例', 'id': 'r'},
      ]),
    };
  }

  setUp(() {
    signed = false;
    theme = 'light';
    saved = null;
    mode = 'ok';
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(channel, (call) async {
          final args = call.arguments as Map? ?? {};
          switch (call.method) {
            case 'bootstrap':
              return {
                'books': [],
                'favorites': [],
                'theme': theme,
                'reduced': true,
                'snapshot': {
                  'hasAppToken': signed,
                  'walletBalance': signed ? 28.50 : null,
                  if (signed) ...{
                    'todayWater': '1.2 L',
                    'points': 128,
                    'accounts': [
                      {'title': '演示账号', 'selected': true, 'id': 'demo'},
                    ],
                    'tasks': {
                      'canRun': true,
                      'summary': '今日已完成 2 项',
                      'logs': ['每日签到 · +5 积分'],
                    },
                  },
                  'devices': signed
                      ? [
                          {
                            'id': 'd1',
                            'name': '东区 3 号楼 · 一层饮水机',
                            'note': '示例',
                            'selected': true,
                          },
                          {'id': 'd2', 'name': '图书馆 · 二层饮水机', 'note': ''},
                        ]
                      : [],
                  'bills': signed
                      ? [
                          {'title': '示例账单', 'time': '示例时间', 'amount': '¥0.00'},
                        ]
                      : [],
                  'door': {
                    'bound': signed,
                    'label': '东区 3 号楼',
                    'receipts': signed
                        ? [
                            {'status': '已完成', 'elapsedMillis': 800},
                          ]
                        : [],
                  },
                  if (mode == 'functions') ...functionSnapshot,
                },
              };
            case 'catalog':
              return directory.all;
            case 'observatorySessions':
              return {
                for (final p in ['weilai', 'xiqueer', 'daomeng']) p: signed,
              };
            case 'dockRead':
              return saved;
            case 'dockSave':
              saved = args['value'] as String;
              return null;
            case 'moduleAction':
              if (args['route'] == 'xiqueer/checkin') {
                final s = (args['input'] as Map)['start'];
                if (args['op'] == 'checkin') {
                  return {'message': '服务端已受理 · 该节次仍无考勤记录（落库可能有延迟）'};
                }
                if (args['op'] == 'verify') return {'message': '考勤已落库'};
                return list(
                  '签到状态',
                  '签到状态',
                  [
                    {
                      'title': '签到状态',
                      'value': s == 1
                          ? '已结束'
                          : s == 3
                          ? '签到中'
                          : '未发起',
                    },
                    {
                      'title': '签到方式',
                      'value': s == 1
                          ? '二维码'
                          : s == 3
                          ? '定位'
                          : '未发起',
                    },
                    {'title': '考勤记录', 'value': s == 1 ? '正常' : '未知'},
                  ],
                  {
                    'method': s == 1
                        ? 'qrcode'
                        : s == 3
                        ? 'location'
                        : 'none',
                    'submit': s == 3,
                  },
                );
              }
              return switch (args['op']) {
                'campusList' => list('可报名 1 项', '本校活动', [
                  {'title': '校园观星夜', 'note': '周六 19:00 · 天文台', 'id': 'sample'},
                ]),
                'campusEvent' => list(
                  '校园观星夜',
                  '活动详情',
                  [
                    {'title': '活动地点', 'note': '学校天文台'},
                  ],
                  {'join': true},
                ),
                'myRecord' => list('校园观星夜', '活动详情', [
                  {'title': '报名状态', 'value': '已报名'},
                ]),
                'sync' => list('同步完成', '数据更新', [
                  {'title': '课表', 'value': '已更新'},
                ]),
                'device' => list(
                  '洗衣机 01',
                  '可选程序',
                  [
                    {'title': '标准洗', 'id': 'wash', 'value': '¥ 4.00'},
                  ],
                  {'canStart': true},
                ),
                'quote' => list(
                  '¥ 20.00',
                  '订单明细',
                  [
                    {'title': '校园钱包充值', 'value': '¥ 20.00'},
                  ],
                  {'ticket': 'preview'},
                ),
                'order' => list(
                  '标准洗',
                  '订单明细',
                  [
                    {'title': '东区 3 号楼', 'value': '待支付'},
                  ],
                  {'payable': true},
                ),
                'cashier' => list('¥ 4.00', '支付方式', [
                  {'title': '校园钱包', 'id': 'demo', 'enabled': 'true'},
                ]),
                'schools' => {
                  'rows': [
                    {'title': '示例大学', 'id': 'school'},
                  ],
                },
                _ => {},
              };
            case 'observatoryFeature':
              if (mode == 'gradeFailure' && args['route'] == 'xiqueer/grades') {
                return {
                  ...demoGrades('26a'),
                  'rows': [],
                  'metrics': [],
                  'gradeError': '成绩明细读取失败：续期后教务仍拒绝当前会话，请重新登录',
                };
              }
              if (mode == 'consent' && args['route'] == 'daomeng/my') {
                throw PlatformException(
                  code: 'backend_web_session',
                  message: '请授权当前账号',
                );
              }
              if (mode == 'functions') {
                return demoFunction(
                  args['route'] as String,
                  type: args['filter'] as String? ?? 'WASHER',
                  building: args['selection'] as String? ?? '',
                  item: args['item'] as String? ?? '',
                );
              }
              if (args['route'] == 'xiqueer/exams' && mode == 'ok') {
                return demoExams();
              }
              if (args['route'] == 'xiqueer/grades' && mode == 'ok') {
                return demoGrades(args['selection'] as String? ?? '');
              }
              return feature(
                args['route'] as String,
                args['week'] as int? ?? 0,
              );
            default:
              return null;
          }
        });
  });

  Future<void> settle(WidgetTester t) async {
    for (var i = 0; i < 4; i++) {
      await t.pump(const Duration(milliseconds: 200));
      await t.runAsync(
        () => Future<void>.delayed(const Duration(milliseconds: 22)),
      );
    }
    // 图片解码需要真实的异步时间。
    await t.runAsync(() async {
      for (final e in find.byType(Image).evaluate()) {
        await precacheImage((e.widget as Image).image, e);
      }
    });
    await t.pump(const Duration(milliseconds: 200));
  }

  Future<void> shot(WidgetTester t, String name) async {
    await settle(t);
    final boundary = t.renderObject(
      find.byKey(const ValueKey('preview')),
    ) as RenderRepaintBoundary;
    await t.runAsync(() async {
      final image = await boundary.toImage(pixelRatio: 2);
      final png = await image.toByteData(format: ui.ImageByteFormat.png);
      File('${out.path}/$name.png').writeAsBytesSync(png!.buffer.asUint8List());
      image.dispose();
    });
  }

  Future<void> open(
    WidgetTester t, {
    String? route,
    double width = 390,
    double height = 844,
  }) async {
    t.view.devicePixelRatio = 1;
    t.view.physicalSize = Size(width, height);
    addTearDown(t.view.resetPhysicalSize);
    addTearDown(t.view.resetDevicePixelRatio);
    saved = jsonEncode({
      'order': ['stars', 'mine', if (route != null && route != 'mine') route],
      'expanded': ['water'],
    });
    await t.pumpWidget(
      RepaintBoundary(
        key: const ValueKey('preview'),
        child: ObservatoryApp(
          timetableClock: () => mode == 'functions'
              ? DateTime(2026, 12, 13, 13, 42)
              : route == 'xiqueer/checkin'
              ? DateTime(2026, 12, 2, 10, 12)
              : DateTime(2026, 12, 2, 9, 45),
          examClock: examPreviewClock,
        ),
      ),
    );
    await settle(t);
    if (route != null) {
      await t.tap(find.byKey(ValueKey('dock-$route')));
      await settle(t);
    }
  }

  for (final dark in [false, true]) {
    final tag = dark ? 'dark' : 'light';
    if (Platform.environment['WW_ALL_PAGES'] == '1') {
      for (final (route, name) in [
        ('xiqueer/grades', '喜鹊儿'),
        ('weilai/account', '蔚来校园'),
        ('daomeng/account', '到梦空间'),
      ]) {
        testWidgets('access $name $tag', (t) async {
          theme = tag;
          await open(t, route: route);
          await t.tap(find.text('登录$name'));
          await shot(t, 'login-${route.split('/').first}-$tag');
          expect(find.byKey(const ValueKey('module-account')), findsOneWidget);
          if (name == '喜鹊儿') {
            await t.tap(find.text('选择学校'));
            await shot(t, 'school-$tag');
            expect(find.text('搜索学校'), findsOneWidget);
          }
        });
      }
      testWidgets('search matches $tag', (t) async {
        theme = tag;
        await open(t);
        await t.enterText(find.byType(TextField), '消息通知');
        await shot(t, 'search-$tag');
        expect(find.text('3 项匹配'), findsOneWidget);
      });
      for (final (route, button, heading, slug) in [
        ('xiqueer/timetable', '日程', '今日课程', 'day'),
        ('xiqueer/messages', '高等数学调课通知', '详情', 'message'),
        ('xiqueer/checkin', '数据结构', '考勤记录', 'course'),
        ('xiqueer/sync', '同步教务数据', '同步结果', 'sync'),
        ('weilai/devices', '洗衣机 01', '设备详情', 'device'),
        ('weilai/orders', '标准洗', '订单详情', 'order'),
        ('weilai/recharge', '充值 20 元', '费用确认', 'quote'),
        ('daomeng/my', '校园观星夜', '我的活动详情', 'myRecord'),
        ('daomeng/events', '本校可报名活动', '搜索本校活动', 'campusList'),
        ('daomeng/account', '核验网页会话', '获取登录二维码', 'qr'),
        ('water/devices', '东区 3 号楼 · 一层饮水机', '设为默认设备', 'waterDevice'),
      ]) {
        testWidgets('flow $slug $tag', (t) async {
          theme = tag;
          signed = true;
          await open(t, route: route);
          final target = slug == 'device'
              ? find.text('洗衣机 01').first
              : slug == 'waterDevice'
              ? find.text(button).last
              : find.text(button).first;
          await t.ensureVisible(target);
          await t.tap(target);
          await shot(t, 'flow-$slug-$tag');
          expect(find.text(heading), findsWidgets);
          if (slug == 'order' || slug == 'campusList') {
            final order = slug == 'order';
            await t.tap(find.text(order ? '进入收银台' : '校园观星夜').first);
            await shot(t, 'flow-${order ? 'cashier' : 'campusEvent'}-$tag');
            expect(find.text(order ? '订单收银台' : '校园活动详情'), findsWidgets);
          }
        });
      }
      for (final plugin in starPlugins) {
        for (final route in [
          plugin.id,
          for (final f in plugin.features) '${plugin.id}/${f.id}',
        ]) {
          testWidgets('audit $route $tag', (t) async {
            signed = true;
            theme = tag;
            final compact = Platform.environment['WW_COMPACT'] == '1';
            if (compact) {
              t.platformDispatcher.textScaleFactorTestValue = 1.6;
              addTearDown(t.platformDispatcher.clearTextScaleFactorTestValue);
            }
            await open(
              t,
              route: route,
              width: compact ? 320 : 390,
              height: 844,
            );
            final title = route.contains('/')
                ? plugin.feature(route.split('/').last)!.title
                : plugin.name;
            expect(find.text(title), findsWidgets);
            expect(find.text('暂时无法读取'), findsNothing);
            expect(find.text('未登录'), findsNothing);
            await shot(t, 'audit-${route.replaceAll('/', '-')}-$tag');
          });
        }
      }
    }
    for (final plugin in starPlugins) {
      for (final feature in plugin.features) {
        final route = '${plugin.id}/${feature.id}';
        if (const {
          'xiqueer/checkin',
          'xiqueer/timetable',
          'xiqueer/exams',
          'xiqueer/grades',
        }.contains(route)) {
          continue;
        }
        testWidgets('v72 $route $tag', (t) async {
          signed = true;
          theme = tag;
          mode = 'functions';
          final compact = Platform.environment['WW_COMPACT'] == '1';
          if (compact) {
            t.platformDispatcher.textScaleFactorTestValue = 1.6;
            addTearDown(t.platformDispatcher.clearTextScaleFactorTestValue);
          }
          await open(
            t,
            route: route,
            width: compact ? 320 : 404,
            height: compact ? 800 : 972,
          );
          expect(find.text(feature.title), findsWidgets);
          expect(find.text('暂时无法读取'), findsNothing);
          expect(find.text('未登录'), findsNothing);
          await shot(t, '${plugin.id}-${feature.id}-$tag');
          final scroll = t
              .state<ScrollableState>(
                find
                    .descendant(
                      of: find.byType(CustomScrollView),
                      matching: find.byType(Scrollable),
                    )
                    .first,
              )
              .position;
          scroll.jumpTo(scroll.maxScrollExtent);
          await t.pump();
          scroll.jumpTo(scroll.maxScrollExtent);
          await t.pump();
          expect(t.takeException(), isNull);
          await t.pumpWidget(const SizedBox());
        });
      }
    }
    testWidgets('v74 grades and activity access $tag', (t) async {
      theme = tag;
      signed = true;
      mode = 'gradeFailure';
      await open(t, route: 'xiqueer/grades');
      expect(find.text('切换学期'), findsOneWidget);
      await shot(t, 'grade-error-$tag');
      await t.pumpWidget(const SizedBox());
      mode = 'consent';
      await open(t, route: 'daomeng/my');
      expect(find.text('使用当前账号授权'), findsOneWidget);
      await shot(t, 'activity-access-$tag');
      await t.tap(find.text('使用手机号和密码登录'));
      await shot(t, 'activity-login-$tag');
      expect(find.text('登录并授权我的活动'), findsOneWidget);
      await t.pumpWidget(const SizedBox());
    });
    testWidgets('v73 floors $tag', (t) async {
      signed = true;
      theme = tag;
      mode = 'functions';
      await open(t, route: 'weilai/devices', width: 404, height: 915);
      expect(find.text('东区 3 号楼 · 1层'), findsOneWidget);
      expect(find.text('东区 3 号楼 · 2层'), findsOneWidget);
      await shot(t, 'floors-grid-$tag');
      await t.tap(find.byTooltip('列表视图'));
      await shot(t, 'floors-list-$tag');
      expect(find.text('000427'), findsOneWidget);
      await t.tap(find.text('仅看空闲'));
      await shot(t, 'floors-free-$tag');
      expect(find.text('WL01468'), findsNothing);
      await t.pumpWidget(const SizedBox());
    });
    testWidgets('v71 attendance $tag', (t) async {
      theme = tag;
      signed = true;
      await open(t, route: 'xiqueer/checkin', width: 408, height: 930);
      Future<void> tap(Finder f) async {
        await t.tap(f.hitTestable().first);
        await settle(t);
      }

      for (final title in ['线性代数', '物理实验']) {
        await tap(find.text(title));
        await tap(find.byTooltip('关闭'));
      }
      expect(find.text('使用当前位置签到'), findsOneWidget);
      await shot(t, 'checkin-today-$tag');
      await tap(find.text('本周课程'));
      await shot(t, 'checkin-week-$tag');
      await tap(find.text('6'));
      expect(find.text('这天没有课'), findsOneWidget);
      await shot(t, 'checkin-empty-$tag');
      await tap(find.text('4'));
      await tap(find.text('大学英语'));
      await shot(t, 'checkin-other-$tag');
      await tap(find.byTooltip('关闭'));
      await tap(find.text('回到今天'));
      await tap(find.text('数据结构'));
      await shot(t, 'checkin-detail-$tag');
      await tap(find.byTooltip('关闭'));
      await tap(find.text('今日签到'));
      await tap(find.text('签到方式与考勤说明'));
      await shot(t, 'checkin-guide-$tag');
      await tap(find.text('知道了'));
      await tap(find.text('使用当前位置签到'));
      await shot(t, 'checkin-confirm-$tag');
      await tap(find.text('确认签到'));
      expect(find.text('已受理'), findsOneWidget);
      await shot(t, 'checkin-pending-$tag');
      await tap(find.byTooltip('关闭'));
      await tap(find.text('核对考勤记录'));
      expect(find.text('正常'), findsOneWidget);
      await shot(t, 'checkin-receipt-$tag');
      await tap(find.byTooltip('关闭'));
      await shot(t, 'checkin-verified-$tag');
      await t.pumpWidget(const SizedBox());
    });
    testWidgets('v71 compact $tag', (t) async {
      theme = tag;
      signed = true;
      t.platformDispatcher.textScaleFactorTestValue = 1.6;
      addTearDown(t.platformDispatcher.clearTextScaleFactorTestValue);
      await open(t, route: 'xiqueer/checkin', width: 320, height: 800);
      await shot(t, 'checkin-compact-$tag');
      await t.tap(find.text('本周课程'));
      await shot(t, 'checkin-smallweek-$tag');
      await t.tap(find.text('数据结构'));
      await shot(t, 'checkin-smalldetail-$tag');
      await t.pumpWidget(const SizedBox());
    });
    testWidgets('v70 exams $tag', (t) async {
      theme = tag;
      signed = true;
      await open(t, route: 'xiqueer/exams', width: 408, height: 930);
      Future<void> tap(Finder target) async {
        await t.tap(target.hitTestable().first);
        await settle(t);
      }

      expect(find.text('下一场考试 · 明天'), findsOneWidget);
      await shot(t, 'exams-list-$tag');
      await tap(find.byKey(const ValueKey('next-exam')));
      expect(find.text('18 号'), findsOneWidget);
      await shot(t, 'exams-detail-$tag');
      await tap(find.text('在月历中查看'));
      await tap(find.byKey(const ValueKey('exam-date-2026-12-18')));
      expect(find.text('同日 2 场'), findsOneWidget);
      await shot(t, 'exams-month-$tag');
      await tap(find.text('大学物理（二）'));
      expect(find.text('同日 2 场 · 第 2 场'), findsOneWidget);
      await shot(t, 'exams-double-$tag');
      await tap(find.byTooltip('关闭'));
      await tap(find.byTooltip('下一个考试月'));
      expect(find.text('座位待公布'), findsOneWidget);
      await shot(t, 'exams-january-$tag');
      await tap(find.text('下一场'));
      await tap(find.text('另有 1 场考试时间待定'));
      await shot(t, 'exams-pending-$tag');
      await tap(find.text('程序设计基础'));
      await shot(t, 'exams-missing-$tag');
      await tap(find.byTooltip('关闭'));
      await tap(find.text('已过'));
      await shot(t, 'exams-past-$tag');
      await t.pumpWidget(const SizedBox());
    });
    testWidgets('v70 compact $tag', (t) async {
      theme = tag;
      signed = true;
      await open(t, route: 'xiqueer/exams', width: 320, height: 800);
      await shot(t, 'exams-compact-$tag');
      await t.tap(find.text('月历'));
      await settle(t);
      await t.tap(find.byKey(const ValueKey('exam-date-2026-12-18')));
      await shot(t, 'exams-compact-month-$tag');
      t.platformDispatcher.textScaleFactorTestValue = 1.6;
      addTearDown(t.platformDispatcher.clearTextScaleFactorTestValue);
      await shot(t, 'exams-large-month-$tag');
      await t.tap(find.text('清单'));
      await shot(t, 'exams-large-$tag');
      await t.pumpWidget(const SizedBox());
    });
    testWidgets('v69 grades $tag', (t) async {
      theme = tag;
      signed = true;
      await open(t, route: 'xiqueer/grades', width: 408, height: 944);
      Future<void> tap(Finder target) async {
        await t.tap(target.hitTestable().first);
        await settle(t);
      }

      expect(find.text('3.74'), findsOneWidget);
      await shot(t, 'grades-overview-$tag');
      await tap(find.text('数据结构'));
      expect(find.text('25.0%'), findsOneWidget);
      await shot(t, 'grades-detail-$tag');
      await tap(find.text('学期统计说明'));
      await shot(t, 'grades-rules-$tag');
      await tap(find.byTooltip('关闭'));
      await tap(find.text('默认顺序'));
      await shot(t, 'grades-sort-$tag');
      await tap(find.text('成绩从低到高'));
      await tap(find.text('艺术鉴赏'));
      await shot(t, 'grades-letter-$tag');
      await tap(find.byTooltip('关闭'));
      await tap(find.text('2026 年 秋季学期'));
      await shot(t, 'grades-term-$tag');
      await tap(find.byTooltip('关闭'));
      await tap(find.text('成绩从低到高'));
      await tap(find.text('默认顺序'));
      await tap(find.text('对比'));
      expect(find.text('+0.18'), findsOneWidget);
      await shot(t, 'grades-compare-$tag');
      await tap(find.bySemanticsLabel('隐藏成绩'));
      expect(find.text('3.74'), findsNothing);
      await shot(t, 'grades-masked-$tag');
      await t.pumpWidget(const SizedBox());
    });
    testWidgets('v69 compact $tag', (t) async {
      theme = tag;
      signed = true;
      await open(t, route: 'xiqueer/grades', width: 320, height: 808);
      await shot(t, 'grades-compact-$tag');
      await t.tap(find.text('对比'));
      await shot(t, 'grades-compact-compare-$tag');
      t.platformDispatcher.textScaleFactorTestValue = 1.6;
      addTearDown(t.platformDispatcher.clearTextScaleFactorTestValue);
      await shot(t, 'grades-large-compare-$tag');
      await t.tap(find.text('总览'));
      await shot(t, 'grades-large-$tag');
      await t.pumpWidget(const SizedBox());
    });
    testWidgets('v68 timetable preview $tag', (t) async {
      theme = tag;
      signed = true;
      await open(t, route: 'xiqueer/timetable', width: 408, height: 860);
      expect(find.text('下一节 · 25 分钟后'), findsOneWidget);
      await shot(t, 'week-$tag');
      Future<void> tap(Finder f) async {
        await t.tap(f.first);
        await settle(t);
      }

      await tap(find.byKey(const ValueKey('calendar-day-3')));
      expect(find.text('空档 2 小时 15 分钟'), findsOneWidget);
      await shot(t, 'day-$tag');
      await tap(find.text('数据结构'));
      expect(find.text('课程详情'), findsOneWidget);
      await shot(t, 'detail-$tag');
      await tap(find.byTooltip('关闭'));
      await tap(find.text('周表'));
      await tap(find.byKey(const ValueKey('slot-5-5')));
      expect(find.text('同一时段有两门课'), findsOneWidget);
      await shot(t, 'conflict-$tag');
      await tap(find.byTooltip('关闭'));
      await tap(find.text('第 12 周'));
      await shot(t, 'picker-$tag');
      await tap(find.text('13'));
      expect(find.text('周末有课'), findsOneWidget);
      await shot(t, 'weekend-$tag');
      await t.pumpWidget(const SizedBox());
    });
    testWidgets('v68 compact $tag', (t) async {
      theme = tag;
      signed = true;
      await open(t, route: 'xiqueer/timetable', width: 320, height: 800);
      await t.tap(find.text('显示周末'));
      await shot(t, 'compact-$tag');
      t.platformDispatcher.textScaleFactorTestValue = 1.6;
      addTearDown(t.platformDispatcher.clearTextScaleFactorTestValue);
      await shot(t, 'large-$tag');
      await t.tap(find.text('日程'));
      await shot(t, 'large-day-$tag');
      await t.pumpWidget(const SizedBox());
    });
    testWidgets('plugin directory $tag', (t) async {
      theme = tag;
      await open(t, route: 'mine', height: 890, width: 400);
      final manage = find.widgetWithText(InkWell, '管理');
      await t.ensureVisible(manage);
      await t.tap(manage);
      await settle(t);
      expect(find.text('到梦空间'), findsOneWidget);
      await shot(t, 'directory-$tag');
      await t.tap(find.byTooltip('管理到梦空间'));
      await settle(t);
      expect(find.text('移除插件'), findsOneWidget);
      await shot(t, 'menu-$tag');
    });
    testWidgets('home $tag', (t) async {
      theme = tag;
      await open(t);
      await shot(t, '01-home-out-$tag');
    });
    testWidgets('home signed $tag', (t) async {
      theme = tag;
      signed = true;
      await open(t, height: 1500);
      await shot(t, '02-home-in-$tag');
    });
    for (final (n, route) in [
      ('03', 'water'),
      ('04', 'water/start'),
      ('05', 'water/wallet'),
      ('06', 'xiqueer/timetable'),
      ('07', 'daomeng/events'),
      ('08', 'weilai/wallet'),
      ('13', 'weilai/devices'),
      ('09', 'door/open'),
    ]) {
      testWidgets('$route $tag', (t) async {
        theme = tag;
        signed = true;
        await open(
          t,
          route: route,
          height: switch (route) {
            'xiqueer/timetable' || 'daomeng/events' || 'weilai/devices' => 844,
            _ => 1200,
          },
        );
        await shot(t, '$n-${route.replaceAll('/', '-')}-$tag');
      });
    }
    testWidgets('signed out $tag', (t) async {
      theme = tag;
      await open(t, route: 'xiqueer/grades');
      await shot(t, '10-signed-out-$tag');
    });
    testWidgets('loading $tag', (t) async {
      theme = tag;
      signed = true;
      mode = 'loading';
      loadingReply = Completer<Object?>();
      await open(t, route: 'daomeng/events');
      await shot(t, '11-loading-$tag');
      loadingReply.complete(list('0 项', '列表', []));
      await t.pump();
    });
    testWidgets('error $tag', (t) async {
      theme = tag;
      signed = true;
      mode = 'error';
      await open(t, route: 'daomeng/events');
      await shot(t, '12-error-$tag');
    });
    testWidgets('mine $tag', (t) async {
      theme = tag;
      signed = true;
      await open(t, route: 'mine', height: 1900);
      await shot(t, '13-mine-$tag');
    });
    testWidgets('directory $tag', (t) async {
      theme = tag;
      await open(t, route: 'mine');
      final manage = find.widgetWithText(InkWell, '管理');
      await t.ensureVisible(manage);
      await t.tap(manage);
      await settle(t);
      expect(find.byTooltip('管理慧生活'), findsOneWidget);
      await shot(t, '14-directory-$tag');
    });
  }
  testWidgets('home narrow 360', (t) async {
    signed = true;
    await open(t, width: 360, height: 1500);
    await shot(t, '15-home-360');
  });
}
