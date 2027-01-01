package com.github.tvbox.osc.ui.activity;

import android.content.Intent;
import android.view.View;

import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.blankj.utilcode.util.GsonUtils;
import com.blankj.utilcode.util.ToastUtils;
import com.chad.library.adapter.base.BaseQuickAdapter;
import com.github.tvbox.osc.R;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.github.tvbox.osc.base.BaseVbActivity;
import com.github.tvbox.osc.bean.VideoInfo;
import com.github.tvbox.osc.cache.DownloadEpisode;
import com.github.tvbox.osc.cache.RoomDataManger;
import com.github.tvbox.osc.databinding.ActivityDownloadBinding;
import com.github.tvbox.osc.download.DownloadTaskManager;
import com.github.tvbox.osc.event.DownloadEvent;
import com.github.tvbox.osc.ui.adapter.DownloadAdapter;
import com.github.tvbox.osc.ui.adapter.DownloadSection;
import com.github.tvbox.osc.ui.fragment.CacheFragment;
import com.github.tvbox.osc.util.FastClickCheckUtil;

import org.greenrobot.eventbus.Subscribe;
import org.greenrobot.eventbus.ThreadMode;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 我的缓存详情页(带 EXTRA_GROUP_KEY 进入):某部剧的集数列表,支持离线播放、暂停/继续/重试/删除。
 * 网格模式(缓存总览)已迁入底部"我的缓存"tab(CacheFragment);不带 groupKey 进入时转跳缓存 tab。
 */
public class DownloadActivity extends BaseVbActivity<ActivityDownloadBinding> {

    public static final String EXTRA_GROUP_KEY = "groupKey";

    private DownloadAdapter mAdapter;
    private volatile String detailGroupKey;
    private volatile String detailSeriesName;
    private boolean resumed;
    private volatile boolean titleApplied = false;
    /** 下载中集数的实时进度(来自 EventBus 事件,数据库不落盘,避免频繁写库) */
    private final Map<Integer, DownloadAdapter.Live> liveProgress = new ConcurrentHashMap<>();
    /** 数据加载后台化:Room 查询 + 目录大小统计都不占主线程 */
    private final ExecutorService loadExecutor = Executors.newSingleThreadExecutor();
    private final AtomicBoolean loadRunning = new AtomicBoolean(false);
    private final AtomicBoolean loadPending = new AtomicBoolean(false);

    @Override
    protected void init() {
        detailGroupKey = getIntent().getStringExtra(EXTRA_GROUP_KEY);
        if (detailGroupKey == null) {
            // 网格模式已迁入底部"我的缓存"tab,裸进入时转跳过去
            Intent intent = new Intent(this, MainActivity.class);
            intent.putExtra(MainActivity.EXTRA_TAB, 2);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            startActivity(intent);
            finish();
            return;
        }
        initView();
    }

    private void initView() {
        RecyclerView rv = mBinding.rvList;
        mBinding.titleBar.setNavigationOnClickListener(v -> finish());
        rv.setLayoutManager(new LinearLayoutManager(this));
        rv.setItemAnimator(null);
        mAdapter = new DownloadAdapter();
        mAdapter.setLiveProgress(liveProgress);
        rv.setAdapter(mAdapter);
        mAdapter.setOnItemClickListener(mItemClickListener);
        mAdapter.setOnItemLongClickListener((adapter, view, position) -> {
            DownloadSection section = mAdapter.getData().get(position);
            if (section.isHeader) return false;
            confirmDelete(section.t);
            return true;
        });
        mAdapter.setOnItemChildClickListener(mEpisodeChildClick);
        mBinding.rightView.setOnClickListener(v -> confirmDeleteSeries());
    }

    private final BaseQuickAdapter.OnItemClickListener mItemClickListener = (adapter, view, position) -> {
        DownloadSection section = mAdapter.getData().get(position);
        if (!section.isHeader && section.t.status == DownloadEpisode.STATUS_DONE) {
            FastClickCheckUtil.check(view);
            playEpisode(section.t.groupKey(), section.t.getId());
        }
    };

    private final BaseQuickAdapter.OnItemChildClickListener mEpisodeChildClick = (adapter, view, position) -> {
        DownloadSection section = mAdapter.getData().get(position);
        FastClickCheckUtil.check(view);
        if (section.isHeader) {
            if (view.getId() == R.id.btnPlayAll) {
                playEpisode(section.groupKey, 0);
            } else if (view.getId() == R.id.btnRetryFailed) {
                loadExecutor.execute(() -> {
                    int n = DownloadTaskManager.get().retryFailed(section.groupKey);
                    if (n > 0) runOnUiThread(() -> ToastUtils.showShort(getResources().getQuantityString(R.plurals.download310_requeued, n, n)));
                });
            }
        } else if (view.getId() == R.id.btnAction) {
            handleEpisodeAction(section.t);
        }
    };

    private void confirmDeleteSeries() {
        List<DownloadSection> sections = mAdapter.getData();
        if (sections.isEmpty()) return;
        List<Integer> ids = new ArrayList<>();
        for (DownloadSection section : sections) {
            if (!section.isHeader) ids.add(section.t.getId());
        }
        confirmDelete(ids, getResources().getQuantityString(R.plurals.offline39_series_message,
                ids.size(), sections.get(0).seriesName, ids.size()));
    }

    private void confirmDelete(DownloadEpisode ep) {
        confirmDelete(Collections.singletonList(ep.getId()),
                getString(R.string.download310_delete_episode, ep.displayTitle().trim()));
    }

    private void confirmDelete(List<Integer> ids, String message) {
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.offline39_delete_one)
                .setMessage(message)
                .setNegativeButton(R.string.offline39_cancel, null)
                .setPositiveButton(R.string.offline39_delete, (dialog, which) -> loadExecutor.execute(() -> {
                    try {
                        for (int id : ids) DownloadTaskManager.get().cancel(id);
                    } catch (RuntimeException e) {
                        runOnUiThread(() -> ToastUtils.showShort(R.string.offline39_delete_error));
                    }
                    CacheFragment.markSizesDirty();
                    loadData();
                }))
                .show();
    }

    private void handleEpisodeAction(DownloadEpisode ep) {
        int id = ep.getId();
        switch (ep.status) {
            case DownloadEpisode.STATUS_WAITING:
            case DownloadEpisode.STATUS_RESOLVING:
            case DownloadEpisode.STATUS_DOWNLOADING:
                loadExecutor.execute(() -> DownloadTaskManager.get().pause(id));
                ToastUtils.showShort(R.string.download310_pause_request);
                break;
            case DownloadEpisode.STATUS_PAUSED:
            case DownloadEpisode.STATUS_FAILED:
                loadExecutor.execute(() -> DownloadTaskManager.get().resume(id));
                break;
            case DownloadEpisode.STATUS_DONE:
                confirmDelete(ep);
                break;
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        if (mAdapter != null) loadData();
    }

    @Override
    protected void onPause() {
        resumed = false;
        super.onPause();
    }

    @Subscribe(threadMode = ThreadMode.MAIN)
    public void onDownloadEvent(DownloadEvent event) {
        DownloadAdapter.Live.update(liveProgress, event);
        if (event.type == DownloadEvent.TYPE_DONE) CacheFragment.invalidateEpisode(event.episodeId);
        if (!resumed || mAdapter == null) return;
        // 进度只更新当前行。暂停、网络变化等结构性事件不能被进度节流吞掉。
        if (event.type == DownloadEvent.TYPE_PROGRESS || event.type == DownloadEvent.TYPE_MERGING) {
            List<DownloadSection> rows = mAdapter.getData();
            for (int i = 0; i < rows.size(); i++) {
                DownloadSection row = rows.get(i);
                if (!row.isHeader && row.t.getId() == event.episodeId) {
                    mAdapter.notifyItemChanged(i);
                    break;
                }
            }
            return;
        }
        loadData();
    }

    /** 数据加载入口:实际工作投到后台单线程串行处理,计算期间又来的刷新记一个待办 */
    private void loadData() {
        loadPending.set(true);
        if (loadExecutor.isShutdown()) {
            return;
        }
        if (!loadRunning.compareAndSet(false, true)) {
            return;
        }
        try {
            loadExecutor.execute(() -> {
                try {
                    while (loadPending.getAndSet(false)) {
                        List<DownloadEpisode> all = RoomDataManger.getAllDownloadEpisodes();
                        applyDetail(all);
                    }
                } catch (Throwable th) {
                    th.printStackTrace();
                } finally {
                    loadRunning.set(false);
                }
                // 最后一轮计算期间又有新事件:补跑一轮
                if (loadPending.get() && !loadExecutor.isShutdown()) {
                    loadData();
                }
            });
        } catch (Throwable th) {
            loadRunning.set(false);
            th.printStackTrace();
        }
    }

    /** 详情模式:只显示该剧的分组头 + 集数列表 */
    private void applyDetail(List<DownloadEpisode> all) {
        List<DownloadEpisode> eps = new ArrayList<>();
        Set<Integer> downloading = new HashSet<>();
        Set<Integer> unavailable = new HashSet<>();
        for (DownloadEpisode ep : all) {
            if (detailGroupKey.equals(ep.groupKey())) {
                if (ep.status == DownloadEpisode.STATUS_DOWNLOADING) downloading.add(ep.getId());
                if (ep.status == DownloadEpisode.STATUS_DONE && !RoomDataManger.checkDownloadFile(ep)) {
                    CacheFragment.invalidateEpisode(ep.getId());
                    // 未挂载的外部卷不改任务状态，重新挂载后仍可播放。
                    if (ep.status == DownloadEpisode.STATUS_DONE) unavailable.add(ep.getId());
                }
                eps.add(ep);
            }
        }
        if (eps.isEmpty()) {
            // 该剧已无任何缓存条目(被删除),直接回到网格
            runOnUiThread(this::finish);
            return;
        }
        Collections.sort(eps, (a, b) -> Integer.compare(a.episodeIndex, b.episodeIndex));
        if (detailSeriesName == null) {
            detailSeriesName = CacheFragment.displayNameOf(eps.get(0));
        }
        DownloadEpisode first = eps.get(0);
        DownloadSection header = new DownloadSection(true);
        header.seriesName = detailSeriesName;
        if (first.flag != null && !first.flag.isEmpty() && !first.flag.equals(detailSeriesName)) {
            header.seriesName += " · " + first.flag;
        }
        header.pic = first.vodPic;
        header.groupKey = first.groupKey();
        int done = 0;
        long size = 0;
        for (DownloadEpisode ep : eps) {
            if (unavailable.contains(ep.getId())) continue;
            if (ep.status == DownloadEpisode.STATUS_DONE) {
                done++;
            }
            //头部大小按真实磁盘占用(含未完成集),完成数只算已完成
            size += CacheFragment.episodeSize(ep, liveProgress.get(ep.getId()));
        }
        header.doneCount = done;
        header.totalCount = eps.size();
        header.sizeBytes = size;
        List<DownloadSection> sections = new ArrayList<>();
        sections.add(header);
        for (DownloadEpisode ep : eps) {
            sections.add(new DownloadSection(ep));
        }
        runOnUiThread(() -> {
            if (!resumed || isFinishing() || isDestroyed()) return;
            liveProgress.keySet().retainAll(downloading);
            if (!titleApplied) {
                titleApplied = true;
                mBinding.titleBar.setTitle(detailSeriesName);
            }
            mAdapter.setUnavailable(unavailable);
            mAdapter.setNewData(sections);
            mBinding.tvEmpty.setVisibility(View.GONE);
        });
    }

    /** 从同一剧集组中已完成的集数构建离线播放列表(复用本地播放器) */
    private void playEpisode(String groupKey, int episodeId) {
        loadExecutor.execute(() -> preparePlaylist(groupKey, episodeId));
    }

    private void preparePlaylist(String groupKey, int episodeId) {
        List<DownloadEpisode> eps = RoomDataManger.getAllDownloadEpisodes();
        List<DownloadEpisode> doneList = new ArrayList<>();
        for (DownloadEpisode ep : eps) {
            if (!groupKey.equals(ep.groupKey()) || ep.status != DownloadEpisode.STATUS_DONE) continue;
            if (RoomDataManger.checkDownloadFile(ep)) doneList.add(ep);
            else CacheFragment.invalidateEpisode(ep.getId());
        }
        // 整剧播放取最早可播集；指定集缺失时绝不回退到其他集。
        Collections.sort(doneList, (a, b) -> Integer.compare(a.episodeIndex, b.episodeIndex));
        int position = episodeId == 0 && !doneList.isEmpty() ? 0 : -1;
        for (int i = 0; i < doneList.size(); i++) {
            if (doneList.get(i).getId() == episodeId) {
                position = i;
                break;
            }
        }
        if (position < 0) {
            runOnUiThread(() -> {
                if (resumed) ToastUtils.showShort(episodeId == 0 ? R.string.download310_none : R.string.download310_unavailable);
            });
            loadData();
            return;
        }
        List<VideoInfo> videoList = new ArrayList<>();
        for (DownloadEpisode ep : doneList) {
            VideoInfo vi = new VideoInfo();
            vi.setId(ep.getId());
            vi.setPath(ep.localFilePath);
            vi.setDisplayName(ep.displayTitle());
            vi.setSize(ep.totalBytes);
            videoList.add(vi);
        }
        Intent intent = new Intent(this, LocalPlayActivity.class);
        intent.putExtra("videoList", GsonUtils.toJson(videoList));
        intent.putExtra("position", position);
        runOnUiThread(() -> {
            if (resumed && !isFinishing() && !isDestroyed()) startActivity(intent);
        });
    }

    @Override
    protected void onDestroy() {
        loadExecutor.shutdown();
        super.onDestroy();
    }
}
