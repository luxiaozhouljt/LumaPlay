package com.github.tvbox.osc.ui.activity

import android.os.Bundle
import com.github.tvbox.osc.R
import com.github.tvbox.osc.api.ApiConfig
import com.github.tvbox.osc.base.BaseActivity
import com.google.android.material.dialog.MaterialAlertDialogBuilder

internal object LibraryNavigation {
    fun open(host: BaseActivity, storageKey: String?, videoId: String?, title: String?) {
        val source = ApiConfig.get().getStoredSource(storageKey)
        if (source == null || videoId.isNullOrBlank() || (source.key == storageKey && title.isNullOrBlank())) {
            unavailable(host, title, false)
            return
        }
        host.jumpActivity(DetailActivity::class.java, Bundle().apply {
            putString("id", videoId)
            putString("sourceKey", source.key)
            if (storageKey == source.key) putString("legacyTitle", title)
        })
    }

    @JvmStatic
    fun unavailable(host: BaseActivity, title: String?, closeDetails: Boolean) {
        if (host.isFinishing || host.isDestroyed) return
        val canSearch = !title.isNullOrBlank() && ApiConfig.get().sourceBeanList.orEmpty().any { it.isSearchable }
        val dialog = MaterialAlertDialogBuilder(host)
            .setTitle(R.string.library_missing)
            .setNegativeButton(android.R.string.cancel, null)
            .setOnDismissListener { if (closeDetails) host.finish() }
        if (canSearch) {
            dialog.setMessage(host.getString(R.string.library_missing_search, title.orEmpty()))
                .setPositiveButton(R.string.library_search_online) { _, _ ->
                    host.jumpActivity(FastSearchActivity::class.java, Bundle().apply { putString("title", title) })
                }
        } else {
            dialog.setMessage(R.string.library_missing_sub)
                .setPositiveButton(R.string.library_subscriptions) { _, _ ->
                    host.jumpActivity(SubscriptionActivity::class.java)
                }
        }
        dialog.show()
    }
}
