package ru.mwar.extendedroutes

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.mwar.extendedroutes.data.ConfigHistoryManager
import ru.mwar.extendedroutes.data.ConfigParts
import ru.mwar.extendedroutes.data.ConfigVersion
import ru.mwar.extendedroutes.data.CoreState
import ru.mwar.extendedroutes.service.ByeDpiPrefs
import ru.mwar.extendedroutes.service.ByeDpiSettings
import ru.mwar.extendedroutes.service.MwVpnService
import ru.mwar.extendedroutes.ui.YamlSyntaxVisualTransformation
import ru.mwar.extendedroutes.ui.findAllMatches
import ru.mwar.extendedroutes.update.ReleaseUpdateInfo
import ru.mwar.extendedroutes.update.UpdateManager
import java.io.File
import kotlin.math.abs

data class DeviceAppItem(
    val label: String,
    val packageName: String,
    val uid: Int,
    val isSystem: Boolean
)

class MainActivity : ComponentActivity() {

    private val vpnPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK) {
            startVpnService()
        } else {
            CoreState.appendLog("WARN", "UI", "Пользователь отклонил разрешение VpnService")
        }
    }

    private val notifPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }

        val loaded = ConfigHistoryManager.loadOrMigrate(filesDir)

        if (intent?.getBooleanExtra(EXTRA_AUTO_START_VPN, false) == true) {
            requestAndStartVpn()
        }

        setContent {
            val colors = darkColorScheme(
                primary = Color(0xFF2563EB),
                background = Color(0xFF0B101B),
                surface = Color(0xFF111827),
                onBackground = Color(0xFFF8FAFC),
                onSurface = Color(0xFFF8FAFC)
            )
            MaterialTheme(colorScheme = colors) {
                MwAppRoot(
                    initialParts = loaded.parts,
                    initialMigrationWarning = loaded.migrationWarningPending,
                    initialVersions = ConfigHistoryManager.listVersions(filesDir),
                    onToggleVpn = { running ->
                        if (running) stopVpnService() else requestAndStartVpn()
                    },
                    onSaveParts = { parts, reload, note ->
                        val versions = ConfigHistoryManager.saveParts(filesDir, parts, note)
                        val combinedLen = parts.combineToConfigYaml().length
                        CoreState.appendLog("INFO", "UI", "config.yaml собран из 3 частей и сохранён ($combinedLen байт, $note)")
                        if (reload && CoreState.state.value.running) {
                            startService(
                                Intent(this, MwVpnService::class.java)
                                    .setAction(MwVpnService.ACTION_RELOAD)
                            )
                        }
                        versions
                    },
                    onBackupBeforeReset = { currentSaved ->
                        ConfigHistoryManager.saveVersionSnapshot(filesDir, currentSaved, "До сброса")
                        ConfigHistoryManager.listVersions(filesDir)
                    },
                    onRenameVersion = { version, newTitle ->
                        ConfigHistoryManager.renameVersion(filesDir, version, newTitle)
                    },
                    onDismissMigration = {
                        ConfigHistoryManager.dismissMigrationNotice(filesDir)
                    },
                    onCopyText = { label, text ->
                        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText(label, text))
                    }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.getBooleanExtra(EXTRA_AUTO_START_VPN, false)) {
            requestAndStartVpn()
        }
    }

    private fun requestAndStartVpn() {
        val prep = VpnService.prepare(this)
        if (prep != null) {
            vpnPermissionLauncher.launch(prep)
        } else {
            startVpnService()
        }
    }

    private fun startVpnService() {
        val intent = Intent(this, MwVpnService::class.java).setAction(MwVpnService.ACTION_START)
        startForegroundService(intent)
    }

    private fun stopVpnService() {
        val intent = Intent(this, MwVpnService::class.java).setAction(MwVpnService.ACTION_STOP)
        startService(intent)
    }

    companion object {
        const val EXTRA_AUTO_START_VPN = "ru.mwar.extendedroutes.EXTRA_AUTO_START_VPN"
    }
}

@Composable
private fun LogsNavLabel() {
    val state by CoreState.state.collectAsState()
    Text("Логи (${state.logs.size})", fontSize = 11.sp)
}

@Composable
private fun MwAppRoot(
    initialParts: ConfigParts,
    initialMigrationWarning: Boolean,
    initialVersions: List<ConfigVersion>,
    onToggleVpn: (Boolean) -> Unit,
    onSaveParts: (ConfigParts, Boolean, String) -> List<ConfigVersion>,
    onBackupBeforeReset: (ConfigParts) -> List<ConfigVersion>,
    onRenameVersion: (ConfigVersion, String) -> List<ConfigVersion>,
    onDismissMigration: () -> Unit,
    onCopyText: (String, String) -> Unit
) {
    // Состояние вкладок и всех 3 частей редактора поднято в корень — переключение вкладок
    // и входящие логи НИКОГДА не сбрасывают скролл, положение курсора, поиск или Undo.
    var tab by remember { mutableIntStateOf(0) }
    var activeConfigSection by remember { mutableIntStateOf(if (initialMigrationWarning) 2 else 0) }
    var migrationWarning by remember { mutableStateOf(initialMigrationWarning) }

    var savedParts by remember { mutableStateOf(initialParts) }
    var baseField by remember { mutableStateOf(TextFieldValue(initialParts.base)) }
    var proxiesField by remember { mutableStateOf(TextFieldValue(initialParts.proxies)) }
    var rulesField by remember { mutableStateOf(TextFieldValue(initialParts.rules)) }

    val baseScroll = rememberScrollState()
    val proxiesScroll = rememberScrollState()
    val rulesScroll = rememberScrollState()

    var baseUndo by remember { mutableStateOf<List<TextFieldValue>>(emptyList()) }
    var proxiesUndo by remember { mutableStateOf<List<TextFieldValue>>(emptyList()) }
    var rulesUndo by remember { mutableStateOf<List<TextFieldValue>>(emptyList()) }
    var lastEditTimestampMs by remember { mutableLongStateOf(0L) }

    var configVersions by remember { mutableStateOf(initialVersions) }

    var searchVisible by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var activeMatchIndex by remember { mutableIntStateOf(0) }

    fun currentDraftParts(): ConfigParts = ConfigParts(
        base = baseField.text,
        proxies = proxiesField.text,
        rules = rulesField.text
    )

    fun pushUndo(section: Int, prev: TextFieldValue) {
        when (section) {
            0 -> if (baseUndo.lastOrNull()?.text != prev.text) baseUndo = (baseUndo + prev).takeLast(20)
            1 -> if (proxiesUndo.lastOrNull()?.text != prev.text) proxiesUndo = (proxiesUndo + prev).takeLast(20)
            else -> if (rulesUndo.lastOrNull()?.text != prev.text) rulesUndo = (rulesUndo + prev).takeLast(20)
        }
    }

    fun applyFieldUpdate(section: Int, next: TextFieldValue) {
        val prev = when (section) {
            0 -> baseField
            1 -> proxiesField
            else -> rulesField
        }
        val currentStack = when (section) {
            0 -> baseUndo
            1 -> proxiesUndo
            else -> rulesUndo
        }
        if (next.text != prev.text) {
            val now = System.currentTimeMillis()
            val delta = abs(next.text.length - prev.text.length)
            val bigChange = delta > 1 || next.text.count { it == '\n' } != prev.text.count { it == '\n' }
            val pauseElapsed = (now - lastEditTimestampMs) > 1200L
            if (bigChange || pauseElapsed || currentStack.isEmpty()) {
                pushUndo(section, prev)
            }
            lastEditTimestampMs = now
        }
        when (section) {
            0 -> baseField = next
            1 -> proxiesField = next
            else -> rulesField = next
        }
    }

    val anySectionDirty =
        baseField.text != savedParts.base ||
            proxiesField.text != savedParts.proxies ||
            rulesField.text != savedParts.rules

    Scaffold(
        containerColor = Color(0xFF0B101B),
        bottomBar = {
            NavigationBar(containerColor = Color(0xFF0F1624)) {
                NavigationBarItem(
                    selected = tab == 0,
                    onClick = { tab = 0 },
                    icon = { Text("VPN", fontSize = 11.sp, fontWeight = FontWeight.Bold) },
                    label = { Text("Дашборд", fontSize = 11.sp) }
                )
                NavigationBarItem(
                    selected = tab == 1,
                    onClick = { tab = 1 },
                    icon = { Text("APP", fontSize = 11.sp, fontWeight = FontWeight.Bold) },
                    label = { Text("Прилож.", fontSize = 11.sp) }
                )
                NavigationBarItem(
                    selected = tab == 2,
                    onClick = { tab = 2 },
                    icon = { Text("YML", fontSize = 11.sp, fontWeight = FontWeight.Bold) },
                    label = {
                        Text(if (anySectionDirty) "Конфиг*" else "Конфиг", fontSize = 11.sp)
                    }
                )
                NavigationBarItem(
                    selected = tab == 3,
                    onClick = { tab = 3 },
                    icon = { Text("LOG", fontSize = 11.sp, fontWeight = FontWeight.Bold) },
                    label = { LogsNavLabel() }
                )
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp)
        ) {
            when (tab) {
                0 -> DashboardTab(
                    onToggleVpn = onToggleVpn,
                    onCopyUrl = { url -> onCopyText("mwExtendedRoutes APK URL", url) }
                )
                1 -> {
                    val availableProxyGroups = remember(
                        rulesField.text,
                        proxiesField.text,
                        baseField.text
                    ) {
                        extractProxyGroupsFromYaml(
                            rulesField.text,
                            proxiesField.text,
                            baseField.text
                        )
                    }
                    AppsTab(
                        proxyGroups = availableProxyGroups,
                        onCopy = { label, text -> onCopyText(label, text) }
                    )
                }
                2 -> ConfigTab(
                    activeSection = activeConfigSection,
                    onSectionChange = { sec ->
                        activeConfigSection = sec
                        activeMatchIndex = 0
                    },
                    baseField = baseField,
                    proxiesField = proxiesField,
                    rulesField = rulesField,
                    savedParts = savedParts,
                    baseScroll = baseScroll,
                    proxiesScroll = proxiesScroll,
                    rulesScroll = rulesScroll,
                    baseUndoCount = baseUndo.size,
                    proxiesUndoCount = proxiesUndo.size,
                    rulesUndoCount = rulesUndo.size,
                    migrationWarning = migrationWarning,
                    onDismissMigration = {
                        migrationWarning = false
                        onDismissMigration()
                    },
                    versions = configVersions,
                    searchVisible = searchVisible,
                    searchQuery = searchQuery,
                    activeMatchIndex = activeMatchIndex,
                    onSearchVisibleChange = { searchVisible = it },
                    onSearchQueryChange = { q ->
                        searchQuery = q
                        activeMatchIndex = 0
                    },
                    onActiveMatchIndexChange = { activeMatchIndex = it },
                    onFieldValueChange = { section, next -> applyFieldUpdate(section, next) },
                    onUndo = { section ->
                        when (section) {
                            0 -> baseUndo.lastOrNull()?.let {
                                baseUndo = baseUndo.dropLast(1)
                                baseField = it
                            }
                            1 -> proxiesUndo.lastOrNull()?.let {
                                proxiesUndo = proxiesUndo.dropLast(1)
                                proxiesField = it
                            }
                            else -> rulesUndo.lastOrNull()?.let {
                                rulesUndo = rulesUndo.dropLast(1)
                                rulesField = it
                            }
                        }
                    },
                    onRevertSection = { section ->
                        when (section) {
                            0 -> if (baseField.text != savedParts.base) {
                                pushUndo(0, baseField)
                                baseField = TextFieldValue(savedParts.base, TextRange(0))
                            }
                            1 -> if (proxiesField.text != savedParts.proxies) {
                                pushUndo(1, proxiesField)
                                proxiesField = TextFieldValue(savedParts.proxies, TextRange(0))
                            }
                            else -> if (rulesField.text != savedParts.rules) {
                                pushUndo(2, rulesField)
                                rulesField = TextFieldValue(savedParts.rules, TextRange(0))
                            }
                        }
                    },
                    onSaveAll = { versionTitle ->
                        val parts = currentDraftParts()
                        val title = versionTitle.trim().ifBlank { "Сохранено" }
                        configVersions = onSaveParts(parts, true, title)
                        savedParts = parts
                        migrationWarning = false
                    },
                    onResetSectionConfirmed = { section ->
                        configVersions = onBackupBeforeReset(savedParts)
                        when (section) {
                            0 -> {
                                pushUndo(0, baseField)
                                baseField = TextFieldValue(CoreState.defaultBaseConfigYaml, TextRange(0))
                            }
                            1 -> {
                                pushUndo(1, proxiesField)
                                proxiesField = TextFieldValue(CoreState.defaultProxiesConfigYaml, TextRange(0))
                            }
                            else -> {
                                pushUndo(2, rulesField)
                                rulesField = TextFieldValue(CoreState.defaultRulesConfigYaml, TextRange(0))
                            }
                        }
                        val updated = currentDraftParts()
                        configVersions = onSaveParts(updated, true, "Сброс раздела")
                        savedParts = updated
                    },
                    onResetAllConfirmed = {
                        configVersions = onBackupBeforeReset(savedParts)
                        pushUndo(0, baseField)
                        pushUndo(1, proxiesField)
                        pushUndo(2, rulesField)
                        val defaults = ConfigParts(
                            base = CoreState.defaultBaseConfigYaml,
                            proxies = CoreState.defaultProxiesConfigYaml,
                            rules = CoreState.defaultRulesConfigYaml
                        )
                        baseField = TextFieldValue(defaults.base, TextRange(0))
                        proxiesField = TextFieldValue(defaults.proxies, TextRange(0))
                        rulesField = TextFieldValue(defaults.rules, TextRange(0))
                        configVersions = onSaveParts(defaults, true, "Сброс всех")
                        savedParts = defaults
                        migrationWarning = false
                    },
                    onLoadVersionToEditor = { version ->
                        val restored = ConfigHistoryManager.readVersionParts(version)
                        pushUndo(0, baseField)
                        pushUndo(1, proxiesField)
                        pushUndo(2, rulesField)
                        baseField = TextFieldValue(restored.base, TextRange(0))
                        proxiesField = TextFieldValue(restored.proxies, TextRange(0))
                        rulesField = TextFieldValue(restored.rules, TextRange(0))
                    },
                    onApplyVersionNow = { version ->
                        val restored = ConfigHistoryManager.readVersionParts(version)
                        pushUndo(0, baseField)
                        pushUndo(1, proxiesField)
                        pushUndo(2, rulesField)
                        baseField = TextFieldValue(restored.base, TextRange(0))
                        proxiesField = TextFieldValue(restored.proxies, TextRange(0))
                        rulesField = TextFieldValue(restored.rules, TextRange(0))
                        configVersions = onSaveParts(restored, true, "Откат: ${version.note}")
                        savedParts = restored
                        migrationWarning = false
                    },
                    onRenameVersion = { version, newTitle ->
                        configVersions = onRenameVersion(version, newTitle)
                    }
                )
                else -> LogsTab(
                    onCopyLogs = { raw -> onCopyText("mwExtendedRoutes.log", raw) }
                )
            }
        }
    }
}

@Composable
private fun DashboardTab(
    onToggleVpn: (Boolean) -> Unit,
    onCopyUrl: (String) -> Unit
) {
    val state by CoreState.state.collectAsState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var byeDpiSettings by remember { mutableStateOf(ByeDpiPrefs.load(context)) }
    var byeDpiArgsDraft by remember { mutableStateOf(byeDpiSettings.args) }
    var byeDpiSavedHint by remember { mutableStateOf<String?>(null) }
    var showByeDpiPresets by remember { mutableStateOf(false) }

    fun applyByeDpiSettings(next: ByeDpiSettings, hint: String) {
        byeDpiSettings = next
        byeDpiArgsDraft = next.args
        ByeDpiPrefs.save(context, next)
        byeDpiSavedHint = hint
        if (state.running) {
            context.startService(
                Intent(context, MwVpnService::class.java)
                    .setAction(MwVpnService.ACTION_RESTART_BYEDPI)
            )
        }
    }

    var updateChecking by remember { mutableStateOf(false) }
    var updateInfo by remember { mutableStateOf<ReleaseUpdateInfo?>(null) }
    var updateStatus by remember { mutableStateOf("Проверка обновлений не выполнялась") }
    var downloadProgress by remember { mutableIntStateOf(-1) }
    var downloadedApk by remember { mutableStateOf<File?>(null) }

    val installPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        val pendingFile = downloadedApk
        if (pendingFile != null && pendingFile.exists()) {
            if (UpdateManager.canInstallPackages(context)) {
                updateStatus = "Разрешение получено — запуск установки APK..."
                UpdateManager.launchApkInstaller(context, pendingFile)
            } else {
                updateStatus = "Разрешение на установку не выдано. Нажмите «Установить APK» снова или скачайте в браузере."
            }
        }
    }

    fun runCheck() {
        scope.launch {
            updateChecking = true
            updateStatus = "Запрос последнего релиза с GitHub..."
            val res = UpdateManager.checkLatestRelease()
            updateChecking = false
            res.onSuccess { info ->
                updateInfo = info
                updateStatus = if (info.isNewer) {
                    "Доступна новая версия ${info.latestTag} (${info.assetName})"
                } else {
                    "Установлена актуальная версия (последний релиз: ${info.latestTag})"
                }
            }.onFailure { err ->
                updateStatus = err.message ?: "Не удалось проверить обновления"
            }
        }
    }

    LaunchedEffect(Unit) {
        runCheck()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Column {
            Text(
                text = "mwExtendedRoutes",
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                color = Color(0xFFF8FAFC)
            )
            Text(
                text = "v${BuildConfig.VERSION_NAME} · mihomo + ByeDPI + PROCESS-NAME",
                fontSize = 12.sp,
                color = Color(0xFF94A3B8)
            )
        }

        // VpnService Card
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color(0xFF111827), RoundedCornerShape(10.dp))
                .border(1.dp, Color(0xFF1E293B), RoundedCornerShape(10.dp))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text("Статус VpnService", fontSize = 12.sp, color = Color(0xFF94A3B8))
            Text(
                text = state.statusText,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (state.running) Color(0xFF22C55E) else Color(0xFFCBD5E1)
            )
            Text(
                text = "Ядро: ${state.coreInfo}",
                fontSize = 12.sp,
                fontFamily = FontFamily.Monospace,
                color = Color(0xFF94A3B8)
            )
            Text(
                text = "protect(fd): ${state.protectedSockets} · Кэш UID→APK: ${state.cachedPackages}",
                fontSize = 12.sp,
                fontFamily = FontFamily.Monospace,
                color = Color(0xFF94A3B8)
            )
            Text(
                text = "Подсказка: добавьте плитку «mwExtendedRoutes» в шторку Android для быстрого включения и выключения.",
                fontSize = 11.sp,
                color = Color(0xFF64748B)
            )
            Spacer(modifier = Modifier.height(4.dp))
            Button(
                onClick = { onToggleVpn(state.running) },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (state.running) Color(0xFFDC2626) else Color(0xFF2563EB)
                )
            ) {
                Text(if (state.running) "Остановить VPN" else "Запустить VPN")
            }
        }

        // Built-in ByeDPI Card (Stage 3 · libciadpi.so on 127.0.0.1:10809)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color(0xFF111827), RoundedCornerShape(10.dp))
                .border(1.dp, Color(0xFF1E293B), RoundedCornerShape(10.dp))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "ByeDPI (обход DPI · :10809)",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color(0xFFF8FAFC)
                    )
                    Text(
                        text = state.byeDpiStatus,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        color = when {
                            state.byeDpiRunning -> Color(0xFF22C55E)
                            state.byeDpiStatus.contains("Ошибка", ignoreCase = true) -> Color(0xFFF87171)
                            else -> Color(0xFF94A3B8)
                        }
                    )
                }
                Switch(
                    checked = byeDpiSettings.enabled,
                    onCheckedChange = { enabled ->
                        applyByeDpiSettings(
                            byeDpiSettings.copy(enabled = enabled, args = byeDpiArgsDraft.trim().ifEmpty { ByeDpiSettings.DEFAULT_ARGS }),
                            if (enabled) "ByeDPI включён (127.0.0.1:10809)" else "ByeDPI отключён"
                        )
                    }
                )
            }

            OutlinedTextField(
                value = byeDpiArgsDraft,
                onValueChange = {
                    byeDpiArgsDraft = it
                    byeDpiSavedHint = null
                },
                singleLine = true,
                label = { Text("Аргументы ciadpi (без --ip / --port)", fontSize = 11.sp) },
                textStyle = TextStyle(fontSize = 12.sp, fontFamily = FontFamily.Monospace, color = Color(0xFFE2E8F0)),
                modifier = Modifier.fillMaxWidth()
            )

            byeDpiSavedHint?.let { hint ->
                Text(
                    text = hint,
                    fontSize = 11.sp,
                    color = Color(0xFF34D399)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = { showByeDpiPresets = true },
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                ) {
                    Text("Пресеты ▾", fontSize = 12.sp, maxLines = 1)
                }
                Button(
                    onClick = {
                        val cleaned = byeDpiArgsDraft.trim().ifEmpty { ByeDpiSettings.DEFAULT_ARGS }
                        applyByeDpiSettings(
                            byeDpiSettings.copy(args = cleaned),
                            if (state.running) "Стратегия применена (ByeDPI перезапущен без разрыва VPN)" else "Стратегия сохранена"
                        )
                    },
                    modifier = Modifier.weight(1.3f),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                ) {
                    Text("Применить", fontSize = 12.sp, maxLines = 1)
                }
            }
        }

        if (showByeDpiPresets) {
            AlertDialog(
                onDismissRequest = { showByeDpiPresets = false },
                containerColor = Color(0xFF111827),
                title = {
                    Text(
                        "Стратегии ByeDPI",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color(0xFFF8FAFC)
                    )
                },
                text = {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 380.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ByeDpiSettings.PRESETS.forEach { preset ->
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(Color(0xFF0B101B), RoundedCornerShape(8.dp))
                                    .border(
                                        1.dp,
                                        if (byeDpiArgsDraft.trim() == preset.args) Color(0xFF2563EB) else Color(0xFF1E293B),
                                        RoundedCornerShape(8.dp)
                                    )
                                    .padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = preset.title,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color(0xFFF8FAFC)
                                )
                                Text(
                                    text = preset.description,
                                    fontSize = 11.sp,
                                    color = Color(0xFF94A3B8)
                                )
                                Text(
                                    text = preset.args,
                                    fontSize = 11.sp,
                                    fontFamily = FontFamily.Monospace,
                                    color = Color(0xFF60A5FA)
                                )
                                Button(
                                    onClick = {
                                        showByeDpiPresets = false
                                        applyByeDpiSettings(
                                            byeDpiSettings.copy(enabled = true, args = preset.args),
                                            if (state.running) "Пресет «${preset.title}» применён на лету" else "Выбран пресет «${preset.title}»"
                                        )
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                                ) {
                                    Text("Выбрать и применить", fontSize = 11.sp)
                                }
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { showByeDpiPresets = false }) {
                        Text("Закрыть")
                    }
                }
            )
        }

        // GitHub Auto-Update Card
        val directUrl = updateInfo?.directApkUrl ?: UpdateManager.latestReleaseFallbackUrl
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color(0xFF111827), RoundedCornerShape(10.dp))
                .border(1.dp, Color(0xFF1E293B), RoundedCornerShape(10.dp))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text("Автообновление (GitHub Releases)", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFFF8FAFC))
            Text(text = updateStatus, fontSize = 12.sp, color = Color(0xFFCBD5E1))
            Text(
                text = "Прямая ссылка: $directUrl",
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace,
                color = Color(0xFF60A5FA)
            )

            if (downloadProgress in 0..100) {
                LinearProgressIndicator(
                    progress = { downloadProgress / 100f },
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    text = "Загрузка APK: $downloadProgress%",
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    color = Color(0xFF94A3B8)
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = { runCheck() },
                    enabled = !updateChecking,
                    modifier = Modifier.weight(1f)
                ) {
                    Text(if (updateChecking) "Проверка..." else "Проверить", fontSize = 12.sp)
                }

                Button(
                    onClick = {
                        val existing = downloadedApk
                        if (existing != null && existing.exists()) {
                            if (!UpdateManager.canInstallPackages(context)) {
                                updateStatus = "Разрешите установку из mwExtendedRoutes — после возврата установка запустится автоматически"
                                installPermLauncher.launch(UpdateManager.createInstallPermissionIntent(context))
                            } else {
                                UpdateManager.launchApkInstaller(context, existing)
                            }
                            return@Button
                        }

                        val info = updateInfo
                        if (info == null) {
                            UpdateManager.openUrlInBrowser(context, directUrl)
                            return@Button
                        }

                        scope.launch {
                            downloadProgress = 0
                            updateStatus = "Скачивание ${info.assetName}..."
                            val res = UpdateManager.downloadApk(context, info) { pct ->
                                downloadProgress = pct
                            }
                            res.onSuccess { apkFile ->
                                downloadedApk = apkFile
                                if (!UpdateManager.canInstallPackages(context)) {
                                    updateStatus = "APK скачан — разрешите установку из этого источника для запуска установщика"
                                    installPermLauncher.launch(UpdateManager.createInstallPermissionIntent(context))
                                } else {
                                    updateStatus = "APK загружен — запуск системного установщика..."
                                    UpdateManager.launchApkInstaller(context, apkFile)
                                }
                            }.onFailure { err ->
                                downloadProgress = -1
                                updateStatus = "Ошибка автозагрузки: ${err.message}. Используйте прямую ссылку ниже."
                            }
                        }
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        if (downloadedApk != null) "Установить APK" else "Скачать и установить",
                        fontSize = 12.sp
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = { UpdateManager.openUrlInBrowser(context, directUrl) },
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Скачать в браузере", fontSize = 12.sp)
                }
                OutlinedButton(
                    onClick = {
                        onCopyUrl(directUrl)
                        updateStatus = "Прямая ссылка скопирована в буфер обмена"
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Копировать ссылку", fontSize = 12.sp)
                }
            }
        }
    }
}

@Composable
private fun AppsTab(
    proxyGroups: List<String>,
    onCopy: (String, String) -> Unit
) {
    val context = LocalContext.current
    var apps by remember { mutableStateOf<List<DeviceAppItem>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var search by remember { mutableStateOf("") }
    var showSystem by remember { mutableStateOf(false) }
    var copiedHint by remember { mutableStateOf<String?>(null) }
    var proxyPickerApp by remember { mutableStateOf<DeviceAppItem?>(null) }

    LaunchedEffect(Unit) {
        apps = withContext(Dispatchers.IO) {
            val pm = context.packageManager
            val installed = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getInstalledApplications(
                    PackageManager.ApplicationInfoFlags.of(PackageManager.GET_META_DATA.toLong())
                )
            } else {
                @Suppress("DEPRECATION")
                pm.getInstalledApplications(PackageManager.GET_META_DATA)
            }
            installed.map { info ->
                val isSys = (info.flags and ApplicationInfo.FLAG_SYSTEM) != 0 &&
                    (info.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == 0
                val label = runCatching { info.loadLabel(pm).toString() }
                    .getOrDefault(info.packageName)
                DeviceAppItem(
                    label = label.ifBlank { info.packageName },
                    packageName = info.packageName,
                    uid = info.uid,
                    isSystem = isSys
                )
            }.sortedWith(compareBy<DeviceAppItem> { it.isSystem }.thenBy { it.label.lowercase() })
        }
        loading = false
    }

    val filtered = remember(apps, search, showSystem) {
        val q = search.trim().lowercase()
        apps.filter { item ->
            (showSystem || !item.isSystem) &&
                (q.isEmpty() || item.label.lowercase().contains(q) || item.packageName.lowercase().contains(q))
        }
    }

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text("Приложения (PROCESS-NAME)", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    text = if (loading) "Загрузка списка пакетов..." else "Показано ${filtered.size} из ${apps.size} · групп в конфиге: ${proxyGroups.size}",
                    fontSize = 11.sp,
                    color = Color(0xFF94A3B8)
                )
            }
            OutlinedButton(
                onClick = { showSystem = !showSystem },
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
            ) {
                Text(if (showSystem) "Скрыть системные" else "Показать все", fontSize = 11.sp)
            }
        }

        OutlinedTextField(
            value = search,
            onValueChange = { search = it },
            singleLine = true,
            placeholder = { Text("Поиск по названию или com.example...", fontSize = 12.sp) },
            modifier = Modifier.fillMaxWidth()
        )

        copiedHint?.let { hint ->
            Text(
                text = hint,
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace,
                color = Color(0xFF22C55E),
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF0F1F16), RoundedCornerShape(6.dp))
                    .border(1.dp, Color(0xFF166534), RoundedCornerShape(6.dp))
                    .padding(horizontal = 10.dp, vertical = 6.dp)
            )
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(filtered, key = { it.packageName }) { app ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xFF111827), RoundedCornerShape(8.dp))
                        .border(1.dp, Color(0xFF1E293B), RoundedCornerShape(8.dp))
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = app.label,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color(0xFFF8FAFC)
                        )
                        Text(
                            text = "UID ${app.uid}${if (app.isSystem) " · sys" else ""}",
                            fontSize = 10.sp,
                            fontFamily = FontFamily.Monospace,
                            color = Color(0xFF64748B)
                        )
                    }
                    Text(
                        text = app.packageName,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        color = Color(0xFF60A5FA)
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                onCopy("PROCESS-NAME", app.packageName)
                                copiedHint = "Скопировано: ${app.packageName}"
                            },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Копир. ID", fontSize = 11.sp)
                        }
                        OutlinedButton(
                            onClick = {
                                val rule = "  - PROCESS-NAME,${app.packageName},DIRECT"
                                onCopy("mihomo DIRECT rule", rule)
                                copiedHint = "Скопировано: ${rule.trim()}"
                            },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("DIRECT", fontSize = 11.sp)
                        }
                        OutlinedButton(
                            onClick = {
                                if (proxyGroups.size <= 1) {
                                    val group = proxyGroups.firstOrNull() ?: "PROXY"
                                    val rule = "  - PROCESS-NAME,${app.packageName},$group"
                                    onCopy("mihomo $group rule", rule)
                                    copiedHint = "Скопировано: ${rule.trim()}"
                                } else {
                                    proxyPickerApp = app
                                }
                            },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Proxy ▾", fontSize = 11.sp)
                        }
                    }
                }
            }
        }
    }

    proxyPickerApp?.let { targetApp ->
        AlertDialog(
            onDismissRequest = { proxyPickerApp = null },
            title = { Text("Выбрать proxy-group", fontSize = 16.sp) },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "${targetApp.label} (${targetApp.packageName})",
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        color = Color(0xFF94A3B8)
                    )
                    Spacer(Modifier.height(2.dp))
                    proxyGroups.forEach { groupName ->
                        OutlinedButton(
                            onClick = {
                                val rule = "  - PROCESS-NAME,${targetApp.packageName},$groupName"
                                onCopy("mihomo $groupName rule", rule)
                                copiedHint = "Скопировано: ${rule.trim()}"
                                proxyPickerApp = null
                            },
                            modifier = Modifier.fillMaxWidth(),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                        ) {
                            Text(
                                text = groupName,
                                fontSize = 12.sp,
                                fontFamily = FontFamily.Monospace,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { proxyPickerApp = null }) {
                    Text("Отмена")
                }
            }
        )
    }
}

private fun extractProxyGroupsFromYaml(vararg yamlBlocks: String): List<String> {
    val result = LinkedHashSet<String>()
    val nameRegex = Regex("^\\s*(?:-\\s+)?name\\s*:\\s*(.+)$")
    for (block in yamlBlocks) {
        var inProxyGroups = false
        for (rawLine in block.lines()) {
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
                    val endQuote = rawName.indexOf('\"', 1)
                    if (endQuote > 1) rawName.substring(1, endQuote) else rawName.trim('\"')
                }
                rawName.startsWith("'") -> {
                    val endQuote = rawName.indexOf('\'', 1)
                    if (endQuote > 1) rawName.substring(1, endQuote) else rawName.trim('\'')
                }
                else -> rawName.substringBefore(" #").trim()
            }
            if (rawName.isNotEmpty()) {
                result.add(rawName)
            }
        }
    }
    return if (result.isEmpty()) listOf("PROXY") else result.toList()
}

@Composable
private fun ConfigTab(
    activeSection: Int,
    onSectionChange: (Int) -> Unit,
    baseField: TextFieldValue,
    proxiesField: TextFieldValue,
    rulesField: TextFieldValue,
    savedParts: ConfigParts,
    baseScroll: ScrollState,
    proxiesScroll: ScrollState,
    rulesScroll: ScrollState,
    baseUndoCount: Int,
    proxiesUndoCount: Int,
    rulesUndoCount: Int,
    migrationWarning: Boolean,
    onDismissMigration: () -> Unit,
    versions: List<ConfigVersion>,
    searchVisible: Boolean,
    searchQuery: String,
    activeMatchIndex: Int,
    onSearchVisibleChange: (Boolean) -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onActiveMatchIndexChange: (Int) -> Unit,
    onFieldValueChange: (Int, TextFieldValue) -> Unit,
    onUndo: (Int) -> Unit,
    onRevertSection: (Int) -> Unit,
    onSaveAll: (String) -> Unit,
    onResetSectionConfirmed: (Int) -> Unit,
    onResetAllConfirmed: () -> Unit,
    onLoadVersionToEditor: (ConfigVersion) -> Unit,
    onApplyVersionNow: (ConfigVersion) -> Unit,
    onRenameVersion: (ConfigVersion, String) -> Unit
) {
    val scope = rememberCoroutineScope()
    var textLayoutResult by remember { mutableStateOf<TextLayoutResult?>(null) }
    var viewportHeightPx by remember { mutableIntStateOf(0) }
    var showSaveDialog by remember { mutableStateOf(false) }
    var saveVersionTitle by remember { mutableStateOf("") }
    var showHistoryDialog by remember { mutableStateOf(false) }
    var renameTargetVersion by remember { mutableStateOf<ConfigVersion?>(null) }
    var renameDraftTitle by remember { mutableStateOf("") }
    var showResetConfirm by remember { mutableStateOf(false) }
    var statusBanner by remember { mutableStateOf<String?>(null) }

    val fieldValue = when (activeSection) {
        0 -> baseField
        1 -> proxiesField
        else -> rulesField
    }
    val scrollState = when (activeSection) {
        0 -> baseScroll
        1 -> proxiesScroll
        else -> rulesScroll
    }
    val undoCount = when (activeSection) {
        0 -> baseUndoCount
        1 -> proxiesUndoCount
        else -> rulesUndoCount
    }
    val sectionLabel = when (activeSection) {
        0 -> "1. Основной"
        1 -> "2. Прокси"
        else -> "3. Правила"
    }

    val baseDirty = baseField.text != savedParts.base
    val proxiesDirty = proxiesField.text != savedParts.proxies
    val rulesDirty = rulesField.text != savedParts.rules
    val sectionDirty = when (activeSection) {
        0 -> baseDirty
        1 -> proxiesDirty
        else -> rulesDirty
    }
    val anyDirty = baseDirty || proxiesDirty || rulesDirty

    val matches = remember(fieldValue.text, searchQuery) {
        findAllMatches(fieldValue.text, searchQuery)
    }
    val safeMatchIdx = if (matches.isEmpty()) 0 else activeMatchIndex.coerceIn(0, matches.lastIndex)
    val activeRange = matches.getOrNull(safeMatchIdx)

    val visualTransformation = remember(searchQuery, activeRange, searchVisible) {
        YamlSyntaxVisualTransformation(
            searchQuery = if (searchVisible) searchQuery else "",
            activeMatchRange = if (searchVisible) activeRange else null
        )
    }

    fun scrollToRange(range: TextRange) {
        val layout = textLayoutResult ?: return
        val clamped = range.start.coerceIn(0, fieldValue.text.length)
        val box = runCatching { layout.getBoundingBox(clamped) }.getOrNull() ?: return
        val targetY = (box.top - viewportHeightPx * 0.28f).toInt().coerceAtLeast(0)
        scope.launch {
            scrollState.animateScrollTo(targetY)
        }
    }

    fun jumpToMatch(newIndex: Int) {
        if (matches.isEmpty()) return
        val wrapped = ((newIndex % matches.size) + matches.size) % matches.size
        onActiveMatchIndexChange(wrapped)
        val range = matches[wrapped]
        onFieldValueChange(activeSection, fieldValue.copy(selection = range))
        scrollToRange(range)
    }

    LaunchedEffect(searchQuery, searchVisible, activeSection) {
        if (searchVisible && matches.isNotEmpty()) {
            scrollToRange(matches[safeMatchIdx])
        }
    }

    val lineCount = remember(fieldValue.text) {
        if (fieldValue.text.isEmpty()) 1 else fieldValue.text.count { it == '\n' } + 1
    }
    val cursorLine = remember(fieldValue.text, fieldValue.selection.start) {
        val pos = fieldValue.selection.start.coerceIn(0, fieldValue.text.length)
        fieldValue.text.substring(0, pos).count { it == '\n' } + 1
    }

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        // Предупреждение о миграции со старой версии (однофайловый config.yaml -> 3 части)
        if (migrationWarning) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF2B1D0E), RoundedCornerShape(8.dp))
                    .border(1.dp, Color(0xFFD97706), RoundedCornerShape(8.dp))
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "Требуется разбить старый конфиг на 3 части",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFFFBBF24)
                )
                Text(
                    text = "Ваш конфиг из прошлой версии целиком перенесён в раздел «3. Правила». Перенесите блок proxies: в «2. Прокси», проверьте «1. Основной», оставьте в «3. Правила» только proxy-groups: и rules: и нажмите «Сохранить». Пока не нажато «Сохранить», VPN продолжает работать по старому файлу.",
                    fontSize = 11.sp,
                    color = Color(0xFFFDE68A),
                    lineHeight = 15.sp
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(
                        onClick = onDismissMigration,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                    ) {
                        Text("Понятно, скрыть", fontSize = 11.sp, color = Color(0xFFFBBF24))
                    }
                }
            }
        }

        // Заголовок + статус строки/курсора
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Конфиг · $sectionLabel",
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = Color(0xFFF8FAFC)
            )
            Text(
                text = if (anyDirty) "Не сохранён · стр. $cursorLine/$lineCount" else "Сохранён · стр. $cursorLine/$lineCount",
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace,
                color = if (anyDirty) Color(0xFFFBBF24) else Color(0xFF34D399)
            )
        }

        // Переключатель 3 частей конфига (Основной / Прокси / Правила)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            val sections = listOf(
                Triple(0, "1. Основной", baseDirty),
                Triple(1, "2. Прокси", proxiesDirty),
                Triple(2, "3. Правила", rulesDirty)
            )
            sections.forEach { (idx, label, dirty) ->
                val selected = activeSection == idx
                if (selected) {
                    Button(
                        onClick = { onSectionChange(idx) },
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1D4ED8)),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(if (dirty) "$label*" else label, fontSize = 11.sp, maxLines = 1)
                    }
                } else {
                    OutlinedButton(
                        onClick = { onSectionChange(idx) },
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(if (dirty) "$label*" else label, fontSize = 11.sp, maxLines = 1)
                    }
                }
            }
        }

        // Ряд 1: Сохранить (все 3 части -> config.yaml), Поиск, История версий
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Button(
                onClick = {
                    saveVersionTitle = ""
                    showSaveDialog = true
                },
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (anyDirty) Color(0xFF2563EB) else Color(0xFF1E3A8A)
                ),
                modifier = Modifier.weight(1.2f)
            ) {
                Text(if (anyDirty) "Сохранить*" else "Сохранить", fontSize = 12.sp, maxLines = 1)
            }

            OutlinedButton(
                onClick = { onSearchVisibleChange(!searchVisible) },
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                modifier = Modifier.weight(0.9f)
            ) {
                Text(if (searchVisible) "Скрыть" else "Поиск", fontSize = 12.sp, maxLines = 1)
            }

            OutlinedButton(
                onClick = { showHistoryDialog = true },
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                modifier = Modifier.weight(1.1f)
            ) {
                Text("История (${versions.size})", fontSize = 12.sp, maxLines = 1)
            }
        }

        // Ряд 2: Отмена (Undo 20), Снять правки (текущего раздела), Сброс (с подтверждением)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            OutlinedButton(
                onClick = {
                    onUndo(activeSection)
                    statusBanner = "Отменено последнее изменение ($sectionLabel)"
                },
                enabled = undoCount > 0,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                modifier = Modifier.weight(1f)
            ) {
                Text("Отмена ($undoCount)", fontSize = 11.sp, maxLines = 1)
            }

            OutlinedButton(
                onClick = {
                    onRevertSection(activeSection)
                    statusBanner = "Возвращён раздел «$sectionLabel» к последнему сохранению"
                },
                enabled = sectionDirty,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                modifier = Modifier.weight(1.15f)
            ) {
                Text("Снять правки", fontSize = 11.sp, maxLines = 1)
            }

            OutlinedButton(
                onClick = { showResetConfirm = true },
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFF87171)),
                modifier = Modifier.weight(0.85f)
            ) {
                Text("Сброс...", fontSize = 11.sp, maxLines = 1)
            }
        }

        // Панель поиска по текущему разделу с прокруткой к совпадениям
        if (searchVisible) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF111827), RoundedCornerShape(8.dp))
                    .border(1.dp, Color(0xFF334155), RoundedCornerShape(8.dp))
                    .padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = onSearchQueryChange,
                    singleLine = true,
                    placeholder = { Text("Найти в «$sectionLabel»...", fontSize = 12.sp) },
                    textStyle = TextStyle(fontSize = 12.sp, fontFamily = FontFamily.Monospace, color = Color(0xFFF8FAFC)),
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (searchQuery.isBlank()) {
                            "Введите текст для поиска"
                        } else if (matches.isEmpty()) {
                            "Совпадений: 0"
                        } else {
                            "Совпадение ${safeMatchIdx + 1} из ${matches.size}"
                        },
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        color = if (matches.isNotEmpty()) Color(0xFFFBBF24) else Color(0xFF94A3B8)
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedButton(
                            onClick = { jumpToMatch(safeMatchIdx - 1) },
                            enabled = matches.isNotEmpty(),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp)
                        ) {
                            Text("▲", fontSize = 12.sp)
                        }
                        OutlinedButton(
                            onClick = { jumpToMatch(safeMatchIdx + 1) },
                            enabled = matches.isNotEmpty(),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp)
                        ) {
                            Text("▼", fontSize = 12.sp)
                        }
                        OutlinedButton(
                            onClick = {
                                onSearchQueryChange("")
                                onSearchVisibleChange(false)
                            },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp)
                        ) {
                            Text("✕", fontSize = 12.sp)
                        }
                    }
                }
            }
        }

        statusBanner?.let { banner ->
            Text(
                text = banner,
                fontSize = 11.sp,
                color = Color(0xFF34D399),
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF0F1F16), RoundedCornerShape(6.dp))
                    .border(1.dp, Color(0xFF166534), RoundedCornerShape(6.dp))
                    .padding(horizontal = 10.dp, vertical = 5.dp)
            )
        }

        // Редактор активного раздела с независимым ScrollState и подсветкой синтаксиса YAML
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .background(Color(0xFF0D1320), RoundedCornerShape(8.dp))
                .border(1.dp, Color(0xFF1E293B), RoundedCornerShape(8.dp))
                .onSizeChanged { viewportHeightPx = it.height }
                .verticalScroll(scrollState)
        ) {
            BasicTextField(
                value = fieldValue,
                onValueChange = { next ->
                    statusBanner = null
                    onFieldValueChange(activeSection, next)
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 360.dp)
                    .padding(12.dp),
                textStyle = TextStyle(
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    color = Color(0xFFE2E8F0)
                ),
                cursorBrush = SolidColor(Color(0xFF60A5FA)),
                visualTransformation = visualTransformation,
                onTextLayout = { textLayoutResult = it }
            )
        }
    }

    // Диалог сохранения с опциональным названием версии
    if (showSaveDialog) {
        AlertDialog(
            onDismissRequest = { showSaveDialog = false },
            containerColor = Color(0xFF111827),
            title = {
                Text(
                    "Сохранить конфиг",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color(0xFFF8FAFC)
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Все 3 раздела будут объединены в config.yaml и сохранены в историю версий. Можно задать название или оставить пустым.",
                        fontSize = 12.sp,
                        color = Color(0xFF94A3B8)
                    )
                    OutlinedTextField(
                        value = saveVersionTitle,
                        onValueChange = { saveVersionTitle = it.take(48) },
                        singleLine = true,
                        label = { Text("Название версии (необязательно)", fontSize = 11.sp) },
                        placeholder = { Text("Например: Рабочий AWG + YouTube", fontSize = 12.sp) },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val title = saveVersionTitle.trim()
                        showSaveDialog = false
                        onSaveAll(title)
                        statusBanner = if (title.isNotEmpty()) {
                            "Сохранена версия «$title» (все 3 части -> config.yaml)"
                        } else {
                            "Все 3 части объединены в config.yaml и сохранены в историю"
                        }
                    }
                ) {
                    Text("Сохранить")
                }
            },
            dismissButton = {
                TextButton(onClick = { showSaveDialog = false }) {
                    Text("Отмена")
                }
            }
        )
    }

    // Диалог истории версий (до 20 последних сохранений, хранит все 3 части целиком)
    if (showHistoryDialog) {
        AlertDialog(
            onDismissRequest = { showHistoryDialog = false },
            containerColor = Color(0xFF111827),
            title = {
                Text(
                    "История версий (${versions.size}/${ConfigHistoryManager.MAX_VERSIONS})",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color(0xFFF8FAFC)
                )
            },
            text = {
                if (versions.isEmpty()) {
                    Text(
                        "Сохранённых версий пока нет. Нажмите «Сохранить», чтобы создать первую точку отката.",
                        fontSize = 12.sp,
                        color = Color(0xFF94A3B8)
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 380.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(versions, key = { it.id }) { ver ->
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(Color(0xFF0B101B), RoundedCornerShape(8.dp))
                                    .border(1.dp, Color(0xFF1E293B), RoundedCornerShape(8.dp))
                                    .padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = ver.note,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color(0xFFF8FAFC),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${ver.formattedTime} · ${ver.lineCount} строк · ${ver.sizeBytes} байт",
                                    fontSize = 11.sp,
                                    fontFamily = FontFamily.Monospace,
                                    color = Color(0xFF60A5FA)
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    OutlinedButton(
                                        onClick = {
                                            renameTargetVersion = ver
                                            renameDraftTitle = ver.note
                                        },
                                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                                        modifier = Modifier.weight(0.75f)
                                    ) {
                                        Text("Имя", fontSize = 11.sp, maxLines = 1)
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            onLoadVersionToEditor(ver)
                                            showHistoryDialog = false
                                            statusBanner = "Версия «${ver.note}» (${ver.formattedTime}) загружена в редактор"
                                        },
                                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                                        modifier = Modifier.weight(1.1f)
                                    ) {
                                        Text("В редактор", fontSize = 11.sp, maxLines = 1)
                                    }
                                    Button(
                                        onClick = {
                                            onApplyVersionNow(ver)
                                            showHistoryDialog = false
                                            statusBanner = "Применена версия «${ver.note}» (${ver.formattedTime})"
                                        },
                                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                                        modifier = Modifier.weight(1.05f)
                                    ) {
                                        Text("Применить", fontSize = 11.sp, maxLines = 1)
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showHistoryDialog = false }) {
                    Text("Закрыть")
                }
            }
        )
    }

    // Диалог переименования существующей версии в истории
    renameTargetVersion?.let { targetVer ->
        AlertDialog(
            onDismissRequest = { renameTargetVersion = null },
            containerColor = Color(0xFF111827),
            title = {
                Text(
                    "Название версии",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color(0xFFF8FAFC)
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Версия от ${targetVer.formattedTime}",
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        color = Color(0xFF94A3B8)
                    )
                    OutlinedTextField(
                        value = renameDraftTitle,
                        onValueChange = { renameDraftTitle = it.take(48) },
                        singleLine = true,
                        label = { Text("Название", fontSize = 11.sp) },
                        placeholder = { Text("Например: Стабильная сборка", fontSize = 12.sp) },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onRenameVersion(targetVer, renameDraftTitle)
                        renameTargetVersion = null
                    }
                ) {
                    Text("Сохранить")
                }
            },
            dismissButton = {
                TextButton(onClick = { renameTargetVersion = null }) {
                    Text("Отмена")
                }
            }
        )
    }

    // Диалог подтверждения сброса (текущий раздел или все 3 части — история НЕ очищается)
    if (showResetConfirm) {
        AlertDialog(
            onDismissRequest = { showResetConfirm = false },
            containerColor = Color(0xFF111827),
            title = {
                Text(
                    "Сброс конфигурации",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color(0xFFF87171)
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "Выберите, что сбросить к дефолтному демо-шаблону. История версий при сбросе НЕ очищается, а текущая конфигурация дополнительно сохранится в историю.",
                        fontSize = 13.sp,
                        color = Color(0xFFCBD5E1)
                    )
                    OutlinedButton(
                        onClick = {
                            showResetConfirm = false
                            onResetSectionConfirmed(activeSection)
                            statusBanner = "Раздел «$sectionLabel» сброшен к шаблону (история сохранена)"
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Сбросить только «$sectionLabel»", fontSize = 12.sp)
                    }
                    Button(
                        onClick = {
                            showResetConfirm = false
                            onResetAllConfirmed()
                            statusBanner = "Все 3 раздела сброшены к демо-шаблону (история сохранена)"
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Сбросить все 3 раздела", fontSize = 12.sp)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showResetConfirm = false }) {
                    Text("Отмена")
                }
            }
        )
    }
}

@Composable
private fun LogsTab(onCopyLogs: (String) -> Unit) {
    val state by CoreState.state.collectAsState()
    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Журнал ядра", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = {
                    val raw = state.logs.joinToString("\n") { "${it.time} [${it.level}] [${it.tag}] ${it.message}" }
                    onCopyLogs(raw)
                }) { Text("Копировать") }
                OutlinedButton(onClick = { CoreState.clearLogs() }) { Text("Очистить") }
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFF0D1320), RoundedCornerShape(8.dp))
                .border(1.dp, Color(0xFF1E293B), RoundedCornerShape(8.dp))
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            items(state.logs) { item ->
                Text(
                    text = "${item.time} [${item.level}] [${item.tag}] ${item.message}",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    color = when (item.level) {
                        "ERROR" -> Color(0xFFF87171)
                        "WARN" -> Color(0xFFFBBF24)
                        else -> Color(0xFFCBD5E1)
                    }
                )
            }
        }
    }
}
