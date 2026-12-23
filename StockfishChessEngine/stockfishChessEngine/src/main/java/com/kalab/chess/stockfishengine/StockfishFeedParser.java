package com.kalab.chess.stockfishengine;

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
import java.util.ArrayList;
import java.util.List;

public class StockfishFeedParser {

    private static final String TAG = "StockfishFeedParser";
    private static final int MAX_RESPONSE_BYTES = 2 * 1024 * 1024;
    private static final int MAX_GUI_APPS = 20;
    private static final int MAX_GUI_LABEL_LENGTH = 100;
    private static final int CONNECT_TIMEOUT_MS = 10000;
    private static final int READ_TIMEOUT_MS = 10000;
    private static final int MAX_REDIRECTS = 5;

    public static String fetchUrl(String urlString) throws IOException {
        HttpURLConnection conn = null;
        try {
            conn = HttpsConnectionHelper.openValidatedGet(
                    urlString,
                    UrlPolicy.ALLOWED_EXTERNAL_HOSTS,
                    CONNECT_TIMEOUT_MS,
                    READ_TIMEOUT_MS,
                    MAX_REDIRECTS);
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

    private static String optNonNullString(JSONObject obj, String key) {
        return obj.isNull(key) ? "" : obj.optString(key, "");
    }

    public static List<ReleaseItem> parseReleasesJson(String json) {
        List<ReleaseItem> items = new ArrayList<>();
        try {
            JSONArray array = new JSONArray(json);
            for (int i = 0; i < array.length(); i++) {
                JSONObject obj = array.getJSONObject(i);
                ReleaseItem release = new ReleaseItem();
                release.tagName = optNonNullString(obj, "tag_name");
                release.name = optNonNullString(obj, "name");
                if (release.name.isEmpty()) {
                    release.name = release.tagName;
                }
                release.prerelease = obj.optBoolean("prerelease", false);
                release.publishedAt = optNonNullString(obj, "published_at");
                release.htmlUrl = optNonNullString(obj, "html_url");
                release.body = optNonNullString(obj, "body");

                JSONArray assetsArray = obj.optJSONArray("assets");
                if (assetsArray != null) {
                    for (int j = 0; j < assetsArray.length(); j++) {
                        JSONObject assetObj = assetsArray.getJSONObject(j);
                        String assetName = optNonNullString(assetObj, "name");
                        if (assetName.toLowerCase().contains("android") || assetName.toLowerCase().contains("apk")) {
                            AssetItem asset = new AssetItem();
                            asset.name = assetName;
                            asset.browserDownloadUrl = optNonNullString(assetObj, "browser_download_url");
                            asset.digest = optNonNullString(assetObj, "digest");
                            asset.size = assetObj.isNull("size") ? 0L : assetObj.optLong("size", 0L);
                            asset.contentType = optNonNullString(assetObj, "content_type");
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

    public static List<GuiAppItem> parseGuiAppsJson(String json) {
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
                String label = optNonNullString(obj, "label").trim();
                String url = optNonNullString(obj, "url").trim();
                if (label.isEmpty() || label.length() > MAX_GUI_LABEL_LENGTH || url.isEmpty()) {
                    continue;
                }
                if (!UrlPolicy.isAllowedHttpsUrl(url)) {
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
