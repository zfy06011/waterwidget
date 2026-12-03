part of 'star_field.dart';

const _traceBegin = .16, _traceEnd = .90;

/// A pin keeps its clock and intervals when the plugin refreshes its cards.
class _DetailArrival {
  _DetailArrival(this.clock, this.ink, Interval fade)
    : opacity = clock.drive(CurveTween(curve: fade));

  factory _DetailArrival.onRoute(
    Animation<double> clock,
    int index,
    int count, {
    required double lead,
  }) {
    // The first pin has one incoming edge. Later pins have a junction and a branch.
    double edgeTime(int edge) =>
        _traceBegin +
        (_traceEnd - _traceBegin) * (.18 + .80 * edge / (2 * count - 1));
    final landing = edgeTime(2 * index + 1);
    final start = (landing - .13 - lead).clamp(.12, .80);
    return _DetailArrival(
      clock,
      Interval(edgeTime(index == 0 ? 0 : 2 * index - 1), landing),
      Interval(start, math.min(1, start + .30), curve: _curve),
    );
  }

  _DetailArrival.added(Animation<double> clock)
    : this(clock, const Interval(0, 1), const Interval(0, 1, curve: _curve));

  final Animation<double> clock, opacity;
  final Interval ink;
}

typedef _MeasuredPin = ({GlobalKey key, Offset center});

/// Anchors belong to one card or detail page. Layout, including text wrapping
/// and the current number of plugin cards, determines their coordinates.
class _OrbitAnchors {
  final frame = GlobalKey();
  final planet = GlobalKey();
  final title = GlobalKey();
  final end = GlobalKey();
  final _features = <String, GlobalKey>{};
  final _featureTitles = <String, GlobalKey>{};
  GlobalKey feature(String id) => _features.putIfAbsent(id, GlobalKey.new);
  GlobalKey featureTitle(String id) =>
      _featureTitles.putIfAbsent(id, GlobalKey.new);

  Rect? _rect(GlobalKey key, RenderBox root) {
    final box = key.currentContext?.findRenderObject();
    if (box is! RenderBox ||
        !box.attached ||
        !box.hasSize ||
        box.size.isEmpty) {
      return null;
    }
    return box.localToGlobal(Offset.zero, ancestor: root) & box.size;
  }

  _OrbitGeometry? _cache;
  _OrbitGeometry? measure(List<GlobalKey> keys, bool detail) {
    final root = frame.currentContext?.findRenderObject();
    if (root is! RenderBox) return null;
    final body = _rect(planet, root);
    final name = _rect(title, root);
    if (body == null || name == null) return null;
    final anchor = Offset(name.left - 8, name.top + name.height * .57);
    final pins = <_MeasuredPin>[
      for (final key in keys)
        if (_rect(key, root) case final rect?) (key: key, center: rect.center),
    ];
    final cached = _cache;
    if (cached != null &&
        cached.planet == body &&
        cached.title == anchor &&
        listEquals(cached.pins, pins)) {
      return cached;
    }
    return _cache = _OrbitGeometry(body, anchor, pins, detail);
  }
}

class _TraceEdge {
  _TraceEdge(
    Offset a,
    Offset c1,
    Offset c2,
    this.end, {
    this.parent = -1,
    this.junction = false,
  }) : path = Path()
         ..moveTo(a.dx, a.dy)
         ..cubicTo(c1.dx, c1.dy, c2.dx, c2.dy, end.dx, end.dy);
  final Offset end;
  final int parent;
  final bool junction;
  final Path path;
  late final metric = path.computeMetrics().firstOrNull;
}

class _OrbitGeometry {
  _OrbitGeometry(this.planet, this.title, this.pins, bool detail) {
    final center = planet.center;
    final size = planet.width;
    root = _TraceEdge(
      center + Offset(size * .20, -size * .095),
      center + Offset(size * .35, -size * .22),
      title - const Offset(17, 0),
      title,
    );
    if (pins.isEmpty) return;
    final first = pins.first.center;
    if (detail) {
      final origin = center + Offset(-size * .24, size * .27);
      final gap = math.max(16.0, first.dy - origin.dy);
      edges.add(
        _TraceEdge(
          origin,
          origin + Offset(-11, gap * .49),
          first + Offset(-12, -gap * .29),
          first,
        ),
      );
      final spine = math.max(
        7.0,
        pins.map((p) => p.center.dx).reduce(math.min) - 18,
      );
      var previous = first;
      var parent = 0;
      for (final node in pins.skip(1)) {
        final pin = node.center;
        final junction = Offset(spine, pin.dy);
        final dy = math.max(9.0, junction.dy - previous.dy);
        edges.add(
          _TraceEdge(
            previous,
            Offset(spine, previous.dy + math.min(dy * .36, 33)),
            junction - Offset(0, math.min(dy * .24, 23)),
            junction,
            parent: parent,
            junction: true,
          ),
        );
        parent = edges.length - 1;
        edges.add(
          _TraceEdge(
            junction,
            junction + Offset(math.max(3, (pin.dx - spine) * .38), 0),
            pin - const Offset(3, 0),
            pin,
            parent: parent,
          ),
        );
        previous = junction;
      }
    } else {
      final stem = title - const Offset(2, 0);
      edges.add(
        _TraceEdge(
          stem,
          stem + const Offset(-25, 9),
          first + const Offset(-26, -12),
          first,
        ),
      );
      for (var i = 1; i < pins.length; i++) {
        final a = pins[i - 1].center, b = pins[i].center;
        // Approach the final diamond from the left, clear of the entry label.
        final down =
            b.dy - a.dy > 23 &&
            ((b.dx - a.dx).abs() < 75 || i == pins.length - 1);
        final low = math.max(a.dy + 29, b.dy + 10);
        edges.add(
          _TraceEdge(
            a,
            down ? a + const Offset(-13, 14) : Offset(a.dx + 1, low + 2),
            down
                ? Offset(math.min(a.dx, b.dx) - 13, b.dy - 8)
                : Offset(b.dx - 30, low),
            b,
            parent: i - 1,
          ),
        );
      }
    }
  }
  final Rect planet;
  final Offset title;
  final List<_MeasuredPin> pins;
  late final _TraceEdge root;
  final edges = <_TraceEdge>[];
}

class _StarTrace extends StatelessWidget {
  const _StarTrace({
    required this.anchors,
    required this.host,
    required this.id,
    required this.pins,
    required this.progress,
    required this.child,
    this.arrivals,
  });
  final _OrbitAnchors anchors;
  final _StarShellState host;
  final String id;
  final List<GlobalKey> pins;
  final Map<GlobalKey, _DetailArrival>? arrivals;
  final Animation<double> progress;
  bool get detail => arrivals != null;
  final Widget child;

  @override
  Widget build(BuildContext context) => ClipRect(
    key: ValueKey('orbit-${detail ? 'detail' : 'card'}-$id'),
    child: RepaintBoundary(
      child: CustomPaint(
        key: anchors.frame,
        painter: _TracePainter(
          anchors,
          host._scene,
          StarPalette.of(context).tint(id),
          progress,
          pins,
          arrivals,
          host._still || !TickerMode.valuesOf(context).enabled,
        ),
        child: RepaintBoundary(child: child),
      ),
    ),
  );
}

class _TracePainter extends CustomPainter {
  _TracePainter(
    this.anchors,
    this.scene,
    this.tint,
    this.progress,
    this.pins,
    this.arrivals,
    this.still,
  ) : super(
        repaint: Listenable.merge([
          progress,
          if (!still) scene,
          if (arrivals != null) ...arrivals.values.map((a) => a.clock).toSet(),
        ]),
      );
  final _OrbitAnchors anchors;
  final StarScene scene;
  final Color tint;
  final Animation<double> progress;
  final List<GlobalKey> pins;
  final Map<GlobalKey, _DetailArrival>? arrivals;
  bool get detail => arrivals != null;
  final bool still;

  @override
  void paint(Canvas canvas, Size size) {
    final track = anchors.measure(pins, detail);
    if (track == null) return;
    final p = progress.value;
    final ink = Paint()..strokeCap = StrokeCap.round;
    void dot(Offset point, double radius, double opacity) {
      canvas.drawCircle(
        point,
        radius,
        ink
          ..style = PaintingStyle.fill
          ..color = tint.withValues(alpha: opacity),
      );
    }

    void stroke(_TraceEdge edge, double portion, double alpha, double width) {
      final metric = edge.metric;
      if (portion <= 0 || metric == null) return;
      final path = portion >= 1
          ? edge.path
          : metric.extractPath(0, metric.length * portion);
      canvas.drawPath(
        path,
        ink
          ..style = PaintingStyle.stroke
          ..strokeWidth = width
          ..color = tint.withValues(alpha: alpha),
      );
      if (!still && portion < 1) {
        final tip = metric.getTangentForOffset(metric.length * portion);
        if (tip != null) dot(tip.position, 2, .84);
      }
    }

    final rootInk = detail ? ((p - .27) / .39).clamp(0.0, 1.0) : 1.0;
    stroke(track.root, rootInk, .66, 1.1);
    if (rootInk == 1) dot(track.title, 1.8, .86);
    if (track.edges.isEmpty) return;
    final edges = track.edges;
    for (var i = 0; i < edges.length; i++) {
      final edge = edges[i];
      final double portion;
      if (arrivals case final plan?) {
        final node = plan[track.pins[(i + 1) ~/ 2].key]!;
        final ink = node.ink.transform(node.clock.value);
        portion = i == 0
            ? ink
            : (2 * ink - (edge.junction ? 0 : 1)).clamp(0, 1);
      } else {
        final from = const [.16, .52, .77][i];
        final to = i == edges.length - 1 ? 1.0 : const [.51, .80][i];
        portion = ((p - from) / (to - from)).clamp(0, 1);
      }
      stroke(
        edge,
        portion,
        i == 0 ? .72 : (edge.junction ? .40 : .52),
        detail && i == 0 ? 1.5 : 1,
      );
    }
    if (still ||
        p < 1 ||
        (arrivals?.values.any((a) => a.clock.value < 1) ?? false)) {
      return;
    }
    // Follow the selected branch and its actual ancestors. Never jump across rows.
    final time = scene.time / .78 + (detail ? 1.26 : .78);
    final fraction = time % 6.8 / 2.9;
    if (fraction >= 1) return;
    final terminals = [
      for (var i = 0; i < edges.length; i++)
        if (!edges[i].junction) i,
    ];
    var next = terminals[(time ~/ 6.8) % terminals.length];
    final route = <_TraceEdge>[];
    while (next >= 0) {
      route.add(edges[next]);
      next = edges[next].parent;
    }
    final distance = route.fold(0.0, (sum, e) => sum + (e.metric?.length ?? 0));
    var head = distance * Curves.easeInOut.transform(fraction);
    for (final edge in route.reversed) {
      final metric = edge.metric;
      if (metric == null) continue;
      if (head <= metric.length) {
        final point = metric.getTangentForOffset(head)?.position;
        if (point != null) {
          final alpha = .64 * math.sin(math.pi * fraction);
          dot(point, 4.2, alpha * .22);
          dot(point, 1.8, alpha);
        }
        break;
      }
      head -= metric.length;
    }
  }

  @override
  bool? hitTest(Offset position) => false;
  @override
  bool shouldRepaint(_TracePainter old) =>
      old.anchors != anchors ||
      !listEquals(old.pins, pins) ||
      old.arrivals != arrivals ||
      old.tint != tint ||
      old.progress != progress ||
      old.still != still;
}

class _OrbitPin extends StatelessWidget {
  const _OrbitPin(
    this.anchor,
    this.tint, {
    this.primary = false,
    this.diamond = false,
  });
  final GlobalKey anchor;
  final Color tint;
  final bool primary, diamond;

  @override
  Widget build(BuildContext context) => SizedBox.square(
    key: anchor,
    dimension: diamond ? 5 : 6,
    child: Transform.rotate(
      angle: diamond ? math.pi / 4 : 0,
      child: DecoratedBox(
        decoration: BoxDecoration(
          shape: diamond ? BoxShape.rectangle : BoxShape.circle,
          color: primary ? tint : StarPalette.of(context).surface,
          border: Border.all(color: tint.withValues(alpha: .84)),
          boxShadow: [
            BoxShadow(color: tint.withValues(alpha: .12), spreadRadius: 2),
          ],
        ),
      ),
    ),
  );
}
