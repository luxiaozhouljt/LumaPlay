package com.github.tvbox.osc.download;

import android.app.Activity;
import android.app.Instrumentation;
import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.net.ConnectivityManager;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.text.TextUtils;

import androidx.recyclerview.widget.RecyclerView;

import com.github.tvbox.osc.R;
import com.github.tvbox.osc.cache.DownloadEpisode;
import com.github.tvbox.osc.cache.RoomDataManger;
import com.github.tvbox.osc.ui.activity.DownloadActivity;
import com.github.tvbox.osc.ui.activity.MainActivity;
import com.github.tvbox.osc.util.HawkConfig;
import com.orhanobut.hawk.Hawk;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;

/** 专用空白模拟器的断网恢复检查。网络切换仅由外部驱动完成。 */
public final class NetworkRecoveryCheck {
    private static final int PREFIX = 4096;
    private static final String ETAG = "\"network-sample\"";

    private NetworkRecoveryCheck() {}

    private static void phase(Instrumentation test, String name) {
        Bundle status = new Bundle();
        status.putString("network", name);
        test.sendStatus(1, status);
    }

    public static String run(Instrumentation test) throws Exception {
        Context app = test.getTargetContext();
        check("com.lumaplay.app.debug".equals(app.getPackageName())
                        && (app.getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0
                        && Build.VERSION.SDK_INT >= 30
                        && ("ranchu".equals(Build.HARDWARE) || "goldfish".equals(Build.HARDWARE))
                        && !Hawk.get(HawkConfig.DOWNLOAD_WIFI_ONLY, false)
                        && Hawk.get(HawkConfig.API_URL, "").isEmpty()
                        && Hawk.get(HawkConfig.LIVE_URL, "").isEmpty()
                        && Hawk.get(HawkConfig.SUBSCRIPTIONS, Collections.emptyList()).isEmpty()
                        && RoomDataManger.getAllDownloadEpisodes().isEmpty(),
                "Use an empty debug emulator without subscriptions, downloads or Wi-Fi-only mode");
        byte[] sample = OfflineDownloadCheck.bytes(test.getContext().getAssets().open("offline-sample.mp4"));
        String token = UUID.randomUUID().toString();
        DownloadTaskManager manager = DownloadTaskManager.get();
        Activity home = test.startActivitySync(new Intent(app, MainActivity.class)
                .putExtra(MainActivity.EXTRA_TAB, 2).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try (ServerSocket server = new ServerSocket(0, 2, InetAddress.getByName("::1"))) {
            ConnectivityManager network = app.getSystemService(ConnectivityManager.class);
            // App 冷启动两秒后扫描遗留任务。先让空库完成扫描，避免把新样片误当成遗留任务等待订阅初始化。
            SystemClock.sleep(3_000);
            check(RoomDataManger.getAllDownloadEpisodes().isEmpty(), "Download queue is no longer empty");
            await(() -> network.getActiveNetwork() == null, "Disconnect the test emulator before enqueue");
            boolean english = "en".equals(app.getResources().getConfiguration().getLocales().get(0).getLanguage());
            DownloadEpisode first = episode(token, 0, server.getLocalPort(), english);
            DownloadEpisode second = episode(token, 1, server.getLocalPort(), english);
            check(manager.enqueue(Arrays.asList(first, second)) == 2, "Both episodes must be queued");
            await(manager::isWaitingForNetwork, "Queue did not enter network wait");
            checkIdle(find(token, 0), DownloadEpisode.STATUS_WAITING);
            DownloadEpisode queued = find(token, 1);
            checkIdle(queued, DownloadEpisode.STATUS_WAITING);
            manager.pause(queued.getId());
            await(() -> find(token, 1).status == DownloadEpisode.STATUS_PAUSED, "Waiting pause failed");

            Activity detail = test.startActivitySync(new Intent(app, DownloadActivity.class)
                    .putExtra(DownloadActivity.EXTRA_GROUP_KEY, first.groupKey())
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            try {
                await(() -> {
                    AtomicBoolean ready = new AtomicBoolean();
                    test.runOnMainSync(() -> {
                        RecyclerView list = detail.findViewById(R.id.rvList);
                        ready.set(list != null && list.getAdapter() != null
                                && list.getAdapter().getItemCount() >= 3);
                    });
                    return ready.get();
                }, "Offline episode list did not load");
                // 回环连接在断网时仍然可用，检查调度器没有提前访问媒体。
                server.setSoTimeout(250);
                try (Socket early = server.accept()) {
                    throw new AssertionError("Offline request reached the server before reconnect");
                } catch (SocketTimeoutException expected) {
                    check(manager.isWaitingForNetwork(), "Network wait ended too soon");
                    checkIdle(find(token, 0), DownloadEpisode.STATUS_WAITING);
                    checkIdle(find(token, 1), DownloadEpisode.STATUS_PAUSED);
                }
                server.setSoTimeout(100_000);
                phase(test, "offline");
                try (Socket connection = server.accept()) {
                    check(!manager.isWaitingForNetwork() && network.getActiveNetwork() != null,
                            "Download started while offline");
                    checkIdle(find(token, 1), DownloadEpisode.STATUS_PAUSED);
                    serve(connection, token, sample, false);
                    await(() -> {
                        DownloadEpisode row = find(token, 0);
                        return row != null && row.status == DownloadEpisode.STATUS_DOWNLOADING && row.localDir != null
                                && new File(row.localDir, "source.mp4").length() == PREFIX;
                    }, "First block was not written");
                    // 保持响应打开，仅通过真实断网触发中断与写回。
                    phase(test, "partial");
                    // Enabling airplane mode and losing the cellular network are separate events.
                    // Start the queue's deadline only after Android actually drops the network.
                    long disconnectDeadline = SystemClock.elapsedRealtime() + 35_000;
                    while (network.getActiveNetwork() != null) {
                        check(SystemClock.elapsedRealtime() < disconnectDeadline, "Test network did not disconnect");
                        SystemClock.sleep(50);
                    }
                    phase(test, "disconnected");
                    await(() -> {
                        DownloadEpisode row = find(token, 0);
                        return network.getActiveNetwork() == null && manager.isWaitingForNetwork()
                                && row != null && row.status == DownloadEpisode.STATUS_WAITING
                                && TextUtils.isEmpty(row.errMsg) && row.downloadedBytes == PREFIX
                                && row.totalBytes == sample.length;
                    }, "Network loss did not retain the partial download and total size");
                    File partial = new File(find(token, 0).localDir, "source.mp4");
                    check(Arrays.equals(Arrays.copyOf(sample, PREFIX),
                                    OfflineDownloadCheck.bytes(new FileInputStream(partial))),
                            "Partial file content changed during interruption");
                    checkIdle(find(token, 1), DownloadEpisode.STATUS_PAUSED);
                    phase(test, "interrupted");
                }
                server.setSoTimeout(60_000);
                try (Socket connection = server.accept()) {
                    check(!manager.isWaitingForNetwork() && network.getActiveNetwork() != null,
                            "Resumed while offline");
                    checkIdle(find(token, 1), DownloadEpisode.STATUS_PAUSED);
                    serve(connection, token, sample, true);
                }
                await(() -> find(token, 0).status == DownloadEpisode.STATUS_DONE
                        && !manager.isBusyForRestore(), "First episode did not complete after reconnect");
                DownloadEpisode done = find(token, 0);
                check(TextUtils.isEmpty(done.errMsg) && RoomDataManger.checkDownloadFile(done)
                                && done.totalBytes == sample.length && done.downloadedBytes == sample.length
                                && !new File(done.localFilePath + ".resume").exists()
                                && Arrays.equals(sample, OfflineDownloadCheck.bytes(new FileInputStream(done.localFilePath))),
                        "Completed episode differs from the offline sample");
                checkIdle(find(token, 1), DownloadEpisode.STATUS_PAUSED);
            } finally {
                test.runOnMainSync(detail::finish);
            }
        } finally {
            try {
                cleanup(app, manager, token, 0);
            } finally {
                try {
                    cleanup(app, manager, token, 1);
                } finally {
                    test.runOnMainSync(home::finish);
                }
            }
        }
        check(find(token, 0) == null && find(token, 1) == null, "Synthetic rows left in download queue");
        return "Two offline episodes survived cancelled deletion, first resumed using Range and If-Range at "
                + PREFIX + " bytes after a second network loss ("
                + sample.length + " bytes), second remained manually paused, fixtures removed";
    }

    private static DownloadEpisode episode(String token, int index, int port, boolean english) {
        DownloadEpisode item = new DownloadEpisode();
        item.sourceKey = item.vodId = token;
        item.vodName = english ? "Network recovery" : "网络恢复测试";
        item.flag = english ? "Test clip" : "本地样片";
        item.episodeIndex = index;
        item.episodeName = english ? "Episode " + (index + 1) : "第 " + (index + 1) + " 集";
        item.rawUrl = item.resolvedUrl = "http://[::1]:" + port + "/" + token + "/" + index + ".mp4";
        return item;
    }

    private static void serve(Socket socket, String token, byte[] sample, boolean resume) throws Exception {
        socket.setSoTimeout(5000);
        BufferedReader in = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.US_ASCII));
        check(("GET /" + token + "/0.mp4 HTTP/1.1").equals(in.readLine()), "Wrong episode resumed");
        String header, range = null, validator = null;
        do {
            header = in.readLine();
            check(header != null, "Incomplete request");
            if (header.regionMatches(true, 0, "Range:", 0, 6)) range = header.substring(6).trim();
            if (header.regionMatches(true, 0, "If-Range:", 0, 9)) validator = header.substring(9).trim();
        } while (!header.isEmpty());
        check(resume ? ("bytes=" + PREFIX + "-").equals(range) && ETAG.equals(validator)
                : range == null && validator == null, "Unexpected network recovery headers");
        int offset = resume ? PREFIX : 0;
        String status = resume ? "206 Partial Content" : "200 OK";
        String contentRange = resume
                ? "Content-Range: bytes " + PREFIX + "-" + (sample.length - 1) + "/" + sample.length + "\r\n" : "";
        OutputStream out = socket.getOutputStream();
        out.write(("HTTP/1.1 " + status + "\r\n" + contentRange + "ETag: " + ETAG
                + "\r\nContent-Type: video/mp4\r\nContent-Length: " + (sample.length - offset)
                + "\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
        out.write(sample, offset, resume ? sample.length - offset : PREFIX);
        out.flush();
    }

    private static DownloadEpisode find(String token, int index) {
        for (DownloadEpisode item : RoomDataManger.getAllDownloadEpisodes()) {
            if (token.equals(item.sourceKey) && token.equals(item.vodId) && item.episodeIndex == index) return item;
        }
        return null;
    }

    private static void checkIdle(DownloadEpisode item, int expected) {
        check(item != null && item.status == expected && TextUtils.isEmpty(item.errMsg)
                && item.downloadedBytes == 0 && item.localDir == null, "Unexpected offline queue state");
    }

    private static void cleanup(Context app, DownloadTaskManager manager, String token, int index) {
        DownloadEpisode item = find(token, index);
        if (item == null) return;
        int id = item.getId();
        manager.cancel(id);
        await(() -> RoomDataManger.getDownloadEpisode(id) == null
                && (item.localDir == null || !new File(item.localDir).exists()), "Fixture cleanup failed");
        app.getSystemService(NotificationManager.class).cancel(200 + id);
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
