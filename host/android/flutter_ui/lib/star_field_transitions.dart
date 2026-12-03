part of 'star_field.dart';

const _flightCurve = Cubic(.25, .64, .25, 1);

/// A hero can be laid out in the scroll cache and still be invisible.
bool _flightAnchorVisible(GlobalKey? key, GlobalKey<NavigatorState> navigator) {
  final context = key?.currentContext;
  final box = context?.findRenderObject();
  final frame = navigator.currentContext?.findRenderObject();
  if (context == null ||
      box is! RenderBox ||
      frame is! RenderBox ||
      !box.attached ||
      !frame.attached ||
      !box.hasSize ||
      !frame.hasSize ||
      box.size.isEmpty) {
    return false;
  }
  final center = box.localToGlobal(box.size.center(Offset.zero));
  if (!(frame.localToGlobal(Offset.zero) & frame.size).contains(center)) {
    return false;
  }
  final viewport = Scrollable.maybeOf(context)?.context.findRenderObject();
  return viewport is! RenderBox ||
      !viewport.hasSize ||
      (viewport.localToGlobal(Offset.zero) & viewport.size).contains(center);
}

Rect _heroRect(BuildContext context) {
  final box = context.findRenderObject()! as RenderBox;
  return box.localToGlobal(Offset.zero) & box.size;
}

Offset _flightCenter(Offset from, Offset to, double p, bool orbit) {
  final center = Offset.lerp(from, to, p)!;
  return orbit
      ? center -
            Offset(
              0,
              math.sin(math.pi * p) * math.min(46, (to - from).distance * .22),
            )
      : center;
}

class _OrbitFlightTween extends RectTween {
  _OrbitFlightTween({super.begin, super.end});

  @override
  Rect? lerp(double t) {
    final a = begin, b = end;
    if (a == null || b == null) return super.lerp(t);
    final size = Size.lerp(a.size, b.size, t)!;
    return Rect.fromCenter(
      center: _flightCenter(a.center, b.center, t, true),
      width: size.width,
      height: size.height,
    );
  }
}

class _FlightTrail extends CustomPainter {
  _FlightTrail(
    this.progress,
    this.from,
    this.to,
    this.tint, {
    required this.orbit,
  }) : super(repaint: progress);

  final Animation<double> progress;
  final Offset from, to;
  final Color tint;
  final bool orbit;

  @override
  void paint(Canvas canvas, Size size) {
    final p = progress.value;
    final distance = (to - from).distance;
    if (p <= 0 || p >= 1 || distance < 3) return;
    final reverse = progress.status == AnimationStatus.reverse;
    final span = math.min(orbit ? .27 : .23, (orbit ? 104 : 34) / distance);
    final head = _flightCenter(from, to, p, orbit);
    final fade = math.sin(math.pi * p) * (orbit ? .66 : .48);
    Offset position(double t) =>
        size.center(Offset.zero) +
        _flightCenter(
          from,
          to,
          (p + (reverse ? 1 : -1) * span * t).clamp(0.0, 1.0),
          orbit,
        ) -
        head;
    final pen = Paint()..strokeCap = StrokeCap.round;
    var previous = position(1);
    for (var i = 9; i >= 0; i--) {
      final point = position(i / 10);
      final strength = 1 - i / 10;
      canvas.drawLine(
        previous,
        point,
        pen
          ..color = tint.withValues(alpha: fade * strength)
          ..strokeWidth = (orbit ? 1.5 : 1.05) * strength,
      );
      previous = point;
    }
  }

  @override
  bool shouldRepaint(_FlightTrail previous) =>
      previous.progress != progress ||
      previous.from != from ||
      previous.to != to ||
      previous.tint != tint ||
      previous.orbit != orbit;
}

class _RouteTitle extends StatelessWidget {
  const _RouteTitle({
    super.key,
    required this.tag,
    required this.title,
    required this.style,
    this.maxLines,
    this.trail,
  });

  final Object tag;
  final String title;
  final TextStyle style;
  final int? maxLines;
  final Color? trail;

  @override
  Widget build(BuildContext context) => Hero(
    tag: tag,
    curve: _flightCurve,
    reverseCurve: _flightCurve,
    transitionOnUserGestures: true,
    flightShuttleBuilder: (_, progress, direction, from, to) {
      final pushing = direction == HeroFlightDirection.push;
      final origin = pushing ? from : to;
      final target = pushing ? to : from;
      final start = origin.findAncestorWidgetOfExactType<_RouteTitle>()!;
      final end = target.findAncestorWidgetOfExactType<_RouteTitle>()!;
      final tint = start.trail ?? end.trail;
      return CustomPaint(
        key: ValueKey('title-flight:$title'),
        painter: tint == null
            ? null
            : _FlightTrail(
                progress,
                _heroRect(origin).center,
                _heroRect(target).center,
                tint,
                orbit: false,
              ),
        child: AnimatedBuilder(
          animation: progress,
          builder: (_, _) => Material(
            type: MaterialType.transparency,
            child: Align(
              alignment: Alignment.centerLeft,
              child: Text(
                title,
                maxLines: maxLines,
                overflow: maxLines == null ? null : TextOverflow.ellipsis,
                style: TextStyle.lerp(start.style, end.style, progress.value),
              ),
            ),
          ),
        ),
      );
    },
    child: Material(
      type: MaterialType.transparency,
      child: Text(
        title,
        style: style,
        maxLines: maxLines,
        overflow: maxLines == null ? null : TextOverflow.ellipsis,
      ),
    ),
  );
}

class _DestinationHero extends StatelessWidget {
  const _DestinationHero({required this.child, this.gated = true});
  final Widget child;
  final bool gated;

  @override
  Widget build(BuildContext context) {
    final route = ModalRoute.of(context);
    if (!gated || route is! StarPageRoute) return child;
    return ValueListenableBuilder(
      valueListenable: route._flight,
      child: child,
      builder: (_, enabled, child) => HeroMode(enabled: enabled, child: child!),
    );
  }
}

class _FeatureFlightIcon extends StatelessWidget {
  const _FeatureFlightIcon({required this.anchor, required this.child});
  final GlobalKey? anchor;
  final Widget child;

  @override
  Widget build(BuildContext context) => anchor == null
      ? child
      : Hero(
          tag: ('feature-icon', anchor!),
          curve: _flightCurve,
          reverseCurve: _flightCurve,
          transitionOnUserGestures: true,
          child: Material(type: MaterialType.transparency, child: child),
        );
}

class _RouteArrival extends StatelessWidget {
  const _RouteArrival({
    required this.start,
    required this.child,
    this.enabled = true,
  });
  final double start;
  final Widget child;
  final bool enabled;

  @override
  Widget build(BuildContext context) {
    final route = ModalRoute.of(context);
    if (!enabled || route is! StarPageRoute || route.still) return child;
    final timeline = route.animation!.drive(
      CurveTween(
        curve: Interval(start, math.min(1, start + .55), curve: _curve),
      ),
    );
    return _ArrivalFade(
      opacity: timeline,
      child: SlideTransition(
        position: timeline.drive(
          Tween(begin: const Offset(0, .018), end: Offset.zero),
        ),
        child: child,
      ),
    );
  }
}

/// Keeps invisible controls laid out for trace and Hero measurements.
class _ArrivalFade extends StatefulWidget {
  const _ArrivalFade({super.key, required this.opacity, required this.child});
  final Animation<double> opacity;
  final Widget child;

  @override
  State<_ArrivalFade> createState() => _ArrivalFadeState();
}

class _ArrivalFadeState extends State<_ArrivalFade> {
  late bool _hidden;

  void _watchOpacity() {
    _hidden = widget.opacity.value == 0;
    widget.opacity.addListener(_updateVisibility);
  }

  void _updateVisibility() {
    final hidden = widget.opacity.value == 0;
    if (hidden != _hidden) setState(() => _hidden = hidden);
  }

  @override
  void initState() {
    super.initState();
    _watchOpacity();
  }

  @override
  void didUpdateWidget(_ArrivalFade old) {
    super.didUpdateWidget(old);
    if (old.opacity != widget.opacity) {
      old.opacity.removeListener(_updateVisibility);
      _watchOpacity();
    }
  }

  @override
  void dispose() {
    widget.opacity.removeListener(_updateVisibility);
    super.dispose();
  }

  @override
  Widget build(BuildContext context) => ExcludeFocus(
    excluding: _hidden,
    child: ExcludeSemantics(
      excluding: _hidden,
      child: IgnorePointer(
        ignoring: _hidden,
        child: FadeTransition(opacity: widget.opacity, child: widget.child),
      ),
    ),
  );
}
