part of 'star_field.dart';

class _ServicePage extends StatelessWidget {
  const _ServicePage({
    required this.host,
    required this.id,
    required this.heading,
    this.source,
  });
  final _StarShellState host;
  final String id;
  final GlobalKey heading;
  final GlobalKey? source;

  VoidCallback action(String name, [String? target]) =>
      () => unawaited(host._run(() => host.model.starAction(name, target)));

  Widget button(String label, String name, {bool allowed = true}) =>
      FilledButton.tonal(
        onPressed: allowed ? action(name) : null,
        child: Text(label),
      );

  @override
  Widget build(BuildContext context) {
    final palette = StarPalette.of(context);
    final tint = id.startsWith('door.') ? palette.door : palette.life;
    return ListenableBuilder(
      listenable: host.model,
      builder: (context, _) {
        final children = switch (id) {
          'water.start' => _water(context),
          'water.devices' => _devices(context),
          'water.wallet' => _wallet(context),
          'water.tasks' => _tasks(context),
          'water.account' => _accounts(context),
          'door.open' => _door(context),
          'door.history' => _receipts(context),
          _ => const <Widget>[],
        };
        return StarPage(
          heading: _DestinationHero(
            child: Row(
              children: [
                _FeatureFlightIcon(
                  anchor: source,
                  child: Container(
                    width: 36,
                    height: 36,
                    decoration: BoxDecoration(
                      color: tint.withValues(alpha: .10),
                      borderRadius: BorderRadius.circular(9),
                    ),
                    child: Icon(_icons[id], color: tint, size: 21),
                  ),
                ),
                const SizedBox(width: 10),
                Expanded(
                  child: _RouteTitle(
                    key: heading,
                    title: _titles[id]!,
                    tag: ('feature', source ?? heading),
                    style: _heading(context, 30),
                    trail: tint,
                  ),
                ),
              ],
            ),
          ),
          children: [
            _RouteArrival(
              start: source == null ? .14 : .51,
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: children,
              ),
            ),
          ],
        );
      },
    );
  }

  Widget panel(
    BuildContext context,
    String value,
    String description,
    List<Widget> actions,
  ) {
    final palette = StarPalette.of(context);
    return _Surface(
      accent: id.startsWith('door.') ? palette.door : palette.life,
      padding: const EdgeInsets.all(16),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Text(value, style: _heading(context, 24)),
          if (description.isNotEmpty)
            Padding(
              padding: const EdgeInsets.only(top: 7),
              child: Text(
                description,
                style: TextStyle(color: palette.muted, height: 1.5),
              ),
            ),
          const SizedBox(height: 12),
          Wrap(spacing: 8, runSpacing: 4, children: actions),
        ],
      ),
    );
  }

  Widget section(BuildContext context, String label, List<Widget> rows) =>
      Padding(
        padding: const EdgeInsets.only(top: 16),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            Text(label, style: _heading(context, 18)),
            const SizedBox(height: 8),
            _Surface(child: Column(children: rows)),
          ],
        ),
      );

  Map<Object?, Object?> get state => host.state;
  String get waterLoginLabel =>
      state['waterLoginExpired'] == true ? '重新登录用水账户' : '用水登录';

  List<Widget> _water(BuildContext context) {
    final session = _map(state['session']);
    final selected = _rows(state['devices'])
        .where((device) => device['selected'] == true)
        .firstOrNull;
    final active = session.isNotEmpty, starting = session['starting'] == true;
    final authenticated = state['hasAppToken'] == true;
    return [
      panel(
        context,
        active ? (starting ? '正在启动设备' : '正在取水') : '准备取水',
        active
            ? _text(session['device'])
            : !authenticated
            ? (state['waterLoginExpired'] == true
                  ? '用水登录已过期，重新登录后可启动设备'
                  : '完成用水登录后可启动设备')
            : _text(selected?['name'], '请在我的设备中选择饮水机'),
        [
          if (active)
            button(
              state['stopping'] == true ? '正在停止…' : '停止取水',
              'stopWater',
              allowed: !starting && state['stopping'] != true,
            )
          else if (authenticated)
            button('开始取水', 'startWater', allowed: selected != null)
          else
            button(waterLoginLabel, 'login'),
          TextButton(
            onPressed: () => host._openService('water.devices'),
            child: const Text('我的设备'),
          ),
        ],
      ),
      if (session['startedAt'] case final int started)
        Padding(
          padding: const EdgeInsets.only(top: 12),
          child: _Elapsed(started),
        ),
      if (_text(state['stopMessage']).isNotEmpty)
        Text(_text(state['stopMessage'])),
      section(context, '用水概览', [
        if (_text(state['todayWater']).isNotEmpty)
          _Row(title: '今日用水', subtitle: _text(state['todayWater'])),
        _Row(title: '水量估算设置', icon: Icons.tune, onTap: action('waterEstimate')),
      ]),
    ];
  }

  List<Widget> _devices(BuildContext context) {
    final devices = _rows(state['devices']);
    return [
      panel(
        context,
        devices.isEmpty ? '暂无设备' : '${devices.length} 台设备',
        state['deviceSyncing'] == true ? '正在同步设备' : '选择当前取水设备',
        [
          if (state['hasAppToken'] == true) ...[
            button('添加设备', 'addDevice'),
            TextButton(
              onPressed: state['refreshing'] == true ? null : action('refresh'),
              child: const Text('同步'),
            ),
          ] else
            button(waterLoginLabel, 'login'),
        ],
      ),
      if (devices.isNotEmpty)
        section(context, '设备列表', [
          for (final row in devices)
            _Row(
              title: _text(row['name'], '饮水设备'),
              subtitle: [
                if (row['selected'] == true) '当前设备',
                _text(row['note']),
              ].where((s) => s.isNotEmpty).join(' · '),
              icon: row['selected'] == true
                  ? Icons.check_circle_outline
                  : Icons.devices_other_outlined,
              onTap: action('selectDevice', _text(row['id'])),
              trailing: IconButton(
                tooltip: '设备详情',
                icon: const Icon(Icons.more_horiz),
                onPressed: action('deviceDetail', _text(row['id'])),
              ),
            ),
        ]),
    ];
  }

  List<Widget> _wallet(BuildContext context) {
    final balance = state['walletBalance'];
    final bills = _rows(state['bills']);
    final hasWaterLogin = state['hasAppToken'] == true;
    return [
      panel(
        context,
        !hasWaterLogin
            ? (state['waterLoginExpired'] == true ? '用水登录已过期' : '请先完成用水登录')
            : balance is num
            ? '¥${balance.toStringAsFixed(2)}'
            : '余额暂不可用',
        state['pendingRecharge'] == true
            ? (hasWaterLogin ? '有一笔充值订单待确认' : '重新登录后可查看待确认的充值订单')
            : hasWaterLogin
            ? _text(state['walletMessage'], '校园钱包余额')
            : '',
        [
          if (hasWaterLogin) ...[
            button(
              state['pendingRecharge'] == true ? '查看充值进度' : '钱包与充值',
              'wallet',
            ),
            TextButton(
              onPressed: state['refreshing'] == true ? null : action('refresh'),
              child: const Text('刷新'),
            ),
          ] else
            button(waterLoginLabel, 'login'),
        ],
      ),
      section(context, '最近账单', [
        if (_text(state['billsMessage']).isNotEmpty)
          _Row(title: _text(state['billsMessage'])),
        if (bills.isEmpty) const _Row(title: '暂无可展示的账单'),
        for (final bill in bills)
          _Row(
            title: _text(bill['title'], '取水账单'),
            subtitle: _text(bill['time']),
            trailing: bill['amount'] == null
                ? null
                : Text(_text(bill['amount'])),
          ),
        _Row(
          title: '查看账单明细',
          icon: Icons.receipt_long_outlined,
          onTap: action('records'),
        ),
      ]),
    ];
  }

  List<Widget> _tasks(BuildContext context) {
    final task = _map(state['tasks']);
    final points = state['points'];
    final logs = (task['logs'] as List? ?? [])
        .whereType<String>()
        .toList()
        .reversed;
    return [
      panel(
        context,
        task['running'] == true
            ? '任务正在运行'
            : (points is int ? '$points 积分' : '积分任务'),
        _text(task['summary'], '登录后查看积分和任务状态'),
        [
          button('运行积分任务', 'tasks', allowed: task['canRun'] == true),
          TextButton(onPressed: action('records'), child: const Text('查看积分记录')),
        ],
      ),
      section(context, '任务设置', [
        _Row(
          title: '自动积分任务设置',
          icon: Icons.schedule,
          onTap: action('autoTasks'),
        ),
      ]),
      section(context, '最近任务记录', [
        if (logs.isEmpty) const _Row(title: '暂无任务记录'),
        for (final log in logs) _Row(title: log),
      ]),
    ];
  }

  List<Widget> _accounts(BuildContext context) {
    final accounts = _rows(state['accounts']);
    return [
      panel(
        context,
        _text(state['accountTitle'], '未登录'),
        _text(state['accountSubtitle']),
        [
          button('账户管理', 'accounts'),
          TextButton(onPressed: action('login'), child: const Text('登录')),
        ],
      ),
      if (accounts.isNotEmpty)
        section(context, '已添加账户', [
          for (final account in accounts)
            _Row(
              title: _text(account['title']),
              subtitle: _text(account['detail'], _text(account['subtitle'])),
              icon: account['selected'] == true
                  ? Icons.check_circle_outline
                  : Icons.person_outline,
              onTap: account['selected'] == true
                  ? null
                  : action('selectAccount', _text(account['id'])),
            ),
        ]),
    ];
  }

  List<Widget> _door(BuildContext context) {
    final door = _map(state['door']);
    final bound = door['bound'] == true;
    final status = switch (door['action']) {
      'PROCESSING' => '正在处理',
      'CONFIRMED' => '已确认',
      'UNCONFIRMED' => '未确认',
      'FAILED' => '失败',
      _ => bound ? '已绑定' : '未绑定',
    };
    final pending = door['action'] == 'PROCESSING';
    return [
      panel(
        context,
        _text(door['label'], '宿舍门锁'),
        [
          status,
          _text(door['battery']),
          _text(door['message']),
        ].where((s) => s.isNotEmpty).join('\n'),
        [
          if (!bound)
            button('登录并绑定', 'doorBinding')
          else if (door['needsPermission'] == true)
            button('授予附近设备权限', 'doorPermission')
          else if (door['needsBluetooth'] == true)
            button('打开蓝牙', 'doorBluetooth')
          else
            button(pending ? '正在处理…' : '宿舍开门', 'doorOpen', allowed: !pending),
          TextButton(
            onPressed: () => host._openService('door.history'),
            child: const Text('查看操作回执'),
          ),
        ],
      ),
      if (bound)
        Padding(
          padding: const EdgeInsets.only(top: 16),
          child: _Surface(
            child: _Row(
              title: '管理门锁绑定',
              icon: Icons.settings_outlined,
              tint: StarPalette.of(context).door,
              onTap: action('doorBinding'),
            ),
          ),
        ),
    ];
  }

  List<Widget> _receipts(BuildContext context) {
    final records = _rows(_map(state['door'])['receipts']);
    return [
      panel(
        context,
        records.isEmpty ? '暂无操作回执' : '${records.length} 条操作回执',
        '',
        [
          TextButton(
            onPressed: () => host._openService('door.open'),
            child: const Text('返回门禁服务'),
          ),
        ],
      ),
      if (records.isNotEmpty)
        section(context, '操作回执', [
          for (final receipt in records)
            _Row(
              title: _text(receipt['status'], '未确认'),
              trailing: Text(
                receipt['elapsedMillis'] is int
                    ? '${((receipt['elapsedMillis'] as int) / 1000).toStringAsFixed(1)} 秒'
                    : '',
              ),
            ),
        ]),
    ];
  }
}

class _WaterStrip extends StatelessWidget {
  const _WaterStrip({required this.host, required this.session});
  final _StarShellState host;
  final Map<Object?, Object?> session;

  @override
  Widget build(BuildContext context) {
    final palette = StarPalette.of(context);
    final stopping = host.state['stopping'] == true;
    return ConstrainedBox(
      constraints: const BoxConstraints(maxWidth: 480),
      child: _Surface(
        padding: const EdgeInsets.fromLTRB(8, 3, 6, 3),
        child: Row(
          children: [
            Expanded(
              child: InkWell(
                borderRadius: BorderRadius.circular(10),
                onTap: () => host._openService('water.start'),
                child: Padding(
                  padding: const EdgeInsets.all(5),
                  child: Row(
                    children: [
                      Icon(
                        Icons.water_drop_outlined,
                        color: palette.life,
                        size: 20,
                      ),
                      const SizedBox(width: 7),
                      Expanded(
                        child: Column(
                          crossAxisAlignment: CrossAxisAlignment.start,
                          children: [
                            const Text(
                              '正在取水',
                              style: TextStyle(
                                fontWeight: FontWeight.w600,
                                fontSize: 13,
                              ),
                            ),
                            Text(
                              _text(session['device']),
                              maxLines: 1,
                              overflow: TextOverflow.ellipsis,
                              style: TextStyle(
                                fontSize: 12,
                                color: palette.muted,
                              ),
                            ),
                            if (session['startedAt'] case final int started)
                              _Elapsed(started),
                            if (_text(host.state['stopMessage']).isNotEmpty)
                              Text(
                                _text(host.state['stopMessage']),
                                style: const TextStyle(fontSize: 11),
                              ),
                          ],
                        ),
                      ),
                    ],
                  ),
                ),
              ),
            ),
            FilledButton(
              key: const ValueKey('global-stop-water'),
              style: FilledButton.styleFrom(
                backgroundColor: palette.light
                    ? const Color(0xfff2dfd7)
                    : const Color(0xfff0c0ac),
                foregroundColor: const Color(0xff40271f),
              ),
              onPressed: stopping
                  ? null
                  : () => unawaited(
                      host._run(() => host.model.starAction('stopWater')),
                    ),
              child: Text(stopping ? '正在停止…' : '停止取水'),
            ),
          ],
        ),
      ),
    );
  }
}

class _Elapsed extends StatefulWidget {
  const _Elapsed(this.started);
  final int started;
  @override
  State<_Elapsed> createState() => _ElapsedState();
}

class _ElapsedState extends State<_Elapsed> {
  late final Timer _timer;
  @override
  void initState() {
    super.initState();
    _timer = Timer.periodic(const Duration(seconds: 1), (_) {
      if (mounted && TickerMode.valuesOf(context).enabled) setState(() {});
    });
  }

  @override
  void dispose() {
    _timer.cancel();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final seconds = math.max(
      0,
      (DateTime.now().millisecondsSinceEpoch - widget.started) ~/ 1000,
    );
    final minutes = (seconds ~/ 60).toString().padLeft(2, '0');
    final rest = (seconds % 60).toString().padLeft(2, '0');
    return Text(
      '$minutes:$rest',
      style: const TextStyle(fontFamily: _mono, fontSize: 11),
    );
  }
}
