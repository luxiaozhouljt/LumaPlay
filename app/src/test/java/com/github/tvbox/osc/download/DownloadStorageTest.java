package com.github.tvbox.osc.download;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;

import static org.junit.Assert.*;

public class DownloadStorageTest {
    @Rule public final TemporaryFolder temp = new TemporaryFolder();

    @Test public void acceptsOnlyPathsInsideOfflineDirectory() throws IOException {
        File base = temp.newFolder("offline");
        assertTrue(DownloadStorage.isChild(base, new File(base, "series/episode/video.mp4")));
        assertFalse(DownloadStorage.isChild(base, base));
        assertFalse(DownloadStorage.isChild(base, new File(base, "../offline-old/data")));
        assertFalse(DownloadStorage.isChild(base, new File(base, "series/../../settings")));
        assertFalse(DownloadStorage.isChild(base, new File("relative")));
    }

    @Test public void playlistNamesCannotSelectParentDirectories() {
        assertEquals("unknown", DownloadStorage.sanitize(" .. "));
        assertEquals("unknown", DownloadStorage.sanitize("."));
        assertEquals("线路_1", DownloadStorage.sanitize("线路/1"));
    }

    @Test public void internalFallbackSurvivesExternalRemount() throws IOException {
        File internal = temp.newFolder("internal");
        File external = temp.newFolder("external");
        File root = new File(internal, "offline");
        File video = new File(root, "episode/video.mp4");
        assertEquals(root, DownloadStorage.offlineRoot(video, false, internal, null));
        assertEquals(root, DownloadStorage.offlineRoot(video, false, internal, external));
        assertNull(DownloadStorage.offlineRoot(root, false, internal, external));
        assertNull(DownloadStorage.offlineRoot(new File(external, "offline/movie"), false, internal, null));
        assertNull(DownloadStorage.offlineRoot(new File(internal, "settings"), true, internal, external));
    }
}
