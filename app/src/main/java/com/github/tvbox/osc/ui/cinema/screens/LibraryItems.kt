package com.github.tvbox.osc.ui.cinema.screens

import java.text.Collator
import java.text.Normalizer
import java.util.Locale

internal data class LibraryItem(
    val rowId: Int,
    val videoId: String,
    val storageKey: String,
    val title: String,
    val poster: String?,
    val source: String,
    val episode: String,
    val updatedAt: Long,
    val available: Boolean
) {
    val searchText = normalize("$title $source $episode")
}

private val whitespace = Regex("[\\s\\p{Z}]+")
private fun normalize(value: String) =
    Normalizer.normalize(value, Normalizer.Form.NFKC).lowercase(Locale.ROOT)

internal fun libraryResults(rows: List<LibraryItem>, query: String, byTitle: Boolean): List<LibraryItem> {
    val words = normalize(query).split(whitespace).filter(String::isNotEmpty).distinct()
    val matches = if (words.isEmpty()) rows else rows.filter { row -> words.all { it in row.searchText } }
    if (!byTitle) return matches
    val collator = Collator.getInstance().apply { strength = Collator.PRIMARY }
    return matches.sortedWith { a, b -> collator.compare(a.title, b.title) }
}

internal sealed interface LibraryRemoval {
    object All : LibraryRemoval
    data class Selected(val ids: List<Int>) : LibraryRemoval
}

internal data class LibrarySelection(val ids: Set<Int> = emptySet()) {
    fun toggle(id: Int) = LibrarySelection(if (id in ids) ids - id else ids + id)

    fun toggleAll(visible: List<LibraryItem>) = if (visible.all { it.rowId in ids }) {
        LibrarySelection()
    } else {
        LibrarySelection(visible.mapTo(linkedSetOf()) { it.rowId })
    }

    fun confirmedRows(visible: List<LibraryItem>) = visible.mapNotNull { it.rowId.takeIf(ids::contains) }
}
