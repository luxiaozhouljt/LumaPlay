package com.github.tvbox.osc.ui.cinema.components

import androidx.annotation.StringRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.tvbox.osc.R
import com.github.tvbox.osc.ui.cinema.theme.CinemaTokens

private data class DockTab(
    val tabIndex: Int,
    @StringRes val title: Int,
    val icon: ImageVector
)

private val cinemaDockTabs = listOf(
    DockTab(0, R.string.dock_home, Icons.Rounded.Home),
    DockTab(1, R.string.dock_live, CinemaIcons.LiveTv),
    DockTab(2, R.string.dock_offline, CinemaIcons.DownloadForOffline),
    DockTab(3, R.string.dock_me, Icons.Rounded.Person)
)

private val dockTextStyle = TextStyle(fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.Bold)

/** 底部系统手势区由 BaseActivity 统一避让。 */
@Composable
fun CinemaBottomDock(
    selectedIndex: Int,
    showLive: Boolean = true,
    showSearch: Boolean = true,
    onSelect: (Int) -> Unit,
    onSearchClick: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val visibleTabs = remember(showLive) {
        if (showLive) cinemaDockTabs else cinemaDockTabs.filter { it.tabIndex != 1 }
    }
    val activeIndex = visibleTabs.indexOfFirst { it.tabIndex == selectedIndex }.coerceAtLeast(0)
    val labels = visibleTabs.map { stringResource(it.title) }
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    // 按选中态测量，切换时不挤动相邻标签。
    val sizes = labels.map { measurer.measure(it, style = dockTextStyle, maxLines = 1).size }
    val widths = sizes.map { maxOf(48.dp, with(density) { it.width.toDp() } + 12.dp) }
    val labelsWidth = widths.reduce { total, width -> total + width }
    val labelHeight = with(density) { sizes.maxOf { it.height }.toDp() }
    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    0.0f to Color.Transparent,
                    0.45f to Color(0x990A0A0B),
                    1.0f to Color(0xEE0A0A0B)
                )
            )
            .padding(top = 8.dp, bottom = 10.dp)
    ) {
        val regularSpace = maxWidth - (14.dp + 5.dp) * 2 - (if (showSearch) 60.dp + 10.dp else 0.dp)
        val compact = labelsWidth > regularSpace
        val margin = if (compact) 6.dp else 14.dp
        val gap = if (compact) 6.dp else 10.dp
        val searchSize = if (compact) 52.dp else 60.dp
        val tabSpace = maxWidth - margin * 2 - 10.dp - (if (showSearch) searchSize + gap else 0.dp)
        val minWidth = 48.dp * visibleTabs.size
        // 外边距、内边距、图标与文字间距合计 57 dp，避免盖住各页面最后一行。
        val showLabels = tabSpace >= labelsWidth && labelHeight + 57.dp <= CinemaTokens.FloatingDockClearance
        val scroll = rememberScrollState()
        val scrollable = tabSpace < minWidth
        LaunchedEffect(tabSpace, activeIndex, density) {
            if (scrollable) scroll.scrollTo(with(density) { (48.dp * activeIndex).roundToPx() })
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = margin),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(gap)
        ) {
            Surface(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 60.dp),
                shape = RoundedCornerShape(999.dp),
                color = CinemaTokens.SurfaceGlass,
                border = BorderStroke(1.dp, CinemaTokens.GlassBorder),
                shadowElevation = 14.dp
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 5.dp, vertical = 4.dp)
                        .selectableGroup()
                        .then(if (scrollable) Modifier.horizontalScroll(scroll).width(minWidth) else Modifier),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    visibleTabs.forEachIndexed { index, tab ->
                        key(tab.tabIndex) {
                            DockTabButton(
                                icon = tab.icon,
                                label = labels[index],
                                showLabel = showLabels,
                                selected = index == activeIndex,
                                onClick = { onSelect(tab.tabIndex) },
                                modifier = Modifier.weight(if (showLabels) widths[index].value else 1f)
                            )
                        }
                    }
                }
            }

            if (showSearch) Surface(
                onClick = onSearchClick,
                modifier = Modifier.size(searchSize).semantics { role = Role.Button },
                shape = CircleShape,
                color = CinemaTokens.SurfaceGlass,
                border = BorderStroke(1.dp, CinemaTokens.GlassBorder),
                shadowElevation = 14.dp
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = stringResource(R.string.dock_search),
                        tint = CinemaTokens.TextPrimary,
                        modifier = Modifier.size(23.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun DockTabButton(
    icon: ImageVector,
    label: String,
    showLabel: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val background by animateColorAsState(
        targetValue = if (selected) CinemaTokens.GoldSoft else Color.Transparent,
        animationSpec = tween(180),
        label = "dockBg"
    )
    val contentColor by animateColorAsState(
        targetValue = if (selected) CinemaTokens.Accent else CinemaTokens.TextSecondary,
        animationSpec = tween(180),
        label = "dockFg"
    )
    Column(
        modifier = modifier
            .heightIn(min = 52.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(background)
            .selectable(selected = selected, role = Role.Tab, onClick = onClick)
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = if (showLabel) null else label,
            tint = contentColor,
            modifier = Modifier.size(if (showLabel) 20.dp else 24.dp)
        )
        if (showLabel) {
            Spacer(Modifier.height(3.dp))
            Text(
                text = label,
                color = contentColor,
                style = dockTextStyle,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}
