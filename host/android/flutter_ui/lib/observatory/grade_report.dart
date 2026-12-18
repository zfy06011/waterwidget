// Adapt the v68 official plugin's display rows. Summary values always come from
// the plugin: only the backend knows whether credit was earned on a retake.
typedef GradeMap = Map<String, dynamic>;

String _raw(Object? v) {
  final s = v?.toString().trim();
  return s == null || s == 'null' ? '' : s;
}

double? _finite(Object? value) {
  final n = double.tryParse(_raw(value));
  return n != null && n.isFinite ? n : null;
}

String gradeNumber(num? n, {int digits = 1}) {
  if (n == null) return '—';
  final fixed = n.toStringAsFixed(digits);
  return double.tryParse(fixed) == n ? fixed : n.toString();
}

enum GradeOrder {
  original('默认顺序'),
  high('成绩从高到低'),
  low('成绩从低到高'),
  credits('学分从高到低'),
  fewCredits('学分从低到高'),
  points('绩点从高到低'),
  lowPoints('绩点从低到高');

  const GradeOrder(this.label);
  final String label;
  bool get ascending => this == low || this == fewCredits || this == lowPoints;
  double? key(GradeItem item) => switch (this) {
    high || low => item.numeric,
    credits || fewCredits => item.credit,
    points || lowPoints => item.point,
    original => null,
  };
}

class GradeItem {
  final int index;
  final String title, score;
  final double? numeric, credit, point;
  static final _credit = RegExp(
    r'(?:^|·)\s*([+-]?\d+(?:\.\d+)?)\s*学分(?:\s*·|$)',
  );
  static final _point = RegExp(r'(?:^|·)\s*绩点\s*([+-]?\d+(?:\.\d+)?)\s*$');
  GradeItem(GradeMap row, this.index)
    : title = _raw(row['title']).isEmpty ? '未命名课程' : _raw(row['title']),
      score = _raw(row['value']).isEmpty ? '—' : _raw(row['value']),
      numeric = _finite(row['value']),
      credit = _finite(_credit.firstMatch(_raw(row['note']))?[1]),
      point = _finite(_point.firstMatch(_raw(row['note']))?[1]);
  bool get forAverage => numeric != null && (credit ?? 0) > 0;
  bool get forGpa => forAverage && point != null;
}

class GradeReport {
  final String id, label;
  final Map<String, String> terms;
  final List<GradeItem> items;
  final double? gpa, mean, earned;
  GradeReport._(
    this.id,
    this.label,
    this.terms,
    this.items,
    this.gpa,
    this.mean,
    this.earned,
  );
  factory GradeReport(GradeMap data) {
    Iterable<GradeMap> rows(String key) =>
        (data[key] is List ? data[key] as List : const []).whereType<Map>().map(
          (m) => {
            for (final e in m.entries)
              if (e.key is String) e.key as String: e.value,
          },
        );
    final terms = <String, String>{};
    for (final option in rows('options')) {
      final id = _raw(option['id']), title = _raw(option['title']);
      if (id.isNotEmpty) terms[id] = title.isEmpty ? id : title;
    }
    final id = _raw(data['selected']), caption = _raw(data['caption']);
    if (id.isNotEmpty) {
      terms.putIfAbsent(id, () => caption.isEmpty ? id : caption);
    }
    final metrics = {
      for (final m in rows('metrics')) _raw(m['title']): _finite(m['value']),
    };
    final items = [
      for (final (i, row) in rows('rows').indexed) GradeItem(row, i),
    ];
    return GradeReport._(
      id,
      caption.isEmpty ? terms[id] ?? '本学期' : caption,
      terms,
      items,
      metrics['平均绩点'],
      metrics['平均成绩'],
      metrics['累计学分'],
    );
  }

  static String shortLabel(String label) {
    final named = RegExp(r'^(\d{4})\s*年?\s*([春秋])季(?:学期)?$').firstMatch(label);
    if (named != null) return '${named[1]} ${named[2]}季';
    final academic = RegExp(r'^(\d{4})\s*[-–—]\s*(\d{4})\s*学年\s*第([一二12])学期$')
        .firstMatch(label);
    if (academic != null) {
      final first = academic[3] == '一' || academic[3] == '1';
      return first ? '${academic[1]} 秋季' : '${academic[2]} 春季';
    }
    return label;
  }

  String? get previousId {
    final ids = terms.keys.toList();
    if (!terms.containsKey(id) || ids.length < 2) return null;
    int? time(String k) {
      final year = RegExp(r'^(\d{4}) ([春秋])季$')
          .firstMatch(shortLabel(terms[k]!));
      return year == null
          ? null
          : int.parse(year[1]!) * 2 + (year[2] == '秋' ? 1 : 0);
    }

    final current = time(id);
    if (current != null) {
      final older =
          ids.where((key) => time(key) != null && time(key)! < current).toList()
            ..sort((a, b) => time(b)!.compareTo(time(a)!));
      if (older.isNotEmpty) return older.first;
    }
    final i = ids.indexOf(id);
    return ids[i + 1 < ids.length ? i + 1 : i - 1];
  }

  late final scored = items.where((x) => x.forAverage).toList();
  late final graded = items.where((x) => x.forGpa).toList();
  late final scoreCredits = scored.fold<double>(0, (v, r) => v + r.credit!);
  late final pointCredits = graded.fold<double>(0, (v, r) => v + r.credit!);
  List<GradeItem> ordered(GradeOrder sort) {
    if (sort == GradeOrder.original) return items;
    return [...items]..sort((a, b) {
      final x = sort.key(a), y = sort.key(b);
      if (x == null && y != null) return 1;
      if (y == null && x != null) return -1;
      if (x == null || y == null || x == y) return a.index.compareTo(b.index);
      return sort.ascending ? x.compareTo(y) : y.compareTo(x);
    });
  }
}
