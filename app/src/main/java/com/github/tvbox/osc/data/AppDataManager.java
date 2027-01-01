package com.github.tvbox.osc.data;

import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import androidx.room.Room;
import androidx.room.RoomDatabase;
import androidx.room.migration.Migration;
import androidx.sqlite.db.SupportSQLiteDatabase;

import com.github.tvbox.osc.base.App;
import com.github.tvbox.osc.cache.RoomDataManger;
import com.github.tvbox.osc.cache.VodRecord;
import com.github.tvbox.osc.util.FileUtils;

import java.io.File;
import java.io.IOException;
import java.util.function.Function;


/**
 * 类描述:
 *
 * @author pj567
 * @since 2020/5/15
 */
public class AppDataManager {
    private static final int DB_FILE_VERSION = 3;
    private static final String DB_NAME = "tvbox";
    private static AppDataManager manager;
    private static AppDataBase dbInstance;

    private AppDataManager() {
    }

    public static void init() {
        if (manager == null) {
            synchronized (AppDataManager.class) {
                if (manager == null) {
                    manager = new AppDataManager();
                }
            }
        }
    }

    static final Migration MIGRATION_1_2 = new Migration(1, 2) {
        @Override
        public void migrate(SupportSQLiteDatabase database) {
            // 应用内缓存(离线缓存)任务表
            database.execSQL("CREATE TABLE IF NOT EXISTS `downloadEpisode` (" +
                    "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                    "`sourceKey` TEXT, " +
                    "`vodId` TEXT, " +
                    "`vodName` TEXT, " +
                    "`vodPic` TEXT, " +
                    "`flag` TEXT, " +
                    "`episodeName` TEXT, " +
                    "`episodeIndex` INTEGER NOT NULL, " +
                    "`rawUrl` TEXT, " +
                    "`resolvedUrl` TEXT, " +
                    "`headersJson` TEXT, " +
                    "`mediaType` INTEGER NOT NULL, " +
                    "`localDir` TEXT, " +
                    "`localFilePath` TEXT, " +
                    "`totalBytes` INTEGER NOT NULL, " +
                    "`downloadedBytes` INTEGER NOT NULL, " +
                    "`status` INTEGER NOT NULL, " +
                    "`errMsg` TEXT, " +
                    "`createTime` INTEGER NOT NULL, " +
                    "`updateTime` INTEGER NOT NULL)");
        }
    };

    static String dbPath() {
        return DB_NAME + ".v" + DB_FILE_VERSION + ".db";
    }

    public static synchronized AppDataBase get() {
        if (manager == null) throw new RuntimeException("AppDataManager is no init");
        if (dbInstance == null) dbInstance = openDatabase(dbPath());
        return dbInstance;
    }

    private static AppDataBase openDatabase(String name) {
        return Room.databaseBuilder(App.getInstance(), AppDataBase.class, name)
                .setJournalMode(RoomDatabase.JournalMode.TRUNCATE)
                .addMigrations(MIGRATION_1_2)
                .allowMainThreadQueries()
                .build();
    }

    /** 备份只复制历史和收藏，设备上的下载任务、缓存数据和文件路径不参与迁移。 */
    public static synchronized boolean backup(File path) throws IOException {
        AppDataBase source = get();
        SupportSQLiteDatabase database = source.getOpenHelper().getReadableDatabase();
        File directory = App.getInstance().getDatabasePath(dbPath()).getParentFile();
        if (directory == null) throw new IOException("数据库目录不可用");
        File temp = File.createTempFile("backup-", ".db", directory);
        try {
            AppDataBase snapshot = openDatabase(temp.getName());
            try {
                source.runInTransaction(() -> transferLibrary(database::query, snapshot, () -> {}));
            } finally {
                snapshot.close();
            }
            FileUtils.copyFile(temp, path);
            return path.length() > 0;
        } finally {
            SQLiteDatabase.deleteDatabase(temp);
        }
    }

    private static final String HISTORY = "SELECT id,vodId,updateTime,sourceKey,dataJson FROM vodRecord";
    private static final String FAVORITES = "SELECT id,vodId,updateTime,sourceKey,name,pic FROM vodCollect";

    /** 在覆盖确认前检查旧库中每条记录，避免把用户看不到的损坏数据计入预览。 */
    static LibraryCounts inspect(File path) throws IOException {
        if (!path.isFile() || path.length() == 0) throw new IOException("缺少数据库备份");
        try (SQLiteDatabase source = SQLiteDatabase.openDatabase(path.getPath(), null, SQLiteDatabase.OPEN_READONLY);
             Cursor integrity = source.rawQuery("PRAGMA quick_check", null);
             Cursor tables = source.rawQuery("SELECT count(*) FROM sqlite_master WHERE type='table' "
                     + "AND name IN ('vodRecord','vodCollect')", null)) {
            if (!integrity.moveToFirst() || !"ok".equals(integrity.getString(0))
                    || source.getVersion() < 1 || source.getVersion() > 2
                    || !tables.moveToFirst() || tables.getInt(0) != 2)
                throw new IOException("数据库备份不完整或版本不兼容");
            return new LibraryCounts(inspectRows(source, true), inspectRows(source, false));
        }
    }

    static final class LibraryCounts {
        final int history, favorites;

        LibraryCounts(int history, int favorites) {
            this.history = history;
            this.favorites = favorites;
        }
    }

    private static int inspectRows(SQLiteDatabase source, boolean history) throws IOException {
        try (Cursor rows = source.rawQuery(history ? HISTORY : FAVORITES, null)) {
            int count = 0;
            while (rows.moveToNext()) {
                if (rows.getType(0) != Cursor.FIELD_TYPE_INTEGER || rows.getLong(0) <= 0
                        || rows.getLong(0) > Integer.MAX_VALUE || rows.getType(2) != Cursor.FIELD_TYPE_INTEGER
                        || rows.isNull(1) || rows.getString(1).trim().isEmpty()
                        || rows.isNull(4) || rows.getString(4).trim().isEmpty()) {
                    throw new IOException("备份含无效片库记录");
                }
                if (history) {
                    VodRecord record = new VodRecord();
                    record.sourceKey = rows.getString(3);
                    record.dataJson = rows.getString(4);
                    if (!RoomDataManger.isReadableHistory(record)) throw new IOException("备份含损坏的历史记录");
                }
                count++;
            }
            return count;
        }
    }

    /** 只接受已检查的私有副本。任一表读取、写入或配置应用失败都会回滚。 */
    static synchronized void restore(File path, Runnable applySettings) {
        try (SQLiteDatabase source = SQLiteDatabase.openDatabase(path.getPath(), null, SQLiteDatabase.OPEN_READONLY)) {
            transferLibrary(sql -> source.rawQuery(sql, null), get(), applySettings);
        }
    }

    private static void transferLibrary(Function<String, Cursor> query, AppDataBase destination, Runnable applySettings) {
        destination.runInTransaction(() -> {
            SupportSQLiteDatabase db = destination.getOpenHelper().getWritableDatabase();
            db.execSQL("DELETE FROM vodRecord");
            db.execSQL("DELETE FROM vodCollect");
            try (Cursor rows = query.apply(HISTORY)) {
                while (rows.moveToNext()) {
                    db.execSQL("INSERT INTO vodRecord (id,vodId,updateTime,sourceKey,dataJson) VALUES (?,?,?,?,?)",
                            new Object[]{rows.getInt(0), rows.getString(1), rows.getLong(2), rows.getString(3), rows.getString(4)});
                }
            }
            try (Cursor rows = query.apply(FAVORITES)) {
                while (rows.moveToNext()) {
                    db.execSQL("INSERT INTO vodCollect (id,vodId,updateTime,sourceKey,name,pic) VALUES (?,?,?,?,?,?)",
                            new Object[]{rows.getInt(0), rows.getString(1), rows.getLong(2), rows.getString(3), rows.getString(4), rows.getString(5)});
                }
            }
            applySettings.run();
        });
    }
}
