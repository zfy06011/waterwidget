import 'dart:async';

import 'package:flutter/material.dart';
import 'package:flutter/services.dart';

import 'archive/archive_entry.dart';

class CatalogController extends ChangeNotifier {
  CatalogController({this.starMode = false}) {
    channel.setMethodCallHandler(_event);
  }
  final bool starMode;
  static const channel = MethodChannel('waterwidget/archive');
  List<ShelfEntry> builtin = const [];
  List<ShelfEntry> extensions = const [];
  bool catalogReady = false;
  List<String> favorites = const [];
  ThemeMode theme = ThemeMode.system;
  bool reduced = false;
  bool waterActive = false;
  bool pendingRecharge = false;
  bool loaded = false;
  bool startedOnHome = false;
  String version = '';
  String? error;
  String? catalogError;
  String? watched;
  String? cardError;
  List<ArchiveFeature>? externalCards;
  bool _alive = true;
  int _generation = 0;
  Map<Object?, Object?> snapshot = const {};
  bool recoverWater = false;
  String? requestedModule;
  bool power = false;
  String intensity = 'normal';
  Set<String> expanded = {};
  List<String> shortcuts = const [];
  Set<String> migratedCards = {};
  final starCards = <String, List<ArchiveFeature>>{};
  final starCardErrors = <String, String>{};
  final pluginSessions = <String, bool>{};
  final _loadingStars = <String, Object>{};
  bool _starPreferencesLoaded = false;

  List<ShelfEntry> get books => [
    ...builtin,
    ...extensions.where((b) => b.status != '待安装'),
  ];
  ShelfEntry? book(String id) {
    for (final b in builtin) {
      if (b.id == id) return b;
    }
    for (final b in extensions) {
      if (b.id == id) return b;
    }
    return null;
  }

  static String keyFor(String book, [String? feature]) =>
      feature == null ? book : '$book|$feature';

  Future<void> _event(MethodCall call) async {
    if (!_alive) return;
    if (call.method == 'moduleRoute' && call.arguments is String) {
      requestedModule = call.arguments as String;
    } else if (call.method == 'starSnapshot' && call.arguments is Map) {
      snapshot = Map<Object?, Object?>.from(call.arguments as Map);
    } else if (call.method == 'starRecovery') {
      recoverWater = true;
    } else if (call.method == 'water') {
      waterActive = call.arguments == true;
    } else if (call.method == 'cards') {
      final data = call.arguments as Map;
      if (watched == null || data['id'] != watched) return;
      if (starMode && book(watched!)?.enabled != true) return;
      cardError = data['error'] as String?;
      externalCards = [
        for (final item in data['features'] as List? ?? const [])
          ArchiveFeature.fromMap(item as Map<Object?, Object?>),
      ];
      final id = watched!;
      if (starMode && cardError == null) {
        await _storeStarCards(id, externalCards!);
      }
    }
    if (_alive) notifyListeners();
  }

  Future<void> refresh() async {
    final revision = ++_generation;
    try {
      final data = await channel.invokeMapMethod<Object?, Object?>('bootstrap');
      if (!_alive || revision != _generation) return;
      if (data == null) {
        throw PlatformException(code: 'bootstrap', message: '没有收到宿主数据');
      }
      builtin = _readBooks(data['books'] as List);
      favorites = List<String>.from(data['favorites'] as List? ?? []);
      if (starMode) {
        snapshot = Map<Object?, Object?>.from(data['snapshot'] as Map? ?? {});
        recoverWater = recoverWater || data['recovery'] == true;
        if (!_starPreferencesLoaded) {
          _starPreferencesLoaded = true;
          power = data['starPower'] == true;
          intensity = data['starIntensity'] as String? ?? 'normal';
          expanded = Set<String>.from(data['starExpanded'] as List? ?? []);
          migratedCards = Set<String>.from(
            data['starMigratedCards'] as List? ?? [],
          );
          final saved = data['starShortcuts'] as List?;
          if (saved == null) {
            shortcuts = [
              for (final plugin in builtin)
                ...favorites
                    .where(
                      (key) => plugin.features.any(
                        (feature) => keyFor(plugin.id, feature.id) == key,
                      ),
                    )
                    .take(2),
            ];
          } else {
            shortcuts = List<String>.from(saved);
          }
        }
      }
      theme = ThemeMode.values.firstWhere(
        (item) => item.name == data['theme'],
        orElse: () => ThemeMode.system,
      );
      reduced = data['reduced'] == true;
      waterActive = data['water'] == true;
      pendingRecharge = data['pendingRecharge'] == true;
      version = data['version'] as String? ?? '';
      if (!loaded) startedOnHome = favorites.isNotEmpty;
      loaded = true;
      error = null;
      notifyListeners();
    } on Exception catch (_) {
      if (!_alive || revision != _generation) return;
      error = '无法读取插件资料';
      notifyListeners();
      return;
    }
    await refreshExtensions(revision);
  }

  List<ShelfEntry> _readBooks(List<Object?> data) => [
    for (final row in data) ShelfEntry.fromMap(row as Map<Object?, Object?>),
  ];

  Future<void> refreshExtensions([int? revision]) async {
    final current = revision ?? ++_generation;
    try {
      final list = await channel.invokeListMethod<Object?>('catalog');
      if (!_alive || current != _generation) return;
      final entries = _readBooks(list ?? []);
      extensions = entries;
      catalogReady = true;
      catalogError = null;
      final known = books.map((b) => b.id).toSet();
      final remaining = favorites
          .where((key) => known.contains(key.split('|').first))
          .toList();
      if (!starMode && remaining.length != favorites.length) {
        await _saveFavorites(remaining);
      }
      if (starMode) {
        final enabled = extensions
            .where((entry) => entry.enabled)
            .map((entry) => entry.id)
            .toSet();
        _loadingStars.removeWhere((id, _) => !enabled.contains(id));
        starCards.removeWhere((id, _) => !enabled.contains(id));
        starCardErrors.removeWhere((id, _) => !enabled.contains(id));
      }
    } on Exception catch (_) {
      if (!_alive || current != _generation) return;
      catalogError = '暂时无法读取外部插件';
    }
    if (_alive && current == _generation) notifyListeners();
  }

  Future<void> _saveFavorites(List<String> next) async {
    final previous = favorites;
    favorites = next;
    if (_alive) notifyListeners();
    try {
      await channel.invokeMethod<void>('favorites', {'ids': next});
    } on Exception {
      if (_alive && identical(favorites, next)) {
        favorites = previous;
        notifyListeners();
      }
      rethrow;
    }
  }

  Future<void> toggle(String key) => _saveFavorites(
    favorites.contains(key)
        ? favorites.where((item) => item != key).toList()
        : [...favorites, key],
  );

  Future<void> move(String key, int delta) async {
    final old = favorites.indexOf(key);
    final target = old + delta;
    if (old < 0 || target < 0 || target >= favorites.length) return;
    final next = [...favorites]..removeAt(old);
    next.insert(target, key);
    await _saveFavorites(next);
  }

  Future<void> setTheme(ThemeMode mode) async {
    await channel.invokeMethod<void>('theme', {'value': mode.name});
    if (_alive) {
      theme = mode;
      notifyListeners();
    }
  }

  Future<void> setReduced(bool value) async {
    await channel.invokeMethod<void>('motion', {'value': value});
    if (_alive) {
      reduced = value;
      notifyListeners();
    }
  }

  Future<void> setEnabled(String id, bool value) async {
    await channel.invokeMethod<void>('enable', {'id': id, 'value': value});
    if (!value) pluginSessions.remove(id);
    await refreshExtensions();
  }

  Future<void> setCapabilityGranted(
    String id,
    String capability,
    bool granted,
  ) async {
    await channel.invokeMethod<void>('setCapability', {
      'id': id,
      'capability': capability,
      'granted': granted,
    });
    if (!granted) pluginSessions.remove(id);
    await refreshExtensions();
  }

  Future<List<ArchiveFeature>?> selectPluginFile(String id) async {
    final rows = await channel.invokeListMethod<Object?>('selectPluginFile', {
      'id': id,
    });
    if (rows == null) return null;
    return [
      for (final row in rows)
        ArchiveFeature.fromMap(row as Map<Object?, Object?>),
    ];
  }

  Future<Map<String, Object?>?> importFile({
    String? url,
    String? updateId,
  }) async {
    final result = await channel.invokeMapMethod<Object?, Object?>(
      url == null ? 'import' : 'importGitHub',
      url == null && updateId == null
          ? null
          : {'url': ?url, 'updateId': ?updateId},
    );
    return result?.map((key, value) => MapEntry(key.toString(), value));
  }

  Future<Map<String, Object?>?> updatePlugin(String id) async {
    final result = await channel.invokeMapMethod<String, Object?>(
      'wplug.update',
      {'id': id},
    );
    return result;
  }

  Future<void> cancelPluginTrust(String token) =>
      channel.invokeMethod<void>('cancelTrust', {'token': token});

  Future<String?> confirmPluginTrust(String token, List<String> grants) async {
    final message = await channel.invokeMethod<String>('trust', {
      'token': token,
      'grants': grants,
    });
    _invalidatePluginCards();
    await refreshExtensions();
    return message;
  }

  Future<void> restorePlugin(String id) async {
    await channel.invokeMethod<void>('wplug.restore', {'id': id});
    _invalidatePluginCards(id);
    await refreshExtensions();
  }

  Future<void> removePlugin(String id) async {
    await channel.invokeMethod<void>('wplug.remove', {'id': id});
    _invalidatePluginCards(id);
    pluginSessions.remove(id);
    await refreshExtensions();
  }

  Future<void> rollbackPlugin(String id) async {
    await channel.invokeMethod<void>('wplug.rollback', {'id': id});
    _invalidatePluginCards(id);
    pluginSessions.remove(id);
    await refreshExtensions();
  }

  void _invalidatePluginCards([String? id]) {
    if (id == null) {
      _loadingStars.clear();
      starCards.clear();
      starCardErrors.clear();
      pluginSessions.clear();
    } else {
      _loadingStars.remove(id);
      starCards.remove(id);
      starCardErrors.remove(id);
    }
  }

  Future<Map<String, Object?>> pluginPage(
    String id,
    String page, {
    String? action,
    Map<String, String> fields = const {},
  }) async {
    final result = await channel.invokeMapMethod<String, Object?>(
      'wplug.page',
      {
        'id': id,
        'page': page,
        'action': ?action,
        if (fields.isNotEmpty) 'fields': fields,
      },
    );
    if (result == null) {
      throw PlatformException(code: 'wplug_page', message: '插件未提供页面');
    }
    final session = result['signedIn'];
    if (_alive && session is bool && pluginSessions[id] != session) {
      pluginSessions[id] = session;
      notifyListeners();
    }
    return result;
  }

  Future<void> nativePage(String id, {bool? reduced}) =>
      channel.invokeMethod<void>('open', {'id': id, 'reduced': ?reduced});

  Future<void> openHtmlPlugin(String id, String page) =>
      channel.invokeMethod<void>('wplug.openHtml', {'id': id, 'page': page});

  Future<void> starAction(String action, [String? id]) =>
      channel.invokeMethod<void>('starAction', {'action': action, 'id': id});

  Future<void> _saveStarPreferences() =>
      channel.invokeMethod<void>('starPreferences', {
        'shortcuts': shortcuts,
        'expanded': expanded.toList(),
        'migratedCards': migratedCards.toList(),
        'power': power,
        'intensity': intensity,
      });

  Future<void> setStarPreferences({
    bool? lowPower,
    String? particleIntensity,
  }) async {
    power = lowPower ?? power;
    intensity = particleIntensity ?? intensity;
    notifyListeners();
    await _saveStarPreferences();
  }

  Future<void> toggleExpanded(String id) async {
    if (!expanded.remove(id)) expanded.add(id);
    notifyListeners();
    await _saveStarPreferences();
    final entry = book(id);
    if (expanded.contains(id) &&
        entry != null &&
        entry.enabled &&
        !entry.wplug &&
        !entry.usesOfficialTheme) {
      await ensureStarCards(id);
    }
  }

  Future<bool> toggleShortcut(String id, String feature) async {
    final key = keyFor(id, feature);
    if (shortcuts.contains(key)) {
      shortcuts = shortcuts.where((value) => value != key).toList();
    } else {
      if (shortcuts.where((value) => value.startsWith('$id|')).length >= 2) {
        return false;
      }
      shortcuts = [...shortcuts, key];
    }
    notifyListeners();
    await _saveStarPreferences();
    return true;
  }

  Future<void> _storeStarCards(String id, List<ArchiveFeature> cards) async {
    final unique = <String>{};
    starCards[id] = cards.where((card) => unique.add(card.id)).toList();
    starCardErrors.remove(id);
    if (migratedCards.add(id)) {
      final existing = shortcuts
          .where((value) => value.startsWith('$id|'))
          .toSet();
      final keys = starCards[id]!.map((card) => keyFor(id, card.id)).toSet();
      if (existing.isEmpty) {
        shortcuts = [...shortcuts, ...favorites.where(keys.contains).take(2)];
      }
      await _saveStarPreferences();
    }
  }

  Future<void> ensureStarCards(String id, {bool retry = false}) async {
    if (!retry &&
        (starCards.containsKey(id) || starCardErrors.containsKey(id))) {
      return;
    }
    if (_loadingStars.containsKey(id)) return;
    final request = Object();
    _loadingStars[id] = request;
    bool current() =>
        _alive && _loadingStars[id] == request && book(id)?.enabled == true;
    try {
      final rows = await channel.invokeListMethod<Object?>('starCards', {
        'id': id,
      });
      if (current()) {
        await _storeStarCards(id, [
          for (final row in rows ?? [])
            ArchiveFeature.fromMap(row as Map<Object?, Object?>),
        ]);
      }
    } on PlatformException catch (error) {
      if (current()) {
        starCardErrors[id] = error.message ?? '无法连接插件';
      }
    } finally {
      if (_loadingStars[id] == request) _loadingStars.remove(id);
      if (_alive) notifyListeners();
    }
  }

  Future<void> openPluginLogin(String id) async {
    await channel.invokeMethod<void>('pluginLogin', {'id': id});
    await refreshPluginCards(id);
  }

  Future<void> refreshPluginCards(String id) async {
    if (!_alive || book(id)?.enabled != true) return;
    // A lookup still running under the old account must not restore its cards.
    _loadingStars.remove(id);
    starCards.remove(id);
    starCardErrors.remove(id);
    notifyListeners();
    // Renew the subscription so returning from either Done or Back reads current cards.
    if (watched == id) {
      await watch(id);
    } else {
      await ensureStarCards(id, retry: true);
    }
  }

  Future<void> watch(String? id) async {
    watched = id;
    externalCards = null;
    cardError = null;
    try {
      await channel.invokeMethod<void>('watch', {'id': id});
    } on PlatformException {
      if (_alive && watched == id && id != null) {
        cardError = '无法连接插件';
        notifyListeners();
      }
    }
  }

  @override
  void dispose() {
    _alive = false;
    channel.setMethodCallHandler(null);
    super.dispose();
  }
}
