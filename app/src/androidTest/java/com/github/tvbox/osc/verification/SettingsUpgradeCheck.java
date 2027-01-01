package com.github.tvbox.osc.verification;

import android.app.Instrumentation;
import android.content.Context;
import android.content.pm.ApplicationInfo;

import com.github.tvbox.osc.bean.Subscription;
import com.orhanobut.hawk.Hawk;

import java.util.ArrayList;
import java.util.List;

/** 仅使用旧版已有的业务类型，跨两次独立的 instrumentation 进程检查覆盖升级。 */
public final class SettingsUpgradeCheck {
    private static final String PREFIX = "__lumaplay_upgrade_test_34.";
    private static final String TITLE = PREFIX + "title";
    private static final String ENABLED = PREFIX + "enabled";
    private static final String NUMBER = PREFIX + "number";
    private static final String LIST = PREFIX + "list";
    private static final String[] KEYS = {TITLE, ENABLED, NUMBER, LIST};

    private SettingsUpgradeCheck() {}

    public static String seed(Instrumentation t) {
        requireDebug(t);
        for (String key : KEYS) check(!Hawk.contains(key), "Refusing to overwrite " + key);
        try {
            write(false);
            assertValues(false);
        } catch (RuntimeException | AssertionError failed) {
            clear();
            throw failed;
        }
        return "Seeded and read four isolated Hawk values for the upgrade";
    }

    public static String verify(Instrumentation t) {
        requireDebug(t);
        assertValues(false);
        write(true);
        assertValues(true);
        clear();
        return "Verified legacy and rewritten Unicode, Boolean, Integer and Subscription list; removed all four test keys";
    }

    private static void requireDebug(Instrumentation t) {
        Context app = t.getTargetContext();
        check("com.lumaplay.app.debug".equals(app.getPackageName())
                && (app.getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0,
                "Use the dedicated debug installation");
    }

    private static void write(boolean updated) {
        List<Subscription> items = new ArrayList<>();
        Subscription first = new Subscription("星河影院", "fixture-a").setChecked(!updated);
        first.setTop(updated);
        items.add(first);
        Subscription second = new Subscription("山海剧场", "fixture-b").setChecked(updated);
        second.setTop(!updated);
        items.add(second);
        check(Hawk.put(TITLE, updated ? "更新后的片单" : "我的中文片单"), TITLE);
        check(Hawk.put(ENABLED, !updated), ENABLED);
        check(Hawk.put(NUMBER, updated ? 271828 : 314159), NUMBER);
        check(Hawk.put(LIST, items), LIST);
    }

    private static void assertValues(boolean updated) {
        check((updated ? "更新后的片单" : "我的中文片单").equals(Hawk.get(TITLE)), TITLE);
        check(Boolean.valueOf(!updated).equals(Hawk.get(ENABLED)), ENABLED);
        check(Integer.valueOf(updated ? 271828 : 314159).equals(Hawk.get(NUMBER)), NUMBER);
        Object stored = Hawk.get(LIST);
        check(stored instanceof List && ((List<?>) stored).size() == 2, LIST);
        List<?> items = (List<?>) stored;
        checkItem(items.get(0), "星河影院", "fixture-a", !updated, updated);
        checkItem(items.get(1), "山海剧场", "fixture-b", updated, !updated);
    }

    private static void checkItem(Object value, String name, String id, boolean checked, boolean pinned) {
        check(value instanceof Subscription, "Wrong subscription type");
        Subscription item = (Subscription) value;
        check(name.equals(item.getName()) && id.equals(item.getUrl())
                && item.isChecked() == checked && item.isTop() == pinned, "Wrong subscription values");
    }

    private static void clear() {
        for (String key : KEYS) Hawk.delete(key);
        for (String key : KEYS) check(!Hawk.contains(key), "Failed to remove " + key);
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
