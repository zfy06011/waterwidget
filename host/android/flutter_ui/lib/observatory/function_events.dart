part of 'observatory.dart';

extension _Events on _FunctionsState {
  List<Widget> account() {
    final academic = s.p.id == 'xiqueer',
        profile = path == 'daomeng/profile',
        dream = path == 'daomeng/account';
    final renew = data['autoRenew'] == true;
    final sensitive = academic || profile;
    final mask = sensitive && private;
    final title = profile
        ? _txt(
            rows.where((r) => r['title'] == '姓名').firstOrNull?['value'],
            '个人信息',
          )
        : _txt(value, '已登录');
    return [
      _block(
        p.summary(
          '${s.p.name}　·　已登录',
          mask ? '••••' : title,
          mask ? '' : caption,
          onTap: dream ? () => go('daomeng/profile') : null,
          linkText: dream ? '查看个人资料' : null,
        ),
      ),
      _block(
        p.heading(
          dream
              ? '会话核验'
              : sensitive
              ? '学籍资料'
              : '账号资料',
          sensitive
              ? p.link(
                  private ? '显示' : '隐藏',
                  () => update(() => private = !private),
                  after: private
                      ? Icons.visibility_outlined
                      : Icons.visibility_off_outlined,
                )
              : null,
        ),
      ),
      records(
        rows,
        build: (r) {
          final hide =
              mask && RegExp('姓名|班级|学号|名称|手机|账号').hasMatch(_str(r['title']));
          return p.entry(
            _txt(r['title']),
            note: hide ? '' : _str(r['note']),
            value: hide ? '••••' : _str(r['value']),
            tap: link(hide ? {'title': r['title'], 'value': '••••'} : r),
          );
        },
      ),
      _block(p.heading(profile ? '账号与服务' : '账号与授权')),
      if (academic)
        _block(
          p.entry(
            '自动续期',
            note: '登录过期时尝试续期',
            glyph: Icons.refresh,
            end: Semantics(toggled: renew, child: p.slide(renew)),
            tap: s.working
                ? null
                : () => s.accountOp('renew', {'enabled': (!renew).toString()}),
          ),
        ),
      if (dream) ...[
        _block(
          p.entry(
            '授权我的活动',
            note: '使用当前账号在本机读取报名、签到和关注记录',
            glyph: Icons.fact_check_outlined,
            tap: s.working
                ? null
                : () => s.accountOp('authorizeActivities', {
                    'activityConsent': 'yes',
                  }),
          ),
        ),
        _block(
          p.entry(
            '核验账号',
            note: '检查当前登录状态',
            glyph: Icons.verified_user_outlined,
            tap: s.working ? null : () => s.accountOp('verifyAccount'),
          ),
        ),
        _block(
          p.entry(
            '核验网页会话',
            note: '获取登录二维码，由本人扫码授权',
            glyph: Icons.qr_code,
            tap: () => h.go(path, flow: 'qr'),
          ),
        ),
        if (data['canRestoreWeb'] == true)
          _block(
            p.entry(
              '恢复旧版网页会话',
              glyph: Icons.restore,
              tap: s.working ? null : () => s.accountOp('restoreWeb'),
            ),
          ),
      ],
      if (profile) ...[
        _block(
          p.entry(
            '账号核验',
            glyph: Icons.verified_user_outlined,
            tap: () => go('daomeng/account'),
          ),
        ),
        _block(
          p.entry(
            '学分查询',
            glyph: Icons.school_outlined,
            tap: () => go('daomeng/credits'),
          ),
        ),
      ] else
        _block(
          p.entry(
            '退出登录',
            note: '仅退出当前服务',
            glyph: Icons.logout,
            tap: s.working ? null : s.logout,
          ),
        ),
    ];
  }

  List<Widget> activities(bool mine) {
    final cats = rows
        .map((r) => _str(r['category']))
        .where((v) => v.isNotEmpty)
        .toSet()
        .toList();
    final filters = ['全部', ...cats];
    final selected = tab < filters.length ? tab : 0;
    final visible = mine || selected == 0
        ? rows
        : rows.where((r) => r['category'] == filters[selected]).toList();
    final dates = visible.map((r) => _civilDate(_str(r['note']))).toList();
    return [
      if (mine) ...[
        _block(
          p.summary(
            '我的活动',
            _txt(value, '我的活动'),
            _str(data['section']),
            linkText: '浏览公开活动',
            onTap: () => go('daomeng/events'),
          ),
        ),
        _block(
          p.tabs(
            ['报名', '签到', '关注'],
            math.max(0, ['join', 'checkin', 'follow'].indexOf(s.filter)),
            (n) => s.changeFilter(['join', 'checkin', 'follow'][n]),
          ),
        ),
        _block(p.link('账号与授权', () => go('daomeng/account'))),
      ] else ...[
        if (cats.isNotEmpty) _block(p.tabs(filters, selected, choose)),
        _block(
          p.link('本校可报名活动', () => h.go(path, flow: 'campusList'), color: p.ink),
        ),
      ],
      if (visible.isEmpty) _block(p.tip('暂无活动')),
      SliverList.builder(
        itemCount: visible.length,
        itemBuilder: (c, i) {
          final r = visible[i],
              date = dates[i],
              prev = i == 0 ? null : dates[i - 1];
          final raw = _str(r['note']);
          final time = date == null
              ? raw
              : raw
                    .replaceFirst(
                      RegExp(r'^\d{4}[-./年]\d{1,2}[-./月]\d{1,2}日?[ T]*'),
                      '',
                    )
                    .replaceAllMapped(
                      RegExp(r'(\d\d:\d\d):00\b'),
                      (m) => m[1]!,
                    );
          final cat = _join([r['category'], r['value']]);
          return Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              if (date != null &&
                  (prev?.year != date.year || prev?.month != date.month))
                p.heading('${date.month} 月', p.label('${date.year} 年')),
              p.press(
                Container(
                  decoration: p.rule,
                  padding: const EdgeInsets.only(top: 18, bottom: 22),
                  child: Row(
                    children: [
                      if (date != null) ...[
                        Column(
                          children: [
                            Text(
                              '${date.day}',
                              style: p.style(28, weight: 5, spacing: -1.2),
                            ),
                            p.label('周${_weekdays[date.weekday - 1]}'),
                          ],
                        ),
                        SizedBox(width: p.small ? 14 : 26),
                      ],
                      Expanded(
                        child: Column(
                          crossAxisAlignment: CrossAxisAlignment.start,
                          children: [
                            if (cat.isNotEmpty) p.label(cat, size: 12),
                            Text(
                              _txt(r['title']),
                              style: p.style(17, weight: 6),
                            ),
                            if (time.isNotEmpty || _str(r['place']).isNotEmpty)
                              _space(
                                p.label(_join([time, r['place']], '　')),
                                6,
                              ),
                          ],
                        ),
                      ),
                      Icon(Icons.chevron_right, size: 17, color: p.low),
                    ],
                  ),
                ),
                link(r),
              ),
            ],
          );
        },
      ),
    ];
  }

  List<Widget> eventPages() {
    switch (path) {
      case 'daomeng/events':
        if (s.widget.address.item.isNotEmpty) {
          return [
            _block(p.heading('活动安排')),
            if (caption.isNotEmpty) _block(p.tip(caption)),
            records(rows),
          ];
        }
        return activities(false);
      case 'daomeng/my':
        return activities(true);
      case 'daomeng/messages':
        return notices();
      case 'daomeng/credits':
        return [
          _block(
            p.summary(
              '第二课堂　·　已获学分',
              double.tryParse(value) != null ? '$value 学分' : _txt(value),
              caption,
              number: true,
              linkText: '查看参加记录',
              onTap: () => go('daomeng/my'),
            ),
          ),
          _block(p.heading('学分明细')),
          records(rows, glyph: Icons.school_outlined),
        ];
      default:
        return account();
    }
  }
}
