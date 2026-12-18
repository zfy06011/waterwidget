// Fictional data, shaped like the v71 official module responses.
typedef DemoRow = Map<String, dynamic>;
DemoRow demoRow(
  String title, [
  String note = '',
  String value = '',
  String id = '',
]) => {'title': title, 'note': note, 'value': value, 'id': id};
const functionSnapshot = {
  'hasAppToken': true,
  'accountTitle': '林同学',
  'accountSubtitle': '校园账号 · 尾号 0612',
  'walletBalance': 16.8,
  'points': 126,
  'todayWater': '1.2 L',
  'devices': [
    {
      'id': 'd1',
      'name': '东区 3 号楼 · 一层饮水机',
      'note': '一层 · 01 号',
      'selected': true,
    },
    {'id': 'd2', 'name': '东区 3 号楼 · 三层饮水机', 'note': '三层 · 02 号'},
    {'id': 'd3', 'name': '图书馆 · 一楼饮水机', 'note': '一层 · 03 号'},
  ],
  'accounts': [
    {'id': 'demo', 'title': '林同学', 'subtitle': '尾号 0612', 'selected': true},
    {'id': 'other', 'title': '周同学', 'subtitle': '尾号 0319'},
  ],
  'bills': [
    {'title': '饮水机 01', 'time': '12-13 09:32', 'amount': '¥0.28'},
    {'title': '饮水机 02', 'time': '12-12 19:38', 'amount': '¥0.36'},
    {'title': '饮水机 01', 'time': '12-09 07:42', 'amount': '¥0.42'},
    {'title': '饮水机 03', 'time': '12-08 15:05', 'amount': '¥0.21'},
    {'title': '饮水机 01', 'time': '11-28 13:20', 'amount': '¥0.45'},
  ],
  'tasks': {
    'canRun': true,
    'summary': '今日已完成 2 项',
    'logs': ['每日签到 · +1 积分', '取水奖励 · +2 积分'],
  },
  'door': {
    'bound': true,
    'label': '东区 3 号楼　·　宿舍 302',
    'message': '已绑定　·　请靠近门锁',
    'receipts': [
      {'status': '已确认', 'elapsedMillis': 1300},
      {'status': '已确认', 'elapsedMillis': 1500},
      {'status': '未确认', 'elapsedMillis': 3200},
      {'status': '已确认', 'elapsedMillis': 1200},
    ],
  },
};

DemoRow demoFunction(
  String path, {
  String type = 'WASHER',
  String building = '',
  String item = '',
}) {
  DemoRow page(
    String value,
    List<DemoRow> rows, {
    String caption = '',
    DemoRow extra = const {},
  }) => {
    'loggedIn': true,
    'value': value,
    'rows': rows,
    'caption': caption,
    'pages': 1,
    ...extra,
  };
  switch (path) {
    case 'xiqueer/messages':
      return page('4 条通知', [
        demoRow(
          '数据结构上课地点调整',
          '12月16日（周三）第 3–4 节。原实验楼 C302 改至综合楼 B305。上课时间和任课教师不变。',
          '2026-12-13 09:40',
        ),
        demoRow('大学英语四级考前提醒', '请提前核对准考证、考试时间与考场。', '2026-12-13 08:25'),
        demoRow('物理实验 · 补课安排', '改到下周五下午，教室不变。', '2026-12-12 16:20'),
        demoRow('冬季作息时间说明', '晚间第一节课调整至 19:00 开始。', '2026-12-10 11:00'),
      ]);
    case 'xiqueer/schedule':
      return page('冬季作息', [
        for (final (i, range) in [
          '08:00–08:45',
          '08:50–09:35',
          '10:10–10:55',
          '11:00–11:45',
          '14:00–14:45',
          '14:50–15:35',
          '16:00–16:45',
          '16:50–17:35',
          '19:00–19:45',
          '19:50–20:35',
        ].indexed)
          demoRow('第 ${i + 1} 节', '', range),
      ], caption: '冬季作息');
    case 'xiqueer/calendar':
      return page('教学日历', [
        for (int mo = 11; mo <= 12; mo++)
          for (
            int day = 2 - DateTime.utc(2026, mo).weekday;
            day <= DateTime.utc(2026, mo + 1, 0).day;
            day += 7
          )
            demoRow(
              '2026年$mo月',
              [
                for (int k = day; k < day + 7; k++)
                  if (k > 0 && k <= DateTime.utc(2026, mo + 1, 0).day)
                    '$k'
                  else
                    '',
              ].join(' · '),
              '第 ${DateTime.utc(2026, mo, day).difference(DateTime.utc(2026, 9, 14)).inDays ~/ 7 + 1} 周',
            ),
      ]);
    case 'xiqueer/classrooms':
      return page('6 间教室', [
        for (final (i, room) in [
          'A203',
          'A305',
          'B204',
          'B306',
          'C205',
          'C302',
        ].indexed)
          demoRow(
            room,
            '东校区 · ${['一教', '二教', '实验楼'][i ~/ 2]}',
            i.isEven ? '60' : '120',
          ),
      ]);
    case 'xiqueer/level':
      return page('3 项成绩', [
        demoRow('大学英语四级', '2026 年 6 月', '528'),
        demoRow('计算机二级', '2026 年 3 月', '合格'),
        demoRow('大学英语四级', '2025 年 12 月', '418'),
      ]);
    case 'xiqueer/training':
      return page('21 学分', [
        for (final (i, t) in [
          '高等数学（一）',
          '线性代数',
          '数据结构',
          '大学物理',
          '算法设计',
          '计算机网络',
        ].indexed)
          demoRow(
            t,
            '第 ${[1, 2, 3, 3, 4, 4][i]} 学期',
            '${[5, 3, 4, 3, 3, 3][i]} 学分',
          ),
      ]);
    case 'xiqueer/account':
      return page(
        '林同学',
        [
          demoRow('学校', '', '星河大学'),
          demoRow('学院', '', '计算机学院'),
          demoRow('专业', '', '计算机科学与技术'),
          demoRow('班级', '', '计算机 2502'),
        ],
        extra: {'autoRenew': true},
      );
    case 'xiqueer/sync':
      return page('今天 08:20', [
        demoRow('课表'),
        demoRow('考试'),
        demoRow('成绩'),
      ], caption: '最近更新');
    case 'weilai/buildings':
      return page('选择楼栋', [
        demoRow('东区 3 号楼', '', '', '3'),
        demoRow('东区 5 号楼', '', '', '5'),
      ]);
    case 'weilai/devices':
      final title =
          const {
            'WASHER': '洗衣机',
            'DRYER': '烘干机',
            'SHOE_WASHER': '洗鞋机',
            'HAIR_DRYER': '吹风机',
            'WATER_DISPENSER': '饮水机',
          }[type] ??
          '设备';
      final block = '东区 ${building.isEmpty ? '3' : building} 号楼';
      return page('4 台设备', [
        for (var i = 0; i < 4; i++)
          {
            ...demoRow(
              '$block · ${i ~/ 2 + 1}层 · ${i.isEven ? '东' : '西'}区$title房',
              '$block · ${i ~/ 2 + 1}层 · ${i.isEven ? '东' : '西'}区$title房',
              i == 1 ? '使用中' : '可使用',
              ['0301', 'WL01468', 'WLX10015', '000427'][i],
            ),
            'buildingName': block,
            'floorName': '${i ~/ 2 + 1}层',
          },
      ]);
    case 'weilai/favorites':
    case 'weilai/scan':
      return page('2 台设备', [
        demoRow('0301', '东区 3 号楼 · 一层', '洗衣机', '0301'),
        demoRow('0502', '东区 5 号楼 · 一层', '烘干机', '0502'),
      ]);
    case 'weilai/wallet':
      return page('28.50', [
        demoRow('标准洗', '2026-12-12 20:35', '-4.00'),
        demoRow('余额充值', '2026-12-10 10:00', '+20.00'),
        demoRow('快速洗', '2026-12-09 15:05', '-3.00'),
        demoRow('标准烘干', '2026-12-07 17:50', '-2.00'),
        demoRow('快速洗', '2026-11-28 13:20', '-3.00'),
      ]);
    case 'weilai/orders':
    case 'weilai/control':
      return page('设备订单', [
        demoRow('洗衣机 02', '标准洗 · 进行中 · 20261213001', '4.00', '20261213001'),
        if (path.endsWith('/orders')) ...[
          demoRow('洗衣机 01', '快速洗 · 已完成 · 20261209001', '3.00', '20261209001'),
          demoRow('烘干机 01', '标准烘干 · 已完成 · 20261207001', '2.00', '20261207001'),
        ],
      ]);
    case 'weilai/stats':
      return page('9.00', [
        demoRow('洗衣机', '', '7.00'),
        demoRow('烘干机', '', '2.00'),
      ], caption: '本页订单合计');
    case 'weilai/recharge':
      return page(
        '选择充值金额',
        [
          for (final n in [10, 20, 30, 50])
            demoRow('充值 $n 元', '', '', 'plan$n'),
        ],
        extra: {'rechargeEnabled': true},
      );
    case 'weilai/messages':
      return page('3 条消息', [
        demoRow('设备使用通知', '洗衣机 02 的订单正在进行中。', '2026-12-13 14:30'),
        demoRow('订单已完成', '标准洗订单已结束。', '2026-12-12 20:35'),
        demoRow('到账提醒', '校园钱包充值 20 元已到账。', '2026-12-10 10:00'),
      ]);
    case 'weilai/account':
      return page('林同学', [
        demoRow('学校', '', '星河大学'),
        demoRow('校园绑定', '', '已绑定'),
      ]);
    case 'weilai/support':
      return page('客服帮助', [
        demoRow('扫码后找不到设备', '可尝试手动输入设备编号。'),
        demoRow('设备没有启动', '先查看当前使用中的订单，请勿重复下单。'),
        demoRow('如何查消费记录', '在校园钱包中查看消费流水。'),
        demoRow('订单金额有疑问', '保留订单编号，联系校内服务人员。'),
      ]);
    case 'daomeng/events':
      return item.isEmpty
          ? page('4 项活动', [
              for (final (i, t) in [
                '校园观星夜',
                '旧书漂流计划',
                '冬日胶片工作坊',
                '开放实验室',
              ].indexed)
                demoRow(
                  t,
                  '2026-12-${[16, 17, 19, 21][i]} ${['19:00', '14:00', '15:00', '10:10'][i]}:00 起',
                  '',
                  'activity$i',
                ),
            ])
          : page('校园观星夜', [
              demoRow('活动时间', '', '2026-12-16 19:00:00 起'),
              demoRow('活动说明', '天文台 · 屋顶平台'),
            ]);
    case 'daomeng/my':
      return page('2 项活动', [
        demoRow('校园观星夜', '2026-12-16 19:00:00', '已报名', 'night'),
        demoRow('开放实验室', '2026-12-21 10:10:00', '已报名', 'lab'),
      ]);
    case 'daomeng/messages':
      return page('3 条通知', [
        demoRow('活动报名结果', '开放实验室报名成功，请按时参加。', '2026-12-13 12:00'),
        demoRow('学分已到账', '志愿服务学分已更新。', '2026-12-12 15:05'),
        demoRow('活动提醒', '请留意活动地点和时间。', '2026-12-10 10:10'),
      ]);
    case 'daomeng/credits':
      return page('3.5', [
        demoRow('学分', '', '3.5'),
        demoRow('学时', '', '12'),
        demoRow('参与次数', '', '3'),
      ]);
    case 'daomeng/profile':
      return page('个人信息', [
        demoRow('姓名', '', '林同学'),
        demoRow('学校', '', '星河大学'),
        demoRow('学院', '', '计算机学院'),
        demoRow('专业', '', '计算机科学与技术'),
      ]);
    case 'daomeng/account':
      return page('已登录', [
        demoRow('账号核验', '', '已核验'),
        demoRow('网页会话', '', '已授权'),
      ]);
    default:
      throw StateError('Unknown fixture $path');
  }
}
