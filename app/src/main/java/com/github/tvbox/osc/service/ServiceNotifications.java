package com.github.tvbox.osc.service;

import android.Manifest;
import android.app.Activity;
import android.app.Notification;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;

import androidx.core.app.NotificationManagerCompat;
import androidx.core.content.ContextCompat;

public final class ServiceNotifications {
    private ServiceNotifications() {}

    /** 仅在明确选择缓存或后台播放时询问一次。拒绝后仍可在应用内查看进度。 */
    public static void requestOnce(Activity activity) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || activity.isFinishing()
                || activity.isDestroyed() || ContextCompat.checkSelfPermission(activity,
                Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) return;
        android.content.SharedPreferences settings =
                activity.getSharedPreferences("notification_settings", Context.MODE_PRIVATE);
        if (settings.getBoolean("asked", false)) return;
        activity.requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 10021);
        settings.edit().putBoolean("asked", true).apply();
    }

    // 用户可以关闭通知。前台服务仍需单独调用 startForeground。
    static void postIfAllowed(Context context, int id, Notification notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            return;
        }
        try {
            NotificationManagerCompat.from(context).notify(id, notification);
        } catch (SecurityException ignored) {
            // 检查和发送之间权限可能被撤销，继续播放或下载。
        }
    }
}
