part of 'observatory.dart';

const _examRoute = 'xiqueer/exams';

class _ExamPrefs {
  bool calendar = false;
  ExamGroup? group;
  DateTime? selected;
}

class _Exams extends StatefulWidget {
  const _Exams(this.service, this.rows, {super.key});
  final _ServiceState service;
  final List<Map<String, dynamic>> rows;
  @override
  State<_Exams> createState() => _ExamsState();
}

class _ExamsState extends State<_Exams> {
  _ServiceState get service => widget.service;
  _ShellState get host => service.h;
  _ExamPrefs get prefs => service.examPrefs;
  late final entries = [
    for (final (i, row) in widget.rows.indexed) ExamEntry.fromRow(row, i),
  ];
  late ExamSchedule schedule;
  late _StudyColors p;
  late Color sky, accent, amber, apricot;
  Timer? timer;
  ModalRoute<dynamic>? openSheet;
  bool get calendar => prefs.calendar;
  ExamGroup get group => prefs.group ?? schedule.defaultGroup;
  DateTime get selected => prefs.selected ?? schedule.focus;
  bool get narrow => MediaQuery.sizeOf(context).width <= 355;
  bool get large => MediaQuery.textScalerOf(context).scale(14) > 17;
  String weekday(DateTime d) => '周${_weekdays[d.weekday - 1]}';
  String dayLabel(DateTime d) => '${dateLabel(d)} · ${weekday(d)}';
  DateTime clock() =>
      context
          .findAncestorWidgetOfExactType<ObservatoryApp>()
          ?.examClock
          ?.call() ??
      DateTime.now();

  @override
  void initState() {
    super.initState();
    schedule = ExamSchedule(entries, clock());
    if (prefs.selected != null &&
        !schedule.months.contains(examMonth(selected))) {
      prefs.selected = null;
    }
    if (schedule.inGroup(group).isEmpty) prefs.group = null;
    tick();
  }

  void tick() {
    final now = schedule.now;
    timer = Timer(
      Duration(milliseconds: 60000 - now.second * 1000 - now.millisecond),
      () {
        if (!mounted) return;
        setState(() => schedule = ExamSchedule(entries, clock()));
        tick();
      },
    );
  }

  @override
  void dispose() {
    timer?.cancel();
    final route = openSheet;
    if (route != null) {
      WidgetsBinding.instance.addPostFrameCallback((_) {
        if (route.isActive) route.navigator?.removeRoute(route);
      });
    }
    super.dispose();
  }

  void showDate(DateTime date) => setState(() {
    prefs.calendar = true;
    prefs.selected = date;
  });
  void showList(ExamGroup status) => setState(() {
    prefs.calendar = false;
    prefs.group = status;
  });
  void switchMode() => setState(() => prefs.calendar = !calendar);
  Widget button(
    Widget child,
    VoidCallback? tap, {
    String? label,
    double radius = 13,
  }) => _press(context, child, tap, label: label, radius: radius);
  Widget rowIcon(
    IconData icon,
    String text, {
    Color? color,
    double size = 12,
    double iconSize = 14,
  }) => Row(
    mainAxisSize: MainAxisSize.min,
    children: [
      Icon(icon, size: iconSize, color: color ?? p.low),
      const SizedBox(width: 4),
      Flexible(
        child: Text(text, style: p.text(size, color: color ?? p.low)),
      ),
    ],
  );

  @override
  Widget build(BuildContext c) {
    p = _StudyColors(_palette(c).dark);
    sky = p.pick(0xfff4f7fe, 0xff0c1526);
    accent = p.pick(0xff2f55a4, 0xffabc6ff);
    amber = p.pick(0xff924719, 0xffffceaa);
    apricot = p.pick(0xffffeddf, 0xff493328);
    final inset = math.max(
      narrow ? 8.0 : 14.0,
      (MediaQuery.sizeOf(c).width - 540) / 2,
    );
    final bottom =
        MediaQuery.paddingOf(c).bottom +
        22 +
        (host.dockVisible ? _dockHeight(c, tabs: host.dock.length) : 0) +
        (host.waterInProgress ? _waterPillHeight(c) + _waterPillGap : 0);
    return ColoredBox(
      color: sky,
      child: RefreshIndicator(
        onRefresh: () async {
          final owner = service;
          owner.again();
          await WidgetsBinding.instance.endOfFrame;
          if (owner.mounted) {
            try {
              await owner.pending;
            } on Exception {
              // The host's feature page handles error, login and retry states.
            }
          }
        },
        child: TweenAnimationBuilder<double>(
          key: ValueKey((calendar, group, selected)),
          tween: Tween(begin: host.still ? 1.0 : 0.0, end: 1.0),
          curve: Curves.easeOut,
          duration: Duration(milliseconds: host.still ? 0 : 220),
          builder: (c, t, child) => Transform.translate(
            offset: Offset(7 * (1 - t), 0),
            child: Opacity(opacity: .7 + .3 * t, child: child),
          ),
          child: CustomScrollView(
            physics: const AlwaysScrollableScrollPhysics(),
            slivers: [
              SliverPadding(
                padding: EdgeInsets.fromLTRB(
                  inset,
                  narrow ? 14 : 17,
                  inset,
                  bottom,
                ),
                sliver: SliverMainAxisGroup(
                  slivers: [
                    SliverToBoxAdapter(child: header()),
                    if (calendar)
                      ...monthView()
                    else if (entries.isEmpty)
                      SliverToBoxAdapter(child: empty('暂无本学期考试安排'))
                    else
                      ...agenda(),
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
    return Padding(
      padding: const EdgeInsets.fromLTRB(2, 0, 2, 14),
      child: Row(
        children: [
          Expanded(
            child: button(
              Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Row(
                    children: [
                      Icon(Icons.chevron_left_rounded, size: 14, color: accent),
                      Flexible(
                        child: Text(
                          large && narrow ? '喜鹊儿' : '喜鹊儿  /  本学期',
                          style: p.text(12, bold: true, color: accent),
                        ),
                      ),
                    ],
                  ),
                  Semantics(
                    header: true,
                    child: FittedBox(
                      fit: BoxFit.scaleDown,
                      child: Text(
                        '考试安排',
                        style: _serif(
                          context,
                          narrow ? 23 : 25,
                          color: p.ink,
                          spacing: 1,
                        ).copyWith(fontWeight: FontWeight.w700, height: 1.36),
                      ),
                    ),
                  ),
                ],
              ),
              calendar ? switchMode : host.back,
              label: calendar ? '返回清单' : '返回',
            ),
          ),
          const SizedBox(width: 6),
          Container(
            decoration: p.box(13, fill: p.frost),
            child: button(
              Padding(
                padding: const EdgeInsets.symmetric(
                  horizontal: 12,
                  vertical: 10,
                ),
                child: Row(
                  mainAxisSize: MainAxisSize.min,
                  children: [
                    if (!large || !narrow) ...[
                      Icon(
                        calendar
                            ? Icons.format_list_bulleted_rounded
                            : Icons.calendar_month_outlined,
                        size: 17,
                        color: accent,
                      ),
                      const SizedBox(width: 5),
                    ],
                    Text(
                      calendar ? '清单' : '月历',
                      style: p.text(13, bold: true, color: accent),
                    ),
                  ],
                ),
              ),
              switchMode,
            ),
          ),
          SizedBox(width: narrow ? 6 : 9),
          Container(
            width: 42,
            height: 42,
            decoration: p.box(15, border: p.line),
            child: button(
              Icon(
                p.dark ? Icons.light_mode_outlined : Icons.dark_mode_outlined,
                size: 19,
                color: p.ink,
              ),
              host.changeTheme,
              label: '切换深浅主题',
              radius: 15,
            ),
          ),
        ],
      ),
    );
  }

  Widget empty(String text, {bool jump = false}) => Padding(
    padding: const EdgeInsets.symmetric(vertical: 25),
    child: Column(
      children: [
        Text(
          text,
          textAlign: TextAlign.center,
          style: p.text(14, color: p.low),
        ),
        if (jump && schedule.next != null)
          TextButton(
            onPressed: () => showDate(schedule.focus),
            child: const Text('查看下一场 ›'),
          ),
        if (entries.isEmpty)
          TextButton.icon(
            onPressed: service.again,
            icon: const Icon(Icons.refresh_rounded),
            label: const Text('刷新'),
          ),
      ],
    ),
  );

  Widget ticket(ExamEntry exam) {
    final date = exam.date!, today = examDay(schedule.now);
    final minutes = exam.minutesUntil(schedule.now);
    final status = today == date
        ? ' · 今天'
        : DateTime(today.year, today.month, today.day + 1) == date
        ? ' · 明天'
        : '';
    final compact = narrow || large;
    final white = p.text(12, color: const Color(0xffdceaff));
    final number = p
        .text(narrow ? 22 : 25, bold: true, color: Colors.white)
        .copyWith(height: 1.1, letterSpacing: -.6);
    Widget notch() => Container(
      width: 16,
      height: 16,
      decoration: BoxDecoration(color: sky, shape: BoxShape.circle),
    );
    return Container(
      key: const ValueKey('next-exam'),
      decoration: p.box(21, raised: true),
      clipBehavior: Clip.antiAlias,
      child: button(
        Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            DecoratedBox(
              decoration: BoxDecoration(
                gradient: LinearGradient(
                  begin: const Alignment(-1, -.6),
                  end: const Alignment(1, .6),
                  stops: const [.04, .58, 1],
                  colors: [
                    p.pick(0xff1a336d, 0xff182e61),
                    const Color(0xff284a98),
                    p.pick(0xff476fd3, 0xff335498),
                  ],
                ),
              ),
              child: Stack(
                children: [
                  Positioned(
                    top: compact ? 7 : 9,
                    right: compact ? 6 : 17,
                    width: compact ? 125 : 171,
                    height: 112,
                    child: IgnorePointer(
                      child: CustomPaint(painter: _StudyPlanet(compact)),
                    ),
                  ),
                  Padding(
                    padding: EdgeInsets.fromLTRB(
                      narrow ? 12 : 18,
                      narrow ? 14 : 16,
                      narrow ? 12 : 18,
                      narrow ? 16 : 19,
                    ),
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.stretch,
                      children: [
                        Padding(
                          padding: EdgeInsets.only(right: compact ? 72 : 108),
                          child: Row(
                            children: [
                              Container(
                                width: 7,
                                height: 7,
                                margin: const EdgeInsets.only(
                                  left: 3,
                                  right: 11,
                                ),
                                decoration: const BoxDecoration(
                                  color: Color(0xff99f6d6),
                                  shape: BoxShape.circle,
                                  boxShadow: [
                                    BoxShadow(
                                      color: Color(0x2591efd4),
                                      spreadRadius: 4,
                                    ),
                                  ],
                                ),
                              ),
                              Flexible(
                                child: Text(
                                  '下一场考试$status',
                                  style: p.text(
                                    12,
                                    color: const Color(0xfff1f5ff),
                                    bold: true,
                                  ),
                                ),
                              ),
                            ],
                          ),
                        ),
                        Padding(
                          padding: EdgeInsets.fromLTRB(
                            0,
                            6,
                            compact ? 78 : 118,
                            4,
                          ),
                          child: Text(
                            exam.name,
                            style: p
                                .text(
                                  narrow ? 23 : 25,
                                  bold: true,
                                  color: Colors.white,
                                )
                                .copyWith(letterSpacing: 1, height: 1.35),
                          ),
                        ),
                        rowIcon(
                          Icons.calendar_month_outlined,
                          '${dateLabel(date)} ${weekday(date)}　${exam.time} 开考',
                          size: narrow ? 12 : 13,
                          iconSize: 15,
                          color: const Color(0xfff1f5ff),
                        ),
                        const SizedBox(height: 13),
                        Row(
                          crossAxisAlignment: CrossAxisAlignment.end,
                          children: [
                            Expanded(
                              child: Semantics(
                                liveRegion: true,
                                child: Text.rich(
                                  TextSpan(
                                    style: white,
                                    children: [
                                      const TextSpan(text: '距开考  '),
                                      TextSpan(
                                        text: '${minutes ~/ 60}',
                                        style: number,
                                      ),
                                      const TextSpan(text: ' 小时 '),
                                      TextSpan(
                                        text: twoDigits(minutes % 60),
                                        style: number,
                                      ),
                                      const TextSpan(text: ' 分钟'),
                                    ],
                                  ),
                                ),
                              ),
                            ),
                            const SizedBox(width: 6),
                            if (large ||
                                MediaQuery.sizeOf(context).width <= 304)
                              const Icon(
                                Icons.open_in_full_rounded,
                                color: Colors.white,
                                size: 15,
                              )
                            else
                              rowIcon(
                                Icons.open_in_full_rounded,
                                '查看考场',
                                color: const Color(0xffedf4ff),
                              ),
                          ],
                        ),
                      ],
                    ),
                  ),
                ],
              ),
            ),
            Stack(
              clipBehavior: Clip.none,
              children: [
                ConstrainedBox(
                  constraints: const BoxConstraints(minHeight: 78),
                  child: Padding(
                    padding: EdgeInsets.symmetric(
                      horizontal: narrow ? 12 : 17,
                      vertical: narrow ? 11 : 13,
                    ),
                    child: IntrinsicHeight(
                      child: Row(
                        children: [
                          Expanded(
                            flex: 72,
                            child: Padding(
                              padding: const EdgeInsets.only(right: 8),
                              child: Column(
                                crossAxisAlignment: CrossAxisAlignment.start,
                                mainAxisAlignment: MainAxisAlignment.center,
                                children: [
                                  rowIcon(Icons.location_on_outlined, '考场'),
                                  const SizedBox(height: 4),
                                  Text(
                                    exam.room.isEmpty ? '待公布' : exam.room,
                                    style: p.text(narrow ? 15 : 17, bold: true),
                                  ),
                                ],
                              ),
                            ),
                          ),
                          CustomPaint(
                            painter: _SeatDivider(p.line),
                            child: const SizedBox(width: 1, height: 49),
                          ),
                          Expanded(
                            flex: 28,
                            child: Padding(
                              padding: const EdgeInsets.only(left: 8),
                              child: Column(
                                mainAxisAlignment: MainAxisAlignment.center,
                                children: [
                                  FittedBox(
                                    fit: BoxFit.scaleDown,
                                    child: rowIcon(Icons.chair_outlined, '座位号'),
                                  ),
                                  const SizedBox(height: 2),
                                  Text(
                                    exam.seat.isEmpty ? '待公布' : exam.seat,
                                    textAlign: TextAlign.center,
                                    style: p
                                        .text(
                                          exam.seat.isEmpty ? 14 : 23,
                                          bold: true,
                                          color: accent,
                                        )
                                        .copyWith(height: 1.2),
                                  ),
                                ],
                              ),
                            ),
                          ),
                        ],
                      ),
                    ),
                  ),
                ),
                Positioned(top: -8, left: -8, child: notch()),
                Positioned(top: -8, right: -8, child: notch()),
              ],
            ),
          ],
        ),
        () => details(exam),
        radius: 21,
      ),
    );
  }

  Widget bands() => Container(
    margin: const EdgeInsets.only(top: 17, bottom: 13),
    padding: const EdgeInsets.all(4),
    decoration: p.box(15, fill: p.pick(0xffe9eff9, 0xff182943)),
    child: Row(
      children: [
        for (final g in ExamGroup.values)
          Expanded(
            child: Semantics(
              selected: group == g,
              child: Container(
                key: ValueKey('exam-tab-${g.name}'),
                decoration: group == g ? p.box(12, raised: true) : null,
                child: button(
                  ConstrainedBox(
                    constraints: const BoxConstraints(minHeight: 37),
                    child: Center(
                      child: FittedBox(
                        fit: BoxFit.scaleDown,
                        child: Row(
                          mainAxisSize: MainAxisSize.min,
                          children: [
                            Text(
                              g.label,
                              style: p.text(
                                13,
                                bold: group == g,
                                color: group == g ? accent : p.low,
                              ),
                            ),
                            const SizedBox(width: 6),
                            Text(
                              '${schedule.inGroup(g).length}',
                              style: p.text(
                                12,
                                bold: true,
                                color: group == g ? accent : p.low,
                              ),
                            ),
                          ],
                        ),
                      ),
                    ),
                  ),
                  () => showList(g),
                ),
              ),
            ),
          ),
      ],
    ),
  );

  List<Widget> agenda() {
    final upcoming = group == ExamGroup.upcoming,
        unknown = group == ExamGroup.pending;
    final records = schedule.inGroup(group).skip(upcoming ? 1 : 0);
    final grouped = <DateTime?, List<ExamEntry>>{};
    for (final e in records) {
      (grouped[e.date] ??= []).add(e);
    }
    final days = grouped.entries.toList();
    return [
      if (schedule.next case final exam?)
        SliverToBoxAdapter(child: ticket(exam)),
      SliverToBoxAdapter(child: bands()),
      SliverToBoxAdapter(
        child: Padding(
          padding: const EdgeInsets.fromLTRB(3, 5, 3, 10),
          child: Row(
            children: [
              Expanded(
                child: Text(
                  upcoming
                      ? '后续考试'
                      : unknown
                      ? '时间待定'
                      : '已过考试',
                  style: p.text(16, bold: true),
                ),
              ),
              Flexible(
                child: Text(
                  upcoming
                      ? '按开考时间排列'
                      : unknown
                      ? '等待教务更新'
                      : '最近的在前',
                  style: p.text(12, color: p.low),
                ),
              ),
            ],
          ),
        ),
      ),
      if (days.isEmpty)
        SliverToBoxAdapter(
          child: empty(
            upcoming
                ? '暂无后续考试'
                : unknown
                ? '暂无待定考试'
                : '暂无已过考试',
          ),
        )
      else
        SliverList.builder(
          itemCount: days.length,
          itemBuilder: (c, i) => bundle(days[i].key, days[i].value),
        ),
    ];
  }

  Widget bundle(DateTime? day, List<ExamEntry> exams) {
    final count = day == null ? 0 : schedule.on(day).length;
    return Container(
      margin: const EdgeInsets.only(bottom: 10),
      padding: EdgeInsets.symmetric(horizontal: narrow ? 8 : 12),
      decoration: p.box(17, raised: true),
      child: Row(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          if (day != null)
            Container(
              width: (narrow ? 43.0 : 53.0) * (large ? 1.2 : 1),
              margin: EdgeInsets.fromLTRB(0, 13, narrow ? 7 : 11, 13),
              padding: EdgeInsets.only(right: narrow ? 7 : 11),
              decoration: BoxDecoration(
                border: Border(right: BorderSide(color: p.line)),
              ),
              child: button(
                Column(
                  children: [
                    Text('${day.month}月', style: p.text(11, color: p.low)),
                    FittedBox(
                      fit: BoxFit.scaleDown,
                      child: Text(
                        twoDigits(day.day),
                        style: p.text(23, bold: true).copyWith(height: 1.16),
                      ),
                    ),
                    Text(weekday(day), style: p.text(11, color: p.low)),
                    if (count > 1)
                      Padding(
                        padding: const EdgeInsets.only(top: 10),
                        child: badge('$count 场', small: true),
                      ),
                  ],
                ),
                count > 0 ? () => showDate(day) : null,
                label: count > 0 ? '在月历中查看${dateLabel(day)}' : null,
              ),
            ),
          Expanded(
            child: Column(
              children: [
                for (final (i, e) in exams.indexed) ...[
                  if (i > 0) Divider(height: 1, color: p.line),
                  examRow(e),
                ],
              ],
            ),
          ),
        ],
      ),
    );
  }

  Widget badge(String text, {bool small = false}) => Container(
    decoration: p.box(small ? 7 : 9, fill: apricot),
    padding: EdgeInsets.symmetric(
      horizontal: small ? 5 : 9,
      vertical: small ? 3 : 4,
    ),
    child: FittedBox(
      fit: BoxFit.scaleDown,
      child: Text(
        text,
        style: p.text(small ? 11 : 12, color: amber, bold: true),
      ),
    ),
  );

  Widget examRow(ExamEntry exam, {bool byDate = false}) {
    final past = exam.group(schedule.now) == ExamGroup.past;
    final infoSize = narrow ? 11.0 : 12.0;
    final where = [
      rowIcon(
        Icons.location_on_outlined,
        exam.room.isEmpty ? '考场待公布' : exam.room,
        size: infoSize,
        iconSize: 13,
      ),
      rowIcon(
        Icons.chair_outlined,
        exam.seatLabel,
        size: infoSize,
        iconSize: 13,
        color: exam.seat.isEmpty ? amber : p.low,
      ),
    ];
    final name = Text(
      exam.name,
      style: p.text(
        narrow
            ? 14
            : byDate
            ? 16
            : 15,
        color: past ? p.low : p.ink,
        bold: true,
      ),
    );
    final time = Text(
      exam.time.isEmpty ? '时间待定' : exam.time,
      style: p.text(14, color: past ? p.low : accent, bold: true),
    );
    return Container(
      key: ValueKey('exam-row-${exam.order}'),
      decoration: byDate ? p.box(17, raised: true) : null,
      child: button(
        ConstrainedBox(
          constraints: const BoxConstraints(minHeight: 86),
          child: Padding(
            padding: EdgeInsets.symmetric(
              vertical: byDate ? 12 : 13,
              horizontal: byDate ? (narrow ? 9 : 13) : 0,
            ),
            child: Row(
              children: [
                Expanded(
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.stretch,
                    children: [
                      if (byDate || large) ...[
                        name,
                        if (!byDate) time,
                      ] else
                        Row(
                          children: [
                            Expanded(child: name),
                            const SizedBox(width: 6),
                            time,
                          ],
                        ),
                      const SizedBox(height: 5),
                      if (byDate)
                        Column(
                          crossAxisAlignment: CrossAxisAlignment.start,
                          children: [
                            where.first,
                            const SizedBox(height: 3),
                            where.last,
                          ],
                        )
                      else
                        Wrap(
                          spacing: narrow ? 6 : 9,
                          runSpacing: 3,
                          children: where,
                        ),
                      if (exam.extra.isNotEmpty)
                        Text(exam.extra, style: p.text(12, color: p.low)),
                    ],
                  ),
                ),
                SizedBox(width: narrow ? 3 : 9),
                Icon(
                  Icons.chevron_right_rounded,
                  color: p.low.withValues(alpha: .73),
                  size: 16,
                ),
              ],
            ),
          ),
        ),
        () => details(exam),
        radius: 17,
      ),
    );
  }

  List<Widget> monthView() {
    final events = schedule.on(selected);
    return [
      SliverToBoxAdapter(child: monthGrid()),
      SliverToBoxAdapter(
        child: Padding(
          padding: const EdgeInsets.fromLTRB(3, 17, 3, 8),
          child: Row(
            children: [
              Expanded(
                child: Align(
                  alignment: Alignment.centerLeft,
                  child: FittedBox(
                    fit: BoxFit.scaleDown,
                    child: Text(
                      dayLabel(selected),
                      style: p.text(narrow ? 16 : 17, bold: true),
                    ),
                  ),
                ),
              ),
              const SizedBox(width: 5),
              if (events.length > 1)
                badge('同日 ${events.length} 场')
              else
                Text('${events.length} 场考试', style: p.text(12, color: p.low)),
            ],
          ),
        ),
      ),
      if (events.isEmpty)
        SliverToBoxAdapter(child: empty('当天没有已排定的考试', jump: true))
      else
        SliverList.builder(
          itemCount: events.length,
          itemBuilder: (c, i) {
            final exam = events[i],
                past = exam.group(schedule.now) == ExamGroup.past;
            final side = math.max(
              53.0,
              MediaQuery.textScalerOf(c).scale(15) * 3.6,
            );
            return Stack(
              children: [
                if (events.length > 1)
                  Positioned(
                    left: side + 14,
                    top: i == 0 ? 26 : 0,
                    bottom: i == events.length - 1 ? null : 0,
                    height: i == events.length - 1 ? 26 : null,
                    child: Container(width: 1, color: p.line),
                  ),
                Padding(
                  padding: const EdgeInsets.fromLTRB(2, 0, 2, 10),
                  child: Row(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      SizedBox(
                        width: side,
                        child: Padding(
                          padding: const EdgeInsets.only(top: 15),
                          child: Column(
                            crossAxisAlignment: CrossAxisAlignment.end,
                            children: [
                              FittedBox(
                                fit: BoxFit.scaleDown,
                                child: Text(
                                  exam.time,
                                  style: p.text(15, bold: true),
                                ),
                              ),
                              const SizedBox(height: 3),
                              Text(
                                past ? '已过' : '开考',
                                style: p.text(11, color: p.low),
                              ),
                            ],
                          ),
                        ),
                      ),
                      Container(
                        margin: const EdgeInsets.fromLTRB(7, 21, 9, 0),
                        width: 10,
                        height: 10,
                        decoration: BoxDecoration(
                          shape: BoxShape.circle,
                          color: accent,
                          border: Border.all(color: sky, width: 2),
                          boxShadow: [
                            BoxShadow(color: accent, spreadRadius: 1),
                          ],
                        ),
                      ),
                      Expanded(child: examRow(exam, byDate: true)),
                    ],
                  ),
                ),
              ],
            );
          },
        ),
      if (schedule.pending.isNotEmpty)
        SliverToBoxAdapter(
          child: Container(
            margin: const EdgeInsets.only(top: 6),
            decoration: p.box(15, fill: p.slate),
            child: button(
              Padding(
                padding: const EdgeInsets.symmetric(
                  vertical: 12,
                  horizontal: 13,
                ),
                child: Row(
                  children: [
                    Icon(Icons.event_note_outlined, size: 18, color: accent),
                    const SizedBox(width: 9),
                    Expanded(
                      child: Text(
                        '另有 ${schedule.pending.length} 场考试时间待定',
                        style: p.text(13, color: accent),
                      ),
                    ),
                    Icon(Icons.chevron_right_rounded, size: 18, color: accent),
                  ],
                ),
              ),
              () => showList(ExamGroup.pending),
            ),
          ),
        ),
    ];
  }

  Widget monthGrid() {
    final month = examMonth(selected), days = ExamSchedule.cells(selected);
    final index = schedule.months.indexOf(month);
    Widget arrow(bool forward) {
      final target = index + (forward ? 1 : -1);
      final valid = target >= 0 && target < schedule.months.length;
      return Tooltip(
        message: forward ? '下一个考试月' : '上一个考试月',
        child: button(
          SizedBox(
            width: 34,
            height: 42,
            child: Icon(
              forward
                  ? Icons.chevron_right_rounded
                  : Icons.chevron_left_rounded,
              color: valid ? accent : accent.withValues(alpha: .35),
              size: 18,
            ),
          ),
          valid
              ? () => showDate(schedule.focusIn(schedule.months[target]))
              : null,
        ),
      );
    }

    Widget legend(String label, Color color, {bool doubleDot = false}) => Row(
      mainAxisSize: MainAxisSize.min,
      children: [
        dot(color),
        if (doubleDot) ...[const SizedBox(width: 3), dot(color)],
        const SizedBox(width: 4),
        Text(label, style: p.text(11, color: p.low)),
      ],
    );
    final height = math.max(
      47.0,
      MediaQuery.textScalerOf(context).scale(15) * 1.6 + 12,
    );
    return Container(
      decoration: p.box(21, raised: true),
      padding: narrow
          ? const EdgeInsets.fromLTRB(5, 8, 5, 12)
          : const EdgeInsets.fromLTRB(12, 11, 12, 13),
      child: Column(
        children: [
          Row(
            children: [
              const SizedBox(width: 4),
              Expanded(
                child: Align(
                  alignment: Alignment.centerLeft,
                  child: FittedBox(
                    fit: BoxFit.scaleDown,
                    child: Text(
                      '${month.year} 年 ${month.month} 月',
                      style: p.text(17, bold: true),
                    ),
                  ),
                ),
              ),
              arrow(false),
              if (schedule.next != null)
                Container(
                  decoration: p.box(11, fill: p.frost),
                  child: button(
                    Padding(
                      padding: const EdgeInsets.symmetric(
                        vertical: 9,
                        horizontal: 10,
                      ),
                      child: Text(
                        '下一场',
                        style: p.text(12, bold: true, color: accent),
                      ),
                    ),
                    () => showDate(schedule.focus),
                  ),
                ),
              arrow(true),
            ],
          ),
          const SizedBox(height: 10),
          Row(
            children: [
              for (int i = 0; i < 7; i++)
                Expanded(
                  child: Center(
                    child: Text(_weekdays[i], style: p.text(12, color: p.low)),
                  ),
                ),
            ],
          ),
          const SizedBox(height: 6),
          for (int row = 0; row < days.length; row += 7)
            Padding(
              padding: const EdgeInsets.only(top: 2),
              child: Row(
                children: [
                  for (int i = 0; i < 7; i++)
                    Expanded(
                      child: SizedBox(
                        height: height,
                        child: cell(days[row + i], month),
                      ),
                    ),
                ],
              ),
            ),
          const SizedBox(height: 8),
          Divider(height: 1, color: p.line),
          const SizedBox(height: 12),
          Wrap(
            spacing: narrow ? 12 : 17,
            runSpacing: 5,
            alignment: WrapAlignment.center,
            children: [
              legend('待考', accent),
              legend('同日多场', multiColor, doubleDot: true),
              legend('已过', p.low.withValues(alpha: .62)),
            ],
          ),
        ],
      ),
    );
  }

  Color get multiColor => p.pick(0xffc27539, 0xfff7b472);
  Widget dot(Color color) => Container(
    width: 5,
    height: 5,
    decoration: BoxDecoration(color: color, shape: BoxShape.circle),
  );

  Widget cell(DateTime date, DateTime month) {
    final exams = schedule.on(date);
    final outside = examMonth(date) != month;
    final current = date == examDay(schedule.now);
    final active = selected == date;
    final fg = active
        ? Colors.white
        : current
        ? accent
        : outside
        ? p.low.withValues(alpha: .5)
        : p.ink;
    final contents = Column(
      mainAxisAlignment: MainAxisAlignment.center,
      children: [
        FittedBox(
          fit: BoxFit.scaleDown,
          child: Text(
            current && !outside ? '今' : '${date.day}',
            style: p
                .text(
                  15,
                  color: fg,
                  bold: current || exams.isNotEmpty || active,
                )
                .copyWith(
                  decoration: current && !outside
                      ? TextDecoration.underline
                      : TextDecoration.none,
                  decorationColor: fg,
                ),
          ),
        ),
        const SizedBox(height: 3),
        SizedBox(
          height: 5,
          child: Row(
            mainAxisAlignment: MainAxisAlignment.center,
            children: [
              if (!outside)
                for (final (i, e) in exams.take(3).indexed) ...[
                  if (i > 0) const SizedBox(width: 3),
                  dot(
                    active
                        ? Colors.white
                        : e.group(schedule.now) == ExamGroup.past
                        ? p.low.withValues(alpha: .62)
                        : exams.length > 1
                        ? multiColor
                        : accent,
                  ),
                ],
            ],
          ),
        ),
      ],
    );
    if (outside) return ExcludeSemantics(child: contents);
    return Semantics(
      selected: active,
      label: '${dayLabel(date)}，${exams.length} 场考试',
      button: true,
      child: Container(
        key: ValueKey('exam-date-${date.year}-${date.month}-${date.day}'),
        decoration: active
            ? p.box(13, fill: p.pick(0xff3159b0, 0xff365daa))
            : null,
        child: button(ExcludeSemantics(child: contents), () => showDate(date)),
      ),
    );
  }

  Future<void> details(ExamEntry exam) async {
    final date = exam.date;
    final dated = exam.start != null && date != null;
    final siblings = dated ? schedule.on(date) : const <ExamEntry>[];
    final status = exam.group(schedule.now);
    final label = status == ExamGroup.pending
        ? '时间待定'
        : status == ExamGroup.past
        ? '已过'
        : siblings.length > 1
        ? '同日 ${siblings.length} 场 · 第 ${siblings.indexOf(exam) + 1} 场'
        : exam == schedule.next
        ? '下一场考试'
        : '待考';
    final fromCalendar = calendar;
    Widget fact(IconData icon, String key, String value, {bool big = false}) =>
        Column(
          children: [
            Padding(
              padding: const EdgeInsets.symmetric(vertical: 14, horizontal: 2),
              child: Row(
                children: [
                  rowIcon(icon, key, size: 13, iconSize: 16),
                  const SizedBox(width: 14),
                  Expanded(
                    child: Text(
                      value,
                      textAlign: TextAlign.end,
                      style: p.text(
                        big ? 29 : 16,
                        bold: true,
                        color: big ? accent : p.ink,
                      ),
                    ),
                  ),
                ],
              ),
            ),
            Divider(height: 1, color: p.line),
          ],
        );
    final go = await showModalBottomSheet<bool>(
      context: context,
      useRootNavigator: true,
      isScrollControlled: true,
      useSafeArea: true,
      backgroundColor: p.sheet,
      barrierColor: const Color(0x65081837),
      sheetAnimationStyle: host.still
          ? AnimationStyle.noAnimation
          : const AnimationStyle(duration: Duration(milliseconds: 240)),
      shape: const RoundedRectangleBorder(
        borderRadius: BorderRadius.vertical(top: Radius.circular(24)),
      ),
      builder: (c) {
        if (!mounted) return const SizedBox.shrink();
        openSheet = ModalRoute.of(c);
        return SafeArea(
          top: false,
          child: ConstrainedBox(
            constraints: BoxConstraints(
              maxHeight: MediaQuery.sizeOf(c).height * .85,
            ),
            child: Padding(
              padding: narrow
                  ? const EdgeInsets.fromLTRB(13, 14, 13, 20)
                  : const EdgeInsets.fromLTRB(20, 18, 20, 24),
              child: Column(
                mainAxisSize: MainAxisSize.min,
                children: [
                  Row(
                    children: [
                      Expanded(
                        child: Text('考试详情', style: p.text(19, bold: true)),
                      ),
                      Container(
                        width: 42,
                        height: 42,
                        decoration: p.box(15, border: p.line),
                        child: IconButton(
                          tooltip: '关闭',
                          icon: Icon(
                            Icons.close_rounded,
                            size: 19,
                            color: p.ink,
                          ),
                          onPressed: () => Navigator.pop(c),
                        ),
                      ),
                    ],
                  ),
                  Flexible(
                    child: ListView(
                      shrinkWrap: true,
                      children: [
                        Container(
                          margin: const EdgeInsets.only(top: 15, bottom: 11),
                          padding: const EdgeInsets.symmetric(
                            horizontal: 12,
                            vertical: 17,
                          ),
                          decoration: p.box(16, fill: p.frost),
                          child: Column(
                            children: [
                              Text(
                                exam.name,
                                textAlign: TextAlign.center,
                                style: p.text(22, bold: true, color: accent),
                              ),
                              const SizedBox(height: 5),
                              Text(label, style: p.text(13, color: accent)),
                            ],
                          ),
                        ),
                        fact(
                          Icons.calendar_month_outlined,
                          '考试日期',
                          date == null
                              ? '待公布'
                              : '${date.year} 年 ${dayLabel(date)}',
                        ),
                        fact(
                          Icons.access_time_rounded,
                          '开考时间',
                          exam.time.isEmpty ? '待公布' : exam.time,
                        ),
                        fact(
                          Icons.location_on_outlined,
                          '考场',
                          exam.room.isEmpty ? '待公布' : exam.room,
                        ),
                        fact(
                          Icons.chair_outlined,
                          '座位号',
                          exam.seat.isEmpty ? '待公布' : exam.seatLabel,
                          big: exam.seat.isNotEmpty,
                        ),
                        if (exam.kind.isNotEmpty)
                          fact(Icons.description_outlined, '考试类型', exam.kind),
                        if (exam.extra.isNotEmpty)
                          fact(Icons.info_outline_rounded, '教务原文', exam.extra),
                        if (dated) ...[
                          const SizedBox(height: 19),
                          FilledButton.icon(
                            style: FilledButton.styleFrom(
                              backgroundColor: p.pick(0xff3159b0, 0xff365daa),
                              foregroundColor: Colors.white,
                            ),
                            onPressed: () => Navigator.pop(c, true),
                            icon: Icon(
                              fromCalendar
                                  ? Icons.format_list_bulleted_rounded
                                  : Icons.calendar_month_outlined,
                              size: 17,
                            ),
                            label: Text(fromCalendar ? '返回考试清单' : '在月历中查看'),
                          ),
                        ],
                      ],
                    ),
                  ),
                ],
              ),
            ),
          ),
        );
      },
    );
    openSheet = null;
    if (!mounted || go != true || !dated) return;
    if (fromCalendar) {
      showList(exam.group(schedule.now));
    } else {
      showDate(date);
    }
  }
}

class _SeatDivider extends CustomPainter {
  const _SeatDivider(this.color);
  final Color color;
  @override
  void paint(Canvas canvas, Size size) {
    final paint = Paint()
      ..color = color
      ..strokeWidth = 1;
    for (double y = 0; y < size.height; y += 6) {
      canvas.drawLine(Offset(.5, y), Offset(.5, y + 3), paint);
    }
  }

  @override
  bool shouldRepaint(_SeatDivider old) => old.color != color;
}
