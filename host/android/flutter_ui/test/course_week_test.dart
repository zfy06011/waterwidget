import 'package:flutter_test/flutter_test.dart';
import 'package:flutter_ui/observatory/course_week.dart';

void main() {
  const meta = {'week': '12', 'maxWeek': 20, 'caption': '2026-11-30'};
  const course = {
    'title': '数据结构',
    'day': '3',
    'start': '3',
    'end': '4',
    'note': '实验楼 C302 · 林老师',
  };
  final school = sectionClock([
    {'title': '第3节', 'value': '10:10--10:55'},
    {'title': '第 4 节', 'value': '11:00–11:45'},
    {'title': '第5节', 'value': '25:00–26:10'},
  ]);

  test('school schedule supplies absent times, real time takes precedence', () {
    final week = CourseWeek(meta, [
      course,
      {...course, 'day': 5, 'time': '09:30–11:00'},
    ], school);
    expect(school.keys, orderedEquals([3, 4]));
    expect(week.lessons.first.timeText, '10:10–11:45');
    expect(week.lessons.last.timeText, '09:30–11:00');
    expect(week.lessons.first.shortRoom, 'C302');
    expect(week.lessons.first.teacher, '林老师');
    expect(week.lessons.last.color, week.lessons.first.color);
    expect(week.term, '秋季学期');
  });
  test('minute boundaries and week rollover use the requested Monday', () {
    final w = CourseWeek(meta, [course], school);
    final now = DateTime(2026, 12, 2, 9, 45);
    expect(w.today(now), 3);
    expect(w.next(now)?.time?.from, 610);
    expect(w.current(DateTime(2026, 12, 2, 10, 10))?.title, '数据结构');
    expect(w.next(DateTime(2026, 12, 2, 10, 10)), isNull);
    expect(w.current(DateTime(2026, 12, 2, 11, 45)), isNull);
    expect(w.today(DateTime(2026, 12, 7)), isNull);
    expect(w.date(7), DateTime.utc(2026, 12, 6));
    final crossing = CourseWeek(
      {...meta, 'caption': '2026-12-28'},
      [course],
      school,
    );
    expect(crossing.date(5), DateTime.utc(2027, 1, 1));
  });
  test('invalid dates and missing end times never fabricate a countdown', () {
    for (final caption in ['', '2026-11-31', '2026-12-01', 'not a date']) {
      final w = CourseWeek({...meta, 'caption': caption}, [course], school);
      expect(w.monday, isNull);
      expect(w.next(DateTime(2026, 12, 2, 9, 45)), isNull);
    }
    final w = CourseWeek(meta, [course], {3: school[3]!});
    expect(w.lessons.first.timeText, '第 3–4 节');
    expect(w.lessons.first.time, isNull);
    expect(w.next(DateTime(2026, 12, 2, 9, 45)), isNull);
    for (final time in ['11:45–10:10', '10:61-11:20', '08:00', '8:30~8:30']) {
      expect(parseCourseTime(time), isNull);
    }
  });
  test('transitive overlaps retain all occurrences, split adjacent bands and include weekends', () {
    final w = CourseWeek(meta, [
      {...course, 'start': 5, 'end': 6},
      {...course, 'start': 4, 'end': 5},
      course,
      {...course, 'start': 7, 'end': 7},
      {...course, 'day': 6, 'start': 11, 'end': 14},
      {...course, 'day': 7, 'start': 24, 'end': 24},
      {...course, 'day': 0},
      {...course, 'end': 25},
    ], {});
    expect(w.weekend, isTrue);
    expect(w.conflicts.single.lessons.length, 3);
    expect(w.conflicts.single.start, 3);
    expect(w.conflicts.single.end, 6);
    expect(w.blocks.length, 4);
    expect(w.unscheduled.length, 2);
    expect(w.cuts, containsAll([3, 7, 8, 11, 15, 24, 25]));
  });
}
