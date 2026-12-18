part of 'observatory.dart';

class _Library extends StatelessWidget {
  const _Library(this.h);
  final _ShellState h;
  @override
  Widget build(BuildContext c) {
    final p = _palette(c), q = h.query.text.trim().toLowerCase();
    final results = <String>[
      if (q.isNotEmpty)
        for (final plugin in h.installedPlugins) ...[
          if ((plugin.name + plugin.subtitle + plugin.family)
              .toLowerCase()
              .contains(q))
            plugin.id,
          for (final f in plugin.features)
            if ((plugin.name + f.title + f.description).toLowerCase().contains(
              q,
            ))
              '${plugin.id}/${f.id}',
        ],
    ];
    return _CanvasPage(h, 'stars', [
      Row(
        children: [
          Expanded(child: _searchField(c, h)),
          const SizedBox(width: 10),
          _ctrl(c, p.dark ? 'sun' : 'moon', '切换深浅主题', h.changeTheme),
        ],
      ),
      const SizedBox(height: 10),
      Row(
        children: [
          Expanded(
            child: Semantics(
              header: true,
              child: Text(
                q.isEmpty ? '官方插件' : '${results.length} 项匹配',
                style: _serif(
                  c,
                  19,
                  spacing: 1,
                ).copyWith(fontWeight: FontWeight.w700),
              ),
            ),
          ),
          if (q.isEmpty && h.installedPlugins.isNotEmpty)
            TextButton.icon(
              onPressed: h.directory,
              icon: const Icon(Icons.tune_rounded, size: 18),
              label: const Text('插件管理'),
            ),
        ],
      ),
      const SizedBox(height: 6),
      if (q.isEmpty && h.installedPlugins.isEmpty)
        _button(c, '管理插件', h.directory, primary: true)
      else if (q.isEmpty)
        for (final plugin in h.installedPlugins)
          Padding(
            padding: const EdgeInsets.only(bottom: 10),
            child: _StarCard(key: ValueKey(plugin.id), h: h, p: plugin),
          )
      else if (results.isEmpty)
        _empty(c, '未找到匹配功能')
      else
        for (final id in results)
          Container(
            key: ValueKey('search-result:$id'),
            margin: const EdgeInsets.only(bottom: 8),
            decoration: _box(c),
            child: _dataRow(
              c,
              _label(id),
              id.contains('/')
                  ? '${_plugin(id)!.name} · ${_feature(id)!.description}'
                  : _plugin(id)!.subtitle,
              '打开',
              _glyph(id),
              p.tint(_plugin(id)!.id),
              () => h.go(id),
              id.contains('/') ? 'feature:$id' : null,
            ),
          ),
    ]);
  }

  Widget _searchField(BuildContext c, _ShellState h) {
    final p = _palette(c);
    return Container(
      constraints: const BoxConstraints(minHeight: 50),
      decoration: BoxDecoration(
        color: p.raised.withValues(alpha: .78),
        borderRadius: BorderRadius.circular(16),
        border: Border.all(color: p.line),
        boxShadow: [
          BoxShadow(
            color: Colors.black.withValues(alpha: p.dark ? .16 : .035),
            blurRadius: 14,
            offset: const Offset(0, 5),
          ),
        ],
      ),
      child: Row(
        children: [
          const SizedBox(width: 17),
          _artIcon('search', p.muted, 18),
          const SizedBox(width: 11),
          Expanded(
            child: TextField(
              controller: h.query,
              onChanged: (_) => h.updatePages(() {}),
              style: TextStyle(fontSize: 14.5, color: p.ink),
              cursorColor: p.control,
              textInputAction: TextInputAction.search,
              decoration: InputDecoration(
                filled: false,
                border: InputBorder.none,
                enabledBorder: InputBorder.none,
                focusedBorder: InputBorder.none,
                contentPadding: const EdgeInsets.symmetric(vertical: 12),
                isCollapsed: true,
                hintText: '搜索插件或功能',
                hintStyle: TextStyle(color: p.muted, fontSize: 14.5),
              ),
            ),
          ),
          if (h.query.text.isNotEmpty)
            Padding(
              padding: const EdgeInsets.only(right: 8),
              child: _press(
                c,
                SizedBox(
                  width: 44,
                  height: 44,
                  child: Center(child: _artIcon('close', p.muted, 15)),
                ),
                () {
                  h.query.clear();
                  FocusScope.of(c).unfocus();
                  h.updatePages(() {});
                },
                label: '清除搜索',
                radius: 18,
              ),
            ),
        ],
      ),
    );
  }
}

Widget _empty(BuildContext c, String title) {
  final p = _palette(c);
  return Padding(
    padding: const EdgeInsets.symmetric(horizontal: 16, vertical: 22),
    child: Column(
      children: [
        _artIcon('orbit', p.muted.withValues(alpha: .55), 22),
        const SizedBox(height: 8),
        Text(
          title,
          textAlign: TextAlign.center,
          style: _small(c, 13).copyWith(height: 1.6),
        ),
      ],
    ),
  );
}

Widget _dataRow(
  BuildContext c,
  String title,
  String note,
  String value,
  String glyph,
  Color tint, [
  VoidCallback? tap,
  String? heroTag,
]) {
  final p = _palette(c);
  final icon = DecoratedBox(
    decoration: BoxDecoration(
      color: tint.withValues(alpha: p.dark ? .14 : .085),
      borderRadius: BorderRadius.circular(11),
    ),
    child: Padding(
      padding: const EdgeInsets.all(9),
      child: _artIcon(glyph, tint, 18),
    ),
  );
  final compact =
      MediaQuery.sizeOf(c).width < 360 ||
      MediaQuery.textScalerOf(c).scale(14) > 17;
  final stackValue = compact || value.length > 11;
  final badge = Container(
    padding: const EdgeInsets.symmetric(horizontal: 9, vertical: 4),
    decoration: BoxDecoration(
      color: tint.withValues(alpha: p.dark ? .16 : .08),
      borderRadius: BorderRadius.circular(8),
    ),
    child: Text(
      value,
      style: TextStyle(
        fontSize: 13,
        height: 1.35,
        fontWeight: FontWeight.w600,
        color: tint,
      ),
    ),
  );
  return _press(
    c,
    Padding(
      padding: const EdgeInsets.symmetric(horizontal: 13, vertical: 14),
      child: Row(
        children: [
          if (heroTag == null) icon else _Shared(tag: heroTag, child: icon),
          const SizedBox(width: 12),
          Expanded(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(
                  title,
                  maxLines: tap == null ? null : 3,
                  overflow: tap == null ? null : TextOverflow.ellipsis,
                  style: TextStyle(
                    fontSize: 15,
                    height: 1.4,
                    fontWeight: FontWeight.w600,
                    color: p.ink,
                  ),
                ),
                if (note.isNotEmpty) ...[
                  const SizedBox(height: 4),
                  Text(
                    note,
                    maxLines: tap == null ? null : 3,
                    overflow: tap == null ? null : TextOverflow.ellipsis,
                    style: _small(c, 13),
                  ),
                ],
                if (stackValue && value.isNotEmpty) ...[
                  const SizedBox(height: 7),
                  badge,
                ],
              ],
            ),
          ),
          if (!stackValue && value.isNotEmpty) ...[
            const SizedBox(width: 8),
            ConstrainedBox(
              constraints: const BoxConstraints(maxWidth: 116),
              child: badge,
            ),
          ],
          if (tap != null) ...[
            const SizedBox(width: 6),
            Icon(Icons.chevron_right_rounded, size: 18, color: p.muted),
          ],
        ],
      ),
    ),
    tap,
    radius: 13,
  );
}

class _StarCard extends StatefulWidget {
  const _StarCard({super.key, required this.h, required this.p});
  final _ShellState h;
  final StarPlugin p;
  @override
  State<_StarCard> createState() => _StarCardState();
}

class _StarCardState extends State<_StarCard>
    with SingleTickerProviderStateMixin {
  late final expansion = AnimationController(
    vsync: this,
    value: opened ? 1 : 0,
  );
  late final chevron = expansion.drive(Tween<double>(begin: 0, end: .5));
  late bool expansionTarget;
  bool get opened => widget.h.expanded.contains(widget.p.id);
  @override
  void initState() {
    super.initState();
    expansionTarget = opened;
  }

  @override
  void didUpdateWidget(_StarCard old) {
    super.didUpdateWidget(old);
    final target = opened ? 1.0 : 0.0;
    if (widget.h.still) {
      if (expansion.isAnimating || expansion.value != target) {
        expansion.value = target;
      }
    } else if (expansionTarget != opened) {
      expansion.animateWith(
        SpringSimulation(
          const SpringDescription(mass: 1, stiffness: 625, damping: 50),
          expansion.value,
          target,
          expansion.velocity,
          tolerance: const Tolerance(distance: .002, velocity: .04),
          snapToEnd: true,
        ),
      );
    }
    expansionTarget = opened;
  }

  @override
  void dispose() {
    expansion.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext c) {
    final p = _palette(c),
        h = widget.h,
        plugin = widget.p,
        tint = p.tint(plugin.id),
        screen = MediaQuery.sizeOf(c).width;
    final small = screen <= 375,
        planetSize = (screen * .225).clamp(68.0, 105.0);
    final shortcuts = h.quick[plugin.id]!;
    final card = Container(
      decoration: _box(c, radius: 22, shadow: true),
      clipBehavior: Clip.antiAlias,
      child: DecoratedBox(
        decoration: BoxDecoration(
          gradient: LinearGradient(
            begin: Alignment.topLeft,
            end: Alignment.bottomRight,
            colors: [
              Color.lerp(p.surface, tint, p.dark ? .19 : .115)!,
              p.surface,
              p.surface,
            ],
            stops: const [0, .75, 1],
          ),
        ),
        child: Padding(
          padding: EdgeInsets.fromLTRB(small ? 9 : 12, 11, 6, 11),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              _press(
                c,
                LayoutBuilder(
                  builder: (c, b) {
                    final sz = math.min(planetSize, b.maxWidth * .36);
                    return Row(
                      children: [
                        _Shared(
                          planet: true,
                          tag: 'globe:${plugin.id}',
                          child: _Planet(plugin, sz, h.still, pose: expansion),
                        ),
                        SizedBox(width: small ? 7 : 12),
                        Expanded(
                          child: Column(
                            crossAxisAlignment: CrossAxisAlignment.start,
                            mainAxisAlignment: MainAxisAlignment.center,
                            children: [
                              _Shared(
                                tag: 'title:${plugin.id}',
                                child: FittedBox(
                                  fit: BoxFit.scaleDown,
                                  alignment: Alignment.centerLeft,
                                  child: Row(
                                    mainAxisSize: MainAxisSize.min,
                                    crossAxisAlignment:
                                        CrossAxisAlignment.center,
                                    children: [
                                      Text(
                                        plugin.name,
                                        style: _serif(
                                          c,
                                          small ? 22 : 25,
                                          color: Color.lerp(p.ink, tint, .34),
                                          spacing: .7,
                                        ).copyWith(fontWeight: FontWeight.w700),
                                      ),
                                      const SizedBox(width: 7),
                                      _art(
                                        c,
                                        plugin.id,
                                        'mark',
                                        w: small ? 19 : 23,
                                        h: 21,
                                      ),
                                    ],
                                  ),
                                ),
                              ),
                              const SizedBox(height: 3),
                              Text(
                                plugin.subtitle,
                                maxLines: 1,
                                overflow: TextOverflow.ellipsis,
                                style: _small(c, 12).copyWith(height: 1.45),
                              ),
                              const SizedBox(height: 8),
                              Wrap(
                                spacing: 6,
                                runSpacing: 5,
                                crossAxisAlignment: WrapCrossAlignment.center,
                                children: [
                                  _statusPill(c, plugin.id, h),
                                  Text(
                                    '${plugin.features.length} 项功能',
                                    style: _small(c, 11),
                                  ),
                                ],
                              ),
                            ],
                          ),
                        ),
                        RotationTransition(
                          turns: chevron,
                          child: SizedBox(
                            width: 30,
                            height: 30,
                            child: Center(child: _artIcon('chev', tint, 17)),
                          ),
                        ),
                        _Handle(h, plugin.id),
                      ],
                    );
                  },
                ),
                () => h.toggle(plugin.id),
                label: '${plugin.name}，${opened ? '收起' : '展开'}',
                radius: 16,
              ),
              AnimatedBuilder(
                animation: expansion,
                builder: (c, child) {
                  final f = expansion.value;
                  if (f == 0 && !opened) return const SizedBox.shrink();
                  final interactive = opened && f == 1;
                  return ClipRect(
                    key: ValueKey('star-expansion:${plugin.id}'),
                    child: Align(
                      alignment: Alignment.topCenter,
                      heightFactor: f,
                      child: IgnorePointer(
                        ignoring: !interactive,
                        child: ExcludeSemantics(
                          excluding: !interactive,
                          child: Opacity(opacity: f, child: child),
                        ),
                      ),
                    ),
                  );
                },
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.stretch,
                  children: [
                    Padding(
                      padding: const EdgeInsets.only(top: 11),
                      child: Divider(height: 1, color: p.line),
                    ),
                    Padding(
                      padding: const EdgeInsets.fromLTRB(1, 11, 1, 4),
                      child: Column(
                        crossAxisAlignment: CrossAxisAlignment.stretch,
                        children: [
                          Row(
                            children: [
                              Text(
                                '快捷功能',
                                style: _small(
                                  c,
                                  12,
                                ).copyWith(fontWeight: FontWeight.w600),
                              ),
                              const Spacer(),
                              Text(
                                '${shortcuts.length}/2',
                                style: _mono(c, 10),
                              ),
                              const SizedBox(width: 8),
                            ],
                          ),
                          const SizedBox(height: 7),
                          if (shortcuts.isEmpty)
                            Padding(
                              padding: const EdgeInsets.symmetric(vertical: 6),
                              child: Text(
                                '可在全部功能中设置快捷方式',
                                style: _small(c, 12),
                              ),
                            )
                          else
                            Row(
                              children: [
                                for (final (i, id) in shortcuts.indexed) ...[
                                  if (i > 0) const SizedBox(width: 8),
                                  Expanded(
                                    child: _shortcutTile(
                                      c,
                                      h,
                                      plugin,
                                      plugin.feature(id)!,
                                      tint,
                                    ),
                                  ),
                                ],
                              ],
                            ),
                          const SizedBox(height: 6),
                          _press(
                            c,
                            Padding(
                              padding: const EdgeInsets.symmetric(vertical: 11),
                              child: Row(
                                mainAxisAlignment: MainAxisAlignment.center,
                                children: [
                                  Text(
                                    '查看全部功能',
                                    style: TextStyle(
                                      color: tint,
                                      fontSize: 13.5,
                                      fontWeight: FontWeight.w600,
                                    ),
                                  ),
                                  const SizedBox(width: 5),
                                  Transform.translate(
                                    offset: const Offset(0, 1),
                                    child: _artIcon('right', tint, 13),
                                  ),
                                ],
                              ),
                            ),
                            () => h.go(plugin.id),
                            label: '查看${plugin.name}全部功能',
                            radius: 12,
                          ),
                        ],
                      ),
                    ),
                  ],
                ),
              ),
            ],
          ),
        ),
      ),
    );
    return _Graph(host: h, plugin: plugin, expansion: expansion, child: card);
  }

  Widget _shortcutTile(
    BuildContext c,
    _ShellState h,
    StarPlugin plugin,
    StarFeature f,
    Color tint,
  ) {
    final p = _palette(c);
    return Container(
      decoration: _box(
        c,
        radius: 14,
        fill: Color.lerp(p.surface, tint, p.dark ? .12 : .065),
        border: p.line,
      ),
      child: _press(
        c,
        Padding(
          padding: const EdgeInsets.fromLTRB(9, 10, 6, 10),
          child: Row(
            children: [
              _Shared(
                tag: 'feature:${plugin.id}/${f.id}',
                child: Container(
                  width: 32,
                  height: 32,
                  alignment: Alignment.center,
                  decoration: BoxDecoration(
                    color: p.tintFill(plugin.id),
                    borderRadius: BorderRadius.circular(10),
                  ),
                  child: _artIcon(f.glyph, tint, 17),
                ),
              ),
              const SizedBox(width: 9),
              Expanded(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  mainAxisSize: MainAxisSize.min,
                  children: [
                    Text(
                      f.title,
                      style: TextStyle(
                        fontSize: 13.5,
                        fontWeight: FontWeight.w600,
                        color: p.ink,
                      ),
                    ),
                  ],
                ),
              ),
            ],
          ),
        ),
        () => h.go('${plugin.id}/${f.id}'),
        radius: 14,
        label: f.title,
      ),
    );
  }
}

/// 登录状态胶囊：已登录为绿色实心点，未登录为空心灰点。
Widget _statusPill(BuildContext c, String id, _ShellState h) {
  final p = _palette(c),
      on = h.enabled(id) && h.logged(id),
      color = on ? p.ok : p.muted;
  return Container(
    padding: const EdgeInsets.symmetric(horizontal: 8, vertical: 3),
    decoration: BoxDecoration(
      color: color.withValues(alpha: p.dark ? .12 : .07),
      borderRadius: BorderRadius.circular(30),
    ),
    child: Row(
      mainAxisSize: MainAxisSize.min,
      children: [
        Container(
          width: 7,
          height: 7,
          decoration: BoxDecoration(
            shape: BoxShape.circle,
            color: on ? color : Colors.transparent,
            border: on ? null : Border.all(color: p.muted, width: 1.2),
          ),
        ),
        const SizedBox(width: 5),
        Text(
          h.stateLabel(id),
          style: TextStyle(
            fontSize: 11,
            height: 1.3,
            fontWeight: FontWeight.w600,
            color: on ? p.ok : p.muted,
          ),
        ),
      ],
    ),
  );
}

class _Atlas extends StatelessWidget {
  const _Atlas(this.h, this.plugin);
  final _ShellState h;
  final StarPlugin plugin;
  @override
  Widget build(BuildContext c) {
    final p = _palette(c), short = h.quick[plugin.id]!;
    return _CanvasPage(h, plugin.id, [
      _top(c, h, crumb: '星图档案'),
      const SizedBox(height: 14),
      _RouteHeading(
        Container(
          padding: const EdgeInsets.fromLTRB(16, 16, 16, 15),
          decoration: BoxDecoration(
            gradient: LinearGradient(
              begin: Alignment.topLeft,
              end: Alignment.bottomRight,
              colors: [
                Color.lerp(p.surface, p.tint(plugin.id), p.dark ? .18 : .11)!,
                p.surface,
              ],
            ),
            borderRadius: BorderRadius.circular(22),
            border: Border.all(color: p.tintLine(plugin.id)),
          ),
          child: LayoutBuilder(
            builder: (c, b) {
              final width = (b.maxWidth * .29).clamp(75.0, 116.0);
              return Row(
                children: [
                  _Shared(
                    planet: true,
                    tag: 'globe:${plugin.id}',
                    child: _Planet(plugin, width, h.still),
                  ),
                  const SizedBox(width: 14),
                  Expanded(
                    child: Column(
                      mainAxisAlignment: MainAxisAlignment.center,
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        _Shared(
                          tag: 'title:${plugin.id}',
                          child: FittedBox(
                            fit: BoxFit.scaleDown,
                            alignment: Alignment.centerLeft,
                            child: Text(
                              plugin.name,
                              style: _serif(
                                c,
                                28,
                                spacing: 1.2,
                              ).copyWith(fontWeight: FontWeight.w700),
                            ),
                          ),
                        ),
                        const SizedBox(height: 4),
                        Text(plugin.subtitle, style: _small(c, 13)),
                        const SizedBox(height: 8),
                        _statusPill(c, plugin.id, h),
                      ],
                    ),
                  ),
                ],
              );
            },
          ),
        ),
      ),
      const SizedBox(height: 14),
      _Arrival(_Readout(h, plugin), 0, atlas: true),
      const SizedBox(height: 26),
      _Arrival(
        Wrap(
          alignment: WrapAlignment.spaceBetween,
          crossAxisAlignment: WrapCrossAlignment.center,
          spacing: 12,
          runSpacing: 4,
          children: [
            Text('功能', style: _serif(c, 23, spacing: 2)),
            Text('点按或拖动右侧抓取点加入底栏', style: _small(c, 11)),
          ],
        ),
        1,
        atlas: true,
      ),
      const SizedBox(height: 10),
      Divider(height: 1, color: p.line),
      const SizedBox(height: 14),
      _cluster(c, '快捷功能', short, 2, true),
      for (final (i, g) in plugin.groups.entries.indexed)
        if (g.value.any((id) => !short.contains(id)))
          _cluster(
            c,
            g.key,
            g.value.where((v) => !short.contains(v)).toList(),
            3 + short.length + i * 2,
            false,
          ),
    ], constellation: plugin);
  }

  Widget _cluster(
    BuildContext c,
    String title,
    List<String> ids,
    int index,
    bool near,
  ) {
    final p = _palette(c), t = p.tint(plugin.id);
    return Container(
      margin: const EdgeInsets.only(bottom: 14),
      padding: const EdgeInsets.fromLTRB(13, 12, 6, 4),
      decoration: _box(
        c,
        radius: 18,
        fill: near ? Color.lerp(p.surface, t, p.dark ? .09 : .04) : null,
        border: near ? p.tintLine(plugin.id) : null,
      ),
      child: Stack(
        children: [
          Positioned(
            left: 2,
            top: 30,
            bottom: 12,
            child: Container(
              width: 1,
              decoration: BoxDecoration(
                gradient: LinearGradient(
                  begin: Alignment.topCenter,
                  end: Alignment.bottomCenter,
                  colors: [t.withValues(alpha: .26), Colors.transparent],
                ),
              ),
            ),
          ),
          Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              _Arrival(
                Padding(
                  padding: const EdgeInsets.only(right: 7, bottom: 4),
                  child: Row(
                    children: [
                      _seal(c, 'orbit', t, 24),
                      const SizedBox(width: 9),
                      Flexible(
                        flex: 3,
                        child: Text(title, style: _serif(c, 18)),
                      ),
                      const SizedBox(width: 8),
                      Expanded(
                        flex: 1,
                        child: Divider(color: t.withValues(alpha: .22)),
                      ),
                      if (near) ...[
                        const SizedBox(width: 8),
                        Text(
                          '${ids.length}/2',
                          style: _small(c, 11).copyWith(color: t),
                        ),
                      ],
                    ],
                  ),
                ),
                index,
                atlas: true,
              ),
              if (ids.isEmpty)
                Padding(
                  padding: const EdgeInsets.only(bottom: 8),
                  child: _empty(c, '点按功能右侧的四芒星，最多添加两项。'),
                ),
              for (final (idx, id) in ids.indexed) ...[
                if (idx > 0)
                  Padding(
                    padding: const EdgeInsets.only(right: 7),
                    child: Divider(height: 1, color: p.line),
                  ),
                _Arrival(
                  Builder(
                    builder: (c) {
                      final f = plugin.feature(id)!, path = '${plugin.id}/$id';
                      return Row(
                        children: [
                          Expanded(
                            child: _press(
                              c,
                              Padding(
                                padding: const EdgeInsets.symmetric(
                                  vertical: 8,
                                ),
                                child: Row(
                                  children: [
                                    _Shared(
                                      tag: 'feature:$path',
                                      atlasFeature: true,
                                      child: Container(
                                        width: 44,
                                        height: 44,
                                        alignment: Alignment.center,
                                        decoration: BoxDecoration(
                                          color: p.tintFill(plugin.id),
                                          borderRadius: BorderRadius.circular(
                                            13,
                                          ),
                                          border: Border.all(
                                            color: t.withValues(alpha: .22),
                                          ),
                                        ),
                                        child: _artIcon(f.glyph, t, 21),
                                      ),
                                    ),
                                    const SizedBox(width: 12),
                                    Expanded(
                                      child: Column(
                                        crossAxisAlignment:
                                            CrossAxisAlignment.start,
                                        children: [
                                          Text(
                                            f.title,
                                            style: TextStyle(
                                              fontSize: 15.5,
                                              fontWeight: FontWeight.w600,
                                              color: near ? t : p.ink,
                                            ),
                                          ),
                                          const SizedBox(height: 2),
                                          Text(
                                            f.description,
                                            style: _small(c, 12),
                                          ),
                                        ],
                                      ),
                                    ),
                                  ],
                                ),
                              ),
                              () => h.go(path),
                              radius: 13,
                            ),
                          ),
                          _pinButton(c, t, near, f, path),
                          _Handle(h, path),
                        ],
                      );
                    },
                  ),
                  index + idx + 1,
                  atlas: true,
                ),
              ],
            ],
          ),
        ],
      ),
    );
  }

  Widget _pinButton(
    BuildContext c,
    Color t,
    bool near,
    StarFeature f,
    String path,
  ) {
    final p = _palette(c);
    return Container(
      width: 44,
      height: 44,
      decoration: BoxDecoration(
        shape: BoxShape.circle,
        color: near ? t.withValues(alpha: .1) : Colors.transparent,
        border: Border.all(color: near ? t.withValues(alpha: .4) : p.line),
      ),
      child: _press(
        c,
        Center(child: _artIcon('favorite', near ? t : p.muted, 19)),
        () => h.pin(path),
        label: '${near ? '取消' : '添加'}${f.title}快捷方式',
        radius: 22,
      ),
    );
  }
}

class _Readout extends StatefulWidget {
  const _Readout(this.h, this.p);
  final _ShellState h;
  final StarPlugin p;
  @override
  State<_Readout> createState() => _ReadoutState();
}

class _ReadoutState extends State<_Readout> {
  Record? requestKey;
  int? requestId;
  Future<Map<String, dynamic>>? request;

  @override
  void dispose() {
    if (requestId case final id?) unawaited(_cancelRead(id));
    super.dispose();
  }

  @override
  Widget build(BuildContext c) {
    final h = widget.h,
        p = widget.p,
        pal = _palette(c),
        t = pal.tint(p.id),
        state = h.snapshot;
    final next = {
      'water': 'start',
      'door': 'open',
      'xiqueer': 'timetable',
      'weilai': 'scan',
      'daomeng': 'events',
    }[p.id]!;
    final read = {
      'xiqueer': 'timetable',
      'weilai': 'wallet',
      'daomeng': 'credits',
    }[p.id];
    final canRead = read != null && h.logged(p.id) && h.enabled(p.id);
    final key = (p.id, h.revision, canRead, h.owners[p.id]);
    if (key != requestKey) {
      requestKey = key;
      if (requestId case final id?) unawaited(_cancelRead(id));
      final id = requestId = canRead ? ++_readSerial : null;
      request = id == null
          ? null
          : _fetch(
              '${p.id}/$read',
              request: id,
              owner: h.owners[p.id],
            ).whenComplete(() {
              if (requestId == id) requestId = null;
            });
    }
    return FutureBuilder<Map<String, dynamic>>(
      key: ValueKey(key),
      future: request,
      builder: (c, s) {
        final logged = h.enabled(p.id) && h.logged(p.id);
        final value = !logged
            ? '—'
            : switch (p.id) {
                'water' =>
                  state['walletBalance'] is num
                      ? '¥${(state['walletBalance'] as num).toStringAsFixed(2)}'
                      : '—',
                'door' => '${_rows(h.door['receipts']).length} 条',
                _ => _txt(s.data?['value']),
              };
        final caption = {
          'water': '可用余额',
          'door': '操作记录',
          'xiqueer': '教学周',
          'weilai': '校园钱包余额',
          'daomeng': '第二课堂学分',
        }[p.id]!;
        return Container(
          padding: const EdgeInsets.fromLTRB(17, 14, 16, 14),
          decoration: BoxDecoration(
            color: pal.surface,
            border: Border.all(color: t.withValues(alpha: .36)),
            borderRadius: BorderRadius.circular(18),
          ),
          child: Stack(
            children: [
              Positioned(
                right: 0,
                top: 0,
                width: 140,
                height: 106,
                child: Opacity(opacity: .17, child: _art(c, p.id, 'engraving')),
              ),
              Column(
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: [
                  Wrap(
                    alignment: WrapAlignment.spaceBetween,
                    crossAxisAlignment: WrapCrossAlignment.center,
                    spacing: 16,
                    runSpacing: 10,
                    children: [
                      Column(
                        crossAxisAlignment: CrossAxisAlignment.start,
                        children: [
                          Text(
                            value,
                            style: _serif(
                              c,
                              26,
                              color: t,
                              spacing: 0,
                            ).copyWith(fontWeight: FontWeight.w700),
                          ),
                          Text(caption, style: _small(c)),
                        ],
                      ),
                      _button(
                        c,
                        p.feature(next)!.title,
                        () => h.go('${p.id}/$next'),
                      ),
                    ],
                  ),
                  if (p.id == 'water') ...[
                    const SizedBox(height: 14),
                    Divider(height: 1, color: t.withValues(alpha: .25)),
                    const SizedBox(height: 9),
                    _kv(
                      c,
                      '我的设备',
                      logged ? '${_rows(state['devices']).length} 台' : '—',
                    ),
                  ],
                ],
              ),
            ],
          ),
        );
      },
    );
  }
}

Widget _kv(BuildContext c, String key, String value) => Column(
  crossAxisAlignment: CrossAxisAlignment.start,
  children: [
    Text(key, style: _small(c, 12)),
    Text(
      value,
      style: TextStyle(
        color: _palette(c).ink,
        fontSize: 16,
        fontWeight: FontWeight.w600,
        height: 1.55,
      ),
    ),
  ],
);

Widget _pluginIcon(BuildContext c, String id) {
  final palette = _palette(c);
  return Container(
    width: 32,
    height: 32,
    alignment: Alignment.center,
    decoration: BoxDecoration(
      color: palette.tintFill(id),
      borderRadius: BorderRadius.circular(10),
    ),
    child: _artIcon(_pluginsByGlyph[id] ?? 'orbit', palette.tint(id), 17),
  );
}

class _Profile extends StatelessWidget {
  const _Profile(this.h);
  final _ShellState h;
  @override
  Widget build(BuildContext c) {
    final p = _palette(c), m = h.catalog;
    Widget group(String name, List<Widget> children) =>
        _section(c, p.neutral, name, children, raised: true);
    Widget setting(
      String name,
      String? desc,
      Widget action, {
      bool stacked = false,
    }) {
      final description = Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Text(
            name,
            style: TextStyle(
              color: p.ink,
              fontSize: 15,
              fontWeight: FontWeight.w600,
            ),
          ),
          if (desc != null) ...[
            const SizedBox(height: 3),
            Text(desc, style: _small(c, 12)),
          ],
        ],
      );
      return Padding(
        padding: const EdgeInsets.symmetric(horizontal: 15, vertical: 13),
        child: stacked || _largeLayout(c)
            ? Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [description, const SizedBox(height: 10), action],
              )
            : Row(
                children: [
                  Expanded(child: description),
                  const SizedBox(width: 8),
                  action,
                ],
              ),
      );
    }

    final modes = {'soft': '柔和', 'normal': '标准', 'vivid': '鲜明'};
    return _CanvasPage(h, 'mine', [
      Row(
        children: [
          Expanded(child: _heading(c, '我的', size: 30)),
          _press(
            c,
            Padding(
              padding: const EdgeInsets.symmetric(horizontal: 10, vertical: 12),
              child: Row(
                mainAxisSize: MainAxisSize.min,
                children: [
                  Icon(Icons.tune_rounded, color: p.control, size: 20),
                  const SizedBox(width: 6),
                  Text(
                    '管理',
                    style: TextStyle(
                      color: p.control,
                      fontWeight: FontWeight.w700,
                    ),
                  ),
                ],
              ),
            ),
            h.directory,
            label: '插件管理',
          ),
        ],
      ),
      const SizedBox(height: 16),
      Container(
        padding: const EdgeInsets.fromLTRB(14, 13, 10, 8),
        decoration: _box(c, radius: 20, shadow: true),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            Text(
              '账号',
              style: _small(
                c,
                12,
              ).copyWith(fontWeight: FontWeight.w700, color: p.ink),
            ),
            const SizedBox(height: 6),
            if (h.installedPlugins.isEmpty) _empty(c, '暂无已安装插件，可在管理中重新安装。'),
            for (final plugin in h.installedPlugins)
              _press(
                c,
                Padding(
                  padding: const EdgeInsets.symmetric(vertical: 8),
                  child: Row(
                    children: [
                      _pluginIcon(c, plugin.id),
                      const SizedBox(width: 11),
                      Expanded(
                        child: Text(
                          plugin.name,
                          style: TextStyle(
                            fontSize: 14,
                            fontWeight: FontWeight.w600,
                            color: p.ink,
                          ),
                        ),
                      ),
                      _statusPill(c, plugin.id, h),
                      const SizedBox(width: 4),
                      _artIcon('right', p.muted.withValues(alpha: .7), 12),
                      const SizedBox(width: 4),
                    ],
                  ),
                ),
                () => h.go(plugin.id),
                radius: 12,
                label: '${plugin.name}，${h.stateLabel(plugin.id)}',
              ),
          ],
        ),
      ),
      group('外观', [
        setting(
          '夜间模式',
          null,
          _Toggle(
            value: p.dark,
            still: h.still,
            label: '夜间模式',
            onChanged: (_) => h.changeTheme(),
          ),
        ),
        setting(
          '粒子强度',
          '控制背景纵深与星轨拖尾',
          Container(
            padding: const EdgeInsets.all(3),
            decoration: BoxDecoration(
              color: p.ink.withValues(alpha: p.dark ? .16 : .05),
              borderRadius: BorderRadius.circular(12),
            ),
            child: Wrap(
              alignment: WrapAlignment.start,
              children: [
                for (final option in modes.entries)
                  _press(
                    c,
                    AnimatedContainer(
                      duration: Duration(milliseconds: h.still ? 0 : 180),
                      padding: const EdgeInsets.symmetric(
                        horizontal: 10,
                        vertical: 7,
                      ),
                      decoration: BoxDecoration(
                        color: option.key == m.intensity
                            ? p.raised
                            : Colors.transparent,
                        borderRadius: BorderRadius.circular(9),
                        boxShadow: option.key == m.intensity
                            ? [
                                BoxShadow(
                                  color: Colors.black.withValues(
                                    alpha: p.dark ? .3 : .07,
                                  ),
                                  blurRadius: 6,
                                  offset: const Offset(0, 2),
                                ),
                              ]
                            : null,
                      ),
                      child: Text(
                        option.value,
                        style: TextStyle(
                          fontSize: 12,
                          fontWeight: option.key == m.intensity
                              ? FontWeight.w700
                              : FontWeight.w500,
                          color: option.key == m.intensity ? p.ink : p.muted,
                        ),
                      ),
                    ),
                    () => unawaited(
                      h.action(
                        () =>
                            m.setStarPreferences(particleIntensity: option.key),
                      ),
                    ),
                    radius: 9,
                    label: '${option.value}粒子强度',
                  ),
              ],
            ),
          ),
          stacked: true,
        ),
      ]),
      group('动效', [
        setting(
          '减少动效',
          '关闭旋转、入场和展开动画',
          _Toggle(
            still: h.still,
            label: '减少动效',
            value: m.reduced,
            onChanged: (v) => h.action(() => m.setReduced(v)),
          ),
        ),
        setting(
          '省电模式',
          '暂停星体持续旋转与粒子动效',
          _Toggle(
            still: h.still,
            label: '省电模式',
            value: m.power,
            onChanged: (v) => h.action(() => m.setStarPreferences(lowPower: v)),
          ),
        ),
      ]),
      group('星域', [
        setting(
          '重置快捷方式',
          '恢复五个插件的默认快捷功能',
          _button(c, '重置', () {
            h.updatePages(() {
              for (final p in starPlugins) {
                h.quick[p.id] = [...p.quick];
              }
            });
            h.persist();
            h.message('已恢复默认快捷功能');
          }),
        ),
      ]),
      group('底部导航', [
        Padding(
          padding: const EdgeInsets.all(13),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              Row(
                children: [
                  const Expanded(child: Text('拖动星卡或功能右侧的抓取点添加入口。')),
                  Text('${h.dock.length} / 5', style: _mono(c)),
                ],
              ),
              const SizedBox(height: 7),
              for (final (i, id) in h.dock.indexed)
                Padding(
                  padding: const EdgeInsets.symmetric(vertical: 3),
                  child: Row(
                    children: [
                      _artIcon(_glyph(id), p.neutral),
                      const SizedBox(width: 9),
                      Expanded(
                        child: Text(
                          _label(id),
                          style: TextStyle(color: p.ink, fontSize: 13),
                        ),
                      ),
                      _mini(
                        c,
                        '↑',
                        '上移${_label(id)}',
                        i > 0 ? () => h.move(id, -1) : null,
                      ),
                      _mini(
                        c,
                        '↓',
                        '下移${_label(id)}',
                        i < h.dock.length - 1 ? () => h.move(id, 1) : null,
                      ),
                      if (id != 'stars' && id != 'mine')
                        _mini(c, '×', '移除${_label(id)}', () => h.remove(id)),
                    ],
                  ),
                ),
              Align(
                alignment: Alignment.centerRight,
                child: _button(c, '恢复默认', h.resetDock),
              ),
            ],
          ),
        ),
      ]),

      if (h.preferenceError != null) Text(h.preferenceError!, style: _small(c)),
    ]);
  }

  Widget _mini(BuildContext c, String face, String label, VoidCallback? tap) =>
      Semantics(
        label: label,
        button: true,
        child: IconButton(
          onPressed: tap,
          tooltip: label,
          iconSize: 20,
          style: IconButton.styleFrom(
            minimumSize: const Size(44, 44),
            foregroundColor: _palette(c).ink,
            disabledForegroundColor: _palette(c).muted.withValues(alpha: .35),
          ),
          icon: Icon(switch (face) {
            '↑' => Icons.arrow_upward_rounded,
            '↓' => Icons.arrow_downward_rounded,
            _ => Icons.close_rounded,
          }),
        ),
      );
}
