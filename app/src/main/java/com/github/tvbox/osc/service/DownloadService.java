package com.github.tvbox.osc.service;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;

import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;
import androidx.core.content.ContextCompat;

import com.github.tvbox.osc.R;
import com.github.tvbox.osc.base.App;
import com.github.tvbox.osc.download.DownloadTaskManager;
import com.github.tvbox.osc.event.DownloadEvent;
import com.github.tvbox.osc.ui.activity.MainActivity;

import org.greenrobot.eventbus.EventBus;
import org.greenrobot.eventbus.Subscribe;
import org.greenrobot.eventbus.ThreadMode;

import java.text.DecimalFormat;

/**
 * 应用内缓存前台服务:常驻进度通知 + 每集完成通知。
 */
public class DownloadService extends Service {

    public static final String ACTION_PAUSE_ALL = "com.lumaplay.app.download.ACTION_PAUSE_ALL";
    public static final String ACTION_RESUME_ALL = "com.lumaplay.app.download.ACTION_RESUME_ALL";

    private static final String CHANNEL_PROGRESS = "download_progress";
    private static final String CHANNEL_DONE = "download_done";
    private static final int FOREGROUND_ID = 100;

    /** 通知节流 */
    private long lastNotifyTime = 0;

    /** 等待网络时保留服务监听网络，释放下载用锁。 */
    private PowerManager.WakeLock wakeLock;
    private WifiManager.WifiLock wifiLock;
    private boolean foregroundStarted;
    private final Handler networkHandler = new Handler(Looper.getMainLooper());
    private final Runnable checkNetwork = () -> DownloadTaskManager.get().checkNetwork();
    private final ConnectivityManager.NetworkCallback networkCallback = new ConnectivityManager.NetworkCallback() {
        @Override
        public void onAvailable(Network network) {
            networkHandler.post(checkNetwork);
        }

        @Override
        public void onCapabilitiesChanged(Network network, NetworkCapabilities caps) {
            networkHandler.post(checkNetwork);
        }

        @Override
        public void onLost(Network network) {
            networkHandler.post(checkNetwork);
        }
    };

    private final BroadcastReceiver actionReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            String action = intent.getAction();
            if (ACTION_PAUSE_ALL.equals(action)) {
                DownloadTaskManager.get().pauseAll();
                setDownloadLocks(false);
                updateNotification(buildNotification("已暂停", "点击通知栏继续按钮可恢复下载", 0, false));
            } else if (ACTION_RESUME_ALL.equals(action)) {
                DownloadTaskManager.get().resumeAll();
            }
        }
    };

    public static boolean start() {
        try {
            ContextCompat.startForegroundService(App.getInstance(),
                    new Intent(App.getInstance(), DownloadService.class));
            return true;
        } catch (IllegalStateException | SecurityException denied) {
            android.util.Log.w("DownloadService", "系统限制后台启动，下载已暂停", denied);
            return false;
        }
    }

    @Override
    public void onTimeout(int startId, int fgsType) {
        // Android 15 起 dataSync 有累计时限。先停止服务，暂停队列并保留分片。
        stopAndPause();
    }

    private void stopAndPause() {
        foregroundStarted = false;
        stopSelf();
        DownloadTaskManager.get().pauseAll();
    }

    @Override
    public void onCreate() {
        super.onCreate();
        EventBus.getDefault().register(this);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            NotificationChannel progress = new NotificationChannel(CHANNEL_PROGRESS, "缓存进度",
                    NotificationManager.IMPORTANCE_LOW);
            progress.setShowBadge(false);
            nm.createNotificationChannel(progress);
            NotificationChannel done = new NotificationChannel(CHANNEL_DONE, "缓存完成提醒",
                    NotificationManager.IMPORTANCE_DEFAULT);
            nm.createNotificationChannel(done);
        }
        IntentFilter filter = new IntentFilter();
        filter.addAction(ACTION_PAUSE_ALL);
        filter.addAction(ACTION_RESUME_ALL);
        ContextCompat.registerReceiver(this, actionReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED);
        PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "LumaPlay:download");
        wakeLock.setReferenceCounted(false);
        WifiManager wm = (WifiManager) getApplicationContext().getSystemService(Context.WIFI_SERVICE);
        wifiLock = wm.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "LumaPlay:downloadWifi");
        wifiLock.setReferenceCounted(false);
        try {
            getSystemService(ConnectivityManager.class).registerDefaultNetworkCallback(networkCallback);
        } catch (RuntimeException e) {
            // 极少数设备无法注册网络回调，仅此时低频复核网络，避免等待队列永久停住。
            networkHandler.postDelayed(new Runnable() {
                @Override public void run() {
                    checkNetwork.run();
                    networkHandler.postDelayed(this, 30_000);
                }
            }, 30_000);
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        DownloadTaskManager manager = DownloadTaskManager.get();
        try {
            startForeground(FOREGROUND_ID, queueNotification());
        } catch (IllegalStateException | SecurityException denied) {
            android.util.Log.w("DownloadService", "无法保持前台服务，下载已暂停", denied);
            stopAndPause();
            return START_NOT_STICKY;
        }
        foregroundStarted = true;
        manager.checkNetwork();
        if (manager.hasActiveTasks()) {
            setDownloadLocks(!manager.isPausedAll() && !manager.isWaitingForNetwork());
        } else {
            stopSelf();
        }
        return START_NOT_STICKY;
    }

    private Notification queueNotification() {
        if (DownloadTaskManager.get().isPausedAll()) {
            return buildNotification("已暂停", "下载已全部暂停,点击继续可恢复", 0, false);
        }
        if (DownloadTaskManager.get().isWaitingForWifi()) {
            return buildNotification("等待 Wi-Fi 连接", "连接 Wi-Fi 后自动继续缓存", 0, true);
        }
        if (DownloadTaskManager.get().isWaitingForNetwork()) {
            return buildNotification("等待网络连接", "联网后自动继续缓存", 0, true);
        }
        return buildNotification("正在缓存视频", "正在准备下载任务…", 0, true);
    }

    private void setDownloadLocks(boolean enabled) {
        if (enabled) {
            if (!wakeLock.isHeld()) wakeLock.acquire();
            if (!wifiLock.isHeld()) wifiLock.acquire();
        } else {
            if (wakeLock.isHeld()) wakeLock.release();
            if (wifiLock.isHeld()) wifiLock.release();
        }
    }

    @Subscribe(threadMode = ThreadMode.MAIN)
    public void onDownloadEvent(DownloadEvent event) {
        if (event.type == DownloadEvent.TYPE_DONE) {
            notifyDone(event);
            return;
        }
        // 任务排空后服务自行退出:startForeground 已在 onStartCommand 完成,
        // 服务内部 stopSelf 不会与 startForegroundService 产生崩溃竞态
        if (!foregroundStarted) return;
        DownloadTaskManager manager = DownloadTaskManager.get();
        boolean active = !manager.isPausedAll() && !manager.isWaitingForNetwork();
        if (event.type == DownloadEvent.TYPE_TASKS_CHANGED) {
            if (!manager.hasActiveTasks()) {
                stopSelf();
            } else if (!active || wakeLock.isHeld() != active) {
                setDownloadLocks(active);
                updateNotification(queueNotification());
            }
            return;
        }
        if (!active) return;
        if (event.type == DownloadEvent.TYPE_MERGING) {
            // 合并/转封装期间:不确定进度圈 + 固定文案
            String title = (event.title == null || event.title.isEmpty()) ? "正在缓存视频" : event.title;
            updateNotification(buildNotification(title, "正在合成视频…", 0, true));
            return;
        }
        if (event.type != DownloadEvent.TYPE_PROGRESS) {
            return;
        }
        long now = System.currentTimeMillis();
        if (now - lastNotifyTime < 800) {
            return;
        }
        lastNotifyTime = now;
        // 进度事件不再查库(hasActiveTasks 是主线程全表查询):
        // 任务排空必然伴随 TASKS_CHANGED 事件,停服务在那边处理
        String title = "正在缓存视频";
        String text = buildProgressText(event);
        updateNotification(buildNotification(title, text, percentOf(event), true));
    }

    private String buildProgressText(DownloadEvent event) {
        StringBuilder sb = new StringBuilder();
        if (event.segmentsDone >= 0 && event.segmentsTotal > 0) {
            sb.append("已下载 ").append(event.segmentsDone).append("/").append(event.segmentsTotal).append(" 个分片");
        } else if (event.totalBytes > 0) {
            sb.append(formatSize(event.downloadedBytes)).append(" / ")
                    .append(formatSize(event.totalBytes));
        } else if (event.downloadedBytes > 0) {
            sb.append("已下载 ").append(formatSize(event.downloadedBytes));
        }
        if (event.speedBytes > 0) {
            sb.append(" · ").append(formatSize(event.speedBytes)).append("/s");
        }
        return sb.length() > 0 ? sb.toString() : "正在下载…";
    }

    private int percentOf(DownloadEvent event) {
        if (event.segmentsDone >= 0 && event.segmentsTotal > 0) {
            return (int) (event.segmentsDone * 100L / event.segmentsTotal);
        }
        if (event.totalBytes > 0) {
            return (int) Math.min(100, event.downloadedBytes * 100 / event.totalBytes);
        }
        return 0;
    }

    private Notification buildNotification(String title, String text, int percent, boolean withPauseAction) {
        NotificationCompat.Builder builder = new NotificationCompat.Builder(this, CHANNEL_PROGRESS)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(title)
                .setContentText(text)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(contentIntent());
        if (percent > 0) {
            builder.setProgress(100, percent, false);
        } else {
            builder.setProgress(0, 0, true);
        }
        if (withPauseAction) {
            builder.addAction(0, "暂停全部", actionIntent(ACTION_PAUSE_ALL, 1));
        } else {
            builder.addAction(0, "继续", actionIntent(ACTION_RESUME_ALL, 2));
        }
        return builder.build();
    }

    private void notifyDone(DownloadEvent event) {
        NotificationCompat.Builder builder = new NotificationCompat.Builder(this, CHANNEL_DONE)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle("缓存完成")
                .setContentText((event.title == null ? "视频" : event.title) + " 已保存到应用内缓存")
                .setAutoCancel(true)
                .setContentIntent(contentIntent());
        ServiceNotifications.postIfAllowed(this, 200 + event.episodeId, builder.build());
    }

    private void updateNotification(Notification notification) {
        ServiceNotifications.postIfAllowed(this, FOREGROUND_ID, notification);
    }

    private PendingIntent contentIntent() {
        // 点击直达底部"我的缓存"tab(复用已存在的 MainActivity 实例)
        Intent intent = new Intent(this, MainActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP
                | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        intent.putExtra(MainActivity.EXTRA_TAB, 2);
        return PendingIntent.getActivity(this, 10, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private PendingIntent actionIntent(String action, int requestCode) {
        Intent intent = new Intent(action).setPackage(getPackageName());
        return PendingIntent.getBroadcast(this, requestCode, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private String formatSize(long bytes) {
        if (bytes < 1024) return bytes + "B";
        if (bytes < 1024 * 1024) return new DecimalFormat("#.#").format(bytes / 1024.0) + "KB";
        if (bytes < 1024L * 1024 * 1024) return new DecimalFormat("#.#").format(bytes / 1024.0 / 1024.0) + "MB";
        return new DecimalFormat("#.##").format(bytes / 1024.0 / 1024.0 / 1024.0) + "GB";
    }

    @Override
    public void onDestroy() {
        try {
            getSystemService(ConnectivityManager.class).unregisterNetworkCallback(networkCallback);
        } catch (RuntimeException ignored) {
        }
        networkHandler.removeCallbacksAndMessages(null);
        try {
            setDownloadLocks(false);
        } catch (Throwable th) {
            th.printStackTrace();
        }
        EventBus.getDefault().unregister(this);
        try {
            unregisterReceiver(actionReceiver);
        } catch (Throwable ignored) {
        }
        stopForeground(true);
        super.onDestroy();
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
