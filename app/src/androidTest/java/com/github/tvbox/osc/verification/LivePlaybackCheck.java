package com.github.tvbox.osc.verification;

import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.os.Build;
import android.os.SystemClock;
import android.widget.TextView;

import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.RecyclerView;
import androidx.viewpager.widget.ViewPager;

import com.github.tvbox.osc.R;
import com.github.tvbox.osc.bean.LiveChannelItem;
import com.github.tvbox.osc.data.AppDataManager;
import com.github.tvbox.osc.ui.activity.MainActivity;
import com.github.tvbox.osc.ui.fragment.LiveFragment;
import com.github.tvbox.osc.util.HawkConfig;
import com.github.tvbox.osc.util.live.LocalLivePlaylist;
import com.orhanobut.hawk.Hawk;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.InputStreamReader;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.UUID;
import java.util.concurrent.FutureTask;
import java.util.function.BooleanSupplier;

import okio.ByteString;
import xyz.doikki.videoplayer.player.VideoView;

/** 在真实直播页播放 device_checks.py 推送的测试图。所有媒体地址均为设备回环地址。 */
public final class LivePlaybackCheck {
    private static final String STREAM = "rtmp://127.0.0.1:19358/luma/test";
    private final Instrumentation test;
    private final MainActivity home;
    private LiveFragment live;
    private VideoView video;

    private LivePlaybackCheck(Instrumentation test, MainActivity home) {
        this.test = test;
        this.home = home;
    }

    public static String run(Instrumentation test) throws Exception {
        Context app = test.getTargetContext();
        check("com.lumaplay.app.debug".equals(app.getPackageName())
                        && (app.getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0
                        && ("ranchu".equals(Build.HARDWARE) || "goldfish".equals(Build.HARDWARE))
                        && Hawk.get(HawkConfig.API_URL, "").isEmpty()
                        && Hawk.get(HawkConfig.LIVE_URL, "").isEmpty()
                        && Hawk.get(HawkConfig.SUBSCRIPTIONS, Collections.emptyList()).isEmpty()
                        && !Hawk.get(HawkConfig.HIDE_LIVE, false)
                        && Hawk.get(HawkConfig.PLAY_TYPE, 2) == 2 && Hawk.get(HawkConfig.PLAY_RENDER, 0) == 0
                        && AppDataManager.get().getVodRecordDao().getCount() == 0
                        && AppDataManager.get().getVodCollectDao().getAll().isEmpty()
                        && AppDataManager.get().getDownloadEpisodeDao().getAll().isEmpty(),
                "Use an empty debug emulator with the visible live tab and default Exo/Texture playback");
        String oldUrl = snapshot(HawkConfig.LIVE_URL);
        String oldChannel = snapshot(HawkConfig.LIVE_CHANNEL);
        String token = UUID.randomUUID().toString();
        String first = "A-" + token;
        // 频道名与全局地址键重名，不能被误读为 JSONObject 或覆盖地址。
        String second = HawkConfig.LIVE_URL;
        String third = "C-" + token;
        try (ServerSocket missing = new ServerSocket(0, 4, InetAddress.getByName("127.0.0.1"))) {
            String path = "/" + token + ".mp4";
            String bad = "http://127.0.0.1:" + missing.getLocalPort() + path;
            JSONArray channels = new JSONArray()
                    .put(new JSONObject().put("name", first).put("urls", new JSONArray().put(bad).put(STREAM)))
                    .put(new JSONObject().put("name", second).put("urls", new JSONArray().put(STREAM)))
                    .put(new JSONObject().put("name", third).put("urls", new JSONArray().put(bad)));
            String body = new JSONArray().put(new JSONObject().put("group", token).put("channels", channels)).toString();
            File copy = new File(new File(app.getFilesDir(), "live"), ByteString.encodeUtf8(body).sha256().hex());
            check(!copy.exists(), "Playlist fixture already exists");
            String url = LocalLivePlaylist.INSTANCE.save(app.getFilesDir(),
                    new ByteArrayInputStream(body.getBytes(StandardCharsets.UTF_8)));
            try {
                check(url.equals(LocalLivePlaylist.PREFIX + copy.getName()) && Hawk.put(HawkConfig.LIVE_URL, url),
                        "Could not install the temporary local playlist");
                MainActivity home = (MainActivity) test.startActivitySync(new Intent(app, MainActivity.class)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                LivePlaybackCheck probe = new LivePlaybackCheck(test, home);
                try {
                    probe.clickChannel(0, first);
                    probe.serveMissing(missing, path, first, false);
                    probe.awaitVideo(first, 1);
                    probe.switchTabs();
                    probe.awaitVideo(first, 1);
                    probe.clickChannel(1, second);
                    probe.awaitVideo(second, 0);
                    check(url.equals(Hawk.get(HawkConfig.LIVE_URL)), "Channel name changed a global setting");
                    probe.clickChannel(2, third);
                    probe.serveMissing(missing, path, third, true);
                    check(probe.onUi(() -> probe.live.requireView().findViewById(R.id.live_retry).performClick()
                                    && !probe.live.requireView().findViewById(R.id.live_retry_panel).isShown()),
                            "Manual retry did not dismiss the failure panel");
                    // 单独计数，不能把首次播放时内核的自动重试当作手动重试。
                    probe.serveMissing(missing, path, third, true);
                    check(third.equals(Hawk.get(HawkConfig.LIVE_CHANNEL, "")), "Retry changed the stored channel");
                } finally {
                    test.runOnMainSync(home::finish);
                    probe.awaitUi(home::isDestroyed, 8_000, "Live activity did not finish");
                }
            } finally {
                try {
                    restore(HawkConfig.LIVE_CHANNEL, oldChannel);
                } finally {
                    try {
                        restore(HawkConfig.LIVE_URL, oldUrl);
                    } finally {
                        check(copy.delete(), "Could not remove the temporary playlist");
                    }
                }
            }
        }
        check(AppDataManager.get().getVodRecordDao().getCount() == 0, "Live playback created VOD history");
        return "LiveFragment recovered from local 404 on the same channel, rendered RTMP, "
                + "released on tab switch, rendered again on return and after channel change, "
                + "single-source failure and manual retry stayed on the selected channel, settings restored";
    }

    private void clickChannel(int position, String name) throws Exception {
        if (position == 0) test.runOnMainSync(() -> home.goToTab(1));
        awaitUi(() -> {
            for (Fragment fragment : home.getSupportFragmentManager().getFragments()) {
                if (fragment instanceof LiveFragment) live = (LiveFragment) fragment;
            }
            if (live == null || !live.isUiReady() || live.getView() == null) return false;
            video = live.requireView().findViewById(R.id.mVideoView);
            RecyclerView channels = live.requireView().findViewById(R.id.mChannelGridView);
            if (channels.getAdapter() == null || channels.getAdapter().getItemCount() != 3) return false;
            RecyclerView.ViewHolder holder = channels.findViewHolderForAdapterPosition(position);
            if (holder == null) {
                channels.scrollToPosition(position);
                return false;
            }
            TextView label = holder.itemView.findViewById(R.id.tvChannelName);
            check(name.contentEquals(label.getText()), "Unexpected live channel in the temporary playlist");
            if (position == 0) check(video.getCurrentPlayState() == VideoView.STATE_IDLE, "Live tab autoplayed");
            return holder.itemView.performClick();
        }, 10_000, "Could not click the requested channel");
    }

    /** 同步应答播放器对第一线路的所有重试，不依赖某个端口恰好无人监听。 */
    private void serveMissing(ServerSocket server, String path, String name, boolean expectRetryPanel) throws Exception {
        server.setSoTimeout(200);
        boolean requested = false;
        long deadline = SystemClock.elapsedRealtime() + 25_000;
        while (SystemClock.elapsedRealtime() < deadline) {
            if (onUi(() -> {
                LiveChannelItem item = channel(name);
                if (!expectRetryPanel) return item.getSourceIndex() == 1;
                check(item.getSourceIndex() == 0 && item.getSourceNum() == 1, "Unexpected source on failed channel");
                return live.requireView().findViewById(R.id.live_retry_panel).isShown()
                        && live.requireView().findViewById(R.id.live_retry).isShown()
                        && video.getCurrentPlayState() == VideoView.STATE_IDLE;
            })) {
                check(requested, "Expected a fresh request to the failing source");
                return;
            }
            try (Socket connection = server.accept()) {
                connection.setSoTimeout(2_000);
                BufferedReader input = new BufferedReader(new InputStreamReader(
                        connection.getInputStream(), StandardCharsets.US_ASCII));
                String line = input.readLine();
                check(line != null && line.startsWith("GET " + path + " "), "Unexpected local stream request");
                while ((line = input.readLine()) != null && !line.isEmpty()) { /* headers */ }
                connection.getOutputStream().write(("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\n"
                        + "Connection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
                requested = true;
            } catch (SocketTimeoutException timeout) {
                // 等待重试或直播页切换到下一条线路。
            }
        }
        throw new AssertionError((expectRetryPanel ? "Retry panel missing" : "No same-channel recovery")
                + " after local 404, requested=" + requested);
    }

    private LiveChannelItem channel(String expected) {
        LiveChannelItem item = live.getCurrentLiveChannelItem();
        check(item != null && expected.equals(item.getChannelName()), "Playback moved to a different channel");
        return item;
    }

    private void awaitVideo(String name, int source) throws Exception {
        long[] start = {-1};
        awaitUi(() -> {
            LiveChannelItem item = channel(name);
            check(item.getSourceIndex() == source && STREAM.equals(item.getUrl()), "Unexpected live source");
            int[] size = video.getVideoSize();
            if (!video.isPlaying() || size[0] != 320 || size[1] != 180) return false;
            long now = video.getCurrentPosition();
            if (start[0] < 0) start[0] = now;
            return now >= start[0] + 200 && hasTestFrame(video.doScreenShot());
        }, 20_000, "No moving 320x180 RTMP test image on the live page");
        check(name.equals(Hawk.get(HawkConfig.LIVE_CHANNEL, "")), "Last channel was not saved");
    }

    // READY 和 isPlaying 可能早于首帧。只读取播放器自身纹理，测试图含明显的红、绿区域。
    private static boolean hasTestFrame(Bitmap frame) {
        if (frame == null) return false;
        try {
            boolean red = false, green = false;
            for (int y = 0; y < frame.getHeight(); y += Math.max(1, frame.getHeight() / 8)) {
                for (int x = 0; x < frame.getWidth(); x += Math.max(1, frame.getWidth() / 16)) {
                    int pixel = frame.getPixel(x, y);
                    int difference = Color.red(pixel) - Color.green(pixel);
                    red |= difference > 80;
                    green |= difference < -80;
                }
            }
            return red && green;
        } finally {
            frame.recycle();
        }
    }

    private void switchTabs() throws Exception {
        test.runOnMainSync(() -> home.goToTab(2));
        awaitUi(() -> {
            ViewPager tabs = home.findViewById(R.id.vp);
            return tabs.getCurrentItem() == 2 && video.getCurrentPlayState() == VideoView.STATE_IDLE;
        }, 5_000, "Live player was not released on the downloads tab");
        // 覆盖播放器出错后 2 秒延迟切换线路的窗口。
        long until = SystemClock.elapsedRealtime() + 2_300;
        awaitUi(() -> {
            check(!video.isPlaying() && video.getCurrentPlayState() == VideoView.STATE_IDLE
                    && video.doScreenShot() == null, "Hidden live player restarted or retained its texture");
            return SystemClock.elapsedRealtime() >= until;
        }, 5_000, "Hidden player did not remain idle");
        test.runOnMainSync(() -> home.goToTab(1));
    }

    private boolean onUi(BooleanSupplier condition) throws Exception {
        FutureTask<Boolean> poll = new FutureTask<>(condition::getAsBoolean);
        test.runOnMainSync(poll);
        return poll.get();
    }

    private void awaitUi(BooleanSupplier condition, long timeout, String failure) throws Exception {
        long end = SystemClock.elapsedRealtime() + timeout;
        do {
            if (onUi(condition)) return;
            SystemClock.sleep(80);
        } while (SystemClock.elapsedRealtime() < end);
        throw new AssertionError(failure);
    }

    private static String snapshot(String key) {
        if (!Hawk.contains(key)) return null;
        String value = Hawk.get(key);
        check(value != null, "Cannot snapshot " + key);
        return value;
    }

    private static void restore(String key, String value) {
        if (value == null) Hawk.delete(key);
        else Hawk.put(key, value);
        check(value == null ? !Hawk.contains(key) : value.equals(Hawk.get(key)), "Cannot restore " + key);
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
