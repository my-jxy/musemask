package com.an.musemask;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

import org.json.JSONObject;

/**
 * Receives exit-IP readings measured inside target app processes.
 *
 * Remote preferences are read-only inside hooked processes, so the
 * hook reports results with an explicit broadcast to this receiver.
 * On API 34+ the sender package comes from the system
 * (getSendingPackage) and is never trusted from the payload; on
 * older versions the payload package is used as a fallback.
 * Readings land in the module app's local preferences, where the
 * settings UI reads them per package.
 */
public class ExitReadingReceiver extends BroadcastReceiver {

    public static final String ACTION = "com.an.musemask.EXIT_READING";
    public static final String LOCAL_PREFS = "musemask_exit";
    public static final String EXTRA_READING = "reading";

    public static final String PROBE_PKG = "com.an.musemask.test";
    public static final String KEY_PROBE_REPORT = "probe_report";

    public static final String EXTRA_SIGNAL_REPORT = "signal_report";

    private String senderPackage() {
        if (Build.VERSION.SDK_INT >= 34) {
            try {
                Object v = getClass().getMethod("getSendingPackage")
                        .invoke(this);
                if (v instanceof String) return (String) v;
            } catch (Exception ignored) {}
        }
        return null;
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        // Full-signal snapshot from a target process (self-check
        // fallback). Stored per sender package; the payload's
        // own "pkg" is only a pre-34 fallback for identity.
        String signal = intent.getStringExtra(EXTRA_SIGNAL_REPORT);
        if (signal != null) {
            try {
                JSONObject parsed = new JSONObject(signal);
                String sender = senderPackage();
                String pkg = sender != null ? sender
                        : parsed.optString("pkg", "");
                if (!pkg.isEmpty() && parsed.has("ts")) {
                    context.getSharedPreferences(LOCAL_PREFS,
                                    Context.MODE_PRIVATE)
                            .edit()
                            .putString("signal_report_" + pkg, signal)
                            .apply();
                }
            } catch (Exception ignored) {}
            return;
        }
        // Self-check probe report: only the probe package may
        // submit one, verified against the system sender package
        // on API 34+ (payload is never trusted for identity).
        String probe = intent.getStringExtra(KEY_PROBE_REPORT);
        if (probe != null) {
            String sender = null;
            if (Build.VERSION.SDK_INT >= 34) {
                try {
                    Object v = getClass().getMethod("getSendingPackage")
                            .invoke(this);
                    if (v instanceof String) sender = (String) v;
                } catch (Exception ignored) {}
            }
            if (sender == null || PROBE_PKG.equals(sender)) {
                try {
                    JSONObject parsed = new JSONObject(probe);
                    if (parsed.has("ts")) {
                        context.getSharedPreferences(LOCAL_PREFS,
                                        Context.MODE_PRIVATE)
                                .edit()
                                .putString(KEY_PROBE_REPORT, probe)
                                .putString("signal_report_" + PROBE_PKG,
                                        probe)
                                .apply();
                    }
                } catch (Exception ignored) {}
            }
            return;
        }
        String payload = intent.getStringExtra(EXTRA_READING);
        if (payload == null) return;
        try {
            JSONObject in = new JSONObject(payload);
            String sender = null;
            if (Build.VERSION.SDK_INT >= 34) {
                try {
                    Object v = getClass().getMethod("getSendingPackage")
                            .invoke(this);
                    if (v instanceof String) sender = (String) v;
                } catch (Exception ignored) {}
            }
            String pkg = sender != null ? sender : in.optString("pkg", "");
            if (pkg.isEmpty()) return;
            JSONObject out = new JSONObject();
            out.put("ip", in.optString("ip", ""));
            out.put("country", in.optString("country", ""));
            out.put("ts", in.optLong("ts", System.currentTimeMillis()));
            out.put("pkg", pkg);
            context.getSharedPreferences(LOCAL_PREFS, Context.MODE_PRIVATE)
                    .edit()
                    .putString("exit_reading_" + pkg, out.toString())
                    .apply();
        } catch (Exception ignored) {}
    }
}
