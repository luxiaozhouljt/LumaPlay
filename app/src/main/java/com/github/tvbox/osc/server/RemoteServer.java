package com.github.tvbox.osc.server;

import android.content.Context;

import com.github.tvbox.osc.api.ApiConfig;
import com.github.tvbox.osc.util.LocalIPAddress;
import com.github.tvbox.osc.util.OkGoHelper;
import com.google.gson.Gson;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import fi.iki.elonen.NanoHTTPD;

/**
 * @author pj567
 * @date :2021/1/5
 * 仅供本机播放器、IJK DNS 和订阅加载使用。DLNA 发现和控制由投屏服务负责。
 */
public class RemoteServer extends NanoHTTPD {
    public static volatile int serverPort = 9978;
    private String playlistPath;
    private String playlist;

    private final File storageRoot;
    // 即使只监听回环地址，同机其他应用也能连接。每次启动都更换本地文件入口。
    private final String filePrefix = "/" + UUID.randomUUID() + "/file/";

    RemoteServer(int port, File storageRoot) {
        super("127.0.0.1", port);
        this.storageRoot = storageRoot;
    }

    String getLoadAddress() {
        return "http://" + getHostname() + ":" + getListeningPort() + "/";
    }

    String getFileAddress() {
        return getLoadAddress() + filePrefix.substring(1);
    }

    synchronized String publishPlaylist(String content) {
        playlistPath = "/m3u8/" + UUID.randomUUID() + ".m3u8";
        playlist = content;
        return getLoadAddress() + playlistPath.substring(1);
    }

    private synchronized Response servePlaylist(String path) {
        if (!path.equals(playlistPath)) return notFound();
        Response result = newFixedLengthResponse(Response.Status.OK, "application/vnd.apple.mpegurl", playlist);
        result.addHeader("Cache-Control", "no-store");
        return result;
    }

    public static String getLocalIPAddress(Context context) {
        return LocalIPAddress.getLocalIPAddress(context);
    }

    @Override
    public Response serve(IHTTPSession session) {
        if (session.getMethod() != Method.GET) {
            return newFixedLengthResponse(Response.Status.METHOD_NOT_ALLOWED, MIME_PLAINTEXT, "GET only");
        }
        String path = session.getUri();
        if (path.startsWith(filePrefix)) {
            return serveFile(path.substring(filePrefix.length()));
        }
        switch (path) {
            case "/proxy":
                return serveProxy(session);
            case "/dns-query":
                return serveDns(session.getParms().get("name"));
            default:
                return servePlaylist(path);
        }
    }

    private static Response notFound() {
        return newFixedLengthResponse(Response.Status.NOT_FOUND, MIME_PLAINTEXT, "Not found");
    }

    private Response serveFile(String path) {
        if (path.isEmpty() || path.startsWith("/") || path.contains("\\") || path.contains(":")) {
            return notFound();
        }
        try {
            File root = storageRoot.getCanonicalFile();
            File file = new File(root, path).getCanonicalFile();
            if (!file.getPath().startsWith(root.getPath() + File.separator) || !file.isFile()) {
                return notFound();
            }
            Response result = newFixedLengthResponse(Response.Status.OK, "application/octet-stream",
                    new FileInputStream(file), file.length());
            result.addHeader("Cache-Control", "no-store");
            return result;
        } catch (IOException | SecurityException ignored) {
            return notFound();
        }
    }

    private static Response serveDns(String name) {
        if (name == null || name.trim().isEmpty()) {
            return newFixedLengthResponse(Response.Status.BAD_REQUEST, MIME_PLAINTEXT, "Missing name");
        }
        byte[] data;
        try {
            data = OkGoHelper.dnsOverHttps.lookupHttpsForwardSync(name);
        } catch (Throwable ignored) {
            data = new byte[0];
        }
        return newFixedLengthResponse(Response.Status.OK, "application/dns-message",
                new ByteArrayInputStream(data), data.length);
    }

    private static Response serveProxy(IHTTPSession session) {
        Map<String, String> params = new HashMap<>(session.getParms());
        if (!params.containsKey("do")) {
            return newFixedLengthResponse(Response.Status.BAD_REQUEST, MIME_PLAINTEXT, "Missing action");
        }
        params.putAll(session.getHeaders());
        params.put("request-headers", new Gson().toJson(session.getHeaders()));
        Object[] result = ApiConfig.get().proxyLocal(params);
        if (result == null || result.length < 3 || !(result[0] instanceof Integer)
                || !(result[1] instanceof String) || (result[2] != null && !(result[2] instanceof InputStream))) {
            return newFixedLengthResponse(Response.Status.SERVICE_UNAVAILABLE, MIME_PLAINTEXT, "Proxy unavailable");
        }
        Response.Status status = Response.Status.lookup((int) result[0]);
        Response response = newChunkedResponse(status == null ? Response.Status.INTERNAL_ERROR : status,
                (String) result[1], (InputStream) result[2]);
        if (result.length > 3 && result[3] instanceof Map) {
            for (Map.Entry<?, ?> header : ((Map<?, ?>) result[3]).entrySet()) {
                if (header.getKey() instanceof String && header.getValue() instanceof String) {
                    response.addHeader((String) header.getKey(), (String) header.getValue());
                }
            }
        }
        return response;
    }
}
