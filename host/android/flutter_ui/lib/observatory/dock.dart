part of 'observatory.dart';

double _mix(double a, double b, double t) => a + (b - a) * t;
const _dockHandoff = Duration(milliseconds: 82);
const _dockTransfer = Duration(milliseconds: 510);
const _dockScale = Size(1, 1);
const double _dockInset = 6;

class _Plate {
  const _Plate(this.rect, this.radius, [this.scale = _dockScale]);
  final Rect rect;
  final double radius;
  final Size scale;
}

class _DockGlyphPose {
  const _DockGlyphPose(
    this.angle,
    this.scale,
    this.labelOpacity,
    this.labelOffset,
  );
  static const rest = _DockGlyphPose(0, 1, 1, 0);
  static const arrive = _DockGlyphPose(-13, .82, .55, 3);
  final double angle, scale, labelOpacity, labelOffset;
}

class _Dock extends StatefulWidget {
  const _Dock(this.host);
  final _ShellState host;
  @override
  State<_Dock> createState() => _DockState();
}

class _DockState extends State<_Dock> with TickerProviderStateMixin {
  late final flight = AnimationController(vsync: this, value: 1);
  late final transfer = AnimationController(
    vsync: this,
    value: 1,
    duration: _dockTransfer,
  );
  Timer? handoff;
  String pending = '', to = '', order = '', address = '';
  int navigationSequence = 0;
  final orbitArea = GlobalKey();
  _Plate? plateStart;
  Map<String, _DockGlyphPose> glyphStart = const {};
  DockOrbitPainter? orbit;
  double width = 0, height = 0;
  _ShellState get host => widget.host;
  List<String> get tabs => host.dock;
  bool get dense => _stackDock(context, tabs.length);
  double get gap => 5;
  double get tile => (orbitSize.width - gap * (tabs.length - 1)) / tabs.length;
  Size get orbitSize => Size(width - 2 * _dockInset, height);
  _Plate slot(String id) {
    final i = math.max(0, tabs.indexOf(id));
    return _Plate(
      Rect.fromLTWH(
        _dockInset + i * (tile + gap),
        _dockInset,
        tile,
        height - 2 * _dockInset,
      ),
      14,
    );
  }

  _Plate get plate {
    final end = slot(to), start = plateStart;
    if (start == null || transfer.value >= 1) return end;
    final t = transfer.value;
    final shrink = t < .34
        ? Curves.easeOut.transform(t / .34)
        : t < .78
        ? 1 - Curves.easeInOut.transform((t - .34) / .44)
        : 0.0;
    final bounce = t < .34
        ? 0.0
        : t < .78
        ? 1 - shrink
        : (1 - (t - .78) / .22).clamp(0.0, 1.0);
    final move = const Cubic(
      .2,
      .84,
      .18,
      1,
    ).transform(((t - .22) / .56).clamp(0.0, 1.0));
    final center = Offset.lerp(start.rect.center, end.rect.center, move)!;
    final carry = 1 - Curves.easeOut.transform(t);
    return _Plate(
      Rect.fromCenter(
        center: center,
        width: end.rect.width,
        height: end.rect.height,
      ),
      14 + 11 * shrink + (start.radius - 14) * carry,
      Size(
        1 - .18 * shrink + .045 * bounce + (start.scale.width - 1) * carry,
        1 - .22 * shrink + .025 * bounce + (start.scale.height - 1) * carry,
      ),
    );
  }

  void startFlight(String target) {
    final area = orbitArea.currentContext?.findRenderObject();
    final size = area is RenderBox && area.hasSize ? area.size : orbitSize;
    final start = orbit?.headAt(size);
    final origin = tabs.indexOf(to), destination = tabs.indexOf(target);
    final palette = StarPalette.of(context);
    final duration = Duration(
      milliseconds: switch (host.catalog.intensity) {
        'soft' => 440,
        'vivid' => 560,
        _ => 500,
      },
    );
    setState(
      () => orbit = DockOrbitPainter(
        flight,
        origin.toDouble(),
        destination,
        gap,
        destination >= tabs.indexOf(host.selected)
            ? palette.door
            : palette.life,
        slots: tabs.length,
        takeoff: start,
      ),
    );
    flight.duration = duration;
    flight.forward(from: 0);
  }

  void cancelHandoff() {
    navigationSequence++;
    handoff?.cancel();
    handoff = null;
    pending = '';
  }

  void settle(String target) {
    cancelHandoff();
    resetVisual(target);
  }

  void resetVisual(String target) {
    to = target;
    orbit = null;
    plateStart = null;
    glyphStart = const {};
    flight.value = transfer.value = 1;
  }

  void startPlate(String target) {
    final current = plate;
    glyphStart = transfer.isAnimating
        ? {for (final id in tabs) id: glyphPose(id)}
        : const {};
    to = target;
    plateStart = current;
    transfer.forward(from: 0);
  }

  void begin(String target) {
    if (target == pending ||
        (pending.isEmpty &&
            target == host.route &&
            host.routes.last.flow.isEmpty &&
            host.routes.last.item.isEmpty &&
            host.routes.last.detail == null)) {
      return;
    }
    final wasPending = pending.isNotEmpty;
    cancelHandoff();
    if (host.still) {
      settle(target);
      commit(target);
      return;
    }
    if (target != host.selected || wasPending) {
      startFlight(target);
      host.scene.pulse(
        tabs.indexOf(target) >= tabs.indexOf(host.selected) ? 1 : -1,
        host.catalog.intensity,
      );
    }
    pending = target;
    final sequence = navigationSequence;
    handoff = Timer(_dockHandoff, () {
      if (!mounted ||
          navigationSequence != sequence ||
          !tabs.contains(target)) {
        return;
      }
      handoff = null;
      pending = '';
      if (target != to) startPlate(target);
      if (host.routes.last.key != _PageAddress(target).key) commit(target);
    });
  }

  void commit(String target) {
    host.commitDock(target);
    address = host.routes.last.key;
  }

  @override
  void initState() {
    super.initState();
    to = host.selected;
    order = tabs.join('|');
    address = host.routes.last.key;
  }

  @override
  void didUpdateWidget(_Dock old) {
    super.didUpdateWidget(old);
    final next = tabs.join('|');
    final changedRoute = address != host.routes.last.key;
    address = host.routes.last.key;
    if (next != order || host.still) {
      final handoffTarget = pending;
      order = next;
      settle(host.selected);
      if (host.still &&
          handoffTarget.isNotEmpty &&
          tabs.contains(handoffTarget)) {
        WidgetsBinding.instance.addPostFrameCallback((_) {
          if (mounted &&
              host.still &&
              !changedRoute &&
              tabs.contains(handoffTarget)) {
            commit(handoffTarget);
          }
        });
      }
    } else if (changedRoute) {
      cancelHandoff();
      if (host.selected == to) return;
      if (width == 0) {
        to = host.selected;
        return;
      }
      startFlight(host.selected);
      startPlate(host.selected);
    }
  }

  @override
  void dispose() {
    handoff?.cancel();
    flight.dispose();
    transfer.dispose();
    super.dispose();
  }

  _DockGlyphPose glyphPose(String id) {
    if (transfer.isCompleted) return _DockGlyphPose.rest;
    final sampled = glyphStart[id];
    final ms = transfer.value * _dockTransfer.inMilliseconds;
    if (id != to) {
      if (sampled == null) return _DockGlyphPose.rest;
      final recovery = Curves.easeOut.transform((ms / 330).clamp(0.0, 1.0));
      return _DockGlyphPose(
        _mix(sampled.angle, 0, recovery),
        _mix(sampled.scale, 1, recovery),
        _mix(sampled.labelOpacity, 1, recovery),
        _mix(sampled.labelOffset, 0, recovery),
      );
    }
    final start = sampled ?? _DockGlyphPose.arrive;
    final icon = (ms / 430).clamp(0.0, 1.0);
    final label = (ms / 330).clamp(0.0, 1.0);
    final settle = (icon - .62) / .38;
    return _DockGlyphPose(
      icon < .62 ? _mix(start.angle, 9, icon / .62) : _mix(9, 0, settle),
      icon < .62 ? _mix(start.scale, 1.14, icon / .62) : _mix(1.14, 1, settle),
      _mix(start.labelOpacity, 1, label),
      _mix(start.labelOffset, 0, label),
    );
  }

  Widget face(String id, _Plate shape, StarPalette palette) {
    final pose = glyphPose(id);
    final distance =
        (shape.rect.center.dx - slot(id).rect.center.dx).abs() / (tile + gap);
    final coverage = (1 - distance * 2).clamp(0.0, 1.0);
    final color = Color.lerp(
      palette.muted,
      palette.light ? Colors.white : palette.ink,
      coverage,
    )!;
    final glyph = SizedBox.square(
      dimension: dense ? 22 : 25,
      child: Center(
        child: Transform.rotate(
          angle: pose.angle * math.pi / 180,
          child: Transform.scale(
            scale: pose.scale,
            child: _artIcon(_glyph(id), color, tabs.length == 5 ? 17 : 19),
          ),
        ),
      ),
    );
    final label = Transform.translate(
      offset: Offset(0, pose.labelOffset),
      child: Opacity(
        opacity: pose.labelOpacity,
        child: Text(
          shortLabels[_label(id)] ?? _label(id),
          maxLines: 1,
          overflow: TextOverflow.ellipsis,
          style: TextStyle(
            color: color,
            fontSize: _dockFontSize(context, tabs.length),
            fontWeight: host.selected == id
                ? FontWeight.w600
                : FontWeight.normal,
            letterSpacing: dense ? .15 : null,
          ),
        ),
      ),
    );
    return dense
        ? Column(
            mainAxisAlignment: MainAxisAlignment.center,
            children: [
              glyph,
              const SizedBox(height: 1),
              FittedBox(fit: BoxFit.scaleDown, child: label),
            ],
          )
        : Row(
            mainAxisAlignment: MainAxisAlignment.center,
            children: [
              glyph,
              const SizedBox(width: 8),
              Flexible(child: label),
            ],
          );
  }

  @override
  Widget build(BuildContext c) {
    final p = _palette(c), screen = MediaQuery.sizeOf(c).width;
    final palette = StarPalette.of(c);
    final nextWidth = math.min(350, screen - 44).clamp(1, 350).toDouble();
    final nextHeight = _dockHeight(c, tabs: tabs.length);
    if (width > 0 &&
        (width != nextWidth || height != nextHeight) &&
        (orbit != null || transfer.isAnimating)) {
      WidgetsBinding.instance.addPostFrameCallback((_) {
        if (mounted && width == nextWidth && height == nextHeight) {
          setState(() => resetVisual(host.selected));
        }
      });
    }
    width = nextWidth;
    height = nextHeight;
    return DragTarget<String>(
      onWillAcceptWithDetails: (d) => _valid(d.data),
      onAcceptWithDetails: (d) => host.addDock(d.data),
      builder: (context, hover, _) => SizedBox(
        width: width,
        height: height,
        child: AnimatedBuilder(
          animation: transfer,
          child: Padding(
            padding: const EdgeInsets.all(1),
            child: ClipRRect(
              borderRadius: BorderRadius.circular(18),
              child: BackdropFilter(
                enabled: !host.catalog.power,
                filter: ui.ImageFilter.blur(sigmaX: 20, sigmaY: 20),
                child: ColoredBox(
                  color: p.surface.withValues(
                    alpha: host.catalog.power ? 1 : .91,
                  ),
                ),
              ),
            ),
          ),
          builder: (c, glass) {
            final shape = plate;
            final glow = hover.isNotEmpty
                ? .24
                : host.dragging
                ? 0.12
                : 0.0;
            return AnimatedContainer(
              duration: Duration(milliseconds: host.still ? 0 : 180),
              decoration: BoxDecoration(
                color: Colors.transparent,
                borderRadius: BorderRadius.circular(19),
                border: Border.all(color: glow > 0 ? p.neutral : p.line),
                boxShadow: [
                  BoxShadow(
                    color: Colors.black.withValues(alpha: p.dark ? .3 : .08),
                    blurRadius: 22,
                    offset: const Offset(0, 8),
                  ),
                  if (glow > 0)
                    BoxShadow(
                      color: p.neutral.withValues(alpha: glow),
                      spreadRadius: 4,
                      blurRadius: 4,
                    ),
                ],
              ),
              child: ClipRRect(
                borderRadius: BorderRadius.circular(19),
                child: Stack(
                  children: [
                    Positioned.fill(child: glass!),
                    Positioned.fromRect(
                      rect: shape.rect,
                      child: Transform.scale(
                        scaleX: shape.scale.width,
                        scaleY: shape.scale.height,
                        child: DecoratedBox(
                          key: const ValueKey('dynamic-plate'),
                          decoration: BoxDecoration(
                            borderRadius: BorderRadius.circular(shape.radius),
                            border: Border.all(
                              color: p.dark
                                  ? const Color(0x2b9eb1c0)
                                  : Color.lerp(p.line, p.neutral, .22)!,
                            ),
                            gradient: LinearGradient(
                              begin: Alignment.topLeft,
                              end: Alignment.bottomRight,
                              colors: p.dark
                                  ? const [Color(0xff335881), Color(0xff213d61)]
                                  : const [
                                      Color(0xff245781),
                                      Color(0xff123556),
                                    ],
                            ),
                          ),
                          child: ClipRRect(
                            borderRadius: BorderRadius.circular(shape.radius),
                            child: CustomPaint(
                              painter: _PlateRing(palette, transfer.value),
                            ),
                          ),
                        ),
                      ),
                    ),
                    for (final id in tabs)
                      Positioned.fromRect(
                        rect: slot(id).rect,
                        child: ExcludeSemantics(
                          child: face(id, shape, palette),
                        ),
                      ),
                    Positioned.fill(
                      left: _dockInset,
                      right: _dockInset,
                      child: IgnorePointer(
                        child: RepaintBoundary(
                          key: orbitArea,
                          child: CustomPaint(
                            key: const ValueKey('dynamic-dock-flight'),
                            painter: host.still ? null : orbit,
                          ),
                        ),
                      ),
                    ),
                    for (final id in tabs)
                      Positioned.fromRect(
                        rect: slot(id).rect,
                        child: Semantics(
                          label: _label(id),
                          button: true,
                          selected: host.selected == id,
                          child: GestureDetector(
                            key: ValueKey('dock-$id'),
                            behavior: HitTestBehavior.opaque,
                            onTap: () => begin(id),
                          ),
                        ),
                      ),
                  ],
                ),
              ),
            );
          },
        ),
      ),
    );
  }
}

class _PlateRing extends CustomPainter {
  const _PlateRing(this.palette, this.progress);
  final StarPalette palette;
  final double progress;

  @override
  void paint(Canvas canvas, Size size) {
    final sweep = math.sin(math.pi * progress);
    final center = size.center(Offset.zero);
    final orbit = Paint()
      ..style = PaintingStyle.stroke
      ..strokeWidth = .85
      ..color = (palette.light ? Colors.white : palette.neutral).withValues(
        alpha: palette.light ? .24 : .35,
      );
    canvas.save();
    canvas.translate(center.dx, center.dy);
    canvas.rotate((-24 + 46 * sweep) * math.pi / 180);
    canvas.drawOval(
      Rect.fromCenter(
        center: Offset.zero,
        width: math.max(12.0, size.width - 48),
        height: math.max(9.0, size.height - 14),
      ),
      orbit,
    );
    canvas.restore();
    final star = Offset(size.width - 18 - 8 * sweep, 9 + 3 * sweep);
    const gold = Color(0xffd6b393);
    canvas.drawCircle(
      star,
      4.6,
      Paint()
        ..color = gold.withValues(alpha: .15)
        ..maskFilter = const MaskFilter.blur(BlurStyle.normal, 2.5),
    );
    canvas.drawCircle(
      star,
      2 + .6 * sweep,
      Paint()..color = gold.withValues(alpha: .9),
    );
  }

  @override
  bool shouldRepaint(_PlateRing old) =>
      old.palette != palette || old.progress != progress;
}
