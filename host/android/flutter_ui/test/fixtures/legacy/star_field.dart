import 'dart:async';
import 'dart:convert' show utf8;
import 'dart:math' as math;

import 'package:flutter/material.dart';
import 'package:flutter/foundation.dart' show listEquals;
import 'package:flutter/rendering.dart' show ScrollCacheExtent;
import 'package:flutter/services.dart';
import 'package:flutter_localizations/flutter_localizations.dart';

import 'package:flutter_ui/plugin_qr.dart';

import 'package:flutter_ui/archive/archive_entry.dart';
import 'package:flutter_ui/plugin_directory.dart';
import 'package:flutter_ui/catalog_controller.dart';
import 'package:flutter_ui/star_field_motion.dart';

import 'star_planet.dart';

part 'star_field_services.dart';
part 'wplug_page.dart';
part 'star_field_trace.dart';
part 'star_field_dock.dart';
part 'star_field_transitions.dart';

const _serif = 'Source Han Serif';
const _mono = 'Archive Mono';
const _curve = Cubic(.22, .68, .13, 1);
const _titles = {
  'water.start': '立即取水',
  'water.devices': '我的设备',
  'water.wallet': '钱包与账单',
  'water.tasks': '积分任务',
  'water.account': '账户管理',
  'door.open': '宿舍开门',
  'door.history': '最近记录',
  'weilai.login': '短信登录',
  'weilai.scan': '扫码使用',
  'weilai.devices': '校园设备',
  'weilai.recharge': '校园充值',
  'weilai.orders': '使用订单',
  'weilai.wallet': '校园钱包',
};
const _icons = {
  'water.start': Icons.water_drop_outlined,
  'water.devices': Icons.devices_other_outlined,
  'water.wallet': Icons.account_balance_wallet_outlined,
  'water.tasks': Icons.checklist_outlined,
  'water.account': Icons.person_outline,
  'door.open': Icons.sensor_door_outlined,
  'door.history': Icons.history,
  'weilai.login': Icons.sms_outlined,
  'weilai.scan': Icons.qr_code_scanner_outlined,
  'weilai.devices': Icons.local_laundry_service_outlined,
  'weilai.recharge': Icons.add_card_outlined,
  'weilai.orders': Icons.receipt_long_outlined,
  'weilai.wallet': Icons.account_balance_wallet_outlined,
};

Map<Object?, Object?> _map(Object? value) =>
    value is Map ? Map.of(value) : const {};
List<Map<Object?, Object?>> _rows(Object? value) => value is List
    ? value.whereType<Map>().map(Map<Object?, Object?>.of).toList()
    : const [];
String _text(Object? value, [String fallback = '']) =>
    value is String && value.isNotEmpty ? value : fallback;

List<ArchiveFeature> starQuickItems(
  String id,
  List<ArchiveFeature> features,
  List<String> selected,
) {
  final byId = {for (final feature in features) feature.id: feature};
  final defaults = switch (id) {
    'builtin.water' => const ['water.start', 'water.wallet'],
    'builtin.door' => const ['door.open', 'door.history'],
    'builtin.weilai' => const ['weilai.scan', 'weilai.devices'],
    _ => byId.keys,
  };
  return <String>{
    ...selected
        .where((key) => key.startsWith('$id|'))
        .map((key) => key.substring(id.length + 1)),
    ...defaults,
  }.where(byId.containsKey).take(2).map((id) => byId[id]!).toList();
}

class StarFieldApp extends StatefulWidget {
  const StarFieldApp({super.key});

  @override
  State<StarFieldApp> createState() => _StarFieldAppState();
}

class _StarFieldAppState extends State<StarFieldApp>
    with WidgetsBindingObserver {
  late final model = CatalogController(starMode: true);

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addObserver(this);
    unawaited(model.refresh());
  }

  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    if (state == AppLifecycleState.resumed) unawaited(model.refresh());
  }

  @override
  void dispose() {
    WidgetsBinding.instance.removeObserver(this);
    model.dispose();
    super.dispose();
  }

  ThemeData _theme(StarPalette palette) => ThemeData(
    colorScheme: palette.controls,
    scaffoldBackgroundColor: palette.background,
    dialogTheme: DialogThemeData(
      backgroundColor: palette.surface,
      surfaceTintColor: Colors.transparent,
      shape: RoundedRectangleBorder(
        borderRadius: BorderRadius.circular(20),
        side: BorderSide(color: palette.line),
      ),
      titleTextStyle: TextStyle(
        color: palette.ink,
        fontFamily: _serif,
        fontSize: 22,
      ),
    ),
    tooltipTheme: TooltipThemeData(
      textStyle: TextStyle(color: palette.ink, fontSize: 13),
      decoration: BoxDecoration(
        color: palette.surface,
        border: Border.all(color: palette.line),
        borderRadius: BorderRadius.circular(10),
      ),
    ),
    snackBarTheme: SnackBarThemeData(
      behavior: SnackBarBehavior.floating,
      backgroundColor: palette.surface,
      contentTextStyle: TextStyle(color: palette.ink, fontSize: 14),
      actionTextColor: palette.ink,
      elevation: 4,
      shape: RoundedRectangleBorder(
        borderRadius: BorderRadius.circular(14),
        side: BorderSide(color: palette.line),
      ),
      insetPadding: const EdgeInsets.fromLTRB(16, 6, 16, 8),
    ),
    cardTheme: CardThemeData(
      color: palette.surface,
      margin: EdgeInsets.zero,
      elevation: 0,
      clipBehavior: Clip.antiAlias,
      shape: RoundedRectangleBorder(
        borderRadius: BorderRadius.circular(17),
        side: BorderSide(color: palette.line),
      ),
    ),
    inputDecorationTheme: InputDecorationTheme(
      filled: true,
      fillColor: palette.surface,
      border: OutlineInputBorder(borderRadius: BorderRadius.circular(12)),
    ),
    fontFamily: 'Roboto',
    fontFamilyFallback: const [_serif],
    useMaterial3: true,
  );

  @override
  Widget build(BuildContext context) => ListenableBuilder(
    listenable: model,
    builder: (context, _) => MaterialApp(
      title: 'WaterWidget',
      debugShowCheckedModeBanner: false,
      locale: const Locale('zh', 'CN'),
      supportedLocales: const [Locale('zh', 'CN')],
      localizationsDelegates: GlobalMaterialLocalizations.delegates,
      themeMode: model.theme,
      theme: _theme(StarPalette.day),
      darkTheme: _theme(StarPalette.night),
      themeAnimationDuration: Duration.zero,
      home: _StarShell(model),
    ),
  );
}

class _StarShell extends StatefulWidget {
  const _StarShell(this.model);
  final CatalogController model;

  @override
  State<_StarShell> createState() => _StarShellState();
}

class _StarShellState extends State<_StarShell>
    with TickerProviderStateMixin, WidgetsBindingObserver {
  final _navigator = GlobalKey<NavigatorState>();
  final _libraryScroll = ScrollController();
  final _query = TextEditingController();
  final _hero = HeroController();
  final _scheduledCards = <String>{};
  final _scrollClock = Stopwatch()..start();
  late final _scene = StarScene(this);
  late final _dockOrbit = AnimationController(vsync: this, value: 1);
  late final _dockSlide = AnimationController(
    vsync: this,
    value: 1,
    duration: const Duration(milliseconds: 510),
  );
  double _ferryFrom = 0, _slideFrom = 0;
  int _dockTarget = 0, _slideTarget = 0;
  double get _markerPosition =>
      _slideFrom + (_slideTarget - _slideFrom) * _dockTravel(_dockSlide.value);
  double get _ferryPosition =>
      _ferryFrom +
      (_dockTarget - _ferryFrom) *
          Curves.easeOutCubic.transform(_dockOrbit.value);
  late final _dockPage = AnimationController(
    vsync: this,
    duration: const Duration(milliseconds: 270),
  );
  Timer? _dockSwitch;
  final _tabSelection = ValueNotifier(0);
  int get _tab => _tabSelection.value;
  int _dockDirection = 1;
  int _lastScrollAt = 0;
  bool _dragging = false,
      _foreground = true,
      _still = false,
      _recoveryQueued = false;
  CatalogController get model => widget.model;
  Map<Object?, Object?> get state => model.snapshot;

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addObserver(this);
    _foreground =
        WidgetsBinding.instance.lifecycleState == null ||
        WidgetsBinding.instance.lifecycleState == AppLifecycleState.resumed;
    model.addListener(_externalNavigation);
  }

  void _externalNavigation() {
    if (!model.recoverWater || _recoveryQueued) return;
    _recoveryQueued = true;
    WidgetsBinding.instance.addPostFrameCallback((_) {
      _recoveryQueued = false;
      if (!mounted || _navigator.currentState == null) return;
      model.recoverWater = false;
      _navigator.currentState!.popUntil((route) => route.isFirst);
      _openService('water.start');
    });
  }

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    _updateMotion();
  }

  void _updateMotion() {
    _still =
        MediaQuery.disableAnimationsOf(context) || model.reduced || model.power;
    _scene.setRunning(_foreground && !_still);
  }

  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    _foreground = state == AppLifecycleState.resumed;
    if (!_foreground) {
      final pending = _dockSwitch?.isActive == true;
      _dockSwitch?.cancel();
      _dockSwitch = null;
      if (pending) _selectDockPage(_dockTarget);
      _slideTarget = _dockTarget;
      _dockOrbit.value = _dockSlide.value = _dockPage.value = 1;
    }
    if (mounted) setState(_updateMotion);
  }

  @override
  void dispose() {
    WidgetsBinding.instance.removeObserver(this);
    model.removeListener(_externalNavigation);
    _dockSwitch?.cancel();
    _dockOrbit.dispose();
    _dockSlide.dispose();
    _dockPage.dispose();
    _tabSelection.dispose();
    _scene.dispose();
    _libraryScroll.dispose();
    _query.dispose();
    super.dispose();
  }

  void _pulse([int direction = 1]) => _scene.pulse(direction, model.intensity);

  void _selectDockPage(int index) {
    // The dock owns this transition. A simultaneous reverse hero flight would
    // paint the outgoing plugin on top of the destination.
    _navigator.currentState?.popUntil((route) {
      if (route.isFirst) return true;
      if (route is StarPageRoute) route.finishOnTabSwitch();
      return false;
    });
    _tabSelection.value = index;
  }

  void _switchTab(int index) {
    if (index == _dockTarget) {
      if (index == _tab) {
        _navigator.currentState?.popUntil((route) => route.isFirst);
      }
      return;
    }
    _dockSwitch?.cancel();
    _ferryFrom = _ferryPosition;
    _dockTarget = index;
    _dockDirection = index == 1 ? 1 : -1;
    void change() {
      if (!mounted) return;
      _slideFrom = _markerPosition;
      _slideTarget = index;
      setState(() => _selectDockPage(index));
      if (!_still && _foreground) {
        _dockSlide.forward(from: 0);
        _dockPage.forward(from: 0);
      } else {
        _dockSlide.value = _dockPage.value = 1;
      }
    }

    if (_still || !_foreground) {
      _dockOrbit.value = 1;
      change();
      return;
    }
    _dockOrbit.duration = Duration(
      milliseconds: switch (model.intensity) {
        'soft' => 440,
        'vivid' => 560,
        _ => 500,
      },
    );
    _dockOrbit.forward(from: 0);
    _pulse(_dockDirection);
    _dockSwitch = Timer(const Duration(milliseconds: 82), change);
  }

  StarPageRoute _page(WidgetBuilder builder) =>
      StarPageRoute(builder: builder, still: _still || !_foreground);

  Future<void> _openPlugin(
    ShelfEntry plugin, {
    String? card,
    _OrbitAnchors? source,
  }) async {
    final navigator = _navigator.currentState;
    if (navigator == null || navigator.userGestureInProgress) return;
    final arrival = _OrbitAnchors();
    final shared = _flightAnchorVisible(source?.planet, _navigator);
    FocusManager.instance.primaryFocus?.unfocus();
    await navigator.push<void>(
      StarPageRoute(
        builder: (_) => _PluginStarPage(
          host: this,
          id: plugin.id,
          focusCard: card,
          anchors: arrival,
        ),
        still: _still || !_foreground,
        enterMillis: shared ? 420 : 240,
        exitMillis: shared ? 300 : 220,
        canFly: shared
            ? () =>
                  _flightAnchorVisible(source?.planet, _navigator) &&
                  _flightAnchorVisible(arrival.planet, _navigator)
            : null,
      ),
    );
  }

  void _openService(String id, {GlobalKey? source}) {
    final navigator = _navigator.currentState;
    if (navigator == null || navigator.userGestureInProgress) return;
    if (id.startsWith('xiqueer.')) {
      unawaited(_run(() => model.nativePage(id, reduced: _still)));
      return;
    }
    if (!_titles.containsKey(id)) return;
    final destination = GlobalKey();
    final shared = _flightAnchorVisible(source, _navigator);
    FocusManager.instance.primaryFocus?.unfocus();
    navigator.push<void>(
      StarPageRoute(
        builder: (_) => _ServicePage(
          host: this,
          id: id,
          heading: destination,
          source: source,
        ),
        still: _still || !_foreground,
        enterMillis: shared ? 260 : 240,
        exitMillis: 220,
        canFly: shared
            ? () =>
                  _flightAnchorVisible(source, _navigator) &&
                  _flightAnchorVisible(destination, _navigator)
            : null,
      ),
    );
  }

  void _openDirectory() {
    _navigator.currentState?.push<void>(
      _page(
        (_) => PluginDirectory(
          model: model,
          onOpenPlugin: (plugin) => unawaited(_openPlugin(plugin)),
          frame: (context, children) =>
              StarPage(title: '管理插件', children: children),
        ),
      ),
    );
  }

  Future<void> _openWplugPage(
    ShelfEntry plugin,
    String id, {
    GlobalKey? source,
  }) async {
    final navigator = _navigator.currentState;
    if (navigator == null ||
        navigator.userGestureInProgress ||
        model.book(plugin.id)?.enabled != true) {
      return;
    }
    final heading = GlobalKey();
    final shared = _flightAnchorVisible(source, _navigator);
    FocusManager.instance.primaryFocus?.unfocus();
    await navigator.push<void>(
      StarPageRoute(
        builder: (_) => _WplugPage(
          host: this,
          plugin: plugin,
          id: id,
          heading: heading,
          source: source,
        ),
        still: _still || !_foreground,
        enterMillis: shared ? 260 : 240,
        canFly: shared
            ? () =>
                  _flightAnchorVisible(source, _navigator) &&
                  _flightAnchorVisible(heading, _navigator)
            : null,
      ),
    );
  }

  void _scheduleCards(ShelfEntry plugin) {
    if (plugin.wplug ||
        plugin.usesOfficialTheme ||
        model.watched == plugin.id ||
        model.starCards.containsKey(plugin.id) ||
        model.starCardErrors.containsKey(plugin.id) ||
        !_scheduledCards.add(plugin.id)) {
      return;
    }
    WidgetsBinding.instance.addPostFrameCallback((_) async {
      if (mounted && model.book(plugin.id)?.enabled == true) {
        await model.ensureStarCards(plugin.id);
      }
      _scheduledCards.remove(plugin.id);
    });
  }

  List<ArchiveFeature> features(ShelfEntry book) =>
      book.wplug || book.usesOfficialTheme
      ? book.features
      : model.starCards[book.id] ?? const [];

  void _feature(ShelfEntry book, ArchiveFeature feature, {GlobalKey? source}) {
    if (book.wplug) {
      unawaited(_openWplugPage(book, feature.id, source: source));
    } else if (book.usesOfficialTheme) {
      _openService(feature.id, source: source);
    } else {
      unawaited(_openPlugin(book, card: feature.id));
    }
  }

  Future<void> _run(Future<void> Function() call) async {
    try {
      await call();
    } on PlatformException catch (error) {
      if (mounted) _message(error.message ?? '操作失败，请重试');
    }
  }

  void _message(String text) => ScaffoldMessenger.of(context).showSnackBar(
    SnackBar(content: Text(text), duration: const Duration(seconds: 3)),
  );

  void _shortcut(ShelfEntry book, ArchiveFeature feature) {
    unawaited(
      _run(() async {
        if (!await model.toggleShortcut(book.id, feature.id)) {
          _message('此插件已有两项快捷功能，请先取消一项');
        }
      }),
    );
  }

  bool _scroll(ScrollNotification event) {
    if (event.metrics.axis != Axis.vertical || event.depth != 0) return false;
    final now = _scrollClock.elapsedMilliseconds;
    if (event is ScrollStartNotification) {
      _dragging = event.dragDetails != null;
      if (_dragging) _scene.startDrag();
      _lastScrollAt = now;
    } else if (event is ScrollUpdateNotification &&
        _dragging &&
        event.dragDetails != null) {
      _scene.scroll(
        (event.scrollDelta ?? 0) / math.max(16, now - _lastScrollAt),
      );
      _lastScrollAt = now;
    } else if (event is ScrollEndNotification) {
      _dragging = false;
    }
    return false;
  }

  @override
  Widget build(BuildContext context) => ListenableBuilder(
    listenable: model,
    builder: (context, _) {
      final palette = StarPalette.of(context);
      _updateMotion();
      _externalNavigation();
      return AnnotatedRegion<SystemUiOverlayStyle>(
        value: palette.light
            ? SystemUiOverlayStyle.dark.copyWith(
                systemNavigationBarColor: palette.background,
              )
            : SystemUiOverlayStyle.light.copyWith(
                systemNavigationBarColor: palette.background,
              ),
        child: Scaffold(
          resizeToAvoidBottomInset: true,
          body: Stack(
            fit: StackFit.expand,
            children: [
              RepaintBoundary(
                child: CustomPaint(painter: StarSkyPainter(palette, _scene)),
              ),
              SafeArea(
                bottom: false,
                child: NavigatorPopHandler<void>(
                  onPopWithResult: (_) => _navigator.currentState!.pop(),
                  child: HeroControllerScope(
                    controller: _hero,
                    child: Navigator(
                      key: _navigator,
                      onGenerateRoute: (_) => StarPageRoute(
                        builder: (_) => _RootStarPage(this),
                        still: true,
                      ),
                    ),
                  ),
                ),
              ),
            ],
          ),
          bottomNavigationBar:
              MediaQuery.viewInsetsOf(context).bottom > 0 &&
                  _map(state['session']).isEmpty
              ? null
              : SafeArea(
                  top: false,
                  minimum: const EdgeInsets.fromLTRB(16, 8, 16, 14),
                  child: Column(
                    mainAxisSize: MainAxisSize.min,
                    children: [
                      if (_map(state['session']) case final session
                          when session.isNotEmpty &&
                              session['starting'] != true)
                        _WaterStrip(host: this, session: session),
                      if (MediaQuery.viewInsetsOf(context).bottom == 0) ...[
                        if (_map(state['session']).isNotEmpty)
                          const SizedBox(height: 8),
                        _StarDock(host: this),
                      ],
                    ],
                  ),
                ),
        ),
      );
    },
  );
}

// The nested navigator retains the library's query and scroll position while
// details open over it. The two tabs share the same native state and stop bar.
class _RootStarPage extends StatefulWidget {
  const _RootStarPage(this.host);
  final _StarShellState host;
  @override
  State<_RootStarPage> createState() => _RootStarPageState();
}

class _RootStarPageState extends State<_RootStarPage> {
  _StarShellState get host => widget.host;
  @override
  Widget build(BuildContext context) => ListenableBuilder(
    listenable: Listenable.merge([host.model, host._tabSelection]),
    builder: (context, _) {
      final tab = host._tab;
      final animation = host._dockPage;
      return AnimatedBuilder(
        animation: animation,
        builder: (context, child) {
          final value = !host._still && animation.isAnimating
              ? _curve.transform(animation.value)
              : 1.0;
          return Opacity(
            opacity: .88 + .12 * value,
            child: Transform.translate(
              offset: Offset(0, 6 * (1 - value)),
              child: child,
            ),
          );
        },
        child: IndexedStack(
          index: tab,
          children: [
            TickerMode(enabled: tab == 0, child: _StarLibrary(host)),
            TickerMode(enabled: tab == 1, child: _StarProfile(host)),
          ],
        ),
      );
    },
  );
}

class StarPageRoute extends PageRouteBuilder<void> {
  StarPageRoute({
    required WidgetBuilder builder,
    required this.still,
    int enterMillis = 240,
    int exitMillis = 220,
    bool Function()? canFly,
  }) : _canFly = canFly,
       _flight = ValueNotifier(!still && canFly != null),
       super(
         transitionDuration: Duration(milliseconds: still ? 0 : enterMillis),
         reverseTransitionDuration: Duration(
           milliseconds: still ? 0 : exitMillis,
         ),
         pageBuilder: (context, _, _) => builder(context),
       );

  final bool still;
  final bool Function()? _canFly;
  final ValueNotifier<bool> _flight;

  void finishOnTabSwitch() {
    controller?.reverseDuration = Duration.zero;
    _flight.value = false;
  }

  @override
  bool didPop(void result) {
    if (_flight.value && !(_canFly?.call() ?? false)) _flight.value = false;
    return super.didPop(result);
  }

  @override
  Widget buildTransitions(
    BuildContext context,
    Animation<double> animation,
    Animation<double> secondaryAnimation,
    Widget child,
  ) {
    final handoff = secondaryAnimation.drive(
      Tween(
        begin: 1.0,
        end: 0.0,
      ).chain(CurveTween(curve: const Interval(0, .34, curve: _curve))),
    );
    return _ArrivalFade(
      opacity: handoff,
      child: still
          ? child
          : _ArrivalFade(
              opacity: animation.drive(
                CurveTween(curve: const Interval(.10, .59, curve: _curve)),
              ),
              child: _canFly != null
                  ? child
                  : SlideTransition(
                      position: animation.drive(
                        Tween(
                          begin: const Offset(.025, 0),
                          end: Offset.zero,
                        ).chain(CurveTween(curve: _flightCurve)),
                      ),
                      child: child,
                    ),
            ),
    );
  }

  @override
  void dispose() {
    _flight.dispose();
    super.dispose();
  }
}

class _StarLibrary extends StatelessWidget {
  const _StarLibrary(this.host);
  final _StarShellState host;

  @override
  Widget build(BuildContext context) {
    final model = host.model;
    final plugins = [
      ...model.builtin,
      ...model.extensions.where((plugin) => plugin.enabled),
    ];
    return ValueListenableBuilder<TextEditingValue>(
      valueListenable: host._query,
      builder: (context, query, _) {
        final term = query.text.trim().toLowerCase();
        return NotificationListener<ScrollNotification>(
          onNotification: host._scroll,
          child: CustomScrollView(
            controller: host._libraryScroll,
            scrollCacheExtent: const ScrollCacheExtent.pixels(160),
            slivers: [
              SliverToBoxAdapter(
                child: _StarColumn(
                  children: [
                    const SizedBox(height: 14),
                    TextField(
                      controller: host._query,
                      decoration: InputDecoration(
                        hintText: '搜索插件或功能',
                        prefixIcon: const Icon(Icons.search, size: 19),
                        suffixIcon: term.isEmpty
                            ? null
                            : IconButton(
                                tooltip: '清除搜索',
                                onPressed: host._query.clear,
                                icon: const Icon(Icons.close, size: 18),
                              ),
                        isDense: true,
                        border: OutlineInputBorder(
                          borderRadius: BorderRadius.circular(14),
                        ),
                        contentPadding: const EdgeInsets.symmetric(
                          vertical: 11,
                          horizontal: 11,
                        ),
                      ),
                    ),
                    const SizedBox(height: 12),
                    if (!model.loaded && model.error == null)
                      const LinearProgressIndicator(),
                    if (model.error != null || model.catalogError != null)
                      TextButton(
                        onPressed: model.refresh,
                        child: Text(
                          '${model.error ?? model.catalogError} · 重试',
                        ),
                      ),
                    Row(
                      children: [
                        Expanded(
                          child: Text(
                            '${plugins.length} 个插件',
                            style: TextStyle(
                              fontSize: 12,
                              color: StarPalette.of(context).muted,
                            ),
                          ),
                        ),
                        TextButton.icon(
                          onPressed: host._openDirectory,
                          icon: const Icon(Icons.add, size: 17),
                          label: const Text('添加插件'),
                        ),
                      ],
                    ),
                    if (term.isNotEmpty)
                      _SearchResults(host: host, plugins: plugins, term: term),
                    const SizedBox(height: 10),
                  ],
                ),
              ),
              if (term.isEmpty)
                SliverList.builder(
                  itemCount: plugins.length,
                  itemBuilder: (context, index) {
                    final plugin = plugins[index];
                    if (model.expanded.contains(plugin.id)) {
                      host._scheduleCards(plugin);
                    }
                    return _StarColumn(
                      children: [
                        _StarCard(
                          key: ValueKey(plugin.id),
                          host: host,
                          book: plugin,
                        ),
                        const SizedBox(height: 14),
                      ],
                    );
                  },
                ),
              if (term.isEmpty && plugins.isNotEmpty)
                SliverToBoxAdapter(
                  child: _StarColumn(
                    children: [
                      Padding(
                        padding: const EdgeInsets.only(top: 10, bottom: 6),
                        child: Text(
                          '点击星体展开。每颗星最多显示两项快捷功能，详情页可查看全部。',
                          style: TextStyle(
                            color: StarPalette.of(context).muted,
                            fontSize: 12,
                          ),
                        ),
                      ),
                    ],
                  ),
                ),
              const SliverPadding(padding: EdgeInsets.only(bottom: 12)),
            ],
          ),
        );
      },
    );
  }
}

class _StarColumn extends StatelessWidget {
  const _StarColumn({required this.children});
  final List<Widget> children;
  @override
  Widget build(BuildContext context) => Align(
    alignment: Alignment.topCenter,
    child: ConstrainedBox(
      constraints: const BoxConstraints(maxWidth: 480),
      child: Padding(
        padding: const EdgeInsets.symmetric(horizontal: 18),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: children,
        ),
      ),
    ),
  );
}

class _SearchResults extends StatelessWidget {
  const _SearchResults({
    required this.host,
    required this.plugins,
    required this.term,
  });
  final _StarShellState host;
  final List<ShelfEntry> plugins;
  final String term;

  @override
  Widget build(BuildContext context) {
    final results = <Widget>[];
    for (final book in plugins) {
      if (book.title.toLowerCase().contains(term)) {
        results.add(
          _Row(
            title: book.title,
            subtitle: book.publisher,
            icon: Icons.bubble_chart_outlined,
            onTap: () => unawaited(host._openPlugin(book)),
          ),
        );
      }
      for (final feature in host.features(book)) {
        final builtin = book.id.startsWith('builtin.');
        final title = book.usesOfficialTheme
            ? _titles[feature.id] ?? feature.title
            : feature.title;
        if ([
          title,
          feature.title,
          if (builtin) feature.description,
        ].any((s) => s.toLowerCase().contains(term))) {
          results.add(
            _Row(
              title: title,
              subtitle: book.title,
              icon: _icons[feature.id] ?? Icons.notes_outlined,
              onTap: () => host._feature(book, feature),
            ),
          );
        }
      }
    }
    return _Surface(
      child: results.isEmpty
          ? const Padding(
              padding: EdgeInsets.all(22),
              child: Text('这片星域暂时没有结果', textAlign: TextAlign.center),
            )
          : Column(children: results),
    );
  }
}

class _StarCard extends StatefulWidget {
  const _StarCard({super.key, required this.host, required this.book});
  final _StarShellState host;
  final ShelfEntry book;
  @override
  State<_StarCard> createState() => _StarCardState();
}

class _StarCardState extends State<_StarCard>
    with SingleTickerProviderStateMixin {
  late final _spread = AnimationController(vsync: this, value: _open ? 1 : 0);
  final _anchors = _OrbitAnchors();
  _StarShellState get host => widget.host;
  ShelfEntry get book => widget.book;
  bool get _open => host.model.expanded.contains(book.id);

  @override
  void initState() {
    super.initState();
    if (_open) host._scene.guides.add(this);
  }

  @override
  void dispose() {
    host._scene.guides.remove(this);
    _spread.dispose();
    super.dispose();
  }

  void _toggle() {
    final next = !_open;
    if (next) {
      host._scene.guides.add(this);
    } else {
      host._scene.guides.remove(this);
    }
    if (host._still) {
      _spread.value = next ? 1 : 0;
    } else {
      _spread.animateTo(
        next ? 1 : 0,
        duration: Duration(
          milliseconds:
              ((next ? 340 : 210) * ((next ? 1.0 : 0.0) - _spread.value).abs())
                  .round(),
        ),
      );
    }
    host._pulse(next ? 1 : -1);
    unawaited(host._run(() => host.model.toggleExpanded(book.id)));
  }

  @override
  Widget build(BuildContext context) {
    final palette = StarPalette.of(context);
    final tint = palette.tint(book.id);
    final features = host.features(book);
    final quick = starQuickItems(book.id, features, host.model.shortcuts);
    final progress = host._still
        ? AlwaysStoppedAnimation<double>(_open ? 1 : 0)
        : _spread;
    return _Surface(
      padding: const EdgeInsets.fromLTRB(16, 16, 16, 0),
      child: _StarTrace(
        host: host,
        id: book.id,
        anchors: _anchors,
        pins: [
          for (final item in quick) _anchors.feature(item.id),
          _anchors.end,
        ],
        progress: progress,
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            Row(
              mainAxisAlignment: MainAxisAlignment.spaceBetween,
              children: [
                Flexible(
                  child: Text(
                    _family(book.id),
                    maxLines: 1,
                    overflow: TextOverflow.ellipsis,
                    style: TextStyle(
                      color: palette.muted,
                      fontFamily: _mono,
                      fontSize: 10,
                      letterSpacing: .9,
                    ),
                  ),
                ),
                const SizedBox(width: 6),
                Flexible(
                  child: Row(
                    mainAxisSize: MainAxisSize.min,
                    children: [
                      Icon(Icons.circle, size: 5, color: tint),
                      const SizedBox(width: 6),
                      Flexible(
                        child: Text(
                          _status(host, book),
                          maxLines: 1,
                          overflow: TextOverflow.ellipsis,
                          style: TextStyle(color: palette.muted, fontSize: 12),
                        ),
                      ),
                    ],
                  ),
                ),
              ],
            ),
            Semantics(
              button: true,
              expanded: _open,
              label: '${book.title}快捷入口',
              child: InkWell(
                onTap: _toggle,
                splashFactory: NoSplash.splashFactory,
                highlightColor: tint.withValues(alpha: .04),
                borderRadius: BorderRadius.circular(12),
                child: _StarHeader(
                  host: host,
                  book: book,
                  anchors: _anchors,
                  detail: false,
                  spread: progress,
                  expanded: _open,
                ),
              ),
            ),
            AnimatedBuilder(
              animation: progress,
              child: _quickPanel(context, features, quick, tint),
              builder: (_, child) {
                if (progress.value == 0 && !_open) {
                  return const SizedBox.shrink();
                }
                return ExcludeFocus(
                  excluding: !_open,
                  child: ExcludeSemantics(
                    excluding: !_open,
                    child: IgnorePointer(
                      ignoring: !_open,
                      child: ClipRect(
                        child: Align(
                          alignment: Alignment.topCenter,
                          heightFactor: _curve.transform(progress.value),
                          child: child,
                        ),
                      ),
                    ),
                  ),
                );
              },
            ),
          ],
        ),
      ),
    );
  }

  Widget _quickPanel(
    BuildContext context,
    List<ArchiveFeature> features,
    List<ArchiveFeature> quick,
    Color tint,
  ) {
    final palette = StarPalette.of(context);
    final error = host.model.starCardErrors[book.id];
    final builtIn = book.usesOfficialTheme;
    final pages = builtIn || book.wplug;
    final buttons = [
      for (var i = 0; i < quick.length; i++)
        _OrbitButton(
          id: builtIn ? quick[i].id : null,
          title: builtIn
              ? _titles[quick[i].id] ?? quick[i].title
              : quick[i].title,
          heading: _anchors.featureTitle(quick[i].id),
          tint: tint,
          pin: _anchors.feature(quick[i].id),
          primary: i == 0,
          onTap: () => host._feature(
            book,
            quick[i],
            source: _anchors.featureTitle(quick[i].id),
          ),
        ),
    ];
    final stacked =
        MediaQuery.sizeOf(context).width <= 365 ||
        MediaQuery.textScalerOf(context).scale(12) > 17;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        Divider(color: palette.line, height: 1),
        Padding(
          padding: const EdgeInsets.symmetric(vertical: 9),
          child: Row(
            children: [
              Expanded(
                child: Align(
                  alignment: Alignment.centerLeft,
                  child: ColoredBox(
                    color: palette.surface,
                    child: Text(
                      '快捷功能',
                      style: TextStyle(fontSize: 12, color: palette.muted),
                    ),
                  ),
                ),
              ),
              Text(
                '${quick.length}/2',
                style: TextStyle(fontFamily: _mono, fontSize: 10, color: tint),
              ),
            ],
          ),
        ),
        if (error != null)
          TextButton(
            onPressed: () => unawaited(
              host._run(() => host.model.ensureStarCards(book.id, retry: true)),
            ),
            child: Text('$error · 重试'),
          )
        else if (!pages && !host.model.starCards.containsKey(book.id))
          const Padding(
            padding: EdgeInsets.all(12),
            child: LinearProgressIndicator(minHeight: 2),
          )
        else if (stacked)
          Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            spacing: 8,
            children: buttons,
          )
        else
          Row(
            spacing: 8,
            children: [for (final button in buttons) Expanded(child: button)],
          ),
        Padding(
          padding: const EdgeInsets.only(top: 5, bottom: 7),
          child: TextButton(
            onPressed: () =>
                unawaited(host._openPlugin(book, source: _anchors)),
            child: Row(
              mainAxisSize: MainAxisSize.min,
              children: [
                _OrbitPin(_anchors.end, tint, diamond: true),
                const SizedBox(width: 8),
                Flexible(
                  child: Text(
                    features.isEmpty
                        ? '查看全部 ↗'
                        : '查看全部 ${features.length} 项${pages ? '功能' : '卡片'} ↗',
                  ),
                ),
              ],
            ),
          ),
        ),
      ],
    );
  }
}

String _family(String id) => switch (id) {
  'builtin.water' => 'WATER & LIFE',
  'builtin.door' => 'DORM ACCESS',
  'builtin.weilai' => 'WEILAI CAMPUS',
  _ => 'PLUGIN',
};
String _subtitle(ShelfEntry book) => switch (book.id) {
  'builtin.water' => '取水、设备与钱包',
  'builtin.door' => '开门与操作回执',
  'builtin.weilai' => '扫码、设备与充值',
  _ => book.publisher,
};
String _status(_StarShellState host, ShelfEntry book) => switch (book.id) {
  'builtin.water' =>
    _map(host.state['session']).isEmpty
        ? '待机'
        : _map(host.state['session'])['starting'] == true
        ? '正在启动'
        : '正在取水',
  'builtin.door' => _map(host.state['door'])['bound'] == true ? '已绑定' : '未绑定',
  _ => book.status,
};

class _StarHeader extends StatelessWidget {
  const _StarHeader({
    required this.host,
    required this.book,
    required this.detail,
    required this.anchors,
    required this.spread,
    this.expanded = false,
  });
  final _StarShellState host;
  final ShelfEntry book;
  final _OrbitAnchors anchors;
  final bool detail, expanded;
  final Animation<double> spread;

  @override
  Widget build(BuildContext context) => LayoutBuilder(
    builder: (context, constraints) {
      final palette = StarPalette.of(context);
      final narrow = constraints.maxWidth < 355;
      final textScale = MediaQuery.textScalerOf(context).scale(16) / 16;
      final edge =
          (detail ? (narrow ? 108.0 : 122.0) : (narrow ? 132.0 : 160.0)) *
          (textScale > 1.45 ? .72 : 1);
      final core = StarPlanet(
        id: book.id,
        scene: host._scene,
        morph: AlwaysStoppedAnimation<double>(detail ? 1 : 0),
        spread: spread,
        still: host._still,
        edge: edge,
      );
      return ConstrainedBox(
        constraints: BoxConstraints(
          minHeight: detail ? edge + 20 : (narrow ? 156 : 175),
        ),
        child: Row(
          children: [
            SizedBox.square(
              key: anchors.planet,
              dimension: edge,
              child: _DestinationHero(
                gated: detail,
                child: Hero(
                  tag: 'planet:${book.id}',
                  curve: _flightCurve,
                  reverseCurve: _flightCurve,
                  transitionOnUserGestures: true,
                  createRectTween: (begin, end) =>
                      _OrbitFlightTween(begin: begin, end: end),
                  flightShuttleBuilder:
                      (context, progress, direction, from, to) {
                        final pushing = direction == HeroFlightDirection.push;
                        final origin = pushing ? from : to;
                        final target = pushing ? to : from;
                        final startSpread = origin
                            .findAncestorWidgetOfExactType<_StarHeader>()!
                            .spread
                            .value;
                        return CustomPaint(
                          key: ValueKey('planet-flight:${book.id}'),
                          painter: _FlightTrail(
                            progress,
                            _heroRect(origin).center,
                            _heroRect(target).center,
                            palette.tint(book.id),
                            orbit: true,
                          ),
                          child: LayoutBuilder(
                            builder: (_, bounds) => StarPlanet(
                              id: book.id,
                              scene: host._scene,
                              morph: progress,
                              spread: progress.drive(
                                Tween(begin: startSpread, end: 1.0),
                              ),
                              still: host._still,
                              edge: bounds.maxWidth,
                            ),
                          ),
                        );
                      },
                  child: core,
                ),
              ),
            ),
            SizedBox(width: narrow ? 9 : 14),
            Expanded(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  _DestinationHero(
                    gated: detail,
                    child: _RouteTitle(
                      key: anchors.title,
                      tag: 'name:${book.id}',
                      title: book.title,
                      maxLines: 2,
                      style: TextStyle(
                        fontFamily: _serif,
                        fontWeight: FontWeight.w500,
                        fontSize: detail
                            ? 30
                            : narrow
                            ? 25
                            : 29,
                        height: 1.22,
                        color: palette.ink,
                      ),
                    ),
                  ),
                  const SizedBox(height: 8),
                  _RouteArrival(
                    start: .48,
                    enabled: detail,
                    child: DecoratedBox(
                      decoration: BoxDecoration(
                        border: Border(
                          left: BorderSide(
                            color: palette.tint(book.id).withValues(alpha: .48),
                          ),
                        ),
                      ),
                      child: Padding(
                        padding: const EdgeInsets.only(left: 7),
                        child: Text(
                          _subtitle(book),
                          maxLines: 2,
                          overflow: TextOverflow.ellipsis,
                          style: TextStyle(color: palette.muted, fontSize: 13),
                        ),
                      ),
                    ),
                  ),
                  if (!detail &&
                      book.id.startsWith('builtin.') &&
                      textScale <= 1.45) ...[
                    const SizedBox(height: 12),
                    Text(
                      book.id == 'builtin.water'
                          ? 'A MOMENT TO REFRESH'
                          : 'A LITTLE CLOSER TO HOME',
                      style: TextStyle(
                        color: palette.muted,
                        fontFamily: _mono,
                        fontSize: 10,
                        letterSpacing: .55,
                      ),
                    ),
                  ],
                ],
              ),
            ),
            if (!detail)
              AnimatedRotation(
                turns: expanded ? .5 : 0,
                duration: host._still
                    ? Duration.zero
                    : const Duration(milliseconds: 260),
                child: Icon(
                  Icons.keyboard_arrow_down,
                  color: palette.muted,
                  size: 16,
                ),
              ),
          ],
        ),
      );
    },
  );
}

class _PluginStarPage extends StatefulWidget {
  const _PluginStarPage({
    required this.host,
    required this.id,
    required this.anchors,
    this.focusCard,
  });
  final _StarShellState host;
  final String id;
  final String? focusCard;
  final _OrbitAnchors anchors;

  @override
  State<_PluginStarPage> createState() => _PluginStarPageState();
}

class _PluginStarPageState extends State<_PluginStarPage>
    with TickerProviderStateMixin {
  final _target = GlobalKey();
  final _sectionHeading = GlobalKey();
  Map<GlobalKey, _DetailArrival>? _arrivals;
  final _lateFades = <GlobalKey, AnimationController>{};
  _OrbitAnchors get _anchors => widget.anchors;
  bool _focused = false;
  _StarShellState get host => widget.host;
  CatalogController get model => host.model;

  @override
  void initState() {
    super.initState();
    host._scene.guides.add(this);
    final book = model.book(widget.id);
    if (book != null && !book.wplug && !book.usesOfficialTheme) {
      unawaited(model.watch(widget.id));
    }
  }

  @override
  void dispose() {
    host._scene.guides.remove(this);
    if (model.watched == widget.id) unawaited(model.watch(null));
    for (final fade in _lateFades.values) {
      fade.dispose();
    }
    super.dispose();
  }

  Map<GlobalKey, _DetailArrival> _planArrivals(
    List<GlobalKey> pins,
    int? sectionIndex,
    Animation<double> route,
    bool still,
  ) {
    final previous = _arrivals;
    final next = <GlobalKey, _DetailArrival>{};
    for (final (i, pin) in [
      ...pins.indexed,
      if (sectionIndex != null) (sectionIndex, _sectionHeading),
    ]) {
      final known = previous?[pin];
      if (still) {
        next[pin] = _DetailArrival.added(kAlwaysCompleteAnimation);
      } else if (known != null) {
        next[pin] = known;
      } else if (previous == null) {
        next[pin] = _DetailArrival.onRoute(
          route,
          i,
          pins.length,
          lead: pin == _sectionHeading ? .03 : 0,
        );
      } else {
        final fade = AnimationController(
          vsync: this,
          duration: const Duration(milliseconds: 180),
        )..forward();
        _lateFades[pin] = fade;
        next[pin] = _DetailArrival.added(fade);
      }
    }
    _lateFades.removeWhere((pin, fade) {
      if (!still && next.containsKey(pin)) return false;
      fade.dispose();
      return true;
    });
    return _arrivals = next;
  }

  @override
  Widget build(BuildContext context) => ListenableBuilder(
    listenable: model,
    builder: (context, _) {
      final book = model.book(widget.id);
      if (book == null) {
        return const StarPage(title: '插件', children: [Text('插件暂不可用')]);
      }
      final builtin = book.usesOfficialTheme;
      final features = host.features(book);
      final error =
          model.starCardErrors[book.id] ??
          (model.watched == book.id ? model.cardError : null);
      final tint = StarPalette.of(context).tint(book.id);
      final account =
          book.enabled &&
          (book.wplug
              ? book.loginPage != null
              : book.hasLogin || (builtin && book.id != 'builtin.xiqueer'));
      final pins = [
        if (book.enabled)
          for (final feature in features) _anchors.feature(feature.id),
        if (account) _anchors.end,
      ];
      final route = ModalRoute.of(context);
      final clock = route?.animation ?? kAlwaysCompleteAnimation;
      final still = host._still || (route is StarPageRoute && route.still);
      final hasPages = builtin || book.wplug;
      final sectionStart = hasPages ? 1 : 0;
      final hasSection = book.enabled && features.length > sectionStart;
      final arrivals = _planArrivals(
        pins,
        hasSection ? sectionStart : null,
        clock,
        still,
      );
      if (!_focused &&
          widget.focusCard != null &&
          features.any((card) => card.id == widget.focusCard)) {
        WidgetsBinding.instance.addPostFrameCallback((_) {
          final anchor = _target.currentContext;
          if (mounted && !_focused && anchor != null) {
            _focused = true;
            Scrollable.ensureVisible(
              anchor,
              alignment: .25,
              duration: host._still
                  ? Duration.zero
                  : const Duration(milliseconds: 270),
              curve: _curve,
            );
          }
        });
      }
      return StarPage(
        children: [
          _StarTrace(
            host: host,
            id: book.id,
            anchors: _anchors,
            pins: pins,
            arrivals: arrivals,
            progress: still
                ? kAlwaysCompleteAnimation
                : clock.drive(
                    CurveTween(curve: const Interval(_traceBegin, _traceEnd)),
                  ),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                _StarHeader(
                  host: host,
                  book: book,
                  anchors: _anchors,
                  detail: true,
                  spread: const AlwaysStoppedAnimation<double>(1),
                ),
                if (book.enabled && hasPages && features.isNotEmpty) ...[
                  _featureRow(book, features.first, arrivals, primary: true),
                  const SizedBox(height: 18),
                ],
                if (hasSection) ...[
                  _ArrivalFade(
                    key: _sectionHeading,
                    opacity: arrivals[_sectionHeading]!.opacity,
                    child: Padding(
                      padding: const EdgeInsets.only(left: 33, bottom: 7),
                      child: Text(
                        hasPages ? '更多功能' : '插件卡片',
                        style: _heading(context, 16),
                      ),
                    ),
                  ),
                  for (var i = sectionStart; i < features.length; i++)
                    _featureRow(book, features[i], arrivals),
                ],
                if (account) ...[
                  const SizedBox(height: 18),
                  _ArrivalFade(
                    key: ObjectKey(_anchors.end),
                    opacity: arrivals[_anchors.end]!.opacity,
                    child: _pinnedRow(
                      _anchors.end,
                      tint,
                      _pluginAccount(book),
                      primary: true,
                    ),
                  ),
                ],
              ],
            ),
          ),
          if (!book.enabled)
            const Padding(
              padding: EdgeInsets.all(12),
              child: Text('在插件管理中启用此插件'),
            ),
          if (!book.wplug && !builtin && book.enabled) ...[
            if (error != null)
              TextButton(
                onPressed: () => unawaited(
                  host._run(() => model.ensureStarCards(book.id, retry: true)),
                ),
                child: Text('$error · 重试'),
              )
            else if (!model.starCards.containsKey(book.id))
              const Padding(
                padding: EdgeInsets.all(16),
                child: LinearProgressIndicator(),
              )
            else if (features.isEmpty)
              const Padding(padding: EdgeInsets.all(14), child: Text('插件暂无卡片')),
          ],
          if (book.wplug || book.enabled)
            _PluginPermissions(host: host, book: book),
        ],
      );
    },
  );

  Widget _pinnedRow(
    GlobalKey pin,
    Color tint,
    Widget content, {
    bool primary = false,
  }) => Row(
    children: [
      SizedBox(
        width: 33,
        child: Center(child: _OrbitPin(pin, tint, primary: primary)),
      ),
      Expanded(child: content),
    ],
  );

  Widget _pluginAccount(ShelfEntry book) {
    if (book.wplug) {
      final signedIn = model.pluginSessions[book.id];
      final login = book.loginPage;
      if (login == null) return const SizedBox.shrink();
      final label = switch ((book.official, book.id)) {
        (true, 'builtin.water') =>
          host.state['hasAppToken'] == true
              ? '管理用水账户'
              : host.state['waterLoginExpired'] == true
              ? '重新登录用水账户'
              : '用水登录',
        (true, 'builtin.door') =>
          _map(host.state['door'])['bound'] == true ? '管理门锁绑定' : '登录并绑定门锁',
        (true, 'builtin.weilai') => signedIn == true ? '管理校园账户' : '短信登录',
        _ => signedIn == true ? '管理插件账户' : '登录此插件',
      };
      return _Surface(
        child: _Row(
          title: label,
          subtitle: book.title,
          icon: Icons.key_outlined,
          tint: StarPalette.of(context).tint(book.id),
          onTap: () => unawaited(host._openWplugPage(book, login)),
        ),
      );
    }
    final (String label, String status, VoidCallback open) = switch (book.id) {
      'builtin.water' => (
        host.state['hasAppToken'] == true
            ? '管理用水账户'
            : host.state['waterLoginExpired'] == true
            ? '重新登录用水账户'
            : '用水登录',
        _text(host.state['accountSubtitle']),
        () => unawaited(
          host._run(
            () => model.starAction(
              host.state['hasAppToken'] == true ? 'accounts' : 'login',
            ),
          ),
        ),
      ),
      'builtin.door' => (
        _map(host.state['door'])['bound'] == true ? '管理门锁绑定' : '登录并绑定门锁',
        _text(_map(host.state['door'])['label'], _status(host, book)),
        () => unawaited(host._run(() => model.starAction('doorBinding'))),
      ),
      _ => (
        book.id == 'builtin.daomeng' ? '登录到梦空间' : '登录此插件',
        book.id == 'builtin.daomeng' ? '手机号与密码，或扫码' : '在${book.title}中登录',
        () => unawaited(
          host._run(
            () => book.id == 'builtin.daomeng'
                ? model.starAction('open', book.id)
                : model.openPluginLogin(book.id),
          ),
        ),
      ),
    };
    return _Surface(
      child: _Row(
        title: label,
        subtitle: status,
        icon: Icons.key_outlined,
        tint: StarPalette.of(context).tint(book.id),
        onTap: open,
      ),
    );
  }

  Widget _featureRow(
    ShelfEntry book,
    ArchiveFeature feature,
    Map<GlobalKey, _DetailArrival> arrivals, {
    bool primary = false,
  }) {
    final palette = StarPalette.of(context);
    final tint = palette.tint(book.id);
    final label = book.usesOfficialTheme
        ? _titles[feature.id] ?? feature.title
        : feature.title;
    final active = model.shortcuts.contains(
      CatalogController.keyFor(book.id, feature.id),
    );
    final opensPage = book.usesOfficialTheme || book.wplug;
    final pin = _anchors.feature(feature.id);
    final heading = _anchors.featureTitle(feature.id);
    final target = widget.focusCard == feature.id ? _target : null;
    final row = Row(
      children: [
        Expanded(
          child: InkWell(
            onTap: opensPage
                ? () => host._feature(book, feature, source: heading)
                : null,
            borderRadius: BorderRadius.circular(11),
            child: ConstrainedBox(
              constraints: BoxConstraints(minHeight: primary ? 96 : 72),
              child: Padding(
                padding: const EdgeInsets.symmetric(
                  horizontal: 10,
                  vertical: 12,
                ),
                child: Row(
                  children: [
                    _FeatureFlightIcon(
                      anchor: opensPage ? heading : null,
                      child: _IconTile(
                        (book.usesOfficialTheme ? _icons[feature.id] : null) ??
                            Icons.notes_outlined,
                        tint,
                      ),
                    ),
                    const SizedBox(width: 10),
                    Expanded(
                      child: Column(
                        crossAxisAlignment: CrossAxisAlignment.start,
                        children: [
                          if (primary)
                            Text(
                              '主要功能',
                              style: TextStyle(
                                color: palette.muted,
                                fontSize: 11,
                              ),
                            ),
                          if (opensPage)
                            _RouteTitle(
                              key: heading,
                              tag: ('feature', heading),
                              title: label,
                              trail: tint,
                              style: TextStyle(
                                color: primary ? tint : palette.ink,
                                fontSize: primary ? 18 : 16,
                                fontWeight: FontWeight.w600,
                              ),
                            )
                          else
                            Text(
                              label,
                              style: const TextStyle(
                                fontSize: 16,
                                fontWeight: FontWeight.w600,
                              ),
                            ),
                          if (feature.description.isNotEmpty)
                            Text(
                              feature.description,
                              style: TextStyle(
                                color: palette.muted,
                                fontSize: 13,
                                height: 1.5,
                              ),
                            ),
                        ],
                      ),
                    ),
                  ],
                ),
              ),
            ),
          ),
        ),
        IconButton(
          isSelected: active,
          tooltip: '${active ? '取消' : '添加'}快捷方式：$label',
          onPressed: () => host._shortcut(book, feature),
          icon: Icon(Icons.star_border, color: palette.muted),
          selectedIcon: Icon(Icons.star, color: tint),
        ),
      ],
    );
    return _ArrivalFade(
      key: ObjectKey(pin),
      opacity: arrivals[pin]!.opacity,
      child: _pinnedRow(
        pin,
        tint,
        primary
            ? _Surface(key: target, accent: tint, child: row)
            : Material(
                key: target,
                type: MaterialType.transparency,
                child: Ink(
                  decoration: BoxDecoration(
                    border: Border(top: BorderSide(color: palette.line)),
                  ),
                  child: row,
                ),
              ),
        primary: primary,
      ),
    );
  }
}

class _PluginPermissions extends StatelessWidget {
  const _PluginPermissions({required this.host, required this.book});
  final _StarShellState host;
  final ShelfEntry book;

  Future<void> _select(BuildContext context) async {
    final confirm = await showDialog<bool>(
      context: context,
      builder: (ctx) => AlertDialog(
        title: const Text('将文件交给插件'),
        content: Text('所选文件的内容将交给「${book.title}」。每次可选择一个不超过 128 KiB 的文件。'),
        actions: [
          TextButton(
            onPressed: () => Navigator.pop(ctx, false),
            child: const Text('取消'),
          ),
          FilledButton(
            onPressed: () => Navigator.pop(ctx, true),
            child: const Text('选择文件'),
          ),
        ],
      ),
    );
    if (confirm != true || !context.mounted) return;
    await host._run(() async {
      final cards = await host.model.selectPluginFile(book.id);
      if (cards == null || !context.mounted) return;
      await showDialog<void>(
        context: context,
        builder: (ctx) => AlertDialog(
          title: const Text('插件返回结果'),
          content: SingleChildScrollView(
            child: Column(
              mainAxisSize: MainAxisSize.min,
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                if (cards.isEmpty) const Text('插件未返回内容'),
                for (final card in cards) ...[
                  Text(card.title),
                  Text(card.description),
                  const SizedBox(height: 10),
                ],
              ],
            ),
          ),
          actions: [
            TextButton(
              onPressed: () => Navigator.pop(ctx),
              child: const Text('关闭'),
            ),
          ],
        ),
      );
    });
  }

  @override
  Widget build(BuildContext context) {
    if (book.capabilities.isEmpty) return const SizedBox.shrink();
    return Padding(
      padding: const EdgeInsets.only(top: 16),
      child: _Surface(
        child: Column(
          children: [
            for (final capability in book.capabilities)
              SwitchListTile(
                title: Text(
                  capability.required
                      ? '${capability.title}（必需）'
                      : capability.title,
                ),
                subtitle: Text(capability.description),
                value: capability.granted,
                onChanged: capability.grantable
                    ? (value) => unawaited(
                        host._run(
                          () => host.model.setCapabilityGranted(
                            book.id,
                            capability.id,
                            value,
                          ),
                        ),
                      )
                    : null,
              ),
            if (book.declaredProtocol == 2 &&
                book.capabilities.any(
                  (cap) =>
                      cap.id == 'host.storage.selected.read' &&
                      cap.grantable &&
                      cap.granted,
                ))
              _Row(
                title: '选择文件交给插件',
                subtitle: '一次一个文件 · 最大 128 KiB',
                icon: Icons.upload_file_outlined,
                onTap: () => unawaited(_select(context)),
              ),
          ],
        ),
      ),
    );
  }
}

class StarPage extends StatelessWidget {
  const StarPage({
    super.key,
    this.title = '',
    this.heading,
    this.onRefresh,
    required this.children,
  });
  final String title;
  final Widget? heading;
  final RefreshCallback? onRefresh;
  final List<Widget> children;

  @override
  Widget build(BuildContext context) {
    final refresh = onRefresh;
    final page = SingleChildScrollView(
      physics: refresh == null ? null : const AlwaysScrollableScrollPhysics(),
      child: _StarColumn(
        children: [
          const SizedBox(height: 14),
          Align(
            alignment: Alignment.centerLeft,
            child: TextButton.icon(
              onPressed: () => Navigator.of(context).maybePop(),
              icon: const Icon(Icons.arrow_back, size: 16),
              label: const Text('返回'),
            ),
          ),
          if (heading != null || title.isNotEmpty) ...[
            const SizedBox(height: 8),
            heading ?? Text(title, style: _heading(context, 30)),
            const SizedBox(height: 16),
          ],
          ...children,
          const SizedBox(height: 24),
        ],
      ),
    );
    return refresh == null
        ? page
        : RefreshIndicator(onRefresh: refresh, child: page);
  }
}

TextStyle _heading(BuildContext context, double size) => TextStyle(
  color: StarPalette.of(context).ink,
  fontFamily: _serif,
  fontSize: size,
  fontWeight: FontWeight.w700,
);

class _Surface extends StatelessWidget {
  const _Surface({
    super.key,
    required this.child,
    this.padding = EdgeInsets.zero,
    this.accent,
  });
  final Widget child;
  final EdgeInsets padding;
  final Color? accent;

  @override
  Widget build(BuildContext context) {
    final palette = StarPalette.of(context);
    final tint = accent;
    final content = Padding(padding: padding, child: child);
    return Material(
      color: palette.surface,
      shape: RoundedRectangleBorder(
        borderRadius: BorderRadius.circular(17),
        side: BorderSide(color: tint?.withValues(alpha: .32) ?? palette.line),
      ),
      clipBehavior: Clip.antiAlias,
      child: tint == null
          ? content
          : Ink(
              decoration: BoxDecoration(
                gradient: LinearGradient(
                  colors: [
                    Color.alphaBlend(
                      tint.withValues(alpha: palette.light ? .07 : .16),
                      palette.surface,
                    ),
                    palette.surface,
                  ],
                ),
              ),
              child: content,
            ),
    );
  }
}

class _IconTile extends StatelessWidget {
  const _IconTile(this.icon, this.tint);
  final IconData icon;
  final Color tint;

  @override
  Widget build(BuildContext context) => Container(
    width: 32,
    height: 32,
    decoration: BoxDecoration(
      color: tint.withValues(alpha: .10),
      borderRadius: BorderRadius.circular(9),
    ),
    child: Icon(icon, color: tint, size: 19),
  );
}

class _Row extends StatelessWidget {
  const _Row({
    required this.title,
    this.subtitle = '',
    this.icon,
    this.onTap,
    this.trailing,
    this.tint,
  });
  final String title, subtitle;
  final IconData? icon;
  final VoidCallback? onTap;
  final Widget? trailing;
  final Color? tint;
  @override
  Widget build(BuildContext context) => ListTile(
    minTileHeight: 49,
    leading: icon == null
        ? null
        : _IconTile(icon!, tint ?? StarPalette.of(context).neutral),
    title: Text(title),
    subtitle: subtitle.isEmpty ? null : Text(subtitle),
    onTap: onTap,
    trailing:
        trailing ??
        (onTap == null ? null : const Icon(Icons.chevron_right, size: 18)),
  );
}

class _OrbitButton extends StatelessWidget {
  const _OrbitButton({
    required this.id,
    required this.heading,
    required this.title,
    required this.tint,
    required this.pin,
    required this.primary,
    required this.onTap,
  });
  final String? id;
  final GlobalKey heading;
  final String title;
  final Color tint;
  final GlobalKey pin;
  final bool primary;
  final VoidCallback onTap;
  @override
  Widget build(BuildContext context) => OutlinedButton(
    style: OutlinedButton.styleFrom(
      minimumSize: const Size(0, 52),
      alignment: Alignment.centerLeft,
      padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 9),
      backgroundColor: primary ? StarPalette.of(context).selection : null,
      foregroundColor: StarPalette.of(context).ink,
      side: BorderSide(color: StarPalette.of(context).line),
      shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(10)),
      textStyle: const TextStyle(
        fontSize: 13,
        fontWeight: FontWeight.w600,
        fontFamily: 'Roboto',
        fontFamilyFallback: [_serif],
      ),
    ),
    onPressed: onTap,
    child: Row(
      children: [
        _OrbitPin(pin, tint, primary: primary),
        const SizedBox(width: 8),
        Expanded(
          child: id == null
              ? Text(title)
              : _RouteTitle(
                  key: heading,
                  tag: ('feature', heading),
                  title: title,
                  trail: tint,
                  style: TextStyle(
                    fontSize: 13,
                    fontWeight: FontWeight.w600,
                    color: StarPalette.of(context).ink,
                  ),
                ),
        ),
      ],
    ),
  );
}

class _StarProfile extends StatelessWidget {
  const _StarProfile(this.host);
  final _StarShellState host;
  @override
  Widget build(BuildContext context) => SingleChildScrollView(
    child: _StarColumn(
      children: [
        const SizedBox(height: 23),
        Text('我的空间', style: _heading(context, 32)),
        const SizedBox(height: 14),
        Text('显示与动效', style: _heading(context, 18)),
        const SizedBox(height: 7),
        _Surface(
          child: Column(
            children: [
              ListTile(
                title: const Text('外观模式'),
                trailing: DropdownButton<ThemeMode>(
                  value: host.model.theme,
                  items: const [
                    DropdownMenuItem(
                      value: ThemeMode.system,
                      child: Text('跟随系统'),
                    ),
                    DropdownMenuItem(value: ThemeMode.light, child: Text('白天')),
                    DropdownMenuItem(value: ThemeMode.dark, child: Text('夜晚')),
                  ],
                  onChanged: (mode) {
                    if (mode != null) {
                      unawaited(host._run(() => host.model.setTheme(mode)));
                    }
                  },
                ),
              ),
              SwitchListTile(
                title: const Text('减少动态效果'),
                value: host.model.reduced,
                onChanged: (value) =>
                    unawaited(host._run(() => host.model.setReduced(value))),
              ),
              SwitchListTile(
                title: const Text('省电模式'),
                value: host.model.power,
                onChanged: (value) => unawaited(
                  host._run(
                    () => host.model.setStarPreferences(lowPower: value),
                  ),
                ),
              ),
              ListTile(
                title: const Text('背景粒子加速强度'),
                subtitle: Wrap(
                  spacing: 6,
                  children: [
                    for (final (id, label) in const [
                      ('soft', '柔和'),
                      ('normal', '标准'),
                      ('vivid', '强烈'),
                    ])
                      ChoiceChip(
                        label: Text(label),
                        selected: host.model.intensity == id,
                        onSelected: (_) {
                          unawaited(
                            host._run(
                              () => host.model.setStarPreferences(
                                particleIntensity: id,
                              ),
                            ),
                          );
                          WidgetsBinding.instance.addPostFrameCallback(
                            (_) => host._pulse(),
                          );
                        },
                      ),
                  ],
                ),
              ),
            ],
          ),
        ),
        const SizedBox(height: 16),
        _Surface(
          child: _Row(
            title: '关于 WaterWidget',
            subtitle: host.model.version,
            icon: Icons.info_outline,
            onTap: () => showLicensePage(
              context: context,
              applicationName: 'WaterWidget',
              applicationVersion: host.model.version,
            ),
          ),
        ),
        const SizedBox(height: 18),
      ],
    ),
  );
}
