package com.github.tvbox.osc.ui.adapter;

import android.content.res.Resources;
import android.text.TextUtils;
import android.view.View;
import android.widget.ImageView;
import android.widget.TextView;

import com.bumptech.glide.Glide;
import com.chad.library.adapter.base.BaseSectionQuickAdapter;
import com.chad.library.adapter.base.BaseViewHolder;
import com.github.tvbox.osc.R;
import com.github.tvbox.osc.cache.DownloadEpisode;
import com.github.tvbox.osc.download.DownloadStorage;
import com.github.tvbox.osc.download.DownloadTaskManager;
import com.github.tvbox.osc.event.DownloadEvent;
import com.google.android.material.progressindicator.LinearProgressIndicator;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Map;
import java.util.Set;

/**
 * 我的缓存列表:剧集分组(头) + 集数条目
 */
public class DownloadAdapter extends BaseSectionQuickAdapter<DownloadSection, BaseViewHolder> {

    /** 下载中的实时进度(EventBus 事件驱动,不走数据库)。
     *  缓存页后台加载线程也会读(算角标时取实时字节),字段用 volatile 保证可见性 */
    public static class Live {
        public volatile long downloadedBytes;
        public volatile long totalBytes;
        public volatile long speedBytes;
        public volatile int segmentsDone = -1;
        public volatile int segmentsTotal = -1;
        /** 分片已下完,正在合并/转封装 MP4(收到新进度或完成时清掉) */
        public volatile boolean merging;

        public static void update(Map<Integer, Live> map, DownloadEvent event) {
            if (event.type == DownloadEvent.TYPE_DONE) {
                map.remove(event.episodeId);
            } else if (event.type == DownloadEvent.TYPE_MERGING) {
                map.computeIfAbsent(event.episodeId, id -> new Live()).merging = true;
            } else if (event.type == DownloadEvent.TYPE_PROGRESS) {
                Live live = map.computeIfAbsent(event.episodeId, id -> new Live());
                live.merging = false;
                live.downloadedBytes = event.downloadedBytes;
                live.totalBytes = event.totalBytes;
                live.speedBytes = event.speedBytes;
                live.segmentsDone = event.segmentsDone;
                live.segmentsTotal = event.segmentsTotal;
            }
        }
    }

    private Map<Integer, Live> liveMap;
    private Set<Integer> unavailable = Collections.emptySet();

    public void setUnavailable(Set<Integer> ids) {
        unavailable = ids;
    }

    public void setLiveProgress(Map<Integer, Live> map) {
        this.liveMap = map;
    }

    public DownloadAdapter() {
        super(R.layout.item_cache_episode, R.layout.item_cache_series, new ArrayList<>());
    }

    private static int networkWaitReason() {
        DownloadTaskManager manager = DownloadTaskManager.get();
        if (manager.isWaitingForWifi()) return R.string.offline39_wifi;
        if (manager.isWaitingForNetwork()) return R.string.offline39_network;
        return 0;
    }

    private static int failureReason(String error) {
        // 解析器和网络异常可能包含完整地址、请求参数等，仅显示已知类别。
        if (error == null) return R.string.download310_failed;
        if (error.startsWith("缓存文件缺失")) return R.string.download310_missing;
        if (error.startsWith("直播流") || error.contains("不支持")) return R.string.download310_unsupported;
        if (error.startsWith("下载不完整")) return R.string.download310_incomplete;
        if (error.startsWith("播放列表") || error.startsWith("分片")) return R.string.download310_segments_failed;
        return R.string.download310_network_failed;
    }

    @Override
    protected void convert(BaseViewHolder helper, DownloadSection section) {
        Resources strings = helper.itemView.getResources();
        DownloadEpisode ep = section.t;
        TextView tvName = helper.getView(R.id.tvEpName);
        TextView tvState = helper.getView(R.id.tvEpState);
        TextView btnAction = helper.getView(R.id.btnAction);
        LinearProgressIndicator pb = helper.getView(R.id.pbProgress);
        tvName.setText(ep.episodeName);
        btnAction.setVisibility(View.VISIBLE);
        int progress = 0;
        switch (ep.status) {
            case DownloadEpisode.STATUS_WAITING:
                int wait = networkWaitReason();
                tvState.setText(wait != 0 ? wait : TextUtils.isEmpty(ep.errMsg)
                        ? R.string.download310_waiting : R.string.download310_interrupted);
                btnAction.setText(R.string.download310_pause);
                pb.setVisibility(View.GONE);
                break;
            case DownloadEpisode.STATUS_RESOLVING:
                tvState.setText(R.string.download310_resolving);
                btnAction.setText(R.string.download310_pause);
                pb.setVisibility(View.VISIBLE);
                pb.setIndeterminate(true);
                break;
            case DownloadEpisode.STATUS_DOWNLOADING: {
                pb.setVisibility(View.VISIBLE);
                Live live = liveMap != null ? liveMap.get(ep.getId()) : null;
                if (live != null && live.merging) {
                    // 合并/转封装期间:不确定进度条,无速度概念,隐藏操作按钮
                    tvState.setText(R.string.download310_merging);
                    pb.setIndeterminate(true);
                    btnAction.setVisibility(View.GONE);
                    break;
                }
                long done = live != null ? live.downloadedBytes : ep.downloadedBytes;
                long total = live != null ? live.totalBytes : ep.totalBytes;
                long speed = live != null ? live.speedBytes : 0;
                String speedText = speed > 0 ? " · " + DownloadStorage.formatSize(speed) + "/s" : "";
                if (total > 0) {
                    progress = (int) Math.min(100, done * 100 / total);
                    tvState.setText(DownloadStorage.formatSize(done) + "/"
                            + DownloadStorage.formatSize(total) + speedText);
                    pb.setIndeterminate(false);
                } else if (live != null && live.segmentsTotal > 0) {
                    // HLS 分片模式:显示分片进度代替无限动画
                    progress = (int) Math.min(100, live.segmentsDone * 100 / live.segmentsTotal);
                    tvState.setText(strings.getString(R.string.download310_segments, live.segmentsDone,
                            live.segmentsTotal, DownloadStorage.formatSize(done)) + speedText);
                    pb.setIndeterminate(false);
                } else {
                    tvState.setText(done > 0
                            ? strings.getString(R.string.download310_bytes, DownloadStorage.formatSize(done))
                            : strings.getString(R.string.download310_downloading));
                    pb.setIndeterminate(true);
                }
                btnAction.setText(R.string.download310_pause);
                pb.setProgress(progress);
                break;
            }
            case DownloadEpisode.STATUS_PAUSED:
                pb.setVisibility(ep.totalBytes > 0 ? View.VISIBLE : View.GONE);
                pb.setIndeterminate(false);
                progress = ep.totalBytes > 0 ? (int) Math.min(100, ep.downloadedBytes * 100 / ep.totalBytes) : 0;
                pb.setProgress(progress);
                String pausedText = ep.totalBytes > 0 ? strings.getString(R.string.download310_progress, progress)
                        : strings.getString(R.string.offline39_paused);
                if (ep.totalBytes <= 0 && ep.downloadedBytes > 0) {
                    pausedText += " · " + strings.getString(R.string.download310_bytes, DownloadStorage.formatSize(ep.downloadedBytes));
                }
                tvState.setText(pausedText);
                btnAction.setText(R.string.download310_resume);
                break;
            case DownloadEpisode.STATUS_FAILED:
                pb.setVisibility(View.GONE);
                tvState.setText(failureReason(ep.errMsg));
                btnAction.setText(R.string.download310_retry);
                break;
            case DownloadEpisode.STATUS_DONE:
            default:
                pb.setVisibility(View.GONE);
                if (unavailable.contains(ep.getId())) {
                    tvState.setText(R.string.download310_storage);
                } else {
                    int label = ep.localFilePath != null && ep.localFilePath.endsWith(".m3u8")
                            ? R.string.download310_hls : R.string.download310_done;
                    tvState.setText(strings.getString(label, DownloadStorage.formatSize(ep.totalBytes)));
                }
                btnAction.setText(R.string.offline39_delete);
                break;
        }
        helper.addOnClickListener(R.id.btnAction);
    }

    @Override
    protected void convertHead(BaseViewHolder helper, DownloadSection section) {
        TextView tvName = helper.getView(R.id.tvSeriesName);
        TextView tvState = helper.getView(R.id.tvSeriesState);
        ImageView ivPic = helper.getView(R.id.ivPic);
        TextView btnRetryFailed = helper.getView(R.id.btnRetryFailed);
        helper.getView(R.id.btnPlayAll).setVisibility(section.doneCount > 0 ? View.VISIBLE : View.GONE);
        tvName.setText(section.seriesName);
        Resources strings = helper.itemView.getResources();
        tvState.setText(strings.getString(R.string.offline39_progress, section.doneCount, section.totalCount)
                + " · " + DownloadStorage.formatSize(section.sizeBytes));
        // 统计本组失败集,有失败才显示一键重试按钮(episode section 的分组 key 要经 t.groupKey() 取)
        int failed = 0;
        for (DownloadSection s : getData()) {
            if (!s.isHeader && s.t != null
                    && section.groupKey.equals(s.t.groupKey())
                    && s.t.status == DownloadEpisode.STATUS_FAILED) {
                failed++;
            }
        }
        if (failed > 0) {
            btnRetryFailed.setVisibility(View.VISIBLE);
            btnRetryFailed.setText(strings.getString(R.string.download310_retry_group, failed));
        } else {
            btnRetryFailed.setVisibility(View.GONE);
        }
        ivPic.setVisibility(TextUtils.isEmpty(section.pic) ? View.GONE : View.VISIBLE);
        if (!TextUtils.isEmpty(section.pic)) {
            Glide.with(ivPic.getContext()).load(section.pic).placeholder(R.color.bg_gray).into(ivPic);
        }
        helper.addOnClickListener(R.id.btnPlayAll);
        helper.addOnClickListener(R.id.btnRetryFailed);
    }
}
