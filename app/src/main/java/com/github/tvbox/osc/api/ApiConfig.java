package com.github.tvbox.osc.api;

import com.github.tvbox.osc.R;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.system.Os;
import android.text.TextUtils;
import android.util.Base64;

import androidx.annotation.WorkerThread;

import com.github.catvod.crawler.JarLoader;
import com.github.catvod.crawler.JsLoader;
import com.github.catvod.crawler.Spider;
import com.github.tvbox.osc.base.App;
import com.github.tvbox.osc.download.PlayUrlResolver;
import com.github.tvbox.osc.bean.LiveChannelGroup;
import com.github.tvbox.osc.bean.IJKCode;
import com.github.tvbox.osc.bean.ParseBean;
import com.github.tvbox.osc.bean.SourceBean;
import com.github.tvbox.osc.server.ControlManager;
import com.github.tvbox.osc.util.AES;
import com.github.tvbox.osc.util.AdBlocker;
import com.github.tvbox.osc.util.DefaultConfig;
import com.github.tvbox.osc.util.HawkConfig;
import com.github.tvbox.osc.util.HeavyTaskUtil;
import com.github.tvbox.osc.util.MD5;
import com.github.tvbox.osc.util.VideoParseRuler;
import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import com.lzy.okgo.OkGo;
import com.lzy.okgo.callback.AbsCallback;
import com.lzy.okgo.model.Response;
import com.orhanobut.hawk.Hawk;

import org.apache.commons.lang3.StringUtils;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import okio.ByteString;

/**
 * @author pj567
 * @date :2020/12/18
 * @description:
 */
public class ApiConfig {
    private static ApiConfig instance;
    private LinkedHashMap<String, SourceBean> sourceBeanList;
    private SourceBean mHomeSource;
    private ParseBean mDefaultParse;
    private volatile List<LiveChannelGroup> liveChannelGroupList;
    private List<ParseBean> parseBeanList;
    private List<String> vipParseFlags;
    private List<IJKCode> ijkCodes;
    private String spider = null;
    public String wallpaper = "";

    private SourceBean emptyHome = new SourceBean();

    private volatile JarLoader jarLoader = new JarLoader();
    private JsLoader jsLoader = new JsLoader();
    private volatile long configGeneration;
    private volatile String loadedConfigUrl;
    private static final Pattern STORAGE_PREFIX = Pattern.compile("^lp1:[0-9a-f]{64}:");
    private String storagePrefix = "";

    /** 切换或清空订阅前彻底清理旧订阅的站点/线路/直播运行时状态，防止新订阅加载期间或失败后残留旧源名称 */
    public synchronized void clearRuntimeConfig() {
        configGeneration++;
        loadedConfigUrl = null;
        storagePrefix = "";
        if (sourceBeanList != null) sourceBeanList.clear();
        mHomeSource = null;
        mDefaultParse = null;
        if (parseBeanList != null) parseBeanList.clear();
        liveChannelGroupList = new ArrayList<>();
        spider = null;
        jarLoader = new JarLoader();
    }

    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private String userAgent = "okhttp/3.15";

    private String requestAccept = "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,image/apng,*/*;q=0.8,application/signed-exchange;v=b3;q=0.9";

    private ApiConfig() {
        sourceBeanList = new LinkedHashMap<>();
        liveChannelGroupList = new ArrayList<>();
        parseBeanList = new ArrayList<>();
    }

    public static ApiConfig get() {
        if (instance == null) {
            synchronized (ApiConfig.class) {
                if (instance == null) {
                    instance = new ApiConfig();
                }
            }
        }
        return instance;
    }

    public static String FindResult(String json, String configKey) {
        String content = json;
        try {
            if (AES.isJson(content)) return content;
            Pattern pattern = Pattern.compile("[A-Za-z0]{8}\\*\\*");
            Matcher matcher = pattern.matcher(content);
            if(matcher.find()){
                content=content.substring(content.indexOf(matcher.group()) + 10);
                content = new String(Base64.decode(content, Base64.DEFAULT));
            }
            if (content.startsWith("2423")) {
                String data = content.substring(content.indexOf("2324") + 4, content.length() - 26);
                content = new String(AES.toBytes(content)).toLowerCase();
                String key = AES.rightPadding(content.substring(content.indexOf("$#") + 2, content.indexOf("#$")), "0", 16);
                String iv = AES.rightPadding(content.substring(content.length() - 13), "0", 16);
                json = AES.CBC(data, key, iv);
            }else if (configKey !=null && !AES.isJson(content)) {
                json = AES.ECB(content, configKey);
            }
            else{
                json = content;
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
        return json;
    }

    private static byte[] getImgJar(String body){
        Pattern pattern = Pattern.compile("[A-Za-z0]{8}\\*\\*");
        Matcher matcher = pattern.matcher(body);
        if(matcher.find()){
            body = body.substring(body.indexOf(matcher.group()) + 10);
            return Base64.decode(body, Base64.DEFAULT);
        }
        return "".getBytes();
    }

    public enum ConfigLoadMode {
        PREFER_CACHE, CACHE_AND_REFRESH, REFRESH;

        boolean tryCache(BooleanSupplier load, Runnable scheduleRefresh) {
            if (this == REFRESH || !load.getAsBoolean()) return false;
            if (this == CACHE_AND_REFRESH) scheduleRefresh.run();
            return true;
        }

        boolean restoreOnFailure(String requestedUrl, String loadedUrl) {
            return this == REFRESH && !requestedUrl.equals(loadedUrl);
        }
    }

    // 在派发后台任务前确定顺序，旧的静默刷新不能覆盖后发的手动刷新。
    public void loadConfig(ConfigLoadMode mode, LoadConfigCallback callback) {
        String apiUrl = Hawk.get(HawkConfig.API_URL, "").trim();
        if (apiUrl.isEmpty() || apiUrl.startsWith("assets://builtin/")) {
            clearRuntimeConfig();
            postOnMain(() -> callback.error("-1"));
            return;
        }
        final long request;
        synchronized (this) {
            request = ++configGeneration;
        }
        HeavyTaskUtil.executeNewTask(() -> {
            String error = loadConfig(apiUrl, mode, request);
            postOnMain(() -> {
                if (!isCurrentConfig(apiUrl, request)) return;
                if (error == null) callback.success();
                else callback.error(error);
            });
        });
    }

    private boolean isCurrentConfig(String apiUrl, long request) {
        return request == configGeneration && apiUrl.equals(Hawk.get(HawkConfig.API_URL, "").trim());
    }

    @WorkerThread
    private String loadConfig(String apiUrl, ConfigLoadMode mode, long request) {
        if (LocalSubscription.isCopy(apiUrl)) {
            // 单文件导入只读取应用自己的副本。不能把本地标识或文件路径当成网络地址。
            if (!isCurrentConfig(apiUrl, request)) return null;
            try {
                applyConfig(apiUrl, LocalSubscription.load(App.getInstance().getFilesDir(), apiUrl), request);
                return null;
            } catch (Exception e) {
                return App.getInstance().getString(R.string.home39_local_unavailable);
            }
        }
        File cache = new File(App.getInstance().getFilesDir(), MD5.encode(apiUrl));
        String[] parts = apiUrl.split(";pk;", 2);
        String configKey = parts.length > 1 ? parts[1] : null;
        String address = parts[0];
        String error = App.getInstance().getString(R.string.home39_fetch_error);
        try {
            String configUrl = address.startsWith("clan") ? clanToAddress(address)
                    : address.startsWith("http") ? address : "http://" + address;
            if (mode.tryCache(() -> loadCachedConfig(apiUrl, cache, request),
                    () -> refreshConfigQuietly(apiUrl, configUrl, configKey, cache, request))) return null;
            if (!isCurrentConfig(apiUrl, request)) return null;
            String raw = fetchConfigRaw(configUrl);
            if (!TextUtils.isEmpty(raw)) {
                String json = readConfigBody(apiUrl, configKey, raw);
                if (applyConfig(apiUrl, json, request)) {
                    saveConfigCache(cache, json, apiUrl, request);
                }
                return null;
            }
        } catch (Exception e) {
            error = App.getInstance().getString(R.string.home39_parse_error);
        }
        // 手动刷新失败时保留当前可用的站点、扩展和页面；尚未加载过才从磁盘恢复。
        if (mode.restoreOnFailure(apiUrl, loadedConfigUrl)
                && loadCachedConfig(apiUrl, cache, request)) return null;
        if (apiUrl.startsWith("clan://localhost/")) {
            return App.getInstance().getString(R.string.home39_legacy);
        }
        return error;
    }

    @WorkerThread
    public void loadJar(boolean useCache, String spider, LoadConfigCallback callback) {
        final JarLoader loader;
        synchronized (this) {
            if (!spider.equals(this.spider)) return;
            loader = jarLoader;
        }
        String[] urls = spider.split(";md5;", 2);
        String jarUrl = urls[0].trim();
        String md5 = urls.length > 1 ? urls[1].trim() : "";
        // 保留 img+ 和查询参数，按扩展地址独立缓存，不复用来源未知的旧 csp.jar。
        String cacheName = "csp-" + ByteString.encodeUtf8(jarUrl).sha256().hex() + ".jar";
        File cache = new File(App.getInstance().getFilesDir(), cacheName);

        if (JarCachePolicy.canReuse(cache, useCache, md5, System.currentTimeMillis())) {
            loadCachedJar(loader, cache, callback);
            return;
        }

        boolean isJarInImg = jarUrl.startsWith("img+");
        if (isJarInImg) jarUrl = jarUrl.substring(4);
        OkGo.<File>get(jarUrl)
                .headers("User-Agent", userAgent)
                .headers("Accept", requestAccept)
                .execute(new AbsCallback<File>() {

            @Override
            public File convertResponse(okhttp3.Response response) throws Throwable {
                if (!response.isSuccessful() || response.body() == null) throw new IOException("扩展请求失败");
                InputStream input = isJarInImg ? new java.io.ByteArrayInputStream(getImgJar(response.body().string()))
                        : response.body().byteStream();
                File tmp = JarCachePolicy.stage(cache, input, md5);
                try {
                    synchronized (ApiConfig.this) {
                        if (loader != jarLoader) {
                            throw new IOException("扩展已切换或缓存写入失败");
                        }
                        Os.rename(tmp.getAbsolutePath(), cache.getAbsolutePath());
                    }
                    return cache;
                } finally {
                    JarCachePolicy.discard(tmp);
                }
            }

            @Override
            public void onSuccess(Response<File> response) {
                // OkGo 回调固定回主线程; DexClassLoader 加载挪到后台线程(修复此前主线程加载)
                HeavyTaskUtil.executeNewTask(() -> loadCachedJar(loader, response.body(), callback));
            }

            @Override
            public void onError(Response<File> response) {
                super.onError(response);
                if (loader == jarLoader) callback.error("");
            }
        });
    }

    /** 在后台加载，切换订阅后丢弃旧任务的结果，避免覆盖新订阅的扩展状态。 */
    @WorkerThread
    private void loadCachedJar(JarLoader loader, File cache, LoadConfigCallback callback) {
        if (loader != jarLoader) return;
        boolean ok = loader.load(cache.getAbsolutePath());
        postOnMain(() -> {
            if (loader != jarLoader) return;
            if (ok) callback.success();
            else callback.error("");
        });
    }

    /** 优先使用 TVBox 通用 okhttp/3.15 UA 拉取配置，失败时自动回退浏览器 UA 提升网关兼容性 */
    private String fetchConfigRaw(String configUrl) {
        String body = PlayUrlResolver.fetchText(configUrl, userAgent);
        if (body == null || body.trim().isEmpty()) {
            body = PlayUrlResolver.fetchText(configUrl);
        }
        return body;
    }

    private boolean loadCachedConfig(String apiUrl, File cache, long request) {
        if (!cache.isFile()) return false;
        try {
            return applyConfig(apiUrl, readTextFile(cache), request);
        } catch (Exception e) {
            return false;
        }
    }

    /** 冷启动先展示缓存，静默刷新只验证、写盘，不改变当前站点或播放器状态。 */
    private void refreshConfigQuietly(String apiUrl, String configUrl, String configKey, File cache, long request) {
        HeavyTaskUtil.executeNewTask(() -> {
            try {
                if (!isCurrentConfig(apiUrl, request)) return;
                String raw = fetchConfigRaw(configUrl);
                if (TextUtils.isEmpty(raw)) return;
                String json = readConfigBody(apiUrl, configKey, raw);
                if (shouldUpdateCache(readTextFile(cache), json)) {
                    saveConfigCache(cache, json, apiUrl, request);
                }
            } catch (Exception ignored) {
                // 网络异常或返回了错误页，继续使用上一次有效的缓存。
            }
        });
    }

    private String readConfigBody(String apiUrl, String configKey, String content) {
        String result = content == null ? "" : content;
        result = FindResult(result, configKey);
        // 本地地址含本次服务的临时路径，只在应用配置时展开，不写入配置缓存。
        if (apiUrl.startsWith("clan://localhost/")) return result;
        if (apiUrl.startsWith("clan")) {
            result = clanContentFix(clanToAddress(apiUrl), result);
        }
        //假相對路徑
        result = fixContentPath(apiUrl, result);
        return result;
    }

    static boolean shouldUpdateCache(String old, String json) throws IOException {
        if (json == null || json.trim().isEmpty()) return false;
        if (old != null && old.trim().equals(json.trim())) return false;
        parseConfigJson(json);
        return true;
    }

    /** 先写临时文件再原子改名: 避免后台刷新写缓存与读取方并发时读到半截文件 */
    private void saveConfigCache(File cache, String json, String apiUrl, long request) {
        File tmp = null;
        try {
            tmp = File.createTempFile("config-", ".tmp", cache.getParentFile());
            try (FileOutputStream out = new FileOutputStream(tmp)) {
                out.write(json.getBytes(StandardCharsets.UTF_8));
            }
            synchronized (this) {
                if (isCurrentConfig(apiUrl, request)) {
                    Os.rename(tmp.getAbsolutePath(), cache.getAbsolutePath());
                }
            }
        } catch (Exception e) {
            e.printStackTrace();
        } finally {
            if (tmp != null) tmp.delete();
        }
    }

    private String readTextFile(File f) {
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                new FileInputStream(f), StandardCharsets.UTF_8))) {
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) {
                sb.append(line).append("\n");
            }
            return sb.toString();
        } catch (IOException e) {
            return null;
        }
    }

    private void postOnMain(Runnable r) {
        if (Looper.myLooper() == Looper.getMainLooper()) r.run();
        else mainHandler.post(r);
    }

    private boolean applyConfig(String apiUrl, String json, long request) throws IOException {
        if (apiUrl.startsWith("clan://localhost/") && json != null) {
            json = resolveLocalConfig(clanToAddress(apiUrl.split(";pk;", 2)[0]), json);
        }
        JsonObject infoJson = parseConfigJson(json);
        synchronized (this) {
            if (!isCurrentConfig(apiUrl, request)) return false;
            applyConfigJson(apiUrl, infoJson);
            loadedConfigUrl = apiUrl;
            storagePrefix = "lp1:" + ByteString.encodeUtf8(apiUrl).sha256().hex() + ":";
            return true;
        }
    }

    // 手动和静默刷新共用无副作用的校验，避免错误页或不完整配置覆盖上次可用的订阅。
    static JsonObject parseConfigJson(String json) throws IOException {
        if (json == null || json.isEmpty()) throw new IllegalArgumentException("Empty config");
        JsonReader reader = new JsonReader(new StringReader(json.trim()));
        reader.setLenient(true); // TVBox 订阅允许注释
        JsonObject config = new Gson().fromJson(reader, JsonObject.class);
        if (config == null || reader.peek() != JsonToken.END_DOCUMENT || !hasUsableSource(config)) {
            throw new IllegalArgumentException("Invalid subscription");
        }
        // 以下可选字段在应用配置时会直接读取，部分字段仅冷启动时加载。
        if (config.has("rules")) {
            for (JsonElement item : config.getAsJsonArray("rules")) {
                JsonObject rule = item.getAsJsonObject();
                if (rule.has("host")) {
                    rule.get("host").getAsString();
                    if (rule.has("rule")) checkStrings(rule.getAsJsonArray("rule"));
                    if (rule.has("filter")) checkStrings(rule.getAsJsonArray("filter"));
                }
                if (rule.has("hosts") && rule.has("regex")) {
                    checkStrings(rule.getAsJsonArray("hosts"));
                    checkStrings(rule.getAsJsonArray("regex"));
                }
            }
        }
        if (config.has("ads")) checkStrings(config.getAsJsonArray("ads"));
        if (config.has("ijk")) {
            for (JsonElement item : config.getAsJsonArray("ijk")) {
                JsonObject group = item.getAsJsonObject();
                group.get("group").getAsString();
                for (JsonElement option : group.getAsJsonArray("options")) {
                    JsonObject value = option.getAsJsonObject();
                    value.get("category").getAsString();
                    value.get("name").getAsString();
                    value.get("value").getAsString();
                }
            }
        }
        return config;
    }

    private static void checkStrings(JsonArray values) {
        for (JsonElement value : values) value.getAsString();
    }

    private static boolean hasUsableSource(JsonObject config) {
        if (config.has("sites") && config.get("sites").isJsonArray()) {
            for (JsonElement item : config.getAsJsonArray("sites")) {
                if (!item.isJsonObject()) continue;
                JsonObject site = item.getAsJsonObject();
                if (!DefaultConfig.safeJsonString(site, "key", "").isEmpty()
                        && !DefaultConfig.safeJsonString(site, "api", "").isEmpty()) return true;
            }
        }
        // 纯直播订阅也可以只包含外部地址或内联频道分组。
        if (!config.has("lives") || !config.get("lives").isJsonArray()) return false;
        JsonArray lives = config.getAsJsonArray("lives");
        if (lives.size() == 0 || !lives.get(0).isJsonObject()) return false;
        JsonObject first = lives.get(0).getAsJsonObject();
        String live = first.toString();
        if (live.contains("proxy://")) return live.contains("ext=");
        if (first.has("type") || !first.has("channels")) {
            return !DefaultConfig.safeJsonString(first, "url", "").isEmpty();
        }
        // loadLives 读取分组名和频道名时要求字段存在，缺失会使整组加载失败。
        boolean hasChannel = false;
        for (JsonElement group : lives) {
            JsonObject item = group.getAsJsonObject();
            item.get("group").getAsString();
            for (JsonElement channel : item.getAsJsonArray("channels")) {
                JsonObject entry = channel.getAsJsonObject();
                entry.get("name").getAsString();
                for (String url : DefaultConfig.safeJsonStringList(entry, "urls")) {
                    if (!url.trim().isEmpty()) hasChannel = true;
                }
            }
        }
        return hasChannel;
    }

    private void applyConfigJson(String apiUrl, JsonObject infoJson) {
        // spider
        // 新配置即使没有主扩展或扩展加载失败，也不能继续使用旧站点的实例。
        jarLoader = new JarLoader();
        spider = DefaultConfig.safeJsonString(infoJson, "spider", "");
        // wallpaper
        wallpaper = DefaultConfig.safeJsonString(infoJson, "wallpaper", "");
        // 远端站点源（单条字段异常自动跳过，不拖垮整份订阅）
        SourceBean firstSite = null;
        if (sourceBeanList != null) {
            sourceBeanList.clear();
        }
        if (infoJson.has("sites") && infoJson.get("sites").isJsonArray()) {
            for (JsonElement opt : infoJson.get("sites").getAsJsonArray()) {
                if (opt == null || !opt.isJsonObject()) continue;
                try {
                    JsonObject obj = opt.getAsJsonObject();
                    String siteKey = DefaultConfig.safeJsonString(obj, "key", "").trim();
                    String siteName = DefaultConfig.safeJsonString(obj, "name", "").trim();
                    String siteApi = DefaultConfig.safeJsonString(obj, "api", "").trim();
                    if (siteKey.isEmpty() || siteApi.isEmpty()) continue;
                    SourceBean sb = new SourceBean();
                    sb.setKey(siteKey);
                    sb.setName(siteName.isEmpty() ? siteKey : siteName);
                    sb.setType(DefaultConfig.safeJsonInt(obj, "type", 0));
                    sb.setApi(siteApi);
                    sb.setSearchable(DefaultConfig.safeJsonInt(obj, "searchable", 1));
                    sb.setQuickSearch(DefaultConfig.safeJsonInt(obj, "quickSearch", 1));
                    sb.setFilterable(DefaultConfig.safeJsonInt(obj, "filterable", 1));
                    sb.setPlayerUrl(DefaultConfig.safeJsonString(obj, "playUrl", ""));
                    if (obj.has("ext") && !obj.get("ext").isJsonNull()
                            && (obj.get("ext").isJsonObject() || obj.get("ext").isJsonArray())) {
                        sb.setExt(obj.get("ext").toString());
                    } else {
                        sb.setExt(DefaultConfig.safeJsonString(obj, "ext", ""));
                    }
                    sb.setJar(DefaultConfig.safeJsonString(obj, "jar", ""));
                    sb.setPlayerType(DefaultConfig.safeJsonInt(obj, "playerType", -1));
                    sb.setCategories(DefaultConfig.safeJsonStringList(obj, "categories"));
                    sb.setClickSelector(DefaultConfig.safeJsonString(obj, "click", ""));
                    if (firstSite == null) {
                        firstSite = sb;
                    }
                    sourceBeanList.put(siteKey, sb);
                } catch (Throwable ignored) {
                }
            }
        }
        if (sourceBeanList != null && !sourceBeanList.isEmpty()) {
            String home = Hawk.get(HawkConfig.HOME_API, "");
            SourceBean sh = getSource(home);
            if (sh == null)
                setSourceBean(firstSite);
            else
                setSourceBean(sh);
        } else {
            mHomeSource = null;
        }
        // 需要使用vip解析的flag
        vipParseFlags = DefaultConfig.safeJsonStringList(infoJson, "flags");
        // 解析地址（兼容 ext 为对象或字符串或 null）
        parseBeanList.clear();
        mDefaultParse = null;
        if (infoJson.has("parses") && infoJson.get("parses").isJsonArray()) {
            JsonArray parses = infoJson.get("parses").getAsJsonArray();
            for (JsonElement opt : parses) {
                if (opt == null || !opt.isJsonObject()) continue;
                try {
                    JsonObject obj = opt.getAsJsonObject();
                    String name = DefaultConfig.safeJsonString(obj, "name", "").trim();
                    String url = DefaultConfig.safeJsonString(obj, "url", "").trim();
                    if (url.isEmpty()) continue;
                    ParseBean pb = new ParseBean();
                    pb.setName(name.isEmpty() ? url : name);
                    pb.setUrl(url);
                    String ext = "";
                    if (obj.has("ext") && !obj.get("ext").isJsonNull()) {
                        JsonElement extEl = obj.get("ext");
                        ext = (extEl.isJsonObject() || extEl.isJsonArray())
                                ? extEl.toString()
                                : DefaultConfig.safeJsonString(obj, "ext", "");
                    }
                    pb.setExt(ext);
                    pb.setType(DefaultConfig.safeJsonInt(obj, "type", 0));
                    parseBeanList.add(pb);
                } catch (Throwable ignored) {
                }
            }
        }
        // 获取默认解析
        if (parseBeanList != null && parseBeanList.size() > 0) {
            String defaultParse = Hawk.get(HawkConfig.DEFAULT_PARSE, "");
            if (!TextUtils.isEmpty(defaultParse))
                for (ParseBean pb : parseBeanList) {
                    if (pb.getName().equals(defaultParse))
                        setDefaultParse(pb);
                }
            if (mDefaultParse == null)
                setDefaultParse(parseBeanList.get(0));
        }
        // 直播源
        liveChannelGroupList = new ArrayList<>();
        String liveURL = Hawk.get(HawkConfig.LIVE_URL, "").trim();

        String liveURL_final = null;
        try {
            // 自定义列表由直播页独立加载，清空后仍能使用订阅中的频道。
            if (liveURL.startsWith("clan://")) {
                liveURL_final = clanContentFix(clanToAddress(apiUrl), liveURL);
            } else if (infoJson.has("lives") && infoJson.get("lives").isJsonArray()) {
                JsonArray livesArr = infoJson.get("lives").getAsJsonArray();
                if (livesArr.size() > 0 && livesArr.get(0).isJsonObject()) {
                    JsonObject livesOBJ = livesArr.get(0).getAsJsonObject();
                    String lives = livesOBJ.toString();
                    int index = lives.indexOf("proxy://");
                    if (index != -1) {
                        int endIndex = lives.lastIndexOf("\"");
                        String url = lives.substring(index, endIndex);
                        url = DefaultConfig.checkReplaceProxy(url);

                        String extUrl = Uri.parse(url).getQueryParameter("ext");
                        if (extUrl != null && !extUrl.isEmpty()) {
                            String extUrlFix;
                            if (extUrl.startsWith("http") || extUrl.startsWith("clan://")) {
                                extUrlFix = extUrl;
                            } else {
                                extUrlFix = new String(Base64.decode(extUrl, Base64.DEFAULT | Base64.URL_SAFE | Base64.NO_WRAP), StandardCharsets.UTF_8);
                            }
                            if (extUrlFix.startsWith("clan://")) {
                                extUrlFix = clanContentFix(clanToAddress(apiUrl), extUrlFix);
                            }
                            if (liveURL.isEmpty()) putLiveHistory(extUrlFix);
                            liveURL_final = extUrlFix;
                        }

                        if (liveURL.isEmpty() && livesOBJ.has("epg")) {
                            String epg = livesOBJ.get("epg").getAsString();
                            Hawk.put(HawkConfig.EPG_URL, epg);
                        }
                    } else if (!livesOBJ.has("type") && livesOBJ.has("channels")) {
                        // 直接内联的 JSON 频道分组列表
                        loadLives(livesArr);
                    } else if (livesOBJ.has("url")) {
                        // FongMi / TVBox 标准 lives 项：兼容 type=0 (txt/m3u) 与 type=1 (json) 以及外部地址
                        if (liveURL.isEmpty() && livesOBJ.has("epg")) {
                            Hawk.put(HawkConfig.EPG_URL, livesOBJ.get("epg").getAsString());
                        }
                        String url = livesOBJ.get("url").getAsString().trim();
                        if (url.startsWith("./") && apiUrl != null && apiUrl.startsWith("http")) {
                            int slash = apiUrl.lastIndexOf('/');
                            if (slash > 0) {
                                url = apiUrl.substring(0, slash + 1) + url.substring(2);
                            }
                        } else if (url.startsWith("clan://")) {
                            url = clanContentFix(clanToAddress(apiUrl), url);
                        }
                        if (!TextUtils.isEmpty(url)) {
                            if (liveURL.isEmpty()) putLiveHistory(url);
                            liveURL_final = url;
                        }
                    }
                }
            }

            if (!StringUtils.isBlank(liveURL_final)) {
                String encoded = Base64.encodeToString(liveURL_final.getBytes(StandardCharsets.UTF_8), Base64.DEFAULT | Base64.URL_SAFE | Base64.NO_WRAP);
                String proxyUrl = "http://127.0.0.1:9978/proxy?do=live&type=txt&ext=" + encoded;
                LiveChannelGroup liveChannelGroup = new LiveChannelGroup();
                liveChannelGroup.setGroupName(proxyUrl);
                liveChannelGroupList = java.util.Collections.singletonList(liveChannelGroup);
            }
        } catch (Throwable th) {
            th.printStackTrace();
        }


        //video parse rule for host
        if (infoJson.has("rules")) {
            VideoParseRuler.clearRule();
            for(JsonElement oneHostRule : infoJson.getAsJsonArray("rules")) {
                JsonObject obj = (JsonObject) oneHostRule;
                if (obj.has("host")) {
                    String host = obj.get("host").getAsString();
                    if (obj.has("rule")) {
                        JsonArray ruleJsonArr = obj.getAsJsonArray("rule");
                        ArrayList<String> rule = new ArrayList<>();
                        for (JsonElement one : ruleJsonArr) {
                            String oneRule = one.getAsString();
                            rule.add(oneRule);
                        }
                        if (rule.size() > 0) {
                            VideoParseRuler.addHostRule(host, rule);
                        }
                    }
                    if (obj.has("filter")) {
                        JsonArray filterJsonArr = obj.getAsJsonArray("filter");
                        ArrayList<String> filter = new ArrayList<>();
                        for (JsonElement one : filterJsonArr) {
                            String oneFilter = one.getAsString();
                            filter.add(oneFilter);
                        }
                        if (filter.size() > 0) {
                            VideoParseRuler.addHostFilter(host, filter);
                        }
                    }
                }
                if (obj.has("hosts") && obj.has("regex")) {
                    ArrayList<String> rule = new ArrayList<>();
                    JsonArray regexArray = obj.getAsJsonArray("regex");
                    for (JsonElement one : regexArray) {
                        rule.add(one.getAsString());
                    }

                    JsonArray array = obj.getAsJsonArray("hosts");
                    for (JsonElement one : array) {
                        String host = one.getAsString();
                        VideoParseRuler.addHostRule(host, rule);
                    }
                }
            }
        }

        String defaultIJKADS="{\"ijk\":[{\"options\":[{\"name\":\"opensles\",\"category\":4,\"value\":\"0\"},{\"name\":\"framedrop\",\"category\":4,\"value\":\"1\"},{\"name\":\"soundtouch\",\"category\":4,\"value\":\"1\"},{\"name\":\"start-on-prepared\",\"category\":4,\"value\":\"1\"},{\"name\":\"http-detect-rangeupport\",\"category\":1,\"value\":\"0\"},{\"name\":\"fflags\",\"category\":1,\"value\":\"fastseek\"},{\"name\":\"skip_loop_filter\",\"category\":2,\"value\":\"48\"},{\"name\":\"reconnect\",\"category\":4,\"value\":\"1\"},{\"name\":\"enable-accurate-seek\",\"category\":4,\"value\":\"0\"},{\"name\":\"mediacodec\",\"category\":4,\"value\":\"0\"},{\"name\":\"mediacodec-all-videos\",\"category\":4,\"value\":\"0\"},{\"name\":\"mediacodec-auto-rotate\",\"category\":4,\"value\":\"0\"},{\"name\":\"mediacodec-handle-resolution-change\",\"category\":4,\"value\":\"0\"},{\"name\":\"mediacodec-hevc\",\"category\":4,\"value\":\"0\"},{\"name\":\"max-buffer-size\",\"category\":4,\"value\":\"15728640\"}],\"group\":\"软解码\"},{\"options\":[{\"name\":\"opensles\",\"category\":4,\"value\":\"0\"},{\"name\":\"framedrop\",\"category\":4,\"value\":\"1\"},{\"name\":\"soundtouch\",\"category\":4,\"value\":\"1\"},{\"name\":\"start-on-prepared\",\"category\":4,\"value\":\"1\"},{\"name\":\"http-detect-rangeupport\",\"category\":1,\"value\":\"0\"},{\"name\":\"fflags\",\"category\":1,\"value\":\"fastseek\"},{\"name\":\"skip_loop_filter\",\"category\":2,\"value\":\"48\"},{\"name\":\"reconnect\",\"category\":4,\"value\":\"1\"},{\"name\":\"enable-accurate-seek\",\"category\":4,\"value\":\"0\"},{\"name\":\"mediacodec\",\"category\":4,\"value\":\"1\"},{\"name\":\"mediacodec-all-videos\",\"category\":4,\"value\":\"1\"},{\"name\":\"mediacodec-auto-rotate\",\"category\":4,\"value\":\"1\"},{\"name\":\"mediacodec-handle-resolution-change\",\"category\":4,\"value\":\"1\"},{\"name\":\"mediacodec-hevc\",\"category\":4,\"value\":\"1\"},{\"name\":\"max-buffer-size\",\"category\":4,\"value\":\"15728640\"}],\"group\":\"硬解码\"}],\"ads\":[\"mimg.0c1q0l.cn\",\"www.googletagmanager.com\",\"www.google-analytics.com\",\"mc.usihnbcq.cn\",\"mg.g1mm3d.cn\",\"mscs.svaeuzh.cn\",\"cnzz.hhttm.top\",\"tp.vinuxhome.com\",\"cnzz.mmstat.com\",\"www.baihuillq.com\",\"s23.cnzz.com\",\"z3.cnzz.com\",\"c.cnzz.com\",\"stj.v1vo.top\",\"z12.cnzz.com\",\"img.mosflower.cn\",\"tips.gamevvip.com\",\"ehwe.yhdtns.com\",\"xdn.cqqc3.com\",\"www.jixunkyy.cn\",\"sp.chemacid.cn\",\"hm.baidu.com\",\"s9.cnzz.com\",\"z6.cnzz.com\",\"um.cavuc.com\",\"mav.mavuz.com\",\"wofwk.aoidf3.com\",\"z5.cnzz.com\",\"xc.hubeijieshikj.cn\",\"tj.tianwenhu.com\",\"xg.gars57.cn\",\"k.jinxiuzhilv.com\",\"cdn.bootcss.com\",\"ppl.xunzhuo123.com\",\"xomk.jiangjunmh.top\",\"img.xunzhuo123.com\",\"z1.cnzz.com\",\"s13.cnzz.com\",\"xg.huataisangao.cn\",\"z7.cnzz.com\",\"xg.huataisangao.cn\",\"z2.cnzz.com\",\"s96.cnzz.com\",\"q11.cnzz.com\",\"thy.dacedsfa.cn\",\"xg.whsbpw.cn\",\"s19.cnzz.com\",\"z8.cnzz.com\",\"s4.cnzz.com\",\"f5w.as12df.top\",\"ae01.alicdn.com\",\"www.92424.cn\",\"k.wudejia.com\",\"vivovip.mmszxc.top\",\"qiu.xixiqiu.com\",\"cdnjs.hnfenxun.com\",\"cms.qdwght.com\"]}";
        JsonObject defaultJson=new Gson().fromJson(defaultIJKADS, JsonObject.class);
        // 广告地址
        if(AdBlocker.isEmpty()){
            //默认广告拦截
            for (JsonElement host : defaultJson.getAsJsonArray("ads")) {
                AdBlocker.addAdHost(host.getAsString());
            }
            //追加的广告拦截
            if(infoJson.has("ads")){
                for (JsonElement host : infoJson.getAsJsonArray("ads")) {
                    if(!AdBlocker.hasHost(host.getAsString())){
                        AdBlocker.addAdHost(host.getAsString());
                    }
                }
            }
        }
        // IJK解码配置
        if(ijkCodes==null){
            ijkCodes = new ArrayList<>();
            boolean foundOldSelect = false;
            String ijkCodec = Hawk.get(HawkConfig.IJK_CODEC, "");
            JsonArray ijkJsonArray = infoJson.has("ijk")?infoJson.get("ijk").getAsJsonArray():defaultJson.get("ijk").getAsJsonArray();
            for (JsonElement opt : ijkJsonArray) {
                JsonObject obj = (JsonObject) opt;
                String name = obj.get("group").getAsString();
                LinkedHashMap<String, String> baseOpt = new LinkedHashMap<>();
                for (JsonElement cfg : obj.get("options").getAsJsonArray()) {
                    JsonObject cObj = (JsonObject) cfg;
                    String key = cObj.get("category").getAsString() + "|" + cObj.get("name").getAsString();
                    String val = cObj.get("value").getAsString();
                    baseOpt.put(key, val);
                }
                IJKCode codec = new IJKCode();
                codec.setName(name);
                codec.setOption(baseOpt);
                if (name.equals(ijkCodec) || TextUtils.isEmpty(ijkCodec)) {
                    codec.selected(true);
                    ijkCodec = name;
                    foundOldSelect = true;
                } else {
                    codec.selected(false);
                }
                ijkCodes.add(codec);
            }
            if (!foundOldSelect && ijkCodes.size() > 0) {
                ijkCodes.get(0).selected(true);
            }
        }
    }

    private void putLiveHistory(String url) {
        if (!url.isEmpty()) {
            ArrayList<String> liveHistory = Hawk.get(HawkConfig.LIVE_HISTORY, new ArrayList<String>());
            if (!liveHistory.contains(url))
                liveHistory.add(0, url);
            if (liveHistory.size() > 20)
                liveHistory.remove(20);
            Hawk.put(HawkConfig.LIVE_HISTORY, liveHistory);
        }
    }

    private void loadLives(JsonArray livesArray) {
        liveChannelGroupList = com.github.tvbox.osc.util.live.LivePlaylist.groups(livesArray);
    }

    public String getSpider() {
        return spider;
    }

    public Spider getCSP(SourceBean sourceBean) {
        boolean js = sourceBean.getApi().endsWith(".js") || sourceBean.getApi().contains(".js?");
        if (js) return jsLoader.getSpider(sourceBean.getKey(), sourceBean.getApi(), sourceBean.getExt(), sourceBean.getJar());
        return jarLoader.getSpider(sourceBean.getKey(), sourceBean.getApi(), sourceBean.getExt(), sourceBean.getJar());
    }

    public Object[] proxyLocal(Map param) {
        return jarLoader.proxyInvoke(param);
    }

    public JSONObject jsonExt(String key, LinkedHashMap<String, String> jxs, String url) {
        return jarLoader.jsonExt(key, jxs, url);
    }

    public JSONObject jsonExtMix(String flag, String key, String name, LinkedHashMap<String, HashMap<String, String>> jxs, String url) {
        return jarLoader.jsonExtMix(flag, key, name, jxs, url);
    }

    public interface LoadConfigCallback {
        void success();

        void retry();

        void error(String msg);
    }

    public interface FastParseCallback {
        void success(boolean parse, String url, Map<String, String> header);

        void fail(int code, String msg);
    }

    public synchronized SourceBean getSource(String key) {
        if (key == null || sourceBeanList == null || !sourceBeanList.containsKey(key))
            return null;
        return sourceBeanList.get(key);
    }

    // 本地记录按实际加载的订阅隔离，接口请求仍使用站点原始 key。
    public synchronized String getStorageKey(String key) {
        return TextUtils.isEmpty(key) ? key : storagePrefix + key;
    }

    public static String rawSourceKey(String storedKey) {
        return storedKey == null ? null : STORAGE_PREFIX.matcher(storedKey).replaceFirst("");
    }

    public synchronized SourceBean getStoredSource(String storedKey) {
        String key = rawSourceKey(storedKey);
        if (TextUtils.isEmpty(key)) return null;
        // 无前缀的是旧版记录，打开详情时还需校验片名。
        if (!key.equals(storedKey) && !storedKey.equals(getStorageKey(key))) return null;
        return getSource(key);
    }

    public synchronized void setSourceBean(SourceBean sourceBean) {
        this.mHomeSource = sourceBean;
        if (sourceBean != null && sourceBean.getKey() != null) {
            Hawk.put(HawkConfig.HOME_API, sourceBean.getKey());
        }
    }

    public void setDefaultParse(ParseBean parseBean) {
        if (this.mDefaultParse != null)
            this.mDefaultParse.setDefault(false);
        this.mDefaultParse = parseBean;
        Hawk.put(HawkConfig.DEFAULT_PARSE, parseBean.getName());
        parseBean.setDefault(true);
    }

    public ParseBean getDefaultParse() {
        return mDefaultParse;
    }

    public synchronized List<SourceBean> getSourceBeanList() {
        return sourceBeanList == null ? new ArrayList<>() : new ArrayList<>(sourceBeanList.values());
    }

    public synchronized List<ParseBean> getParseBeanList() {
        return parseBeanList == null ? new ArrayList<>() : new ArrayList<>(parseBeanList);
    }

    public List<String> getVipParseFlags() {
        return vipParseFlags;
    }

    public synchronized SourceBean getHomeSourceBean() {
        return mHomeSource == null ? emptyHome : mHomeSource;
    }

    public List<LiveChannelGroup> getChannelGroupList() {
        return liveChannelGroupList;
    }

    /**
     * 避免离线(订阅未配置成功时),parseJson未调用,ijkCodes未初始化报空指针
     * @return
     */
    private List<IJKCode> offlineGetIjkCodes() {

        String defaultIJKADS = "{\"ijk\":[{\"options\":[{\"name\":\"opensles\",\"category\":4,\"value\":\"0\"},{\"name\":\"framedrop\",\"category\":4,\"value\":\"1\"},{\"name\":\"soundtouch\",\"category\":4,\"value\":\"1\"},{\"name\":\"start-on-prepared\",\"category\":4,\"value\":\"1\"},{\"name\":\"http-detect-rangeupport\",\"category\":1,\"value\":\"0\"},{\"name\":\"fflags\",\"category\":1,\"value\":\"fastseek\"},{\"name\":\"skip_loop_filter\",\"category\":2,\"value\":\"48\"},{\"name\":\"reconnect\",\"category\":4,\"value\":\"1\"},{\"name\":\"enable-accurate-seek\",\"category\":4,\"value\":\"0\"},{\"name\":\"mediacodec\",\"category\":4,\"value\":\"0\"},{\"name\":\"mediacodec-all-videos\",\"category\":4,\"value\":\"0\"},{\"name\":\"mediacodec-auto-rotate\",\"category\":4,\"value\":\"0\"},{\"name\":\"mediacodec-handle-resolution-change\",\"category\":4,\"value\":\"0\"},{\"name\":\"mediacodec-hevc\",\"category\":4,\"value\":\"0\"},{\"name\":\"max-buffer-size\",\"category\":4,\"value\":\"15728640\"}],\"group\":\"软解码\"},{\"options\":[{\"name\":\"opensles\",\"category\":4,\"value\":\"0\"},{\"name\":\"framedrop\",\"category\":4,\"value\":\"1\"},{\"name\":\"soundtouch\",\"category\":4,\"value\":\"1\"},{\"name\":\"start-on-prepared\",\"category\":4,\"value\":\"1\"},{\"name\":\"http-detect-rangeupport\",\"category\":1,\"value\":\"0\"},{\"name\":\"fflags\",\"category\":1,\"value\":\"fastseek\"},{\"name\":\"skip_loop_filter\",\"category\":2,\"value\":\"48\"},{\"name\":\"reconnect\",\"category\":4,\"value\":\"1\"},{\"name\":\"enable-accurate-seek\",\"category\":4,\"value\":\"0\"},{\"name\":\"mediacodec\",\"category\":4,\"value\":\"1\"},{\"name\":\"mediacodec-all-videos\",\"category\":4,\"value\":\"1\"},{\"name\":\"mediacodec-auto-rotate\",\"category\":4,\"value\":\"1\"},{\"name\":\"mediacodec-handle-resolution-change\",\"category\":4,\"value\":\"1\"},{\"name\":\"mediacodec-hevc\",\"category\":4,\"value\":\"1\"},{\"name\":\"max-buffer-size\",\"category\":4,\"value\":\"15728640\"}],\"group\":\"硬解码\"}],\"ads\":[\"mimg.0c1q0l.cn\",\"www.googletagmanager.com\",\"www.google-analytics.com\",\"mc.usihnbcq.cn\",\"mg.g1mm3d.cn\",\"mscs.svaeuzh.cn\",\"cnzz.hhttm.top\",\"tp.vinuxhome.com\",\"cnzz.mmstat.com\",\"www.baihuillq.com\",\"s23.cnzz.com\",\"z3.cnzz.com\",\"c.cnzz.com\",\"stj.v1vo.top\",\"z12.cnzz.com\",\"img.mosflower.cn\",\"tips.gamevvip.com\",\"ehwe.yhdtns.com\",\"xdn.cqqc3.com\",\"www.jixunkyy.cn\",\"sp.chemacid.cn\",\"hm.baidu.com\",\"s9.cnzz.com\",\"z6.cnzz.com\",\"um.cavuc.com\",\"mav.mavuz.com\",\"wofwk.aoidf3.com\",\"z5.cnzz.com\",\"xc.hubeijieshikj.cn\",\"tj.tianwenhu.com\",\"xg.gars57.cn\",\"k.jinxiuzhilv.com\",\"cdn.bootcss.com\",\"ppl.xunzhuo123.com\",\"xomk.jiangjunmh.top\",\"img.xunzhuo123.com\",\"z1.cnzz.com\",\"s13.cnzz.com\",\"xg.huataisangao.cn\",\"z7.cnzz.com\",\"xg.huataisangao.cn\",\"z2.cnzz.com\",\"s96.cnzz.com\",\"q11.cnzz.com\",\"thy.dacedsfa.cn\",\"xg.whsbpw.cn\",\"s19.cnzz.com\",\"z8.cnzz.com\",\"s4.cnzz.com\",\"f5w.as12df.top\",\"ae01.alicdn.com\",\"www.92424.cn\",\"k.wudejia.com\",\"vivovip.mmszxc.top\",\"qiu.xixiqiu.com\",\"cdnjs.hnfenxun.com\",\"cms.qdwght.com\"]}";
        JsonObject defaultJson = new Gson().fromJson(defaultIJKADS, JsonObject.class);

        List<IJKCode> ijkCodes = new ArrayList<>();
        boolean foundOldSelect = false;
        String ijkCodec = Hawk.get(HawkConfig.IJK_CODEC, "");
        JsonArray ijkJsonArray = defaultJson.get("ijk").getAsJsonArray();
        for (JsonElement opt : ijkJsonArray) {
            JsonObject obj = (JsonObject) opt;
            String name = obj.get("group").getAsString();
            LinkedHashMap<String, String> baseOpt = new LinkedHashMap<>();
            for (JsonElement cfg : obj.get("options").getAsJsonArray()) {
                JsonObject cObj = (JsonObject) cfg;
                String key = cObj.get("category").getAsString() + "|" + cObj.get("name").getAsString();
                String val = cObj.get("value").getAsString();
                baseOpt.put(key, val);
            }
            IJKCode codec = new IJKCode();
            codec.setName(name);
            codec.setOption(baseOpt);
            if (name.equals(ijkCodec) || TextUtils.isEmpty(ijkCodec)) {
                codec.selected(true);
                ijkCodec = name;
                foundOldSelect = true;
            } else {
                codec.selected(false);
            }
            ijkCodes.add(codec);
        }
        if (!foundOldSelect && ijkCodes.size() > 0) {
            ijkCodes.get(0).selected(true);
        }
        return ijkCodes;
    }

    /**
     * 订阅成功还是用拉取的ijk解码配置,未拉取成功时用默认的
     * @return
     */
    public List<IJKCode> getIjkCodes() {
        return (ijkCodes == null || ijkCodes.isEmpty()) ? offlineGetIjkCodes() : ijkCodes;
    }

    public IJKCode getCurrentIJKCode() {
        String codeName = Hawk.get(HawkConfig.IJK_CODEC, "");
        return getIJKCodec(codeName);
    }

    public IJKCode getIJKCodec(String name) {
        List<IJKCode> codes = getIjkCodes();
        if (codes == null || codes.isEmpty()) {
            return null;
        }
        for (IJKCode code : codes) {
            if (code != null && code.getName() != null && code.getName().equals(name))
                return code;
        }
        return codes.get(0);
    }

    String clanToAddress(String lanLink) {
        if (lanLink.startsWith("clan://localhost/")) {
            return ControlManager.get().getFileAddress() + lanLink.substring("clan://localhost/".length());
        } else {
            String link = lanLink.substring(7);
            int end = link.indexOf('/');
            return "http://" + link.substring(0, end) + "/file/" + link.substring(end + 1);
        }
    }

    static String resolveLocalConfig(String configUrl, String json) {
        String parent = configUrl.substring(0, configUrl.lastIndexOf('/') + 1);
        // 老版本地配置缓存里可能含有上次运行的端口，统一换成本次的只读入口。
        String content = json.replaceAll("http://127\\.0\\.0\\.1:\\d+/file/", "clan://");
        return clanContentFix(configUrl, content)
                .replace("\"./", "\"" + parent)
                .replace("'./", "'" + parent);
    }

    static String clanContentFix(String lanLink, String content) {
        String fix = lanLink.substring(0, lanLink.indexOf("/file/") + 6);
        return content.replace("clan://localhost/", fix).replace("clan://", fix);
    }

    String fixContentPath(String url, String content) {
        if (content.contains("\"./")) {
            if(!url.startsWith("http") && !url.startsWith("clan://")){
                url = "http://" + url;
            }
            if(url.startsWith("clan://"))url=clanToAddress(url);
            content = content.replace("./", url.substring(0,url.lastIndexOf("/") + 1));
        }
        return content;
    }
}
