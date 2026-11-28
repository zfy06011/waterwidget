package com.water.widget.plugin;

interface IPluginService {
    int protocolVersion();
    String fetchCards(String requestJson);
}
