// Fictional exam rows in the same wire format as AcademicModule.read.
DateTime examPreviewClock() => DateTime(2026, 12, 13, 18, 30);

Map<String, dynamic> demoExams() => {
  'loggedIn': true,
  'value': '8 项考试',
  'section': '考试安排',
  'rows': [
    for (final (title, note) in [
      ('数据结构', '2026-12-14 · 09:00 · 第一教学楼 A203 · 18'),
      ('线性代数', '2026-12-16 · 14:30 · 第二教学楼 B106 · 06'),
      ('大学英语（三）', '2026-12-18 · 09:00 · 外语楼 C302 · 25'),
      ('大学物理（二）', '2026-12-18 · 15:00 · 第一教学楼 A305 · 12'),
      ('离散数学', '2027-01-05 · 10:00 · 综合楼 D401'),
      ('程序设计基础', '计算中心'),
      ('艺术鉴赏', '2026-12-10 · 16:00 · 艺术楼 D101 · 11'),
      ('物理实验', '2026-12-08 · 13:30 · 实验楼 C205 · 32'),
    ])
      {'title': title, 'note': note, 'value': ''},
  ],
};
