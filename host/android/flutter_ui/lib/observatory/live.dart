part of 'observatory.dart';

int _readSerial = 0;

Future<void> _cancelRead(int request) async {
  try {
    await _channel.invokeMethod<void>('cancelObservatoryFeature', {
      'request': request,
    });
  } on PlatformException {
    // The engine may already be closing.
  } on MissingPluginException {
    // The engine may already be closing.
  }
}

Future<Map<String, dynamic>> _fetch(
  String route, {
  required int request,
  String? owner,
  int page = 1,
  int week = 0,
  String filter = '',
  String item = '',
  String selection = '',
  bool fresh = false,
}) async {
  try {
    final value = await _channel
        .invokeMethod('observatoryFeature', {
          'route': route,
          'request': request,
          'owner': ?owner,
          'page': page,
          'week': week,
          'filter': filter,
          'item': item,
          'selection': selection,
          'fresh': fresh,
        })
        .timeout(Duration(seconds: route == 'weilai/devices' ? 76 : 41));
    final data = _map(value);
    return {...data, 'rows': _rows(data['rows'])};
  } on TimeoutException {
    unawaited(_cancelRead(request));
    throw PlatformException(code: 'feature_timeout', message: '读取超时，请稍后重试');
  }
}

Map<String, dynamic> _record(
  String title, {
  String note = '',
  String value = '',
  String id = '',
}) => {'title': title, 'note': note, 'value': value, 'id': id};

int? _recordInt(Object? value) =>
    value is int ? value : int.tryParse(_txt(value, ''));

class _Service extends StatefulWidget {
  const _Service(this.h, this.plugin, this.f, this.address, {super.key});
  final _ShellState h;
  final StarPlugin plugin;
  final StarFeature f;
  final _PageAddress address;
  @override
  State<_Service> createState() => _ServiceState();
}

class _ServiceState extends State<_Service> {
  _ShellState get h => widget.h;
  StarPlugin get p => widget.plugin;
  String get path => widget.address.path;
  int index = 1, week = 0, attempt = 0;
  int? listingRequest, buildingRequest;
  bool freshNext = false;
  bool working = false;
  final calendar = _CalendarPrefs();
  final examPrefs = _ExamPrefs();
  int? checkinDay;
  String filter = 'WASHER', selection = '', locationName = '全部楼栋';
  Record? readKey;
  Future<Map<String, dynamic>>? pending;
  late final input = TextEditingController();
  @override
  void dispose() {
    if (listingRequest case final request?) unawaited(_cancelRead(request));
    if (buildingRequest case final request?) unawaited(_cancelRead(request));
    input.dispose();
    super.dispose();
  }

  void setWeek(int number) => setState(() => week = number);

  void changeFilter(String type) {
    if (filter == type) return;
    setState(() {
      if (buildingRequest case final request?) unawaited(_cancelRead(request));
      buildingRequest = null;
      filter = type;
      selection = '';
      locationName = '全部楼栋';
      index = 1;
    });
  }

  void setPage(int page) => setState(() => index = page);

  String get loginText => p.id == 'door' ? '登录并绑定' : '登录${p.name}';
  VoidCallback get login =>
      () => switch (p.id) {
        'door' => h.hostAction(path, 'doorBinding'),
        'water' => h.hostAction(path, 'login'),
        _ => Future<void>.sync(() => h.go(path, flow: 'login')),
      };
  void again() => setState(() {
    attempt++;
    freshNext = true;
  });
  @override
  Widget build(BuildContext c) {
    final pal = _palette(c),
        t = pal.tint(p.id),
        f = widget.f,
        detail = widget.address.detail;
    final logged = h.logged(p.id), external = p.id != 'water' && p.id != 'door';
    final disabled = h.disabled(p.id);
    final owner = h.owners[p.id];
    final query = (
      path,
      widget.address.item,
      index,
      week,
      filter,
      selection,
      attempt,
      h.revision,
      owner,
      logged,
      disabled,
      detail != null,
    );
    if (readKey != query) {
      readKey = query;
      if (listingRequest case final request?) unawaited(_cancelRead(request));
      listingRequest = null;
      pending = null;
      if (external && logged && !disabled && detail == null) {
        final request = listingRequest = ++_readSerial;
        pending =
            _fetch(
              path,
              request: request,
              owner: owner,
              item: widget.address.item,
              page: index,
              week: week,
              filter: filter,
              selection: selection,
              fresh: freshNext,
            ).whenComplete(() {
              if (listingRequest == request) listingRequest = null;
            });
      }
      freshNext = false;
    }
    if (!const {
      _timetableRoute,
      _examRoute,
      _gradesRoute,
      'xiqueer/checkin',
    }.contains(path)) {
      return FutureBuilder<Map<String, dynamic>>(
        future: pending,
        builder: (_, reply) => _Functions(this, reply),
      );
    }
    final header = _featureBar(
      c,
      h,
      path: path,
      title: _txt(detail?['title'], f.title),
      contextLabel: detail == null ? p.name : f.title,
      tint: t,
    );
    Widget view(List<Widget> panels) => _CanvasPage(h, widget.address.key, [
      header,
      const SizedBox(height: 16),
      for (final (index, panel) in panels.indexed)
        if (panel is _ModuleRecordSection) panel else _Arrival(panel, index),
    ], useSlivers: false);

    List<Widget> body;
    if (disabled) {
      body = [
        _panel(c, t, '插件状态', h.stateLabel(p.id), p.name, [
          _button(c, '管理插件', h.directory, primary: true),
        ]),
      ];
    } else if (!logged) {
      body = [
        _panel(
          c,
          t,
          '',
          p.id == 'door' ? '未绑定' : '未登录',
          p.id == 'door' ? '绑定后可查看宿舍门锁及操作记录。' : '登录后可查看${f.title}。',
          [_button(c, loginText, login, primary: true)],
        ),
      ];
    } else if (detail != null) {
      final fields = [
        'note',
        'value',
        'time',
      ].where((field) => _txt(detail[field], '').isNotEmpty);
      body = [
        _section(c, t, '详情', [
          if (fields.isEmpty) _empty(c, '暂无详情'),
          for (final field in fields)
            _dataRow(
              c,
              {'note': '说明', 'value': '状态 / 数值', 'time': '时间'}[field]!,
              _txt(detail[field]),
              '',
              f.glyph,
              t,
            ),
        ]),
      ];
    } else {
      return FutureBuilder<Map<String, dynamic>>(
        future: pending,
        builder: (c, s) {
          if (s.connectionState != ConnectionState.done) {
            return view(_loading(c));
          }
          if (s.hasError) {
            final err = s.error;
            return view([
              _notice(
                c,
                err is PlatformException
                    ? _txt(err.message, '请稍后重试')
                    : '服务连接失败，请稍后重试。',
                tone: _palette(c).danger,
                glyph: 'info',
              ),
              const SizedBox(height: 12),
              _panel(c, t, '', '暂时无法读取', '', [
                _button(c, '重新加载', again, primary: true),
                if (path == 'daomeng/my')
                  _button(c, '核验网页会话', () => h.go(path, flow: 'qr')),
                _button(c, '重新登录', login),
              ]),
            ]);
          }
          final data = s.data ?? {};
          if (data['loggedIn'] == false) {
            return view([
              _panel(c, t, '', '未登录', '登录后可查看此页。', [
                _button(c, loginText, login, primary: true),
              ]),
            ]);
          }
          if (path == 'xiqueer/checkin') {
            return _Checkin(this, data, key: ObjectKey(data));
          }
          if (path == _examRoute) {
            return _Exams(this, _rows(data['rows']), key: ObjectKey(data));
          }
          if (path == _gradesRoute) {
            final error = _str(data['gradeError']);
            if (error.isNotEmpty) {
              final options = _rows(data['options']);
              return view([
                _notice(c, error, tone: _palette(c).danger, glyph: 'info'),
                const SizedBox(height: 12),
                _panel(
                  c,
                  t,
                  '学业成绩',
                  _txt(data['caption'], '当前学期'),
                  '成绩尚未读取成功',
                  [
                    _button(c, '重试当前学期', again, primary: true),
                    if (options.length > 1)
                      _button(c, '切换学期', () async {
                        final before = h.revision;
                        final result = await _pickRecord(
                          options,
                          selectedId: _str(data['selected']),
                        );
                        if (!current ||
                            result == null ||
                            h.revision != before) {
                          return;
                        }
                        setState(() {
                          selection = _str(result['id']);
                          attempt++;
                          freshNext = true;
                        });
                      }),
                    _button(c, '重新登录', login),
                  ],
                ),
              ]);
            }
            return _Grades(this, data, key: ObjectKey(data));
          }
          if (path == _timetableRoute) {
            return _Timetable(this, data, key: ObjectKey(data));
          }
          return view([_empty(c, '暂无数据')]);
        },
      );
    }
    return view(body);
  }

  Map<String, dynamic> get state => h.snapshot;
  Future<void> _waterDevice(BuildContext c, String id, String name) async {
    final action = await showModalBottomSheet<String>(
      context: c,
      builder: (sheet) => SafeArea(
        child: ListView(
          shrinkWrap: true,
          children: [
            ListTile(title: Text(name)),
            for (final (op, label) in [
              ('selectDevice', '设为默认设备'),
              ('deviceDetail', '设备详情'),
            ])
              ListTile(
                title: Text(label),
                onTap: () => Navigator.pop(sheet, op),
              ),
          ],
        ),
      ),
    );
    if (action != null && current) await h.hostAction(path, action, id);
  }

  VoidCallback? _recordLink(
    Map<String, dynamic> row,
    Map<String, dynamic> data,
  ) {
    final id = _txt(row['id'], '');
    final flow = id.isEmpty
        ? null
        : switch (path) {
            'weilai/devices' || 'weilai/scan' || 'weilai/favorites' => 'device',
            'weilai/recharge' => 'quote',
            'weilai/orders' || 'weilai/control' => 'order',
            'daomeng/my' => 'myRecord',
            'daomeng/events' => '',
            _ => null,
          };
    if (flow == 'quote' && data['rechargeEnabled'] != true) return null;
    if (flow == null) return () => h.go(path, detail: row);
    return () => h.go(
      path,
      flow: flow,
      item: id,
      detail: switch (flow) {
        'device' || '' => null,
        'quote' => {'title': row['title']},
        _ => row,
      },
    );
  }

  bool get current => mounted && h.routes.last.key == widget.address.key;
  Future<void> scan() async {
    if (working) return;
    setState(() => working = true);
    try {
      final result = await h.command(path, 'scan');
      final code = _txt(result['device'], '');
      if (current && code.isNotEmpty) h.go(path, flow: 'device', item: code);
    } on PlatformException catch (e) {
      if (current) h.message(e.message ?? '无法打开相机');
    } finally {
      if (mounted) setState(() => working = false);
    }
  }

  Future<void> accountOp(
    String op, [
    Map<String, dynamic> args = const {},
  ]) async {
    if (working) return;
    setState(() => working = true);
    try {
      final r = await h.command(path, op, args);
      if (current) {
        h.message(_txt(r['message'], '已更新'));
        await h.accountChanged();
      }
    } on PlatformException catch (e) {
      if (current) h.message(e.message ?? '账号操作失败');
    } finally {
      if (mounted) setState(() => working = false);
    }
  }

  Future<void> logout() async {
    final confirmed = await showDialog<bool>(
      context: context,
      builder: (ctx) => AlertDialog(
        title: Text('退出${p.name}账号？'),
        actions: [
          TextButton(
            onPressed: () => Navigator.pop(ctx, false),
            child: const Text('取消'),
          ),
          FilledButton(
            onPressed: () => Navigator.pop(ctx, true),
            child: const Text('退出'),
          ),
        ],
      ),
    );
    if (confirmed == true && current) await accountOp('logout');
  }

  Future<Map<String, dynamic>?> _pickRecord(
    List<Map<String, dynamic>> rows, {
    String? selectedId,
  }) => showModalBottomSheet<Map<String, dynamic>>(
    context: context,
    useRootNavigator: true,
    isScrollControlled: true,
    builder: (ctx) => SafeArea(
      child: FractionallySizedBox(
        heightFactor: .65,
        child: ListView.builder(
          itemCount: rows.length,
          itemBuilder: (ctx, i) => ListTile(
            title: Text(_txt(rows[i]['title'])),
            selected: selectedId != null && rows[i]['id'] == selectedId,
            subtitle: _txt(rows[i]['note'], '').isEmpty
                ? null
                : Text(_txt(rows[i]['note'])),
            onTap: () => Navigator.pop(ctx, rows[i]),
          ),
        ),
      ),
    ),
  );

  Future<void> chooseBuilding() async {
    if (buildingRequest != null) return;
    final epoch = h.revision;
    final type = filter;
    final request = ++_readSerial;
    setState(() => buildingRequest = request);
    try {
      final data = await _fetch(
        'weilai/buildings',
        request: request,
        owner: h.owners[p.id],
        filter: type,
      );
      if (!mounted || !current || epoch != h.revision || type != filter) return;
      final options = [_record('全部楼栋'), ..._rows(data['rows'])];
      final value = await _pickRecord(options, selectedId: selection);
      if (current && epoch == h.revision && type == filter && value != null) {
        setState(() {
          selection = _txt(value['id'], '');
          locationName = _txt(value['title']);
          index = 1;
        });
      }
    } on PlatformException catch (e) {
      if (current && buildingRequest == request) {
        h.message(e.message ?? '暂时无法读取楼栋');
      }
    } finally {
      if (mounted && buildingRequest == request) {
        setState(() => buildingRequest = null);
      }
    }
  }

  void lookUp(String v) {
    if (v.trim().isNotEmpty) h.go(path, flow: 'device', item: v.trim());
  }
}

Widget _panel(
  BuildContext c,
  Color tint,
  String label,
  String value,
  String caption,
  List<Widget> actions, {
  bool refreshOnly = false,
}) {
  final p = _palette(c);
  final summary = label.isNotEmpty || value.isNotEmpty || caption.isNotEmpty;
  final short = value.length <= (_largeLayout(c) ? 5 : 10);
  final inlineRefresh =
      refreshOnly && value.isNotEmpty && !_largeLayout(c) && short;
  return Container(
    clipBehavior: Clip.antiAlias,
    decoration: _box(
      c,
      radius: 21,
      border: tint.withValues(alpha: p.dark ? .32 : .18),
      shadow: true,
    ),
    child: Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        if (summary)
          DecoratedBox(
            decoration: BoxDecoration(
              gradient: LinearGradient(
                colors: [
                  Color.lerp(p.surface, tint, p.dark ? .08 : .035)!,
                  Color.lerp(p.surface, tint, p.dark ? .19 : .13)!,
                ],
              ),
            ),
            child: CustomPaint(
              painter: _PanelOrbit(tint),
              child: Padding(
                padding: const EdgeInsets.fromLTRB(18, 19, 18, 19),
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    if (label.isNotEmpty) _sectionHeading(c, label, tint),
                    if (value.isNotEmpty)
                      Row(
                        children: [
                          Expanded(
                            child: Semantics(
                              header: true,
                              child: Text(
                                value,
                                style: _serif(c, short ? 27 : 19, spacing: .2)
                                    .copyWith(
                                      fontWeight: FontWeight.w700,
                                      height: 1.38,
                                    ),
                              ),
                            ),
                          ),
                          if (inlineRefresh)
                            DecoratedBox(
                              decoration: _box(
                                c,
                                fill: p.surface.withValues(alpha: .92),
                                radius: 14,
                              ),
                              child: actions.single,
                            ),
                        ],
                      ),
                    if (caption.isNotEmpty)
                      Padding(
                        padding: EdgeInsets.only(top: value.isNotEmpty ? 6 : 0),
                        child: Text(
                          caption,
                          style: _small(
                            c,
                            14,
                          ).copyWith(color: p.ink.withValues(alpha: .83)),
                        ),
                      ),
                  ],
                ),
              ),
            ),
          ),
        if (actions.isNotEmpty && !inlineRefresh)
          Padding(
            padding: const EdgeInsets.all(12),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                actions.first,
                if (actions.length > 1) ...[
                  const SizedBox(height: 8),
                  if (actions.length == 2)
                    actions.last
                  else
                    LayoutBuilder(
                      builder: (c, b) {
                        final onePerLine =
                            b.maxWidth < 278 ||
                            MediaQuery.textScalerOf(c).scale(14) > 18;
                        return Wrap(
                          spacing: 8,
                          runSpacing: 8,
                          children: [
                            for (final a in actions.skip(1))
                              SizedBox(
                                width: onePerLine
                                    ? b.maxWidth
                                    : (b.maxWidth - 8) / 2,
                                child: a,
                              ),
                          ],
                        );
                      },
                    ),
                ],
              ],
            ),
          ),
      ],
    ),
  );
}

/// A clipped orbital drawing stays behind the text and out of the action area.
class _PanelOrbit extends CustomPainter {
  const _PanelOrbit(this.tint);
  final Color tint;
  @override
  void paint(Canvas canvas, Size size) {
    canvas.save();
    canvas.clipRect(Offset.zero & size);
    canvas.translate(size.width - 38, size.height * .46);
    canvas.rotate(-.45);
    final line = Paint()
      ..style = PaintingStyle.stroke
      ..strokeWidth = 1
      ..color = tint.withValues(alpha: .16);
    canvas.drawCircle(Offset.zero, 30, line);
    canvas.drawCircle(Offset.zero, 43, line);
    canvas.drawOval(
      Rect.fromCenter(center: Offset.zero, width: 174, height: 32),
      line,
    );
    canvas.drawOval(
      Rect.fromCenter(center: Offset.zero, width: 150, height: 23),
      line,
    );
    final dot = Paint()..color = tint.withValues(alpha: .36);
    canvas.drawCircle(const Offset(-54, -12.5), 3, dot);
    canvas.drawCircle(const Offset(0, 43), 2, dot);
    canvas.restore();
  }

  @override
  bool shouldRepaint(_PanelOrbit old) => tint != old.tint;
}

Widget _recordList(
  BuildContext c,
  String label,
  List<_Fields> rows,
  _OpenRow link,
) {
  final paper = _Paper(c);
  return SliverMainAxisGroup(
    slivers: [
      _block(paper.heading(label)),
      if (rows.isEmpty) _block(paper.tip('暂无记录')),
      SliverList.builder(
        itemCount: rows.length,
        itemBuilder: (c, i) {
          final r = rows[i];
          return paper.entry(
            _txt(r['title']),
            note: _str(r['note']),
            value: _str(r['value']),
            tap: link(r),
          );
        },
      ),
    ],
  );
}

Widget _pagination(
  BuildContext c,
  int page,
  int? pages,
  ValueChanged<int>? go, {
  bool hasMore = false,
}) {
  final canAdvance = pages == null ? hasMore && page < 9999 : page < pages;
  return Wrap(
    alignment: WrapAlignment.spaceBetween,
    crossAxisAlignment: WrapCrossAlignment.center,
    children: [
      _button(c, '上一页', page > 1 && go != null ? () => go(page - 1) : null),
      Text(pages == null ? '第 $page 页' : '$page / $pages', style: _small(c)),
      _button(c, '下一页', canAdvance && go != null ? () => go(page + 1) : null),
    ],
  );
}

typedef _RecordGroup = ({String label, List<Map<String, dynamic>> rows});

/// A single lazy list handles both headings and records.
class _ModuleRecordSection extends StatelessWidget {
  const _ModuleRecordSection({
    required this.tint,
    required this.glyph,
    required this.groups,
    required this.link,
  });

  final Color tint;
  final String glyph;
  final List<_RecordGroup> groups;
  final VoidCallback? Function(Map<String, dynamic>) link;

  @override
  Widget build(BuildContext context) {
    final palette = _palette(context);
    final starts = [0];
    for (final group in groups) {
      starts.add(starts.last + group.rows.length + 1);
    }
    return SliverPadding(
      padding: const EdgeInsets.symmetric(horizontal: 2),
      sliver: SliverList.builder(
        itemCount: starts.last,
        itemBuilder: (c, index) {
          var groupIndex = 0, end = groups.length;
          while (groupIndex + 1 < end) {
            final mid = (groupIndex + end) ~/ 2;
            if (starts[mid] <= index) {
              groupIndex = mid;
            } else {
              end = mid;
            }
          }
          final group = groups[groupIndex];
          final row = index - starts[groupIndex] - 1;
          if (row < 0) {
            return Padding(
              padding: const EdgeInsets.only(top: 18),
              child: _Arrival(_sectionHeading(c, group.label, tint), 2),
            );
          }
          final last = row == group.rows.length - 1;
          final record = group.rows[row];
          const corner = Radius.circular(16);
          return Padding(
            padding: EdgeInsets.only(bottom: last ? 3 : 0),
            child: DecoratedBox(
              decoration: BoxDecoration(
                color: palette.surface,
                border: Border.all(color: palette.line, width: .5),
                borderRadius: BorderRadius.vertical(
                  top: row == 0 ? corner : Radius.zero,
                  bottom: last ? corner : Radius.zero,
                ),
              ),
              child: _Arrival(
                _dataRow(
                  c,
                  _txt(record['title']),
                  _txt(record['note'], ''),
                  _txt(record['value'], ''),
                  glyph,
                  tint,
                  link(record),
                ),
                2,
              ),
            ),
          );
        },
      ),
    );
  }
}

List<Widget> _loading(BuildContext c) {
  final palette = _palette(c);
  final color = palette.ink.withValues(alpha: palette.dark ? .08 : .06);
  return [
    Container(
      padding: const EdgeInsets.all(16),
      decoration: _box(c, radius: 20),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Text('读取中…', style: _small(c, 13).copyWith(color: palette.ink)),
          CustomPaint(
            size: const Size.fromHeight(128),
            painter: _LoadingBars(color),
          ),
        ],
      ),
    ),
    const SizedBox(height: 16),
    Container(
      padding: const EdgeInsets.fromLTRB(14, 16, 14, 6),
      decoration: _box(c, radius: 18),
      child: CustomPaint(
        size: const Size.fromHeight(150),
        painter: _LoadingBars(color, rows: true),
      ),
    ),
  ];
}

/// Paint the static placeholders together. Text and route motion stay in the widget tree.
class _LoadingBars extends CustomPainter {
  const _LoadingBars(this.color, {this.rows = false});
  final Color color;
  final bool rows;

  @override
  void paint(Canvas canvas, Size size) {
    final paint = Paint()..color = color;
    void bar(double left, double top, double width, double height) {
      if (left >= size.width) return;
      final rect = Rect.fromLTWH(
        left,
        top,
        math.min(width, size.width - left),
        height,
      );
      canvas.drawRRect(
        RRect.fromRectAndRadius(rect, Radius.circular(height / 2.4)),
        paint,
      );
    }

    if (rows) {
      for (double y = 0; y < size.height; y += 50) {
        bar(0, y, 34, 34);
        bar(45, y + 1.5, 120, 13);
        bar(45, y + 21.5, 180, 11);
      }
    } else {
      bar(0, 14, 156, 26);
      bar(0, 50, 208, 12);
      bar(0, 80, size.width, 48);
    }
  }

  @override
  bool shouldRepaint(_LoadingBars old) =>
      color != old.color || rows != old.rows;
}

Widget _sectionHeading(BuildContext context, String label, [Color? tint]) {
  final p = _palette(context);
  return Padding(
    padding: const EdgeInsets.only(bottom: 9),
    child: Row(
      children: [
        Container(
          width: 3,
          height: 14,
          decoration: BoxDecoration(
            color: tint ?? p.neutral,
            borderRadius: BorderRadius.circular(2),
          ),
        ),
        const SizedBox(width: 8),
        Flexible(
          child: Text(
            label,
            style: TextStyle(
              fontWeight: FontWeight.w700,
              fontSize: 15.5,
              letterSpacing: .2,
              color: p.ink,
            ),
          ),
        ),
      ],
    ),
  );
}

Widget _section(
  BuildContext c,
  Color tint,
  String label,
  List<Widget> children, {
  bool raised = false,
}) {
  final p = _palette(c);
  return Padding(
    padding: raised
        ? const EdgeInsets.only(top: 20)
        : const EdgeInsets.fromLTRB(2, 18, 2, 3),
    child: Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        _sectionHeading(c, label, tint),
        Container(
          decoration: _box(c, radius: raised ? 18 : 16, shadow: raised),
          clipBehavior: Clip.antiAlias,
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              for (final (i, row) in children.indexed) ...[
                if (i > 0) Divider(height: 1, color: p.line),
                row,
              ],
            ],
          ),
        ),
      ],
    ),
  );
}

class _ScannerMotif extends StatefulWidget {
  const _ScannerMotif({
    required this.tint,
    required this.still,
    required this.onTap,
  });
  final Color tint;
  final bool still;
  final VoidCallback onTap;
  @override
  State<_ScannerMotif> createState() => _ScannerMotifState();
}

class _ScannerMotifState extends State<_ScannerMotif>
    with SingleTickerProviderStateMixin {
  late final sweep = AnimationController(
    vsync: this,
    duration: const Duration(milliseconds: 1700),
    value: .25,
  );
  @override
  void initState() {
    super.initState();
    if (!widget.still) sweep.repeat(reverse: true);
  }

  @override
  void didUpdateWidget(_ScannerMotif old) {
    super.didUpdateWidget(old);
    if (old.still != widget.still) {
      if (widget.still) {
        sweep.stop();
      } else {
        sweep.repeat(reverse: true);
      }
    }
  }

  @override
  void dispose() {
    sweep.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext c) => Semantics(
    label: '打开扫码相机',
    button: true,
    child: GestureDetector(
      onTap: widget.onTap,
      child: Container(
        height: 138,
        margin: const EdgeInsets.only(bottom: 10),
        decoration: _box(
          c,
          radius: 16,
          fill: Color.lerp(_palette(c).surface, widget.tint, .05),
        ),
        child: Center(
          child: SizedBox.square(
            dimension: 98,
            child: CustomPaint(painter: _ScanLines(widget.tint, sweep)),
          ),
        ),
      ),
    ),
  );
}

class _ScanLines extends CustomPainter {
  _ScanLines(this.tint, this.sweep) : super(repaint: sweep);
  final Color tint;
  final Animation<double> sweep;
  @override
  void paint(Canvas c, Size s) {
    final n = s.width,
        pen = Paint()
          ..style = PaintingStyle.stroke
          ..strokeCap = StrokeCap.round;
    for (var x = 1; x < 8; x++) {
      c.drawLine(
        Offset(n * x / 8, 8),
        Offset(n * x / 8, n - 8),
        pen
          ..color = tint.withValues(alpha: .09)
          ..strokeWidth = .65,
      );
      c.drawLine(Offset(8, n * x / 8), Offset(n - 8, n * x / 8), pen);
    }
    for (var i = 0; i < 4; i++) {
      c.save();
      c.translate(n / 2, n / 2);
      c.rotate(i * math.pi / 2);
      c.translate(-n / 2, -n / 2);
      c.drawPath(
        Path()
          ..moveTo(3, 22)
          ..lineTo(3, 3)
          ..lineTo(22, 3),
        pen
          ..color = tint
          ..strokeWidth = 2.1,
      );
      c.restore();
    }
    final y = 9 + (n - 18) * sweep.value;
    c.drawLine(
      Offset(8, y),
      Offset(n - 8, y),
      pen
        ..color = tint.withValues(alpha: .55)
        ..strokeWidth = 1.2,
    );
  }

  @override
  bool shouldRepaint(_ScanLines old) => old.tint != tint || old.sweep != sweep;
}
