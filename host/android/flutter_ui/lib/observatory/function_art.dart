part of 'observatory.dart';

class _LedgerLines extends CustomPainter {
  const _LedgerLines(this.ink);
  final Color ink;
  @override
  void paint(Canvas c, Size size) {
    final w = size.width, h = size.height;
    final pen = Paint()
      ..style = PaintingStyle.stroke
      ..strokeWidth = .62;
    pen.shader = LinearGradient(
      colors: [
        ink.withValues(alpha: 0),
        ink.withValues(alpha: .16),
        ink.withValues(alpha: .22),
      ],
      stops: const [0, .58, 1],
    ).createShader(Rect.fromLTWH(w * .44, 0, w * .6, h));
    for (final sign in [-1, 1]) {
      final matrix = Matrix4.translationValues(
        w * .94,
        h * (sign < 0 ? 0.59 : .32),
        0,
      )..rotateZ(sign * .57);
      final lines = Path();
      for (double r = 6; r < w * .76; r += 6.4) {
        lines.addOval(
          Rect.fromCenter(center: Offset.zero, width: r * 2, height: r * 2.88),
        );
      }
      c.drawPath(lines.transform(matrix.storage), pen);
    }
  }

  @override
  bool shouldRepaint(_LedgerLines old) => ink != old.ink;
}

class _ReservoirLines extends CustomPainter {
  const _ReservoirLines(this.dark, this.on);
  final bool dark, on;
  @override
  void paint(Canvas c, Size size) {
    final w = size.width, h = size.height, y = h - (on ? 38 : 18);
    c.drawPath(
      Path()
        ..moveTo(0, y - 12)
        ..quadraticBezierTo(w * .28, y - 12, w, y + 25)
        ..lineTo(w, h)
        ..lineTo(0, h)
        ..close(),
      Paint()..color = Color(dark ? 0xff315569 : 0xffb8d7e0),
    );
    c.drawPath(
      Path()
        ..moveTo(0, y + 25)
        ..quadraticBezierTo(w * .56, y - 26, w, y - 21)
        ..lineTo(w, h)
        ..lineTo(0, h)
        ..close(),
      Paint()..color = Color(dark ? 0xff407185 : 0xff93bcc9),
    );
  }

  @override
  bool shouldRepaint(_ReservoirLines old) => dark != old.dark || on != old.on;
}

class _Appliance extends CustomPainter {
  const _Appliance(this.type, this.busy);
  final String type;
  final bool busy;
  @override
  void paint(Canvas c, Size size) {
    c.scale(size.width / 83, size.height / 99);
    final pen = Paint();
    void block(
      double x,
      double y,
      double w,
      double h,
      double radius,
      int color, {
      Gradient? gradient,
    }) {
      final r = Rect.fromLTWH(x, y, w, h);
      c.drawRRect(
        RRect.fromRectAndRadius(r, Radius.circular(radius)),
        pen
          ..color = Color(color)
          ..shader = gradient?.createShader(r),
      );
    }

    void rim(double x, double y, double radius, Gradient gradient) {
      final rect = Rect.fromCircle(center: Offset(x, y), radius: radius);
      c.drawCircle(
        rect.center,
        radius,
        pen..shader = gradient.createShader(rect),
      );
    }

    const metal = SweepGradient(
      colors: [
        Color(0xffebeeee),
        Color(0xff93999d),
        Color(0xfff1f5f6),
        Color(0xff868b90),
        Color(0xffeef1f1),
        Color(0xffafb3b6),
        Color(0xffebeeee),
      ],
    );
    const window = RadialGradient(
      center: Alignment(.25, .32),
      radius: .84,
      colors: [
        Color(0xff060a0c),
        Color(0xff23292c),
        Color(0xff748189),
        Color(0xff202a30),
      ],
      stops: [.1, .5, .77, .92],
    );
    c.drawOval(
      const Rect.fromLTWH(2, 95, 79, 4.5),
      Paint()
        ..color = const Color(0x77323637)
        ..maskFilter = const MaskFilter.blur(BlurStyle.normal, 2.5),
    );
    block(5, 3, 74, 95, 3, 0x44383939);
    block(4, 1, 75, 95, 3, 0xffbec3c4);
    block(
      4.6,
      1.6,
      73.8,
      93.7,
      3,
      0xffffffff,
      gradient: LinearGradient(
        colors: type == 'DRYER'
            ? const [Color(0xffe7e7e3), Color(0xffb7b9b6)]
            : const [
                Color(0xfffefefe),
                Color(0xfff3f4f4),
                Color(0xffe5e7e7),
                Color(0xffc4caca),
              ],
      ),
    );
    block(
      5,
      2,
      73,
      17,
      2,
      0xfff4f5f5,
      gradient: const LinearGradient(
        begin: Alignment.topCenter,
        end: Alignment.bottomCenter,
        colors: [Color(0xfff7f8f8), Color(0xffe2e5e6)],
      ),
    );
    block(5, 19, 73, .7, 0, 0xffb5baba);
    block(
      8,
      6,
      18,
      5,
      1,
      0xffccd0d1,
      gradient: const LinearGradient(
        begin: Alignment.topCenter,
        end: Alignment.bottomCenter,
        colors: [Color(0xffc8cccd), Color(0xfff9f9f9)],
      ),
    );
    block(8, 11, 18, .6, 0, 0xffb4bbbb);
    block(50, 6, 25, 9, 1, 0xff252a2c);
    block(53, 9, 7, 1.4, .4, busy ? 0xfff8be79 : 0xff98d4bd);
    rim(37, 10.5, 5.6, metal);
    rim(
      37,
      10.5,
      4.3,
      const LinearGradient(
        colors: [Color(0xfff3f5f5), Color(0xffb9bec0)],
        begin: Alignment.topLeft,
        end: Alignment.bottomRight,
      ),
    );
    block(61, 81, 11, 9, 1, 0xffbabfc2);
    block(61.6, 81.6, 9.8, 7.8, 1, 0xffe6e8e8);
    if (type == 'SHOE_WASHER') {
      block(11, 27, 61, 46, 5, 0xff52575b);
      block(14, 30, 55, 40, 4, 0xff20282c, gradient: window);
      return;
    }
    c.drawCircle(
      const Offset(41.5, 54),
      27.5,
      Paint()
        ..color = const Color(0x44111619)
        ..maskFilter = const MaskFilter.blur(BlurStyle.normal, 1.4),
    );
    rim(41.5, 53, 27.3, metal);
    rim(
      41.5,
      53,
      24.5,
      const RadialGradient(
        center: Alignment(-.3, -.72),
        radius: 1,
        colors: [
          Color(0xff636d73),
          Color(0xff22282e),
          Color(0xff0f1214),
          Color(0xff373e44),
        ],
      ),
    );
    rim(41.5, 53, 19.7, window);
    c.save();
    c.clipPath(Path()..addOval(const Rect.fromLTWH(22, 33.5, 39, 39)));
    if (busy) {
      c.drawOval(
        const Rect.fromLTWH(16, 50, 34, 42),
        Paint()..color = const Color(0xff858d91),
      );
      c.drawOval(
        const Rect.fromLTWH(39, 58, 24, 31),
        Paint()..color = const Color(0xff4e5f68),
      );
    }
    c.drawPath(
      Path()
        ..moveTo(20, 30)
        ..lineTo(55, 30)
        ..lineTo(20, 67)
        ..close(),
      Paint()..color = const Color(0x35e4efff),
    );
    c.restore();
  }

  @override
  bool shouldRepaint(_Appliance old) => type != old.type || busy != old.busy;
}

Widget _machine(String type, bool busy, {bool small = false}) {
  if (type == 'WATER_DISPENSER' || type == 'HAIR_DRYER') {
    return SizedBox(
      height: small ? 51 : 99,
      child: Icon(
        type == 'WATER_DISPENSER' ? Icons.water_drop_outlined : Icons.air,
        size: small ? 27 : 48,
      ),
    );
  }
  return CustomPaint(
    size: small ? const Size(43, 51) : const Size(83, 99),
    painter: _Appliance(type, busy),
  );
}
