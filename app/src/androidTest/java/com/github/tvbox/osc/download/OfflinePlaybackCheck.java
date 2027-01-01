package com.github.tvbox.osc.download;

import android.app.Activity;
import android.app.Application;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;

import androidx.recyclerview.widget.RecyclerView;

import com.github.tvbox.osc.R;
import com.github.tvbox.osc.bean.VodInfo;
import com.github.tvbox.osc.cache.CacheManager;
import com.github.tvbox.osc.cache.DownloadEpisode;
import com.github.tvbox.osc.cache.EpisodeProgress;
import com.github.tvbox.osc.cache.RoomDataManger;
import com.github.tvbox.osc.cache.VodRecord;
import com.github.tvbox.osc.data.AppDataBase;
import com.github.tvbox.osc.data.AppDataManager;
import com.github.tvbox.osc.player.MyVideoView;
import com.github.tvbox.osc.ui.activity.DownloadActivity;
import com.github.tvbox.osc.ui.activity.LocalPlayActivity;
import com.github.tvbox.osc.ui.activity.MainActivity;
import com.github.tvbox.osc.ui.adapter.DownloadAdapter;
import com.github.tvbox.osc.ui.adapter.DownloadSection;
import com.github.tvbox.osc.util.HawkConfig;
import com.orhanobut.hawk.Hawk;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.util.Collections;
import java.util.UUID;
import java.util.concurrent.FutureTask;
import java.util.function.BooleanSupplier;

import xyz.doikki.videoplayer.player.VideoView;

/** 仅在空白模拟器上实播测试 APK 内的样片，不启动下载服务或创建通知。 */
public final class OfflinePlaybackCheck implements Application.ActivityLifecycleCallbacks {
    private final Instrumentation test;
    private volatile LocalPlayActivity player;

    private OfflinePlaybackCheck(Instrumentation test) {
        this.test = test;
    }

    public static String run(Instrumentation test) throws Exception {
        Context app = test.getTargetContext();
        check("com.lumaplay.app.debug".equals(app.getPackageName())
                        && (app.getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0
                        && ("ranchu".equals(Build.HARDWARE) || "goldfish".equals(Build.HARDWARE))
                        && Hawk.get(HawkConfig.API_URL, "").isEmpty()
                        && Hawk.get(HawkConfig.LIVE_URL, "").isEmpty()
                        && Hawk.get(HawkConfig.SUBSCRIPTIONS, Collections.emptyList()).isEmpty()
                        && !Hawk.get(HawkConfig.PRIVATE_BROWSING, false)
                        && AppDataManager.get().getVodRecordDao().getCount() == 0
                        && RoomDataManger.getAllDownloadEpisodes().isEmpty(),
                "Use an empty debug emulator without subscriptions, history, downloads or private mode");
        byte[] sample = OfflineDownloadCheck.bytes(test.getContext().getAssets().open("offline-sample.mp4"));
        Activity home = test.startActivitySync(new Intent(app, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        OfflinePlaybackCheck probe = new OfflinePlaybackCheck(test);
        home.getApplication().registerActivityLifecycleCallbacks(probe);
        try {
            probe.verify(home, sample);
        } finally {
            home.getApplication().unregisterActivityLifecycleCallbacks(probe);
            test.runOnMainSync(home::finish);
        }
        return "Ambiguous legacy playback rejected, corrupt file left no history, "
                + "only selected episode saved history and progress, fixtures removed";
    }

    private void verify(Activity home, byte[] sample) throws Exception {
        String token = UUID.randomUUID().toString();
        File root = new File(DownloadStorage.baseDir(), "playback-" + token);
        File shared = new File(root, "sample.mp4");
        File damaged = new File(root, "broken.mp4");
        AppDataBase db = AppDataManager.get();
        check(root.mkdir(), "Cannot create an isolated playback directory");
        try {
            write(shared, sample);
            write(damaged, new byte[4096]);
            DownloadEpisode first = episode(token, shared, 0);
            DownloadEpisode selected = episode(token, shared, 1);
            DownloadEpisode broken = episode(token, damaged, 0);
            DownloadEpisode[] rows = {first, selected, broken};
            // 第一集在旧版按路径查找的顺序中排在前面，实际点击的是第二集。
            first.createTime = selected.createTime + 1;
            db.runInTransaction(() -> {
                check(db.getDownloadEpisodeDao().getAll().isEmpty() && db.getVodRecordDao().getCount() == 0,
                        "Fixture database is no longer empty");
                for (DownloadEpisode row : rows) {
                    check(db.getCacheDao().getCache(key(row)) == null, "Fixture progress already exists");
                    row.setId((int) db.getDownloadEpisodeDao().insert(row));
                }
            });
            try {
                check(RoomDataManger.getPlaybackDownload(0, selected.localFilePath) == null
                                && RoomDataManger.getPlaybackDownload(first.getId(), broken.localFilePath) == null,
                        "Ambiguous or mismatched paths must not resolve");
                String legacy = new JSONArray().put(new JSONObject().put("path", selected.localFilePath)
                        .put("displayName", selected.displayTitle())).toString();
                test.runOnMainSync(() -> home.startActivity(new Intent(home, LocalPlayActivity.class)
                        .putExtra("videoList", legacy).putExtra("position", 0)));
                awaitUi(() -> player != null && player.isDestroyed(), "Legacy player accepted a shared file");
                check(db.getVodRecordDao().getCount() == 0, "Rejected player wrote history");

                play(home, broken, false);
                check(db.getVodRecordDao().getCount() == 0 && CacheManager.getCache(key(broken)) == null,
                        "Undecodable file wrote history or progress");
                play(home, selected, true);
                VodInfo saved = RoomDataManger.getVodInfo(selected.sourceKey, selected.vodId, selected.vodName);
                check(db.getVodRecordDao().getCount() == 1 && saved != null
                                && selected.flag.equals(saved.playFlag) && selected.episodeIndex == saved.playIndex
                                && selected.episodeName.equals(saved.playNote)
                                && EpisodeProgress.urlId(selected.rawUrl).equals(saved.playUrlId),
                        "History does not identify the selected episode");
                Object progress = CacheManager.getCache(key(selected));
                check(progress instanceof Number && ((Number) progress).longValue() > 0
                                && CacheManager.getCache(key(first)) == null,
                        "Progress missing or attributed to another task sharing the file");
            } finally {
                try {
                    finish(player);
                } finally {
                    db.runInTransaction(() -> {
                        for (DownloadEpisode row : rows) {
                            VodRecord record = db.getVodRecordDao().getVodRecord(token, row.vodId);
                            if (record != null) db.getVodRecordDao().delete(record);
                            CacheManager.delete(key(row), 0L);
                            DownloadEpisode current = db.getDownloadEpisodeDao().get(row.getId());
                            if (current != null && token.equals(current.sourceKey)) db.getDownloadEpisodeDao().delete(current);
                        }
                    });
                }
            }
        } finally {
            if (shared.exists()) shared.delete();
            if (damaged.exists()) damaged.delete();
            check(root.delete(), "Cannot remove playback fixture directory");
        }
    }

    private void play(Activity home, DownloadEpisode row, boolean valid) throws Exception {
        player = null;
        Activity detail = test.startActivitySync(new Intent(home, DownloadActivity.class)
                .putExtra(DownloadActivity.EXTRA_GROUP_KEY, row.groupKey()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try {
            awaitUi(() -> {
                RecyclerView list = detail.findViewById(R.id.rvList);
                DownloadAdapter adapter = (DownloadAdapter) list.getAdapter();
                for (int i = 0; i < adapter.getData().size(); i++) {
                    DownloadSection section = adapter.getData().get(i);
                    if (section.isHeader || section.t.getId() != row.getId()) continue;
                    RecyclerView.ViewHolder holder = list.findViewHolderForAdapterPosition(i);
                    if (holder != null) return holder.itemView.performClick();
                    list.scrollToPosition(i);
                }
                return false;
            }, "Could not click the intended download row");
            awaitUi(() -> {
                if (player == null || player.isDestroyed()) return false;
                MyVideoView video = player.findViewById(R.id.player);
                if (!valid) return video.getCurrentPlayState() == VideoView.STATE_ERROR;
                if (!video.isPlaying() || video.getCurrentPosition() < 150) return false;
                video.pause();
                return true;
            }, valid ? "Sample did not play" : "Corrupt sample did not reach player error");
            VodRecord history = AppDataManager.get().getVodRecordDao().getVodRecord(row.sourceKey, row.vodId);
            check((history != null) == valid, valid ? "Prepared player did not write history"
                    : "Failed player wrote history before closing");
        } finally {
            try {
                finish(player);
            } finally {
                finish(detail);
            }
        }
    }

    private static DownloadEpisode episode(String token, File file, int index) {
        DownloadEpisode row = new DownloadEpisode();
        row.sourceKey = token;
        row.vodId = token + "-" + file.getName();
        row.vodName = file.getName();
        row.flag = "Fixture";
        row.episodeIndex = index;
        row.episodeName = "Episode " + (index + 1);
        row.rawUrl = "fixture:" + row.vodId + "/" + index;
        row.status = DownloadEpisode.STATUS_DONE;
        row.mediaType = DownloadEpisode.TYPE_PROGRESSIVE;
        row.localFilePath = file.getAbsolutePath();
        row.localDir = file.getParent();
        row.downloadedBytes = row.totalBytes = file.length();
        row.createTime = row.updateTime = System.currentTimeMillis();
        return row;
    }

    private static String key(DownloadEpisode row) {
        return EpisodeProgress.forDownload(row).key;
    }

    private static void write(File file, byte[] data) throws Exception {
        try (FileOutputStream out = new FileOutputStream(file)) {
            out.write(data);
        }
    }

    private void finish(Activity activity) throws Exception {
        if (activity == null || activity.isDestroyed()) return;
        test.runOnMainSync(activity::finish);
        awaitUi(activity::isDestroyed, "Activity did not finish");
    }

    private void awaitUi(BooleanSupplier condition, String failure) throws Exception {
        long end = SystemClock.elapsedRealtime() + 12_000;
        do {
            FutureTask<Boolean> poll = new FutureTask<>(condition::getAsBoolean);
            test.runOnMainSync(poll);
            if (poll.get()) return;
            SystemClock.sleep(40);
        } while (SystemClock.elapsedRealtime() < end);
        throw new AssertionError(failure);
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    // 旧列表可能在 onCreate 内直接退出，不能靠等待 onResume 来判断是否拒绝播放。
    @Override public void onActivityCreated(Activity activity, Bundle state) {
        if (activity instanceof LocalPlayActivity) player = (LocalPlayActivity) activity;
    }
    @Override public void onActivityStarted(Activity activity) {}
    @Override public void onActivityResumed(Activity activity) {}
    @Override public void onActivityPaused(Activity activity) {}
    @Override public void onActivityStopped(Activity activity) {}
    @Override public void onActivitySaveInstanceState(Activity activity, Bundle state) {}
    @Override public void onActivityDestroyed(Activity activity) {}
}
