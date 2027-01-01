package com.github.tvbox.osc.ui.cinema.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.tvbox.osc.R
import com.github.tvbox.osc.ui.cinema.components.CinemaCircleIconButton
import com.github.tvbox.osc.ui.cinema.components.CinemaGroupCard
import com.github.tvbox.osc.ui.cinema.components.CinemaIcons
import com.github.tvbox.osc.ui.cinema.theme.CinemaTokens

data class SettingChoiceSheetState(
    val title: String,
    val options: List<String>,
    val selectedIndex: Int,
    val note: String?,
    val onSelect: (Int) -> Unit
)

data class SettingCinemaUiState(
    val playerName: String = "",
    val supportsIjk: Boolean = false,
    val ijkCodec: String = "",
    val renderName: String = "",
    val scaleName: String = "",
    val pressSpeed: String = "",
    val backgroundPlayName: String = "",
    val videoPurify: Boolean = true,
    val ijkCachePlay: Boolean = false,
    val homeRecName: String = "",
    val historyNumName: String = "",
    val hideLive: Boolean = false,
    val privateBrowsing: Boolean = false,
    val customLive: Boolean = false,
    val dnsName: String = "",
    val wifiOnlyDownload: Boolean = false,
    val choiceSheet: SettingChoiceSheetState? = null
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingCinemaScreen(
    state: SettingCinemaUiState,
    onBack: () -> Unit,
    onPickPlayer: () -> Unit,
    onPickIjkCodec: () -> Unit,
    onPickRender: () -> Unit,
    onPickScale: () -> Unit,
    onPickSpeed: () -> Unit,
    onPickBackgroundPlay: () -> Unit,
    onToggleVideoPurify: (Boolean) -> Unit,
    onToggleIjkCachePlay: (Boolean) -> Unit,
    onPickHomeRec: () -> Unit,
    onPickHistoryNum: () -> Unit,
    onToggleHideLive: (Boolean) -> Unit,
    onTogglePrivateBrowsing: (Boolean) -> Unit,
    onEditLiveApi: () -> Unit,
    onPickDns: () -> Unit,
    onToggleWifiOnlyDownload: (Boolean) -> Unit,
    onBackup: () -> Unit,
    onClearCache: () -> Unit,
    onDismissChoiceSheet: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(CinemaTokens.Bg)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            CinemaCircleIconButton(
                icon = Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = stringResource(R.string.setting39_back),
                onClick = onBack,
                size = 48.dp,
                containerColor = CinemaTokens.SurfaceElevated,
                modifier = Modifier.focusOutline()
            )
            Text(
                text = stringResource(R.string.setting39_title),
                color = CinemaTokens.TextPrimary,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f).semantics { heading() }
            )
        }

        LazyColumn(
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            item {
                SettingSectionLabel(stringResource(R.string.setting39_playback))
                Spacer(Modifier.height(8.dp))
                CinemaGroupCard {
                    SettingRow(
                        icon = CinemaIcons.PlayCircle,
                        iconBgColor = CinemaTokens.IconPurple,
                        title = stringResource(R.string.setting39_player),
                        trailingText = state.playerName,
                        trailingHighlight = true,
                        onClick = onPickPlayer
                    )
                    if (state.supportsIjk) SettingRow(
                        icon = CinemaIcons.Memory,
                        iconBgColor = CinemaTokens.IconBlue,
                        title = stringResource(R.string.setting39_codec),
                        trailingText = state.ijkCodec,
                        onClick = onPickIjkCodec
                    )
                    SettingRow(
                        icon = CinemaIcons.Tv,
                        iconBgColor = CinemaTokens.IconTeal,
                        title = stringResource(R.string.setting39_render),
                        trailingText = state.renderName,
                        onClick = onPickRender
                    )
                    SettingRow(
                        icon = CinemaIcons.AspectRatio,
                        iconBgColor = CinemaTokens.IconOrange,
                        title = stringResource(R.string.setting39_scale),
                        subtitle = stringResource(R.string.setting39_scale_detail),
                        trailingText = state.scaleName,
                        trailingHighlight = true,
                        onClick = onPickScale
                    )
                    SettingRow(
                        icon = CinemaIcons.FastForward,
                        iconBgColor = CinemaTokens.IconPink,
                        title = stringResource(R.string.setting39_speed),
                        trailingText = state.pressSpeed,
                        onClick = onPickSpeed
                    )
                    SettingRow(
                        icon = CinemaIcons.PictureInPictureAlt,
                        iconBgColor = CinemaTokens.IconIndigo,
                        title = stringResource(R.string.setting39_background),
                        trailingText = state.backgroundPlayName,
                        onClick = onPickBackgroundPlay
                    )
                    SettingRow(
                        icon = CinemaIcons.FilterAlt,
                        iconBgColor = CinemaTokens.IconGreen,
                        title = stringResource(R.string.setting39_purify),
                        subtitle = stringResource(R.string.setting39_purify_detail),
                        checked = state.videoPurify,
                        showDivider = state.supportsIjk,
                        onClick = { onToggleVideoPurify(!state.videoPurify) }
                    )
                    if (state.supportsIjk) SettingRow(
                        icon = CinemaIcons.Cached,
                        iconBgColor = CinemaTokens.IconTeal,
                        title = stringResource(R.string.setting39_ijk_cache),
                        checked = state.ijkCachePlay,
                        showDivider = false,
                        onClick = { onToggleIjkCachePlay(!state.ijkCachePlay) }
                    )
                }
            }

            item {
                SettingSectionLabel(stringResource(R.string.setting39_privacy))
                Spacer(Modifier.height(8.dp))
                CinemaGroupCard {
                    SettingRow(
                        icon = Icons.Rounded.Home,
                        iconBgColor = CinemaTokens.IconBlue,
                        title = stringResource(R.string.setting39_home),
                        trailingText = state.homeRecName,
                        onClick = onPickHomeRec
                    )
                    SettingRow(
                        icon = CinemaIcons.History,
                        iconBgColor = CinemaTokens.IconOrange,
                        title = stringResource(R.string.setting39_history_limit),
                        trailingText = state.historyNumName,
                        onClick = onPickHistoryNum
                    )
                    SettingRow(
                        icon = CinemaIcons.LiveTv,
                        iconBgColor = CinemaTokens.LiveRed,
                        title = stringResource(R.string.setting39_hide_live),
                        subtitle = stringResource(R.string.setting39_hide_live_detail),
                        checked = state.hideLive,
                        onClick = { onToggleHideLive(!state.hideLive) }
                    )
                    SettingRow(
                        icon = CinemaIcons.VisibilityOff,
                        iconBgColor = CinemaTokens.IconIndigo,
                        title = stringResource(R.string.setting39_private),
                        subtitle = stringResource(R.string.setting39_private_detail),
                        checked = state.privateBrowsing,
                        showDivider = false,
                        onClick = { onTogglePrivateBrowsing(!state.privateBrowsing) }
                    )
                }
            }

            item {
                SettingSectionLabel(stringResource(R.string.setting39_network))
                Spacer(Modifier.height(8.dp))
                CinemaGroupCard {
                    if (!state.hideLive) {
                        SettingRow(
                            icon = CinemaIcons.LiveTv,
                            iconBgColor = CinemaTokens.LiveRed,
                            title = stringResource(R.string.setting39_live),
                            subtitle = stringResource(R.string.setting39_live_detail),
                            trailingText = stringResource(if (state.customLive) R.string.setting39_custom else R.string.setting39_follow),
                            trailingHighlight = state.customLive,
                            onClick = onEditLiveApi
                        )
                    }
                    SettingRow(
                        icon = CinemaIcons.Dns,
                        iconBgColor = CinemaTokens.IconPurple,
                        title = stringResource(R.string.setting39_dns),
                        trailingText = state.dnsName,
                        onClick = onPickDns
                    )
                    SettingRow(
                        icon = CinemaIcons.Wifi,
                        iconBgColor = CinemaTokens.IconBlue,
                        title = stringResource(R.string.setting39_wifi),
                        checked = state.wifiOnlyDownload,
                        onClick = { onToggleWifiOnlyDownload(!state.wifiOnlyDownload) }
                    )
                    SettingRow(
                        icon = CinemaIcons.Backup,
                        iconBgColor = CinemaTokens.IconGreen,
                        title = stringResource(R.string.setting39_backup),
                        onClick = onBackup
                    )
                    SettingRow(
                        icon = CinemaIcons.CleaningServices,
                        iconBgColor = CinemaTokens.IconOrange,
                        title = stringResource(R.string.setting39_clear),
                        showDivider = false,
                        onClick = onClearCache
                    )
                }
            }

            item { Spacer(Modifier.height(14.dp)) }
        }
    }

    val sheet = state.choiceSheet
    if (sheet != null) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = onDismissChoiceSheet,
            sheetState = sheetState,
            containerColor = CinemaTokens.Surface,
            contentColor = CinemaTokens.TextPrimary
        ) {
            // 标题、说明和选项一起滚动，横屏或大字号下仍能到达最后一项。
            Column(
                modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                    .padding(horizontal = 18.dp).padding(bottom = 18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = sheet.title,
                    color = CinemaTokens.TextPrimary,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.semantics { heading() }
                )
                sheet.note?.let { Text(it, color = CinemaTokens.TextSecondary, fontSize = 14.sp) }
                Column(
                    modifier = if (sheet.selectedIndex >= 0) Modifier.selectableGroup() else Modifier,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    sheet.options.forEachIndexed { idx, option ->
                        val selected = idx == sheet.selectedIndex
                        val choose = {
                            onDismissChoiceSheet()
                            sheet.onSelect(idx)
                        }
                        val shape = RoundedCornerShape(14.dp)
                        Row(
                            modifier = Modifier.fillMaxWidth().clip(shape)
                                .background(if (selected) CinemaTokens.GoldSoft else CinemaTokens.SurfaceElevated)
                                .border(1.dp, if (selected) CinemaTokens.GoldBorder else CinemaTokens.CardBorder, shape)
                                .focusOutline()
                                .then(
                                    if (sheet.selectedIndex >= 0) Modifier.selectable(
                                        selected = selected, role = Role.RadioButton, onClick = choose
                                    ) else Modifier.clickable(role = Role.Button, onClick = choose)
                                )
                                .heightIn(min = 48.dp).padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = option,
                                color = if (selected) CinemaTokens.Accent else CinemaTokens.TextPrimary,
                                fontSize = 15.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                modifier = Modifier.weight(1f)
                            )
                            if (selected) Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = null,
                                tint = CinemaTokens.Accent,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
                TextButton(onClick = onDismissChoiceSheet, modifier = Modifier.fillMaxWidth().focusOutline()) {
                    Text(stringResource(R.string.setting39_cancel), color = CinemaTokens.TextPrimary)
                }
            }
        }
    }
}

@Composable
private fun Modifier.focusOutline(): Modifier {
    var focused by remember { mutableStateOf(false) }
    return this.onFocusChanged { focused = it.isFocused }
        .then(if (focused) Modifier.border(2.dp, CinemaTokens.Accent, RoundedCornerShape(14.dp)) else Modifier)
}

@Composable
private fun SettingSectionLabel(text: String) {
    Text(
        text = text,
        color = CinemaTokens.TextSecondary,
        fontSize = 13.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(start = 4.dp).semantics { heading() }
    )
}

@Composable
private fun SettingRow(
    icon: ImageVector,
    iconBgColor: Color,
    title: String,
    subtitle: String? = null,
    trailingText: String? = null,
    trailingHighlight: Boolean = false,
    checked: Boolean? = null,
    showDivider: Boolean = true,
    onClick: () -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().focusOutline()
                .then(
                    if (checked == null) Modifier.clickable(role = Role.Button, onClick = onClick)
                    else Modifier.toggleable(value = checked, role = Role.Switch, onValueChange = { onClick() })
                )
                .heightIn(min = 48.dp).padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier.size(32.dp).clip(RoundedCornerShape(9.dp)).background(iconBgColor),
                contentAlignment = Alignment.Center
            ) {
                Icon(imageVector = icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(title, color = CinemaTokens.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                if (!trailingText.isNullOrBlank()) {
                    Text(
                        text = trailingText,
                        color = if (trailingHighlight) CinemaTokens.Accent else CinemaTokens.TextSecondary,
                        fontSize = 14.sp
                    )
                }
                if (!subtitle.isNullOrBlank()) {
                    Text(subtitle, color = CinemaTokens.TextSecondary, fontSize = 13.sp)
                }
            }
            if (checked != null) Switch(
                checked = checked,
                onCheckedChange = null,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = CinemaTokens.OnGold,
                    checkedTrackColor = CinemaTokens.Accent,
                    uncheckedThumbColor = CinemaTokens.TextSecondary,
                    uncheckedTrackColor = CinemaTokens.SurfaceHigher,
                    uncheckedBorderColor = CinemaTokens.CardBorder
                )
            ) else Icon(
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = null,
                tint = CinemaTokens.TextSecondary,
                modifier = Modifier.size(20.dp)
            )
        }
        if (showDivider) {
            HorizontalDivider(
                modifier = Modifier.padding(start = 56.dp, end = 16.dp),
                thickness = 0.5.dp,
                color = CinemaTokens.Divider
            )
        }
    }
}
