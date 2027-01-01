package com.github.tvbox.osc.download;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class DownloadRecoveryTest {
    @Test public void resolvedMediaCanResumeWithoutLoadingSources() {
        assertFalse(DownloadTaskManager.needsResolver("https://example.org/episode.mp4"));
        assertFalse(DownloadTaskManager.needsResolver("https://example.org/index.m3u8"));
    }

    @Test public void missingAddressesAndSessionProxiesStillRequireResolution() {
        assertTrue(DownloadTaskManager.needsResolver(null));
        assertTrue(DownloadTaskManager.needsResolver(""));
        assertTrue(DownloadTaskManager.needsResolver("http://127.0.0.1:9978/proxy?do=test"));
        assertTrue(DownloadTaskManager.needsResolver("https://localhost:9978/proxy"));
    }
}
