package com.github.tvbox.osc.verification;

import android.app.Activity;
import android.app.Instrumentation;
import android.os.Bundle;
import android.system.Os;
import android.system.OsConstants;
import android.util.Log;

import com.github.tvbox.osc.download.NetworkRecoveryCheck;
import com.github.tvbox.osc.download.OfflineDownloadCheck;
import com.github.tvbox.osc.download.OfflinePlaybackCheck;
import com.github.tvbox.osc.util.PlayerHelper;
import com.whl.quickjs.android.QuickJSLoader;
import com.whl.quickjs.wrapper.JSArray;
import com.whl.quickjs.wrapper.JSCallFunction;
import com.whl.quickjs.wrapper.JSObject;
import com.whl.quickjs.wrapper.QuickJSContext;

/** 只安装在专用模拟器上的独立测试 APK。 */
public final class DeviceChecks extends Instrumentation {
    private String suite;
    private String fixture;

    @Override public void onCreate(Bundle args) {
        super.onCreate(args);
        suite = args.getString("suite", "native");
        fixture = args.getString("fixture", "");
        start();
    }

    @Override public void onStart() {
        Bundle results = new Bundle();
        try {
            waitForIdleSync();
            if (!"com.lumaplay.app.debug".equals(getTargetContext().getPackageName())) {
                throw new AssertionError("Use the debug test application");
            }
            results.putLong("process_page_size", Os.sysconf(OsConstants._SC_PAGESIZE));
            String report;
            switch (suite) {
                case "backup":
                    report = BackupCheck.run(this);
                    break;
                case "library-seed":
                case "library-verify":
                case "library-cleanup":
                case "library-bulk":
                    report = LibraryFixture.run(this, suite, fixture);
                    break;
                case "settings-seed":
                    report = SettingsUpgradeCheck.seed(this);
                    break;
                case "settings-verify":
                    report = SettingsUpgradeCheck.verify(this);
                    break;
                case "native":
                    report = checkEngine();
                    break;
                case "live":
                    report = LivePlaybackCheck.run(this);
                    break;
                case "stream":
                    report = StreamCheck.run(this);
                    break;
                case "network":
                    report = NetworkRecoveryCheck.run(this);
                    break;
                case "playback":
                    report = OfflinePlaybackCheck.run(this);
                    break;
                case "offline":
                    report = OfflineDownloadCheck.run(this);
                    break;
                default:
                    throw new IllegalArgumentException("Unknown suite");
            }
            results.putString("passed", suite);
            results.putString("report", report);
            finish(Activity.RESULT_OK, results);
        } catch (Throwable failure) {
            results.putString("failure", Log.getStackTraceString(failure));
            finish(Activity.RESULT_CANCELED, results);
        }
    }

    // Captured with the 3.3.0 ARM64 library. Source: export default () => 'legacy-ok';
    private static final String LEGACY_MODULE = "AQIMb2xkLmpzEmxlZ2FjeS1vaw+kAwABAAAsAAAOAAYBoAEAAAABAQENAPgBAAkI6AIpvgBNFgAAAN8ppAMBAgEX/0NPTAADAAQe/0lDAA4CBgEAAAAAAQAABgAE0wAAACikAwEA/0NPTA8DAAAM/0lDAA==";

    private void stage(String label) {
        Bundle status = new Bundle();
        status.putString("step", label);
        sendStatus(1, status);
    }

    private String checkEngine() {
        stage("player initialization");
        PlayerHelper.init();
        boolean smallPages = Os.sysconf(OsConstants._SC_PAGESIZE) == 4096;
        if (PlayerHelper.supportsIjk() != smallPages
                || PlayerHelper.effectivePlayerType(1) != (smallPages ? 1 : 2)
                || PlayerHelper.effectivePlayerType(2) != 2
                || PlayerHelper.getExistPlayerTypes().contains(1) != smallPages) {
            throw new AssertionError("Unexpected IJK availability or Exo fallback");
        }
        stage("create runtime");
        QuickJSLoader.init();
        QuickJSContext ctx = QuickJSContext.create();
        try {
            stage("Java callback");
            ctx.getGlobalObject().set("echo", (JSCallFunction) values -> values[0]);
            expect("本地", ctx.evaluate("echo('本地')"));
            stage("JS object and array");
            JSObject data = ctx.createJSObject();
            JSArray items = ctx.createJSArray().push("第一集").push("第二集");
            data.set("items", items);
            if (!data.contains("items") || data.contains("absent")
                    || !java.util.Arrays.equals(data.getKeys(), new String[]{"items"})) {
                throw new AssertionError("Invalid object keys");
            }
            ctx.getGlobalObject().set("data", data);
            expect("第一集,第二集", ctx.evaluate("data.items.join(',')"));
            stage("compiled script");
            byte[] script = ctx.compile("globalThis.compiled = 21 * 2", "test.js");
            ctx.execute(script, "test.js");
            expect("42", ctx.evaluate("String(compiled)"));

            // 与 JsSpider 一样先载入命名模块，再由入口模块读取默认导出。
            ctx.setModuleLoader(new QuickJSContext.DefaultModuleLoader() {
                @Override public String getModuleStringCode(String name) {
                    if (name.equals("helper.js")) return "export const suffix = '-ok';";
                    throw new AssertionError("Unexpected import " + name);
                }
                @Override public String moduleNormalizeName(String base, String name) { return name; }
            });
            stage("source module");
            ctx.evaluateModule("import {suffix} from 'helper.js'; export default () => 'module' + suffix;", "probe.js");
            expect("module-ok", ctx.evaluate("__JS_SPIDER__"));
            ctx.evaluateModule("import f from 'probe.js'; globalThis.answer = f();", "root.js");
            expect("module-ok", ctx.evaluate("answer"));
            stage("named export and bytecode loader");
            byte[] helper = ctx.compileModule("export const item = 'local';", "generated.js");
            boolean[] requested = {false};
            ctx.setModuleLoader(new QuickJSContext.BytecodeModuleLoader() {
                @Override public byte[] getModuleBytecode(String name) {
                    if (name.equals("item.js")) {
                        requested[0] = true;
                        return helper;
                    }
                    throw new AssertionError("Unexpected import " + name);
                }
                @Override public String moduleNormalizeName(String base, String name) { return name; }
            });
            ctx.evaluateModule("import {item} from 'item.js'; export function __jsEvalReturn() {return item;}",
                    "named.js", "__jsEvalReturn");
            if (!requested[0]) throw new AssertionError("Bytecode loader skipped");
            expect("local", ctx.evaluate("__JS_SPIDER__"));
            stage("3.3.0 module bytecode");
            ctx.execute(android.util.Base64.decode(LEGACY_MODULE, android.util.Base64.DEFAULT), "renamed.js");
            ctx.evaluateModule("import f from 'renamed.js'; globalThis.legacy = f();", "legacy-root.js");
            expect("legacy-ok", ctx.evaluate("legacy"));
            return "QuickJS callback, Unicode, objects, arrays, scripts, module loaders, exports and 3.3.0 bytecode verified";
        } finally {
            stage("destroy runtime");
            ctx.destroy();
        }
    }

    private static void expect(String expected, Object actual) {
        if (!expected.equals(actual)) throw new AssertionError("Expected " + expected + ", got " + actual);
    }
}
