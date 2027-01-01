package com.github.tvbox.osc.ui.activity;

import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ActivityInfo;
import android.net.Uri;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.SeekBar;

import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.recyclerview.widget.GridLayoutManager;

import com.blankj.utilcode.util.GsonUtils;
import com.blankj.utilcode.util.SPUtils;
import com.blankj.utilcode.util.ToastUtils;
import com.github.tvbox.osc.api.ApiConfig;
import com.github.tvbox.osc.R;
import com.github.tvbox.osc.base.BaseVbActivity;
import com.github.tvbox.osc.bean.ParseBean;
import com.github.tvbox.osc.bean.VideoInfo;
import com.github.tvbox.osc.bean.VodInfo;
import com.github.tvbox.osc.cache.DownloadEpisode;
import com.github.tvbox.osc.cache.EpisodeProgress;
import com.github.tvbox.osc.cache.RoomDataManger;
import com.github.tvbox.osc.constant.CacheConst;
import com.github.tvbox.osc.databinding.ActivityLocalPlayBinding;
import com.github.tvbox.osc.event.RefreshEvent;
import com.github.tvbox.osc.player.MyVideoView;
import com.github.tvbox.osc.player.controller.LocalVideoController;
import com.github.tvbox.osc.receiver.BatteryReceiver;
import com.github.tvbox.osc.ui.dialog.AllLocalSeriesDialog;
import com.github.tvbox.osc.ui.adapter.SeriesAdapter;
import com.github.tvbox.osc.util.FastClickCheckUtil;
import com.github.tvbox.osc.util.HawkConfig;
import com.github.tvbox.osc.util.PlayerHelper;
import com.google.common.reflect.TypeToken;
import com.lxj.xpopup.XPopup;
import com.lxj.xpopup.core.BasePopupView;
import com.lxj.xpopup.enums.PopupPosition;
import com.orhanobut.hawk.Hawk;

import org.greenrobot.eventbus.EventBus;
import org.greenrobot.eventbus.Subscribe;
import org.greenrobot.eventbus.ThreadMode;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import xyz.doikki.videoplayer.player.ProgressManager;
import xyz.doikki.videoplayer.player.VideoView;
import xyz.doikki.videoplayer.util.CutoutUtil;
import xyz.doikki.videoplayer.util.PlayerUtils;

public class LocalPlayActivity extends BaseVbActivity<ActivityLocalPlayBinding> {


    private final LocalVideoPicker picker = new LocalVideoPicker(this);
    private MyVideoView mVideoView;
    private static final String EXTRA_SAMPLE = "com.lumaplay.extra.SAMPLE";
    private boolean sample;
    private boolean singleVideo;

    public static void playSample(android.app.Activity host) {
        host.startActivity(new Intent(host, LocalPlayActivity.class).putExtra(EXTRA_SAMPLE, true));
    }

    private boolean resumeOnReturn;
    private boolean dragging;
    private String documentKey;
    private EpisodeProgress documentProgress;
    private long documentDuration;
    private boolean prepared;
    LocalVideoController mController;
    JSONObject mVodPlayerCfg;
    private List<VideoInfo> mVideoList = new ArrayList<>();
    private int mPosition;
    BatteryReceiver mBatteryReceiver = new BatteryReceiver();
    private BasePopupView mAllSeriesRightDialog;
    /** 当前播放集对应的缓存任务(离线播放写历史/统一进度键用) */
    private DownloadEpisode mEpisode;
    private SeriesAdapter mSeriesAdapter;
    /** 是否处于横屏沉浸全屏(控制层全屏键切换) */
    private boolean mIsFullScreen;

    @Override
    protected boolean requiresMainActivity() {
        // 系统可从最近任务单独恢复文件播放页，读取文档不依赖订阅初始化。
        return !singleVideo;
    }

    /** 全屏播放页,底部小白条避让自行处理(沉浸时归零) */
    @Override
    protected boolean autoNavigationBarInset() {
        return false;
    }

    @Override
    protected void init() {
        interceptBack(this::handleBack);
        registerReceiver(mBatteryReceiver,new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        mVideoView = mBinding.player;
        // 竖屏嵌入式播放窗(与详情页/直播页同构),横屏全屏由控制层全屏键切换
        Intent intent = getIntent();
        sample = intent.getBooleanExtra(EXTRA_SAMPLE, false);
        singleVideo = sample || "content".equals(intent.getScheme());
        if (singleVideo) {
            VideoInfo selected = new VideoInfo();
            selected.setPath(sample ? "rawresource:///" + R.raw.moonrise : intent.getDataString());
            selected.setDisplayName(sample ? getString(R.string.sample_name) : intent.getStringExtra(Intent.EXTRA_TITLE));
            mVideoList.add(selected);
            documentKey = sample ? null : "document/" + EpisodeProgress.urlId(selected.getPath());
            documentProgress = sample ? null : EpisodeProgress.forDownload(null);
            initDocumentControls();
            if (sample) mBinding.openAnother.setText(R.string.welcome_open_local);
            mBinding.openAnother.setVisibility(View.VISIBLE);
            mBinding.openAnother.setOnClickListener(v -> picker.open());
            mBinding.rvSeries.setVisibility(View.GONE);
        } else {
            String json = intent.getStringExtra("videoList");
            mVideoList = GsonUtils.fromJson(json, new TypeToken<List<VideoInfo>>(){}.getType());
            mPosition = intent.getIntExtra("position", 0);
            if (mVideoList == null || mPosition < 0 || mPosition >= mVideoList.size()) {
                ToastUtils.showShort(getString(R.string.home39_list_invalid));
                finish();
                return;
            }
            initSeriesGrid();
        }
        // 竖屏时避开状态栏与导航栏，横屏全屏由播放器控制层处理刘海。
        ViewCompat.setOnApplyWindowInsetsListener(mBinding.getRoot(), (v, insets) -> {
            androidx.core.graphics.Insets safe = mIsFullScreen ? androidx.core.graphics.Insets.NONE
                    : insets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            v.setPadding(safe.left, safe.top, safe.right, safe.bottom);
            return insets;
        });

        mBinding.getRoot().addOnLayoutChangeListener((view, left, top, right, bottom, a, b, c, d) -> {
            if (!mIsFullScreen) resizePlayer();
        });
        initController();
        initPlayerCfg();
        mVideoView.setVideoController(mController); //设置控制器
        play(false);

        mVideoView.postDelayed(() -> {
            if (mVideoView != null && !isFinishing() && hasWindowFocus()
                    && mVideoView.getCurrentPlayState() == VideoView.STATE_PREPARED) {
                mVideoView.pause();
                mVideoView.resume();
            }
        }, 500);
    }

    @Subscribe(threadMode = ThreadMode.MAIN)
    public void refresh(RefreshEvent event) {
        if (event.type == RefreshEvent.TYPE_BATTERY_CHANGE && mController != null && mController.mMyBatteryView!=null){
            mController.mMyBatteryView.updateBattery((int) event.obj);
        }
    }


    /**
     * 跳转到上/下一集,需重新播放
     */
    private void play(boolean fromSkip) {
        VideoInfo videoInfo = mVideoList.get(mPosition);

        String path = videoInfo.getPath();

        if (!singleVideo && (path == null || !new File(path).isFile())) {
            ToastUtils.showLong(getString(R.string.home39_not_found));
            finish();
            return;
        }
        String uri = singleVideo ? path : Uri.fromFile(new File(path)).toString();
        if (fromSkip) {
            mVideoView.saveCurrentProgress();
            mVideoView.release();
        }
        // 只保留续播标识，不把文档地址或文件名写入偏好设置。
        String progressKey = singleVideo ? documentKey : path;
        resetControls();
        mController.setTitle(videoInfo.getDisplayName());
        mBinding.tvLocalTitle.setText(videoInfo.getDisplayName());
        mVideoView.setUrl(uri); //设置视频地址

        mEpisode = singleVideo ? null : RoomDataManger.getPlaybackDownload(videoInfo.getId(), path);
        if (!singleVideo && mEpisode == null) {
            ToastUtils.showLong(getString(R.string.home39_changed));
            finish();
            return;
        }
        final EpisodeProgress episodeProgress = singleVideo ? documentProgress : EpisodeProgress.forDownload(mEpisode);

        // The bundled clip has no storage grant or resume record.
        mVideoView.setProgressManager(sample ? null : new ProgressManager() {
            @Override
            public void saveProgress(String url, long progress) {
                if (!episodeProgress.canSave()) return;
                // release() 在内核销毁后仍会回传缓存位置。仅接受可播放状态的真实位置，
                // 完播和手动归零分别处理，避免退出、旋转或异常重试冲掉旧记录。
                if (!prepared || !mVideoView.isInPlaybackState() || (singleVideo && progress <= 0)) return;
                if (singleVideo) {
                    long duration = mVideoView.getDuration();
                    if (duration > 0) SPUtils.getInstance(CacheConst.VIDEO_DURATION_SP).put(progressKey, duration);
                    SPUtils.getInstance(CacheConst.VIDEO_PROGRESS_SP).put(progressKey, progress);
                }
                episodeProgress.save(progress);
            }

            @Override
            public long getSavedProgress(String url) {
                if (!episodeProgress.canSave()) return 0L;
                Long position = episodeProgress.read();
                if (position != null) return position;
                long legacy = SPUtils.getInstance(CacheConst.VIDEO_PROGRESS_SP).getLong(progressKey, 0L);
                // 老版本还按文件路径存了副本，共用同一文件的记录不能互相继承。
                if (!singleVideo && legacy > 0 && RoomDataManger.getPlaybackDownload(0, path) == null) return 0L;
                return legacy;
            }
        });

        PlayerHelper.updateCfg(mVideoView, mVodPlayerCfg);

        mVideoView.start();

        refreshSeriesSelection();
    }

    /**
     * 离线播放也写入观看历史(与在线播放共用 vodRecord 表)
     * 内核确认可播放后写入，文件损坏或准备期间退出不挤占历史。
     */
    private void saveVodHistory(DownloadEpisode episode) {
        if (Hawk.get(HawkConfig.PRIVATE_BROWSING, false)) {//无痕浏览
            return;
        }
        try {
            if (episode == null) return;
            VodInfo vodInfo = new VodInfo();
            vodInfo.id = episode.vodId;
            vodInfo.name = episode.vodName;
            vodInfo.pic = episode.vodPic;
            vodInfo.sourceKey = ApiConfig.rawSourceKey(episode.sourceKey);
            vodInfo.storageKey = episode.sourceKey;
            vodInfo.playFlag = episode.flag;
            vodInfo.playIndex = episode.episodeIndex;
            vodInfo.playNote = episode.episodeName == null ? "" : episode.episodeName;
            vodInfo.playUrlId = EpisodeProgress.urlId(episode.rawUrl);
            RoomDataManger.insertVodRecord(episode.sourceKey, vodInfo);
            EventBus.getDefault().post(new RefreshEvent(RefreshEvent.TYPE_HISTORY_REFRESH));
        } catch (Throwable th) {
            th.printStackTrace();
        }
    }

    private void initController() {
        mController = new LocalVideoController(this);
        mController.findViewById(R.id.back_btn).setOnClickListener(v -> getOnBackPressedDispatcher().onBackPressed());
        if (singleVideo) {
            mController.findViewById(R.id.play_pre).setVisibility(View.GONE);
            mController.findViewById(R.id.play_next).setVisibility(View.GONE);
            mController.findViewById(R.id.choose_series).setVisibility(View.GONE);
        }
        mController.setListener(new LocalVideoController.VodControlListener() {

            @Override
            public void chooseSeries() {
                showAllSeriesDialog();
            }

            @Override
            public void playNext(boolean rmProgress) {
                if (singleVideo) {
                    if (rmProgress && canSaveDocument()) {
                        SPUtils.getInstance(CacheConst.VIDEO_PROGRESS_SP).put(documentKey, 0L);
                    }
                    showResult(false);
                    return;
                }
                if (mPosition == mVideoList.size() - 1){
                    if (rmProgress) showResult(false);
                    else ToastUtils.showShort(getString(R.string.home39_last));
                } else {
                    mPosition++;
                    play(true);
                }
            }

            @Override
            public void playPre() {
                //playPrevious();
                if (mPosition == 0){
                    ToastUtils.showShort(getString(R.string.home39_first));
                }else {
                    mPosition--;
                    play(true);
                }
            }

            @Override
            public void changeParse(ParseBean pb) {

            }

            @Override
            public void updatePlayerCfg() {

            }

            @Override
            public void replay(boolean replay) {
                resetControls();
                mVideoView.replay(replay);
            }

            @Override
            public void errReplay() {
                showResult(true);
            }

            @Override
            public void selectSubtitle() {

            }

            @Override
            public void selectAudioTrack() {

            }

            @Override
            public void prepared() {
                if (!prepared && !singleVideo) saveVodHistory(mEpisode);
                prepared = true;
                if (singleVideo) {
                    setPinEnabled(true);
                    mBinding.localToggle.setEnabled(true);
                    updateDuration(mVideoView.getDuration());
                }
            }

            @Override
            public void playing(boolean playing) {
                if (!playing && prepared) mVideoView.saveCurrentProgress();
                if (!singleVideo) return;
                mBinding.localToggle.setImageResource(playing ? R.drawable.ic_m3_pause : R.drawable.ic_m3_play_arrow);
                mBinding.localToggle.setContentDescription(getString(playing
                        ? R.string.local_pause_action : R.string.local_play_action));
            }

            @Override
            public void progress(int duration, int position) {
                if (!singleVideo || !prepared) return;
                updateDuration(duration);
                if (!dragging) updatePosition(position);
            }

            @Override
            public void toggleFullScreen() {
                setFullScreen(!mIsFullScreen);
            }

            @Override
            public void exit() {
                finish();
            }
        });

    }

    /** 下方集数列表(与详情页选集同款 FilterChip),点击跳集 */
    private void initSeriesGrid() {
        mSeriesAdapter = new SeriesAdapter(true);
        mSeriesAdapter.setOnItemClickListener((adapter, view, position) -> {
            FastClickCheckUtil.check(view);
            if (position == mPosition) return;
            mPosition = position;
            play(true);
        });
        mBinding.rvSeries.setLayoutManager(new GridLayoutManager(this, 4));
        mBinding.rvSeries.setAdapter(mSeriesAdapter);
        mSeriesAdapter.setNewData(convertLocalVideo());
    }

    /** 播放集变化后原地刷新选中态(不重建数据,保持列表滚动位置) */
    private void refreshSeriesSelection() {
        if (mSeriesAdapter == null || mVideoList.isEmpty()) return;
        for (int i = 0; i < mSeriesAdapter.getData().size(); i++) {
            mSeriesAdapter.getData().get(i).selected = i == mPosition;
        }
        mSeriesAdapter.notifyDataSetChanged();
    }

    /** 竖屏播放窗 ↔ 横屏沉浸全屏 */
    private void setFullScreen(boolean full) {
        if (mIsFullScreen == full) return;
        mVideoView.saveCurrentProgress();
        mIsFullScreen = full;
        CutoutUtil.adaptCutoutAboveAndroidP(this, full);
        if (full) {
            mVideoView.startFullScreen();
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
        } else {
            mVideoView.stopFullScreen();
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
        }
        mController.changedLandscape(full);
        ViewCompat.requestApplyInsets(mBinding.getRoot());
        resizePlayer();
        mBinding.localPanel.setVisibility(full ? View.GONE : View.VISIBLE);
        mBinding.rvSeries.setVisibility(full || singleVideo ? View.GONE : View.VISIBLE);
    }

    private void resizePlayer() {
        View root = mBinding.getRoot();
        int height = root.getHeight() - root.getPaddingTop() - root.getPaddingBottom();
        if (height <= 0) return;
        int target = mIsFullScreen ? ViewGroup.LayoutParams.MATCH_PARENT :
                Math.min(height * 45 / 100, Math.max(root.getWidth() * 9 / 16, height * 36 / 100));
        ViewGroup.LayoutParams params = mBinding.playerContainer.getLayoutParams();
        if (params.height != target) {
            params.height = target;
            mBinding.playerContainer.setLayoutParams(params);
        }
    }

    private boolean canSaveDocument() {
        return documentProgress != null && documentProgress.canSave();
    }

    private void initDocumentControls() {
        if (sample) {
            mBinding.localPinHint.setText(R.string.sample_hint);
            mBinding.localPinHint.setVisibility(View.VISIBLE);
        } else {
            LocalVideoPin.bind(this, mBinding.localPin);
            mBinding.localPinHint.setVisibility(mBinding.localPin.getVisibility());
        }
        mBinding.localToggle.setOnClickListener(v -> {
            if (mVideoView.isPlaying()) mVideoView.pause();
            else mVideoView.resume();
        });
        mBinding.localRewind.setOnClickListener(v -> seek(mVideoView.getCurrentPosition() - 10000L));
        mBinding.localForward.setOnClickListener(v -> seek(mVideoView.getCurrentPosition() + 10000L));
        mBinding.localSeek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onStartTrackingTouch(SeekBar bar) { dragging = true; }

            @Override public void onProgressChanged(SeekBar bar, int value, boolean user) {
                if (!user) return;
                long target = documentDuration * value / bar.getMax();
                if (dragging) mBinding.localElapsed.setText(PlayerUtils.stringForTime((int) target));
                else seek(target); // 键盘与无障碍操作不会触发拖动结束事件。
            }

            @Override public void onStopTrackingTouch(SeekBar bar) {
                dragging = false;
                seek(documentDuration * bar.getProgress() / bar.getMax());
            }
        });
    }

    private void seek(long target) {
        if (!prepared || documentDuration <= 0) return;
        target = Math.max(0L, Math.min(target, documentDuration));
        mVideoView.seekTo(target);
        if (target == 0 && canSaveDocument()) {
            SPUtils.getInstance(CacheConst.VIDEO_PROGRESS_SP).put(documentKey, 0L);
        }
        updatePosition(target);
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        // ScrollView and focused buttons consume Space before Activity.onKeyDown.
        // Keep both halves of this shortcut away from the pin and file actions.
        if (singleVideo && event.hasNoModifiers()) {
            int keyCode = event.getKeyCode();
            if (keyCode == KeyEvent.KEYCODE_SPACE || keyCode == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) {
                if (prepared && event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) {
                    mBinding.localToggle.performClick();
                }
                return true;
            }
        }
        return super.dispatchKeyEvent(event);
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (singleVideo && prepared && event.hasNoModifiers()) {
            switch (keyCode) {
                case KeyEvent.KEYCODE_F:
                    setFullScreen(!mIsFullScreen);
                    return true;
                case KeyEvent.KEYCODE_MEDIA_PLAY:
                    if (!mVideoView.isPlaying()) mVideoView.resume();
                    return true;
                case KeyEvent.KEYCODE_MEDIA_PAUSE:
                    if (mVideoView.isPlaying()) mVideoView.pause();
                    return true;
                case KeyEvent.KEYCODE_MEDIA_REWIND:
                    mBinding.localRewind.performClick();
                    return true;
                case KeyEvent.KEYCODE_MEDIA_FAST_FORWARD:
                    mBinding.localForward.performClick();
                    return true;
            }
        }
        return super.onKeyDown(keyCode, event);
    }

    private void updateDuration(long duration) {
        if (duration <= 0 || documentDuration == duration) return;
        documentDuration = duration;
        mBinding.localDuration.setText(PlayerUtils.stringForTime((int) duration));
        if (canSaveDocument()) SPUtils.getInstance(CacheConst.VIDEO_DURATION_SP).put(documentKey, duration);
        setSeekEnabled(true);
    }

    private void updatePosition(long position) {
        if (documentDuration <= 0) return;
        mBinding.localElapsed.setText(PlayerUtils.stringForTime((int) position));
        mBinding.localSeek.setProgress((int) (position * mBinding.localSeek.getMax() / documentDuration));
    }

    private void setSeekEnabled(boolean enabled) {
        mBinding.localSeek.setEnabled(enabled);
        mBinding.localRewind.setEnabled(enabled);
        mBinding.localForward.setEnabled(enabled);
    }

    private void setPinEnabled(boolean enabled) {
        if (sample) return;
        mBinding.localPin.setEnabled(enabled);
        mBinding.localPin.setAlpha(enabled ? 1f : .45f);
    }

    private void resetControls() {
        prepared = false;
        mBinding.localReplay.setVisibility(View.GONE);
        mBinding.localStatus.setVisibility(View.GONE);
        if (!singleVideo) return;
        documentDuration = 0;
        dragging = false;
        mBinding.localControls.setVisibility(View.VISIBLE);
        mBinding.localToggle.setEnabled(false);
        mBinding.localSeek.setProgress(0);
        mBinding.localElapsed.setText(PlayerUtils.stringForTime(0));
        setSeekEnabled(false);
        setPinEnabled(false);
    }

    private void showResult(boolean error) {
        prepared = false;
        if (mIsFullScreen) setFullScreen(false);
        if (error) setPinEnabled(false);
        mBinding.localControls.setVisibility(View.GONE);
        mBinding.localStatus.setText(error
                ? (sample ? R.string.sample_failed : R.string.local_failed) : R.string.local_finished);
        mBinding.localStatus.setVisibility(View.VISIBLE);
        mBinding.localReplay.setText(error ? R.string.local_retry_action : R.string.local_replay);
        mBinding.localReplay.setVisibility(View.VISIBLE);
        mBinding.localReplay.setOnClickListener(v -> {
            resetControls();
            mVideoView.replay(!error);
        });
        mBinding.localPanel.scrollTo(0, 0);
    }

    void initPlayerCfg() {
        mVodPlayerCfg = new JSONObject();
        try {
            if (!mVodPlayerCfg.has("pl")) {
                // Exo 可用 ContentResolver 直接读取没有文件路径的文档。
                int playerType = singleVideo ? 2 : Hawk.get(HawkConfig.PLAY_TYPE, 2);
                mVodPlayerCfg.put("pl", playerType);
            }
            if (!mVodPlayerCfg.has("pr")) {
                mVodPlayerCfg.put("pr", Hawk.get(HawkConfig.PLAY_RENDER, 0));
            }
            if (!mVodPlayerCfg.has("ijk")) {
                mVodPlayerCfg.put("ijk", Hawk.get(HawkConfig.IJK_CODEC, "硬解码"));
            }
            if (!mVodPlayerCfg.has("sc")) {
                mVodPlayerCfg.put("sc", PlayerHelper.normalizeScaleType(Hawk.get(HawkConfig.PLAY_SCALE, 0)));
            }
            if (!mVodPlayerCfg.has("sp")) {
                mVodPlayerCfg.put("sp", 1.0f);
            }
            if (!mVodPlayerCfg.has("st")) {
                mVodPlayerCfg.put("st", 0);
            }
            if (!mVodPlayerCfg.has("et")) {
                mVodPlayerCfg.put("et", 0);
            }
        } catch (Throwable th) {

        }
        mController.setPlayerConfig(mVodPlayerCfg);
    }

    @Override
    protected void onPause() {
        boolean preparing = mVideoView.getCurrentPlayState() == VideoView.STATE_PREPARING;
        resumeOnReturn = preparing || mVideoView.isPlaying();
        if (preparing) {
            // 此时 pause() 尚未生效，避免离开页面后才开始播放。
            mVideoView.release();
        } else {
            mVideoView.pause();
            mVideoView.saveCurrentProgress();
        }
        super.onPause();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (resumeOnReturn) mVideoView.start();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        unregisterReceiver(mBatteryReceiver);
        if (mVideoView != null) {
            mVideoView.release();
            mVideoView = null;
        }
    }


    private boolean handleBack() {
        if (mAllSeriesRightDialog != null && mAllSeriesRightDialog.isShow()) {
            mAllSeriesRightDialog.dismiss();
            return true;
        }
        if (mIsFullScreen) {
            setFullScreen(false);
            return true;
        }
        return mVideoView.onBackPressed();
    }

    @Override
    public void finish() {
        super.finish();
        EventBus.getDefault().post(new RefreshEvent(RefreshEvent.TYPE_REFRESH, ""));
    }

    public void showAllSeriesDialog(){
        mAllSeriesRightDialog = new XPopup.Builder(this)
                .isViewMode(true)//隐藏导航栏(手势条)在dialog模式下会闪一下,改为view模式,但需处理onBackPress的隐藏,下方同理
                .popupHeight(com.blankj.utilcode.util.ScreenUtils.getScreenHeight())
                .popupPosition(PopupPosition.Right)
                .asCustom(new AllLocalSeriesDialog(this, convertLocalVideo(), (position, text) -> {
                    mPosition = position;
                    play(true);
                }));
        mAllSeriesRightDialog.show();
    }

    private List<VodInfo.VodSeries> convertLocalVideo(){
        List<VodInfo.VodSeries> seriesList = new ArrayList<>();
        for (VideoInfo local : mVideoList) {
            VodInfo.VodSeries vodSeries = new VodInfo.VodSeries(local.getDisplayName(), local.getPath());
            vodSeries.selected = (Objects.equals(mVideoList.get(mPosition).getPath(), vodSeries.url));
            seriesList.add(vodSeries);
        }
        return seriesList;
    }
}
