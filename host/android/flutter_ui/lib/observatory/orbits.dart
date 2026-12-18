part of 'observatory.dart';

class _OrbitTween extends RectTween {
  _OrbitTween({super.begin, super.end, required this.planet});
  final bool planet;
  Offset center(double t) {
    final a = begin!.center, b = end!.center;
    final bend = ((b - a).distance * .18).clamp(9.0, planet ? 46.0 : 22.0);
    return Offset.lerp(a, b, t)!.translate(0, -math.sin(math.pi * t) * bend);
  }

  @override
  Rect? lerp(double t) {
    if (begin == null || end == null) return super.lerp(t);
    final a = begin!, b = end!;
    final wave = math.sin(math.pi * t);
    final scale = 1 + wave * (planet ? .09 : .13);
    return Rect.fromCenter(
      center: center(t),
      width: _mix(a.width, b.width, t) * scale,
      height: _mix(a.height, b.height, t) * scale,
    );
  }
}

class _Shared extends StatelessWidget {
  const _Shared({
    required this.tag,
    required this.child,
    this.planet = false,
    this.atlasFeature = false,
  });
  final String tag;
  final Widget child;
  final bool planet;
  final bool atlasFeature;
  @override
  Widget build(BuildContext c) {
    final title = tag.startsWith('title:');
    final hero = Hero(
      tag: tag,
      curve: Interval(
        0,
        planet || title ? 590 / 610 : 380 / 460,
        curve: _routeEase,
      ),
      createRectTween: (a, b) => title
          ? RectTween(begin: a, end: b)
          : _OrbitTween(begin: a, end: b, planet: planet),
      flightShuttleBuilder: (ctx, flight, direction, source, dest) {
        final from = (source.widget as Hero).child;
        final to = (dest.widget as Hero).child;
        Rect bounds(BuildContext c) {
          final box = c.findRenderObject()! as RenderBox;
          return box.localToGlobal(Offset.zero) & box.size;
        }

        final orbit = title
            ? null
            : _OrbitTween(
                begin: bounds(source),
                end: bounds(dest),
                planet: planet,
              );
        final color = _palette(c).tint(tag.split(':').last.split('/').first);
        Widget fitted(Widget glyph) => FittedBox(
          alignment: title ? Alignment.centerLeft : Alignment.center,
          child: glyph,
        );
        return AnimatedBuilder(
          animation: flight,
          child: TickerMode(
            enabled: false,
            child: planet || title
                ? Stack(
                    fit: StackFit.expand,
                    children: [
                      FadeTransition(
                        opacity: ReverseAnimation(flight),
                        child: fitted(from),
                      ),
                      FadeTransition(opacity: flight, child: fitted(to)),
                    ],
                  )
                : fitted(to),
          ),
          builder: (c, ch) {
            final t = flight.value;
            return CustomPaint(
              key: orbit == null ? null : const ValueKey('shared-element-wake'),
              painter: orbit == null ? null : _HeroWake(orbit, t, color),
              child: Transform.rotate(
                angle: planet ? -math.sin(math.pi * t) * math.pi / 20 : 0,
                child: ch,
              ),
            );
          },
        );
      },
      child: child,
    );
    final route = atlasFeature ? ModalRoute.of(c) : null;
    // The reference flies only the planet and wordmark between home and its atlas.
    final enteringAtlas = route is _SkyRoute && route.page.fromPath == 'stars'
        ? route.routeMotion
        : null;
    final element = enteringAtlas == null
        ? hero
        : AnimatedBuilder(
            animation: enteringAtlas,
            child: hero,
            builder: (context, content) =>
                HeroMode(enabled: enteringAtlas.isCompleted, child: content!),
          );
    return _anchor(
      planet
          ? 'planet'
          : title
          ? 'title'
          : 'pin:$tag',
      element,
    );
  }
}

class _HeroWake extends CustomPainter {
  const _HeroWake(this.orbit, this.progress, this.color);
  final _OrbitTween orbit;
  final double progress;
  final Color color;
  @override
  void paint(Canvas canvas, Size size) {
    final alpha = math.sin(progress * math.pi);
    if (alpha <= 0) return;
    final origin = orbit.center(progress) - size.center(Offset.zero);
    final path = Path();
    for (var sample = 9; sample >= 0; sample--) {
      final point =
          orbit.center(math.max(0, progress - sample * .022)) - origin;
      if (sample == 9) {
        path.moveTo(point.dx, point.dy);
      } else {
        path.lineTo(point.dx, point.dy);
      }
    }
    final ink = Paint()..strokeCap = StrokeCap.round;
    canvas.drawPath(
      path,
      ink
        ..style = PaintingStyle.stroke
        ..strokeWidth = 3
        ..color = color.withValues(alpha: .08 * alpha),
    );
    canvas.drawPath(
      path,
      ink
        ..strokeWidth = .9
        ..color = color.withValues(alpha: .48 * alpha),
    );
    canvas.drawCircle(
      size.center(Offset.zero),
      2.2,
      ink
        ..style = PaintingStyle.fill
        ..color = color.withValues(alpha: .7 * alpha),
    );
  }

  @override
  bool shouldRepaint(_HeroWake old) => true;
}

Widget _anchor(String name, Widget child) => Builder(
  builder: (c) {
    final scope = c.dependOnInheritedWidgetOfExactType<_GraphScope>();
    if (scope == null) return child;
    return KeyedSubtree(
      key: scope.keys.putIfAbsent(name, GlobalKey.new),
      child: child,
    );
  },
);

class _GraphScope extends InheritedWidget {
  const _GraphScope(this.keys, {required super.child});
  final Map<String, GlobalKey> keys;
  @override
  bool updateShouldNotify(_GraphScope old) => old.keys != keys;
}

class _Graph extends StatefulWidget {
  const _Graph({
    required this.host,
    required this.plugin,
    required this.child,
    this.expansion,
  });
  final _ShellState host;
  final StarPlugin plugin;
  final Widget child;
  final Animation<double>? expansion;
  @override
  State<_Graph> createState() => _GraphState();
}

class _GraphState extends State<_Graph> {
  final root = GlobalKey();
  final anchors = <String, GlobalKey>{};
  @override
  Widget build(BuildContext c) => _GraphScope(
    anchors,
    child: Stack(
      children: [
        widget.child,
        Positioned.fill(
          child: IgnorePointer(
            child: RepaintBoundary(
              child: CustomPaint(
                key: root,
                painter: _GraphInk(
                  root,
                  anchors,
                  widget.host,
                  _palette(c).tint(widget.plugin.id),
                  widget.expansion,
                  ModalRoute.of(c)?.animation,
                ),
              ),
            ),
          ),
        ),
      ],
    ),
  );
}

class _GraphInk extends CustomPainter {
  _GraphInk(
    this.root,
    this.anchors,
    this.host,
    this.tint,
    this.expansion,
    this.route,
  ) : super(repaint: Listenable.merge([host.scene, expansion, route]));
  final GlobalKey root;
  final Map<String, GlobalKey> anchors;
  final _ShellState host;
  final Color tint;
  final Animation<double>? expansion, route;
  Offset? _traceStart;
  List<Offset> _tracePins = const [];
  List<ui.PathMetric> _traces = const [];
  @override
  void paint(Canvas c, Size s) {
    final canvas = root.currentContext?.findRenderObject();
    if (canvas is! RenderBox || !canvas.attached || !canvas.hasSize) return;
    final screenY = canvas.localToGlobal(Offset.zero).dy;
    if (screenY + s.height < 0 ||
        screenY > MediaQuery.sizeOf(host.context).height) {
      return;
    }
    Rect? rect(GlobalKey? k) {
      final box = k?.currentContext?.findRenderObject();
      if (box is! RenderBox ||
          !box.attached ||
          !box.hasSize ||
          box.size.isEmpty) {
        return null;
      }
      final offset = canvas.globalToLocal(box.localToGlobal(Offset.zero));
      return offset & box.size;
    }

    final planet = rect(anchors['planet']);
    if (planet == null) return;
    final progress =
        expansion?.value ?? (host.still ? 1.0 : route?.value ?? 1.0);
    if (progress <= .001) return;
    final points = <Offset>[
      for (final e in anchors.entries)
        if (e.key.startsWith('pin:'))
          if (rect(e.value) case final Rect r) r.center,
    ];
    if (points.isEmpty) return;
    final detail = expansion == null;
    final start = detail
        ? planet.center + Offset(-planet.width * .24, planet.height * .27)
        : planet.center + Offset(planet.width * .49, -planet.height * .09);
    if (_traceStart != start || !listEquals(_tracePins, points)) {
      _traceStart = start;
      _tracePins = List.of(points);
      points.sort(
        (a, b) => (a.dy - b.dy).abs() < 8
            ? a.dx.compareTo(b.dx)
            : a.dy.compareTo(b.dy),
      );
      _traces = _buildTraces(start, points);
    }
    c.save();
    c.clipRect(Offset.zero & s);
    final line = Paint()
      ..color = tint.withValues(alpha: host.still ? .12 : .22)
      ..style = PaintingStyle.stroke
      ..strokeWidth = .75;
    final spark = Paint()..color = tint.withValues(alpha: .68);
    for (final (i, trace) in _traces.indexed) {
      final reveal = ((progress - .09) * _traces.length / .89 - i).clamp(
        0.0,
        1.0,
      );
      if (reveal == 0) continue;
      c.drawPath(trace.extractPath(0, trace.length * reveal), line);
      if (!host.still) {
        final u = reveal < 1 ? reveal : (host.scene.time * .14 + i * .29) % 1;
        final point = trace.getTangentForOffset(trace.length * u)?.position;
        if (point != null) c.drawCircle(point, 1.4, spark);
      }
    }
    c.restore();
  }

  List<ui.PathMetric> _buildTraces(Offset start, List<Offset> pins) {
    var previous = start;
    final traces = <ui.PathMetric>[];
    for (final pin in pins) {
      final dy = pin.dy - previous.dy, span = (dy.abs() * .35).clamp(7.0, 38.0);
      final path = Path()..moveTo(previous.dx, previous.dy);
      if (dy.abs() < 12) {
        path.cubicTo(
          previous.dx + (pin.dx - previous.dx) * .32,
          previous.dy + 9,
          pin.dx - (pin.dx - previous.dx) * .3,
          pin.dy + 6,
          pin.dx,
          pin.dy,
        );
      } else {
        path.cubicTo(
          previous.dx - 11,
          previous.dy + span,
          pin.dx - 13,
          pin.dy - span,
          pin.dx,
          pin.dy,
        );
      }
      if (path.computeMetrics().firstOrNull case final ui.PathMetric metric) {
        traces.add(metric);
      }
      previous = pin;
    }
    return traces;
  }

  @override
  bool shouldRepaint(_GraphInk old) =>
      old.tint != tint ||
      old.host != host ||
      old.route != route ||
      old.expansion != expansion;
}

class _Arrival extends StatelessWidget {
  const _Arrival(this.child, this.index, {this.atlas = false});
  final Widget child;
  final int index;
  final bool atlas;
  @override
  Widget build(BuildContext context) {
    final route = ModalRoute.of(context);
    if (route is! _SkyRoute ||
        route.page.initial ||
        route.page.host.still ||
        route.animation == null) {
      return child;
    }
    final duration = route.transitionDuration.inMilliseconds;
    if (duration <= 0) return child;
    return AnimatedBuilder(
      animation: route.animation!,
      child: child,
      builder: (c, ch) {
        final ms = route.animation!.value * duration;
        final t = const Cubic(.2, .8, .2, 1).transform(
          ((ms - math.min(180, 50 + index * 26)) / 280).clamp(0.0, 1.0),
        );
        return Opacity(
          opacity: t,
          child: Transform.translate(
            offset: Offset(0, (atlas ? 3 : 7) * (1 - t)),
            child: ch,
          ),
        );
      },
    );
  }
}

class _RouteHeading extends StatelessWidget {
  const _RouteHeading(this.child);
  final Widget child;
  @override
  Widget build(BuildContext context) {
    final route = ModalRoute.of(context);
    if (route is! _SkyRoute ||
        route.page.initial ||
        route.page.host.still ||
        route.animation == null) {
      return child;
    }
    final source = route.page.fromPath;
    if (source == 'stars' ||
        source?.split('/').first == route.page.address.path.split('/').first) {
      return child;
    }
    return AnimatedBuilder(
      animation: route.animation!,
      child: child,
      builder: (c, content) {
        final ms =
            route.animation!.value * route.transitionDuration.inMilliseconds;
        final t = _routeEase.transform((ms / 260).clamp(0.0, 1.0));
        return Opacity(
          opacity: .5 + .5 * t,
          child: Transform.scale(scale: .98 + .02 * t, child: content),
        );
      },
    );
  }
}
