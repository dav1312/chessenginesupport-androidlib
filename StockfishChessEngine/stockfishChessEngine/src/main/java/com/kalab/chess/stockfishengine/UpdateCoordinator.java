package com.kalab.chess.stockfishengine;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.io.File;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;

final class UpdateCoordinator {

    static final int INVALID_SESSION_ID = -1;

    private static final String TAG = "UpdateCoordinator";
    private static final String PREFS = "stockfish_update_prefs";
    private static final String KEY_SESSION_ID = "active_session_id";
    private static final String KEY_PENDING_APK = "pending_apk_file";
    private static final String KEY_AWAITING_PERM = "awaiting_perm";

    enum Phase { IDLE, DOWNLOADING, VERIFYING, AWAITING_PERMISSION, INSTALLING, AWAITING_CONFIRMATION }

    interface Listener {
        void onUpdate();
        void onResult(boolean isError, String title, String message);
    }

    private static UpdateCoordinator instance;

    private final Context appContext;
    private final SharedPreferences prefs;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService executor = Executors.newCachedThreadPool();

    private Listener listener;
    private long attemptId;
    Phase phase = Phase.IDLE;
    String releaseName = "";
    boolean prerelease;
    long bytesRead;
    long totalBytes;
    String versionName = "";
    private ApkUpdater.DownloadHandle handle;
    private File pendingApk;
    boolean awaitingPermResult;
    int activeSessionId = INVALID_SESSION_ID;
    boolean sessionRestored;
    Intent confirmIntent;
    boolean confirmLaunched;
    private boolean hasResult;
    private boolean resultIsError;
    private String resultTitle;
    private String resultMessage;

    static synchronized UpdateCoordinator getInstance(Context context) {
        if (instance == null) {
            instance = new UpdateCoordinator(context.getApplicationContext());
        }
        return instance;
    }

    private UpdateCoordinator(Context appContext) {
        this.appContext = appContext;
        this.prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        int savedSession = prefs.getInt(KEY_SESSION_ID, INVALID_SESSION_ID);
        if (savedSession != INVALID_SESSION_ID) {
            if (isSessionAlive(savedSession)) {
                phase = Phase.INSTALLING;
                activeSessionId = savedSession;
                sessionRestored = true;
            } else {
                clearPrefs();
            }
            ApkUpdater.cleanupOrphanedFiles(appContext, null);
            return;
        }
        File file = ApkUpdater.resolveUpdateFile(appContext, prefs.getString(KEY_PENDING_APK, null));
        if (file != null && file.isFile()) {
            phase = Phase.AWAITING_PERMISSION;
            pendingApk = file;
            awaitingPermResult = prefs.getBoolean(KEY_AWAITING_PERM, false);
        } else {
            clearPrefs();
        }
        ApkUpdater.cleanupOrphanedFiles(appContext, pendingApk != null ? pendingApk.getName() : null);
    }

    void attach(Listener l) {
        synchronized (this) {
            listener = l;
        }
        dispatch();
    }

    synchronized void detach(Listener l) {
        if (listener == l) {
            listener = null;
        }
    }

    synchronized boolean startUpdate(ReleaseItem release, AssetItem asset) {
        if (release == null || asset == null || phase != Phase.IDLE) {
            return false;
        }
        final long id = ++attemptId;
        phase = Phase.DOWNLOADING;
        releaseName = release.name != null ? release.name : "";
        prerelease = release.prerelease;
        bytesRead = 0L;
        totalBytes = Math.max(0L, asset.size);
        versionName = "";
        activeSessionId = INVALID_SESSION_ID;
        sessionRestored = false;
        confirmIntent = null;
        confirmLaunched = false;
        awaitingPermResult = false;
        pendingApk = null;
        hasResult = false;
        handle = ApkUpdater.downloadAndVerify(appContext, executor, asset, new ApkUpdater.DownloadCallback() {
            @Override public void onProgress(long read, long total) {
                synchronized (UpdateCoordinator.this) {
                    if (id != attemptId || phase != Phase.DOWNLOADING) return;
                    bytesRead = read;
                    totalBytes = total;
                }
                notifyUi();
            }
            @Override public void onVerifying() {
                synchronized (UpdateCoordinator.this) {
                    if (id != attemptId || phase != Phase.DOWNLOADING) return;
                    phase = Phase.VERIFYING;
                }
                notifyUi();
            }
            @Override public void onReadyToInstall(File apk, String vName, long vCode) {
                handleReady(id, apk, vName);
            }
            @Override public void onNotNewer(String dv, long dc, String iv, long ic) {
                finishAttempt(id, false, "Already Up to Date",
                        "This release (" + dv + ") is not newer than your installed version (" + iv + ").");
            }
            @Override public void onCancelled() {
                synchronized (UpdateCoordinator.this) {
                    if (id != attemptId) return;
                    resetLocked();
                }
                notifyUi();
            }
            @Override public void onError(String message) {
                finishAttempt(id, true, "Update Failed", message);
            }
        });
        return true;
    }

    void cancelDownload() {
        ApkUpdater.DownloadHandle toCancel;
        synchronized (this) {
            if (phase != Phase.DOWNLOADING) return;
            toCancel = handle;
            attemptId++;
            resetLocked();
        }
        if (toCancel != null) {
            toCancel.cancel();
        }
    }

    synchronized boolean markOpeningSettings() {
        if (phase != Phase.AWAITING_PERMISSION) return false;
        if (pendingApk == null || !pendingApk.isFile()) {
            finishLocked(true, "Update Failed", "Update APK file is missing.");
            return false;
        }
        awaitingPermResult = true;
        savePendingLocked(pendingApk.getName(), true);
        return true;
    }

    void onHostResumed(boolean canInstall) {
        boolean pending;
        synchronized (this) {
            pending = phase == Phase.AWAITING_PERMISSION && awaitingPermResult;
        }
        if (pending) {
            onPermissionReturned(canInstall);
        }
    }

    void onPermissionReturned(boolean canInstall) {
        long id = -1L;
        File apk = null;
        synchronized (this) {
            if (phase != Phase.AWAITING_PERMISSION) return;
            awaitingPermResult = false;
            if (pendingApk == null || !pendingApk.isFile()) {
                finishLocked(true, "Update Failed", "Update APK file is missing.");
            } else if (canInstall) {
                id = ++attemptId;
                apk = pendingApk;
                phase = Phase.INSTALLING;
                sessionRestored = false;
                activeSessionId = INVALID_SESSION_ID;
                prefs.edit().putBoolean(KEY_AWAITING_PERM, false).apply();
            } else {
                prefs.edit().putBoolean(KEY_AWAITING_PERM, false).apply();
            }
        }
        if (apk != null) {
            beginInstall(id, apk);
        }
    }

    void cancelPendingPermission() {
        File toDelete;
        synchronized (this) {
            if (phase != Phase.AWAITING_PERMISSION) return;
            toDelete = pendingApk;
            attemptId++;
            resetLocked();
            clearPrefs();
        }
        ApkUpdater.deleteFile(toDelete);
    }

    synchronized Intent claimConfirmLaunch(int sessionId) {
        if (phase != Phase.AWAITING_CONFIRMATION || activeSessionId != sessionId
                || confirmLaunched || confirmIntent == null) {
            return null;
        }
        confirmLaunched = true;
        return confirmIntent;
    }

    void cancelSession(int sessionId) {
        boolean matched;
        synchronized (this) {
            matched = matchesSessionLocked(sessionId)
                    && (phase == Phase.AWAITING_CONFIRMATION || (phase == Phase.INSTALLING && sessionRestored));
            if (matched) {
                attemptId++;
                resetLocked();
                clearPrefs();
            }
        }
        if (matched) {
            abandonSession(sessionId);
        }
    }

    void onPendingUserAction(int sessionId, Intent intent) {
        boolean abandon = false;
        synchronized (this) {
            if (!matchesSessionLocked(sessionId)) return;
            if (intent == null) {
                finishLocked(true, "Update Failed", "System installer did not provide a confirmation prompt.");
                abandon = true;
            } else {
                phase = Phase.AWAITING_CONFIRMATION;
                sessionRestored = false;
                confirmIntent = intent;
                confirmLaunched = false;
            }
        }
        if (abandon) {
            abandonSession(sessionId);
        }
        notifyUi();
    }

    void onInstallFinished(int sessionId, boolean isError, String title, String message) {
        synchronized (this) {
            if (!matchesSessionLocked(sessionId)) return;
            finishLocked(isError, title, message);
        }
        notifyUi();
    }

    void onConfirmLaunchFailed(int sessionId) {
        onInstallFinished(sessionId, true, "Update Failed", "Unable to open Android's installer prompt.");
        abandonSession(sessionId);
    }

    private void handleReady(long id, File apk, String vName) {
        boolean canInstall = ApkUpdater.canRequestPackageInstalls(appContext);
        synchronized (this) {
            if (id != attemptId) {
                ApkUpdater.deleteFile(apk);
                return;
            }
            handle = null;
            pendingApk = apk;
            versionName = vName != null ? vName : "";
            awaitingPermResult = false;
            if (canInstall) {
                phase = Phase.INSTALLING;
                sessionRestored = false;
                activeSessionId = INVALID_SESSION_ID;
            } else {
                phase = Phase.AWAITING_PERMISSION;
                savePendingLocked(apk.getName(), false);
            }
        }
        notifyUi();
        if (canInstall) {
            beginInstall(id, apk);
        }
    }

    private void beginInstall(final long id, final File apk) {
        try {
            executor.execute(() -> {
                try {
                    ApkUpdater.installApk(appContext, apk, sid -> recordSession(id, sid));
                    synchronized (UpdateCoordinator.this) {
                        if (id == attemptId) {
                            pendingApk = null;
                            prefs.edit().remove(KEY_PENDING_APK).remove(KEY_AWAITING_PERM).apply();
                        }
                    }
                } catch (SecurityException e) {
                    Log.w(TAG, "Missing permission to install package", e);
                    handleInstallError(id, apk, ApkUpdater.canRequestPackageInstalls(appContext),
                            "Permission denied while starting the installer.");
                } catch (Exception e) {
                    Log.e(TAG, "Failed to commit package installer session", e);
                    handleInstallError(id, apk, true, "Unable to start installation: " + e.getMessage());
                }
            });
        } catch (RejectedExecutionException e) {
            handleInstallError(id, apk, true, "Unable to start installation. Please try again.");
        }
    }

    private void recordSession(long id, int sessionId) {
        synchronized (this) {
            if (id != attemptId) return;
            activeSessionId = sessionId;
            sessionRestored = false;
        }
        // Commit synchronously before session.commit() so an immediate broadcast matches.
        prefs.edit().putInt(KEY_SESSION_ID, sessionId).commit();
    }

    private void handleInstallError(long id, File apk, boolean canInstall, String message) {
        boolean delete = true;
        synchronized (this) {
            if (id == attemptId) {
                activeSessionId = INVALID_SESSION_ID;
                prefs.edit().remove(KEY_SESSION_ID).apply();
                if (!canInstall && apk != null && apk.isFile()) {
                    delete = false;
                    phase = Phase.AWAITING_PERMISSION;
                    pendingApk = apk;
                    awaitingPermResult = false;
                    savePendingLocked(apk.getName(), false);
                } else {
                    finishLocked(true, "Update Failed", message);
                }
            }
        }
        if (delete) {
            ApkUpdater.deleteFile(apk);
        }
        notifyUi();
    }

    private void finishAttempt(long id, boolean isError, String title, String message) {
        synchronized (this) {
            if (id != attemptId) return;
            finishLocked(isError, title, message);
        }
        notifyUi();
    }

    private void finishLocked(boolean isError, String title, String message) {
        attemptId++;
        resetLocked();
        clearPrefs();
        hasResult = true;
        resultIsError = isError;
        resultTitle = title;
        resultMessage = message;
    }

    private boolean matchesSessionLocked(int sessionId) {
        return activeSessionId != INVALID_SESSION_ID && sessionId == activeSessionId;
    }

    private void resetLocked() {
        phase = Phase.IDLE;
        releaseName = "";
        prerelease = false;
        bytesRead = 0L;
        totalBytes = 0L;
        versionName = "";
        handle = null;
        pendingApk = null;
        awaitingPermResult = false;
        activeSessionId = INVALID_SESSION_ID;
        sessionRestored = false;
        confirmIntent = null;
        confirmLaunched = false;
    }

    private void notifyUi() {
        mainHandler.post(this::dispatch);
    }

    private void dispatch() {
        Listener target;
        boolean emitResult = false;
        boolean isError = false;
        String title = null;
        String message = null;
        synchronized (this) {
            target = listener;
            if (target == null) return;
            if (hasResult) {
                emitResult = true;
                isError = resultIsError;
                title = resultTitle;
                message = resultMessage;
                hasResult = false;
            }
        }
        if (emitResult) {
            target.onResult(isError, title, message);
        } else {
            target.onUpdate();
        }
    }

    private boolean isSessionAlive(int sessionId) {
        try {
            return appContext.getPackageManager().getPackageInstaller().getSessionInfo(sessionId) != null;
        } catch (Exception e) {
            return false;
        }
    }

    private void abandonSession(int sessionId) {
        if (sessionId == INVALID_SESSION_ID) return;
        try {
            appContext.getPackageManager().getPackageInstaller().abandonSession(sessionId);
        } catch (Exception ignored) {
        }
    }

    private void savePendingLocked(String fileName, boolean awaitingPerm) {
        prefs.edit().putString(KEY_PENDING_APK, fileName).putBoolean(KEY_AWAITING_PERM, awaitingPerm).apply();
    }

    private void clearPrefs() {
        prefs.edit().remove(KEY_SESSION_ID).remove(KEY_PENDING_APK).remove(KEY_AWAITING_PERM).apply();
    }
}
