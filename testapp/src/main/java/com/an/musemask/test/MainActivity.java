package com.an.musemask.test;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkInfo;
import android.net.VpnService;
import android.os.Bundle;
import android.os.Looper;
import android.telephony.SubscriptionInfo;
import android.telephony.SubscriptionManager;
import android.telephony.TelephonyManager;
import android.util.Log;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.time.ZoneId;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

public class MainActivity extends Activity {

    private static final String TAG = "MUSKTEST";
    private TextView out;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (12 * getResources().getDisplayMetrics().density);
        root.setPadding(pad, pad, pad, pad);

        Button refresh = new Button(this);
        refresh.setText("Refresh readings");
        refresh.setOnClickListener(v -> collect());
        root.addView(refresh);

        Button vpn = new Button(this);
        vpn.setText("Start dummy VPN");
        vpn.setOnClickListener(v -> startVpn());
        root.addView(vpn);

        out = new TextView(this);
        out.setTextSize(13);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(out);
        root.addView(scroll);
        setContentView(root);

        requestPermissions(new String[]{
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.READ_PHONE_STATE
        }, 1);
        collect();
        if (getIntent() != null && getIntent().getBooleanExtra("startvpn", false)) {
            startVpn();
        }
    }

    private void startVpn() {
        Intent intent = VpnService.prepare(this);
        if (intent != null) {
            startActivityForResult(intent, 2);
        } else {
            onActivityResult(2, RESULT_OK, null);
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == 2 && resultCode == RESULT_OK) {
            startService(new Intent(this, DummyVpnService.class));
            out.postDelayed(this::collect, 1500);
        }
    }

    private void collect() {
        StringBuilder sb = new StringBuilder();
        try {
            LocationManager lm = (LocationManager) getSystemService(Context.LOCATION_SERVICE);
            boolean granted = checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
                    == PackageManager.PERMISSION_GRANTED;
            sb.append("locPermission=").append(granted).append('\n');
            if (granted) {
                Location last = lm.getLastKnownLocation(LocationManager.GPS_PROVIDER);
                sb.append("lastKnown=").append(fmtLoc(last)).append('\n');
                lm.requestSingleUpdate(LocationManager.GPS_PROVIDER, new LocationListener() {
                    @Override
                    public void onLocationChanged(Location location) {
                        String s = "singleUpdate=" + fmtLoc(location);
                        Log.i(TAG, s);
                        runOnUiThread(() -> out.append("\n" + s));
                    }
                }, Looper.getMainLooper());
                // Fused LocationCallback path (review item 1)
                try {
                    com.google.android.gms.location.FusedLocationProviderClient fused =
                            com.google.android.gms.location.LocationServices
                                    .getFusedLocationProviderClient(this);
                    com.google.android.gms.location.LocationRequest req =
                            new com.google.android.gms.location.LocationRequest.Builder(
                                    com.google.android.gms.location.Priority
                                            .PRIORITY_HIGH_ACCURACY, 1000)
                                    .setMaxUpdates(2).build();
                    fused.requestLocationUpdates(req,
                            new com.google.android.gms.location.LocationCallback() {
                                @Override
                                public void onLocationResult(
                                        com.google.android.gms.location.LocationResult result) {
                                    String s = "fusedCallback last="
                                            + fmtLoc(result.getLastLocation())
                                            + " list=" + result.getLocations().size();
                                    Log.i(TAG, s);
                                    runOnUiThread(() -> out.append("\n" + s));
                                }
                            }, Looper.getMainLooper());
                    fused.getLastLocation().addOnSuccessListener(loc -> {
                        String s = "fusedTask=" + fmtLoc(loc);
                        Log.i(TAG, s);
                        runOnUiThread(() -> out.append("\n" + s));
                    });
                } catch (Throwable t) {
                    sb.append("fused error: ").append(t).append('\n');
                }
            }
        } catch (Throwable t) {
            sb.append("location error: ").append(t).append('\n');
        }

        sb.append("timeZone=").append(TimeZone.getDefault().getID()).append('\n');
        sb.append("zoneId=").append(ZoneId.systemDefault()).append('\n');
        sb.append("locale=").append(Locale.getDefault()).append('\n');

        try {
            TelephonyManager tm = (TelephonyManager) getSystemService(Context.TELEPHONY_SERVICE);
            sb.append("simOperator=").append(tm.getSimOperator()).append('\n');
            sb.append("simOperatorName=").append(tm.getSimOperatorName()).append('\n');
            sb.append("simCountryIso=").append(tm.getSimCountryIso()).append('\n');
            sb.append("networkOperator=").append(tm.getNetworkOperator()).append('\n');
            sb.append("networkOperatorName=").append(tm.getNetworkOperatorName()).append('\n');
            sb.append("networkCountryIso=").append(tm.getNetworkCountryIso()).append('\n');
            sb.append("simState=").append(tm.getSimState()).append('\n');
            sb.append("phoneType=").append(tm.getPhoneType()).append('\n');
            sb.append("networkType=").append(tm.getNetworkType()).append('\n');
            sb.append("dataNetworkType=").append(tm.getDataNetworkType()).append('\n');
        } catch (Throwable t) {
            sb.append("telephony error: ").append(t).append('\n');
        }

        try {
            SubscriptionManager sm = (SubscriptionManager) getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE);
            List<SubscriptionInfo> list = sm.getActiveSubscriptionInfoList();
            sb.append("subs=").append(list == null ? "null" : list.size()).append('\n');
            if (list != null) {
                for (SubscriptionInfo info : list) {
                    sb.append(" sub carrier=").append(info.getCarrierName())
                            .append(" mcc=").append(info.getMccString())
                            .append(" mnc=").append(info.getMncString())
                            .append(" country=").append(info.getCountryIso())
                            .append('\n');
                }
            }
            sb.append("defaultSubId=").append(SubscriptionManager.getDefaultSubscriptionId()).append('\n');
            SubscriptionInfo byId = sm.getActiveSubscriptionInfo(1);
            sb.append("subById=").append(byId == null ? "null"
                    : byId.getCarrierName() + "/" + byId.getNumber()).append('\n');
            SubscriptionInfo bySlot = sm.getActiveSubscriptionInfoForSimSlotIndex(0);
            sb.append("subBySlot=").append(bySlot == null ? "null"
                    : bySlot.getCarrierName() + "/" + bySlot.getNumber()).append('\n');
            sb.append("radioVersion=").append(android.os.Build.getRadioVersion()).append('\n');
        } catch (Throwable t) {
            sb.append("subscription error: ").append(t).append('\n');
        }

        sb.append("device.MODEL=").append(android.os.Build.MODEL).append('\n');
        sb.append("device.BRAND=").append(android.os.Build.BRAND).append('\n');
        sb.append("device.MANUFACTURER=").append(android.os.Build.MANUFACTURER).append('\n');
        sb.append("device.DEVICE=").append(android.os.Build.DEVICE).append('\n');
        sb.append("device.PRODUCT=").append(android.os.Build.PRODUCT).append('\n');
        sb.append("device.FINGERPRINT=").append(android.os.Build.FINGERPRINT).append('\n');
        sb.append("device.DISPLAY=").append(android.os.Build.DISPLAY).append('\n');

        try {
            android.net.wifi.WifiManager wm = (android.net.wifi.WifiManager) getSystemService(Context.WIFI_SERVICE);
            android.net.wifi.WifiInfo wi = wm.getConnectionInfo();
            if (wi != null) {
                sb.append("wifi.SSID=").append(wi.getSSID()).append('\n');
                sb.append("wifi.BSSID=").append(wi.getBSSID()).append('\n');
                sb.append("wifi.RSSI=").append(wi.getRssi()).append('\n');
                sb.append("wifi.linkSpeed=").append(wi.getLinkSpeed()).append('\n');
                sb.append("wifi.frequency=").append(wi.getFrequency()).append('\n');
                sb.append("wifi.ip=").append(intToIp(wi.getIpAddress()))
                        .append(" tx=").append(wi.getTxLinkSpeedMbps())
                        .append(" rx=").append(wi.getRxLinkSpeedMbps())
                        .append(" std=").append(wi.getWifiStandard()).append('\n');
            } else {
                sb.append("wifi.info=null\n");
            }
            java.util.List<android.net.wifi.ScanResult> scans = wm.getScanResults();
            sb.append("wifi.scanCount=").append(scans == null ? "null" : scans.size()).append('\n');
            if (scans != null) {
                for (android.net.wifi.ScanResult r : scans) {
                    sb.append(" scan ").append(r.SSID).append(' ').append(r.BSSID)
                            .append(' ').append(r.level)
                            .append(" w=").append(r.channelWidth)
                            .append(" c0=").append(r.centerFreq0)
                            .append(" std=").append(r.getWifiStandard()).append('\n');
                }
            }
        } catch (Throwable t) {
            sb.append("wifi error: ").append(t).append('\n');
        }

        try {
            TelephonyManager tm2 = (TelephonyManager) getSystemService(Context.TELEPHONY_SERVICE);
            java.util.List<android.telephony.CellInfo> cells = tm2.getAllCellInfo();
            sb.append("cells=").append(cells == null ? "null" : cells.size()).append('\n');
            if (cells != null) {
                for (android.telephony.CellInfo c : cells) {
                    sb.append(" cell ").append(c.getClass().getSimpleName())
                            .append(" registered=").append(c.isRegistered())
                            .append(" identity=").append(c.getCellIdentity())
                            .append(" signal=").append(c.getCellSignalStrength())
                            .append('\n');
                    if (c instanceof android.telephony.CellInfoLte) {
                        android.telephony.CellIdentityLte id =
                                ((android.telephony.CellInfoLte) c).getCellIdentity();
                        sb.append("  lte ci=").append(id.getCi())
                                .append(" pci=").append(id.getPci())
                                .append(" tac=").append(id.getTac())
                                .append(" earfcn=").append(id.getEarfcn())
                                .append(" bands=").append(java.util.Arrays.toString(id.getBands()))
                                .append('\n');
                    } else if (c instanceof android.telephony.CellInfoNr) {
                        android.telephony.CellIdentityNr id =
                                (android.telephony.CellIdentityNr)
                                        ((android.telephony.CellInfoNr) c).getCellIdentity();
                        sb.append("  nr nci=").append(id.getNci())
                                .append(" pci=").append(id.getPci())
                                .append(" tac=").append(id.getTac())
                                .append(" nrarfcn=").append(id.getNrarfcn())
                                .append(" bands=").append(java.util.Arrays.toString(id.getBands()))
                                .append('\n');
                    }
                }
            }
            sb.append("cellLocation=").append(tm2.getCellLocation()).append('\n');
            for (String cn : new String[]{"android.telephony.CellIdentityLte",
                    "android.telephony.CellIdentityNr",
                    "android.telephony.CellIdentity"}) {
                StringBuilder fb = new StringBuilder("fields ").append(cn).append('=');
                for (java.lang.reflect.Field f : Class.forName(cn).getDeclaredFields()) {
                    fb.append(f.getName()).append(':')
                            .append(f.getType().getSimpleName()).append(' ');
                }
                sb.append(fb).append('\n');
            }
        } catch (Throwable t) {
            sb.append("cell error: ").append(t).append('\n');
        }

        try {
            ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
            Network active = cm.getActiveNetwork();
            NetworkCapabilities caps = active != null ? cm.getNetworkCapabilities(active) : null;
            if (caps != null) {
                sb.append("hasTransportVPN=").append(caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)).append('\n');
                sb.append("hasTransportWIFI=").append(caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)).append('\n');
                sb.append("hasCapNOT_VPN=").append(caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)).append('\n');
            } else {
                sb.append("caps=null\n");
            }
            NetworkInfo ni = cm.getActiveNetworkInfo();
            if (ni != null) {
                sb.append("activeNetInfo type=").append(ni.getType())
                        .append(" typeName=").append(ni.getTypeName()).append('\n');
            } else {
                sb.append("activeNetInfo=null\n");
            }
        } catch (Throwable t) {
            sb.append("connectivity error: ").append(t).append('\n');
        }

        // ---- v1.1 extra signals ----
        try {
            TelephonyManager tm3 = (TelephonyManager) getSystemService(Context.TELEPHONY_SERVICE);
            sb.append("androidId=").append(android.provider.Settings.Secure.getString(
                    getContentResolver(), android.provider.Settings.Secure.ANDROID_ID)).append('\n');
            sb.append("imei=").append(tm3.getImei()).append('\n');
            sb.append("imsi=").append(tm3.getSubscriberId()).append('\n');
            sb.append("iccid=").append(tm3.getSimSerialNumber()).append('\n');
            sb.append("line1=").append(tm3.getLine1Number()).append('\n');
            android.telephony.ServiceState ss = tm3.getServiceState();
            sb.append("serviceState=").append(ss != null ? ss.getState() : -1)
                    .append(" op=").append(ss != null ? ss.getOperatorAlphaLong() : "null")
                    .append(" numeric=").append(ss != null ? ss.getOperatorNumeric() : "null")
                    .append('\n');
            android.telephony.SignalStrength sig = tm3.getSignalStrength();
            sb.append("signalLevel=").append(sig != null ? sig.getLevel() : -1)
                    .append(" cellDbm=").append(sig != null && !sig.getCellSignalStrengths().isEmpty() ? sig.getCellSignalStrengths().get(0).getDbm() : -1).append('\n');
        } catch (Throwable t) {
            sb.append("ids error: ").append(t).append('\n');
        }

        try {
            android.net.wifi.WifiManager wm2 = (android.net.wifi.WifiManager)
                    getSystemService(Context.WIFI_SERVICE);
            android.net.DhcpInfo dhcp = wm2.getDhcpInfo();
            sb.append("dhcp ip=").append(intToIp(dhcp.ipAddress))
                    .append(" gw=").append(intToIp(dhcp.gateway))
                    .append(" dns1=").append(intToIp(dhcp.dns1)).append('\n');
        } catch (Throwable t) {
            sb.append("dhcp error: ").append(t).append('\n');
        }

        try {
            StringBuilder ifaces = new StringBuilder();
            java.util.Enumeration<java.net.NetworkInterface> en =
                    java.net.NetworkInterface.getNetworkInterfaces();
            while (en.hasMoreElements()) {
                ifaces.append(en.nextElement().getName()).append(',');
            }
            sb.append("interfaces=").append(ifaces).append('\n');
        } catch (Throwable t) {
            sb.append("interfaces error: ").append(t).append('\n');
        }

        try {
            java.net.NetworkInterface byName =
                    java.net.NetworkInterface.getByName("wlan0");
            String addrs = "null";
            int idx = -1;
            if (byName != null) {
                idx = byName.getIndex();
                StringBuilder ab = new StringBuilder();
                java.util.Enumeration<java.net.InetAddress> ae =
                        byName.getInetAddresses();
                while (ae.hasMoreElements()) {
                    ab.append(ae.nextElement().getHostAddress()).append(',');
                }
                addrs = ab.toString();
            }
            sb.append("byNameWlan0=").append(addrs)
                    .append(" idx=").append(idx).append('\n');
            java.net.NetworkInterface byIndex = idx > 0
                    ? java.net.NetworkInterface.getByIndex(idx) : null;
            sb.append("byIndexName=").append(
                    byIndex == null ? "null" : byIndex.getName()).append('\n');
            sb.append("byNameTun0=").append(
                    java.net.NetworkInterface.getByName("tun0")).append('\n');
            if (byName != null) {
                sb.append("ifaceAddrs=").append(byName.getInterfaceAddresses().size())
                        .append('\n');
                StringBuilder fb = new StringBuilder("niFields=");
                for (java.lang.reflect.Field f :
                        java.net.NetworkInterface.class.getDeclaredFields()) {
                    fb.append(f.getName()).append(':')
                            .append(f.getType().getSimpleName()).append(' ');
                }
                sb.append(fb).append('\n');
                StringBuilder ib = new StringBuilder("iaFields=");
                for (java.lang.reflect.Field f :
                        java.net.InterfaceAddress.class.getDeclaredFields()) {
                    ib.append(f.getName()).append(':')
                            .append(f.getType().getSimpleName()).append(' ');
                }
                sb.append(ib).append('\n');
            }
        } catch (Throwable t) {
            sb.append("byName error: ").append(t).append('\n');
        }

        try {
            sb.append("webviewUA=").append(
                    android.webkit.WebSettings.getDefaultUserAgent(this)).append('\n');
            android.webkit.WebView wv = new android.webkit.WebView(this);
            sb.append("webviewSettingsUA=").append(wv.getSettings().getUserAgentString())
                    .append('\n');
        } catch (Throwable t) {
            sb.append("webview error: ").append(t).append('\n');
        }

        try {
            sb.append("configLocale=").append(
                    getResources().getConfiguration().getLocales().get(0)).append('\n');
            sb.append("versionPatch=").append(android.os.Build.VERSION.SECURITY_PATCH)
                    .append(" release=").append(android.os.Build.VERSION.RELEASE).append('\n');
            android.hardware.SensorManager smgr = (android.hardware.SensorManager)
                    getSystemService(SENSOR_SERVICE);
            java.util.List<android.hardware.Sensor> sensors =
                    smgr.getSensorList(android.hardware.Sensor.TYPE_ALL);
            sb.append("sensors=").append(sensors.size()).append('\n');
            for (int i = 0; i < Math.min(3, sensors.size()); i++) {
                sb.append(" sensor ").append(sensors.get(i).getName())
                        .append(" vendor=").append(sensors.get(i).getVendor()).append('\n');
            }
        } catch (Throwable t) {
            sb.append("config error: ").append(t).append('\n');
        }

        try {
            LocationManager lm2 = (LocationManager) getSystemService(Context.LOCATION_SERVICE);
            Location last2 = lm2.getLastKnownLocation(LocationManager.GPS_PROVIDER);
            if (last2 != null) {
                sb.append("locExtras mock=").append(last2.isFromMockProvider())
                        .append(" speed=").append(last2.getSpeed())
                        .append(" alt=").append(last2.getAltitude())
                        .append(" bearing=").append(last2.getBearing())
                        .append(" sats=").append(last2.getExtras() != null
                                ? last2.getExtras().getInt("satellites", -1) : -1)
                        .append('\n');
            }
            lm2.registerGnssStatusCallback(new android.location.GnssStatus.Callback() {
                @Override
                public void onSatelliteStatusChanged(android.location.GnssStatus status) {
                    int used = 0;
                    StringBuilder sats = new StringBuilder();
                    for (int i = 0; i < status.getSatelliteCount(); i++) {
                        if (status.usedInFix(i)) used++;
                        sats.append(status.getConstellationType(i)).append(':')
                                .append(status.getCarrierFrequencyHz(i) / 1e6f).append(' ');
                    }
                    Log.i(TAG, "gnss satellites=" + status.getSatelliteCount()
                            + " usedInFix=" + used + " freqs=" + sats);
                }
            }, new android.os.Handler(Looper.getMainLooper()));
        } catch (Throwable t) {
            sb.append("locExtras error: ").append(t).append('\n');
        }

        try {
            ConnectivityManager cm2 = (ConnectivityManager)
                    getSystemService(Context.CONNECTIVITY_SERVICE);
            android.net.LinkProperties lp = cm2.getLinkProperties(cm2.getActiveNetwork());
            if (lp != null) {
                sb.append("linkProps iface=").append(lp.getInterfaceName())
                        .append(" dns=").append(lp.getDnsServers())
                        .append(" routes=").append(lp.getRoutes().size()).append('\n');
                for (android.net.RouteInfo r : lp.getRoutes()) {
                    sb.append(" route dest=").append(r.getDestination())
                            .append(" gw=").append(r.getGateway())
                            .append(" iface=").append(r.getInterface()).append('\n');
                }
            }
            sb.append("allNetworks=").append(cm2.getAllNetworks().length).append('\n');
        } catch (Throwable t) {
            sb.append("linkProps error: ").append(t).append('\n');
        }

        // ---- borrow-20261214 probes: MediaDrm / proxy traces ----
        try {
            java.util.UUID widevine = new java.util.UUID(
                    0xEDEF8BA979D64ACEL, 0xA3C827DCD51D21EDL);
            sb.append("mediadrm_supported=")
                    .append(android.media.MediaDrm.isCryptoSchemeSupported(widevine))
                    .append('\n');
            android.media.MediaDrm drm = new android.media.MediaDrm(widevine);
            try {
                sb.append("mediadrm_securityLevel=")
                        .append(drm.getPropertyString("securityLevel")).append('\n');
                sb.append("mediadrm_hdcpLevel=")
                        .append(drm.getPropertyString("hdcpLevel")).append('\n');
                sb.append("mediadrm_maxHdcpLevel=")
                        .append(drm.getPropertyString("maxHdcpLevel")).append('\n');
                byte[] duid = drm.getPropertyByteArray("deviceUniqueId");
                sb.append("mediadrm_deviceUniqueId=").append(hexPrefix(duid, 8))
                        .append(" len=").append(duid == null ? -1 : duid.length)
                        .append('\n');
            } finally {
                try { drm.close(); } catch (Throwable ignored) {}
            }
        } catch (Throwable t) {
            sb.append("mediadrm error: ").append(t).append('\n');
        }

        try {
            ConnectivityManager cm3 = (ConnectivityManager)
                    getSystemService(Context.CONNECTIVITY_SERVICE);
            sb.append("defaultProxy=").append(cm3.getDefaultProxy()).append('\n');
            android.net.LinkProperties lp2 = cm3.getLinkProperties(cm3.getActiveNetwork());
            sb.append("linkHttpProxy=")
                    .append(lp2 == null ? "lp-null" : lp2.getHttpProxy()).append('\n');
            // Plant proxy properties, then read them back: baseline
            // shows the planted values, the module must hide them.
            System.setProperty("http.proxyHost", "10.0.0.99");
            System.setProperty("http.proxyPort", "8080");
            System.setProperty("https.proxyHost", "10.0.0.99");
            System.setProperty("socksProxyHost", "10.0.0.99");
            sb.append("httpProxyProp=").append(System.getProperty("http.proxyHost"))
                    .append('\n');
            sb.append("httpsProxyProp=").append(System.getProperty("https.proxyHost"))
                    .append('\n');
            sb.append("socksProxyProp=").append(System.getProperty("socksProxyHost"))
                    .append('\n');
            sb.append("httpProxyPropDefault=").append(
                    System.getProperty("http.proxyHost", "DEF")).append('\n');
            sb.append("useSystemProxies=").append(
                    System.getProperty("java.net.useSystemProxies")).append('\n');
            java.net.ProxySelector selector = java.net.ProxySelector.getDefault();
            sb.append("proxySelector=").append(selector == null ? "null"
                    : selector.select(java.net.URI.create("https://example.com/")))
                    .append('\n');
            sb.append("getenvHttpProxy=").append(System.getenv("http_proxy")).append('\n');
            sb.append("getenvMapHasProxy=")
                    .append(System.getenv().containsKey("http_proxy")).append('\n');
            java.util.UUID wv = new java.util.UUID(
                    0xEDEF8BA979D64ACEL, 0xA3C827DCD51D21EDL);
            sb.append("wvVideoMime=").append(android.media.MediaDrm
                    .isCryptoSchemeSupported(wv, "video/mp4")).append('\n');
            sb.append("wvExoticMime=").append(android.media.MediaDrm
                    .isCryptoSchemeSupported(wv, "application/x-exotic-probe")).append('\n');
            System.clearProperty("http.proxyHost");
            System.clearProperty("http.proxyPort");
            System.clearProperty("https.proxyHost");
            System.clearProperty("socksProxyHost");
        } catch (Throwable t) {
            sb.append("proxy error: ").append(t).append('\n');
        }

        String text = sb.toString();
        Log.i(TAG, "\n" + text);
        out.setText(text);
    }

    private String fmtLoc(Location l) {
        if (l == null) return "null";
        return l.getLatitude() + "," + l.getLongitude() + " acc=" + l.getAccuracy()
                + " provider=" + l.getProvider();
    }

    private static String hexPrefix(byte[] data, int maxBytes) {
        if (data == null) return "null";
        StringBuilder hb = new StringBuilder();
        for (int i = 0; i < Math.min(maxBytes, data.length); i++) {
            hb.append(String.format(Locale.US, "%02x", data[i]));
        }
        return hb.toString();
    }

    private static String intToIp(int ip) {
        return (ip & 0xff) + "." + ((ip >> 8) & 0xff) + "." + ((ip >> 16) & 0xff)
                + "." + ((ip >> 24) & 0xff);
    }
}
