package com.github.tvbox.osc.util.live

import com.github.tvbox.osc.bean.LiveChannelGroup
import com.github.tvbox.osc.bean.LiveChannelItem
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonParseException
import com.google.gson.JsonParser

/** 先构建完整列表，再交给 UI。无效组和频道不占用列表下标。 */
internal class LivePlaylist(val groups: List<LiveChannelGroup>, val epg: String = "") {
    companion object {
        fun parse(text: String): LivePlaylist {
            val value = text.trim().removePrefix("\uFEFF").trim()
            if (value.isEmpty() || '\u0000' in value || '\uFFFD' in value) return LivePlaylist(emptyList())
            if (value.startsWith("[")) {
                val array = try {
                    JsonParser.parseString(value).takeIf { it.isJsonArray }?.asJsonArray
                } catch (_: JsonParseException) {
                    null
                }
                return LivePlaylist(array?.let { groups(it) }.orEmpty())
            }
            val rows = linkedMapOf<String, LinkedHashMap<String, ArrayList<String>>>()
            TxtSubscribe.parse(rows, value)
            return LivePlaylist(groups(TxtSubscribe.live2JsonArray(rows)), TxtSubscribe.extractEpgUrl(value))
        }

        private fun JsonElement?.text() =
            if (this != null && isJsonPrimitive && asJsonPrimitive.isString) asString.trim() else ""

        @JvmStatic fun groups(input: JsonArray): List<LiveChannelGroup> {
            val groups = ArrayList<LiveChannelGroup>()
            var number = 0
            for (entry in input) {
                if (!entry.isJsonObject) continue
                val obj = entry.asJsonObject
                val name = obj["group"].text()
                if (name.isEmpty() || obj["channels"]?.isJsonArray != true) continue
                val channels = ArrayList<LiveChannelItem>()
                for (row in obj.getAsJsonArray("channels")) {
                    if (!row.isJsonObject) continue
                    val channel = row.asJsonObject
                    val title = channel["name"].text()
                    if (title.isEmpty() || channel["urls"]?.isJsonArray != true) continue
                    val urls = ArrayList<String>()
                    val labels = ArrayList<String>()
                    for (item in channel.getAsJsonArray("urls")) {
                        val line = item.text()
                        val address = line.substringBefore('$').trim()
                        val media = address.substringBefore('|').trim()
                        if (!TxtSubscribe.isSupportedStreamUrl(media)
                            || media.substringAfter("://", "").substringBefore('/').isBlank()
                            || address.any { it == '\n' || it == '\r' || it == '\u0000' }) continue
                        urls.add(address)
                        labels.add(line.substringAfter('$', "").trim().ifEmpty { "源" + urls.size })
                    }
                    if (urls.isEmpty()) continue
                    channels.add(LiveChannelItem().apply {
                        channelName = title
                        channelNum = ++number
                        channelIndex = channels.size
                        setChannelUrls(urls)
                        setChannelSourceNames(labels)
                    })
                }
                if (channels.isEmpty()) continue
                groups.add(LiveChannelGroup().apply {
                    groupName = name.substringBefore('_').ifBlank { "未分组" }
                    groupPassword = name.substringAfter('_', "")
                    groupIndex = groups.size
                    liveChannels = channels
                })
            }
            return groups
        }
    }
}

/** 每条线路只自动尝试一次。手动重试、换台或持续稳定播放之后重新计数。 */
internal class LiveSourceCycle {
    private var failures = 0

    fun reset() { failures = 0 }

    fun afterFailure(current: Int, count: Int): Int {
        if (current !in 0 until count || ++failures >= count) return -1
        return (current + 1) % count
    }
}
