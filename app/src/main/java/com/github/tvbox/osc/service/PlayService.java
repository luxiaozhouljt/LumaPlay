package com.github.tvbox.osc.service;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.IBinder;
import android.widget.RemoteViews;

import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;
import androidx.core.content.ContextCompat;

import com.github.tvbox.osc.R;
import com.github.tvbox.osc.base.App;
import com.github.tvbox.osc.constant.IntentKey;
import com.github.tvbox.osc.event.RefreshEvent;
import com.github.tvbox.osc.player.MyVideoView;
import com.github.tvbox.osc.ui.activity.DetailActivity;

import org.greenrobot.eventbus.EventBus;
import org.greenrobot.eventbus.Subscribe;
import org.greenrobot.eventbus.ThreadMode;

import xyz.doikki.videoplayer.player.VideoView;

public class PlayService extends Service {

    static String videoInfo;
    private static MyVideoView videoView;

    public static boolean start(MyVideoView controller, String currentVideoInfo) {
        videoInfo = currentVideoInfo;
        PlayService.videoView = controller;
        try {
            ContextCompat.startForegroundService(App.getInstance(), new Intent(App.getInstance(), PlayService.class));
            return true;
        } catch (IllegalStateException | SecurityException denied) {
            android.util.Log.w("PlayService", "系统限制后台播放", denied);
            videoView = null;
            return false;
        }
    }

    public static void stop() {
        App.getInstance().stopService(new Intent(App.getInstance(), PlayService.class));
    }


    private static final String CHANNEL_ID = "MyChannelId";
    private static final int NOTIFICATION_ID = 1;

    @Override
    public void onCreate() {
        super.onCreate();
        EventBus.getDefault().register(this);
        ensureNotificationChannel(this);
    }

    public static void ensureNotificationChannel(Context context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel notificationChannel = new NotificationChannel(CHANNEL_ID,
                    context.getString(R.string.accessibility40_channel), NotificationManager.IMPORTANCE_LOW);
            context.getSystemService(NotificationManager.class).createNotificationChannel(notificationChannel);
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        try {
            startForeground(NOTIFICATION_ID, buildNotification());
        } catch (IllegalStateException | SecurityException denied) {
            android.util.Log.w("PlayService", "无法开启后台播放服务", denied);
            stopSelf();
            return START_NOT_STICKY;
        }
        if (videoView != null) {
            videoView.start();
        } else {
            stopSelf();
        }
        return START_NOT_STICKY;
    }

    @Subscribe(threadMode = ThreadMode.MAIN)
    public void refresh(RefreshEvent event){
        if (event.type == RefreshEvent.TYPE_REFRESH_NOTIFY){
            if (event.obj != null) {
                videoInfo = event.obj.toString();
            }
            ServiceNotifications.postIfAllowed(this, NOTIFICATION_ID, buildNotification());
        }
    }

    private Notification buildNotification() {
        String safeInfo = videoInfo == null ? "" : videoInfo;
        String[] parts = safeInfo.split("&&", 2);
        String title = (parts.length > 0 && !parts[0].trim().isEmpty()) ? parts[0].trim() : "LumaPlay";
        String episode = parts.length > 1 ? parts[1].trim() : "";
        boolean playing = videoView != null && videoView.isPlaying();
        boolean paused = videoView != null && videoView.getCurrentPlayState() == VideoView.STATE_PAUSED;
        String subtitle = episode;
        if (playing || paused) {
            String state = getString(playing ? R.string.accessibility40_playing : R.string.accessibility40_paused);
            subtitle = episode.isEmpty() ? state : state + " · " + episode;
        } else if (episode.isEmpty()) {
            subtitle = getString(R.string.accessibility40_channel);
        }
        // 展开布局
        RemoteViews remoteViews = new RemoteViews(getPackageName(), R.layout.notification_player);
        remoteViews.setTextViewText(R.id.tv_title, title);
        remoteViews.setTextViewText(R.id.tv_subtitle, subtitle);
        remoteViews.setImageViewResource(R.id.iv_play_pause, playing ? R.drawable.ic_notify_pause : R.drawable.ic_notify_play);
        remoteViews.setContentDescription(R.id.iv_play_pause,
                getString(playing ? R.string.local_pause_action : R.string.local_play_action));
        // 创建通知栏操作
        remoteViews.setOnClickPendingIntent(R.id.iv_previous, getPendingIntent(IntentKey.BROADCAST_ACTION_PREV));
        remoteViews.setOnClickPendingIntent(R.id.iv_play_pause, getPendingIntent(IntentKey.BROADCAST_ACTION_PLAYPAUSE));
        remoteViews.setOnClickPendingIntent(R.id.iv_next, getPendingIntent(IntentKey.BROADCAST_ACTION_NEXT));
        remoteViews.setOnClickPendingIntent(R.id.iv_close, getPendingIntent(IntentKey.BROADCAST_ACTION_CLOSE));

        // 普通布局
        RemoteViews remoteViewsSmall = new RemoteViews(getPackageName(), R.layout.notification_player_small);
        remoteViewsSmall.setTextViewText(R.id.tv_title, title);
        remoteViewsSmall.setTextViewText(R.id.tv_subtitle, subtitle);

        NotificationCompat.Builder builder = new NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(title)
                .setContentText(subtitle)
                .setCustomContentView(remoteViewsSmall)
                .setCustomBigContentView(remoteViews)
                .setContentIntent(getPendingIntentActivity())
                .setOngoing(true)
                .setStyle(new NotificationCompat.DecoratedCustomViewStyle());

        return builder.build();
    }

    private PendingIntent getPendingIntentActivity() {
        Intent intent = new Intent(this, DetailActivity.class);
        return PendingIntent.getActivity(this, 1, intent, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }
    public static PendingIntent getPendingIntent(int actionCode) {
        return PendingIntent.getBroadcast(App.getInstance(), actionCode, new Intent(IntentKey.BROADCAST_ACTION).putExtra("action", actionCode).setPackage(App.getInstance().getPackageName()),PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    @Override
    public void onDestroy() {
        EventBus.getDefault().unregister(this);
        videoView = null;
        stopForeground(true);
        super.onDestroy();
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
