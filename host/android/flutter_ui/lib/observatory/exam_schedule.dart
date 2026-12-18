/// Current-semester exam data supplied by the signed xiqueer plugin.
/// Calendar keys and start times use the same local civil time as the host.
enum ExamGroup {
  upcoming('待考'),
  pending('待定'),
  past('已过');

  const ExamGroup(this.label);
  final String label;
}

DateTime examDay(DateTime time) => DateTime(time.year, time.month, time.day);
DateTime examMonth(DateTime time) => DateTime(time.year, time.month);
String twoDigits(int number) => number.toString().padLeft(2, '0');

class ExamEntry {
  final String name, kind, room, seat, time, extra;
  final DateTime? date, start;
  final int order;
  ExamEntry._(
    this.name,
    this.kind,
    this.date,
    this.time,
    this.start,
    this.room,
    this.seat,
    this.extra,
    this.order,
  );

  static final _date = RegExp(r'^(\d{4})-(\d{2})-(\d{2})$');
  static final _time = RegExp(r'^(\d{1,2}):(\d\d)$');
  static final _seat = RegExp(r'^(?:座位(?:号)?[：:]?\s*.+|\d+\s*号)$');
  static final _venue = RegExp(
    r'楼|教室|厅|馆|室|校区|中心|机房|考场|线上|操场|体育场|^[a-zA-Z]-?\d{3,}$',
  );
  factory ExamEntry.fromRow(Map<String, dynamic> row, int order) {
    String text(Object? v) {
      final s = v?.toString().trim() ?? '';
      return s == 'null' || s == '—' ? '' : s;
    }

    final parts = text(row['note'])
        .split(' · ')
        .map(text)
        .where((s) => s.isNotEmpty)
        .toList();
    final name = text(row['title']), kind = text(row['value']);
    DateTime? day, start;
    String time = '', room = '', seat = '';
    final extra = <String>[];
    // The v69 bridge joins non-null date, time, room and seat; omitted
    // values do not leave placeholders. Never interpret a lone number as a seat.
    final dm = parts.isEmpty ? null : _date.firstMatch(parts.first);
    if (dm != null) {
      final raw = parts.removeAt(0);
      final y = int.parse(dm[1]!), m = int.parse(dm[2]!), d = int.parse(dm[3]!);
      final value = DateTime(y, m, d);
      if (value.year == y && value.month == m && value.day == d) {
        day = value;
      } else {
        extra.add(raw);
      }
    }
    final tm = parts.isEmpty ? null : _time.firstMatch(parts.first);
    if (tm != null) {
      final raw = parts.removeAt(0);
      final hour = int.parse(tm[1]!), minute = int.parse(tm[2]!);
      if (hour < 24 && minute < 60) {
        time = '${twoDigits(hour)}:${twoDigits(minute)}';
        if (day != null) {
          start = DateTime(day.year, day.month, day.day, hour, minute);
        }
      } else {
        extra.add(raw);
      }
    }
    if (parts.length >= 2) {
      seat = parts.removeLast();
      room = parts.join(' · ');
    } else if (parts.isNotEmpty) {
      final value = parts.single;
      if (_seat.hasMatch(value)) {
        seat = value;
      } else if (_venue.hasMatch(value)) {
        room = value;
      } else {
        extra.add(value);
      }
    }
    return ExamEntry._(
      name.isEmpty ? '未命名考试' : name,
      kind,
      day,
      time,
      start,
      room,
      seat,
      extra.join(' · '),
      order,
    );
  }

  String get seatLabel => seat.isEmpty
      ? '座位待公布'
      : RegExp(r'^\d+$').hasMatch(seat)
      ? '$seat 号'
      : seat;
  ExamGroup group(DateTime now) => start == null
      ? ExamGroup.pending
      : start!.isAfter(now)
      ? ExamGroup.upcoming
      : ExamGroup.past;
  int minutesUntil(DateTime now) => start == null
      ? 0
      : (start!.difference(now).inMilliseconds / 60000).ceil().clamp(
          0,
          1 << 40,
        );
}

class ExamSchedule {
  ExamSchedule(List<ExamEntry> entries, this.now) {
    final known = <ExamEntry>[];
    for (final entry in entries) {
      if (entry.start == null) {
        pending.add(entry);
      } else {
        known.add(entry);
      }
    }
    known.sort((a, b) {
      final diff = a.start!.compareTo(b.start!);
      return diff == 0 ? a.order.compareTo(b.order) : diff;
    });
    for (final e in known) {
      (byDay[e.date!] ??= []).add(e);
      if (e.group(now) == ExamGroup.upcoming) {
        upcoming.add(e);
      } else {
        past.add(e);
      }
    }
    past.sort((a, b) {
      final diff = b.start!.compareTo(a.start!);
      return diff == 0 ? a.order.compareTo(b.order) : diff;
    });
    months = byDay.keys.map(examMonth).toSet().toList();
  }
  final DateTime now;
  final upcoming = <ExamEntry>[], past = <ExamEntry>[], pending = <ExamEntry>[];
  final byDay = <DateTime, List<ExamEntry>>{};
  late final List<DateTime> months;
  ExamEntry? get next => upcoming.firstOrNull;
  DateTime get focus => next?.date ?? past.firstOrNull?.date ?? examDay(now);
  List<ExamEntry> inGroup(ExamGroup g) => switch (g) {
    ExamGroup.upcoming => upcoming,
    ExamGroup.pending => pending,
    ExamGroup.past => past,
  };
  ExamGroup get defaultGroup => next != null
      ? ExamGroup.upcoming
      : pending.isNotEmpty
      ? ExamGroup.pending
      : ExamGroup.past;
  List<ExamEntry> on(DateTime date) => byDay[date] ?? const [];
  DateTime focusIn(DateTime month) {
    final entries = byDay.entries.where((e) => examMonth(e.key) == month);
    return entries
            .where((e) => e.value.any((x) => x.start!.isAfter(now)))
            .firstOrNull
            ?.key ??
        entries.firstOrNull?.key ??
        month;
  }

  static List<DateTime> cells(DateTime month) {
    final first = examMonth(month),
        last = DateTime(month.year, month.month + 1, 0);
    final offset = first.weekday - 1;
    return List.generate(
      ((offset + last.day + 6) ~/ 7) * 7,
      (i) => DateTime(month.year, month.month, 1 - offset + i),
    );
  }
}
