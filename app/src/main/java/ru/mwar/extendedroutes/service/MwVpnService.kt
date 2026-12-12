package ru.mwar.extendedroutes.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import android.service.quicksettings.TileService
import android.system.OsConstants
import ru.mwar.extendedroutes.MainActivity
import ru.mwar.extendedroutes.R
import ru.mwar.extendedroutes.data.CoreState
import ru.mwar.extendedroutes.data.MihomoMonitor
import ru.mwar.extendedroutes.data.ProfileStore
import ru.mwar.extendedroutes.data.ProxyLinkParser
import ru.mwar.extendedroutes.data.RoutingMode
import ru.mwar.extendedroutes.jni.CoreBridge
import java.io.File
import java.net.InetSocketAddress
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

class MwVpnService : VpnService() {

    private var tunInterface: ParcelFileDescriptor? = null
    private val uidPackageCache = ConcurrentHashMap<Int, String>()
    private val executor = Executors.newSingleThreadExecutor()
    private val sessionGen = AtomicInteger(0)
    private lateinit var connectivityManager: ConnectivityManager
    private val byeDpiManager by lazy { ByeDpiManager(this) }
    private val tgWsManager by lazy { TgWsManager(this) }
    private val pwdttManager by lazy { PwdttManager(this) }
    @Volatile
    private var lastTransportTag: String = ""
    private var networkCallback: ConnectivityManager.NetworkCallback? = null

    override fun onCreate() {
        super.onCreate()
        CoreState.initPrefs(this)
        connectivityManager = getSystemService(ConnectivityManager::class.java)
        ensureNotificationChannel()
        registerNetworkObserver()
    }

    private fun registerNetworkObserver() {
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) return
                val isWifi = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                val isCell = caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)
                val nextTag = when {
                    isWifi -> "Wi-Fi"
                    isCell -> "Мобильная"
                    else -> ""
                }
                if (nextTag.isEmpty()) return
                CoreState.setActiveNetworkLabel(nextTag)
                val prev = lastTransportTag
                lastTransportTag = nextTag
                if (prev.isNotEmpty() && prev != nextTag && CoreState.state.value.running) {
                    executor.execute { maybeAutoSwitchProfileOnNetwork(isWifi, nextTag) }
                }
            }
        }
        networkCallback = cb
        runCatching { connectivityManager.registerDefaultNetworkCallback(cb) }
    }

    private fun maybeAutoSwitchProfileOnNetwork(isWifi: Boolean, netLabel: String) {
        val sync = ProfileStore.loadSyncConfig(this)
        if (!sync.autoSwitchByNetwork) return
        val col = ProfileStore.loadCollection(this) ?: return
        val target = ProfileStore.resolveProfileForDeviceAndNetwork(col, sync.deviceName, isWifi) ?: return
        if (target.id == sync.activeProfileId) return
        val activated = ProfileStore.activateProfile(this, target.id, saveCurrentFirst = false) ?: return
        CoreState.appendLog("INFO", "Profiles", "Сеть сменилась на $netLabel → авто-профиль «${activated.name}»")
        restartByeDpiOnly()
        reloadYaml()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                val gen = sessionGen.incrementAndGet()
                executor.execute {
                    if (sessionGen.get() != gen) return@execute
                    stopEngine("Остановлен")
                    teardownForeground()
                }
                return START_NOT_STICKY
            }
            ACTION_RESTART -> {
                val gen = sessionGen.incrementAndGet()
                startInForeground("Перезапуск mihomo + ByeDPI + PWDTT...")
                executor.execute {
                    if (sessionGen.get() != gen) return@execute
                    CoreState.appendLog("INFO", "VpnService", "Полный перезапуск: остановка текущих туннелей и закрытие tun0...")
                    stopEngine("Перезапуск...", silent = false)
                    runCatching { Thread.sleep(450) }
                    if (sessionGen.get() != gen) return@execute
                    updateNotification("Запуск mihomo + ByeDPI + PWDTT...")
                    startEngine(skipPreStop = true, expectedGen = gen)
                }
                return START_STICKY
            }
            ACTION_RELOAD -> {
                executor.execute { reloadYaml() }
                return START_STICKY
            }
            ACTION_RESTART_BYEDPI -> {
                executor.execute { restartByeDpiOnly() }
                return START_STICKY
            }
            ACTION_RESTART_TGWS -> {
                executor.execute { restartTgWsOnly() }
                return START_STICKY
            }
            ACTION_RESTART_PWDTT -> {
                executor.execute { restartPwdttOnly() }
                return START_STICKY
            }
            else -> {
                val gen = sessionGen.incrementAndGet()
                startInForeground("Запуск mihomo + ByeDPI + PWDTT...")
                executor.execute {
                    if (sessionGen.get() != gen) return@execute
                    startEngine(skipPreStop = false, expectedGen = gen)
                }
                return START_STICKY
            }
        }
    }

    private fun startEngine(skipPreStop: Boolean = false, expectedGen: Int = sessionGen.get()) {
        if (sessionGen.get() != expectedGen) return
        CoreState.clearErrorBanner()
        if (!CoreBridge.isNativeLoaded()) {
            val msg = "Библиотека libmwcore.so не загружена (проверьте ABI устройства)"
            CoreState.appendLog("ERROR", "VpnService", msg)
            CoreState.reportErrorBanner("VpnService", msg)
            stopEngine("Ошибка: libmwcore.so не найден")
            teardownForeground()
            return
        }

        try {
            if (!skipPreStop) {
                val wasActive = (tunInterface != null) || CoreState.state.value.running
                stopEngine("Перезапуск...", silent = true)
                if (wasActive) {
                    runCatching { Thread.sleep(400) }
                }
            }
            if (sessionGen.get() != expectedGen) return

            val configFile = ensureConfigFile()
            val rawYaml = configFile.readText()
            val uiState = CoreState.state.value
            val (runtimeYaml, modeLabel) = buildRuntimeYaml(
                rawYaml = rawYaml,
                mode = uiState.routingMode,
                globalGroup = uiState.globalProxyGroup,
                globalSelectedAppsOnly = uiState.globalSelectedAppsOnly,
                globalProxyChain = uiState.globalProxyChain
            )

            // Регистрируем JNI-коллбеки и поднимаем локальный ByeDPI (:10809) ДО создания tun0,
            // чтобы не возникала «чёрная дыра» трафика и гонка сокетов на старте/перезапуске.
            CoreBridge.setProtectCallback { fd ->
                val ok = protect(fd)
                if (ok) CoreState.incProtectedSockets()
                ok
            }
            CoreBridge.setUidResolver { ipProto, srcIp, srcPort, dstIp, dstPort ->
                resolvePackageName(ipProto, srcIp, srcPort, dstIp, dstPort)
            }
            CoreBridge.setLogCallback { level, msg ->
                CoreState.appendLog(level, "mihomo", msg)
            }

            val byeDpiSettings = ByeDpiPrefs.load(this)
            val byeDpiOk = byeDpiManager.start(byeDpiSettings)
            val tgWsSettings = TgWsPrefs.load(this)
            val tgWsOk = tgWsManager.startIfActive(tgWsSettings, rawYaml)
            val pwdttCount = pwdttManager.startAll(PwdttPrefs.loadProfiles(this))

            val builder = Builder()
                .setSession("mwExtendedRoutes")
                .setMtu(9000)
                .addAddress("198.18.0.1", 16)
                .addDnsServer("198.18.0.2")
                .allowBypass()
                .setBlocking(false)

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                builder.setMetered(false)
            }

            // Исключаем локальные/LAN-подсети (если включён LAN bypass в Настройках)
            if (uiState.lanBypassEnabled) {
                addRoutesExcludingLan(builder)
            } else {
                builder.addRoute("0.0.0.0", 0)
            }

            // Исключаем собственное приложение из tun0 — дочерние процессы (libciadpi.so)
            // наследуют UID приложения и автоматически ходят напрямую в физическую сеть без петель.
            runCatching { builder.addDisallowedApplication(packageName) }

            val pfd = builder.establish() ?: error("VpnService.Builder.establish() вернул null")
            tunInterface = pfd
            // Явно привязываем VpnService к актуальной системной сети (Wi-Fi/LTE), исключая залипание старого маршрута
            runCatching { setUnderlyingNetworks(null) }

            val coreTunFd = ParcelFileDescriptor.dup(pfd.fileDescriptor).detachFd()

            CoreState.setCoreInfo(CoreBridge.nativeGetCoreInfo())
            val lanTag = if (uiState.lanBypassEnabled) "LAN bypass ON" else "LAN bypass OFF"
            CoreState.appendLog("INFO", "VpnService", "tun0 создан (fd=$coreTunFd, $lanTag, режим: $modeLabel)")

            // При ошибке парсинга Go сам закрывает coreTunFd (syscall.Close),
            // а здесь мы закрываем tunInterface и полностью завершаем foreground-сервис,
            // чтобы значок VPN (ключик) в статус-баре Android сразу исчезал.
            val err = CoreBridge.nativeStartCore(coreTunFd, filesDir.absolutePath, runtimeYaml)
            if (err.isNotEmpty()) {
                CoreState.appendLog("ERROR", "mihomo", "Ошибка запуска: $err")
                CoreState.reportErrorBanner("mihomo", err)
                stopEngine("Ошибка YAML / ядра")
                teardownForeground()
                return
            }

            CoreState.setConfigNeedsRestart(false)
            CoreState.captureSessionBaseline(ru.mwar.extendedroutes.data.ConfigHistoryManager.loadOrMigrate(filesDir).parts)
            CoreState.setRunning(true, "Активен · $modeLabel · tun0")
            CoreState.appendLog("INFO", "VpnService", "Ядро mihomo успешно запущено ($modeLabel)")
            updateNotification(buildActiveNotificationText(modeLabel, byeDpiOk, pwdttCount > 0, tgWsOk))
            requestTileSync()
        } catch (t: Throwable) {
            val errText = t.message?.takeIf { it.isNotBlank() } ?: t.javaClass.simpleName
            CoreState.appendLog("ERROR", "VpnService", "Сбой запуска: $errText")
            CoreState.reportErrorBanner("VpnService", errText)
            stopEngine("Ошибка: $errText")
            teardownForeground()
        }
    }

    private fun buildActiveNotificationText(
        modeLabel: String,
        byeDpiActive: Boolean,
        pwdttActive: Boolean,
        tgWsActive: Boolean = false
    ): String {
        val extras = mutableListOf<String>()
        if (pwdttActive) extras.add("PWDTT")
        if (byeDpiActive) extras.add("ByeDPI :10809")
        if (tgWsActive) extras.add("TG-WS")
        return if (extras.isNotEmpty()) {
            "Активен ($modeLabel) · ${extras.joinToString(" + ")}"
        } else {
            "Активен ($modeLabel) · mihomo"
        }
    }

    private fun restartByeDpiOnly() {
        CoreState.clearErrorBanner()
        if (!CoreState.state.value.running) {
            val settings = ByeDpiPrefs.load(this)
            CoreState.setByeDpiState(
                false,
                if (settings.enabled) "Ожидает запуска VPN" else "Отключён в настройках"
            )
            return
        }
        val settings = ByeDpiPrefs.load(this)
        val ok = byeDpiManager.start(settings)
        val uiState = CoreState.state.value
        updateNotification(buildActiveNotificationText(uiState.routingMode.label, ok, uiState.pwdttRunning, uiState.tgWsRunning))
    }

    private fun restartTgWsOnly() {
        CoreState.clearErrorBanner()
        val settings = TgWsPrefs.load(this)
        val rawYaml = runCatching { ensureConfigFile().readText() }.getOrDefault("")
        val ok = tgWsManager.startIfActive(settings, rawYaml)
        val uiState = CoreState.state.value
        if (uiState.running) {
            updateNotification(buildActiveNotificationText(uiState.routingMode.label, uiState.byeDpiRunning, uiState.pwdttRunning, ok))
        }
    }

    private fun restartPwdttOnly() {
        CoreState.clearErrorBanner()
        val profiles = PwdttPrefs.loadProfiles(this)
        if (!CoreState.state.value.running) {
            val status = when {
                profiles.isEmpty() -> "Не настроен"
                profiles.none { it.enabled } -> "Отключён"
                else -> "Ожидает запуска VPN (${profiles.count { it.enabled }})"
            }
            CoreState.setPwdttState(false, status)
            return
        }
        val started = pwdttManager.startAll(profiles)
        val uiState = CoreState.state.value
        updateNotification(buildActiveNotificationText(uiState.routingMode.label, uiState.byeDpiRunning, started > 0, uiState.tgWsRunning))
    }

    private fun reloadYaml() {
        CoreState.clearErrorBanner()
        try {
            val configFile = ensureConfigFile()
            val rawYaml = configFile.readText()
            val uiState = CoreState.state.value
            val (runtimeYaml, _) = buildRuntimeYaml(
                rawYaml = rawYaml,
                mode = uiState.routingMode,
                globalGroup = uiState.globalProxyGroup,
                globalSelectedAppsOnly = uiState.globalSelectedAppsOnly,
                globalProxyChain = uiState.globalProxyChain
            )
            tgWsManager.startIfActive(TgWsPrefs.load(this), rawYaml)
            val err = CoreBridge.nativeReloadYaml(runtimeYaml)
            if (err.isNotEmpty()) {
                CoreState.appendLog("ERROR", "mihomo", "ReloadYaml ошибка: $err")
                CoreState.reportErrorBanner("mihomo", err)
            } else {
                CoreState.setConfigNeedsRestart(false)
                val modeLabel = uiState.routingMode.label
                CoreState.setRunning(true, "Активен · $modeLabel · tun0")
                updateNotification(buildActiveNotificationText(modeLabel, uiState.byeDpiRunning, uiState.pwdttRunning, uiState.tgWsRunning))
                CoreState.appendLog("INFO", "mihomo", "Конфигурация применена на горячую ($modeLabel)")
            }
        } catch (t: Throwable) {
            val errText = t.message?.takeIf { it.isNotBlank() } ?: t.javaClass.simpleName
            CoreState.appendLog("ERROR", "mihomo", "ReloadYaml сбой: $errText")
            CoreState.reportErrorBanner("mihomo", errText)
        }
    }

    private fun stopEngine(finalStatus: String = "Остановлен", silent: Boolean = false) {
        CoreBridge.setProtectCallback(null)
        val tgWsSettings = TgWsPrefs.load(this)
        if (!tgWsSettings.enabled) {
            tgWsManager.stop(silent = silent)
        }
        pwdttManager.stopAll(silent = silent)
        byeDpiManager.stop(silent = silent)
        if (CoreBridge.isNativeLoaded()) {
            runCatching { CoreBridge.nativeStopCore() }
        }
        runCatching { tunInterface?.close() }
        tunInterface = null
        uidPackageCache.clear()
        CoreState.setCachedPackages(0)
        if (!silent) {
            CoreState.setConfigNeedsRestart(false)
            CoreState.clearSessionBaseline()
        }
        CoreState.setRunning(false, finalStatus)
        MihomoMonitor.onVpnStopped()
        if (!silent) {
            CoreState.appendLog("INFO", "VpnService", "Служба VPN остановлена, tun0 закрыт")
        }
        requestTileSync()
    }

    private fun ipv4ToLong(a: Int, b: Int, c: Int, d: Int): Long =
        ((a.toLong() shl 24) or (b.toLong() shl 16) or (c.toLong() shl 8) or d.toLong()) and 0xFFFFFFFFL

    private fun cidrToRange(a: Int, b: Int, c: Int, d: Int, prefix: Int): LongRange {
        val mask = if (prefix == 0) 0L else (0xFFFFFFFFL shl (32 - prefix)) and 0xFFFFFFFFL
        val start = ipv4ToLong(a, b, c, d) and mask
        val end = start or (mask.inv() and 0xFFFFFFFFL)
        return start..end
    }

    /**
     * Добавляет в VpnService.Builder маршруты на весь публичный IPv4 + 198.18.0.0/16 (fake-ip),
     * полностью исключая локальные/LAN/multicast/broadcast сети (работает одинаково на Android 8–16).
     */
    private fun addRoutesExcludingLan(builder: Builder) {
        val excluded = listOf(
            cidrToRange(0, 0, 0, 0, 8),        // This network
            cidrToRange(10, 0, 0, 0, 8),       // LAN RFC1918 (10.x.x.x)
            cidrToRange(127, 0, 0, 0, 8),      // Loopback
            cidrToRange(169, 254, 0, 0, 16),   // Link-local / APIPA
            cidrToRange(172, 16, 0, 0, 12),    // LAN RFC1918 (172.16-31.x.x)
            cidrToRange(192, 168, 0, 0, 16),   // LAN RFC1918 (192.168.x.x — Wi-Fi, SMB, NAS, роутер)
            cidrToRange(224, 0, 0, 0, 3)       // Multicast (224/4) + Reserved/Broadcast (240/4)
        )
        var intervals = listOf(0L..0xFFFFFFFFL)
        for (ex in excluded) {
            val next = ArrayList<LongRange>(intervals.size + 1)
            for (cur in intervals) {
                if (ex.last < cur.first || ex.first > cur.last) {
                    next.add(cur)
                } else {
                    if (cur.first < ex.first) next.add(cur.first..(ex.first - 1L))
                    if (cur.last > ex.last) next.add((ex.last + 1L)..cur.last)
                }
            }
            intervals = next
        }
        for (range in intervals) {
            var cur = range.first
            while (cur <= range.last) {
                var prefix = 0
                while (prefix < 32) {
                    val size = 1L shl (32 - prefix)
                    if ((cur and (size - 1L)) == 0L && cur + size - 1L <= range.last) {
                        break
                    }
                    prefix++
                }
                val ip = "${(cur ushr 24) and 255}.${(cur ushr 16) and 255}.${(cur ushr 8) and 255}.${cur and 255}"
                builder.addRoute(ip, prefix)
                cur += (1L shl (32 - prefix))
            }
        }
    }

    private fun extractActiveProxyGroupNames(yamlText: String): List<String> {
        val result = LinkedHashSet<String>()
        val nameRegex = Regex("^\\s*-\\s+(?:\\{\\s*)?name\\s*:\\s*(.+)$")
        var inProxyGroups = false
        for (rawLine in yamlText.replace("\r\n", "\n").lines()) {
            val trimmed = rawLine.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("#")) continue
            val isTopLevel = rawLine.isNotEmpty() && rawLine[0] != ' ' && rawLine[0] != '\t' && rawLine[0] != '-'
            if (isTopLevel) {
                inProxyGroups = trimmed.startsWith("proxy-groups:")
                continue
            }
            if (!inProxyGroups) continue
            val match = nameRegex.matchEntire(rawLine) ?: continue
            var rawName = match.groupValues[1].trim()
            rawName = when {
                rawName.startsWith("\"") -> {
                    val endQuote = rawName.indexOf('"', 1)
                    if (endQuote > 1) rawName.substring(1, endQuote) else rawName.trim('"')
                }
                rawName.startsWith("'") -> {
                    val endQuote = rawName.indexOf('\'', 1)
                    if (endQuote > 1) rawName.substring(1, endQuote) else rawName.trim('\'')
                }
                else -> rawName.substringBefore(" #").substringBefore(",").substringBefore("}").trim()
            }
            if (rawName.isNotEmpty()) result.add(rawName)
        }
        return result.toList()
    }

    private fun replaceOrPrependTopLevelMode(yamlText: String, modeKey: String): String {
        val lines = yamlText.replace("\r\n", "\n").split("\n").toMutableList()
        var replaced = false
        for (i in lines.indices) {
            val line = lines[i]
            val trimmed = line.trim()
            if (line.isNotEmpty() && line[0] != ' ' && line[0] != '\t' && !trimmed.startsWith("#") && trimmed.startsWith("mode:")) {
                lines[i] = "mode: $modeKey"
                replaced = true
                break
            }
        }
        if (!replaced) {
            lines.add(0, "mode: $modeKey")
        }
        return lines.joinToString("\n")
    }

    private fun extractActiveNonDirectProcessApps(yamlText: String): List<String> {
        val regex = Regex("^\\s*-\\s*PROCESS-NAME\\s*,\\s*([^,\\s#]+)\\s*,\\s*([^,\\s#]+)")
        val result = LinkedHashSet<String>()
        var inRules = false
        for (line in yamlText.replace("\r\n", "\n").lines()) {
            val trimmed = line.trim()
            val isTopLevel = line.isNotEmpty() && line[0] != ' ' && line[0] != '\t' && !trimmed.startsWith("#") && trimmed.contains(":")
            if (isTopLevel) {
                inRules = trimmed.startsWith("rules:")
                continue
            }
            if (!inRules || trimmed.isEmpty() || trimmed.startsWith("#")) continue
            val m = regex.find(line) ?: continue
            val pkg = m.groupValues[1].trim()
            val target = m.groupValues[2].trim()
            if (pkg.isNotEmpty() &&
                !target.equals("DIRECT", ignoreCase = true) &&
                !target.equals("REJECT", ignoreCase = true)
            ) {
                result.add(pkg)
            }
        }
        return result.toList()
    }

    private fun replaceTopLevelRulesSection(yamlText: String, ruleLines: List<String>): String {
        val lines = yamlText.replace("\r\n", "\n").split("\n")
        val out = ArrayList<String>(lines.size + ruleLines.size + 4)
        var skippingRules = false
        for (line in lines) {
            val trimmed = line.trim()
            val isTopLevel = line.isNotEmpty() && line[0] != ' ' && line[0] != '\t' && !trimmed.startsWith("#") && trimmed.contains(":")
            if (isTopLevel) {
                if (trimmed.startsWith("rules:")) {
                    skippingRules = true
                    continue
                }
                skippingRules = false
            }
            if (!skippingRules) {
                out.add(line)
            }
        }
        val rendered = ruleLines.joinToString("\n") { "  - $it" }
        return out.joinToString("\n") + "\nrules:\n$rendered\n"
    }

    private fun extractActiveNonDirectProcessRuleLines(yamlText: String): List<String> {
        val result = ArrayList<String>()
        val seenPkgs = HashSet<String>()
        var inRules = false
        for (line in yamlText.replace("\r\n", "\n").lines()) {
            val trimmed = line.trim()
            val isTopLevel = line.isNotEmpty() && line[0] != ' ' && line[0] != '\t' && !trimmed.startsWith("#") && trimmed.contains(":")
            if (isTopLevel) {
                inRules = trimmed.startsWith("rules:")
                continue
            }
            if (!inRules || trimmed.isEmpty() || trimmed.startsWith("#")) continue
            val parsed = ProxyLinkParser.parseRuleLineAny(line, 0) ?: continue
            if (parsed.enabled && parsed.ruleType == "PROCESS-NAME" && parsed.value.isNotBlank()) {
                val t = parsed.target.trim()
                if (!t.equals("DIRECT", ignoreCase = true) && !t.equals("REJECT", ignoreCase = true)) {
                    if (seenPkgs.add(parsed.value)) {
                        result.add("PROCESS-NAME,${parsed.value},$t")
                    }
                }
            }
        }
        return result
    }

    private fun extractActiveDirectProcessApps(yamlText: String): List<String> {
        val result = LinkedHashSet<String>()
        var inRules = false
        for (line in yamlText.replace("\r\n", "\n").lines()) {
            val trimmed = line.trim()
            val isTopLevel = line.isNotEmpty() && line[0] != ' ' && line[0] != '\t' && !trimmed.startsWith("#") && trimmed.contains(":")
            if (isTopLevel) {
                inRules = trimmed.startsWith("rules:")
                continue
            }
            if (!inRules || trimmed.isEmpty() || trimmed.startsWith("#")) continue
            val parsed = ProxyLinkParser.parseRuleLineAny(line, 0) ?: continue
            if (parsed.enabled && parsed.ruleType == "PROCESS-NAME" && parsed.value.isNotBlank()) {
                if (parsed.target.trim().equals("DIRECT", ignoreCase = true)) {
                    result.add(parsed.value)
                }
            }
        }
        return result.toList()
    }

    private fun applyDnsEnhancedModeToYaml(
        yamlText: String,
        dnsMode: ru.mwar.extendedroutes.data.DnsEnhancedMode
    ): String {
        val lines = yamlText.replace("\r\n", "\n").split("\n").toMutableList()
        var inDns = false
        var dnsIdx = -1
        var enhancedIdx = -1
        var hasSnifferTop = false
        for (i in lines.indices) {
            val line = lines[i]
            val t = line.trim()
            val isTop = line.isNotEmpty() && line[0] != ' ' && line[0] != '\t' && !t.startsWith("#") && t.contains(":")
            if (isTop) {
                if (t.startsWith("dns:")) {
                    inDns = true
                    dnsIdx = i
                } else {
                    inDns = false
                    if (t.startsWith("sniffer:")) {
                        hasSnifferTop = true
                    }
                }
                continue
            }
            if (inDns && !t.startsWith("#") && t.startsWith("enhanced-mode:")) {
                enhancedIdx = i
            }
        }
        if (enhancedIdx >= 0) {
            val indent = lines[enhancedIdx].takeWhile { it == ' ' || it == '\t' }.ifEmpty { "  " }
            lines[enhancedIdx] = "${indent}enhanced-mode: ${dnsMode.key}"
        } else if (dnsIdx >= 0) {
            lines.add(dnsIdx + 1, "  enhanced-mode: ${dnsMode.key}")
        }
        var out = lines.joinToString("\n")
        if (dnsMode == ru.mwar.extendedroutes.data.DnsEnhancedMode.REDIR_HOST && !hasSnifferTop) {
            out += "\nsniffer:\n  enable: true\n  force-dns-mapping: true\n  parse-pure-ip: true\n  sniff:\n    HTTP:\n      ports: [80, 8080-8880]\n      override-destination: true\n    TLS:\n      ports: [443, 8443]\n"
        }
        return out
    }

    /**
     * Собирает рабочий YAML в памяти под выбранный режим (Rules / Только приложения / Global / Direct),
     * не изменяя пользовательский config.yaml на диске.
     */
    private fun buildRuntimeYaml(
        rawYaml: String,
        mode: RoutingMode,
        globalGroup: String,
        globalSelectedAppsOnly: Boolean = false,
        globalProxyChain: List<String> = emptyList()
    ): Pair<String, String> {
        val dnsAdjustedYaml = applyDnsEnhancedModeToYaml(rawYaml, CoreState.state.value.dnsEnhancedMode)
        val preparedYaml = TgWsManager.ensureInjectedInRuntimeYaml(dnsAdjustedYaml, TgWsPrefs.load(this))
        val (candidateYaml, label) = when (mode) {
            RoutingMode.RULE -> replaceOrPrependTopLevelMode(preparedYaml, "rule") to "Rules"
            RoutingMode.DIRECT -> return replaceOrPrependTopLevelMode(preparedYaml, "direct") to "Direct"
            RoutingMode.APPS_ONLY -> {
                val baseRuleYaml = replaceOrPrependTopLevelMode(preparedYaml, "rule")
                val ui = CoreState.state.value
                if (!ui.appsOnlyBlacklist) {
                    val appRuleLines = extractActiveNonDirectProcessRuleLines(preparedYaml)
                    val syntheticRules = ArrayList<String>(appRuleLines.size + 1)
                    syntheticRules.addAll(appRuleLines)
                    syntheticRules.add("MATCH,DIRECT")
                    val appsOnlyYaml = replaceTopLevelRulesSection(baseRuleYaml, syntheticRules)
                    appsOnlyYaml to "Приложения (белый список: ${appRuleLines.size})"
                } else {
                    val activeGroups = extractActiveProxyGroupNames(preparedYaml)
                    val activeProxyNames = ProxyLinkParser.extractProxiesFromYaml(preparedYaml)
                        .filter { it.enabled }
                        .map { it.name }
                        .toSet()
                    val validHops = ui.appsOnlyProxyTarget.split(",")
                        .map { it.trim() }
                        .filter { hop ->
                            hop.isNotEmpty() && (hop in activeGroups || hop in activeProxyNames || hop.equals("DIRECT", ignoreCase = true))
                        }
                    val targetExpr = when {
                        validHops.isNotEmpty() -> validHops.joinToString(",")
                        globalGroup.isNotBlank() && globalGroup in activeGroups -> globalGroup
                        activeGroups.isNotEmpty() -> activeGroups.first()
                        activeProxyNames.isNotEmpty() -> activeProxyNames.first()
                        else -> "DIRECT"
                    }
                    val excludedPkgs = LinkedHashSet<String>()
                    excludedPkgs.add(packageName)
                    excludedPkgs.addAll(ui.appsOnlyBlacklistPackages)
                    excludedPkgs.addAll(extractActiveDirectProcessApps(preparedYaml))
                    val syntheticRules = ArrayList<String>(excludedPkgs.size + 1)
                    excludedPkgs.forEach { pkg ->
                        if (pkg.isNotBlank()) syntheticRules.add("PROCESS-NAME,$pkg,DIRECT")
                    }
                    syntheticRules.add("MATCH,$targetExpr")
                    val appsOnlyYaml = replaceTopLevelRulesSection(baseRuleYaml, syntheticRules)
                    val prettyTarget = validHops.takeIf { it.isNotEmpty() }?.joinToString(" → ") ?: targetExpr
                    appsOnlyYaml to "Приложения (чёрный список → $prettyTarget)"
                }
            }
            RoutingMode.GLOBAL -> {
                val activeGroups = extractActiveProxyGroupNames(preparedYaml)
                val activeProxyNames = ProxyLinkParser.extractProxiesFromYaml(preparedYaml)
                    .filter { it.enabled }
                    .map { it.name }
                    .toSet()
                val validChain = globalProxyChain.filter { hop ->
                    hop in activeGroups || hop in activeProxyNames
                }
                val byeDpiEnabledNow = ByeDpiPrefs.load(this).enabled
                val tgWsEnabledNow = TgWsPrefs.load(this).enabled
                val rawChosen = globalGroup.takeIf { it.isNotBlank() && (it in activeGroups || it in activeProxyNames) }
                    ?: activeGroups.firstOrNull()
                    ?: "DIRECT"
                val chosen = if (
                    !byeDpiEnabledNow &&
                    (rawChosen.equals("Proxy-ByeDPI", ignoreCase = true) || rawChosen.equals("ByeDPI", ignoreCase = true))
                ) {
                    "DIRECT"
                } else {
                    rawChosen
                }
                val useChain = validChain.size >= 2
                val targetExpr = if (useChain) validChain.joinToString(",") else chosen
                val chainDisplay = validChain.joinToString(" → ")
                val baseRuleYaml = replaceOrPrependTopLevelMode(preparedYaml, "rule")
                val shouldInjectTgWsGlobal = tgWsEnabledNow &&
                    !targetExpr.equals(TgWsSettings.PROXY_NAME, ignoreCase = true) &&
                    (TgWsSettings.PROXY_NAME in activeProxyNames || TgWsSettings.PROXY_NAME in activeGroups)
                val tgWsGlobalRules = if (shouldInjectTgWsGlobal) {
                    listOf(
                        "PROCESS-NAME,org.telegram.messenger,${TgWsSettings.PROXY_NAME}",
                        "PROCESS-NAME,org.telegram.messenger.web,${TgWsSettings.PROXY_NAME}",
                        "PROCESS-NAME,org.thunderdog.challegram,${TgWsSettings.PROXY_NAME}",
                        "PROCESS-NAME,org.telegram.plus,${TgWsSettings.PROXY_NAME}",
                        "DOMAIN-SUFFIX,telegram.org,${TgWsSettings.PROXY_NAME}",
                        "DOMAIN-SUFFIX,t.me,${TgWsSettings.PROXY_NAME}",
                        "DOMAIN-SUFFIX,tdesktop.com,${TgWsSettings.PROXY_NAME}",
                        "IP-CIDR,91.108.4.0/22,${TgWsSettings.PROXY_NAME},no-resolve",
                        "IP-CIDR,91.108.8.0/22,${TgWsSettings.PROXY_NAME},no-resolve",
                        "IP-CIDR,91.108.12.0/22,${TgWsSettings.PROXY_NAME},no-resolve",
                        "IP-CIDR,91.108.16.0/22,${TgWsSettings.PROXY_NAME},no-resolve",
                        "IP-CIDR,91.108.56.0/22,${TgWsSettings.PROXY_NAME},no-resolve",
                        "IP-CIDR,149.154.160.0/20,${TgWsSettings.PROXY_NAME},no-resolve"
                    )
                } else {
                    emptyList()
                }
                if (globalSelectedAppsOnly) {
                    val apps = extractActiveNonDirectProcessApps(preparedYaml)
                    val syntheticRules = ArrayList<String>(tgWsGlobalRules.size + apps.size + 1)
                    syntheticRules.addAll(tgWsGlobalRules)
                    apps.forEach { pkg -> syntheticRules.add("PROCESS-NAME,$pkg,$targetExpr") }
                    syntheticRules.add("MATCH,DIRECT")
                    val globalAppsYaml = replaceTopLevelRulesSection(baseRuleYaml, syntheticRules)
                    val lbl = if (useChain) {
                        "Global (прил. ${apps.size} · цепь): $chainDisplay"
                    } else {
                        "Global (прил. ${apps.size}): $chosen" + if (shouldInjectTgWsGlobal) " + TG-WS" else ""
                    }
                    globalAppsYaml to lbl
                } else {
                    val syntheticRules = ArrayList<String>(tgWsGlobalRules.size + 1)
                    syntheticRules.addAll(tgWsGlobalRules)
                    syntheticRules.add("MATCH,$targetExpr")
                    val globalYaml = replaceTopLevelRulesSection(baseRuleYaml, syntheticRules)
                    val lbl = if (useChain) {
                        "Global (цепь): $chainDisplay"
                    } else if (shouldInjectTgWsGlobal) {
                        "Global: $chosen + TG-WS"
                    } else {
                        "Global: $chosen"
                    }
                    globalYaml to lbl
                }
            }
        }

        val priorityMode = CoreState.state.value.multiProxyMode == ru.mwar.extendedroutes.data.MultiProxyMode.PRIORITY
        val expanded = ProxyLinkParser.expandProxyChainsInRuntimeYaml(candidateYaml, priorityMode = priorityMode)
        expanded.warnings.forEach { warn ->
            CoreState.appendLog("WARN", "Chain", warn)
        }
        val err = expanded.errorMessage
        if (!err.isNullOrBlank()) {
            CoreState.appendLog("ERROR", "Chain", err)
            CoreState.reportErrorBanner(if (priorityMode) "Приоритет прокси" else "Цепочка прокси", err)
            throw IllegalStateException(err)
        }
        if (expanded.expandedChainsCount > 0) {
            val modeInfo = if (priorityMode) "приоритетных групп (fallback)" else "цепочек прокси (dialer-proxy)"
            CoreState.appendLog("INFO", "Chain", "Развёрнуто $modeInfo: ${expanded.expandedChainsCount}")
        }
        return expanded.yaml to label
    }

    private fun teardownForeground() {
        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
        stopSelf()
        requestTileSync()
    }

    private fun requestTileSync() {
        runCatching {
            TileService.requestListeningState(
                this,
                ComponentName(this, MwTileService::class.java)
            )
        }
    }

    private fun resolvePackageName(
        ipProto: Int,
        srcIp: String,
        srcPort: Int,
        dstIp: String,
        dstPort: Int
    ): String {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return ""
        return try {
            val proto = if (ipProto == 17) OsConstants.IPPROTO_UDP else OsConstants.IPPROTO_TCP
            val uid = connectivityManager.getConnectionOwnerUid(
                proto,
                InetSocketAddress(srcIp, srcPort),
                InetSocketAddress(dstIp, dstPort)
            )
            if (uid <= 0) return ""
            val pkg = uidPackageCache.computeIfAbsent(uid) { targetUid ->
                packageManager.getPackagesForUid(targetUid)?.firstOrNull().orEmpty()
            }
            CoreState.setCachedPackages(uidPackageCache.size)
            pkg
        } catch (_: Throwable) {
            ""
        }
    }

    private fun ensureConfigFile(): File {
        val f = File(filesDir, CONFIG_FILE_NAME)
        if (!f.exists()) {
            f.writeText(CoreState.defaultConfigYaml)
        }
        return f
    }

    override fun onRevoke() {
        executor.execute {
            stopEngine("Отключено системой")
            teardownForeground()
        }
        super.onRevoke()
    }

    override fun onDestroy() {
        networkCallback?.let { cb -> runCatching { connectivityManager.unregisterNetworkCallback(cb) } }
        networkCallback = null
        executor.execute { stopEngine("Остановлен", silent = true) }
        executor.shutdown()
        super.onDestroy()
    }

    private fun ensureNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Служба mwExtendedRoutes",
            NotificationManager.IMPORTANCE_LOW
        )
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    private fun startInForeground(text: String) {
        val notif = buildNotification(text)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIFICATION_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIFICATION_ID, notif)
        }
    }

    private fun updateNotification(text: String) {
        getSystemService(NotificationManager::class.java)
            .notify(NOTIFICATION_ID, buildNotification(text))
    }

    private fun buildNotification(text: String): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, MwVpnService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_vpn_tile)
            .setLargeIcon(Icon.createWithResource(this, R.mipmap.ic_launcher))
            .setContentTitle("mwExtendedRoutes")
            .setContentText(text)
            .setContentIntent(openIntent)
            .addAction(
                Notification.Action.Builder(
                    Icon.createWithResource(this, R.drawable.ic_vpn_tile),
                    "Остановить",
                    stopIntent
                ).build()
            )
            .setOngoing(true)
            .build()
    }

    companion object {
        const val ACTION_START = "ru.mwar.extendedroutes.START"
        const val ACTION_STOP = "ru.mwar.extendedroutes.STOP"
        const val ACTION_RESTART = "ru.mwar.extendedroutes.RESTART"
        const val ACTION_RELOAD = "ru.mwar.extendedroutes.RELOAD"
        const val ACTION_RESTART_BYEDPI = "ru.mwar.extendedroutes.RESTART_BYEDPI"
        const val ACTION_RESTART_TGWS = "ru.mwar.extendedroutes.RESTART_TGWS"
        const val ACTION_RESTART_PWDTT = "ru.mwar.extendedroutes.RESTART_PWDTT"
        const val CONFIG_FILE_NAME = "config.yaml"
        private const val CHANNEL_ID = "mw_vpn_channel"
        private const val NOTIFICATION_ID = 1001
    }
}
