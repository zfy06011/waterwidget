import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:flutter_ui/archive/archive_entry.dart';
import 'package:flutter_ui/catalog_controller.dart';
import 'package:flutter_ui/star_field.dart';

const water = [
  ArchiveFeature('water.start', '立即取水', ''),
  ArchiveFeature('water.wallet', '钱包与账单', ''),
  ArchiveFeature('water.tasks', '积分任务', ''),
];
const door = [
  ArchiveFeature('door.open', '宿舍开门', ''),
  ArchiveFeature('door.history', '最近记录', ''),
];

Map<String, Object> plugin(
  String id,
  String title,
  List<ArchiveFeature> features,
) => {
  'id': id,
  'title': title,
  'publisher': 'WaterWidget',
  'status': '已内置',
  'code': 'WW',
  'features': [
    for (final f in features)
      {'id': f.id, 'title': f.title, 'description': f.description},
  ],
};

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();
  final messenger =
      TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger;

  tearDown(
    () => messenger.setMockMethodCallHandler(CatalogController.channel, null),
  );

  testWidgets(
    'all seven search destinations read the native business snapshot',
    (tester) async {
      await tester.binding.setSurfaceSize(const Size(390, 812));
      addTearDown(() => tester.binding.setSurfaceSize(null));
      messenger.setMockMethodCallHandler(CatalogController.channel, (
        call,
      ) async {
        if (call.method == 'bootstrap') {
          return {
            'books': [
              plugin('builtin.water', '慧生活', [
                ...water,
                const ArchiveFeature('water.devices', '我的设备', ''),
                const ArchiveFeature('water.account', '账户管理', ''),
              ]),
              plugin('builtin.door', '宿舍门禁', door),
            ],
            'theme': 'light',
            'reduced': true,
            'snapshot': {
              'accountTitle': '测试账户',
              'hasAccount': true,
              'walletBalance': 21.75,
              'points': 56,
              'devices': [
                {'id': 'id', 'name': '测试饮水机', 'selected': true},
              ],
              'door': {
                'bound': true,
                'label': '测试门锁',
                'receipts': [
                  {'status': '未确认', 'elapsedMillis': 1520},
                ],
              },
            },
          };
        }
        if (call.method == 'catalog') return [];
        fail('Unexpected call ${call.method}');
      });
      await tester.pumpWidget(const StarFieldApp());
      await tester.pumpAndSettle();
      for (final (entry, evidence) in const [
        ('立即取水', '准备取水'),
        ('我的设备', '测试饮水机'),
        ('钱包与账单', '¥21.75'),
        ('积分任务', '56 积分'),
        ('账户管理', '测试账户'),
        ('宿舍开门', '测试门锁'),
        ('最近记录', '未确认'),
      ]) {
        await tester.enterText(find.byType(TextField), entry);
        await tester.pumpAndSettle();
        await tester.tap(
          find
              .descendant(of: find.byType(ListTile), matching: find.text(entry))
              .hitTestable(),
        );
        await tester.pumpAndSettle();
        expect(
          find.text(evidence).hitTestable(),
          findsOneWidget,
          reason: entry,
        );
        await tester.tap(find.text('返回').hitTestable());
        await tester.pumpAndSettle();
      }
      expect(tester.takeException(), isNull);
    },
  );

  testWidgets('standard dock switches the page at 82 milliseconds', (
    tester,
  ) async {
    messenger.setMockMethodCallHandler(CatalogController.channel, (call) async {
      if (call.method == 'bootstrap') {
        return {
          'books': [
            plugin('builtin.water', '慧生活', water),
            plugin('builtin.door', '宿舍门禁', door),
          ],
          'theme': 'light',
        };
      }
      if (call.method == 'catalog') return [];
      fail('Unexpected call ${call.method}');
    });
    await tester.pumpWidget(const StarFieldApp());
    await tester.pump();
    await tester.tap(find.text('我的'));
    await tester.pump();
    await tester.pump(const Duration(milliseconds: 81));
    expect(find.text('慧生活').hitTestable(), findsOneWidget);
    await tester.pump(const Duration(milliseconds: 1));
    expect(find.text('我的空间').hitTestable(), findsOneWidget);
    await tester.pump(const Duration(milliseconds: 418));
    expect(tester.takeException(), isNull);
    await tester.pumpWidget(const SizedBox());
  });

  testWidgets(
    'dark library keeps stars and management usable with large text on a narrow screen',
    (tester) async {
      await tester.binding.setSurfaceSize(const Size(320, 720));
      tester.platformDispatcher.textScaleFactorTestValue = 1.8;
      addTearDown(() => tester.binding.setSurfaceSize(null));
      addTearDown(tester.platformDispatcher.clearTextScaleFactorTestValue);
      messenger.setMockMethodCallHandler(CatalogController.channel, (
        call,
      ) async {
        switch (call.method) {
          case 'bootstrap':
            return {
              'books': [
                plugin('builtin.water', '慧生活', water),
                plugin('builtin.door', '宿舍门禁', door),
              ],
              'theme': 'dark',
              'reduced': true,
            };
          case 'catalog':
            return [];
          case 'starPreferences':
            return null;
        }
        fail('Unexpected call ${call.method}');
      });
      await tester.pumpWidget(const StarFieldApp());
      await tester.pumpAndSettle();
      expect(
        Theme.of(tester.element(find.text('慧生活'))).brightness,
        Brightness.dark,
      );
      expect(find.byTooltip('管理插件'), findsOneWidget);
      await tester.tap(find.text('慧生活'));
      await tester.pumpAndSettle();
      expect(find.text('立即取水'), findsOneWidget);
      expect(tester.takeException(), isNull);
    },
  );

  test(
    'each plugin picks two independent shortcuts and leaves empty slots absent',
    () {
      const selected = [
        'builtin.water|water.tasks',
        'builtin.water|water.wallet',
        'builtin.door|door.history',
        'builtin.door|door.open',
        'external|unavailable',
        'external|card',
      ];
      expect(
        starQuickItems('builtin.water', water, selected).map((f) => f.id),
        ['water.tasks', 'water.wallet'],
      );
      expect(starQuickItems('builtin.door', door, selected).map((f) => f.id), [
        'door.history',
        'door.open',
      ]);
      expect(
        starQuickItems('external', const [
          ArchiveFeature('card', '状态', ''),
        ], selected).map((f) => f.id),
        ['card'],
      );
    },
  );

  test(
    'migration keeps the first two available entries for each plugin',
    () async {
      Map? saved;
      messenger.setMockMethodCallHandler(CatalogController.channel, (
        call,
      ) async {
        switch (call.method) {
          case 'bootstrap':
            return {
              'books': [
                plugin('builtin.water', '慧生活', water),
                plugin('builtin.door', '宿舍门禁', door),
              ],
              'favorites': [
                'builtin.water',
                'builtin.water|old',
                'builtin.water|water.tasks',
                'builtin.door|door.history',
                'builtin.door|door.open',
                'builtin.water|water.start',
              ],
            };
          case 'catalog':
            return [];
          case 'starPreferences':
            saved = call.arguments as Map;
            return null;
        }
        fail('Unexpected call ${call.method}');
      });
      final model = CatalogController(starMode: true);
      addTearDown(model.dispose);
      await model.refresh();
      expect(model.expanded, isEmpty);
      expect(model.shortcuts, [
        'builtin.water|water.tasks',
        'builtin.water|water.start',
        'builtin.door|door.history',
        'builtin.door|door.open',
      ]);
      expect(
        await model.toggleShortcut('builtin.water', 'water.wallet'),
        isFalse,
      );
      await model.toggleExpanded('builtin.door');
      expect(saved!['expanded'], ['builtin.door']);
    },
  );

  testWidgets(
    'collapsed library, details, tab, native stop, and restored shortcuts',
    (tester) async {
      await tester.binding.setSurfaceSize(const Size(390, 812));
      addTearDown(() => tester.binding.setSurfaceSize(null));
      final actions = <Map>[];
      List? expanded;
      messenger.setMockMethodCallHandler(CatalogController.channel, (
        call,
      ) async {
        switch (call.method) {
          case 'bootstrap':
            return {
              'books': [
                plugin('builtin.water', '慧生活', water),
                plugin('builtin.door', '宿舍门禁', door),
              ],
              'reduced': true,
              'theme': 'light',
              'starExpanded': expanded,
              'snapshot': {
                'accountTitle': '示例测试账户',
                'session': {'device': '测试饮水机', 'starting': false},
              },
            };
          case 'catalog':
            return [];
          case 'starPreferences':
            expanded = (call.arguments as Map)['expanded'] as List;
            return null;
          case 'starAction':
            actions.add(call.arguments as Map);
            return null;
        }
        fail('Unexpected call ${call.method}');
      });
      await tester.pumpWidget(const StarFieldApp());
      await tester.pumpAndSettle();
      expect(find.text('立即取水'), findsNothing);
      await tester.tap(find.text('慧生活'));
      await tester.pumpAndSettle();
      expect(find.text('立即取水'), findsOneWidget);
      await tester.tap(find.text('立即取水'));
      await tester.pumpAndSettle();
      expect(find.text('正在取水'), findsWidgets);
      final stop = find.byKey(const ValueKey('global-stop-water'));
      await tester.tap(stop);
      await tester.pumpAndSettle();
      expect(actions.single['action'], 'stopWater');
      await tester.tap(find.text('我的'));
      await tester.pumpAndSettle();
      expect(find.text('我的空间'), findsOneWidget);
      expect(stop, findsOneWidget);
      await tester.tap(find.text('星域'));
      await tester.pumpAndSettle();
      expect(find.text('立即取水'), findsOneWidget);
      await tester.pumpWidget(const SizedBox());
      await tester.pumpWidget(const StarFieldApp());
      await tester.pumpAndSettle();
      expect(find.text('立即取水'), findsOneWidget);
      expect(tester.takeException(), isNull);
    },
  );
}
