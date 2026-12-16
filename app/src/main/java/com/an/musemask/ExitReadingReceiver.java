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
 * Every report must carry the per-install channel token (generated
 * by the settings app, mirrored into local prefs for this
 * receiver); without a valid token the report is dropped.
 *
 * Sender identity: on API 34+ getSentFromPackage() should name
 * the sending app, and when it does, that system value is the
 * identity and the payload's own "pkg" is ignored. Measured on
 * HyperOS 4 / Android 17 (2026-12-14), however, the call returns
 * null for this receiver too — for genuine target-process
 * reports, third-party apps and shell alike, by direct call and
 * by reflection, without exceptions. The framework does not
 * populate the sender on that build, so a null sender cannot be
 * treated as forgery there. Policy: non-null sender wins;
 * null sender falls back to the payload package, but only
 * behind a valid token. The token is a per-install random value
 * readable only by the module app and hooked target processes,
 * so forging a report requires already being a hooked process
 * (the user's own chosen target apps) or the module itself;
 * readings are advisory self-check data, and on builds where
 * the system does report the sender the identity is verified
 * automatically. Readings land in the module app's local
 * preferences, where the settings UI reads them per package.
 */
public class ExitReadingReceiver extends BroadcastReceiver {

    public static final String ACTION = "com.an.musemask.EXIT_READING";
    public static final String LOCAL_PREFS = "musemask_exit";
    public static final String EXTRA_READING = "reading";

    public static final String PROBE_PKG = "com.an.musemask.test";
    public static final String KEY_PROBE_REPORT = "probe_report";

    public static final String EXTRA_SIGNAL_REPORT = "signal_report";

    /** Local prefs holding the channel token mirror. */
    public static final String CHANNEL_PREFS = "musemask_channel";
    public static final String KEY_CHANNEL_TOKEN = "channel_token";
    public static final String EXTRA_TOKEN = "token";

    private boolean tokenValid(Context context, Intent intent) {
        String stored = context.getSharedPreferences(CHANNEL_PREFS,
                        Context.MODE_PRIVATE)
                .getString(KEY_CHANNEL_TOKEN, "");
        if (stored != null && !stored.isEmpty()) {
            return stored.equals(intent.getStringExtra(EXTRA_TOKEN));
        }
        // Bootstrap window: no token generated yet (settings app
        // has not bound since install). Accept only a
        // system-verified sender on API 34+; where the framework
        // reports no sender, reports drop until the settings app
        // first generates the token (first settings open), after
        // which the token path above governs.
        return senderPackage() != null;
    }

    private String senderPackage() {
        if (Build.VERSION.SDK_INT >= 34) {
            try {
                return getSentFromPackage();
            } catch (Throwable t) {
                android.util.Log.i("MuseMask",
                        "exitReading sender read failed: " + t);
            }
        }
        return null;
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        boolean tv = tokenValid(context, intent);
        android.util.Log.i("MuseMask", "exitReading recv tokenValid=" + tv
                + " hasSignal=" + (intent.getStringExtra(EXTRA_SIGNAL_REPORT) != null)
                + " hasProbe=" + (intent.getStringExtra(KEY_PROBE_REPORT) != null)
                + " hasReading=" + (intent.getStringExtra(EXTRA_READING) != null));
        if (!tv) return;
        // Full-signal snapshot from a target process (self-check
        // fallback). Stored per sender package; the payload's
        // own "pkg" is the identity only when the system
        // reports no sender (see class doc), behind the token.
        String signal = intent.getStringExtra(EXTRA_SIGNAL_REPORT);
        if (signal != null) {
            try {
                JSONObject parsed = new JSONObject(signal);
                String sender = senderPackage();
                String pkg = sender != null ? sender
                        : parsed.optString("pkg", "");
                if (!pkg.isEmpty() && parsed.has("ts")) {
                    // Key by user as well as package: the same
                    // app in the main space and dual-open (999)
                    // runs different per-app profiles, and their
                    // snapshots must not overwrite each other.
                    int userId = parsed.optInt("userId", 0);
                    android.util.Log.i("MuseMask",
                            "exitReading store signal pkg=" + pkg
                                    + " user=" + userId);
                    context.getSharedPreferences(LOCAL_PREFS,
                                    Context.MODE_PRIVATE)
                            .edit()
                            .putString("signal_report_" + userId + ":"
                                    + pkg, signal)
                            .apply();
                }
            } catch (Exception ignored) {}
            return;
        }
        // Self-check probe report: only the probe package may
        // submit one. A non-null system sender must be the probe
        // package; a null sender (framework does not report it,
        // see class doc) is accepted only because tokenValid
        // above already required the channel token.
        String probe = intent.getStringExtra(KEY_PROBE_REPORT);
        if (probe != null) {
            String sender = senderPackage();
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
            String sender = senderPackage();
            String pkg = sender != null ? sender : in.optString("pkg", "");
            if (pkg.isEmpty()) return;
            JSONObject out = new JSONObject();
            out.put("ip", in.optString("ip", ""));
            out.put("country", in.optString("country", ""));
            out.put("ts", in.optLong("ts", System.currentTimeMillis()));
            out.put("pkg", pkg);
            int userId = in.optInt("userId", 0);
            out.put("userId", userId);
            android.util.Log.i("MuseMask",
                    "exitReading store reading pkg=" + pkg
                            + " user=" + userId
                            + " sender=" + sender);
            // Key by user as well as package, matching
            // signal_report_<userId>:<pkg>: the same app in the
            // main space and dual-open (999) can exit through
            // different networks, and their readings must not
            // overwrite each other.
            context.getSharedPreferences(LOCAL_PREFS, Context.MODE_PRIVATE)
                    .edit()
                    .putString("exit_reading_" + userId + ":" + pkg,
                            out.toString())
                    .apply();
        } catch (Exception ignored) {}
    }
}
