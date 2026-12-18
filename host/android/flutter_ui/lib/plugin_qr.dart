import 'package:flutter/material.dart';
import 'package:qr/qr.dart';

class PluginQr extends StatelessWidget {
  const PluginQr(this.text, {super.key});
  final String text;

  @override
  Widget build(BuildContext context) {
    final QrImage image;
    try {
      image = QrImage(
        QrCode(
          payload: QrPayload.fromString(text),
          errorCorrectLevel: QrErrorCorrectLevel.low,
        ),
      );
    } on Exception {
      return const Text('登录二维码暂不可用');
    }
    return Semantics(
      label: '插件登录二维码',
      image: true,
      child: SizedBox.square(
        dimension: 216,
        child: CustomPaint(painter: _PluginQrPainter(image)),
      ),
    );
  }
}

class _PluginQrPainter extends CustomPainter {
  const _PluginQrPainter(this.image);
  final QrImage image;

  @override
  void paint(Canvas canvas, Size size) {
    final ink = Paint()..isAntiAlias = false;
    canvas.drawRect(Offset.zero & size, ink..color = Colors.white);
    final count = image.moduleCount;
    final scale = size.width / (count + 8);
    ink.color = Colors.black;
    for (var row = 0; row < count; row++) {
      for (var col = 0; col < count; col++) {
        if (image.isDark(row, col)) {
          canvas.drawRect(
            Rect.fromLTWH((col + 4) * scale, (row + 4) * scale, scale, scale),
            ink,
          );
        }
      }
    }
  }

  @override
  bool shouldRepaint(_PluginQrPainter oldDelegate) =>
      oldDelegate.image != image;
}
