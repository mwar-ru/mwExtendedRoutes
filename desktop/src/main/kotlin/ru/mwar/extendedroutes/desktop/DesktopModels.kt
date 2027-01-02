package ru.mwar.extendedroutes.desktop

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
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
    val appVersion: String get() = System.getProperty("mw.app.version")?.takeIf { it.isNotBlank() } ?: "1.3.10"
    val githubOwner: String get() = System.getProperty("mw.github.owner")?.takeIf { it.isNotBlank() } ?: "mwar-ru"
    val githubRepo: String get() = System.getProperty("mw.github.repo")?.takeIf { it.isNotBlank() } ?: "mwExtendedRoutes"
    val exeSuffix: String get() = if (isWindows) ".exe" else ""

    private val adminFuture: java.util.concurrent.CompletableFuture<Boolean> by lazy {
        val fut = java.util.concurrent.CompletableFuture<Boolean>()
        Thread({
            val res = runCatching {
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
            fut.complete(res)
        }, "mw-admin-probe").apply {
            isDaemon = true
            start()
        }
        fut
    }

    /** Запускает проверку прав администратора в фоне с первых миллисекунд старта, не блокируя главный поток. */
    fun prefetchAdminAsync() {
        adminFuture
    }

    val isAdmin: Boolean
        get() = runCatching { adminFuture.get(4, java.util.concurrent.TimeUnit.SECONDS) }.getOrDefault(false)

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

    @Volatile
    var bootRenderApi: String = "AUTO"

    fun resolveRelaunchCommand(extraArgs: List<String> = emptyList()): List<String>? {
        val currentExe = runCatching { ProcessHandle.current().info().command().orElse("").trim() }.getOrDefault("")
        val tailArgs = buildList {
            add("--replace-instance")
            addAll(extraArgs)
        }
        if (isWindows) {
            val jpackageExe = File(DesktopDirs.appDir, "mwExtendedRoutes.exe")
            if (jpackageExe.isFile) {
                return listOf(jpackageExe.absolutePath) + tailArgs
            }
            if (currentExe.isNotBlank()) {
                val exeName = File(currentExe).name.lowercase(Locale.US)
                if (exeName == "java.exe" || exeName == "javaw.exe") {
                    val cp = System.getProperty("java.class.path").orEmpty()
                    if (cp.isNotBlank()) {
                        return buildList {
                            add(currentExe)
                            add("-Dfile.encoding=UTF-8")
                            add("-Dmw.app.version=$appVersion")
                            add("-Dmw.github.owner=$githubOwner")
                            add("-Dmw.github.repo=$githubRepo")
                            add("-cp")
                            add(cp)
                            add("ru.mwar.extendedroutes.desktop.MainKt")
                            addAll(tailArgs)
                        }
                    }
                }
                return listOf(currentExe) + tailArgs
            }
            return null
        }
        if (isLinux) {
            val candidates = listOf(
                File(DesktopDirs.appDir, "bin/mwextendedroutes"),
                File(DesktopDirs.appDir, "bin/mwExtendedRoutes"),
                File(DesktopDirs.appDir, "mwextendedroutes"),
                File(DesktopDirs.appDir, "mwExtendedRoutes"),
                File("/opt/mwextendedroutes/bin/mwextendedroutes"),
                File("/opt/mwextendedroutes/bin/mwExtendedRoutes")
            )
            val packagedBin = candidates.firstOrNull { it.isFile && it.canExecute() }
            if (packagedBin != null) {
                return listOf(packagedBin.absolutePath) + tailArgs
            }
            if (currentExe.isNotBlank()) {
                val exeName = File(currentExe).name.lowercase(Locale.US)
                if (exeName == "java") {
                    val cp = System.getProperty("java.class.path").orEmpty()
                    if (cp.isNotBlank()) {
                        return buildList {
                            add(currentExe)
                            add("-Dfile.encoding=UTF-8")
                            add("-Dmw.app.version=$appVersion")
                            add("-Dmw.github.owner=$githubOwner")
                            add("-Dmw.github.repo=$githubRepo")
                            add("-cp")
                            add(cp)
                            add("ru.mwar.extendedroutes.desktop.MainKt")
                            addAll(tailArgs)
                        }
                    }
                }
                return listOf(currentExe) + tailArgs
            }
            return null
        }
        // macOS / fallback
        val macBin = File(DesktopDirs.appDir, "mwExtendedRoutes")
        if (macBin.isFile && macBin.canExecute()) {
            return listOf(macBin.absolutePath) + tailArgs
        }
        return currentExe.takeIf { it.isNotBlank() }?.let { listOf(it) + tailArgs }
    }

    /**
     * Перезапускает приложение с точным сохранением текущих прав процесса:
     * дочерний процесс напрямую наследует токен Windows (Admin или обычный юзер) или UID/EUID на Linux —
     * без повторного запроса UAC/polkit и без повышения/понижения прав.
     */
    fun relaunchSamePrivileges(extraArgs: List<String> = emptyList()): Boolean {
        return runCatching {
            val baseCmd = resolveRelaunchCommand(extraArgs) ?: return@runCatching false
            val finalCmd = if (isLinux) {
                val setsid = resolveLinuxTool("setsid")
                if (File(setsid).let { it.isFile && it.canExecute() }) {
                    listOf(setsid) + baseCmd
                } else {
                    baseCmd
                }
            } else {
                baseCmd
            }
            val pb = ProcessBuilder(finalCmd)
            if (DesktopDirs.appDir.isDirectory) {
                pb.directory(DesktopDirs.appDir)
            }
            if (isLinux) {
                runCatching { pb.redirectInput(ProcessBuilder.Redirect.from(File("/dev/null"))) }
                runCatching { pb.redirectOutput(ProcessBuilder.Redirect.DISCARD) }
                runCatching { pb.redirectError(ProcessBuilder.Redirect.DISCARD) }
            }
            pb.start()
            true
        }.getOrDefault(false)
    }

    internal fun resolveLinuxTool(name: String): String {
        val candidates = listOf("/usr/sbin/$name", "/sbin/$name", "/usr/bin/$name", "/bin/$name")
        return candidates.firstOrNull { File(it).let { f -> f.exists() && f.canExecute() } } ?: name
    }

    private const val LINUX_RESOLVED_POLKIT_RULE = "/etc/polkit-1/rules.d/49-mwextendedroutes-resolved.rules"
    private const val LINUX_RESOLVED_PKLA_RULE = "/etc/polkit-1/localauthority/50-local.d/49-mwextendedroutes-resolved.pkla"
    private const val LINUX_RESOLVED_POLKIT_STAMP = "/etc/polkit-1/mwextendedroutes-resolved.ok"

    internal fun linuxPolkitLocalStampFile(): File = File(DesktopDirs.dataDir, "linux_resolved_polkit.ok")

    fun currentLinuxUserName(): String {
        val raw = System.getProperty("user.name").orEmpty().ifBlank { System.getenv("USER").orEmpty() }
        return raw.replace(Regex("[^A-Za-z0-9._-]"), "").ifBlank { "root" }
    }

    fun hasLinuxFileCapabilitiesOnly(): Boolean {
        if (!isLinux) return true
        if (isAdmin) return true
        return runCatching {
            val bin = DesktopDirs.resolveBin("mwcore-desktop")
            if (!bin.exists()) return@runCatching false
            val binPath = runCatching { bin.canonicalPath }.getOrDefault(bin.absolutePath)
            val getcap = resolveLinuxTool("getcap")
            val p = ProcessBuilder(getcap, binPath).redirectErrorStream(true).start()
            val out = p.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText().lowercase(Locale.US) }
            val finished = p.waitFor(3, java.util.concurrent.TimeUnit.SECONDS)
            finished && p.exitValue() == 0 &&
                out.contains("cap_net_admin") &&
                out.contains("cap_net_raw") &&
                out.contains("ep")
        }.getOrDefault(false)
    }

    fun hasLinuxResolvedPolkitRule(): Boolean {
        if (!isLinux || isAdmin) return true
        // Если systemd-resolved не запущен в системе — правило polkit не требуется
        if (!File("/run/systemd/resolve").exists()) return true
        val safeUser = currentLinuxUserName()
        val rulesDir = File("/etc/polkit-1/rules.d")
        val pklaDir = File("/etc/polkit-1/localauthority/50-local.d")
        // 1. Прямая проверка файлов правил (работает если каталог доступен на чтение)
        if (rulesDir.isDirectory && File(LINUX_RESOLVED_POLKIT_RULE).exists()) return true
        if (pklaDir.isDirectory && File(LINUX_RESOLVED_PKLA_RULE).exists()) return true
        // 2. Читаемый системный маркер в /etc/polkit-1 (сам /etc/polkit-1 имеет права 0755,
        //    тогда как /etc/polkit-1/rules.d на Ubuntu/Debian/Arch/Fedora закрыт 0700 для polkitd!)
        val stampFile = File(LINUX_RESOLVED_POLKIT_STAMP)
        if (stampFile.isFile && stampFile.canRead()) {
            val content = runCatching { stampFile.readText(Charsets.UTF_8) }.getOrDefault("")
            if (content.lines().any { it.trim() == "user=$safeUser" }) return true
        }
        // 3. Проверка фактической политики polkit без интерактива (мгновенно подтверждает уже выданное правило)
        val pkcheckOk = runCatching {
            val pkcheck = resolveLinuxTool("pkcheck")
            val pid = ProcessHandle.current().pid().toString()
            val p = ProcessBuilder(
                pkcheck,
                "--action-id", "org.freedesktop.resolve1.set-dns-servers",
                "--process", pid
            ).redirectErrorStream(true).start()
            val finished = p.waitFor(2, java.util.concurrent.TimeUnit.SECONDS)
            if (!finished) {
                runCatching { p.destroyForcibly() }
                false
            } else {
                p.exitValue() == 0
            }
        }.getOrDefault(false)
        if (pkcheckOk) return true
        // 4. Резервная проверка локального маркера, записанного после успешного grantLinuxTunCapabilities()
        val rulesDirUnreadable = (rulesDir.isDirectory && !rulesDir.canRead()) ||
            (pklaDir.isDirectory && !pklaDir.canRead())
        if (rulesDirUnreadable) {
            val localStamp = linuxPolkitLocalStampFile()
            if (localStamp.isFile) {
                val content = runCatching { localStamp.readText(Charsets.UTF_8) }.getOrDefault("")
                if (content.lines().any { it.trim() == "user=$safeUser" }) return true
            }
        }
        return !rulesDir.isDirectory && !pklaDir.isDirectory
    }

    fun buildLinuxPolkitInstallSnippet(userName: String = currentLinuxUserName()): String {
        val safeUser = userName.replace(Regex("[^A-Za-z0-9._-]"), "").ifBlank { "root" }
        return """
            |if [ -d /etc/polkit-1/rules.d ]; then
            |    cat > '$LINUX_RESOLVED_POLKIT_RULE' << 'EOF_POLKIT_RULE'
            |/* mwExtendedRoutes: allow local user to configure systemd-resolved for Mihomo TUN without repeated password prompts */
            |polkit.addRule(function(action, subject) {
            |    if (subject.user === "$safeUser" &&
            |        action.id.indexOf("org.freedesktop.resolve1.") === 0) {
            |        return polkit.Result.YES;
            |    }
            |});
            |EOF_POLKIT_RULE
            |    chmod 644 '$LINUX_RESOLVED_POLKIT_RULE' 2>/dev/null || true
            |fi
            |if [ -d /etc/polkit-1/localauthority/50-local.d ]; then
            |    cat > '$LINUX_RESOLVED_PKLA_RULE' << 'EOF_POLKIT_PKLA'
            |[mwExtendedRoutes systemd-resolved]
            |Identity=unix-user:$safeUser
            |Action=org.freedesktop.resolve1.*
            |ResultAny=yes
            |ResultInactive=yes
            |ResultActive=yes
            |EOF_POLKIT_PKLA
            |    chmod 644 '$LINUX_RESOLVED_PKLA_RULE' 2>/dev/null || true
            |fi
            |if [ -d /etc/polkit-1 ]; then
            |    printf 'user=$safeUser\nv=2\n' > '$LINUX_RESOLVED_POLKIT_STAMP' 2>/dev/null || true
            |    chmod 644 '$LINUX_RESOLVED_POLKIT_STAMP' 2>/dev/null || true
            |fi
        """.trimMargin("|")
    }

    fun hasLinuxTunCapabilities(): Boolean {
        if (!isLinux) return true
        if (isAdmin) return true
        return hasLinuxFileCapabilitiesOnly() && hasLinuxResolvedPolkitRule()
    }

    fun grantLinuxTunCapabilities(): Result<String> = runCatching {
        if (!isLinux) error("Доступно только на Linux")
        val bin = DesktopDirs.resolveBin("mwcore-desktop")
        if (!bin.exists()) error("Не найден бинарник ядра: ${bin.absolutePath}")
        val binPath = runCatching { bin.canonicalPath }.getOrDefault(bin.absolutePath)
        if (!bin.canExecute()) {
            bin.setExecutable(true)
        }
        val setcap = resolveLinuxTool("setcap")
        val caps = "cap_net_admin,cap_net_bind_service,cap_net_raw=+ep"
        val polkitSnippet = buildLinuxPolkitInstallSnippet()
        val script = """
            |set -e
            |"${'$'}1" "${'$'}2" "${'$'}3"
        """.trimMargin("|") + "\n" + polkitSnippet
        val cmd = if (isAdmin) {
            listOf("/bin/sh", "-c", script, "_", setcap, caps, binPath)
        } else {
            listOf("pkexec", "/bin/sh", "-c", script, "_", setcap, caps, binPath)
        }
        val p = ProcessBuilder(cmd).redirectErrorStream(true).start()
        val out = p.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText().trim() }
        val finished = p.waitFor(45, java.util.concurrent.TimeUnit.SECONDS)
        if (!finished) {
            runCatching { p.destroyForcibly() }
            error("Таймаут ожидания подтверждения pkexec")
        }
        if (p.exitValue() == 126 || p.exitValue() == 127) {
            error("Отменено пользователем либо не установлен setcap (пакет libcap2-bin / libcap)")
        }
        if (p.exitValue() != 0) {
            error(out.ifBlank { "Не удалось выдать права TUN / systemd-resolved (код ${p.exitValue()})" })
        }
        runCatching {
            val stamp = linuxPolkitLocalStampFile()
            stamp.parentFile?.mkdirs()
            stamp.writeText("user=${currentLinuxUserName()}\nv=2\n", Charsets.UTF_8)
        }
        "Права TUN (setcap) и правило systemd-resolved выданы за 1 подтверждение"
    }

    fun waitForNetworkReady(maxWaitMs: Long = 15_000L): Boolean {
        val deadline = System.currentTimeMillis() + maxWaitMs
        while (System.currentTimeMillis() < deadline) {
            val ready = runCatching {
                val ifaces = java.net.NetworkInterface.getNetworkInterfaces() ?: return@runCatching false
                var found = false
                while (ifaces.hasMoreElements()) {
                    val nif = ifaces.nextElement()
                    if (!nif.isUp || nif.isLoopback) continue
                    val nLower = nif.name.orEmpty().lowercase(Locale.US)
                    if (nLower == "mwar0" || nLower.contains("mwextendedroutes") || nLower.startsWith("wintun")) continue
                    val addrs = nif.inetAddresses
                    while (addrs.hasMoreElements()) {
                        val a = addrs.nextElement()
                        if (!a.isLoopbackAddress && !a.isLinkLocalAddress && !a.isAnyLocalAddress) {
                            found = true
                            break
                        }
                    }
                    if (found) break
                }
                found
            }.getOrDefault(false)
            if (ready) return true
            runCatching { Thread.sleep(150L) }
        }
        return false
    }

    fun resolveLauncherExecutable(): File? {
        val candidates = if (isWindows) {
            listOf(
                File(DesktopDirs.appDir, "mwExtendedRoutes.exe"),
                File(DesktopDirs.appDir, "bin/mwExtendedRoutes.exe")
            )
        } else {
            listOf(
                File(DesktopDirs.appDir, "bin/mwextendedroutes"),
                File(DesktopDirs.appDir, "bin/mwExtendedRoutes"),
                File(DesktopDirs.appDir, "mwextendedroutes"),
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

    fun upgradeExistingTaskPriorityIfAdmin(): String? {
        if (DesktopPlatform.os != DesktopOs.WINDOWS || !DesktopPlatform.isAdmin) return null
        return runCatching {
            val p = ProcessBuilder("schtasks.exe", "/Query", "/TN", WIN_TASK_NAME, "/XML")
                .redirectErrorStream(true).start()
            val xml = p.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val finished = p.waitFor(5, java.util.concurrent.TimeUnit.SECONDS)
            if (!finished || p.exitValue() != 0 || xml.isBlank()) return@runCatching null
            val prioVal = Regex("<Priority>\\s*(\\d+)\\s*</Priority>", RegexOption.IGNORE_CASE)
                .find(xml)?.groupValues?.getOrNull(1)?.toIntOrNull()
            val hasAutostartArg = xml.contains("--autostart", ignoreCase = true)
            if (prioVal != null && prioVal <= 2 && hasAutostartArg) return@runCatching null
            val minimized = xml.contains("--minimized", ignoreCase = true)
            setEnabled(true, minimized).getOrNull()
        }.getOrNull()
    }

    fun setEnabled(enabled: Boolean, startMinimized: Boolean): Result<String> = runCatching {
        when (DesktopPlatform.os) {
            DesktopOs.WINDOWS -> {
                if (enabled) {
                    val exe = DesktopPlatform.resolveLauncherExecutable()
                        ?: error("Не найден исполняемый файл mwExtendedRoutes.exe")
                    val safeExe = exe.absolutePath.replace("'", "''")
                    val safeDir = DesktopDirs.appDir.absolutePath.replace("'", "''")
                    val safeUser = currentWindowsUserId().replace("'", "''")
                    val argLine = if (startMinimized) " -Argument '--autostart --minimized'" else " -Argument '--autostart'"
                    val ps = buildString {
                        appendLine("\$ErrorActionPreference = 'Stop'")
                        appendLine("Remove-ItemProperty -Path '$WIN_LEGACY_REG_PATH' -Name '$WIN_LEGACY_REG_NAME' -ErrorAction SilentlyContinue")
                        appendLine("\$userId = '$safeUser'")
                        appendLine("if ([string]::IsNullOrWhiteSpace(\$userId)) { \$userId = \"\$env:USERDOMAIN\\\$env:USERNAME\" }")
                        appendLine("\$action = New-ScheduledTaskAction -Execute '$safeExe'$argLine -WorkingDirectory '$safeDir'")
                        appendLine("\$trigger = New-ScheduledTaskTrigger -AtLogOn -User \$userId")
                        appendLine("\$principal = New-ScheduledTaskPrincipal -UserId \$userId -LogonType Interactive -RunLevel Highest")
                        appendLine("\$settings = New-ScheduledTaskSettingsSet -AllowStartIfOnBatteries -DontStopIfGoingOnBatteries -StartWhenAvailable -ExecutionTimeLimit (New-TimeSpan -Seconds 0) -MultipleInstances IgnoreNew")
                        appendLine("\$settings.Priority = 2")
                        appendLine("Register-ScheduledTask -TaskName '$WIN_TASK_NAME' -Action \$action -Trigger \$trigger -Principal \$principal -Settings \$settings -Force | Out-Null")
                    }
                    val (code, out) = runWindowsElevatedPsScript(ps)
                    if (code == 1223) error("Отменено пользователем (для задачи без UAC нужно однократное подтверждение прав администратора)")
                    if (code != 0) error(out.ifBlank { "Не удалось создать задачу автозапуска в Планировщике Windows (код $code)" })
                    if (startMinimized) "Автозапуск Windows включён (высокий приоритет, без UAC, в трей)" else "Автозапуск Windows включён (высокий приоритет, без UAC)"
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
                    // Удаляем возможные дубликаты автозапуска с другим регистром имени
                    file.parentFile?.listFiles { f ->
                        f.isFile && f.name.endsWith(".desktop", ignoreCase = true) && f.name != file.name &&
                            DesktopLinuxMenuIntegration.isOurDesktopFile(f)
                    }?.forEach { dup -> runCatching { dup.delete() } }
                    if (startMinimized) "Автозапуск Linux (~/.config/autostart) включён (в трей)" else "Автозапуск Linux (~/.config/autostart) включён"
                } else {
                    if (file.exists()) file.delete()
                    file.parentFile?.listFiles { f ->
                        f.isFile && f.name.endsWith(".desktop", ignoreCase = true) &&
                            DesktopLinuxMenuIntegration.isOurDesktopFile(f)
                    }?.forEach { dup -> runCatching { dup.delete() } }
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

    fun desktopEntryFile(): File {
        val userAppsDir = File(xdgDataHomeDir(), "applications")
        // Если приложение установлено также системно (.deb / /usr/share/applications),
        // используем ТОЧНО ТАКОЕ ЖЕ имя файла для пользовательского override, чтобы XDG не дублировал ярлык в меню.
        val systemMatch = findSystemDesktopEntry()
        val fileName = systemMatch?.name ?: "mwextendedroutes.desktop"
        return File(userAppsDir, fileName)
    }

    private fun findSystemDesktopEntry(): File? {
        val sysDirs = listOf(File("/usr/share/applications"), File("/usr/local/share/applications"))
        for (dir in sysDirs) {
            if (!dir.exists() || !dir.isDirectory) continue
            val match = dir.listFiles { f -> f.isFile && f.name.endsWith(".desktop", ignoreCase = true) && isOurDesktopFile(f) }
                ?.firstOrNull()
            if (match != null) return match
        }
        return null
    }

    fun isOurDesktopFile(file: File): Boolean {
        val lowerName = file.name.lowercase(Locale.US)
        if (lowerName == "mwextendedroutes.desktop" ||
            lowerName == "ru.mwar.extendedroutes.desktop" ||
            lowerName == "mwextendedroutes-mwextendedroutes.desktop" ||
            lowerName.startsWith("mwextendedroutes-") && lowerName.endsWith(".desktop")
        ) {
            return true
        }
        val text = runCatching {
            if (file.length() > 32_768L) return false
            file.readText(Charsets.UTF_8)
        }.getOrDefault("")
        if (text.isBlank()) return false
        return text.lineSequence().any { raw ->
            val t = raw.trim()
            t.equals("Name=mwExtendedRoutes", ignoreCase = true) ||
                t.equals("StartupWMClass=mwExtendedRoutes", ignoreCase = true) ||
                t.equals("StartupWMClass=ru-mwar-extendedroutes-desktop-MainKt", ignoreCase = true) ||
                (t.startsWith("Exec=", ignoreCase = true) && t.contains("mwExtendedRoutes", ignoreCase = true))
        }
    }

    fun cleanupDuplicateDesktopEntries(keepFile: File?): Int {
        val appsDir = File(xdgDataHomeDir(), "applications")
        if (!appsDir.exists() || !appsDir.isDirectory) return 0
        var removed = 0
        appsDir.listFiles { f -> f.isFile && f.name.endsWith(".desktop", ignoreCase = true) }?.forEach { candidate ->
            if (keepFile != null && candidate.name == keepFile.name) return@forEach
            if (isOurDesktopFile(candidate)) {
                if (runCatching { candidate.delete() }.getOrDefault(false)) {
                    removed++
                }
            }
        }
        return removed
    }

    private fun refreshLinuxDesktopCaches(appsDir: File) {
        runCatching {
            ProcessBuilder("update-desktop-database", appsDir.absolutePath)
                .redirectErrorStream(true).start().waitFor(3, java.util.concurrent.TimeUnit.SECONDS)
        }
        runCatching {
            ProcessBuilder("xdg-desktop-menu", "forceupdate")
                .redirectErrorStream(true).start().waitFor(3, java.util.concurrent.TimeUnit.SECONDS)
        }
        for (kdeCmd in listOf("kbuildsycoca6", "kbuildsycoca5")) {
            runCatching {
                ProcessBuilder(kdeCmd, "--noincremental")
                    .redirectErrorStream(true).start().waitFor(3, java.util.concurrent.TimeUnit.SECONDS)
            }
        }
    }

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
            val sysEntry = findSystemDesktopEntry()
            val desktopFile = desktopEntryFile()
            desktopFile.parentFile?.mkdirs()

            // Если системный .desktop уже точно указывает на наш текущий бинарник, удаляем лишние пользовательские копии и не плодим дубликат
            val sysMatchesExactExe = sysEntry != null && runCatching {
                sysEntry.readText(Charsets.UTF_8).contains(exe.absolutePath)
            }.getOrDefault(false)
            if (sysMatchesExactExe) {
                val removed = cleanupDuplicateDesktopEntries(keepFile = null)
                if (removed > 0) {
                    refreshLinuxDesktopCaches(desktopFile.parentFile)
                    onLog("INFO", "Удалены дублирующиеся ярлыки Linux ($removed шт., используется системный ${sysEntry.absolutePath})")
                }
                return@runCatching true
            }

            val removedDups = cleanupDuplicateDesktopEntries(keepFile = desktopFile)
            val escapedExe = exe.absolutePath.replace("\"", "\\\"")
            val iconValue = iconFile?.absolutePath ?: "mwextendedroutes"
            val content = buildString {
                appendLine("[Desktop Entry]")
                appendLine("Type=Application")
                appendLine("Version=1.0")
                appendLine("Name=mwExtendedRoutes")
                appendLine("GenericName=Proxy & DPI Router")
                appendLine("Comment=Маршрутизатор Mihomo + ByeDPI + Zapret + TG-WS + WDTT")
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
            if (changed || removedDups > 0) {
                desktopFile.writeText(content, Charsets.UTF_8)
                desktopFile.setExecutable(true)
                refreshLinuxDesktopCaches(desktopFile.parentFile)
                val dupNote = if (removedDups > 0) ", удалено дубликатов: $removedDups" else ""
                onLog("INFO", "Ярлык приложения обновлён в меню Linux (${desktopFile.absolutePath}$dupNote)")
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
                File(dir, "bin/mwextendedroutes").exists() ||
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

/**
 * Безлимитное файловое логирование последней сессии (отдельно WARN и ERROR + apply-update.log).
 * Пишет в <папка программы>/logs, а при отсутствии прав на запись — в <dataDir>/logs.
 * Не ограничено настройкой logMaxLines в интерфейсе.
 */
object DesktopSessionLogger {
    private val lock = Any()
    private val fullTimeFmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)
    private val dateOnlyFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
    private val seenCoreKeys = LinkedHashSet<String>()
    private const val MAX_SEEN_CORE_KEYS = 8000
    @Volatile
    private var initialized = false
    private var errorWriter: java.io.BufferedWriter? = null
    private var warnWriter: java.io.BufferedWriter? = null

    val logsDir: File by lazy {
        val preferred = File(DesktopDirs.appDir, "logs")
        val preferredOk = runCatching {
            preferred.mkdirs()
            val probe = File(preferred, ".mw-write-probe-${System.currentTimeMillis()}")
            val created = probe.createNewFile()
            if (created) probe.delete()
            created
        }.getOrDefault(false)
        if (preferredOk) preferred else File(DesktopDirs.dataDir, "logs").apply { mkdirs() }
    }

    val errorsFile: File get() = File(logsDir, "session-errors.log")
    val warnsFile: File get() = File(logsDir, "session-warns.log")
    val updateLogFile: File get() = File(logsDir, "apply-update.log")

    private fun rotateIfNonEmpty(active: File, prevName: String) {
        if (active.exists() && active.length() > 0L) {
            val prev = File(logsDir, prevName)
            runCatching {
                if (prev.exists()) prev.delete()
                if (!active.renameTo(prev)) {
                    active.copyTo(prev, overwrite = true)
                }
            }
        }
    }

    private fun buildHeader(kind: String): String {
        val pid = runCatching { ProcessHandle.current().pid() }.getOrDefault(0L)
        return buildString {
            appendLine("=== mwExtendedRoutes v${DesktopPlatform.appVersion} · $kind ===")
            appendLine("Время старта: ${fullTimeFmt.format(Date())}")
            appendLine("ОС: ${System.getProperty("os.name")} ${System.getProperty("os.version")} (${System.getProperty("os.arch")})")
            appendLine("PID: $pid")
            appendLine("Папка программы: ${DesktopDirs.appDir.absolutePath}")
            appendLine("Папка данных: ${DesktopDirs.dataDir.absolutePath}")
            appendLine("Папка логов: ${logsDir.absolutePath}")
            appendLine("==================================================")
        }
    }

    fun init() {
        synchronized(lock) {
            if (initialized) return
            runCatching {
                logsDir.mkdirs()
                rotateIfNonEmpty(errorsFile, "session-errors.prev.log")
                rotateIfNonEmpty(warnsFile, "session-warns.prev.log")
                errorWriter = errorsFile.bufferedWriter(Charsets.UTF_8).also {
                    it.write(buildHeader("ERRORS"))
                    it.flush()
                }
                warnWriter = warnsFile.bufferedWriter(Charsets.UTF_8).also {
                    it.write(buildHeader("WARNS"))
                    it.flush()
                }
                initialized = true
            }
            installUncaughtHandler()
        }
    }

    private fun installUncaughtHandler() {
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            logThrowable("CRASH", "UncaughtException[${thread.name}]", throwable)
            prev?.uncaughtException(thread, throwable)
        }
    }

    private fun writeLine(isError: Boolean, line: String) {
        synchronized(lock) {
            if (!initialized) init()
            val w = if (isError) errorWriter else warnWriter
            if (w != null) {
                runCatching {
                    w.write(line)
                    w.newLine()
                    w.flush()
                }
            } else {
                val f = if (isError) errorsFile else warnsFile
                runCatching {
                    f.parentFile?.mkdirs()
                    f.appendText(line + "\n", Charsets.UTF_8)
                }
            }
        }
    }

    fun record(level: String, tag: String, msg: String, timeOverride: String = "") {
        val norm = level.trim().uppercase(Locale.US)
        val isErr = norm == "ERROR" || norm == "FATAL" || norm == "CRASH"
        val isWarn = norm == "WARN" || norm == "WARNING"
        if (!isErr && !isWarn) return
        val ts = synchronized(lock) {
            if (timeOverride.isNotBlank()) {
                "${dateOnlyFmt.format(Date())} $timeOverride"
            } else {
                fullTimeFmt.format(Date())
            }
        }
        val cleanMsg = msg.replace("\r", "")
        writeLine(isErr, "[$ts] [$norm] [$tag] $cleanMsg")
    }

    fun recordCoreLogs(entries: List<DesktopLogEntry>) {
        if (entries.isEmpty()) return
        val toWrite = ArrayList<DesktopLogEntry>()
        synchronized(lock) {
            for (e in entries) {
                val norm = e.level.trim().uppercase(Locale.US)
                if (norm != "WARN" && norm != "WARNING" && norm != "ERROR" && norm != "FATAL") continue
                val key = "${e.time}|$norm|${e.tag}|${e.message}"
                if (seenCoreKeys.add(key)) {
                    toWrite.add(e)
                    if (seenCoreKeys.size > MAX_SEEN_CORE_KEYS) {
                        val it = seenCoreKeys.iterator()
                        if (it.hasNext()) { it.next(); it.remove() }
                    }
                }
            }
        }
        for (e in toWrite) {
            record(e.level, e.tag.ifBlank { "mihomo" }, e.message, timeOverride = e.time)
        }
    }

    fun logThrowable(level: String, tag: String, err: Throwable, context: String = "") {
        val sw = java.io.StringWriter()
        err.printStackTrace(java.io.PrintWriter(sw))
        val prefix = if (context.isNotBlank()) "$context: " else ""
        val message = prefix + (err.message?.ifBlank { err.javaClass.name } ?: err.javaClass.name) + "\n" + sw.toString().trimEnd()
        record(level, tag, message)
    }

    fun appendUpdateTrace(msg: String) {
        synchronized(lock) {
            runCatching {
                logsDir.mkdirs()
                val line = "[${fullTimeFmt.format(Date())}] $msg\n"
                updateLogFile.appendText(line, Charsets.UTF_8)
            }
        }
    }

    fun close() {
        synchronized(lock) {
            runCatching { errorWriter?.flush(); errorWriter?.close() }
            runCatching { warnWriter?.flush(); warnWriter?.close() }
            errorWriter = null
            warnWriter = null
            initialized = false
        }
    }
}

enum class DesktopRoutingMode(val key: String, val label: String) {
    RULE("rule", "По правилам"),
    APPS_ONLY("apps_only", "Приложения"),
    GLOBAL("global", "Весь трафик"),
    DIRECT("direct", "Напрямую");

    companion object {
        fun fromKey(k: String?) = entries.firstOrNull { it.key == k } ?: RULE
    }
}

enum class DesktopDnsEnhancedMode(val key: String, val label: String) {
    FAKE_IP("fake-ip", "Быстрый (fake-ip)"),
    REDIR_HOST("redir-host", "Совместимый (redir-host)");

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

enum class DesktopRuleMultiHopMode(val token: String, val label: String, val shortLabel: String) {
    DEFAULT("DEFAULT", "По умолч.", "По умолч."),
    CHAIN("CHAIN", "Цепочка", "Цепочка"),
    PRIO("PRIO", "Приоритет", "Приоритет");

    companion object {
        fun fromTokenOrNull(raw: String?): DesktopRuleMultiHopMode? = when (raw?.trim()?.uppercase(Locale.US)) {
            "DEFAULT" -> DEFAULT
            "CHAIN" -> CHAIN
            "PRIO", "PRIORITY", "FALLBACK" -> PRIO
            else -> null
        }

        fun isModeToken(raw: String?): Boolean = fromTokenOrNull(raw) != null
    }
}

enum class DesktopTrafficMode(val key: String, val label: String) {
    SYSTEM_PROXY("system_proxy", "Системный прокси"),
    TUN("tun", "TUN (весь трафик)");

    companion object {
        fun fromKey(k: String?) = entries.firstOrNull { it.key == k } ?: SYSTEM_PROXY
    }
}

enum class DesktopTunStack(val key: String, val label: String) {
    GVISOR("gvisor", "gVisor (по умолч.)"),
    MIXED("mixed", "Mixed (быстрее TCP)");

    companion object {
        fun fromKey(k: String?) = entries.firstOrNull { it.key.equals(k?.trim(), ignoreCase = true) } ?: GVISOR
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

enum class DesktopQuicBlockMode(val key: String, val label: String) {
    OFF("off", "Выкл"),
    SELECTED("selected", "По списку"),
    ALL("all", "Весь QUIC");

    companion object {
        fun fromKey(k: String?) = entries.firstOrNull { it.key.equals(k, ignoreCase = true) } ?: SELECTED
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
    val tunStack: DesktopTunStack = DesktopTunStack.GVISOR,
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
    val dpiSmartMode: Boolean = true,
    val dpiSmartAutoUpdateRules: Boolean = false,
    val dpiSmartTargets: List<String> = DEFAULT_SMART_TARGETS,
    val dpiSmartPriorityGroups: List<List<String>> = DEFAULT_SMART_PRIORITY_GROUPS,
    val dpiSmartAutoTested: Boolean = false,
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
    val pwdttWorkers: Int = 18,
    val pwdttObfsMode: String = "video",
    val pwdttTurnTcp: Boolean = false,
    val pwdttVkTeams: Boolean = true,
    val pwdttTurnSni: String = "",
    val pwdttDeviceId: String = "",
    val pwdttLastWorkingLink: String = "",
    val pwdttLastWorkingDeviceId: String = "",
    val pwdttKnownPairs: Map<String, String> = emptyMap(),
    val deviceName: String = (System.getenv("COMPUTERNAME") ?: System.getenv("HOSTNAME"))
        ?.trim()?.takeIf { it.isNotEmpty() } ?: "Desktop",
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
    val yamlExpanded3: Boolean = false,
    val yamlSearchExpandedOnly: Boolean = true,
    val yamlFontSizeSp: Int = 12,
    val yamlSplitBlocks: Boolean = true,
    val quicBlockMode: DesktopQuicBlockMode = DesktopQuicBlockMode.SELECTED,
    val quicBlockDomains: List<String> = emptyList(),
    val quicExcludeDomains: List<String> = emptyList(),
    val topologySimTargets: List<String> = emptyList(),
    val topologySimEnabled: Boolean = true,
    val geoAutoUpdateDays: Int = 0,
    val geoLastUpdatedMs: Long = 0L,
    val subsAutoUpdateHours: Int = 24,
    val renderApi: String = "AUTO",
    val minimalUiMode: Boolean = false,
    val minimalModeMigratedV0911: Boolean = false,
    val profilesEnabled: Boolean = false,
    val pinnedSpeedChartTabs: List<String> = emptyList(),
    val lowResourceUiMode: Boolean = false
) {
    val isZapretActiveStrategy: Boolean
        get() = dpiActiveEngine.equals("ZAPRET", ignoreCase = true)

    fun resolvedZapretDir(): File =
        if (zapretDirPath.isNotBlank()) File(zapretDirPath) else DesktopDirs.defaultZapretDir

    fun resolvedTestSites(): List<String> =
        if (dpiTestSites.isNotEmpty()) dpiTestSites else ZapretManager.DEFAULT_TEST_SITES

    fun resolvedSmartPriorityGroups(): List<List<String>> {
        val cleaned = dpiSmartPriorityGroups.map { tier ->
            tier.map { it.trim().lowercase(Locale.US) }.filter { it.isNotEmpty() }.distinct()
        }.filter { it.isNotEmpty() }
        if (cleaned.isNotEmpty()) return cleaned
        val flat = dpiSmartTargets.map { it.trim().lowercase(Locale.US) }.filter { it.isNotEmpty() }.distinct()
        return if (flat.isNotEmpty()) listOf(flat) else DEFAULT_SMART_PRIORITY_GROUPS
    }

    fun resolvedSmartTargets(): List<String> =
        resolvedSmartPriorityGroups().flatten().distinct().ifEmpty { DEFAULT_SMART_TARGETS }

    companion object {
        val DEFAULT_SMART_PRIORITY_GROUPS: List<List<String>> = listOf(
            listOf("youtube.com", "googlevideo.com", "i.ytimg.com")
        )
        val DEFAULT_SMART_TARGETS: List<String> = listOf("youtube.com", "googlevideo.com", "i.ytimg.com")
        val SMART_TARGET_PRESETS: List<Pair<String, List<String>>> = listOf(
            "YouTube" to listOf("youtube.com", "googlevideo.com", "i.ytimg.com"),
            "Discord" to listOf("discord.com", "gateway.discord.gg", "cdn.discordapp.com"),
            "Instagram" to listOf("instagram.com"),
            "Facebook" to listOf("facebook.com"),
            "Telegram Web" to listOf("web.telegram.org"),
            "X (Twitter)" to listOf("x.com"),
            "SoundCloud" to listOf("soundcloud.com"),
            "Twitch" to listOf("twitch.tv"),
            "RuTracker" to listOf("rutracker.org")
        )

        fun defaultDeviceName(): String =
            System.getenv("COMPUTERNAME")?.takeIf { it.isNotBlank() }
                ?: System.getenv("HOSTNAME")?.takeIf { it.isNotBlank() }
                ?: "Desktop"
    }
}

data class DesktopRuleRedirectBackup(
    val disabledTarget: String,
    val redirectedTo: String,
    val rulePrefixes: List<String>,
    val isProxy: Boolean = false,
    val autoDisabledProxies: List<String> = emptyList(),
    val autoDisabledGroups: List<String> = emptyList(),
    val extraGroupRules: Map<String, List<String>> = emptyMap()
)

object DesktopRuleBackupStore {
    private val backupFile: File get() = File(DesktopDirs.dataDir, "rule_redirect_backups.json")

    private fun readRoot(): JSONObject {
        val f = backupFile
        if (!f.exists()) return JSONObject()
        return runCatching { JSONObject(f.readText(Charsets.UTF_8)) }.getOrDefault(JSONObject())
    }

    private fun writeRoot(root: JSONObject) {
        runCatching {
            val f = backupFile
            f.parentFile?.mkdirs()
            f.writeText(root.toString(2), Charsets.UTF_8)
        }
    }

    private fun storageKey(targetName: String, isProxy: Boolean): String =
        (if (isProxy) "proxy_" else "grp_") + targetName.trim()

    fun saveBackup(backup: DesktopRuleRedirectBackup) {
        if (backup.disabledTarget.isBlank()) return
        if (backup.rulePrefixes.isEmpty() && backup.autoDisabledProxies.isEmpty() && backup.autoDisabledGroups.isEmpty() && backup.extraGroupRules.isEmpty()) return
        val root = readRoot()
        val obj = JSONObject().apply {
            put("disabledTarget", backup.disabledTarget)
            put("redirectedTo", backup.redirectedTo)
            put("isProxy", backup.isProxy)
            put("rulePrefixes", JSONArray().apply { backup.rulePrefixes.distinct().forEach { put(it) } })
            put("autoDisabledProxies", JSONArray().apply { backup.autoDisabledProxies.distinct().forEach { put(it) } })
            put("autoDisabledGroups", JSONArray().apply { backup.autoDisabledGroups.distinct().forEach { put(it) } })
            val extraObj = JSONObject()
            backup.extraGroupRules.forEach { (grp, list) ->
                if (grp.isNotBlank() && list.isNotEmpty()) {
                    extraObj.put(grp, JSONArray().apply { list.distinct().forEach { put(it) } })
                }
            }
            put("extraGroupRules", extraObj)
        }
        root.put(storageKey(backup.disabledTarget, backup.isProxy), obj)
        writeRoot(root)
    }

    fun loadBackup(targetName: String, isProxy: Boolean): DesktopRuleRedirectBackup? {
        if (targetName.isBlank()) return null
        val root = readRoot()
        val obj = root.optJSONObject(storageKey(targetName, isProxy)) ?: return null
        return runCatching {
            fun readStrList(arr: JSONArray?): List<String> {
                if (arr == null) return emptyList()
                val out = mutableListOf<String>()
                for (i in 0 until arr.length()) {
                    val s = arr.optString(i, "").trim()
                    if (s.isNotEmpty()) out.add(s)
                }
                return out
            }
            val extraMap = LinkedHashMap<String, List<String>>()
            val extraObj = obj.optJSONObject("extraGroupRules")
            if (extraObj != null) {
                for (k in extraObj.keys()) {
                    val list = readStrList(extraObj.optJSONArray(k))
                    if (list.isNotEmpty()) extraMap[k] = list
                }
            }
            val prefixes = readStrList(obj.optJSONArray("rulePrefixes"))
            val autoProxies = readStrList(obj.optJSONArray("autoDisabledProxies"))
            val autoGroups = readStrList(obj.optJSONArray("autoDisabledGroups"))
            val redirectedTo = obj.optString("redirectedTo", "").trim()
            if (prefixes.isEmpty() && autoProxies.isEmpty() && autoGroups.isEmpty() && extraMap.isEmpty()) null
            else DesktopRuleRedirectBackup(
                disabledTarget = obj.optString("disabledTarget", targetName),
                redirectedTo = redirectedTo,
                rulePrefixes = prefixes,
                isProxy = obj.optBoolean("isProxy", isProxy),
                autoDisabledProxies = autoProxies,
                autoDisabledGroups = autoGroups,
                extraGroupRules = extraMap
            )
        }.getOrNull()
    }

    fun clearBackup(targetName: String, isProxy: Boolean) {
        if (targetName.isBlank()) return
        val root = readRoot()
        if (root.has(storageKey(targetName, isProxy))) {
            root.remove(storageKey(targetName, isProxy))
            writeRoot(root)
        }
    }
}

/**
 * Персистентная запись об изменённом конфиге (горячее применение или требуемый перезапуск).
 * Сохраняется на диске и синхронизируется между Android и Desktop через Sync JSON.
 * Сбрасывается ТОЛЬКО при явной остановке/перезапуске с Главной или при откате.
 */
data class DesktopPendingChangeRecord(
    val requiresRestart: Boolean,
    val timestampMs: Long,
    val profileId: String,
    val profileName: String,
    val summary: String,
    val beforeBase: String,
    val beforeProxies: String,
    val beforeRules: String,
    val beforeRoutingMode: String = DesktopRoutingMode.RULE.key,
    val beforeMultiProxyMode: String = DesktopMultiProxyMode.CHAIN.key,
    val beforeGlobalGroup: String = "PROXY",
    val beforeGlobalChain: List<String> = emptyList(),
    val beforeAppsOnlyBlacklist: Boolean = false,
    val beforeAppsOnlyProxyTarget: String = "",
    val beforeAppsOnlyBlacklistPackages: List<String> = emptyList(),
    val beforeQuicBlockMode: String? = null,
    val beforeQuicBlockDomains: List<String>? = null,
    val beforeQuicExcludeDomains: List<String>? = null,
    val beforeTunStack: String? = null
) {
    fun formattedDateTime(): String = runCatching {
        java.text.SimpleDateFormat("dd.MM.yyyy HH:mm:ss", Locale.getDefault()).format(java.util.Date(timestampMs))
    }.getOrDefault("")

    fun beforeCombinedYaml(): String =
        DesktopYamlHelper.mergeYaml3Parts(beforeBase, beforeProxies, beforeRules)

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
        if (beforeTunStack != null) put("beforeTunStack", beforeTunStack)
    }

    companion object {
        fun fromJson(obj: JSONObject?): DesktopPendingChangeRecord? {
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
            val tStack = if (obj.has("beforeTunStack")) obj.optString("beforeTunStack", "").takeIf { it.isNotBlank() } else null
            return DesktopPendingChangeRecord(
                requiresRestart = obj.optBoolean("requiresRestart", false),
                timestampMs = ts,
                profileId = obj.optString("profileId", ""),
                profileName = obj.optString("profileName", ""),
                summary = obj.optString("summary", ""),
                beforeBase = obj.optString("beforeBase", ""),
                beforeProxies = obj.optString("beforeProxies", ""),
                beforeRules = obj.optString("beforeRules", ""),
                beforeRoutingMode = obj.optString("beforeRoutingMode", DesktopRoutingMode.RULE.key),
                beforeMultiProxyMode = obj.optString("beforeMultiProxyMode", DesktopMultiProxyMode.CHAIN.key),
                beforeGlobalGroup = obj.optString("beforeGlobalGroup", "PROXY"),
                beforeGlobalChain = chain,
                beforeAppsOnlyBlacklist = obj.optBoolean("beforeAppsOnlyBlacklist", false),
                beforeAppsOnlyProxyTarget = obj.optString("beforeAppsOnlyProxyTarget", ""),
                beforeAppsOnlyBlacklistPackages = blPkgs,
                beforeQuicBlockMode = qMode,
                beforeQuicBlockDomains = qDomains,
                beforeQuicExcludeDomains = qExcludes,
                beforeTunStack = tStack
            )
        }
    }
}

object DesktopPendingChangeStore {
    private val storeFile: File get() = File(DesktopDirs.dataDir, "pending_hot_change.json")

    fun load(): DesktopPendingChangeRecord? {
        val f = storeFile
        if (!f.exists()) return null
        return runCatching {
            DesktopPendingChangeRecord.fromJson(JSONObject(f.readText(Charsets.UTF_8)))
        }.getOrNull()
    }

    fun save(record: DesktopPendingChangeRecord?) {
        runCatching {
            val f = storeFile
            if (record == null) {
                if (f.exists()) f.delete()
            } else {
                f.parentFile?.mkdirs()
                f.writeText(record.toJson().toString(2), Charsets.UTF_8)
            }
        }
    }
}

/**
 * Локальное хранилище состояния UI (~/.mwExtendedRoutes/ui_state.json):
 * развёрнутость карточек/блоков и последние открытые вкладки/подвкладки.
 * Хранится строго локально на устройстве и НИКОГДА не попадает в общий JSON-файл синхронизации.
 */
object DesktopUiStateStore {
    private val file: File get() = File(DesktopDirs.dataDir, "ui_state.json")
    private val ioLock = Any()
    private val values = java.util.concurrent.ConcurrentHashMap<String, Any>()
    @Volatile
    private var loaded = false
    @Volatile
    private var dirty = false
    private val scheduler by lazy {
        java.util.concurrent.Executors.newSingleThreadScheduledExecutor { r ->
            Thread(r, "mw-ui-state-writer").apply { isDaemon = true }
        }
    }
    @Volatile
    private var pendingFlush: java.util.concurrent.ScheduledFuture<*>? = null

    private fun ensureLoaded() {
        if (loaded) return
        synchronized(ioLock) {
            if (loaded) return
            runCatching {
                val f = file
                if (f.isFile) {
                    val obj = JSONObject(f.readText(Charsets.UTF_8))
                    val it = obj.keys()
                    while (it.hasNext()) {
                        val k = it.next()
                        val v = obj.opt(k)
                        if (v is Boolean || v is Int || v is Number || v is String) {
                            values[k] = when (v) {
                                is Boolean -> v
                                is Int -> v
                                is Number -> v.toInt()
                                else -> v.toString()
                            }
                        }
                    }
                }
            }
            loaded = true
        }
    }

    private fun scheduleFlush() {
        dirty = true
        runCatching {
            pendingFlush?.cancel(false)
            pendingFlush = scheduler.schedule({ flushNow() }, 200L, java.util.concurrent.TimeUnit.MILLISECONDS)
        }
    }

    fun flushNow() {
        if (!dirty) return
        synchronized(ioLock) {
            if (!dirty) return
            dirty = false
            runCatching {
                val obj = JSONObject()
                for ((k, v) in values) {
                    obj.put(k, v)
                }
                val f = file
                f.parentFile?.mkdirs()
                f.writeText(obj.toString(2), Charsets.UTF_8)
            }
        }
    }

    fun getBool(key: String, default: Boolean): Boolean {
        ensureLoaded()
        return when (val v = values[key]) {
            is Boolean -> v
            is String -> v.toBooleanStrictOrNull() ?: default
            else -> default
        }
    }

    fun setBool(key: String, value: Boolean) {
        ensureLoaded()
        if (values[key] == value) return
        values[key] = value
        scheduleFlush()
    }

    fun getInt(key: String, default: Int): Int {
        ensureLoaded()
        return when (val v = values[key]) {
            is Int -> v
            is Number -> v.toInt()
            is String -> v.toIntOrNull() ?: default
            else -> default
        }
    }

    fun setInt(key: String, value: Int) {
        ensureLoaded()
        if (values[key] == value) return
        values[key] = value
        scheduleFlush()
    }

    fun getString(key: String, default: String): String {
        ensureLoaded()
        return (values[key] as? String) ?: default
    }

    fun setString(key: String, value: String) {
        ensureLoaded()
        if (values[key] == value) return
        values[key] = value
        scheduleFlush()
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
        if (!f.exists()) return DesktopSettings(minimalUiMode = false, minimalModeMigratedV0911 = true)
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
            val smartTargetsArr = j.optJSONArray("dpiSmartTargets")
            val smartTargets = if (smartTargetsArr != null) {
                (0 until smartTargetsArr.length()).mapNotNull { smartTargetsArr.optString(it).trim().takeIf(String::isNotBlank) }.distinct()
            } else DesktopSettings.DEFAULT_SMART_TARGETS
            val smartGroupsArr = j.optJSONArray("dpiSmartPriorityGroups")
            val smartPriorityGroups: List<List<String>> = if (smartGroupsArr != null && smartGroupsArr.length() > 0) {
                buildList {
                    for (gi in 0 until smartGroupsArr.length()) {
                        val sub = smartGroupsArr.optJSONArray(gi) ?: continue
                        val tier = (0 until sub.length()).mapNotNull { sub.optString(it).trim().lowercase(Locale.US).takeIf(String::isNotBlank) }.distinct()
                        if (tier.isNotEmpty()) add(tier)
                    }
                }.ifEmpty {
                    if (smartTargets.isNotEmpty()) listOf(smartTargets) else DesktopSettings.DEFAULT_SMART_PRIORITY_GROUPS
                }
            } else {
                if (smartTargets.isNotEmpty()) listOf(smartTargets) else DesktopSettings.DEFAULT_SMART_PRIORITY_GROUPS
            }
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
            val loadedRoutingMode = DesktopRoutingMode.fromKey(j.optString("routingMode"))
            val alreadyMigratedV0911 = j.optBoolean("minimalModeMigratedV0911", false)
            val resolvedMinimalUiMode = if (!alreadyMigratedV0911) {
                if (loadedRoutingMode != DesktopRoutingMode.RULE) true else j.optBoolean("minimalUiMode", false)
            } else {
                j.optBoolean("minimalUiMode", false)
            }
            val loadedSettings = DesktopSettings(
                routingMode = loadedRoutingMode,
                dnsEnhancedMode = DesktopDnsEnhancedMode.fromKey(j.optString("dnsEnhancedMode", "fake-ip")),
                multiProxyMode = DesktopMultiProxyMode.fromKey(j.optString("multiProxyMode", "chain")),
                trafficMode = DesktopTrafficMode.fromKey(j.optString("trafficMode")),
                tunStack = DesktopTunStack.fromKey(j.optString("tunStack", DesktopTunStack.GVISOR.key)),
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
                dpiSmartMode = j.optBoolean("dpiSmartMode", true),
                dpiSmartAutoUpdateRules = j.optBoolean("dpiSmartAutoUpdateRules", false),
                dpiSmartTargets = smartPriorityGroups.flatten().distinct().ifEmpty { DesktopSettings.DEFAULT_SMART_TARGETS },
                dpiSmartPriorityGroups = smartPriorityGroups,
                dpiSmartAutoTested = j.optBoolean("dpiSmartAutoTested", false),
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
                pwdttWorkers = DesktopPwdttManager.normalizeWorkers(j.optInt("pwdttWorkers", 18)),
                pwdttObfsMode = j.optString("pwdttObfsMode", "video").ifBlank { "video" },
                pwdttTurnTcp = j.optBoolean("pwdttTurnTcp", false),
                pwdttVkTeams = j.optBoolean("pwdttVkTeams", true),
                pwdttTurnSni = j.optString("pwdttTurnSni", ""),
                pwdttDeviceId = j.optString("pwdttDeviceId", "").trim(),
                pwdttLastWorkingLink = j.optString("pwdttLastWorkingLink", "").trim(),
                pwdttLastWorkingDeviceId = j.optString("pwdttLastWorkingDeviceId", "").trim(),
                pwdttKnownPairs = j.optJSONObject("pwdttKnownPairs")?.let { obj ->
                    buildMap {
                        val keys = obj.keys()
                        while (keys.hasNext()) {
                            val k = keys.next().trim()
                            val v = obj.optString(k, "").trim()
                            if (k.isNotEmpty() && v.isNotEmpty()) put(k, v)
                        }
                    }
                } ?: emptyMap(),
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
                yamlExpanded3 = j.optBoolean("yamlExpanded3", false),
                yamlSearchExpandedOnly = j.optBoolean("yamlSearchExpandedOnly", true),
                yamlFontSizeSp = j.optInt("yamlFontSizeSp", 12).coerceIn(9, 20),
                yamlSplitBlocks = j.optBoolean("yamlSplitBlocks", true),
                quicBlockMode = DesktopQuicBlockMode.fromKey(j.optString("quicBlockMode", DesktopQuicBlockMode.SELECTED.key)),
                quicBlockDomains = j.optJSONArray("quicBlockDomains")?.let { arr ->
                    (0 until arr.length()).mapNotNull { arr.optString(it).trim().lowercase(Locale.US).takeIf(String::isNotBlank) }.distinct()
                } ?: emptyList(),
                quicExcludeDomains = j.optJSONArray("quicExcludeDomains")?.let { arr ->
                    (0 until arr.length()).mapNotNull { arr.optString(it).trim().lowercase(Locale.US).takeIf(String::isNotBlank) }.distinct()
                } ?: emptyList(),
                topologySimTargets = j.optJSONArray("topologySimTargets")?.let { arr ->
                    (0 until arr.length()).mapNotNull { arr.optString(it).trim().takeIf(String::isNotBlank) }.distinct()
                } ?: emptyList(),
                topologySimEnabled = j.optBoolean("topologySimEnabled", true),
                geoAutoUpdateDays = j.optInt("geoAutoUpdateDays", 0).coerceIn(0, 90),
                geoLastUpdatedMs = j.optLong("geoLastUpdatedMs", 0L).coerceAtLeast(0L),
                subsAutoUpdateHours = j.optInt("subsAutoUpdateHours", 24).coerceIn(0, 720),
                renderApi = j.optString("renderApi", "AUTO").uppercase(Locale.US).takeIf {
                    it in setOf("AUTO", "DIRECT3D", "OPENGL", "SOFTWARE_FAST")
                } ?: "AUTO",
                minimalUiMode = resolvedMinimalUiMode,
                minimalModeMigratedV0911 = true,
                profilesEnabled = j.optBoolean("profilesEnabled", false),
                pinnedSpeedChartTabs = j.optJSONArray("pinnedSpeedChartTabs")?.let { arr ->
                    (0 until arr.length()).mapNotNull { arr.optString(it).trim().takeIf(String::isNotBlank) }.distinct()
                } ?: emptyList(),
                lowResourceUiMode = j.optBoolean("lowResourceUiMode", false)
            )
            if (!alreadyMigratedV0911) {
                runCatching { save(loadedSettings) }
            }
            loadedSettings
        }.getOrDefault(DesktopSettings(minimalUiMode = false, minimalModeMigratedV0911 = true))
    }

    fun save(s: DesktopSettings) {
        val j = JSONObject().apply {
            put("routingMode", s.routingMode.key)
            put("dnsEnhancedMode", s.dnsEnhancedMode.key)
            put("multiProxyMode", s.multiProxyMode.key)
            put("trafficMode", s.trafficMode.key)
            put("tunStack", s.tunStack.key)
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
            put("dpiSmartMode", s.dpiSmartMode)
            put("dpiSmartAutoUpdateRules", s.dpiSmartAutoUpdateRules)
            put("dpiSmartTargets", JSONArray(s.resolvedSmartTargets()))
            put("dpiSmartPriorityGroups", JSONArray().apply {
                s.resolvedSmartPriorityGroups().forEach { tier -> put(JSONArray(tier)) }
            })
            put("dpiSmartAutoTested", s.dpiSmartAutoTested)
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
            put("pwdttWorkers", DesktopPwdttManager.normalizeWorkers(s.pwdttWorkers))
            put("pwdttObfsMode", s.pwdttObfsMode)
            put("pwdttTurnTcp", s.pwdttTurnTcp)
            put("pwdttVkTeams", s.pwdttVkTeams)
            put("pwdttTurnSni", s.pwdttTurnSni)
            if (s.pwdttDeviceId.isNotBlank()) put("pwdttDeviceId", s.pwdttDeviceId.trim())
            if (s.pwdttLastWorkingLink.isNotBlank()) put("pwdttLastWorkingLink", s.pwdttLastWorkingLink.trim())
            if (s.pwdttLastWorkingDeviceId.isNotBlank()) put("pwdttLastWorkingDeviceId", s.pwdttLastWorkingDeviceId.trim())
            if (s.pwdttKnownPairs.isNotEmpty()) {
                put("pwdttKnownPairs", JSONObject().apply {
                    s.pwdttKnownPairs.forEach { (k, v) ->
                        if (k.isNotBlank() && v.isNotBlank()) put(k.trim(), v.trim())
                    }
                })
            }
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
            put("yamlExpanded3", s.yamlExpanded3)
            put("yamlSearchExpandedOnly", s.yamlSearchExpandedOnly)
            put("yamlFontSizeSp", s.yamlFontSizeSp)
            put("yamlSplitBlocks", s.yamlSplitBlocks)
            put("quicBlockMode", s.quicBlockMode.key)
            put("quicBlockDomains", JSONArray(s.quicBlockDomains))
            put("quicExcludeDomains", JSONArray(s.quicExcludeDomains))
            put("topologySimTargets", JSONArray(s.topologySimTargets))
            put("topologySimEnabled", s.topologySimEnabled)
            put("geoAutoUpdateDays", s.geoAutoUpdateDays)
            put("geoLastUpdatedMs", s.geoLastUpdatedMs)
            put("subsAutoUpdateHours", s.subsAutoUpdateHours)
            put("renderApi", s.renderApi)
            put("minimalUiMode", s.minimalUiMode)
            put("minimalModeMigratedV0911", s.minimalModeMigratedV0911)
            put("profilesEnabled", s.profilesEnabled)
            put("pinnedSpeedChartTabs", JSONArray(s.pinnedSpeedChartTabs))
            put("lowResourceUiMode", s.lowResourceUiMode)
        }
        DesktopDirs.settingsFile.writeText(j.toString(2), Charsets.UTF_8)
    }

    data class DesktopBrowserQuicPolicyStatus(
        val disabledInBrowsers: Boolean,
        val activeBrowsers: List<String>,
        val scopeLabel: String
    )

    object BrowserQuicPolicy {
        private val winTargets = listOf(
            "Chrome" to "Software\\Policies\\Google\\Chrome",
            "Edge" to "Software\\Policies\\Microsoft\\Edge",
            "Brave" to "Software\\Policies\\BraveSoftware\\Brave",
            "Vivaldi" to "Software\\Policies\\Vivaldi",
            "Yandex" to "Software\\Policies\\YandexBrowser"
        )
        private val linuxPolicyFiles = listOf(
            "Chrome" to "/etc/opt/chrome/policies/managed/mw-disable-quic.json",
            "Chromium" to "/etc/chromium/policies/managed/mw-disable-quic.json",
            "Edge" to "/etc/opt/edge/policies/managed/mw-disable-quic.json",
            "Brave" to "/etc/brave/policies/managed/mw-disable-quic.json"
        )

        fun queryStatus(): DesktopBrowserQuicPolicyStatus {
            if (DesktopPlatform.isWindows) {
                val active = mutableListOf<String>()
                var hasMachine = false
                for ((name, subKey) in winTargets) {
                    val hklm = queryWinRegQuicZero("HKLM\\$subKey")
                    val hkcu = if (!hklm) queryWinRegQuicZero("HKCU\\$subKey") else false
                    if (hklm || hkcu) {
                        active.add(name)
                        if (hklm) hasMachine = true
                    }
                }
                val scope = when {
                    active.isEmpty() -> ""
                    hasMachine -> "HKLM"
                    else -> "HKCU"
                }
                return DesktopBrowserQuicPolicyStatus(active.isNotEmpty(), active, scope)
            }
            if (DesktopPlatform.isLinux) {
                val active = mutableListOf<String>()
                for ((name, path) in linuxPolicyFiles) {
                    val f = File(path)
                    if (f.exists()) {
                        val txt = runCatching { f.readText(Charsets.UTF_8) }.getOrDefault("")
                        if (txt.contains("\"QuicAllowed\"") && txt.contains("false", ignoreCase = true)) {
                            active.add(name)
                        }
                    }
                }
                return DesktopBrowserQuicPolicyStatus(active.isNotEmpty(), active, if (active.isNotEmpty()) "/etc/.../policies" else "")
            }
            return DesktopBrowserQuicPolicyStatus(false, emptyList(), "")
        }

        private fun queryWinRegQuicZero(fullKey: String): Boolean = runCatching {
            val proc = ProcessBuilder("reg.exe", "query", fullKey, "/v", "QuicAllowed")
                .redirectErrorStream(true).start()
            val out = proc.inputStream.bufferedReader(Charsets.UTF_8).readText()
            proc.waitFor(3, java.util.concurrent.TimeUnit.SECONDS)
            proc.exitValue() == 0 && Regex("""QuicAllowed\s+REG_DWORD\s+0x0\b""", RegexOption.IGNORE_CASE).containsMatchIn(out)
        }.getOrDefault(false)

        fun setQuicDisabled(disableQuic: Boolean): Result<String> = runCatching {
            if (DesktopPlatform.isWindows) {
                val roots = if (DesktopPlatform.isAdmin) listOf("HKLM", "HKCU") else listOf("HKCU")
                var okCount = 0
                for (root in roots) {
                    for ((_, subKey) in winTargets) {
                        val fullKey = "$root\\$subKey"
                        val args = if (disableQuic) {
                            listOf("reg.exe", "add", fullKey, "/v", "QuicAllowed", "/t", "REG_DWORD", "/d", "0", "/f")
                        } else {
                            listOf("reg.exe", "delete", fullKey, "/v", "QuicAllowed", "/f")
                        }
                        val p = ProcessBuilder(args).redirectErrorStream(true).start()
                        p.inputStream.bufferedReader().readText()
                        p.waitFor(4, java.util.concurrent.TimeUnit.SECONDS)
                        if (p.exitValue() == 0) okCount++
                    }
                }
                if (disableQuic && okCount == 0) error("Не удалось записать политику QuicAllowed в реестр Windows")
                if (disableQuic) {
                    val scopeHint = if (DesktopPlatform.isAdmin) "HKLM + HKCU" else "HKCU"
                    "Политика QuicAllowed=0 применена ($scopeHint) для Chrome/Edge/Brave/Vivaldi/Yandex. Перезапустите браузер или нажмите «Обновить политики» на chrome://policy."
                } else {
                    "Политика QuicAllowed удалена — браузеры вернутся к стандартному QUIC после перезапуска."
                }
            } else if (DesktopPlatform.isLinux) {
                val script = if (disableQuic) {
                    linuxPolicyFiles.joinToString(" && ") { (_, p) ->
                        val dir = p.substringBeforeLast('/')
                        "mkdir -p '$dir' && printf '{\"QuicAllowed\": false}\\n' > '$p' && chmod 644 '$p'"
                    }
                } else {
                    linuxPolicyFiles.joinToString("; ") { (_, p) -> "rm -f '$p'" } + "; true"
                }
                val cmd = if (DesktopPlatform.isAdmin) listOf("sh", "-c", script) else listOf("pkexec", "sh", "-c", script)
                val p = ProcessBuilder(cmd).redirectErrorStream(true).start()
                val out = p.inputStream.bufferedReader(Charsets.UTF_8).readText().trim()
                val finished = p.waitFor(30, java.util.concurrent.TimeUnit.SECONDS)
                if (!finished) {
                    p.destroyForcibly()
                    error("Таймаут применения политики браузеров")
                }
                if (p.exitValue() != 0) error(out.ifBlank { "Отменено или ошибка применения политики (код ${p.exitValue()})" })
                if (disableQuic) {
                    "Политика QuicAllowed=false записана для Chrome/Chromium/Edge/Brave. Перезапустите браузер или обновите chrome://policy."
                } else {
                    "Файлы политики QuicAllowed удалены — браузеры вернутся к стандартному QUIC."
                }
            } else {
                error("Политика браузеров поддерживается на Windows и Linux")
            }
        }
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

    fun exportJsonToDownloads(jsonText: String, filePrefix: String = "mwExtendedRoutes"): File {
        val dir = resolveDownloadsDir()
        val stamp = java.text.SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(java.util.Date())
        val outFile = File(dir, "$filePrefix-$stamp.json")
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
            val hasActive = profiles.any { it.id == settings.activeProfileId }
            profiles.mapIndexed { idx, p ->
                if (p.id == settings.activeProfileId || (!hasActive && idx == 0)) p.copy(configYaml = configYaml) else p
            }
        } else {
            val devName = settings.deviceName.trim().ifEmpty { DesktopSettings.defaultDeviceName() }
            listOf(DesktopProfileEntry(settings.activeProfileId, "Профиль $devName", configYaml))
        }
        val devNameClean = settings.deviceName.trim().ifEmpty { DesktopSettings.defaultDeviceName() }
        val activeProfileName = if (settings.profilesEnabled) {
            allProfiles.firstOrNull { it.id == settings.activeProfileId }?.name
                ?: allProfiles.firstOrNull()?.name
                ?: devNameClean
        } else {
            devNameClean
        }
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
                put("byeDpiEnabled", settings.byeDpiEnabled)
                put("byeDpiArgs", settings.byeDpiArgs)
                put("byeDpiSni", settings.byeDpiSni)
                put("updatedAtMs", p.updatedAt)
                if (p.overrideRulesYaml.isNotBlank()) put("overrideRulesYaml", p.overrideRulesYaml)
                if (p.overrideProxiesYaml.isNotBlank()) put("overrideProxiesYaml", p.overrideProxiesYaml)
                if (p.routingModeOverride.isNotBlank()) put("routingModeOverride", p.routingModeOverride)
                if (p.dnsModeOverride.isNotBlank()) put("dnsModeOverride", p.dnsModeOverride)
                if (p.globalProxyOverride.isNotBlank()) put("globalProxyOverride", p.globalProxyOverride)
                if (p.wdttLinkOverride.isNotBlank()) put("wdttLinkOverride", p.wdttLinkOverride)
                if (p.wdttLastWorkingLink.isNotBlank()) put("wdttLastWorkingLink", p.wdttLastWorkingLink)
                if (p.wdttLastWorkingDeviceId.isNotBlank()) put("wdttLastWorkingDeviceId", p.wdttLastWorkingDeviceId)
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
            put("sharedConfigYaml", configYaml)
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
                    put("quicBlockMode", settings.quicBlockMode.key)
                    put("quicBlockDomains", JSONArray(settings.quicBlockDomains))
                    put("quicExcludeDomains", JSONArray(settings.quicExcludeDomains))
                    put("geoAutoUpdateDays", settings.geoAutoUpdateDays)
                    put("subsAutoUpdateHours", settings.subsAutoUpdateHours)
                    put("dpiSmartMode", settings.dpiSmartMode)
                    put("dpiSmartAutoUpdateRules", settings.dpiSmartAutoUpdateRules)
                    put("smartPriorityGroups", JSONArray().apply {
                        settings.resolvedSmartPriorityGroups().forEach { tier -> put(JSONArray(tier)) }
                    })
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
                if (settings.pwdttLink.isNotBlank()) {
                    val parsedWdtt = DesktopPwdttManager.parseWdttLink(settings.pwdttLink.trim())
                    if (parsedWdtt != null) {
                        val effectiveDeviceId = DesktopPwdttManager.getOrCreateDeviceId(settings)
                        val pwdttArr = JSONArray()
                        pwdttArr.put(JSONObject().apply {
                            put("id", "wdtt-shared")
                            put("proxyName", DesktopPwdttManager.PROXY_NAME)
                            put("groupName", "")
                            put("localPort", settings.pwdttPort)
                            put("peerAddr", parsedWdtt.peerAddr)
                            put("password", parsedWdtt.password)
                            put("hashes", JSONArray(parsedWdtt.hashes))
                            put("deviceId", effectiveDeviceId)
                            put("workers", DesktopPwdttManager.normalizeWorkers(settings.pwdttWorkers))
                            put("obfsMode", settings.pwdttObfsMode.ifBlank { "video" })
                            put("turnTcp", settings.pwdttTurnTcp || parsedWdtt.turnTcp)
                            put("enabled", settings.pwdttEnabled)
                            put("rawLink", settings.pwdttLink.trim())
                            put("vkTeams", settings.pwdttVkTeams || parsedWdtt.hashes.isEmpty())
                            put("turnSni", settings.pwdttTurnSni.trim().ifBlank { parsedWdtt.turnSni })
                            if (settings.pwdttLastWorkingLink.isNotBlank()) put("lastWorkingLink", settings.pwdttLastWorkingLink.trim())
                            if (settings.pwdttLastWorkingDeviceId.isNotBlank()) put("lastWorkingDeviceId", settings.pwdttLastWorkingDeviceId.trim())
                        })
                        put("pwdttProfiles", pwdttArr)
                    }
                }
                if (settings.pwdttKnownPairs.isNotEmpty()) {
                    put("wdttKnownPairs", JSONObject().apply {
                        settings.pwdttKnownPairs.forEach { (k, v) ->
                            if (k.isNotBlank() && v.isNotBlank()) put(k.trim(), v.trim())
                        }
                    })
                }
                DesktopPendingChangeStore.load()?.let { pending ->
                    put("pendingHotChange", pending.toJson())
                }
                val sharedNamedArr = DesktopStoreManager.serializeSharedNamedVersionsArray()
                if (sharedNamedArr.length() > 0) {
                    put("namedConfigVersions", sharedNamedArr)
                }
                val deletedNamedObj = DesktopStoreManager.serializeDeletedNamedVersionsObject()
                if (deletedNamedObj.length() > 0) {
                    put("deletedNamedConfigVersions", deletedNamedObj)
                }
                DesktopStoreManager.resolveActiveManualNamedSnapshot()?.let { activeNamed ->
                    put("sourceActiveNamedVersionKey", activeNamed.id)
                    put("sourceActiveNamedVersionTitle", activeNamed.label)
                }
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
        // Подхватываем профили и их переопределения (правила/прокси/режим/DNS) из общего JSON v1
        if (profiles != null && profiles.length() > 0) {
            runCatching {
                val fallbackYaml = root.optString("sharedConfigYaml", "").trim()
                    .ifBlank { runCatching { DesktopDirs.configFile.readText(Charsets.UTF_8) }.getOrDefault("") }
                val localProfiles = DesktopStoreManager.loadProfiles(fallbackYaml)
                val byId = linkedMapOf<String, DesktopProfileEntry>()
                localProfiles.forEach { byId[it.id] = it }
                for (i in 0 until profiles.length()) {
                    val o = profiles.optJSONObject(i) ?: continue
                    val id = o.optString("id", "").trim()
                    if (id.isBlank()) continue
                    val name = o.optString("name", "Профиль #${i + 1}").trim().ifBlank { "Профиль #${i + 1}" }
                    val devArr = o.optJSONArray("deviceNames")
                    val devs = if (devArr != null) {
                        (0 until devArr.length()).mapNotNull { devArr.optString(it).trim().takeIf(String::isNotBlank) }.distinct()
                    } else emptyList()
                    val ssidArr = o.optJSONArray("wifiSsids")
                    val ssids = if (ssidArr != null) {
                        (0 until ssidArr.length()).mapNotNull { ssidArr.optString(it).trim().takeIf(String::isNotBlank) }.distinct()
                    } else emptyList()
                    val incUpdatedAt = o.optLong("updatedAtMs", o.optLong("updatedAt", System.currentTimeMillis()))
                    val incOvRules = o.optString("overrideRulesYaml", "")
                    val incOvProxies = o.optString("overrideProxiesYaml", "")
                    val incModeOv = o.optString("routingModeOverride", "")
                    val incDnsOv = o.optString("dnsModeOverride", "")
                    val incGlobalProxyOv = o.optString("globalProxyOverride", "")
                    val incWdttLinkOv = o.optString("wdttLinkOverride", "").trim()
                    val incWdttLastLink = o.optString("wdttLastWorkingLink", "").trim()
                    val incWdttLastDev = o.optString("wdttLastWorkingDeviceId", "").trim()
                    val incYaml = o.optString("configYaml", "").trim().ifBlank {
                        val p1 = o.optString("baseYaml", "").trim()
                        val p2 = o.optString("proxiesYaml", "").trim()
                        val p3 = o.optString("rulesYaml", "").trim()
                        if (p1.isNotEmpty() || p2.isNotEmpty() || p3.isNotEmpty()) {
                            DesktopYamlHelper.mergeYaml3Parts(p1, p2, p3)
                        } else fallbackYaml
                    }
                    val incEntry = DesktopProfileEntry(
                        id = id,
                        name = name,
                        configYaml = incYaml,
                        updatedAt = incUpdatedAt,
                        deviceNames = devs,
                        networkTrigger = o.optString("networkTrigger", "any").ifBlank { "any" },
                        wifiSsids = ssids,
                        overrideRulesYaml = incOvRules,
                        overrideProxiesYaml = incOvProxies,
                        routingModeOverride = incModeOv,
                        dnsModeOverride = incDnsOv,
                        globalProxyOverride = incGlobalProxyOv,
                        wdttLinkOverride = incWdttLinkOv,
                        wdttLastWorkingLink = incWdttLastLink,
                        wdttLastWorkingDeviceId = incWdttLastDev
                    )
                    val prev = byId[id]
                    if (prev == null) {
                        byId[id] = incEntry
                    } else if (incUpdatedAt >= prev.updatedAt) {
                        val incHasAnyOv = incOvRules.isNotBlank() || incOvProxies.isNotBlank() ||
                            incModeOv.isNotBlank() || incDnsOv.isNotBlank() || incGlobalProxyOv.isNotBlank() ||
                            incWdttLinkOv.isNotBlank()
                        byId[id] = if (incHasAnyOv) {
                            incEntry.copy(
                                wdttLastWorkingLink = incWdttLastLink.ifBlank { prev.wdttLastWorkingLink },
                                wdttLastWorkingDeviceId = incWdttLastDev.ifBlank { prev.wdttLastWorkingDeviceId }
                            )
                        } else {
                            incEntry.copy(
                                overrideRulesYaml = prev.overrideRulesYaml,
                                overrideProxiesYaml = prev.overrideProxiesYaml,
                                routingModeOverride = prev.routingModeOverride,
                                dnsModeOverride = prev.dnsModeOverride,
                                globalProxyOverride = prev.globalProxyOverride,
                                wdttLinkOverride = prev.wdttLinkOverride,
                                wdttLastWorkingLink = incWdttLastLink.ifBlank { prev.wdttLastWorkingLink },
                                wdttLastWorkingDeviceId = incWdttLastDev.ifBlank { prev.wdttLastWorkingDeviceId }
                            )
                        }
                    }
                }
                if (byId.isNotEmpty()) {
                    DesktopStoreManager.saveProfiles(byId.values.toList())
                }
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
        val importedPriorityGroups: List<List<String>> = sys?.optJSONArray("smartPriorityGroups")?.let { arr ->
            buildList {
                for (gi in 0 until arr.length()) {
                    val sub = arr.optJSONArray(gi) ?: continue
                    val tier = (0 until sub.length()).mapNotNull { sub.optString(it).trim().lowercase(Locale.US).takeIf(String::isNotBlank) }.distinct()
                    if (tier.isNotEmpty()) add(tier)
                }
            }.takeIf { it.isNotEmpty() }
        } ?: current.resolvedSmartPriorityGroups()
        extras?.optJSONObject("pendingHotChange")?.let { pObj ->
            DesktopPendingChangeRecord.fromJson(pObj)?.let { incomingPending ->
                val localPending = DesktopPendingChangeStore.load()
                if (localPending == null || incomingPending.timestampMs >= localPending.timestampMs) {
                    DesktopPendingChangeStore.save(incomingPending)
                }
            }
        }

        var impPwdttEnabled = current.pwdttEnabled
        var impPwdttPort = current.pwdttPort
        var impPwdttLink = current.pwdttLink
        var impPwdttWorkers = current.pwdttWorkers
        var impPwdttObfsMode = current.pwdttObfsMode
        var impPwdttTurnTcp = current.pwdttTurnTcp
        var impPwdttVkTeams = current.pwdttVkTeams
        var impPwdttTurnSni = current.pwdttTurnSni
        var impPwdttDeviceId = current.pwdttDeviceId
        var impPwdttLastLink = current.pwdttLastWorkingLink
        var impPwdttLastDev = current.pwdttLastWorkingDeviceId
        val impKnownPairs = LinkedHashMap<String, String>(current.pwdttKnownPairs)
        extras?.optJSONObject("wdttKnownPairs")?.let { obj ->
            val keys = obj.keys()
            while (keys.hasNext()) {
                val k = keys.next().trim()
                val v = obj.optString(k, "").trim()
                if (k.isNotEmpty() && v.isNotEmpty()) impKnownPairs[k] = v
            }
        }
        extras?.optJSONArray("pwdttProfiles")?.let { arr ->
            var picked: JSONObject? = null
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                if (o.optString("rawLink").isNotBlank() && o.optBoolean("enabled", true)) {
                    picked = o
                    break
                }
                if (picked == null && o.optString("rawLink").isNotBlank()) picked = o
            }
            picked?.let { o ->
                impPwdttEnabled = o.optBoolean("enabled", current.pwdttEnabled)
                impPwdttPort = o.optInt("localPort", current.pwdttPort).coerceIn(1024, 65535)
                impPwdttLink = o.optString("rawLink", current.pwdttLink).trim().ifBlank { current.pwdttLink }
                impPwdttWorkers = DesktopPwdttManager.normalizeWorkers(o.optInt("workers", current.pwdttWorkers))
                impPwdttObfsMode = o.optString("obfsMode", current.pwdttObfsMode).ifBlank { "video" }
                impPwdttTurnTcp = o.optBoolean("turnTcp", current.pwdttTurnTcp)
                impPwdttVkTeams = o.optBoolean("vkTeams", current.pwdttVkTeams)
                impPwdttTurnSni = o.optString("turnSni", current.pwdttTurnSni)
                val incDev = o.optString("deviceId", "").trim()
                if (incDev.isNotBlank()) {
                    impPwdttDeviceId = incDev
                }
                val incLastL = o.optString("lastWorkingLink", "").trim()
                val incLastD = o.optString("lastWorkingDeviceId", "").trim()
                if (incLastL.isNotBlank() && incLastD.isNotBlank()) {
                    impPwdttLastLink = incLastL
                    impPwdttLastDev = incLastD
                    impKnownPairs[incLastL] = incLastD
                }
            }
        }

        val next = current.copy(
            routingMode = current.routingMode,
            byeDpiEnabled = chosenProfile?.optBoolean("byeDpiEnabled", current.byeDpiEnabled) ?: current.byeDpiEnabled,
            byeDpiArgs = chosenProfile?.optString("byeDpiArgs", current.byeDpiArgs)?.ifBlank { current.byeDpiArgs } ?: current.byeDpiArgs,
            byeDpiSni = chosenProfile?.optString("byeDpiSni", current.byeDpiSni)?.ifBlank { current.byeDpiSni } ?: current.byeDpiSni,
            byeDpiFavoritePresetKeys = mergedFavKeys,
            dpiSmartMode = sys?.optBoolean("dpiSmartMode", current.dpiSmartMode) ?: current.dpiSmartMode,
            dpiSmartAutoUpdateRules = sys?.optBoolean("dpiSmartAutoUpdateRules", current.dpiSmartAutoUpdateRules) ?: current.dpiSmartAutoUpdateRules,
            dpiSmartPriorityGroups = importedPriorityGroups,
            dpiSmartTargets = importedPriorityGroups.flatten().distinct().ifEmpty { current.resolvedSmartTargets() },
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
            quicBlockMode = sys?.optString("quicBlockMode", "")?.takeIf { it.isNotBlank() }?.let { DesktopQuicBlockMode.fromKey(it) } ?: current.quicBlockMode,
            quicBlockDomains = sys?.optJSONArray("quicBlockDomains")?.let { arr ->
                (0 until arr.length()).mapNotNull { arr.optString(it).trim().lowercase(Locale.US).takeIf(String::isNotBlank) }.distinct()
            } ?: current.quicBlockDomains,
            quicExcludeDomains = sys?.optJSONArray("quicExcludeDomains")?.let { arr ->
                (0 until arr.length()).mapNotNull { arr.optString(it).trim().lowercase(Locale.US).takeIf(String::isNotBlank) }.distinct()
            } ?: current.quicExcludeDomains,
            geoAutoUpdateDays = sys?.optInt("geoAutoUpdateDays", current.geoAutoUpdateDays)?.coerceIn(0, 90) ?: current.geoAutoUpdateDays,
            subsAutoUpdateHours = sys?.optInt("subsAutoUpdateHours", current.subsAutoUpdateHours)?.coerceIn(0, 720) ?: current.subsAutoUpdateHours,
            tgWsEnabled = tg?.optBoolean("enabled", current.tgWsEnabled) ?: current.tgWsEnabled,
            tgWsPort = tg?.optInt("port", current.tgWsPort)?.coerceIn(1024, 65535) ?: current.tgWsPort,
            tgWsDcIps = tg?.optString("dcIps", current.tgWsDcIps)?.ifBlank { current.tgWsDcIps } ?: current.tgWsDcIps,
            tgWsVerbose = tg?.optBoolean("verbose", current.tgWsVerbose) ?: current.tgWsVerbose,
            dpiActiveEngine = importedDpiEngine,
            zapretEnabled = zap?.optBoolean("enabled", current.zapretEnabled) ?: current.zapretEnabled,
            zapretDirPath = zap?.optString("dirPath", current.zapretDirPath) ?: current.zapretDirPath,
            zapretStrategy = zap?.optString("strategy", current.zapretStrategy)?.ifBlank { current.zapretStrategy } ?: current.zapretStrategy,
            pwdttEnabled = impPwdttEnabled,
            pwdttPort = impPwdttPort,
            pwdttLink = impPwdttLink,
            pwdttWorkers = impPwdttWorkers,
            pwdttObfsMode = impPwdttObfsMode,
            pwdttTurnTcp = impPwdttTurnTcp,
            pwdttVkTeams = impPwdttVkTeams,
            pwdttTurnSni = impPwdttTurnSni,
            pwdttDeviceId = impPwdttDeviceId,
            pwdttLastWorkingLink = impPwdttLastLink,
            pwdttLastWorkingDeviceId = impPwdttLastDev,
            pwdttKnownPairs = impKnownPairs
        )
        val namedMerge = DesktopStoreManager.mergeSharedNamedVersions(
            incomingArr = extras?.optJSONArray("namedConfigVersions"),
            incomingDeletedObj = extras?.optJSONObject("deletedNamedConfigVersions")
        )
        val localActiveNamed = DesktopStoreManager.resolveActiveManualNamedSnapshot()
        val srcNamedKey = extras?.optString("sourceActiveNamedVersionKey", "")?.trim().orEmpty()
        val srcNamedTitle = extras?.optString("sourceActiveNamedVersionTitle", "")?.trim().orEmpty()

        val sharedTop = root.optString("sharedConfigYaml", "").trim()
        val rawImportedYaml = if (sharedTop.isNotEmpty()) {
            sharedTop
        } else {
            chosenProfile?.let { prof ->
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
        }
        // Если на устройстве выбрана конкретная именованная версия:
        // 1) если в общих версиях обновилась именно ОНА — сразу подтягиваем её обновлённый YAML;
        // 2) если другой девайс правил/активировал ДРУГУЮ именованную версию — текущий конфиг этого устройства НЕ трогаем (тихое обновление списка версий);
        // 3) если оба устройства работают с ОДНОЙ и той же именованной версией — подтягиваем живые правки sharedConfigYaml.
        val importedYaml: String? = when {
            namedMerge.updatedActiveYaml != null -> namedMerge.updatedActiveYaml
            localActiveNamed != null && (srcNamedKey.isNotEmpty() || srcNamedTitle.isNotEmpty()) -> {
                val sameNamed = (srcNamedKey.isNotEmpty() && localActiveNamed.id == srcNamedKey) ||
                    (srcNamedTitle.isNotEmpty() && localActiveNamed.label.trim().equals(srcNamedTitle, ignoreCase = true))
                if (sameNamed) rawImportedYaml else null
            }
            else -> rawImportedYaml
        }
        return next to importedYaml
    }
}

object DesktopConfigAnonymizer {
    private val BUILTIN_TARGETS = setOf("DIRECT", "REJECT", "REJECT-DROP", "PASS", "COMPATIBLE")
    private val LOCAL_ENGINE_NAMES = setOf("ByeDPI", "TG-WS", "WDTT")
    private val PUBLIC_DNS_IPS = setOf(
        "1.1.1.1", "1.0.0.1", "8.8.8.8", "8.8.4.4", "9.9.9.9",
        "149.112.112.112", "77.88.8.8", "77.88.8.1", "223.5.5.5", "114.114.114.114"
    )
    private val PUBLIC_HEALTH_HOSTS = listOf(
        "gstatic.com", "cp.cloudflare.com", "connectivitycheck", "captive.apple.com", "msftconnecttest.com"
    )
    private val MASK_SCALAR_KEYS = setOf(
        "private-key", "public-key", "pre-shared-key", "preshared-key",
        "uuid", "password", "username", "user", "secret", "token",
        "auth", "auth-str", "obfs-password", "short-id", "sid",
        "service-name", "grpc-service-name", "fingerprint-sha256",
        "ca-str", "ca", "certificate", "private-key-path", "client-id",
        "sni", "servername", "peer", "host", "path", "ws-path",
        "obfs-param", "obfs-host", "authorization", "cookie", "x-api-key",
        "endpoint", "ssh-private-key", "private-key-passphrase", "host-key"
    )
    private val AWG_NUM_KEYS = setOf("jc", "jmin", "jmax", "s1", "s2", "s3", "s4", "h1", "h2", "h3", "h4")
    private val AWG_CPS_KEYS = setOf("i1", "i2", "i3", "i4", "i5")
    private val RULE_MODIFIERS = setOf("no-resolve", "src", "src-ip-cidr")

    fun maskDeterministic(raw: String): String {
        if (raw.isEmpty()) return raw
        val sb = StringBuilder(raw.length)
        for (ch in raw) {
            sb.append(
                when {
                    ch in 'A'..'Z' -> 'A'
                    ch in 'a'..'z' -> 'a'
                    ch in '0'..'9' -> '0'
                    ch.isLetter() && ch.isUpperCase() -> 'A'
                    ch.isLetter() -> 'a'
                    else -> ch
                }
            )
        }
        return sb.toString()
    }

    private fun splitQuotes(rawToken: String): Triple<String, String, String> {
        val t = rawToken.trim()
        if (t.length >= 2 && ((t.startsWith("\"") && t.endsWith("\"")) || (t.startsWith("'") && t.endsWith("'")))) {
            val q = t.substring(0, 1)
            return Triple(q, t.substring(1, t.length - 1), q)
        }
        return Triple("", t, "")
    }

    private fun maskTokenPreservingQuotes(rawToken: String): String {
        val (lq, inner, rq) = splitQuotes(rawToken)
        if (inner.isEmpty()) return lq + rq
        return lq + maskDeterministic(inner) + rq
    }

    private fun maskCidrToken(rawToken: String): String {
        val (lq, inner, rq) = splitQuotes(rawToken)
        if (inner.isEmpty()) return lq + rq
        val slash = inner.indexOf('/')
        val masked = if (slash > 0) {
            maskDeterministic(inner.substring(0, slash)) + inner.substring(slash)
        } else {
            maskDeterministic(inner)
        }
        return lq + masked + rq
    }

    private fun maskUrlToken(rawToken: String): String {
        val (lq, inner, rq) = splitQuotes(rawToken)
        if (inner.isEmpty()) return lq + rq
        val schemeIdx = inner.indexOf("://")
        val masked = if (schemeIdx > 0) {
            inner.substring(0, schemeIdx + 3) + maskDeterministic(inner.substring(schemeIdx + 3))
        } else {
            maskDeterministic(inner)
        }
        return lq + masked + rq
    }

    private fun maskAwgCpsToken(rawToken: String): String {
        val (lq, inner, rq) = splitQuotes(rawToken)
        if (inner.isEmpty()) return lq + rq
        val out = StringBuilder(inner.length)
        var i = 0
        while (i < inner.length) {
            if (inner[i] == '<') {
                val end = inner.indexOf('>', i + 1)
                if (end > i) {
                    val inside = inner.substring(i + 1, end)
                    val spaceIdx = inside.indexOf(' ')
                    if (spaceIdx < 0) {
                        out.append('<').append(inside).append('>')
                    } else {
                        val tag = inside.substring(0, spaceIdx)
                        val body = inside.substring(spaceIdx)
                        out.append('<').append(tag)
                        var j = 0
                        while (j < body.length) {
                            if (j + 1 < body.length && body[j] == '0' && (body[j + 1] == 'x' || body[j + 1] == 'X')) {
                                out.append("0x")
                                j += 2
                            } else {
                                val c = body[j]
                                out.append(
                                    when {
                                        c in '0'..'9' -> '0'
                                        c in 'A'..'Z' -> 'A'
                                        c in 'a'..'z' -> 'a'
                                        else -> c
                                    }
                                )
                                j++
                            }
                        }
                        out.append('>')
                    }
                    i = end + 1
                    continue
                }
            }
            val c = inner[i]
            out.append(
                when {
                    c in '0'..'9' -> '0'
                    c in 'A'..'Z' -> 'A'
                    c in 'a'..'z' -> 'a'
                    else -> c
                }
            )
            i++
        }
        return lq + out.toString() + rq
    }

    private fun isLocalLoopback(rawVal: String): Boolean {
        val (_, inner, _) = splitQuotes(rawVal)
        val low = inner.trim().lowercase(Locale.US)
        return low == "127.0.0.1" || low == "localhost" || low == "::1" || low == "0.0.0.0"
    }

    private fun isPersonalPath(rawVal: String): Boolean {
        val (_, inner, _) = splitQuotes(rawVal)
        val t = inner.trim()
        if (t.isEmpty() || t.startsWith("./") || t.startsWith("../")) return false
        return t.contains(":\\") || t.contains(":/") || t.startsWith("/home/") ||
            t.startsWith("/Users/") || t.startsWith("/root/") || t.contains("Users", ignoreCase = true)
    }

    fun stripCommentsAndCompress(yaml: String): String {
        val out = mutableListOf<String>()
        var prevBlank = true
        for (rawLine in yaml.replace("\r\n", "\n").replace("\r", "\n").lines()) {
            val trimmed = rawLine.trim()
            if (trimmed.startsWith("#")) continue
            val stripped = stripInlineComment(rawLine).trimEnd()
            if (stripped.isBlank()) {
                if (!prevBlank) {
                    out.add("")
                    prevBlank = true
                }
            } else {
                out.add(stripped)
                prevBlank = false
            }
        }
        while (out.isNotEmpty() && out.last().isBlank()) out.removeAt(out.lastIndex)
        return out.joinToString("\n")
    }

    private fun stripInlineComment(line: String): String {
        var inSingle = false
        var inDouble = false
        var i = 0
        while (i < line.length) {
            val c = line[i]
            if (c == '\\' && inDouble && i + 1 < line.length) {
                i += 2
                continue
            }
            if (c == '\'' && !inDouble) {
                inSingle = !inSingle
            } else if (c == '\"' && !inSingle) {
                inDouble = !inDouble
            } else if (c == '#' && !inSingle && !inDouble) {
                if (i == 0 || line[i - 1].isWhitespace()) {
                    return line.substring(0, i)
                }
            }
            i++
        }
        return line
    }

    private fun splitTopLevelCommas(raw: String): List<String> {
        val out = mutableListOf<String>()
        val cur = StringBuilder()
        var inSingle = false
        var inDouble = false
        var depth = 0
        var i = 0
        while (i < raw.length) {
            val c = raw[i]
            if (c == '\\' && inDouble && i + 1 < raw.length) {
                cur.append(c).append(raw[i + 1])
                i += 2
                continue
            }
            if (c == '\'' && !inDouble) inSingle = !inSingle
            else if (c == '\"' && !inSingle) inDouble = !inDouble
            else if (!inSingle && !inDouble) {
                if (c == '{' || c == '[' || c == '(') depth++
                else if (c == '}' || c == ']' || c == ')') depth = (depth - 1).coerceAtLeast(0)
                else if (c == ',' && depth == 0) {
                    out.add(cur.toString())
                    cur.clear()
                    i++
                    continue
                }
            }
            cur.append(c)
            i++
        }
        if (cur.isNotEmpty()) out.add(cur.toString())
        return out
    }

    private fun extractYamlKeyValue(line: String): Pair<String, String>? {
        val t = line.trim().removePrefix("-").trim()
        val colon = t.indexOf(':')
        if (colon <= 0) return null
        val key = t.substring(0, colon).trim().removeSurrounding("\"").removeSurrounding("'")
        val value = t.substring(colon + 1).trim()
        return key to value
    }

    private fun parseFlowMapNameAndServer(flowContent: String): Pair<String?, String?> {
        var name: String? = null
        var server: String? = null
        for (part in splitTopLevelCommas(flowContent)) {
            val colon = part.indexOf(':')
            if (colon <= 0) continue
            val k = part.substring(0, colon).trim().lowercase(Locale.US).removeSurrounding("\"").removeSurrounding("'")
            val (_, v, _) = splitQuotes(part.substring(colon + 1).trim())
            if (k == "name" && v.isNotEmpty()) name = v
            if (k == "server" && v.isNotEmpty()) server = v
        }
        return name to server
    }

    private fun isTopLevelSectionLine(line: String, trimmed: String): Boolean {
        return line.isNotEmpty() && !line[0].isWhitespace() && !trimmed.startsWith("-") && trimmed.contains(":")
    }

    private fun splitRuleParts(inner: String): MutableList<String> {
        val out = mutableListOf<String>()
        val cur = StringBuilder()
        var parenDepth = 0
        var inSingle = false
        var inDouble = false
        var i = 0
        while (i < inner.length) {
            val c = inner[i]
            if (c == '\\' && inDouble && i + 1 < inner.length) {
                cur.append(c).append(inner[i + 1])
                i += 2
                continue
            }
            if (c == '\'' && !inDouble) inSingle = !inSingle
            else if (c == '\"' && !inSingle) inDouble = !inDouble
            else if (!inSingle && !inDouble) {
                if (c == '(') parenDepth++
                else if (c == ')') parenDepth = (parenDepth - 1).coerceAtLeast(0)
                else if (c == ',' && parenDepth == 0) {
                    out.add(cur.toString())
                    cur.clear()
                    i++
                    continue
                }
            }
            cur.append(c)
            i++
        }
        out.add(cur.toString())
        return out
    }

    private fun collectYamlNames(
        cleanYaml: String,
        proxyMap: MutableMap<String, String>,
        groupMap: MutableMap<String, String>
    ) {
        val lines = cleanYaml.lines()
        var section = ""
        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            val t = line.trim()
            if (isTopLevelSectionLine(line, t)) {
                section = t.substringBefore(":").trim().lowercase(Locale.US)
                i++
                continue
            }
            if (section == "proxies" && t.startsWith("-")) {
                val afterDash = t.removePrefix("-").trim()
                if (afterDash.startsWith("{") && afterDash.endsWith("}")) {
                    val (nm, srv) = parseFlowMapNameAndServer(afterDash.substring(1, afterDash.length - 1))
                    if (!nm.isNullOrBlank()) registerProxyName(nm, srv, proxyMap)
                    i++
                    continue
                }
                val itemIndent = line.indexOf('-')
                var nm: String? = null
                var srv: String? = null
                extractYamlKeyValue(line)?.let { (k, v) ->
                    val kl = k.lowercase(Locale.US)
                    if (kl == "name") nm = splitQuotes(v).second
                    if (kl == "server") srv = splitQuotes(v).second
                }
                var j = i + 1
                while (j < lines.size) {
                    val nl = lines[j]
                    val nt = nl.trim()
                    if (nt.isEmpty()) { j++; continue }
                    if (isTopLevelSectionLine(nl, nt)) break
                    val nIndent = nl.indexOfFirst { !it.isWhitespace() }
                    if (nt.startsWith("-") && nIndent <= itemIndent) break
                    extractYamlKeyValue(nl)?.let { (k, v) ->
                        val kl = k.lowercase(Locale.US)
                        if (kl == "name" && nm == null) nm = splitQuotes(v).second
                        if (kl == "server" && srv == null) srv = splitQuotes(v).second
                    }
                    j++
                }
                if (!nm.isNullOrBlank()) registerProxyName(nm!!, srv, proxyMap)
                i = j
                continue
            }
            if (section == "proxy-groups" && t.startsWith("-")) {
                val afterDash = t.removePrefix("-").trim()
                if (afterDash.startsWith("{") && afterDash.endsWith("}")) {
                    val (nm, _) = parseFlowMapNameAndServer(afterDash.substring(1, afterDash.length - 1))
                    if (!nm.isNullOrBlank()) registerGroupName(nm, groupMap)
                    i++
                    continue
                }
                val itemIndent = line.indexOf('-')
                var nm: String? = null
                extractYamlKeyValue(line)?.let { (k, v) ->
                    if (k.equals("name", ignoreCase = true)) nm = splitQuotes(v).second
                }
                var j = i + 1
                while (j < lines.size) {
                    val nl = lines[j]
                    val nt = nl.trim()
                    if (nt.isEmpty()) { j++; continue }
                    if (isTopLevelSectionLine(nl, nt)) break
                    val nIndent = nl.indexOfFirst { !it.isWhitespace() }
                    if (nt.startsWith("-") && nIndent <= itemIndent) break
                    extractYamlKeyValue(nl)?.let { (k, v) ->
                        if (k.equals("name", ignoreCase = true) && nm == null) nm = splitQuotes(v).second
                    }
                    j++
                }
                if (!nm.isNullOrBlank()) registerGroupName(nm!!, groupMap)
                i = j
                continue
            }
            i++
        }
    }

    private fun registerProxyName(rawName: String, server: String?, proxyMap: MutableMap<String, String>) {
        val clean = rawName.trim()
        if (clean.isEmpty()) return
        val key = clean.lowercase(Locale.US)
        if (proxyMap.containsKey(key)) return
        if (clean.uppercase(Locale.US) in BUILTIN_TARGETS) return
        if (LOCAL_ENGINE_NAMES.any { it.equals(clean, ignoreCase = true) } &&
            (server == null || isLocalLoopback(server))
        ) {
            proxyMap[key] = LOCAL_ENGINE_NAMES.first { it.equals(clean, ignoreCase = true) }
            return
        }
        val nextNum = proxyMap.values.count { it.startsWith("Proxy") && it.removePrefix("Proxy").all(Char::isDigit) } + 1
        proxyMap[key] = "Proxy$nextNum"
    }

    private fun registerGroupName(rawName: String, groupMap: MutableMap<String, String>) {
        val clean = rawName.trim()
        if (clean.isEmpty()) return
        val key = clean.lowercase(Locale.US)
        if (groupMap.containsKey(key)) return
        if (clean.uppercase(Locale.US) in BUILTIN_TARGETS) return
        val nextNum = groupMap.values.count { it.startsWith("ProxyGroup") && it.removePrefix("ProxyGroup").all(Char::isDigit) } + 1
        groupMap[key] = "ProxyGroup$nextNum"
    }

    private fun resolveTarget(rawTarget: String, allTargets: Map<String, String>): String {
        val (lq, inner, rq) = splitQuotes(rawTarget)
        val trimmed = inner.trim()
        if (trimmed.isEmpty()) return rawTarget
        if (trimmed.uppercase(Locale.US) in BUILTIN_TARGETS) return lq + trimmed + rq
        val mapped = allTargets[trimmed.lowercase(Locale.US)]
        return if (mapped != null) lq + mapped + rq else lq + trimmed + rq
    }

    private fun anonymizeFlowProxyMap(
        flowContent: String,
        proxyMap: Map<String, String>,
        allTargets: Map<String, String>,
        isLocalOverride: Boolean? = null,
        inAwg: Boolean = false,
        inHeaders: Boolean = false
    ): String {
        val (_, srv) = parseFlowMapNameAndServer(flowContent)
        val isLocal = isLocalOverride ?: (srv != null && isLocalLoopback(srv))
        val parts = splitTopLevelCommas(flowContent).map { part ->
            val colon = part.indexOf(':')
            if (colon <= 0) return@map part
            val keyRaw = part.substring(0, colon)
            val keyClean = keyRaw.trim().lowercase(Locale.US).removeSurrounding("\"").removeSurrounding("'")
            val valRaw = part.substring(colon + 1).trim()
            val newVal = if (valRaw.startsWith("{") && valRaw.endsWith("}")) {
                anonymizeFlowProxyMap(
                    flowContent = valRaw.substring(1, valRaw.length - 1),
                    proxyMap = proxyMap,
                    allTargets = allTargets,
                    isLocalOverride = isLocal,
                    inAwg = inAwg || keyClean == "amnezia-wg-option",
                    inHeaders = inHeaders || keyClean == "headers" || keyClean == "ws-headers"
                )
            } else if (inHeaders) {
                maskTokenPreservingQuotes(valRaw)
            } else {
                anonymizeProxyScalar(keyClean, valRaw, isLocal, inAwg = inAwg, proxyMap = proxyMap, allTargets = allTargets)
            }
            "$keyRaw: $newVal"
        }
        return "{ " + parts.joinToString(", ") + " }"
    }

    private fun anonymizeFlowGroupMap(
        flowContent: String,
        groupMap: Map<String, String>,
        allTargets: Map<String, String>
    ): String {
        val parts = splitTopLevelCommas(flowContent).map { part ->
            val colon = part.indexOf(':')
            if (colon <= 0) return@map part
            val keyRaw = part.substring(0, colon)
            val keyClean = keyRaw.trim().lowercase(Locale.US).removeSurrounding("\"").removeSurrounding("'")
            val valRaw = part.substring(colon + 1).trim()
            val newVal = when {
                keyClean == "name" && valRaw.isNotEmpty() -> {
                    val (lq, inner, rq) = splitQuotes(valRaw)
                    val mapped = groupMap[inner.trim().lowercase(Locale.US)]
                    if (mapped != null) lq + mapped + rq else maskTokenPreservingQuotes(valRaw)
                }
                keyClean == "proxies" && valRaw.startsWith("[") && valRaw.endsWith("]") -> {
                    val items = splitTopLevelCommas(valRaw.substring(1, valRaw.length - 1)).map { resolveTarget(it, allTargets) }
                    "[ " + items.joinToString(", ") + " ]"
                }
                keyClean == "url" && valRaw.isNotEmpty() -> {
                    val (_, inner, _) = splitQuotes(valRaw)
                    val isPublicHealth = PUBLIC_HEALTH_HOSTS.any { inner.contains(it, ignoreCase = true) }
                    if (isPublicHealth) valRaw else maskUrlToken(valRaw)
                }
                else -> valRaw
            }
            "$keyRaw: $newVal"
        }
        return "{ " + parts.joinToString(", ") + " }"
    }

    private fun anonymizeProxyScalar(
        keyLower: String,
        valRaw: String,
        isLocal: Boolean,
        inAwg: Boolean,
        proxyMap: Map<String, String>,
        allTargets: Map<String, String>
    ): String {
        if (valRaw.isEmpty()) return valRaw
        if (keyLower == "name") {
            val (lq, inner, rq) = splitQuotes(valRaw)
            val mapped = proxyMap[inner.trim().lowercase(Locale.US)]
            return if (mapped != null) lq + mapped + rq else maskTokenPreservingQuotes(valRaw)
        }
        if (keyLower == "dialer-proxy") {
            return resolveTarget(valRaw, allTargets)
        }
        if (inAwg) {
            if (keyLower == "version") return valRaw
            if (keyLower in AWG_CPS_KEYS) return maskAwgCpsToken(valRaw)
            if (keyLower in AWG_NUM_KEYS) return maskTokenPreservingQuotes(valRaw)
        }
        if (keyLower == "server") {
            return if (isLocalLoopback(valRaw)) valRaw else maskTokenPreservingQuotes(valRaw)
        }
        if (keyLower == "port" || keyLower == "ports" || keyLower == "mport") {
            return if (isLocal) valRaw else maskTokenPreservingQuotes(valRaw)
        }
        if (keyLower == "ip" || keyLower == "ipv6") {
            return maskCidrToken(valRaw)
        }
        if (keyLower == "reserved") {
            return maskTokenPreservingQuotes(valRaw)
        }
        if (keyLower == "dns" || keyLower == "nameserver") {
            if (valRaw.startsWith("[") && valRaw.endsWith("]")) {
                val inner = valRaw.substring(1, valRaw.length - 1)
                val items = splitTopLevelCommas(inner).map { item ->
                    val (_, clean, _) = splitQuotes(item)
                    if (clean.trim() in PUBLIC_DNS_IPS) item.trim() else maskTokenPreservingQuotes(item)
                }
                return "[ " + items.joinToString(", ") + " ]"
            }
            val (_, clean, _) = splitQuotes(valRaw)
            return if (clean.trim() in PUBLIC_DNS_IPS) valRaw else maskTokenPreservingQuotes(valRaw)
        }
        if (keyLower in MASK_SCALAR_KEYS) {
            return maskTokenPreservingQuotes(valRaw)
        }
        return valRaw
    }

    private fun replaceYamlLineValue(line: String, newValue: String): String {
        val colon = line.indexOf(':')
        if (colon < 0) return line
        return line.substring(0, colon + 1) + " " + newValue
    }

    fun anonymizeProxyBlock(
        blockYaml: String,
        proxyMap: Map<String, String>,
        allTargets: Map<String, String>
    ): String {
        val cleaned = stripCommentsAndCompress(blockYaml)
        if (cleaned.isBlank()) return ""
        val lines = cleaned.lines()
        val isLocal = lines.any { ln ->
            val kv = extractYamlKeyValue(ln)
            kv != null && kv.first.equals("server", ignoreCase = true) && isLocalLoopback(kv.second)
        }
        val out = mutableListOf<String>()
        var subBlock = ""
        var subBlockIndent = -1
        for (line in lines) {
            val t = line.trim()
            if (t.isEmpty()) { out.add(""); continue }
            val indent = line.indexOfFirst { !it.isWhitespace() }
            if (subBlock.isNotEmpty() && indent <= subBlockIndent && !t.startsWith("-")) {
                subBlock = ""
                subBlockIndent = -1
            }
            if (t.startsWith("-") && t.removePrefix("-").trim().startsWith("{") && t.endsWith("}")) {
                val prefix = line.substring(0, line.indexOf('{'))
                val flow = t.removePrefix("-").trim()
                out.add(prefix + anonymizeFlowProxyMap(flow.substring(1, flow.length - 1), proxyMap, allTargets))
                continue
            }
            if ((subBlock == "nameserver" || subBlock == "dns") && t.startsWith("-")) {
                val dashIdx = line.indexOf('-')
                val itemVal = line.substring(dashIdx + 1).trim()
                val (_, clean, _) = splitQuotes(itemVal)
                val newItem = if (clean.trim() in PUBLIC_DNS_IPS) itemVal else maskTokenPreservingQuotes(itemVal)
                out.add(line.substring(0, dashIdx + 1) + " " + newItem)
                continue
            }
            val kv = extractYamlKeyValue(line)
            if (kv != null) {
                val keyLower = kv.first.lowercase(Locale.US)
                val valRaw = kv.second
                if (valRaw.isEmpty()) {
                    if (keyLower == "amnezia-wg-option" || keyLower == "nameserver" || keyLower == "dns" ||
                        keyLower == "reality-opts" || keyLower == "headers" || keyLower == "ws-headers"
                    ) {
                        subBlock = keyLower
                        subBlockIndent = indent
                    }
                    out.add(line)
                    continue
                }
                val inAwg = subBlock == "amnezia-wg-option"
                val newVal = if (valRaw.startsWith("{") && valRaw.endsWith("}")) {
                    anonymizeFlowProxyMap(
                        flowContent = valRaw.substring(1, valRaw.length - 1),
                        proxyMap = proxyMap,
                        allTargets = allTargets,
                        isLocalOverride = isLocal,
                        inAwg = inAwg || keyLower == "amnezia-wg-option",
                        inHeaders = subBlock == "headers" || subBlock == "ws-headers" || keyLower == "headers" || keyLower == "ws-headers"
                    )
                } else if (subBlock == "headers" || subBlock == "ws-headers") {
                    maskTokenPreservingQuotes(valRaw)
                } else {
                    anonymizeProxyScalar(keyLower, valRaw, isLocal, inAwg, proxyMap, allTargets)
                }
                out.add(if (newVal == valRaw) line else replaceYamlLineValue(line, newVal))
            } else {
                out.add(line)
            }
        }
        return out.joinToString("\n").trimEnd()
    }

    fun anonymizeYaml(
        rawYaml: String,
        proxyMap: Map<String, String>,
        groupMap: Map<String, String>
    ): String {
        val cleaned = stripCommentsAndCompress(rawYaml)
        if (cleaned.isBlank()) return ""
        val allTargets = LinkedHashMap<String, String>().apply {
            putAll(proxyMap)
            putAll(groupMap)
        }
        val groupPropKeys = setOf(
            "name", "type", "proxies", "url", "interval", "tolerance", "lazy",
            "timeout", "filter", "exclude-filter", "exclude-type", "use",
            "strategy", "interface-name", "routing-mark", "icon", "hidden",
            "include-all", "include-all-proxies", "include-all-providers",
            "disable-udp", "expected-status", "max-failed-times"
        )
        val lines = cleaned.lines()
        val out = mutableListOf<String>()
        var section = ""
        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            val t = line.trim()
            if (t.isEmpty()) {
                out.add("")
                i++
                continue
            }
            if (isTopLevelSectionLine(line, t)) {
                section = t.substringBefore(":").trim().lowercase(Locale.US)
                val valRaw = t.substringAfter(":").trim()
                if (section == "secret" && valRaw.isNotEmpty()) {
                    out.add(replaceYamlLineValue(line, maskTokenPreservingQuotes(valRaw)))
                } else if (section == "external-ui" && isPersonalPath(valRaw)) {
                    out.add(replaceYamlLineValue(line, maskTokenPreservingQuotes(valRaw)))
                } else {
                    out.add(line)
                }
                i++
                continue
            }
            when (section) {
                "authentication" -> {
                    if (t.startsWith("-")) {
                        val dashIdx = line.indexOf('-')
                        val itemVal = line.substring(dashIdx + 1).trim()
                        out.add(line.substring(0, dashIdx + 1) + " " + maskTokenPreservingQuotes(itemVal))
                    } else {
                        out.add(line)
                    }
                    i++
                }
                "proxies" -> {
                    if (t.startsWith("-")) {
                        val afterDash = t.removePrefix("-").trim()
                        if (afterDash.startsWith("{") && afterDash.endsWith("}")) {
                            val prefix = line.substring(0, line.indexOf('{'))
                            out.add(prefix + anonymizeFlowProxyMap(afterDash.substring(1, afterDash.length - 1), proxyMap, allTargets))
                            i++
                            continue
                        }
                        val itemIndent = line.indexOf('-')
                        val block = mutableListOf(line)
                        var j = i + 1
                        while (j < lines.size) {
                            val nl = lines[j]
                            val nt = nl.trim()
                            if (nt.isEmpty()) {
                                block.add(nl)
                                j++
                                continue
                            }
                            if (isTopLevelSectionLine(nl, nt)) break
                            val nIndent = nl.indexOfFirst { !it.isWhitespace() }
                            if (nt.startsWith("-") && nIndent <= itemIndent) break
                            block.add(nl)
                            j++
                        }
                        var trailingBlanks = 0
                        while (block.size > 1 && block.last().isBlank()) {
                            block.removeAt(block.lastIndex)
                            trailingBlanks++
                        }
                        out.add(anonymizeProxyBlock(block.joinToString("\n"), proxyMap, allTargets))
                        if (trailingBlanks > 0) out.add("")
                        i = j
                    } else {
                        out.add(line)
                        i++
                    }
                }
                "proxy-groups" -> {
                    if (t.startsWith("-") && t.removePrefix("-").trim().startsWith("{") && t.endsWith("}")) {
                        val prefix = line.substring(0, line.indexOf('{'))
                        val flow = t.removePrefix("-").trim()
                        out.add(prefix + anonymizeFlowGroupMap(flow.substring(1, flow.length - 1), groupMap, allTargets))
                        i++
                        continue
                    }
                    val kv = extractYamlKeyValue(line)
                    val isGroupProp = kv != null && (!t.startsWith("-") || kv.first.lowercase(Locale.US) in groupPropKeys)
                    if (isGroupProp && kv != null) {
                        val keyLower = kv.first.lowercase(Locale.US)
                        val valRaw = kv.second
                        if (keyLower == "name" && valRaw.isNotEmpty()) {
                            val (lq, inner, rq) = splitQuotes(valRaw)
                            val mapped = groupMap[inner.trim().lowercase(Locale.US)]
                            out.add(replaceYamlLineValue(line, if (mapped != null) lq + mapped + rq else maskTokenPreservingQuotes(valRaw)))
                        } else if (keyLower == "proxies" && valRaw.startsWith("[") && valRaw.endsWith("]")) {
                            val items = splitTopLevelCommas(valRaw.substring(1, valRaw.length - 1)).map { item ->
                                resolveTarget(item, allTargets)
                            }
                            out.add(replaceYamlLineValue(line, "[ " + items.joinToString(", ") + " ]"))
                        } else if (keyLower == "url" && valRaw.isNotEmpty()) {
                            val (_, inner, _) = splitQuotes(valRaw)
                            val isPublicHealth = PUBLIC_HEALTH_HOSTS.any { inner.contains(it, ignoreCase = true) }
                            out.add(if (isPublicHealth) line else replaceYamlLineValue(line, maskUrlToken(valRaw)))
                        } else {
                            out.add(line)
                        }
                    } else if (t.startsWith("-")) {
                        val dashIdx = line.indexOf('-')
                        val member = line.substring(dashIdx + 1).trim()
                        out.add(line.substring(0, dashIdx + 1) + " " + resolveTarget(member, allTargets))
                    } else {
                        out.add(line)
                    }
                    i++
                }
                "proxy-providers", "rule-providers" -> {
                    val kv = extractYamlKeyValue(line)
                    if (kv != null && kv.second.isNotEmpty()) {
                        val kl = kv.first.lowercase(Locale.US)
                        when {
                            kl == "url" -> out.add(replaceYamlLineValue(line, maskUrlToken(kv.second)))
                            kl == "path" && isPersonalPath(kv.second) -> out.add(replaceYamlLineValue(line, maskTokenPreservingQuotes(kv.second)))
                            kl in MASK_SCALAR_KEYS -> out.add(replaceYamlLineValue(line, maskTokenPreservingQuotes(kv.second)))
                            else -> out.add(line)
                        }
                    } else {
                        out.add(line)
                    }
                    i++
                }
                "rules" -> {
                    if (t.startsWith("-")) {
                        val dashIdx = line.indexOf('-')
                        val rawRule = line.substring(dashIdx + 1).trim()
                        val (lq, inner, rq) = splitQuotes(rawRule)
                        val parts = splitRuleParts(inner)
                        if (parts.size >= 2) {
                            val firstUpper = parts[0].trim().uppercase(Locale.US)
                            val startIdx = if (firstUpper == "MATCH") 1 else 2
                            var endExclusive = parts.size
                            while (endExclusive > startIdx && parts[endExclusive - 1].trim().lowercase(Locale.US) in RULE_MODIFIERS) {
                                endExclusive--
                            }
                            for (idx in startIdx until endExclusive) {
                                parts[idx] = resolveTarget(parts[idx], allTargets)
                            }
                        }
                        out.add(line.substring(0, dashIdx + 1) + " " + lq + parts.joinToString(",") + rq)
                    } else {
                        out.add(line)
                    }
                    i++
                }
                else -> {
                    out.add(line)
                    i++
                }
            }
        }
        return stripCommentsAndCompress(out.joinToString("\n"))
    }

    fun anonymizeSharedJson(rawJson: String): String {
        val root = JSONObject(rawJson)
        val proxyMap = LinkedHashMap<String, String>()
        val groupMap = LinkedHashMap<String, String>()
        val deviceMap = LinkedHashMap<String, String>()
        val profileIdMap = LinkedHashMap<String, String>()
        val profileNameMap = LinkedHashMap<String, String>()
        val wifiMap = LinkedHashMap<String, String>()

        fun mapDevice(raw: String): String {
            val clean = raw.trim()
            if (clean.isEmpty()) return ""
            return deviceMap.getOrPut(clean.lowercase(Locale.US)) { "Device${deviceMap.size + 1}" }
        }

        fun mapProfileId(raw: String): String {
            val clean = raw.trim()
            if (clean.isEmpty()) return ""
            return profileIdMap.getOrPut(clean.lowercase(Locale.US)) { "profile-${profileIdMap.size + 1}" }
        }

        fun mapProfileName(raw: String): String {
            val clean = raw.trim()
            if (clean.isEmpty()) return ""
            return profileNameMap.getOrPut(clean.lowercase(Locale.US)) { "Profile${profileNameMap.size + 1}" }
        }

        fun mapWifi(raw: String): String {
            val clean = raw.trim()
            if (clean.isEmpty()) return ""
            return wifiMap.getOrPut(clean.lowercase(Locale.US)) { "WiFi${wifiMap.size + 1}" }
        }

        // Pass 1: собираем имена всех прокси, групп, профилей и устройств
        root.optString("sourceDevice", "").takeIf { it.isNotBlank() }?.let { mapDevice(it) }
        root.optString("lastModifiedByDevice", "").takeIf { it.isNotBlank() }?.let { mapDevice(it) }
        root.optString("lastModifiedByProfile", "").takeIf { it.isNotBlank() }?.let { mapProfileName(it) }

        val profilesArr = root.optJSONArray("profiles")
        if (profilesArr != null) {
            for (i in 0 until profilesArr.length()) {
                val p = profilesArr.optJSONObject(i) ?: continue
                p.optString("id", "").takeIf { it.isNotBlank() }?.let { mapProfileId(it) }
                p.optString("name", "").takeIf { it.isNotBlank() }?.let { mapProfileName(it) }
                p.optJSONArray("deviceNames")?.let { dArr ->
                    for (d in 0 until dArr.length()) mapDevice(dArr.optString(d, ""))
                }
                p.optJSONArray("wifiSsids")?.let { wArr ->
                    for (w in 0 until wArr.length()) mapWifi(wArr.optString(w, ""))
                }
                val fullYaml = p.optString("configYaml", "").ifBlank {
                    DesktopYamlHelper.mergeYaml3Parts(
                        p.optString("baseYaml", ""),
                        p.optString("proxiesYaml", ""),
                        p.optString("rulesYaml", "")
                    )
                }
                if (fullYaml.isNotBlank()) {
                    collectYamlNames(stripCommentsAndCompress(fullYaml), proxyMap, groupMap)
                }
            }
        }
        root.optJSONArray("proxyPatches")?.let { patches ->
            for (i in 0 until patches.length()) {
                val o = patches.optJSONObject(i) ?: continue
                val pName = o.optString("proxyName", "").trim()
                if (pName.isNotEmpty()) registerProxyName(pName, null, proxyMap)
            }
        }
        val allTargets = LinkedHashMap<String, String>().apply {
            putAll(proxyMap)
            putAll(groupMap)
        }

        // Pass 2: обезличиваем корневые поля и все разделы JSON
        root.put("anonymized", true)
        if (root.has("sourceDevice")) root.put("sourceDevice", mapDevice(root.optString("sourceDevice", "")))
        if (root.has("lastModifiedByDevice")) root.put("lastModifiedByDevice", mapDevice(root.optString("lastModifiedByDevice", "")))
        if (root.has("lastModifiedByProfile")) root.put("lastModifiedByProfile", mapProfileName(root.optString("lastModifiedByProfile", "")))

        if (profilesArr != null) {
            for (i in 0 until profilesArr.length()) {
                val p = profilesArr.optJSONObject(i) ?: continue
                p.put("id", mapProfileId(p.optString("id", "profile-${i + 1}")))
                p.put("name", mapProfileName(p.optString("name", "Profile${i + 1}")))
                p.optJSONArray("deviceNames")?.let { dArr ->
                    val mapped = JSONArray()
                    for (d in 0 until dArr.length()) {
                        val v = mapDevice(dArr.optString(d, ""))
                        if (v.isNotEmpty()) mapped.put(v)
                    }
                    p.put("deviceNames", mapped)
                }
                p.optJSONArray("wifiSsids")?.let { wArr ->
                    val mapped = JSONArray()
                    for (w in 0 until wArr.length()) {
                        val v = mapWifi(wArr.optString(w, ""))
                        if (v.isNotEmpty()) mapped.put(v)
                    }
                    p.put("wifiSsids", mapped)
                }
                if (p.has("globalProxyGroup")) {
                    val g = p.optString("globalProxyGroup", "")
                    if (g.isNotBlank()) p.put("globalProxyGroup", resolveTarget(g, allTargets))
                }
                p.optJSONArray("globalProxyChain")?.let { chArr ->
                    val mapped = JSONArray()
                    for (c in 0 until chArr.length()) {
                        val item = chArr.optString(c, "").trim()
                        if (item.isNotEmpty()) mapped.put(resolveTarget(item, allTargets))
                    }
                    p.put("globalProxyChain", mapped)
                }
                val fullYaml = p.optString("configYaml", "").ifBlank {
                    DesktopYamlHelper.mergeYaml3Parts(
                        p.optString("baseYaml", ""),
                        p.optString("proxiesYaml", ""),
                        p.optString("rulesYaml", "")
                    )
                }
                val anonYaml = anonymizeYaml(fullYaml, proxyMap, groupMap)
                val parts = DesktopYamlHelper.splitYamlInto3Parts(anonYaml)
                if (p.has("configYaml")) p.put("configYaml", anonYaml)
                p.put("baseYaml", parts.first)
                p.put("proxiesYaml", parts.second)
                p.put("rulesYaml", parts.third)
            }
        }

        root.optJSONObject("deviceBindings")?.let { oldB ->
            val newB = JSONObject()
            val keys = oldB.keys()
            while (keys.hasNext()) {
                val devKey = keys.next()
                val profIdVal = oldB.optString(devKey, "")
                val newDev = mapDevice(devKey)
                val newProfId = mapProfileId(profIdVal)
                if (newDev.isNotEmpty() && newProfId.isNotEmpty()) {
                    newB.put(newDev, newProfId)
                }
            }
            root.put("deviceBindings", newB)
        }

        root.optJSONArray("syncHistory")?.let { hArr ->
            for (i in 0 until hArr.length()) {
                val o = hArr.optJSONObject(i) ?: continue
                val origProf = o.optString("profileName", "").trim()
                val origDev = o.optString("deviceName", "").trim()
                val origProfClean = origProf.removePrefix("Профиль ").removePrefix("профиль ").trim()
                val mappedDev = mapDevice(origDev)
                val mappedProf = if (origProf.equals(origDev, ignoreCase = true) || origProfClean.equals(origDev, ignoreCase = true)) {
                    mappedDev
                } else {
                    mapProfileName(origProf)
                }
                o.put("profileName", mappedProf)
                o.put("deviceName", mappedDev)
            }
        }

        root.optJSONArray("proxyPatches")?.let { patches ->
            for (i in 0 until patches.length()) {
                val o = patches.optJSONObject(i) ?: continue
                val origProxy = o.optString("proxyName", "").trim()
                val mappedProxy = proxyMap[origProxy.lowercase(Locale.US)] ?: origProxy
                o.put("proxyName", mappedProxy)
                val origKey = o.optString("profileKey", "").trim()
                val mappedKey = profileIdMap[origKey.lowercase(Locale.US)]
                    ?: profileNameMap[origKey.lowercase(Locale.US)]
                    ?: deviceMap[origKey.lowercase(Locale.US)]
                    ?: mapProfileId(origKey)
                o.put("profileKey", mappedKey)
                val origLabel = o.optString("profileLabel", "").trim()
                val mappedLabel = profileNameMap[origLabel.lowercase(Locale.US)]
                    ?: deviceMap[origLabel.lowercase(Locale.US)]
                    ?: mapProfileName(origLabel)
                o.put("profileLabel", mappedLabel)
                val blk = o.optString("proxyYamlBlock", "")
                if (blk.isNotBlank()) {
                    o.put("proxyYamlBlock", anonymizeProxyBlock(blk, proxyMap, allTargets))
                }
            }
        }

        root.optJSONObject("backupExtras")?.let { extras ->
            extras.optJSONObject("systemSettings")?.let { sys ->
                val target = sys.optString("appsOnlyProxyTarget", "").trim()
                if (target.isNotEmpty()) {
                    sys.put("appsOnlyProxyTarget", resolveTarget(target, allTargets))
                }
            }
            extras.optJSONObject("zapretSettings")?.let { zap ->
                val dirPath = zap.optString("dirPath", "").trim()
                if (dirPath.isNotEmpty() && isPersonalPath(dirPath)) {
                    zap.put("dirPath", maskDeterministic(dirPath))
                }
            }
            extras.optJSONArray("subscriptions")?.let { subs ->
                for (i in 0 until subs.length()) {
                    val s = subs.optJSONObject(i) ?: continue
                    s.put("name", "Subscription${i + 1}")
                    val url = s.optString("url", "")
                    if (url.isNotBlank()) s.put("url", maskUrlToken(url))
                }
            }
            extras.optJSONArray("pwdttProfiles")?.let { pwds ->
                for (i in 0 until pwds.length()) {
                    val p = pwds.optJSONObject(i) ?: continue
                    p.put("id", "pwdtt-${i + 1}")
                    val pn = p.optString("proxyName", "")
                    if (pn.isNotBlank()) p.put("proxyName", resolveTarget(pn, allTargets))
                    val gn = p.optString("groupName", "")
                    if (gn.isNotBlank()) p.put("groupName", resolveTarget(gn, allTargets))
                    if (p.has("peerAddr")) p.put("peerAddr", maskDeterministic(p.optString("peerAddr", "")))
                    if (p.has("password")) p.put("password", maskDeterministic(p.optString("password", "")))
                    if (p.has("deviceId")) p.put("deviceId", maskDeterministic(p.optString("deviceId", "")))
                    if (p.has("rawLink")) p.put("rawLink", maskUrlToken(p.optString("rawLink", "")))
                    p.optJSONArray("hashes")?.let { hArr ->
                        val mh = JSONArray()
                        for (h in 0 until hArr.length()) mh.put(maskDeterministic(hArr.optString(h, "")))
                        p.put("hashes", mh)
                    }
                }
            }
            extras.optJSONArray("namedConfigVersions")?.let { nvArr ->
                for (i in 0 until nvArr.length()) {
                    val nv = nvArr.optJSONObject(i) ?: continue
                    nv.put("syncKey", "ver-${i + 1}")
                    nv.put("title", "Version${i + 1}")
                    val fullNvYaml = nv.optString("yaml", "").ifBlank {
                        DesktopYamlHelper.mergeYaml3Parts(
                            nv.optString("baseYaml", ""),
                            nv.optString("proxiesYaml", ""),
                            nv.optString("rulesYaml", "")
                        )
                    }
                    val anonNvYaml = anonymizeYaml(fullNvYaml, proxyMap, groupMap)
                    val parts = DesktopYamlHelper.splitYamlInto3Parts(anonNvYaml)
                    nv.put("yaml", anonNvYaml)
                    nv.put("baseYaml", parts.first)
                    nv.put("proxiesYaml", parts.second)
                    nv.put("rulesYaml", parts.third)
                }
            }
            extras.remove("deletedNamedConfigVersions")
            if (extras.has("sourceActiveNamedVersionKey")) extras.put("sourceActiveNamedVersionKey", "ver-active")
            if (extras.has("sourceActiveNamedVersionTitle")) extras.put("sourceActiveNamedVersionTitle", "ActiveVersion")
        }

        return root.toString(2)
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
keep-alive-idle: 15
keep-alive-interval: 15

profile:
  store-selected: true
  store-fake-ip: true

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
    # Игры / Xbox / Teredo
    - "+.xboxlive.com"
    - "+.forza.net"
    # TARVIS (VK Teams / звонки) и служебные исключения
    - "calls.vk.com"
    - "+.myteam.mail.ru"
    - "+.r2.cloudflarestorage.com"
    - "+.pythonhosted.org"
  default-nameserver:
    - 77.88.8.8
    - 1.1.1.1
    - 8.8.8.8
  proxy-server-nameserver:
    - 77.88.8.8
    - https://dns.quad9.net/dns-query
    - 1.1.1.1
    - 8.8.8.8
  direct-nameserver:
    - 77.88.8.8
    - system
  nameserver:
    - tls://1.1.1.1:853
    - https://dns.google/dns-query
    - https://dns.quad9.net/dns-query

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

  # Встроенный WDTT-Plus (TARVIS) добавляется автоматически при включении в блоке «Прокси и подключения» как прокси "WDTT" (без создания proxy-group).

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
