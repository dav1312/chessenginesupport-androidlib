package com.kalab.chess.stockfishengine;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Set;

final class HttpsConnectionHelper {

    private static final String USER_AGENT = "Mozilla/5.0 (Android; StockfishChessEngineApp)";

    private HttpsConnectionHelper() {
    }

    static HttpURLConnection openValidatedGet(
            String initialUrl,
            Set<String> allowedHosts,
            int connectTimeoutMs,
            int readTimeoutMs,
            int maxRedirects) throws IOException {
        URL currentUrl = new URL(initialUrl);
        for (int redirects = 0; redirects <= maxRedirects; redirects++) {
            assertAllowedHttpsUrl(currentUrl, allowedHosts);
            HttpURLConnection conn = (HttpURLConnection) currentUrl.openConnection();
            try {
                conn.setInstanceFollowRedirects(false);
                conn.setRequestMethod("GET");
                conn.setConnectTimeout(connectTimeoutMs);
                conn.setReadTimeout(readTimeoutMs);
                conn.setRequestProperty("User-Agent", USER_AGENT);

                int code = conn.getResponseCode();
                if (code == HttpURLConnection.HTTP_OK) {
                    return conn;
                }
                if (isRedirectStatus(code)) {
                    String location = conn.getHeaderField("Location");
                    if (location == null || location.isEmpty()) {
                        throw new IOException("Redirect response missing Location header");
                    }
                    URL nextUrl = new URL(currentUrl, location);
                    conn.disconnect();
                    currentUrl = nextUrl;
                    continue;
                }
                throw new IOException("HTTP code " + code);
            } catch (IOException | RuntimeException e) {
                conn.disconnect();
                throw e;
            }
        }
        throw new IOException("Too many redirects");
    }

    private static boolean isRedirectStatus(int code) {
        return code == HttpURLConnection.HTTP_MOVED_PERM
                || code == HttpURLConnection.HTTP_MOVED_TEMP
                || code == HttpURLConnection.HTTP_SEE_OTHER
                || code == 307
                || code == 308;
    }

    private static void assertAllowedHttpsUrl(URL url, Set<String> allowedHosts) throws IOException {
        if (!"https".equalsIgnoreCase(url.getProtocol())
                || !UrlPolicy.isAllowedHost(url.getHost(), allowedHosts)) {
            throw new IOException("Blocked URL: scheme or host not allowed");
        }
    }
}
