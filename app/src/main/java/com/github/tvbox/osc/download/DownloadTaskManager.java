package com.github.tvbox.osc.download;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.TextUtils;

import com.github.tvbox.osc.cache.CachedEpisodes;
import com.github.tvbox.osc.cache.DownloadEpisode;
import com.github.tvbox.osc.api.ApiConfig;
import com.github.tvbox.osc.cache.RoomDataManger;
import com.github.tvbox.osc.event.DownloadEvent;
import com.github.tvbox.osc.service.DownloadService;
import com.github.tvbox.osc.util.HawkConfig;
import com.orhanobut.hawk.Hawk;
import com.github.tvbox.osc.base.App;

import org.greenrobot.eventbus.EventBus;

import java.io.File;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 应用内缓存(离线下载)总调度:
 * - 队列: 同时处理 1 集,集内 HLS 分片并发下载
 * - 状态机: 等待→解析中→下载中→(合并)→完成 / 暂停 / 失败
 * - 支持暂停/继续/取消/重试,断点续传精确到分片
 * - 进度通过 EventBus 广播,前台服务展示通知
 */
public class DownloadTaskManager {

    private static volatile DownloadTaskManager instance;

    private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor();
    // 只由 scheduler 访问。启动时缺少订阅的旧任务等待解析，已解析直链仍可续传。
    private final Set<Integer> awaitingSources = new HashSet<>();
    private final AtomicBoolean looping = new AtomicBoolean(false);
    // 队列同时只处理一集。取任务、交接和单集操作共用此锁，避免误停下一集。
    private final Object taskLock = new Object();
    private int activeEpisodeId;
    /** 请求暂停的集数id */
    private final Map<Integer, Boolean> pauseIds = new ConcurrentHashMap<>();
    /** 请求取消的集数id */
    private final Map<Integer, Boolean> cancelIds = new ConcurrentHashMap<>();
    private volatile boolean pausedAll = false;
    private volatile boolean wifiOnly = isWifiOnly();
    private volatile DownloadNetwork network = DownloadNetwork.READY;
    // 即使断网后马上恢复，本次被中断的下载也要回队列，不能变成用户暂停或失败。
    private volatile int interruptVersion;
    /** 失败自动重试: 每集已重试次数与下次重试时间(内存态,不落库,进程重启后手动重试重新计)。
     *  次数给足 6 次:限流型源(防盗链配额)每窗口只能推进几十个分片,已下分片跨尝试累加,多退几次能下完整集 */
    private static final int MAX_AUTO_RETRY = 6;
    private static final long RETRY_DELAY_MS = 5000;
    /** 限流型失败阶梯退避: 403/成批网络重置多为源站配额(实测约放行45个分片后拦截),
     *  5 秒后立刻重试只会撞在同一堵墙上,拉开间隔等配额窗口恢复,每次重试能推进一段 */
    private static final long[] RETRY_DELAYS_THROTTLED = {20_000, 60_000, 180_000, 300_000, 600_000, 600_000};
    private final Map<Integer, Integer> retryCounts = new ConcurrentHashMap<>();
    private final Map<Integer, Long> retryUntil = new ConcurrentHashMap<>();
    private final Handler retryHandler = new Handler(Looper.getMainLooper());

    public static DownloadTaskManager get() {
        if (instance == null) {
            synchronized (DownloadTaskManager.class) {
                if (instance == null) {
                    instance = new DownloadTaskManager();
                }
            }
        }
        return instance;
    }

    private DownloadTaskManager() {
    }

    /** App 启动时把上次异常退出的"下载中"任务重置为暂停;自检"假完成"条目;自动续跑遗留的等待队列 */
    public void recoverOnStart() {
        try {
            // DB 首次打开+全表查询不便宜,全部挪调度线程,冷启动主线程不等数据库
            scheduler.execute(() -> {
                try {
                    List<DownloadEpisode> actives = RoomDataManger.getAllDownloadEpisodes();
                    for (DownloadEpisode t : actives) {
                        if (t.status == DownloadEpisode.STATUS_DOWNLOADING || t.status == DownloadEpisode.STATUS_RESOLVING) {
                            t.status = DownloadEpisode.STATUS_PAUSED;
                            t.updateTime = System.currentTimeMillis();
                            RoomDataManger.updateDownloadEpisode(t);
                        }
                    }
                    // 自检要读文件头,完成后再决定是否续跑
                    sanitizeDoneEpisodes();
                    recoverWaiting();
                } catch (Throwable th) {
                    th.printStackTrace();
                }
            });
        } catch (Throwable th) {
            th.printStackTrace();
        }
    }

    /**
     * 启动自检: 历史上直链下载不校验内容,把 m3u8 播放列表/网页错误页存成了
     * 视频并标成"已缓存"(假完成、无法播放)。文件头嗅探把这些条目打回等待队列,
     * 配合直链 m3u8 嗅探转 HLS,重新下载后即可正常离线播放。
     * 分片模式(索引为 .m3u8)同样有假完成形态:源站死节点把整集"分片"放在
     * 图床上(BMP/JPG 占位图),抽查 parts 文件头识别。
     *
     */
    private void sanitizeDoneEpisodes() {
        int fixed = 0;
        try {
            List<DownloadEpisode> all = RoomDataManger.getAllDownloadEpisodes();
            for (DownloadEpisode t : all) {
                if (!RoomDataManger.checkDownloadFile(t)) continue;
                String reason = null;
                if (t.localFilePath.endsWith(".m3u8")) {
                    reason = segmentPartsBroken(t);
                } else {
                    File f = new File(t.localFilePath);
                    if (!f.exists() || f.length() <= 0) continue;
                    byte[] head = ContentSniff.sniff(f, 512);
                    if (ContentSniff.isM3u8(head) || ContentSniff.isHtml(head)) {
                        reason = "内容非视频";
                    } else if (ContentSniff.isImageHead(head)) {
                        // 老版本可能把"图片头包裹的真视频"直链存成了假完成:能剥出视频就原地剥离保留
                        if (ContentSniff.stripImageWrapper(f) < 0) reason = "内容非视频";
                    } else {
                        reason = null;
                    }
                }
                if (reason == null) continue;
                // 直链假完成把误存文件一并删掉;分片模式保留 parts,
                // 重下时已存在的合法分片会被跳过,垃圾分片(含 BMP)会被重新下载
                if (!t.localFilePath.endsWith(".m3u8")) {
                    new File(t.localFilePath).delete();
                }
                t.status = DownloadEpisode.STATUS_WAITING;
                t.errMsg = null;
                t.totalBytes = 0;
                t.downloadedBytes = 0;
                t.localFilePath = null;
                // 产生假缓存的解析地址大概率是死节点,清掉强制重下时重新解析
                t.resolvedUrl = null;
                t.headersJson = null;
                t.updateTime = System.currentTimeMillis();
                RoomDataManger.updateDownloadEpisode(t);
                fixed++;
                android.util.Log.w("DownloadTask", "自检重置假完成条目(" + reason + "): " + t.displayTitle());
            }
        } catch (Throwable th) {
            th.printStackTrace();
        }
        if (fixed > 0) {
            postChanged();
        }
    }

    /** 分片模式假完成自检: 索引存在且 parts 里均匀抽查最多 6 个分片,
     *  任一是图片/网页头或空文件即判整集为假缓存(源站死节点批量返回占位图) */
    private static String segmentPartsBroken(DownloadEpisode t) {
        File index = new File(t.localFilePath);
        if (!index.exists() || index.length() <= 0) return "索引缺失";
        File[] files = new File(index.getParentFile(), "parts").listFiles();
        if (files == null) return "分片缺失";
        int segCount = 0;
        for (File f : files) {
            if (f.getName().startsWith("seg_")) segCount++;
        }
        if (segCount == 0) return "分片缺失";
        File[] segs = new File[segCount];
        int n = 0;
        for (File f : files) {
            if (f.getName().startsWith("seg_")) segs[n++] = f;
        }
        int samples = Math.min(6, segs.length);
        for (int i = 0; i < samples; i++) {
            File pick = samples == 1 ? segs[0]
                    : segs[Math.round(i * (segs.length - 1) / (float) (samples - 1))];
            if (pick.length() <= 0 || ContentSniff.isGarbageHead(ContentSniff.sniff(pick, 16))) {
                return "分片内容非视频";
            }
        }
        return null;
    }

    private void recoverWaiting() {
        if (pausedAll) return;
        List<DownloadEpisode> waiting = RoomDataManger.waitingDownloads();
        if (waiting.isEmpty()) return;
        if (ApiConfig.get().getSourceBeanList().isEmpty()) {
            boolean firstWait = awaitingSources.isEmpty();
            for (DownloadEpisode task : waiting) {
                if (needsResolver(task.resolvedUrl)) awaitingSources.add(task.getId());
            }
            if (firstWait && !awaitingSources.isEmpty()) {
                // 保留原来的 60 秒启动宽限期，不能在唯一下载线程上 sleep。
                checkRecoveredSources(SystemClock.elapsedRealtime() + 60_000);
            }
        }
        if (!looping.get() && nextWaitingTask() != null) startQueue();
    }

    private void checkRecoveredSources(long deadline) {
        if (pausedAll) {
            awaitingSources.clear();
            return;
        }
        if (SystemClock.elapsedRealtime() < deadline && ApiConfig.get().getSourceBeanList().isEmpty()) {
            scheduler.schedule(() -> checkRecoveredSources(deadline), 1, TimeUnit.SECONDS);
            return;
        }
        // 定时回调前用户可能已暂停或删除任务，不应重新启动前台服务。
        boolean pending = false;
        for (DownloadEpisode task : RoomDataManger.waitingDownloads()) {
            if (awaitingSources.contains(task.getId())) {
                pending = true;
                break;
            }
        }
        awaitingSources.clear();
        if (pending && !looping.get() && nextWaitingTask() != null) startQueue();
    }

    public int enqueue(List<DownloadEpisode> tasks) {
        synchronized (taskLock) {
            // 弹窗打开后或等待首帧时队列可能已改变，判重与插入必须串行。
            tasks = CachedEpisodes.newTasks(tasks, Collections.emptyList());
            if (tasks.isEmpty()) return 0;
            long now = System.currentTimeMillis();
            pausedAll = false;
            for (DownloadEpisode t : tasks) {
                pauseIds.remove(t.getId());
                cancelIds.remove(t.getId());
                clearRetryState(t.getId());
                t.status = DownloadEpisode.STATUS_WAITING;
                if (t.createTime <= 0) t.createTime = now;
                t.updateTime = now;
                RoomDataManger.insertDownloadEpisode(t);
            }
        }
        postChanged();
        startQueue();
        return tasks.size();
    }

    public void pause(int episodeId) {
        synchronized (taskLock) {
            DownloadEpisode task = RoomDataManger.getDownloadEpisode(episodeId);
            if (task == null || cancelIds.containsKey(episodeId)) return;
            if (task.status == DownloadEpisode.STATUS_WAITING) {
                // 排队、断网、退避中的任务没有自己的请求，不能中断正在下载的另一集。
                clearRetryState(episodeId);
                task.status = DownloadEpisode.STATUS_PAUSED;
                task.errMsg = null;
                touch(task);
            } else if (activeEpisodeId == episodeId && (task.status == DownloadEpisode.STATUS_RESOLVING
                    || task.status == DownloadEpisode.STATUS_DOWNLOADING)) {
                pauseIds.put(episodeId, true);
                DownloadHttp.cancelAll();
                return;
            } else {
                return;
            }
        }
        postChanged();
    }

    private void requeue(DownloadEpisode task) {
        int id = task.getId();
        pauseIds.remove(id);
        clearRetryState(id);
        if (task.status == DownloadEpisode.STATUS_FAILED) {
            task.resolvedUrl = null;
            task.headersJson = null;
        }
        task.status = DownloadEpisode.STATUS_WAITING;
        task.errMsg = null;
        touch(task);
    }

    public void resume(int episodeId) {
        synchronized (taskLock) {
            DownloadEpisode task = RoomDataManger.getDownloadEpisode(episodeId);
            if (task == null || (task.status != DownloadEpisode.STATUS_PAUSED
                    && task.status != DownloadEpisode.STATUS_FAILED)) return;
            pausedAll = false;
            requeue(task);
        }
        postChanged();
        startQueue();
    }

    public void cancel(int episodeId) {
        DownloadEpisode task;
        boolean active;
        synchronized (taskLock) {
            task = RoomDataManger.getDownloadEpisode(episodeId);
            if (task == null) return;
            // 先移出队列，慢解析返回后的 Room @Update 不会重新插入已删除的记录。
            RoomDataManger.deleteDownloadEpisode(task);
            active = activeEpisodeId == episodeId;
            if (active) {
                cancelIds.put(episodeId, true);
                DownloadHttp.cancelAll();
            }
        }
        // 活动任务由调度线程退出时清理，避免与文件写入并发。
        if (!active) clearTask(task);
        postChanged();
    }

    public void pauseAll() {
        synchronized (taskLock) {
            pausedAll = true;
            interruptVersion++;
            // 立即继续另一集时，正在退出的那一集仍需完成自己的暂停。
            if (activeEpisodeId != 0) pauseIds.put(activeEpisodeId, true);
            RoomDataManger.pauseWaitingDownloads();
            DownloadHttp.cancelAll();
        }
        postChanged();
    }

    public void resumeAll() {
        boolean hasWaiting = false;
        synchronized (taskLock) {
            pausedAll = false;
            if (activeEpisodeId != 0) pauseIds.remove(activeEpisodeId);
            for (DownloadEpisode task : RoomDataManger.getAllDownloadEpisodes()) {
                if (task.status == DownloadEpisode.STATUS_PAUSED || task.status == DownloadEpisode.STATUS_FAILED) {
                    requeue(task);
                }
                if (task.status == DownloadEpisode.STATUS_WAITING) hasWaiting = true;
            }
        }
        postChanged();
        if (hasWaiting) startQueue();
    }

    public boolean isPausedAll() {
        return pausedAll;
    }

    public boolean isBusyForRestore() {
        return looping.get() || (!pausedAll && hasActiveTasks());
    }

    /** 是否有任务处于 等待/解析/下载 中 */
    public boolean hasActiveTasks() {
        return RoomDataManger.hasActiveDownloads(pausedAll);
    }

    private void startQueue() {
        if (DownloadService.start()) {
            kick();
        } else {
            // 冷启动恢复可能延迟到应用已进入后台。保留任务，等用户主动继续。
            pauseAll();
        }
    }

    private void kick() {
        android.util.Log.d("DownloadTask", "kick looping=" + looping.get() + " pausedAll=" + pausedAll);
        if (looping.compareAndSet(false, true)) {
            scheduler.execute(() -> {
                try {
                    runLoop();
                } finally {
                    looping.set(false);
                }
                // 防止竞态:循环退出瞬间又入了新任务
                if (!pausedAll && !isWaitingForNetwork() && nextWaitingTask() != null) {
                    kick();
                }
            });
        }
    }

    private void runLoop() {
        android.util.Log.d("DownloadTask", "runLoop enter pausedAll=" + pausedAll);
        while (!pausedAll) {
            DownloadEpisode task;
            int attempt;
            if (!checkNetwork()) break;
            synchronized (taskLock) {
                if (pausedAll || isWaitingForNetwork()) break;
                task = nextWaitingTask();
                if (task == null) break;
                activeEpisodeId = task.getId();
                attempt = interruptVersion;
                // 取出与状态切换一起完成，暂停不会在此间隙被旧的等待快照覆盖。
                task.status = DownloadEpisode.STATUS_RESOLVING;
                task.errMsg = null;
                touch(task);
            }
            try {
                postChanged();
                processTask(task, attempt);
            } catch (Throwable th) {
                if (shouldAbort(task.getId(), attempt)) {
                    handleInterruption(task);
                    continue;
                }
                // 单集处理中的意外异常不允许杀死唯一的调度线程,否则整个队列永久卡死
                android.util.Log.e("DownloadTask", "processTask crashed: " + task.displayTitle(), th);
                failOrRetry(task, "任务处理异常，请重试", attempt, -1);
            } finally {
                synchronized (taskLock) {
                    pauseIds.remove(activeEpisodeId);
                    activeEpisodeId = 0;
                }
                if (cancelIds.containsKey(task.getId())) clearTask(task);
            }
        }
        // 注意:这里不能调用 DownloadService.stop()——
        // 外部 stopService 与 startForegroundService 竞态会触发
        // ForegroundServiceDidNotStartInTimeException 崩溃;
        // 服务空队列时自行 stopSelf(见 DownloadService.onDownloadEvent)。
    }

    private DownloadEpisode nextWaitingTask() {
        if (retryUntil.isEmpty() && awaitingSources.isEmpty()) return RoomDataManger.firstWaitingDownload();
        long now = SystemClock.uptimeMillis();
        for (DownloadEpisode task : RoomDataManger.waitingDownloads()) {
            if (awaitingSources.contains(task.getId())) continue;
            Long until = retryUntil.get(task.getId());
            if (until == null || until <= now) return task;
        }
        return null;
    }

    private boolean shouldAbort(int id, int attempt) {
        return attempt != interruptVersion || pausedAll || pauseIds.containsKey(id) || cancelIds.containsKey(id);
    }

    private void handleInterruption(DownloadEpisode task) {
        int id = task.getId();
        synchronized (taskLock) {
            if (cancelIds.containsKey(id)) return;
            boolean paused = pauseIds.remove(id) != null || pausedAll;
            task.status = paused ? DownloadEpisode.STATUS_PAUSED : DownloadEpisode.STATUS_WAITING;
            task.errMsg = null;
            touch(task);
        }
        postChanged();
    }

    private void processTask(DownloadEpisode task, int attempt) {
        int id = task.getId();
        // 解析开始前先响应暂停/取消,点暂停的集不再进入解析
        if (shouldAbort(id, attempt)) {
            handleInterruption(task);
            return;
        }
        // 1. 解析真实地址
        // 本地代理地址(spider 经 127.0.0.1:9978/proxy?do=xx 暴露)依赖 spider 的内存态,
        // 进程重启后必然失效(实测返回 200 空体),每次处理都强制重新解析
        if (needsResolver(task.resolvedUrl)) {
            task.resolvedUrl = null;
            PlayUrlResolver.Result resolved = PlayUrlResolver.resolve(task.sourceKey, task.flag, task.rawUrl);
            if (shouldAbort(id, attempt)) {
                handleInterruption(task);
                return;
            }
            if (!resolved.ok) {
                failOrRetry(task, resolved.errMsg, attempt, -1);
                return;
            }
            task.resolvedUrl = resolved.url;
            task.headersJson = PlayUrlResolver.headersToJson(resolved.headers);
        }
        task.mediaType = task.resolvedUrl != null && task.resolvedUrl.contains(".m3u8")
                ? DownloadEpisode.TYPE_HLS : DownloadEpisode.TYPE_PROGRESSIVE;

        // 2. 准备目录
        // 旧版本重复任务可能共用目录。续传前分开，避免覆盖另一条记录的文件。
        if (!TextUtils.isEmpty(task.localDir) && RoomDataManger.isDownloadDirectoryShared(task)) {
            task.localDir = null;
            task.localFilePath = null;
            task.downloadedBytes = 0;
            task.totalBytes = 0;
        }
        File dir = DownloadStorage.episodeDir(task);
        task.localDir = dir.getAbsolutePath();

        // 3. 下载
        task.status = DownloadEpisode.STATUS_DOWNLOADING;
        touch(task);
        postChanged();
        Map<String, String> headers = PlayUrlResolver.headersFromJson(task.headersJson);
        if (task.mediaType == DownloadEpisode.TYPE_HLS) {
            runHlsTask(task, dir, headers, id, attempt);
            return;
        }
        String ext = ProgressiveDownloader.guessExt(task.resolvedUrl);
        File target = new File(dir, "source." + ext);
        Progress progress = new Progress(id);
        ProgressiveDownloader.ProgressListener listener = (bytes, total) -> {
            task.totalBytes = Math.max(0, total);
            progress.update(bytes, total, -1, -1);
        };
        ProgressiveDownloader.Result r = ProgressiveDownloader.download(task.resolvedUrl, headers, target,
                () -> shouldAbort(id, attempt), listener);
        if (r.cancelled) {
            cancel(id);
            return;
        }
        task.downloadedBytes = target.length();
        if (r.totalBytes > task.downloadedBytes || r.success) task.totalBytes = r.totalBytes;
        if (r.paused || shouldAbort(id, attempt)) {
            handleInterruption(task);
            return;
        }
        if (r.playlistContent) {
            // "直链"实际返回的是 m3u8 播放列表(地址不带 .m3u8 的伪装/代理直链):
            // 删掉误存文件,转 HLS 流水线重新下载
            target.delete();
            task.mediaType = DownloadEpisode.TYPE_HLS;
            touch(task);
            runHlsTask(task, dir, headers, id, attempt);
            return;
        }
        if (!r.success) {
            failOrRetry(task, r.errMsg, attempt, -1);
            return;
        }
        // mp4 直接完成,其它容器尝试无损转封装
        // 先剥防盗链伪装:部分源把真视频存成"占位图头+视频负载"(实测 PNG/BMP 包 TS),
        // 播放器能靠 TS 同步字节容错,不剥离则合并产物损坏
        int stripped = ContentSniff.stripImageWrapper(target);
        if (stripped < 0) {
            target.delete();
            task.downloadedBytes = task.totalBytes = 0;
            failOrRetry(task, "内容无效,非视频文件", attempt, -1);
            return;
        }
        if ("mp4".equals(ext)) {
            task.localFilePath = target.getAbsolutePath();
            task.totalBytes = target.length();
        } else {
            File outFile = new File(dir, "index.mp4");
            postMerging(task);
            if (MediaMerger.remuxToMp4(target, outFile)) {
                target.delete();
                task.localFilePath = outFile.getAbsolutePath();
                task.totalBytes = outFile.length();
            } else {
                outFile.delete();
                task.localFilePath = target.getAbsolutePath();
                task.totalBytes = target.length();
            }
        }
        task.downloadedBytes = task.totalBytes;
        finishTask(task);
    }

    /** HLS 下载→合并→完成收尾(取消/暂停/失败在其中处理) */
    private void runHlsTask(DownloadEpisode task, File dir, Map<String, String> headers, int id, int attempt) {
        Progress progress = new Progress(id);
        task.totalBytes = 0;
        HlsDownloader.ProgressListener listener = (done, total, bytes) -> {
            if (!shouldAbort(id, attempt)) progress.update(bytes, 0, done, total);
        };
        // 签名短时效源(实测解析链接一两分钟内失效,分片下到一半被 CDN 以 401/404 拒绝):
        // 下载中途就地重新解析拿新链接续传,与在线播放每次现解析对齐;已下分片靠续传跳过
        HlsDownloader.PlaylistRefresher refresher = () -> {
            PlayUrlResolver.Result rr = PlayUrlResolver.resolve(task.sourceKey, task.flag, task.rawUrl);
            if (!rr.ok || TextUtils.isEmpty(rr.url)) return null;
            task.resolvedUrl = rr.url;
            task.headersJson = PlayUrlResolver.headersToJson(rr.headers);
            HlsDownloader.Refreshed fresh = new HlsDownloader.Refreshed();
            fresh.url = rr.url;
            fresh.headers = rr.headers;
            return fresh;
        };
        HlsDownloader.Result r = HlsDownloader.download(task.resolvedUrl, headers, dir,
                () -> shouldAbort(id, attempt), listener, refresher);
        if (r.cancelled) {
            cancel(id);
            return;
        }
        if (cancelIds.containsKey(id)) return;
        if (r.paused || shouldAbort(id, attempt)) {
            task.downloadedBytes = DownloadStorage.dirSize(dir);
            handleInterruption(task);
            return;
        }
        if (!r.success) {
            task.downloadedBytes = DownloadStorage.dirSize(dir);
            failOrRetry(task, r.errMsg, attempt, r.segmentsDone);
            return;
        }
        // 4. 合并 MP4(分片已解密拼接,无损转封装)
        postMerging(task);
        File playlistFile = new File(r.localPlaylistPath);
        File mergeInput = new File(r.mergeInputPath);
        File outFile = new File(dir, "index.mp4");
        boolean merged = MediaMerger.mergeToMp4(mergeInput, outFile);
        if (cancelIds.containsKey(id)) return;
        if (pauseIds.containsKey(id) || pausedAll) {
            handleInterruption(task);
            return;
        }
        if (merged) {
            // 删除分片与索引,只保留 MP4
            DownloadStorage.deleteRecursive(DownloadStorage.partsDir(dir));
            playlistFile.delete();
            task.localFilePath = outFile.getAbsolutePath();
            task.totalBytes = outFile.length();
        } else {
            // 降级: 保留分片+本地索引,同样可离线播放
            android.util.Log.w("DownloadTask", "HLS合并回退分片模式: " + task.displayTitle()
                    + " 原因: " + MediaMerger.lastError());
            mergeInput.delete();
            task.localFilePath = playlistFile.getAbsolutePath();
            task.totalBytes = DownloadStorage.dirSize(dir);
        }
        task.downloadedBytes = task.totalBytes;
        finishTask(task);
    }

    private void finishTask(DownloadEpisode task) {
        if (cancelIds.containsKey(task.getId())) return;
        task.status = DownloadEpisode.STATUS_DONE;
        task.errMsg = null;
        clearRetryState(task.getId());
        touch(task);
        DownloadEvent event = new DownloadEvent(DownloadEvent.TYPE_DONE);
        event.episodeId = task.getId();
        event.status = task.status;
        event.title = task.displayTitle();
        event.totalBytes = task.totalBytes;
        EventBus.getDefault().post(event);
        postChanged();
    }

    private void clearTask(DownloadEpisode task) {
        cancelIds.remove(task.getId());
        pauseIds.remove(task.getId());
        clearRetryState(task.getId());
        if (DownloadStorage.isOfflinePath(task.localDir) && !RoomDataManger.isDownloadDirectoryShared(task)) {
            DownloadStorage.deleteRecursive(new File(task.localDir));
            DownloadStorage.cleanEmptyParents(new File(task.localDir));
        }
    }

    private void touch(DownloadEpisode task) {
        synchronized (taskLock) {
            if (pausedAll && task.status == DownloadEpisode.STATUS_WAITING) {
                task.status = DownloadEpisode.STATUS_PAUSED;
            }
            task.updateTime = System.currentTimeMillis();
            RoomDataManger.updateDownloadEpisode(task);
        }
    }

    /** spider 经应用本地代理(127.0.0.1:9978/proxy?do=xx)暴露的地址,生命周期只在当前进程内 */
    static boolean needsResolver(String url) {
        return url == null || url.isEmpty()
                || url.startsWith("http://127.0.0.1") || url.startsWith("http://localhost")
                || url.startsWith("https://127.0.0.1") || url.startsWith("https://localhost");
    }

    /** 网络回调可能晚于请求失败，消耗重试次数前再核对一次。 */
    private void failOrRetry(DownloadEpisode task, String errMsg, int attempt, int attemptSegments) {
        checkNetwork();
        int id = task.getId();
        synchronized (taskLock) {
            if (shouldAbort(id, attempt)) {
                handleInterruption(task);
                return;
            }
            int count = retryCounts.merge(id, 1, Integer::sum);
            if (count > MAX_AUTO_RETRY) {
                clearRetryState(id);
                task.status = DownloadEpisode.STATUS_FAILED;
                task.errMsg = errMsg;
            } else {
                long delay = isThrottledFailure(errMsg, attemptSegments)
                        ? RETRY_DELAYS_THROTTLED[Math.min(count - 1, RETRY_DELAYS_THROTTLED.length - 1)]
                        : RETRY_DELAY_MS;
                task.resolvedUrl = null;
                task.headersJson = null;
                task.status = DownloadEpisode.STATUS_WAITING;
                task.errMsg = "下载失败，自动重试 (" + count + "/" + MAX_AUTO_RETRY + ")";
                long until = SystemClock.uptimeMillis() + delay;
                retryUntil.put(id, until);
                retryHandler.postAtTime(() -> {
                    if (retryUntil.remove(id, until) && !pausedAll && !isWaitingForNetwork()) kick();
                }, until);
            }
            touch(task);
        }
        postChanged();
    }

    /** 限流型失败:显式 403,或单次尝试已推进大量分片后才失败(配额耗尽特征,常表现为成批网络重置);
     *  占位图/假分片型失败(内容无效):源当前解析到的节点是死的,窗口内立刻重试只会重复拿到
     *  同一死节点,同样需要拉开间隔等源站节点轮换。
     *  401/404 同属限流:实测这类防失联 CDN 放行约 4GB 后进入分钟级~小时级封禁窗口,
     *  窗口内重新解析出的新链接同样秒死(分片一律 401),快速重试只会把重试预算烧光;
     *  就地刷新(见 HlsDownloader)负责在放行窗口内吃满每一分钟,这里负责等窗口回来 */
    private static boolean isThrottledFailure(String errMsg, int attemptSegments) {
        if (errMsg != null && (errMsg.contains("HTTP 401") || errMsg.contains("HTTP 404"))) return true;
        if (errMsg != null && errMsg.contains("HTTP 403")) return true;
        if (errMsg != null && errMsg.contains("内容无效")) return true;
        return attemptSegments >= 20;
    }

    private void clearRetryState(int episodeId) {
        retryCounts.remove(episodeId);
        retryUntil.remove(episodeId);
    }

    /** 每次尝试独立计速。多个 HLS 分片可同时回调，忽略迟到的旧进度。 */
    private static final class Progress {
        private final int id;
        private long previousTime = -1;
        private long previousBytes;
        private int previousSegment = -1;

        Progress(int id) {
            this.id = id;
        }

        synchronized void update(long downloaded, long total, int done, int segments) {
            long now = SystemClock.elapsedRealtime();
            if (done < previousSegment || (previousTime >= 0 && now - previousTime < 500)) return;
            DownloadEvent event = new DownloadEvent(DownloadEvent.TYPE_PROGRESS);
            event.episodeId = id;
            event.status = DownloadEpisode.STATUS_DOWNLOADING;
            event.downloadedBytes = downloaded;
            event.totalBytes = Math.max(0, total);
            event.segmentsDone = done;
            event.segmentsTotal = segments;
            if (previousTime >= 0) {
                event.speedBytes = Math.max(0, (downloaded - previousBytes) * 1000 / (now - previousTime));
            }
            previousTime = now;
            previousBytes = downloaded;
            previousSegment = done;
            EventBus.getDefault().post(event);
        }
    }

    private void postChanged() {
        EventBus.getDefault().post(new DownloadEvent(DownloadEvent.TYPE_TASKS_CHANGED));
    }

    /** 通知 UI:该集分片已下完,正在合并/转封装 MP4(状态保持 DOWNLOADING,不落库) */
    private void postMerging(DownloadEpisode task) {
        android.util.Log.d("DownloadTask", "postMerging episode=" + task.getId());
        DownloadEvent event = new DownloadEvent(DownloadEvent.TYPE_MERGING);
        event.episodeId = task.getId();
        event.title = task.vodName;
        EventBus.getDefault().post(event);
    }

    /** 只重试当前剧集分组中的失败任务。 */
    public int retryFailed(String groupKey) {
        int count = 0;
        synchronized (taskLock) {
            for (DownloadEpisode task : RoomDataManger.getAllDownloadEpisodes()) {
                if (task.status != DownloadEpisode.STATUS_FAILED || !task.groupKey().equals(groupKey)) continue;
                pausedAll = false;
                requeue(task);
                count++;
            }
        }
        if (count > 0) {
            postChanged();
            startQueue();
        }
        return count;
    }

    public void onWifiOnlyChanged() {
        wifiOnly = isWifiOnly();
        checkNetwork();
    }

    public boolean isWaitingForWifi() {
        return network == DownloadNetwork.WIFI_REQUIRED;
    }

    public boolean isWaitingForNetwork() {
        return network != DownloadNetwork.READY;
    }

    /** 默认网络变化时唤醒队列，下载前也复核，防止切网回调到达前发起新的分片请求。 */
    public boolean checkNetwork() {
        boolean ready;
        synchronized (taskLock) {
            DownloadNetwork current = currentNetwork();
            ready = current == DownloadNetwork.READY;
            if (network == current) return ready;
            network = current;
            if (!ready) {
                interruptVersion++;
                DownloadHttp.cancelAll();
            } else if (!pausedAll) {
                kick();
            }
        }
        postChanged();
        return ready;
    }

    private boolean isWifiOnly() {
        try {
            return Hawk.get(HawkConfig.DOWNLOAD_WIFI_ONLY, false);
        } catch (Throwable th) {
            return false;
        }
    }

    private DownloadNetwork currentNetwork() {
        ConnectivityManager cm = (ConnectivityManager) App.getInstance().getSystemService(Context.CONNECTIVITY_SERVICE);
        try {
            NetworkCapabilities caps = cm == null ? null : cm.getNetworkCapabilities(cm.getActiveNetwork());
            return DownloadNetwork.of(caps != null, caps != null && caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI),
                    wifiOnly);
        } catch (SecurityException e) {
            // 系统无法提供网络状态时，仍要遵守仅 Wi-Fi 限制。
            return wifiOnly ? DownloadNetwork.WIFI_REQUIRED : DownloadNetwork.READY;
        }
    }
}
