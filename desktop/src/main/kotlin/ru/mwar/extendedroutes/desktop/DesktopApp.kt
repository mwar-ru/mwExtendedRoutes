@file:OptIn(ExperimentalLayoutApi::class)

package ru.mwar.extendedroutes.desktop

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.awt.event.KeyEvent as AwtKeyEvent
import java.io.File
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import javax.swing.JFileChooser
import javax.swing.filechooser.FileNameExtensionFilter

/**
 * Реестр горячих клавиш на уровне окна Compose Desktop (Window.onPreviewKeyEvent).
 * Гарантирует работу Ctrl+F / Ctrl+H / Ctrl+S / Ctrl+Z / Ctrl+Y / Esc даже когда ни одно
 * поле ввода не держит фокус (например, сразу после закрытия панели поиска клавишей Esc).
 */
object DesktopShortcutRegistry {
    @Volatile
    var onWindowPreviewKeyEvent: ((KeyEvent) -> Boolean)? = null
}

data class DesktopYamlMatch(
    val section: Int,
    val range: IntRange
)

/**
 * Сохраняет состояние редактора YAML (черновик 3 блоков, undo/redo, панель поиска и индекс совпадения)
 * при переключении между вкладками Desktop-приложения.
 */
class DesktopYamlUiState(initialYaml: String) {
    private val initialSplit = DesktopYamlHelper.splitYamlInto3Parts(initialYaml)
    var lastSyncedConfig by mutableStateOf(initialYaml)
    var field1 by mutableStateOf(TextFieldValue(initialSplit.first))
    var field2 by mutableStateOf(TextFieldValue(initialSplit.second))
    var field3 by mutableStateOf(TextFieldValue(initialSplit.third))
    var focusedSection by mutableIntStateOf(-1)

    var part1: String
        get() = field1.text
        set(v) {
            if (field1.text != v) {
                val cur = field1.selection.start.coerceIn(0, v.length)
                field1 = TextFieldValue(v, TextRange(cur))
            }
        }
    var part2: String
        get() = field2.text
        set(v) {
            if (field2.text != v) {
                val cur = field2.selection.start.coerceIn(0, v.length)
                field2 = TextFieldValue(v, TextRange(cur))
            }
        }
    var part3: String
        get() = field3.text
        set(v) {
            if (field3.text != v) {
                val cur = field3.selection.start.coerceIn(0, v.length)
                field3 = TextFieldValue(v, TextRange(cur))
            }
        }

    var showSearchBar by mutableStateOf(false)
    var findFieldValue by mutableStateOf(TextFieldValue(""))
    var replaceQuery by mutableStateOf("")
    var activeMatchIndex by mutableIntStateOf(0)
    var undoStack by mutableStateOf<List<Triple<String, String, String>>>(emptyList())
    var redoStack by mutableStateOf<List<Triple<String, String, String>>>(emptyList())

    fun syncFromExternalConfig(configYaml: String) {
        if (configYaml != lastSyncedConfig) {
            val split = DesktopYamlHelper.splitYamlInto3Parts(configYaml)
            field1 = TextFieldValue(split.first)
            field2 = TextFieldValue(split.second)
            field3 = TextFieldValue(split.third)
            lastSyncedConfig = configYaml
        }
    }

    fun markSaved(mergedYaml: String) {
        lastSyncedConfig = mergedYaml
    }
}

class DesktopAppController {
    val coreClient = DesktopCoreClient()
    val byeDpiManager = DesktopByeDpiManager()
    val zapretManager = ZapretManager()
    val tgWsManager = DesktopTgWsManager(coreClient)
    val pwdttManager = DesktopPwdttManager()

    var settings by mutableStateOf(DesktopSettingsStore.load())
    var configYaml by mutableStateOf(loadOrCreateConfig())
    var profiles by mutableStateOf(DesktopStoreManager.loadProfiles(configYaml))
    var subscriptions by mutableStateOf(DesktopStoreManager.loadSubscriptions())
    var proxyPatches by mutableStateOf(DesktopStoreManager.loadProxyPatches())
    var running by mutableStateOf(false)
    var restarting by mutableStateOf(false)
    var configNeedsRestart by mutableStateOf(false)
    private val restartGuard = AtomicBoolean(false)
    private var appliedRuntimeFingerprint: String? = null
    var statusText by mutableStateOf("Остановлен")
    var coreInfo by mutableStateOf("mwcore-desktop (mihomo + tg-ws v1.12.0)")
    var bannerText by mutableStateOf("")
    var snapshot by mutableStateOf(DesktopConnectionsSnapshot())
    var liveProxyGroups by mutableStateOf<List<DesktopProxyGroupLive>>(emptyList())
    var proxyDelays by mutableStateOf<Map<String, Int>>(emptyMap())
    var speedHistory by mutableStateOf<List<Pair<Long, Long>>>(emptyList())
    var logs by mutableStateOf<List<DesktopLogEntry>>(emptyList())
    var releaseInfo by mutableStateOf<DesktopReleaseInfo?>(null)
    var updateBusy by mutableStateOf(false)
    var updateProgressPct by mutableIntStateOf(0)
    var updateStatusMsg by mutableStateOf("")
    var tgWsRunning by mutableStateOf(false)
    var tgWsStatus by mutableStateOf("Отключён (v${DesktopTgWsManager.RECOMMENDED_VERSION})")
    var zapretRunning by mutableStateOf(false)
    var zapretStatus by mutableStateOf("Отключён (рек. v${ZapretManager.RECOMMENDED_VERSION})")
    var byeDpiRunning by mutableStateOf(false)
    var byeDpiStatus by mutableStateOf("Остановлен")
    var activeMixedPort by mutableIntStateOf(settings.mixedPort)
    var activeDnsPort by mutableIntStateOf(1053)
    val isAdmin: Boolean = DesktopPlatform.isAdmin

    private val initialDpiTestCache = DesktopDpiTestCacheStore.load()
    var lastDpiTestResults by mutableStateOf(initialDpiTestCache.results)
    var lastDpiSniScores by mutableStateOf(initialDpiTestCache.sniScores)
    var lastDpiTestSavedAtMs by mutableStateOf(initialDpiTestCache.savedAtMs)

    // Сохранение состояния сворачивания блоков главной страницы при переключении вкладок
    var homeProxiesCardExpanded by mutableStateOf(true)
    var homeGroupsBlockExpanded by mutableStateOf(true)
    var homeProxiesListExpanded by mutableStateOf(false)
    var homeAddProxyExpanded by mutableStateOf(false)
    var homeBuiltinCardExpanded by mutableStateOf(true)
    var homeByeDpiExpanded by mutableStateOf(false)
    var homeStrategiesExpanded by mutableStateOf(false)
    var homeSniListExpanded by mutableStateOf(false)
    var homeTesterExpanded by mutableStateOf(false)
    var homeTestSitesExpanded by mutableStateOf(false)
    var homeTestResultsExpanded by mutableStateOf(true)

    fun saveDpiTestCache(results: List<DesktopUnifiedDpiResult>, sniScores: Map<String, Int>) {
        val now = System.currentTimeMillis()
        lastDpiTestResults = results
        lastDpiSniScores = sniScores
        lastDpiTestSavedAtMs = now
        DesktopDpiTestCacheStore.save(results, sniScores, now)
    }

    fun clearDpiTestCache() {
        lastDpiTestResults = emptyList()
        lastDpiSniScores = emptyMap()
        lastDpiTestSavedAtMs = 0L
        DesktopDpiTestCacheStore.save(emptyList(), emptyMap(), 0L)
    }

    private fun computeRuntimeFingerprint(s: DesktopSettings = settings, yaml: String = configYaml): String {
        val raw = buildString {
            append(yaml)
            append("|rm=").append(s.routingMode.name)
            append("|tm=").append(s.trafficMode.name)
            append("|gsg=").append(s.globalSelectedGroup)
            append("|gpc=").append(s.globalProxyChain.joinToString(","))
            append("|gta=").append(s.globalTunnelAppsOnly).append(":").append(s.globalTunnelProcesses.joinToString(","))
            append("|aob=").append(s.appsOnlyBlacklist).append(":").append(s.appsOnlyProxyTarget).append(":").append(s.appsOnlyBlacklistProcesses.joinToString(","))
            append("|dns=").append(s.dnsEnhancedMode.name).append(":lan=").append(s.lanBypassEnabled)
            append("|mp=").append(s.mixedPort)
            append("|bd=").append(s.byeDpiEnabled).append(":").append(s.dpiActiveEngine).append(":").append(s.byeDpiPort).append(":").append(s.byeDpiArgs).append(":").append(s.byeDpiSni)
            append("|zp=").append(s.zapretEnabled).append(":").append(s.zapretStrategy)
            append("|tg=").append(s.tgWsEnabled).append(":").append(s.tgWsPort).append(":").append(s.tgWsDcIps)
            append("|pw=").append(s.pwdttEnabled).append(":").append(s.pwdttPort).append(":").append(s.pwdttLink).append(":").append(s.pwdttWorkers).append(":").append(s.pwdttObfsMode).append(":").append(s.pwdttTurnTcp)
        }
        return runCatching {
            MessageDigest.getInstance("SHA-256")
                .digest(raw.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it) }
        }.getOrElse { "${raw.length}:${raw.hashCode()}" }
    }

    fun refreshConfigNeedsRestart() {
        val applied = appliedRuntimeFingerprint
        configNeedsRestart = running && applied != null && computeRuntimeFingerprint() != applied
    }

    fun syncTgWs(targetSettings: DesktopSettings = settings): Boolean {
        val ok = tgWsManager.startIfActive(targetSettings, configYaml) { lvl, m -> addLog(lvl, "TG-WS", m) }
        tgWsRunning = tgWsManager.isRunning
        tgWsStatus = tgWsManager.statusText
        return ok
    }

    fun stopTgWsNow() {
        tgWsManager.stop()
        tgWsRunning = false
        tgWsStatus = tgWsManager.statusText
    }

    /**
     * Единый контроллер движка обхода DPI (прокси "ByeDPI" в config.yaml):
     * - Если обход DPI выключен: останавливаются и ciadpi (включая зависшие процессы), и Zapret;
     * - Если выбрана стратегия Zapret: работает только Zapret (WinDivert/nfqws), а ciadpi полностью остановлен;
     * - Если выбрана стратегия ByeDPI: Zapret остановлен, а ciadpi запускается ТОЛЬКО когда запущен маршрутизатор
     *   (forceStartByeDpi = true), чтобы ciadpi.exe не висел постоянно в фоне на Windows при остановленном маршрутизаторе.
     */
    fun syncDpiEngine(targetSettings: DesktopSettings = settings, forceStartByeDpi: Boolean = running): Boolean {
        if (!targetSettings.byeDpiEnabled) {
            byeDpiManager.stop()
            byeDpiRunning = false
            byeDpiStatus = "Отключён"
            zapretManager.stop(silent = true)
            zapretRunning = false
            zapretStatus = "Отключён"
            return false
        }
        return if (targetSettings.isZapretActiveStrategy) {
            byeDpiManager.stop()
            byeDpiRunning = false
            byeDpiStatus = "Неактивен (выбрана стратегия Zapret: ${targetSettings.zapretStrategy.removeSuffix(".bat")})"
            val ok = zapretManager.startIfActive(targetSettings, configYaml) { lvl, m -> addLog(lvl, "Zapret", m) }
            zapretRunning = zapretManager.isRunning
            zapretStatus = zapretManager.statusText
            ok
        } else {
            zapretManager.stop(silent = true)
            zapretRunning = false
            zapretStatus = "Неактивен (выбрана стратегия ByeDPI)"
            if (!forceStartByeDpi) {
                byeDpiManager.stop()
                byeDpiRunning = false
                byeDpiStatus = "Готов (запустится с маршрутизатором · :${targetSettings.byeDpiPort})"
                return false
            }
            val ok = byeDpiManager.start(targetSettings) { lvl, m -> addLog(lvl, "ByeDPI", m) }
            byeDpiRunning = byeDpiManager.isRunning
            byeDpiStatus = byeDpiManager.statusText
            ok
        }
    }

    fun refreshEngineStates() {
        val byeAlive = byeDpiManager.isProcessAlive()
        if (byeDpiRunning != byeAlive) {
            byeDpiRunning = byeAlive
            byeDpiStatus = if (byeAlive) {
                byeDpiManager.statusText
            } else if (!settings.byeDpiEnabled) {
                "Отключён"
            } else if (settings.isZapretActiveStrategy) {
                "Неактивен (выбрана стратегия Zapret)"
            } else if (!running) {
                "Готов (запустится с маршрутизатором · :${settings.byeDpiPort})"
            } else {
                "Остановлен"
            }
        }
        val zapAlive = zapretManager.isProcessAlive()
        if (zapretRunning != zapAlive) {
            zapretRunning = zapAlive
            zapretStatus = if (zapAlive) zapretManager.statusText else "Остановлен"
        }
        if (tgWsRunning != tgWsManager.isRunning) {
            tgWsRunning = tgWsManager.isRunning
            tgWsStatus = tgWsManager.statusText
        }
    }

    fun syncZapret(targetSettings: DesktopSettings = settings): Boolean = syncDpiEngine(targetSettings)

    fun stopZapretNow() {
        zapretManager.stop()
        zapretRunning = false
        zapretStatus = zapretManager.statusText
    }

    fun syncByeDpi(targetSettings: DesktopSettings = settings): Boolean = syncDpiEngine(targetSettings)

    private val timeFmt = SimpleDateFormat("HH:mm:ss", Locale.US)

    private fun loadOrCreateConfig(): String {
        val f = DesktopDirs.configFile
        if (!f.exists()) {
            f.writeText(DefaultDesktopConfig.defaultYaml, Charsets.UTF_8)
        }
        return f.readText(Charsets.UTF_8)
    }

    fun addLog(level: String, tag: String, msg: String) {
        val item = DesktopLogEntry(timeFmt.format(Date()), level, tag, msg)
        logs = (listOf(item) + logs).take(settings.logMaxLines)
    }

    fun updateSettings(next: DesktopSettings, save: Boolean = true) {
        settings = next
        if (save) {
            DesktopSettingsStore.save(next)
            maybeWriteAutoSyncFile(next, configYaml)
        }
        refreshConfigNeedsRestart()
    }

    fun saveConfigYaml(newYaml: String, label: String = "Сохранение YAML") {
        configYaml = newYaml
        DesktopDirs.configFile.writeText(newYaml, Charsets.UTF_8)
        DesktopStoreManager.recordYamlSnapshot(newYaml, label)
        val updatedProfiles = profiles.map { p ->
            if (p.id == settings.activeProfileId) p.copy(configYaml = newYaml, updatedAt = System.currentTimeMillis()) else p
        }
        profiles = updatedProfiles
        DesktopStoreManager.saveProfiles(updatedProfiles)
        maybeWriteAutoSyncFile(settings, newYaml)
        refreshConfigNeedsRestart()
    }

    fun switchProfile(profileId: String) {
        val target = profiles.firstOrNull { it.id == profileId } ?: return
        val nextSettings = settings.copy(activeProfileId = target.id)
        val (patchedYaml, applied) = DesktopStoreManager.applyProxyPatchesForProfile(
            yaml = target.configYaml,
            patches = proxyPatches,
            profileId = target.id,
            profileName = target.name,
            deviceName = nextSettings.deviceName
        )
        configYaml = patchedYaml
        DesktopDirs.configFile.writeText(patchedYaml, Charsets.UTF_8)
        updateSettings(nextSettings)
        val suffix = if (applied.isNotEmpty()) " (точечные патчи: ${applied.joinToString(", ")})" else ""
        addLog("INFO", "Profile", "Активирован профиль: ${target.name}$suffix")
        refreshConfigNeedsRestart()
    }

    fun applyActiveProxyPatches(note: String = "Точечный патч прокси"): List<String> {
        val activeProf = profiles.firstOrNull { it.id == settings.activeProfileId }
        val (patchedYaml, applied) = DesktopStoreManager.applyProxyPatchesForProfile(
            yaml = configYaml,
            patches = proxyPatches,
            profileId = settings.activeProfileId,
            profileName = activeProf?.name.orEmpty(),
            deviceName = settings.deviceName
        )
        if (applied.isNotEmpty() && patchedYaml != configYaml) {
            saveConfigYaml(patchedYaml, "$note (${applied.joinToString(", ")})")
            addLog("INFO", "ProxyPatch", "Применены точечные патчи для ${activeProf?.name ?: settings.activeProfileId}: ${applied.joinToString(", ")}")
        }
        return applied
    }

    private fun maybeWriteAutoSyncFile(s: DesktopSettings, yaml: String) {
        val path = s.autoSyncFilePath.trim()
        if (path.isEmpty()) return
        runCatching {
            val f = File(path)
            f.parentFile?.mkdirs()
            f.writeText(DesktopSettingsStore.exportSharedJsonV1(s, yaml, profiles, proxyPatches), Charsets.UTF_8)
        }
    }

    fun startAll(): Boolean {
        bannerText = ""
        val s = settings

        if (s.trafficMode == DesktopTrafficMode.TUN && DesktopPlatform.isWindows && !isAdmin) {
            bannerText = "Режим TUN (весь трафик) на Windows требует прав администратора — нажмите «🛡 Перезапустить от администратора» либо выберите режим «Системный прокси»."
            addLog("WARN", "Router", bannerText)
        }

        // 1. В первую очередь находим и принудительно останавливаем конфликтующие процессы/службы mihomo/clash
        coreClient.stopConflictingMihomoProcesses { lvl, m -> addLog(lvl, "Router", m) }

        val desiredDnsPort = DesktopYamlHelper.extractDnsListenPort(configYaml)
        // Если порты всё ещё удерживает наш собственный демон (например, после аварийной остановки),
        // мягко сбрасываем ядро и при необходимости перезапускаем mwcore-desktop до смены порта.
        if (coreClient.checkHealth() && (!coreClient.isTcpPortAvailable(s.mixedPort) || !coreClient.isTcpPortAvailable(desiredDnsPort) || !coreClient.isUdpPortAvailable(desiredDnsPort))) {
            coreClient.stopCore()
            if (!coreClient.waitPortsReleased(s.mixedPort, desiredDnsPort, timeoutMs = 1000L)) {
                addLog("WARN", "Router", "Перезапуск локального демона mwcore-desktop для гарантированного освобождения портов ${s.mixedPort}/$desiredDnsPort...")
                coreClient.restartDaemon()
                coreClient.waitPortsReleased(s.mixedPort, desiredDnsPort, timeoutMs = 1200L)
            }
        }

        // 2. Смена порта — только крайняя мера, если после очистки mihomo порт всё ещё занят сторонней программой
        val effMixedPort = coreClient.findFreePort(s.mixedPort, requireUdp = false)
        if (effMixedPort != s.mixedPort) {
            addLog("WARN", "Router", "Порт ${s.mixedPort} занят сторонним процессом (не mihomo) — резервный переход на свободный порт $effMixedPort")
        }
        val effDnsPort = coreClient.findFreePort(desiredDnsPort, requireUdp = true)
        if (effDnsPort != desiredDnsPort) {
            addLog("WARN", "Router", "DNS-порт $desiredDnsPort занят сторонним процессом (не mihomo) — резервный переход на свободный порт $effDnsPort")
        }
        activeMixedPort = effMixedPort
        activeDnsPort = effDnsPort

        val appliedFp = computeRuntimeFingerprint(s, configYaml)
        val runtimeYaml = DesktopYamlHelper.buildRuntimeYaml(
            rawYaml = configYaml,
            settings = s,
            effectiveMixedPort = effMixedPort,
            effectiveDnsPort = if (effDnsPort != desiredDnsPort) effDnsPort else null
        )

        // Запускаем вспомогательные движки ТОЛЬКО если явно включены (взаимоисключающий запуск ByeDPI vs Zapret)
        syncDpiEngine(s, forceStartByeDpi = true)
        pwdttManager.startIfActive(s) { lvl, m -> addLog(lvl, "PWDTT", m) }

        val res = coreClient.startCore(runtimeYaml)
        return res.fold(
            onSuccess = { info ->
                coreInfo = info
                syncTgWs(s)
                if (s.trafficMode == DesktopTrafficMode.SYSTEM_PROXY) {
                    SystemProxyHelper.enable(effMixedPort)
                } else if (s.trafficMode == DesktopTrafficMode.TUN) {
                    coreClient.flushWindowsDnsCacheAsync()
                }
                Thread.sleep(250)
                val coreLogs = coreClient.fetchLogs()
                if (coreLogs.isNotEmpty()) {
                    logs = (coreLogs.reversed() + logs).distinctBy { it.time + it.tag + it.message }.take(s.logMaxLines)
                }
                val tunErr = coreLogs.takeLast(20).firstOrNull {
                    (it.level == "ERROR" || it.level == "WARNING") && (
                        it.message.contains("Start TUN", true) ||
                            it.message.contains("create tun", true) ||
                            it.message.contains("wintun", true) ||
                            it.message.contains("Start Mixed", true) ||
                            it.message.contains("Start DNS", true)
                        )
                }
                if (tunErr != null) {
                    bannerText = "Ошибка ядра mihomo: ${tunErr.message}"
                }
                liveProxyGroups = coreClient.getProxyGroupsLive()
                appliedRuntimeFingerprint = appliedFp
                configNeedsRestart = false
                running = true
                val portNote = if (effMixedPort != s.mixedPort) " (порт $effMixedPort)" else ""
                val dpiSummary = when {
                    !s.byeDpiEnabled -> "DPI: Выкл"
                    s.isZapretActiveStrategy && zapretRunning -> "DPI: Zapret (${s.zapretStrategy.removeSuffix(".bat")})"
                    !s.isZapretActiveStrategy && byeDpiRunning -> "DPI: ByeDPI (:${s.byeDpiPort})"
                    else -> "DPI: Ошибка запуска"
                }
                val tgSummary = if (s.tgWsEnabled && tgWsRunning) "TG-WS: :${s.tgWsPort}" else "TG-WS: Выкл"
                statusText = "Активен · ${s.routingMode.label} · ${s.trafficMode.label}$portNote"
                addLog("INFO", "Router", "Запущен ($statusText · DNS:$effDnsPort · $dpiSummary · $tgSummary)")
                true
            },
            onFailure = { err ->
                byeDpiManager.stop()
                byeDpiRunning = false
                byeDpiStatus = "Остановлен"
                appliedRuntimeFingerprint = null
                configNeedsRestart = false
                running = false
                statusText = "Ошибка запуска"
                bannerText = err.message ?: "Не удалось запустить ядро"
                addLog("ERROR", "Router", bannerText)
                false
            }
        )
    }

    /**
     * Фиксирует, что конфиг/настройки изменились после последнего запуска (показывает баннер «Перезапустить»,
     * как в Android-версии), без ненадёжной «горячей» подмены поверх старого TUN/DNS.
     */
    fun reloadIfRunning() {
        refreshConfigNeedsRestart()
    }

    /**
     * Полный чистый перезапуск маршрутизатора с актуальным config.yaml и настройками
     * (эквивалентен ручной остановке и запуску: закрывает старые соединения, сбрасывает DNS и пересобирает TUN).
     */
    fun restartAll(): Boolean {
        if (!restartGuard.compareAndSet(false, true)) return false
        return try {
            restarting = true
            statusText = "Перезапуск..."
            addLog("INFO", "Router", "Перезапуск роутера с актуальным config.yaml...")
            if (running) {
                stopAll(forRestart = true)
                Thread.sleep(220)
            }
            startAll()
        } finally {
            restarting = false
            restartGuard.set(false)
        }
    }

    fun stopAll(forRestart: Boolean = false) {
        val wasTun = settings.trafficMode == DesktopTrafficMode.TUN
        SystemProxyHelper.disable()
        if (!settings.tgWsEnabled) {
            stopTgWsNow()
        }
        if (!settings.byeDpiEnabled || !settings.isZapretActiveStrategy) {
            stopZapretNow()
        }
        pwdttManager.stop()
        byeDpiManager.stop()
        byeDpiRunning = false
        byeDpiStatus = if (settings.byeDpiEnabled && !settings.isZapretActiveStrategy) {
            "Готов (запустится с маршрутизатором · :${settings.byeDpiPort})"
        } else {
            byeDpiManager.statusText
        }
        coreClient.stopCore()
        coreClient.waitPortsReleased(activeMixedPort, activeDnsPort, timeoutMs = 1200L)
        if (wasTun) {
            coreClient.flushWindowsDnsCacheAsync()
        }
        appliedRuntimeFingerprint = null
        configNeedsRestart = false
        running = false
        if (!forRestart) {
            statusText = "Остановлен"
            addLog("INFO", "Router", "Остановлен")
        }
        snapshot = DesktopConnectionsSnapshot()
        liveProxyGroups = emptyList()
    }

    fun shutdown() {
        SystemProxyHelper.disable()
        stopTgWsNow()
        stopZapretNow()
        pwdttManager.stop()
        byeDpiManager.stop()
        byeDpiRunning = false
        coreClient.stopCore()
        coreClient.shutdown()
    }
}

private val LocalCompactMode = compositionLocalOf { false }

@Composable
fun DesktopAppRoot(controller: DesktopAppController) {
    val s = controller.settings
    val isDark = when (s.themeMode) {
        DesktopThemeMode.DARK -> true
        DesktopThemeMode.LIGHT -> false
        DesktopThemeMode.SYSTEM -> isSystemInDarkTheme()
    }
    val palette = remember(isDark, s.accentColorHex, s.accentButtonsStrength, s.accentSurfacesStrength) {
        buildDesktopPalette(isDark, s.accentColorHex, s.accentButtonsStrength, s.accentSurfacesStrength)
    }

    var tab by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    val yamlScrollState = rememberScrollState()
    val yamlState = remember { DesktopYamlUiState(controller.configYaml) }

    LaunchedEffect(controller.configYaml) {
        yamlState.syncFromExternalConfig(controller.configYaml)
    }

    LaunchedEffect(Unit) {
        while (true) {
            controller.refreshEngineStates()
            delay(2000)
        }
    }

    LaunchedEffect(controller.running) {
        var tick = 0
        while (controller.running) {
            val snap = withContext(Dispatchers.IO) { controller.coreClient.getConnectionsSnapshot() }
            val coreLogs = withContext(Dispatchers.IO) { controller.coreClient.fetchLogs() }
            controller.snapshot = snap
            controller.speedHistory = (controller.speedHistory + (snap.downSpeed to snap.upSpeed)).takeLast(60)
            if (coreLogs.isNotEmpty()) {
                controller.logs = (coreLogs.reversed() + controller.logs).distinctBy { it.time + it.tag + it.message }.take(s.logMaxLines)
            }
            if (tick % 3 == 0) {
                controller.liveProxyGroups = withContext(Dispatchers.IO) { controller.coreClient.getProxyGroupsLive() }
            }
            tick++
            delay(1000)
        }
    }

    val targetCandidates = remember(controller.configYaml) {
        DesktopYamlHelper.extractAllTargetCandidates(controller.configYaml)
    }

    val tabs = remember {
        listOf(
            Triple(0, "Главная", "⌂"),
            Triple(1, "Приложения", "⊞"),
            Triple(2, "YAML", "{}"),
            Triple(3, "Log / Топология", "☍"),
            Triple(4, "Настройки", "⚙")
        )
    }
    val compactLabels = remember {
        mapOf(0 to "Главная", 1 to "Прилож.", 2 to "YAML", 3 to "Топол.", 4 to "Настр.")
    }

    MaterialTheme(
        colorScheme = if (isDark) darkColorScheme(
            primary = palette.primary,
            onPrimary = palette.primaryContent,
            primaryContainer = palette.primarySoftBg,
            onPrimaryContainer = palette.primarySoftText,
            secondary = palette.primary,
            onSecondary = palette.primaryContent,
            background = palette.bg,
            onBackground = palette.textPrimary,
            surface = palette.surface,
            onSurface = palette.textPrimary,
            surfaceVariant = palette.surfaceElevated,
            onSurfaceVariant = palette.textSecondary,
            outline = palette.border,
            outlineVariant = palette.divider,
            error = palette.danger
        ) else lightColorScheme(
            primary = palette.primary,
            onPrimary = palette.primaryContent,
            primaryContainer = palette.primarySoftBg,
            onPrimaryContainer = palette.primarySoftText,
            secondary = palette.primary,
            onSecondary = palette.primaryContent,
            background = palette.bg,
            onBackground = palette.textPrimary,
            surface = palette.surface,
            onSurface = palette.textPrimary,
            surfaceVariant = palette.surfaceElevated,
            onSurfaceVariant = palette.textSecondary,
            outline = palette.border,
            outlineVariant = palette.divider,
            error = palette.danger
        ),
        typography = DesktopTypography
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .background(palette.bg)
        ) {
            val isCompact = maxWidth < 760.dp

            CompositionLocalProvider(
                LocalDesktopPalette provides palette,
                LocalCompactMode provides isCompact,
                LocalTextStyle provides DesktopTypography.bodyMedium
            ) {
                val mainContent: @Composable ColumnScope.() -> Unit = {
                    if (controller.bannerText.isNotBlank()) {
                        if (isCompact) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(palette.danger.copy(alpha = 0.14f), RoundedCornerShape(8.dp))
                                    .border(1.dp, palette.danger.copy(alpha = 0.5f), RoundedCornerShape(8.dp))
                                    .padding(horizontal = 10.dp, vertical = 7.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(controller.bannerText, fontSize = 11.sp, color = palette.danger)
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    if (DesktopPlatform.isWindows && !controller.isAdmin) {
                                        OutlinedButton(onClick = {
                                            scope.launch(Dispatchers.IO) {
                                                if (DesktopPlatform.relaunchAsAdmin()) {
                                                    controller.shutdown()
                                                    kotlin.system.exitProcess(0)
                                                }
                                            }
                                        }) {
                                            Text("🛡 От администратора", fontSize = 10.sp)
                                        }
                                    }
                                    TextButton(onClick = { controller.bannerText = "" }) {
                                        Text("Скрыть", fontSize = 11.sp, color = palette.danger)
                                    }
                                }
                            }
                        } else {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(palette.danger.copy(alpha = 0.14f), RoundedCornerShape(8.dp))
                                    .border(1.dp, palette.danger.copy(alpha = 0.5f), RoundedCornerShape(8.dp))
                                    .padding(horizontal = 10.dp, vertical = 7.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(controller.bannerText, fontSize = 11.sp, color = palette.danger, modifier = Modifier.weight(1f))
                                if (DesktopPlatform.isWindows && !controller.isAdmin) {
                                    OutlinedButton(onClick = {
                                        scope.launch(Dispatchers.IO) {
                                            if (DesktopPlatform.relaunchAsAdmin()) {
                                                controller.shutdown()
                                                kotlin.system.exitProcess(0)
                                            }
                                        }
                                    }) {
                                        Text("🛡 От администратора", fontSize = 10.sp)
                                    }
                                }
                                TextButton(onClick = { controller.bannerText = "" }) {
                                    Text("Скрыть", fontSize = 11.sp, color = palette.danger)
                                }
                            }
                        }
                    }

                    Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        when (tab) {
                            0 -> DesktopDashboardTab(controller, palette, targetCandidates)
                            1 -> DesktopProcessesTab(controller, palette, targetCandidates)
                            2 -> DesktopYamlTab(controller, palette, targetCandidates, yamlScrollState, yamlState)
                            3 -> DesktopLogAndTopologyTab(controller, palette)
                            4 -> DesktopSettingsTab(controller, palette)
                        }
                    }
                }

                if (isCompact) {
                    // Мобильный вертикальный макет: компактный TopBar + контент на всю ширину + нижняя панель 5 вкладок как на Android
                    Column(modifier = Modifier.fillMaxSize()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(palette.surface)
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "mwExtendedRoutes",
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = palette.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "v${DesktopPlatform.appVersion}",
                                        fontSize = 10.sp,
                                        fontFamily = DesktopMonoFont,
                                        color = palette.textMuted
                                    )
                                }
                                Text(
                                    text = if (controller.running) {
                                        "● Подкл. · ↓${formatSpeedDesktop(controller.snapshot.downSpeed)} ↑${formatSpeedDesktop(controller.snapshot.upSpeed)}"
                                    } else {
                                        "○ Остановлен"
                                    },
                                    fontSize = 10.sp,
                                    fontFamily = DesktopMonoFont,
                                    color = if (controller.running) palette.success else palette.textMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            controller.releaseInfo?.takeIf { it.isNewer }?.let { rel ->
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(palette.warning.copy(alpha = 0.16f))
                                        .border(1.dp, palette.warning, RoundedCornerShape(6.dp))
                                        .clickable {
                                            if (!controller.updateBusy) {
                                                scope.launch(Dispatchers.IO) {
                                                    controller.updateBusy = true
                                                    DesktopUpdateManager.downloadAndApplyUpdate(rel) { pct, msg ->
                                                        controller.updateProgressPct = pct
                                                        controller.updateStatusMsg = msg
                                                    }.onFailure { err ->
                                                        controller.updateStatusMsg = "Ошибка: ${err.message}"
                                                        controller.updateBusy = false
                                                    }
                                                }
                                            }
                                        }
                                        .padding(horizontal = 8.dp, vertical = 4.dp)
                                ) {
                                    Text(
                                        text = if (controller.updateBusy) "${controller.updateProgressPct}%" else "↑ v${rel.cleanVersion}",
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = palette.warning
                                    )
                                }
                            }
                        }
                        HorizontalDivider(color = palette.divider)

                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            content = mainContent
                        )

                        HorizontalDivider(color = palette.divider)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(palette.surface)
                                .padding(horizontal = 4.dp, vertical = 5.dp),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            tabs.forEach { (idx, _, icon) ->
                                val active = tab == idx
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(if (active) palette.primarySoftBg else Color.Transparent)
                                        .clickable { tab = idx }
                                        .padding(vertical = 5.dp, horizontal = 2.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Text(
                                        text = icon,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (active) palette.primary else palette.textMuted
                                    )
                                    Text(
                                        text = compactLabels[idx] ?: "",
                                        fontSize = 10.sp,
                                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                        color = if (active) palette.primary else palette.textSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                } else {
                    // Широкий десктопный макет с аккуратной левой навигацией и индикаторами движков
                    val activeProfName = controller.profiles.firstOrNull { it.id == s.activeProfileId }?.name ?: s.activeProfileId
                    Row(modifier = Modifier.fillMaxSize()) {
                        Column(
                            modifier = Modifier
                                .width(204.dp)
                                .fillMaxHeight()
                                .background(palette.surface)
                                .padding(horizontal = 12.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "mwExtendedRoutes",
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = palette.textPrimary
                                )
                            }
                            Text(
                                text = "v${DesktopPlatform.appVersion} · ${DesktopPlatform.os.name}",
                                fontSize = 10.sp,
                                fontFamily = DesktopMonoFont,
                                color = palette.textMuted
                            )
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(palette.editorBg)
                                    .border(1.dp, palette.border, RoundedCornerShape(6.dp))
                                    .clickable { tab = 4 }
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                            ) {
                                Text(
                                    text = "Профиль: $activeProfName",
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = palette.primarySoftText,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            controller.releaseInfo?.takeIf { it.isNewer }?.let { rel ->
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(palette.warning.copy(alpha = 0.16f))
                                        .border(1.dp, palette.warning, RoundedCornerShape(6.dp))
                                        .clickable {
                                            if (!controller.updateBusy) {
                                                scope.launch(Dispatchers.IO) {
                                                    controller.updateBusy = true
                                                    DesktopUpdateManager.downloadAndApplyUpdate(rel) { pct, msg ->
                                                        controller.updateProgressPct = pct
                                                        controller.updateStatusMsg = msg
                                                    }.onFailure { err ->
                                                        controller.updateStatusMsg = "Ошибка: ${err.message}"
                                                        controller.updateBusy = false
                                                    }
                                                }
                                            }
                                        }
                                        .padding(horizontal = 8.dp, vertical = 5.dp)
                                ) {
                                    Text(
                                        text = if (controller.updateBusy) {
                                            controller.updateStatusMsg.ifBlank { "Обновление ${controller.updateProgressPct}%..." }
                                        } else {
                                            "↑ Обновить до v${rel.cleanVersion}"
                                        },
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = palette.warning,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            HorizontalDivider(color = palette.divider, modifier = Modifier.padding(vertical = 2.dp))

                            tabs.forEach { (idx, label, icon) ->
                                val active = tab == idx
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(7.dp))
                                        .background(if (active) palette.primary else Color.Transparent)
                                        .border(
                                            width = 1.dp,
                                            color = if (active) palette.primary else Color.Transparent,
                                            shape = RoundedCornerShape(7.dp)
                                        )
                                        .clickable { tab = idx }
                                        .padding(horizontal = 10.dp, vertical = 7.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = icon,
                                        fontSize = 12.sp,
                                        fontFamily = DesktopMonoFont,
                                        fontWeight = FontWeight.Bold,
                                        color = if (active) palette.primaryContent else palette.textMuted
                                    )
                                    Text(
                                        text = label,
                                        fontSize = 12.sp,
                                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                                        color = if (active) palette.primaryContent else palette.textSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.weight(1f))
                            HorizontalDivider(color = palette.divider)

                            // Статусы движков в подвале сайдбара
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(palette.editorBg, RoundedCornerShape(8.dp))
                                    .border(1.dp, palette.border, RoundedCornerShape(8.dp))
                                    .padding(8.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = if (controller.running) "● Маршрутизатор активен" else "○ Остановлен",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (controller.running) palette.success else palette.textMuted
                                )
                                if (controller.running) {
                                    Text(
                                        text = "↓ ${formatSpeedDesktop(controller.snapshot.downSpeed)} · ↑ ${formatSpeedDesktop(controller.snapshot.upSpeed)}",
                                        fontSize = 10.sp,
                                        fontFamily = DesktopMonoFont,
                                        color = palette.textSecondary
                                    )
                                }
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    listOf(
                                        "Mihomo" to controller.running,
                                        "Zapret" to controller.zapretRunning,
                                        "TG-WS" to controller.tgWsRunning,
                                        "ByeDPI" to controller.byeDpiRunning,
                                        "PWDTT" to controller.pwdttManager.isRunning
                                    ).forEach { (engName, isOn) ->
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(4.dp))
                                                .background(if (isOn) palette.success.copy(alpha = 0.16f) else palette.surface)
                                                .border(
                                                    1.dp,
                                                    if (isOn) palette.success.copy(alpha = 0.55f) else palette.border,
                                                    RoundedCornerShape(4.dp)
                                                )
                                                .padding(horizontal = 5.dp, vertical = 2.dp)
                                        ) {
                                            Text(
                                                text = engName,
                                                fontSize = 9.sp,
                                                fontFamily = DesktopMonoFont,
                                                fontWeight = if (isOn) FontWeight.SemiBold else FontWeight.Normal,
                                                color = if (isOn) palette.success else palette.textMuted
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        Box(
                            modifier = Modifier
                                .width(1.dp)
                                .fillMaxHeight()
                                .background(palette.divider)
                        )

                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            content = mainContent
                        )
                    }
                }
                DesktopMiddleMouseOverlay()
            }
        }
    }
}

@Composable
private fun DesktopDashboardTab(
    controller: DesktopAppController,
    palette: DesktopPalette,
    targetCandidates: List<String>
) {
    val s = controller.settings
    val scope = rememberCoroutineScope()
    val scroll = rememberScrollState()

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(scroll),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Быстрое переключение профилей (как на Android, с горизонтальным скроллом на узких окнах)
        if (controller.profiles.size > 1) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(palette.surface, RoundedCornerShape(10.dp))
                    .border(1.dp, palette.border, RoundedCornerShape(10.dp))
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 7.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Профиль:", fontSize = 11.sp, color = palette.textSecondary)
                controller.profiles.forEach { prof ->
                    val active = prof.id == s.activeProfileId
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (active) palette.primary else palette.editorBg)
                            .border(1.dp, if (active) palette.primary else palette.border, RoundedCornerShape(6.dp))
                            .clickable {
                                controller.switchProfile(prof.id)
                                if (controller.running) scope.launch(Dispatchers.IO) { controller.reloadIfRunning() }
                            }
                            .padding(horizontal = 9.dp, vertical = 4.dp)
                    ) {
                        Text(prof.name, fontSize = 11.sp, color = if (active) palette.primaryContent else palette.textPrimary)
                    }
                }
            }
        }

        DesktopDashboardRoutingCard(controller, palette, targetCandidates)
        DesktopDashboardProxiesCard(controller, palette)

        // Сворачиваемая карточка «Встроенные подключения»: ByeDPI + Zapret (Desktop) + TG-WS-Proxy + PWDTT
        val activeBuiltinSummary = buildList {
            if (s.byeDpiEnabled) {
                if (s.isZapretActiveStrategy) {
                    add("Zapret (${s.zapretStrategy.removeSuffix(".bat")})")
                } else {
                    add("ByeDPI (:${s.byeDpiPort} · SNI: ${s.byeDpiSni})")
                }
            }
            if (s.tgWsEnabled) add("TG-WS (:${s.tgWsPort})")
            if (s.pwdttEnabled) add("PWDTT (:${s.pwdttPort})")
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(palette.surface, RoundedCornerShape(12.dp))
                .border(1.dp, palette.border, RoundedCornerShape(12.dp))
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { controller.homeBuiltinCardExpanded = !controller.homeBuiltinCardExpanded }
                    .padding(vertical = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "Встроенные подключения (${activeBuiltinSummary.size}/3)",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = palette.textPrimary
                    )
                    Text(
                        text = if (activeBuiltinSummary.isEmpty()) {
                            "Все встроенные подключения выключены (запускаются только при включении)"
                        } else {
                            "Активны: ${activeBuiltinSummary.joinToString(" · ")}"
                        },
                        fontSize = 11.sp,
                        fontFamily = DesktopMonoFont,
                        color = if (activeBuiltinSummary.isNotEmpty()) palette.primary else palette.textMuted,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                OutlinedButton(onClick = { controller.homeBuiltinCardExpanded = !controller.homeBuiltinCardExpanded }) {
                    Text(if (controller.homeBuiltinCardExpanded) "Свернуть ▴" else "Развернуть ▾", fontSize = 11.sp)
                }
            }
            if (controller.homeBuiltinCardExpanded) {
                DesktopDashboardByeDpiCard(controller, palette)
                DesktopDashboardTgWsCard(controller, palette)
                DesktopDashboardPwdttCard(controller, palette)
            }
        }
    }
}

@Composable
private fun DesktopDashboardRoutingCard(
    controller: DesktopAppController,
    palette: DesktopPalette,
    targetCandidates: List<String>
) {
    val s = controller.settings
    val scope = rememberCoroutineScope()
    var showGlobalChainDialog by remember { mutableStateOf(false) }
    var showGlobalAppTooltip by remember { mutableStateOf(false) }

    val isCompact = LocalCompactMode.current
    var showDesktopDnsTooltip by remember { mutableStateOf(false) }

    // Карточка запуска и режимов маршрутизации
    Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(palette.surface, RoundedCornerShape(12.dp))
                .border(1.dp, palette.border, RoundedCornerShape(12.dp))
                .padding(if (isCompact) 11.dp else 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (isCompact) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column {
                        Text(controller.statusText, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = palette.textPrimary)
                        Text(controller.coreInfo, fontSize = 10.sp, fontFamily = DesktopMonoFont, color = palette.textMuted)
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            modifier = Modifier.weight(1f),
                            enabled = !controller.restarting,
                            onClick = {
                                scope.launch(Dispatchers.IO) {
                                    if (controller.running) controller.stopAll() else controller.startAll()
                                }
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (controller.running) palette.danger else palette.primary,
                                contentColor = Color.White
                            )
                        ) {
                            Text(
                                text = when {
                                    controller.restarting -> "Перезапуск..."
                                    controller.running -> "Остановить"
                                    else -> "Запустить"
                                },
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        if (controller.running) {
                            OutlinedButton(
                                enabled = !controller.restarting,
                                border = BorderStroke(
                                    width = if (controller.configNeedsRestart) 1.5.dp else 1.dp,
                                    color = if (controller.configNeedsRestart) palette.warning else palette.border
                                ),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    containerColor = if (controller.configNeedsRestart) palette.warning.copy(alpha = 0.14f) else Color.Transparent
                                ),
                                onClick = { scope.launch(Dispatchers.IO) { controller.restartAll() } }
                            ) {
                                Text(
                                    text = if (controller.restarting) "Перезапуск..." else "↻ Перезапустить",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (controller.configNeedsRestart) palette.warning else palette.primary
                                )
                            }
                        }
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(controller.statusText, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = palette.textPrimary)
                        Text(controller.coreInfo, fontSize = 11.sp, fontFamily = DesktopMonoFont, color = palette.textMuted)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (controller.running) {
                            OutlinedButton(
                                enabled = !controller.restarting,
                                border = BorderStroke(
                                    width = if (controller.configNeedsRestart) 1.5.dp else 1.dp,
                                    color = if (controller.configNeedsRestart) palette.warning else palette.border
                                ),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    containerColor = if (controller.configNeedsRestart) palette.warning.copy(alpha = 0.14f) else Color.Transparent
                                ),
                                onClick = { scope.launch(Dispatchers.IO) { controller.restartAll() } }
                            ) {
                                Text(
                                    text = if (controller.restarting) "Перезапуск..." else "↻ Перезапустить",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (controller.configNeedsRestart) palette.warning else palette.primary
                                )
                            }
                        }
                        Button(
                            enabled = !controller.restarting,
                            onClick = {
                                scope.launch(Dispatchers.IO) {
                                    if (controller.running) controller.stopAll() else controller.startAll()
                                }
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (controller.running) palette.danger else palette.primary,
                                contentColor = Color.White
                            )
                        ) {
                            Text(
                                text = when {
                                    controller.restarting -> "Перезапуск..."
                                    controller.running -> "Остановить"
                                    else -> "Запустить"
                                },
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }

            if (controller.running && controller.configNeedsRestart) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(palette.warning.copy(alpha = 0.14f), RoundedCornerShape(8.dp))
                        .border(1.dp, palette.warning, RoundedCornerShape(8.dp))
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "⚠ В конфиг внесены изменения — нажмите «Перезапустить» для применения.",
                        fontSize = 11.sp,
                        color = palette.textPrimary,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // Режим перехвата трафика, маршрутизация и DNS (FlowRow — красиво переносится как на Android)
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Трафик:", fontSize = 11.sp, color = palette.textSecondary)
                    DesktopTrafficMode.entries.forEach { tm ->
                        val active = s.trafficMode == tm
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(if (active) palette.primary else palette.editorBg)
                                .border(1.dp, if (active) palette.primary else palette.border, RoundedCornerShape(6.dp))
                                .clickable {
                                    controller.updateSettings(s.copy(trafficMode = tm))
                                    if (controller.running) scope.launch(Dispatchers.IO) { controller.restartAll() }
                                }
                                .padding(horizontal = 9.dp, vertical = 5.dp)
                        ) {
                            Text(tm.label, fontSize = 11.sp, color = if (active) palette.primaryContent else palette.textPrimary)
                        }
                    }
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Text("Режим:", fontSize = 11.sp, color = palette.textSecondary, modifier = Modifier.align(Alignment.CenterVertically))
                    DesktopRoutingMode.entries.forEach { rm ->
                        val active = s.routingMode == rm
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(if (active) palette.primary else palette.editorBg)
                                .border(1.dp, if (active) palette.primary else palette.border, RoundedCornerShape(6.dp))
                                .clickable {
                                    controller.updateSettings(s.copy(routingMode = rm))
                                    if (controller.running) scope.launch(Dispatchers.IO) { controller.reloadIfRunning() }
                                }
                                .padding(horizontal = 9.dp, vertical = 5.dp)
                        ) {
                            Text(rm.label, fontSize = 11.sp, color = if (active) palette.primaryContent else palette.textPrimary)
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("DNS:", fontSize = 11.sp, color = palette.textSecondary)
                    Box(
                        modifier = Modifier
                            .size(20.dp)
                            .clip(CircleShape)
                            .background(palette.editorBg)
                            .border(1.dp, palette.border, CircleShape)
                            .clickable { showDesktopDnsTooltip = true },
                        contentAlignment = Alignment.Center
                    ) {
                        Text("?", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = palette.primary)
                    }
                    DesktopDnsEnhancedMode.entries.forEach { dm ->
                        val active = s.dnsEnhancedMode == dm
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(if (active) palette.primary else palette.editorBg)
                                .border(1.dp, if (active) palette.primary else palette.border, RoundedCornerShape(6.dp))
                                .clickable {
                                    if (s.dnsEnhancedMode != dm) {
                                        controller.updateSettings(s.copy(dnsEnhancedMode = dm))
                                        if (controller.running) scope.launch(Dispatchers.IO) { controller.reloadIfRunning() }
                                    }
                                }
                                .padding(horizontal = 9.dp, vertical = 5.dp)
                        ) {
                            Text(dm.label, fontSize = 11.sp, fontFamily = DesktopMonoFont, color = if (active) palette.primaryContent else palette.textPrimary)
                        }
                    }
                }
            }
            if (showDesktopDnsTooltip) {
                AlertDialog(
                    onDismissRequest = { showDesktopDnsTooltip = false },
                    containerColor = palette.surface,
                    title = {
                        Text(
                            text = "Режим DNS: fake-ip или redir-host",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = palette.textPrimary
                        )
                    },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = "• fake-ip — мгновенно возвращает приложениям виртуальный IP из диапазона 198.18.0.1/16 без ожидания DNS-ответа. Сайты открываются максимально быстро, но для игр, P2P/STUN, Xbox и прямых проверок IP могут требоваться исключения в fake-ip-filter.",
                                fontSize = 12.sp,
                                color = palette.textPrimary
                            )
                            Text(
                                text = "• redir-host (+ sniffer) — DNS сразу возвращает всем приложениям настоящие IP-адреса. Игры, STUN/WebRTC, голосовые чаты и все DIRECT-приложения или сайты работают с реальными IP без необходимости вручную пополнять список fake-ip-filter.",
                                fontSize = 12.sp,
                                color = palette.textPrimary
                            )
                            Text(
                                text = "Ваш существующий блок fake-ip-filter в конфиге удалять не нужно — в режиме redir-host он просто игнорируется и не мешает работе.",
                                fontSize = 11.sp,
                                color = palette.primary
                            )
                        }
                    },
                    confirmButton = {
                        TextButton(onClick = { showDesktopDnsTooltip = false }) { Text("Понятно") }
                    }
                )
            }

            if (s.routingMode == DesktopRoutingMode.GLOBAL) {
                val groupNames = remember(controller.configYaml) {
                    DesktopYamlHelper.extractProxyGroupNames(controller.configYaml)
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(palette.editorBg, RoundedCornerShape(8.dp))
                        .border(1.dp, palette.border, RoundedCornerShape(8.dp))
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text("Группа Global:", fontSize = 11.sp, color = palette.textSecondary, modifier = Modifier.align(Alignment.CenterVertically))
                        groupNames.forEach { gName ->
                            val active = s.globalSelectedGroup == gName && s.globalProxyChain.isEmpty()
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(if (active) palette.primary else palette.surface)
                                    .border(1.dp, if (active) palette.primary else palette.border, RoundedCornerShape(6.dp))
                                    .clickable {
                                        controller.updateSettings(s.copy(globalSelectedGroup = gName, globalProxyChain = emptyList()))
                                        if (controller.running) scope.launch(Dispatchers.IO) { controller.reloadIfRunning() }
                                    }
                                    .padding(horizontal = 9.dp, vertical = 4.dp)
                            ) {
                                Text(gName, fontSize = 11.sp, fontFamily = DesktopMonoFont, color = if (active) palette.primaryContent else palette.textPrimary)
                            }
                        }
                        OutlinedButton(onClick = { showGlobalChainDialog = true }) {
                            Text(
                                text = if (s.globalProxyChain.isEmpty()) "⛓ Цепочка прокси" else "⛓ ${s.globalProxyChain.joinToString(" → ")}",
                                fontSize = 11.sp,
                                color = palette.primary
                            )
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Checkbox(
                            checked = s.globalTunnelAppsOnly,
                            onCheckedChange = { checked ->
                                controller.updateSettings(s.copy(globalTunnelAppsOnly = checked))
                                if (controller.running) scope.launch(Dispatchers.IO) { controller.reloadIfRunning() }
                            }
                        )
                        Text(
                            text = "Туннелировать только выбранные приложения (из вкладки «Приложения»)",
                            fontSize = 11.sp,
                            color = palette.textPrimary,
                            modifier = Modifier.weight(1f)
                        )
                        Box(
                            modifier = Modifier
                                .size(19.dp)
                                .clip(CircleShape)
                                .background(palette.surface)
                                .border(1.dp, palette.border, CircleShape)
                                .clickable { showGlobalAppTooltip = true },
                            contentAlignment = Alignment.Center
                        ) {
                            Text("?", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = palette.primary)
                        }
                    }
                }
                if (showGlobalAppTooltip) {
                    AlertDialog(
                        onDismissRequest = { showGlobalAppTooltip = false },
                        containerColor = palette.surface,
                        title = { Text("Фильтр приложений в режиме Global", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = palette.textPrimary) },
                        text = {
                            Text(
                                "Если галочка включена, выбранная группа или цепочка Global применяется только к тем приложениям, которым задан маршрут во вкладке «Приложения», а все остальные процессы ОС идут напрямую (DIRECT).",
                                fontSize = 12.sp,
                                color = palette.textSecondary
                            )
                        },
                        confirmButton = {
                            TextButton(onClick = { showGlobalAppTooltip = false }) { Text("Понятно") }
                        }
                    )
                }
            }

            if (s.routingMode == DesktopRoutingMode.APPS_ONLY) {
                DesktopDashboardAppsOnlyPanel(controller, palette)
            }
        }

    if (showGlobalChainDialog) {
        DesktopProxyChainDialog(
            title = "Цепочка прокси (Global)",
            candidates = targetCandidates,
            initialHops = s.globalProxyChain,
            palette = palette,
            onDismiss = { showGlobalChainDialog = false },
            onConfirm = { hops ->
                showGlobalChainDialog = false
                controller.updateSettings(s.copy(globalProxyChain = hops))
                if (controller.running) scope.launch(Dispatchers.IO) { controller.reloadIfRunning() }
            }
        )
    }
}

@Composable
private fun DesktopDashboardAppsOnlyPanel(
    controller: DesktopAppController,
    palette: DesktopPalette
) {
    val s = controller.settings
    val scope = rememberCoroutineScope()
    var showAddProcessDialog by remember { mutableStateOf(false) }
    var editingProcessForChain by remember { mutableStateOf<String?>(null) }
    var showBlacklistChainDialog by remember { mutableStateOf(false) }

                val allCandidates = remember(controller.configYaml) {
                    DesktopYamlHelper.extractAllTargetsForPicker(controller.configYaml)
                }
                val allProcessRules = remember(controller.configYaml) {
                    DesktopYamlHelper.extractAllProcessRules(controller.configYaml)
                }
                val whitelistRules = remember(allProcessRules) {
                    allProcessRules.filter { (_, target) ->
                        !target.equals("DIRECT", true) && !target.equals("REJECT", true)
                    }
                }
                val activeBlacklistTarget = s.appsOnlyProxyTarget.ifBlank {
                    allCandidates.firstOrNull { !it.equals("DIRECT", true) && !it.equals("REJECT", true) } ?: "DIRECT"
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(palette.editorBg, RoundedCornerShape(8.dp))
                        .border(1.dp, palette.border, RoundedCornerShape(8.dp))
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val isCompact = LocalCompactMode.current
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(palette.surface, RoundedCornerShape(6.dp))
                            .border(1.dp, palette.border, RoundedCornerShape(6.dp))
                            .padding(3.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        listOf(
                            false to (if (isCompact) "Белый список" else "Белый список (Выбранные → свои прокси, остальное → DIRECT)"),
                            true to (if (isCompact) "Чёрный список" else "Чёрный список (Невыбранные → 1 прокси / цепочка, выбранные → DIRECT)")
                        ).forEach { (isBl, title) ->
                            val active = s.appsOnlyBlacklist == isBl
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(if (active) palette.primary else Color.Transparent)
                                    .clickable {
                                        if (s.appsOnlyBlacklist != isBl) {
                                            controller.updateSettings(s.copy(appsOnlyBlacklist = isBl))
                                            if (controller.running) scope.launch(Dispatchers.IO) { controller.reloadIfRunning() }
                                        }
                                    }
                                    .padding(horizontal = 8.dp, vertical = 6.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = title,
                                    fontSize = 11.sp,
                                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (active) palette.primaryContent else palette.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    if (!s.appsOnlyBlacklist) {
                        if (whitelistRules.isEmpty()) {
                            Text("Список приложений пуст — весь трафик идёт напрямую (DIRECT).", fontSize = 11.sp, color = palette.textMuted)
                        } else {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                whitelistRules.forEach { (proc, target) ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .background(palette.surface, RoundedCornerShape(6.dp))
                                            .border(1.dp, palette.border, RoundedCornerShape(6.dp))
                                            .padding(horizontal = 9.dp, vertical = 5.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Text(proc, fontSize = 12.sp, fontFamily = DesktopMonoFont, fontWeight = FontWeight.SemiBold, color = palette.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(5.dp))
                                                .background(palette.primarySoftBg)
                                                .border(1.dp, palette.primary, RoundedCornerShape(5.dp))
                                                .clickable { editingProcessForChain = proc }
                                                .padding(horizontal = 8.dp, vertical = 3.dp)
                                        ) {
                                            Text(target.split(",").joinToString(" → "), fontSize = 11.sp, fontFamily = DesktopMonoFont, color = palette.primary)
                                        }
                                        TextButton(onClick = {
                                            val updated = DesktopYamlHelper.upsertProcessRule(controller.configYaml, proc, "")
                                            controller.saveConfigYaml(updated)
                                        }) {
                                            Text("✕", fontSize = 11.sp, color = palette.danger)
                                        }
                                    }
                                }
                            }
                        }
                        OutlinedButton(onClick = { showAddProcessDialog = true }) {
                            Text("+ Добавить приложение и выбрать прокси", fontSize = 11.sp, color = palette.primary)
                        }
                    } else {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(palette.surface, RoundedCornerShape(6.dp))
                                .border(1.dp, palette.primary.copy(alpha = 0.65f), RoundedCornerShape(6.dp))
                                .padding(horizontal = 10.dp, vertical = 7.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text("Единый прокси / цепочка для невыбранных:", fontSize = 11.sp, color = palette.textSecondary)
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(activeBlacklistTarget.split(",").joinToString(" → "), fontSize = 12.sp, fontFamily = DesktopMonoFont, fontWeight = FontWeight.Bold, color = palette.primary, modifier = Modifier.align(Alignment.CenterVertically))
                                OutlinedButton(onClick = { showBlacklistChainDialog = true }) {
                                    Text("Выбрать прокси / цепочку", fontSize = 11.sp, color = palette.primary)
                                }
                            }
                        }

                        val excludedProcs = remember(s.appsOnlyBlacklistProcesses, allProcessRules) {
                            (s.appsOnlyBlacklistProcesses + allProcessRules.filter { it.second.equals("DIRECT", true) }.map { it.first }).distinct()
                        }
                        if (excludedProcs.isEmpty()) {
                            Text("Исключений нет — все приложения идут через выбранный маршрут.", fontSize = 11.sp, color = palette.textMuted)
                        } else {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                excludedProcs.forEach { proc ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .background(palette.surface, RoundedCornerShape(6.dp))
                                            .border(1.dp, palette.border, RoundedCornerShape(6.dp))
                                            .padding(horizontal = 9.dp, vertical = 5.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Text(proc, fontSize = 12.sp, fontFamily = DesktopMonoFont, color = palette.textPrimary, modifier = Modifier.weight(1f))
                                        Text("DIRECT", fontSize = 11.sp, fontFamily = DesktopMonoFont, color = palette.textMuted)
                                        TextButton(onClick = {
                                            controller.updateSettings(s.copy(appsOnlyBlacklistProcesses = s.appsOnlyBlacklistProcesses.filterNot { it.equals(proc, true) }))
                                            val updated = DesktopYamlHelper.upsertProcessRule(controller.configYaml, proc, "")
                                            if (updated != controller.configYaml) controller.saveConfigYaml(updated)
                                            else if (controller.running) scope.launch(Dispatchers.IO) { controller.reloadIfRunning() }
                                        }) {
                                            Text("✕", fontSize = 11.sp, color = palette.danger)
                                        }
                                    }
                                }
                            }
                        }
                        OutlinedButton(onClick = { showAddProcessDialog = true }) {
                            Text("+ Добавить приложение / процесс в чёрный список (DIRECT)", fontSize = 11.sp, color = palette.primary)
                        }
                    }

                    if (showBlacklistChainDialog) {
                        DesktopProxyChainDialog(
                            title = "Прокси / цепочка (Чёрный список)",
                            candidates = allCandidates,
                            initialHops = activeBlacklistTarget.split(",").map { it.trim() }.filter { it.isNotEmpty() },
                            palette = palette,
                            onDismiss = { showBlacklistChainDialog = false },
                            onConfirm = { hops ->
                                showBlacklistChainDialog = false
                                controller.updateSettings(s.copy(appsOnlyProxyTarget = hops.joinToString(",")))
                                if (controller.running) scope.launch(Dispatchers.IO) { controller.reloadIfRunning() }
                            }
                        )
                    }

                    val targetProc = editingProcessForChain
                    if (targetProc != null) {
                        val currentHops = allProcessRules.firstOrNull { it.first.equals(targetProc, true) }?.second
                            ?.split(",")?.map { it.trim() }?.filter { it.isNotEmpty() } ?: emptyList()
                        DesktopProxyChainDialog(
                            title = "Маршрут для $targetProc",
                            candidates = allCandidates,
                            initialHops = currentHops,
                            palette = palette,
                            onDismiss = { editingProcessForChain = null },
                            onConfirm = { hops ->
                                editingProcessForChain = null
                                val updated = DesktopYamlHelper.upsertProcessRule(controller.configYaml, targetProc, hops.joinToString(","))
                                controller.saveConfigYaml(updated)
                            }
                        )
                    }

                    if (showAddProcessDialog) {
                        var customProc by remember { mutableStateOf("") }
                        var runningProcs by remember { mutableStateOf<List<DesktopProcessItem>>(emptyList()) }
                        LaunchedEffect(Unit) {
                            runningProcs = withContext(Dispatchers.IO) { DesktopProcessScanner.scanRunningProcesses() }
                        }
                        AlertDialog(
                            onDismissRequest = { showAddProcessDialog = false },
                            containerColor = palette.surface,
                            title = {
                                Text(
                                    text = if (!s.appsOnlyBlacklist) "Добавить приложение и выбрать прокси" else "Добавить приложение в исключения (DIRECT)",
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = palette.textPrimary
                                )
                            },
                            text = {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                        OutlinedTextField(
                                            value = customProc,
                                            onValueChange = { customProc = it },
                                            label = { Text("Имя процесса (например chrome.exe или telegram-desktop)", fontSize = 10.sp) },
                                            singleLine = true,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Button(
                                            enabled = customProc.isNotBlank(),
                                            onClick = {
                                                val p = customProc.trim()
                                                showAddProcessDialog = false
                                                if (!s.appsOnlyBlacklist) {
                                                    editingProcessForChain = p
                                                } else {
                                                    controller.updateSettings(s.copy(appsOnlyBlacklistProcesses = (s.appsOnlyBlacklistProcesses + p).distinct()))
                                                    if (controller.running) scope.launch(Dispatchers.IO) { controller.reloadIfRunning() }
                                                }
                                            }
                                        ) { Text("ОК", fontSize = 11.sp) }
                                    }
                                    val filtered = remember(runningProcs, customProc) {
                                        val q = customProc.trim().lowercase()
                                        if (q.isEmpty()) runningProcs else runningProcs.filter { it.name.lowercase().contains(q) }
                                    }
                                    LazyColumn(modifier = Modifier.heightIn(max = 280.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        items(filtered) { item ->
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clip(RoundedCornerShape(6.dp))
                                                    .background(palette.editorBg)
                                                    .border(1.dp, palette.border, RoundedCornerShape(6.dp))
                                                    .clickable {
                                                        showAddProcessDialog = false
                                                        if (!s.appsOnlyBlacklist) {
                                                            editingProcessForChain = item.name
                                                        } else {
                                                            controller.updateSettings(s.copy(appsOnlyBlacklistProcesses = (s.appsOnlyBlacklistProcesses + item.name).distinct()))
                                                            if (controller.running) scope.launch(Dispatchers.IO) { controller.reloadIfRunning() }
                                                        }
                                                    }
                                                    .padding(horizontal = 9.dp, vertical = 6.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(item.name, fontSize = 12.sp, fontFamily = DesktopMonoFont, color = palette.textPrimary, modifier = Modifier.weight(1f))
                                                Text("${item.instances} инст.", fontSize = 10.sp, color = palette.textMuted)
                                            }
                                        }
                                    }
                                }
                            },
                            confirmButton = {
                                TextButton(onClick = { showAddProcessDialog = false }) { Text("Закрыть") }
                            }
                        )
                    }
                }
}

@Composable
private fun DesktopTargetRulesInlinePanel(
    targetName: String,
    rules: List<DesktopTargetRuleItem>,
    newRuleType: String,
    newRuleValue: String,
    palette: DesktopPalette,
    onNewRuleTypeChange: (String) -> Unit,
    onNewRuleValueChange: (String) -> Unit,
    onToggleRule: (DesktopTargetRuleItem, Boolean) -> Unit,
    onEditRuleTarget: (DesktopTargetRuleItem) -> Unit,
    onDeleteRule: (DesktopTargetRuleItem) -> Unit,
    onAddRule: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        HorizontalDivider(color = palette.divider)
        if (rules.isEmpty()) {
            Text(
                text = "Нет правил rules, напрямую указывающих на «$targetName». Можно добавить правило ниже:",
                fontSize = 10.5.sp,
                color = palette.textMuted
            )
        } else {
            rules.forEach { r ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(
                        checked = !r.commented,
                        onCheckedChange = { en -> onToggleRule(r, en) }
                    )
                    Text(
                        text = "${r.type} · ${r.value}",
                        fontSize = 11.sp,
                        fontFamily = DesktopMonoFont,
                        color = if (r.commented) palette.textMuted else palette.textPrimary,
                        modifier = Modifier.weight(1f)
                    )
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(5.dp))
                            .background(palette.surface)
                            .border(1.dp, palette.border, RoundedCornerShape(5.dp))
                            .clickable { onEditRuleTarget(r) }
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = "→ ${r.target}",
                            fontSize = 9.5.sp,
                            fontFamily = DesktopMonoFont,
                            color = palette.primarySoftText
                        )
                    }
                    TextButton(onClick = { onDeleteRule(r) }) {
                        Text("✕", fontSize = 10.sp, color = palette.danger)
                    }
                }
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                listOf("DOMAIN-SUFFIX", "DOMAIN-KEYWORD", "IP-CIDR", "PROCESS-NAME").forEach { rt ->
                    val act = newRuleType == rt
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(5.dp))
                            .background(if (act) palette.primary else palette.surface)
                            .border(1.dp, if (act) palette.primary else palette.border, RoundedCornerShape(5.dp))
                            .clickable { onNewRuleTypeChange(rt) }
                            .padding(horizontal = 7.dp, vertical = 4.dp)
                    ) {
                        Text(rt, fontSize = 9.sp, fontFamily = DesktopMonoFont, color = if (act) palette.primaryContent else palette.textSecondary)
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = newRuleValue,
                    onValueChange = onNewRuleValueChange,
                    label = { Text("Домен / IP / процесс для $targetName", fontSize = 10.sp) },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                Button(
                    enabled = newRuleValue.isNotBlank(),
                    onClick = onAddRule
                ) {
                    Text("+ Правило", fontSize = 10.sp)
                }
            }
        }
    }
}

@Composable
private fun DesktopDashboardProxiesCard(
    controller: DesktopAppController,
    palette: DesktopPalette
) {
    val s = controller.settings
    val scope = rememberCoroutineScope()
    var proxyUriInput by remember { mutableStateOf("") }
    var proxyImportFeedback by remember { mutableStateOf("") }
    var expandedRulesForTarget by remember { mutableStateOf<String?>(null) }
    var newRuleType by remember { mutableStateOf("DOMAIN-SUFFIX") }
    var newRuleValue by remember { mutableStateOf("") }
    var pingingAll by remember { mutableStateOf(false) }

    // Модальные окна редактирования YAML-блоков и перенаправления правил
    var editingProxyEntry by remember { mutableStateOf<DesktopProxyEntry?>(null) }
    var editingProxyYamlText by remember { mutableStateOf("") }
    var showAddRawProxyDialog by remember { mutableStateOf(false) }
    var rawProxyBlockInput by remember {
        mutableStateOf("  - name: \"My-Proxy\"\n    type: socks5\n    server: 127.0.0.1\n    port: 1080\n    udp: true")
    }
    var editingGroupYamlName by remember { mutableStateOf<String?>(null) }
    var editingGroupYamlBlock by remember { mutableStateOf("") }
    var deletingGroupTarget by remember { mutableStateOf<String?>(null) }
    var groupRedirectChoice by remember { mutableStateOf("DIRECT") }
    var editingRuleForTarget by remember { mutableStateOf<DesktopTargetRuleItem?>(null) }

    val parsedProxies = remember(controller.configYaml) {
        DesktopYamlHelper.parseProxyEntries(controller.configYaml)
    }
    val parsedGroups = remember(controller.configYaml) {
        DesktopYamlHelper.parseProxyGroupEntries(controller.configYaml)
    }
    val allTargets = remember(controller.configYaml) {
        DesktopYamlHelper.extractAllTargetCandidates(controller.configYaml)
    }
    val liveGroupsByName = remember(controller.liveProxyGroups) {
        controller.liveProxyGroups.associateBy { it.name.lowercase() }
    }
    val activeGroups = remember(parsedGroups) { parsedGroups.filter { !it.commented } }
    val activeProxies = remember(parsedProxies) { parsedProxies.filter { !it.commented } }
    val activeGroupPreview = remember(activeGroups, liveGroupsByName) {
        if (activeGroups.isEmpty()) {
            "нет активных групп"
        } else {
            activeGroups.take(4).joinToString(", ") { g ->
                val liveNow = liveGroupsByName[g.name.lowercase()]?.now?.takeIf { it.isNotBlank() }
                if (liveNow != null) "${g.name}→$liveNow" else g.name
            } + if (activeGroups.size > 4) " (+${activeGroups.size - 4})" else ""
        }
    }
    val activeProxiesPreview = remember(activeProxies, s) {
        val list = buildList {
            if (s.byeDpiEnabled) add(if (s.isZapretActiveStrategy) "Zapret" else "ByeDPI")
            if (s.tgWsEnabled) add("TG-WS")
            if (s.pwdttEnabled) add("PWDTT")
            activeProxies.forEach { p ->
                if (none { it.equals(p.name, ignoreCase = true) }) add(p.name)
            }
        }
        if (list.isEmpty()) "нет активных подключений"
        else list.take(5).joinToString(", ") + if (list.size > 5) " (+${list.size - 5})" else ""
    }
    val isCompact = LocalCompactMode.current

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(palette.surface, RoundedCornerShape(12.dp))
            .border(1.dp, palette.border, RoundedCornerShape(12.dp))
            .padding(if (isCompact) 11.dp else 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Шапка блока «Прокси и подключения» с информативным превью при сворачивании
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .clickable { controller.homeProxiesCardExpanded = !controller.homeProxiesCardExpanded }
                .padding(vertical = 2.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "Прокси и подключения · Групп: ${activeGroups.size}/${parsedGroups.size} · Прокси: ${activeProxies.size}/${parsedProxies.size}",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = palette.textPrimary
                )
                Text(
                    text = "Группы: $activeGroupPreview",
                    fontSize = 10.5.sp,
                    fontFamily = DesktopMonoFont,
                    color = if (activeGroups.isNotEmpty()) palette.primary else palette.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (!controller.homeProxiesCardExpanded) {
                    Text(
                        text = "Подключения: $activeProxiesPreview",
                        fontSize = 10.5.sp,
                        fontFamily = DesktopMonoFont,
                        color = palette.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                if (controller.homeProxiesCardExpanded && controller.running) {
                    OutlinedButton(
                        enabled = !pingingAll,
                        onClick = {
                            scope.launch(Dispatchers.IO) {
                                pingingAll = true
                                val newDelays = controller.proxyDelays.toMutableMap()
                                activeProxies.forEach { p ->
                                    newDelays[p.name] = controller.coreClient.testProxyDelay(p.name)
                                    controller.proxyDelays = newDelays.toMap()
                                }
                                pingingAll = false
                            }
                        }
                    ) {
                        Text(if (pingingAll) "Пинг..." else "⚡ Пинг всех", fontSize = 10.5.sp)
                    }
                }
                if (controller.homeProxiesCardExpanded) {
                    OutlinedButton(onClick = { controller.homeAddProxyExpanded = !controller.homeAddProxyExpanded }) {
                        Text(if (controller.homeAddProxyExpanded) "Скрыть доб. ▴" else "+ Добавить ▾", fontSize = 10.5.sp)
                    }
                }
                OutlinedButton(onClick = { controller.homeProxiesCardExpanded = !controller.homeProxiesCardExpanded }) {
                    Text(if (controller.homeProxiesCardExpanded) "Свернуть ▴" else "Развернуть ▾", fontSize = 10.5.sp)
                }
            }
        }

        if (controller.homeProxiesCardExpanded) {
            // Сворачиваемая форма добавления прокси / YAML-блока / новой группы
            if (controller.homeAddProxyExpanded) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(palette.editorBg, RoundedCornerShape(8.dp))
                        .border(1.dp, palette.border, RoundedCornerShape(8.dp))
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val addProxyAction = {
                        val raw = proxyUriInput.trim()
                        if (raw.startsWith("wdtt://", true) || raw.startsWith("qwdtt://", true)) {
                            val next = s.copy(pwdttLink = raw, pwdttEnabled = true)
                            controller.updateSettings(next)
                            proxyUriInput = ""
                            proxyImportFeedback = "Добавлен профиль PWDTT (127.0.0.1:${next.pwdttPort})"
                            if (controller.running) scope.launch(Dispatchers.IO) { controller.reloadIfRunning() }
                        } else {
                            val res = DesktopYamlHelper.appendProxyFromUri(controller.configYaml, raw)
                            if (res != null) {
                                controller.saveConfigYaml(res.first, "Добавлен прокси ${res.second}")
                                proxyUriInput = ""
                                proxyImportFeedback = "Добавлен прокси «${res.second}» в proxies и группу Proxy-${res.second}"
                                if (controller.running) scope.launch(Dispatchers.IO) { controller.reloadIfRunning() }
                            } else {
                                proxyImportFeedback = "Не удалось распознать ссылку (поддерживаются vless, vmess, hy2, trojan, tuic, ss, wg/awg, socks5, http, wdtt)"
                            }
                        }
                    }
                    if (isCompact) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedTextField(
                                value = proxyUriInput,
                                onValueChange = { proxyUriInput = it },
                                label = { Text("Ссылка прокси (vless://, vmess://, hy2://, trojan://, tuic://, wg://, awg://...)", fontSize = 10.sp) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Button(
                                enabled = proxyUriInput.isNotBlank(),
                                onClick = addProxyAction,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("+ Добавить по ссылке", fontSize = 11.sp)
                            }
                        }
                    } else {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(
                                value = proxyUriInput,
                                onValueChange = { proxyUriInput = it },
                                label = { Text("Ссылка прокси (vless://, vmess://, hy2://, trojan://, tuic://, ss://, wg://, awg://, socks5://, wdtt://)", fontSize = 10.sp) },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            Button(
                                enabled = proxyUriInput.isNotBlank(),
                                onClick = addProxyAction
                            ) {
                                Text("+ По ссылке", fontSize = 11.sp)
                            }
                        }
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        OutlinedButton(onClick = { showAddRawProxyDialog = true }) {
                            Text("+ YAML-блок прокси", fontSize = 10.5.sp)
                        }
                        OutlinedButton(onClick = {
                            editingGroupYamlName = ""
                            editingGroupYamlBlock = "  - name: \"New-Group\"\n    type: select\n    proxies:\n      - DIRECT"
                        }) {
                            Text("+ Новая группа прокси", fontSize = 10.5.sp)
                        }
                    }
                    if (proxyImportFeedback.isNotBlank()) {
                        Text(proxyImportFeedback, fontSize = 11.sp, color = palette.primary)
                    }
                }
            }

            // 1. Встроенный сворачиваемый блок «Группы прокси (proxy-groups)» — БЕЗ внутреннего скролла!
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(palette.editorBg, RoundedCornerShape(10.dp))
                    .border(1.dp, palette.border, RoundedCornerShape(10.dp))
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(6.dp))
                        .clickable { controller.homeGroupsBlockExpanded = !controller.homeGroupsBlockExpanded }
                        .padding(vertical = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "Группы прокси (${activeGroups.size}/${parsedGroups.size})",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = palette.textPrimary
                        )
                        if (!controller.homeGroupsBlockExpanded) {
                            Text(
                                text = activeGroupPreview,
                                fontSize = 10.5.sp,
                                fontFamily = DesktopMonoFont,
                                color = palette.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        } else {
                            Text(
                                text = if (controller.running) {
                                    "Нажмите на узел внутри группы для переключения на лету · управляйте правилами каждой группы ниже"
                                } else {
                                    "Группы из секции proxy-groups · просмотр участников, включение/выключение и правила маршрутизации"
                                },
                                fontSize = 10.sp,
                                color = palette.textMuted
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (controller.homeGroupsBlockExpanded) {
                            OutlinedButton(onClick = {
                                editingGroupYamlName = ""
                                editingGroupYamlBlock = "  - name: \"New-Group\"\n    type: select\n    proxies:\n      - DIRECT"
                            }) {
                                Text("+ Группа", fontSize = 10.sp)
                            }
                        }
                        OutlinedButton(onClick = { controller.homeGroupsBlockExpanded = !controller.homeGroupsBlockExpanded }) {
                            Text(if (controller.homeGroupsBlockExpanded) "Свернуть ▴" else "Развернуть ▾", fontSize = 10.sp)
                        }
                    }
                }

                if (controller.homeGroupsBlockExpanded) {
                    if (parsedGroups.isEmpty()) {
                        Text(
                            "Секция proxy-groups пуста. Нажмите «+ Группа», чтобы создать группу маршрутизации.",
                            fontSize = 11.sp,
                            color = palette.textMuted
                        )
                    } else {
                        parsedGroups.forEach { grp ->
                            val liveGrp = liveGroupsByName[grp.name.lowercase()]
                            val rulesForGroup = remember(controller.configYaml, grp.name) {
                                DesktopYamlHelper.extractRulesForTarget(controller.configYaml, grp.name)
                            }
                            val targetKey = "group::${grp.name}"
                            val rulesOpen = expandedRulesForTarget == targetKey
                            val membersList = liveGrp?.all?.takeIf { it.isNotEmpty() } ?: grp.proxies
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(palette.surface, RoundedCornerShape(8.dp))
                                    .border(
                                        1.dp,
                                        if (!grp.commented) palette.primary.copy(alpha = 0.5f) else palette.border,
                                        RoundedCornerShape(8.dp)
                                    )
                                    .padding(horizontal = 10.dp, vertical = 7.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        FlowRow(
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            verticalArrangement = Arrangement.spacedBy(3.dp)
                                        ) {
                                            Text(
                                                text = grp.name,
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = if (grp.commented) palette.textMuted else palette.textPrimary
                                            )
                                            Text(
                                                text = grp.type,
                                                fontSize = 9.5.sp,
                                                fontFamily = DesktopMonoFont,
                                                color = palette.textSecondary,
                                                modifier = Modifier
                                                    .background(palette.editorBg, RoundedCornerShape(4.dp))
                                                    .padding(horizontal = 5.dp, vertical = 1.dp)
                                            )
                                            if (liveGrp != null && liveGrp.now.isNotBlank()) {
                                                Text(
                                                    text = "→ ${liveGrp.now}",
                                                    fontSize = 10.sp,
                                                    fontFamily = DesktopMonoFont,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = palette.primary,
                                                    modifier = Modifier
                                                        .background(palette.primarySoftBg, RoundedCornerShape(4.dp))
                                                        .padding(horizontal = 5.dp, vertical = 1.dp)
                                                )
                                            }
                                        }
                                        Text(
                                            text = "Узлов: ${membersList.size} · Правил: ${rulesForGroup.count { !it.commented }}/${rulesForGroup.size}",
                                            fontSize = 10.sp,
                                            fontFamily = DesktopMonoFont,
                                            color = palette.textMuted
                                        )
                                    }
                                    if (!isCompact) {
                                        OutlinedButton(onClick = {
                                            editingGroupYamlName = grp.name
                                            editingGroupYamlBlock = grp.rawBlock
                                        }) { Text("✎ YAML", fontSize = 10.sp) }
                                        OutlinedButton(onClick = {
                                            expandedRulesForTarget = if (rulesOpen) null else targetKey
                                        }) { Text("Правила (${rulesForGroup.size}) ${if (rulesOpen) "▴" else "▾"}", fontSize = 10.sp) }
                                        TextButton(onClick = {
                                            deletingGroupTarget = grp.name
                                            groupRedirectChoice = "DIRECT"
                                        }) { Text("✕", fontSize = 11.sp, color = palette.danger) }
                                    }
                                    Switch(
                                        checked = !grp.commented,
                                        onCheckedChange = { en ->
                                            val updated = DesktopYamlHelper.toggleProxyGroupCommented(controller.configYaml, grp.name, en)
                                            controller.saveConfigYaml(updated, if (en) "Включена группа ${grp.name}" else "Отключена группа ${grp.name}")
                                            if (controller.running) scope.launch(Dispatchers.IO) { controller.reloadIfRunning() }
                                        }
                                    )
                                }
                                if (isCompact) {
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        OutlinedButton(onClick = {
                                            editingGroupYamlName = grp.name
                                            editingGroupYamlBlock = grp.rawBlock
                                        }) { Text("✎ YAML", fontSize = 10.sp) }
                                        OutlinedButton(onClick = {
                                            expandedRulesForTarget = if (rulesOpen) null else targetKey
                                        }) { Text("Правила (${rulesForGroup.size}) ${if (rulesOpen) "▴" else "▾"}", fontSize = 10.sp) }
                                        TextButton(onClick = {
                                            deletingGroupTarget = grp.name
                                            groupRedirectChoice = "DIRECT"
                                        }) { Text("Удалить", fontSize = 10.sp, color = palette.danger) }
                                    }
                                }

                                // Участники группы (с живым переключением на лету при запущенном ядре)
                                if (membersList.isNotEmpty() && !grp.commented) {
                                    FlowRow(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                                        verticalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        membersList.forEach { candidate ->
                                            val isCurrent = liveGrp?.now == candidate
                                            val delayMs = controller.proxyDelays[candidate]
                                            val canSelectLive = controller.running && liveGrp != null
                                            Box(
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(5.dp))
                                                    .background(if (isCurrent) palette.primary else palette.editorBg)
                                                    .border(
                                                        1.dp,
                                                        if (isCurrent) palette.primary else palette.border,
                                                        RoundedCornerShape(5.dp)
                                                    )
                                                    .then(
                                                        if (canSelectLive) {
                                                            Modifier.clickable {
                                                                scope.launch(Dispatchers.IO) {
                                                                    if (controller.coreClient.selectProxyInGroup(grp.name, candidate)) {
                                                                        controller.liveProxyGroups = controller.coreClient.getProxyGroupsLive()
                                                                    }
                                                                }
                                                            }
                                                        } else Modifier
                                                    )
                                                    .padding(horizontal = 7.dp, vertical = 3.dp)
                                            ) {
                                                Text(
                                                    text = candidate + (delayMs?.takeIf { it > 0 }?.let { " (${it}ms)" } ?: ""),
                                                    fontSize = 10.sp,
                                                    fontFamily = DesktopMonoFont,
                                                    color = if (isCurrent) palette.primaryContent else palette.textPrimary
                                                )
                                            }
                                        }
                                    }
                                }

                                if (rulesOpen) {
                                    DesktopTargetRulesInlinePanel(
                                        targetName = grp.name,
                                        rules = rulesForGroup,
                                        newRuleType = newRuleType,
                                        newRuleValue = newRuleValue,
                                        palette = palette,
                                        onNewRuleTypeChange = { newRuleType = it },
                                        onNewRuleValueChange = { newRuleValue = it },
                                        onToggleRule = { r, en ->
                                            val updated = DesktopYamlHelper.toggleRuleLineCommented(controller.configYaml, r.rawLine, en)
                                            controller.saveConfigYaml(updated, if (en) "Включено правило ${r.value}" else "Отключено правило ${r.value}")
                                            if (controller.running) scope.launch(Dispatchers.IO) { controller.reloadIfRunning() }
                                        },
                                        onEditRuleTarget = { editingRuleForTarget = it },
                                        onDeleteRule = { r ->
                                            val updated = DesktopYamlHelper.removeRuleLine(controller.configYaml, r.rawLine)
                                            controller.saveConfigYaml(updated, "Удалено правило ${r.value}")
                                            if (controller.running) scope.launch(Dispatchers.IO) { controller.reloadIfRunning() }
                                        },
                                        onAddRule = {
                                            val updated = DesktopYamlHelper.addRuleForTarget(controller.configYaml, newRuleType, newRuleValue, grp.name)
                                            controller.saveConfigYaml(updated, "Правило ${newRuleValue} → ${grp.name}")
                                            newRuleValue = ""
                                            if (controller.running) scope.launch(Dispatchers.IO) { controller.reloadIfRunning() }
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 2. Встроенный сворачиваемый блок «Прокси из конфига (proxies)» — БЕЗ внутреннего скролла!
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(palette.editorBg, RoundedCornerShape(10.dp))
                    .border(1.dp, palette.border, RoundedCornerShape(10.dp))
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(6.dp))
                        .clickable { controller.homeProxiesListExpanded = !controller.homeProxiesListExpanded }
                        .padding(vertical = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "Отдельные прокси из конфига (${activeProxies.size}/${parsedProxies.size})",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = palette.textPrimary
                        )
                        if (!controller.homeProxiesListExpanded) {
                            Text(
                                text = if (activeProxies.isEmpty()) "Нет активных прокси"
                                else activeProxies.take(5).joinToString(", ") { it.name } +
                                    if (activeProxies.size > 5) " (+${activeProxies.size - 5})" else "",
                                fontSize = 10.5.sp,
                                fontFamily = DesktopMonoFont,
                                color = palette.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    OutlinedButton(onClick = { controller.homeProxiesListExpanded = !controller.homeProxiesListExpanded }) {
                        Text(if (controller.homeProxiesListExpanded) "Свернуть ▴" else "Развернуть ▾", fontSize = 10.sp)
                    }
                }

                if (controller.homeProxiesListExpanded) {
                    if (parsedProxies.isEmpty()) {
                        Text("Секция proxies пуста. Добавьте прокси по ссылке или YAML-блоком выше.", fontSize = 11.sp, color = palette.textMuted)
                    } else {
                        parsedProxies.forEach { p ->
                            val delayMs = controller.proxyDelays[p.name]
                            val rulesForProxy = remember(controller.configYaml, p.name) {
                                DesktopYamlHelper.extractRulesForTarget(controller.configYaml, p.name)
                            }
                            val memberOfGroups = remember(parsedGroups, p.name) {
                                parsedGroups.filter { g -> g.proxies.any { it.equals(p.name, ignoreCase = true) } }.map { it.name }
                            }
                            val targetKey = "proxy::${p.name}"
                            val rulesOpen = expandedRulesForTarget == targetKey
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(palette.surface, RoundedCornerShape(8.dp))
                                    .border(1.dp, if (!p.commented) palette.primary.copy(alpha = 0.45f) else palette.border, RoundedCornerShape(8.dp))
                                    .padding(horizontal = 10.dp, vertical = 7.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        FlowRow(
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            verticalArrangement = Arrangement.spacedBy(2.dp)
                                        ) {
                                            Text(
                                                text = p.name,
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = if (p.commented) palette.textMuted else palette.textPrimary
                                            )
                                            if (delayMs != null) {
                                                Text(
                                                    text = if (delayMs > 0) "${delayMs} ms" else "timeout",
                                                    fontSize = 10.sp,
                                                    fontFamily = DesktopMonoFont,
                                                    color = if (delayMs in 1..350) palette.success else if (delayMs > 350) palette.warning else palette.danger
                                                )
                                            }
                                            if (memberOfGroups.isNotEmpty()) {
                                                Text(
                                                    text = "Группы: ${memberOfGroups.joinToString(", ")}",
                                                    fontSize = 9.5.sp,
                                                    fontFamily = DesktopMonoFont,
                                                    color = palette.primarySoftText,
                                                    modifier = Modifier
                                                        .background(palette.primarySoftBg, RoundedCornerShape(4.dp))
                                                        .padding(horizontal = 5.dp, vertical = 1.dp)
                                                )
                                            }
                                        }
                                        Text(
                                            text = "${p.type.uppercase()} · ${p.server}:${p.port}",
                                            fontSize = 10.sp,
                                            fontFamily = DesktopMonoFont,
                                            color = palette.textMuted,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    if (!isCompact) {
                                        if (controller.running && !p.commented) {
                                            OutlinedButton(
                                                onClick = {
                                                    scope.launch(Dispatchers.IO) {
                                                        val ms = controller.coreClient.testProxyDelay(p.name)
                                                        controller.proxyDelays = controller.proxyDelays + (p.name to ms)
                                                    }
                                                }
                                            ) { Text("⚡ ms", fontSize = 10.sp) }
                                        }
                                        OutlinedButton(
                                            onClick = {
                                                editingProxyEntry = p
                                                editingProxyYamlText = p.rawBlock
                                            }
                                        ) { Text("✎ YAML", fontSize = 10.sp) }
                                        OutlinedButton(
                                            onClick = { expandedRulesForTarget = if (rulesOpen) null else targetKey }
                                        ) { Text("Правила (${rulesForProxy.size}) ${if (rulesOpen) "▴" else "▾"}", fontSize = 10.sp) }
                                        TextButton(
                                            onClick = {
                                                val updated = DesktopYamlHelper.deleteProxyByName(controller.configYaml, p.name)
                                                controller.saveConfigYaml(updated, "Удалён прокси ${p.name}")
                                                if (controller.running) scope.launch(Dispatchers.IO) { controller.reloadIfRunning() }
                                            }
                                        ) { Text("✕", fontSize = 11.sp, color = palette.danger) }
                                    }
                                    Switch(
                                        checked = !p.commented,
                                        onCheckedChange = { en ->
                                            val updated = DesktopYamlHelper.toggleProxyCommented(controller.configYaml, p.name, en)
                                            controller.saveConfigYaml(updated, if (en) "Включён ${p.name}" else "Закомментирован ${p.name}")
                                            if (controller.running) scope.launch(Dispatchers.IO) { controller.reloadIfRunning() }
                                        }
                                    )
                                }
                                if (isCompact) {
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        if (controller.running && !p.commented) {
                                            OutlinedButton(
                                                onClick = {
                                                    scope.launch(Dispatchers.IO) {
                                                        val ms = controller.coreClient.testProxyDelay(p.name)
                                                        controller.proxyDelays = controller.proxyDelays + (p.name to ms)
                                                    }
                                                }
                                            ) { Text("⚡ ms", fontSize = 10.sp) }
                                        }
                                        OutlinedButton(
                                            onClick = {
                                                editingProxyEntry = p
                                                editingProxyYamlText = p.rawBlock
                                            }
                                        ) { Text("✎ YAML", fontSize = 10.sp) }
                                        OutlinedButton(
                                            onClick = { expandedRulesForTarget = if (rulesOpen) null else targetKey }
                                        ) { Text("Правила (${rulesForProxy.size}) ${if (rulesOpen) "▴" else "▾"}", fontSize = 10.sp) }
                                        TextButton(
                                            onClick = {
                                                val updated = DesktopYamlHelper.deleteProxyByName(controller.configYaml, p.name)
                                                controller.saveConfigYaml(updated, "Удалён прокси ${p.name}")
                                                if (controller.running) scope.launch(Dispatchers.IO) { controller.reloadIfRunning() }
                                            }
                                        ) { Text("Удалить", fontSize = 10.sp, color = palette.danger) }
                                    }
                                }

                                if (rulesOpen) {
                                    DesktopTargetRulesInlinePanel(
                                        targetName = p.name,
                                        rules = rulesForProxy,
                                        newRuleType = newRuleType,
                                        newRuleValue = newRuleValue,
                                        palette = palette,
                                        onNewRuleTypeChange = { newRuleType = it },
                                        onNewRuleValueChange = { newRuleValue = it },
                                        onToggleRule = { r, en ->
                                            val updated = DesktopYamlHelper.toggleRuleLineCommented(controller.configYaml, r.rawLine, en)
                                            controller.saveConfigYaml(updated, if (en) "Включено правило ${r.value}" else "Отключено правило ${r.value}")
                                            if (controller.running) scope.launch(Dispatchers.IO) { controller.reloadIfRunning() }
                                        },
                                        onEditRuleTarget = { editingRuleForTarget = it },
                                        onDeleteRule = { r ->
                                            val updated = DesktopYamlHelper.removeRuleLine(controller.configYaml, r.rawLine)
                                            controller.saveConfigYaml(updated, "Удалено правило ${r.value}")
                                            if (controller.running) scope.launch(Dispatchers.IO) { controller.reloadIfRunning() }
                                        },
                                        onAddRule = {
                                            val updated = DesktopYamlHelper.addRuleForTarget(controller.configYaml, newRuleType, newRuleValue, p.name)
                                            controller.saveConfigYaml(updated, "Правило ${newRuleValue} → ${p.name}")
                                            newRuleValue = ""
                                            if (controller.running) scope.launch(Dispatchers.IO) { controller.reloadIfRunning() }
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Модальное окно редактирования YAML-блока прокси (с автопереименованием во всех proxy-groups и rules)
    editingProxyEntry?.let { entry ->
        AlertDialog(
            onDismissRequest = { editingProxyEntry = null },
            title = { Text("Редактировать прокси «${entry.name}»", fontSize = 14.sp, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        "Если вы измените поле name:, новое имя автоматически обновится во всех proxy-groups и правилах rules.",
                        fontSize = 11.sp,
                        color = palette.textSecondary
                    )
                    OutlinedTextField(
                        value = editingProxyYamlText,
                        onValueChange = { editingProxyYamlText = it },
                        textStyle = TextStyle(fontFamily = DesktopMonoFont, fontSize = 11.5.sp, color = palette.textPrimary),
                        minLines = 6,
                        maxLines = 14,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextButton(onClick = { editingProxyEntry = null }) { Text("Отмена") }
                    Button(
                        enabled = editingProxyYamlText.isNotBlank(),
                        onClick = {
                            val nameMatch = Regex("""name\s*:\s*["']?([^"'\n,}]+)["']?""").find(editingProxyYamlText)
                            val newName = nameMatch?.groupValues?.get(1)?.trim()?.takeIf { it.isNotEmpty() } ?: entry.name
                            val updated = DesktopYamlHelper.renameProxyEverywhere(
                                yaml = controller.configYaml,
                                oldName = entry.name,
                                newName = newName,
                                newRawBlock = editingProxyYamlText
                            )
                            controller.saveConfigYaml(updated, "Обновлён прокси $newName")
                            editingProxyEntry = null
                            if (controller.running) scope.launch(Dispatchers.IO) { controller.reloadIfRunning() }
                        }
                    ) { Text("Сохранить") }
                }
            }
        )
    }

    // Модальное окно вставки произвольного YAML-блока прокси
    if (showAddRawProxyDialog) {
        AlertDialog(
            onDismissRequest = { showAddRawProxyDialog = false },
            title = { Text("Добавить YAML-блок прокси", fontSize = 14.sp, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Вставьте YAML-блок прокси для секции proxies: (группа Proxy-<Имя> создастся автоматически):", fontSize = 11.sp, color = palette.textSecondary)
                    OutlinedTextField(
                        value = rawProxyBlockInput,
                        onValueChange = { rawProxyBlockInput = it },
                        textStyle = TextStyle(fontFamily = DesktopMonoFont, fontSize = 11.5.sp, color = palette.textPrimary),
                        minLines = 6,
                        maxLines = 14,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextButton(onClick = { showAddRawProxyDialog = false }) { Text("Отмена") }
                    Button(
                        enabled = rawProxyBlockInput.isNotBlank(),
                        onClick = {
                            val nameMatch = Regex("""name\s*:\s*["']?([^"'\n,}]+)["']?""").find(rawProxyBlockInput)
                            val pName = nameMatch?.groupValues?.get(1)?.trim()?.ifEmpty { "Custom-Proxy" } ?: "Custom-Proxy"
                            val updated = DesktopYamlHelper.insertRawProxyBlock(controller.configYaml, rawProxyBlockInput, pName)
                            controller.saveConfigYaml(updated, "Добавлен YAML-прокси $pName")
                            showAddRawProxyDialog = false
                            if (controller.running) scope.launch(Dispatchers.IO) { controller.reloadIfRunning() }
                        }
                    ) { Text("+ Добавить") }
                }
            }
        )
    }

    // Редактирование или создание YAML-блока группы proxy-groups
    editingGroupYamlName?.let { origName ->
        AlertDialog(
            onDismissRequest = { editingGroupYamlName = null },
            title = { Text(if (origName.isEmpty()) "Новая группа proxy-groups" else "Группа «$origName»", fontSize = 14.sp, fontWeight = FontWeight.Bold) },
            text = {
                OutlinedTextField(
                    value = editingGroupYamlBlock,
                    onValueChange = { editingGroupYamlBlock = it },
                    textStyle = TextStyle(fontFamily = DesktopMonoFont, fontSize = 11.5.sp, color = palette.textPrimary),
                    minLines = 6,
                    maxLines = 12,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextButton(onClick = { editingGroupYamlName = null }) { Text("Отмена") }
                    Button(
                        enabled = editingGroupYamlBlock.isNotBlank(),
                        onClick = {
                            val nameMatch = Regex("""name\s*:\s*["']?([^"'\n,}]+)["']?""").find(editingGroupYamlBlock)
                            val targetName = origName.ifEmpty { nameMatch?.groupValues?.get(1)?.trim() ?: "New-Group" }
                            val updated = DesktopYamlHelper.upsertProxyGroupBlock(controller.configYaml, targetName, editingGroupYamlBlock)
                            controller.saveConfigYaml(updated, "Сохранена группа $targetName")
                            editingGroupYamlName = null
                            if (controller.running) scope.launch(Dispatchers.IO) { controller.reloadIfRunning() }
                        }
                    ) { Text("Сохранить") }
                }
            }
        )
    }

    // Удаление группы с перенаправлением правил rules
    deletingGroupTarget?.let { grpName ->
        AlertDialog(
            onDismissRequest = { deletingGroupTarget = null },
            title = { Text("Удалить группу «$grpName»?", fontSize = 14.sp, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Выберите, куда перенаправить правила rules, ссылающиеся на «$grpName»:", fontSize = 11.sp, color = palette.textSecondary)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        (listOf("DIRECT", "REJECT") + allTargets.filterNot { it.equals(grpName, ignoreCase = true) }).distinct().forEach { cand ->
                            val act = groupRedirectChoice == cand
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(if (act) palette.primary else palette.editorBg)
                                    .border(1.dp, if (act) palette.primary else palette.border, RoundedCornerShape(5.dp))
                                    .clickable { groupRedirectChoice = cand }
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                            ) {
                                Text(cand, fontSize = 10.sp, fontFamily = DesktopMonoFont, color = if (act) palette.primaryContent else palette.textPrimary)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextButton(onClick = { deletingGroupTarget = null }) { Text("Отмена") }
                    Button(onClick = {
                        val updated = DesktopYamlHelper.deleteProxyGroupByName(controller.configYaml, grpName, groupRedirectChoice)
                        controller.saveConfigYaml(updated, "Удалена группа $grpName (правила → $groupRedirectChoice)")
                        deletingGroupTarget = null
                        if (controller.running) scope.launch(Dispatchers.IO) { controller.reloadIfRunning() }
                    }) { Text("Удалить") }
                }
            }
        )
    }

    // Смена целевого прокси/цепочки у существующего правила
    editingRuleForTarget?.let { ruleItem ->
        DesktopProxyChainDialog(
            title = "Цель для правила ${ruleItem.value}",
            candidates = allTargets,
            initialHops = ruleItem.target.split(",").map { it.trim() }.filter { it.isNotEmpty() },
            palette = palette,
            onDismiss = { editingRuleForTarget = null },
            onConfirm = { hops ->
                editingRuleForTarget = null
                if (hops.isNotEmpty()) {
                    val newChain = hops.joinToString(",")
                    val updated = DesktopYamlHelper.replaceRuleLineTarget(controller.configYaml, ruleItem.rawLine, newChain)
                    controller.saveConfigYaml(updated, "Правило ${ruleItem.value} → $newChain")
                    if (controller.running) scope.launch(Dispatchers.IO) { controller.reloadIfRunning() }
                }
            }
        )
    }
}


@Composable
private fun DesktopDashboardTgWsCard(
    controller: DesktopAppController,
    palette: DesktopPalette
) {
    val s = controller.settings
    val scope = rememberCoroutineScope()
    var tgWsExpanded by remember { mutableStateOf(false) }
    var tgWsPortInput by remember(s.tgWsPort) { mutableStateOf(s.tgWsPort.toString()) }
    var tgWsDcInput by remember(s.tgWsDcIps) { mutableStateOf(s.tgWsDcIps) }
    var tgWsCheck by remember { mutableStateOf<DesktopTgWsVersionCheck?>(null) }
    var tgWsChecking by remember { mutableStateOf(false) }
    var showTgWsHowToDialog by remember { mutableStateOf(false) }
    var tgWsLinkFeedback by remember { mutableStateOf("") }

    val isCompact = LocalCompactMode.current
    // 2. TG-WS-Proxy (встроенная база v1.12.0, выключен по умолчанию)
    Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(palette.editorBg, RoundedCornerShape(10.dp))
                    .border(1.dp, if (s.tgWsEnabled) palette.primary.copy(alpha = 0.55f) else palette.border, RoundedCornerShape(10.dp))
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Text(DesktopTgWsManager.PROXY_NAME, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
                            Text(
                                text = "v${DesktopTgWsManager.RECOMMENDED_VERSION} :${s.tgWsPort}",
                                fontSize = 10.sp,
                                fontFamily = DesktopMonoFont,
                                color = palette.primary,
                                modifier = Modifier
                                    .background(palette.primarySoftBg, RoundedCornerShape(4.dp))
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                            Box(
                                modifier = Modifier
                                    .size(18.dp)
                                    .clip(CircleShape)
                                    .background(palette.surface)
                                    .border(1.dp, palette.border, CircleShape)
                                    .clickable { showTgWsHowToDialog = true },
                                contentAlignment = Alignment.Center
                            ) {
                                Text("?", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = palette.primary)
                            }
                        }
                        Text(
                            text = if (s.tgWsEnabled) controller.tgWsStatus else "Telegram WSS · выключен (ресурсы не расходуются)",
                            fontSize = 11.sp,
                            fontFamily = DesktopMonoFont,
                            color = if (controller.tgWsRunning) palette.success else palette.textMuted
                        )
                    }
                    if (!isCompact) {
                        OutlinedButton(onClick = { tgWsExpanded = !tgWsExpanded }) {
                            Text(if (tgWsExpanded) "Скрыть ▴" else "Настройки ▾", fontSize = 11.sp)
                        }
                    }
                    Switch(
                        checked = s.tgWsEnabled,
                        onCheckedChange = { checked ->
                            val next = s.copy(tgWsEnabled = checked)
                            controller.updateSettings(next)
                            scope.launch(Dispatchers.IO) {
                                controller.syncTgWs(next)
                                if (controller.running) controller.reloadIfRunning()
                            }
                        }
                    )
                }
                if (isCompact) {
                    OutlinedButton(onClick = { tgWsExpanded = !tgWsExpanded }, modifier = Modifier.fillMaxWidth()) {
                        Text(if (tgWsExpanded) "Скрыть настройки TG-WS ▴" else "Настройки TG-WS ▾", fontSize = 11.sp)
                    }
                }

                // Быстрое подключение прокси прямо внутри Telegram (tg://socks?server=127.0.0.1&port=...)
                if (s.tgWsEnabled || tgWsExpanded) {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Button(
                            onClick = {
                                val next = if (!s.tgWsEnabled) s.copy(tgWsEnabled = true) else s
                                if (!s.tgWsEnabled) {
                                    controller.updateSettings(next)
                                }
                                scope.launch(Dispatchers.IO) {
                                    if (!controller.tgWsRunning) {
                                        controller.syncTgWs(next)
                                    }
                                    val opened = DesktopTgWsManager.openInTelegramApp(next.tgWsPort)
                                    tgWsLinkFeedback = if (opened) {
                                        "Открыто окно добавления прокси в Telegram (${DesktopTgWsManager.tgSocksLink(next.tgWsPort)})"
                                    } else {
                                        "Telegram не найден автоматически — ссылка скопирована: ${DesktopTgWsManager.tgSocksLink(next.tgWsPort)}"
                                    }
                                }
                            }
                        ) {
                            Text("📲 Подключить в Telegram (:${s.tgWsPort})", fontSize = 11.sp)
                        }
                        OutlinedButton(
                            onClick = {
                                val link = DesktopTgWsManager.tgSocksLink(s.tgWsPort)
                                DesktopTgWsManager.copyLinkToClipboard(link)
                                tgWsLinkFeedback = "Ссылка скопирована: $link"
                            }
                        ) {
                            Text("📋 Копировать ссылку", fontSize = 11.sp)
                        }
                    }
                    if (tgWsLinkFeedback.isNotBlank()) {
                        Text(tgWsLinkFeedback, fontSize = 11.sp, fontFamily = DesktopMonoFont, color = palette.primary)
                    }
                }

                if (tgWsExpanded) {
                    HorizontalDivider(color = palette.divider)
                    Text(
                        text = "Основной режим: нажмите «📲 Подключить в Telegram» — Telegram сам добавит локальный SOCKS5 (127.0.0.1:${s.tgWsPort}). В config.yaml при этом ничего прописывать не нужно (работает даже без запуска основного роутера и без прав администратора).",
                        fontSize = 11.sp,
                        color = palette.textSecondary
                    )
                    val saveTgWsAction = {
                        val port = tgWsPortInput.toIntOrNull()?.coerceIn(1024, 65535) ?: 10810
                        val next = s.copy(tgWsPort = port, tgWsDcIps = tgWsDcInput.trim())
                        controller.updateSettings(next)
                        scope.launch(Dispatchers.IO) {
                            controller.syncTgWs(next)
                            if (controller.running) controller.reloadIfRunning()
                        }
                    }
                    if (isCompact) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                OutlinedTextField(
                                    value = tgWsPortInput,
                                    onValueChange = { tgWsPortInput = it.filter(Char::isDigit).take(5) },
                                    label = { Text("Порт", fontSize = 10.sp) },
                                    singleLine = true,
                                    modifier = Modifier.width(90.dp)
                                )
                                OutlinedTextField(
                                    value = tgWsDcInput,
                                    onValueChange = { tgWsDcInput = it },
                                    label = { Text("dc_ip", fontSize = 10.sp) },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            Button(onClick = { saveTgWsAction() }, modifier = Modifier.fillMaxWidth()) { Text("Сохранить", fontSize = 11.sp) }
                        }
                    } else {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(
                                value = tgWsPortInput,
                                onValueChange = { tgWsPortInput = it.filter(Char::isDigit).take(5) },
                                label = { Text("Порт", fontSize = 10.sp) },
                                singleLine = true,
                                modifier = Modifier.width(96.dp)
                            )
                            OutlinedTextField(
                                value = tgWsDcInput,
                                onValueChange = { tgWsDcInput = it },
                                label = { Text("dc_ip (DC:IP через запятую)", fontSize = 10.sp) },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            Button(onClick = { saveTgWsAction() }) { Text("Сохранить", fontSize = 11.sp) }
                        }
                    }
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text("База: Flowseal/tg-ws-proxy v${DesktopTgWsManager.RECOMMENDED_VERSION}", fontSize = 11.sp, color = palette.textMuted, modifier = Modifier.align(Alignment.CenterVertically))
                        OutlinedButton(
                            enabled = !tgWsChecking,
                            onClick = {
                                scope.launch(Dispatchers.IO) {
                                    tgWsChecking = true
                                    tgWsCheck = controller.tgWsManager.checkLatestRelease()
                                    tgWsChecking = false
                                }
                            }
                        ) { Text(if (tgWsChecking) "Проверка..." else "Проверить новые версии", fontSize = 11.sp) }
                    }
                    tgWsCheck?.let { chk ->
                        Text(chk.message, fontSize = 11.sp, color = if (chk.hasUpdate) palette.warning else palette.textSecondary)
                    }
                }
            }

            if (showTgWsHowToDialog) {
                AlertDialog(
                    onDismissRequest = { showTgWsHowToDialog = false },
                    containerColor = palette.surface,
                    title = {
                        Text(
                            text = "Как пользоваться TG-WS-Proxy (v${DesktopTgWsManager.RECOMMENDED_VERSION})",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = palette.textPrimary
                        )
                    },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = "1. Основной способ — прокси внутри самого Telegram (рекомендуется, без config.yaml):",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.primary
                            )
                            Text(
                                text = "• Включите переключатель TG-WS-Proxy и нажмите кнопку «📲 Подключить в Telegram».\n" +
                                    "• Откроется сам Telegram Desktop с готовым окном добавления локального SOCKS5-прокси 127.0.0.1:${s.tgWsPort} (${DesktopTgWsManager.tgSocksLink(s.tgWsPort)}).\n" +
                                    "• В config.yaml этот прокси прописывать НЕ нужно — Telegram сам отправляет свой MTProto-трафик напрямую в 127.0.0.1:${s.tgWsPort}.\n" +
                                    "• Работает даже при выключенном основном роутере mihomo и без режима TUN / прав администратора (а если основной роутер запущен, для Telegram.exe в правилах оставьте DIRECT).",
                                fontSize = 11.sp,
                                color = palette.textSecondary
                            )
                            HorizontalDivider(color = palette.divider)
                            Text(
                                text = "2. Альтернативный способ — через маршрутизацию mihomo (только в режиме TUN):",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.primary
                            )
                            Text(
                                text = "• Если вы используете режим TUN и не хотите добавлять прокси внутри Telegram, можно во вкладке «Приложения» (или в режиме «Только прил.») выбрать для процесса Telegram.exe маршрут TG-WS-Proxy.\n" +
                                    "• В режиме «Системный прокси» используйте Способ 1 (кнопку «📲 Подключить в Telegram»), так как Telegram Desktop по умолчанию игнорирует системный HTTP-прокси ОС.",
                                fontSize = 11.sp,
                                color = palette.textSecondary
                            )
                        }
                    },
                    confirmButton = {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = {
                                    showTgWsHowToDialog = false
                                    val next = if (!s.tgWsEnabled) s.copy(tgWsEnabled = true) else s
                                    if (!s.tgWsEnabled) controller.updateSettings(next)
                                    scope.launch(Dispatchers.IO) {
                                        if (!controller.tgWsRunning) {
                                            controller.syncTgWs(next)
                                        }
                                        DesktopTgWsManager.openInTelegramApp(next.tgWsPort)
                                    }
                                }
                            ) {
                                Text("📲 Подключить в Telegram")
                            }
                            TextButton(onClick = { showTgWsHowToDialog = false }) {
                                Text("Понятно")
                            }
                        }
                    }
                )
            }
}

@Composable
private fun DesktopDashboardByeDpiCard(
    controller: DesktopAppController,
    palette: DesktopPalette
) {
    val s = controller.settings
    val scope = rememberCoroutineScope()
    var showZapretFolderPanel by remember { mutableStateOf(false) }
    var showManualArgsPanel by remember { mutableStateOf(false) }
    val effZapretDir = remember(s.zapretDirPath) { controller.zapretManager.resolveEffectiveDir(s.resolvedZapretDir()) }
    var zapretPathInput by remember(s.zapretDirPath) { mutableStateOf(s.zapretDirPath.ifBlank { effZapretDir.absolutePath }) }
    var zapretVersionInfo by remember(s.zapretDirPath) {
        mutableStateOf(
            ZapretVersionInfo(
                installedVersion = controller.zapretManager.readInstalledVersion(effZapretDir),
                folderExists = effZapretDir.exists()
            )
        )
    }
    var zapretStrategies by remember(s.zapretDirPath, zapretVersionInfo.installedVersion) {
        mutableStateOf(controller.zapretManager.listStrategies(effZapretDir))
    }

    var byeDpiBusyMsg by remember { mutableStateOf("") }
    var syncingGithub by remember { mutableStateOf(false) }
    var byeDpiTesting by remember { mutableStateOf(false) }
    var byeDpiProgressDone by remember { mutableIntStateOf(0) }
    var byeDpiProgressTotal by remember { mutableIntStateOf(0) }
    var byeDpiCancelFlag by remember { mutableStateOf(AtomicBoolean(false)) }
    var unifiedScope by remember { mutableStateOf(DesktopUnifiedTestScope.ALL) }
    var byeDpiSniMode by remember { mutableStateOf(DesktopByeDpiSniMode.CURRENT) }
    var byeDpiSpeedTop by remember { mutableIntStateOf(5) }
    var byeDpiResultsTab by remember { mutableIntStateOf(0) }
    var resultsSortMode by remember { mutableStateOf(DesktopDpiResultSort.SCORE) }
    var resultsEngineFilter by remember { mutableStateOf<DesktopDpiEngineType?>(null) }
    var requiredSiteFilters by remember { mutableStateOf<Set<String>>(emptySet()) }
    var expandedResultKey by remember { mutableStateOf<String?>(null) }
    var speedTestingKey by remember { mutableStateOf<String?>(null) }
    var customSniInput by remember { mutableStateOf("") }
    var customArgsInput by remember(s.byeDpiArgs) { mutableStateOf(s.byeDpiArgs) }
    var newTestSiteInput by remember { mutableStateOf("") }
    var strategyListFilter by remember { mutableIntStateOf(0) } // 0=Все, 1=Избранные, 2=ByeDPI, 3=Zapret, 4=Недавние
    var strategySearchQuery by remember { mutableStateOf("") }
    var showSavePresetDialog by remember { mutableStateOf(false) }
    var savePresetName by remember { mutableStateOf("") }

    val unifiedTestResults = controller.lastDpiTestResults
    val byeDpiSniScores = controller.lastDpiSniScores
    val savedTestTimeLabel = remember(controller.lastDpiTestSavedAtMs) {
        if (controller.lastDpiTestSavedAtMs > 0L) {
            SimpleDateFormat("dd.MM HH:mm", Locale.US).format(Date(controller.lastDpiTestSavedAtMs))
        } else ""
    }

    val activeTestSites = remember(s.dpiTestSites) { s.resolvedTestSites() }
    val allPresets = remember(s.byeDpiCustomPresets, s.byeDpiSyncedPresets) {
        val seen = linkedSetOf<String>()
        buildList {
            (s.byeDpiCustomPresets + s.byeDpiSyncedPresets + DesktopByeDpiManager.BUILTIN_PRESETS).forEach { p ->
                val norm = DesktopByeDpiManager.normalizeStrategyTemplate(p.args)
                if (norm.isNotBlank() && seen.add(norm)) add(p)
            }
        }
    }
    val favKeySet = remember(s.byeDpiFavoritePresetKeys) { s.byeDpiFavoritePresetKeys.toSet() }
    val favoritePresets = remember(allPresets, favKeySet) {
        allPresets.filter { favKeySet.contains(DesktopByeDpiManager.normalizeStrategyTemplate(it.args)) }
    }
    val favZapretSet = remember(s.zapretFavoriteStrategies) { s.zapretFavoriteStrategies.map { it.lowercase() }.toSet() }
    val favoriteZapretStrategies = remember(zapretStrategies, favZapretSet) {
        zapretStrategies.filter { it.fileName.lowercase() in favZapretSet }
    }
    val currentNorm = remember(s.byeDpiArgs) { DesktopByeDpiManager.normalizeStrategyTemplate(s.byeDpiArgs) }
    val activePresetTitle = remember(allPresets, currentNorm) {
        allPresets.firstOrNull { DesktopByeDpiManager.normalizeStrategyTemplate(it.args) == currentNorm }?.title ?: "Своя стратегия"
    }
    val totalStrategiesCount = allPresets.size + zapretStrategies.size
    val totalFavoritesCount = favoritePresets.size + favoriteZapretStrategies.size

    val allSnis = remember(s.byeDpiCustomSnis, s.byeDpiFavoriteSnis, byeDpiSniScores) {
        (DesktopByeDpiManager.DEFAULT_SNIS + s.byeDpiCustomSnis).distinct().sortedWith(
            compareByDescending<String> { byeDpiSniScores[it] ?: -1 }
                .thenByDescending { s.byeDpiFavoriteSnis.contains(it) }
        )
    }
    val bestSniPair = remember(byeDpiSniScores) {
        byeDpiSniScores.entries.maxByOrNull { it.value }
    }
    val topLeaderResult = remember(unifiedTestResults) { unifiedTestResults.firstOrNull() }
    val lastTestPreviewText = remember(topLeaderResult, unifiedTestResults.size, byeDpiSniScores.size, savedTestTimeLabel) {
        when {
            topLeaderResult != null -> buildString {
                if (savedTestTimeLabel.isNotBlank()) append("[$savedTestTimeLabel] ")
                append("Лидер: [${topLeaderResult.engine.badge}] ${topLeaderResult.title} (${topLeaderResult.scorePercent}% · ${topLeaderResult.avgLatencyMs}ms")
                topLeaderResult.speedMbps?.takeIf { it > 0.0 }?.let { append(" · " + String.format(Locale.US, "%.1f Mbps", it)) }
                append(") · всего ${unifiedTestResults.size}")
            }
            byeDpiSniScores.isNotEmpty() -> {
                val top = bestSniPair
                val timePart = if (savedTestTimeLabel.isNotBlank()) "[$savedTestTimeLabel] " else ""
                "${timePart}Проверено SNI: ${byeDpiSniScores.size}" + (top?.let { " · Лучший: ${it.key} (${it.value}/${activeTestSites.size})" } ?: "")
            }
            else -> "Результатов тестов пока нет · Сайтов: ${activeTestSites.size} · Стратегий: $totalStrategiesCount · SNI: ${allSnis.size}"
        }
    }

    fun applyByeDpiStrategy(preset: DesktopByeDpiPreset, newSni: String = s.byeDpiSni, enableNow: Boolean = s.byeDpiEnabled) {
        customArgsInput = preset.args
        val recents = (listOf(preset) + s.byeDpiRecentPresets.filterNot {
            DesktopByeDpiManager.normalizeStrategyTemplate(it.args) == DesktopByeDpiManager.normalizeStrategyTemplate(preset.args)
        }).take(8)
        val next = s.copy(
            dpiActiveEngine = "BYEDPI",
            byeDpiArgs = preset.args,
            byeDpiSni = newSni.ifBlank { s.byeDpiSni },
            byeDpiEnabled = enableNow,
            zapretEnabled = false,
            byeDpiRecentPresets = recents
        )
        controller.updateSettings(next)
        scope.launch(Dispatchers.IO) {
            controller.syncDpiEngine(next)
            if (controller.running) controller.reloadIfRunning()
        }
    }

    fun applyZapretStrategy(strat: ZapretStrategyItem, enableNow: Boolean = s.byeDpiEnabled) {
        val recents = (listOf(strat.fileName) + s.zapretRecentStrategies.filterNot {
            it.equals(strat.fileName, ignoreCase = true)
        }).take(8)
        val next = s.copy(
            dpiActiveEngine = "ZAPRET",
            zapretStrategy = strat.fileName,
            byeDpiEnabled = enableNow,
            zapretEnabled = enableNow,
            zapretRecentStrategies = recents
        )
        controller.updateSettings(next)
        scope.launch(Dispatchers.IO) {
            controller.syncDpiEngine(next)
            if (controller.running) controller.reloadIfRunning()
        }
    }

    fun toggleByeDpiFavorite(preset: DesktopByeDpiPreset) {
        val norm = DesktopByeDpiManager.normalizeStrategyTemplate(preset.args)
        val nextFavs = if (s.byeDpiFavoritePresetKeys.contains(norm)) {
            s.byeDpiFavoritePresetKeys - norm
        } else {
            s.byeDpiFavoritePresetKeys + norm
        }
        controller.updateSettings(s.copy(byeDpiFavoritePresetKeys = nextFavs))
    }

    fun toggleZapretFavorite(fileName: String) {
        val exists = s.zapretFavoriteStrategies.any { it.equals(fileName, ignoreCase = true) }
        val nextFavs = if (exists) {
            s.zapretFavoriteStrategies.filterNot { it.equals(fileName, ignoreCase = true) }
        } else {
            s.zapretFavoriteStrategies + fileName
        }
        controller.updateSettings(s.copy(zapretFavoriteStrategies = nextFavs))
    }

    val isCompact = LocalCompactMode.current
    val isEngineRunning = if (s.isZapretActiveStrategy) controller.zapretRunning else controller.byeDpiRunning
    val unifiedStatusText = when {
        !s.byeDpiEnabled -> "Выключен · прокси конфига: ByeDPI · 0% нагрузки на ОС (стратегий: $totalStrategiesCount)"
        s.isZapretActiveStrategy -> "Активный движок: Zapret (ciadpi остановлен) · ${controller.zapretStatus}"
        else -> "Активный движок: ByeDPI (Zapret остановлен) · ${controller.byeDpiStatus}"
    }

    // 1. Единый блок ByeDPI + Zapret (в config.yaml оба представлены как единый прокси ByeDPI)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(palette.editorBg, RoundedCornerShape(10.dp))
            .border(1.dp, if (s.byeDpiEnabled) palette.primary.copy(alpha = 0.55f) else palette.border, RoundedCornerShape(10.dp))
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(6.dp))
                .clickable { controller.homeByeDpiExpanded = !controller.homeByeDpiExpanded },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Text("ByeDPI + Zapret", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
                    Text(
                        text = "прокси: ByeDPI",
                        fontSize = 10.sp,
                        fontFamily = DesktopMonoFont,
                        color = palette.primary,
                        modifier = Modifier
                            .background(palette.primarySoftBg, RoundedCornerShape(4.dp))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                    Text(
                        text = if (s.isZapretActiveStrategy) {
                            "[Zapret v${zapretVersionInfo.installedVersion}] ${s.zapretStrategy.removeSuffix(".bat")}"
                        } else {
                            "[ByeDPI :${s.byeDpiPort}] $activePresetTitle"
                        },
                        fontSize = 10.5.sp,
                        color = if (s.isZapretActiveStrategy) palette.warning else palette.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .background(
                                if (s.isZapretActiveStrategy) palette.warning.copy(alpha = 0.14f) else palette.primarySoftBg,
                                RoundedCornerShape(4.dp)
                            )
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                    if (!s.isZapretActiveStrategy) {
                        Text(
                            text = "SNI: ${s.byeDpiSni}",
                            fontSize = 10.5.sp,
                            fontFamily = DesktopMonoFont,
                            color = palette.textSecondary
                        )
                    }
                    if (DesktopPlatform.isWindows && !controller.isAdmin) {
                        Text(
                            text = "Zapret: UAC по запросу",
                            fontSize = 9.5.sp,
                            fontFamily = DesktopMonoFont,
                            color = palette.warning,
                            modifier = Modifier
                                .background(palette.warning.copy(alpha = 0.14f), RoundedCornerShape(4.dp))
                                .padding(horizontal = 5.dp, vertical = 2.dp)
                        )
                    }
                }
                Text(
                    text = unifiedStatusText,
                    fontSize = 10.5.sp,
                    fontFamily = DesktopMonoFont,
                    color = if (isEngineRunning) palette.success else palette.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (!controller.homeByeDpiExpanded && (topLeaderResult != null || byeDpiSniScores.isNotEmpty())) {
                    Text(
                        text = lastTestPreviewText,
                        fontSize = 10.sp,
                        fontFamily = DesktopMonoFont,
                        color = palette.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (!isCompact) {
                OutlinedButton(onClick = { controller.homeByeDpiExpanded = !controller.homeByeDpiExpanded }) {
                    Text(if (controller.homeByeDpiExpanded) "Свернуть ▴" else "Настроить и тестировать ▾", fontSize = 11.sp)
                }
            }
            Switch(
                checked = s.byeDpiEnabled,
                onCheckedChange = { checked ->
                    val next = s.copy(
                        byeDpiEnabled = checked,
                        zapretEnabled = checked && s.isZapretActiveStrategy
                    )
                    controller.updateSettings(next)
                    scope.launch(Dispatchers.IO) {
                        controller.syncDpiEngine(next)
                        if (controller.running) controller.reloadIfRunning()
                    }
                }
            )
        }
        if (isCompact) {
            OutlinedButton(onClick = { controller.homeByeDpiExpanded = !controller.homeByeDpiExpanded }, modifier = Modifier.fillMaxWidth()) {
                Text(if (controller.homeByeDpiExpanded) "Свернуть настройки ByeDPI + Zapret ▴" else "Стратегии ($totalStrategiesCount), SNI и тест ▾", fontSize = 11.sp)
            }
        }

        if (controller.homeByeDpiExpanded) {
            HorizontalDivider(color = palette.divider)

            // Предупреждение UAC для Zapret при работе без прав администратора
            if (DesktopPlatform.isWindows && !controller.isAdmin) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(palette.warning.copy(alpha = 0.12f), RoundedCornerShape(8.dp))
                        .border(1.dp, palette.warning.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "ByeDPI работает без прав администратора. Для запуска стратегий Zapret (WinDivert) будет запрошен UAC (или перезапустите приложение от администратора).",
                        fontSize = 10.sp,
                        color = palette.warning,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedButton(onClick = {
                        scope.launch(Dispatchers.IO) {
                            if (DesktopPlatform.relaunchAsAdmin()) {
                                controller.shutdown()
                                kotlin.system.exitProcess(0)
                            }
                        }
                    }) { Text("🛡 Права адм.", fontSize = 10.sp) }
                }
            }

            // Переключатель активного движка + быстрые кнопки
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Активный движок:", fontSize = 11.sp, color = palette.textSecondary)
                    listOf(
                        false to "ByeDPI (:${s.byeDpiPort})",
                        true to "Zapret (${s.zapretStrategy.removeSuffix(".bat")})"
                    ).forEach { (useZapret, lbl) ->
                        val active = s.isZapretActiveStrategy == useZapret
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(5.dp))
                                .background(if (active) palette.primary else palette.surface)
                                .border(1.dp, if (active) palette.primary else palette.border, RoundedCornerShape(5.dp))
                                .clickable {
                                    val next = s.copy(
                                        dpiActiveEngine = if (useZapret) "ZAPRET" else "BYEDPI",
                                        zapretEnabled = s.byeDpiEnabled && useZapret
                                    )
                                    controller.updateSettings(next)
                                    scope.launch(Dispatchers.IO) {
                                        controller.syncDpiEngine(next)
                                        if (controller.running) controller.reloadIfRunning()
                                    }
                                }
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Text(lbl, fontSize = 10.5.sp, color = if (active) palette.primaryContent else palette.textPrimary)
                        }
                    }
                }
                OutlinedButton(onClick = { showManualArgsPanel = !showManualArgsPanel }) {
                    Text(if (showManualArgsPanel) "✎ Аргументы ByeDPI ▴" else "✎ Аргументы ByeDPI ▾", fontSize = 10.5.sp)
                }
                OutlinedButton(onClick = { showZapretFolderPanel = !showZapretFolderPanel }) {
                    Text(
                        if (showZapretFolderPanel) "⚙ Zapret v${zapretVersionInfo.installedVersion} ▴"
                        else "⚙ Папка Zapret (v${zapretVersionInfo.installedVersion}) ▾",
                        fontSize = 10.5.sp
                    )
                }
            }

            // Сворачиваемая панель ручного редактирования аргументов ByeDPI
            if (showManualArgsPanel) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(palette.surface, RoundedCornerShape(8.dp))
                        .border(1.dp, palette.border, RoundedCornerShape(8.dp))
                        .padding(9.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val applyArgsAction = {
                        val trimmed = customArgsInput.trim()
                        val next = s.copy(dpiActiveEngine = "BYEDPI", byeDpiArgs = trimmed, zapretEnabled = false)
                        controller.updateSettings(next)
                        if (next.byeDpiEnabled) {
                            scope.launch(Dispatchers.IO) {
                                controller.syncDpiEngine(next)
                                if (controller.running) controller.reloadIfRunning()
                            }
                        }
                    }
                    OutlinedTextField(
                        value = customArgsInput,
                        onValueChange = { customArgsInput = it },
                        label = { Text("Аргументы ByeDPI (поддерживается {sni})", fontSize = 10.5.sp) },
                        textStyle = TextStyle(fontFamily = DesktopMonoFont, fontSize = 11.5.sp, color = palette.textPrimary),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Button(onClick = { applyArgsAction() }) { Text("Применить аргументы", fontSize = 10.5.sp) }
                        OutlinedButton(onClick = {
                            savePresetName = "Мой пресет ${s.byeDpiCustomPresets.size + 1}"
                            showSavePresetDialog = true
                        }) { Text("💾 Сохранить как пресет", fontSize = 10.5.sp) }
                    }
                }
            }

            // Сворачиваемая панель папки и версий Zapret
            if (showZapretFolderPanel) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(palette.surface, RoundedCornerShape(8.dp))
                        .border(1.dp, palette.border, RoundedCornerShape(8.dp))
                        .padding(9.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val browseZapretAction = {
                        val chooser = JFileChooser(File(zapretPathInput).takeIf { it.exists() } ?: DesktopDirs.appDir).apply {
                            fileSelectionMode = JFileChooser.DIRECTORIES_ONLY
                        }
                        if (chooser.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) {
                            val resolved = controller.zapretManager.resolveEffectiveDir(chooser.selectedFile)
                            zapretPathInput = resolved.absolutePath
                            controller.updateSettings(s.copy(zapretDirPath = zapretPathInput))
                            zapretVersionInfo = ZapretVersionInfo(
                                installedVersion = controller.zapretManager.readInstalledVersion(resolved),
                                folderExists = resolved.exists()
                            )
                            zapretStrategies = controller.zapretManager.listStrategies(resolved)
                        }
                    }
                    val applyZapretPathAction = {
                        val resolved = controller.zapretManager.resolveEffectiveDir(File(zapretPathInput.trim()))
                        zapretPathInput = resolved.absolutePath
                        controller.updateSettings(s.copy(zapretDirPath = resolved.absolutePath))
                        zapretVersionInfo = ZapretVersionInfo(
                            installedVersion = controller.zapretManager.readInstalledVersion(resolved),
                            folderExists = resolved.exists()
                        )
                        zapretStrategies = controller.zapretManager.listStrategies(resolved)
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = zapretPathInput,
                            onValueChange = { zapretPathInput = it },
                            label = { Text("Папка zapret (по умолчанию ./zapret)", fontSize = 10.sp) },
                            singleLine = true,
                            textStyle = TextStyle(fontFamily = DesktopMonoFont, fontSize = 11.sp, color = palette.textPrimary),
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedButton(onClick = browseZapretAction) { Text("Обзор…", fontSize = 10.5.sp) }
                        Button(onClick = applyZapretPathAction) { Text("ОК", fontSize = 10.5.sp) }
                    }
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        OutlinedButton(
                            enabled = !byeDpiTesting,
                            onClick = {
                                scope.launch(Dispatchers.IO) {
                                    byeDpiBusyMsg = "Проверка обновлений Zapret..."
                                    zapretVersionInfo = controller.zapretManager.checkLatestVersion(s.resolvedZapretDir())
                                    byeDpiBusyMsg = ""
                                }
                            }
                        ) { Text("Проверить версии", fontSize = 10.5.sp) }
                        Button(
                            enabled = !byeDpiTesting,
                            onClick = {
                                scope.launch(Dispatchers.IO) {
                                    controller.zapretManager.installOrUpdate(s.resolvedZapretDir(), "latest") { msg -> byeDpiBusyMsg = msg }
                                    zapretVersionInfo = controller.zapretManager.checkLatestVersion(s.resolvedZapretDir())
                                    zapretStrategies = controller.zapretManager.listStrategies(s.resolvedZapretDir())
                                    byeDpiBusyMsg = ""
                                }
                            }
                        ) { Text("Обновить Zapret", fontSize = 10.5.sp) }
                        OutlinedButton(
                            enabled = !byeDpiTesting,
                            onClick = {
                                scope.launch(Dispatchers.IO) {
                                    controller.zapretManager.installOrUpdate(s.resolvedZapretDir(), ZapretManager.RECOMMENDED_VERSION) { msg -> byeDpiBusyMsg = msg }
                                    zapretVersionInfo = ZapretVersionInfo(
                                        installedVersion = controller.zapretManager.readInstalledVersion(s.resolvedZapretDir()),
                                        folderExists = true,
                                        message = "Установлена рекомендуемая v${ZapretManager.RECOMMENDED_VERSION}"
                                    )
                                    zapretStrategies = controller.zapretManager.listStrategies(s.resolvedZapretDir())
                                    byeDpiBusyMsg = ""
                                }
                            }
                        ) { Text("Рек. v${ZapretManager.RECOMMENDED_VERSION}", fontSize = 10.5.sp) }
                    }
                    if (zapretVersionInfo.message.isNotBlank()) {
                        Text(zapretVersionInfo.message, fontSize = 10.5.sp, color = if (zapretVersionInfo.hasUpdate) palette.warning else palette.textSecondary)
                    }
                }
            }

            // =========================================================================
            // БЛОК А: Сворачиваемый список стратегий (ByeDPI + Zapret) — БЕЗ внутреннего скролла
            // =========================================================================
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(palette.surface, RoundedCornerShape(8.dp))
                    .border(1.dp, palette.border, RoundedCornerShape(8.dp))
                    .padding(9.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(6.dp))
                        .clickable { controller.homeStrategiesExpanded = !controller.homeStrategiesExpanded },
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "Список стратегий ($totalStrategiesCount · ★ $totalFavoritesCount)",
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = palette.textPrimary
                        )
                        Text(
                            text = if (s.isZapretActiveStrategy) {
                                "Активна: [Zapret] ${s.zapretStrategy.removeSuffix(".bat")} · ByeDPI: ${allPresets.size}, Zapret: ${zapretStrategies.size}"
                            } else {
                                "Активна: [ByeDPI] $activePresetTitle · ByeDPI: ${allPresets.size}, Zapret: ${zapretStrategies.size}"
                            },
                            fontSize = 10.sp,
                            fontFamily = DesktopMonoFont,
                            color = palette.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    OutlinedButton(onClick = { controller.homeStrategiesExpanded = !controller.homeStrategiesExpanded }) {
                        Text(if (controller.homeStrategiesExpanded) "Свернуть ▴" else "Развернуть ▾", fontSize = 10.sp)
                    }
                }

                if (controller.homeStrategiesExpanded) {
                    HorizontalDivider(color = palette.divider)
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        listOf(
                            0 to "Все ($totalStrategiesCount)",
                            1 to "★ Избранные ($totalFavoritesCount)",
                            2 to "ByeDPI (${allPresets.size})",
                            3 to "Zapret (${zapretStrategies.size})",
                            4 to "Недавние (${s.byeDpiRecentPresets.size + s.zapretRecentStrategies.size})"
                        ).forEach { (idx, lbl) ->
                            val act = strategyListFilter == idx
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(if (act) palette.primary else palette.editorBg)
                                    .border(1.dp, if (act) palette.primary else palette.border, RoundedCornerShape(5.dp))
                                    .clickable { strategyListFilter = idx }
                                    .padding(horizontal = 7.dp, vertical = 4.dp)
                            ) { Text(lbl, fontSize = 10.sp, color = if (act) palette.primaryContent else palette.textPrimary) }
                        }
                        OutlinedButton(
                            enabled = !syncingGithub,
                            onClick = {
                                syncingGithub = true
                                byeDpiBusyMsg = "Синхронизация стратегий ByeDPI с GitHub..."
                                scope.launch(Dispatchers.IO) {
                                    val res = DesktopByeDpiManager.syncPresetsFromGithub()
                                    res.onSuccess { synced ->
                                        controller.updateSettings(controller.settings.copy(byeDpiSyncedPresets = synced))
                                        byeDpiBusyMsg = "Синхронизировано стратегий с GitHub: ${synced.size}"
                                    }.onFailure { err ->
                                        byeDpiBusyMsg = "Ошибка синхронизации GitHub: ${err.message}"
                                    }
                                    syncingGithub = false
                                }
                            }
                        ) { Text(if (syncingGithub) "Синхр..." else "↻ Синхр. GitHub", fontSize = 10.sp) }
                    }
                    OutlinedTextField(
                        value = strategySearchQuery,
                        onValueChange = { strategySearchQuery = it },
                        label = { Text("Фильтр по названию или флагам стратегии", fontSize = 10.sp) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    val qLow = strategySearchQuery.trim().lowercase()
                    val visibleBye = remember(allPresets, favoritePresets, s.byeDpiRecentPresets, strategyListFilter, qLow) {
                        val base = when (strategyListFilter) {
                            0, 2 -> allPresets
                            1 -> favoritePresets
                            4 -> s.byeDpiRecentPresets
                            else -> emptyList()
                        }
                        if (qLow.isEmpty()) base else base.filter {
                            it.title.lowercase().contains(qLow) || it.args.lowercase().contains(qLow)
                        }
                    }
                    val visibleZap = remember(zapretStrategies, favoriteZapretStrategies, s.zapretRecentStrategies, strategyListFilter, qLow) {
                        val base = when (strategyListFilter) {
                            0, 3 -> zapretStrategies
                            1 -> favoriteZapretStrategies
                            4 -> s.zapretRecentStrategies.mapNotNull { fn ->
                                zapretStrategies.firstOrNull { it.fileName.equals(fn, ignoreCase = true) }
                            }
                            else -> emptyList()
                        }
                        if (qLow.isEmpty()) base else base.filter {
                            it.displayName.lowercase().contains(qLow) || it.fileName.lowercase().contains(qLow)
                        }
                    }

                    if (visibleBye.isEmpty() && visibleZap.isEmpty()) {
                        Text("По выбранному фильтру стратегий нет.", fontSize = 10.5.sp, color = palette.textMuted)
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            visibleBye.forEach { preset ->
                                val norm = DesktopByeDpiManager.normalizeStrategyTemplate(preset.args)
                                val isActive = !s.isZapretActiveStrategy && norm == currentNorm
                                val isFav = favKeySet.contains(norm)
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(if (isActive) palette.primarySoftBg else palette.editorBg)
                                        .border(1.dp, if (isActive) palette.primary else palette.border, RoundedCornerShape(6.dp))
                                        .clickable { applyByeDpiStrategy(preset, s.byeDpiSni, enableNow = s.byeDpiEnabled) }
                                        .padding(horizontal = 8.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = "[ByeDPI]",
                                        fontSize = 9.5.sp,
                                        fontFamily = DesktopMonoFont,
                                        fontWeight = FontWeight.Bold,
                                        color = palette.primary
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = preset.title,
                                            fontSize = 11.sp,
                                            fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium,
                                            color = if (isActive) palette.primary else palette.textPrimary
                                        )
                                        Text(
                                            text = preset.args,
                                            fontSize = 9.5.sp,
                                            fontFamily = DesktopMonoFont,
                                            color = palette.textMuted,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Text(
                                        text = if (isFav) "★" else "☆",
                                        fontSize = 12.sp,
                                        color = if (isFav) palette.warning else palette.textMuted,
                                        modifier = Modifier
                                            .clickable { toggleByeDpiFavorite(preset) }
                                            .padding(horizontal = 4.dp)
                                    )
                                    if (preset.isCustom) {
                                        Text(
                                            text = "✕",
                                            fontSize = 11.sp,
                                            color = palette.danger,
                                            modifier = Modifier
                                                .clickable {
                                                    controller.updateSettings(
                                                        s.copy(byeDpiCustomPresets = s.byeDpiCustomPresets.filterNot {
                                                            DesktopByeDpiManager.normalizeStrategyTemplate(it.args) == norm && it.title == preset.title
                                                        })
                                                    )
                                                }
                                                .padding(horizontal = 4.dp)
                                        )
                                    }
                                }
                            }
                            visibleZap.forEach { st ->
                                val isActive = s.isZapretActiveStrategy && s.zapretStrategy.equals(st.fileName, ignoreCase = true)
                                val isFav = st.fileName.lowercase() in favZapretSet
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(if (isActive) palette.primarySoftBg else palette.editorBg)
                                        .border(1.dp, if (isActive) palette.primary else palette.border, RoundedCornerShape(6.dp))
                                        .clickable { applyZapretStrategy(st, enableNow = s.byeDpiEnabled) }
                                        .padding(horizontal = 8.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = "[Zapret]",
                                        fontSize = 9.5.sp,
                                        fontFamily = DesktopMonoFont,
                                        fontWeight = FontWeight.Bold,
                                        color = palette.warning
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = st.displayName,
                                            fontSize = 11.sp,
                                            fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium,
                                            color = if (isActive) palette.primary else palette.textPrimary
                                        )
                                        Text(
                                            text = st.fileName,
                                            fontSize = 9.5.sp,
                                            fontFamily = DesktopMonoFont,
                                            color = palette.textMuted,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Text(
                                        text = if (isFav) "★" else "☆",
                                        fontSize = 12.sp,
                                        color = if (isFav) palette.warning else palette.textMuted,
                                        modifier = Modifier
                                            .clickable { toggleZapretFavorite(st.fileName) }
                                            .padding(horizontal = 4.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // =========================================================================
            // БЛОК Б: Сворачиваемый список Fake SNI — БЕЗ внутреннего скролла и БЕЗ отдельной кнопки «Тест SNI»
            // =========================================================================
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(palette.surface, RoundedCornerShape(8.dp))
                    .border(1.dp, palette.border, RoundedCornerShape(8.dp))
                    .padding(9.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(6.dp))
                        .clickable { controller.homeSniListExpanded = !controller.homeSniListExpanded },
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "Список Fake SNI (${allSnis.size} · ★ ${s.byeDpiFavoriteSnis.size})",
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = palette.textPrimary
                        )
                        Text(
                            text = buildString {
                                append("Выбран: ${s.byeDpiSni}")
                                bestSniPair?.let { append(" · Лучший по тесту: ${it.key} (${it.value}/${activeTestSites.size})") }
                            },
                            fontSize = 10.sp,
                            fontFamily = DesktopMonoFont,
                            color = palette.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    OutlinedButton(onClick = { controller.homeSniListExpanded = !controller.homeSniListExpanded }) {
                        Text(if (controller.homeSniListExpanded) "Свернуть ▴" else "Развернуть ▾", fontSize = 10.sp)
                    }
                }

                if (controller.homeSniListExpanded) {
                    HorizontalDivider(color = palette.divider)
                    val addSniAction = {
                        val added = customSniInput.trim()
                        if (added.isNotBlank()) {
                            customSniInput = ""
                            val next = s.copy(
                                byeDpiSni = added,
                                byeDpiCustomSnis = (s.byeDpiCustomSnis + added).distinct()
                            )
                            controller.updateSettings(next)
                            if (next.byeDpiEnabled && !next.isZapretActiveStrategy) {
                                scope.launch(Dispatchers.IO) { controller.syncDpiEngine(next) }
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = customSniInput,
                            onValueChange = { customSniInput = it },
                            label = { Text("Добавить свой SNI (например eh.vk.com)", fontSize = 10.sp) },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedButton(enabled = customSniInput.isNotBlank(), onClick = { addSniAction() }) {
                            Text("+ SNI", fontSize = 10.5.sp)
                        }
                    }

                    // Естественная высота сетки SNI без встроенного скролла
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        val totalTestCount = activeTestSites.size
                        allSnis.chunked(if (isCompact) 2 else 3).forEach { rowSnis ->
                            Row(horizontalArrangement = Arrangement.spacedBy(5.dp), modifier = Modifier.fillMaxWidth()) {
                                rowSnis.forEach { sniItem ->
                                    val isCurrent = s.byeDpiSni.equals(sniItem, true)
                                    val isFav = s.byeDpiFavoriteSnis.contains(sniItem)
                                    val isCustom = s.byeDpiCustomSnis.contains(sniItem) && !DesktopByeDpiManager.DEFAULT_SNIS.contains(sniItem)
                                    val score = byeDpiSniScores[sniItem]
                                    Row(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(if (isCurrent) palette.primarySoftBg else palette.editorBg)
                                            .border(1.dp, if (isCurrent) palette.primary else palette.border, RoundedCornerShape(6.dp))
                                            .clickable {
                                                val next = s.copy(byeDpiSni = sniItem)
                                                controller.updateSettings(next)
                                                if (next.byeDpiEnabled && !next.isZapretActiveStrategy) {
                                                    scope.launch(Dispatchers.IO) { controller.syncDpiEngine(next) }
                                                }
                                            }
                                            .padding(horizontal = 7.dp, vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Text(
                                            text = (if (score != null) "[$score/$totalTestCount] " else "") + sniItem,
                                            fontSize = 10.5.sp,
                                            fontFamily = DesktopMonoFont,
                                            color = if (isCurrent) palette.primary else palette.textPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Text(
                                            text = if (isFav) "★" else "☆",
                                            fontSize = 12.sp,
                                            color = if (isFav) palette.warning else palette.textMuted,
                                            modifier = Modifier.clickable {
                                                val nextFavs = if (isFav) s.byeDpiFavoriteSnis - sniItem else s.byeDpiFavoriteSnis + sniItem
                                                controller.updateSettings(s.copy(byeDpiFavoriteSnis = nextFavs))
                                            }
                                        )
                                        if (isCustom) {
                                            Text(
                                                text = "✕",
                                                fontSize = 10.sp,
                                                color = palette.danger,
                                                modifier = Modifier.clickable {
                                                    controller.updateSettings(s.copy(byeDpiCustomSnis = s.byeDpiCustomSnis - sniItem))
                                                }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // =========================================================================
            // БЛОК В: Сворачиваемый Единый интерфейс тестирования (Стратегии + SNI + Целевые сайты + Детальные результаты)
            // =========================================================================
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(palette.surface, RoundedCornerShape(8.dp))
                    .border(1.dp, if (byeDpiTesting) palette.primary else palette.border, RoundedCornerShape(8.dp))
                    .padding(9.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(6.dp))
                        .clickable { controller.homeTesterExpanded = !controller.homeTesterExpanded },
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "⚡ Единый интерфейс тестирования (Стратегии + SNI)",
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = palette.textPrimary
                        )
                        Text(
                            text = if (byeDpiTesting && byeDpiBusyMsg.isNotBlank()) byeDpiBusyMsg else lastTestPreviewText,
                            fontSize = 10.sp,
                            fontFamily = DesktopMonoFont,
                            color = if (byeDpiTesting) palette.primary else palette.textSecondary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    OutlinedButton(onClick = { controller.homeTesterExpanded = !controller.homeTesterExpanded }) {
                        Text(if (controller.homeTesterExpanded) "Свернуть ▴" else "Развернуть ▾", fontSize = 10.sp)
                    }
                }

                if (controller.homeTesterExpanded) {
                    HorizontalDivider(color = palette.divider)

                    // Подблок В1: Сворачиваемые целевые сайты тестирования (БЕЗ внутреннего скролла)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(palette.editorBg, RoundedCornerShape(7.dp))
                            .border(1.dp, palette.border, RoundedCornerShape(7.dp))
                            .padding(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(5.dp))
                                .clickable { controller.homeTestSitesExpanded = !controller.homeTestSitesExpanded },
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                Text(
                                    text = "🌐 Целевые сайты тестирования (${activeTestSites.size})",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = palette.textPrimary
                                )
                                if (!controller.homeTestSitesExpanded) {
                                    Text(
                                        text = activeTestSites.take(4).joinToString(", ") { ZapretManager.displaySiteName(it) } +
                                            if (activeTestSites.size > 4) " (+${activeTestSites.size - 4})" else "",
                                        fontSize = 9.5.sp,
                                        fontFamily = DesktopMonoFont,
                                        color = palette.textMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            Text(
                                text = if (controller.homeTestSitesExpanded) "Свернуть ▴" else "Изменить ▾",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.primary
                            )
                        }
                        if (controller.homeTestSitesExpanded) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                OutlinedTextField(
                                    value = newTestSiteInput,
                                    onValueChange = { newTestSiteInput = it },
                                    label = { Text("Добавить сайт (например youtube.com)", fontSize = 10.sp) },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedButton(
                                    enabled = newTestSiteInput.isNotBlank() && !byeDpiTesting,
                                    onClick = {
                                        val clean = newTestSiteInput.trim()
                                        if (clean.isNotEmpty()) {
                                            controller.updateSettings(s.copy(dpiTestSites = (activeTestSites + clean).distinct()))
                                            newTestSiteInput = ""
                                        }
                                    }
                                ) { Text("+ Сайт", fontSize = 10.sp) }
                                TextButton(
                                    enabled = !byeDpiTesting,
                                    onClick = { controller.updateSettings(s.copy(dpiTestSites = emptyList())) }
                                ) { Text("Сброс", fontSize = 10.sp) }
                            }
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                                verticalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                activeTestSites.forEach { site ->
                                    Row(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(5.dp))
                                            .background(palette.surface)
                                            .border(1.dp, palette.border, RoundedCornerShape(5.dp))
                                            .padding(horizontal = 7.dp, vertical = 3.dp),
                                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = ZapretManager.displaySiteName(site),
                                            fontSize = 10.sp,
                                            fontFamily = DesktopMonoFont,
                                            color = palette.textPrimary
                                        )
                                        if (activeTestSites.size > 1 && !byeDpiTesting) {
                                            Text(
                                                text = "✕",
                                                fontSize = 9.5.sp,
                                                color = palette.danger,
                                                modifier = Modifier.clickable {
                                                    controller.updateSettings(s.copy(dpiTestSites = activeTestSites.filterNot { it == site }))
                                                }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Охват тестирования (включая «Только SNI» вместо отдельной кнопки)
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Text("Охват:", fontSize = 11.sp, color = palette.textSecondary, modifier = Modifier.align(Alignment.CenterVertically))
                        listOf(
                            DesktopUnifiedTestScope.ALL to "Все ($totalStrategiesCount)",
                            DesktopUnifiedTestScope.FAVORITES to "★ Избранные ($totalFavoritesCount)",
                            DesktopUnifiedTestScope.BYEDPI_ONLY to "Только ByeDPI (${allPresets.size})",
                            DesktopUnifiedTestScope.ZAPRET_ONLY to "Только Zapret (${zapretStrategies.size})",
                            DesktopUnifiedTestScope.CURRENT to "Текущая",
                            DesktopUnifiedTestScope.SNI_ONLY to "Только SNI (${allSnis.size})"
                        ).forEach { (sc, lbl) ->
                            val active = unifiedScope == sc
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(if (active) palette.primary else palette.editorBg)
                                    .border(1.dp, if (active) palette.primary else palette.border, RoundedCornerShape(5.dp))
                                    .clickable(enabled = !byeDpiTesting) { unifiedScope = sc }
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                            ) { Text(lbl, fontSize = 10.5.sp, color = if (active) palette.primaryContent else palette.textPrimary) }
                        }
                    }

                    // Охват SNI
                    if (unifiedScope != DesktopUnifiedTestScope.ZAPRET_ONLY) {
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            verticalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Text("SNI:", fontSize = 11.sp, color = palette.textSecondary, modifier = Modifier.align(Alignment.CenterVertically))
                            listOf(
                                DesktopByeDpiSniMode.CURRENT to "Текущий (${s.byeDpiSni})",
                                DesktopByeDpiSniMode.FAVORITES to "★ Избранные (${s.byeDpiFavoriteSnis.size})",
                                DesktopByeDpiSniMode.ALL to "Все (${allSnis.size})"
                            ).forEach { (sm, lbl) ->
                                val active = byeDpiSniMode == sm
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(5.dp))
                                        .background(if (active) palette.primary else palette.editorBg)
                                        .border(1.dp, if (active) palette.primary else palette.border, RoundedCornerShape(5.dp))
                                        .clickable(enabled = !byeDpiTesting) { byeDpiSniMode = sm }
                                        .padding(horizontal = 8.dp, vertical = 4.dp)
                                ) { Text(lbl, fontSize = 10.5.sp, color = if (active) palette.primaryContent else palette.textPrimary) }
                            }
                        }
                    }

                    // Этап замера скорости + кнопка Старт / Стоп
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (unifiedScope != DesktopUnifiedTestScope.SNI_ONLY) {
                            Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text("Скорость (топ движка):", fontSize = 11.sp, color = palette.textSecondary)
                                listOf(-1 to "Выкл", 3 to "Т3", 5 to "Т5", 10 to "Т10", 0 to "Все").forEach { (cnt, lbl) ->
                                    val active = byeDpiSpeedTop == cnt
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(5.dp))
                                            .background(if (active) palette.primary else palette.editorBg)
                                            .border(1.dp, if (active) palette.primary else palette.border, RoundedCornerShape(5.dp))
                                            .clickable(enabled = !byeDpiTesting) { byeDpiSpeedTop = cnt }
                                            .padding(horizontal = 8.dp, vertical = 4.dp)
                                    ) { Text(lbl, fontSize = 10.5.sp, color = if (active) palette.primaryContent else palette.textPrimary) }
                                }
                            }
                        }
                        if (byeDpiTesting) {
                            Button(
                                colors = ButtonDefaults.buttonColors(containerColor = palette.danger, contentColor = Color.White),
                                onClick = {
                                    byeDpiCancelFlag.set(true)
                                    byeDpiBusyMsg = "Остановка тестирования..."
                                }
                            ) { Text("⏹ Стоп", fontSize = 11.sp) }
                        } else {
                            Button(
                                onClick = {
                                    if (unifiedScope == DesktopUnifiedTestScope.SNI_ONLY) {
                                        val snisToRun = when (byeDpiSniMode) {
                                            DesktopByeDpiSniMode.FAVORITES -> s.byeDpiFavoriteSnis.ifEmpty { allSnis }
                                            else -> allSnis
                                        }
                                        val flag = AtomicBoolean(false)
                                        byeDpiCancelFlag = flag
                                        byeDpiTesting = true
                                        byeDpiProgressDone = 0
                                        byeDpiProgressTotal = snisToRun.size.coerceAtLeast(1)
                                        byeDpiResultsTab = 1
                                        controller.homeTestResultsExpanded = true
                                        scope.launch(Dispatchers.IO) {
                                            val scores = controller.byeDpiManager.testSnis(
                                                currentArgs = s.byeDpiArgs,
                                                snis = snisToRun,
                                                sites = activeTestSites,
                                                cancelFlag = flag
                                            ) { msg -> byeDpiBusyMsg = msg }
                                            val mergedScores = controller.lastDpiSniScores + scores
                                            controller.saveDpiTestCache(controller.lastDpiTestResults, mergedScores)
                                            byeDpiTesting = false
                                            byeDpiBusyMsg = if (flag.get()) "Тест SNI остановлен" else "Тест SNI завершён (${scores.size} доменов)"
                                        }
                                        return@Button
                                    }

                                    val targetByePresets: List<DesktopByeDpiPreset> = when (unifiedScope) {
                                        DesktopUnifiedTestScope.ALL, DesktopUnifiedTestScope.BYEDPI_ONLY -> allPresets
                                        DesktopUnifiedTestScope.FAVORITES -> favoritePresets
                                        DesktopUnifiedTestScope.ZAPRET_ONLY -> emptyList()
                                        DesktopUnifiedTestScope.CURRENT -> if (!s.isZapretActiveStrategy) listOf(DesktopByeDpiPreset(activePresetTitle, s.byeDpiArgs)) else emptyList()
                                        DesktopUnifiedTestScope.SNI_ONLY -> emptyList()
                                    }
                                    val targetZapret: List<ZapretStrategyItem> = when (unifiedScope) {
                                        DesktopUnifiedTestScope.ALL, DesktopUnifiedTestScope.ZAPRET_ONLY -> zapretStrategies
                                        DesktopUnifiedTestScope.FAVORITES -> favoriteZapretStrategies
                                        DesktopUnifiedTestScope.BYEDPI_ONLY, DesktopUnifiedTestScope.SNI_ONLY -> emptyList()
                                        DesktopUnifiedTestScope.CURRENT -> if (s.isZapretActiveStrategy) {
                                            zapretStrategies.filter { it.fileName.equals(s.zapretStrategy, ignoreCase = true) }.ifEmpty { zapretStrategies.take(1) }
                                        } else emptyList()
                                    }
                                    if (targetZapret.isNotEmpty() && DesktopPlatform.isWindows && !controller.isAdmin) {
                                        scope.launch(Dispatchers.IO) {
                                            byeDpiBusyMsg = "Для пакетного теста Zapret на Windows нужны права администратора (UAC) — перезапуск..."
                                            if (DesktopPlatform.relaunchAsAdmin()) {
                                                controller.shutdown()
                                                kotlin.system.exitProcess(0)
                                            } else {
                                                byeDpiBusyMsg = "Запрос UAC отклонён — выберите «Только ByeDPI» или перезапустите от администратора"
                                            }
                                        }
                                        return@Button
                                    }
                                    val targetSnis = when (byeDpiSniMode) {
                                        DesktopByeDpiSniMode.CURRENT -> listOf(s.byeDpiSni.ifBlank { DesktopByeDpiManager.DEFAULT_FAKE_SNI })
                                        DesktopByeDpiSniMode.FAVORITES -> s.byeDpiFavoriteSnis.ifEmpty { listOf(s.byeDpiSni) }
                                        DesktopByeDpiSniMode.ALL -> allSnis
                                    }
                                    val flag = AtomicBoolean(false)
                                    byeDpiCancelFlag = flag
                                    byeDpiTesting = true
                                    byeDpiProgressDone = 0
                                    byeDpiProgressTotal = (targetByePresets.size + targetZapret.size).coerceAtLeast(1)
                                    byeDpiResultsTab = 0
                                    controller.homeTestResultsExpanded = true
                                    scope.launch(Dispatchers.IO) {
                                        controller.byeDpiManager.stop()
                                        controller.zapretManager.stop(silent = true)
                                        var accSniScores = controller.lastDpiSniScores
                                        val finalRes = controller.byeDpiManager.runUnifiedDpiTester(
                                            byeDpiPresets = targetByePresets,
                                            zapretStrategies = targetZapret,
                                            zapretDir = s.resolvedZapretDir(),
                                            zapretManager = controller.zapretManager,
                                            snis = targetSnis,
                                            fallbackSni = s.byeDpiSni,
                                            sites = activeTestSites,
                                            speedTopCount = byeDpiSpeedTop,
                                            cancelFlag = flag,
                                            onLog = { lvl, m -> controller.addLog(lvl, "DpiTest", m) }
                                        ) { done, total, status, liveResults, liveSniScores ->
                                            byeDpiProgressDone = done
                                            byeDpiProgressTotal = total
                                            byeDpiBusyMsg = status
                                            controller.lastDpiTestResults = liveResults
                                            if (liveSniScores.isNotEmpty()) {
                                                accSniScores = accSniScores + liveSniScores
                                                controller.lastDpiSniScores = accSniScores
                                            }
                                        }
                                        controller.saveDpiTestCache(finalRes, accSniScores)
                                        val freshSettings = controller.settings
                                        controller.syncDpiEngine(freshSettings)
                                        byeDpiTesting = false
                                        if (flag.get()) {
                                            byeDpiBusyMsg = "Тест остановлен пользователем (результаты сохранены)"
                                        }
                                    }
                                }
                            ) {
                                Text(
                                    if (unifiedScope == DesktopUnifiedTestScope.SNI_ONLY) "▶ Запустить тест SNI" else "▶ Запустить тестирование",
                                    fontSize = 11.sp
                                )
                            }
                        }
                    }

                    if (byeDpiTesting && byeDpiProgressTotal > 0) {
                        LinearProgressIndicator(
                            progress = { (byeDpiProgressDone.toFloat() / byeDpiProgressTotal.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)),
                            color = palette.primary,
                            trackColor = palette.border
                        )
                    }
                    if (byeDpiBusyMsg.isNotBlank()) {
                        Text(byeDpiBusyMsg, fontSize = 10.5.sp, fontFamily = DesktopMonoFont, color = palette.primary)
                    }

                    // =========================================================================
                    // Подблок В2: Сворачиваемые детальные результаты тестирования (БЕЗ внутреннего скролла, с сохранением, сортировкой и фильтрацией)
                    // =========================================================================
                    if (unifiedTestResults.isNotEmpty() || byeDpiSniScores.isNotEmpty()) {
                        val availableSiteDomains = remember(unifiedTestResults, activeTestSites) {
                            val fromResults = unifiedTestResults.flatMap { r -> r.siteChecks.map { it.domain } }.distinct()
                            fromResults.ifEmpty { activeTestSites.map { ZapretManager.displaySiteName(it) }.distinct() }
                        }
                        val filteredSortedResults = remember(unifiedTestResults, requiredSiteFilters, resultsEngineFilter, resultsSortMode) {
                            val base = unifiedTestResults.filter { res ->
                                (resultsEngineFilter == null || res.engine == resultsEngineFilter) &&
                                    res.matchesRequiredSites(requiredSiteFilters)
                            }
                            when (resultsSortMode) {
                                DesktopDpiResultSort.SCORE -> base.sortedWith(
                                    compareByDescending<DesktopUnifiedDpiResult> { it.scorePercent }
                                        .thenByDescending { it.passed }
                                        .thenByDescending { it.speedMbps ?: -1.0 }
                                        .thenBy { it.avgLatencyForSites(requiredSiteFilters) }
                                )
                                DesktopDpiResultSort.LATENCY -> base.sortedWith(
                                    compareBy<DesktopUnifiedDpiResult> { if (it.passed <= 0) Int.MAX_VALUE else it.avgLatencyForSites(requiredSiteFilters) }
                                        .thenByDescending { it.scorePercent }
                                        .thenByDescending { it.speedMbps ?: -1.0 }
                                )
                                DesktopDpiResultSort.SPEED -> base.sortedWith(
                                    compareByDescending<DesktopUnifiedDpiResult> { it.speedMbps ?: -1.0 }
                                        .thenByDescending { it.scorePercent }
                                        .thenBy { it.avgLatencyForSites(requiredSiteFilters) }
                                )
                            }
                        }

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(palette.editorBg, RoundedCornerShape(7.dp))
                                .border(1.dp, palette.border, RoundedCornerShape(7.dp))
                                .padding(8.dp),
                            verticalArrangement = Arrangement.spacedBy(7.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(5.dp))
                                    .clickable { controller.homeTestResultsExpanded = !controller.homeTestResultsExpanded },
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                    Text(
                                        text = "📊 Детальные результаты тестирования" +
                                            (if (savedTestTimeLabel.isNotBlank()) " ($savedTestTimeLabel)" else ""),
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = palette.textPrimary
                                    )
                                    Text(
                                        text = lastTestPreviewText,
                                        fontSize = 9.5.sp,
                                        fontFamily = DesktopMonoFont,
                                        color = palette.textSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                    if (!byeDpiTesting && controller.homeTestResultsExpanded) {
                                        TextButton(onClick = {
                                            requiredSiteFilters = emptySet()
                                            controller.clearDpiTestCache()
                                        }) { Text("Очистить", fontSize = 10.sp, color = palette.danger) }
                                    }
                                    Text(
                                        text = if (controller.homeTestResultsExpanded) "Свернуть ▴" else "Развернуть ▾",
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = palette.primary
                                    )
                                }
                            }

                            if (controller.homeTestResultsExpanded) {
                                HorizontalDivider(color = palette.divider)
                                // Вкладки: Стратегии / Рейтинг SNI
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    listOf(
                                        0 to "Стратегии (${filteredSortedResults.size}/${unifiedTestResults.size})",
                                        1 to "Рейтинг SNI (${byeDpiSniScores.size})"
                                    ).forEach { (tabIdx, lbl) ->
                                        val active = byeDpiResultsTab == tabIdx
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(if (active) palette.primarySoftBg else palette.surface)
                                                .border(1.dp, if (active) palette.primary else palette.border, RoundedCornerShape(6.dp))
                                                .clickable { byeDpiResultsTab = tabIdx }
                                                .padding(horizontal = 10.dp, vertical = 4.dp)
                                        ) {
                                            Text(lbl, fontSize = 10.5.sp, fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal, color = if (active) palette.primary else palette.textSecondary)
                                        }
                                    }
                                }

                                if (byeDpiResultsTab == 0) {
                                    // Сортировка и фильтр по движку
                                    FlowRow(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                                        verticalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        Text("Сортировка:", fontSize = 10.sp, color = palette.textSecondary, modifier = Modifier.align(Alignment.CenterVertically))
                                        DesktopDpiResultSort.entries.forEach { sm ->
                                            val active = resultsSortMode == sm
                                            Box(
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(5.dp))
                                                    .background(if (active) palette.primary else palette.surface)
                                                    .border(1.dp, if (active) palette.primary else palette.border, RoundedCornerShape(5.dp))
                                                    .clickable { resultsSortMode = sm }
                                                    .padding(horizontal = 7.dp, vertical = 3.dp)
                                            ) { Text(sm.label, fontSize = 10.sp, color = if (active) palette.primaryContent else palette.textPrimary) }
                                        }
                                        Text("· Движок:", fontSize = 10.sp, color = palette.textSecondary, modifier = Modifier.align(Alignment.CenterVertically))
                                        listOf<Pair<DesktopDpiEngineType?, String>>(
                                            null to "Все",
                                            DesktopDpiEngineType.BYEDPI to "ByeDPI",
                                            DesktopDpiEngineType.ZAPRET to "Zapret"
                                        ).forEach { (eng, lbl) ->
                                            val active = resultsEngineFilter == eng
                                            Box(
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(5.dp))
                                                    .background(if (active) palette.primary else palette.surface)
                                                    .border(1.dp, if (active) palette.primary else palette.border, RoundedCornerShape(5.dp))
                                                    .clickable { resultsEngineFilter = eng }
                                                    .padding(horizontal = 7.dp, vertical = 3.dp)
                                            ) { Text(lbl, fontSize = 10.sp, color = if (active) palette.primaryContent else palette.textPrimary) }
                                        }
                                    }

                                    // Фильтр результатов по успешности конкретных сайтов
                                    if (availableSiteDomains.isNotEmpty()) {
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .background(palette.surface, RoundedCornerShape(7.dp))
                                                .border(1.dp, palette.border, RoundedCornerShape(7.dp))
                                                .padding(8.dp),
                                            verticalArrangement = Arrangement.spacedBy(5.dp)
                                        ) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    text = if (requiredSiteFilters.isEmpty()) {
                                                        "Фильтр по успешности сайтов (выберите нужные сайты):"
                                                    } else {
                                                        "Фильтр по сайтам (${requiredSiteFilters.size}) · Подходят: ${filteredSortedResults.size}/${unifiedTestResults.size}"
                                                    },
                                                    fontSize = 10.sp,
                                                    fontWeight = FontWeight.Medium,
                                                    color = if (requiredSiteFilters.isEmpty()) palette.textSecondary else palette.primary,
                                                    modifier = Modifier.weight(1f)
                                                )
                                                if (requiredSiteFilters.isNotEmpty()) {
                                                    Text(
                                                        text = "Сбросить ✕",
                                                        fontSize = 10.sp,
                                                        fontWeight = FontWeight.SemiBold,
                                                        color = palette.danger,
                                                        modifier = Modifier
                                                            .clip(RoundedCornerShape(4.dp))
                                                            .clickable { requiredSiteFilters = emptySet() }
                                                            .padding(horizontal = 6.dp, vertical = 2.dp)
                                                    )
                                                }
                                            }
                                            FlowRow(
                                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                                                verticalArrangement = Arrangement.spacedBy(5.dp)
                                            ) {
                                                availableSiteDomains.forEach { domain ->
                                                    val selected = domain in requiredSiteFilters
                                                    val passCountForDomain = unifiedTestResults.count { r ->
                                                        r.siteChecks.any { it.domain.equals(domain, ignoreCase = true) && it.ok }
                                                    }
                                                    Box(
                                                        modifier = Modifier
                                                            .clip(RoundedCornerShape(5.dp))
                                                            .background(if (selected) palette.primary else palette.editorBg)
                                                            .border(1.dp, if (selected) palette.primary else palette.border, RoundedCornerShape(5.dp))
                                                            .clickable {
                                                                requiredSiteFilters = if (selected) requiredSiteFilters - domain else requiredSiteFilters + domain
                                                            }
                                                            .padding(horizontal = 7.dp, vertical = 3.dp)
                                                    ) {
                                                        Text(
                                                            text = (if (selected) "✓ " else "") + "$domain ($passCountForDomain)",
                                                            fontSize = 10.sp,
                                                            fontFamily = DesktopMonoFont,
                                                            color = if (selected) palette.primaryContent else palette.textPrimary
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }

                                    // Естественная высота списка результатов БЕЗ встроенного скролла
                                    Column(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        if (filteredSortedResults.isEmpty()) {
                                            Text(
                                                "Нет стратегий, удовлетворяющих текущим фильтрам. Попробуйте сбросить фильтр сайтов или движка.",
                                                fontSize = 11.sp,
                                                color = palette.warning,
                                                modifier = Modifier.padding(4.dp)
                                            )
                                        }
                                        filteredSortedResults.forEach { res ->
                                            val rowKey = res.key
                                            val isRowExpanded = expandedResultKey == rowKey
                                            val isSpeedBusy = speedTestingKey == rowKey
                                            val isFav = when (res.engine) {
                                                DesktopDpiEngineType.BYEDPI -> res.byeDpiPreset?.let {
                                                    favKeySet.contains(DesktopByeDpiManager.normalizeStrategyTemplate(it.args))
                                                } == true
                                                DesktopDpiEngineType.ZAPRET -> res.zapretStrategy?.let {
                                                    it.fileName.lowercase() in favZapretSet
                                                } == true
                                            }
                                            val isCurrentlyActive = when (res.engine) {
                                                DesktopDpiEngineType.BYEDPI -> !s.isZapretActiveStrategy && res.byeDpiPreset != null &&
                                                    DesktopByeDpiManager.normalizeStrategyTemplate(res.byeDpiPreset.args) == currentNorm
                                                DesktopDpiEngineType.ZAPRET -> s.isZapretActiveStrategy && res.zapretStrategy != null &&
                                                    s.zapretStrategy.equals(res.zapretStrategy.fileName, ignoreCase = true)
                                            }
                                            val scoreColor = when {
                                                res.scorePercent >= 80 -> palette.success
                                                res.scorePercent >= 45 -> palette.warning
                                                else -> palette.danger
                                            }
                                            Column(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clip(RoundedCornerShape(7.dp))
                                                    .background(if (isCurrentlyActive) palette.primarySoftBg else palette.surface)
                                                    .border(1.dp, if (isCurrentlyActive) palette.primary else palette.border, RoundedCornerShape(7.dp))
                                                    .padding(horizontal = 9.dp, vertical = 6.dp),
                                                verticalArrangement = Arrangement.spacedBy(5.dp)
                                            ) {
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                                ) {
                                                    Column(
                                                        modifier = Modifier
                                                            .weight(1f)
                                                            .clickable { expandedResultKey = if (isRowExpanded) null else rowKey },
                                                        verticalArrangement = Arrangement.spacedBy(2.dp)
                                                    ) {
                                                        FlowRow(
                                                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                                                            verticalArrangement = Arrangement.spacedBy(2.dp)
                                                        ) {
                                                            Text(
                                                                text = "[${res.engine.badge}]",
                                                                fontSize = 10.sp,
                                                                fontFamily = DesktopMonoFont,
                                                                fontWeight = FontWeight.Bold,
                                                                color = if (res.engine == DesktopDpiEngineType.ZAPRET) palette.warning else palette.primary,
                                                                modifier = Modifier
                                                                    .background(
                                                                        if (res.engine == DesktopDpiEngineType.ZAPRET) palette.warning.copy(alpha = 0.14f) else palette.primarySoftBg,
                                                                        RoundedCornerShape(4.dp)
                                                                    )
                                                                    .padding(horizontal = 5.dp, vertical = 1.dp)
                                                            )
                                                            Text(res.title, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
                                                            if (res.usesSni && res.sni.isNotBlank()) {
                                                                Text(
                                                                    res.sni,
                                                                    fontSize = 10.sp,
                                                                    fontFamily = DesktopMonoFont,
                                                                    color = palette.primary,
                                                                    modifier = Modifier
                                                                        .background(palette.primarySoftBg, RoundedCornerShape(4.dp))
                                                                        .padding(horizontal = 5.dp, vertical = 1.dp)
                                                                )
                                                            }
                                                        }
                                                        Text(
                                                            text = buildString {
                                                                append("${res.passed}/${res.total} (${res.scorePercent}%) · ${res.avgLatencyForSites(requiredSiteFilters)}ms")
                                                                if (res.speedMbps != null) append(" · " + String.format(Locale.US, "%.1f Mbps", res.speedMbps))
                                                            },
                                                            fontSize = 10.5.sp,
                                                            fontFamily = DesktopMonoFont,
                                                            color = scoreColor
                                                        )
                                                    }
                                                    Box(
                                                        modifier = Modifier
                                                            .clip(RoundedCornerShape(5.dp))
                                                            .background(palette.editorBg)
                                                            .border(1.dp, palette.border, RoundedCornerShape(5.dp))
                                                            .clickable {
                                                                when (res.engine) {
                                                                    DesktopDpiEngineType.BYEDPI -> res.byeDpiPreset?.let { toggleByeDpiFavorite(it) }
                                                                    DesktopDpiEngineType.ZAPRET -> res.zapretStrategy?.let { toggleZapretFavorite(it.fileName) }
                                                                }
                                                            }
                                                            .padding(horizontal = 7.dp, vertical = 4.dp)
                                                    ) {
                                                        Text(if (isFav) "★" else "☆", fontSize = 11.5.sp, color = if (isFav) palette.warning else palette.textMuted)
                                                    }
                                                    Box(
                                                        modifier = Modifier
                                                            .clip(RoundedCornerShape(5.dp))
                                                            .background(palette.editorBg)
                                                            .border(1.dp, palette.border, RoundedCornerShape(5.dp))
                                                            .clickable(enabled = !isSpeedBusy && !byeDpiTesting) {
                                                                speedTestingKey = rowKey
                                                                scope.launch(Dispatchers.IO) {
                                                                    val spd = when (res.engine) {
                                                                        DesktopDpiEngineType.BYEDPI -> controller.byeDpiManager.testSingleStrategySpeed(res.resolvedArgs, res.sni)
                                                                        DesktopDpiEngineType.ZAPRET -> res.zapretStrategy?.let {
                                                                            controller.zapretManager.testSingleStrategySpeed(s.resolvedZapretDir(), it)
                                                                        } ?: 0.0
                                                                    }
                                                                    val freshSettings = controller.settings
                                                                    controller.syncDpiEngine(freshSettings)
                                                                    val updatedList = controller.lastDpiTestResults.map { item ->
                                                                        if (item.key == rowKey) item.copy(speedMbps = spd, speedTested = true) else item
                                                                    }
                                                                    controller.saveDpiTestCache(updatedList, controller.lastDpiSniScores)
                                                                    speedTestingKey = null
                                                                }
                                                            }
                                                            .padding(horizontal = 7.dp, vertical = 4.dp)
                                                    ) {
                                                        Text(if (isSpeedBusy) "…" else "⚡", fontSize = 11.sp, color = palette.primary)
                                                    }
                                                    Box(
                                                        modifier = Modifier
                                                            .clip(RoundedCornerShape(5.dp))
                                                            .background(palette.editorBg)
                                                            .border(1.dp, palette.border, RoundedCornerShape(5.dp))
                                                            .clickable { expandedResultKey = if (isRowExpanded) null else rowKey }
                                                            .padding(horizontal = 7.dp, vertical = 4.dp)
                                                    ) {
                                                        Text(if (isRowExpanded) "▴" else "▾", fontSize = 11.sp, color = palette.textSecondary)
                                                    }
                                                    Box(
                                                        modifier = Modifier
                                                            .clip(RoundedCornerShape(5.dp))
                                                            .background(palette.primary)
                                                            .clickable {
                                                                when (res.engine) {
                                                                    DesktopDpiEngineType.BYEDPI -> res.byeDpiPreset?.let {
                                                                        applyByeDpiStrategy(it, res.sni, enableNow = true)
                                                                    }
                                                                    DesktopDpiEngineType.ZAPRET -> res.zapretStrategy?.let {
                                                                        applyZapretStrategy(it, enableNow = true)
                                                                    }
                                                                }
                                                            }
                                                            .padding(horizontal = 8.dp, vertical = 4.dp)
                                                    ) {
                                                        Text(if (isCurrentlyActive) "Активна" else "Выбрать", fontSize = 10.5.sp, fontWeight = FontWeight.Medium, color = palette.primaryContent)
                                                    }
                                                }
                                                if (isRowExpanded) {
                                                    val detailCmd = when (res.engine) {
                                                        DesktopDpiEngineType.BYEDPI -> res.resolvedArgs
                                                        DesktopDpiEngineType.ZAPRET -> res.zapretStrategy?.winwsArgs?.joinToString(" ").orEmpty().ifBlank { res.subtitle }
                                                    }
                                                    Text(detailCmd, fontSize = 10.sp, fontFamily = DesktopMonoFont, color = palette.textMuted)
                                                    if (res.siteChecks.isNotEmpty()) {
                                                        FlowRow(
                                                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                                                            verticalArrangement = Arrangement.spacedBy(4.dp)
                                                        ) {
                                                            res.siteChecks.forEach { chk ->
                                                                val isHighlightedFilter = chk.domain in requiredSiteFilters
                                                                Text(
                                                                    text = if (chk.ok) "✓ ${chk.domain} ${chk.latencyMs}ms" else "✗ ${chk.domain}",
                                                                    fontSize = 10.sp,
                                                                    fontFamily = DesktopMonoFont,
                                                                    fontWeight = if (isHighlightedFilter) FontWeight.Bold else FontWeight.Normal,
                                                                    color = if (chk.ok) palette.success else palette.danger,
                                                                    modifier = Modifier
                                                                        .background((if (chk.ok) palette.success else palette.danger).copy(alpha = if (isHighlightedFilter) 0.24f else 0.12f), RoundedCornerShape(4.dp))
                                                                        .border(
                                                                            width = if (isHighlightedFilter) 1.dp else 0.dp,
                                                                            color = if (isHighlightedFilter) palette.primary else Color.Transparent,
                                                                            shape = RoundedCornerShape(4.dp)
                                                                        )
                                                                        .clickable {
                                                                            requiredSiteFilters = if (chk.domain in requiredSiteFilters) {
                                                                                requiredSiteFilters - chk.domain
                                                                            } else {
                                                                                requiredSiteFilters + chk.domain
                                                                            }
                                                                        }
                                                                        .padding(horizontal = 5.dp, vertical = 2.dp)
                                                                )
                                                            }
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                } else {
                                    // Естественная высота рейтинга SNI БЕЗ встроенного скролла
                                    val rankedSnis = byeDpiSniScores.entries.sortedByDescending { it.value }
                                    Column(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        if (rankedSnis.isEmpty()) {
                                            Text("Нет результатов SNI. Запустите тестирование с охватом «Только SNI» или включённым перебором SNI.", fontSize = 10.5.sp, color = palette.textMuted)
                                        }
                                        rankedSnis.forEach { (sniName, score) ->
                                            val isSel = s.byeDpiSni.equals(sniName, true)
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clip(RoundedCornerShape(6.dp))
                                                    .background(if (isSel) palette.primarySoftBg else palette.surface)
                                                    .border(1.dp, if (isSel) palette.primary else palette.border, RoundedCornerShape(6.dp))
                                                    .clickable {
                                                        val next = s.copy(byeDpiSni = sniName)
                                                        controller.updateSettings(next)
                                                        if (next.byeDpiEnabled && !next.isZapretActiveStrategy) {
                                                            scope.launch(Dispatchers.IO) { controller.syncDpiEngine(next) }
                                                        }
                                                    }
                                                    .padding(horizontal = 9.dp, vertical = 5.dp),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(sniName, fontSize = 11.5.sp, fontFamily = DesktopMonoFont, color = if (isSel) palette.primary else palette.textPrimary)
                                                Text(
                                                    "$score/${activeTestSites.size}",
                                                    fontSize = 11.sp,
                                                    fontFamily = DesktopMonoFont,
                                                    color = if (score * 2 >= activeTestSites.size) palette.success else palette.warning
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showSavePresetDialog) {
        AlertDialog(
            onDismissRequest = { showSavePresetDialog = false },
            containerColor = palette.surface,
            title = { Text("Сохранить пресет ByeDPI", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = savePresetName,
                        onValueChange = { savePresetName = it },
                        label = { Text("Название пресета", fontSize = 11.sp) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        customArgsInput.trim(),
                        fontSize = 10.5.sp,
                        fontFamily = DesktopMonoFont,
                        color = palette.textMuted
                    )
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextButton(onClick = { showSavePresetDialog = false }) { Text("Отмена") }
                    Button(
                        enabled = savePresetName.isNotBlank() && customArgsInput.isNotBlank(),
                        onClick = {
                            val preset = DesktopByeDpiPreset(
                                title = savePresetName.trim(),
                                args = customArgsInput.trim(),
                                description = "Пользовательский пресет",
                                isCustom = true
                            )
                            val nextCustom = (listOf(preset) + s.byeDpiCustomPresets.filterNot { it.title == preset.title })
                            controller.updateSettings(s.copy(byeDpiCustomPresets = nextCustom, byeDpiArgs = preset.args))
                            showSavePresetDialog = false
                        }
                    ) { Text("Сохранить") }
                }
            }
        )
    }
}

@Composable
private fun DesktopDashboardPwdttCard(
    controller: DesktopAppController,
    palette: DesktopPalette
) {
    val isCompact = LocalCompactMode.current
    val s = controller.settings
    val scope = rememberCoroutineScope()
    var pwdttExpanded by remember { mutableStateOf(false) }
    var linkInput by remember(s.pwdttLink) { mutableStateOf(s.pwdttLink) }
    var portInput by remember(s.pwdttPort) { mutableStateOf(s.pwdttPort.toString()) }
    var workersInput by remember(s.pwdttWorkers) { mutableStateOf(s.pwdttWorkers.toString()) }
    var newPwdttRuleType by remember { mutableStateOf("DOMAIN-SUFFIX") }
    var newPwdttRuleValue by remember { mutableStateOf("") }

    val pwdttRules = remember(controller.configYaml) {
        DesktopYamlHelper.extractRulesForTarget(controller.configYaml, DesktopPwdttManager.PROXY_NAME)
    }

    // 4. PWDTT (VK Calls TURN туннель wdtt:// / qwdtt://) — всегда отображается во «Встроенных подключениях», как на Android
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(palette.editorBg, RoundedCornerShape(10.dp))
            .border(1.dp, if (s.pwdttEnabled) palette.primary.copy(alpha = 0.55f) else palette.border, RoundedCornerShape(10.dp))
            .padding(11.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("PWDTT (VK Calls TURN · 127.0.0.1:${s.pwdttPort})", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
                Text(
                    text = controller.pwdttManager.statusText + (if (s.pwdttLink.isBlank()) " · укажите ссылку wdtt://" else " · w:${s.pwdttWorkers} · ${s.pwdttObfsMode}"),
                    fontSize = 11.sp,
                    fontFamily = DesktopMonoFont,
                    color = if (controller.pwdttManager.isRunning) palette.success else palette.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (!isCompact) {
                OutlinedButton(onClick = { pwdttExpanded = !pwdttExpanded }) {
                    Text(if (pwdttExpanded) "Скрыть ▴" else "Настройки (${pwdttRules.size}) ▾", fontSize = 11.sp)
                }
            }
            Switch(
                checked = s.pwdttEnabled,
                onCheckedChange = { checked ->
                    val next = s.copy(pwdttEnabled = checked)
                    controller.updateSettings(next)
                    if (controller.running) scope.launch(Dispatchers.IO) { controller.reloadIfRunning() }
                }
            )
        }
        if (isCompact) {
            OutlinedButton(onClick = { pwdttExpanded = !pwdttExpanded }, modifier = Modifier.fillMaxWidth()) {
                Text(if (pwdttExpanded) "Скрыть настройки PWDTT ▴" else "Настройки PWDTT (${pwdttRules.size}) ▾", fontSize = 11.sp)
            }
        }

        if (pwdttExpanded) {
            HorizontalDivider(color = palette.divider)
            val savePwdttAction = {
                val nextPort = portInput.toIntOrNull()?.coerceIn(1024, 65535) ?: s.pwdttPort
                val nextWorkers = workersInput.toIntOrNull()?.coerceIn(1, 8) ?: s.pwdttWorkers
                val next = s.copy(
                    pwdttLink = linkInput.trim(),
                    pwdttPort = nextPort,
                    pwdttWorkers = nextWorkers
                )
                controller.updateSettings(next)
                if (controller.running) scope.launch(Dispatchers.IO) { controller.reloadIfRunning() }
            }
            OutlinedTextField(
                value = linkInput,
                onValueChange = { linkInput = it },
                label = { Text("Ссылка wdtt:// или qwdtt://", fontSize = 10.sp) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                OutlinedTextField(
                    value = portInput,
                    onValueChange = { portInput = it.filter { ch -> ch.isDigit() } },
                    label = { Text("SOCKS5 порт", fontSize = 10.sp) },
                    singleLine = true,
                    modifier = Modifier.width(105.dp)
                )
                OutlinedTextField(
                    value = workersInput,
                    onValueChange = { workersInput = it.filter { ch -> ch.isDigit() } },
                    label = { Text("Потоки (1-8)", fontSize = 10.sp) },
                    singleLine = true,
                    modifier = Modifier.width(105.dp)
                )
                listOf("video" to "Obfs: video", "audio" to "Obfs: audio").forEach { (modeKey, modeLabel) ->
                    val act = s.pwdttObfsMode.equals(modeKey, ignoreCase = true)
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterVertically)
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (act) palette.primary else palette.surface)
                            .border(1.dp, if (act) palette.primary else palette.border, RoundedCornerShape(6.dp))
                            .clickable {
                                controller.updateSettings(s.copy(pwdttObfsMode = modeKey))
                                if (controller.running) scope.launch(Dispatchers.IO) { controller.reloadIfRunning() }
                            }
                            .padding(horizontal = 9.dp, vertical = 5.dp)
                    ) {
                        Text(modeLabel, fontSize = 10.5.sp, color = if (act) palette.primaryContent else palette.textPrimary)
                    }
                }
                Row(
                    modifier = Modifier.align(Alignment.CenterVertically),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(
                        checked = s.pwdttTurnTcp,
                        onCheckedChange = { tcp ->
                            controller.updateSettings(s.copy(pwdttTurnTcp = tcp))
                            if (controller.running) scope.launch(Dispatchers.IO) { controller.reloadIfRunning() }
                        }
                    )
                    Text("TURN TCP", fontSize = 11.sp, color = palette.textPrimary)
                }
                Button(
                    onClick = { savePwdttAction() },
                    modifier = Modifier.align(Alignment.CenterVertically)
                ) { Text("Применить PWDTT", fontSize = 11.sp) }
            }

            // Правила маршрутизации через PWDTT
            Text("Правила для PWDTT (${pwdttRules.size}):", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = palette.textSecondary)
            pwdttRules.forEach { r ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(
                        checked = !r.commented,
                        onCheckedChange = { en ->
                            val updated = DesktopYamlHelper.toggleRuleLineCommented(controller.configYaml, r.rawLine, en)
                            controller.saveConfigYaml(updated, if (en) "Включено правило ${r.value}" else "Отключено правило ${r.value}")
                            if (controller.running) scope.launch(Dispatchers.IO) { controller.reloadIfRunning() }
                        }
                    )
                    Text(
                        text = "${r.type} · ${r.value}",
                        fontSize = 11.sp,
                        fontFamily = DesktopMonoFont,
                        color = if (r.commented) palette.textMuted else palette.textPrimary,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = {
                        val updated = DesktopYamlHelper.removeRuleLine(controller.configYaml, r.rawLine)
                        controller.saveConfigYaml(updated, "Удалено правило PWDTT ${r.value}")
                        if (controller.running) scope.launch(Dispatchers.IO) { controller.reloadIfRunning() }
                    }) { Text("✕", fontSize = 10.sp, color = palette.danger) }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                listOf("DOMAIN-SUFFIX", "DOMAIN-KEYWORD", "IP-CIDR", "PROCESS-NAME").forEach { rt ->
                    val act = newPwdttRuleType == rt
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(5.dp))
                            .background(if (act) palette.primary else palette.surface)
                            .clickable { newPwdttRuleType = rt }
                            .padding(horizontal = 6.dp, vertical = 3.dp)
                    ) {
                        Text(rt, fontSize = 9.sp, fontFamily = DesktopMonoFont, color = if (act) palette.primaryContent else palette.textSecondary)
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = newPwdttRuleValue,
                    onValueChange = { newPwdttRuleValue = it },
                    label = { Text("Домен / IP / процесс для PWDTT", fontSize = 10.sp) },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                Button(
                    enabled = newPwdttRuleValue.isNotBlank(),
                    onClick = {
                        val updated = DesktopYamlHelper.addRuleForTarget(controller.configYaml, newPwdttRuleType, newPwdttRuleValue, DesktopPwdttManager.PROXY_NAME)
                        controller.saveConfigYaml(updated, "Правило ${newPwdttRuleValue} → PWDTT")
                        newPwdttRuleValue = ""
                        if (controller.running) scope.launch(Dispatchers.IO) { controller.reloadIfRunning() }
                    }
                ) { Text("+ В PWDTT", fontSize = 10.sp) }
            }
        }
    }
}

private fun parseDesktopInlineMarkdown(text: String, palette: DesktopPalette): AnnotatedString {
    return buildAnnotatedString {
        var i = 0
        val n = text.length
        while (i < n) {
            when {
                text[i] == '\u0060' -> {
                    val end = text.indexOf('\u0060', i + 1)
                    if (end > i + 1) {
                        withStyle(
                            SpanStyle(
                                fontFamily = DesktopMonoFont,
                                color = palette.primary,
                                background = palette.surface
                            )
                        ) {
                            append(text.substring(i + 1, end))
                        }
                        i = end + 1
                    } else {
                        append(text[i])
                        i++
                    }
                }
                text.startsWith("**", i) -> {
                    val end = text.indexOf("**", i + 2)
                    if (end > i + 2) {
                        withStyle(
                            SpanStyle(
                                fontWeight = FontWeight.Bold,
                                color = palette.textPrimary
                            )
                        ) {
                            append(text.substring(i + 2, end))
                        }
                        i = end + 2
                    } else {
                        append("**")
                        i += 2
                    }
                }
                text[i] == '[' -> {
                    val closeBracket = text.indexOf(']', i + 1)
                    if (closeBracket > i + 1 && closeBracket + 1 < n && text[closeBracket + 1] == '(') {
                        val closeParen = text.indexOf(')', closeBracket + 2)
                        if (closeParen > closeBracket + 2) {
                            withStyle(
                                SpanStyle(
                                    color = palette.primary,
                                    textDecoration = TextDecoration.Underline
                                )
                            ) {
                                append(text.substring(i + 1, closeBracket))
                            }
                            i = closeParen + 1
                        } else {
                            append(text[i])
                            i++
                        }
                    } else {
                        append(text[i])
                        i++
                    }
                }
                text[i] == '*' && i + 1 < n && text[i + 1] != ' ' && text[i + 1] != '*' -> {
                    val end = text.indexOf('*', i + 1)
                    if (end > i + 1) {
                        withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
                            append(text.substring(i + 1, end))
                        }
                        i = end + 1
                    } else {
                        append(text[i])
                        i++
                    }
                }
                else -> {
                    append(text[i])
                    i++
                }
            }
        }
    }
}

@Composable
private fun DesktopMarkdownReleaseNotesText(
    markdown: String,
    palette: DesktopPalette,
    modifier: Modifier = Modifier
) {
    val lines = remember(markdown) {
        markdown.replace("\r\n", "\n").replace("\r", "\n").split('\n')
    }
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        var inCodeBlock = false
        for (rawLine in lines) {
            val trimmed = rawLine.trim()
            if (trimmed.startsWith("\u0060\u0060\u0060")) {
                inCodeBlock = !inCodeBlock
                continue
            }
            if (inCodeBlock) {
                Text(
                    text = rawLine,
                    fontSize = 11.sp,
                    fontFamily = DesktopMonoFont,
                    color = palette.primary,
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(palette.surface, RoundedCornerShape(4.dp))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                )
                continue
            }
            if (trimmed.isEmpty()) {
                Spacer(Modifier.height(2.dp))
                continue
            }
            if (trimmed == "---" || trimmed == "***" || trimmed == "___") {
                HorizontalDivider(color = palette.divider)
                continue
            }
            val leadingSpaces = rawLine.takeWhile { it == ' ' || it == '\t' }.length
            val numberedMatch = Regex("""^(\d+\.)\s+(.*)$""").matchEntire(trimmed)
            when {
                trimmed.startsWith("### ") -> {
                    Text(
                        text = parseDesktopInlineMarkdown(trimmed.removePrefix("### ").trim(), palette),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = palette.primary,
                        modifier = Modifier.padding(top = 3.dp)
                    )
                }
                trimmed.startsWith("## ") -> {
                    Text(
                        text = parseDesktopInlineMarkdown(trimmed.removePrefix("## ").trim(), palette),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = palette.textPrimary,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
                trimmed.startsWith("# ") -> {
                    Text(
                        text = parseDesktopInlineMarkdown(trimmed.removePrefix("# ").trim(), palette),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = palette.textPrimary,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
                trimmed.startsWith("> ") -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(palette.surface.copy(alpha = 0.7f), RoundedCornerShape(6.dp))
                            .border(1.dp, palette.divider, RoundedCornerShape(6.dp))
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = parseDesktopInlineMarkdown(trimmed.removePrefix("> ").trim(), palette),
                            fontSize = 11.5.sp,
                            lineHeight = 16.sp,
                            color = palette.textSecondary
                        )
                    }
                }
                trimmed.startsWith("- ") || trimmed.startsWith("* ") || trimmed.startsWith("• ") -> {
                    val body = trimmed.substring(2).trim()
                    val isNested = leadingSpaces >= 2
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = if (isNested) 14.dp else 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Text(
                            text = if (isNested) "◦" else "•",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = palette.primary
                        )
                        Text(
                            text = parseDesktopInlineMarkdown(body, palette),
                            fontSize = 11.5.sp,
                            lineHeight = 16.sp,
                            color = palette.textSecondary,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                numberedMatch != null -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Text(
                            text = numberedMatch.groupValues[1],
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.primary
                        )
                        Text(
                            text = parseDesktopInlineMarkdown(numberedMatch.groupValues[2].trim(), palette),
                            fontSize = 11.5.sp,
                            lineHeight = 16.sp,
                            color = palette.textSecondary,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                else -> {
                    Text(
                        text = parseDesktopInlineMarkdown(trimmed, palette),
                        fontSize = 11.5.sp,
                        lineHeight = 16.sp,
                        color = palette.textSecondary
                    )
                }
            }
        }
    }
}

@Composable
private fun DesktopDashboardUpdateCard(
    controller: DesktopAppController,
    palette: DesktopPalette
) {
    val scope = rememberCoroutineScope()
    // Карточка «Обновление приложения (GitHub Releases)» — автообновление ПК в 1 клик + Markdown-описание релиза
    var releaseNotesExpanded by remember { mutableStateOf(false) }
    var checkingAppUpdate by remember { mutableStateOf(false) }
    val isCompact = LocalCompactMode.current
    Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(palette.surface, RoundedCornerShape(12.dp))
                .border(1.dp, if (controller.releaseInfo?.isNewer == true) palette.warning else palette.border, RoundedCornerShape(12.dp))
                .padding(if (isCompact) 11.dp else 14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Column {
                    Text(
                        text = "Обновление приложения (текущая v${DesktopPlatform.appVersion})",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = palette.textPrimary
                    )
                    val rel = controller.releaseInfo
                    Text(
                        text = when {
                            controller.updateStatusMsg.isNotBlank() -> controller.updateStatusMsg
                            rel == null -> "Нажмите «Проверить обновления» для сверки с GitHub Releases"
                            rel.isNewer -> "Доступна новая версия ${rel.tagName} (${String.format(Locale.US, "%.1f", rel.downloadSizeMb)} МБ) — ваши настройки и конфиги сохраняются"
                            else -> "Установлена актуальная версия (${rel.tagName})"
                        },
                        fontSize = 11.sp,
                        color = if (rel?.isNewer == true) palette.warning else palette.textSecondary
                    )
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    OutlinedButton(
                        enabled = !checkingAppUpdate && !controller.updateBusy,
                        onClick = {
                            scope.launch(Dispatchers.IO) {
                                checkingAppUpdate = true
                                DesktopUpdateManager.checkLatestRelease().onSuccess { info ->
                                    controller.releaseInfo = info
                                }.onFailure { err ->
                                    controller.updateStatusMsg = "Ошибка проверки: ${err.message}"
                                }
                                checkingAppUpdate = false
                            }
                        }
                    ) {
                        Text(if (checkingAppUpdate) "Проверка..." else "Проверить обновления", fontSize = 11.sp)
                    }
                    controller.releaseInfo?.let { rel ->
                        if (rel.releaseNotes.isNotBlank()) {
                            OutlinedButton(onClick = { releaseNotesExpanded = !releaseNotesExpanded }) {
                                Text(if (releaseNotesExpanded) "Скрыть изменения ▴" else "Что нового ▾", fontSize = 11.sp)
                            }
                        }
                        Button(
                            enabled = !controller.updateBusy && rel.downloadUrl != null,
                            onClick = {
                                scope.launch(Dispatchers.IO) {
                                    controller.updateBusy = true
                                    DesktopUpdateManager.downloadAndApplyUpdate(rel) { pct, msg ->
                                        controller.updateProgressPct = pct
                                        controller.updateStatusMsg = msg
                                    }.onFailure { err ->
                                        controller.updateStatusMsg = "Ошибка: ${err.message}"
                                        controller.updateBusy = false
                                    }
                                }
                            }
                        ) {
                            Text(
                                text = if (controller.updateBusy) "Установка ${controller.updateProgressPct}%..."
                                else if (rel.isNewer) "↑ Обновить до v${rel.cleanVersion}"
                                else "Переустановить v${rel.cleanVersion}",
                                fontSize = 11.sp
                            )
                        }
                    }
                }
            }
            if (controller.updateBusy) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    LinearProgressIndicator(
                        progress = { (controller.updateProgressPct / 100f).coerceIn(0f, 1f) },
                        color = palette.primary,
                        trackColor = palette.divider,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(5.dp)
                            .clip(RoundedCornerShape(3.dp))
                    )
                    if (controller.updateStatusMsg.isNotBlank()) {
                        Text(
                            text = controller.updateStatusMsg,
                            fontSize = 11.sp,
                            fontFamily = DesktopMonoFont,
                            color = palette.primary
                        )
                    }
                }
            }
            if (releaseNotesExpanded && controller.releaseInfo != null) {
                HorizontalDivider(color = palette.divider)
                DesktopMarkdownReleaseNotesText(
                    markdown = controller.releaseInfo?.releaseNotes.orEmpty(),
                    palette = palette,
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(palette.editorBg, RoundedCornerShape(8.dp))
                        .padding(10.dp)
                )
            }
        }
}

@Composable
private fun DesktopRestartNeededBanner(
    controller: DesktopAppController,
    palette: DesktopPalette
) {
    if (!controller.running || !controller.configNeedsRestart) return
    val scope = rememberCoroutineScope()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(palette.warning.copy(alpha = 0.14f), RoundedCornerShape(8.dp))
            .border(1.dp, palette.warning, RoundedCornerShape(8.dp))
            .padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "⚠ В конфиг внесены изменения — перезапустите роутер для применения.",
            fontSize = 11.sp,
            color = palette.textPrimary,
            modifier = Modifier.weight(1f)
        )
        Button(
            enabled = !controller.restarting,
            onClick = { scope.launch(Dispatchers.IO) { controller.restartAll() } },
            colors = ButtonDefaults.buttonColors(
                containerColor = palette.warning,
                contentColor = Color.White
            ),
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
            modifier = Modifier.height(28.dp)
        ) {
            Text(
                text = if (controller.restarting) "Перезапуск..." else "↻ Перезапустить",
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                color = Color.White
            )
        }
    }
}

@Composable
private fun DesktopProcessesTab(
    controller: DesktopAppController,
    palette: DesktopPalette,
    targetCandidates: List<String>
) {
    val isCompact = LocalCompactMode.current
    val scope = rememberCoroutineScope()
    var search by remember { mutableStateOf("") }
    var sortMode by remember { mutableIntStateOf(2) } // 0: А→Я, 1: Я→А, 2: ★ А→Я, 3: ★ Я→А
    var onlyWithRules by remember { mutableStateOf(false) }
    var processes by remember { mutableStateOf<List<RunningProcessItem>>(emptyList()) }
    var editingProc by remember { mutableStateOf<String?>(null) }
    val rulesMap = remember(controller.configYaml) { DesktopYamlHelper.extractProcessRules(controller.configYaml) }

    LaunchedEffect(Unit) {
        processes = withContext(Dispatchers.IO) { DesktopProcessScanner.listRunningProcesses() }
    }

    val mergedProcesses = remember(processes, rulesMap) {
        val byName = linkedMapOf<String, RunningProcessItem>()
        processes.forEach { byName[it.processName] = it }
        rulesMap.keys.forEach { procName ->
            if (!byName.containsKey(procName)) {
                byName[procName] = RunningProcessItem(procName, "Правило из config.yaml (процесс сейчас не запущен)", 0)
            }
        }
        byName.values.toList()
    }

    val filtered = remember(mergedProcesses, search, sortMode, onlyWithRules, rulesMap) {
        val base = mergedProcesses.filter { item ->
            (!onlyWithRules || rulesMap.containsKey(item.processName)) &&
                (search.isBlank() || item.processName.contains(search, ignoreCase = true) || item.fullPath.contains(search, ignoreCase = true))
        }
        when (sortMode) {
            0 -> base.sortedBy { it.processName.lowercase() }
            1 -> base.sortedByDescending { it.processName.lowercase() }
            2 -> base.sortedWith(compareByDescending<RunningProcessItem> { rulesMap.containsKey(it.processName) }.thenBy { it.processName.lowercase() })
            else -> base.sortedWith(compareByDescending<RunningProcessItem> { rulesMap.containsKey(it.processName) }.thenByDescending { it.processName.lowercase() })
        }
    }

    val sortLabels = listOf(0 to "А→Я", 1 to "Я→А", 2 to "★ А→Я", 3 to "★ Я→А")

    Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        DesktopRestartNeededBanner(controller, palette)
        if (isCompact) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(
                    value = search,
                    onValueChange = { search = it },
                    label = { Text("Поиск процесса (chrome, Telegram...)", fontSize = 11.sp) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    sortLabels.forEach { (idx, lbl) ->
                        val active = sortMode == idx
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(if (active) palette.primary else palette.surface)
                                .border(1.dp, if (active) palette.primary else palette.border, RoundedCornerShape(6.dp))
                                .clickable { sortMode = idx }
                                .padding(horizontal = 8.dp, vertical = 6.dp)
                        ) {
                            Text(lbl, fontSize = 11.sp, color = if (active) palette.primaryContent else palette.textPrimary)
                        }
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (onlyWithRules) palette.primary else palette.surface)
                            .border(1.dp, if (onlyWithRules) palette.primary else palette.border, RoundedCornerShape(6.dp))
                            .clickable { onlyWithRules = !onlyWithRules }
                            .padding(horizontal = 8.dp, vertical = 6.dp)
                    ) {
                        Text("С маршрутом (${rulesMap.size})", fontSize = 11.sp, color = if (onlyWithRules) palette.primaryContent else palette.textPrimary)
                    }
                    OutlinedButton(onClick = {
                        scope.launch { processes = withContext(Dispatchers.IO) { DesktopProcessScanner.listRunningProcesses() } }
                    }) { Text("Обновить", fontSize = 11.sp) }
                }
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = search,
                    onValueChange = { search = it },
                    label = { Text("Поиск процесса (chrome.exe, Telegram.exe, Discord.exe, firefox...)", fontSize = 11.sp) },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                sortLabels.forEach { (idx, lbl) ->
                    val active = sortMode == idx
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (active) palette.primary else palette.surface)
                            .border(1.dp, if (active) palette.primary else palette.border, RoundedCornerShape(6.dp))
                            .clickable { sortMode = idx }
                            .padding(horizontal = 8.dp, vertical = 6.dp)
                    ) {
                        Text(lbl, fontSize = 11.sp, color = if (active) palette.primaryContent else palette.textPrimary)
                    }
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (onlyWithRules) palette.primary else palette.surface)
                        .border(1.dp, if (onlyWithRules) palette.primary else palette.border, RoundedCornerShape(6.dp))
                        .clickable { onlyWithRules = !onlyWithRules }
                        .padding(horizontal = 8.dp, vertical = 6.dp)
                ) {
                    Text("Только с маршрутом (${rulesMap.size})", fontSize = 11.sp, color = if (onlyWithRules) palette.primaryContent else palette.textPrimary)
                }
                OutlinedButton(onClick = {
                    scope.launch { processes = withContext(Dispatchers.IO) { DesktopProcessScanner.listRunningProcesses() } }
                }) { Text("Обновить", fontSize = 11.sp) }
            }
        }

        LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            items(filtered, key = { it.processName }) { proc ->
                val currentRule = rulesMap[proc.processName]
                if (isCompact) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(palette.surface, RoundedCornerShape(8.dp))
                            .border(1.dp, if (currentRule != null) palette.primary.copy(alpha = 0.5f) else palette.border, RoundedCornerShape(8.dp))
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Text(proc.processName, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(proc.fullPath, fontSize = 10.sp, fontFamily = DesktopMonoFont, color = palette.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            if (currentRule != null) {
                                Text(
                                    text = currentRule.split(",").joinToString(" → "),
                                    fontSize = 10.sp,
                                    fontFamily = DesktopMonoFont,
                                    color = palette.primary,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(5.dp))
                                        .background(palette.primarySoftBg)
                                        .clickable { editingProc = proc.processName }
                                        .padding(horizontal = 7.dp, vertical = 5.dp)
                                )
                            }
                            OutlinedButton(onClick = { editingProc = proc.processName }) {
                                Text(if (currentRule != null) "Изменить ▾" else "Прокси / Цепочка ▾", fontSize = 11.sp)
                            }
                            if (currentRule != null) {
                                TextButton(onClick = {
                                    val updated = DesktopYamlHelper.upsertProcessRule(controller.configYaml, proc.processName, "")
                                    controller.saveConfigYaml(updated, "Сброшен маршрут ${proc.processName}")
                                    scope.launch(Dispatchers.IO) { controller.reloadIfRunning() }
                                }) {
                                    Text("✕ Сбросить", fontSize = 11.sp, color = palette.danger)
                                }
                            }
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(palette.surface, RoundedCornerShape(8.dp))
                            .border(1.dp, if (currentRule != null) palette.primary.copy(alpha = 0.5f) else palette.border, RoundedCornerShape(8.dp))
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(proc.processName, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
                            Text(proc.fullPath, fontSize = 10.sp, fontFamily = DesktopMonoFont, color = palette.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        if (currentRule != null) {
                            Text(
                                text = currentRule.split(",").joinToString(" → "),
                                fontSize = 10.sp,
                                fontFamily = DesktopMonoFont,
                                color = palette.primary,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(palette.primarySoftBg)
                                    .clickable { editingProc = proc.processName }
                                    .padding(horizontal = 7.dp, vertical = 3.dp)
                            )
                            TextButton(onClick = {
                                val updated = DesktopYamlHelper.upsertProcessRule(controller.configYaml, proc.processName, "")
                                controller.saveConfigYaml(updated, "Сброшен маршрут ${proc.processName}")
                                scope.launch(Dispatchers.IO) { controller.reloadIfRunning() }
                            }) {
                                Text("✕", fontSize = 11.sp, color = palette.danger)
                            }
                        }
                        OutlinedButton(onClick = { editingProc = proc.processName }) {
                            Text(if (currentRule != null) "Изменить ▾" else "Прокси / Цепочка ▾", fontSize = 11.sp)
                        }
                    }
                }
            }
        }
    }

    editingProc?.let { procName ->
        val existingHops = rulesMap[procName]?.split(",")?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()
        DesktopProxyChainDialog(
            title = "Цепочка для $procName",
            candidates = targetCandidates,
            initialHops = existingHops,
            palette = palette,
            onDismiss = { editingProc = null },
            onConfirm = { hops ->
                editingProc = null
                val updated = DesktopYamlHelper.upsertProcessRule(controller.configYaml, procName, hops.joinToString(","))
                controller.saveConfigYaml(updated, "Маршрут для $procName")
                scope.launch(Dispatchers.IO) { controller.reloadIfRunning() }
            }
        )
    }
}

private fun findAllDesktopYamlMatches(text: String, query: String): List<IntRange> {
    if (query.isEmpty() || text.isEmpty()) return emptyList()
    val out = mutableListOf<IntRange>()
    var idx = text.indexOf(query, ignoreCase = true)
    while (idx >= 0) {
        out.add(idx until (idx + query.length))
        idx = text.indexOf(query, startIndex = idx + query.length.coerceAtLeast(1), ignoreCase = true)
    }
    return out
}

private fun toggleDesktopCommentOnSelection(field: TextFieldValue): TextFieldValue {
    val text = field.text
    val selMin = minOf(field.selection.start, field.selection.end).coerceIn(0, text.length)
    val selMax = maxOf(field.selection.start, field.selection.end).coerceIn(0, text.length)
    val effectiveEnd = if (selMax > selMin && text[selMax - 1] == '\n') selMax - 1 else selMax

    val blockStart = if (selMin == 0) 0 else text.lastIndexOf('\n', selMin - 1) + 1
    val nlAfter = text.indexOf('\n', effectiveEnd)
    val blockEnd = if (nlAfter < 0) text.length else nlAfter

    val originalBlock = text.substring(blockStart, blockEnd)
    val lines = originalBlock.split('\n')
    val transformedLines = lines.map { line ->
        val firstNonWs = line.indexOfFirst { it != ' ' && it != '\t' }
        if (firstNonWs >= 0 && line[firstNonWs] == '#') {
            val removeLen = if (firstNonWs + 1 < line.length && line[firstNonWs + 1] == ' ') 2 else 1
            line.substring(0, firstNonWs) + line.substring(firstNonWs + removeLen)
        } else if (firstNonWs < 0) {
            line + "# "
        } else {
            line.substring(0, firstNonWs) + "# " + line.substring(firstNonWs)
        }
    }

    val replacement = transformedLines.joinToString("\n")
    val newText = text.substring(0, blockStart) + replacement + text.substring(blockEnd)
    val newSelection = if (selMin == selMax && lines.size == 1) {
        val delta = transformedLines[0].length - lines[0].length
        val newCursor = (selMin + delta).coerceIn(blockStart, blockStart + transformedLines[0].length)
        TextRange(newCursor)
    } else {
        TextRange(blockStart, blockStart + replacement.length)
    }
    return TextFieldValue(text = newText, selection = newSelection)
}

@Composable
private fun DesktopYamlCodeBlock(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    onFocusChanged: (Boolean) -> Unit,
    fontSizeSp: Int,
    palette: DesktopPalette,
    visualTransformation: VisualTransformation,
    onTextLayout: (TextLayoutResult) -> Unit,
    onFieldPositioned: (LayoutCoordinates) -> Unit
) {
    val lineCount = remember(value.text) { (value.text.count { it == '\n' } + 1).coerceAtLeast(1) }
    val lineNumbersText = remember(lineCount) { (1..lineCount).joinToString("\n") }
    val lineHeightSp = remember(fontSizeSp) { (fontSizeSp * 1.45f).sp }
    val minHeightDp = remember(fontSizeSp) { (fontSizeSp * 1.45f * 4f + 16f).dp }
    val hScroll = rememberScrollState()
    val density = LocalDensity.current
    var codeViewportWidthDp by remember { mutableStateOf(480.dp) }
    var localLayout by remember { mutableStateOf<TextLayoutResult?>(null) }
    var isFieldFocused by remember { mutableStateOf(false) }
    val latestValue by rememberUpdatedState(value)
    val latestOnValueChange by rememberUpdatedState(onValueChange)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(palette.editorBg)
            .border(1.dp, palette.border, RoundedCornerShape(8.dp))
    ) {
        // Колонка номеров строк (всегда синхронна по высоте со строками кода)
        Box(
            modifier = Modifier
                .defaultMinSize(minWidth = 40.dp, minHeight = minHeightDp)
                .background(palette.surface.copy(alpha = 0.65f))
                .drawBehind {
                    drawLine(
                        color = palette.divider,
                        start = Offset(size.width - 0.5f, 0f),
                        end = Offset(size.width - 0.5f, size.height),
                        strokeWidth = 1.dp.toPx()
                    )
                }
                .padding(horizontal = 7.dp, vertical = 8.dp),
            contentAlignment = Alignment.TopEnd
        ) {
            Text(
                text = lineNumbersText,
                style = TextStyle(
                    fontFamily = DesktopMonoFont,
                    fontSize = fontSizeSp.sp,
                    lineHeight = lineHeightSp,
                    color = palette.textMuted,
                    textAlign = TextAlign.End
                )
            )
        }
        // Поле кода на полную высоту блока (без внутреннего вертикального скролла — единый скролл окна!)
        Box(
            modifier = Modifier
                .weight(1f)
                .onSizeChanged { sz ->
                    val w = with(density) { sz.width.toDp() }
                    if (w > 40.dp) codeViewportWidthDp = w
                }
                .horizontalScroll(hScroll)
                .padding(horizontal = 10.dp, vertical = 8.dp)
        ) {
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                textStyle = TextStyle(
                    fontFamily = DesktopMonoFont,
                    fontSize = fontSizeSp.sp,
                    lineHeight = lineHeightSp,
                    color = palette.textPrimary
                ),
                visualTransformation = visualTransformation,
                cursorBrush = SolidColor(palette.primary),
                onTextLayout = { layout ->
                    localLayout = layout
                    onTextLayout(layout)
                },
                modifier = Modifier
                    .defaultMinSize(minWidth = (codeViewportWidthDp - 20.dp).coerceAtLeast(240.dp), minHeight = (minHeightDp - 16.dp).coerceAtLeast(64.dp))
                    .onFocusChanged { st ->
                        isFieldFocused = st.isFocused
                        onFocusChanged(st.isFocused)
                    }
                    // При клике по неактивному полю (например, после скролла к найденному совпадению)
                    // выставляем курсор в точку клика на фазе Initial ДО того, как BasicTextField
                    // получит фокус и вызовет bringIntoView к старой позиции курсора.
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                            if (!isFieldFocused) {
                                val layout = localLayout
                                if (layout != null) {
                                    val cur = latestValue
                                    val clickedOffset = layout.getOffsetForPosition(down.position).coerceIn(0, cur.text.length)
                                    if (cur.selection.start != clickedOffset || cur.selection.end != clickedOffset) {
                                        latestOnValueChange(cur.copy(selection = TextRange(clickedOffset)))
                                    }
                                }
                            }
                        }
                    }
                    .onGloballyPositioned(onFieldPositioned)
            )
        }
    }
}

@Composable
private fun DesktopYamlTab(
    controller: DesktopAppController,
    palette: DesktopPalette,
    targetCandidates: List<String>,
    yamlScrollState: ScrollState,
    yamlState: DesktopYamlUiState
) {
    val isCompact = LocalCompactMode.current
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val s = controller.settings

    val expand1 = s.yamlExpanded0
    val expand2 = s.yamlExpanded1
    val expand3 = s.yamlExpanded2
    val searchExpandedOnly = s.yamlSearchExpandedOnly
    val fontSizeSp = s.yamlFontSizeSp

    val findQuery = yamlState.findFieldValue.text
    val findFocusRequester = remember { FocusRequester() }
    var findFocusSeq by remember { mutableIntStateOf(0) }
    var showChainInsert by remember { mutableStateOf(false) }
    var showHistoryDialog by remember { mutableStateOf(false) }
    var showDefaultRefDialog by remember { mutableStateOf(false) }
    var showSaveNamedDialog by remember { mutableStateOf(false) }
    var namedSnapshotInput by remember { mutableStateOf("") }
    var yamlFeedbackMsg by remember { mutableStateOf("") }

    var viewportCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var viewportHeightPx by remember { mutableStateOf(420f) }
    val blockFieldCoords = remember { Array<LayoutCoordinates?>(3) { null } }
    val blockLayouts = remember { Array<TextLayoutResult?>(3) { null } }
    var activeScrollJob by remember { mutableStateOf<Job?>(null) }

    fun setSectionExpanded(secIdx: Int, expanded: Boolean) {
        val cur = controller.settings
        val next = when (secIdx) {
            0 -> cur.copy(yamlExpanded0 = expanded)
            1 -> cur.copy(yamlExpanded1 = expanded)
            else -> cur.copy(yamlExpanded2 = expanded)
        }
        if (next != cur) controller.updateSettings(next)
    }

    fun isSectionExpanded(secIdx: Int): Boolean = when (secIdx) {
        0 -> controller.settings.yamlExpanded0
        1 -> controller.settings.yamlExpanded1
        else -> controller.settings.yamlExpanded2
    }

    fun isSectionSearchable(secIdx: Int, expOnly: Boolean = controller.settings.yamlSearchExpandedOnly): Boolean =
        !expOnly || isSectionExpanded(secIdx)

    fun computeMatches(q: String, expOnly: Boolean = searchExpandedOnly, e0: Boolean = expand1, e1: Boolean = expand2, e2: Boolean = expand3): List<DesktopYamlMatch> {
        if (q.isEmpty()) return emptyList()
        return buildList {
            if (!expOnly || e0) findAllDesktopYamlMatches(yamlState.part1, q).forEach { add(DesktopYamlMatch(0, it)) }
            if (!expOnly || e1) findAllDesktopYamlMatches(yamlState.part2, q).forEach { add(DesktopYamlMatch(1, it)) }
            if (!expOnly || e2) findAllDesktopYamlMatches(yamlState.part3, q).forEach { add(DesktopYamlMatch(2, it)) }
        }
    }

    val globalMatches = remember(
        yamlState.part1,
        yamlState.part2,
        yamlState.part3,
        findQuery,
        searchExpandedOnly,
        expand1,
        expand2,
        expand3
    ) {
        computeMatches(findQuery, searchExpandedOnly, expand1, expand2, expand3)
    }

    val safeMatchIndex = if (globalMatches.isEmpty()) 0 else yamlState.activeMatchIndex.coerceIn(0, globalMatches.lastIndex)
    val activeMatch = if (yamlState.showSearchBar) globalMatches.getOrNull(safeMatchIndex) else null

    suspend fun scrollToOffsetInSection(section: Int, charOffset: Int) {
        if (!isSectionExpanded(section)) {
            setSectionExpanded(section, true)
        }
        for (attempt in 0 until 16) {
            delay(25)
            val vp = viewportCoords ?: continue
            val fc = blockFieldCoords[section] ?: continue
            if (!vp.isAttached || !fc.isAttached) continue
            val layout = blockLayouts[section] ?: continue
            val text = when (section) {
                0 -> yamlState.part1
                1 -> yamlState.part2
                else -> yamlState.part3
            }
            val fieldTopInViewport = vp.localPositionOf(fc, Offset.Zero).y
            val desiredYInViewport = (viewportHeightPx * 0.30f).coerceAtLeast(24f)
            if (text.isEmpty()) {
                val target = (yamlScrollState.value + (fieldTopInViewport - desiredYInViewport))
                    .toInt().coerceIn(0, yamlScrollState.maxValue)
                yamlScrollState.animateScrollTo(target)
                return
            }
            if (layout.layoutInput.text.length != text.length) continue
            val safePos = charOffset.coerceIn(0, (text.length - 1).coerceAtLeast(0))
            val line = layout.getLineForOffset(safePos)
            val lineTop = layout.getLineTop(line)
            val matchYInViewport = fieldTopInViewport + lineTop
            val delta = matchYInViewport - desiredYInViewport
            val target = (yamlScrollState.value + delta).toInt().coerceIn(0, yamlScrollState.maxValue)
            yamlScrollState.animateScrollTo(target)
            return
        }
    }

    fun scrollToMatch(match: DesktopYamlMatch) {
        // Заодно сдвигаем курсор неактивного блока к найденному совпадению, чтобы исключить откат скролла при фокусе
        if (yamlState.focusedSection != match.section) {
            when (match.section) {
                0 -> yamlState.field1 = yamlState.field1.copy(selection = TextRange(match.range.first.coerceIn(0, yamlState.field1.text.length)))
                1 -> yamlState.field2 = yamlState.field2.copy(selection = TextRange(match.range.first.coerceIn(0, yamlState.field2.text.length)))
                else -> yamlState.field3 = yamlState.field3.copy(selection = TextRange(match.range.first.coerceIn(0, yamlState.field3.text.length)))
            }
        }
        activeScrollJob?.cancel()
        activeScrollJob = scope.launch {
            scrollToOffsetInSection(match.section, match.range.first)
        }
    }

    fun navigateMatch(delta: Int) {
        if (globalMatches.isEmpty()) return
        val nextIdx = ((safeMatchIndex + delta) % globalMatches.size + globalMatches.size) % globalMatches.size
        yamlState.activeMatchIndex = nextIdx
        scrollToMatch(globalMatches[nextIdx])
    }

    fun openSearchBarAndSelectAll() {
        yamlState.showSearchBar = true
        findFocusSeq++
        if (findQuery.isNotEmpty() && globalMatches.isNotEmpty()) {
            scrollToMatch(globalMatches[safeMatchIndex])
        }
    }

    fun closeSearchBar() {
        yamlState.showSearchBar = false
        focusManager.clearFocus(force = true)
    }

    // При открытии панели поиска или повторном Ctrl+F / Ctrl+H сразу ставим фокус
    // в поле поиска и выделяем весь предыдущий запрос (не очищая его автоматически).
    LaunchedEffect(yamlState.showSearchBar, findFocusSeq) {
        if (yamlState.showSearchBar && findFocusSeq > 0) {
            val textAtOpen = yamlState.findFieldValue.text
            withFrameNanos { }
            if (yamlState.findFieldValue.text == textAtOpen) {
                yamlState.findFieldValue = yamlState.findFieldValue.copy(selection = TextRange(0, textAtOpen.length))
            }
            runCatching { findFocusRequester.requestFocus() }
            withFrameNanos { }
            if (yamlState.findFieldValue.text == textAtOpen) {
                yamlState.findFieldValue = yamlState.findFieldValue.copy(selection = TextRange(0, textAtOpen.length))
            }
            runCatching { findFocusRequester.requestFocus() }
        }
    }

    fun pushUndo() {
        yamlState.undoStack = (yamlState.undoStack + Triple(yamlState.part1, yamlState.part2, yamlState.part3)).takeLast(30)
        yamlState.redoStack = emptyList()
    }

    val performUndo = {
        if (yamlState.undoStack.isNotEmpty()) {
            val last = yamlState.undoStack.last()
            yamlState.redoStack = (yamlState.redoStack + Triple(yamlState.part1, yamlState.part2, yamlState.part3)).takeLast(30)
            yamlState.undoStack = yamlState.undoStack.dropLast(1)
            yamlState.part1 = last.first
            yamlState.part2 = last.second
            yamlState.part3 = last.third
        }
    }

    val performRedo = {
        if (yamlState.redoStack.isNotEmpty()) {
            val last = yamlState.redoStack.last()
            yamlState.undoStack = (yamlState.undoStack + Triple(yamlState.part1, yamlState.part2, yamlState.part3)).takeLast(30)
            yamlState.redoStack = yamlState.redoStack.dropLast(1)
            yamlState.part1 = last.first
            yamlState.part2 = last.second
            yamlState.part3 = last.third
        }
    }

    val performSaveYaml = {
        val merged = DesktopYamlHelper.mergeYaml3Parts(yamlState.part1, yamlState.part2, yamlState.part3)
        yamlState.markSaved(merged)
        controller.saveConfigYaml(merged, "Ручное сохранение YAML")
        yamlFeedbackMsg = if (controller.running) {
            "Сохранено в config.yaml — нажмите «Перезапустить» для применения"
        } else {
            "Сохранено в config.yaml"
        }
    }

    fun replaceCurrentMatch() {
        val m = activeMatch ?: return
        val src = when (m.section) {
            0 -> yamlState.part1
            1 -> yamlState.part2
            else -> yamlState.part3
        }
        val start = m.range.first
        val endExclusive = m.range.last + 1
        if (start < 0 || endExclusive > src.length) return
        pushUndo()
        val replaced = src.substring(0, start) + yamlState.replaceQuery + src.substring(endExclusive)
        when (m.section) {
            0 -> yamlState.part1 = replaced
            1 -> yamlState.part2 = replaced
            else -> yamlState.part3 = replaced
        }
        val afterMatches = computeMatches(findQuery)
        if (afterMatches.isNotEmpty()) {
            val cursorAfter = start + yamlState.replaceQuery.length
            val nextIdx = afterMatches.indexOfFirst { nm ->
                nm.section > m.section || (nm.section == m.section && nm.range.first >= cursorAfter)
            }.let { if (it >= 0) it else 0 }
            yamlState.activeMatchIndex = nextIdx
            scrollToMatch(afterMatches[nextIdx])
        } else {
            yamlState.activeMatchIndex = 0
        }
        yamlFeedbackMsg = "Заменено текущее совпадение (осталось: ${afterMatches.size})"
    }

    fun replaceAllMatches() {
        if (findQuery.isEmpty() || globalMatches.isEmpty()) return
        val totalReplaced = globalMatches.size
        pushUndo()
        if (isSectionSearchable(0)) {
            yamlState.part1 = yamlState.part1.replace(findQuery, yamlState.replaceQuery, ignoreCase = true)
        }
        if (isSectionSearchable(1)) {
            yamlState.part2 = yamlState.part2.replace(findQuery, yamlState.replaceQuery, ignoreCase = true)
        }
        if (isSectionSearchable(2)) {
            yamlState.part3 = yamlState.part3.replace(findQuery, yamlState.replaceQuery, ignoreCase = true)
        }
        yamlState.activeMatchIndex = 0
        yamlFeedbackMsg = "Заменено совпадений: $totalReplaced" + if (searchExpandedOnly) " (только в развёрнутых блоках)" else ""
    }

    val yamlHighlighter = remember(palette) { DesktopYamlVisualTransformation(palette) }
    val vt0 = remember(palette, yamlState.showSearchBar, findQuery, searchExpandedOnly, expand1, activeMatch) {
        val enabled = yamlState.showSearchBar && (!searchExpandedOnly || expand1)
        DesktopYamlVisualTransformation(
            palette = palette,
            searchQuery = if (enabled) findQuery else "",
            activeMatchRange = if (enabled && activeMatch?.section == 0) activeMatch.range else null
        )
    }
    val vt1 = remember(palette, yamlState.showSearchBar, findQuery, searchExpandedOnly, expand2, activeMatch) {
        val enabled = yamlState.showSearchBar && (!searchExpandedOnly || expand2)
        DesktopYamlVisualTransformation(
            palette = palette,
            searchQuery = if (enabled) findQuery else "",
            activeMatchRange = if (enabled && activeMatch?.section == 1) activeMatch.range else null
        )
    }
    val vt2 = remember(palette, yamlState.showSearchBar, findQuery, searchExpandedOnly, expand3, activeMatch) {
        val enabled = yamlState.showSearchBar && (!searchExpandedOnly || expand3)
        DesktopYamlVisualTransformation(
            palette = palette,
            searchQuery = if (enabled) findQuery else "",
            activeMatchRange = if (enabled && activeMatch?.section == 2) activeMatch.range else null
        )
    }

    fun performToggleComment(): Boolean {
        val sec = yamlState.focusedSection
        if (sec !in 0..2) return false
        val cur = when (sec) {
            0 -> yamlState.field1
            1 -> yamlState.field2
            else -> yamlState.field3
        }
        val toggled = toggleDesktopCommentOnSelection(cur)
        if (toggled.text != cur.text) {
            pushUndo()
        }
        when (sec) {
            0 -> yamlState.field1 = toggled
            1 -> yamlState.field2 = toggled
            else -> yamlState.field3 = toggled
        }
        return true
    }

    val windowKeyHandler by rememberUpdatedState<(KeyEvent) -> Boolean> { ev ->
        if (ev.type != KeyEventType.KeyDown) return@rememberUpdatedState false
        if (showChainInsert || showHistoryDialog || showDefaultRefDialog || showSaveNamedDialog) {
            return@rememberUpdatedState false
        }
        val ctrl = ev.isCtrlPressed || ev.isMetaPressed
        val isCommentShortcut = ctrl && !ev.isAltPressed && run {
            val k = ev.key
            val rawCode = (ev.nativeKeyEvent as? AwtKeyEvent)?.keyCode
            val ch = ev.utf16CodePoint.takeIf { it > 0 }?.toChar()
            k == Key.Slash || k == Key.Period || k == Key.NumPadDivide ||
                rawCode == AwtKeyEvent.VK_SLASH || rawCode == AwtKeyEvent.VK_PERIOD ||
                ch == '/' || ch == '.'
        }
        when {
            isCommentShortcut && yamlState.focusedSection in 0..2 -> {
                performToggleComment()
            }
            ctrl && ev.key == Key.F -> {
                openSearchBarAndSelectAll()
                true
            }
            ctrl && ev.key == Key.H -> {
                openSearchBarAndSelectAll()
                true
            }
            ctrl && ev.key == Key.S -> {
                performSaveYaml()
                true
            }
            ctrl && !ev.isShiftPressed && ev.key == Key.Z -> {
                performUndo()
                true
            }
            ctrl && (ev.key == Key.Y || (ev.isShiftPressed && ev.key == Key.Z)) -> {
                performRedo()
                true
            }
            ev.key == Key.Escape && yamlState.showSearchBar -> {
                closeSearchBar()
                true
            }
            else -> false
        }
    }

    DisposableEffect(Unit) {
        val dispatch: (KeyEvent) -> Boolean = { ev -> windowKeyHandler(ev) }
        DesktopShortcutRegistry.onWindowPreviewKeyEvent = dispatch
        onDispose {
            if (DesktopShortcutRegistry.onWindowPreviewKeyEvent === dispatch) {
                DesktopShortcutRegistry.onWindowPreviewKeyEvent = null
            }
        }
    }

    val isDirty = remember(yamlState.part1, yamlState.part2, yamlState.part3, controller.configYaml) {
        DesktopYamlHelper.mergeYaml3Parts(yamlState.part1, yamlState.part2, yamlState.part3) != controller.configYaml
    }

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Верхняя панель инструментов редактора YAML (с подсветкой синтаксиса и хоткеями Ctrl+F / Ctrl+H / Ctrl+S / Ctrl+Z / Ctrl+Y)
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                if (isDirty) "config.yaml ●" else "config.yaml",
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                color = if (isDirty) palette.warning else palette.textPrimary,
                modifier = Modifier.align(Alignment.CenterVertically)
            )
            OutlinedButton(
                enabled = yamlState.undoStack.isNotEmpty(),
                onClick = { performUndo() }
            ) { Text("↶ Ctrl+Z", fontSize = 11.sp) }
            OutlinedButton(
                enabled = yamlState.redoStack.isNotEmpty(),
                onClick = { performRedo() }
            ) { Text("↷ Ctrl+Y", fontSize = 11.sp) }
            OutlinedButton(onClick = {
                if (yamlState.showSearchBar) closeSearchBar() else openSearchBarAndSelectAll()
            }) {
                Text(if (isCompact) "🔍 Ctrl+F" else "🔍 Поиск / Замена (Ctrl+F / Ctrl+H)", fontSize = 11.sp)
            }
            OutlinedButton(onClick = {
                controller.updateSettings(s.copy(yamlFontSizeSp = (fontSizeSp - 1).coerceAtLeast(9)))
            }) { Text("A-", fontSize = 11.sp) }
            OutlinedButton(onClick = {
                controller.updateSettings(s.copy(yamlFontSizeSp = (fontSizeSp + 1).coerceAtMost(20)))
            }) { Text("A+", fontSize = 11.sp) }
            OutlinedButton(onClick = {
                namedSnapshotInput = "Версия " + SimpleDateFormat("dd.MM HH:mm", Locale.US).format(Date())
                showSaveNamedDialog = true
            }) { Text("📌 Сохранить версию", fontSize = 11.sp) }
            OutlinedButton(onClick = { showHistoryDialog = true }) { Text("🕒 История", fontSize = 11.sp) }
            OutlinedButton(onClick = { showDefaultRefDialog = true }) { Text("📄 Эталон", fontSize = 11.sp) }
            OutlinedButton(onClick = { showChainInsert = true }) { Text("⛓ Цепочка", fontSize = 11.sp) }
            Button(onClick = { performSaveYaml() }) {
                Text("Сохранить (Ctrl+S)", fontSize = 11.sp)
            }
        }
        DesktopRestartNeededBanner(controller, palette)
        if (yamlFeedbackMsg.isNotBlank()) {
            Text(yamlFeedbackMsg, fontSize = 11.sp, color = palette.primary)
        }

        if (yamlState.showSearchBar) {
            val counterText = if (globalMatches.isEmpty()) "0/0" else "${safeMatchIndex + 1}/${globalMatches.size}"
            val findInputKeyModifier = Modifier.onPreviewKeyEvent { ev ->
                if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when {
                    ev.key == Key.Enter || ev.key == Key.NumPadEnter -> {
                        if (ev.isShiftPressed) navigateMatch(-1) else navigateMatch(1)
                        true
                    }
                    ev.key == Key.Escape -> {
                        closeSearchBar()
                        true
                    }
                    else -> false
                }
            }
            val onFindChanged: (TextFieldValue) -> Unit = { nextVal ->
                val textChanged = nextVal.text != yamlState.findFieldValue.text
                yamlState.findFieldValue = nextVal
                if (textChanged) {
                    val nextMatches = computeMatches(nextVal.text)
                    yamlState.activeMatchIndex = 0
                    if (nextMatches.isNotEmpty()) {
                        scrollToMatch(nextMatches[0])
                    }
                }
            }
            val toggleExpandedOnlyChip: @Composable () -> Unit = {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (searchExpandedOnly) palette.primarySoftBg else palette.editorBg)
                        .border(
                            1.dp,
                            if (searchExpandedOnly) palette.primary else palette.border,
                            RoundedCornerShape(6.dp)
                        )
                        .clickable {
                            val nextFlag = !searchExpandedOnly
                            controller.updateSettings(s.copy(yamlSearchExpandedOnly = nextFlag))
                            val nextMatches = computeMatches(findQuery, expOnly = nextFlag)
                            yamlState.activeMatchIndex = 0
                            if (nextMatches.isNotEmpty()) scrollToMatch(nextMatches[0])
                        }
                        .padding(horizontal = 8.dp, vertical = 5.dp)
                ) {
                    Text(
                        text = if (searchExpandedOnly) "✓ Только развёрн." else "Все блоки",
                        fontSize = 10.5.sp,
                        fontWeight = if (searchExpandedOnly) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (searchExpandedOnly) palette.primary else palette.textSecondary
                    )
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(palette.surface, RoundedCornerShape(8.dp))
                    .border(1.dp, palette.border, RoundedCornerShape(8.dp))
                    .padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (isCompact) {
                    OutlinedTextField(
                        value = yamlState.findFieldValue,
                        onValueChange = onFindChanged,
                        label = { Text("Найти (Enter / Shift+Enter)", fontSize = 10.sp) },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(findFocusRequester)
                            .then(findInputKeyModifier)
                    )
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            counterText,
                            fontSize = 11.5.sp,
                            fontFamily = DesktopMonoFont,
                            fontWeight = FontWeight.SemiBold,
                            color = if (globalMatches.isNotEmpty()) palette.primary else palette.textMuted,
                            modifier = Modifier.align(Alignment.CenterVertically)
                        )
                        OutlinedButton(
                            enabled = globalMatches.isNotEmpty(),
                            onClick = { navigateMatch(-1) }
                        ) { Text("▲", fontSize = 11.sp) }
                        OutlinedButton(
                            enabled = globalMatches.isNotEmpty(),
                            onClick = { navigateMatch(1) }
                        ) { Text("▼", fontSize = 11.sp) }
                        toggleExpandedOnlyChip()
                        OutlinedButton(onClick = { closeSearchBar() }) { Text("✕", fontSize = 11.sp) }
                    }
                    OutlinedTextField(
                        value = yamlState.replaceQuery,
                        onValueChange = { yamlState.replaceQuery = it },
                        label = { Text("Заменить на", fontSize = 10.sp) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        OutlinedButton(
                            enabled = activeMatch != null,
                            onClick = { replaceCurrentMatch() },
                            modifier = Modifier.weight(1f)
                        ) { Text("Заменить", fontSize = 11.sp) }
                        Button(
                            enabled = findQuery.isNotEmpty() && globalMatches.isNotEmpty(),
                            onClick = { replaceAllMatches() },
                            modifier = Modifier.weight(1f)
                        ) { Text("Заменить все", fontSize = 11.sp) }
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = yamlState.findFieldValue,
                            onValueChange = onFindChanged,
                            label = { Text("Найти (Enter / Shift+Enter)", fontSize = 10.sp) },
                            singleLine = true,
                            modifier = Modifier
                                .weight(1f)
                                .focusRequester(findFocusRequester)
                                .then(findInputKeyModifier)
                        )
                        Text(
                            counterText,
                            fontSize = 11.5.sp,
                            fontFamily = DesktopMonoFont,
                            fontWeight = FontWeight.SemiBold,
                            color = if (globalMatches.isNotEmpty()) palette.primary else palette.textMuted
                        )
                        OutlinedButton(
                            enabled = globalMatches.isNotEmpty(),
                            onClick = { navigateMatch(-1) }
                        ) { Text("▲", fontSize = 11.sp) }
                        OutlinedButton(
                            enabled = globalMatches.isNotEmpty(),
                            onClick = { navigateMatch(1) }
                        ) { Text("▼", fontSize = 11.sp) }
                        toggleExpandedOnlyChip()
                        OutlinedButton(onClick = { closeSearchBar() }) {
                            Text("✕", fontSize = 11.sp)
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = yamlState.replaceQuery,
                            onValueChange = { yamlState.replaceQuery = it },
                            label = { Text("Заменить на", fontSize = 10.sp) },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedButton(
                            enabled = activeMatch != null,
                            onClick = { replaceCurrentMatch() }
                        ) {
                            Text("Заменить", fontSize = 11.sp)
                        }
                        Button(
                            enabled = findQuery.isNotEmpty() && globalMatches.isNotEmpty(),
                            onClick = { replaceAllMatches() }
                        ) {
                            Text("Заменить все", fontSize = 11.sp)
                        }
                    }
                }
            }
        }

        // 3 секции-аккордеона: 1. Основной (DNS/TUN/Порты), 2. Прокси (proxies), 3. Группы и правила (proxy-groups & rules)
        // Единый вертикальный скролл окна (yamlScrollState сохраняется при переходах между вкладками),
        // каждый блок автоматически принимает высоту своего кода без вложенного скролла!
        val defaultParts = remember { DesktopYamlHelper.splitYamlInto3Parts(DefaultDesktopConfig.defaultYaml) }
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .onGloballyPositioned { coords ->
                    viewportCoords = coords
                    viewportHeightPx = coords.size.height.toFloat()
                }
                .verticalScroll(yamlScrollState),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            val sections = listOf(
                Triple(0, "1. Основной конфиг (порты, DNS, sniffer, TUN)", expand1),
                Triple(1, "2. Прокси и подключения (proxies)", expand2),
                Triple(2, "3. Группы и правила маршрутизации (proxy-groups и rules)", expand3)
            )
            sections.forEach { (secIdx, title, isExpanded) ->
                val secNum = secIdx + 1
                val secValue = when (secIdx) { 0 -> yamlState.part1; 1 -> yamlState.part2; else -> yamlState.part3 }
                val secLines = remember(secValue) { (secValue.count { it == '\n' } + 1).coerceAtLeast(1) }
                val secMatchesCount = remember(globalMatches, secIdx) { globalMatches.count { it.section == secIdx } }
                val secVt = when (secIdx) { 0 -> vt0; 1 -> vt1; else -> vt2 }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(palette.surface, RoundedCornerShape(10.dp))
                        .border(1.dp, palette.border, RoundedCornerShape(10.dp))
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .clickable { setSectionExpanded(secIdx, !isExpanded) },
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = title,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = palette.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            Text(
                                text = "$secLines стр.",
                                fontSize = 10.sp,
                                fontFamily = DesktopMonoFont,
                                color = palette.textMuted
                            )
                            if (yamlState.showSearchBar && findQuery.isNotEmpty()) {
                                val badgeText = if (!isExpanded && searchExpandedOnly) {
                                    "свёрнут"
                                } else {
                                    "$secMatchesCount совп."
                                }
                                Text(
                                    text = badgeText,
                                    fontSize = 10.sp,
                                    fontFamily = DesktopMonoFont,
                                    color = if (secMatchesCount > 0) palette.warning else palette.textMuted,
                                    modifier = Modifier
                                        .background(
                                            if (secMatchesCount > 0) palette.warning.copy(alpha = 0.14f) else palette.editorBg,
                                            RoundedCornerShape(4.dp)
                                        )
                                        .padding(horizontal = 5.dp, vertical = 1.dp)
                                )
                            }
                        }
                        OutlinedButton(onClick = {
                            runCatching {
                                val sel = java.awt.datatransfer.StringSelection(secValue)
                                java.awt.Toolkit.getDefaultToolkit().systemClipboard.setContents(sel, null)
                                yamlFeedbackMsg = "Часть $secNum скопирована в буфер обмена"
                            }
                        }) { Text("Копировать", fontSize = 10.sp) }
                        OutlinedButton(onClick = {
                            pushUndo()
                            when (secIdx) {
                                0 -> yamlState.part1 = defaultParts.first
                                1 -> yamlState.part2 = defaultParts.second
                                else -> yamlState.part3 = defaultParts.third
                            }
                            yamlFeedbackMsg = "Часть $secNum сброшена к эталону"
                        }) { Text("Сброс ч.$secNum", fontSize = 10.sp) }
                        TextButton(onClick = { setSectionExpanded(secIdx, !isExpanded) }) {
                            Text(if (isExpanded) "Свернуть ▴" else "Развернуть ▾", fontSize = 10.5.sp, color = palette.textSecondary)
                        }
                    }
                    if (isExpanded) {
                        val secField = when (secIdx) {
                            0 -> yamlState.field1
                            1 -> yamlState.field2
                            else -> yamlState.field3
                        }
                        DesktopYamlCodeBlock(
                            value = secField,
                            onValueChange = { nextVal: TextFieldValue ->
                                if (nextVal.text != secField.text) {
                                    pushUndo()
                                }
                                when (secIdx) {
                                    0 -> yamlState.field1 = nextVal
                                    1 -> yamlState.field2 = nextVal
                                    else -> yamlState.field3 = nextVal
                                }
                            },
                            onFocusChanged = { focused ->
                                if (focused) {
                                    yamlState.focusedSection = secIdx
                                } else if (yamlState.focusedSection == secIdx) {
                                    yamlState.focusedSection = -1
                                }
                            },
                            fontSizeSp = fontSizeSp,
                            palette = palette,
                            visualTransformation = secVt,
                            onTextLayout = { layout -> blockLayouts[secIdx] = layout },
                            onFieldPositioned = { coords -> blockFieldCoords[secIdx] = coords }
                        )
                    }
                }
            }
        }
    }

    if (showSaveNamedDialog) {
        AlertDialog(
            onDismissRequest = { showSaveNamedDialog = false },
            title = { Text("Сохранить именованную версию YAML", fontSize = 14.sp, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        "Именованные снимки закрепляются в истории и никогда не вытесняются автоматическими сохранениями.",
                        fontSize = 11.sp,
                        color = palette.textSecondary
                    )
                    OutlinedTextField(
                        value = namedSnapshotInput,
                        onValueChange = { namedSnapshotInput = it },
                        label = { Text("Название версии", fontSize = 10.sp) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextButton(onClick = { showSaveNamedDialog = false }) { Text("Отмена") }
                    Button(
                        enabled = namedSnapshotInput.isNotBlank(),
                        onClick = {
                            val merged = DesktopYamlHelper.mergeYaml3Parts(yamlState.part1, yamlState.part2, yamlState.part3)
                            DesktopStoreManager.recordYamlSnapshot(merged, namedSnapshotInput.trim(), isNamed = true)
                            yamlFeedbackMsg = "Сохранена именованная версия «${namedSnapshotInput.trim()}»"
                            showSaveNamedDialog = false
                        }
                    ) { Text("📌 Сохранить") }
                }
            }
        )
    }

    if (showChainInsert) {
        DesktopProxyChainDialog(
            title = "Добавить правило с цепочкой",
            candidates = targetCandidates,
            initialHops = emptyList(),
            palette = palette,
            onDismiss = { showChainInsert = false },
            onConfirm = { hops ->
                showChainInsert = false
                if (hops.isNotEmpty()) {
                    pushUndo()
                    yamlState.part3 = yamlState.part3.trimEnd() + "\n  - DOMAIN-SUFFIX,example.com,${hops.joinToString(",")}"
                }
            }
        )
    }

    if (showHistoryDialog) {
        var historyList by remember { mutableStateOf(DesktopStoreManager.loadYamlHistory()) }
        var filterNamedOnly by remember { mutableStateOf(false) }
        var renamingSnapId by remember { mutableStateOf<String?>(null) }
        var renameSnapInput by remember { mutableStateOf("") }
        val visibleHistory = remember(historyList, filterNamedOnly) {
            if (filterNamedOnly) historyList.filter { it.isNamed } else historyList
        }
        AlertDialog(
            onDismissRequest = { showHistoryDialog = false },
            containerColor = palette.surface,
            title = { Text("История версий config.yaml (${visibleHistory.size}/${historyList.size})", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = palette.textPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(false to "Все (${historyList.size})", true to "📌 Именованные (${historyList.count { it.isNamed }})").forEach { (onlyNamed, lbl) ->
                            val act = filterNamedOnly == onlyNamed
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(if (act) palette.primary else palette.editorBg)
                                    .border(1.dp, if (act) palette.primary else palette.border, RoundedCornerShape(6.dp))
                                    .clickable { filterNamedOnly = onlyNamed }
                                    .padding(horizontal = 9.dp, vertical = 4.dp)
                            ) {
                                Text(lbl, fontSize = 10.5.sp, color = if (act) palette.primaryContent else palette.textPrimary)
                            }
                        }
                    }
                    if (visibleHistory.isEmpty()) {
                        Text("Снимков в выбранной категории пока нет.", fontSize = 12.sp, color = palette.textSecondary)
                    } else {
                        LazyColumn(modifier = Modifier.heightIn(max = 320.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(visibleHistory, key = { it.id }) { snap ->
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(palette.editorBg, RoundedCornerShape(7.dp))
                                        .border(1.dp, if (snap.isNamed) palette.primary.copy(alpha = 0.55f) else palette.border, RoundedCornerShape(7.dp))
                                        .padding(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = (if (snap.isNamed) "📌 " else "") + snap.label,
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = palette.textPrimary
                                            )
                                            Text("${snap.timestamp} · ${snap.yaml.length} байт", fontSize = 10.sp, fontFamily = DesktopMonoFont, color = palette.textMuted)
                                        }
                                        OutlinedButton(onClick = {
                                            renamingSnapId = snap.id
                                            renameSnapInput = snap.label
                                        }) { Text("✎", fontSize = 10.sp) }
                                        TextButton(onClick = {
                                            DesktopStoreManager.deleteYamlSnapshot(snap.id)
                                            historyList = DesktopStoreManager.loadYamlHistory()
                                        }) { Text("✕", fontSize = 10.5.sp, color = palette.danger) }
                                        Button(onClick = {
                                            pushUndo()
                                            val split = DesktopYamlHelper.splitYamlInto3Parts(snap.yaml)
                                            yamlState.part1 = split.first
                                            yamlState.part2 = split.second
                                            yamlState.part3 = split.third
                                            yamlState.markSaved(snap.yaml)
                                            controller.saveConfigYaml(snap.yaml, "Восстановлено: ${snap.label}")
                                            showHistoryDialog = false
                                        }) {
                                            Text("Восстановить", fontSize = 11.sp)
                                        }
                                    }
                                    if (renamingSnapId == snap.id) {
                                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                            OutlinedTextField(
                                                value = renameSnapInput,
                                                onValueChange = { renameSnapInput = it },
                                                label = { Text("Новое название снимка", fontSize = 9.5.sp) },
                                                singleLine = true,
                                                modifier = Modifier.weight(1f)
                                            )
                                            Button(
                                                enabled = renameSnapInput.isNotBlank(),
                                                onClick = {
                                                    DesktopStoreManager.renameYamlSnapshot(snap.id, renameSnapInput.trim())
                                                    historyList = DesktopStoreManager.loadYamlHistory()
                                                    renamingSnapId = null
                                                }
                                            ) { Text("ОК", fontSize = 10.sp) }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showHistoryDialog = false }) { Text("Закрыть") }
            }
        )
    }

    if (showDefaultRefDialog) {
        AlertDialog(
            onDismissRequest = { showDefaultRefDialog = false },
            containerColor = palette.surface,
            title = { Text("Эталонный шаблон config.yaml", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = palette.textPrimary) },
            text = {
                OutlinedTextField(
                    value = DefaultDesktopConfig.defaultYaml,
                    onValueChange = { _: String -> },
                    readOnly = true,
                    textStyle = TextStyle(fontFamily = DesktopMonoFont, fontSize = 11.sp, color = palette.textSecondary),
                    visualTransformation = yamlHighlighter,
                    modifier = Modifier.fillMaxWidth().height(340.dp)
                )
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = {
                        pushUndo()
                        val split = DesktopYamlHelper.splitYamlInto3Parts(DefaultDesktopConfig.defaultYaml)
                        yamlState.part1 = split.first
                        yamlState.part2 = split.second
                        yamlState.part3 = split.third
                        showDefaultRefDialog = false
                    }) {
                        Text("Загрузить в редактор")
                    }
                    TextButton(onClick = { showDefaultRefDialog = false }) { Text("Закрыть") }
                }
            }
        )
    }
}

@Composable
private fun DesktopLogAndTopologyTab(
    controller: DesktopAppController,
    palette: DesktopPalette
) {
    val isCompact = LocalCompactMode.current
    var mode by remember { mutableIntStateOf(1) } // 0: Журнал, 1: Топология, 2: Использование
    var rightMode by remember { mutableIntStateOf(0) } // 0: Адреса, 1: Приложения
    var includeRecentClosed by remember { mutableStateOf(true) }
    var selectedChain by remember { mutableStateOf<String?>(null) }
    var logFilterText by remember { mutableStateOf("") }
    var logLevelFilter by remember { mutableStateOf("ALL") }
    var connSearchText by remember { mutableStateOf("") }
    var usageSlice by remember { mutableIntStateOf(0) } // 0: Цепочки, 1: Приложения, 2: Хосты, 3: Правила
    val snap = controller.snapshot
    val combinedConns = remember(snap.connections, snap.closedConnections, includeRecentClosed) {
        if (includeRecentClosed) (snap.connections + snap.closedConnections) else snap.connections
    }

    Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (isCompact) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(0 to "Журнал (${controller.logs.size})", 1 to "Топология", 2 to "Трафик").forEach { (idx, lbl) ->
                        val active = mode == idx
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(if (active) palette.primary else palette.surface)
                                .border(1.dp, if (active) palette.primary else palette.border, RoundedCornerShape(6.dp))
                                .clickable { mode = idx }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        ) { Text(lbl, fontSize = 11.sp, color = if (active) palette.primaryContent else palette.textPrimary) }
                    }
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "↓ ${formatBytesDesktop(snap.downloadTotal)} · ↑ ${formatBytesDesktop(snap.uploadTotal)} · Акт: ${snap.connections.size} (Недавних: ${snap.closedConnections.size}) · RAM: ${formatBytesDesktop(snap.memoryBytes)}",
                        fontSize = 10.sp,
                        fontFamily = DesktopMonoFont,
                        color = palette.textSecondary,
                        modifier = Modifier.align(Alignment.CenterVertically)
                    )
                    OutlinedButton(onClick = { controller.coreClient.closeAllConnections() }) {
                        Text("Закрыть все", fontSize = 10.sp)
                    }
                }
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                listOf(0 to "Журнал (${controller.logs.size})", 1 to "Топология сети", 2 to "Использование").forEach { (idx, lbl) ->
                    val active = mode == idx
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (active) palette.primary else palette.surface)
                            .border(1.dp, if (active) palette.primary else palette.border, RoundedCornerShape(6.dp))
                            .clickable { mode = idx }
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    ) { Text(lbl, fontSize = 11.sp, color = if (active) palette.primaryContent else palette.textPrimary) }
                }
                Spacer(modifier = Modifier.weight(1f))
                Text(
                    text = "↓ ${formatBytesDesktop(snap.downloadTotal)} · ↑ ${formatBytesDesktop(snap.uploadTotal)} · Активных: ${snap.connections.size} · Недавних: ${snap.closedConnections.size} · RAM: ${formatBytesDesktop(snap.memoryBytes)}",
                    fontSize = 11.sp,
                    fontFamily = DesktopMonoFont,
                    color = palette.textSecondary
                )
                OutlinedButton(onClick = { controller.coreClient.closeAllConnections() }) {
                    Text("Закрыть все", fontSize = 10.sp)
                }
            }
        }

        when (mode) {
            0 -> {
                if (isCompact) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedTextField(
                            value = logFilterText,
                            onValueChange = { logFilterText = it },
                            label = { Text("Фильтр логов (по тегу или тексту)", fontSize = 10.sp) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf("ALL" to "Все", "INFO" to "INFO", "WARN" to "WARN", "ERROR" to "ERROR").forEach { (lvl, lbl) ->
                                val act = logLevelFilter == lvl
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(5.dp))
                                        .background(if (act) palette.primary else palette.surface)
                                        .border(1.dp, if (act) palette.primary else palette.border, RoundedCornerShape(5.dp))
                                        .clickable { logLevelFilter = lvl }
                                        .padding(horizontal = 8.dp, vertical = 5.dp)
                                ) {
                                    Text(lbl, fontSize = 10.sp, color = if (act) palette.primaryContent else palette.textPrimary)
                                }
                            }
                            OutlinedButton(onClick = {
                                val text = controller.logs.joinToString("\n") { "[${it.time}] [${it.level}] [${it.tag}] ${it.message}" }
                                DesktopTgWsManager.copyLinkToClipboard(text)
                            }) { Text("Копировать", fontSize = 10.sp) }
                            OutlinedButton(onClick = { controller.logs = emptyList() }) { Text("Очистить", fontSize = 10.sp) }
                        }
                    }
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = logFilterText,
                            onValueChange = { logFilterText = it },
                            label = { Text("Фильтр логов (по тегу или тексту)", fontSize = 10.sp) },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        listOf("ALL" to "Все", "INFO" to "INFO", "WARN" to "WARN", "ERROR" to "ERROR").forEach { (lvl, lbl) ->
                            val act = logLevelFilter == lvl
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(if (act) palette.primary else palette.surface)
                                    .border(1.dp, if (act) palette.primary else palette.border, RoundedCornerShape(5.dp))
                                    .clickable { logLevelFilter = lvl }
                                    .padding(horizontal = 8.dp, vertical = 5.dp)
                            ) {
                                Text(lbl, fontSize = 10.sp, color = if (act) palette.primaryContent else palette.textPrimary)
                            }
                        }
                        OutlinedButton(onClick = {
                            val text = controller.logs.joinToString("\n") { "[${it.time}] [${it.level}] [${it.tag}] ${it.message}" }
                            DesktopTgWsManager.copyLinkToClipboard(text)
                        }) { Text("Копировать", fontSize = 10.sp) }
                        OutlinedButton(onClick = { controller.logs = emptyList() }) { Text("Очистить", fontSize = 10.sp) }
                    }
                }
                val filteredLogs = remember(controller.logs, logFilterText, logLevelFilter) {
                    controller.logs.filter { item ->
                        (logLevelFilter == "ALL" || item.level.equals(logLevelFilter, true)) &&
                            (logFilterText.isBlank() || item.message.contains(logFilterText, true) || item.tag.contains(logFilterText, true))
                    }
                }
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth().background(palette.editorBg, RoundedCornerShape(8.dp)).padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    items(filteredLogs) { item ->
                        Text(
                            text = "[${item.time}] [${item.level}] [${item.tag}] ${item.message}",
                            fontSize = 11.sp,
                            fontFamily = DesktopMonoFont,
                            color = when (item.level) {
                                "ERROR" -> palette.danger
                                "WARN" -> palette.warning
                                else -> palette.textSecondary
                            }
                        )
                    }
                }
            }
            1 -> {
                val configuredTargets = remember(controller.configYaml, controller.liveProxyGroups) {
                    val fromYaml = DesktopYamlHelper.extractAllTargetsForPicker(controller.configYaml)
                    val fromLive = controller.liveProxyGroups.map { grp -> "${grp.name} → ${grp.now}" }
                    (fromLive + fromYaml + listOf("DIRECT")).distinct()
                }
                // Левая колонка: все активные/недавние маршруты + все настроенные в конфиге прокси/группы (чтобы топология никогда не была пустой)
                val exits = remember(combinedConns, configuredTargets) {
                    val byChain = combinedConns.groupBy { it.chainPath }
                    val activeEntries = byChain.entries.map { (chain, list) ->
                        val activeCnt = list.count { it.isActive }
                        val totalBytes = list.sumOf { it.download + it.upload }
                        Triple(chain, list.size, activeCnt to totalBytes)
                    }.sortedWith(compareByDescending<Triple<String, Int, Pair<Int, Long>>> { it.third.first }.thenByDescending { it.second })

                    val existingNames = activeEntries.map { it.first }.toSet()
                    val idleEntries = configuredTargets
                        .filterNot { t -> existingNames.any { it == t || it.startsWith("$t ") || it.endsWith("→ $t") } }
                        .take(12)
                        .map { Triple(it, 0, 0 to 0L) }
                    activeEntries + idleEntries
                }
                val rightItems = remember(combinedConns, rightMode, selectedChain) {
                    val src = if (selectedChain != null) {
                        combinedConns.filter { it.chainPath == selectedChain || it.chains.contains(selectedChain!!.substringBefore(" → ")) }
                    } else {
                        combinedConns
                    }
                    if (rightMode == 0) {
                        src.groupBy { it.displayHost }.entries.map { (h, list) ->
                            Triple(h, list.firstOrNull()?.process.orEmpty().ifBlank { "Система" }, list)
                        }
                    } else {
                        src.groupBy { it.process.ifBlank { "Система" } }.entries.map { (p, list) ->
                            Triple(p, list.firstOrNull()?.displayHost.orEmpty(), list)
                        }
                    }.sortedWith(
                        compareByDescending<Triple<String, String, List<DesktopConnectionItem>>> { it.third.count { c -> c.isActive } }
                            .thenByDescending { it.third.sumOf { c -> c.download + c.upload } }
                    ).take(45)
                }

                var boxCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
                val leftCoords = remember(exits.size) { mutableStateMapOf<Int, LayoutCoordinates>() }
                val rightCoords = remember(rightItems.size, rightMode) { mutableStateMapOf<Int, LayoutCoordinates>() }

                Column(
                    modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    // График скорости за последние 60 секунд (↓ / ↑)
                    if (controller.speedHistory.isNotEmpty()) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(palette.surface, RoundedCornerShape(10.dp))
                                .border(1.dp, palette.border, RoundedCornerShape(10.dp))
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text("Скорость (60 сек)", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = palette.textSecondary)
                                Text(
                                    text = "↓ ${formatSpeedDesktop(snap.downSpeed)} · ↑ ${formatSpeedDesktop(snap.upSpeed)}",
                                    fontSize = 11.sp,
                                    fontFamily = DesktopMonoFont,
                                    color = palette.primary
                                )
                            }
                            val history = controller.speedHistory
                            Canvas(modifier = Modifier.fillMaxWidth().height(54.dp)) {
                                val maxVal = (history.maxOfOrNull { maxOf(it.first, it.second) } ?: 1024L).coerceAtLeast(1024L).toFloat()
                                val stepX = size.width / (history.size.coerceAtLeast(2) - 1).toFloat()
                                val downPath = Path()
                                val upPath = Path()
                                history.forEachIndexed { idx, (d, u) ->
                                    val x = idx * stepX
                                    val yDown = size.height - (d.toFloat() / maxVal) * (size.height - 6f) - 3f
                                    val yUp = size.height - (u.toFloat() / maxVal) * (size.height - 6f) - 3f
                                    if (idx == 0) {
                                        downPath.moveTo(x, yDown)
                                        upPath.moveTo(x, yUp)
                                    } else {
                                        downPath.lineTo(x, yDown)
                                        upPath.lineTo(x, yUp)
                                    }
                                }
                                drawPath(downPath, palette.primary, style = Stroke(width = 2.2f, cap = StrokeCap.Round))
                                drawPath(upPath, palette.success, style = Stroke(width = 1.6f, cap = StrokeCap.Round))
                            }
                        }
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(palette.surface, RoundedCornerShape(10.dp))
                            .border(1.dp, palette.border, RoundedCornerShape(10.dp))
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                "Маршруты и прокси (${exits.size}) → Цели трафика (${rightItems.size})",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.textPrimary,
                                modifier = Modifier.align(Alignment.CenterVertically)
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                listOf(0 to "Адреса", 1 to "Приложения").forEach { (rm, lbl) ->
                                    val act = rightMode == rm
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(5.dp))
                                            .background(if (act) palette.primary else palette.editorBg)
                                            .clickable { rightMode = rm }
                                            .padding(horizontal = 8.dp, vertical = 4.dp)
                                    ) { Text(lbl, fontSize = 10.sp, color = if (act) palette.primaryContent else palette.textSecondary) }
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                listOf(
                                    true to "Активные + Недавние (${snap.connections.size + snap.closedConnections.size})",
                                    false to "Только активные (${snap.connections.size})"
                                ).forEach { (incClosed, lbl) ->
                                    val act = includeRecentClosed == incClosed
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(5.dp))
                                            .background(if (act) palette.primarySoftBg else palette.editorBg)
                                            .border(1.dp, if (act) palette.primary else palette.border, RoundedCornerShape(5.dp))
                                            .clickable { includeRecentClosed = incClosed }
                                            .padding(horizontal = 8.dp, vertical = 4.dp)
                                    ) { Text(lbl, fontSize = 10.sp, color = if (act) palette.primary else palette.textSecondary) }
                                }
                            }
                            if (selectedChain != null) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(5.dp))
                                        .background(palette.warning.copy(alpha = 0.14f))
                                        .border(1.dp, palette.warning, RoundedCornerShape(5.dp))
                                        .clickable { selectedChain = null }
                                        .padding(horizontal = 8.dp, vertical = 4.dp)
                                ) {
                                    Text("Фильтр: $selectedChain ✕", fontSize = 10.sp, color = palette.warning)
                                }
                            }
                        }

                        if (!controller.running && combinedConns.isEmpty()) {
                            Text(
                                "Роутер сейчас остановлен — слева показаны прокси и группы из текущего config.yaml. Нажмите «Запустить роутер» на вкладке Главная, чтобы увидеть живые потоки трафика.",
                                fontSize = 11.sp,
                                color = palette.textSecondary
                            )
                        }

                        // Авто-расширяемый блок схемы без фиксированной высоты и без обрезки
                        Box(modifier = Modifier.fillMaxWidth().onGloballyPositioned { boxCoords = it }) {
                            Canvas(modifier = Modifier.matchParentSize()) {
                                val parent = boxCoords?.takeIf { it.isAttached } ?: return@Canvas
                                val exitIdx = exits.mapIndexed { i, p -> p.first to i }.toMap()
                                rightItems.forEachIndexed { rIdx, (_, _, conns) ->
                                    val rChild = rightCoords[rIdx]?.takeIf { it.isAttached } ?: return@forEachIndexed
                                    val end = parent.localPositionOf(rChild, Offset(0f, rChild.size.height / 2f))
                                    val hasLive = conns.any { it.isActive }
                                    conns.map { it.chainPath }.distinct().forEach { ch ->
                                        val lIdx = exitIdx[ch] ?: return@forEach
                                        val lChild = leftCoords[lIdx]?.takeIf { it.isAttached } ?: return@forEach
                                        val start = parent.localPositionOf(lChild, Offset(lChild.size.width.toFloat(), lChild.size.height / 2f))
                                        val dx = (end.x - start.x).coerceAtLeast(16f)
                                        val path = Path().apply {
                                            moveTo(start.x, start.y)
                                            cubicTo(start.x + dx * 0.48f, start.y, end.x - dx * 0.48f, end.y, end.x, end.y)
                                        }
                                        val lineColor = if (hasLive) palette.primary.copy(alpha = 0.72f) else palette.textMuted.copy(alpha = 0.35f)
                                        drawPath(path, lineColor, style = Stroke(width = if (hasLive) 2.2f else 1.4f, cap = StrokeCap.Round))
                                    }
                                }
                            }
                            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                                Column(modifier = Modifier.weight(0.38f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    exits.forEachIndexed { idx, (chain, totalCnt, activeAndBytes) ->
                                        val (activeCnt, totalBytes) = activeAndBytes
                                        val sel = selectedChain == chain
                                        val displayChain = if (chain == "ByeDPI" || chain.endsWith("→ ByeDPI")) {
                                            val modeTag = if (controller.settings.isZapretActiveStrategy) "Zapret" else "ByeDPI"
                                            "$chain [$modeTag]"
                                        } else chain
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .onGloballyPositioned { leftCoords[idx] = it }
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(if (sel) palette.primarySoftBg else palette.editorBg)
                                                .border(
                                                    1.dp,
                                                    when {
                                                        sel -> palette.primary
                                                        activeCnt > 0 -> palette.primary.copy(alpha = 0.45f)
                                                        else -> palette.border
                                                    },
                                                    RoundedCornerShape(6.dp)
                                                )
                                                .clickable { selectedChain = if (sel) null else chain }
                                                .padding(8.dp)
                                        ) {
                                            Text(displayChain, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = if (activeCnt > 0 || sel) palette.primary else palette.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Text(
                                                text = if (totalCnt > 0) {
                                                    "Акт: $activeCnt / Всего: $totalCnt · ${formatBytesDesktop(totalBytes)}"
                                                } else {
                                                    "Ожидание трафика (0 соед.)"
                                                },
                                                fontSize = 9.sp,
                                                fontFamily = DesktopMonoFont,
                                                color = if (activeCnt > 0) palette.success else palette.textMuted
                                            )
                                        }
                                    }
                                }
                                Spacer(modifier = Modifier.weight(0.16f))
                                Column(modifier = Modifier.weight(0.46f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    if (rightItems.isEmpty()) {
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(palette.editorBg)
                                                .border(1.dp, palette.border, RoundedCornerShape(6.dp))
                                                .padding(10.dp),
                                            verticalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Text("Нет зафиксированных соединений", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = palette.textSecondary)
                                            Text("Откройте любой сайт или приложение при запущенном роутере — здесь сразу появятся целевые хосты, приложения и линии маршрутов.", fontSize = 10.sp, color = palette.textMuted)
                                        }
                                    }
                                    rightItems.forEachIndexed { idx, (title, sub, list) ->
                                        val activeCnt = list.count { it.isActive }
                                        val totalBytes = list.sumOf { it.download + it.upload }
                                        val liveDown = list.sumOf { it.downSpeed }
                                        val liveUp = list.sumOf { it.upSpeed }
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .onGloballyPositioned { rightCoords[idx] = it }
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(palette.editorBg)
                                                .border(1.dp, if (activeCnt > 0) palette.primary.copy(alpha = 0.45f) else palette.border, RoundedCornerShape(6.dp))
                                                .padding(8.dp)
                                        ) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(title, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                                Text(
                                                    text = if (activeCnt > 0) "● $activeCnt акт." else "закр. (${list.size})",
                                                    fontSize = 9.sp,
                                                    fontFamily = DesktopMonoFont,
                                                    color = if (activeCnt > 0) palette.success else palette.textMuted
                                                )
                                            }
                                            Text(
                                                text = buildString {
                                                    append("$sub · ${formatBytesDesktop(totalBytes)}")
                                                    if (liveDown + liveUp > 0L) {
                                                        append(" · ↓${formatSpeedDesktop(liveDown)} ↑${formatSpeedDesktop(liveUp)}")
                                                    }
                                                },
                                                fontSize = 9.sp,
                                                fontFamily = DesktopMonoFont,
                                                color = palette.textMuted,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            2 -> {
                // Аналитика использования трафика в 4 разрезах (Цепочки / Приложения / Хосты / Правила) + список соединений
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(0 to "Прокси / цепочки", 1 to "Приложения", 2 to "Хосты", 3 to "Правила", 4 to "Все соединения (${combinedConns.size})").forEach { (idx, lbl) ->
                            val act = usageSlice == idx
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(if (act) palette.primary else palette.surface)
                                    .border(1.dp, if (act) palette.primary else palette.border, RoundedCornerShape(6.dp))
                                    .clickable { usageSlice = idx }
                                    .padding(horizontal = 9.dp, vertical = 5.dp)
                            ) {
                                Text(lbl, fontSize = 10.sp, color = if (act) palette.primaryContent else palette.textPrimary)
                            }
                        }
                    }
                    OutlinedTextField(
                        value = connSearchText,
                        onValueChange = { connSearchText = it },
                        label = { Text("Фильтр по хосту, приложению или цепочке", fontSize = 10.sp) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                if (usageSlice in 0..3) {
                    val groupedStats = remember(combinedConns, usageSlice, connSearchText) {
                        val map = linkedMapOf<String, Triple<Long, Long, Int>>()
                        combinedConns.forEach { c ->
                            val key = when (usageSlice) {
                                0 -> c.chainPath
                                1 -> c.process.ifBlank { "Система" }
                                2 -> c.displayHost
                                else -> c.rule.ifBlank { "MATCH" }
                            }
                            if (connSearchText.isBlank() || key.contains(connSearchText, true)) {
                                val prev = map[key] ?: Triple(0L, 0L, 0)
                                map[key] = Triple(prev.first + c.download, prev.second + c.upload, prev.third + 1)
                            }
                        }
                        map.entries.sortedByDescending { it.value.first + it.value.second }
                    }
                    val totalTraffic = remember(groupedStats) {
                        groupedStats.sumOf { it.value.first + it.value.second }.coerceAtLeast(1L)
                    }
                    LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        items(groupedStats, key = { it.key }) { (title, stats) ->
                            val (dl, ul, count) = stats
                            val share = ((dl + ul).toDouble() / totalTraffic.toDouble()).toFloat().coerceIn(0f, 1f)
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(palette.surface, RoundedCornerShape(8.dp))
                                    .border(1.dp, palette.border, RoundedCornerShape(8.dp))
                                    .padding(horizontal = 10.dp, vertical = 7.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                if (isCompact) {
                                    Text(title, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, fontFamily = DesktopMonoFont, color = palette.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        text = "↓${formatBytesDesktop(dl)} · ↑${formatBytesDesktop(ul)} · $count соед. (${(share * 100).toInt()}%)",
                                        fontSize = 10.sp,
                                        fontFamily = DesktopMonoFont,
                                        color = palette.primary
                                    )
                                } else {
                                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Text(title, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, fontFamily = DesktopMonoFont, color = palette.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                        Text(
                                            text = "↓${formatBytesDesktop(dl)} · ↑${formatBytesDesktop(ul)} · $count соед. (${(share * 100).toInt()}%)",
                                            fontSize = 10.sp,
                                            fontFamily = DesktopMonoFont,
                                            color = palette.primary
                                        )
                                    }
                                }
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(5.dp)
                                        .clip(RoundedCornerShape(3.dp))
                                        .background(palette.editorBg)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth(share.coerceAtLeast(0.02f))
                                            .fillMaxHeight()
                                            .background(palette.primary)
                                    )
                                }
                            }
                        }
                    }
                } else {
                    val filteredConns = remember(combinedConns, connSearchText) {
                        if (connSearchText.isBlank()) combinedConns
                        else combinedConns.filter {
                            it.displayHost.contains(connSearchText, true) ||
                                it.process.contains(connSearchText, true) ||
                                it.chainPath.contains(connSearchText, true)
                        }
                    }
                    LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        items(filteredConns, key = { it.id + "_" + it.isActive }) { conn ->
                            if (isCompact) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(palette.surface, RoundedCornerShape(8.dp))
                                        .border(1.dp, if (conn.isActive) palette.primary.copy(alpha = 0.45f) else palette.border, RoundedCornerShape(8.dp))
                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(
                                        text = (if (conn.isActive) "● " else "○ ") + "${conn.displayHost}:${conn.dstPort}",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        fontFamily = DesktopMonoFont,
                                        color = if (conn.isActive) palette.textPrimary else palette.textSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text("${conn.process.ifBlank { "Система" }} · ${conn.chainPath} · ${conn.rule}", fontSize = 10.sp, color = palette.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text("↓${formatBytesDesktop(conn.download)} ↑${formatBytesDesktop(conn.upload)}", fontSize = 10.sp, fontFamily = DesktopMonoFont, color = palette.textSecondary)
                                        if (conn.isActive) {
                                            TextButton(onClick = { controller.coreClient.closeConnection(conn.id) }) {
                                                Text("✕ Закрыть", fontSize = 10.sp, color = palette.danger)
                                            }
                                        }
                                    }
                                }
                            } else {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(palette.surface, RoundedCornerShape(8.dp))
                                        .border(1.dp, if (conn.isActive) palette.primary.copy(alpha = 0.45f) else palette.border, RoundedCornerShape(8.dp))
                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = (if (conn.isActive) "● " else "○ ") + "${conn.displayHost}:${conn.dstPort}",
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            fontFamily = DesktopMonoFont,
                                            color = if (conn.isActive) palette.textPrimary else palette.textSecondary
                                        )
                                        Text("${conn.process.ifBlank { "Система" }} · ${conn.chainPath} · ${conn.rule}", fontSize = 10.sp, color = palette.textMuted)
                                    }
                                    Text("↓${formatBytesDesktop(conn.download)} ↑${formatBytesDesktop(conn.upload)}", fontSize = 10.sp, fontFamily = DesktopMonoFont, color = palette.textSecondary)
                                    if (conn.isActive) {
                                        TextButton(onClick = { controller.coreClient.closeConnection(conn.id) }) {
                                            Text("✕", fontSize = 11.sp, color = palette.danger)
                                        }
                                    } else {
                                        Text("завершено", fontSize = 9.5.sp, fontFamily = DesktopMonoFont, color = palette.textMuted, modifier = Modifier.padding(horizontal = 6.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DesktopSettingsTab(
    controller: DesktopAppController,
    palette: DesktopPalette
) {
    val isCompact = LocalCompactMode.current
    val s = controller.settings
    val scope = rememberCoroutineScope()
    var subTab by remember { mutableIntStateOf(0) } // 0: Профили и синхронизация, 1: Подписки и Geo-базы, 2: Система и тема
    var hexInput by remember(s.accentColorHex) { mutableStateOf(s.accentColorHex) }
    var syncStatus by remember { mutableStateOf("") }
    var newProfileName by remember { mutableStateOf("") }
    var newSubName by remember { mutableStateOf("") }
    var newSubUrl by remember { mutableStateOf("") }
    var subStatusMsg by remember { mutableStateOf("") }
    var geoBusy by remember { mutableStateOf(false) }
    var geoStatus by remember { mutableStateOf(DesktopStoreManager.geoStatusSummary()) }
    var mixedPortInput by remember(s.mixedPort) { mutableStateOf(s.mixedPort.toString()) }
    var deviceNameInput by remember(s.deviceName) { mutableStateOf(s.deviceName) }
    var osAutoStartStatus by remember { mutableStateOf("") }
    var osAutoStartBusy by remember { mutableStateOf(false) }

    // Модульный экспорт / импорт чистого YAML (3 символические части)
    var yamlSelPart1 by remember { mutableStateOf(true) }
    var yamlSelPart2 by remember { mutableStateOf(true) }
    var yamlSelPart3 by remember { mutableStateOf(true) }
    var yamlAutoApplyPatches by remember { mutableStateOf(true) }
    var yamlIoStatus by remember { mutableStateOf("") }

    // Точечный патч прокси (несколько версий одного прокси под разные профили)
    val parsedProxiesForPatch = remember(controller.configYaml) {
        DesktopYamlHelper.parseProxyEntries(controller.configYaml)
    }
    val allPatchProxyNames = remember(parsedProxiesForPatch, controller.proxyPatches) {
        (parsedProxiesForPatch.map { it.name } + controller.proxyPatches.map { it.proxyName })
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinctBy { it.lowercase(Locale.US) }
    }
    var patchProxyName by remember { mutableStateOf(allPatchProxyNames.firstOrNull().orEmpty()) }
    var patchProfileKey by remember(s.activeProfileId) { mutableStateOf(s.activeProfileId) }
    var patchYamlInput by remember { mutableStateOf("") }
    var patchLinkInput by remember { mutableStateOf("") }
    var patchStatusMsg by remember { mutableStateOf("") }

    LaunchedEffect(patchProxyName, patchProfileKey, controller.proxyPatches, controller.configYaml) {
        if (patchProxyName.isNotBlank() && patchProfileKey.isNotBlank()) {
            val existing = controller.proxyPatches.firstOrNull {
                it.proxyName.equals(patchProxyName, ignoreCase = true) &&
                    it.profileKey.equals(patchProfileKey, ignoreCase = true)
            }
            patchYamlInput = existing?.proxyYamlBlock
                ?: parsedProxiesForPatch.firstOrNull { it.name.equals(patchProxyName, ignoreCase = true) }?.rawBlock
                ?: ""
        }
    }

    LaunchedEffect(subTab) {
        if (subTab == 2) {
            val actual = withContext(Dispatchers.IO) { DesktopAutoStartManager.isEnabled() }
            if (actual != s.autoStartWithOs) {
                controller.updateSettings(s.copy(autoStartWithOs = actual))
            }
        }
    }

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Переключатель 3 подвкладок Настроек (адаптивный, как на Android)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            listOf(
                0 to (if (isCompact) "Профили и синк" else "Профили и синхронизация"),
                1 to (if (isCompact) "Подписки и Geo" else "Подписки и Geo-базы"),
                2 to (if (isCompact) "Система и тема" else "Система и оформление")
            ).forEach { (idx, title) ->
                val active = subTab == idx
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(7.dp))
                        .background(if (active) palette.primary else palette.surface)
                        .border(1.dp, if (active) palette.primary else palette.border, RoundedCornerShape(7.dp))
                        .clickable { subTab = idx }
                        .padding(horizontal = 12.dp, vertical = 7.dp)
                ) {
                    Text(title, fontSize = 12.sp, fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal, color = if (active) palette.primaryContent else palette.textPrimary)
                }
            }
        }

        when (subTab) {
            0 -> {
                // Управление профилями (создание, переключение, дублирование, удаление)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(palette.surface, RoundedCornerShape(12.dp))
                        .border(1.dp, palette.border, RoundedCornerShape(12.dp))
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("Коллекция профилей (${controller.profiles.size})", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = palette.textPrimary)
                    val createProfileAction = {
                        val id = "prof-" + System.currentTimeMillis()
                        val entry = DesktopProfileEntry(id, newProfileName.trim(), controller.configYaml)
                        val updated = controller.profiles + entry
                        controller.profiles = updated
                        DesktopStoreManager.saveProfiles(updated)
                        controller.switchProfile(id)
                        newProfileName = ""
                    }
                    if (isCompact) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedTextField(
                                value = newProfileName,
                                onValueChange = { newProfileName = it },
                                label = { Text("Название нового профиля", fontSize = 10.sp) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Button(
                                enabled = newProfileName.isNotBlank(),
                                onClick = createProfileAction,
                                modifier = Modifier.fillMaxWidth()
                            ) { Text("+ Создать из текущего YAML", fontSize = 11.sp) }
                        }
                    } else {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(
                                value = newProfileName,
                                onValueChange = { newProfileName = it },
                                label = { Text("Название нового профиля", fontSize = 10.sp) },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            Button(
                                enabled = newProfileName.isNotBlank(),
                                onClick = createProfileAction
                            ) { Text("+ Создать из текущего YAML", fontSize = 11.sp) }
                        }
                    }

                    var editingProfileMeta by remember { mutableStateOf<DesktopProfileEntry?>(null) }
                    var metaNameInput by remember { mutableStateOf("") }
                    var metaDevicesInput by remember { mutableStateOf("") }
                    var metaTriggerChoice by remember { mutableStateOf("any") }
                    var metaSsidsInput by remember { mutableStateOf("") }

                    controller.profiles.forEach { prof ->
                        val active = prof.id == s.activeProfileId
                        val isPinnedHere = prof.deviceNames.any { it.equals(s.deviceName, ignoreCase = true) }
                        val triggerBadge = when (prof.networkTrigger.lowercase(Locale.US)) {
                            "wifi" -> if (prof.wifiSsids.isNotEmpty()) "Wi-Fi (${prof.wifiSsids.joinToString(", ")})" else "Wi-Fi"
                            "mobile" -> "Мобильная сеть"
                            else -> ""
                        }
                        val metaSubLine = buildString {
                            append("ID: ${prof.id} · ${prof.configYaml.length} байт")
                            if (prof.deviceNames.isNotEmpty()) append(" · ★ ${prof.deviceNames.joinToString(", ")}")
                            if (triggerBadge.isNotEmpty()) append(" · 📡 $triggerBadge")
                        }
                        val togglePinAction = {
                            val updatedList = controller.profiles.map { p ->
                                if (p.id == prof.id) {
                                    val nextDevs = if (isPinnedHere) {
                                        p.deviceNames.filterNot { it.equals(s.deviceName, ignoreCase = true) }
                                    } else {
                                        (p.deviceNames + s.deviceName).distinct()
                                    }
                                    p.copy(deviceNames = nextDevs)
                                } else p
                            }
                            controller.profiles = updatedList
                            DesktopStoreManager.saveProfiles(updatedList)
                        }
                        val openMetaEditor = {
                            editingProfileMeta = prof
                            metaNameInput = prof.name
                            metaDevicesInput = prof.deviceNames.joinToString(", ")
                            metaTriggerChoice = prof.networkTrigger.ifBlank { "any" }
                            metaSsidsInput = prof.wifiSsids.joinToString(", ")
                        }
                        if (isCompact) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(if (active) palette.primarySoftBg else palette.editorBg, RoundedCornerShape(8.dp))
                                    .border(1.dp, if (active) palette.primary else palette.border, RoundedCornerShape(8.dp))
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Column {
                                    Text(prof.name + (if (active) " (активен)" else ""), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
                                    Text(metaSubLine, fontSize = 10.sp, fontFamily = DesktopMonoFont, color = palette.textMuted)
                                }
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    if (!active) {
                                        Button(onClick = {
                                            controller.switchProfile(prof.id)
                                            if (controller.running) scope.launch(Dispatchers.IO) { controller.reloadIfRunning() }
                                        }) { Text("Активировать", fontSize = 11.sp) }
                                    }
                                    OutlinedButton(onClick = togglePinAction) {
                                        Text(if (isPinnedHere) "★ Закреплён" else "☆ Закрепить за ПК", fontSize = 11.sp)
                                    }
                                    OutlinedButton(onClick = openMetaEditor) { Text("⚙ Параметры", fontSize = 11.sp) }
                                    OutlinedButton(onClick = {
                                        val dupId = "prof-" + System.currentTimeMillis()
                                        val dup = prof.copy(id = dupId, name = "${prof.name} (копия)")
                                        val updated = controller.profiles + dup
                                        controller.profiles = updated
                                        DesktopStoreManager.saveProfiles(updated)
                                    }) { Text("Дублировать", fontSize = 11.sp) }
                                    if (controller.profiles.size > 1) {
                                        TextButton(onClick = {
                                            val updated = controller.profiles.filterNot { it.id == prof.id }
                                            controller.profiles = updated
                                            DesktopStoreManager.saveProfiles(updated)
                                            if (active) controller.switchProfile(updated.first().id)
                                        }) { Text("✕ Удалить", fontSize = 11.sp, color = palette.danger) }
                                    }
                                }
                            }
                        } else {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(if (active) palette.primarySoftBg else palette.editorBg, RoundedCornerShape(8.dp))
                                    .border(1.dp, if (active) palette.primary else palette.border, RoundedCornerShape(8.dp))
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(prof.name + (if (active) " (активен)" else ""), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
                                    Text(metaSubLine, fontSize = 10.sp, fontFamily = DesktopMonoFont, color = palette.textMuted)
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                    if (!active) {
                                        Button(onClick = {
                                            controller.switchProfile(prof.id)
                                            if (controller.running) scope.launch(Dispatchers.IO) { controller.reloadIfRunning() }
                                        }) { Text("Активировать", fontSize = 11.sp) }
                                    }
                                    OutlinedButton(onClick = togglePinAction) {
                                        Text(if (isPinnedHere) "★ На этом ПК" else "☆ Закрепить", fontSize = 11.sp)
                                    }
                                    OutlinedButton(onClick = openMetaEditor) { Text("⚙", fontSize = 11.sp) }
                                    OutlinedButton(onClick = {
                                        val dupId = "prof-" + System.currentTimeMillis()
                                        val dup = prof.copy(id = dupId, name = "${prof.name} (копия)")
                                        val updated = controller.profiles + dup
                                        controller.profiles = updated
                                        DesktopStoreManager.saveProfiles(updated)
                                    }) { Text("Дублировать", fontSize = 11.sp) }
                                    if (controller.profiles.size > 1) {
                                        TextButton(onClick = {
                                            val updated = controller.profiles.filterNot { it.id == prof.id }
                                            controller.profiles = updated
                                            DesktopStoreManager.saveProfiles(updated)
                                            if (active) controller.switchProfile(updated.first().id)
                                        }) { Text("✕", fontSize = 11.sp, color = palette.danger) }
                                    }
                                }
                            }
                        }
                    }

                    editingProfileMeta?.let { targetProf ->
                        AlertDialog(
                            onDismissRequest = { editingProfileMeta = null },
                            title = { Text("Параметры профиля «${targetProf.name}»", fontSize = 14.sp, fontWeight = FontWeight.Bold) },
                            text = {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedTextField(
                                        value = metaNameInput,
                                        onValueChange = { metaNameInput = it },
                                        label = { Text("Название профиля", fontSize = 10.sp) },
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    OutlinedTextField(
                                        value = metaDevicesInput,
                                        onValueChange = { metaDevicesInput = it },
                                        label = { Text("Привязанные устройства (через запятую, например: ${s.deviceName}, Phone)", fontSize = 10.sp) },
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    Text("Автопереключение по типу сети (для синхронизации с Android):", fontSize = 11.sp, color = palette.textSecondary)
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        listOf("any" to "Любая сеть", "wifi" to "Только Wi-Fi", "mobile" to "Мобильная сеть").forEach { (k, lbl) ->
                                            val act = metaTriggerChoice.equals(k, ignoreCase = true)
                                            Box(
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(6.dp))
                                                    .background(if (act) palette.primary else palette.editorBg)
                                                    .border(1.dp, if (act) palette.primary else palette.border, RoundedCornerShape(6.dp))
                                                    .clickable { metaTriggerChoice = k }
                                                    .padding(horizontal = 9.dp, vertical = 5.dp)
                                            ) {
                                                Text(lbl, fontSize = 10.5.sp, color = if (act) palette.primaryContent else palette.textPrimary)
                                            }
                                        }
                                    }
                                    if (metaTriggerChoice.equals("wifi", ignoreCase = true)) {
                                        OutlinedTextField(
                                            value = metaSsidsInput,
                                            onValueChange = { metaSsidsInput = it },
                                            label = { Text("Wi-Fi SSID (через запятую, пусто = любой Wi-Fi)", fontSize = 10.sp) },
                                            singleLine = true,
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    }
                                }
                            },
                            confirmButton = {
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    TextButton(onClick = { editingProfileMeta = null }) { Text("Отмена") }
                                    Button(
                                        enabled = metaNameInput.isNotBlank(),
                                        onClick = {
                                            val devs = metaDevicesInput.split(",").map { it.trim() }.filter { it.isNotEmpty() }.distinct()
                                            val ssids = metaSsidsInput.split(",").map { it.trim() }.filter { it.isNotEmpty() }.distinct()
                                            val updatedList = controller.profiles.map { p ->
                                                if (p.id == targetProf.id) {
                                                    p.copy(
                                                        name = metaNameInput.trim(),
                                                        deviceNames = devs,
                                                        networkTrigger = metaTriggerChoice,
                                                        wifiSsids = ssids
                                                    )
                                                } else p
                                            }
                                            controller.profiles = updatedList
                                            DesktopStoreManager.saveProfiles(updatedList)
                                            editingProfileMeta = null
                                        }
                                    ) { Text("Сохранить") }
                                }
                            }
                        )
                    }
                }

                // Кроссплатформенная синхронизация (JSON v1 с Android) + автосинхронизация в общий файл
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(palette.surface, RoundedCornerShape(12.dp))
                        .border(1.dp, palette.border, RoundedCornerShape(12.dp))
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("Синхронизация с Android и облачной папкой (JSON v1)", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = palette.textPrimary)
                    Text(
                        text = "Файл автосинхронизации (OneDrive / Syncthing / Google Drive): при любом сохранении настроек или YAML приложение автоматически обновляет указанный JSON-файл.",
                        fontSize = 11.sp,
                        color = palette.textSecondary
                    )
                    val pickSyncFile = {
                        val chooser = JFileChooser(DesktopDirs.dataDir).apply {
                            selectedFile = File(DesktopDirs.dataDir, "mwExtendedRoutes-sync.json")
                            fileFilter = FileNameExtensionFilter("JSON", "json")
                        }
                        if (chooser.showSaveDialog(null) == JFileChooser.APPROVE_OPTION) {
                            controller.updateSettings(s.copy(autoSyncFilePath = chooser.selectedFile.absolutePath))
                            syncStatus = "Назначен файл автосинхронизации: ${chooser.selectedFile.absolutePath}"
                        }
                    }
                    if (isCompact) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedTextField(
                                value = s.autoSyncFilePath,
                                onValueChange = { controller.updateSettings(s.copy(autoSyncFilePath = it)) },
                                label = { Text("Путь к mwExtendedRoutes-sync.json", fontSize = 10.sp) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedButton(onClick = pickSyncFile, modifier = Modifier.fillMaxWidth()) { Text("Выбрать файл...", fontSize = 11.sp) }
                        }
                    } else {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(
                                value = s.autoSyncFilePath,
                                onValueChange = { controller.updateSettings(s.copy(autoSyncFilePath = it)) },
                                label = { Text("Путь к общему файлу mwExtendedRoutes-sync.json", fontSize = 10.sp) },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedButton(onClick = pickSyncFile) { Text("Выбрать...", fontSize = 11.sp) }
                        }
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Button(onClick = {
                            val chooser = JFileChooser(DesktopDirs.dataDir).apply {
                                selectedFile = File(DesktopDirs.dataDir, "mwExtendedRoutes-sync.json")
                                fileFilter = FileNameExtensionFilter("JSON", "json")
                            }
                            if (chooser.showSaveDialog(null) == JFileChooser.APPROVE_OPTION) {
                                chooser.selectedFile.writeText(
                                    DesktopSettingsStore.exportSharedJsonV1(s, controller.configYaml, controller.profiles, controller.proxyPatches),
                                    Charsets.UTF_8
                                )
                                syncStatus = "Экспортировано (профили + 3 части + точечные патчи): ${chooser.selectedFile.name}"
                            }
                        }) { Text("Экспорт JSON v1", fontSize = 11.sp) }

                        OutlinedButton(onClick = {
                            val chooser = JFileChooser(DesktopDirs.dataDir).apply {
                                fileFilter = FileNameExtensionFilter("JSON", "json")
                            }
                            if (chooser.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) {
                                runCatching {
                                    val (nextSettings, importedYaml) = DesktopSettingsStore.importSharedJsonV1(chooser.selectedFile.readText(Charsets.UTF_8), s)
                                    controller.proxyPatches = DesktopStoreManager.loadProxyPatches()
                                    controller.updateSettings(nextSettings)
                                    if (importedYaml != null) {
                                        controller.saveConfigYaml(importedYaml, "Импорт JSON v1")
                                        controller.applyActiveProxyPatches("Авто-патч после JSON v1")
                                    }
                                    syncStatus = "Импортировано: ${chooser.selectedFile.name}"
                                }.onFailure { syncStatus = "Ошибка импорта: ${it.message}" }
                            }
                        }) { Text("Импорт JSON v1", fontSize = 11.sp) }
                    }
                    if (syncStatus.isNotBlank()) Text(syncStatus, fontSize = 11.sp, color = palette.primarySoftText)
                }

                // Модульный экспорт / импорт чистого YAML по 3 символическим частям
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(palette.surface, RoundedCornerShape(12.dp))
                        .border(1.dp, palette.border, RoundedCornerShape(12.dp))
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("Экспорт и импорт YAML отдельно (3 символические части)", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = palette.textPrimary)
                    Text(
                        text = "Удобно редактировать конфиг вручную и переносить только нужные части между устройствами (например, оставить локальную «1. Базу» ПК, но импортировать «2. Прокси» и «3. Группы и правила»).",
                        fontSize = 11.sp,
                        color = palette.textSecondary
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = yamlSelPart1, onCheckedChange = { yamlSelPart1 = it })
                            Text("1. Базовые настройки", fontSize = 11.5.sp, color = palette.textPrimary)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = yamlSelPart2, onCheckedChange = { yamlSelPart2 = it })
                            Text("2. Прокси", fontSize = 11.5.sp, color = palette.textPrimary)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = yamlSelPart3, onCheckedChange = { yamlSelPart3 = it })
                            Text("3. Группы и правила", fontSize = 11.5.sp, color = palette.textPrimary)
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = yamlAutoApplyPatches, onCheckedChange = { yamlAutoApplyPatches = it })
                        Text("После импорта YAML автоматически применять точечные патчи активного профиля", fontSize = 11.sp, color = palette.textSecondary)
                    }
                    val anyPartChecked = yamlSelPart1 || yamlSelPart2 || yamlSelPart3
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Button(
                            enabled = anyPartChecked,
                            onClick = {
                                val defName = when {
                                    yamlSelPart1 && yamlSelPart2 && yamlSelPart3 -> "mwExtendedRoutes-config.yaml"
                                    yamlSelPart1 && !yamlSelPart2 && !yamlSelPart3 -> "1_base.yaml"
                                    !yamlSelPart1 && yamlSelPart2 && !yamlSelPart3 -> "2_proxies.yaml"
                                    !yamlSelPart1 && !yamlSelPart2 && yamlSelPart3 -> "3_rules.yaml"
                                    else -> "mwExtendedRoutes-parts.yaml"
                                }
                                val chooser = JFileChooser(DesktopDirs.dataDir).apply {
                                    selectedFile = File(DesktopDirs.dataDir, defName)
                                    fileFilter = FileNameExtensionFilter("YAML (*.yaml, *.yml)", "yaml", "yml")
                                }
                                if (chooser.showSaveDialog(null) == JFileChooser.APPROVE_OPTION) {
                                    val text = DesktopYamlHelper.exportModularYaml(
                                        controller.configYaml, yamlSelPart1, yamlSelPart2, yamlSelPart3
                                    )
                                    chooser.selectedFile.writeText(text, Charsets.UTF_8)
                                    yamlIoStatus = "YAML экспортирован: ${chooser.selectedFile.name}"
                                }
                            }
                        ) { Text("Экспорт YAML (выбр. части)", fontSize = 11.sp) }

                        OutlinedButton(
                            enabled = anyPartChecked,
                            onClick = {
                                val chooser = JFileChooser(DesktopDirs.dataDir).apply {
                                    fileSelectionMode = JFileChooser.DIRECTORIES_ONLY
                                    dialogTitle = "Выберите папку для 3 файлов YAML"
                                }
                                if (chooser.showSaveDialog(null) == JFileChooser.APPROVE_OPTION) {
                                    val dir = chooser.selectedFile
                                    dir.mkdirs()
                                    val written = mutableListOf<String>()
                                    if (yamlSelPart1) {
                                        File(dir, "1_base.yaml").writeText(
                                            DesktopYamlHelper.exportModularYaml(controller.configYaml, true, false, false),
                                            Charsets.UTF_8
                                        )
                                        written.add("1_base.yaml")
                                    }
                                    if (yamlSelPart2) {
                                        File(dir, "2_proxies.yaml").writeText(
                                            DesktopYamlHelper.exportModularYaml(controller.configYaml, false, true, false),
                                            Charsets.UTF_8
                                        )
                                        written.add("2_proxies.yaml")
                                    }
                                    if (yamlSelPart3) {
                                        File(dir, "3_rules.yaml").writeText(
                                            DesktopYamlHelper.exportModularYaml(controller.configYaml, false, false, true),
                                            Charsets.UTF_8
                                        )
                                        written.add("3_rules.yaml")
                                    }
                                    yamlIoStatus = "Сохранено в ${dir.name}: ${written.joinToString(", ")}"
                                }
                            }
                        ) { Text("Экспорт в папку (3 файла)", fontSize = 11.sp) }

                        OutlinedButton(
                            enabled = anyPartChecked,
                            onClick = {
                                val chooser = JFileChooser(DesktopDirs.dataDir).apply {
                                    fileFilter = FileNameExtensionFilter("YAML (*.yaml, *.yml)", "yaml", "yml")
                                }
                                if (chooser.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) {
                                    runCatching {
                                        val raw = chooser.selectedFile.readText(Charsets.UTF_8)
                                        val (merged, appliedParts) = DesktopYamlHelper.mergeSelectiveYamlImport(
                                            controller.configYaml, raw, yamlSelPart1, yamlSelPart2, yamlSelPart3
                                        )
                                        if (appliedParts.isEmpty()) {
                                            yamlIoStatus = "В файле не найдены выбранные части YAML"
                                        } else {
                                            controller.saveConfigYaml(merged, "Импорт YAML (${appliedParts.joinToString(", ")})")
                                            val patched = if (yamlAutoApplyPatches && yamlSelPart2) {
                                                controller.applyActiveProxyPatches("Авто-патч после импорта YAML")
                                            } else emptyList()
                                            if (controller.running) scope.launch(Dispatchers.IO) { controller.reloadIfRunning() }
                                            val pInfo = if (patched.isNotEmpty()) " · патчи: ${patched.joinToString(", ")}" else ""
                                            yamlIoStatus = "Импортировано: ${appliedParts.joinToString(", ")}$pInfo"
                                        }
                                    }.onFailure { yamlIoStatus = "Ошибка импорта YAML: ${it.message}" }
                                }
                            }
                        ) { Text("Импорт YAML (выбр. части)", fontSize = 11.sp) }

                        OutlinedButton(
                            enabled = anyPartChecked,
                            onClick = {
                                val chooser = JFileChooser(DesktopDirs.dataDir).apply {
                                    fileSelectionMode = JFileChooser.DIRECTORIES_ONLY
                                    dialogTitle = "Выберите папку с 1_base.yaml / 2_proxies.yaml / 3_rules.yaml"
                                }
                                if (chooser.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) {
                                    runCatching {
                                        val dir = chooser.selectedFile
                                        var cur = controller.configYaml
                                        val applied = mutableListOf<String>()
                                        val f1 = File(dir, "1_base.yaml")
                                        val f2 = File(dir, "2_proxies.yaml")
                                        val f3 = File(dir, "3_rules.yaml")
                                        if (yamlSelPart1 && f1.exists()) {
                                            val (m, a) = DesktopYamlHelper.mergeSelectiveYamlImport(cur, f1.readText(Charsets.UTF_8), true, false, false)
                                            cur = m; applied.addAll(a)
                                        }
                                        if (yamlSelPart2 && f2.exists()) {
                                            val (m, a) = DesktopYamlHelper.mergeSelectiveYamlImport(cur, f2.readText(Charsets.UTF_8), false, true, false)
                                            cur = m; applied.addAll(a)
                                        }
                                        if (yamlSelPart3 && f3.exists()) {
                                            val (m, a) = DesktopYamlHelper.mergeSelectiveYamlImport(cur, f3.readText(Charsets.UTF_8), false, false, true)
                                            cur = m; applied.addAll(a)
                                        }
                                        if (applied.isEmpty()) {
                                            yamlIoStatus = "В папке не найдены файлы 1_base.yaml / 2_proxies.yaml / 3_rules.yaml для выбранных частей"
                                        } else {
                                            controller.saveConfigYaml(cur, "Импорт папки YAML (${applied.joinToString(", ")})")
                                            val patched = if (yamlAutoApplyPatches && yamlSelPart2) {
                                                controller.applyActiveProxyPatches("Авто-патч после импорта папки")
                                            } else emptyList()
                                            if (controller.running) scope.launch(Dispatchers.IO) { controller.reloadIfRunning() }
                                            val pInfo = if (patched.isNotEmpty()) " · патчи: ${patched.joinToString(", ")}" else ""
                                            yamlIoStatus = "Импортировано из ${dir.name}: ${applied.joinToString(", ")}$pInfo"
                                        }
                                    }.onFailure { yamlIoStatus = "Ошибка импорта папки: ${it.message}" }
                                }
                            }
                        ) { Text("Импорт из папки (3 файла)", fontSize = 11.sp) }
                    }
                    if (yamlIoStatus.isNotBlank()) Text(yamlIoStatus, fontSize = 11.sp, color = palette.primarySoftText)
                }

                // Точечный патч прокси (несколько версий одного прокси под конкретные профили)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(palette.surface, RoundedCornerShape(12.dp))
                        .border(1.dp, palette.border, RoundedCornerShape(12.dp))
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("Точечный патч прокси (резерв версий по профилям)", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = palette.textPrimary)
                    Text(
                        text = "Если конфиг и правила общие на всех устройствах, но конкретный прокси должен иметь разные ключи/IP на разных профилях — сохраните здесь отдельные версии этого прокси под каждый профиль. При переключении профиля или импорте YAML нужная версия подставится автоматически.",
                        fontSize = 11.sp,
                        color = palette.textSecondary
                    )

                    Text("1. Выберите прокси для патча:", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        allPatchProxyNames.forEach { pName ->
                            val selected = patchProxyName.equals(pName, ignoreCase = true)
                            val varCount = controller.proxyPatches.count { it.proxyName.equals(pName, ignoreCase = true) }
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(if (selected) palette.primary else palette.editorBg)
                                    .border(1.dp, if (selected) palette.primary else palette.border, RoundedCornerShape(6.dp))
                                    .clickable { patchProxyName = pName }
                                    .padding(horizontal = 9.dp, vertical = 5.dp)
                            ) {
                                Text(
                                    text = if (varCount > 0) "$pName ($varCount)" else pName,
                                    fontSize = 11.sp,
                                    color = if (selected) palette.primaryContent else palette.textPrimary
                                )
                            }
                        }
                    }
                    OutlinedTextField(
                        value = patchProxyName,
                        onValueChange = { patchProxyName = it },
                        label = { Text("Логическое имя прокси (как в proxies: и rules:)", fontSize = 10.sp) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Text("2. Выберите профиль, для которого задаётся версия:", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        controller.profiles.forEach { prof ->
                            val selected = patchProfileKey.equals(prof.id, ignoreCase = true)
                            val hasVariant = controller.proxyPatches.any {
                                it.proxyName.equals(patchProxyName, ignoreCase = true) &&
                                    it.profileKey.equals(prof.id, ignoreCase = true)
                            }
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(if (selected) palette.primary else if (hasVariant) palette.primarySoftBg else palette.editorBg)
                                    .border(1.dp, if (selected || hasVariant) palette.primary else palette.border, RoundedCornerShape(6.dp))
                                    .clickable { patchProfileKey = prof.id }
                                    .padding(horizontal = 9.dp, vertical = 5.dp)
                            ) {
                                Text(
                                    text = (if (hasVariant) "★ " else "") + prof.name,
                                    fontSize = 11.sp,
                                    color = if (selected) palette.primaryContent else palette.textPrimary
                                )
                            }
                        }
                        // Также можно привязать точечный патч напрямую к имени этого устройства
                        val devSelected = patchProfileKey.equals(s.deviceName, ignoreCase = true)
                        val devHas = controller.proxyPatches.any {
                            it.proxyName.equals(patchProxyName, ignoreCase = true) &&
                                it.profileKey.equals(s.deviceName, ignoreCase = true)
                        }
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(if (devSelected) palette.primary else if (devHas) palette.primarySoftBg else palette.editorBg)
                                .border(1.dp, if (devSelected || devHas) palette.primary else palette.border, RoundedCornerShape(6.dp))
                                .clickable { patchProfileKey = s.deviceName }
                                .padding(horizontal = 9.dp, vertical = 5.dp)
                        ) {
                            Text(
                                text = (if (devHas) "★ " else "") + "Устройство: ${s.deviceName}",
                                fontSize = 11.sp,
                                color = if (devSelected) palette.primaryContent else palette.textPrimary
                            )
                        }
                    }

                    // Быстрая вставка ссылки (vless/hy2/wg/trojan/ss/socks5) с сохранением имени прокси
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = patchLinkInput,
                            onValueChange = { patchLinkInput = it },
                            label = { Text("Вставить ссылку (vless://, hy2://, wg://, trojan://, ss://...)", fontSize = 10.sp) },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedButton(
                            enabled = patchLinkInput.isNotBlank() && patchProxyName.isNotBlank(),
                            onClick = {
                                val block = DesktopYamlHelper.buildProxyBlockFromUri(patchLinkInput, patchProxyName)
                                if (block != null) {
                                    patchYamlInput = block
                                    patchLinkInput = ""
                                    patchStatusMsg = "YAML-блок собран из ссылки с именем «$patchProxyName» — нажмите «Сохранить версию»"
                                } else {
                                    patchStatusMsg = "Не удалось разобрать ссылку подключения"
                                }
                            }
                        ) { Text("Из ссылки", fontSize = 11.sp) }
                    }

                    OutlinedTextField(
                        value = patchYamlInput,
                        onValueChange = { patchYamlInput = it },
                        label = { Text("YAML-блок версии прокси (имя «$patchProxyName» фиксируется автоматически)", fontSize = 10.sp) },
                        textStyle = TextStyle(fontFamily = DesktopMonoFont, fontSize = 11.sp, color = palette.textPrimary),
                        minLines = 5,
                        maxLines = 12,
                        modifier = Modifier.fillMaxWidth()
                    )

                    val selectedProfileLabel = controller.profiles.firstOrNull { it.id == patchProfileKey }?.name
                        ?: if (patchProfileKey.equals(s.deviceName, ignoreCase = true)) s.deviceName else patchProfileKey
                    val hasSavedVariant = controller.proxyPatches.any {
                        it.proxyName.equals(patchProxyName, ignoreCase = true) &&
                            it.profileKey.equals(patchProfileKey, ignoreCase = true)
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Button(
                            enabled = patchProxyName.isNotBlank() && patchProfileKey.isNotBlank() && patchYamlInput.isNotBlank(),
                            onClick = {
                                val nextPatches = DesktopStoreManager.upsertProxyPatch(
                                    controller.proxyPatches, patchProxyName, patchProfileKey, selectedProfileLabel, patchYamlInput
                                )
                                controller.proxyPatches = nextPatches
                                if (patchProfileKey.equals(s.activeProfileId, true) || patchProfileKey.equals(s.deviceName, true)) {
                                    controller.applyActiveProxyPatches("Точечный патч $patchProxyName")
                                    if (controller.running) scope.launch(Dispatchers.IO) { controller.reloadIfRunning() }
                                }
                                patchStatusMsg = "Сохранена версия «$patchProxyName» для «$selectedProfileLabel»"
                            }
                        ) { Text("Сохранить версию", fontSize = 11.sp) }

                        OutlinedButton(
                            enabled = patchProxyName.isNotBlank(),
                            onClick = {
                                val current = parsedProxiesForPatch.firstOrNull { it.name.equals(patchProxyName, ignoreCase = true) }
                                if (current != null) {
                                    patchYamlInput = current.rawBlock
                                    patchStatusMsg = "Загружен текущий блок «$patchProxyName» из активного YAML"
                                } else {
                                    patchStatusMsg = "Прокси «$patchProxyName» не найден в текущем YAML"
                                }
                            }
                        ) { Text("Взять из YAML", fontSize = 11.sp) }

                        if (hasSavedVariant) {
                            TextButton(onClick = {
                                controller.proxyPatches = DesktopStoreManager.deleteProxyPatch(
                                    controller.proxyPatches, patchProxyName, patchProfileKey
                                )
                                patchStatusMsg = "Удалена версия «$patchProxyName» для «$selectedProfileLabel»"
                            }) { Text("✕ Удалить версию", fontSize = 11.sp, color = palette.danger) }
                        }

                        OutlinedButton(
                            enabled = controller.proxyPatches.isNotEmpty(),
                            onClick = {
                                val applied = controller.applyActiveProxyPatches("Ручной точечный патч")
                                if (applied.isNotEmpty()) {
                                    if (controller.running) scope.launch(Dispatchers.IO) { controller.reloadIfRunning() }
                                    patchStatusMsg = "Применены патчи: ${applied.joinToString(", ")}"
                                } else {
                                    patchStatusMsg = "Нет подходящих патчей для активного профиля"
                                }
                            }
                        ) { Text("Применить сейчас", fontSize = 11.sp) }

                        OutlinedButton(
                            enabled = controller.proxyPatches.isNotEmpty(),
                            onClick = {
                                val chooser = JFileChooser(DesktopDirs.dataDir).apply {
                                    selectedFile = File(DesktopDirs.dataDir, "mwExtendedRoutes-proxy-patches.json")
                                    fileFilter = FileNameExtensionFilter("JSON", "json")
                                }
                                if (chooser.showSaveDialog(null) == JFileChooser.APPROVE_OPTION) {
                                    chooser.selectedFile.writeText(
                                        DesktopStoreManager.exportProxyPatchesJson(controller.proxyPatches),
                                        Charsets.UTF_8
                                    )
                                    patchStatusMsg = "Патчи экспортированы: ${chooser.selectedFile.name}"
                                }
                            }
                        ) { Text("Экспорт патчей", fontSize = 11.sp) }

                        OutlinedButton(onClick = {
                            val chooser = JFileChooser(DesktopDirs.dataDir).apply {
                                fileFilter = FileNameExtensionFilter("JSON", "json")
                            }
                            if (chooser.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) {
                                DesktopStoreManager.importProxyPatchesJson(chooser.selectedFile.readText(Charsets.UTF_8)).fold(
                                    onSuccess = { merged ->
                                        controller.proxyPatches = merged
                                        val applied = controller.applyActiveProxyPatches("Импорт патчей")
                                        if (applied.isNotEmpty() && controller.running) {
                                            scope.launch(Dispatchers.IO) { controller.reloadIfRunning() }
                                        }
                                        patchStatusMsg = "Импортировано патчей (всего: ${merged.size})"
                                    },
                                    onFailure = { err -> patchStatusMsg = "Ошибка импорта патчей: ${err.message}" }
                                )
                            }
                        }) { Text("Импорт патчей", fontSize = 11.sp) }
                    }

                    if (controller.proxyPatches.isNotEmpty()) {
                        HorizontalDivider(color = palette.divider)
                        Text("Зарезервированные версии (${controller.proxyPatches.size}):", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = palette.textSecondary)
                        controller.proxyPatches.groupBy { it.proxyName }.forEach { (pName, list) ->
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text("$pName:", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = palette.primary, modifier = Modifier.align(Alignment.CenterVertically))
                                list.forEach { item ->
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(5.dp))
                                            .background(palette.editorBg)
                                            .border(1.dp, palette.border, RoundedCornerShape(5.dp))
                                            .clickable {
                                                patchProxyName = item.proxyName
                                                patchProfileKey = item.profileKey
                                            }
                                            .padding(horizontal = 7.dp, vertical = 3.dp)
                                    ) {
                                        Text(item.profileLabel, fontSize = 10.5.sp, color = palette.textPrimary)
                                    }
                                }
                            }
                        }
                    }

                    if (patchStatusMsg.isNotBlank()) Text(patchStatusMsg, fontSize = 11.sp, color = palette.primarySoftText)
                }
            }
            1 -> {
                // Подписки Clash YAML / Base64 URI
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(palette.surface, RoundedCornerShape(12.dp))
                        .border(1.dp, palette.border, RoundedCornerShape(12.dp))
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("Подписки прокси (Clash YAML / Base64 vless, hy2, trojan, ss)", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = palette.textPrimary)
                    val addSubAction = {
                        val sub = DesktopSubscriptionEntry(
                            id = "sub-" + System.currentTimeMillis(),
                            name = newSubName.trim().ifBlank { "Подписка #${controller.subscriptions.size + 1}" },
                            url = newSubUrl.trim()
                        )
                        newSubName = ""; newSubUrl = ""
                        scope.launch(Dispatchers.IO) {
                            subStatusMsg = "Загрузка подписки ${sub.name}..."
                            DesktopStoreManager.fetchAndMergeSubscription(sub, controller.configYaml).fold(
                                onSuccess = { (mergedYaml, count) ->
                                    val updatedSub = sub.copy(lastUpdated = System.currentTimeMillis(), proxyCount = count)
                                    val nextList = controller.subscriptions + updatedSub
                                    controller.subscriptions = nextList
                                    DesktopStoreManager.saveSubscriptions(nextList)
                                    controller.saveConfigYaml(mergedYaml, "Подписка ${sub.name} (+$count)")
                                    subStatusMsg = "Добавлено прокси из «${sub.name}»: $count"
                                    if (controller.running) controller.reloadIfRunning()
                                },
                                onFailure = { err ->
                                    subStatusMsg = "Ошибка загрузки подписки: ${err.message}"
                                }
                            )
                        }
                    }
                    if (isCompact) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedTextField(
                                value = newSubName,
                                onValueChange = { newSubName = it },
                                label = { Text("Название подписки", fontSize = 10.sp) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = newSubUrl,
                                onValueChange = { newSubUrl = it },
                                label = { Text("URL подписки (https://...)", fontSize = 10.sp) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Button(
                                enabled = newSubUrl.isNotBlank(),
                                onClick = { addSubAction() },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text("+ Добавить и обновить", fontSize = 11.sp) }
                        }
                    } else {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(
                                value = newSubName,
                                onValueChange = { newSubName = it },
                                label = { Text("Название подписки", fontSize = 10.sp) },
                                singleLine = true,
                                modifier = Modifier.width(180.dp)
                            )
                            OutlinedTextField(
                                value = newSubUrl,
                                onValueChange = { newSubUrl = it },
                                label = { Text("URL подписки (https://...)", fontSize = 10.sp) },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            Button(
                                enabled = newSubUrl.isNotBlank(),
                                onClick = { addSubAction() }
                            ) { Text("+ Добавить и обновить", fontSize = 11.sp) }
                        }
                    }
                    if (subStatusMsg.isNotBlank()) {
                        Text(subStatusMsg, fontSize = 11.sp, color = palette.primary)
                    }
                    controller.subscriptions.forEach { sub ->
                        val refreshSub = {
                            scope.launch(Dispatchers.IO) {
                                subStatusMsg = "Обновление ${sub.name}..."
                                DesktopStoreManager.fetchAndMergeSubscription(sub, controller.configYaml).fold(
                                    onSuccess = { (mergedYaml, count) ->
                                        val nextList = controller.subscriptions.map {
                                            if (it.id == sub.id) it.copy(lastUpdated = System.currentTimeMillis(), proxyCount = count) else it
                                        }
                                        controller.subscriptions = nextList
                                        DesktopStoreManager.saveSubscriptions(nextList)
                                        controller.saveConfigYaml(mergedYaml, "Обновлена подписка ${sub.name}")
                                        subStatusMsg = "Подписка «${sub.name}» обновлена (новых узлов: $count)"
                                        if (controller.running) controller.reloadIfRunning()
                                    },
                                    onFailure = { err ->
                                        subStatusMsg = "Ошибка: ${err.message}"
                                    }
                                )
                            }
                        }
                        if (isCompact) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(palette.editorBg, RoundedCornerShape(8.dp))
                                    .border(1.dp, palette.border, RoundedCornerShape(8.dp))
                                    .padding(horizontal = 10.dp, vertical = 7.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Column {
                                    Text("${sub.name} (узлов: ${sub.proxyCount})", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
                                    Text(sub.url, fontSize = 10.sp, fontFamily = DesktopMonoFont, color = palette.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    OutlinedButton(onClick = { refreshSub() }) { Text("Обновить", fontSize = 11.sp) }
                                    TextButton(onClick = {
                                        val nextList = controller.subscriptions.filterNot { it.id == sub.id }
                                        controller.subscriptions = nextList
                                        DesktopStoreManager.saveSubscriptions(nextList)
                                    }) { Text("✕ Удалить", fontSize = 11.sp, color = palette.danger) }
                                }
                            }
                        } else {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(palette.editorBg, RoundedCornerShape(8.dp))
                                    .border(1.dp, palette.border, RoundedCornerShape(8.dp))
                                    .padding(horizontal = 10.dp, vertical = 7.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("${sub.name} (узлов: ${sub.proxyCount})", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
                                    Text(sub.url, fontSize = 10.sp, fontFamily = DesktopMonoFont, color = palette.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    OutlinedButton(onClick = { refreshSub() }) { Text("Обновить", fontSize = 11.sp) }
                                    TextButton(onClick = {
                                        val nextList = controller.subscriptions.filterNot { it.id == sub.id }
                                        controller.subscriptions = nextList
                                        DesktopStoreManager.saveSubscriptions(nextList)
                                    }) { Text("✕", fontSize = 11.sp, color = palette.danger) }
                                }
                            }
                        }
                    }
                }

                // Geo-базы (geoip.metadb, geosite.dat, country.mmdb)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(palette.surface, RoundedCornerShape(12.dp))
                        .border(1.dp, palette.border, RoundedCornerShape(12.dp))
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val updateGeoAction = {
                        scope.launch(Dispatchers.IO) {
                            geoBusy = true
                            DesktopStoreManager.updateGeoDatabases { msg -> geoStatus = msg }.fold(
                                onSuccess = { geoStatus = DesktopStoreManager.geoStatusSummary() },
                                onFailure = { err -> geoStatus = "Ошибка: ${err.message}" }
                            )
                            geoBusy = false
                        }
                    }
                    if (isCompact) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("GeoIP / GeoSite базы данных (MetaCubeX)", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = palette.textPrimary)
                            Text(geoStatus, fontSize = 11.sp, fontFamily = DesktopMonoFont, color = palette.textSecondary)
                            Button(
                                enabled = !geoBusy,
                                onClick = { updateGeoAction() },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(if (geoBusy) "Скачивание..." else "Скачать / обновить Geo-базы", fontSize = 11.sp)
                            }
                        }
                    } else {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("GeoIP / GeoSite базы данных (MetaCubeX)", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = palette.textPrimary)
                                Text(geoStatus, fontSize = 11.sp, fontFamily = DesktopMonoFont, color = palette.textSecondary)
                            }
                            Button(
                                enabled = !geoBusy,
                                onClick = { updateGeoAction() }
                            ) {
                                Text(if (geoBusy) "Скачивание..." else "Скачать / обновить Geo-базы", fontSize = 11.sp)
                            }
                        }
                    }
                }
            }
            2 -> {
                // Системные параметры ПК
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(palette.surface, RoundedCornerShape(12.dp))
                        .border(1.dp, palette.border, RoundedCornerShape(12.dp))
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("Системные параметры Desktop", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = palette.textPrimary)
                    val saveSysParams = {
                        val port = mixedPortInput.toIntOrNull()?.coerceIn(1024, 65535) ?: 7897
                        controller.updateSettings(s.copy(mixedPort = port, deviceName = deviceNameInput.trim().ifBlank { "Desktop" }))
                        if (controller.running) scope.launch(Dispatchers.IO) { controller.reloadIfRunning() }
                    }
                    if (isCompact) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = mixedPortInput,
                                onValueChange = { mixedPortInput = it.filter(Char::isDigit).take(5) },
                                label = { Text("Локальный mixed-port (HTTP + SOCKS)", fontSize = 10.sp) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = deviceNameInput,
                                onValueChange = { deviceNameInput = it },
                                label = { Text("Имя устройства (для привязки профиля)", fontSize = 10.sp) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Button(onClick = saveSysParams, modifier = Modifier.fillMaxWidth()) { Text("Сохранить", fontSize = 11.sp) }
                        }
                    } else {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(
                                value = mixedPortInput,
                                onValueChange = { mixedPortInput = it.filter(Char::isDigit).take(5) },
                                label = { Text("Локальный mixed-port (HTTP + SOCKS)", fontSize = 10.sp) },
                                singleLine = true,
                                modifier = Modifier.width(200.dp)
                            )
                            OutlinedTextField(
                                value = deviceNameInput,
                                onValueChange = { deviceNameInput = it },
                                label = { Text("Имя устройства (для привязки профиля)", fontSize = 10.sp) },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            Button(onClick = saveSysParams) { Text("Сохранить", fontSize = 11.sp) }
                        }
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(
                                enabled = !osAutoStartBusy,
                                checked = s.autoStartWithOs,
                                onCheckedChange = { checked ->
                                    osAutoStartBusy = true
                                    scope.launch(Dispatchers.IO) {
                                        DesktopAutoStartManager.setEnabled(checked, s.startMinimizedToTray).fold(
                                            onSuccess = { msg ->
                                                controller.updateSettings(s.copy(autoStartWithOs = checked))
                                                osAutoStartStatus = msg
                                            },
                                            onFailure = { err ->
                                                osAutoStartStatus = "Ошибка автозапуска: ${err.message}"
                                            }
                                        )
                                        osAutoStartBusy = false
                                    }
                                }
                            )
                            Text(
                                if (DesktopPlatform.isWindows) "Автозапуск с системой (Windows: Планировщик с правами админа — без UAC)" else "Автозапуск с системой (Linux)",
                                fontSize = 11.5.sp,
                                color = palette.textPrimary
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(
                                enabled = !osAutoStartBusy,
                                checked = s.startMinimizedToTray,
                                onCheckedChange = { checked ->
                                    val next = s.copy(startMinimizedToTray = checked)
                                    controller.updateSettings(next)
                                    if (next.autoStartWithOs) {
                                        osAutoStartBusy = true
                                        scope.launch(Dispatchers.IO) {
                                            DesktopAutoStartManager.setEnabled(true, checked).fold(
                                                onSuccess = { msg -> osAutoStartStatus = msg },
                                                onFailure = { err -> osAutoStartStatus = "Ошибка: ${err.message}" }
                                            )
                                            osAutoStartBusy = false
                                        }
                                    }
                                }
                            )
                            Text("При автозапуске стартовать свёрнутым в трей", fontSize = 11.5.sp, color = palette.textPrimary)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(
                                checked = s.autoStartRouter,
                                onCheckedChange = { controller.updateSettings(s.copy(autoStartRouter = it)) }
                            )
                            Text("Автозапуск маршрутизатора при открытии", fontSize = 11.5.sp, color = palette.textPrimary)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(
                                checked = s.minimizeToTray,
                                onCheckedChange = { controller.updateSettings(s.copy(minimizeToTray = it)) }
                            )
                            Text("Сворачивать в системный трей при закрытии", fontSize = 11.5.sp, color = palette.textPrimary)
                        }
                    }
                    if (osAutoStartStatus.isNotBlank()) {
                        Text(osAutoStartStatus, fontSize = 11.sp, fontFamily = DesktopMonoFont, color = palette.primary)
                    }
                }

                // Оформление и ползунки влияния акцентного цвета (0–100%)
                var showHsvPickerDialog by remember { mutableStateOf(false) }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(palette.surface, RoundedCornerShape(12.dp))
                        .border(1.dp, palette.border, RoundedCornerShape(12.dp))
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Оформление и акцентные цвета", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = palette.textPrimary)
                        OutlinedButton(onClick = {
                            controller.updateSettings(s.copy(accentButtonsStrength = 85, accentSurfacesStrength = 55))
                        }) {
                            Text("Сбросить (85% / 55%)", fontSize = 10.5.sp)
                        }
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        DesktopThemeMode.entries.forEach { tm ->
                            val act = s.themeMode == tm
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(if (act) palette.primary else palette.editorBg)
                                    .border(1.dp, if (act) palette.primary else palette.border, RoundedCornerShape(6.dp))
                                    .clickable { controller.updateSettings(s.copy(themeMode = tm)) }
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                            ) { Text(tm.label, fontSize = 11.sp, color = if (act) palette.primaryContent else palette.textPrimary) }
                        }
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        DESKTOP_ACCENT_PRESETS.forEach { pr ->
                            val c = parseHexColor(pr.hex)
                            val selected = s.accentColorHex.equals(pr.hex, ignoreCase = true)
                            Box(
                                modifier = Modifier
                                    .align(Alignment.CenterVertically)
                                    .size(26.dp)
                                    .clip(CircleShape)
                                    .background(c)
                                    .border(if (selected) 2.5.dp else 1.dp, if (selected) palette.textPrimary else palette.border, CircleShape)
                                    .clickable {
                                        hexInput = pr.hex
                                        controller.updateSettings(s.copy(accentColorHex = pr.hex))
                                    }
                            )
                        }
                        OutlinedTextField(
                            value = hexInput,
                            onValueChange = {
                                hexInput = it
                                if (it.trim().matches(Regex("^#?[0-9A-Fa-f]{6}$"))) {
                                    val norm = "#" + it.trim().removePrefix("#").uppercase(Locale.US)
                                    controller.updateSettings(s.copy(accentColorHex = norm))
                                }
                            },
                            label = { Text("HEX", fontSize = 10.sp) },
                            singleLine = true,
                            modifier = Modifier.width(110.dp).align(Alignment.CenterVertically)
                        )
                        OutlinedButton(
                            onClick = { showHsvPickerDialog = true },
                            modifier = Modifier.align(Alignment.CenterVertically)
                        ) {
                            Text("🎨 Палитра HSV", fontSize = 11.sp)
                        }
                    }

                    Text("Влияние на кнопки и акценты: ${s.accentButtonsStrength}%", fontSize = 11.sp, color = palette.textSecondary)
                    Slider(
                        value = s.accentButtonsStrength.toFloat(),
                        onValueChange = { controller.updateSettings(s.copy(accentButtonsStrength = it.toInt())) },
                        valueRange = 0f..100f
                    )

                    Text("Влияние на фоны и рамки: ${s.accentSurfacesStrength}%", fontSize = 11.sp, color = palette.textSecondary)
                    Slider(
                        value = s.accentSurfacesStrength.toFloat(),
                        onValueChange = { controller.updateSettings(s.copy(accentSurfacesStrength = it.toInt())) },
                        valueRange = 0f..100f
                    )
                }

                // Обновление приложения (GitHub Releases) — в Настройках, как на Android
                DesktopDashboardUpdateCard(controller, palette)

                if (showHsvPickerDialog) {
                    val initHsv = remember(s.accentColorHex) { hexToHsv(s.accentColorHex) }
                    var hue by remember { mutableFloatStateOf(initHsv.first) }
                    var sat by remember { mutableFloatStateOf(initHsv.second) }
                    var bri by remember { mutableFloatStateOf(initHsv.third) }
                    val currentHex = remember(hue, sat, bri) { hsvToHex(hue, sat, bri) }
                    val previewColor = remember(currentHex) { parseHexColor(currentHex) }

                    AlertDialog(
                        onDismissRequest = { showHsvPickerDialog = false },
                        title = { Text("Интерактивная палитра HSV", fontSize = 14.sp, fontWeight = FontWeight.Bold) },
                        text = {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(44.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(previewColor)
                                            .border(1.dp, palette.border, RoundedCornerShape(8.dp))
                                    )
                                    Column {
                                        Text("Выбранный цвет: $currentHex", fontSize = 12.sp, fontFamily = DesktopMonoFont, fontWeight = FontWeight.Bold, color = palette.textPrimary)
                                        Text("H: ${hue.toInt()}° · S: ${sat.toInt()}% · V: ${bri.toInt()}%", fontSize = 10.5.sp, fontFamily = DesktopMonoFont, color = palette.textMuted)
                                    }
                                }
                                Text("Оттенок (Hue): ${hue.toInt()}°", fontSize = 11.sp, color = palette.textSecondary)
                                Slider(value = hue, onValueChange = { hue = it }, valueRange = 0f..360f)
                                Text("Насыщенность (Saturation): ${sat.toInt()}%", fontSize = 11.sp, color = palette.textSecondary)
                                Slider(value = sat, onValueChange = { sat = it }, valueRange = 0f..100f)
                                Text("Яркость (Value): ${bri.toInt()}%", fontSize = 11.sp, color = palette.textSecondary)
                                Slider(value = bri, onValueChange = { bri = it }, valueRange = 0f..100f)
                            }
                        },
                        confirmButton = {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                TextButton(onClick = { showHsvPickerDialog = false }) { Text("Отмена") }
                                Button(onClick = {
                                    hexInput = currentHex
                                    controller.updateSettings(s.copy(accentColorHex = currentHex))
                                    showHsvPickerDialog = false
                                }) { Text("Применить $currentHex") }
                            }
                        }
                    )
                }
            }
        }
    }
}

@Composable
fun DesktopProxyChainDialog(
    title: String,
    candidates: List<String>,
    initialHops: List<String>,
    palette: DesktopPalette,
    onDismiss: () -> Unit,
    onConfirm: (List<String>) -> Unit
) {
    var selected by remember(initialHops) { mutableStateOf(initialHops) }
    val allItems = remember(candidates, initialHops) { (candidates + initialHops).distinct() }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.surface,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = palette.textPrimary)
                Text(
                    text = if (selected.isEmpty()) "Кликайте по прокси в нужном порядке" else "Цепочка: ${selected.joinToString(" → ")}",
                    fontSize = 11.sp,
                    fontFamily = DesktopMonoFont,
                    color = palette.primary
                )
            }
        },
        text = {
            LazyColumn(modifier = Modifier.heightIn(max = 320.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                items(allItems) { name ->
                    val idx = selected.indexOf(name)
                    val isSelected = idx >= 0
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(7.dp))
                            .background(if (isSelected) palette.primarySoftBg else palette.editorBg)
                            .border(1.dp, if (isSelected) palette.primary else palette.border, RoundedCornerShape(7.dp))
                            .clickable {
                                selected = if (isSelected) selected.filterNot { it == name } else selected + name
                            }
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(22.dp)
                                .clip(CircleShape)
                                .background(if (isSelected) palette.primary else palette.surface)
                                .border(1.dp, if (isSelected) palette.primary else palette.border, CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = if (isSelected) "${idx + 1}" else "",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = palette.primaryContent
                            )
                        }
                        Text(name, fontSize = 12.sp, fontWeight = FontWeight.Medium, color = palette.textPrimary)
                    }
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (selected.isNotEmpty()) {
                    TextButton(onClick = { selected = emptyList() }) { Text("Сбросить", color = palette.danger) }
                }
                TextButton(onClick = onDismiss) { Text("Отмена") }
                Button(onClick = { onConfirm(selected) }) { Text("ОК") }
            }
        }
    )
}

@Composable
private fun DesktopByeDpiPresetsDialog(
    settings: DesktopSettings,
    zapretStrategies: List<ZapretStrategyItem>,
    palette: DesktopPalette,
    onSelectByeDpi: (DesktopByeDpiPreset) -> Unit,
    onSelectZapret: (ZapretStrategyItem) -> Unit,
    onToggleByeDpiFavorite: (DesktopByeDpiPreset) -> Unit,
    onToggleZapretFavorite: (ZapretStrategyItem) -> Unit,
    onDeleteCustom: (DesktopByeDpiPreset) -> Unit,
    onSyncedPresets: (List<DesktopByeDpiPreset>) -> Unit,
    onDismiss: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var filterTab by remember { mutableIntStateOf(0) } // 0: Все, 1: ★ Избранные, 2: Zapret, 3: ByeDPI
    var syncBusy by remember { mutableStateOf(false) }
    var syncStatus by remember { mutableStateOf("") }
    val favSet = remember(settings.byeDpiFavoritePresetKeys) { settings.byeDpiFavoritePresetKeys.toSet() }
    val favZapretSet = remember(settings.zapretFavoriteStrategies) { settings.zapretFavoriteStrategies.map { it.lowercase() }.toSet() }
    val activeNorm = remember(settings.byeDpiArgs) { DesktopByeDpiManager.normalizeStrategyTemplate(settings.byeDpiArgs) }
    val allCombined = remember(settings.byeDpiCustomPresets, settings.byeDpiSyncedPresets) {
        val seen = linkedSetOf<String>()
        buildList {
            (settings.byeDpiCustomPresets + settings.byeDpiSyncedPresets + DesktopByeDpiManager.BUILTIN_PRESETS).forEach { p ->
                val n = DesktopByeDpiManager.normalizeStrategyTemplate(p.args)
                if (n.isNotBlank() && seen.add(n)) add(p)
            }
        }
    }
    val q = query.trim().lowercase(Locale.US)
    fun matchesBye(p: DesktopByeDpiPreset): Boolean =
        q.isEmpty() || p.title.lowercase(Locale.US).contains(q) || p.args.lowercase(Locale.US).contains(q) || p.description.lowercase(Locale.US).contains(q)
    fun matchesZap(s: ZapretStrategyItem): Boolean =
        q.isEmpty() || s.displayName.lowercase(Locale.US).contains(q) || s.fileName.lowercase(Locale.US).contains(q) || s.winwsArgs.any { it.lowercase(Locale.US).contains(q) }

    val favByeItems = allCombined.filter { favSet.contains(DesktopByeDpiManager.normalizeStrategyTemplate(it.args)) && matchesBye(it) }
    val favZapItems = zapretStrategies.filter { it.fileName.lowercase() in favZapretSet && matchesZap(it) }
    val recentByeItems = settings.byeDpiRecentPresets.filter { matchesBye(it) }
    val recentZapItems = settings.zapretRecentStrategies.mapNotNull { fn ->
        zapretStrategies.firstOrNull { it.fileName.equals(fn, ignoreCase = true) }
    }.filter { matchesZap(it) }
    val customItems = settings.byeDpiCustomPresets.filter { matchesBye(it) }
    val syncedItems = settings.byeDpiSyncedPresets.filter { matchesBye(it) }
    val builtinItems = DesktopByeDpiManager.BUILTIN_PRESETS.filter { matchesBye(it) }
    val filteredZapItems = zapretStrategies.filter { matchesZap(it) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.surface,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "Каталог стратегий ByeDPI + Zapret (${allCombined.size + zapretStrategies.size})",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.textPrimary
                    )
                    OutlinedButton(
                        enabled = !syncBusy,
                        onClick = {
                            syncBusy = true
                            syncStatus = "Загрузка стратегий ByeDPI с GitHub..."
                            scope.launch(Dispatchers.IO) {
                                val res = DesktopByeDpiManager.syncPresetsFromGithub()
                                res.onSuccess { list ->
                                    onSyncedPresets(list)
                                    syncStatus = "Загружено ${list.size} стратегий (romanvht/ByeByeDPI)"
                                }.onFailure { err ->
                                    syncStatus = "Ошибка: ${err.message ?: "нет сети"}"
                                }
                                syncBusy = false
                            }
                        }
                    ) { Text(if (syncBusy) "Загрузка…" else "↻ ByeDPI с GitHub", fontSize = 11.sp) }
                }
                if (syncStatus.isNotBlank()) {
                    Text(syncStatus, fontSize = 11.sp, color = palette.primary)
                }
            }
        },
        text = {
            Column(
                modifier = Modifier.widthIn(min = 360.dp, max = 600.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    listOf(
                        0 to "Все (${allCombined.size + zapretStrategies.size})",
                        1 to "★ Избранные (${favByeItems.size + favZapItems.size})",
                        2 to "Zapret (${zapretStrategies.size})",
                        3 to "ByeDPI (${allCombined.size})"
                    ).forEach { (idx, lbl) ->
                        val act = filterTab == idx
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(if (act) palette.primary else palette.editorBg)
                                .border(1.dp, if (act) palette.primary else palette.border, RoundedCornerShape(6.dp))
                                .clickable { filterTab = idx }
                                .padding(horizontal = 9.dp, vertical = 4.dp)
                        ) {
                            Text(lbl, fontSize = 10.5.sp, color = if (act) palette.primaryContent else palette.textPrimary)
                        }
                    }
                }
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text("Поиск по названию, файлу general*.bat или аргументам...", fontSize = 11.sp) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 410.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val showZapret = filterTab == 0 || filterTab == 1 || filterTab == 2
                    val showByeDpi = filterTab == 0 || filterTab == 1 || filterTab == 3
                    val onlyFavs = filterTab == 1

                    if (!onlyFavs && (recentZapItems.isNotEmpty() || recentByeItems.isNotEmpty())) {
                        Text("🕒 Недавно выбранные", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = palette.textSecondary)
                        if (showZapret) {
                            recentZapItems.forEach { st ->
                                DesktopZapretStrategyCatalogRow(
                                    strategy = st,
                                    isSelected = settings.isZapretActiveStrategy && settings.zapretStrategy.equals(st.fileName, ignoreCase = true),
                                    isFav = st.fileName.lowercase() in favZapretSet,
                                    palette = palette,
                                    onSelect = { onSelectZapret(st) },
                                    onToggleFavorite = { onToggleZapretFavorite(st) }
                                )
                            }
                        }
                        if (showByeDpi) {
                            recentByeItems.forEach {
                                DesktopByeDpiPresetRow(it, !settings.isZapretActiveStrategy, activeNorm, favSet, palette, false, onSelectByeDpi, onToggleByeDpiFavorite, onDeleteCustom)
                            }
                        }
                    }
                    if (favZapItems.isNotEmpty() || favByeItems.isNotEmpty()) {
                        Text("★ Избранные стратегии (${favZapItems.size + favByeItems.size})", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = palette.warning)
                        if (showZapret) {
                            favZapItems.forEach { st ->
                                DesktopZapretStrategyCatalogRow(
                                    strategy = st,
                                    isSelected = settings.isZapretActiveStrategy && settings.zapretStrategy.equals(st.fileName, ignoreCase = true),
                                    isFav = true,
                                    palette = palette,
                                    onSelect = { onSelectZapret(st) },
                                    onToggleFavorite = { onToggleZapretFavorite(st) }
                                )
                            }
                        }
                        if (showByeDpi) {
                            favByeItems.forEach {
                                DesktopByeDpiPresetRow(it, !settings.isZapretActiveStrategy, activeNorm, favSet, palette, false, onSelectByeDpi, onToggleByeDpiFavorite, onDeleteCustom)
                            }
                        }
                    }
                    if (!onlyFavs && showZapret && filteredZapItems.isNotEmpty()) {
                        Text("🛡 Стратегии Zapret (${filteredZapItems.size})", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = palette.warning)
                        filteredZapItems.forEach { st ->
                            DesktopZapretStrategyCatalogRow(
                                strategy = st,
                                isSelected = settings.isZapretActiveStrategy && settings.zapretStrategy.equals(st.fileName, ignoreCase = true),
                                isFav = st.fileName.lowercase() in favZapretSet,
                                palette = palette,
                                onSelect = { onSelectZapret(st) },
                                onToggleFavorite = { onToggleZapretFavorite(st) }
                            )
                        }
                    }
                    if (!onlyFavs && showByeDpi) {
                        if (customItems.isNotEmpty()) {
                            Text("💾 Мои пресеты ByeDPI (${customItems.size})", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = palette.primary)
                            customItems.forEach {
                                DesktopByeDpiPresetRow(it, !settings.isZapretActiveStrategy, activeNorm, favSet, palette, true, onSelectByeDpi, onToggleByeDpiFavorite, onDeleteCustom)
                            }
                        }
                        if (syncedItems.isNotEmpty()) {
                            Text("↻ Обновлённые с GitHub (${syncedItems.size})", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = palette.success)
                            syncedItems.forEach {
                                DesktopByeDpiPresetRow(it, !settings.isZapretActiveStrategy, activeNorm, favSet, palette, false, onSelectByeDpi, onToggleByeDpiFavorite, onDeleteCustom)
                            }
                        }
                        Text("📚 Встроенные пресеты ByeDPI (${builtinItems.size})", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = palette.textSecondary)
                        builtinItems.forEach {
                            DesktopByeDpiPresetRow(it, !settings.isZapretActiveStrategy, activeNorm, favSet, palette, false, onSelectByeDpi, onToggleByeDpiFavorite, onDeleteCustom)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Закрыть") }
        }
    )
}

@Composable
private fun DesktopZapretStrategyCatalogRow(
    strategy: ZapretStrategyItem,
    isSelected: Boolean,
    isFav: Boolean,
    palette: DesktopPalette,
    onSelect: () -> Unit,
    onToggleFavorite: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(7.dp))
            .background(if (isSelected) palette.primarySoftBg else palette.editorBg)
            .border(1.dp, if (isSelected) palette.primary else palette.border, RoundedCornerShape(7.dp))
            .clickable { onSelect() }
            .padding(horizontal = 9.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "[Zapret]",
                    fontSize = 10.sp,
                    fontFamily = DesktopMonoFont,
                    fontWeight = FontWeight.Bold,
                    color = palette.warning
                )
                Text(
                    text = (if (isSelected) "✓ " else "") + strategy.displayName,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (isSelected) palette.primary else palette.textPrimary
                )
            }
            Text(
                text = strategy.winwsArgs.joinToString(" "),
                fontSize = 10.sp,
                fontFamily = DesktopMonoFont,
                color = palette.textSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        Text(
            text = if (isFav) "★" else "☆",
            fontSize = 14.sp,
            color = if (isFav) palette.warning else palette.textMuted,
            modifier = Modifier
                .clip(RoundedCornerShape(4.dp))
                .clickable { onToggleFavorite() }
                .padding(horizontal = 4.dp, vertical = 2.dp)
        )
    }
}

@Composable
private fun DesktopByeDpiPresetRow(
    preset: DesktopByeDpiPreset,
    isByeDpiEngineActive: Boolean,
    activeNorm: String,
    favSet: Set<String>,
    palette: DesktopPalette,
    canDelete: Boolean,
    onSelect: (DesktopByeDpiPreset) -> Unit,
    onToggleFavorite: (DesktopByeDpiPreset) -> Unit,
    onDeleteCustom: (DesktopByeDpiPreset) -> Unit
) {
    val norm = DesktopByeDpiManager.normalizeStrategyTemplate(preset.args)
    val isSelected = isByeDpiEngineActive && norm == activeNorm
    val isFav = favSet.contains(norm)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(7.dp))
            .background(if (isSelected) palette.primarySoftBg else palette.editorBg)
            .border(1.dp, if (isSelected) palette.primary else palette.border, RoundedCornerShape(7.dp))
            .clickable { onSelect(preset) }
            .padding(horizontal = 9.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "[ByeDPI]",
                    fontSize = 10.sp,
                    fontFamily = DesktopMonoFont,
                    fontWeight = FontWeight.Bold,
                    color = palette.primary
                )
                Text(
                    text = (if (isSelected) "✓ " else "") + preset.title,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (isSelected) palette.primary else palette.textPrimary
                )
            }
            Text(
                text = preset.args,
                fontSize = 10.5.sp,
                fontFamily = DesktopMonoFont,
                color = palette.textSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        Text(
            text = if (isFav) "★" else "☆",
            fontSize = 14.sp,
            color = if (isFav) palette.warning else palette.textMuted,
            modifier = Modifier
                .clip(RoundedCornerShape(4.dp))
                .clickable { onToggleFavorite(preset) }
                .padding(horizontal = 4.dp, vertical = 2.dp)
        )
        if (canDelete) {
            Text(
                text = "✕",
                fontSize = 12.sp,
                color = palette.danger,
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .clickable { onDeleteCustom(preset) }
                    .padding(horizontal = 4.dp, vertical = 2.dp)
            )
        }
    }
}

@Composable
private fun DesktopTestSitesDialog(
    sites: List<String>,
    palette: DesktopPalette,
    onSave: (List<String>) -> Unit,
    onResetDefault: () -> Unit,
    onDismiss: () -> Unit
) {
    var items by remember(sites) { mutableStateOf(sites) }
    var newSite by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.surface,
        title = {
            Text("Сайты для проверки DPI (${items.size})", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
        },
        text = {
            Column(
                modifier = Modifier.widthIn(min = 320.dp, max = 520.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    "Общий список сайтов для тестеров Zapret и ByeDPI. Можно указывать домены (instagram.com) или полные URL.",
                    fontSize = 11.5.sp,
                    color = palette.textSecondary
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = newSite,
                        onValueChange = { newSite = it },
                        label = { Text("Домен или URL", fontSize = 11.sp) },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        enabled = newSite.isNotBlank(),
                        onClick = {
                            val normalized = ZapretManager.normalizeTestUrl(newSite)
                            if (normalized.isNotBlank() && !items.contains(normalized)) {
                                items = items + normalized
                            }
                            newSite = ""
                        }
                    ) { Text("+ Добавить", fontSize = 11.sp) }
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 300.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    items.forEachIndexed { idx, site ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(6.dp))
                                .background(palette.editorBg)
                                .border(1.dp, palette.border, RoundedCornerShape(6.dp))
                                .padding(horizontal = 9.dp, vertical = 5.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "${idx + 1}. ${ZapretManager.displaySiteName(site)}",
                                fontSize = 11.5.sp,
                                fontFamily = DesktopMonoFont,
                                color = palette.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = "✕",
                                fontSize = 12.sp,
                                color = palette.danger,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .clickable { items = items.filterIndexed { i, _ -> i != idx } }
                                    .padding(horizontal = 5.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TextButton(onClick = onResetDefault) { Text("По умолчанию (${ZapretManager.DEFAULT_TEST_SITES.size})", color = palette.warning) }
                TextButton(onClick = onDismiss) { Text("Отмена") }
                Button(enabled = items.isNotEmpty(), onClick = { onSave(items) }) { Text("Сохранить") }
            }
        }
    )
}
