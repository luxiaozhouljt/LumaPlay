package com.github.tvbox.osc.server;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.Proxy;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;

public class RemoteServerTest {
    @Rule public final TemporaryFolder temp = new TemporaryFolder();
    private RemoteServer server;
    private File root;

    @Before public void start() throws IOException {
        root = temp.newFolder("storage");
        server = new RemoteServer(0, root);
        server.start();
    }

    @After public void stop() {
        server.stop();
    }

    @Test public void loopbackOnlyWithNoWebConsoleOrManagementHandlers() throws IOException {
        assertEquals("127.0.0.1", server.getHostname());
        String base = server.getLoadAddress();
        check("GET", base, 404, null);
        check("GET", base + "index.html", 404, null);
        for (String route : new String[]{"action", "upload", "newFolder", "delFile", "delFolder"}) {
            check("POST", base + route, 405, null);
        }
    }

    @Test public void localFilesNeedCurrentAddressAndStayInsideStorage() throws IOException {
        Files.write(new File(root, "config.json").toPath(), "{}".getBytes(StandardCharsets.UTF_8));
        temp.newFile("other.json");
        String base = server.getFileAddress();
        check("GET", base + "config.json", 200, "{}");
        check("GET", base, 404, null);
        check("GET", base + "..%2Fother.json", 404, null);
        check("GET", server.getLoadAddress() + "file/config.json", 404, null);

        String previousPath = new URL(base).getPath();
        server.stop();
        server = new RemoteServer(0, root);
        server.start();
        assertNotEquals(previousPath, new URL(server.getFileAddress()).getPath());
        check("GET", server.getLoadAddress() + previousPath.substring(1) + "config.json", 404, null);
        check("GET", server.getFileAddress() + "config.json", 200, "{}");
    }

    @Test public void playbackRoutesRemainAvailable() throws IOException {
        String base = server.getLoadAddress();
        check("GET", base + "proxy", 400, null);
        check("GET", base + "dns-query", 400, null);
        check("GET", base + "m3u8", 404, null);
        String first = server.publishPlaylist("#EXTM3U\n");
        check("GET", first, 200, "#EXTM3U");
        String next = server.publishPlaylist("#EXTM3U\n");
        check("GET", first, 404, null);
        check("GET", next, 200, "#EXTM3U");
        check("GET", base + "m3u8", 404, null);
    }

    private void check(String method, String url, int expected, String line) throws IOException {
        HttpURLConnection request = (HttpURLConnection) new URL(url).openConnection(Proxy.NO_PROXY);
        request.setConnectTimeout(2000);
        request.setReadTimeout(2000);
        request.setRequestMethod(method);
        try {
            assertEquals(expected, request.getResponseCode());
            if (line != null) {
                try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                        request.getInputStream(), StandardCharsets.UTF_8))) {
                    assertEquals(line, reader.readLine());
                }
            }
        } finally {
            request.disconnect();
        }
    }
}
