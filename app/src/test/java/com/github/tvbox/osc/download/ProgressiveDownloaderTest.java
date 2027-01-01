package com.github.tvbox.osc.download;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

import okhttp3.Headers;
import okhttp3.OkHttpClient;
import okhttp3.Protocol;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;

import static org.junit.Assert.*;

public class ProgressiveDownloaderTest {
    @Rule public final TemporaryFolder temp = new TemporaryFolder();
    private static final String URL = "https://media.example/movie.mp4?token=private-token";
    private static final String A = "\"edition-A\"";
    private static final String B = "\"edition-B\"";
    private static final String DATE = "Wed, 21 Oct 2015 07:28:00 GMT";
    private final List<Request> requests = new ArrayList<>();
    private final List<Response.Builder> replies = new ArrayList<>();

    private File target() {
        return new File(temp.getRoot(), "source.mp4");
    }

    private Response.Builder reply(int code, byte[] bytes) {
        Response.Builder builder = new Response.Builder().code(code).message("fixture")
                .protocol(Protocol.HTTP_1_1).body(ResponseBody.create(null, bytes));
        replies.add(builder);
        return builder;
    }

    private ProgressiveDownloader.Result run(boolean pause) {
        OkHttpClient client = new OkHttpClient.Builder().addInterceptor(chain -> {
            Request request = chain.request();
            assertEquals("identity", request.header("Accept-Encoding"));
            assertFalse("Unexpected extra request", replies.isEmpty());
            requests.add(request);
            return replies.remove(0).request(request).build();
        }).build();
        Map<String, String> headers = new HashMap<>();
        headers.put("range", "bytes=99-");
        headers.put("If-Range", "untrusted");
        headers.put("Accept-Encoding", "gzip");
        AtomicBoolean stopped = new AtomicBoolean();
        return ProgressiveDownloader.download(client, URL, headers, target(), stopped::get,
                (bytes, total) -> stopped.set(pause));
    }

    private void seed(byte[] bytes, long total) throws IOException {
        Files.write(target().toPath(), bytes);
        ResumeMetadata.from(Headers.of("ETag", A), total).write(target());
    }

    private void complete(byte[] expected) throws IOException {
        ProgressiveDownloader.Result result = run(false);
        assertTrue(result.errMsg, result.success);
        assertEquals(expected.length, result.totalBytes);
        assertArrayEquals(expected, Files.readAllBytes(target().toPath()));
        assertFalse(ResumeMetadata.file(target()).exists());
        assertTrue(replies.isEmpty());
    }

    @Test public void pausedFileResumesAfterClientRecreationUsingStrongTag() throws IOException {
        byte[] video = new byte[160000];
        for (int i = 0; i < video.length; ++i) video[i] = (byte) (i % 127);
        reply(200, video).header("ETag", A).header("Last-Modified", DATE);
        assertTrue(run(true).paused);
        assertNull(requests.get(0).header("Range"));
        assertNull(requests.get(0).header("If-Range"));
        int offset = (int) target().length();
        assertTrue(offset > 0 && offset < video.length);
        byte[] meta = Files.readAllBytes(ResumeMetadata.file(target()).toPath());
        assertFalse(new String(meta, StandardCharsets.UTF_8).contains("private-token"));
        reply(206, Arrays.copyOfRange(video, offset, video.length)).header("ETag", A)
                .header("Content-Range", "bytes " + offset + "-159999/160000");
        complete(video);
        assertEquals("bytes=" + offset + "-", requests.get(1).header("Range"));
        assertEquals(A, requests.get(1).header("If-Range"));
    }

    @Test public void weakTagFallsBackToDateAndHandlesLimitedRanges() throws IOException {
        reply(206, new byte[]{1, 2}).header("Content-Range", "bytes 0-1/4")
                .header("ETag", "W/" + A).header("Last-Modified", DATE);
        reply(206, new byte[]{3, 4}).header("Content-Range", "bytes 2-3/4")
                .header("Last-Modified", DATE);
        complete(new byte[]{1, 2, 3, 4});
        assertEquals(DATE, requests.get(1).header("If-Range"));
    }

    @Test public void equalLengthChangedTagRequiresFullReplacement() throws IOException {
        seed(new byte[]{1, 2}, 4);
        reply(206, new byte[]{7, 8}).header("Content-Range", "bytes 2-3/4").header("ETag", B);
        byte[] replacement = {5, 6, 7, 8};
        reply(200, replacement).header("ETag", B);
        complete(replacement);
        assertNull(requests.get(1).header("Range"));
        assertNull(requests.get(1).header("If-Range"));
    }

    @Test public void rangeIgnoredReplacesInsteadOfAppending() throws IOException {
        seed(new byte[]{1, 2}, 4);
        byte[] replacement = {5, 6, 7, 8};
        reply(200, replacement);
        complete(replacement);
        assertEquals(1, requests.size());
    }

    @Test public void onlyValidatedCompleteFileAccepts416() throws IOException {
        byte[] video = {1, 2, 3, 4};
        seed(video, video.length);
        reply(416, new byte[0]).header("Content-Range", "bytes */4").header("ETag", A);
        complete(video);
        seed(video, video.length);
        reply(416, new byte[0]).header("Content-Range", "bytes */4").header("ETag", B);
        byte[] replacement = {5, 6, 7, 8};
        reply(200, replacement);
        complete(replacement);
        assertNull(requests.get(2).header("Range"));
    }

    @Test public void badRangeAndFailedFallbackKeepOldBytes() throws IOException {
        byte[] old = {1, 2};
        seed(old, 4);
        reply(206, new byte[]{3, 4}).header("Content-Range", "bytes 2-3/5").header("ETag", A);
        reply(200, "<html>denied".getBytes(StandardCharsets.UTF_8));
        assertFalse(run(false).success);
        assertEquals(2, requests.size());
        assertArrayEquals(old, Files.readAllBytes(target().toPath()));
        assertEquals(A, ResumeMetadata.read(target()).ifRange());
    }

    @Test public void compressedPartialNeverAppended() throws IOException {
        byte[] old = {1, 2};
        seed(old, 4);
        reply(206, new byte[]{3, 4}).header("Content-Encoding", "gzip")
                .header("Content-Range", "bytes 2-3/4").header("ETag", A);
        assertFalse(run(false).success);
        assertArrayEquals(old, Files.readAllBytes(target().toPath()));
    }

    @Test public void legacyTaskChecksOnlyTailThenAppendsWithoutDuplicating() throws IOException {
        byte[] video = new byte[9000];
        Arrays.fill(video, (byte) 7);
        Files.write(target().toPath(), Arrays.copyOf(video, 8192));
        reply(206, Arrays.copyOfRange(video, 4096, 9000)).header("Content-Range", "bytes 4096-8999/9000");
        complete(video);
        assertEquals("bytes=4096-", requests.get(0).header("Range"));
        assertNull(requests.get(0).header("If-Range"));
    }

    @Test public void legacyTaskWithDifferentTailIsNotSpliced() throws IOException {
        Files.write(target().toPath(), new byte[]{1, 2});
        byte[] replacement = {5, 6, 7, 8};
        reply(206, replacement).header("Content-Range", "bytes 0-3/4");
        reply(200, replacement);
        complete(replacement);
        assertNull(requests.get(1).header("Range"));
    }
}
