package ru.mwar.extendedroutes.desktop

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.swing.JFileChooser
import javax.swing.filechooser.FileNameExtensionFilter

class DesktopAppController {
    val coreClient = DesktopCoreClient()
    val byeDpiManager = DesktopByeDpiManager()
    val zapretManager = ZapretManager()
    val tgWsManager = DesktopTgWsManager(coreClient)

    var settings by mutableStateOf(DesktopSettingsStore.load())
    var configYaml by mutableStateOf(loadOrCreateConfig())
    var running by mutableStateOf(false)
    var statusText by mutableStateOf("Остановлен")
    var coreInfo by mutableStateOf("mwcore-desktop (mihomo + tg-ws v1.12.0)")
    var bannerText by mutableStateOf("")
    var snapshot by mutableStateOf(DesktopConnectionsSnapshot())
    var logs by mutableStateOf<List<DesktopLogEntry>>(emptyList())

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
        logs = (listOf(item) + logs).take(400)
    }

    fun updateSettings(next: DesktopSettings, save: Boolean = true) {
        settings = next
        if (save) DesktopSettingsStore.save(next)
    }

    fun saveConfigYaml(newYaml: String) {
        configYaml = newYaml
        DesktopDirs.configFile.writeText(newYaml, Charsets.UTF_8)
    }

    fun startAll(): Boolean {
        bannerText = ""
        val s = settings
        val runtimeYaml = DesktopYamlHelper.buildRuntimeYaml(configYaml, s)

        // Запускаем вспомогательные движки ТОЛЬКО если явно включены и не закомментированы
        if (s.byeDpiEnabled) {
            byeDpiManager.start(s) { lvl, m -> addLog(lvl, "ByeDPI", m) }
        } else {
            byeDpiManager.stop()
        }
        zapretManager.startIfActive(s, configYaml) { lvl, m -> addLog(lvl, "Zapret", m) }

        val res = coreClient.startCore(runtimeYaml)
        return res.fold(
            onSuccess = { info ->
                coreInfo = info
                tgWsManager.startIfActive(s, configYaml) { lvl, m -> addLog(lvl, "TG-WS", m) }
                if (s.trafficMode == DesktopTrafficMode.SYSTEM_PROXY) {
                    SystemProxyHelper.enable(s.mixedPort)
                }
                running = true
                statusText = "Активен · ${s.routingMode.label} · ${s.trafficMode.label}"
                addLog("INFO", "Router", "Запущен ($statusText)")
                true
            },
            onFailure = { err ->
                running = false
                statusText = "Ошибка запуска"
                bannerText = err.message ?: "Не удалось запустить ядро"
                addLog("ERROR", "Router", bannerText)
                false
            }
        )
    }

    fun reloadIfRunning() {
        if (!running) return
        val s = settings
        val runtimeYaml = DesktopYamlHelper.buildRuntimeYaml(configYaml, s)
        zapretManager.startIfActive(s, configYaml) { lvl, m -> addLog(lvl, "Zapret", m) }
        tgWsManager.startIfActive(s, configYaml) { lvl, m -> addLog(lvl, "TG-WS", m) }
        coreClient.reloadCore(runtimeYaml).onFailure { err ->
            bannerText = err.message ?: "Ошибка reload"
            addLog("ERROR", "mihomo", bannerText)
        }
    }

    fun stopAll() {
        SystemProxyHelper.disable()
        if (!settings.tgWsEnabled) {
            tgWsManager.stop()
        }
        zapretManager.stop()
        byeDpiManager.stop()
        coreClient.stopCore()
        running = false
        statusText = "Остановлен"
        snapshot = DesktopConnectionsSnapshot()
        addLog("INFO", "Router", "Остановлен")
    }

    fun shutdown() {
        SystemProxyHelper.disable()
        tgWsManager.stop()
        zapretManager.stop()
        byeDpiManager.stop()
        coreClient.stopCore()
        coreClient.shutdown()
    }
}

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

    LaunchedEffect(controller.running) {
        while (controller.running) {
            val snap = withContext(Dispatchers.IO) { controller.coreClient.getConnectionsSnapshot() }
            val coreLogs = withContext(Dispatchers.IO) { controller.coreClient.fetchLogs() }
            controller.snapshot = snap
            if (coreLogs.isNotEmpty()) {
                controller.logs = (coreLogs.reversed() + controller.logs).distinctBy { it.time + it.tag + it.message }.take(400)
            }
            delay(1000)
        }
    }

    val targetCandidates = remember(controller.configYaml) {
        DesktopYamlHelper.extractAllTargetCandidates(controller.configYaml)
    }

    MaterialTheme(
        colorScheme = if (isDark) darkColorScheme(primary = palette.primary, background = palette.bg, surface = palette.surface)
        else lightColorScheme(primary = palette.primary, background = palette.bg, surface = palette.surface)
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .background(palette.bg)
        ) {
            // Левая компактная навигация в стиле 5 вкладок Android
            Column(
                modifier = Modifier
                    .width(176.dp)
                    .fillMaxHeight()
                    .background(palette.surface)
                    .border(1.dp, palette.divider)
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "mwExtendedRoutes",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = palette.textPrimary
                )
                Text(
                    text = "v${DesktopPlatform.appVersion} · ${DesktopPlatform.os.name}",
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                    color = palette.textMuted
                )
                HorizontalDivider(color = palette.divider)

                val tabs = listOf(
                    0 to "Главная",
                    1 to "Приложения",
                    2 to "YAML",
                    3 to "Log / Топология",
                    4 to "Настройки"
                )
                tabs.forEach { (idx, label) ->
                    val active = tab == idx
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (active) palette.primary else Color.Transparent)
                            .clickable { tab = idx }
                            .padding(horizontal = 10.dp, vertical = 8.dp)
                    ) {
                        Text(
                            text = label,
                            fontSize = 12.sp,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                            color = if (active) palette.primaryContent else palette.textSecondary
                        )
                    }
                }

                Spacer(modifier = Modifier.weight(1f))
                HorizontalDivider(color = palette.divider)
                Text(
                    text = if (controller.running) "● Подключено" else "○ Остановлен",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (controller.running) palette.success else palette.textMuted
                )
                if (controller.running) {
                    Text(
                        text = "↓ ${formatSpeedDesktop(controller.snapshot.downSpeed)} · ↑ ${formatSpeedDesktop(controller.snapshot.upSpeed)}",
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        color = palette.textSecondary
                    )
                }
            }

            // Основная рабочая область
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (controller.bannerText.isNotBlank()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(palette.danger.copy(alpha = 0.14f), RoundedCornerShape(8.dp))
                            .border(1.dp, palette.danger.copy(alpha = 0.5f), RoundedCornerShape(8.dp))
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(controller.bannerText, fontSize = 11.sp, color = palette.danger, modifier = Modifier.weight(1f))
                        TextButton(onClick = { controller.bannerText = "" }) {
                            Text("Скрыть", fontSize = 11.sp, color = palette.danger)
                        }
                    }
                }

                when (tab) {
                    0 -> DesktopDashboardTab(controller, palette, targetCandidates)
                    1 -> DesktopProcessesTab(controller, palette, targetCandidates)
                    2 -> DesktopYamlTab(controller, palette, targetCandidates)
                    3 -> DesktopLogAndTopologyTab(controller, palette)
                    4 -> DesktopSettingsTab(controller, palette)
                }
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

    var showGlobalChainDialog by remember { mutableStateOf(false) }

    // Состояния Zapret
    var zapretExpanded by remember { mutableStateOf(false) }
    var zapretPathInput by remember(s.zapretDirPath) { mutableStateOf(s.zapretDirPath.ifBlank { DesktopDirs.defaultZapretDir.absolutePath }) }
    var zapretVersionInfo by remember(s.zapretDirPath) {
        mutableStateOf(
            ZapretVersionInfo(
                installedVersion = controller.zapretManager.readInstalledVersion(s.resolvedZapretDir()),
                folderExists = s.resolvedZapretDir().exists()
            )
        )
    }
    var zapretStrategies by remember(s.zapretDirPath, zapretVersionInfo.installedVersion) {
        mutableStateOf(controller.zapretManager.listStrategies(s.resolvedZapretDir()))
    }
    var zapretBusyMsg by remember { mutableStateOf("") }
    var zapretSpeedTop by remember { mutableIntStateOf(5) } // 3, 5, 10, 0 (= Все)
    var zapretTestResults by remember { mutableStateOf<List<ZapretTestResult>>(emptyList()) }

    // Состояния ByeDPI
    var byeDpiExpanded by remember { mutableStateOf(false) }
    var byeDpiBusyMsg by remember { mutableStateOf("") }
    var byeDpiSpeedTop by remember { mutableIntStateOf(5) }
    var byeDpiTestResults by remember { mutableStateOf<List<DesktopByeDpiTestResult>>(emptyList()) }

    // Состояния TG-WS-Proxy
    var tgWsExpanded by remember { mutableStateOf(false) }
    var tgWsPortInput by remember(s.tgWsPort) { mutableStateOf(s.tgWsPort.toString()) }
    var tgWsDcInput by remember(s.tgWsDcIps) { mutableStateOf(s.tgWsDcIps) }
    var tgWsCheck by remember { mutableStateOf<DesktopTgWsVersionCheck?>(null) }
    var tgWsChecking by remember { mutableStateOf(false) }
    var showTgWsHowToDialog by remember { mutableStateOf(false) }
    var tgWsLinkFeedback by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        if (s.tgWsEnabled && !controller.tgWsManager.isRunning) {
            withContext(Dispatchers.IO) {
                controller.tgWsManager.startIfActive(s, controller.configYaml) { l, m -> controller.addLog(l, "TG-WS", m) }
            }
        }
    }

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(scroll),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Карточка запуска и режимов маршрутизации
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
                Column(modifier = Modifier.weight(1f)) {
                    Text(controller.statusText, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = palette.textPrimary)
                    Text(controller.coreInfo, fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = palette.textMuted)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (controller.running) {
                        OutlinedButton(onClick = { scope.launch(Dispatchers.IO) { controller.reloadIfRunning() } }) {
                            Text("Перезагрузить YAML", fontSize = 12.sp, color = palette.primary)
                        }
                    }
                    Button(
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
                        Text(if (controller.running) "Остановить" else "Запустить", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }

            // Режим перехвата трафика (Системный прокси без прав админа / TUN)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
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
                                if (controller.running) scope.launch(Dispatchers.IO) { controller.stopAll(); controller.startAll() }
                            }
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                    ) {
                        Text(tm.label, fontSize = 11.sp, color = if (active) palette.primaryContent else palette.textPrimary)
                    }
                }
                Spacer(modifier = Modifier.width(12.dp))
                Text("Режим:", fontSize = 11.sp, color = palette.textSecondary)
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
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                    ) {
                        Text(rm.label, fontSize = 11.sp, color = if (active) palette.primaryContent else palette.textPrimary)
                    }
                }
                Spacer(modifier = Modifier.width(12.dp))
                var showDesktopDnsTooltip by remember { mutableStateOf(false) }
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
                        Text(dm.label, fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = if (active) palette.primaryContent else palette.textPrimary)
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
            }

            if (s.routingMode == DesktopRoutingMode.GLOBAL) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Цепочка Global: " + if (s.globalProxyChain.isEmpty()) "не задана" else s.globalProxyChain.joinToString(" → "),
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        color = palette.primarySoftText
                    )
                    OutlinedButton(onClick = { showGlobalChainDialog = true }) {
                        Text("⛓ Настроить цепочку", fontSize = 11.sp, color = palette.primary)
                    }
                }
            }

            if (s.routingMode == DesktopRoutingMode.APPS_ONLY) {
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
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(palette.surface, RoundedCornerShape(6.dp))
                            .border(1.dp, palette.border, RoundedCornerShape(6.dp))
                            .padding(3.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        listOf(
                            false to "Белый список (Выбранные → свои прокси, остальное → DIRECT)",
                            true to "Чёрный список (Невыбранные → 1 прокси / цепочка, выбранные → DIRECT)"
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
                                        Text(proc, fontSize = 12.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold, color = palette.textPrimary, modifier = Modifier.weight(1f))
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(5.dp))
                                                .background(palette.primarySoftBg)
                                                .border(1.dp, palette.primary, RoundedCornerShape(5.dp))
                                                .clickable { editingProcessForChain = proc }
                                                .padding(horizontal = 8.dp, vertical = 3.dp)
                                        ) {
                                            Text(target.split(",").joinToString(" → "), fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = palette.primary)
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
                            Text("+ Добавить приложение / процесс и выбрать прокси", fontSize = 11.sp, color = palette.primary)
                        }
                    } else {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(palette.surface, RoundedCornerShape(6.dp))
                                .border(1.dp, palette.primary.copy(alpha = 0.65f), RoundedCornerShape(6.dp))
                                .padding(horizontal = 10.dp, vertical = 7.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Единый прокси / цепочка для всех невыбранных приложений:", fontSize = 11.sp, color = palette.textSecondary)
                                Text(activeBlacklistTarget.split(",").joinToString(" → "), fontSize = 12.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, color = palette.primary)
                            }
                            OutlinedButton(onClick = { showBlacklistChainDialog = true }) {
                                Text("Выбрать прокси / цепочку", fontSize = 11.sp, color = palette.primary)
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
                                        Text(proc, fontSize = 12.sp, fontFamily = FontFamily.Monospace, color = palette.textPrimary, modifier = Modifier.weight(1f))
                                        Text("DIRECT", fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = palette.textMuted)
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
                                                Text(item.name, fontSize = 12.sp, fontFamily = FontFamily.Monospace, color = palette.textPrimary, modifier = Modifier.weight(1f))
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
        }

        // Карточка «Встроенные подключения»: ByeDPI + Zapret (Desktop) + TG-WS-Proxy
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(palette.surface, RoundedCornerShape(12.dp))
                .border(1.dp, palette.border, RoundedCornerShape(12.dp))
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("Встроенные подключения (запускаются только при явном включении)", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = palette.textPrimary)

            // 1. Zapret (Desktop-only, рекомендуемая v2.0.0)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(palette.editorBg, RoundedCornerShape(10.dp))
                    .border(1.dp, if (s.zapretEnabled) palette.primary.copy(alpha = 0.55f) else palette.border, RoundedCornerShape(10.dp))
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("Zapret (Desktop)", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
                            Text(
                                text = "v${zapretVersionInfo.installedVersion} · рек. v${ZapretManager.RECOMMENDED_VERSION}",
                                fontSize = 10.sp,
                                fontFamily = FontFamily.Monospace,
                                color = palette.primary,
                                modifier = Modifier
                                    .background(palette.primarySoftBg, RoundedCornerShape(4.dp))
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                            Text(
                                text = s.zapretStrategy.removeSuffix(".bat"),
                                fontSize = 10.sp,
                                fontFamily = FontFamily.Monospace,
                                color = palette.textSecondary
                            )
                        }
                        Text(
                            text = if (s.zapretEnabled) controller.zapretManager.statusText else "Выключен (ресурсы не расходуются)",
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            color = if (controller.zapretManager.isRunning) palette.success else palette.textMuted
                        )
                    }
                    OutlinedButton(onClick = { zapretExpanded = !zapretExpanded }) {
                        Text(if (zapretExpanded) "Скрыть ▴" else "Стратегии и тест ▾", fontSize = 11.sp)
                    }
                    Switch(
                        checked = s.zapretEnabled,
                        onCheckedChange = { checked ->
                            controller.updateSettings(s.copy(zapretEnabled = checked))
                            if (controller.running) scope.launch(Dispatchers.IO) { controller.reloadIfRunning() }
                        }
                    )
                }

                if (zapretExpanded) {
                    HorizontalDivider(color = palette.divider)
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
                            textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 11.sp, color = palette.textPrimary),
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedButton(onClick = {
                            val chooser = JFileChooser(File(zapretPathInput).takeIf { it.exists() } ?: DesktopDirs.appDir).apply {
                                fileSelectionMode = JFileChooser.DIRECTORIES_ONLY
                            }
                            if (chooser.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) {
                                zapretPathInput = chooser.selectedFile.absolutePath
                                controller.updateSettings(s.copy(zapretDirPath = zapretPathInput))
                            }
                        }) { Text("Обзор…", fontSize = 11.sp) }
                        Button(onClick = {
                            controller.updateSettings(s.copy(zapretDirPath = zapretPathInput.trim()))
                            zapretVersionInfo = ZapretVersionInfo(
                                installedVersion = controller.zapretManager.readInstalledVersion(File(zapretPathInput.trim())),
                                folderExists = File(zapretPathInput.trim()).exists()
                            )
                            zapretStrategies = controller.zapretManager.listStrategies(File(zapretPathInput.trim()))
                        }) { Text("Применить", fontSize = 11.sp) }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedButton(
                            enabled = zapretBusyMsg.isEmpty(),
                            onClick = {
                                scope.launch(Dispatchers.IO) {
                                    zapretBusyMsg = "Проверка обновлений Zapret..."
                                    val info = controller.zapretManager.checkLatestVersion(s.resolvedZapretDir())
                                    zapretVersionInfo = info
                                    zapretBusyMsg = ""
                                }
                            }
                        ) { Text("Проверить версии", fontSize = 11.sp) }

                        Button(
                            enabled = zapretBusyMsg.isEmpty(),
                            onClick = {
                                scope.launch(Dispatchers.IO) {
                                    controller.zapretManager.installOrUpdate(s.resolvedZapretDir(), "latest") { msg -> zapretBusyMsg = msg }
                                    zapretVersionInfo = controller.zapretManager.checkLatestVersion(s.resolvedZapretDir())
                                    zapretStrategies = controller.zapretManager.listStrategies(s.resolvedZapretDir())
                                    zapretBusyMsg = ""
                                }
                            }
                        ) { Text("Обновить до последней", fontSize = 11.sp) }

                        OutlinedButton(
                            enabled = zapretBusyMsg.isEmpty(),
                            onClick = {
                                scope.launch(Dispatchers.IO) {
                                    controller.zapretManager.installOrUpdate(s.resolvedZapretDir(), ZapretManager.RECOMMENDED_VERSION) { msg -> zapretBusyMsg = msg }
                                    zapretVersionInfo = ZapretVersionInfo(
                                        installedVersion = controller.zapretManager.readInstalledVersion(s.resolvedZapretDir()),
                                        folderExists = true,
                                        message = "Установлена рекомендуемая v${ZapretManager.RECOMMENDED_VERSION}"
                                    )
                                    zapretStrategies = controller.zapretManager.listStrategies(s.resolvedZapretDir())
                                    zapretBusyMsg = ""
                                }
                            }
                        ) { Text("Переустановить рек. v${ZapretManager.RECOMMENDED_VERSION}", fontSize = 11.sp) }
                    }

                    if (zapretVersionInfo.message.isNotBlank()) {
                        Text(zapretVersionInfo.message, fontSize = 11.sp, color = if (zapretVersionInfo.hasUpdate) palette.warning else palette.textSecondary)
                    }
                    if (zapretBusyMsg.isNotBlank()) {
                        Text(zapretBusyMsg, fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = palette.primary)
                    }

                    // Выбор стратегии + тест всех стратегий и скорости лучших (Т3 / Т5 / Т10 / Все)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Тест скорости лучших:", fontSize = 11.sp, color = palette.textSecondary)
                        listOf(3 to "Т3", 5 to "Т5", 10 to "Т10", 0 to "Все").forEach { (cnt, lbl) ->
                            val active = zapretSpeedTop == cnt
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(if (active) palette.primary else palette.surface)
                                    .border(1.dp, if (active) palette.primary else palette.border, RoundedCornerShape(5.dp))
                                    .clickable { zapretSpeedTop = cnt }
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                            ) {
                                Text(lbl, fontSize = 10.sp, color = if (active) palette.primaryContent else palette.textPrimary)
                            }
                        }
                        Spacer(modifier = Modifier.weight(1f))
                        Button(
                            enabled = zapretBusyMsg.isEmpty() && zapretStrategies.isNotEmpty(),
                            onClick = {
                                scope.launch {
                                    zapretTestResults = controller.zapretManager.testAllStrategies(
                                        dir = s.resolvedZapretDir(),
                                        speedTopCount = zapretSpeedTop,
                                        onProgress = { zapretBusyMsg = it },
                                        onLog = { lvl, m -> controller.addLog(lvl, "ZapretTest", m) }
                                    )
                                    zapretBusyMsg = ""
                                }
                            }
                        ) { Text("Тест всех стратегий (${zapretStrategies.size})", fontSize = 11.sp) }
                    }

                    if (zapretTestResults.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            zapretTestResults.take(12).forEach { res ->
                                val isSelected = s.zapretStrategy.equals(res.strategy.fileName, ignoreCase = true)
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(if (isSelected) palette.primarySoftBg else palette.surface)
                                        .border(1.dp, if (isSelected) palette.primary else palette.border, RoundedCornerShape(6.dp))
                                        .clickable {
                                            controller.updateSettings(s.copy(zapretStrategy = res.strategy.fileName, zapretEnabled = true))
                                            if (controller.running) scope.launch(Dispatchers.IO) { controller.reloadIfRunning() }
                                        }
                                        .padding(horizontal = 8.dp, vertical = 5.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(res.strategy.displayName, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
                                    Text(
                                        text = buildString {
                                            append("${res.passedSites}/${res.totalSites} · ${res.avgLatencyMs}ms")
                                            if (res.speedMbps != null) append(" · " + String.format(Locale.US, "%.1f Mbps", res.speedMbps))
                                        },
                                        fontSize = 10.sp,
                                        fontFamily = FontFamily.Monospace,
                                        color = if (res.passedSites == res.totalSites) palette.success else palette.warning
                                    )
                                }
                            }
                        }
                    } else if (zapretStrategies.isNotEmpty()) {
                        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            zapretStrategies.take(6).forEach { st ->
                                val active = s.zapretStrategy.equals(st.fileName, ignoreCase = true)
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(5.dp))
                                        .background(if (active) palette.primary else palette.surface)
                                        .border(1.dp, if (active) palette.primary else palette.border, RoundedCornerShape(5.dp))
                                        .clickable {
                                            controller.updateSettings(s.copy(zapretStrategy = st.fileName))
                                            if (controller.running && s.zapretEnabled) scope.launch(Dispatchers.IO) { controller.reloadIfRunning() }
                                        }
                                        .padding(horizontal = 7.dp, vertical = 4.dp)
                                ) {
                                    Text(st.displayName, fontSize = 10.sp, color = if (active) palette.primaryContent else palette.textPrimary)
                                }
                            }
                        }
                    }
                }
            }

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
                    Column(modifier = Modifier.weight(1f)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(DesktopTgWsManager.PROXY_NAME, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
                            Text(
                                text = "v${DesktopTgWsManager.RECOMMENDED_VERSION} :${s.tgWsPort}",
                                fontSize = 10.sp,
                                fontFamily = FontFamily.Monospace,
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
                            text = if (s.tgWsEnabled) controller.tgWsManager.statusText else "Telegram WSS · выключен (ресурсы не расходуются)",
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            color = if (controller.tgWsManager.isRunning) palette.success else palette.textMuted
                        )
                    }
                    OutlinedButton(onClick = { tgWsExpanded = !tgWsExpanded }) {
                        Text(if (tgWsExpanded) "Скрыть ▴" else "Настройки ▾", fontSize = 11.sp)
                    }
                    Switch(
                        checked = s.tgWsEnabled,
                        onCheckedChange = { checked ->
                            val next = s.copy(tgWsEnabled = checked)
                            controller.updateSettings(next)
                            scope.launch(Dispatchers.IO) {
                                controller.tgWsManager.startIfActive(next, controller.configYaml) { l, m -> controller.addLog(l, "TG-WS", m) }
                                if (controller.running) controller.reloadIfRunning()
                            }
                        }
                    )
                }

                // Быстрое подключение прокси прямо внутри Telegram (tg://socks?server=127.0.0.1&port=...)
                if (s.tgWsEnabled || tgWsExpanded) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Button(
                            onClick = {
                                val next = if (!s.tgWsEnabled) s.copy(tgWsEnabled = true) else s
                                if (!s.tgWsEnabled) {
                                    controller.updateSettings(next)
                                }
                                scope.launch(Dispatchers.IO) {
                                    if (!controller.tgWsManager.isRunning) {
                                        controller.tgWsManager.startIfActive(next, controller.configYaml) { l, m -> controller.addLog(l, "TG-WS", m) }
                                    }
                                    val opened = DesktopTgWsManager.openInTelegramApp(next.tgWsPort)
                                    tgWsLinkFeedback = if (opened) {
                                        "Открыто окно добавления прокси в Telegram (${DesktopTgWsManager.tgSocksLink(next.tgWsPort)})"
                                    } else {
                                        "Ссылка скопирована в буфер: ${DesktopTgWsManager.tgSocksLink(next.tgWsPort)}"
                                    }
                                }
                            }
                        ) {
                            Text("📲 Подключить в Telegram (127.0.0.1:${s.tgWsPort})", fontSize = 11.sp)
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
                        Text(tgWsLinkFeedback, fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = palette.primary)
                    }
                }

                if (tgWsExpanded) {
                    HorizontalDivider(color = palette.divider)
                    Text(
                        text = "Основной режим: нажмите «📲 Подключить в Telegram» — Telegram сам добавит локальный SOCKS5 (127.0.0.1:${s.tgWsPort}). В config.yaml при этом ничего прописывать не нужно (работает даже без запуска основного роутера и без прав администратора).",
                        fontSize = 11.sp,
                        color = palette.textSecondary
                    )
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
                        Button(onClick = {
                            val port = tgWsPortInput.toIntOrNull()?.coerceIn(1024, 65535) ?: 10810
                            val next = s.copy(tgWsPort = port, tgWsDcIps = tgWsDcInput.trim())
                            controller.updateSettings(next)
                            scope.launch(Dispatchers.IO) {
                                controller.tgWsManager.startIfActive(next, controller.configYaml) { l, m -> controller.addLog(l, "TG-WS", m) }
                                if (controller.running) controller.reloadIfRunning()
                            }
                        }) { Text("Сохранить", fontSize = 11.sp) }
                    }
                    Row(horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Text("Встроенная база: Flowseal/tg-ws-proxy v${DesktopTgWsManager.RECOMMENDED_VERSION}", fontSize = 11.sp, color = palette.textMuted)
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
                                text = "• Включите переключатель TG-WS-Proxy и нажмите кнопку «📲 Подключить в Telegram».
" +
                                    "• Откроется сам Telegram Desktop с готовым окном добавления локального SOCKS5-прокси 127.0.0.1:${s.tgWsPort} (${DesktopTgWsManager.tgSocksLink(s.tgWsPort)}).
" +
                                    "• В config.yaml этот прокси прописывать НЕ нужно — Telegram сам отправляет свой MTProto-трафик напрямую в 127.0.0.1:${s.tgWsPort}.
" +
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
                                text = "• Если вы используете режим TUN и не хотите добавлять прокси внутри Telegram, можно во вкладке «Приложения» (или в режиме «Только прил.») выбрать для процесса Telegram.exe маршрут TG-WS-Proxy.
" +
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
                                        if (!controller.tgWsManager.isRunning) {
                                            controller.tgWsManager.startIfActive(next, controller.configYaml) { l, m -> controller.addLog(l, "TG-WS", m) }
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

            // 3. ByeDPI (ciadpi)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(palette.editorBg, RoundedCornerShape(10.dp))
                    .border(1.dp, if (s.byeDpiEnabled) palette.primary.copy(alpha = 0.55f) else palette.border, RoundedCornerShape(10.dp))
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("ByeDPI (ciadpi :${s.byeDpiPort})", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
                        Text(controller.byeDpiManager.statusText, fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = if (controller.byeDpiManager.isRunning) palette.success else palette.textMuted)
                    }
                    OutlinedButton(onClick = { byeDpiExpanded = !byeDpiExpanded }) {
                        Text(if (byeDpiExpanded) "Скрыть ▴" else "Пресеты и тест ▾", fontSize = 11.sp)
                    }
                    Switch(
                        checked = s.byeDpiEnabled,
                        onCheckedChange = { checked ->
                            controller.updateSettings(s.copy(byeDpiEnabled = checked))
                            if (controller.running) scope.launch(Dispatchers.IO) {
                                if (checked) controller.byeDpiManager.start(controller.settings) { l, m -> controller.addLog(l, "ByeDPI", m) }
                                else controller.byeDpiManager.stop()
                            }
                        }
                    )
                }
                if (byeDpiExpanded) {
                    HorizontalDivider(color = palette.divider)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Скорость лучших:", fontSize = 11.sp, color = palette.textSecondary)
                        listOf(3 to "Т3", 5 to "Т5", 10 to "Т10", 0 to "Все").forEach { (cnt, lbl) ->
                            val active = byeDpiSpeedTop == cnt
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(if (active) palette.primary else palette.surface)
                                    .border(1.dp, if (active) palette.primary else palette.border, RoundedCornerShape(5.dp))
                                    .clickable { byeDpiSpeedTop = cnt }
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                            ) { Text(lbl, fontSize = 10.sp, color = if (active) palette.primaryContent else palette.textPrimary) }
                        }
                        Spacer(modifier = Modifier.weight(1f))
                        Button(
                            enabled = byeDpiBusyMsg.isEmpty(),
                            onClick = {
                                scope.launch(Dispatchers.IO) {
                                    byeDpiTestResults = controller.byeDpiManager.testPresets(s.byeDpiSni, byeDpiSpeedTop) { byeDpiBusyMsg = it }
                                    byeDpiBusyMsg = ""
                                }
                            }
                        ) { Text("Тест ByeDPI", fontSize = 11.sp) }
                    }
                    if (byeDpiBusyMsg.isNotBlank()) Text(byeDpiBusyMsg, fontSize = 11.sp, color = palette.primary)
                    byeDpiTestResults.forEach { res ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(6.dp))
                                .background(palette.surface)
                                .border(1.dp, palette.border, RoundedCornerShape(6.dp))
                                .clickable {
                                    controller.updateSettings(s.copy(byeDpiArgs = res.preset.args, byeDpiEnabled = true))
                                    if (controller.running) scope.launch(Dispatchers.IO) { controller.byeDpiManager.start(controller.settings) { l, m -> controller.addLog(l, "ByeDPI", m) } }
                                }
                                .padding(horizontal = 8.dp, vertical = 5.dp),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(res.preset.title, fontSize = 11.sp, color = palette.textPrimary)
                            Text(
                                text = "${res.passed}/${res.total}" + (res.speedMbps?.let { " · " + String.format(Locale.US, "%.1f Mbps", it) } ?: ""),
                                fontSize = 10.sp,
                                fontFamily = FontFamily.Monospace,
                                color = palette.success
                            )
                        }
                    }
                }
            }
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
private fun DesktopProcessesTab(
    controller: DesktopAppController,
    palette: DesktopPalette,
    targetCandidates: List<String>
) {
    val scope = rememberCoroutineScope()
    var search by remember { mutableStateOf("") }
    var processes by remember { mutableStateOf<List<RunningProcessItem>>(emptyList()) }
    var editingProc by remember { mutableStateOf<String?>(null) }
    val rulesMap = remember(controller.configYaml) { DesktopYamlHelper.extractProcessRules(controller.configYaml) }

    LaunchedEffect(Unit) {
        processes = withContext(Dispatchers.IO) { DesktopProcessScanner.listRunningProcesses() }
    }

    val filtered = remember(processes, search) {
        if (search.isBlank()) processes
        else processes.filter { it.processName.contains(search, ignoreCase = true) }
    }

    Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                label = { Text("Поиск процесса (chrome.exe, Telegram.exe, firefox...)", fontSize = 11.sp) },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            OutlinedButton(onClick = {
                scope.launch { processes = withContext(Dispatchers.IO) { DesktopProcessScanner.listRunningProcesses() } }
            }) { Text("Обновить", fontSize = 11.sp) }
        }

        LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            items(filtered, key = { it.processName }) { proc ->
                val currentRule = rulesMap[proc.processName]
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
                        Text(proc.fullPath, fontSize = 10.sp, fontFamily = FontFamily.Monospace, color = palette.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (currentRule != null) {
                        Text(
                            text = currentRule.split(",").joinToString(" → "),
                            fontSize = 10.sp,
                            fontFamily = FontFamily.Monospace,
                            color = palette.primary,
                            modifier = Modifier
                                .clip(RoundedCornerShape(5.dp))
                                .background(palette.primarySoftBg)
                                .clickable { editingProc = proc.processName }
                                .padding(horizontal = 7.dp, vertical = 3.dp)
                        )
                    }
                    OutlinedButton(onClick = { editingProc = proc.processName }) {
                        Text(if (currentRule != null) "Изменить ▾" else "Прокси / Цепочка ▾", fontSize = 11.sp)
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
                controller.saveConfigYaml(updated)
                scope.launch(Dispatchers.IO) { controller.reloadIfRunning() }
            }
        )
    }
}

@Composable
private fun DesktopYamlTab(
    controller: DesktopAppController,
    palette: DesktopPalette,
    targetCandidates: List<String>
) {
    val scope = rememberCoroutineScope()
    var draft by remember(controller.configYaml) { mutableStateOf(controller.configYaml) }
    var showChainInsert by remember { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("config.yaml", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = palette.textPrimary)
            Spacer(modifier = Modifier.weight(1f))
            OutlinedButton(onClick = { showChainInsert = true }) { Text("⛓ Цепочка", fontSize = 11.sp) }
            OutlinedButton(onClick = {
                draft = DefaultDesktopConfig.defaultYaml
            }) { Text("Сбросить по умолчанию", fontSize = 11.sp) }
            Button(onClick = {
                controller.saveConfigYaml(draft)
                scope.launch(Dispatchers.IO) { controller.reloadIfRunning() }
            }) { Text("Сохранить и применить", fontSize = 11.sp) }
        }
        OutlinedTextField(
            value = draft,
            onValueChange = { draft = it },
            textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 12.sp, color = palette.textPrimary),
            modifier = Modifier.fillMaxWidth().weight(1f)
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
                    draft = draft.trimEnd() + "\n  - DOMAIN-SUFFIX,example.com,${hops.joinToString(",")}\n"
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
    var mode by remember { mutableIntStateOf(1) } // 0: Журнал, 1: Топология, 2: Использование
    var rightMode by remember { mutableIntStateOf(0) } // 0: Адреса, 1: Приложения
    var selectedChain by remember { mutableStateOf<String?>(null) }
    val snap = controller.snapshot

    Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            listOf(0 to "Журнал", 1 to "Топология сети", 2 to "Использование").forEach { (idx, lbl) ->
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
                text = "Активных: ${snap.connections.size} · RAM: ${formatBytesDesktop(snap.memoryBytes)}",
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace,
                color = palette.textSecondary
            )
            OutlinedButton(onClick = { controller.coreClient.closeAllConnections() }) {
                Text("Закрыть все", fontSize = 10.sp)
            }
        }

        when (mode) {
            0 -> {
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth().background(palette.editorBg, RoundedCornerShape(8.dp)).padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    items(controller.logs) { item ->
                        Text(
                            text = "[${item.time}] [${item.level}] [${item.tag}] ${item.message}",
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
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
                val exits = remember(snap.connections) {
                    snap.connections.groupBy { it.chainPath }.entries.map { (chain, list) ->
                        chain to list.size
                    }.sortedByDescending { it.second }
                }
                val rightItems = remember(snap.connections, rightMode, selectedChain) {
                    val src = if (selectedChain != null) snap.connections.filter { it.chainPath == selectedChain } else snap.connections
                    if (rightMode == 0) {
                        src.groupBy { it.displayHost }.entries.map { (h, list) -> Triple(h, list.firstOrNull()?.process.orEmpty().ifBlank { "Система" }, list) }
                    } else {
                        src.groupBy { it.process.ifBlank { "Система" } }.entries.map { (p, list) -> Triple(p, list.firstOrNull()?.displayHost.orEmpty(), list) }
                    }.sortedByDescending { it.third.size }
                }

                var boxCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
                val leftCoords = remember(exits.size) { mutableStateMapOf<Int, LayoutCoordinates>() }
                val rightCoords = remember(rightItems.size, rightMode) { mutableStateMapOf<Int, LayoutCoordinates>() }

                Column(
                    modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(palette.surface, RoundedCornerShape(10.dp))
                            .border(1.dp, palette.border, RoundedCornerShape(10.dp))
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("Прокси (${exits.size}) → Активные цели (${rightItems.size})", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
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
                        }

                        // Авто-расширяемый блок схемы без фиксированной высоты и без обрезки
                        Box(modifier = Modifier.fillMaxWidth().onGloballyPositioned { boxCoords = it }) {
                            Canvas(modifier = Modifier.matchParentSize()) {
                                val parent = boxCoords?.takeIf { it.isAttached } ?: return@Canvas
                                val exitIdx = exits.mapIndexed { i, p -> p.first to i }.toMap()
                                rightItems.forEachIndexed { rIdx, (_, _, conns) ->
                                    val rChild = rightCoords[rIdx]?.takeIf { it.isAttached } ?: return@forEachIndexed
                                    val end = parent.localPositionOf(rChild, Offset(0f, rChild.size.height / 2f))
                                    conns.map { it.chainPath }.distinct().forEach { ch ->
                                        val lIdx = exitIdx[ch] ?: return@forEach
                                        val lChild = leftCoords[lIdx]?.takeIf { it.isAttached } ?: return@forEach
                                        val start = parent.localPositionOf(lChild, Offset(lChild.size.width.toFloat(), lChild.size.height / 2f))
                                        val dx = (end.x - start.x).coerceAtLeast(16f)
                                        val path = Path().apply {
                                            moveTo(start.x, start.y)
                                            cubicTo(start.x + dx * 0.48f, start.y, end.x - dx * 0.48f, end.y, end.x, end.y)
                                        }
                                        drawPath(path, palette.primary.copy(alpha = 0.65f), style = Stroke(width = 2.2f, cap = StrokeCap.Round))
                                    }
                                }
                            }
                            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Column(modifier = Modifier.weight(0.38f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    exits.forEachIndexed { idx, (chain, cnt) ->
                                        val sel = selectedChain == chain
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .onGloballyPositioned { leftCoords[idx] = it }
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(if (sel) palette.primarySoftBg else palette.editorBg)
                                                .border(1.dp, if (sel) palette.primary else palette.border, RoundedCornerShape(6.dp))
                                                .clickable { selectedChain = if (sel) null else chain }
                                                .padding(8.dp)
                                        ) {
                                            Text(chain, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = palette.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Text("$cnt соед.", fontSize = 9.sp, fontFamily = FontFamily.Monospace, color = palette.textMuted)
                                        }
                                    }
                                }
                                Spacer(modifier = Modifier.weight(0.18f))
                                Column(modifier = Modifier.weight(0.44f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    rightItems.forEachIndexed { idx, (title, sub, list) ->
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .onGloballyPositioned { rightCoords[idx] = it }
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(palette.editorBg)
                                                .border(1.dp, palette.border, RoundedCornerShape(6.dp))
                                                .padding(8.dp)
                                        ) {
                                            Text(title, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Text("$sub · ${list.size} соед.", fontSize = 9.sp, fontFamily = FontFamily.Monospace, color = palette.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            2 -> {
                LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    items(snap.connections, key = { it.id }) { conn ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(palette.surface, RoundedCornerShape(8.dp))
                                .border(1.dp, palette.border, RoundedCornerShape(8.dp))
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("${conn.displayHost}:${conn.dstPort}", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, fontFamily = FontFamily.Monospace, color = palette.textPrimary)
                                Text("${conn.process.ifBlank { "Система" }} · ${conn.chainPath} · ${conn.rule}", fontSize = 10.sp, color = palette.textMuted)
                            }
                            Text("↓${formatBytesDesktop(conn.download)} ↑${formatBytesDesktop(conn.upload)}", fontSize = 10.sp, fontFamily = FontFamily.Monospace, color = palette.textSecondary)
                            TextButton(onClick = { controller.coreClient.closeConnection(conn.id) }) {
                                Text("✕", fontSize = 11.sp, color = palette.danger)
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
    val s = controller.settings
    var hexInput by remember(s.accentColorHex) { mutableStateOf(s.accentColorHex) }
    var syncStatus by remember { mutableStateOf("") }

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Оформление и ползунки влияния акцентного цвета (0–100%)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(palette.surface, RoundedCornerShape(12.dp))
                .border(1.dp, palette.border, RoundedCornerShape(12.dp))
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("Оформление и акцентные цвета", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = palette.textPrimary)

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                DesktopThemeMode.entries.forEach { tm ->
                    val act = s.themeMode == tm
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (act) palette.primary else palette.editorBg)
                            .clickable { controller.updateSettings(s.copy(themeMode = tm)) }
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    ) { Text(tm.label, fontSize = 11.sp, color = if (act) palette.primaryContent else palette.textPrimary) }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                DESKTOP_ACCENT_PRESETS.forEach { pr ->
                    val c = parseHexColor(pr.hex)
                    val selected = s.accentColorHex.equals(pr.hex, ignoreCase = true)
                    Box(
                        modifier = Modifier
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
                    modifier = Modifier.width(110.dp)
                )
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

        // Кроссплатформенная синхронизация (JSON v1 с Android)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(palette.surface, RoundedCornerShape(12.dp))
                .border(1.dp, palette.border, RoundedCornerShape(12.dp))
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text("Профили и синхронизация с Android (JSON v1)", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = palette.textPrimary)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = {
                    val chooser = JFileChooser(DesktopDirs.dataDir).apply {
                        selectedFile = File(DesktopDirs.dataDir, "mwExtendedRoutes-sync.json")
                        fileFilter = FileNameExtensionFilter("JSON", "json")
                    }
                    if (chooser.showSaveDialog(null) == JFileChooser.APPROVE_OPTION) {
                        chooser.selectedFile.writeText(DesktopSettingsStore.exportSharedJsonV1(s, controller.configYaml), Charsets.UTF_8)
                        syncStatus = "Экспортировано: ${chooser.selectedFile.name}"
                    }
                }) { Text("Экспорт JSON v1", fontSize = 11.sp) }

                OutlinedButton(onClick = {
                    val chooser = JFileChooser(DesktopDirs.dataDir).apply {
                        fileFilter = FileNameExtensionFilter("JSON", "json")
                    }
                    if (chooser.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) {
                        runCatching {
                            val (nextSettings, importedYaml) = DesktopSettingsStore.importSharedJsonV1(chooser.selectedFile.readText(Charsets.UTF_8), s)
                            controller.updateSettings(nextSettings)
                            if (importedYaml != null) controller.saveConfigYaml(importedYaml)
                            syncStatus = "Импортировано: ${chooser.selectedFile.name}"
                        }.onFailure { syncStatus = "Ошибка импорта: ${it.message}" }
                    }
                }) { Text("Импорт JSON v1", fontSize = 11.sp) }
            }
            if (syncStatus.isNotBlank()) Text(syncStatus, fontSize = 11.sp, color = palette.primarySoftText)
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
                    fontFamily = FontFamily.Monospace,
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
