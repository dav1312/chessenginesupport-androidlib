package com.kalab.chess.stockfishengine;

import android.net.Uri;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

public final class UrlPolicy {

    public static final Set<String> ALLOWED_EXTERNAL_HOSTS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "github.com", "api.github.com", "objects.githubusercontent.com",
            "stockfishchess.org", "www.stockfishchess.org", "official-stockfish.github.io",
            "discord.gg", "bsky.app", "x.com", "play.google.com", "f-droid.org")));

    public static final Set<String> ALLOWED_DOWNLOAD_HOSTS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "github.com", "objects.githubusercontent.com", "release-assets.githubusercontent.com")));

    private UrlPolicy() {
    }

    public static boolean isAllowedHost(String host, Set<String> allowedHosts) {
        return host != null && !host.isEmpty() && allowedHosts.contains(host.toLowerCase(Locale.ROOT));
    }

    public static boolean isAllowedDownloadHost(String host) {
        return isAllowedHost(host, ALLOWED_DOWNLOAD_HOSTS);
    }

    public static boolean isAllowedHttpsUrl(String url) {
        if (url == null || url.isEmpty()) {
            return false;
        }
        Uri uri = Uri.parse(url);
        String scheme = uri.getScheme();
        String host = uri.getHost();
        return "https".equalsIgnoreCase(scheme)
                && isAllowedHost(host, ALLOWED_EXTERNAL_HOSTS);
    }
}
