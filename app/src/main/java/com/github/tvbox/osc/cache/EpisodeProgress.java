package com.github.tvbox.osc.cache;

import com.github.tvbox.osc.api.ApiConfig;
import com.github.tvbox.osc.bean.VodInfo;
import com.github.tvbox.osc.util.HawkConfig;
import com.github.tvbox.osc.util.MD5;
import com.orhanobut.hawk.Hawk;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** 详情、在线播放和离线缓存共用的单集续播记录。 */
public final class EpisodeProgress {
    public final String key;
    private final String[] previousKeys;
    private final boolean privateSession = Hawk.get(HawkConfig.PRIVATE_BROWSING, false);
    private Long sessionPosition;

    private EpisodeProgress(String key, String... previousKeys) {
        this.key = key;
        this.previousKeys = previousKeys;
    }

    // 历史只存原地址的标识，不保存可能带临时签名的地址本身。
    public static String urlId(String url) {
        if (url == null || url.trim().isEmpty()) return null;
        return UUID.nameUUIDFromBytes(url.getBytes(StandardCharsets.UTF_8)).toString();
    }

    private static String key(String source, String vodId, String flag, String episode) {
        return "progress/" + urlId(source + "\0" + vodId + "\0" + flag + "\0" + episode);
    }

    private static String legacyKey(String source, String vodId, String flag, int index, String name) {
        return MD5.string2MD5(source + vodId + flag + index + name);
    }

    /** 在恢复排序后定位。地址刷新或没有地址标识的老记录，仅允许用唯一集名兜底。 */
    public static void restore(VodInfo vod, VodInfo record) {
        if (record == null || !Objects.equals(vod.playFlag, record.playFlag)) return;
        List<VodInfo.VodSeries> series = vod.seriesMap.get(vod.playFlag);
        // -1 尚未命中，-2 命中不止一集。
        int byUrl = -1, byName = -1;
        boolean hasName = record.playNote != null && !record.playNote.trim().isEmpty();
        for (int i = 0; i < series.size(); i++) {
            VodInfo.VodSeries item = series.get(i);
            if (record.playUrlId != null && record.playUrlId.equals(urlId(item.url))) {
                byUrl = byUrl == -1 ? i : -2;
            }
            if (hasName && record.playNote.equals(item.name)) {
                byName = byName == -1 ? i : -2;
            }
        }
        if (byUrl < 0 && byName < 0) return;
        vod.playIndex = byUrl >= 0 ? byUrl : byName;
        VodInfo.VodSeries item = series.get(vod.playIndex);
        String rawKey = ApiConfig.rawSourceKey(vod.storageKey);
        if (Objects.equals(record.storageKey, rawKey)) {
            // 只接续已经由历史表核对过片名的旧记录，不能按原站点键全局探测旧进度。
            item.previousProgressKey = record.playUrlId == null
                    ? legacyKey(rawKey, vod.id, vod.playFlag, record.playIndex, record.playNote)
                    : key(rawKey, vod.id, vod.playFlag, record.playUrlId);
        } else if (byUrl == -1 && record.playUrlId != null && Objects.equals(record.storageKey, vod.storageKey)) {
            item.previousProgressKey = key(vod.storageKey, vod.id, vod.playFlag, record.playUrlId);
        }
    }

    public static EpisodeProgress forVideo(VodInfo vod, DownloadEpisode cached) {
        List<VodInfo.VodSeries> series = vod.seriesMap.get(vod.playFlag);
        VodInfo.VodSeries item = series.get(vod.playIndex);
        if (cached != null) {
            return forCached(cached, vod.storageKey, item.previousProgressKey);
        }
        int urls = 0, names = 0;
        for (VodInfo.VodSeries candidate : series) {
            if (Objects.equals(item.url, candidate.url)) urls++;
            if (Objects.equals(item.name, candidate.name)) names++;
        }
        String episode = urls == 1 ? urlId(item.url) : null;
        if (episode == null) {
            int index = vod.reverseSort ? series.size() - 1 - vod.playIndex : vod.playIndex;
            episode = names == 1 && item.name != null && !item.name.trim().isEmpty()
                    ? "name/" + item.name : "index/" + index + "/" + item.name;
        }
        String current = key(vod.storageKey, vod.id, vod.playFlag, episode);
        if (vod.hasLegacyProgress && names == 1 && item.name != null && !item.name.trim().isEmpty()) {
            // 旧播放器按当时的显示下标和集名存储，切换过倒序时还要检查对称下标。
            String raw = ApiConfig.rawSourceKey(vod.storageKey);
            int opposite = series.size() - 1 - vod.playIndex;
            return new EpisodeProgress(current, item.previousProgressKey,
                    legacyKey(raw, vod.id, vod.playFlag, vod.playIndex, item.name),
                    opposite == vod.playIndex ? null : legacyKey(raw, vod.id, vod.playFlag, opposite, item.name));
        }
        return new EpisodeProgress(current, item.previousProgressKey);
    }

    public static EpisodeProgress forDownload(DownloadEpisode ep) {
        if (ep == null) return new EpisodeProgress(null);
        return forCached(ep, ep.groupedSourceKey == null ? ep.sourceKey : ep.groupedSourceKey, null);
    }

    private static EpisodeProgress forCached(DownloadEpisode ep, String target, String previous) {
        if (ep.groupedSourceKey == null && Objects.equals(ep.sourceKey, ApiConfig.rawSourceKey(ep.sourceKey))) {
            String owner = RoomDataManger.findDownloadOwner(ep);
            if (owner != null) {
                if (Objects.equals(target, ep.sourceKey)) target = owner;
                else if (!target.equals(owner)) return new EpisodeProgress(downloadKey(target, ep), previous);
            }
        }
        String current = downloadKey(target, ep);
        if (Objects.equals(target, ep.sourceKey)) {
            return new EpisodeProgress(current, oldDownloadKey(ep), previous);
        }
        if (!Objects.equals(ep.sourceKey, ApiConfig.rawSourceKey(target))
                || (ep.groupedSourceKey != null && !target.equals(ep.groupedSourceKey))) {
            return new EpisodeProgress(current, previous);
        }
        EpisodeProgress progress = new EpisodeProgress(current, downloadKey(ep.sourceKey, ep),
                oldDownloadKey(ep), previous);
        if (progress.canSave()) {
            if (!RoomDataManger.bindLegacyDownload(ep, target, progress))
                return new EpisodeProgress(current, previous);
            ep.sourceKey = target;
        }
        return progress;
    }

    static boolean hasDownloadProgress(String source, DownloadEpisode ep) {
        return read(downloadKey(source, ep)) != null;
    }

    private static String downloadKey(String source, DownloadEpisode ep) {
        String episode = urlId(ep.rawUrl);
        if (episode == null) episode = "index/" + ep.episodeIndex + "/" + ep.episodeName;
        return key(source, ep.vodId, ep.flag, episode);
    }

    private static String oldDownloadKey(DownloadEpisode ep) {
        if (!Objects.equals(ep.sourceKey, ApiConfig.rawSourceKey(ep.sourceKey))) return null;
        return legacyKey(ep.sourceKey, ep.vodId, ep.flag, ep.episodeIndex, ep.episodeName);
    }

    public boolean canSave() {
        return !privateSession && !Hawk.get(HawkConfig.PRIVATE_BROWSING, false);
    }

    public void save(long position) {
        // 清零也要覆盖旧进度，避免下一次又从旧键恢复。无痕重播只重置本次位置。
        if (!canSave()) sessionPosition = position;
        else if (key != null) CacheManager.save(key, position);
    }

    public Long read() {
        if (key == null || sessionPosition != null) return sessionPosition;
        Long position = read(key);
        if (position != null) return position;
        for (String previous : previousKeys) {
            if (previous == null || previous.equals(key)) continue;
            position = read(previous);
            if (position != null) {
                if (canSave()) CacheManager.save(key, position);
                return position;
            }
        }
        return null;
    }

    private static Long read(String key) {
        Object value = CacheManager.getCache(key);
        if (value instanceof Number) return ((Number) value).longValue();
        if (value instanceof String) {
            try {
                return Long.parseLong((String) value);
            } catch (NumberFormatException ignored) {}
        }
        return null;
    }
}
