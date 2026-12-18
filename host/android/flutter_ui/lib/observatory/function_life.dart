part of 'observatory.dart';

// Water exposes recent consumption, not a complete recharge ledger.
// Weilai includes signed amounts. An unsigned Weilai line has no direction.
class _LineItem {
  _LineItem(this.raw, bool water) {
    title = _txt(raw['title'], water ? '接水消费' : '钱包流水');
    final stamp = _str(raw[water ? 'time' : 'note']);
    final m = RegExp(
      r'^(?:(\d{4})[-/.年])?(\d{1,2})[-/.月](\d{1,2})日?(?:[ T](\d{1,2}:\d{2}))?',
    ).firstMatch(stamp);
    if (m != null) {
      final mo = int.parse(m[2]!), d = int.parse(m[3]!);
      if (mo >= 1 &&
          mo <= 12 &&
          d >= 1 &&
          d <= DateTime.utc(int.tryParse(m[1] ?? '') ?? 2000, mo + 1, 0).day) {
        month = '${m[1] == null ? '' : '${m[1]} 年 '}$mo 月';
        day = d.toString().padLeft(2, '0');
        time = m[4] ?? '';
      }
    }
    note = water ? _str(raw['note']) : '';
    if (day.isEmpty) note = _join([stamp, note]);
    source = stamp;
    amount = _str(raw[water ? 'amount' : 'value']);
    final numeric = amount
        .replaceAll(RegExp(r'[\s¥￥元]'), '')
        .replaceAll('−', '-');
    final n = RegExp(r'^[+-]?\d+(?:\.\d{1,2})?$').hasMatch(numeric)
        ? double.tryParse(numeric)
        : null;
    if (n != null && n.isFinite) {
      debit = water || numeric.startsWith('-');
      credit = !debit && numeric.startsWith('+');
      cents = (n.abs() * 100).round();
      amount =
          (debit
              ? '−'
              : credit
              ? '+'
              : '') +
          n.abs().toStringAsFixed(2);
    } else {
      debit = water;
    }
  }
  final _Fields raw;
  String title = '',
      month = '',
      day = '',
      time = '',
      source = '',
      note = '',
      amount = '';
  int? cents;
  bool debit = false, credit = false;
}

extension _Life on _FunctionsState {
  List<_Fields> get bills => _rows(state['bills']);
  String get waterBalance => state['walletBalance'] is num
      ? (state['walletBalance'] as num).toStringAsFixed(2)
      : '—';
  Widget lineItem(_LineItem entry, {bool hidden = false}) {
    final amount = hidden ? '••••' : _txt(entry.amount);
    return p.press(
      Container(
        decoration: p.rule,
        constraints: const BoxConstraints(minHeight: 77),
        padding: const EdgeInsets.symmetric(vertical: 11),
        child: Row(
          children: [
            if (entry.day.isNotEmpty) ...[
              Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                mainAxisSize: MainAxisSize.min,
                children: [
                  Text(entry.day, style: p.style(19, weight: 5)),
                  if (entry.time.isNotEmpty) p.label(entry.time, size: 11),
                ],
              ),
              SizedBox(width: p.small ? 8 : 15),
            ],
            Expanded(
              flex: 3,
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                mainAxisSize: MainAxisSize.min,
                children: [
                  Text(
                    entry.title,
                    style: p.style(p.small ? 14 : 15, weight: 5),
                  ),
                  if (entry.note.isNotEmpty) ...[
                    const SizedBox(height: 4),
                    p.label(entry.note),
                  ],
                ],
              ),
            ),
            const SizedBox(width: 8),
            Flexible(
              flex: 2,
              child: Align(
                alignment: Alignment.centerRight,
                child: Text(
                  amount,
                  textAlign: TextAlign.right,
                  style: p.style(
                    18,
                    weight: 5,
                    color: entry.credit ? p.good : p.ink,
                    spacing: -.4,
                  ),
                ),
              ),
            ),
          ],
        ),
      ),
      () => h.go(
        path,
        detail: {'title': entry.title, 'note': entry.source, 'value': amount},
      ),
      radius: 3,
    );
  }

  List<Widget> wallet(bool water) {
    final ledger = (water ? bills : rows)
        .map((r) => _LineItem(r, water))
        .toList();
    final months = ledger
        .map((r) => r.month.isEmpty ? '日期待确认' : r.month)
        .toSet()
        .toList();
    final selected = months.contains(month) ? month : months.firstOrNull;
    final lines = ledger
        .where((l) => (l.month.isEmpty ? '日期待确认' : l.month) == selected)
        .toList();
    final filtered = lines
        .where((l) => tab == 0 || (tab == 1 ? l.debit : l.credit))
        .toList();
    final cost = lines
        .where((l) => l.debit)
        .fold<int>(0, (sum, l) => sum + (l.cents ?? 0));
    final partial = lines.any(
      (l) => l.debit && l.cents == null || !l.credit && !l.debit,
    );
    final balance = water
        ? waterBalance
        : _txt(value).replaceFirst(RegExp(r'^[¥￥]\s*'), '');
    final ink = p.pick(0xff132e27, 0xfff3fcf7);
    final pending = water && state['pendingRecharge'] == true;
    return [
      _block(
        Container(
          clipBehavior: Clip.antiAlias,
          decoration: p.fill(color: p.pick(0xffe4ebe6, 0xff263731), radius: 16),
          child: CustomPaint(
            painter: _LedgerLines(ink),
            child: Padding(
              padding: EdgeInsets.all(p.small ? 16 : 20),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  p.press(
                    Row(
                      mainAxisSize: MainAxisSize.min,
                      children: [
                        p.label('可用余额', color: ink),
                        const SizedBox(width: 9),
                        Icon(
                          conceal
                              ? Icons.visibility_off_outlined
                              : Icons.visibility_outlined,
                          color: ink,
                          size: 17,
                        ),
                      ],
                    ),
                    () => update(() => conceal = !conceal),
                    semantics: conceal ? '显示金额' : '隐藏金额',
                  ),
                  Padding(
                    padding: const EdgeInsets.only(top: 5, bottom: 19),
                    child: FittedBox(
                      fit: BoxFit.scaleDown,
                      child: Row(
                        crossAxisAlignment: CrossAxisAlignment.baseline,
                        textBaseline: TextBaseline.alphabetic,
                        children: [
                          Text('¥ ', style: p.style(21, color: ink)),
                          Text(
                            conceal ? '••••' : balance,
                            style: p
                                .style(
                                  p.small ? 36 : 48,
                                  color: ink,
                                  weight: 5,
                                  spacing: -1.7,
                                )
                                .copyWith(height: 1.2),
                          ),
                        ],
                      ),
                    ),
                  ),
                  Container(
                    decoration: p.fill(
                      color: p.pick(0xff173c32, 0xffe6f2e8),
                      radius: 30,
                    ),
                    child: p.press(
                      Padding(
                        padding: const EdgeInsets.symmetric(
                          horizontal: 18,
                          vertical: 9,
                        ),
                        child: Row(
                          mainAxisSize: MainAxisSize.min,
                          children: [
                            Flexible(
                              child: p.label(
                                pending ? '查看充值进度' : '充值',
                                size: 14,
                                weight: 5,
                                color: p.bg,
                              ),
                            ),
                            const SizedBox(width: 6),
                            Icon(Icons.north_east, size: 15, color: p.bg),
                          ],
                        ),
                      ),
                      water
                          ? () => h.hostAction(path, 'wallet')
                          : () => go('weilai/recharge'),
                      radius: 30,
                    ),
                  ),
                ],
              ),
            ),
          ),
        ),
      ),
      if (water && !conceal && _str(state['walletMessage']).isNotEmpty)
        _block(p.tip(_str(state['walletMessage']))),
      _block(
        _space(
          Wrap(
            alignment: WrapAlignment.spaceBetween,
            crossAxisAlignment: WrapCrossAlignment.center,
            spacing: 8,
            children: [
              p.press(
                Padding(
                  padding: const EdgeInsets.symmetric(vertical: 7),
                  child: Row(
                    mainAxisSize: MainAxisSize.min,
                    children: [
                      Flexible(
                        child: Text(
                          selected == null || selected == '日期待确认'
                              ? selected ?? '最近账单'
                              : '$selected账单',
                          style: p.style(18, weight: 6),
                        ),
                      ),
                      if (months.length > 1)
                        Icon(Icons.expand_more, size: 20, color: p.ink),
                    ],
                  ),
                ),
                months.length < 2
                    ? null
                    : () async {
                        final result = await pick('账单月份', months, selected);
                        if (mounted && result != null) {
                          update(() {
                            month = result;
                            tab = 0;
                          });
                        }
                      },
              ),
              if (lines.isNotEmpty && !conceal && !partial)
                p.label(
                  '${water ? '近期' : '本页'}支出 ¥${(cost / 100).toStringAsFixed(2)}',
                ),
            ],
          ),
          21,
        ),
      ),
      _block(p.tabs(['全部', '支出', water ? '充值' : '收入'], tab, choose)),
      if (tab == 2 && water) ...[
        _block(p.tip('充值记录可在慧生活钱包中查看。')),
        _block(
          p.button(
            '钱包与充值',
            () => h.hostAction(path, 'wallet'),
            secondary: true,
          ),
        ),
      ] else if (filtered.isEmpty)
        _block(p.tip(water ? _txt(state['billsMessage'], '暂无记录') : '暂无记录'))
      else
        SliverList.builder(
          itemCount: filtered.length,
          itemBuilder: (c, i) => lineItem(filtered[i], hidden: conceal),
        ),
    ];
  }

  Future<void> confirmWater(_Fields selected) async {
    final owner = h.ownerFor('water');
    final agreed = await sheet<bool>(
      '开始取水？',
      (c) => [
        p.tip('${_txt(selected['name'])}。请确认水杯已放稳。'),
        Row(
          children: [
            Expanded(
              child: p.button(
                '取消',
                () => Navigator.pop(c, false),
                secondary: true,
              ),
            ),
            const SizedBox(width: 10),
            Expanded(
              flex: 2,
              child: p.button('确认取水', () => Navigator.pop(c, true)),
            ),
          ],
        ),
      ],
    );
    if (agreed != true ||
        !mounted ||
        !s.current ||
        !eligible ||
        h.ownerFor('water') != owner ||
        h.waterInProgress) {
      return;
    }
    final current = _rows(state['devices'])
        .where((d) => d['selected'] == true)
        .firstOrNull;
    if (current == null || current['id'] != selected['id']) {
      h.message('默认设备已改变，请重新确认');
      return;
    }
    await h.hostAction(path, 'startWater');
  }

  List<Widget> waterPages() {
    final session = h.waterSession,
        devices = _rows(state['devices']),
        tasks = _map(state['tasks']);
    final selected = devices.where((d) => d['selected'] == true).firstOrNull;
    final running = session.isNotEmpty;
    final starting = session['starting'] == true,
        stopping = state['stopping'] == true;
    final name = running
        ? _txt(session['device'], '正在使用的设备')
        : _txt(selected?['name'], '请选择默认饮水机');
    final parts = name.split(' · ');
    final title = parts.first,
        note = parts.length > 1
            ? parts.skip(1).join(' · ')
            : _str(selected?['note']);
    void doOp(String action) => h.hostAction(path, action);
    switch (path) {
      case 'water/start':
        return [
          _block(
            Container(
              clipBehavior: Clip.antiAlias,
              constraints: const BoxConstraints(minHeight: 175),
              decoration: p.fill(
                color: p.pick(0xffeef4f5, 0xff212e33),
                radius: 16,
              ),
              child: CustomPaint(
                painter: _ReservoirLines(p.dark, running),
                child: Padding(
                  padding: EdgeInsets.fromLTRB(22, 16, 22, running ? 68 : 45),
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      Row(
                        children: [
                          Expanded(
                            child: p.label(
                              stopping
                                  ? '正在停止'
                                  : starting
                                  ? '正在启动'
                                  : running
                                  ? '正在取水'
                                  : '默认饮水机',
                            ),
                          ),
                          if (!running)
                            p.link(
                              '更换',
                              () => go('water/devices'),
                              after: Icons.expand_more,
                            ),
                        ],
                      ),
                      Text(title, style: p.style(24, weight: 6, spacing: -.6)),
                      if (note.isNotEmpty) p.label(note),
                    ],
                  ),
                ),
              ),
            ),
          ),
          _block(
            _space(
              running
                  ? p.button(
                      stopping
                          ? '正在停止…'
                          : starting
                          ? '正在启动…'
                          : '停止取水',
                      starting || stopping ? null : () => doOp('stopWater'),
                      stop: true,
                    )
                  : selected == null
                  ? p.button('我的设备', () => go('water/devices'))
                  : p.button('开始取水', () => confirmWater(selected)),
            ),
          ),
          if (_str(state['stopMessage']).isNotEmpty)
            _block(p.tip(_str(state['stopMessage']))),
          _block(p.heading('我的账户')),
          _block(
            p.entry(
              '钱包余额',
              note: state['pendingRecharge'] == true
                  ? '有充值订单待确认'
                  : _join([
                      if (state['todayWater'] != null) '今日用水',
                      state['todayWater'],
                    ], ' '),
              value: waterBalance == '—' ? '—' : '¥$waterBalance',
              tone: p.good,
              glyph: Icons.account_balance_wallet_outlined,
              tap: () => go('water/wallet'),
            ),
          ),
          _block(
            p.entry(
              '积分任务',
              note: _str(tasks['summary']),
              value: state['points'] == null ? '—' : '${state['points']} 积分',
              tone: p.warn,
              glyph: Icons.card_giftcard,
              tap: () => go('water/tasks'),
            ),
          ),
          _block(p.heading('最近使用', p.link('全部账单', () => go('water/wallet')))),
          records(
            bills.take(2).toList(),
            empty: _txt(state['billsMessage'], '暂无取水记录'),
            build: (r) => p.entry(
              _txt(r['title'], '接水消费'),
              note: _str(r['time']),
              value: _str(r['amount']),
              glyph: Icons.local_drink_outlined,
              tap: () => go('water/wallet'),
            ),
          ),
        ];
      case 'water/devices':
        return [
          _block(
            p.summary(
              '默认饮水机',
              title,
              note,
              linkText: '前往取水',
              onTap: () => go('water/start'),
            ),
          ),
          _block(
            p.heading(
              '已绑定设备',
              p.link(
                '同步设备',
                state['deviceSyncing'] == true ? null : () => doOp('refresh'),
                after: Icons.refresh,
              ),
            ),
          ),
          records(
            devices,
            empty: '还没有绑定设备',
            build: (r) => p.entry(
              _txt(r['name']),
              note: _str(r['note']),
              value: r['selected'] == true ? '默认' : '',
              tone: p.good,
              glyph: Icons.local_drink_outlined,
              tap: _str(r['id']).isEmpty
                  ? null
                  : () =>
                        s._waterDevice(context, _str(r['id']), _txt(r['name'])),
            ),
          ),
          _block(
            _space(
              p.button(
                '添加设备',
                () => doOp('addDevice'),
                secondary: true,
                glyph: Icons.add,
              ),
            ),
          ),
        ];
      case 'water/wallet':
        return wallet(true);
      case 'water/tasks':
        final logs = tasks['logs'] is List
            ? (tasks['logs'] as List).reversed.toList()
            : const [];
        return [
          _block(
            p.summary(
              '当前积分',
              state['points'] == null ? '—' : '${state['points']} 分',
              _str(tasks['summary']),
              linkText: '积分记录',
              onTap: () => doOp('records'),
              number: true,
            ),
          ),
          _block(
            p.heading(
              '今日任务',
              p.link('任务设置', () => doOp('autoTasks'), after: Icons.tune),
            ),
          ),
          _block(
            _space(
              p.button(
                tasks['running'] == true ? '正在运行…' : '运行积分任务',
                tasks['canRun'] == true && tasks['running'] != true
                    ? () => doOp('tasks')
                    : null,
              ),
              6,
            ),
          ),
          _block(p.heading('最近任务记录')),
          if (logs.isEmpty) _block(p.tip('暂无记录')),
          SliverList.builder(
            itemCount: logs.length,
            itemBuilder: (c, i) => p.entry(_txt(logs[i]), glyph: Icons.history),
          ),
        ];
      default:
        return [
          _block(
            p.summary(
              '慧生活　·　已登录',
              _txt(state['accountTitle'], '当前账号'),
              _str(state['accountSubtitle']),
            ),
          ),
          _block(p.heading('已添加账户', p.link('管理账号', () => doOp('accounts')))),
          records(
            _rows(state['accounts']),
            build: (r) => p.entry(
              _txt(r['title']),
              note: _str(r['subtitle']),
              glyph: Icons.person_outline,
              value: r['selected'] == true ? '当前' : '切换账号',
              tone: r['selected'] == true ? p.good : p.low,
              tap: _str(r['id']).isEmpty || r['selected'] == true
                  ? null
                  : () => h.hostAction(path, 'selectAccount', _str(r['id'])),
            ),
          ),
          _block(
            _space(
              p.button(
                '添加账号',
                () => doOp('login'),
                secondary: true,
                glyph: Icons.add,
              ),
            ),
          ),
        ];
    }
  }

  List<Widget> doorPages() {
    final d = h.door, history = path == 'door/history';
    final logs = _rows(d['receipts']);
    final processing = d['action'] == 'PROCESSING';
    final (title, action) = d['needsPermission'] == true
        ? ('授予附近设备权限', 'doorPermission')
        : d['needsBluetooth'] == true
        ? ('打开蓝牙', 'doorBluetooth')
        : (processing ? '正在处理…' : '点击开门', 'doorOpen');
    String elapsed(_Fields r) => r['elapsedMillis'] is num
        ? '${((r['elapsedMillis'] as num) / 1000).toStringAsFixed(2)} 秒'
        : '';
    bool success(_Fields r) => {'开门成功', '已确认', '已完成'}.contains(r['status']);
    final visible = history
        ? logs
              .where(
                (r) =>
                    tab == 0 ||
                    tab == 1 && success(r) ||
                    tab == 2 && !success(r),
              )
              .toList()
        : logs.take(3).toList();
    return [
      if (!history) ...[
        _block(Center(child: p.label(_txt(d['label'], '宿舍门锁')))),
        _block(
          Padding(
            padding: const EdgeInsets.symmetric(vertical: 34),
            child: Center(
              child: Container(
                width: 164,
                height: 164,
                decoration: BoxDecoration(
                  shape: BoxShape.circle,
                  color: p.ink,
                  boxShadow: [
                    BoxShadow(color: p.stroke, spreadRadius: 8),
                    BoxShadow(color: p.soft, spreadRadius: 7),
                  ],
                ),
                child: p.press(
                  Column(
                    mainAxisAlignment: MainAxisAlignment.center,
                    children: [
                      Icon(Icons.lock_outline_rounded, size: 38, color: p.bg),
                      const SizedBox(height: 16),
                      Padding(
                        padding: const EdgeInsets.symmetric(horizontal: 12),
                        child: FittedBox(
                          fit: BoxFit.scaleDown,
                          child: p.label(
                            title,
                            size: 15,
                            color: p.bg,
                            align: TextAlign.center,
                          ),
                        ),
                      ),
                    ],
                  ),
                  processing ? null : () => h.hostAction(path, action),
                  radius: 90,
                ),
              ),
            ),
          ),
        ),
        _block(
          Center(
            child: p.label(
              _join([_txt(d['message'], '已绑定，请靠近门锁'), d['battery']]),
              align: TextAlign.center,
            ),
          ),
        ),
        _block(p.heading('最近记录', p.link('全部记录', () => go('door/history')))),
      ] else ...[
        _block(
          p.summary(
            '最近一次',
            logs.isEmpty ? '暂无记录' : _txt(logs.first['status'], '未确认'),
            _join([if (logs.isNotEmpty) elapsed(logs.first), d['label']]),
            linkText: '返回门锁',
            onTap: () => go('door/open'),
          ),
        ),
        _block(p.tabs(['全部', '已确认', '未确认或失败'], tab, choose)),
      ],
      records(
        visible,
        build: (r) => p.entry(
          _txt(r['status'], '未确认'),
          note: _str(r['time']),
          value: elapsed(r),
          tone: success(r) ? p.good : p.warn,
          glyph: success(r)
              ? Icons.check_circle_outline
              : Icons.help_outline_rounded,
          tap: () => h.go(
            path,
            detail: {
              'title': r['status'],
              'note': d['label'],
              'value': elapsed(r),
            },
          ),
        ),
      ),
      if (history) _block(p.tip('未确认表示没有收到明确结果，请现场核对。')),
    ];
  }
}
