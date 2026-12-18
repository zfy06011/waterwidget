// Synthetic school responses mirroring the approved designs. No account data.
const demoTerms = {
  '26a': '2026 年 秋季学期',
  '26s': '2026 年 春季学期',
  '25a': '2025 年 秋季学期',
};

Map<String, dynamic> demoGrades(String selection) {
  final key = selection.isEmpty ? '26a' : selection;
  final (gpa, mean, earned, rows) = switch (key) {
    '26a' => (
      '3.74',
      '88.81',
      '16.00',
      [
        ('数据结构', 4, '95', 4.0),
        ('线性代数', 3, '89', 3.7),
        ('大学英语（三）', 2, '91', 4.0),
        ('大学物理（二）', 3, '82', 3.3),
        ('离散数学', 3, '86', 3.7),
        ('物理实验', 1, '88', 3.7),
        ('艺术鉴赏', 2, '优秀', null),
      ],
    ),
    '26s' => (
      '3.56',
      '85.44',
      '18.00',
      [
        ('高等数学（二）', 5, '83', 3.3),
        ('程序设计基础', 4, '92', 4.0),
        ('大学英语（二）', 2, '88', 3.7),
        ('大学物理（一）', 3, '78', 3.0),
        ('计算机组成原理', 3, '85', 3.7),
        ('体育（二）', 1, '90', 4.0),
        ('劳动实践', 1, '通过', null),
      ],
    ),
    _ => (
      '3.53',
      '84.75',
      '16.00',
      [
        ('高等数学（一）', 5, '87', 3.7),
        ('计算机导论', 3, '90', 4.0),
        ('大学英语（一）', 2, '81', 3.3),
        ('中国近现代史纲要', 3, '84', 3.3),
        ('工程制图', 2, '76', 3.0),
        ('体育（一）', 1, '85', null),
        ('大学生心理健康', 1, '合格', null),
      ],
    ),
  };
  return {
    'loggedIn': true,
    'selected': key,
    'caption': demoTerms[key],
    'section': '成绩明细',
    'value': '7 门课程',
    'options': [
      for (final term in demoTerms.entries)
        {'id': term.key, 'title': term.value},
    ],
    'metrics': [
      {'title': '累计学分', 'value': earned},
      {'title': '平均成绩', 'value': mean},
      {'title': '平均绩点', 'value': gpa},
    ],
    'rows': [
      for (final (name, credit, score, point) in rows)
        {
          'title': name,
          'note': ['$credit.0 学分', if (point != null) '绩点 $point'].join(' · '),
          'value': score,
        },
    ],
  };
}
