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
    val appVersion: String get() = System.getProperty("mw.app.version")?.takeIf { it.isNotBlank() } ?: "0.8.2"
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
                "-Command", "Start-Process -FilePath '$safeExe' -ArgumentList '--replace-instance' -WorkingDirectory '$safeWd' -Verb RunAs"
            ).redirectErrorStream(true).start()
            val ok = p.waitFor(15, java.util.concurrent.TimeUnit.SECONDS) && p.exitValue() == 0
            if (ok) {
                DesktopSingleInstanceGuard.release()
            }
            ok
        }.getOrDefault(false)
    }

    fun resolveLauncherExecutable(): File? {
        val candidates = if (isWindows) {
            listOf(
                File(DesktopDirs.appDir, "mwExtendedRoutes.exe"),
                File(DesktopDirs.appDir, "bin/mwExtendedRoutes.exe")
            )
        } else {
            listOf(
                File(DesktopDirs.appDir, "bin/mwExtendedRoutes"),
                File(DesktopDirs.appDir, "bin/mwextendedroutes"),
                File(DesktopDirs.appDir, "mwExtendedRoutes")
            )
        }
        candidates.firstOrNull { it.exists() && it.isFile }?.let { return it }
        val currentCmd = runCatching { ProcessHandle.current().info().command().orElse("").trim() }.getOrDefault("")
        if (currentCmd.isNotBlank()) {
            val f = File(currentCmd)
            if (f.exists() && f.isFile) return f
        }
        return null
    }
}

object DesktopAutoStartManager {
    private const val WIN_TASK_NAME = "mwExtendedRoutesAutoStart"
    private const val WIN_LEGACY_REG_PATH = "HKCU:\\Software\\Microsoft\\Windows\\CurrentVersion\\Run"
    private const val WIN_LEGACY_REG_NAME = "mwExtendedRoutes"

    private fun linuxAutostartFile(): File {
        val xdg = System.getenv("XDG_CONFIG_HOME")?.takeIf { it.isNotBlank() }
        val base = if (xdg != null) File(xdg, "autostart") else File(System.getProperty("user.home"), ".config/autostart")
        return File(base, "mwextendedroutes.desktop")
    }

    private fun currentWindowsUserId(): String {
        val user = (System.getenv("USERNAME") ?: System.getProperty("user.name") ?: "").trim()
        val domain = (System.getenv("USERDOMAIN") ?: "").trim()
        return if (domain.isNotBlank() && user.isNotBlank()) "$domain\\$user" else user
    }

    private fun runWindowsElevatedPsScript(scriptBody: String): Pair<Int, String> {
        DesktopDirs.dataDir.mkdirs()
        val scriptFile = File(DesktopDirs.dataDir, "autostart_task_${System.currentTimeMillis()}.ps1")
        // UTF-8 с BOM, чтобы PowerShell 5.1 корректно читал кириллические пути и пробелы
        val bom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())
        scriptFile.writeBytes(bom + scriptBody.toByteArray(Charsets.UTF_8))
        return try {
            if (DesktopPlatform.isAdmin) {
                val p = ProcessBuilder(
                    "powershell.exe", "-NoProfile", "-NonInteractive", "-ExecutionPolicy", "Bypass",
                    "-WindowStyle", "Hidden", "-File", scriptFile.absolutePath
                ).redirectErrorStream(true).start()
                val out = p.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText().trim() }
                val finished = p.waitFor(15, java.util.concurrent.TimeUnit.SECONDS)
                (if (finished) p.exitValue() else -1) to out
            } else {
                val safeScript = scriptFile.absolutePath.replace("'", "''")
                val wrapper = "try { \$p = Start-Process -FilePath 'powershell.exe' -ArgumentList @('-NoProfile','-NonInteractive','-ExecutionPolicy','Bypass','-WindowStyle','Hidden','-File','$safeScript') -Verb RunAs -Wait -PassThru; exit \$p.ExitCode } catch { Write-Output \$_.Exception.Message; exit 1223 }"
                val p = ProcessBuilder(
                    "powershell.exe", "-NoProfile", "-NonInteractive", "-WindowStyle", "Hidden",
                    "-Command", wrapper
                ).redirectErrorStream(true).start()
                val out = p.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText().trim() }
                val finished = p.waitFor(45, java.util.concurrent.TimeUnit.SECONDS)
                (if (finished) p.exitValue() else -1) to out
            }
        } finally {
            runCatching { scriptFile.delete() }
        }
    }

    fun isEnabled(): Boolean = runCatching {
        when (DesktopPlatform.os) {
            DesktopOs.WINDOWS -> {
                val p = ProcessBuilder("schtasks.exe", "/Query", "/TN", WIN_TASK_NAME)
                    .redirectErrorStream(true).start()
                val out = p.inputStream.bufferedReader().use { it.readText() }
                val finished = p.waitFor(5, java.util.concurrent.TimeUnit.SECONDS)
                if (finished && p.exitValue() == 0) return@runCatching true
                // Если задача создана с RunLevel Highest, без прав админа /Query по имени иногда возвращает Access Denied — это значит задача существует
                if (out.contains("access is denied", ignoreCase = true) || out.contains("отказано в доступе", ignoreCase = true)) {
                    return@runCatching true
                }
                false
            }
            DesktopOs.LINUX -> linuxAutostartFile().exists()
            DesktopOs.MAC -> false
        }
    }.getOrDefault(false)

    fun setEnabled(enabled: Boolean, startMinimized: Boolean): Result<String> = runCatching {
        when (DesktopPlatform.os) {
            DesktopOs.WINDOWS -> {
                if (enabled) {
                    val exe = DesktopPlatform.resolveLauncherExecutable()
                        ?: error("Не найден исполняемый файл mwExtendedRoutes.exe")
                    val safeExe = exe.absolutePath.replace("'", "''")
                    val safeDir = DesktopDirs.appDir.absolutePath.replace("'", "''")
                    val safeUser = currentWindowsUserId().replace("'", "''")
                    val argLine = if (startMinimized) " -Argument '--minimized'" else ""
                    val ps = buildString {
                        appendLine("\$ErrorActionPreference = 'Stop'")
                        appendLine("Remove-ItemProperty -Path '$WIN_LEGACY_REG_PATH' -Name '$WIN_LEGACY_REG_NAME' -ErrorAction SilentlyContinue")
                        appendLine("\$userId = '$safeUser'")
                        appendLine("if ([string]::IsNullOrWhiteSpace(\$userId)) { \$userId = \"\$env:USERDOMAIN\\\$env:USERNAME\" }")
                        appendLine("\$action = New-ScheduledTaskAction -Execute '$safeExe'$argLine -WorkingDirectory '$safeDir'")
                        appendLine("\$trigger = New-ScheduledTaskTrigger -AtLogOn -User \$userId")
                        appendLine("\$principal = New-ScheduledTaskPrincipal -UserId \$userId -LogonType Interactive -RunLevel Highest")
                        appendLine("\$settings = New-ScheduledTaskSettingsSet -AllowStartIfOnBatteries -DontStopIfGoingOnBatteries -ExecutionTimeLimit (New-TimeSpan -Seconds 0) -MultipleInstances IgnoreNew")
                        appendLine("Register-ScheduledTask -TaskName '$WIN_TASK_NAME' -Action \$action -Trigger \$trigger -Principal \$principal -Settings \$settings -Force | Out-Null")
                    }
                    val (code, out) = runWindowsElevatedPsScript(ps)
                    if (code == 1223) error("Отменено пользователем (для задачи без UAC нужно однократное подтверждение прав администратора)")
                    if (code != 0) error(out.ifBlank { "Не удалось создать задачу автозапуска в Планировщике Windows (код $code)" })
                    if (startMinimized) "Автозапуск Windows включён (с правами админа, без UAC, в трей)" else "Автозапуск Windows включён (с правами админа, без UAC)"
                } else {
                    val ps = buildString {
                        appendLine("Remove-ItemProperty -Path '$WIN_LEGACY_REG_PATH' -Name '$WIN_LEGACY_REG_NAME' -ErrorAction SilentlyContinue")
                        appendLine("Unregister-ScheduledTask -TaskName '$WIN_TASK_NAME' -Confirm:\$false -ErrorAction SilentlyContinue")
                    }
                    val (code, out) = runWindowsElevatedPsScript(ps)
                    if (code == 1223) error("Отменено пользователем (нужно подтверждение UAC для удаления задачи Планировщика)")
                    if (code != 0) error(out.ifBlank { "Не удалось удалить задачу автозапуска (код $code)" })
                    "Автозапуск Windows отключён"
                }
            }
            DesktopOs.LINUX -> {
                val file = linuxAutostartFile()
                if (enabled) {
                    val exe = DesktopPlatform.resolveLauncherExecutable()
                        ?: error("Не найден исполняемый файл mwExtendedRoutes")
                    file.parentFile?.mkdirs()
                    val iconFile = DesktopLinuxMenuIntegration.ensureIconsExtracted()
                    val wmClass = DesktopLinuxMenuIntegration.resolvedWmClass
                    val execLine = buildString {
                        append('"').append(exe.absolutePath.replace("\"", "\\\"")).append('"')
                        if (startMinimized) append(" --minimized")
                    }
                    val content = buildString {
                        appendLine("[Desktop Entry]")
                        appendLine("Type=Application")
                        appendLine("Version=1.0")
                        appendLine("Name=mwExtendedRoutes")
                        appendLine("Comment=mwExtendedRoutes Desktop Router")
                        appendLine("Exec=$execLine")
                        appendLine("Path=${DesktopDirs.appDir.absolutePath}")
                        if (iconFile != null) appendLine("Icon=${iconFile.absolutePath}")
                        appendLine("Terminal=false")
                        appendLine("StartupWMClass=$wmClass")
                        appendLine("X-GNOME-Autostart-enabled=true")
                    }
                    file.writeText(content, Charsets.UTF_8)
                    if (startMinimized) "Автозапуск Linux (~/.config/autostart) включён (в трей)" else "Автозапуск Linux (~/.config/autostart) включён"
                } else {
                    if (file.exists()) file.delete()
                    "Автозапуск Linux отключён"
                }
            }
            DesktopOs.MAC -> error("Автозапуск на macOS пока не поддерживается")
        }
    }
}

object DesktopLinuxMenuIntegration {
    @Volatile
    var resolvedWmClass: String = "ru-mwar-extendedroutes-desktop-MainKt"
        private set

    fun initWmClass() {
        if (!DesktopPlatform.isLinux) return
        runCatching {
            val toolkit = java.awt.Toolkit.getDefaultToolkit()
            val field = toolkit.javaClass.getDeclaredField("awtAppClassName")
            field.isAccessible = true
            field.set(toolkit, "mwExtendedRoutes")
            resolvedWmClass = "mwExtendedRoutes"
        }
    }

    private fun xdgDataHomeDir(): File {
        val xdg = System.getenv("XDG_DATA_HOME")?.trim()?.takeIf { it.isNotEmpty() }
        return if (xdg != null) File(xdg) else File(System.getProperty("user.home") ?: ".", ".local/share")
    }

    fun desktopEntryFile(): File = File(xdgDataHomeDir(), "applications/mwextendedroutes.desktop")

    fun ensureIconsExtracted(): File? {
        if (!DesktopPlatform.isLinux) return null
        val dataHome = xdgDataHomeDir()
        val appIconFile = File(DesktopDirs.appDir, "mwextendedroutes.png")
        val sizeMap = listOf(
            256 to listOf("icon-256.png", "icon-512.png", "icon.png"),
            128 to listOf("icon-128.png", "icon-256.png", "icon.png"),
            64 to listOf("icon-64.png", "icon-128.png", "icon.png"),
            48 to listOf("icon-48.png", "icon-64.png", "icon.png")
        )
        var primaryIcon: File? = null
        val cl = DesktopLinuxMenuIntegration::class.java.classLoader
        for ((size, candidates) in sizeMap) {
            val bytes = candidates.firstNotNullOfOrNull { name ->
                runCatching { cl.getResourceAsStream(name)?.use { it.readBytes() } }.getOrNull()
            } ?: continue
            val hicolorTarget = File(dataHome, "icons/hicolor/${size}x${size}/apps/mwextendedroutes.png")
            runCatching {
                hicolorTarget.parentFile?.mkdirs()
                if (!hicolorTarget.exists() || hicolorTarget.length() != bytes.size.toLong()) {
                    hicolorTarget.writeBytes(bytes)
                }
                if (primaryIcon == null) primaryIcon = hicolorTarget
            }
            if (size == 256) {
                runCatching {
                    if (!appIconFile.exists() || appIconFile.length() != bytes.size.toLong()) {
                        appIconFile.parentFile?.mkdirs()
                        appIconFile.writeBytes(bytes)
                    }
                    primaryIcon = appIconFile
                }
                val pixmapTarget = File(dataHome, "pixmaps/mwextendedroutes.png")
                runCatching {
                    pixmapTarget.parentFile?.mkdirs()
                    if (!pixmapTarget.exists() || pixmapTarget.length() != bytes.size.toLong()) {
                        pixmapTarget.writeBytes(bytes)
                    }
                }
            }
        }
        if (primaryIcon == null && appIconFile.exists()) {
            primaryIcon = appIconFile
        }
        return primaryIcon
    }

    fun ensureInstalled(onLog: (String, String) -> Unit = { _, _ -> }): Boolean {
        if (!DesktopPlatform.isLinux) return false
        return runCatching {
            val exe = DesktopPlatform.resolveLauncherExecutable() ?: return false
            exe.setExecutable(true)
            val iconFile = ensureIconsExtracted()
            val desktopFile = desktopEntryFile()
            desktopFile.parentFile?.mkdirs()
            val escapedExe = exe.absolutePath.replace("\"", "\\\"")
            val iconValue = iconFile?.absolutePath ?: "mwextendedroutes"
            val content = buildString {
                appendLine("[Desktop Entry]")
                appendLine("Type=Application")
                appendLine("Version=1.0")
                appendLine("Name=mwExtendedRoutes")
                appendLine("GenericName=Proxy & DPI Router")
                appendLine("Comment=Маршрутизатор Mihomo + ByeDPI + Zapret + TG-WS + PWDTT")
                appendLine("Exec=\"$escapedExe\"")
                appendLine("TryExec=${exe.absolutePath}")
                appendLine("Path=${DesktopDirs.appDir.absolutePath}")
                appendLine("Icon=$iconValue")
                appendLine("Terminal=false")
                appendLine("Categories=Network;Security;Utility;")
                appendLine("Keywords=proxy;vpn;mihomo;byedpi;zapret;routing;mwextendedroutes;")
                appendLine("StartupNotify=true")
                appendLine("StartupWMClass=$resolvedWmClass")
            }
            val changed = !desktopFile.exists() || runCatching { desktopFile.readText(Charsets.UTF_8) }.getOrDefault("") != content
            if (changed) {
                desktopFile.writeText(content, Charsets.UTF_8)
                desktopFile.setExecutable(true)
                runCatching {
                    ProcessBuilder("update-desktop-database", desktopFile.parentFile.absolutePath)
                        .redirectErrorStream(true).start().waitFor(3, java.util.concurrent.TimeUnit.SECONDS)
                }
                runCatching {
                    ProcessBuilder("xdg-desktop-menu", "forceupdate")
                        .redirectErrorStream(true).start().waitFor(3, java.util.concurrent.TimeUnit.SECONDS)
                }
                onLog("INFO", "Ярлык приложения зарегистрирован в меню Linux (${desktopFile.absolutePath})")
            }
            true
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
            fun isAppRoot(dir: File?): Boolean = dir != null && (
                File(dir, "bin").exists() ||
                File(dir, "zapret").exists() ||
                File(dir, "mwExtendedRoutes.exe").exists() ||
                File(dir, "bin/mwExtendedRoutes").exists()
            )
            when {
                isAppRoot(codeSrc) -> codeSrc!!
                isAppRoot(codeSrc?.parentFile) -> codeSrc!!.parentFile
                isAppRoot(codeSrc?.parentFile?.parentFile) -> codeSrc!!.parentFile.parentFile
                codeSrc?.name == "app" && codeSrc.parentFile != null -> codeSrc.parentFile
                isAppRoot(cwd) -> cwd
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

enum class DesktopMultiProxyMode(val key: String, val label: String) {
    CHAIN("chain", "Цепочка"),
    PRIORITY("priority", "Приоритет");

    companion object {
        fun fromKey(k: String?) = entries.firstOrNull { it.key.equals(k?.trim(), ignoreCase = true) } ?: CHAIN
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
    val multiProxyMode: DesktopMultiProxyMode = DesktopMultiProxyMode.CHAIN,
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
    val accentColorHex2: String = "",
    val accentGradientEnabled: Boolean = true,
    val accentButtonsStrength: Int = 85,
    val accentSurfacesStrength: Int = 55,
    val uiScalePercent: Int = 100,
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
    val dpiActiveEngine: String = "BYEDPI", // "BYEDPI" | "ZAPRET" — единый блок обхода DPI под именем прокси ByeDPI
    val zapretEnabled: Boolean = false,
    val zapretDirPath: String = "",
    val zapretStrategy: String = "general.bat",
    val zapretRecentStrategies: List<String> = emptyList(),
    val zapretFavoriteStrategies: List<String> = emptyList(),
    val tgWsEnabled: Boolean = false,
    val tgWsPort: Int = 10810,
    val tgWsDcIps: String = "2:149.154.167.220,4:149.154.167.220",
    val tgWsVerbose: Boolean = false,
    val tgWsUseExternalBinary: Boolean = false,
    val pwdttEnabled: Boolean = false,
    val pwdttPort: Int = 10808,
    val pwdttLink: String = "",
    val pwdttWorkers: Int = 2,
    val pwdttObfsMode: String = "video",
    val pwdttTurnTcp: Boolean = false,
    val deviceName: String = runCatching { java.net.InetAddress.getLocalHost().hostName }.getOrDefault("Desktop"),
    val lanBypassEnabled: Boolean = true,
    val minimizeToTray: Boolean = true,
    val autoStartWithOs: Boolean = false,
    val startMinimizedToTray: Boolean = true,
    val autoStartRouter: Boolean = false,
    val autoSyncFilePath: String = "",
    val autoSyncEnabled: Boolean = true,
    val syncAutoOverwriteConflicts: Boolean = false,
    val activeProfileId: String = "desktop-default",
    val logMaxLines: Int = 500,
    val yamlExpanded0: Boolean = true,
    val yamlExpanded1: Boolean = true,
    val yamlExpanded2: Boolean = true,
    val yamlSearchExpandedOnly: Boolean = true,
    val yamlFontSizeSp: Int = 12,
    val yamlSplitBlocks: Boolean = true,
    val topologySimTargets: List<String> = emptyList(),
    val topologySimEnabled: Boolean = true,
    val geoAutoUpdateDays: Int = 0,
    val geoLastUpdatedMs: Long = 0L,
    val renderApi: String = "AUTO"
) {
    val isZapretActiveStrategy: Boolean
        get() = dpiActiveEngine.equals("ZAPRET", ignoreCase = true)

    fun resolvedZapretDir(): File =
        if (zapretDirPath.isNotBlank()) File(zapretDirPath) else DesktopDirs.defaultZapretDir

    fun resolvedTestSites(): List<String> =
        if (dpiTestSites.isNotEmpty()) dpiTestSites else ZapretManager.DEFAULT_TEST_SITES

    companion object {
        fun defaultDeviceName(): String =
            runCatching { java.net.InetAddress.getLocalHost().hostName }.getOrDefault("Desktop")
    }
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
            val zapRecArr = j.optJSONArray("zapretRecentStrategies") ?: JSONArray()
            val zapRecents = (0 until zapRecArr.length()).mapNotNull { zapRecArr.optString(it).trim().takeIf(String::isNotBlank) }.distinct()
            val zapFavArr = j.optJSONArray("zapretFavoriteStrategies") ?: JSONArray()
            val zapFavs = (0 until zapFavArr.length()).mapNotNull { zapFavArr.optString(it).trim().takeIf(String::isNotBlank) }.distinct()
            val legacyZapretEnabled = j.optBoolean("zapretEnabled", false)
            val rawDpiEngine = j.optString("dpiActiveEngine", "").trim().uppercase(Locale.US)
            val resolvedDpiEngine = when {
                rawDpiEngine == "ZAPRET" || rawDpiEngine == "BYEDPI" -> rawDpiEngine
                legacyZapretEnabled -> "ZAPRET"
                else -> "BYEDPI"
            }
            val resolvedDpiEnabled = j.optBoolean("byeDpiEnabled", true) || legacyZapretEnabled
            DesktopSettings(
                routingMode = DesktopRoutingMode.fromKey(j.optString("routingMode")),
                dnsEnhancedMode = DesktopDnsEnhancedMode.fromKey(j.optString("dnsEnhancedMode", "fake-ip")),
                multiProxyMode = DesktopMultiProxyMode.fromKey(j.optString("multiProxyMode", "chain")),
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
                accentColorHex2 = j.optString("accentColorHex2", ""),
                accentGradientEnabled = j.optBoolean("accentGradientEnabled", true),
                accentButtonsStrength = j.optInt("accentButtonsStrength", 85).coerceIn(0, 100),
                accentSurfacesStrength = j.optInt("accentSurfacesStrength", 55).coerceIn(0, 100),
                uiScalePercent = j.optInt("uiScalePercent", 100).coerceIn(65, 150),
                byeDpiEnabled = resolvedDpiEnabled,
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
                dpiActiveEngine = resolvedDpiEngine,
                zapretEnabled = resolvedDpiEnabled && resolvedDpiEngine == "ZAPRET",
                zapretDirPath = j.optString("zapretDirPath", ""),
                zapretStrategy = j.optString("zapretStrategy", "general.bat"),
                zapretRecentStrategies = zapRecents,
                zapretFavoriteStrategies = zapFavs,
                tgWsEnabled = j.optBoolean("tgWsEnabled", false),
                tgWsPort = j.optInt("tgWsPort", 10810).coerceIn(1024, 65535),
                tgWsDcIps = j.optString("tgWsDcIps", "2:149.154.167.220,4:149.154.167.220"),
                tgWsVerbose = j.optBoolean("tgWsVerbose", false),
                tgWsUseExternalBinary = j.optBoolean("tgWsUseExternalBinary", false),
                pwdttEnabled = j.optBoolean("pwdttEnabled", false),
                pwdttPort = j.optInt("pwdttPort", 10808).coerceIn(1024, 65535),
                pwdttLink = j.optString("pwdttLink", ""),
                pwdttWorkers = j.optInt("pwdttWorkers", 2).coerceIn(1, 8),
                pwdttObfsMode = j.optString("pwdttObfsMode", "video").ifBlank { "video" },
                pwdttTurnTcp = j.optBoolean("pwdttTurnTcp", false),
                deviceName = j.optString("deviceName", DesktopSettings().deviceName),
                lanBypassEnabled = j.optBoolean("lanBypassEnabled", true),
                minimizeToTray = j.optBoolean("minimizeToTray", true),
                autoStartWithOs = j.optBoolean("autoStartWithOs", false),
                startMinimizedToTray = j.optBoolean("startMinimizedToTray", true),
                autoStartRouter = j.optBoolean("autoStartRouter", false),
                autoSyncFilePath = j.optString("autoSyncFilePath", ""),
                autoSyncEnabled = j.optBoolean("autoSyncEnabled", true),
                syncAutoOverwriteConflicts = j.optBoolean("syncAutoOverwriteConflicts", false),
                activeProfileId = j.optString("activeProfileId", "desktop-default").ifBlank { "desktop-default" },
                logMaxLines = j.optInt("logMaxLines", 500).coerceIn(50, 20000),
                yamlExpanded0 = j.optBoolean("yamlExpanded0", true),
                yamlExpanded1 = j.optBoolean("yamlExpanded1", true),
                yamlExpanded2 = j.optBoolean("yamlExpanded2", true),
                yamlSearchExpandedOnly = j.optBoolean("yamlSearchExpandedOnly", true),
                yamlFontSizeSp = j.optInt("yamlFontSizeSp", 12).coerceIn(9, 20),
                yamlSplitBlocks = j.optBoolean("yamlSplitBlocks", true),
                topologySimTargets = j.optJSONArray("topologySimTargets")?.let { arr ->
                    (0 until arr.length()).mapNotNull { arr.optString(it).trim().takeIf(String::isNotBlank) }.distinct()
                } ?: emptyList(),
                topologySimEnabled = j.optBoolean("topologySimEnabled", true),
                geoAutoUpdateDays = j.optInt("geoAutoUpdateDays", 0).coerceIn(0, 90),
                geoLastUpdatedMs = j.optLong("geoLastUpdatedMs", 0L).coerceAtLeast(0L),
                renderApi = j.optString("renderApi", "AUTO").uppercase(Locale.US).takeIf {
                    it in setOf("AUTO", "DIRECT3D", "OPENGL", "SOFTWARE_FAST")
                } ?: "AUTO"
            )
        }.getOrDefault(DesktopSettings())
    }

    fun save(s: DesktopSettings) {
        val j = JSONObject().apply {
            put("routingMode", s.routingMode.key)
            put("dnsEnhancedMode", s.dnsEnhancedMode.key)
            put("multiProxyMode", s.multiProxyMode.key)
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
            put("accentColorHex2", s.accentColorHex2)
            put("accentGradientEnabled", s.accentGradientEnabled)
            put("accentButtonsStrength", s.accentButtonsStrength)
            put("accentSurfacesStrength", s.accentSurfacesStrength)
            put("uiScalePercent", s.uiScalePercent)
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
            put("dpiActiveEngine", s.dpiActiveEngine)
            put("zapretEnabled", s.byeDpiEnabled && s.isZapretActiveStrategy)
            put("zapretDirPath", s.zapretDirPath)
            put("zapretStrategy", s.zapretStrategy)
            put("zapretRecentStrategies", JSONArray(s.zapretRecentStrategies))
            put("zapretFavoriteStrategies", JSONArray(s.zapretFavoriteStrategies))
            put("tgWsEnabled", s.tgWsEnabled)
            put("tgWsPort", s.tgWsPort)
            put("tgWsDcIps", s.tgWsDcIps)
            put("tgWsVerbose", s.tgWsVerbose)
            put("tgWsUseExternalBinary", s.tgWsUseExternalBinary)
            put("pwdttEnabled", s.pwdttEnabled)
            put("pwdttPort", s.pwdttPort)
            put("pwdttLink", s.pwdttLink)
            put("pwdttWorkers", s.pwdttWorkers)
            put("pwdttObfsMode", s.pwdttObfsMode)
            put("pwdttTurnTcp", s.pwdttTurnTcp)
            put("deviceName", s.deviceName)
            put("lanBypassEnabled", s.lanBypassEnabled)
            put("minimizeToTray", s.minimizeToTray)
            put("autoStartWithOs", s.autoStartWithOs)
            put("startMinimizedToTray", s.startMinimizedToTray)
            put("autoStartRouter", s.autoStartRouter)
            put("autoSyncFilePath", s.autoSyncFilePath)
            put("autoSyncEnabled", s.autoSyncEnabled)
            put("syncAutoOverwriteConflicts", s.syncAutoOverwriteConflicts)
            put("activeProfileId", s.activeProfileId)
            put("logMaxLines", s.logMaxLines)
            put("yamlExpanded0", s.yamlExpanded0)
            put("yamlExpanded1", s.yamlExpanded1)
            put("yamlExpanded2", s.yamlExpanded2)
            put("yamlSearchExpandedOnly", s.yamlSearchExpandedOnly)
            put("yamlFontSizeSp", s.yamlFontSizeSp)
            put("yamlSplitBlocks", s.yamlSplitBlocks)
            put("topologySimTargets", JSONArray(s.topologySimTargets))
            put("topologySimEnabled", s.topologySimEnabled)
            put("geoAutoUpdateDays", s.geoAutoUpdateDays)
            put("geoLastUpdatedMs", s.geoLastUpdatedMs)
            put("renderApi", s.renderApi)
        }
        DesktopDirs.settingsFile.writeText(j.toString(2), Charsets.UTF_8)
    }

    fun resolveDownloadsDir(): File {
        val home = System.getProperty("user.home").orEmpty()
        val candidates = listOf(
            File(home, "Downloads"),
            File(home, "Загрузки")
        )
        val existing = candidates.firstOrNull { it.exists() && it.isDirectory }
        if (existing != null) return existing
        val fallback = File(home, "Downloads")
        runCatching { fallback.mkdirs() }
        return if (fallback.exists()) fallback else DesktopDirs.dataDir
    }

    fun exportJsonToDownloads(jsonText: String): File {
        val dir = resolveDownloadsDir()
        val stamp = java.text.SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(java.util.Date())
        val outFile = File(dir, "mwExtendedRoutes-$stamp.json")
        outFile.writeText(jsonText, Charsets.UTF_8)
        return outFile
    }

    fun exportSharedJsonV1(
        settings: DesktopSettings,
        configYaml: String,
        profiles: List<DesktopProfileEntry> = emptyList(),
        proxyPatches: List<DesktopProxyPatchEntry> = DesktopStoreManager.loadProxyPatches(),
        recordHistoryEntry: Boolean = true
    ): String {
        val allProfiles = if (profiles.isNotEmpty()) {
            profiles.map { p ->
                if (p.id == settings.activeProfileId) p.copy(configYaml = configYaml) else p
            }
        } else {
            val devName = settings.deviceName.trim().ifEmpty { DesktopSettings.defaultDeviceName() }
            listOf(DesktopProfileEntry(settings.activeProfileId, "Профиль $devName", configYaml))
        }
        val activeProfileName = allProfiles.firstOrNull { it.id == settings.activeProfileId }?.name
            ?: allProfiles.firstOrNull()?.name
            ?: "Профиль ${settings.deviceName.trim().ifEmpty { DesktopSettings.defaultDeviceName() }}"
        val diskHistory = runCatching {
            val p = settings.autoSyncFilePath.trim()
            if (p.isNotEmpty() && File(p).isFile) {
                val existingObj = JSONObject(File(p).readText(Charsets.UTF_8))
                DesktopStoreManager.parseSyncHistoryArray(existingObj.optJSONArray("syncHistory"))
            } else emptyList()
        }.getOrDefault(emptyList())
        val syncHistoryList = if (recordHistoryEntry) {
            DesktopStoreManager.recordSyncHistoryModification(
                profileName = activeProfileName,
                deviceName = settings.deviceName,
                existingExternal = diskHistory
            )
        } else {
            DesktopStoreManager.mergeAndSaveExternalSyncHistory(diskHistory)
        }
        val profilesArr = JSONArray()
        allProfiles.forEach { p ->
            val parts = DesktopYamlHelper.splitYamlInto3Parts(p.configYaml)
            profilesArr.put(JSONObject().apply {
                put("id", p.id)
                put("name", p.name)
                put("configYaml", p.configYaml)
                put("baseYaml", parts.first)
                put("proxiesYaml", parts.second)
                put("rulesYaml", parts.third)
                put("deviceNames", JSONArray(p.deviceNames))
                put("networkTrigger", p.networkTrigger)
                put("wifiSsids", JSONArray(p.wifiSsids))
                put("routingMode", settings.routingMode.key)
                put("byeDpiEnabled", settings.byeDpiEnabled)
                put("byeDpiArgs", settings.byeDpiArgs)
                put("byeDpiSni", settings.byeDpiSni)
                put("updatedAtMs", p.updatedAt)
            })
        }
        val bindingsObj = JSONObject().put(settings.deviceName, settings.activeProfileId)
        allProfiles.forEach { p ->
            p.deviceNames.forEach { dev ->
                if (dev.isNotBlank()) bindingsObj.put(dev, p.id)
            }
        }
        val root = JSONObject().apply {
            put("schemaVersion", 1)
            put("format", "mwExtendedRoutes-config-bundle")
            put("updatedAt", System.currentTimeMillis())
            put("updatedAtMs", System.currentTimeMillis())
            put("sourcePlatform", if (DesktopPlatform.isWindows) "windows" else "linux")
            put("sourceDevice", settings.deviceName)
            put("lastModifiedByProfile", activeProfileName)
            put("lastModifiedByDevice", settings.deviceName)
            put("syncHistory", DesktopStoreManager.serializeSyncHistoryArray(syncHistoryList))
            put("profiles", profilesArr)
            put("deviceBindings", bindingsObj)
            put("proxyPatches", DesktopStoreManager.serializeProxyPatchesArray(proxyPatches))
            put("backupExtras", JSONObject().apply {
                put("systemSettings", JSONObject().apply {
                    put("lanBypassEnabled", settings.lanBypassEnabled)
                    put("themeMode", settings.themeMode.key)
                    put("accentColorHex", settings.accentColorHex)
                    put("accentColorHex2", settings.accentColorHex2)
                    put("accentGradientEnabled", settings.accentGradientEnabled)
                    put("accentButtonsStrength", settings.accentButtonsStrength)
                    put("accentSurfacesStrength", settings.accentSurfacesStrength)
                    put("appsOnlyBlacklist", settings.appsOnlyBlacklist)
                    put("appsOnlyProxyTarget", settings.appsOnlyProxyTarget)
                    put("appsOnlyBlacklistPackages", JSONArray(settings.appsOnlyBlacklistProcesses))
                    put("topologySimTargets", JSONArray(settings.topologySimTargets))
                    put("topologySimEnabled", settings.topologySimEnabled)
                    put("geoAutoUpdateDays", settings.geoAutoUpdateDays)
                })
                put("tgWsSettings", JSONObject().apply {
                    put("enabled", settings.tgWsEnabled)
                    put("port", settings.tgWsPort)
                    put("dcIps", settings.tgWsDcIps)
                    put("verbose", settings.tgWsVerbose)
                })
                put("zapretSettings", JSONObject().apply {
                    put("enabled", settings.byeDpiEnabled && settings.isZapretActiveStrategy)
                    put("dpiActiveEngine", settings.dpiActiveEngine)
                    put("dirPath", settings.zapretDirPath)
                    put("strategy", settings.zapretStrategy)
                    put("favoriteKeys", JSONArray(settings.byeDpiFavoritePresetKeys))
                })
            })
        }
        return root.toString(2)
    }

    fun importSharedJsonV1(rawJson: String, current: DesktopSettings): Pair<DesktopSettings, String?> {
        val root = JSONObject(rawJson)
        val profiles = root.optJSONArray("profiles")
        val bindings = root.optJSONObject("deviceBindings")
        val boundId = bindings?.optString(current.deviceName, "").orEmpty()
        var chosenProfile: JSONObject? = null
        if (profiles != null && profiles.length() > 0) {
            if (boundId.isNotBlank()) {
                for (i in 0 until profiles.length()) {
                    val o = profiles.optJSONObject(i) ?: continue
                    if (o.optString("id") == boundId) {
                        chosenProfile = o
                        break
                    }
                }
            }
            if (chosenProfile == null) chosenProfile = profiles.optJSONObject(0)
        }
        // Подхватываем историю изменений синхронизируемого конфига (до 50 записей)
        val parsedSyncHistory = DesktopStoreManager.parseSyncHistoryArray(root.optJSONArray("syncHistory"))
        val effectiveIncomingHistory = if (parsedSyncHistory.isNotEmpty()) {
            parsedSyncHistory
        } else {
            val fallbackDev = root.optString("lastModifiedByDevice", root.optString("sourceDevice", "")).trim()
            val fallbackProf = root.optString("lastModifiedByProfile", chosenProfile?.optString("name", "").orEmpty()).trim()
            val fallbackTs = root.optLong("updatedAtMs", root.optLong("updatedAt", root.optLong("exportedAtMs", System.currentTimeMillis())))
            val fallbackPlat = root.optString("sourcePlatform", "unknown").trim()
            if (fallbackDev.isNotEmpty() || fallbackProf.isNotEmpty()) {
                listOf(DesktopSyncHistoryEntry(fallbackTs, fallbackProf, fallbackDev, fallbackPlat))
            } else emptyList()
        }
        if (effectiveIncomingHistory.isNotEmpty()) {
            DesktopStoreManager.mergeAndSaveExternalSyncHistory(effectiveIncomingHistory)
        }
        // Подхватываем точечные патчи прокси из JSON v1 (merge по proxyName + profileKey)
        root.optJSONArray("proxyPatches")?.let { arr ->
            val incoming = DesktopStoreManager.parseProxyPatchesArray(arr)
            if (incoming.isNotEmpty()) {
                DesktopStoreManager.mergeAndSaveProxyPatches(incoming)
            }
        }
        val extras = root.optJSONObject("backupExtras")
        val sys = extras?.optJSONObject("systemSettings")
        val tg = extras?.optJSONObject("tgWsSettings")
        val zap = extras?.optJSONObject("zapretSettings")
        val blProcs = sys?.optJSONArray("appsOnlyBlacklistPackages")?.let { arr ->
            (0 until arr.length()).mapNotNull { arr.optString(it).trim().takeIf(String::isNotBlank) }.distinct()
        } ?: current.appsOnlyBlacklistProcesses
        val importedFavKeys = zap?.optJSONArray("favoriteKeys")?.let { arr ->
            (0 until arr.length()).mapNotNull { arr.optString(it).trim().takeIf(String::isNotBlank) }.distinct()
        }
        val mergedFavKeys = if (importedFavKeys != null) (current.byeDpiFavoritePresetKeys + importedFavKeys).distinct() else current.byeDpiFavoritePresetKeys
        val importedDpiEngine = zap?.optString("dpiActiveEngine", current.dpiActiveEngine)?.ifBlank { current.dpiActiveEngine } ?: current.dpiActiveEngine

        val next = current.copy(
            routingMode = DesktopRoutingMode.fromKey(chosenProfile?.optString("routingMode", current.routingMode.key)),
            byeDpiEnabled = chosenProfile?.optBoolean("byeDpiEnabled", current.byeDpiEnabled) ?: current.byeDpiEnabled,
            byeDpiArgs = chosenProfile?.optString("byeDpiArgs", current.byeDpiArgs)?.ifBlank { current.byeDpiArgs } ?: current.byeDpiArgs,
            byeDpiSni = chosenProfile?.optString("byeDpiSni", current.byeDpiSni)?.ifBlank { current.byeDpiSni } ?: current.byeDpiSni,
            byeDpiFavoritePresetKeys = mergedFavKeys,
            lanBypassEnabled = sys?.optBoolean("lanBypassEnabled", current.lanBypassEnabled) ?: current.lanBypassEnabled,
            themeMode = DesktopThemeMode.fromKey(sys?.optString("themeMode", current.themeMode.key)),
            accentColorHex = sys?.optString("accentColorHex", current.accentColorHex)?.ifBlank { current.accentColorHex } ?: current.accentColorHex,
            accentColorHex2 = sys?.optString("accentColorHex2", current.accentColorHex2) ?: current.accentColorHex2,
            accentGradientEnabled = sys?.optBoolean("accentGradientEnabled", current.accentGradientEnabled) ?: current.accentGradientEnabled,
            accentButtonsStrength = sys?.optInt("accentButtonsStrength", current.accentButtonsStrength)?.coerceIn(0, 100) ?: current.accentButtonsStrength,
            accentSurfacesStrength = sys?.optInt("accentSurfacesStrength", current.accentSurfacesStrength)?.coerceIn(0, 100) ?: current.accentSurfacesStrength,
            appsOnlyBlacklist = sys?.optBoolean("appsOnlyBlacklist", current.appsOnlyBlacklist) ?: current.appsOnlyBlacklist,
            appsOnlyProxyTarget = sys?.optString("appsOnlyProxyTarget", current.appsOnlyProxyTarget) ?: current.appsOnlyProxyTarget,
            appsOnlyBlacklistProcesses = blProcs,
            topologySimTargets = sys?.optJSONArray("topologySimTargets")?.let { arr ->
                (0 until arr.length()).mapNotNull { arr.optString(it).trim().takeIf(String::isNotBlank) }.distinct()
            } ?: current.topologySimTargets,
            topologySimEnabled = sys?.optBoolean("topologySimEnabled", current.topologySimEnabled) ?: current.topologySimEnabled,
            geoAutoUpdateDays = sys?.optInt("geoAutoUpdateDays", current.geoAutoUpdateDays)?.coerceIn(0, 90) ?: current.geoAutoUpdateDays,
            tgWsEnabled = tg?.optBoolean("enabled", current.tgWsEnabled) ?: current.tgWsEnabled,
            tgWsPort = tg?.optInt("port", current.tgWsPort)?.coerceIn(1024, 65535) ?: current.tgWsPort,
            tgWsDcIps = tg?.optString("dcIps", current.tgWsDcIps)?.ifBlank { current.tgWsDcIps } ?: current.tgWsDcIps,
            tgWsVerbose = tg?.optBoolean("verbose", current.tgWsVerbose) ?: current.tgWsVerbose,
            dpiActiveEngine = importedDpiEngine,
            zapretEnabled = zap?.optBoolean("enabled", current.zapretEnabled) ?: current.zapretEnabled,
            zapretDirPath = zap?.optString("dirPath", current.zapretDirPath) ?: current.zapretDirPath,
            zapretStrategy = zap?.optString("strategy", current.zapretStrategy)?.ifBlank { current.zapretStrategy } ?: current.zapretStrategy
        )
        val importedYaml = chosenProfile?.let { prof ->
            val direct = prof.optString("configYaml").trim()
            if (direct.isNotEmpty()) direct
            else {
                val p1 = prof.optString("baseYaml").trim()
                val p2 = prof.optString("proxiesYaml").trim()
                val p3 = prof.optString("rulesYaml").trim()
                if (p1.isNotEmpty() || p2.isNotEmpty() || p3.isNotEmpty()) {
                    DesktopYamlHelper.mergeYaml3Parts(p1, p2, p3)
                } else null
            }
        }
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
  skip-domain:
    - "+.lan"
    - "+.local"
    - "+.web.telegram.org"

# ----------------
# Прокси (подключения)
# ----------------
proxies:
  # Единый встроенный обход DPI: ByeDPI + Zapret (в конфиге всегда используется прокси "ByeDPI")
  # Если выбрана стратегия ByeDPI — работает локальный SOCKS5 (127.0.0.1:10809), а Zapret остановлен.
  # Если выбрана стратегия Zapret — runtime-конфиг автоматически переключает узел "ByeDPI" в direct под фильтр WinDivert/nfqws, а ciadpi остановлен.
  - name: "ByeDPI"
    type: socks5
    server: 127.0.0.1
    port: 10809
    udp: false

  # Встроенный TG-WS-Proxy (v1.12.0 — Telegram MTProto over WSS) управляется напрямую с Главной
  # через кнопку «Подключить в Telegram» (tg://socks?server=127.0.0.1&port=10810) и не требует прописывания в YAML.
  # Если вы также используете его в правилах mihomo (режим TUN), узел подставляется в runtime-конфиг автоматически.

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
