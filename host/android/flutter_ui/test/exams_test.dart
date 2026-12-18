import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:flutter_ui/catalog_controller.dart';
import 'package:flutter_ui/observatory/observatory.dart';
import 'package:flutter_ui/observatory/exam_schedule.dart';

import 'fixtures/directory_catalog.dart';
import 'fixtures/exam_catalog.dart';

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();
  ExamEntry make(String note, [int i = 0]) =>
      ExamEntry.fromRow({'title': '考试 $i', 'note': note}, i);
  test(
    'official compact rows keep the room, leading zeroes and unknown data',
    () {
      final e = make('2026-12-16 · 14:30 · 第二教学楼 B106 · 06');
      expect(e.start, DateTime(2026, 12, 16, 14, 30));
      expect(e.room, '第二教学楼 B106');
      expect(e.seat, '06');
      expect(e.seatLabel, '06 号');
      expect(make('2026-12-16 · 14:30 · 第二教学楼 B106').seat, isEmpty);
      final ambiguous = make('2026-12-16 · 14:30 · 208');
      expect(ambiguous.seat, isEmpty);
      expect(ambiguous.extra, '208');
      expect(make('2026-12-16 · 14:30 · 08号').seatLabel, '08号');
      expect(make('2026-12-16 · 14:30 · A座 · 210室 · 05').room, 'A座 · 210室');
    },
  );
  test('incomplete, impossible and unrecognized dates stay pending', () {
    for (final note in [
      '2026-02-29 · 09:00',
      '2026-12-14 · 24:01',
      '14:30 · 西区教学楼',
      '2026-12-18 · 外语楼 · 02',
      '计算中心',
      '',
    ]) {
      final e = make(note);
      expect(e.start, isNull, reason: note);
      expect(e.group(examPreviewClock()), ExamGroup.pending);
    }
    expect(make('2026-12-18 · 外语楼 · 02').date, DateTime(2026, 12, 18));
  });
  test(
    'round to the next minute, and transition exactly at the start time',
    () {
      final e = make('2026-12-14 · 09:00 · A203 · 18');
      expect(e.minutesUntil(examPreviewClock()), 870);
      expect(e.minutesUntil(DateTime(2026, 12, 14, 8, 59, 59)), 1);
      expect(e.group(DateTime(2026, 12, 14, 9)), ExamGroup.past);
      expect(e.minutesUntil(DateTime(2026, 12, 14, 9)), 0);
    },
  );
  test('month is Monday-first, includes leap day and rolls to January', () {
    for (final m in [
      DateTime(2024, 2),
      DateTime(2026, 12),
      DateTime(2027, 1),
      DateTime(2026, 8),
    ]) {
      final dates = ExamSchedule.cells(m);
      expect(dates.first.weekday, DateTime.monday);
      expect(dates.last.weekday, DateTime.sunday);
      expect(dates.length % 7, 0);
      expect(
        dates.where((d) => d.month == m.month).length,
        DateTime(m.year, m.month + 1, 0).day,
      );
    }
    expect(ExamSchedule.cells(DateTime(2026, 12)).last, DateTime(2027, 1, 3));
    expect(ExamSchedule.cells(DateTime(2026, 8)), hasLength(42));
  });
  test('timeline sorts mixed sources, retains simultaneous exams and selects an exam month', () {
    final s = ExamSchedule([
      make('2027-01-05 · 10:00', 0),
      make('2026-12-18 · 15:00', 1),
      make('2026-12-18 · 09:00', 2),
      make('2026-12-08 · 09:00', 3),
      make('2026-12-18 · 09:00', 4),
      make('计算中心', 5),
      make('2026-12-09 · 09:00', 6),
    ], examPreviewClock());
    expect(s.upcoming.map((e) => e.order), [2, 4, 1, 0]);
    expect(s.on(s.focus).map((e) => e.order), [2, 4, 1]);
    expect(s.past.map((e) => e.order), [6, 3]);
    expect(s.pending.single.order, 5);
    expect(s.focusIn(DateTime(2027, 1)), DateTime(2027, 1, 5));
  });
  final messenger =
      TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger;
  final reads = <Map>[];
  late DateTime now;
  late String owner;
  late Map<String, dynamic> data;
  setUp(() {
    now = examPreviewClock();
    owner = 'A';
    reads.clear();
    data = demoExams();
    messenger.setMockMethodCallHandler(CatalogController.channel, (call) async {
      switch (call.method) {
        case 'bootstrap':
          return {'books': [], 'favorites': [], 'reduced': true};
        case 'catalog':
          return DirectoryCatalog().all;
        case 'dockRead':
          return '{"order":["stars","mine","xiqueer/exams"]}';
        case 'observatorySessions':
          return {
            'xiqueer': true,
            'owners': {'xiqueer': owner},
          };
        case 'observatoryFeature':
          reads.add(call.arguments as Map);
          return data;
        default:
          return null;
      }
    });
  });
  tearDown(
    () => messenger.setMockMethodCallHandler(CatalogController.channel, null),
  );
  Future<void> tap(WidgetTester t, Finder f) async {
    await t.tap(f.hitTestable().first);
    await t.pumpAndSettle();
  }

  Future<void> launch(WidgetTester t, {double width = 408}) async {
    t.view.devicePixelRatio = 1;
    t.view.physicalSize = Size(width, 950);
    addTearDown(t.view.resetPhysicalSize);
    addTearDown(t.view.resetDevicePixelRatio);
    await t.pumpWidget(ObservatoryApp(examClock: () => now));
    await t.pumpAndSettle();
    await tap(t, find.byKey(const ValueKey('dock-xiqueer/exams')));
  }

  testWidgets(
    'default ticket, live countdown and next-exam rollover without network reads',
    (t) async {
      now = DateTime(2026, 12, 14, 8, 59);
      await launch(t);
      expect(find.text('月历'), findsOneWidget);
      expect(find.text('数据结构'), findsOneWidget);
      expect(find.text('下一场考试 · 今天'), findsOneWidget);
      expect(find.textContaining('01 分钟'), findsOneWidget);
      now = DateTime(2026, 12, 14, 9);
      await t.pump(const Duration(minutes: 1));
      await t.pumpAndSettle();
      expect(find.text('数据结构'), findsNothing);
      expect(
        find.descendant(
          of: find.byKey(const ValueKey('next-exam')),
          matching: find.text('线性代数'),
        ),
        findsOneWidget,
      );
      await tap(t, find.text('已过'));
      expect(find.text('数据结构'), findsOneWidget);
      expect(reads, hasLength(1));
      await t.pumpWidget(const SizedBox());
    },
  );
  testWidgets(
    'date shortcuts, both exams on one day, sheet, calendar and pending link',
    (t) async {
      await launch(t);
      await tap(t, find.text('月历'));
      expect(find.text('12月14日 · 周一'), findsOneWidget);
      await tap(t, find.byKey(const ValueKey('exam-date-2026-12-18')));
      expect(find.text('同日 2 场'), findsOneWidget);
      expect(
        t.getTopLeft(find.text('大学英语（三）')).dy,
        lessThan(t.getTopLeft(find.text('大学物理（二）')).dy),
      );
      await tap(t, find.text('大学物理（二）'));
      expect(find.text('同日 2 场 · 第 2 场'), findsOneWidget);
      await tap(t, find.text('返回考试清单'));
      await tap(t, find.bySemanticsLabel(RegExp('在月历中查看12月16日')));
      expect(find.text('06 号'), findsOneWidget);
      await tap(t, find.byTooltip('下一个考试月'));
      expect(find.text('2027 年 1 月'), findsOneWidget);
      expect(find.text('座位待公布'), findsOneWidget);
      await tap(t, find.text('下一场'));
      await tap(t, find.byKey(const ValueKey('exam-date-2026-12-13')));
      expect(find.text('当天没有已排定的考试'), findsOneWidget);
      await tap(t, find.text('另有 1 场考试时间待定'));
      expect(find.text('程序设计基础'), findsOneWidget);
      expect(reads.single['owner'], 'A');
      await t.pumpWidget(const SizedBox());
    },
  );
  testWidgets(
    'empty term, unknown rows and only past exams have accessible states',
    (t) async {
      for (final note in [null, '计算中心', '2026-10-19 · 09:30 · 西校区 · 03']) {
        data = {
          'loggedIn': true,
          'rows': [
            if (note != null) {'title': '课程甲', 'note': note},
          ],
        };
        await launch(t, width: 320);
        expect(find.byKey(const ValueKey('next-exam')), findsNothing);
        if (note == null) {
          expect(find.text('暂无本学期考试安排'), findsOneWidget);
        } else {
          expect(find.text('课程甲'), findsOneWidget);
        }
        await tap(t, find.text('月历'));
        expect(find.text('清单'), findsOneWidget);
        await t.pumpWidget(const SizedBox());
        await t.pump();
      }
    },
  );
  testWidgets(
    'account replacement closes an open exam sheet and clears the private ticket',
    (t) async {
      await launch(t);
      await tap(t, find.byKey(const ValueKey('next-exam')));
      expect(find.text('考试详情'), findsOneWidget);
      owner = 'B';
      data = {'loggedIn': true, 'rows': []};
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
      await t.pumpAndSettle();
      expect(find.byType(BottomSheet), findsNothing);
      expect(find.text('数据结构'), findsNothing);
      expect(find.text('暂无本学期考试安排'), findsOneWidget);
      expect(reads.last['owner'], 'B');
      await t.pumpWidget(const SizedBox());
    },
  );
  testWidgets('small screen, large fonts and long classroom names fit', (
    t,
  ) async {
    t.platformDispatcher.textScaleFactorTestValue = 1.8;
    addTearDown(t.platformDispatcher.clearTextScaleFactorTestValue);
    data = {
      'loggedIn': true,
      'rows': [
        {
          'title': '大学英语拓展阅读与写作综合考试（二）',
          'note': '2026-12-18 · 09:30 · 东校区第一综合教学楼第六层 A608 · 018',
        },
      ],
    };
    await launch(t, width: 320);
    expect(t.takeException(), isNull);
    await tap(t, find.text('月历'));
    expect(t.takeException(), isNull);
    await t.pumpWidget(const SizedBox());
  });
}
