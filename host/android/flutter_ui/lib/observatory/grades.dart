part of 'observatory.dart';

const _gradesRoute = 'xiqueer/grades';

class _Grades extends StatefulWidget {
  const _Grades(this.service, this.data, {super.key});
  final _ServiceState service;
  final GradeMap data;
  @override
  State<_Grades> createState() => _GradesState();
}

class _GradesState extends State<_Grades> {
  _ServiceState get service => widget.service;
  _ShellState get host => service.h;
  bool get hidden => host.gradesHidden;
  late final GradeReport initial = GradeReport(widget.data);
  late GradeReport selected = initial;
  late String? referenceId = initial.previousId;
  final cache = <String, GradeReport>{};
  GradeReport? get reference => cache[referenceId];
  GradeOrder sort = GradeOrder.original;
  bool comparing = false;
  int? request;
  String? problem;
  String? failedTerm;
  bool failedReference = false;
  ModalRoute<dynamic>? sheetRoute;
  late _StudyColors p;
  bool get narrow => MediaQuery.sizeOf(context).width <= 360;
  bool get large => MediaQuery.textScalerOf(context).scale(14) > 17;
  bool get busy => request != null;
  String protect(String val) => hidden ? '•••' : val;
  String metric(double? n) => protect(n?.toStringAsFixed(2) ?? '—');

  @override
  void initState() {
    super.initState();
    cache[initial.id] = initial;
  }

  void cancel() {
    if (request case final id?) unawaited(_cancelRead(id));
    request = null;
  }

  @override
  void dispose() {
    cancel();
    // A root sheet must not survive a session change, catalog reload or sign-out.
    final route = sheetRoute;
    if (route != null) {
      WidgetsBinding.instance.addPostFrameCallback((_) {
        if (route.isActive) route.navigator?.removeRoute(route);
      });
    }
    super.dispose();
  }

  void clearError() {
    problem = null;
    failedTerm = null;
  }

  void assign(GradeReport report, bool ref) {
    cache[report.id] = report;
    if (ref) {
      referenceId = report.id;
    } else {
      if (referenceId == report.id) referenceId = selected.id;
      selected = report;
    }
  }

  Future<bool> load(String id, {bool ref = false, bool fresh = false}) async {
    if (!mounted || !service.current) return false;
    cancel();
    if (!fresh && cache.containsKey(id)) {
      setState(() {
        clearError();
        assign(cache[id]!, ref);
      });
      return true;
    }
    final owner = host.ownerFor('xiqueer'),
        epoch = host.revision,
        seq = ++_readSerial;
    bool valid() =>
        mounted &&
        request == seq &&
        service.current &&
        host.revision == epoch &&
        owner == host.ownerFor('xiqueer') &&
        host.enabled('xiqueer') &&
        host.logged('xiqueer');
    setState(() {
      clearError();
      request = seq;
    });
    try {
      final data = await _fetch(
        _gradesRoute,
        request: seq,
        owner: owner,
        selection: id,
        fresh: fresh,
      );
      if (!valid()) return false;
      if (data['loggedIn'] == false) {
        host.refreshPage();
        return false;
      }
      final error = _str(data['gradeError']);
      if (error.isNotEmpty) {
        throw PlatformException(code: 'grade_request', message: error);
      }
      final report = GradeReport(data);
      // The backend may default to its current term if the requested ID vanished.
      if (report.id != id) throw const FormatException('semester changed');
      setState(() => assign(report, ref));
      return true;
    } on Exception catch (e) {
      if (valid()) {
        setState(() {
          failedTerm = id;
          failedReference = ref;
          problem = e is PlatformException && _str(e.message).isNotEmpty
              ? _str(e.message)
              : e is FormatException
              ? '学期列表已变化，请重新进入成绩页。'
              : '未能读取${initial.terms[id] ?? "该学期"}的成绩。';
        });
      }
      return false;
    } finally {
      if (mounted && request == seq) setState(() => request = null);
    }
  }

  Future<void> refresh() async {
    if (busy) return;
    if (selected.id.isEmpty) {
      service.again();
      return;
    }
    if (await load(selected.id, fresh: true) &&
        mounted &&
        comparing &&
        referenceId != null) {
      await load(referenceId!, ref: true, fresh: true);
    }
  }

  void switchMode() {
    if (!comparing && referenceId == null) {
      host.message('教务仅返回一个学期，暂时无法对比');
      return;
    }
    setState(() {
      cancel();
      clearError();
      comparing = !comparing;
    });
    if (comparing && reference == null) {
      unawaited(load(referenceId!, ref: true));
    }
  }

  void swap() {
    final other = reference;
    if (other == null || busy) return;
    setState(() {
      clearError();
      referenceId = selected.id;
      selected = other;
    });
  }

  void mask() => setState(() => host.gradesHidden = !hidden);

  Widget button(
    Widget child,
    VoidCallback? tap, {
    String? label,
    double radius = 13,
  }) => _press(context, child, tap, label: label, radius: radius);

  Widget round(
    IconData icon,
    String label,
    VoidCallback tap, {
    bool clear = false,
  }) => Container(
    width: 42,
    height: 42,
    decoration: clear ? null : p.box(15, border: p.line),
    child: button(
      Icon(icon, size: 19, color: clear ? Colors.white : p.ink),
      tap,
      label: label,
      radius: 15,
    ),
  );

  Widget eye({bool clear = false}) => round(
    hidden ? Icons.visibility_off_outlined : Icons.visibility_outlined,
    hidden ? '显示成绩' : '隐藏成绩',
    mask,
    clear: clear,
  );

  @override
  Widget build(BuildContext c) {
    p = _StudyColors(_palette(c).dark);
    final inset = math.max(
      narrow ? 8.0 : 14.0,
      (MediaQuery.sizeOf(c).width - 540) / 2,
    );
    final bottom =
        MediaQuery.paddingOf(c).bottom +
        20 +
        (host.dockVisible ? _dockHeight(c, tabs: host.dock.length) : 0) +
        (host.waterInProgress ? _waterPillHeight(c) + _waterPillGap : 0);
    final items = selected.ordered(hidden ? GradeOrder.original : sort);
    return ColoredBox(
      color: p.sky,
      child: RefreshIndicator(
        onRefresh: refresh,
        child: TweenAnimationBuilder<double>(
          key: ValueKey((selected.id, comparing, sort, referenceId)),
          tween: Tween(begin: host.still ? 1.0 : 0.0, end: 1.0),
          duration: Duration(milliseconds: host.still ? 0 : 210),
          curve: Curves.easeOut,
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
                    SliverToBoxAdapter(
                      child: Column(
                        crossAxisAlignment: CrossAxisAlignment.stretch,
                        children: [
                          header(),
                          if (comparing) compare() else hero(),
                          if (busy)
                            Padding(
                              padding: const EdgeInsets.only(top: 8),
                              child: LinearProgressIndicator(
                                minHeight: 2,
                                value: host.still ? .5 : null,
                                semanticsLabel: '读取成绩',
                              ),
                            ),
                          if (problem != null)
                            Row(
                              children: [
                                Expanded(
                                  child: Text(
                                    problem!,
                                    style: p.text(
                                      13,
                                      color: _palette(c).danger,
                                    ),
                                  ),
                                ),
                                TextButton(
                                  onPressed: () => load(
                                    failedTerm!,
                                    ref: failedReference,
                                    fresh: true,
                                  ),
                                  child: const Text('重试'),
                                ),
                              ],
                            ),
                          subhead(),
                          if (comparing && items.isNotEmpty) columnLabels(),
                        ],
                      ),
                    ),
                    if (items.isEmpty)
                      SliverToBoxAdapter(child: _empty(c, '该学期暂无成绩'))
                    else
                      SliverList.builder(
                        itemCount: items.length,
                        itemBuilder: (c, i) {
                          final first = i == 0 && !comparing,
                              last = i == items.length - 1;
                          const edge = Radius.circular(20);
                          return Container(
                            key: ValueKey(
                              'grade-${selected.id}-${items[i].index}',
                            ),
                            decoration: BoxDecoration(
                              color: p.sheet,
                              borderRadius: BorderRadius.vertical(
                                top: first ? edge : Radius.zero,
                                bottom: last ? edge : Radius.zero,
                              ),
                            ),
                            child: Column(
                              crossAxisAlignment: CrossAxisAlignment.stretch,
                              children: [
                                if (!first)
                                  Divider(
                                    height: 1,
                                    thickness: 1,
                                    indent: comparing
                                        ? 0
                                        : narrow
                                        ? 49
                                        : 61,
                                    endIndent: comparing ? 0 : 15,
                                    color: p.line,
                                  ),
                                button(
                                  comparing
                                      ? tableLine(items[i])
                                      : subject(items[i]),
                                  () => detail(items[i]),
                                ),
                              ],
                            ),
                          );
                        },
                      ),
                    SliverToBoxAdapter(
                      child: Center(
                        child: button(
                          Padding(
                            padding: const EdgeInsets.symmetric(vertical: 13),
                            child: Row(
                              mainAxisSize: MainAxisSize.min,
                              children: [
                                Icon(
                                  Icons.info_outline_rounded,
                                  size: 14,
                                  color: p.low,
                                ),
                                const SizedBox(width: 5),
                                Flexible(
                                  child: Text(
                                    hidden
                                        ? '查看统计说明'
                                        : '${selected.scored.length} 门计入均分 · 统计说明',
                                    style: p.text(12, color: p.low),
                                  ),
                                ),
                                Icon(
                                  Icons.chevron_right_rounded,
                                  size: 16,
                                  color: p.low,
                                ),
                              ],
                            ),
                          ),
                          rules,
                          label: '统计说明',
                        ),
                      ),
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
    final compact = MediaQuery.sizeOf(context).width <= 330 || large;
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
                      Icon(Icons.chevron_left_rounded, color: p.blue, size: 14),
                      Flexible(
                        child: Text(
                          large && narrow
                              ? '喜鹊儿'
                              : '喜鹊儿  /  ${comparing ? "学期对比" : "成绩查询"}',
                          style: p.text(
                            compact ? 11 : 12,
                            color: p.blue,
                            bold: true,
                          ),
                        ),
                      ),
                    ],
                  ),
                  Semantics(
                    header: true,
                    child: FittedBox(
                      fit: BoxFit.scaleDown,
                      child: Text(
                        '学业成绩',
                        style: _serif(
                          context,
                          compact
                              ? 21
                              : narrow
                              ? 23
                              : 25,
                          color: p.ink,
                        ).copyWith(height: 1.36, fontWeight: FontWeight.w700),
                      ),
                    ),
                  ),
                ],
              ),
              comparing ? switchMode : host.back,
              label: comparing ? '返回总览' : '返回',
            ),
          ),
          const SizedBox(width: 6),
          Container(
            decoration: p.box(13, fill: p.frost),
            child: button(
              Padding(
                padding: EdgeInsets.symmetric(
                  vertical: 10,
                  horizontal: compact ? 7 : 11,
                ),
                child: Row(
                  mainAxisSize: MainAxisSize.min,
                  children: [
                    if (!compact) ...[
                      Icon(
                        comparing
                            ? Icons.format_list_bulleted_rounded
                            : Icons.view_column_outlined,
                        size: 17,
                        color: p.blue,
                      ),
                      const SizedBox(width: 5),
                    ],
                    Text(
                      comparing ? '总览' : '对比',
                      style: p.text(13, bold: true, color: p.blue),
                    ),
                  ],
                ),
              ),
              switchMode,
            ),
          ),
          if (comparing) ...[SizedBox(width: narrow ? 6 : 9), eye()],
          SizedBox(width: narrow ? 6 : 9),
          round(
            p.dark ? Icons.light_mode_outlined : Icons.dark_mode_outlined,
            '切换深浅主题',
            host.changeTheme,
          ),
        ],
      ),
    );
  }

  Widget hero() {
    Widget number(String label, String value, {bool count = false}) => Expanded(
      child: Column(
        children: [
          Text(
            label,
            textAlign: TextAlign.center,
            style: p.text(12, color: const Color(0xffdceaff)),
          ),
          FittedBox(
            fit: BoxFit.scaleDown,
            child: Text.rich(
              TextSpan(
                text: value,
                children: [
                  if (count)
                    TextSpan(
                      text: ' 门',
                      style: p.text(12, color: Colors.white),
                    ),
                ],
              ),
              style: p.text(19, bold: true, color: Colors.white),
            ),
          ),
        ],
      ),
    );
    Widget divider() => Container(width: 1, height: 35, color: Colors.white24);
    return Container(
      clipBehavior: Clip.antiAlias,
      decoration: BoxDecoration(
        borderRadius: BorderRadius.circular(20),
        gradient: LinearGradient(
          begin: const Alignment(-1, -.65),
          end: const Alignment(1, .65),
          colors: [
            p.pick(0xff192f68, 0xff142651),
            const Color(0xff294990),
            p.pick(0xff426ec9, 0xff3356a2),
          ],
          stops: const [0, .58, 1],
        ),
        boxShadow: const [
          BoxShadow(
            color: Color(0x23123474),
            blurRadius: 15,
            offset: Offset(0, 6),
          ),
        ],
      ),
      child: Stack(
        children: [
          Positioned(
            top: 19,
            right: narrow ? 13 : 21,
            width: narrow ? 112 : 132,
            height: 108,
            child: IgnorePointer(
              child: CustomPaint(painter: _StudyPlanet(narrow)),
            ),
          ),
          Padding(
            padding: EdgeInsets.fromLTRB(
              narrow ? 13 : 17,
              7,
              narrow ? 13 : 17,
              14,
            ),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                Row(
                  children: [
                    Expanded(
                      child: Align(
                        alignment: Alignment.centerLeft,
                        child: button(
                          Padding(
                            padding: const EdgeInsets.symmetric(vertical: 6),
                            child: Row(
                              mainAxisSize: MainAxisSize.min,
                              children: [
                                Flexible(
                                  child: Text(
                                    selected.label,
                                    style: p.text(
                                      13,
                                      bold: true,
                                      color: Colors.white,
                                    ),
                                  ),
                                ),
                                if (initial.terms.length > 1) ...[
                                  const SizedBox(width: 4),
                                  const Icon(
                                    Icons.expand_more_rounded,
                                    size: 17,
                                    color: Colors.white,
                                  ),
                                ],
                              ],
                            ),
                          ),
                          initial.terms.length > 1 ? () => terms(false) : null,
                        ),
                      ),
                    ),
                    eye(clear: true),
                  ],
                ),
                Padding(
                  padding: EdgeInsets.only(
                    bottom: 10,
                    right: narrow ? 85 : 132,
                  ),
                  child: Align(
                    alignment: Alignment.centerLeft,
                    child: button(
                      FittedBox(
                        fit: BoxFit.scaleDown,
                        child: Row(
                          mainAxisSize: MainAxisSize.min,
                          children: [
                            Text(
                              metric(selected.gpa),
                              style: p
                                  .text(44, bold: true, color: Colors.white)
                                  .copyWith(height: 1.12, letterSpacing: -1.6),
                            ),
                            const SizedBox(width: 12),
                            Column(
                              crossAxisAlignment: CrossAxisAlignment.start,
                              children: [
                                Text(
                                  'GPA',
                                  style: p
                                      .text(12, bold: true, color: Colors.white)
                                      .copyWith(letterSpacing: 1),
                                ),
                                Text(
                                  '平均绩点',
                                  style: p.text(
                                    12,
                                    color: const Color(0xffdae7ff),
                                  ),
                                ),
                              ],
                            ),
                          ],
                        ),
                      ),
                      rules,
                    ),
                  ),
                ),
                const Divider(height: 1, color: Colors.white24),
                const SizedBox(height: 10),
                Row(
                  children: [
                    number('加权均分', metric(selected.mean)),
                    divider(),
                    number('已获学分', protect(gradeNumber(selected.earned))),
                    divider(),
                    number('课程总数', '${selected.items.length}', count: true),
                  ],
                ),
              ],
            ),
          ),
        ],
      ),
    );
  }

  Widget compare() {
    final other = reference;
    Widget picker(bool ref) {
      final id = ref ? referenceId! : selected.id;
      final fg = ref ? p.low : p.blue;
      return Expanded(
        child: Container(
          decoration: p.box(13, fill: ref ? p.slate : p.frost),
          child: button(
            Padding(
              padding: EdgeInsets.symmetric(
                horizontal: narrow ? 8 : 12,
                vertical: 11,
              ),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Text(ref ? '参照学期' : '所选学期', style: p.text(11, color: fg)),
                  const SizedBox(height: 4),
                  Row(
                    children: [
                      Flexible(
                        child: FittedBox(
                          fit: BoxFit.scaleDown,
                          alignment: Alignment.centerLeft,
                          child: Text(
                            GradeReport.shortLabel(initial.terms[id] ?? id),
                            style: p.text(
                              narrow ? 13 : 15,
                              color: fg,
                              bold: true,
                            ),
                          ),
                        ),
                      ),
                      Icon(Icons.expand_more_rounded, size: 16, color: fg),
                    ],
                  ),
                ],
              ),
            ),
            () => terms(ref),
          ),
        ),
      );
    }

    Widget line(
      String title,
      String left,
      String right,
      String diff, {
      bool labels = false,
      Color? tint,
    }) {
      Widget cell(
        String value,
        int flex, {
        bool start = false,
        Color? color,
        bool bold = false,
      }) => Expanded(
        flex: flex,
        child: Padding(
          padding: const EdgeInsets.symmetric(horizontal: 2),
          child: FittedBox(
            fit: BoxFit.scaleDown,
            alignment: start ? Alignment.centerLeft : Alignment.centerRight,
            child: Text(
              value,
              style: p.text(
                labels
                    ? 11
                    : start
                    ? 13
                    : 14,
                color: labels ? p.low : color,
                bold: bold,
              ),
            ),
          ),
        ),
      );
      return ConstrainedBox(
        constraints: BoxConstraints(minHeight: labels ? 32 : 35),
        child: Row(
          children: [
            cell(title, 12, start: true),
            cell(left, 9, color: p.blue, bold: !labels),
            cell(right, 9),
            cell(diff, 9, color: tint, bold: !labels),
          ],
        ),
      );
    }

    Widget stat(String title, double? x, double? y, {bool credit = false}) {
      final n =
          credit &&
              [x, y].every(
                (v) => v == null || double.parse(v.toStringAsFixed(1)) == v,
              )
          ? 1
          : 2;
      final diff = x == null || y == null
          ? null
          : double.parse((x - y).toStringAsFixed(n));
      String number(double? v) => credit ? protect(gradeNumber(v)) : metric(v);
      return line(
        title,
        number(x),
        number(y),
        protect(
          diff == null
              ? '—'
              : '${diff > 0 ? "+" : ""}${diff.toStringAsFixed(n)}',
        ),
        tint: hidden || diff == null || diff == 0
            ? p.ink
            : diff > 0
            ? p.pick(0xff1a7468, 0xff86e2cd)
            : p.pick(0xff9a5228, 0xffffc596),
      );
    }

    return Container(
      decoration: p.box(20, raised: true),
      padding: EdgeInsets.fromLTRB(narrow ? 9 : 14, 12, narrow ? 9 : 14, 10),
      child: Column(
        children: [
          Row(
            children: [
              picker(false),
              SizedBox(
                width: 42,
                child: IconButton(
                  onPressed: other == null || busy ? null : swap,
                  tooltip: '交换学期',
                  icon: const Icon(Icons.swap_horiz_rounded, size: 20),
                  color: p.blue,
                ),
              ),
              picker(true),
            ],
          ),
          const SizedBox(height: 5),
          line('学期指标', '所选', '参照', '差值', labels: true),
          for (final row in [
            stat('平均绩点', selected.gpa, other?.gpa),
            stat('加权均分', selected.mean, other?.mean),
            stat('已获学分', selected.earned, other?.earned, credit: true),
          ]) ...[Divider(height: 1, color: p.line), row],
        ],
      ),
    );
  }

  Widget subhead() => Padding(
    padding: const EdgeInsets.fromLTRB(3, 12, 3, 6),
    child: ConstrainedBox(
      constraints: const BoxConstraints(minHeight: 40),
      child: Row(
        children: [
          Expanded(
            child: Text(
              comparing && !large
                  ? '${GradeReport.shortLabel(selected.label)} · 课程明细'
                  : '课程明细',
              style: p.text(17, bold: true),
            ),
          ),
          const SizedBox(width: 4),
          if (comparing)
            Text('${selected.items.length} 门', style: p.text(12, color: p.low))
          else
            button(
              Padding(
                padding: const EdgeInsets.symmetric(vertical: 10),
                child: Row(
                  mainAxisSize: MainAxisSize.min,
                  children: [
                    Icon(
                      Icons.swap_vert_rounded,
                      size: 17,
                      color: hidden ? p.low : p.blue,
                    ),
                    const SizedBox(width: 4),
                    Text(
                      hidden ? '默认顺序' : sort.label,
                      style: p.text(
                        12,
                        bold: true,
                        color: hidden ? p.low : p.blue,
                      ),
                    ),
                    Icon(
                      Icons.keyboard_arrow_down_rounded,
                      color: hidden ? p.low : p.blue,
                      size: 16,
                    ),
                  ],
                ),
              ),
              hidden ? null : sortPicker,
              label: '课程排序',
            ),
        ],
      ),
    ),
  );

  (int, IconData) appearance(String name) {
    if (RegExp('实验').hasMatch(name)) return (3, Icons.science_outlined);
    if (RegExp('物理|化学').hasMatch(name)) return (3, Icons.blur_circular_rounded);
    if (RegExp('数据|算法').hasMatch(name)) return (2, Icons.account_tree_outlined);
    if (name.contains('离散')) return (2, Icons.category_outlined);
    if (name.contains('代数')) return (0, Icons.grid_view_rounded);
    if (RegExp('数学|微积分').hasMatch(name)) return (0, Icons.functions_rounded);
    if (RegExp('语言|英语|外语').hasMatch(name)) return (1, Icons.translate_rounded);
    if (RegExp('程序|代码').hasMatch(name)) return (1, Icons.code_rounded);
    if (name.contains('体育')) return (4, Icons.monitor_heart_outlined);
    if (RegExp('艺术|美术').hasMatch(name)) return (4, Icons.palette_outlined);
    if (name.contains('计算机')) return (2, Icons.memory_rounded);
    if (name.contains('劳动')) return (1, Icons.eco_outlined);
    if (name.contains('心理')) return (4, Icons.favorite_outline);
    if (name.contains('制图')) return (0, Icons.architecture_rounded);
    return (
      name.runes.fold<int>(0, (a, b) => (a * 31 + b) % 997) % 5,
      Icons.menu_book_rounded,
    );
  }

  Widget glyph(GradeItem item, {bool plain = false}) {
    final (id, icon) = appearance(item.title);
    final tone = p.tone(id);
    return Container(
      width: narrow ? 33 : 38,
      height: narrow ? 33 : 38,
      decoration: p.box(12, fill: plain ? p.sheet : tone.tile),
      child: Center(
        child:
            icon == Icons.blur_circular_rounded ||
                icon == Icons.account_tree_outlined ||
                icon == Icons.grid_view_rounded
            ? CustomPaint(
                size: const Size.square(20),
                painter: _CourseSymbol(icon, tone.deep),
              )
            : Icon(icon, size: 20, color: tone.deep),
      ),
    );
  }

  String credit(GradeItem item) => gradeNumber(item.credit);
  String point(GradeItem item) => protect(gradeNumber(item.point));
  Widget result(GradeItem item, double size, {Color? color}) => Text(
    protect(item.score),
    textAlign: TextAlign.end,
    style: p.text(
      hidden
          ? 16
          : item.numeric == null
          ? 15
          : size,
      bold: true,
      color: color,
    ),
  );
  Widget subject(GradeItem item) => Padding(
    padding: EdgeInsets.symmetric(horizontal: narrow ? 9 : 13, vertical: 11),
    child: Row(
      children: [
        glyph(item),
        SizedBox(width: narrow ? 7 : 10),
        Expanded(
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Text(item.title, style: p.text(narrow ? 14 : 15, bold: true)),
              const SizedBox(height: 3),
              Text(
                '${credit(item)} 学分  ·  绩点 ${point(item)}',
                style: p.text(narrow ? 11 : 12, color: p.low),
              ),
            ],
          ),
        ),
        const SizedBox(width: 5),
        ConstrainedBox(
          constraints: BoxConstraints(maxWidth: narrow ? 65 : 88),
          child: result(item, 21),
        ),
        const SizedBox(width: 6),
        Icon(
          Icons.chevron_right_rounded,
          color: p.low.withValues(alpha: .75),
          size: 15,
        ),
      ],
    ),
  );

  Widget columns(Widget name, Widget credit, Widget gp, Widget score) =>
      Padding(
        padding: EdgeInsets.symmetric(horizontal: narrow ? 9 : 14),
        child: Row(
          children: [
            Expanded(flex: narrow ? 43 : 48, child: name),
            for (final (flex, value) in [
              (narrow ? 17 : 14, credit),
              (18, gp),
              (20, score),
            ])
              Expanded(
                flex: flex,
                child: Align(alignment: Alignment.centerRight, child: value),
              ),
          ],
        ),
      );
  Widget columnLabels() {
    Widget label(String text, GradeOrder desc, GradeOrder asc) {
      final marked = !hidden && (sort == desc || sort == asc);
      final color = marked ? p.blue : p.low;
      return button(
        ExcludeSemantics(
          child: SizedBox(
            height: 42,
            child: FittedBox(
              fit: BoxFit.scaleDown,
              alignment: Alignment.centerRight,
              child: Row(
                mainAxisSize: MainAxisSize.min,
                children: [
                  Text(
                    text,
                    style: p.text(narrow ? 11 : 12, color: color, bold: marked),
                  ),
                  Icon(
                    !marked
                        ? Icons.unfold_more_rounded
                        : sort == desc
                        ? Icons.arrow_downward_rounded
                        : Icons.arrow_upward_rounded,
                    size: narrow ? 11 : 13,
                    color: color,
                  ),
                ],
              ),
            ),
          ),
        ),
        hidden
            ? null
            : () => setState(
                () => sort = sort == desc
                    ? asc
                    : sort == asc
                    ? GradeOrder.original
                    : desc,
              ),
        label: '按$text排序',
      );
    }

    return Container(
      decoration: BoxDecoration(
        color: p.slate,
        borderRadius: const BorderRadius.vertical(top: Radius.circular(20)),
      ),
      child: columns(
        Text('课程名称', style: p.text(12, color: p.low)),
        label('学分', GradeOrder.credits, GradeOrder.fewCredits),
        label('绩点', GradeOrder.points, GradeOrder.lowPoints),
        label('成绩', GradeOrder.high, GradeOrder.low),
      ),
    );
  }

  Widget tableLine(GradeItem item) {
    Widget value(String text) => FittedBox(
      fit: BoxFit.scaleDown,
      child: Text(text, style: p.text(narrow ? 13 : 14)),
    );
    return ConstrainedBox(
      constraints: const BoxConstraints(minHeight: 51),
      child: Padding(
        padding: const EdgeInsets.symmetric(vertical: 8),
        child: columns(
          Text(item.title, style: p.text(narrow ? 13 : 14, bold: true)),
          value(credit(item)),
          value(point(item)),
          result(item, narrow ? 15 : 17),
        ),
      ),
    );
  }

  Future<T?> modal<T>(String title, Widget Function(BuildContext) body) async {
    final target = await showModalBottomSheet<T>(
      context: context,
      useRootNavigator: true,
      isScrollControlled: true,
      useSafeArea: true,
      backgroundColor: p.sheet,
      barrierColor: const Color(0x65071630),
      sheetAnimationStyle: host.still
          ? AnimationStyle.noAnimation
          : const AnimationStyle(duration: Duration(milliseconds: 230)),
      shape: const RoundedRectangleBorder(
        borderRadius: BorderRadius.vertical(top: Radius.circular(24)),
      ),
      builder: (c) {
        if (!mounted) return const SizedBox.shrink();
        sheetRoute = ModalRoute.of(c);
        return SafeArea(
          top: false,
          child: ConstrainedBox(
            constraints: BoxConstraints(
              maxHeight: MediaQuery.sizeOf(c).height * .84,
            ),
            child: Padding(
              padding: EdgeInsets.fromLTRB(
                narrow ? 13 : 19,
                18,
                narrow ? 13 : 19,
                24,
              ),
              child: Column(
                mainAxisSize: MainAxisSize.min,
                children: [
                  Row(
                    children: [
                      Expanded(
                        child: Text(title, style: p.text(19, bold: true)),
                      ),
                      Container(
                        width: 42,
                        height: 42,
                        decoration: p.box(15, border: p.line),
                        child: IconButton(
                          icon: Icon(
                            Icons.close_rounded,
                            size: 19,
                            color: p.ink,
                          ),
                          tooltip: '关闭',
                          onPressed: () => Navigator.pop(c),
                        ),
                      ),
                    ],
                  ),
                  const SizedBox(height: 11),
                  Flexible(child: body(c)),
                ],
              ),
            ),
          ),
        );
      },
    );
    sheetRoute = null;
    return target;
  }

  Widget choice(
    BuildContext c,
    String label,
    IconData icon,
    bool active,
    VoidCallback? tap,
  ) => Opacity(
    opacity: tap == null ? .5 : 1,
    child: Container(
      decoration: p.box(13, fill: active ? p.frost : p.sheet),
      child: _press(
        c,
        ConstrainedBox(
          constraints: const BoxConstraints(minHeight: 54),
          child: Padding(
            padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 8),
            child: Row(
              children: [
                Icon(icon, size: 17, color: active ? p.blue : p.ink),
                const SizedBox(width: 10),
                Expanded(
                  child: Text(
                    label,
                    style: p.text(
                      14,
                      bold: active,
                      color: active ? p.blue : p.ink,
                    ),
                  ),
                ),
                if (active)
                  Icon(Icons.check, size: 18, color: p.blue)
                else if (tap == null)
                  Text('已选', style: p.text(13)),
              ],
            ),
          ),
        ),
        tap,
      ),
    ),
  );
  Future<void> terms(bool ref) async {
    final current = ref ? referenceId : selected.id;
    final locked = comparing ? (ref ? selected.id : referenceId) : null;
    final values = initial.terms.entries.toList();
    final id = await modal<String>(
      ref ? '选择参照学期' : '选择学期',
      (c) => ListView.builder(
        shrinkWrap: true,
        itemCount: values.length,
        itemBuilder: (ctx, i) {
          final term = values[i];
          return choice(
            ctx,
            term.value,
            Icons.calendar_month_outlined,
            term.key == current,
            term.key == locked ? null : () => Navigator.pop(c, term.key),
          );
        },
      ),
    );
    if (!mounted || id == null) return;
    if (id == current && (!ref || reference != null)) {
      if (busy && (!comparing || reference != null)) {
        setState(() {
          cancel();
          clearError();
        });
      }
      return;
    }
    final ok = await load(id, ref: ref);
    if (ok &&
        mounted &&
        comparing &&
        reference == null &&
        referenceId != null) {
      await load(referenceId!, ref: true);
    }
  }

  Future<void> sortPicker() async {
    final order = await modal<GradeOrder>(
      '课程排序',
      (c) => ListView(
        shrinkWrap: true,
        children: [
          for (final option in GradeOrder.values)
            choice(
              c,
              option.label,
              option == GradeOrder.original
                  ? Icons.format_list_bulleted
                  : option.ascending
                  ? Icons.arrow_upward_rounded
                  : Icons.arrow_downward_rounded,
              option == sort,
              () => Navigator.pop(c, option),
            ),
          explain('按分数排序时，等级成绩排在数字成绩之后。切换排序不会改变学期统计。'),
        ],
      ),
    );
    if (mounted && order != null) setState(() => sort = order);
  }

  Widget fact(String key, String value) => Column(
    children: [
      Padding(
        padding: const EdgeInsets.symmetric(vertical: 13),
        child: Row(
          children: [
            Text(key, style: p.text(13, color: p.low)),
            const SizedBox(width: 10),
            Expanded(
              child: Text(value, style: p.text(14), textAlign: TextAlign.right),
            ),
          ],
        ),
      ),
      Divider(height: 1, color: p.line),
    ],
  );
  Widget explain(String text, {String? title}) => Padding(
    padding: const EdgeInsets.only(top: 13),
    child: Text.rich(
      TextSpan(
        children: [
          if (title != null)
            TextSpan(text: '$title　', style: p.text(13, bold: true)),
          TextSpan(text: text),
        ],
      ),
      style: p.text(13, color: p.low).copyWith(height: 1.65),
    ),
  );

  Future<void> detail(GradeItem item) async {
    final report = selected, t = p.tone(appearance(item.title).$1);
    final weight = item.forAverage && report.scoreCredits > 0;
    final showRules = await modal<bool>(
      '课程详情',
      (c) => ListView(
        shrinkWrap: true,
        children: [
          Container(
            decoration: p.box(16, fill: t.tile),
            padding: EdgeInsets.symmetric(
              horizontal: narrow ? 10 : 14,
              vertical: 16,
            ),
            child: Row(
              children: [
                glyph(item, plain: true),
                const SizedBox(width: 10),
                Expanded(
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      Text(
                        item.title,
                        style: p.text(
                          narrow ? 15 : 17,
                          bold: true,
                          color: t.deep,
                        ),
                      ),
                      const SizedBox(height: 3),
                      Text(report.label, style: p.text(12, color: t.deep)),
                    ],
                  ),
                ),
                const SizedBox(width: 6),
                ConstrainedBox(
                  constraints: const BoxConstraints(maxWidth: 95),
                  child: result(item, 25, color: t.deep),
                ),
              ],
            ),
          ),
          fact('课程学分', credit(item)),
          fact('课程绩点', point(item)),
          if (!hidden && weight) ...[
            fact(
              '均分权重',
              '${(item.credit! * 100 / report.scoreCredits).toStringAsFixed(1)}%',
            ),
            explain(
              '计入加权均分的课程共 ${gradeNumber(report.scoreCredits, digits: 0)} 学分，这门课占 ${gradeNumber(item.credit, digits: 0)} 学分。${item.point == null ? "教务未提供这门课的绩点，平均绩点不计此课。" : ""}',
            ),
          ] else if (!hidden)
            explain(
              item.score == '—'
                  ? '教务暂未提供成绩。'
                  : item.numeric == null
                  ? '教务返回的是非数字成绩，保留原文，不换算成百分制分数或绩点。'
                  : '缺少有效学分，不计入加权均分和平均绩点。',
            ),
          Align(
            alignment: Alignment.centerLeft,
            child: TextButton.icon(
              icon: const Icon(Icons.info_outline_rounded, size: 16),
              label: const Text('学期统计说明'),
              onPressed: () => Navigator.pop(c, true),
            ),
          ),
        ],
      ),
    );
    if (mounted && showRules == true) rules();
  }

  void rules() {
    final report = selected;
    modal<void>(
      '学期统计说明',
      (c) => ListView(
        shrinkWrap: true,
        children: [
          Text(report.label, style: p.text(12, color: p.low)),
          fact(
            '加权均分',
            protect(
              '${report.scored.length} 门 · ${gradeNumber(report.scoreCredits, digits: 0)} 学分',
            ),
          ),
          fact(
            '平均绩点',
            protect(
              '${report.graded.length} 门 · ${gradeNumber(report.pointCredits, digits: 0)} 学分',
            ),
          ),
          explain('用有数字成绩且学分大于零的课程，按学分加权。等级成绩保留原文。', title: '加权均分'),
          explain('在上述课程中，只计算教务已返回绩点的课程，按学分加权。缺失项显示「—」。', title: '平均绩点'),
          explain(
            '沿用喜鹊儿插件的学期汇总，统计已通过的数字成绩，跳过补考和重修记录。以教务正式成绩单为准。',
            title: '已获学分',
          ),
        ],
      ),
    );
  }
}

class _CourseSymbol extends CustomPainter {
  const _CourseSymbol(this.symbol, this.ink);
  final IconData symbol;
  final Color ink;

  @override
  void paint(Canvas c, Size size) {
    final line = Paint()
      ..color = ink
      ..style = PaintingStyle.stroke
      ..strokeJoin = StrokeJoin.round
      ..strokeWidth = 1.55;
    c.translate(size.width / 2, size.height / 2);
    if (symbol == Icons.blur_circular_rounded) {
      for (final angle in [-math.pi / 4, math.pi / 4]) {
        c.save();
        c.rotate(angle);
        c.drawOval(
          Rect.fromCenter(center: Offset.zero, width: 21, height: 8),
          line,
        );
        c.restore();
      }
      c.drawCircle(Offset.zero, 1.3, Paint()..color = ink);
      return;
    }
    void square(double x, double y, double width) => c.drawRRect(
      RRect.fromRectAndRadius(
        Rect.fromCenter(center: Offset(x, y), width: width, height: width),
        const Radius.circular(1.1),
      ),
      line,
    );
    if (symbol == Icons.grid_view_rounded) {
      square(0, 0, 15.4);
      c.drawLine(const Offset(0, -7.7), const Offset(0, 7.7), line);
      c.drawLine(const Offset(-7.7, 0), const Offset(7.7, 0), line);
    } else {
      square(0, -6, 5);
      square(-6, 6, 5);
      square(6, 6, 5);
      c.drawPath(
        Path()
          ..moveTo(0, -3.5)
          ..lineTo(0, 0)
          ..moveTo(-6, 3.5)
          ..lineTo(-6, 0)
          ..lineTo(6, 0)
          ..lineTo(6, 3.5),
        line,
      );
    }
  }

  @override
  bool shouldRepaint(_CourseSymbol old) =>
      symbol != old.symbol || ink != old.ink;
}
