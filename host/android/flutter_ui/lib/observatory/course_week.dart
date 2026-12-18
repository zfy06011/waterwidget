// Normalization for the official timetable and section-schedule responses.
// A course occurrence is never deduplicated by name or by its server ID.
typedef CourseRange = ({int from, int to});

String _text(Object? input) {
  final value = input?.toString().trim();
  return value == null || value == 'null' ? '' : value;
}

int _number(Object? input) => int.tryParse(_text(input)) ?? 0;
String clockText(int minutes) =>
    '${(minutes ~/ 60).toString().padLeft(2, '0')}:${(minutes % 60).toString().padLeft(2, '0')}';
String dateLabel(DateTime d) => '${d.month}月${d.day}日';
String spanText(int minutes) => [
  if (minutes >= 60) '${minutes ~/ 60} 小时',
  if (minutes % 60 != 0) '${minutes % 60} 分钟',
].join(' ');

final _timePair = RegExp(
  r'^(\d{1,2})[:：](\d\d)(?::\d\d)?\s*[-–—~至－]+\s*(\d{1,2})[:：](\d\d)(?::\d\d)?$',
);
CourseRange? parseCourseTime(Object? raw) {
  final m = _timePair.firstMatch(_text(raw));
  if (m == null) return null;
  int part(int n) => int.parse(m[n]!);
  if (part(1) > 23 || part(3) > 23 || part(2) > 59 || part(4) > 59) return null;
  final from = part(1) * 60 + part(2), to = part(3) * 60 + part(4);
  return to > from ? (from: from, to: to) : null;
}

Map<int, CourseRange> sectionClock(List<Map<String, dynamic>> rows) {
  final slots = <int, CourseRange>{};
  for (final row in rows) {
    final m = RegExp(r'^(?:第\s*)?(\d{1,2})\s*(?:节|课时)?$')
        .firstMatch(_text(row['title']));
    final index = _number(m?[1]);
    final time = parseCourseTime(row['value']);
    if (index >= 1 && index <= 24 && time != null) slots[index] = time;
  }
  return slots;
}

DateTime? _monday(Object? raw) {
  final m = RegExp(r'^(\d{4})-(\d\d)-(\d\d)(?:$|[ T])').firstMatch(_text(raw));
  if (m == null) return null;
  final d = DateTime.utc(_number(m[1]), _number(m[2]), _number(m[3]));
  return d.month == _number(m[2]) && d.day == _number(m[3]) && d.weekday == 1
      ? d
      : null;
}

// Keep related disciplines recognizable across weeks, including when order changes.
int _colorFor(String name) {
  if (RegExp('数学|代数|微积分').hasMatch(name) && !name.contains('离散')) return 0;
  if (RegExp('英语|外语|程序').hasMatch(name)) return 1;
  if (RegExp('数据|离散|算法').hasMatch(name)) return 2;
  if (RegExp('物理|化学').hasMatch(name)) return 3;
  if (RegExp('体育|艺术|美术').hasMatch(name)) return 4;
  return name.runes.fold<int>(0, (h, r) => (h * 31 + r) % 997) % 5;
}

class Lesson {
  Lesson(
    this.raw,
    this.day,
    this.start,
    this.end,
    this.order,
    Map<int, CourseRange> clock,
  ) : title = _text(raw['title']),
      time = parseCourseTime(raw['time']) {
    final first = clock[start], last = clock[end];
    if (time == null && first != null && last != null && first.from < last.to) {
      time = (from: first.from, to: last.to);
    }
    final note = _text(raw['note']), parts = note.split(' · ');
    if (parts.length >= 2) {
      room = parts.first;
      teacher = parts.skip(1).join(' · ');
    } else if (RegExp(r'(老师|教授|讲师)$').hasMatch(note)) {
      teacher = note;
    } else if (RegExp(r'\d|场|馆|楼|室|区|厅|教|线上|网络').hasMatch(note)) {
      room = note;
    } else {
      // v3 combines classroom and teacher. A lone name is ambiguous.
      extra = note;
    }
  }
  final Map<String, dynamic> raw;
  final String title;
  final int day, start, end, order;
  CourseRange? time;
  String room = '', teacher = '', extra = '';
  late final int color = _colorFor(title);
  String get location => room;
  String get shortRoom {
    final suffix = RegExp(r'[a-zA-Z]?-?\d{3,5}[a-zA-Z]?$').firstMatch(room);
    if (suffix != null) return suffix[0]!;
    if (room.startsWith('东区') ||
        room.startsWith('西区') ||
        room.startsWith('北区') ||
        room.startsWith('南区')) {
      return room.substring(0, 2);
    }
    return room;
  }

  String get sections => start == end ? '第 $start 节' : '第 $start–$end 节';
  String get timeText => time == null
      ? sections
      : '${clockText(time!.from)}–${clockText(time!.to)}';
  bool overlaps(Lesson other) =>
      day == other.day && start <= other.end && end >= other.start;
}

class CourseBlock {
  CourseBlock(Lesson first) : lessons = [first], end = first.end;
  final List<Lesson> lessons;
  int get day => lessons.first.day;
  int get start => lessons.first.start;
  int end;
  bool get conflict => lessons.length > 1;
}

class CourseWeek {
  CourseWeek(
    Map<String, dynamic> data,
    List<Map<String, dynamic>> rows,
    Map<int, CourseRange> clock,
  ) : monday = _monday(data['caption']),
      number = _number(data['week']) > 60
          ? 0
          : _number(data['week']).clamp(0, 60),
      maxWeek = (_number(data['maxWeek']) <= 0 ? 60 : _number(data['maxWeek']))
          .clamp(1, 60) {
    for (final (order, row) in rows.indexed) {
      final day = _number(row['day']), start = _number(row['start']);
      final end = row['end'] == null ? start : _number(row['end']);
      if (day < 1 ||
          day > 7 ||
          start < 1 ||
          end < start ||
          end > 24 ||
          _text(row['title']).isEmpty) {
        unscheduled.add(row);
        continue;
      }
      lessons.add(Lesson(row, day, start, end, order, clock));
    }
    lessons.sort(
      (a, b) => a.day != b.day
          ? a.day.compareTo(b.day)
          : a.start != b.start
          ? a.start.compareTo(b.start)
          : a.order.compareTo(b.order),
    );
    final boundaries = <int>{for (int i = 1; i <= 11; i += 2) i};
    for (final lesson in lessons) {
      if (blocks.isNotEmpty &&
          blocks.last.day == lesson.day &&
          blocks.last.end >= lesson.start) {
        blocks.last.lessons.add(lesson);
        if (lesson.end > blocks.last.end) blocks.last.end = lesson.end;
      } else {
        blocks.add(CourseBlock(lesson));
      }
      byDay[lesson.day]!.add(lesson);
      if (lesson.time case final t?) {
        starts[lesson.start] = t.from;
        ends[lesson.end] = t.to;
      }
    }
    for (final entry in clock.entries) {
      starts.putIfAbsent(entry.key, () => entry.value.from);
      ends.putIfAbsent(entry.key, () => entry.value.to);
    }
    for (final block in blocks) {
      boundaries
        ..add(block.start)
        ..add(block.end + 1);
      for (int i = 11; i <= block.end; i += 2) {
        boundaries.add(i);
      }
      if (block.conflict) conflicts.add(block);
    }
    cuts = boundaries.toList()..sort();
  }
  final int number, maxWeek;
  final DateTime? monday;
  final lessons = <Lesson>[], unscheduled = <Map<String, dynamic>>[];
  final blocks = <CourseBlock>[], conflicts = <CourseBlock>[];
  final byDay = {for (var i = 1; i <= 7; i++) i: <Lesson>[]};
  final starts = <int, int>{}, ends = <int, int>{};
  late final List<int> cuts;
  bool get weekend => byDay[6]!.isNotEmpty || byDay[7]!.isNotEmpty;
  DateTime? date(int day) => monday?.add(Duration(days: day - 1));
  int? today(DateTime now) {
    if (monday == null) return null;
    final day =
        DateTime.utc(now.year, now.month, now.day).difference(monday!).inDays +
        1;
    return day >= 1 && day <= 7 ? day : null;
  }

  String get term {
    if (monday == null || number == 0) return '本学期';
    final month = monday!.subtract(Duration(days: (number - 1) * 7)).month;
    return month >= 8 || month == 1 ? '秋季学期' : '春季学期';
  }

  Lesson? next(DateTime now) {
    final d = today(now);
    if (d == null) return null;
    final minute = now.hour * 60 + now.minute;
    return lessons
        .where((l) => l.day == d && l.time != null && l.time!.from > minute)
        .firstOrNull;
  }

  Lesson? current(DateTime now) {
    final d = today(now), minute = now.hour * 60 + now.minute;
    return lessons
        .where(
          (l) =>
              l.day == d &&
              l.time != null &&
              l.time!.from <= minute &&
              l.time!.to > minute,
        )
        .firstOrNull;
  }
}
