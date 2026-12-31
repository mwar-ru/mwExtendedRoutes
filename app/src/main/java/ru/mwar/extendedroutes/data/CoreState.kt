package ru.mwar.extendedroutes.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

data class PendingChangeRecord(
    val requiresRestart: Boolean,
    val timestampMs: Long,
    val profileId: String,
    val profileName: String,
    val summary: String,
    val beforeBase: String,
    val beforeProxies: String,
    val beforeRules: String,
    val beforeRoutingMode: String = RoutingMode.RULE.key,
    val beforeMultiProxyMode: String = MultiProxyMode.CHAIN.key,
    val beforeGlobalGroup: String = "",
    val beforeGlobalChain: List<String> = emptyList(),
    val beforeAppsOnlyBlacklist: Boolean = true,
    val beforeAppsOnlyProxyTarget: String = "",
    val beforeAppsOnlyBlacklistPackages: List<String> = emptyList(),
    val beforeQuicBlockMode: String? = null,
    val beforeQuicBlockDomains: List<String>? = null,
    val beforeQuicExcludeDomains: List<String>? = null,
    val beforeIpv6Intercept: Boolean? = null
) {
    fun formattedDateTime(): String = runCatching {
        SimpleDateFormat("dd.MM.yyyy HH:mm:ss", Locale.getDefault()).format(Date(timestampMs))
    }.getOrDefault("")

    fun beforeCombinedYaml(): String =
        ru.mwar.extendedroutes.data.ConfigParts(beforeBase, beforeProxies, beforeRules).combineToConfigYaml()

    fun toJson(): JSONObject = JSONObject().apply {
        put("requiresRestart", requiresRestart)
        put("timestampMs", timestampMs)
        put("profileId", profileId)
        put("profileName", profileName)
        put("summary", summary)
        put("beforeBase", beforeBase)
        put("beforeProxies", beforeProxies)
        put("beforeRules", beforeRules)
        put("beforeRoutingMode", beforeRoutingMode)
        put("beforeMultiProxyMode", beforeMultiProxyMode)
        put("beforeGlobalGroup", beforeGlobalGroup)
        put("beforeGlobalChain", JSONArray(beforeGlobalChain))
        put("beforeAppsOnlyBlacklist", beforeAppsOnlyBlacklist)
        put("beforeAppsOnlyProxyTarget", beforeAppsOnlyProxyTarget)
        put("beforeAppsOnlyBlacklistPackages", JSONArray(beforeAppsOnlyBlacklistPackages))
        if (beforeQuicBlockMode != null) put("beforeQuicBlockMode", beforeQuicBlockMode)
        if (beforeQuicBlockDomains != null) put("beforeQuicBlockDomains", JSONArray(beforeQuicBlockDomains))
        if (beforeQuicExcludeDomains != null) put("beforeQuicExcludeDomains", JSONArray(beforeQuicExcludeDomains))
        if (beforeIpv6Intercept != null) put("beforeIpv6Intercept", beforeIpv6Intercept)
    }

    companion object {
        fun fromJson(obj: JSONObject?): PendingChangeRecord? {
            if (obj == null) return null
            val ts = obj.optLong("timestampMs", 0L)
            if (ts <= 0L) return null
            val chainArr = obj.optJSONArray("beforeGlobalChain")
            val chain = mutableListOf<String>()
            if (chainArr != null) {
                for (i in 0 until chainArr.length()) {
                    chainArr.optString(i).trim().takeIf { it.isNotEmpty() }?.let { chain.add(it) }
                }
            }
            val blArr = obj.optJSONArray("beforeAppsOnlyBlacklistPackages")
            val blPkgs = mutableListOf<String>()
            if (blArr != null) {
                for (i in 0 until blArr.length()) {
                    blArr.optString(i).trim().takeIf { it.isNotEmpty() }?.let { blPkgs.add(it) }
                }
            }
            val qMode = if (obj.has("beforeQuicBlockMode")) obj.optString("beforeQuicBlockMode", "").takeIf { it.isNotBlank() } else null
            val qDomains = if (obj.has("beforeQuicBlockDomains")) {
                val arr = obj.optJSONArray("beforeQuicBlockDomains")
                if (arr != null) (0 until arr.length()).mapNotNull { arr.optString(it).trim().takeIf(String::isNotEmpty) } else emptyList()
            } else null
            val qExcludes = if (obj.has("beforeQuicExcludeDomains")) {
                val arr = obj.optJSONArray("beforeQuicExcludeDomains")
                if (arr != null) (0 until arr.length()).mapNotNull { arr.optString(it).trim().takeIf(String::isNotEmpty) } else emptyList()
            } else null
            val bIpv6 = if (obj.has("beforeIpv6Intercept")) obj.optBoolean("beforeIpv6Intercept", true) else null
            return PendingChangeRecord(
                requiresRestart = obj.optBoolean("requiresRestart", false),
                timestampMs = ts,
                profileId = obj.optString("profileId", ""),
                profileName = obj.optString("profileName", ""),
                summary = obj.optString("summary", ""),
                beforeBase = obj.optString("beforeBase", ""),
                beforeProxies = obj.optString("beforeProxies", ""),
                beforeRules = obj.optString("beforeRules", ""),
                beforeRoutingMode = obj.optString("beforeRoutingMode", RoutingMode.RULE.key),
                beforeMultiProxyMode = obj.optString("beforeMultiProxyMode", MultiProxyMode.CHAIN.key),
                beforeGlobalGroup = obj.optString("beforeGlobalGroup", ""),
                beforeGlobalChain = chain,
                beforeAppsOnlyBlacklist = obj.optBoolean("beforeAppsOnlyBlacklist", true),
                beforeAppsOnlyProxyTarget = obj.optString("beforeAppsOnlyProxyTarget", ""),
                beforeAppsOnlyBlacklistPackages = blPkgs,
                beforeQuicBlockMode = qMode,
                beforeQuicBlockDomains = qDomains,
                beforeQuicExcludeDomains = qExcludes,
                beforeIpv6Intercept = bIpv6
            )
        }
    }
}

data class CoreLogItem(
    val time: String,
    val level: String,
    val tag: String,
    val message: String
)

data class CoreErrorBannerEvent(
    val seq: Long,
    val source: String,
    val message: String,
    val configLine: Int? = null
)

enum class RoutingMode(val key: String, val label: String) {
    RULE("rule", "По правилам"),
    APPS_ONLY("apps_only", "Приложения"),
    GLOBAL("global", "Весь трафик"),
    DIRECT("direct", "Напрямую");

    companion object {
        fun fromKey(key: String?): RoutingMode =
            entries.firstOrNull { it.key == key } ?: RULE
    }
}

enum class DnsEnhancedMode(val key: String, val label: String) {
    FAKE_IP("fake-ip", "Быстрый (fake-ip)"),
    REDIR_HOST("redir-host", "Совместимый (redir-host)");

    companion object {
        fun fromKey(key: String?): DnsEnhancedMode =
            entries.firstOrNull { it.key.equals(key?.trim(), ignoreCase = true) } ?: FAKE_IP
    }
}

enum class MultiProxyMode(val key: String, val label: String) {
    CHAIN("chain", "Цепочка"),
    PRIORITY("priority", "Приоритет");

    companion object {
        fun fromKey(key: String?): MultiProxyMode =
            entries.firstOrNull { it.key.equals(key?.trim(), ignoreCase = true) } ?: CHAIN
    }
}

enum class AppThemeMode(val key: String, val label: String) {
    SYSTEM("system", "Системная"),
    LIGHT("light", "Светлая"),
    DARK("dark", "Тёмная");

    companion object {
        fun fromKey(key: String?): AppThemeMode =
            entries.firstOrNull { it.key == key } ?: SYSTEM
    }
}

enum class QuicBlockMode(val key: String, val label: String) {
    OFF("off", "Выкл"),
    SELECTED("selected", "По списку"),
    ALL("all", "Весь QUIC");

    companion object {
        fun fromKey(key: String?): QuicBlockMode =
            entries.firstOrNull { it.key.equals(key?.trim(), ignoreCase = true) } ?: SELECTED
    }
}

data class CoreUiState(
    val running: Boolean = false,
    val connectedSinceMs: Long = 0L,
    val statusText: String = "Остановлен",
    val coreInfo: String = "libmwcore.so (MetaCubeX/mihomo)",
    val protectedSockets: Long = 0,
    val cachedPackages: Int = 0,
    val byeDpiRunning: Boolean = false,
    val byeDpiStatus: String = "Остановлен",
    val byeDpiSmartAutoRunning: Boolean = false,
    val byeDpiSmartStatus: String = "",
    val byeDpiLiveTestProgressDone: Int = 0,
    val byeDpiLiveTestProgressTotal: Int = 0,
    val byeDpiStrategyRevision: Long = 0L,
    val tgWsRunning: Boolean = false,
    val tgWsStatus: String = "Отключён (v1.12.0)",
    val pwdttRunning: Boolean = false,
    val pwdttStatus: String = "Не настроен",
    val configNeedsRestart: Boolean = false,
    val autoStartOnOpen: Boolean = false,
    val autoStartOnBoot: Boolean = false,
    val lanBypassEnabled: Boolean = true,
    val ipv6InterceptEnabled: Boolean = true,
    val activeNetworkLabel: String = "",
    val routingMode: RoutingMode = RoutingMode.RULE,
    val dnsEnhancedMode: DnsEnhancedMode = DnsEnhancedMode.FAKE_IP,
    val multiProxyMode: MultiProxyMode = MultiProxyMode.CHAIN,
    val globalProxyGroup: String = "",
    val globalProxyChain: List<String> = emptyList(),
    val globalSelectedAppsOnly: Boolean = false,
    val appsOnlyBlacklist: Boolean = true,
    val appsOnlyProxyTarget: String = "",
    val appsOnlyBlacklistPackages: List<String> = emptyList(),
    val themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    val useDynamicColors: Boolean = true,
    val accentColorHex: String = "",
    val accentColorHex2: String = "",
    val accentGradientEnabled: Boolean = true,
    val accentApplyToButtons: Boolean = true,
    val accentApplyToSurfaces: Boolean = true,
    val accentButtonsStrength: Int = 85,
    val accentSurfacesStrength: Int = 55,
    val uiScalePercent: Int = 100,
    val autoCheckUpdates: Boolean = true,
    val maxLogs: Int = 300,
    val topologySimTargets: List<String> = emptyList(),
    val topologySimEnabled: Boolean = true,
    val quicBlockMode: QuicBlockMode = QuicBlockMode.SELECTED,
    val quicBlockDomains: List<String> = emptyList(),
    val quicExcludeDomains: List<String> = emptyList(),
    val geoAutoUpdateDays: Int = 0,
    val geoLastUpdatedMs: Long = 0L,
    val subsAutoUpdateHours: Int = 24,
    val hasHotReloadChanges: Boolean = false,
    val hotReloadNotice: String = "",
    val smartRulesUpdateNotice: String = "",
    val smartRulesUpdateDetails: List<String> = emptyList(),
    val configExternalRevision: Long = 0L,
    val pendingChange: PendingChangeRecord? = null,
    val errorBanner: CoreErrorBannerEvent? = null,
    val logs: List<CoreLogItem> = emptyList()
)

object CoreState {
    private const val PREF_NAME = "mw_ui_prefs"
    private const val KEY_MAX_LOGS = "max_log_entries"
    private const val KEY_EDITOR_FONT_SIZE = "editor_font_size_sp"
    private const val KEY_ROUTING_MODE = "routing_mode"
    private const val KEY_DNS_ENHANCED_MODE = "dns_enhanced_mode"
    private const val KEY_MULTI_PROXY_MODE = "multi_proxy_mode"
    private const val KEY_GLOBAL_PROXY_GROUP = "global_proxy_group"
    private const val KEY_GLOBAL_PROXY_CHAIN = "global_proxy_chain"
    private const val KEY_GLOBAL_SELECTED_APPS_ONLY = "global_selected_apps_only"
    private const val KEY_APPS_ONLY_BLACKLIST = "apps_only_blacklist"
    private const val KEY_APPS_ONLY_PROXY_TARGET = "apps_only_proxy_target"
    private const val KEY_APPS_ONLY_BLACKLIST_PACKAGES = "apps_only_blacklist_packages"
    private const val KEY_AUTO_START_ON_OPEN = "auto_start_on_open"
    private const val KEY_AUTO_START_ON_BOOT = "auto_start_on_boot"
    private const val KEY_LAN_BYPASS_ENABLED = "lan_bypass_enabled"
    private const val KEY_IPV6_INTERCEPT_ENABLED = "ipv6_intercept_enabled"
    private const val KEY_THEME_MODE = "app_theme_mode"
    private const val KEY_USE_DYNAMIC_COLORS = "use_dynamic_colors"
    private const val KEY_ACCENT_COLOR_HEX = "accent_color_hex"
    private const val KEY_ACCENT_COLOR_HEX_2 = "accent_color_hex_2"
    private const val KEY_ACCENT_GRADIENT_ENABLED = "accent_gradient_enabled"
    private const val KEY_ACCENT_APPLY_BUTTONS = "accent_apply_buttons"
    private const val KEY_ACCENT_APPLY_SURFACES = "accent_apply_surfaces"
    private const val KEY_ACCENT_BUTTONS_STRENGTH = "accent_buttons_strength"
    private const val KEY_ACCENT_SURFACES_STRENGTH = "accent_surfaces_strength"
    private const val KEY_UI_SCALE_PERCENT = "ui_scale_percent"
    private const val KEY_AUTO_CHECK_UPDATES = "auto_check_updates"
    private const val KEY_TOPOLOGY_SIM_TARGETS = "topology_sim_targets"
    private const val KEY_TOPOLOGY_SIM_ENABLED = "topology_sim_enabled"
    private const val KEY_QUIC_BLOCK_MODE = "quic_block_mode"
    private const val KEY_QUIC_BLOCK_DOMAINS = "quic_block_domains"
    private const val KEY_QUIC_EXCLUDE_DOMAINS = "quic_exclude_domains"
    private const val KEY_GEO_AUTO_UPDATE_DAYS = "geo_auto_update_days"
    private const val KEY_GEO_LAST_UPDATED_MS = "geo_last_updated_ms"
    private const val KEY_SUBS_AUTO_UPDATE_HOURS = "subs_auto_update_hours"
    const val DEFAULT_MAX_LOGS = 300
    const val DEFAULT_EDITOR_FONT_SIZE = 12
    const val DEFAULT_ACCENT_BUTTONS_STRENGTH = 85
    const val DEFAULT_ACCENT_SURFACES_STRENGTH = 55
    const val DEFAULT_UI_SCALE_PERCENT = 100

    private val _state = MutableStateFlow(CoreUiState())
    val state: StateFlow<CoreUiState> = _state.asStateFlow()

    data class SessionHotBaseline(
        val parts: ru.mwar.extendedroutes.data.ConfigParts,
        val routingMode: RoutingMode,
        val multiProxyMode: MultiProxyMode,
        val globalProxyGroup: String,
        val globalProxyChain: List<String>
    )

    @Volatile
    private var sessionBaseline: SessionHotBaseline? = null
    private val sessionHotVersionIds = java.util.Collections.synchronizedList(mutableListOf<String>())

    private val _errorBanner = MutableStateFlow<CoreErrorBannerEvent?>(null)
    val errorBanner: StateFlow<CoreErrorBannerEvent?> = _errorBanner.asStateFlow()

    private val errorBannerCounter = AtomicLong(0L)
    private val protectedSocketsCounter = AtomicLong(0L)
    private val lastProtectedUiPublishMs = AtomicLong(0L)
    private val lastLogUiPublishMs = AtomicLong(0L)
    private val logLock = Any()
    private val logRingBuffer = ArrayDeque<CoreLogItem>()
    @Volatile
    private var uiInForeground: Boolean = true
    private val timeFmt = SimpleDateFormat("HH:mm:ss", Locale.US)

    fun initPrefs(context: Context) {
        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val savedLogs = prefs.getInt(KEY_MAX_LOGS, DEFAULT_MAX_LOGS).coerceIn(50, 20000)
        val savedMode = RoutingMode.fromKey(prefs.getString(KEY_ROUTING_MODE, RoutingMode.RULE.key))
        val savedDnsMode = DnsEnhancedMode.fromKey(prefs.getString(KEY_DNS_ENHANCED_MODE, DnsEnhancedMode.FAKE_IP.key))
        val savedMultiProxyMode = MultiProxyMode.fromKey(prefs.getString(KEY_MULTI_PROXY_MODE, MultiProxyMode.CHAIN.key))
        val savedGlobalGroup = prefs.getString(KEY_GLOBAL_PROXY_GROUP, "").orEmpty()
        val savedGlobalChain = prefs.getString(KEY_GLOBAL_PROXY_CHAIN, "").orEmpty()
            .split("|")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        val savedGlobalSelectedApps = prefs.getBoolean(KEY_GLOBAL_SELECTED_APPS_ONLY, false)
        val savedAppsOnlyBlacklist = prefs.getBoolean(KEY_APPS_ONLY_BLACKLIST, true)
        val savedAppsOnlyProxyTarget = prefs.getString(KEY_APPS_ONLY_PROXY_TARGET, "").orEmpty().trim()
        val savedAppsOnlyBlacklistPkgs = prefs.getString(KEY_APPS_ONLY_BLACKLIST_PACKAGES, "").orEmpty()
            .split("|")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
        val savedAutoStart = prefs.getBoolean(KEY_AUTO_START_ON_OPEN, false)
        val savedAutoStartBoot = prefs.getBoolean(KEY_AUTO_START_ON_BOOT, false)
        val savedLanBypass = prefs.getBoolean(KEY_LAN_BYPASS_ENABLED, true)
        val savedIpv6Intercept = prefs.getBoolean(KEY_IPV6_INTERCEPT_ENABLED, true)
        val savedThemeMode = AppThemeMode.fromKey(prefs.getString(KEY_THEME_MODE, AppThemeMode.SYSTEM.key))
        val savedDynamicColors = prefs.getBoolean(KEY_USE_DYNAMIC_COLORS, true)
        val savedAccentHex = normalizeAccentHex(prefs.getString(KEY_ACCENT_COLOR_HEX, "").orEmpty())
        val savedAccentHex2 = normalizeAccentHex(prefs.getString(KEY_ACCENT_COLOR_HEX_2, "").orEmpty())
        val savedAccentGradient = prefs.getBoolean(KEY_ACCENT_GRADIENT_ENABLED, true)
        val savedAccentButtonsBool = prefs.getBoolean(KEY_ACCENT_APPLY_BUTTONS, true)
        val savedAccentSurfacesBool = if (prefs.contains(KEY_ACCENT_APPLY_SURFACES)) {
            prefs.getBoolean(KEY_ACCENT_APPLY_SURFACES, true)
        } else {
            savedDynamicColors
        }
        val savedButtonsStrength = if (prefs.contains(KEY_ACCENT_BUTTONS_STRENGTH)) {
            prefs.getInt(KEY_ACCENT_BUTTONS_STRENGTH, DEFAULT_ACCENT_BUTTONS_STRENGTH).coerceIn(0, 100)
        } else {
            if (savedAccentButtonsBool) DEFAULT_ACCENT_BUTTONS_STRENGTH else 0
        }
        val savedSurfacesStrength = if (prefs.contains(KEY_ACCENT_SURFACES_STRENGTH)) {
            prefs.getInt(KEY_ACCENT_SURFACES_STRENGTH, DEFAULT_ACCENT_SURFACES_STRENGTH).coerceIn(0, 100)
        } else {
            if (savedAccentSurfacesBool) DEFAULT_ACCENT_SURFACES_STRENGTH else 0
        }
        val savedUiScale = prefs.getInt(KEY_UI_SCALE_PERCENT, DEFAULT_UI_SCALE_PERCENT).coerceIn(65, 150)
        val savedAutoCheckUpdates = prefs.getBoolean(KEY_AUTO_CHECK_UPDATES, true)
        val savedSimTargets = prefs.getString(KEY_TOPOLOGY_SIM_TARGETS, "").orEmpty()
            .split("\n")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
        val savedSimEnabled = prefs.getBoolean(KEY_TOPOLOGY_SIM_ENABLED, true)
        val savedQuicMode = QuicBlockMode.fromKey(prefs.getString(KEY_QUIC_BLOCK_MODE, QuicBlockMode.SELECTED.key))
        val savedQuicDomains = prefs.getString(KEY_QUIC_BLOCK_DOMAINS, "").orEmpty()
            .split("\n")
            .map { it.trim().lowercase(Locale.US) }
            .filter { it.isNotEmpty() }
            .distinct()
        val savedQuicExcludes = prefs.getString(KEY_QUIC_EXCLUDE_DOMAINS, "").orEmpty()
            .split("\n")
            .map { it.trim().lowercase(Locale.US) }
            .filter { it.isNotEmpty() }
            .distinct()
        val savedGeoAutoDays = prefs.getInt(KEY_GEO_AUTO_UPDATE_DAYS, 0).coerceIn(0, 90)
        val savedGeoLastMs = prefs.getLong(KEY_GEO_LAST_UPDATED_MS, 0L).coerceAtLeast(0L)
        val savedSubsAutoHours = prefs.getInt(KEY_SUBS_AUTO_UPDATE_HOURS, 24).coerceIn(0, 720)
        val savedPendingChange = loadPendingChangeFromDisk(context)
        _state.update {
            it.copy(
                maxLogs = savedLogs,
                logs = it.logs.take(savedLogs),
                routingMode = savedMode,
                dnsEnhancedMode = savedDnsMode,
                multiProxyMode = savedMultiProxyMode,
                globalProxyGroup = savedGlobalGroup,
                globalProxyChain = savedGlobalChain,
                globalSelectedAppsOnly = savedGlobalSelectedApps,
                appsOnlyBlacklist = savedAppsOnlyBlacklist,
                appsOnlyProxyTarget = savedAppsOnlyProxyTarget,
                appsOnlyBlacklistPackages = savedAppsOnlyBlacklistPkgs,
                autoStartOnOpen = savedAutoStart,
                autoStartOnBoot = savedAutoStartBoot,
                lanBypassEnabled = savedLanBypass,
                ipv6InterceptEnabled = savedIpv6Intercept,
                themeMode = savedThemeMode,
                useDynamicColors = savedDynamicColors,
                accentColorHex = savedAccentHex,
                accentColorHex2 = savedAccentHex2,
                accentGradientEnabled = savedAccentGradient,
                accentApplyToButtons = savedButtonsStrength > 0,
                accentApplyToSurfaces = savedSurfacesStrength > 0,
                accentButtonsStrength = savedButtonsStrength,
                accentSurfacesStrength = savedSurfacesStrength,
                uiScalePercent = savedUiScale,
                autoCheckUpdates = savedAutoCheckUpdates,
                topologySimTargets = savedSimTargets,
                topologySimEnabled = savedSimEnabled,
                quicBlockMode = savedQuicMode,
                quicBlockDomains = savedQuicDomains,
                quicExcludeDomains = savedQuicExcludes,
                geoAutoUpdateDays = savedGeoAutoDays,
                geoLastUpdatedMs = savedGeoLastMs,
                subsAutoUpdateHours = savedSubsAutoHours,
                pendingChange = savedPendingChange,
                hasHotReloadChanges = savedPendingChange != null && !savedPendingChange.requiresRestart,
                configNeedsRestart = savedPendingChange?.requiresRestart == true || it.configNeedsRestart
            )
        }
    }

    private fun pendingChangeFile(context: Context): File = File(context.filesDir, "pending_hot_change.json")

    fun loadPendingChangeFromDisk(context: Context): PendingChangeRecord? {
        val f = pendingChangeFile(context)
        if (!f.exists()) return null
        return runCatching {
            PendingChangeRecord.fromJson(JSONObject(f.readText(Charsets.UTF_8)))
        }.getOrNull()
    }

    fun persistPendingChange(context: Context, record: PendingChangeRecord?) {
        runCatching {
            val f = pendingChangeFile(context)
            if (record == null) {
                if (f.exists()) f.delete()
            } else {
                f.writeText(record.toJson().toString(), Charsets.UTF_8)
            }
        }
        _state.update {
            it.copy(
                pendingChange = record,
                hasHotReloadChanges = record != null && !record.requiresRestart,
                hotReloadNotice = if (record == null) "" else it.hotReloadNotice,
                configNeedsRestart = if (record != null) record.requiresRestart else false
            )
        }
    }

    private fun normalizeYamlForCompare(yaml: String): String =
        yaml.replace("\r\n", "\n").replace("\r", "\n").trimEnd()

    fun isRevertedToPendingBaseline(currentParts: ru.mwar.extendedroutes.data.ConfigParts): Boolean {
        val st = _state.value
        val pc = st.pendingChange ?: return false
        val beforeYaml = pc.beforeCombinedYaml()
        if (beforeYaml.isBlank()) return false
        if (normalizeYamlForCompare(currentParts.combineToConfigYaml()) != normalizeYamlForCompare(beforeYaml)) {
            return false
        }
        if (st.multiProxyMode != MultiProxyMode.fromKey(pc.beforeMultiProxyMode)) return false
        if (pc.beforeGlobalGroup.isNotBlank() && st.globalProxyGroup != pc.beforeGlobalGroup) return false
        if (st.globalProxyChain != pc.beforeGlobalChain) return false
        if (st.appsOnlyBlacklist != pc.beforeAppsOnlyBlacklist) return false
        if (st.appsOnlyProxyTarget != pc.beforeAppsOnlyProxyTarget) return false
        if (st.appsOnlyBlacklistPackages != pc.beforeAppsOnlyBlacklistPackages) return false
        if (pc.beforeQuicBlockMode != null && st.quicBlockMode != QuicBlockMode.fromKey(pc.beforeQuicBlockMode)) return false
        if (pc.beforeQuicBlockDomains != null && st.quicBlockDomains != pc.beforeQuicBlockDomains) return false
        if (pc.beforeQuicExcludeDomains != null && st.quicExcludeDomains != pc.beforeQuicExcludeDomains) return false
        if (pc.beforeIpv6Intercept != null && st.ipv6InterceptEnabled != pc.beforeIpv6Intercept) return false
        return true
    }

    fun checkAndClearManualRollback(
        context: Context,
        currentParts: ru.mwar.extendedroutes.data.ConfigParts
    ): Boolean {
        if (!isRevertedToPendingBaseline(currentParts)) return false
        persistPendingChange(context, null)
        setSmartRulesUpdateNotice("")
        appendLog("INFO", "Config", "Обнаружен ручной возврат к исходной конфигурации — уведомление об изменениях снято")
        return true
    }

    /**
     * Фиксирует изменение конфига (на горячую или требующее перезапуска).
     * Если уже есть активная незакрытая запись отката — сохраняет исходный before-снимок
     * (чтобы пользователь мог откатиться к состоянию ДО всей серии изменений), обновляя дату, профиль и флаг restart.
     * Если текущее состояние совпало с before-снимком — автоматически снимает уведомление как ручной откат.
     */
    fun recordPendingChange(
        context: Context,
        requiresRestart: Boolean,
        beforeParts: ru.mwar.extendedroutes.data.ConfigParts,
        profileId: String,
        profileName: String,
        summary: String,
        beforeRoutingMode: RoutingMode = _state.value.routingMode,
        beforeMultiProxyMode: MultiProxyMode = _state.value.multiProxyMode,
        beforeGlobalGroup: String = _state.value.globalProxyGroup,
        beforeGlobalChain: List<String> = _state.value.globalProxyChain,
        beforeAppsOnlyBlacklist: Boolean = _state.value.appsOnlyBlacklist,
        beforeAppsOnlyProxyTarget: String = _state.value.appsOnlyProxyTarget,
        beforeAppsOnlyBlacklistPackages: List<String> = _state.value.appsOnlyBlacklistPackages,
        beforeQuicBlockMode: QuicBlockMode = _state.value.quicBlockMode,
        beforeQuicBlockDomains: List<String> = _state.value.quicBlockDomains,
        beforeQuicExcludeDomains: List<String> = _state.value.quicExcludeDomains,
        beforeIpv6Intercept: Boolean = _state.value.ipv6InterceptEnabled,
        currentParts: ru.mwar.extendedroutes.data.ConfigParts? = null
    ) {
        val existing = _state.value.pendingChange ?: loadPendingChangeFromDisk(context)
        if (existing != null && currentParts != null && checkAndClearManualRollback(context, currentParts)) {
            return
        }
        val merged = if (existing != null) {
            existing.copy(
                requiresRestart = existing.requiresRestart || requiresRestart,
                timestampMs = System.currentTimeMillis(),
                profileId = profileId.ifBlank { existing.profileId },
                profileName = profileName.ifBlank { existing.profileName },
                summary = summary.ifBlank { existing.summary },
                beforeQuicBlockMode = existing.beforeQuicBlockMode ?: beforeQuicBlockMode.key,
                beforeQuicBlockDomains = existing.beforeQuicBlockDomains ?: beforeQuicBlockDomains,
                beforeQuicExcludeDomains = existing.beforeQuicExcludeDomains ?: beforeQuicExcludeDomains,
                beforeIpv6Intercept = existing.beforeIpv6Intercept ?: beforeIpv6Intercept
            )
        } else {
            PendingChangeRecord(
                requiresRestart = requiresRestart,
                timestampMs = System.currentTimeMillis(),
                profileId = profileId,
                profileName = profileName.ifBlank { "Основной" },
                summary = summary.ifBlank { if (requiresRestart) "Изменения конфига" else "Горячие изменения" },
                beforeBase = beforeParts.base,
                beforeProxies = beforeParts.proxies,
                beforeRules = beforeParts.rules,
                beforeRoutingMode = beforeRoutingMode.key,
                beforeMultiProxyMode = beforeMultiProxyMode.key,
                beforeGlobalGroup = beforeGlobalGroup,
                beforeGlobalChain = beforeGlobalChain,
                beforeAppsOnlyBlacklist = beforeAppsOnlyBlacklist,
                beforeAppsOnlyProxyTarget = beforeAppsOnlyProxyTarget,
                beforeAppsOnlyBlacklistPackages = beforeAppsOnlyBlacklistPackages,
                beforeQuicBlockMode = beforeQuicBlockMode.key,
                beforeQuicBlockDomains = beforeQuicBlockDomains,
                beforeQuicExcludeDomains = beforeQuicExcludeDomains,
                beforeIpv6Intercept = beforeIpv6Intercept
            )
        }
        persistPendingChange(context, merged)
    }

    /** Очищает уведомление об изменениях ИСКЛЮЧИТЕЛЬНО при явном действии на главной странице (Стоп/Перезапуск/Откат). */
    fun clearPendingChangeFromHome(context: Context) {
        persistPendingChange(context, null)
    }

    fun setTopologySimTargets(context: Context, targets: List<String>) {
        val clean = targets.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_TOPOLOGY_SIM_TARGETS, clean.joinToString("\n"))
            .apply()
        _state.update { it.copy(topologySimTargets = clean) }
    }

    fun setTopologySimEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_TOPOLOGY_SIM_ENABLED, enabled)
            .apply()
        _state.update { it.copy(topologySimEnabled = enabled) }
    }

    fun setGeoAutoUpdateDays(context: Context, days: Int) {
        val clamped = days.coerceIn(0, 90)
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_GEO_AUTO_UPDATE_DAYS, clamped)
            .apply()
        _state.update { it.copy(geoAutoUpdateDays = clamped) }
    }

    fun setGeoLastUpdatedMs(context: Context, ts: Long) {
        val clamped = ts.coerceAtLeast(0L)
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .putLong(KEY_GEO_LAST_UPDATED_MS, clamped)
            .apply()
        _state.update { it.copy(geoLastUpdatedMs = clamped) }
    }

    fun setSubsAutoUpdateHours(context: Context, hours: Int) {
        val clamped = hours.coerceIn(0, 720)
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_SUBS_AUTO_UPDATE_HOURS, clamped)
            .apply()
        _state.update { it.copy(subsAutoUpdateHours = clamped) }
    }

    fun captureSessionBaseline(parts: ru.mwar.extendedroutes.data.ConfigParts, clearPendingNotice: Boolean = false) {
        val st = _state.value
        sessionBaseline = SessionHotBaseline(
            parts = parts,
            routingMode = st.routingMode,
            multiProxyMode = st.multiProxyMode,
            globalProxyGroup = st.globalProxyGroup,
            globalProxyChain = st.globalProxyChain
        )
        if (clearPendingNotice) {
            sessionHotVersionIds.clear()
            _state.update { it.copy(hasHotReloadChanges = false, hotReloadNotice = "") }
        }
    }

    fun clearSessionBaseline(clearPendingNotice: Boolean = false) {
        sessionBaseline = null
        if (clearPendingNotice) {
            sessionHotVersionIds.clear()
            _state.update { it.copy(hasHotReloadChanges = false, hotReloadNotice = "") }
        }
    }

    fun getSessionBaseline(): SessionHotBaseline? = sessionBaseline

    fun recordSessionHotVersionId(versionId: String) {
        if (versionId.isNotBlank() && sessionBaseline != null) {
            synchronized(sessionHotVersionIds) {
                if (versionId !in sessionHotVersionIds) {
                    sessionHotVersionIds.add(versionId)
                }
            }
        }
    }

    fun takeSessionHotVersionIds(): Set<String> {
        synchronized(sessionHotVersionIds) {
            val copy = sessionHotVersionIds.toSet()
            sessionHotVersionIds.clear()
            return copy
        }
    }

    fun refreshHotReloadState(
        currentParts: ru.mwar.extendedroutes.data.ConfigParts,
        notice: String = "",
        context: Context? = null
    ) {
        if (context != null && checkAndClearManualRollback(context, currentParts)) {
            return
        }
        val base = sessionBaseline
        val st = _state.value
        val persistedHot = st.pendingChange != null && !st.pendingChange.requiresRestart
        val changed = persistedHot || (st.running && base != null && (
            normalizeYamlForCompare(base.parts.combineToConfigYaml()) != normalizeYamlForCompare(currentParts.combineToConfigYaml()) ||
                base.multiProxyMode != st.multiProxyMode ||
                base.globalProxyGroup != st.globalProxyGroup ||
                base.globalProxyChain != st.globalProxyChain
            ))
        _state.update {
            it.copy(
                hasHotReloadChanges = changed,
                hotReloadNotice = if (notice.isNotBlank() && changed) notice else if (changed) it.hotReloadNotice else ""
            )
        }
    }

    fun setHotReloadNotice(notice: String) {
        _state.update { it.copy(hotReloadNotice = notice) }
    }

    fun setSmartRulesUpdateNotice(notice: String, details: List<String> = emptyList()) {
        _state.update { it.copy(smartRulesUpdateNotice = notice, smartRulesUpdateDetails = details) }
    }

    fun bumpConfigExternalRevision() {
        _state.update { it.copy(configExternalRevision = it.configExternalRevision + 1L) }
    }

    fun getEditorFontSize(context: Context): Int {
        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        return prefs.getInt(KEY_EDITOR_FONT_SIZE, DEFAULT_EDITOR_FONT_SIZE).coerceIn(8, 28)
    }

    fun setEditorFontSize(context: Context, sizeSp: Int): Int {
        val clamped = sizeSp.coerceIn(8, 28)
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_EDITOR_FONT_SIZE, clamped)
            .apply()
        return clamped
    }

    fun setMaxLogs(context: Context, limit: Int) {
        val clamped = limit.coerceIn(50, 20000)
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_MAX_LOGS, clamped)
            .apply()
        _state.update { it.copy(maxLogs = clamped, logs = it.logs.take(clamped)) }
    }

    fun setConfigNeedsRestart(needed: Boolean) {
        _state.update { it.copy(configNeedsRestart = needed) }
    }

    fun setAutoStartOnOpen(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_AUTO_START_ON_OPEN, enabled)
            .apply()
        _state.update { it.copy(autoStartOnOpen = enabled) }
    }

    fun setAutoStartOnBoot(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_AUTO_START_ON_BOOT, enabled)
            .apply()
        _state.update { it.copy(autoStartOnBoot = enabled) }
    }

    fun setLanBypassEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_LAN_BYPASS_ENABLED, enabled)
            .apply()
        _state.update { it.copy(lanBypassEnabled = enabled) }
    }

    fun setIpv6InterceptEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_IPV6_INTERCEPT_ENABLED, enabled)
            .apply()
        _state.update { it.copy(ipv6InterceptEnabled = enabled) }
    }

    fun setActiveNetworkLabel(label: String) {
        _state.update { it.copy(activeNetworkLabel = label) }
    }

    fun setRoutingMode(context: Context, mode: RoutingMode) {
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_ROUTING_MODE, mode.key)
            .apply()
        _state.update { it.copy(routingMode = mode) }
    }

    fun setDnsEnhancedMode(context: Context, mode: DnsEnhancedMode) {
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_DNS_ENHANCED_MODE, mode.key)
            .apply()
        _state.update { it.copy(dnsEnhancedMode = mode) }
    }

    fun setMultiProxyMode(context: Context, mode: MultiProxyMode) {
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_MULTI_PROXY_MODE, mode.key)
            .apply()
        _state.update { it.copy(multiProxyMode = mode) }
    }

    fun setQuicBlockConfig(
        context: Context,
        mode: QuicBlockMode = _state.value.quicBlockMode,
        domains: List<String> = _state.value.quicBlockDomains,
        excludes: List<String> = _state.value.quicExcludeDomains
    ) {
        val cleanDomains = domains.map { ProxyLinkParser.normalizeQuicDomain(it) }.filter { it.isNotEmpty() }.distinct()
        val cleanExcludes = excludes.map { ProxyLinkParser.normalizeQuicDomain(it) }.filter { it.isNotEmpty() }.distinct()
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_QUIC_BLOCK_MODE, mode.key)
            .putString(KEY_QUIC_BLOCK_DOMAINS, cleanDomains.joinToString("\n"))
            .putString(KEY_QUIC_EXCLUDE_DOMAINS, cleanExcludes.joinToString("\n"))
            .apply()
        _state.update {
            it.copy(
                quicBlockMode = mode,
                quicBlockDomains = cleanDomains,
                quicExcludeDomains = cleanExcludes
            )
        }
    }

    fun setGlobalProxyGroup(context: Context, groupName: String) {
        val clean = groupName.trim()
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_GLOBAL_PROXY_GROUP, clean)
            .apply()
        _state.update { it.copy(globalProxyGroup = clean) }
    }

    fun setGlobalProxyChain(context: Context, hops: List<String>) {
        val clean = hops.map { it.trim() }.filter { it.isNotEmpty() }.take(5)
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_GLOBAL_PROXY_CHAIN, clean.joinToString("|"))
            .apply()
        _state.update { it.copy(globalProxyChain = clean) }
    }

    fun setGlobalSelectedAppsOnly(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_GLOBAL_SELECTED_APPS_ONLY, enabled)
            .apply()
        _state.update { it.copy(globalSelectedAppsOnly = enabled) }
    }

    fun setAppsOnlyBlacklist(context: Context, blacklist: Boolean) {
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_APPS_ONLY_BLACKLIST, blacklist)
            .apply()
        _state.update { it.copy(appsOnlyBlacklist = blacklist) }
    }

    fun setAppsOnlyProxyTarget(context: Context, target: String) {
        val clean = target.trim()
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_APPS_ONLY_PROXY_TARGET, clean)
            .apply()
        _state.update { it.copy(appsOnlyProxyTarget = clean) }
    }

    fun setAppsOnlyBlacklistPackages(context: Context, packages: List<String>) {
        val clean = packages.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_APPS_ONLY_BLACKLIST_PACKAGES, clean.joinToString("|"))
            .apply()
        _state.update { it.copy(appsOnlyBlacklistPackages = clean) }
    }

    fun setThemeMode(context: Context, mode: AppThemeMode) {
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_THEME_MODE, mode.key)
            .apply()
        _state.update { it.copy(themeMode = mode) }
    }

    fun setUseDynamicColors(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_USE_DYNAMIC_COLORS, enabled)
            .apply()
        _state.update { it.copy(useDynamicColors = enabled) }
    }

    fun normalizeAccentHex(raw: String): String {
        val cleaned = raw.trim().removePrefix("#").uppercase(Locale.US)
        if (cleaned.isEmpty()) return ""
        val expanded = when {
            cleaned.length == 3 && cleaned.all { it in "0123456789ABCDEF" } ->
                buildString { cleaned.forEach { append(it); append(it) } }
            cleaned.length == 6 && cleaned.all { it in "0123456789ABCDEF" } -> cleaned
            cleaned.length == 8 && cleaned.all { it in "0123456789ABCDEF" } -> cleaned.substring(2)
            else -> return ""
        }
        return "#$expanded"
    }

    fun setAccentColorHex(context: Context, rawHex: String) {
        val normalized = normalizeAccentHex(rawHex)
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_ACCENT_COLOR_HEX, normalized)
            .apply()
        _state.update { it.copy(accentColorHex = normalized) }
    }

    fun setAccentColorHex2(context: Context, rawHex: String) {
        val normalized = normalizeAccentHex(rawHex)
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_ACCENT_COLOR_HEX_2, normalized)
            .apply()
        _state.update { it.copy(accentColorHex2 = normalized) }
    }

    fun setAccentGradientEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_ACCENT_GRADIENT_ENABLED, enabled)
            .apply()
        _state.update { it.copy(accentGradientEnabled = enabled) }
    }

    fun setAccentApplyToButtons(context: Context, enabled: Boolean) {
        setAccentButtonsStrength(context, if (enabled) DEFAULT_ACCENT_BUTTONS_STRENGTH else 0)
    }

    fun setAccentApplyToSurfaces(context: Context, enabled: Boolean) {
        setAccentSurfacesStrength(context, if (enabled) DEFAULT_ACCENT_SURFACES_STRENGTH else 0)
    }

    fun setAccentButtonsStrength(context: Context, percent: Int) {
        val clamped = percent.coerceIn(0, 100)
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_ACCENT_BUTTONS_STRENGTH, clamped)
            .putBoolean(KEY_ACCENT_APPLY_BUTTONS, clamped > 0)
            .apply()
        _state.update {
            it.copy(
                accentButtonsStrength = clamped,
                accentApplyToButtons = clamped > 0
            )
        }
    }

    fun setAccentSurfacesStrength(context: Context, percent: Int) {
        val clamped = percent.coerceIn(0, 100)
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_ACCENT_SURFACES_STRENGTH, clamped)
            .putBoolean(KEY_ACCENT_APPLY_SURFACES, clamped > 0)
            .apply()
        _state.update {
            it.copy(
                accentSurfacesStrength = clamped,
                accentApplyToSurfaces = clamped > 0
            )
        }
    }

    fun setUiScalePercent(context: Context, percent: Int) {
        val clamped = percent.coerceIn(65, 150)
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_UI_SCALE_PERCENT, clamped)
            .apply()
        _state.update { it.copy(uiScalePercent = clamped) }
    }

    fun setAutoCheckUpdates(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_AUTO_CHECK_UPDATES, enabled)
            .apply()
        _state.update { it.copy(autoCheckUpdates = enabled) }
    }

    fun setRunning(running: Boolean, status: String) {
        _state.update { cur ->
            val nextSince = when {
                !running -> 0L
                cur.connectedSinceMs > 0L -> cur.connectedSinceMs
                else -> System.currentTimeMillis()
            }
            cur.copy(running = running, statusText = status, connectedSinceMs = nextSince)
        }
    }

    @Volatile
    var uiByeDpiTestRunning: Boolean = false

    fun setByeDpiState(running: Boolean, status: String) {
        _state.update { it.copy(byeDpiRunning = running, byeDpiStatus = status) }
    }

    fun setByeDpiSmartState(
        autoRunning: Boolean,
        status: String,
        progressDone: Int = 0,
        progressTotal: Int = 0
    ) {
        _state.update {
            it.copy(
                byeDpiSmartAutoRunning = autoRunning,
                byeDpiSmartStatus = status,
                byeDpiLiveTestProgressDone = progressDone,
                byeDpiLiveTestProgressTotal = progressTotal
            )
        }
    }

    fun bumpByeDpiStrategyRevision() {
        _state.update { it.copy(byeDpiStrategyRevision = it.byeDpiStrategyRevision + 1L) }
    }

    fun setTgWsState(running: Boolean, status: String) {
        _state.update { it.copy(tgWsRunning = running, tgWsStatus = status) }
    }

    fun setPwdttState(running: Boolean, status: String) {
        _state.update { it.copy(pwdttRunning = running, pwdttStatus = status) }
    }

    fun setCoreInfo(info: String) {
        _state.update { it.copy(coreInfo = info) }
    }

    fun setUiForeground(inForeground: Boolean) {
        uiInForeground = inForeground
        if (inForeground) {
            flushPendingUiCounters()
        }
    }

    fun flushPendingUiCounters() {
        val snapshotLogs = synchronized(logLock) { logRingBuffer.toList() }
        val sockCount = protectedSocketsCounter.get()
        val now = android.os.SystemClock.elapsedRealtime()
        lastLogUiPublishMs.set(now)
        lastProtectedUiPublishMs.set(now)
        _state.update { current ->
            val trimmed = snapshotLogs.take(current.maxLogs)
            if (current.protectedSockets == sockCount && current.logs.size == trimmed.size && current.logs.firstOrNull() == trimmed.firstOrNull()) {
                current
            } else {
                current.copy(protectedSockets = sockCount, logs = trimmed)
            }
        }
    }

    fun incProtectedSockets() {
        val count = protectedSocketsCounter.incrementAndGet()
        if (!uiInForeground) return
        val now = android.os.SystemClock.elapsedRealtime()
        val prev = lastProtectedUiPublishMs.get()
        if (now - prev >= 1_500L && lastProtectedUiPublishMs.compareAndSet(prev, now)) {
            _state.update { it.copy(protectedSockets = count) }
        }
    }

    fun setCachedPackages(count: Int) {
        _state.update { it.copy(cachedPackages = count) }
    }

    fun appendLog(level: String, tag: String, message: String) {
        val normLevel = level.uppercase(Locale.US)
        val maxKeep = _state.value.maxLogs.coerceIn(50, 20000)
        val publishSnapshot: List<CoreLogItem>?
        synchronized(logLock) {
            val entry = CoreLogItem(
                time = timeFmt.format(Date()),
                level = normLevel,
                tag = tag,
                message = message
            )
            logRingBuffer.addFirst(entry)
            while (logRingBuffer.size > maxKeep) {
                logRingBuffer.removeLast()
            }
            if (!uiInForeground) {
                publishSnapshot = null
            } else {
                val now = android.os.SystemClock.elapsedRealtime()
                val urgent = normLevel == "ERROR" || normLevel == "WARN"
                val prev = lastLogUiPublishMs.get()
                if (urgent || (now - prev >= 300L && lastLogUiPublishMs.compareAndSet(prev, now))) {
                    lastLogUiPublishMs.set(now)
                    publishSnapshot = logRingBuffer.toList()
                } else {
                    publishSnapshot = null
                }
            }
        }
        if (publishSnapshot != null) {
            val sockCount = protectedSocketsCounter.get()
            _state.update { current ->
                current.copy(
                    logs = publishSnapshot.take(current.maxLogs),
                    protectedSockets = sockCount
                )
            }
        }
    }

    fun reportErrorBanner(source: String, message: String, configLine: Int? = null) {
        val cleanSource = source.trim().ifEmpty { "Прокси" }
        val cleanMessage = message
            .lines()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .joinToString(" · ")
            .take(420)
            .ifEmpty { "Неизвестная ошибка запуска" }
        val seq = errorBannerCounter.incrementAndGet()
        val event = CoreErrorBannerEvent(seq = seq, source = cleanSource, message = cleanMessage, configLine = configLine)
        _errorBanner.value = event
        _state.update {
            it.copy(errorBanner = event)
        }
    }

    fun clearErrorBanner(seq: Long? = null) {
        val currentBanner = _errorBanner.value
        if (currentBanner != null && (seq == null || currentBanner.seq == seq)) {
            _errorBanner.value = null
        }
        _state.update { current ->
            val active = current.errorBanner
            if (active == null) {
                current
            } else if (seq == null || active.seq == seq) {
                current.copy(errorBanner = null)
            } else {
                current
            }
        }
    }

    fun clearLogs() {
        synchronized(logLock) {
            logRingBuffer.clear()
        }
        _state.update { it.copy(logs = emptyList()) }
    }

    val defaultBaseConfigYaml: String = """
# ----------------
# Основные настройки Mihomo (Android Non-Root)
# ----------------
mode: rule
mixed-port: 7897
allow-lan: false
log-level: info
ipv6: false
tcp-concurrent: true
keep-alive-idle: 15
keep-alive-interval: 15
find-process-mode: strict
unified-delay: false

profile:
  store-selected: true
  store-fake-ip: true

# DNS
dns:
  enable: true
  cache-algorithm: arc
  listen: 127.0.0.1:1053
  ipv6: false
  use-hosts: true
  respect-rules: true
  enhanced-mode: fake-ip
  fake-ip-range: 198.18.0.1/16
  fake-ip-filter-mode: blacklist
  fake-ip-filter:
    # Локальные и системные домены
    - "*.lan"
    - "*.local"
    - "+.localdomain"
    - "+.home.arpa"
    - "+.msftconnecttest.com"
    - "+.msftncsi.com"
    - "dns.msftncsi.com"
    - "connectivitycheck.gstatic.com"
    - "time.*.com"
    - "ntp.*.com"
    - "+.pool.ntp.org"
    - "stun.*.*"
    - "stun.*.*.*"
    - "+.stun.*"
    - "+.turn.*"
    # Игры / Xbox / Teredo / звонки
    - "+.xboxlive.com"
    - "+.forza.net"
    - "calls.vk.com"
    - "+.myteam.mail.ru"
    # Исключения
    - "+.r2.cloudflarestorage.com"
    - "+.cmdf5.ru"
    - "+.pythonhosted.org"
  default-nameserver:
    - 77.88.8.8
    - 1.1.1.1
    - 8.8.8.8
  direct-nameserver:
    - 77.88.8.8
    - system
  proxy-server-nameserver:
    - 77.88.8.8
    - https://dns.quad9.net/dns-query
    - 1.1.1.1
    - 8.8.8.8
  nameserver:
    - tls://1.1.1.1:853
    - https://dns.quad9.net/dns-query
    - https://dns.google/dns-query

# Sniffer (извлекает реальные домены из TLS/HTTP/QUIC для правил)
sniffer:
  enable: true
  force-dns-mapping: true
  parse-pure-ip: true
  sniff:
    HTTP:
      ports: [80, 8080-8880]
      override-destination: true
    TLS:
      ports: [443, 8443]
    QUIC:
      ports: [443, 8443]
  skip-domain:
    - "+.lan"
    - "+.local"
    - "+.msftconnecttest.com"
    - "+.push.apple.com"

# Android TUN (file-descriptor подставляется MwVpnService автоматически)
tun:
  enable: true
  stack: gvisor
  endpoint-independent-nat: true
  dns-hijack:
    - "any:53"
    - "tcp://any:53"
  auto-route: false
  auto-detect-interface: false
  strict-route: false
""".trimIndent()

    val defaultProxiesConfigYaml: String = """
# ----------------
# Прокси (подключения — актуальный синтаксис MetaCubeX/mihomo)
# Демо-узлы валидны по синтаксису — замените адреса, порты и ключи на свои
# ----------------
proxies:
  # Встроенный WDTT (TARVIS / VK Teams TURN) добавляется автоматически при включении на вкладке WDTT (без proxy-group)

  # Встроенный ByeDPI (libciadpi.so — обход DPI через локальный SOCKS5)
  - name: "ByeDPI"
    type: socks5
    server: 127.0.0.1
    port: 10809
    udp: false

  # Встроенный TG-WS-Proxy (v1.12.0 — Telegram MTProto over WSS) управляется напрямую с Главной
  # через кнопку «Подключить в Telegram» (tg://socks?server=127.0.0.1&port=10810) и не требует прописывания в YAML.
  # Если вы также используете его в правилах mihomo (режим TUN), узел подставляется в runtime-конфиг автоматически.

  # Демо WireGuard (актуальные поля mihomo: persistent-keepalive, remote-dns-resolve, dns)
  - name: "wgProxy"
    type: wireguard
    server: 198.51.100.10
    port: 51820
    ip: 10.8.0.2/32
    private-key: "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA="
    public-key: "BBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBB="
    mtu: 1420
    persistent-keepalive: 25
    udp: true
    allowed-ips:
      - "0.0.0.0/0"
    remote-dns-resolve: true
    dns:
      - 1.1.1.1
      - 8.8.8.8

  # Демо VLESS + Reality (XTLS-Vision + xudp)
  - name: "vlessProxy"
    type: vless
    server: vless.example.com
    port: 443
    uuid: "00000000-0000-0000-0000-000000000000"
    network: tcp
    tls: true
    udp: true
    flow: "xtls-rprx-vision"
    packet-encoding: xudp
    client-fingerprint: chrome
    servername: google.com
    reality-opts:
      public-key: "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA"
      short-id: "01234567"

  # Демо Hysteria 2 (QUIC / HTTP3)
  - name: "Hysteria2Proxy"
    type: hysteria2
    server: hy2.example.com
    port: 443
    password: "change-me-password"
    sni: hy2.example.com
    skip-cert-verify: false
    alpn:
      - h3

  # Демо AmneziaWG 2.0 (поддерживаются s1..s4, диапазоны h1..h4 и пакеты i1..i5)
  - name: "AmneziaWGProxy"
    type: wireguard
    server: 198.51.100.20
    port: 7443
    ip: 10.10.1.2/32
    private-key: "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA="
    public-key: "BBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBB="
    pre-shared-key: "CCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCC="
    mtu: 1420
    persistent-keepalive: 25
    udp: true
    allowed-ips:
      - "0.0.0.0/0"
    remote-dns-resolve: true
    dns:
      - 1.1.1.1
      - 8.8.8.8
    amnezia-wg-option:
      version: 2 # опционально: 2 для AWG 2.0 (или 3 для AWG 3.0)
      jc: 4
      jmin: 40
      jmax: 70
      s1: 15
      s2: 20
      s3: 25
      s4: 30
      h1: "100000-200000"
      h2: "300000-400000"
      h3: "500000-600000"
      h4: "700000-800000"
      i1: "<b 0xc100000001><rc 1><t><r 1><r 1>"
      i2: "<b 0xc100000003><rc 1><t><r 100><r 1>"
      i3: "<b 0xc000000002><rc 1><t><r 100><r 1>"
      i4: "<b 0xc10000000a><rc 5><t><r 100><r 8>"
      i5: "<b 0xc100000009><rc 1><t><r 100><r 3>"
""".trimIndent()

    val defaultRulesConfigYaml: String = """
# ----------------
# Группы прокси (демо-набор под все шаблоны из «2. Прокси»)
# ----------------
proxy-groups:
  - name: "PROXY"
    type: select
    proxies:
      - "ByeDPI"
      - "vlessProxy"
      - "Hysteria2Proxy"
      - "AmneziaWGProxy"
      - "wgProxy"
      - DIRECT

  - name: "Proxy-ByeDPI"
    type: select
    proxies:
      - "ByeDPI"
      - DIRECT

  - name: "Proxy-VLESS"
    type: select
    proxies:
      - "vlessProxy"
      - DIRECT

  - name: "Proxy-Hysteria2"
    type: select
    proxies:
      - "Hysteria2Proxy"
      - DIRECT

  - name: "Proxy-AmneziaWG"
    type: select
    proxies:
      - "AmneziaWGProxy"
      - "wgProxy"
      - DIRECT

# ----------------
# Правила маршрутизации (Android Non-Root PROCESS-NAME + домены)
# Всё, что блокируется только по DPI (YouTube, Discord, Telegram, Instagram, X, трекеры),
# по умолчанию идёт через Proxy-ByeDPI; сервисы с гео-блоком по IP — через зарубежные прокси.
# Точный ID любого установленного приложения можно скопировать во вкладке «Прилож.»
# ----------------
rules:
  # === Локальная сеть (LAN / SMB / роутер / NAS) — всегда напрямую ===
  - DOMAIN-SUFFIX,local,DIRECT
  - DOMAIN-SUFFIX,lan,DIRECT
  - IP-CIDR,192.168.0.0/16,DIRECT,no-resolve
  - IP-CIDR,10.0.0.0/8,DIRECT,no-resolve
  - IP-CIDR,172.16.0.0/12,DIRECT,no-resolve
  - IP-CIDR,169.254.0.0/16,DIRECT,no-resolve

  # === Российские банки и маркетплейсы — всегда напрямую (DIRECT) ===
  - PROCESS-NAME,ru.sberbankmobile,DIRECT
  - PROCESS-NAME,com.idamob.tinkoff.android,DIRECT
  - PROCESS-NAME,ru.alfabank.mobile.android,DIRECT
  - PROCESS-NAME,ru.vtb24.mobilebanking.android,DIRECT
  - PROCESS-NAME,ru.ozon.app.android,DIRECT
  - PROCESS-NAME,com.wildberries.ru,DIRECT

  # === Приложения через ByeDPI (обход DPI без смены IP) ===
  - PROCESS-NAME,com.google.android.youtube,Proxy-ByeDPI
  - PROCESS-NAME,app.revanced.android.youtube,Proxy-ByeDPI
  - PROCESS-NAME,app.rvx.android.youtube,Proxy-ByeDPI
  - PROCESS-NAME,com.google.android.apps.youtube.music,Proxy-ByeDPI
  - PROCESS-NAME,com.discord,Proxy-ByeDPI
  - PROCESS-NAME,org.telegram.messenger,Proxy-ByeDPI
  - PROCESS-NAME,org.telegram.messenger.web,Proxy-ByeDPI
  - PROCESS-NAME,com.instagram.android,Proxy-ByeDPI
  - PROCESS-NAME,com.facebook.katana,Proxy-ByeDPI
  - PROCESS-NAME,com.instagram.barcelona,Proxy-ByeDPI
  - PROCESS-NAME,com.twitter.android,Proxy-ByeDPI

  # === Приложения с гео-блоком по IP (нужен зарубежный прокси) ===
  - PROCESS-NAME,com.openai.chatgpt,Proxy-Hysteria2
  - PROCESS-NAME,com.anthropic.claude,Proxy-Hysteria2
  - PROCESS-NAME,com.spotify.music,PROXY
  - PROCESS-NAME,com.zhiliaoapp.musically,PROXY

  # === YouTube / Google Video (сайт + CDN через ByeDPI) ===
  - DOMAIN-SUFFIX,youtube.com,Proxy-ByeDPI
  - DOMAIN-SUFFIX,youtu.be,Proxy-ByeDPI
  - DOMAIN-SUFFIX,googlevideo.com,Proxy-ByeDPI
  - DOMAIN-SUFFIX,ytimg.com,Proxy-ByeDPI
  - DOMAIN-SUFFIX,ggpht.com,Proxy-ByeDPI
  - DOMAIN-SUFFIX,youtubei.googleapis.com,Proxy-ByeDPI
  - DOMAIN-SUFFIX,yt3.ggpht.com,Proxy-ByeDPI
  - DOMAIN-SUFFIX,withyoutube.com,Proxy-ByeDPI
  - DOMAIN-SUFFIX,youtube-nocookie.com,Proxy-ByeDPI

  # === Мессенджеры и соцсети с DPI-блокировкой (ByeDPI) ===
  - DOMAIN-SUFFIX,discord.com,Proxy-ByeDPI
  - DOMAIN-SUFFIX,discord.gg,Proxy-ByeDPI
  - DOMAIN-SUFFIX,discordapp.com,Proxy-ByeDPI
  - DOMAIN-SUFFIX,discordapp.net,Proxy-ByeDPI
  - DOMAIN-SUFFIX,discord.media,Proxy-ByeDPI
  - DOMAIN-SUFFIX,discordcdn.com,Proxy-ByeDPI
  - DOMAIN-SUFFIX,telegram.org,Proxy-ByeDPI
  - DOMAIN-SUFFIX,t.me,Proxy-ByeDPI
  - DOMAIN-SUFFIX,tdesktop.com,Proxy-ByeDPI
  - DOMAIN-SUFFIX,telegra.ph,Proxy-ByeDPI
  - DOMAIN-SUFFIX,instagram.com,Proxy-ByeDPI
  - DOMAIN-SUFFIX,cdninstagram.com,Proxy-ByeDPI
  - DOMAIN-SUFFIX,facebook.com,Proxy-ByeDPI
  - DOMAIN-SUFFIX,fbcdn.net,Proxy-ByeDPI
  - DOMAIN-SUFFIX,threads.net,Proxy-ByeDPI
  - DOMAIN-SUFFIX,x.com,Proxy-ByeDPI
  - DOMAIN-SUFFIX,twitter.com,Proxy-ByeDPI
  - DOMAIN-SUFFIX,twimg.com,Proxy-ByeDPI
  - DOMAIN-SUFFIX,t.co,Proxy-ByeDPI

  # === Медиа, музыка и трекеры с DPI-блокировкой (ByeDPI) ===
  - DOMAIN-SUFFIX,soundcloud.com,Proxy-ByeDPI
  - DOMAIN-SUFFIX,sndcdn.com,Proxy-ByeDPI
  - DOMAIN-SUFFIX,rutracker.org,Proxy-ByeDPI
  - DOMAIN-SUFFIX,rutracker.cc,Proxy-ByeDPI
  - DOMAIN-SUFFIX,nnmclub.to,Proxy-ByeDPI
  - DOMAIN-SUFFIX,rutor.info,Proxy-ByeDPI
  - DOMAIN-SUFFIX,hdrezka.ag,Proxy-ByeDPI
  - DOMAIN-SUFFIX,rezka.ag,Proxy-ByeDPI
  - DOMAIN-SUFFIX,medium.com,Proxy-ByeDPI
  - DOMAIN-SUFFIX,patreon.com,Proxy-ByeDPI

  # === AI-сервисы (гео-блок по IP — зарубежный прокси) ===
  - DOMAIN-SUFFIX,openai.com,Proxy-Hysteria2
  - DOMAIN-SUFFIX,chatgpt.com,Proxy-Hysteria2
  - DOMAIN-SUFFIX,claude.ai,Proxy-Hysteria2
  - DOMAIN-SUFFIX,anthropic.com,Proxy-Hysteria2
  - DOMAIN-SUFFIX,gemini.google.com,Proxy-Hysteria2
  - DOMAIN-SUFFIX,aistudio.google.com,Proxy-Hysteria2
  - DOMAIN-SUFFIX,perplexity.ai,Proxy-Hysteria2
  - DOMAIN-SUFFIX,x.ai,Proxy-Hysteria2
  - DOMAIN-SUFFIX,grok.com,Proxy-Hysteria2

  # === Прочие сервисы с гео-блоком (Spotify, TikTok, Dev, игры) ===
  - DOMAIN-SUFFIX,spotify.com,PROXY
  - DOMAIN-SUFFIX,scdn.co,PROXY
  - DOMAIN-SUFFIX,tiktok.com,PROXY
  - DOMAIN-SUFFIX,github.com,Proxy-VLESS
  - DOMAIN-SUFFIX,githubusercontent.com,Proxy-VLESS
  - DOMAIN-SUFFIX,docker.io,Proxy-VLESS
  - DOMAIN-SUFFIX,nexusmods.com,Proxy-AmneziaWG
  - DOMAIN-SUFFIX,steamdb.info,Proxy-AmneziaWG
  - DOMAIN-SUFFIX,supercell.com,Proxy-AmneziaWG

  # === Всё остальное — напрямую ===
  - MATCH,DIRECT
""".trimIndent()

    val defaultConfigYaml: String
        get() = listOf(
            defaultBaseConfigYaml.trim(),
            defaultProxiesConfigYaml.trim(),
            defaultRulesConfigYaml.trim()
        ).joinToString("\n\n") + "\n"
}
