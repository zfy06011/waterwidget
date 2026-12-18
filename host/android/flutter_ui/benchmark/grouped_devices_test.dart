import 'dart:io';

import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:flutter_ui/observatory/observatory.dart';

void main() {
  testWidgets('grouped device first viewport', (t) async {
    const route = 'weilai/devices';
    const channel = MethodChannel('waterwidget/archive');
    t.view.physicalSize = const Size(390, 844);
    t.view.devicePixelRatio = 1;
    addTearDown(t.view.resetPhysicalSize);
    addTearDown(t.view.resetDevicePixelRatio);
    final messenger =
        TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger;
    addTearDown(() => messenger.setMockMethodCallHandler(channel, null));
    for (final (count, perLocation) in [(30, 5), (300, 1), (3000, 1)]) {
      final data = {
        'value': '$count',
        'section': '设备',
        'rows': List.generate(
          count,
          (i) => {
            'title': 'WW device $i',
            'note': 'Location ${i ~/ perLocation}',
            'value': '可使用',
            'id': '$i',
          },
        ),
      };
      messenger.setMockMethodCallHandler(
        channel,
        (call) async => switch (call.method) {
          'bootstrap' => {
            'books': [],
            'favorites': [],
            'theme': 'light',
            'reduced': true,
          },
          'catalog' => [
            {
              'id': 'builtin.weilai',
              'title': '蔚来校园',
              'publisher': 'WaterWidget',
              'code': 'EXT',
              'status': '已启用',
            },
          ],
          'dockRead' => '{"order":["stars","mine","$route"]}',
          'observatorySessions' => {
            'weilai': true,
            'owners': {'weilai': 'benchmark'},
          },
          'observatoryFeature' => data,
          _ => null,
        },
      );
      final runs = <int>[];
      var mounted = 0;
      for (var run = 0; run < 5; run++) {
        await t.pumpWidget(const SizedBox());
        await t.pumpWidget(const ObservatoryApp());
        await t.pump();
        await t.pump();
        final target = find.byKey(const ValueKey('dock-$route'));
        final timer = Stopwatch()..start();
        await t.tap(target);
        await t.pump();
        await t.pump();
        await t.pump();
        timer.stop();
        expect(find.text('WW device 0'), findsOneWidget);
        expect(t.takeException(), isNull);
        mounted = find.textContaining('WW device ').evaluate().length;
        if (run > 0) runs.add(timer.elapsedMicroseconds);
      }
      final sorted = runs.toList()..sort();
      stdout.writeln(
        '$count rows / ${count ~/ perLocation} locations | '
        '$mounted mounted | runs_us=$runs | median_us=${(sorted[1] + sorted[2]) / 2}',
      );
    }
    await t.pumpWidget(const SizedBox());
  });
}
