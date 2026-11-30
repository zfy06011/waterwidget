import 'dart:math' as math;
import 'dart:ui' as ui;

import 'package:flutter/material.dart';
import 'package:flutter/scheduler.dart';

const _tau = 2 * math.pi;

double _lerp(double a, double b, double t) => a + (b - a) * t;

class StarPalette {
  const StarPalette({
    required this.background,
    required this.top,
    required this.ink,
    required this.muted,
    required this.surface,
    required this.line,
    required this.life,
    required this.door,
    required this.neutral,
    required this.light,
  });

  static const day = StarPalette(
    background: Color(0xfff7f6f3),
    top: Color(0xfffaf9f6),
    ink: Color(0xff2b3035),
    muted: Color(0xff656b71),
    surface: Color(0xfffffefd),
    line: Color(0x3068635c),
    life: Color(0xff4e8f8a),
    door: Color(0xffb68b64),
    neutral: Color(0xff737d85),
    light: true,
  );
  static const night = StarPalette(
    background: Color(0xff0a1015),
    top: Color(0xff142129),
    ink: Color(0xffedf1ed),
    muted: Color(0xff9baeb5),
    surface: Color(0xff111c23),
    line: Color(0x42a4bbc4),
    life: Color(0xff84cdcc),
    door: Color(0xffdeae82),
    neutral: Color(0xffbcd1da),
    light: false,
  );
  static StarPalette of(BuildContext context) =>
      Theme.of(context).brightness == Brightness.light ? day : night;

  final Color background, top, ink, muted, surface, line, life, door, neutral;
  final bool light;

  Color tint(String id) => switch (id) {
    'builtin.water' => life,
    'builtin.door' => door,
    _ => neutral,
  };
}

class StarScene extends ChangeNotifier {
  StarScene(TickerProvider vsync) : _sky = _BackgroundMotion() {
    _ticker = vsync.createTicker(_frame);
  }

  late final Ticker _ticker;
  final _BackgroundMotion _sky;
  final guides = <Object>{};
  Duration _lastFrame = Duration.zero;
  double time = 0;
  bool _running = false;

  void setRunning(bool enabled) {
    if (enabled == _running) return;
    _running = enabled;
    if (enabled) {
      _lastFrame = Duration.zero;
      _ticker.start();
    } else {
      _ticker.stop();
      _sky.settle();
    }
    notifyListeners();
  }

  void _frame(Duration elapsed) {
    final tick = elapsed.inMicroseconds / 1000;
    final prior = _lastFrame.inMicroseconds / 1000;
    _sky.step(tick);
    if (tick - prior < (guides.isEmpty ? 42 : 24)) return;
    time += math.min(.1, (tick - prior) / 1000) * .78;
    _lastFrame = elapsed;
    notifyListeners();
  }

  void pulse(int direction, String intensity) {
    if (!_running) return;
    final gain = intensity == 'soft'
        ? .65
        : intensity == 'vivid'
        ? 1.4
        : 1.0;
    _sky.pulse(direction, gain);
  }

  void startDrag() => _sky.beginDrag();

  void fly(String id, bool entering) {
    if (_running) _sky.fly(id, entering);
  }

  void scroll(double pixelsPerMillisecond) {
    if (_running && pixelsPerMillisecond.abs() > .85) {
      _sky.drift(pixelsPerMillisecond);
    }
  }

  @override
  void dispose() {
    _ticker.dispose();
    _sky.dispose();
    super.dispose();
  }
}

class _BackgroundMotion extends ChangeNotifier {
  double elapsed = 0, depth = 0, velocity = 0, wake = 0;
  double _pulseUntil = 0, _pulseSpeed = 0, _driftStart = 0;
  double _from = 0, _to = 0, _origin = 0, _initialVelocity = 0;
  bool _moving = false;
  double _duration = 195;
  String? _visit;
  double _visitHome = 0;
  bool _traveling = false;

  void pulse(int direction, double gain) {
    _moving = false;
    _traveling = false;
    _pulseUntil = elapsed + 440;
    _pulseSpeed = .42 * gain * direction;
  }

  void beginDrag() => _origin = depth;

  void drift(double speed) {
    if (_traveling || _pulseUntil > elapsed || velocity.abs() > .04) return;
    _visit = null;
    _driftStart = elapsed;
    _duration = 195;
    _from = depth;
    _to = (depth + speed.sign * .012 * ((speed.abs() - .85) / 2.5).clamp(0, 1))
        .clamp(_origin - .018, _origin + .018);
    _initialVelocity = wake / 20;
    _moving = true;
  }

  void fly(String id, bool entering) {
    if (_visit != id) {
      _visit = id;
      _visitHome = entering ? depth : depth - .145;
    }
    _pulseUntil = 0;
    velocity = 0;
    _initialVelocity = wake / 20;
    _from = depth;
    _to = _visitHome + (entering ? .145 : 0);
    _driftStart = elapsed;
    _duration = entering ? 400 : 300;
    _moving = _traveling = true;
  }

  void step(double tick) {
    final dt = ((tick - elapsed) / 1000).clamp(0.0, .05);
    elapsed = tick;
    final wasMoving = _moving || velocity != 0;
    if (_moving) {
      final p = ((tick - _driftStart) / _duration).clamp(0.0, 1.0);
      depth =
          _lerp(_from, _to, p * p * (3 - 2 * p)) +
          _initialVelocity * _duration * p * (1 - p) * (1 - p);
      wake =
          20 *
          ((_to - _from) * 6 * p * (1 - p) / _duration +
              _initialVelocity * (1 - 4 * p + 3 * p * p));
      _moving = p < 1;
      if (!_moving) _traveling = false;
    }
    final remaining = _pulseUntil - tick;
    final target = _pulseSpeed * (remaining / (440 * .47)).clamp(0, 1);
    velocity +=
        (target - velocity) * (1 - math.exp(-dt / (target == 0 ? .155 : .095)));
    if (remaining <= 0 && velocity.abs() < .0018) velocity = 0;
    if (velocity != 0) {
      depth = (depth + velocity * dt) % 1.7;
      wake = velocity * .035;
    }
    if (wasMoving || _moving || velocity != 0) notifyListeners();
  }

  void settle() {
    elapsed = 0;
    _pulseUntil = 0;
    velocity = 0;
    wake = 0;
    _moving = false;
    _traveling = false;
    notifyListeners();
  }
}

class _Seed {
  _Seed(this.value);
  int value;
  double next() {
    value = (1664525 * value + 1013904223) & 0xffffffff;
    return value / 4294967296;
  }
}

class _SkyPoint {
  _SkyPoint(this.u, this.v, this.strength, this.z);
  final double u, v, strength, z;
}

class StarSkyPainter extends CustomPainter {
  StarSkyPainter(this.palette, StarScene scene)
    : _motion = scene._sky,
      super(repaint: scene._sky);
  final StarPalette palette;
  final _BackgroundMotion _motion;
  static final List<_SkyPoint> _points = _buildPoints();

  static List<_SkyPoint> _buildPoints() {
    final random = _Seed(2177), layers = _Seed(8117);
    return List.generate(
      480,
      (_) => _SkyPoint(
        random.next(),
        random.next(),
        random.next(),
        .48 + layers.next() * .98,
      ),
    );
  }

  @override
  void paint(Canvas canvas, Size size) {
    final paint = Paint()..strokeCap = StrokeCap.round;
    final bounds = Offset.zero & size;
    canvas.drawRect(
      bounds,
      paint
        ..shader = ui.Gradient.radial(
          Offset(size.width * .57, size.height * .30),
          size.longestSide * .70,
          [palette.top, palette.background],
        ),
    );
    paint.shader = null;
    final count = (size.width * size.height / 2400).round().clamp(155, 480);
    final wake = _motion.wake, energy = (wake.abs() / .012).clamp(0.0, 1.0);
    for (var i = 0; i < count; i++) {
      final point = _points[i];
      final z = .22 + (point.z - _motion.depth - .22) % 1.70;
      final relative =
          Offset((point.u - .5) * size.width, (point.v - .48) * size.height) *
          point.z;
      final position =
          Offset(size.width * .5, size.height * .48) + relative / z;
      if (!bounds.inflate(32).contains(position)) continue;
      final c = i % 9 == 0
          ? palette.door
          : i % 7 == 0
          ? palette.life
          : palette.neutral;
      final edge = math
          .min(1.0, math.min((z - .22) / .095, (1.92 - z) / .095))
          .clamp(0.0, 1.0);
      final alpha =
          edge *
          math.min(
            .84,
            ((palette.light ? .09 : .12) + point.strength * .27) *
                (1 + .92 * energy),
          ) *
          (palette.light ? .62 : 1);
      final radius =
          (.34 + point.strength * .7) *
          math.min(1.85, point.z / z) *
          (1 + .52 * energy);
      if (wake.abs() > .00012) {
        final previous = math.max(.232, z + wake * (1 + .75 * energy));
        var tail = relative * (1 / previous - 1 / z);
        if (tail.distance > .45) {
          tail *= math.min(1, (6 + 22 * energy) / tail.distance);
          canvas.drawLine(
            position + tail,
            position + tail * .52,
            paint
              ..color = c.withValues(alpha: alpha * (.17 + .06 * energy))
              ..strokeWidth = math.max(.45, radius * .49),
          );
          canvas.drawLine(
            position + tail * .52,
            position,
            paint
              ..color = c.withValues(alpha: alpha * (.52 + .15 * energy))
              ..strokeWidth = math.max(.55, radius * .79),
          );
        }
      }
      canvas.drawCircle(
        position,
        math.max(.3, radius),
        paint..color = c.withValues(alpha: alpha),
      );
      if (point.strength > .976) {
        paint
          ..color = c.withValues(alpha: edge * (.35 + .28 * energy) * .2)
          ..strokeWidth = .6;
        const dx = Offset(2.9, 0), dy = Offset(0, 2.9);
        canvas.drawLine(position - dx, position + dx, paint);
        canvas.drawLine(position - dy, position + dy, paint);
      }
    }
  }

  @override
  bool shouldRepaint(StarSkyPainter oldDelegate) =>
      oldDelegate.palette != palette;
}

class _PlanetPoint {
  _PlanetPoint(_Seed seed)
    : a = seed.next() * _tau,
      r = math.sqrt(seed.next()),
      z = seed.next() * 2 - 1,
      s = .35 + seed.next() * .65,
      v = .35 + seed.next();
  final double a, r, z, s, v;
}

class StarPlanet extends StatelessWidget {
  const StarPlanet({
    super.key,
    required this.id,
    required this.scene,
    required this.morph,
    required this.spread,
    required this.still,
    required this.edge,
  });

  final String id;
  final StarScene scene;
  final Animation<double> morph, spread;
  final bool still;
  final double edge;

  @override
  Widget build(BuildContext context) => RepaintBoundary(
    child: CustomPaint(
      size: Size.square(edge),
      painter: _PlanetPainter(
        id,
        StarPalette.of(context),
        scene,
        morph,
        spread,
        still,
      ),
    ),
  );
}

class _PlanetPainter extends CustomPainter {
  _PlanetPainter(
    this.id,
    this.palette,
    this.scene,
    this.morph,
    this.spread,
    this.still,
  ) : super(repaint: Listenable.merge([if (!still) scene, morph, spread]));

  final String id;
  final StarPalette palette;
  final StarScene scene;
  final Animation<double> morph, spread;
  final bool still;

  static final water = _particles(911),
      door = _particles(3991),
      other = _particles(737);
  static final _engraving = <(String, Color), List<TextPainter>>{};

  void _drawInscription(Canvas canvas, Size size, String text, Color tint) {
    final glyphs = _engraving.putIfAbsent(
      (text, tint),
      () => [
        for (final rune in text.runes)
          TextPainter(
            text: TextSpan(
              text: String.fromCharCode(rune),
              style: TextStyle(
                fontFamily: 'Archive Mono',
                fontSize: 6,
                color: tint.withValues(alpha: .5),
              ),
            ),
            textDirection: TextDirection.ltr,
          )..layout(),
      ],
    );
    final scale = size.width / 120;
    const radius = 47.0;
    final length = glyphs.fold(
      0.0,
      (width, glyph) => width + glyph.width + .85,
    );
    var cursor = -length / 2;
    canvas.save();
    canvas.scale(scale);
    for (final glyph in glyphs) {
      final angle = math.pi / 2 - (cursor + glyph.width / 2) / radius;
      canvas.save();
      canvas.translate(math.cos(angle) * radius, math.sin(angle) * radius - 2);
      canvas.rotate(angle - math.pi / 2);
      glyph.paint(canvas, Offset(-glyph.width / 2, -glyph.height / 2));
      canvas.restore();
      cursor += glyph.width + .85;
    }
    canvas.restore();
  }

  static List<_PlanetPoint> _particles(int key) {
    final seed = _Seed(key);
    return List.generate(100, (_) => _PlanetPoint(seed));
  }

  @override
  void paint(Canvas canvas, Size size) {
    final isWater = id == 'builtin.water';
    final isDoor = id == 'builtin.door';
    final tint = palette.tint(id), neutral = palette.neutral;
    final grains = isWater
        ? water
        : isDoor
        ? door
        : other;
    final m = morph.value, s = spread.value, time = still ? 0.0 : scene.time;
    final shifting = math.pow(math.sin(math.pi * m), 2).toDouble();
    final r =
        math.min(size.width * .295, size.height * .31) *
        (1 + .13 * s + .10 * m);
    final paint = Paint()
      ..strokeCap = StrokeCap.round
      ..strokeJoin = StrokeJoin.round;
    Offset point(double a, double radius, [double flatten = 1]) =>
        Offset(math.cos(a) * radius, math.sin(a) * radius * flatten);
    void line(
      Offset a,
      Offset b,
      double alpha,
      Color color, [
      double width = .7,
    ]) {
      canvas.drawLine(
        a,
        b,
        paint
          ..color = color.withValues(alpha: alpha)
          ..strokeWidth = width,
      );
    }

    void dot(Offset p, double size, double alpha, Color color) {
      canvas.drawCircle(
        p,
        size,
        paint
          ..style = PaintingStyle.fill
          ..color = color.withValues(alpha: alpha),
      );
    }

    void arc(
      double rx,
      double ry,
      double angle,
      double start,
      double length,
      double alpha,
      Color color, [
      double width = .75,
    ]) {
      if (alpha <= 0) return;
      canvas.save();
      canvas.rotate(angle);
      canvas.drawArc(
        Rect.fromCenter(center: Offset.zero, width: rx * 2, height: ry * 2),
        start,
        length,
        false,
        paint
          ..style = PaintingStyle.stroke
          ..color = color.withValues(alpha: alpha)
          ..strokeWidth = width,
      );
      canvas.restore();
    }

    void polygon(
      int sides,
      double radius,
      double angle,
      double alpha,
      Color color, {
      bool fill = false,
    }) {
      if (alpha <= 0) return;
      final path = Path()
        ..addPolygon(
          List.generate(
            sides,
            (index) => point(angle + index * _tau / sides, radius),
          ),
          true,
        );
      if (fill) {
        canvas.drawPath(
          path,
          paint
            ..style = PaintingStyle.fill
            ..color = color.withValues(alpha: alpha * .1),
        );
      }
      canvas.drawPath(
        path,
        paint
          ..style = PaintingStyle.stroke
          ..strokeWidth = 1.2
          ..color = color.withValues(alpha: alpha),
      );
    }

    canvas.save();
    canvas.translate(size.width / 2, size.height / 2);
    canvas.drawCircle(
      Offset.zero,
      r * 1.65,
      paint
        ..shader = ui.Gradient.radial(
          Offset.zero,
          r * 1.65,
          [
            tint.withValues(alpha: .13 + .13 * m + .15 * shifting),
            tint.withValues(alpha: .055 + .035 * m + .075 * shifting),
            tint.withValues(alpha: 0),
          ],
          [0, .45, 1],
        ),
    );
    paint.shader = null;
    for (var i = 0; i < 3; i++) {
      final radius = r * (1.24 + .10 * m);
      arc(
        radius,
        radius,
        0,
        i * _tau / 3 + .16 + m * .42,
        .36 + .2 * m,
        .25 + .2 * m,
        tint,
      );
    }
    for (var i = 0; i < 36; i++) {
      final a = i * _tau / 36 + time * (.018 + .045 * m);
      final base = r * (1.16 + .07 * m);
      line(
        point(a, base),
        point(a, base + (i % 3 == 0 ? 3.3 : 1.5) + 2 * m),
        i % 3 == 0 ? .33 + .27 * m : .15 + .13 * m,
        neutral,
      );
    }
    for (var i = 0; i < grains.length; i++) {
      final p = grains[i];
      final a = isWater ? p.a + time * .17 + p.r * 4.8 : p.a + time * .22 * p.v;
      final original = point(
        a,
        isWater ? p.r * r * 1.15 : r * (.50 + p.r * .62),
        isWater ? .66 : .30,
      );
      final orbit = i % 3;
      final target = point(
        p.a + time * (orbit == 1 ? -.13 : .12) + orbit * _tau / 9,
        r * (.56 + orbit * .20) + (p.r - .5) * r * .14,
        isWater ? .78 : .62,
      );
      final home = Offset(
        original.dx * (1 + .16 * s),
        (original.dy + (isWater ? 0 : original.dx * .22)) * (1 + .24 * s) +
            p.z.sign * s * r * .18,
      );
      dot(
        Offset.lerp(home, target, m)!,
        .36 + p.s * .7 + .28 * shifting,
        (.17 + p.s * .45 + .2 * m + .2 * shifting).clamp(0, 1),
        p.s > .72 ? neutral : tint,
      );
    }
    if (isWater) {
      for (var arm = 0; arm < 3; arm++) {
        final path = Path();
        for (var j = 0; j <= 79; j++) {
          final q = j / 79;
          final home = point(
            q * 5.5 + arm * _tau / 3 + time * .17,
            r * (.08 + q * 1.06),
            .69,
          );
          final target = point(
            q * _tau + arm * _tau / 3 + time * .08,
            r * (.52 + arm * .16 + .035 * math.sin(q * _tau * 3 + time * .33)),
            .83,
          );
          final p = Offset.lerp(home, target, m)!;
          if (j == 0) {
            path.moveTo(p.dx, p.dy);
          } else {
            path.lineTo(p.dx, p.dy);
          }
        }
        canvas.drawPath(
          path,
          paint
            ..style = PaintingStyle.stroke
            ..strokeWidth = .85 + .25 * m
            ..color = (arm == 0 ? tint : neutral).withValues(
              alpha: .64 + .2 * m,
            ),
        );
      }
      arc(
        r * (.22 + .04 * m),
        r * (.22 + .04 * m),
        0,
        0,
        _tau,
        .6 + .22 * m,
        tint,
      );
      for (var j = 0; j < 2; j++) {
        arc(
          r * (.78 + j * .22),
          r * (.38 + j * .11),
          -.48 + .38 * m,
          -1.8,
          3.2,
          .07 + .50 * m,
          j == 0 ? tint : neutral,
        );
      }
      polygon(
        6,
        r * (.048 + .27 * m),
        -math.pi / 6 + time * .08 * m,
        .76 * m,
        tint,
        fill: true,
      );
      polygon(
        6,
        r * (.018 + .155 * m),
        -math.pi / 6 - time * .13 * m,
        .7 * m,
        neutral,
      );
      dot(Offset.zero, 2.1 + 1.4 * m, .9, tint);
    } else {
      for (var j = 0; j < 5; j++) {
        arc(
          r * (.64 + j * .115 + .015 * m),
          r * (.18 + j * .038 + (.28 + j * .022) * m),
          .23 + .57 * m,
          0,
          _tau,
          .31 + j * .065 + .10 * m,
          j.isOdd ? neutral : tint,
          .82 + .16 * m,
        );
      }
      dot(Offset.zero, r * (.39 - .13 * m), 1 - .38 * m, palette.background);
      arc(
        r * (.4 - .09 * m),
        r * (.4 - .09 * m),
        0,
        .1,
        5.1,
        .75 + .1 * m,
        tint,
      );
      polygon(
        8,
        r * (.08 + .33 * m),
        math.pi / 8 + time * .09 * m,
        .95 * m,
        tint,
        fill: true,
      );
      polygon(
        8,
        r * (.03 + .225 * m),
        math.pi / 8 - time * .09 * m,
        .73 * m,
        neutral,
      );
      if (isDoor) {
        line(Offset(0, -r * .125 * m), Offset(0, r * .16 * m), .79 * m, tint);
      }
      dot(Offset.zero, 1.4 + 1.5 * m, .6 + .25 * m, tint);
    }
    for (var j = 0; j < 2; j++) {
      final angle =
          time * .14 + j * math.pi * .56 + .48 * m * (j == 0 ? -1 : 1);
      final rx = r * (1.42 + j * .16 - .1 * m),
          ry = r * (.29 + j * .13 + .25 * m);
      arc(rx, ry, angle, .1, 2.15, .22 + .15 * m, neutral);
      arc(rx, ry, angle, 2.8, 2.9, .14 + .21 * m, tint);
    }
    for (var j = 0; j < 26; j++) {
      final a = j * 2.399 + time * (.12 + .05 * m);
      final d = math.sin(a), view = 1 / (1 - d * .21);
      dot(
        point(a, r * (1.05 + j % 5 * .12 + .05 * m) * view, .52 + .16 * m),
        (.35 + (d + 1) * .34) * view,
        .16 + (d + 1) * .15 + .06 * m,
        neutral,
      );
    }
    if (shifting > .003) {
      arc(
        r * (.35 + .78 * m),
        r * (.35 + .78 * m),
        0,
        -.9,
        3.08,
        .5 * shifting,
        tint,
        1.35,
      );
    }
    if (s > .005) {
      for (var j = 0; j < 3; j++) {
        canvas.save();
        canvas.translate(0, (j - 1) * r * .48 * s);
        final rx = r * (1.03 + j * .14 + .18 * s),
            ry = r * (.28 + j * .045 + .1 * m);
        arc(
          rx,
          ry,
          -.28 + .28 * m,
          0,
          _tau,
          (.30 + j * .09) * s * (1 - .45 * m),
          j == 1 ? neutral : tint,
        );
        canvas.restore();
      }
    }
    if (isWater || isDoor) {
      _drawInscription(
        canvas,
        size,
        isWater ? 'WATER  /  LIFE' : 'DORM  /  ACCESS',
        tint,
      );
    }
    canvas.restore();
  }

  @override
  bool shouldRepaint(_PlanetPainter oldDelegate) =>
      id != oldDelegate.id ||
      palette != oldDelegate.palette ||
      still != oldDelegate.still ||
      morph != oldDelegate.morph ||
      spread != oldDelegate.spread;
}

class StarOrbitPainter extends CustomPainter {
  StarOrbitPainter({
    required this.scene,
    required this.color,
    required this.detail,
    required this.still,
    this.rows = 2,
  }) : super(repaint: still ? null : scene);
  final StarScene scene;
  final Color color;
  final bool detail, still;
  final int rows;

  @override
  void paint(Canvas canvas, Size size) {
    final paint = Paint()
      ..strokeWidth = .75
      ..style = PaintingStyle.stroke;
    final start = Offset(detail ? 19 : size.width / 2, detail ? 14 : 5);
    final targets = detail
        ? [
            for (var i = 0; i < rows; i++)
              Offset(25, (i + .52) * size.height / math.max(1, rows)),
          ]
        : [
            if (rows > 0) Offset(size.width * .23, size.height * .64),
            if (rows > 1) Offset(size.width * .77, size.height * .64),
            Offset(size.width * .5, size.height - 9),
          ];
    for (var i = 0; i < targets.length; i++) {
      final end = targets[i];
      final path = Path()
        ..moveTo(start.dx, start.dy)
        ..cubicTo(
          start.dx,
          _lerp(start.dy, end.dy, .62),
          end.dx,
          end.dy - 12,
          end.dx,
          end.dy,
        );
      canvas.drawPath(path, paint..color = color.withValues(alpha: .22));
      canvas.drawCircle(end, 3, paint..color = color.withValues(alpha: .5));
      final cycle = (scene.time / .78 + i * .18) % 6.8;
      if (!still && cycle < 2.9) {
        final metric = path.computeMetrics().first;
        final p = metric
            .getTangentForOffset(metric.length * cycle / 2.9)
            ?.position;
        if (p != null) {
          canvas.drawCircle(
            p,
            2.1,
            paint
              ..style = PaintingStyle.fill
              ..color = color.withValues(
                alpha: .65 * math.sin(math.pi * cycle / 2.9),
              ),
          );
          paint.style = PaintingStyle.stroke;
        }
      }
    }
  }

  @override
  bool shouldRepaint(StarOrbitPainter oldDelegate) =>
      color != oldDelegate.color ||
      detail != oldDelegate.detail ||
      still != oldDelegate.still ||
      rows != oldDelegate.rows;
}

class DockOrbitPainter extends CustomPainter {
  DockOrbitPainter(this.animation, this.direction, this.color)
    : super(repaint: animation);
  final Animation<double> animation;
  final int direction;
  final Color color;

  @override
  void paint(Canvas canvas, Size size) {
    final t = animation.value;
    if (t <= 0 || t >= 1) return;
    final first = Offset(size.width * .25, size.height * .68);
    final last = Offset(size.width * .75, size.height * .68);
    final from = direction > 0 ? first : last,
        to = direction > 0 ? last : first;
    final control = Offset(
      size.width / 2,
      from.dy - (size.width * .0375).clamp(22, 34),
    );
    Offset curve(double u) =>
        from * ((1 - u) * (1 - u)) + control * (2 * (1 - u) * u) + to * (u * u);
    final paint = Paint()
      ..color = color.withValues(alpha: .12 * math.sin(math.pi * t))
      ..style = PaintingStyle.stroke;
    final guide = Path()
      ..moveTo(from.dx, from.dy)
      ..quadraticBezierTo(control.dx, control.dy, to.dx, to.dy);
    canvas.drawPath(guide, paint);
    final p = 1 - math.pow(1 - t, 3).toDouble();
    final tail = math.max(0.0, p - .22);
    for (var i = 0; i < 18; i++) {
      final u = i / 18;
      canvas.drawCircle(
        curve(_lerp(tail, p, u)),
        .65 + 1.35 * u,
        paint
          ..style = PaintingStyle.fill
          ..color = color.withValues(
            alpha: u * math.sin(math.pi * math.min(1, t * 1.15)) * .48,
          ),
      );
    }
    final head = curve(p);
    canvas.drawCircle(
      head,
      10,
      paint
        ..shader = ui.Gradient.radial(head, 10, [
          color.withValues(alpha: .52 * math.sin(math.pi * t)),
          color.withValues(alpha: 0),
        ]),
    );
    paint.shader = null;
    canvas.save();
    canvas.translate(head.dx, head.dy);
    canvas.rotate(t * math.pi * 2.4);
    canvas.drawOval(
      Rect.fromCenter(center: Offset.zero, width: 14, height: 6),
      paint
        ..style = PaintingStyle.stroke
        ..color = color.withValues(alpha: .72 * math.sin(math.pi * t)),
    );
    canvas.restore();
    if (t > .72) {
      final u = (t - .72) / .28;
      canvas.drawCircle(
        to,
        3 + 18 * (1 - math.pow(1 - u, 3).toDouble()),
        paint..color = color.withValues(alpha: (1 - u) * .38),
      );
    }
  }

  @override
  bool shouldRepaint(DockOrbitPainter oldDelegate) =>
      direction != oldDelegate.direction ||
      animation != oldDelegate.animation ||
      color != oldDelegate.color;
}
