package com.github.tvbox.osc.ui.cinema.screens

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryItemsTest {
    private fun row(id: Int, title: String, site: String, episode: String = "") =
        LibraryItem(id, "same-id", "private:$site", title, null, site, episode, 0L, true)

    private val items = listOf(
        row(8, "Orbit", "South", "第２集"),
        row(6, "Orbit", "North", "第1集"),
        row(3, "Forest", "North")
    )

    @Test fun matchesTokensAcrossTitleSourceAndEpisode() {
        assertEquals(listOf(8), libraryResults(items, "  ＯＲＢ  south　２集 ", false).map { it.rowId })
        assertEquals(listOf(6), libraryResults(items, "north 第1集", false).map { it.rowId })
        assertTrue(libraryResults(items, "private", false).isEmpty())
        assertTrue(libraryResults(items, "same-id", false).isEmpty())
    }

    @Test fun titleSortIsStableAndRecentOrderCanBeRestored() {
        assertEquals(listOf(3, 8, 6), libraryResults(items, "", true).map { it.rowId })
        assertEquals(items, libraryResults(items, "　", false))
    }

    @Test fun selectAllOnlyIncludesCurrentResults() {
        val visible = libraryResults(items, "north", false)
        val selection = LibrarySelection().toggleAll(visible)
        assertEquals(setOf(6, 3), selection.ids)
        assertTrue(selection.toggleAll(visible).ids.isEmpty())
        assertEquals(listOf(6), selection.toggle(3).confirmedRows(visible))
    }

    @Test fun staleOrHiddenSelectionCannotDeleteDifferentRows() {
        val chosen = LibrarySelection().toggle(8).toggle(6)
        assertEquals(listOf(6), chosen.confirmedRows(items.drop(1)))
        assertTrue(chosen.confirmedRows(libraryResults(items, "forest", false)).isEmpty())
        assertTrue(chosen.confirmedRows(emptyList()).isEmpty())
    }
}
