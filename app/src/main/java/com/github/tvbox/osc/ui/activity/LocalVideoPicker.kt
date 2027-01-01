package com.github.tvbox.osc.ui.activity

import android.content.ActivityNotFoundException
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import com.blankj.utilcode.util.ToastUtils
import com.github.tvbox.osc.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Selection alone never takes a persistent permission. */
internal class LocalVideoPicker(private val host: ComponentActivity) {
    private val picker = host.registerForActivityResult(object : ActivityResultContracts.OpenDocument() {
        override fun createIntent(context: Context, input: Array<String>): Intent =
            super.createIntent(context, input).putExtra(Intent.EXTRA_LOCAL_ONLY, true)
    }) { uri ->
        if (uri == null) return@registerForActivityResult
        if (uri.scheme != ContentResolver.SCHEME_CONTENT || uri.authority.isNullOrEmpty()) {
            ToastUtils.showLong(R.string.local_pick_failed)
            return@registerForActivityResult
        }
        host.lifecycleScope.launch {
            val name = withContext(Dispatchers.IO) { displayName(host, uri) }
                ?: host.getString(R.string.welcome_local_video)
            if (host.isFinishing || host.isDestroyed) return@launch
            play(host, uri, name)
            if (host is LocalPlayActivity) host.finish()
        }
    }

    companion object {
        fun displayName(context: Context, uri: Uri): String? {
            val column = OpenableColumns.DISPLAY_NAME
            return try {
                context.contentResolver.query(uri, arrayOf(column), null, null, null)?.use { cursor ->
                    val index = cursor.getColumnIndex(column)
                    if (index >= 0 && cursor.moveToFirst()) cursor.getString(index) else null
                }?.trim()?.takeIf { it.isNotEmpty() }?.take(200)
            } catch (_: RuntimeException) {
                null
            }
        }

        fun play(host: ComponentActivity, uri: Uri, name: String) {
            host.startActivity(Intent(host, LocalPlayActivity::class.java).apply {
                data = uri
                putExtra(Intent.EXTRA_TITLE, name)
            })
        }
    }

    fun open() {
        try {
            picker.launch(arrayOf("video/*"))
        } catch (_: ActivityNotFoundException) {
            ToastUtils.showLong(R.string.local_picker_missing)
        } catch (_: SecurityException) {
            ToastUtils.showLong(R.string.local_picker_denied)
        }
    }
}
