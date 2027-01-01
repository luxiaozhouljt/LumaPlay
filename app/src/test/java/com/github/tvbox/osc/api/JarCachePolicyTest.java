package com.github.tvbox.osc.api;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Random;

import static com.github.tvbox.osc.api.JarCachePolicy.canReuse;
import static org.junit.Assert.*;

public class JarCachePolicyTest {
    private static final long DAY = 86_400_000L;
    private static final long NOW = 3 * DAY;

    @Rule public final TemporaryFolder temp = new TemporaryFolder();

    private File jarAt(long time) throws IOException {
        File jar = temp.newFile();
        Files.write(jar.toPath(), new byte[]{97, 98, 99});
        return new File(jar.getPath()) {
            @Override public long lastModified() { return time; }
            @Override public boolean canWrite() { return false; }
        };
    }

    @Test public void invalidFilesNeverHit() throws IOException {
        File writable = temp.newFile();
        Files.write(writable.toPath(), new byte[]{97, 98, 99});
        assertFalse(canReuse(writable, true, "900150983cd24fb0d6963f7d28e17f72", NOW));
        assertFalse(canReuse(temp.getRoot(), true, "", NOW));
        assertFalse(canReuse(new File(temp.getRoot(), "missing"), true, "", NOW));
        assertFalse(canReuse(temp.newFile(), true, "d41d8cd98f00b204e9800998ecf8427e", NOW));
    }

    @Test public void writableLegacyCacheIsReplacedOnlyAfterValidation() throws IOException {
        File cache = temp.newFile();
        byte[] initial = {1, 2};
        Files.write(cache.toPath(), initial);
        byte[] data = {97, 98, 99};
        assertThrows(IOException.class, () -> JarCachePolicy.stage(cache,
                new ByteArrayInputStream(data), "bad"));
        assertThrows(IOException.class, () -> JarCachePolicy.stage(cache,
                new ByteArrayInputStream(new byte[0]), ""));
        assertArrayEquals(initial, Files.readAllBytes(cache.toPath()));
        assertEquals(1, temp.getRoot().list().length);
        File ready = JarCachePolicy.stage(cache, new ByteArrayInputStream(data),
                "900150983cd24fb0d6963f7d28e17f72");
        try {
            assertArrayEquals(data, Files.readAllBytes(ready.toPath()));
            if (File.separatorChar == '\\') {
                assertTrue(Files.readAttributes(ready.toPath(),
                        java.nio.file.attribute.DosFileAttributes.class).isReadOnly());
            } else {
                assertFalse(Files.getPosixFilePermissions(ready.toPath()).contains(
                        java.nio.file.attribute.PosixFilePermission.OWNER_WRITE));
            }
        } finally {
            JarCachePolicy.discard(ready);
        }
    }

    @Test public void interruptedDownloadRemovesTemporaryFile() throws IOException {
        File cache = temp.newFile();
        assertThrows(IOException.class, () -> JarCachePolicy.stage(cache, new java.io.InputStream() {
            @Override public int read() throws IOException { throw new IOException("offline"); }
        }, ""));
        assertEquals(1, temp.getRoot().list().length);
    }

    @Test public void digestOverridesBothTimeAndExplicitReuse() throws IOException {
        assertTrue(canReuse(jarAt(1), false, "900150983CD24FB0D6963F7D28E17F72", NOW));
        assertFalse(canReuse(jarAt(NOW), true, "bad", NOW));
        assertTrue(canReuse(jarAt(1), true, "", NOW));
    }

    @Test public void ordinaryReuseExpiresAtOneDayAndRejectsClockSkew() throws IOException {
        assertTrue(canReuse(jarAt(NOW), false, "", NOW));
        assertTrue(canReuse(jarAt(NOW - DAY + 1), false, "", NOW));
        assertFalse(canReuse(jarAt(NOW - DAY), false, "", NOW));
        assertFalse(canReuse(jarAt(NOW + 1), false, "", NOW));
        assertFalse(canReuse(jarAt(Long.MIN_VALUE), false, "", NOW));
        assertFalse(canReuse(jarAt(0), false, "", 1));
    }

    @Test public void clockChangesDoNotExtendOrdinaryReuse() throws IOException {
        File jar = jarAt(NOW);
        Random random = new Random(319);
        for (int i = 0; i < 10_000; i++) {
            long now = random.nextInt(500_000_000);
            assertEquals("now=" + now, now >= NOW && now < NOW + DAY, canReuse(jar, false, "", now));
        }
    }
}
