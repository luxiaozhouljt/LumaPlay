package com.github.tvbox.osc.ui.cinema.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.tvbox.osc.R
import com.github.tvbox.osc.api.LocalSubscription
import com.github.tvbox.osc.api.SubscriptionImport
import com.github.tvbox.osc.bean.Subscription
import com.github.tvbox.osc.ui.cinema.components.CinemaEmptyState
import com.github.tvbox.osc.ui.cinema.components.CinemaIcons
import com.github.tvbox.osc.ui.cinema.theme.CinemaTokens as T

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SubscriptionCinemaScreen(
    subscriptions: List<Subscription>,
    onBack: () -> Unit,
    onShowTip: () -> Unit,
    onAdd: () -> Unit,
    onSelect: (Int) -> Unit,
    onTogglePin: (Int) -> Unit,
    onRename: (Int, String) -> Unit,
    onCopy: (Int) -> Unit,
    onDelete: (Int) -> Unit
) {
    var rename by remember(subscriptions) { mutableStateOf<Int?>(null) }
    Column(Modifier.fillMaxSize().background(T.Bg).statusBarsPadding()
        .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.sub39_back), tint = T.TextPrimary)
            }
            Text(stringResource(R.string.sub39_title), modifier = Modifier.weight(1f).semantics { heading() },
                color = T.TextPrimary, fontSize = 20.sp, lineHeight = 25.sp, fontWeight = FontWeight.Bold,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            IconButton(onClick = onShowTip) {
                Icon(CinemaIcons.HelpOutline, stringResource(R.string.sub39_help), tint = T.TextPrimary)
            }
            FilledIconButton(onClick = onAdd) {
                Icon(Icons.Rounded.Add, stringResource(R.string.sub39_add))
            }
        }
        if (subscriptions.isEmpty()) {
            CinemaEmptyState(
                icon = CinemaIcons.Subscriptions,
                title = stringResource(R.string.sub39_empty),
                subtitle = stringResource(R.string.sub39_empty_hint),
                actionLabel = stringResource(R.string.sub39_add_subscription),
                onAction = onAdd,
                modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            )
        } else {
            LazyColumn(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                item {
                    Text(stringResource(R.string.sub39_choose), color = T.TextSecondary,
                        fontSize = 14.sp, lineHeight = 20.sp)
                }
                itemsIndexed(subscriptions) { index, sub ->
                    val checked = sub.isChecked
                    val url = sub.url.orEmpty()
                    val address = SubscriptionImport.displayAddress(url) ?: stringResource(
                        if (LocalSubscription.isCopy(url)) R.string.sub39_local_copy else R.string.sub39_legacy
                    )
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = if (checked) T.GoldSoft else T.Surface,
                        border = BorderStroke(1.dp, if (checked) T.GoldBorder else T.CardBorder)
                    ) {
                        Column(Modifier.fillMaxWidth()) {
                            Row(
                                Modifier.fillMaxWidth().selectable(checked, role = Role.RadioButton) {
                                    onSelect(index)
                                }.padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(if (checked) Icons.Rounded.CheckCircle else CinemaIcons.RadioButtonUnchecked,
                                    null, Modifier.size(22.dp), tint = if (checked) T.Gold else T.TextSecondary)
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(sub.name.orEmpty(), color = if (checked) T.GoldBright else T.TextPrimary,
                                            fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold,
                                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                                        if (checked) Text(stringResource(R.string.sub39_current), color = T.Positive,
                                            fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                        if (sub.isTop) Text(stringResource(R.string.sub39_pinned), color = T.GoldBright,
                                            fontSize = 13.sp)
                                    }
                                    Text(address, color = T.TextSecondary, fontSize = 13.sp, lineHeight = 18.sp,
                                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            FlowRow(
                                Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                SubMiniAction(CinemaIcons.PushPin,
                                    stringResource(if (sub.isTop) R.string.sub39_unpin else R.string.sub39_pin)
                                ) { onTogglePin(index) }
                                SubMiniAction(Icons.Rounded.Edit, stringResource(R.string.sub39_rename)) { rename = index }
                                if (SubscriptionImport.canCopy(url)) {
                                    SubMiniAction(CinemaIcons.ContentCopy, stringResource(R.string.sub39_copy)) { onCopy(index) }
                                }
                                SubMiniAction(CinemaIcons.DeleteOutline, stringResource(R.string.sub39_delete),
                                    danger = true) { onDelete(index) }
                            }
                        }
                    }
                }
            }
        }
    }
    rename?.let { index ->
        RenameDialog(subscriptions[index].name.orEmpty(), onCancel = { rename = null }) { name ->
            rename = null
            onRename(index, name)
        }
    }
}

@Composable
private fun RenameDialog(initial: String, onCancel: () -> Unit, onSave: (String) -> Unit) {
    var value by remember { mutableStateOf(initial) }
    var error by remember { mutableIntStateOf(0) }
    val submit: () -> Unit = {
        val name = value.trim()
        when {
            name.isBlank() -> error = R.string.sub39_name_required
            name == initial -> onCancel()
            else -> onSave(name)
        }
    }
    AlertDialog(
        onDismissRequest = onCancel,
        containerColor = T.SurfaceElevated,
        title = { Text(stringResource(R.string.sub39_rename_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(value, { value = it; error = 0 },
                    label = { Text(stringResource(R.string.sub39_rename_field)) },
                    singleLine = true, isError = error != 0,
                    supportingText = { if (error != 0) Text(stringResource(error)) },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { submit() }))
            }
        },
        confirmButton = { TextButton(onClick = submit) { Text(stringResource(R.string.sub39_confirm)) } },
        dismissButton = { TextButton(onClick = onCancel) { Text(stringResource(R.string.sub39_cancel)) } }
    )
}

@Composable
private fun SubMiniAction(icon: ImageVector, label: String, danger: Boolean = false, onClick: () -> Unit) {
    val tint = if (danger) T.Danger else T.TextPrimary
    Row(
        Modifier.clip(RoundedCornerShape(10.dp))
            .background(if (danger) T.DangerSoft else T.SurfacePill)
            .clickable(role = Role.Button, onClick = onClick)
            .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Icon(icon, null, Modifier.size(15.dp), tint = tint)
        Text(label, color = tint, fontSize = 13.sp, lineHeight = 18.sp)
    }
}
