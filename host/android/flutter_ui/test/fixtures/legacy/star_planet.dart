// Historical planet drawing used by the compatibility tests.
import 'dart:math' as math;
import 'dart:ui' as ui;

import 'package:flutter/material.dart';
import 'package:flutter_ui/star_field_motion.dart' show StarPalette, StarScene;

const _tau = 2 * math.pi;

class _Seed {
  _Seed(this.value);
  int value;
  double next() {
    value = (1664525 * value + 1013904223) & 0xffffffff;
    return value / 4294967296;
  }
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
    final ringRadius = size.width * .38;
    arc(
      ringRadius,
      ringRadius * (.58 + .33 * m),
      (-26 + 57 * m) * math.pi / 180,
      0,
      _tau,
      .06 + .12 * s + .07 * m,
      tint,
      .85,
    );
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
        canvas.rotate(-.28 + .28 * m);
        final orbitAngle = time * .32 + j * _tau / 3;
        dot(
          Offset(math.cos(orbitAngle) * rx, math.sin(orbitAngle) * ry),
          1.35,
          .88 * s * (1 - .45 * m),
          neutral,
        );
        canvas.restore();
      }
      for (double y = -r * .72; y < r * .85; y += 7) {
        line(
          Offset(0, y),
          Offset(0, math.min(y + 2, r * .85)),
          .28 * s * (1 - .45 * m),
          tint,
        );
      }
    }
    if (isWater || isDoor) {
      canvas.rotate((-7 + 17 * m) * math.pi / 180);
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
