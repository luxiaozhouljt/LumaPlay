package com.github.tvbox.osc.util.live

import org.junit.Assert.*
import org.junit.Test

class LivePlaylistTest {
    @Test fun badGroupsRowsAndEmptyStreamsCannotBreakHealthyChannelsOrTheirIndexes() {
        val groups = LivePlaylist.parse("""[null, {"group":"empty","channels":[]},
            {"group":"News_pin","channels":[null,{},{"name":"Missing","urls":[]},
              {"name":"A","urls":[false," ","https://example.org/main${'$'}HD","rtmp://example.org/backup"]}]},
            {"group":"Sports","channels":[{"name":"B","urls":["https://example.org/sports"]}]}]""").groups
        assertEquals(listOf(0, 1), groups.map { it.groupIndex })
        assertEquals("pin", groups.first().groupPassword)
        val item = groups.first().liveChannels.single()
        assertEquals(0, item.channelIndex)
        assertEquals("HD", item.sourceName)
        assertEquals("https://example.org/main", item.url)
        item.nextSource()
        assertEquals("rtmp://example.org/backup", item.url)
        assertEquals(2, groups.last().liveChannels.first().channelNum)
    }

    @Test fun textAndM3uRetainHeadersAndDistinctLines() {
        val txt = LivePlaylist.parse("A,https://example.org/a#https://example.org/b")
        assertEquals(2, txt.groups.single().liveChannels.single().sourceNum)
        val playlist = LivePlaylist.parse("\uFEFF#EXTM3U\n#EXTINF:-1,A\n#EXTVLCOPT:http-user-agent=Demo\nhttps://example.org/a")
        assertEquals("https://example.org/a|User-Agent=Demo", playlist.groups.single().liveChannels.single().url)
    }

    @Test fun malformedOrUnusableListsReturnNoPlayableRows() {
        for (text in listOf("", "<html>wrong</html>", "[bad", "[]",
                """[{"group":"Test","channels":[{"name":"A","urls":[null,"not a url","https://"]}]}]""")) {
            assertTrue(LivePlaylist.parse(text).groups.isEmpty())
        }
    }

    @Test fun singleSourceNeverChangesChannelOnFailure() {
        val cycle = LiveSourceCycle()
        assertEquals(-1, cycle.afterFailure(0, 1))
        assertEquals(-1, cycle.afterFailure(0, 0))
    }

    @Test fun retriesOnlyOtherLinesInTheSameChannelAndRestartsOnUserAction() {
        val cycle = LiveSourceCycle()
        assertEquals(0, cycle.afterFailure(2, 3))
        assertEquals(1, cycle.afterFailure(0, 3))
        assertEquals(-1, cycle.afterFailure(1, 3))
        assertEquals(-1, cycle.afterFailure(1, 3))
        cycle.reset()
        assertEquals(0, cycle.afterFailure(1, 2))
    }
}
