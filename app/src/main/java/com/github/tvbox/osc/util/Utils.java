package com.github.tvbox.osc.util;

import android.os.Build;

import androidx.appcompat.app.AppCompatDelegate;

import com.github.tvbox.osc.bean.VodInfo;

import java.util.Formatter;
import java.util.List;
import java.util.Locale;


public class Utils {

    public static boolean supportsPiPMode() {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.O;
    }

    public static int getSeriesSpanCount(List<VodInfo.VodSeries> list) {
        if (list == null || list.isEmpty()) return 2;
        int total = 0;
        int maxLen = 0;
        for (VodInfo.VodSeries item : list) {
            int len = (item != null && item.name != null) ? item.name.length() : 0;
            total += len;
            if (len > maxLen) maxLen = len;
        }
        double avg = (double) total / list.size();
        // 严禁退化为 1 列竖排，长标题固定 2 列等宽网格，短集名 3/4 列等宽网格
        if (maxLen >= 7 || avg >= 5.5) return 2;
        if (avg >= 3.5) return 3;
        return 4;
    }

    public static String stringForTime(long timeMs) {
//        if (timeMs <= 0 || timeMs >= 24 * 60 * 60 * 1000) {
//            return "00:00";
//        }
        long totalSeconds = timeMs / 1000;
        long seconds = totalSeconds % 60;
        long minutes = (totalSeconds / 60) % 60;
        long hours = totalSeconds / 3600;
        StringBuilder stringBuilder = new StringBuilder();
        Formatter mFormatter = new Formatter(stringBuilder, Locale.getDefault());
        if (hours > 0) {
            return mFormatter.format("%d:%02d:%02d", hours, minutes, seconds).toString();
        } else {
            return mFormatter.format("%02d:%02d", minutes, seconds).toString();
        }
    }

    public static boolean isDarkTheme(){
        return true;
    }

    public static void initTheme(){
        AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_YES);
    }
}
