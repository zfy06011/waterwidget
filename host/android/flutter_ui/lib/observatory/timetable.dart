part of 'observatory.dart';

const _weekdays = '一二三四五六日';
const _timetableRoute = 'xiqueer/timetable';
typedef _CourseInk = ({Color tile, Color deep, Color dot});

class _StudyColors {
  _StudyColors(this.dark);
  final bool dark;
  Color pick(int day, int night) => Color(dark ? night : day);
  Color get sky => pick(0xfff6f8fe, 0xff0c1526);
  Color get sheet => pick(0xffffffff, 0xff15223a);
  Color get ink => pick(0xff152845, 0xfff1f5ff);
  Color get low => pick(0xff566b87, 0xffabbcd7);
  Color get line => pick(0xffe2e8f4, 0xff2a3852);
  Color get blue => pick(0xff3158b1, 0xffa6c2ff);
  Color get frost => pick(0xffe7efff, 0xff233c69);
  Color get slate => pick(0xffedf1f9, 0xff1d2c45);
  _CourseInk tone(int id) {
    final (fill, text, dot) = (dark
        ? const [
            (0xff203a65, 0xffc3dcff, 0xff80aaff),
            (0xff163f41, 0xffa3e6d9, 0xff64d7c7),
            (0xff352e58, 0xffdeccff, 0xffc3a2ff),
            (0xff493328, 0xffffceaa, 0xffffb881),
            (0xff4b293e, 0xffffc1d8, 0xffef91bf),
          ]
        : const [
            (0xffe2ebff, 0xff214c9b, 0xff507ad4),
            (0xffdcf3ed, 0xff175f58, 0xff369983),
            (0xffede7fc, 0xff624097, 0xff9061c9),
            (0xffffe9d8, 0xff924719, 0xffd38046),
            (0xfffbe3eb, 0xff993f69, 0xffca6889),
          ])[id];
    return (tile: Color(fill), deep: Color(text), dot: Color(dot));
  }

  BoxDecoration box(
    double radius, {
    Color? fill,
    Color? border,
    bool raised = false,
  }) => BoxDecoration(
    color: fill ?? sheet,
    borderRadius: BorderRadius.circular(radius),
    border: border == null ? null : Border.all(color: border),
    boxShadow: raised
        ? [
            BoxShadow(
              color: pick(0x131b3360, 0x34000000),
              blurRadius: 12,
              offset: const Offset(0, 3),
            ),
          ]
        : null,
  );
  TextStyle text(double size, {Color? color, bool bold = false}) => TextStyle(
    color: color ?? ink,
    fontSize: size,
    height: 1.38,
    fontWeight: bold ? FontWeight.w600 : FontWeight.w400,
    fontFeatures: const [ui.FontFeature.tabularFigures()],
  );
}

// Owned by one service route. A week change replaces the content but not the selection.
class _CalendarPrefs {
  int? day;
  bool weekends = false;
  Map<int, CourseRange>? clock;
}

class _Timetable extends StatefulWidget {
  const _Timetable(this.service, this.data, {super.key});
  final _ServiceState service;
  final Map<String, dynamic> data;
  @override
  State<_Timetable> createState() => _TimetableState();
}

class _TimetableState extends State<_Timetable> {
  _ServiceState get service => widget.service;
  _ShellState get host => service.h;
  _CalendarPrefs get prefs => service.calendar;
  late CourseWeek week;
  late _StudyColors colors;
  late DateTime now;
  Timer? timer;
  int? scheduleRequest;
  bool get daily => prefs.day != null;
  int? get today => week.today(now);
  int get minute => now.hour * 60 + now.minute;
  bool get wideText => MediaQuery.textScalerOf(context).scale(14) > 18;
  bool get narrow => MediaQuery.sizeOf(context).width <= 355;
  bool get seven => week.weekend || prefs.weekends;
  String weekday(int d) => '周${_weekdays[d - 1]}';
  String when(int d) => week.date(d) == null
      ? weekday(d)
      : '${dateLabel(week.date(d)!)} · ${weekday(d)}';
  DateTime readTime() =>
      context
          .findAncestorWidgetOfExactType<ObservatoryApp>()
          ?.timetableClock
          ?.call() ??
      DateTime.now();
  CourseWeek readWeek() => CourseWeek(
    widget.data,
    _rows(widget.data['rows']),
    prefs.clock ?? const {},
  );
  @override
  void initState() {
    super.initState();
    week = readWeek();
    now = readTime();
    tick();
    if (prefs.clock == null && week.lessons.any((l) => l.time == null)) {
      unawaited(loadClock());
    }
  }

  void tick() {
    timer = Timer(Duration(seconds: 60 - now.second), () {
      if (!mounted) return;
      final next = readTime();
      if (service.current &&
          host.widget.active &&
          service.week == 0 &&
          today != null &&
          week.today(next) == null) {
        service.again();
        return;
      }
      setState(() => now = next);
      tick();
    });
  }

  Future<void> loadClock() async {
    final request = scheduleRequest = ++_readSerial;
    final owner = host.ownerFor('xiqueer');
    try {
      final result = await _fetch(
        'xiqueer/schedule',
        request: request,
        owner: owner,
      );
      if (!mounted ||
          host.ownerFor('xiqueer') != owner ||
          !host.enabled('xiqueer')) {
        return;
      }
      final clock = sectionClock(_rows(result['rows']));
      if (clock.isNotEmpty) {
        setState(() {
          prefs.clock = clock;
          week = readWeek();
        });
      }
    } on PlatformException {
      // An unavailable school clock must not hide the timetable or invent times.
    } on MissingPluginException {
      // Older test hosts may provide only the timetable.
    } finally {
      scheduleRequest = null;
    }
  }

  @override
  void dispose() {
    timer?.cancel();
    if (scheduleRequest case final id?) unawaited(_cancelRead(id));
    super.dispose();
  }

  void changeWeek(int w) {
    if (w == 0) prefs.day = daily ? now.weekday : null;
    service.setWeek(w);
  }

  void changeDay(int? day) => setState(() => prefs.day = day);
  void toggle() =>
      changeDay(daily ? null : today ?? week.lessons.firstOrNull?.day ?? 1);
  void refresh() {
    prefs.clock = null;
    service.again();
  }

  @override
  Widget build(BuildContext c) {
    colors = _StudyColors(_palette(c).dark);
    final p = colors;
    final gutter = narrow ? 8.0 : 14.0;
    final inset = math.max(gutter, (MediaQuery.sizeOf(c).width - 540) / 2);
    final bottom =
        MediaQuery.paddingOf(c).bottom +
        24 +
        (host.dockVisible ? _dockHeight(c, tabs: host.dock.length) : 0) +
        (host.waterInProgress ? _waterPillHeight(c) + _waterPillGap : 0);
    return ColoredBox(
      color: p.sky,
      child: RefreshIndicator(
        onRefresh: () async {
          refresh();
          final owner = service;
          await WidgetsBinding.instance.endOfFrame;
          if (owner.mounted) {
            try {
              await owner.pending;
            } on Exception {
              // The service FutureBuilder provides the retry and login controls.
            }
          }
        },
        child: TweenAnimationBuilder<double>(
          key: ValueKey((prefs.day, week.number, prefs.weekends)),
          tween: Tween(begin: host.still ? 1.0 : 0.0, end: 1.0),
          duration: Duration(milliseconds: host.still ? 0 : 230),
          curve: Curves.easeOut,
          builder: (c, t, child) => Transform.translate(
            offset: Offset(7 * (1 - t), 0),
            child: Opacity(opacity: .7 + .3 * t, child: child),
          ),
          child: CustomScrollView(
            key: ValueKey(
              'calendar:${service.widget.address.key}:${week.number}:${prefs.day}',
            ),
            physics: const AlwaysScrollableScrollPhysics(),
            slivers: [
              SliverPadding(
                padding: EdgeInsets.fromLTRB(inset, 16, inset, bottom),
                sliver: SliverMainAxisGroup(
                  slivers: [
                    SliverToBoxAdapter(child: header()),
                    if (!daily && week.lessons.isNotEmpty)
                      SliverToBoxAdapter(child: hero()),
                    SliverToBoxAdapter(child: weekBar()),
                    if (daily)
                      ...timeline(prefs.day!)
                    else if (week.lessons.isNotEmpty) ...[
                      SliverToBoxAdapter(child: grid()),
                      SliverToBoxAdapter(child: footer()),
                    ] else if (week.unscheduled.isEmpty)
                      SliverToBoxAdapter(child: _empty(c, '本周没有课')),
                    if (week.unscheduled.isNotEmpty)
                      _ModuleRecordSection(
                        tint: p.blue,
                        glyph: 'scheduleGrid',
                        groups: [(label: '其他课程', rows: week.unscheduled)],
                        link: (row) =>
                            () => host.go(_timetableRoute, detail: row),
                      ),
                  ],
                ),
              ),
            ],
          ),
        ),
      ),
    );
  }

  Widget header() {
    final p = colors, d = prefs.day;
    final date = d == null ? null : week.date(d);
    final title = d == null
        ? '我的课表'
        : date == null
        ? weekday(d)
        : narrow || wideText
        ? dateLabel(date)
        : when(d);
    return Padding(
      padding: const EdgeInsets.fromLTRB(2, 1, 2, 12),
      child: Row(
        children: [
          Expanded(
            child: _press(
              context,
              Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Row(
                    children: [
                      Icon(Icons.chevron_left_rounded, size: 15, color: p.blue),
                      Flexible(
                        child: Text(
                          wideText && narrow ? '喜鹊儿' : '喜鹊儿  /  ${week.term}',
                          style: p.text(12, color: p.blue, bold: true),
                        ),
                      ),
                    ],
                  ),
                  Semantics(
                    header: true,
                    child: Text(
                      title,
                      style: _serif(
                        context,
                        narrow ? 23 : 25,
                        spacing: 1,
                        color: p.ink,
                      ).copyWith(fontWeight: FontWeight.w700, height: 1.36),
                    ),
                  ),
                ],
              ),
              daily ? () => changeDay(null) : host.back,
              label: daily ? '返回周表' : '返回',
            ),
          ),
          const SizedBox(width: 5),
          Container(
            decoration: p.box(13, fill: p.frost),
            child: _press(
              context,
              Padding(
                padding: const EdgeInsets.symmetric(
                  horizontal: 10,
                  vertical: 9,
                ),
                child: Row(
                  mainAxisSize: MainAxisSize.min,
                  children: [
                    Icon(
                      daily
                          ? Icons.calendar_month_outlined
                          : Icons.format_list_bulleted_rounded,
                      color: p.blue,
                      size: 17,
                    ),
                    const SizedBox(width: 4),
                    Text(
                      daily ? '周表' : '日程',
                      style: p.text(13, color: p.blue, bold: true),
                    ),
                  ],
                ),
              ),
              toggle,
            ),
          ),
          const SizedBox(width: 9),
          Container(
            width: 42,
            height: 42,
            decoration: p.box(15, border: p.line),
            child: _press(
              context,
              Icon(
                p.dark ? Icons.light_mode_outlined : Icons.dark_mode_outlined,
                color: p.ink,
                size: 19,
              ),
              host.changeTheme,
              label: '切换深浅主题',
            ),
          ),
        ],
      ),
    );
  }

  Widget hero() {
    final next = week.next(now), current = week.current(now);
    final upcoming = week.lessons
        .where((x) => today != null && x.day > today!)
        .firstOrNull;
    final untimed = week.lessons
        .where((l) => l.day == today && l.time == null)
        .firstOrNull;
    final course = next ?? current ?? untimed ?? upcoming ?? week.lessons.first;
    final label = next != null
        ? '下一节 · ${spanText(next.time!.from - minute)}后'
        : current != null
        ? '正在上课 · ${spanText(current.time!.to - minute)}后下课'
        : untimed != null
        ? '今日课程 · 时间未提供'
        : upcoming != null
        ? '下一节 · ${when(course.day)}'
        : today != null &&
              course.time != null &&
              week.lessons.every((x) => x.time != null)
        ? '本周课程已结束 · 回顾首课'
        : '${when(course.day)} · 本周首课';
    final pad = narrow ? 12.0 : 17.0;
    return Container(
      decoration: BoxDecoration(
        borderRadius: BorderRadius.circular(21),
        gradient: LinearGradient(
          begin: const Alignment(-1, -.6),
          end: const Alignment(1, .6),
          stops: const [0, .56, 1],
          colors: [
            const Color(0xff192f68),
            const Color(0xff294b9d),
            colors.pick(0xff406ecf, 0xff35529e),
          ],
        ),
        boxShadow: const [
          BoxShadow(
            color: Color(0x1c153d83),
            blurRadius: 14,
            offset: Offset(0, 6),
          ),
        ],
      ),
      clipBehavior: Clip.antiAlias,
      child: _press(
        context,
        CustomPaint(
          painter: _StudyPlanet(narrow || wideText),
          child: Padding(
            padding: EdgeInsets.fromLTRB(pad, 14, pad, 15),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Padding(
                  padding: EdgeInsets.only(
                    right: narrow || wideText ? 66 : 100,
                  ),
                  child: Row(
                    children: [
                      Container(
                        width: 6,
                        height: 6,
                        margin: const EdgeInsets.only(left: 2, right: 10),
                        decoration: BoxDecoration(
                          shape: BoxShape.circle,
                          color: const Color(0xff9cf5da),
                          boxShadow: const [
                            BoxShadow(
                              color: Color(0x229cf5da),
                              spreadRadius: 4,
                            ),
                          ],
                        ),
                      ),
                      Expanded(
                        child: Text(
                          label,
                          style: colors.text(
                            12,
                            color: const Color(0xffe9f2ff),
                          ),
                        ),
                      ),
                    ],
                  ),
                ),
                Padding(
                  padding: EdgeInsets.fromLTRB(
                    0,
                    4,
                    narrow || wideText ? 66 : 99,
                    5,
                  ),
                  child: Text(
                    course.title,
                    maxLines: 2,
                    overflow: TextOverflow.ellipsis,
                    style: colors
                        .text(23, color: Colors.white, bold: true)
                        .copyWith(letterSpacing: 1),
                  ),
                ),
                Wrap(
                  spacing: 10,
                  runSpacing: 5,
                  crossAxisAlignment: WrapCrossAlignment.center,
                  children: [
                    info(
                      Icons.access_time_rounded,
                      course.timeText,
                      hero: true,
                    ),
                    if (course.location.isNotEmpty && !wideText && !narrow)
                      Container(height: 11, width: 1, color: Colors.white38),
                    if (course.location.isNotEmpty)
                      info(
                        Icons.location_on_outlined,
                        course.location,
                        hero: true,
                      ),
                  ],
                ),
              ],
            ),
          ),
        ),
        () => openCourse(course),
        radius: 21,
      ),
    );
  }

  Widget info(IconData icon, String value, {bool hero = false}) {
    final color = hero ? const Color(0xfff3f7ff) : colors.low;
    return Row(
      mainAxisSize: MainAxisSize.min,
      children: [
        Icon(icon, size: hero ? 14 : 15, color: color),
        const SizedBox(width: 5),
        Flexible(
          child: Text(value, style: colors.text(hero ? 12 : 13, color: color)),
        ),
      ],
    );
  }

  Widget weekBar() {
    final p = colors, w = week.number;
    Widget move(bool forward) {
      final enabled = w > 0 && (forward ? w < week.maxWeek : w > 1);
      return Tooltip(
        message: forward ? '下一周' : '上一周',
        child: _press(
          context,
          SizedBox(
            width: narrow ? 28 : 34,
            height: 42,
            child: Icon(
              forward
                  ? Icons.chevron_right_rounded
                  : Icons.chevron_left_rounded,
              size: 19,
              color: enabled ? p.blue : p.line,
            ),
          ),
          enabled ? () => changeWeek(w + (forward ? 1 : -1)) : null,
        ),
      );
    }

    String md(int d) =>
        '${week.date(d)!.month}.${week.date(d)!.day.toString().padLeft(2, '0')}';
    final away = service.week != 0 && today == null;
    final end = daily || seven ? 7 : 5;
    final range = week.monday == null
        ? null
        : Text(
            '${md(1)} – ${md(end)}',
            style: p.text(narrow ? 11 : 12, color: p.low),
          );
    return Padding(
      padding: const EdgeInsets.symmetric(vertical: 6),
      child: Wrap(
        alignment: WrapAlignment.spaceBetween,
        crossAxisAlignment: WrapCrossAlignment.center,
        spacing: 4,
        children: [
          Row(
            mainAxisSize: MainAxisSize.min,
            children: [
              move(false),
              _press(
                context,
                Padding(
                  padding: const EdgeInsets.symmetric(vertical: 9),
                  child: Row(
                    mainAxisSize: MainAxisSize.min,
                    children: [
                      Text(
                        w == 0 ? '本周课程' : '第 $w 周',
                        style: p.text(narrow ? 15 : 16, bold: true),
                      ),
                      const SizedBox(width: 4),
                      Icon(
                        Icons.keyboard_arrow_down_rounded,
                        size: 17,
                        color: p.ink,
                      ),
                    ],
                  ),
                ),
                weekPicker,
                label: '选择教学周',
              ),
              move(true),
              if (!away && range != null && !wideText && (!narrow || daily))
                range,
            ],
          ),
          if (away)
            _press(
              context,
              Padding(
                padding: const EdgeInsets.symmetric(vertical: 10),
                child: Text(
                  '回本周',
                  style: p.text(12, color: p.blue, bold: true),
                ),
              ),
              () => changeWeek(0),
            )
          else if (narrow && !daily && !wideText && range != null)
            range,
          if (!daily)
            Container(
              decoration: p.box(12, fill: seven ? p.blue : p.frost),
              child: _press(
                context,
                Padding(
                  padding: EdgeInsets.symmetric(
                    horizontal: narrow ? 7 : 10,
                    vertical: 9,
                  ),
                  child: Text(
                    week.weekend
                        ? '周末有课'
                        : seven
                        ? '收起周末'
                        : '显示周末',
                    style: p.text(
                      12,
                      color: seven ? p.sheet : p.blue,
                      bold: true,
                    ),
                  ),
                ),
                week.weekend
                    ? null
                    : () => setState(() => prefs.weekends = !prefs.weekends),
              ),
            ),
        ],
      ),
    );
  }

  Widget dayButton(int d, {bool strip = false}) {
    final p = colors,
        selected = strip ? d == prefs.day : d == today,
        date = week.date(d);
    final entries = week.byDay[d]!;
    return Semantics(
      selected: selected,
      button: true,
      label: '${when(d)}，${entries.length} 次课',
      child: Container(
        key: ValueKey('calendar-day-$d'),
        decoration: p.box(
          12,
          fill: selected ? const Color(0xff365eb3) : p.sheet,
        ),
        child: _press(
          context,
          Column(
            mainAxisAlignment: MainAxisAlignment.center,
            children: [
              Text(
                today == d ? '今' : _weekdays[d - 1],
                style: p.text(
                  date == null ? 15 : 12,
                  color: selected ? Colors.white : p.low,
                ),
              ),
              if (date != null)
                FittedBox(
                  fit: BoxFit.scaleDown,
                  child: Text(
                    '${date.day}',
                    style: p
                        .text(
                          17,
                          bold: true,
                          color: selected ? Colors.white : p.ink,
                        )
                        .copyWith(height: 1.23),
                  ),
                ),
              if (strip) ...[
                const SizedBox(height: 6),
                SizedBox(
                  height: 5,
                  child: Row(
                    mainAxisAlignment: MainAxisAlignment.center,
                    children: [
                      for (final course in entries.take(4))
                        Container(
                          width: 4,
                          height: 4,
                          margin: const EdgeInsets.symmetric(horizontal: 1),
                          decoration: BoxDecoration(
                            shape: BoxShape.circle,
                            color: selected
                                ? const Color(0xffd8e8ff)
                                : p.tone(course.color).dot,
                          ),
                        ),
                    ],
                  ),
                ),
              ],
            ],
          ),
          () => changeDay(d),
        ),
      ),
    );
  }

  Widget grid() {
    final p = colors, n = seven ? 7 : 5, gap = narrow ? 3.0 : 4.0;
    final scale = math.max(
      1.0,
      MediaQuery.textScalerOf(context).scale(13) / 13,
    );
    final gutter = (narrow ? 32.0 : 36.0) * scale, header = 50 * scale;
    final cuts = week.cuts;
    // Use a paired row only when no class starts or ends partway through it.
    // Extra boundaries keep single, odd and multi-period courses aligned.
    final top = <int, double>{};
    double y = header + gap;
    for (final (i, s) in cuts.indexed) {
      top[s] = y;
      if (i + 1 < cuts.length) {
        final single = cuts[i + 1] - s == 1;
        y += (single ? 70 : 75) * scale + gap;
      }
    }
    final next = week.next(now);
    return Container(
      decoration: p.box(20, raised: true),
      padding: EdgeInsets.all(narrow ? 5 : 7),
      child: LayoutBuilder(
        builder: (c, b) {
          final width = math.max(b.maxWidth, gutter + n * (gap + 34 * scale));
          final step = (width - gutter) / n;
          final slots = <Widget>[
            Positioned(
              top: 0,
              left: 0,
              width: gutter,
              height: header,
              child: Center(
                child: Text('节次', style: p.text(11, color: p.low)),
              ),
            ),
            for (int d = 1; d <= n; d++)
              Positioned(
                top: 0,
                left: gutter + gap + (d - 1) * step,
                width: step - gap,
                height: header,
                child: dayButton(d),
              ),
          ];
          for (int i = 0; i < cuts.length - 1; i++) {
            final first = cuts[i], last = cuts[i + 1] - 1;
            final h = top[last + 1]! - top[first]! - gap;
            slots.add(
              Positioned(
                top: top[first],
                left: 0,
                width: gutter,
                height: h,
                child: Column(
                  mainAxisAlignment: MainAxisAlignment.center,
                  children: [
                    FittedBox(
                      fit: BoxFit.scaleDown,
                      child: Text(
                        first == last ? '$first' : '$first–$last',
                        style: p.text(12, bold: true),
                      ),
                    ),
                    if (week.starts[first] case final t?)
                      FittedBox(
                        fit: BoxFit.scaleDown,
                        child: Text(
                          clockText(t),
                          style: p.text(11, color: p.low),
                        ),
                      ),
                    if (week.ends[last] case final t?)
                      FittedBox(
                        fit: BoxFit.scaleDown,
                        child: Text(
                          clockText(t),
                          style: p.text(11, color: p.low),
                        ),
                      ),
                  ],
                ),
              ),
            );
            for (int d = 1; d <= n; d++) {
              slots.add(
                Positioned(
                  top: top[first],
                  left: gutter + gap + (d - 1) * step,
                  width: step - gap,
                  height: h,
                  child: DecoratedBox(
                    decoration: p.box(10, fill: d == today ? p.frost : p.sky),
                  ),
                ),
              );
            }
          }
          for (final group in week.blocks) {
            final height = top[group.end + 1]! - top[group.start]! - gap;
            slots.add(
              Positioned(
                top: top[group.start],
                left: gutter + gap + (group.day - 1) * step,
                width: step - gap,
                height: height,
                child: tile(group, next, scale),
              ),
            );
          }
          final table = SizedBox(
            height: y - gap,
            width: width,
            child: Stack(children: slots),
          );
          return width > b.maxWidth + .01
              ? SingleChildScrollView(
                  scrollDirection: Axis.horizontal,
                  child: table,
                )
              : table;
        },
      ),
    );
  }

  Widget tile(CourseBlock group, Lesson? next, double scale) {
    final p = colors, first = group.lessons.first;
    final conflict = group.conflict, active = !conflict && first == next;
    final t = p.tone(conflict ? 3 : first.color);
    final size = seven && narrow ? 12.0 : 13.0;
    final label = conflict
        ? '${group.lessons.length} 门课程冲突'
        : '${first.title} ${first.timeText} ${first.location}';
    return Semantics(
      label: '${weekday(first.day)} $label',
      button: true,
      child: Container(
        key: ValueKey('slot-${first.day}-${group.start}'),
        clipBehavior: Clip.antiAlias,
        decoration: BoxDecoration(
          color: t.tile,
          borderRadius: BorderRadius.circular(11),
          border: active ? Border.all(width: 1.6, color: t.dot) : null,
        ),
        child: _press(
          context,
          CustomPaint(
            painter: conflict ? const _ConflictHatch() : null,
            child: Stack(
              alignment: Alignment.center,
              children: [
                if (active)
                  Positioned(
                    top: 3,
                    right: 3,
                    child: Container(
                      width: 5,
                      height: 5,
                      decoration: BoxDecoration(
                        color: t.dot,
                        shape: BoxShape.circle,
                      ),
                    ),
                  ),
                Padding(
                  padding: const EdgeInsets.symmetric(horizontal: 1),
                  child: Column(
                    mainAxisAlignment: MainAxisAlignment.center,
                    children: [
                      if (conflict)
                        Icon(Icons.layers_outlined, color: t.deep, size: 16),
                      ConstrainedBox(
                        constraints: BoxConstraints(
                          maxWidth:
                              !conflict && first.title.characters.length == 4
                              ? size * 2.18 * scale
                              : double.infinity,
                        ),
                        child: Text(
                          conflict ? '${group.lessons.length} 门' : first.title,
                          textAlign: TextAlign.center,
                          maxLines: conflict ? 1 : 2,
                          overflow: TextOverflow.ellipsis,
                          style: p
                              .text(size, color: t.deep, bold: true)
                              .copyWith(height: 1.26),
                        ),
                      ),
                      if (conflict || first.shortRoom.isNotEmpty) ...[
                        const SizedBox(height: 5),
                        Text(
                          conflict ? '冲突' : first.shortRoom,
                          maxLines: 1,
                          overflow: TextOverflow.ellipsis,
                          style: p
                              .text(11, color: t.deep)
                              .copyWith(
                                height: 1.26,
                                letterSpacing: seven ? -.25 : 0,
                              ),
                        ),
                      ],
                    ],
                  ),
                ),
              ],
            ),
          ),
          () => conflict ? openConflict(group) : openCourse(first),
          radius: 11,
        ),
      ),
    );
  }

  Widget footer() {
    final p = colors, groups = week.conflicts;
    return Padding(
      padding: const EdgeInsets.fromLTRB(3, 8, 3, 0),
      child: Wrap(
        alignment: WrapAlignment.spaceBetween,
        crossAxisAlignment: WrapCrossAlignment.center,
        children: [
          Text('本周 ${week.lessons.length} 次课', style: p.text(12, color: p.low)),
          if (groups.isNotEmpty)
            _press(
              context,
              Padding(
                padding: const EdgeInsets.symmetric(vertical: 9),
                child: Row(
                  mainAxisSize: MainAxisSize.min,
                  children: [
                    Icon(Icons.layers_outlined, size: 16, color: p.blue),
                    const SizedBox(width: 5),
                    Text(
                      '${groups.length == 1 ? weekday(groups.first.day) : "本周"}有 ${groups.length} 处冲突',
                      style: p.text(12, bold: true, color: p.blue),
                    ),
                    Icon(Icons.chevron_right_rounded, size: 17, color: p.blue),
                  ],
                ),
              ),
              () => groups.length == 1
                  ? openConflict(groups.single)
                  : chooseConflict(),
            ),
        ],
      ),
    );
  }

  List<Widget> timeline(int day) {
    final p = colors,
        items = week.byDay[day]!,
        next = week.next(now),
        current = week.current(now);
    final scale = math.max(
      1.0,
      MediaQuery.textScalerOf(context).scale(14) / 14,
    );
    return [
      SliverToBoxAdapter(
        child: Container(
          height: 65 * scale + 12,
          padding: const EdgeInsets.symmetric(horizontal: 4, vertical: 6),
          decoration: p.box(18, raised: true),
          child: Row(
            children: [
              for (int i = 1; i <= 7; i++)
                Expanded(
                  child: Padding(
                    padding: const EdgeInsets.symmetric(horizontal: 1),
                    child: dayButton(i, strip: true),
                  ),
                ),
            ],
          ),
        ),
      ),
      SliverToBoxAdapter(
        child: Padding(
          padding: const EdgeInsets.fromLTRB(3, 16, 3, 10),
          child: Row(
            children: [
              Expanded(
                child: Text(
                  day == today ? '今日课程' : '当日课程',
                  style: p.text(18, bold: true),
                ),
              ),
              Text('${items.length} 次课', style: p.text(12, color: p.low)),
            ],
          ),
        ),
      ),
      if (items.isEmpty)
        SliverToBoxAdapter(
          child: Padding(
            padding: const EdgeInsets.symmetric(vertical: 48),
            child: Column(
              children: [
                Icon(Icons.coffee_outlined, color: p.low),
                const SizedBox(height: 12),
                Text('这天没有课', style: p.text(18, color: p.low)),
                TextButton(onPressed: toggle, child: const Text('查看整周')),
              ],
            ),
          ),
        ),
      SliverList.builder(
        itemCount: items.length,
        itemBuilder: (c, i) {
          final course = items[i];
          final conflict = week.conflicts
              .where(
                (g) =>
                    g.day == day &&
                    g.start <= course.start &&
                    course.start <= g.end,
              )
              .firstOrNull;
          final active = next == course || (next == null && current == course);
          final t = p.tone(course.color);
          final status = conflict != null
              ? '时间冲突'
              : current == course
              ? '上课中'
              : course == next
              ? '下一节'
              : day == today && course.time != null && course.time!.to <= minute
              ? '已结束'
              : course.sections;
          final side = 49 * scale, axis = side + 15;
          return Stack(
            children: [
              Positioned(
                left: axis,
                top: i == 0 ? 24 : 0,
                bottom: i == items.length - 1 ? null : 0,
                height: i == items.length - 1 ? 24 : null,
                child: Container(width: 1, color: p.line),
              ),
              Column(
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: [
                  Row(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      SizedBox(
                        width: side,
                        child: Padding(
                          padding: const EdgeInsets.only(top: 14),
                          child: Column(
                            crossAxisAlignment: CrossAxisAlignment.end,
                            children: [
                              Text(
                                course.time == null
                                    ? '第${course.start}节'
                                    : clockText(course.time!.from),
                                style: p.text(14, bold: true),
                              ),
                              const SizedBox(height: 5),
                              Text(
                                course.time == null
                                    ? (course.end == course.start
                                          ? ''
                                          : '至${course.end}节')
                                    : clockText(course.time!.to),
                                style: p.text(12, color: p.low),
                              ),
                            ],
                          ),
                        ),
                      ),
                      Container(
                        width: 12,
                        height: 12,
                        margin: const EdgeInsets.fromLTRB(9, 19, 9, 0),
                        decoration: BoxDecoration(
                          shape: BoxShape.circle,
                          color: t.dot,
                          border: Border.all(color: p.sky, width: 2),
                          boxShadow: [BoxShadow(color: t.dot, spreadRadius: 1)],
                        ),
                      ),
                      Expanded(
                        child: Container(
                          decoration: p.box(
                            17,
                            fill: active ? t.tile : p.sheet,
                            border: active ? t.dot : null,
                            raised: !active,
                          ),
                          child: _press(
                            c,
                            Padding(
                              padding: EdgeInsets.symmetric(
                                horizontal: narrow ? 10 : 14,
                                vertical: 11,
                              ),
                              child: Column(
                                crossAxisAlignment: CrossAxisAlignment.stretch,
                                children: [
                                  Wrap(
                                    alignment: WrapAlignment.spaceBetween,
                                    crossAxisAlignment:
                                        WrapCrossAlignment.center,
                                    spacing: 6,
                                    runSpacing: 5,
                                    children: [
                                      Text(
                                        course.title,
                                        style: p.text(17, bold: true),
                                      ),
                                      Container(
                                        decoration: p.box(
                                          7,
                                          fill: active ? p.sheet : t.tile,
                                        ),
                                        padding: const EdgeInsets.symmetric(
                                          horizontal: 7,
                                          vertical: 3,
                                        ),
                                        child: Text(
                                          status,
                                          style: p.text(12, color: t.deep),
                                        ),
                                      ),
                                    ],
                                  ),
                                  if (course.room.isNotEmpty) ...[
                                    const SizedBox(height: 5),
                                    info(
                                      Icons.location_on_outlined,
                                      course.room,
                                    ),
                                  ],
                                  if (course.teacher.isNotEmpty) ...[
                                    const SizedBox(height: 5),
                                    info(
                                      Icons.person_outline_rounded,
                                      course.teacher,
                                    ),
                                  ],
                                  if (course.extra.isNotEmpty) ...[
                                    const SizedBox(height: 5),
                                    info(Icons.info_outline, course.extra),
                                  ],
                                ],
                              ),
                            ),
                            () => openCourse(course),
                            radius: 17,
                          ),
                        ),
                      ),
                    ],
                  ),
                  if (i < items.length - 1)
                    gapRow(items[i], items[i + 1], next, side + 35),
                ],
              ),
            ],
          );
        },
      ),
    ];
  }

  Widget gapRow(Lesson before, Lesson after, Lesson? next, double left) {
    final gap = before.time == null || after.time == null
        ? null
        : after.time!.from - before.time!.to;
    final overlap = before.overlaps(after) || (gap != null && gap < 0);
    final text = overlap
        ? '与上一门课时间重叠'
        : after == next
        ? '距上课 ${spanText(next!.time!.from - minute)}'
        : gap != null && gap > 0
        ? '空档 ${spanText(gap)}'
        : '';
    return Padding(
      padding: EdgeInsets.fromLTRB(left, 7, 4, 7),
      child: text.isEmpty
          ? const SizedBox.shrink()
          : info(
              overlap
                  ? Icons.layers_outlined
                  : (gap ?? 0) > 60
                  ? Icons.coffee_outlined
                  : Icons.access_time_rounded,
              text,
            ),
    );
  }

  Future<void> modal(String title, Widget Function(BuildContext) body) async {
    final p = colors;
    await showModalBottomSheet<void>(
      context: context,
      useRootNavigator: true,
      isScrollControlled: true,
      useSafeArea: true,
      backgroundColor: p.sheet,
      barrierColor: const Color(0x660b183e),
      sheetAnimationStyle: host.still
          ? AnimationStyle.noAnimation
          : const AnimationStyle(duration: Duration(milliseconds: 240)),
      shape: const RoundedRectangleBorder(
        borderRadius: BorderRadius.vertical(top: Radius.circular(24)),
      ),
      builder: (c) => SafeArea(
        top: false,
        child: ConstrainedBox(
          constraints: BoxConstraints(
            maxHeight: MediaQuery.sizeOf(c).height * .82,
          ),
          child: Padding(
            padding: const EdgeInsets.fromLTRB(20, 18, 20, 22),
            child: Column(
              mainAxisSize: MainAxisSize.min,
              children: [
                Row(
                  children: [
                    Expanded(child: Text(title, style: p.text(19, bold: true))),
                    Container(
                      width: 42,
                      height: 42,
                      decoration: p.box(15, border: p.line),
                      child: IconButton(
                        tooltip: '关闭',
                        icon: Icon(Icons.close, size: 19, color: p.ink),
                        onPressed: () => Navigator.pop(c),
                      ),
                    ),
                  ],
                ),
                const SizedBox(height: 10),
                Flexible(child: body(c)),
              ],
            ),
          ),
        ),
      ),
    );
  }

  void weekPicker() {
    final p = colors;
    modal(
      '选择教学周',
      (c) => Column(
        mainAxisSize: MainAxisSize.min,
        children: [
          Flexible(
            child: GridView.builder(
              shrinkWrap: true,
              itemCount: week.maxWeek,
              gridDelegate: SliverGridDelegateWithFixedCrossAxisCount(
                crossAxisCount: wideText ? 4 : 5,
                crossAxisSpacing: 7,
                mainAxisSpacing: 7,
                mainAxisExtent: math.max(
                  46.0,
                  MediaQuery.textScalerOf(c).scale(16) * 1.6,
                ),
              ),
              itemBuilder: (ctx, i) {
                final w = i + 1, active = w == week.number;
                final delta = week.monday == null
                    ? null
                    : DateTime.utc(
                            now.year,
                            now.month,
                            now.day,
                          ).difference(week.monday!).inDays -
                          7 * (w - week.number);
                final isNow =
                    week.number > 0 && delta != null && delta >= 0 && delta < 7;
                return Semantics(
                  selected: active,
                  child: Container(
                    decoration: p.box(
                      12,
                      fill: active ? p.blue : p.slate,
                      border: isNow ? p.blue : null,
                    ),
                    child: _press(
                      ctx,
                      Center(
                        child: Text(
                          '$w',
                          style: p.text(
                            16,
                            color: active ? p.sheet : p.ink,
                            bold: true,
                          ),
                        ),
                      ),
                      () {
                        Navigator.pop(c);
                        if (!active) changeWeek(w);
                      },
                      label: '第 $w 周',
                    ),
                  ),
                );
              },
            ),
          ),
          const SizedBox(height: 12),
          Wrap(
            alignment: WrapAlignment.spaceBetween,
            children: [
              TextButton(
                onPressed: () {
                  Navigator.pop(c);
                  changeWeek(0);
                },
                child: const Text('回到本周'),
              ),
              TextButton.icon(
                onPressed: () {
                  Navigator.pop(c);
                  refresh();
                },
                icon: const Icon(Icons.refresh_rounded),
                label: const Text('刷新课表'),
              ),
            ],
          ),
        ],
      ),
    );
  }

  void chooseConflict() {
    modal(
      '本周时间冲突',
      (c) => ListView.builder(
        shrinkWrap: true,
        itemCount: week.conflicts.length,
        itemBuilder: (ctx, i) {
          final block = week.conflicts[i];
          return ListTile(
            title: Text(
              '${weekday(block.day)} · 第 ${block.start}–${block.end} 节',
            ),
            subtitle: Text('${block.lessons.length} 门课程'),
            trailing: const Icon(Icons.chevron_right_rounded),
            onTap: () {
              Navigator.pop(c);
              openConflict(block);
            },
          );
        },
      ),
    );
  }

  void openConflict(CourseBlock block) {
    final p = colors;
    final same = block.lessons.every(
      (l) => l.start == block.start && l.end == block.end,
    );
    modal(
      block.lessons.length == 2
          ? '同一时段有两门课'
          : '${block.lessons.length} 门课程时间重叠',
      (c) => ListView.builder(
        shrinkWrap: true,
        itemCount: block.lessons.length + 1,
        itemBuilder: (ctx, i) {
          if (i == 0) {
            return Text(
              '${when(block.day)}　${same ? block.lessons.first.timeText : "第 ${block.start}–${block.end} 节"}',
              style: p.text(13, color: p.low),
            );
          }
          final course = block.lessons[i - 1], t = p.tone(course.color);
          return Container(
            margin: const EdgeInsets.only(top: 12),
            decoration: p.box(15, fill: t.tile),
            child: _press(
              ctx,
              Padding(
                padding: const EdgeInsets.all(13),
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.stretch,
                  children: [
                    Row(
                      children: [
                        Expanded(
                          child: Text(
                            course.title,
                            style: p.text(17, bold: true, color: t.deep),
                          ),
                        ),
                        Icon(
                          Icons.chevron_right_rounded,
                          size: 18,
                          color: t.deep,
                        ),
                      ],
                    ),
                    if (!same)
                      Text(course.timeText, style: p.text(13, color: t.deep)),
                    if (_txt(course.raw['note'], '').isNotEmpty)
                      Text(
                        _txt(course.raw['note']),
                        style: p.text(14, color: t.deep),
                      ),
                  ],
                ),
              ),
              () {
                Navigator.pop(c);
                openCourse(course);
              },
              radius: 15,
            ),
          );
        },
      ),
    );
  }

  void openCourse(Lesson lesson) {
    final p = colors, t = p.tone(lesson.color);
    final conflict = week.conflicts
        .where(
          (g) =>
              g.day == lesson.day &&
              lesson.start >= g.start &&
              lesson.start <= g.end,
        )
        .firstOrNull;
    modal(
      '课程详情',
      (c) => ListView(
        shrinkWrap: true,
        children: [
          Container(
            decoration: p.box(15, fill: t.tile),
            margin: const EdgeInsets.only(bottom: 14),
            padding: const EdgeInsets.all(14),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(
                  lesson.title,
                  style: p.text(20, color: t.deep, bold: true),
                ),
                const SizedBox(height: 4),
                Text(
                  [
                    week.term,
                    if (week.number > 0) '第 ${week.number} 周',
                  ].join(' · '),
                  style: p.text(14, color: t.deep),
                ),
              ],
            ),
          ),
          for (final (key, value) in [
            ('上课日期', when(lesson.day)),
            ('节次', lesson.sections),
            ('时间', lesson.time == null ? '未提供' : lesson.timeText),
            if (lesson.extra.isNotEmpty)
              ('课程信息', lesson.extra)
            else ...[
              ('上课地点', _txt(lesson.room, '未提供')),
              ('授课教师', _txt(lesson.teacher, '未提供')),
            ],
          ]) ...[
            Divider(height: 1, color: p.line),
            Padding(
              padding: const EdgeInsets.symmetric(vertical: 11),
              child: Row(
                children: [
                  Text(key, style: p.text(13, color: p.low)),
                  const SizedBox(width: 12),
                  Expanded(
                    child: Text(
                      value,
                      textAlign: TextAlign.end,
                      style: p.text(14),
                    ),
                  ),
                ],
              ),
            ),
          ],
          if (conflict != null)
            Align(
              alignment: Alignment.centerLeft,
              child: TextButton(
                onPressed: () {
                  Navigator.pop(c);
                  openConflict(conflict);
                },
                child: const Text('查看同一时段的课'),
              ),
            ),
        ],
      ),
    );
  }
}

class _ConflictHatch extends CustomPainter {
  const _ConflictHatch();
  @override
  void paint(Canvas canvas, Size size) {
    final pen = Paint()
      ..color = const Color(0x13ca7339)
      ..strokeWidth = 4;
    for (double x = -size.height; x < size.width; x += 12) {
      canvas.drawLine(Offset(x, 0), Offset(x + size.height, size.height), pen);
    }
  }

  @override
  bool shouldRepaint(_ConflictHatch old) => false;
}

class _StudyPlanet extends CustomPainter {
  const _StudyPlanet(this.small);
  final bool small;
  @override
  void paint(Canvas c, Size size) {
    final pen = Paint()..color = const Color(0xafffffff);
    for (final point in const [
      Offset(.93, .12),
      Offset(.61, .54),
      Offset(.70, .16),
      Offset(.81, .88),
    ]) {
      c.drawCircle(
        Offset(size.width * point.dx, size.height * point.dy),
        1,
        pen,
      );
    }
    c.save();
    c.translate(size.width - (small ? 42 : 63), small ? 36 : 51);
    c.rotate(-.47);
    if (small) c.scale(.75);
    final rim = Paint()
      ..color = const Color(0x48d3e6ff)
      ..style = PaintingStyle.stroke
      ..strokeWidth = 1;
    c.drawOval(
      Rect.fromCenter(center: Offset.zero, width: 165, height: 50),
      rim,
    );
    final orbit = Rect.fromCenter(center: Offset.zero, width: 117, height: 23);
    c.drawOval(orbit, rim);
    final disk = Rect.fromCircle(center: Offset.zero, radius: 31);
    c.drawCircle(
      Offset.zero,
      31,
      Paint()
        ..color = const Color(0x779fceff)
        ..maskFilter = const MaskFilter.blur(BlurStyle.normal, 16),
    );
    c.drawCircle(
      Offset.zero,
      31,
      Paint()
        ..shader = const RadialGradient(
          center: Alignment(-.36, -.72),
          radius: .91,
          stops: [0, .27, .52, .78, 1],
          colors: [
            Color(0xfffbf5df),
            Color(0xffb7d7ff),
            Color(0xff7fa4f1),
            Color(0xff456bc1),
            Color(0xff98baff),
          ],
        ).createShader(disk),
    );
    c.drawArc(
      orbit,
      0,
      math.pi,
      false,
      rim
        ..color = const Color(0xb3ddebff)
        ..strokeWidth = 1.4,
    );
    c.drawCircle(
      const Offset(-56, -15),
      3.5,
      Paint()..color = const Color(0xffffdda4),
    );
    c.restore();
  }

  @override
  bool shouldRepaint(_StudyPlanet old) => small != old.small;
}
