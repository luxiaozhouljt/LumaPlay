package com.github.tvbox.osc.api

import okio.ByteString.Companion.encodeUtf8
import java.io.File
import java.io.IOException

/** 仅在应用内部保存验证过的配置文件。原文档的 URI 和路径不进入订阅列表。 */
internal object LocalSubscription {
    private const val PREFIX = "local://"
    private val id = Regex("[0-9a-f]{64}")

    @JvmStatic fun isCopy(url: String): Boolean = url.startsWith(PREFIX)

    fun address(json: String): String = PREFIX + json.encodeUtf8().sha256().hex()

    private fun file(files: File, url: String): File {
        val key = url.removePrefix(PREFIX)
        if (!isCopy(url) || !id.matches(key)) throw IOException("本地配置标识无效")
        return File(File(files, "subscriptions"), "$key.json")
    }

    fun save(files: File, config: SubscriptionImport.Local) {
        val dest = file(files, config.url)
        val dir = requireNotNull(dest.parentFile)
        if (!dir.isDirectory && !dir.mkdirs()) throw IOException("无法创建订阅目录")
        val temp = File.createTempFile("import-", ".tmp", dir)
        try {
            temp.writeText(config.json)
            if (!temp.renameTo(dest)) throw IOException("无法保存本地配置")
        } finally {
            temp.delete()
        }
    }

    @JvmStatic @Throws(IOException::class)
    fun load(files: File, url: String): String {
        val src = file(files, url)
        if (src.length() !in 1L..SubscriptionImport.MAX_BYTES) throw IOException("本地配置不可用")
        val json = src.readText()
        if (address(json) != url) throw IOException("本地配置已损坏")
        return json
    }

    fun delete(files: File, url: String) {
        if (isCopy(url) && id.matches(url.removePrefix(PREFIX))) file(files, url).delete()
    }
}
