package com.github.tvbox.osc.ui.cinema.screens

import com.github.tvbox.osc.bean.MovieSort.SortData
import com.github.tvbox.osc.bean.SourceBean
import com.github.tvbox.osc.util.DefaultConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeSubscriptionTest {
    @Test fun liveOnlyHasNoOnDemandSiteOrFeaturedTab() {
        // ApiConfig returns an empty SourceBean when the playlist has no on-demand sites.
        for (source in listOf(null, SourceBean(), SourceBean().apply { key = " " })) {
            assertFalse(DefaultConfig.hasVodSource(source))
            assertTrue(DefaultConfig.adjustSort(source, listOf(SortData("1", "Old")), true).isEmpty())
        }
    }

    @Test fun onlyASuccessfullyLoadedSubscriptionWithoutASiteShowsTheLivePrompt() {
        val ready = HomeCinemaUiState(hasSubscription = true, isBootLoading = false)
        assertTrue(ready.liveOnly)
        assertFalse(ready.copy(hasSubscription = false).liveOnly)
        assertFalse(ready.copy(isBootLoading = true).liveOnly)
        assertFalse(ready.copy(bootError = "offline").liveOnly)
        assertFalse(ready.copy(activeSiteKey = "video").liveOnly)
    }

    @Test fun onDemandCategoriesUseTheLoadedSiteAndRespectFeaturedPreference() {
        val source = SourceBean().apply { key = "video" }
        val categories = listOf(SortData("1", "First"), SortData("2", "Second"))
        assertTrue(DefaultConfig.hasVodSource(source))
        assertEquals(listOf("my0", "1", "2"), DefaultConfig.adjustSort(source, categories, true).map { it.id })
        source.categories = arrayListOf("Second", "First")
        assertEquals(listOf("2", "1"), DefaultConfig.adjustSort(source, categories, false).map { it.id })
    }
}
