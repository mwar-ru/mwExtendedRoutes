package ru.mwar.extendedroutes

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import ru.mwar.extendedroutes.data.ConfigParts
import ru.mwar.extendedroutes.data.CoreState
import ru.mwar.extendedroutes.data.GeoFileInfo
import ru.mwar.extendedroutes.data.NetworkTrigger
import ru.mwar.extendedroutes.data.ProfileCollection
import ru.mwar.extendedroutes.data.ProfileStore
import ru.mwar.extendedroutes.data.ProxyLinkParser
import ru.mwar.extendedroutes.data.ProxySubscription
import ru.mwar.extendedroutes.data.SubscriptionManager
import ru.mwar.extendedroutes.jni.CoreBridge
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
            .background(palette.surface, RoundedCornerShape(10.dp))
            .border(1.dp, palette.border, RoundedCornerShape(10.dp))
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
                    text = activeProfile?.name ?: "Основной",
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
                        append(" · ⇄")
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
                                    append(p.routingMode.label)
                                    append(" · ")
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
                Text(
                    text = visibleGroups.joinToString(" · ") { "${it.name}: ${it.now.ifEmpty { "—" }}" },
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                    color = palette.textMuted,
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
            HorizontalDivider(color = palette.divider)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                visibleGroups.forEach { grp ->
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
                                color = palette.textPrimary
                            )
                            Text(
                                text = "${grp.type} → ${grp.now.ifEmpty { "—" }}",
                                fontSize = 10.sp,
                                fontFamily = FontFamily.Monospace,
                                color = palette.primary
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
                                        .background(if (selected) palette.primary else palette.editorBg)
                                        .border(
                                            1.dp,
                                            if (selected) palette.primary else palette.border,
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
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                        color = if (selected) Color.White else palette.textPrimary,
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

    // Подписки и Geo-базы
    var subscriptions by remember { mutableStateOf(SubscriptionManager.loadSubscriptions(context)) }
    var showAddSubModal by remember { mutableStateOf(false) }
    var newSubName by remember { mutableStateOf("") }
    var newSubUrl by remember { mutableStateOf("") }
    var subBusyId by remember { mutableStateOf<String?>(null) }
    var subStatusMsg by remember { mutableStateOf("") }

    var geoFiles by remember { mutableStateOf<List<GeoFileInfo>>(emptyList()) }
    var geoUpdating by remember { mutableStateOf(false) }
    var geoStatusMsg by remember { mutableStateOf("") }

    LaunchedEffect(settingsSubTab) {
        if (settingsSubTab == 1) {
            geoFiles = SubscriptionManager.getGeoFilesStatus(context.filesDir)
            subscriptions = SubscriptionManager.loadSubscriptions(context)
        }
    }

    // SAF-лаунчеры для общего файла синхронизации и бэкапов
    val pickSyncFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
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
            onCollectionChanged(collection, updatedSync)
            syncMessage = "Общий файл привязан: $name"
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
                val res = withContext(Dispatchers.IO) {
                    val json = ProfileStore.exportSharedBundleJson(context, includeFullBackup = false)
                    ProfileStore.writeToTarget(context, uri.toString(), json)
                }
                syncBusy = false
                val recorded = res.fold(
                    onSuccess = {
                        syncMessage = "Создан и записан общий файл: $name"
                        ProfileStore.recordSyncStatus(context, "Записан $name")
                    },
                    onFailure = { err ->
                        syncMessage = "Ошибка записи: ${err.message}"
                        ProfileStore.recordSyncStatus(context, "Ошибка записи")
                    }
                )
                onCollectionChanged(collection, recorded)
            }
        }
    }

    val exportBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            scope.launch {
                syncBusy = true
                val res = withContext(Dispatchers.IO) {
                    val json = ProfileStore.exportSharedBundleJson(context, includeFullBackup = true)
                    ProfileStore.writeToTarget(context, uri.toString(), json)
                }
                syncBusy = false
                syncMessage = res.fold(
                    onSuccess = { "Полный бэкап экспортирован (${ProfileStore.resolveDisplayName(context, uri)})" },
                    onFailure = { "Ошибка экспорта: ${it.message}" }
                )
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
                        ProfileStore.importSharedBundleJson(context, text, mergeProfiles = true).getOrThrow()
                    }
                }
                syncBusy = false
                res.onSuccess { imported ->
                    val nextSync = ProfileStore.loadSyncConfig(context)
                    onCollectionChanged(imported.collection, nextSync)
                    subscriptions = SubscriptionManager.loadSubscriptions(context)
                    onAfterFullRestore()
                    syncMessage = "Импортировано профилей: ${imported.importedProfilesCount} · выбран «${imported.selectedProfile.name}»"
                }.onFailure { err ->
                    syncMessage = "Ошибка импорта: ${err.message}"
                }
            }
        }
    }

    // Модульный экспорт / импорт чистого YAML (3 символические части)
    var yamlSelPart1 by remember { mutableStateOf(true) }
    var yamlSelPart2 by remember { mutableStateOf(true) }
    var yamlSelPart3 by remember { mutableStateOf(true) }
    var yamlAutoApplyPatches by remember { mutableStateOf(true) }
    var yamlIoMessage by remember { mutableStateOf("") }

    val exportModularYamlLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val res = withContext(Dispatchers.IO) {
                    val text = ProfileStore.exportModularYaml(
                        ConfigParts(baseYaml, proxiesYaml, rulesYaml),
                        includePart1 = yamlSelPart1,
                        includePart2 = yamlSelPart2,
                        includePart3 = yamlSelPart3
                    )
                    ProfileStore.writeToTarget(context, uri.toString(), text)
                }
                yamlIoMessage = res.fold(
                    onSuccess = { "YAML экспортирован (${ProfileStore.resolveDisplayName(context, uri)})" },
                    onFailure = { "Ошибка экспорта YAML: ${it.message}" }
                )
            }
        }
    }

    val importModularYamlLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val res = withContext(Dispatchers.IO) {
                    ProfileStore.readFromTarget(context, uri.toString())
                }
                res.onSuccess { raw ->
                    val currentParts = ConfigParts(baseYaml, proxiesYaml, rulesYaml)
                    val (merged, appliedParts) = ProfileStore.mergeSelectiveYamlImport(
                        currentParts, raw, yamlSelPart1, yamlSelPart2, yamlSelPart3
                    )
                    if (appliedParts.isEmpty()) {
                        yamlIoMessage = "В файле не найдены выбранные части YAML"
                    } else {
                        val activeProf = collection.profiles.firstOrNull { it.id == syncConfig.activeProfileId }
                        val (finalProxies, patchedNames) = if (yamlAutoApplyPatches && yamlSelPart2) {
                            ProfileStore.applyProxyPatchesForProfile(
                                proxiesYaml = merged.proxies,
                                patches = collection.proxyPatches,
                                profileId = syncConfig.activeProfileId,
                                profileName = activeProf?.name.orEmpty(),
                                deviceName = syncConfig.deviceName
                            )
                        } else merged.proxies to emptyList()
                        val finalParts = merged.copy(proxies = finalProxies)
                        onApplyConfigParts(finalParts, "Импорт YAML (${appliedParts.joinToString(", ")})")
                        val pInfo = if (patchedNames.isNotEmpty()) " · патчи: ${patchedNames.joinToString(", ")}" else ""
                        yamlIoMessage = "Импортировано: ${appliedParts.joinToString(", ")}$pInfo"
                    }
                }.onFailure { err ->
                    yamlIoMessage = "Ошибка импорта YAML: ${err.message}"
                }
            }
        }
    }

    // Точечный патч прокси (несколько версий одного прокси под разные профили)
    val parsedProxiesForPatch = remember(proxiesYaml) {
        ProxyLinkParser.extractProxiesFromYaml(proxiesYaml)
    }
    val allPatchProxyNames = remember(parsedProxiesForPatch, collection.proxyPatches) {
        (parsedProxiesForPatch.map { it.name } + collection.proxyPatches.map { it.proxyName })
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinctBy { it.lowercase(Locale.US) }
    }
    var patchProxyName by remember { mutableStateOf(allPatchProxyNames.firstOrNull().orEmpty()) }
    var patchProfileKey by remember(syncConfig.activeProfileId) { mutableStateOf(syncConfig.activeProfileId) }
    var patchYamlInput by remember { mutableStateOf("") }
    var patchLinkInput by remember { mutableStateOf("") }
    var patchStatusMsg by remember { mutableStateOf("") }

    LaunchedEffect(patchProxyName, patchProfileKey, collection.proxyPatches, proxiesYaml) {
        if (patchProxyName.isNotBlank() && patchProfileKey.isNotBlank()) {
            val existing = collection.proxyPatches.firstOrNull {
                it.proxyName.equals(patchProxyName, ignoreCase = true) &&
                    it.profileKey.equals(patchProfileKey, ignoreCase = true)
            }
            patchYamlInput = existing?.proxyYamlBlock
                ?: parsedProxiesForPatch.firstOrNull { it.name.equals(patchProxyName, ignoreCase = true) }?.uncommentedBlock
                ?: ""
        }
    }

    val exportProxyPatchesLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val res = withContext(Dispatchers.IO) {
                    val json = ProfileStore.exportProxyPatchesJson(collection.proxyPatches)
                    ProfileStore.writeToTarget(context, uri.toString(), json)
                }
                patchStatusMsg = res.fold(
                    onSuccess = { "Патчи экспортированы (${ProfileStore.resolveDisplayName(context, uri)})" },
                    onFailure = { "Ошибка экспорта патчей: ${it.message}" }
                )
            }
        }
    }

    val importProxyPatchesLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val res = withContext(Dispatchers.IO) {
                    ProfileStore.readFromTarget(context, uri.toString()).mapCatching { text ->
                        ProfileStore.importProxyPatchesJson(context, text).getOrThrow()
                    }
                }
                res.onSuccess { (nextCol, count) ->
                    val nextSync = ProfileStore.loadSyncConfig(context)
                    onCollectionChanged(nextCol, nextSync)
                    val activeProf = nextCol.profiles.firstOrNull { it.id == nextSync.activeProfileId }
                    val (patchedProxies, applied) = ProfileStore.applyProxyPatchesForProfile(
                        proxiesYaml = proxiesYaml,
                        patches = nextCol.proxyPatches,
                        profileId = nextSync.activeProfileId,
                        profileName = activeProf?.name.orEmpty(),
                        deviceName = nextSync.deviceName
                    )
                    if (applied.isNotEmpty() && patchedProxies != proxiesYaml) {
                        onApplyConfigParts(ConfigParts(baseYaml, patchedProxies, rulesYaml), "Импорт точечных патчей")
                    }
                    patchStatusMsg = "Импортировано патчей: $count" +
                        if (applied.isNotEmpty()) " · применены: ${applied.joinToString(", ")}" else ""
                }.onFailure { err ->
                    patchStatusMsg = "Ошибка импорта патчей: ${err.message}"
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
                .background(palette.surface, RoundedCornerShape(10.dp))
                .border(1.dp, palette.border, RoundedCornerShape(10.dp))
                .padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            val tabs = listOf("Профили", "Подписки", "Система")
            tabs.forEachIndexed { idx, label ->
                val selected = settingsSubTab == idx
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(34.dp)
                        .clip(RoundedCornerShape(7.dp))
                        .background(if (selected) palette.primary else Color.Transparent)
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
                            color = if (selected) Color.White else palette.textPrimary,
                            maxLines = 1
                        )
                        if (idx == 2 && updateInfo != null && updateInfo.isNewer) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(if (selected) Color.White else palette.success)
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
                    // 1. Карточка «Это устройство» (для автовыбора профиля из общего массива)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(palette.surface, RoundedCornerShape(12.dp))
                            .border(1.dp, palette.border, RoundedCornerShape(12.dp))
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Имя устройства (для общего массива профилей)",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.textPrimary
                        )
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
                                        Text(
                                            text = buildString {
                                                append(profile.routingMode.label)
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
                                            color = palette.textMuted,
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
                                        Text("⚙", fontSize = 13.sp, color = palette.primary)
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

                    // 3. Карточка «Общий файл синхронизации (облачная папка) и Бэкап»
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(palette.surface, RoundedCornerShape(12.dp))
                            .border(1.dp, palette.border, RoundedCornerShape(12.dp))
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Синхронизация и бэкап (JSON v1)",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.textPrimary
                        )
                        Text(
                            text = "Укажите общий локальный файл (например, в папке Syncthing, Nextcloud или Яндекс.Диска) — массив профилей и привязки к устройствам будут общими.",
                            fontSize = 11.sp,
                            color = palette.textSecondary
                        )

                        if (syncConfig.syncUri.isNotBlank()) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(palette.editorBg, RoundedCornerShape(8.dp))
                                    .border(1.dp, palette.primary.copy(alpha = 0.5f), RoundedCornerShape(8.dp))
                                    .padding(9.dp),
                                verticalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = syncConfig.syncDisplayName.ifBlank { syncConfig.syncUri },
                                        fontSize = 12.sp,
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.SemiBold,
                                        color = palette.primary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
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
                                Text(
                                    text = "Последняя синхр.: ${ProfileStore.formatTimestamp(syncConfig.lastSyncMs)}" +
                                        if (syncConfig.lastSyncStatus.isNotBlank()) " · ${syncConfig.lastSyncStatus}" else "",
                                    fontSize = 10.sp,
                                    color = palette.textMuted
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Автосохранять изменения в общий файл",
                                    fontSize = 12.sp,
                                    color = palette.textPrimary,
                                    modifier = Modifier.weight(1f)
                                )
                                Switch(
                                    checked = syncConfig.autoSyncOnSave,
                                    onCheckedChange = { en ->
                                        val updated = ProfileStore.setAutoSyncOnSave(context, en)
                                        onCollectionChanged(collection, updated)
                                    }
                                )
                            }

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
                                                val json = ProfileStore.exportSharedBundleJson(context, includeFullBackup = false)
                                                ProfileStore.writeToTarget(context, syncConfig.syncUri, json)
                                            }
                                            syncBusy = false
                                            val rec = res.fold(
                                                onSuccess = {
                                                    syncMessage = "Профили записаны в общий файл"
                                                    ProfileStore.recordSyncStatus(context, "Записано")
                                                },
                                                onFailure = { err ->
                                                    syncMessage = "Ошибка записи: ${err.message}"
                                                    ProfileStore.recordSyncStatus(context, "Ошибка записи")
                                                }
                                            )
                                            onCollectionChanged(collection, rec)
                                        }
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = palette.primary, contentColor = Color.White),
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                    modifier = Modifier.weight(1f).height(34.dp)
                                ) {
                                    Text("↑ Записать", fontSize = 11.sp, color = Color.White)
                                }
                                OutlinedButton(
                                    enabled = !syncBusy,
                                    onClick = {
                                        scope.launch {
                                            syncBusy = true
                                            val res = withContext(Dispatchers.IO) {
                                                ProfileStore.readFromTarget(context, syncConfig.syncUri).mapCatching { text ->
                                                    ProfileStore.importSharedBundleJson(context, text, mergeProfiles = true).getOrThrow()
                                                }
                                            }
                                            syncBusy = false
                                            res.onSuccess { imported ->
                                                val rec = ProfileStore.recordSyncStatus(context, "Загружено (${imported.importedProfilesCount})")
                                                onCollectionChanged(imported.collection, rec)
                                                onAfterFullRestore()
                                                syncMessage = "Синхронизировано: ${imported.importedProfilesCount} профилей · активен «${imported.selectedProfile.name}»"
                                            }.onFailure { err ->
                                                val rec = ProfileStore.recordSyncStatus(context, "Ошибка чтения")
                                                onCollectionChanged(collection, rec)
                                                syncMessage = "Ошибка чтения: ${err.message}"
                                            }
                                        }
                                    },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                    modifier = Modifier.weight(1f).height(34.dp)
                                ) {
                                    Text("↓ Загрузить", fontSize = 11.sp, color = palette.primary)
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            OutlinedButton(
                                onClick = { pickSyncFileLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                modifier = Modifier.weight(1f).height(34.dp)
                            ) {
                                Text("Выбрать файл", fontSize = 11.sp, color = palette.textPrimary, maxLines = 1)
                            }
                            OutlinedButton(
                                onClick = { createSyncFileLauncher.launch("mwExtendedRoutes-profiles.json") },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                modifier = Modifier.weight(1f).height(34.dp)
                            ) {
                                Text("Создать общий", fontSize = 11.sp, color = palette.primary, maxLines = 1)
                            }
                        }

                        HorizontalDivider(color = palette.divider)

                        Text(
                            text = "Разовый полный бэкап (профили + PWDTT + пресеты/SNI ByeDPI + подписки)",
                            fontSize = 11.sp,
                            color = palette.textSecondary
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            OutlinedButton(
                                enabled = !syncBusy,
                                onClick = { exportBackupLauncher.launch("mwExtendedRoutes-backup.json") },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                modifier = Modifier.weight(1f).height(34.dp)
                            ) {
                                Text("Экспорт бэкапа", fontSize = 11.sp, color = palette.textPrimary, maxLines = 1)
                            }
                            OutlinedButton(
                                enabled = !syncBusy,
                                onClick = { importBackupLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                modifier = Modifier.weight(1f).height(34.dp)
                            ) {
                                Text("Импорт бэкапа", fontSize = 11.sp, color = palette.primary, maxLines = 1)
                            }
                        }

                        if (syncMessage.isNotBlank()) {
                            Text(syncMessage, fontSize = 11.sp, color = palette.primarySoftText)
                        }
                    }

                    // 4. Карточка «Экспорт / Импорт YAML отдельно (3 символические части)»
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(palette.surface, RoundedCornerShape(12.dp))
                            .border(1.dp, palette.border, RoundedCornerShape(12.dp))
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "YAML отдельно (3 символические части)",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.textPrimary
                        )
                        Text(
                            text = "Экспортируйте и импортируйте чистый .yaml целиком или по отдельным частям — на разных устройствах «1. База» может отличаться, а «2. Прокси» и «3. Правила» легко переносить выборочно.",
                            fontSize = 11.sp,
                            color = palette.textSecondary
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(checked = yamlSelPart1, onCheckedChange = { yamlSelPart1 = it })
                                Text("1. База", fontSize = 11.sp, color = palette.textPrimary)
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(checked = yamlSelPart2, onCheckedChange = { yamlSelPart2 = it })
                                Text("2. Прокси", fontSize = 11.sp, color = palette.textPrimary)
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(checked = yamlSelPart3, onCheckedChange = { yamlSelPart3 = it })
                                Text("3. Группы и правила", fontSize = 11.sp, color = palette.textPrimary)
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = yamlAutoApplyPatches, onCheckedChange = { yamlAutoApplyPatches = it })
                            Text(
                                text = "После импорта YAML авто-применять точечные патчи активного профиля",
                                fontSize = 10.5.sp,
                                color = palette.textSecondary
                            )
                        }
                        val anyPartChecked = yamlSelPart1 || yamlSelPart2 || yamlSelPart3
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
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
                                    exportModularYamlLauncher.launch(defName)
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = palette.primary, contentColor = Color.White),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                modifier = Modifier.weight(1f).height(34.dp)
                            ) {
                                Text("Экспорт YAML", fontSize = 11.sp, color = Color.White, maxLines = 1)
                            }
                            OutlinedButton(
                                enabled = anyPartChecked,
                                onClick = {
                                    importModularYamlLauncher.launch(arrayOf("text/yaml", "application/x-yaml", "text/plain", "*/*"))
                                },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                modifier = Modifier.weight(1f).height(34.dp)
                            ) {
                                Text("Импорт YAML", fontSize = 11.sp, color = palette.primary, maxLines = 1)
                            }
                        }
                        if (yamlIoMessage.isNotBlank()) {
                            Text(yamlIoMessage, fontSize = 11.sp, color = palette.primarySoftText)
                        }
                    }

                    // 5. Карточка «Точечный патч прокси (резерв версий по профилям)»
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(palette.surface, RoundedCornerShape(12.dp))
                            .border(1.dp, palette.border, RoundedCornerShape(12.dp))
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Точечный патч прокси (версии по профилям)",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.textPrimary
                        )
                        Text(
                            text = "Если конфиг и правила одинаковые на всех устройствах, но конкретный прокси должен иметь разные ключи/IP — зарезервируйте для него отдельные версии под каждый профиль.",
                            fontSize = 11.sp,
                            color = palette.textSecondary
                        )

                        Text("1. Прокси:", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            verticalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            allPatchProxyNames.forEach { pName ->
                                val selected = patchProxyName.equals(pName, ignoreCase = true)
                                val varCount = collection.proxyPatches.count { it.proxyName.equals(pName, ignoreCase = true) }
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(if (selected) palette.primary else palette.editorBg)
                                        .border(1.dp, if (selected) palette.primary else palette.border, RoundedCornerShape(6.dp))
                                        .clickable { patchProxyName = pName }
                                        .padding(horizontal = 8.dp, vertical = 4.dp)
                                ) {
                                    Text(
                                        text = if (varCount > 0) "$pName ($varCount)" else pName,
                                        fontSize = 11.sp,
                                        color = if (selected) Color.White else palette.textPrimary
                                    )
                                }
                            }
                        }
                        OutlinedTextField(
                            value = patchProxyName,
                            onValueChange = { patchProxyName = it },
                            singleLine = true,
                            label = { Text("Логическое имя прокси", fontSize = 10.sp) },
                            textStyle = TextStyle(fontSize = 12.sp, color = palette.textPrimary),
                            modifier = Modifier.fillMaxWidth()
                        )

                        Text("2. Профиль (или устройство):", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            verticalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            collection.profiles.forEach { prof ->
                                val selected = patchProfileKey.equals(prof.id, ignoreCase = true)
                                val hasVar = collection.proxyPatches.any {
                                    it.proxyName.equals(patchProxyName, ignoreCase = true) &&
                                        it.profileKey.equals(prof.id, ignoreCase = true)
                                }
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(if (selected) palette.primary else if (hasVar) palette.primarySoftBg else palette.editorBg)
                                        .border(1.dp, if (selected || hasVar) palette.primary else palette.border, RoundedCornerShape(6.dp))
                                        .clickable { patchProfileKey = prof.id }
                                        .padding(horizontal = 8.dp, vertical = 4.dp)
                                ) {
                                    Text(
                                        text = (if (hasVar) "★ " else "") + prof.name,
                                        fontSize = 11.sp,
                                        color = if (selected) Color.White else palette.textPrimary
                                    )
                                }
                            }
                            val devSel = patchProfileKey.equals(syncConfig.deviceName, ignoreCase = true)
                            val devHas = collection.proxyPatches.any {
                                it.proxyName.equals(patchProxyName, ignoreCase = true) &&
                                    it.profileKey.equals(syncConfig.deviceName, ignoreCase = true)
                            }
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(if (devSel) palette.primary else if (devHas) palette.primarySoftBg else palette.editorBg)
                                    .border(1.dp, if (devSel || devHas) palette.primary else palette.border, RoundedCornerShape(6.dp))
                                    .clickable { patchProfileKey = syncConfig.deviceName }
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                            ) {
                                Text(
                                    text = (if (devHas) "★ " else "") + "Устройство: ${syncConfig.deviceName}",
                                    fontSize = 11.sp,
                                    color = if (devSel) Color.White else palette.textPrimary
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedTextField(
                                value = patchLinkInput,
                                onValueChange = { patchLinkInput = it },
                                singleLine = true,
                                label = { Text("Ссылка (vless://, hy2://, wg://...)", fontSize = 10.sp) },
                                textStyle = TextStyle(fontSize = 11.sp, color = palette.textPrimary),
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedButton(
                                enabled = patchLinkInput.isNotBlank() && patchProxyName.isNotBlank(),
                                onClick = {
                                    ProxyLinkParser.parseProxyLink(patchLinkInput).fold(
                                        onSuccess = { parsed ->
                                            patchYamlInput = parsed.buildYamlForName(patchProxyName)
                                            patchLinkInput = ""
                                            patchStatusMsg = "YAML собран из ссылки с именем «$patchProxyName» — нажмите «Сохр. версию»"
                                        },
                                        onFailure = { err ->
                                            patchStatusMsg = "Ошибка ссылки: ${err.message}"
                                        }
                                    )
                                },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                modifier = Modifier.height(40.dp)
                            ) { Text("Из ссылки", fontSize = 10.5.sp, color = palette.primary) }
                        }

                        OutlinedTextField(
                            value = patchYamlInput,
                            onValueChange = { patchYamlInput = it },
                            label = { Text("YAML-блок версии прокси «$patchProxyName»", fontSize = 10.sp) },
                            textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 11.sp, color = palette.textPrimary),
                            minLines = 4,
                            maxLines = 10,
                            modifier = Modifier.fillMaxWidth()
                        )

                        val selProfLabel = collection.profiles.firstOrNull { it.id == patchProfileKey }?.name
                            ?: if (patchProfileKey.equals(syncConfig.deviceName, ignoreCase = true)) syncConfig.deviceName else patchProfileKey
                        val hasSavedVar = collection.proxyPatches.any {
                            it.proxyName.equals(patchProxyName, ignoreCase = true) &&
                                it.profileKey.equals(patchProfileKey, ignoreCase = true)
                        }

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Button(
                                enabled = patchProxyName.isNotBlank() && patchProfileKey.isNotBlank() && patchYamlInput.isNotBlank(),
                                onClick = {
                                    val nextCol = ProfileStore.upsertProxyPatch(
                                        context, patchProxyName, patchProfileKey, selProfLabel, patchYamlInput
                                    )
                                    onCollectionChanged(nextCol, ProfileStore.loadSyncConfig(context))
                                    if (patchProfileKey.equals(syncConfig.activeProfileId, true) ||
                                        patchProfileKey.equals(syncConfig.deviceName, true)
                                    ) {
                                        val activeProf = nextCol.profiles.firstOrNull { it.id == syncConfig.activeProfileId }
                                        val (patchedProxies, _) = ProfileStore.applyProxyPatchesForProfile(
                                            proxiesYaml = proxiesYaml,
                                            patches = nextCol.proxyPatches,
                                            profileId = syncConfig.activeProfileId,
                                            profileName = activeProf?.name.orEmpty(),
                                            deviceName = syncConfig.deviceName
                                        )
                                        onApplyConfigParts(ConfigParts(baseYaml, patchedProxies, rulesYaml), "Точечный патч $patchProxyName")
                                    }
                                    patchStatusMsg = "Сохранена версия «$patchProxyName» для «$selProfLabel»"
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = palette.primary, contentColor = Color.White),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                                modifier = Modifier.height(34.dp)
                            ) { Text("Сохр. версию", fontSize = 11.sp, color = Color.White) }

                            OutlinedButton(
                                enabled = patchProxyName.isNotBlank(),
                                onClick = {
                                    val cur = parsedProxiesForPatch.firstOrNull { it.name.equals(patchProxyName, ignoreCase = true) }
                                    if (cur != null) {
                                        patchYamlInput = cur.uncommentedBlock
                                        patchStatusMsg = "Загружен блок «$patchProxyName» из текущего YAML"
                                    } else {
                                        patchStatusMsg = "Прокси «$patchProxyName» не найден в текущем YAML"
                                    }
                                },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                modifier = Modifier.height(34.dp)
                            ) { Text("Из YAML", fontSize = 11.sp, color = palette.textPrimary) }

                            if (hasSavedVar) {
                                TextButton(
                                    onClick = {
                                        val nextCol = ProfileStore.deleteProxyPatch(context, patchProxyName, patchProfileKey)
                                        onCollectionChanged(nextCol, ProfileStore.loadSyncConfig(context))
                                        patchStatusMsg = "Удалена версия «$patchProxyName» для «$selProfLabel»"
                                    },
                                    modifier = Modifier.height(34.dp)
                                ) { Text("✕ Удалить", fontSize = 11.sp, color = palette.danger) }
                            }

                            OutlinedButton(
                                enabled = collection.proxyPatches.isNotEmpty(),
                                onClick = {
                                    val activeProf = collection.profiles.firstOrNull { it.id == syncConfig.activeProfileId }
                                    val (patchedProxies, applied) = ProfileStore.applyProxyPatchesForProfile(
                                        proxiesYaml = proxiesYaml,
                                        patches = collection.proxyPatches,
                                        profileId = syncConfig.activeProfileId,
                                        profileName = activeProf?.name.orEmpty(),
                                        deviceName = syncConfig.deviceName
                                    )
                                    if (applied.isNotEmpty()) {
                                        onApplyConfigParts(ConfigParts(baseYaml, patchedProxies, rulesYaml), "Ручной точечный патч")
                                        patchStatusMsg = "Применены патчи: ${applied.joinToString(", ")}"
                                    } else {
                                        patchStatusMsg = "Нет подходящих патчей для активного профиля"
                                    }
                                },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                modifier = Modifier.height(34.dp)
                            ) { Text("Применить", fontSize = 11.sp, color = palette.primary) }

                            OutlinedButton(
                                enabled = collection.proxyPatches.isNotEmpty(),
                                onClick = { exportProxyPatchesLauncher.launch("mwExtendedRoutes-proxy-patches.json") },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                modifier = Modifier.height(34.dp)
                            ) { Text("Экспорт", fontSize = 11.sp, color = palette.textPrimary) }

                            OutlinedButton(
                                onClick = { importProxyPatchesLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                modifier = Modifier.height(34.dp)
                            ) { Text("Импорт", fontSize = 11.sp, color = palette.primary) }
                        }

                        if (collection.proxyPatches.isNotEmpty()) {
                            HorizontalDivider(color = palette.divider)
                            Text("Зарезервированные версии (${collection.proxyPatches.size}):", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = palette.textSecondary)
                            collection.proxyPatches.groupBy { it.proxyName }.forEach { (pName, list) ->
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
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
                                                .padding(horizontal = 6.dp, vertical = 2.dp)
                                        ) {
                                            Text(item.profileLabel, fontSize = 10.sp, color = palette.textPrimary)
                                        }
                                    }
                                }
                            }
                        }

                        if (patchStatusMsg.isNotBlank()) {
                            Text(patchStatusMsg, fontSize = 11.sp, color = palette.primarySoftText)
                        }
                    }
                }

                1 -> {
                    // Подвкладка «Подписки и Geo-базы»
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
                                    text = "Подписки (${subscriptions.size})",
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = palette.textPrimary
                                )
                                Text(
                                    text = "Clash YAML и Base64 URI · парсинг трафика",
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

                        if (subscriptions.isEmpty()) {
                            Text(
                                text = "Добавьте ссылку на подписку (Clash YAML или Base64 VLESS/Hy2/Trojan/SS/WG) — узлы и отдельная select-группа «Sub-...» добавятся в конфиг автоматически.",
                                fontSize = 11.sp,
                                color = palette.textMuted
                            )
                        } else {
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
                                            LinearProgressIndicator(
                                                progress = { frac },
                                                color = if (frac > 0.85f) palette.danger else palette.primary,
                                                trackColor = palette.divider,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .height(4.dp)
                                                    .clip(RoundedCornerShape(2.dp))
                                            )
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween
                                            ) {
                                                Text(
                                                    text = "${SubscriptionManager.formatBytesShort(sub.usedBytes)} / ${SubscriptionManager.formatBytesShort(sub.totalBytes)}",
                                                    fontSize = 10.sp,
                                                    fontFamily = FontFamily.Monospace,
                                                    color = palette.textSecondary
                                                )
                                                val exp = SubscriptionManager.formatExpireDate(sub.expireEpochSec)
                                                if (exp.isNotEmpty()) {
                                                    Text("до $exp", fontSize = 10.sp, color = palette.textMuted)
                                                }
                                            }
                                        }
                                        if (sub.lastError.isNotBlank()) {
                                            Text("⚠ ${sub.lastError}", fontSize = 10.sp, color = palette.danger)
                                        }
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
                                Text(
                                    text = "Базы GeoIP и GeoSite",
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = palette.textPrimary
                                )
                                Text(
                                    text = "MetaCubeX/meta-rules-dat (для правил GEOIP / GEOSITE)",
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
                                            onSuccess = { "Загружено файлов: $it (применится при перезапуске VPN)" },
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
                    }
                }

                else -> {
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
                        onSetAccentButtonsStrength = { pct -> CoreState.setAccentButtonsStrength(context, pct) },
                        onSetAccentSurfacesStrength = { pct -> CoreState.setAccentSurfacesStrength(context, pct) },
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
