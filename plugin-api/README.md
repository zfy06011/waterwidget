# WaterWidget Plugin API

This directory is the single source of truth for the Android Binder/AIDL contract shared by the host and independently built plugin APKs.

## AIDL source

- `src/main/aidl/com/water/widget/plugin/IPluginService.aidl`
- Protocol version 1
- Descriptor: `com.water.widget.plugin.IPluginService`
- Methods: `protocolVersion()` and `fetchCards(requestJson)`

The host app and the sample plugin projects add this directory to their Android `main` AIDL source sets. Do not copy the interface into individual plugin projects; update this file and the protocol compatibility tests instead.

## Security boundary

The host verifies the selected component, installed package name, signing certificate and verified single-signer rotation lineage before and after binding. The UI requires an explicit trust decision for a new or changed signer. AIDL compatibility is not a trust decision: matching the interface descriptor alone never authorizes a plugin.
