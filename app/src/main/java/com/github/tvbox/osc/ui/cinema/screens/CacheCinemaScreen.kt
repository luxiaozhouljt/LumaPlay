package com.github.tvbox.osc.ui.cinema.screens

import android.os.Environment
import android.os.StatFs
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.tvbox.osc.R
import com.github.tvbox.osc.download.DownloadStorage
import com.github.tvbox.osc.ui.adapter.CacheGridAdapter
import com.github.tvbox.osc.ui.cinema.components.CinemaEmptyState
import com.github.tvbox.osc.ui.cinema.components.CinemaIcons
import com.github.tvbox.osc.ui.cinema.components.CinemaPosterImage
import com.github.tvbox.osc.ui.cinema.theme.CinemaTheme
import com.github.tvbox.osc.ui.cinema.theme.CinemaTokens

data class CacheSeriesUi(
    val groupKey: String,
    val name: String,
    val pic: String?,
    val note: String?,
    val sizeText: String?
)

data class CacheCinemaUiState(
    val usedBytes: Long = -1L,
    val items: List<CacheSeriesUi> = emptyList()
)

private data class DeviceStorageInfo(
    val totalBytes: Long,
    val freeBytes: Long
)

private fun readDeviceStorage(): DeviceStorageInfo {
    return try {
        val stat = StatFs(Environment.getDataDirectory().path)
        DeviceStorageInfo(stat.totalBytes, stat.availableBytes)
    } catch (_: Throwable) {
        DeviceStorageInfo(0L, 0L)
    }
}

/**
 * 供 Java 版 CacheFragment 绑定的 Compose 桥接控制器（STRICHKA 风格存储容量条 + 16:9 离线列表）
 */
class CacheCinemaController(
    composeView: ComposeView,
    private val onClickItem: (CacheGridAdapter.Item) -> Unit,
    private val onLongClickItem: (CacheGridAdapter.Item) -> Unit,
    private val onClearAll: () -> Unit
) {
    private val state: MutableState<CacheCinemaUiState> = mutableStateOf(CacheCinemaUiState())

    private fun CacheSeriesUi.toAdapterItem(): CacheGridAdapter.Item = CacheGridAdapter.Item().apply {
        groupKey = this@toAdapterItem.groupKey
        name = this@toAdapterItem.name
        pic = this@toAdapterItem.pic
        note = this@toAdapterItem.note
        sizeText = this@toAdapterItem.sizeText
    }

    init {
        composeView.setViewCompositionStrategy(
            ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed
        )
        composeView.setContent {
            CinemaTheme {
                val ui = state.value
                val deviceStorage = remember(ui.usedBytes, ui.items.size) { readDeviceStorage() }

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(CinemaTokens.Bg)
                ) {
                    DownloadsHeader(ui.items.size, onClearAll)

                    LazyColumn(
                        contentPadding = PaddingValues(
                            start = 16.dp,
                            end = 16.dp,
                            top = 4.dp,
                            bottom = CinemaTokens.FloatingDockClearance
                        ),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        // STRICHKA 风格本机存储容量可视化条
                        item {
                            StorageSummaryCard(
                                appUsedBytes = ui.usedBytes,
                                deviceStorage = deviceStorage
                            )
                        }

                        if (ui.items.isEmpty()) {
                            item {
                                CinemaEmptyState(
                                    icon = CinemaIcons.DownloadDone,
                                    title = stringResource(R.string.offline39_empty),
                                    subtitle = stringResource(R.string.offline39_empty_hint)
                                )
                            }
                        } else {
                            item {
                                Text(
                                    text = stringResource(R.string.offline39_list),
                                    color = CinemaTokens.TextPrimary,
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(top = 6.dp).semantics { heading() }
                                )
                            }
                            itemsIndexed(
                                ui.items,
                                key = { index, item -> "${index}_${item.groupKey.ifEmpty { item.name }}" }
                            ) { _, item ->
                                CacheSeriesRowCard(
                                    item = item,
                                    onClick = { onClickItem(item.toAdapterItem()) },
                                    onLongClick = { onLongClickItem(item.toAdapterItem()) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    fun updateItems(items: List<CacheGridAdapter.Item>) {
        // 转为不可变 data class 快照，保证二段渲染回填 sizeText 后 Compose 必定触发重组
        val snapshots = items.map { item ->
            CacheSeriesUi(
                groupKey = item.groupKey.orEmpty(),
                name = item.name.orEmpty(),
                pic = item.pic,
                note = item.note,
                sizeText = item.sizeText
            )
        }
        state.value = state.value.copy(items = snapshots)
    }

    fun updateStorageStats(usedBytes: Long) {
        state.value = state.value.copy(usedBytes = usedBytes.coerceAtLeast(0L))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DownloadsHeader(count: Int, onClearAll: () -> Unit) {
    Column(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp)) {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = stringResource(R.string.offline39_title),
                color = CinemaTokens.TextPrimary,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(vertical = 8.dp).semantics { heading() }
            )
            if (count > 0) {
                TextButton(
                    onClick = onClearAll,
                    modifier = Modifier.heightIn(min = 48.dp).background(CinemaTokens.SurfaceElevated, CircleShape)
                ) {
                    Icon(CinemaIcons.DeleteOutline, contentDescription = null, tint = CinemaTokens.TextPrimary)
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.offline39_clear), color = CinemaTokens.TextPrimary)
                }
            }
        }
        if (count > 0) Text(
            text = pluralStringResource(R.plurals.offline39_count, count, count),
            color = CinemaTokens.TextSecondary,
            fontSize = 13.sp
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StorageSummaryCard(
    appUsedBytes: Long,
    deviceStorage: DeviceStorageInfo
) {
    val total = deviceStorage.totalBytes.coerceAtLeast(1L)
    val free = deviceStorage.freeBytes.coerceIn(0L, total)
    val otherUsed = (total - free - appUsedBytes.coerceAtLeast(0L)).coerceAtLeast(0L)
    val appFraction = if (appUsedBytes > 0L) (appUsedBytes.toFloat() / total.toFloat()).coerceIn(0.03f, 0.90f) else 0f
    val otherFraction = (otherUsed.toFloat() / total.toFloat()).coerceIn(0f, 1f - appFraction)
    val appDisplay = if (appUsedBytes >= 0L) DownloadStorage.formatSize(appUsedBytes)
    else stringResource(R.string.offline39_pending)

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = CinemaTokens.Surface,
        border = BorderStroke(1.dp, CinemaTokens.CardBorder)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = stringResource(R.string.offline39_storage),
                    color = CinemaTokens.TextPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold
                )
                if (deviceStorage.totalBytes > 0L) {
                    Text(
                        text = stringResource(R.string.offline39_free, DownloadStorage.formatSize(free), DownloadStorage.formatSize(total)),
                        color = CinemaTokens.TextSecondary,
                        fontSize = 13.sp
                    )
                }
            }

            // 分段存储条：#F1F667 (LumaPlay) + #4A4A52 (其他) + #232328 (可用)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(CircleShape)
                    .background(CinemaTokens.SurfaceHigher)
            ) {
                if (appFraction > 0f) {
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .weight(appFraction)
                            .background(CinemaTokens.Accent)
                    )
                }
                if (otherFraction > 0.005f) {
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .weight(otherFraction)
                            .background(Color(0xFF52525B))
                    )
                }
                val remain = (1f - appFraction - otherFraction).coerceAtLeast(0.001f)
                Spacer(modifier = Modifier.weight(remain))
            }

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                StorageLegendItem(color = CinemaTokens.Accent, text = stringResource(R.string.offline39_app_size, appDisplay))
                StorageLegendItem(color = Color(0xFF52525B), text = stringResource(R.string.offline39_other))
                StorageLegendItem(color = CinemaTokens.SurfaceHigher, text = stringResource(R.string.offline39_available))
            }
        }
    }
}

@Composable
private fun StorageLegendItem(color: Color, text: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(color)
        )
        Text(
            text = text,
            color = CinemaTokens.TextSecondary,
            fontSize = 13.sp
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CacheSeriesRowCard(
    item: CacheSeriesUi,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = CinemaTokens.Surface,
        border = BorderStroke(1.dp, CinemaTokens.CardBorder),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .combinedClickable(
                role = Role.Button,
                onClickLabel = stringResource(R.string.offline39_open),
                onLongClickLabel = stringResource(R.string.offline39_remove, item.name),
                onClick = onClick,
                onLongClick = onLongClick
            )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .width(if (LocalDensity.current.fontScale > 1.2f) 64.dp else 98.dp)
                    .height(if (LocalDensity.current.fontScale > 1.2f) 42.dp else 60.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .border(0.75.dp, CinemaTokens.CardBorder, RoundedCornerShape(10.dp))
                    .background(CinemaTokens.SurfaceElevated)
            ) {
                CinemaPosterImage(
                    url = item.pic,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    targetWidth = 360,
                    targetHeight = 220,
                    modifier = Modifier.fillMaxSize()
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = item.name,
                    color = CinemaTokens.TextPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold
                )
                val sub = listOfNotNull(
                    item.note?.takeIf { it.isNotBlank() },
                    item.sizeText?.takeIf { it.isNotBlank() }
                ).joinToString(" · ")
                if (sub.isNotBlank()) {
                    Text(
                        text = sub,
                        color = CinemaTokens.TextSecondary,
                        fontSize = 13.sp
                    )
                }
            }

            IconButton(onClick = onLongClick, modifier = Modifier.size(48.dp)) {
                Icon(
                    imageVector = CinemaIcons.DeleteOutline,
                    contentDescription = stringResource(R.string.offline39_remove, item.name),
                    tint = CinemaTokens.TextSecondary,
                    modifier = Modifier.size(22.dp)
                )
            }
        }
    }
}
