/// A plugin contributes one logical book, regardless of how many edge slots
/// the continuous shelf draws while scrolling.
class ShelfEntry {
  const ShelfEntry({
    required this.id,
    required this.title,
    required this.publisher,
    this.status = '已内置',
    this.code = 'WW',
    this.features = const [],
    this.enabled = true,
    this.versionName,
    this.category,
    this.declaredProtocol,
  });

  final String id;
  final String title;
  final String publisher;
  final String status;
  final String code;
  final List<ArchiveFeature> features;
  final bool enabled;
  final String? versionName;
  final String? category;
  final int? declaredProtocol;

  factory ShelfEntry.fromMap(Map<Object?, Object?> data) => ShelfEntry(
    id: data['id'] as String,
    title: data['title'] as String,
    publisher: data['publisher'] as String,
    status: data['status'] as String,
    code: data['code'] as String,
    enabled: data['enabled'] as bool? ?? true,
    versionName: data['versionName'] as String?,
    category: data['category'] as String?,
    declaredProtocol: data['declaredProtocol'] as int?,
    features: [
      for (final item in data['features'] as List? ?? const [])
        ArchiveFeature.fromMap(item as Map<Object?, Object?>),
    ],
  );
}

class ArchiveFeature {
  const ArchiveFeature(this.id, this.title, this.description);
  final String id;
  final String title;
  final String description;

  factory ArchiveFeature.fromMap(Map<Object?, Object?> data) => ArchiveFeature(
    data['id'] as String,
    data['title'] as String,
    data['description'] as String? ?? '',
  );
}
