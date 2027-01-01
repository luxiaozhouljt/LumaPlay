package com.github.tvbox.osc.util.live

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream

class LocalLivePlaylistTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun importsKnownFormatsWithoutDependingOnTheOriginalDocument() {
        for (content in listOf("新闻,https://example.org/stream",
            "#EXTM3U\n#EXTINF:-1,新闻\nhttps://example.org/stream",
            """[{"group":"新闻","channels":[{"name":"示例","urls":["https://example.org/a"]}]}]""")) {
            val address = LocalLivePlaylist.save(temp.root, content.byteInputStream())
            assertEquals(content, LocalLivePlaylist.load(temp.root, address))
        }
    }

    @Test fun invalidFilesLeaveThePreviousPlaylistAvailable() {
        val valid = "新闻,https://example.org/stream"
        val address = LocalLivePlaylist.save(temp.root, valid.byteInputStream())
        for (bad in listOf("", "[]", "<html>error</html>", """[{"group":"no channels"}]""")) {
            assertThrows(Exception::class.java) { LocalLivePlaylist.save(temp.root, bad.byteInputStream()) }
        }
        assertThrows(Exception::class.java) {
            LocalLivePlaylist.save(temp.root, ByteArrayInputStream(ByteArray(8388609)))
        }
        assertThrows(Exception::class.java) { LocalLivePlaylist.load(temp.root, "live-file://../sqlite") }
        assertEquals(valid, LocalLivePlaylist.load(temp.root, address))
    }
}
