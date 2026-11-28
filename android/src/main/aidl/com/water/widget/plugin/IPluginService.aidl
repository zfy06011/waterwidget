// Reference contract only. The host does not compile this file and uses its Kotlin Binder proxy.
// Plugin APKs can generate their Stub from this contract and expose ACTION_PLUGIN.
package com.water.widget.plugin;

interface IPluginService {
    int protocolVersion();
    String fetchCards(String requestJson);
}
