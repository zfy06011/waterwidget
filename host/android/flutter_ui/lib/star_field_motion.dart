import 'dart:math' as math;
import 'dart:ui' as ui;

import 'package:flutter/material.dart';
import 'package:flutter/scheduler.dart';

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
    background: Color(0xfff0f5fa),
    top: Color(0xfff8fbff),
    ink: Color(0xff162b44),
    muted: Color(0xff53667e),
    surface: Color(0xffffffff),
    line: Color(0x3068635c),
    life: Color(0xff006b80),
    door: Color(0xffb68b64),
    neutral: Color(0xff737d85),
    light: true,
  );
  static const night = StarPalette(
    background: Color(0xff0d1625),
    top: Color(0xff172840),
    ink: Color(0xffeef4ff),
    muted: Color(0xffadbed4),
    surface: Color(0xff152337),
    line: Color(0x42b2bdcb),
    life: Color(0xff72daea),
    door: Color(0xffdeae82),
    neutral: Color(0xffbcd1da),
    light: false,
  );
  static StarPalette of(BuildContext context) =>
      Theme.of(context).brightness == Brightness.light ? day : night;

  final Color background, top, ink, muted, surface, line, life, door, neutral;
  final bool light;

  Color get control =>
      light ? const Color(0xff214d79) : const Color(0xffadd5ff);
  Color get onControl => light ? Colors.white : const Color(0xff0d2544);
  Color get selection =>
      light ? const Color(0xffe1edfa) : const Color(0xff304050);

  // Shared controls use neutral colors. Plugin accents are assigned explicitly.
  ColorScheme get controls => ColorScheme.fromSeed(
    seedColor: const Color(0xff586370),
    brightness: light ? Brightness.light : Brightness.dark,
    primary: control,
    onPrimary: onControl,
    primaryContainer: selection,
    onPrimaryContainer: ink,
    secondary: control,
    onSecondary: onControl,
    secondaryContainer: selection,
    onSecondaryContainer: ink,
    surface: surface,
    onSurface: ink,
    onSurfaceVariant: muted,
    outline: light ? const Color(0xff7a818a) : const Color(0xff8391a1),
    outlineVariant: light ? const Color(0xffd6e1ef) : const Color(0xff3b4654),
    surfaceTint: Colors.transparent,
  );

  Color tint(String id) => switch (id) {
    'builtin.water' => life,
    'builtin.door' => door,
    'builtin.weilai' =>
      light ? const Color(0xff826a9a) : const Color(0xffc5addd),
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
  static const double _duration = 195;

  void pulse(int direction, double gain) {
    _moving = false;
    _pulseUntil = elapsed + 440;
    _pulseSpeed = .42 * gain * direction;
  }

  void beginDrag() => _origin = depth;

  void drift(double speed) {
    if (_pulseUntil > elapsed || velocity.abs() > .04) return;
    _driftStart = elapsed;
    _from = depth;
    _to = (depth + speed.sign * .012 * ((speed.abs() - .85) / 2.5).clamp(0, 1))
        .clamp(_origin - .018, _origin + .018);
    _initialVelocity = wake / 20;
    _moving = true;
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

class DockOrbitPainter extends CustomPainter {
  DockOrbitPainter(
    this.animation,
    this.origin,
    this.target,
    this.gap,
    this.color, {
    this.slots = 2,
    this.takeoff,
  }) : super(repaint: animation);
  final Animation<double> animation;
  final double origin, gap;
  final int target;
  final Color color;
  final int slots;
  final Offset? takeoff;

  Offset _center(Size size, double tab) {
    final stride = (size.width + gap) / slots;
    return Offset((stride - gap) / 2 + stride * tab, size.height / 2);
  }

  Offset _control(Offset from, Offset to) => Offset(
    (from.dx + to.dx) / 2,
    (from.dy + to.dy) / 2 - ((from.dx - to.dx).abs() * .12).clamp(22, 34),
  );

  Offset _curve(Offset from, Offset control, Offset to, double u) =>
      from * ((1 - u) * (1 - u)) + control * (2 * (1 - u) * u) + to * (u * u);

  double get progress => Curves.easeOutCubic.transform(animation.value);

  Offset headAt(Size size) {
    final from = takeoff ?? _center(size, origin);
    final to = _center(size, target.toDouble());
    return _curve(from, _control(from, to), to, progress);
  }

  @override
  void paint(Canvas canvas, Size size) {
    final t = animation.value;
    if (t <= 0 || t >= 1) return;
    final from = takeoff ?? _center(size, origin);
    final to = _center(size, target.toDouble());
    final control = _control(from, to);
    Offset curve(double u) => _curve(from, control, to, u);
    final paint = Paint()
      ..color = color.withValues(alpha: .12 * math.sin(math.pi * t))
      ..style = PaintingStyle.stroke;
    final guide = Path()
      ..moveTo(from.dx, from.dy)
      ..quadraticBezierTo(control.dx, control.dy, to.dx, to.dy);
    canvas.drawPath(guide, paint);
    final p = progress;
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
    for (var i = 1; i <= 3; i++) {
      canvas.drawCircle(
        curve(math.max(0, p - i * .045)),
        1.8 - i * .25,
        paint
          ..color = color.withValues(
            alpha: (1 - i * .2) * math.sin(math.pi * t) * .55,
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
      origin != oldDelegate.origin ||
      target != oldDelegate.target ||
      gap != oldDelegate.gap ||
      slots != oldDelegate.slots ||
      takeoff != oldDelegate.takeoff ||
      animation != oldDelegate.animation ||
      color != oldDelegate.color;
}
