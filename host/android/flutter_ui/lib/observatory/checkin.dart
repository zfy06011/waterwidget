part of 'observatory.dart';

typedef _SessionKey = ({String? owner, DateTime date, String id, int start});

// v3 returns structured course fields but only a text receipt for verify/checkin.
// Keep receipt and eligibility separate: an accepted request may still be pending.
class _Attendance extends ChangeNotifier {
  String op = '',
      state = '',
      method = '',
      record = '',
      feedback = '',
      error = '',
      reason = '';
  bool eligible = false, accepted = false, uncertain = false;
  bool get busy => op.isNotEmpty;
  bool get verified => record == '正常';
  bool get pending => !verified && (accepted || uncertain);
  bool get onsite => state == '签到中' && (method == '二维码签到' || method == '手势签到');
  bool get canSubmit =>
      !busy &&
      !verified &&
      !pending &&
      eligible &&
      state == '签到中' &&
      method == '定位签到';
  String get label {
    if (busy) {
      return switch (op) {
        'verify' => '核对中',
        'checkin' => '提交中',
        _ => '查询中',
      };
    }
    if (verified) return '已核实';
    if (pending) return '待核实';
    if (record.isNotEmpty) return record;
    if (canSubmit) return '可签到';
    if (onsite) return '现场签到';
    if (error.isNotEmpty || state.isEmpty) return '查状态';
    return state;
  }

  String get hint {
    if (busy) {
      return switch (op) {
        'verify' => '正在核对本节课考勤…',
        'checkin' => '正在提交并回查考勤，请勿重复操作。',
        _ => '正在刷新…',
      };
    }
    if (error.isNotEmpty) return error;
    if (verified) return '已查到本节课的正常考勤记录。';
    if (accepted) return '暂未查到考勤记录，请稍后核对，无需重复提交。';
    if (uncertain) return '提交结果待确认，请先核对考勤记录。';
    if (onsite) return '需在喜鹊儿官方客户端完成，星域可核对记录。';
    if (canSubmit) return '确认后仅使用本次定位，提交后回查考勤。';
    if (reason.isNotEmpty) return reason;
    if (record.isNotEmpty) return '考勤记录为「$record」';
    return state == '未发起' ? '老师还未发起签到。' : '点击查看本节课的签到状态与考勤记录。';
  }

  void read(Map<String, dynamic> data) {
    final fields = {for (final row in _rows(data['rows'])) row['title']: row};
    String value(String key) => _txt(fields[key]?['value'], '');
    state = value('签到状态');
    reason = _txt(fields['签到状态']?['note'], '');
    method = switch (data['method']) {
      'location' => '定位签到',
      'qrcode' => '二维码签到',
      'gesture' => '手势签到',
      _ => value('签到方式'),
    };
    eligible = data['submit'] == true && data['method'] == 'location';
    final raw = value('考勤记录');
    if (raw.isNotEmpty && raw != '未知') {
      record = raw;
      accepted = uncertain = false;
      feedback = '';
    }
    if (state.isEmpty) error = '未取得签到状态，请刷新。';
  }

  void receipt(String message, bool submitted) {
    feedback = message;
    final parts = message.split(' · ');
    final detail = submitted && parts.length > 1
        ? parts.skip(1).join(' · ')
        : message;
    final other = RegExp(r'^考勤记录为「([^」]+)」$').firstMatch(detail);
    if (detail == '考勤已落库' && (!submitted || parts.length > 1)) {
      record = '正常';
      accepted = uncertain = false;
    } else if (other != null) {
      record = other[1]!;
      accepted = uncertain = false;
    } else if (submitted) {
      record = '';
      eligible = false;
      accepted =
          parts.length > 1 &&
          (detail.startsWith('该节次仍无考勤记录') ||
              detail.startsWith('回查失败') ||
              detail.startsWith('缺少'));
      uncertain = !accepted;
    }
  }

  Future<void> perform(
    String action,
    Future<Map<String, dynamic>> Function() request,
  ) async {
    if (busy || action == 'checkin' && !canSubmit) return;
    op = action;
    error = '';
    notifyListeners();
    try {
      final result = await request();
      if (action == 'course') {
        read(result);
      } else {
        receipt(_txt(result['message'], '暂未获取考勤回执'), action == 'checkin');
      }
    } on Exception catch (e) {
      error = e is PlatformException
          ? _txt(e.message, '服务暂不可用，请稍后刷新。')
          : '服务暂不可用，请稍后刷新。';
      if (action != 'verify') eligible = false;
      if (action == 'checkin') {
        // Only these failures are known to precede dispatch to the school.
        uncertain = !const {
          '定位签到需要本次使用时的精确位置权限',
          '未取得当前精确位置，请检查定位开关后重试',
          '当前签到方式或状态不允许定位提交',
          '签到状态已更新，请刷新',
          '服务未提供有效签到基准位置',
          '正在请求定位权限',
          '当前操作还在处理，请稍候',
        }.contains(error);
      }
    } finally {
      op = '';
      notifyListeners();
    }
  }
}

class _Checkin extends StatefulWidget {
  const _Checkin(this.service, this.data, {super.key});
  final _ServiceState service;
  final Map<String, dynamic> data;
  @override
  State<_Checkin> createState() => _CheckinState();
}

class _CheckinState extends State<_Checkin> {
  _ServiceState get service => widget.service;
  _ShellState get host => service.h;
  late final String? owner = host.ownerFor('xiqueer');
  late CourseWeek week;
  late DateTime now;
  late _StudyColors p;
  Timer? timer;
  int? request;
  ModalRoute<dynamic>? sheet;
  bool get weekly => service.checkinDay != null;
  int? get today => week.today(now);
  int? get day => service.checkinDay ?? today;
  bool get narrow => MediaQuery.sizeOf(context).width <= 355;
  bool get large => MediaQuery.textScalerOf(context).scale(14) > 17;
  Color get sky => p.pick(0xfff4f7fe, 0xff0c1526);
  Color get cta => p.pick(0xff2e57b1, 0xff355eb6);
  Color get accent => p.pick(0xff3057ab, 0xffafc9ff);
  Color get ok => p.pick(0xff15675a, 0xff98e8d2);
  Color get warm => p.pick(0xff924916, 0xffffd0a6);
  DateTime clock() =>
      context
          .findAncestorWidgetOfExactType<ObservatoryApp>()
          ?.timetableClock
          ?.call() ??
      DateTime.now();
  String when(int d) => [
    if (week.date(d) case final date?) dateLabel(date),
    '周${_weekdays[d - 1]}',
  ].join(' · ');
  String location(Lesson l) =>
      [l.room, l.teacher, l.extra].where((s) => s.isNotEmpty).join('   ');
  CourseWeek readWeek() => CourseWeek(
    widget.data,
    _rows(widget.data['rows']),
    service.calendar.clock ?? const {},
  );
  List<Lesson> get ongoing {
    final minute = now.hour * 60 + now.minute;
    return (week.byDay[today] ?? <Lesson>[])
        .where(
          (l) =>
              l.time != null && l.time!.from <= minute && l.time!.to > minute,
        )
        .toList();
  }

  Lesson? get focus => ongoing.length == 1 ? ongoing.first : null;
  bool get active =>
      mounted &&
      service.current &&
      host.ownerFor('xiqueer') == owner &&
      host.logged('xiqueer') &&
      !host.disabled('xiqueer');
  _Attendance? status(Lesson l) {
    final id = _txt(l.raw['id'], '');
    if (today != l.day ||
        id.isEmpty ||
        week.number == 0 ||
        week.byDay[l.day]!
                .where((o) => o.start == l.start && _txt(o.raw['id'], '') == id)
                .length !=
            1) {
      return null;
    }
    final key = (owner: owner, date: week.date(l.day)!, id: id, start: l.start);
    return host.attendance.putIfAbsent(key, _Attendance.new);
  }

  void run(Lesson l, String op) {
    if (!active || week.today(clock()) != l.day) return;
    final a = status(l);
    if (a == null || a.busy) return;
    if (op == 'checkin' &&
        host.attendance.values.any((other) => other.op == 'checkin')) {
      host.message('上一门课正在提交，请稍候再试。');
      return;
    }
    unawaited(
      a.perform(
        op,
        () => host.command(service.path, op, {
          'item': l.raw['id'],
          'week': week.number,
          'day': l.day,
          'start': l.start,
        }),
      ),
    );
  }

  @override
  void initState() {
    super.initState();
    now = clock();
    week = readWeek();
    host.attendance.removeWhere(
      (key, a) =>
          !a.busy &&
          (key.owner != owner ||
              key.date != DateTime.utc(now.year, now.month, now.day)),
    );
    tick();
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (!active) return;
      if (service.calendar.clock == null &&
          week.lessons.any((l) => l.time == null)) {
        unawaited(loadClock());
      } else {
        refreshCurrent();
      }
    });
  }

  void refreshCurrent() {
    if (focus case final l?) {
      final a = status(l);
      if (a != null && !a.pending && !a.verified && a.error.isEmpty) {
        run(l, 'course');
      }
    }
  }

  Future<void> loadClock() async {
    final id = request = ++_readSerial;
    try {
      final result = await _fetch(
        'xiqueer/schedule',
        request: id,
        owner: owner,
      );
      if (!mounted || host.ownerFor('xiqueer') != owner) return;
      final slots = sectionClock(_rows(result['rows']));
      if (slots.isNotEmpty) {
        setState(() {
          service.calendar.clock = slots;
          week = readWeek();
        });
      }
    } on Exception {
      // Courses remain accessible by section without guessing missing times.
    } finally {
      request = null;
      if (active) refreshCurrent();
    }
  }

  void tick() {
    timer = Timer(Duration(seconds: 60 - now.second), () {
      if (!mounted) return;
      final old = focus;
      final next = clock();
      if (now.day != next.day ||
          now.month != next.month ||
          now.year != next.year) {
        service.checkinDay = null;
        service.again();
        return;
      }
      setState(() => now = next);
      if (old != focus && active && host.widget.active) refreshCurrent();
      tick();
    });
  }

  @override
  void dispose() {
    timer?.cancel();
    if (request case final id?) unawaited(_cancelRead(id));
    final route = sheet;
    if (route != null) {
      WidgetsBinding.instance.addPostFrameCallback((_) {
        if (route.isActive) route.navigator?.removeRoute(route);
      });
    }
    super.dispose();
  }

  void switchView() => setState(
    () => service.checkinDay = weekly
        ? null
        : today ?? week.lessons.firstOrNull?.day ?? 1,
  );
  Widget button(
    Widget child,
    VoidCallback? tap, {
    String? label,
    double radius = 13,
  }) => _press(context, child, tap, label: label, radius: radius);
  Widget line(
    IconData icon,
    String text, {
    Color? color,
    double size = 12,
    bool bold = false,
    double gap = 5,
  }) => Row(
    mainAxisSize: MainAxisSize.min,
    children: [
      Icon(icon, color: color ?? p.low, size: size + 3),
      SizedBox(width: gap),
      Flexible(
        child: Text(
          text,
          style: p.text(size, color: color ?? p.low, bold: bold),
        ),
      ),
    ],
  );
  Widget round(
    IconData icon,
    String label,
    VoidCallback? tap, {
    bool filled = false,
  }) => Tooltip(
    message: label,
    child: Container(
      width: filled ? 48 : 42,
      height: filled ? 48 : 42,
      decoration: p.box(
        15,
        fill: filled ? p.frost : p.sheet,
        border: filled ? null : p.line,
      ),
      child: button(
        Icon(icon, size: 19, color: filled ? accent : p.ink),
        tap,
        radius: 15,
      ),
    ),
  );
  Widget primary(
    String text,
    VoidCallback? tap, {
    IconData? icon,
    bool secondary = false,
  }) {
    final ink = secondary ? accent : Colors.white;
    return Container(
      decoration: p.box(
        14,
        fill: secondary ? p.frost : cta,
        raised: !secondary,
      ),
      child: button(
        Container(
          alignment: Alignment.center,
          constraints: const BoxConstraints(minHeight: 48),
          padding: const EdgeInsets.symmetric(horizontal: 10, vertical: 8),
          child: icon == null
              ? Text(text, style: p.text(14, color: ink, bold: true))
              : line(icon, text, color: ink, size: 14, bold: true),
        ),
        tap,
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    p = _StudyColors(_palette(context).dark);
    final inset = math.max(
      narrow ? 8.0 : 14.0,
      (MediaQuery.sizeOf(context).width - 540) / 2,
    );
    final bottom =
        MediaQuery.paddingOf(context).bottom +
        16 +
        (host.dockVisible ? _dockHeight(context, tabs: host.dock.length) : 0) +
        (host.waterInProgress ? _waterPillHeight(context) + _waterPillGap : 0);
    final lessons = week.byDay[day] ?? <Lesson>[];
    return ColoredBox(
      color: sky,
      child: RefreshIndicator(
        onRefresh: () async {
          final parent = service;
          parent.again();
          await WidgetsBinding.instance.endOfFrame;
          if (parent.mounted) {
            try {
              await parent.pending;
            } on Exception {
              /* The service renders retry and login. */
            }
          }
        },
        child: TweenAnimationBuilder<double>(
          key: ValueKey((weekly, day)),
          tween: Tween(begin: host.still ? 1.0 : 0.0, end: 1.0),
          duration: Duration(milliseconds: host.still ? 0 : 200),
          curve: Curves.easeOut,
          builder: (_, v, child) => Transform.translate(
            offset: Offset(7 * (1 - v), 0),
            child: Opacity(opacity: .72 + .28 * v, child: child),
          ),
          child: SingleChildScrollView(
            physics: const AlwaysScrollableScrollPhysics(),
            padding: EdgeInsets.fromLTRB(inset, 17, inset, bottom),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                header(),
                if (weekly)
                  weekBar()
                else if (focus case final l?)
                  hero(l)
                else if (ongoing.length > 1)
                  note('当前时段有多门课，请选择对应课程查询签到。')
                else if (today == null)
                  note('课表日期与今天无法对应，请下拉刷新或查看本周课程。')
                else if (lessons.isNotEmpty)
                  note(
                    lessons.every((l) => l.time == null)
                        ? '暂未取得作息时间，请按节次选择课程查询签到。'
                        : '当前没有进行中的课程，点选今日课程可查签到状态。',
                  ),
                Padding(
                  padding: const EdgeInsets.fromLTRB(3, 20, 3, 13),
                  child: Wrap(
                    alignment: WrapAlignment.spaceBetween,
                    crossAxisAlignment: WrapCrossAlignment.center,
                    spacing: 6,
                    children: [
                      Text(
                        weekly ? when(day!) : '今日课程',
                        style: p.text(17, bold: true),
                      ),
                      Text(
                        weekly
                            ? '${lessons.length} 门课程'
                            : today == null
                            ? '日期待确认'
                            : '${when(day!)}　${lessons.length} 门',
                        style: p.text(12, color: p.low),
                      ),
                    ],
                  ),
                ),
                if (lessons.isEmpty)
                  Padding(
                    padding: const EdgeInsets.symmetric(vertical: 30),
                    child: Center(
                      child: line(
                        Icons.coffee_outlined,
                        today == null && !weekly
                            ? '暂无可确认的今日课程'
                            : weekly
                            ? '这天没有课'
                            : '今天没有课',
                        size: 14,
                      ),
                    ),
                  ),
                for (final l in lessons) course(l, l == lessons.last),
                if (week.unscheduled.isNotEmpty)
                  note(
                    '节次待确认 · ${week.unscheduled.map((r) => _txt(r['title'])).join('、')}',
                  ),
                Center(
                  child: button(
                    Padding(
                      padding: const EdgeInsets.symmetric(vertical: 13),
                      child: Row(
                        mainAxisSize: MainAxisSize.min,
                        children: [
                          Flexible(
                            child: line(
                              Icons.info_outline,
                              '签到方式与考勤说明',
                              color: accent,
                            ),
                          ),
                          Icon(Icons.chevron_right, size: 16, color: accent),
                        ],
                      ),
                    ),
                    () => open(null),
                  ),
                ),
              ],
            ),
          ),
        ),
      ),
    );
  }

  Widget header() => Padding(
    padding: const EdgeInsets.fromLTRB(2, 0, 2, 14),
    child: Row(
      children: [
        Expanded(
          child: button(
            Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                FittedBox(
                  fit: BoxFit.scaleDown,
                  child: Row(
                    children: [
                      Icon(Icons.chevron_left_rounded, color: accent, size: 14),
                      Text(
                        week.number > 0
                            ? '喜鹊儿   /   第 ${week.number} 周'
                            : '喜鹊儿',
                        style: p.text(12, bold: true, color: accent),
                      ),
                    ],
                  ),
                ),
                Semantics(
                  header: true,
                  child: FittedBox(
                    fit: BoxFit.scaleDown,
                    child: Text(
                      weekly ? '本周课程' : '课程签到',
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
            weekly ? switchView : host.back,
            label: weekly ? '返回今日签到' : '返回',
          ),
        ),
        const SizedBox(width: 5),
        ConstrainedBox(
          constraints: BoxConstraints(maxWidth: narrow ? 108 : 152),
          child: Container(
            decoration: p.box(13, fill: p.frost),
            child: button(
              Padding(
                padding: EdgeInsets.symmetric(
                  horizontal: narrow ? 7 : 11,
                  vertical: 10,
                ),
                child: FittedBox(
                  fit: BoxFit.scaleDown,
                  child: Row(
                    mainAxisSize: MainAxisSize.min,
                    children: [
                      Icon(
                        weekly
                            ? Icons.crop_free
                            : Icons.calendar_month_outlined,
                        color: accent,
                        size: 17,
                      ),
                      const SizedBox(width: 5),
                      Text(
                        weekly ? '今日签到' : '本周课程',
                        style: p.text(13, bold: true, color: accent),
                      ),
                    ],
                  ),
                ),
              ),
              switchView,
            ),
          ),
        ),
        SizedBox(width: narrow ? 6 : 9),
        round(
          p.dark ? Icons.light_mode_outlined : Icons.dark_mode_outlined,
          '切换深浅主题',
          host.changeTheme,
        ),
      ],
    ),
  );

  Widget observe(_Attendance? a, Widget Function() build) => a == null
      ? build()
      : ListenableBuilder(listenable: a, builder: (_, _) => build());
  Widget hero(Lesson l) {
    final a = status(l);
    if (a == null) return note('${l.title} · 课程信息不完整或重复，请下拉刷新后核对。');
    return observe(a, () {
      final done = a.verified, pending = a.pending, ready = a.canSubmit;
      final badge = done
          ? '考勤正常 · 已核实'
          : pending
          ? (a.accepted ? '已受理 · 待核实' : '提交结果 · 待核实')
          : a.state == '签到中' && a.method.isNotEmpty
          ? '签到中 · ${a.method.replaceAll('签到', '')}'
          : a.label;
      final icon = done
          ? Icons.check_rounded
          : pending
          ? Icons.schedule
          : a.onsite
          ? (a.method == '二维码签到' ? Icons.qr_code : Icons.pan_tool_outlined)
          : ready
          ? Icons.location_on_outlined
          : Icons.access_time;
      final (action, glyph) = switch (a.op) {
        'verify' => ('正在核对考勤…', Icons.fact_check_outlined),
        'checkin' => ('正在提交…', Icons.my_location_outlined),
        'course' => ('正在刷新…', Icons.sync),
        _ =>
          done
              ? ('查看考勤记录', Icons.assignment_turned_in_outlined)
              : pending
              ? ('核对考勤记录', Icons.fact_check_outlined)
              : ready
              ? ('使用当前位置签到', Icons.my_location_outlined)
              : a.onsite
              ? ('查看现场签到要求', icon)
              : ('查看签到详情', Icons.info_outline),
      };
      final compact = narrow || large;
      return Container(
        decoration: p.box(21, raised: true),
        clipBehavior: Clip.antiAlias,
        child: Column(
          children: [
            Container(
              width: double.infinity,
              decoration: BoxDecoration(
                gradient: LinearGradient(
                  begin: const Alignment(-1, -.75),
                  end: const Alignment(1, .75),
                  stops: const [0, .59, 1],
                  colors: done
                      ? const [
                          Color(0xff153d54),
                          Color(0xff185967),
                          Color(0xff228484),
                        ]
                      : [
                          p.pick(0xff162e67, 0xff132858),
                          const Color(0xff294b9c),
                          p.pick(0xff416dcc, 0xff3059ac),
                        ],
                ),
              ),
              child: Stack(
                children: [
                  Positioned(
                    right: compact ? 0 : -10,
                    top: compact ? 2 : 0,
                    child: SizedBox(
                      width: compact ? 94 : 172,
                      height: compact ? 84 : 128,
                      child: CustomPaint(
                        painter: _AttendancePlanet(done),
                        child: Center(
                          child: Icon(
                            icon,
                            size: compact ? 21 : 34,
                            color: Colors.white,
                          ),
                        ),
                      ),
                    ),
                  ),
                  button(
                    Padding(
                      padding: EdgeInsets.fromLTRB(
                        narrow ? 12 : 18,
                        16,
                        compact ? 12 : 18,
                        19,
                      ),
                      child: Column(
                        crossAxisAlignment: CrossAxisAlignment.start,
                        children: [
                          Padding(
                            padding: EdgeInsets.only(right: compact ? 73 : 123),
                            child: Row(
                              children: [
                                const SizedBox(width: 3),
                                Container(
                                  width: 7,
                                  height: 7,
                                  decoration: BoxDecoration(
                                    shape: BoxShape.circle,
                                    color: pending
                                        ? const Color(0xffffdd9a)
                                        : const Color(0xff96f1d8),
                                    boxShadow: [
                                      BoxShadow(
                                        color: pending
                                            ? const Color(0x2bffd794)
                                            : const Color(0x2794ffe6),
                                        spreadRadius: 4,
                                      ),
                                    ],
                                  ),
                                ),
                                const SizedBox(width: 11),
                                Flexible(
                                  child: Text(
                                    badge,
                                    style: p
                                        .text(
                                          12,
                                          color: Colors.white,
                                          bold: true,
                                        )
                                        .copyWith(letterSpacing: .4),
                                  ),
                                ),
                              ],
                            ),
                          ),
                          Padding(
                            padding: EdgeInsets.fromLTRB(
                              0,
                              7,
                              compact ? 73 : 123,
                              8,
                            ),
                            child: Text(
                              l.title,
                              style: p
                                  .text(
                                    narrow ? 21 : 25,
                                    bold: true,
                                    color: Colors.white,
                                  )
                                  .copyWith(
                                    letterSpacing: 1,
                                    height: 1.35,
                                    fontWeight: FontWeight.w700,
                                  ),
                            ),
                          ),
                          line(
                            Icons.schedule,
                            '${l.timeText}  │  ${l.sections}',
                            size: 13,
                            color: Colors.white,
                          ),
                          const SizedBox(height: 6),
                          line(
                            Icons.location_on_outlined,
                            location(l).isEmpty
                                ? '教室待定'
                                : location(l).replaceAll('   ', '  │  '),
                            size: 13,
                            color: Colors.white,
                          ),
                        ],
                      ),
                    ),
                    () => open(l),
                  ),
                ],
              ),
            ),
            Padding(
              padding: EdgeInsets.fromLTRB(
                narrow ? 10 : 15,
                14,
                narrow ? 10 : 15,
                14,
              ),
              child: Column(
                children: [
                  Row(
                    children: [
                      Expanded(
                        child: primary(
                          action,
                          a.busy
                              ? null
                              : () => open(l, confirm: ready, verify: pending),
                          icon: glyph,
                        ),
                      ),
                      const SizedBox(width: 9),
                      round(
                        Icons.refresh,
                        '刷新本节课签到状态',
                        a.busy ? null : () => run(l, 'course'),
                        filled: true,
                      ),
                    ],
                  ),
                  const SizedBox(height: 11),
                  Semantics(
                    liveRegion: true,
                    child: line(
                      done
                          ? Icons.check_circle_outline
                          : pending
                          ? Icons.schedule
                          : ready
                          ? Icons.verified_user_outlined
                          : Icons.info_outline,
                      a.hint,
                    ),
                  ),
                ],
              ),
            ),
          ],
        ),
      );
    });
  }

  Widget weekBar() => Column(
    children: [
      Padding(
        padding: const EdgeInsets.fromLTRB(3, 0, 3, 11),
        child: Row(
          children: [
            Expanded(
              child: FittedBox(
                fit: BoxFit.scaleDown,
                alignment: Alignment.centerLeft,
                child: Text(
                  week.monday == null
                      ? '日期待确认'
                      : '${dateLabel(week.monday!)} — ${dateLabel(week.date(7)!)}',
                  style: p.text(16, bold: true),
                ),
              ),
            ),
            const SizedBox(width: 8),
            if (today != null)
              button(
                Padding(
                  padding: const EdgeInsets.symmetric(vertical: 10),
                  child: line(
                    Icons.event_available_outlined,
                    '回到今天',
                    size: 13,
                    bold: true,
                    color: accent,
                  ),
                ),
                () => setState(() => service.checkinDay = today),
              ),
          ],
        ),
      ),
      Container(
        padding: const EdgeInsets.all(6),
        decoration: p.box(18, raised: true),
        child: Row(
          children: [for (int i = 1; i <= 7; i++) Expanded(child: dateCell(i))],
        ),
      ),
    ],
  );

  Widget dateCell(int d) {
    final selected = d == day;
    final list = week.byDay[d]!;
    return Semantics(
      selected: selected,
      label: '${when(d)}，${list.length} 门课',
      child: Container(
        margin: const EdgeInsets.symmetric(horizontal: 1),
        decoration: p.box(13, fill: selected ? cta : p.sheet),
        child: button(
          Container(
            constraints: const BoxConstraints(minHeight: 67),
            padding: const EdgeInsets.symmetric(vertical: 4),
            child: Column(
              mainAxisAlignment: MainAxisAlignment.center,
              children: [
                Text(
                  d == today ? '今' : _weekdays[d - 1],
                  style: p.text(12, color: selected ? Colors.white : p.low),
                ),
                const SizedBox(height: 3),
                FittedBox(
                  fit: BoxFit.scaleDown,
                  child: Text(
                    week.date(d)?.day.toString() ?? '–',
                    style: p
                        .text(
                          18,
                          bold: true,
                          color: selected
                              ? Colors.white
                              : d == today
                              ? accent
                              : p.ink,
                        )
                        .copyWith(height: 1.25),
                  ),
                ),
                const SizedBox(height: 7),
                SizedBox(
                  height: 5,
                  child: FittedBox(
                    fit: BoxFit.scaleDown,
                    child: Row(
                      mainAxisSize: MainAxisSize.min,
                      children: [
                        for (final l in list)
                          Container(
                            width: 4,
                            height: 4,
                            margin: const EdgeInsets.symmetric(horizontal: 1.5),
                            decoration: BoxDecoration(
                              shape: BoxShape.circle,
                              color: selected
                                  ? Colors.white
                                  : p.tone(l.color).dot,
                            ),
                          ),
                      ],
                    ),
                  ),
                ),
              ],
            ),
          ),
          () => setState(() => service.checkinDay = d),
          label: '日期-$d',
        ),
      ),
    );
  }

  Widget tile(Lesson l, {bool reverse = false}) {
    final tone = p.tone(l.color);
    final icon = switch (l.color) {
      0 => Icons.grid_view_rounded,
      2 => Icons.account_tree_outlined,
      3 => Icons.science_outlined,
      4 =>
        l.title.contains('体育')
            ? Icons.sports_soccer_outlined
            : Icons.palette_outlined,
      _ => Icons.menu_book_outlined,
    };
    return Container(
      width: 42,
      height: 42,
      alignment: Alignment.center,
      decoration: p.box(13, fill: reverse ? p.sheet : tone.tile),
      child: l.color == 0 || l.color == 2
          ? CustomPaint(
              size: const Size.square(20),
              painter: _CourseSymbol(icon, tone.deep),
            )
          : Icon(icon, color: tone.deep, size: 20),
    );
  }

  Widget pill(Lesson l, _Attendance? a) {
    final label =
        a?.label ??
        (today == null
            ? '仅课表'
            : l.day == today
            ? '待确认'
            : l.day < today!
            ? '已上课'
            : '未到课时');
    final (color, fill, icon) = switch (label) {
      '已核实' => (ok, p.tone(1).tile, Icons.check_circle_outline),
      '可签到' || '现场签到' => (p.tone(2).deep, p.sheet, Icons.location_on_outlined),
      '待核实' || '提交中' || '核对中' => (warm, p.tone(3).tile, Icons.schedule),
      '查状态' => (accent, p.frost, null),
      _ => (p.low, p.slate, null),
    };
    return Container(
      decoration: p.box(8, fill: fill),
      padding: const EdgeInsets.symmetric(horizontal: 8, vertical: 4),
      child: icon == null
          ? Text(label, style: p.text(12, color: color, bold: true))
          : line(icon, label, color: color, bold: true, gap: 3),
    );
  }

  Widget course(Lesson l, bool last) {
    final a = status(l), tone = p.tone(l.color);
    final live = l == focus;
    final title = Text(
      l.title,
      style: p.text(weekly ? 16 : 15, bold: true).copyWith(height: 1.45),
    );
    final arrow = Icon(
      Icons.chevron_right,
      color: p.low.withValues(alpha: .8),
      size: 16,
    );
    final content = Column(
      mainAxisSize: MainAxisSize.min,
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        observe(
          a,
          () => large || narrow && l.title.length > 5
              ? Wrap(
                  spacing: 6,
                  runSpacing: 4,
                  crossAxisAlignment: WrapCrossAlignment.center,
                  children: [title, pill(l, a)],
                )
              : Row(
                  children: [
                    Expanded(child: title),
                    const SizedBox(width: 4),
                    Flexible(
                      fit: FlexFit.loose,
                      child: Align(
                        alignment: Alignment.centerRight,
                        child: pill(l, a),
                      ),
                    ),
                  ],
                ),
        ),
        const SizedBox(height: 6),
        if (weekly) ...[
          Text(
            [if (l.time != null) l.timeText, l.sections].join('   '),
            style: p.text(12, color: p.low),
          ),
          const SizedBox(height: 5),
          Wrap(
            spacing: 10,
            children: [
              for (final s in [
                l.room,
                l.teacher,
                l.extra,
                if (location(l).isEmpty) '教室待定',
              ])
                if (s.isNotEmpty) Text(s, style: p.text(12, color: p.low)),
            ],
          ),
        ] else
          Row(
            children: [
              Expanded(
                child: line(
                  Icons.location_on_outlined,
                  [
                    if (l.room.isNotEmpty)
                      l.room
                    else if (l.extra.isNotEmpty)
                      l.extra
                    else
                      '教室待定',
                    l.sections,
                  ].join(' · '),
                ),
              ),
              arrow,
            ],
          ),
      ],
    );
    final card = Container(
      constraints: BoxConstraints(minHeight: weekly ? 108 : 79),
      alignment: Alignment.centerLeft,
      padding: EdgeInsets.symmetric(
        horizontal: (narrow ? 10 : 14) - (live ? 1 : 0).toDouble(),
        vertical: live ? 12 : 13,
      ),
      decoration: p.box(
        16,
        fill: live ? tone.tile : p.sheet,
        border: live ? tone.dot : null,
        raised: !live,
      ),
      child: weekly
          ? Row(
              children: [
                tile(l, reverse: live),
                const SizedBox(width: 11),
                Expanded(child: content),
                const SizedBox(width: 11),
                arrow,
              ],
            )
          : content,
    );
    final clockWidth = narrow ? 42.0 : 47.0, space = narrow ? 6.0 : 9.0;
    final gap = last
        ? 6.0
        : weekly
        ? 11.0
        : 12.0;
    return KeyedSubtree(
      key: ValueKey('checkin-${l.day}-${l.start}-${l.order}'),
      child: button(
        weekly
            ? Padding(
                padding: EdgeInsets.only(bottom: gap),
                child: card,
              )
            : Stack(
                clipBehavior: Clip.none,
                children: [
                  if (!last)
                    Positioned(
                      top: 22,
                      bottom: -22,
                      left: clockWidth + space + 6,
                      width: 1,
                      child: ColoredBox(color: p.line),
                    ),
                  Padding(
                    padding: EdgeInsets.fromLTRB(1, 0, 1, gap),
                    child: Row(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        SizedBox(
                          width: clockWidth,
                          child: Padding(
                            padding: const EdgeInsets.only(top: 10),
                            child: Column(
                              crossAxisAlignment: CrossAxisAlignment.end,
                              children: [
                                FittedBox(
                                  fit: BoxFit.scaleDown,
                                  child: Text(
                                    l.time == null
                                        ? '第${l.start}节'
                                        : clockText(l.time!.from),
                                    style: p.text(14, bold: true),
                                  ),
                                ),
                                const SizedBox(height: 5),
                                FittedBox(
                                  fit: BoxFit.scaleDown,
                                  child: Text(
                                    l.time == null
                                        ? (l.end == l.start ? '' : '至${l.end}节')
                                        : clockText(l.time!.to),
                                    style: p.text(12, color: p.low),
                                  ),
                                ),
                              ],
                            ),
                          ),
                        ),
                        SizedBox(width: space),
                        Container(
                          width: 12,
                          height: 12,
                          margin: const EdgeInsets.only(top: 16),
                          padding: const EdgeInsets.all(2),
                          decoration: BoxDecoration(
                            shape: BoxShape.circle,
                            color: sky,
                            border: Border.all(color: tone.dot),
                          ),
                          child: DecoratedBox(
                            decoration: BoxDecoration(
                              color: tone.dot,
                              shape: BoxShape.circle,
                            ),
                          ),
                        ),
                        SizedBox(width: space),
                        Expanded(child: card),
                      ],
                    ),
                  ),
                ],
              ),
        () => open(l),
        radius: 16,
      ),
    );
  }

  Widget note(String text, {IconData icon = Icons.info_outline}) => Container(
    padding: const EdgeInsets.all(13),
    decoration: p.box(14, fill: p.slate),
    alignment: Alignment.centerLeft,
    child: line(icon, text, size: 13, gap: 8),
  );
  Widget fact(String label, String value, {Color? color}) => Container(
    padding: const EdgeInsets.symmetric(vertical: 13),
    decoration: BoxDecoration(
      border: Border(bottom: BorderSide(color: p.line)),
    ),
    child: Row(
      children: [
        Expanded(
          flex: 4,
          child: Text(label, style: p.text(13, color: p.low)),
        ),
        const SizedBox(width: 10),
        Expanded(
          flex: 6,
          child: Text(
            _txt(value),
            textAlign: TextAlign.end,
            style: p.text(14, bold: true, color: color),
          ),
        ),
      ],
    ),
  );
  Widget nameBox(Lesson l) {
    final tone = p.tone(l.color);
    return Container(
      padding: const EdgeInsets.all(13),
      decoration: p.box(15, fill: tone.tile),
      child: Row(
        children: [
          tile(l, reverse: true),
          const SizedBox(width: 12),
          Expanded(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(l.title, style: p.text(17, color: tone.deep, bold: true)),
                const SizedBox(height: 4),
                Wrap(
                  spacing: 10,
                  children: [
                    for (final s in [when(l.day), l.sections])
                      Text(s, style: p.text(12, color: tone.deep)),
                  ],
                ),
              ],
            ),
          ),
        ],
      ),
    );
  }

  Future<void> open(
    Lesson? l, {
    bool confirm = false,
    bool verify = false,
  }) async {
    if (!active || sheet?.isActive == true) return;
    final a = l == null ? null : status(l);
    if (l != null && a != null && !confirm) {
      if (verify) {
        run(l, 'verify');
      } else if (!a.pending && !a.verified && (a.state.isEmpty || l != focus)) {
        run(l, 'course');
      }
    }
    await showModalBottomSheet<void>(
      context: context,
      useRootNavigator: true,
      barrierColor: const Color(0x66132747),
      useSafeArea: true,
      isScrollControlled: true,
      backgroundColor: p.sheet,
      clipBehavior: Clip.antiAlias,
      shape: const RoundedRectangleBorder(
        borderRadius: BorderRadius.vertical(top: Radius.circular(25)),
      ),
      builder: (c) {
        sheet = ModalRoute.of(c);
        void close() => Navigator.of(c).pop();
        return StatefulBuilder(
          builder: (ctx, update) {
            if (!mounted) return const SizedBox.shrink();
            final title = l == null
                ? '签到方式与考勤说明'
                : confirm
                ? '确认定位签到？'
                : l.day == today
                ? '签到详情'
                : '课程信息';
            return SafeArea(
              top: false,
              child: SingleChildScrollView(
                padding: EdgeInsets.fromLTRB(
                  narrow ? 13 : 20,
                  18,
                  narrow ? 13 : 20,
                  24,
                ),
                child: Column(
                  mainAxisSize: MainAxisSize.min,
                  crossAxisAlignment: CrossAxisAlignment.stretch,
                  children: [
                    Row(
                      children: [
                        Expanded(
                          child: Text(title, style: p.text(19, bold: true)),
                        ),
                        round(Icons.close, '关闭', close),
                      ],
                    ),
                    const SizedBox(height: 13),
                    if (l == null) ...[
                      fact('当前位置签到', '本人确认后提交'),
                      fact('二维码 / 手势', '按老师要求现场完成'),
                      const SizedBox(height: 12),
                      note(
                        '“已受理”表示学校收到了请求。考勤记录显示“正常”后，页面才会标记为已核实。',
                        icon: Icons.schedule,
                      ),
                      Padding(
                        padding: const EdgeInsets.symmetric(vertical: 18),
                        child: Text(
                          '核对只读取当天这门课的考勤，不会重新提交。未发起或未查询都不表示缺勤。',
                          style: p.text(13, color: p.low),
                        ),
                      ),
                      primary('知道了', close),
                    ] else if (confirm && a != null) ...[
                      nameBox(l),
                      fact('教室', l.room),
                      fact('上课时间', l.timeText),
                      const SizedBox(height: 12),
                      note(
                        '签到将使用手机本次的实际位置，并回查考勤记录。',
                        icon: Icons.verified_user_outlined,
                      ),
                      Padding(
                        padding: const EdgeInsets.symmetric(vertical: 18),
                        child: Text(
                          '请确认本人已到场，课程和节次无误后再提交。',
                          style: p.text(13, color: p.low),
                        ),
                      ),
                      Row(
                        children: [
                          SizedBox(
                            width: 84,
                            child: primary('取消', close, secondary: true),
                          ),
                          const SizedBox(width: 9),
                          Expanded(
                            child: primary('确认签到', () {
                              if (!active ||
                                  !a.canSubmit ||
                                  week.today(clock()) != l.day) {
                                close();
                                if (active) service.again();
                                return;
                              }
                              update(() => confirm = false);
                              run(l, 'checkin');
                            }),
                          ),
                        ],
                      ),
                    ] else ...[
                      nameBox(l),
                      fact('上课时间', l.timeText),
                      fact('教室', l.room),
                      fact('授课教师', l.teacher),
                      if (l.extra.isNotEmpty) fact('课表备注', l.extra),
                      if (a == null) ...[
                        const SizedBox(height: 12),
                        note(
                          l.day == today
                              ? '课程标识或周次缺失、重复，暂时无法核对。'
                              : '仅可核对当天课程的考勤。此处显示本周课表。',
                          icon: Icons.calendar_month_outlined,
                        ),
                        if (weekly && today != null) ...[
                          const SizedBox(height: 14),
                          primary('查看今日课程', () {
                            close();
                            if (mounted) switchView();
                          }),
                        ],
                      ] else
                        observe(a, () {
                          final color = a.verified
                              ? ok
                              : a.pending
                              ? warm
                              : p.ink;
                          final message = a.error.isNotEmpty || a.busy
                              ? a.hint
                              : a.verified
                              ? '已核实本节课考勤正常。'
                              : a.onsite
                              ? '请按老师现场要求，在喜鹊儿官方客户端完成${a.method}。完成后可在这里核对。'
                              : a.hint;
                          return Column(
                            crossAxisAlignment: CrossAxisAlignment.stretch,
                            children: [
                              fact(
                                '签到状态',
                                a.verified
                                    ? '已签到'
                                    : a.accepted
                                    ? '已受理'
                                    : a.uncertain
                                    ? '待核实'
                                    : _txt(a.state, a.busy ? '查询中' : '未查询'),
                                color: color,
                              ),
                              fact('签到方式', a.method),
                              fact(
                                '考勤记录',
                                _txt(
                                  a.record,
                                  a.pending
                                      ? '暂未查到记录'
                                      : a.state.isEmpty
                                      ? '未查询'
                                      : '暂无记录',
                                ),
                                color: color,
                              ),
                              const SizedBox(height: 12),
                              Semantics(
                                liveRegion: true,
                                child: note(
                                  message,
                                  icon: a.verified
                                      ? Icons.check_circle_outline
                                      : a.pending
                                      ? Icons.schedule
                                      : Icons.info_outline,
                                ),
                              ),
                              if (a.feedback.isNotEmpty &&
                                  a.feedback != '考勤已落库' &&
                                  !a.busy &&
                                  a.feedback != message)
                                Padding(
                                  padding: const EdgeInsets.only(top: 10),
                                  child: Text(
                                    a.feedback,
                                    style: p.text(12, color: p.low),
                                  ),
                                ),
                              if (a.canSubmit) ...[
                                const SizedBox(height: 14),
                                primary(
                                  '使用当前位置签到',
                                  () => update(() => confirm = true),
                                  icon: Icons.my_location_outlined,
                                ),
                              ],
                              const SizedBox(height: 10),
                              Wrap(
                                alignment: WrapAlignment.spaceBetween,
                                spacing: 8,
                                children: [
                                  for (final (op, icon, text) in [
                                    ('course', Icons.refresh, '刷新状态'),
                                    (
                                      'verify',
                                      Icons.assignment_turned_in_outlined,
                                      '核对考勤记录',
                                    ),
                                  ])
                                    button(
                                      Padding(
                                        padding: const EdgeInsets.symmetric(
                                          horizontal: 4,
                                          vertical: 12,
                                        ),
                                        child: line(
                                          icon,
                                          text,
                                          size: 13,
                                          color: a.busy ? p.low : accent,
                                        ),
                                      ),
                                      a.busy ? null : () => run(l, op),
                                    ),
                                ],
                              ),
                            ],
                          );
                        }),
                    ],
                  ],
                ),
              ),
            );
          },
        );
      },
    );
    if (sheet?.isActive != true) sheet = null;
  }
}

class _AttendancePlanet extends CustomPainter {
  const _AttendancePlanet(this.done);
  final bool done;
  @override
  void paint(Canvas canvas, Size size) {
    canvas.translate(size.width / 2, size.height / 2);
    final scale = size.width / 172;
    canvas.scale(scale);
    final pen = Paint()..color = const Color(0xadffffff);
    for (final point in const [
      Offset(46, -44),
      Offset(-34, -39),
      Offset(-80, 0),
      Offset(52, 44),
      Offset(-45, 61),
    ]) {
      canvas.drawCircle(point, 1.25, pen);
    }
    canvas.save();
    canvas.rotate(-.436);
    final line = Paint()
      ..color = const Color(0x48d7e7ff)
      ..style = PaintingStyle.stroke
      ..strokeWidth = 1;
    canvas.drawOval(
      Rect.fromCenter(center: Offset.zero, width: 162, height: 94),
      line,
    );
    canvas.restore();
    final disk = Rect.fromCircle(center: Offset.zero, radius: 39);
    canvas.drawCircle(
      Offset.zero,
      43,
      Paint()
        ..color = done ? const Color(0x8090ead7) : const Color(0x9c80acff)
        ..maskFilter = const MaskFilter.blur(BlurStyle.normal, 17),
    );
    canvas.drawCircle(
      Offset.zero,
      39,
      Paint()
        ..shader = RadialGradient(
          center: const Alignment(-.31, -.76),
          radius: .96,
          colors: done
              ? const [
                  Color(0xffecfff8),
                  Color(0xff8cdecb),
                  Color(0xff217f81),
                  Color(0xffbcf7eb),
                ]
              : const [
                  Color(0xfff9fcff),
                  Color(0xffbbdbff),
                  Color(0xff7aa8ff),
                  Color(0xff3c67bf),
                  Color(0xffb5e4ff),
                ],
          stops: done ? const [0, .35, .78, 1] : const [0, .28, .5, .84, 1],
        ).createShader(disk),
    );
    canvas.drawCircle(Offset.zero, 38.6, line..color = const Color(0x8cffffff));
    canvas.drawCircle(
      const Offset(-57, 16),
      4,
      Paint()..color = const Color(0xffffe1ad),
    );
    canvas.rotate(-.436);
    canvas.drawArc(
      Rect.fromCenter(center: Offset.zero, width: 138, height: 39),
      -.45,
      math.pi + .9,
      false,
      line..color = const Color(0xaddaebff),
    );
  }

  @override
  bool shouldRepaint(_AttendancePlanet old) => done != old.done;
}
