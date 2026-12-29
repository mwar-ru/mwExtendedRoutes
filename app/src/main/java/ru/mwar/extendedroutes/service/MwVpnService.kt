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
import android.os.PowerManager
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
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

class MwVpnService : VpnService() {

    private var tunInterface: ParcelFileDescriptor? = null
    private val uidPackageCache = ConcurrentHashMap<Int, String>()
    private val executor = Executors.newSingleThreadExecutor()
    private val smartWatchdogExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "mw-smart-watchdog").apply { isDaemon = true }
    }
    private val sessionGen = AtomicInteger(0)
    private val smartWatchdogGen = AtomicInteger(0)
    private val smartWatchdogCancel = AtomicBoolean(false)
    private val smartWatchdogWake = java.lang.Object()
    @Volatile
    private var smartWatchdogActive = false
    @Volatile
    private var smartForceImmediateCheck = false
    @Volatile
    private var smartPendingNetworkChange = false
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
                    // При смене сети (Wi-Fi ↔ Мобильная) перепривязываем VPN к новой базовой сети и сбрасываем подвисшие сокеты,
                    // чтобы приложения не ждали таймаутов старого интерфейса.
                    runCatching { setUnderlyingNetworks(null) }
                    if (CoreBridge.isNativeLoaded()) {
                        runCatching { CoreBridge.nativeCloseAllConnections() }
                    }
                    CoreState.appendLog("INFO", "VpnService", "Смена сети ($prev → $nextTag): сброшены зависшие соединения и обновлён underlying network")
                    smartPendingNetworkChange = true
                    wakeSmartWatchdog(forceCheck = true)
                    executor.execute {
                        maybeAutoSwitchProfileOnNetwork(isWifi, nextTag)
                        if (CoreState.state.value.running && CoreState.state.value.pwdttRunning) {
                            runCatching { Thread.sleep(350) }
                            if (CoreState.state.value.running) {
                                CoreState.appendLog("INFO", "WDTT", "Смена сети ($prev → $nextTag): перезапуск активного WDTT-туннеля")
                                restartPwdttOnly()
                            }
                        }
                    }
                }
            }
        }
        networkCallback = cb
        runCatching { connectivityManager.registerDefaultNetworkCallback(cb) }
    }

    private fun maybeAutoSwitchProfileOnNetwork(isWifi: Boolean, netLabel: String) {
        val sync = ProfileStore.loadSyncConfig(this)
        if (!sync.profilesEnabled || !sync.autoSwitchByNetwork) return
        val col = ProfileStore.loadCollection(this) ?: return
        val target = ProfileStore.resolveProfileForDeviceAndNetwork(col, sync.deviceName, isWifi) ?: return
        if (target.id == sync.activeProfileId) return
        val activated = ProfileStore.activateProfile(this, target.id, saveCurrentFirst = false) ?: return
        CoreState.appendLog("INFO", "Profiles", "Сеть сменилась на $netLabel → авто-профиль «${activated.name}»")
        restartByeDpiOnly()
        reloadYaml()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val fromHomeUi = intent?.getBooleanExtra(EXTRA_FROM_HOME_UI, false) == true
        when (intent?.action) {
            ACTION_STOP -> {
                if (fromHomeUi) {
                    CoreState.clearPendingChangeFromHome(this)
                }
                val gen = sessionGen.incrementAndGet()
                executor.execute {
                    if (sessionGen.get() != gen) return@execute
                    stopEngine("Остановлен", clearPendingFromHome = fromHomeUi)
                    teardownForeground()
                }
                return START_NOT_STICKY
            }
            ACTION_RESTART -> {
                if (fromHomeUi) {
                    CoreState.clearPendingChangeFromHome(this)
                }
                val gen = sessionGen.incrementAndGet()
                startInForeground("Перезапуск mihomo + ByeDPI + WDTT...")
                executor.execute {
                    if (sessionGen.get() != gen) return@execute
                    CoreState.appendLog("INFO", "VpnService", "Полный перезапуск: остановка текущих туннелей и закрытие tun0...")
                    stopEngine("Перезапуск...", silent = false, clearPendingFromHome = fromHomeUi)
                    runCatching { Thread.sleep(450) }
                    if (sessionGen.get() != gen) return@execute
                    updateNotification("Запуск mihomo + ByeDPI + WDTT...")
                    startEngine(skipPreStop = true, expectedGen = gen, clearPendingFromHome = fromHomeUi)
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
            ACTION_SMART_WATCHDOG_CHECK -> {
                if (CoreState.state.value.running) {
                    syncSmartWatchdogForState(forceImmediate = true)
                }
                return START_STICKY
            }
            ACTION_VALIDATE_SYNCED_SMART_RULES -> {
                if (CoreState.state.value.running) {
                    smartWatchdogExecutor.execute {
                        runCatching { SmartRulesOptimizer.validatePendingSyncedRules(this) }
                    }
                }
                return START_STICKY
            }
            else -> {
                val gen = sessionGen.incrementAndGet()
                startInForeground("Запуск mihomo + ByeDPI + WDTT...")
                executor.execute {
                    if (sessionGen.get() != gen) return@execute
                    startEngine(skipPreStop = false, expectedGen = gen)
                }
                return START_STICKY
            }
        }
    }

    private fun startEngine(
        skipPreStop: Boolean = false,
        expectedGen: Int = sessionGen.get(),
        clearPendingFromHome: Boolean = false
    ) {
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
            val activeProfForWdtt = runCatching { ProfileStore.getActiveProfileIfEnabled(this) }.getOrNull()
            val effectivePwdttProfiles = PwdttPrefs.resolveEffectiveProfiles(
                this,
                PwdttPrefs.loadProfiles(this),
                activeProfForWdtt?.wdttLinkOverride.orEmpty(),
                profileLastWorkingLink = activeProfForWdtt?.wdttLastWorkingLink.orEmpty(),
                profileLastWorkingDeviceId = activeProfForWdtt?.wdttLastWorkingDeviceId.orEmpty()
            )
            val pwdttCount = pwdttManager.startAll(
                effectivePwdttProfiles,
                activeProfileIdForOverride = activeProfForWdtt?.id,
                overrideLinkForProfile = activeProfForWdtt?.wdttLinkOverride.orEmpty()
            )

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

            // Защита от IPv6-утечек и 15–30с задержек Happy Eyeballs: если в конфиге ipv6: false,
            // перехватываем глобальный IPv6 в TUN (с сохранением локального LAN при включённом LAN bypass),
            // чтобы приложения сразу переходили на IPv4 вместо попыток обхода VPN по IPv6.
            val ipv6InterceptActive = uiState.ipv6InterceptEnabled && !isYamlIpv6Enabled(runtimeYaml)
            if (ipv6InterceptActive) {
                runCatching { builder.addAddress("fdfe:dcba:9876::1", 126) }
                if (uiState.lanBypassEnabled) {
                    runCatching { builder.addRoute("2000::", 3) }
                } else {
                    runCatching { builder.addRoute("::", 0) }
                }
            }

            // На уровне Android VpnService.Builder полностью изолируем DIRECT-приложения (и белый список в режиме Приложения):
            // 1) Режим «Только выбранные приложения» (Белый список): через addAllowedApplication в tun0 идут ТОЛЬКО не-DIRECT приложения;
            //    наше приложение и все DIRECT-приложения автоматически идут напрямую в обход VPN.
            // 2) Все остальные режимы (Rules, Global, Приложения ЧС, Direct): через addDisallowedApplication исключаем наше приложение
            //    и ВСЕ приложения с активным правилом DIRECT (плюс ЧС-исключения) — они вообще не попадают в mihomo и правила!
            val directPkgsFromYaml = extractActiveDirectProcessApps(rawYaml).toSet()
            var osBypassSummary = "self"
            if (uiState.routingMode == RoutingMode.APPS_ONLY && !uiState.appsOnlyBlacklist) {
                val allowedNonDirect = extractActiveNonDirectProcessApps(rawYaml)
                    .filter { it.isNotBlank() && it != packageName && it !in directPkgsFromYaml }
                    .distinct()
                if (allowedNonDirect.isNotEmpty()) {
                    var addedCount = 0
                    allowedNonDirect.forEach { pkg ->
                        if (runCatching { builder.addAllowedApplication(pkg) }.isSuccess) {
                            addedCount++
                        }
                    }
                    osBypassSummary = "whitelist-TUN ($addedCount прил.)"
                } else {
                    runCatching { builder.addDisallowedApplication(packageName) }
                    directPkgsFromYaml.forEach { pkg ->
                        if (pkg.isNotBlank() && pkg != packageName) {
                            runCatching { builder.addDisallowedApplication(pkg) }
                        }
                    }
                    osBypassSummary = "whitelist-empty (DIRECT)"
                }
            } else {
                runCatching { builder.addDisallowedApplication(packageName) }
                val disallowed = LinkedHashSet<String>()
                disallowed.addAll(directPkgsFromYaml)
                if (uiState.routingMode == RoutingMode.APPS_ONLY && uiState.appsOnlyBlacklist) {
                    disallowed.addAll(uiState.appsOnlyBlacklistPackages)
                }
                disallowed.remove(packageName)
                var excludedOk = 0
                disallowed.forEach { pkg ->
                    if (pkg.isNotBlank() && runCatching { builder.addDisallowedApplication(pkg) }.isSuccess) {
                        excludedOk++
                    }
                }
                osBypassSummary = if (excludedOk > 0) "OS-bypass DIRECT: $excludedOk прил." else "self"
            }

            val pfd = builder.establish() ?: error("VpnService.Builder.establish() вернул null")
            tunInterface = pfd
            // Явно привязываем VpnService к актуальной системной сети (Wi-Fi/LTE), исключая залипание старого маршрута
            runCatching { setUnderlyingNetworks(null) }

            val coreTunFd = ParcelFileDescriptor.dup(pfd.fileDescriptor).detachFd()

            CoreState.setCoreInfo(CoreBridge.nativeGetCoreInfo())
            val lanTag = if (uiState.lanBypassEnabled) "LAN bypass ON" else "LAN bypass OFF"
            val ipv6Tag = if (ipv6InterceptActive) "IPv6-guard ON" else "IPv6-guard OFF"
            CoreState.appendLog("INFO", "VpnService", "tun0 создан (fd=$coreTunFd, $lanTag, $ipv6Tag, $osBypassSummary, режим: $modeLabel)")

            // При ошибке парсинга Go сам закрывает coreTunFd (syscall.Close),
            // а здесь мы закрываем tunInterface и полностью завершаем foreground-сервис,
            // чтобы значок VPN (ключик) в статус-баре Android сразу исчезал.
            val err = CoreBridge.nativeStartCore(coreTunFd, filesDir.absolutePath, runtimeYaml)
            if (err.isNotEmpty()) {
                val diag = ru.mwar.extendedroutes.ui.YamlValidatorAndSimulator.explainMihomoConfigError(err, rawYaml, runtimeYaml)
                CoreState.appendLog("ERROR", "mihomo", "Ошибка запуска: ${diag.userMessage} [raw: $err]")
                CoreState.reportErrorBanner("mihomo", diag.userMessage, configLine = diag.primaryLine)
                stopEngine("Ошибка YAML / ядра")
                teardownForeground()
                return
            }

            if (clearPendingFromHome || CoreState.state.value.pendingChange?.requiresRestart == true) {
                CoreState.clearPendingChangeFromHome(this)
            } else {
                CoreState.setConfigNeedsRestart(false)
            }
            CoreState.captureSessionBaseline(
                ru.mwar.extendedroutes.data.ConfigHistoryManager.loadOrMigrate(filesDir).parts,
                clearPendingNotice = clearPendingFromHome
            )
            CoreState.setRunning(true, "Активен · $modeLabel · tun0")
            CoreState.appendLog("INFO", "VpnService", "Ядро mihomo успешно запущено ($modeLabel)")
            updateNotification(buildActiveNotificationText(modeLabel, byeDpiOk, pwdttCount > 0, tgWsOk))
            requestTileSync()
            syncSmartWatchdogForState(forceImmediate = true)
            if (LocalSmartRuleOverrides.getPendingValidation(this).isNotEmpty()) {
                smartWatchdogExecutor.execute {
                    runCatching {
                        Thread.sleep(2_200L)
                        SmartRulesOptimizer.validatePendingSyncedRules(this)
                    }
                }
            }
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
        if (pwdttActive) extras.add("WDTT")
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
        syncSmartWatchdogForState(forceImmediate = false)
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
        val activeProfForWdtt = runCatching { ProfileStore.getActiveProfileIfEnabled(this) }.getOrNull()
        val profiles = PwdttPrefs.resolveEffectiveProfiles(
            this,
            PwdttPrefs.loadProfiles(this),
            activeProfForWdtt?.wdttLinkOverride.orEmpty(),
            profileLastWorkingLink = activeProfForWdtt?.wdttLastWorkingLink.orEmpty(),
            profileLastWorkingDeviceId = activeProfForWdtt?.wdttLastWorkingDeviceId.orEmpty()
        )
        if (!CoreState.state.value.running) {
            val status = when {
                profiles.isEmpty() -> "Не настроен"
                profiles.none { it.enabled } -> "Отключён"
                else -> "Ожидает запуска VPN (${profiles.count { it.enabled }})"
            }
            CoreState.setPwdttState(false, status)
            return
        }
        val started = pwdttManager.startAll(
            profiles,
            activeProfileIdForOverride = activeProfForWdtt?.id,
            overrideLinkForProfile = activeProfForWdtt?.wdttLinkOverride.orEmpty()
        )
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
                val diag = ru.mwar.extendedroutes.ui.YamlValidatorAndSimulator.explainMihomoConfigError(err, rawYaml, runtimeYaml)
                CoreState.appendLog("ERROR", "mihomo", "ReloadYaml ошибка: ${diag.userMessage} [raw: $err]")
                CoreState.reportErrorBanner("mihomo", diag.userMessage, configLine = diag.primaryLine)
            } else {
                runCatching { CoreBridge.nativeCloseAllConnections() }
                CoreState.setConfigNeedsRestart(false)
                val modeLabel = uiState.routingMode.label
                CoreState.setRunning(true, "Активен · $modeLabel · tun0")
                updateNotification(buildActiveNotificationText(modeLabel, uiState.byeDpiRunning, uiState.pwdttRunning, uiState.tgWsRunning))
                CoreState.appendLog("INFO", "mihomo", "Конфигурация применена на горячую ($modeLabel, активные соединения сброшены)")
                syncSmartWatchdogForState(forceImmediate = true)
            }
        } catch (t: Throwable) {
            val errText = t.message?.takeIf { it.isNotBlank() } ?: t.javaClass.simpleName
            CoreState.appendLog("ERROR", "mihomo", "ReloadYaml сбой: $errText")
            CoreState.reportErrorBanner("mihomo", errText)
        }
    }

    private fun isYamlIpv6Enabled(yaml: String): Boolean {
        for (line in yaml.replace("\r\n", "\n").lines()) {
            if (line.isEmpty() || line[0] == ' ' || line[0] == '\t') continue
            val t = line.substringBefore("#").trim()
            if (t.startsWith("ipv6:", ignoreCase = true)) {
                val value = t.substringAfter(":").trim().lowercase(Locale.US)
                return value == "true" || value == "yes" || value == "1"
            }
        }
        return false
    }

    private fun stopEngine(
        finalStatus: String = "Остановлен",
        silent: Boolean = false,
        clearPendingFromHome: Boolean = false
    ) {
        stopSmartWatchdog()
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
            if (clearPendingFromHome) {
                CoreState.clearPendingChangeFromHome(this)
            }
            CoreState.clearSessionBaseline(clearPendingNotice = clearPendingFromHome)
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
            if (!parsed.enabled || parsed.ruleType != "PROCESS-NAME" || parsed.value.isBlank()) continue
            val hops = ProxyLinkParser.parseTargetWithMode(parsed.target).second
            val firstTarget = hops.firstOrNull().orEmpty()
            if (firstTarget.isNotEmpty() &&
                !(hops.size == 1 && (firstTarget.equals("DIRECT", ignoreCase = true) || firstTarget.equals("REJECT", ignoreCase = true)))
            ) {
                result.add(parsed.value)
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
                val hops = ProxyLinkParser.parseTargetWithMode(parsed.target).second
                val singleDirectOrReject = hops.size == 1 && (hops.first().equals("DIRECT", ignoreCase = true) || hops.first().equals("REJECT", ignoreCase = true))
                if (hops.isNotEmpty() && !singleDirectOrReject) {
                    if (seenPkgs.add(parsed.value)) {
                        result.add("PROCESS-NAME,${parsed.value},${parsed.target.trim()}")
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
                val hops = ProxyLinkParser.parseTargetWithMode(parsed.target).second
                if (hops.size == 1 && hops.first().equals("DIRECT", ignoreCase = true)) {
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
        val activeProf = runCatching { ProfileStore.getActiveProfileIfEnabled(this) }.getOrNull()
        val effectiveMode = activeProf?.routingModeOverride?.takeIf { it.isNotBlank() }
            ?.let { RoutingMode.fromKey(it) } ?: mode
        val effectiveDnsMode = activeProf?.dnsModeOverride?.takeIf { it.isNotBlank() }
            ?.let { ru.mwar.extendedroutes.data.DnsEnhancedMode.fromKey(it) } ?: CoreState.state.value.dnsEnhancedMode
        val effectiveGlobalGroup = activeProf?.globalProxyOverride?.takeIf { it.isNotBlank() } ?: globalGroup

        val dnsAdjustedYaml = applyDnsEnhancedModeToYaml(rawYaml, effectiveDnsMode)
        val tgPreparedYaml = TgWsManager.ensureInjectedInRuntimeYaml(dnsAdjustedYaml, TgWsPrefs.load(this))
        val (proxyPatchedYaml, profileProxyOverrideCount) = if (activeProf != null && activeProf.overrideProxiesYaml.isNotBlank()) {
            ProxyLinkParser.mergeProfileProxyOverrides(tgPreparedYaml, activeProf.overrideProxiesYaml)
        } else {
            tgPreparedYaml to 0
        }
        if (profileProxyOverrideCount > 0) {
            CoreState.appendLog("INFO", "Profile", "Применены переопределения прокси профиля «${activeProf?.name.orEmpty()}»: $profileProxyOverrideCount")
        }
        val (preparedYaml, profileRuleOverrideCount) = if (activeProf != null && activeProf.overrideRulesYaml.isNotBlank()) {
            ProxyLinkParser.mergeProfileOverrideRules(proxyPatchedYaml, activeProf.overrideRulesYaml)
        } else {
            proxyPatchedYaml to 0
        }
        if (profileRuleOverrideCount > 0) {
            CoreState.appendLog("INFO", "Profile", "Применены локальные правила профиля «${activeProf?.name.orEmpty()}»: $profileRuleOverrideCount (приоритет выше глобальных)")
        }
        val (candidateYaml, label) = when (effectiveMode) {
            RoutingMode.RULE -> {
                val (localOverriddenYaml, localOverrideCount) = LocalSmartRuleOverrides.applyLocalOverridesToYaml(this, preparedYaml)
                if (localOverrideCount > 0) {
                    CoreState.appendLog("INFO", "SmartRules-Local", "Применены локальные подмены умных доменов: $localOverrideCount")
                }
                replaceOrPrependTopLevelMode(localOverriddenYaml, "rule") to "Rules"
            }
            RoutingMode.DIRECT -> {
                val baseDirect = replaceOrPrependTopLevelMode(preparedYaml, "direct")
                replaceTopLevelRulesSection(baseDirect, listOf("MATCH,DIRECT")) to "Direct"
            }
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
                    val (parsedAppsMode, parsedAppsHops) = ProxyLinkParser.parseTargetWithMode(ui.appsOnlyProxyTarget)
                    val validHops = parsedAppsHops.filter { hop ->
                        hop.isNotEmpty() && (hop in activeGroups || hop in activeProxyNames || hop.equals("DIRECT", ignoreCase = true))
                    }
                    val targetExpr = when {
                        validHops.isNotEmpty() -> ProxyLinkParser.formatTargetWithMode(validHops, parsedAppsMode)
                        effectiveGlobalGroup.isNotBlank() && effectiveGlobalGroup in activeGroups -> effectiveGlobalGroup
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
                    hop.equals("DIRECT", ignoreCase = true) || hop in activeGroups || hop in activeProxyNames
                }
                val byeDpiEnabledNow = ByeDpiPrefs.load(this).enabled
                val tgWsEnabledNow = TgWsPrefs.load(this).enabled
                val rawChosen = effectiveGlobalGroup.takeIf {
                    it.isNotBlank() && (it.equals("DIRECT", ignoreCase = true) || it in activeGroups || it in activeProxyNames)
                }
                    ?: validChain.firstOrNull()
                    ?: activeGroups.firstOrNull()
                    ?: activeProxyNames.firstOrNull()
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

        val uiForQuic = CoreState.state.value
        val quicInjectedYaml = if (effectiveMode == RoutingMode.DIRECT) {
            candidateYaml
        } else {
            ProxyLinkParser.injectManagedQuicRules(
                yaml = candidateYaml,
                modeKey = uiForQuic.quicBlockMode.key,
                domains = uiForQuic.quicBlockDomains,
                excludes = uiForQuic.quicExcludeDomains
            )
        }

        val (preSanitizedYaml, preReplacedTargets) = ProxyLinkParser.sanitizeUnknownTargetsToDirect(quicInjectedYaml)
        val priorityMode = uiForQuic.multiProxyMode == ru.mwar.extendedroutes.data.MultiProxyMode.PRIORITY
        val byeDpiDisabledNow = !ByeDpiPrefs.load(this).enabled
        val expanded = ProxyLinkParser.expandProxyChainsInRuntimeYaml(
            fullYaml = preSanitizedYaml,
            priorityMode = priorityMode,
            byeDpiDisabled = byeDpiDisabledNow
        )
        expanded.warnings.forEach { warn ->
            CoreState.appendLog("WARN", "Chain", warn)
        }
        val err = expanded.errorMessage
        if (!err.isNullOrBlank()) {
            val diag = ru.mwar.extendedroutes.ui.YamlValidatorAndSimulator.explainMihomoConfigError(err, rawYaml, preSanitizedYaml)
            CoreState.appendLog("ERROR", "Chain", "${diag.userMessage} [raw: $err]")
            CoreState.reportErrorBanner(if (priorityMode) "Приоритет прокси" else "Цепочка прокси", diag.userMessage, configLine = diag.primaryLine)
            throw IllegalStateException(diag.userMessage)
        }
        if (expanded.expandedChainsCount > 0) {
            val modeInfo = if (priorityMode) "приоритетных групп (fallback)" else "цепочек прокси (dialer-proxy)"
            CoreState.appendLog("INFO", "Chain", "Развёрнуто $modeInfo: ${expanded.expandedChainsCount}")
        }
        val (finalYaml, postReplacedTargets) = ProxyLinkParser.sanitizeUnknownTargetsToDirect(
            fullYaml = expanded.yaml,
            stripUnexpandedModePrefixes = true
        )
        val allReplaced = (preReplacedTargets + postReplacedTargets).distinct()
        if (allReplaced.isNotEmpty()) {
            CoreState.appendLog(
                "WARN",
                "Config",
                "Несуществующие прокси/группы (${allReplaced.joinToString(", ")}) автоматически перенаправлены на DIRECT"
            )
        }
        return finalYaml to label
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
        stopSmartWatchdog()
        networkCallback?.let { cb -> runCatching { connectivityManager.unregisterNetworkCallback(cb) } }
        networkCallback = null
        executor.execute { stopEngine("Остановлен", silent = true) }
        executor.shutdown()
        smartWatchdogExecutor.shutdownNow()
        super.onDestroy()
    }

    // ==================== УНИВЕРСАЛЬНЫЙ УМНЫЙ АВТОПОДБОР И САМОВОССТАНОВЛЕНИЕ BYEDPI (ВСЕ РЕЖИМЫ) ====================

    private fun isByeDpiReferencedInYaml(rawYaml: String, ui: ru.mwar.extendedroutes.data.CoreUiState): Boolean {
        if (rawYaml.isBlank()) return false
        return when (ui.routingMode) {
            RoutingMode.DIRECT -> false
            RoutingMode.GLOBAL -> {
                val g = ui.globalProxyGroup.trim()
                val chainHasBye = ui.globalProxyChain.any { it.contains("ByeDPI", ignoreCase = true) }
                if (g.isEmpty() || g.contains("ByeDPI", ignoreCase = true) || chainHasBye) return true
                // Проверяем, входит ли ByeDPI внутрь выбранной группы
                val groups = ProxyLinkParser.extractProxyGroupsDetailed(rawYaml).filter { it.enabled }
                groups.any { grp ->
                    (grp.name.equals(g, ignoreCase = true) || ui.globalProxyChain.any { it.equals(grp.name, ignoreCase = true) }) &&
                        grp.members.any { it.contains("ByeDPI", ignoreCase = true) }
                }
            }
            RoutingMode.APPS_ONLY -> {
                val groups = ProxyLinkParser.extractProxyGroupsDetailed(rawYaml).filter { it.enabled }
                val byeGroups = groups.filter { grp ->
                    grp.name.contains("ByeDPI", ignoreCase = true) || grp.members.any { it.contains("ByeDPI", ignoreCase = true) }
                }.map { it.name.lowercase(java.util.Locale.US) }.toSet()
                if (ui.appsOnlyBlacklist) {
                    val hops = ui.appsOnlyProxyTarget.split(",").map { it.trim() }.filter { it.isNotEmpty() }
                    hops.any { it.contains("ByeDPI", ignoreCase = true) || it.lowercase(java.util.Locale.US) in byeGroups }
                } else {
                    extractActiveNonDirectProcessRuleLines(rawYaml).any { line ->
                        val target = line.substringAfterLast(",", "").trim()
                        target.contains("ByeDPI", ignoreCase = true) || target.lowercase(java.util.Locale.US) in byeGroups
                    }
                }
            }
            RoutingMode.RULE -> {
                val activeProxies = ProxyLinkParser.extractProxiesFromYaml(rawYaml).filter { it.enabled }
                if (activeProxies.none { it.name.contains("ByeDPI", ignoreCase = true) }) return false
                val groups = ProxyLinkParser.extractProxyGroupsDetailed(rawYaml).filter { it.enabled }
                val byeGroupNames = groups.filter { grp ->
                    grp.name.contains("ByeDPI", ignoreCase = true) || grp.members.any { it.contains("ByeDPI", ignoreCase = true) }
                }.map { it.name.lowercase(java.util.Locale.US) }.toSet()
                var inRules = false
                for (line in rawYaml.replace("\r\n", "\n").lines()) {
                    val t = line.trim()
                    if (line.isNotEmpty() && line[0] != ' ' && line[0] != '\t' && !t.startsWith("#") && t.contains(":")) {
                        inRules = t.startsWith("rules:")
                        continue
                    }
                    if (!inRules || t.isEmpty() || t.startsWith("#") || !t.startsWith("-")) continue
                    val rawRule = t.removePrefix("-").substringBefore("#").trim()
                    if (rawRule.contains("ByeDPI", ignoreCase = true)) return true
                    val low = rawRule.lowercase(java.util.Locale.US)
                    if (byeGroupNames.any { g -> low.contains(",$g") || low.endsWith(",$g") }) return true
                }
                false
            }
        }
    }

    private fun isSmartByeDpiEligible(): Boolean {
        val ui = CoreState.state.value
        if (!ui.running) return false
        if (ui.routingMode == RoutingMode.DIRECT) return false
        if (!ByeDpiPrefs.load(this).enabled) return false
        val needsFirstRunAutoScan = !ByeDpiPrefs.loadSmartAutoTested(this) &&
            ByeDpiPrefs.loadStrategyHistory(this).records.isEmpty()
        if (!ByeDpiPrefs.loadSmartModeEnabled(this) && !needsFirstRunAutoScan) return false
        val rawYaml = runCatching { ensureConfigFile().readText() }.getOrDefault("")
        return needsFirstRunAutoScan || isByeDpiReferencedInYaml(rawYaml, ui)
    }

    private fun isDeviceScreenInteractive(): Boolean {
        return runCatching {
            val pm = getSystemService(PowerManager::class.java)
            pm?.isInteractive ?: true
        }.getOrDefault(true)
    }

    private fun hasPhysicalInternet(): Boolean {
        return runCatching {
            val all = connectivityManager.allNetworks
            for (net in all) {
                val caps = connectivityManager.getNetworkCapabilities(net) ?: continue
                if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) continue
                if (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) {
                    return@runCatching true
                }
            }
            val active = connectivityManager.activeNetwork
            val activeCaps = active?.let { connectivityManager.getNetworkCapabilities(it) }
            activeCaps != null && activeCaps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        }.getOrDefault(true)
    }

    private fun wakeSmartWatchdog(forceCheck: Boolean = false) {
        if (forceCheck) smartForceImmediateCheck = true
        synchronized(smartWatchdogWake) {
            smartWatchdogWake.notifyAll()
        }
    }

    private fun sleepSmartWatchdog(gen: Int, durationMs: Long) {
        val deadline = System.currentTimeMillis() + durationMs
        synchronized(smartWatchdogWake) {
            while (smartWatchdogGen.get() == gen && !smartWatchdogCancel.get() && !smartForceImmediateCheck) {
                val rem = deadline - System.currentTimeMillis()
                if (rem <= 0L) break
                runCatching { smartWatchdogWake.wait(rem.coerceAtMost(60_000L)) }
            }
        }
    }

    private fun stopSmartWatchdog() {
        smartWatchdogGen.incrementAndGet()
        smartWatchdogCancel.set(true)
        smartWatchdogActive = false
        smartForceImmediateCheck = false
        smartPendingNetworkChange = false
        wakeSmartWatchdog(forceCheck = false)
        CoreState.setByeDpiSmartState(false, "")
    }

    private fun syncSmartWatchdogForState(forceImmediate: Boolean) {
        if (!isSmartByeDpiEligible()) {
            stopSmartWatchdog()
            return
        }
        if (smartWatchdogActive) {
            wakeSmartWatchdog(forceCheck = forceImmediate)
            return
        }
        val gen = smartWatchdogGen.incrementAndGet()
        smartWatchdogCancel.set(false)
        smartWatchdogActive = true
        smartForceImmediateCheck = forceImmediate
        runCatching {
            smartWatchdogExecutor.execute {
                try {
                    runSmartWatchdogLoop(gen)
                } finally {
                    if (smartWatchdogGen.get() == gen) {
                        smartWatchdogActive = false
                    }
                }
            }
        }
    }

    private fun applySmartStrategyLive(
        title: String,
        resolvedArgs: String,
        sni: String,
        recordRecent: Boolean,
        logNote: String
    ): Boolean {
        val cleanSni = sni.trim().ifEmpty { ByeDpiSettings.DEFAULT_FAKE_SNI }
        val cleanArgs = ByeDpiSettings.applySniToArgs(
            rawArgs = resolvedArgs.trim().ifEmpty { ByeDpiSettings.DEFAULT_ARGS },
            sni = cleanSni,
            injectIfMissing = false
        )
        val nextSettings = ByeDpiSettings(enabled = true, args = cleanArgs, selectedSni = cleanSni)
        ByeDpiPrefs.save(this, nextSettings)
        if (recordRecent) {
            ByeDpiPrefs.recordRecentPreset(this, title, cleanArgs)
        }
        val ok = byeDpiManager.start(nextSettings)
        CoreState.bumpByeDpiStrategyRevision()
        val ui = CoreState.state.value
        if (ui.running) {
            updateNotification(buildActiveNotificationText(ui.routingMode.label, ok, ui.pwdttRunning, ui.tgWsRunning))
        }
        if (logNote.isNotBlank()) {
            CoreState.appendLog("INFO", "ByeDPI-Smart", logNote)
        }
        return ok
    }

    private fun probeCurrentStrategyResult(
        curSettings: ByeDpiSettings,
        priorityGroups: List<List<String>>
    ): ByeDpiStrategyTestResult {
        val flatTargets = priorityGroups.flatten().distinct().ifEmpty { ByeDpiSettings.DEFAULT_SMART_TARGETS }
        val checks = ByeDpiTester.probeTargetsThroughRunningProxy(flatTargets)
        val okChecks = checks.filter { it.ok }
        val avgLat = if (okChecks.isNotEmpty()) okChecks.sumOf { it.latencyMs } / okChecks.size else 0L
        val scorePct = if (checks.isNotEmpty()) ((okChecks.size * 100.0) / checks.size).toInt() else 0
        return ByeDpiStrategyTestResult(
            title = "Текущая стратегия",
            args = curSettings.args,
            resolvedArgs = curSettings.args,
            sni = curSettings.selectedSni,
            successCount = okChecks.size,
            totalCount = checks.size.coerceAtLeast(1),
            scorePercent = scorePct,
            avgLatencyMs = avgLat,
            siteResults = checks,
            usesSni = ByeDpiSettings.usesFakeSni(curSettings.args),
            speedTest = null
        )
    }

    private fun formatTierProgress(res: ByeDpiStrategyTestResult, priorityGroups: List<List<String>>): String {
        if (priorityGroups.isEmpty()) return "${res.successCount}/${res.totalCount}"
        return priorityGroups.mapIndexed { idx, tier ->
            val h = res.targetHitsCount(tier)
            "П${idx + 1}:$h/${tier.size}"
        }.joinToString(" ")
    }

    private fun runSmartWatchdogLoop(gen: Int) {
        sleepSmartWatchdog(gen, 1_500L)
        smartForceImmediateCheck = false

        while (smartWatchdogGen.get() == gen && !smartWatchdogCancel.get()) {
            if (!isSmartByeDpiEligible()) {
                CoreState.setByeDpiSmartState(false, "")
                return
            }
            if (CoreState.uiByeDpiTestRunning) {
                sleepSmartWatchdog(gen, 2_500L)
                continue
            }
            if (!hasPhysicalInternet()) {
                CoreState.setByeDpiSmartState(false, "Ожидание подключения к сети...")
                sleepSmartWatchdog(gen, 8_000L)
                smartForceImmediateCheck = false
                continue
            }

            val priorityGroups = ByeDpiPrefs.loadSmartPriorityGroups(this)
            val flatTargets = priorityGroups.flatten().distinct().ifEmpty { ByeDpiSettings.DEFAULT_SMART_TARGETS }
            val autoTested = ByeDpiPrefs.loadSmartAutoTested(this)
            val historyData = ByeDpiPrefs.loadStrategyHistory(this)
            val nowMs = System.currentTimeMillis()
            val networkChanged = smartPendingNetworkChange
            smartPendingNetworkChange = false

            // 1) Первичный автоподбор при самом первом запуске (если ещё ни разу не сканировалось)
            if (!autoTested && (historyData.lastAutoFullScanMs == 0L || nowMs - historyData.lastAutoFullScanMs >= SMART_FULL_RESCAN_COOLDOWN_MS)) {
                ByeDpiPrefs.updateWatchdogTimestamps(this, lastAutoFullScanMs = nowMs, lastMiniScanMs = nowMs)
                CoreState.appendLog("INFO", "ByeDPI-Smart", "Первичный умный подбор стратегии (цели: ${flatTargets.joinToString(", ")})...")
                runBackgroundSmartScan(
                    gen = gen,
                    priorityGroups = priorityGroups,
                    reason = "Автоподбор",
                    allowFallbackSniPass = true
                )
                smartForceImmediateCheck = false
                if (!ByeDpiPrefs.loadSmartModeEnabled(this)) return
                sleepSmartWatchdog(gen, SMART_HEALTH_CHECK_INTERVAL_MS)
                continue
            }

            // Энергосбережение: при погашенном экране пропускаем плановые сетевые проверки, если не было смены сети
            if (!isDeviceScreenInteractive() && !networkChanged && !smartForceImmediateCheck) {
                sleepSmartWatchdog(gen, SMART_HEALTH_CHECK_INTERVAL_MS)
                continue
            }

            // 2) Гарантируем, что локальный ByeDPI :10809 запущен
            if (!CoreState.state.value.byeDpiRunning || !ByeDpiManager.probePortStatic(ByeDpiSettings.LISTEN_HOST, ByeDpiSettings.LISTEN_PORT)) {
                val cur = ByeDpiPrefs.load(this)
                if (cur.enabled) {
                    CoreState.appendLog("WARN", "ByeDPI-Smart", "Локальный ByeDPI :10809 не отвечает — перезапуск...")
                    byeDpiManager.start(cur)
                    sleepSmartWatchdog(gen, 600L)
                }
            }

            // 3) Проверка текущей стратегии по приоритетным целям
            val curSettings = ByeDpiPrefs.load(this)
            val currentProbe = probeCurrentStrategyResult(curSettings, priorityGroups)
            if (smartWatchdogGen.get() != gen || smartWatchdogCancel.get() || !isSmartByeDpiEligible()) return

            val reachedAll = currentProbe.reachedAllTiers(priorityGroups)
            val tier1 = priorityGroups.firstOrNull().orEmpty()
            val reachedTier1 = tier1.isNotEmpty() && currentProbe.targetHitsCount(tier1) >= tier1.size
            val tierLabel = formatTierProgress(currentProbe, priorityGroups)
            val avgMs = currentProbe.priorityAvgLatencyMs(priorityGroups)
            val msDisp = if (avgMs in 1L until Long.MAX_VALUE) "${avgMs} мс" else "—"

            // 4) При смене сети ИЛИ каждые 30 минут — мини-сканирование по Топ-20 с авто-остановкой на первой лучшей стратегии
            val miniScanDue = (nowMs - historyData.lastMiniScanMs) >= SMART_MINI_SCAN_INTERVAL_MS
            val needsImmediateFailover = !reachedTier1 || currentProbe.successCount == 0

            if (!needsImmediateFailover && reachedAll && !networkChanged && !miniScanDue) {
                CoreState.setByeDpiSmartState(
                    autoRunning = false,
                    status = "✓ Умный контроль: $tierLabel · $msDisp"
                )
                smartForceImmediateCheck = false
                sleepSmartWatchdog(gen, SMART_HEALTH_CHECK_INTERVAL_MS)
                continue
            }

            // Если это плановый 30-минутный мини-прогон при частично достигнутых целях (или смене сети)
            if (!needsImmediateFailover && (miniScanDue || networkChanged)) {
                ByeDpiPrefs.updateWatchdogTimestamps(this, lastMiniScanMs = System.currentTimeMillis())
                if (!reachedAll || networkChanged) {
                    val reasonTag = if (networkChanged) "Смена сети · Топ-20" else "Плановая проверка Топ-20 (30м)"
                    CoreState.appendLog("INFO", "ByeDPI-Smart", "$reasonTag: текущая $tierLabel ($msDisp) — ищем лучше среди Топ-20...")
                    tryTop20AlternativeStrategies(
                        gen = gen,
                        priorityGroups = priorityGroups,
                        currentBest = currentProbe,
                        origSettings = curSettings,
                        stopOnFirstBetter = true,
                        reasonTag = reasonTag
                    )
                } else {
                    CoreState.setByeDpiSmartState(
                        autoRunning = false,
                        status = "✓ Умный контроль: $tierLabel · $msDisp"
                    )
                }
                smartForceImmediateCheck = false
                sleepSmartWatchdog(gen, SMART_HEALTH_CHECK_INTERVAL_MS)
                continue
            }

            // 5) Проблема подключения (Приоритет #1 не достигнут / сбой) — подтверждающая проверка через 3.5с
            CoreState.setByeDpiSmartState(
                autoRunning = true,
                status = "⚠ Проблема с целями ($tierLabel) · повторная проверка..."
            )
            sleepSmartWatchdog(gen, 3_500L)
            smartForceImmediateCheck = false
            if (smartWatchdogGen.get() != gen || smartWatchdogCancel.get() || !isSmartByeDpiEligible()) return
            if (CoreState.uiByeDpiTestRunning || !hasPhysicalInternet()) continue

            val confirmProbe = probeCurrentStrategyResult(ByeDpiPrefs.load(this), priorityGroups)
            val confirmAll = confirmProbe.reachedAllTiers(priorityGroups)
            val confirmTier1 = tier1.isNotEmpty() && confirmProbe.targetHitsCount(tier1) >= tier1.size
            if (confirmAll || (confirmTier1 && !networkChanged && !miniScanDue)) {
                val cMs = confirmProbe.priorityAvgLatencyMs(priorityGroups)
                val cMsDisp = if (cMs in 1L until Long.MAX_VALUE) "${cMs} мс" else "—"
                CoreState.setByeDpiSmartState(
                    autoRunning = false,
                    status = "✓ Умный контроль: ${formatTierProgress(confirmProbe, priorityGroups)} · $cMsDisp"
                )
                sleepSmartWatchdog(gen, SMART_HEALTH_CHECK_INTERVAL_MS)
                continue
            }

            // 6) Проблема подтверждена: принудительно пробегаемся по Топ-20 прошлых лучших стратегий
            val origSettings = ByeDpiPrefs.load(this)
            CoreState.appendLog(
                "WARN",
                "ByeDPI-Smart",
                "Цели недоступны (${formatTierProgress(confirmProbe, priorityGroups)}) — принудительный подбор среди Топ-20..."
            )
            ByeDpiPrefs.updateWatchdogTimestamps(this, lastMiniScanMs = System.currentTimeMillis())
            val top20FullMatch = tryTop20AlternativeStrategies(
                gen = gen,
                priorityGroups = priorityGroups,
                currentBest = confirmProbe,
                origSettings = origSettings,
                stopOnFirstBetter = false,
                reasonTag = if (networkChanged) "Смена сети · Топ-20" else "Авто-подбор Топ-20"
            )
            if (top20FullMatch) {
                smartForceImmediateCheck = false
                sleepSmartWatchdog(gen, SMART_HEALTH_CHECK_INTERVAL_MS)
                continue
            }

            if (smartWatchdogGen.get() != gen || smartWatchdogCancel.get() || !isSmartByeDpiEligible()) return
            if (CoreState.uiByeDpiTestRunning || !hasPhysicalInternet()) continue

            // 7) Если ни одна из Топ-20 не достигла всех целей — полный обход (кроме ЧС),
            //    но НЕ ЧАЩЕ 1 раза в 8 часов (при смене сети разрешён внеочередной, но не чаще 1 раза в час!)
            val freshHist = ByeDpiPrefs.loadStrategyHistory(this)
            val checkNow = System.currentTimeMillis()
            val sinceAutoFull = checkNow - freshHist.lastAutoFullScanMs
            val sinceNetFull = checkNow - freshHist.lastNetworkFullScanMs
            val allowRegularFull = freshHist.lastAutoFullScanMs == 0L || sinceAutoFull >= SMART_FULL_RESCAN_COOLDOWN_MS
            val allowNetworkFull = networkChanged && (freshHist.lastNetworkFullScanMs == 0L || sinceNetFull >= SMART_NETWORK_RESCAN_COOLDOWN_MS)

            if (allowRegularFull || allowNetworkFull) {
                if (allowNetworkFull && !allowRegularFull) {
                    ByeDpiPrefs.updateWatchdogTimestamps(this, lastNetworkFullScanMs = checkNow, lastMiniScanMs = checkNow)
                    CoreState.appendLog("WARN", "ByeDPI-Smart", "Смена сети: Топ-20 не покрыл все цели — внеочередной полный обход (лимит 1 раз/час)...")
                } else {
                    ByeDpiPrefs.updateWatchdogTimestamps(
                        this,
                        lastAutoFullScanMs = checkNow,
                        lastNetworkFullScanMs = if (networkChanged) checkNow else null,
                        lastMiniScanMs = checkNow
                    )
                    CoreState.appendLog("WARN", "ByeDPI-Smart", "Топ-20 не покрыл все цели — полный фоновый обход (кроме ЧС, лимит 1 раз/8ч)...")
                }
                runBackgroundSmartScan(
                    gen = gen,
                    priorityGroups = priorityGroups,
                    reason = if (networkChanged) "Смена сети" else "Полный автоподбор",
                    allowFallbackSniPass = true
                )
            } else {
                val remMin = (((SMART_FULL_RESCAN_COOLDOWN_MS - sinceAutoFull).coerceAtLeast(60_000L)) / 60_000L)
                val postProbe = probeCurrentStrategyResult(ByeDpiPrefs.load(this), priorityGroups)
                CoreState.setByeDpiSmartState(
                    autoRunning = false,
                    status = "⚠ Лучшая из Топ-20: ${formatTierProgress(postProbe, priorityGroups)} · полный скан через ~${remMin}м"
                )
            }

            smartForceImmediateCheck = false
            sleepSmartWatchdog(gen, SMART_HEALTH_CHECK_INTERVAL_MS)
        }
    }

    private data class SmartCandidate(
        val title: String,
        val resolvedArgs: String,
        val sni: String,
        val normKey: String
    )

    /**
     * Пробегает до 20 лучших стратегий из истории последних 3 сканирований.
     * - stopOnFirstBetter = true (30-минутное мини-сканирование): останавливается сразу, как найдена стратегия лучше текущей.
     * - stopOnFirstBetter = false (аварийный подбор): останавливается при 100% покрытии всех целей, иначе выбирает лучшую найденную.
     * Возвращает true, если найдена стратегия, достигшая ВСЕХ целевых приоритетов.
     */
    private fun tryTop20AlternativeStrategies(
        gen: Int,
        priorityGroups: List<List<String>>,
        currentBest: ByeDpiStrategyTestResult,
        origSettings: ByeDpiSettings,
        stopOnFirstBetter: Boolean,
        reasonTag: String
    ): Boolean {
        val flatTargets = priorityGroups.flatten().distinct().ifEmpty { ByeDpiSettings.DEFAULT_SMART_TARGETS }
        val currentNorm = ByeDpiSettings.normalizeStrategyTemplate(origSettings.args)
        val currentSni = origSettings.selectedSni.trim().ifEmpty { ByeDpiSettings.DEFAULT_FAKE_SNI }

        val candidates = ArrayList<SmartCandidate>()
        val seen = HashSet<String>()
        seen.add("$currentNorm|${currentSni.lowercase(java.util.Locale.US)}")

        val history = ByeDpiPrefs.loadStrategyHistory(this)
        val top20 = ByeDpiPrefs.computeTop20Records(history, priorityGroups, 20)
        for (rec in top20) {
            val latest = rec.latestScan
            val sni = latest?.bestSni?.ifBlank { currentSni } ?: currentSni
            val args = latest?.resolvedArgs?.ifBlank { ByeDpiSettings.applySniToArgs(rec.templateArgs, sni, false) }
                ?: ByeDpiSettings.applySniToArgs(rec.templateArgs, sni, false)
            val norm = ByeDpiSettings.normalizeStrategyTemplate(args)
            if (seen.add("$norm|${sni.lowercase(java.util.Locale.US)}")) {
                candidates.add(SmartCandidate(rec.title, args, sni, norm))
            }
            if (candidates.size >= 20) break
        }

        if (candidates.size < 20) {
            val blacklistKeys = history.records.values.filter { it.blacklisted }.map { it.strategyKey }.toSet()
            val cached = ByeDpiPrefs.loadLastTestResults(this)
            val rankedCached = cached.groupedResults
                .filter { it.strategyKey !in blacklistKeys }
                .sortedWith(Comparator { a, b -> ByeDpiTester.compareSmartResults(a.bestResult, b.bestResult, priorityGroups) })
            for (grp in rankedCached) {
                val br = grp.bestResult
                if (br.successCount <= 0) continue
                val sni = br.sni.ifBlank { currentSni }
                val args = br.resolvedArgs.ifBlank { ByeDpiSettings.applySniToArgs(grp.templateArgs, sni, false) }
                val norm = ByeDpiSettings.normalizeStrategyTemplate(args)
                if (seen.add("$norm|${sni.lowercase(java.util.Locale.US)}")) {
                    candidates.add(SmartCandidate(grp.title, args, sni, norm))
                }
                if (candidates.size >= 20) break
            }
        }

        if (candidates.isEmpty()) {
            val presetPool = ByeDpiPrefs.loadCustomPresets(this) + ByeDpiSettings.PRESETS
            for (preset in presetPool.take(10)) {
                val args = ByeDpiSettings.applySniToArgs(preset.args, currentSni, false)
                val norm = ByeDpiSettings.normalizeStrategyTemplate(args)
                if (seen.add("$norm|${currentSni.lowercase(java.util.Locale.US)}")) {
                    candidates.add(SmartCandidate(preset.title, args, currentSni, norm))
                }
            }
        }

        var bestCand: SmartCandidate? = null
        var bestRes: ByeDpiStrategyTestResult = currentBest
        val recordedGroups = mutableListOf<ByeDpiStrategyGroupResult>()

        for ((idx, cand) in candidates.withIndex()) {
            if (smartWatchdogGen.get() != gen || smartWatchdogCancel.get() || !isSmartByeDpiEligible() || CoreState.uiByeDpiTestRunning) {
                break
            }
            CoreState.setByeDpiSmartState(
                autoRunning = true,
                status = "↻ $reasonTag #${idx + 1}/${candidates.size}: ${cand.title}...",
                progressDone = idx + 1,
                progressTotal = candidates.size
            )
            // Тестируем на отдельном тестовом порту без разрыва рабочего :10809, переключаем только если лучше!
            val testRes = ByeDpiTester.testSingleStrategy(
                context = this,
                title = cand.title,
                rawArgs = cand.resolvedArgs,
                sni = cand.sni,
                sites = flatTargets,
                cancelFlag = smartWatchdogCancel,
                port = ByeDpiSettings.TEST_PORT,
                usesSni = ByeDpiSettings.usesFakeSni(cand.resolvedArgs)
            )
            recordedGroups.add(
                ByeDpiStrategyGroupResult(
                    strategyKey = cand.normKey,
                    title = cand.title,
                    templateArgs = cand.normKey,
                    usesSni = testRes.usesSni,
                    bestResult = testRes,
                    sniResults = listOf(testRes)
                )
            )
            val isBetterThanBest = ByeDpiTester.compareSmartResults(testRes, bestRes, priorityGroups) < 0
            if (isBetterThanBest) {
                bestCand = cand
                bestRes = testRes
                if (stopOnFirstBetter || testRes.reachedAllTiers(priorityGroups)) {
                    applySmartStrategyLive(
                        title = cand.title,
                        resolvedArgs = cand.resolvedArgs,
                        sni = cand.sni,
                        recordRecent = true,
                        logNote = "⚡ $reasonTag: переключено на «${cand.title}» (${formatTierProgress(testRes, priorityGroups)} · ${testRes.priorityAvgLatencyMs(priorityGroups)} мс)"
                    )
                    if (recordedGroups.isNotEmpty()) {
                        ByeDpiPrefs.recordScanIntoHistory(this, recordedGroups, priorityGroups, ByeDpiScanKind.AUTO_TOP20, countsForBlacklist = false)
                    }
                    ByeDpiPrefs.saveSmartAutoTested(this, true)
                    val latMs = testRes.priorityAvgLatencyMs(priorityGroups)
                    val latDisp = if (latMs in 1L until Long.MAX_VALUE) "${latMs} мс" else "—"
                    CoreState.setByeDpiSmartState(
                        autoRunning = false,
                        status = "✓ $reasonTag: ${cand.title} (${formatTierProgress(testRes, priorityGroups)} · $latDisp)"
                    )
                    return testRes.reachedAllTiers(priorityGroups)
                }
            }
        }

        if (recordedGroups.isNotEmpty()) {
            ByeDpiPrefs.recordScanIntoHistory(this, recordedGroups, priorityGroups, ByeDpiScanKind.AUTO_TOP20, countsForBlacklist = false)
        }

        if (bestCand != null) {
            val latMs = bestRes.priorityAvgLatencyMs(priorityGroups)
            val latDisp = if (latMs in 1L until Long.MAX_VALUE) "${latMs} мс" else "—"
            applySmartStrategyLive(
                title = bestCand.title,
                resolvedArgs = bestCand.resolvedArgs,
                sni = bestCand.sni,
                recordRecent = true,
                logNote = "✓ $reasonTag: выбрана лучшая доступная «${bestCand.title}» (${formatTierProgress(bestRes, priorityGroups)} · $latDisp)"
            )
            CoreState.setByeDpiSmartState(
                autoRunning = false,
                status = "✓ Выбрана лучшая из Топ-20: ${bestCand.title} (${formatTierProgress(bestRes, priorityGroups)} · $latDisp)"
            )
            return bestRes.reachedAllTiers(priorityGroups)
        }
        return currentBest.reachedAllTiers(priorityGroups)
    }

    private fun runBackgroundSmartScan(
        gen: Int,
        priorityGroups: List<List<String>>,
        reason: String,
        allowFallbackSniPass: Boolean
    ): Boolean {
        val flatTargets = priorityGroups.flatten().distinct().ifEmpty { ByeDpiSettings.DEFAULT_SMART_TARGETS }
        val baseSites = ByeDpiPrefs.loadTestSites(this)
        val scanSites = (flatTargets + baseSites).distinct().take(14).ifEmpty { ByeDpiSettings.DEFAULT_TEST_SITES }
        val curSettings = ByeDpiPrefs.load(this)
        val fallbackSni = curSettings.selectedSni.trim().ifEmpty { ByeDpiSettings.DEFAULT_FAKE_SNI }

        val resultLock = Any()
        val collected = ArrayList<Pair<ByeDpiTestPlanItem, ByeDpiStrategyTestResult>>()
        var liveBestResult: ByeDpiStrategyTestResult? = null
        var liveBestAppliedKey = ""
        var liveBestTitle = ""

        fun executePlanPass(plan: List<ByeDpiTestPlanItem>, passLabel: String) {
            if (plan.isEmpty()) return
            CoreState.setByeDpiSmartState(
                autoRunning = true,
                status = "🧠 $passLabel: 0/${plan.size}...",
                progressDone = 0,
                progressTotal = plan.size
            )
            ByeDpiTester.runParallelPlan(
                context = this,
                plan = plan,
                sites = scanSites,
                cancelFlag = smartWatchdogCancel,
                workerCount = ByeDpiSettings.TEST_PARALLEL_WORKERS
            ) { done, total, item, res ->
                if (smartWatchdogGen.get() != gen || smartWatchdogCancel.get() || CoreState.uiByeDpiTestRunning) {
                    return@runParallelPlan
                }
                var promoted: Pair<ByeDpiStrategyGroupResult, ByeDpiStrategyTestResult>? = null
                synchronized(resultLock) {
                    collected.add(item to res)
                    val agg = ByeDpiTester.aggregateResults(collected.toList(), flatTargets, priorityGroups)
                    val topGrp = agg.first.firstOrNull()
                    if (topGrp != null) {
                        val br = topGrp.bestResult
                        val hasAnyHit = br.targetHitsCount(flatTargets) > 0 || br.successCount > 0
                        val prev = liveBestResult
                        val isBetter = hasAnyHit && (prev == null || ByeDpiTester.compareSmartResults(br, prev, priorityGroups) < 0)
                        if (isBetter && br.resolvedArgs != liveBestAppliedKey) {
                            liveBestResult = br
                            liveBestAppliedKey = br.resolvedArgs
                            liveBestTitle = topGrp.title
                            promoted = topGrp to br
                        }
                    }
                }
                val prom = promoted
                if (prom != null) {
                    val (grp, br) = prom
                    val effSni = br.sni.ifBlank { fallbackSni }
                    val tLat = br.priorityAvgLatencyMs(priorityGroups)
                    val latDisp = if (tLat in 1L until Long.MAX_VALUE) "${tLat} мс" else "${br.avgLatencyMs} мс"
                    applySmartStrategyLive(
                        title = grp.title,
                        resolvedArgs = br.resolvedArgs,
                        sni = effSni,
                        recordRecent = false,
                        logNote = "⚡ На лету ($passLabel): ${grp.title} (${formatTierProgress(br, priorityGroups)} · $latDisp)"
                    )
                }
                val bestNow = liveBestResult
                val statusText = if (bestNow != null && liveBestTitle.isNotBlank()) {
                    val tLat = bestNow.priorityAvgLatencyMs(priorityGroups)
                    val latDisp = if (tLat in 1L until Long.MAX_VALUE) "${tLat} мс" else "—"
                    "⚡ На лету: $liveBestTitle (${formatTierProgress(bestNow, priorityGroups)} · $latDisp) · $done/$total"
                } else {
                    "🧠 $passLabel: $done/$total · ${item.title}..."
                }
                CoreState.setByeDpiSmartState(
                    autoRunning = true,
                    status = statusText,
                    progressDone = done,
                    progressTotal = total
                )
            }
        }

        // Автоматический полный обход исключает стратегии из Чёрного списка
        val pass1Plan = ByeDpiTester.buildSmartPlan(this, excludeBlacklisted = true)
        executePlanPass(pass1Plan, reason)

        if (smartWatchdogGen.get() != gen || smartWatchdogCancel.get() || CoreState.uiByeDpiTestRunning) {
            CoreState.setByeDpiSmartState(false, "")
            return false
        }

        // Если на текущем SNI ни одна стратегия не пробила целевой адрес — пробуем 2 резервных SNI
        val bestHitsAfterPass1 = liveBestResult?.targetHitsCount(flatTargets) ?: 0
        if (allowFallbackSniPass && bestHitsAfterPass1 == 0 && hasPhysicalInternet()) {
            val altSnis = (ByeDpiSettings.PINNED_RECOMMENDED_SNI + ByeDpiPrefs.loadEnabledSniList(this))
                .map { it.trim().lowercase(java.util.Locale.US) }
                .filter { it.isNotEmpty() && !it.equals(fallbackSni, ignoreCase = true) }
                .distinct()
                .take(2)
            if (altSnis.isNotEmpty()) {
                CoreState.appendLog(
                    "INFO",
                    "ByeDPI-Smart",
                    "На SNI $fallbackSni цель недоступна — проверяем резервные SNI: ${altSnis.joinToString(", ")}"
                )
                val pass2Plan = ByeDpiTester.buildSmartPlan(this, overrideSnis = altSnis, excludeBlacklisted = true)
                executePlanPass(pass2Plan, "$reason (резерв SNI)")
            }
        }

        if (smartWatchdogGen.get() != gen || smartWatchdogCancel.get()) {
            CoreState.setByeDpiSmartState(false, "")
            return false
        }

        var finalSnapshot = synchronized(resultLock) {
            ByeDpiTester.aggregateResults(collected.toList(), flatTargets, priorityGroups)
        }

        // Финальный замер скорости для топ-3 лидеров (чтобы сработал выбор по скорости > 35% vs пинг!)
        val speedCandidates = finalSnapshot.first.take(3).filter { it.bestResult.successCount > 0 }
        if (speedCandidates.size >= 2 && ByeDpiPrefs.loadSpeedTestEnabled(this) && !smartWatchdogCancel.get()) {
            val speedMap = HashMap<String, ByeDpiSpeedTestResult>()
            speedCandidates.forEachIndexed { idx, grp ->
                if (smartWatchdogGen.get() != gen || smartWatchdogCancel.get() || CoreState.uiByeDpiTestRunning) return@forEachIndexed
                CoreState.setByeDpiSmartState(
                    autoRunning = true,
                    status = "🚀 Замер скорости лидера ${idx + 1}/${speedCandidates.size}: ${grp.title}...",
                    progressDone = idx + 1,
                    progressTotal = speedCandidates.size
                )
                val br = grp.bestResult
                val sp = ByeDpiTester.testStrategySpeed(
                    context = this,
                    rawArgs = br.resolvedArgs,
                    sni = br.sni.ifBlank { fallbackSni },
                    cancelFlag = smartWatchdogCancel,
                    port = ByeDpiSettings.TEST_PORT
                )
                speedMap[grp.strategyKey] = sp
            }
            if (speedMap.isNotEmpty()) {
                val updatedGroups = finalSnapshot.first.map { grp ->
                    val sp = speedMap[grp.strategyKey] ?: return@map grp
                    val updatedBest = grp.bestResult.copy(speedTest = sp)
                    val updatedRuns = grp.sniResults.map { r ->
                        if (r.resolvedArgs == updatedBest.resolvedArgs && r.sni == updatedBest.sni) updatedBest else r
                    }
                    grp.copy(bestResult = updatedBest, sniResults = updatedRuns)
                }.sortedWith(Comparator { a, b -> ByeDpiTester.compareSmartResults(a.bestResult, b.bestResult, priorityGroups) })
                finalSnapshot = updatedGroups to finalSnapshot.second
            }
        }

        if (finalSnapshot.first.isNotEmpty()) {
            ByeDpiPrefs.saveLastTestResults(this, finalSnapshot.first, finalSnapshot.second, System.currentTimeMillis())
            ByeDpiPrefs.recordScanIntoHistory(
                context = this,
                groupedResults = finalSnapshot.first,
                priorityGroups = priorityGroups,
                scanKind = ByeDpiScanKind.AUTO_FULL,
                countsForBlacklist = true
            )
        }
        if (finalSnapshot.second.isNotEmpty()) {
            ByeDpiPrefs.saveSniTestStats(this, finalSnapshot.second)
        }

        val bestGroup = finalSnapshot.first.firstOrNull()
        val bestRun = bestGroup?.bestResult
        if (bestGroup != null && bestRun != null && (bestRun.targetHitsCount(flatTargets) > 0 || bestRun.successCount > 0)) {
            val effSni = bestRun.sni.ifBlank { fallbackSni }
            val bestLat = bestRun.priorityAvgLatencyMs(priorityGroups)
            val latDisp = if (bestLat in 1L until Long.MAX_VALUE) "${bestLat} мс" else "${bestRun.avgLatencyMs} мс"
            val spdDisp = bestRun.effectiveSpeedMbps().takeIf { it > 0.0 }?.let { " · " + String.format(java.util.Locale.US, "%.1f Mbps", it) }.orEmpty()
            ByeDpiPrefs.saveSmartAutoTested(this, true)
            applySmartStrategyLive(
                title = bestGroup.title,
                resolvedArgs = bestRun.resolvedArgs,
                sni = effSni,
                recordRecent = true,
                logNote = "🧠 $reason завершён: выбрана «${bestGroup.title}» (${formatTierProgress(bestRun, priorityGroups)}$spdDisp · $latDisp · SNI: $effSni)"
            )
            CoreState.setByeDpiSmartState(
                autoRunning = false,
                status = "✓ Подобрано: ${bestGroup.title} (${formatTierProgress(bestRun, priorityGroups)}$spdDisp · $latDisp)"
            )
            val isMinimalMode = getSharedPreferences("mw_ui_prefs", android.content.Context.MODE_PRIVATE)
                .getBoolean("android_minimal_mode", false)
            if (ByeDpiPrefs.loadSmartAutoUpdateRules(this) &&
                !isMinimalMode &&
                CoreState.state.value.routingMode == RoutingMode.RULE &&
                !smartWatchdogCancel.get()
            ) {
                val passedDomains = bestRun.siteResults.filter { it.ok }.map { it.domain }
                if (passedDomains.isNotEmpty()) {
                    runCatching { Thread.sleep(350L) }
                    val opt = SmartRulesOptimizer.optimizeRulesForDomains(this, passedDomains) { st ->
                        CoreState.setByeDpiSmartState(autoRunning = true, status = st)
                    }
                    CoreState.setByeDpiSmartState(
                        autoRunning = false,
                        status = if (opt.changedDomains.isNotEmpty()) {
                            "✨ Rules обновлены (${opt.changedDomains.size}) · ${bestGroup.title}"
                        } else {
                            "✓ Подобрано: ${bestGroup.title} (${formatTierProgress(bestRun, priorityGroups)}$spdDisp · $latDisp)"
                        }
                    )
                }
            }
            return bestRun.reachedAllTiers(priorityGroups)
        }

        ByeDpiPrefs.saveSmartAutoTested(this, true)
        CoreState.bumpByeDpiStrategyRevision()
        CoreState.setByeDpiSmartState(false, "⚠ Не все цели достигнуты · следующий полный авто-скан не ранее чем через 8ч")
        return false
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
        const val ACTION_SMART_WATCHDOG_CHECK = "ru.mwar.extendedroutes.SMART_WATCHDOG_CHECK"
        const val ACTION_VALIDATE_SYNCED_SMART_RULES = "ru.mwar.extendedroutes.VALIDATE_SYNCED_SMART_RULES"
        const val EXTRA_FROM_HOME_UI = "from_home_ui"
        const val CONFIG_FILE_NAME = "config.yaml"
        private const val CHANNEL_ID = "mw_vpn_channel"
        private const val NOTIFICATION_ID = 1001
        private const val SMART_HEALTH_CHECK_INTERVAL_MS = 180_000L
        private const val SMART_MINI_SCAN_INTERVAL_MS = 30L * 60L * 1000L
        private const val SMART_FULL_RESCAN_COOLDOWN_MS = 8L * 60L * 60L * 1000L
        private const val SMART_NETWORK_RESCAN_COOLDOWN_MS = 60L * 60L * 1000L
    }
}
