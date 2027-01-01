package com.github.tvbox.osc.download;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.regex.Pattern;

import okhttp3.Headers;

/** 与未完成的视频同目录，只保存总长和 If-Range 校验值。 */
final class ResumeMetadata {
    static final ResumeMetadata EMPTY = new ResumeMetadata(-1, "");
    private static final Pattern STRONG = Pattern.compile("\"[!#-~]{0,1024}\"");
    private final String validator;
    final long total;

    private ResumeMetadata(long total, String validator) {
        this.total = total;
        this.validator = validator;
    }

    static ResumeMetadata from(Headers headers, long total) {
        String tag = headers.get("ETag");
        if (tag != null && STRONG.matcher(tag).matches()) return new ResumeMetadata(total, tag);
        String date = headers.get("Last-Modified");
        return new ResumeMetadata(total, validDate(date) ? date : "");
    }

    private static boolean validDate(String value) {
        return value != null && value.length() <= 64 && value.endsWith(" GMT")
                && Headers.of("Last-Modified", value).getDate("Last-Modified") != null;
    }

    String ifRange() {
        return validator.isEmpty() ? null : validator;
    }

    boolean matches(Headers headers, long length) {
        if (total > 0 && length != total) return false;
        if (validator.isEmpty()) return true;
        return validator.equals(headers.get(validator.startsWith("\"") ? "ETag" : "Last-Modified"));
    }

    static File file(File target) {
        return new File(target.getPath() + ".resume");
    }

    static ResumeMetadata read(File target) {
        File meta = file(target);
        if (!meta.isFile()) return EMPTY;
        try (DataInputStream in = new DataInputStream(new FileInputStream(meta))) {
            long total = in.readLong();
            String value = in.readUTF();
            if ((total == -1 || total > 0) && in.read() == -1
                    && (value.isEmpty() || STRONG.matcher(value).matches() || validDate(value))) {
                return new ResumeMetadata(total, value);
            }
        } catch (IOException | IllegalArgumentException ignored) {
            // 写入元数据时进程中止。新响应通过检查之前保留原文件。
        }
        return null;
    }

    void write(File target) throws IOException {
        try (DataOutputStream out = new DataOutputStream(new FileOutputStream(file(target)))) {
            out.writeLong(total);
            out.writeUTF(validator);
        }
    }
}
