package com.github.tvbox.osc.download;

import android.content.Context;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStreamReader;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/** Exercises the production OkHttp path without adding any tasks to the user's download queue. */
final class ProgressiveResumeCheck {
    private static final int PREFIX = 8192;
    private static final String ETAG = "\"offline-A\"";
    private static final String REPLACEMENT = "\"offline-B\"";

    private enum Reply {
        CUT, UNAVAILABLE, RESUME, CHANGED, WRONG_OFFSET, IGNORE_RANGE, RESTART
    }

    private final ServerSocket server;
    private final ExecutorService client;
    private final byte[] original;
    private final byte[] changed;

    static void run(Context app, byte[] sample) throws Exception {
        check(sample.length > PREFIX + 1, "Sample too small to interrupt");
        File directory = new File(app.getCacheDir(), "resume-" + UUID.randomUUID());
        check(directory.mkdir(), "Cannot create an isolated resume directory");
        ExecutorService client = Executors.newSingleThreadExecutor();
        try (ServerSocket server = new ServerSocket(0, 2, InetAddress.getByName("::1"))) {
            server.setSoTimeout(5000);
            ProgressiveResumeCheck test = new ProgressiveResumeCheck(server, client, sample);
            test.scenario(new File(directory, "stable.mp4"), Reply.RESUME);
            test.scenario(new File(directory, "changed.mp4"), Reply.CHANGED, Reply.RESTART);
            test.scenario(new File(directory, "wrong.mp4"), Reply.WRONG_OFFSET, Reply.RESTART);
            test.scenario(new File(directory, "ignored.mp4"), Reply.IGNORE_RANGE);
        } finally {
            client.shutdownNow();
            check(client.awaitTermination(5, TimeUnit.SECONDS), "Resume check client did not stop");
            // Only flat files created inside the unique directory owned by this check.
            File[] files = directory.listFiles();
            check(files != null, "Resume test directory inaccessible");
            for (File file : files) check(file.isFile() && file.delete(), "Could not remove resume test file");
            check(directory.delete(), "Could not remove resume test directory");
        }
    }

    private ProgressiveResumeCheck(ServerSocket server, ExecutorService client, byte[] sample) {
        this.server = server;
        this.client = client;
        original = sample;
        // Same length, distinct bytes on both sides of the breakpoint. A hybrid cannot pass.
        changed = sample.clone();
        changed[PREFIX / 2] ^= 1;
        changed[PREFIX + 1] ^= 1;
    }

    private void scenario(File target, Reply... recovery) throws Exception {
        interrupted(target, Reply.CUT);
        if (recovery[0] == Reply.RESUME) interrupted(target, Reply.UNAVAILABLE);
        ProgressiveDownloader.Result result = request(target, recovery);
        byte[] expected = recovery[0] == Reply.RESUME ? original : changed;
        check(result.success && result.totalBytes == expected.length
                && target.getAbsolutePath().equals(result.localFilePath)
                && Arrays.equals(expected, OfflineDownloadCheck.bytes(new FileInputStream(target))),
                "Incorrect recovered file: " + target.getName());
        check(!checkpoint(target).exists(), "Completed file retained its checkpoint");
    }

    private void interrupted(File target, Reply reply) throws Exception {
        ProgressiveDownloader.Result result = request(target, reply);
        check(!result.success && !result.paused && !result.cancelled && !result.playlistContent
                        && result.errMsg != null, "Expected a recoverable HTTP failure: " + reply);
        check(checkpoint(target).length() > 0 && target.length() == PREFIX
                && Arrays.equals(Arrays.copyOf(original, PREFIX),
                        OfflineDownloadCheck.bytes(new FileInputStream(target))),
                "Lost or changed the partial file: " + reply);
    }

    private static File checkpoint(File target) {
        return new File(target.getParentFile(), target.getName() + ".resume");
    }

    private ProgressiveDownloader.Result request(File target, Reply... script) throws Exception {
        String path = "/" + target.getName();
        String url = "http://[::1]:" + server.getLocalPort() + path;
        Future<ProgressiveDownloader.Result> result = client.submit(() ->
                ProgressiveDownloader.download(url, Collections.emptyMap(), target,
                        () -> Thread.currentThread().isInterrupted(), null));
        for (Reply reply : script) {
            try (Socket socket = server.accept()) {
                socket.setSoTimeout(4000);
                expectRequest(socket, path, reply);
                respond(socket, reply);
            }
        }
        return result.get(5, TimeUnit.SECONDS);
    }

    private static void expectRequest(Socket socket, String path, Reply reply) throws Exception {
        BufferedReader in = new BufferedReader(new InputStreamReader(
                socket.getInputStream(), StandardCharsets.US_ASCII));
        check(("GET " + path + " HTTP/1.1").equals(in.readLine()), "Unexpected local request");
        Map<String, String> headers = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        while (true) {
            String line = in.readLine();
            check(line != null, "Incomplete request headers");
            if (line.isEmpty()) break;
            int separator = line.indexOf(':');
            check(separator > 0, "Invalid request header");
            String key = line.substring(0, separator);
            String old = headers.put(key, line.substring(separator + 1).trim());
            if ("Range".equalsIgnoreCase(key) || "If-Range".equalsIgnoreCase(key)) {
                check(old == null, "Duplicate range header");
            }
        }
        check("identity".equalsIgnoreCase(headers.get("Accept-Encoding")), "Expected identity encoding");
        if (reply == Reply.CUT || reply == Reply.RESTART) {
            check(!headers.containsKey("Range") && !headers.containsKey("If-Range"),
                    "Expected an unconditional full request: " + reply);
        } else {
            check(("bytes=" + PREFIX + "-").equals(headers.get("Range"))
                    && ETAG.equals(headers.get("If-Range")), "Wrong Range or If-Range: " + reply);
        }
    }

    private void respond(Socket socket, Reply reply) throws Exception {
        boolean partial = reply == Reply.RESUME || reply == Reply.CHANGED || reply == Reply.WRONG_OFFSET;
        boolean failed = reply == Reply.UNAVAILABLE;
        boolean old = reply == Reply.CUT || reply == Reply.RESUME || reply == Reply.WRONG_OFFSET;
        byte[] body = old ? original : changed;
        int start = partial ? (reply == Reply.WRONG_OFFSET ? PREFIX - 1 : PREFIX) : 0;
        int length = failed ? 0 : body.length - start;
        String status = failed ? "503 Service Unavailable" : partial ? "206 Partial Content" : "200 OK";
        String headers = "HTTP/1.1 " + status + "\r\nConnection: close\r\nContent-Length: " + length
                + "\r\nContent-Type: video/mp4\r\nAccept-Ranges: bytes\r\n"
                + (failed ? "Retry-After: 60\r\n" : "ETag: " + (old ? ETAG : REPLACEMENT) + "\r\n")
                + (partial ? "Content-Range: bytes " + start + "-" + (body.length - 1)
                    + "/" + body.length + "\r\n" : "") + "\r\n";
        ByteArrayOutputStream response = new ByteArrayOutputStream();
        response.write(headers.getBytes(StandardCharsets.US_ASCII));
        // CUT declares the full length then closes the real TCP connection after the first block.
        response.write(body, start, reply == Reply.CUT ? PREFIX : length);
        socket.getOutputStream().write(response.toByteArray());
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
