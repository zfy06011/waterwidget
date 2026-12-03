import 'dart:async';

import 'package:flutter/cupertino.dart';
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_localizations/flutter_localizations.dart';

import 'archive/app_ui.dart';
import 'archive/archive_entry.dart';
import 'shelf_view.dart' show ShelfView;
import 'archive/glass_dock.dart';
import 'catalog_controller.dart';

enum _Tab { home, plugins, mine }

Future<void> _perform(
  BuildContext context,
  Future<void> Function() action,
) async {
  try {
    await action();
  } on Exception catch (error) {
    if (!context.mounted) return;
    final message = error is PlatformException ? error.message : null;
    ScaffoldMessenger.of(context)
        .showSnackBar(SnackBar(content: Text(message ?? '操作暂时无法完成')));
  }
}

class ArchiveApp extends StatefulWidget {
  const ArchiveApp({super.key});
  @override
  State<ArchiveApp> createState() => _ArchiveAppState();
}

class _ArchiveAppState extends State<ArchiveApp> with WidgetsBindingObserver {
  late final CatalogController model;
  late final light = novelTheme(
    Brightness.light,
    fontFamily: 'Source Han Serif',
  );
  late final dark = novelTheme(Brightness.dark, fontFamily: 'Source Han Serif');

  @override
  void initState() {
    super.initState();
    model = CatalogController();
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

  @override
  Widget build(BuildContext context) => ListenableBuilder(
    listenable: model,
    builder: (context, _) => MaterialApp(
      title: 'WaterWidget',
      locale: const Locale('zh', 'CN'),
      supportedLocales: const [Locale('zh', 'CN')],
      localizationsDelegates: GlobalMaterialLocalizations.delegates,
      debugShowCheckedModeBanner: false,
      theme: light,
      darkTheme: dark,
      themeMode: model.theme,
      initialRoute: '/',
      scrollBehavior: const NovelScrollBehavior(),
      builder: (context, child) {
        final media = MediaQuery.of(context);
        return MediaQuery(
          data: media.copyWith(
            disableAnimations: media.disableAnimations || model.reduced,
          ),
          child: AnnotatedRegion<SystemUiOverlayStyle>(
            value: novelSystemUiStyle(Theme.of(context).brightness),
            child: child!,
          ),
        );
      },
      home: ArchiveLibrary(model: model),
    ),
  );
}

class ArchiveLibrary extends StatefulWidget {
  const ArchiveLibrary({super.key, required this.model});
  final CatalogController model;
  @override
  State<ArchiveLibrary> createState() => _ArchiveLibraryState();
}

class _ArchiveLibraryState extends State<ArchiveLibrary> {
  _Tab tab = _Tab.plugins;
  bool restored = false;
  String? focused;
  CatalogController get model => widget.model;

  void _openBook(ShelfEntry book, [Object? heroTag]) {
    Navigator.of(context).push(
      _paperRoute<void>(
        context,
        (context) => _BookPage(model: model, id: book.id, source: heroTag),
        cover: heroTag != null,
      ),
    );
  }

  void _manage() => Navigator.of(context).push(
    _paperRoute<void>(context, (context) => PluginDirectory(model: model)),
  );

  @override
  Widget build(BuildContext context) => ListenableBuilder(
    listenable: model,
    builder: (context, _) {
      if (model.loaded && !restored) {
        restored = true;
        if (model.startedOnHome) tab = _Tab.home;
      }
      final tabs = [
        if (model.favorites.isNotEmpty) _Tab.home,
        _Tab.plugins,
        _Tab.mine,
      ];
      if (!tabs.contains(tab)) tab = _Tab.plugins;
      final reduced = MediaQuery.disableAnimationsOf(context);
      final title = switch (tab) {
        _Tab.home => '常用',
        _Tab.plugins => '插件',
        _Tab.mine => '我的',
      };
      final content = switch (tab) {
        _Tab.home => _favorites(),
        _Tab.plugins => _plugins(),
        _Tab.mine => [_Profile(model: model)],
      };
      return Scaffold(
        body: Atmosphere(
          shareGlass: true,
          child: Stack(
            children: [
              GlassHeaderLayout(
                header: Row(
                  children: [
                    Expanded(
                      child: ArchiveMasthead(
                        title: title,
                        brand: tab != _Tab.mine,
                      ),
                    ),
                    if (tab == _Tab.plugins)
                      IconButton(
                        tooltip: '管理插件',
                        onPressed: _manage,
                        icon: const Icon(CupertinoIcons.add),
                      ),
                  ],
                ),
                body: AnimatedSwitcher(
                  duration: reduced ? Duration.zero : NovelMotion.enter,
                  reverseDuration: reduced ? Duration.zero : NovelMotion.exit,
                  transitionBuilder: (child, a) => ArchivePlaneTransition(
                    animation: a,
                    child: ArchiveMotionScope(
                      animation: a,
                      enabled: !reduced,
                      child: child,
                    ),
                  ),
                  child: _ArchiveScroll(
                    key: ValueKey(tab),
                    children: [
                      if (model.waterActive) ...[
                        _ArchiveRow(
                          icon: CupertinoIcons.drop_fill,
                          title: '正在取水',
                          detail: '查看并停止',
                          onTap: () => _perform(
                            context,
                            () => model.nativePage('water.start'),
                          ),
                        ),
                        const SizedBox(height: 16),
                      ],
                      ...content,
                    ],
                  ),
                ),
              ),
              const Positioned(
                bottom: 0,
                left: 0,
                right: 0,
                child: DockUnderlay(),
              ),
              Positioned(
                left: 0,
                right: 0,
                bottom: 12 + MediaQuery.paddingOf(context).bottom,
                child: Center(
                  child: GlassDock(
                    selectedIndex: tabs.indexOf(tab),
                    reduceMotion: reduced,
                    onSelected: (i) => setState(() => tab = tabs[i]),
                    items: [
                      if (tabs.contains(_Tab.home))
                        const GlassDockItem(
                          CupertinoIcons.house,
                          '首页',
                          id: 'home',
                        ),
                      const GlassDockItem(
                        CupertinoIcons.book,
                        '插件',
                        id: 'plugins',
                      ),
                      const GlassDockItem(
                        CupertinoIcons.settings,
                        '我的',
                        id: 'mine',
                      ),
                    ],
                  ),
                ),
              ),
            ],
          ),
        ),
      );
    },
  );

  List<Widget> _plugins() => [
    if (!model.loaded)
      Center(
        child: model.error == null
            ? const CupertinoActivityIndicator()
            : TextButton(
                onPressed: model.refresh,
                child: Text('${model.error} · 重试'),
              ),
      )
    else
      ShelfView(
        key: const PageStorageKey('plugin-shelf'),
        entries: model.books,
        focusedId: focused,
        onFocusedChange: (id) => focused = id,
        onManage: _manage,
        onOpen: (book, tag) {
          focused = book.id;
          _openBook(book, tag);
        },
        animateEntrance: true,
      ),
    if (model.catalogError != null)
      TextButton(
        onPressed: model.refreshExtensions,
        child: Text('${model.catalogError} · 重试'),
      ),
  ];

  String? _favoriteTitle(String key) {
    final parts = key.split('|');
    final book = model.book(parts.first);
    if (parts.length == 1) return book?.title;
    return book?.features.where((row) => row.id == parts[1]).firstOrNull?.title;
  }

  List<Widget> _favorites() => [
    ContentPanel(
      padding: EdgeInsets.zero,
      child: Column(
        children: [
          for (final key in model.favorites)
            Builder(
              builder: (context) {
                final parts = key.split('|');
                final book = model.book(parts.first);
                final feature = book?.features
                    .where((row) => row.id == parts.skip(1).join('|'))
                    .firstOrNull;
                final title = _favoriteTitle(key);
                final sameName =
                    title != null &&
                    model.favorites.any(
                      (other) => other != key && _favoriteTitle(other) == title,
                    );
                return _ArchiveRow(
                  icon: parts.length == 1
                      ? CupertinoIcons.book
                      : CupertinoIcons.bookmark,
                  title: title ?? '功能暂不可用',
                  detail: book?.enabled == false
                      ? '已停用'
                      : sameName
                      ? book?.title
                      : null,
                  onTap: book == null
                      ? null
                      : () {
                          if (feature != null && book.enabled) {
                            _perform(
                              context,
                              () => model.nativePage(feature.id),
                            );
                          } else if (parts.length == 1) {
                            _openBook(book);
                          }
                        },
                  trailing: PopupMenuButton<String>(
                    tooltip: '管理常用项',
                    onSelected: (choice) => _perform(
                      context,
                      () => switch (choice) {
                        'up' => model.move(key, -1),
                        'down' => model.move(key, 1),
                        _ => model.toggle(key),
                      },
                    ),
                    itemBuilder: (_) => [
                      if (key != model.favorites.first)
                        const PopupMenuItem(value: 'up', child: Text('上移')),
                      if (key != model.favorites.last)
                        const PopupMenuItem(value: 'down', child: Text('下移')),
                      const PopupMenuItem(value: 'remove', child: Text('移除收藏')),
                    ],
                  ),
                );
              },
            ),
        ],
      ),
    ),
  ];
}

PageRoute<T> _paperRoute<T>(
  BuildContext context,
  WidgetBuilder builder, {
  bool cover = false,
}) {
  final reduced = MediaQuery.disableAnimationsOf(context);
  return PageRouteBuilder<T>(
    transitionDuration: reduced
        ? Duration.zero
        : cover
        ? NovelMotion.coverFlight
        : NovelMotion.enter,
    reverseTransitionDuration: reduced
        ? Duration.zero
        : cover
        ? NovelMotion.coverReturn
        : NovelMotion.exit,
    pageBuilder: (context, _, _) => builder(context),
    transitionsBuilder: (context, animation, _, child) =>
        ArchivePlaneTransition(animation: animation, child: child),
  );
}

class _ArchiveScroll extends StatelessWidget {
  const _ArchiveScroll({super.key, required this.children, this.controller});
  final List<Widget> children;
  final ScrollController? controller;
  @override
  Widget build(BuildContext context) {
    final media = MediaQuery.paddingOf(context);
    return ListView(
      key: PageStorageKey('scroll-${key ?? 'detail'}'),
      controller: controller,
      padding: EdgeInsets.fromLTRB(
        24 + media.left,
        media.top + FrostedHeader.toolbarHeight + 20,
        24 + media.right,
        media.bottom + 100,
      ),
      children: children,
    );
  }
}

class _ArchiveRow extends StatelessWidget {
  const _ArchiveRow({
    this.icon,
    required this.title,
    this.detail,
    this.onTap,
    this.trailing,
  });
  final IconData? icon;
  final String title;
  final String? detail;
  final VoidCallback? onTap;
  final Widget? trailing;

  @override
  Widget build(BuildContext context) {
    final scheme = Theme.of(context).colorScheme;
    return DecoratedBox(
      decoration: BoxDecoration(
        border: Border(
          bottom: BorderSide(color: Theme.of(context).dividerColor, width: .6),
        ),
      ),
      child: Row(
        children: [
          Expanded(
            child: JellyTapSurface(
              onTap: onTap,
              child: ConstrainedBox(
                constraints: const BoxConstraints(minHeight: 58),
                child: Padding(
                  padding: const EdgeInsets.symmetric(
                    horizontal: 14,
                    vertical: 11,
                  ),
                  child: Row(
                    children: [
                      if (icon != null) ...[
                        Icon(icon, size: 18),
                        const SizedBox(width: 12),
                      ],
                      Expanded(
                        child: Column(
                          crossAxisAlignment: CrossAxisAlignment.start,
                          children: [
                            Text(
                              title,
                              style: const TextStyle(
                                fontSize: 15,
                                fontWeight: FontWeight.w600,
                              ),
                            ),
                            if (detail?.isNotEmpty == true)
                              Text(
                                detail!,
                                style: TextStyle(
                                  fontSize: 12,
                                  color: scheme.onSurfaceVariant,
                                ),
                              ),
                          ],
                        ),
                      ),
                      if (onTap != null && trailing == null)
                        const Icon(CupertinoIcons.chevron_right, size: 14),
                    ],
                  ),
                ),
              ),
            ),
          ),
          ?trailing,
        ],
      ),
    );
  }
}

class _PageFrame extends StatelessWidget {
  const _PageFrame({
    required this.title,
    required this.children,
    this.showTitle = true,
    this.scrollController,
  });
  final String title;
  final List<Widget> children;
  final bool showTitle;
  final ScrollController? scrollController;
  @override
  Widget build(BuildContext context) => Scaffold(
    body: Atmosphere(
      shareGlass: true,
      child: GlassHeaderLayout(
        header: ArchiveHeaderBar(
          leading: IconButton(
            tooltip: '返回',
            icon: const Icon(CupertinoIcons.chevron_left),
            onPressed: () => Navigator.of(context).maybePop(),
          ),
          title: showTitle
              ? ArchiveRouteTitle(title: title)
              : const SizedBox.shrink(),
        ),
        body: _ArchiveScroll(controller: scrollController, children: children),
      ),
    ),
  );
}

class _BookPage extends StatefulWidget {
  const _BookPage({required this.model, required this.id, this.source});
  final CatalogController model;
  final String id;
  final Object? source;
  @override
  State<_BookPage> createState() => _BookPageState();
}

class _BookPageState extends State<_BookPage> {
  String? _watching;
  final _scroll = ScrollController();
  final _bodyTitle = GlobalKey();
  bool _titleInToolbar = false;
  final Set<String> _pendingCapabilities = {};
  bool _selectingFile = false;
  CatalogController get model => widget.model;

  Future<void> _selectFile(ShelfEntry book) async {
    if (_selectingFile) return;
    setState(() => _selectingFile = true);
    try {
      final confirmed = await showDialog<bool>(
        context: context,
        builder: (dialogContext) => AlertDialog(
          title: const Text('将文件交给插件'),
          content: Text(
            '你选择的文件内容将交给「${book.title}」（${book.id}）。'
            '插件收到内容后可能自行保存或使用它，请勿选择敏感文件。'
            '每次只能选择一个不超过 128 KiB 的文件。',
          ),
          actions: [
            TextButton(
              onPressed: () => Navigator.pop(dialogContext, false),
              child: const Text('取消'),
            ),
            FilledButton(
              onPressed: () => Navigator.pop(dialogContext, true),
              child: const Text('选择文件'),
            ),
          ],
        ),
      );
      if (confirmed != true || !mounted) return;
      await _perform(context, () async {
        final result = await model.selectPluginFile(book.id);
        if (!mounted || result == null) return;
        await showDialog<void>(
          context: context,
          builder: (dialogContext) => AlertDialog(
            title: const Text('插件返回结果'),
            content: SingleChildScrollView(
              child: Column(
                mainAxisSize: MainAxisSize.min,
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  if (result.isEmpty) const Text('插件未返回结果卡片'),
                  for (final row in result) ...[
                    Text(row.title),
                    Text(row.description),
                    const SizedBox(height: 8),
                  ],
                ],
              ),
            ),
            actions: [
              TextButton(
                onPressed: () => Navigator.pop(dialogContext),
                child: const Text('关闭'),
              ),
            ],
          ),
        );
      });
    } finally {
      if (mounted) setState(() => _selectingFile = false);
    }
  }

  void _syncTitle() {
    final box = _bodyTitle.currentContext?.findRenderObject();
    if (box is! RenderBox || !box.hasSize) return;
    final bottom = box.localToGlobal(Offset(0, box.size.height)).dy;
    final insideToolbar =
        bottom <=
        MediaQuery.paddingOf(context).top + FrostedHeader.toolbarHeight;
    if (insideToolbar != _titleInToolbar) {
      setState(() => _titleInToolbar = insideToolbar);
    }
  }

  @override
  void initState() {
    super.initState();
    model.addListener(_sync);
    _scroll.addListener(_syncTitle);
    _sync();
  }

  void _sync() {
    final book = model.book(widget.id);
    final next = book != null && !book.id.startsWith('builtin.') && book.enabled
        ? book.id
        : null;
    if (_watching != next) {
      _watching = next;
      unawaited(model.watch(next));
    }
  }

  @override
  void dispose() {
    model.removeListener(_sync);
    _scroll.dispose();
    if (_watching != null) unawaited(model.watch(null));
    super.dispose();
  }

  @override
  Widget build(BuildContext context) => ListenableBuilder(
    listenable: model,
    builder: (context, _) {
      final book = model.book(widget.id);
      if (book == null) {
        return const _PageFrame(title: '插件', children: [Text('插件已移除')]);
      }
      final external = !book.id.startsWith('builtin.');
      final rows = external
          ? model.externalCards ?? const <ArchiveFeature>[]
          : book.features;
      return _PageFrame(
        title: book.title,
        showTitle: _titleInToolbar,
        scrollController: _scroll,
        children: [
          Row(
            crossAxisAlignment: CrossAxisAlignment.end,
            children: [
              ArchiveCover(
                book,
                width: 104,
                height: 146,
                heroTag: widget.source,
                isDetailCover: true,
              ),
              const SizedBox(width: 18),
              Expanded(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Text(
                      book.title,
                      key: _bodyTitle,
                      style: const TextStyle(
                        fontSize: 24,
                        fontWeight: FontWeight.bold,
                      ),
                    ),
                    if (external && book.publisher.isNotEmpty) ...[
                      const SizedBox(height: 6),
                      Text(
                        book.publisher,
                        style: Theme.of(context).textTheme.bodySmall,
                      ),
                    ],
                    _Bookmark(model: model, id: book.id, label: '插件'),
                  ],
                ),
              ),
            ],
          ),
          if (external && book.capabilities.isNotEmpty) ...[
            const SizedBox(height: 24),
            const ArchiveSection(title: '插件能力与权限'),
            const SizedBox(height: 12),
            ContentPanel(
              padding: EdgeInsets.zero,
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: [
                  const Padding(
                    padding: EdgeInsets.all(14),
                    child: Text(
                      '授权仅适用于 WaterWidget 提供的接口。文件导入需插件支持协议 v2，且每次都要手动选择文件。网络和通知接口暂未开放。此处不限制插件独立进程自身的 Android 权限。',
                      style: TextStyle(fontSize: 12),
                    ),
                  ),
                  for (final capability in book.capabilities)
                    _ArchiveRow(
                      title: capability.title,
                      detail:
                          '${capability.id} · 风险：${capability.risk} · ${capability.description}',
                      trailing: capability.grantable
                          ? Switch(
                              value: capability.granted,
                              onChanged:
                                  _pendingCapabilities.contains(capability.id)
                                  ? null
                                  : (value) async {
                                      setState(
                                        () => _pendingCapabilities.add(
                                          capability.id,
                                        ),
                                      );
                                      await _perform(
                                        context,
                                        () => model.setCapabilityGranted(
                                          book.id,
                                          capability.id,
                                          value,
                                        ),
                                      );
                                      if (mounted) {
                                        setState(
                                          () => _pendingCapabilities.remove(
                                            capability.id,
                                          ),
                                        );
                                      }
                                    },
                            )
                          : const Padding(
                              padding: EdgeInsets.symmetric(horizontal: 12),
                              child: Text('禁止授权'),
                            ),
                    ),
                ],
              ),
            ),
          ],
          if (external &&
              book.enabled &&
              book.declaredProtocol == 2 &&
              book.capabilities.any(
                (capability) =>
                    capability.id == 'host.storage.selected.read' &&
                    capability.grantable &&
                    capability.granted,
              )) ...[
            const SizedBox(height: 16),
            ContentPanel(
              padding: EdgeInsets.zero,
              child: _ArchiveRow(
                icon: CupertinoIcons.doc,
                title: _selectingFile ? '正在处理文件…' : '选择文件交给插件',
                detail: '一次一个文件 · 最大 128 KiB',
                onTap: _selectingFile ? null : () => _selectFile(book),
              ),
            ),
          ],
          const SizedBox(height: 26),
          ArchiveSection(title: external ? '插件卡片' : '服务目录'),
          const SizedBox(height: 12),
          if (!book.enabled)
            ContentPanel(child: Text('请在插件管理中启用「${book.title}」'))
          else if (external && model.cardError != null)
            TextButton(
              onPressed: () {
                setState(() {});
                unawaited(model.watch(book.id));
              },
              child: Text('${model.cardError} · 重试'),
            )
          else if (external && model.externalCards == null)
            const Center(child: CupertinoActivityIndicator())
          else if (rows.isEmpty)
            const ContentPanel(child: Text('此插件暂无卡片'))
          else
            ContentPanel(
              padding: EdgeInsets.zero,
              child: Column(
                children: [
                  for (final item in rows)
                    _ArchiveRow(
                      title: item.title,
                      detail: external
                          ? item.description
                          : item.id == 'water.wallet' && model.pendingRecharge
                          ? '待查订单'
                          : null,
                      onTap: external
                          ? null
                          : () => _perform(
                              context,
                              () => model.nativePage(item.id),
                            ),
                      trailing: external
                          ? null
                          : _Bookmark(
                              model: model,
                              id: CatalogController.keyFor(book.id, item.id),
                              label: item.title,
                            ),
                    ),
                ],
              ),
            ),
        ],
      );
    },
  );
}

class _Bookmark extends StatelessWidget {
  const _Bookmark({required this.model, required this.id, required this.label});
  final CatalogController model;
  final String id, label;
  @override
  Widget build(BuildContext context) {
    final saved = model.favorites.contains(id);
    return IconButton(
      tooltip: '${saved ? '取消收藏' : '收藏'}$label',
      icon: Icon(
        saved ? CupertinoIcons.bookmark_fill : CupertinoIcons.bookmark,
        size: 19,
      ),
      onPressed: () => _perform(context, () => model.toggle(id)),
    );
  }
}

class PluginDirectory extends StatefulWidget {
  const PluginDirectory({
    super.key,
    required this.model,
    this.onOpenPlugin,
    this.frame,
  });
  final CatalogController model;
  final ValueChanged<ShelfEntry>? onOpenPlugin;
  final Widget Function(BuildContext, List<Widget>)? frame;
  @override
  State<PluginDirectory> createState() => _DirectoryState();
}

class _DirectoryState extends State<PluginDirectory> {
  bool importing = false;
  String search = '';
  final pending = <String>{};

  Future<void> _runImport(Future<Map<String, Object?>?> Function() load) async {
    setState(() => importing = true);
    try {
      await _perform(context, () => _reviewImport(load));
    } finally {
      if (mounted) setState(() => importing = false);
    }
  }

  Future<void> _importFromGitHub() async {
    final url = await showDialog<String>(
      context: context,
      builder: (_) => const _GitHubImportDialog(),
    );
    if (mounted && url != null) {
      await _runImport(() => widget.model.importFile(url: url));
    }
  }

  void _showImportMessage(String message) {
    ScaffoldMessenger.of(context)
        .showSnackBar(SnackBar(content: Text(message)));
  }

  Future<void> _reviewImport(
    Future<Map<String, Object?>?> Function() load,
  ) async {
    final model = widget.model;
    final result = await load();
    if (result == null) return;
    if (result['status'] == 'chooseAsset' && mounted) {
      final assets = result['assets'] as List? ?? const [];
      final assetUrl = await showDialog<String>(
        context: context,
        builder: (_) => SimpleDialog(
          title: const Text('选择插件包'),
          children: [
            for (final asset in assets.whereType<Map>())
              SimpleDialogOption(
                onPressed: () => Navigator.of(
                  context,
                  rootNavigator: true,
                ).pop(asset['url'] as String),
                child: Text(asset['name'] as String),
              ),
          ],
        ),
      );
      if (mounted && assetUrl != null) {
        await _reviewImport(
          () => model.importFile(
            url: assetUrl,
            updateId: result['updateId'] as String?,
          ),
        );
      }
      return;
    }
    if (result['status'] == 'accepted') {
      await model.refreshExtensions();
      if (mounted) _showImportMessage(result['message'] as String? ?? '插件已导入');
      return;
    }
    if (result['status'] != 'needsTrust') return;

    final token = result['token'] as String?;
    if (token == null || token.isEmpty) {
      throw PlatformException(code: 'wplug_import', message: '插件导入会话不完整，请重新导入');
    }
    if (!mounted) {
      await model.cancelPluginTrust(token);
      return;
    }
    final packageName = result['packageName'] as String? ?? '';
    final name = result['name'] as String? ?? packageName;
    final version = result['versionName'] as String?;
    final signers = List<String>.from(result['signers'] as List? ?? const []);
    final domains = List<String>.from(result['domains'] as List? ?? const []);
    if (packageName.isEmpty || signers.isEmpty) {
      await model.cancelPluginTrust(token);
      throw PlatformException(
        code: 'wplug_import',
        message: '插件身份资料不完整，无法建立信任记录',
      );
    }
    final capabilities = [
      for (final capability in result['capabilities'] as List? ?? const [])
        ArchiveCapability.fromMap(capability as Map<Object?, Object?>),
    ];
    final grants = {
      for (final capability in capabilities)
        if (capability.grantable && (capability.required || capability.granted))
          capability.id,
    };
    final approved = await showDialog<List<String>>(
      context: context,
      builder: (dialogContext) => StatefulBuilder(
        builder: (context, setDialogState) => AlertDialog(
          title: Text(
            result['previouslyTrusted'] == true ? '确认插件更新' : '确认信任插件',
          ),
          content: SingleChildScrollView(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              mainAxisSize: MainAxisSize.min,
              children: [
                Text([name, if (version != null) 'v$version'].join(' · ')),
                if (result['official'] == true) const Text('WaterWidget 官方插件'),
                Text(packageName, style: Theme.of(context).textTheme.bodySmall),
                const SizedBox(height: 8),
                const Text('请核对发布者的签名指纹。确认后，插件可在星域中使用下方允许的能力。'),
                if (domains.isNotEmpty) ...[
                  const SizedBox(height: 8),
                  Text('可访问域名：${domains.join('、')}'),
                ],
                for (final capability in capabilities)
                  CheckboxListTile(
                    contentPadding: EdgeInsets.zero,
                    title: Text(
                      capability.required
                          ? '${capability.title}（必需）'
                          : capability.title,
                    ),
                    subtitle: Text(capability.description),
                    value: grants.contains(capability.id),
                    onChanged: capability.grantable && !capability.required
                        ? (checked) => setDialogState(() {
                            if (checked == true) {
                              grants.add(capability.id);
                            } else {
                              grants.remove(capability.id);
                            }
                          })
                        : null,
                  ),
                const SizedBox(height: 8),
                const Text('SHA-256 签名指纹：'),
                for (final signer in signers)
                  SelectableText(
                    signer,
                    style: Theme.of(context).textTheme.bodySmall,
                  ),
              ],
            ),
          ),
          actions: [
            TextButton(
              onPressed: () => Navigator.of(dialogContext).pop(),
              child: const Text('取消'),
            ),
            FilledButton(
              onPressed:
                  capabilities.any(
                    (entry) => entry.required && !grants.contains(entry.id),
                  )
                  ? null
                  : () => Navigator.of(dialogContext).pop(grants.toList()),
              child: const Text('信任并导入'),
            ),
          ],
        ),
      ),
    );
    if (!mounted || approved == null) {
      await model.cancelPluginTrust(token);
      return;
    }

    final message = await model.confirmPluginTrust(token, approved);
    if (mounted && message != null) {
      _showImportMessage(message);
    }
  }

  Future<void> _manage(String action, ShelfEntry plugin) async {
    if (action == 'update') {
      await _runImport(() => widget.model.updatePlugin(plugin.id));
      return;
    }
    final remove = action == 'remove';
    final confirmed = await showDialog<bool>(
      context: context,
      builder: (dialogContext) => AlertDialog(
        title: Text(remove ? '移除插件' : '恢复上一版本'),
        content: Text(
          remove
              ? '要从星域移除「${plugin.title}」吗？'
              : '要恢复「${plugin.title}」的上一可用版本吗？',
        ),
        actions: [
          TextButton(
            onPressed: () => Navigator.of(dialogContext).pop(false),
            child: const Text('取消'),
          ),
          FilledButton(
            onPressed: () => Navigator.of(dialogContext).pop(true),
            child: Text(remove ? '移除' : '恢复'),
          ),
        ],
      ),
    );
    if (!mounted || confirmed != true) return;
    setState(() => pending.add(plugin.id));
    try {
      await _perform(
        context,
        () => remove
            ? widget.model.removePlugin(plugin.id)
            : widget.model.rollbackPlugin(plugin.id),
      );
    } finally {
      if (mounted) setState(() => pending.remove(plugin.id));
    }
  }

  @override
  Widget build(BuildContext context) {
    final model = widget.model;
    return ListenableBuilder(
      listenable: model,
      builder: (context, _) {
        final rows = [...model.builtin, ...model.extensions].where(
          (b) =>
              b.title.toLowerCase().contains(search.toLowerCase()) ||
              b.id.toLowerCase().contains(search.toLowerCase()),
        );
        final children = <Widget>[
          TextField(
            onChanged: (v) => setState(() => search = v),
            decoration: const InputDecoration(
              prefixIcon: Icon(CupertinoIcons.search),
              hintText: '搜索插件',
            ),
          ),
          const SizedBox(height: 16),
          Card(
            child: Column(
              children: [
                ListTile(
                  leading: const Icon(Icons.folder_open_outlined),
                  title: const Text('本地导入'),
                  subtitle: const Text('从设备选择 .wplug 文件'),
                  onTap: importing ? null : () => _runImport(model.importFile),
                ),
                ListTile(
                  leading: const Icon(Icons.link_outlined),
                  title: const Text('GitHub 导入'),
                  subtitle: const Text('粘贴公开仓库或 Release 链接'),
                  onTap: importing ? null : _importFromGitHub,
                ),
              ],
            ),
          ),
          if (importing)
            LinearProgressIndicator(value: model.reduced ? .5 : null),
          const SizedBox(height: 22),
          Text('已导入插件', style: Theme.of(context).textTheme.titleLarge),
          const SizedBox(height: 12),
          if (model.catalogError != null)
            TextButton(
              onPressed: model.refreshExtensions,
              child: Text('${model.catalogError} · 重试'),
            ),
          Card(
            child: Column(
              children: [
                if (rows.isEmpty) const ListTile(title: Text('没有匹配的插件')),
                for (final b in rows)
                  ListTile(
                    leading: Icon(
                      b.usesOfficialTheme
                          ? Icons.auto_awesome_outlined
                          : Icons.extension_outlined,
                    ),
                    title: Text(b.title),
                    subtitle: Text(
                      [
                        b.official ? 'WaterWidget 官方插件' : b.publisher,
                        if (b.versionName != null) 'v${b.versionName}',
                        b.status,
                      ].join(' · '),
                    ),
                    onTap: widget.onOpenPlugin != null
                        ? () => widget.onOpenPlugin!(b)
                        : () => Navigator.of(context).push(
                            _paperRoute<void>(
                              context,
                              (_) => _BookPage(model: model, id: b.id),
                            ),
                          ),
                    trailing: !b.wplug
                        ? const Icon(Icons.chevron_right)
                        : Row(
                            mainAxisSize: MainAxisSize.min,
                            children: [
                              Switch(
                                value: b.enabled,
                                onChanged: importing || pending.contains(b.id)
                                    ? null
                                    : (value) async {
                                        setState(() => pending.add(b.id));
                                        try {
                                          await _perform(
                                            context,
                                            () => model.setEnabled(b.id, value),
                                          );
                                        } finally {
                                          if (mounted) {
                                            setState(
                                              () => pending.remove(b.id),
                                            );
                                          }
                                        }
                                      },
                              ),
                              PopupMenuButton<String>(
                                tooltip: '管理${b.title}',
                                enabled: !importing && !pending.contains(b.id),
                                onSelected: (action) => _manage(action, b),
                                itemBuilder: (_) => [
                                  if (b.sourceUrl != null)
                                    const PopupMenuItem(
                                      value: 'update',
                                      child: Text('检查更新'),
                                    ),
                                  if (b.hasRollback)
                                    const PopupMenuItem(
                                      value: 'rollback',
                                      child: Text('恢复上一版本'),
                                    ),
                                  const PopupMenuItem(
                                    value: 'remove',
                                    child: Text('移除插件'),
                                  ),
                                ],
                              ),
                            ],
                          ),
                  ),
              ],
            ),
          ),
        ];
        return widget.frame?.call(context, children) ??
            _PageFrame(title: '插件管理', children: children);
      },
    );
  }
}

class _GitHubImportDialog extends StatefulWidget {
  const _GitHubImportDialog();

  @override
  State<_GitHubImportDialog> createState() => _GitHubImportDialogState();
}

class _GitHubImportDialogState extends State<_GitHubImportDialog> {
  final _url = TextEditingController();
  String? _error;

  @override
  void dispose() {
    _url.dispose();
    super.dispose();
  }

  void _submit() {
    final url = _url.text.trim();
    final parsed = Uri.tryParse(url);
    if (parsed == null ||
        parsed.scheme != 'https' ||
        parsed.host.toLowerCase() != 'github.com' ||
        parsed.pathSegments.length < 2) {
      setState(() => _error = '请输入 GitHub 仓库或 Release 的 HTTPS 链接');
      return;
    }
    Navigator.of(context).pop(url);
  }

  @override
  Widget build(BuildContext context) => AlertDialog(
    title: const Text('GitHub 导入'),
    content: TextField(
      controller: _url,
      autofocus: true,
      keyboardType: TextInputType.url,
      textInputAction: TextInputAction.go,
      autocorrect: false,
      onSubmitted: (_) => _submit(),
      decoration: InputDecoration(
        labelText: 'GitHub 链接',
        hintText: 'https://github.com/作者/插件',
        errorText: _error,
      ),
    ),
    actions: [
      TextButton(
        onPressed: () => Navigator.of(context).pop(),
        child: const Text('取消'),
      ),
      FilledButton(onPressed: _submit, child: const Text('继续')),
    ],
  );
}

class _Profile extends StatelessWidget {
  const _Profile({required this.model});
  final CatalogController model;

  @override
  Widget build(BuildContext context) => Column(
    crossAxisAlignment: CrossAxisAlignment.stretch,
    children: [
      const ArchiveSection(title: '显示偏好'),
      const SizedBox(height: 12),
      ContentPanel(
        padding: EdgeInsets.zero,
        child: Column(
          children: [
            _ArchiveRow(
              icon: CupertinoIcons.circle_lefthalf_fill,
              title: '外观模式',
              trailing: Padding(
                padding: const EdgeInsets.only(right: 12),
                child: DropdownButton<ThemeMode>(
                  value: model.theme,
                  underline: const SizedBox.shrink(),
                  items: const [
                    DropdownMenuItem(
                      value: ThemeMode.system,
                      child: Text('跟随系统'),
                    ),
                    DropdownMenuItem(value: ThemeMode.light, child: Text('浅色')),
                    DropdownMenuItem(value: ThemeMode.dark, child: Text('深色')),
                  ],
                  onChanged: (v) {
                    if (v != null) _perform(context, () => model.setTheme(v));
                  },
                ),
              ),
            ),
            _ArchiveRow(
              icon: CupertinoIcons.waveform,
              title: '减少动态效果',
              trailing: Padding(
                padding: const EdgeInsets.only(right: 8),
                child: Switch(
                  value: model.reduced,
                  onChanged: (v) =>
                      _perform(context, () => model.setReduced(v)),
                ),
              ),
            ),
          ],
        ),
      ),
      const SizedBox(height: 24),
      const ArchiveSection(title: '关于'),
      const SizedBox(height: 12),
      ContentPanel(
        padding: EdgeInsets.zero,
        child: _ArchiveRow(
          icon: CupertinoIcons.info_circle,
          title: '开源许可',
          detail: 'WaterWidget ${model.version}',
          onTap: () => showLicensePage(
            context: context,
            applicationName: 'WaterWidget',
            applicationVersion: model.version,
          ),
        ),
      ),
    ],
  );
}
