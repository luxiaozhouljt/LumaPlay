package com.github.tvbox.osc.ui.cinema.screens

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.tvbox.osc.R
import com.github.tvbox.osc.ui.cinema.theme.CinemaTheme
import com.github.tvbox.osc.ui.cinema.theme.CinemaTokens as T
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException

private enum class AboutDocument(@StringRes val title: Int, val file: String) {
    PROJECT(R.string.about40_project, "AGPL-3.0.txt"),
    COMMONS_LICENSE(R.string.about40_commons_license, "commons-lang3-LICENSE.txt"),
    COMMONS_NOTICE(R.string.about40_commons_notice, "commons-lang3-NOTICE.txt"),
    BROTLI(R.string.about40_brotli_license, "brotli-LICENSE.txt")
}

object AboutCinemaBinder {
    @JvmStatic
    fun bind(composeView: ComposeView, versionName: String, onBack: Runnable) {
        composeView.setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
        composeView.setContent {
            CinemaTheme {
                AboutScreen(versionName) { onBack.run() }
            }
        }
    }
}

@Composable
private fun AboutScreen(versionName: String, onBack: () -> Unit) {
    var selected by rememberSaveable { mutableStateOf<AboutDocument?>(null) }
    val aboutScroll = rememberLazyListState()
    val document = selected
    val title = stringResource(document?.title ?: R.string.about40_title)
    BackHandler(enabled = document != null) { selected = null }

    Box(Modifier.fillMaxSize().background(T.Bg)
        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top)),
        contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 680.dp).fillMaxSize().semantics { paneTitle = title }) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { if (document == null) onBack() else selected = null }) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.about40_back),
                        tint = T.TextPrimary)
                }
                Text(title, Modifier.weight(1f).semantics { heading() },
                    color = T.TextPrimary, fontSize = 19.sp, lineHeight = 24.sp, fontWeight = FontWeight.Bold)
            }
            if (document == null) {
                AboutDetails(versionName, aboutScroll) { selected = it }
            } else {
                DocumentReader(document)
            }
        }
    }
}

@Composable
private fun AboutDetails(version: String, scroll: LazyListState, open: (AboutDocument) -> Unit) {
    LazyColumn(state = scroll, modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item {
            Column(Modifier.fillMaxWidth().background(T.Surface, RoundedCornerShape(20.dp)).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Image(painterResource(R.drawable.ic_lumaplay_foreground), null,
                        Modifier.size(60.dp).clip(RoundedCornerShape(16.dp)).background(T.Accent))
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.about40_version, version), color = T.TextPrimary,
                            fontSize = 21.sp, lineHeight = 27.sp, fontWeight = FontWeight.Bold)
                        if (version.contains("-rc")) {
                            Text(stringResource(R.string.about40_candidate), color = T.GoldBright,
                                fontSize = 15.sp, lineHeight = 21.sp)
                        }
                    }
                }
                Button(onClick = { open(AboutDocument.PROJECT) },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.about40_project), color = T.OnGold,
                        fontSize = 16.sp, lineHeight = 22.sp, textAlign = TextAlign.Center)
                }
                Text(stringResource(R.string.about40_intro), color = T.TextSecondary,
                    fontSize = 15.sp, lineHeight = 23.sp)
            }
        }
        item {
            Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(R.string.about40_third_party), Modifier.semantics { heading() },
                    style = MaterialTheme.typography.titleLarge)
                Text(stringResource(R.string.about40_scope), color = T.TextSecondary,
                    fontSize = 15.sp, lineHeight = 23.sp)
                for (document in AboutDocument.values().filterNot { it == AboutDocument.PROJECT }) {
                    OutlinedButton(onClick = { open(document) },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                        Text(stringResource(document.title), color = T.GoldBright, fontSize = 15.sp,
                            lineHeight = 22.sp, textAlign = TextAlign.Center)
                    }
                }
            }
        }
        item {
            Column(Modifier.fillMaxWidth().background(T.Surface, RoundedCornerShape(18.dp)).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.about40_credits_title), Modifier.semantics { heading() },
                    style = MaterialTheme.typography.titleLarge)
                stringArrayResource(R.array.about40_credits).forEach { credit ->
                    Text(credit, color = T.TextSecondary, fontSize = 15.sp, lineHeight = 22.sp)
                }
            }
        }
    }
}

@Composable
private fun DocumentReader(document: AboutDocument) {
    val assets = LocalContext.current.assets
    val content by produceState<List<String>?>(null, document) {
        value = withContext(Dispatchers.IO) {
            try {
                assets.open("licenses/" + document.file).bufferedReader().use { reader ->
                    val text = reader.lineSequence().joinToString("\n") { it.trim() }.trim()
                    val title = text.substringBefore('\n')
                    val body = text.substringAfter('\n', "").trim()
                    (listOf(title) + body.split(Regex("\n{2,}"))).filter { it.isNotBlank() }
                }
            } catch (_: IOException) {
                emptyList()
            }
        }
    }
    val paragraphs = content.orEmpty()
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        if (paragraphs.isEmpty()) {
            item {
                Text(stringResource(if (content == null) R.string.about40_loading else R.string.about40_unavailable),
                    color = T.TextPrimary, fontSize = 16.sp, lineHeight = 24.sp)
            }
        }
        itemsIndexed(paragraphs) { index, paragraph ->
            if (index == 0) {
                Text(paragraph, Modifier.semantics { heading() }, color = T.GoldBright,
                    fontSize = 17.sp, lineHeight = 24.sp, fontWeight = FontWeight.Bold)
            } else {
                Text(paragraph, color = T.TextPrimary, fontSize = 16.sp, lineHeight = 25.sp)
            }
        }
    }
}
