package com.github.tvbox.osc.verification;

import android.app.Instrumentation;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.sqlite.SQLiteDatabase;

import com.github.tvbox.osc.bean.Subscription;
import com.github.tvbox.osc.cache.Cache;
import com.github.tvbox.osc.cache.DownloadEpisode;
import com.github.tvbox.osc.data.AppDataBase;
import com.github.tvbox.osc.data.AppDataManager;
import com.github.tvbox.osc.data.SettingsBackup;
import com.github.tvbox.osc.util.HawkConfig;
import com.orhanobut.hawk.Hawk;

import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Map;
import java.util.UUID;

import kotlin.Unit;

/** Use an empty, disposable, named AVD. No document URI or backup contents leave the app. */
final class BackupCheck {
    private static final SettingsBackup BACKUP = SettingsBackup.INSTANCE;
    private static final String TEST = "__lumaplay_restore_test";

    static String run(Instrumentation test) throws Exception {
        Context app = test.getTargetContext();
        SharedPreferences prefs = app.getSharedPreferences("Hawk2", Context.MODE_PRIVATE);
        SharedPreferences keys = app.getSharedPreferences("crypto.KEY_256", Context.MODE_PRIVATE);
        Map<String, ?> before = prefs.getAll();
        Map<String, ?> deviceKeys = keys.getAll();
        check(!Hawk.contains(TEST) && Hawk.get(HawkConfig.API_URL, "").isEmpty()
                && Hawk.get(HawkConfig.SUBSCRIPTIONS, Collections.emptyList()).isEmpty()
                && Hawk.get(HawkConfig.LIVE_URL, "").isEmpty(), "Use an empty debug emulator");
        String token = UUID.randomUUID().toString().replace("-", "").substring(0, 16);
        // This checks debug identity, emulator hardware and emptiness of all four tables.
        LibraryFixture.run(test, "library-seed", token);
        AppDataBase db = AppDataManager.get();
        DownloadEpisode task = new DownloadEpisode();
        task.status = DownloadEpisode.STATUS_PAUSED;
        task.vodId = token;
        task.downloadedBytes = 4096;
        Cache cache = new Cache();
        cache.key = token;
        cache.data = new byte[]{4, 8};
        try {
            db.getCacheDao().save(cache);
            task.setId((int) db.getDownloadEpisodeDao().insert(task));
            String address = "local://" + token + token + token + token;
            ArrayList<Subscription> items = new ArrayList<>();
            items.add(new Subscription("测试", address).setChecked(true));
            check(Hawk.put(HawkConfig.SUBSCRIPTIONS, items) && Hawk.put(HawkConfig.API_URL, address)
                    && Hawk.put(TEST, "中文片单"), "Cannot stage backup preferences");
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            BACKUP.exportTo(() -> output);
            byte[] bytes = output.toByteArray();
            LibraryFixture.run(test, "library-cleanup", token);
            check(Hawk.put(TEST, "changed"), "Cannot stage current settings");
            try (SettingsBackup.Plan plan = preview(bytes)) {
                check(plan.getHistory() == 4 && plan.getFavorites() == 4 && plan.getCurrentHistory() == 0
                        && plan.getCurrentFavorites() == 0 && plan.getSubscriptions() == 1
                        && plan.getMissingFiles() == 1, "Preview count mismatch");
            }
            unchanged(db);
            reject(() -> preview(Arrays.copyOf(bytes, bytes.length / 2)));
            reject(() -> BACKUP.stage(archive -> {
                archive.read(new ByteArrayInputStream(bytes));
                try (SQLiteDatabase sqlite = SQLiteDatabase.openDatabase(archive.getDatabase().getPath(),
                        null, SQLiteDatabase.OPEN_READWRITE)) {
                    sqlite.execSQL("UPDATE vodRecord SET dataJson='{}'");
                }
                return Unit.INSTANCE;
            }));
            unchanged(db);
            check(Hawk.put(HawkConfig.DOWNLOAD_WIFI_ONLY, "bad type"), "Cannot stage invalid preference");
            try {
                BACKUP.exportTo(() -> { throw new AssertionError("Opened output for an invalid setting"); });
                throw new AssertionError("Bad preference not detected");
            } catch (IllegalArgumentException expected) {
                check(Hawk.put(HawkConfig.DOWNLOAD_WIFI_ONLY, false), "Cannot repair test preference");
            }
            preview(bytes).restore();
            check("中文片单".equals(Hawk.get(TEST)) && deviceKeys.equals(keys.getAll()), "Wrong preference or key");
            check(LibraryFixture.run(test, "library-verify", token).contains("fields=verified"), "Wrong records");
            check(db.getDownloadEpisodeDao().get(task.getId()).downloadedBytes == 4096
                    && Arrays.equals(db.getCacheDao().getCache(token).data, cache.data), "Local data overwritten");
            testInterruption(app, db, prefs, token);
            return "ZIP preview, cancel, truncated ZIP, invalid history, wrong setting type, 4+4 rows, "
                    + "subscription, missing file, unchanged device key, paused download and cache, both recovery states verified";
        } finally {
            SharedPreferences.Editor edit = prefs.edit();
            for (String key : new String[]{TEST, HawkConfig.SUBSCRIPTIONS, HawkConfig.API_URL,
                    HawkConfig.DOWNLOAD_WIFI_ONLY}) edit.putString(key, (String) before.get(key));
            check(edit.commit(), "Test preference cleanup failed");
            if (task.getId() > 0) db.getDownloadEpisodeDao().delete(task);
            db.getCacheDao().delete(cache);
            LibraryFixture.run(test, "library-cleanup", token);
        }
    }

    private static void testInterruption(Context app, AppDataBase db, SharedPreferences prefs, String token)
            throws Exception {
        File journal = new File(app.getNoBackupFilesDir(), "library-restore.json");
        Cache mark = new Cache();
        mark.key = "restore-" + token;
        try {
            for (boolean committed : new boolean[]{false, true}) {
                check(!journal.exists(), "Unexpected restore in progress");
                JSONObject undo = new JSONObject().put("marker", mark.key).put("previous", new JSONObject(prefs.getAll()));
                try (FileOutputStream out = new FileOutputStream(journal)) {
                    out.write(undo.toString().getBytes(StandardCharsets.UTF_8));
                }
                if (committed) db.getCacheDao().save(mark);
                check(Hawk.put(TEST, "changed"), "Cannot stage interrupted write");
                SettingsBackup.recover();
                SettingsBackup.recover();
                check((committed ? "changed" : "中文片单").equals(Hawk.get(TEST))
                        && !journal.exists() && db.getCacheDao().getCache(mark.key) == null, "Recovery failed");
            }
        } finally {
            SettingsBackup.recover();
            db.getCacheDao().delete(mark);
        }
    }

    private static SettingsBackup.Plan preview(byte[] bytes) {
        return BACKUP.stage(archive -> {
            archive.read(new ByteArrayInputStream(bytes));
            return Unit.INSTANCE;
        });
    }

    private interface Read { SettingsBackup.Plan open(); }

    private static void reject(Read read) {
        try (SettingsBackup.Plan ignored = read.open()) {
            throw new AssertionError("Accepted corrupt backup");
        } catch (Exception expected) {
            // Every rejection must also leave library and settings untouched.
        }
    }

    private static void unchanged(AppDataBase db) {
        check("changed".equals(Hawk.get(TEST)) && db.getVodRecordDao().getCount() == 0
                && db.getVodCollectDao().getCount() == 0, "Changed state without confirmation");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
