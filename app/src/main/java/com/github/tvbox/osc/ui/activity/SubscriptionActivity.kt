package com.github.tvbox.osc.ui.activity

import android.content.ActivityNotFoundException
import android.content.ContentResolver
import android.content.Intent
import android.net.Uri
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.lifecycle.lifecycleScope
import com.blankj.utilcode.util.ClipboardUtils
import com.blankj.utilcode.util.ToastUtils
import com.github.tvbox.osc.R
import com.github.tvbox.osc.api.LocalSubscription
import com.github.tvbox.osc.api.SubscriptionImport
import com.github.tvbox.osc.api.SubscriptionImport.Failure
import com.github.tvbox.osc.api.SubscriptionSelection
import com.github.tvbox.osc.bean.Source
import com.github.tvbox.osc.base.BaseVbActivity
import com.github.tvbox.osc.bean.Subscription
import com.github.tvbox.osc.constant.IntentKey
import com.github.tvbox.osc.databinding.ActivitySubscriptionBinding
import com.github.tvbox.osc.ui.cinema.screens.SubscriptionCinemaScreen
import com.github.tvbox.osc.ui.cinema.theme.CinemaTheme
import com.github.tvbox.osc.ui.dialog.ChooseSourceDialog
import com.github.tvbox.osc.ui.dialog.SubsTipDialog
import com.github.tvbox.osc.ui.dialog.SubsciptionDialog
import com.github.tvbox.osc.ui.dialog.SubsciptionDialog.OnSubsciptionListener
import com.github.tvbox.osc.util.HawkConfig
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.lxj.xpopup.XPopup
import com.lzy.okgo.OkGo
import com.lzy.okgo.callback.AbsCallback
import com.lzy.okgo.model.Response
import com.orhanobut.hawk.Hawk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

class SubscriptionActivity : BaseVbActivity<ActivitySubscriptionBinding>() {

    private var mBeforeUrl = Hawk.get(HawkConfig.API_URL, "")
    private var mSelectedUrl = mBeforeUrl
    private var reloadCurrent = false
    private var mSubscriptions: MutableList<Subscription> = Hawk.get(HawkConfig.SUBSCRIPTIONS, ArrayList())
    private val subsState = mutableStateOf<List<Subscription>>(emptyList())
    private var addDialog: SubsciptionDialog? = null
    private var pickerDialog: SubsciptionDialog? = null
    private var localImport: Job? = null
    private val configPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val dialog = pickerDialog
        pickerDialog = null
        if (uri == null) return@registerForActivityResult
        if (dialog == null || !dialog.isShow) {
            ToastUtils.showShort(getString(R.string.sub39_pick_again))
            return@registerForActivityResult
        }
        if (uri.scheme != ContentResolver.SCHEME_CONTENT || uri.authority.isNullOrBlank()) {
            dialog.showUrlError(getString(R.string.sub39_unreadable))
            return@registerForActivityResult
        }
        readDocument(dialog, uri)
    }

    override fun init() {
        SubscriptionSelection.sync(mSubscriptions, mSelectedUrl)
        publishSubs(sort = true)

        mBinding.composeView.setViewCompositionStrategy(
            ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed
        )
        mBinding.composeView.setContent {
            CinemaTheme {
                SubscriptionCinemaScreen(
                    subscriptions = subsState.value,
                    onBack = { finish() },
                    onShowTip = {
                        XPopup.Builder(this)
                            .asCustom(SubsTipDialog(this))
                            .show()
                    },
                    onAdd = { openAddDialog() },
                    onSelect = { pos -> selectSubscription(pos) },
                    onTogglePin = { pos -> togglePin(pos) },
                    onRename = { pos, name ->
                        mSubscriptions[pos].name = name
                        publishSubs()
                    },
                    onCopy = { pos ->
                        val url = mSubscriptions[pos].url
                        if (SubscriptionImport.canCopy(url)) {
                            ClipboardUtils.copyText(url)
                            ToastUtils.showShort(getString(R.string.sub39_copied))
                        }
                    },
                    onDelete = { pos -> deleteSubscription(pos) }
                )
            }
        }
    }

    private fun publishSubs(sort: Boolean = false) {
        if (sort) {
            mSubscriptions.sortWith(compareByDescending<Subscription> { it.isTop }.thenByDescending { it.isChecked })
        }
        // 新建列表触发 Compose 重组
        subsState.value = mSubscriptions.map { sub ->
            Subscription(sub.name, sub.url).apply {
                isChecked = sub.isChecked
                isTop = sub.isTop
            }
        }
    }

    private fun openAddDialog() {
        if (addDialog?.isShow == true) return
        addDialog = SubsciptionDialog(
            this,
            getString(R.string.sub39_default_name, mSubscriptions.size + 1),
            object : OnSubsciptionListener {
                override fun onConfirm(dialog: SubsciptionDialog, name: String, url: String, checked: Boolean) {
                    addSubscription(dialog, name.trim(), url, checked)
                }

                override fun chooseLocal(dialog: SubsciptionDialog) {
                    pickFile(dialog)
                }

                override fun cancelImport(dialog: SubsciptionDialog) {
                    if (addDialog !== dialog) return
                    addDialog = null
                    pickerDialog = null
                    localImport?.cancel()
                    localImport = null
                    OkGo.getInstance().cancelTag(this@SubscriptionActivity)
                }
            }
        ).also { it.show() }
    }

    private fun confirmUse(url: String, approved: () -> Unit) {
        val origin = SubscriptionSelection.origin(url)
        val source = when {
            origin != null -> getString(R.string.sub40_origin, origin)
            LocalSubscription.isCopy(url) -> getString(R.string.sub40_file)
            else -> getString(R.string.sub40_legacy)
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.sub40_title)
            .setMessage(source + "\n\n" + getString(R.string.sub40_detail))
            .setNegativeButton(R.string.sub39_cancel, null)
            .setPositiveButton(R.string.sub40_accept) { _, _ ->
                if (!isFinishing && !isDestroyed) approved()
            }
            .show()
    }

    private fun selectSubscription(position: Int) {
        val item = mSubscriptions.getOrNull(position) ?: return
        val url = item.url?.takeIf { it.isNotBlank() && it != mSelectedUrl } ?: return
        confirmUse(url) {
            if (item !in mSubscriptions) return@confirmUse
            mSelectedUrl = url
            SubscriptionSelection.sync(mSubscriptions, url)
            publishSubs()
            persistSubscriptions()
        }
    }

    private fun togglePin(position: Int) {
        if (position !in mSubscriptions.indices) return
        val item = mSubscriptions[position]
        item.isTop = !item.isTop
        publishSubs(sort = true)
    }

    private fun deleteSubscription(position: Int) {
        if (position !in mSubscriptions.indices) return
        val target = mSubscriptions[position]
        val warn = target.url == mSelectedUrl && mSubscriptions.size > 1
        val message = getString(R.string.sub39_delete_message, target.name) +
            if (warn) "\n\n" + getString(R.string.sub40_no_fallback) else ""
        MaterialAlertDialogBuilder(this)
            .setTitle(getString(R.string.sub39_delete_title))
            .setMessage(message)
            .setNegativeButton(getString(R.string.sub39_cancel), null)
            .setPositiveButton(getString(R.string.sub39_confirm)) { _, _ ->
                mSelectedUrl = SubscriptionSelection.remove(mSubscriptions, target, mSelectedUrl)
                publishSubs(sort = false)
                if (persistSubscriptions() && LocalSubscription.isCopy(target.url) &&
                    mSubscriptions.none { it.url == target.url }) {
                    LocalSubscription.delete(filesDir, target.url)
                }
            }
            .show()
    }

    private fun pickFile(dialog: SubsciptionDialog) {
        if (dialog.subscriptionName.isBlank()) return dialog.showNameError(getString(R.string.sub39_name_required))
        pickerDialog = dialog
        try {
            configPicker.launch(arrayOf("application/json", "text/plain", "text/json", "application/octet-stream"))
        } catch (_: ActivityNotFoundException) {
            pickerDialog = null
            dialog.showUrlError(getString(R.string.sub39_no_picker))
        } catch (_: SecurityException) {
            pickerDialog = null
            dialog.showUrlError(getString(R.string.sub39_picker_failed))
        }
    }

    private fun existingAddresses() = mSubscriptions.mapNotNullTo(HashSet()) {
        val url = it.url.orEmpty()
        if (LocalSubscription.isCopy(url)) url else SubscriptionImport.address(url)
    }

    private fun readDocument(dialog: SubsciptionDialog, uri: Uri) {
        val existing = existingAddresses()
        dialog.setChecking(true)
        localImport = lifecycleScope.launch {
            val result = try {
                withContext(Dispatchers.IO) {
                    val stream = contentResolver.openInputStream(uri) ?: throw IOException()
                    SubscriptionImport.readDocument(stream, existing)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                SubscriptionImport.Rejected(Failure.FILE_IO)
            }
            acceptImport(dialog, dialog.subscriptionName.trim(), dialog.isUseChecked, result)
        }
    }

    private fun addSubscription(dialog: SubsciptionDialog, name: String, input: String, checked: Boolean) {
        if (name.isBlank()) return dialog.showNameError(getString(R.string.sub39_name_required))
        val url = SubscriptionImport.address(input)
            ?: return dialog.showUrlError(getString(R.string.sub39_invalid_url))
        val existing = existingAddresses()
        if (url in existing) return dialog.showUrlError(getString(R.string.sub39_duplicate))

        val requestUrl = try {
            SubscriptionImport.requestUrl(url)
        } catch (_: IllegalStateException) {
            return dialog.showUrlError(getString(R.string.sub39_file_service))
        }
        dialog.setChecking(true)
        OkGo.get<SubscriptionImport>(requestUrl)
            .tag(this)
            .headers("User-Agent", "okhttp/3.15")
            .execute(object : AbsCallback<SubscriptionImport>() {
                override fun convertResponse(response: okhttp3.Response): SubscriptionImport {
                    // OkGo 在工作线程调用此方法，避免在主线程读取和解析配置。
                    return response.use {
                        val body = it.body() ?: return SubscriptionImport.Rejected(Failure.EMPTY)
                        SubscriptionImport.read(body, url, existing)
                    }
                }

                override fun onSuccess(response: Response<SubscriptionImport>) {
                    acceptImport(dialog, name, checked, response.body(), url)
                }

                override fun onError(response: Response<SubscriptionImport>) {
                    if (isFinishing || isDestroyed || !dialog.isShow) return
                    dialog.setChecking(false)
                    val reason = if (url.startsWith("clan://")) getString(R.string.sub39_local_failed)
                    else getString(R.string.sub39_network_failed)
                    dialog.showUrlError(reason)
                }
            })
    }

    private fun acceptImport(
        dialog: SubsciptionDialog,
        name: String,
        checked: Boolean,
        result: SubscriptionImport,
        requestUrl: String? = null
    ) {
        if (isFinishing || isDestroyed || !dialog.isShow) return
        dialog.setChecking(false)
        when (result) {
            is SubscriptionImport.Rejected -> dialog.showUrlError(getString(when (result.reason) {
                Failure.TOO_LARGE -> R.string.sub39_large
                Failure.OTHER_FILES -> R.string.sub39_relative
                Failure.NO_ROUTES -> R.string.sub39_no_routes
                Failure.INVALID -> R.string.sub39_invalid_config
                Failure.FILE_IO -> R.string.sub39_file_failed
                Failure.EMPTY -> R.string.sub39_empty_response
            }))
            is SubscriptionImport.Warehouses -> {
                val previews = result.items.map {
                    Source(it.sourceName, SubscriptionImport.displayAddress(it.sourceUrl) ?: getString(R.string.sub39_legacy))
                }
                XPopup.Builder(this)
                    .asCustom(ChooseSourceDialog(this, previews) { index, _ ->
                        val source = result.items[index]
                        dialog.submitChoice(source.sourceName, source.sourceUrl)
                    }).show()
            }
            is SubscriptionImport.Routes -> {
                mSubscriptions.addAll(result.items)
                publishSubs(sort = true)
                persistSubscriptions()
                dialog.dismiss()
                ToastUtils.showLong(if (result.skipped == 0) {
                    getString(R.string.sub39_routes, result.items.size)
                } else {
                    getString(R.string.sub39_skipped, result.items.size, result.skipped)
                })
            }
            SubscriptionImport.Single, is SubscriptionImport.Local -> {
                val url = if (result is SubscriptionImport.Local) result.url else requireNotNull(requestUrl)
                val use = checked || mSelectedUrl == url
                val save = { saveSubscription(dialog, name, url, use, result as? SubscriptionImport.Local) }
                if (use) confirmUse(url, save) else save()
            }
        }
    }

    private fun saveSubscription(
        dialog: SubsciptionDialog, name: String, url: String, use: Boolean, local: SubscriptionImport.Local?
    ) {
        if (!dialog.isShow || dialog !== addDialog) return
        dialog.setChecking(true)
        localImport = lifecycleScope.launch {
            try {
                if (local != null) withContext(Dispatchers.IO) {
                    ensureActive()
                    LocalSubscription.save(filesDir, local)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                dialog.setChecking(false)
                dialog.showUrlError(getString(R.string.sub39_file_failed))
                return@launch
            }
            if (!dialog.isShow || dialog !== addDialog) return@launch
            val previous = mSubscriptions.firstOrNull { it.url == url }
            if (previous == null) mSubscriptions.add(Subscription(name, url))
            else if (mSelectedUrl == url) reloadCurrent = true
            if (use) mSelectedUrl = url
            SubscriptionSelection.sync(mSubscriptions, mSelectedUrl)
            publishSubs(sort = true)
            persistSubscriptions()
            if (previous != null) ToastUtils.showShort(getString(R.string.sub39_updated, previous.name))
            dialog.dismiss()
        }
    }

    private fun persistSubscriptions(): Boolean =
        Hawk.put<List<Subscription>?>(HawkConfig.SUBSCRIPTIONS, mSubscriptions) &&
            Hawk.put(HawkConfig.API_URL, mSelectedUrl)

    override fun onPause() {
        super.onPause()
        persistSubscriptions()
    }

    override fun finish() {
        // 必须在跳转 MainActivity 之前落盘，避免 finish() 早于 onPause() 导致首页读到旧订阅地址
        persistSubscriptions()
        if (mBeforeUrl != mSelectedUrl || reloadCurrent) {
            reloadCurrent = false
            mBeforeUrl = mSelectedUrl
            val intent = Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtra(MainActivity.EXTRA_TAB, 0)
                putExtra(MainActivity.EXTRA_RELOAD_HOME, true)
                putExtra(IntentKey.CACHE_CONFIG_CHANGED, false)
            }
            startActivity(intent)
            overridePendingTransition(R.anim.fade_in, R.anim.fade_out)
        }
        super.finish()
    }

    override fun onDestroy() {
        addDialog?.dismiss()
        super.onDestroy()
        OkGo.getInstance().cancelTag(this)
    }
}
