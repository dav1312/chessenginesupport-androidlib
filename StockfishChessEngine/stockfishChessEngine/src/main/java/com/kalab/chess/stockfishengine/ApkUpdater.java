package com.kalab.chess.stockfishengine;

import android.app.Activity;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.content.pm.SigningInfo;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.util.Log;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.security.MessageDigest;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class ApkUpdater {

    private static final String TAG = "ApkUpdater";
    private static final String UPDATE_DIR_NAME = "updates";
    private static final String UPDATE_FILE_PREFIX = "stockfish-update-";
    private static final String TMP_FILE_SUFFIX = ".tmp";
    private static final String APK_FILE_SUFFIX = ".apk";
    private static final long MAX_APK_BYTES = 512L * 1024L * 1024L;
    private static final int MAX_REDIRECTS = 5;
    private static final int CONNECT_TIMEOUT_MS = 15000;
    private static final int READ_TIMEOUT_MS = 30000;
    private static final Pattern DEV_PATTERN =
            Pattern.compile("^(?:stockfish[\\s_-]+)?dev-(\\d{8})-([0-9a-fA-F]+)$", Pattern.CASE_INSENSITIVE);
    private static final Pattern STABLE_PATTERN =
            Pattern.compile("^(?:sf_|stockfish[\\s_-]+)?(\\d+)(?:[._](\\d+))?$", Pattern.CASE_INSENSITIVE);

    public interface DownloadCallback {
        void onProgress(long bytesRead, long totalBytes);
        void onVerifying();
        void onReadyToInstall(File apkFile, String versionName, long versionCode);
        void onNotNewer(String downloadedVersionName, long downloadedVersionCode,
                        String installedVersionName, long installedVersionCode);
        void onCancelled();
        void onError(String message);
    }

    public static final class DownloadHandle {
        private final AtomicBoolean cancelled = new AtomicBoolean(false);

        public void cancel() {
            cancelled.set(true);
        }

        public boolean isCancelled() {
            return cancelled.get();
        }
    }

    public enum ReleaseStatus {
        INSTALLED,
        OLDER,
        OTHER
    }

    public static ReleaseStatus compareReleaseToInstalled(String installedVersionName, ReleaseItem release) {
        if (installedVersionName == null || release == null) {
            return ReleaseStatus.OTHER;
        }
        String installed = installedVersionName.trim();
        String target = (release.tagName != null && !release.tagName.isEmpty())
                ? release.tagName.trim()
                : (release.name != null ? release.name.trim() : "");

        Matcher instDev = DEV_PATTERN.matcher(installed);
        Matcher tgtDev = DEV_PATTERN.matcher(target);
        Matcher instStable = STABLE_PATTERN.matcher(installed);
        Matcher tgtStable = STABLE_PATTERN.matcher(target);

        if (instDev.matches() && tgtDev.matches()) {
            if (instDev.group(2).equalsIgnoreCase(tgtDev.group(2))) {
                return ReleaseStatus.INSTALLED;
            }
            return tgtDev.group(1).compareTo(instDev.group(1)) < 0
                    ? ReleaseStatus.OLDER : ReleaseStatus.OTHER;
        }
        if (instStable.matches() && tgtStable.matches()) {
            int cmp = compareStable(tgtStable, instStable);
            return cmp == 0 ? ReleaseStatus.INSTALLED : (cmp < 0 ? ReleaseStatus.OLDER : ReleaseStatus.OTHER);
        }
        if (instDev.matches() && tgtStable.matches()) {
            String pubDate = dateKey(release.publishedAt);
            return pubDate != null && pubDate.compareTo(instDev.group(1)) < 0
                    ? ReleaseStatus.OLDER : ReleaseStatus.OTHER;
        }
        return ReleaseStatus.OTHER;
    }

    public static boolean isDevVersionName(String versionName) {
        return versionName != null && DEV_PATTERN.matcher(versionName.trim()).matches();
    }

    private static int compareStable(Matcher a, Matcher b) {
        int majCmp = Integer.compare(Integer.parseInt(a.group(1)), Integer.parseInt(b.group(1)));
        if (majCmp != 0) {
            return majCmp;
        }
        int minA = a.group(2) != null ? Integer.parseInt(a.group(2)) : 0;
        int minB = b.group(2) != null ? Integer.parseInt(b.group(2)) : 0;
        return Integer.compare(minA, minB);
    }

    private static String dateKey(String publishedAt) {
        if (publishedAt == null || publishedAt.length() < 10) {
            return null;
        }
        String key = publishedAt.substring(0, 10).replace("-", "");
        return key.matches("\\d{8}") ? key : null;
    }

    public static AssetItem findBestApkAsset(ReleaseItem release) {
        if (release == null || release.assets == null || release.assets.isEmpty()) {
            return null;
        }

        AssetItem firstValid = null;
        AssetItem universalMatch = null;
        int bestAbiRank = Integer.MAX_VALUE;
        AssetItem bestAbiMatch = null;
        String[] abis = getSupportedAbis();

        for (AssetItem asset : release.assets) {
            if (asset == null || !asset.isApk() || asset.browserDownloadUrl.isEmpty()) {
                continue;
            }
            if (!isValidSha256Digest(asset.digest)) {
                continue;
            }
            if (firstValid == null) {
                firstValid = asset;
            }

            String lower = asset.name.toLowerCase(Locale.ROOT);
            for (int i = 0; i < abis.length; i++) {
                String abi = abis[i].toLowerCase(Locale.ROOT);
                String shortAbi = "arm64-v8a".equals(abi) ? "arm64" : ("armeabi-v7a".equals(abi) ? "armv7" : abi);
                if ((lower.contains(abi) || lower.contains(shortAbi)) && i < bestAbiRank) {
                    bestAbiRank = i;
                    bestAbiMatch = asset;
                    break;
                }
            }
            if (universalMatch == null && lower.contains("universal")) {
                universalMatch = asset;
            }
        }

        if (bestAbiMatch != null) {
            return bestAbiMatch;
        }
        if (universalMatch != null) {
            return universalMatch;
        }
        return firstValid;
    }

    @SuppressWarnings("deprecation")
    private static String[] getSupportedAbis() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            return Build.SUPPORTED_ABIS;
        }
        return new String[]{Build.CPU_ABI};
    }

    public static boolean isValidSha256Digest(String digest) {
        return parseSha256Digest(digest) != null;
    }

    private static byte[] parseSha256Digest(String digest) {
        if (digest == null) {
            return null;
        }
        String trimmed = digest.trim();
        if (!trimmed.regionMatches(true, 0, "sha256:", 0, 7)) {
            return null;
        }
        String hex = trimmed.substring(7);
        if (hex.length() != 64) {
            return null;
        }
        byte[] out = new byte[32];
        for (int i = 0; i < 32; i++) {
            int hi = Character.digit(hex.charAt(i * 2), 16);
            int lo = Character.digit(hex.charAt(i * 2 + 1), 16);
            if (hi < 0 || lo < 0) {
                return null;
            }
            out[i] = (byte) ((hi << 4) | lo);
        }
        return out;
    }

    public static boolean canRequestPackageInstalls(Context context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            return context.getPackageManager().canRequestPackageInstalls();
        }
        return true;
    }

    public static void requestInstallPermission(Activity activity, int requestCode) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Intent intent = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + activity.getPackageName()));
            activity.startActivityForResult(intent, requestCode);
        }
    }

    public static void cleanupUpdateCache(Context context) {
        File dir = new File(context.getCacheDir(), UPDATE_DIR_NAME);
        File[] files = dir.listFiles();
        if (files == null) {
            return;
        }
        for (File file : files) {
            if (file.isFile() && !file.delete()) {
                Log.w(TAG, "Failed to delete cached update file: " + file.getName());
            }
        }
    }

    public static DownloadHandle downloadAndVerify(
            Context context,
            ExecutorService executor,
            final AssetItem asset,
            final DownloadCallback callback) {
        final Context appContext = context.getApplicationContext();
        final DownloadHandle handle = new DownloadHandle();

        executor.execute(new Runnable() {
            @Override
            public void run() {
                byte[] expectedDigest = parseSha256Digest(asset.digest);
                if (expectedDigest == null) {
                    callback.onError("Release asset is missing a valid SHA-256 digest.");
                    return;
                }
                if (asset.size > MAX_APK_BYTES) {
                    callback.onError("Release APK exceeds the maximum allowed size.");
                    return;
                }

                cleanupUpdateCache(appContext);
                File updateDir = new File(appContext.getCacheDir(), UPDATE_DIR_NAME);
                if (!updateDir.exists() && !updateDir.mkdirs()) {
                    callback.onError("Unable to create update cache directory.");
                    return;
                }

                // Unique names per download, so a cancelled download that is still winding down
                // can never delete or overwrite the files of a newer one.
                File tmpFile;
                try {
                    tmpFile = File.createTempFile(UPDATE_FILE_PREFIX, TMP_FILE_SUFFIX, updateDir);
                } catch (IOException e) {
                    callback.onError("Unable to create update file.");
                    return;
                }
                String baseName = tmpFile.getName().substring(
                        0, tmpFile.getName().length() - TMP_FILE_SUFFIX.length());
                File apkFile = new File(updateDir, baseName + APK_FILE_SUFFIX);
                HttpURLConnection conn = null;

                try {
                    conn = HttpsConnectionHelper.openValidatedGet(
                            asset.browserDownloadUrl,
                            UrlPolicy.ALLOWED_DOWNLOAD_HOSTS,
                            CONNECT_TIMEOUT_MS,
                            READ_TIMEOUT_MS,
                            MAX_REDIRECTS);
                    long contentLength = parseContentLength(conn);
                    long totalBytes = contentLength > 0 ? contentLength : asset.size;
                    if (contentLength > MAX_APK_BYTES) {
                        safeDelete(tmpFile);
                        callback.onError("Release APK exceeds the maximum allowed size.");
                        return;
                    }

                    MessageDigest sha256 = MessageDigest.getInstance("SHA-256");
                    long bytesRead = 0L;
                    long lastReportTime = 0L;

                    try (InputStream in = conn.getInputStream();
                         OutputStream out = new FileOutputStream(tmpFile)) {
                        byte[] buffer = new byte[65536];
                        int read;
                        while ((read = in.read(buffer)) != -1) {
                            if (handle.isCancelled()) {
                                safeDelete(tmpFile);
                                callback.onCancelled();
                                return;
                            }
                            bytesRead += read;
                            if (bytesRead > MAX_APK_BYTES) {
                                safeDelete(tmpFile);
                                callback.onError("Downloaded APK exceeded the maximum allowed size.");
                                return;
                            }
                            sha256.update(buffer, 0, read);
                            out.write(buffer, 0, read);

                            long now = System.currentTimeMillis();
                            if (now - lastReportTime >= 100L || (totalBytes > 0 && bytesRead == totalBytes)) {
                                lastReportTime = now;
                                callback.onProgress(bytesRead, totalBytes);
                            }
                        }
                        out.flush();
                    }

                    if (handle.isCancelled()) {
                        safeDelete(tmpFile);
                        callback.onCancelled();
                        return;
                    }

                    if (bytesRead == 0L) {
                        safeDelete(tmpFile);
                        callback.onError("Downloaded APK file was empty.");
                        return;
                    }

                    callback.onVerifying();

                    byte[] actualDigest = sha256.digest();
                    if (!MessageDigest.isEqual(expectedDigest, actualDigest)) {
                        safeDelete(tmpFile);
                        callback.onError("SHA-256 checksum verification failed. The download may be corrupted or tampered with.");
                        return;
                    }

                    if (apkFile.exists() && !apkFile.delete()) {
                        safeDelete(tmpFile);
                        callback.onError("Unable to replace previous cached update file.");
                        return;
                    }
                    if (!tmpFile.renameTo(apkFile)) {
                        safeDelete(tmpFile);
                        callback.onError("Unable to finalize downloaded APK file.");
                        return;
                    }

                    verifyArchiveAndNotify(appContext, apkFile, callback);
                } catch (Exception e) {
                    safeDelete(tmpFile);
                    safeDelete(apkFile);
                    if (handle.isCancelled()) {
                        callback.onCancelled();
                    } else {
                        Log.e(TAG, "Error downloading or verifying APK", e);
                        callback.onError("Update download failed: " + e.getMessage());
                    }
                } finally {
                    if (conn != null) {
                        conn.disconnect();
                    }
                }
            }
        });

        return handle;
    }

    private static long parseContentLength(HttpURLConnection conn) {
        String header = conn.getHeaderField("Content-Length");
        if (header == null || header.isEmpty()) {
            return -1L;
        }
        try {
            return Long.parseLong(header.trim());
        } catch (NumberFormatException e) {
            return -1L;
        }
    }

    private static void verifyArchiveAndNotify(Context context, File apkFile, DownloadCallback callback) {
        PackageManager pm = context.getPackageManager();
        String packageName = context.getPackageName();
        long signingFlag = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
                ? PackageManager.GET_SIGNING_CERTIFICATES
                : getLegacySignaturesFlag();
        // Workaround for AOSP issues #159537841 and #243324820: on API 28+ (and unpatched API 33),
        // getPackageArchiveInfo may skip certificate collection unless GET_SIGNATURES is also set.
        long archiveSigningFlag = signingFlag | getLegacySignaturesFlag();

        PackageInfo installedInfo;
        try {
            installedInfo = getPackageInfoCompat(pm, packageName, signingFlag);
        } catch (PackageManager.NameNotFoundException e) {
            safeDelete(apkFile);
            callback.onError("Unable to inspect currently installed app version.");
            return;
        }

        PackageInfo archiveInfo = getPackageArchiveInfoCompat(pm, apkFile.getAbsolutePath(), archiveSigningFlag);
        if (archiveInfo == null) {
            safeDelete(apkFile);
            callback.onError("Downloaded file is not a valid Android APK.");
            return;
        }

        if (!packageName.equals(archiveInfo.packageName)) {
            safeDelete(apkFile);
            callback.onError("Downloaded APK package name does not match this app.");
            return;
        }

        try {
            Set<String> installedSigners = getSignerDigests(installedInfo);
            Set<String> archiveSigners = getSignerDigests(archiveInfo);
            if (installedSigners == null) {
                safeDelete(apkFile);
                callback.onError("Unable to read signing certificate for installed app (SDK " + Build.VERSION.SDK_INT + ").");
                return;
            }
            if (archiveSigners == null) {
                safeDelete(apkFile);
                callback.onError("Unable to read signing certificate for downloaded APK (SDK " + Build.VERSION.SDK_INT + ").");
                return;
            }
            if (!installedSigners.equals(archiveSigners)) {
                safeDelete(apkFile);
                callback.onError("Downloaded APK signing certificate does not match this app.");
                return;
            }
        } catch (Exception e) {
            Log.e(TAG, "Error verifying APK signature", e);
            safeDelete(apkFile);
            callback.onError("Unable to verify APK signing certificate.");
            return;
        }

        long installedVersionCode = getLongVersionCodeCompat(installedInfo);
        long archiveVersionCode = getLongVersionCodeCompat(archiveInfo);
        String installedVersionName = installedInfo.versionName != null
                ? installedInfo.versionName
                : String.valueOf(installedVersionCode);
        String archiveVersionName = archiveInfo.versionName != null
                ? archiveInfo.versionName
                : String.valueOf(archiveVersionCode);

        if (archiveVersionCode <= installedVersionCode) {
            safeDelete(apkFile);
            callback.onNotNewer(archiveVersionName, archiveVersionCode, installedVersionName, installedVersionCode);
            return;
        }

        callback.onReadyToInstall(apkFile, archiveVersionName, archiveVersionCode);
    }

    public static void installApk(Context context, File apkFile) throws IOException {
        if (apkFile == null || !apkFile.isFile()) {
            throw new IOException("Update APK file is missing.");
        }

        PackageInstaller packageInstaller = context.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams params = new PackageInstaller.SessionParams(
                PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        params.setAppPackageName(context.getPackageName());
        params.setSize(apkFile.length());

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            params.setInstallReason(PackageManager.INSTALL_REASON_USER);
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED);
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            params.setPackageSource(PackageInstaller.PACKAGE_SOURCE_DOWNLOADED_FILE);
        }

        int sessionId = packageInstaller.createSession(params);
        PackageInstaller.Session session = null;
        boolean committed = false;
        try {
            session = packageInstaller.openSession(sessionId);
            try (InputStream in = new FileInputStream(apkFile);
                 OutputStream out = session.openWrite("stockfish_update.apk", 0, apkFile.length())) {
                byte[] buffer = new byte[65536];
                int read;
                while ((read = in.read(buffer)) != -1) {
                    out.write(buffer, 0, read);
                }
                session.fsync(out);
            }

            Intent callbackIntent = new Intent(context, InstallResultReceiver.class);
            callbackIntent.setAction(InstallResultReceiver.ACTION_INSTALL_RESULT);
            callbackIntent.setPackage(context.getPackageName());

            int flags = PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                flags |= PendingIntent.FLAG_MUTABLE;
            }
            PendingIntent pendingIntent = PendingIntent.getBroadcast(
                    context, sessionId, callbackIntent, flags);

            session.commit(pendingIntent.getIntentSender());
            committed = true;
        } finally {
            if (!committed) {
                try {
                    if (session != null) {
                        session.abandon();
                    } else {
                        packageInstaller.abandonSession(sessionId);
                    }
                } catch (Exception ignored) {
                }
            }
            if (session != null) {
                try {
                    session.close();
                } catch (Exception ignored) {
                }
            }
        }
    }

    @SuppressWarnings("deprecation")
    private static long getLegacySignaturesFlag() {
        return PackageManager.GET_SIGNATURES;
    }

    @SuppressWarnings("deprecation")
    public static PackageInfo getPackageInfoCompat(PackageManager pm, String packageName, long flags)
            throws PackageManager.NameNotFoundException {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            return pm.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(flags));
        }
        return pm.getPackageInfo(packageName, (int) flags);
    }

    @SuppressWarnings("deprecation")
    private static PackageInfo getPackageArchiveInfoCompat(PackageManager pm, String archivePath, long flags) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            return pm.getPackageArchiveInfo(archivePath, PackageManager.PackageInfoFlags.of(flags));
        }
        return pm.getPackageArchiveInfo(archivePath, (int) flags);
    }

    @SuppressWarnings("deprecation")
    private static long getLongVersionCodeCompat(PackageInfo info) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            return info.getLongVersionCode();
        }
        return info.versionCode;
    }

    @SuppressWarnings("deprecation")
    private static Set<String> getSignerDigests(PackageInfo info) throws Exception {
        Signature[] signatures;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            SigningInfo signingInfo = info.signingInfo;
            if (signingInfo == null) {
                return null;
            }
            if (signingInfo.hasMultipleSigners()) {
                signatures = signingInfo.getApkContentsSigners();
            } else {
                Signature[] history = signingInfo.getSigningCertificateHistory();
                if (history == null || history.length == 0) {
                    return null;
                }
                signatures = new Signature[]{history[history.length - 1]};
            }
        } else {
            signatures = info.signatures;
        }

        if (signatures == null || signatures.length == 0) {
            return null;
        }

        Set<String> digests = new HashSet<>();
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        for (Signature sig : signatures) {
            if (sig != null) {
                md.reset();
                digests.add(bytesToHex(md.digest(sig.toByteArray())));
            }
        }
        return digests.isEmpty() ? null : digests;
    }

    private static String bytesToHex(byte[] bytes) {
        char[] hexChars = "0123456789abcdef".toCharArray();
        char[] out = new char[bytes.length * 2];
        for (int i = 0; i < bytes.length; i++) {
            int v = bytes[i] & 0xFF;
            out[i * 2] = hexChars[v >>> 4];
            out[i * 2 + 1] = hexChars[v & 0x0F];
        }
        return new String(out);
    }

    private static void safeDelete(File file) {
        if (file != null && file.exists() && !file.delete()) {
            Log.w(TAG, "Failed to delete file: " + file.getName());
        }
    }
}
