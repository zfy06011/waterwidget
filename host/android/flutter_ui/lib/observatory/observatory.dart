import 'dart:async';
import 'dart:convert';
import 'dart:math' as math;
import 'dart:ui' as ui;

import 'package:flutter/foundation.dart' show listEquals;
import 'package:flutter/material.dart';
import 'package:flutter/physics.dart';
import 'package:flutter/services.dart';

import '../catalog_controller.dart';
import '../plugin_qr.dart';
import '../star_field_motion.dart'
    show DockOrbitPainter, StarScene, StarSkyPainter, StarPalette;
import '../plugin_directory.dart';
import 'catalog.dart';
import 'course_week.dart';
import 'grade_report.dart';
import 'exam_schedule.dart';

part 'style.dart';
part 'dock.dart';
part 'pages.dart';
part 'live.dart';
part 'functions.dart';
part 'function_art.dart';
part 'function_life.dart';
part 'function_study.dart';
part 'function_campus.dart';
part 'function_events.dart';
part 'timetable.dart';
part 'grades.dart';
part 'exams.dart';
part 'checkin.dart';
part 'orbits.dart';
part 'module_pages.dart';

const _assets = 'assets/observatory/';
const _routeEase = Cubic(.22, .68, .13, 1);
const _pluginsByGlyph = {
  'water': 'water',
  'door': 'door',
  'xiqueer': 'book',
  'weilai': 'device',
  'daomeng': 'event',
};
StarPlugin? _plugin(String route) =>
    starPlugins.where((p) => p.id == route.split('/').first).firstOrNull;
StarFeature? _feature(String route) {
  final parts = route.split('/');
  return parts.length == 2 ? _plugin(route)?.feature(parts[1]) : null;
}

bool _valid(String route) =>
    route == 'stars' ||
    route == 'mine' ||
    (_plugin(route) != null &&
        (!route.contains('/') || _feature(route) != null));
String _label(String route) => route == 'stars'
    ? '星域'
    : route == 'mine'
    ? '我的'
    : _feature(route)?.title ?? _plugin(route)?.name ?? route;
String _glyph(String route) => route == 'stars'
    ? 'orbit'
    : route == 'mine'
    ? 'user'
    : _feature(route)?.glyph ?? _pluginsByGlyph[route] ?? 'orbit';
Map<String, dynamic> _map(Object? value) => switch (value) {
  Map<String, dynamic> typed => typed,
  Map raw => {
    for (final entry in raw.entries)
      if (entry.key case final String name) name: entry.value,
  },
  _ => const {},
};
List<Map<String, dynamic>> _rows(Object? v) => v is List<Map<String, dynamic>>
    ? v
    : v is List
    ? v.whereType<Map>().map(_map).toList(growable: false)
    : const [];
Iterable<String> _strings(Object? value) =>
    value is List ? value.whereType<String>() : const [];
String _txt(Object? value, [String fallback = '—']) {
  final s = value?.toString().trim() ?? '';
  return s.isEmpty || s == 'null' ? fallback : s;
}

const _channel = CatalogController.channel;

class ObservatoryApp extends StatefulWidget {
  const ObservatoryApp({super.key, this.timetableClock, this.examClock});
  final DateTime Function()? timetableClock;
  final DateTime Function()? examClock;
  @override
  State<ObservatoryApp> createState() => _ObservatoryAppState();
}

class _ObservatoryAppState extends State<ObservatoryApp>
    with WidgetsBindingObserver {
  final catalog = CatalogController(starMode: true);
  final lightTheme = _theme(Brightness.light);
  final darkTheme = _theme(Brightness.dark);
  int epoch = 0;
  bool active = true;
  bool backgrounded = false;
  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addObserver(this);
    unawaited(catalog.refresh());
  }

  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    // Screenshot controls and other focus overlays can produce inactive → resumed
    // without actually hiding the activity. Stop motion, but keep the page alive.
    if (state == AppLifecycleState.hidden ||
        state == AppLifecycleState.paused) {
      backgrounded = true;
    }
    final next = state == AppLifecycleState.resumed;
    if (next == active) return;
    final recheck = next && backgrounded;
    setState(() {
      active = next;
      if (recheck) {
        backgrounded = false;
        epoch++;
      }
    });
    if (recheck) unawaited(catalog.refresh());
  }

  @override
  void dispose() {
    WidgetsBinding.instance.removeObserver(this);
    catalog.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) => ListenableBuilder(
    listenable: catalog,
    builder: (context, _) => MaterialApp(
      debugShowCheckedModeBanner: false,
      title: 'WaterWidget · 星域',
      themeMode: catalog.theme,
      theme: lightTheme,
      darkTheme: darkTheme,
      home: _Shell(catalog: catalog, epoch: epoch, active: active),
    ),
  );
}

class _PageAddress {
  const _PageAddress(this.path, {this.item = '', this.flow = '', this.detail});
  final String path, item, flow;
  final Map<String, dynamic>? detail;
  String get key => jsonEncode([
    path,
    flow,
    item,
    detail?['id'],
    detail?['title'],
    detail?['value'],
    detail?['note'],
    detail?['mode'],
    detail?['scene'],
    detail?['week'],
    detail?['day'],
    detail?['start'],
    detail?['page'],
  ]);
}

class _Shell extends StatefulWidget {
  const _Shell({
    required this.catalog,
    required this.epoch,
    required this.active,
  });
  final CatalogController catalog;
  final int epoch;
  final bool active;
  @override
  State<_Shell> createState() => _ShellState();
}

class _ShellState extends State<_Shell> with TickerProviderStateMixin {
  final presentation = ValueNotifier<int>(0);
  void updatePages(VoidCallback change) {
    setState(change);
    presentation.value++;
  }

  final hero = HeroController();
  late final scene = StarScene(this);
  late final entrance = AnimationController(
    vsync: this,
    duration: const Duration(milliseconds: 270),
    value: 1,
  );
  final query = TextEditingController();
  final routes = <_PageAddress>[const _PageAddress('stars')];
  final expanded = <String>{};
  final quick = <String, List<String>>{
    for (final p in starPlugins) p.id: [...p.quick],
  };
  final dock = <String>['stars', 'mine'];
  Map<String, bool> sessions = {};
  Map<String, String> owners = {};
  final dockHistory = <List<_PageAddress>>[];
  int navigatorVisit = -1;
  GlobalKey<NavigatorState> navigatorKey = GlobalKey<NavigatorState>();
  final serviceNotices = <String, _NoticeMarks>{};
  bool gradesHidden = false;
  // Retain in-flight receipts across the Android location permission dialog.
  final attendance = <_SessionKey, _Attendance>{};
  bool checkingSessions = true;
  int revision = 0, dockVisit = 0, sessionJob = 0;
  bool ready = false, dragging = false, recovered = false;
  String? preferenceError;
  Future<void> saveQueue = Future.value();
  late final pageStorage = PageStorageBucket();
  CatalogController get catalog => widget.catalog;
  String get route => routes.last.path;
  bool get still =>
      MediaQuery.disableAnimationsOf(context) ||
      catalog.reduced ||
      catalog.power ||
      !widget.active;
  Map<String, dynamic> get snapshot => _map(catalog.snapshot);
  Map<String, dynamic> get waterSession => _map(snapshot['session']);
  bool get waterInProgress =>
      waterSession.isNotEmpty && waterSession['starting'] != true;
  Map<String, dynamic> get door => _map(snapshot['door']);
  String? ownerFor(String plugin) {
    if (plugin == 'water' || plugin == 'door') {
      return _map(snapshot['hostOwners'])[plugin] as String?;
    }
    return owners[plugin];
  }

  bool logged(String id) => switch (id) {
    'water' => snapshot['hasAppToken'] == true,
    'door' => door['bound'] == true,
    _ => sessions[id] == true,
  };
  bool enabled(String id) => catalog.book('builtin.$id')?.enabled == true;
  Iterable<StarPlugin> get installedPlugins => starPlugins.where(
    (p) => catalog.book('builtin.${p.id}')?.installed != false,
  );
  bool disabled(String id) {
    final book = catalog.book('builtin.$id');
    return book == null ? catalog.catalogReady : !book.enabled;
  }

  String stateLabel(String id) => disabled(id)
      ? (catalog.book('builtin.$id')?.status == '待安装' ? '未安装' : '已停用')
      : id == 'door'
      ? (logged(id) ? '已绑定' : '未绑定')
      : (logged(id) ? '已登录' : '未登录');
  @override
  void initState() {
    super.initState();
    unawaited(_readPrefs());
    unawaited(_sessions());
    catalog.addListener(_onCatalog);
  }

  String? _accessKey;
  List<dynamic>? _lastCatalog;
  void _onCatalog() {
    if (catalog.catalogReady && !identical(_lastCatalog, catalog.extensions)) {
      _lastCatalog = catalog.extensions;
      final key = starPlugins
          .map((plugin) {
            final book = catalog.book('builtin.${plugin.id}');
            return '${book?.enabled}/${book?.bundleHash}';
          })
          .join('|');
      if (_accessKey != null && key != _accessKey) {
        revision++;
        unawaited(_sessions());
      }
      _accessKey = key;
    }
    final link = catalog.requestedModule;
    if (link != null) {
      catalog.requestedModule = null;
      WidgetsBinding.instance.addPostFrameCallback((_) {
        if (!mounted || !_valid(link)) return;
        navigatorKey.currentState?.popUntil(
          (route) => route.settings is _SkyPage,
        );
        go(link);
      });
    }
    if (!catalog.recoverWater || recovered) return;
    recovered = true;
    catalog.recoverWater = false;
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (mounted) go('water/start');
      recovered = false;
    });
  }

  @override
  void didUpdateWidget(_Shell old) {
    super.didUpdateWidget(old);
    if (widget.epoch != old.epoch) {
      // Recheck owners without tearing down reports or cancelling their reads.
      // A changed owner still gets a new keyed service and loses private details.
      checkingSessions = true;
      unawaited(_sessions());
    }
  }

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    scene.setRunning(!still);
  }

  Future<void> _sessions() async {
    final job = ++sessionJob;
    try {
      final result = await _channel.invokeMapMethod<String, dynamic>(
        'observatorySessions',
      );
      if (mounted && job == sessionJob) {
        final nextOwners = {
          for (final e in _map(result?['owners']).entries)
            if (e.value is String) e.key: e.value as String,
        };
        final invalidated = {
          for (final e in owners.entries)
            if (nextOwners[e.key] != e.value) e.key,
        };
        updatePages(() {
          if (invalidated.isNotEmpty) {
            serviceNotices.removeWhere(
              (path, _) => invalidated.contains(path.split('/').first),
            );
            if (invalidated.contains('xiqueer')) attendance.clear();
            bool privateAddress(_PageAddress a) =>
                invalidated.contains(a.path.split('/').first) &&
                (a.detail != null || a.item.isNotEmpty || a.flow.isNotEmpty);
            routes.removeWhere(privateAddress);
            if (routes.isEmpty) routes.add(const _PageAddress('stars'));
            for (final prior in dockHistory) {
              prior.removeWhere(privateAddress);
            }
            dockHistory.removeWhere((prior) => prior.isEmpty);
          }
          checkingSessions = false;
          owners = nextOwners;
          sessions = {
            for (final e in (result ?? {}).entries)
              if (e.value is bool) e.key: e.value == true,
          };
        });
      }
    } on PlatformException catch (_) {
      if (mounted && job == sessionJob) {
        updatePages(() {
          checkingSessions = false;
          sessions = {};
        });
      }
    }
  }

  Future<void> _readPrefs() async {
    try {
      final raw = await _channel.invokeMethod<String>('dockRead');
      if (!mounted) return;
      if (raw != null) {
        final settings = _map(jsonDecode(raw));
        final order = _strings(settings['order'])
            .where(_valid)
            .toSet()
            .toList();
        final custom = order
            .where((s) => s != 'stars' && s != 'mine')
            .take(3)
            .toSet();
        dock
          ..clear()
          ..addAll({
            ...order.where(
              (s) => s == 'stars' || s == 'mine' || custom.contains(s),
            ),
            'stars',
            'mine',
          });
        expanded.addAll(
          _strings(settings['expanded'])
              .where((id) => starPlugins.any((p) => p.id == id)),
        );
        final saved = _map(settings['quick']);
        for (final p in starPlugins) {
          if (saved[p.id] is List) {
            quick[p.id] = _strings(saved[p.id])
                .where((id) => p.feature(id) != null)
                .toSet()
                .take(2)
                .toList();
          }
        }
      }
    } on Object {
      preferenceError = '导航设置读取失败';
    }
    if (mounted) updatePages(() => ready = true);
  }

  void persist() {
    final value = jsonEncode({
      'order': dock,
      'quick': quick,
      'expanded': expanded.toList(),
    });
    saveQueue = saveQueue
        .then((_) => _channel.invokeMethod<void>('dockSave', {'value': value}))
        .catchError((Object _) {
          if (mounted) message('导航设置保存失败');
        });
  }

  void message(String s) {
    final sm = ScaffoldMessenger.of(context);
    sm.hideCurrentSnackBar();
    sm.showSnackBar(
      SnackBar(
        content: Text(s),
        duration: const Duration(milliseconds: 1700),
        behavior: SnackBarBehavior.floating,
        margin: EdgeInsets.fromLTRB(24, 8, 24, dockVisible ? 85 : 18),
      ),
    );
  }

  void addDock(String path) {
    if (!_valid(path) || path == 'stars' || path == 'mine') return;
    if (dock.contains(path)) {
      message('这个入口已经在底部栏');
      return;
    }
    if (dock.length >= 5) {
      message('底部栏最多 5 个入口，请先移除一个');
      return;
    }
    updatePages(() => dock.add(path));
    persist();
    message('已添加「${_label(path)}」到底部栏');
  }

  void move(String id, int dir) {
    final i = dock.indexOf(id), j = i + dir;
    if (i < 0 || j < 0 || j >= dock.length) return;
    updatePages(() {
      dock.removeAt(i);
      dock.insert(j, id);
    });
    persist();
  }

  void remove(String id) {
    if (id == 'stars' || id == 'mine') return;
    updatePages(() => dock.remove(id));
    persist();
  }

  void resetDock() {
    updatePages(() {
      dock
        ..clear()
        ..addAll(['stars', 'mine']);
    });
    persist();
  }

  void toggle(String id) {
    updatePages(() {
      if (!expanded.remove(id)) expanded.add(id);
    });
    persist();
  }

  void pin(String path) {
    final p = _plugin(path)!, f = _feature(path)!, list = quick[p.id]!;
    if (!list.contains(f.id) && list.length >= 2) {
      message('近轨最多保留 2 项，请先取消一项');
      return;
    }
    updatePages(() {
      if (!list.remove(f.id)) list.add(f.id);
    });
    persist();
  }

  void drag(bool on) {
    if (mounted && dragging != on) updatePages(() => dragging = on);
  }

  bool get dockVisible =>
      dragging ||
      route != 'directory' &&
          MediaQuery.viewInsetsOf(context).bottom == 0 &&
          (route == 'stars' ||
              route == 'mine' ||
              !route.contains('/') ||
              dock.contains(route) ||
              dock.contains(route.split('/').first) ||
              dock.any((tab) => tab.startsWith('${route.split('/').first}/')));
  String get selected => dock.contains(route)
      ? route
      : dock.contains(route.split('/').first)
      ? route.split('/').first
      : 'stars';
  void go(
    String to, {
    String item = '',
    String flow = '',
    Map<String, dynamic>? detail,
    bool replace = false,
  }) {
    if (to != 'directory' && !_valid(to)) return;
    final next = _PageAddress(to, item: item, flow: flow, detail: detail);
    if (routes.last.key == next.key) return;
    FocusManager.instance.primaryFocus?.unfocus();
    if (to == 'stars') {
      updatePages(() {
        dockHistory.clear();
        routes
          ..clear()
          ..add(next);
      });
      return;
    }
    updatePages(() {
      if (replace) routes.removeLast();
      routes.add(next);
    });
  }

  void back() {
    final nav = navigatorKey.currentState;
    bool overlay = false;
    nav?.popUntil((r) {
      overlay = r.settings is! _SkyPage;
      return true;
    });
    if (overlay) {
      nav?.pop();
      return;
    }
    if (routes.length > 1) {
      updatePages(() => routes.removeLast());
    } else if (dockHistory.isNotEmpty) {
      updatePages(() {
        routes
          ..clear()
          ..addAll(dockHistory.removeLast());
        dockVisit++;
      });
    } else if (route != 'stars') {
      updatePages(() {
        routes[0] = const _PageAddress('stars');
        dockVisit++;
      });
    }
  }

  void commitDock(String id) {
    if (!dock.contains(id)) return;
    FocusManager.instance.primaryFocus?.unfocus();
    updatePages(() {
      if (id == 'stars' || id == 'mine') {
        dockHistory.clear();
      } else if (route != id ||
          routes.last.flow.isNotEmpty ||
          routes.last.item.isNotEmpty) {
        final previous = dockHistory.lastIndexWhere(
          (v) => v.length == 1 && v.last.key == _PageAddress(id).key,
        );
        if (previous >= 0) {
          dockHistory.removeRange(previous, dockHistory.length);
        } else {
          dockHistory.add([...routes]);
          if (dockHistory.length > 12) dockHistory.removeAt(0);
        }
      }
      routes
        ..clear()
        ..add(_PageAddress(id));
      dockVisit++;
    });
    if (still) {
      entrance.value = 1;
    } else {
      entrance.forward(from: 0);
    }
  }

  Future<void> action(Future<void> Function() job) async {
    try {
      await job();
    } on PlatformException catch (e) {
      if (mounted) message(e.message ?? '服务暂不可用');
    }
  }

  Future<Map<String, dynamic>> command(
    String path,
    String op, [
    Map<String, dynamic> input = const {},
  ]) async => _map(
    await _channel.invokeMethod('moduleAction', {
      'route': path,
      'op': op,
      'input': {...input, 'owner': ownerFor(path.split('/').first) ?? ''},
    }),
  );
  Future<void> accountChanged() async {
    await _sessions();
    if (!mounted) return;
    invalidateBusinessData();
    unawaited(catalog.refresh());
  }

  Future<void> hostAction(String path, String op, [String? id]) =>
      action(() async {
        await command(path, op, {'item': ?id});
      });
  void invalidateBusinessData() => updatePages(() => revision++);
  void refreshPage() {
    invalidateBusinessData();
    unawaited(_sessions());
    unawaited(catalog.refresh());
  }

  void changeTheme() {
    unawaited(
      action(
        () => catalog.setTheme(
          _palette(context).dark ? ThemeMode.light : ThemeMode.dark,
        ),
      ),
    );
  }

  void directory() => go('directory');

  @override
  void dispose() {
    catalog.removeListener(_onCatalog);
    presentation.dispose();
    query.dispose();
    entrance.dispose();
    scene.dispose();
    super.dispose();
  }

  Widget content(_PageAddress address) {
    if (address.path == 'stars') return _Library(this);
    if (address.path == 'mine') return _Profile(this);
    if (address.path == 'directory') {
      return PluginDirectory(
        model: catalog,
        officialIcon: (id) => _pluginIcon(context, id),
        frame: (c, children) => _CanvasPage(this, 'directory', [
          _top(c, this, crumb: '插件管理'),
          const SizedBox(height: 20),
          ...children,
        ]),
        onOpenPlugin: (book) {
          final id = book.id.startsWith('builtin.') ? book.id.substring(8) : '';
          if (_plugin(id) != null) {
            go(id);
          } else {
            navigatorKey.currentState?.push<void>(
              MaterialPageRoute(
                builder: (_) => PluginDetails(model: catalog, id: book.id),
              ),
            );
          }
        },
      );
    }
    final p = _plugin(address.path)!;
    if (catalog.book('builtin.${p.id}')?.installed == false) {
      return _CanvasPage(this, address.key, [
        _top(context, this, crumb: p.name),
        const SizedBox(height: 20),
        _empty(context, '插件已移除，重新安装后可继续使用。'),
        _button(context, '管理插件', directory, primary: true),
      ]);
    }
    if (!address.path.contains('/')) return _Atlas(this, p);
    if (address.flow.isNotEmpty && !disabled(p.id)) {
      return _ModulePage(this, p, address);
    }
    return _Service(
      this,
      p,
      _feature(address.path)!,
      address,
      key: ValueKey(ownerFor(p.id)),
    );
  }

  @override
  Widget build(BuildContext context) {
    final p = _palette(context);
    scene.setRunning(!still);
    if (navigatorVisit != dockVisit) {
      navigatorVisit = dockVisit;
      navigatorKey = GlobalKey<NavigatorState>();
    }
    final pages = [
      for (final (i, a) in routes.indexed)
        _SkyPage(
          key: ValueKey('$dockVisit:$i:${a.key}'),
          host: this,
          address: a,
          initial: i == 0,
          fromPath: i > 0 ? routes[i - 1].path : null,
        ),
    ];
    return AnnotatedRegion<SystemUiOverlayStyle>(
      value: (p.dark ? SystemUiOverlayStyle.light : SystemUiOverlayStyle.dark)
          .copyWith(
            statusBarColor: Colors.transparent,
            systemNavigationBarColor: p.bg,
          ),
      child: PopScope(
        canPop: routes.length == 1 && route == 'stars',
        onPopInvokedWithResult: (didPop, _) {
          if (!didPop) back();
        },
        child: Scaffold(
          backgroundColor: p.bg,
          body: Stack(
            fit: StackFit.expand,
            children: [
              RepaintBoundary(
                child: Opacity(
                  opacity: .4,
                  child: CustomPaint(
                    painter: StarSkyPainter(
                      p.dark ? StarPalette.night : StarPalette.day,
                      scene,
                    ),
                  ),
                ),
              ),
              if (ready)
                SafeArea(
                  bottom: false,
                  child: PageStorage(
                    bucket: pageStorage,
                    child: AnimatedBuilder(
                      animation: entrance,
                      builder: (ctx, child) {
                        final t = still
                            ? 1.0
                            : _routeEase.transform(entrance.value);
                        return Opacity(
                          key: const ValueKey('dock-page-entrance'),
                          opacity: .88 + .12 * t,
                          child: Transform.translate(
                            offset: Offset(0, 6 * (1 - t)),
                            child: child,
                          ),
                        );
                      },
                      child: HeroControllerScope(
                        controller: hero,
                        child: Navigator(
                          key: navigatorKey,
                          pages: pages,
                          onDidRemovePage: (page) {
                            if (!mounted || routes.length < 2) return;
                            final last = ValueKey(
                              '$dockVisit:${routes.length - 1}:${routes.last.key}',
                            );
                            if (page.key == last) {
                              updatePages(() => routes.removeLast());
                            }
                          },
                        ),
                      ),
                    ),
                  ),
                ),
              if (dockVisible || waterInProgress)
                Align(
                  alignment: Alignment.bottomCenter,
                  child: SafeArea(
                    top: false,
                    minimum: EdgeInsets.only(
                      bottom:
                          _bottomControlsInset +
                          MediaQuery.paddingOf(context).bottom,
                    ),
                    child: Column(
                      mainAxisSize: MainAxisSize.min,
                      children: [
                        if (waterInProgress)
                          Padding(
                            padding: const EdgeInsets.fromLTRB(
                              20,
                              0,
                              20,
                              _waterPillGap,
                            ),
                            child: ConstrainedBox(
                              constraints: const BoxConstraints(maxWidth: 540),
                              child: Container(
                                height: _waterPillHeight(context),
                                padding: const EdgeInsets.fromLTRB(14, 8, 6, 8),
                                decoration: BoxDecoration(
                                  color: p.raised.withValues(alpha: .96),
                                  borderRadius: BorderRadius.circular(30),
                                  border: Border.all(
                                    color: p
                                        .tint('water')
                                        .withValues(alpha: .38),
                                  ),
                                  boxShadow: [
                                    BoxShadow(
                                      color: Colors.black.withValues(
                                        alpha: p.dark ? .28 : .08,
                                      ),
                                      blurRadius: 18,
                                      offset: const Offset(0, 6),
                                    ),
                                  ],
                                ),
                                child: Row(
                                  children: [
                                    _waterDot(context),
                                    const SizedBox(width: 11),
                                    Expanded(
                                      child: Text(
                                        '取水中 · ${_txt(waterSession['device'])}',
                                        maxLines: 1,
                                        overflow: TextOverflow.ellipsis,
                                        style: TextStyle(
                                          fontSize: 13.5,
                                          fontWeight: FontWeight.w600,
                                          color: p.ink,
                                        ),
                                      ),
                                    ),
                                    const SizedBox(width: 8),
                                    _button(
                                      context,
                                      '停止取水',
                                      snapshot['stopping'] == true
                                          ? null
                                          : () => hostAction(
                                              'water/start',
                                              'stopWater',
                                            ),
                                      primary: true,
                                    ),
                                  ],
                                ),
                              ),
                            ),
                          ),
                        if (dockVisible) _Dock(this),
                      ],
                    ),
                  ),
                ),
            ],
          ),
        ),
      ),
    );
  }
}

class _SkyPage extends Page<void> {
  const _SkyPage({
    required super.key,
    required this.host,
    required this.address,
    required this.initial,
    required this.fromPath,
  });
  final _ShellState host;
  final _PageAddress address;
  final bool initial;
  final String? fromPath;
  @override
  Route<void> createRoute(BuildContext context) => _SkyRoute(this);
}

class _SkyRoute extends PageRoute<void> {
  _SkyRoute(_SkyPage page) : super(settings: page);
  _SkyPage get page => settings as _SkyPage;
  Animation<double>? get routeMotion => controller?.view;
  @override
  bool get maintainState => true;
  @override
  Color? get barrierColor => null;
  @override
  String? get barrierLabel => null;
  @override
  bool canTransitionTo(TransitionRoute<dynamic> nextRoute) =>
      nextRoute is _SkyRoute;
  @override
  Duration get transitionDuration => Duration(
    milliseconds: page.host.still || page.initial
        ? 0
        : page.address.path.contains('/')
        ? 460
        : 610,
  );
  @override
  Duration get reverseTransitionDuration => transitionDuration;
  @override
  Widget buildPage(
    BuildContext context,
    Animation<double> a,
    Animation<double> b,
  ) => ListenableBuilder(
    listenable: Listenable.merge([page.host.catalog, page.host.presentation]),
    builder: (context, _) => page.host.content(page.address),
  );
  @override
  Widget buildTransitions(
    BuildContext context,
    Animation<double> a,
    Animation<double> b,
    Widget child,
  ) {
    return AnimatedBuilder(
      animation: Listenable.merge([a, b]),
      child: child,
      builder: (context, content) {
        final covered =
            b.status == AnimationStatus.forward ||
            b.status == AnimationStatus.completed;
        final leaving = a.status == AnimationStatus.reverse;
        // Keep the subtree mounted and laid out for shared elements on return.
        final visible = !covered && !leaving;
        return IgnorePointer(
          ignoring: !visible,
          child: Opacity(opacity: visible ? 1 : 0, child: content),
        );
      },
    );
  }
}
