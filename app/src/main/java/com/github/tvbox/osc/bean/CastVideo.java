package com.github.tvbox.osc.bean;

import androidx.annotation.NonNull;

import com.android.cast.dlna.core.ICast;

import java.util.UUID;
import java.util.regex.Pattern;

import okhttp3.HttpUrl;

/** The cast target fetches the URL independently. Never forward player headers or login data. */
public final class CastVideo implements ICast {
    public enum Problem { NONE, UNSUPPORTED, PRIVATE }

    private static final Pattern SECRET = Pattern.compile(
            "(?i)(?:^|[?&;/|\\s])(?:authorization|bearer|user(?:name)?|pass(?:word|wd)?|pwd|"
                    + "(?:access|refresh|id|auth|api|play|x[-_]auth)?[-_]?token|session(?:id)?|"
                    + "cookie|headers?|auth(?:[-_]?key)?|(?:x[-_])?api[-_]?key|key|secret|signature|sign|sig|"
                    + "wssecret|hdnea|x[-_](?:amz|goog)[-_](?:signature|credential|security-token))\\s*[:=]"
                    + "|://[^/?#\\s]*@|\\|[^/?#\\s]*=|[\\r\\n\\x00]");

    private final String id = UUID.randomUUID().toString();
    private final String name;
    private final String url;
    private final Problem problem;

    public CastVideo(String name, String raw) {
        this.name = name == null ? "" : name;
        String address = raw == null ? "" : raw;
        int headers = address.indexOf('|');
        if (headers >= 0) address = address.substring(0, headers);
        int fragment = address.indexOf('#');
        if (fragment >= 0) address = address.substring(0, fragment);
        address = address.trim();

        HttpUrl parsed = HttpUrl.parse(address);
        if (parsed == null || !address.regionMatches(true, 0, parsed.scheme() + "://", 0, parsed.scheme().length() + 3)
                || address.indexOf('\\') >= 0 || localOnly(parsed.host())) {
            problem = Problem.UNSUPPORTED;
        } else if (containsCredentials(address, parsed)) {
            problem = Problem.PRIVATE;
        } else {
            problem = Problem.NONE;
        }
        url = problem == Problem.NONE ? parsed.toString() : "";
    }

    private static boolean containsCredentials(String address, HttpUrl parsed) {
        if (!parsed.username().isEmpty() || !parsed.password().isEmpty() || SECRET.matcher(address).find()) return true;
        for (String segment : parsed.pathSegments()) {
            if (SECRET.matcher(segment).find()) return true;
        }
        String query = parsed.query();
        return query != null && SECRET.matcher(query).find();
    }

    private static boolean localOnly(String host) {
        if (host.endsWith(".")) host = host.substring(0, host.length() - 1);
        return host.equals("localhost") || host.endsWith(".localhost") || host.startsWith("127.")
                || host.equals("0.0.0.0") || host.equals("::1") || host.equals("::");
    }

    public Problem problem() {
        return problem;
    }

    @NonNull @Override public String getId() { return id; }
    @NonNull @Override public String getUri() { return url; }
    @NonNull @Override public String getName() { return name; }
}
