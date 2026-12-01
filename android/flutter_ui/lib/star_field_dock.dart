part of 'star_field.dart';

double _dockTravel(double t) =>
    const Cubic(.2, .84, .18, 1).transform(((t - .22) / .56).clamp(0.0, 1.0));

class _StarDock extends StatelessWidget {
  const _StarDock({required this.host});
  final _StarShellState host;

  @override
  Widget build(BuildContext context) {
    final palette = StarPalette.of(context);
    final compact = MediaQuery.sizeOf(context).width <= 365;
    final gap = compact ? 4.0 : 6.0;
    final height = math.max(
      compact ? 50.0 : 54.0,
      MediaQuery.textScalerOf(context).scale(13) * 1.2 + 16,
    );
    return ConstrainedBox(
      constraints: const BoxConstraints(maxWidth: 360),
      child: _Surface(
        padding: const EdgeInsets.all(5),
        child: SizedBox(
          height: height,
          child: LayoutBuilder(
            builder: (context, box) {
              final width = (box.maxWidth - gap) / 2;
              return AnimatedBuilder(
                animation: Listenable.merge([host._dockSlide, host._dockOrbit]),
                builder: (context, _) {
                  final t = host._still ? 1.0 : host._dockSlide.value;
                  final position = host._still
                      ? host._tab.toDouble()
                      : host._markerPosition;
                  final shrink = t < .34
                      ? Curves.easeOut.transform(t / .34)
                      : t < .78
                      ? 1 - Curves.easeInOut.transform((t - .34) / .44)
                      : 0.0;
                  final bounce = t < .34
                      ? 0.0
                      : t < .78
                      ? (1 - shrink)
                      : (1 - (t - .78) / .22).clamp(0.0, 1.0);
                  return Stack(
                    alignment: Alignment.center,
                    children: [
                      Positioned(
                        left: (width + gap) * position,
                        width: width,
                        height: height,
                        child: IgnorePointer(
                          child: Transform.scale(
                            scaleX: 1 - .18 * shrink + .045 * bounce,
                            scaleY: 1 - .22 * shrink + .025 * bounce,
                            child: _DockIndicator(palette, t, 14 + 11 * shrink),
                          ),
                        ),
                      ),
                      for (final (index, label) in const [(0, '星域'), (1, '我的')])
                        Positioned(
                          left: index * (width + gap),
                          width: width,
                          height: height,
                          child: _tab(context, index, label, position, t),
                        ),
                      if (!host._still && host._dockOrbit.isAnimating)
                        Positioned.fill(
                          child: IgnorePointer(
                            child: CustomPaint(
                              painter: DockOrbitPainter(
                                host._dockOrbit,
                                host._ferryFrom,
                                host._dockTarget,
                                gap,
                                host._dockDirection > 0
                                    ? palette.door
                                    : palette.life,
                              ),
                            ),
                          ),
                        ),
                    ],
                  );
                },
              );
            },
          ),
        ),
      ),
    );
  }

  Widget _tab(
    BuildContext context,
    int index,
    String label,
    double position,
    double t,
  ) {
    final selected = index == host._tab;
    final palette = StarPalette.of(context);
    final coverage = (1 - (position - index).abs() * 2).clamp(0.0, 1.0);
    final color = Color.lerp(
      palette.muted,
      palette.light ? Colors.white : palette.ink,
      coverage,
    )!;
    final entering = selected && t < 1;
    final tIcon = (t * 510 / 430).clamp(0.0, 1.0);
    final rotation = tIcon < .62
        ? -13 + 22 * tIcon / .62
        : 9 * (1 - tIcon) / .38;
    final scale = tIcon < .62
        ? .82 + .32 * tIcon / .62
        : 1 + .14 * (1 - tIcon) / .38;
    final tLabel = (t * 510 / 330).clamp(0.0, 1.0);
    return Semantics(
      button: true,
      selected: selected,
      child: InkWell(
        onTap: () => host._switchTab(index),
        splashFactory: NoSplash.splashFactory,
        highlightColor: Colors.transparent,
        borderRadius: BorderRadius.circular(14),
        child: Row(
          mainAxisAlignment: MainAxisAlignment.center,
          children: [
            Transform.rotate(
              angle: entering ? rotation * math.pi / 180 : 0,
              child: Transform.scale(
                scale: entering ? scale : 1,
                child: CustomPaint(
                  size: const Size.square(17),
                  painter: _DockGlyph(index, color),
                ),
              ),
            ),
            const SizedBox(width: 9),
            Flexible(
              child: Transform.translate(
                offset: Offset(0, entering ? 3 * (1 - tLabel) : 0),
                child: Opacity(
                  opacity: entering ? .55 + .45 * tLabel : 1,
                  child: Text(
                    label,
                    style: TextStyle(
                      color: color,
                      fontSize: 13,
                      fontWeight: selected
                          ? FontWeight.w600
                          : FontWeight.normal,
                    ),
                  ),
                ),
              ),
            ),
          ],
        ),
      ),
    );
  }
}

class _DockGlyph extends CustomPainter {
  const _DockGlyph(this.index, this.color);
  final int index;
  final Color color;
  @override
  void paint(Canvas canvas, Size size) {
    final pen = Paint()
      ..color = color
      ..style = PaintingStyle.stroke
      ..strokeCap = StrokeCap.round
      ..strokeWidth = 1.35;
    canvas.translate(size.width / 2, size.height / 2);
    if (index == 0) {
      canvas.drawCircle(Offset.zero, 6.3, pen);
      canvas.rotate(-27 * math.pi / 180);
      canvas.drawOval(
        Rect.fromCenter(center: Offset.zero, width: 18, height: 5),
        pen..strokeWidth = 1,
      );
    } else {
      canvas.drawCircle(const Offset(0, -4.5), 3, pen);
      canvas.drawPath(
        Path()
          ..moveTo(-6, 6.8)
          ..lineTo(-6, 5.4)
          ..quadraticBezierTo(-6, .7, 0, .7)
          ..quadraticBezierTo(6, .7, 6, 5.4)
          ..lineTo(6, 6.8)
          ..close(),
        pen,
      );
    }
  }

  @override
  bool shouldRepaint(_DockGlyph old) =>
      old.index != index || old.color != color;
}

class _DockIndicator extends StatelessWidget {
  const _DockIndicator(this.palette, this.t, this.radius);
  final StarPalette palette;
  final double t, radius;
  @override
  Widget build(BuildContext context) {
    final corners = BorderRadius.circular(radius);
    return DecoratedBox(
      key: const ValueKey('dock-indicator'),
      decoration: BoxDecoration(
        borderRadius: corners,
        border: Border.all(
          color: palette.light
              ? const Color(0x30242a2e)
              : palette.life.withValues(alpha: .18),
        ),
        gradient: LinearGradient(
          begin: Alignment.topLeft,
          end: Alignment.bottomRight,
          colors: palette.light
              ? const [Color(0xff4c555b), Color(0xff343a40)]
              : [
                  palette.life.withValues(alpha: .15),
                  palette.door.withValues(alpha: .12),
                ],
        ),
      ),
      child: ClipRRect(
        borderRadius: corners,
        child: CustomPaint(painter: _DockRing(palette, t)),
      ),
    );
  }
}

class _DockRing extends CustomPainter {
  const _DockRing(this.palette, this.t);
  final StarPalette palette;
  final double t;
  @override
  void paint(Canvas canvas, Size size) {
    final sweep = math.sin(math.pi * t);
    final center = size.center(Offset.zero);
    final orbit = Paint()
      ..style = PaintingStyle.stroke
      ..strokeWidth = .85
      ..color = (palette.light ? Colors.white : palette.life).withValues(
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
    final gold = palette.light ? const Color(0xffd6b393) : palette.life;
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
  bool shouldRepaint(_DockRing old) => old.palette != palette || old.t != t;
}
