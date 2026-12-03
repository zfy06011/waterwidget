package com.water.widget.plugin;

interface IPluginService {
    int protocolVersion();
    String fetchCards(String requestJson);
    // Added in protocol v2. Transaction order of v1 methods must never change.
    String importSelectedFile(in byte[] data, String mimeType);
}
