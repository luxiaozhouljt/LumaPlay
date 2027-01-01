package com.github.tvbox.osc.api

import com.github.tvbox.osc.bean.Source
import com.github.tvbox.osc.bean.Subscription
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import okhttp3.HttpUrl
import okhttp3.ResponseBody
import okio.buffer
import okio.source
import java.io.InputStream

/** 导入完成前只构造候选项，解析失败不会切换或修改当前订阅。 */
internal sealed class SubscriptionImport {
    object Single : SubscriptionImport()
    class Local(val json: String) : SubscriptionImport() {
        val url = LocalSubscription.address(json)
    }
    data class Routes(val items: List<Subscription>, val skipped: Int) : SubscriptionImport()
    data class Warehouses(val items: List<Source>) : SubscriptionImport()
    enum class Failure { TOO_LARGE, OTHER_FILES, NO_ROUTES, INVALID, FILE_IO, EMPTY }
    data class Rejected(val reason: Failure) : SubscriptionImport()

    companion object {
        // 粘贴视频直链时也要限制读取量，不能只依赖服务器声明的 Content-Length。
        const val MAX_BYTES = 8L * 1024 * 1024
        private const val KEY_SEPARATOR = ";pk;"
        private val credentials = Regex("://[^/]*@")

        fun canCopy(input: String): Boolean = !LocalSubscription.isCopy(input) &&
            !input.startsWith("clan://localhost/") && !input.startsWith("content://")

        fun displayAddress(input: String): String? = if (!canCopy(input)) null else
            input.substringBefore(KEY_SEPARATOR).substringBefore('?').substringBefore('#')
                .replaceFirst(credentials, "://")

        fun address(input: String): String? {
            val raw = input.trim()
            val scheme = raw.substringBefore("://", "").lowercase()
            if (scheme != "http" && scheme != "https" && scheme != "clan") return null
            val rest = raw.substringAfter("://").substringBefore(KEY_SEPARATOR)
            if (rest.isBlank() || rest.startsWith('/') || rest.contains('\\') ||
                rest.any { it.isISOControl() || (it.isWhitespace() && scheme != "clan") }
            ) return null
            val parsed = HttpUrl.parse("${if (scheme == "clan") "http" else scheme}://$rest") ?: return null
            if (scheme == "clan" && parsed.encodedPath() == "/") return null
            val canonical = parsed.newBuilder().fragment(null).build().toString()
            val key = if (raw.contains(KEY_SEPARATOR)) {
                KEY_SEPARATOR + raw.substringAfter(KEY_SEPARATOR).ifBlank { return null }
            } else ""
            return (if (scheme == "clan") "clan://" + canonical.removePrefix("http://") else canonical) + key
        }

        fun requestUrl(address: String): String {
            // ;pk; 后的内容仅用于本地解析，不能跟随请求发给服务端。
            val url = address.substringBefore(KEY_SEPARATOR)
            return if (url.startsWith("clan://")) ApiConfig.get().clanToAddress(url) else url
        }

        fun read(body: ResponseBody, address: String, existing: Set<String>): SubscriptionImport {
            if (body.contentLength() > MAX_BYTES || body.source().request(MAX_BYTES + 1)) {
                return Rejected(Failure.TOO_LARGE)
            }
            val key = address.substringAfter(KEY_SEPARATOR, "").ifEmpty { null }
            val decoded = ApiConfig.FindResult(body.string(), key)
            return parse(decoded.orEmpty(), existing)
        }

        fun readDocument(input: InputStream, existing: Set<String>): SubscriptionImport {
            val raw = input.source().buffer().use { source ->
                if (source.request(MAX_BYTES + 1)) return Rejected(Failure.TOO_LARGE)
                source.readUtf8().removePrefix("\uFEFF").trim()
            }
            val decoded = ApiConfig.FindResult(raw, null).orEmpty()
            return parse(decoded, existing, document = true)
        }

        private fun needsOtherFiles(value: JsonElement): Boolean = when {
            value.isJsonArray -> value.asJsonArray.any(::needsOtherFiles)
            value.isJsonObject -> value.asJsonObject.entrySet().any { needsOtherFiles(it.value) }
            value.isJsonPrimitive && value.asJsonPrimitive.isString -> {
                val text = value.asString.trim()
                text.startsWith("./") || text.startsWith("../") || text.startsWith("clan://localhost/") ||
                    text.startsWith("file://") || text.startsWith("content://") ||
                    text.startsWith("/storage/") || text.startsWith("/sdcard/")
            }
            else -> false
        }

        fun parse(json: String, existing: Set<String>, document: Boolean = false): SubscriptionImport {
            try {
                val root = JsonParser.parseString(json).asJsonObject
                if (document && needsOtherFiles(root)) {
                    return Rejected(Failure.OTHER_FILES)
                }
                val routes = root["urls"]?.takeIf { it.isJsonArray }
                val warehouses = root["storeHouse"]?.takeIf { it.isJsonArray }
                val entries = (routes ?: warehouses)?.asJsonArray
                if (entries == null) {
                    // 与首页使用同一校验，支持带注释的配置、单站点和纯直播。
                    ApiConfig.parseConfigJson(json)
                    return if (document) Local(json) else Single
                }
                val warehouse = routes == null
                val seen = existing.toMutableSet()
                val items = entries.mapNotNull { entry ->
                    if (!entry.isJsonObject) return@mapNotNull null
                    val obj = entry.asJsonObject
                    val name = obj.text(if (warehouse) "sourceName" else "name")
                    if (name.isBlank()) return@mapNotNull null
                    val url = address(obj.text(if (warehouse) "sourceUrl" else "url")) ?: return@mapNotNull null
                    if (!seen.add(url)) return@mapNotNull null
                    Subscription(name, url)
                }
                if (items.isEmpty()) return Rejected(Failure.NO_ROUTES)
                return if (warehouse) Warehouses(items.map { Source(it.name, it.url) })
                else Routes(items, entries.size() - items.size)
            } catch (_: Exception) {
                return Rejected(Failure.INVALID)
            }
        }

        private fun JsonObject.text(field: String): String {
            val value = get(field) ?: return ""
            return if (value.isJsonPrimitive && value.asJsonPrimitive.isString) value.asString.trim() else ""
        }
    }
}
