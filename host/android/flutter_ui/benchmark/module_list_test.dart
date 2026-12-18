import 'dart:io';

import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:flutter_ui/observatory/observatory.dart';

void main() {
  testWidgets('isolated module list benchmark', (t) async {
    const channel = MethodChannel('waterwidget/archive');
    t.view.physicalSize = const Size(390, 844);
    t.view.devicePixelRatio = 1;
    final results = <String>[];
    for (final count in [30, 600, 3000]) {
      final data = {
        'loggedIn': true,
        'section': 'Records',
        'value': '$count',
        'rows': List.generate(
          count,
          (i) => {
            'title': 'WW row $i',
            'value': 'Available',
            'note': 'Record detail',
          },
        ),
      };
      TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
          .setMockMethodCallHandler(channel, (call) async {
            return switch (call.method) {
              'bootstrap' => {
                'books': [],
                'favorites': [],
                'theme': 'light',
                'reduced': true,
              },
              'catalog' => [
                {
                  'id': 'builtin.xiqueer',
                  'title': '喜鹊儿',
                  'publisher': 'WaterWidget',
                  'code': 'XQ',
                  'status': '已启用',
                },
              ],
              'dockRead' => '{"order":["stars","mine","xiqueer/messages"]}',
              'observatorySessions' => {
                'xiqueer': true,
                'owners': {'xiqueer': 'benchmark'},
              },
              'observatoryFeature' => data,
              _ => null,
            };
          });
      final runs = <int>[];
      int mounted = 0;
      for (var i = 0; i < 5; i++) {
        await t.pumpWidget(const SizedBox());
        await t.pumpWidget(const ObservatoryApp());
        await t.pump();
        await t.pump();
        final timer = Stopwatch()..start();
        await t.tap(find.byKey(const ValueKey('dock-xiqueer/messages')));
        await t.pump();
        await t.pump();
        await t.pump();
        timer.stop();
        expect(find.text('WW row 0'), findsOneWidget);
        mounted = find
            .textContaining('WW row ', skipOffstage: true)
            .evaluate()
            .length;
        if (i > 0) runs.add(timer.elapsedMicroseconds);
      }
      runs.sort();
      final median = (runs[1] + runs[2]) / 2;
      results.add(
        '$count data rows | $mounted mounted rows | runs_us=$runs | median_us=$median',
      );
    }
    await t.pumpWidget(const SizedBox());
    stdout.writeln(results.join('\n'));
  });
}
