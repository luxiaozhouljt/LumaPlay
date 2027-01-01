package com.github.tvbox.osc.download;

import android.app.ActivityManager;
import android.app.Instrumentation;
import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.media.MediaMetadataRetriever;
import android.os.SystemClock;

import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.LifecycleEventObserver;

import com.github.tvbox.osc.api.ApiConfig;
import com.github.tvbox.osc.cache.DownloadEpisode;
import com.github.tvbox.osc.cache.RoomDataManger;
import com.github.tvbox.osc.service.DownloadService;
import com.github.tvbox.osc.ui.activity.MainActivity;
import com.github.tvbox.osc.util.HawkConfig;
import com.orhanobut.hawk.Hawk;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

/** 独立测试 APK 的工作线程入口。仅在空白调试包中运行，不注册组件，不改订阅和权限。 */
public final class OfflineDownloadCheck {
    private static final int PREFIX = 1024;
    private static final String ETAG = "\"queue-sample\"";

    private OfflineDownloadCheck() {}

    public static String run(Instrumentation instrumentation) throws Exception {
        Context app = instrumentation.getTargetContext();
        check("com.lumaplay.app.debug".equals(app.getPackageName())
                && (app.getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0,
                "A debuggable LumaPlay test installation is required");
        check(Hawk.get(HawkConfig.API_URL, "").isEmpty()
                && Hawk.get(HawkConfig.LIVE_URL, "").isEmpty()
                && Hawk.get(HawkConfig.SUBSCRIPTIONS, Collections.emptyList()).isEmpty()
                && RoomDataManger.getAllDownloadEpisodes().isEmpty(),
                "Use a dedicated empty emulator without subscriptions or downloads");
        String[] permissions = app.getPackageManager().getPackageInfo(
                app.getPackageName(), PackageManager.GET_PERMISSIONS).requestedPermissions;
        for (String permission : permissions) {
            check(!permission.endsWith("_EXTERNAL_STORAGE") && !permission.contains(".READ_MEDIA_"),
                    "Unexpected storage permission " + permission);
        }

        // ffmpeg -f lavfi -i testsrc2=size=192x108:rate=12:duration=2 -map_metadata -1
        //   -an -c:v libx264 -profile:v baseline -pix_fmt yuv420p -movflags +faststart offline-sample.mp4
        byte[] sample = bytes(instrumentation.getContext().getAssets().open("offline-sample.mp4"));
        String token = UUID.randomUUID().toString();
        MainActivity home = (MainActivity) instrumentation.startActivitySync(
                new Intent(app, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        DownloadTaskManager manager = DownloadTaskManager.get();
        try {
            checkStartupRecovery(app, manager, sample);
            checkQueuePause(app, manager, sample);
            // ::1 仅在设备内可达。127.0.0.1 在下载器内专用于会话代理，会强制重新解析。
            try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getByName("::1"))) {
                server.setSoTimeout(15000);
                enqueue(manager, server, token);
                try (Socket connection = server.accept()) {
                    serve(instrumentation, home, connection, token, sample);
                }
            }
            // 已关闭唯一的媒体来源，验证离线查找、文件内容及实际解码。
            DownloadEpisode done = completed(manager, token, sample);
            verifyFrame(done.localFilePath);
        } finally {
            try {
                cleanup(app, manager, token);
            } finally {
                instrumentation.runOnMainSync(home::finish);
            }
        }
        ProgressiveResumeCheck.run(app, sample);
        return "Activity stopped, DownloadService foreground, " + sample.length
                + " bytes matched, offline frame decoded, sample removed, no storage permissions"
                + ", resolved waiting sample connected without sources within 8s"
                + ", waiting pause isolated, active pause persisted " + PREFIX + "/" + sample.length
                + " bytes, queue resumed"
                + ", HTTP interruption, Range/If-Range, 503 recovery, changed ETag, invalid 206 and full 200 verified";
    }

    private static DownloadEpisode sampleTask(ServerSocket server, String token) {
        DownloadEpisode task = new DownloadEpisode();
        task.sourceKey = task.vodId = token;
        task.vodName = "Offline check";
        task.flag = task.episodeName = "sample";
        task.rawUrl = task.resolvedUrl = "http://[::1]:" + server.getLocalPort() + "/" + token + ".mp4";
        return task;
    }

    private static void enqueue(DownloadTaskManager manager, ServerSocket server, String token) {
        check(manager.enqueue(Collections.singletonList(sampleTask(server, token))) == 1, "Sample was not queued");
    }

    /** 直接预置上次进程留下的等待记录。这里不能调用 enqueue 或 resume 唤醒队列。 */
    private static void checkStartupRecovery(Context app, DownloadTaskManager manager, byte[] sample)
            throws Exception {
        check(ApiConfig.get().getSourceBeanList().isEmpty() && RoomDataManger.getAllDownloadEpisodes().isEmpty(),
                "Startup recovery requires an empty queue and no loaded sources");
        String token = UUID.randomUUID().toString();
        try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getByName("::1"))) {
            server.setSoTimeout(8000);
            DownloadEpisode task = sampleTask(server, token);
            task.rawUrl = token;
            task.status = DownloadEpisode.STATUS_WAITING;
            task.mediaType = DownloadEpisode.TYPE_PROGRESSIVE;
            task.createTime = task.updateTime = System.currentTimeMillis();
            RoomDataManger.insertDownloadEpisode(task);
            long start = SystemClock.elapsedRealtime();
            manager.recoverOnStart();
            try (Socket socket = server.accept()) {
                check(SystemClock.elapsedRealtime() - start <= 8000, "Startup recovery exceeded 8s");
                OutputStream out = beginSample(socket, token, sample, false, false);
                out.write(sample, PREFIX, sample.length - PREFIX);
                out.flush();
            }
            DownloadEpisode done = completed(manager, token, sample);
            check((done.errMsg == null || done.errMsg.isEmpty()) && ApiConfig.get().getSourceBeanList().isEmpty(),
                    "Startup recovery should not require a source or record a failure");
            verifyFrame(done.localFilePath);
        } catch (Exception | AssertionError failure) {
            throw queueFailure("Startup recovery " + queueState(manager, token), failure);
        } finally {
            cleanup(app, manager, token);
        }
    }

    private static String queueState(DownloadTaskManager manager, String token) {
        DownloadEpisode row = find(token);
        return "status=" + (row == null ? "missing" : row.status)
                + ", hasError=" + (row != null && row.errMsg != null && !row.errMsg.isEmpty())
                + ", pausedAll=" + manager.isPausedAll() + ", networkWait=" + manager.isWaitingForNetwork()
                + ", active=" + manager.hasActiveTasks() + ", busy=" + manager.isBusyForRestore();
    }

    // 保留失败行号和本测试的固定断言，不输出下载地址、文件路径或底层异常原文。
    private static AssertionError queueFailure(String state, Throwable failure) {
        StackTraceElement[] trace = failure.getStackTrace();
        boolean ownCheck = failure instanceof AssertionError && trace.length > 0
                && OfflineDownloadCheck.class.getName().equals(trace[0].getClassName())
                && "check".equals(trace[0].getMethodName());
        String reason = ownCheck ? failure.getMessage() : failure.getClass().getSimpleName();
        AssertionError report = new AssertionError(reason + " (" + state + ")");
        report.setStackTrace(trace);
        return report;
    }

    private static DownloadEpisode completed(DownloadTaskManager manager, String token, byte[] sample)
            throws Exception {
        await(() -> {
            DownloadEpisode item = find(token);
            return item != null && item.status == DownloadEpisode.STATUS_DONE && !manager.isBusyForRestore();
        }, "Download did not finish");
        DownloadEpisode done = RoomDataManger.getCompletedEpisode(token, token, "sample", 0);
        check(done != null && RoomDataManger.checkDownloadFile(done), "Offline lookup failed");
        check(done.totalBytes == sample.length && done.downloadedBytes == sample.length
                && Arrays.equals(sample, bytes(new FileInputStream(done.localFilePath))),
                "Offline bytes differ from sample");
        return done;
    }

    private static void cleanup(Context app, DownloadTaskManager manager, String token) {
        DownloadEpisode item = find(token);
        if (item == null) return;
        int id = item.getId();
        manager.cancel(id);
        await(() -> RoomDataManger.getDownloadEpisode(id) == null
                && (item.localDir == null || !new File(item.localDir).exists()),
                "Sample row or files remain after cancel");
        app.getSystemService(NotificationManager.class).cancel(200 + id);
    }

    /** 先让首集停在同一条连接上，再把第二集排入队列。全程在前台发起下载。 */
    private static void checkQueuePause(Context app, DownloadTaskManager manager, byte[] sample)
            throws Exception {
        String first = UUID.randomUUID().toString();
        String second = UUID.randomUUID().toString();
        try (ServerSocket server = new ServerSocket(0, 2, InetAddress.getByName("::1"))) {
            server.setSoTimeout(8000);
            enqueue(manager, server, first);
            int id;
            try (Socket socket = server.accept()) {
                OutputStream out = beginSample(socket, first, sample, false, false);
                enqueue(manager, server, second);
                DownloadEpisode waiting = find(second);
                check(waiting != null && waiting.status == DownloadEpisode.STATUS_WAITING,
                        "Second sample was not waiting");
                id = waiting.getId();
                manager.pause(id);
                await(() -> find(second).status == DownloadEpisode.STATUS_PAUSED, "Waiting pause failed");
                check(find(first).status == DownloadEpisode.STATUS_DOWNLOADING, "Waiting pause stopped first sample");
                out.write(sample, PREFIX, sample.length - PREFIX);
            }
            completed(manager, first, sample);
            DownloadEpisode held = find(second);
            check(held.status == DownloadEpisode.STATUS_PAUSED && held.downloadedBytes == 0
                    && held.localDir == null, "Waiting sample ran before explicit resume");

            manager.resume(id);
            try (Socket socket = server.accept()) {
                beginSample(socket, second, sample, true, false);
                manager.pause(id);
                // 连接保持打开，确保是暂停操作中断读取，而非服务器断开。
                await(() -> {
                    DownloadEpisode row = find(second);
                    return row != null && row.status == DownloadEpisode.STATUS_PAUSED
                            && row.downloadedBytes == PREFIX && row.totalBytes == sample.length
                            && row.localDir != null && new File(row.localDir, "source.mp4").length() == PREFIX
                            && !manager.isBusyForRestore();
                }, "Active pause did not persist both the partial and total lengths");
            }
            manager.resume(id);
            try (Socket socket = server.accept()) {
                beginSample(socket, second, sample, true, true);
            }
            completed(manager, second, sample);
        } catch (Exception | AssertionError failure) {
            throw queueFailure("Queue pause, first " + queueState(manager, first)
                    + ", second " + queueState(manager, second), failure);
        } finally {
            try {
                cleanup(app, manager, second);
            } finally {
                cleanup(app, manager, first);
            }
        }
    }

    private static OutputStream beginSample(Socket socket, String token, byte[] sample,
                                            boolean tagged, boolean resume) throws Exception {
        socket.setSoTimeout(5000);
        BufferedReader reader = new BufferedReader(new InputStreamReader(
                socket.getInputStream(), StandardCharsets.US_ASCII));
        check(("GET /" + token + ".mp4 HTTP/1.1").equals(reader.readLine()), "Unexpected sample request");
        String header, range = null, validator = null;
        do {
            header = reader.readLine();
            check(header != null, "Incomplete request headers");
            if (header.regionMatches(true, 0, "Range:", 0, 6)) range = header.substring(6).trim();
            if (header.regionMatches(true, 0, "If-Range:", 0, 9)) validator = header.substring(9).trim();
        } while (!header.isEmpty());
        check(resume ? ("bytes=" + PREFIX + "-").equals(range) && ETAG.equals(validator)
                : range == null && validator == null, "Unexpected queue resume headers");
        OutputStream out = socket.getOutputStream();
        int offset = resume ? PREFIX : 0;
        out.write(("HTTP/1.1 " + (resume ? "206 Partial Content" : "200 OK")
                + (tagged ? "\r\nETag: " + ETAG : "")
                + (resume ? "\r\nContent-Range: bytes " + PREFIX + "-" + (sample.length - 1) + "/" + sample.length : "")
                + "\r\nContent-Type: video/mp4\r\nContent-Length: " + (sample.length - offset)
                + "\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
        out.write(sample, offset, resume ? sample.length - offset : PREFIX);
        out.flush();
        if (resume) return out;
        await(() -> {
            DownloadEpisode row = find(token);
            return row != null && row.status == DownloadEpisode.STATUS_DOWNLOADING
                    && row.localDir != null && new File(row.localDir, "source.mp4").length() == PREFIX;
        }, "Downloader did not write the first block");
        return out;
    }

    private static void serve(Instrumentation instrumentation, MainActivity home, Socket socket,
                              String token, byte[] sample) throws Exception {
        OutputStream out = beginSample(socket, token, sample, false, false);
        CountDownLatch stopped = new CountDownLatch(1);
        instrumentation.runOnMainSync(() -> {
            home.getLifecycle().addObserver((LifecycleEventObserver) (owner, event) -> {
                if (event == Lifecycle.Event.ON_STOP) stopped.countDown();
            });
            home.moveTaskToBack(true);
        });
        check(stopped.await(5, TimeUnit.SECONDS), "Home did not enter the background");
        check(foregroundServiceRunning(home), "DownloadService not foreground after Home stopped");
        out.write(sample, PREFIX, sample.length - PREFIX);
        out.flush();
    }

    @SuppressWarnings("deprecation") // Android 8 之后仍可查询本应用自己的服务。
    private static boolean foregroundServiceRunning(Context context) {
        ActivityManager am = context.getSystemService(ActivityManager.class);
        for (ActivityManager.RunningServiceInfo info : am.getRunningServices(Integer.MAX_VALUE)) {
            if (DownloadService.class.getName().equals(info.service.getClassName())) return info.foreground;
        }
        return false;
    }

    private static void verifyFrame(String path) throws Exception {
        MediaMetadataRetriever media = new MediaMetadataRetriever();
        try (FileInputStream file = new FileInputStream(path)) {
            media.setDataSource(file.getFD());
            Bitmap frame = media.getFrameAtTime(500000L, MediaMetadataRetriever.OPTION_CLOSEST);
            check(frame != null, "Offline MP4 did not decode");
            frame.recycle();
        } finally {
            media.release();
        }
    }

    private static DownloadEpisode find(String token) {
        for (DownloadEpisode row : RoomDataManger.getAllDownloadEpisodes()) {
            if (token.equals(row.sourceKey) && token.equals(row.vodId)) return row;
        }
        return null;
    }

    static byte[] bytes(InputStream stream) throws Exception {
        try (InputStream in = stream) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            int count;
            while ((count = in.read(buffer)) != -1) out.write(buffer, 0, count);
            return out.toByteArray();
        }
    }

    private static void await(BooleanSupplier condition, String failure) {
        long deadline = SystemClock.elapsedRealtime() + 8000;
        while (!condition.getAsBoolean()) {
            check(SystemClock.elapsedRealtime() < deadline, failure);
            SystemClock.sleep(50);
        }
    }

    private static void check(boolean passed, String failure) {
        if (!passed) throw new AssertionError(failure);
    }
}
