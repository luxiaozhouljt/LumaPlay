package com.github.tvbox.osc.ui.cinema.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.tvbox.osc.R
import com.github.tvbox.osc.ui.cinema.components.CinemaGlassPill
import com.github.tvbox.osc.ui.cinema.components.CinemaGroupCard
import com.github.tvbox.osc.ui.cinema.components.CinemaIcons
import com.github.tvbox.osc.ui.cinema.components.LumaBrandMark
import com.github.tvbox.osc.ui.cinema.theme.CinemaTheme
import com.github.tvbox.osc.ui.cinema.theme.CinemaTokens as T

data class MyCinemaUiState(
    val versionText: String = "LumaPlay",
    val activeSubName: String = "",
    val siteCount: Int = 0,
    val historyCount: Int = 0,
    val collectCount: Int = 0,
    val cacheSizeText: String = "0 B",
    val playerSummary: String = "",
    val showLive: Boolean = true
)

interface MyCinemaCallbacks {
    fun onLocalVideo()
    fun onHistory()
    fun onCollect()
    fun onCache()
    fun onLive()
    fun onSubscription()
    fun onSetting()
    fun onAbout()
}

class MyCinemaController(
    composeView: ComposeView,
    private val callbacks: MyCinemaCallbacks
) {
    private val state = mutableStateOf(MyCinemaUiState())

    init {
        composeView.setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
        composeView.setContent {
            CinemaTheme { MyLibrary(state.value, callbacks) }
        }
    }

    fun update(uiState: MyCinemaUiState) {
        state.value = uiState
    }
}

@Composable
private fun MyLibrary(ui: MyCinemaUiState, callbacks: MyCinemaCallbacks) {
    val history = stringResource(R.string.library_history)
    val favorites = stringResource(R.string.library_favorites)
    val downloads = stringResource(R.string.lib39_downloads)
    val about = stringResource(R.string.lib39_about)
    BoxWithConstraints(Modifier.fillMaxSize().background(T.Bg).statusBarsPadding()) {
        val stacked = maxWidth.value / LocalDensity.current.fontScale < 320f
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 10.dp,
                bottom = T.FloatingDockClearance),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween) {
                        LumaBrandMark(showText = !stacked, iconSize = if (stacked) 28.dp else 18.dp)
                        CinemaGlassPill(ui.versionText, callbacks::onAbout,
                            modifier = Modifier.heightIn(min = 48.dp).semantics {
                                contentDescription = about
                                role = Role.Button
                            },
                            backgroundColor = T.SurfaceElevated)
                    }
                    Text(stringResource(R.string.lib39_my_library), Modifier.semantics { heading() },
                        color = T.TextPrimary, fontSize = 24.sp, fontWeight = FontWeight.Black)
                    val subscription = if (ui.activeSubName.isBlank()) stringResource(R.string.lib39_no_sub)
                        else stringResource(R.string.lib39_active_sub, ui.activeSubName)
                    val sites = if (ui.siteCount > 0) pluralStringResource(R.plurals.lib39_sites, ui.siteCount, ui.siteCount) else ""
                    Text(listOf(subscription, sites).filter(String::isNotBlank).joinToString(" · "),
                        color = T.TextSecondary, fontSize = 13.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
            }
            item {
                if (stacked) {
                    // The full-width links replace the three narrow cards when text is large.
                    ActivityLinks(ui, callbacks, history, favorites, downloads)
                } else {
                    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Shortcut(history, ui.historyCount.toString(), callbacks::onHistory, accent = true)
                        Shortcut(favorites, ui.collectCount.toString(), callbacks::onCollect)
                        Shortcut(downloads, ui.cacheSizeText, callbacks::onCache)
                    }
                }
            }
            item {
                Section(stringResource(R.string.lib39_media)) {
                    LibraryLink(CinemaIcons.Movie, T.Accent, stringResource(R.string.welcome_open_local),
                        stringResource(R.string.lib39_local_info), callbacks::onLocalVideo)
                    LibraryLink(CinemaIcons.Subscriptions, T.IconPurple, stringResource(R.string.library_subscriptions),
                        stringResource(R.string.lib39_subscribe_info), callbacks::onSubscription)
                    if (ui.showLive) {
                        LibraryLink(CinemaIcons.LiveTv, T.LiveRed, stringResource(R.string.lib39_live),
                            stringResource(R.string.lib39_live_info), callbacks::onLive)
                    }
                    LibraryLink(Icons.Rounded.Settings, T.IconBlue, stringResource(R.string.lib39_settings),
                        ui.playerSummary, callbacks::onSetting, last = true)
                }
            }
            if (!stacked) item {
                Section(stringResource(R.string.lib39_records)) {
                    ActivityLinks(ui, callbacks, history, favorites, downloads)
                }
            }
            item {
                CinemaGroupCard {
                    LibraryLink(Icons.Rounded.Info, T.IconIndigo, about,
                        ui.versionText + " · AGPL-3.0 · ExoPlayer / IJKPlayer", callbacks::onAbout, last = true)
                }
            }
        }
    }
}

@Composable
private fun Section(label: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, Modifier.padding(start = 4.dp).semantics { heading() }, color = T.TextSecondary,
            fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        content()
    }
}

@Composable
private fun ActivityLinks(ui: MyCinemaUiState, callbacks: MyCinemaCallbacks,
                          history: String, favorites: String, downloads: String) {
    CinemaGroupCard {
        LibraryLink(CinemaIcons.History, T.IconOrange, history,
            pluralStringResource(R.plurals.lib39_entries, ui.historyCount, ui.historyCount), callbacks::onHistory)
        LibraryLink(CinemaIcons.Bookmark, T.IconPink, favorites,
            pluralStringResource(R.plurals.lib39_titles, ui.collectCount, ui.collectCount), callbacks::onCollect)
        LibraryLink(CinemaIcons.DownloadForOffline, T.IconGreen, downloads, ui.cacheSizeText, callbacks::onCache, last = true)
    }
}

@Composable
private fun RowScope.Shortcut(label: String, value: String, onClick: () -> Unit, accent: Boolean = false) {
    Surface(onClick = onClick, modifier = Modifier.weight(1f).fillMaxHeight().semantics { role = Role.Button },
        color = T.Surface, shape = RoundedCornerShape(16.dp), border = BorderStroke(1.dp, T.CardBorder)) {
        Column(Modifier.heightIn(min = 74.dp).padding(horizontal = 10.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.Center) {
            Text(value, color = if (accent) T.Accent else T.TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Text(label, color = T.TextSecondary, fontSize = 12.sp)
        }
    }
}

@Composable
private fun LibraryLink(icon: ImageVector, color: Color, title: String, detail: String,
                        onClick: () -> Unit, last: Boolean = false) {
    Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick)
        .padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(32.dp).background(color, RoundedCornerShape(9.dp)), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = if (color == T.Accent) T.OnGold else Color.White, modifier = Modifier.size(18.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, color = T.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            if (detail.isNotBlank()) Text(detail, color = T.TextSecondary, fontSize = 12.sp)
        }
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = T.TextSecondary, modifier = Modifier.size(18.dp))
    }
    if (!last) HorizontalDivider(Modifier.padding(start = 58.dp, end = 14.dp), thickness = 0.5.dp, color = T.Divider)
}
