package com.an.musemask;

import android.content.SharedPreferences;
import android.location.Location;
import android.location.GnssStatus;
import android.location.LocationListener;
import android.location.LocationManager;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkInfo;
import android.net.wifi.ScanResult;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.telephony.CellIdentityLte;
import android.telephony.CellIdentityNr;
import android.telephony.CellInfo;
import android.telephony.CellInfoLte;
import android.telephony.CellInfoNr;
import android.telephony.CellSignalStrengthLte;
import android.telephony.CellSignalStrengthNr;
import android.telephony.SubscriptionInfo;
import android.telephony.SubscriptionManager;
import android.telephony.TelephonyManager;
import android.telephony.gsm.GsmCellLocation;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;
import java.util.function.Consumer;

import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModule;
import io.github.libxposed.api.XposedModuleInterface;

/**
 * Muse 伪装模块：定位 / 时区语言 / SIM / VPN 痕迹 / 机型 / Wi-Fi / 基站，
 * 七项共用一份可配置画像（ProfileCatalog 预设库 + 远程偏好 JSON），
 * 全部 Java 层 hook。画像按应用指派（app_profiles_json：
 * "<userId>:<pkg>" -> 预设 id），未指派的应用跟随默认画像
 * （profile_json）。
 */
public class MuseMaskModule extends XposedModule {

    private static final String TARGET_AURA = "com.facebook.aura";
    private static final String TARGET_TEST = "com.an.musemask.test";
    // The module's own settings process is also a target so the
    // built-in self-check reads the same spoofed values a scoped
    // target app would read. The settings UI text is hardcoded
    // Chinese and resource locale is never rewritten, so the
    // interface stays Chinese (see hookTimeZoneLocale).
    private static final String TARGET_SELF = "com.an.musemask";

    private static volatile ProfileCatalog.Profile profile =
            ProfileCatalog.defaultProfile();

    // Where the effective profile came from ("default",
    // "default(self)", "app:<userId>:<pkg>"); log/diagnostic only.
    private static volatile String profileSource = "default";

    private static ProfileCatalog.DevicePreset device() {
        return profile.device();
    }

    private ClassLoader appLoader;

    private boolean cfgLoc = true;
    private boolean cfgTz = true;
    private boolean cfgSim = true;
    private boolean cfgVpn = true;
    private boolean cfgDevice = true;
    private boolean cfgWifi = true;
    private boolean cfgCell = true;
    private boolean cfgWidevine = true;

    private void mlog(String msg) {
        log(android.util.Log.INFO, "MuseMask", msg);
    }

    @Override
    public void onPackageReady(XposedModuleInterface.PackageReadyParam param) {
        String pkg = param.getPackageName();
        // onPackageReady also fires for packages merely loaded
        // into a process (observed: com.miui.contentcatcher
        // inside the settings process). Hooks are process-wide
        // once installed, and the exit/signal reporters must
        // attribute readings to the process's real app, so only
        // the process's main package is handled here.
        String mainPkg = mainPackageName();
        if (mainPkg != null && !mainPkg.equals(pkg)) {
            mlog("MuseMask skip loaded package " + pkg
                    + " in process of " + mainPkg);
            return;
        }
        // The framework only loads this module into scoped
        // packages, so every package seen here is a target. The
        // module's own settings process is included so the
        // self-check reads spoofed values.
        boolean isSelf = TARGET_SELF.equals(pkg);
        appLoader = param.getClassLoader();
        readConfig(pkg, isSelf);
        mlog("MuseMask active in " + pkg + " profile=" + profile.id
                + " source=" + profileSource
                + " device=" + profile.devicePresetId
                + " loc=" + cfgLoc + " tz=" + cfgTz
                + " sim=" + cfgSim + " vpn=" + cfgVpn
                + " device=" + cfgDevice + " wifi=" + cfgWifi + " cell=" + cfgCell);
        if (cfgLoc) safe("location", this::hookLocation);
        if (cfgTz) safe("timezone", this::hookTimeZoneLocale);
        if (cfgSim) safe("sim", this::hookSim);
        // The interface-enumeration guard is always installed: the platform
        // may return null from getNetworkInterfaces(), and ordinary callers
        // dereference the Enumeration without a null check. With the VPN
        // switch off it is a pure passthrough that only repairs null.
        safe("vpn.interfacesGuard", this::hookNetworkInterfacesGuard);
        if (cfgVpn) safe("vpn", this::hookVpn);
        if (cfgDevice) safe("device", this::hookDevice);
        // Widevine L1 has its own switch (default on, matching the
        // device profile's L1 CDM); it used to ride the device
        // switch, and the default keeps that behaviour.
        if (cfgWidevine) safe("mediadrm", this::hookMediaDrm);
        if (cfgWifi) safe("wifi", this::hookWifi);
        if (cfgCell) safe("cell", this::hookCell);
        // Exit-IP readings must come from the target process: with
        // per-app proxy routing, the module's own process may exit
        // through a different country than the target app. The
        // watcher only touches the network after the user presses
        // "检测出口" in settings (a timestamp in remote prefs).
        if (!isSelf) safe("exitIpWatcher", () -> startExitIpWatcher(pkg));
        // Full-signal snapshot for the self-check fallback: when
        // the framework has not injected the module's own
        // process, the self-check page shows the newest target
        // snapshot instead of unhooked real readings. One report
        // per cold start, plus one when the user requests an
        // exit refresh (throttled in sendSignalReport).
        if (!isSelf) safe("signalReport", () -> scheduleSignalReport(pkg));
        // Probe marker: the self-check probe process asks
        // SystemProperties.get("musemask.probe"); answering "1"
        // proves this process is actually covered by the hooks,
        // so the settings page never presents unhooked readings
        // as profile readings.
        safe("probeMarker", this::hookProbeMarker);
    }

    // Probe marker: the self-check asks SystemProperties for a
    // per-install random key ("musemask.probe.<random>", stored
    // in remote prefs by the settings app); answering "1"
    // proves this process is actually covered by the hooks,
    // so the settings page never presents unhooked readings
    // as profile readings. The key is randomised per install
    // so a target app cannot hardcode a detection string from
    // the public source. The old fixed key is not answered.
    private volatile String probeKey = null;

    private String currentProbeKey() {
        try {
            String k = getRemotePreferences("musemask")
                    .getString(KEY_PROBE_KEY, "");
            if (k != null && !k.isEmpty()) {
                probeKey = k;
                SignalCollector.setProbeKey(k);
            }
        } catch (Throwable ignored) {}
        return probeKey;
    }

    private void hookProbeMarker() throws Throwable {
        Class<?> sp = Class.forName("android.os.SystemProperties");
        Method m = sp.getDeclaredMethod("get", String.class);
        currentProbeKey();
        hookMethod(m, chain -> {
            Object arg = chain.getArgs().get(0);
            if (arg instanceof String
                    && ((String) arg).startsWith("musemask.probe")) {
                String key = currentProbeKey();
                if (key != null && key.equals(arg)) return "1";
            }
            return chain.proceed();
        });
    }

    // ---------------- 出口 IP（目标进程内查询） ----------------

    private static final String KEY_IP_REQUEST_TS = "ip_check_request_ts";
    private static final String KEY_APP_PROFILES = "app_profiles_json";
    private static final String KEY_IP_CHECK_ENABLED = "ip_check_enabled";
    private static final String KEY_IP_ECHO_URL = "ip_echo_url";
    private static final String KEY_IP_GEO_URL = "ip_geo_url";
    // Per-install channel secrets, generated by the settings app
    // and stored in remote prefs. The token authenticates the
    // EXIT_CHECK nudge broadcast and the EXIT_READING reports;
    // the probe key is the randomised self-check marker name.
    static final String KEY_CHANNEL_TOKEN = "channel_token";
    static final String KEY_PROBE_KEY = "probe_key";
    static final String EXTRA_TOKEN = "token";
    static final String MODULE_PACKAGE = "com.an.musemask";
    private static final String DEFAULT_IP_ECHO_URL =
            "https://api.ipify.org?format=json";
    private static final String DEFAULT_IP_GEO_URL =
            "https://ipapi.co/{ip}/json/";

    private long exitIpHandledTs = 0;

    private static boolean exitWatcherStarted = false;

    private static boolean exitReceiverRegistered = false;

    private void startExitIpWatcher(String pkg) {
        if (exitWatcherStarted) return;
        exitWatcherStarted = true;
        android.os.Handler handler = new android.os.Handler(
                android.os.Looper.getMainLooper());
        Runnable[] loop = new Runnable[1];
        long[] delayMs = {5000};
        loop[0] = () -> {
            boolean handled = false;
            try {
                // Remote prefs can be a per-process snapshot, so a
                // long-lived target process may never see a fresh
                // request timestamp. The settings page also sends an
                // explicit broadcast; register a dynamic receiver for
                // it (retried here until the app context exists).
                registerExitCheckReceiver(pkg);
                SharedPreferences p = getRemotePreferences("musemask");
                long reqTs = p.getLong(KEY_IP_REQUEST_TS, 0);
                // Clamp future timestamps: a bogus future value must
                // not suppress later legitimate requests.
                long now = System.currentTimeMillis();
                if (reqTs > now + 120000) reqTs = now;
                if (reqTs > exitIpHandledTs) {
                    exitIpHandledTs = reqTs;
                    handled = true;
                    // The settings page can switch exit-IP checks
                    // off entirely; a request made while off is
                    // consumed without querying.
                    if (p.getBoolean(KEY_IP_CHECK_ENABLED, true)) {
                        String echoUrl = p.getString(KEY_IP_ECHO_URL,
                                DEFAULT_IP_ECHO_URL);
                        String geoUrl = p.getString(KEY_IP_GEO_URL,
                                DEFAULT_IP_GEO_URL);
                        new Thread(() -> queryExitIp(pkg, echoUrl, geoUrl))
                                .start();
                    }
                }
            } catch (Throwable ignored) {}
            // Back off while idle (5s -> 30s); the broadcast nudge
            // covers immediacy, and a handled request resets the
            // interval so follow-up requests stay responsive.
            delayMs[0] = handled ? 5000
                    : Math.min(delayMs[0] * 2, 30000);
            handler.postDelayed(loop[0], delayMs[0]);
        };
        handler.postDelayed(loop[0], 3000);
        // One automatic reading per process start, so every
        // hooked app reports its own exit IP without waiting
        // for a manual refresh request. Per-app proxy routing
        // means the reading is only meaningful from inside
        // this process. Delayed so the app's network stack
        // (VPN/proxy) is up; respects the master switch.
        handler.postDelayed(() -> {
            try {
                SharedPreferences p = getRemotePreferences("musemask");
                if (!p.getBoolean(KEY_IP_CHECK_ENABLED, true)) return;
                String echoUrl = p.getString(KEY_IP_ECHO_URL,
                        DEFAULT_IP_ECHO_URL);
                String geoUrl = p.getString(KEY_IP_GEO_URL,
                        DEFAULT_IP_GEO_URL);
                new Thread(() -> queryExitIp(pkg, echoUrl, geoUrl))
                        .start();
            } catch (Throwable ignored) {}
        }, 8000);
    }

    private String channelToken() {
        try {
            String t = getRemotePreferences("musemask")
                    .getString(KEY_CHANNEL_TOKEN, "");
            return t == null ? "" : t;
        } catch (Throwable ignored) {
            return "";
        }
    }

    private void registerExitCheckReceiver(String pkg) {
        if (exitReceiverRegistered) return;
        try {
            android.content.Context ctx = currentAppContext();
            if (ctx == null) return;
            android.content.BroadcastReceiver receiver =
                    new android.content.BroadcastReceiver() {
                        @Override
                        public void onReceive(android.content.Context c,
                                android.content.Intent intent) {
                            // Sender authentication. Measured on
                            // HyperOS 4 / Android 17 (2026-12-14):
                            // getSentFromPackage() returns null
                            // for this dynamically registered
                            // receiver for every sender kind (the
                            // settings app, a third-party app,
                            // shell), via direct call and via
                            // reflection, with no exception. The
                            // framework simply does not populate
                            // the sender here, so a null sender
                            // cannot be treated as forgery.
                            // Policy: a non-null sender must be
                            // the module app; a null sender falls
                            // through to the token check, which
                            // is the real gate. The token is a
                            // per-install random value held in
                            // module remote prefs, readable only
                            // by the module app and hooked target
                            // processes, so a third-party app
                            // cannot mint a valid nudge. Every
                            // rejection logs its reason so a
                            // silent drop stays distinguishable
                            // from a dead broadcast path.
                            String sender = null;
                            if (android.os.Build.VERSION.SDK_INT >= 34) {
                                try {
                                    sender = getSentFromPackage();
                                } catch (Throwable t) {
                                    mlog("MuseMask exitCheck sender"
                                            + " read failed: " + t);
                                }
                            }
                            mlog("MuseMask exitCheck recv sdk="
                                    + android.os.Build.VERSION.SDK_INT
                                    + " sender=" + sender);
                            if (sender != null
                                    && !MODULE_PACKAGE.equals(sender)) {
                                mlog("MuseMask exitCheck reject"
                                        + " sender-mismatch sender="
                                        + sender);
                                return;
                            }
                            String token = channelToken();
                            String given = intent.getStringExtra(EXTRA_TOKEN);
                            if (token.isEmpty() || !token.equals(given)) {
                                mlog("MuseMask exitCheck reject"
                                        + " token-mismatch storedLen="
                                        + token.length() + " givenLen="
                                        + (given == null ? -1 : given.length()));
                                return;
                            }
                            long now = System.currentTimeMillis();
                            long ts = intent.getLongExtra("ts", 0);
                            // Reject future timestamps outright so
                            // they cannot suppress later requests;
                            // expiry is judged by local receive
                            // time, never by the payload clock.
                            if (ts > now + 120000) {
                                mlog("MuseMask exitCheck reject future-ts"
                                        + " ts=" + ts + " now=" + now);
                                return;
                            }
                            if (ts <= exitIpHandledTs) {
                                mlog("MuseMask exitCheck reject stale-ts"
                                        + " ts=" + ts + " handled="
                                        + exitIpHandledTs);
                                return;
                            }
                            mlog("MuseMask exitCheck accepted ts=" + ts
                                    + " now=" + now);
                            exitIpHandledTs = Math.min(ts, now);
                            try {
                                SharedPreferences p =
                                        getRemotePreferences("musemask");
                                if (!p.getBoolean(KEY_IP_CHECK_ENABLED, true)) {
                                    return;
                                }
                                // URLs come from remote prefs only
                                // (writable solely by the settings
                                // app); broadcast extras are never
                                // fetched, so even a leaked token
                                // cannot make this process request
                                // an arbitrary address.
                                String echoUrl = p.getString(KEY_IP_ECHO_URL,
                                        DEFAULT_IP_ECHO_URL);
                                String geoUrl = p.getString(KEY_IP_GEO_URL,
                                        DEFAULT_IP_GEO_URL);
                                new Thread(() -> queryExitIp(pkg, echoUrl, geoUrl))
                                        .start();
                            } catch (Throwable ignored) {}
                            // Piggyback a fresh signal snapshot so
                            // the self-check fallback stays current
                            // after profile changes.
                            sendSignalReport(pkg, false);
                        }
                    };
            android.content.IntentFilter filter =
                    new android.content.IntentFilter(
                            "com.an.musemask.EXIT_CHECK");
            if (android.os.Build.VERSION.SDK_INT >= 33) {
                ctx.registerReceiver(receiver, filter,
                        android.content.Context.RECEIVER_EXPORTED);
            } else {
                ctx.registerReceiver(receiver, filter);
            }
            exitReceiverRegistered = true;
        } catch (Throwable ignored) {}
    }

    private static volatile long lastSignalReportMs = 0;

    private void scheduleSignalReport(String pkg) {
        android.os.Handler handler = new android.os.Handler(
                android.os.Looper.getMainLooper());
        Runnable[] retry = new Runnable[1];
        retry[0] = () -> {
            if (currentAppContext() == null) {
                handler.postDelayed(retry[0], 3000);
                return;
            }
            // Give the location hooks a moment to settle before
            // the snapshot reads them.
            handler.postDelayed(() -> sendSignalReport(pkg, true), 5000);
        };
        handler.postDelayed(retry[0], 3000);
    }

    private void sendSignalReport(String pkg, boolean coldStart) {
        long now = System.currentTimeMillis();
        if (!coldStart && now - lastSignalReportMs < 60000) return;
        lastSignalReportMs = now;
        try {
            android.content.Context ctx = currentAppContext();
            if (ctx == null) return;
            SignalCollector.collect(ctx, report -> {
                try {
                    // Attribute the snapshot to the effective
                    // per-app profile so the settings page can
                    // judge it against the right story.
                    report.put("profileId", profile.id);
                    report.put("userId",
                            android.os.Process.myUid() / 100000);
                    android.content.Intent i = new android.content.Intent(
                            "com.an.musemask.EXIT_READING");
                    i.setComponent(new android.content.ComponentName(
                            "com.an.musemask",
                            "com.an.musemask.ExitReadingReceiver"));
                    i.addFlags(android.content.Intent
                            .FLAG_INCLUDE_STOPPED_PACKAGES);
                    i.putExtra("signal_report", report.toString());
                    i.putExtra(EXTRA_TOKEN, channelToken());
                    ctx.sendBroadcast(i);
                    mlog("MuseMask signalReport pkg=" + pkg
                            + " hooked=" + report.optBoolean("hooked"));
                } catch (Throwable t) {
                    mlog("MuseMask signalReport failed: " + t);
                }
            });
        } catch (Throwable ignored) {}
    }

    private static String mainPackageName() {
        try {
            Class<?> at = Class.forName("android.app.ActivityThread");
            Object v = at.getMethod("currentPackageName").invoke(null);
            return v instanceof String ? (String) v : null;
        } catch (Throwable t) {
            return null;
        }
    }

    private static android.content.Context currentAppContext() {
        try {
            Class<?> at = Class.forName("android.app.ActivityThread");
            Object app = at.getMethod("currentApplication").invoke(null);
            return (android.content.Context) app;
        } catch (Throwable t) {
            return null;
        }
    }

    private void queryExitIp(String pkg, String echoUrl, String geoUrl) {
        String ip = "";
        String country = "";
        try {
            String echo = httpGet(echoUrl);
            if (echo != null) {
                ip = parseIp(echo);
                country = parseCountry(echo);
            }
            // Fallback echo services: the configured one may be
            // unreachable through the target app's proxy route
            // (observed: ipify connect/SSL failures on real routes
            // while ipinfo answered). Only used when the primary
            // yields no IP; still one query per user request.
            // A user who customised either endpoint (a privacy
            // choice) gets no fallback at all: their exit IP is
            // never sent to services they did not pick.
            boolean customEndpoints =
                    !DEFAULT_IP_ECHO_URL.equals(echoUrl)
                            || !DEFAULT_IP_GEO_URL.equals(geoUrl);
            String[] fallbackEcho = customEndpoints
                    ? new String[0]
                    : new String[]{
                            "https://ipinfo.io/json",
                            "https://checkip.amazonaws.com"};
            for (String fb : fallbackEcho) {
                if (!ip.isEmpty()) break;
                if (fb.equals(echoUrl)) continue;
                String body = httpGet(fb);
                if (body != null) {
                    ip = parseIp(body);
                    country = parseCountry(body);
                }
            }
            if (!ip.isEmpty() && country.isEmpty() && geoUrl != null
                    && !geoUrl.isEmpty()) {
                String geo = httpGet(geoUrl.replace("{ip}", ip));
                if (geo != null) country = parseCountry(geo);
            }
            if (!ip.isEmpty() && country.isEmpty() && !customEndpoints) {
                String geo = httpGet("https://ipinfo.io/" + ip + "/json");
                if (geo != null) country = parseCountry(geo);
            }
        } catch (Throwable ignored) {}
        try {
            org.json.JSONObject o = new org.json.JSONObject();
            o.put("ip", ip);
            o.put("country", country.toUpperCase(java.util.Locale.US));
            o.put("ts", System.currentTimeMillis());
            o.put("pkg", pkg);
            o.put("userId", android.os.Process.myUid() / 100000);
            // Cache for re-delivery: HyperOS WakePath rejects
            // broadcasts to the module app while its process is
            // not running, so a process-start reading would be
            // lost. Re-broadcast the cached reading on a slow
            // cadence until it has had ample chance to land
            // (the receiver overwrites by package, same ts).
            lastExitReadingJson = o.toString();
            exitResendCount = 0;
            sendExitReadingBroadcast();
            scheduleExitResend(pkg);
            mlog("MuseMask exitIp pkg=" + pkg + " ip=" + ip
                    + " country=" + country);
        } catch (Throwable t) {
            mlog("MuseMask exitIp write failed: " + t);
        }
    }

    private static volatile String lastExitReadingJson = null;
    private static volatile int exitResendCount = 0;
    private static final int EXIT_RESEND_MAX = 10;

    private void sendExitReadingBroadcast() {
        String json = lastExitReadingJson;
        if (json == null) return;
        android.content.Context ctx = currentAppContext();
        if (ctx == null) return;
        android.content.Intent i = new android.content.Intent(
                "com.an.musemask.EXIT_READING");
        i.setComponent(new android.content.ComponentName(
                "com.an.musemask",
                "com.an.musemask.ExitReadingReceiver"));
        i.addFlags(android.content.Intent.FLAG_INCLUDE_STOPPED_PACKAGES);
        i.putExtra("reading", json);
        i.putExtra(EXTRA_TOKEN, channelToken());
        ctx.sendBroadcast(i);
    }

    private void scheduleExitResend(String pkg) {
        android.os.Handler handler = new android.os.Handler(
                android.os.Looper.getMainLooper());
        handler.postDelayed(() -> {
            if (exitResendCount >= EXIT_RESEND_MAX) return;
            exitResendCount++;
            sendExitReadingBroadcast();
            // Piggyback a fresh signal snapshot so the whole
            // per-app row lands together once the module
            // process is reachable.
            sendSignalReport(pkg, true);
            scheduleExitResend(pkg);
        }, 60000);
    }

    private static String httpGet(String url) {
        try {
            java.net.HttpURLConnection conn = (java.net.HttpURLConnection)
                    new java.net.URL(url).openConnection();
            conn.setConnectTimeout(5000);
            conn.setReadTimeout(5000);
            conn.setRequestProperty("User-Agent", "musemask-exitcheck");
            StringBuilder sb = new StringBuilder();
            try (java.io.BufferedReader br = new java.io.BufferedReader(
                    new java.io.InputStreamReader(conn.getInputStream()))) {
                String line;
                while ((line = br.readLine()) != null) sb.append(line);
            }
            return sb.toString();
        } catch (Throwable t) {
            android.util.Log.i("MuseMask", "exitIp http failed url=" + url + " err=" + t);
            return null;
        }
    }

    private static String parseIp(String body) {
        try {
            org.json.JSONObject o = new org.json.JSONObject(body);
            String ip = o.optString("ip", o.optString("query", ""));
            if (!ip.isEmpty()) return ip.trim();
        } catch (Throwable ignored) {}
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("(\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}\\.\\d{1,3})")
                .matcher(body);
        return m.find() ? m.group(1) : "";
    }

    private static String parseCountry(String body) {
        try {
            org.json.JSONObject o = new org.json.JSONObject(body);
            String cc = o.optString("country_code",
                    o.optString("countryCode", ""));
            if (cc.isEmpty()) cc = o.optString("country", "");
            return cc.trim();
        } catch (Throwable t) {
            return "";
        }
    }

    private void readConfig(String pkg, boolean isSelf) {
        try {
            SharedPreferences p = getRemotePreferences("musemask");
            cfgLoc = p.getBoolean("loc", true);
            cfgTz = p.getBoolean("tz", true);
            cfgSim = p.getBoolean("sim", true);
            cfgVpn = p.getBoolean("vpn", true);
            cfgDevice = p.getBoolean("device", true);
            cfgWifi = p.getBoolean("wifi", true);
            cfgCell = p.getBoolean("cell", true);
            cfgWidevine = p.getBoolean("widevine", true);
            ProfileCatalog.Profile def = ProfileCatalog.fromJsonString(
                    p.getString("profile_json", null));
            // Per-app assignment: "<userId>:<pkg>" -> preset id.
            // The settings process always reads the default
            // profile so the home self-check shows the default
            // story; per-app readings arrive via signal reports.
            if (isSelf) {
                profile = def;
                profileSource = "default(self)";
            } else {
                java.util.Map<String, String> map =
                        ProfileCatalog.parseAppProfiles(
                                p.getString(KEY_APP_PROFILES, null));
                int userId = android.os.Process.myUid() / 100000;
                profile = ProfileCatalog.resolveProfile(def, map, userId, pkg);
                profileSource = profile == def ? "default"
                        : "app:" + ProfileCatalog.appProfileKey(userId, pkg);
            }
            resetWalkIfBaseChanged();
        } catch (Throwable t) {
            mlog("MuseMask readConfig failed, defaults on: " + t);
        }
    }

    private interface HookTask { void run() throws Throwable; }

    private void safe(String name, HookTask task) {
        try {
            task.run();
            mlog("MuseMask hook ok: " + name);
        } catch (Throwable t) {
            mlog("MuseMask hook failed: " + name + " -> " + t);
        }
    }

    private void hookMethod(Method m, XposedInterface.Hooker hooker) throws Throwable {
        hook(m).intercept(hooker);
    }

    private static Method find(Class<?> cls, String name, Class<?>... params) throws Throwable {
        return cls.getDeclaredMethod(name, params);
    }

    // ---------------- 定位 ----------------

    // Slow random walk: position drifts with momentum so consecutive fixes,
    // reported speed and bearing all agree (speed = displacement / dt).
    private static double walkLat = ProfileCatalog.US_LOS_ANGELES.lat;
    private static double walkLng = ProfileCatalog.US_LOS_ANGELES.lng;
    private static double walkBaseLat = walkLat;
    private static double walkBaseLng = walkLng;

    private static void resetWalkIfBaseChanged() {
        if (walkBaseLat != profile.lat || walkBaseLng != profile.lng) {
            walkBaseLat = profile.lat;
            walkBaseLng = profile.lng;
            walkLat = profile.lat;
            walkLng = profile.lng;
            walkVelLat = 0;
            walkVelLng = 0;
            walkAlt = profile.altitude;
        }
    }
    private static double walkVelLat = 0;   // m/s, north component
    private static double walkVelLng = 0;   // m/s, east component
    private static long walkLastMs = 0;
    private static float walkLastSpeed = 0.3f;
    private static float walkLastBearing = 0f;
    private static double walkAlt = 38d;

    private static final double METERS_PER_DEG_LAT = 111_320.0;

    static synchronized Location fakeLocation(String provider) {
        long now = System.currentTimeMillis();
        double dt = walkLastMs == 0 ? 1.0 : Math.max(0.05, (now - walkLastMs) / 1000.0);
        walkLastMs = now;
        // Night behaviour follows the profile timezone: a phone on a
        // nightstand does not stroll in circles at 3 a.m. Between
        // 23:00 and 06:30 Los Angeles time the walk collapses to
        // stationary GPS jitter (few metres, near-zero speed); the
        // slow stroll resumes in the morning.
        java.time.ZonedDateTime laNow =
                java.time.ZonedDateTime.now(java.time.ZoneId.of(profile.tzId));
        int laHour = laNow.getHour();
        boolean night = laHour >= 23 || laHour < 6
                || (laHour == 6 && laNow.getMinute() < 30);
        double speedCap = night ? 0.06 : 1.2;
        double radiusM = night ? 12 : 80;
        double kick = night ? 0.02 : 0.25;
        // velocity random walk with damping; cap at a slow stroll (1.2 m/s)
        walkVelLat = walkVelLat * 0.85 + (Math.random() - 0.5) * kick;
        walkVelLng = walkVelLng * 0.85 + (Math.random() - 0.5) * kick;
        double speedNow = Math.hypot(walkVelLat, walkVelLng);
        if (speedNow > speedCap) {
            walkVelLat *= speedCap / speedNow;
            walkVelLng *= speedCap / speedNow;
        }
        double dLatM = walkVelLat * dt;
        double dLngM = walkVelLng * dt;
        double newLat = walkLat + dLatM / METERS_PER_DEG_LAT;
        double newLng = walkLng + dLngM
                / (METERS_PER_DEG_LAT * Math.cos(Math.toRadians(profile.lat)));
        // stay within the radius of the base point; steer back when drifting out
        double distM = Math.hypot((newLat - profile.lat) * METERS_PER_DEG_LAT,
                (newLng - profile.lng) * METERS_PER_DEG_LAT
                        * Math.cos(Math.toRadians(profile.lat)));
        if (distM > radiusM) {
            walkVelLat = (profile.lat - walkLat) * METERS_PER_DEG_LAT * 0.02;
            walkVelLng = (profile.lng - walkLng) * METERS_PER_DEG_LAT
                    * Math.cos(Math.toRadians(profile.lat)) * 0.02;
            // The steer-back pull obeys the same speed cap, so the
            // night shrink does not produce a brisk "walk home".
            double pullSpeed = Math.hypot(walkVelLat, walkVelLng);
            if (pullSpeed > speedCap) {
                walkVelLat *= speedCap / pullSpeed;
                walkVelLng *= speedCap / pullSpeed;
            }
            newLat = walkLat + walkVelLat * dt / METERS_PER_DEG_LAT;
            newLng = walkLng + walkVelLng * dt
                    / (METERS_PER_DEG_LAT * Math.cos(Math.toRadians(profile.lat)));
        }
        double dispM = Math.hypot((newLat - walkLat) * METERS_PER_DEG_LAT,
                (newLng - walkLng) * METERS_PER_DEG_LAT
                        * Math.cos(Math.toRadians(profile.lat)));
        walkLat = newLat;
        walkLng = newLng;
        if (dispM > 0.01) {
            walkLastSpeed = (float) (dispM / dt);
            double brg = Math.toDegrees(Math.atan2(walkVelLng, walkVelLat));
            walkLastBearing = (float) ((brg + 360) % 360);
        }
        walkAlt += (Math.random() - 0.5) * (night ? 0.03 : 0.15);
        walkAlt = Math.max(profile.altitude - 1.5,
                Math.min(profile.altitude + 1.5, walkAlt));

        Location l = new Location(provider != null ? provider : LocationManager.GPS_PROVIDER);
        l.setLatitude(walkLat);
        l.setLongitude(walkLng);
        l.setAccuracy(5f + (float) (Math.random() * 10f));
        l.setAltitude(walkAlt);
        l.setSpeed(walkLastSpeed);
        l.setBearing(walkLastBearing);
        try { l.setVerticalAccuracyMeters(3f + (float) (Math.random() * 3)); } catch (Throwable ignored) {}
        try { l.setSpeedAccuracyMetersPerSecond(0.3f + (float) (Math.random() * 0.4)); } catch (Throwable ignored) {}
        try { l.setBearingAccuracyDegrees(8f + (float) (Math.random() * 10)); } catch (Throwable ignored) {}
        l.setTime(now);
        l.setElapsedRealtimeNanos(SystemClock.elapsedRealtimeNanos());
        Bundle extras = new Bundle();
        extras.putInt("satellites", SAT_USED_IN_FIX);
        l.setExtras(extras);
        return l;
    }

    // Satellite table shared by GnssStatus and the location extras so the
    // visible count, used-in-fix count and carrier frequencies all agree.
    // constellation: 1=GPS, 3=GLONASS, 5=BEIDOU, 6=GALILEO
    // columns: constellation, svid, baseCn0, carrierHz, usedInFix(1/0)
    private static final float[][] SAT_TABLE = {
            {1, 5, 38, 1575.42e6f, 1}, {1, 9, 34, 1575.42e6f, 1},
            {1, 12, 41, 1575.42e6f, 1}, {1, 15, 29, 1575.42e6f, 1},
            {1, 21, 36, 1575.42e6f, 1}, {1, 25, 31, 1575.42e6f, 1},
            {1, 29, 27, 1575.42e6f, 1}, {1, 31, 25, 1575.42e6f, 1},
            {6, 11, 33, 1575.42e6f, 1}, {6, 19, 30, 1575.42e6f, 1},
            {6, 24, 28, 1575.42e6f, 0}, {3, 7, 26, 1602.5625e6f, 1},
            {3, 18, 24, 1603.125e6f, 0}, {5, 21, 22, 1561.098e6f, 0},
    };

    private static final int SAT_USED_IN_FIX = countUsedInFix();

    private static int countUsedInFix() {
        int n = 0;
        for (float[] s : SAT_TABLE) if (s[4] == 1) n++;
        return n;
    }

    private LocationListener wrapListener(LocationListener orig) {
        if (orig == null) return null;
        return new LocationListener() {
            @Override
            public void onLocationChanged(Location location) {
                orig.onLocationChanged(fakeLocation(location != null ? location.getProvider() : null));
            }

            @Override
            public void onLocationChanged(List<Location> locations) {
                List<Location> out = new ArrayList<>();
                for (Location l : locations) out.add(fakeLocation(l != null ? l.getProvider() : null));
                orig.onLocationChanged(out);
            }

            @Override
            public void onProviderEnabled(String provider) { orig.onProviderEnabled(provider); }

            @Override
            public void onProviderDisabled(String provider) { orig.onProviderDisabled(provider); }

            @Override
            @Deprecated
            public void onStatusChanged(String provider, int status, Bundle extras) {
                orig.onStatusChanged(provider, status, extras);
            }
        };
    }

    private void hookLocation() throws Throwable {
        // getLastKnownLocation(String) -> 伪造
        hookMethod(find(LocationManager.class, "getLastKnownLocation", String.class),
                chain -> fakeLocation((String) chain.getArgs().get(0)));

        // 所有 requestLocationUpdates / requestSingleUpdate 重载：包装 LocationListener 参数
        for (Method m : LocationManager.class.getDeclaredMethods()) {
            String n = m.getName();
            if (n.equals("requestLocationUpdates") || n.equals("requestSingleUpdate")) {
                hookMethod(m, chain -> {
                    List<Object> args = new ArrayList<>(chain.getArgs());
                    for (int i = 0; i < args.size(); i++) {
                        if (args.get(i) instanceof LocationListener) {
                            args.set(i, wrapListener((LocationListener) args.get(i)));
                        }
                    }
                    return chain.proceed(args.toArray());
                });
            } else if (n.equals("getCurrentLocation")) {
                hookMethod(m, chain -> {
                    List<Object> args = new ArrayList<>(chain.getArgs());
                    for (int i = 0; i < args.size(); i++) {
                        if (args.get(i) instanceof Consumer) {
                            @SuppressWarnings("unchecked")
                            Consumer<Location> orig = (Consumer<Location>) args.get(i);
                            Consumer<Location> wrapped = loc -> orig.accept(
                                    fakeLocation(loc != null ? loc.getProvider() : null));
                            args.set(i, wrapped);
                        }
                    }
                    return chain.proceed(args.toArray());
                });
            }
        }
        safe("location.mockFlags", () -> {
            hookMethod(find(Location.class, "isFromMockProvider"), chain -> false);
            try {
                hookMethod(find(Location.class, "isMock"), chain -> false);
            } catch (Throwable ignored) {}
        });
        safe("location.gnss", () -> {
            for (Method m : LocationManager.class.getDeclaredMethods()) {
                if (m.getName().equals("registerGnssStatusCallback")) {
                    hookMethod(m, chain -> {
                        List<Object> args = new ArrayList<>(chain.getArgs());
                        for (int i = 0; i < args.size(); i++) {
                            if (args.get(i) instanceof GnssStatus.Callback) {
                                args.set(i, wrapGnssCallback((GnssStatus.Callback) args.get(i)));
                            }
                        }
                        return chain.proceed(args.toArray());
                    });
                }
            }
        });
        safe("location.fused", this::hookFused);
    }

    private GnssStatus.Callback wrapGnssCallback(GnssStatus.Callback orig) {
        return new GnssStatus.Callback() {
            @Override public void onStarted() { orig.onStarted(); }
            @Override public void onStopped() { orig.onStopped(); }
            @Override public void onFirstFix(int ttffMillis) { orig.onFirstFix(ttffMillis); }
            @Override public void onSatelliteStatusChanged(GnssStatus status) {
                GnssStatus fake = fakeGnssStatus();
                orig.onSatelliteStatusChanged(fake != null ? fake : status);
            }
        };
    }

    private GnssStatus fakeGnssStatus() {
        try {
            Class<?> builderCls = Class.forName("android.location.GnssStatus$Builder");
            Object builder = builderCls.getDeclaredConstructor().newInstance();
            Method addSat = null;
            for (Method m : builderCls.getDeclaredMethods()) {
                if (m.getName().equals("addSatellite")) { addSat = m; break; }
            }
            if (addSat == null) return null;
            addSat.setAccessible(true);
            for (int i = 0; i < SAT_TABLE.length; i++) {
                float[] s = SAT_TABLE[i];
                float cn0 = s[2] + (float) ((Math.random() - 0.5) * 3);
                float elevation = 18f + (i * 11) % 55;
                float azimuth = (i * 47) % 360;
                addSat.invoke(builder, (int) s[0], (int) s[1], cn0, elevation, azimuth,
                        true, true, s[4] == 1, true, s[3], true, cn0 - 2f);
            }
            return (GnssStatus) builderCls.getMethod("build").invoke(builder);
        } catch (Throwable t) {
            mlog("MuseMask fakeGnssStatus failed: " + t);
            return null;
        }
    }

    // GMS client classes live in the target app's dex, not the module's:
    // they must be resolved through the app classloader captured in
    // onPackageReady, otherwise Class.forName silently misses them.
    private Class<?> gmsClass(String name) throws ClassNotFoundException {
        if (appLoader != null) {
            try {
                return Class.forName(name, false, appLoader);
            } catch (ClassNotFoundException ignored) {
            }
        }
        return Class.forName(name);
    }

    private final java.util.Set<Class<?>> taskHookedClasses =
            java.util.Collections.synchronizedSet(new java.util.HashSet<>());

    // Install getResult + addOnSuccessListener hooks on one concrete Task
    // class (base Task or its obfuscated implementation), once per class.
    private void ensureTaskHooks(Class<?> tc) {
        if (tc == null || !taskHookedClasses.add(tc)) return;
        safe("fused.taskHooks." + tc.getSimpleName(), () -> {
            Class<?> listenerCls = gmsClass("com.google.android.gms.tasks.OnSuccessListener");
            for (Method m : tc.getDeclaredMethods()) {
                // Abstract declarations on the base Task class have
                // no body to hook; the concrete implementation class
                // is hooked separately.
                if (java.lang.reflect.Modifier.isAbstract(m.getModifiers())) continue;
                if (m.getName().equals("getResult")) {
                    hookMethod(m, chain -> {
                        Object result = chain.proceed();
                        if (result instanceof Location loc) {
                            return fakeLocation(loc.getProvider());
                        }
                        return result;
                    });
                } else if (m.getName().equals("addOnSuccessListener")
                        && m.getParameterCount() >= 1
                        && m.getParameterTypes()[m.getParameterCount() - 1] == listenerCls) {
                    hookMethod(m, chain -> {
                        List<Object> args = new ArrayList<>(chain.getArgs());
                        int last = args.size() - 1;
                        Object origListener = args.get(last);
                        if (origListener != null) {
                            Object wrapped = java.lang.reflect.Proxy.newProxyInstance(
                                    listenerCls.getClassLoader(),
                                    new Class<?>[]{listenerCls},
                                    (proxy, method, margs) -> {
                                        if (method.getName().equals("onSuccess") && margs != null
                                                && margs.length == 1 && margs[0] instanceof Location) {
                                            margs = new Object[]{fakeLocation(
                                                    ((Location) margs[0]).getProvider())};
                                        }
                                        return method.invoke(origListener, margs);
                                    });
                            args.set(last, wrapped);
                        }
                        return chain.proceed(args.toArray());
                    });
                }
            }
            mlog("MuseMask fused: task hooks installed on " + tc.getName());
        });
    }

    private final java.util.Set<Class<?>> clientHookedClasses =
            java.util.Collections.synchronizedSet(new java.util.HashSet<>());

    // Synthetic fused deliveries, keyed by the app's LocationCallback.
    // Real GMS delivery indoors can stall for minutes, leaving the app
    // with no callback at all; the module therefore also synthesizes
    // fake LocationResult deliveries on the request's own cadence.
    private final java.util.Map<Object, android.os.Handler> syntheticHandlers =
            java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());
    private final java.util.Map<Object, Runnable> syntheticTasks =
            java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());

    private static boolean isFusedCallback(Object o) {
        if (o == null) return false;
        Class<?> c = o.getClass();
        while (c != null) {
            if (c.getName().equals("com.google.android.gms.location.LocationCallback")) {
                return true;
            }
            c = c.getSuperclass();
        }
        return false;
    }

    private static long readRequestLong(Object request, long fallback, String... names) {
        if (request == null) return fallback;
        for (String name : names) {
            try {
                Object v = request.getClass().getMethod(name).invoke(request);
                if (v instanceof Number n) return n.longValue();
            } catch (Throwable ignored) {}
        }
        return fallback;
    }

    private void cancelSyntheticFused(Object callback) {
        if (callback == null) return;
        android.os.Handler h = syntheticHandlers.remove(callback);
        Runnable r = syntheticTasks.remove(callback);
        if (h != null && r != null) h.removeCallbacks(r);
    }

    private void scheduleSyntheticFused(List<Object> args) {
        Object callback = null;
        Object request = null;
        android.os.Looper looper = null;
        java.util.concurrent.Executor executor = null;
        for (Object a : args) {
            if (a == null) continue;
            if (isFusedCallback(a)) callback = a;
            else if (a.getClass().getName().equals(
                    "com.google.android.gms.location.LocationRequest")) request = a;
            else if (a instanceof android.os.Looper l) looper = l;
            else if (a instanceof java.util.concurrent.Executor e) executor = e;
        }
        if (callback == null) return; // PendingIntent path: extractResult covers it
        long intervalMs = readRequestLong(request, 5000,
                "getIntervalMillis", "getInterval", "getMinUpdateIntervalMillis");
        if (intervalMs <= 0) intervalMs = 1000;
        intervalMs = Math.max(1000, Math.min(60000, intervalMs));
        long maxUpdates = readRequestLong(request, Integer.MAX_VALUE,
                "getMaxUpdates", "getNumUpdates");
        if (maxUpdates <= 0) maxUpdates = Integer.MAX_VALUE;
        final long interval = intervalMs;
        final long max = maxUpdates;
        final Object cb = callback;
        final java.util.concurrent.Executor exec = executor;
        cancelSyntheticFused(cb);
        android.os.Handler handler = new android.os.Handler(
                looper != null ? looper : android.os.Looper.getMainLooper());
        int[] delivered = {0};
        Runnable task = new Runnable() {
            @Override
            public void run() {
                if (delivered[0] >= max) {
                    syntheticHandlers.remove(cb);
                    syntheticTasks.remove(cb);
                    return;
                }
                try {
                    Class<?> resultCls = gmsClass(
                            "com.google.android.gms.location.LocationResult");
                    Object result = resultCls.getMethod("create", List.class)
                            .invoke(null, List.of(fakeLocation("fused")));
                    Method onResult = cb.getClass().getMethod("onLocationResult", resultCls);
                    Runnable deliver = () -> {
                        try {
                            onResult.invoke(cb, result);
                        } catch (Throwable t) {
                            mlog("MuseMask fused synthetic deliver failed: " + t);
                        }
                    };
                    if (exec != null) exec.execute(deliver); else deliver.run();
                } catch (Throwable t) {
                    mlog("MuseMask fused synthetic failed: " + t);
                    return;
                }
                delivered[0]++;
                if (delivered[0] < max) {
                    handler.postDelayed(this, interval);
                } else {
                    // Done: drop the bookkeeping entries so a finished
                    // registration does not retain its callback.
                    syntheticHandlers.remove(cb);
                    syntheticTasks.remove(cb);
                }
            }
        };
        syntheticHandlers.put(cb, handler);
        syntheticTasks.put(cb, task);
        handler.postDelayed(task, 300);
    }

    // Hook getLastLocation/getCurrentLocation on the concrete fused client
    // impl: return an already-completed Task carrying the fake location, so
    // every listener/getResult path downstream sees only the fake value.
    // requestLocationUpdates additionally gets synthetic deliveries (above);
    // genuine GMS deliveries still pass through the LocationResult hooks.
    private void ensureClientHooks(Class<?> impl) {
        if (impl == null || !clientHookedClasses.add(impl)) return;
        safe("fused.clientHooks." + impl.getSimpleName(), () -> {
            Class<?> tasksCls = gmsClass("com.google.android.gms.tasks.Tasks");
            Method forResult = tasksCls.getMethod("forResult", Object.class);
            for (Method m : impl.getDeclaredMethods()) {
                if (m.getName().equals("getLastLocation")
                        || m.getName().equals("getCurrentLocation")) {
                    hookMethod(m, chain ->
                            forResult.invoke(null, fakeLocation("fused")));
                } else if (m.getName().equals("requestLocationUpdates")) {
                    hookMethod(m, chain -> {
                        Object result = chain.proceed();
                        try {
                            scheduleSyntheticFused(new ArrayList<>(chain.getArgs()));
                        } catch (Throwable t) {
                            mlog("MuseMask fused synthetic schedule failed: " + t);
                        }
                        return result;
                    });
                } else if (m.getName().equals("removeLocationUpdates")) {
                    hookMethod(m, chain -> {
                        for (Object a : chain.getArgs()) {
                            if (isFusedCallback(a)) cancelSyntheticFused(a);
                        }
                        return chain.proceed();
                    });
                }
            }
            mlog("MuseMask fused: client hooks installed on " + impl.getName());
        });
    }

    // Fused location: GMS client classes run in the app process; intercept result delivery.
    private void hookFused() throws Throwable {
        Class<?> taskCls;
        try {
            taskCls = gmsClass("com.google.android.gms.tasks.Task");
        } catch (ClassNotFoundException e) {
            mlog("MuseMask fused: GMS classes absent in this process, skipped");
            return;
        }
        // Task is abstract; the concrete implementation (obfuscated, e.g.
        // tasks.zza) overrides getResult and the addOn*Listener family, so
        // base-class hooks alone never fire for
        // fused.getLastLocation().addOnSuccessListener(...). Hook the base
        // class plus every concrete class seen at runtime (see
        // fused.clientTask below).
        java.util.List<Class<?>> taskClasses = new ArrayList<>();
        taskClasses.add(taskCls);
        try {
            taskClasses.add(gmsClass("com.google.android.gms.tasks.TaskImpl"));
        } catch (ClassNotFoundException ignored) {
        }
        // FusedLocationProviderClient is an interface; its impl is an
        // obfuscated internal class. Intercept the LocationServices factory
        // (concrete static) and hook the returned impl class dynamically.
        safe("fused.clientTask", () -> {
            Class<?> servicesCls = gmsClass(
                    "com.google.android.gms.location.LocationServices");
            for (Method m : servicesCls.getDeclaredMethods()) {
                if (m.getName().equals("getFusedLocationProviderClient")) {
                    hookMethod(m, chain -> {
                        Object client = chain.proceed();
                        if (client != null) ensureClientHooks(client.getClass());
                        return client;
                    });
                }
            }
        });
        safe("fused.taskHooks", () -> {
            for (Class<?> tc : taskClasses) ensureTaskHooks(tc);
        });
        safe("fused.extractResult", () -> {
            Class<?> resultCls = gmsClass("com.google.android.gms.location.LocationResult");
            hookMethod(resultCls.getMethod("extractResult", android.content.Intent.class), chain -> {
                Object result = chain.proceed();
                if (result == null) return null;
                try {
                    return resultCls.getMethod("create", List.class)
                            .invoke(null, List.of(fakeLocation(null)));
                } catch (Throwable t) {
                    return result;
                }
            });
        });
        // LocationCallback path: results reach the app as LocationResult and are
        // read via getLastLocation()/getLocations(). Substitute at creation and
        // at read time so the callback can never surface a real coordinate.
        safe("fused.locationResult", () -> {
            Class<?> resultCls = gmsClass("com.google.android.gms.location.LocationResult");
            hookMethod(resultCls.getMethod("create", List.class), chain -> {
                List<Object> args = new ArrayList<>(chain.getArgs());
                Object listArg = args.get(0);
                String provider = null;
                if (listArg instanceof List<?> list && !list.isEmpty()
                        && list.get(0) instanceof Location first) {
                    provider = first.getProvider();
                }
                args.set(0, List.of(fakeLocation(provider)));
                return chain.proceed(args.toArray());
            });
            hookMethod(resultCls.getMethod("getLastLocation"), chain -> {
                Object result = chain.proceed();
                if (result instanceof Location loc) return fakeLocation(loc.getProvider());
                return result;
            });
            hookMethod(resultCls.getMethod("getLocations"), chain -> {
                Object result = chain.proceed();
                if (result instanceof List<?> list) {
                    List<Location> out = new ArrayList<>();
                    for (Object o : list) {
                        out.add(fakeLocation(o instanceof Location l ? l.getProvider() : null));
                    }
                    return out;
                }
                return result;
            });
        });
        // requestLocationUpdates(LocationRequest, LocationCallback, Looper) and
        // the Executor overload: wrap the callback's onLocationResult delivery by
        // substituting the LocationResult argument before the app's override runs.
        safe("fused.locationCallback", () -> {
            Class<?> callbackCls = gmsClass(
                    "com.google.android.gms.location.LocationCallback");
            Class<?> resultCls = gmsClass(
                    "com.google.android.gms.location.LocationResult");
            Method onResult = callbackCls.getMethod("onLocationResult", resultCls);
            hookMethod(onResult, chain -> {
                List<Object> args = new ArrayList<>(chain.getArgs());
                try {
                    args.set(0, resultCls.getMethod("create", List.class)
                            .invoke(null, List.of(fakeLocation(null))));
                } catch (Throwable ignored) {}
                return chain.proceed(args.toArray());
            });
        });
    }

    // ---------------- 时区 / 语言 ----------------

    private static boolean isRnI18nCaller() {
        // UI/reporting paths that legitimately need the real locale:
        // RN i18n modules, ICU (JS Intl derives its default locale
        // through it), and any locale/language helper. Detection
        // callers outside these still see en_US.
        for (StackTraceElement e : Thread.currentThread().getStackTrace()) {
            String cn = e.getClassName().toLowerCase(Locale.US);
            if (cn.contains("i18n") || cn.contains("locale")
                    || cn.contains("localization") || cn.contains("intl")
                    || cn.contains("icu") || cn.contains("hermes")
                    || cn.contains("language")
                    // Server-driven status/activity payloads pick
                    // their display language from Locale.getDefault
                    // while parsing (observed: the plan/quota card
                    // on the new-chat home rendered English under
                    // the spoof). That is a UI path, not detection.
                    || cn.contains("activitydatasource")
                    // The settings-page subscription payload is
                    // localised server-side by the locale in the
                    // User-Agent (observed 2026-12-14: quota card
                    // rendered English while Accept-Language
                    // already reported the real locale and the
                    // rest of settings stayed Chinese). Let the
                    // UA builder see the real locale so the
                    // server localises the card in Chinese; this
                    // is the same "locale reported to the server
                    // stays Chinese" split as Accept-Language
                    // above. General network callers stay
                    // spoofed.
                    || cn.contains("aurauseragent")) {
                return true;
            }
        }
        return false;
    }

    private void hookTimeZoneLocale() throws Throwable {
        safe("timezone.sysprops", this::hookTzSystemProperties);
        hookMethod(find(TimeZone.class, "getDefault"),
                chain -> TimeZone.getTimeZone(profile.tzId));
        hookMethod(find(ZoneId.class, "systemDefault"),
                chain -> ZoneId.of(profile.tzId));
        // Caller-aware: React Native's I18nManager derives the JS
        // UI language from Locale.getDefault(), so returning en_US
        // to it flips RN screens (and server-generated activity
        // titles keyed off the reported locale) to English. Let the
        // RN i18n path see the real locale; every other caller
        // still gets en_US.
        hookMethod(find(Locale.class, "getDefault"), chain -> {
            if (isRnI18nCaller()) return chain.proceed();
            return profile.locale();
        });
        try {
            hookMethod(find(Locale.class, "getDefault", Locale.Category.class),
                    chain -> {
                        if (isRnI18nCaller()) return chain.proceed();
                        return profile.locale();
                    });
        } catch (Throwable ignored) {
        }
        safe("locale.localeList", () -> {
            Class<?> localeListCls = Class.forName("android.os.LocaleList");
            hookMethod(localeListCls.getMethod("getDefault"), chain -> {
                if (isRnI18nCaller()) return chain.proceed();
                try {
                    return localeListCls.getMethod("forLanguageTags", String.class)
                            .invoke(null, profile.languageTag);
                } catch (Throwable t) {
                    return chain.proceed();
                }
            });
        });
        safe("timezone.icu", () -> {
            Class<?> icuTzCls = Class.forName("android.icu.util.TimeZone");
            hookMethod(icuTzCls.getMethod("getDefault"), chain -> {
                try {
                    return icuTzCls.getMethod("getTimeZone", String.class).invoke(null, profile.tzId);
                } catch (Throwable t) {
                    return chain.proceed();
                }
            });
        });
        // ICU's default locale feeds JS Intl and date/number
        // formatting in the UI; keep it real so the interface and
        // the locale reported to the server stay Chinese. The
        // spoofed surface (Locale.getDefault for non-UI callers,
        // timezone, carrier, GPS, IP) is unchanged.
        safe("locale.icuDefault", () -> {
            Class<?> ulocaleCls = Class.forName("android.icu.util.ULocale");
            hookMethod(ulocaleCls.getMethod("getDefault"), chain -> {
                Object real = chain.proceed();
                return real;
            });
        });
        // Deliberately no Resources.getConfiguration hook: rewriting
        // the resource configuration locale flips the target app's
        // own UI language to English. Locale.getDefault/LocaleList
        // above cover the usual detection surface, while the UI
        // keeps the real (Chinese) resource locale — the same split
        // Android's per-app language feature produces.
    }

    // ---------------- SIM / 运营商 ----------------

    private void hookSim() throws Throwable {
        for (Method m : TelephonyManager.class.getDeclaredMethods()) {
            Object fixed;
            switch (m.getName()) {
                case "getSimOperator":
                case "getNetworkOperator":
                    fixed = profile.carrier.mccMnc();
                    break;
                case "getSimOperatorName":
                case "getNetworkOperatorName":
                    fixed = profile.carrier.name;
                    break;
                case "getSimCountryIso":
                case "getNetworkCountryIso":
                    fixed = profile.carrier.country;
                    break;
                case "getSimState":
                    fixed = TelephonyManager.SIM_STATE_READY;
                    break;
                case "getPhoneType":
                    fixed = TelephonyManager.PHONE_TYPE_GSM;
                    break;
                case "getNetworkType":
                case "getDataNetworkType":
                case "getVoiceNetworkType":
                    fixed = TelephonyManager.NETWORK_TYPE_NR;
                    break;
                case "getIccId":
                case "getSimSerialNumber":
                    fixed = profile.carrier.iccid;
                    break;
                case "getSubscriberId":
                    fixed = profile.carrier.imsi;
                    break;
                case "getLine1Number":
                    // Empty: many real US SIMs store no MSISDN, and an
                    // absent number is less conspicuous than one from
                    // the reserved fictional 555-01xx range.
                    fixed = "";
                    break;
                case "getVoiceMailNumber":
                case "getGroupIdLevel1":
                case "getMeid":
                    fixed = "";
                    break;
                case "getImei":
                case "getDeviceId":
                    fixed = device().imei;
                    break;
                default:
                    continue;
            }
            final Object value = fixed;
            safe("sim." + m.getName(), () -> hookMethod(m, chain -> value));
        }

        safe("sim.subscriptions", () -> {
            hookMethod(find(SubscriptionManager.class, "getActiveSubscriptionInfoList"),
                    chain -> fakeSubscriptions());
            // by-id and by-slot lookups must not leak the real subscription
            for (Method m : SubscriptionManager.class.getDeclaredMethods()) {
                String n = m.getName();
                if (n.equals("getActiveSubscriptionInfo")
                        || n.equals("getActiveSubscriptionInfoForSimSlotIndex")) {
                    hookMethod(m, chain -> {
                        List<SubscriptionInfo> subs = fakeSubscriptions();
                        return subs.isEmpty() ? null : subs.get(0);
                    });
                } else if (n.equals("getActiveSubscriptionInfoList")
                        && m.getParameterCount() == 1) {
                    hookMethod(m, chain -> fakeSubscriptions());
                }
            }
            hookMethod(find(SubscriptionManager.class, "getActiveSubscriptionInfoCount"),
                    chain -> 1);
            hookMethod(find(SubscriptionManager.class, "getDefaultSubscriptionId"),
                    chain -> 1);
            hookMethod(find(SubscriptionManager.class, "getDefaultDataSubscriptionId"),
                    chain -> 1);
            hookMethod(find(SubscriptionManager.class, "getDefaultSmsSubscriptionId"),
                    chain -> 1);
            hookMethod(find(SubscriptionManager.class, "getDefaultVoiceSubscriptionId"),
                    chain -> 1);
        });
    }

    private List<SubscriptionInfo> fakeSubscriptions() {
        List<SubscriptionInfo> out = new ArrayList<>();
        try {
            Class<?> builderCls = Class.forName("android.telephony.SubscriptionInfo$Builder");
            Object builder = builderCls.getDeclaredConstructor().newInstance();
            callBuilder(builderCls, builder, "setId", new Class<?>[]{int.class}, 1);
            callBuilder(builderCls, builder, "setIccId", new Class<?>[]{String.class}, profile.carrier.iccid);
            callBuilder(builderCls, builder, "setSimSlotIndex", new Class<?>[]{int.class}, 0);
            callBuilder(builderCls, builder, "setDisplayName", new Class<?>[]{CharSequence.class}, profile.carrier.name);
            callBuilder(builderCls, builder, "setCarrierName", new Class<?>[]{CharSequence.class}, profile.carrier.name);
            callBuilder(builderCls, builder, "setNumber", new Class<?>[]{String.class},
                    "");
            callBuilder(builderCls, builder, "setCountryIso", new Class<?>[]{String.class}, profile.carrier.country);
            try {
                callBuilder(builderCls, builder, "setMccString", new Class<?>[]{String.class}, profile.carrier.mcc);
                callBuilder(builderCls, builder, "setMncString", new Class<?>[]{String.class}, profile.carrier.mnc);
            } catch (NoSuchMethodException e) {
                try {
                    callBuilder(builderCls, builder, "setMcc", new Class<?>[]{String.class}, profile.carrier.mcc);
                    callBuilder(builderCls, builder, "setMnc", new Class<?>[]{String.class}, profile.carrier.mnc);
                } catch (NoSuchMethodException e2) {
                    callBuilder(builderCls, builder, "setMcc", new Class<?>[]{int.class}, Integer.parseInt(profile.carrier.mcc));
                    callBuilder(builderCls, builder, "setMnc", new Class<?>[]{int.class}, Integer.parseInt(profile.carrier.mnc));
                }
            }
            Object info = builderCls.getMethod("build").invoke(builder);
            out.add((SubscriptionInfo) info);
        } catch (Throwable t) {
            mlog("MuseMask fakeSubscriptions failed: " + t);
        }
        return out;
    }

    private static void callBuilder(Class<?> cls, Object obj, String name,
                                    Class<?>[] types, Object... args) throws Throwable {
        Method m = cls.getMethod(name, types);
        m.invoke(obj, args);
    }

    // ---------------- VPN 痕迹 ----------------

    // Always installed. The platform returns null from
    // getNetworkInterfaces() on this device, and ordinary callers
    // dereference the Enumeration unchecked, so null must never escape.
    // cfgVpn on: filter VPN interfaces (synthesize lo+wlan0 when the native
    // enumeration is empty/null). cfgVpn off: pure passthrough; a null
    // result is repaired by probing well-known interface names through
    // getByName so real interfaces (including tun0) stay visible.
    private void hookNetworkInterfacesGuard() throws Throwable {
        Class<?> niCls = Class.forName("java.net.NetworkInterface");
        hookMethod(niCls.getMethod("getNetworkInterfaces"), chain -> {
            try {
                Object result = chain.proceed();
                if (result instanceof java.util.Enumeration<?> en) {
                    List<Object> all = new ArrayList<>();
                    while (en.hasMoreElements()) all.add(en.nextElement());
                    if (!all.isEmpty()) {
                        if (!cfgVpn) return java.util.Collections.enumeration(all);
                        List<Object> kept = new ArrayList<>();
                        for (Object ni : all) {
                            String name = (String) niCls.getMethod("getName").invoke(ni);
                            if (!isVpnInterfaceName(name)) kept.add(ni);
                        }
                        return java.util.Collections.enumeration(kept);
                    }
                }
                // Native enumeration is null/empty for ordinary apps on this
                // device. Rebuild it from ConnectivityManager so real
                // interfaces (tun0 included when the VPN switch is off)
                // stay visible instead of an empty list.
                List<Object> built = buildInterfacesFromConnectivity(niCls);
                if (!built.isEmpty()) return java.util.Collections.enumeration(built);
                if (cfgVpn) {
                    return java.util.Collections.enumeration(synthesizeInterfaces(niCls));
                }
                return java.util.Collections.enumeration(new ArrayList<>());
            } catch (Throwable t) {
                mlog("MuseMask vpn.networkInterfaces guard failed: " + t);
                return java.util.Collections.enumeration(new ArrayList<>());
            }
        });
        // getByName/getByIndex must agree with the enumeration above:
        // with cfgVpn on, never hand back the real wlan0 with its LAN
        // address. Prefer the platform's real interface object with its
        // addresses rewritten to the profile (every other field stays
        // platform-initialized, so address getters cannot NPE on a
        // half-built synthetic object); fall back to a synthesized
        // interface only when the platform returns null.
        hookMethod(niCls.getMethod("getByName", String.class), chain -> {
            String name = (String) chain.getArgs().get(0);
            if (!cfgVpn || Boolean.TRUE.equals(inProfileBuild.get())) {
                return chain.proceed();
            }
            if (isVpnInterfaceName(name)) return null;
            try {
                Object real = chain.proceed();
                if (real != null) {
                    rewriteInterfaceAddresses(real, name);
                    return real;
                }
                return findProfileInterface(niCls, name, -1);
            } catch (Throwable t) {
                mlog("MuseMask vpn.getByName profile failed: " + t);
                return chain.proceed();
            }
        });
        hookMethod(niCls.getMethod("getByIndex", int.class), chain -> {
            if (!cfgVpn || Boolean.TRUE.equals(inProfileBuild.get())) {
                return chain.proceed();
            }
            try {
                Object real = chain.proceed();
                if (real == null) {
                    int index = (Integer) chain.getArgs().get(0);
                    return findProfileInterface(niCls, null, index);
                }
                String name = (String) niCls.getMethod("getName").invoke(real);
                if (isVpnInterfaceName(name)) return null;
                rewriteInterfaceAddresses(real, name);
                return real;
            } catch (Throwable t) {
                mlog("MuseMask vpn.getByIndex profile failed: " + t);
                return chain.proceed();
            }
        });
    }

    // Set while building profile interfaces, so the getByName hook
    // passes through to the platform instead of recursing.
    private final ThreadLocal<Boolean> inProfileBuild = new ThreadLocal<>();

    // Rewrite a real interface object's addresses to the profile's
    // (wlan0/eth0 -> 192.168.1.47/24; lo keeps 127.0.0.1). All other
    // fields stay platform-initialized.
    private void rewriteInterfaceAddresses(Object ni, String name) {
        try {
            if (name == null || name.equals("lo")) return;
            if (!name.equals("wlan0") && !name.equals("eth0")) return;
            Class<?> iaCls = Class.forName("java.net.InterfaceAddress");
            Object ia = makeInterfaceAddress(iaCls, "192.168.1.47", 24, "192.168.1.255");
            // Android 17 libcore layout (verified on device): addrs is
            // InetAddress[], bindings is InterfaceAddress[].
            Object bindings = java.lang.reflect.Array.newInstance(iaCls, 1);
            java.lang.reflect.Array.set(bindings, 0, ia);
            setFieldDeepQuiet(ni, "bindings", bindings);
            setFieldDeepQuiet(ni, "addrs",
                    new java.net.InetAddress[]{java.net.InetAddress.getByName("192.168.1.47")});
        } catch (Throwable t) {
            mlog("MuseMask rewriteInterfaceAddresses failed: " + t);
        }
    }

    private static Object makeInterfaceAddress(Class<?> iaCls, String ip,
                                               int prefix, String broadcast)
            throws Throwable {
        Class<?> unsafeCls = Class.forName("sun.misc.Unsafe");
        Field theUnsafe = unsafeCls.getDeclaredField("theUnsafe");
        theUnsafe.setAccessible(true);
        Object unsafe = theUnsafe.get(null);
        Object ia = unsafeCls.getMethod("allocateInstance", Class.class).invoke(unsafe, iaCls);
        setFieldDeepQuiet(ia, "address", java.net.InetAddress.getByName(ip));
        // Android 17 names it maskLength; older libcore networkPrefixLength.
        setFieldDeepQuiet(ia, "maskLength", (short) prefix);
        setFieldDeepQuiet(ia, "networkPrefixLength", (short) prefix);
        if (broadcast != null) {
            setFieldDeepQuiet(ia, "broadcast", java.net.InetAddress.getByName(broadcast));
        }
        sweepNonNullFields(ia);
        return ia;
    }

    // An allocateInstance object has every field null/zero; platform
    // getters dereference array/list fields unchecked, so sweep them
    // to empty instances to keep synthetic objects safe to read.
    private static void sweepNonNullFields(Object obj) {
        try {
            for (Class<?> c = obj.getClass(); c != null; c = c.getSuperclass()) {
                for (Field f : c.getDeclaredFields()) {
                    try {
                        if (java.lang.reflect.Modifier.isStatic(f.getModifiers())) continue;
                        f.setAccessible(true);
                        if (f.get(obj) != null) continue;
                        Class<?> t = f.getType();
                        if (t.isArray()) {
                            f.set(obj, java.lang.reflect.Array.newInstance(t.getComponentType(), 0));
                        } else if (java.util.List.class.isAssignableFrom(t)) {
                            f.set(obj, new ArrayList<>());
                        } else if (t == String.class) {
                            f.set(obj, "");
                        }
                    } catch (Throwable ignored) {}
                }
            }
        } catch (Throwable ignored) {}
    }

    // The profile interface set shared by the enumeration rebuild and
    // the getByName/getByIndex answers, so all three entry points
    // describe the same interfaces with the same addresses/indexes.
    private Object findProfileInterface(Class<?> niCls, String name, int index)
            throws Throwable {
        List<Object> built = buildInterfacesFromConnectivity(niCls);
        if (built.isEmpty()) built = synthesizeInterfaces(niCls);
        for (Object ni : built) {
            if (name != null
                    && name.equals(niCls.getMethod("getName").invoke(ni))) {
                return ni;
            }
            if (index > 0
                    && (Integer) niCls.getMethod("getIndex").invoke(ni) == index) {
                return ni;
            }
        }
        return null;
    }

    private List<Object> buildInterfacesFromConnectivity(Class<?> niCls) {
        List<Object> out = new ArrayList<>();
        try {
            Object app = Class.forName("android.app.ActivityThread")
                    .getMethod("currentApplication").invoke(null);
            if (app == null) return out;
            Object cm = app.getClass().getMethod("getSystemService", String.class)
                    .invoke(app, "connectivity");
            if (cm == null) return out;
            out.add(makeInterface(niCls, "lo", 1, "127.0.0.1", 8, null));
            java.util.Set<String> seen = new java.util.HashSet<>();
            seen.add("lo");
            int index = 2;
            Object networks = cm.getClass().getMethod("getAllNetworks").invoke(cm);
            if (networks instanceof Network[] nets) {
                Method getLp = cm.getClass().getMethod("getLinkProperties", Network.class);
                for (Network net : nets) {
                    try {
                        Object lp = getLp.invoke(cm, net);
                        if (lp == null) continue;
                        String iface = (String) lp.getClass()
                                .getMethod("getInterfaceName").invoke(lp);
                        if (iface == null || !seen.add(iface)) continue;
                        if (cfgVpn && isVpnInterfaceName(iface)) continue;
                        // Keep the enumeration to the profile's Wi-Fi face
                        // (plus the real tun when the VPN switch is off);
                        // cellular rmnet entries would duplicate the
                        // profile address after LinkProperties sanitizing.
                        boolean wanted = iface.equals("wlan0") || iface.equals("eth0")
                                || (!cfgVpn && isVpnInterfaceName(iface));
                        if (!wanted) continue;
                        String ip = null;
                        int prefix = 24;
                        Object addrs = lp.getClass().getMethod("getLinkAddresses").invoke(lp);
                        if (addrs instanceof List<?> list) {
                            for (Object la : list) {
                                Object addr = la.getClass().getMethod("getAddress").invoke(la);
                                if (addr instanceof java.net.Inet4Address v4) {
                                    ip = v4.getHostAddress();
                                    prefix = (Integer) la.getClass()
                                            .getMethod("getPrefixLength").invoke(la);
                                    break;
                                }
                            }
                        }
                        if (ip == null) continue;
                        // Prefer the platform's real interface object
                        // (real index, all fields initialized) with
                        // addresses rewritten; synthesize only when
                        // the platform will not hand one back.
                        Object real = null;
                        try {
                            inProfileBuild.set(Boolean.TRUE);
                            real = niCls.getMethod("getByName", String.class)
                                    .invoke(null, iface);
                        } catch (Throwable ignored) {
                        } finally {
                            inProfileBuild.remove();
                        }
                        if (real != null) {
                            rewriteInterfaceAddresses(real, iface);
                            out.add(real);
                            index++;
                        } else {
                            out.add(makeInterface(niCls, iface, index++, ip, prefix,
                                    broadcastOf(ip, prefix)));
                        }
                    } catch (Throwable ignored) {}
                }
            }
        } catch (Throwable t) {
            mlog("MuseMask buildInterfacesFromConnectivity failed: " + t);
        }
        return out;
    }

    private static String broadcastOf(String ip, int prefix) {
        try {
            if (prefix < 0 || prefix > 30) return null;
            long v = 0;
            for (String part : ip.split("\\.")) v = (v << 8) | Long.parseLong(part);
            long hostMask = (1L << (32 - prefix)) - 1;
            long b = v | hostMask;
            return ((b >> 24) & 255) + "." + ((b >> 16) & 255) + "."
                    + ((b >> 8) & 255) + "." + (b & 255);
        } catch (Throwable t) {
            return null;
        }
    }

    private void hookVpn() throws Throwable {
        hookMethod(find(NetworkCapabilities.class, "hasTransport", int.class), chain -> {
            int transport = (Integer) chain.getArgs().get(0);
            if (transport == NetworkCapabilities.TRANSPORT_VPN) return false;
            return chain.proceed();
        });
        hookMethod(find(NetworkCapabilities.class, "hasCapability", int.class), chain -> {
            int cap = (Integer) chain.getArgs().get(0);
            if (cap == NetworkCapabilities.NET_CAPABILITY_NOT_VPN) return true;
            return chain.proceed();
        });
        hookMethod(find(NetworkInfo.class, "getType"), chain -> {
            Object r = chain.proceed();
            if (r instanceof Integer && (Integer) r == ConnectivityManager.TYPE_VPN) {
                return ConnectivityManager.TYPE_WIFI;
            }
            return r;
        });
        hookMethod(find(NetworkInfo.class, "getTypeName"), chain -> {
            Object r = chain.proceed();
            if ("VPN".equals(r)) return "WIFI";
            return r;
        });
        // getNetworkInterfaces/getByName/getByIndex live in
        // hookNetworkInterfacesGuard (always installed, cfgVpn-gated inside).

        safe("vpn.linkProperties", () -> {
            hookMethod(find(ConnectivityManager.class, "getLinkProperties", Network.class),
                    chain -> {
                        Object lp = chain.proceed();
                        sanitizeLinkProperties(lp);
                        return lp;
                    });
        });
        safe("vpn.allNetworks", () -> {
            hookMethod(find(ConnectivityManager.class, "getAllNetworks"), chain -> {
                Object result = chain.proceed();
                if (result instanceof Network[] networks) {
                    ConnectivityManager cm = (ConnectivityManager) chain.getThisObject();
                    List<Network> kept = new ArrayList<>();
                    for (Network n : networks) {
                        if (!isVpnNetwork(cm, n)) kept.add(n);
                    }
                    return kept.toArray(new Network[0]);
                }
                return result;
            });
        });
        safe("vpn.proxy", this::hookProxyHiding);
    }

    // ---------------- 代理痕迹隐藏（归 vpn 开关） ----------------

    // A TUN-mode proxy leaves no VPN transport flag, but the system
    // proxy configuration is still readable through several Java
    // surfaces. Hide all of them so the process looks proxy-free;
    // turning the vpn switch off restores full passthrough.
    private static final String[] PROXY_PROPERTY_KEYS = {
            "http.proxyHost", "http.proxyPort",
            "https.proxyHost", "https.proxyPort",
            "ftp.proxyHost", "ftp.proxyPort",
            "socksProxyHost", "socksProxyPort",
            "http.nonProxyHosts", "https.nonProxyHosts",
            "ftp.nonProxyHosts", "socksNonProxyHosts",
    };

    private static boolean isProxyPropertyKey(String key) {
        if (key == null) return false;
        for (String k : PROXY_PROPERTY_KEYS) {
            if (k.equals(key)) return true;
        }
        return false;
    }

    private static boolean isProxyEnvName(String name) {
        if (name == null) return false;
        String n = name.toLowerCase(java.util.Locale.ROOT);
        return n.equals("http_proxy") || n.equals("https_proxy")
                || n.equals("ftp_proxy") || n.equals("all_proxy")
                || n.equals("socks_proxy") || n.equals("no_proxy");
    }

    private void hookProxyHiding() throws Throwable {
        // Drop any proxy properties already present in this process;
        // the getProperty hooks below cover values set later (the
        // framework re-applies the network proxy as system
        // properties when the default network changes).
        for (String k : PROXY_PROPERTY_KEYS) {
            try { System.clearProperty(k); } catch (Throwable ignored) {}
        }
        safe("vpn.proxy.defaultProxy", () ->
                hookMethod(find(ConnectivityManager.class, "getDefaultProxy"),
                        chain -> null));
        safe("vpn.proxy.linkHttpProxy", () -> {
            Class<?> lpCls = Class.forName("android.net.LinkProperties");
            hookMethod(lpCls.getMethod("getHttpProxy"), chain -> null);
        });
        safe("vpn.proxy.systemProperties", () -> {
            hookMethod(find(System.class, "getProperty", String.class), chain -> {
                String key = (String) chain.getArgs().get(0);
                if ("java.net.useSystemProxies".equals(key)) return "false";
                if (isProxyPropertyKey(key)) return null;
                return chain.proceed();
            });
            hookMethod(find(System.class, "getProperty", String.class, String.class),
                    chain -> {
                        String key = (String) chain.getArgs().get(0);
                        if ("java.net.useSystemProxies".equals(key)) return "false";
                        // Unset semantics: hand back the caller's default.
                        if (isProxyPropertyKey(key)) return chain.getArgs().get(1);
                        return chain.proceed();
                    });
            hookMethod(find(System.class, "getProperties"), chain -> {
                Object result = chain.proceed();
                if (result instanceof java.util.Properties props) {
                    for (String k : PROXY_PROPERTY_KEYS) props.remove(k);
                }
                return result;
            });
        });
        safe("vpn.proxy.getenv", () -> {
            // Environment variables are the other classic proxy
            // trace (curl-style http_proxy/https_proxy/all_proxy).
            hookMethod(find(System.class, "getenv", String.class), chain -> {
                Object name = chain.getArgs().get(0);
                if (name instanceof String n && isProxyEnvName(n)) return null;
                return chain.proceed();
            });
            hookMethod(find(System.class, "getenv"), chain -> {
                Object result = chain.proceed();
                if (result instanceof java.util.Map<?, ?> map) {
                    java.util.Map<String, String> copy = new java.util.HashMap<>();
                    for (java.util.Map.Entry<?, ?> e : map.entrySet()) {
                        String k = String.valueOf(e.getKey());
                        if (!isProxyEnvName(k)) {
                            copy.put(k, String.valueOf(e.getValue()));
                        }
                    }
                    return java.util.Collections.unmodifiableMap(copy);
                }
                return result;
            });
        });
        safe("vpn.proxy.selector", this::hookProxySelector);
        safe("vpn.proxy.legacyAndroidNetProxy", () -> {
            Class<?> proxyCls = Class.forName("android.net.Proxy");
            for (Method m : proxyCls.getDeclaredMethods()) {
                String n = m.getName();
                if (n.equals("getDefaultHost") || n.equals("getHost")) {
                    hookMethod(m, chain -> null);
                } else if (n.equals("getDefaultPort") || n.equals("getPort")) {
                    hookMethod(m, chain -> -1);
                }
            }
        });
    }

    private final java.util.Set<Class<?>> proxySelectorHookedClasses =
            java.util.Collections.newSetFromMap(new java.util.concurrent.ConcurrentHashMap<>());

    // select() must answer "direct" for every URI. The concrete
    // selector class is platform-internal, so hook whatever
    // getDefault() returns, now and for any later replacement.
    private void hookProxySelector() throws Throwable {
        java.net.ProxySelector current = java.net.ProxySelector.getDefault();
        if (current != null) ensureProxySelectorHooks(current.getClass());
        hookMethod(find(java.net.ProxySelector.class, "getDefault"), chain -> {
            Object result = chain.proceed();
            if (result != null) ensureProxySelectorHooks(result.getClass());
            return result;
        });
    }

    private void ensureProxySelectorHooks(Class<?> cls) {
        if (cls == null || !proxySelectorHookedClasses.add(cls)) return;
        safe("vpn.proxy.selector." + cls.getSimpleName(), () -> {
            Method select = null;
            for (Class<?> c = cls; c != null && select == null; c = c.getSuperclass()) {
                try {
                    select = c.getDeclaredMethod("select", java.net.URI.class);
                } catch (NoSuchMethodException ignored) {}
            }
            if (select == null) {
                mlog("MuseMask proxy selector: no select(URI) on " + cls.getName());
                return;
            }
            // Mutable list: some callers add to the returned list,
            // and List.of would throw UnsupportedOperationException.
            hookMethod(select, chain -> {
                java.util.List<java.net.Proxy> direct = new java.util.ArrayList<>();
                direct.add(java.net.Proxy.NO_PROXY);
                return direct;
            });
            mlog("MuseMask proxy selector hooked: " + cls.getName());
        });
    }

    // ---------------- MediaDrm / Widevine L1 ----------------

    private static final java.util.UUID WIDEVINE_UUID =
            new java.util.UUID(0xEDEF8BA979D64ACEL, 0xA3C827DCD51D21EDL);

    // Scheme per MediaDrm instance, recorded by the constructor
    // hook. Only Widevine answers are rewritten; other schemes
    // (ClearKey etc.) keep their real properties.
    private final java.util.Map<Object, java.util.UUID> drmSchemes =
            java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());

    private final java.util.Set<Object> drmUnknownLogged =
            java.util.Collections.newSetFromMap(
                    new java.util.concurrent.ConcurrentHashMap<>());

    private boolean isWidevineInstance(Object drm) {
        java.util.UUID scheme = drmSchemes.get(drm);
        // Unknown scheme (instance created before the constructor
        // hook could record it) is treated as Widevine: the
        // properties below are Widevine-specific queries, and a
        // detection caller asking them expects Widevine answers.
        // Log once per instance so the case is visible if it ever
        // actually happens.
        if (scheme == null && drm != null && drmUnknownLogged.add(drm)) {
            mlog("MuseMask MediaDrm: unknown-scheme instance treated as Widevine");
        }
        return scheme == null || WIDEVINE_UUID.equals(scheme);
    }

    private void hookMediaDrm() throws Throwable {
        Class<?> drmCls = Class.forName("android.media.MediaDrm");
        safe("mediadrm.ctor", () -> {
            java.lang.reflect.Constructor<?> ctor =
                    drmCls.getDeclaredConstructor(java.util.UUID.class);
            hook(ctor).intercept(chain -> {
                Object result = chain.proceed();
                try {
                    Object self = chain.getThisObject();
                    Object scheme = chain.getArgs().get(0);
                    if (self != null && scheme instanceof java.util.UUID uuid) {
                        drmSchemes.put(self, uuid);
                    }
                } catch (Throwable ignored) {}
                return result;
            });
        });
        safe("mediadrm.supported", () -> {
            hookMethod(drmCls.getMethod("isCryptoSchemeSupported", java.util.UUID.class),
                    chain -> {
                        Object scheme = chain.getArgs().get(0);
                        if (WIDEVINE_UUID.equals(scheme)) return true;
                        return chain.proceed();
                    });
            try {
                hookMethod(drmCls.getMethod("isCryptoSchemeSupported",
                                java.util.UUID.class, String.class),
                        chain -> {
                            Object scheme = chain.getArgs().get(0);
                            Object mime = chain.getArgs().get(1);
                            // Answer true only for the media types a
                            // Widevine CDM plausibly serves; exotic
                            // mime probes get the real answer.
                            if (WIDEVINE_UUID.equals(scheme) && mime instanceof String m
                                    && (m.startsWith("video/") || m.startsWith("audio/"))) {
                                return true;
                            }
                            return chain.proceed();
                        });
            } catch (Throwable ignored) {}
        });
        safe("mediadrm.propertyString", () ->
                hookMethod(drmCls.getMethod("getPropertyString", String.class), chain -> {
                    if (!isWidevineInstance(chain.getThisObject())) {
                        return chain.proceed();
                    }
                    String name = (String) chain.getArgs().get(0);
                    switch (name) {
                        case "securityLevel":
                            return "L1";
                        case "hdcpLevel":
                        case "maxHdcpLevel":
                            return "HDCP_V2_2";
                        case "usageReportingSupport":
                            return "true";
                        case "vendor":
                            return "Google";
                        default:
                            return chain.proceed();
                    }
                }));
        safe("mediadrm.propertyByteArray", () ->
                hookMethod(drmCls.getMethod("getPropertyByteArray", String.class), chain -> {
                    if (!isWidevineInstance(chain.getThisObject())) {
                        return chain.proceed();
                    }
                    String name = (String) chain.getArgs().get(0);
                    if ("deviceUniqueId".equals(name)) {
                        return fakeDrmId("device");
                    }
                    if ("provisioningUniqueId".equals(name)) {
                        return fakeDrmId("provisioning");
                    }
                    return chain.proceed();
                }));
    }

    // Deterministic per-package Widevine id, same derivation style
    // as fakeAndroidId: stable across calls and restarts, distinct
    // per target package.
    private byte[] fakeDrmId(String kind) {
        try {
            java.security.MessageDigest md =
                    java.security.MessageDigest.getInstance("SHA-256");
            String seed = "musemask-widevine-" + kind + ":" + currentPackageName();
            return md.digest(seed.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        } catch (Throwable t) {
            mlog("MuseMask fakeDrmId failed: " + t);
            return new byte[32];
        }
    }

    private static List<Object> synthesizeInterfaces(Class<?> niCls) throws Throwable {
        List<Object> out = new ArrayList<>();
        out.add(makeInterface(niCls, "lo", 1, "127.0.0.1", 8, null));
        out.add(makeInterface(niCls, "wlan0", 3, "192.168.1.47", 24, "192.168.1.255"));
        return out;
    }

    private static Object makeInterface(Class<?> niCls, String name, int index,
                                        String ip, int prefix, String broadcast) throws Throwable {
        // libcore's NetworkInterface constructor signature varies; allocate
        // without a constructor and set the fields getName/getInetAddresses use.
        Class<?> unsafeCls = Class.forName("sun.misc.Unsafe");
        Field theUnsafe = unsafeCls.getDeclaredField("theUnsafe");
        theUnsafe.setAccessible(true);
        Object unsafe = theUnsafe.get(null);
        Object ni = unsafeCls.getMethod("allocateInstance", Class.class).invoke(unsafe, niCls);
        setFieldDeepQuiet(ni, "name", name);
        setFieldDeepQuiet(ni, "index", index);
        Class<?> iaCls = Class.forName("java.net.InterfaceAddress");
        Object ia = makeInterfaceAddress(iaCls, ip, prefix, broadcast);
        Object bindings = java.lang.reflect.Array.newInstance(iaCls, 1);
        java.lang.reflect.Array.set(bindings, 0, ia);
        setFieldDeepQuiet(ni, "bindings", bindings);
        setFieldDeepQuiet(ni, "addrs",
                new java.net.InetAddress[]{java.net.InetAddress.getByName(ip)});
        setFieldDeepQuiet(ni, "childs", new ArrayList<>());
        setFieldDeepQuiet(ni, "children", new ArrayList<>());
        sweepNonNullFields(ni);
        return ni;
    }

    private static boolean isVpnInterfaceName(String name) {
        if (name == null) return false;
        String n = name.toLowerCase(Locale.US);
        return n.startsWith("tun") || n.startsWith("wg") || n.startsWith("ppp")
                || n.startsWith("tap") || n.startsWith("utun") || n.contains("vpn");
    }

    private boolean isVpnNetwork(ConnectivityManager cm, Network network) {
        try {
            Object caps = ConnectivityManager.class
                    .getMethod("getNetworkCapabilities", Network.class).invoke(cm, network);
            if (caps == null) return false;
            Field f = caps.getClass().getDeclaredField("mTransportTypes");
            f.setAccessible(true);
            int[] types = (int[]) f.get(caps);
            if (types != null) {
                for (int t : types) {
                    if (t == NetworkCapabilities.TRANSPORT_VPN) return true;
                }
            }
        } catch (Throwable ignored) {}
        return false;
    }

    private Object makeRoute(String dest, int prefixLen, String gateway) {
        try {
            Class<?> routeCls = Class.forName("android.net.RouteInfo");
            Class<?> prefixCls = Class.forName("android.net.IpPrefix");
            Object prefix = prefixCls
                    .getConstructor(java.net.InetAddress.class, int.class)
                    .newInstance(java.net.InetAddress.getByName(dest), prefixLen);
            java.net.InetAddress gw = gateway == null ? null
                    : java.net.InetAddress.getByName(gateway);
            // RouteInfo(IpPrefix, InetAddress gateway, String iface, int type)
            for (java.lang.reflect.Constructor<?> c : routeCls.getDeclaredConstructors()) {
                Class<?>[] t = c.getParameterTypes();
                if (t.length == 4 && t[0] == prefixCls) {
                    c.setAccessible(true);
                    return c.newInstance(prefix, gw, "wlan0", 1); // RTN_UNICAST
                }
            }
            // RouteInfo(InetAddress dest, int prefixLength, InetAddress gateway, String iface)
            for (java.lang.reflect.Constructor<?> c : routeCls.getDeclaredConstructors()) {
                Class<?>[] t = c.getParameterTypes();
                if (t.length == 4 && t[0] == java.net.InetAddress.class) {
                    c.setAccessible(true);
                    return c.newInstance(java.net.InetAddress.getByName(dest),
                            prefixLen, gw, "wlan0");
                }
            }
        } catch (Throwable t) {
            mlog("MuseMask makeRoute failed: " + t);
        }
        return null;
    }

    private Object makeDefaultRoute() {
        return makeRoute("0.0.0.0", 0, "192.168.1.1");
    }

    private void sanitizeLinkProperties(Object lp) {
        if (lp == null) return;
        try {
            Field routesField = lp.getClass().getDeclaredField("mRoutes");
            routesField.setAccessible(true);
            // Rewrite the whole table to the profile LAN: keeping non-VPN
            // routes leaked the real LAN subnet and gateway next to
            // the fake 192.168.1.47 address.
            List<Object> profileRoutes = new ArrayList<>();
            Object connected = makeRoute("192.168.1.0", 24, null);
            if (connected != null) profileRoutes.add(connected);
            Object def = makeDefaultRoute();
            if (def != null) profileRoutes.add(def);
            if (!profileRoutes.isEmpty()) routesField.set(lp, profileRoutes);
        } catch (Throwable t) {
            mlog("MuseMask sanitize routes failed: " + t);
        }
        try {
            Field addrsField = lp.getClass().getDeclaredField("mLinkAddresses");
            addrsField.setAccessible(true);
            Class<?> linkAddrCls = Class.forName("android.net.LinkAddress");
            Object linkAddr = linkAddrCls
                    .getConstructor(java.net.InetAddress.class, int.class)
                    .newInstance(java.net.InetAddress.getByName("192.168.1.47"), 24);
            List<Object> addrs = new ArrayList<>();
            addrs.add(linkAddr);
            addrsField.set(lp, addrs);
        } catch (Throwable t) {
            mlog("MuseMask sanitize linkAddresses failed: " + t);
        }
        try {
            Field dhcpField = lp.getClass().getDeclaredField("mDhcpServerAddress");
            dhcpField.setAccessible(true);
            dhcpField.set(lp, java.net.InetAddress.getByName("192.168.1.1"));
        } catch (Throwable ignored) {}
        try {
            Field dnsField = lp.getClass().getDeclaredField("mDnses");
            dnsField.setAccessible(true);
            List<java.net.InetAddress> dns = new ArrayList<>();
            dns.add(java.net.InetAddress.getByName("8.8.8.8"));
            dns.add(java.net.InetAddress.getByName("1.1.1.1"));
            dnsField.set(lp, dns);
        } catch (Throwable t) {
            mlog("MuseMask sanitize dns failed: " + t);
        }
        try {
            Field ifaceField = lp.getClass().getDeclaredField("mIfaceName");
            ifaceField.setAccessible(true);
            String iface = (String) ifaceField.get(lp);
            if (isVpnInterfaceName(iface)) ifaceField.set(lp, "wlan0");
        } catch (Throwable ignored) {}
        try {
            Field proxyField = lp.getClass().getDeclaredField("mHttpProxy");
            proxyField.setAccessible(true);
            proxyField.set(lp, null);
        } catch (Throwable ignored) {}
    }

    // ---------------- 机型（设备预设） ----------------

    private void hookDevice() throws Throwable {
        ProfileCatalog.DevicePreset dev = device();
        int ok = 0;
        java.util.List<String[]> fields = dev.fields();
        for (String[] kv : fields) {
            if (setStaticField(Build.class, kv[0], kv[1])) {
                ok++;
            } else {
                mlog("MuseMask device field " + kv[0] + " failed");
            }
        }
        mlog("MuseMask device fields set: " + ok + "/" + fields.size()
                + " preset=" + dev.id);
        safe("device.radioVersion", () ->
                hookMethod(find(Build.class, "getRadioVersion"),
                        chain -> device().radioVersion));
        safe("device.sysprops", this::hookSystemProperties);
        safe("device.version", () -> {
            ProfileCatalog.DevicePreset d = device();
            setStaticField(Build.VERSION.class, "SECURITY_PATCH", d.securityPatch);
            setStaticField(Build.VERSION.class, "RELEASE", d.release);
            setStaticField(Build.VERSION.class, "INCREMENTAL", d.incremental);
            setStaticField(Build.VERSION.class, "CODENAME", d.codename);
            if (!setStaticLongField(Build.class, "TIME", d.buildTimeMs)) {
                mlog("MuseMask device TIME failed");
            }
        });
        safe("device.androidId", () -> {
            Class<?> secureCls = Class.forName("android.provider.Settings$Secure");
            for (Method m : secureCls.getDeclaredMethods()) {
                if (m.getName().equals("getString") && m.getParameterCount() == 2
                        && m.getParameterTypes()[1] == String.class) {
                    hookMethod(m, chain -> {
                        String key = (String) chain.getArgs().get(1);
                        if ("android_id".equals(key)) {
                            return fakeAndroidId(currentPackageName());
                        }
                        return chain.proceed();
                    });
                }
            }
        });
        safe("device.sensors", () -> {
            Class<?> sensorCls = Class.forName("android.hardware.Sensor");
            hookMethod(sensorCls.getMethod("getVendor"), chain -> {
                Object r = chain.proceed();
                if (r instanceof String s && s.toLowerCase(Locale.US).contains("xiaomi")) {
                    return device().sensorVendor;
                }
                return r;
            });
            hookMethod(sensorCls.getMethod("getName"), chain -> {
                Object r = chain.proceed();
                if (r instanceof String s) {
                    String vendor = device().sensorVendor;
                    return s.replace("Xiaomi", vendor)
                            .replace("xiaomi", vendor.toLowerCase(Locale.US));
                }
                return r;
            });
        });
        safe("device.webviewUa", () -> {
            Class<?> webSettingsCls = Class.forName("android.webkit.WebSettings");
            hookMethod(webSettingsCls.getMethod("getDefaultUserAgent",
                    android.content.Context.class), chain -> {
                Object r = chain.proceed();
                if (r instanceof String ua) return rewriteUa(ua);
                return defaultUa();
            });
            // getUserAgentString is abstract on WebSettings; hook the concrete
            // implementation class returned by WebView.getSettings() instead.
            Class<?> webViewCls = Class.forName("android.webkit.WebView");
            hookMethod(webViewCls.getMethod("getSettings"), chain -> {
                Object settings = chain.proceed();
                if (settings != null) hookSettingsClass(settings.getClass());
                return settings;
            });
        });
    }

    private final java.util.Set<Class<?>> hookedSettingsClasses =
            java.util.Collections.newSetFromMap(new java.util.concurrent.ConcurrentHashMap<>());

    private void hookSettingsClass(Class<?> cls) {
        if (!hookedSettingsClasses.add(cls)) return;
        try {
            Method m = cls.getMethod("getUserAgentString");
            if (java.lang.reflect.Modifier.isAbstract(m.getModifiers())) return;
            hookMethod(m, chain -> {
                Object r = chain.proceed();
                if (r instanceof String ua) return rewriteUa(ua);
                return r;
            });
            mlog("MuseMask hook ok: device.webviewUa.settings " + cls.getName());
        } catch (Throwable t) {
            mlog("MuseMask hook failed: device.webviewUa.settings " + cls.getName() + ": " + t);
        }
    }

    private static String defaultUa() {
        return device().userAgent("131.0.6778.39");
    }

    private static String rewriteUa(String ua) {
        // keep the real Chrome version, swap the device segment
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("Chrome/([0-9.]+)").matcher(ua);
        String chrome = m.find() ? m.group(1) : "131.0.6778.39";
        return device().userAgent(chrome);
    }

    private static String fakeAndroidId(String pkg) {
        long h = pkg.hashCode() & 0xffffffffL;
        long v = (h * 0x9E3779B97F4A7C15L) ^ 0x4d7573654d61736bL;
        return String.format(Locale.US, "%016x", v);
    }

    private String currentPackageName() {
        try {
            Object app = Class.forName("android.app.ActivityThread")
                    .getMethod("currentApplication").invoke(null);
            if (app instanceof android.content.Context ctx) return ctx.getPackageName();
        } catch (Throwable ignored) {}
        return "com.facebook.aura";
    }

    // Writes a static field. Plain reflection set() on
    // Build's static final fields is rejected in targetSdk 37
    // processes (observed 2026-12-14: 0/15 fields set in a
    // targetSdk 37 target, 15/15 in a targetSdk 36 one), and
    // clearing Field.accessFlags does not help because ART
    // checks the ArtField flags, not the reflection copy.
    // Unsafe.putObject with the declaring Class as base and
    // the field's own offset writes the static storage
    // directly; plain reflection stays as the fallback.
    private static Object unsafeInstance() throws Throwable {
        Class<?> unsafeCls = Class.forName("sun.misc.Unsafe");
        Field theUnsafe = unsafeCls.getDeclaredField("theUnsafe");
        theUnsafe.setAccessible(true);
        return theUnsafe.get(null);
    }

    private static int fieldOffset(Field f) throws Throwable {
        Field offsetF = Field.class.getDeclaredField("offset");
        offsetF.setAccessible(true);
        return offsetF.getInt(f);
    }

    private static boolean setStaticField(Class<?> cls, String name, Object value) {
        Field f;
        try {
            f = cls.getDeclaredField(name);
        } catch (Throwable ignored) {
            return false;
        }
        try {
            Object unsafe = unsafeInstance();
            unsafe.getClass().getMethod("putObject", Object.class,
                    long.class, Object.class)
                    .invoke(unsafe, cls, (long) fieldOffset(f), value);
            return true;
        } catch (Throwable t) {
            Throwable cause = t instanceof java.lang.reflect.InvocationTargetException ite
                    ? ite.getCause() : t;
            android.util.Log.i("MuseMask", "MuseMask setStaticField unsafe "
                    + name + " failed: " + cause);
        }
        try {
            f.setAccessible(true);
            f.set(null, value);
            return true;
        } catch (Throwable t) {
            android.util.Log.i("MuseMask", "MuseMask setStaticField reflect "
                    + name + " failed: " + t);
            return false;
        }
    }

    private static boolean setStaticLongField(Class<?> cls, String name, long value) {
        Field f;
        try {
            f = cls.getDeclaredField(name);
        } catch (Throwable ignored) {
            return false;
        }
        try {
            Object unsafe = unsafeInstance();
            unsafe.getClass().getMethod("putLong", Object.class,
                    long.class, long.class)
                    .invoke(unsafe, cls, (long) fieldOffset(f), value);
            return true;
        } catch (Throwable ignored) {
            // fall through to reflection
        }
        try {
            f.setAccessible(true);
            f.setLong(null, value);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private void hookSystemProperties() throws Throwable {
        Class<?> sp = Class.forName("android.os.SystemProperties");
        ProfileCatalog.DevicePreset d = device();
        java.util.Map<String, String> map = new java.util.HashMap<>();
        map.put("ro.product.model", d.model);
        map.put("ro.product.brand", d.brand);
        map.put("ro.product.manufacturer", d.manufacturer);
        map.put("ro.product.device", d.device);
        map.put("ro.product.name", d.product);
        map.put("ro.product.board", d.board);
        map.put("ro.hardware", d.hardware);
        map.put("ro.build.fingerprint", d.fingerprint);
        map.put("ro.build.display.id", d.display);
        map.put("ro.build.id", d.buildId);
        map.put("ro.build.type", d.type);
        map.put("ro.build.tags", d.tags);
        if (d.bootloader != null) map.put("ro.bootloader", d.bootloader);
        map.put("ro.build.version.security_patch", d.securityPatch);
        map.put("ro.build.version.release", d.release);
        map.put("ro.build.version.incremental", d.incremental);
        map.put("ro.build.date.utc", String.valueOf(d.buildTimeMs / 1000));
        map.put("gsm.version.baseband", d.radioVersion);
        installSyspropMap(sp, map);
    }

    // Locale/timezone properties are installed with the tz hook group, not the
    // device group, so the tz switch fully controls them on its own.
    private void hookTzSystemProperties() throws Throwable {
        Class<?> sp = Class.forName("android.os.SystemProperties");
        java.util.Map<String, String> map = new java.util.HashMap<>();
        map.put("persist.sys.timezone", profile.tzId);
        map.put("ro.product.locale", profile.languageTag);
        map.put("persist.sys.locale", profile.languageTag);
        map.put("ro.product.locale.language", profile.locale().getLanguage());
        map.put("ro.product.locale.country",
                profile.locale().getCountry().toUpperCase(Locale.US));
        installSyspropMap(sp, map);
    }

    private void installSyspropMap(Class<?> sp, java.util.Map<String, String> map)
            throws Throwable {
        for (Method m : sp.getDeclaredMethods()) {
            if (m.getName().equals("get") && m.getParameterCount() >= 1
                    && m.getParameterTypes()[0] == String.class
                    && m.getReturnType() == String.class) {
                hookMethod(m, chain -> {
                    String key = (String) chain.getArgs().get(0);
                    String v = map.get(key);
                    return v != null ? v : chain.proceed();
                });
            }
        }
    }

    // ---------------- Wi-Fi ----------------


    private void hookWifi() throws Throwable {
        safe("wifi.info", () -> {
            hookMethod(find(WifiInfo.class, "getSSID"), chain -> "\"" + profile.wifiSsid + "\"");
            hookMethod(find(WifiInfo.class, "getBSSID"), chain -> profile.wifiBssid);
            hookMethod(find(WifiInfo.class, "getRssi"), chain -> jitter(-52, 3));
            hookMethod(find(WifiInfo.class, "getLinkSpeed"), chain -> 866);
            hookMethod(find(WifiInfo.class, "getFrequency"), chain -> 5180);
            hookMethod(find(WifiInfo.class, "getNetworkId"), chain -> 1);
            hookMethod(find(WifiInfo.class, "getMacAddress"), chain -> "02:00:00:00:00:00");
            hookMethod(find(WifiInfo.class, "getIpAddress"), chain -> 0x2F01A8C0); // 192.168.1.47 LE
            safe("wifi.info.extra", () -> {
                hookMethod(find(WifiInfo.class, "getTxLinkSpeedMbps"), chain -> 866);
                hookMethod(find(WifiInfo.class, "getRxLinkSpeedMbps"), chain -> 866);
                hookMethod(find(WifiInfo.class, "getMaxSupportedTxLinkSpeedMbps"), chain -> 866);
                hookMethod(find(WifiInfo.class, "getMaxSupportedRxLinkSpeedMbps"), chain -> 866);
                // 866 Mbps on 5180 MHz is 802.11ac 80 MHz 2x2
                hookMethod(find(WifiInfo.class, "getWifiStandard"),
                        chain -> android.net.wifi.ScanResult.WIFI_STANDARD_11AC);
            });
        });
        safe("wifi.scan", () -> {
            hookMethod(find(WifiManager.class, "getScanResults"), chain -> fakeScanResults());
            hookMethod(find(WifiManager.class, "isWifiEnabled"), chain -> true);
        });
        safe("wifi.dhcp", () -> {
            hookMethod(find(WifiManager.class, "getDhcpInfo"), chain -> {
                android.net.DhcpInfo d = new android.net.DhcpInfo();
                d.ipAddress = 0x2F01A8C0;      // 192.168.1.47 (LE)
                d.gateway = 0x0101A8C0;        // 192.168.1.1
                d.netmask = 0x00FFFFFF;        // 255.255.255.0
                d.dns1 = 0x0101A8C0;           // 192.168.1.1
                d.dns2 = 0x08080808;           // 8.8.8.8
                d.serverAddress = 0x0101A8C0;  // 192.168.1.1
                d.leaseDuration = 86400;
                return d;
            });
        });
    }

    private static int jitter(int base, int range) {
        return base + (int) Math.round((Math.random() * 2 - 1) * range);
    }

    private List<ScanResult> fakeScanResults() {
        List<ScanResult> out = new ArrayList<>();
        out.add(makeScan(profile.wifiSsid, profile.wifiBssid, jitter(-52, 3), 5180));
        String[] bssids = {"5c:35:3b:aa:10:22", "a4:2b:b0:77:9c:01", "8c:3b:ad:55:20:9e"};
        int[] levels = {-71, -78, -84};
        int[] freqs = {2437, 5240, 2412};
        for (int i = 0; i < profile.scanSsids.length && i < 3; i++) {
            out.add(makeScan(profile.scanSsids[i], bssids[i],
                    jitter(levels[i], 3), freqs[i]));
        }
        return out;
    }

    private ScanResult makeScan(String ssid, String bssid, int level, int freq) {
        ScanResult r = new ScanResult();
        r.SSID = ssid;
        r.BSSID = bssid;
        r.level = level;
        r.frequency = freq;
        r.capabilities = "[WPA2-PSK-CCMP][RSN-PSK-CCMP][ESS]";
        r.timestamp = SystemClock.elapsedRealtimeNanos() / 1000;
        // 5 GHz entries are 80 MHz wide (center = bonded channel center);
        // 2.4 GHz entries are 20 MHz.
        try {
            if (freq >= 5000) {
                r.channelWidth = ScanResult.CHANNEL_WIDTH_80MHZ;
                r.centerFreq0 = 5210;
            } else {
                r.channelWidth = ScanResult.CHANNEL_WIDTH_20MHZ;
                r.centerFreq0 = freq;
            }
            r.centerFreq1 = 0;
            setFieldDeepQuiet(r, "wifiStandard", ScanResult.WIFI_STANDARD_11AC);
            setFieldDeepQuiet(r, "mWifiStandard", ScanResult.WIFI_STANDARD_11AC);
        } catch (Throwable ignored) {}
        return r;
    }

    // ---------------- 基站 ----------------

    private void hookCell() throws Throwable {
        hookMethod(find(TelephonyManager.class, "getAllCellInfo"), chain -> fakeCellInfo());
        safe("cell.location", () -> {
            hookMethod(find(TelephonyManager.class, "getCellLocation"), chain -> {
                GsmCellLocation loc = new GsmCellLocation();
                loc.setLacAndCid(profile.carrier.tac, 9876);
                return loc;
            });
        });
        safe("cell.requestUpdate", () -> {
            for (Method m : TelephonyManager.class.getDeclaredMethods()) {
                if (m.getName().equals("requestCellInfoUpdate")) {
                    hookMethod(m, chain -> {
                        // args: (Executor, CellInfoCallback)
                        Object executor = chain.getArgs().get(0);
                        Object callback = chain.getArgs().get(1);
                        try {
                            Method onInfo = callback.getClass().getMethod("onCellInfo", List.class);
                            Runnable r = () -> {
                                try {
                                    onInfo.invoke(callback, fakeCellInfo());
                                } catch (Throwable t) {
                                    mlog("MuseMask cell callback failed: " + t);
                                }
                            };
                            if (executor instanceof java.util.concurrent.Executor) {
                                ((java.util.concurrent.Executor) executor).execute(r);
                            } else {
                                r.run();
                            }
                        } catch (Throwable t) {
                            mlog("MuseMask cell requestUpdate failed: " + t);
                            return chain.proceed();
                        }
                        return null;
                    });
                }
            }
        });
        safe("cell.serviceState", () -> {
            hookMethod(find(TelephonyManager.class, "getServiceState"),
                    chain -> fakeServiceState());
        });
        safe("cell.signalStrength", () -> {
            hookMethod(find(TelephonyManager.class, "getSignalStrength"),
                    chain -> fakeSignalStrength());
        });
        safe("cell.phoneStateListener", () -> {
            for (Method m : TelephonyManager.class.getDeclaredMethods()) {
                if (m.getName().equals("listen") && m.getParameterCount() >= 1
                        && m.getParameterTypes()[0].getName()
                                .equals("android.telephony.PhoneStateListener")) {
                    hookMethod(m, chain -> {
                        List<Object> args = new ArrayList<>(chain.getArgs());
                        Object orig = args.get(0);
                        if (orig != null) args.set(0, wrapPhoneStateListener(orig));
                        return chain.proceed(args.toArray());
                    });
                }
            }
        });
        safe("cell.telephonyCallback", () -> {
            for (Method m : TelephonyManager.class.getDeclaredMethods()) {
                if (m.getName().equals("registerTelephonyCallback")) {
                    hookMethod(m, chain -> {
                        for (Object arg : chain.getArgs()) {
                            if (arg != null && arg.getClass().getName()
                                    .startsWith("android.telephony.TelephonyCallback")
                                    || (arg != null && isTelephonyCallback(arg))) {
                                hookCallbackClass(arg.getClass());
                            }
                        }
                        return chain.proceed();
                    });
                }
            }
        });
    }

    private boolean isTelephonyCallback(Object obj) {
        Class<?> c = obj.getClass();
        while (c != null) {
            if (c.getName().equals("android.telephony.TelephonyCallback")) return true;
            c = c.getSuperclass();
        }
        return false;
    }

    private final java.util.Set<Class<?>> hookedCallbackClasses =
            java.util.Collections.newSetFromMap(new java.util.concurrent.ConcurrentHashMap<>());

    private void hookCallbackClass(Class<?> cls) {
        if (!hookedCallbackClasses.add(cls)) return;
        try {
            Method onCell = cls.getMethod("onCellInfoChanged", List.class);
            hookMethod(onCell, chain -> {
                List<Object> args = new ArrayList<>(chain.getArgs());
                args.set(0, fakeCellInfo());
                return chain.proceed(args.toArray());
            });
            mlog("MuseMask hook ok: cell.callback.onCellInfoChanged " + cls.getName());
        } catch (Throwable ignored) {}
        try {
            Class<?> ssCls = Class.forName("android.telephony.SignalStrength");
            Method onSignal = cls.getMethod("onSignalStrengthsChanged", ssCls);
            hookMethod(onSignal, chain -> {
                List<Object> args = new ArrayList<>(chain.getArgs());
                Object fake = fakeSignalStrength();
                if (fake != null) args.set(0, fake);
                return chain.proceed(args.toArray());
            });
            mlog("MuseMask hook ok: cell.callback.onSignalStrengthsChanged " + cls.getName());
        } catch (Throwable ignored) {}
        try {
            Class<?> stateCls = Class.forName("android.telephony.ServiceState");
            Method onState = cls.getMethod("onServiceStateChanged", stateCls);
            hookMethod(onState, chain -> {
                List<Object> args = new ArrayList<>(chain.getArgs());
                Object fake = fakeServiceState();
                if (fake != null) args.set(0, fake);
                return chain.proceed(args.toArray());
            });
            mlog("MuseMask hook ok: cell.callback.onServiceStateChanged " + cls.getName());
        } catch (Throwable ignored) {}
        try {
            Class<?> displayCls = Class.forName("android.telephony.TelephonyDisplayInfo");
            Method onDisplay = cls.getMethod("onDisplayInfoChanged", displayCls);
            hookMethod(onDisplay, chain -> {
                List<Object> args = new ArrayList<>(chain.getArgs());
                Object fake = fakeDisplayInfo();
                if (fake != null) args.set(0, fake);
                return chain.proceed(args.toArray());
            });
            mlog("MuseMask hook ok: cell.callback.onDisplayInfoChanged " + cls.getName());
        } catch (Throwable ignored) {}
    }

    private Object fakeDisplayInfo() {
        try {
            Class<?> displayCls = Class.forName("android.telephony.TelephonyDisplayInfo");
            // (networkType=NR, overrideNetworkType=NR_NSA)
            return displayCls.getConstructor(int.class, int.class)
                    .newInstance(TelephonyManager.NETWORK_TYPE_NR, 3);
        } catch (Throwable t) {
            mlog("MuseMask fakeDisplayInfo failed: " + t);
            return null;
        }
    }

    private Object wrapPhoneStateListener(Object orig) {
        try {
            Class<?> pslCls = Class.forName("android.telephony.PhoneStateListener");
            Class<?> ssCls = Class.forName("android.telephony.SignalStrength");
            Class<?> stateCls = Class.forName("android.telephony.ServiceState");
            // hook the concrete listener class methods (app subclass overrides)
            hookCallbackClass(orig.getClass());
            return orig;
        } catch (Throwable t) {
            mlog("MuseMask wrapPhoneStateListener failed: " + t);
            return orig;
        }
    }

    private Object fakeServiceState() {
        try {
            Class<?> ssCls = Class.forName("android.telephony.ServiceState");
            Object state = ssCls.getDeclaredConstructor().newInstance();
            try {
                ssCls.getMethod("setState", int.class).invoke(state, 0); // STATE_IN_SERVICE
            } catch (Throwable ignored) {}
            try {
                ssCls.getMethod("setOperatorName", String.class, String.class, String.class)
                        .invoke(state, profile.carrier.name, profile.carrier.name, profile.carrier.mccMnc());
            } catch (Throwable ignored) {}
            try {
                ssCls.getMethod("setRoaming", boolean.class).invoke(state, false);
            } catch (Throwable ignored) {}
            return state;
        } catch (Throwable t) {
            mlog("MuseMask fakeServiceState failed: " + t);
            return null;
        }
    }

    private Object fakeSignalStrength() {
        try {
            Class<?> ssCls = Class.forName("android.telephony.SignalStrength");
            // Preferred: constructor taking CellSignalStrength* objects or a List of them;
            // fill each with a constructed instance so framework getLevel() never NPEs.
            for (java.lang.reflect.Constructor<?> c : ssCls.getDeclaredConstructors()) {
                Class<?>[] types = c.getParameterTypes();
                if (types.length == 0) continue;
                boolean ok = true;
                for (Class<?> t : types) {
                    if (!t.getName().startsWith("android.telephony.CellSignalStrength")
                            && t != List.class && t != int.class) {
                        ok = false;
                        break;
                    }
                }
                if (!ok) continue;
                Object[] args = new Object[types.length];
                int[] intValues = {20, 0, -75, -90, -75, -90, 8, 44, -85, -10, 12, 12};
                int ii = 0;
                for (int i = 0; i < types.length; i++) {
                    if (types[i] == List.class) {
                        List<Object> list = new ArrayList<>();
                        list.add(constructSignal("android.telephony.CellSignalStrengthLte",
                                signalValuesFor(CellSignalStrengthLte.class)));
                        list.add(constructSignal("android.telephony.CellSignalStrengthNr",
                                signalValuesFor(CellSignalStrengthNr.class)));
                        list.add(constructSignal("android.telephony.CellSignalStrengthGsm",
                                new int[]{20, 0}));
                        args[i] = list;
                    } else if (types[i] == int.class) {
                        args[i] = intValues[Math.min(ii++, intValues.length - 1)];
                    } else {
                        args[i] = constructSignal(types[i].getName(), signalValuesFor(types[i]));
                    }
                }
                c.setAccessible(true);
                return c.newInstance(args);
            }
            // Fallback: widest int constructor
            java.lang.reflect.Constructor<?> best = null;
            for (java.lang.reflect.Constructor<?> c : ssCls.getDeclaredConstructors()) {
                if (best == null || c.getParameterCount() > best.getParameterCount()) best = c;
            }
            if (best == null) return null;
            int[] values = {20, 0, -75, -90, -75, -90, 8, 44, -85, -10, 12, 12,
                    -82, -11, 14, -84, -12, 13, 3};
            Class<?>[] types = best.getParameterTypes();
            Object[] args = new Object[types.length];
            for (int i = 0; i < types.length; i++) {
                args[i] = types[i] == int.class ? values[Math.min(i, values.length - 1)] : null;
            }
            best.setAccessible(true);
            return best.newInstance(args);
        } catch (Throwable t) {
            Throwable cause = t instanceof java.lang.reflect.InvocationTargetException ite
                    ? ite.getCause() : t;
            mlog("MuseMask fakeSignalStrength failed: " + cause);
            return null;
        }
    }

    private static int[] signalValuesFor(Class<?> cls) {
        String n = cls.getSimpleName();
        switch (n) {
            case "CellSignalStrengthGsm": return new int[]{20, 0};
            case "CellSignalStrengthCdma": return new int[]{-75, -90, -75, -90, 8};
            case "CellSignalStrengthWcdma": return new int[]{-75, 0, -85, -10};
            case "CellSignalStrengthTdscdma": return new int[]{-75, 0, -85};
            case "CellSignalStrengthLte": return new int[]{-65, jitter(-85, 3), -10, 12, 12, 2};
            case "CellSignalStrengthNr": return new int[]{jitter(-82, 3), -11, 14, -84, -12, 13};
            default: return new int[]{0, 0, 0, 0, 0, 0};
        }
    }

    private List<CellInfo> fakeCellInfo() {
        List<CellInfo> out = new ArrayList<>();
        ProfileCatalog.Carrier c = profile.carrier;
        int[] rsrps = {-85, -95, -102};
        for (int i = 0; i < 3; i++) {
            addLteCell(out, c.lteCi[i], c.ltePci[i], c.lteEarfcn[i],
                    rsrps[i], i == 0, c.lteBands[i]);
        }
        try {
            Object idNr = makeNrIdentity(c.nrNci, c.nrPci, c.tac, c.nrArfcn,
                    new int[]{c.nrBand});
            Object ssNr = constructSignal("android.telephony.CellSignalStrengthNr",
                    new int[]{-82, -11, 14, -84, -12, 13});
            setFieldDeepQuiet(ssNr, "mCsiCqiTableIndex", 1);
            Object nr = makeCellInfo("android.telephony.CellInfoNr", idNr, ssNr, false);
            out.add((CellInfo) nr);
        } catch (Throwable t) {
            Throwable cause = t instanceof java.lang.reflect.InvocationTargetException ite
                    ? ite.getCause() : t;
            mlog("MuseMask fake NR cell failed: " + cause);
        }
        return out;
    }

    private void addLteCell(List<CellInfo> out, int ci, int pci, int earfcn, int rsrp,
                            boolean registered, int band) {
        try {
            Object idLte = makeLteIdentity(ci, pci, profile.carrier.tac, earfcn,
                    new int[]{band}, 20000);
            Object ssLte = constructSignal("android.telephony.CellSignalStrengthLte",
                    new int[]{-65, jitter(rsrp, 3), -10, 12, 12, 2});
            setFieldDeepQuiet(ssLte, "mCqiTableIndex", 1);
            Object lte = makeCellInfo("android.telephony.CellInfoLte", idLte, ssLte, registered);
            out.add((CellInfo) lte);
        } catch (Throwable t) {
            Throwable cause = t instanceof java.lang.reflect.InvocationTargetException ite
                    ? ite.getCause() : t;
            mlog("MuseMask fake LTE cell failed: " + cause);
        }
    }

    // Build CellIdentity objects through their real constructors:
    // on Android 17 the identity fields (mCi/mPci/mTac/...) silently
    // refuse reflective writes after no-arg construction, leaving
    // UNAVAILABLE (2147483647) in place. Constructor parameter order
    // is stable across API levels; fill args by type.
    private Object makeLteIdentity(int ci, int pci, int tac, int earfcn,
                                   int[] bands, int bandwidth) throws Throwable {
        return constructIdentity("android.telephony.CellIdentityLte",
                new int[]{ci, pci, tac, earfcn, bandwidth}, 0L, bands);
    }

    private Object makeNrIdentity(long nci, int pci, int tac, int nrarfcn,
                                  int[] bands) throws Throwable {
        return constructIdentity("android.telephony.CellIdentityNr",
                new int[]{pci, tac, nrarfcn}, nci, bands);
    }

    private Object constructIdentity(String className, int[] ints, long longVal,
                                     int[] bands) throws Throwable {
        Class<?> cls = Class.forName(className);
        java.lang.reflect.Constructor<?>[] ctors = cls.getDeclaredConstructors();
        java.util.Arrays.sort(ctors, (a, b) ->
                Integer.compare(b.getParameterCount(), a.getParameterCount()));
        String[] strings = {profile.carrier.mcc, profile.carrier.mnc, profile.carrier.name, profile.carrier.name};
        Throwable last = null;
        for (java.lang.reflect.Constructor<?> ctor : ctors) {
            Class<?>[] types = ctor.getParameterTypes();
            if (types.length == 0) continue;
            Object[] args = new Object[types.length];
            int ii = 0, si = 0;
            boolean ok = true;
            for (int i = 0; i < types.length; i++) {
                Class<?> t = types[i];
                if (t == int.class) {
                    if (ii >= ints.length) { ok = false; break; }
                    args[i] = ints[ii++];
                } else if (t == long.class) {
                    args[i] = longVal;
                } else if (t == int[].class) {
                    args[i] = bands;
                } else if (t == String.class) {
                    args[i] = si < strings.length ? strings[si++] : profile.carrier.name;
                } else if (java.util.Collection.class.isAssignableFrom(t)) {
                    args[i] = newPlmnSet();
                } else {
                    args[i] = null;
                }
            }
            if (!ok) continue;
            try {
                ctor.setAccessible(true);
                return ctor.newInstance(args);
            } catch (Throwable t) {
                last = t;
            }
        }
        throw last != null ? last : new NoSuchMethodException(className);
    }

    private static Object newPlmnSet() {
        try {
            return Class.forName("android.util.ArraySet")
                    .getDeclaredConstructor().newInstance();
        } catch (Throwable t) {
            return new java.util.HashSet<>();
        }
    }

    // Build a CellIdentity via its no-arg constructor + reflective field writes.
    // Constructor signatures vary across API levels; field names are stable.
    private Object makeCellIdentity(String className, Object[][] extraFields) throws Throwable {
        Class<?> cls = Class.forName(className);
        java.lang.reflect.Constructor<?> ctor = cls.getDeclaredConstructor();
        ctor.setAccessible(true);
        Object id = ctor.newInstance();
        setFieldDeepQuiet(id, "mMccStr", profile.carrier.mcc);
        setFieldDeepQuiet(id, "mMncStr", profile.carrier.mnc);
        setFieldDeepQuiet(id, "mMcc", Integer.parseInt(profile.carrier.mcc));
        setFieldDeepQuiet(id, "mMnc", Integer.parseInt(profile.carrier.mnc));
        setFieldDeepQuiet(id, "mAlphaLong", profile.carrier.name);
        setFieldDeepQuiet(id, "mAlphaShort", profile.carrier.name);
        setFieldDeepQuiet(id, "mAdditionalPlmns", new java.util.HashSet<>());
        for (Object[] kv : extraFields) {
            setFieldDeepQuiet(id, (String) kv[0], kv[1]);
        }
        return id;
    }

    private static void setFieldDeepQuiet(Object obj, String name, Object value) {
        try {
            setFieldDeep(obj, name, value);
        } catch (Throwable ignored) {}
    }

    private Object makeCellInfo(String className, Object identity, Object signal,
                                boolean registered) throws Throwable {
        Object info = newInstance(className, new Class<?>[]{});
        setFieldAny(info, new String[]{"mCellIdentity", "mCellIdentityLte",
                "mCellIdentityNr", "mIdentity"}, identity);
        setFieldAny(info, new String[]{"mCellSignalStrength", "mCellSignalStrengthLte",
                "mCellSignalStrengthNr", "mSignalStrength"}, signal);
        setFieldAny(info, new String[]{"mRegistered"}, registered);
        setFieldDeepQuiet(info, "mTimeStamp", SystemClock.elapsedRealtimeNanos());
        return info;
    }

    private static void setFieldAny(Object obj, String[] names, Object value) throws Throwable {
        for (String name : names) {
            try {
                setFieldDeep(obj, name, value);
                return;
            } catch (NoSuchFieldException ignored) {}
        }
        throw new NoSuchFieldException(names[0]);
    }

    private static void setFieldDeep(Object obj, String name, Object value) throws Throwable {
        Class<?> c = obj.getClass();
        while (c != null) {
            try {
                Field f = c.getDeclaredField(name);
                f.setAccessible(true);
                f.set(obj, value);
                return;
            } catch (NoSuchFieldException e) {
                c = c.getSuperclass();
            }
        }
        throw new NoSuchFieldException(name);
    }

    private static Object constructSignal(String className, int[] values) throws Throwable {
        Class<?> cls = Class.forName(className);
        java.lang.reflect.Constructor<?> best = null;
        for (java.lang.reflect.Constructor<?> c : cls.getDeclaredConstructors()) {
            boolean simple = true;
            for (Class<?> t : c.getParameterTypes()) {
                if (t != int.class) { simple = false; break; }
            }
            if (!simple) continue;
            if (best == null || c.getParameterCount() > best.getParameterCount()) best = c;
        }
        if (best == null) throw new NoSuchMethodException(className);
        Class<?>[] types = best.getParameterTypes();
        Object[] args = new Object[types.length];
        for (int i = 0; i < types.length; i++) {
            args[i] = types[i] == int.class ? values[Math.min(i, values.length - 1)] : null;
        }
        best.setAccessible(true);
        return best.newInstance(args);
    }

    private static Object newInstance(String className, Class<?>[] types, Object... args) throws Throwable {
        Class<?> cls = Class.forName(className);
        java.lang.reflect.Constructor<?> ctor = cls.getDeclaredConstructor(types);
        ctor.setAccessible(true);
        return ctor.newInstance(args);
    }

}
