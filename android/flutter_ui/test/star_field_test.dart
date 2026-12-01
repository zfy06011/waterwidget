import 'dart:async';

import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter/rendering.dart' show RenderCustomPaint;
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
      final settingActions = <String>[];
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
              'hasAppToken': true,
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
        if (call.method == 'starAction') {
          settingActions.add((call.arguments as Map)['action'] as String);
          return null;
        }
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
        final setting = {'立即取水': '水量估算设置', '积分任务': '自动积分任务设置'}[entry];
        if (setting != null) {
          final row = find.text(setting);
          await tester.ensureVisible(row);
          await tester.tap(row);
          await tester.pumpAndSettle();
          await tester.ensureVisible(find.text('返回'));
        }
        await tester.tap(find.text('返回').hitTestable());
        await tester.pumpAndSettle();
      }
      expect(settingActions, ['waterEstimate', 'autoTasks']);
      expect(tester.takeException(), isNull);
    },
  );

  testWidgets(
    'expired water login hides start and wallet actions but keeps the active stop control',
    (tester) async {
      final actions = <String>[];
      messenger.setMockMethodCallHandler(CatalogController.channel, (
        call,
      ) async {
        if (call.method == 'bootstrap') {
          return {
            'books': [plugin('builtin.water', '慧生活', water)],
            'reduced': true,
            'snapshot': {
              'hasAccount': true,
              'hasAppToken': false,
              'waterLoginExpired': true,
              'walletBalance': 42.0,
              'pendingRecharge': true,
            },
          };
        }
        if (call.method == 'catalog') return [];
        if (call.method == 'starAction') {
          actions.add((call.arguments as Map)['action'] as String);
          return null;
        }
        fail('Unexpected call ${call.method}');
      });
      await tester.pumpWidget(const StarFieldApp());
      await tester.pumpAndSettle();
      for (final (page, removed) in [('立即取水', '开始取水'), ('钱包与账单', '查看充值进度')]) {
        await tester.enterText(find.byType(TextField), page);
        await tester.pumpAndSettle();
        await tester.tap(
          find
              .descendant(of: find.byType(ListTile), matching: find.text(page))
              .hitTestable(),
        );
        await tester.pumpAndSettle();
        expect(find.text(removed), findsNothing);
        expect(find.text('¥42.00'), findsNothing);
        await tester.tap(find.text('重新登录用水账户').hitTestable());
        await tester.pumpAndSettle();
        await tester.tap(find.text('返回').hitTestable());
        await tester.pumpAndSettle();
      }
      expect(actions, ['login', 'login']);
      await messenger.handlePlatformMessage(
        CatalogController.channel.name,
        CatalogController.channel.codec.encodeMethodCall(
          const MethodCall('starSnapshot', {
            'hasAppToken': false,
            'waterLoginExpired': true,
            'session': {'device': '测试饮水设备'},
          }),
        ),
        (_) {},
      );
      await tester.pumpAndSettle();
      expect(find.byKey(const ValueKey('global-stop-water')), findsOneWidget);
    },
  );

  testWidgets('wallet with only a points account offers water login', (
    tester,
  ) async {
    final actions = <String>[];
    messenger.setMockMethodCallHandler(CatalogController.channel, (call) async {
      if (call.method == 'bootstrap') {
        return {
          'books': [plugin('builtin.water', '慧生活', water)],
          'reduced': true,
          'snapshot': {'hasAccount': true, 'hasAppToken': false},
        };
      }
      if (call.method == 'catalog') return [];
      if (call.method == 'starAction') {
        actions.add((call.arguments as Map)['action'] as String);
        return null;
      }
      fail('Unexpected call ${call.method}');
    });
    await tester.pumpWidget(const StarFieldApp());
    await tester.pumpAndSettle();
    await tester.enterText(find.byType(TextField), '钱包');
    await tester.pumpAndSettle();
    await tester.tap(find.text('钱包与账单').hitTestable());
    await tester.pumpAndSettle();
    expect(find.text('请先完成用水登录'), findsOneWidget);
    expect(find.text('钱包与充值'), findsNothing);
    await tester.tap(find.text('用水登录').hitTestable());
    await tester.pumpAndSettle();
    expect(actions, ['login']);
  });

  testWidgets(
    'tracks end at the laid-out pins on both wide and stacked shortcuts',
    (tester) async {
      messenger.setMockMethodCallHandler(CatalogController.channel, (
        call,
      ) async {
        if (call.method == 'bootstrap') {
          return {
            'books': [
              plugin('builtin.water', '慧生活', [
                ...water,
                const ArchiveFeature(
                  'water.devices',
                  '我的设备',
                  '很长的设备说明，用来检查大字号换行后下一个节点的位置',
                ),
              ]),
            ],
            'starExpanded': ['builtin.water'],
            'reduced': true,
          };
        }
        if (call.method == 'catalog') return [];
        return null;
      });
      addTearDown(() => tester.binding.setSurfaceSize(null));
      addTearDown(tester.platformDispatcher.clearTextScaleFactorTestValue);
      Future<void> checkPins(String kind, int count) async {
        final trace = find.byKey(ValueKey('orbit-$kind-builtin.water'));
        final layer = find
            .descendant(of: trace, matching: find.byType(CustomPaint))
            .first;
        final surface = tester.renderObject<RenderCustomPaint>(layer);
        final canvas = TestRecordingCanvas();
        surface.painter!.paint(canvas, surface.size);
        final ends = <Offset>[];
        for (final draw in canvas.invocations.map(
          (record) => record.invocation,
        )) {
          if (draw.memberName != #drawPath) continue;
          final path = draw.positionalArguments.first as Path;
          final metric = path.computeMetrics().first;
          ends.add(
            surface.localToGlobal(
              metric.getTangentForOffset(metric.length)!.position,
            ),
          );
        }
        final pins = find.descendant(
          of: trace,
          matching: find.byWidgetPredicate(
            (w) =>
                w is SizedBox &&
                w.key is GlobalKey &&
                w.width == w.height &&
                (w.width == 5 || w.width == 6),
          ),
        );
        expect(pins, findsNWidgets(count));
        for (var i = 0; i < count; i++) {
          final center = tester.getCenter(pins.at(i));
          expect(
            ends.any((point) => (point - center).distance < .15),
            isTrue,
            reason: '$kind pin $i must terminate on its own control',
          );
        }
        expect(ends.length, kind == 'card' ? 1 + count : 2 * count);
      }

      for (final (width, fontScale) in [(390.0, 1.0), (320.0, 1.6)]) {
        await tester.binding.setSurfaceSize(Size(width, 812));
        tester.platformDispatcher.textScaleFactorTestValue = fontScale;
        await tester.pumpWidget(const StarFieldApp());
        await tester.pumpAndSettle();
        await checkPins('card', 3);
        final enter = find.textContaining('查看全部 4');
        await tester.ensureVisible(enter);
        await tester.tap(enter);
        await tester.pumpAndSettle();
        await checkPins('detail', 5);
        await tester.ensureVisible(find.text('用水登录'));
        await checkPins('detail', 5);
        expect(tester.takeException(), isNull);
        await tester.pumpWidget(const SizedBox());
      }
    },
  );

  testWidgets(
    'optional plugin account opens only its own page and reloads cards on return',
    (tester) async {
      var loginCalls = 0, watches = 0, hasLogin = true;
      messenger.setMockMethodCallHandler(CatalogController.channel, (
        call,
      ) async {
        switch (call.method) {
          case 'bootstrap':
            return {
              'books': [],
              'reduced': true,
              'starExpanded': ['third'],
            };
          case 'catalog':
            return [
              {...plugin('third', '测试插件', []), 'hasLogin': hasLogin},
            ];
          case 'starCards':
            return [
              {'id': 'only', 'title': '单张卡片', 'description': ''},
            ];
          case 'watch':
            if ((call.arguments as Map)['id'] == 'third') {
              watches++;
              await messenger.handlePlatformMessage(
                CatalogController.channel.name,
                const StandardMethodCodec().encodeMethodCall(
                  MethodCall('cards', {
                    'id': 'third',
                    'features': [
                      {
                        'id': 'only',
                        'title': hasLogin && loginCalls > 0 ? '登录后的卡片' : '单张卡片',
                      },
                    ],
                  }),
                ),
                null,
              );
            }
            return null;
          case 'pluginLogin':
            expect((call.arguments as Map)['id'], 'third');
            loginCalls++;
            return null;
          default:
            return null;
        }
      });
      for (final declared in [true, false]) {
        hasLogin = declared;
        await tester.pumpWidget(const StarFieldApp());
        await tester.pumpAndSettle();
        expect(find.text('单张卡片'), findsOneWidget);
        await tester.tap(find.textContaining('查看全部 1'));
        await tester.pumpAndSettle();
        final login = find.text('登录此插件');
        if (declared) {
          await tester.ensureVisible(login);
          await tester.tap(login);
          await tester.pumpAndSettle();
          expect(watches, 2);
          expect(find.text('登录后的卡片'), findsOneWidget);
        } else {
          expect(login, findsNothing);
        }
        expect(loginCalls, 1);
        expect(tester.takeException(), isNull);
        await tester.pumpWidget(const SizedBox());
      }
    },
  );

  test(
    'a late pre-login card reply cannot replace a refreshed plugin account',
    () async {
      final firstStarted = Completer<void>();
      final firstReply = Completer<List<Map<String, String>>>();
      var calls = 0;
      messenger.setMockMethodCallHandler(CatalogController.channel, (
        call,
      ) async {
        if (call.method == 'bootstrap') return {'books': []};
        if (call.method == 'catalog') {
          return [
            {...plugin('third', '测试插件', []), 'hasLogin': true},
          ];
        }
        if (call.method == 'starCards') {
          calls++;
          if (calls == 1) {
            firstStarted.complete();
            return firstReply.future;
          }
          return [
            {'id': 'account', 'title': '新会话'},
          ];
        }
        return null;
      });
      final model = CatalogController(starMode: true);
      addTearDown(model.dispose);
      await model.refresh();
      final initial = model.ensureStarCards('third');
      await firstStarted.future;
      await model.openPluginLogin('third');
      firstReply.complete([
        {'id': 'account', 'title': '原会话'},
      ]);
      await initial;
      expect(model.starCards['third']!.single.title, '新会话');
    },
  );

  testWidgets(
    'detail and function flights return to the original rows and expansion',
    (tester) async {
      await tester.binding.setSurfaceSize(const Size(390, 660));
      addTearDown(() => tester.binding.setSurfaceSize(null));
      final features = [
        ...water,
        const ArchiveFeature('water.devices', '我的设备', '选择默认设备'),
        const ArchiveFeature('water.account', '账户管理', '管理登录方式'),
      ];
      messenger.setMockMethodCallHandler(CatalogController.channel, (
        call,
      ) async {
        if (call.method == 'bootstrap') {
          return {
            'books': [
              plugin('builtin.water', '慧生活', features),
              plugin('builtin.door', '宿舍门禁', door),
            ],
            'starExpanded': ['builtin.water'],
          };
        }
        if (call.method == 'catalog') return [];
        return null;
      });
      Future<void> settleRoute() async {
        await tester.pump();
        await tester.pump(const Duration(milliseconds: 450));
        await tester.pump();
      }

      const planet = ValueKey('planet-flight:builtin.water');
      const feature = ValueKey('title-flight:账户管理');
      await tester.pumpWidget(const StarFieldApp());
      await settleRoute();
      await tester.drag(
        find.byType(CustomScrollView).hitTestable(),
        const Offset(0, -65),
      );
      await settleRoute();
      final entry = find.textContaining('查看全部 5');
      final libraryPosition = tester.getTopLeft(entry).dy;
      await tester.tap(entry.hitTestable());
      await tester.pump();
      await tester.pump(const Duration(milliseconds: 115));
      expect(find.byKey(planet), findsOneWidget);
      expect(find.byKey(const ValueKey('title-flight:立即取水')), findsNothing);
      await settleRoute();
      expect(find.byKey(planet), findsNothing);

      final row = find.text('账户管理').hitTestable();
      await tester.ensureVisible(find.text('账户管理'));
      await tester.pump();
      final detailPosition = tester.getTopLeft(row).dy;
      await tester.tap(row);
      await tester.pump();
      await tester.pump(const Duration(milliseconds: 85));
      expect(find.byKey(feature), findsOneWidget);
      await tester.binding.handlePopRoute();
      await settleRoute();
      expect(find.byKey(feature), findsNothing);
      expect(tester.getTopLeft(row).dy, closeTo(detailPosition, .5));

      await tester.tap(row);
      await settleRoute();
      await tester.tap(find.text('返回').hitTestable());
      await settleRoute();
      expect(tester.getTopLeft(row).dy, closeTo(detailPosition, .5));
      // The scrolled detail header is offscreen. Return by the fallback and
      // preserve the library's exact position and the stored expanded card.
      await tester.binding.handlePopRoute();
      await settleRoute();
      expect(tester.getTopLeft(entry).dy, closeTo(libraryPosition, .5));
      expect(find.text('立即取水').hitTestable(), findsOneWidget);
      expect(tester.takeException(), isNull);
      await tester.pumpWidget(const SizedBox());
    },
  );

  testWidgets('switching tabs retires the detail hero at the page handoff', (
    tester,
  ) async {
    messenger.setMockMethodCallHandler(CatalogController.channel, (call) async {
      if (call.method == 'bootstrap') {
        return {
          'books': [plugin('builtin.water', '慧生活', water)],
          'starExpanded': ['builtin.water'],
        };
      }
      if (call.method == 'catalog') return [];
      return null;
    });
    await tester.pumpWidget(const StarFieldApp());
    await tester.pump();
    await tester.tap(find.textContaining('查看全部 3'));
    await tester.pump();
    await tester.pump(const Duration(milliseconds: 750));
    final detail = find.byKey(const ValueKey('orbit-detail-builtin.water'));
    expect(detail, findsOneWidget);
    await tester.tap(find.text('我的'));
    await tester.pump(const Duration(milliseconds: 81));
    expect(detail, findsOneWidget);
    await tester.pump(const Duration(milliseconds: 1));
    await tester.pump();
    expect(find.text('我的空间').hitTestable(), findsOneWidget);
    expect(detail, findsNothing);
    expect(find.text('快捷优先项'), findsNothing);
    expect(find.text('用水登录'), findsNothing);
    await tester.pumpWidget(const SizedBox());
  });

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
    final marker = find.byKey(const ValueKey('dock-indicator'));
    final start = tester.getCenter(marker).dx;
    final destination = tester.getCenter(find.text('我的')).dx;
    await tester.tap(find.text('我的'));
    await tester.pump();
    await tester.pump(const Duration(milliseconds: 81));
    expect(find.text('慧生活').hitTestable(), findsOneWidget);
    await tester.pump(const Duration(milliseconds: 1));
    expect(find.text('我的空间').hitTestable(), findsOneWidget);
    await tester.pump(const Duration(milliseconds: 165));
    final moving = tester.getCenter(marker).dx;
    expect(moving, greaterThan(start + 1));
    expect(moving, lessThan(destination - 1));
    await tester.tap(find.text('星域'));
    await tester.pump();
    expect(tester.getCenter(marker).dx, closeTo(moving, .1));
    await tester.pump(const Duration(milliseconds: 82));
    await tester.pump(const Duration(milliseconds: 520));
    expect(tester.getCenter(marker).dx, closeTo(start, .1));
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
      expect(find.text('添加插件').hitTestable(), findsOneWidget);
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
