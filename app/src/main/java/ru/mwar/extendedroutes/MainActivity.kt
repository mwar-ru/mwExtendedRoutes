package ru.mwar.extendedroutes

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.launch
import ru.mwar.extendedroutes.data.CoreState
import ru.mwar.extendedroutes.data.CoreUiState
import ru.mwar.extendedroutes.service.MwVpnService
import ru.mwar.extendedroutes.update.ReleaseUpdateInfo
import ru.mwar.extendedroutes.update.UpdateManager
import java.io.File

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

        val configFile = File(filesDir, MwVpnService.CONFIG_FILE_NAME)
        if (!configFile.exists()) {
            configFile.writeText(CoreState.defaultConfigYaml)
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
                    initialYaml = configFile.readText(),
                    onToggleVpn = { running ->
                        if (running) stopVpnService() else requestAndStartVpn()
                    },
                    onSaveYaml = { yaml, reload ->
                        configFile.writeText(yaml)
                        CoreState.appendLog("INFO", "UI", "config.yaml сохранён (${yaml.length} байт)")
                        if (reload && CoreState.state.value.running) {
                            startService(
                                Intent(this, MwVpnService::class.java)
                                    .setAction(MwVpnService.ACTION_RELOAD)
                            )
                        }
                    },
                    onCopyText = { label, text ->
                        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText(label, text))
                    }
                )
            }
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
}

@Composable
private fun MwAppRoot(
    initialYaml: String,
    onToggleVpn: (Boolean) -> Unit,
    onSaveYaml: (String, Boolean) -> Unit,
    onCopyText: (String, String) -> Unit
) {
    val state by CoreState.state.collectAsState()
    var tab by remember { mutableIntStateOf(0) }
    var yamlDraft by remember { mutableStateOf(initialYaml) }

    Scaffold(
        containerColor = Color(0xFF0B101B),
        bottomBar = {
            NavigationBar(containerColor = Color(0xFF0F1624)) {
                NavigationBarItem(
                    selected = tab == 0,
                    onClick = { tab = 0 },
                    icon = { Text("VPN", fontSize = 11.sp, fontWeight = FontWeight.Bold) },
                    label = { Text("Дашборд") }
                )
                NavigationBarItem(
                    selected = tab == 1,
                    onClick = { tab = 1 },
                    icon = { Text("YML", fontSize = 11.sp, fontWeight = FontWeight.Bold) },
                    label = { Text("Конфиг") }
                )
                NavigationBarItem(
                    selected = tab == 2,
                    onClick = { tab = 2 },
                    icon = { Text("LOG", fontSize = 11.sp, fontWeight = FontWeight.Bold) },
                    label = { Text("Логи (${state.logs.size})") }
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
                    state = state,
                    onToggleVpn = { onToggleVpn(state.running) },
                    onCopyUrl = { url -> onCopyText("mwExtendedRoutes APK URL", url) }
                )
                1 -> ConfigTab(
                    yaml = yamlDraft,
                    onYamlChange = { yamlDraft = it },
                    onSave = { onSaveYaml(yamlDraft, true) },
                    onReset = {
                        yamlDraft = CoreState.defaultConfigYaml
                        onSaveYaml(yamlDraft, true)
                    }
                )
                else -> LogsTab(
                    state = state,
                    onCopyLogs = { raw -> onCopyText("mwExtendedRoutes.log", raw) }
                )
            }
        }
    }
}

@Composable
private fun DashboardTab(
    state: CoreUiState,
    onToggleVpn: () -> Unit,
    onCopyUrl: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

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
                text = "v${BuildConfig.VERSION_NAME} · Non-Root mihomo + PROCESS-NAME",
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
            Spacer(modifier = Modifier.height(4.dp))
            Button(
                onClick = onToggleVpn,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (state.running) Color(0xFFDC2626) else Color(0xFF2563EB)
                )
            ) {
                Text(if (state.running) "Остановить VPN" else "Запустить VPN")
            }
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
private fun ConfigTab(
    yaml: String,
    onYamlChange: (String) -> Unit,
    onSave: () -> Unit,
    onReset: () -> Unit
) {
    Column(modifier = Modifier.fillMaxSize()) {
        Text("Конфигурация mihomo (config.yaml)", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        Spacer(modifier = Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onSave) { Text("Сохранить и применить") }
            OutlinedButton(onClick = onReset) { Text("Сбросить") }
        }
        Spacer(modifier = Modifier.height(10.dp))
        OutlinedTextField(
            value = yaml,
            onValueChange = onYamlChange,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            textStyle = androidx.compose.ui.text.TextStyle(
                fontFamily = FontFamily.Monospace,
                fontSize = 12.sp,
                color = Color(0xFFE2E8F0)
            )
        )
    }
}

@Composable
private fun LogsTab(state: CoreUiState, onCopyLogs: (String) -> Unit) {
    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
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
