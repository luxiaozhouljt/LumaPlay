package com.github.tvbox.osc.ui.cinema.screens

import androidx.compose.ui.res.stringResource
import com.github.tvbox.osc.R
import androidx.compose.foundation.layout.heightIn
import com.github.tvbox.osc.ui.activity.LocalVideoPin

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.tvbox.osc.api.ApiConfig
import com.github.tvbox.osc.bean.Movie
import com.github.tvbox.osc.bean.MovieSort
import com.github.tvbox.osc.bean.SourceBean
import com.github.tvbox.osc.bean.VodInfo
import com.github.tvbox.osc.ui.cinema.components.CinemaCircleIconButton
import com.github.tvbox.osc.ui.cinema.components.CinemaEmptyState
import com.github.tvbox.osc.ui.cinema.components.CinemaGlassPill
import com.github.tvbox.osc.ui.cinema.components.CinemaIcons
import com.github.tvbox.osc.ui.cinema.components.CinemaPillChip
import com.github.tvbox.osc.ui.cinema.components.CinemaPosterCard
import com.github.tvbox.osc.ui.cinema.components.CinemaPosterImage
import com.github.tvbox.osc.ui.cinema.components.CinemaSectionHeader
import com.github.tvbox.osc.ui.cinema.components.CinemaShimmerGrid
import com.github.tvbox.osc.ui.cinema.components.CinemaSpecBadge
import com.github.tvbox.osc.ui.cinema.components.LumaBrandMark
import com.github.tvbox.osc.ui.cinema.theme.CinemaTokens

data class CategoryFeedState(
    val videos: List<Movie.Video> = emptyList(),
    val page: Int = 1,
    val maxPage: Int = 1,
    val isLoading: Boolean = false,
    val isLoadingMore: Boolean = false,
    val hasLoaded: Boolean = false,
    val errorMsg: String? = null
)

data class CollectionKey(val storageKey: String, val vodId: String, val legacyTitle: String? = null)

data class HomeCinemaUiState(
    val siteName: String = "LumaPlay",
    val hasSubscription: Boolean = false,
    val isBootLoading: Boolean = true,
    val bootError: String? = null,
    val tabs: List<MovieSort.SortData> = emptyList(),
    val selectedTabIndex: Int = 0,
    val featuredVideos: List<Movie.Video> = emptyList(),
    val continueWatching: List<VodInfo> = emptyList(),
    val collectedKeys: Set<CollectionKey> = emptySet(),
    val categoryFeeds: Map<String, CategoryFeedState> = emptyMap(),
    val filterRevision: Int = 0,
    val showSiteSheet: Boolean = false,
    val availableSites: List<SourceBean> = emptyList(),
    val activeSiteKey: String = "",
    val showFilterSheet: Boolean = false
) {
    val liveOnly: Boolean
        get() = hasSubscription && !isBootLoading && bootError == null && activeSiteKey.isEmpty()
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
internal fun HomeCinemaScreen(
    state: HomeCinemaUiState,
    pin: LocalVideoPin.Item?,
    onPlayPin: () -> Unit,
    onRemovePin: () -> Unit,
    onOpenSiteSwitch: () -> Unit,
    onDismissSiteSwitch: () -> Unit,
    onSelectSite: (SourceBean) -> Unit,
    onOpenSubscriptions: () -> Unit,
    onOpenLive: () -> Unit,
    onOpenLocalVideo: () -> Unit,
    onPlaySample: () -> Unit,
    showLive: Boolean,
    onRefreshAll: () -> Unit,
    onSelectTab: (Int) -> Unit,
    onOpenFilter: () -> Unit,
    onDismissFilter: () -> Unit,
    onApplyFilter: (Map<String, String>) -> Unit,
    onLoadMoreCategory: (MovieSort.SortData) -> Unit,
    onRetryCategory: (MovieSort.SortData) -> Unit,
    onClickVideo: (Movie.Video) -> Unit,
    onLongClickVideo: (Movie.Video) -> Unit,
    onQuickCollectVideo: (Movie.Video) -> Unit = {},
    onClickHistory: (VodInfo) -> Unit
) {
    val activeTab = state.tabs.getOrNull(state.selectedTabIndex)
    val activeFilterCount = remember(activeTab, state.filterRevision) {
        activeTab?.filterSelectCount() ?: 0
    }
    val hasFilters = activeTab != null && activeTab.id != "my0" && !activeTab.filters.isNullOrEmpty()
    val isImmersiveFeatured = activeTab?.id == "my0" && !state.isBootLoading && state.featuredVideos.isNotEmpty()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(CinemaTokens.Bg)
    ) {
        if (!state.hasSubscription && !state.isBootLoading && state.bootError == null) {
            WelcomeScreen(onOpenLocalVideo, onOpenSubscriptions, onPlaySample, showLive, pin, onPlayPin, onRemovePin)
        } else if (isImmersiveFeatured) {
            // STRICHKA 风格沉浸全出血精选首页：Hero 直通状态栏，顶栏与磨砂分类胶囊悬浮其上
            FeaturedHomeFeed(
                pin = pin,
                onPlayPin = onPlayPin,
                onRemovePin = onRemovePin,
                siteName = state.siteName,
                tabs = state.tabs,
                selectedTabIndex = state.selectedTabIndex,
                featuredVideos = state.featuredVideos,
                continueWatching = state.continueWatching,
                collectedKeys = state.collectedKeys,
                onOpenSiteSwitch = onOpenSiteSwitch,
                onRefreshAll = onRefreshAll,
                onSelectTab = onSelectTab,
                onClickVideo = onClickVideo,
                onLongClickVideo = onLongClickVideo,
                onQuickCollectVideo = onQuickCollectVideo,
                onClickHistory = onClickHistory
            )
        } else {
            // 分类浏览 / 启动加载 / 空态视图：简洁顶部栏 + 分类胶囊 + 内容网格
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
            ) {
                HomeTopHeaderRow(
                    siteName = state.siteName,
                    onOpenSiteSwitch = if (state.liveOnly) null else onOpenSiteSwitch,
                    onRefreshAll = onRefreshAll
                )

                if (state.tabs.isNotEmpty()) {
                    HomeCategoryPillStrip(
                        tabs = state.tabs,
                        selectedTabIndex = state.selectedTabIndex,
                        hasFilters = hasFilters,
                        activeFilterCount = activeFilterCount,
                        frosted = false,
                        onSelectTab = onSelectTab,
                        onOpenFilter = onOpenFilter
                    )
                }

                val pinHeader: (@Composable () -> Unit)? =
                    if (pin != null && state.selectedTabIndex == 0 && !state.isBootLoading) {
                        { LocalPinCard(pin, onPlayPin, onRemovePin) }
                    } else null

                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    when {
                        state.isBootLoading -> {
                            Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(260.dp)
                                        .clip(RoundedCornerShape(20.dp))
                                        .background(CinemaTokens.Surface)
                                )
                                Spacer(Modifier.height(18.dp))
                                CinemaShimmerGrid(columns = 3, rows = 3)
                            }
                        }

                        state.liveOnly -> HomeStatusContent(pinHeader) {
                            CinemaEmptyState(
                                icon = CinemaIcons.LiveTv,
                                title = stringResource(R.string.home39_live_only),
                                subtitle = stringResource(if (showLive) R.string.home39_live_hint else R.string.home39_live_hidden),
                                actionLabel = stringResource(if (showLive) R.string.home39_open_live else R.string.home39_subscriptions),
                                onAction = if (showLive) onOpenLive else onOpenSubscriptions,
                                secondaryActionLabel = if (showLive) stringResource(R.string.home39_subscriptions) else null,
                                onSecondaryAction = onOpenSubscriptions
                            )
                        }

                        !state.bootError.isNullOrBlank() && state.tabs.isEmpty() -> HomeStatusContent(pinHeader) {
                            CinemaEmptyState(
                                icon = CinemaIcons.ErrorOutline,
                                title = stringResource(R.string.home39_load_error),
                                subtitle = state.bootError,
                                actionLabel = stringResource(R.string.home39_retry),
                                onAction = onRefreshAll,
                                secondaryActionLabel = stringResource(R.string.home39_subscriptions),
                                onSecondaryAction = onOpenSubscriptions
                            )
                        }

                        activeTab == null -> HomeStatusContent(pinHeader) {
                            CinemaEmptyState(
                                icon = CinemaIcons.MovieFilter,
                                title = stringResource(R.string.home39_no_categories),
                                subtitle = stringResource(R.string.home39_try_site),
                                actionLabel = stringResource(R.string.home39_switch_site),
                                onAction = onOpenSiteSwitch,
                                secondaryActionLabel = stringResource(R.string.home39_retry),
                                onSecondaryAction = onRefreshAll
                            )
                        }

                        activeTab.id == "my0" -> HomeStatusContent(pinHeader) {
                            if (state.continueWatching.isNotEmpty()) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 8.dp),
                                    verticalArrangement = Arrangement.spacedBy(14.dp)
                                ) {
                                    CinemaSectionHeader(
                                        title = stringResource(R.string.home39_continue),
                                        trailingText = stringResource(R.string.home39_resume),
                                        modifier = Modifier.padding(horizontal = 16.dp)
                                    )
                                    LazyRow(
                                        contentPadding = PaddingValues(horizontal = 16.dp),
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        items(state.continueWatching.take(10)) { item ->
                                            ContinueWatchingWideCard(
                                                vodInfo = item,
                                                onClick = { onClickHistory(item) }
                                            )
                                        }
                                    }
                                    CinemaEmptyState(
                                        icon = CinemaIcons.MovieFilter,
                                        title = stringResource(R.string.home39_no_picks),
                                        subtitle = stringResource(R.string.home39_browse),
                                        actionLabel = stringResource(R.string.home39_switch_site),
                                        onAction = onOpenSiteSwitch
                                    )
                                }
                            } else {
                                CinemaEmptyState(
                                    icon = CinemaIcons.MovieFilter,
                                    title = stringResource(R.string.home39_nothing),
                                    subtitle = stringResource(R.string.home39_refresh_hint),
                                    actionLabel = stringResource(R.string.home39_refresh),
                                    onAction = onRefreshAll,
                                    secondaryActionLabel = stringResource(R.string.home39_subscriptions),
                                    onSecondaryAction = onOpenSubscriptions
                                )
                            }
                        }

                        else -> {
                            val feed = state.categoryFeeds[activeTab.id] ?: CategoryFeedState(isLoading = true)
                            key(activeTab.id, state.filterRevision) {
                                CategoryGridFeed(
                                    feed = feed,
                                    pinHeader = pinHeader,
                                    onLoadMore = { onLoadMoreCategory(activeTab) },
                                    onRetry = { onRetryCategory(activeTab) },
                                    onClickVideo = onClickVideo,
                                    onLongClickVideo = onLongClickVideo
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // 站点切换底部抽屉
    if (state.showSiteSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = onDismissSiteSwitch,
            sheetState = sheetState,
            containerColor = CinemaTokens.Surface,
            contentColor = CinemaTokens.TextPrimary
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp)
                    .padding(bottom = 26.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.home39_choose_title),
                        modifier = Modifier.weight(1f),
                        color = CinemaTokens.TextPrimary,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold
                    )
                    CinemaGlassPill(
                        text = stringResource(R.string.home39_subscriptions),
                        leadingIcon = CinemaIcons.Subscriptions,
                        backgroundColor = CinemaTokens.SurfaceElevated,
                        onClick = {
                            onDismissSiteSwitch()
                            onOpenSubscriptions()
                        }
                    )
                }
                Spacer(Modifier.height(14.dp))
                if (state.availableSites.isEmpty()) {
                    CinemaEmptyState(
                        icon = CinemaIcons.Subscriptions,
                        title = stringResource(R.string.home39_none),
                        actionLabel = stringResource(R.string.home39_manage),
                        onAction = {
                            onDismissSiteSwitch()
                            onOpenSubscriptions()
                        }
                    )
                } else {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.height((state.availableSites.size.coerceAtMost(7) * 58).dp)
                    ) {
                        items(state.availableSites) { site ->
                            val isActive = site.key == state.activeSiteKey
                            Surface(
                                onClick = { onSelectSite(site) },
                                shape = RoundedCornerShape(14.dp),
                                color = if (isActive) CinemaTokens.GoldSoft else CinemaTokens.SurfaceElevated,
                                border = BorderStroke(
                                    1.dp,
                                    if (isActive) CinemaTokens.GoldBorder else CinemaTokens.CardBorder
                                )
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 13.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = site.name.orEmpty(),
                                        color = if (isActive) CinemaTokens.Accent else CinemaTokens.TextPrimary,
                                        fontSize = 14.sp,
                                        fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    if (isActive) {
                                        Icon(
                                            imageVector = Icons.Rounded.Check,
                                            contentDescription = stringResource(R.string.home39_current),
                                            tint = CinemaTokens.Accent,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // 分类筛选底部抽屉
    if (state.showFilterSheet && activeTab != null && !activeTab.filters.isNullOrEmpty()) {
        CinemaFilterSheet(
            sortData = activeTab,
            onDismiss = onDismissFilter,
            onApply = onApplyFilter
        )
    }
}

@Composable
private fun HomeTopHeaderRow(
    siteName: String,
    onOpenSiteSwitch: (() -> Unit)?,
    onRefreshAll: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        LumaBrandMark()

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (onOpenSiteSwitch == null) {
                Text(siteName, Modifier.weight(1f, fill = false), color = CinemaTokens.TextPrimary,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
            } else {
                CinemaGlassPill(
                    text = siteName.ifBlank { stringResource(R.string.home39_choose) },
                    onClick = onOpenSiteSwitch,
                    onLongClick = onRefreshAll,
                    leadingDotColor = CinemaTokens.Accent,
                    trailingIcon = Icons.Rounded.KeyboardArrowDown,
                    modifier = Modifier.widthIn(max = 152.dp)
                )
            }
            CinemaCircleIconButton(
                icon = Icons.Rounded.Refresh,
                contentDescription = stringResource(R.string.home39_refresh),
                onClick = onRefreshAll,
                size = 34.dp,
                iconSize = 17.dp
            )
        }
    }
}

@Composable
private fun HomeCategoryPillStrip(
    tabs: List<MovieSort.SortData>,
    selectedTabIndex: Int,
    hasFilters: Boolean,
    activeFilterCount: Int,
    frosted: Boolean,
    onSelectTab: (Int) -> Unit,
    onOpenFilter: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        LazyRow(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            itemsIndexed(tabs) { index, tab ->
                val title = if (tab.id == "my0") stringResource(R.string.home39_featured) else tab.name.orEmpty()
                CinemaPillChip(
                    label = title,
                    selected = index == selectedTabIndex,
                    frosted = frosted,
                    onClick = { onSelectTab(index) }
                )
            }
        }
        if (hasFilters) {
            val label = if (activeFilterCount > 0) stringResource(R.string.home39_filter_count, activeFilterCount) else stringResource(R.string.home39_filter)
            CinemaPillChip(
                label = label,
                selected = activeFilterCount > 0,
                frosted = frosted,
                leadingIcon = CinemaIcons.Tune,
                onClick = onOpenFilter,
                modifier = Modifier.padding(end = 16.dp, start = 6.dp)
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FeaturedHomeFeed(
    pin: LocalVideoPin.Item?,
    onPlayPin: () -> Unit,
    onRemovePin: () -> Unit,
    siteName: String,
    tabs: List<MovieSort.SortData>,
    selectedTabIndex: Int,
    featuredVideos: List<Movie.Video>,
    continueWatching: List<VodInfo>,
    collectedKeys: Set<CollectionKey>,
    onOpenSiteSwitch: () -> Unit,
    onRefreshAll: () -> Unit,
    onSelectTab: (Int) -> Unit,
    onClickVideo: (Movie.Video) -> Unit,
    onLongClickVideo: (Movie.Video) -> Unit,
    onQuickCollectVideo: (Movie.Video) -> Unit,
    onClickHistory: (VodInfo) -> Unit
) {
    val heroItems = remember(featuredVideos) { featuredVideos.take(4) }

    LazyVerticalGrid(
        columns = GridCells.Fixed(3),
        contentPadding = PaddingValues(bottom = CinemaTokens.FloatingDockClearance),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        // 1. 全出血单焦点 Hero（STRICHKA Play-First 布局，直通状态栏并承载顶部悬浮条）
        item(span = { GridItemSpan(maxLineSpan) }) {
            val pagerState = rememberPagerState(pageCount = { heroItems.size })
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(472.dp)
            ) {
                HorizontalPager(
                    state = pagerState,
                    modifier = Modifier.fillMaxSize()
                ) { page ->
                    val video = heroItems[page]
                    val sourceKey = video.sourceKey.orEmpty()
                    val key = CollectionKey(ApiConfig.get().getStorageKey(sourceKey), video.id.orEmpty())
                    val legacy = CollectionKey(sourceKey, key.vodId, video.name)
                    ImmersiveHeroPage(
                        video = video,
                        siteName = siteName,
                        isCollected = key in collectedKeys || (!video.name.isNullOrEmpty() && legacy in collectedKeys),
                        onPlay = { onClickVideo(video) },
                        onCollect = { onQuickCollectVideo(video) },
                        onInfo = { onClickVideo(video) }
                    )
                }

                // 顶部悬浮栏 + 磨砂分类胶囊直接叠在 Hero 海报顶部暗角上
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter)
                        .background(
                            Brush.verticalGradient(
                                0.0f to Color(0xCC0A0A0B),
                                0.72f to Color(0x660A0A0B),
                                1.0f to Color.Transparent
                            )
                        )
                        .statusBarsPadding()
                ) {
                    HomeTopHeaderRow(
                        siteName = siteName,
                        onOpenSiteSwitch = onOpenSiteSwitch,
                        onRefreshAll = onRefreshAll
                    )
                    if (tabs.size > 1) {
                        HomeCategoryPillStrip(
                            tabs = tabs,
                            selectedTabIndex = selectedTabIndex,
                            hasFilters = false,
                            activeFilterCount = 0,
                            frosted = true,
                            onSelectTab = onSelectTab,
                            onOpenFilter = {}
                        )
                    }
                }

                // 底部极简轮播圆点
                if (heroItems.size > 1) {
                    Row(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 10.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        repeat(heroItems.size) { index ->
                            val selected = index == pagerState.currentPage
                            Box(
                                modifier = Modifier
                                    .padding(horizontal = 3.dp)
                                    .height(4.dp)
                                    .width(if (selected) 18.dp else 5.dp)
                                    .clip(CircleShape)
                                    .background(if (selected) CinemaTokens.TextPrimary else Color(0x4DFFFFFF))
                            )
                        }
                    }
                }
            }
        }

        if (pin != null) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Box(Modifier.padding(horizontal = 16.dp)) {
                    LocalPinCard(pin, onPlayPin, onRemovePin)
                }
            }
        }
        // 2. 继续观看 16:9 宽幅剧照横滑行（配荧光黄进度条）
        if (continueWatching.isNotEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column(
                    modifier = Modifier.padding(top = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    CinemaSectionHeader(
                        title = stringResource(R.string.home39_continue),
                        trailingText = stringResource(R.string.home39_resume),
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(continueWatching.take(10)) { item ->
                            ContinueWatchingWideCard(
                                vodInfo = item,
                                onClick = { onClickHistory(item) }
                            )
                        }
                    }
                }
            }
        }

        // 3. 精选片库（3 列 2:3 竖版海报墙）
        item(span = { GridItemSpan(maxLineSpan) }) {
            CinemaSectionHeader(
                title = stringResource(R.string.home39_picks),
                trailingText = stringResource(R.string.home39_count, featuredVideos.size),
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp)
            )
        }

        // Grid 内部自带左右 16dp 留白：用每行 3 列自定义 Row 包裹最整洁，避免 Hero 全出血与网格边距冲突
        val chunkedVideos = featuredVideos.chunked(3)
        itemsIndexed(
            items = chunkedVideos,
            key = { rowIdx, row -> "row_${rowIdx}_${row.firstOrNull()?.id}" },
            span = { _, _ -> GridItemSpan(maxLineSpan) }
        ) { _, rowVideos ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                rowVideos.forEach { video ->
                    CinemaPosterCard(
                        title = video.name.orEmpty(),
                        posterUrl = video.pic,
                        badge = video.note?.takeIf { it.isNotBlank() },
                        subtitle = video.year.takeIf { it > 0 }?.toString(),
                        onClick = { onClickVideo(video) },
                        onLongClick = { onLongClickVideo(video) },
                        modifier = Modifier.weight(1f)
                    )
                }
                repeat(3 - rowVideos.size) {
                    Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ImmersiveHeroPage(
    video: Movie.Video,
    siteName: String,
    isCollected: Boolean,
    onPlay: () -> Unit,
    onCollect: () -> Unit,
    onInfo: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .clickable(onClick = onPlay)
    ) {
        CinemaPosterImage(
            url = video.pic,
            contentDescription = video.name,
            contentScale = ContentScale.Crop,
            targetWidth = 720,
            targetHeight = 960,
            modifier = Modifier.fillMaxSize()
        )
        // 无缝融底 OLED 黑色渐变遮罩
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.0f to Color(0x550A0A0B),
                        0.32f to Color(0x140A0A0B),
                        0.62f to Color(0x990A0A0B),
                        0.86f to Color(0xEE0A0A0B),
                        1.0f to CinemaTokens.Bg
                    )
                )
        )

        // 底部居中单焦点信息与三联 CTA（+ / #F1F667 Play / i）
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(start = 20.dp, end = 20.dp, bottom = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // 品牌眉标
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Box(
                    modifier = Modifier
                        .width(2.5.dp)
                        .height(10.dp)
                        .clip(CircleShape)
                        .background(CinemaTokens.Accent)
                )
                Text(
                    text = stringResource(R.string.home39_badge, siteName.ifBlank { "LUMAPLAY" }.uppercase()),
                    color = CinemaTokens.TextPrimary.copy(alpha = 0.85f),
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 1.4.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            // 电影级居中大标题
            Text(
                text = video.name.orEmpty(),
                color = CinemaTokens.TextPrimary,
                fontSize = 26.sp,
                lineHeight = 31.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = (-0.5).sp,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            // 元信息与规格小方标（使用 FlowRow + 限宽，兼容外部源长更新备注不裁切）
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                val metaParts = listOfNotNull(
                    video.type?.takeIf { it.isNotBlank() },
                    video.year.takeIf { it > 0 }?.toString()
                )
                if (metaParts.isNotEmpty()) {
                    Text(
                        text = metaParts.joinToString(" · "),
                        color = CinemaTokens.TextSecondary,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (!video.note.isNullOrBlank()) {
                    CinemaSpecBadge(
                        text = video.note,
                        modifier = Modifier.widthIn(max = 180.dp)
                    )
                }
            }

            Spacer(Modifier.height(4.dp))

            // 标志性三联操作区：+ 收藏 · 宽幅荧光黄主播放键 · i 详情
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                CinemaCircleIconButton(
                    icon = if (isCollected) Icons.Rounded.Check else Icons.Rounded.Add,
                    contentDescription = if (isCollected) stringResource(R.string.home39_added) else stringResource(R.string.home39_add),
                    onClick = onCollect,
                    size = 46.dp,
                    iconSize = 21.dp,
                    highlighted = isCollected
                )

                Button(
                    onClick = onPlay,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = CinemaTokens.Accent,
                        contentColor = CinemaTokens.OnGold
                    ),
                    contentPadding = PaddingValues(horizontal = 16.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(21.dp)
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text = stringResource(R.string.home39_play),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                CinemaCircleIconButton(
                    icon = CinemaIcons.InfoOutline,
                    contentDescription = stringResource(R.string.home39_details),
                    onClick = onInfo,
                    size = 46.dp,
                    iconSize = 20.dp
                )
            }
        }
    }
}

/**
 * STRICHKA 风格 16:9 宽幅继续观看卡片：中间玻璃播放钮 + 底部集数 + 荧光黄进度条
 */
@Composable
private fun ContinueWatchingWideCard(
    vodInfo: VodInfo,
    onClick: () -> Unit
) {
    val note = vodInfo.playNote?.takeIf { it.isNotBlank() }
        ?: vodInfo.note?.takeIf { it.isNotBlank() }
        ?: stringResource(R.string.home39_tap)

    Column(
        modifier = Modifier
            .width(196.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(110.dp)
                .clip(RoundedCornerShape(12.dp))
                .border(0.75.dp, CinemaTokens.CardBorder, RoundedCornerShape(12.dp))
                .background(CinemaTokens.Surface)
        ) {
            CinemaPosterImage(
                url = vodInfo.pic,
                contentDescription = vodInfo.name,
                contentScale = ContentScale.Crop,
                targetWidth = 480,
                targetHeight = 270,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0.0f to Color(0x180A0A0B),
                            0.55f to Color(0x400A0A0B),
                            1.0f to Color(0xDE0A0A0B)
                        )
                    )
            )
            // 居中半透明圆形播放微标
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .align(Alignment.Center)
                    .clip(CircleShape)
                    .background(Color(0x990A0A0B))
                    .border(1.dp, CinemaTokens.GlassBorder, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = null,
                    tint = CinemaTokens.TextPrimary,
                    modifier = Modifier.size(18.dp)
                )
            }
            // 左下集数说明（带荧光黄竖条标识，不伪造虚假进度百分比）
            Row(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 8.dp, end = 8.dp, bottom = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Box(
                    modifier = Modifier
                        .width(2.5.dp)
                        .height(10.dp)
                        .clip(CircleShape)
                        .background(CinemaTokens.Accent)
                )
                Text(
                    text = note,
                    color = CinemaTokens.TextPrimary,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = vodInfo.name.orEmpty(),
            color = CinemaTokens.TextPrimary,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun HomeStatusContent(
    pinHeader: (@Composable () -> Unit)?,
    content: @Composable () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(bottom = CinemaTokens.FloatingDockClearance),
        verticalArrangement = if (pinHeader == null) Arrangement.Center else Arrangement.Top
    ) {
        if (pinHeader != null) {
            Box(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) { pinHeader() }
        }
        content()
    }
}

@Composable
private fun CategoryGridFeed(
    feed: CategoryFeedState,
    pinHeader: (@Composable () -> Unit)?,
    onLoadMore: () -> Unit,
    onRetry: () -> Unit,
    onClickVideo: (Movie.Video) -> Unit,
    onLongClickVideo: (Movie.Video) -> Unit
) {
    when {
        feed.isLoading && feed.videos.isEmpty() -> HomeStatusContent(pinHeader) {
            Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                CinemaShimmerGrid(columns = 3, rows = 4)
            }
        }

        feed.videos.isEmpty() -> HomeStatusContent(pinHeader) {
            CinemaEmptyState(
                icon = CinemaIcons.MovieFilter,
                title = feed.errorMsg ?: stringResource(R.string.home39_unmatched),
                subtitle = if (feed.errorMsg != null) stringResource(R.string.home39_check) else stringResource(R.string.home39_empty),
                actionLabel = stringResource(R.string.home39_reload),
                onAction = onRetry
            )
        }

        else -> {
            val gridState = rememberLazyGridState()
            val headerCount = if (pinHeader == null) 0 else 1
            val shouldLoadMore by remember(
                feed.videos.size, feed.page, feed.maxPage, feed.isLoadingMore, feed.errorMsg, headerCount
            ) {
                derivedStateOf {
                    val lastVisible = gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
                    feed.page <= feed.maxPage &&
                        !feed.isLoadingMore &&
                        feed.errorMsg == null &&
                        feed.videos.isNotEmpty() &&
                        lastVisible - headerCount >= feed.videos.size - 6
                }
            }
            LaunchedEffect(shouldLoadMore) {
                if (shouldLoadMore) {
                    onLoadMore()
                }
            }

            LazyVerticalGrid(
                state = gridState,
                columns = GridCells.Fixed(3),
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = 6.dp,
                    bottom = CinemaTokens.FloatingDockClearance
                ),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                if (pinHeader != null) {
                    item(key = "localPin", span = { GridItemSpan(maxLineSpan) }) { pinHeader() }
                }
                items(feed.videos) { video ->
                    val isFolder = video.tag == "folder" || video.tag == "cover"
                    CinemaPosterCard(
                        title = video.name.orEmpty(),
                        posterUrl = video.pic,
                        badge = if (isFolder) stringResource(R.string.home39_folder) else video.note?.takeIf { it.isNotBlank() },
                        subtitle = video.year.takeIf { it > 0 }?.toString(),
                        onClick = { onClickVideo(video) },
                        onLongClick = { onLongClickVideo(video) }
                    )
                }
                if (feed.isLoadingMore) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 14.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(
                                color = CinemaTokens.Accent,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                } else if (feed.errorMsg != null) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        TextButton(onClick = onLoadMore, modifier = Modifier.fillMaxWidth()) {
                            Text(stringResource(R.string.home39_error_retry, feed.errorMsg.orEmpty()), color = CinemaTokens.Accent)
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun CinemaFilterSheet(
    sortData: MovieSort.SortData,
    onDismiss: () -> Unit,
    onApply: (Map<String, String>) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val draft = remember(sortData) {
        mutableStateMapOf<String, String>().apply {
            if (sortData.filterSelect != null) {
                putAll(sortData.filterSelect)
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = CinemaTokens.Surface,
        contentColor = CinemaTokens.TextPrimary
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp)
                .padding(bottom = 26.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.home39_filters_for, sortData.name.orEmpty()),
                    modifier = Modifier.weight(1f),
                    color = CinemaTokens.TextPrimary,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = stringResource(R.string.home39_reset),
                    color = CinemaTokens.Accent,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clickable { draft.clear() }.padding(vertical = 14.dp)
                )
            }

            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier.weight(1f, fill = false)
            ) {
                items(sortData.filters) { filter ->
                    val currentVal = draft[filter.key].orEmpty()
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = filter.name.orEmpty(),
                            color = CinemaTokens.TextSecondary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            filter.values?.forEach { (display, value) ->
                                val isSelected = (currentVal.isEmpty() && value.isEmpty()) || currentVal == value
                                CinemaPillChip(
                                    label = display,
                                    selected = isSelected,
                                    onClick = {
                                        if (value.isEmpty()) {
                                            draft.remove(filter.key)
                                        } else {
                                            draft[filter.key] = value
                                        }
                                    }
                                )
                            }
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, CinemaTokens.CardBorder),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = CinemaTokens.TextPrimary)
                ) {
                    Text(stringResource(R.string.home39_cancel))
                }
                Button(
                    onClick = { onApply(draft.toMap()) },
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = CinemaTokens.Accent,
                        contentColor = CinemaTokens.OnGold
                    )
                ) {
                    Text(stringResource(R.string.home39_apply), fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}
