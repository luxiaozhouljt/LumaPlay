package com.github.tvbox.osc.ui.activity

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.lifecycle.lifecycleScope
import com.blankj.utilcode.util.ToastUtils
import com.github.tvbox.osc.R
import com.github.tvbox.osc.api.ApiConfig
import com.github.tvbox.osc.base.BaseActivity
import com.github.tvbox.osc.cache.RoomDataManger
import com.github.tvbox.osc.data.AppDataManager
import com.github.tvbox.osc.ui.cinema.screens.LibraryItem
import com.github.tvbox.osc.ui.cinema.screens.LibraryRemoval
import com.github.tvbox.osc.ui.cinema.screens.LibraryScreen
import com.github.tvbox.osc.ui.cinema.theme.CinemaTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class HistoryActivity : LibraryActivity(history = true)
class CollectActivity : LibraryActivity(history = false)

abstract class LibraryActivity(private val history: Boolean) : BaseActivity() {
    private var rows by mutableStateOf<List<LibraryItem>?>(null)
    private var failed by mutableStateOf(false)
    private var unreadableHistory by mutableStateOf(false)
    private var deleting by mutableStateOf(false)
    private var request: Job? = null

    override fun getLayoutResID() = R.layout.activity_library

    override fun init() {
        val view = findViewById<ComposeView>(R.id.compose_view)
        view.setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
        view.setContent {
            CinemaTheme {
                LibraryScreen(history, rows, failed, deleting, unreadableHistory, ::finish, ::load,
                    onOpen = { LibraryNavigation.open(this, it.storageKey, it.videoId, it.title) },
                    onDelete = ::delete)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (!deleting) load()
    }

    private fun load() {
        request?.cancel()
        failed = false
        request = lifecycleScope.launch {
            try {
                val (loaded, unreadable) = withContext(Dispatchers.IO) {
                    val items = if (history) RoomDataManger.getLibraryHistory().map { row ->
                        val v = row.video
                        item(row.rowId, v.id, v.storageKey, v.name, v.pic, v.playNote, row.updatedAt)
                    } else RoomDataManger.getAllVodCollect().map { row ->
                        item(row.id, row.vodId, row.sourceKey, row.name, row.pic, null, row.updateTime)
                    }
                    items to (history && items.isEmpty() && AppDataManager.get().vodRecordDao.count > 0)
                }
                rows = loaded
                unreadableHistory = unreadable
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                rows = null
                failed = true
            }
        }
    }

    private fun item(id: Int, videoId: String?, key: String?, title: String?, poster: String?,
                     episode: String?, time: Long): LibraryItem {
        val source = ApiConfig.get().getStoredSource(key)
        // Do not render subscription identifiers or addresses from old records.
        val label = source?.name?.takeIf { it.isNotBlank() }
            ?: ApiConfig.rawSourceKey(key)?.takeIf { safeSiteName.matches(it) }.orEmpty()
        return LibraryItem(id, videoId.orEmpty(), key.orEmpty(), title.orEmpty(), poster,
            label, episode.orEmpty(), time, source != null && !videoId.isNullOrBlank())
    }

    private fun delete(action: LibraryRemoval, done: () -> Unit) {
        if (deleting || (action is LibraryRemoval.Selected && action.ids.isEmpty())) return
        request?.cancel()
        deleting = true
        lifecycleScope.launch {
            try {
                val count = withContext(Dispatchers.IO) {
                    when (action) {
                        LibraryRemoval.All -> {
                            if (history) RoomDataManger.deleteVodRecordAll() else RoomDataManger.deleteVodCollectAll()
                            null
                        }
                        is LibraryRemoval.Selected -> if (history) RoomDataManger.deleteHistoryRows(action.ids)
                            else RoomDataManger.deleteCollectRows(action.ids)
                    }
                }
                if (action == LibraryRemoval.All) unreadableHistory = false
                done()
                ToastUtils.showShort(if (count == null) getString(R.string.library_cleared)
                    else resources.getQuantityString(R.plurals.library_removed, count, count))
                load()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                ToastUtils.showShort(R.string.library_write_error)
            } finally {
                deleting = false
            }
        }
    }

    private val safeSiteName = Regex("[\\p{L}\\p{N} ._-]{1,32}")
}
