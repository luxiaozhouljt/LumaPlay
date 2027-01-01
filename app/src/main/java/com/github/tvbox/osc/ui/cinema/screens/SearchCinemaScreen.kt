package com.github.tvbox.osc.ui.cinema.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.tvbox.osc.R
import com.github.tvbox.osc.bean.Movie
import com.github.tvbox.osc.ui.cinema.components.CinemaCircleIconButton
import com.github.tvbox.osc.ui.cinema.components.CinemaEmptyState
import com.github.tvbox.osc.ui.cinema.components.CinemaIcons
import com.github.tvbox.osc.ui.cinema.components.CinemaPillChip
import com.github.tvbox.osc.ui.cinema.components.CinemaPosterImage
import com.github.tvbox.osc.ui.cinema.components.CinemaSpecBadge
import com.github.tvbox.osc.ui.cinema.theme.CinemaTokens

data class SearchHitItem(
    val video: Movie.Video,
    val siteName: String
)

data class SearchGroupItem(
    val title: String,
    val primary: SearchHitItem,
    val hits: List<SearchHitItem>
)

enum class SearchStatus {
    IDLE, SEARCHING, NO_SOURCES, COMPLETE, PARTIAL, FAILED;

    companion object {
        fun finished(total: Int, failed: Int) = when {
            total == 0 -> NO_SOURCES
            failed == 0 -> COMPLETE
            failed == total -> FAILED
            else -> PARTIAL
        }
    }
}

data class SearchCinemaUiState(
    val query: String = "",
    val status: SearchStatus = SearchStatus.IDLE,
    val history: List<String> = emptyList(),
    val allHits: List<SearchHitItem> = emptyList(),
    val selectedSiteKey: String = ""
) {
    fun edited(text: String) = if (status != SearchStatus.IDLE && text.trim() != query.trim()) {
        SearchCinemaUiState(query = text, history = history)
    } else copy(query = text)

    fun started(title: String) = SearchCinemaUiState(title, SearchStatus.SEARCHING, history)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SearchCinemaScreen(
    state: SearchCinemaUiState,
    onBack: () -> Unit,
    onQueryChange: (String) -> Unit,
    onSubmitSearch: (String) -> Unit,
    onClearQuery: () -> Unit,
    onClearHistory: () -> Unit,
    onOpenSourceFilter: () -> Unit,
    onSelectSiteFilter: (String) -> Unit,
    onOpenHit: (Movie.Video) -> Unit
) {
    val searchLabel = stringResource(R.string.search_placeholder)
    val filterLabel = stringResource(R.string.lib39_search_filter)
    val repeatLabel = stringResource(R.string.lib39_find_recent)
    val clearHistoryLabel = stringResource(R.string.lib39_clear_history)
    val siteTabs = remember(state.allHits) {
        val map = LinkedHashMap<String, Pair<String, Int>>()
        state.allHits.forEach { hit ->
            val key = hit.video.sourceKey ?: ""
            val prev = map[key]
            map[key] = (hit.siteName.ifBlank { key }) to ((prev?.second ?: 0) + 1)
        }
        map.entries.map { Triple(it.key, it.value.first, it.value.second) }
    }

    val filteredHits = remember(state.allHits, state.selectedSiteKey) {
        if (state.selectedSiteKey.isEmpty()) state.allHits
        else state.allHits.filter { (it.video.sourceKey ?: "") == state.selectedSiteKey }
    }

    // 全部站点视图按片名自动聚合多源；单站点视图直接展示对应条目
    val groupedResults = remember(filteredHits, state.selectedSiteKey) {
        if (state.selectedSiteKey.isNotEmpty()) {
            filteredHits.map { SearchGroupItem(it.video.name.orEmpty(), it, listOf(it)) }
        } else {
            val map = LinkedHashMap<String, MutableList<SearchHitItem>>()
            filteredHits.forEach { hit ->
                val norm = hit.video.name.orEmpty().trim().lowercase()
                map.getOrPut(norm) { ArrayList() }.add(hit)
            }
            map.values.map { list ->
                SearchGroupItem(
                    title = list.first().video.name.orEmpty(),
                    primary = list.first(),
                    hits = list
                )
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(CinemaTokens.Bg)
            .statusBarsPadding()
    ) {
        // 顶部沉浸搜索栏（STRICHKA 风格深灰搜索囊）
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            CinemaCircleIconButton(
                icon = Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = stringResource(R.string.search_back),
                onClick = onBack,
                modifier = Modifier.semantics { role = Role.Button },
                size = 48.dp,
                iconSize = 18.dp,
                containerColor = CinemaTokens.SurfaceElevated
            )

            Row(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(CinemaTokens.PillRadius))
                    .background(CinemaTokens.Surface)
                    .border(1.dp, CinemaTokens.CardBorder, RoundedCornerShape(CinemaTokens.PillRadius))
                    .padding(end = if (state.query.isEmpty()) 14.dp else 0.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = { onSubmitSearch(state.query) }) {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = stringResource(R.string.search_submit),
                        tint = if (state.query.isBlank()) CinemaTokens.TextSecondary else CinemaTokens.Accent,
                        modifier = Modifier.size(20.dp)
                    )
                }
                BasicTextField(
                    value = state.query,
                    onValueChange = onQueryChange,
                    singleLine = true,
                    textStyle = TextStyle(
                        color = CinemaTokens.TextPrimary,
                        fontSize = 14.sp
                    ),
                    cursorBrush = SolidColor(CinemaTokens.Accent),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { onSubmitSearch(state.query) }),
                    decorationBox = { inner ->
                        Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
                            if (state.query.isEmpty()) {
                                Text(
                                    text = searchLabel,
                                    color = CinemaTokens.TextSecondary,
                                    fontSize = 13.sp
                                )
                            }
                            inner()
                        }
                    },
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).semantics {
                        if (state.query.isNotEmpty()) contentDescription = searchLabel
                    }
                )
                if (state.query.isNotEmpty()) {
                    IconButton(onClick = onClearQuery) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.lib39_clear_query),
                            tint = CinemaTokens.TextSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            CinemaCircleIconButton(
                icon = CinemaIcons.Tune,
                contentDescription = stringResource(R.string.search_sources),
                onClick = onOpenSourceFilter,
                modifier = Modifier.semantics { role = Role.Button },
                size = 48.dp,
                iconSize = 18.dp,
                containerColor = CinemaTokens.SurfaceElevated
            )
        }

        if (state.status == SearchStatus.SEARCHING) {
            LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth().height(2.dp),
                color = CinemaTokens.Accent,
                trackColor = CinemaTokens.Surface
            )
        }

        if (state.status == SearchStatus.IDLE) {
            val hotWords = stringArrayResource(R.array.search_suggestions)
            // 搜索发现页：最近搜索胶囊 + STRICHKA 风格序号热搜榜
            LazyColumn(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(22.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                if (state.history.isNotEmpty()) {
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = stringResource(R.string.search_recent),
                                    modifier = Modifier.weight(1f).semantics { heading() },
                                    color = CinemaTokens.TextPrimary,
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = stringResource(R.string.search_clear),
                                    color = CinemaTokens.TextSecondary,
                                    fontSize = 12.sp,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable(role = Role.Button, onClickLabel = clearHistoryLabel, onClick = onClearHistory)
                                        .semantics { contentDescription = clearHistoryLabel }
                                        .heightIn(min = 48.dp)
                                        .padding(horizontal = 12.dp, vertical = 12.dp)
                                )
                            }
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                state.history.forEach { word ->
                                    CinemaPillChip(
                                        label = word,
                                        selected = false,
                                        leadingIcon = Icons.Rounded.Search,
                                        modifier = Modifier.heightIn(min = 48.dp).semantics {
                                            role = Role.Button
                                            onClick(label = repeatLabel, action = null)
                                        },
                                        onClick = { onSubmitSearch(word) }
                                    )
                                }
                            }
                        }
                    }
                }

                item {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = stringResource(R.string.search_explore),
                            modifier = Modifier.semantics { heading() },
                            color = CinemaTokens.TextPrimary,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = CinemaTokens.Surface,
                            border = BorderStroke(1.dp, CinemaTokens.CardBorder)
                        ) {
                            Column {
                                hotWords.forEachIndexed { index, word ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable(role = Role.Button) { onSubmitSearch(word) }
                                            .heightIn(min = 48.dp)
                                            .padding(horizontal = 16.dp, vertical = 14.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "${index + 1}",
                                            color = if (index < 3) CinemaTokens.Accent else CinemaTokens.TextMuted,
                                            fontSize = 15.sp,
                                            fontWeight = FontWeight.Black,
                                            modifier = Modifier.width(26.dp)
                                        )
                                        Text(
                                            text = word,
                                            color = CinemaTokens.TextPrimary,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.Medium,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                            contentDescription = null,
                                            tint = CinemaTokens.TextMuted,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                    if (index < hotWords.lastIndex) {
                                        HorizontalDivider(
                                            modifier = Modifier.padding(start = 42.dp, end = 16.dp),
                                            thickness = 0.5.dp,
                                            color = CinemaTokens.Divider
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        } else {
            // 站点过滤胶囊条（选中态 #F1F667 实底黑字）
            if (siteTabs.isNotEmpty()) {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    item {
                        CinemaPillChip(
                            label = stringResource(R.string.search_all, state.allHits.size),
                            modifier = Modifier.heightIn(min = 48.dp).semantics {
                                role = Role.Tab
                                selected = state.selectedSiteKey.isEmpty()
                                onClick(label = filterLabel, action = null)
                            },
                            selected = state.selectedSiteKey.isEmpty(),
                            onClick = { onSelectSiteFilter("") }
                        )
                    }
                    items(siteTabs) { (key, name, count) ->
                        CinemaPillChip(
                            label = "$name ($count)",
                            modifier = Modifier.heightIn(min = 48.dp).semantics {
                                role = Role.Tab
                                selected = state.selectedSiteKey == key
                                onClick(label = filterLabel, action = null)
                            },
                            selected = state.selectedSiteKey == key,
                            onClick = { onSelectSiteFilter(key) }
                        )
                    }
                }
            }

            if (state.status != SearchStatus.SEARCHING && groupedResults.isEmpty()) {
                val (title, hint) = when (state.status) {
                    SearchStatus.NO_SOURCES -> R.string.search_no_sources to R.string.search_no_sources_hint
                    SearchStatus.FAILED -> R.string.search_failed to R.string.search_failed_hint
                    SearchStatus.PARTIAL -> R.string.search_partial to R.string.search_partial_hint
                    else -> R.string.search_empty to R.string.search_empty_hint
                }
                val noSources = state.status == SearchStatus.NO_SOURCES
                CinemaEmptyState(
                    icon = CinemaIcons.SearchOff,
                    title = stringResource(title),
                    subtitle = stringResource(hint),
                    actionLabel = stringResource(if (noSources) R.string.search_back else R.string.search_retry),
                    onAction = { if (noSources) onBack() else onSubmitSearch(state.query) },
                    modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).semantics {
                        liveRegion = LiveRegionMode.Polite
                    }
                )
            } else if (groupedResults.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        CircularProgressIndicator(
                            color = CinemaTokens.Accent,
                            strokeWidth = 2.5.dp,
                            modifier = Modifier.size(28.dp)
                        )
                        Text(
                            text = stringResource(R.string.search_loading),
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                            color = CinemaTokens.TextSecondary,
                            fontSize = 13.sp
                        )
                    }
                }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    if (state.status == SearchStatus.PARTIAL) {
                        item {
                            TextButton(onClick = { onSubmitSearch(state.query) }) {
                                Text(stringResource(R.string.search_partial_retry), color = CinemaTokens.Accent)
                            }
                        }
                    }
                    itemsIndexed(groupedResults) { index, group ->
                        if (index == 0) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    text = stringResource(R.string.search_top),
                                    modifier = Modifier.semantics { heading() },
                                    color = CinemaTokens.TextSecondary,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    letterSpacing = 1.4.sp
                                )
                                SearchTopResultCard(
                                    group = group,
                                    onOpenHit = onOpenHit
                                )
                            }
                        } else {
                            SearchAggregatedCard(
                                group = group,
                                onOpenHit = onOpenHit
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * STRICHKA 风格 TOP RESULT 置顶大卡：大海报 + 醒目 #F1F667 直达播放按钮 + 多源标签
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SearchTopResultCard(
    group: SearchGroupItem,
    onOpenHit: (Movie.Video) -> Unit
) {
    val primary = group.primary.video
    val large = LocalDensity.current.fontScale > 1.3f
    val title = group.title.ifBlank { stringResource(R.string.library_unknown) }
    val details = stringResource(R.string.lib39_opening)
    Surface(
        modifier = Modifier.semantics { onClick(label = details, action = null) },
        onClick = { onOpenHit(primary) },
        shape = RoundedCornerShape(18.dp),
        color = CinemaTokens.Surface,
        border = BorderStroke(1.dp, CinemaTokens.CardBorder)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .width(if (large) 54.dp else 86.dp)
                        .height(if (large) 78.dp else 124.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .border(0.75.dp, CinemaTokens.CardBorder, RoundedCornerShape(12.dp))
                ) {
                    CinemaPosterImage(
                        url = primary.pic,
                        contentDescription = null,
                        fallbackTitle = group.title,
                        modifier = Modifier.fillMaxSize()
                    )
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    Text(
                        text = title,
                        color = CinemaTokens.TextPrimary,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = (-0.3).sp,
                        maxLines = if (large) 4 else 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    val meta = listOfNotNull(
                        primary.type?.takeIf { it.isNotBlank() },
                        primary.year.takeIf { it > 0 }?.toString(),
                        primary.area?.takeIf { it.isNotBlank() }
                    ).joinToString(" · ")
                    if (meta.isNotEmpty()) {
                        Text(
                            text = meta,
                            color = CinemaTokens.TextSecondary,
                            fontSize = 12.sp,
                            maxLines = if (large) 3 else 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (!primary.note.isNullOrBlank()) {
                        CinemaSpecBadge(text = primary.note, highlighted = true)
                    }
                    Spacer(Modifier.height(2.dp))
                    val playLabel = stringResource(R.string.lib39_play, title)
                    Button(
                        onClick = { onOpenHit(primary) },
                        modifier = Modifier.heightIn(min = 48.dp).semantics { contentDescription = playLabel },
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = CinemaTokens.Accent,
                            contentColor = CinemaTokens.OnGold
                        ),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 0.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = null,
                            modifier = Modifier.size(17.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(R.string.search_play), fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }

            if (group.hits.size > 1) {
                SourceChipsRow(hits = group.hits, onOpenHit = onOpenHit)
            }
        }
    }
}

@Composable
private fun SearchAggregatedCard(
    group: SearchGroupItem,
    onOpenHit: (Movie.Video) -> Unit
) {
    val primary = group.primary.video
    val large = LocalDensity.current.fontScale > 1.3f
    val title = group.title.ifBlank { stringResource(R.string.library_unknown) }
    val details = stringResource(R.string.lib39_opening)
    Surface(
        modifier = Modifier.semantics { onClick(label = details, action = null) },
        onClick = { onOpenHit(primary) },
        shape = RoundedCornerShape(16.dp),
        color = CinemaTokens.Surface,
        border = BorderStroke(1.dp, CinemaTokens.CardBorder)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.Top
        ) {
            Box(
                modifier = Modifier
                    .width(if (large) 48.dp else 70.dp)
                    .height(if (large) 68.dp else 100.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .border(0.75.dp, CinemaTokens.CardBorder, RoundedCornerShape(10.dp))
            ) {
                CinemaPosterImage(
                    url = primary.pic,
                    contentDescription = null,
                    fallbackTitle = group.title,
                    modifier = Modifier.fillMaxSize()
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = title,
                        color = CinemaTokens.TextPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = if (large) 4 else 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (!primary.note.isNullOrBlank()) {
                        CinemaSpecBadge(text = primary.note)
                    }
                }

                val meta = listOfNotNull(
                    primary.year.takeIf { it > 0 }?.toString(),
                    primary.type?.takeIf { it.isNotBlank() },
                    primary.area?.takeIf { it.isNotBlank() }
                ).joinToString(" · ")
                if (meta.isNotEmpty()) {
                    Text(
                        text = meta,
                        color = CinemaTokens.TextSecondary,
                        fontSize = 12.sp,
                        maxLines = if (large) 3 else 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                SourceChipsRow(hits = group.hits, onOpenHit = onOpenHit)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SourceChipsRow(
    hits: List<SearchHitItem>,
    onOpenHit: (Movie.Video) -> Unit
) {
    // 单卡片最多展示 6 个源，其余折叠提示防大订阅撑爆布局
    val maxChips = 6
    val visibleHits = hits.take(maxChips)
    val extraCount = hits.size - visibleHits.size
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        visibleHits.forEachIndexed { idx, hit ->
            val source = hit.siteName.ifBlank { stringResource(R.string.search_line, idx + 1) }
            val open = stringResource(R.string.lib39_search_hit, source,
                hit.video.name.orEmpty().ifBlank { stringResource(R.string.library_unknown) })
            val label = buildString {
                append(source)
                if (!hit.video.note.isNullOrBlank() && idx > 0) {
                    append(" · ")
                    append(hit.video.note)
                }
            }
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (idx == 0) CinemaTokens.GoldSoft else CinemaTokens.SurfaceElevated)
                    .border(
                        0.75.dp,
                        if (idx == 0) CinemaTokens.GoldBorder else CinemaTokens.CardBorder,
                        RoundedCornerShape(8.dp)
                    )
                    .clickable(role = Role.Button, onClickLabel = open) { onOpenHit(hit.video) }
                    .heightIn(min = 48.dp)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = null,
                    tint = if (idx == 0) CinemaTokens.Accent else CinemaTokens.TextSecondary,
                    modifier = Modifier.size(12.dp)
                )
                Text(
                    text = label,
                    color = if (idx == 0) CinemaTokens.Accent else CinemaTokens.TextSecondary,
                    fontSize = 11.sp,
                    fontWeight = if (idx == 0) FontWeight.SemiBold else FontWeight.Normal,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (extraCount > 0) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(CinemaTokens.SurfaceElevated)
                    .border(0.75.dp, CinemaTokens.CardBorder, RoundedCornerShape(8.dp))
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            ) {
                Text(
                    text = pluralStringResource(R.plurals.search_extra, extraCount, extraCount),
                    color = CinemaTokens.TextMuted,
                    fontSize = 11.sp,
                    maxLines = 1
                )
            }
        }
    }
}
