package com.github.tvbox.osc.api;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static com.github.tvbox.osc.api.ApiConfig.ConfigLoadMode.*;
import static org.junit.Assert.*;

public class ConfigCacheTest {
    private static final String SITE = "{\"sites\":[{\"key\":\"a\",\"api\":\"x\"}]}";

    @Test public void localConfigUsesCurrentFileAddressForRelativeAndCachedPaths() {
        String root = "http://127.0.0.1:41999/current/file/";
        String input = "[\"./site.js\",\"clan://lib/common.js\",\"clan://localhost/lib/index.js\","
                + "\"http://127.0.0.1:9978/file/old.jar\",\"https://example.org/file/lives\"]";
        assertEquals("[\"" + root + "Download/site.js\",\"" + root + "lib/common.js\",\""
                        + root + "lib/index.js\",\"" + root + "old.jar\",\"https://example.org/file/lives\"]",
                ApiConfig.resolveLocalConfig(root + "Download/config.json", input));
    }

    @Test public void coldStartAppliesCacheBeforeSchedulingRefresh() {
        List<String> events = new ArrayList<>();
        assertTrue(CACHE_AND_REFRESH.tryCache(() -> events.add("apply"), () -> events.add("queue")));
        assertEquals(Arrays.asList("apply", "queue"), events);
        assertFalse(CACHE_AND_REFRESH.tryCache(() -> false, () -> fail("miss queued twice")));
        assertTrue(PREFER_CACHE.tryCache(() -> true, () -> fail("unexpected refresh")));
    }

    @Test public void manualRefreshPreservesAlreadyLoadedSubscriptionOnFailure() {
        assertFalse(REFRESH.tryCache(() -> { throw new AssertionError(); }, () -> fail("queued")));
        assertFalse(REFRESH.restoreOnFailure("a", "a"));
        assertTrue(REFRESH.restoreOnFailure("a", null));
        assertTrue(REFRESH.restoreOnFailure("a", "b"));
        assertFalse(CACHE_AND_REFRESH.restoreOnFailure("a", null));
    }

    @Test public void quietRefreshRequiresChangedUsableContent() throws Exception {
        assertFalse(ApiConfig.shouldUpdateCache(SITE, "  " + SITE + "\n"));
        assertFalse(ApiConfig.shouldUpdateCache(SITE, ""));
        assertTrue(ApiConfig.shouldUpdateCache(null, SITE));
        assertTrue(ApiConfig.shouldUpdateCache(SITE, "{\"lives\":[{\"url\":\"https://example.org/live\"}]}"));
        assertThrows(IllegalArgumentException.class, () -> ApiConfig.shouldUpdateCache(SITE, "{\"sites\":[]}"));
        assertThrows(IllegalArgumentException.class, () -> ApiConfig.shouldUpdateCache(SITE, SITE + "{}"));
    }
}
