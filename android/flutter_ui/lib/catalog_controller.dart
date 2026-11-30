import 'dart:async';

import 'package:flutter/material.dart';
import 'package:flutter/services.dart';

import 'archive/archive_entry.dart';

class CatalogController extends ChangeNotifier {
  CatalogController() {
    channel.setMethodCallHandler(_event);
  }
  static const channel = MethodChannel('waterwidget/archive');
  List<ShelfEntry> builtin = const [];
  List<ShelfEntry> extensions = const [];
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

  List<ShelfEntry> get books => [
    ...builtin,
    ...extensions.where((b) => b.status != '待安装'),
  ];
  ShelfEntry? book(String id) =>
      [...builtin, ...extensions].where((b) => b.id == id).firstOrNull;
  static String keyFor(String book, [String? feature]) =>
      feature == null ? book : '$book|$feature';

  Future<void> _event(MethodCall call) async {
    if (!_alive) return;
    if (call.method == 'water') {
      waterActive = call.arguments == true;
    } else if (call.method == 'cards') {
      final data = call.arguments as Map;
      if (watched == null || data['id'] != watched) return;
      cardError = data['error'] as String?;
      externalCards = [
        for (final item in data['features'] as List? ?? const [])
          ArchiveFeature.fromMap(item as Map<Object?, Object?>),
      ];
    }
    notifyListeners();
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
      extensions = _readBooks(list ?? []);
      catalogError = null;
      final known = books.map((b) => b.id).toSet();
      final remaining = favorites
          .where((key) => known.contains(key.split('|').first))
          .toList();
      if (remaining.length != favorites.length) await _saveFavorites(remaining);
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
    await refreshExtensions();
  }

  Future<List<ArchiveFeature>?> selectPluginFile(String id) async {
    final rows = await channel.invokeListMethod<Object?>(
      'selectPluginFile', {'id': id},
    );
    if (rows == null) return null;
    return [
      for (final row in rows)
        ArchiveFeature.fromMap(row as Map<Object?, Object?>),
    ];
  }

  Future<Map<String, Object?>?> importFile({bool github = false}) async {
    final result = await channel.invokeMapMethod<Object?, Object?>(
      github ? 'importGitHub' : 'import',
    );
    await refreshExtensions();
    return result?.map((key, value) => MapEntry(key.toString(), value));
  }

  Future<void> openPluginDownload(String url) =>
      channel.invokeMethod<void>('openPluginDownload', {'url': url});

  Future<void> cancelPluginTrust() => channel.invokeMethod<void>('cancelTrust');

  Future<String?> confirmPluginTrust(String packageName, List<String> signers) async {
    final message = await channel.invokeMethod<String>('trust', {
      'packageName': packageName,
      'signers': signers,
    });
    await refreshExtensions();
    return message;
  }

  Future<void> nativePage(String id) =>
      channel.invokeMethod<void>('open', {'id': id});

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
