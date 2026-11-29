import 'dart:math' as math;

import 'package:flutter/material.dart';
import 'package:flutter/scheduler.dart';

/// A small canvas starfield that accelerates with vertical scroll velocity.
///
/// The particle field is static at rest. A ticker is started only while a
/// scroll impulse is active and stops after the velocity has decayed.
class ScrollReactiveStarfield extends StatefulWidget {
  const ScrollReactiveStarfield({
    super.key,
    required this.child,
    this.enabled = true,
    this.color,
    this.opacity = .12,
  });

  final Widget child;
  final bool enabled;
  final Color? color;
  final double opacity;

  @override
  State<ScrollReactiveStarfield> createState() =>
      _ScrollReactiveStarfieldState();
}

class _ScrollReactiveStarfieldState extends State<ScrollReactiveStarfield>
    with SingleTickerProviderStateMixin {
  late final ScrollStarfieldSimulation _simulation;
  late final Ticker _ticker = createTicker(_tick);
  final Stopwatch _clock = Stopwatch()..start();
  int? _lastScrollMicros;
  Duration? _lastFrame;

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    if (_simulationInitialized) return;
    final width = MediaQuery.sizeOf(context).width;
    final count = width < 600 ? 112 : 168;
    _simulation = ScrollStarfieldSimulation(count: count, seed: 23);
    _simulationInitialized = true;
  }

  bool _simulationInitialized = false;

  @override
  void didUpdateWidget(covariant ScrollReactiveStarfield oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.enabled && !widget.enabled) {
      _ticker.stop();
      _lastFrame = null;
      _lastScrollMicros = null;
      _simulation.halt();
    }
  }

  bool _onScroll(ScrollNotification notification) {
    if (!widget.enabled || notification.metrics.axis != Axis.vertical) {
      return false;
    }

    if (notification is ScrollUpdateNotification) {
      final delta = notification.scrollDelta ?? 0;
      if (delta.abs() > .05) {
        final now = _clock.elapsedMicroseconds;
        final previous = _lastScrollMicros;
        final elapsedSeconds = previous == null
            ? 1 / 60
            : ((now - previous) / 1000000).clamp(1 / 120, .08).toDouble();
        _lastScrollMicros = now;
        _simulation.addScrollDelta(
          delta,
          elapsedSeconds: elapsedSeconds,
        );
        if (!_ticker.isActive) {
          _lastFrame = null;
          _ticker.start();
        }
      }
    } else if (notification is ScrollEndNotification) {
      _lastScrollMicros = null;
      _simulation.release();
    }
    return false;
  }

  void _tick(Duration elapsed) {
    final previous = _lastFrame;
    final deltaSeconds = previous == null
        ? 1 / 60
        : ((elapsed - previous).inMicroseconds / 1000000)
              .clamp(0.0, .05)
              .toDouble();
    _lastFrame = elapsed;
    _simulation.advance(deltaSeconds);
    if (_simulation.isSettled) {
      _ticker.stop();
      _lastFrame = null;
    }
  }

  @override
  Widget build(BuildContext context) {
    final color = widget.color ?? Theme.of(context).colorScheme.onSurface;
    return NotificationListener<ScrollNotification>(
      onNotification: _onScroll,
      child: Stack(
        fit: StackFit.expand,
        children: [
          Positioned.fill(
            child: IgnorePointer(
              child: ExcludeSemantics(
                child: RepaintBoundary(
                  child: CustomPaint(
                    key: const ValueKey('scroll-reactive-starfield'),
                    painter: _StarfieldPainter(
                      simulation: _simulation,
                      color: color,
                      opacity: widget.opacity,
                    ),
                    child: const SizedBox.expand(),
                  ),
                ),
              ),
            ),
          ),
          widget.child,
        ],
      ),
    );
  }

  @override
  void dispose() {
    _ticker.dispose();
    if (_simulationInitialized) _simulation.dispose();
    super.dispose();
  }
}

/// Exposed so the velocity response and decay can be tested without a frame
/// scheduler or a physical device.
@visibleForTesting
class ScrollStarfieldSimulation extends ChangeNotifier {
  ScrollStarfieldSimulation({int count = 112, int seed = 23})
    : _random = math.Random(seed) {
    for (var i = 0; i < count; i++) {
      _particles.add(_newParticle());
    }
  }

  final math.Random _random;
  final List<_StarParticle> _particles = [];
  double speed = 0;
  double targetSpeed = 0;
  double direction = 1;

  int get particleCount => _particles.length;
  bool get isSettled => targetSpeed == 0 && speed < .008;

  _StarParticle _newParticle() => _StarParticle(
    x: _random.nextDouble(),
    y: _random.nextDouble(),
    depth: .08 + _random.nextDouble() * .9,
    radius: .45 + _random.nextDouble() * .8,
  );

  void addScrollDelta(
    double delta, {
    required double elapsedSeconds,
  }) {
    if (!delta.isFinite || delta.abs() < .001) return;
    direction = delta.isNegative ? -1 : 1;
    final safeElapsed = elapsedSeconds.clamp(1 / 120, .08).toDouble();
    final velocity = delta.abs() / safeElapsed;
    targetSpeed = (.12 + velocity / 1900).clamp(.12, 1.65).toDouble();
  }

  void release() {
    targetSpeed = 0;
  }

  void advance(double deltaSeconds) {
    final dt = deltaSeconds.clamp(0.0, .05).toDouble();
    if (dt == 0) return;

    final response = 1 - math.exp(-dt * 8.5);
    speed += (targetSpeed - speed) * response;
    if (targetSpeed == 0 && speed < .008) speed = 0;

    if (speed > 0) {
      for (final particle in _particles) {
        final depth = 1 - particle.depth;
        final radial = dt * speed * (.12 + depth * .58) * direction;
        particle.x += (particle.x - .5) * radial;
        particle.y += (particle.y - .5) * radial;
        particle.depth -= dt * speed * .11 * direction;

        if (particle.x < -.12 ||
            particle.x > 1.12 ||
            particle.y < -.12 ||
            particle.y > 1.12 ||
            particle.depth < .035 ||
            particle.depth > .985) {
          _resetParticle(particle);
        }
      }
    }
    notifyListeners();
  }

  void _resetParticle(_StarParticle particle) {
    if (direction < 0) {
      final left = _random.nextBool();
      final top = _random.nextBool();
      particle.x = left
          ? _random.nextDouble() * .16
          : .84 + _random.nextDouble() * .16;
      particle.y = top
          ? _random.nextDouble() * .16
          : .84 + _random.nextDouble() * .16;
    } else {
      particle.x = .34 + _random.nextDouble() * .32;
      particle.y = .34 + _random.nextDouble() * .32;
    }
    particle.depth = .82 + _random.nextDouble() * .17;
    particle.radius = .45 + _random.nextDouble() * .8;
  }

  void halt() {
    speed = 0;
    targetSpeed = 0;
    notifyListeners();
  }
}

class _StarParticle {
  _StarParticle({
    required this.x,
    required this.y,
    required this.depth,
    required this.radius,
  });

  double x;
  double y;
  double depth;
  double radius;
}

class _StarfieldPainter extends CustomPainter {
  _StarfieldPainter({
    required this.simulation,
    required this.color,
    required this.opacity,
  }) : super(repaint: simulation);

  final ScrollStarfieldSimulation simulation;
  final Color color;
  final double opacity;

  @override
  void paint(Canvas canvas, Size size) {
    if (size.isEmpty) return;
    final center = Offset(size.width / 2, size.height / 2);
    final dot = Paint()..style = PaintingStyle.fill;
    final trail = Paint()
      ..style = PaintingStyle.stroke
      ..strokeCap = StrokeCap.round;
    final speed = simulation.speed;
    final direction = simulation.direction;

    for (final particle in simulation._particles) {
      final depth = (1 - particle.depth).clamp(0.0, 1.0).toDouble();
      final point = Offset(
        particle.x * size.width,
        particle.y * size.height,
      );
      final alpha = (opacity * (.42 + depth * .58)).clamp(0.0, .22).toDouble();
      final radius = particle.radius * (.62 + depth * .68);

      if (speed > .16) {
        final radial = point - center;
        final distance = radial.distance;
        if (distance > 2) {
          final length = (speed * (1.5 + depth * 7))
              .clamp(.8, 14.0)
              .toDouble();
          final tail = point - radial / distance * length * direction;
          trail
            ..color = color.withValues(alpha: alpha * .62)
            ..strokeWidth = .45 + depth * .55;
          canvas.drawLine(tail, point, trail);
        }
      }

      dot.color = color.withValues(alpha: alpha);
      canvas.drawCircle(point, radius, dot);
    }
  }

  @override
  bool shouldRepaint(covariant _StarfieldPainter oldDelegate) =>
      simulation != oldDelegate.simulation ||
      color != oldDelegate.color ||
      opacity != oldDelegate.opacity;
}
