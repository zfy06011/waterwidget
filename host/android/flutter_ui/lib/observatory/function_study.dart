part of 'observatory.dart';

DateTime? _civilDate(String source) {
  final match = RegExp(r'^(\d{4})[-./年](\d{1,2})[-./月](\d{1,2})(?:\D|$)')
      .firstMatch(source);
  if (match == null) return null;
  final month = int.parse(match[2]!), day = int.parse(match[3]!);
  final date = DateTime.utc(int.parse(match[1]!), month, day);
  return date.month == month && date.day == day ? date : null;
}

extension _StudyFunctions on _FunctionsState {
  _NoticeMarks get marks =>
      h.serviceNotices.putIfAbsent(path, _NoticeMarks.new);
  void markRead() => update(() => marks.read.addAll(rows.map(marks.key)));
  String noticeDay(_Fields r) {
    final stamp = _str(r['value']);
    final d = _civilDate(stamp);
    final clock = now();
    if (d == null) return stamp.split(' ').first;
    final days = DateTime.utc(
      clock.year,
      clock.month,
      clock.day,
    ).difference(d).inDays;
    return switch (days) {
      0 => '今天',
      1 => '昨天',
      _ => d.year == clock.year ? dateLabel(d) : '${d.year}年${dateLabel(d)}',
    };
  }

  Widget? transfer(String body) {
    // Only show a move with explicit old and new classroom markers.
    final m = RegExp(
      r'(?:原|由|从)\s*([\u4e00-\u9fa5]{1,8}楼)\s*([A-Za-z]?-?\d{2,5})\s*(?:更改|调整|改|变更)(?:到|为|至)\s*([\u4e00-\u9fa5]{1,8}楼)\s*([A-Za-z]?-?\d{2,5})',
    ).firstMatch(body);
    if (m == null) return null;
    Widget side(int n, Color color) => Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      mainAxisSize: MainAxisSize.min,
      children: [
        p.label(m[n]!, color: color),
        Text(
          m[n + 1]!,
          style: p
              .style(23, color: color, weight: 6, spacing: -.6)
              .copyWith(decoration: n == 1 ? TextDecoration.lineThrough : null),
        ),
      ],
    );
    return Semantics(
      label: '从${m[1]} ${m[2]} 调至 ${m[3]} ${m[4]}',
      child: Container(
        margin: const EdgeInsets.only(top: 14),
        decoration: p.fill(radius: 13),
        padding: const EdgeInsets.symmetric(vertical: 15, horizontal: 16),
        child: Row(
          children: [
            Flexible(flex: 3, child: side(1, p.low)),
            const SizedBox(width: 10),
            Expanded(
              flex: 2,
              child: Row(
                children: [
                  Expanded(child: Divider(color: p.low)),
                  Icon(Icons.arrow_forward, size: 16, color: p.low),
                ],
              ),
            ),
            const SizedBox(width: 10),
            Flexible(flex: 3, child: side(3, p.good)),
          ],
        ),
      ),
    );
  }

  List<Widget> notices() {
    final academic = path == 'xiqueer/messages';
    final visible = rows.where((r) {
      final body = _join([r['title'], r['note']]);
      if (!academic) return true;
      return switch (tab) {
        1 => RegExp('调课|停课|补课|换教室|上课地点|教室调整').hasMatch(body),
        2 => RegExp('考试|考前|准考证|四级|六级|补考').hasMatch(body),
        3 => marks.saved.contains(marks.key(r)),
        _ => true,
      };
    }).toList();
    return [
      if (academic)
        _block(p.tabs(['全部', '调课', '考试', '收藏'], tab, choose))
      else
        _block(
          p.heading(
            '近期消息',
            s.p.id == 'weilai'
                ? p.link('我的订单', () => go('weilai/orders'))
                : p.link('我的活动', () => go('daomeng/my')),
          ),
        ),
      if (visible.isEmpty) _block(p.tip(tab == 3 ? '还没有收藏的通知' : '暂无消息')),
      SliverList.builder(
        itemCount: visible.length,
        itemBuilder: (c, i) {
          final r = visible[i],
              id = marks.key(r),
              day = noticeDay(r),
              body = _str(r['note']);
          final clock =
              RegExp(r'\d{1,2}:\d\d').firstMatch(_str(r['value']))?[0] ?? '';
          final move = academic ? transfer(body) : null;
          final beforeMove = move == null
              ? ''
              : body.split(RegExp('(?:原|由|从)[^。]{1,9}楼')).first.trim();
          return Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              if (day.isNotEmpty &&
                  (i == 0 || noticeDay(visible[i - 1]) != day))
                _space(p.label(day), 22),
              p.press(
                Container(
                  decoration: p.rule,
                  padding: const EdgeInsets.symmetric(vertical: 17),
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.stretch,
                    children: [
                      Row(
                        children: [
                          if (academic && !marks.read.contains(id)) ...[
                            Container(
                              width: 6,
                              height: 6,
                              decoration: BoxDecoration(
                                color: p.good,
                                shape: BoxShape.circle,
                              ),
                            ),
                            const SizedBox(width: 7),
                          ],
                          Expanded(
                            child: Text(
                              _txt(r['title']),
                              style: p.style(
                                p.small ? 15 : 16,
                                weight: 6,
                                spacing: -.2,
                              ),
                            ),
                          ),
                          if (marks.saved.contains(id))
                            Icon(
                              Icons.bookmark_added_outlined,
                              size: 16,
                              color: p.good,
                            ),
                          if (clock.isNotEmpty && day != clock) ...[
                            const SizedBox(width: 6),
                            p.label(clock, size: 12),
                          ],
                        ],
                      ),
                      if (body.isNotEmpty)
                        _space(
                          Text(
                            beforeMove.isEmpty ? body : beforeMove,
                            maxLines: 3,
                            overflow: TextOverflow.ellipsis,
                            style: p
                                .style(13, color: p.low)
                                .copyWith(height: 1.65),
                          ),
                          7,
                        ),
                      ?move,
                    ],
                  ),
                ),
                () {
                  update(() => marks.read.add(id));
                  link(r)?.call();
                },
                radius: 2,
              ),
            ],
          );
        },
      ),
    ];
  }

  List<Widget> schoolCalendar() {
    final months = <DateTime, Map<int, String>>{};
    final extra = <_Fields>[];
    for (final r in rows) {
      final m = RegExp(r'^(\d{4})\s*[-年./]\s*(\d{1,2})月?$')
          .firstMatch(_str(r['title']));
      if (m == null || int.parse(m[2]!) > 12 || int.parse(m[2]!) < 1) {
        extra.add(r);
        continue;
      }
      final mon = DateTime.utc(int.parse(m[1]!), int.parse(m[2]!));
      final days = _str(r['note'])
          .split('·')
          .map((d) => int.tryParse(d.trim()))
          .whereType<int>()
          .where(
            (d) => d > 0 && d <= DateTime.utc(mon.year, mon.month + 1, 0).day,
          );
      if (days.isEmpty) {
        extra.add(r);
        continue;
      }
      for (final d in days) {
        (months[mon] ??= {})[d] = _str(r['value']);
      }
    }
    if (months.isEmpty) return [records(rows)];
    final t = now(), today = DateTime.utc(t.year, t.month, t.day);
    final keys = months.keys.toList()..sort();
    final current = DateTime.utc(today.year, today.month);
    final wanted = selectedDate ?? today;
    final wantedMonth = DateTime.utc(wanted.year, wanted.month);
    final mon = months.containsKey(wantedMonth) ? wantedMonth : keys.first;
    final selected = wantedMonth == mon ? wanted : mon;
    final dates = months[mon]!;
    final start = mon.weekday - 1,
        count = DateTime.utc(mon.year, mon.month + 1, 0).day;
    final index = keys.indexOf(mon);
    final scale = MediaQuery.textScalerOf(context).scale(14);
    return [
      _block(
        p.summary(
          '教学日历',
          _txt(dates[selected.day], '教学周待确认'),
          '${dateLabel(selected)}　周${_weekdays[selected.weekday - 1]}',
          linkText: months.containsKey(current) ? '回到今天' : null,
          onTap: months.containsKey(current)
              ? () => update(() => selectedDate = today)
              : null,
        ),
      ),
      _block(
        p.heading(
          p.large
              ? '${mon.year}年${mon.month}月'
              : '${mon.year} 年 ${mon.month} 月',
          Row(
            mainAxisSize: MainAxisSize.min,
            children: [
              p.icon(
                Icons.chevron_left,
                '上个月',
                index > 0
                    ? () => update(() => selectedDate = keys[index - 1])
                    : null,
              ),
              p.icon(
                Icons.chevron_right,
                '下个月',
                index + 1 < keys.length
                    ? () => update(() => selectedDate = keys[index + 1])
                    : null,
              ),
            ],
          ),
        ),
      ),
      _block(
        Row(
          children: [
            for (final x in '周一二三四五六日'.split(''))
              Expanded(child: Center(child: p.label(x, size: 12))),
          ],
        ),
      ),
      for (int first = 1 - start; first <= count; first += 7)
        _block(
          Builder(
            builder: (c) {
              final week = [
                for (int k = first; k < first + 7; k++)
                  if (dates[k] != null) dates[k]!,
              ].firstOrNull;
              return Row(
                children: [
                  Expanded(
                    child: Center(
                      child: FittedBox(
                        fit: BoxFit.scaleDown,
                        child: p.label(
                          RegExp(r'\d+').firstMatch(week ?? '')?[0] ?? '–',
                          size: 12,
                        ),
                      ),
                    ),
                  ),
                  for (int k = first; k < first + 7; k++)
                    Expanded(
                      child: k < 1 || k > count
                          ? const SizedBox.shrink()
                          : p.press(
                              Container(
                                height: math.max(43.0, scale * 1.9),
                                alignment: Alignment.center,
                                margin: const EdgeInsets.symmetric(vertical: 3),
                                decoration: BoxDecoration(
                                  shape: BoxShape.circle,
                                  color: selected.day == k ? p.ink : null,
                                  border:
                                      today ==
                                          DateTime.utc(mon.year, mon.month, k)
                                      ? Border.all(color: p.ink)
                                      : null,
                                ),
                                child: FittedBox(
                                  fit: BoxFit.scaleDown,
                                  child: p.label(
                                    '$k',
                                    size: 14,
                                    color: k == selected.day
                                        ? p.bg
                                        : dates.containsKey(k)
                                        ? p.ink
                                        : p.low,
                                    weight: 5,
                                  ),
                                ),
                              ),
                              () => update(
                                () => selectedDate = DateTime.utc(
                                  mon.year,
                                  mon.month,
                                  k,
                                ),
                              ),
                              semantics: '${mon.month}月$k日',
                            ),
                    ),
                ],
              );
            },
          ),
        ),
      _block(p.heading('教学安排')),
      _block(
        p.entry(
          '作息时间',
          note: '按教学节次查看上下课时间',
          glyph: Icons.access_time,
          tap: () => go('xiqueer/schedule'),
        ),
      ),
      _block(
        p.entry(
          '空闲教室',
          note: '查看教务发布的空闲教室',
          glyph: Icons.business,
          tap: () => go('xiqueer/classrooms'),
        ),
      ),
      if (extra.isNotEmpty) records(extra),
    ];
  }

  List<Widget> schedule() {
    final clock = now(), minute = clock.hour * 60 + clock.minute;
    final ranges = {for (final r in rows) r: parseCourseTime(r['value'])};
    final sorted = rows.where((r) => ranges[r] != null).toList()
      ..sort((a, b) => ranges[a]!.from.compareTo(ranges[b]!.from));
    if (sorted.isEmpty) return [records(rows)];
    final active = sorted
        .where((r) => ranges[r]!.from <= minute && ranges[r]!.to > minute)
        .firstOrNull;
    final next = sorted.where((r) => ranges[r]!.from > minute).firstOrNull;
    int group(_Fields r) => switch (ranges[r]?.from) {
      null => 3,
      < 720 => 0,
      < 1080 => 1,
      _ => 2,
    };
    final focus = active ?? next;
    final visible =
        scheduleGroup == null ||
            scheduleGroup == 3 && sorted.length == rows.length
        ? (focus == null ? 0 : group(focus))
        : scheduleGroup!;
    final period = visible == 3
        ? rows.where((r) => ranges[r] == null).toList()
        : sorted.where((r) => group(r) == visible).toList();
    return [
      _block(
        p.summary(
          '${_txt(caption, '作息时间')}　·　${clockText(minute)}',
          active != null
              ? '距下课 ${ranges[active]!.to - minute} 分钟'
              : next != null
              ? '距上课 ${ranges[next]!.from - minute} 分钟'
              : '今日节次已结束',
          focus == null ? '' : _join([focus['title'], focus['value']]),
          linkText: focus == null ? null : '定位到${_txt(focus['title'])}',
          onTap: focus == null
              ? null
              : () => update(() => scheduleGroup = null),
        ),
      ),
      _block(
        p.tabs(
          ['上午', '下午', '晚上', if (sorted.length != rows.length) '其他'],
          visible,
          (n) => update(() => scheduleGroup = n),
        ),
      ),
      _block(p.heading('节次时间', p.label('${period.length} 节课'))),
      records(
        period,
        build: (r) {
          final range = ranges[r];
          if (range == null) {
            return p.entry(
              _txt(r['title']),
              note: _str(r['note']),
              value: _str(r['value']),
              tap: link(r),
            );
          }
          final i = sorted.indexOf(r);
          final gap = i + 1 < sorted.length
              ? ranges[sorted[i + 1]]!.from - range.to
              : 0;
          return p.entry(
            _txt(r['title']),
            note: _join(['${range.to - range.from} 分钟', r['note']]),
            value: r == active
                ? '当前节次'
                : r == next
                ? '下一节'
                : gap > 0
                ? '课间 $gap 分'
                : '',
            tone: r == focus ? p.good : p.low,
            leading: Column(
              children: [
                p.label(
                  clockText(range.from),
                  size: 17,
                  color: p.ink,
                  weight: 5,
                ),
                p.label(clockText(range.to), size: 12),
              ],
            ),
            tap: link(r),
          );
        },
      ),
    ];
  }

  List<Widget> rooms() {
    String site(_Fields r) => _str(r['note']).split(' · ').last;
    final sites = rows.map(site).where((t) => t.isNotEmpty).toSet().toList();
    final selected = sites.contains(building) ? building : null;
    final list = rows
        .where((r) => selected == null || site(r) == selected)
        .toList();
    final filters = ['全部', ...sites];
    return [
      if (sites.length > 3)
        _block(
          p.link(selected ?? '全部楼栋', () async {
            final result = await pick('选择楼栋', filters, selected ?? '全部');
            if (mounted && result != null) {
              update(() => building = result == '全部' ? null : result);
            }
          }, after: Icons.expand_more),
        )
      else if (sites.isNotEmpty)
        _block(
          p.tabs(
            filters,
            selected == null ? 0 : filters.indexOf(selected),
            (i) => update(() => building = i == 0 ? null : filters[i]),
          ),
        ),
      _block(p.heading('可选教室', p.label('${list.length} 间'))),
      if (list.isEmpty) _block(p.tip('暂无空闲教室')),
      _pairs(list.length, (i) {
        final r = list[i], capacity = _str(r['value']);
        return Container(
          decoration: p.fill(radius: 12),
          child: p.press(
            Padding(
              padding: const EdgeInsets.all(15),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: [
                  Row(
                    children: [
                      Expanded(
                        child: Text(
                          _txt(r['title']),
                          style: p.style(21, weight: 5, spacing: -.5),
                        ),
                      ),
                      Icon(Icons.chevron_right, color: p.low, size: 17),
                    ],
                  ),
                  if (_str(r['note']).isNotEmpty)
                    _space(p.label(_str(r['note'])), 6),
                  if (capacity.isNotEmpty)
                    _space(
                      p.label(
                        int.tryParse(capacity) != null
                            ? '可容纳 $capacity 人'
                            : capacity,
                        color: p.good,
                      ),
                      6,
                    ),
                ],
              ),
            ),
            link(r),
          ),
        );
      }, single: p.large),
    ];
  }

  List<Widget> studyPages() {
    switch (path) {
      case 'xiqueer/messages':
        return notices();
      case 'xiqueer/calendar':
        return schoolCalendar();
      case 'xiqueer/schedule':
        return schedule();
      case 'xiqueer/classrooms':
        return rooms();
      case 'xiqueer/level':
        final r = rows.firstOrNull;
        return [
          if (r != null)
            _block(
              p.summary(
                _str(r['note']),
                private ? '•••' : _txt(r['value']),
                _txt(r['title']),
                number: true,
                linkText: private ? '显示成绩' : '隐藏成绩',
                onTap: () => update(() => private = !private),
              ),
            ),
          _block(p.heading('考试记录', p.label('共 ${rows.length} 项'))),
          records(
            rows,
            build: (r) => p.entry(
              _txt(r['title']),
              note: _str(r['note']),
              value: private ? '•••' : _txt(r['value']),
              glyph: Icons.workspace_premium_outlined,
              tap: link(private ? {...r, 'value': '•••'} : r),
            ),
          ),
        ];
      case 'xiqueer/training':
        final names = rows
            .map((r) => _str(r['note']))
            .where((n) => n.isNotEmpty)
            .toSet()
            .toList();
        final terms = ['全部', ...names];
        final selected = names.contains(semester) ? semester : null;
        final list = rows
            .where((r) => selected == null || r['note'] == selected)
            .toList();
        final credits = list
            .map(
              (r) =>
                  double.tryParse(_str(r['value']).replaceAll('学分', '').trim()),
            )
            .whereType<double>()
            .where((v) => v.isFinite && v >= 0);
        final sum = credits
            .fold<double>(0, (a, b) => a + b)
            .toStringAsFixed(2)
            .replaceFirst(RegExp(r'\.?0+$'), '');
        return [
          _block(
            p.summary(
              _txt(selected, '培养方案'),
              '${list.length} 门课程',
              list.isNotEmpty && credits.length == list.length
                  ? '$sum 计划学分'
                  : '',
            ),
          ),
          if (names.length > 3)
            _block(
              p.link('选择学期', () async {
                final result = await pick('选择学期', terms, selected ?? '全部');
                if (mounted && result != null) {
                  update(() => semester = result == '全部' ? null : result);
                }
              }, after: Icons.expand_more),
            )
          else if (names.isNotEmpty)
            _block(
              p.tabs(
                terms,
                selected == null ? 0 : terms.indexOf(selected),
                (i) => update(() => semester = i == 0 ? null : terms[i]),
              ),
            ),
          records(list, glyph: Icons.menu_book_outlined),
        ];
      case 'xiqueer/sync':
        return [
          _block(p.summary(_txt(caption, '最近更新'), _txt(value), '教务数据　·　当前账号')),
          _block(p.heading('同步范围', p.label('${rows.length} 项'))),
          records(rows, glyph: Icons.sync_outlined),
          _block(
            _space(
              p.button(
                '同步教务数据',
                () => h.go(path, flow: 'sync'),
                glyph: Icons.refresh,
              ),
            ),
          ),
          _block(p.tip('同步只更新课表、考试和成绩。')),
          _block(
            p.entry(
              '账号管理',
              glyph: Icons.person_outline,
              tap: () => go('xiqueer/account'),
            ),
          ),
        ];
      default:
        return account();
    }
  }
}
