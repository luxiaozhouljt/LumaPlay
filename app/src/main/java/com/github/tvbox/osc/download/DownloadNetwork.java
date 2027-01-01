package com.github.tvbox.osc.download;

/** 只判断默认网络和用户设置，局域网片源无需通过公网连通性检测。 */
enum DownloadNetwork {
    READY, OFFLINE, WIFI_REQUIRED;

    static DownloadNetwork of(boolean connected, boolean wifi, boolean wifiOnly) {
        if (wifiOnly && (!connected || !wifi)) return WIFI_REQUIRED;
        return connected ? READY : OFFLINE;
    }
}
