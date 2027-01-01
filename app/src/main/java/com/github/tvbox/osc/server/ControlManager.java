package com.github.tvbox.osc.server;

import android.os.Environment;

import com.github.tvbox.osc.util.HawkConfig;
import com.github.tvbox.osc.util.LOG;
import com.orhanobut.hawk.Hawk;

import java.io.IOException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import tv.danmaku.ijk.media.player.IjkMediaPlayer;

/**
 * @author pj567
 * @date :2021/1/4
 */
public class ControlManager {
    private static final ControlManager INSTANCE = new ControlManager();
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private RemoteServer server;
    private long generation;

    private ControlManager() {}

    public static ControlManager get() {
        return INSTANCE;
    }

    // 保留旧 JS 扩展调用签名，代理始终只在本机可用。
    public synchronized String getAddress(boolean local) {
        return requireServer().getLoadAddress();
    }

    public synchronized String getFileAddress() {
        return requireServer().getFileAddress();
    }

    public synchronized String publishPlaylist(String content, String originalUrl) {
        if (content == null) return originalUrl;
        try {
            return requireServer().publishPlaylist(content);
        } catch (IllegalStateException failure) {
            LOG.e(failure);
            return originalUrl;
        }
    }

    /** 后台预热与首次请求共用同一个启动过程，避免发布尚未绑定端口的服务。 */
    public synchronized void startServer() {
        long request = generation;
        executor.execute(() -> {
            synchronized (ControlManager.this) {
                if (request == generation) {
                    try {
                        requireServer();
                    } catch (IllegalStateException failure) {
                        LOG.e(failure);
                    }
                }
            }
        });
    }

    private RemoteServer requireServer() {
        if (server != null && server.isAlive()) return server;
        // 优先沿用原端口。如果已被占用，请系统分配空闲端口。
        int port = RemoteServer.serverPort;
        while (true) {
            RemoteServer candidate = new RemoteServer(port, Environment.getExternalStorageDirectory());
            try {
                candidate.start();
                RemoteServer.serverPort = candidate.getListeningPort();
                IjkMediaPlayer.setDotPort(Hawk.get(HawkConfig.DOH_URL, 0) > 0, RemoteServer.serverPort);
                server = candidate;
                return server;
            } catch (IOException error) {
                candidate.stop();
                if (port == 0) throw new IllegalStateException("无法启动本地播放代理", error);
                port = 0;
            }
        }
    }

    public synchronized void stopServer() {
        generation++;
        if (server != null) {
            server.stop();
            server = null;
        }
    }
}
