package com.kalab.chess.stockfishengine;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.os.Build;
import android.util.Log;

public class InstallResultReceiver extends BroadcastReceiver {

    public static final String ACTION_INSTALL_RESULT = "org.stockfishchess.engine.ACTION_INSTALL_RESULT";
    private static final String TAG = "InstallResultReceiver";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || !ACTION_INSTALL_RESULT.equals(intent.getAction())) {
            return;
        }
        int sessionId = intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, UpdateCoordinator.INVALID_SESSION_ID);
        int status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, Integer.MIN_VALUE);
        String statusMessage = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
        UpdateCoordinator coordinator = UpdateCoordinator.getInstance(context);

        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            coordinator.onPendingUserAction(sessionId, getConfirmIntent(intent));
            return;
        }
        if (status == PackageInstaller.STATUS_SUCCESS) {
            coordinator.onInstallFinished(sessionId, false, "Update Complete", "Stockfish has been updated.");
            return;
        }
        String error = describeFailure(status, statusMessage);
        Log.w(TAG, "Package install failed: sessionId=" + sessionId + ", status=" + status + ", message=" + statusMessage);
        coordinator.onInstallFinished(sessionId, true, "Update Failed", error);
    }

    @SuppressWarnings("deprecation")
    private static Intent getConfirmIntent(Intent intent) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            return intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent.class);
        }
        return intent.getParcelableExtra(Intent.EXTRA_INTENT);
    }

    private static String describeFailure(int status, String statusMessage) {
        switch (status) {
            case PackageInstaller.STATUS_FAILURE_ABORTED:
                return "Installation was cancelled.";
            case PackageInstaller.STATUS_FAILURE_BLOCKED:
                return "Installation was blocked by the device or policy.";
            case PackageInstaller.STATUS_FAILURE_CONFLICT:
                return "Installation conflicted with an existing app package.";
            case PackageInstaller.STATUS_FAILURE_INCOMPATIBLE:
                return "This APK is not compatible with your device.";
            case PackageInstaller.STATUS_FAILURE_INVALID:
                return "The downloaded APK was rejected as invalid.";
            case PackageInstaller.STATUS_FAILURE_STORAGE:
                return "Not enough storage space to install the update.";
            default:
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE
                        && status == PackageInstaller.STATUS_FAILURE_TIMEOUT) {
                    return "Installation timed out before confirmation.";
                }
                if (statusMessage != null && !statusMessage.isEmpty()) {
                    return "Installation failed: " + statusMessage;
                }
                return "Installation failed (code " + status + ").";
        }
    }
}
