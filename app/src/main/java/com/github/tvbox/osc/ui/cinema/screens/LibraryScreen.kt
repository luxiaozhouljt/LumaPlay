package com.github.tvbox.osc.ui.cinema.screens

import android.text.format.DateUtils
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.tvbox.osc.R
import com.github.tvbox.osc.ui.cinema.components.*
import com.github.tvbox.osc.ui.cinema.theme.CinemaTokens as T

@Composable
internal fun LibraryScreen(
    history: Boolean,
    rows: List<LibraryItem>?,
    failed: Boolean,
    deleting: Boolean,
    unreadableHistory: Boolean,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onOpen: (LibraryItem) -> Unit,
    onDelete: (LibraryRemoval, () -> Unit) -> Unit
) {
    var query by rememberSaveable { mutableStateOf("") }
    var byTitle by rememberSaveable { mutableStateOf(false) }
    // Returning to a changed library invalidates any earlier selection and confirmation.
    var selection by remember(rows) { mutableStateOf<LibrarySelection?>(null) }
    var removal by remember(rows, unreadableHistory) { mutableStateOf<LibraryRemoval?>(null) }
    val focus = LocalFocusManager.current
    val listState = rememberLazyListState()
    val visible = remember(rows, query, byTitle) { libraryResults(rows.orEmpty(), query, byTitle) }
    val chosen = remember(visible, selection) { selection?.confirmedRows(visible).orEmpty() }
    val editing = selection != null
    fun goBack() {
        when {
            deleting -> return
            editing -> selection = null
            query.isNotEmpty() -> {
                query = ""
                focus.clearFocus()
            }
            else -> onBack()
        }
    }
    BackHandler(enabled = deleting || editing || query.isNotEmpty()) { goBack() }
    LaunchedEffect(query, byTitle) { listState.scrollToItem(0) }
    LaunchedEffect(rows) { if (rows?.isEmpty() == true) query = "" }

    val large = LocalDensity.current.fontScale > 1.3f
    val searchLabel = stringResource(R.string.library_search)
    val progress = stringResource(if (deleting) R.string.lib39_updating else R.string.lib39_loading)
    Column(Modifier.fillMaxSize().background(T.Bg).statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CinemaCircleIconButton(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.search_back),
                ::goBack, modifier = Modifier.semantics { role = Role.Button },
                size = 48.dp, containerColor = T.SurfaceElevated)
            Text(stringResource(if (history) R.string.library_history else R.string.library_favorites),
                Modifier.weight(1f).semantics { heading() }, color = T.TextPrimary,
                fontSize = if (large) 17.sp else 22.sp, fontWeight = FontWeight.Bold)
            if (!rows.isNullOrEmpty()) {
                TextButton(enabled = !deleting && (editing || visible.isNotEmpty()),
                    contentPadding = PaddingValues(horizontal = 4.dp), onClick = {
                        focus.clearFocus()
                        selection = if (editing) null else LibrarySelection()
                    }) {
                    Text(stringResource(if (editing) R.string.library_cancel else R.string.library_manage),
                        color = if (visible.isEmpty()) T.TextMuted else T.Accent)
                }
            }
        }
        if (deleting) LinearProgressIndicator(Modifier.fillMaxWidth().semantics {
            liveRegion = LiveRegionMode.Polite
            contentDescription = progress
        }, color = T.Accent)
        if (rows == null && !failed) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(Modifier.semantics { contentDescription = progress }, color = T.Accent)
            }
            return@Column
        }
        if (!rows.isNullOrEmpty()) {
            if (editing) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(pluralStringResource(R.plurals.library_selected, chosen.size, chosen.size),
                        Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite }, color = T.TextPrimary, fontWeight = FontWeight.Bold)
                    TextButton(enabled = !deleting, onClick = { selection = selection?.toggleAll(visible) }) {
                        Text(stringResource(if (chosen.size == visible.size) R.string.library_select_none
                            else R.string.library_select_all), color = T.Accent)
                    }
                }
            } else {
                TextField(
                    value = query, onValueChange = { query = it },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).semantics {
                        if (query.isNotEmpty()) contentDescription = searchLabel
                    },
                    shape = RoundedCornerShape(18.dp), singleLine = true,
                    leadingIcon = { Icon(Icons.Rounded.Search, null, tint = T.TextSecondary) },
                    placeholder = { Text(searchLabel, color = T.TextSecondary, fontSize = 15.sp) },
                    trailingIcon = if (query.isEmpty()) null else { {
                        IconButton(onClick = { query = "" }) {
                            Icon(Icons.Rounded.Close, stringResource(R.string.library_clear_search), tint = T.TextPrimary)
                        }
                    } },
                    colors = TextFieldDefaults.colors(
                        focusedTextColor = T.TextPrimary, unfocusedTextColor = T.TextPrimary,
                        focusedContainerColor = T.SurfaceElevated, unfocusedContainerColor = T.Surface,
                        focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
                        cursorColor = T.Accent
                    ),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() })
                )
                Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 10.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(if (query.isBlank()) pluralStringResource(R.plurals.library_count, rows.size, rows.size)
                        else stringResource(R.string.library_results, visible.size, rows.size),
                        Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite }, color = T.TextSecondary, fontSize = 13.sp)
                    for (titleOrder in listOf(false, true)) {
                        val active = byTitle == titleOrder
                        TextButton(modifier = Modifier.semantics { selected = active },
                            contentPadding = PaddingValues(horizontal = 6.dp), onClick = {
                            byTitle = titleOrder
                            focus.clearFocus()
                        }) {
                            Text(stringResource(if (titleOrder) R.string.library_title else R.string.library_recent),
                                color = if (active) T.Accent else T.TextSecondary)
                        }
                    }
                }
            }
        }
        LazyColumn(state = listState, modifier = Modifier.fillMaxWidth().weight(1f),
            contentPadding = PaddingValues(bottom = 16.dp)) {
            if (visible.isEmpty()) item {
                when {
                    failed -> CinemaEmptyState(CinemaIcons.ErrorOutline, stringResource(R.string.library_load_error),
                        actionLabel = stringResource(R.string.library_retry), onAction = onRetry)
                    !rows.isNullOrEmpty() -> CinemaEmptyState(CinemaIcons.SearchOff, stringResource(R.string.library_no_match),
                        stringResource(R.string.library_no_match_info), stringResource(R.string.library_clear_search),
                        onAction = { query = "" })
                    unreadableHistory -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CinemaEmptyState(CinemaIcons.ErrorOutline, stringResource(R.string.library_unreadable),
                            stringResource(R.string.library_unreadable_hint))
                        Button(enabled = !deleting, onClick = onRetry) {
                            Text(stringResource(R.string.library_retry))
                        }
                        TextButton(enabled = !deleting, onClick = { removal = LibraryRemoval.All }) {
                            Text(stringResource(R.string.library_clear), color = T.Danger)
                        }
                    }
                    history -> CinemaEmptyState(CinemaIcons.History, stringResource(R.string.library_empty_history),
                        stringResource(R.string.library_empty_history_info))
                    else -> CinemaEmptyState(CinemaIcons.BookmarkBorder, stringResource(R.string.library_empty_favorites),
                        stringResource(R.string.library_empty_favorites_info))
                }
            }
            items(visible, key = { it.rowId }) { row ->
                LibraryRow(row, editing, selection?.ids?.contains(row.rowId) == true,
                    enabled = !deleting,
                    onClick = {
                        focus.clearFocus()
                        if (editing) selection = selection?.toggle(row.rowId) else onOpen(row)
                    },
                    onLongClick = {
                        focus.clearFocus()
                        selection = (selection ?: LibrarySelection()).toggle(row.rowId)
                    })
            }
        }
        if (editing) {
            Row(Modifier.fillMaxWidth().background(T.Surface).padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically) {
                if (query.isBlank() && chosen.isEmpty()) {
                    TextButton(enabled = !deleting, onClick = { removal = LibraryRemoval.All }) {
                        Text(stringResource(R.string.library_clear), color = T.TextSecondary)
                    }
                }
                Spacer(Modifier.weight(1f))
                if (!large || query.isNotBlank() || chosen.isNotEmpty()) Button(
                    enabled = chosen.isNotEmpty() && !deleting,
                    onClick = { removal = LibraryRemoval.Selected(chosen) },
                    colors = ButtonDefaults.buttonColors(containerColor = T.Danger, contentColor = T.Bg)) {
                    Text(stringResource(if (history) R.string.library_delete else R.string.library_unfavorite),
                        fontWeight = FontWeight.Bold)
                }
            }
        }
    }

    removal?.let { action ->
        val caption = when (action) {
            is LibraryRemoval.All -> stringResource(if (history) R.string.library_clear_history else R.string.library_clear_favorites)
            is LibraryRemoval.Selected -> pluralStringResource(if (history) R.plurals.library_delete_history
                else R.plurals.library_delete_favorites, action.ids.size, action.ids.size)
        }
        AlertDialog(
            onDismissRequest = { removal = null },
            containerColor = T.Surface, titleContentColor = T.TextPrimary, textContentColor = T.TextSecondary,
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(caption, Modifier.semantics { heading() }, color = T.TextPrimary,
                        fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    Text(stringResource(if (history) R.string.library_delete_history_note
                        else R.string.library_delete_favorites_note))
                }
            },
            dismissButton = {
                TextButton(onClick = { removal = null }) {
                    Text(stringResource(R.string.library_cancel), color = T.TextSecondary)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    removal = null
                    onDelete(action) { selection = null }
                }) {
                    Text(stringResource(if (history) R.string.library_confirm_delete else R.string.library_confirm_remove),
                        color = T.Danger)
                }
            }
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LibraryRow(row: LibraryItem, editing: Boolean, checked: Boolean, enabled: Boolean,
                       onClick: () -> Unit, onLongClick: () -> Unit) {
    val large = LocalDensity.current.fontScale > 1.3f
    val open = stringResource(if (row.available) R.string.lib39_opening else R.string.lib39_source_options)
    val select = stringResource(R.string.lib39_select)
    val context = LocalContext.current
    val date = remember(row.updatedAt, context) {
        if (row.updatedAt <= 0) "" else DateUtils.formatDateTime(context, row.updatedAt,
            DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH or DateUtils.FORMAT_SHOW_TIME)
    }
    Row(Modifier.fillMaxWidth()
        .background(if (checked) T.GoldSoft else Color.Transparent)
        .then(if (editing) Modifier.toggleable(checked, enabled, Role.Checkbox) { onClick() }
            else Modifier.combinedClickable(enabled = enabled, role = Role.Button, onClickLabel = open,
                onLongClickLabel = select, onClick = onClick, onLongClick = onLongClick))
        .padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        val poster = (if (large) Modifier.size(44.dp, 62.dp) else Modifier.size(62.dp, 88.dp))
            .clip(RoundedCornerShape(10.dp))
        if (row.poster.isNullOrBlank()) {
            val tint = when (Math.floorMod(row.title.hashCode(), 3)) {
                0 -> T.IconIndigo
                1 -> T.IconTeal
                else -> T.IconOrange
            }
            Box(poster.background(Brush.linearGradient(listOf(tint.copy(alpha = .4f), T.SurfaceElevated))),
                contentAlignment = Alignment.Center) {
                Icon(CinemaIcons.Movie, null, tint = Color.White.copy(alpha = .75f))
            }
        } else {
            CinemaPosterImage(row.poster, null, poster, targetWidth = 200, targetHeight = 280)
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(row.title.ifBlank { stringResource(R.string.library_unknown) },
                color = T.TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold,
                maxLines = if (large) 4 else 2, overflow = TextOverflow.Ellipsis)
            val source = row.source.ifBlank { stringResource(R.string.library_unknown_source) }
            Text(listOf(source, row.episode).filter { it.isNotBlank() }.joinToString(" · "),
                color = if (row.available) T.Accent else T.TextSecondary,
                fontSize = 13.sp, maxLines = if (large) 4 else 2, overflow = TextOverflow.Ellipsis)
            if (date.isNotEmpty()) Text(date, color = T.TextSecondary, fontSize = 12.sp)
        }
        Spacer(Modifier.width(8.dp))
        if (editing) {
            Checkbox(checked, onCheckedChange = null, colors = CheckboxDefaults.colors(
                checkedColor = T.Accent, checkmarkColor = T.Bg, uncheckedColor = T.TextSecondary))
        } else {
            Icon(if (row.available) Icons.AutoMirrored.Rounded.KeyboardArrowRight else CinemaIcons.InfoOutline,
                if (row.available) null else stringResource(R.string.library_missing), tint = T.TextSecondary,
                modifier = Modifier.size(20.dp))
        }
    }
}
