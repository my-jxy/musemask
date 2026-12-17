package com.an.musemask;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Profile and device-preset catalog.
 *
 * A Profile is one coherent region story: coordinates, timezone,
 * locale, carrier (with its cell parameters), Wi-Fi naming and a
 * device preset reference. Cell parameters always travel with the
 * carrier, never with the coordinates, so editing coordinates by
 * hand cannot silently produce a cross-country cell identity.
 *
 * Device presets carry complete build-field sets. Fields whose
 * real values are not known are left null and skipped by the
 * module instead of being invented.
 */
public final class ProfileCatalog {

    private ProfileCatalog() {}

    // ---------------- device presets ----------------

    public static final class DevicePreset {
        public final String id;
        public final String label;
        public final String model;
        public final String brand;
        public final String manufacturer;
        public final String device;
        public final String product;
        public final String board;
        public final String hardware;
        public final String fingerprint;
        public final String display;
        public final String buildId;
        public final String type;
        public final String tags;
        public final String bootloader;   // nullable: skipped when null
        public final String host;         // nullable
        public final String user;         // nullable
        public final String radioVersion;
        public final String securityPatch;
        public final String release;
        public final String incremental;
        public final String codename;
        public final long buildTimeMs;
        public final String uaAndroidRelease;
        public final String sensorVendor;
        public final String imei;

        DevicePreset(String id, String label, String model, String brand,
                     String manufacturer, String device, String product,
                     String board, String hardware, String fingerprint,
                     String display, String buildId, String bootloader,
                     String host, String user, String radioVersion,
                     String securityPatch, String release, String incremental,
                     long buildTimeMs, String sensorVendor, String imei) {
            this.id = id;
            this.label = label;
            this.model = model;
            this.brand = brand;
            this.manufacturer = manufacturer;
            this.device = device;
            this.product = product;
            this.board = board;
            this.hardware = hardware;
            this.fingerprint = fingerprint;
            this.display = display;
            this.buildId = buildId;
            this.type = "user";
            this.tags = "release-keys";
            this.bootloader = bootloader;
            this.host = host;
            this.user = user;
            this.radioVersion = radioVersion;
            this.securityPatch = securityPatch;
            this.release = release;
            this.incremental = incremental;
            this.codename = "REL";
            this.buildTimeMs = buildTimeMs;
            this.uaAndroidRelease = release;
            this.sensorVendor = sensorVendor;
            this.imei = imei;
        }

        /** Build fields to rewrite, in a stable order; nulls skipped. */
        public List<String[]> fields() {
            List<String[]> out = new ArrayList<>();
            add(out, "MODEL", model);
            add(out, "BRAND", brand);
            add(out, "MANUFACTURER", manufacturer);
            add(out, "DEVICE", device);
            add(out, "PRODUCT", product);
            add(out, "BOARD", board);
            add(out, "HARDWARE", hardware);
            add(out, "FINGERPRINT", fingerprint);
            add(out, "DISPLAY", display);
            add(out, "ID", buildId);
            add(out, "TYPE", type);
            add(out, "TAGS", tags);
            add(out, "BOOTLOADER", bootloader);
            add(out, "HOST", host);
            add(out, "USER", user);
            return out;
        }

        private static void add(List<String[]> out, String k, String v) {
            if (v != null) out.add(new String[]{k, v});
        }

        public String userAgent(String chromeVersion) {
            return "Mozilla/5.0 (Linux; Android " + uaAndroidRelease + "; "
                    + model + " Build/" + display + "; wv) "
                    + "AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 "
                    + "Chrome/" + chromeVersion + " Mobile Safari/537.36";
        }
    }

    public static final DevicePreset PIXEL_9_PRO = new DevicePreset(
            "pixel9pro", "Pixel 9 Pro 美版",
            "Pixel 9 Pro", "google", "Google", "caiman", "caiman", "caiman", "caiman",
            "google/caiman/caiman:17/CP1A.261105.001/15234781:user/release-keys",
            "CP1A.261105.001", "CP1A.261105.001",
            "ripcurrent-17.0-15234781", "abfarm-release-rbe-64-0001", "android-build",
            "g5400c-240912-241104-B-12526952",
            "2026-11-05", "17", "15234781",
            1793836800000L, // 2026-11-05T00:00:00Z
            "Google", "356938035643809");

    // Pixel 8 (shiba), Android 17 CP4A.261105.040.A1 (incremental
    // 16581829, patch 2026-11-05): fingerprint and build from
    // Google OTA metadata records; bootloader follows the
    // ripcurrent-17.0-<incremental> pattern; radio
    // g5300i-260317-260505-B-15346003 verified on the Aug/Sep
    // 2026 builds. TAC 35612569 from the public TAC database.
    // Release 17 keeps RELEASE aligned with SDK_INT 37.
    public static final DevicePreset PIXEL_8 = new DevicePreset(
            "pixel8", "Pixel 8",
            "Pixel 8", "google", "Google", "shiba", "shiba", "shiba", "shiba",
            "google/shiba/shiba:17/CP4A.261105.040.A1/16581829:user/release-keys",
            "CP4A.261105.040.A1", "CP4A.261105.040.A1",
            "ripcurrent-17.0-16581829", "abfarm-release-rbe-64-0001", "android-build",
            "g5300i-260317-260505-B-15346003",
            "2026-11-05", "17", "16581829",
            1791850580000L, // OTA timestamp 1791850580
            "Google", imeiWithLuhn("35612569000001"));

    // Galaxy S24 SM-S921B (e1s, Exynos 2400), Android 17
    // firmware S921BXXSIEZJ1 (One UI 9.0, patch 2026-10-05):
    // build number CP2A.260605.016.S921BXXSIEZJ1 and modem from
    // public firmware records; fingerprint assembled in
    // Samsung's standard brand/product/device:release/id/
    // incremental form from those verified parts. HOST/USER
    // build fields are not public knowledge and are skipped.
    // TAC 35145542 (SM-S921B/DS) from the public TAC database.
    public static final DevicePreset GALAXY_S24 = new DevicePreset(
            "galaxys24", "Galaxy S24 (SM-S921B)",
            "SM-S921B", "samsung", "samsung", "e1s", "e1sxeea", "e1s", "exynos2400",
            "samsung/e1sxeea/e1s:17/CP2A.260605.016.S921BXXSIEZJ1/S921BXXSIEZJ1:user/release-keys",
            "CP2A.260605.016.S921BXXSIEZJ1", "CP2A.260605.016",
            "S921BXXSIEZJ1", null, null,
            "S921BXXSIEZJ1",
            "2026-10-05", "17", "S921BXXSIEZJ1",
            1791849600000L, // 2026-10-13T00:00:00Z (firmware build date)
            "Samsung", imeiWithLuhn("35145542000001"));

    public static final List<DevicePreset> DEVICES =
            Arrays.asList(PIXEL_9_PRO, PIXEL_8, GALAXY_S24);

    public static DevicePreset deviceById(String id) {
        for (DevicePreset d : DEVICES) {
            if (d.id.equals(id)) return d;
        }
        return PIXEL_9_PRO;
    }

    private static String imeiWithLuhn(String first14) {
        int sum = 0;
        for (int i = 0; i < 14; i++) {
            int d = first14.charAt(i) - '0';
            if (i % 2 == 1) {
                d *= 2;
                if (d > 9) d -= 9;
            }
            sum += d;
        }
        int check = (10 - (sum % 10)) % 10;
        return first14 + check;
    }

    // ---------------- carriers ----------------

    public static final class Carrier {
        public final String name;
        public final String mcc;
        public final String mnc;
        public final String country; // ISO lowercase
        public final String iccid;
        public final String imsi;
        public final int tac;
        public final int[] lteCi;
        public final int[] ltePci;
        public final int[] lteEarfcn;
        public final int[] lteBands;
        public final long nrNci;
        public final int nrPci;
        public final int nrArfcn;
        public final int nrBand;

        Carrier(String name, String mcc, String mnc, String country,
                String iccid, String imsi, int tac,
                int[] lteCi, int[] ltePci, int[] lteEarfcn, int[] lteBands,
                long nrNci, int nrPci, int nrArfcn, int nrBand) {
            this.name = name;
            this.mcc = mcc;
            this.mnc = mnc;
            this.country = country;
            this.iccid = iccid;
            this.imsi = imsi;
            this.tac = tac;
            this.lteCi = lteCi;
            this.ltePci = ltePci;
            this.lteEarfcn = lteEarfcn;
            this.lteBands = lteBands;
            this.nrNci = nrNci;
            this.nrPci = nrPci;
            this.nrArfcn = nrArfcn;
            this.nrBand = nrBand;
        }

        public String mccMnc() {
            return mcc + mnc;
        }
    }

    // MCC/MNC pairs verified against public E.212 listings.
    public static final Carrier ATT_US = new Carrier(
            "AT&T", "310", "410", "us",
            "89014103211118510720", "310410123456789", 12345,
            new int[]{9876543, 9876544, 9876550},
            new int[]{210, 211, 98},
            new int[]{2050, 2050, 600},
            new int[]{4, 4, 4},
            123456789L, 310, 634080, 77);

    public static final Carrier ROGERS_CA = new Carrier(
            "Rogers", "302", "720", "ca",
            "89302720123456789018", "302720123456789", 23456,
            new int[]{7654321, 7654322, 7654330},
            new int[]{180, 181, 77},
            new int[]{2050, 3100, 600},
            new int[]{4, 7, 4},
            987654321L, 280, 634080, 77);

    public static final Carrier EE_GB = new Carrier(
            "EE", "234", "30", "gb",
            "89443012345678901233", "234301234567890", 34567,
            new int[]{6543210, 6543211, 6543220},
            new int[]{150, 151, 66},
            new int[]{1650, 1650, 6300},
            new int[]{3, 3, 20},
            876543210L, 260, 634080, 78);

    public static final Carrier VODAFONE_DE = new Carrier(
            "Vodafone", "262", "02", "de",
            "89490212345678901232", "262021234567890", 45678,
            new int[]{5432109, 5432110, 5432120},
            new int[]{140, 141, 55},
            new int[]{1650, 1650, 6300},
            new int[]{3, 3, 20},
            765432109L, 240, 634080, 78);

    public static final Carrier DOCOMO_JP = new Carrier(
            "NTT docomo", "440", "10", "jp",
            "89811012345678901231", "440101234567890", 56789,
            new int[]{4321098, 4321099, 4321110},
            new int[]{130, 131, 44},
            new int[]{300, 1650, 300},
            new int[]{1, 3, 1},
            654321098L, 220, 634080, 78);

    public static final Carrier SINGTEL_SG = new Carrier(
            "Singtel", "525", "01", "sg",
            "89650112345678901232", "525011234567890", 67890,
            new int[]{3210987, 3210988, 3210999},
            new int[]{120, 121, 33},
            new int[]{1650, 3100, 1650},
            new int[]{3, 7, 3},
            543210987L, 200, 634080, 78);

    public static final Carrier TELSTRA_AU = new Carrier(
            "Telstra", "505", "01", "au",
            "89610112345678901236", "505011234567890", 78901,
            new int[]{2109876, 2109877, 2109888},
            new int[]{110, 111, 22},
            new int[]{1650, 9435, 1650},
            new int[]{3, 28, 3},
            432109876L, 180, 634080, 78);

    public static final Carrier CSL_HK = new Carrier(
            "CSL", "454", "00", "hk",
            "89854001234567890122", "454001234567890", 89012,
            new int[]{2109876, 2109877, 2109888},
            new int[]{100, 101, 44},
            new int[]{1650, 3100, 3775},
            new int[]{3, 7, 8},
            543210987L, 160, 634080, 78);

    public static final List<Carrier> CARRIERS = Arrays.asList(
            ATT_US, ROGERS_CA, EE_GB, VODAFONE_DE, DOCOMO_JP, SINGTEL_SG, TELSTRA_AU, CSL_HK);

    public static Carrier carrierByMccMnc(String mccMnc) {
        for (Carrier c : CARRIERS) {
            if (c.mccMnc().equals(mccMnc)) return c;
        }
        return ATT_US;
    }

    // ---------------- profiles ----------------

    public static final class Profile {
        public String id;
        public String label;
        public String country;      // ISO lowercase, GPS story country
        public String countryName;
        public double lat;
        public double lng;
        public double altitude;
        public String tzId;
        public String languageTag;
        public Carrier carrier;
        public String wifiSsid;
        public String wifiBssid;
        public String[] scanSsids;  // neighbour SSIDs for scan results
        public String devicePresetId;

        Profile(String id, String label, String country, String countryName,
                double lat, double lng, double altitude, String tzId,
                String languageTag, Carrier carrier, String wifiSsid,
                String wifiBssid, String[] scanSsids, String devicePresetId) {
            this.id = id;
            this.label = label;
            this.country = country;
            this.countryName = countryName;
            this.lat = lat;
            this.lng = lng;
            this.altitude = altitude;
            this.tzId = tzId;
            this.languageTag = languageTag;
            this.carrier = carrier;
            this.wifiSsid = wifiSsid;
            this.wifiBssid = wifiBssid;
            this.scanSsids = scanSsids;
            this.devicePresetId = devicePresetId;
        }

        public Profile copy() {
            return new Profile(id, label, country, countryName, lat, lng,
                    altitude, tzId, languageTag, carrier, wifiSsid, wifiBssid,
                    scanSsids.clone(), devicePresetId);
        }

        public DevicePreset device() {
            return deviceById(devicePresetId);
        }

        public Locale locale() {
            Locale l = Locale.forLanguageTag(languageTag);
            return l == null || "und".equals(l.toLanguageTag()) ? Locale.US : l;
        }

        public JSONObject toJson() {
            JSONObject o = new JSONObject();
            try {
                o.put("id", id);
                o.put("label", label);
                o.put("country", country);
                o.put("countryName", countryName);
                o.put("lat", lat);
                o.put("lng", lng);
                o.put("altitude", altitude);
                o.put("tzId", tzId);
                o.put("languageTag", languageTag);
                o.put("carrierMccMnc", carrier.mccMnc());
                o.put("wifiSsid", wifiSsid);
                o.put("wifiBssid", wifiBssid);
                o.put("scanSsids", String.join("\n", scanSsids));
                o.put("devicePresetId", devicePresetId);
            } catch (Throwable ignored) {}
            return o;
        }

        public String toJsonString() {
            return toJson().toString();
        }
    }

    // The default preset reproduces the original fixed profile
    // exactly, so existing installs see no reading change.
    public static final Profile US_LOS_ANGELES = new Profile(
            "us-los-angeles", "美国 · 洛杉矶 (Whittier)", "us", "United States",
            33.965, -118.036, 38, "America/Los_Angeles", "en-US",
            ATT_US, "NETGEAR-5G", "3c:37:86:12:34:56",
            new String[]{"xfinitywifi", "ATT-WIFI-5G", "HomeWiFi"},
            PIXEL_9_PRO.id);

    public static final Profile US_HONOLULU = new Profile(
            "us-honolulu", "美国 · 檀香山 (夏威夷)", "us", "United States",
            21.3099, -157.8581, 5, "Pacific/Honolulu", "en-US",
            ATT_US, "SpectrumWiFi-5G", "f4:03:2a:12:34:56",
            new String[]{"SpectrumWiFi", "HawaiianTelcom", "xfinitywifi"},
            PIXEL_9_PRO.id);

    public static final Profile US_NEW_YORK = new Profile(
            "us-new-york", "美国 · 纽约", "us", "United States",
            40.7128, -74.0060, 10, "America/New_York", "en-US",
            ATT_US, "NETGEAR-5G", "3c:37:86:12:34:56",
            new String[]{"xfinitywifi", "ATT-WIFI-5G", "HomeWiFi"},
            PIXEL_9_PRO.id);

    public static final Profile CA_TORONTO = new Profile(
            "ca-toronto", "加拿大 · 多伦多", "ca", "Canada",
            43.6532, -79.3832, 76, "America/Toronto", "en-CA",
            ROGERS_CA, "BELL-WIFI-5G", "44:32:c8:12:34:56",
            new String[]{"BellWiFi", "TELUS WiFi", "Rogers WiFi"},
            PIXEL_9_PRO.id);

    public static final Profile GB_LONDON = new Profile(
            "gb-london", "英国 · 伦敦", "gb", "United Kingdom",
            51.5074, -0.1278, 11, "Europe/London", "en-GB",
            EE_GB, "BT-Hub-5G", "5c:35:3b:12:34:56",
            new String[]{"BTWiFi", "Virgin Media", "EE WiFi"},
            PIXEL_9_PRO.id);

    public static final Profile DE_FRANKFURT = new Profile(
            "de-frankfurt", "德国 · 法兰克福", "de", "Germany",
            50.1109, 8.6821, 112, "Europe/Berlin", "de-DE",
            VODAFONE_DE, "FRITZ!Box 7590", "74:42:7f:12:34:56",
            new String[]{"Telekom Fon", "Vodafone Hotspot", "FRITZ!Box 7530"},
            PIXEL_9_PRO.id);

    public static final Profile JP_TOKYO = new Profile(
            "jp-tokyo", "日本 · 东京", "jp", "Japan",
            35.6762, 139.6503, 40, "Asia/Tokyo", "ja-JP",
            DOCOMO_JP, "Buffalo-G-5G", "84:af:ec:12:34:56",
            new String[]{"aterm-123456-g", "SoftBank-5G", "docomo Wi-Fi"},
            PIXEL_9_PRO.id);

    public static final Profile SG_SINGAPORE = new Profile(
            "sg-singapore", "新加坡", "sg", "Singapore",
            1.3521, 103.8198, 15, "Asia/Singapore", "en-SG",
            SINGTEL_SG, "Singtel-5G", "a4:2b:b0:12:34:56",
            new String[]{"Singtel WiFi", "StarHub WiFi", "M1 WiFi"},
            PIXEL_9_PRO.id);

    public static final Profile AU_SYDNEY = new Profile(
            "au-sydney", "澳大利亚 · 悉尼", "au", "Australia",
            -33.8688, 151.2093, 58, "Australia/Sydney", "en-AU",
            TELSTRA_AU, "Telstra-5G", "8c:3b:ad:12:34:56",
            new String[]{"Telstra WiFi", "Optus WiFi", "TPG WiFi"},
            PIXEL_9_PRO.id);

    public static final Profile HK_HONG_KONG = new Profile(
            "hk-hong-kong", "香港 · 中环", "hk", "Hong Kong",
            22.2819, 114.1583, 10, "Asia/Hong_Kong", "zh-HK",
            CSL_HK, "HKBN-5G", "8c:3b:ad:12:34:56",
            new String[]{"csl Wi-Fi", "PCCW Wi-Fi", "HKBN-2.4G"},
            PIXEL_9_PRO.id);

    public static final List<Profile> PRESETS = Arrays.asList(
            US_LOS_ANGELES, US_HONOLULU, US_NEW_YORK, CA_TORONTO, GB_LONDON,
            DE_FRANKFURT, JP_TOKYO, SG_SINGAPORE, AU_SYDNEY, HK_HONG_KONG);

    public static Profile defaultProfile() {
        return US_LOS_ANGELES.copy();
    }

    public static Profile presetById(String id) {
        for (Profile p : PRESETS) {
            if (p.id.equals(id)) return p.copy();
        }
        return null;
    }

    /** Parse stored JSON; any problem falls back to the default preset. */
    public static Profile fromJsonString(String json) {
        if (json == null || json.isEmpty()) return defaultProfile();
        try {
            JSONObject o = new JSONObject(json);
            Profile base = presetById(o.optString("id", US_LOS_ANGELES.id));
            if (base == null) base = defaultProfile();
            base.label = o.optString("label", base.label);
            base.country = o.optString("country", base.country);
            base.countryName = o.optString("countryName", base.countryName);
            base.lat = clamp(o.optDouble("lat", base.lat), -90, 90);
            base.lng = clamp(o.optDouble("lng", base.lng), -180, 180);
            base.altitude = o.optDouble("altitude", base.altitude);
            String tz = o.optString("tzId", base.tzId);
            if (isValidZone(tz)) base.tzId = tz;
            base.languageTag = o.optString("languageTag", base.languageTag);
            base.carrier = carrierByMccMnc(o.optString("carrierMccMnc",
                    base.carrier.mccMnc()));
            base.wifiSsid = o.optString("wifiSsid", base.wifiSsid);
            base.wifiBssid = o.optString("wifiBssid", base.wifiBssid);
            String scans = o.optString("scanSsids", "");
            if (!scans.isEmpty()) base.scanSsids = scans.split("\n");
            base.devicePresetId = deviceById(
                    o.optString("devicePresetId", base.devicePresetId)).id;
            return base;
        } catch (Throwable t) {
            return defaultProfile();
        }
    }

    // ---------------- per-app profiles ----------------

    /**
     * Per-app profile assignment: remote-prefs key
     * "app_profiles_json" holds a JSON object mapping
     * "<userId>:<package>" to a preset id. A missing entry
     * follows the default profile (the editable profile_json).
     * The map is shared across users because LSPosed remote
     * prefs are framework-level; the userId in the key keeps
     * the main space and dual-open (999) assignments apart.
     */
    public static String appProfileKey(int userId, String pkg) {
        return userId + ":" + pkg;
    }

    /**
     * Parse the assignment map; null when the key is absent or
     * the stored JSON is corrupt. Null (not an empty map) on
     * corruption is deliberate: callers fall back to the seed
     * assignments, so a damaged value cannot silently drop the
     * Claude / dual-open US assignments back to the default
     * profile. A valid "{}" still parses to an empty map and
     * is respected as "user cleared every assignment".
     */
    public static java.util.Map<String, String> parseAppProfiles(String json) {
        if (json == null) return null;
        java.util.Map<String, String> out = new java.util.HashMap<>();
        try {
            JSONObject o = new JSONObject(json);
            java.util.Iterator<String> keys = o.keys();
            while (keys.hasNext()) {
                String k = keys.next();
                String v = o.optString(k, "");
                if (!v.isEmpty()) out.put(k, v);
            }
        } catch (Throwable t) {
            return null;
        }
        return out;
    }

    /** Luhn check over a digit string (ICCID check digit). */
    public static boolean luhnValid(String digits) {
        if (digits == null || digits.isEmpty()) return false;
        int sum = 0;
        for (int i = 0; i < digits.length(); i++) {
            char c = digits.charAt(digits.length() - 1 - i);
            if (c < '0' || c > '9') return false;
            int d = c - '0';
            if (i % 2 == 1) {
                d *= 2;
                if (d > 9) d -= 9;
            }
            sum += d;
        }
        return sum % 10 == 0;
    }

    public static String appProfilesToJson(java.util.Map<String, String> map) {
        JSONObject o = new JSONObject();
        try {
            for (java.util.Map.Entry<String, String> e : map.entrySet()) {
                o.put(e.getKey(), e.getValue());
            }
        } catch (Throwable ignored) {}
        return o.toString();
    }

    /**
     * Seed assignments written on first run after the per-app
     * upgrade: Claude stays on the US profile and the dual-open
     * Muse (user 999) stays on the US profile, while the
     * default profile carries the main-space choice.
     */
    public static java.util.Map<String, String> seedAppProfiles() {
        java.util.Map<String, String> m = new java.util.HashMap<>();
        m.put(appProfileKey(0, "com.anthropic.claude"), US_HONOLULU.id);
        m.put(appProfileKey(999, "com.facebook.aura"), US_HONOLULU.id);
        return m;
    }

    /**
     * Effective profile for one app in one user. A null map
     * means the assignment key was never written (pre-upgrade
     * install): the seed assignments apply so behaviour is
     * correct before the settings app migrates the key.
     */
    public static Profile resolveProfile(Profile def,
            java.util.Map<String, String> map, int userId, String pkg) {
        java.util.Map<String, String> effective =
                map != null ? map : seedAppProfiles();
        String id = effective.get(appProfileKey(userId, pkg));
        if (id == null) return def;
        Profile p = presetById(id);
        return p != null ? p : def;
    }

    private static double clamp(double v, double lo, double hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    public static boolean isValidZone(String tz) {
        if (tz == null || tz.isEmpty()) return false;
        try {
            java.time.ZoneId.of(tz);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * Timezone/longitude sanity: the zone's current UTC offset
     * should sit within about 2.5 hours of the solar offset implied
     * by the longitude. Returns the absolute difference in hours.
     */
    public static double tzLongitudeDiffHours(Profile p) {
        try {
            java.time.ZoneOffset off = java.time.ZonedDateTime.now(
                    java.time.ZoneId.of(p.tzId)).getOffset();
            double tzHours = off.getTotalSeconds() / 3600.0;
            double solarHours = p.lng / 15.0;
            double diff = Math.abs(tzHours - solarHours);
            return Math.min(diff, 24 - diff);
        } catch (Throwable t) {
            return 0;
        }
    }
}
