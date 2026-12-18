import 'dart:async';

import 'package:flutter/cupertino.dart';
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';

import 'archive/archive_entry.dart';
import 'catalog_controller.dart';
import 'observatory/catalog.dart';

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

class PluginDirectory extends StatefulWidget {
  const PluginDirectory({
    super.key,
    required this.model,
    required this.onOpenPlugin,
    required this.frame,
    this.officialIcon,
  });
  final CatalogController model;
  final ValueChanged<ShelfEntry> onOpenPlugin;
  final Widget Function(BuildContext, List<Widget>) frame;
  final Widget Function(String id)? officialIcon;
  @override
  State<PluginDirectory> createState() => _DirectoryState();
}

class _DirectoryState extends State<PluginDirectory> {
  bool importing = false;
  final search = TextEditingController();
  @override
  void dispose() {
    search.dispose();
    super.dispose();
  }

  final pending = <String>{};

  Future<void> _runImport(Future<Map<String, Object?>?> Function() load) async {
    if (importing) return;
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

  Future<void> _manage(String action, ShelfEntry plugin, String title) async {
    if (action == 'file') {
      await _runImport(() => widget.model.importFile(updateId: plugin.id));
      return;
    }
    if (action == 'update') {
      await _runImport(() => widget.model.updatePlugin(plugin.id));
      return;
    }
    if (pending.contains(plugin.id)) return;
    final remove = action == 'remove';
    final confirmed = await showDialog<bool>(
      context: context,
      builder: (dialogContext) => AlertDialog(
        title: Text(remove ? '移除插件' : '恢复上一版本'),
        content: Text(
          remove
              ? plugin.usesOfficialTheme
                    ? '移除「$title」的插件包？账号、设备与设置会保留，可在插件管理中重新安装。'
                    : '要从星域移除「$title」吗？\n${plugin.id}'
              : '要恢复「$title」的上一可用版本吗？\n${plugin.id}',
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
    if (!mounted || confirmed != true || pending.contains(plugin.id)) return;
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

  Future<void> _restore(ShelfEntry plugin) async {
    if (importing || pending.contains(plugin.id)) return;
    setState(() => pending.add(plugin.id));
    try {
      await _perform(context, () => widget.model.restorePlugin(plugin.id));
    } finally {
      if (mounted) setState(() => pending.remove(plugin.id));
    }
  }

  Future<void> _toggle(ShelfEntry plugin, bool value) async {
    if (importing || pending.contains(plugin.id)) return;
    setState(() => pending.add(plugin.id));
    try {
      await _perform(context, () => widget.model.setEnabled(plugin.id, value));
    } finally {
      if (mounted) setState(() => pending.remove(plugin.id));
    }
  }

  void _info(ShelfEntry plugin, String title) {
    showDialog<void>(
      context: context,
      builder: (c) => AlertDialog(
        title: Text(title),
        content: SingleChildScrollView(
          child: Column(
            mainAxisSize: MainAxisSize.min,
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Text(
                plugin.usesOfficialTheme
                    ? 'WaterWidget 官方插件'
                    : plugin.publisher,
              ),
              if (plugin.title != title) Text('原名称 · ${plugin.title}'),
              if (plugin.versionName != null)
                Text('插件版本 · v${plugin.versionName}'),
              if (plugin.publisher != plugin.id) SelectableText(plugin.id),
            ],
          ),
        ),
        actions: [
          TextButton(
            onPressed: () => Navigator.pop(c),
            child: const Text('关闭'),
          ),
        ],
      ),
    );
  }

  Widget _row(ShelfEntry plugin, String title) {
    final busy = importing || pending.contains(plugin.id);
    return ListTile(
      key: ValueKey('plugin-${plugin.id}'),
      contentPadding: const EdgeInsets.only(left: 14, right: 2),
      minLeadingWidth: 24,
      horizontalTitleGap: 12,
      leading: plugin.usesOfficialTheme
          ? widget.officialIcon?.call(plugin.id.substring(8)) ??
                const Icon(Icons.auto_awesome_outlined)
          : const Icon(Icons.extension_outlined),
      title: Text(
        title,
        style: const TextStyle(fontWeight: FontWeight.w600, fontSize: 15),
      ),
      subtitle: Text(
        !plugin.installed
            ? '未安装'
            : plugin.status == '加载失败'
            ? '加载失败'
            : plugin.enabled
            ? '已启用'
            : '已停用',
        style: TextStyle(
          fontSize: 12,
          color: plugin.status == '加载失败'
              ? Theme.of(context).colorScheme.error
              : Theme.of(context).colorScheme.onSurfaceVariant,
        ),
      ),
      onTap: plugin.installed ? () => widget.onOpenPlugin(plugin) : null,
      trailing: !plugin.installed
          ? TextButton(
              onPressed: busy ? null : () => _restore(plugin),
              child: const Text('重新安装'),
            )
          : Row(
              mainAxisSize: MainAxisSize.min,
              children: [
                Semantics(
                  label: '启用$title',
                  child: Switch(
                    value: plugin.enabled,
                    onChanged: busy ? null : (value) => _toggle(plugin, value),
                  ),
                ),
                PopupMenuButton<String>(
                  tooltip: '管理$title',
                  enabled: !busy,
                  onSelected: (action) {
                    if (action == 'info') {
                      _info(plugin, title);
                    } else {
                      _manage(action, plugin, title);
                    }
                  },
                  itemBuilder: (_) => [
                    const PopupMenuItem(value: 'info', child: Text('插件信息')),
                    if (plugin.wplug && plugin.usesOfficialTheme)
                      const PopupMenuItem(value: 'file', child: Text('从文件更新')),
                    if (plugin.wplug && plugin.sourceUrl != null)
                      const PopupMenuItem(value: 'update', child: Text('检查更新')),
                    if (plugin.wplug && plugin.hasRollback)
                      const PopupMenuItem(
                        value: 'rollback',
                        child: Text('恢复上一版本'),
                      ),
                    if (plugin.wplug)
                      PopupMenuItem(
                        value: 'remove',
                        child: Text(
                          '移除插件',
                          style: TextStyle(
                            color: Theme.of(context).colorScheme.error,
                          ),
                        ),
                      ),
                  ],
                ),
              ],
            ),
    );
  }

  @override
  Widget build(BuildContext context) {
    final model = widget.model;
    return ListenableBuilder(
      listenable: model,
      builder: (context, _) {
        final query = search.text.trim().toLowerCase();
        bool matches(ShelfEntry b, String title) =>
            [b.id, b.title, title].any((s) => s.toLowerCase().contains(query));
        final others = {
          for (final b in [...model.builtin, ...model.extensions]) b.id: b,
        };
        final official = <Widget>[];
        final imported = <Widget>[];
        for (final p in starPlugins) {
          final b = others['builtin.${p.id}'];
          if (b == null || !b.usesOfficialTheme) continue;
          others.remove(b.id);
          if (matches(b, p.name)) official.add(_row(b, p.name));
        }
        for (final b in others.values) {
          if (matches(b, b.title)) imported.add(_row(b, b.title));
        }
        final children = <Widget>[
          TextField(
            controller: search,
            onChanged: (_) => setState(() {}),
            textInputAction: TextInputAction.search,
            decoration: InputDecoration(
              prefixIcon: const Icon(CupertinoIcons.search),
              suffixIcon: search.text.isEmpty
                  ? null
                  : IconButton(
                      tooltip: '清除搜索',
                      icon: const Icon(Icons.close),
                      onPressed: () => setState(search.clear),
                    ),
              hintText: '搜索插件',
            ),
          ),
          const SizedBox(height: 12),
          LayoutBuilder(
            builder: (context, b) {
              final compact =
                  MediaQuery.textScalerOf(context).scale(14) > 18 ||
                  b.maxWidth < 302;
              return Wrap(
                spacing: 10,
                runSpacing: 8,
                children: [
                  for (final (icon, label, action) in [
                    (
                      Icons.folder_open_rounded,
                      '本地导入',
                      () => _runImport(model.importFile),
                    ),
                    (Icons.link_rounded, 'GitHub 导入', _importFromGitHub),
                  ])
                    SizedBox(
                      width: compact ? b.maxWidth : (b.maxWidth - 10) / 2,
                      child: OutlinedButton.icon(
                        onPressed: importing ? null : action,
                        icon: Icon(icon, size: 19),
                        label: Text(label),
                        style: OutlinedButton.styleFrom(
                          backgroundColor: Theme.of(context)
                              .colorScheme
                              .surface,
                          padding: const EdgeInsets.symmetric(
                            horizontal: 8,
                            vertical: 12,
                          ),
                        ),
                      ),
                    ),
                ],
              );
            },
          ),
          if (importing)
            LinearProgressIndicator(value: model.reduced ? .5 : null),
          if (model.catalogError != null)
            TextButton(
              onPressed: model.refreshExtensions,
              child: Text('${model.catalogError} · 重试'),
            ),
          for (final (title, rows) in [('官方插件', official), ('已导入插件', imported)])
            if (rows.isNotEmpty) ...[
              const SizedBox(height: 22),
              Semantics(
                header: true,
                child: Text(
                  title,
                  style: Theme.of(context).textTheme.titleMedium
                      ?.copyWith(fontWeight: FontWeight.w700),
                ),
              ),
              const SizedBox(height: 10),
              Card(
                child: Column(
                  children: [
                    for (final (i, row) in rows.indexed) ...[
                      if (i > 0)
                        Divider(
                          height: 1,
                          indent: 58,
                          endIndent: 14,
                          color: Theme.of(context).dividerColor,
                        ),
                      row,
                    ],
                  ],
                ),
              ),
            ],
          if (official.isEmpty && imported.isEmpty && model.catalogReady)
            const ListTile(title: Text('没有匹配的插件')),
        ];
        return widget.frame(context, children);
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

/// Displays the metadata and permissions of an imported plugin.
class PluginDetails extends StatefulWidget {
  const PluginDetails({super.key, required this.model, required this.id});

  final CatalogController model;
  final String id;

  @override
  State<PluginDetails> createState() => _PluginDetailsState();
}

class _PluginDetailsState extends State<PluginDetails> {
  CatalogController get model => widget.model;
  final pendingCapabilities = <String>{};
  bool _selectingFile = false;

  @override
  void initState() {
    super.initState();
    model.addListener(_loadCards);
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (mounted) _loadCards();
    });
  }

  void _loadCards() {
    if (model.book(widget.id)?.enabled == true) {
      unawaited(model.ensureStarCards(widget.id));
    }
  }

  @override
  void dispose() {
    model.removeListener(_loadCards);
    super.dispose();
  }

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

  @override
  Widget build(BuildContext context) => ListenableBuilder(
    listenable: model,
    builder: (context, _) {
      final book = model.book(widget.id);
      final rows = model.starCards[widget.id];
      final error = model.starCardErrors[widget.id];
      return Scaffold(
        appBar: AppBar(title: Text(book?.title ?? '插件')),
        body: book == null
            ? const Center(child: Text('插件已移除'))
            : ListView(
                padding: EdgeInsets.symmetric(
                  vertical: 16,
                  horizontal: MediaQuery.sizeOf(context).width > 572
                      ? (MediaQuery.sizeOf(context).width - 540) / 2
                      : 16,
                ),
                children: [
                  Card(
                    child: ListTile(
                      leading: const Icon(Icons.extension_outlined),
                      title: Text(book.publisher),
                      subtitle: SelectableText(book.id),
                      trailing: IconButton(
                        tooltip: model.favorites.contains(book.id)
                            ? '取消收藏插件'
                            : '收藏插件',
                        icon: Icon(
                          model.favorites.contains(book.id)
                              ? Icons.bookmark
                              : Icons.bookmark_outline,
                        ),
                        onPressed: () =>
                            _perform(context, () => model.toggle(book.id)),
                      ),
                    ),
                  ),
                  if (book.capabilities.isNotEmpty) ...[
                    const ListTile(title: Text('插件能力与权限')),
                    for (final capability in book.capabilities)
                      ListTile(
                        title: Text(capability.title),
                        subtitle: Text(
                          '${capability.id} · ${capability.risk} · ${capability.description}',
                        ),
                        trailing: capability.grantable
                            ? Switch(
                                value: capability.granted,
                                onChanged: pendingCapabilities.isEmpty
                                    ? (value) async {
                                        setState(
                                          () => pendingCapabilities.add(
                                            capability.id,
                                          ),
                                        );
                                        try {
                                          await _perform(
                                            context,
                                            () => model.setCapabilityGranted(
                                              book.id,
                                              capability.id,
                                              value,
                                            ),
                                          );
                                        } finally {
                                          if (mounted) {
                                            setState(
                                              () => pendingCapabilities.remove(
                                                capability.id,
                                              ),
                                            );
                                          }
                                        }
                                      }
                                    : null,
                              )
                            : const Text('禁止授权'),
                      ),
                  ],
                  if (book.enabled &&
                      book.declaredProtocol == 2 &&
                      book.capabilities.any(
                        (c) =>
                            c.id == 'host.storage.selected.read' &&
                            c.grantable &&
                            c.granted,
                      ))
                    ListTile(
                      leading: const Icon(Icons.file_open_outlined),
                      title: Text(_selectingFile ? '正在处理文件…' : '选择文件交给插件'),
                      subtitle: const Text('一次一个文件 · 最大 128 KiB'),
                      onTap: _selectingFile ? null : () => _selectFile(book),
                    ),
                  const ListTile(title: Text('插件卡片')),
                  if (!book.enabled)
                    const ListTile(title: Text('请在插件管理中启用插件'))
                  else if (error != null)
                    ListTile(
                      title: Text('$error · 重试'),
                      onTap: () => model.ensureStarCards(book.id, retry: true),
                    )
                  else if (rows == null)
                    const Center(child: CircularProgressIndicator())
                  else if (rows.isEmpty)
                    const ListTile(title: Text('此插件暂无卡片'))
                  else
                    for (final row in rows)
                      ListTile(
                        title: Text(row.title),
                        subtitle: Text(row.description),
                      ),
                ],
              ),
      );
    },
  );
}
