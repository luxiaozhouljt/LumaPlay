package com.github.tvbox.osc.cache;

import android.text.TextUtils;

import com.github.tvbox.osc.api.ApiConfig;
import com.github.tvbox.osc.bean.VodInfo;
import com.github.tvbox.osc.data.AppDataBase;
import com.github.tvbox.osc.data.AppDataManager;
import com.github.tvbox.osc.download.DownloadStorage;
import com.google.gson.ExclusionStrategy;
import com.github.tvbox.osc.util.HawkConfig;
import com.github.tvbox.osc.util.HistoryHelper;
import com.google.gson.FieldAttributes;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import com.orhanobut.hawk.Hawk;
import java.util.ArrayList;
import java.util.List;
import java.util.function.ToIntFunction;

/**
 * @author pj567
 * @date :2021/1/7
 * @description:
 */
public class RoomDataManger {
    private static final ExclusionStrategy vodInfoStrategy = new ExclusionStrategy() {
        @Override
        public boolean shouldSkipField(FieldAttributes field) {
            if (field.getDeclaringClass() == VodInfo.class && field.getName().equals("seriesFlags")) {
                return true;
            }
            if (field.getDeclaringClass() == VodInfo.class && field.getName().equals("seriesMap")) {
                return true;
            }
            return false;
        }

        @Override
        public boolean shouldSkipClass(Class<?> clazz) {
            return false;
        }
    };

    private static final Gson HISTORY_JSON =
            new GsonBuilder().addSerializationExclusionStrategy(vodInfoStrategy).create();

    public static boolean isReadableHistory(VodRecord record) {
        return readHistory(record) != null;
    }

    private static VodInfo readHistory(VodRecord record) {
        if (record == null || TextUtils.isEmpty(record.dataJson)) return null;
        try {
            VodInfo info = HISTORY_JSON.fromJson(record.dataJson, VodInfo.class);
            if (info == null || info.name == null || info.name.trim().isEmpty()) return null;
            if (!TextUtils.isEmpty(record.vodId)) info.id = record.vodId;
            info.storageKey = record.sourceKey;
            info.sourceKey = ApiConfig.rawSourceKey(record.sourceKey);
            if (TextUtils.equals(info.storageKey, info.sourceKey)) info.hasLegacyProgress = true;
            return info;
        } catch (RuntimeException | StackOverflowError invalidJson) {
            // 单行损坏不应阻断其余历史，也不要把用户数据输出到日志。
            return null;
        }
    }

    // 旧记录没有订阅标记，只有原站点、影片 ID 和片名均相符时才接续。
    private static VodRecord findHistory(VodRecordDao dao, String storageKey, String vodId, String name) {
        VodRecord record = dao.getVodRecord(storageKey, vodId);
        String rawKey = ApiConfig.rawSourceKey(storageKey);
        if (record != null || TextUtils.equals(rawKey, storageKey) || TextUtils.isEmpty(name)) return record;
        VodRecord legacy = dao.getVodRecord(rawKey, vodId);
        VodInfo info = readHistory(legacy);
        return info != null && name.equals(info.name) ? legacy : null;
    }

    public static void insertVodRecord(String storageKey, VodInfo vodInfo) {
        AppDataBase db = AppDataManager.get();
        int keep = historyLimit();
        db.runInTransaction(() -> {
            VodRecordDao dao = db.getVodRecordDao();
            VodRecord record = findHistory(dao, storageKey, vodInfo.id, vodInfo.name);
            if (record == null) {
                record = new VodRecord();
            } else {
                VodInfo previous = readHistory(record);
                if (previous != null && TextUtils.equals(previous.name, vodInfo.name)) {
                    vodInfo.hasLegacyProgress |= previous.hasLegacyProgress;
                } else if (previous != null && TextUtils.equals(storageKey, ApiConfig.rawSourceKey(storageKey))) {
                    // 旧下载不能覆盖站点和编号碰巧相同的另一部影片。
                    return;
                }
            }
            record.sourceKey = storageKey;
            record.vodId = vodInfo.id;
            record.updateTime = System.currentTimeMillis();
            record.dataJson = HISTORY_JSON.toJson(vodInfo);
            dao.insert(record);
            trimHistory(dao, keep);
        });
    }

    public static VodInfo getVodInfo(String storageKey, String vodId, String name) {
        return readHistory(findHistory(AppDataManager.get().getVodRecordDao(), storageKey, vodId, name));
    }

    public static void deleteVodRecord(String sourceKey, VodInfo vodInfo) {
        VodRecord record = AppDataManager.get().getVodRecordDao().getVodRecord(sourceKey, vodInfo.id);
        if (record != null) {
            AppDataManager.get().getVodRecordDao().delete(record);
        }
    }

    private static int historyLimit() {
        // 默认与 App、设置页一致，缺失或异常的设置不能把 70 条悄悄裁到 30 条。
        Object value = Hawk.get(HawkConfig.HISTORY_NUM);
        int index = value instanceof Integer ? (Integer) value : 2;
        return HistoryHelper.getHisNum(index >= 0 && index <= 2 ? index : 2);
    }

    public static List<LibraryEntry> getLibraryHistory() {
        return libraryHistory(historyLimit());
    }

    public static List<VodInfo> getAllVodRecord(int limit) {
        int keep = historyLimit();
        List<VodInfo> result = new ArrayList<>();
        for (LibraryEntry entry : libraryHistory(limit < 0 ? keep : Math.min(limit, keep))) {
            result.add(entry.video);
        }
        return result;
    }

    private static List<LibraryEntry> libraryHistory(int limit) {
        AppDataBase db = AppDataManager.get();
        return db.runInTransaction(() -> {
            return readHistoryRows(db.getVodRecordDao(), limit, null);
        });
    }

    // 一次事务内按时间和主键稳定翻页。损坏行不占可读名额，也不参与自动裁剪。
    private static List<LibraryEntry> readHistoryRows(VodRecordDao dao, int limit, List<Integer> excess) {
        List<LibraryEntry> result = new ArrayList<>();
        if (limit == 0) return result;
        int size = excess == null ? limit : limit + 1;
        for (int offset = 0; ; offset += size) {
            List<VodRecord> rows = dao.getPage(size, offset);
            for (VodRecord row : rows) {
                VodInfo info = readHistory(row);
                if (info == null) continue;
                if (result.size() < limit) {
                    result.add(new LibraryEntry(row.getId(), info, row.updateTime));
                    if (excess == null && result.size() == limit) return result;
                } else {
                    excess.add(row.getId());
                }
            }
            if (rows.size() < size) return result;
        }
    }

    /** 调低保留数量后调用。首页、统计和片库读取都不会删除历史。 */
    public static int trimHistory() {
        AppDataBase db = AppDataManager.get();
        int keep = historyLimit();
        return db.runInTransaction(() -> {
            return trimHistory(db.getVodRecordDao(), keep);
        });
    }

    private static int trimHistory(VodRecordDao dao, int keep) {
        if (dao.getCount() <= keep) return 0;
        List<Integer> excess = new ArrayList<>();
        readHistoryRows(dao, keep, excess);
        return deleteBatches(excess, dao::deleteRows);
    }

    public static int deleteHistoryRows(List<Integer> ids) {
        if (ids == null || ids.isEmpty()) return 0;
        List<Integer> snapshot = new ArrayList<>(ids);
        AppDataBase db = AppDataManager.get();
        return db.runInTransaction(() -> {
            return deleteBatches(snapshot, db.getVodRecordDao()::deleteRows);
        });
    }

    public static int deleteCollectRows(List<Integer> ids) {
        if (ids == null || ids.isEmpty()) return 0;
        List<Integer> snapshot = new ArrayList<>(ids);
        AppDataBase db = AppDataManager.get();
        return db.runInTransaction(() -> {
            return deleteBatches(snapshot, db.getVodCollectDao()::deleteRows);
        });
    }

    // 兼容最多 999 个绑定参数的 SQLite。每次调用的所有批次都属于同一事务。
    private static int deleteBatches(List<Integer> ids, ToIntFunction<List<Integer>> delete) {
        int count = 0;
        final int batchSize = 900;
        for (int start = 0; start < ids.size(); start += batchSize) {
            count += delete.applyAsInt(ids.subList(start, Math.min(start + batchSize, ids.size())));
        }
        return count;
    }

    private static VodCollect findCollect(String storageKey, String vodId, String name) {
        VodCollectDao dao = AppDataManager.get().getVodCollectDao();
        VodCollect record = dao.getVodCollect(storageKey, vodId);
        String rawKey = ApiConfig.rawSourceKey(storageKey);
        if (record != null || TextUtils.equals(rawKey, storageKey) || TextUtils.isEmpty(name)) return record;
        VodCollect legacy = dao.getVodCollect(rawKey, vodId);
        return legacy != null && name.equals(legacy.name) ? legacy : null;
    }

    public static void insertVodCollect(String storageKey, VodInfo vodInfo) {
        VodCollect record = findCollect(storageKey, vodInfo.id, vodInfo.name);
        if (record != null) {
            return;
        }
        record = new VodCollect();
        record.sourceKey = storageKey;
        record.vodId = vodInfo.id;
        record.updateTime = System.currentTimeMillis();
        record.name = vodInfo.name;
        record.pic = vodInfo.pic;
        AppDataManager.get().getVodCollectDao().insert(record);
    }

    public static void deleteVodCollect(int id) {
        AppDataManager.get().getVodCollectDao().delete(id);
    }

    public static void deleteVodCollect(String storageKey, VodInfo vodInfo) {
        VodCollect record = findCollect(storageKey, vodInfo.id, vodInfo.name);
        if (record != null) {
            AppDataManager.get().getVodCollectDao().delete(record);
        }
    }

    public static boolean isVodCollect(String storageKey, String vodId, String name) {
        return findCollect(storageKey, vodId, name) != null;
    }

    public static List<VodCollect> getAllVodCollect() {
        return AppDataManager.get().getVodCollectDao().getAll();
    }

    /**
     * 删除全部收藏
     */
    public static void deleteVodCollectAll() {
        AppDataManager.get().getVodCollectDao().deleteAll();
    }

    /**
     * 删除全部历史记录
     */
    public static void deleteVodRecordAll() {
        AppDataManager.get().getVodRecordDao().deleteAll();
    }

    public static void pauseWaitingDownloads() {
        AppDataManager.get().getDownloadEpisodeDao().pauseWaiting(System.currentTimeMillis());
    }

    /** 文件缺失时保留任务，允许在缓存页重试。条件更新避免覆盖已重试或删除的任务。 */
    public static boolean checkDownloadFile(DownloadEpisode episode) {
        if (episode.status != DownloadEpisode.STATUS_DONE) return false;
        if (CachedEpisodes.hasFile(episode)) return true;
        // 卷被移除时无法判定文件是否丢失，保留记录供挂载后重试。
        if (!TextUtils.isEmpty(episode.localFilePath) && !DownloadStorage.isOfflinePath(episode.localFilePath)) {
            return false;
        }
        String reason = "缓存文件缺失，请重试";
        if (AppDataManager.get().getDownloadEpisodeDao()
                .markFileMissing(episode.getId(), reason, System.currentTimeMillis()) > 0) {
            episode.status = DownloadEpisode.STATUS_FAILED;
            episode.downloadedBytes = 0;
            episode.errMsg = reason;
        }
        return false;
    }

    public static List<DownloadEpisode> getAllDownloadEpisodes() {
        List<DownloadEpisode> episodes = AppDataManager.get().getDownloadEpisodeDao().getAll();
        CachedEpisodes.resolveGroups(episodes);
        return episodes;
    }

    public static DownloadEpisode getDownloadEpisode(int id) {
        return AppDataManager.get().getDownloadEpisodeDao().get(id);
    }

    public static boolean hasActiveDownloads(boolean includePaused) {
        return AppDataManager.get().getDownloadEpisodeDao().hasActiveTasks(includePaused);
    }

    public static DownloadEpisode firstWaitingDownload() {
        return AppDataManager.get().getDownloadEpisodeDao().firstWaiting();
    }

    public static List<DownloadEpisode> waitingDownloads() {
        return AppDataManager.get().getDownloadEpisodeDao().getByStatus(DownloadEpisode.STATUS_WAITING);
    }

    /** 按下载记录定位，老播放列表只有文件路径时必须唯一匹配。 */
    public static DownloadEpisode getPlaybackDownload(int id, String path) {
        DownloadEpisode ep;
        if (id > 0) {
            ep = getDownloadEpisode(id);
        } else {
            List<DownloadEpisode> matches = AppDataManager.get().getDownloadEpisodeDao().completedByPath(path);
            ep = matches.size() == 1 ? matches.get(0) : null;
        }
        if (ep == null || ep.status != DownloadEpisode.STATUS_DONE
                || !TextUtils.equals(ep.localFilePath, path)) return null;
        if (!TextUtils.equals(ep.sourceKey, ApiConfig.rawSourceKey(ep.sourceKey))) return ep;
        // 旧记录只在同片、同线路内查找所属订阅，保留旧版分组与进度归属规则。
        List<DownloadEpisode> group = AppDataManager.get().getDownloadEpisodeDao().getByVod(ep.vodId, ep.flag);
        CachedEpisodes.resolveGroups(group);
        for (DownloadEpisode row : group) {
            if (row.getId() == ep.getId() && row.status == DownloadEpisode.STATUS_DONE
                    && TextUtils.equals(row.localFilePath, path)) return row;
        }
        return null;
    }

    // 3.1.6/7 可能已经从详情页播放过旧文件，但下载表里还没有带订阅标记的新集。
    static String findDownloadOwner(DownloadEpisode ep) {
        if (TextUtils.isEmpty(ep.vodName) || TextUtils.isEmpty(ep.rawUrl)) return null;
        String owner = null;
        for (VodRecord record : AppDataManager.get().getVodRecordDao().getByVodId(ep.vodId)) {
            if (TextUtils.equals(record.sourceKey, ep.sourceKey)
                    || !TextUtils.equals(ApiConfig.rawSourceKey(record.sourceKey), ep.sourceKey)) continue;
            VodInfo info = readHistory(record);
            if (info == null || !ep.vodName.equals(info.name)
                    || !EpisodeProgress.hasDownloadProgress(record.sourceKey, ep)) continue;
            if (owner != null && !owner.equals(record.sourceKey)) return ep.sourceKey;
            owner = record.sourceKey;
        }
        return owner;
    }

    // 首次实际播放才绑定。只更新归属列，进度和归属同时提交，保留文件路径及任务状态。
    static boolean bindLegacyDownload(DownloadEpisode ep, String storageKey, EpisodeProgress progress) {
        AppDataBase db = AppDataManager.get();
        return db.runInTransaction(() -> {
            if (db.getDownloadEpisodeDao().bindLegacyDownload(ep.getId(), ep.sourceKey, storageKey) == 0)
                return false;
            progress.read();
            return true;
        });
    }

    public static boolean isDownloadDirectoryShared(DownloadEpisode task) {
        return AppDataManager.get().getDownloadEpisodeDao().isDirectoryShared(task.localDir, task.getId());
    }

    public static List<DownloadEpisode> getDownloadEpisodes(String storageKey, String vodId, String flag, String title) {
        String raw = ApiConfig.rawSourceKey(storageKey);
        List<DownloadEpisode> episodes = AppDataManager.get().getDownloadEpisodeDao().getByVod(vodId, flag);
        CachedEpisodes.resolveGroups(episodes);
        episodes.removeIf(ep -> !TextUtils.equals(storageKey, ep.sourceKey)
                && (!TextUtils.equals(raw, ep.sourceKey) || title == null || title.trim().isEmpty()
                    || !title.equals(ep.vodName)
                    || (ep.groupedSourceKey != null && !storageKey.equals(ep.groupedSourceKey))));
        return episodes;
    }

    public static DownloadEpisode getCompletedEpisode(String sourceKey, String vodId, String flag, int episodeIndex) {
        return AppDataManager.get().getDownloadEpisodeDao().getCompleted(sourceKey, vodId, flag, episodeIndex);
    }

    public static DownloadEpisode getCompletedEpisodeByRawUrl(String rawUrl) {
        return AppDataManager.get().getDownloadEpisodeDao().getCompletedByRawUrl(rawUrl);
    }

    public static DownloadEpisode getCompletedEpisodeByUrl(String url) {
        return AppDataManager.get().getDownloadEpisodeDao().getCompletedByUrl(url);
    }

    public static void insertDownloadEpisode(DownloadEpisode episode) {
        AppDataManager.get().getDownloadEpisodeDao().insert(episode);
    }

    public static void updateDownloadEpisode(DownloadEpisode episode) {
        AppDataManager.get().getDownloadEpisodeDao().update(episode);
    }

    public static void deleteDownloadEpisode(DownloadEpisode episode) {
        AppDataManager.get().getDownloadEpisodeDao().delete(episode);
    }

}
