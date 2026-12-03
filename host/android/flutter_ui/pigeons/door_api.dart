import 'package:pigeon/pigeon.dart';

@ConfigurePigeon(PigeonOptions(
  dartOut: 'lib/src/door_api.g.dart',
  kotlinOut: '../src/main/kotlin/com/water/widget/flutter/DoorApi.g.kt',
  kotlinOptions: KotlinOptions(package: 'com.water.widget.flutter'),
))
@HostApi()
abstract class DoorHostApi {
  @async
  int requestUnlock();
}

@FlutterApi()
abstract class DoorFlutterApi {
  void onOperationChanged(int operationId, String stage);
}
