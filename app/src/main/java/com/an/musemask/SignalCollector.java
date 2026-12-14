package com.an.musemask;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.media.MediaDrm;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.wifi.ScanResult;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.telephony.CellIdentityLte;
import android.telephony.CellIdentityNr;
import android.telephony.CellInfo;
import android.telephony.CellInfoLte;
import android.telephony.CellInfoNr;
import android.telephony.SubscriptionInfo;
import android.telephony.SubscriptionManager;
import android.telephony.TelephonyManager;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.lang.reflect.Method;
import java.net.NetworkInterface;
import java.time.ZoneId;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Collects one structured signal report from the calling
 * process: the same readings a scoped target app would see
 * (location, timezone, locale, SIM, cells, Build, Wi-Fi, VPN
 * traces, Widevine). Used in two places:
 *
 * - the settings process, when the framework has injected the
 *   hooks into the module's own process (self-scope), so the
 *   self-check page reads live spoofed values;
 * - target processes, which report a throttled full-signal
 *   snapshot back to the module app as a fallback for when
 *   self-scope injection is off.
 *
 * Pure LocationManager (no GMS dependency): module code also
 * runs inside arbitrary target processes.
 */
final class SignalCollector {

    private static final String TAG = "MUSKSIG";

    private SignalCollector() {}

    /** Per-install probe property name, set by the module. */
    private static volatile String probeKey = null;

    static void setProbeKey(String key) {
        if (key != null && !key.isEmpty()) probeKey = key;
    }

    /** True when this process is covered by the musemask hooks. */
    static boolean isHooked() {
        return isHooked(probeKey);
    }

    /**
     * Probe with an explicitly supplied key. The settings UI
     * must use this form: when the framework injects the module
     * into the module's own process, SignalCollector is loaded
     * twice (module classloader and app classloader), so the
     * static probeKey the module side sets is invisible to the
     * app side. The app reads the key from remote prefs (it
     * generated it) and passes it in.
     */
    static boolean isHooked(String key) {
        if (key == null || key.isEmpty()) return false;
        try {
            Class<?> sp = Class.forName("android.os.SystemProperties");
            Method m = sp.getMethod("get", String.class);
            Object v = m.invoke(null, key);
            return "1".equals(v);
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * Collects asynchronously (waits a few seconds for location
     * and GNSS callbacks) and delivers the report JSON on the
     * collector thread.
     */
    static void collect(Context context, Consumer<JSONObject> callback) {
        Context ctx = context.getApplicationContext();
        HandlerThread thread = new HandlerThread("musemask-signal");
        thread.start();
        Handler handler = new Handler(thread.getLooper());
        Collector c = new Collector(ctx);
        boolean locGranted = ctx.checkSelfPermission(
                Manifest.permission.ACCESS_FINE_LOCATION)
                == PackageManager.PERMISSION_GRANTED;
        if (locGranted) c.startLocation(handler);
        handler.postDelayed(() -> {
            JSONObject report = c.buildReport();
            thread.quitSafely();
            try {
                callback.accept(report);
            } catch (Throwable ignored) {}
        }, 4500);
    }

    private static final class Collector {
        private final Context ctx;
        private Location bestLocation;
        private int satsTotal = -1;
        private int satsUsed = 0;
        private int satsFromExtras = -1;

        Collector(Context ctx) {
            this.ctx = ctx;
        }

        private void noteLocation(Location location) {
            if (location == null) return;
            bestLocation = location;
            if (location.getExtras() != null
                    && location.getExtras().containsKey("satellites")) {
                satsFromExtras = Math.max(satsFromExtras,
                        location.getExtras().getInt("satellites"));
            }
        }

        void startLocation(Handler handler) {
            try {
                LocationManager lm = (LocationManager)
                        ctx.getSystemService(Context.LOCATION_SERVICE);
                noteLocation(lm.getLastKnownLocation(
                        LocationManager.GPS_PROVIDER));
                noteLocation(lm.getLastKnownLocation(
                        LocationManager.NETWORK_PROVIDER));
                if (Build.VERSION.SDK_INT >= 31) {
                    noteLocation(lm.getLastKnownLocation(
                            LocationManager.FUSED_PROVIDER));
                }
                LocationListener listener = new LocationListener() {
                    @Override
                    public void onLocationChanged(Location location) {
                        noteLocation(location);
                    }
                };
                lm.requestLocationUpdates(LocationManager.GPS_PROVIDER,
                        1000, 0, listener, handler.getLooper());
                if (Build.VERSION.SDK_INT >= 31) {
                    lm.requestLocationUpdates(
                            LocationManager.FUSED_PROVIDER,
                            1000, 0, listener, handler.getLooper());
                }
                lm.registerGnssStatusCallback(
                        new android.location.GnssStatus.Callback() {
                            @Override
                            public void onSatelliteStatusChanged(
                                    android.location.GnssStatus status) {
                                satsTotal = status.getSatelliteCount();
                                int used = 0;
                                for (int i = 0;
                                     i < status.getSatelliteCount(); i++) {
                                    if (status.usedInFix(i)) used++;
                                }
                                satsUsed = used;
                            }
                        }, handler);
            } catch (Throwable t) {
                Log.i(TAG, "location start failed: " + t);
            }
        }

        JSONObject buildReport() {
            JSONObject o = new JSONObject();
            try {
                o.put("ts", System.currentTimeMillis());
                o.put("pkg", ctx.getPackageName());
                o.put("hooked", isHooked());
                o.put("locGranted", ctx.checkSelfPermission(
                        Manifest.permission.ACCESS_FINE_LOCATION)
                        == PackageManager.PERMISSION_GRANTED);
                o.put("phoneGranted", ctx.checkSelfPermission(
                        Manifest.permission.READ_PHONE_STATE)
                        == PackageManager.PERMISSION_GRANTED);
                o.put("hasLoc", bestLocation != null);
                if (bestLocation != null) {
                    o.put("lat", bestLocation.getLatitude());
                    o.put("lng", bestLocation.getLongitude());
                }
                if (satsTotal < 0 && satsFromExtras >= 0) {
                    satsTotal = satsFromExtras;
                    satsUsed = satsFromExtras;
                }
                o.put("satsTotal", satsTotal);
                o.put("satsUsed", satsUsed);
                o.put("tzId", TimeZone.getDefault().getID());
                o.put("zoneId", ZoneId.systemDefault().toString());
                o.put("localeTag", Locale.getDefault().toLanguageTag());

                TelephonyManager tm = (TelephonyManager)
                        ctx.getSystemService(Context.TELEPHONY_SERVICE);
                o.put("simOperator", tm.getSimOperator() == null
                        ? "" : tm.getSimOperator());
                o.put("simOperatorName", tm.getSimOperatorName() == null
                        ? "" : tm.getSimOperatorName());
                o.put("simCountryIso", tm.getSimCountryIso() == null
                        ? "" : tm.getSimCountryIso());
                JSONArray subs = new JSONArray();
                try {
                    SubscriptionManager sm = (SubscriptionManager)
                            ctx.getSystemService(
                                    Context.TELEPHONY_SUBSCRIPTION_SERVICE);
                    List<SubscriptionInfo> list =
                            sm.getActiveSubscriptionInfoList();
                    if (list != null) {
                        for (SubscriptionInfo si : list) {
                            JSONObject s = new JSONObject();
                            s.put("name",
                                    String.valueOf(si.getCarrierName()));
                            s.put("country", si.getCountryIso() == null
                                    ? "" : si.getCountryIso());
                            subs.put(s);
                        }
                    }
                } catch (Throwable ignored) {}
                o.put("subs", subs);

                o.put("model", Build.MODEL);
                o.put("fingerprint", Build.FINGERPRINT);
                o.put("patch", Build.VERSION.SECURITY_PATCH);

                try {
                    WifiManager wm = (WifiManager) ctx
                            .getSystemService(Context.WIFI_SERVICE);
                    WifiInfo wi = wm.getConnectionInfo();
                    o.put("wifiSsid", wi != null && wi.getSSID() != null
                            ? wi.getSSID().replace("\"", "") : "");
                    o.put("wifiRssi", wi != null ? wi.getRssi() : 0);
                    List<ScanResult> scans = wm.getScanResults();
                    o.put("scanCount", scans == null ? -1 : scans.size());
                } catch (Throwable t) {
                    o.put("wifiSsid", "");
                    o.put("scanCount", -1);
                }

                try {
                    List<CellInfo> cells = tm.getAllCellInfo();
                    o.put("cellsCount", cells == null ? -1 : cells.size());
                    if (cells != null && !cells.isEmpty()) {
                        CellInfo c0 = cells.get(0);
                        if (c0 instanceof CellInfoLte) {
                            CellIdentityLte id =
                                    ((CellInfoLte) c0).getCellIdentity();
                            o.put("cellRat", "LTE");
                            o.put("cellMccMnc",
                                    id.getMccString() + id.getMncString());
                            o.put("cellCi", id.getCi());
                            o.put("cellTac", id.getTac());
                        } else if (c0 instanceof CellInfoNr) {
                            CellIdentityNr id = (CellIdentityNr)
                                    ((CellInfoNr) c0).getCellIdentity();
                            o.put("cellRat", "NR");
                            o.put("cellMccMnc",
                                    id.getMccString() + id.getMncString());
                            o.put("cellCi", id.getNci());
                            o.put("cellTac", id.getTac());
                        }
                    }
                } catch (Throwable t) {
                    o.put("cellsCount", -1);
                }

                try {
                    ConnectivityManager cm = (ConnectivityManager)
                            ctx.getSystemService(
                                    Context.CONNECTIVITY_SERVICE);
                    Network active = cm.getActiveNetwork();
                    NetworkCapabilities caps = active != null
                            ? cm.getNetworkCapabilities(active) : null;
                    o.put("vpnTransport", caps != null && caps.hasTransport(
                            NetworkCapabilities.TRANSPORT_VPN));
                    o.put("proxyPresent", cm.getDefaultProxy() != null);
                    JSONArray ifaces = new JSONArray();
                    Enumeration<NetworkInterface> en =
                            NetworkInterface.getNetworkInterfaces();
                    while (en != null && en.hasMoreElements()) {
                        ifaces.put(en.nextElement().getName());
                    }
                    o.put("interfaces", ifaces);
                } catch (Throwable ignored) {}

                try {
                    MediaDrm drm = new MediaDrm(new UUID(
                            0xEDEF8BA979D64ACEL, 0xA3C827DCD51D21EDL));
                    o.put("widevine", drm.getPropertyString("securityLevel"));
                    drm.close();
                } catch (Throwable t) {
                    o.put("widevine", "");
                }
            } catch (Throwable t) {
                Log.i(TAG, "collect failed: " + t);
            }
            return o;
        }
    }
}
