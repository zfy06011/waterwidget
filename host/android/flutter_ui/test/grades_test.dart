import 'dart:async';

import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:flutter_ui/catalog_controller.dart';
import 'package:flutter_ui/observatory/grade_report.dart';
import 'package:flutter_ui/observatory/observatory.dart';

import 'fixtures/directory_catalog.dart';
import 'fixtures/grade_catalog.dart';

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();
  test('official grades preserve text, credits and server GPA', () {
    final term = GradeReport(demoGrades('26a'));
    expect(term.previousId, '26s');
    expect(term.scored.length, 6);
    expect(term.scoreCredits, 16);
    expect(term.pointCredits, 16);
    expect(term.gpa, 3.74);
    expect(term.mean, 88.81);
    expect(term.earned, 16);
    expect(term.items.last.score, '优秀');
    expect(term.items.first.credit, 4);
    expect(term.items.last.numeric, isNull);
    expect(term.items.last.point, isNull);
    final other = GradeReport(demoGrades('25a'));
    expect(other.scored.length, 6);
    expect(other.graded.length, 5);
    expect(other.pointCredits, 15);
    expect(other.scoreCredits, 16);
    expect(GradeReport.shortLabel('2025-2026学年第二学期'), '2026 春季');
    expect(GradeReport.shortLabel('实践学期'), '实践学期');
  });
  test('no inferred points, absent metrics are not zero and equal scores retain order', () {
    final data = GradeReport({
      'rows': [
        {'title': '同名', 'value': '95', 'note': '1.25 学分'},
        {'title': '同名', 'value': '95', 'note': '3.0 学分 · 绩点 3.9'},
        {'title': '未发布', 'note': '绩点 0.0'},
        {'title': '等级', 'value': '合格', 'note': '1.0 学分'},
        {'title': '低分', 'value': '0', 'note': '2.0 学分 · 绩点 0.0'},
      ],
    });
    expect(data.gpa, isNull);
    expect(data.earned, isNull);
    expect(data.items.first.point, isNull);
    expect(data.items[2].credit, isNull);
    expect(data.items[2].score, '—');
    expect(data.ordered(GradeOrder.high).map((x) => x.index), [0, 1, 4, 2, 3]);
    expect(data.ordered(GradeOrder.low).map((x) => x.index), [4, 0, 1, 2, 3]);
    expect(data.ordered(GradeOrder.credits).map((x) => x.index), [
      1,
      4,
      0,
      3,
      2,
    ]);
    expect(data.ordered(GradeOrder.lowPoints).map((x) => x.index), [
      2,
      4,
      1,
      0,
      3,
    ]);
    expect(data.items.map((e) => e.index), [0, 1, 2, 3, 4]);
  });
  final messenger =
      TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger;
  final reads = <Map>[], cancelled = <int>[];
  late FutureOr<Map<String, dynamic>> Function(String) reply;
  setUp(() {
    reads.clear();
    cancelled.clear();
    reply = demoGrades;
    messenger.setMockMethodCallHandler(CatalogController.channel, (call) async {
      final args = call.arguments as Map? ?? {};
      return switch (call.method) {
        'bootstrap' => {'books': [], 'favorites': [], 'reduced': true},
        'catalog' => DirectoryCatalog().all,
        'dockRead' => '{"order":["stars","mine","xiqueer/grades"]}',
        'observatorySessions' => {
          'xiqueer': true,
          'owners': {'xiqueer': 'school-A'},
        },
        'observatoryFeature' => (() async {
          reads.add(args);
          return await reply(args['selection'] as String);
        })(),
        'cancelObservatoryFeature' => (() {
          cancelled.add(args['request'] as int);
          return null;
        })(),
        _ => null,
      };
    });
  });
  tearDown(
    () => messenger.setMockMethodCallHandler(CatalogController.channel, null),
  );
  Future<void> tap(WidgetTester t, Finder f) async {
    await t.tap(f.hitTestable().first);
    await t.pumpAndSettle();
  }

  Future<void> open(WidgetTester t) async {
    t.view.devicePixelRatio = 1;
    t.view.physicalSize = const Size(408, 950);
    addTearDown(t.view.resetPhysicalSize);
    addTearDown(t.view.resetDevicePixelRatio);
    await t.pumpWidget(const ObservatoryApp());
    await t.pumpAndSettle();
    await tap(t, find.byKey(const ValueKey('dock-xiqueer/grades')));
  }

  Future<void> resume(WidgetTester t, {bool hidden = false}) async {
    for (final state in [
      AppLifecycleState.inactive,
      if (hidden) ...[
        AppLifecycleState.hidden,
        AppLifecycleState.paused,
        AppLifecycleState.hidden,
        AppLifecycleState.inactive,
      ],
      AppLifecycleState.resumed,
    ]) {
      t.binding.handleAppLifecycleStateChanged(state);
      await t.pump();
    }
    await t.pumpAndSettle();
  }

  testWidgets(
    'v74 screenshot focus changes preserve comparison and avoid grade requests',
    (t) async {
      await open(t);
      await tap(t, find.text('对比'));
      expect(reads, hasLength(2));
      for (int i = 0; i < 3; i++) {
        await resume(t);
      }
      await resume(t, hidden: true);
      expect(find.text('总览'), findsOneWidget);
      expect(find.text('+0.18'), findsOneWidget);
      expect(reads, hasLength(2));
      expect(cancelled, isEmpty);
      await t.pumpWidget(const SizedBox());
    },
  );
  testWidgets(
    'v74 screenshot cannot trigger a new request or login after an auth error',
    (t) async {
      reply = (_) => throw PlatformException(
        code: 'backend_session',
        message: '会话异常，请重新登录',
      );
      await open(t);
      await resume(t);
      await resume(t, hidden: true);
      expect(find.text('会话异常，请重新登录'), findsOneWidget);
      expect(reads, hasLength(1));
      reply = demoGrades;
      await tap(t, find.text('重新加载'));
      expect(reads, hasLength(2));
      expect(find.text('数据结构'), findsOneWidget);
      await t.pumpWidget(const SizedBox());
    },
  );
  testWidgets(
    'v74 grade failure has term picker and never fabricates an empty transcript',
    (t) async {
      reply = (id) => id.isEmpty
          ? {
              ...demoGrades('26a'),
              'rows': [],
              'metrics': [],
              'gradeError': '成绩明细读取失败：续期后教务仍拒绝当前会话',
            }
          : demoGrades(id);
      await open(t);
      expect(find.text('该学期暂无成绩'), findsNothing);
      await tap(t, find.text('切换学期'));
      await tap(t, find.text(demoTerms['26s']!));
      expect(find.text('3.56'), findsOneWidget);
      expect(reads.last['selection'], '26s');
      expect(reads.last['owner'], 'school-A');
      await t.pumpWidget(const SizedBox());
    },
  );
  testWidgets('overview defers extra reads and swaps terms locally', (t) async {
    await open(t);
    expect(reads, hasLength(1));
    expect(find.text('3.74'), findsOneWidget);
    await tap(t, find.text('对比'));
    expect(reads.map((r) => r['selection']), ['', '26s']);
    expect(reads.every((r) => r['owner'] == 'school-A'), isTrue);
    expect(find.text('+0.18'), findsOneWidget);
    expect(find.text('+3.37'), findsOneWidget);
    await tap(t, find.byTooltip('交换学期'));
    expect(find.text('-0.18'), findsOneWidget);
    expect(find.text('程序设计基础'), findsOneWidget);
    await tap(t, find.text('参照学期'));
    await tap(t, find.text(demoTerms['25a']!));
    expect(reads.last['selection'], '25a');
    expect(find.text('+0.03'), findsOneWidget);
    await tap(t, find.text('总览'));
    expect(find.text('3.56'), findsOneWidget);
    await tap(t, find.text('对比'));
    expect(reads, hasLength(3));
    await t.pumpWidget(const SizedBox());
  });
  testWidgets(
    'hidden grades restore source order and hide detail, weight and comparison',
    (t) async {
      await open(t);
      await tap(t, find.text('默认顺序'));
      await tap(t, find.text('成绩从低到高'));
      double y(String name) => t.getTopLeft(find.text(name)).dy;
      expect(y('大学物理（二）'), lessThan(y('数据结构')));
      await tap(t, find.bySemanticsLabel('隐藏成绩'));
      expect(y('大学物理（二）'), greaterThan(y('数据结构')));
      for (final value in ['95', '优秀', '88.81', '3.74', '16.0']) {
        expect(find.text(value), findsNothing);
      }
      await tap(t, find.text('数据结构'));
      expect(find.text('课程详情'), findsOneWidget);
      expect(find.text('25.0%'), findsNothing);
      expect(find.text('95'), findsNothing);
      await tap(t, find.byTooltip('关闭'));
      await tap(t, find.text('对比'));
      expect(find.text('+0.18'), findsNothing);
      expect(find.text('3.56'), findsNothing);
      await tap(t, find.bySemanticsLabel('显示成绩'));
      expect(find.text('+0.18'), findsOneWidget);
      await tap(t, find.bySemanticsLabel('按成绩排序'));
      expect(y('数据结构'), lessThan(y('大学物理（二）')));
      await t.pumpWidget(const SizedBox());
    },
  );
  testWidgets(
    'closing comparison cancels the request and discards a late response',
    (t) async {
      final delayed = Completer<Map<String, dynamic>>();
      reply = (id) => id == '26s' ? delayed.future : demoGrades(id);
      await open(t);
      await tap(t, find.text('对比'));
      final req = reads.last['request'];
      await tap(t, find.text('总览'));
      expect(cancelled, contains(req));
      delayed.complete(demoGrades('26s'));
      await t.pumpAndSettle();
      expect(find.text('3.56'), findsNothing);
      expect(find.text('3.74'), findsOneWidget);
      await t.pumpWidget(const SizedBox());
    },
  );
  testWidgets(
    'failed and mismatched responses never relabel the loaded report',
    (t) async {
      var tries = 0;
      reply = (id) {
        if (id == '26s') {
          tries++;
          if (tries == 1) throw PlatformException(code: 'offline');
          if (tries == 2) return demoGrades('26a');
        }
        return demoGrades(id);
      };
      await open(t);
      await tap(t, find.text('对比'));
      expect(find.text('重试'), findsOneWidget);
      expect(find.text('数据结构'), findsOneWidget);
      await tap(t, find.text('重试'));
      expect(find.textContaining('学期列表已变化'), findsOneWidget);
      expect(find.text('3.74'), findsOneWidget);
      await tap(t, find.text('重试'));
      expect(find.text('+0.18'), findsOneWidget);
      expect(find.text('重试'), findsNothing);
      await t.pumpWidget(const SizedBox());
    },
  );
  testWidgets('empty term and no alternative term have safe controls', (
    t,
  ) async {
    reply = (id) => {
      'rows': [],
      'caption': '实践学期',
      'selected': 'only',
      'options': [],
    };
    await open(t);
    expect(find.text('该学期暂无成绩'), findsOneWidget);
    await tap(t, find.text('对比'));
    expect(find.textContaining('暂时无法对比'), findsOneWidget);
    expect(reads, hasLength(1));
    await t.pumpWidget(const SizedBox());
  });
  testWidgets('multiple term changes discard superseded responses', (t) async {
    final slow = Completer<Map<String, dynamic>>();
    reply = (id) => id == '26s' ? slow.future : demoGrades(id);
    await open(t);
    await tap(t, find.text(demoTerms['26a']!));
    await tap(t, find.text(demoTerms['26s']!));
    await tap(t, find.text(demoTerms['26a']!));
    await tap(t, find.text(demoTerms['25a']!));
    expect(cancelled, contains(reads[1]['request']));
    slow.complete(demoGrades('26s'));
    await t.pumpAndSettle();
    expect(find.text('3.53'), findsOneWidget);
    expect(find.text('3.56'), findsNothing);
    await t.pumpWidget(const SizedBox());
  });
}
