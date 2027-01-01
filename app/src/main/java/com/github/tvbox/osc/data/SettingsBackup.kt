package com.github.tvbox.osc.data

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import com.github.tvbox.osc.base.App
import com.github.tvbox.osc.cache.Cache
import com.github.tvbox.osc.download.DownloadTaskManager
import org.json.JSONObject
import java.io.Closeable
import java.io.File
import java.io.OutputStream
import java.util.UUID

internal object SettingsBackup {
    enum class Action { EXPORT, RESTORE, LEGACY }
    private val app get() = App.getInstance()
    private val prefs get() = app.getSharedPreferences("Hawk2", Context.MODE_PRIVATE)
    private val journal get() = File(app.noBackupFilesDir, "library-restore.json")
    private const val CIPHER = "cipher_key"

    fun export(uri: Uri) {
        require(uri.scheme == "content")
        exportTo { checkNotNull(app.contentResolver.openOutputStream(uri, "wt")) }
    }

    @Synchronized
    fun exportTo(open: () -> OutputStream) {
        val dir = workDir()
        try {
            val backup = BackupArchive(dir)
            val config = JSONObject(prefs.all)
            val crypto = app.getSharedPreferences("crypto.KEY_256", Context.MODE_PRIVATE)
            config.put(CIPHER, requireNotNull(crypto.getString(CIPHER, null)))
            val raw = config.toString()
            BackupPreferences.prepare(app, raw)
            backup.settings.writeText(raw)
            check(AppDataManager.backup(backup.database))
            AppDataManager.inspect(backup.database)
            backup.write(open)
        } finally {
            dir.deleteRecursively()
        }
    }

    fun preview(action: Action, uri: Uri): Plan {
        require(uri.scheme == "content" && action != Action.EXPORT)
        val resolver = app.contentResolver
        return stage { backup ->
            if (action == Action.LEGACY) {
                val names = legacyFiles(uri)
                backup.readLegacy { name -> checkNotNull(resolver.openInputStream(names.getValue(name))) }
            } else {
                backup.read(checkNotNull(resolver.openInputStream(uri)))
            }
        }
    }

    private fun workDir() = File(app.cacheDir, "backup-" + UUID.randomUUID()).also { check(it.mkdir()) }

    // 只从文档提供程序读取一次。确认后使用同一份已检查的副本，取消时释放。
    fun stage(read: (BackupArchive) -> Unit): Plan {
        val dir = workDir()
        val backup = BackupArchive(dir)
        try {
            read(backup)
            val prepared = BackupPreferences.prepare(app, backup.settings.readText())
            check(backup.settings.delete())
            val counts = AppDataManager.inspect(backup.database)
            val db = AppDataManager.get()
            return Plan(dir, backup.database, prepared, counts.history, counts.favorites,
                db.vodRecordDao.count, db.vodCollectDao.count)
        } catch (failure: Throwable) {
            dir.deleteRecursively()
            throw failure
        }
    }

    class Plan internal constructor(
        private val dir: File, private val database: File, private val prepared: BackupPreferences.Prepared,
        val history: Int, val favorites: Int, val currentHistory: Int, val currentFavorites: Int
    ) : Closeable {
        val subscriptions get() = prepared.subscriptions
        val missingFiles get() = prepared.missingFiles

        @Synchronized fun restore() {
            check(database.isFile)
            use { commit(database, prepared.values) }
        }

        @Synchronized override fun close() {
            dir.deleteRecursively()
        }
    }

    // 兼容旧版 tvbox_backup 下含 hawk 和 sqlite 的单次备份目录，不遍历其他目录。
    private fun legacyFiles(tree: Uri): Map<String, Uri> {
        val names = mutableMapOf<String, Uri>()
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val columns = arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_DOCUMENT_ID)
        app.contentResolver.query(children, columns, null, null, null)?.use { cursor ->
            while (cursor.moveToNext()) {
                val name = cursor.getString(0)
                if (name == "hawk" || name == "sqlite") {
                    require(name !in names)
                    names[name] = DocumentsContract.buildDocumentUriUsingTree(tree, cursor.getString(1))
                }
            }
        }
        return names
    }

    // Room 事务中写入只属于本次恢复的标记。若进程在提交前退出，
    // 下次启动找不到标记，先还原旧偏好再初始化 Hawk。密钥始终留在本机。
    @Synchronized
    private fun commit(database: File, values: Map<String, String>) {
        check(!DownloadTaskManager.get().isBusyForRestore())
        recover()
        val marker = Cache().apply { key = "restore-" + UUID.randomUUID() }
        val undo = JSONObject().put("marker", marker.key).put("previous", JSONObject(prefs.all))
        val target = journal
        val temp = File(target.parentFile, target.name + ".tmp")
        try {
            temp.outputStream().use {
                it.write(undo.toString().toByteArray())
                it.fd.sync()
            }
            check(temp.renameTo(target))
        } finally {
            temp.delete()
        }
        try {
            AppDataManager.restore(database) {
                AppDataManager.get().cacheDao.save(marker)
                replace(values)
            }
        } finally {
            recover()
        }
    }

    @JvmStatic @Synchronized
    fun recover() {
        val file = journal
        if (!file.isFile) return
        val undo = JSONObject(file.readText())
        val dao = AppDataManager.get().cacheDao
        val marker = dao.getCache(undo.getString("marker"))
        if (marker == null) {
            val previous = undo.getJSONObject("previous")
            replace(previous.keys().asSequence().associateWith { previous.getString(it) })
        }
        check(file.delete())
        if (marker != null) dao.delete(marker)
    }

    private fun replace(values: Map<String, String>) {
        val edit = prefs.edit().clear()
        values.forEach { (key, value) -> edit.putString(key, value) }
        check(edit.commit())
    }
}
