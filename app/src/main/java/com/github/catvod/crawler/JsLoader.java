package com.github.catvod.crawler;


import com.github.tvbox.osc.base.App;
import com.github.tvbox.osc.util.LOG;
import com.github.tvbox.osc.util.MD5;
import com.github.tvbox.osc.util.js.JsSpider;
import com.github.tvbox.osc.api.JarCachePolicy;

import java.io.File;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import dalvik.system.DexClassLoader;

public class JsLoader {
    private static final int MAX_ACTIVE_JS_SPIDERS = 6;
    private static final Object LRU_LOCK = new Object();
    private static final LinkedHashMap<String, Spider> spiderLru = new LinkedHashMap<>(16, 0.75f, true);
    private static ConcurrentHashMap<String, Spider> spiders = new ConcurrentHashMap<>();
    private static ConcurrentHashMap<String, Class<?>> classs = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<String, Object> spiderLocks = new ConcurrentHashMap<>();

    public static void load() {
        synchronized (LRU_LOCK) {
            for (Spider spider : spiders.values()) {
                try {
                    spider.cancelByTag();
                    spider.destroy();
                } catch (Throwable ignored) {
                }
            }
            spiders.clear();
            spiderLru.clear();
        }
        classs.clear();
    }

    public static void stopAll() {
        for (Spider spider : spiders.values()) {
            try {
                spider.cancelByTag();
            } catch (Throwable ignored) {
            }
        }
    }

    private boolean loadClassLoader(String jar, String key) {
        boolean success = false;
        Class<?> classInit = null;
        try {
            File cacheDir = new File(App.getInstance().getCacheDir().getAbsolutePath() + "/catvod_jsapi");
            if (!cacheDir.exists())
                cacheDir.mkdirs();
            if (new File(jar).canWrite()) return false;
            DexClassLoader classLoader = new DexClassLoader(jar, cacheDir.getAbsolutePath(), null, App.getInstance().getClassLoader());
            // make force wait here, some device async dex load
            int count = 0;
            do {
                try {
                    classInit = classLoader.loadClass("com.github.catvod.js.Method");
                    if (classInit != null) {
                        System.out.println("自定义jsapi加载成功!");
                        success = true;
                        break;
                    }
                    Thread.sleep(200);
                } catch (Throwable th) {
                    th.printStackTrace();
                }
                count++;
            } while (count < 5);

            if (success) {
                classs.put(key, classInit);
            }
        } catch (Throwable th) {
            th.printStackTrace();
        }
        return success;
    }

    private synchronized Class<?> loadJarInternal(String jar, String md5, String key) {
        if (classs.containsKey(key))
            return classs.get(key);
        File cache = new File(App.getInstance().getFilesDir().getAbsolutePath() + "/" + key + ".jar");
        try {
            JarCachePolicy.refreshSiteJar(jar, cache, md5);
            loadClassLoader(cache.getAbsolutePath(), key);
            return classs.get(key);
        } catch (Exception e) {
            android.util.Log.w("Extension", "站点扩展加载失败");
        }
        return null;
    }
    private volatile String recentJarKey = "";


    public Spider getSpider(String key, String api, String ext, String jar) {
        if (key == null || api == null) return new SpiderNull();
        String safeJar = jar == null ? "" : jar;
        Class<?> classLoader = null;
        if (!safeJar.isEmpty()) {
            String[] urls = safeJar.split(";md5;");
            String jarUrl = urls[0];
            String jarKey = MD5.string2MD5(jarUrl);
            String jarMd5 = urls.length > 1 ? urls[1].trim() : "";
            classLoader = loadJarInternal(jarUrl, jarMd5, jarKey);
        }
        recentJarKey = key;
        synchronized (LRU_LOCK) {
            Spider cached = spiderLru.get(key);
            if (cached != null) return cached;
        }
        Object lock = spiderLocks.computeIfAbsent(key, k -> new Object());
        synchronized (lock) {
            synchronized (LRU_LOCK) {
                Spider cached = spiderLru.get(key);
                if (cached != null) return cached;
            }
            try {
                Spider sp = new JsSpider(key, api, classLoader);
                sp.init(App.getInstance(), ext);
                Spider evicted = null;
                synchronized (LRU_LOCK) {
                    spiders.put(key, sp);
                    spiderLru.put(key, sp);
                    if (spiderLru.size() > MAX_ACTIVE_JS_SPIDERS) {
                        Iterator<Map.Entry<String, Spider>> it = spiderLru.entrySet().iterator();
                        if (it.hasNext()) {
                            Map.Entry<String, Spider> oldest = it.next();
                            if (!oldest.getKey().equals(key)) {
                                it.remove();
                                spiders.remove(oldest.getKey());
                                evicted = oldest.getValue();
                            }
                        }
                    }
                }
                if (evicted != null) {
                    try {
                        evicted.destroy();
                    } catch (Throwable ignored) {
                    }
                }
                return sp;
            } catch (Throwable th) {
                th.printStackTrace();
                LOG.e("QuJS", th);
            }
        }
        return new SpiderNull();
    }

    public Object[] proxyInvoke(Map<String, String> params) {
        try {
            Spider proxyFun = spiders.get(recentJarKey);
            if (proxyFun != null) {
                return proxyFun.proxyLocal(params);
            }
        } catch (Throwable th) {
            LOG.e("proxyInvoke", th);
        }
        return null;
    }
}
