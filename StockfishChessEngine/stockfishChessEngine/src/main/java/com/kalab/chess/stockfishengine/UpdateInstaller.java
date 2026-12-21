package com.kalab.chess.stockfishengine;

import android.annotation.TargetApi;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.ref.WeakReference;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Owns one application-scoped APK download and install operation. */
class UpdateInstaller {
    static final int REQUEST_INSTALL_PACKAGES = 7301;

    private static final String RESULT_ACTION = "org.stockfishchess.engine.action.UPDATE_RESULT";
    private static final String EXTRA_SESSION_ID = "session_id";
    private static final String PREFS = "update_installer_state";
    private static final String SESSION_ID = "session_id";
    private static final String APK_PATH = "apk_path";
    private static final String RESTART = "restart_install";
    private static final String COMMITTED = "committed";
    private static final String RELEASE_NAME = "release_name";
    private static final String RELEASE_URL = "release_url";
    private static final String ASSET_NAME = "asset_name";
    private static final String ASSET_URL = "asset_url";
    private static final String ERROR = "pending_error";
    private static final String ERROR_NAME = "pending_error_name";
    private static final String ERROR_URL = "pending_error_url";
    private static final int MAX_REDIRECTS = 5;
    private static final long MAX_APK_BYTES = 512L * 1024L * 1024L;
    private static final Set<String> DOWNLOAD_HOSTS = new HashSet<>();

    static {
        DOWNLOAD_HOSTS.add("github.com");
        DOWNLOAD_HOSTS.add("objects.githubusercontent.com");
        DOWNLOAD_HOSTS.add("release-assets.githubusercontent.com");
    }

    private static UpdateInstaller instance;

    private final Context app;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final SharedPreferences prefs;
    private WeakReference<MainActivity> activity = new WeakReference<>(null);
    private ReleaseItem release;
    private AssetItem asset;
    private volatile boolean running;
    private volatile boolean restarting;

    private UpdateInstaller(Context context) {
        app = context.getApplicationContext();
        prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        running = prefs.getInt(SESSION_ID, -1) >= 0 && prefs.getBoolean(COMMITTED, false);
        if (prefs.getInt(SESSION_ID, -1) >= 0 && !prefs.getBoolean(COMMITTED, false)) {
            // The process died between saving the session ID and committing it.
            // Recreate that session the next time the user opens the app.
            prefs.edit().putBoolean(RESTART, true).apply();
        }
    }

    static synchronized UpdateInstaller getInstance(Context context) {
        if (instance == null) {
            instance = new UpdateInstaller(context);
        }
        return instance;
    }

    void attach(MainActivity current) {
        activity = new WeakReference<>(current);
        String error = prefs.getString(ERROR, null);
        if (error != null) {
            current.showUpdateError(releaseFromPrefs(ERROR_NAME, ERROR_URL), error);
            prefs.edit().remove(ERROR).remove(ERROR_NAME).remove(ERROR_URL).apply();
        }
        if (prefs.getBoolean(RESTART, false) && current != null) {
            restartCommittedInstall();
        }
    }

    void detach(MainActivity current) {
        if (activity.get() == current) {
            activity.clear();
        }
    }

    void start(ReleaseItem requestedRelease) {
        start(requestedRelease, null);
    }

    void start(ReleaseItem requestedRelease, AssetItem selectedAsset) {
        if (running) {
            status("An update is already being installed.");
            return;
        }
        release = requestedRelease;
        asset = selectedAsset != null ? selectedAsset : findApkAsset(requestedRelease);
        if (asset == null) {
            fail(requestedRelease, "No installable APK was found for this release.");
            return;
        }
        running = true;
        if (Build.VERSION.SDK_INT >= 26
                && !app.getPackageManager().canRequestPackageInstalls()) {
            requestPackageInstallPermission();
        } else {
            downloadAndInstall();
        }
    }

    void onRequestInstallPackagesResult(int requestCode) {
        if (requestCode != REQUEST_INSTALL_PACKAGES || !running) {
            return;
        }
        if (Build.VERSION.SDK_INT >= 26
                && !app.getPackageManager().canRequestPackageInstalls()) {
            running = false;
            fail(release, "Permission to install updates was not granted.");
        } else {
            downloadAndInstall();
        }
    }

    void onInstallResult(Intent intent) {
        int sessionId = intent.getIntExtra(EXTRA_SESSION_ID, -1);
        if (sessionId < 0 || sessionId != prefs.getInt(SESSION_ID, -1)) {
            return;
        }
        int status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, Integer.MIN_VALUE);
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            Intent confirmation = Build.VERSION.SDK_INT >= 33
                    ? intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent.class)
                    : intent.getParcelableExtra(Intent.EXTRA_INTENT);
            prefs.edit().putBoolean(RESTART, true).apply();
            MainActivity current = activity.get();
            if (confirmation != null && current != null) {
                try {
                    current.showUpdateStatus("Android requires confirmation to finish the update.");
                    current.startActivity(confirmation);
                    prefs.edit().putBoolean(RESTART, false).apply();
                } catch (Exception ignored) {
                    // Keep RESTART set, so a later app resume can retry safely.
                }
            }
            return;
        }

        ReleaseItem finished = releaseFromPrefs(RELEASE_NAME, RELEASE_URL);
        running = false;
        clearOperation();
        if (status == PackageInstaller.STATUS_SUCCESS) {
            status("Stockfish was updated successfully.");
        } else {
            String detail = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
            fail(finished, "Android could not install the update (status " + status + ")."
                    + (detail == null || detail.isEmpty() ? "" : "\n" + detail));
        }
    }

    @TargetApi(26)
    private void requestPackageInstallPermission() {
        MainActivity current = activity.get();
        if (current == null) {
            running = false;
            fail(release, "Open Stockfish to grant update-installation permission.");
            return;
        }
        try {
            current.showUpdateStatus("Allow Stockfish to install updates, then return to the app.");
            Intent intent = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + app.getPackageName()));
            current.startActivityForResult(intent, REQUEST_INSTALL_PACKAGES);
        } catch (Exception e) {
            running = false;
            fail(release, "Android does not offer a package-install permission screen.");
        }
    }

    private void restartCommittedInstall() {
        if (restarting) {
            return;
        }
        restarting = true;
        release = releaseFromPrefs(RELEASE_NAME, RELEASE_URL);
        asset = new AssetItem();
        asset.name = prefs.getString(ASSET_NAME, "");
        asset.browserDownloadUrl = prefs.getString(ASSET_URL, "");
        final File apk = new File(prefs.getString(APK_PATH, ""));
        int oldSession = prefs.getInt(SESSION_ID, -1);
        prefs.edit().putInt(SESSION_ID, -1).putBoolean(RESTART, true).apply();
        if (oldSession >= 0) {
            try {
                app.getPackageManager().getPackageInstaller().abandonSession(oldSession);
            } catch (Exception ignored) {
                // It may already have completed or been abandoned by the system.
            }
        }
        if (!apk.isFile()) {
            running = false;
            clearOperation();
            fail(release, "The downloaded update is no longer available; please download it again.");
            return;
        }
        running = true;
        executor.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    createInstallSession(apk);
                } catch (Exception e) {
                    failInBackground(release, "Could not resume the update: " + e.getMessage());
                }
            }
        });
    }

    private void downloadAndInstall() {
        status("Downloading " + release.name + "…");
        final String base = UUID.randomUUID().toString();
        final File apk = new File(app.getCacheDir(), "stockfish-update-" + base + ".apk");
        final File partial = new File(apk.getPath() + ".part");
        String abandonedDownload = prefs.getString(APK_PATH, null);
        if (abandonedDownload != null && !abandonedDownload.equals(apk.getAbsolutePath())) {
            new File(abandonedDownload).delete();
            new File(abandonedDownload + ".part").delete();
        }
        prefs.edit().putString(APK_PATH, apk.getAbsolutePath()).apply();
        executor.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    download(asset.browserDownloadUrl, partial);
                    if (!partial.renameTo(apk)) {
                        throw new IOException("Could not finalize the downloaded update");
                    }
                    validateApk(apk);
                    postStatus("Download verified. Installing " + release.name + "…");
                    createInstallSession(apk);
                } catch (Exception e) {
                    failInBackground(release, "Could not download or verify the update: " + e.getMessage());
                }
            }
        });
    }

    private void failInBackground(final ReleaseItem failed, final String message) {
        mainHandler.post(new Runnable() {
            @Override
            public void run() {
                fail(failed, message);
            }
        });
    }

    private void fail(ReleaseItem failed, String message) {
        running = false;
        clearOperation();
        prefs.edit().putString(ERROR, message)
                .putString(ERROR_NAME, failed == null ? "" : failed.name)
                .putString(ERROR_URL, failed == null ? "" : failed.htmlUrl).apply();
        MainActivity current = activity.get();
        if (current != null) {
            prefs.edit().remove(ERROR).remove(ERROR_NAME).remove(ERROR_URL).apply();
            current.showUpdateError(failed, message);
        }
    }

    private void clearOperation() {
        String path = prefs.getString(APK_PATH, null);
        if (path != null && !path.isEmpty()) {
            new File(path).delete();
            new File(path + ".part").delete();
        }
        prefs.edit().putInt(SESSION_ID, -1).putBoolean(RESTART, false).putBoolean(COMMITTED, false)
                .remove(APK_PATH).remove(RELEASE_NAME).remove(RELEASE_URL)
                .remove(ASSET_NAME).remove(ASSET_URL).apply();
        release = null;
        asset = null;
        restarting = false;
    }

    private void status(String message) {
        MainActivity current = activity.get();
        if (current != null) {
            current.showUpdateStatus(message);
        }
    }

    private void postStatus(final String message) {
        mainHandler.post(new Runnable() {
            @Override
            public void run() {
                status(message);
            }
        });
    }

    private ReleaseItem releaseFromPrefs(String nameKey, String urlKey) {
        ReleaseItem item = new ReleaseItem();
        item.name = prefs.getString(nameKey, "");
        item.htmlUrl = prefs.getString(urlKey, "");
        return item;
    }

    private AssetItem findApkAsset(ReleaseItem item) {
        if (item == null) {
            return null;
        }
        AssetItem first = null;
        for (AssetItem candidate : item.assets) {
            if (candidate.name == null || candidate.browserDownloadUrl == null
                    || !candidate.name.toLowerCase(Locale.ROOT).endsWith(".apk")) {
                continue;
            }
            if ("stockfish-android-arm64-universal.apk".equals(candidate.name)) {
                return candidate;
            }
            if (first == null) {
                first = candidate;
            }
        }
        return first;
    }

    private void download(String initialUrl, File destination) throws IOException {
        URL url = new URL(initialUrl);
        for (int redirects = 0; redirects <= MAX_REDIRECTS; redirects++) {
            validateDownloadUrl(url);
            HttpURLConnection connection = (HttpURLConnection) url.openConnection();
            try {
                connection.setRequestMethod("GET");
                connection.setConnectTimeout(15000);
                connection.setReadTimeout(30000);
                connection.setInstanceFollowRedirects(false);
                connection.setRequestProperty("User-Agent",
                        "Mozilla/5.0 (Android; StockfishChessEngineApp)");
                connection.setRequestProperty("Accept", "application/octet-stream");
                int code = connection.getResponseCode();
                if (isRedirect(code)) {
                    String location = connection.getHeaderField("Location");
                    if (location == null || location.isEmpty()) {
                        throw new IOException("Redirect without a destination");
                    }
                    url = new URL(url, location);
                    continue;
                }
                if (code != HttpURLConnection.HTTP_OK) {
                    throw new IOException("HTTP code " + code);
                }
                if (connection.getContentLength() > MAX_APK_BYTES) {
                    throw new IOException("APK is too large");
                }
                try (InputStream input = connection.getInputStream();
                     FileOutputStream output = new FileOutputStream(destination, false)) {
                    byte[] buffer = new byte[64 * 1024];
                    long total = 0;
                    int count;
                    while ((count = input.read(buffer)) != -1) {
                        total += count;
                        if (total > MAX_APK_BYTES) {
                            throw new IOException("APK is too large");
                        }
                        output.write(buffer, 0, count);
                    }
                    output.getFD().sync();
                }
                return;
            } finally {
                connection.disconnect();
            }
        }
        throw new IOException("Too many redirects");
    }

    private static boolean isRedirect(int code) {
        return code == HttpURLConnection.HTTP_MOVED_PERM
                || code == HttpURLConnection.HTTP_MOVED_TEMP
                || code == HttpURLConnection.HTTP_SEE_OTHER
                || code == 307 || code == 308;
    }

    private static void validateDownloadUrl(URL url) throws IOException {
        String host = url.getHost();
        if (!"https".equalsIgnoreCase(url.getProtocol()) || host == null
                || !DOWNLOAD_HOSTS.contains(host.toLowerCase(Locale.ROOT))) {
            throw new IOException("Blocked APK download URL");
        }
    }

    private void validateApk(File apk) throws Exception {
        PackageManager pm = app.getPackageManager();
        int flags = Build.VERSION.SDK_INT >= 28
                ? PackageManager.GET_SIGNING_CERTIFICATES : PackageManager.GET_SIGNATURES;
        PackageInfo update = pm.getPackageArchiveInfo(apk.getAbsolutePath(), flags);
        PackageInfo installed = pm.getPackageInfo(app.getPackageName(), flags);
        if (update == null) {
            throw new IOException("Downloaded file is not a valid APK");
        }
        if (!app.getPackageName().equals(update.packageName)) {
            throw new IOException("APK has the wrong package name");
        }
        long installedVersion = Build.VERSION.SDK_INT >= 28
                ? installed.getLongVersionCode() : installed.versionCode;
        long updateVersion = Build.VERSION.SDK_INT >= 28
                ? update.getLongVersionCode() : update.versionCode;
        if (updateVersion <= installedVersion) {
            throw new IOException("APK is not newer than the installed version");
        }
        if (!signatureHashes(installed).equals(signatureHashes(update))) {
            throw new IOException("APK signing certificate does not match the installed app");
        }
    }

    private static Set<String> signatureHashes(PackageInfo info) throws Exception {
        Signature[] signatures = Build.VERSION.SDK_INT >= 28
                ? info.signingInfo.getApkContentsSigners() : info.signatures;
        Set<String> hashes = new HashSet<>();
        if (signatures == null) {
            return hashes;
        }
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        for (Signature signature : signatures) {
            byte[] bytes = digest.digest(signature.toByteArray());
            StringBuilder hex = new StringBuilder(bytes.length * 2);
            for (byte b : bytes) {
                hex.append(String.format(Locale.ROOT, "%02x", b & 0xff));
            }
            hashes.add(hex.toString());
        }
        return hashes;
    }

    private void createInstallSession(File apk) throws Exception {
        PackageInstaller installer = app.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams params = new PackageInstaller.SessionParams(
                PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        params.setAppPackageName(app.getPackageName());
        params.setOriginatingUri(Uri.parse(asset.browserDownloadUrl));
        if (Build.VERSION.SDK_INT >= 31) {
            params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED);
        }
        if (Build.VERSION.SDK_INT >= 33) {
            params.setPackageSource(PackageInstaller.PACKAGE_SOURCE_DOWNLOADED_FILE);
        }

        int sessionId = installer.createSession(params);
        PackageInstaller.Session session = installer.openSession(sessionId);
        boolean committed = false;
        try {
            try (InputStream input = new FileInputStream(apk);
                 OutputStream output = session.openWrite("stockfish-update.apk", 0, apk.length())) {
                byte[] buffer = new byte[64 * 1024];
                int count;
                while ((count = input.read(buffer)) != -1) {
                    output.write(buffer, 0, count);
                }
                session.fsync(output);
            }

            Intent callback = new Intent(app, UpdateInstallReceiver.class);
            callback.setAction(RESULT_ACTION);
            callback.putExtra(EXTRA_SESSION_ID, sessionId);
            int flags = PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= 31) {
                flags |= PendingIntent.FLAG_MUTABLE;
            }
            prefs.edit().putInt(SESSION_ID, sessionId).putBoolean(COMMITTED, false)
                    .putString(RELEASE_NAME, release.name)
                    .putString(RELEASE_URL, release.htmlUrl)
                    .putString(ASSET_NAME, asset.name)
                    .putString(ASSET_URL, asset.browserDownloadUrl).apply();
            PendingIntent pendingIntent = PendingIntent.getBroadcast(app, sessionId, callback, flags);
            session.commit(pendingIntent.getIntentSender());
            prefs.edit().putBoolean(COMMITTED, true).putBoolean(RESTART, false).apply();
            restarting = false;
            committed = true;
        } finally {
            session.close();
            if (!committed) {
                installer.abandonSession(sessionId);
            }
        }
    }
}
