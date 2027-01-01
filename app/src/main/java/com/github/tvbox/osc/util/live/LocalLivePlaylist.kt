package com.github.tvbox.osc.util.live

import okio.ByteString.Companion.encodeUtf8
import okio.buffer
import okio.source
import java.io.File
import java.io.InputStream

internal object LocalLivePlaylist {
    const val PREFIX = "live-file://"
    private const val MAX_BYTES = 8L * 1024 * 1024

    class TooLarge : IllegalArgumentException()

    fun read(source: okio.BufferedSource): String = source.use {
        if (it.request(MAX_BYTES + 1)) throw TooLarge()
        it.readUtf8().trim().removePrefix("\uFEFF").trim()
    }

    fun save(filesDir: File, input: InputStream): String = importFile(filesDir, input).first

    fun importFile(filesDir: File, input: InputStream): Pair<String, LivePlaylist> {
        val text = read(input.source().buffer())
        val playlist = LivePlaylist.parse(text)
        require(playlist.groups.isNotEmpty())
        val id = text.encodeUtf8().sha256().hex()
        val directory = File(filesDir, "live")
        check(directory.isDirectory || directory.mkdirs())
        val temp = File.createTempFile("import-", ".tmp", directory)
        try {
            temp.writeText(text)
            check(temp.renameTo(File(directory, id)))
        } finally {
            temp.delete()
        }
        return (PREFIX + id) to playlist
    }

    @JvmStatic fun load(filesDir: File, url: String): String {
        val id = url.removePrefix(PREFIX)
        require(url.startsWith(PREFIX) && id.matches(Regex("[a-f0-9]{64}")))
        val file = File(File(filesDir, "live"), id)
        require(file.length() in 1..MAX_BYTES)
        return file.readText().also { require(it.encodeUtf8().sha256().hex() == id) }
    }
}
