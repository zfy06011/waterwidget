import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:flutter_ui/catalog_controller.dart';
import 'package:flutter_ui/star_field.dart';

const _plugin = {
  'id': 'campus.demo',
  'title': '校园样板',
  'publisher': 'campus.demo',
  'status': '已启用',
  'code': 'EXT',
  'wplug': true,
  'enabled': true,
  'hasLogin': true,
  'loginPage': 'login',
  'features': [
    {'id': 'events', 'title': '校园活动'},
  ],
};

final _weilai = <String, Object?>{
  ..._plugin,
  'id': 'builtin.weilai',
  'title': '蔚来校园',
  'publisher': 'WaterWidget',
  'official': true,
  'loginPage': 'weilai.login',
  'features': [
    {'id': 'weilai.scan', 'title': '扫码使用'},
    {'id': 'weilai.devices', 'title': '校园设备'},
    {'id': 'weilai.recharge', 'title': '校园充值'},
  ],
};

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();
  final messenger =
      TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger;

  tearDown(
    () => messenger.setMockMethodCallHandler(CatalogController.channel, null),
  );

  testWidgets('GitHub choice and trust activate a plugin inside Star Field', (
    tester,
  ) async {
    var imported = false;
    final requestedUrls = <String>[];
    messenger.setMockMethodCallHandler(CatalogController.channel, (call) async {
      final arguments = call.arguments as Map?;
      switch (call.method) {
        case 'bootstrap':
          return {'books': [], 'reduced': true};
        case 'catalog':
          return imported ? [_plugin] : [];
        case 'importGitHub':
          final url = arguments!['url'] as String;
          requestedUrls.add(url);
          if (requestedUrls.length == 1) {
            return {
              'status': 'chooseAsset',
              'assets': [
                {
                  'name': 'campus-demo.wplug',
                  'url': 'https://github.com/owner/plugins/releases/download/v1/demo.wplug',
                },
              ],
            };
          }
          expect(url, endsWith('/v1/demo.wplug'));
          return {
            'status': 'needsTrust',
            'token': 'pending',
            'name': _plugin['title'],
            'packageName': _plugin['id'],
            'signers': ['fingerprint'],
            'domains': ['example.com'],
            'capabilities': [
              {
                'id': 'net.https',
                'title': '联网访问',
                'description': '连接样板服务',
                'required': true,
                'grantable': true,
              },
            ],
          };
        case 'trust':
          expect(arguments, {
            'token': 'pending',
            'grants': ['net.https'],
          });
          imported = true;
          return '已启用校园样板';
        default:
          return null;
      }
    });

    await tester.pumpWidget(const StarFieldApp());
    await tester.pumpAndSettle();
    expect(find.text('0 个插件'), findsOneWidget);
    await tester.tap(find.text('添加插件'));
    await tester.pumpAndSettle();
    await tester.tap(find.text('GitHub 导入'));
    await tester.pumpAndSettle();
    await tester.enterText(
      find.widgetWithText(TextField, 'GitHub 链接'),
      'https://github.com/owner/plugins',
    );
    await tester.tap(find.text('继续'));
    await tester.pumpAndSettle();
    await tester.tap(find.text('campus-demo.wplug'));
    await tester.pumpAndSettle();
    expect(find.text('可访问域名：example.com'), findsOneWidget);
    await tester.tap(find.text('信任并导入'));
    await tester.pumpAndSettle();
    expect(requestedUrls.first, 'https://github.com/owner/plugins');
    expect(find.text('校园样板'), findsOneWidget);
    await tester.tap(find.text('返回'));
    await tester.pumpAndSettle();
    expect(find.text('1 个插件'), findsOneWidget);
    expect(tester.takeException(), isNull);
  });

  testWidgets('plugin pages return to detail and keep signed-in state scoped', (
    tester,
  ) async {
    Map<String, String>? submitted;
    messenger.setMockMethodCallHandler(CatalogController.channel, (call) async {
      final arguments = call.arguments as Map?;
      switch (call.method) {
        case 'bootstrap':
          return {
            'books': [],
            'reduced': true,
            'starExpanded': ['campus.demo'],
          };
        case 'catalog':
          return [_plugin];
        case 'wplug.page':
          expect(arguments!['id'], 'campus.demo');
          if (arguments['action'] == 'host.login') {
            submitted = Map<String, String>.from(arguments['fields'] as Map);
            return {
              'title': '样板账户',
              'signedIn': true,
              'blocks': [
                {'type': 'status', 'text': '已验证会话'},
              ],
            };
          }
          if (arguments['page'] == 'login') {
            return {
              'title': '样板账户',
              'signedIn': false,
              'blocks': [
                {'type': 'input', 'id': 'account', 'label': '账号'},
                {
                  'type': 'input',
                  'id': 'password',
                  'label': '密码',
                  'password': true,
                },
                {'type': 'button', 'label': '登录', 'action': 'host.login'},
              ],
            };
          }
          if (arguments['page'] == 'detail.1') {
            return {
              'title': '活动详情',
              'blocks': [
                {'type': 'text', 'text': '活动时间'},
              ],
            };
          }
          return {
            'title': '活动列表',
            'blocks': [
              {
                'type': 'list',
                'items': [
                  {'title': '模拟活动', 'page': 'detail.1'},
                ],
              },
            ],
          };
        default:
          return null;
      }
    });

    await tester.pumpWidget(const StarFieldApp());
    await tester.pumpAndSettle();
    final more = find.textContaining('查看全部 1 项功能');
    await tester.ensureVisible(more);
    await tester.tap(more);
    await tester.pumpAndSettle();
    final login = find.text('登录此插件');
    await tester.ensureVisible(login);
    await tester.tap(login);
    await tester.pumpAndSettle();
    await tester.enterText(
      find.byKey(const ValueKey('wplug-input:account')),
      'demo',
    );
    final password = find.byKey(const ValueKey('wplug-input:password'));
    expect(tester.widget<TextField>(password).obscureText, isTrue);
    await tester.enterText(password, 'example');
    await tester.tap(find.widgetWithText(FilledButton, '登录'));
    await tester.pumpAndSettle();
    expect(submitted, {'account': 'demo', 'password': 'example'});
    expect(find.text('已验证会话'), findsOneWidget);
    await tester.tap(find.text('返回'));
    await tester.pumpAndSettle();
    expect(find.text('管理插件账户'), findsOneWidget);
    final events = find.text('校园活动');
    await tester.ensureVisible(events);
    await tester.tap(events);
    await tester.pumpAndSettle();
    expect(find.text('活动列表'), findsOneWidget);
    await tester.tap(find.text('模拟活动'));
    await tester.pumpAndSettle();
    expect(find.text('活动时间'), findsOneWidget);
    await tester.tap(find.text('返回'));
    await tester.pumpAndSettle();
    expect(find.text('模拟活动'), findsOneWidget);
    expect(tester.takeException(), isNull);
  });

  testWidgets('V2 opens an HTML page for an independent publisher', (
    tester,
  ) async {
    final requests = <Map>[];
    messenger.setMockMethodCallHandler(CatalogController.channel, (call) async {
      switch (call.method) {
        case 'bootstrap':
          return {
            'books': [],
            'reduced': true,
            'starExpanded': ['org.example.scanjournal'],
          };
        case 'catalog':
          return [
            {
              ..._plugin,
              'id': 'org.example.scanjournal',
              'title': '扫码笔记',
              'official': false,
              'features': [
                {'id': 'journal', 'title': '笔记入口'},
              ],
            },
          ];
        case 'wplug.page':
          return {'html': true};
        case 'wplug.openHtml':
          requests.add(call.arguments as Map);
          return null;
        default:
          return null;
      }
    });

    await tester.pumpWidget(const StarFieldApp());
    await tester.pumpAndSettle();
    final entry = find.text('笔记入口');
    await tester.ensureVisible(entry);
    await tester.tap(entry);
    await tester.pumpAndSettle();
    expect(requests, [
      {'id': 'org.example.scanjournal', 'page': 'journal'},
    ]);
    expect(tester.takeException(), isNull);
  });

  testWidgets('official quick action resolves a package-owned route first', (
    tester,
  ) async {
    final opened = <String>[];
    messenger.setMockMethodCallHandler(CatalogController.channel, (call) async {
      switch (call.method) {
        case 'bootstrap':
          return {
            'books': [],
            'reduced': true,
            'starExpanded': ['builtin.water'],
          };
        case 'catalog':
          return [
            {
              ..._plugin,
              'id': 'builtin.water',
              'title': '慧生活',
              'official': true,
              'loginPage': 'water.account',
              'features': [
                {'id': 'water.start', 'title': '立即取水'},
              ],
            },
          ];
        case 'wplug.page':
          final args = call.arguments as Map;
          expect(args['id'], 'builtin.water');
          opened.add(args['page'] as String);
          return {'title': '立即取水', 'hostRoute': 'water.start'};
        default:
          return null;
      }
    });

    await tester.pumpWidget(const StarFieldApp());
    await tester.pumpAndSettle();
    final water = find.text('立即取水');
    await tester.ensureVisible(water);
    await tester.tap(water);
    await tester.pumpAndSettle();
    expect(opened, ['water.start']);
    expect(find.text('用水登录'), findsOneWidget);
    expect(tester.takeException(), isNull);
  });

  testWidgets('official Weilai routes open natively and return to its detail', (
    tester,
  ) async {
    final requests = <String>[];
    messenger.setMockMethodCallHandler(CatalogController.channel, (call) async {
      switch (call.method) {
        case 'bootstrap':
          return {
            'books': [],
            'reduced': true,
            'starExpanded': ['builtin.weilai'],
          };
        case 'catalog':
          return [_weilai];
        case 'wplug.page':
          final args = call.arguments as Map;
          expect(args['id'], 'builtin.weilai');
          requests.add('page:${args['page']}');
          return {'hostRoute': args['page']};
        case 'open':
          final args = call.arguments as Map;
          expect(args['reduced'], true);
          requests.add('open:${args['id']}');
          return null;
        default:
          return null;
      }
    });

    await tester.pumpWidget(const StarFieldApp());
    await tester.pumpAndSettle();
    final details = find.text('查看全部 3 项功能 ↗');
    await tester.ensureVisible(details);
    await tester.tap(details);
    await tester.pumpAndSettle();

    for (final label in ['短信登录', '扫码使用', '校园设备', '校园充值']) {
      final entry = find.text(label);
      await tester.ensureVisible(entry);
      await tester.tap(entry);
      await tester.pumpAndSettle();
      expect(entry, findsOneWidget);
    }

    expect(requests, [
      for (final route in [
        'weilai.login',
        'weilai.scan',
        'weilai.devices',
        'weilai.recharge',
      ]) ...['page:$route', 'open:$route'],
    ]);
    expect(tester.takeException(), isNull);
  });

  for (final scenario in [
    (official: false, route: 'weilai.scan'),
    (official: true, route: 'weilai.recharge'),
  ]) {
    testWidgets('Weilai rejects native handoff for $scenario', (tester) async {
      var nativeOpens = 0;
      messenger.setMockMethodCallHandler(CatalogController.channel, (
        call,
      ) async {
        switch (call.method) {
          case 'bootstrap':
            return {
              'books': [],
              'reduced': true,
              'starExpanded': ['builtin.weilai'],
            };
          case 'catalog':
            return [
              {..._weilai, 'official': scenario.official},
            ];
          case 'wplug.page':
            expect((call.arguments as Map)['page'], 'weilai.scan');
            return {'hostRoute': scenario.route};
          case 'open':
            nativeOpens++;
            return null;
          default:
            return null;
        }
      });

      await tester.pumpWidget(const StarFieldApp());
      await tester.pumpAndSettle();
      final scan = find.text('扫码使用');
      await tester.ensureVisible(scan);
      await tester.tap(scan);
      await tester.pumpAndSettle();
      expect(find.text('此页面暂无内容'), findsOneWidget);
      expect(nativeOpens, 0);
      expect(tester.takeException(), isNull);
    });
  }
}
