package com.kalab.chess.stockfishengine;

import java.util.Locale;

public class AssetItem {
    public String name = "";
    public String browserDownloadUrl = "";
    public String digest = "";
    public long size = 0L;
    public String contentType = "";

    public boolean isApk() {
        return name.toLowerCase(Locale.ROOT).endsWith(".apk")
                || "application/vnd.android.package-archive".equalsIgnoreCase(contentType);
    }
}
