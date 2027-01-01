package com.github.tvbox.osc.ui.fragment

import android.net.Uri
import android.view.View
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.lifecycle.lifecycleScope
import com.github.tvbox.osc.R
import com.github.tvbox.osc.ui.cinema.screens.LiveSetupScreen
import com.github.tvbox.osc.ui.cinema.theme.CinemaTheme
import com.github.tvbox.osc.util.HawkConfig
import com.github.tvbox.osc.util.OkGoHelper
import com.github.tvbox.osc.util.live.LivePlaylist
import com.github.tvbox.osc.util.live.LocalLivePlaylist
import com.orhanobut.hawk.Hawk
import kotlinx.coroutines.*
import okhttp3.Call
import okhttp3.Request
import com.github.tvbox.osc.util.live.LocalLivePlaylist.read
import okio.buffer
import okio.source
import java.io.IOException
import java.util.concurrent.TimeUnit

/** 远程请求只归当前视图所有。切换配置或离开视图后，过期结果不能写回列表。 */
internal class LiveSources(private val host: LiveFragment) {
    private var panel: ComposeView? = null
    private var job: Job? = null
    private var call: Call? = null
    private var loading by mutableStateOf(false)
    private var error by mutableStateOf(0)
    private var retry by mutableStateOf<(() -> Unit)?>(null)
    private val picker = host.registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && panel != null) load("", document = uri, save = true)
    }

    fun attach(view: ComposeView) {
        panel = view
        view.setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
        view.setContent {
            CinemaTheme {
                LiveSetupScreen(loading, error, retry, { picker.launch(arrayOf("*/*")) }) {
                    load(it, save = true)
                }
            }
        }
    }

    fun cancel() {
        job?.cancel()
        call?.cancel()
        job = null
        call = null
        retry = null
        loading = false
    }

    fun detach() {
        cancel()
        panel = null
    }

    private fun display(showPanel: Boolean) {
        panel?.visibility = if (showPanel) View.VISIBLE else View.GONE
        host.requireView().findViewById<View>(R.id.live_root).visibility = if (showPanel) View.GONE else View.VISIBLE
    }

    fun ready() = display(false)

    fun empty(message: Int) {
        cancel()
        error = message
        display(true)
    }

    fun loadCurrent(address: String) = load(address)

    private fun load(address: String, document: Uri? = null, save: Boolean = false) {
        cancel()
        loading = true
        display(true)
        val app = host.requireContext().applicationContext
        val previous = Hawk.get(HawkConfig.LIVE_URL, "")
        job = host.viewLifecycleOwner.lifecycleScope.launch {
            try {
                val request = if (document == null && !address.startsWith(LocalLivePlaylist.PREFIX)
                    && !address.startsWith("assets://")) {
                    OkGoHelper.getDefaultClient().newBuilder().callTimeout(30, TimeUnit.SECONDS).build()
                        .newCall(Request.Builder().url(address).build())
                } else null
                call = request
                val (url, playlist) = withContext(Dispatchers.IO) {
                    if (document != null) {
                        require(document.scheme == "content")
                        val stream = app.contentResolver.openInputStream(document) ?: throw IOException()
                        return@withContext LocalLivePlaylist.importFile(app.filesDir, stream)
                    }
                    val url = address
                    val body = when {
                        url.startsWith(LocalLivePlaylist.PREFIX) -> LocalLivePlaylist.load(app.filesDir, url)
                        url.startsWith("assets://") -> read(app.assets.open(url.removePrefix("assets://")).source().buffer())
                        else -> requireNotNull(request).execute().use {
                            if (!it.isSuccessful) throw IOException()
                            read(it.body()?.source() ?: throw IOException())
                        }
                    }
                    url to LivePlaylist.parse(body)
                }
                ensureActive()
                if (previous != Hawk.get(HawkConfig.LIVE_URL, "")) {
                    host.markLiveSourceDirty()
                    return@launch
                }
                require(playlist.groups.isNotEmpty())
                if (save && !Hawk.put(HawkConfig.LIVE_URL, url)) {
                    error = R.string.live_fail_save
                    return@launch
                }
                if (save && document == null) {
                    val history = Hawk.get(HawkConfig.LIVE_HISTORY, arrayListOf<String>())
                    history.remove(url)
                    history.add(0, url)
                    Hawk.put(HawkConfig.LIVE_HISTORY, ArrayList(history.take(20)))
                }
                host.onPlaylistReady(playlist.groups, playlist.epg)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                ensureActive()
                error = when (failure) {
                    is LocalLivePlaylist.TooLarge -> R.string.live_fail_size
                    is IllegalArgumentException -> R.string.live_bad_data
                    else -> R.string.live_fail_io
                }
                if (document == null) retry = { load(address, save = save) }
            } finally {
                if (isActive) {
                    call = null
                    loading = false
                }
            }
        }
    }
}
