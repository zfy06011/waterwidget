import 'package:flutter/material.dart';

import 'archive/app_ui.dart';
import 'package:flutter_ui/archive/archive_entry.dart';
import 'archive/archive_wave.dart';

export 'package:flutter_ui/archive/archive_entry.dart';
export 'shelf_geometry.dart';

/// Adapts installed plugin identities to the renderer's repeating visual slots.
class ShelfView extends StatelessWidget {
  const ShelfView({
    super.key,
    required this.entries,
    required this.onOpen,
    required this.onManage,
    this.focusedId,
    this.onFocusedChange,
    this.animateEntrance = false,
  });
  final List<ShelfEntry> entries;
  final void Function(ShelfEntry, Object) onOpen;
  final VoidCallback onManage;
  final String? focusedId;
  final ValueChanged<String>? onFocusedChange;
  final bool animateEntrance;

  @override
  Widget build(BuildContext context) {
    final seen = <String>{};
    final unique = [
      for (final entry in entries)
        if (seen.add(entry.id)) entry,
    ];
    if (unique.isEmpty) {
      return ContentPanel(
        onTap: onManage,
        child: const Row(
          children: [Icon(Icons.add), SizedBox(width: 12), Text('添加插件')],
        ),
      );
    }
    return ArchiveFileCarousel(
      books: unique,
      onOpen: onOpen,
      focusedId: focusedId,
      onFocusedChange: onFocusedChange,
      animateEntrance: animateEntrance,
      reduceMotion: MediaQuery.disableAnimationsOf(context),
    );
  }
}
