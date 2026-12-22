package com.kalab.chess.stockfishengine;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.os.Build;
import android.util.Log;

import java.lang.ref.WeakReference;

public class InstallResultReceiver extends BroadcastReceiver {

    public static final String ACTION_INSTALL_RESULT = "org.stockfishchess.engine.ACTION_INSTALL_RESULT";
    private static final String TAG = "InstallResultReceiver";

    public interface InstallListener {
        void onUserActionRequired(Intent confirmIntent);
        void onInstallSuccess();
        void onInstallFailure(String message);
    }

    private static WeakReference<InstallListener> listenerRef = new WeakReference<>(null);

    public static void setListener(InstallListener listener) {
        listenerRef = new WeakReference<>(listener);
    }

    public static void clearListener(InstallListener listener) {
        InstallListener current = listenerRef.get();
        if (current == listener) {
            listenerRef = new WeakReference<>(null);
        }
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || !ACTION_INSTALL_RESULT.equals(intent.getAction())) {
            return;
        }

        int status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, Integer.MIN_VALUE);
        String statusMessage = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
        InstallListener listener = listenerRef.get();

        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            Intent confirmIntent = getConfirmIntent(intent);
            if (confirmIntent == null) {
                ApkUpdater.cleanupUpdateCache(context);
                if (listener != null) {
                    listener.onInstallFailure("System installer did not provide a confirmation prompt.");
                }
                return;
            }
            if (listener != null) {
                listener.onUserActionRequired(confirmIntent);
            } else {
                try {
                    confirmIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    context.startActivity(confirmIntent);
                } catch (Exception e) {
                    Log.w(TAG, "Unable to launch installer confirmation outside foreground", e);
                }
            }
            return;
        }

        ApkUpdater.cleanupUpdateCache(context);

        if (status == PackageInstaller.STATUS_SUCCESS) {
            if (listener != null) {
                listener.onInstallSuccess();
            }
            return;
        }

        String error = describeFailure(status, statusMessage);
        Log.w(TAG, "Package install failed: status=" + status + ", message=" + statusMessage);
        if (listener != null) {
            listener.onInstallFailure(error);
        }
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
