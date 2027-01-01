package com.github.tvbox.osc.ui.cinema.screens

import com.github.tvbox.osc.bean.Movie
import org.junit.Assert.assertEquals
import org.junit.Test

class SearchStateTest {
    @Test fun distinguishesNoSourcesEmptyResultsAndFailures() {
        assertEquals(SearchStatus.NO_SOURCES, SearchStatus.finished(0, 0))
        assertEquals(SearchStatus.COMPLETE, SearchStatus.finished(2, 0))
        assertEquals(SearchStatus.PARTIAL, SearchStatus.finished(2, 1))
        assertEquals(SearchStatus.FAILED, SearchStatus.finished(2, 2))
    }

    @Test fun editingImmediatelyDropsPreviousResultsAndSiteFilter() {
        val running = SearchCinemaUiState("Orbit", SearchStatus.SEARCHING,
            listOf("Orbit"), listOf(SearchHitItem(Movie.Video(), "North")), "north")
        assertEquals(SearchCinemaUiState(query = "Forest", history = running.history), running.edited("Forest"))
        assertEquals(running.copy(query = " Orbit "), running.edited(" Orbit "))
        assertEquals(SearchCinemaUiState(history = running.history), running.edited(""))
    }

    @Test fun retryKeepsTheQueryButStartsWithNoPreviousHits() {
        val partial = SearchCinemaUiState("Orbit", SearchStatus.PARTIAL, listOf("Orbit"),
            listOf(SearchHitItem(Movie.Video(), "South")), "south")
        assertEquals(SearchCinemaUiState("Orbit", SearchStatus.SEARCHING, listOf("Orbit")),
            partial.started("Orbit"))
    }
}
