package com.github.tvbox.osc.download;

import com.github.tvbox.osc.util.OkGoHelper;

import java.io.IOException;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

import okhttp3.Call;
import okhttp3.Dispatcher;
import okhttp3.EventListener;
import okhttp3.OkHttpClient;

/**
 * 下载引擎专用 OkHttp 客户端。
 * 只跟踪缓存的请求，不会误伤在线播放、订阅等请求。
 */
public class DownloadHttp {

    private static OkHttpClient client;
    // 同步 execute() 拿到响应头就会退出 Dispatcher，但下载可能还在阻塞读取响应体。
    private static final Set<Call> transfers = ConcurrentHashMap.newKeySet();

    public static synchronized OkHttpClient client() {
        if (client == null) {
            client = OkGoHelper.getDefaultClient().newBuilder()
                    .dispatcher(new Dispatcher())
                    .eventListener(new EventListener() {
                        @Override public void callStart(Call call) { transfers.add(call); }
                        @Override public void callEnd(Call call) { transfers.remove(call); }
                        @Override public void callFailed(Call call, IOException error) { transfers.remove(call); }
                    })
                    .addInterceptor(chain -> {
                        if (!DownloadTaskManager.get().checkNetwork()) {
                            throw new IOException("等待可用网络");
                        }
                        return chain.proceed(chain.request());
                    })
                    .build();
        }
        return client;
    }

    /** HLS 播放列表/分片/密钥请求用:callTimeout 兜底,防止对端黑洞连接无限阻塞 */
    public static OkHttpClient hlsClient() {
        return client().newBuilder()
                .callTimeout(60, TimeUnit.SECONDS)
                .build();
    }

    /** 暂停/取消时打断引擎内所有在途请求(阻塞中的 execute 会立即抛 IOException) */
    public static void cancelAll() {
        for (Call call : transfers) call.cancel();
    }
}
