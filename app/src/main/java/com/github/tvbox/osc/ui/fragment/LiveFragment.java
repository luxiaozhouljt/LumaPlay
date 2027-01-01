package com.github.tvbox.osc.ui.fragment;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.IntEvaluator;
import android.animation.ObjectAnimator;
import android.net.Uri;
import android.os.Bundle;
import android.os.CountDownTimer;
import android.os.Handler;
import android.text.TextUtils;
import android.util.Base64;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.recyclerview.widget.RecyclerView;

import com.blankj.utilcode.util.ConvertUtils;
import com.blankj.utilcode.util.ScreenUtils;
import com.blankj.utilcode.util.ToastUtils;
import com.chad.library.adapter.base.BaseQuickAdapter;
import com.github.tvbox.osc.R;
import com.github.tvbox.osc.api.ApiConfig;
import com.github.tvbox.osc.base.App;
import com.github.tvbox.osc.base.BaseLazyFragment;
import com.github.tvbox.osc.bean.CastVideo;
import com.github.tvbox.osc.bean.LiveChannelGroup;
import com.github.tvbox.osc.bean.LiveChannelItem;
import com.github.tvbox.osc.bean.LivePlayerManager;
import com.github.tvbox.osc.bean.LiveSettingGroup;
import com.github.tvbox.osc.bean.LiveSettingItem;
import com.github.tvbox.osc.player.controller.LiveNewController;
import com.github.tvbox.osc.ui.activity.MainActivity;
import com.github.tvbox.osc.ui.adapter.LiveChannelGroupNewAdapter;
import com.github.tvbox.osc.ui.adapter.LiveChannelItemNewAdapter;
import com.github.tvbox.osc.ui.adapter.LiveSettingGroupAdapter;
import com.github.tvbox.osc.ui.adapter.LiveSettingItemAdapter;
import com.github.tvbox.osc.ui.dialog.AllChannelsRightDialog;
import com.github.tvbox.osc.ui.dialog.CastListDialog;
import com.github.tvbox.osc.ui.dialog.LivePasswordDialog;
import com.github.tvbox.osc.ui.dialog.LiveSettingDialog;
import com.github.tvbox.osc.ui.dialog.LiveSettingRightDialog;
import com.github.tvbox.osc.ui.tv.widget.ViewObj;
import com.github.tvbox.osc.ui.widget.LinearSpacingItemDecoration;
import com.github.tvbox.osc.ui.widget.PlayerMenuView;
import com.github.tvbox.osc.ui.widget.PlayerTitleView;
import com.github.tvbox.osc.util.FastClickCheckUtil;
import com.github.tvbox.osc.util.HawkConfig;
import com.github.tvbox.osc.util.live.LiveSourceCycle;
import com.lxj.xpopup.XPopup;
import com.lxj.xpopup.core.BasePopupView;
import com.lxj.xpopup.enums.PopupPosition;
import com.orhanobut.hawk.Hawk;
import com.owen.tvrecyclerview.widget.TvRecyclerView;
import com.owen.tvrecyclerview.widget.V7LinearLayoutManager;

import java.nio.charset.StandardCharsets;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Hashtable;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import xyz.doikki.videocontroller.component.LiveControlView;
import xyz.doikki.videoplayer.player.VideoView;

/**
 * 直播 tab 页(原 LiveActivity 逻辑整体迁入,随 tab 懒加载初始化)
 */
public class LiveFragment extends BaseLazyFragment {
    private VideoView mVideoView;
    private TextView tvChannelInfo;
    private LinearLayout tvLeftChannelListLayout;
    private RecyclerView mChannelGroupView;
    private RecyclerView mLiveChannelView;
    public LiveChannelGroupNewAdapter liveChannelGroupAdapter;
    public LiveChannelItemNewAdapter liveChannelItemAdapter;

    private LinearLayout tvRightSettingLayout;
    private TvRecyclerView mSettingGroupView;
    private TvRecyclerView mSettingItemView;
    private LiveSettingGroupAdapter liveSettingGroupAdapter;
    private LiveSettingItemAdapter liveSettingItemAdapter;
    private List<LiveSettingGroup> liveSettingGroupList = new ArrayList<>();

    private int currentChannelGroupIndex = -1;
    private Handler mHandler = new Handler();

    private List<LiveChannelGroup> liveChannelGroupList = new ArrayList<>();
    private int currentLiveChannelIndex = -1;
    private final LiveSources sources = new LiveSources(this);
    private final LiveSourceCycle sourceCycle = new LiveSourceCycle();
    private String loadedSource = "";
    private View failurePanel;
    private final Runnable stablePlayback = sourceCycle::reset;
    private static final long STABLE_PLAYBACK_MS = 15_000;
    private LiveChannelItem currentLiveChannelItem = null;
    private LivePlayerManager livePlayerManager = new LivePlayerManager();
    private ArrayList<Integer> channelGroupPasswordConfirmed = new ArrayList<>();

//EPG   by 龍
    private LiveChannelItem channel_Name = null;
    private Hashtable hsEpg = new Hashtable();
    private CountDownTimer countDownTimer;
    TextView tip_chname;

    TextView tv_srcinfo;
    public String epgStringAddress = "";

    private boolean isSHIYI = false;
    private boolean isBack = false;
    private ImageView imgLiveIcon;
    SimpleDateFormat timeFormat = new SimpleDateFormat("yyyy-MM-dd");
    private CountDownTimer countDownTimer3;
    private int videoWidth = 1920;
    private int videoHeight = 1080;
    private boolean show = false;
    private PlayerTitleView mPlayerTitleView;
    private BasePopupView mSettingRightDialog;
    private BasePopupView mSettingBottomDialog;
    private BasePopupView mAllChannelRightDialog;
    /** 记录播放意图，缓冲开始和结束都不应覆盖用户的暂停选择。 */
    private boolean playWhenVisible;

    @Override
    protected int getLayoutResID() {
        return R.layout.fragment_live;
    }

    // ===== 直播页视图惰性化(首帧性能) =====
    // 底部导航 4 tab 常驻时, 首页相邻的本页视图会在应用首帧被 ViewPager 实例化并参与
    // measure/layout(fragment_live 246 行+视频区)。这里首帧只返回轻量 stub 容器,
    // 首次切到本页(setUserVisibleHint=true)再充气完整布局, 让首帧布局只负担首页一页。
    private boolean realViewInflated = false;
    private boolean pendingLiveReload = false;
    private FrameLayout stubContainer;

    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @androidx.annotation.Nullable ViewGroup container, @androidx.annotation.Nullable Bundle savedInstanceState) {
        me.jessyan.autosize.AutoSize.autoConvertDensity(getActivity(), getSizeInDp(), isBaseOnWidth());
        if (!realViewInflated && !getUserVisibleHint()) {
            stubContainer = new FrameLayout(requireContext());
            isViewCreated = true;
            return stubContainer;
        }
        return super.onCreateView(inflater, container, savedInstanceState);
    }

    @Override
    public void setUserVisibleHint(boolean isVisibleToUser) {
        if (isVisibleToUser && Hawk.get(HawkConfig.HIDE_LIVE, false)) {
            return;
        }
        if (isVisibleToUser) {
            ensureRealView();
        }
        super.setUserVisibleHint(isVisibleToUser);
        if (isVisibleToUser && pendingLiveReload && isUiReady()) {
            pendingLiveReload = false;
            reloadLiveSources();
        }
    }

    /** 订阅源或直播源变更后由宿主通知：已初始化且当前可见则立即刷新，否则待切回本页时刷新 */
    public void markLiveSourceDirty() {
        if (!isUiReady()) {
            return;
        }
        if (getUserVisibleHint()) {
            pendingLiveReload = false;
            reloadLiveSources();
        } else {
            pendingLiveReload = true;
        }
    }

    private void reloadLiveSources() {
        if (!isUiReady()) return;
        playWhenVisible = false;
        sources.cancel();
        channelGroupPasswordConfirmed.clear();
        stopTimers();
        mVideoView.release();
        resetChannelBar();
        epgStringAddress = Hawk.get(HawkConfig.EPG_URL, "");
        if (epgStringAddress == null || epgStringAddress.length() < 5) {
            epgStringAddress = "http://epg.51zmt.top:8000/api/diyp/";
        }
        currentChannelGroupIndex = -1;
        currentLiveChannelIndex = -1;
        currentLiveChannelItem = null;
        if (liveChannelGroupAdapter != null) {
            liveChannelGroupAdapter.setSelectedGroupIndex(-1);
            liveChannelGroupAdapter.setNewData(new ArrayList<>());
        }
        if (liveChannelItemAdapter != null) {
            liveChannelItemAdapter.setSelectedChannelIndex(-1);
            liveChannelItemAdapter.setNewData(new ArrayList<>());
        }
        liveChannelGroupList.clear();
        initLiveChannelList();
    }

    /** 首次可见: 把完整布局充气进 stub 容器并让 rootView 指向它, 必须发生在基类分发 init() 之前 */
    private void ensureRealView() {
        if (realViewInflated || stubContainer == null || getContext() == null) {
            return;
        }
        realViewInflated = true;
        LayoutInflater.from(requireContext()).inflate(getLayoutResID(), stubContainer, true);
        rootView = stubContainer.getChildAt(0);
    }

    @Override
    protected void init() {
        View liveRoot = findViewById(R.id.live_root);
        // MainActivity 关闭了 decorFitsSystemWindows,直播页视频区自行避开状态栏
        if (liveRoot != null) {
            ViewCompat.setOnApplyWindowInsetsListener(liveRoot, (v, insets) -> {
                int top = insets.getInsets(WindowInsetsCompat.Type.statusBars()).top;
                if (v.getPaddingTop() != top) {
                    v.setPadding(v.getPaddingLeft(), top, v.getPaddingRight(), v.getPaddingBottom());
                }
                return insets;
            });
            liveRoot.post(() -> {
                WindowInsetsCompat rootInsets = ViewCompat.getRootWindowInsets(liveRoot);
                if (rootInsets == null) return;
                int top = rootInsets.getInsets(WindowInsetsCompat.Type.statusBars()).top;
                if (liveRoot.getPaddingTop() != top) {
                    liveRoot.setPadding(liveRoot.getPaddingLeft(), top, liveRoot.getPaddingRight(), liveRoot.getPaddingBottom());
                }
            });
        }

        epgStringAddress = Hawk.get(HawkConfig.EPG_URL, "");
        if (epgStringAddress == null || epgStringAddress.length() < 5)
            epgStringAddress = "http://epg.51zmt.top:8000/api/diyp/";

        sources.attach(findViewById(R.id.live_setup));
        mVideoView = findViewById(R.id.mVideoView);

        tvLeftChannelListLayout = findViewById(R.id.tvLeftChannnelListLayout);

        mChannelGroupView = findViewById(R.id.mGroupGridView);
        mLiveChannelView = findViewById(R.id.mChannelGridView);
        mChannelGroupView.addItemDecoration(new LinearSpacingItemDecoration(20, true));
        mLiveChannelView.addItemDecoration(new LinearSpacingItemDecoration(20, true));

        tvRightSettingLayout = findViewById(R.id.tvRightSettingLayout);
        mSettingGroupView = findViewById(R.id.mSettingGroupView);
        mSettingItemView = findViewById(R.id.mSettingItemView);
        tvChannelInfo = findViewById(R.id.tvChannel);

        //EPG  findViewById  by 龍
        tip_chname = findViewById(R.id.tv_channel_bar_name);//底部名称
        tip_chname.setOnClickListener(view -> {
            if (currentLiveChannelItem == null) return;
            selectChannelGroup(currentChannelGroupIndex, false, -1);
            mChannelGroupView.scrollToPosition(currentChannelGroupIndex);
            mLiveChannelView.scrollToPosition(currentLiveChannelIndex);
        });

        tv_srcinfo = findViewById(R.id.tv_source);//线路状态

        //源切换
        findViewById(R.id.ic_pre_source).setOnClickListener(view -> playPreSource());
        findViewById(R.id.ic_next_source).setOnClickListener(view -> playNextSource());

        //投屏/设置
        findViewById(R.id.ic_setting).setOnClickListener(view -> showSettingDialog(false));
        findViewById(R.id.ic_cast).setOnClickListener(view -> showCastDialog());

        failurePanel = findViewById(R.id.live_retry_panel);
        findViewById(R.id.live_retry).setOnClickListener(v -> {
            if (currentLiveChannelItem != null) playChannel(currentChannelGroupIndex, currentLiveChannelIndex, true);
        });
        resetChannelBar();
        initVideoView();
        initChannelGroupView();
        initLiveChannelView();
        initSettingGroupView();
        initSettingItemView();
        initLiveChannelList();
        initLiveSettingGroupList();
    }

    /** 懒加载是否已执行(宿主按键/返回分发前置判断) */
    public boolean isUiReady() {
        return mVideoView != null;
    }

    private void resetChannelBar() {
        tip_chname.setText(R.string.live_pick_channel);
        failurePanel.setVisibility(View.GONE);
        showChannelControls(false, false);
    }

    private void showChannelControls(boolean selected, boolean multiple) {
        tip_chname.setEnabled(selected);
        findViewById(R.id.ic_setting).setVisibility(selected ? View.VISIBLE : View.GONE);
        findViewById(R.id.ic_cast).setVisibility(selected ? View.VISIBLE : View.GONE);
        findViewById(R.id.live_lines).setVisibility(multiple ? View.VISIBLE : View.GONE);
    }

    //显示底部EPG
    private void showBottomEpg() {
        if (isSHIYI)
            return;
        if (channel_Name.getChannelName() != null) {
            mPlayerTitleView.setTitle(channel_Name.getChannelName());
            tip_chname.setText(channel_Name.getChannelName());
            //todo 上一/下一/当前节目信息
            if (countDownTimer != null) {
                countDownTimer.cancel();
            }

            showChannelControls(true, channel_Name.getSourceNum() > 1);
            tv_srcinfo.setText(getString(R.string.live_source_position,
                    channel_Name.getSourceIndex() + 1, channel_Name.getSourceNum()));
        }
    }

    /**
     * 宿主返回键:消费返回 true,未消费返回 false(由 MainActivity 切回首页 tab)
     */
    public boolean handleBack() {
        if (!isUiReady()) return false;
        if (tvRightSettingLayout.getVisibility() == View.VISIBLE) {
            mHandler.removeCallbacks(mHideSettingLayoutRun);
            mHandler.post(mHideSettingLayoutRun);
        } else if (isBack) {
            isBack = false;
            playPreSource();
        } else if (mSettingBottomDialog != null && mSettingBottomDialog.isShow()) {//适配底部导航栏(手势条闪屏)变成view模式后在back时手动隐藏
            mSettingBottomDialog.dismiss();
        } else if (mSettingRightDialog != null && mSettingRightDialog.isShow()) {
            mSettingRightDialog.dismiss();
        } else if (mAllChannelRightDialog != null && mAllChannelRightDialog.isShow()) {
            mAllChannelRightDialog.dismiss();
        } else {
            return mVideoView.onBackPressed();
        }
        return true;
    }

    /**
     * 宿主按键分发(遥控器换台/确认呼出频道列表),只做副作用不消费
     */
    public void handleKeyEvent(KeyEvent event) {
        if (!isUiReady()) return;
        if (event.getAction() == KeyEvent.ACTION_DOWN) {
            int keyCode = event.getKeyCode();
            if (keyCode == KeyEvent.KEYCODE_MENU) {
                //showSettingGroup();
            } else if (!isListOrSettingLayoutVisible()) {
                switch (keyCode) {
                    case KeyEvent.KEYCODE_DPAD_UP:
                        if (Hawk.get(HawkConfig.LIVE_CHANNEL_REVERSE, false))
                            playNext();
                        else
                            playPrevious();
                        break;
                    case KeyEvent.KEYCODE_DPAD_DOWN:
                        if (Hawk.get(HawkConfig.LIVE_CHANNEL_REVERSE, false))
                            playPrevious();
                        else
                            playNext();
                        break;
                    case KeyEvent.KEYCODE_DPAD_LEFT:
                        if (isBack) {

                        } else {
                            //showSettingGroup();
                        }
                        break;
                    case KeyEvent.KEYCODE_DPAD_RIGHT:
                        if (isBack) {

                        } else {
                            playNextSource();
                        }
                        break;
                    case KeyEvent.KEYCODE_DPAD_CENTER:
                    case KeyEvent.KEYCODE_ENTER:
                    case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE:
                        showChannelList();
                        break;
                }
            }
        }
    }

    private void stopTimers() {
        mHandler.removeCallbacks(mConnectTimeoutChangeSourceRun);
        mHandler.removeCallbacks(stablePlayback);
    }

    @Override
    public void onDestroyView() {
        sources.detach();
        mHandler.removeCallbacksAndMessages(null);
        if (mVideoView != null) mVideoView.release();
        mVideoView = null;
        failurePanel = null;
        rootView = null;
        stubContainer = null;
        mIsFirstVisible = true;
        realViewInflated = false;
        currentVisibleState = false;
        currentLiveChannelItem = null;
        currentChannelGroupIndex = currentLiveChannelIndex = -1;
        channelGroupPasswordConfirmed.clear();
        playWhenVisible = false;
        super.onDestroyView();
    }

    @Override
    protected void onFragmentPause() {
        super.onFragmentPause();
        stopTimers();
        // 暂停和准备中的播放器也要释放网络连接。只在此前确实播放时自动恢复。
        if (mVideoView != null) mVideoView.release();
    }

    @Override
    protected void onFragmentResume() {
        super.onFragmentResume();
        if (!isUiReady()) return;
        if (!loadedSource.equals(Hawk.get(HawkConfig.LIVE_URL, "").trim()) || pendingLiveReload) {
            pendingLiveReload = false;
            reloadLiveSources();
        } else if (playWhenVisible && currentLiveChannelItem != null) {
            mVideoView.start();
        }
    }

    private void showChannelList() {
        if (tvRightSettingLayout.getVisibility() == View.VISIBLE) {
            mHandler.removeCallbacks(mHideSettingLayoutRun);
            mHandler.post(mHideSettingLayoutRun);
            return;
        }
        //重新载入上一次状态
        liveChannelItemAdapter.setNewData(getLiveChannels(currentChannelGroupIndex));
        if (currentLiveChannelIndex > -1) {
            mLiveChannelView.smoothScrollToPosition(currentLiveChannelIndex);
            if (currentChannelGroupIndex == 0) {
                mChannelGroupView.scrollToPosition(currentChannelGroupIndex);
            } else {
                mChannelGroupView.smoothScrollToPosition(currentChannelGroupIndex);
            }
        }
    }

    private void showChannelInfo() {
        tvChannelInfo.setText(String.format(Locale.getDefault(), "%d %s %s(%d/%d)", currentLiveChannelItem.getChannelNum(),
                currentLiveChannelItem.getChannelName(), currentLiveChannelItem.getSourceName(),
                currentLiveChannelItem.getSourceIndex() + 1, currentLiveChannelItem.getSourceNum()));

        FrameLayout.LayoutParams lParams = new FrameLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        if (tvRightSettingLayout.getVisibility() == View.VISIBLE) {
            lParams.gravity = Gravity.LEFT;
            lParams.leftMargin = 60;
            lParams.topMargin = 30;
        } else {
            lParams.gravity = Gravity.RIGHT;
            lParams.rightMargin = 60;
            lParams.topMargin = 30;
        }
        tvChannelInfo.setLayoutParams(lParams);

        tvChannelInfo.setVisibility(View.VISIBLE);
        mHandler.removeCallbacks(mHideChannelInfoRun);
        mHandler.postDelayed(mHideChannelInfoRun, 3000);
    }

    private Runnable mHideChannelInfoRun = new Runnable() {
        @Override
        public void run() {
            tvChannelInfo.setVisibility(View.INVISIBLE);
        }
    };

    private void playChannel(int group, int index, boolean changeSource) {
        if (!currentVisibleState || !isUiReady() || group < 0 || group >= liveChannelGroupList.size()) return;
        List<LiveChannelItem> rows = getLiveChannels(group);
        if (index < 0 || index >= rows.size()) return;
        LiveChannelItem selected = rows.get(index);
        if (!changeSource && selected == currentLiveChannelItem && mVideoView.isPlaying()) return;
        sourceCycle.reset();
        mVideoView.release();
        if (!changeSource) {
            currentChannelGroupIndex = group;
            currentLiveChannelIndex = index;
            currentLiveChannelItem = selected;
            liveChannelGroupAdapter.setSelectedGroupIndex(group);
            if (liveChannelItemAdapter.getData() != rows) liveChannelItemAdapter.setNewData(rows);
            liveChannelItemAdapter.setSelectedChannelIndex(index);
            Hawk.put(HawkConfig.LIVE_CHANNEL, selected.getChannelName());
            livePlayerManager.getLiveChannelPlayer(mVideoView, selected.getChannelName());
        }
        startLine();
    }

    private void startLine() {
        stopTimers();
        failurePanel.setVisibility(View.GONE);
        playWhenVisible = true;
        channel_Name = currentLiveChannelItem;
        isSHIYI = false;
        isBack = false;
        if (currentLiveChannelItem.getUrl().indexOf("PLTV/8888") != -1) {
            currentLiveChannelItem.setinclude_back(true);
        } else {
            currentLiveChannelItem.setinclude_back(false);
        }
        showBottomEpg();

        setLiveVideoUrlWithHeaders(currentLiveChannelItem.getUrl());
        mVideoView.start();
    }

    /** 兼容 Kodi / M3U #EXTVLCOPT 附加请求头语法：url|User-Agent=...&Referer=... */
    private void setLiveVideoUrlWithHeaders(String rawUrl) {
        if (TextUtils.isEmpty(rawUrl)) return;
        int pipeIdx = rawUrl.indexOf('|');
        if (pipeIdx > 0 && pipeIdx < rawUrl.length() - 1) {
            String cleanUrl = rawUrl.substring(0, pipeIdx).trim();
            String headerPart = rawUrl.substring(pipeIdx + 1).trim();
            Map<String, String> headers = new HashMap<>();
            for (String pair : headerPart.split("&")) {
                int eq = pair.indexOf('=');
                if (eq > 0 && eq < pair.length() - 1) {
                    String k = pair.substring(0, eq).trim();
                    String v = pair.substring(eq + 1).trim();
                    if (!k.isEmpty() && !v.isEmpty()) {
                        headers.put(k, v);
                    }
                }
            }
            if (!headers.isEmpty()) {
                mVideoView.setUrl(cleanUrl, headers);
                return;
            }
        }
        mVideoView.setUrl(rawUrl);
    }

    private void playNext() {
        if (!isCurrentLiveChannelValid()) return;
        playAdjacentChannel(1);
    }

    private void playPrevious() {
        if (!isCurrentLiveChannelValid()) return;
        playAdjacentChannel(-1);
    }

    public void playPreSource() {
        if (!isCurrentLiveChannelValid() || currentLiveChannelItem.getSourceNum() <= 1) return;
        currentLiveChannelItem.preSource();
        playChannel(currentChannelGroupIndex, currentLiveChannelIndex, true);
    }

    public void playNextSource() {
        if (!isCurrentLiveChannelValid() || currentLiveChannelItem.getSourceNum() <= 1) return;
        currentLiveChannelItem.nextSource();
        playChannel(currentChannelGroupIndex, currentLiveChannelIndex, true);
    }

    //显示设置列表
    private void showSettingGroup() {

        if (tvRightSettingLayout.getVisibility() == View.INVISIBLE) {
            if (!isCurrentLiveChannelValid()) return;
            //重新载入默认状态
            loadCurrentSourceList();
            liveSettingGroupAdapter.setNewData(liveSettingGroupList);
            selectSettingGroup(0, false);
            mSettingGroupView.smoothScrollToPosition(0);
            mSettingItemView.smoothScrollToPosition(currentLiveChannelItem.getSourceIndex());
            mHandler.postDelayed(mFocusAndShowSettingGroup, 200);
        } else {
            mHandler.removeCallbacks(mHideSettingLayoutRun);
            mHandler.post(mHideSettingLayoutRun);
        }
    }

    private Runnable mFocusAndShowSettingGroup = new Runnable() {
        @Override
        public void run() {
            if (mSettingGroupView.isScrolling() || mSettingItemView.isScrolling() || mSettingGroupView.isComputingLayout() || mSettingItemView.isComputingLayout()) {
                mHandler.postDelayed(this, 100);
            } else {
                RecyclerView.ViewHolder holder = mSettingGroupView.findViewHolderForAdapterPosition(0);
                if (holder != null)
                    holder.itemView.requestFocus();
                tvRightSettingLayout.setVisibility(View.VISIBLE);
                ViewGroup.MarginLayoutParams params = (ViewGroup.MarginLayoutParams) tvRightSettingLayout.getLayoutParams();
                if (tvRightSettingLayout.getVisibility() == View.VISIBLE) {
                    ViewObj viewObj = new ViewObj(tvRightSettingLayout, params);
                    ObjectAnimator animator = ObjectAnimator.ofObject(viewObj, "marginRight", new IntEvaluator(), -tvRightSettingLayout.getLayoutParams().width, 0);
                    animator.setDuration(200);
                    animator.addListener(new AnimatorListenerAdapter() {
                        @Override
                        public void onAnimationEnd(Animator animation) {
                            super.onAnimationEnd(animation);
                            mHandler.postDelayed(mHideSettingLayoutRun, 5000);
                        }
                    });
                    animator.start();
                }
            }
        }
    };

    private Runnable mHideSettingLayoutRun = new Runnable() {
        @Override
        public void run() {
            ViewGroup.MarginLayoutParams params = (ViewGroup.MarginLayoutParams) tvRightSettingLayout.getLayoutParams();
            if (tvRightSettingLayout.getVisibility() == View.VISIBLE) {
                ViewObj viewObj = new ViewObj(tvRightSettingLayout, params);
                ObjectAnimator animator = ObjectAnimator.ofObject(viewObj, "marginRight", new IntEvaluator(), 0, -tvRightSettingLayout.getLayoutParams().width);
                animator.setDuration(200);
                animator.addListener(new AnimatorListenerAdapter() {
                    @Override
                    public void onAnimationEnd(Animator animation) {
                        super.onAnimationEnd(animation);
                        tvRightSettingLayout.setVisibility(View.INVISIBLE);
                        liveSettingGroupAdapter.setSelectedGroupIndex(-1);
                    }
                });
                animator.start();
            }
        }
    };

    private void initVideoView() {
        LiveNewController controller = new LiveNewController(requireActivity());
        PlayerMenuView playerMenuView = getPlayerMenuView();
        controller.addControlComponent(playerMenuView); //菜单栏,设置投屏等
        controller.addControlComponent(new LiveControlView(requireActivity())); //直播控制条
        //标题栏
        mPlayerTitleView = new PlayerTitleView(requireActivity());
        //Fragment 宿主下标题栏返回=通知 MainActivity 切回首页 tab
        mPlayerTitleView.setOnBackListener(() -> {
            if (mActivity instanceof MainActivity) {
                ((MainActivity) mActivity).goToTab(0);
                return true;
            }
            return false;
        });
        controller.addControlComponent(mPlayerTitleView);
        controller.setListener(new LiveNewController.LiveControlListener() {

            @Override
            public void setting() {
                //showSettingGroup();
            }

            @Override
            public void playStateChanged(int playState) {
                boolean starting = playState == VideoView.STATE_PREPARING || playState == VideoView.STATE_PLAYING;
                if (!currentVisibleState || !getUserVisibleHint()) {
                    // 忽略切走后释放产生的 IDLE，阻止迟到的播放回调在后台重新开播。
                    if (starting && mVideoView != null) mVideoView.release();
                    return;
                }
                if (currentLiveChannelItem == null) return;
                if (starting) playWhenVisible = true;
                stopTimers();
                switch (playState) {
                    case VideoView.STATE_IDLE:
                    case VideoView.STATE_PAUSED:
                    case VideoView.STATE_START_ABORT:
                        playWhenVisible = false;
                        break;
                    case VideoView.STATE_PLAYING:
                    case VideoView.STATE_BUFFERED:
                        // 短暂出画后即断开的线路不能让失败计数无限归零。
                        if (playWhenVisible) mHandler.postDelayed(stablePlayback, STABLE_PLAYBACK_MS);
                        break;
                    case VideoView.STATE_ERROR:
                    case VideoView.STATE_PLAYBACK_COMPLETED:
                        if (playWhenVisible) mHandler.postDelayed(mConnectTimeoutChangeSourceRun, 2000);
                        break;
                    case VideoView.STATE_PREPARING:
                    case VideoView.STATE_PREPARED:
                    case VideoView.STATE_BUFFERING:
                        if (playWhenVisible) {
                            int timeout = Math.max(0, Math.min(5, Hawk.get(HawkConfig.LIVE_CONNECT_TIMEOUT, 1)));
                            mHandler.postDelayed(mConnectTimeoutChangeSourceRun, (timeout + 1) * 5000L);
                        }
                        break;
                }
            }

            @Override
            public void changeSource(int direction) {
                if (direction > 0) {
                    playNextSource();
                } else {
                    playPreSource();
                }
            }
        });
        controller.setCanChangePosition(false);
        controller.setEnableInNormal(true);
        controller.setGestureEnabled(true);
        controller.setDoubleTapTogglePlayEnabled(false);
        mVideoView.setVideoController(controller);
        mVideoView.setProgressManager(null);
    }

    @NonNull
    private PlayerMenuView getPlayerMenuView() {
        PlayerMenuView playerMenuView = new PlayerMenuView(requireActivity());
        playerMenuView.setOnPlayerMenuClickListener(new PlayerMenuView.OnPlayerMenuClickListener() {
            @Override
            public void expand() {
                showAllChannelDialog();
            }

            @Override
            public void onSetting() {
                showSettingDialog(true);
            }

            @Override
            public void onCast() {
                showCastDialog();
            }
        });
        return playerMenuView;
    }

    private final Runnable mConnectTimeoutChangeSourceRun = () -> {
        if (!currentVisibleState || !getUserVisibleHint() || !playWhenVisible
                || mVideoView == null || currentLiveChannelItem == null) return;
        int next = sourceCycle.afterFailure(currentLiveChannelItem.getSourceIndex(),
                currentLiveChannelItem.getSourceNum());
        mVideoView.release();
        if (next < 0) {
            playWhenVisible = false;
            if (mVideoView.isFullScreen()) mVideoView.stopFullScreen();
            failurePanel.setVisibility(View.VISIBLE);
            return;
        }
        ToastUtils.showShort(R.string.live_switching);
        currentLiveChannelItem.setSourceIndex(next);
        startLine();
    };

    private void initChannelGroupView() {
        mChannelGroupView.setLayoutManager(new V7LinearLayoutManager(requireActivity(), 1, false));

        liveChannelGroupAdapter = new LiveChannelGroupNewAdapter();
        mChannelGroupView.setAdapter(liveChannelGroupAdapter);

        //手机/模拟器
        liveChannelGroupAdapter.setOnItemClickListener(new BaseQuickAdapter.OnItemClickListener() {
            @Override
            public void onItemClick(BaseQuickAdapter adapter, View view, int position) {
                FastClickCheckUtil.check(view);
                selectChannelGroup(position, false, -1);
            }
        });
    }

    private void selectChannelGroup(int groupIndex, boolean focus, int liveChannelIndex) {
        if (groupIndex < 0 || groupIndex >= liveChannelGroupList.size()) return;
        if (focus) {
            liveChannelGroupAdapter.setFocusedGroupIndex(groupIndex);
            liveChannelItemAdapter.setFocusedChannelIndex(-1);
        }
        if ((groupIndex > -1 && groupIndex != liveChannelGroupAdapter.getSelectedGroupIndex()) || isNeedInputPassword(groupIndex)) {
            liveChannelGroupAdapter.setSelectedGroupIndex(groupIndex);
            if (isNeedInputPassword(groupIndex)) {
                showPasswordDialog(groupIndex, liveChannelIndex);
                return;
            }
            loadChannelGroupDataAndPlay(groupIndex, liveChannelIndex);
        }
    }

    private void initLiveChannelView() {
        mLiveChannelView.setLayoutManager(new V7LinearLayoutManager(requireActivity(), 1, false));

        liveChannelItemAdapter = new LiveChannelItemNewAdapter();
        mLiveChannelView.setAdapter(liveChannelItemAdapter);

        liveChannelItemAdapter.setOnItemClickListener(new BaseQuickAdapter.OnItemClickListener() {
            @Override
            public void onItemClick(BaseQuickAdapter adapter, View view, int position) {
                FastClickCheckUtil.check(view);
                clickLiveChannel(position);
            }
        });
    }

    private void clickLiveChannel(int position) {
        liveChannelItemAdapter.setSelectedChannelIndex(position);
        playChannel(liveChannelGroupAdapter.getSelectedGroupIndex(), position, false);
    }

    private void initSettingGroupView() {
        mSettingGroupView.setLayoutManager(new V7LinearLayoutManager(requireActivity(), 1, false));

        liveSettingGroupAdapter = new LiveSettingGroupAdapter();
        mSettingGroupView.setAdapter(liveSettingGroupAdapter);
        mSettingGroupView.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrollStateChanged(@NonNull RecyclerView recyclerView, int newState) {
                super.onScrollStateChanged(recyclerView, newState);
                mHandler.removeCallbacks(mHideSettingLayoutRun);
                mHandler.postDelayed(mHideSettingLayoutRun, 5000);
            }
        });

        liveSettingGroupAdapter.setOnItemClickListener(new BaseQuickAdapter.OnItemClickListener() {
            @Override
            public void onItemClick(BaseQuickAdapter adapter, View view, int position) {
                FastClickCheckUtil.check(view);
                selectSettingGroup(position, false);
            }
        });
    }

    private void selectSettingGroup(int position, boolean focus) {
        if (!isCurrentLiveChannelValid()) return;
        if (focus) {
            liveSettingGroupAdapter.setFocusedGroupIndex(position);
            liveSettingItemAdapter.setFocusedItemIndex(-1);
        }
        if (position == liveSettingGroupAdapter.getSelectedGroupIndex() || position < -1)
            return;

        liveSettingGroupAdapter.setSelectedGroupIndex(position);
        liveSettingItemAdapter.setNewData(liveSettingGroupList.get(position).getLiveSettingItems());

        switch (position) {
            case 0:
                liveSettingItemAdapter.selectItem(currentLiveChannelItem.getSourceIndex(), true, false);
                break;
            case 1:
                liveSettingItemAdapter.selectItem(livePlayerManager.getLivePlayerScale(), true, true);
                break;
            case 2:
                liveSettingItemAdapter.selectItem(livePlayerManager.getLivePlayerType(), true, true);
                break;
        }
        int smoothScrollToPosition = liveSettingItemAdapter.getSelectedItemIndex();
        if (smoothScrollToPosition < 0) smoothScrollToPosition = 0;
        mSettingItemView.smoothScrollToPosition(smoothScrollToPosition);
        mHandler.removeCallbacks(mHideSettingLayoutRun);
        mHandler.postDelayed(mHideSettingLayoutRun, 5000);
    }

    private void initSettingItemView() {
        mSettingItemView.setLayoutManager(new V7LinearLayoutManager(requireActivity(), 1, false));

        liveSettingItemAdapter = new LiveSettingItemAdapter();
        mSettingItemView.setAdapter(liveSettingItemAdapter);
        mSettingItemView.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrollStateChanged(@NonNull RecyclerView recyclerView, int newState) {
                super.onScrollStateChanged(recyclerView, newState);
                mHandler.removeCallbacks(mHideSettingLayoutRun);
                mHandler.postDelayed(mHideSettingLayoutRun, 5000);
            }
        });

        liveSettingItemAdapter.setOnItemClickListener(new BaseQuickAdapter.OnItemClickListener() {
            @Override
            public void onItemClick(BaseQuickAdapter adapter, View view, int position) {
                FastClickCheckUtil.check(view);
                clickSettingItem(position);
            }
        });
    }

    private void clickSettingItem(int position) {
        int settingGroupIndex = liveSettingGroupAdapter.getSelectedGroupIndex();
        if (settingGroupIndex < 4) {
            if (position == liveSettingItemAdapter.getSelectedItemIndex())
                return;
            liveSettingItemAdapter.selectItem(position, true, true);
        }
        switch (settingGroupIndex) {
            case 0://线路切换
                currentLiveChannelItem.setSourceIndex(position);
                playChannel(currentChannelGroupIndex, currentLiveChannelIndex, true);
                break;
            case 1://画面比例
                livePlayerManager.changeLivePlayerScale(mVideoView, position, currentLiveChannelItem.getChannelName());
                break;
            case 2://播放解码
                changePlayer(position);
                break;
            case 3://超时换源
                Hawk.put(HawkConfig.LIVE_CONNECT_TIMEOUT, position);
                break;
            case 4://偏好设置
                boolean select = false;
                switch (position) {
                    case 0:
                        select = !Hawk.get(HawkConfig.LIVE_SHOW_TIME, false);
                        Hawk.put(HawkConfig.LIVE_SHOW_TIME, select);
                        break;
                    case 1:
                        select = !Hawk.get(HawkConfig.LIVE_SHOW_NET_SPEED, false);
                        Hawk.put(HawkConfig.LIVE_SHOW_NET_SPEED, select);
                        break;
                    case 2:
                        select = !Hawk.get(HawkConfig.LIVE_CHANNEL_REVERSE, false);
                        Hawk.put(HawkConfig.LIVE_CHANNEL_REVERSE, select);
                        break;
                    case 3:
                        select = !Hawk.get(HawkConfig.LIVE_CROSS_GROUP, false);
                        Hawk.put(HawkConfig.LIVE_CROSS_GROUP, select);
                        break;
                }
                liveSettingItemAdapter.selectItem(position, select, false);
                break;
        }
        mHandler.removeCallbacks(mHideSettingLayoutRun);
        mHandler.postDelayed(mHideSettingLayoutRun, 5000);
    }

    private void initLiveChannelList() {
        loadedSource = Hawk.get(HawkConfig.LIVE_URL, "").trim();
        if (!loadedSource.isEmpty() && !loadedSource.startsWith("clan://")) {
            sources.loadCurrent(loadedSource);
            return;
        }
        List<LiveChannelGroup> all = ApiConfig.get().getChannelGroupList();
        if (all.isEmpty()) {
            sources.empty(0);
        } else if (all.size() == 1 && all.get(0).getLiveChannels() == null) {
            try {
                String ext = Uri.parse(all.get(0).getGroupName()).getQueryParameter("ext");
                if (TextUtils.isEmpty(ext)) throw new IllegalArgumentException();
                sources.loadCurrent(new String(Base64.decode(ext, Base64.URL_SAFE | Base64.NO_WRAP),
                        StandardCharsets.UTF_8));
            } catch (IllegalArgumentException malformed) {
                sources.empty(R.string.live_bad_data);
            }
        } else {
            onPlaylistReady(all, "");
        }
    }

    void onPlaylistReady(List<LiveChannelGroup> groups, String epg) {
        loadedSource = Hawk.get(HawkConfig.LIVE_URL, "").trim();
        if (!TextUtils.isEmpty(epg) && TextUtils.isEmpty(Hawk.get(HawkConfig.EPG_URL, ""))) {
            epgStringAddress = epg;
        }
        liveChannelGroupList.clear();
        liveChannelGroupList.addAll(groups);
        sources.ready();
        initLiveState();
    }

    private void initLiveState() {
        String lastChannelName = Hawk.get(HawkConfig.LIVE_CHANNEL, "");

        int lastChannelGroupIndex = -1;
        int lastLiveChannelIndex = -1;
        for (LiveChannelGroup liveChannelGroup : liveChannelGroupList) {
            if (liveChannelGroup.getLiveChannels() == null) continue;
            for (LiveChannelItem liveChannelItem : liveChannelGroup.getLiveChannels()) {
                if (liveChannelItem.getChannelName().equals(lastChannelName)) {
                    lastChannelGroupIndex = liveChannelGroup.getGroupIndex();
                    lastLiveChannelIndex = liveChannelItem.getChannelIndex();
                    break;
                }
            }
            if (lastChannelGroupIndex != -1) break;
        }
        if (lastChannelGroupIndex == -1) {
            lastChannelGroupIndex = getFirstNoPasswordChannelGroup();
            if (lastChannelGroupIndex == -1)
                lastChannelGroupIndex = 0;
            lastLiveChannelIndex = 0;
        }

        livePlayerManager.init(mVideoView);

        tvRightSettingLayout.setVisibility(View.INVISIBLE);

        liveChannelGroupAdapter.setNewData(liveChannelGroupList);
        //懒加载首进不自动开播:仅选中分组、填充频道列表并高亮上次频道,由用户点击频道开始播放
        selectChannelGroup(lastChannelGroupIndex, false, -1);
        if (lastLiveChannelIndex > -1) {
            liveChannelItemAdapter.setSelectedChannelIndex(lastLiveChannelIndex);
            mLiveChannelView.scrollToPosition(lastLiveChannelIndex);
        }
    }

    private boolean isListOrSettingLayoutVisible() {
        return tvLeftChannelListLayout.getVisibility() == View.VISIBLE || tvRightSettingLayout.getVisibility() == View.VISIBLE;
    }

    private void initLiveSettingGroupList() {
        ArrayList<String> groupNames = new ArrayList<>(Arrays.asList("线路选择", "画面比例", "播放解码", "超时换源", "偏好设置"));
        ArrayList<ArrayList<String>> itemsArrayList = new ArrayList<>();
        ArrayList<String> sourceItems = new ArrayList<>();
        ArrayList<String> scaleItems = new ArrayList<>(Arrays.asList("正常适配", "铺满全屏"));
        ArrayList<String> playerDecoderItems = livePlayerManager.getLivePlayerNames();
        ArrayList<String> timeoutItems = new ArrayList<>(Arrays.asList("5s", "10s", "15s", "20s", "25s", "30s"));
        ArrayList<String> personalSettingItems = new ArrayList<>(Arrays.asList("显示时间", "显示网速", "换台反转", "跨选分类"));
        itemsArrayList.add(sourceItems);
        itemsArrayList.add(scaleItems);
        itemsArrayList.add(playerDecoderItems);
        itemsArrayList.add(timeoutItems);
        itemsArrayList.add(personalSettingItems);

        liveSettingGroupList.clear();
        for (int i = 0; i < groupNames.size(); i++) {
            LiveSettingGroup liveSettingGroup = new LiveSettingGroup();
            ArrayList<LiveSettingItem> liveSettingItemList = new ArrayList<>();
            liveSettingGroup.setGroupIndex(i);
            liveSettingGroup.setGroupName(groupNames.get(i));
            for (int j = 0; j < itemsArrayList.get(i).size(); j++) {
                LiveSettingItem liveSettingItem = new LiveSettingItem();
                liveSettingItem.setItemIndex(j);
                liveSettingItem.setItemName(itemsArrayList.get(i).get(j));
                liveSettingItemList.add(liveSettingItem);
            }
            liveSettingGroup.setLiveSettingItems(liveSettingItemList);
            liveSettingGroupList.add(liveSettingGroup);
        }
        liveSettingGroupList.get(3).getLiveSettingItems().get(Math.max(0, Math.min(5, Hawk.get(HawkConfig.LIVE_CONNECT_TIMEOUT, 1)))).setItemSelected(true);
        liveSettingGroupList.get(4).getLiveSettingItems().get(0).setItemSelected(Hawk.get(HawkConfig.LIVE_SHOW_TIME, false));
        liveSettingGroupList.get(4).getLiveSettingItems().get(1).setItemSelected(Hawk.get(HawkConfig.LIVE_SHOW_NET_SPEED, false));
        liveSettingGroupList.get(4).getLiveSettingItems().get(2).setItemSelected(Hawk.get(HawkConfig.LIVE_CHANNEL_REVERSE, false));
        liveSettingGroupList.get(4).getLiveSettingItems().get(3).setItemSelected(Hawk.get(HawkConfig.LIVE_CROSS_GROUP, false));
    }

    private void loadCurrentSourceList() {
        ArrayList<String> currentSourceNames = currentLiveChannelItem.getChannelSourceNames();
        ArrayList<LiveSettingItem> liveSettingItemList = new ArrayList<>();
        for (int j = 0; j < currentSourceNames.size(); j++) {
            LiveSettingItem liveSettingItem = new LiveSettingItem();
            liveSettingItem.setItemIndex(j);
            liveSettingItem.setItemName(currentSourceNames.get(j));
            liveSettingItemList.add(liveSettingItem);
        }
        liveSettingGroupList.get(0).setLiveSettingItems(liveSettingItemList);
    }

    private void showPasswordDialog(int groupIndex, int liveChannelIndex) {

        LiveChannelGroup requested = liveChannelGroupList.get(groupIndex);
        LivePasswordDialog dialog = new LivePasswordDialog(requireActivity());
        dialog.setOnListener(new LivePasswordDialog.OnListener() {
            @Override
            public void onChange(String password) {
                if (!isUiReady() || groupIndex >= liveChannelGroupList.size()
                        || liveChannelGroupList.get(groupIndex) != requested) return;
                if (password.equals(requested.getGroupPassword())) {
                    channelGroupPasswordConfirmed.add(groupIndex);
                    loadChannelGroupDataAndPlay(groupIndex, liveChannelIndex);
                } else {
                    Toast.makeText(App.getInstance(), "密码错误", Toast.LENGTH_SHORT).show();
                }
            }

            @Override
            public void onCancel() {
                if (tvLeftChannelListLayout.getVisibility() == View.VISIBLE) {
                    int groupIndex = liveChannelGroupAdapter.getSelectedGroupIndex();
                    liveChannelItemAdapter.setNewData(getLiveChannels(groupIndex));
                }
            }
        });
        dialog.show();
    }

    private void loadChannelGroupDataAndPlay(int groupIndex, int liveChannelIndex) {
        liveChannelItemAdapter.setNewData(getLiveChannels(groupIndex));
        if (groupIndex == currentChannelGroupIndex) {
            if (currentLiveChannelIndex > -1)
                mLiveChannelView.smoothScrollToPosition(currentLiveChannelIndex);
            liveChannelItemAdapter.setSelectedChannelIndex(currentLiveChannelIndex);
        } else {
            mLiveChannelView.smoothScrollToPosition(0);
            liveChannelItemAdapter.setSelectedChannelIndex(-1);
        }

        if (liveChannelIndex > -1) {
            if (groupIndex == 0) {//部分手机smoothScrollToPosition向上划出屏幕
                mChannelGroupView.scrollToPosition(groupIndex);
            } else {
                mChannelGroupView.smoothScrollToPosition(groupIndex);
            }

            mLiveChannelView.smoothScrollToPosition(liveChannelIndex);
            playChannel(groupIndex, liveChannelIndex, false);
        }
    }

    private boolean isNeedInputPassword(int groupIndex) {
        return !liveChannelGroupList.get(groupIndex).getGroupPassword().isEmpty()
                && !isPasswordConfirmed(groupIndex);
    }

    private boolean isPasswordConfirmed(int groupIndex) {
        for (Integer confirmedNum : channelGroupPasswordConfirmed) {
            if (confirmedNum == groupIndex)
                return true;
        }
        return false;
    }

    private ArrayList<LiveChannelItem> getLiveChannels(int groupIndex) {
        if (groupIndex < 0 || groupIndex >= liveChannelGroupList.size()) return new ArrayList<>();
        if (!isNeedInputPassword(groupIndex)) {
            return liveChannelGroupList.get(groupIndex).getLiveChannels();
        } else {
            return new ArrayList<>();
        }
    }

    private void playAdjacentChannel(int direction) {
        int count = liveChannelGroupList.size();
        int group = currentChannelGroupIndex;
        if (group < 0 || group >= count) return;
        List<LiveChannelItem> channels = getLiveChannels(group);
        if (channels == null || channels.isEmpty()) return;

        int next = currentLiveChannelIndex + direction;
        if (next >= 0 && next < channels.size()) {
            playChannel(group, next, false);
            return;
        }

        // 只检查其余分组一次。没有可用的非加密分组时在本组循环。
        if (Hawk.get(HawkConfig.LIVE_CROSS_GROUP, false)) {
            for (int i = 1; i < count; i++) {
                int index = (group + direction * i + count) % count;
                LiveChannelGroup candidate = liveChannelGroupList.get(index);
                if (!candidate.getGroupPassword().isEmpty()) continue;
                List<LiveChannelItem> items = candidate.getLiveChannels();
                if (items == null || items.isEmpty()) continue;
                playChannel(index, direction > 0 ? 0 : items.size() - 1, false);
                return;
            }
        }
        playChannel(group, direction > 0 ? 0 : channels.size() - 1, false);
    }

    private int getFirstNoPasswordChannelGroup() {
        for (LiveChannelGroup liveChannelGroup : liveChannelGroupList) {
            if (liveChannelGroup.getGroupPassword().isEmpty())
                return liveChannelGroup.getGroupIndex();
        }
        return -1;
    }

    private boolean isCurrentLiveChannelValid() {
        if (currentLiveChannelItem == null) {
            Toast.makeText(App.getInstance(), "请先选择频道", Toast.LENGTH_SHORT).show();
            return false;
        }
        return true;
    }

    //计算两个时间相差的秒数
    public static long getTime(String startTime, String endTime) {
        SimpleDateFormat df = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss");
        long eTime = 0;
        try {
            eTime = df.parse(endTime).getTime();
        } catch (ParseException e) {
            e.printStackTrace();
        }
        long sTime = 0;
        try {
            sTime = df.parse(startTime).getTime();
        } catch (ParseException e) {
            e.printStackTrace();
        }
        long diff = (eTime - sTime) / 1000;
        return diff;
    }

    public void showAllChannelDialog() {
        mAllChannelRightDialog = new XPopup.Builder(requireActivity())
                .isViewMode(true)
                .hasShadowBg(false)
                .popupHeight(ScreenUtils.getScreenHeight())
                .popupPosition(PopupPosition.Right)
                .asCustom(new AllChannelsRightDialog(this));
        mAllChannelRightDialog.show();
    }

    public void showCastDialog() {
        if (currentLiveChannelItem == null || currentLiveChannelItem.getSourceIndex() < 0
                || currentLiveChannelItem.getSourceIndex() >= currentLiveChannelItem.getSourceNum()) {
            ToastUtils.showShort(R.string.cast_no_media);
            return;
        }
        new XPopup.Builder(requireActivity())
                    .maxWidth(ConvertUtils.dp2px(360))
                    .asCustom(new CastListDialog(requireActivity(), new CastVideo(currentLiveChannelItem.getChannelName(), currentLiveChannelItem.getUrl())))
                    .show();
    }

    public LivePlayerManager getLivePlayerManager() {
        return livePlayerManager;
    }

    public LiveChannelItem getCurrentLiveChannelItem() {
        return currentLiveChannelItem;
    }

    /**
     * 切换某个线路播放
     */
    public void switchingLine2Replay(int position) {
        if (currentLiveChannelItem == null || position < 0 || position >= currentLiveChannelItem.getSourceNum()) return;
        currentLiveChannelItem.setSourceIndex(position);
        playChannel(currentChannelGroupIndex, currentLiveChannelIndex, true);
    }

    /**
     * 切换缩放比例
     */
    public void changeScale(int position) {
        livePlayerManager.changeLivePlayerScale(mVideoView, position, currentLiveChannelItem.getChannelName());
    }

    /**
     * 更换播放解码
     */
    public void changePlayer(int position) {
        mVideoView.release();
        livePlayerManager.changeLivePlayerType(mVideoView, position, currentLiveChannelItem.getChannelName());
        sourceCycle.reset();
        startLine();
    }

    /**
     * 设置弹窗
     *
     * @param fullScreenStyle 全屏显示侧边弹窗
     */
    private void showSettingDialog(boolean fullScreenStyle) {
        if (!isCurrentLiveChannelValid()) {
            ToastUtils.showShort("当前频道未加载");
            return;
        }
        if (fullScreenStyle) {
            mSettingRightDialog = new XPopup.Builder(requireActivity())
                    .isViewMode(true)
                    .hasShadowBg(false)
                    .popupHeight(ScreenUtils.getScreenHeight())
                    .popupWidth(ConvertUtils.dp2px(300))
                    .popupPosition(PopupPosition.Right)
                    .asCustom(new LiveSettingRightDialog(this));
            mSettingRightDialog.show();
        } else {
            mSettingBottomDialog = new XPopup.Builder(requireActivity())
                    .isViewMode(true)
                    .popupHeight(ScreenUtils.getScreenHeight() / 2)
                    .hasShadowBg(false)
                    .asCustom(new LiveSettingDialog(this));
            mSettingBottomDialog.show();
        }
    }
}
