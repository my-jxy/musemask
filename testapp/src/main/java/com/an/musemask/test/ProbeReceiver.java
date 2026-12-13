package com.an.musemask.test;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

/**
 * Probe trigger used by the settings page. A manifest receiver
 * plus FLAG_INCLUDE_STOPPED_PACKAGES wakes this package even
 * from the stopped state, where cross-app activity starts are
 * blocked. Collection runs under goAsync (a few seconds).
 */
public class ProbeReceiver extends BroadcastReceiver {

    public static final String ACTION = "com.an.musemask.PROBE";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (Build.VERSION.SDK_INT >= 34) {
            try {
                Object v = getClass().getMethod("getSendingPackage")
                        .invoke(this);
                if (v instanceof String
                        && !"com.an.musemask".equals(v)) {
                    return;
                }
            } catch (Exception ignored) {}
        }
        PendingResult pending = goAsync();
        new ProbeCollector(context, pending::finish).start();
    }
}
