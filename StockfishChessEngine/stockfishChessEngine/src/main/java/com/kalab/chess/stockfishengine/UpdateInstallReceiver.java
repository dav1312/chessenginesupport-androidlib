package com.kalab.chess.stockfishengine;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Receives PackageInstaller results only for the operation that owns the session ID. */
public class UpdateInstallReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        UpdateInstaller.getInstance(context).onInstallResult(intent);
    }
}
