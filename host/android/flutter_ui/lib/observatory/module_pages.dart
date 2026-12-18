part of 'observatory.dart';

/// A module child is placed in the same Flutter Navigator as its calling feature.
class _ModulePage extends StatefulWidget {
  const _ModulePage(this.h, this.plugin, this.address);
  final _ShellState h;
  final StarPlugin plugin;
  final _PageAddress address;
  @override
  State<_ModulePage> createState() => _ModulePageState();
}

class _ModulePageState extends State<_ModulePage> {
  final account = TextEditingController(),
      secret = TextEditingController(),
      search = TextEditingController();
  String school = '', schoolName = '', note = '', error = '';
  int pageNo = 1;
  String loadedQuery = '';
  bool busy = false, ready = false, submitted = false;
  bool orderUnconfirmed = false;
  bool showPassword = false;
  Map<String, dynamic> data = {};
  _ShellState get h => widget.h;
  _PageAddress get address => widget.address;
  String get flow => address.flow;
  String get path => address.path;
  String get plugin => widget.plugin.id;
  String get item => address.item;
  bool get current => mounted && h.routes.last.key == address.key;
  Map<String, dynamic> get contextArgs => {
    'item': item,
    'page': int.tryParse(_txt(address.detail?['page'], '')) ?? pageNo,
    'scene': address.detail?['scene'] ?? '',
    'mode': address.detail?['mode'] ?? '',
    for (final key in ['week', 'day', 'start'])
      if (address.detail?[key] != null)
        key: int.tryParse(address.detail![key].toString()) ?? 0,
  };

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (current) load();
    });
  }

  @override
  void didUpdateWidget(_ModulePage old) {
    super.didUpdateWidget(old);
    if (!ready && !busy && h.logged(plugin)) {
      WidgetsBinding.instance.addPostFrameCallback((_) {
        if (current && !ready && !busy) load();
      });
    }
  }

  @override
  void dispose() {
    account.dispose();
    secret.dispose();
    search.dispose();
    super.dispose();
  }

  Future<Map<String, dynamic>?> perform(
    String op, [
    Map<String, dynamic> extra = const {},
    void Function(PlatformException)? onFailure,
  ]) async {
    if (busy || !current) return null;
    setState(() {
      busy = true;
      error = '';
      note = '';
    });
    final host = h;
    try {
      final result = await host.command(path, op, {...contextArgs, ...extra});
      if (host.mounted &&
          ({
                'commit',
                'favorite',
                'signup',
                'cancelSignup',
                'pause',
                'finish',
                'cancelOrder',
                'sync',
                'pay',
              }.contains(op) ||
              result['verified'] == true)) {
        host.invalidateBusinessData();
      }
      if (!current) return null;
      setState(() => note = _txt(result['message'], ''));
      return result;
    } on PlatformException catch (e) {
      if (op == 'commit' && e.code == 'order_unconfirmed' && host.mounted) {
        host.invalidateBusinessData();
      }
      if (current) {
        setState(() {
          error = e.message ?? '当前服务暂不可用';
          onFailure?.call(e);
        });
      }
      return null;
    } finally {
      if (mounted) setState(() => busy = false);
    }
  }

  Future<void> load({int? page}) async {
    if (flow == 'login' || flow == 'qr') {
      if (mounted) setState(() => ready = true);
      return;
    }
    if (busy || !h.logged(plugin)) return;
    final query = search.text.trim();
    final requestedPage = query == loadedQuery ? page ?? pageNo : 1;
    final r = await perform(flow, {
      'query': query,
      if (flow == 'campusList') 'page': requestedPage,
    });
    if (current) {
      setState(() {
        ready = true;
        if (r != null) {
          data = r;
          if (flow == 'campusList') {
            pageNo = requestedPage;
            loadedQuery = query;
          }
          if (flow == 'cashier') submitted = r['submitted'] == true;
        }
      });
    }
  }

  Future<bool> confirm(String title, String message) async =>
      await showDialog<bool>(
        context: context,
        builder: (ctx) => AlertDialog(
          title: Text(title),
          content: Text(message),
          actions: [
            TextButton(
              onPressed: () => Navigator.pop(ctx, false),
              child: const Text('取消'),
            ),
            FilledButton(
              onPressed: () => Navigator.pop(ctx, true),
              child: const Text('确认'),
            ),
          ],
        ),
      ) ??
      false;
  Future<void> login() async {
    if (account.text.trim().isEmpty ||
        secret.text.isEmpty ||
        (plugin == 'xiqueer' && school.isEmpty)) {
      setState(
        () => error = plugin == 'xiqueer' ? '请选学校并填写账号和密码' : '请完整填写登录信息',
      );
      return;
    }
    final r = await perform('login', {
      'account': account.text.trim(),
      'school': school,
      if (path == 'daomeng/my') 'activityConsent': 'yes',
      if (plugin == 'weilai')
        'code': secret.text.trim()
      else
        'password': secret.text,
    });
    if (!mounted) return;
    secret.clear();
    if (r == null || !current) return;
    await h.accountChanged();
    if (current) {
      h.back();
      h.message(_txt(r['message'], '登录成功'));
    }
  }

  Future<void> pickSchool() async {
    if (busy) return;
    final selected = await showModalBottomSheet<Map<String, dynamic>>(
      context: context,
      useRootNavigator: true,
      isScrollControlled: true,
      useSafeArea: true,
      builder: (c) => _SchoolPicker(h, path),
    );
    if (current && selected != null) {
      setState(() {
        school = _txt(selected['id'], '');
        schoolName = _txt(selected['title']);
      });
    }
  }

  Future<void> mutate(
    String op,
    String title,
    String prompt, {
    Map<String, dynamic> extra = const {},
    bool reload = true,
  }) async {
    if (busy || !await confirm(title, prompt) || !current) return;
    final r = await perform(op, extra);
    if (r == null || !current) return;
    final message = _txt(r['message'], '');
    if (message.isNotEmpty) h.message(message);
    if (reload && current) await load();
    if (current && message.isNotEmpty) setState(() => note = message);
  }

  String get heading => switch (flow) {
    'login' => '${widget.plugin.name}登录',
    'campusList' => '本校可报名活动',
    'campusEvent' => '校园活动详情',
    'myRecord' => '我的活动详情',
    'qr' => '核验网页会话',
    'sync' => '同步结果',
    'device' => '设备详情',
    'quote' => '费用确认',
    'cashier' => '订单收银台',
    'order' => '订单详情',
    _ => '模块详情',
  };
  Widget button(
    BuildContext c,
    String label,
    VoidCallback? action, {
    bool main = false,
  }) => flow != 'login'
      ? _Paper(c).button(label, busy ? null : action, secondary: !main)
      : _button(
          c,
          label,
          busy ? null : action,
          primary: main,
          accent: _palette(c).tint(plugin),
        );
  @override
  Widget build(BuildContext c) {
    final tint = _palette(c).tint(plugin);
    final paper = _Paper(c);
    final widgets = <Widget>[
      if (flow != 'login')
        paper.header(heading, h.back, [], heroPath: path)
      else
        _featureBar(
          c,
          h,
          path: path,
          title: heading,
          tint: tint,
          contextLabel: switch (_feature(path)?.title) {
            final String title when title != heading => title,
            _ => widget.plugin.name,
          },
        ),
      const SizedBox(height: 16),
    ];
    if (flow == 'login') {
      widgets.addAll(loginForm(c, tint));
    } else if (!h.logged(plugin)) {
      widgets.add(
        _panel(
          c,
          tint,
          '',
          h.checkingSessions ? '正在核验账号' : '未登录',
          '',
          h.checkingSessions
              ? []
              : [
                  button(
                    c,
                    '登录${widget.plugin.name}',
                    () => h.go(path, flow: 'login'),
                    main: true,
                  ),
                ],
        ),
      );
    } else if (flow == 'qr') {
      widgets.addAll(qrBody(c, tint));
    } else if (!ready && data.isEmpty) {
      widgets.add(paper.tip('读取中…'));
    } else if (data.isNotEmpty) {
      widgets.addAll(business(c, tint));
    }
    if (busy) {
      widgets.add(
        const Padding(
          padding: EdgeInsets.symmetric(vertical: 10),
          child: LinearProgressIndicator(minHeight: 2),
        ),
      );
    }
    if (error.isNotEmpty || note.isNotEmpty) {
      widgets.add(
        Padding(
          padding: const EdgeInsets.symmetric(vertical: 13),
          child: Semantics(
            liveRegion: true,
            child: _notice(
              c,
              error.isNotEmpty ? error : note,
              tone: error.isNotEmpty ? _palette(c).danger : tint,
              glyph: 'info',
            ),
          ),
        ),
      );
    }
    if (error.isNotEmpty &&
        flow != 'login' &&
        flow != 'qr' &&
        !busy &&
        !orderUnconfirmed) {
      widgets.add(
        button(c, switch (flow) {
          'cashier' => '核对支付状态',
          'quote' => '重新获取费用',
          _ => '重新读取',
        }, flow == 'cashier' ? checkPayment : load),
      );
    }
    if (flow != 'login') {
      return paper.surface(h, address.key, [
        for (final child in widgets)
          if (child is SliverMainAxisGroup) child else _block(child),
      ]);
    }
    return _CanvasPage(h, address.key, [
      for (final (index, child) in widgets.indexed)
        if (index < 4 || child is _ModuleRecordSection)
          child
        else
          _Arrival(child, index - 4),
    ]);
  }

  List<Widget> loginForm(BuildContext c, Color tint) {
    final wl = plugin == 'weilai';
    return [
      Container(
        padding: const EdgeInsets.all(16),
        decoration: _box(c, border: tint.withValues(alpha: .35)),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            if (plugin == 'xiqueer') ...[
              button(c, school.isEmpty ? '选择学校' : schoolName, pickSchool),
              const SizedBox(height: 10),
            ],
            TextField(
              key: const ValueKey('module-account'),
              controller: account,
              textInputAction: TextInputAction.next,
              enabled: !busy,
              autocorrect: false,
              keyboardType: plugin == 'xiqueer'
                  ? TextInputType.text
                  : TextInputType.phone,
              decoration: InputDecoration(
                labelText: plugin == 'xiqueer' ? '学号 / 账号' : '手机号',
                prefixIcon: Icon(
                  plugin == 'xiqueer'
                      ? Icons.school_outlined
                      : Icons.phone_android_rounded,
                  color: tint,
                ),
              ),
            ),
            const SizedBox(height: 10),
            TextField(
              key: const ValueKey('module-secret'),
              controller: secret,
              enabled: !busy,
              obscureText: !wl && !showPassword,
              autocorrect: false,
              enableSuggestions: false,
              keyboardType: wl
                  ? TextInputType.number
                  : TextInputType.visiblePassword,
              onSubmitted: (_) => login(),
              decoration: InputDecoration(
                labelText: wl ? '短信验证码' : '密码',
                prefixIcon: Icon(
                  wl ? Icons.sms_outlined : Icons.lock_outline_rounded,
                  color: tint,
                ),
                suffixIcon: wl
                    ? null
                    : IconButton(
                        tooltip: showPassword ? '隐藏密码' : '显示密码',
                        icon: Icon(
                          showPassword
                              ? Icons.visibility_off_outlined
                              : Icons.visibility_outlined,
                        ),
                        onPressed: busy
                            ? null
                            : () =>
                                  setState(() => showPassword = !showPassword),
                      ),
              ),
            ),
            if (wl)
              Align(
                alignment: Alignment.centerRight,
                child: TextButton(
                  onPressed: busy
                      ? null
                      : () async {
                          if (account.text.trim().isEmpty) {
                            setState(() => error = '请填写手机号');
                            return;
                          }
                          await perform('sendCode', {
                            'account': account.text.trim(),
                          });
                        },
                  child: const Text('获取验证码'),
                ),
              ),
            const SizedBox(height: 16),
            if (path == 'daomeng/my') ...[
              Text('登录后将用此账号授权本机读取报名、签到和关注记录。密码仅用于本次登录。', style: _small(c)),
              const SizedBox(height: 12),
            ],
            button(
              c,
              path == 'daomeng/my' ? '登录并授权我的活动' : '登录',
              login,
              main: true,
            ),
          ],
        ),
      ),
    ];
  }

  List<Widget> qrBody(BuildContext c, Color tint) => [
    _Paper(c).tip('用另一台设备上的到梦空间官方 App 扫描并确认同一账号。'),
    button(c, data['qr'] == null ? '获取登录二维码' : '重新获取', () async {
      final r = await perform('qrBegin');
      if (current && r != null) setState(() => data = r);
    }, main: true),
    if (data['qr'] case final String qr) ...[
      const SizedBox(height: 14),
      Center(child: PluginQr(qr)),
      const SizedBox(height: 12),
      button(c, '我已扫码，核验', () async {
        final r = await perform('qrPoll');
        if (current && r?['verified'] == true) {
          h.back();
          h.refreshPage();
          h.message('网页会话已核验');
        }
      }, main: true),
    ],
  ];

  List<Widget> business(BuildContext c, Color tint) {
    final items = _rows(data['rows']), actions = <Widget>[];
    if (flow == 'device') {
      actions.add(
        button(c, data['favorite'] == true ? '移出常用设备' : '收藏设备', () async {
          final r = await perform('favorite');
          if (current && r != null) setState(() => data = r);
        }),
      );
    }
    if (flow == 'campusEvent') {
      if (data['join'] == true) {
        actions.add(
          button(
            c,
            '报名参加',
            () => mutate(
              'signup',
              '确认报名？',
              '${_txt(data['value'])}\n${_txt(data['rule'], '以服务端报名结果为准。')}',
            ),
            main: true,
          ),
        );
      }
      if (data['cancel'] == true) {
        actions.add(
          button(
            c,
            '取消报名',
            () => mutate(
              'cancelSignup',
              '确认取消报名？',
              '${_txt(data['value'])}\n取消可能影响录取或诚信记录。',
            ),
          ),
        );
      }
      actions.add(button(c, '最近一次报名结果', () => perform('signupResult')));
    }
    if (flow == 'order') {
      if (data['active'] == true) {
        for (final e in {
          'pause': '暂停 / 继续',
          'finish': '结束使用',
          'cancelOrder': '取消订单',
        }.entries) {
          actions.add(
            button(
              c,
              e.value,
              () => mutate(e.key, '确认${e.value}？', '订单 $item'),
            ),
          );
        }
      }
      if (data['payable'] == true) {
        actions.add(
          button(
            c,
            '进入收银台',
            () => h.go(
              path,
              flow: 'cashier',
              item: item,
              detail: {...contextArgs, 'scene': 'paydevice'},
            ),
          ),
        );
      }
    }
    if (flow == 'quote' && orderUnconfirmed) {
      final recharge = path == 'weilai/recharge';
      actions.add(
        button(
          c,
          recharge ? '查看校园钱包' : '查看我的订单',
          () => h.go(recharge ? 'weilai/wallet' : 'weilai/orders'),
          main: true,
        ),
      );
    } else if (flow == 'quote' && data['ticket'] is String) {
      actions.add(button(c, '确认创建订单', createOrder, main: true));
    }
    if (flow == 'cashier') actions.add(button(c, '查询支付状态', checkPayment));
    if (flow != 'quote' && flow != 'cashier') {
      actions.add(
        TextButton.icon(
          onPressed: busy ? null : () => load(),
          icon: const Icon(Icons.refresh_rounded, size: 19),
          label: const Text('刷新'),
        ),
      );
    }
    final paper = _Paper(c);
    final title = _str(data['value']);
    final subtitle = _str(data['caption']);
    return [
      if (flow == 'device' && RegExp('洗衣|烘干|洗鞋').hasMatch(title))
        Center(
          child: _machine(
            title.contains('烘干')
                ? 'DRYER'
                : title.contains('洗鞋')
                ? 'SHOE_WASHER'
                : 'WASHER',
            subtitle.contains('使用中'),
          ),
        ),
      if (title != heading || subtitle.isNotEmpty)
        paper.summary('', title == heading ? '' : title, subtitle),
      for (final action in actions) _space(action, 10),
      if (flow == 'campusList') ...[
        const SizedBox(height: 12),
        TextField(
          controller: search,
          decoration: InputDecoration(
            labelText: '搜索本校活动',
            suffixIcon: IconButton(
              tooltip: '搜索',
              icon: const Icon(Icons.search),
              onPressed: busy ? null : () => load(page: 1),
            ),
          ),
          textInputAction: TextInputAction.search,
          readOnly: busy,
          onSubmitted: (_) => load(page: 1),
        ),
      ],
      _recordList(c, _txt(data['section'], '明细'), items, (row) {
        final id = _txt(row['id'], '');
        if (busy || id.isEmpty) return null;
        return switch (flow) {
          'campusList' => () => h.go(path, flow: 'campusEvent', item: id),
          'device' when data['canStart'] == true => () => h.go(
            path,
            flow: 'quote',
            item: item,
            detail: {'mode': id, 'title': row['title']},
          ),
          'cashier'
              when row['enabled'] == 'true' &&
                  data['paid'] != true &&
                  data['closed'] != true &&
                  !submitted =>
            () => pay(row),
          _ => null,
        };
      }),
      if (flow == 'device' && _txt(data['reason'], '').isNotEmpty)
        Text(_txt(data['reason']), style: _small(c)),
      if (flow == 'campusList')
        _pagination(
          c,
          pageNo,
          null,
          busy ? null : (page) => load(page: page),
          hasMore: data['hasMore'] == true,
        ),
    ];
  }

  Future<void> pay(Map<String, dynamic> method) async {
    if (!await confirm(
          '确认支付？',
          '${_txt(data['value'])}\n订单 $item\n${_txt(method['title'])}',
        ) ||
        !current) {
      return;
    }
    setState(() => submitted = true);
    final r = await perform('pay', {'method': method['id']});
    if (!current) return;
    if (r != null && (r['paid'] == true || r['closed'] == true)) {
      setState(() => data = r);
    } else if (r != null && r['submitted'] != true) {
      setState(() => submitted = false);
    }
  }

  Future<void> checkPayment() async {
    final r = await perform('payStatus');
    if (r == null || !current) return;
    if (r['paid'] == true || r['closed'] == true) {
      h.invalidateBusinessData();
      setState(() => data = r);
      return;
    }
    setState(() => note = '支付状态：${_txt(r['value'], '待核对')}');
    if (r['retryable'] == true) {
      setState(() => submitted = false);
    }
    if (!submitted) await load();
  }

  Future<void> createOrder() async {
    final ticket = data['ticket'];
    final unresolved = _txt(data['unresolved'], '');
    if (unresolved.isNotEmpty &&
        (!await confirm('上次下单结果待核对', '请先在订单或钱包核对上次请求。确认已核对并继续新订单？') ||
            !current ||
            data['ticket'] != ticket)) {
      return;
    }
    if (!await confirm(
          '确认创建订单？',
          '${_txt(data['value'])}\n预计支付 ¥${_txt(data['amount'])}',
        ) ||
        !current ||
        busy ||
        orderUnconfirmed ||
        data['ticket'] != ticket) {
      return;
    }
    final result = await perform(
      'commit',
      {'ticket': ticket, if (unresolved.isNotEmpty) 'acknowledged': unresolved},
      (failure) {
        data = {...data}..remove('ticket');
        orderUnconfirmed =
            failure.code != 'quote_expired' && failure.code != 'order_rejected';
      },
    );
    if (!current || result == null) return;
    if (result['order'] case final String order when order.isNotEmpty) {
      h.go(
        path,
        flow: 'cashier',
        item: order,
        detail: {'scene': result['scene']},
        replace: true,
      );
    } else {
      setState(() {
        error = '订单结果待核对，请查看账单或订单记录';
        orderUnconfirmed = true;
      });
    }
  }
}

class _SchoolPicker extends StatefulWidget {
  const _SchoolPicker(this.h, this.path);
  final _ShellState h;
  final String path;
  @override
  State<_SchoolPicker> createState() => _SchoolPickerState();
}

class _SchoolPickerState extends State<_SchoolPicker> {
  List<Map<String, dynamic>> rows = [];
  int request = 0;
  String failure = '';
  bool loading = true;
  @override
  void initState() {
    super.initState();
    search('');
  }

  Future<void> search(String text) async {
    final version = ++request;
    setState(() {
      rows = [];
      loading = true;
      failure = '';
    });
    try {
      final r = await widget.h.command(widget.path, 'schools', {'query': text});
      if (mounted && version == request) {
        setState(() {
          rows = _rows(r['rows']);
          loading = false;
        });
      }
    } on PlatformException catch (e) {
      if (mounted && version == request) {
        setState(() {
          failure = e.message ?? '学校列表不可用';
          loading = false;
        });
      }
    }
  }

  @override
  Widget build(BuildContext c) => FractionallySizedBox(
    heightFactor: .78,
    child: Padding(
      padding: EdgeInsets.fromLTRB(
        16,
        12,
        16,
        MediaQuery.viewInsetsOf(c).bottom,
      ),
      child: Column(
        children: [
          TextField(
            decoration: const InputDecoration(
              labelText: '搜索学校',
              prefixIcon: Icon(Icons.search),
            ),
            onChanged: search,
          ),
          if (loading) const LinearProgressIndicator(minHeight: 2),
          Expanded(
            child: failure.isNotEmpty || (!loading && rows.isEmpty)
                ? ListView(
                    children: [
                      if (failure.isNotEmpty)
                        _notice(c, failure, tone: _palette(c).danger)
                      else
                        _empty(c, '没有匹配学校'),
                    ],
                  )
                : ListView.builder(
                    itemCount: rows.length,
                    itemBuilder: (c, i) => ListTile(
                      title: Text(_txt(rows[i]['title'])),
                      onTap: () => Navigator.pop(c, rows[i]),
                    ),
                  ),
          ),
        ],
      ),
    ),
  );
}

class _PendingCheckout extends StatefulWidget {
  _PendingCheckout(this.host, this.path, int revision)
    : super(key: ValueKey((path, revision, host.owners['weilai'])));
  final _ShellState host;
  final String path;
  @override
  State<_PendingCheckout> createState() => _PendingCheckoutState();
}

class _PendingCheckoutState extends State<_PendingCheckout> {
  late Future<Map<String, dynamic>> pending = fetch();
  Future<Map<String, dynamic>> fetch() =>
      widget.host.command(widget.path, 'pending');

  @override
  Widget build(BuildContext c) => FutureBuilder<Map<String, dynamic>>(
    future: pending,
    builder: (c, s) {
      if (s.connectionState != ConnectionState.done) {
        return const SizedBox.shrink();
      }
      if (s.hasError) {
        return _button(c, '重新读取待核对订单', () => setState(() => pending = fetch()));
      }
      final latest = _txt(s.data?['order'], '');
      final orders = {
        if (latest.isNotEmpty) latest,
        ..._strings(s.data?['orders']),
      };
      return Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          if (_txt(s.data?['unresolved'], '').isNotEmpty)
            _notice(
              c,
              '上次下单结果待核对，请先检查订单或钱包记录。',
              tone: _palette(c).danger,
              glyph: 'info',
            ),
          for (final id in orders)
            Padding(
              padding: const EdgeInsets.only(top: 8),
              child: _button(
                c,
                orders.length == 1 ? '查看待核对订单' : '核对订单 $id',
                () => widget.host.go(
                  widget.path,
                  flow: 'cashier',
                  item: id,
                  detail: {'scene': s.data?['scene']},
                ),
              ),
            ),
        ],
      );
    },
  );
}
