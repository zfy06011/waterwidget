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

## Optional host capability declarations

A plugin may declare host-mediated capability requests in application metadata:

```xml
<meta-data
    android:name="com.water.widget.plugin.CAPABILITIES"
    android:value="host.network.request,host.storage.selected.read" />
```

The value is a comma-separated list (maximum 12 valid IDs). Current recognized requests:

| ID | Meaning | User decision |
|---|---|---|
| `host.network.request` | Future host-proxied network access | Optional grant |
| `host.storage.selected.read` | Future access to files explicitly selected by the user | Optional grant |
| `host.notifications.local` | Future local notifications through the host | Optional grant |
| `device.door.unlock` | Physical door control | Always blocked in the generic capability center |
| `account.credentials.read` | Account passwords or tokens | Always blocked |
| `payment.execute` | Payment execution | Always blocked |
| `sms.send`, `accessibility.control`, `background.control`, `files.all.read`, `location.precise` | Sensitive device or personal-data access | Always blocked |

Unknown IDs are shown as unknown and denied. Missing declarations mean no requested capabilities. All grants are denied by default and stored against both the package name and the current signing identity. A signer change, uninstall, or revoked trust clears prior grants; an update signed by the same certificate keeps the decision. A verified certificate rotation is accepted for plugin trust but still requires fresh capability decisions.

**Important boundary:** this release adds the declaration, storage, UI and authorization-check foundation. The v1 plugin protocol does not yet expose host network, file or notification APIs, so saving a grant does not make those APIs available. Future host API entry points must call the registry's capability gate before acting. This permission center does not sandbox a plugin process and cannot remove Android permissions declared by the plugin's own APK; Android remains responsible for those app permissions. Plugin metadata is self-declared and is not proof of developer identity.

High-risk operations such as payments, door unlocking, credentials, SMS, accessibility and background device control must be implemented as separate host-owned workflows with their own checks. They must never be enabled merely by adding a manifest declaration.

## Optional manifest description (backwards compatible)

Use the APK package name as the stable plugin ID; do not change it for normal updates.
The host reads the installed APK label, version name and version code through Android.
A plugin may declare the following application-level metadata:

```xml
<meta-data android:name="com.water.widget.plugin.CATEGORY" android:value="campus" />
<meta-data android:name="com.water.widget.plugin.PROTOCOL_VERSION" android:value="1" />
```

Allowed categories: campus, productivity, tools, media, other. Unknown categories are ignored.
Both fields are optional; legacy protocol-v1 plugins continue to use the existing Binder handshake.
The declared protocol is display metadata only; the host still verifies the actual Binder protocol.
Only trusted installed packages supply display descriptors. Names and categories are self-declared, not proof of publisher identity.
No new device, network, account, payment or door-control capability is granted by this metadata.
Trust confirmation requires a matching host-staged import within five minutes; cancellation or successful confirmation invalidates the pending request. A manually replaced signer does not inherit enabled status.
