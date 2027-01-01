package com.github.tvbox.osc.verification;

import android.app.Instrumentation;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.database.Cursor;
import android.os.Build;

import com.github.tvbox.osc.bean.VodInfo;
import com.github.tvbox.osc.cache.LibraryEntry;
import com.github.tvbox.osc.cache.RoomDataManger;
import com.github.tvbox.osc.cache.VodCollect;
import com.github.tvbox.osc.cache.VodRecord;
import com.github.tvbox.osc.data.AppDataBase;
import com.github.tvbox.osc.data.AppDataManager;
import com.google.gson.Gson;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Dedicated AVD only. The token is part of the synthetic video IDs, never a site name. */
final class LibraryFixture {
    private static final String[] SITES = {"North", "South", "East", "West"};
    private static final String[] TITLES = {"Orbit", "Orbit", "Forest", "River"};
    private static final String HISTORY = "vodRecord";
    private static final String COLLECT = "vodCollect";
    private final AppDataBase db;
    private final String prefix;

    static String run(Instrumentation test, String suite, String token) {
        Context app = test.getTargetContext();
        check("com.lumaplay.app.debug".equals(app.getPackageName())
                        && (app.getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0
                        && ("ranchu".equals(Build.HARDWARE) || "goldfish".equals(Build.HARDWARE)),
                "A dedicated Android emulator with the debug APK is required");
        check(token.matches("[0-9a-f]{16}"), "Expected a 16-digit lowercase hexadecimal fixture ID");
        return new LibraryFixture(token).execute(suite);
    }

    private LibraryFixture(String token) {
        db = AppDataManager.get();
        prefix = "lumaplay-library-" + token + "-";
    }

    private String execute(String suite) {
        // Check emptiness and insert under the same lock. The bulk test always rolls back,
        // including sequence counters. Failed assertions roll back normal changes too.
        db.beginTransaction();
        try {
            switch (suite) {
                case "library-seed":
                    seed();
                    break;
                case "library-bulk":
                    seed();
                    verifyBulkDelete();
                    return "bulk-delete verified and rolled back";
                case "library-cleanup":
                    removeOwnRows(HISTORY);
                    removeOwnRows(COLLECT);
                    check(keys(HISTORY).isEmpty() && keys(COLLECT).isEmpty(), "Fixture cleanup failed");
                    break;
                case "library-verify":
                    break;
                default:
                    throw new IllegalArgumentException("Unknown library operation");
            }
            String history = keys(HISTORY);
            String collect = keys(COLLECT);
            boolean complete = "library-verify".equals(suite) && "ABCD".equals(history) && "ABCD".equals(collect);
            if (complete) verifyFields();
            db.setTransactionSuccessful();
            return "history=" + label(history) + " collect=" + label(collect)
                    + " historyCount=" + history.length() + " collectCount=" + collect.length()
                    + (complete ? " fields=verified" : "");
        } finally {
            db.endTransaction();
        }
    }

    private void verifyFields() {
        List<VodRecord> records = db.getVodRecordDao().getPage(5, 0);
        List<VodCollect> favorites = db.getVodCollectDao().getAll();
        check(records.size() == 4 && favorites.size() == 4, "Unexpected library size");
        Gson gson = new Gson();
        for (int i = 0; i < SITES.length; i++) {
            VodRecord r = records.get(i);
            VodCollect f = favorites.get(i);
            VodInfo v = gson.fromJson(r.dataJson, VodInfo.class);
            check((prefix + TITLES[i]).equals(r.vodId) && r.vodId.equals(f.vodId)
                    && SITES[i].equals(r.sourceKey) && SITES[i].equals(f.sourceKey)
                    && TITLES[i].equals(f.name) && r.updateTime == f.updateTime
                    && r.updateTime == records.get(0).updateTime - i * 60_000L, "Wrong library order or identity");
            check(v != null && TITLES[i].equals(v.name) && SITES[i].equals(v.sourceKey)
                    && r.vodId.equals(v.id) && v.playIndex == i && ("第" + (i + 1) + "集").equals(v.playNote),
                    "Wrong episode or history metadata");
        }
    }

    private void seed() {
        try (Cursor cursor = db.query("SELECT EXISTS(SELECT 1 FROM vodRecord)"
                + " OR EXISTS(SELECT 1 FROM vodCollect) OR EXISTS(SELECT 1 FROM downloadEpisode)"
                + " OR EXISTS(SELECT 1 FROM cache)", new Object[0])) {
            check(cursor.moveToFirst() && cursor.getInt(0) == 0, "Fixture requires an empty debug database");
        }
        long now = System.currentTimeMillis();
        Gson gson = new Gson();
        for (int i = 0; i < SITES.length; i++) {
            VodInfo video = new VodInfo();
            video.id = prefix + TITLES[i];
            video.name = TITLES[i];
            video.sourceKey = SITES[i];
            video.storageKey = SITES[i];
            video.playNote = "第" + (i + 1) + "集";
            video.playIndex = i;
            video.pic = "";

            VodRecord record = new VodRecord();
            record.sourceKey = video.sourceKey;
            record.vodId = video.id;
            record.dataJson = gson.toJson(video);
            record.updateTime = now - i * 60_000L;
            db.getVodRecordDao().insert(record);

            VodCollect collect = new VodCollect();
            collect.sourceKey = video.sourceKey;
            collect.vodId = video.id;
            collect.name = video.name;
            collect.pic = "";
            collect.updateTime = record.updateTime;
            db.getVodCollectDao().insert(collect);
        }
        check("ABCD".equals(keys(HISTORY)) && "ABCD".equals(keys(COLLECT)), "Incomplete fixture");
        List<LibraryEntry> entries = RoomDataManger.getLibraryHistory();
        check(entries.size() == SITES.length, "Incorrect history size");
        for (int i = 0; i < entries.size(); i++) {
            LibraryEntry entry = entries.get(i);
            check(entry.rowId == rowId(HISTORY, i) && SITES[i].equals(entry.video.sourceKey)
                    && TITLES[i].equals(entry.video.name) && entry.updatedAt == now - i * 60_000L,
                    "Incorrect history order or identity");
        }
    }

    // Exercise multiple SQLite batches and duplicate selections without creating more videos.
    private List<Integer> batch(String table, int first, int last) {
        List<Integer> ids = new ArrayList<>(Collections.nCopies(1_000, rowId(table, first)));
        ids.add(rowId(table, last));
        return ids;
    }

    private void verifyBulkDelete() {
        check(RoomDataManger.deleteHistoryRows(batch(HISTORY, 0, 2)) == 2,
                "History deletion count");
        check("BD".equals(keys(HISTORY)) && "ABCD".equals(keys(COLLECT))
                && RoomDataManger.getLibraryHistory().size() == 2, "History deletion scope");
        check(RoomDataManger.deleteCollectRows(batch(COLLECT, 1, 3)) == 2,
                "Collection deletion count");
        check("BD".equals(keys(HISTORY)) && "AC".equals(keys(COLLECT)), "Collection deletion scope");
    }

    private Object[] identity(int index) {
        return new Object[]{prefix + TITLES[index], SITES[index]};
    }

    private int rowId(String table, int index) {
        try (Cursor cursor = db.query("SELECT id FROM " + table + " WHERE vodId=? AND sourceKey=?",
                identity(index))) {
            check(cursor.getCount() <= 1, "Duplicate fixture identity");
            return cursor.moveToFirst() ? cursor.getInt(0) : 0;
        }
    }

    private String keys(String table) {
        StringBuilder present = new StringBuilder();
        for (int i = 0; i < SITES.length; i++) {
            if (rowId(table, i) != 0) present.append((char) ('A' + i));
        }
        return present.toString();
    }

    private void removeOwnRows(String table) {
        for (int i = 0; i < SITES.length; i++) {
            db.getOpenHelper().getWritableDatabase().execSQL(
                    "DELETE FROM " + table + " WHERE vodId=? AND sourceKey=?", identity(i));
        }
    }

    private static String label(String keys) {
        return keys.isEmpty() ? "-" : keys;
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
