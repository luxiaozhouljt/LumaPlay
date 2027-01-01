package com.github.tvbox.osc.download;

import org.junit.Test;
import static org.junit.Assert.*;

public class DownloadNetworkTest {
    @Test public void missingNetworkStopsBothModes() {
        assertEquals(DownloadNetwork.OFFLINE, DownloadNetwork.of(false, false, false));
        assertEquals(DownloadNetwork.WIFI_REQUIRED, DownloadNetwork.of(false, false, true));
    }

    @Test public void localWifiCanServeDownloadsWithoutPublicInternet() {
        assertEquals(DownloadNetwork.READY, DownloadNetwork.of(true, true, false));
        assertEquals(DownloadNetwork.READY, DownloadNetwork.of(true, true, true));
    }

    @Test public void mobileRecoveryHonorsWifiOnly() {
        assertEquals(DownloadNetwork.WIFI_REQUIRED, DownloadNetwork.of(true, false, true));
        assertEquals(DownloadNetwork.READY, DownloadNetwork.of(true, false, false));
    }
}
