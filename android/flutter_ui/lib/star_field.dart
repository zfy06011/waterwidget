import 'dart:async';
import 'dart:math' as math;

import 'package:flutter/material.dart';
import 'package:flutter/rendering.dart' show ScrollCacheExtent;
import 'package:flutter/services.dart';
import 'package:flutter_localizations/flutter_localizations.dart';

import 'archive/archive_entry.dart';
import 'archive_app.dart' show PluginDirectory;
import 'catalog_controller.dart';
import 'star_field_motion.dart';

part 'star_field_services.dart';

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
};
const _icons = {
  'water.start': Icons.water_drop_outlined,
  'water.devices': Icons.devices_other_outlined,
  'water.wallet': Icons.account_balance_wallet_outlined,
  'water.tasks': Icons.checklist_outlined,
  'water.account': Icons.person_outline,
  'door.open': Icons.sensor_door_outlined,
  'door.history': Icons.history,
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
    colorScheme: ColorScheme.fromSeed(
      seedColor: palette.life,
      brightness: palette.light ? Brightness.light : Brightness.dark,
      surface: palette.surface,
      onSurface: palette.ink,
    ),
    scaffoldBackgroundColor: palette.background,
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
  final _morphs = <String, AnimationController>{};
  final _scheduledCards = <String>{};
  final _scrollClock = Stopwatch()..start();
  late final _scene = StarScene(this);
  late final _dockOrbit = AnimationController(vsync: this);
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
      _dockSwitch?.cancel();
      _dockSwitch = null;
      _dockOrbit.reset();
      _dockPage.value = 1;
    }
    if (mounted) setState(_updateMotion);
  }

  @override
  void dispose() {
    WidgetsBinding.instance.removeObserver(this);
    model.removeListener(_externalNavigation);
    _dockSwitch?.cancel();
    for (final morph in _morphs.values) {
      morph.dispose();
    }
    _dockOrbit.dispose();
    _dockPage.dispose();
    _tabSelection.dispose();
    _scene.dispose();
    _libraryScroll.dispose();
    _query.dispose();
    super.dispose();
  }

  void _pulse([int direction = 1]) => _scene.pulse(direction, model.intensity);

  void _switchTab(int index) {
    _dockSwitch?.cancel();
    _dockSwitch = null;
    _dockOrbit.reset();
    final nav = _navigator.currentState!;
    nav.popUntil((route) => route.isFirst);
    if (index == _tab) return;
    void change() {
      if (!mounted) return;
      setState(() => _tabSelection.value = index);
      if (!_still && _foreground) _dockPage.forward(from: 0);
    }

    if (_still || !_foreground) {
      change();
      return;
    }
    _dockDirection = index == 1 ? 1 : -1;
    _dockOrbit.duration = Duration(
      milliseconds: switch (model.intensity) {
        'soft' => 440,
        'vivid' => 560,
        _ => 500,
      },
    );
    _dockOrbit.forward();
    _pulse(_dockDirection);
    _dockSwitch = Timer(const Duration(milliseconds: 82), change);
  }

  AnimationController _morph(String id) =>
      _morphs.putIfAbsent(id, () => AnimationController(vsync: this, value: 0));

  void _morphTo(String id, double target) {
    final animation = _morph(id);
    if (_still || !_foreground) {
      animation.value = target;
      return;
    }
    _scene.fly(id, target == 1);
    final reference = target == 1 ? 730 : 590;
    animation.animateTo(
      target,
      duration: Duration(
        milliseconds: math.max(
          180,
          ((animation.value - target).abs() * reference).round(),
        ),
      ),
      curve: Curves.easeInOutCubic,
    );
  }

  StarPageRoute _page(WidgetBuilder builder, {bool shared = false}) =>
      StarPageRoute(
        builder: builder,
        still: _still || !_foreground,
        shared: shared,
      );

  Future<void> _openPlugin(ShelfEntry plugin, {String? card}) async {
    FocusManager.instance.primaryFocus?.unfocus();
    _morphTo(plugin.id, 1);
    await _navigator.currentState!.push<void>(
      _page(
        (_) => _PluginStarPage(
          host: this,
          id: plugin.id,
          focusCard: card,
          onExit: () => _morphTo(plugin.id, 0),
        ),
        shared: true,
      ),
    );
  }

  void _openService(String id) {
    if (!_titles.containsKey(id)) return;
    _pulse();
    _navigator.currentState?.push<void>(
      _page((_) => _ServicePage(host: this, id: id)),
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

  void _scheduleCards(ShelfEntry plugin) {
    if (plugin.id.startsWith('builtin.') ||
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
      book.id.startsWith('builtin.')
      ? book.features
      : model.starCards[book.id] ?? const [];

  void _feature(ShelfEntry book, ArchiveFeature feature) {
    if (book.id.startsWith('builtin.')) {
      _openService(feature.id);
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
          final value = animation.isAnimating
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
    required bool still,
    bool shared = false,
  }) : super(
         transitionDuration: still
             ? Duration.zero
             : Duration(milliseconds: shared ? 400 : 270),
         reverseTransitionDuration: still
             ? Duration.zero
             : const Duration(milliseconds: 300),
         pageBuilder: (context, _, _) => builder(context),
         transitionsBuilder: (context, animation, secondaryAnimation, child) {
           if (still) return child;
           return FadeTransition(
             opacity: animation.drive(CurveTween(curve: _curve)),
             child: shared
                 ? child
                 : SlideTransition(
                     position: animation.drive(
                       Tween(begin: const Offset(0, .012), end: Offset.zero),
                     ),
                     child: child,
                   ),
           );
         },
       );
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
                    _Mast(host),
                    const SizedBox(height: 22),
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
                          borderRadius: BorderRadius.circular(10),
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
                    if (term.isEmpty)
                      Align(
                        alignment: Alignment.centerRight,
                        child: Text(
                          '${plugins.length} 个插件 · 7 项内置功能',
                          style: TextStyle(
                            fontFamily: _mono,
                            fontFamilyFallback: const [_serif],
                            fontSize: 10,
                            color: StarPalette.of(context).muted,
                          ),
                        ),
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
                            fontSize: 11,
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

class _Mast extends StatelessWidget {
  const _Mast(this.host);
  final _StarShellState host;
  @override
  Widget build(BuildContext context) {
    final palette = StarPalette.of(context);
    return Padding(
      padding: const EdgeInsets.only(top: 21),
      child: Column(
        children: [
          Row(
            children: [
              Container(
                width: 38,
                height: 38,
                alignment: Alignment.center,
                decoration: BoxDecoration(
                  color: palette.light
                      ? const Color(0xffe9e8e3)
                      : const Color(0xffc6e5dd),
                  borderRadius: BorderRadius.circular(11),
                ),
                child: const Text(
                  'WW',
                  style: TextStyle(
                    color: Color(0xff2b3035),
                    fontFamily: _serif,
                    fontWeight: FontWeight.bold,
                    fontSize: 15,
                    letterSpacing: -1,
                  ),
                ),
              ),
              const SizedBox(width: 9),
              const Expanded(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Text(
                      'WaterWidget',
                      style: TextStyle(
                        fontFamily: _serif,
                        fontWeight: FontWeight.w700,
                        fontSize: 17,
                      ),
                    ),
                    Text(
                      'YOUR DAILY ORBIT',
                      style: TextStyle(
                        fontFamily: _mono,
                        fontSize: 8,
                        letterSpacing: 1.1,
                      ),
                    ),
                  ],
                ),
              ),
              if (MediaQuery.sizeOf(context).width >= 380 &&
                  MediaQuery.textScalerOf(context).scale(16) <= 23)
                DecoratedBox(
                  decoration: BoxDecoration(
                    borderRadius: BorderRadius.circular(11),
                    border: Border.all(color: palette.line),
                  ),
                  child: Row(
                    children: [
                      for (final (mode, label, icon) in const [
                        (ThemeMode.system, '跟随系统', Icons.monitor_outlined),
                        (ThemeMode.light, '浅色', Icons.light_mode_outlined),
                        (ThemeMode.dark, '深色', Icons.dark_mode_outlined),
                      ])
                        IconButton(
                          tooltip: label,
                          isSelected: host.model.theme == mode,
                          constraints: const BoxConstraints.tightFor(
                            width: 44,
                            height: 44,
                          ),
                          style: IconButton.styleFrom(
                            backgroundColor: host.model.theme == mode
                                ? palette.line
                                : null,
                            shape: RoundedRectangleBorder(
                              borderRadius: BorderRadius.circular(9),
                            ),
                          ),
                          onPressed: () => unawaited(
                            host._run(() => host.model.setTheme(mode)),
                          ),
                          icon: Icon(icon, size: 17),
                        ),
                    ],
                  ),
                )
              else
                IconButton(
                  tooltip: '外观模式',
                  onPressed: () => _appearance(context),
                  icon: Icon(switch (host.model.theme) {
                    ThemeMode.light => Icons.light_mode_outlined,
                    ThemeMode.dark => Icons.dark_mode_outlined,
                    _ => Icons.brightness_auto_outlined,
                  }, size: 21),
                ),
              IconButton(
                tooltip: '管理插件',
                onPressed: host._openDirectory,
                icon: const Icon(Icons.extension_outlined, size: 21),
              ),
            ],
          ),
          const SizedBox(height: 19),
          Divider(height: 1, color: palette.line),
        ],
      ),
    );
  }

  void _appearance(BuildContext context) {
    showModalBottomSheet<void>(
      context: context,
      builder: (sheet) => SafeArea(
        child: Column(
          mainAxisSize: MainAxisSize.min,
          children: [
            for (final (mode, label) in const [
              (ThemeMode.system, '跟随系统'),
              (ThemeMode.light, '浅色'),
              (ThemeMode.dark, '深色'),
            ])
              ListTile(
                title: Text(label),
                trailing: host.model.theme == mode
                    ? const Icon(Icons.check)
                    : null,
                onTap: () {
                  Navigator.pop(sheet);
                  unawaited(host._run(() => host.model.setTheme(mode)));
                },
              ),
          ],
        ),
      ),
    );
  }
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
        final title = _titles[feature.id] ?? feature.title;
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
        duration: Duration(milliseconds: next ? 340 : 210),
        curve: _curve,
      );
    }
    host._pulse(next ? 1 : -1);
    unawaited(host._run(() => host.model.toggleExpanded(book.id)));
  }

  Widget _animateExpansion(Widget child) {
    if (host._still) return child;
    return AnimatedSize(
      duration: Duration(milliseconds: _open ? 360 : 240),
      curve: _curve,
      alignment: Alignment.topCenter,
      child: child,
    );
  }

  @override
  Widget build(BuildContext context) {
    final palette = StarPalette.of(context);
    final tint = palette.tint(book.id);
    final features = host.features(book);
    final quick = starQuickItems(book.id, features, host.model.shortcuts);
    final builtIn = book.id.startsWith('builtin.');
    final error = host.model.starCardErrors[book.id];
    return _Surface(
      padding: const EdgeInsets.fromLTRB(16, 16, 16, 0),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Row(
            children: [
              Expanded(
                child: Text(
                  _family(book.id),
                  style: TextStyle(
                    color: palette.muted,
                    fontFamily: _mono,
                    fontSize: 10,
                    letterSpacing: .9,
                  ),
                ),
              ),
              Icon(Icons.circle, size: 5, color: tint),
              const SizedBox(width: 6),
              Text(
                _status(host, book),
                style: TextStyle(color: palette.muted, fontSize: 11),
              ),
            ],
          ),
          Semantics(
            button: true,
            expanded: _open,
            label: '${book.title}快捷入口',
            child: InkWell(
              onTap: _toggle,
              borderRadius: BorderRadius.circular(12),
              child: _StarHeader(
                host: host,
                book: book,
                detail: false,
                spread: _spread,
                expanded: _open,
              ),
            ),
          ),
          _animateExpansion(
            !_open
                ? const SizedBox.shrink()
                : Stack(
                    children: [
                      Positioned.fill(
                        child: IgnorePointer(
                          child: RepaintBoundary(
                            child: CustomPaint(
                              painter: StarOrbitPainter(
                                scene: host._scene,
                                color: tint,
                                detail: false,
                                still: host._still,
                                rows: quick.length,
                              ),
                            ),
                          ),
                        ),
                      ),
                      Column(
                        children: [
                          Divider(color: palette.line, height: 1),
                          Padding(
                            padding: const EdgeInsets.only(top: 10, bottom: 6),
                            child: Row(
                              children: [
                                Expanded(
                                  child: Text(
                                    '快捷功能',
                                    style: TextStyle(
                                      fontSize: 11,
                                      color: palette.muted,
                                    ),
                                  ),
                                ),
                                Text(
                                  '${quick.length}/2',
                                  style: TextStyle(
                                    fontFamily: _mono,
                                    fontSize: 10,
                                    color: tint,
                                  ),
                                ),
                              ],
                            ),
                          ),
                          if (error != null)
                            TextButton(
                              onPressed: () => unawaited(
                                host._run(
                                  () => host.model.ensureStarCards(
                                    book.id,
                                    retry: true,
                                  ),
                                ),
                              ),
                              child: Text('$error · 重试'),
                            )
                          else if (!builtIn &&
                              !host.model.starCards.containsKey(book.id))
                            const Padding(
                              padding: EdgeInsets.all(12),
                              child: LinearProgressIndicator(minHeight: 2),
                            )
                          else if (quick.isNotEmpty)
                            Row(
                              children: [
                                for (var i = 0; i < quick.length; i++) ...[
                                  if (i > 0) const SizedBox(width: 8),
                                  Expanded(
                                    child: _OrbitButton(
                                      title:
                                          _titles[quick[i].id] ??
                                          quick[i].title,
                                      tint: tint,
                                      primary: i == 0,
                                      onTap: () =>
                                          host._feature(book, quick[i]),
                                    ),
                                  ),
                                ],
                              ],
                            ),
                          TextButton(
                            onPressed: () => unawaited(host._openPlugin(book)),
                            child: Text(
                              features.isEmpty
                                  ? '查看全部 ↗'
                                  : '查看全部 ${features.length} 项${builtIn ? '功能' : '卡片'} ↗',
                            ),
                          ),
                        ],
                      ),
                    ],
                  ),
          ),
        ],
      ),
    );
  }
}

String _family(String id) => switch (id) {
  'builtin.water' => 'WATER & LIFE',
  'builtin.door' => 'DORM ACCESS',
  _ => 'PLUGIN',
};
String _subtitle(ShelfEntry book) => switch (book.id) {
  'builtin.water' => '取水、设备与钱包',
  'builtin.door' => '开门与操作回执',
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
    required this.spread,
    this.expanded = false,
  });
  final _StarShellState host;
  final ShelfEntry book;
  final bool detail, expanded;
  final Animation<double> spread;

  @override
  Widget build(BuildContext context) => LayoutBuilder(
    builder: (context, constraints) {
      final palette = StarPalette.of(context);
      final narrow = constraints.maxWidth < 355;
      final textScale = MediaQuery.textScalerOf(context).scale(16) / 16;
      final edge =
          (detail ? (narrow ? 134.0 : 165.0) : (narrow ? 132.0 : 160.0)) *
          (textScale > 1.45 ? .72 : 1);
      final core = StarPlanet(
        id: book.id,
        scene: host._scene,
        morph: host._morph(book.id),
        spread: spread,
        still: host._still,
        edge: edge,
      );
      return ConstrainedBox(
        constraints: BoxConstraints(minHeight: narrow ? 156 : 175),
        child: Row(
          children: [
            Hero(
              tag: 'planet:${book.id}',
              flightShuttleBuilder: (context, animation, direction, from, to) =>
                  FittedBox(child: core),
              child: core,
            ),
            SizedBox(width: narrow ? 9 : 14),
            Expanded(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Hero(
                    tag: 'name:${book.id}',
                    child: Material(
                      type: MaterialType.transparency,
                      child: Text(
                        book.title,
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
                  ),
                  const SizedBox(height: 8),
                  DecoratedBox(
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
                        style: TextStyle(color: palette.muted, fontSize: 12),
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
                        fontSize: 8,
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
    required this.onExit,
    this.focusCard,
  });
  final _StarShellState host;
  final String id;
  final String? focusCard;
  final VoidCallback onExit;

  @override
  State<_PluginStarPage> createState() => _PluginStarPageState();
}

class _PluginStarPageState extends State<_PluginStarPage> {
  final _target = GlobalKey();
  bool _focused = false;
  _StarShellState get host => widget.host;
  CatalogController get model => host.model;

  @override
  void initState() {
    super.initState();
    host._scene.guides.add(this);
    if (!widget.id.startsWith('builtin.')) unawaited(model.watch(widget.id));
  }

  @override
  void dispose() {
    host._scene.guides.remove(this);
    if (model.watched == widget.id) unawaited(model.watch(null));
    super.dispose();
  }

  @override
  Widget build(BuildContext context) => ListenableBuilder(
    listenable: model,
    builder: (context, _) {
      final book = model.book(widget.id);
      if (book == null) {
        return const StarPage(title: '插件', children: [Text('插件暂不可用')]);
      }
      final builtin = book.id.startsWith('builtin.');
      final features = host.features(book);
      final error =
          model.starCardErrors[book.id] ??
          (model.watched == book.id ? model.cardError : null);
      final tint = StarPalette.of(context).tint(book.id);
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
      return PopScope<void>(
        onPopInvokedWithResult: (popped, _) {
          if (popped) widget.onExit();
        },
        child: StarPage(
          children: [
            _Surface(
              padding: const EdgeInsets.all(15),
              child: _StarHeader(
                host: host,
                book: book,
                detail: true,
                spread: const AlwaysStoppedAnimation<double>(1),
              ),
            ),
            const SizedBox(height: 18),
            if (builtin && features.isNotEmpty) ...[
              Text('主要功能', style: _heading(context, 17)),
              const SizedBox(height: 7),
              _Surface(child: _featureRow(book, features.first, builtin)),
              const SizedBox(height: 15),
            ],
            if (features.isNotEmpty) ...[
              Text(builtin ? '更多功能' : '插件卡片', style: _heading(context, 17)),
              const SizedBox(height: 6),
              _Surface(
                child: Stack(
                  children: [
                    Positioned.fill(
                      child: IgnorePointer(
                        child: RepaintBoundary(
                          child: CustomPaint(
                            painter: StarOrbitPainter(
                              scene: host._scene,
                              color: tint,
                              detail: true,
                              still: host._still,
                              rows: features.length - (builtin ? 1 : 0),
                            ),
                          ),
                        ),
                      ),
                    ),
                    Padding(
                      padding: const EdgeInsets.only(left: 18),
                      child: Column(
                        children: [
                          for (final feature in features.skip(builtin ? 1 : 0))
                            _featureRow(book, feature, builtin),
                        ],
                      ),
                    ),
                  ],
                ),
              ),
            ],
            if (!builtin && !book.enabled)
              const Padding(
                padding: EdgeInsets.all(12),
                child: Text('在管理插件中完成信任并启用此插件'),
              ),
            if (!builtin && book.enabled) ...[
              if (error != null)
                TextButton(
                  onPressed: () => unawaited(
                    host._run(
                      () => model.ensureStarCards(book.id, retry: true),
                    ),
                  ),
                  child: Text('$error · 重试'),
                )
              else if (!model.starCards.containsKey(book.id))
                const Padding(
                  padding: EdgeInsets.all(16),
                  child: LinearProgressIndicator(),
                )
              else if (features.isEmpty)
                const Padding(
                  padding: EdgeInsets.all(14),
                  child: Text('插件暂无卡片'),
                ),
              _PluginPermissions(host: host, book: book),
            ],
            if (builtin) ...[
              const SizedBox(height: 18),
              _Surface(
                padding: const EdgeInsets.all(16),
                child: Text(
                  book.id == 'builtin.water'
                      ? _text(host.state['accountSubtitle'], '查看当前用水状态')
                      : _text(
                          _map(host.state['door'])['battery'],
                          _status(host, book),
                        ),
                ),
              ),
            ],
          ],
        ),
      );
    },
  );

  Widget _featureRow(ShelfEntry book, ArchiveFeature feature, bool builtin) {
    final active = model.shortcuts.contains(
      CatalogController.keyFor(book.id, feature.id),
    );
    return _Row(
      key: widget.focusCard == feature.id ? _target : null,
      title: _titles[feature.id] ?? feature.title,
      subtitle: feature.description,
      icon: _icons[feature.id] ?? Icons.notes_outlined,
      onTap: builtin ? () => host._openService(feature.id) : null,
      trailing: IconButton(
        tooltip: active
            ? '取消快捷方式：${_titles[feature.id] ?? feature.title}'
            : '添加快捷方式：${_titles[feature.id] ?? feature.title}',
        onPressed: () => host._shortcut(book, feature),
        icon: Icon(
          active ? Icons.star : Icons.star_border,
          color: StarPalette.of(context).tint(book.id),
        ),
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
                title: Text(capability.title),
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
  const StarPage({super.key, this.title = '', required this.children});
  final String title;
  final List<Widget> children;

  @override
  Widget build(BuildContext context) => SingleChildScrollView(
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
        if (title.isNotEmpty) ...[
          const SizedBox(height: 8),
          Text(title, style: _heading(context, 30)),
          const SizedBox(height: 16),
        ],
        ...children,
        const SizedBox(height: 24),
      ],
    ),
  );
}

TextStyle _heading(BuildContext context, double size) => TextStyle(
  color: StarPalette.of(context).ink,
  fontFamily: _serif,
  fontSize: size,
  fontWeight: FontWeight.w700,
);

class _Surface extends StatelessWidget {
  const _Surface({required this.child, this.padding = EdgeInsets.zero});
  final Widget child;
  final EdgeInsets padding;

  @override
  Widget build(BuildContext context) {
    final palette = StarPalette.of(context);
    return Material(
      color: palette.surface,
      shape: RoundedRectangleBorder(
        borderRadius: BorderRadius.circular(17),
        side: BorderSide(color: palette.line),
      ),
      clipBehavior: Clip.antiAlias,
      child: Padding(padding: padding, child: child),
    );
  }
}

class _Row extends StatelessWidget {
  const _Row({
    super.key,
    required this.title,
    this.subtitle = '',
    this.icon,
    this.onTap,
    this.trailing,
  });
  final String title, subtitle;
  final IconData? icon;
  final VoidCallback? onTap;
  final Widget? trailing;
  @override
  Widget build(BuildContext context) => ListTile(
    minTileHeight: 49,
    leading: icon == null ? null : Icon(icon, size: 21),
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
    required this.title,
    required this.tint,
    required this.primary,
    required this.onTap,
  });
  final String title;
  final Color tint;
  final bool primary;
  final VoidCallback onTap;
  @override
  Widget build(BuildContext context) => OutlinedButton(
    style: OutlinedButton.styleFrom(
      minimumSize: const Size(0, 46),
      padding: const EdgeInsets.symmetric(horizontal: 7, vertical: 8),
      backgroundColor: primary ? tint.withValues(alpha: .13) : null,
      foregroundColor: StarPalette.of(context).ink,
      side: BorderSide(color: tint.withValues(alpha: primary ? .36 : .22)),
      shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(10)),
      textStyle: const TextStyle(
        fontSize: 12,
        fontWeight: FontWeight.w600,
        fontFamily: 'Roboto',
        fontFamilyFallback: [_serif],
      ),
    ),
    onPressed: onTap,
    child: Text(title, textAlign: TextAlign.center),
  );
}

class _StarDock extends StatelessWidget {
  const _StarDock({required this.host});
  final _StarShellState host;
  @override
  Widget build(BuildContext context) {
    final palette = StarPalette.of(context);
    final ink = palette.light
        ? const Color(0xff41494f)
        : const Color(0xffb8dfdb);
    return ConstrainedBox(
      constraints: const BoxConstraints(maxWidth: 360),
      child: Stack(
        clipBehavior: Clip.none,
        children: [
          _Surface(
            padding: const EdgeInsets.all(5),
            child: AnimatedBuilder(
              animation: host._dockOrbit,
              builder: (context, _) {
                final t = host._dockOrbit.value;
                final active = t > 0 && t < 1;
                final scale = !active
                    ? 1.0
                    : t < .17
                    ? 1 - .85 * t / .17
                    : t > .72
                    ? .15 + .85 * ((t - .72) / .28)
                    : .06;
                return Row(
                  children: [
                    for (final (index, label, icon) in const [
                      (0, '星域', Icons.public_outlined),
                      (1, '我的', Icons.person_outline),
                    ])
                      Expanded(
                        child: Semantics(
                          selected: host._tab == index,
                          button: true,
                          child: InkWell(
                            onTap: () => host._switchTab(index),
                            borderRadius: BorderRadius.circular(12),
                            child: Stack(
                              alignment: Alignment.center,
                              children: [
                                if (host._tab == index)
                                  Positioned.fill(
                                    child: Transform.scale(
                                      scale: scale,
                                      child: DecoratedBox(
                                        decoration: BoxDecoration(
                                          borderRadius: BorderRadius.circular(
                                            12,
                                          ),
                                          color: ink,
                                        ),
                                      ),
                                    ),
                                  ),
                                Padding(
                                  padding: const EdgeInsets.symmetric(
                                    vertical: 13,
                                    horizontal: 6,
                                  ),
                                  child: Row(
                                    mainAxisAlignment: MainAxisAlignment.center,
                                    mainAxisSize: MainAxisSize.min,
                                    children: [
                                      Icon(
                                        icon,
                                        size: 17,
                                        color: host._tab == index && scale > .8
                                            ? palette.background
                                            : palette.ink,
                                      ),
                                      const SizedBox(width: 6),
                                      Flexible(
                                        child: Text(
                                          label,
                                          style: TextStyle(
                                            color:
                                                host._tab == index && scale > .8
                                                ? palette.background
                                                : palette.ink,
                                            fontSize: 13,
                                          ),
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
                  ],
                );
              },
            ),
          ),
          Positioned.fill(
            top: -12,
            child: IgnorePointer(
              child: RepaintBoundary(
                child: CustomPaint(
                  painter: DockOrbitPainter(
                    host._dockOrbit,
                    host._dockDirection,
                    host._dockDirection > 0 ? palette.door : palette.life,
                  ),
                ),
              ),
            ),
          ),
        ],
      ),
    );
  }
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
        _Surface(
          child: _Row(
            title: _text(host.state['accountTitle'], '账户管理'),
            subtitle: _text(host.state['accountSubtitle']),
            icon: Icons.person_outline,
            onTap: () => host._openService('water.account'),
          ),
        ),
        const SizedBox(height: 19),
        Text('快捷优先项', style: _heading(context, 18)),
        const SizedBox(height: 7),
        _Surface(
          child: Column(
            children: [
              for (final book in [
                ...host.model.builtin,
                ...host.model.extensions.where((item) => item.enabled),
              ])
                _Row(
                  title: book.title,
                  subtitle:
                      host.model.shortcuts
                          .where((key) => key.startsWith('${book.id}|'))
                          .isEmpty
                      ? '使用默认快捷项'
                      : '${host.model.shortcuts.where((key) => key.startsWith('${book.id}|')).length}/2 项',
                  icon: Icons.star_border,
                  onTap: () => unawaited(host._openPlugin(book)),
                ),
            ],
          ),
        ),
        const SizedBox(height: 19),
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
                    DropdownMenuItem(value: ThemeMode.light, child: Text('浅色')),
                    DropdownMenuItem(value: ThemeMode.dark, child: Text('深色')),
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
        _Row(
          title: '关于 WaterWidget',
          subtitle: host.model.version,
          icon: Icons.info_outline,
          onTap: () =>
              showLicensePage(context: context, applicationName: 'WaterWidget'),
        ),
        const SizedBox(height: 18),
      ],
    ),
  );
}
