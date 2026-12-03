part of 'star_field.dart';

const _weilaiRoutes = {
  'weilai.login',
  'weilai.scan',
  'weilai.devices',
  'weilai.recharge',
  'weilai.orders',
  'weilai.wallet',
};

class _WplugPage extends StatefulWidget {
  const _WplugPage({
    required this.host,
    required this.plugin,
    required this.id,
    required this.heading,
    required this.source,
  });

  final _StarShellState host;
  final ShelfEntry plugin;
  final String id;
  final GlobalKey heading;
  final GlobalKey? source;

  @override
  State<_WplugPage> createState() => _WplugPageState();
}

class _WplugPageState extends State<_WplugPage> {
  final _inputs = <String, TextEditingController>{};
  final _secrets = <String>{};
  Map<String, Object?>? _result;
  String? _error;
  bool _busy = false;

  CatalogController get _model => widget.host.model;
  String get _pluginId => widget.plugin.id;

  @override
  void initState() {
    super.initState();
    unawaited(_load());
  }

  @override
  void dispose() {
    for (final input in _inputs.values) {
      input.dispose();
    }
    super.dispose();
  }

  Future<void> _load({String? action}) async {
    if (_busy) return;
    final rows = _result?['blocks'] as List? ?? const [];
    final visibleFields = {
      for (final block in rows.whereType<Map<Object?, Object?>>())
        if (block['type'] == 'input') _text(block['id']),
    };
    final fields = action == null
        ? const <String, String>{}
        : {
            for (final input in _inputs.entries)
              if (visibleFields.contains(input.key) &&
                  (!_secrets.contains(input.key) ||
                      action == 'host.login' && input.key == 'password'))
                input.key: input.value.text,
          };
    for (final secret in _secrets) {
      _inputs[secret]?.clear();
    }
    setState(() {
      _busy = true;
      _error = null;
    });
    try {
      final result = await _model.pluginPage(
        _pluginId,
        _text(_result?['page'], widget.id),
        action: action,
        fields: fields,
      );
      if (!mounted) return;
      if (action == null && result['html'] == true) {
        await _handoff(() async {
          if (_model.book(_pluginId)?.enabled == true) {
            await _model.openHtmlPlugin(_pluginId, widget.id);
          }
        });
        return;
      }
      final route = _text(result['hostRoute']);
      if (action == null &&
          _pluginId == 'builtin.weilai' &&
          _model.book(_pluginId)?.official == true &&
          route == widget.id &&
          _weilaiRoutes.contains(route)) {
        await _handoff(() async {
          final active = _model.book(_pluginId);
          if (active?.enabled == true && active?.official == true) {
            await _model.nativePage(route, reduced: widget.host._still);
          }
        });
        return;
      }
      if (action == null || result['page'] != _result?['page']) {
        for (final input in _inputs.values) {
          input.clear();
        }
      }
      setState(() => _result = result);
    } on PlatformException catch (error) {
      if (mounted) setState(() => _error = error.message ?? '插件页面暂不可用');
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  Future<void> _handoff(Future<void> Function() open) async {
    final route = ModalRoute.of(context);
    final animation = route?.animation;
    if (animation != null && animation.status != AnimationStatus.completed) {
      final settled = Completer<void>();
      void settle(AnimationStatus status) {
        if (!settled.isCompleted &&
            (status == AnimationStatus.completed ||
                status == AnimationStatus.dismissed)) {
          settled.complete();
        }
      }

      animation.addStatusListener(settle);
      try {
        await settled.future;
      } finally {
        animation.removeStatusListener(settle);
      }
    }
    if (!mounted || route?.isCurrent != true) return;
    await open();
    if (mounted && route?.isCurrent == true) Navigator.of(context).pop();
  }

  Future<void> _navigate(String page) async {
    await widget.host._openWplugPage(widget.plugin, page);
    if (mounted && page == widget.plugin.loginPage) {
      await _load();
    }
  }

  VoidCallback? _handler(Map<Object?, Object?> element) {
    if (_busy) return null;
    final action = _text(element['action']);
    final page = _text(element['page']);
    if (page.isNotEmpty) return () => unawaited(_navigate(page));
    if (action.isEmpty) return null;
    return () {
      FocusManager.instance.primaryFocus?.unfocus();
      unawaited(_load(action: action));
    };
  }

  Widget? _block(BuildContext context, Map<Object?, Object?> block) {
    final label = _text(block['label'], _text(block['text']));
    switch (block['type']) {
      case 'text':
        return _Surface(padding: const EdgeInsets.all(14), child: Text(label));
      case 'status':
        return _Surface(
          child: _Row(title: label, icon: Icons.info_outline),
        );
      case 'button':
        return FilledButton(onPressed: _handler(block), child: Text(label));
      case 'link':
        return _Surface(
          child: _Row(title: label, onTap: _handler(block)),
        );
      case 'input':
        final id = _text(block['id']);
        if (id.isEmpty) return null;
        final controller = _inputs.putIfAbsent(id, TextEditingController.new);
        final password = block['password'] == true;
        if (password) _secrets.add(id);
        return TextField(
          key: ValueKey('wplug-input:$id'),
          controller: controller,
          enabled: !_busy,
          obscureText: password,
          enableSuggestions: !password,
          autocorrect: !password,
          maxLength: 1024,
          decoration: InputDecoration(labelText: label, counterText: ''),
        );
      case 'list':
        final rows = block['items'] as List? ?? const [];
        return _Surface(
          child: Column(
            children: [
              for (final row in rows.whereType<Map<Object?, Object?>>().take(
                100,
              ))
                _Row(
                  title: _text(row['title']),
                  subtitle: _text(row['description']),
                  onTap: _handler(row),
                ),
            ],
          ),
        );
      case 'qr':
        final text = _text(block['text']);
        if (text.isEmpty || utf8.encode(text).length > 1500) return null;
        return _Surface(
          padding: const EdgeInsets.all(14),
          child: Center(child: _WplugQr(text)),
        );
      default:
        return null;
    }
  }

  @override
  Widget build(BuildContext context) => ListenableBuilder(
    listenable: _model,
    builder: (context, _) {
      final plugin = _model.book(_pluginId);
      if (plugin?.enabled != true) {
        return const StarPage(title: '插件', children: [Text('此插件已停用')]);
      }
      final route = _text(_result?['hostRoute']);
      final ownsRoute =
          (plugin!.id == 'builtin.water' && route.startsWith('water.')) ||
          (plugin.id == 'builtin.door' && route.startsWith('door.'));
      if (plugin.official && ownsRoute && _titles.containsKey(route)) {
        return _ServicePage(
          host: widget.host,
          id: route,
          heading: widget.heading,
          source: widget.source,
        );
      }
      final feature = plugin.features
          .where((f) => f.id == widget.id)
          .firstOrNull;
      final title = _text(_result?['title'], feature?.title ?? plugin.title);
      final source = widget.source;
      final rows = _result?['blocks'] as List? ?? const [];
      final login = plugin.loginPage;
      final fieldIds = <String>{};
      return StarPage(
        title: title,
        onRefresh: login == widget.id
            ? null
            : () async {
                if (!_busy) await _load();
              },
        heading: source == null
            ? null
            : _RouteTitle(
                key: widget.heading,
                tag: ('feature', source),
                title: title,
                style: _heading(context, 30),
                trail: StarPalette.of(context).tint(_pluginId),
              ),
        children: [
          if (_busy) const LinearProgressIndicator(),
          if (_error case final error?)
            _Surface(
              child: _Row(
                title: error,
                icon: Icons.error_outline,
                onTap: () => unawaited(_load()),
                trailing: const Text('重试'),
              ),
            ),
          if (_model.pluginSessions[_pluginId] == false &&
              login != null &&
              login != widget.id)
            _Surface(
              child: _Row(
                title: '登录此插件',
                icon: Icons.key_outlined,
                onTap: () => unawaited(_navigate(login)),
              ),
            ),
          for (final block in rows.whereType<Map<Object?, Object?>>())
            if (block['type'] != 'input' || fieldIds.add(_text(block['id'])))
              if (_block(context, block) case final tile?) ...[
                tile,
                const SizedBox(height: 10),
              ],
          if (_result != null && rows.isEmpty && !_busy) const Text('此页面暂无内容'),
        ],
      );
    },
  );
}

class _WplugQr extends StatelessWidget {
  const _WplugQr(this.text);
  final String text;

  @override
  Widget build(BuildContext context) {
    final QrImage image;
    try {
      image = QrImage(
        QrCode(
          payload: QrPayload.fromString(text),
          errorCorrectLevel: QrErrorCorrectLevel.low,
        ),
      );
    } on Exception {
      return const Text('登录二维码暂不可用');
    }
    return Semantics(
      label: '插件登录二维码',
      image: true,
      child: SizedBox.square(
        dimension: 216,
        child: CustomPaint(painter: _WplugQrPainter(image)),
      ),
    );
  }
}

class _WplugQrPainter extends CustomPainter {
  const _WplugQrPainter(this.image);
  final QrImage image;

  @override
  void paint(Canvas canvas, Size size) {
    final ink = Paint()..isAntiAlias = false;
    canvas.drawRect(Offset.zero & size, ink..color = Colors.white);
    final count = image.moduleCount;
    final scale = size.width / (count + 8);
    ink.color = Colors.black;
    for (var row = 0; row < count; row++) {
      for (var col = 0; col < count; col++) {
        if (image.isDark(row, col)) {
          canvas.drawRect(
            Rect.fromLTWH((col + 4) * scale, (row + 4) * scale, scale, scale),
            ink,
          );
        }
      }
    }
  }

  @override
  bool shouldRepaint(_WplugQrPainter oldDelegate) => oldDelegate.image != image;
}
