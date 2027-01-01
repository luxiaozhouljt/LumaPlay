package com.github.tvbox.osc.bean;

import androidx.annotation.NonNull;

import com.github.tvbox.osc.util.HawkConfig;
import com.github.tvbox.osc.util.PlayerHelper;
import com.orhanobut.hawk.Hawk;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Arrays;

import xyz.doikki.videoplayer.player.VideoView;

public class LivePlayerManager {
    JSONObject defaultPlayerConfig = new JSONObject();
    JSONObject currentPlayerConfig;

    public void init(VideoView videoView) {
        try {
            defaultPlayerConfig.put("pl", Hawk.get(HawkConfig.PLAY_TYPE, 2));
            defaultPlayerConfig.put("ijk", Hawk.get(HawkConfig.IJK_CODEC, "硬解码"));
            defaultPlayerConfig.put("pr", Hawk.get(HawkConfig.PLAY_RENDER, 0));
            defaultPlayerConfig.put("sc", PlayerHelper.normalizeScaleType(Hawk.get(HawkConfig.PLAY_SCALE, 0)));
        } catch (JSONException e) {
            e.printStackTrace();
        }
        getDefaultLiveChannelPlayer(videoView);
    }

    public void getDefaultLiveChannelPlayer(VideoView videoView) {
        PlayerHelper.updateCfg(videoView, defaultPlayerConfig);
        try {
            currentPlayerConfig = new JSONObject(defaultPlayerConfig.toString());
        } catch (JSONException e) {
            e.printStackTrace();
        }
    }

    private static final String PLAYER_KEY = "live.player/";

    // 老版本直接把频道名当作全局配置键。仅读取形状匹配的旧播放器配置，不改写原键。
    private static JSONObject readPlayer(String name) {
        Object value = Hawk.get(PLAYER_KEY + name);
        if (value == null && !name.startsWith(PLAYER_KEY)) value = Hawk.get(name);
        if (!(value instanceof JSONObject)) return null;
        JSONObject cfg = (JSONObject) value;
        return cfg.has("pl") && cfg.has("pr") && cfg.has("sc") && cfg.has("ijk") ? cfg : null;
    }

    private void savePlayer(String name, JSONObject cfg) {
        String key = PLAYER_KEY + name;
        if (cfg.toString().equals(defaultPlayerConfig.toString())) {
            // 显式恢复默认后不应再回退到旧版配置。
            Hawk.put(key, false);
        } else {
            Hawk.put(key, cfg);
        }
    }

    public void getLiveChannelPlayer(VideoView videoView, String channelName) {
        JSONObject playerConfig = readPlayer(channelName);
        if (playerConfig == null) {
            if (!currentPlayerConfig.toString().equals(defaultPlayerConfig.toString()))
                getDefaultLiveChannelPlayer(videoView);
            return;
        }
        if (playerConfig.toString().equals(currentPlayerConfig.toString()))
            return;

        try {
            if (playerConfig.getInt("pl") == currentPlayerConfig.getInt("pl")
                    && playerConfig.getInt("pr") == currentPlayerConfig.getInt("pr")
                    && playerConfig.getString("ijk").equals(currentPlayerConfig.getString("ijk"))) {
                videoView.setScreenScaleType(PlayerHelper.normalizeScaleType(playerConfig.getInt("sc")));
            } else {
                PlayerHelper.updateCfg(videoView, playerConfig);
            }
        } catch (JSONException e) {
            e.printStackTrace();
        }

        currentPlayerConfig = playerConfig;
    }

    public ArrayList<String> getLivePlayerNames() {
        return new ArrayList<>(PlayerHelper.supportsIjk()
                ? Arrays.asList("系统", "ijk硬解", "ijk软解", "exo")
                : Arrays.asList("系统", "exo"));
    }

    public int getLivePlayerType() {
        int playerTypeIndex = 0;
        try {
            int playerType = PlayerHelper.effectivePlayerType(currentPlayerConfig.getInt("pl"));
            String ijkCodec = currentPlayerConfig.getString("ijk");
            switch (playerType) {
                case 0:
                    playerTypeIndex = 0;
                    break;
                case 1:
                    if (ijkCodec.equals("硬解码"))
                        playerTypeIndex = 1;
                    else
                        playerTypeIndex = 2;
                    break;
                case 2:
                    playerTypeIndex = PlayerHelper.supportsIjk() ? 3 : 1;
                    break;
            }
        } catch (JSONException e) {
            e.printStackTrace();
        }
        return playerTypeIndex;
    }

    public int getLivePlayerScale() {
        try {
            return PlayerHelper.normalizeScaleType(currentPlayerConfig.getInt("sc")) == VideoView.SCREEN_SCALE_CENTER_CROP ? 1 : 0;
        } catch (JSONException e) {
            e.printStackTrace();
        }
        return 0;
    }

    public void changeLivePlayerType(VideoView videoView, int playerType, String channelName) {
        JSONObject playerConfig = currentPlayerConfig;
        try {
            if (!PlayerHelper.supportsIjk()) {
                // 当前列表只有系统和 Exo。不要覆盖已保存的 IJK 解码偏好。
                if (playerType < 0 || playerType > 1) return;
                playerConfig.put("pl", playerType == 0 ? 0 : 2);
            } else switch (playerType) {
                case 0:
                    playerConfig.put("pl", 0);
                    playerConfig.put("ijk", "软解码");
                    break;
                case 1:
                    playerConfig.put("pl", 1);
                    playerConfig.put("ijk", "硬解码");
                    break;
                case 2:
                    playerConfig.put("pl", 1);
                    playerConfig.put("ijk", "软解码");
                    break;
                case 3:
                    playerConfig.put("pl", 2);
                    playerConfig.put("ijk", "软解码");
                    break;
            }
        } catch (JSONException e) {
            e.printStackTrace();
        }
        PlayerHelper.updateCfg(videoView, playerConfig);

        savePlayer(channelName, playerConfig);

        currentPlayerConfig = playerConfig;
    }

    public void changeLivePlayerScale(@NonNull VideoView videoView, int playerScaleIndex, String channelName){
        int actualScale = (playerScaleIndex == 1 || playerScaleIndex == VideoView.SCREEN_SCALE_CENTER_CROP)
                ? VideoView.SCREEN_SCALE_CENTER_CROP
                : VideoView.SCREEN_SCALE_DEFAULT;
        videoView.setScreenScaleType(actualScale);

        JSONObject playerConfig = currentPlayerConfig;
        try {
            playerConfig.put("sc", actualScale);
        } catch (JSONException e) {
            e.printStackTrace();
        }
        savePlayer(channelName, playerConfig);

        currentPlayerConfig = playerConfig;
    }
}