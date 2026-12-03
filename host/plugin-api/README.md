# WaterWidget Plugin API

> 本页保留独立 APK 插件的 AIDL v1/v2 历史协议。星域免安装插件请使用 [Runtime V2 开发指南](../docs/PLUGIN_DEVELOPMENT.md)和 [V2 SDK 类型](v2/index.d.ts)。

This directory is the single source of truth for the Android Binder/AIDL contract shared by the host and independently built plugin APKs.

See the [plugin development guide](../docs/PLUGIN_DEVELOPMENT.md) for a standalone project example, GitHub Release publishing, and on-device verification.

## AIDL source

- `src/main/aidl/com/water/widget/plugin/IPluginService.aidl`
- Protocol versions 1 and 2
- Descriptor: `com.water.widget.plugin.IPluginService`
- v1 methods: `protocolVersion()` and `fetchCards(requestJson)`
- v2 appends `importSelectedFile(in byte[] data, String mimeType)`; the v1 transaction order is unchanged.

The host app and the sample plugin projects add this directory to their Android `main` AIDL source sets. Do not copy the interface into individual plugin projects; update this file and the protocol compatibility tests instead.

## Security boundary

Activation requires a trusted installed package with exactly one exported plugin service. The host verifies the selected component, installed package name, signing certificate and verified single-signer rotation lineage before and after binding. The UI requires an explicit trust decision for a new or changed signer. AIDL compatibility is not a trust decision: matching the interface descriptor alone never authorizes a plugin.

## Optional plugin sign-in

An enabled, trusted plugin can expose its own account Activity with the action `com.water.widget.plugin.action.LOGIN` and the `android.intent.category.DEFAULT` category. The host resolves a single exported, enabled Activity in that package with no caller permission requirement. It starts the component explicitly and re-reads the plugin's cards when the user returns. The plugin owns its credentials and session. This feature works with both AIDL versions. See the [manifest example](../docs/PLUGIN_DEVELOPMENT.md).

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
| `host.storage.selected.read` | User-initiated selected-file transfer (v2) | Optional grant |
| `host.notifications.local` | Future local notifications through the host | Optional grant |
| `device.door.unlock` | Physical door control | Always blocked in the generic capability center |
| `account.credentials.read` | Account passwords or tokens | Always blocked |
| `payment.execute` | Payment execution | Always blocked |
| `sms.send`, `accessibility.control`, `background.control`, `files.all.read`, `location.precise` | Sensitive device or personal-data access | Always blocked |

Unknown IDs are shown as unknown and denied. Missing declarations mean no requested capabilities. Grants are denied by default and bound to the package name, current signing identity, and Android's first installation time. A same-signer update keeps the decision. Uninstalling and reinstalling requires fresh consent even while the host was closed. A verified certificate rotation can preserve plugin trust and still resets capability grants. Records without an installation time require fresh consent.

**Important boundary:** file transfer is available only through the explicit v2 user-initiated flow below. Network and notification APIs are not exposed yet. Saving a grant alone does not expose an API. Future host API entry points must implement authorization checks before acting. This permission center does not sandbox a plugin process and cannot remove Android permissions declared by the plugin's own APK; Android remains responsible for those app permissions. Plugin metadata is self-declared and is not proof of developer identity.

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

## Protocol v2: selected-file import

The Flutter plugin detail page exposes a file-selection action only for an enabled plugin
that declares protocol 2 and has the `host.storage.selected.read` grant. The user must
confirm the destination and select a file via Android's system document picker each time.

The host checks the installed package, trusted signing identity, installation/update
timestamps, declared capability, and grant before selecting a file, again before reading,
and before the Binder RPC. It sends only the selected file bytes (maximum 128 KiB) and
an advisory MIME type. No URI, local path, persistent Android file grant, network proxy,
or account credentials are provided. The plugin returns the existing JSON cards response.
Timeouts and malformed responses are handled by the existing bounded RPC client.

For a v2 plugin, set the application metadata:
```xml
<meta-data android:name="com.water.widget.plugin.PROTOCOL_VERSION" android:value="2" />
<meta-data android:name="com.water.widget.plugin.CAPABILITIES" android:value="host.storage.selected.read" />
```

Implement the existing v1 methods plus the appended method. Minimal demonstration:

```kotlin
override fun protocolVersion(): Int = 2

override fun importSelectedFile(data: ByteArray?, mimeType: String?): String {
    val size = requireNotNull(data).size
    require(size <= 128 * 1024)
    return """{"cards":[{"id":"file.summary","title":"File received","body":"Received $size bytes"}]}"""
}
```

An old v1 binary continues to serve cards without implementing the added transaction.
When rebuilding a v1 sample using the new shared AIDL source, implement the appended
method by rejecting it; continue returning protocolVersion 1. A v1 plugin never receives
the file transaction from the host.

This is a host-initiated, one-time data transfer, not a general plugin-to-host RPC or
arbitrary filesystem API. A recipient may copy the bytes once delivered; revocation
cannot delete data it already received. Large files and streaming are intentionally
out of scope for this first version. The included water and door samples remain v1.
