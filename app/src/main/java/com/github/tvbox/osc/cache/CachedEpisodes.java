package com.github.tvbox.osc.cache;

import com.github.tvbox.osc.api.ApiConfig;
import com.github.tvbox.osc.bean.VodInfo;
import com.github.tvbox.osc.download.DownloadStorage;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** 选集角标和本地播放共用同一套匹配规则。旧下载的下标可能是倒序时的显示位置。 */
public final class CachedEpisodes {
    private CachedEpisodes() {}

    // 详情、离线列表和整组操作共用分组。多个订阅都匹配时保留独立的旧组。
    static void resolveGroups(List<DownloadEpisode> episodes) {
        Map<List<String>, String> owners = new HashMap<>();
        for (DownloadEpisode ep : episodes) {
            String raw = ApiConfig.rawSourceKey(ep.sourceKey);
            if (Objects.equals(raw, ep.sourceKey)) continue;
            List<String> key = Arrays.asList(raw, ep.vodId, ep.flag, ep.vodName);
            owners.merge(key, ep.sourceKey, (a, b) -> a.equals(b) ? a : raw);
        }
        for (DownloadEpisode ep : episodes) {
            if (ep.vodName == null || ep.vodName.trim().isEmpty()) continue;
            ep.groupedSourceKey = owners.get(Arrays.asList(ep.sourceKey, ep.vodId, ep.flag, ep.vodName));
        }
    }

    public static boolean hasFile(DownloadEpisode ep) {
        if (!DownloadStorage.isOfflinePath(ep.localFilePath)) return false;
        File file = new File(ep.localFilePath);
        return file.isFile() && file.length() > 0;
    }

    public static Map<String, DownloadEpisode> byCurrentUrl(VodInfo vod) {
        return byCurrentUrl(vod, RoomDataManger.getDownloadEpisodes(vod.storageKey, vod.id, vod.playFlag, vod.name));
    }

    private static Map<String, DownloadEpisode> byCurrentUrl(VodInfo vod, List<DownloadEpisode> downloads) {
        Map<String, DownloadEpisode> matches = new HashMap<>();
        if (downloads.isEmpty()) return matches;

        Map<String, VodInfo.VodSeries> byUrl = new HashMap<>();
        Map<String, VodInfo.VodSeries> byName = new HashMap<>();
        for (VodInfo.VodSeries item : vod.seriesMap.get(vod.playFlag)) {
            putUnique(byUrl, item.url, item);
            putUnique(byName, item.name, item);
        }

        Map<String, DownloadEpisode> namedDownloads = new HashMap<>();
        for (DownloadEpisode ep : downloads) {
            if (ep.status != DownloadEpisode.STATUS_DONE || !hasFile(ep)) continue;
            if (byUrl.get(ep.rawUrl) != null) {
                putUnique(matches, ep.rawUrl, ep);
            }
            putUnique(namedDownloads, ep.episodeName, ep);
        }

        // 有些源会刷新播放地址。只有当前线路和已下载记录中的集名都唯一时才兜底。
        for (DownloadEpisode ep : namedDownloads.values()) {
            if (ep == null || byUrl.containsKey(ep.rawUrl)) continue;
            VodInfo.VodSeries item = byName.get(ep.episodeName);
            if (item != null && byUrl.get(item.url) == item && !matches.containsKey(item.url)) {
                matches.put(item.url, ep);
            }
        }
        matches.values().removeIf(Objects::isNull);
        return matches;
    }

    /** 选集与入队共用同一份判重规则。已缓存角标仍只认完成的任务。 */
    public static final class Tasks {
        private final Set<String> urls = new HashSet<>();
        private final Set<String> positions = new HashSet<>();
        private final List<DownloadEpisode> stored;

        public Tasks(String key, String vodId, String flag, String title, List<DownloadEpisode> pending) {
            stored = RoomDataManger.getDownloadEpisodes(key, vodId, flag, title);
            for (DownloadEpisode ep : stored) {
                remember(ep);
            }
            for (DownloadEpisode ep : pending) {
                if (Objects.equals(key, ep.sourceKey) && Objects.equals(vodId, ep.vodId)
                        && Objects.equals(flag, ep.flag)) remember(ep);
            }
        }

        public Set<String> completedUrls(VodInfo vod) {
            return byCurrentUrl(vod, stored).keySet();
        }

        private void remember(DownloadEpisode ep) {
            if (ep.rawUrl != null && !ep.rawUrl.trim().isEmpty()) urls.add(ep.rawUrl);
            positions.add(ep.episodeIndex + "|" + ep.episodeName);
        }

        public boolean contains(String url, int index, String name) {
            return urls.contains(url) || positions.contains(index + "|" + name);
        }
    }

    public static List<DownloadEpisode> newTasks(List<DownloadEpisode> tasks, List<DownloadEpisode> pending) {
        Map<String, Tasks> groups = new HashMap<>();
        List<DownloadEpisode> result = new ArrayList<>();
        for (DownloadEpisode ep : tasks) {
            Tasks group = groups.computeIfAbsent(ep.groupKey(),
                    k -> new Tasks(ep.sourceKey, ep.vodId, ep.flag, ep.vodName, pending));
            if (group.contains(ep.rawUrl, ep.episodeIndex, ep.episodeName)) continue;
            group.remember(ep);
            result.add(ep);
        }
        return result;
    }

    private static <T> void putUnique(Map<String, T> map, String key, T value) {
        if (key == null || key.trim().isEmpty()) return;
        map.put(key, map.containsKey(key) ? null : value);
    }
}
