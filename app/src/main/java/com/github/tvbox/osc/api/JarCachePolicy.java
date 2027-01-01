package com.github.tvbox.osc.api;

import android.system.Os;

import com.github.tvbox.osc.util.MD5;
import com.lzy.okgo.OkGo;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.concurrent.TimeUnit;

import okhttp3.Response;

public final class JarCachePolicy {
    private JarCachePolicy() {}

    static boolean canReuse(File cache, boolean useCache, String md5, long nowMillis) {
        if (!cache.isFile() || cache.length() == 0 || cache.canWrite()) return false;
        if (!md5.isEmpty()) return md5.equalsIgnoreCase(MD5.getFileMd5(cache));
        if (useCache) return true;
        long modified = cache.lastModified();
        return modified > 0 && modified <= nowMillis
                && nowMillis - modified < TimeUnit.DAYS.toMillis(1);
    }

    /** Android 14 起加载动态代码时必须只读。先打开文件描述符，再移除写权限，最后写数据。 */
    static File stage(File cache, InputStream input, String expectedMd5) throws IOException {
        File tmp = File.createTempFile("extension-", ".tmp", cache.getParentFile());
        boolean verified = false;
        try {
            try (FileOutputStream output = new FileOutputStream(tmp)) {
                if (!tmp.setReadOnly()) throw new IOException("无法创建只读扩展");
                byte[] buffer = new byte[8192];
                int length;
                while ((length = input.read(buffer)) != -1) output.write(buffer, 0, length);
            }
            if (tmp.length() == 0 || (!expectedMd5.isEmpty()
                    && !expectedMd5.equalsIgnoreCase(MD5.getFileMd5(tmp)))) {
                throw new IOException("扩展为空或与配置声明的校验值不一致");
            }
            verified = true;
            return tmp;
        } finally {
            if (!verified) discard(tmp);
        }
    }

    static void discard(File tmp) {
        // Windows JVM 测试环境删除只读临时文件前需取消只读属性。
        if (!tmp.delete() && File.separatorChar == '\\' && tmp.setWritable(true)) tmp.delete();
    }

    /** 站点独立扩展仅在命中指定校验值时复用，不沿用旧版可写缓存。 */
    public static void refreshSiteJar(String url, File cache, String md5) throws Exception {
        if (!md5.isEmpty() && canReuse(cache, true, md5, System.currentTimeMillis())) return;
        try (Response response = OkGo.<File>get(url).execute()) {
            if (!response.isSuccessful() || response.body() == null) throw new IOException("扩展请求失败");
            File tmp = stage(cache, response.body().byteStream(), md5);
            try {
                Os.rename(tmp.getAbsolutePath(), cache.getAbsolutePath());
            } finally {
                discard(tmp);
            }
        }
    }
}
