part of 'observatory.dart';

typedef _Fields = Map<String, dynamic>;
typedef _OpenRow = VoidCallback? Function(_Fields);
String _str(Object? value) => _txt(value, '');
String _join(Iterable<Object?> parts, [String separator = ' · ']) =>
    parts.map(_str).where((s) => s.isNotEmpty).join(separator);

class _NoticeMarks {
  final read = <String>{}, saved = <String>{};
  String key(_Fields r) =>
      jsonEncode([r['id'], r['title'], r['value'], r['note']]);
}

// Palette and geometry are scoped to the internal pages. The atlas, dock and
// the four existing academic views continue using their own surfaces.
class _Paper {
  _Paper(this.c) : dark = _palette(c).dark;
  final BuildContext c;
  final bool dark;
  Color pick(int day, int night) => Color(dark ? night : day);
  Color get bg => pick(0xfffdfdfc, 0xff171919);
  Color get ink => pick(0xff181a19, 0xfff5f5f1);
  Color get low => pick(0xff686c6b, 0xffa6adab);
  Color get soft => pick(0xfff3f4f1, 0xff232626);
  Color get tile => pick(0xfff1f2ef, 0xff252828);
  Color get stroke => pick(0xffe6e7e3, 0xff323636);
  Color get good => pick(0xff117159, 0xff80d5b8);
  Color get warn => pick(0xffa64617, 0xfff7ae88);
  bool get small => MediaQuery.sizeOf(c).width <= 350;
  bool get large => MediaQuery.textScalerOf(c).scale(14) > 17;
  double get side =>
      math.max(small ? 16.0 : 24.0, (MediaQuery.sizeOf(c).width - 540) / 2);
  TextStyle style(
    double size, {
    Color? color,
    int weight = 4,
    double spacing = 0,
  }) => TextStyle(
    fontSize: size,
    color: color ?? ink,
    fontWeight: FontWeight.values[weight - 1],
    height: 1.44,
    letterSpacing: spacing,
    fontFeatures: const [ui.FontFeature.tabularFigures()],
  );
  Widget label(
    String s, {
    double size = 13,
    Color? color,
    int weight = 4,
    TextAlign? align,
  }) => Text(
    s,
    textAlign: align,
    style: style(size, color: color ?? low, weight: weight),
  );
  Widget press(
    Widget child,
    VoidCallback? onTap, {
    String? semantics,
    double radius = 10,
  }) => _press(c, child, onTap, label: semantics, radius: radius);
  BoxDecoration fill({Color? color, double radius = 14}) => BoxDecoration(
    color: color ?? soft,
    borderRadius: BorderRadius.circular(radius),
  );
  BoxDecoration get rule => BoxDecoration(
    border: Border(bottom: BorderSide(color: stroke)),
  );
  Widget icon(IconData icon, String tip, VoidCallback? action) => IconButton(
    tooltip: tip,
    icon: Icon(icon, size: 21, color: action == null ? low : ink),
    onPressed: action,
    padding: EdgeInsets.zero,
    constraints: const BoxConstraints(minHeight: 44, minWidth: 42),
  );
  Widget link(
    String title,
    VoidCallback? action, {
    IconData? after = Icons.chevron_right_rounded,
    Color? color,
  }) => press(
    ConstrainedBox(
      constraints: const BoxConstraints(minHeight: 40),
      child: Row(
        mainAxisSize: MainAxisSize.min,
        children: [
          Flexible(child: label(title, color: color ?? low)),
          if (after != null) ...[
            const SizedBox(width: 4),
            Icon(after, size: 16, color: color ?? low),
          ],
        ],
      ),
    ),
    action,
  );
  Widget button(
    String title,
    VoidCallback? action, {
    bool secondary = false,
    bool stop = false,
    IconData? glyph,
  }) {
    final color = secondary ? ink : bg;
    return Opacity(
      opacity: action == null ? 0.52 : 1,
      child: Container(
        decoration: fill(
          color: secondary
              ? soft
              : stop
              ? pick(0xffa63321, 0xffecab9a)
              : ink,
          radius: 13,
        ),
        child: press(
          Container(
            alignment: Alignment.center,
            padding: const EdgeInsets.symmetric(horizontal: 10, vertical: 11),
            constraints: const BoxConstraints(minHeight: 49),
            child: Row(
              mainAxisAlignment: MainAxisAlignment.center,
              children: [
                if (glyph != null) ...[
                  Icon(glyph, size: 18, color: color),
                  const SizedBox(width: 8),
                ],
                Flexible(
                  child: label(
                    title,
                    color: color,
                    size: 15,
                    weight: 6,
                    align: TextAlign.center,
                  ),
                ),
              ],
            ),
          ),
          action,
          radius: 13,
        ),
      ),
    );
  }

  Widget header(
    String title,
    VoidCallback back,
    List<Widget> tools, {
    String? heroPath,
  }) {
    final name = Semantics(
      header: true,
      child: Text(
        title,
        style: style(small ? 24 : 27, weight: 7, spacing: -.55),
      ),
    );
    final trailing = Wrap(
      crossAxisAlignment: WrapCrossAlignment.center,
      children: tools,
    );
    return Padding(
      padding: const EdgeInsets.only(bottom: 16),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Row(
            children: [
              if (heroPath != null)
                press(
                  _Shared(
                    tag: 'feature:$heroPath',
                    child: SizedBox(
                      width: 29,
                      height: 42,
                      child: Align(
                        alignment: Alignment.centerLeft,
                        child: Icon(
                          Icons.chevron_left_rounded,
                          size: 25,
                          color: ink,
                        ),
                      ),
                    ),
                  ),
                  back,
                  semantics: '返回',
                ),
              Expanded(
                child: press(
                  Align(
                    alignment: Alignment.centerLeft,
                    child: ConstrainedBox(
                      constraints: const BoxConstraints(minHeight: 42),
                      child: Align(
                        alignment: Alignment.centerLeft,
                        child: name,
                      ),
                    ),
                  ),
                  back,
                  semantics: heroPath == null ? '返回' : null,
                ),
              ),
              if (!large && tools.isNotEmpty) ...[
                const SizedBox(width: 5),
                ConstrainedBox(
                  constraints: BoxConstraints(maxWidth: small ? 100 : 151),
                  child: trailing,
                ),
              ],
            ],
          ),
          if (large && tools.isNotEmpty)
            Align(alignment: Alignment.centerRight, child: trailing),
        ],
      ),
    );
  }

  Widget summary(
    String top,
    String title,
    String subtitle, {
    String? linkText,
    VoidCallback? onTap,
    bool number = false,
  }) => press(
    Container(
      padding: const EdgeInsets.only(top: 10, bottom: 21),
      width: double.infinity,
      decoration: rule,
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          if (top.isNotEmpty) label(top),
          if (title.isNotEmpty)
            Padding(
              padding: const EdgeInsets.symmetric(vertical: 6),
              child: Text(
                title,
                style: style(
                  number ? 39 : 26,
                  weight: 6,
                  spacing: number ? -1.4 : -.5,
                ),
              ),
            ),
          if (subtitle.isNotEmpty) label(subtitle),
          if (linkText != null)
            Padding(
              padding: const EdgeInsets.only(top: 12),
              child: Row(
                children: [
                  Flexible(child: label(linkText, color: ink)),
                  Icon(Icons.chevron_right, size: 17, color: ink),
                ],
              ),
            ),
        ],
      ),
    ),
    onTap,
  );
  Widget heading(String title, [Widget? trailing]) => Padding(
    padding: const EdgeInsets.only(top: 21, bottom: 5),
    child: Row(
      children: [
        Expanded(child: Text(title, style: style(17, weight: 6, spacing: -.3))),
        if (trailing != null)
          Flexible(
            child: Align(alignment: Alignment.centerRight, child: trailing),
          ),
      ],
    ),
  );
  Widget entry(
    String title, {
    String note = '',
    String value = '',
    IconData? glyph,
    VoidCallback? tap,
    Color? tone,
    Widget? leading,
    Widget? end,
  }) {
    final trailing =
        end ??
        (value.isNotEmpty
            ? label(value, color: tone ?? ink, align: TextAlign.end)
            : null);
    return press(
      Container(
        decoration: rule,
        padding: const EdgeInsets.symmetric(vertical: 17),
        child: Row(
          children: [
            if (leading != null || glyph != null) ...[
              leading ?? Icon(glyph, size: 20, color: low),
              SizedBox(width: small ? 8 : 14),
            ],
            Expanded(
              flex: 3,
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Text(title, style: style(small ? 14 : 15, weight: 5)),
                  if (note.isNotEmpty) ...[
                    const SizedBox(height: 5),
                    label(note, size: 12.5),
                  ],
                ],
              ),
            ),
            if (trailing != null) ...[
              const SizedBox(width: 6),
              Flexible(
                flex: 2,
                child: Align(alignment: Alignment.centerRight, child: trailing),
              ),
            ] else if (tap != null)
              Icon(Icons.chevron_right, size: 17, color: low),
          ],
        ),
      ),
      tap,
      radius: 4,
    );
  }

  Widget fact(String title, String value) => Container(
    decoration: rule,
    padding: const EdgeInsets.symmetric(vertical: 16),
    child: Row(
      children: [
        Expanded(flex: 4, child: label(title, size: 14)),
        const SizedBox(width: 10),
        Expanded(
          flex: 7,
          child: label(
            value,
            color: ink,
            size: 15,
            weight: 5,
            align: TextAlign.end,
          ),
        ),
      ],
    ),
  );
  Widget tip(String t) => Padding(
    padding: const EdgeInsets.symmetric(vertical: 16),
    child: label(t, size: 13),
  );
  Widget tabs(List<String> labels, int selected, ValueChanged<int> select) =>
      Container(
        decoration: rule,
        margin: const EdgeInsets.only(top: 7, bottom: 7),
        child: Wrap(
          spacing: small ? 15 : 23,
          children: [
            for (final (i, name) in labels.indexed)
              Semantics(
                selected: i == selected,
                child: press(
                  Container(
                    padding: const EdgeInsets.symmetric(vertical: 12),
                    decoration: BoxDecoration(
                      border: Border(
                        bottom: BorderSide(
                          width: 2,
                          color: i == selected ? ink : Colors.transparent,
                        ),
                      ),
                    ),
                    child: label(
                      name,
                      color: i == selected ? ink : low,
                      size: small ? 13 : 14,
                      weight: i == selected ? 6 : 4,
                    ),
                  ),
                  () => select(i),
                  radius: 4,
                ),
              ),
          ],
        ),
      );
  Widget slide(bool on) => AnimatedContainer(
    duration: const Duration(milliseconds: 125),
    width: 34,
    height: 21,
    padding: const EdgeInsets.all(2.5),
    alignment: on ? Alignment.centerRight : Alignment.centerLeft,
    decoration: fill(color: on ? good : stroke, radius: 15),
    child: const DecoratedBox(
      decoration: BoxDecoration(
        color: Colors.white,
        shape: BoxShape.circle,
        boxShadow: [BoxShadow(color: Color(0x22000000), blurRadius: 3)],
      ),
      child: SizedBox.square(dimension: 16),
    ),
  );
  Widget surface(
    _ShellState h,
    String key,
    List<Widget> slivers, {
    Future<void> Function()? refresh,
  }) {
    final bottom =
        MediaQuery.paddingOf(c).bottom +
        _bottomControlsInset +
        24 +
        (h.dockVisible ? _dockHeight(c, tabs: h.dock.length) : 0) +
        (h.waterInProgress ? _waterPillHeight(c) + _waterPillGap : 0);
    final scroll = CustomScrollView(
      key: PageStorageKey('page:$key'),
      physics: const AlwaysScrollableScrollPhysics(),
      slivers: [
        SliverPadding(
          padding: EdgeInsets.fromLTRB(side, small ? 19 : 23, side, bottom),
          sliver: SliverMainAxisGroup(slivers: slivers),
        ),
      ],
    );
    return ColoredBox(
      color: bg,
      child: refresh == null
          ? scroll
          : RefreshIndicator(
              color: ink,
              backgroundColor: bg,
              onRefresh: refresh,
              child: scroll,
            ),
    );
  }
}

Widget _block(Widget child) => SliverToBoxAdapter(child: child);
Widget _space(Widget child, [double top = 16]) => Padding(
  padding: EdgeInsets.only(top: top),
  child: child,
);
Widget _pairs(int length, Widget Function(int) build, {bool single = false}) =>
    SliverList.builder(
      itemCount: single ? length : (length + 1) ~/ 2,
      itemBuilder: (c, i) => Padding(
        padding: const EdgeInsets.only(bottom: 12),
        child: single
            ? build(i)
            : IntrinsicHeight(
                child: Row(
                  crossAxisAlignment: CrossAxisAlignment.stretch,
                  children: [
                    Expanded(child: build(i * 2)),
                    const SizedBox(width: 12),
                    Expanded(
                      child: i * 2 + 1 < length
                          ? build(i * 2 + 1)
                          : const SizedBox.shrink(),
                    ),
                  ],
                ),
              ),
      ),
    );

class _Functions extends StatefulWidget {
  const _Functions(this.service, this.reply);
  final _ServiceState service;
  final AsyncSnapshot<_Fields> reply;
  @override
  State<_Functions> createState() => _FunctionsState();
}

class _FunctionsState extends State<_Functions> {
  _ServiceState get s => widget.service;
  _ShellState get h => s.h;
  String get path => s.path;
  _Fields get state => s.state;
  _Fields get data => widget.reply.data ?? const {};
  List<_Fields> get rows => _rows(data['rows']);
  String get value => _str(data['value']);
  String get caption => _str(data['caption']);
  late _Paper p;
  bool get local => s.p.id == 'water' || s.p.id == 'door';
  bool get eligible => h.logged(s.p.id) && !h.disabled(s.p.id);
  bool get devices => path == 'weilai/devices' && s.widget.address.item.isEmpty;
  bool get inbox => path.endsWith('/messages');
  bool get done => widget.reply.connectionState == ConnectionState.done;
  bool get ready =>
      eligible &&
      (local || done && !widget.reply.hasError && data['loggedIn'] != false);
  int tab = 0;
  bool private = true, conceal = false, free = false, list = false;
  String? month, building, semester;
  int? scheduleGroup;
  DateTime? selectedDate;
  int? favoriteRequest;
  Set<String>? favorites;
  bool saving = false;
  Timer? timer;
  ModalRoute<dynamic>? activeSheet;
  DateTime now() =>
      context
          .findAncestorWidgetOfExactType<ObservatoryApp>()
          ?.timetableClock
          ?.call() ??
      DateTime.now();
  @override
  void initState() {
    super.initState();
    if (devices && eligible && ready) unawaited(loadFavorites());
    if (path == 'xiqueer/schedule' || path == 'xiqueer/calendar') {
      timer = Timer.periodic(const Duration(minutes: 1), (_) {
        if (mounted && s.current) setState(() {});
      });
    }
  }

  @override
  void didUpdateWidget(_Functions old) {
    super.didUpdateWidget(old);
    if (devices &&
        eligible &&
        old.reply.connectionState != ConnectionState.done &&
        ready) {
      unawaited(loadFavorites());
    }
  }

  @override
  void dispose() {
    timer?.cancel();
    if (favoriteRequest case final id?) unawaited(_cancelRead(id));
    final sheet = activeSheet;
    if (sheet != null) {
      WidgetsBinding.instance.addPostFrameCallback((_) {
        if (sheet.isActive) sheet.navigator?.removeRoute(sheet);
      });
    }
    super.dispose();
  }

  void update(VoidCallback change) => setState(change);
  void choose(int n) => setState(() => tab = n);
  void go(String route) => h.go(route);
  VoidCallback? link(_Fields r) => s._recordLink(r, data);
  Widget records(
    List<_Fields> list, {
    IconData? glyph,
    _OpenRow? open,
    String empty = '暂无记录',
    Widget Function(_Fields)? build,
  }) {
    if (list.isEmpty) return _block(p.tip(empty));
    return SliverList.builder(
      itemCount: list.length,
      itemBuilder: (c, i) {
        final r = list[i];
        return build?.call(r) ??
            p.entry(
              _txt(r['title']),
              note: _str(r['note']),
              value: _str(r['value']),
              glyph: glyph,
              tap: (open ?? link)(r),
            );
      },
    );
  }

  Future<void> refresh() async {
    if (!s.current) return;
    if (local) {
      await h.hostAction(
        path == 'water/devices' ? path : 'water/wallet',
        'refresh',
      );
      return;
    }
    s.again();
    await WidgetsBinding.instance.endOfFrame;
    if (mounted) {
      try {
        await s.pending;
      } on Exception {
        /* Rendered in the page. */
      }
    }
  }

  Future<T?> sheet<T>(
    String title,
    List<Widget> Function(BuildContext) build,
  ) async {
    final result = await showModalBottomSheet<T>(
      context: context,
      useRootNavigator: true,
      useSafeArea: true,
      isScrollControlled: true,
      backgroundColor: p.bg,
      shape: const RoundedRectangleBorder(
        borderRadius: BorderRadius.vertical(top: Radius.circular(24)),
      ),
      builder: (c) {
        if (!mounted) return const SizedBox.shrink();
        activeSheet = ModalRoute.of(c);
        return SafeArea(
          top: false,
          child: SingleChildScrollView(
            padding: EdgeInsets.fromLTRB(p.side, 16, p.side, 26),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              mainAxisSize: MainAxisSize.min,
              children: [
                Row(
                  children: [
                    Expanded(child: Text(title, style: p.style(19, weight: 6))),
                    p.icon(Icons.close, '关闭', () => Navigator.pop(c)),
                  ],
                ),
                ...build(c),
              ],
            ),
          ),
        );
      },
    );
    if (activeSheet?.isActive != true) activeSheet = null;
    return result;
  }

  Future<String?> pick(String title, List<String> options, String? selected) =>
      sheet<String>(
        title,
        (c) => [
          for (final option in options)
            p.entry(
              option,
              tap: () => Navigator.pop(c, option),
              end: option == selected
                  ? Icon(Icons.check, color: p.good)
                  : const SizedBox.shrink(),
            ),
        ],
      );
  List<Widget> tools() {
    if (!ready && !devices) return [];
    if (inbox && path == 'xiqueer/messages') {
      return [
        if (rows.isNotEmpty &&
            rows.every((r) => marks.read.contains(marks.key(r))))
          p.label('已读完')
        else
          p.link('全部已读', markRead, after: Icons.done_all),
      ];
    }
    return switch (path) {
      'weilai/devices' => [
        p.icon(
          Icons.star_outline_rounded,
          '常用设备',
          () => go('weilai/favorites'),
        ),
        p.icon(Icons.qr_code_scanner, '扫码使用', () => go('weilai/scan')),
      ],
      'weilai/favorites' => [p.link('附近设备', () => go('weilai/devices'))],
      'weilai/wallet' => [p.link('消费统计', () => go('weilai/stats'))],
      'xiqueer/classrooms' => [
        p.link('作息时间', () => go('xiqueer/schedule'), after: Icons.schedule),
      ],
      'water/start' => [
        p.icon(
          Icons.account_balance_wallet_outlined,
          '钱包与账单',
          () => go('water/wallet'),
        ),
      ],
      'door/open' => [
        p.link(
          '管理绑定',
          () => h.hostAction(path, 'doorBinding'),
          after: Icons.tune,
        ),
      ],
      'daomeng/events' when s.widget.address.item.isEmpty => [
        p.link('我的活动', () => go('daomeng/my')),
      ],
      _ => [],
    };
  }

  List<Widget> detail(_Fields row) {
    final notice = inbox && path == 'xiqueer/messages';
    final marks = h.serviceNotices[path];
    final saved = marks?.saved.contains(marks.key(row)) == true;
    return [
      _block(p.heading('详情')),
      if (_str(row['note']).isNotEmpty) _block(p.tip(_str(row['note']))),
      for (final field in ['value', 'time'])
        if (_str(row[field]).isNotEmpty)
          _block(p.fact(field == 'time' ? '时间' : '状态 / 数值', _str(row[field]))),
      if (notice && marks != null)
        _block(
          _space(
            p.button(
              saved ? '取消收藏' : '收藏通知',
              () {
                final id = marks.key(row);
                setState(() {
                  if (saved) {
                    marks.saved.remove(id);
                  } else {
                    marks.saved.add(id);
                  }
                });
              },
              secondary: true,
              glyph: saved ? Icons.bookmark : Icons.bookmark_border,
            ),
          ),
        ),
    ];
  }

  @override
  Widget build(BuildContext c) {
    p = _Paper(c);
    final d = s.widget.address.detail;
    final blocked = h.disabled(s.p.id);
    final logged = h.logged(s.p.id) && (local || data['loggedIn'] != false);
    final title = d != null
        ? _txt(d['title'], '详情')
        : s.widget.address.item.isNotEmpty && value.isNotEmpty
        ? value
        : s.widget.f.title;
    final slivers = <Widget>[
      _block(
        p.header(
          title,
          h.back,
          d == null && logged && !blocked ? tools() : [],
          heroPath: h.routes.length > 1 ? path : null,
        ),
      ),
      if (devices && logged && !blocked && d == null) _block(deviceFilters()),
    ];
    if (blocked) {
      slivers.addAll([
        _block(p.tip(h.stateLabel(s.p.id))),
        _block(p.button('管理插件', h.directory)),
      ]);
    } else if (!logged) {
      slivers.addAll([
        _block(
          p.tip(
            s.p.id == 'door'
                ? '绑定后可查看宿舍门锁及操作记录。'
                : '登录后可查看${s.widget.f.title}。',
          ),
        ),
        _block(p.button(s.loginText, s.login)),
      ]);
    } else if (d != null) {
      slivers.addAll(detail(d));
    } else if (path == 'daomeng/my' &&
        widget.reply.error is PlatformException &&
        (widget.reply.error as PlatformException).code ==
            'backend_web_session') {
      slivers.addAll([
        _block(p.heading('使用已登录的到梦空间账号')),
        _block(p.tip('授权后，本机可读取当前账号的报名、签到和关注记录。无需再次填写密码。')),
        _block(
          p.button(
            s.working ? '正在授权…' : '使用当前账号授权',
            s.working
                ? null
                : () => s.accountOp('authorizeActivities', {
                    'activityConsent': 'yes',
                  }),
          ),
        ),
        _block(
          _space(
            p.button('使用手机号和密码登录', s.working ? null : s.login, secondary: true),
          ),
        ),
        _block(
          _space(
            p.link(
              '改用官方 App 扫码',
              s.working ? null : () => h.go(path, flow: 'qr'),
            ),
          ),
        ),
      ]);
    } else if (!local && widget.reply.hasError) {
      final err = widget.reply.error;
      slivers.addAll([
        _block(p.heading('暂时无法读取')),
        _block(
          p.tip(
            err is PlatformException
                ? _txt(err.message, '请稍后重试')
                : '服务连接失败，请稍后重试。',
          ),
        ),
        _block(p.button('重新加载', s.again)),
        if (path == 'daomeng/my')
          _block(
            _space(
              p.button('核验网页会话', () => h.go(path, flow: 'qr'), secondary: true),
            ),
          ),
        _block(_space(p.button('重新登录', s.login, secondary: true))),
      ]);
    } else if (!local && !done) {
      slivers.add(_block(p.tip('读取中…')));
    } else {
      if ({
        'weilai/wallet',
        'weilai/recharge',
        'weilai/control',
        'weilai/orders',
      }.contains(path)) {
        slivers.add(_block(_PendingCheckout(h, path, h.revision)));
      }
      slivers.addAll(switch (s.p.id) {
        'door' => doorPages(),
        'water' => waterPages(),
        'xiqueer' => studyPages(),
        'weilai' => campusPages(),
        _ => eventPages(),
      });
      final pages = (_recordInt(data['pages']) ?? 1).clamp(1, 9999);
      final page = (_recordInt(data['page']) ?? s.index).clamp(1, pages);
      if (pages > 1) {
        slivers.add(_block(_space(_pagination(c, page, pages, s.setPage))));
      }
    }
    return p.surface(
      h,
      s.widget.address.key,
      slivers,
      refresh: d != null || !logged || blocked || s.p.id == 'door'
          ? null
          : refresh,
    );
  }
}
