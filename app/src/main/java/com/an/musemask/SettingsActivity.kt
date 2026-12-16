package com.an.musemask

import android.Manifest
import android.content.ComponentName
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.UserManager
import android.util.Log
import android.widget.ImageView
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.lifecycleScope
import io.github.libxposed.service.XposedService
import io.github.libxposed.service.XposedServiceHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.glass.GlassIconButton
import top.yukonga.miuix.kmp.glass.GlassNavigationBar
import top.yukonga.miuix.kmp.glass.GlassNavigationBarDefaults
import top.yukonga.miuix.kmp.glass.GlassNavigationItem
import top.yukonga.miuix.kmp.glass.GlassTopAppBar
import top.yukonga.miuix.kmp.glass.GlassTopAppBarDefaults
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Back
import top.yukonga.miuix.kmp.icon.symbol.Face
import top.yukonga.miuix.kmp.icon.symbol.GridView
import top.yukonga.miuix.kmp.icon.symbol.HomeScreen
import top.yukonga.miuix.kmp.icon.symbol.Ok
import top.yukonga.miuix.kmp.icon.symbol.Refresh
import top.yukonga.miuix.kmp.icon.symbol.Settings
import top.yukonga.miuix.kmp.material.isRuntimeShaderSupported
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.OverlayDropdownPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.symbol.rememberSymbolPainter
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Settings / self-check / guide UI: Kotlin + Compose + Miuix
 * (HyperOS design language). The hook layer stays plain Java;
 * UI and hooks communicate through the module's remote
 * preferences.
 *
 * Four tabs: 主页 (profile overview with the consistency check
 * folded into per-signal rows), 画像 (presets, custom editing,
 * signal switches), 作用域 (scoped apps and their exit-IP
 * readings), 设置 (the app's own settings and about). The guide
 * and the add-scope picker are secondary pages.
 *
 * Chrome follows HyperGreeze's Miuix look: a glass top bar with
 * a progressive-blur band and a floating glass capsule
 * navigation (24dp side inset, nav-inset+16dp bottom margin,
 * 16dp clearance), 12dp page inset, 16dp card corners, section
 * titles at 16/20/8. Glass sampling needs RuntimeShader
 * (API 33+); below that the backdrop is null and the same
 * components render opaque.
 *
 * Self-check design (self-scope): the recommended scope
 * includes the module's own package, so the framework injects
 * the hooks into this process and the home page reads live
 * spoofed values here — exactly what a target app reads. When
 * the own process is not injected, the page shows guidance
 * plus the newest full-signal snapshot a target process
 * reported, and never presents unhooked real readings as
 * profile readings. Exit-IP readings always come from target
 * processes (per-app proxy routing makes this process's own
 * exit meaningless).
 */
class SettingsActivity : ComponentActivity() {

    private var prefs: SharedPreferences? = null
    private var service: XposedService? = null
    private var profile: ProfileCatalog.Profile = ProfileCatalog.defaultProfile()

    // 0 主页, 1 画像, 2 作用域, 3 设置, 4 使用引导, 5 添加作用域
    private var page by mutableStateOf(0)
    private var frameworkText by mutableStateOf("正在连接框架…")
    private var frameworkNameShort by mutableStateOf("")
    private var frameworkApi by mutableStateOf(0)
    private var scopeText by mutableStateOf("作用域：检测中…")
    private var scopeList by mutableStateOf<List<String>?>(null)
    private var selfText by mutableStateOf("自检注入：检测中…")
    private var selfOk by mutableStateOf(false)
    private var selfScoped by mutableStateOf(false)
    private var scopeHint by mutableStateOf("")
    private var frameworkOk by mutableStateOf(false)
    private var targetCount by mutableStateOf(0)
    private var exitSummary by mutableStateOf("未检测")
    private var exitReadings by mutableStateOf<List<ExitReading>>(emptyList())
    private var signalReports by mutableStateOf<List<JSONObject>>(emptyList())

    // Per-app detail page currently open ("<userId>:<pkg>"), or
    // null for the app list.
    private var detailAppKey by mutableStateOf<String?>(null)

    private var presetIndex by mutableStateOf(0)
    private var customSelected by mutableStateOf(false)
    private var latText by mutableStateOf("")
    private var lngText by mutableStateOf("")
    private var tzIndex by mutableStateOf(0)
    private var carrierIndex by mutableStateOf(0)
    private var deviceIndex by mutableStateOf(0)
    private var warningText by mutableStateOf("")
    private var saveText by mutableStateOf("")
    private val switchStates = mutableStateMapOf<String, Boolean>()

    // Per-app profile assignments: "<userId>:<pkg>" -> preset id.
    // Missing entry = follow the default profile.
    private val appProfiles = mutableStateMapOf<String, String>()

    private var echoText by mutableStateOf(DEFAULT_IP_ECHO_URL)
    private var geoText by mutableStateOf(DEFAULT_IP_GEO_URL)
    private var exitHint by mutableStateOf("")
    private var ipCheckEnabled by mutableStateOf(true)
    private var summaryText by mutableStateOf("尚未运行")
    private var summaryFails by mutableStateOf(-1)
    private var overview by mutableStateOf<List<OverviewItem>>(emptyList())
    private var checking by mutableStateOf(false)
    private val expandedItems = mutableStateMapOf<String, Boolean>()

    private var darkModeIndex by mutableStateOf(0)
    private var hideIcon by mutableStateOf(false)
    private var updateText by mutableStateOf("尚未检查")
    private var updateUrl by mutableStateOf("")
    private var checkingUpdate by mutableStateOf(false)

    private var pickerQuery by mutableStateOf("")
    private var pickerApps by mutableStateOf<List<AppEntry>>(emptyList())
    private var pickerLoaded by mutableStateOf(false)

    private var pendingSelfCheck = false
    private var pendingExitCheck = false
    private var pendingReqScope = false
    private var pendingRmScope = false

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { runSelfCheck() }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        darkModeIndex = getSharedPreferences(UI_PREFS, MODE_PRIVATE)
            .getInt(KEY_DARK_MODE, 0)
        hideIcon = isLauncherHidden()
        handleIntentExtras(intent, first = true)
        XposedServiceHelper.registerListener(object :
            XposedServiceHelper.OnServiceListener {
            override fun onServiceBind(s: XposedService) {
                boundService = s
                handleServiceBind(s)
            }

            override fun onServiceDied(s: XposedService) {
                boundService = null
                frameworkOk = false
                frameworkText = "框架服务已断开"
            }
        })
        // Config changes recreate the activity while the service
        // stays bound to the process; reuse it so the status does
        // not stick at "connecting".
        boundService?.let { handleServiceBind(it) }
        setContent { App() }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntentExtras(intent, first = false)
        boundService?.let { handleServiceBind(it) }
    }

    private fun handleIntentExtras(intent: Intent?, first: Boolean) {
        if (intent == null) return
        when (intent.getStringExtra("musemask_page")) {
            "home", "selfcheck" -> page = 0
            "profile" -> page = 1
            "scope" -> page = 2
            "settings", "about" -> page = 3
            "guide" -> page = 4
        }
        if (intent.getBooleanExtra("musemask_selfcheck", false)) {
            pendingSelfCheck = true
            page = 0
        }
        if (intent.getBooleanExtra("musemask_exitcheck", false)) {
            pendingExitCheck = true
            page = 0
        }
        if (intent.getBooleanExtra("musemask_reqscope", false)) {
            pendingReqScope = true
        }
        if (intent.getBooleanExtra("musemask_rmscope", false)) {
            pendingRmScope = true
        }
        if (first) {
            intent.getStringExtra("musemask_echo_url")?.let { echoText = it }
            intent.getStringExtra("musemask_geo_url")?.let { geoText = it }
        }
    }

    // Per-install channel secrets: the token authenticates the
    // EXIT_CHECK nudge and EXIT_READING reports between the
    // settings app and hooked processes; the probe key is the
    // randomised self-check marker name. Generated once, stored
    // in remote prefs (module side) and mirrored into local
    // prefs for ExitReadingReceiver.
    private fun ensureChannelSecrets(): String {
        val p = prefs ?: return ""
        var token = p.getString(KEY_CHANNEL_TOKEN, "") ?: ""
        val editor = p.edit()
        var dirty = false
        if (token.isEmpty()) {
            token = randomHex(16)
            editor.putString(KEY_CHANNEL_TOKEN, token)
            dirty = true
        }
        if ((p.getString(KEY_PROBE_KEY, "") ?: "").isEmpty()) {
            editor.putString(KEY_PROBE_KEY, "musemask.probe." + randomHex(4))
            dirty = true
        }
        if (dirty) editor.apply()
        getSharedPreferences(ExitReadingReceiver.CHANNEL_PREFS, MODE_PRIVATE)
            .edit().putString(ExitReadingReceiver.KEY_CHANNEL_TOKEN, token)
            .apply()
        return token
    }

    private fun randomHex(bytes: Int): String {
        val buf = ByteArray(bytes)
        java.security.SecureRandom().nextBytes(buf)
        return buf.joinToString("") { "%02x".format(it) }
    }

    private fun handleServiceBind(s: XposedService) {
        service = s
        prefs = s.getRemotePreferences(PREFS)
        ensureChannelSecrets()
        frameworkOk = true
        frameworkNameShort = s.frameworkName
        frameworkApi = s.apiVersion
        frameworkText = s.frameworkName + " " + s.frameworkVersion +
                "（API " + s.apiVersion + "）"
        loadFromPrefs()
        refreshScopeStatus()
        applyIntentPreset()
        if (pendingReqScope) {
            pendingReqScope = false
            requestScopeSelf()
        }
        if (pendingRmScope) {
            pendingRmScope = false
            removeScopeSelf()
        }
        if (pendingExitCheck && !intentExitCheckDone) {
            intentExitCheckDone = true
            pendingExitCheck = false
            intent?.getStringExtra("musemask_echo_url")?.let { echoText = it }
            intent?.getStringExtra("musemask_geo_url")?.let { geoText = it }
            requestExitCheck()
            runSelfCheck()
        } else if (pendingSelfCheck) {
            pendingSelfCheck = false
            runSelfCheck()
        } else if (page == 0) {
            // Opening the self-check page: nudge scoped apps to
            // re-measure their exit IP now, while this process
            // is alive to receive the broadcasts.
            requestExitCheck()
            runSelfCheck()
        }
    }

    // ---------------- profile / prefs ----------------

    private fun loadFromPrefs() {
        val p = prefs ?: return
        profile = ProfileCatalog.fromJsonString(p.getString(KEY_PROFILE, null))
        // Per-app assignments; first run after the upgrade
        // migrates the seed map (Claude and dual-open Muse stay
        // on the US profile) so the hook stops using its
        // built-in pre-migration fallback.
        val rawAppProfiles = p.getString(KEY_APP_PROFILES, null)
        val parsed = ProfileCatalog.parseAppProfiles(rawAppProfiles)
        appProfiles.clear()
        if (parsed == null) {
            val seed = ProfileCatalog.seedAppProfiles()
            appProfiles.putAll(seed)
            p.edit().putString(
                KEY_APP_PROFILES, ProfileCatalog.appProfilesToJson(seed)
            ).apply()
            Log.i(TAG, "app profiles migrated seed=" + seed.size)
        } else {
            appProfiles.putAll(parsed)
        }
        echoText = p.getString(KEY_IP_ECHO_URL, DEFAULT_IP_ECHO_URL)
            ?: DEFAULT_IP_ECHO_URL
        geoText = p.getString(KEY_IP_GEO_URL, DEFAULT_IP_GEO_URL)
            ?: DEFAULT_IP_GEO_URL
        ipCheckEnabled = p.getBoolean(KEY_IP_CHECK_ENABLED, true)
        for (key in SWITCH_KEYS) switchStates[key] = p.getBoolean(key, true)
        fillProfileUi()
        updateWarnings()
    }

    private fun fillProfileUi() {
        presetIndex = ProfileCatalog.PRESETS.indexOfFirst { it.id == profile.id }
            .coerceAtLeast(0)
        val preset = ProfileCatalog.presetById(profile.id)
        customSelected = preset == null ||
                kotlin.math.abs(profile.lat - preset.lat) > 0.001 ||
                kotlin.math.abs(profile.lng - preset.lng) > 0.001 ||
                profile.tzId != preset.tzId ||
                profile.carrier.mccMnc() != preset.carrier.mccMnc()
        latText = profile.lat.toString()
        lngText = profile.lng.toString()
        tzIndex = timezoneOptions().indexOf(profile.tzId).coerceAtLeast(0)
        carrierIndex = ProfileCatalog.CARRIERS.indexOfFirst {
            it.mccMnc() == profile.carrier.mccMnc()
        }.coerceAtLeast(0)
        deviceIndex = ProfileCatalog.DEVICES.indexOfFirst {
            it.id == profile.devicePresetId
        }.coerceAtLeast(0)
    }

    private fun timezoneOptions(): List<String> =
        ProfileCatalog.PRESETS.map { it.tzId }.distinct()

    private fun readUiProfile(): ProfileCatalog.Profile? {
        val p = profile.copy()
        try {
            p.lat = clamp(latText.trim().toDouble(), -90.0, 90.0)
            p.lng = clamp(lngText.trim().toDouble(), -180.0, 180.0)
        } catch (t: Throwable) {
            saveText = "坐标格式不对：纬度 -90~90，经度 -180~180"
            return null
        }
        p.tzId = timezoneOptions().getOrElse(tzIndex) { p.tzId }
        ProfileCatalog.CARRIERS.getOrNull(carrierIndex)?.let { p.carrier = it }
        ProfileCatalog.DEVICES.getOrNull(deviceIndex)?.let {
            p.devicePresetId = it.id
        }
        val preset = ProfileCatalog.presetById(p.id)
        if (preset != null && (kotlin.math.abs(p.lat - preset.lat) > 0.001
                || kotlin.math.abs(p.lng - preset.lng) > 0.001
                || p.tzId != preset.tzId
                || p.carrier.mccMnc() != preset.carrier.mccMnc())
        ) {
            p.label = preset.label + "（已修改）"
        }
        return p
    }

    private fun readUiProfileQuiet(): ProfileCatalog.Profile {
        val p = profile.copy()
        try {
            p.lat = clamp(latText.trim().toDouble(), -90.0, 90.0)
            p.lng = clamp(lngText.trim().toDouble(), -180.0, 180.0)
        } catch (t: Throwable) {
        }
        p.tzId = timezoneOptions().getOrElse(tzIndex) { p.tzId }
        ProfileCatalog.CARRIERS.getOrNull(carrierIndex)?.let { p.carrier = it }
        return p
    }

    private fun saveProfile() {
        val prefsRef = prefs
        if (prefsRef == null) {
            saveText = "框架未连接，暂时存不了"
            return
        }
        val p = readUiProfile() ?: return
        profile = p
        prefsRef.edit()
            .putString(KEY_PROFILE, p.toJsonString())
            .putString(KEY_IP_ECHO_URL, echoText.trim())
            .putString(KEY_IP_GEO_URL, geoText.trim())
            .apply()
        updateWarnings()
        saveText = "已保存。重启目标应用后生效。"
        Log.i(
            TAG, "profile saved id=" + p.id + " lat=" + p.lat + " lng=" + p.lng
                    + " tz=" + p.tzId + " carrier=" + p.carrier.mccMnc()
                    + " device=" + p.devicePresetId
        )
    }

    private fun updateWarnings() {
        val p = readUiProfileQuiet()
        val warns = ArrayList<String>()
        val diff = ProfileCatalog.tzLongitudeDiffHours(p)
        if (diff > 2.5) {
            warns.add(
                "时区与坐标经度偏差约 " + String.format(Locale.US, "%.1f", diff)
                        + " 小时，可能显得不自然"
            )
        }
        if (p.carrier.country != p.country) {
            warns.add(
                "运营商国家 (" + p.carrier.country.uppercase(Locale.US)
                        + ") 与画像国家 (" + p.country.uppercase(Locale.US) + ") 不一致"
            )
        }
        val preset = ProfileCatalog.presetById(p.id)
        if (preset != null && (kotlin.math.abs(p.lat - preset.lat) > 5
                || kotlin.math.abs(p.lng - preset.lng) > 5)
        ) {
            warns.add("坐标已明显偏离预设地区，请确认时区与运营商仍匹配")
        }
        warningText = if (warns.isEmpty()) "" else "⚠ " + warns.joinToString("；")
    }

    private fun applyIntentPreset() {
        val presetId = intent?.getStringExtra("musemask_preset") ?: return
        val np = ProfileCatalog.presetById(presetId) ?: return
        np.devicePresetId = profile.devicePresetId
        profile = np
        prefs?.edit()?.putString(KEY_PROFILE, np.toJsonString())?.apply()
        fillProfileUi()
        updateWarnings()
        Log.i(TAG, "intent preset applied id=" + np.id)
    }

    // ---------------- per-app profiles ----------------

    private fun effectiveProfile(
        userId: Int, pkg: String
    ): ProfileCatalog.Profile =
        ProfileCatalog.resolveProfile(profile, appProfiles, userId, pkg)

    /**
     * Whether a dual-open (clone) user 999 exists on this
     * device. The 999 row is only surfaced then; on a phone
     * without dual apps it would be a permanent dead row.
     * Any failure keeps the row (previous behaviour).
     */
    private fun hasDualUser(): Boolean = try {
        val um = getSystemService(UserManager::class.java)
        // UserHandle.getIdentifier() is hidden in the SDK stub;
        // read it reflectively, falling back to the stable
        // "UserHandle{<id>}" toString form.
        um?.userProfiles?.any { handle ->
            val id = try {
                handle.javaClass.getMethod("getIdentifier")
                    .invoke(handle) as? Int
            } catch (t: Throwable) {
                null
            } ?: handle.toString()
                .substringAfter('{').substringBefore('}')
                .toIntOrNull()
            id == 999
        } ?: true
    } catch (t: Throwable) {
        true
    }

    /** (userId, pkg) rows shown in the per-app list. */
    private fun appProfileEntries(): List<Pair<Int, String>> {
        val out = LinkedHashSet<Pair<Int, String>>()
        val dual = hasDualUser()
        val scope = scopeList
        if (scope != null) {
            for (pkg in scope) {
                if (pkg != packageName) out.add(0 to pkg)
            }
            // Dual-open Muse lives in user 999; the framework
            // scope list only names packages, so surface the
            // 999 row whenever Muse is scoped and a dual-open
            // user actually exists.
            if (dual && scope.contains("com.facebook.aura")) {
                out.add(999 to "com.facebook.aura")
            }
        } else {
            // No framework scope list: fall back to apps that
            // have reported readings.
            val reported = (exitReadings.map { it.pkg } +
                    signalReports.map { it.optString("pkg", "") })
                .filter { it.isNotEmpty() && it != packageName }
                .distinct()
            for (pkg in reported) out.add(0 to pkg)
        }
        for (key in appProfiles.keys) {
            val sep = key.indexOf(':')
            if (sep > 0) {
                val uid = key.substring(0, sep).toIntOrNull()
                if (uid != null && (uid != 999 || dual)) {
                    out.add(uid to key.substring(sep + 1))
                }
            }
        }
        return out.sortedWith(
            compareBy({ appLabel(it.second) }, { it.first })
        )
    }

    /**
     * One check row on an app's detail page. Three states, the
     * same calibre as the list dot and the self overview:
     * 0 = matches the profile, 1 = contradicts it, 2 = unknown
     * (no reading yet, stale, or the app lacks the permission).
     * Unknown never counts as an abnormality.
     */
    private class AppCheck(
        val title: String,
        val state: Int,
        val detail: String,
    )

    /**
     * Per-app checks: the app's latest signal report and exit
     * reading against its effective profile. Empty when the
     * app has not reported anything yet.
     */
    private fun appChecks(userId: Int, pkg: String): List<AppCheck> {
        val rep = signalReports.firstOrNull {
            it.optString("pkg", "") == pkg &&
                    it.optInt("userId", 0) == userId
        }
        val exit = exitReadings.firstOrNull {
            it.pkg == pkg && it.userId == userId
        }
        if (rep == null && exit == null) return emptyList()
        val eff = effectiveProfile(userId, pkg)
        val out = ArrayList<AppCheck>()
        fun fmt(v: Double) = String.format(Locale.US, "%.5f", v)

        // 注入状态
        if (rep == null) {
            out.add(AppCheck("注入状态", 2,
                "暂无信号上报，打开该应用后自动上报"))
        } else {
            val hooked = rep.optBoolean("hooked")
            out.add(AppCheck("注入状态", if (hooked) 0 else 1,
                if (hooked) "模块已注入该应用进程"
                else "模块未注入，读到的是真实信号"))
        }

        // 定位
        if (rep != null) {
            if (!rep.optBoolean("hasLoc")) {
                out.add(AppCheck("定位", 2,
                    "无定位读数（该应用可能未获定位权限）"))
            } else {
                val lat = rep.optDouble("lat")
                val lng = rep.optDouble("lng")
                val dLat = Math.abs(lat - eff.lat)
                val dLng = Math.abs(lng - eff.lng)
                // Drift radius is ~12 m; 0.005 deg (~500 m)
                // leaves generous room while still catching a
                // wrong-city reading.
                val ok = dLat < 0.005 && dLng < 0.005
                out.add(AppCheck("定位", if (ok) 0 else 1,
                    "读数 " + fmt(lat) + ", " + fmt(lng) +
                            if (ok) "，与画像一致"
                            else "，期望 " + fmt(eff.lat) + ", " +
                                    fmt(eff.lng) + "（" + eff.label + "）"))
            }

            // 时区
            val tz = rep.optString("tzId", "")
            out.add(AppCheck("时区",
                when {
                    tz.isEmpty() -> 2
                    tz == eff.tzId -> 0
                    else -> 1
                },
                "读数 " + tz.ifEmpty { "（空）" } +
                        if (tz == eff.tzId) "，与画像一致"
                        else "，期望 " + eff.tzId))

            // 语言
            val loc = rep.optString("localeTag", "")
            out.add(AppCheck("语言",
                when {
                    loc.isEmpty() -> 2
                    loc == eff.languageTag -> 0
                    else -> 1
                },
                "读数 " + loc.ifEmpty { "（空）" } +
                        if (loc == eff.languageTag) "，与画像一致"
                        else "，期望 " + eff.languageTag))

            // 运营商
            val op = rep.optString("simOperator", "")
            val opName = rep.optString("simOperatorName", "")
            val wantOp = eff.carrier.mccMnc()
            out.add(AppCheck("运营商",
                when {
                    op.isEmpty() -> 2
                    op == wantOp -> 0
                    else -> 1
                },
                "读数 " + opName + " " + op +
                        if (op == wantOp) "，与画像一致"
                        else "，期望 " + eff.carrier.name + " " + wantOp))

            // 机型指纹
            val model = rep.optString("model", "")
            val dev = eff.device()
            val modelOk = model == dev.model &&
                    rep.optString("fingerprint", "") == dev.fingerprint
            out.add(AppCheck("机型指纹",
                when {
                    model.isEmpty() -> 2
                    modelOk -> 0
                    else -> 1
                },
                "读数 " + model.ifEmpty { "（空）" } +
                        if (modelOk) "，与画像机型一致"
                        else "，期望 " + dev.model))
        }

        // 出口 IP（该应用进程内实测）。Freshness gates the
        // verdict the same way as the overview: a stale or
        // failed reading is unknown, never a contradiction.
        val wantCountry = eff.country.uppercase(Locale.US)
        when {
            exit == null -> out.add(AppCheck("出口 IP", 2,
                "未检测，打开该应用后自动检测"))
            exit.state != 0 -> out.add(AppCheck("出口 IP", 2,
                exit.note + "，点「请求刷新出口」重试"))
            else -> {
                val countryOk = exit.country == wantCountry
                out.add(AppCheck("出口 IP", if (countryOk) 0 else 1,
                    exit.ip + " · " + exit.country + " · " +
                            relTime(exit.ts) + "检测" +
                            if (countryOk) "，与画像国家一致"
                            else "，画像国家为 " + wantCountry +
                                    "，出口与画像不一致"))
            }
        }

        // 信号新鲜度
        if (rep != null) {
            val ts = rep.optLong("ts", 0)
            val fresh = System.currentTimeMillis() - ts <
                    EXIT_READING_MAX_AGE_MS
            out.add(AppCheck("信号新鲜度", if (fresh) 0 else 2,
                relTime(ts) + "上报" +
                        if (fresh) "" else "，读数已过期，打开该应用刷新"))
        }
        return out
    }

    @Composable
    private fun StatusDot(color: Color) {
        Box(
            modifier = Modifier
                .size(10.dp)
                .background(color, CircleShape)
        )
    }

    @Composable
    private fun AppDetailPage(
        key: String, modifier: Modifier, padding: PaddingValues
    ) {
        val sep = key.indexOf(':')
        val userId = key.substring(0, sep).toIntOrNull() ?: 0
        val pkg = key.substring(sep + 1)
        val eff = effectiveProfile(userId, pkg)
        val checks = appChecks(userId, pkg)
        val bad = checks.count { it.state == 1 }
        val unk = checks.count { it.state == 2 }
        LazyColumn(
            modifier = modifier.padding(horizontal = 12.dp),
            contentPadding = padding,
        ) {
            item {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(
                        start = 4.dp, top = 8.dp, bottom = 4.dp
                    ),
                ) {
                    AppIcon(pkg)
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text(
                            text = appLabel(pkg) +
                                    if (userId == 999) " · 双开" else "",
                            fontSize = 18.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "画像：" + eff.label + " · " +
                                    when {
                                        checks.isEmpty() -> "暂无读数"
                                        bad > 0 -> bad.toString() + " 项异常"
                                        unk > 0 -> unk.toString() + " 项待确认"
                                        else -> "全部正常"
                                    },
                            fontSize = 13.sp,
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = { detailAppKey = null },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(text = "返回应用列表") }
                Spacer(Modifier.height(12.dp))
            }
            item {
                SectionTitle(text = "检查项")
                Card {
                    if (checks.isEmpty()) {
                        BasicComponent(
                            title = "暂无读数",
                            summary = "打开该应用几秒钟后回来点「刷新读数」",
                        )
                    }
                    checks.forEachIndexed { index, check ->
                        if (index > 0) RowDivider()
                        BasicComponent(
                            title = check.title,
                            summary = check.detail,
                            startAction = {
                                Box(
                                    modifier = Modifier.padding(end = 12.dp)
                                ) {
                                    StatusDot(
                                        when (check.state) {
                                            0 -> GREEN
                                            1 -> RED
                                            else -> DOT_GRAY
                                        }
                                    )
                                }
                            },
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(
                        onClick = { requestExitCheck() },
                        modifier = Modifier.weight(1f),
                    ) { Text(text = "请求刷新出口") }
                    Button(
                        onClick = { runSelfCheck() },
                        colors = ButtonDefaults.buttonColorsPrimary(),
                        modifier = Modifier.weight(1f),
                    ) { Text(text = if (checking) "读取中…" else "刷新读数") }
                }
                if (exitHint.isNotEmpty()) {
                    Text(
                        text = exitHint, fontSize = 13.sp,
                        modifier = Modifier.padding(
                            start = 16.dp, top = 10.dp, end = 8.dp
                        ),
                    )
                }
            }
        }
    }

    private fun setAppProfile(userId: Int, pkg: String, presetId: String?) {
        val key = ProfileCatalog.appProfileKey(userId, pkg)
        if (presetId == null) appProfiles.remove(key)
        else appProfiles[key] = presetId
        prefs?.edit()?.putString(
            KEY_APP_PROFILES,
            ProfileCatalog.appProfilesToJson(HashMap(appProfiles))
        )?.apply()
        Log.i(TAG, "app profile set key=" + key + " preset=" + presetId)
    }

    // ---------------- scope / self-injection status ----------------

    private fun readScope(): List<String>? {
        val s = service ?: return null
        return try {
            s.scope
        } catch (t: Throwable) {
            null
        }
    }

    private fun refreshScopeStatus() {
        val scope = readScope()
        scopeList = scope
        signalReports = readSignalReports()
        exitReadings = readExitReadings()
        if (scope == null) {
            scopeText = "框架未提供列表，请在框架里确认已勾选目标应用"
            selfScoped = false
            targetCount = 0
            exitSummary = "未检测"
            refreshSelfStatus()
            return
        }
        val targets = scope.filter { it != packageName }
        targetCount = targets.size
        scopeText = if (targets.isEmpty()) {
            "尚未勾选任何目标应用，请到框架里勾选要伪装的应用"
        } else {
            targets.size.toString() + " 个：" +
                    targets.joinToString("、") { appLabel(it) }
        }
        val primaryExit = exitReadings
            .filter {
                it.pkg != packageName && it.pkg != PROBE_PKG &&
                        targets.contains(it.pkg)
            }
            .firstOrNull { it.state == 0 }
        exitSummary = if (primaryExit != null) {
            countryZh(primaryExit.country) + " · " + relTime(primaryExit.ts) +
                    "（" + appLabel(primaryExit.pkg) + "）"
        } else {
            "未检测"
        }
        selfScoped = scope.contains(packageName)
        refreshSelfStatus()
        Log.i(TAG, "scope=$scope selfScoped=$selfScoped selfHooked=" +
                selfHooked())
    }

    // The module injects into this process through its own
    // classloader, so the module-side static probe key is not
    // visible here; read the key from remote prefs (this app
    // generated it) and probe with it directly.
    private fun selfHooked(): Boolean {
        val key = try {
            prefs?.getString(KEY_PROBE_KEY, "") ?: ""
        } catch (t: Throwable) {
            ""
        }
        // Also seed this process copy's static so collect()'s
        // report.hooked reads correctly.
        if (key.isNotEmpty()) SignalCollector.setProbeKey(key)
        return SignalCollector.isHooked(key)
    }

    private fun refreshSelfStatus() {
        when {
            selfHooked() -> {
                selfText = "已注入自身进程，本机现读即目标应用会读到的伪装值"
                selfOk = true
            }
            selfScoped -> {
                selfText = "已勾选自身作用域，重启本应用后本机现读生效"
                selfOk = false
            }
            else -> {
                selfText = "未注入自身进程：勾选 musemask 自身作用域后，" +
                        "「Muse 伪装（自身）」详情才能现读伪装值（不需要另装任何应用）"
                selfOk = false
            }
        }
    }

    private fun requestScopeSelf() {
        val s = service
        if (s == null) {
            scopeHint = "框架未连接，请到框架里手动勾选 musemask 自身"
            return
        }
        requestScopePackages(listOf(packageName), self = true)
    }

    private fun requestScopePackages(pkgs: List<String>, self: Boolean) {
        val s = service
        if (s == null) {
            scopeHint = "框架未连接，请到框架里手动勾选"
            return
        }
        try {
            s.requestScope(
                pkgs,
                object : XposedService.OnScopeEventListener {
                    override fun onScopeRequestApproved(
                        approved: MutableList<String>
                    ) {
                        scopeHint = if (self) {
                            "已勾选自身作用域，重启本应用后本机现读生效"
                        } else {
                            "已加入作用域，重启该应用后伪装生效"
                        }
                        Log.i(TAG, "scope request approved: $approved")
                        refreshScopeStatus()
                    }

                    override fun onScopeRequestFailed(reason: String) {
                        scopeHint = "请求未通过（$reason），" +
                                "请到框架里手动勾选"
                        Log.i(TAG, "scope request failed: $reason")
                        refreshScopeStatus()
                    }
                }
            )
            scopeHint = "已向框架请求勾选作用域…"
        } catch (t: Throwable) {
            scopeHint = "请求失败，请到框架里手动勾选"
            Log.i(TAG, "scope request error: $t")
        }
    }

    private fun removeScopeSelf() {
        val s = service ?: return
        try {
            s.removeScope(listOf(packageName))
            scopeHint = "已取消自身作用域（重启本应用后自身详情走目标进程上报）"
            Log.i(TAG, "scope removed self")
            refreshScopeStatus()
        } catch (t: Throwable) {
            Log.i(TAG, "scope remove error: $t")
        }
    }

    private fun removeScopePackage(pkg: String) {
        val s = service ?: return
        try {
            s.removeScope(listOf(pkg))
            scopeHint = "已将「" + appLabel(pkg) + "」移出作用域，重启该应用后不再伪装"
            Log.i(TAG, "scope removed $pkg")
            refreshScopeStatus()
        } catch (t: Throwable) {
            Log.i(TAG, "scope remove error: $t")
        }
    }

    /** Newest full-signal snapshots reported by target processes. */
    private fun readSignalReports(): List<JSONObject> {
        val local = getSharedPreferences(
            ExitReadingReceiver.LOCAL_PREFS, MODE_PRIVATE
        )
        val out = ArrayList<JSONObject>()
        for ((key, value) in local.all) {
            if (!key.startsWith("signal_report_") || value !is String) continue
            try {
                out.add(JSONObject(value))
            } catch (e: Exception) {
            }
        }
        out.sortByDescending { it.optLong("ts", 0) }
        return out
    }

    // ---------------- exit IP ----------------

    private class ExitReading {
        var pkg: String = ""
        var userId: Int = 0
        var ip: String = ""
        var country: String = ""
        var ts: Long = 0
        var state: Int = 2
        var note: String = "未检测"
    }

    private fun requestExitCheck() {
        val prefsRef = prefs
        if (prefsRef == null) {
            exitHint = "框架未连接，暂时请求不了。"
            return
        }
        if (!ipCheckEnabled) {
            exitHint = "出口 IP 检测已关闭，在设置页开启后再请求。"
            return
        }
        val ts = System.currentTimeMillis()
        val echo = echoText.trim()
        val geo = geoText.trim()
        val token = ensureChannelSecrets()
        prefsRef.edit()
            .putString(KEY_IP_ECHO_URL, echo)
            .putString(KEY_IP_GEO_URL, geo)
            .putLong(KEY_IP_REQUEST_TS, ts)
            .apply()
        // Long-lived target processes may hold a stale prefs
        // snapshot; also nudge each scoped app directly. The
        // nudge carries only the timestamp and the channel
        // token; endpoint URLs are read from remote prefs by
        // the receiving process, never from broadcast extras.
        try {
            readScope()?.forEach { pkg ->
                if (pkg == packageName) return@forEach
                val i = Intent("com.an.musemask.EXIT_CHECK")
                i.setPackage(pkg)
                i.putExtra("ts", ts)
                i.putExtra("token", token)
                sendBroadcast(i)
            }
        } catch (t: Throwable) {
        }
        exitHint = "已请求刷新出口。现在打开目标应用几秒钟，再回来点「刷新读数」。"
        Log.i(TAG, "exit check requested")
    }

    private fun readExitReadings(): List<ExitReading> {
        val prefsRef = prefs ?: return emptyList()
        val requestTs = prefsRef.getLong(KEY_IP_REQUEST_TS, 0)
        val local = getSharedPreferences(ExitReadingReceiver.LOCAL_PREFS, MODE_PRIVATE)
        val out = ArrayList<ExitReading>()
        for ((key, value) in local.all) {
            if (!key.startsWith("exit_reading_") || value !is String) continue
            val r = ExitReading()
            // Keys are exit_reading_<userId>:<pkg> (per-user, like
            // signal_report_); pre-v1.0.8 keys have no user prefix
            // and fall back to the userId inside the payload.
            val suffix = key.removePrefix("exit_reading_")
            val sep = suffix.indexOf(':')
            if (sep > 0) {
                r.userId = suffix.substring(0, sep).toIntOrNull() ?: 0
                r.pkg = suffix.substring(sep + 1)
            } else {
                r.pkg = suffix
            }
            try {
                val o = JSONObject(value)
                r.ip = o.optString("ip", "")
                r.country = o.optString("country", "").uppercase(Locale.US)
                r.ts = o.optLong("ts", 0)
                if (sep <= 0) r.userId = o.optInt("userId", 0)
            } catch (e: Exception) {
                r.note = "未检测（读数损坏）"
                out.add(r)
                continue
            }
            val whenText = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
                .format(Date(r.ts))
            when {
                requestTs == 0L -> r.note = "未检测（尚未请求刷新出口）"
                r.ts < requestTs -> r.note = "已过期（" + whenText + "，请打开该应用后重试）"
                System.currentTimeMillis() - r.ts > EXIT_READING_MAX_AGE_MS ->
                    r.note = "已过期（" + whenText + "）"
                r.ip.isEmpty() || r.country.isEmpty() ->
                    r.note = "未检测（" + whenText + " 查询失败）"
                else -> {
                    r.state = 0
                    r.note = whenText
                }
            }
            out.add(r)
        }
        out.sortByDescending { it.ts }
        return out
    }

    // ---------------- home overview (self-check folded in) ----------------

    private data class DetailRow(
        val label: String,
        val value: String,
        val state: Int, // 0 pass, 1 fail, 2 unknown
    )

    private data class OverviewItem(
        val label: String,
        val summary: String,
        val state: Int, // 0 pass, 1 fail, 2 unknown
        val source: String,
        val details: List<DetailRow>,
    )

    private var permAsked = false

    private fun runSelfCheck() {
        if (checking) return
        if (selfHooked()) {
            // Own process is injected: read live spoofed values
            // here. Location/phone permissions gate some rows.
            val missing = listOf(
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.READ_PHONE_STATE
            ).filter {
                checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED
            }
            if (missing.isNotEmpty() && !permAsked) {
                permAsked = true
                permissionLauncher.launch(missing.toTypedArray())
                return
            }
            checking = true
            summaryText = "正在本机现读…"
            summaryFails = -1
            SignalCollector.collect(this) { report ->
                runOnUiThread {
                    checking = false
                    buildOverview(report, SRC_SELF, null)
                    refreshScopeStatus()
                }
            }
        } else {
            // Not injected: never read real values here. Show
            // guidance plus the newest target-process snapshot.
            checking = true
            summaryText = "正在读取目标进程上报…"
            summaryFails = -1
            val scopeNow = readScope()
            val fb = readSignalReports()
                .filter { it.optBoolean("hooked") }
                .firstOrNull {
                    scopeNow == null ||
                            scopeNow.contains(it.optString("pkg", ""))
                }
            checking = false
            buildOverview(
                fb, if (fb != null) SRC_FALLBACK else SRC_NONE,
                fb?.optString("pkg")
            )
            refreshScopeStatus()
        }
    }

    /**
     * Builds the home page's ten overview rows. Each row's dot
     * is the consistency verdict for that signal (the checks the
     * old self-check page ran as separate rows are folded into
     * the matching signal's state and detail lines).
     */
    private fun buildOverview(
        report: JSONObject?,
        sourceKind: Int,
        fallbackPkg: String?
    ) {
        // Fallback snapshots come from a target process: judge
        // them against that app's effective profile, not the
        // default. Self readings always use the default.
        val p = if (sourceKind == SRC_FALLBACK && report != null) {
            effectiveProfile(
                report.optInt("userId", 0),
                report.optString("pkg", "")
            )
        } else profile
        val profileCountry = p.country.uppercase(Locale.US)
        val scopeNow = readScope()
        // Only scoped targets count: readings attributed to
        // packages outside the scope (e.g. packages merely
        // loaded into a hooked process) must not drive the
        // contradiction check.
        val exits = readExitReadings().filter {
            scopeNow == null || scopeNow.contains(it.pkg)
        }
        exitReadings = exits
        val signalSrc = when (sourceKind) {
            SRC_SELF -> "本机现读"
            SRC_FALLBACK -> "目标进程上报"
            else -> "画像配置"
        }
        val items = ArrayList<OverviewItem>()

        // ---- 定位 ----
        run {
            val details = ArrayList<DetailRow>()
            var summary: String
            var state: Int
            if (report == null) {
                summary = p.label + "（纬度 " +
                        String.format(Locale.US, "%.5f", p.lat) + "，经度 " +
                        String.format(Locale.US, "%.5f", p.lng) + "）"
                state = 2
                details.add(DetailRow("读数", "自检未注入，显示的是画像配置坐标", 2))
            } else if (!report.optBoolean("locGranted")) {
                summary = if (sourceKind == SRC_SELF) "本应用未获定位权限，请授予定位权限后重试"
                else "上报的目标应用未获定位权限"
                state = 2
            } else if (!report.optBoolean("hasLoc")) {
                summary = "暂无读数"
                state = 2
            } else {
                val lat = report.optDouble("lat")
                val lng = report.optDouble("lng")
                val dist = haversineKm(lat, lng, p.lat, p.lng)
                summary = p.label + "附近（纬度 " +
                        String.format(Locale.US, "%.5f", lat) + "，经度 " +
                        String.format(Locale.US, "%.5f", lng) + "）"
                state = if (dist < 1) 0 else 1
                details.add(
                    DetailRow(
                        "距画像点", String.format(Locale.US, "%.2f", dist) + " 公里",
                        state
                    )
                )
            }
            if (report != null) {
                val satsTotal = report.optInt("satsTotal", -1)
                details.add(
                    if (satsTotal < 0) DetailRow("卫星", "暂无读数", 2)
                    else DetailRow(
                        "卫星", satsTotal.toString() + " 颗，其中 " +
                                report.optInt("satsUsed", 0) + " 颗参与定位",
                        if (satsTotal > 0) 0 else 2
                    )
                )
            }
            items.add(OverviewItem("定位", summary, state, signalSrc, details))
        }

        // ---- 时区 ----
        run {
            val details = ArrayList<DetailRow>()
            val readTz = report?.optString("tzId", "") ?: ""
            val zone = report?.optString("zoneId", "") ?: ""
            val diffProfile = p.copy()
            if (readTz.isNotEmpty()) diffProfile.tzId = readTz
            val diff = ProfileCatalog.tzLongitudeDiffHours(diffProfile)
            val diffText = "与坐标经度偏差约 " +
                    String.format(Locale.US, "%.1f", diff) + " 小时" +
                    if (diff <= 2.5) "，在正常范围内" else "，时区与坐标对不上"
            val summary: String
            var state: Int
            if (report == null) {
                summary = tzZh(p.tzId) + "（" + p.tzId + "）"
                state = if (diff <= 2.5) 2 else 1
            } else {
                summary = tzZh(readTz) + "（" + readTz + "）"
                state = if (readTz == p.tzId && zone == p.tzId && diff <= 2.5) 0 else 1
                details.add(
                    DetailRow(
                        "时区标识（ZoneId）", tzZh(zone) + "（" + zone + "）",
                        if (zone == p.tzId) 0 else 1
                    )
                )
            }
            details.add(
                DetailRow("时区 vs 经度", diffText, if (diff <= 2.5) 0 else 1)
            )
            items.add(OverviewItem("时区", summary, state, signalSrc, details))
        }

        // ---- 语言 ----
        run {
            val loc = report?.optString("localeTag", "") ?: ""
            val summary: String
            val state: Int
            if (report == null) {
                summary = langZh(p.languageTag) + "（" + p.languageTag + "）"
                state = 2
            } else {
                summary = langZh(loc) + "（" + loc + "）"
                state = if (loc == p.languageTag) 0 else 1
            }
            items.add(OverviewItem("语言", summary, state, signalSrc, emptyList()))
        }

        // ---- 运营商 ----
        run {
            val details = ArrayList<DetailRow>()
            val summary: String
            var state: Int
            if (report == null) {
                summary = p.carrier.name + "（" + countryZh(p.carrier.country) +
                        "，MCC/MNC " + p.carrier.mccMnc() + "）"
                state = 2
                details.add(DetailRow("读数", "自检未注入，显示的是画像配置运营商", 2))
            } else {
                val op = report.optString("simOperator", "")
                val simCountry = report.optString("simCountryIso", "")
                    .uppercase(Locale.US)
                summary = report.optString("simOperatorName", "") + "（" +
                        countryZh(simCountry) + "，MCC/MNC " + op + "）"
                val opOk = p.carrier.mccMnc() == op
                val countryOk = simCountry == profileCountry
                state = when {
                    simCountry.isEmpty() -> 2
                    opOk && countryOk -> 0
                    else -> 1
                }
                details.add(
                    DetailRow(
                        "运营商 vs 画像国家",
                        when {
                            simCountry.isEmpty() -> "未检测"
                            countryOk -> "一致：运营商国家" + countryZh(simCountry)
                            else -> "不一致：运营商国家" + countryZh(simCountry) +
                                    "，画像国家" + countryZh(profileCountry)
                        },
                        when {
                            simCountry.isEmpty() -> 2
                            countryOk -> 0
                            else -> 1
                        }
                    )
                )
                val subs = report.optJSONArray("subs")
                val subsText = if (subs == null || subs.length() == 0) "无读数"
                else subs.length().toString() + " 条 · " +
                        subs.optJSONObject(0)?.optString("name", "") + "（" +
                        countryZh(subs.optJSONObject(0)?.optString("country", "") ?: "") + "）"
                val subsOk = subs != null && subs.length() == 1
                details.add(DetailRow("订阅列表", subsText, if (subsOk) 0 else 1))
                if (!subsOk && state == 0) state = 1
            }
            items.add(OverviewItem("运营商", summary, state, signalSrc, details))
        }

        // ---- 机型 ----
        run {
            val details = ArrayList<DetailRow>()
            val summary: String
            var state: Int
            if (report == null) {
                summary = p.device().label + " · 安全补丁 " +
                        patchZh(p.device().securityPatch)
                state = 2
            } else {
                val model = report.optString("model", "")
                val fingerprint = report.optString("fingerprint", "")
                val patch = report.optString("patch", "")
                val modelOk = model == p.device().model
                val fpOk = fingerprint == p.device().fingerprint
                val patchOk = patch == p.device().securityPatch
                summary = p.device().label + " · 安全补丁 " + patchZh(patch)
                state = if (modelOk && fpOk && patchOk) 0 else 1
                details.add(
                    DetailRow(
                        "系统指纹",
                        (if (fpOk) "与机型预设一致" else "与机型预设不一致") +
                                "（" + fingerprint + "）",
                        if (fpOk) 0 else 1
                    )
                )
                details.add(
                    DetailRow(
                        "安全补丁", patchZh(patch) + "（" + patch + "）",
                        if (patchOk) 0 else 1
                    )
                )
            }
            items.add(OverviewItem("机型", summary, state, signalSrc, details))
        }

        // ---- Wi-Fi ----
        run {
            val details = ArrayList<DetailRow>()
            val summary: String
            var state: Int
            if (report == null) {
                summary = "已连接「" + p.wifiSsid + "」"
                state = 2
            } else {
                val ssid = report.optString("wifiSsid", "")
                summary = "已连接「" + ssid + "」，信号 " +
                        report.optInt("wifiRssi", 0) + " dBm"
                state = if (ssid == p.wifiSsid) 0 else 1
                val scanCount = report.optInt("scanCount", -1)
                details.add(
                    DetailRow(
                        "附近 Wi-Fi",
                        if (scanCount < 0) "无读数" else "可见 " + scanCount + " 个网络",
                        if (scanCount >= 2) 0 else 2
                    )
                )
            }
            items.add(OverviewItem("Wi-Fi", summary, state, signalSrc, details))
        }

        // ---- 基站 ----
        run {
            val summary: String
            val state: Int
            if (report == null) {
                summary = p.carrier.name + " 基站（" + countryZh(p.carrier.country) + "）"
                state = 2
            } else {
                val cellsCount = report.optInt("cellsCount", -1)
                val rat = report.optString("cellRat", "")
                val cellMccMnc = report.optString("cellMccMnc", "")
                summary = when {
                    cellsCount < 0 -> "无读数"
                    rat == "LTE" -> cellsCount.toString() +
                            " 个基站信号 · 主基站 4G（LTE），运营商 " +
                            p.carrier.name + "（" + countryZh(p.carrier.country) +
                            "，ci=" + report.optLong("cellCi", 0) +
                            "，tac=" + report.optInt("cellTac", 0) + "）"
                    rat == "NR" -> cellsCount.toString() +
                            " 个基站信号 · 主基站 5G（NR，nci=" +
                            report.optLong("cellCi", 0) +
                            "，tac=" + report.optInt("cellTac", 0) + "）"
                    else -> cellsCount.toString() + " 个基站信号"
                }
                state = when {
                    cellsCount <= 0 -> 2
                    cellMccMnc == p.carrier.mccMnc() -> 0
                    else -> 1
                }
            }
            items.add(OverviewItem("基站", summary, state, signalSrc, emptyList()))
        }

        // ---- VPN 痕迹 ----
        run {
            val details = ArrayList<DetailRow>()
            val summary: String
            var state: Int
            if (report == null) {
                summary = "未检测（自检未注入）"
                state = 2
            } else {
                val vpn = report.optBoolean("vpnTransport")
                val ifaces = ArrayList<String>()
                report.optJSONArray("interfaces")?.let { arr ->
                    for (i in 0 until arr.length()) ifaces.add(arr.optString(i))
                }
                val hasTun = ifaces.any { it.contains("tun") }
                val proxy = report.optBoolean("proxyPresent")
                val clean = !vpn && !hasTun && !proxy
                summary = if (clean) "未发现 VPN 痕迹" else "发现 VPN 痕迹"
                state = if (clean) 0 else 1
                details.add(
                    DetailRow(
                        "网络接口",
                        (if (hasTun) "发现 VPN 网卡" else "未发现 VPN 网卡") +
                                "（" + ifaces.joinToString("、") + "）",
                        if (hasTun) 1 else 0
                    )
                )
                details.add(
                    DetailRow(
                        "系统代理", if (proxy) "发现系统代理" else "未发现系统代理",
                        if (proxy) 1 else 0
                    )
                )
            }
            items.add(OverviewItem("VPN 痕迹", summary, state, signalSrc, details))
        }

        // ---- Widevine ----
        run {
            val level = report?.optString("widevine", "") ?: ""
            val summary: String
            val state: Int
            if (report == null) {
                summary = "未检测（自检未注入）"
                state = 2
            } else {
                summary = level + if (level == "L1") "（最高等级）" else ""
                state = if (level == "L1") 0 else 1
            }
            items.add(
                OverviewItem("Widevine 安全等级", summary, state, signalSrc, emptyList())
            )
        }

        // ---- 出口 IP ----
        run {
            val details = ArrayList<DetailRow>()
            val summary: String
            var state: Int
            var source = "目标进程上报"
            if (!ipCheckEnabled) {
                summary = "出口 IP 检测已关闭"
                state = 2
                details.add(DetailRow("开关", "在设置页开启「出口 IP 检测」后可请求刷新", 2))
            } else {
                // The dev probe package's own exit route is a test
                // artifact, so real targets win when one has a
                // fresh reading. The primary reading must come
                // from an app whose effective profile is this
                // profile's country: judging Claude's US exit
                // against the HK default would be a false
                // contradiction.
                val primary = exits.filter {
                    it.pkg != packageName && it.pkg != PROBE_PKG &&
                            effectiveProfile(it.userId, it.pkg).country
                                .uppercase(Locale.US) == profileCountry
                }.firstOrNull { it.state == 0 }
                    ?: exits.firstOrNull {
                        it.state == 0 && effectiveProfile(it.userId, it.pkg)
                            .country.uppercase(Locale.US) == profileCountry
                    }
                if (primary == null) {
                    summary = if (exits.isEmpty()) "未检测（目标应用尚未完成出口检测）"
                    else "暂无与画像同国的应用出口读数"
                    state = 2
                } else {
                    val match = primary.country == profileCountry
                    summary = countryZh(primary.country) + " · " + primary.ip +
                            " · " + relTime(primary.ts) + "上报（" +
                            appLabel(primary.pkg) + "）"
                    state = if (match) 0 else 1
                    source = "目标进程上报 · " + appLabel(primary.pkg) + " " +
                            relTime(primary.ts) + "上报"
                    var contra = (if (match) "一致" else "不一致") + "：出口" +
                            countryZh(primary.country) + "，画像" +
                            countryZh(profileCountry)
                    if (!match) {
                        val preset = ProfileCatalog.PRESETS.firstOrNull {
                            it.country.equals(primary.country, ignoreCase = true)
                        }
                        contra += if (preset != null) {
                            "，建议切换到「" + preset.label + "」预设"
                        } else {
                            "，建议切换到" + countryZh(primary.country) +
                                    "对应国家的预设或手动调整画像"
                        }
                    }
                    details.add(
                        DetailRow(
                            "出口国家 vs 画像国家", contra,
                            if (match) 0 else 1
                        )
                    )
                }
                for (r in exits) {
                    // Each app's exit is judged against its own
                    // effective profile, not the default.
                    val ownCountry = effectiveProfile(r.userId, r.pkg)
                        .country.uppercase(Locale.US)
                    details.add(
                        DetailRow(
                            appLabel(r.pkg),
                            if (r.state == 0) countryZh(r.country) + " · " + r.ip +
                                    " · " + relTime(r.ts) + "上报" +
                                    if (r.country == ownCountry) "，与该应用画像一致"
                                    else "，该应用画像国家为" +
                                            countryZh(ownCountry)
                            else r.note,
                            if (r.state == 0) {
                                if (r.country == ownCountry) 0 else 1
                            } else r.state
                        )
                    )
                }
                if (exits.isEmpty()) {
                    details.add(
                        DetailRow(
                            "读数", "暂无读数：点「请求刷新出口」后打开目标应用", 2
                        )
                    )
                }
            }
            items.add(OverviewItem("出口 IP", summary, state, source, details))
        }

        overview = items
        val fails = items.count { it.state == 1 }
        summaryFails = when (sourceKind) {
            SRC_NONE -> if (fails > 0) fails else -2
            else -> fails
        }
        summaryText = when (sourceKind) {
            SRC_SELF -> if (fails == 0) "一致性检查：未发现矛盾项"
            else "一致性检查：" + fails + " 项不一致，请看「Muse 伪装（自身）」详情"
            SRC_FALLBACK -> if (fails == 0) {
                "一致性检查（目标进程上报）：未发现矛盾项"
            } else {
                "一致性检查（目标进程上报）：" + fails + " 项不一致，请看「Muse 伪装（自身）」详情"
            }
            else -> if (fails > 0) "一致性检查：" + fails + " 项不一致，请看「Muse 伪装（自身）」详情"
            else "自检未注入，本地信号未检测（显示画像配置）"
        }
        val log = StringBuilder("selfcheck profile=" + p.id + "\n")
        for (item in items) {
            log.append(item.label).append('=').append(item.summary)
                .append(" state=").append(item.state).append('\n')
            for (d in item.details) {
                log.append("  ").append(d.label).append('=').append(d.value)
                    .append(" state=").append(d.state).append('\n')
            }
        }
        Log.i(TAG, log.toString())
    }

    // ---------------- app settings helpers ----------------

    private fun isLauncherHidden(): Boolean {
        val state = packageManager.getComponentEnabledSetting(
            ComponentName(this, LAUNCHER_ALIAS)
        )
        return state == PackageManager.COMPONENT_ENABLED_STATE_DISABLED ||
                state == PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER
    }

    private fun setLauncherHidden(hidden: Boolean) {
        hideIcon = hidden
        try {
            packageManager.setComponentEnabledSetting(
                ComponentName(this, LAUNCHER_ALIAS),
                if (hidden) PackageManager.COMPONENT_ENABLED_STATE_DISABLED
                else PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                PackageManager.DONT_KILL_APP
            )
            Log.i(TAG, "launcher icon hidden=$hidden")
        } catch (t: Throwable) {
            Log.i(TAG, "launcher icon toggle failed: $t")
        }
    }

    private fun checkForUpdate() {
        if (checkingUpdate) return
        checkingUpdate = true
        updateText = "正在检查…"
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                try {
                    val conn = URL(
                        "https://api.github.com/repos/my-jxy/musemask/releases/latest"
                    ).openConnection() as HttpURLConnection
                    conn.connectTimeout = 8000
                    conn.readTimeout = 8000
                    conn.setRequestProperty("User-Agent", "musemask")
                    conn.setRequestProperty("Accept", "application/vnd.github+json")
                    if (conn.responseCode != 200) {
                        null
                    } else {
                        val body = conn.inputStream.bufferedReader().readText()
                        val o = JSONObject(body)
                        o.optString("tag_name", "") to o.optString("html_url", "")
                    }
                } catch (t: Throwable) {
                    null
                }
            }
            checkingUpdate = false
            if (result == null || result.first.isEmpty()) {
                updateText = "检查失败，请稍后重试"
                updateUrl = ""
            } else {
                val latest = result.first.removePrefix("v")
                updateUrl = result.second
                updateText = if (compareVersions(latest, versionName()) > 0) {
                    "发现新版 v$latest，点这里打开下载页"
                } else {
                    "已是最新版（v" + versionName() + "）"
                }
            }
            Log.i(TAG, "update check: $updateText")
        }
    }

    private fun compareVersions(a: String, b: String): Int {
        val pa = a.split(".").map { it.toIntOrNull() ?: 0 }
        val pb = b.split(".").map { it.toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(pa.size, pb.size)) {
            val d = pa.getOrElse(i) { 0 } - pb.getOrElse(i) { 0 }
            if (d != 0) return d
        }
        return 0
    }

    private data class AppEntry(val pkg: String, val label: String)

    private fun loadPickerApps() {
        if (pickerLoaded) return
        pickerLoaded = true
        lifecycleScope.launch {
            val apps = withContext(Dispatchers.IO) {
                val intent = Intent(Intent.ACTION_MAIN)
                    .addCategory(Intent.CATEGORY_LAUNCHER)
                val seen = HashSet<String>()
                val out = ArrayList<AppEntry>()
                for (ri in packageManager.queryIntentActivities(intent, 0)) {
                    val pkg = ri.activityInfo.packageName
                    if (pkg == packageName || !seen.add(pkg)) continue
                    out.add(
                        AppEntry(
                            pkg,
                            ri.loadLabel(packageManager).toString()
                        )
                    )
                }
                out.sortBy { it.label }
                out
            }
            pickerApps = apps
        }
    }

    private fun versionName(): String = try {
        packageManager.getPackageInfo(packageName, 0).versionName ?: "1.0.0"
    } catch (e: Exception) {
        "1.0.0"
    }

    private fun versionCode(): Long = try {
        packageManager.getPackageInfo(packageName, 0).longVersionCode
    } catch (e: Exception) {
        100
    }

    // ---------------- UI shell ----------------

    @Composable
    private fun App() {
        val mode = when (darkModeIndex) {
            1 -> ColorSchemeMode.Light
            2 -> ColorSchemeMode.Dark
            else -> ColorSchemeMode.System
        }
        MiuixTheme(controller = remember(mode) { ThemeController(mode) }) {
            AppContent()
        }
    }

    @Composable
    private fun AppContent() {
        val surface = MiuixTheme.colorScheme.surface
        // Glass sampling needs RuntimeShader (API 33+). Below
        // that the backdrop stays null and the glass components
        // render their opaque fallback.
        val blurActive = remember { isRuntimeShaderSupported() }
        // Only touch the blur layer machinery where RuntimeShader
        // exists; below API 33 the backdrop stays null and the
        // glass components render opaque.
        val activeBackdrop = if (blurActive) {
            rememberLayerBackdrop(backgroundColor = surface)
        } else {
            null
        }
        val bandBrush = remember(surface) {
            GlassTopAppBarDefaults.bandBrush(surface)
        }
        val density = LocalDensity.current
        val navInset = with(density) {
            WindowInsets.navigationBars.getBottom(this).toDp()
        }
        // HyperGreeze's floating-bar geometry: 24dp side inset,
        // nav-inset+16dp bottom margin (32dp without an inset),
        // and a 16dp clearance between the bar and resting
        // content.
        val barBottomMargin = if (navInset > 0.dp) navInset + 16.dp else 32.dp
        val barClearance = GlassNavigationBarDefaults.Height + barBottomMargin + 16.dp

        BackHandler(enabled = page == 4 || page == 5) {
            page = if (page == 5) 2 else 3
        }
        LaunchedEffect(page) {
            when (page) {
                0 -> if (prefs != null) runSelfCheck()
                2 -> refreshScopeStatus()
                5 -> loadPickerApps()
            }
        }

        Box(modifier = Modifier.fillMaxSize()) {
            // A fresh scroll behavior per page, so each tab's
            // large title starts expanded (MiuixScrollBehavior
            // remembers its own state).
            key(page) {
            val scrollBehavior = MiuixScrollBehavior()
            Scaffold(
                topBar = {
                    GlassTopAppBar(
                        title = when {
                            page == 1 -> "画像"
                            page == 2 -> "作用域"
                            page == 3 -> "设置"
                            page == 4 -> "使用引导"
                            page == 5 -> "添加作用域"
                            detailAppKey == SELF_DETAIL_KEY ->
                                "Muse 伪装（自身）"
                            detailAppKey != null -> {
                                val dk = detailAppKey!!
                                val dpkg = dk.substring(
                                    dk.indexOf(':') + 1
                                )
                                appLabel(dpkg) +
                                        if (dk.startsWith("999:"))
                                            " · 双开" else ""
                            }
                            else -> "Muse 伪装"
                        },
                        expandable = true,
                        progressiveBlur = blurActive,
                        backdrop = activeBackdrop,
                        scrollBehavior = scrollBehavior,
                        bandBrush = bandBrush,
                        navigationIcon = {
                            if (page == 4 || page == 5 ||
                                (page == 0 && detailAppKey != null)
                            ) {
                                GlassIconButton(
                                    onClick = {
                                        when {
                                            page == 5 -> page = 2
                                            page == 4 -> page = 3
                                            else -> detailAppKey = null
                                        }
                                    }
                                ) {
                                    Icon(
                                        painter = rememberSymbolPainter(
                                            MiuixIcons.Symbol.Back
                                        ),
                                        contentDescription = "返回",
                                        tint = MiuixTheme.colorScheme.onSurface,
                                        modifier = Modifier.size(28.dp),
                                    )
                                }
                            }
                        },
                        actions = {
                            if (page == 0) {
                                GlassIconButton(
                                    onClick = {
                                        refreshScopeStatus()
                                        if (prefs != null) runSelfCheck()
                                    }
                                ) {
                                    Icon(
                                        painter = rememberSymbolPainter(
                                            MiuixIcons.Symbol.Refresh
                                        ),
                                        contentDescription = "刷新读数",
                                        tint = MiuixTheme.colorScheme.onSurface,
                                        modifier = Modifier.size(28.dp),
                                    )
                                }
                            }
                        },
                    )
                },
            ) { padding ->
                val layoutDirection = LocalLayoutDirection.current
                val contentPadding = PaddingValues(
                    start = padding.calculateStartPadding(layoutDirection),
                    top = padding.calculateTopPadding() + 12.dp,
                    end = padding.calculateEndPadding(layoutDirection),
                    bottom = barClearance,
                )
                Box(
                    modifier = Modifier.fillMaxSize().then(
                        if (activeBackdrop != null) {
                            Modifier.layerBackdrop(activeBackdrop)
                        } else {
                            Modifier
                        }
                    )
                ) {
                    val mod = Modifier.fillMaxSize()
                        .nestedScroll(scrollBehavior.nestedScrollConnection)
                    when (page) {
                        1 -> ProfilePage(mod, contentPadding)
                        2 -> ScopePage(mod, contentPadding)
                        3 -> SettingsPage(mod, contentPadding)
                        4 -> GuidePage(mod, contentPadding)
                        5 -> PickerPage(mod, contentPadding)
                        else -> HomePage(mod, contentPadding)
                    }
                }
            }
            }
            Box(
                modifier = Modifier.align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp)
                    .padding(bottom = barBottomMargin)
            ) {
                GlassNavigationBar(
                    items = listOf(
                        GlassNavigationItem(
                            icon = MiuixIcons.Symbol.HomeScreen.toImageVector(),
                            label = "主页",
                        ),
                        GlassNavigationItem(
                            icon = MiuixIcons.Symbol.Face.toImageVector(),
                            label = "画像",
                        ),
                        GlassNavigationItem(
                            icon = MiuixIcons.Symbol.GridView.toImageVector(),
                            label = "作用域",
                        ),
                        GlassNavigationItem(
                            icon = MiuixIcons.Symbol.Settings.toImageVector(),
                            label = "设置",
                        ),
                    ),
                    selectedIndex = when (page) {
                        1 -> 1
                        2, 5 -> 2
                        3, 4 -> 3
                        else -> 0
                    },
                    onSelect = { index -> page = index },
                    backdrop = activeBackdrop,
                    defaultWindowInsetsPadding = false,
                )
            }
        }
    }

    // ---------------- shared pieces ----------------

    @Composable
    private fun SectionTitle(text: String, first: Boolean = false) {
        SmallTitle(
            text = text,
            insideMargin = PaddingValues(
                start = 16.dp, end = 8.dp,
                top = if (first) 12.dp else 20.dp, bottom = 8.dp,
            ),
        )
    }

    @Composable
    private fun StateDot(state: Int, modifier: Modifier = Modifier) {
        Box(
            modifier = modifier.size(8.dp).background(
                when (state) {
                    0 -> GREEN
                    1 -> RED
                    else -> GREY
                }, CircleShape
            )
        )
    }

    @Composable
    private fun RowDivider() {
        Box(
            modifier = Modifier.fillMaxWidth().padding(start = 36.dp)
                .height(0.7.dp)
                .background(MiuixTheme.colorScheme.dividerLine)
        )
    }

    @Composable
    private fun AppIcon(pkg: String) {
        AndroidView(
            factory = { ctx -> ImageView(ctx) },
            update = { view ->
                try {
                    view.setImageDrawable(packageManager.getApplicationIcon(pkg))
                } catch (e: Exception) {
                }
            },
            modifier = Modifier.size(40.dp),
        )
    }

    // ---------------- 主页 ----------------

    @Composable
    private fun HomePage(modifier: Modifier, padding: PaddingValues) {
        val detailKey = detailAppKey
        // System back from a detail page returns to the app
        // list; only the list itself lets back exit the app.
        BackHandler(enabled = detailKey != null) {
            detailAppKey = null
        }
        if (detailKey != null) {
            if (detailKey == SELF_DETAIL_KEY) {
                SelfDetailPage(modifier, padding)
            } else {
                AppDetailPage(detailKey, modifier, padding)
            }
            return
        }
        LazyColumn(
            modifier = modifier.padding(horizontal = 12.dp),
            contentPadding = padding,
        ) {
            item { StatusHero() }
            item {
                Text(
                    text = summaryText,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = when {
                        summaryFails == 0 -> GREEN
                        summaryFails > 0 -> RED
                        else -> Color.Unspecified
                    },
                    modifier = Modifier.padding(
                        start = 16.dp, top = 16.dp, end = 8.dp, bottom = 8.dp
                    ),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(
                        onClick = { requestExitCheck() },
                        modifier = Modifier.weight(1f),
                    ) { Text(text = "请求刷新出口") }
                    Button(
                        onClick = { runSelfCheck() },
                        colors = ButtonDefaults.buttonColorsPrimary(),
                        modifier = Modifier.weight(1f),
                    ) { Text(text = if (checking) "读取中…" else "刷新读数") }
                }
                if (exitHint.isNotEmpty()) {
                    Text(
                        text = exitHint, fontSize = 13.sp,
                        modifier = Modifier.padding(
                            start = 16.dp, top = 10.dp, end = 8.dp
                        ),
                    )
                }
            }
            item {
                SectionTitle(text = "应用检查")
                Card {
                    val entries = appProfileEntries()
                    if (entries.isEmpty()) {
                        BasicComponent(
                            title = "暂无作用域应用",
                            summary = "默认画像：" + profile.label,
                        )
                    }
                    entries.forEach { (userId, pkg) ->
                        val eff = effectiveProfile(userId, pkg)
                        val checks = appChecks(userId, pkg)
                        val bad = checks.count { it.state == 1 }
                        val unk = checks.count { it.state == 2 }
                        val exit = exitReadings.firstOrNull {
                            it.pkg == pkg && it.userId == userId
                        }
                        val exitLine = when {
                            exit == null -> "出口未检测"
                            exit.ip.isEmpty() -> "出口检测失败"
                            exit.state != 0 -> "出口已过期"
                            else -> "出口 " + exit.ip +
                                    (if (exit.country.isNotEmpty())
                                        " · " + exit.country else "")
                        }
                        val stateText = when {
                            checks.isEmpty() -> "暂无读数"
                            bad > 0 -> bad.toString() + " 项异常"
                            unk > 0 -> unk.toString() + " 项待确认"
                            else -> "全部正常"
                        }
                        ArrowPreference(
                            title = appLabel(pkg) +
                                    if (userId == 999) " · 双开" else "",
                            summary = "画像：" + eff.label + " · " +
                                    exitLine + " · " + stateText,
                            startAction = {
                                Row(
                                    verticalAlignment =
                                        Alignment.CenterVertically,
                                    modifier = Modifier.padding(end = 12.dp),
                                ) {
                                    AppIcon(pkg)
                                    Spacer(Modifier.width(8.dp))
                                    StatusDot(
                                        when {
                                            checks.isEmpty() -> DOT_GRAY
                                            bad > 0 -> RED
                                            unk > 0 -> DOT_GRAY
                                            else -> GREEN
                                        }
                                    )
                                }
                            },
                            onClick = {
                                detailAppKey = "$userId:$pkg"
                            },
                        )
                    }
                    // Self row: the live in-process readings live
                    // behind this row's detail page, attributed
                    // to musemask itself like every other app.
                    val selfFails = overview.count { it.state == 1 }
                    val selfStateText = when {
                        checking -> "读取中…"
                        overview.isEmpty() -> "尚无读数"
                        selfFails > 0 -> selfFails.toString() + " 项不一致"
                        !selfOk && selfScoped -> "待重启生效"
                        !selfOk -> "自检未注入"
                        else -> "全部正常"
                    }
                    ArrowPreference(
                        title = "Muse 伪装（自身）",
                        summary = "画像：" + profile.label + " · " +
                                selfStateText,
                        startAction = {
                            Row(
                                verticalAlignment =
                                    Alignment.CenterVertically,
                                modifier = Modifier.padding(end = 12.dp),
                            ) {
                                AppIcon(packageName)
                                Spacer(Modifier.width(8.dp))
                                StatusDot(
                                    when {
                                        overview.isEmpty() || checking ->
                                            DOT_GRAY
                                        selfFails > 0 || !selfOk -> RED
                                        else -> GREEN
                                    }
                                )
                            }
                        },
                        onClick = { detailAppKey = SELF_DETAIL_KEY },
                    )
                }
            }
        }
    }

    /**
     * Detail page for musemask itself: the ten live in-process
     * readings (or the fallback snapshot when self-injection is
     * off), each row labelled with its source, plus the
     * self-scope request when injection is missing.
     */
    @Composable
    private fun SelfDetailPage(modifier: Modifier, padding: PaddingValues) {
        val fails = overview.count { it.state == 1 }
        LazyColumn(
            modifier = modifier.padding(horizontal = 12.dp),
            contentPadding = padding,
        ) {
            item {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(
                        start = 4.dp, top = 8.dp, bottom = 4.dp
                    ),
                ) {
                    AppIcon(packageName)
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text(
                            text = "Muse 伪装（自身）",
                            fontSize = 18.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "画像：" + profile.label + " · " +
                                    when {
                                        overview.isEmpty() -> "尚无读数"
                                        fails == 0 -> "全部正常"
                                        else -> fails.toString() + " 项不一致"
                                    },
                            fontSize = 13.sp,
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = { detailAppKey = null },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(text = "返回应用列表") }
                Spacer(Modifier.height(12.dp))
            }
            item {
                SectionTitle(text = "检查项")
                Card {
                    Column {
                        if (overview.isEmpty()) {
                            BasicComponent(
                                title = "尚无读数",
                                summary = "点下方「刷新读数」现读一遍",
                            )
                        }
                        overview.forEachIndexed { index, item ->
                            if (index > 0) RowDivider()
                            OverviewRow(item)
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(
                        onClick = { requestExitCheck() },
                        modifier = Modifier.weight(1f),
                    ) { Text(text = "请求刷新出口") }
                    Button(
                        onClick = { runSelfCheck() },
                        colors = ButtonDefaults.buttonColorsPrimary(),
                        modifier = Modifier.weight(1f),
                    ) { Text(text = if (checking) "读取中…" else "刷新读数") }
                }
                if (exitHint.isNotEmpty()) {
                    Text(
                        text = exitHint, fontSize = 13.sp,
                        modifier = Modifier.padding(
                            start = 16.dp, top = 10.dp, end = 8.dp
                        ),
                    )
                }
            }
            if (!selfOk) {
                item {
                    SectionTitle(text = "自检注入")
                    Card {
                        BasicComponent(title = "注入状态", summary = selfText)
                        if (!selfScoped) {
                            Column(
                                modifier = Modifier.padding(
                                    start = 16.dp, end = 16.dp, bottom = 16.dp
                                )
                            ) {
                                Button(
                                    onClick = { requestScopeSelf() },
                                    colors = ButtonDefaults.buttonColorsPrimary(),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(text = "请求勾选自身作用域")
                                }
                                if (scopeHint.isNotEmpty()) {
                                    Text(
                                        text = scopeHint, fontSize = 13.sp,
                                        modifier = Modifier.padding(top = 10.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun StatusHero() {
        val dark = MiuixTheme.colorScheme.background.luminance() < 0.5f
        val activated = frameworkOk && targetCount > 0
        Card(
            colors = CardDefaults.defaultColors(
                color = if (activated) {
                    if (dark) Color(0xFF1A3825) else Color(0xFFDFFAE4)
                } else {
                    if (dark) Color(0xFF381D1B) else Color(0xFFFBE9E7)
                }
            ),
            onClick = {
                if (!activated) {
                    refreshScopeStatus()
                    if (prefs != null) runSelfCheck()
                }
            },
            showIndication = !activated,
        ) {
            Box(modifier = Modifier.fillMaxWidth().heightIn(min = 118.dp)) {
                Box(
                    modifier = Modifier.fillMaxSize().offset(27.dp, 31.dp),
                    contentAlignment = Alignment.BottomEnd,
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_check_circle_outline),
                        contentDescription = null,
                        tint = if (activated) Color(0xFF36D167)
                        else RED.copy(alpha = 0.35f),
                        modifier = Modifier.size(110.dp),
                    )
                }
                Column(modifier = Modifier.padding(16.dp, 14.dp)) {
                    Text(
                        text = if (activated) "已激活" else "未激活",
                        fontSize = 22.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(Modifier.height(1.dp))
                    Text(
                        text = "musemask v" + versionName() + "（" +
                                versionCode() + "）",
                        fontSize = 15.sp,
                    )
                    if (frameworkOk && frameworkApi > 0) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = frameworkNameShort + " · API " + frameworkApi,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                    if (!activated) {
                        Text(
                            text = when {
                                !frameworkOk -> "框架未连接，点这里重试"
                                targetCount == 0 -> "尚未勾选作用域应用，去作用域页添加"
                                else -> ""
                            },
                            fontSize = 13.sp,
                        )
                    }
                }
            }
        }
    }

    @Composable
    private fun OverviewRow(item: OverviewItem) {
        val expanded = expandedItems[item.label] ?: false
        BasicComponent(
            title = item.label,
            summary = item.summary + "\n来源：" + item.source,
            startAction = {
                StateDot(item.state, Modifier.padding(top = 6.dp, end = 12.dp))
            },
            onClick = { expandedItems[item.label] = !expanded },
            bottomAction = if (item.details.isNotEmpty()) {
                {
                    if (expanded) {
                        Column(modifier = Modifier.padding(top = 4.dp)) {
                            item.details.forEach { d ->
                                Row(
                                    modifier = Modifier.fillMaxWidth()
                                        .padding(vertical = 5.dp),
                                    verticalAlignment = Alignment.Top,
                                ) {
                                    StateDot(
                                        d.state,
                                        Modifier.padding(top = 5.dp, end = 10.dp)
                                    )
                                    Column {
                                        Text(text = d.label, fontSize = 14.sp)
                                        Text(
                                            text = d.value, fontSize = 13.sp,
                                            color = MiuixTheme.colorScheme
                                                .onSurfaceVariantSummary,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            } else null,
        )
    }

    // ---------------- 画像 ----------------

    @Composable
    private fun ProfilePage(modifier: Modifier, padding: PaddingValues) {
        LazyColumn(
            modifier = modifier.padding(horizontal = 12.dp),
            contentPadding = padding,
        ) {
            item {
                SectionTitle(text = "默认画像", first = true)
                Card {
                    ProfileCatalog.PRESETS.forEachIndexed { idx, preset ->
                        BasicComponent(
                            title = flagOf(preset.country) + " " + preset.label,
                            summary = tzZh(preset.tzId) + " · " +
                                    preset.carrier.name + " · " +
                                    langZh(preset.languageTag),
                            endActions = {
                                if (!customSelected && presetIndex == idx) {
                                    Icon(
                                        painter = rememberSymbolPainter(
                                            MiuixIcons.Symbol.Ok
                                        ),
                                        contentDescription = "已选",
                                        tint = GREEN,
                                        modifier = Modifier.size(24.dp),
                                    )
                                }
                            },
                            onClick = {
                                val np = ProfileCatalog.presetById(preset.id)
                                if (np != null) {
                                    np.devicePresetId = profile.devicePresetId
                                    profile = np
                                    customSelected = false
                                    fillProfileUi()
                                    updateWarnings()
                                }
                            },
                        )
                    }
                    BasicComponent(
                        title = "自定义",
                        summary = "手动改坐标、时区、运营商与机型",
                        endActions = {
                            if (customSelected) {
                                Icon(
                                    painter = rememberSymbolPainter(
                                        MiuixIcons.Symbol.Ok
                                    ),
                                    contentDescription = "已选",
                                    tint = GREEN,
                                    modifier = Modifier.size(24.dp),
                                )
                            }
                        },
                        onClick = { customSelected = !customSelected },
                    )
                    if (customSelected) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                TextField(
                                    value = latText,
                                    onValueChange = { latText = it; updateWarnings() },
                                    label = "纬度",
                                    singleLine = true,
                                    modifier = Modifier.weight(1f),
                                )
                                TextField(
                                    value = lngText,
                                    onValueChange = { lngText = it; updateWarnings() },
                                    label = "经度",
                                    singleLine = true,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                        OverlayDropdownPreference(
                            items = timezoneOptions().map {
                                tzZh(it) + "（" + it + "）"
                            },
                            selectedIndex = tzIndex,
                            title = "时区",
                            onSelectedIndexChange = { tzIndex = it; updateWarnings() },
                        )
                        OverlayDropdownPreference(
                            items = ProfileCatalog.CARRIERS.map {
                                it.name + " " + it.mccMnc() + "（" + countryZh(it.country) + "）"
                            },
                            selectedIndex = carrierIndex,
                            title = "运营商",
                            summary = "基站参数随运营商走",
                            onSelectedIndexChange = { carrierIndex = it; updateWarnings() },
                        )
                        OverlayDropdownPreference(
                            items = ProfileCatalog.DEVICES.map { it.label },
                            selectedIndex = deviceIndex,
                            title = "机型",
                            onSelectedIndexChange = { deviceIndex = it },
                        )
                    }
                    Column(modifier = Modifier.padding(16.dp)) {
                        if (warningText.isNotEmpty()) {
                            Text(
                                text = warningText, color = RED,
                                fontSize = 13.sp,
                                modifier = Modifier.padding(bottom = 10.dp),
                            )
                        }
                        Button(
                            onClick = { saveProfile() },
                            colors = ButtonDefaults.buttonColorsPrimary(),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(text = "保存画像")
                        }
                        if (saveText.isNotEmpty()) {
                            Text(
                                text = saveText, fontSize = 13.sp,
                                modifier = Modifier.padding(top = 10.dp),
                            )
                        }
                    }
                }
            }
            item {
                SectionTitle(text = "按应用画像")
                Card {
                    val entries = appProfileEntries()
                    if (entries.isEmpty()) {
                        BasicComponent(
                            title = "暂无作用域应用",
                            summary = "先在作用域页勾选应用",
                        )
                    }
                    entries.forEach { (userId, pkg) ->
                        val key = ProfileCatalog.appProfileKey(userId, pkg)
                        val assigned = appProfiles[key]
                        val selected = if (assigned == null) 0 else
                            ProfileCatalog.PRESETS.indexOfFirst {
                                it.id == assigned
                            } + 1
                        OverlayDropdownPreference(
                            items = listOf(
                                "跟随默认（" + profile.label + "）"
                            ) + ProfileCatalog.PRESETS.map {
                                flagOf(it.country) + " " + it.label
                            },
                            selectedIndex = selected.coerceAtLeast(0),
                            title = appLabel(pkg) +
                                    if (userId == 999) " · 双开" else "",
                            summary = pkg + " · 当前：" +
                                    effectiveProfile(userId, pkg).label,
                            onSelectedIndexChange = { idx ->
                                setAppProfile(
                                    userId, pkg,
                                    if (idx == 0) null
                                    else ProfileCatalog.PRESETS
                                        .getOrNull(idx - 1)?.id
                                )
                            },
                        )
                    }
                    Text(
                        text = "没单独选的应用跟随默认画像。改完重启对应应用生效。",
                        fontSize = 13.sp,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            }
            item {
                SectionTitle(text = "定位与地区")
                Card {
                    SwitchRow("loc", "定位伪装")
                    SwitchRow("tz", "时区 / 语言")
                    SwitchRow("sim", "SIM / 运营商")
                    SwitchRow("cell", "基站伪装")
                }
            }
            item {
                SectionTitle(text = "网络痕迹")
                Card {
                    SwitchRow("wifi", "Wi-Fi 伪装")
                    SwitchRow("vpn", "隐藏 VPN / 代理痕迹")
                }
            }
            item {
                SectionTitle(text = "设备")
                Card {
                    SwitchRow("device", "机型伪装")
                    SwitchRow("widevine", "Widevine L1")
                }
                Text(
                    text = "开关与画像修改后，重启目标应用生效。\n" +
                            "「Muse 伪装（自身）」详情在本应用进程现读伪装值（需在作用域页勾选 musemask 自身），" +
                            "就是目标应用会读到的值；未勾选自身时自身详情显示目标应用上报的读数。",
                    fontSize = 13.sp,
                    modifier = Modifier.padding(16.dp),
                )
            }
        }
    }

    @Composable
    private fun SwitchRow(key: String, title: String) {
        SwitchPreference(
            checked = switchStates[key] ?: true,
            onCheckedChange = { checked ->
                switchStates[key] = checked
                prefs?.edit()?.putBoolean(key, checked)?.apply()
            },
            title = title,
        )
    }

    // ---------------- 作用域 ----------------

    @Composable
    private fun ScopePage(modifier: Modifier, padding: PaddingValues) {
        val scope = scopeList
        val targets = scope?.filter { it != packageName }
        LazyColumn(
            modifier = modifier.padding(horizontal = 12.dp),
            contentPadding = padding,
        ) {
            item {
                SectionTitle(text = "musemask 自身", first = true)
                Card {
                    BasicComponent(
                        title = "自检注入",
                        summary = selfText,
                        endActions = {
                            Text(
                                text = when {
                                    selfOk -> "已注入"
                                    selfScoped -> "待重启"
                                    else -> "未勾选"
                                },
                                color = if (selfOk) GREEN else RED,
                                fontSize = 13.sp,
                            )
                        },
                    )
                    if (!selfScoped) {
                        Column(
                            modifier = Modifier.padding(
                                start = 16.dp, end = 16.dp, bottom = 16.dp
                            )
                        ) {
                            Button(
                                onClick = { requestScopeSelf() },
                                colors = ButtonDefaults.buttonColorsPrimary(),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(text = "请求勾选自身作用域")
                            }
                        }
                    }
                    if (scopeHint.isNotEmpty()) {
                        Text(
                            text = scopeHint, fontSize = 13.sp,
                            modifier = Modifier.padding(
                                start = 16.dp, end = 16.dp, bottom = 16.dp
                            ),
                        )
                    }
                }
            }
            item {
                SectionTitle(text = "作用域应用")
                Card {
                    when {
                        scope == null -> {
                            // Framework gave no scope list: fall
                            // back to apps that have reported
                            // readings, and say so.
                            val reported = (exitReadings.map { it.pkg } +
                                    signalReports.map { it.optString("pkg", "") })
                                .filter { it.isNotEmpty() && it != packageName }
                                .distinct()
                            BasicComponent(
                                title = "框架未提供作用域列表",
                                summary = "下面是上报过读数的应用；请在框架里确认勾选情况",
                            )
                            if (reported.isEmpty()) {
                                BasicComponent(
                                    title = "暂无上报记录",
                                    summary = "在框架作用域里勾选应用后，打开该应用即可上报",
                                )
                            }
                            reported.forEach { pkg -> ScopeAppRow(pkg, removable = false) }
                        }
                        targets.isNullOrEmpty() -> {
                            BasicComponent(
                                title = "尚未勾选任何应用",
                                summary = "点下方「添加作用域」选择要伪装的应用",
                            )
                        }
                        else -> {
                            if (selfScoped) {
                                BasicComponent(
                                    title = "musemask（自身）",
                                    summary = "自检注入：" +
                                            if (selfOk) "已注入，本机现读生效"
                                            else "待重启本应用后生效",
                                    startAction = {
                                        Box(modifier = Modifier.padding(end = 12.dp)) {
                                            AppIcon(packageName)
                                        }
                                    },
                                )
                            }
                            targets.forEach { pkg -> ScopeAppRow(pkg, removable = true) }
                        }
                    }
                    Column(
                        modifier = Modifier.padding(
                            start = 16.dp, end = 16.dp, top = 4.dp, bottom = 16.dp
                        )
                    ) {
                        Button(
                            onClick = { page = 5 },
                            colors = ButtonDefaults.buttonColorsPrimary(),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(text = "添加作用域")
                        }
                    }
                }
                Text(
                    text = "出口 IP 在每个应用自己的进程内检测并上报（按应用分流代理时才准）。" +
                            "读数超过 1 小时标「已过期」；在主页点「请求刷新出口」后打开对应应用即可更新。",
                    fontSize = 13.sp,
                    modifier = Modifier.padding(16.dp),
                )
            }
        }
    }

    @Composable
    private fun ScopeAppRow(pkg: String, removable: Boolean) {
        val exit = exitReadings.firstOrNull { it.pkg == pkg }
        val report = signalReports.firstOrNull { it.optString("pkg", "") == pkg }
        val exitLine = when {
            exit == null -> "出口 IP：未检测"
            exit.state == 0 -> "出口 IP：" + countryZh(exit.country) + " · " +
                    exit.ip + " · " + relTime(exit.ts) + "上报"
            else -> "出口 IP：" + exit.note
        }
        val reportLine = if (report != null) {
            "\n信号读数：" + relTime(report.optLong("ts", 0)) + "上报"
        } else ""
        BasicComponent(
            title = appLabel(pkg),
            summary = exitLine + reportLine + "\n" + pkg,
            startAction = {
                Box(modifier = Modifier.padding(end = 12.dp)) { AppIcon(pkg) }
            },
            endActions = {
                if (removable) {
                    Button(onClick = { removeScopePackage(pkg) }) {
                        Text(text = "移除", fontSize = 13.sp)
                    }
                }
            },
        )
    }

    @Composable
    private fun PickerPage(modifier: Modifier, padding: PaddingValues) {
        val scoped = scopeList?.toSet() ?: emptySet()
        val filtered = pickerApps.filter {
            it.pkg !in scoped &&
                    (pickerQuery.isBlank() ||
                            it.label.contains(pickerQuery, ignoreCase = true) ||
                            it.pkg.contains(pickerQuery, ignoreCase = true))
        }
        LazyColumn(
            modifier = modifier.padding(horizontal = 12.dp),
            contentPadding = padding,
        ) {
            item {
                TextField(
                    value = pickerQuery,
                    onValueChange = { pickerQuery = it },
                    label = "搜索应用",
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (scopeHint.isNotEmpty()) {
                    Text(
                        text = scopeHint, fontSize = 13.sp,
                        modifier = Modifier.padding(top = 10.dp),
                    )
                }
                Spacer(Modifier.height(12.dp))
            }
            item {
                Card {
                    Column {
                        if (filtered.isEmpty()) {
                            BasicComponent(
                                title = if (pickerLoaded) "没有匹配的应用" else "正在加载…",
                                summary = if (pickerLoaded) "换个关键词试试" else "",
                            )
                        }
                    }
                }
            }
            items(filtered, key = { it.pkg }) { app ->
                Card(modifier = Modifier.padding(top = 8.dp)) {
                    BasicComponent(
                        title = app.label,
                        summary = app.pkg,
                        startAction = {
                            Box(modifier = Modifier.padding(end = 12.dp)) {
                                AppIcon(app.pkg)
                            }
                        },
                        onClick = {
                            requestScopePackages(listOf(app.pkg), self = false)
                        },
                    )
                }
            }
        }
    }

    // ---------------- 设置 ----------------

    @Composable
    private fun SettingsPage(modifier: Modifier, padding: PaddingValues) {
        LazyColumn(
            modifier = modifier.padding(horizontal = 12.dp),
            contentPadding = padding,
        ) {
            item {
                SectionTitle(text = "外观", first = true)
                Card {
                    OverlayDropdownPreference(
                        items = listOf("跟随系统", "浅色", "深色"),
                        selectedIndex = darkModeIndex,
                        title = "深色模式",
                        onSelectedIndexChange = { idx ->
                            darkModeIndex = idx
                            getSharedPreferences(UI_PREFS, MODE_PRIVATE)
                                .edit().putInt(KEY_DARK_MODE, idx).apply()
                        },
                    )
                    SwitchPreference(
                        checked = hideIcon,
                        onCheckedChange = { setLauncherHidden(it) },
                        title = "隐藏桌面图标",
                        summary = "隐藏后可从框架的模块页打开本应用",
                    )
                }
            }
            item {
                SectionTitle(text = "出口 IP 检测")
                Card {
                    SwitchPreference(
                        checked = ipCheckEnabled,
                        onCheckedChange = { enabled ->
                            ipCheckEnabled = enabled
                            prefs?.edit()
                                ?.putBoolean(KEY_IP_CHECK_ENABLED, enabled)?.apply()
                        },
                        title = "出口 IP 检测",
                        summary = "关闭后目标应用不再查询出口，应用详情的出口行显示已关闭",
                    )
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                            text = "出口在每个目标应用自己的进程内检测（按应用分流代理时才准，" +
                                    "模块自己进程的出口不算数）。应用启动后自动检测一次，" +
                                    "也可点「请求刷新出口」更新；查不到显示「未检测」，不会假装通过。",
                            fontSize = 13.sp,
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = "接口保持默认时，主接口查不到会自动再问两个备用服务：" +
                                    "ipinfo.io 和 checkip.amazonaws.com。只要你改了回显或归属接口，" +
                                    "就只用你填的，不再问备用服务。",
                            fontSize = 13.sp,
                        )
                        Spacer(Modifier.height(12.dp))
                        TextField(
                            value = echoText,
                            onValueChange = { echoText = it },
                            label = "IP 回显接口",
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(10.dp))
                        TextField(
                            value = geoText,
                            onValueChange = { geoText = it },
                            label = "IP 归属接口（{ip} 占位）",
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(14.dp))
                        Button(
                            onClick = {
                                prefs?.edit()
                                    ?.putString(KEY_IP_ECHO_URL, echoText.trim())
                                    ?.putString(KEY_IP_GEO_URL, geoText.trim())
                                    ?.apply()
                                exitHint = "接口地址已保存。"
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text(text = "保存接口地址") }
                        if (exitHint.isNotEmpty()) {
                            Text(
                                text = exitHint, fontSize = 13.sp,
                                modifier = Modifier.padding(top = 10.dp),
                            )
                        }
                    }
                }
            }
            item {
                SectionTitle(text = "更新与帮助")
                Card {
                    ArrowPreference(
                        title = "检查更新",
                        summary = updateText,
                        onClick = {
                            if (updateUrl.isNotEmpty() &&
                                updateText.startsWith("发现新版")
                            ) {
                                try {
                                    startActivity(
                                        Intent(Intent.ACTION_VIEW, Uri.parse(updateUrl))
                                    )
                                } catch (t: Throwable) {
                                }
                            } else {
                                checkForUpdate()
                            }
                        },
                    )
                    ArrowPreference(
                        title = "使用引导",
                        summary = "勾选作用域、选画像、看主页三步",
                        onClick = { page = 4 },
                    )
                }
            }
            item {
                SectionTitle(text = "关于")
                Card {
                    BasicComponent(
                        title = "musemask",
                        summary = "带自检的地区画像工具：把目标应用读到的定位、时区、" +
                                "语言、运营商、基站、机型与网络痕迹成套伪装成一个自洽的地区画像，" +
                                "并在主页逐项核对、指出矛盾。",
                    )
                    BasicComponent(
                        title = "版本",
                        summary = "v" + versionName() + "（versionCode " +
                                versionCode() + "）",
                    )
                    BasicComponent(
                        title = "许可证",
                        summary = "GPL-3.0 开源，源码：github.com/my-jxy/musemask",
                    )
                    BasicComponent(
                        title = "界面",
                        summary = "界面使用 Miuix（HyperOS 设计语言，Apache-2.0），" +
                                "感谢 compose-miuix-ui 项目。",
                    )
                    BasicComponent(
                        title = "框架要求",
                        summary = "Vector 2.2+ / LSPosed 2.x（libxposed API 102）",
                    )
                }
            }
        }
    }

    // ---------------- 使用引导 ----------------

    @Composable
    private fun GuidePage(modifier: Modifier, padding: PaddingValues) {
        LazyColumn(
            modifier = modifier.padding(horizontal = 12.dp),
            contentPadding = padding,
        ) {
            item {
                SectionTitle(text = "当前状态", first = true)
                Card {
                    BasicComponent(
                        title = "框架连接",
                        summary = if (frameworkOk) frameworkText else "框架未连接",
                    )
                    BasicComponent(title = "作用域", summary = scopeText)
                    BasicComponent(title = "自检注入", summary = selfText)
                }
            }
            item {
                SectionTitle(text = "第一步 · 勾选作用域")
                Card {
                    BasicComponent(
                        title = "勾选目标应用",
                        summary = "在作用域页点「添加作用域」选择任意要伪装的应用，" +
                                "也可以在框架（Vector / LSPosed）的模块作用域里勾选。" +
                                "模块对任意应用生效，效果取决于目标应用读哪些信号。",
                    )
                    BasicComponent(
                        title = "勾选 musemask 自身",
                        summary = "「Muse 伪装（自身）」详情在本应用进程现读伪装值，需要框架把钩子注入本应用：" +
                                "在作用域页点「请求勾选自身作用域」，或在框架作用域里一并勾选" +
                                " musemask 自身（不需要另装任何应用）。" +
                                "未勾选时自身详情只显示目标应用上报的读数，并给出引导。",
                    )
                    if (!selfOk && !selfScoped) {
                        Column(
                            modifier = Modifier.padding(
                                start = 16.dp, end = 16.dp, bottom = 16.dp
                            )
                        ) {
                            Button(
                                onClick = { requestScopeSelf() },
                                colors = ButtonDefaults.buttonColorsPrimary(),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(text = "请求勾选自身作用域")
                            }
                            if (scopeHint.isNotEmpty()) {
                                Text(
                                    text = scopeHint, fontSize = 13.sp,
                                    modifier = Modifier.padding(top = 10.dp),
                                )
                            }
                        }
                    }
                    BasicComponent(
                        title = "重启目标应用",
                        summary = "勾选或改画像后，强停并重开目标应用，伪装才会生效；" +
                                "勾选自身后重启本应用，本机现读生效。",
                    )
                }
            }
            item {
                SectionTitle(text = "第二步 · 选画像")
                Card {
                    BasicComponent(
                        title = "预设成套切换",
                        summary = "在画像页选地区预设，坐标、时区、语言、运营商与基站会成套切换；" +
                                "坐标可手动改，改动后保存并重启目标应用。",
                    )
                    BasicComponent(
                        title = "画像与出口对齐",
                        summary = "画像国家应与目标应用的代理出口国家一致。" +
                                "应用详情的出口 IP 行会直接指出不一致，并建议切换到对应预设。",
                    )
                }
            }
            item {
                SectionTitle(text = "第三步 · 看主页")
                Card {
                    BasicComponent(
                        title = "本地信号现读",
                        summary = "勾选自身作用域后，「Muse 伪装（自身）」详情现读定位、时区、语言、运营商、" +
                                "机型、Wi-Fi、基站、VPN 痕迹与 Widevine（就是目标应用会读到的值），" +
                                "每行绿点一致、红点矛盾、灰点未检测，点行可展开明细。" +
                                "未勾选自身时显示目标应用上报的最近读数。",
                    )
                    BasicComponent(
                        title = "出口 IP 在目标进程内测",
                        summary = "点「请求刷新出口」后，目标应用在自己的进程内查询出口并上报，" +
                                "按应用分流代理时读数才准。读数超过 1 小时标「已过期」，可请求刷新。" +
                                "出口检测可在设置页关闭或更换回显接口。",
                    )
                }
            }
            item {
                SectionTitle(text = "双开 / 多用户")
                Card {
                    BasicComponent(
                        title = "模块要装进对应用户",
                        summary = "双开场景下模块还要装进对应用户（例如 999 双开需先执行 " +
                                "pm install-existing --user 999 com.an.musemask，" +
                                "再在该用户的作用域里勾选），否则双开里的应用不会生效。",
                    )
                    BasicComponent(
                        title = "与定位模块不要同作用域",
                        summary = "不要与 FakeLoc 等定位伪装模块勾选同一应用，两个模块会互相覆盖定位读数。",
                    )
                }
            }
        }
    }

    // ---------------- helpers ----------------

    private fun appLabel(pkg: String): String {
        return try {
            packageManager.getApplicationLabel(
                packageManager.getApplicationInfo(pkg, 0)
            ).toString()
        } catch (e: Exception) {
            pkg
        }
    }

    companion object {
        private const val TAG = "MUSKSELF"
        private const val SELF_DETAIL_KEY = "self"
        private const val PREFS = "musemask"
        private const val UI_PREFS = "musemask_ui"
        private const val KEY_DARK_MODE = "dark_mode"
        private const val KEY_PROFILE = "profile_json"
        private const val KEY_APP_PROFILES = "app_profiles_json"
        private const val KEY_IP_ECHO_URL = "ip_echo_url"
        private const val KEY_IP_GEO_URL = "ip_geo_url"
        private const val KEY_IP_REQUEST_TS = "ip_check_request_ts"
        private const val KEY_IP_CHECK_ENABLED = "ip_check_enabled"
        private const val KEY_CHANNEL_TOKEN = "channel_token"
        private const val KEY_PROBE_KEY = "probe_key"
        private const val DEFAULT_IP_ECHO_URL = "https://api.ipify.org?format=json"
        private const val DEFAULT_IP_GEO_URL = "https://ipapi.co/{ip}/json/"
        private const val EXIT_READING_MAX_AGE_MS = 60L * 60 * 1000
        private const val PROBE_PKG = "com.an.musemask.test"
        private const val LAUNCHER_ALIAS = "com.an.musemask.LauncherAlias"
        private const val SRC_SELF = 0
        private const val SRC_FALLBACK = 1
        private const val SRC_NONE = 2
        private val SWITCH_KEYS = listOf(
            "loc", "tz", "sim", "cell", "vpn", "wifi", "device", "widevine"
        )

        private val GREEN = Color(0xFF30D158)
        private val RED = Color(0xFFFF453A)
        private val DOT_GRAY = Color(0xFF8E8E93)
        private val GREY = Color(0xFF8E8E93)

        private var boundService: XposedService? = null
        private var intentExitCheckDone = false

        private fun clamp(v: Double, lo: Double, hi: Double): Double =
            maxOf(lo, minOf(hi, v))

        private fun haversineKm(
            lat1: Double, lng1: Double, lat2: Double, lng2: Double,
        ): Double {
            val dLat = Math.toRadians(lat2 - lat1)
            val dLng = Math.toRadians(lng2 - lng1)
            val a = kotlin.math.sin(dLat / 2) * kotlin.math.sin(dLat / 2) +
                    kotlin.math.cos(Math.toRadians(lat1)) *
                    kotlin.math.cos(Math.toRadians(lat2)) *
                    kotlin.math.sin(dLng / 2) * kotlin.math.sin(dLng / 2)
            return 6371 * 2 * kotlin.math.atan2(
                kotlin.math.sqrt(a), kotlin.math.sqrt(1 - a)
            )
        }

        private fun flagOf(code: String): String = when (code.lowercase(Locale.US)) {
            "us" -> "🇺🇸"
            "ca" -> "🇨🇦"
            "gb" -> "🇬🇧"
            "de" -> "🇩🇪"
            "jp" -> "🇯🇵"
            "sg" -> "🇸🇬"
            "au" -> "🇦🇺"
            "hk" -> "🇭🇰"
            else -> "🌐"
        }

        private fun countryZh(code: String): String = when (code.uppercase(Locale.US)) {
            "US" -> "美国"
            "CA" -> "加拿大"
            "GB" -> "英国"
            "DE" -> "德国"
            "JP" -> "日本"
            "SG" -> "新加坡"
            "AU" -> "澳大利亚"
            "CN" -> "中国"
            "HK" -> "香港"
            "TW" -> "台湾"
            "KR" -> "韩国"
            "FR" -> "法国"
            "NL" -> "荷兰"
            "CH" -> "瑞士"
            "" -> "未知"
            else -> code.uppercase(Locale.US)
        }

        private fun tzZh(tzId: String): String = when (tzId) {
            "America/Los_Angeles" -> "洛杉矶时间"
            "America/New_York" -> "纽约时间"
            "America/Toronto" -> "多伦多时间"
            "Europe/London" -> "伦敦时间"
            "Europe/Berlin" -> "柏林时间"
            "Asia/Tokyo" -> "东京时间"
            "Asia/Singapore" -> "新加坡时间"
            "Asia/Hong_Kong" -> "香港时间"
            "Australia/Sydney" -> "悉尼时间"
            "Asia/Shanghai" -> "北京时间"
            else -> tzId
        }

        private fun langZh(tag: String): String = when (tag) {
            "en-US" -> "英语（美国）"
            "en-CA" -> "英语（加拿大）"
            "en-GB" -> "英语（英国）"
            "de-DE" -> "德语（德国）"
            "ja-JP" -> "日语（日本）"
            "en-SG" -> "英语（新加坡）"
            "en-AU" -> "英语（澳大利亚）"
            "zh-CN" -> "中文（简体）"
            "zh-HK" -> "中文（繁体·香港）"
            else -> tag
        }

        private fun patchZh(ymd: String): String {
            return try {
                val parts = ymd.split("-")
                parts[0] + " 年 " + parts[1].toInt() + " 月 " + parts[2].toInt() + " 日"
            } catch (e: Exception) {
                ymd
            }
        }

        private fun relTime(ts: Long): String {
            val diff = System.currentTimeMillis() - ts
            return when {
                diff < 60_000 -> "刚刚"
                diff < 3600_000 -> (diff / 60_000).toString() + " 分钟前"
                diff < 86400_000 -> (diff / 3600_000).toString() + " 小时前"
                else -> (diff / 86400_000).toString() + " 天前"
            }
        }
    }
}
