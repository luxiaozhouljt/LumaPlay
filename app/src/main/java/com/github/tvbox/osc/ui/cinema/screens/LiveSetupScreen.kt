package com.github.tvbox.osc.ui.cinema.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.tvbox.osc.R
import com.github.tvbox.osc.ui.cinema.components.CinemaIcons
import com.github.tvbox.osc.ui.cinema.components.LumaBrandMark
import com.github.tvbox.osc.ui.cinema.theme.CinemaTokens as T
import okhttp3.HttpUrl
import kotlin.math.sin

@Composable
internal fun LiveSetupScreen(
    loading: Boolean, error: Int, retry: (() -> Unit)?, openFile: () -> Unit, submit: (String) -> Unit
) {
    var editing by remember { mutableStateOf(false) }
    var address by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize().background(T.Bg).statusBarsPadding()
        .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
        .padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth().padding(vertical = 16.dp)) { LumaBrandMark(Modifier.weight(1f), iconSize = 22.dp) }
        Column(Modifier.weight(1f).widthIn(max = 450.dp).fillMaxWidth()
            .verticalScroll(rememberScrollState()).padding(bottom = T.FloatingDockClearance),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) content@{
            if (loading) {
                CircularProgressIndicator(color = T.Accent)
                Spacer(Modifier.height(20.dp))
                Text(stringResource(R.string.live_loading), color = T.TextPrimary)
                return@content
            }
            Box(Modifier.fillMaxWidth().height(158.dp), contentAlignment = Alignment.Center) {
                BroadcastSignal()
                Icon(if (error != 0) CinemaIcons.ErrorOutline else CinemaIcons.LiveTv, null,
                    modifier = Modifier.size(46.dp), tint = T.Accent)
            }
            Text(stringResource(if (error == 0) R.string.live_start else R.string.live_fail_title),
                Modifier.semantics { heading() }, color = T.TextPrimary, fontSize = 28.sp,
                lineHeight = 34.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            Spacer(Modifier.height(12.dp))
            Text(stringResource(if (error == 0) R.string.live_explain else error),
                color = T.TextSecondary, fontSize = 15.sp, lineHeight = 22.sp, textAlign = TextAlign.Center)
            Spacer(Modifier.height(28.dp))
            val action = Modifier.fillMaxWidth().heightIn(min = 56.dp)
            val shape = RoundedCornerShape(16.dp)
            Button(onClick = retry ?: openFile, modifier = action, shape = shape,
                colors = ButtonDefaults.buttonColors(containerColor = T.Accent, contentColor = T.OnGold)) {
                Text(stringResource(if (retry == null) R.string.live_file_action else R.string.live_try_again),
                    fontWeight = FontWeight.Bold, fontSize = 16.sp)
            }
            Spacer(Modifier.height(12.dp))
            OutlinedButton(onClick = { editing = true }, modifier = action, shape = shape,
                border = BorderStroke(1.dp, T.GlassBorder)) {
                Text(stringResource(R.string.live_url_action), color = T.TextPrimary, fontSize = 16.sp)
            }
            if (retry != null) TextButton(onClick = openFile) { Text(stringResource(R.string.live_file_action)) }
        }
    }
    if (editing) {
        var invalid by remember { mutableStateOf(false) }
        AlertDialog(onDismissRequest = { editing = false }, containerColor = T.SurfaceElevated,
            title = { Text(stringResource(R.string.live_url_action)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(stringResource(R.string.live_large_note), color = T.TextSecondary)
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(address, { address = it; invalid = false }, singleLine = true,
                        label = { Text(stringResource(R.string.live_url_field)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                        isError = invalid, supportingText = {
                            if (invalid) Text(stringResource(R.string.live_url_invalid))
                        })
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val url = address.trim()
                    invalid = !url.matches(Regex("(?i)https?://[^\\s/]+.*")) || HttpUrl.parse(url) == null
                    if (!invalid) {
                        editing = false
                        submit(url)
                    }
                }) { Text(stringResource(R.string.live_add_action)) }
            },
            dismissButton = { TextButton(onClick = { editing = false }) { Text(stringResource(R.string.live_cancel_action)) } }
        )
    }
}

@Composable
private fun BroadcastSignal() {
    Canvas(Modifier.fillMaxSize()) {
        val radius = size.minDimension * .46f
        drawCircle(Brush.radialGradient(listOf(T.Accent.copy(alpha = .16f), T.Bg), center, radius), radius)
        for (i in 1..3) {
            drawCircle(T.Accent.copy(alpha = .32f / i), radius * (.35f + .2f * i), style = Stroke(1.dp.toPx()))
        }
        for (side in listOf(-1, 1)) {
            for (i in 1..18) {
                val x = center.x + side * (radius + (center.x - radius) * i / 19f)
                val h = (3f + 12f * (1 + sin(i * 1.31f))) * density * (1f - i / 21f)
                drawLine(T.Accent.copy(alpha = .75f - .032f * i), Offset(x, center.y-h), Offset(x, center.y+h),
                    2.dp.toPx(), StrokeCap.Round)
            }
        }
    }
}
