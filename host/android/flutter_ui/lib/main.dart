import 'package:flutter/foundation.dart';
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';

import 'observatory/observatory.dart';

void main() {
  WidgetsFlutterBinding.ensureInitialized();
  LicenseRegistry.addLicense(() async* {
    for (final entry in const {
      'WaterWidget · 视觉源码与修改说明': 'assets/licenses/WaterWidget-archive.txt',
      'Wenku8 Flutter · archive presentation':
          'assets/licenses/UPSTREAM-NOTICE.txt',
      'Wenku8 Flutter · GPLv3': 'assets/licenses/GPL-3.0.txt',
      'Liquid Glass Easy': 'assets/licenses/Liquid-Glass-Easy.txt',
      'IBM Plex Mono': 'assets/fonts/OFL-IBM-Plex-Mono.txt',
      'Source Han Serif CN': 'assets/fonts/OFL-SourceHanSerif.txt',
      'QuickJS-NG': 'assets/licenses/QuickJS-NG.txt',
    }.entries) {
      yield LicenseEntryWithLineBreaks([
        entry.key,
      ], await rootBundle.loadString(entry.value));
    }
  });
  runApp(const ObservatoryApp());
}
