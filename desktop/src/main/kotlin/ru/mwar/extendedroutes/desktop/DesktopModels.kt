package ru.mwar.extendedroutes.desktop

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale

enum class DesktopOs { WINDOWS, LINUX, MAC }

object DesktopPlatform {
    val os: DesktopOs by lazy {
        val name = System.getProperty("os.name").orEmpty().lowercase(Locale.US)
        when {
            name.contains("win") -> DesktopOs.WINDOWS
            name.contains("mac") -> DesktopOs.MAC
            else -> DesktopOs.LINUX
        }
    }
    val isWindows: Boolean get() = os == DesktopOs.WINDOWS
    val isLinux: Boolean get() = os == DesktopOs.LINUX
    val appVersion: String get() = System.getProperty("mw.app.version")?.takeIf { it.isNotBlank() } ?: "0.6.3"
    val githubOwner: String get() = System.getProperty("mw.github.owner")?.takeIf { it.isNotBlank() } ?: "mwar-ru"
    val githubRepo: String get() = System.getProperty("mw.github.repo")?.takeIf { it.isNotBlank() } ?: "mwExtendedRoutes"
    val exeSuffix: String get() = if (isWindows) ".exe" else ""

    val isAdmin: Boolean by lazy {
        runCatching {
            if (isWindows) {
                val p = ProcessBuilder("net", "session").redirectErrorStream(true).start()
                p.inputStream.use { it.readBytes() }
                p.waitFor(3, java.util.concurrent.TimeUnit.SECONDS) && p.exitValue() == 0
            } else {
                val p = ProcessBuilder("id", "-u").redirectErrorStream(true).start()
                val out = p.inputStream.bufferedReader().use { it.readText().trim() }
                p.waitFor(3, java.util.concurrent.TimeUnit.SECONDS) && out == "0"
            }
        }.getOrDefault(false)
    }

    fun relaunchAsAdmin(): Boolean {
        if (!isWindows) return false
        return runCatching {
            val currentExe = ProcessHandle.current().info().command().orElse("").trim()
            val jpackageExe = File(DesktopDirs.appDir, "mwExtendedRoutes.exe")
            val targetExe = when {
                jpackageExe.exists() -> jpackageExe.absolutePath
                currentExe.isNotBlank() -> currentExe
                else -> return@runCatching false
            }
            val safeExe = targetExe.replace("'", "''")
            val safeWd = DesktopDirs.appDir.absolutePath.replace("'", "''")
            val p = ProcessBuilder(
                "powershell.exe", "-NoProfile", "-NonInteractive", "-WindowStyle", "Hidden",
                "-Command", "Start-Process -FilePath '$safeExe' -WorkingDirectory '$safeWd' -Verb RunAs"
            ).redirectErrorStream(true).start()
            p.waitFor(15, java.util.concurrent.TimeUnit.SECONDS) && p.exitValue() == 0
        }.getOrDefault(false)
    }
}

object DesktopDirs {
    val appDir: File by lazy {
        val override = System.getProperty("mw.app.dir")?.takeIf { it.isNotBlank() }
        if (override != null) {
            File(override)
        } else {
            val codeSrc = runCatching {
                File(DesktopDirs::class.java.protectionDomain.codeSource.location.toURI()).parentFile
            }.getOrNull()
            val cwd = File(System.getProperty("user.dir") ?: ".")
            when {
                codeSrc != null && (File(codeSrc, "bin").exists() || File(codeSrc, "zapret").exists()) -> codeSrc
                codeSrc?.parentFile != null && (File(codeSrc.parentFile, "bin").exists() || File(codeSrc.parentFile, "zapret").exists()) -> codeSrc.parentFile
                codeSrc?.parentFile?.parentFile != null && (File(codeSrc.parentFile.parentFile, "bin").exists() || File(codeSrc.parentFile.parentFile, "zapret").exists()) -> codeSrc.parentFile.parentFile
                File(cwd, "bin").exists() || File(cwd, "zapret").exists() -> cwd
                else -> cwd
            }
        }
    }

    val dataDir: File by lazy {
        val base = when (DesktopPlatform.os) {
            DesktopOs.WINDOWS -> {
                val appData = System.getenv("APPDATA")?.takeIf { it.isNotBlank() }
                if (appData != null) File(appData, "mwExtendedRoutes")
                else File(System.getProperty("user.home"), "mwExtendedRoutes")
            }
            else -> {
                val xdg = System.getenv("XDG_CONFIG_HOME")?.takeIf { it.isNotBlank() }
                if (xdg != null) File(xdg, "mwExtendedRoutes")
                else File(System.getProperty("user.home"), ".config/mwExtendedRoutes")
            }
        }
        base.mkdirs()
        base
    }

    val defaultZapretDir: File get() = File(appDir, "zapret")
    val defaultTgWsDir: File get() = File(appDir, "tg-ws-proxy")
    val binDir: File get() = File(appDir, "bin")
    val configFile: File get() = File(dataDir, "config.yaml")
    val settingsFile: File get() = File(dataDir, "settings.json")

    fun resolveBin(name: String): File {
        val withExt = name + DesktopPlatform.exeSuffix
        val direct = File(binDir, withExt)
        if (direct.exists()) return direct
        val inApp = File(appDir, withExt)
        if (inApp.exists()) return inApp
        return direct
    }
}

enum class DesktopRoutingMode(val key: String, val label: String) {
    RULE("rule", "Rules"),
    APPS_ONLY("apps_only", "Приложения"),
    GLOBAL("global", "Global"),
    DIRECT("direct", "Direct");

    companion object {
        fun fromKey(k: String?) = entries.firstOrNull { it.key == k } ?: RULE
    }
}

enum class DesktopDnsEnhancedMode(val key: String, val label: String) {
    FAKE_IP("fake-ip", "fake-ip"),
    REDIR_HOST("redir-host", "redir-host");

    companion object {
        fun fromKey(k: String?) = entries.firstOrNull { it.key.equals(k?.trim(), ignoreCase = true) } ?: FAKE_IP
    }
}

enum class DesktopTrafficMode(val key: String, val label: String) {
    SYSTEM_PROXY("system_proxy", "Системный прокси"),
    TUN("tun", "TUN (весь трафик)");

    companion object {
        fun fromKey(k: String?) = entries.firstOrNull { it.key == k } ?: SYSTEM_PROXY
    }
}

enum class DesktopThemeMode(val key: String, val label: String) {
    SYSTEM("system", "Системная"),
    LIGHT("light", "Светлая"),
    DARK("dark", "Тёмная");

    companion object {
        fun fromKey(k: String?) = entries.firstOrNull { it.key == k } ?: SYSTEM
    }
}

data class DesktopByeDpiPreset(
    val title: String,
    val args: String,
    val description: String = "",
    val isCustom: Boolean = false
)

data class DesktopSettings(
    val routingMode: DesktopRoutingMode = DesktopRoutingMode.RULE,
    val dnsEnhancedMode: DesktopDnsEnhancedMode = DesktopDnsEnhancedMode.FAKE_IP,
    val trafficMode: DesktopTrafficMode = DesktopTrafficMode.SYSTEM_PROXY,
    val mixedPort: Int = 7897,
    val globalSelectedGroup: String = "PROXY",
    val globalProxyChain: List<String> = emptyList(),
    val globalTunnelAppsOnly: Boolean = false,
    val globalTunnelProcesses: List<String> = emptyList(),
    val appsOnlyBlacklist: Boolean = false,
    val appsOnlyProxyTarget: String = "",
    val appsOnlyBlacklistProcesses: List<String> = emptyList(),
    val themeMode: DesktopThemeMode = DesktopThemeMode.DARK,
    val accentColorHex: String = "#2563EB",
    val accentButtonsStrength: Int = 85,
    val accentSurfacesStrength: Int = 55,
    val byeDpiEnabled: Boolean = true,
    val byeDpiPort: Int = 10809,
    val byeDpiArgs: String = "-s1+s --tlsrec 1+s -At -f-1 --ttl 8 -n {sni}",
    val byeDpiSni: String = "gosuslugi.ru",
    val byeDpiFavoriteSnis: List<String> = listOf("gosuslugi.ru", "ya.ru", "vk.com", "st.ozone.ru", "google.com"),
    val byeDpiCustomSnis: List<String> = emptyList(),
    val byeDpiCustomPresets: List<DesktopByeDpiPreset> = emptyList(),
    val byeDpiSyncedPresets: List<DesktopByeDpiPreset> = emptyList(),
    val byeDpiRecentPresets: List<DesktopByeDpiPreset> = emptyList(),
    val byeDpiFavoritePresetKeys: List<String> = emptyList(),
    val dpiTestSites: List<String> = emptyList(),
    val zapretEnabled: Boolean = false,
    val zapretDirPath: String = "",
    val zapretStrategy: String = "general.bat",
    val tgWsEnabled: Boolean = false,
    val tgWsPort: Int = 10810,
    val tgWsDcIps: String = "2:149.154.167.220,4:149.154.167.220",
    val tgWsVerbose: Boolean = false,
    val tgWsUseExternalBinary: Boolean = false,
    val pwdttEnabled: Boolean = false,
    val pwdttPort: Int = 10808,
    val pwdttLink: String = "",
    val deviceName: String = runCatching { java.net.InetAddress.getLocalHost().hostName }.getOrDefault("Desktop"),
    val lanBypassEnabled: Boolean = true,
    val minimizeToTray: Boolean = true,
    val autoStartRouter: Boolean = false,
    val autoSyncFilePath: String = "",
    val activeProfileId: String = "desktop-default",
    val logMaxLines: Int = 500
) {
    fun resolvedZapretDir(): File =
        if (zapretDirPath.isNotBlank()) File(zapretDirPath) else DesktopDirs.defaultZapretDir

    fun resolvedTestSites(): List<String> =
        if (dpiTestSites.isNotEmpty()) dpiTestSites else ZapretManager.DEFAULT_TEST_SITES
}

object DesktopSettingsStore {
    private fun parsePresetsArray(arr: JSONArray?, forceCustom: Boolean = false): List<DesktopByeDpiPreset> {
        if (arr == null) return emptyList()
        val out = mutableListOf<DesktopByeDpiPreset>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val title = o.optString("title", "").trim()
            val args = o.optString("args", "").trim()
            if (title.isNotEmpty() && args.isNotEmpty()) {
                out.add(
                    DesktopByeDpiPreset(
                        title = title,
                        args = args,
                        description = o.optString("description", ""),
                        isCustom = forceCustom || o.optBoolean("isCustom", false)
                    )
                )
            }
        }
        return out
    }

    private fun serializePresetsArray(list: List<DesktopByeDpiPreset>): JSONArray = JSONArray().apply {
        list.forEach { p ->
            put(JSONObject().apply {
                put("title", p.title)
                put("args", p.args)
                put("description", p.description)
                put("isCustom", p.isCustom)
            })
        }
    }

    fun load(): DesktopSettings {
        val f = DesktopDirs.settingsFile
        if (!f.exists()) return DesktopSettings()
        return runCatching {
            val j = JSONObject(f.readText(Charsets.UTF_8))
            val chainArr = j.optJSONArray("globalProxyChain") ?: JSONArray()
            val chain = (0 until chainArr.length()).mapNotNull { chainArr.optString(it).takeIf(String::isNotBlank) }
            val glProcsArr = j.optJSONArray("globalTunnelProcesses") ?: JSONArray()
            val glProcs = (0 until glProcsArr.length()).mapNotNull { glProcsArr.optString(it).trim().takeIf(String::isNotBlank) }.distinct()
            val blArr = j.optJSONArray("appsOnlyBlacklistProcesses") ?: JSONArray()
            val blProcs = (0 until blArr.length()).mapNotNull { blArr.optString(it).trim().takeIf(String::isNotBlank) }.distinct()
            val favSnisArr = j.optJSONArray("byeDpiFavoriteSnis")
            val favSnis = if (favSnisArr != null) {
                (0 until favSnisArr.length()).mapNotNull { favSnisArr.optString(it).trim().takeIf(String::isNotBlank) }.distinct()
            } else DesktopSettings().byeDpiFavoriteSnis
            val custSnisArr = j.optJSONArray("byeDpiCustomSnis") ?: JSONArray()
            val custSnis = (0 until custSnisArr.length()).mapNotNull { custSnisArr.optString(it).trim().takeIf(String::isNotBlank) }.distinct()
            val favPresetArr = j.optJSONArray("byeDpiFavoritePresetKeys") ?: JSONArray()
            val favPresetKeys = (0 until favPresetArr.length()).mapNotNull { favPresetArr.optString(it).trim().takeIf(String::isNotBlank) }.distinct()
            val testSitesArr = j.optJSONArray("dpiTestSites") ?: JSONArray()
            val testSites = (0 until testSitesArr.length()).mapNotNull { testSitesArr.optString(it).trim().takeIf(String::isNotBlank) }.distinct()
            DesktopSettings(
                routingMode = DesktopRoutingMode.fromKey(j.optString("routingMode")),
                dnsEnhancedMode = DesktopDnsEnhancedMode.fromKey(j.optString("dnsEnhancedMode", "fake-ip")),
                trafficMode = DesktopTrafficMode.fromKey(j.optString("trafficMode")),
                mixedPort = j.optInt("mixedPort", 7897).coerceIn(1024, 65535),
                globalSelectedGroup = j.optString("globalSelectedGroup", "PROXY").ifBlank { "PROXY" },
                globalProxyChain = chain,
                globalTunnelAppsOnly = j.optBoolean("globalTunnelAppsOnly", false),
                globalTunnelProcesses = glProcs,
                appsOnlyBlacklist = j.optBoolean("appsOnlyBlacklist", false),
                appsOnlyProxyTarget = j.optString("appsOnlyProxyTarget", "").trim(),
                appsOnlyBlacklistProcesses = blProcs,
                themeMode = DesktopThemeMode.fromKey(j.optString("themeMode", "dark")),
                accentColorHex = j.optString("accentColorHex", "#2563EB"),
                accentButtonsStrength = j.optInt("accentButtonsStrength", 85).coerceIn(0, 100),
                accentSurfacesStrength = j.optInt("accentSurfacesStrength", 55).coerceIn(0, 100),
                byeDpiEnabled = j.optBoolean("byeDpiEnabled", true),
                byeDpiPort = j.optInt("byeDpiPort", 10809).coerceIn(1024, 65535),
                byeDpiArgs = j.optString("byeDpiArgs", "-s1+s --tlsrec 1+s -At -f-1 --ttl 8 -n {sni}"),
                byeDpiSni = j.optString("byeDpiSni", "gosuslugi.ru"),
                byeDpiFavoriteSnis = favSnis,
                byeDpiCustomSnis = custSnis,
                byeDpiCustomPresets = parsePresetsArray(j.optJSONArray("byeDpiCustomPresets"), forceCustom = true),
                byeDpiSyncedPresets = parsePresetsArray(j.optJSONArray("byeDpiSyncedPresets")),
                byeDpiRecentPresets = parsePresetsArray(j.optJSONArray("byeDpiRecentPresets")),
                byeDpiFavoritePresetKeys = favPresetKeys,
                dpiTestSites = testSites,
                zapretEnabled = j.optBoolean("zapretEnabled", false),
                zapretDirPath = j.optString("zapretDirPath", ""),
                zapretStrategy = j.optString("zapretStrategy", "general.bat"),
                tgWsEnabled = j.optBoolean("tgWsEnabled", false),
                tgWsPort = j.optInt("tgWsPort", 10810).coerceIn(1024, 65535),
                tgWsDcIps = j.optString("tgWsDcIps", "2:149.154.167.220,4:149.154.167.220"),
                tgWsVerbose = j.optBoolean("tgWsVerbose", false),
                tgWsUseExternalBinary = j.optBoolean("tgWsUseExternalBinary", false),
                pwdttEnabled = j.optBoolean("pwdttEnabled", false),
                pwdttPort = j.optInt("pwdttPort", 10808).coerceIn(1024, 65535),
                pwdttLink = j.optString("pwdttLink", ""),
                deviceName = j.optString("deviceName", DesktopSettings().deviceName),
                lanBypassEnabled = j.optBoolean("lanBypassEnabled", true),
                minimizeToTray = j.optBoolean("minimizeToTray", true),
                autoStartRouter = j.optBoolean("autoStartRouter", false),
                autoSyncFilePath = j.optString("autoSyncFilePath", ""),
                activeProfileId = j.optString("activeProfileId", "desktop-default").ifBlank { "desktop-default" },
                logMaxLines = j.optInt("logMaxLines", 500).coerceIn(100, 5000)
            )
        }.getOrDefault(DesktopSettings())
    }

    fun save(s: DesktopSettings) {
        val j = JSONObject().apply {
            put("routingMode", s.routingMode.key)
            put("dnsEnhancedMode", s.dnsEnhancedMode.key)
            put("trafficMode", s.trafficMode.key)
            put("mixedPort", s.mixedPort)
            put("globalSelectedGroup", s.globalSelectedGroup)
            put("globalProxyChain", JSONArray(s.globalProxyChain))
            put("globalTunnelAppsOnly", s.globalTunnelAppsOnly)
            put("globalTunnelProcesses", JSONArray(s.globalTunnelProcesses))
            put("appsOnlyBlacklist", s.appsOnlyBlacklist)
            put("appsOnlyProxyTarget", s.appsOnlyProxyTarget)
            put("appsOnlyBlacklistProcesses", JSONArray(s.appsOnlyBlacklistProcesses))
            put("themeMode", s.themeMode.key)
            put("accentColorHex", s.accentColorHex)
            put("accentButtonsStrength", s.accentButtonsStrength)
            put("accentSurfacesStrength", s.accentSurfacesStrength)
            put("byeDpiEnabled", s.byeDpiEnabled)
            put("byeDpiPort", s.byeDpiPort)
            put("byeDpiArgs", s.byeDpiArgs)
            put("byeDpiSni", s.byeDpiSni)
            put("byeDpiFavoriteSnis", JSONArray(s.byeDpiFavoriteSnis))
            put("byeDpiCustomSnis", JSONArray(s.byeDpiCustomSnis))
            put("byeDpiCustomPresets", serializePresetsArray(s.byeDpiCustomPresets))
            put("byeDpiSyncedPresets", serializePresetsArray(s.byeDpiSyncedPresets))
            put("byeDpiRecentPresets", serializePresetsArray(s.byeDpiRecentPresets))
            put("byeDpiFavoritePresetKeys", JSONArray(s.byeDpiFavoritePresetKeys))
            put("dpiTestSites", JSONArray(s.dpiTestSites))
            put("zapretEnabled", s.zapretEnabled)
            put("zapretDirPath", s.zapretDirPath)
            put("zapretStrategy", s.zapretStrategy)
            put("tgWsEnabled", s.tgWsEnabled)
            put("tgWsPort", s.tgWsPort)
            put("tgWsDcIps", s.tgWsDcIps)
            put("tgWsVerbose", s.tgWsVerbose)
            put("tgWsUseExternalBinary", s.tgWsUseExternalBinary)
            put("pwdttEnabled", s.pwdttEnabled)
            put("pwdttPort", s.pwdttPort)
            put("pwdttLink", s.pwdttLink)
            put("deviceName", s.deviceName)
            put("lanBypassEnabled", s.lanBypassEnabled)
            put("minimizeToTray", s.minimizeToTray)
            put("autoStartRouter", s.autoStartRouter)
            put("autoSyncFilePath", s.autoSyncFilePath)
            put("activeProfileId", s.activeProfileId)
            put("logMaxLines", s.logMaxLines)
        }
        DesktopDirs.settingsFile.writeText(j.toString(2), Charsets.UTF_8)
    }

    fun exportSharedJsonV1(settings: DesktopSettings, configYaml: String): String {
        val profile = JSONObject().apply {
            put("id", settings.activeProfileId)
            put("name", "Desktop (${settings.deviceName})")
            put("configYaml", configYaml)
            put("routingMode", settings.routingMode.key)
            put("byeDpiEnabled", settings.byeDpiEnabled)
            put("byeDpiArgs", settings.byeDpiArgs)
            put("byeDpiSni", settings.byeDpiSni)
        }
        val root = JSONObject().apply {
            put("schemaVersion", 1)
            put("updatedAt", System.currentTimeMillis())
            put("profiles", JSONArray().put(profile))
            put("deviceBindings", JSONObject().put(settings.deviceName, settings.activeProfileId))
            put("backupExtras", JSONObject().apply {
                put("systemSettings", JSONObject().apply {
                    put("lanBypassEnabled", settings.lanBypassEnabled)
                    put("themeMode", settings.themeMode.key)
                    put("accentColorHex", settings.accentColorHex)
                    put("accentButtonsStrength", settings.accentButtonsStrength)
                    put("accentSurfacesStrength", settings.accentSurfacesStrength)
                    put("appsOnlyBlacklist", settings.appsOnlyBlacklist)
                    put("appsOnlyProxyTarget", settings.appsOnlyProxyTarget)
                    put("appsOnlyBlacklistPackages", JSONArray(settings.appsOnlyBlacklistProcesses))
                })
                put("tgWsSettings", JSONObject().apply {
                    put("enabled", settings.tgWsEnabled)
                    put("port", settings.tgWsPort)
                    put("dcIps", settings.tgWsDcIps)
                    put("verbose", settings.tgWsVerbose)
                })
                put("zapretSettings", JSONObject().apply {
                    put("enabled", settings.zapretEnabled)
                    put("dirPath", settings.zapretDirPath)
                    put("strategy", settings.zapretStrategy)
                })
            })
        }
        return root.toString(2)
    }

    fun importSharedJsonV1(rawJson: String, current: DesktopSettings): Pair<DesktopSettings, String?> {
        val root = JSONObject(rawJson)
        val profiles = root.optJSONArray("profiles")
        val firstProfile = if (profiles != null && profiles.length() > 0) profiles.optJSONObject(0) else null
        val extras = root.optJSONObject("backupExtras")
        val sys = extras?.optJSONObject("systemSettings")
        val tg = extras?.optJSONObject("tgWsSettings")
        val zap = extras?.optJSONObject("zapretSettings")
        val blProcs = sys?.optJSONArray("appsOnlyBlacklistPackages")?.let { arr ->
            (0 until arr.length()).mapNotNull { arr.optString(it).trim().takeIf(String::isNotBlank) }.distinct()
        } ?: current.appsOnlyBlacklistProcesses

        val next = current.copy(
            routingMode = DesktopRoutingMode.fromKey(firstProfile?.optString("routingMode", current.routingMode.key)),
            byeDpiEnabled = firstProfile?.optBoolean("byeDpiEnabled", current.byeDpiEnabled) ?: current.byeDpiEnabled,
            byeDpiArgs = firstProfile?.optString("byeDpiArgs", current.byeDpiArgs)?.ifBlank { current.byeDpiArgs } ?: current.byeDpiArgs,
            byeDpiSni = firstProfile?.optString("byeDpiSni", current.byeDpiSni)?.ifBlank { current.byeDpiSni } ?: current.byeDpiSni,
            lanBypassEnabled = sys?.optBoolean("lanBypassEnabled", current.lanBypassEnabled) ?: current.lanBypassEnabled,
            themeMode = DesktopThemeMode.fromKey(sys?.optString("themeMode", current.themeMode.key)),
            accentColorHex = sys?.optString("accentColorHex", current.accentColorHex) ?: current.accentColorHex,
            accentButtonsStrength = sys?.optInt("accentButtonsStrength", current.accentButtonsStrength)?.coerceIn(0, 100) ?: current.accentButtonsStrength,
            accentSurfacesStrength = sys?.optInt("accentSurfacesStrength", current.accentSurfacesStrength)?.coerceIn(0, 100) ?: current.accentSurfacesStrength,
            appsOnlyBlacklist = sys?.optBoolean("appsOnlyBlacklist", current.appsOnlyBlacklist) ?: current.appsOnlyBlacklist,
            appsOnlyProxyTarget = sys?.optString("appsOnlyProxyTarget", current.appsOnlyProxyTarget) ?: current.appsOnlyProxyTarget,
            appsOnlyBlacklistProcesses = blProcs,
            tgWsEnabled = tg?.optBoolean("enabled", current.tgWsEnabled) ?: current.tgWsEnabled,
            tgWsPort = tg?.optInt("port", current.tgWsPort)?.coerceIn(1024, 65535) ?: current.tgWsPort,
            tgWsDcIps = tg?.optString("dcIps", current.tgWsDcIps)?.ifBlank { current.tgWsDcIps } ?: current.tgWsDcIps,
            tgWsVerbose = tg?.optBoolean("verbose", current.tgWsVerbose) ?: current.tgWsVerbose,
            zapretEnabled = zap?.optBoolean("enabled", current.zapretEnabled) ?: current.zapretEnabled,
            zapretDirPath = zap?.optString("dirPath", current.zapretDirPath) ?: current.zapretDirPath,
            zapretStrategy = zap?.optString("strategy", current.zapretStrategy)?.ifBlank { current.zapretStrategy } ?: current.zapretStrategy
        )
        val importedYaml = firstProfile?.optString("configYaml")?.takeIf { it.isNotBlank() }
        return next to importedYaml
    }
}

object DefaultDesktopConfig {
    val defaultYaml: String = """
# ----------------
# Основные настройки Mihomo (Desktop: Windows / Linux)
# ----------------
mode: rule
mixed-port: 7897
allow-lan: false
log-level: info
ipv6: false
tcp-concurrent: true
find-process-mode: strict
unified-delay: false

dns:
  enable: true
  listen: 127.0.0.1:1053
  ipv6: false
  enhanced-mode: fake-ip
  fake-ip-range: 198.18.0.1/16
  default-nameserver:
    - 1.1.1.1
    - 8.8.8.8
  nameserver:
    - tls://1.1.1.1:853
    - https://dns.google/dns-query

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

# ----------------
# Прокси (подключения)
# ----------------
proxies:
  # Встроенный ByeDPI (локальный SOCKS5 обход DPI)
  - name: "ByeDPI"
    type: socks5
    server: 127.0.0.1
    port: 10809
    udp: false

  # Встроенный TG-WS-Proxy (v1.12.0 — Telegram MTProto over WSS) управляется напрямую с Главной
  # через кнопку «Подключить в Telegram» (tg://socks?server=127.0.0.1&port=10810) и не требует прописывания в YAML.
  # Если вы также используете его в правилах mihomo (режим TUN), узел подставляется в runtime-конфиг автоматически.

  # Встроенный Zapret (Desktop-only, рекомендуемая v2.0.0; выключен по умолчанию)
  # Маршрут Zapret направляет трафик напрямую под пакетный фильтр zapret (winws/nfqws)
  # - name: "Zapret"
  #   type: direct

  # Встроенный PWDTT (VK Calls TURN)
  # - name: "PWDTT"
  #   type: socks5
  #   server: 127.0.0.1
  #   port: 10808
  #   udp: true

# ----------------
# Группы прокси и правила маршрутизации
# ----------------
proxy-groups:
  - name: "PROXY"
    type: select
    proxies:
      - "ByeDPI"
      - DIRECT

  - name: "Proxy-ByeDPI"
    type: select
    proxies:
      - "ByeDPI"
      - DIRECT

rules:
  - DOMAIN-SUFFIX,local,DIRECT
  - DOMAIN-SUFFIX,lan,DIRECT
  - IP-CIDR,192.168.0.0/16,DIRECT,no-resolve
  - IP-CIDR,10.0.0.0/8,DIRECT,no-resolve
  - IP-CIDR,172.16.0.0/12,DIRECT,no-resolve
  - DOMAIN-SUFFIX,youtube.com,Proxy-ByeDPI
  - DOMAIN-SUFFIX,youtu.be,Proxy-ByeDPI
  - DOMAIN-SUFFIX,googlevideo.com,Proxy-ByeDPI
  - DOMAIN-SUFFIX,ytimg.com,Proxy-ByeDPI
  - DOMAIN-SUFFIX,discord.com,Proxy-ByeDPI
  - DOMAIN-SUFFIX,discord.gg,Proxy-ByeDPI
  - DOMAIN-SUFFIX,discordapp.com,Proxy-ByeDPI
  - DOMAIN-SUFFIX,telegram.org,Proxy-ByeDPI
  - DOMAIN-SUFFIX,t.me,Proxy-ByeDPI
  - MATCH,DIRECT
""".trimIndent() + "\n"
}
