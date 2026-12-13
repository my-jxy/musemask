package com.an.musemask

import android.Manifest
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.lifecycleScope
import io.github.libxposed.service.XposedService
import io.github.libxposed.service.XposedServiceHelper
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Help
import top.yukonga.miuix.kmp.icon.extended.Home
import top.yukonga.miuix.kmp.icon.extended.Info
import top.yukonga.miuix.kmp.icon.extended.Ok
import top.yukonga.miuix.kmp.icon.extended.Settings
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.OverlayDropdownPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Settings / self-check / guide UI: Kotlin + Compose + Miuix
 * (HyperOS design language). The hook layer stays plain Java;
 * UI and hooks communicate through the module's remote
 * preferences.
 *
 * Self-check design (self-scope): the recommended scope
 * includes the module's own package, so the framework injects
 * the hooks into this process and the self-check reads live
 * spoofed values here — exactly what a target app reads. When
 * the own process is not injected (user has not ticked the
 * module itself), the page shows guidance plus the newest
 * full-signal snapshot a target process reported, and never
 * presents unhooked real readings as profile readings. Exit-IP
 * readings always come from target processes (per-app proxy
 * routing makes this process's own exit meaningless).
 */
class SettingsActivity : ComponentActivity() {

    private var prefs: SharedPreferences? = null
    private var service: XposedService? = null
    private var profile: ProfileCatalog.Profile = ProfileCatalog.defaultProfile()

    private var page by mutableStateOf(0) // 0 settings, 1 self-check, 2 guide
    private var frameworkText by mutableStateOf("正在连接框架…")
    private var scopeText by mutableStateOf("作用域：检测中…")
    private var selfText by mutableStateOf("自检注入：检测中…")
    private var selfOk by mutableStateOf(false)
    private var selfScoped by mutableStateOf(false)
    private var scopeHint by mutableStateOf("")
    private var frameworkOk by mutableStateOf(false)
    private var targetCount by mutableStateOf(0)
    private var exitSummary by mutableStateOf("未检测")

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

    private var echoText by mutableStateOf(DEFAULT_IP_ECHO_URL)
    private var geoText by mutableStateOf(DEFAULT_IP_GEO_URL)
    private var exitHint by mutableStateOf("")
    private var summaryText by mutableStateOf("尚未运行")
    private var summaryFails by mutableStateOf(-1)
    private var rows by mutableStateOf<List<Row>>(emptyList())
    private var checking by mutableStateOf(false)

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
        handleIntentExtras(intent, first = true)
        XposedServiceHelper.registerListener(object :
            XposedServiceHelper.OnServiceListener {
            override fun onServiceBind(s: XposedService) {
                boundService = s
                handleServiceBind(s)
            }

            override fun onServiceDied(s: XposedService) {
                boundService = null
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
            "selfcheck" -> page = 1
            "settings" -> page = 2
            "guide" -> page = 3
            "about" -> page = 4
            "home" -> page = 0
        }
        if (intent.getBooleanExtra("musemask_selfcheck", false)) {
            pendingSelfCheck = true
            page = 1
        }
        if (intent.getBooleanExtra("musemask_exitcheck", false)) {
            pendingExitCheck = true
            page = 1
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

    private fun handleServiceBind(s: XposedService) {
        service = s
        prefs = s.getRemotePreferences(PREFS)
        frameworkOk = true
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
        } else if (page == 1) {
            runSelfCheck()
        }
    }

    // ---------------- profile / prefs ----------------

    private fun loadFromPrefs() {
        val p = prefs ?: return
        profile = ProfileCatalog.fromJsonString(p.getString(KEY_PROFILE, null))
        echoText = p.getString(KEY_IP_ECHO_URL, DEFAULT_IP_ECHO_URL)
            ?: DEFAULT_IP_ECHO_URL
        geoText = p.getString(KEY_IP_GEO_URL, DEFAULT_IP_GEO_URL)
            ?: DEFAULT_IP_GEO_URL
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
        if (scope == null) {
            scopeText = "框架未提供列表，请在框架里确认已勾选目标应用"
            selfScoped = false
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
        val primaryExit = readExitReadings()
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
                SignalCollector.isHooked())
    }

    private fun refreshSelfStatus() {
        when {
            SignalCollector.isHooked() -> {
                selfText = "已注入自身进程，自检现读即目标应用会读到的伪装值"
                selfOk = true
            }
            selfScoped -> {
                selfText = "已勾选自身作用域，重启本应用后自检现读生效"
                selfOk = false
            }
            else -> {
                selfText = "未注入自身进程：勾选 musemask 自身作用域后，" +
                        "自检才能现读伪装值（不需要另装任何应用）"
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
        try {
            s.requestScope(
                listOf(packageName),
                object : XposedService.OnScopeEventListener {
                    override fun onScopeRequestApproved(
                        approved: MutableList<String>
                    ) {
                        scopeHint = "已勾选自身作用域，重启本应用后自检现读生效"
                        Log.i(TAG, "scope request approved: $approved")
                        refreshScopeStatus()
                    }

                    override fun onScopeRequestFailed(reason: String) {
                        scopeHint = "请求未通过（$reason），" +
                                "请到框架里手动勾选 musemask 自身"
                        Log.i(TAG, "scope request failed: $reason")
                        refreshScopeStatus()
                    }
                }
            )
            scopeHint = "已向框架请求勾选自身作用域…"
        } catch (t: Throwable) {
            scopeHint = "请求失败，请到框架里手动勾选 musemask 自身"
            Log.i(TAG, "scope request error: $t")
        }
    }

    private fun removeScopeSelf() {
        val s = service ?: return
        try {
            s.removeScope(listOf(packageName))
            scopeHint = "已取消自身作用域（重启本应用后自检走目标进程上报）"
            Log.i(TAG, "scope removed self")
            refreshScopeStatus()
        } catch (t: Throwable) {
            Log.i(TAG, "scope remove error: $t")
        }
    }

    /** Newest full-signal snapshot reported by a target process. */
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
        val ts = System.currentTimeMillis()
        val echo = echoText.trim()
        val geo = geoText.trim()
        prefsRef.edit()
            .putString(KEY_IP_ECHO_URL, echo)
            .putString(KEY_IP_GEO_URL, geo)
            .putLong(KEY_IP_REQUEST_TS, ts)
            .apply()
        // Long-lived target processes may hold a stale prefs
        // snapshot; also nudge each scoped app directly.
        try {
            readScope()?.forEach { pkg ->
                if (pkg == packageName) return@forEach
                val i = Intent("com.an.musemask.EXIT_CHECK")
                i.setPackage(pkg)
                i.putExtra("ts", ts)
                i.putExtra("echo", echo)
                i.putExtra("geo", geo)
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
            r.pkg = key.removePrefix("exit_reading_")
            try {
                val o = JSONObject(value)
                r.ip = o.optString("ip", "")
                r.country = o.optString("country", "").uppercase(Locale.US)
                r.ts = o.optLong("ts", 0)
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

    // ---------------- self-check (self-scope based) ----------------

    private data class Row(
        val label: String,
        val value: String,
        val state: Int, // 0 pass, 1 fail, 2 unknown
        val source: String,
    )

    private var permAsked = false

    private fun runSelfCheck() {
        if (checking) return
        if (SignalCollector.isHooked()) {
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
                    renderSelfCheck(report, SRC_SELF, null)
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
            renderSelfCheck(
                fb, if (fb != null) SRC_FALLBACK else SRC_NONE,
                fb?.optString("pkg")
            )
            refreshScopeStatus()
        }
    }

    private fun renderSelfCheck(
        report: JSONObject?,
        sourceKind: Int,
        fallbackPkg: String?
    ) {
        val p = profile
        val profileCountry = p.country.uppercase(Locale.US)
        // Only scoped targets count: readings attributed to
        // packages outside the scope (e.g. packages merely
        // loaded into a hooked process) must not drive the
        // contradiction check.
        val scopeNow = readScope()
        val exits = readExitReadings().filter {
            scopeNow == null || scopeNow.contains(it.pkg)
        }
        val all = ArrayList<Row>()

        // Exit-country contradiction (target-process readings).
        // The dev probe package's own exit route is a test
        // artifact, so real targets win when one has a fresh
        // reading. This process never reports an exit reading.
        val primary = exits.filter { it.pkg != packageName && it.pkg != PROBE_PKG }
            .firstOrNull { it.state == 0 }
            ?: exits.firstOrNull { it.state == 0 }
        if (primary == null) {
            val note = if (exits.isEmpty()) "未检测（目标应用尚未完成出口检测）"
            else exits[0].note + "（" + exits[0].pkg + "）"
            all.add(Row("矛盾检测 · 出口国家 vs 画像国家", note, 2, "目标进程上报"))
        } else {
            val match = primary.country == profileCountry
            var value = (if (match) "一致" else "不一致") + "：出口" +
                    countryZh(primary.country) + "，画像" + countryZh(profileCountry)
            if (!match) {
                val preset = ProfileCatalog.PRESETS.firstOrNull {
                    it.country.equals(primary.country, ignoreCase = true)
                }
                value += if (preset != null) "，建议切换到「" + preset.label + "」预设"
                else "，建议切换到" + countryZh(primary.country) +
                        "对应国家的预设或手动调整画像"
            }
            all.add(
                Row(
                    "矛盾检测 · 出口国家 vs 画像国家", value, if (match) 0 else 1,
                    "目标进程上报 · " + appLabel(primary.pkg) + " " +
                            relTime(primary.ts) + "上报"
                )
            )
        }

        // Timezone vs longitude: read timezone against profile longitude.
        val readTz = report?.optString("tzId", "") ?: ""
        val diffProfile = p.copy()
        if (readTz.isNotEmpty()) diffProfile.tzId = readTz
        val diff = ProfileCatalog.tzLongitudeDiffHours(diffProfile)
        val signalSrc = when (sourceKind) {
            SRC_SELF -> "本机现读"
            SRC_FALLBACK -> "目标进程上报"
            else -> "画像配置"
        }
        all.add(
            Row(
                "矛盾检测 · 时区 vs 经度",
                if (diff <= 2.5) "偏差约 " + String.format(Locale.US, "%.1f", diff) +
                        " 小时，在正常范围内"
                else "偏差约 " + String.format(Locale.US, "%.1f", diff) +
                        " 小时，时区与坐标对不上",
                if (diff <= 2.5) 0 else 1,
                signalSrc
            )
        )

        // SIM country contradiction from the signal report.
        val simCountry = report?.optString("simCountryIso", "")
            ?.uppercase(Locale.US) ?: ""
        all.add(
            Row(
                "矛盾检测 · 运营商 vs 画像国家",
                when {
                    report == null -> "未检测（自检未注入）"
                    simCountry.isEmpty() -> "未检测"
                    simCountry == profileCountry ->
                        "一致：运营商国家" + countryZh(simCountry)
                    else -> "不一致：运营商国家" + countryZh(simCountry) +
                            "，画像国家" + countryZh(profileCountry)
                },
                when {
                    report == null -> 2
                    simCountry.isEmpty() -> 2
                    simCountry == profileCountry -> 0
                    else -> 1
                },
                signalSrc
            )
        )

        // Per-package exit readings.
        if (exits.isEmpty()) {
            all.add(
                Row(
                    "目标应用出口 IP", "暂无读数：点「请求刷新出口」后打开目标应用",
                    2, "目标进程上报"
                )
            )
        } else {
            for (r in exits) {
                all.add(
                    Row(
                        "出口 IP（" + appLabel(r.pkg) + "）",
                        if (r.state == 0) countryZh(r.country) + " · " +
                                relTime(r.ts) + "由该应用上报（" + r.ip + "）"
                        else r.note,
                        r.state, "目标进程上报"
                    )
                )
            }
        }

        // Local signals: only from a hooked process (own live
        // read, or a target snapshot). Unhooked real readings
        // are never shown.
        when (sourceKind) {
            SRC_SELF -> {
                all.addAll(signalRows(report!!, self = true))
                val fails = all.count { it.state == 1 }
                summaryText = if (fails == 0) "自检完成：未发现矛盾项"
                else "自检完成：" + fails + " 项不一致，请看红点行"
                summaryFails = fails
            }
            SRC_FALLBACK -> {
                all.add(
                    Row(
                        "自检注入", "本应用进程未被注入，下面是目标应用「" +
                                appLabel(fallbackPkg ?: "") + "」上报的读数。" +
                                "在框架作用域里勾选 musemask 自身并重启本应用后，" +
                                "自检改为本机现读（不需要另装任何应用）",
                        2, "目标进程上报"
                    )
                )
                all.addAll(signalRows(report!!, self = false))
                val fails = all.count { it.state == 1 }
                summaryText = if (fails == 0) "自检完成（目标进程上报）：未发现矛盾项"
                else "自检完成（目标进程上报）：" + fails + " 项不一致，请看红点行"
                summaryFails = fails
            }
            else -> {
                all.add(
                    Row(
                        "自检注入", "本应用进程未被注入，且暂无目标应用上报的读数。" +
                                "请在框架（Vector / LSPosed）作用域里勾选 musemask 自身" +
                                "（主页有「请求勾选自身」按钮），重启本应用后点「刷新读数」。" +
                                "为避免误导，这里不展示未注入时的真实读数",
                        2, "本机现读"
                    )
                )
                summaryText = "自检未注入，本地信号未检测"
                summaryFails = -2
            }
        }
        rows = all
        val log = StringBuilder("selfcheck profile=" + p.id + "\n")
        for (r in all) {
            log.append(r.label).append('=').append(r.value)
                .append(" state=").append(r.state).append('\n')
        }
        Log.i(TAG, log.toString())
    }

    private fun signalRows(report: JSONObject, self: Boolean): List<Row> {
        val p = profile
        val whenText = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
            .format(Date(report.optLong("ts", 0)))
        val src = if (self) "本机现读 · " + whenText
        else "目标进程上报 · " + appLabel(report.optString("pkg", "")) +
                " · " + relTime(report.optLong("ts", 0))
        val rows = ArrayList<Row>()
        if (self) {
            rows.add(Row("自检注入", "已生效，下面的读数就是目标应用会读到的", 0, src))
        }

        if (!report.optBoolean("locGranted")) {
            rows.add(
                Row(
                    "定位",
                    if (self) "本应用未获定位权限，请授予定位权限后重试"
                    else "上报的目标应用未获定位权限",
                    2, src
                )
            )
        } else if (!report.optBoolean("hasLoc")) {
            rows.add(Row("定位", "暂无读数", 2, src))
        } else {
            val lat = report.optDouble("lat")
            val lng = report.optDouble("lng")
            val dist = haversineKm(lat, lng, p.lat, p.lng)
            rows.add(
                Row(
                    "定位",
                    p.label + "附近（纬度 " + String.format(Locale.US, "%.5f", lat) +
                            "，经度 " + String.format(Locale.US, "%.5f", lng) +
                            "，距画像点 " + String.format(Locale.US, "%.2f", dist) +
                            " 公里）",
                    if (dist < 1) 0 else 1, src
                )
            )
        }

        val satsTotal = report.optInt("satsTotal", -1)
        rows.add(
            if (satsTotal < 0) Row("卫星", "暂无读数", 2, src)
            else Row(
                "卫星", satsTotal.toString() + " 颗，其中 " +
                        report.optInt("satsUsed", 0) + " 颗参与定位",
                if (satsTotal > 0) 0 else 2, src
            )
        )

        val tz = report.optString("tzId", "")
        rows.add(Row("时区", tzZh(tz) + "（" + tz + "）", if (tz == p.tzId) 0 else 1, src))
        val zone = report.optString("zoneId", "")
        rows.add(
            Row(
                "时区标识（ZoneId）", tzZh(zone) + "（" + zone + "）",
                if (zone == p.tzId) 0 else 1, src
            )
        )
        val loc = report.optString("localeTag", "")
        rows.add(
            Row(
                "语言", langZh(loc) + "（" + loc + "）",
                if (loc == p.languageTag) 0 else 1, src
            )
        )

        val op = report.optString("simOperator", "")
        rows.add(
            Row(
                "运营商（SIM）",
                report.optString("simOperatorName", "") + "（" +
                        countryZh(report.optString("simCountryIso", "")) +
                        "，MCC/MNC " + op + "）",
                if (p.carrier.mccMnc() == op) 0 else 1, src
            )
        )
        val subs = report.optJSONArray("subs")
        val subsText = if (subs == null || subs.length() == 0) "无读数"
        else subs.length().toString() + " 条 · " +
                subs.optJSONObject(0)?.optString("name", "") + "（" +
                countryZh(subs.optJSONObject(0)?.optString("country", "") ?: "") + "）"
        rows.add(
            Row(
                "订阅列表", subsText,
                if (subs != null && subs.length() == 1) 0 else 1, src
            )
        )

        val model = report.optString("model", "")
        rows.add(
            Row(
                "机型", p.device().label,
                if (model == p.device().model) 0 else 1, src
            )
        )
        val fingerprint = report.optString("fingerprint", "")
        rows.add(
            Row(
                "系统指纹",
                (if (fingerprint == p.device().fingerprint) "与机型预设一致"
                else "与机型预设不一致") + "（" + fingerprint + "）",
                if (fingerprint == p.device().fingerprint) 0 else 1, src
            )
        )
        val patch = report.optString("patch", "")
        rows.add(
            Row(
                "安全补丁", patchZh(patch) + "（" + patch + "）",
                if (patch == p.device().securityPatch) 0 else 1, src
            )
        )

        val ssid = report.optString("wifiSsid", "")
        rows.add(
            Row(
                "Wi-Fi", "已连接「" + ssid + "」，信号 " +
                        report.optInt("wifiRssi", 0) + " dBm",
                if (ssid == p.wifiSsid) 0 else 1, src
            )
        )
        val scanCount = report.optInt("scanCount", -1)
        rows.add(
            Row(
                "附近 Wi-Fi",
                if (scanCount < 0) "无读数" else "可见 " + scanCount + " 个网络",
                if (scanCount >= 2) 0 else 2, src
            )
        )

        val cellsCount = report.optInt("cellsCount", -1)
        val rat = report.optString("cellRat", "")
        val cellMccMnc = report.optString("cellMccMnc", "")
        val cellDetail = when {
            cellsCount < 0 -> "无读数"
            rat == "LTE" -> cellsCount.toString() + " 个基站信号 · 主基站 4G（LTE），运营商 " +
                    p.carrier.name + "（" + countryZh(p.carrier.country) +
                    "，ci=" + report.optLong("cellCi", 0) +
                    "，tac=" + report.optInt("cellTac", 0) + "）"
            rat == "NR" -> cellsCount.toString() + " 个基站信号 · 主基站 5G（NR，nci=" +
                    report.optLong("cellCi", 0) +
                    "，tac=" + report.optInt("cellTac", 0) + "）"
            else -> cellsCount.toString() + " 个基站信号"
        }
        rows.add(
            Row(
                "基站", cellDetail,
                when {
                    cellsCount <= 0 -> 2
                    cellMccMnc == p.carrier.mccMnc() -> 0
                    else -> 1
                }, src
            )
        )

        val vpn = report.optBoolean("vpnTransport")
        rows.add(
            Row(
                "VPN 痕迹", if (vpn) "发现 VPN 痕迹" else "未发现 VPN 痕迹",
                if (vpn) 1 else 0, src
            )
        )
        val ifaces = ArrayList<String>()
        report.optJSONArray("interfaces")?.let { arr ->
            for (i in 0 until arr.length()) ifaces.add(arr.optString(i))
        }
        val hasTun = ifaces.any { it.contains("tun") }
        rows.add(
            Row(
                "网络接口",
                (if (hasTun) "发现 VPN 网卡" else "未发现 VPN 网卡") +
                        "（" + ifaces.joinToString("、") + "）",
                if (hasTun) 1 else 0, src
            )
        )
        val proxy = report.optBoolean("proxyPresent")
        rows.add(
            Row(
                "系统代理", if (proxy) "发现系统代理" else "未发现系统代理",
                if (proxy) 1 else 0, src
            )
        )

        val level = report.optString("widevine", "")
        rows.add(
            Row(
                "Widevine 安全等级",
                level + if (level == "L1") "（最高等级）" else "",
                if (level == "L1") 0 else 1, src
            )
        )
        return rows
    }

    // ---------------- UI ----------------

    @Composable
    private fun App() {
        MiuixTheme(controller = remember {
            ThemeController(ColorSchemeMode.System)
        }) {
            val scrollBehavior = MiuixScrollBehavior()
            Scaffold(
                topBar = {
                    TopAppBar(
                        title = when (page) {
                            1 -> "一致性自检"
                            2 -> "设置"
                            3 -> "使用引导"
                            4 -> "关于"
                            else -> "Muse 伪装"
                        },
                        scrollBehavior = scrollBehavior,
                    )
                },
                bottomBar = { CapsuleNav() },
            ) { padding ->
                val mod = Modifier.fillMaxHeight()
                    .nestedScroll(scrollBehavior.nestedScrollConnection)
                when (page) {
                    1 -> SelfCheckPage(mod, padding)
                    2 -> SettingsPage(mod, padding)
                    3 -> GuidePage(mod, padding)
                    4 -> AboutPage(mod, padding)
                    else -> HomePage(mod, padding)
                }
            }
        }
    }

    /**
     * Floating capsule bottom navigation (HyperGreeze style):
     * a rounded pill floating above the content, the selected
     * tab carries a grey capsule background.
     */
    @Composable
    private fun CapsuleNav() {
        val scheme = MiuixTheme.colorScheme
        Box(
            modifier = Modifier.fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth()
                    .shadow(8.dp, RoundedCornerShape(50.dp))
                    .background(scheme.surfaceContainer, RoundedCornerShape(50.dp))
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
            ) {
                CapsuleItem(
                    selected = page == 0 || page == 3 || page == 4,
                    icon = MiuixIcons.Home,
                    label = "主页",
                ) { page = 0 }
                CapsuleItem(
                    selected = page == 1,
                    icon = MiuixIcons.Ok,
                    label = "自检",
                ) {
                    page = 1
                    if (prefs != null) runSelfCheck()
                }
                CapsuleItem(
                    selected = page == 2,
                    icon = MiuixIcons.Settings,
                    label = "设置",
                ) { page = 2 }
            }
        }
    }

    @Composable
    private fun CapsuleItem(
        selected: Boolean,
        icon: androidx.compose.ui.graphics.vector.ImageVector,
        label: String,
        onClick: () -> Unit,
    ) {
        val scheme = MiuixTheme.colorScheme
        Column(
            modifier = Modifier.clip(RoundedCornerShape(50.dp))
                .background(
                    if (selected) scheme.surfaceContainerHighest
                    else Color.Transparent
                )
                .clickable { onClick() }
                .padding(horizontal = 22.dp, vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = scheme.onSurface,
            )
            Text(text = label, fontSize = 11.sp)
        }
    }

    private fun versionName(): String = try {
        packageManager.getPackageInfo(packageName, 0).versionName ?: "1.0.0"
    } catch (e: Exception) {
        "1.0.0"
    }

    @Composable
    private fun HomePage(
        modifier: Modifier,
        padding: androidx.compose.foundation.layout.PaddingValues,
    ) {
        val scheme = MiuixTheme.colorScheme
        val dark = scheme.background.luminance() < 0.5f
        val activated = frameworkOk && targetCount > 0
        LazyColumn(modifier = modifier, contentPadding = padding) {
            item {
                Card(
                    modifier = Modifier.padding(horizontal = 12.dp)
                        .padding(top = 4.dp),
                    colors = top.yukonga.miuix.kmp.basic.CardDefaults.defaultColors(
                        color = if (activated) {
                            if (dark) Color(0xFF14301F) else Color(0xFFE3F4E7)
                        } else {
                            if (dark) Color(0xFF381D1B) else Color(0xFFFBE9E7)
                        }
                    ),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(18.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier.size(52.dp)
                                .background(
                                    if (activated) GREEN else RED, CircleShape
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = if (activated) "✓" else "!",
                                color = Color.White,
                                fontSize = 28.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        Column(modifier = Modifier.padding(start = 14.dp)) {
                            Text(
                                text = if (activated) "已激活" else "未激活",
                                fontSize = 20.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = "musemask v" + versionName() + " · " +
                                        if (frameworkOk) frameworkText
                                        else "框架未连接",
                                fontSize = 13.sp,
                            )
                            if (!activated && frameworkOk) {
                                Text(
                                    text = "尚未勾选作用域应用",
                                    fontSize = 13.sp,
                                )
                            }
                        }
                    }
                }
            }
            item {
                SmallTitle(text = "当前状态")
                Card(modifier = Modifier.padding(horizontal = 12.dp)) {
                    BasicComponent(
                        title = "当前画像",
                        summary = profile.label + " · " + profile.carrier.name +
                                " · " + profile.device().label,
                    )
                    BasicComponent(title = "作用域应用", summary = scopeText)
                    BasicComponent(title = "出口 IP", summary = exitSummary)
                    BasicComponent(
                        title = "自检注入",
                        summary = selfText,
                        endActions = {
                            Text(
                                text = if (selfOk) "已注入" else "未注入",
                                color = if (selfOk) GREEN else RED,
                                fontSize = 13.sp,
                            )
                        },
                    )
                    if (!selfOk && !selfScoped) {
                        Column(modifier = Modifier.padding(16.dp)) {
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
            item {
                SmallTitle(text = "功能")
                Card(modifier = Modifier.padding(horizontal = 12.dp)) {
                    ArrowPreference(
                        title = "一致性自检",
                        summary = summaryText,
                        onClick = {
                            page = 1
                            if (prefs != null) runSelfCheck()
                        },
                    )
                    ArrowPreference(
                        title = "画像与开关设置",
                        summary = "地区预设、坐标、信号开关",
                        onClick = { page = 2 },
                    )
                    ArrowPreference(
                        title = "使用引导",
                        summary = "勾选作用域、选画像、自检三步",
                        onClick = { page = 3 },
                    )
                    ArrowPreference(
                        title = "关于",
                        summary = "版本、许可证与致谢",
                        onClick = { page = 4 },
                    )
                }
            }
        }
    }

    @Composable
    private fun AboutPage(
        modifier: Modifier,
        padding: androidx.compose.foundation.layout.PaddingValues,
    ) {
        LazyColumn(modifier = modifier, contentPadding = padding) {
            item {
                SmallTitle(text = "关于 musemask")
                Card(modifier = Modifier.padding(horizontal = 12.dp)) {
                    BasicComponent(
                        title = "musemask",
                        summary = "带自检的地区画像工具：把目标应用读到的定位、时区、" +
                                "语言、运营商、基站、机型与网络痕迹成套伪装成一个自洽的地区画像，" +
                                "并在自检页逐项核对、指出矛盾。",
                    )
                    BasicComponent(
                        title = "版本",
                        summary = "v" + versionName() + "（versionCode 100）",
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

    @Composable
    private fun SettingsPage(
        modifier: Modifier,
        padding: androidx.compose.foundation.layout.PaddingValues,
    ) {
        LazyColumn(modifier = modifier, contentPadding = padding) {
            item {
                SmallTitle(text = "画像预设")
                Card(modifier = Modifier.padding(horizontal = 12.dp)) {
                    ProfileCatalog.PRESETS.forEachIndexed { idx, preset ->
                        BasicComponent(
                            title = flagOf(preset.country) + " " + preset.label,
                            summary = tzZh(preset.tzId) + " · " +
                                    preset.carrier.name + " · " +
                                    langZh(preset.languageTag),
                            endActions = {
                                if (!customSelected && presetIndex == idx) {
                                    Icon(
                                        imageVector = MiuixIcons.Ok,
                                        contentDescription = "已选",
                                        tint = GREEN,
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
                                    imageVector = MiuixIcons.Ok,
                                    contentDescription = "已选",
                                    tint = GREEN,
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
                SmallTitle(text = "定位与地区")
                Card(modifier = Modifier.padding(horizontal = 12.dp)) {
                    SwitchRow("loc", "定位伪装")
                    SwitchRow("tz", "时区 / 语言")
                    SwitchRow("sim", "SIM / 运营商")
                    SwitchRow("cell", "基站伪装")
                }
            }
            item {
                SmallTitle(text = "网络痕迹")
                Card(modifier = Modifier.padding(horizontal = 12.dp)) {
                    SwitchRow("vpn", "隐藏 VPN / 代理痕迹")
                    SwitchRow("wifi", "Wi-Fi 伪装")
                }
            }
            item {
                SmallTitle(text = "设备")
                Card(modifier = Modifier.padding(horizontal = 12.dp)) {
                    SwitchRow("device", "机型伪装（含 Widevine L1）")
                }
                Text(
                    text = "开关与画像修改后，重启目标应用生效。\n" +
                            "自检页在本应用进程现读伪装值（需在框架作用域里勾选 musemask 自身），" +
                            "就是目标应用会读到的值；未勾选自身时自检显示目标应用上报的读数。",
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

    @Composable
    private fun SelfCheckPage(
        modifier: Modifier,
        padding: androidx.compose.foundation.layout.PaddingValues,
    ) {
        LazyColumn(modifier = modifier, contentPadding = padding) {
            item {
                SmallTitle(text = "目标应用出口 IP")
                Card(modifier = Modifier.padding(horizontal = 12.dp)) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                            text = "出口在每个目标应用自己的进程内检测（按应用分流代理时才准，" +
                                    "模块自己进程的出口不算数）。出口读数是缓存值：点「请求刷新出口」后，" +
                                    "目标应用下次运行（或正在运行时几秒内）查询并上报，页面显示读数时间，" +
                                    "超过 1 小时标「已过期」。只在你请求刷新后查询，不做后台周期查询；" +
                                    "查不到显示「未检测」，不会假装通过。本地信号（定位/时区/SIM 等）" +
                                    "在本应用进程现读（需勾选 musemask 自身作用域），点「刷新读数」可重读；" +
                                    "未勾选自身时显示目标应用上报的读数。",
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
                        if (exitHint.isNotEmpty()) {
                            Text(
                                text = exitHint, fontSize = 13.sp,
                                modifier = Modifier.padding(top = 10.dp),
                            )
                        }
                        Spacer(Modifier.height(14.dp))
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
                    }
                }
            }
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
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                )
                Card(modifier = Modifier.padding(horizontal = 12.dp)) {
                    Column {
                        rows.forEachIndexed { index, row ->
                            if (index > 0) RowDivider()
                            CheckRow(row)
                        }
                        if (rows.isEmpty()) {
                            BasicComponent(
                                title = "尚无读数",
                                summary = "点「刷新读数」后现读一遍",
                            )
                        }
                        if (!selfOk && !selfScoped) {
                            Column(modifier = Modifier.padding(16.dp)) {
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
    private fun CheckRow(row: Row) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Box(
                modifier = Modifier.padding(top = 5.dp).size(8.dp)
                    .background(
                        when (row.state) {
                            0 -> GREEN
                            1 -> RED
                            else -> GREY
                        }, CircleShape
                    )
            )
            Column(modifier = Modifier.padding(start = 12.dp)) {
                Text(text = row.label, fontSize = 16.sp)
                Text(text = row.value, fontSize = 13.sp)
                Text(text = "来源：" + row.source, fontSize = 11.sp)
            }
        }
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
    private fun GuidePage(
        modifier: Modifier,
        padding: androidx.compose.foundation.layout.PaddingValues,
    ) {
        LazyColumn(modifier = modifier, contentPadding = padding) {
            item {
                SmallTitle(text = "当前状态")
                Card(modifier = Modifier.padding(horizontal = 12.dp)) {
                    BasicComponent(
                        title = "框架连接",
                        summary = if (frameworkOk) frameworkText else "框架未连接",
                    )
                    BasicComponent(title = "作用域", summary = scopeText)
                    BasicComponent(title = "自检注入", summary = selfText)
                }
            }
            item {
                SmallTitle(text = "第一步 · 勾选作用域")
                Card(modifier = Modifier.padding(horizontal = 12.dp)) {
                    BasicComponent(
                        title = "勾选目标应用",
                        summary = "在框架（Vector / LSPosed）的模块作用域里，勾选任意要伪装的应用。" +
                                "模块对任意应用生效，效果取决于目标应用读哪些信号。",
                    )
                    BasicComponent(
                        title = "勾选 musemask 自身",
                        summary = "自检页在本应用进程现读伪装值，需要框架把钩子注入本应用：" +
                                "在作用域里一并勾选 musemask 自身（不需要另装任何应用）。" +
                                "未勾选时自检只显示目标应用上报的读数，并给出引导。",
                    )
                    if (!selfOk && !selfScoped) {
                        Column(modifier = Modifier.padding(16.dp)) {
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
                                "勾选自身后重启本应用，自检现读生效。",
                    )
                }
            }
            item {
                SmallTitle(text = "第二步 · 选画像")
                Card(modifier = Modifier.padding(horizontal = 12.dp)) {
                    BasicComponent(
                        title = "预设成套切换",
                        summary = "在设置页选地区预设，坐标、时区、语言、运营商与基站会成套切换；" +
                                "坐标可手动改，改动后保存并重启目标应用。",
                    )
                    BasicComponent(
                        title = "画像与出口对齐",
                        summary = "画像国家应与目标应用的代理出口国家一致。" +
                                "自检页的矛盾检测会直接指出不一致，并建议切换到对应预设。",
                    )
                }
            }
            item {
                SmallTitle(text = "第三步 · 自检")
                Card(modifier = Modifier.padding(horizontal = 12.dp)) {
                    BasicComponent(
                        title = "本地信号现读",
                        summary = "勾选自身作用域后，打开自检页时本应用进程现读定位、时区、SIM、" +
                                "基站、机型、Wi-Fi 等信号（就是目标应用会读到的值），" +
                                "每行标注来源与时间，绿点一致、红点矛盾、灰点未检测。" +
                                "未勾选自身时显示目标应用上报的最近读数。",
                    )
                    BasicComponent(
                        title = "出口 IP 在目标进程内测",
                        summary = "点「请求刷新出口」后，目标应用在自己的进程内查询出口并上报，" +
                                "按应用分流代理时读数才准。读数超过 1 小时标「已过期」。",
                    )
                }
            }
            item {
                SmallTitle(text = "双开 / 多用户")
                Card(modifier = Modifier.padding(horizontal = 12.dp)) {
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
        private const val PREFS = "musemask"
        private const val KEY_PROFILE = "profile_json"
        private const val KEY_IP_ECHO_URL = "ip_echo_url"
        private const val KEY_IP_GEO_URL = "ip_geo_url"
        private const val KEY_IP_REQUEST_TS = "ip_check_request_ts"
        private const val DEFAULT_IP_ECHO_URL = "https://api.ipify.org?format=json"
        private const val DEFAULT_IP_GEO_URL = "https://ipapi.co/{ip}/json/"
        private const val EXIT_READING_MAX_AGE_MS = 60L * 60 * 1000
        private const val PROBE_PKG = "com.an.musemask.test"
        private const val SRC_SELF = 0
        private const val SRC_FALLBACK = 1
        private const val SRC_NONE = 2
        private val SWITCH_KEYS = listOf("loc", "tz", "sim", "cell", "vpn", "wifi", "device")

        private val GREEN = Color(0xFF30D158)
        private val RED = Color(0xFFFF453A)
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
