package com.kalab.chess.stockfishengine;

import android.net.Uri;
import android.util.Log;
import org.json.JSONArray;
import org.json.JSONObject;
import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlPullParserFactory;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.StringReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public class StockfishFeedParser {

    private static final String TAG = "StockfishFeedParser";
    private static final int MAX_RESPONSE_BYTES = 2 * 1024 * 1024;
    private static final int MAX_GUI_APPS = 20;
    private static final int MAX_GUI_LABEL_LENGTH = 100;

    public static String fetchUrl(String urlString) throws IOException {
        HttpURLConnection conn = null;
        try {
            URL url = new URL(urlString);
            if (!"https".equalsIgnoreCase(url.getProtocol())) {
                throw new IOException("Only HTTPS URLs are allowed");
            }
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("GET");
            conn.setConnectTimeout(10000);
            conn.setReadTimeout(10000);
            conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Android; StockfishChessEngineApp)");

            int responseCode = conn.getResponseCode();
            if (responseCode != HttpURLConnection.HTTP_OK) {
                throw new IOException("HTTP code " + responseCode);
            }
            if (!"https".equalsIgnoreCase(conn.getURL().getProtocol())) {
                throw new IOException("Redirected to a non-HTTPS URL");
            }
            if (conn.getContentLength() > MAX_RESPONSE_BYTES) {
                throw new IOException("Response too large");
            }

            try (InputStream in = conn.getInputStream()) {
                ByteArrayOutputStream output = new ByteArrayOutputStream();
                byte[] buffer = new byte[8192];
                int total = 0;
                int read;
                while ((read = in.read(buffer)) != -1) {
                    total += read;
                    if (total > MAX_RESPONSE_BYTES) {
                        throw new IOException("Response too large");
                    }
                    output.write(buffer, 0, read);
                }
                return output.toString("UTF-8");
            }
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    public static List<ReleaseItem> parseReleasesJson(String json) {
        List<ReleaseItem> items = new ArrayList<>();
        try {
            JSONArray array = new JSONArray(json);
            for (int i = 0; i < array.length(); i++) {
                JSONObject obj = array.getJSONObject(i);
                ReleaseItem release = new ReleaseItem();
                release.name = obj.optString("name", "");
                if (release.name.isEmpty()) {
                    release.name = obj.optString("tag_name", "");
                }
                release.prerelease = obj.optBoolean("prerelease", false);
                release.publishedAt = obj.optString("published_at", "");
                release.htmlUrl = obj.optString("html_url", "");
                release.body = obj.optString("body", "");

                JSONArray assetsArray = obj.optJSONArray("assets");
                if (assetsArray != null) {
                    for (int j = 0; j < assetsArray.length(); j++) {
                        JSONObject assetObj = assetsArray.getJSONObject(j);
                        String assetName = assetObj.optString("name", "");
                        if (assetName.toLowerCase().contains("android") || assetName.toLowerCase().contains("apk")) {
                            AssetItem asset = new AssetItem();
                            asset.name = assetName;
                            asset.browserDownloadUrl = assetObj.optString("browser_download_url", "");
                            release.assets.add(asset);
                        }
                    }
                }
                items.add(release);
            }
        } catch (Exception e) {
            Log.e(TAG, "Error parsing releases JSON", e);
        }
        return items;
    }

    public static List<GuiAppItem> parseGuiAppsJson(String json, Set<String> allowedHosts) {
        List<GuiAppItem> items = new ArrayList<>();
        if (json == null || json.isEmpty()) {
            return items;
        }
        try {
            JSONObject root = new JSONObject(json);
            if (root.optInt("schemaVersion", 0) != 1) {
                Log.w(TAG, "Unsupported GUI apps schema version");
                return items;
            }
            JSONArray appsArray = root.optJSONArray("apps");
            if (appsArray == null) {
                return items;
            }
            for (int i = 0; i < appsArray.length() && items.size() < MAX_GUI_APPS; i++) {
                JSONObject obj = appsArray.optJSONObject(i);
                if (obj == null) {
                    continue;
                }
                String label = obj.optString("label", "").trim();
                String url = obj.optString("url", "").trim();
                if (label.isEmpty() || label.length() > MAX_GUI_LABEL_LENGTH || url.isEmpty()) {
                    continue;
                }
                if (!isAllowedHttpsUrl(url, allowedHosts)) {
                    Log.w(TAG, "Skipping GUI app with disallowed URL");
                    continue;
                }
                items.add(new GuiAppItem(label, url));
            }
        } catch (Exception e) {
            Log.e(TAG, "Error parsing GUI apps JSON", e);
        }
        return items;
    }

    private static boolean isAllowedHttpsUrl(String url, Set<String> allowedHosts) {
        if (allowedHosts == null || url == null || url.isEmpty()) {
            return false;
        }
        Uri uri = Uri.parse(url);
        String scheme = uri.getScheme();
        String host = uri.getHost();
        return "https".equalsIgnoreCase(scheme)
                && host != null
                && allowedHosts.contains(host.toLowerCase(Locale.ROOT));
    }

    public static List<BlogItem> parseBlogRss(String xml) {
        List<BlogItem> items = new ArrayList<>();
        try {
            XmlPullParserFactory factory = XmlPullParserFactory.newInstance();
            XmlPullParser parser = factory.newPullParser();
            parser.setInput(new StringReader(xml));
            int eventType = parser.getEventType();
            BlogItem currentItem = null;
            String text = "";
            while (eventType != XmlPullParser.END_DOCUMENT) {
                String tagName = parser.getName();
                if (eventType == XmlPullParser.START_TAG) {
                    if ("item".equalsIgnoreCase(tagName)) {
                        currentItem = new BlogItem();
                    }
                } else if (eventType == XmlPullParser.TEXT) {
                    text = parser.getText();
                } else if (eventType == XmlPullParser.END_TAG) {
                    if (currentItem != null) {
                        if ("item".equalsIgnoreCase(tagName)) {
                            items.add(currentItem);
							currentItem = null;
						} else if ("title".equalsIgnoreCase(tagName)) {
							currentItem.title = text.trim();
						} else if ("link".equalsIgnoreCase(tagName)) {
							currentItem.link = text.trim();
						} else if ("pubDate".equalsIgnoreCase(tagName)) {
							currentItem.pubDate = text.trim();
						} else if ("description".equalsIgnoreCase(tagName)) {
							currentItem.description = text.trim();
						}
                    }
                }
                eventType = parser.next();
			}
        } catch (Exception e) {
            Log.e(TAG, "Error parsing RSS XML", e);
        }
        return items;
    }
}
