package ru.mwar.extendedroutes

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.FileProvider
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import ru.mwar.extendedroutes.data.AppProfile
import ru.mwar.extendedroutes.data.AppThemeMode
import ru.mwar.extendedroutes.data.ConfigAnonymizer
import ru.mwar.extendedroutes.data.ConfigHistoryManager
import ru.mwar.extendedroutes.data.ConfigParts
import ru.mwar.extendedroutes.data.CoreState
import ru.mwar.extendedroutes.data.CoreUiState
import ru.mwar.extendedroutes.data.GeoFileInfo
import ru.mwar.extendedroutes.data.NetworkTrigger
import ru.mwar.extendedroutes.data.ProfileCollection
import ru.mwar.extendedroutes.data.ProfileStore
import ru.mwar.extendedroutes.data.ProxyLinkParser
import ru.mwar.extendedroutes.data.ProxySubscription
import ru.mwar.extendedroutes.data.SubscriptionManager
import ru.mwar.extendedroutes.jni.CoreBridge
import ru.mwar.extendedroutes.ui.ProxyColorPalette
import ru.mwar.extendedroutes.update.ReleaseUpdateInfo
import ru.mwar.extendedroutes.update.UpdateManager
import java.io.File
import java.util.Locale
import java.util.UUID

internal data class LiveProxyGroupInfo(
    val name: String,
    val type: String,
    val now: String,
    val all: List<String>,
    val selectable: Boolean
)

internal data class LiveProxiesSnapshot(
    val groups: List<LiveProxyGroupInfo>,
    val delays: Map<String, Int>
)

internal fun parseLiveProxiesJson(raw: String): LiveProxiesSnapshot {
    if (raw.isBlank() || raw == "{}") return LiveProxiesSnapshot(emptyList(), emptyMap())
    return runCatching {
        val root = JSONObject(raw)
        val delays = linkedMapOf<String, Int>()
        root.optJSONObject("delays")?.let { dObj ->
            val keys = dObj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val v = dObj.optInt(k, 0)
                if (v > 0) delays[k] = v
            }
        }
        val groups = mutableListOf<LiveProxyGroupInfo>()
        root.optJSONArray("groups")?.let { arr ->
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val name = o.optString("name").trim()
                if (name.isEmpty()) continue
                val allArr = o.optJSONArray("all")
                val all = mutableListOf<String>()
                if (allArr != null) {
                    for (j in 0 until allArr.length()) {
                        allArr.optString(j).trim().takeIf { it.isNotEmpty() }?.let { all.add(it) }
                    }
                }
                if (all.isEmpty()) continue
                groups.add(
                    LiveProxyGroupInfo(
                        name = name,
                        type = o.optString("type"),
                        now = o.optString("now"),
                        all = all,
                        selectable = o.optBoolean("selectable", false)
                    )
                )
            }
        }
        LiveProxiesSnapshot(groups = groups, delays = delays)
    }.getOrDefault(LiveProxiesSnapshot(emptyList(), emptyMap()))
}

@Composable
internal fun ActiveProfileTopBar(
    palette: MwPalette,
    collection: ProfileCollection,
    syncConfig: ru.mwar.extendedroutes.data.SyncConfig,
    activeNetworkLabel: String,
    updateInfo: ReleaseUpdateInfo?,
    onSelectProfile: (String) -> Unit,
    onOpenSettingsProfiles: () -> Unit,
    onOpenSettingsUpdate: () -> Unit
) {
    var showQuickPicker by remember { mutableStateOf(false) }
    val activeProfile = remember(collection, syncConfig.activeProfileId) {
        collection.profiles.firstOrNull { it.id == syncConfig.activeProfileId }
            ?: collection.profiles.firstOrNull()
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(palette.cardSurfaceBrush, RoundedCornerShape(10.dp))
            .border(1.dp, palette.cardBorderBrush, RoundedCornerShape(10.dp))
            .padding(horizontal = 10.dp, vertical = 7.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .clip(RoundedCornerShape(6.dp))
                .clickable { showQuickPicker = true }
                .padding(vertical = 1.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Text(
                    text = activeProfile?.name ?: "Профиль ${syncConfig.deviceName}",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text("▾", fontSize = 11.sp, color = palette.primary)
                if (collection.profiles.size > 1) {
                    Text(
                        text = "${collection.profiles.size}",
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        color = palette.primary,
                        modifier = Modifier
                            .background(palette.primarySoftBg, RoundedCornerShape(4.dp))
                            .padding(horizontal = 4.dp, vertical = 1.dp)
                    )
                }
            }
            Text(
                text = buildString {
                    append(syncConfig.deviceName)
                    if (activeNetworkLabel.isNotBlank()) {
                        append(" · ")
                        append(activeNetworkLabel)
                    }
                    if (syncConfig.syncUri.isNotBlank()) {
                        append(if (syncConfig.autoSyncOnSave) " · ⇄" else " · ⏸")
                    }
                },
                fontSize = 10.sp,
                fontFamily = FontFamily.Monospace,
                color = palette.textMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(6.dp))
                .background(palette.editorBg)
                .border(1.dp, palette.border, RoundedCornerShape(6.dp))
                .clickable(onClick = onOpenSettingsProfiles)
                .padding(horizontal = 8.dp, vertical = 4.dp)
        ) {
            Text(
                text = "Профили",
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                color = palette.textSecondary
            )
        }
    }

    if (showQuickPicker) {
        CompactModalDialog(
            title = "Выбор профиля (${syncConfig.deviceName})",
            palette = palette,
            onDismiss = { showQuickPicker = false },
            footer = {
                TextButton(onClick = {
                    showQuickPicker = false
                    onOpenSettingsProfiles()
                }) {
                    Text("Управление профилями")
                }
                TextButton(onClick = { showQuickPicker = false }) {
                    Text("Закрыть")
                }
            }
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                collection.profiles.forEach { p ->
                    val isCurrent = p.id == syncConfig.activeProfileId
                    val isBound = collection.deviceBindings[syncConfig.deviceName] == p.id
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (isCurrent) palette.primarySoftBg else palette.editorBg)
                            .border(
                                width = if (isCurrent) 1.5.dp else 1.dp,
                                color = if (isCurrent) palette.primary else palette.border,
                                shape = RoundedCornerShape(8.dp)
                            )
                            .clickable {
                                showQuickPicker = false
                                if (!isCurrent) onSelectProfile(p.id)
                            }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = p.name,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (isCurrent) palette.primary else palette.textPrimary
                                )
                                if (isBound) {
                                    Text(
                                        text = "★ осн.",
                                        fontSize = 10.sp,
                                        color = palette.warning
                                    )
                                }
                            }
                            Text(
                                text = buildString {
                                    append(p.networkTrigger.label)
                                    if (p.deviceNames.isNotEmpty()) {
                                        append(" · ")
                                        append(p.deviceNames.joinToString(", "))
                                    }
                                },
                                fontSize = 10.sp,
                                fontFamily = FontFamily.Monospace,
                                color = palette.textMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (isCurrent) {
                            Text(
                                text = "Активен",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White,
                                modifier = Modifier
                                    .background(palette.primary, RoundedCornerShape(4.dp))
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun LiveProxyGroupsCard(
    palette: MwPalette,
    groups: List<LiveProxyGroupInfo>,
    delays: Map<String, Int>,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
    onSelectNode: (groupName: String, nodeName: String) -> Unit,
    onRefreshGroups: () -> Unit
) {
    if (groups.isEmpty()) return
    val visibleGroups = remember(groups) {
        groups.filter { it.name != "GLOBAL" && it.all.size > 1 }
    }
    if (visibleGroups.isEmpty()) return

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(palette.surface, RoundedCornerShape(12.dp))
            .border(1.dp, palette.border, RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(6.dp))
                .clickable(onClick = onToggleExpanded)
                .padding(vertical = 1.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Группы выбора (на лету)",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.textPrimary
                )
                val liveProxyColors = LocalProxyColors.current
                Text(
                    text = ProxyColorPalette.buildColoredSummary(
                        entries = visibleGroups.map { "${it.name}: ${it.now.ifEmpty { "—" }}" },
                        colorMap = liveProxyColors,
                        isDark = palette.isDark,
                        prefixColor = palette.textMuted,
                        sepColor = palette.textMuted,
                        separator = " · "
                    ),
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(palette.editorBg)
                        .border(1.dp, palette.border, RoundedCornerShape(6.dp))
                        .clickable(onClick = onRefreshGroups)
                        .padding(horizontal = 6.dp, vertical = 3.dp)
                ) {
                    Text("↻", fontSize = 11.sp, color = palette.textSecondary)
                }
                Text(
                    text = if (expanded) "Свернуть ▴" else "Развернуть ▾",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.primary
                )
            }
        }

        if (expanded) {
            val proxyColors = LocalProxyColors.current
            HorizontalDivider(color = palette.divider)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                visibleGroups.forEach { grp ->
                    val grpColor = ProxyColorPalette.colorFor(grp.name, proxyColors, palette.isDark)
                    val nowColor = if (grp.now.isNotBlank()) ProxyColorPalette.colorFor(grp.now, proxyColors, palette.isDark) else palette.primary
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = grp.name,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = grpColor
                            )
                            Text(
                                text = "${grp.type} → ${grp.now.ifEmpty { "—" }}",
                                fontSize = 10.sp,
                                fontFamily = FontFamily.Monospace,
                                color = nowColor
                            )
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            grp.all.forEach { node ->
                                val selected = node == grp.now
                                val nodeColor = ProxyColorPalette.colorFor(node, proxyColors, palette.isDark)
                                val ms = delays[node]
                                val msColor = when {
                                    ms == null -> palette.textMuted
                                    ms < 0 -> palette.danger
                                    ms < 180 -> palette.success
                                    ms < 450 -> palette.warning
                                    else -> palette.danger
                                }
                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(if (selected) nodeColor else nodeColor.copy(alpha = 0.12f))
                                        .border(
                                            1.dp,
                                            if (selected) nodeColor else nodeColor.copy(alpha = 0.45f),
                                            RoundedCornerShape(6.dp)
                                        )
                                        .clickable(enabled = grp.selectable && !selected) {
                                            onSelectNode(grp.name, node)
                                        }
                                        .padding(horizontal = 8.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Text(
                                        text = node,
                                        fontSize = 11.sp,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                        color = if (selected) Color.White else nodeColor,
                                        maxLines = 1
                                    )
                                    if (ms != null) {
                                        Text(
                                            text = if (ms < 0) "✕" else "${ms}ms",
                                            fontSize = 9.sp,
                                            fontFamily = FontFamily.Monospace,
                                            color = if (selected) Color.White.copy(alpha = 0.85f) else msColor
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SettingsTab(
    palette: MwPalette,
    settingsSubTab: Int,
    onSettingsSubTabChange: (Int) -> Unit,
    scroll: ScrollState,
    collection: ProfileCollection,
    syncConfig: ru.mwar.extendedroutes.data.SyncConfig,
    baseYaml: String,
    proxiesYaml: String,
    rulesYaml: String,
    updateInfo: ReleaseUpdateInfo?,
    updateStatus: String,
    checkingUpdate: Boolean,
    downloadingUpdate: Boolean,
    downloadProgress: Int,
    downloadProgressText: String = "",
    downloadedApk: File?,
    releaseNotesExpanded: Boolean,
    onToggleReleaseNotesExpanded: () -> Unit,
    onShowFullReleaseNotes: () -> Unit,
    onRunUpdateCheck: () -> Unit,
    onDownloadOrInstall: () -> Unit,
    onCopyText: (String, String) -> Unit,
    onCollectionChanged: (ProfileCollection, ru.mwar.extendedroutes.data.SyncConfig) -> Unit,
    onActivateProfile: (String) -> Unit,
    onApplySubscriptionYaml: (newProxiesYaml: String, newRulesYaml: String, logNote: String) -> Unit,
    onApplyConfigParts: (nextParts: ConfigParts, logNote: String) -> Unit,
    onAfterFullRestore: () -> Unit
) {
    val context = LocalContext.current
    val state by CoreState.state.collectAsState()
    val scope = rememberCoroutineScope()

    var deviceNameInput by remember(syncConfig.deviceName) { mutableStateOf(syncConfig.deviceName) }
    var syncMessage by remember { mutableStateOf("") }
    var syncBusy by remember { mutableStateOf(false) }

    // Модалка создания / редактирования профиля
    var showProfileModal by remember { mutableStateOf(false) }
    var editingProfileId by remember { mutableStateOf<String?>(null) }
    var profileNameInput by remember { mutableStateOf("") }
    var profileDevicesInput by remember { mutableStateOf("") }
    var profileNetTrigger by remember { mutableStateOf(NetworkTrigger.ANY) }
    var profileSsidsInput by remember { mutableStateOf("") }
    var profileBindCurrent by remember { mutableStateOf(true) }


    // SAF-лаунчеры для общего файла синхронизации и бэкапов (с явным запросом прав записи для OneDrive/облака)
    val pickSyncFileLauncher = rememberLauncherForActivityResult(
        contract = object : ActivityResultContracts.OpenDocument() {
            override fun createIntent(context: Context, input: Array<String>): Intent {
                return super.createIntent(context, input).apply {
                    addFlags(
                        Intent.FLAG_GRANT_READ_URI_PERMISSION or
                            Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                            Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
                    )
                    putExtra(Intent.EXTRA_LOCAL_ONLY, false)
                }
            }
        }
    ) { uri ->
        if (uri != null) {
            val rwGranted = runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            }.isSuccess
            if (!rwGranted) {
                runCatching {
                    context.contentResolver.takePersistableUriPermission(
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION
                    )
                }
            }
            val writable = ProfileStore.canWriteToUri(context, uri)
            val name = ProfileStore.resolveDisplayName(context, uri)
            val updatedSync = ProfileStore.setSyncTarget(context, uri.toString(), name)
            onCollectionChanged(collection, updatedSync)
            syncMessage = if (writable) {
                "Общий файл привязан (чтение + запись): $name"
            } else {
                "Файл «$name» привязан, но облачный провайдер не выдал права на запись (только чтение). Для OneDrive лучше выберите папку кнопкой «Выбрать папку» или создайте новый файл кнопкой «Создать файл»."
            }
        }
    }

    val pickSyncFolderLauncher = rememberLauncherForActivityResult(
        contract = object : ActivityResultContracts.OpenDocumentTree() {
            override fun createIntent(context: Context, input: Uri?): Intent {
                return super.createIntent(context, input).apply {
                    addFlags(
                        Intent.FLAG_GRANT_READ_URI_PERMISSION or
                            Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                            Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or
                            Intent.FLAG_GRANT_PREFIX_URI_PERMISSION
                    )
                }
            }
        }
    ) { treeUri ->
        if (treeUri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    treeUri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            }
            val name = ProfileStore.resolveDisplayName(context, treeUri)
            val updatedSync = ProfileStore.setSyncTarget(context, treeUri.toString(), name)
            onCollectionChanged(collection, updatedSync)
            syncMessage = "Папка синхронизации подключена (рекомендуется для OneDrive): $name"
        }
    }

    val createSyncFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            }
            val name = ProfileStore.resolveDisplayName(context, uri)
            val updatedSync = ProfileStore.setSyncTarget(context, uri.toString(), name)
            scope.launch {
                syncBusy = true
                val parts = ConfigParts(baseYaml, proxiesYaml, rulesYaml)
                val res = withContext(Dispatchers.IO) {
                    val json = ProfileStore.exportSharedBundleJson(context, includeFullBackup = true)
                    ProfileStore.writeToTarget(context, uri.toString(), json).map {
                        ProfileStore.markLocalWriteCompleted(context, json, ProfileStore.computeLocalFingerprint(context, parts))
                        json
                    }
                }
                syncBusy = false
                val recorded = res.fold(
                    onSuccess = {
                        syncMessage = "Создан и записан общий файл: $name"
                        ProfileStore.recordSyncStatus(context, "Записан $name", errorMsg = "")
                    },
                    onFailure = { err ->
                        syncMessage = "Ошибка записи: ${err.message}"
                        ProfileStore.recordSyncStatus(context, "Ошибка записи", errorMsg = err.message ?: "ошибка записи")
                    }
                )
                onCollectionChanged(collection, recorded)
            }
        }
    }

    val importBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                syncBusy = true
                val res = withContext(Dispatchers.IO) {
                    ProfileStore.readFromTarget(context, uri.toString()).mapCatching { text ->
                        val imported = ProfileStore.importSharedBundleJson(context, text, mergeProfiles = true).getOrThrow()
                        val nextParts = ConfigHistoryManager.loadOrMigrate(context.filesDir).parts
                        val curSync = ProfileStore.loadSyncConfig(context)
                        if (curSync.syncUri.isNotBlank()) {
                            val syncDiskHash = ProfileStore.readFromTarget(context, curSync.syncUri).getOrNull()?.let { ProfileStore.sha256Hex(it) } ?: ProfileStore.sha256Hex(text)
                            ProfileStore.markSyncedState(context, syncDiskHash, ProfileStore.computeLocalFingerprint(context, nextParts))
                        }
                        imported
                    }
                }
                syncBusy = false
                res.onSuccess { imported ->
                    val nextSync = ProfileStore.loadSyncConfig(context)
                    onCollectionChanged(imported.collection, nextSync)
                    onAfterFullRestore()
                    syncMessage = "Импортировано профилей: ${imported.importedProfilesCount} · выбран «${imported.selectedProfile.name}»"
                }.onFailure { err ->
                    syncMessage = "Ошибка импорта: ${err.message}"
                }
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Компактный переключатель 3 подвкладок Настроек (разгружает экран!)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(palette.cardSurfaceBrush, RoundedCornerShape(10.dp))
                .border(1.dp, palette.cardBorderBrush, RoundedCornerShape(10.dp))
                .padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            val tabs = listOf(if (syncConfig.profilesEnabled) "Профили" else "Синхр.", "Подписки", "Система")
            tabs.forEachIndexed { idx, label ->
                val selected = settingsSubTab == idx
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(34.dp)
                        .clip(RoundedCornerShape(7.dp))
                        .background(if (selected) palette.secondaryActionBrush else SolidColor(Color.Transparent))
                        .clickable { onSettingsSubTabChange(idx) },
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = label,
                            fontSize = 12.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            color = if (selected) palette.secondaryActionContent else palette.textPrimary,
                            maxLines = 1
                        )
                        if (idx == 2 && updateInfo != null && updateInfo.isNewer) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(if (selected) palette.secondaryActionContent else palette.success)
                            )
                        }
                    }
                }
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scroll),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            when (settingsSubTab) {
                0 -> {
                    // 1. Сворачиваемая карточка «Имя устройства» (для автовыбора профиля из общего массива)
                    var showDeviceNameAdvanced by remember { mutableStateOf(false) }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(palette.surface, RoundedCornerShape(12.dp))
                            .border(1.dp, palette.border, RoundedCornerShape(12.dp))
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { showDeviceNameAdvanced = !showDeviceNameAdvanced }
                                .padding(vertical = 2.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                MwVectorIcon(
                                    kind = "sliders",
                                    color = if (showDeviceNameAdvanced) palette.primary else palette.textSecondary,
                                    size = 12.dp
                                )
                                Text(
                                    text = "Расширенные · Имя устройства: ${deviceNameInput.ifBlank { "не задано" }}",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = palette.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Text(
                                text = if (showDeviceNameAdvanced) "▲" else "▼",
                                fontSize = 11.sp,
                                color = palette.textMuted
                            )
                        }
                        if (showDeviceNameAdvanced) {
                            Text(
                                text = "Если один и тот же файл профилей синхронизируется между телефоном и ПК, каждое устройство автоматически выбирает свой привязанный профиль.",
                                fontSize = 11.sp,
                                color = palette.textSecondary
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedTextField(
                                    value = deviceNameInput,
                                    onValueChange = { deviceNameInput = it },
                                    singleLine = true,
                                    label = { Text("Название устройства", fontSize = 11.sp) },
                                    textStyle = TextStyle(fontSize = 12.sp, color = palette.textPrimary),
                                    modifier = Modifier.weight(1f)
                                )
                                Button(
                                    onClick = {
                                        val updated = ProfileStore.setDeviceName(context, deviceNameInput)
                                        deviceNameInput = updated.deviceName
                                        onCollectionChanged(collection, updated)
                                        syncMessage = "Устройство сохранено: ${updated.deviceName}"
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = palette.primary, contentColor = Color.White),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                                    modifier = Modifier.height(42.dp)
                                ) {
                                    Text("Сохр.", fontSize = 12.sp, color = Color.White)
                                }
                            }
                        }
                    }

                    // 1.5. Опция включения профилей и локальных правил устройств (по умолчанию выключена)
                    ProfilesFeatureToggleCard(
                        enabled = syncConfig.profilesEnabled,
                        deviceName = syncConfig.deviceName,
                        palette = palette,
                        onToggle = { enabled ->
                            val updated = ProfileStore.setProfilesEnabled(context, enabled)
                            onCollectionChanged(collection, updated)
                            onActivateProfile(updated.activeProfileId)
                            syncMessage = if (enabled) {
                                "Профили и локальные правила устройств включены"
                            } else {
                                "Профили выключены — используется единый общий конфиг"
                            }
                        }
                    )

                    if (syncConfig.profilesEnabled) {
                    // 2. Карточка «Профили и авто-переключение по сети»
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(palette.surface, RoundedCornerShape(12.dp))
                            .border(1.dp, palette.border, RoundedCornerShape(12.dp))
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Профили (${collection.profiles.size})",
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = palette.textPrimary
                                )
                                Text(
                                    text = "Текущая сеть: ${state.activeNetworkLabel.ifBlank { "определяется при VPN" }}",
                                    fontSize = 11.sp,
                                    color = palette.textMuted
                                )
                            }
                            Button(
                                onClick = {
                                    editingProfileId = null
                                    profileNameInput = "Профиль ${collection.profiles.size + 1}"
                                    profileDevicesInput = syncConfig.deviceName
                                    profileNetTrigger = NetworkTrigger.ANY
                                    profileSsidsInput = ""
                                    profileBindCurrent = false
                                    showProfileModal = true
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = palette.primary, contentColor = Color.White),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                                modifier = Modifier.height(34.dp)
                            ) {
                                Text("+ Профиль", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
                            }
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(palette.editorBg, RoundedCornerShape(8.dp))
                                .border(1.dp, palette.border.copy(alpha = 0.7f), RoundedCornerShape(8.dp))
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Авто-переключение по сети (Wi-Fi ↔ Мобильная)",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = palette.textPrimary
                                )
                                Text(
                                    text = "При смене сети служба сама применит профиль с подходящим триггером",
                                    fontSize = 10.sp,
                                    color = palette.textMuted
                                )
                            }
                            Switch(
                                checked = syncConfig.autoSwitchByNetwork,
                                onCheckedChange = { enabled ->
                                    val updated = ProfileStore.setAutoSwitchByNetwork(context, enabled)
                                    onCollectionChanged(collection, updated)
                                }
                            )
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            collection.profiles.forEach { profile ->
                                val isActive = profile.id == syncConfig.activeProfileId
                                val isBoundToThis = collection.deviceBindings[syncConfig.deviceName] == profile.id
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(if (isActive) palette.primarySoftBg else palette.editorBg)
                                        .border(
                                            width = if (isActive) 1.5.dp else 1.dp,
                                            color = if (isActive) palette.primary else palette.border.copy(alpha = 0.7f),
                                            shape = RoundedCornerShape(8.dp)
                                        )
                                        .clickable {
                                            if (!isActive) onActivateProfile(profile.id)
                                        }
                                        .padding(horizontal = 9.dp, vertical = 7.dp),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                                        ) {
                                            Text(
                                                text = profile.name,
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = if (isActive) palette.primary else palette.textPrimary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            if (isActive) {
                                                Text(
                                                    text = "АКТИВЕН",
                                                    fontSize = 9.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = Color.White,
                                                    modifier = Modifier
                                                        .background(palette.primary, RoundedCornerShape(4.dp))
                                                        .padding(horizontal = 4.dp, vertical = 1.dp)
                                                )
                                            }
                                        }
                                        val overrideRulesCnt = remember(profile.overrideRulesYaml) {
                                            ru.mwar.extendedroutes.data.ProxyLinkParser.countProfileOverrideRules(profile.overrideRulesYaml)
                                        }
                                        val overrideProxiesCnt = remember(profile.overrideProxiesYaml) {
                                            ru.mwar.extendedroutes.data.ProxyLinkParser.countProfileProxyOverrides(profile.overrideProxiesYaml)
                                        }
                                        Text(
                                            text = buildString {
                                                val parts = mutableListOf<String>()
                                                if (overrideRulesCnt > 0) parts.add("Правил: $overrideRulesCnt")
                                                if (overrideProxiesCnt > 0) parts.add("Прокси: $overrideProxiesCnt")
                                                if (parts.isEmpty()) append("Общий YAML") else append(parts.joinToString(" · "))
                                                if (profile.routingModeOverride.isNotBlank()) {
                                                    append(" · ")
                                                    append(ru.mwar.extendedroutes.data.RoutingMode.fromKey(profile.routingModeOverride).label)
                                                }
                                                if (profile.dnsModeOverride.isNotBlank()) {
                                                    append(" · DNS: ")
                                                    append(profile.dnsModeOverride)
                                                }
                                                append(" · ")
                                                append(profile.networkTrigger.label)
                                                if (profile.wifiSsids.isNotEmpty()) {
                                                    append(" [")
                                                    append(profile.wifiSsids.joinToString(","))
                                                    append("]")
                                                }
                                                append(" · ")
                                                append(
                                                    if (profile.deviceNames.isEmpty()) "Все устройства"
                                                    else profile.deviceNames.joinToString(", ")
                                                )
                                            },
                                            fontSize = 10.sp,
                                            fontFamily = FontFamily.Monospace,
                                            color = if (overrideRulesCnt > 0 || overrideProxiesCnt > 0 || profile.routingModeOverride.isNotBlank() || profile.dnsModeOverride.isNotBlank()) palette.primary else palette.textMuted,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }

                                    // Кнопка привязки «По умолчанию для этого устройства»
                                    Box(
                                        modifier = Modifier
                                            .size(28.dp)
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(if (isBoundToThis) palette.warningSoftBg else palette.surface)
                                            .border(1.dp, if (isBoundToThis) palette.warning else palette.border, RoundedCornerShape(6.dp))
                                            .clickable {
                                                val nextCol = ProfileStore.bindProfileToCurrentDevice(context, profile.id)
                                                onCollectionChanged(nextCol, ProfileStore.loadSyncConfig(context))
                                                syncMessage = "«${profile.name}» закреплён за ${syncConfig.deviceName}"
                                            },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = if (isBoundToThis) "★" else "☆",
                                            fontSize = 13.sp,
                                            color = if (isBoundToThis) palette.warning else palette.textMuted
                                        )
                                    }

                                    // Редактировать метаданные профиля
                                    Box(
                                        modifier = Modifier
                                            .size(28.dp)
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(palette.surface)
                                            .border(1.dp, palette.border, RoundedCornerShape(6.dp))
                                            .clickable {
                                                editingProfileId = profile.id
                                                profileNameInput = profile.name
                                                profileDevicesInput = profile.deviceNames.joinToString(", ")
                                                profileNetTrigger = profile.networkTrigger
                                                profileSsidsInput = profile.wifiSsids.joinToString(", ")
                                                profileBindCurrent = isBoundToThis
                                                showProfileModal = true
                                            },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        MwVectorIcon(kind = "settings", color = palette.primary, size = 14.dp)
                                    }

                                    if (collection.profiles.size > 1) {
                                        Box(
                                            modifier = Modifier
                                                .size(28.dp)
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(palette.surface)
                                                .border(1.dp, palette.border, RoundedCornerShape(6.dp))
                                                .clickable {
                                                    val nextCol = ProfileStore.deleteProfile(context, profile.id)
                                                    if (nextCol != null) {
                                                        val nextSync = ProfileStore.loadSyncConfig(context)
                                                        onCollectionChanged(nextCol, nextSync)
                                                        if (isActive) {
                                                            onActivateProfile(nextSync.activeProfileId)
                                                        }
                                                    }
                                                },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text("✕", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = palette.danger)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // 2.5. Отдельный блок локальных переопределений профиля (приоритет выше глобальных правил + патчи прокси)
                    if (collection.profiles.isNotEmpty()) {
                        ProfileOverridesEditorCard(
                            profiles = collection.profiles,
                            activeProfileId = syncConfig.activeProfileId,
                            proxiesYaml = proxiesYaml,
                            palette = palette,
                            onSaveOverrides = { targetProfileId, rulesText, proxiesOverrideText, modeOv, dnsOv, proxyOv, wdttLinkOv ->
                                val targetName = collection.profiles.firstOrNull { it.id == targetProfileId }?.name ?: "Профиль"
                                val nextCol = ProfileStore.updateProfileOverrides(
                                    context = context,
                                    profileId = targetProfileId,
                                    overrideRulesYaml = rulesText,
                                    routingModeOverride = modeOv,
                                    dnsModeOverride = dnsOv,
                                    globalProxyOverride = proxyOv,
                                    overrideProxiesYaml = proxiesOverrideText,
                                    wdttLinkOverride = wdttLinkOv
                                )
                                onCollectionChanged(nextCol, ProfileStore.loadSyncConfig(context))
                                if (targetProfileId == syncConfig.activeProfileId) {
                                    onActivateProfile(targetProfileId)
                                }
                                syncMessage = "Локальные правила и переопределения профиля «$targetName» сохранены"
                            }
                        )
                    }
                    }

                    // 3. Карточка «Синхронизация и экспорт JSON» (единый JSON-файл)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(palette.surface, RoundedCornerShape(12.dp))
                            .border(1.dp, palette.border, RoundedCornerShape(12.dp))
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Синхронизация и экспорт (JSON)",
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = palette.textPrimary
                                )
                                Text(
                                    text = "Включает или останавливает чтение/запись без удаления пути.",
                                    fontSize = 10.sp,
                                    color = palette.textMuted
                                )
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = if (syncConfig.autoSyncOnSave) "Вкл" else "Пауза",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    softWrap = false,
                                    color = when {
                                        syncConfig.syncUri.isBlank() -> palette.textMuted
                                        !syncConfig.autoSyncOnSave -> palette.warning
                                        syncConfig.lastSyncError.isNotBlank() -> palette.danger
                                        else -> palette.success
                                    }
                                )
                                Switch(
                                    checked = syncConfig.autoSyncOnSave,
                                    onCheckedChange = { enabled ->
                                        val updated = ProfileStore.setAutoSyncOnSave(context, enabled)
                                        onCollectionChanged(collection, updated)
                                        syncMessage = if (enabled) {
                                            if (updated.syncUri.isNotBlank()) "Синхронизация включена" else "Синхронизация включена — выберите файл или папку"
                                        } else {
                                            "Синхронизация остановлена (путь сохранён)"
                                        }
                                    }
                                )
                            }
                        }
                        Text(
                            text = "Укажите общий JSON-файл (Syncthing, Nextcloud, облачная папка) — все изменения сохраняются туда автоматически, а внешние правки подтягиваются на лету без автоперезапуска VPN.",
                            fontSize = 11.sp,
                            color = palette.textSecondary
                        )

                        val readableSyncPath = remember(syncConfig.syncUri, syncConfig.syncDisplayName) {
                            ProfileStore.formatReadableSyncPath(syncConfig.syncUri, syncConfig.syncDisplayName)
                        }
                        val (syncStatusText, syncStatusColor) = when {
                            syncConfig.syncUri.isBlank() -> {
                                "Файл синхронизации не подключён" to palette.textMuted
                            }
                            !syncConfig.autoSyncOnSave -> {
                                "Синхронизация остановлена: $readableSyncPath" to palette.warning
                            }
                            syncConfig.lastSyncError.isNotBlank() -> {
                                "Ошибка синхронизации (${syncConfig.lastSyncError}): $readableSyncPath" to palette.danger
                            }
                            else -> {
                                "Синхронизация подключена: $readableSyncPath" to palette.success
                            }
                        }

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(
                                    if (syncConfig.syncUri.isBlank()) palette.editorBg else syncStatusColor.copy(alpha = 0.12f),
                                    RoundedCornerShape(8.dp)
                                )
                                .border(
                                    1.dp,
                                    if (syncConfig.syncUri.isBlank()) palette.border else syncStatusColor.copy(alpha = 0.55f),
                                    RoundedCornerShape(8.dp)
                                )
                                .padding(9.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.Top
                            ) {
                                Text(
                                    text = syncStatusText,
                                    fontSize = 11.sp,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.SemiBold,
                                    color = syncStatusColor,
                                    modifier = Modifier.weight(1f)
                                )
                                if (syncConfig.syncUri.isNotBlank()) {
                                    Text(
                                        text = "Отвязать",
                                        fontSize = 11.sp,
                                        color = palette.danger,
                                        modifier = Modifier
                                            .clickable {
                                                val cleared = ProfileStore.clearSyncTarget(context)
                                                onCollectionChanged(collection, cleared)
                                                syncMessage = "Общий файл отвязан"
                                            }
                                            .padding(start = 8.dp)
                                    )
                                }
                            }
                            if (syncConfig.syncUri.isNotBlank()) {
                                Text(
                                    text = "Последняя синхр.: ${ProfileStore.formatTimestamp(syncConfig.lastSyncMs)}" +
                                        if (syncConfig.lastSyncStatus.isNotBlank()) " · ${syncConfig.lastSyncStatus}" else "",
                                    fontSize = 10.sp,
                                    color = palette.textMuted
                                )
                            }
                        }

                        var showSyncHistoryModal by remember { mutableStateOf(false) }
                        val syncHistoryList = collection.syncHistory
                        val latestHistoryEntry = syncHistoryList.firstOrNull()
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(palette.editorBg, RoundedCornerShape(8.dp))
                                .border(1.dp, palette.border.copy(alpha = 0.8f), RoundedCornerShape(8.dp))
                                .padding(9.dp),
                            verticalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Text(
                                text = if (latestHistoryEntry != null) {
                                    "Последние изменения конфига: ${ProfileStore.formatTimestamp(latestHistoryEntry.timestampMs)}"
                                } else {
                                    "Последние изменения конфига: пока нет записей"
                                },
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.textPrimary
                            )
                            Text(
                                text = if (latestHistoryEntry != null) {
                                    "От имени: ${latestHistoryEntry.actorLabel} · записей: ${syncHistoryList.size} из ${ProfileStore.MAX_SYNC_HISTORY}"
                                } else {
                                    "История (до ${ProfileStore.MAX_SYNC_HISTORY} записей) сохраняется в синхронизируемый конфиг"
                                },
                                fontSize = 10.sp,
                                color = palette.textSecondary
                            )
                            OutlinedButton(
                                onClick = { showSyncHistoryModal = true },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                modifier = Modifier.fillMaxWidth().height(34.dp)
                            ) {
                                Text(
                                    text = if (latestHistoryEntry != null) {
                                        "🕒 Последнее: ${latestHistoryEntry.actorLabel} · ${ProfileStore.formatTimestamp(latestHistoryEntry.timestampMs)} (${syncHistoryList.size}/${ProfileStore.MAX_SYNC_HISTORY})"
                                    } else {
                                        "🕒 История изменений конфига (нет записей)"
                                    },
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = palette.primary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        if (showSyncHistoryModal) {
                            AlertDialog(
                                onDismissRequest = { showSyncHistoryModal = false },
                                title = {
                                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(
                                            text = "История изменений конфига (${syncHistoryList.size}/${ProfileStore.MAX_SYNC_HISTORY})",
                                            fontSize = 15.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = palette.textPrimary
                                        )
                                        if (latestHistoryEntry != null) {
                                            Text(
                                                text = "Последнее: ${latestHistoryEntry.actorLabel} (${ProfileStore.formatTimestamp(latestHistoryEntry.timestampMs)})",
                                                fontSize = 11.sp,
                                                color = palette.primary
                                            )
                                        }
                                    }
                                },
                                text = {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(max = 360.dp)
                                            .verticalScroll(rememberScrollState()),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = "Хранится до 50 последних записей об изменениях в конфиге с указанием профиля и устройства (при совпадении имени выводится одно).",
                                            fontSize = 10.5.sp,
                                            color = palette.textSecondary
                                        )
                                        if (syncHistoryList.isEmpty()) {
                                            Text(
                                                text = "Записей об изменениях конфига пока нет",
                                                fontSize = 12.sp,
                                                color = palette.textMuted,
                                                modifier = Modifier.padding(vertical = 10.dp)
                                            )
                                        } else {
                                            syncHistoryList.forEachIndexed { idx, entry ->
                                                val isLatest = idx == 0
                                                Row(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .background(
                                                            if (isLatest) palette.primary.copy(alpha = 0.14f) else palette.editorBg,
                                                            RoundedCornerShape(7.dp)
                                                        )
                                                        .border(
                                                            1.dp,
                                                            if (isLatest) palette.primary.copy(alpha = 0.65f) else palette.border,
                                                            RoundedCornerShape(7.dp)
                                                        )
                                                        .padding(horizontal = 8.dp, vertical = 6.dp),
                                                    horizontalArrangement = Arrangement.SpaceBetween,
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                                        Text(
                                                            text = (if (isLatest) "#1 · Последнее: " else "#${idx + 1} · ") + entry.actorLabel,
                                                            fontSize = 11.5.sp,
                                                            fontWeight = if (isLatest) FontWeight.Bold else FontWeight.SemiBold,
                                                            color = palette.textPrimary
                                                        )
                                                        Text(
                                                            text = ProfileStore.formatTimestamp(entry.timestampMs),
                                                            fontSize = 10.sp,
                                                            fontFamily = FontFamily.Monospace,
                                                            color = if (isLatest) palette.primary else palette.textMuted
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                },
                                confirmButton = {
                                    Button(
                                        onClick = { showSyncHistoryModal = false },
                                        colors = ButtonDefaults.buttonColors(containerColor = palette.primary, contentColor = Color.White)
                                    ) {
                                        Text("Закрыть", fontSize = 12.sp, color = Color.White)
                                    }
                                },
                                containerColor = palette.surface
                            )
                        }

                        if (syncConfig.syncUri.isNotBlank()) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Button(
                                    enabled = !syncBusy && syncConfig.autoSyncOnSave,
                                    onClick = {
                                        scope.launch {
                                            syncBusy = true
                                            val parts = ConfigParts(baseYaml, proxiesYaml, rulesYaml)
                                            val res = withContext(Dispatchers.IO) {
                                                val json = ProfileStore.exportSharedBundleJson(context, includeFullBackup = true)
                                                ProfileStore.writeToTarget(context, syncConfig.syncUri, json).map {
                                                    ProfileStore.markLocalWriteCompleted(context, json, ProfileStore.computeLocalFingerprint(context, parts))
                                                    json
                                                }
                                            }
                                            syncBusy = false
                                            val rec = res.fold(
                                                onSuccess = {
                                                    syncMessage = "Данные записаны в файл синхронизации"
                                                    ProfileStore.recordSyncStatus(context, "Записано", errorMsg = "")
                                                },
                                                onFailure = { err ->
                                                    syncMessage = "Ошибка записи: ${err.message}"
                                                    ProfileStore.recordSyncStatus(context, "Ошибка записи", errorMsg = err.message ?: "ошибка записи")
                                                }
                                            )
                                            val refreshedCol = ProfileStore.loadCollection(context) ?: collection
                                            onCollectionChanged(refreshedCol, rec)
                                        }
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = palette.primary, contentColor = Color.White),
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                    modifier = Modifier.weight(1f).height(34.dp)
                                ) {
                                    Text("↑ Записать", fontSize = 11.sp, color = Color.White)
                                }
                                OutlinedButton(
                                    enabled = !syncBusy && syncConfig.autoSyncOnSave,
                                    onClick = {
                                        scope.launch {
                                            syncBusy = true
                                            val res = withContext(Dispatchers.IO) {
                                                ProfileStore.readFromTarget(context, syncConfig.syncUri).mapCatching { text ->
                                                    val imp = ProfileStore.importSharedBundleJson(context, text, mergeProfiles = true).getOrThrow()
                                                    val nextParts = ConfigHistoryManager.loadOrMigrate(context.filesDir).parts
                                                    ProfileStore.markSyncedState(context, ProfileStore.sha256Hex(text), ProfileStore.computeLocalFingerprint(context, nextParts))
                                                    imp
                                                }
                                            }
                                            syncBusy = false
                                            res.onSuccess { imported ->
                                                val rec = ProfileStore.recordSyncStatus(context, "Загружено (${imported.importedProfilesCount})", errorMsg = "")
                                                onCollectionChanged(imported.collection, rec)
                                                onAfterFullRestore()
                                                syncMessage = "Синхронизировано: ${imported.importedProfilesCount} профилей · активен «${imported.selectedProfile.name}»"
                                            }.onFailure { err ->
                                                val rec = ProfileStore.recordSyncStatus(context, "Ошибка чтения", errorMsg = err.message ?: "ошибка чтения")
                                                onCollectionChanged(collection, rec)
                                                syncMessage = "Ошибка чтения: ${err.message}"
                                            }
                                        }
                                    },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                    modifier = Modifier.weight(1f).height(34.dp)
                                ) {
                                    Text("↓ Загрузить", fontSize = 11.sp, color = if (syncConfig.autoSyncOnSave) palette.primary else palette.textMuted)
                                }
                            }
                            OutlinedButton(
                                onClick = {
                                    openContentUriInDefaultApp(context, syncConfig.syncUri, "application/json").fold(
                                        onSuccess = { syncMessage = "Открыт синхронизируемый файл" },
                                        onFailure = { err -> syncMessage = "Не удалось открыть файл: ${err.message}" }
                                    )
                                },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                modifier = Modifier.fillMaxWidth().height(32.dp)
                            ) {
                                Text("↗ Открыть синхр. файл в системе", fontSize = 11.sp, color = palette.textPrimary, maxLines = 1)
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            OutlinedButton(
                                onClick = { pickSyncFileLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) },
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                                modifier = Modifier.weight(1f).height(34.dp)
                            ) {
                                Text("Выбрать файл", fontSize = 10.5.sp, color = palette.textPrimary, maxLines = 1)
                            }
                            OutlinedButton(
                                onClick = { pickSyncFolderLauncher.launch(null) },
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                                modifier = Modifier.weight(1f).height(34.dp)
                            ) {
                                Text("Выбрать папку", fontSize = 10.5.sp, color = palette.primary, maxLines = 1)
                            }
                            OutlinedButton(
                                onClick = { createSyncFileLauncher.launch("mwExtendedRoutes-sync.json") },
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                                modifier = Modifier.weight(1f).height(34.dp)
                            ) {
                                Text("Создать", fontSize = 10.5.sp, color = palette.primary, maxLines = 1)
                            }
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(palette.editorBg, RoundedCornerShape(8.dp))
                                .border(1.dp, palette.border.copy(alpha = 0.7f), RoundedCornerShape(8.dp))
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Автоматически перезаписывать конфликтующие изменения",
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = palette.textPrimary
                                )
                                Text(
                                    text = "Если выкл. — при одновременных правках локально и в файле откроется окно сравнения изменений",
                                    fontSize = 10.sp,
                                    color = palette.textMuted
                                )
                            }
                            Switch(
                                checked = syncConfig.syncAutoOverwriteConflicts,
                                onCheckedChange = { en ->
                                    val updated = ProfileStore.setSyncAutoOverwriteConflicts(context, en)
                                    onCollectionChanged(collection, updated)
                                }
                            )
                        }

                        HorizontalDivider(color = palette.divider)

                        var showSyncAdvanced by rememberUiPersistedBool(UiPersistPrefs.KEY_SETTINGS_SYNC_ADVANCED_EXPANDED, false)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(palette.editorBg)
                                .border(1.dp, palette.border, RoundedCornerShape(8.dp))
                                .clickable { showSyncAdvanced = !showSyncAdvanced }
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                MwVectorIcon(
                                    kind = "sliders",
                                    color = if (showSyncAdvanced) palette.primary else palette.textSecondary,
                                    size = 12.dp
                                )
                                Text(
                                    text = "Расширенные · Ручной экспорт/импорт и файлы",
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = palette.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Text(
                                text = if (showSyncAdvanced) "▲" else "▼",
                                fontSize = 10.5.sp,
                                color = palette.textMuted
                            )
                        }

                        if (showSyncAdvanced) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Button(
                                    enabled = !syncBusy,
                                    onClick = {
                                        scope.launch {
                                            syncBusy = true
                                            val res = withContext(Dispatchers.IO) {
                                                val json = ProfileStore.exportSharedBundleJson(context, includeFullBackup = true)
                                                ProfileStore.exportJsonToDownloads(context, json)
                                            }
                                            syncBusy = false
                                            val refreshedCol = ProfileStore.loadCollection(context) ?: collection
                                            onCollectionChanged(refreshedCol, syncConfig)
                                            syncMessage = res.fold(
                                                onSuccess = { path -> "Экспортировано в Загрузки: $path" },
                                                onFailure = { err -> "Ошибка экспорта: ${err.message}" }
                                            )
                                        }
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = palette.primary, contentColor = Color.White),
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                    modifier = Modifier.weight(1f).height(34.dp)
                                ) {
                                    Text("Экспорт JSON", fontSize = 11.sp, color = Color.White, maxLines = 1)
                                }
                                OutlinedButton(
                                    enabled = !syncBusy,
                                    onClick = { importBackupLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                    modifier = Modifier.weight(1f).height(34.dp)
                                ) {
                                    Text("Импорт JSON", fontSize = 11.sp, color = palette.primary, maxLines = 1)
                                }
                            }

                            OutlinedButton(
                                enabled = !syncBusy,
                                onClick = {
                                    scope.launch {
                                        syncBusy = true
                                        val res = withContext(Dispatchers.IO) {
                                            val rawJson = ProfileStore.exportSharedBundleJson(
                                                context,
                                                includeFullBackup = true,
                                                recordHistoryEntry = false
                                            )
                                            val anonJson = ConfigAnonymizer.anonymizeSharedJson(rawJson)
                                            ProfileStore.exportJsonToDownloads(
                                                context,
                                                anonJson,
                                                filePrefix = "mwExtendedRoutes-anonymized"
                                            )
                                        }
                                        syncBusy = false
                                        syncMessage = res.fold(
                                            onSuccess = { path -> "Обезличенный JSON в Загрузках: $path" },
                                            onFailure = { err -> "Ошибка обезличенного экспорта: ${err.message}" }
                                        )
                                    }
                                },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                modifier = Modifier.fillMaxWidth().height(34.dp)
                            ) {
                                Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                                    MwVectorIcon(kind = "shield", color = palette.primary, size = 12.dp)
                                    Text("Обезличенный JSON (в Загрузки)", fontSize = 11.sp, color = palette.primary, maxLines = 1)
                                }
                            }
                            Text(
                                text = "Вырезает все комментарии, маскирует ключи, серверы, порты, AWG-параметры и пароли символами A/a/0 и переименовывает прокси, группы, профили и устройства (Proxy1, ProxyGroup1, Profile1, Device1).",
                                fontSize = 10.sp,
                                color = palette.textMuted
                            )

                            HorizontalDivider(color = palette.divider)

                            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                Text(
                                    text = "Локальные файлы конфигурации (в программе по умолчанию)",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = palette.textPrimary
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    OutlinedButton(
                                        onClick = {
                                            val cfgFile = File(context.filesDir, "config.yaml")
                                            if (!cfgFile.exists()) {
                                                runCatching { cfgFile.writeText(ConfigParts(baseYaml, proxiesYaml, rulesYaml).combineToConfigYaml()) }
                                            }
                                            openLocalFileInDefaultApp(context, cfgFile, "text/plain").fold(
                                                onSuccess = { syncMessage = "Открыт локальный config.yaml" },
                                                onFailure = { err -> syncMessage = "Не удалось открыть config.yaml: ${err.message}" }
                                            )
                                        },
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                        modifier = Modifier.weight(1f).height(34.dp)
                                    ) {
                                        Text("↗ config.yaml", fontSize = 11.sp, color = palette.textPrimary, maxLines = 1)
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            val profFile = File(context.filesDir, "profiles_store_v1.json")
                                            openLocalFileInDefaultApp(context, profFile, "application/json").fold(
                                                onSuccess = { syncMessage = "Открыт локальный profiles.json" },
                                                onFailure = { err -> syncMessage = "Не удалось открыть profiles.json: ${err.message}" }
                                            )
                                        },
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                        modifier = Modifier.weight(1f).height(34.dp)
                                    ) {
                                        Text("↗ profiles.json", fontSize = 11.sp, color = palette.textPrimary, maxLines = 1)
                                    }
                                }
                            }
                        }

                        if (syncMessage.isNotBlank()) {
                            Text(syncMessage, fontSize = 11.sp, color = palette.primarySoftText)
                        }
                    }
                }

                1 -> {
                    SettingsSubscriptionsAndGeoSubTab(
                        palette = palette,
                        state = state,
                        proxiesYaml = proxiesYaml,
                        rulesYaml = rulesYaml,
                        onCopyText = onCopyText,
                        onApplySubscriptionYaml = onApplySubscriptionYaml
                    )
                }

                else -> {
                    SettingsSystemAndThemeSubTab(
                        palette = palette,
                        state = state,
                        updateInfo = updateInfo,
                        updateStatus = updateStatus,
                        checkingUpdate = checkingUpdate,
                        downloadingUpdate = downloadingUpdate,
                        downloadProgress = downloadProgress,
                        downloadProgressText = downloadProgressText,
                        downloadedApk = downloadedApk,
                        releaseNotesExpanded = releaseNotesExpanded,
                        onToggleReleaseNotesExpanded = onToggleReleaseNotesExpanded,
                        onShowFullReleaseNotes = onShowFullReleaseNotes,
                        onCopyText = onCopyText,
                        onRunUpdateCheck = onRunUpdateCheck,
                        onDownloadOrInstall = onDownloadOrInstall
                    )
                }
            }
            Spacer(modifier = Modifier.height(6.dp))
        }
    }

    // Модалка создания / редактирования профиля
    if (showProfileModal) {
        val isCreating = editingProfileId == null
        CompactModalDialog(
            title = if (isCreating) "Новый профиль" else "Настройки профиля",
            palette = palette,
            onDismiss = { showProfileModal = false },
            footer = {
                TextButton(onClick = { showProfileModal = false }) { Text("Отмена") }
                Button(
                    enabled = profileNameInput.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(containerColor = palette.primary, contentColor = Color.White),
                    onClick = {
                        val devices = profileDevicesInput.split(",").map { it.trim() }.filter { it.isNotEmpty() }
                        val ssids = profileSsidsInput.split(",").map { it.trim() }.filter { it.isNotEmpty() }
                        if (isCreating) {
                            val currentParts = ru.mwar.extendedroutes.data.ConfigHistoryManager.loadOrMigrate(context.filesDir).parts
                            val (nextCol, created) = ProfileStore.createProfile(
                                context = context,
                                name = profileNameInput,
                                sourceParts = currentParts,
                                deviceNames = devices,
                                networkTrigger = profileNetTrigger,
                                wifiSsids = ssids,
                                bindCurrentDevice = profileBindCurrent
                            )
                            onCollectionChanged(nextCol, ProfileStore.loadSyncConfig(context))
                            syncMessage = "Создан профиль «${created.name}»"
                        } else {
                            val targetId = editingProfileId!!
                            val nextCol = ProfileStore.updateProfileMeta(
                                context = context,
                                profileId = targetId,
                                name = profileNameInput,
                                deviceNames = devices,
                                networkTrigger = profileNetTrigger,
                                wifiSsids = ssids,
                                bindCurrentDevice = profileBindCurrent
                            )
                            onCollectionChanged(nextCol, ProfileStore.loadSyncConfig(context))
                            syncMessage = "Профиль обновлён"
                        }
                        showProfileModal = false
                    }
                ) {
                    Text(if (isCreating) "Создать" else "Сохранить", color = Color.White)
                }
            }
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = profileNameInput,
                    onValueChange = { profileNameInput = it },
                    singleLine = true,
                    label = { Text("Название профиля", fontSize = 11.sp) },
                    placeholder = { Text("Например: Дом Wi-Fi / Мобильный МТС / ПК", fontSize = 11.sp) },
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = profileDevicesInput,
                    onValueChange = { profileDevicesInput = it },
                    singleLine = true,
                    label = { Text("Устройства через запятую (пусто = все)", fontSize = 11.sp) },
                    placeholder = { Text("${syncConfig.deviceName}, PC-Home", fontSize = 11.sp) },
                    modifier = Modifier.fillMaxWidth()
                )
                Text("Сетевой триггер (для авто-переключения)", fontSize = 11.sp, color = palette.textSecondary)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    NetworkTrigger.entries.forEach { tr ->
                        val sel = profileNetTrigger == tr
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(6.dp))
                                .background(if (sel) palette.primary else palette.editorBg)
                                .border(1.dp, if (sel) palette.primary else palette.border, RoundedCornerShape(6.dp))
                                .clickable { profileNetTrigger = tr }
                                .padding(vertical = 6.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = tr.label,
                                fontSize = 10.sp,
                                fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (sel) Color.White else palette.textPrimary,
                                maxLines = 1
                            )
                        }
                    }
                }
                if (profileNetTrigger == NetworkTrigger.WIFI) {
                    OutlinedTextField(
                        value = profileSsidsInput,
                        onValueChange = { profileSsidsInput = it },
                        singleLine = true,
                        label = { Text("Wi-Fi SSID через запятую (опционально)", fontSize = 11.sp) },
                        placeholder = { Text("Home_5G, OfficeWiFi", fontSize = 11.sp) },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { profileBindCurrent = !profileBindCurrent },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Checkbox(
                        checked = profileBindCurrent,
                        onCheckedChange = { profileBindCurrent = it },
                        colors = CheckboxDefaults.colors(checkedColor = palette.primary, checkmarkColor = Color.White),
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = "Сделать профилем по умолчанию для «${syncConfig.deviceName}»",
                        fontSize = 11.sp,
                        color = palette.textPrimary
                    )
                }
            }
        }
    }

}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SettingsSubscriptionsAndGeoSubTab(
    palette: MwPalette,
    state: CoreUiState,
    proxiesYaml: String,
    rulesYaml: String,
    onCopyText: (String, String) -> Unit,
    onApplySubscriptionYaml: (newProxiesYaml: String, newRulesYaml: String, logNote: String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var subscriptions by remember { mutableStateOf(SubscriptionManager.loadSubscriptions(context)) }
    var showAddSubModal by remember { mutableStateOf(false) }
    var newSubName by remember { mutableStateOf("") }
    var newSubUrl by remember { mutableStateOf("") }
    var subBusyId by remember { mutableStateOf<String?>(null) }
    var subStatusMsg by remember { mutableStateOf("") }

    var geoFiles by remember { mutableStateOf<List<GeoFileInfo>>(emptyList()) }
    var geoUpdating by remember { mutableStateOf(false) }
    var geoStatusMsg by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        geoFiles = SubscriptionManager.getGeoFilesStatus(context.filesDir)
        subscriptions = SubscriptionManager.loadSubscriptions(context)
    }

    // Подвкладка «Подписки и Geo-базы»
    var showSubHelp by remember { mutableStateOf(false) }
    var showGeoHelp by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(palette.surface, RoundedCornerShape(12.dp))
            .border(1.dp, palette.border, RoundedCornerShape(12.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "Подписки (${subscriptions.size})",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.textPrimary
                    )
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (showSubHelp) palette.primary else palette.editorBg)
                            .border(1.dp, if (showSubHelp) palette.primary else palette.border, RoundedCornerShape(10.dp))
                            .clickable { showSubHelp = !showSubHelp }
                            .padding(horizontal = 7.dp, vertical = 2.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (showSubHelp) "? Скрыть ▴" else "? Подсказка ▾",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (showSubHelp) Color.White else palette.primary
                        )
                    }
                }
                Text(
                    text = "Автоимпорт серверов по ссылке провайдера (Clash YAML / Base64)",
                    fontSize = 11.sp,
                    color = palette.textMuted
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                if (subscriptions.isNotEmpty()) {
                    OutlinedButton(
                        enabled = subBusyId == null,
                        onClick = {
                            scope.launch {
                                var curProxies = proxiesYaml
                                var curRules = rulesYaml
                                var curList = subscriptions
                                var okCount = 0
                                for (sub in subscriptions) {
                                    subBusyId = sub.id
                                    val res = SubscriptionManager.fetchAndApplySubscription(sub, curProxies, curRules)
                                    res.onSuccess { applied ->
                                        curProxies = applied.updatedProxiesYaml
                                        curRules = applied.updatedRulesYaml
                                        curList = curList.map { if (it.id == sub.id) applied.subscription else it }
                                        okCount++
                                    }.onFailure { err ->
                                        curList = curList.map {
                                            if (it.id == sub.id) it.copy(lastError = err.message ?: "Ошибка") else it
                                        }
                                    }
                                }
                                subBusyId = null
                                subscriptions = curList
                                SubscriptionManager.saveSubscriptions(context, curList)
                                if (okCount > 0) {
                                    onApplySubscriptionYaml(curProxies, curRules, "Обновлены подписки ($okCount)")
                                }
                                subStatusMsg = "Обновлено подписок: $okCount/${subscriptions.size}"
                            }
                        },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                        modifier = Modifier.height(32.dp)
                    ) {
                        Text("↻ Все", fontSize = 11.sp, color = palette.textPrimary)
                    }
                }
                Button(
                    onClick = {
                        newSubName = ""
                        newSubUrl = ""
                        showAddSubModal = true
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = palette.primary, contentColor = Color.White),
                    contentPadding = PaddingValues(horizontal = 9.dp, vertical = 0.dp),
                    modifier = Modifier.height(32.dp)
                ) {
                    Text("+ URL", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
                }
            }
        }

        if (showSubHelp) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(palette.primarySoftBg, RoundedCornerShape(8.dp))
                    .border(1.dp, palette.primary.copy(alpha = 0.35f), RoundedCornerShape(8.dp))
                    .padding(9.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = "Зачем нужны подписки и как ими пользоваться:",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.primarySoftText
                )
                Text(
                    text = "• Вставьте HTTPS-ссылку подписки от вашего VPN-провайдера (Clash/Mihomo YAML или Base64 со списком vless://, hy2://, trojan://, ss://, wg://) через «+ URL».\n" +
                        "• Приложение скачает узлы, добавит их в config.yaml и создаст отдельную группу «Sub-Имя» — её можно сразу выбрать на вкладке Главная или назначить в правилах (rules).\n" +
                        "• Когда провайдер обновит серверы или ключи, нажмите «↻» — список обновится автоматически без ручного копирования, а если сервер передаёт заголовок subscription-userinfo, здесь покажется остаток трафика и срок действия.",
                    fontSize = 10.5.sp,
                    color = palette.textSecondary,
                    lineHeight = 14.sp
                )
            }
        }

        if (subscriptions.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                subscriptions.forEach { sub ->
                    val isBusy = subBusyId == sub.id
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(palette.editorBg, RoundedCornerShape(8.dp))
                            .border(1.dp, palette.border.copy(alpha = 0.7f), RoundedCornerShape(8.dp))
                            .padding(9.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = sub.name,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = palette.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "Узлов: ${sub.proxyCount} · группа ${SubscriptionManager.groupNameForSubscription(sub)} · ${SubscriptionManager.formatUpdated(sub.lastUpdatedMs)}",
                                    fontSize = 10.sp,
                                    fontFamily = FontFamily.Monospace,
                                    color = palette.textMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .size(28.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(palette.surface)
                                    .border(1.dp, palette.border, RoundedCornerShape(6.dp))
                                    .clickable(enabled = subBusyId == null) {
                                        scope.launch {
                                            subBusyId = sub.id
                                            val res = SubscriptionManager.fetchAndApplySubscription(sub, proxiesYaml, rulesYaml)
                                            subBusyId = null
                                            res.onSuccess { applied ->
                                                val nextList = subscriptions.map { if (it.id == sub.id) applied.subscription else it }
                                                subscriptions = nextList
                                                SubscriptionManager.saveSubscriptions(context, nextList)
                                                onApplySubscriptionYaml(
                                                    applied.updatedProxiesYaml,
                                                    applied.updatedRulesYaml,
                                                    "Подписка ${sub.name}: ${applied.subscription.proxyCount} узлов"
                                                )
                                                subStatusMsg = "Обновлена «${sub.name}»: ${applied.subscription.proxyCount} узлов"
                                            }.onFailure { err ->
                                                val errText = err.message ?: "Ошибка загрузки"
                                                val nextList = subscriptions.map { if (it.id == sub.id) it.copy(lastError = errText) else it }
                                                subscriptions = nextList
                                                SubscriptionManager.saveSubscriptions(context, nextList)
                                                subStatusMsg = "Ошибка «${sub.name}»: $errText"
                                            }
                                        }
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(if (isBusy) "…" else "↻", fontSize = 13.sp, color = palette.primary)
                            }
                            Box(
                                modifier = Modifier
                                    .size(28.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(palette.surface)
                                    .border(1.dp, palette.border, RoundedCornerShape(6.dp))
                                    .clickable(enabled = subBusyId == null) {
                                        val (nextP, nextR) = SubscriptionManager.removeSubscriptionFromYaml(sub, proxiesYaml, rulesYaml)
                                        val nextList = subscriptions.filterNot { it.id == sub.id }
                                        subscriptions = nextList
                                        SubscriptionManager.saveSubscriptions(context, nextList)
                                        onApplySubscriptionYaml(nextP, nextR, "Удалена подписка: ${sub.name}")
                                        subStatusMsg = "Подписка «${sub.name}» удалена"
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Text("✕", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = palette.danger)
                            }
                        }

                        if (sub.totalBytes > 0L) {
                            val frac = (sub.usedBytes.toFloat() / sub.totalBytes.toFloat()).coerceIn(0f, 1f)
                            val quotaLow = SubscriptionManager.isQuotaLow(sub.usedBytes, sub.totalBytes)
                            LinearProgressIndicator(
                                progress = { frac },
                                color = if (quotaLow) palette.danger else palette.primary,
                                trackColor = palette.divider,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(4.dp)
                                    .clip(RoundedCornerShape(2.dp))
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "${SubscriptionManager.formatBytesShort(sub.usedBytes)} / ${SubscriptionManager.formatBytesShort(sub.totalBytes)}" +
                                        if (quotaLow) " · ⚠ лимит" else "",
                                    fontSize = 10.sp,
                                    fontFamily = FontFamily.Monospace,
                                    color = if (quotaLow) palette.danger else palette.textSecondary
                                )
                                val exp = SubscriptionManager.formatExpireDate(sub.expireEpochSec)
                                if (exp.isNotEmpty()) {
                                    val expired = SubscriptionManager.isExpired(sub.expireEpochSec)
                                    val soon = SubscriptionManager.isExpiringSoon(sub.expireEpochSec)
                                    Text(
                                        text = when {
                                            expired -> "истекла $exp"
                                            soon -> "⚠ до $exp"
                                            else -> "до $exp"
                                        },
                                        fontSize = 10.sp,
                                        color = if (expired || soon) palette.danger else palette.textMuted
                                    )
                                }
                            }
                        } else {
                            val exp = SubscriptionManager.formatExpireDate(sub.expireEpochSec)
                            if (exp.isNotEmpty()) {
                                val expired = SubscriptionManager.isExpired(sub.expireEpochSec)
                                val soon = SubscriptionManager.isExpiringSoon(sub.expireEpochSec)
                                Text(
                                    text = when {
                                        expired -> "Срок подписки истёк ($exp)"
                                        soon -> "⚠ Подписка истекает $exp"
                                        else -> "Активна до $exp"
                                    },
                                    fontSize = 10.sp,
                                    color = if (expired || soon) palette.danger else palette.textMuted
                                )
                            }
                        }
                        if (sub.lastError.isNotBlank()) {
                            Text("⚠ ${sub.lastError}", fontSize = 10.sp, color = palette.danger)
                        }
                    }
                }
            }
        }

        // Компактное расписание автообновления подписок
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(palette.editorBg, RoundedCornerShape(8.dp))
                .border(1.dp, palette.border.copy(alpha = 0.7f), RoundedCornerShape(8.dp))
                .padding(horizontal = 9.dp, vertical = 7.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Автообновление подписок",
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.textPrimary
                )
                Text(
                    text = if (state.subsAutoUpdateHours > 0) "каждые ${state.subsAutoUpdateHours} ч" else "вручную",
                    fontSize = 10.sp,
                    color = palette.textMuted
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                listOf(0 to "Выкл", 12 to "12 ч", 24 to "24 ч", 72 to "72 ч").forEach { (hours, label) ->
                    val selected = state.subsAutoUpdateHours == hours
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(7.dp))
                            .background(if (selected) palette.primary else palette.surface)
                            .border(1.dp, if (selected) palette.primary else palette.border, RoundedCornerShape(7.dp))
                            .clickable { CoreState.setSubsAutoUpdateHours(context, hours) }
                            .padding(vertical = 5.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = label,
                            fontSize = 10.5.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            color = if (selected) Color.White else palette.textPrimary
                        )
                    }
                }
            }
        }

        if (subStatusMsg.isNotBlank()) {
            Text(subStatusMsg, fontSize = 11.sp, color = palette.primarySoftText)
        }
    }

    // Карточка «GeoIP / GeoSite базы»
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(palette.surface, RoundedCornerShape(12.dp))
            .border(1.dp, palette.border, RoundedCornerShape(12.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "Базы GeoIP и GeoSite",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.textPrimary
                    )
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (showGeoHelp) palette.primary else palette.editorBg)
                            .border(1.dp, if (showGeoHelp) palette.primary else palette.border, RoundedCornerShape(10.dp))
                            .clickable { showGeoHelp = !showGeoHelp }
                            .padding(horizontal = 7.dp, vertical = 2.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (showGeoHelp) "? Скрыть ▴" else "? Подсказка ▾",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (showGeoHelp) Color.White else palette.primary
                        )
                    }
                }
                Text(
                    text = "Словари стран и сервисов для правил GEOIP / GEOSITE",
                    fontSize = 11.sp,
                    color = palette.textMuted
                )
            }
            Button(
                enabled = !geoUpdating,
                onClick = {
                    scope.launch {
                        geoUpdating = true
                        geoStatusMsg = "Загрузка Geo-баз..."
                        val res = SubscriptionManager.downloadGeoFiles(context.filesDir) { msg ->
                            geoStatusMsg = msg
                        }
                        geoUpdating = false
                        geoFiles = SubscriptionManager.getGeoFilesStatus(context.filesDir)
                        geoStatusMsg = res.fold(
                            onSuccess = {
                                CoreState.setGeoLastUpdatedMs(context, System.currentTimeMillis())
                                "Загружено файлов: $it (применится при перезапуске VPN)"
                            },
                            onFailure = { "Ошибка загрузки: ${it.message}" }
                        )
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = palette.primary, contentColor = Color.White),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                modifier = Modifier.height(34.dp)
            ) {
                Text(if (geoUpdating) "Загрузка..." else "Обновить", fontSize = 11.sp, color = Color.White)
            }
        }

        if (showGeoHelp) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(palette.primarySoftBg, RoundedCornerShape(8.dp))
                    .border(1.dp, palette.primary.copy(alpha = 0.35f), RoundedCornerShape(8.dp))
                    .padding(9.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = "Зачем нужны Geo-базы и в чём разница GEOSITE / GEOIP:",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.primarySoftText
                )
                Text(
                    text = "• GEOSITE (geosite.dat) — готовые списки доменов сервисов и категорий. Одно правило GEOSITE,youtube заменяет сотни доменов YouTube, googlevideo и CDN.\n" +
                        "• GEOIP (geoip.metadb / country.mmdb) — определяет страну или сеть по IP-адресу. Например, GEOIP,RU,DIRECT пустит все российские IP напрямую, а GEOIP,PRIVATE,DIRECT не тронет локальную сеть.\n" +
                        "• Опция no-resolve для GEOIP пропускает DNS-запрос для доменных подключений и ускоряет работу.\n" +
                        "• Нажмите «Обновить» (достаточно раз в месяц), перезапустите VPN и соберите готовое правило в конструкторе ниже.",
                    fontSize = 10.5.sp,
                    color = palette.textSecondary,
                    lineHeight = 14.sp
                )
            }
        }

        // Автообновление Geo-баз (периодичность)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(palette.editorBg, RoundedCornerShape(8.dp))
                .border(1.dp, palette.border, RoundedCornerShape(8.dp))
                .padding(horizontal = 9.dp, vertical = 7.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Автообновление Geo-баз",
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.textPrimary
                )
                Text(
                    text = if (state.geoLastUpdatedMs > 0L) {
                        "Обновл.: ${SubscriptionManager.formatUpdated(state.geoLastUpdatedMs)}"
                    } else {
                        "Ещё не обновлялось"
                    },
                    fontSize = 10.sp,
                    color = palette.textMuted
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                listOf(0 to "Выкл", 3 to "3 дн.", 7 to "7 дн.", 30 to "30 дн.").forEach { (days, label) ->
                    val selected = state.geoAutoUpdateDays == days
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(7.dp))
                            .background(if (selected) palette.primary else palette.surface)
                            .border(1.dp, if (selected) palette.primary else palette.border, RoundedCornerShape(7.dp))
                            .clickable { CoreState.setGeoAutoUpdateDays(context, days) }
                            .padding(vertical = 6.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = label,
                            fontSize = 10.5.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            color = if (selected) Color.White else palette.textPrimary
                        )
                    }
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            geoFiles.forEach { gf ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(palette.editorBg, RoundedCornerShape(6.dp))
                        .padding(horizontal = 8.dp, vertical = 5.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = gf.fileName,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        color = palette.textPrimary
                    )
                    Text(
                        text = if (gf.exists) {
                            "${SubscriptionManager.formatBytesShort(gf.sizeBytes)} · ${SubscriptionManager.formatUpdated(gf.lastModifiedMs)}"
                        } else {
                            "Не загружен"
                        },
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        color = if (gf.exists) palette.success else palette.textMuted
                    )
                }
            }
        }

        if (geoStatusMsg.isNotBlank()) {
            Text(geoStatusMsg, fontSize = 11.sp, color = palette.primarySoftText)
        }

        // Интерактивный конструктор Geo-правил (GEOSITE / GEOIP)
        val geoProxyColors = LocalProxyColors.current
        val geoTargets = remember(proxiesYaml, rulesYaml) {
            val groupNames = ProxyLinkParser.extractProxyGroupsDetailed(rulesYaml).map { it.name }
            val proxyNames = ProxyLinkParser.extractProxiesFromYaml(proxiesYaml).map { it.name }
            (groupNames + proxyNames + listOf("DIRECT", "REJECT")).distinct()
        }
        val geositePresets = remember {
            listOf(
                "youtube" to "YouTube + CDN",
                "google" to "Google",
                "openai" to "ChatGPT",
                "telegram" to "Telegram",
                "discord" to "Discord",
                "instagram" to "Instagram",
                "twitter" to "X / Twitter",
                "category-ads-all" to "Реклама",
                "ru" to "Сайты РФ",
                "cn" to "Сайты CN"
            )
        }
        val geoipPresets = remember {
            listOf(
                "RU" to "Россия",
                "PRIVATE" to "Локальная сеть",
                "US" to "США",
                "DE" to "Германия",
                "NL" to "Нидерланды",
                "TELEGRAM" to "IP Telegram",
                "GOOGLE" to "IP Google"
            )
        }
        var geoRuleType by remember { mutableStateOf("GEOSITE") }
        var geoTagInput by remember { mutableStateOf("youtube") }
        var geoNoResolve by remember { mutableStateOf(false) }
        var geoSelectedTarget by remember(geoTargets) {
            mutableStateOf(
                geoTargets.firstOrNull { !it.equals("DIRECT", true) && !it.equals("REJECT", true) }
                    ?: geoTargets.firstOrNull()
                    ?: "DIRECT"
            )
        }
        var geoBuilderFeedback by remember { mutableStateOf("") }
        var geoBuilderFeedbackIsError by remember { mutableStateOf(false) }

        val currentGeoPresets = if (geoRuleType == "GEOSITE") geositePresets else geoipPresets
        val cleanGeoTag = geoTagInput.trim().let { if (geoRuleType == "GEOIP") it.uppercase(Locale.US) else it.lowercase(Locale.US) }
        val effectiveTag = cleanGeoTag.ifBlank { if (geoRuleType == "GEOSITE") "youtube" else "RU" }
        val noResolveSuffix = if (geoRuleType == "GEOIP" && geoNoResolve) ",no-resolve" else ""
        val previewGeoRule = "- $geoRuleType,$effectiveTag,$geoSelectedTarget$noResolveSuffix"
        val presetHumanHint = currentGeoPresets.firstOrNull { it.first.equals(effectiveTag, ignoreCase = true) }?.second
        val targetHumanText = when (geoSelectedTarget.uppercase(Locale.US)) {
            "DIRECT" -> "пойдут напрямую (DIRECT)"
            "REJECT" -> "будут заблокированы (REJECT)"
            else -> "пойдут через «$geoSelectedTarget»"
        }
        val previewExplanation = if (geoRuleType == "GEOSITE") {
            val what = if (presetHumanHint != null) "категории «$effectiveTag» ($presetHumanHint)" else "категории «$effectiveTag»"
            "Все домены $what $targetHumanText."
        } else {
            val what = if (presetHumanHint != null) "«$effectiveTag» ($presetHumanHint)" else "«$effectiveTag»"
            val nr = if (geoNoResolve) " (без DNS-резолва)" else ""
            "Все IP-адреса $what$nr $targetHumanText."
        }

        HorizontalDivider(color = palette.divider)

        var showGeoBuilderAdvanced by rememberUiPersistedBool(UiPersistPrefs.KEY_SETTINGS_GEO_ADVANCED_EXPANDED, false)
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
                    .clickable { showGeoBuilderAdvanced = !showGeoBuilderAdvanced }
                    .padding(vertical = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    MwVectorIcon(
                        kind = "sliders",
                        color = if (showGeoBuilderAdvanced) palette.primary else palette.textSecondary,
                        size = 12.dp
                    )
                    Text(
                        text = "Расширенные · Конструктор Geo-правил (GEOSITE / GEOIP)",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    text = if (showGeoBuilderAdvanced) "▲" else "▼",
                    fontSize = 11.sp,
                    color = palette.textMuted
                )
            }

            if (showGeoBuilderAdvanced) {
            // Переключатель GEOSITE / GEOIP
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf(
                    "GEOSITE" to "GEOSITE (сервисы)",
                    "GEOIP" to "GEOIP (страны/IP)"
                ).forEach { (typeKey, typeLabel) ->
                    val active = geoRuleType == typeKey
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (active) palette.primary else palette.surface)
                            .border(1.dp, if (active) palette.primary else palette.border, RoundedCornerShape(6.dp))
                            .clickable {
                                if (geoRuleType != typeKey) {
                                    geoRuleType = typeKey
                                    geoTagInput = if (typeKey == "GEOSITE") "youtube" else "RU"
                                    if (typeKey == "GEOIP") geoSelectedTarget = "DIRECT"
                                    geoBuilderFeedback = ""
                                }
                            }
                            .padding(horizontal = 6.dp, vertical = 7.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = typeLabel,
                            fontSize = 11.sp,
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                            color = if (active) palette.primaryContent else palette.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            Text(
                text = if (geoRuleType == "GEOSITE") "1. Сервис / категория доменов:" else "1. Страна / IP-сеть:",
                fontSize = 10.5.sp,
                fontWeight = FontWeight.Medium,
                color = palette.textSecondary
            )

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                currentGeoPresets.forEach { (code, caption) ->
                    val isSel = cleanGeoTag.equals(code, ignoreCase = true)
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (isSel) palette.primarySoftBg else palette.surface)
                            .border(1.dp, if (isSel) palette.primary else palette.border, RoundedCornerShape(6.dp))
                            .clickable {
                                geoTagInput = code
                                if (code == "category-ads-all") geoSelectedTarget = "REJECT"
                                else if (code == "RU" || code == "PRIVATE" || code == "ru") geoSelectedTarget = "DIRECT"
                                geoBuilderFeedback = ""
                            }
                            .padding(horizontal = 7.dp, vertical = 4.dp)
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = code,
                                fontSize = 10.5.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                color = if (isSel) palette.primary else palette.textPrimary
                            )
                            Text(
                                text = caption,
                                fontSize = 9.5.sp,
                                color = palette.textMuted
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = geoTagInput,
                    onValueChange = {
                        geoTagInput = it.filter { ch -> ch.isLetterOrDigit() || ch == '-' || ch == '_' || ch == '@' || ch == '!' }
                        geoBuilderFeedback = ""
                    },
                    singleLine = true,
                    label = { Text(if (geoRuleType == "GEOSITE") "Категория GEOSITE" else "Код GEOIP", fontSize = 10.sp) },
                    textStyle = TextStyle(fontSize = 12.sp, fontFamily = FontFamily.Monospace, color = palette.textPrimary),
                    modifier = Modifier.weight(1f)
                )
                if (geoRuleType == "GEOIP") {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable { geoNoResolve = !geoNoResolve }
                    ) {
                        Checkbox(
                            checked = geoNoResolve,
                            onCheckedChange = { geoNoResolve = it },
                            colors = CheckboxDefaults.colors(checkedColor = palette.primary)
                        )
                        Text("no-resolve", fontSize = 10.sp, fontFamily = FontFamily.Monospace, color = palette.textPrimary)
                    }
                }
            }

            Text(
                text = "2. Куда направить трафик:",
                fontSize = 10.5.sp,
                fontWeight = FontWeight.Medium,
                color = palette.textSecondary
            )

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                geoTargets.forEach { targetName ->
                    val isSel = geoSelectedTarget == targetName
                    val tColor = ProxyColorPalette.colorFor(targetName, geoProxyColors, palette.isDark)
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (isSel) tColor.copy(alpha = 0.22f) else palette.surface)
                            .border(if (isSel) 1.5.dp else 1.dp, if (isSel) tColor else palette.border, RoundedCornerShape(6.dp))
                            .clickable {
                                geoSelectedTarget = targetName
                                geoBuilderFeedback = ""
                            }
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = when (targetName) {
                                "DIRECT" -> "DIRECT (напрямую)"
                                "REJECT" -> "REJECT (блок)"
                                else -> targetName
                            },
                            fontSize = 10.5.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium,
                            color = tColor
                        )
                    }
                }
            }

            // Предпросмотр собранного правила + понятное описание
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(palette.surface, RoundedCornerShape(8.dp))
                    .border(1.dp, palette.primary.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
                    .padding(horizontal = 9.dp, vertical = 7.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = previewGeoRule,
                    fontSize = 11.5.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    color = palette.primary
                )
                Text(
                    text = previewExplanation,
                    fontSize = 10.5.sp,
                    color = palette.textSecondary
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                OutlinedButton(
                    enabled = cleanGeoTag.isNotBlank(),
                    onClick = {
                        onCopyText("Geo-правило", previewGeoRule)
                        geoBuilderFeedbackIsError = false
                        geoBuilderFeedback = "Скопировано: $previewGeoRule"
                    },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                    modifier = Modifier.weight(1f).height(34.dp)
                ) {
                    Text("Скопировать", fontSize = 11.sp, color = palette.textPrimary)
                }
                Button(
                    enabled = cleanGeoTag.isNotBlank(),
                    onClick = {
                        val normTarget = previewGeoRule.removePrefix("-").trim()
                        val exists = rulesYaml.lineSequence().any { ln ->
                            val tr = ln.trim()
                            tr.startsWith("-") && tr.removePrefix("-").trim().equals(normTarget, ignoreCase = true)
                        }
                        if (exists) {
                            geoBuilderFeedbackIsError = true
                            geoBuilderFeedback = "Такое правило уже есть в rules:"
                        } else {
                            val rawLines = rulesYaml.replace("\r\n", "\n").split("\n").toMutableList()
                            var rulesIdx = -1
                            var matchIdx = -1
                            var inRules = false
                            for (i in rawLines.indices) {
                                val line = rawLines[i]
                                val t = line.trim()
                                if (line.isNotEmpty() && line[0] != ' ' && line[0] != '\t' && !t.startsWith("#") && t.contains(":")) {
                                    inRules = t.startsWith("rules:")
                                    if (inRules) rulesIdx = i
                                    continue
                                }
                                if (inRules && t.startsWith("-") && t.removePrefix("-").trim().substringBefore(",").trim().equals("MATCH", true)) {
                                    matchIdx = i
                                }
                            }
                            val inserted = "  $previewGeoRule"
                            when {
                                matchIdx >= 0 -> rawLines.add(matchIdx, inserted)
                                rulesIdx >= 0 -> rawLines.add(rulesIdx + 1, inserted)
                                else -> {
                                    rawLines.add("rules:")
                                    rawLines.add(inserted)
                                    rawLines.add("  - MATCH,DIRECT")
                                }
                            }
                            onApplySubscriptionYaml(
                                proxiesYaml,
                                rawLines.joinToString("\n"),
                                "Geo-правило: $geoRuleType,$effectiveTag → $geoSelectedTarget"
                            )
                            geoBuilderFeedbackIsError = false
                            geoBuilderFeedback = "Правило вставлено в rules: перед MATCH"
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = palette.primary, contentColor = Color.White),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                    modifier = Modifier.weight(1.2f).height(34.dp)
                ) {
                    Text("+ Вставить в конфиг", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
                }
            }

            if (geoBuilderFeedback.isNotBlank()) {
                Text(
                    text = geoBuilderFeedback,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = if (geoBuilderFeedbackIsError) palette.warning else palette.success
                )
            }
            }
        }
    }

    // Модалка добавления подписки
    if (showAddSubModal) {
        CompactModalDialog(
            title = "Добавить подписку (URL)",
            palette = palette,
            onDismiss = { showAddSubModal = false },
            footer = {
                TextButton(onClick = { showAddSubModal = false }) { Text("Отмена") }
                Button(
                    enabled = newSubUrl.trim().startsWith("http", ignoreCase = true),
                    colors = ButtonDefaults.buttonColors(containerColor = palette.primary, contentColor = Color.White),
                    onClick = {
                        val url = newSubUrl.trim()
                        val name = newSubName.trim().ifEmpty {
                            runCatching { java.net.URL(url).host.removePrefix("www.") }.getOrDefault("Подписка")
                        }
                        val created = ProxySubscription(
                            id = UUID.randomUUID().toString().take(8),
                            name = name,
                            url = url
                        )
                        val updatedList = subscriptions + created
                        subscriptions = updatedList
                        SubscriptionManager.saveSubscriptions(context, updatedList)
                        showAddSubModal = false
                        // Сразу загружаем узлы подписки
                        scope.launch {
                            subBusyId = created.id
                            val res = SubscriptionManager.fetchAndApplySubscription(created, proxiesYaml, rulesYaml)
                            subBusyId = null
                            res.onSuccess { applied ->
                                val nextList = subscriptions.map { if (it.id == created.id) applied.subscription else it }
                                subscriptions = nextList
                                SubscriptionManager.saveSubscriptions(context, nextList)
                                onApplySubscriptionYaml(
                                    applied.updatedProxiesYaml,
                                    applied.updatedRulesYaml,
                                    "Подписка ${created.name}: ${applied.subscription.proxyCount} узлов"
                                )
                                subStatusMsg = "Подписка «${created.name}» добавлена (${applied.subscription.proxyCount} узлов)"
                            }.onFailure { err ->
                                val errText = err.message ?: "Ошибка загрузки"
                                val nextList = subscriptions.map { if (it.id == created.id) it.copy(lastError = errText) else it }
                                subscriptions = nextList
                                SubscriptionManager.saveSubscriptions(context, nextList)
                                subStatusMsg = "Ошибка «${created.name}»: $errText"
                            }
                        }
                    }
                ) {
                    Text("Добавить и загрузить", color = Color.White)
                }
            }
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = newSubName,
                    onValueChange = { newSubName = it },
                    singleLine = true,
                    label = { Text("Название (опционально)", fontSize = 11.sp) },
                    placeholder = { Text("Например: Мой провайдер", fontSize = 11.sp) },
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = newSubUrl,
                    onValueChange = { newSubUrl = it },
                    singleLine = false,
                    minLines = 2,
                    maxLines = 4,
                    label = { Text("URL подписки (https://...)", fontSize = 11.sp) },
                    placeholder = { Text("https://example.com/sub/...", fontSize = 11.sp) },
                    textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 11.sp, color = palette.textPrimary),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@Composable
private fun SettingsSystemAndThemeSubTab(
    palette: MwPalette,
    state: CoreUiState,
    updateInfo: ReleaseUpdateInfo?,
    updateStatus: String,
    checkingUpdate: Boolean,
    downloadingUpdate: Boolean,
    downloadProgress: Int,
    downloadProgressText: String,
    downloadedApk: File?,
    releaseNotesExpanded: Boolean,
    onToggleReleaseNotesExpanded: () -> Unit,
    onShowFullReleaseNotes: () -> Unit,
    onCopyText: (String, String) -> Unit,
    onRunUpdateCheck: () -> Unit,
    onDownloadOrInstall: () -> Unit
) {
    val context = LocalContext.current
    // Подвкладка «Система, Поведение VPN, Тема и Обновления»
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(palette.surface, RoundedCornerShape(12.dp))
            .border(1.dp, palette.border, RoundedCornerShape(12.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = "Поведение VPN и автозапуск",
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            color = palette.textPrimary
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Обход локальной сети (LAN / SMB)", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = palette.textPrimary)
                Text("192.168.0.0/16, 10.0.0.0/8, 172.16.0.0/12 и mDNS идут напрямую", fontSize = 10.sp, color = palette.textMuted)
            }
            Switch(
                checked = state.lanBypassEnabled,
                onCheckedChange = { enabled ->
                    CoreState.setLanBypassEnabled(context, enabled)
                    if (state.running) CoreState.setConfigNeedsRestart(true)
                }
            )
        }

        HorizontalDivider(color = palette.divider)

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Перехват IPv6 (защита от утечек и задержек)", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = palette.textPrimary)
                Text("При ipv6: false перехватывает глобальный IPv6 в TUN для мгновенного перехода на IPv4 без зависаний", fontSize = 10.sp, color = palette.textMuted)
            }
            Switch(
                checked = state.ipv6InterceptEnabled,
                onCheckedChange = { enabled ->
                    val prevIpv6 = state.ipv6InterceptEnabled
                    if (prevIpv6 != enabled) {
                        CoreState.setIpv6InterceptEnabled(context, enabled)
                        if (state.running) {
                            val parts = ConfigHistoryManager.loadOrMigrate(context.filesDir).parts
                            val sync = ProfileStore.loadSyncConfig(context)
                            val profName = ProfileStore.loadCollection(context)
                                ?.profiles
                                ?.firstOrNull { it.id == sync.activeProfileId }
                                ?.name
                                .orEmpty()
                            CoreState.recordPendingChange(
                                context = context,
                                requiresRestart = true,
                                beforeParts = parts,
                                profileId = sync.activeProfileId,
                                profileName = profName.ifBlank { "Основной" },
                                summary = "Перехват IPv6: " + if (enabled) "Вкл" else "Выкл",
                                beforeIpv6Intercept = prevIpv6,
                                currentParts = parts
                            )
                        }
                    }
                }
            )
        }

        HorizontalDivider(color = palette.divider)

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Автозапуск при открытии приложения", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = palette.textPrimary)
                Text("Поднимать VPN автоматически при входе в mwExtendedRoutes", fontSize = 10.sp, color = palette.textMuted)
            }
            Switch(
                checked = state.autoStartOnOpen,
                onCheckedChange = { CoreState.setAutoStartOnOpen(context, it) }
            )
        }

        HorizontalDivider(color = palette.divider)

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Автозапуск при загрузке Android", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = palette.textPrimary)
                Text("BootReceiver: поднимать VPN после перезагрузки телефона", fontSize = 10.sp, color = palette.textMuted)
            }
            Switch(
                checked = state.autoStartOnBoot,
                onCheckedChange = { CoreState.setAutoStartOnBoot(context, it) }
            )
        }
    }

    DashboardThemeAndUpdateSection(
        state = state,
        palette = palette,
        updateInfo = updateInfo,
        updateStatus = updateStatus,
        checkingUpdate = checkingUpdate,
        downloadingUpdate = downloadingUpdate,
        downloadProgress = downloadProgress,
        downloadProgressText = downloadProgressText,
        downloadedApk = downloadedApk,
        releaseNotesExpanded = releaseNotesExpanded,
        onToggleReleaseNotesExpanded = onToggleReleaseNotesExpanded,
        onSetThemeMode = { mode -> CoreState.setThemeMode(context, mode) },
        onSetAccentColorHex = { hex -> CoreState.setAccentColorHex(context, hex) },
        onSetAccentColorHex2 = { hex -> CoreState.setAccentColorHex2(context, hex) },
        onSetAccentGradientEnabled = { enabled -> CoreState.setAccentGradientEnabled(context, enabled) },
        onSetAccentButtonsStrength = { pct -> CoreState.setAccentButtonsStrength(context, pct) },
        onSetAccentSurfacesStrength = { pct -> CoreState.setAccentSurfacesStrength(context, pct) },
        onSetUiScalePercent = { pct -> CoreState.setUiScalePercent(context, pct) },
        onSetAutoCheckUpdates = { enabled -> CoreState.setAutoCheckUpdates(context, enabled) },
        onShowFullReleaseNotes = onShowFullReleaseNotes,
        onOpenUrl = { directUrl ->
            runCatching { UpdateManager.openUrlInBrowser(context, directUrl) }
        },
        onCopyUrl = { directUrl -> onCopyText("Ссылка Releases", directUrl) },
        onRunUpdateCheck = onRunUpdateCheck,
        onDownloadOrInstall = onDownloadOrInstall
    )
}

internal fun openLocalFileInDefaultApp(context: Context, file: File, mimeType: String): Result<Unit> = runCatching {
    if (!file.exists()) error("Файл не найден: ${file.name}")
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    launchViewUriIntent(context, uri, mimeType, file.name)
}

internal fun openContentUriInDefaultApp(context: Context, uriString: String, mimeType: String): Result<Unit> = runCatching {
    val clean = uriString.trim()
    if (clean.isEmpty()) error("Путь к файлу не задан")
    val uri = Uri.parse(clean)
    launchViewUriIntent(context, uri, mimeType, "Файл конфигурации")
}

private fun launchViewUriIntent(context: Context, uri: Uri, mimeType: String, title: String) {
    val candidates = listOf(mimeType, "text/plain", "*/*").distinct()
    var lastErr: Throwable? = null
    for (mime in candidates) {
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mime)
            addFlags(
                Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                    Intent.FLAG_ACTIVITY_NEW_TASK
            )
        }
        val launched = runCatching {
            context.startActivity(Intent.createChooser(intent, title).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        }.onFailure { lastErr = it }.getOrDefault(false)
        if (launched) return
    }
    throw (lastErr ?: IllegalStateException("Нет приложения для открытия файла"))
}

@Composable
private fun ProfilesFeatureToggleCard(
    enabled: Boolean,
    deviceName: String,
    palette: MwPalette,
    onToggle: (Boolean) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(palette.surface, RoundedCornerShape(12.dp))
            .border(1.dp, if (enabled) palette.primary.copy(alpha = 0.55f) else palette.border, RoundedCornerShape(12.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Профили и локальные правила устройств",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.textPrimary
                )
                Text(
                    text = if (enabled) {
                        "Включены: каждое устройство может переопределять правила, прокси и режим поверх общего конфига."
                    } else {
                        "Выключено по умолчанию: используется единый конфиг. Имя «$deviceName» фиксируется только в истории версий."
                    },
                    fontSize = 10.5.sp,
                    color = palette.textSecondary
                )
            }
            Switch(
                checked = enabled,
                onCheckedChange = onToggle
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProfileOverridesEditorCard(
    profiles: List<AppProfile>,
    activeProfileId: String,
    proxiesYaml: String,
    palette: MwPalette,
    onSaveOverrides: (
        profileId: String,
        overrideRulesYaml: String,
        overrideProxiesYaml: String,
        routingModeOverride: String,
        dnsModeOverride: String,
        globalProxyOverride: String,
        wdttLinkOverride: String
    ) -> Unit
) {
    var selectedProfileId by remember(activeProfileId, profiles.size) {
        mutableStateOf(
            profiles.firstOrNull { it.id == activeProfileId }?.id
                ?: profiles.firstOrNull()?.id.orEmpty()
        )
    }
    val profile = profiles.firstOrNull { it.id == selectedProfileId }
        ?: profiles.firstOrNull { it.id == activeProfileId }
        ?: profiles.firstOrNull()
        ?: return

    var rulesInput by remember(profile.id, profile.overrideRulesYaml) { mutableStateOf(profile.overrideRulesYaml) }
    var proxiesOverrideInput by remember(profile.id, profile.overrideProxiesYaml) { mutableStateOf(profile.overrideProxiesYaml) }
    var modeOverride by remember(profile.id, profile.routingModeOverride) { mutableStateOf(profile.routingModeOverride) }
    var dnsOverride by remember(profile.id, profile.dnsModeOverride) { mutableStateOf(profile.dnsModeOverride) }
    var proxyOverride by remember(profile.id, profile.globalProxyOverride) { mutableStateOf(profile.globalProxyOverride) }
    val context = LocalContext.current
    var wdttLinkOverride by remember(profile.id, profile.wdttLinkOverride) { mutableStateOf(profile.wdttLinkOverride) }

    val rulesCount = remember(rulesInput) {
        ru.mwar.extendedroutes.data.ProxyLinkParser.countProfileOverrideRules(rulesInput)
    }
    val proxiesCount = remember(proxiesOverrideInput) {
        ru.mwar.extendedroutes.data.ProxyLinkParser.countProfileProxyOverrides(proxiesOverrideInput)
    }
    val hasChanges = rulesInput.trimEnd() != profile.overrideRulesYaml.trimEnd() ||
        proxiesOverrideInput.trimEnd() != profile.overrideProxiesYaml.trimEnd() ||
        modeOverride.trim() != profile.routingModeOverride.trim() ||
        dnsOverride.trim() != profile.dnsModeOverride.trim() ||
        proxyOverride.trim() != profile.globalProxyOverride.trim() ||
        wdttLinkOverride.trim() != profile.wdttLinkOverride.trim()

    val firstProxyName = remember(proxiesYaml) {
        ru.mwar.extendedroutes.data.ProxyLinkParser.extractProxiesFromYaml(proxiesYaml)
            .firstOrNull { it.enabled }?.name ?: "Proxy-Name"
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(palette.surface, RoundedCornerShape(12.dp))
            .border(1.dp, if (rulesCount > 0 || proxiesCount > 0 || modeOverride.isNotBlank() || dnsOverride.isNotBlank() || proxyOverride.isNotBlank() || wdttLinkOverride.isNotBlank()) palette.primary.copy(alpha = 0.55f) else palette.border, RoundedCornerShape(12.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Переопределения профиля «${profile.name}»",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.textPrimary
                )
                Text(
                    text = "Не меняют единый базовый YAML и действуют только когда выбран этот профиль. Синхронизируются между устройствами в общем JSON.",
                    fontSize = 10.sp,
                    color = palette.textMuted
                )
            }
            if (rulesCount > 0 || proxiesCount > 0) {
                Text(
                    text = listOfNotNull(
                        if (rulesCount > 0) "$rulesCount прав." else null,
                        if (proxiesCount > 0) "$proxiesCount прокси" else null
                    ).joinToString(" · "),
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    color = palette.primary,
                    modifier = Modifier
                        .background(palette.primarySoftBg, RoundedCornerShape(6.dp))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }
        }

        if (profiles.size > 1) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                profiles.forEach { p ->
                    val sel = p.id == profile.id
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (sel) palette.primary else palette.editorBg)
                            .border(1.dp, if (sel) palette.primary else palette.border, RoundedCornerShape(6.dp))
                            .clickable { selectedProfileId = p.id }
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = if (p.id == activeProfileId) "${p.name} ★" else p.name,
                            fontSize = 10.5.sp,
                            fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (sel) Color.White else palette.textPrimary
                        )
                    }
                }
            }
        }

        OutlinedTextField(
            value = rulesInput,
            onValueChange = { rulesInput = it },
            label = { Text("Приоритетные правила профиля (по одному в строке)", fontSize = 10.5.sp) },
            placeholder = {
                Text(
                    "DOMAIN-SUFFIX,example.com,DIRECT\nIP-CIDR,10.0.0.0/8,Proxy-Name,no-resolve",
                    fontSize = 10.5.sp,
                    fontFamily = FontFamily.Monospace
                )
            },
            textStyle = TextStyle(fontSize = 11.5.sp, fontFamily = FontFamily.Monospace, color = palette.textPrimary),
            minLines = 3,
            maxLines = 7,
            modifier = Modifier.fillMaxWidth()
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Переопределения параметров прокси (YAML)", fontSize = 10.5.sp, color = palette.textSecondary)
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(palette.primarySoftBg)
                    .border(1.dp, palette.primary.copy(alpha = 0.45f), RoundedCornerShape(6.dp))
                    .clickable {
                        val snippet = "- name: $firstProxyName\n  server: 1.2.3.4\n  port: 443"
                        proxiesOverrideInput = if (proxiesOverrideInput.isBlank()) snippet else proxiesOverrideInput.trimEnd() + "\n" + snippet
                    }
                    .padding(horizontal = 7.dp, vertical = 3.dp)
            ) {
                Text("+ Шаблон прокси", fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = palette.primary)
            }
        }

        OutlinedTextField(
            value = proxiesOverrideInput,
            onValueChange = { proxiesOverrideInput = it },
            label = { Text("Патчи прокси (по name: меняет поля или добавляет прокси)", fontSize = 10.5.sp) },
            placeholder = {
                Text(
                    "- name: $firstProxyName\n  server: alt.host.com\n  port: 8443",
                    fontSize = 10.5.sp,
                    fontFamily = FontFamily.Monospace
                )
            },
            textStyle = TextStyle(fontSize = 11.5.sp, fontFamily = FontFamily.Monospace, color = palette.textPrimary),
            minLines = 3,
            maxLines = 7,
            modifier = Modifier.fillMaxWidth()
        )

        Text("Переопределение режима работы (для этого профиля)", fontSize = 10.5.sp, color = palette.textSecondary)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            val modeItems = listOf("" to "Как в базе") +
                ru.mwar.extendedroutes.data.RoutingMode.entries.map { it.key to it.label }
            modeItems.forEach { (key, lbl) ->
                val sel = modeOverride.equals(key, ignoreCase = true)
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (sel) palette.primary else palette.editorBg)
                        .border(1.dp, if (sel) palette.primary else palette.border, RoundedCornerShape(6.dp))
                        .clickable { modeOverride = key }
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(lbl, fontSize = 10.5.sp, fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal, color = if (sel) Color.White else palette.textPrimary)
                }
            }
        }

        Text("Переопределение DNS (для этого профиля)", fontSize = 10.5.sp, color = palette.textSecondary)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            listOf("" to "Как в базе", "fake-ip" to "fake-ip", "redir-host" to "redir-host").forEach { (key, lbl) ->
                val sel = dnsOverride.equals(key, ignoreCase = true)
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (sel) palette.primary else palette.editorBg)
                        .border(1.dp, if (sel) palette.primary else palette.border, RoundedCornerShape(6.dp))
                        .clickable { dnsOverride = key }
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(lbl, fontSize = 10.5.sp, fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal, color = if (sel) Color.White else palette.textPrimary)
                }
            }
        }

        OutlinedTextField(
            value = proxyOverride,
            onValueChange = { proxyOverride = it },
            singleLine = true,
            label = { Text("Прокси для «Весь трафик» (пусто = как в базе)", fontSize = 10.5.sp) },
            textStyle = TextStyle(fontSize = 11.5.sp, fontFamily = FontFamily.Monospace, color = palette.textPrimary),
            modifier = Modifier.fillMaxWidth()
        )

        OutlinedTextField(
            value = wdttLinkOverride,
            onValueChange = { wdttLinkOverride = it },
            singleLine = true,
            label = { Text("Своя WDTT-ссылка для профиля (пусто = из общего конфига)", fontSize = 10.5.sp) },
            placeholder = { Text("wdtt://connect?... или tarvis://connect?...", fontSize = 10.5.sp, fontFamily = FontFamily.Monospace) },
            textStyle = TextStyle(fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = palette.textPrimary),
            modifier = Modifier.fillMaxWidth()
        )
        val cleanOvLink = wdttLinkOverride.trim()
        val resolvedOvDevId = remember(cleanOvLink, profile.wdttLastWorkingLink, profile.wdttLastWorkingDeviceId) {
            if (cleanOvLink.isEmpty()) {
                ""
            } else {
                ru.mwar.extendedroutes.service.PwdttPrefs.lookupWorkingDeviceId(context, cleanOvLink)
                    .ifBlank {
                        if (profile.wdttLastWorkingLink.trim() == cleanOvLink) profile.wdttLastWorkingDeviceId.trim() else ""
                    }
            }
        }
        if (cleanOvLink.isNotEmpty() && resolvedOvDevId.isNotEmpty()) {
            Text(
                text = "✓ device_id подтянется автоматически: $resolvedOvDevId",
                fontSize = 9.5.sp,
                fontFamily = FontFamily.Monospace,
                color = palette.success
            )
        }
        if (profile.wdttLastWorkingLink.isNotBlank() && profile.wdttLastWorkingLink.trim() != cleanOvLink) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Сохранена рабочая ссылка профиля",
                    fontSize = 10.sp,
                    color = palette.success,
                    modifier = Modifier.weight(1f)
                )
                OutlinedButton(
                    onClick = { wdttLinkOverride = profile.wdttLastWorkingLink },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    modifier = Modifier.height(28.dp)
                ) {
                    Text("Вернуть рабочую ссылку", fontSize = 10.sp, maxLines = 1, softWrap = false)
                }
            }
        }
        Text(
            text = "⚠ Достаточно указать только ссылку — сохранённый device_id подтянется сам (иначе берётся локальный device_id этого устройства). Для разных устройств рекомендуются отдельные ссылки.",
            fontSize = 10.sp,
            color = palette.warning,
            lineHeight = 13.sp
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                enabled = hasChanges,
                onClick = { onSaveOverrides(profile.id, rulesInput, proxiesOverrideInput, modeOverride, dnsOverride, proxyOverride, wdttLinkOverride) },
                colors = ButtonDefaults.buttonColors(containerColor = palette.primary, contentColor = Color.White),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                modifier = Modifier.weight(1f).height(34.dp)
            ) {
                Text("Сохранить настройки профиля", fontSize = 11.sp, color = Color.White)
            }
            if (rulesInput.isNotBlank() || proxiesOverrideInput.isNotBlank() || modeOverride.isNotBlank() || dnsOverride.isNotBlank() || proxyOverride.isNotBlank() || wdttLinkOverride.isNotBlank()) {
                OutlinedButton(
                    onClick = {
                        rulesInput = ""
                        proxiesOverrideInput = ""
                        modeOverride = ""
                        dnsOverride = ""
                        proxyOverride = ""
                        wdttLinkOverride = ""
                        onSaveOverrides(profile.id, "", "", "", "", "", "")
                    },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                    modifier = Modifier.height(34.dp)
                ) {
                    Text("Сбросить", fontSize = 11.sp, color = palette.textSecondary)
                }
            }
        }
    }
}
