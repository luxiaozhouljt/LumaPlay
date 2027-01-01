package com.github.tvbox.osc.data

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.util.Base64
import com.github.tvbox.osc.api.LocalSubscription
import com.github.tvbox.osc.bean.Subscription
import com.github.tvbox.osc.util.HawkConfig as H
import com.github.tvbox.osc.util.live.LocalLivePlaylist
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import com.orhanobut.hawk.AndroidSettingsEncryption
import com.orhanobut.hawk.DefaultHawkFacade
import com.orhanobut.hawk.HawkBuilder
import java.io.StringReader

/** 准备阶段只读。候选设置可一次提交到 Hawk2，不需要替换设备密钥。 */
internal object BackupPreferences {
    private const val KEY = "cipher_key"
    private const val KEYS = "crypto.KEY_256"
    private val required = setOf(H.DEBUG_OPEN, H.HOME_REC, H.PLAY_TYPE, H.IJK_CODEC)

    data class Prepared(val values: Map<String, String>, val subscriptions: Int, val missingFiles: Int)

    fun prepare(app: Context, raw: String): Prepared {
        val values = linkedMapOf<String, String>()
        JsonReader(StringReader(raw)).use { input ->
            input.beginObject()
            while (input.hasNext()) {
                val name = input.nextName()
                require(name.isNotBlank() && name !in values && input.peek() == JsonToken.STRING)
                values[name] = input.nextString()
            }
            input.endObject()
            require(input.peek() == JsonToken.END_DOCUMENT)
        }
        require(values.keys.containsAll(required))
        val source = cipher(requireNotNull(values.remove(KEY)))
        // 旧目录备份合并了 Conceal 的全部键，独立的 MAC 密钥不能转存到 Hawk2。
        val legacyMac = values["mac_key"]
        if (legacyMac != null && '@' !in legacyMac) {
            require(Base64.decode(legacyMac, Base64.DEFAULT).size == 64)
            values.remove("mac_key")
        }
        val local = requireNotNull(app.getSharedPreferences(KEYS, Context.MODE_PRIVATE).getString(KEY, null))
        val destination = cipher(local)

        // Hawk 2.0.1 在第一个 @ 之前保存类型信息。保留原 JSON，避免重新序列化
        // 自定义数据、旧频道设置和嵌套集合时丢失字段或改变数值类型。
        for (entry in values.entries) {
            val name = entry.key
            val packed = entry.value
            val separator = packed.indexOf('@')
            require(separator > 0)
            val header = packed.substring(0, separator)
            val plain = source.decrypt(name, Base64.decode(packed.substring(separator + 1), Base64.DEFAULT))
            validateHeader(name, header, plain)
            entry.setValue(header + "@" + Base64.encodeToString(destination.encrypt(name, plain), Base64.NO_WRAP))
        }

        val reader = isolatedReader(app, values, local)
        val references = mutableSetOf<String>()
        var subscriptions = 0
        var active = ""
        for (name in values.keys) {
            val type = scalarType(name)
            when {
                type != null -> {
                    val item = reader.get<Any>(name)
                    require(type.isInstance(item))
                    if (item is Float) require(item.isFinite())
                    if (name == H.API_URL) active = (item as String).trim()
                    if (name == H.LIVE_URL) references.add((item as String).trim())
                }
                name == H.SUBSCRIPTIONS -> {
                    val list = reader.get<Any>(name)
                    require(list is List<*>)
                    subscriptions = list.size
                    for (item in list) {
                        require(item is Subscription && !item.url.isNullOrBlank())
                        references.add(item.url.trim())
                    }
                }
                name == H.LIVE_HISTORY || name == H.HISTORY_SEARCH -> {
                    val list = reader.get<Any>(name)
                    require(list is List<*>)
                    for (item in list) {
                        require(item is String)
                        if (name == H.LIVE_HISTORY) references.add(item.trim())
                    }
                }
                name == H.SOURCES_FOR_SEARCH -> {
                    val sources = reader.get<Any>(name)
                    require(sources is Map<*, *> && sources.all { (key, value) ->
                        key is String && value is Map<*, *> && value.keys.all { it is String }
                    })
                }
            }
        }
        if (active.isNotEmpty()) {
            references.add(active)
            if (subscriptions == 0) subscriptions = 1
        }
        return Prepared(values, subscriptions, references.count { missing(app, it) })
    }

    private fun cipher(encoded: String) = SettingsCipher(Base64.decode(encoded, Base64.DEFAULT))

    private fun scalarType(name: String): Class<*>? = when (name) {
        H.DEBUG_OPEN, H.SHOW_PREVIEW, H.HIDE_LIVE, H.PRIVATE_BROWSING, H.DOWNLOAD_WIFI_ONLY,
        H.VIDEO_PURIFY, H.IJK_CACHE_PLAY, H.FAST_SEARCH_MODE, H.LIVE_CHANNEL_REVERSE,
        H.LIVE_CROSS_GROUP, H.LIVE_SHOW_NET_SPEED, H.LIVE_SHOW_TIME -> Boolean::class.javaObjectType
        H.HOME_REC, H.PLAY_TYPE, H.PLAY_RENDER, H.PLAY_SCALE, H.PLAY_TIME_STEP, H.DOH_URL,
        H.BACKGROUND_PLAY_TYPE, H.HISTORY_NUM, H.LIVE_CONNECT_TIMEOUT, H.SUBTITLE_TEXT_SIZE,
        H.SUBTITLE_TIME_DELAY -> Int::class.javaObjectType
        H.VIDEO_SPEED -> Float::class.javaObjectType
        H.IJK_CODEC, H.API_URL, H.HOME_API, H.LIVE_URL, H.EPG_URL, H.LIVE_CHANNEL,
        H.DEFAULT_PARSE, H.REMOTE_TVBOX, "home_hot", "home_hot_day" -> String::class.java
        else -> if (name.startsWith("jsRuntime_")) String::class.java else null
    }

    // Hawk 会按头部指定的类反序列化。先核对业务类型，未知扩展仅验证封装，不加载其类。
    private fun validateHeader(name: String, header: String, plain: String) {
        val parts = header.split('#')
        require(parts.size == 3)
        val (keyClass, valueClass, kind) = parts
        val type = scalarType(name)
        JsonReader(StringReader(plain)).use { input ->
            val token = input.peek()
            when (kind) {
                "0V" -> require(keyClass.isNotBlank() && valueClass.isEmpty() && token != JsonToken.NULL)
                "1V", "3V" -> require(valueClass.isEmpty() && token == JsonToken.BEGIN_ARRAY &&
                    (keyClass.isNotEmpty() || plain == "[]"))
                "2V" -> require(token == JsonToken.BEGIN_OBJECT &&
                    (keyClass.isNotEmpty() && valueClass.isNotEmpty() || header == "##2V" && plain == "{}"))
                else -> error("Unsupported Hawk value")
            }
            when {
                type != null -> {
                    require(kind == "0V" && keyClass == type.name)
                    require(token == when (type) {
                        String::class.java -> JsonToken.STRING
                        Boolean::class.javaObjectType -> JsonToken.BOOLEAN
                        else -> JsonToken.NUMBER
                    })
                }
                name == H.SUBSCRIPTIONS -> require(kind == "1V" &&
                    (keyClass.isEmpty() || keyClass == Subscription::class.java.name))
                name == H.LIVE_HISTORY || name == H.HISTORY_SEARCH -> require(kind == "1V" &&
                    (keyClass.isEmpty() || keyClass == String::class.java.name))
                name == H.SOURCES_FOR_SEARCH -> require(kind == "2V" && (keyClass.isEmpty() ||
                    keyClass == String::class.java.name && valueClass in setOf("java.util.HashMap", "java.util.LinkedHashMap")))
            }
            input.skipValue()
            require(input.peek() == JsonToken.END_DOCUMENT)
        }
    }

    private fun isolatedReader(app: Context, values: Map<String, String>, key: String): DefaultHawkFacade {
        val prefs = app.getSharedPreferences("Hawk2", Context.MODE_PRIVATE)
        val context = object : ContextWrapper(app) {
            override fun getApplicationContext(): Context = this

            override fun getSharedPreferences(name: String, mode: Int): SharedPreferences {
                val candidate = when (name) {
                    "Hawk2" -> values
                    KEYS -> mapOf(KEY to key)
                    else -> error("Unknown settings file")
                }
                return object : SharedPreferences by prefs {
                    override fun contains(key: String) = key in candidate
                    override fun getString(key: String, defValue: String?) = candidate[key] ?: defValue
                    override fun edit(): SharedPreferences.Editor = error("Read-only settings")
                }
            }
        }
        val builder = AndroidSettingsEncryption.configure(HawkBuilder(context), context)
        return DefaultHawkFacade(builder.setLogInterceptor { })
    }

    private fun missing(app: Context, address: String): Boolean {
        return try {
            when {
                LocalSubscription.isCopy(address) -> LocalSubscription.load(app.filesDir, address)
                address.startsWith(LocalLivePlaylist.PREFIX) -> LocalLivePlaylist.load(app.filesDir, address)
                address.startsWith("clan://localhost/") || address.startsWith("content://") ||
                    address.startsWith("file:") || address.startsWith("/") -> return true
            }
            false
        } catch (_: Exception) {
            true
        }
    }
}
