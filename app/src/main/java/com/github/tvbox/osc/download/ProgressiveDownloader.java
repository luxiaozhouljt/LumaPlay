package com.github.tvbox.osc.download;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.util.Arrays;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

/**
 * 渐进式(mp4/mkv/ts/flv 等)单文件下载器,支持 Range 断点续传。
 */
public class ProgressiveDownloader {

    public interface AbortChecker {
        boolean shouldAbort();
    }

    public interface ProgressListener {
        void onProgress(long downloadedBytes, long totalBytes);
    }

    public static class Result {
        public boolean success;
        public boolean paused;
        public boolean cancelled;
        /** 服务端返回的范围与本地文件不一致时从头重试一次。 */
        private boolean restart;
        private long nextOffset;
        private ResumeMetadata metadata;
        /** 内容实为 m3u8 播放列表(URL 不带 .m3u8 的伪装直链),由上层转 HLS 流水线 */
        public boolean playlistContent;
        public String errMsg;
        public String localFilePath;
        public long totalBytes;
    }

    private static final Pattern PARTIAL = Pattern.compile("bytes +([0-9]+)-([0-9]+)/([0-9]+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern UNSATISFIED = Pattern.compile("bytes +[*]/([0-9]+)", Pattern.CASE_INSENSITIVE);
    private static final String DEFAULT_UA = "Mozilla/5.0 (Linux; Android 11) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36";

    /**
     * @param target 目标文件(续传时若存在则从文件尾部继续)
     */
    public static Result download(String url, Map<String, String> headers, File target,
                                  AbortChecker abort, ProgressListener listener) {
        return download(DownloadHttp.client(), url, headers, target, abort, listener);
    }

    static Result download(OkHttpClient client, String url, Map<String, String> headers, File target,
                           AbortChecker abort, ProgressListener listener) {
        long downloaded = target.length();
        ResumeMetadata meta = downloaded > 0 ? ResumeMetadata.read(target) : ResumeMetadata.EMPTY;
        if (meta == null || (meta.total > 0 && downloaded > meta.total)) {
            downloaded = 0;
            meta = ResumeMetadata.EMPTY;
        }
        // 老任务和无校验头的源，在续传时抽查断点前最多 4 KiB，避免从头下载。
        int overlap = meta.ifRange() == null ? (int) Math.min(downloaded, 4096) : 0;
        boolean restarted = false;
        while (!abort.shouldAbort()) {
            Result result = downloadOnce(client, url, headers, target, abort, listener, downloaded, meta, overlap);
            if (result.restart && downloaded > 0 && !restarted) {
                // 只有新的完整响应通过内容检查后才允许覆盖旧断点。
                restarted = true;
                downloaded = 0;
                meta = ResumeMetadata.EMPTY;
            } else if (result.nextOffset > 0) {
                downloaded = result.nextOffset;
                meta = result.metadata;
            } else {
                if (result.success || result.playlistContent) ResumeMetadata.file(target).delete();
                return result;
            }
            overlap = 0;
        }
        Result paused = new Result();
        paused.paused = true;
        paused.totalBytes = Math.max(meta.total, target.length());
        return paused;
    }

    private static Result downloadOnce(OkHttpClient client, String url, Map<String, String> headers, File target,
                                       AbortChecker abort, ProgressListener listener, long downloaded,
                                       ResumeMetadata meta, int overlap) {
        Result result = new Result();
        try {
            Request.Builder builder = new Request.Builder().url(url).header("User-Agent", DEFAULT_UA);
            if (headers != null) headers.forEach(builder::header);
            builder.removeHeader("Range").removeHeader("If-Range").header("Accept-Encoding", "identity");
            long requested = downloaded - overlap;
            if (downloaded > 0) {
                builder.header("Range", "bytes=" + requested + "-");
                if (meta.ifRange() != null) builder.header("If-Range", meta.ifRange());
            }
            try (Response response = client.newCall(builder.build()).execute()) {
                String range = response.header("Content-Range", "").trim();
                long total;
                long end;
                if (response.code() == 416) {
                    Matcher m = UNSATISFIED.matcher(range);
                    total = m.matches() ? Long.parseLong(m.group(1)) : -1;
                    if (total <= 0 || requested != total || target.length() != total
                            || meta.ifRange() == null || !meta.matches(response.headers(), total))
                        return invalidRange();
                    result.success = true;
                    result.totalBytes = total;
                    result.localFilePath = target.getAbsolutePath();
                    return result;
                }
                if ((response.code() != 200 && response.code() != 206) || response.body() == null) {
                    result.errMsg = "下载请求失败: HTTP " + response.code();
                    return result;
                }
                if (!"identity".equalsIgnoreCase(response.header("Content-Encoding", "identity"))) {
                    result.errMsg = "服务器未返回原始视频字节";
                    return result;
                }
                long length = response.body().contentLength();
                if (response.code() == 206) {
                    Matcher m = PARTIAL.matcher(range);
                    if (!m.matches()) return invalidRange();
                    long start = Long.parseLong(m.group(1));
                    long last = Long.parseLong(m.group(2));
                    total = Long.parseLong(m.group(3));
                    if (start != requested || last < start || last >= total || total < downloaded
                            || !meta.matches(response.headers(), total)
                            || (length >= 0 && length != last - start + 1)) return invalidRange();
                    end = last + 1;
                    if (downloaded > 0 && (contentTypeMpegurl(response)
                            || response.header("Content-Type", "").startsWith("text/html"))) return invalidRange();
                    if (overlap > 0) {
                        int size = (int) Math.min(overlap, end - start);
                        byte[] previous = new byte[size];
                        try (RandomAccessFile local = new RandomAccessFile(target, "r")) {
                            local.seek(start);
                            local.readFully(previous);
                        }
                        if (!Arrays.equals(previous, readUpTo(response.body().byteStream(), size))) {
                            return invalidRange();
                        }
                        // 服务端可能限制单次响应长度，验证过重叠段后再请求本地文件末尾。
                        if (end < downloaded) {
                            result.nextOffset = downloaded;
                            result.metadata = meta;
                            return result;
                        }
                    }
                } else {
                    if (!range.isEmpty()) return invalidRange();
                    // 不支持续传时，确认响应是视频后再覆盖旧文件。
                    downloaded = 0;
                    end = total = length;
                }
                return writeResponse(response, target, abort, listener, downloaded, end, total,
                        downloaded == 0 || meta.ifRange() == null || meta.total < 0);
            }
        } catch (Exception e) {
            if (abort.shouldAbort()) {
                result.paused = true;
                result.totalBytes = target.length();
                result.localFilePath = target.getAbsolutePath();
            } else {
                result.errMsg = "下载异常，请检查网络或重新解析视频地址";
            }
            return result;
        }
    }

    private static Result invalidRange() {
        Result result = new Result();
        result.restart = true;
        result.errMsg = "服务器返回的下载范围与文件不符";
        return result;
    }

    private static Result writeResponse(Response response, File target, AbortChecker abort,
                                        ProgressListener listener, long downloaded, long end, long totalBytes,
                                        boolean saveMetadata) throws IOException {
        Result result = new Result();
        InputStream is = response.body().byteStream();
        boolean resume = downloaded > 0;
        if (resume && target.length() != downloaded) return invalidRange();
        byte[] sniff = null;
        if (!resume) {
            // 先识别播放列表和网页，避免覆盖已下载的有效数据。
            sniff = readUpTo(is, 16);
            if (sniff == null) {
                result.errMsg = "下载内容为空(0字节)";
                return result;
            }
            if (ContentSniff.isM3u8(sniff) || contentTypeMpegurl(response)) {
                result.playlistContent = true;
                return result;
            }
            if (ContentSniff.isHtml(sniff)) {
                result.errMsg = "源返回的是网页,不是视频文件";
                return result;
            }
            if (end >= 0 && sniff.length > end) return invalidRange();
        }

        if (abort.shouldAbort()) {
            result.paused = true;
            result.totalBytes = Math.max(target.length(), totalBytes);
            return result;
        }
        result.metadata = ResumeMetadata.from(response.headers(), totalBytes);
        try (FileOutputStream out = new FileOutputStream(target, resume)) {
            // 先截断旧版本，再记录新版校验值，最后才写入首批新字节。
            if (saveMetadata) result.metadata.write(target);
            if (sniff != null) {
                out.write(sniff);
                downloaded = sniff.length;
            }
            byte[] buf = new byte[64 * 1024];
            long lastNotify = 0;
            int len;
            while ((len = is.read(buf)) != -1) {
                if (abort.shouldAbort()) {
                    result.paused = true;
                    result.totalBytes = Math.max(totalBytes, downloaded);
                    result.localFilePath = target.getAbsolutePath();
                    return result;
                }
                if (end >= 0 && len > end - downloaded) return invalidRange();
                out.write(buf, 0, len);
                downloaded += len;
                long now = System.currentTimeMillis();
                if (listener != null && now - lastNotify > 500) {
                    lastNotify = now;
                    listener.onProgress(downloaded, totalBytes);
                }
            }
        }
        if (downloaded <= 0 || downloaded != target.length() || (end >= 0 && downloaded != end)) {
            result.errMsg = "下载不完整 (" + downloaded + "/" + totalBytes + ")";
            return result;
        }
        // 部分服务器限制每次返回的字节数。只有本段完整、总大小一致时才继续下一段。
        if (totalBytes > 0 && downloaded < totalBytes) {
            result.nextOffset = downloaded;
            result.totalBytes = totalBytes;
            return result;
        }
        result.success = true;
        result.totalBytes = downloaded;
        result.localFilePath = target.getAbsolutePath();
        return result;
    }

    /** 读流头部(最多 max 字节),读不到任何字节返回 null */
    private static byte[] readUpTo(InputStream is, int max) throws IOException {
        byte[] buf = new byte[max];
        int off = 0;
        while (off < max) {
            int n = is.read(buf, off, max - off);
            if (n < 0) break;
            off += n;
        }
        return off == 0 ? null : java.util.Arrays.copyOf(buf, off);
    }

    /** Content-Type 是否为 m3u8 播放列表 */
    private static boolean contentTypeMpegurl(Response response) {
        String ct = response.header("Content-Type");
        return ct != null && ct.toLowerCase().contains("mpegurl");
    }

    /** 从地址推断文件扩展名(默认 mp4) */
    public static String guessExt(String url) {
        try {
            String path = url.split("\\?")[0];
            int dot = path.lastIndexOf('.');
            int slash = path.lastIndexOf('/');
            if (dot > slash && dot >= 0 && dot < path.length() - 1) {
                String ext = path.substring(dot + 1).toLowerCase();
                if (ext.length() <= 5 && ext.matches("[a-z0-9]+")) return ext;
            }
        } catch (Throwable ignored) {
        }
        return "mp4";
    }
}
