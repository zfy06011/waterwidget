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
    this.bundleHash,
    this.category,
    this.declaredProtocol,
    this.hasLogin = false,
    this.loginPage,
    this.wplug = false,
    this.official = false,
    this.hasRollback = false,
    this.sourceUrl,
    this.capabilities = const [],
  });

  final String id;
  final String title;
  final String publisher;
  final String status;
  final String code;
  final List<ArchiveFeature> features;
  final bool enabled;
  final String? versionName;
  final String? bundleHash;
  bool get installed => status != '待安装';
  final String? category;
  final int? declaredProtocol;
  final bool hasLogin;
  final String? loginPage;
  final bool wplug, official, hasRollback;
  final String? sourceUrl;
  bool get usesOfficialTheme =>
      id.startsWith('builtin.') && (!wplug || official);
  final List<ArchiveCapability> capabilities;

  factory ShelfEntry.fromMap(Map<Object?, Object?> data) => ShelfEntry(
    id: data['id'] as String,
    title: data['title'] as String,
    publisher: data['publisher'] as String,
    status: data['status'] as String,
    code: data['code'] as String,
    enabled: data['enabled'] as bool? ?? true,
    versionName: data['versionName'] as String?,
    bundleHash: data['bundleHash'] as String?,
    category: data['category'] as String?,
    declaredProtocol: data['declaredProtocol'] as int?,
    hasLogin: data['hasLogin'] == true,
    loginPage: data['loginPage'] as String?,
    wplug: data['wplug'] == true,
    official: data['official'] == true,
    hasRollback: data['hasRollback'] == true,
    sourceUrl: data['sourceUrl'] as String?,
    capabilities: [
      for (final item in data['capabilities'] as List? ?? const [])
        ArchiveCapability.fromMap(item as Map<Object?, Object?>),
    ],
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

/// A host-mediated capability requested by a plugin. Unknown and restricted entries
/// are shown as blocked; declarations never grant permissions on their own.
class ArchiveCapability {
  const ArchiveCapability({
    required this.id,
    required this.title,
    required this.description,
    required this.risk,
    required this.granted,
    required this.grantable,
    this.required = false,
  });

  final String id;
  final String title;
  final String description;
  final String risk;
  final bool granted;
  final bool grantable;
  final bool required;

  factory ArchiveCapability.fromMap(Map<Object?, Object?> data) =>
      ArchiveCapability(
        id: data['id'] as String,
        title: data['title'] as String,
        description: data['description'] as String? ?? '',
        risk: data['risk'] as String? ?? '未知',
        granted: data['granted'] as bool? ?? false,
        grantable: data['grantable'] as bool? ?? false,
        required: data['required'] == true,
      );
}
