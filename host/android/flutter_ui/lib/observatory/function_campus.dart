part of 'observatory.dart';

const _types = {
  'WASHER': '洗衣机',
  'DRYER': '烘干机',
  'SHOE_WASHER': '洗鞋机',
  'WATER_DISPENSER': '饮水机',
  'HAIR_DRYER': '吹风机',
};
bool _available(_Fields r) => const {'可使用', '空闲'}.contains(_str(r['value']));

extension _Campus on _FunctionsState {
  Future<void> loadFavorites() async {
    if (favoriteRequest != null || !mounted || !eligible) return;
    final id = favoriteRequest = ++_readSerial;
    final owner = h.ownerFor('weilai');
    try {
      final result = await _fetch(
        'weilai/favorites',
        request: id,
        owner: owner,
      );
      if (mounted &&
          h.ownerFor('weilai') == owner &&
          eligible &&
          result['loggedIn'] != false) {
        update(
          () =>
              favorites = _rows(result['rows'])
                  .map((r) => _str(r['id']))
                  .toSet(),
        );
      }
    } on Exception {
      if (mounted) update(() => favorites = null);
    } finally {
      favoriteRequest = null;
    }
  }

  Future<void> favorite(_Fields row) async {
    if (saving || !s.current || !eligible || !ready) return;
    final code = _str(row['id']);
    if (code.isEmpty) return;
    if (favorites == null || favoriteRequest != null) {
      s._recordLink(row, data)?.call();
      return;
    }
    final owner = h.ownerFor('weilai');
    update(() => saving = true);
    try {
      final result = await h.command(path, 'favorite', {'item': code});
      if (!mounted || h.ownerFor('weilai') != owner || !eligible) return;
      if (result['favorite'] is bool) {
        update(() {
          if (result['favorite'] == true) {
            favorites?.add(code);
          } else {
            favorites?.remove(code);
          }
        });
      } else {
        await loadFavorites();
      }
    } on PlatformException catch (e) {
      if (mounted && s.current) h.message(_txt(e.message, '无法更新常用设备，请刷新核对。'));
    } finally {
      if (mounted) update(() => saving = false);
    }
  }

  Widget deviceFilters() {
    final names = _types.entries.toList();
    final main = names.take(3).toList();
    final active = main.indexWhere((e) => e.key == s.filter);
    final more = PopupMenuButton<String>(
      tooltip: '设备类型',
      initialValue: s.filter,
      itemBuilder: (c) => [
        for (final e in names)
          CheckedPopupMenuItem<String>(
            checked: e.key == s.filter,
            value: e.key,
            child: Text(e.value),
          ),
      ],
      onSelected: s.changeFilter,
      child: Padding(
        padding: const EdgeInsets.symmetric(vertical: 10),
        child: Icon(Icons.expand_more, size: 18, color: p.low),
      ),
    );
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        Wrap(
          alignment: WrapAlignment.spaceBetween,
          crossAxisAlignment: WrapCrossAlignment.center,
          spacing: 6,
          children: [
            p.press(
              Padding(
                padding: const EdgeInsets.symmetric(vertical: 8),
                child: Row(
                  mainAxisSize: MainAxisSize.min,
                  children: [
                    Flexible(
                      child: p.label(
                        s.buildingRequest == null ? s.locationName : '读取楼栋…',
                        size: p.small ? 15 : 16,
                        weight: 6,
                        color: p.ink,
                      ),
                    ),
                    Icon(Icons.expand_more, size: 18, color: p.ink),
                  ],
                ),
              ),
              s.buildingRequest == null ? s.chooseBuilding : null,
            ),
            Semantics(
              toggled: free,
              child: p.press(
                Padding(
                  padding: const EdgeInsets.symmetric(vertical: 9),
                  child: Row(
                    mainAxisSize: MainAxisSize.min,
                    children: [
                      p.label('仅看空闲', size: 12),
                      const SizedBox(width: 7),
                      p.slide(free),
                    ],
                  ),
                ),
                () => update(() => free = !free),
              ),
            ),
          ],
        ),
        Row(
          children: [
            Expanded(
              child: p.tabs(
                [
                  for (final e in main) e.value,
                  if (active < 0) _types[s.filter]!,
                ],
                active < 0 ? 3 : active,
                (i) {
                  if (i < 3) s.changeFilter(main[i].key);
                },
              ),
            ),
            more,
            p.icon(
              list ? Icons.grid_view_outlined : Icons.format_list_bulleted,
              list ? '网格视图' : '列表视图',
              () => update(() => list = !list),
            ),
          ],
        ),
      ],
    );
  }

  // Official v3.0.1 sends the grouping fields separately. Earlier packages
  // supply only the address; never infer a floor from a device or room number.
  String floorGroup(_Fields row) {
    final floor = _str(row['floorName']), building = _str(row['buildingName']);
    if (floor.isNotEmpty) return _join([building, floor]);
    final address = _str(row['note']);
    final level = RegExp(
      r'(?:地下|负|B)?(?:第)?(?:[0-9]{1,3}|[一二三四五六七八九十两]{1,3})(?:层|楼(?!栋)|[Ff])',
    ).firstMatch(address);
    if (level == null) return _txt(address, '楼层未标注');
    final prefix = address
        .substring(0, level.start)
        .replaceFirst(RegExp(r'[ ·/，-]+$'), '');
    return _join([prefix, level[0]]);
  }

  Widget deviceCard(_Fields r, bool compact, String group) {
    final id = _str(r['id']),
        name = _str(r['title']),
        location = _str(r['note']),
        status = _txt(r['value'], '状态未知');
    final building = _str(r['buildingName']), floor = _str(r['floorName']);
    final room = location
        .split(' · ')
        .where((v) => v != building && v != floor && v != group && v != id)
        .join(' · ');
    final description = _join({
      if (name.isNotEmpty &&
          name != location &&
          name != id &&
          !RegExp(r'^(洗衣机|洗鞋机|烘干机|饮水机|吹风机) *\d+$').hasMatch(name))
        name,
      if (location != group && room.isNotEmpty) room,
    });
    final saved = favorites?.contains(id) == true;
    final star = id.isEmpty
        ? const SizedBox.shrink()
        : p.icon(
            saved ? Icons.star_rounded : Icons.star_outline_rounded,
            favorites == null
                ? '查看收藏状态'
                : saved
                ? '取消收藏$id'
                : '收藏$id',
            saving ? null : () => favorite(r),
          );
    final color = _available(r)
        ? p.good
        : status == '使用中'
        ? p.warn
        : p.low;
    final visual = _machine(s.filter, status == '使用中', small: compact);
    final label = Text(
      _txt(id, '编号未提供'),
      style: p.style(
        id.length > 11
            ? 14
            : compact
            ? 16
            : 18,
        color: p.ink,
        weight: 6,
        spacing: -.3,
      ),
    );
    final details = Column(
      mainAxisSize: MainAxisSize.min,
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        label,
        if (description.isNotEmpty) _space(p.label(description, size: 12), 4),
      ],
    );
    final statusText = Row(
      mainAxisSize: MainAxisSize.min,
      children: [
        Container(
          width: 6,
          height: 6,
          decoration: BoxDecoration(shape: BoxShape.circle, color: color),
        ),
        const SizedBox(width: 6),
        Flexible(
          child: p.label(
            _available(r) ? '空闲' : status,
            color: color,
            size: 13,
            weight: 5,
          ),
        ),
      ],
    );
    if (compact) {
      return Container(
        decoration: p.rule,
        child: Row(
          children: [
            Expanded(
              child: p.press(
                Padding(
                  padding: const EdgeInsets.symmetric(vertical: 13),
                  child: Row(
                    children: [
                      visual,
                      const SizedBox(width: 12),
                      Expanded(
                        child: Column(
                          crossAxisAlignment: CrossAxisAlignment.start,
                          children: [
                            details,
                            if (p.large || id.length > 13)
                              _space(statusText, 6),
                          ],
                        ),
                      ),
                      if (!p.large && id.length <= 13) ...[
                        const SizedBox(width: 6),
                        statusText,
                      ],
                    ],
                  ),
                ),
                link(r),
              ),
            ),
            star,
          ],
        ),
      );
    }
    return DecoratedBox(
      decoration: p.fill(color: p.tile, radius: 16),
      child: Stack(
        children: [
          p.press(
            Padding(
              padding: const EdgeInsets.fromLTRB(14, 12, 14, 15),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: [
                  Padding(
                    padding: EdgeInsets.only(
                      right: id.length <= 10 ? 29 : 0,
                      top: id.length <= 10 ? 0 : 28,
                    ),
                    child: label,
                  ),
                  if (description.isNotEmpty)
                    _space(p.label(description, size: 12), 4),
                  const SizedBox(height: 12),
                  Center(child: visual),
                  const SizedBox(height: 15),
                  Center(child: statusText),
                ],
              ),
            ),
            link(r),
            radius: 16,
          ),
          Positioned(top: 0, right: 0, child: star),
        ],
      ),
    );
  }

  List<Widget> nearby() {
    final groups = <String, List<_Fields>>{};
    for (final r in rows) {
      (groups[floorGroup(r)] ??= []).add(r);
    }
    final out = <Widget>[];
    for (final e in groups.entries) {
      // Older packages may have supplied a single room name as the floor.
      final addresses = e.value.map((row) => _str(row['note'])).toSet();
      final heading =
          addresses.length == 1 &&
              addresses.first.startsWith(e.key) &&
              !e.value.first.containsKey('floorName')
          ? addresses.first
          : e.key;
      final idle = e.value.where(_available).toList();
      final visible = free ? idle : e.value;
      if (visible.isEmpty) continue;
      final compact = list || p.large;
      out.add(
        _block(
          Padding(
            padding: const EdgeInsets.only(top: 16, bottom: 12),
            child: Wrap(
              alignment: WrapAlignment.spaceBetween,
              spacing: 6,
              children: [
                p.label(heading, color: p.ink, weight: 5),
                p.label(
                  '${idle.length} 台空闲 / ${(_recordInt(data['pages']) ?? 1) > 1 ? '本页' : '共'} ${e.value.length} 台',
                  size: 12,
                ),
              ],
            ),
          ),
        ),
      );
      out.add(
        _pairs(
          visible.length,
          (i) => deviceCard(visible[i], compact, heading),
          single: compact,
        ),
      );
    }
    if (out.isEmpty) {
      out.add(_block(p.tip(free ? '本页暂无空闲设备' : _txt(value, '暂无设备'))));
    }
    return out;
  }

  List<Widget> recharge() {
    final enabled = data['rechargeEnabled'] == true;
    return [
      _block(
        p.summary(
          '校园钱包',
          _txt(value, '选择充值金额'),
          caption,
          linkText: '查看钱包',
          onTap: () => go('weilai/wallet'),
        ),
      ),
      _block(p.heading('充值档位')),
      if (rows.isEmpty) _block(p.tip('暂无可用档位')),
      if (!enabled && value != '暂未开放充值') _block(p.tip('暂未开放充值')),
      _pairs(rows.length, (i) {
        final r = rows[i];
        return Container(
          decoration: p.fill(radius: 12),
          child: p.press(
            Padding(
              padding: const EdgeInsets.all(16),
              child: Row(
                children: [
                  Expanded(
                    child: Text(
                      _txt(r['title']),
                      style: p.style(18, weight: 5),
                    ),
                  ),
                  if (enabled)
                    Icon(Icons.chevron_right, color: p.low, size: 18),
                ],
              ),
            ),
            link(r),
          ),
        );
      }, single: p.large),
      if (enabled) _block(p.tip('选择档位后核对实际支付金额。')),
    ];
  }

  List<Widget> campusPages() {
    switch (path) {
      case 'weilai/devices':
        return nearby();
      case 'weilai/favorites':
        return [records(rows, empty: '暂未收藏设备。', glyph: Icons.star_border)];
      case 'weilai/scan':
        return [
          _block(_ScannerMotif(tint: p.ink, still: h.still, onTap: s.scan)),
          _block(Center(child: p.label('对准设备上的二维码'))),
          _block(
            _space(
              p.button(
                '打开扫码相机',
                s.working ? null : s.scan,
                glyph: Icons.qr_code_scanner,
              ),
            ),
          ),
          _block(p.heading('输入设备编号')),
          _block(
            _space(
              TextField(
                controller: s.input,
                textInputAction: TextInputAction.search,
                style: p.style(16),
                decoration: InputDecoration(
                  labelText: '设备编号',
                  border: OutlineInputBorder(
                    borderRadius: BorderRadius.circular(12),
                  ),
                ),
                onSubmitted: s.lookUp,
              ),
              10,
            ),
          ),
          _block(
            _space(
              p.button(
                '查询设备',
                () => s.lookUp(s.input.text),
                secondary: true,
                glyph: Icons.search,
              ),
            ),
          ),
          _block(p.heading('其他方式')),
          _block(
            p.entry(
              '查找附近设备',
              glyph: Icons.place_outlined,
              tap: () => go('weilai/devices'),
            ),
          ),
          _block(
            p.entry(
              '常用设备',
              glyph: Icons.star_outline,
              tap: () => go('weilai/favorites'),
            ),
          ),
          if (rows.isNotEmpty) records(rows),
        ];
      case 'weilai/wallet':
        return wallet(false);
      case 'weilai/recharge':
        return recharge();
      case 'weilai/control':
      case 'weilai/orders':
        final control = path == 'weilai/control';
        final first = rows.firstOrNull;
        return [
          if (control && first != null)
            _block(
              Column(
                children: [
                  if (RegExp('洗衣|烘干|洗鞋').hasMatch(_str(first['title'])))
                    _machine(
                      _str(first['title']).contains('烘干')
                          ? 'DRYER'
                          : _str(first['title']).contains('洗鞋')
                          ? 'SHOE_WASHER'
                          : 'WASHER',
                      true,
                    ),
                  _space(
                    p.label(
                      _txt(first['title']),
                      size: 16,
                      weight: 5,
                      color: p.ink,
                    ),
                    10,
                  ),
                  p.label(_str(first['note']), align: TextAlign.center),
                ],
              ),
            ),
          if (!control && first != null)
            _block(
              p.summary(
                '本页首笔订单',
                _txt(first['title']),
                _join([first['note'], first['value']]),
                linkText: '查看订单',
                onTap: link(first),
              ),
            ),
          _block(
            p.heading(
              control
                  ? '进行中'
                  : rows.length > 1
                  ? '其他订单'
                  : '订单服务',
              control
                  ? p.link('我的订单', () => go('weilai/orders'))
                  : p.link('消费统计', () => go('weilai/stats')),
            ),
          ),
          if (control || rows.length > 1 || first == null)
            records(
              control ? rows : rows.skip(1).toList(),
              empty: control ? '本页暂无进行中的设备' : '暂无订单',
              glyph: Icons.receipt_long_outlined,
            ),
          _block(p.heading('服务支持')),
          if (control)
            _block(
              p.entry(
                '服务消息',
                note: '查看设备与订单通知',
                glyph: Icons.notifications_none,
                tap: () => go('weilai/messages'),
              ),
            ),
          _block(
            p.entry(
              '客服帮助',
              glyph: Icons.headset_mic_outlined,
              tap: () => go('weilai/support'),
            ),
          ),
        ];
      case 'weilai/stats':
        return [
          _block(
            p.summary(
              _txt(caption, '本页订单合计'),
              double.tryParse(value) != null ? '¥$value' : _txt(value),
              '',
              number: true,
              linkText: '查看订单',
              onTap: () => go('weilai/orders'),
            ),
          ),
          _block(p.heading('按设备统计')),
          records(rows, glyph: Icons.receipt_long_outlined),
        ];
      case 'weilai/support':
        return [
          _block(
            p.summary(
              '服务与帮助',
              '设备遇到问题？',
              '先核对订单状态和设备编号。',
              linkText: '查看我的订单',
              onTap: () => go('weilai/orders'),
            ),
          ),
          _block(p.heading('常见问题')),
          records(rows, glyph: Icons.help_outline),
        ];
      case 'weilai/messages':
        return notices();
      default:
        return account();
    }
  }
}
