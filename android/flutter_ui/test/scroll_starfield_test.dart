import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:flutter_ui/archive/scroll_starfield.dart';

void main() {
  group('ScrollStarfieldSimulation', () {
    test('scroll velocity accelerates particles and reverse scroll reverses flow', () {
      final simulation = ScrollStarfieldSimulation(count: 48, seed: 7);
      expect(simulation.particleCount, 48);
      expect(simulation.speed, 0);

      simulation.addScrollDelta(5, elapsedSeconds: 1 / 60);
      final slowTarget = simulation.targetSpeed;
      simulation.addScrollDelta(32, elapsedSeconds: 1 / 60);

      expect(simulation.targetSpeed, greaterThan(slowTarget));
      expect(simulation.targetSpeed, lessThanOrEqualTo(1.65));
      expect(simulation.direction, 1);

      simulation.advance(1 / 60);
      expect(simulation.speed, greaterThan(0));

      simulation.addScrollDelta(-24, elapsedSeconds: 1 / 60);
      expect(simulation.direction, -1);
      expect(simulation.targetSpeed, greaterThan(0));

      simulation.release();
      for (var i = 0; i < 120; i++) {
        simulation.advance(1 / 60);
      }
      expect(simulation.isSettled, isTrue);
      expect(simulation.speed, 0);
      simulation.dispose();
    });

    test('idle simulation remains still until a scroll impulse arrives', () {
      final simulation = ScrollStarfieldSimulation(count: 32, seed: 11);
      for (var i = 0; i < 30; i++) {
        simulation.advance(1 / 60);
      }
      expect(simulation.speed, 0);
      expect(simulation.isSettled, isTrue);
      simulation.dispose();
    });
  });

  testWidgets('starfield does not intercept vertical list scrolling', (
    tester,
  ) async {
    final controller = ScrollController();
    addTearDown(controller.dispose);

    await tester.pumpWidget(
      MaterialApp(
        home: Scaffold(
          body: ScrollReactiveStarfield(
            child: ListView.builder(
              controller: controller,
              itemCount: 40,
              itemBuilder: (context, index) => SizedBox(
                height: 72,
                child: Center(child: Text('Plugin $index')),
              ),
            ),
          ),
        ),
      ),
    );

    await tester.drag(find.byType(ListView), const Offset(0, -420));
    await tester.pumpAndSettle(const Duration(milliseconds: 16));

    expect(controller.offset, greaterThan(0));
    expect(find.byKey(const ValueKey('scroll-reactive-starfield')), findsOneWidget);
    expect(tester.takeException(), isNull);
  });
}
