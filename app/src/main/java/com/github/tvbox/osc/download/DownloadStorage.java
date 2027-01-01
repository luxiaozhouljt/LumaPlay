package com.github.tvbox.osc.download;

import com.github.tvbox.osc.base.App;
import com.github.tvbox.osc.cache.DownloadEpisode;

import java.io.File;
import java.io.IOException;

/**
 * 应用内缓存(离线缓存)的目录规划与文件清理。
 * 所有缓存都存放在应用私有目录 getExternalFilesDir/offline 下,
 * 并写入 .nomedia,相册/媒体库不会扫描到。
 */
public class DownloadStorage {

    public static File baseDir() {
        File external = App.getInstance().getExternalFilesDir(null);
        File base = new File(external != null ? external : App.getInstance().getFilesDir(), "offline");
        if (!base.exists()) {
            base.mkdirs();
        }
        ensureNoMedia(base);
        return base;
    }

    private static void ensureNoMedia(File dir) {
        File nomedia = new File(dir, ".nomedia");
        if (!nomedia.exists()) {
            try {
                nomedia.createNewFile();
            } catch (Throwable th) {
                th.printStackTrace();
            }
        }
    }

    /** 续传沿用原目录。新目录带任务 ID，避免不同来源、同名剧集共用文件。 */
    public static File episodeDir(DownloadEpisode task) {
        File dir = isOfflinePath(task.localDir) ? new File(task.localDir) : newEpisodeDir(task);
        if (!dir.exists()) {
            dir.mkdirs();
        }
        ensureNoMedia(dir);
        return dir;
    }

    private static File newEpisodeDir(DownloadEpisode task) {
        String vodId = task.vodId;
        String vodName = task.vodName;
        // vodId/vodName 缺失时兜底 unknown,避免目录名出现字面量 null_null
        String safeVodId = vodId == null || vodId.trim().isEmpty() ? "unknown" : vodId.trim();
        String safeVodName = vodName == null || vodName.trim().isEmpty() ? "unknown" : vodName.trim();
        File seriesDir = new File(baseDir(), sanitize(String.format("%s_%s", safeVodId, safeVodName)));
        File flagDir = new File(seriesDir, sanitize(task.flag == null ? "线路" : task.flag));
        return new File(flagDir, String.format("task%d_%03d_%s", task.getId(), task.episodeIndex + 1, sanitize(task.episodeName)));
    }

    /** 分片下载临时目录 */
    public static File partsDir(File episodeDir) {
        File dir = new File(episodeDir, "parts");
        if (!dir.exists()) {
            dir.mkdirs();
        }
        ensureNoMedia(dir);
        return dir;
    }

    public static String sanitize(String name) {
        if (name == null) return "unknown";
        String cleaned = name.replaceAll("[\\\\/:*?\"<>|\\r\\n\\t]", "_").trim();
        if (cleaned.length() > 50) {
            cleaned = cleaned.substring(0, 50);
        }
        if (cleaned.isEmpty() || cleaned.equals(".") || cleaned.equals("..")) cleaned = "unknown";
        return cleaned;
    }

    public static boolean isOfflinePath(String path) {
        return path != null && !path.isEmpty() && offlineRoot(new File(path), false) != null;
    }

    // 外部卷不可用时会写入内部目录。重新挂载后两处已有文件都要可读。
    private static File offlineRoot(File candidate, boolean allowRoot) {
        App app = App.getInstance();
        return offlineRoot(candidate, allowRoot, app.getFilesDir(), app.getExternalFilesDir(null));
    }

    static File offlineRoot(File candidate, boolean allowRoot, File internal, File external) {
        for (File parent : new File[]{internal, external}) {
            if (parent == null) continue;
            File base = new File(parent, "offline");
            if ((allowRoot && candidate.equals(base)) || isChild(base, candidate)) return base;
        }
        return null;
    }

    static boolean isChild(File base, File candidate) {
        if (!candidate.isAbsolute()) return false;
        try {
            return candidate.getCanonicalPath().startsWith(base.getCanonicalPath() + File.separator);
        } catch (IOException | SecurityException invalid) {
            return false;
        }
    }

    public static long dirSize(File dir) {
        long size = 0;
        if (dir == null || !dir.exists()) return 0;
        File[] files = dir.listFiles();
        if (files != null) {
            for (File f : files) {
                if (f.isDirectory()) {
                    size += dirSize(f);
                } else {
                    size += f.length();
                }
            }
        }
        return size;
    }

    public static long totalUsedBytes() {
        File external = App.getInstance().getExternalFilesDir(null);
        return dirSize(new File(App.getInstance().getFilesDir(), "offline"))
                + (external == null ? 0L : dirSize(new File(external, "offline")));
    }

    public static void deleteRecursive(File file) {
        if (file == null) return;
        File base = offlineRoot(file, true);
        if (base == null) return;
        deleteWithin(base, file);
    }

    private static void deleteWithin(File base, File file) {
        File[] files = file.listFiles();
        if (files != null) {
            for (File f : files) {
                if (isChild(base, f)) deleteWithin(base, f);
            }
        }
        file.delete();
    }

    /** 只删除应用离线目录内的空目录。 */
    public static void cleanEmptyParents(File dir) {
        File base = offlineRoot(dir, false);
        if (base == null) return;
        File cur = dir;
        while (cur != null && isChild(base, cur)) {
            File[] files = cur.listFiles();
            if (files != null && files.length > 0) break;
            cur.delete();
            cur = cur.getParentFile();
        }
    }

    public static String formatSize(long bytes) {
        if (bytes < 1024) return bytes + "B";
        if (bytes < 1024 * 1024) return String.format("%.1fKB", bytes / 1024.0);
        if (bytes < 1024L * 1024 * 1024) return String.format("%.1fMB", bytes / 1024.0 / 1024.0);
        return String.format("%.2fGB", bytes / 1024.0 / 1024.0 / 1024.0);
    }
}
