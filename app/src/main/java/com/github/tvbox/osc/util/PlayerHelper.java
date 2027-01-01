package com.github.tvbox.osc.util;

import android.app.Activity;
import android.content.Context;

import com.github.tvbox.osc.api.ApiConfig;
import com.github.tvbox.osc.bean.IJKCode;
import com.github.tvbox.osc.player.EXOmPlayer;
import com.github.tvbox.osc.player.IjkMediaPlayer;
import com.github.tvbox.osc.player.render.SurfaceRenderViewFactory;
import com.github.tvbox.osc.player.thirdparty.Kodi;
import com.github.tvbox.osc.player.thirdparty.MXPlayer;
import com.github.tvbox.osc.player.thirdparty.ReexPlayer;
import com.github.tvbox.osc.player.thirdparty.RemoteTVBox;
import com.github.tvbox.osc.player.thirdparty.VlcPlayer;
import com.orhanobut.hawk.Hawk;

import org.json.JSONException;
import org.json.JSONObject;

import java.text.DecimalFormat;
import java.util.ArrayList;
import java.util.HashMap;

import xyz.doikki.videoplayer.player.AndroidMediaPlayerFactory;
import xyz.doikki.videoplayer.player.LegacyNativeCodecs;
import xyz.doikki.videoplayer.player.PlayerFactory;
import xyz.doikki.videoplayer.player.VideoView;
import xyz.doikki.videoplayer.render.TextureRenderViewFactory;

public class PlayerHelper {
    public static void updateCfg(VideoView videoView, JSONObject playerCfg) {
        int playerType = Hawk.get(HawkConfig.PLAY_TYPE, 2);
        int renderType = Hawk.get(HawkConfig.PLAY_RENDER, 0);
        String ijkCode = Hawk.get(HawkConfig.IJK_CODEC, "硬解码");
        int scale = normalizeScaleType(Hawk.get(HawkConfig.PLAY_SCALE, VideoView.SCREEN_SCALE_DEFAULT));
        try {
            playerType = playerCfg.getInt("pl");
            renderType = playerCfg.getInt("pr");
            ijkCode = playerCfg.getString("ijk");
            scale = normalizeScaleType(playerCfg.getInt("sc"));
        } catch (JSONException e) {
            e.printStackTrace();
        }
        IJKCode codec = ApiConfig.get().getIJKCodec(ijkCode);
        applyPlayer(videoView, playerType, renderType, codec);
        videoView.setScreenScaleType(normalizeScaleType(scale));
    }

    public static void updateCfg(VideoView videoView) {
        int playType = Hawk.get(HawkConfig.PLAY_TYPE, 2);
        int renderType = Hawk.get(HawkConfig.PLAY_RENDER, 0);
        applyPlayer(videoView, playType, renderType, null);
    }

    private static void applyPlayer(VideoView videoView, int type, int render, IJKCode codec) {
        PlayerFactory<?> factory;
        if (type == 1 && loadIjk()) {
            factory = new PlayerFactory<IjkMediaPlayer>() {
                @Override
                public IjkMediaPlayer createPlayer(Context context) {
                    return new IjkMediaPlayer(context, codec);
                }
            };
        } else if (type == 1 || type == 2) {
            factory = new PlayerFactory<EXOmPlayer>() {
                @Override
                public EXOmPlayer createPlayer(Context context) {
                    return new EXOmPlayer(context);
                }
            };
        } else {
            factory = AndroidMediaPlayerFactory.create();
        }
        videoView.setPlayerFactory(factory);
        videoView.setRenderViewFactory(render == 1
                ? SurfaceRenderViewFactory.create() : TextureRenderViewFactory.create());
    }

    public static void init() {
        loadIjk();
    }

    private static volatile Boolean ijkAvailable;

    public static boolean supportsIjk() {
        return LegacyNativeCodecs.supported() && !Boolean.FALSE.equals(ijkAvailable);
    }

    public static int effectivePlayerType(int type) {
        return type == 1 && !supportsIjk() ? 2 : type;
    }

    private static synchronized boolean loadIjk() {
        if (!supportsIjk()) return false;
        if (ijkAvailable != null) return ijkAvailable;
        try {
            // 默认加载器会将 libplayer 及其依赖的链接错误传到这里。
            tv.danmaku.ijk.media.player.IjkMediaPlayer.loadLibrariesOnce(null);
            ijkAvailable = true;
        } catch (UnsatisfiedLinkError | SecurityException error) {
            ijkAvailable = false;
            android.util.Log.w("LumaPlay", "IJK 加载失败，本次运行将改用 Exo 播放器", error);
        }
        return ijkAvailable;
    }

    public static String getPlayerName(int playType) {
        playType = effectivePlayerType(playType);
        HashMap<Integer, String> playersInfo = getPlayersInfo();
        if (playersInfo.containsKey(playType)) {
            return playersInfo.get(playType);
        } else {
            return "系统播放器";
        }
    }

    private static HashMap<Integer, String> mPlayersInfo = null;
    public static HashMap<Integer, String> getPlayersInfo() {
        if (mPlayersInfo == null) {
            HashMap<Integer, String> playersInfo = new HashMap<>();
            playersInfo.put(0, "系统播放器");
            playersInfo.put(1, "IJK播放器");
            playersInfo.put(2, "Exo播放器");
            playersInfo.put(10, "MX播放器");
            playersInfo.put(11, "Reex播放器");
            playersInfo.put(12, "Kodi播放器");
            playersInfo.put(13, "附近TVBox");
            playersInfo.put(14, "VLC播放器");
            mPlayersInfo = playersInfo;
        }
        return mPlayersInfo;
    }

    private static HashMap<Integer, Boolean> mPlayersExistInfo = null;
    public static HashMap<Integer, Boolean> getPlayersExistInfo() {
        if (mPlayersExistInfo == null) {
            HashMap<Integer, Boolean> playersExist = new HashMap<>();
            playersExist.put(0, false);
            playersExist.put(2, true);
            playersExist.put(10, MXPlayer.getPackageInfo() != null);
            playersExist.put(11, ReexPlayer.getPackageInfo() != null);
            playersExist.put(12, Kodi.getPackageInfo() != null);
            playersExist.put(13, RemoteTVBox.getAvalible() != null);
            playersExist.put(14, VlcPlayer.getPackageInfo() != null);
            mPlayersExistInfo = playersExist;
        }
        HashMap<Integer, Boolean> available = new HashMap<>(mPlayersExistInfo);
        available.put(1, supportsIjk());
        return available;
    }

    public static Boolean getPlayerExist(int playType) {
        HashMap<Integer, Boolean> playersExistInfo = getPlayersExistInfo();
        if (playersExistInfo.containsKey(playType)) {
            return playersExistInfo.get(playType);
        } else {
            return false;
        }
    }

    public static ArrayList<Integer> getExistPlayerTypes() {
        HashMap<Integer, Boolean> playersExistInfo = getPlayersExistInfo();
        ArrayList<Integer> existPlayers = new ArrayList<>();
        for(Integer playerType : playersExistInfo.keySet()) {
            if (playersExistInfo.get(playerType)) {
                existPlayers.add(playerType);
            }
        }
        return existPlayers;
    }

    public static Boolean runExternalPlayer(int playerType, Activity activity, String url, String title, String subtitle, HashMap<String, String> headers) {
        return runExternalPlayer(playerType, activity, url, title, subtitle, headers, 0);
    }

    public static Boolean runExternalPlayer(int playerType, Activity activity, String url, String title, String subtitle, HashMap<String, String> headers, long progress) {
        boolean callResult = false;
        switch (playerType) {
            case 10: {
                callResult = MXPlayer.run(activity, url, title, subtitle, headers);
                break;
            }
            case 11: {
                callResult = ReexPlayer.run(activity, url, title, subtitle, headers);
                break;
            }
            case 12: {
                callResult = Kodi.run(activity, url, title, subtitle, headers);
                break;
            }
            case 13: {
                callResult = RemoteTVBox.run(activity, url, title, subtitle, headers);
                break;
            }
            case 14: {
                callResult = VlcPlayer.run(activity, url, title, subtitle, progress);
                break;
            }
        }
        return callResult;
    }

    public static String getRenderName(int renderType) {
        if (renderType == 1) {
            return "SurfaceView";
        } else {
            return "TextureView";
        }
    }

    public static int normalizeScaleType(int screenScaleType) {
        return screenScaleType == VideoView.SCREEN_SCALE_CENTER_CROP
                ? VideoView.SCREEN_SCALE_CENTER_CROP
                : VideoView.SCREEN_SCALE_DEFAULT;
    }

    public static int toggleScaleType(int screenScaleType) {
        return normalizeScaleType(screenScaleType) == VideoView.SCREEN_SCALE_CENTER_CROP
                ? VideoView.SCREEN_SCALE_DEFAULT
                : VideoView.SCREEN_SCALE_CENTER_CROP;
    }

    public static String getScaleName(int screenScaleType) {
        return normalizeScaleType(screenScaleType) == VideoView.SCREEN_SCALE_CENTER_CROP
                ? "铺满全屏"
                : "正常适配";
    }

    public static String formatResolutionLabel(int width, int height) {
        if (width <= 0 || height <= 0) return "";
        int shortEdge = Math.min(width, height);
        int longEdge = Math.max(width, height);
        if (longEdge >= 3840 || shortEdge >= 2160) return "4K";
        if (longEdge >= 2560 || shortEdge >= 1440) return "1440P";
        if (longEdge >= 1920 || shortEdge >= 1080) return "1080P";
        if (longEdge >= 1280 || shortEdge >= 720) return "720P";
        return shortEdge + "P";
    }

    public static String getDisplaySpeed(long speed) {
        if(speed > 1048576)
            return new DecimalFormat("#.00").format(speed / 1048576d) + "Mb/s";
        else if(speed > 1024)
            return (speed / 1024) + "Kb/s";
        else
            return speed > 0?speed + "B/s":"";
    }
}
