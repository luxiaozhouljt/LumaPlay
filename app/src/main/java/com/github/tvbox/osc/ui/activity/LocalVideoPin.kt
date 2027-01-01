package com.github.tvbox.osc.ui.activity

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.AtomicFile
import android.view.View
import android.widget.TextView
import androidx.lifecycle.lifecycleScope
import com.blankj.utilcode.util.SPUtils
import com.blankj.utilcode.util.ToastUtils
import com.github.tvbox.osc.R
import com.github.tvbox.osc.cache.EpisodeProgress
import com.github.tvbox.osc.constant.CacheConst
import com.github.tvbox.osc.util.HawkConfig
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.orhanobut.hawk.Hawk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException

internal object LocalVideoPin {
    data class Item(val id: String, val title: String, val positionMs: Long, val durationMs: Long,
                    val unavailable: Boolean)

    private const val READ = Intent.FLAG_GRANT_READ_URI_PERMISSION
    private fun privateMode() = Hawk.get(HawkConfig.PRIVATE_BROWSING, false)
    private fun id(uri: Uri): String = EpisodeProgress.urlId(uri.toString())

    // Only store the document ID hash. The system owns the URI and its read grant.
    private class Store(context: Context) : PinStore() {
        private val resolver = context.contentResolver
        private val index = AtomicFile(File(context.noBackupFilesDir, "local-video-pin"))

        override var record: String
            get() = try {
                index.openRead().bufferedReader().use { it.readText() }
            } catch (_: FileNotFoundException) {
                ""
            }
            set(value) {
                val output = index.startWrite()
                try {
                    output.write(value.toByteArray())
                    index.finishWrite(output)
                } catch (error: IOException) {
                    index.failWrite(output)
                    throw error
                }
            }

        fun resolve(key: String) = resolver.persistedUriPermissions
            .firstOrNull { it.isReadPermission && id(it.uri) == key }?.uri

        fun pin(previous: String?, uri: Uri) {
            val key = id(uri)
            check(previous == key || resolve(key) == null)
            replace(previous, key) {
                resolver.takePersistableUriPermission(uri, READ)
                check(resolve(key) == uri)
            }
        }

        override fun release(id: String) {
            resolve(id)?.let { resolver.releasePersistableUriPermission(it, READ) }
        }
    }

    private suspend fun <T> access(context: Context, operation: Store.() -> T): T =
        withContext(Dispatchers.IO) {
            synchronized(LocalVideoPin) { Store(context.applicationContext).operation() }
        }

    private fun title(context: Context, uri: Uri): String? {
        LocalVideoPicker.displayName(context, uri)?.let { return it }
        // A document can still be readable if its provider omits DISPLAY_NAME.
        return try {
            context.contentResolver.openAssetFileDescriptor(uri, "r")?.use {
                context.getString(R.string.welcome_local_video)
            }
        } catch (_: IOException) {
            null
        } catch (_: RuntimeException) {
            null
        }
    }

    suspend fun read(context: Context): Item? {
        if (privateMode()) return null
        val (key, uri) = access(context) {
            current()?.let { it to resolve(it) }
        } ?: return null
        return withContext(Dispatchers.IO) {
            val label = uri?.let { title(context, it) }
            val progressKey = "document/$key"
            val duration = SPUtils.getInstance(CacheConst.VIDEO_DURATION_SP).getLong(progressKey, 0L)
            val position = SPUtils.getInstance(CacheConst.VIDEO_PROGRESS_SP).getLong(progressKey, 0L)
            Item(key, label ?: context.getString(R.string.welcome_local_video), position.coerceAtLeast(0), duration.coerceAtLeast(0), label == null)
        }
    }

    suspend fun play(host: MainActivity, item: Item) {
        if (privateMode()) return
        val uri = access(host) { if (current() == item.id) resolve(item.id) else null }
        val label = withContext(Dispatchers.IO) { uri?.let { title(host, it) } }
        if (host.isFinishing || host.isDestroyed || privateMode()) return
        if (uri == null || label == null) {
            if (!item.unavailable) ToastUtils.showLong(R.string.welcome_unavailable)
            host.openLocalVideo()
        } else {
            LocalVideoPicker.play(host, uri, label)
        }
    }

    suspend fun remove(context: Context, item: Item) {
        access(context) { remove(item.id) }
    }

    @JvmStatic
    fun bind(host: LocalPlayActivity, button: TextView) {
        val uri = host.intent.data ?: return
        if (privateMode()) {
            button.visibility = View.GONE
            return
        }
        button.visibility = View.VISIBLE
        val key = id(uri)
        var saving = false
        fun show(previous: String?) {
            val pinned = previous == key
            button.setText(if (pinned) R.string.welcome_unpin else R.string.local_pin_action)
            fun update() {
                if (saving || privateMode()) return
                saving = true
                host.lifecycleScope.launch {
                    try {
                        val current = access(host) {
                            if (pinned) remove(key) else pin(previous, uri)
                            current()
                        }
                        show(current)
                        ToastUtils.showShort(if (pinned) R.string.local_pin_removed else R.string.local_pin_done)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        ToastUtils.showLong(if (pinned) R.string.local_unpin_failed else R.string.local_pin_failed)
                    } finally {
                        saving = false
                    }
                }
            }
            button.setOnClickListener {
                if (!pinned && previous != null) {
                    MaterialAlertDialogBuilder(host)
                        .setTitle(R.string.local_pin_replace)
                        .setMessage(R.string.local_pin_explain)
                        .setNegativeButton(android.R.string.cancel, null)
                        .setPositiveButton(R.string.local_pin_confirm) { _, _ -> update() }
                        .show()
                } else update()
            }
        }
        host.lifecycleScope.launch {
            try {
                show(access(host) { current() })
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                button.visibility = View.GONE
                host.findViewById<View>(R.id.local_pin_hint).visibility = View.GONE
            }
        }
    }
}
