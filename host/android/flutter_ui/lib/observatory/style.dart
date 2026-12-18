part of 'observatory.dart';

class _Palette {
  const _Palette(this.dark);
  final bool dark;
  Color get bg => Color(dark ? 0xff0d1625 : 0xfff0f5fa);
  Color get surface => Color(dark ? 0xff152337 : 0xffffffff);
  Color get ink => Color(dark ? 0xffeef4ff : 0xff162b44);
  Color get muted => Color(dark ? 0xffadbed4 : 0xff53667e);
  Color get line => Color(dark ? 0x309ab3d3 : 0x21365177);
  Color get control => Color(dark ? 0xffadd5ff : 0xff214d79);
  Color get onControl => dark ? const Color(0xff0d2544) : Colors.white;
  Color get neutral => Color(dark ? 0xffb5cbe4 : 0xff476686);
  Color get raised => Color(dark ? 0xff1b2c43 : 0xffffffff);
  Color get ok => Color(dark ? 0xff9fd3b8 : 0xff196952);
  Color get warn => Color(dark ? 0xffe6c58b : 0xff9a6a24);
  Color get danger => Color(dark ? 0xffefaaa8 : 0xffb34d4d);
  Color tintFill(String id) => tint(id).withValues(alpha: dark ? .14 : .09);
  Color tintLine(String id) => tint(id).withValues(alpha: dark ? .56 : .38);
  Color tint(String id) => Color(switch (id) {
    'water' => dark ? 0xff72daea : 0xff006b80,
    'door' => dark ? 0xffdfb58a : 0xff8f531a,
    'xiqueer' => dark ? 0xffa9b9ed : 0xff405baf,
    'weilai' => dark ? 0xffc8b2e2 : 0xff7146a4,
    'daomeng' => dark ? 0xffe3ae91 : 0xffa44534,
    _ => neutral.toARGB32(),
  });
}

_Palette _palette(BuildContext c) =>
    _Palette(Theme.of(c).brightness == Brightness.dark);
ThemeData _theme(Brightness b) {
  final p = _Palette(b == Brightness.dark);
  final colors = ColorScheme.fromSeed(
    seedColor: p.control,
    brightness: b,
    primary: p.control,
    onPrimary: p.onControl,
    surface: p.surface,
    onSurface: p.ink,
    outline: p.line,
  );
  return ThemeData(
    useMaterial3: true,
    brightness: b,
    colorScheme: colors,
    scaffoldBackgroundColor: p.bg,
    canvasColor: p.bg,
    popupMenuTheme: PopupMenuThemeData(
      color: p.surface,
      surfaceTintColor: Colors.transparent,
      shape: RoundedRectangleBorder(
        borderRadius: BorderRadius.circular(18),
        side: BorderSide(color: p.line),
      ),
    ),
    splashFactory: InkRipple.splashFactory,
    visualDensity: VisualDensity.standard,
    filledButtonTheme: FilledButtonThemeData(
      style: FilledButton.styleFrom(
        minimumSize: const Size(0, 48),
        padding: const EdgeInsets.symmetric(horizontal: 18, vertical: 12),
        shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(14)),
        textStyle: const TextStyle(
          fontFamily: "Roboto",
          fontSize: 14,
          fontWeight: FontWeight.w700,
        ),
      ),
    ),
    outlinedButtonTheme: OutlinedButtonThemeData(
      style: OutlinedButton.styleFrom(
        minimumSize: const Size(0, 48),
        padding: const EdgeInsets.symmetric(horizontal: 17, vertical: 12),
        side: BorderSide(color: p.line),
        shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(14)),
        textStyle: const TextStyle(
          fontFamily: "Roboto",
          fontSize: 14,
          fontWeight: FontWeight.w600,
        ),
      ),
    ),
    textButtonTheme: TextButtonThemeData(
      style: TextButton.styleFrom(
        minimumSize: const Size(44, 44),
        padding: const EdgeInsets.symmetric(horizontal: 12),
        shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(12)),
      ),
    ),
    cardTheme: CardThemeData(
      color: p.surface,
      elevation: 0,
      margin: EdgeInsets.zero,
      shape: RoundedRectangleBorder(
        borderRadius: BorderRadius.circular(18),
        side: BorderSide(color: p.line),
      ),
    ),
    listTileTheme: ListTileThemeData(
      minVerticalPadding: 10,
      contentPadding: const EdgeInsets.symmetric(horizontal: 16, vertical: 4),
      shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(14)),
      iconColor: p.muted,
      textColor: p.ink,
    ),
    inputDecorationTheme: InputDecorationTheme(
      filled: true,
      fillColor: p.raised.withValues(alpha: .72),
      hintStyle: TextStyle(color: p.muted),
      contentPadding: const EdgeInsets.symmetric(horizontal: 16, vertical: 14),
      border: OutlineInputBorder(
        borderRadius: BorderRadius.circular(14),
        borderSide: BorderSide(color: p.line),
      ),
      enabledBorder: OutlineInputBorder(
        borderRadius: BorderRadius.circular(14),
        borderSide: BorderSide(color: p.line),
      ),
      focusedBorder: OutlineInputBorder(
        borderRadius: BorderRadius.circular(14),
        borderSide: BorderSide(color: p.control, width: 1.4),
      ),
    ),
    dialogTheme: DialogThemeData(
      backgroundColor: p.surface,
      surfaceTintColor: Colors.transparent,
      shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(24)),
      titleTextStyle: _serifForTheme(p, 22),
    ),
    bottomSheetTheme: BottomSheetThemeData(
      backgroundColor: p.surface,
      surfaceTintColor: Colors.transparent,
      shape: const RoundedRectangleBorder(
        borderRadius: BorderRadius.vertical(top: Radius.circular(26)),
      ),
    ),
    snackBarTheme: SnackBarThemeData(
      backgroundColor: p.ink,
      behavior: SnackBarBehavior.floating,
      shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(14)),
      contentTextStyle: TextStyle(color: p.surface, fontSize: 13),
    ),
    dividerColor: p.line,
    textTheme: Typography.material2021().black.apply(
      bodyColor: p.ink,
      displayColor: p.ink,
    ),
  );
}

TextStyle _serifForTheme(_Palette p, double size) => TextStyle(
  fontFamily: 'Source Han Serif',
  fontSize: size,
  fontWeight: FontWeight.w600,
  color: p.ink,
);

TextStyle _serif(
  BuildContext c,
  double size, {
  Color? color,
  double spacing = 1.1,
}) => TextStyle(
  fontFamily: 'Source Han Serif',
  fontSize: size,
  height: 1.28,
  letterSpacing: spacing,
  color: color ?? _palette(c).ink,
  fontWeight: FontWeight.w500,
);
TextStyle _small(BuildContext c, [double size = 12]) =>
    TextStyle(fontSize: size, color: _palette(c).muted, height: 1.5);
TextStyle _mono(BuildContext c, [double size = 11]) => TextStyle(
  fontFamily: 'Archive Mono',
  fontSize: size,
  letterSpacing: .85,
  color: _palette(c).muted,
);
BoxDecoration _box(
  BuildContext c, {
  double radius = 17,
  Color? border,
  Color? fill,
  bool shadow = false,
}) {
  final p = _palette(c);
  return BoxDecoration(
    color: fill ?? p.surface,
    borderRadius: BorderRadius.circular(radius),
    border: Border.all(color: border ?? p.line),
    boxShadow: shadow
        ? [
            BoxShadow(
              color: const Color(0xff103866)
                  .withValues(alpha: p.dark ? 0 : .055),
              blurRadius: 13,
              offset: const Offset(0, 6),
            ),
          ]
        : null,
  );
}

// Observatory icons are single-resolution assets, drawn at the requested logical size.
Widget _artIcon(String icon, Color ink, [double size = 20]) => Image.asset(
  '${_assets}icon_$icon.png',
  scale: 1,
  excludeFromSemantics: true,
  width: size,
  height: size,
  color: ink,
  colorBlendMode: BlendMode.srcIn,
  filterQuality: FilterQuality.medium,
);
Widget _art(BuildContext c, String id, String suffix, {double? w, double? h}) =>
    Image.asset(
      '$_assets${_palette(c).dark ? 'dark' : 'light'}_${id}_$suffix.png',
      width: w,
      height: h,
      fit: BoxFit.contain,
      filterQuality: FilterQuality.medium,
      gaplessPlayback: true,
    );

Widget _press(
  BuildContext c,
  Widget child,
  VoidCallback? tap, {
  double radius = 12,
  String? label,
}) {
  final button = Material(
    type: MaterialType.transparency,
    child: InkWell(
      onTap: tap,
      borderRadius: BorderRadius.circular(radius),
      child: child,
    ),
  );
  return label == null
      ? button
      : Semantics(label: label, button: true, child: button);
}

Widget _ctrl(
  BuildContext c,
  String icon,
  String label,
  VoidCallback tap, {
  bool round = false,
}) => Container(
  width: 44,
  height: 44,
  decoration: _box(
    c,
    radius: round ? 28 : 14,
    fill: _palette(c).raised.withValues(alpha: .82),
  ),
  child: _press(
    c,
    Center(child: _artIcon(icon, _palette(c).ink.withValues(alpha: .72), 18)),
    tap,
    label: label,
    radius: round ? 28 : 14,
  ),
);
Widget _button(
  BuildContext c,
  String text,
  VoidCallback? tap, {
  bool primary = false,
  Color? accent,
}) {
  final p = _palette(c);
  final fill = accent ?? p.control;
  return Opacity(
    opacity: tap == null ? 0.48 : 1,
    child: Container(
      decoration: BoxDecoration(
        color: primary ? fill : p.raised,
        borderRadius: BorderRadius.circular(14),
        border: Border.all(color: primary ? fill : p.line),
        boxShadow: primary
            ? [
                BoxShadow(
                  color: fill.withValues(alpha: p.dark ? .06 : .12),
                  blurRadius: 10,
                  offset: const Offset(0, 3),
                ),
              ]
            : null,
      ),
      child: _press(
        c,
        ConstrainedBox(
          constraints: const BoxConstraints(minHeight: 48),
          child: Padding(
            padding: const EdgeInsets.symmetric(horizontal: 16, vertical: 10),
            child: Center(
              widthFactor: 1,
              child: Text(
                text,
                textAlign: TextAlign.center,
                style: TextStyle(
                  fontSize: 14,
                  fontWeight: primary ? FontWeight.w700 : FontWeight.w600,
                  color: primary ? p.onControl : p.ink,
                ),
              ),
            ),
          ),
        ),
        tap,
        radius: 14,
      ),
    ),
  );
}

/// 取水进行中的状态点：外圈光晕 + 实心点。
Widget _waterDot(BuildContext c) {
  final p = _palette(c), tint = p.tint('water');
  return SizedBox.square(
    dimension: 18,
    child: Stack(
      alignment: Alignment.center,
      children: [
        Container(
          width: 18,
          height: 18,
          decoration: BoxDecoration(
            shape: BoxShape.circle,
            color: tint.withValues(alpha: .16),
          ),
        ),
        Container(
          width: 8,
          height: 8,
          decoration: BoxDecoration(shape: BoxShape.circle, color: tint),
        ),
      ],
    ),
  );
}

/// 带状态色的提示条，用于错误和提醒。
Widget _notice(
  BuildContext c,
  String text, {
  Color? tone,
  String glyph = 'bell',
}) {
  final p = _palette(c), color = tone ?? p.warn;
  return Container(
    padding: const EdgeInsets.fromLTRB(13, 11, 13, 11),
    decoration: _box(
      c,
      radius: 14,
      fill: color.withValues(alpha: p.dark ? .12 : .07),
      border: color.withValues(alpha: .34),
    ),
    child: Row(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Padding(
          padding: const EdgeInsets.only(top: 1),
          child: _artIcon(glyph, color, 17),
        ),
        const SizedBox(width: 9),
        Expanded(
          child: Text(
            text,
            style: _small(c, 13).copyWith(color: p.ink.withValues(alpha: .86)),
          ),
        ),
      ],
    ),
  );
}

const double _bottomControlsInset = 12;
const double _waterPillGap = 8;

double _waterPillHeight(BuildContext c) =>
    math.max(68.0, MediaQuery.textScalerOf(c).scale(14) * 1.6 + 40);

bool _largeLayout(BuildContext c) =>
    MediaQuery.sizeOf(c).width < 360 &&
        MediaQuery.textScalerOf(c).scale(14) > 17 ||
    MediaQuery.textScalerOf(c).scale(14) > 21;

bool _stackDock(BuildContext c, int tabs) =>
    tabs >= 4 ||
    (tabs == 3 && (_largeLayout(c) || MediaQuery.sizeOf(c).width < 360));

double _dockFontSize(BuildContext c, int tabs) =>
    tabs < 4 ? 13.5 : (tabs == 5 && MediaQuery.sizeOf(c).width <= 380 ? 9 : 10);

double _dockHeight(BuildContext c, {required int tabs}) {
  final dense = _stackDock(c, tabs);
  return 12 +
      math.max(
        dense ? 54.0 : 48.0,
        MediaQuery.textScalerOf(c).scale(_dockFontSize(c, tabs)) *
                (dense ? 1.5 : 1.2) +
            (dense ? 27 : 14),
      );
}

class _CanvasPage extends StatelessWidget {
  const _CanvasPage(
    this.host,
    this.path,
    this.children, {
    this.constellation,
    this.useSlivers = false,
  });
  final StarPlugin? constellation;
  final bool useSlivers;
  final _ShellState host;
  final String path;
  final List<Widget> children;
  @override
  Widget build(BuildContext c) {
    final width = MediaQuery.sizeOf(c).width, side = width <= 380 ? 15.0 : 20.0;
    final top = width >= 760 ? 26.0 : 16.0;
    final dock = host.dockVisible;
    final controlsHeight =
        (dock ? _dockHeight(c, tabs: host.dock.length) : 0.0) +
        (host.waterInProgress ? _waterPillHeight(c) + _waterPillGap : 0.0);
    final bottom = math.max(
      dock ? 119.0 : 34.0,
      controlsHeight +
          _bottomControlsInset +
          MediaQuery.paddingOf(c).bottom +
          12,
    );
    final inset = math.max(side, (width - 540) / 2);
    final hasRecordList = children.any(
      (child) => child is _ModuleRecordSection,
    );
    return NotificationListener<ScrollNotification>(
      onNotification: (n) {
        if (n is ScrollUpdateNotification &&
            n.metrics.axis == Axis.vertical &&
            n.dragDetails != null) {
          host.scene.scroll((n.scrollDelta ?? 0) / 16);
        }
        return false;
      },
      child: useSlivers || hasRecordList
          ? CustomScrollView(
              key: PageStorageKey('page:$path'),
              slivers: [
                SliverPadding(
                  padding: EdgeInsets.fromLTRB(inset, top, inset, bottom),
                  sliver: SliverMainAxisGroup(
                    slivers: [
                      for (final child in children)
                        if (child is _ModuleRecordSection)
                          child
                        else
                          SliverToBoxAdapter(child: child),
                    ],
                  ),
                ),
              ],
            )
          : SingleChildScrollView(
              key: PageStorageKey('page:$path'),
              padding: EdgeInsets.fromLTRB(side, top, side, bottom),
              child: Align(
                alignment: Alignment.topCenter,
                child: ConstrainedBox(
                  constraints: const BoxConstraints(maxWidth: 540),
                  child: constellation == null
                      ? Column(
                          crossAxisAlignment: CrossAxisAlignment.stretch,
                          children: children,
                        )
                      : _Graph(
                          host: host,
                          plugin: constellation!,
                          child: Column(
                            crossAxisAlignment: CrossAxisAlignment.stretch,
                            children: children,
                          ),
                        ),
                ),
              ),
            ),
    );
  }
}

Widget _top(BuildContext c, _ShellState h, {required String crumb}) {
  final p = _palette(c);
  return Row(
    children: [
      _ctrl(c, 'arrow', '返回', h.back, round: true),
      const SizedBox(width: 10),
      Expanded(
        child: Text(
          crumb,
          maxLines: 1,
          overflow: TextOverflow.ellipsis,
          style: _small(
            c,
            13,
          ).copyWith(fontWeight: FontWeight.w700, fontSize: 18, color: p.ink),
        ),
      ),
      _ctrl(
        c,
        p.dark ? 'sun' : 'moon',
        '切换深浅主题',
        h.changeTheme,
        round: !h.route.contains('/'),
      ),
    ],
  );
}

Widget _featureBar(
  BuildContext c,
  _ShellState h, {
  required String path,
  required String title,
  required String contextLabel,
  required Color tint,
}) {
  final palette = _palette(c);
  return Row(
    children: [
      _ctrl(c, 'arrow', '返回', h.back, round: true),
      const SizedBox(width: 10),
      Expanded(
        child: _RouteHeading(
          Row(
            children: [
              _Shared(
                tag: 'feature:$path',
                child: Container(
                  width: 36,
                  height: 36,
                  alignment: Alignment.center,
                  decoration: BoxDecoration(
                    color: tint.withValues(alpha: palette.dark ? .14 : .09),
                    borderRadius: BorderRadius.circular(11),
                    border: Border.all(color: tint.withValues(alpha: .26)),
                  ),
                  child: _artIcon(_glyph(path), tint, 18),
                ),
              ),
              const SizedBox(width: 8),
              Expanded(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Text(
                      contextLabel,
                      style: _small(
                        c,
                        12,
                      ).copyWith(color: tint, fontWeight: FontWeight.w600),
                    ),
                    Semantics(
                      header: true,
                      child: Text(
                        title,
                        style: _serif(
                          c,
                          _largeLayout(c) && title.length == 5
                              ? 16
                              : title.length > 9 || _largeLayout(c)
                              ? 18
                              : 22,
                          spacing: .5,
                        ).copyWith(fontWeight: FontWeight.w700),
                      ),
                    ),
                  ],
                ),
              ),
            ],
          ),
        ),
      ),
      const SizedBox(width: 10),
      _ctrl(c, palette.dark ? 'sun' : 'moon', '切换深浅主题', h.changeTheme),
    ],
  );
}

Widget _heading(
  BuildContext c,
  String title, {
  String? glyph,
  String? heroTag,
  Color? tint,
  double size = 32,
}) {
  final p = _palette(c);
  return Row(
    children: [
      if (glyph != null) ...[
        if (heroTag != null)
          _Shared(tag: heroTag, child: _seal(c, glyph, tint ?? p.neutral, 60))
        else
          _seal(c, glyph, tint ?? p.neutral, 60),
        const SizedBox(width: 19),
      ],
      Flexible(
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Text(
              title,
              style: _serif(
                c,
                size,
                spacing: size * .075,
              ).copyWith(height: 1.3),
            ),
            const SizedBox(height: 6),
            Container(
              width: 34,
              height: 1,
              decoration: BoxDecoration(
                gradient: LinearGradient(
                  colors: [tint ?? p.neutral, Colors.transparent],
                ),
              ),
            ),
          ],
        ),
      ),
    ],
  );
}

Widget _seal(BuildContext c, String glyph, Color tint, double size) =>
    SizedBox.square(
      dimension: size,
      child: CustomPaint(
        painter: _SealPainter(tint),
        child: Center(child: _artIcon(glyph, tint, size * .43)),
      ),
    );

class _SealPainter extends CustomPainter {
  _SealPainter(this.tint);
  final Color tint;
  @override
  void paint(Canvas c, Size s) {
    final o = s.center(Offset.zero), r = s.shortestSide / 2;
    final pen = Paint()
      ..color = tint.withValues(alpha: .35)
      ..style = PaintingStyle.stroke
      ..strokeWidth = .8;
    c.drawCircle(o, r - 2, pen);
    c.drawCircle(o, r - 6, pen..color = tint.withValues(alpha: .12));
    for (var i = 0; i < 12; i++) {
      final a = i * math.pi / 6;
      final u = Offset(math.cos(a), math.sin(a));
      c.drawLine(
        o + u * (r - 2),
        o + u * r,
        pen..color = tint.withValues(alpha: .5),
      );
    }
    c.drawCircle(o, r - 6, Paint()..color = tint.withValues(alpha: .055));
  }

  @override
  bool shouldRepaint(_SealPainter old) => old.tint != tint;
}

class _Planet extends StatefulWidget {
  const _Planet(
    this.p,
    this.size,
    this.still, {
    this.pose = const AlwaysStoppedAnimation<double>(1),
  });
  final StarPlugin p;
  final double size;
  final bool still;
  final Animation<double> pose;
  @override
  State<_Planet> createState() => _PlanetState();
}

class _PlanetState extends State<_Planet> with SingleTickerProviderStateMixin {
  late final spin = AnimationController(
    vsync: this,
    duration: const Duration(seconds: 884),
  );
  @override
  void initState() {
    super.initState();
    if (!widget.still) spin.repeat();
  }

  @override
  void didUpdateWidget(_Planet old) {
    super.didUpdateWidget(old);
    if (old.still != widget.still) {
      if (widget.still) {
        spin.stop();
      } else {
        spin.repeat();
      }
    }
  }

  @override
  void dispose() {
    spin.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext c) {
    final p = widget.p;
    Widget layer(String variant, String name, double period) {
      final child = _art(
        c,
        p.id,
        '${variant}_$name',
        w: widget.size,
        h: widget.size,
      );
      return period == 0
          ? child
          : AnimatedBuilder(
              animation: spin,
              child: child,
              builder: (c, child) => Transform.rotate(
                angle: spin.value * 884 / period * 2 * math.pi,
                child: child,
              ),
            );
    }

    Widget art(String variant) => Stack(
      fit: StackFit.expand,
      children: [
        layer(variant, 'base', 0),
        if ({'water', 'xiqueer', 'daomeng'}.contains(p.id))
          layer(variant, 'spin', 52),
        if ({'water', 'weilai'}.contains(p.id)) layer(variant, 'rev', -52),
        layer(variant, 'sat', 17),
      ],
    );
    return SizedBox.square(
      dimension: widget.size,
      child: RepaintBoundary(
        child: Stack(
          fit: StackFit.expand,
          children: [
            FadeTransition(
              // Keep the back layer bright until the front layer covers it.
              opacity: ReverseAnimation(
                widget.pose.drive(CurveTween(curve: Curves.easeInCubic)),
              ),
              child: art('rest'),
            ),
            FadeTransition(opacity: widget.pose, child: art('focus')),
          ],
        ),
      ),
    );
  }
}

class _Handle extends StatefulWidget {
  const _Handle(this.host, this.path);
  final _ShellState host;
  final String path;
  @override
  State<_Handle> createState() => _HandleState();
}

class _HandleState extends State<_Handle> {
  bool mouse = false;
  _ShellState get host => widget.host;
  String get path => widget.path;
  @override
  Widget build(BuildContext c) {
    final p = _palette(c), label = '拖动${_label(path)}到导航栏';
    final chip = SizedBox(
      width: 28,
      height: 40,
      child: Center(child: _artIcon('grip', p.muted, 18)),
    );
    final ghost = Transform.translate(
      offset: const Offset(12, 12),
      child: Material(
        color: Colors.transparent,
        child: Container(
          padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 8),
          decoration: _box(c, radius: 12, shadow: true),
          child: Row(
            mainAxisSize: MainAxisSize.min,
            children: [
              _artIcon(_glyph(path), p.neutral, 16),
              const SizedBox(width: 6),
              Text(_label(path), style: TextStyle(color: p.ink, fontSize: 13)),
            ],
          ),
        ),
      ),
    );
    final target = GestureDetector(
      behavior: HitTestBehavior.opaque,
      onTap: () => host.addDock(path),
      child: Center(child: chip),
    );
    void begin() => host.drag(true);
    void end(DraggableDetails d) => host.drag(false);
    final faded = Opacity(opacity: .35, child: chip);
    final draggable = mouse
        ? Draggable<String>(
            data: path,
            rootOverlay: true,
            maxSimultaneousDrags: 1,
            dragAnchorStrategy: pointerDragAnchorStrategy,
            onDragStarted: begin,
            onDragEnd: end,
            feedback: ghost,
            childWhenDragging: faded,
            child: target,
          )
        : LongPressDraggable<String>(
            data: path,
            rootOverlay: true,
            maxSimultaneousDrags: 1,
            delay: const Duration(milliseconds: 260),
            hapticFeedbackOnStart: false,
            dragAnchorStrategy: pointerDragAnchorStrategy,
            onDragStarted: begin,
            onDragEnd: end,
            feedback: ghost,
            childWhenDragging: faded,
            child: target,
          );
    return MouseRegion(
      onEnter: (e) {
        if (e.kind == ui.PointerDeviceKind.mouse && !mouse) {
          setState(() => mouse = true);
        }
      },
      onExit: (_) {
        if (mouse && !host.dragging) setState(() => mouse = false);
      },
      child: Semantics(
        button: true,
        label: label,
        onTap: () => host.addDock(path),
        child: SizedBox(width: 44, height: 44, child: Center(child: draggable)),
      ),
    );
  }
}

class _Toggle extends StatelessWidget {
  const _Toggle({
    required this.value,
    required this.still,
    required this.label,
    required this.onChanged,
  });
  final bool value, still;
  final String label;
  final ValueChanged<bool> onChanged;
  @override
  Widget build(BuildContext context) {
    final p = _palette(context), d = Duration(milliseconds: still ? 0 : 200);
    return Semantics(
      toggled: value,
      label: label,
      button: true,
      child: _press(
        context,
        SizedBox(
          width: 48,
          height: 44,
          child: Center(
            child: AnimatedContainer(
              duration: d,
              width: 48,
              height: 28,
              padding: const EdgeInsets.all(3),
              decoration: BoxDecoration(
                color: value ? p.control : p.line,
                borderRadius: BorderRadius.circular(30),
              ),
              child: AnimatedAlign(
                duration: d,
                curve: Curves.easeOut,
                alignment: value ? Alignment.centerRight : Alignment.centerLeft,
                child: Container(
                  width: 22,
                  height: 22,
                  decoration: BoxDecoration(
                    color: p.surface,
                    shape: BoxShape.circle,
                    boxShadow: const [
                      BoxShadow(
                        color: Color(0x22000000),
                        blurRadius: 5,
                        offset: Offset(0, 1),
                      ),
                    ],
                  ),
                ),
              ),
            ),
          ),
        ),
        () => onChanged(!value),
        radius: 24,
      ),
    );
  }
}
