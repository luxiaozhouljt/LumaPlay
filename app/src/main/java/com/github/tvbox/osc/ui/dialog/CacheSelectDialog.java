package com.github.tvbox.osc.ui.dialog;

import android.app.Activity;
import android.content.Context;
import android.text.TextUtils;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.blankj.utilcode.util.ScreenUtils;
import com.blankj.utilcode.util.ToastUtils;
import com.github.tvbox.osc.R;
import com.github.tvbox.osc.service.ServiceNotifications;
import com.github.tvbox.osc.bean.VodInfo;
import com.github.tvbox.osc.cache.CachedEpisodes;
import com.github.tvbox.osc.cache.DownloadEpisode;
import com.github.tvbox.osc.download.DownloadTaskManager;
import com.github.tvbox.osc.ui.activity.DetailActivity;
import com.github.tvbox.osc.ui.adapter.CacheSelectAdapter;
import com.github.tvbox.osc.util.Utils;
import com.lxj.xpopup.core.BottomPopupView;

import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * 应用内缓存选集弹窗:支持全选/反选/仅当前集,确认后进入下载队列。
 */
public class CacheSelectDialog extends BottomPopupView {

    private final VodInfo mVodInfo;
    private final List<DownloadEpisode> mPending;
    private CacheSelectAdapter mAdapter;
    private TextView tvConfirm;

    public CacheSelectDialog(@NonNull @NotNull Context context, VodInfo vodInfo, List<DownloadEpisode> pending) {
        super(context);
        mVodInfo = vodInfo;
        mPending = pending;
    }

    @Override
    protected int getImplLayoutId() {
        return R.layout.dialog_cache_select;
    }

    @Override
    protected void onCreate() {
        super.onCreate();
        // XPopup 底部弹窗不避让导航栏 inset,三键导航下底部按钮会被遮;
        // 按系统 navigation_bar_height 补内边距(手势导航时该值为 0 自然退化)
        android.view.View root = findViewById(R.id.llRoot);
        if (root != null) {
            android.content.res.Resources res = getContext().getResources();
            int navResId = res.getIdentifier("navigation_bar_height", "dimen", "android");
            int navH = navResId > 0 ? res.getDimensionPixelSize(navResId) : 0;
            if (navH > 0) {
                root.setPadding(root.getPaddingLeft(), root.getPaddingTop(),
                        root.getPaddingRight(), root.getPaddingBottom() + navH);
            }
        }
        TextView tvSubTitle = findViewById(R.id.tvSubTitle);
        tvSubTitle.setText((mVodInfo.name == null ? "" : mVodInfo.name) + " · " + mVodInfo.playFlag);

        RecyclerView rv = findViewById(R.id.rvEpisodes);
        rv.setLayoutManager(new GridLayoutManager(getContext(), 4));
        mAdapter = new CacheSelectAdapter();
        List<CacheSelectAdapter.Item> items = new ArrayList<>();
        List<VodInfo.VodSeries> series = mVodInfo.seriesMap.get(mVodInfo.playFlag);
        CachedEpisodes.Tasks tasks = new CachedEpisodes.Tasks(mVodInfo.storageKey, mVodInfo.id,
                mVodInfo.playFlag, mVodInfo.name, mPending);
        Set<String> cachedUrls = tasks.completedUrls(mVodInfo);
        for (int i = 0; i < series.size(); i++) {
            CacheSelectAdapter.Item item = new CacheSelectAdapter.Item();
            item.name = series.get(i).name;
            item.index = i;
            item.checked = false;
            item.cached = cachedUrls.contains(series.get(i).url);
            int index = mVodInfo.reverseSort ? series.size() - 1 - i : i;
            item.unavailable = item.cached || tasks.contains(series.get(i).url, index, item.name);
            items.add(item);
        }
        mAdapter.setNewData(items);
        rv.setAdapter(mAdapter);

        tvConfirm = findViewById(R.id.tvConfirm);
        updateConfirmText();

        mAdapter.setOnItemClickListener((adapter, view, position) -> {
            CacheSelectAdapter.Item item = mAdapter.getData().get(position);
            if (item.unavailable) {
                ToastUtils.showShort(item.cached ? "该集已缓存" : "该集已有缓存任务");
                return;
            }
            item.checked = !item.checked;
            mAdapter.notifyItemChanged(position);
            updateConfirmText();
        });

        findViewById(R.id.tvSelectAll).setOnClickListener(v -> {
            boolean all = true;
            for (CacheSelectAdapter.Item item : mAdapter.getData()) {
                if (!item.unavailable && !item.checked) {
                    all = false;
                    break;
                }
            }
            for (CacheSelectAdapter.Item item : mAdapter.getData()) {
                if (!item.unavailable) item.checked = !all;
            }
            mAdapter.notifyDataSetChanged();
            updateConfirmText();
        });
        findViewById(R.id.tvSelectInvert).setOnClickListener(v -> {
            for (CacheSelectAdapter.Item item : mAdapter.getData()) {
                if (!item.unavailable) item.checked = !item.checked;
            }
            mAdapter.notifyDataSetChanged();
            updateConfirmText();
        });
        findViewById(R.id.tvSelectCurrent).setOnClickListener(v -> {
            for (CacheSelectAdapter.Item item : mAdapter.getData()) {
                item.checked = item.index == mVodInfo.playIndex && !item.unavailable;
            }
            mAdapter.notifyDataSetChanged();
            updateConfirmText();
        });

        tvConfirm.setOnClickListener(v -> {
            List<CacheSelectAdapter.Item> selected = new ArrayList<>();
            for (CacheSelectAdapter.Item item : mAdapter.getData()) {
                if (item.checked) selected.add(item);
            }
            if (selected.isEmpty()) {
                ToastUtils.showShort("请先选择要缓存的剧集");
                return;
            }
            startDownload(selected);
        });

        findViewById(R.id.tvUse1DM).setOnClickListener(v -> {
            dismiss();
            if (getContext() instanceof DetailActivity) {
                ((DetailActivity) getContext()).use1DMDownload();
            }
        });
    }

    private void updateConfirmText() {
        int count = 0;
        for (CacheSelectAdapter.Item item : mAdapter.getData()) {
            if (item.checked) count++;
        }
        tvConfirm.setText("开始缓存(" + count + "集)");
    }

    private void startDownload(List<CacheSelectAdapter.Item> selected) {
        if (TextUtils.isEmpty(mVodInfo.id)) {
            // 缺 id 的任务会落进 null_null 目录且分组/续播/优先播本地全部失效,直接拒绝
            ToastUtils.showShort("该数据源未返回影片ID,暂不支持缓存");
            return;
        }
        if (getContext() instanceof Activity) {
            ServiceNotifications.requestOnce((Activity) getContext());
        }
        List<DownloadEpisode> tasks = new ArrayList<>();
        List<VodInfo.VodSeries> series = mVodInfo.seriesMap.get(mVodInfo.playFlag);
        for (CacheSelectAdapter.Item item : selected) {
            VodInfo.VodSeries vs = series.get(item.index);
            DownloadEpisode task = new DownloadEpisode();
            task.sourceKey = mVodInfo.storageKey;
            task.vodId = mVodInfo.id;
            task.vodName = mVodInfo.name;
            task.vodPic = mVodInfo.pic;
            task.flag = mVodInfo.playFlag;
            task.episodeName = vs.name;
            // 下载目录和离线历史固定使用片源原始顺序。
            task.episodeIndex = mVodInfo.reverseSort ? series.size() - 1 - item.index : item.index;
            task.rawUrl = vs.url;
            tasks.add(task);
        }
        if (getContext() instanceof DetailActivity) {
            // 下载门控:开始播放后才会自动开始下载(未播放过则先暂存)
            ((DetailActivity) getContext()).queueDownloadAfterPlay(tasks);
        } else {
            int added = DownloadTaskManager.get().enqueue(tasks);
            ToastUtils.showShort(added > 0 ? R.string.download310_added : R.string.download310_already_added);
        }
        dismiss();
    }
}
