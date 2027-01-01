package com.github.tvbox.osc.ui.cinema.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.tvbox.osc.R
import com.github.tvbox.osc.ui.activity.LocalVideoPin
import com.github.tvbox.osc.ui.cinema.components.CinemaIcons
import com.github.tvbox.osc.ui.cinema.components.LumaBrandMark
import com.github.tvbox.osc.ui.cinema.theme.CinemaTokens
import com.github.tvbox.osc.util.Utils
import kotlin.random.Random

@Composable
internal fun WelcomeScreen(
    onOpenLocalVideo: () -> Unit,
    onOpenSubscriptions: () -> Unit,
    onPlaySample: () -> Unit,
    showLive: Boolean,
    pin: LocalVideoPin.Item? = null,
    onPlayPin: () -> Unit = {},
    onRemovePin: () -> Unit = {}
) {
    var help by rememberSaveable { mutableStateOf(false) }
    Column(
        Modifier.fillMaxSize().statusBarsPadding()
            .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            LumaBrandMark(Modifier.weight(1f), iconSize = 22.dp)
            IconButton(onClick = { help = true }) {
                Icon(CinemaIcons.HelpOutline, stringResource(R.string.welcome_help), tint = CinemaTokens.TextPrimary)
            }
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            val wide = maxWidth >= 560.dp && maxWidth > maxHeight
            val compact = maxHeight < 540.dp || LocalDensity.current.fontScale > 1.3f
            val room = (maxHeight - CinemaTokens.FloatingDockClearance).coerceAtLeast(120.dp)
            val inset = if (maxWidth < 350.dp) 16.dp else 24.dp
            val heroHeight = minOf(maxWidth / 1.62f, 290.dp, room * when {
                pin != null -> if (compact) .18f else .27f
                compact -> .30f
                else -> .43f
            })
            Column(
                Modifier.widthIn(max = if (wide) 960.dp else 520.dp).fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(bottom = CinemaTokens.FloatingDockClearance),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                if (wide) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = inset),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(24.dp)
                    ) {
                        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                            if (pin == null) {
                                Moonlight(Modifier.fillMaxWidth().height(minOf(room * .48f, 240.dp)))
                                WelcomeTitle(compact)
                            } else {
                                LocalPinCard(pin, onPlayPin, onRemovePin)
                            }
                        }
                        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                            if (pin != null) {
                                Moonlight(Modifier.fillMaxWidth().height(minOf(room * .38f, 180.dp)))
                            }
                            WelcomeActions(onOpenLocalVideo, onOpenSubscriptions, onPlaySample, primary = pin == null)
                        }
                    }
                } else {
                    Moonlight(Modifier.fillMaxWidth().height(heroHeight))
                    Column(
                        Modifier.widthIn(max = 460.dp).fillMaxWidth().padding(horizontal = inset),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        if (pin == null) {
                            WelcomeTitle(compact)
                            Spacer(Modifier.height(if (compact) 20.dp else 28.dp))
                        } else {
                            LocalPinCard(pin, onPlayPin, onRemovePin)
                            Spacer(Modifier.height(16.dp))
                        }
                        WelcomeActions(onOpenLocalVideo, onOpenSubscriptions, onPlaySample, primary = pin == null)
                    }
                }
            }
        }
    }
    if (help) WelcomeHelp(showLive) { help = false }
}

@Composable
private fun WelcomeTitle(compact: Boolean) {
    Text(
        stringResource(R.string.welcome_title), modifier = Modifier.semantics { heading() },
        fontSize = if (compact) 23.sp else 28.sp, lineHeight = if (compact) 30.sp else 38.sp,
        fontWeight = FontWeight.Bold, color = CinemaTokens.TextPrimary, textAlign = TextAlign.Center
    )
    Spacer(Modifier.height(6.dp))
    Text(
        stringResource(R.string.welcome_subtitle), fontSize = 14.sp, lineHeight = 22.sp,
        color = CinemaTokens.TextSecondary, textAlign = TextAlign.Center
    )
}

@Composable
private fun WelcomeActions(onLocal: () -> Unit, onSubscribe: () -> Unit, onPlaySample: () -> Unit, primary: Boolean) {
    WelcomeAction(stringResource(R.string.welcome_open_local),
        if (primary) Icons.Rounded.PlayArrow else CinemaIcons.Movie, onLocal, primary)
    Spacer(Modifier.height(12.dp))
    WelcomeAction(stringResource(R.string.welcome_add_subscription),
        CinemaIcons.Subscriptions, onSubscribe, primary = false)
    if (primary) {
        Spacer(Modifier.height(4.dp))
        TextButton(onClick = onPlaySample, modifier = Modifier.heightIn(min = 48.dp)) {
            Icon(Icons.Rounded.PlayArrow, null, Modifier.size(19.dp), tint = CinemaTokens.Accent)
            Spacer(Modifier.width(6.dp))
            Text(stringResource(R.string.welcome_sample), color = CinemaTokens.Accent, textAlign = TextAlign.Center)
        }
    }
}

@Composable
private fun WelcomeAction(label: String, icon: ImageVector, onClick: () -> Unit, primary: Boolean) {
    Button(
        onClick = onClick, modifier = Modifier.fillMaxWidth().heightIn(min = if (primary) 54.dp else 52.dp),
        shape = RoundedCornerShape(16.dp),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
        border = if (primary) null else BorderStroke(1.dp, CinemaTokens.GlassBorder),
        colors = ButtonDefaults.buttonColors(
            containerColor = if (primary) CinemaTokens.Accent else CinemaTokens.Surface,
            contentColor = if (primary) CinemaTokens.OnGold else CinemaTokens.TextPrimary
        )
    ) {
        Icon(icon, null, Modifier.size(22.dp))
        Spacer(Modifier.width(8.dp))
        Text(
            label, modifier = Modifier.weight(1f, fill = false), textAlign = TextAlign.Center,
            fontSize = 16.sp, lineHeight = 23.sp,
            fontWeight = if (primary) FontWeight.Bold else FontWeight.SemiBold
        )
    }
}

@Composable
internal fun LocalPinCard(
    pin: LocalVideoPin.Item,
    onPlayPin: () -> Unit,
    onRemovePin: () -> Unit
) {
    val duration = pin.durationMs.coerceAtLeast(0L)
    val position = pin.positionMs.coerceAtLeast(0L).let { if (duration > 0L) minOf(it, duration) else it }
    val label = when {
        pin.unavailable -> R.string.welcome_choose_another
        position == 0L || (duration > 0L && position >= duration) -> R.string.welcome_play_from_start
        else -> R.string.welcome_continue
    }
    Surface(
        modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp),
        color = CinemaTokens.Surface, border = BorderStroke(1.dp, CinemaTokens.GlassBorder)
    ) {
        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 16.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Icon(CinemaIcons.PushPin, null, Modifier.size(16.dp), tint = CinemaTokens.Accent)
                Spacer(Modifier.width(6.dp))
                Text(
                    stringResource(R.string.welcome_pinned), modifier = Modifier.weight(1f), color = CinemaTokens.Accent,
                    fontWeight = FontWeight.SemiBold, fontSize = 13.sp, lineHeight = 19.sp
                )
                TextButton(
                    onClick = onRemovePin, modifier = Modifier.heightIn(min = 48.dp),
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp)
                ) {
                    Text(stringResource(R.string.welcome_unpin), color = CinemaTokens.TextSecondary,
                        fontSize = 14.sp, lineHeight = 20.sp)
                }
            }
            Text(
                if (pin.title.isBlank()) stringResource(R.string.welcome_local_video) else pin.title,
                modifier = Modifier.semantics { heading() },
                fontWeight = FontWeight.Bold, fontSize = 20.sp, lineHeight = 27.sp,
                color = CinemaTokens.TextPrimary, maxLines = 2, overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(8.dp))
            if (pin.unavailable) {
                Text(stringResource(R.string.welcome_unavailable), fontSize = 14.sp, lineHeight = 21.sp,
                    color = CinemaTokens.GoldBright)
            } else {
                val elapsed = Utils.stringForTime(position)
                val time = if (duration > 0L) {
                    stringResource(R.string.welcome_progress, elapsed, Utils.stringForTime(duration))
                } else {
                    stringResource(R.string.welcome_elapsed, elapsed)
                }
                Text(time, fontSize = 14.sp, lineHeight = 21.sp, color = CinemaTokens.TextSecondary)
                if (duration > 0L) {
                    Spacer(Modifier.height(9.dp))
                    Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp))
                        .background(CinemaTokens.SurfacePill)) {
                        Box(Modifier.fillMaxHeight().fillMaxWidth(position.toFloat() / duration)
                            .background(CinemaTokens.Accent))
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            WelcomeAction(stringResource(label), if (pin.unavailable) CinemaIcons.Movie else Icons.Rounded.PlayArrow,
                onPlayPin, primary = true)
        }
    }
}

@Composable
private fun WelcomeHelp(showLive: Boolean, onClose: () -> Unit) {
    AlertDialog(
        onDismissRequest = onClose, containerColor = CinemaTokens.SurfaceElevated,
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(R.string.welcome_help_title), style = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.semantics { heading() })
                Text(stringResource(R.string.welcome_local_video),
                    color = CinemaTokens.Accent, fontWeight = FontWeight.Bold)
                Text(stringResource(R.string.welcome_help_local))
                Text(stringResource(R.string.welcome_help_pin_title),
                    color = CinemaTokens.Accent, fontWeight = FontWeight.Bold)
                Text(stringResource(R.string.welcome_help_pin))
                Text(stringResource(R.string.welcome_help_sources_title),
                    color = CinemaTokens.Accent, fontWeight = FontWeight.Bold)
                Text(stringResource(R.string.welcome_help_sources))
                if (showLive) {
                    Text(stringResource(R.string.welcome_help_live),
                        color = CinemaTokens.Accent, fontWeight = FontWeight.Bold)
                    Text(stringResource(R.string.welcome_help_live_body))
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.welcome_help_close)) } }
    )
}

// 画面按可用宽度绘制，不需要网络海报或位图资源。
@Composable
private fun Moonlight(modifier: Modifier) {
    Canvas(modifier.clipToBounds()) {
        val w = size.width
        val h = size.height
        val moon = Offset(w * .51f, h * .40f)
        val radius = h * .18f
        val horizon = h * .65f
        val random = Random(47)
        drawCircle(
            Brush.radialGradient(listOf(Color(0x808C9039), Color(0x55344438), Color.Transparent),
                center = moon, radius = w * .43f), radius = w * .43f, center = moon
        )
        repeat(78) {
            val x = w * (.09f + random.nextFloat() * .82f)
            val y = h * (.05f + random.nextFloat() * .5f)
            drawCircle(Color.White.copy(alpha = .16f + random.nextFloat() * .55f),
                (.4f + random.nextFloat() * .5f).dp.toPx(), Offset(x, y))
        }
        val streak = Offset(w * .26f, h * .26f)
        val tail = Offset(w * .37f, h * .13f)
        drawLine(Brush.linearGradient(listOf(CinemaTokens.GoldBright, Color.Transparent), streak, tail),
            streak, tail, .7.dp.toPx())
        drawCircle(CinemaTokens.GoldBright, .85.dp.toPx(), streak)
        drawCircle(Brush.verticalGradient(listOf(Color(0xFFFFFDCB), CinemaTokens.Accent),
            moon.y - radius, moon.y + radius), radius, moon)
        fun ridge(color: Color, vararg points: Float) {
            val path = Path().apply {
                moveTo(0f, horizon)
                lineTo(0f, points[1] * h)
                for (i in 2 until points.size step 2) {
                    val x = points[i - 2]
                    val y = points[i - 1]
                    val span = points[i] - x
                    val steps = (span * 180).toInt().coerceAtLeast(1)
                    for (j in 1..steps) {
                        val t = j.toFloat() / steps
                        val tree = if (color == CinemaTokens.Bg) .026f else .009f
                        val edge = y + (points[i + 1] - y) * t - tree * random.nextFloat()
                        lineTo((x + span * t) * w, edge * h)
                    }
                }
                lineTo(w, horizon)
                close()
            }
            drawPath(path, color)
        }
        ridge(Color(0xFF575B3B), 0f,.55f, .34f,.47f, .4f,.51f, .45f,.48f, .54f,.57f,
            .65f,.49f, .68f,.5f, .76f,.4f, .8f,.42f, 1f,.37f)
        ridge(Color(0xFF28362F), 0f,.28f, .16f,.36f, .22f,.34f, .31f,.47f, .36f,.48f,
            .49f,.6f, .57f,.61f, .69f,.55f, .78f,.48f, .83f,.51f, .95f,.36f, 1f,.3f)
        ridge(CinemaTokens.Bg, 0f,.3f, .18f,.48f, .25f,.5f, .33f,.58f, .48f,.65f,
            .6f,.65f, .73f,.61f, .94f,.45f, 1f,.4f)
        drawRect(
            Brush.verticalGradient(listOf(Color(0xFF1B241F), CinemaTokens.Bg), horizon, h * .95f),
            topLeft = Offset(0f, horizon), size = Size(w, h - horizon)
        )
        repeat(58) {
            val t = random.nextFloat()
            val x = random.nextFloat() * w
            val y = horizon + t * h * .25f
            drawLine(CinemaTokens.GoldBright.copy(alpha = (1f - t) * .14f),
                Offset(x, y), Offset(x + radius * random.nextFloat(), y), .5.dp.toPx())
        }
        repeat(105) {
            val t = random.nextFloat()
            val center = moon.x + (random.nextFloat() - .5f) * radius * (1f + t)
            val length = radius * (.07f + random.nextFloat() * .64f)
            val y = horizon + h * t * .26f
            drawLine(CinemaTokens.Accent.copy(alpha = (1f - t) * .7f),
                Offset(center - length / 2, y), Offset(center + length / 2, y), .65.dp.toPx())
        }
        drawRect(Brush.horizontalGradient(0f to CinemaTokens.Bg, .28f to Color.Transparent,
            .72f to Color.Transparent, 1f to CinemaTokens.Bg))
        drawRect(Brush.verticalGradient(0f to CinemaTokens.Bg, .16f to Color.Transparent,
            .82f to Color.Transparent, 1f to CinemaTokens.Bg))
    }
}
