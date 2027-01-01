package com.github.tvbox.osc.ui.activity

import android.content.ActivityNotFoundException
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.lifecycle.lifecycleScope
import com.blankj.utilcode.util.AppUtils
import com.blankj.utilcode.util.ToastUtils
import com.github.tvbox.osc.R
import com.github.tvbox.osc.api.ApiConfig
import com.github.tvbox.osc.base.BaseVbActivity
import com.github.tvbox.osc.cache.RoomDataManger
import com.github.tvbox.osc.constant.IntentKey
import com.github.tvbox.osc.data.SettingsBackup
import com.github.tvbox.osc.data.SettingsBackup.Action
import com.github.tvbox.osc.databinding.ActivitySettingBinding
import com.github.tvbox.osc.download.DownloadTaskManager
import com.github.tvbox.osc.service.PlayService
import com.github.tvbox.osc.ui.cinema.screens.SettingChoiceSheetState
import com.github.tvbox.osc.ui.cinema.screens.SettingCinemaScreen
import com.github.tvbox.osc.ui.cinema.screens.SettingCinemaUiState
import com.github.tvbox.osc.ui.cinema.theme.CinemaTheme
import com.github.tvbox.osc.ui.dialog.LiveApiDialog
import com.github.tvbox.osc.util.FileUtils
import com.github.tvbox.osc.util.HawkConfig
import com.github.tvbox.osc.util.HistoryHelper
import com.github.tvbox.osc.util.OkGoHelper
import com.github.tvbox.osc.util.PlayerHelper
import com.github.tvbox.osc.util.live.LocalLivePlaylist
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.lxj.xpopup.XPopup
import com.lxj.xpopup.core.BasePopupView
import com.lxj.xpopup.interfaces.SimpleCallback
import com.orhanobut.hawk.Hawk
import okhttp3.HttpUrl
import tv.danmaku.ijk.media.player.IjkMediaPlayer
import xyz.doikki.videoplayer.player.VideoView
import java.io.File

class SettingActivity : BaseVbActivity<ActivitySettingBinding>() {

    companion object {
        @JvmStatic
        fun playerName(context: Context, type: Int): String {
            val label = when (PlayerHelper.effectivePlayerType(type)) {
                0 -> R.string.setting39_system
                1 -> R.string.setting39_ijk
                2 -> R.string.setting39_exo
                10 -> R.string.setting39_mx
                11 -> R.string.setting39_reex
                12 -> R.string.setting39_kodi
                13 -> R.string.setting39_tvbox
                14 -> R.string.setting39_vlc
                else -> return PlayerHelper.getPlayerName(type)
            }
            return context.getString(label)
        }

        @JvmStatic
        fun scaleName(context: Context, type: Int): String = context.getString(
            if (PlayerHelper.normalizeScaleType(type) == VideoView.SCREEN_SCALE_CENTER_CROP)
                R.string.setting39_fill else R.string.setting39_fit
        )

        // 数据库提交和成功后的应用重启必须一起完成，不能随设置页销毁而中断。
        private val backupScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        private var backupRunning = false
    }

    private var backupProgress: AlertDialog? = null
    private var initialHomeRec = normalizeHomeRec(Hawk.get(HawkConfig.HOME_REC, 1))
    private var initialDnsOpt = Hawk.get(HawkConfig.DOH_URL, 0)
    private var initialLiveApi = Hawk.get(HawkConfig.LIVE_URL, "")
    private val uiState = mutableStateOf(SettingCinemaUiState())
    private val export = registerForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) {
        if (it != null) runBackup(Action.EXPORT, it)
    }
    private val restore = registerForActivityResult(ActivityResultContracts.OpenDocument()) {
        if (it != null) runBackup(Action.RESTORE, it)
    }
    private val legacyRestore = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) {
        if (it != null) runBackup(Action.LEGACY, it)
    }
    private val pickLive = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@registerForActivityResult
        lifecycleScope.launch {
            val progress = MaterialAlertDialogBuilder(this@SettingActivity)
                .setMessage(R.string.setting39_checking).setCancelable(false).show()
            val url = withContext(Dispatchers.IO) {
                try {
                    require(uri.scheme == "content")
                    LocalLivePlaylist.save(filesDir, checkNotNull(contentResolver.openInputStream(uri)))
                } catch (_: Exception) {
                    null
                }
            }
            progress.dismiss()
            if (url != null && Hawk.put(HawkConfig.LIVE_URL, url)) {
                syncState()
                ToastUtils.showShort(R.string.setting39_imported)
            } else {
                ToastUtils.showLong(R.string.setting39_import_failed)
            }
        }
    }

    override fun init() {
        interceptBack { handleBack() }
        syncState()
        mBinding.composeView.setViewCompositionStrategy(
            ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed
        )
        mBinding.composeView.setContent {
            CinemaTheme {
                SettingCinemaScreen(
                    state = uiState.value,
                    onBack = { onBackPressedDispatcher.onBackPressed() },
                    onPickPlayer = { pickPlayer() },
                    onPickIjkCodec = { pickIjkCodec() },
                    onPickRender = { pickRender() },
                    onPickScale = { pickScale() },
                    onPickSpeed = { pickSpeed() },
                    onPickBackgroundPlay = { pickBackgroundPlay() },
                    onToggleVideoPurify = { enabled ->
                        Hawk.put(HawkConfig.VIDEO_PURIFY, enabled)
                        syncState()
                    },
                    onToggleIjkCachePlay = { enabled ->
                        Hawk.put(HawkConfig.IJK_CACHE_PLAY, enabled)
                        syncState()
                    },
                    onPickHomeRec = { pickHomeRec() },
                    onPickHistoryNum = { pickHistoryNum() },
                    onToggleHideLive = { enabled ->
                        Hawk.put(HawkConfig.HIDE_LIVE, enabled)
                        syncState()
                    },
                    onTogglePrivateBrowsing = { enabled ->
                        Hawk.put(HawkConfig.PRIVATE_BROWSING, enabled)
                        syncState()
                    },
                    onEditLiveApi = {
                        XPopup.Builder(mContext)
                            .autoFocusEditText(false)
                            .setPopupCallback(object : SimpleCallback() {
                                override fun onDismiss(popupView: BasePopupView?) {
                                    syncState()
                                }
                            })
                            .asCustom(LiveApiDialog(this) { pickDocument { pickLive.launch(arrayOf("*/*")) } })
                            .show()
                    },
                    onPickDns = { pickDns() },
                    onToggleWifiOnlyDownload = { enabled ->
                        Hawk.put(HawkConfig.DOWNLOAD_WIFI_ONLY, enabled)
                        DownloadTaskManager.get().onWifiOnlyChanged()
                        syncState()
                    },
                    onBackup = { openBackup() },
                    onClearCache = { confirmClearCache() },
                    onDismissChoiceSheet = {
                        uiState.value = uiState.value.copy(choiceSheet = null)
                    }
                )
            }
        }
    }

    private fun backgroundOptions() = listOf(
        getString(R.string.setting39_off), getString(R.string.setting39_on), getString(R.string.setting39_pip)
    )

    private fun dnsOptions() = OkGoHelper.dnsHttpsList.mapIndexed { index, label ->
        when (index) {
            0 -> getString(R.string.setting39_off)
            1 -> getString(R.string.setting39_tencent)
            2 -> getString(R.string.setting39_alibaba)
            else -> label
        }
    }

    // 配置文件仍按解码器原名匹配，仅翻译显示文字。
    private fun codecName(name: String) = when (name) {
        "硬解码" -> getString(R.string.setting39_hardware)
        "软解码" -> getString(R.string.setting39_software)
        else -> name
    }

    private fun historyCount(index: Int) =
        getString(R.string.setting39_history_count, HistoryHelper.getHisNum(index))

    private fun syncState() {
        val bgTypes = backgroundOptions()
        val bgIdx = Hawk.get(HawkConfig.BACKGROUND_PLAY_TYPE, 2).coerceIn(0, bgTypes.lastIndex)
        val dnsIdx = Hawk.get(HawkConfig.DOH_URL, 0).coerceIn(0, OkGoHelper.dnsHttpsList.lastIndex)
        uiState.value = uiState.value.copy(
            supportsIjk = PlayerHelper.supportsIjk(),
            playerName = playerName(this, Hawk.get(HawkConfig.PLAY_TYPE, 2)),
            ijkCodec = codecName(Hawk.get(HawkConfig.IJK_CODEC, "硬解码").ifBlank { "硬解码" }),
            renderName = PlayerHelper.getRenderName(Hawk.get(HawkConfig.PLAY_RENDER, 0)),
            scaleName = scaleName(this, Hawk.get(HawkConfig.PLAY_SCALE, 0)),
            pressSpeed = "${Hawk.get(HawkConfig.VIDEO_SPEED, 2.0f)}x",
            backgroundPlayName = bgTypes[bgIdx],
            videoPurify = Hawk.get(HawkConfig.VIDEO_PURIFY, true),
            ijkCachePlay = Hawk.get(HawkConfig.IJK_CACHE_PLAY, false),
            homeRecName = getHomeRecName(normalizeHomeRec(Hawk.get(HawkConfig.HOME_REC, 1))),
            historyNumName = historyCount(Hawk.get(HawkConfig.HISTORY_NUM, 2)),
            hideLive = Hawk.get(HawkConfig.HIDE_LIVE, false),
            privateBrowsing = Hawk.get(HawkConfig.PRIVATE_BROWSING, false),
            customLive = Hawk.get(HawkConfig.LIVE_URL, "").isNotBlank(),
            dnsName = dnsOptions()[dnsIdx],
            wifiOnlyDownload = Hawk.get(HawkConfig.DOWNLOAD_WIFI_ONLY, false)
        )
    }

    private fun showChoiceSheet(title: String, options: List<String>, selectedIndex: Int, note: String? = null, onSelect: (Int) -> Unit) {
        uiState.value = uiState.value.copy(
            choiceSheet = SettingChoiceSheetState(
                title = title,
                options = options,
                selectedIndex = selectedIndex,
                note = note,
                onSelect = onSelect
            )
        )
    }

    private fun pickPlayer() {
        val players = PlayerHelper.getExistPlayerTypes()
        val current = PlayerHelper.effectivePlayerType(Hawk.get(HawkConfig.PLAY_TYPE, 2))
        showChoiceSheet(
            title = getString(R.string.setting39_pick_player),
            options = players.map { playerName(this, it) },
            selectedIndex = players.indexOf(current)
        ) { idx ->
            Hawk.put(HawkConfig.PLAY_TYPE, players[idx])
            PlayerHelper.init()
            syncState()
        }
    }

    private fun pickIjkCodec() {
        val ijkCodes = ApiConfig.get().ijkCodes
        if (ijkCodes.isNullOrEmpty()) {
            ToastUtils.showShort(R.string.setting39_no_codec)
            return
        }
        val current = Hawk.get(HawkConfig.IJK_CODEC, "硬解码")
        val selected = ijkCodes.indexOfFirst { it.name == current }.coerceAtLeast(0)
        showChoiceSheet(
            title = getString(R.string.setting39_pick_codec),
            options = ijkCodes.map { codecName(it.name.orEmpty()) },
            selectedIndex = selected
        ) { idx ->
            ijkCodes[idx].selected(true)
            syncState()
        }
    }

    private fun pickRender() {
        val renders = listOf(0, 1)
        val current = Hawk.get(HawkConfig.PLAY_RENDER, 0)
        showChoiceSheet(
            title = getString(R.string.setting39_pick_render),
            options = renders.map { PlayerHelper.getRenderName(it) },
            selectedIndex = renders.indexOf(current)
        ) { idx ->
            Hawk.put(HawkConfig.PLAY_RENDER, renders[idx])
            PlayerHelper.init()
            syncState()
        }
    }

    private fun pickScale() {
        val scales = listOf(VideoView.SCREEN_SCALE_DEFAULT, VideoView.SCREEN_SCALE_CENTER_CROP)
        val current = PlayerHelper.normalizeScaleType(Hawk.get(HawkConfig.PLAY_SCALE, 0))
        showChoiceSheet(
            title = getString(R.string.setting39_scale),
            options = scales.map { scaleName(this, it) },
            selectedIndex = scales.indexOf(current)
        ) { idx ->
            Hawk.put(HawkConfig.PLAY_SCALE, PlayerHelper.normalizeScaleType(scales[idx]))
            syncState()
        }
    }

    private fun pickSpeed() {
        val speeds = listOf("2.0", "3.0", "4.0", "5.0", "6.0", "8.0", "10.0")
        val current = Hawk.get(HawkConfig.VIDEO_SPEED, 2.0f).toString()
        showChoiceSheet(
            title = getString(R.string.setting39_pick_speed),
            options = speeds.map { "${it}x" },
            selectedIndex = speeds.indexOf(current)
        ) { idx ->
            Hawk.put(HawkConfig.VIDEO_SPEED, speeds[idx].toFloat())
            syncState()
        }
    }

    private fun pickBackgroundPlay() {
        val options = backgroundOptions()
        val current = Hawk.get(HawkConfig.BACKGROUND_PLAY_TYPE, 2)
        showChoiceSheet(
            title = getString(R.string.setting39_background),
            note = if (Build.VERSION.SDK_INT >= 33) getString(R.string.setting39_notification) else null,
            options = options,
            selectedIndex = current
        ) { idx ->
            Hawk.put(HawkConfig.BACKGROUND_PLAY_TYPE, idx)
            if (idx == 1 && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                PlayService.ensureNotificationChannel(this)
                com.github.tvbox.osc.service.ServiceNotifications.requestOnce(this)
            }
            syncState()
        }
    }

    private fun pickHomeRec() {
        val types = listOf(1, 2)
        val current = normalizeHomeRec(Hawk.get(HawkConfig.HOME_REC, 1))
        showChoiceSheet(
            title = getString(R.string.setting39_home),
            options = types.map { getHomeRecName(it) },
            selectedIndex = types.indexOf(current).coerceAtLeast(0)
        ) { idx ->
            Hawk.put(HawkConfig.HOME_REC, types[idx])
            syncState()
        }
    }

    private fun pickHistoryNum() {
        val types = listOf(0, 1, 2)
        val current = Hawk.get(HawkConfig.HISTORY_NUM, 2)
        showChoiceSheet(
            title = getString(R.string.setting39_history_limit),
            options = types.map { historyCount(it) },
            selectedIndex = types.indexOf(current)
        ) { idx ->
            val next = types[idx]
            if (next >= current) {
                applyHistoryLimit(next, false)
            } else {
                MaterialAlertDialogBuilder(this)
                    .setTitle(R.string.library_limit_title)
                    .setMessage(resources.getQuantityString(R.plurals.library_limit, HistoryHelper.getHisNum(next), HistoryHelper.getHisNum(next)))
                    .setNegativeButton(android.R.string.cancel, null)
                    .setPositiveButton(R.string.library_limit_confirm) { _, _ -> applyHistoryLimit(next, true) }
                    .show()
            }
        }
    }

    private fun applyHistoryLimit(index: Int, trim: Boolean) {
        if (!Hawk.put(HawkConfig.HISTORY_NUM, index)) {
            ToastUtils.showShort(R.string.library_write_error)
            return
        }
        syncState()
        if (trim) lifecycleScope.launch {
            try {
                withContext(Dispatchers.IO) { RoomDataManger.trimHistory() }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                ToastUtils.showLong(R.string.library_limit_error)
            }
        }
    }

    private fun pickDns() {
        val options = dnsOptions()
        val current = Hawk.get(HawkConfig.DOH_URL, 0)
        showChoiceSheet(
            title = getString(R.string.setting39_pick_dns),
            options = options,
            selectedIndex = current
        ) { idx ->
            Hawk.put(HawkConfig.DOH_URL, idx)
            val url = OkGoHelper.getDohUrl(idx)
            OkGoHelper.dnsOverHttps.setUrl(if (url.isEmpty()) null else HttpUrl.get(url))
            if (PlayerHelper.supportsIjk()) IjkMediaPlayer.toggleDotPort(idx > 0)
            syncState()
        }
    }

    private fun openBackup() {
        showChoiceSheet(
            title = getString(R.string.setting39_backup),
            options = listOf(getString(R.string.setting39_export), getString(R.string.setting39_restore_file), getString(R.string.setting39_restore_folder)),
            selectedIndex = -1
        ) { index ->
            when (index) {
                0 -> MaterialAlertDialogBuilder(this)
                    .setTitle(R.string.setting39_export)
                    .setMessage(R.string.setting39_export_detail)
                    .setNegativeButton(R.string.setting39_cancel, null)
                    .setPositiveButton(R.string.setting39_save_to) { _, _ ->
                        pickDocument { export.launch("LumaPlay-" + System.currentTimeMillis() + ".zip") }
                    }.show()
                1 -> pickDocument { restore.launch(arrayOf("*/*")) }
                2 -> {
                    ToastUtils.showLong(R.string.setting39_legacy_help)
                    pickDocument { legacyRestore.launch(null) }
                }
            }
        }
    }

    private fun pickDocument(launch: () -> Unit) {
        try {
            launch()
        } catch (_: ActivityNotFoundException) {
            ToastUtils.showLong(R.string.setting39_picker_missing)
        } catch (_: SecurityException) {
            ToastUtils.showLong(R.string.setting39_picker_denied)
        }
    }

    private var confirmation: AlertDialog? = null

    private fun confirmRestore(plan: SettingsBackup.Plan) {
        val detail = buildString {
            append(getString(R.string.restore310_counts, plan.history, plan.favorites, plan.subscriptions))
            append("\n\n")
            append(getString(R.string.restore310_current, plan.currentHistory, plan.currentFavorites))
            if (plan.missingFiles > 0) {
                append("\n\n")
                append(getString(R.string.restore310_missing, plan.missingFiles))
            }
            append("\n\n")
            append(getString(R.string.setting39_restore_detail))
        }
        var accepted = false
        confirmation = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.setting39_confirm_restore)
            .setMessage(detail)
            .setNegativeButton(R.string.setting39_cancel, null)
            .setPositiveButton(R.string.setting39_restore) { _, _ ->
                accepted = true
                runBackup(Action.RESTORE, plan = plan)
            }
            .setOnDismissListener {
                if (!accepted) plan.close()
                confirmation = null
            }.show()
    }

    private fun runBackup(action: Action, uri: Uri? = null, plan: SettingsBackup.Plan? = null) {
        if (backupRunning) {
            plan?.close()
            ToastUtils.showShort(R.string.setting39_busy)
            return
        }
        val saving = action == Action.EXPORT
        val status = when {
            saving -> R.string.setting39_exporting
            plan == null -> R.string.restore310_preview
            else -> R.string.setting39_restoring
        }
        backupProgress = MaterialAlertDialogBuilder(this)
            .setMessage(status).setCancelable(false).show()
        backupRunning = true
        backupScope.launch {
            var preview: SettingsBackup.Plan? = null
            val error = withContext(Dispatchers.IO) {
                try {
                    if (DownloadTaskManager.get().isBusyForRestore()) {
                        R.string.setting39_pause_downloads
                    } else {
                        when {
                            saving -> SettingsBackup.export(requireNotNull(uri))
                            plan != null -> plan.restore()
                            else -> preview = SettingsBackup.preview(action, requireNotNull(uri))
                        }
                        null
                    }
                } catch (_: Exception) {
                    if (saving) R.string.setting39_export_failed else R.string.setting39_restore_failed
                } finally {
                    plan?.close()
                }
            }
            backupRunning = false
            backupProgress?.dismiss()
            backupProgress = null
            val ready = preview
            when {
                error != null -> ToastUtils.showLong(error)
                saving -> ToastUtils.showShort(R.string.setting39_export_done)
                ready != null -> {
                    if (isFinishing || isDestroyed) ready.close() else confirmRestore(ready)
                }
                else -> {
                    ToastUtils.showShort(R.string.setting39_restore_done)
                    AppUtils.relaunchApp(true)
                }
            }
        }
    }

    override fun onDestroy() {
        confirmation?.dismiss()
        confirmation = null
        backupProgress?.dismiss()
        backupProgress = null
        super.onDestroy()
    }

    private fun confirmClearCache() {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.setting39_clear_title)
            .setMessage(R.string.setting39_clear_detail)
            .setNegativeButton(R.string.setting39_cancel, null)
            .setPositiveButton(R.string.setting39_confirm) { _, _ ->
                val cacheDir = File(FileUtils.getCachePath())
                if (cacheDir.exists()) {
                    Thread {
                        try {
                            FileUtils.cleanDirectory(cacheDir)
                        } catch (e: Exception) {
                            e.printStackTrace()
                        }
                    }.start()
                }
                ToastUtils.showLong(R.string.setting39_cleared)
            }
            .show()
    }

    private fun handleBack(): Boolean {
        if (initialHomeRec != normalizeHomeRec(Hawk.get(HawkConfig.HOME_REC, 1)) ||
            initialDnsOpt != Hawk.get(HawkConfig.DOH_URL, 0) ||
            initialLiveApi != Hawk.get(HawkConfig.LIVE_URL, "")
        ) {
            val useCacheOnly = (initialLiveApi == Hawk.get(HawkConfig.LIVE_URL, ""))
            val intent = android.content.Intent(this, MainActivity::class.java).apply {
                flags = android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP or android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtra(MainActivity.EXTRA_TAB, 0)
                putExtra(MainActivity.EXTRA_RELOAD_HOME, true)
                putExtra(IntentKey.CACHE_CONFIG_CHANGED, useCacheOnly)
            }
            startActivity(intent)
            overridePendingTransition(R.anim.fade_in, R.anim.fade_out)
            finish()
            return true
        }
        return false
    }

    private fun normalizeHomeRec(type: Int): Int = if (type == 2) 2 else 1

    private fun getHomeRecName(type: Int): String = when (normalizeHomeRec(type)) {
        1 -> getString(R.string.setting39_recommend)
        else -> getString(R.string.setting39_categories)
    }
}
