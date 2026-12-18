class DirectoryCatalog {
  final disabled = <String>{};
  final removed = <String>{};

  Map<String, Object> entry(String id, String title) => {
    'id': id,
    'title': title,
    'publisher': 'WaterWidget',
    'official': true,
    'wplug': true,
    'versionName': '3.0.0',
    'status': removed.contains(id)
        ? '待安装'
        : disabled.contains(id)
        ? '已停用'
        : '已启用',
    'enabled': !removed.contains(id) && !disabled.contains(id),
    'code': 'EXT',
  };

  List<Map<String, Object>> get all => [
    entry('builtin.water', '慧生活'),
    entry('builtin.door', '一休门锁'),
    entry('builtin.xiqueer', '喜鹊儿'),
    entry('builtin.weilai', '蔚来校园'),
    entry('builtin.daomeng', '到梦空间'),
  ];
}
