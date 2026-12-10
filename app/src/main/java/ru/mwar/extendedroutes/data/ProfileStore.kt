package ru.mwar.extendedroutes.data

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import org.json.JSONArray
import org.json.JSONObject
import ru.mwar.extendedroutes.service.ByeDpiPrefs
import ru.mwar.extendedroutes.service.ByeDpiSettings
import ru.mwar.extendedroutes.service.PwdttPrefs
import ru.mwar.extendedroutes.service.PwdttProfile
import ru.mwar.extendedroutes.service.TgWsPrefs
import ru.mwar.extendedroutes.service.TgWsSettings
import java.io.File
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

enum class NetworkTrigger(val key: String, val label: String) {
    ANY("any", "Любая сеть"),
    WIFI("wifi", "Wi-Fi"),
    MOBILE("mobile", "Мобильная");

    companion object {
        fun fromKey(key: String?): NetworkTrigger =
            entries.firstOrNull { it.key.equals(key, ignoreCase = true) } ?: ANY
    }
}

data class AppProfile(
    val id: String,
    val name: String,
    val deviceNames: List<String> = emptyList(),
    val networkTrigger: NetworkTrigger = NetworkTrigger.ANY,
    val wifiSsids: List<String> = emptyList(),
    val baseYaml: String,
    val proxiesYaml: String,
    val rulesYaml: String,
    val routingMode: RoutingMode = RoutingMode.RULE,
    val multiProxyMode: MultiProxyMode = MultiProxyMode.CHAIN,
    val globalProxyGroup: String = "",
    val globalProxyChain: List<String> = emptyList(),
    val globalSelectedAppsOnly: Boolean = false,
    val byeDpiEnabled: Boolean = true,
    val byeDpiArgs: String = ByeDpiSettings.DEFAULT_ARGS,
    val byeDpiSni: String = ByeDpiSettings.DEFAULT_FAKE_SNI,
    val updatedAtMs: Long = System.currentTimeMillis()
) {
    fun toConfigParts(): ConfigParts = ConfigParts(
        base = baseYaml,
        proxies = proxiesYaml,
        rules = rulesYaml
    )
}

data class ProxyPatchEntry(
    val proxyName: String,
    val profileKey: String,
    val profileLabel: String,
    val proxyYamlBlock: String,
    val updatedAtMs: Long = System.currentTimeMillis()
)

data class SyncHistoryEntry(
    val timestampMs: Long,
    val profileName: String,
    val deviceName: String,
    val platform: String = "android"
) {
    val actorLabel: String
        get() = formatActor(profileName, deviceName)

    companion object {
        fun formatActor(profileName: String, deviceName: String): String {
            val p = profileName.trim()
            val d = deviceName.trim()
            val pClean = p.removePrefix("Профиль ").removePrefix("профиль ").trim()
            val dClean = d.removePrefix("Профиль ").removePrefix("профиль ").trim()
            return when {
                p.isEmpty() && d.isEmpty() -> "Неизвестно"
                p.isEmpty() -> d
                d.isEmpty() -> p
                p.equals(d, ignoreCase = true) || pClean.equals(dClean, ignoreCase = true) -> pClean.ifEmpty { p }
                else -> "$p · $d"
            }
        }
    }
}

data class ProfileCollection(
    val schemaVersion: Int = 1,
    val profiles: List<AppProfile>,
    val deviceBindings: Map<String, String> = emptyMap(),
    val proxyPatches: List<ProxyPatchEntry> = emptyList(),
    val syncHistory: List<SyncHistoryEntry> = emptyList(),
    val updatedAtMs: Long = System.currentTimeMillis()
)

data class SyncConfig(
    val deviceName: String,
    val activeProfileId: String,
    val syncUri: String,
    val syncDisplayName: String,
    val autoSyncOnSave: Boolean,
    val syncAutoOverwriteConflicts: Boolean,
    val autoSwitchByNetwork: Boolean,
    val lastSyncMs: Long,
    val lastSyncStatus: String,
    val lastSyncError: String = ""
)

data class AndroidSyncConflict(
    val syncUri: String,
    val displayName: String,
    val localYaml: String,
    val externalYaml: String,
    val rawJson: String,
    val externalHash: String
)

sealed class ExternalSyncCheckResult {
    data object NoChange : ExternalSyncCheckResult()
    data class PullClean(val rawJson: String, val externalYaml: String, val externalHash: String) : ExternalSyncCheckResult()
    data class Conflict(val conflict: AndroidSyncConflict) : ExternalSyncCheckResult()
    data class Error(val message: String) : ExternalSyncCheckResult()
}

data class ImportBundleResult(
    val collection: ProfileCollection,
    val selectedProfile: AppProfile,
    val importedProfilesCount: Int,
    val restoredBackupExtras: Boolean
)

object ProfileStore {
    const val MAX_SYNC_HISTORY = 50
    private const val PREF_NAME = "mw_profiles_prefs"
    private const val STORE_FILE_NAME = "profiles_store_v1.json"

    private const val KEY_DEVICE_NAME = "device_name"
    private const val KEY_ACTIVE_PROFILE_ID = "active_profile_id"
    private const val KEY_SYNC_URI = "sync_uri"
    private const val KEY_SYNC_DISPLAY_NAME = "sync_display_name"
    private const val KEY_AUTO_SYNC_ON_SAVE = "auto_sync_on_save"
    private const val KEY_SYNC_AUTO_OVERWRITE_CONFLICTS = "sync_auto_overwrite_conflicts"
    private const val KEY_LAST_SYNCED_FILE_HASH = "last_synced_file_hash"
    private const val KEY_LAST_SYNCED_LOCAL_FP = "last_synced_local_fp"
    private const val KEY_AUTO_SWITCH_NETWORK = "auto_switch_by_network"
    private const val KEY_LAST_SYNC_MS = "last_sync_ms"
    private const val KEY_LAST_SYNC_STATUS = "last_sync_status"
    private const val KEY_LAST_SYNC_ERROR = "last_sync_error"

    private val timeFmt = SimpleDateFormat("dd.MM HH:mm:ss", Locale.getDefault())

    private val syncIoLock = Any()
    @Volatile private var lastKnownFileHash: String? = null
    @Volatile private var lastKnownLocalFp: String? = null

    private fun normYaml(text: String): String =
        text.replace("\r\n", "\n").replace("\r", "\n").trim()

    fun defaultDeviceName(): String {
        val mfg = Build.MANUFACTURER.orEmpty().trim()
        val model = Build.MODEL.orEmpty().trim()
        return when {
            model.isEmpty() -> "Android-Device"
            mfg.isNotEmpty() && !model.startsWith(mfg, ignoreCase = true) -> "$mfg $model"
            else -> model
        }.take(48)
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    fun loadSyncConfig(context: Context): SyncConfig {
        val sp = prefs(context)
        val dev = sp.getString(KEY_DEVICE_NAME, null)?.trim()?.takeIf { it.isNotEmpty() }
            ?: defaultDeviceName()
        return SyncConfig(
            deviceName = dev,
            activeProfileId = sp.getString(KEY_ACTIVE_PROFILE_ID, "").orEmpty(),
            syncUri = sp.getString(KEY_SYNC_URI, "").orEmpty(),
            syncDisplayName = sp.getString(KEY_SYNC_DISPLAY_NAME, "").orEmpty(),
            autoSyncOnSave = sp.getBoolean(KEY_AUTO_SYNC_ON_SAVE, true),
            syncAutoOverwriteConflicts = sp.getBoolean(KEY_SYNC_AUTO_OVERWRITE_CONFLICTS, false),
            autoSwitchByNetwork = sp.getBoolean(KEY_AUTO_SWITCH_NETWORK, false),
            lastSyncMs = sp.getLong(KEY_LAST_SYNC_MS, 0L),
            lastSyncStatus = sp.getString(KEY_LAST_SYNC_STATUS, "").orEmpty(),
            lastSyncError = sp.getString(KEY_LAST_SYNC_ERROR, "").orEmpty()
        )
    }

    fun setDeviceName(context: Context, rawName: String): SyncConfig {
        val clean = rawName.trim().take(48).ifEmpty { defaultDeviceName() }
        prefs(context).edit().putString(KEY_DEVICE_NAME, clean).apply()
        return loadSyncConfig(context)
    }

    fun setSyncTarget(context: Context, uriOrPath: String, displayName: String): SyncConfig {
        lastKnownFileHash = null
        lastKnownLocalFp = null
        prefs(context).edit()
            .putString(KEY_SYNC_URI, uriOrPath.trim())
            .putString(KEY_SYNC_DISPLAY_NAME, displayName.trim())
            .putBoolean(KEY_AUTO_SYNC_ON_SAVE, true)
            .remove(KEY_LAST_SYNCED_FILE_HASH)
            .remove(KEY_LAST_SYNCED_LOCAL_FP)
            .remove(KEY_LAST_SYNC_ERROR)
            .commit()
        return loadSyncConfig(context)
    }

    fun clearSyncTarget(context: Context): SyncConfig {
        lastKnownFileHash = null
        lastKnownLocalFp = null
        prefs(context).edit()
            .remove(KEY_SYNC_URI)
            .remove(KEY_SYNC_DISPLAY_NAME)
            .remove(KEY_LAST_SYNCED_FILE_HASH)
            .remove(KEY_LAST_SYNCED_LOCAL_FP)
            .remove(KEY_LAST_SYNC_ERROR)
            .putBoolean(KEY_AUTO_SYNC_ON_SAVE, false)
            .commit()
        return loadSyncConfig(context)
    }

    fun setAutoSyncOnSave(context: Context, enabled: Boolean): SyncConfig {
        val ed = prefs(context).edit()
            .putBoolean(KEY_AUTO_SYNC_ON_SAVE, enabled)
            .remove(KEY_LAST_SYNC_ERROR)
        if (enabled) {
            lastKnownFileHash = null
            ed.remove(KEY_LAST_SYNCED_FILE_HASH)
        }
        ed.commit()
        return loadSyncConfig(context)
    }

    fun recordSyncError(context: Context, errorMsg: String): SyncConfig {
        prefs(context).edit()
            .putString(KEY_LAST_SYNC_ERROR, errorMsg.trim())
            .apply()
        return loadSyncConfig(context)
    }

    fun clearSyncError(context: Context): SyncConfig {
        prefs(context).edit()
            .remove(KEY_LAST_SYNC_ERROR)
            .apply()
        return loadSyncConfig(context)
    }

    fun formatReadableSyncPath(uriOrPath: String, displayName: String = ""): String {
        val trimmed = uriOrPath.trim()
        if (trimmed.isEmpty()) return ""
        if (trimmed.startsWith("/")) return trimmed
        val decoded = runCatching { Uri.decode(trimmed) }.getOrDefault(trimmed)
        val primaryMarker = "/document/primary:"
        val pIdx = decoded.indexOf(primaryMarker)
        if (pIdx >= 0) {
            val rel = decoded.substring(pIdx + primaryMarker.length).trimStart('/')
            return if (rel.isNotEmpty()) "/storage/emulated/0/$rel" else "/storage/emulated/0"
        }
        val docMarker = "/document/"
        val dIdx = decoded.indexOf(docMarker)
        if (dIdx >= 0) {
            val docId = decoded.substring(dIdx + docMarker.length)
            if (docId.contains("/") || docId.contains(":")) {
                val colonIdx = docId.indexOf(':')
                if (colonIdx > 0 && colonIdx < docId.length - 1) {
                    val vol = docId.substring(0, colonIdx)
                    val rel = docId.substring(colonIdx + 1).trimStart('/')
                    return when {
                        vol.equals("home", ignoreCase = true) -> "/storage/emulated/0/Documents/$rel"
                        vol.equals("raw", ignoreCase = true) -> "/$rel"
                        else -> "/storage/$vol/$rel"
                    }
                }
            }
        }
        return if (displayName.isNotBlank() && !decoded.contains(displayName)) {
            "$displayName ($decoded)"
        } else {
            decoded
        }
    }

    fun setSyncAutoOverwriteConflicts(context: Context, enabled: Boolean): SyncConfig {
        prefs(context).edit().putBoolean(KEY_SYNC_AUTO_OVERWRITE_CONFLICTS, enabled).apply()
        return loadSyncConfig(context)
    }

    fun setAutoSwitchByNetwork(context: Context, enabled: Boolean): SyncConfig {
        prefs(context).edit().putBoolean(KEY_AUTO_SWITCH_NETWORK, enabled).apply()
        return loadSyncConfig(context)
    }

    fun sha256Hex(text: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun computeLocalFingerprint(context: Context, parts: ConfigParts): String {
        val ui = CoreState.state.value
        val payload = listOf(
            normYaml(parts.base),
            normYaml(parts.proxies),
            normYaml(parts.rules),
            ui.routingMode.key,
            ui.multiProxyMode.key,
            ui.globalProxyGroup,
            ui.globalProxyChain.joinToString(",")
        ).joinToString("\n===\n")
        return sha256Hex(payload)
    }

    fun markSyncedState(context: Context, fileHash: String, localFingerprint: String) {
        lastKnownFileHash = fileHash
        lastKnownLocalFp = localFingerprint
        prefs(context).edit()
            .putString(KEY_LAST_SYNCED_FILE_HASH, fileHash)
            .putString(KEY_LAST_SYNCED_LOCAL_FP, localFingerprint)
            .commit()
    }

    fun extractProfileYamlFromBundle(rawJson: String, deviceName: String, activeProfileId: String = ""): String {
        return runCatching {
            val col = parseCollectionJson(JSONObject(rawJson))
            if (col.profiles.isEmpty()) return ""
            val prof = resolveProfileForDevice(col, deviceName, activeProfileId)
            val rawParts = prof.toConfigParts()
            val (patchedProxies, _) = applyProxyPatchesForProfile(
                proxiesYaml = rawParts.proxies,
                patches = col.proxyPatches,
                profileId = prof.id,
                profileName = prof.name,
                deviceName = deviceName
            )
            rawParts.copy(proxies = patchedProxies).combineToConfigYaml()
        }.getOrDefault("")
    }

    fun checkExternalSync(context: Context, currentParts: ConfigParts): ExternalSyncCheckResult = synchronized(syncIoLock) {
        val sync = loadSyncConfig(context)
        if (!sync.autoSyncOnSave || sync.syncUri.isBlank()) return ExternalSyncCheckResult.NoChange
        val readRes = readFromTarget(context, sync.syncUri)
        if (readRes.isFailure) {
            return ExternalSyncCheckResult.Error(
                readRes.exceptionOrNull()?.message?.takeIf { it.isNotBlank() } ?: "файл недоступен"
            )
        }
        val raw = readRes.getOrNull().orEmpty()
        if (raw.isBlank()) return ExternalSyncCheckResult.Error("файл пуст")
        val validJson = runCatching { JSONObject(raw) }.isSuccess
        if (!validJson) return ExternalSyncCheckResult.Error("некорректный JSON-файл")
        val extHash = sha256Hex(raw)
        val sp = prefs(context)
        val prevFileHash = lastKnownFileHash ?: sp.getString(KEY_LAST_SYNCED_FILE_HASH, null)
        val currentLocalFp = computeLocalFingerprint(context, currentParts)
        if (prevFileHash != null && extHash == prevFileHash) {
            return ExternalSyncCheckResult.NoChange
        }

        val extYaml = extractProfileYamlFromBundle(raw, sync.deviceName, sync.activeProfileId)
        if (extYaml.isBlank()) {
            mergeExternalSyncHistoryOnly(context, raw)
            markSyncedState(context, extHash, currentLocalFp)
            return ExternalSyncCheckResult.NoChange
        }

        val localYaml = currentParts.combineToConfigYaml()
        if (normYaml(extYaml) == normYaml(localYaml)) {
            mergeExternalSyncHistoryOnly(context, raw)
            markSyncedState(context, extHash, currentLocalFp)
            return ExternalSyncCheckResult.NoChange
        }

        val prevLocalFp = lastKnownLocalFp ?: sp.getString(KEY_LAST_SYNCED_LOCAL_FP, null)
        val hasLocalUnsynced = prevLocalFp != null && prevLocalFp != currentLocalFp

        return if (!hasLocalUnsynced || sync.syncAutoOverwriteConflicts) {
            ExternalSyncCheckResult.PullClean(rawJson = raw, externalYaml = extYaml, externalHash = extHash)
        } else {
            ExternalSyncCheckResult.Conflict(
                AndroidSyncConflict(
                    syncUri = sync.syncUri,
                    displayName = sync.syncDisplayName.ifBlank { sync.syncUri },
                    localYaml = localYaml,
                    externalYaml = extYaml,
                    rawJson = raw,
                    externalHash = extHash
                )
            )
        }
    }

    fun exportJsonToDownloads(context: Context, jsonText: String): Result<String> = runCatching {
        val stamp = SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date())
        val fileName = "mwExtendedRoutes-backup-$stamp.json"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                put(MediaStore.Downloads.MIME_TYPE, "application/json")
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: error("Не удалось создать файл в Загрузках")
            resolver.openOutputStream(uri)?.use { out ->
                out.write(jsonText.toByteArray(Charsets.UTF_8))
            } ?: error("Нет доступа на запись в Загрузки")
            values.clear()
            values.put(MediaStore.Downloads.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            "Downloads/$fileName"
        } else {
            @Suppress("DEPRECATION")
            val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                ?: context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
                ?: context.filesDir
            if (!dir.exists()) dir.mkdirs()
            val outFile = File(dir, fileName)
            outFile.writeText(jsonText, Charsets.UTF_8)
            outFile.absolutePath
        }
    }

    fun recordSyncStatus(
        context: Context,
        status: String,
        timestampMs: Long = System.currentTimeMillis(),
        errorMsg: String = ""
    ): SyncConfig {
        val ed = prefs(context).edit()
            .putLong(KEY_LAST_SYNC_MS, timestampMs)
            .putString(KEY_LAST_SYNC_STATUS, status)
        if (errorMsg.isBlank()) {
            ed.remove(KEY_LAST_SYNC_ERROR)
        } else {
            ed.putString(KEY_LAST_SYNC_ERROR, errorMsg.trim())
        }
        ed.apply()
        return loadSyncConfig(context)
    }

    fun formatTimestamp(ms: Long): String {
        if (ms <= 0L) return "никогда"
        return timeFmt.format(Date(ms))
    }

    fun resolveDisplayName(context: Context, uri: Uri): String {
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) {
                        val name = cursor.getString(idx)
                        if (!name.isNullOrBlank()) return name
                    }
                }
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/')?.ifBlank { uri.toString() } ?: uri.toString()
    }

    private fun storeFile(context: Context): File = File(context.filesDir, STORE_FILE_NAME)

    fun ensureInitialized(context: Context, currentParts: ConfigParts): Pair<ProfileCollection, SyncConfig> {
        val existing = loadCollection(context)
        val sync = loadSyncConfig(context)
        val defaultProfileTitle = "Профиль ${sync.deviceName}"
        if (existing != null && existing.profiles.isNotEmpty()) {
            val migratedProfiles = existing.profiles.map { p ->
                if ((p.id.startsWith("default-") || existing.profiles.size == 1) &&
                    (p.name == "Основной" || p.name == "Основной профиль")
                ) {
                    p.copy(name = defaultProfileTitle)
                } else {
                    p
                }
            }
            val effectiveCollection = if (migratedProfiles != existing.profiles) {
                val updated = existing.copy(profiles = migratedProfiles, updatedAtMs = System.currentTimeMillis())
                saveCollection(context, updated)
                updated
            } else {
                existing
            }
            val activeValid = effectiveCollection.profiles.any { it.id == sync.activeProfileId }
            if (!activeValid) {
                val chosen = resolveProfileForDevice(effectiveCollection, sync.deviceName)
                prefs(context).edit().putString(KEY_ACTIVE_PROFILE_ID, chosen.id).apply()
                return effectiveCollection to loadSyncConfig(context)
            }
            return effectiveCollection to sync
        }

        val uiState = CoreState.state.value
        val bye = ByeDpiPrefs.load(context)
        val initialId = "default-" + UUID.randomUUID().toString().take(8)
        val initialProfile = AppProfile(
            id = initialId,
            name = defaultProfileTitle,
            deviceNames = listOf(sync.deviceName),
            networkTrigger = NetworkTrigger.ANY,
            wifiSsids = emptyList(),
            baseYaml = currentParts.base,
            proxiesYaml = currentParts.proxies,
            rulesYaml = currentParts.rules,
            routingMode = uiState.routingMode,
            multiProxyMode = uiState.multiProxyMode,
            globalProxyGroup = uiState.globalProxyGroup,
            globalProxyChain = uiState.globalProxyChain,
            globalSelectedAppsOnly = uiState.globalSelectedAppsOnly,
            byeDpiEnabled = bye.enabled,
            byeDpiArgs = bye.args,
            byeDpiSni = bye.selectedSni,
            updatedAtMs = System.currentTimeMillis()
        )
        val col = ProfileCollection(
            schemaVersion = 1,
            profiles = listOf(initialProfile),
            deviceBindings = mapOf(sync.deviceName to initialId),
            updatedAtMs = System.currentTimeMillis()
        )
        saveCollection(context, col)
        prefs(context).edit().putString(KEY_ACTIVE_PROFILE_ID, initialId).apply()
        return col to loadSyncConfig(context)
    }

    fun loadCollection(context: Context): ProfileCollection? {
        val f = storeFile(context)
        if (!f.exists()) return null
        return runCatching {
            parseCollectionJson(JSONObject(f.readText()))
        }.getOrNull()
    }

    fun saveCollection(context: Context, collection: ProfileCollection) {
        val json = serializeCollectionJson(collection).toString(2)
        val target = storeFile(context)
        val tmp = File(context.filesDir, "$STORE_FILE_NAME.tmp")
        tmp.writeText(json)
        if (!tmp.renameTo(target)) {
            target.writeText(json)
            tmp.delete()
        }
    }

    fun snapshotCurrentIntoActiveProfile(
        context: Context,
        parts: ConfigParts,
        triggerAutoSync: Boolean = true,
        bumpTimestamp: Boolean = true
    ): ProfileCollection = synchronized(syncIoLock) {
        val (col, sync) = ensureInitialized(context, parts)
        val uiState = CoreState.state.value
        val bye = ByeDpiPrefs.load(context)
        val now = System.currentTimeMillis()
        val updatedProfiles = col.profiles.map { p ->
            if (p.id == sync.activeProfileId) {
                p.copy(
                    baseYaml = parts.base,
                    proxiesYaml = parts.proxies,
                    rulesYaml = parts.rules,
                    routingMode = uiState.routingMode,
                    multiProxyMode = uiState.multiProxyMode,
                    globalProxyGroup = uiState.globalProxyGroup,
                    globalProxyChain = uiState.globalProxyChain,
                    globalSelectedAppsOnly = uiState.globalSelectedAppsOnly,
                    byeDpiEnabled = bye.enabled,
                    byeDpiArgs = bye.args,
                    byeDpiSni = bye.selectedSni,
                    updatedAtMs = if (bumpTimestamp) now else p.updatedAtMs
                )
            } else p
        }
        val nextBindings = if (sync.activeProfileId.isNotBlank() && col.deviceBindings[sync.deviceName] != sync.activeProfileId) {
            col.deviceBindings + (sync.deviceName to sync.activeProfileId)
        } else {
            col.deviceBindings
        }
        val activeProfName = updatedProfiles.firstOrNull { it.id == sync.activeProfileId }?.name
            ?: updatedProfiles.firstOrNull()?.name
            ?: "Профиль ${sync.deviceName}"
        val nextHistory = if (bumpTimestamp || triggerAutoSync) {
            prependSyncHistoryEntry(col.syncHistory, activeProfName, sync.deviceName, now)
        } else {
            col.syncHistory
        }
        val next = col.copy(
            profiles = updatedProfiles,
            deviceBindings = nextBindings,
            syncHistory = nextHistory,
            updatedAtMs = if (bumpTimestamp) now else col.updatedAtMs
        )
        saveCollection(context, next)
        if (triggerAutoSync && sync.autoSyncOnSave && sync.syncUri.isNotBlank()) {
            runCatching {
                val payload = exportSharedBundleJson(context, includeFullBackup = true, bumpTimestamp = false)
                writeToTarget(context, sync.syncUri, payload).onSuccess {
                    val onDiskHash = readFromTarget(context, sync.syncUri).getOrNull()?.let { sha256Hex(it) } ?: sha256Hex(payload)
                    markSyncedState(context, onDiskHash, computeLocalFingerprint(context, parts))
                    recordSyncStatus(context, "Автосохранено", now, errorMsg = "")
                }.onFailure { err ->
                    val errText = err.message?.takeIf { it.isNotBlank() } ?: "IO"
                    recordSyncStatus(context, "Ошибка автозаписи: $errText", now, errorMsg = "ошибка записи: $errText")
                }
            }.onFailure { err ->
                val errText = err.message?.takeIf { it.isNotBlank() } ?: "IO"
                recordSyncStatus(context, "Ошибка автозаписи: $errText", now, errorMsg = "ошибка записи: $errText")
            }
        }
        return next
    }

    fun createProfile(
        context: Context,
        name: String,
        sourceParts: ConfigParts,
        deviceNames: List<String>,
        networkTrigger: NetworkTrigger,
        wifiSsids: List<String>,
        bindCurrentDevice: Boolean
    ): Pair<ProfileCollection, AppProfile> {
        val (col, sync) = ensureInitialized(context, sourceParts)
        val uiState = CoreState.state.value
        val bye = ByeDpiPrefs.load(context)
        val now = System.currentTimeMillis()
        val created = AppProfile(
            id = "prof-" + UUID.randomUUID().toString().take(8),
            name = name.trim().ifEmpty { "Профиль ${col.profiles.size + 1}" },
            deviceNames = deviceNames.map { it.trim() }.filter { it.isNotEmpty() }.distinct(),
            networkTrigger = networkTrigger,
            wifiSsids = wifiSsids.map { it.trim() }.filter { it.isNotEmpty() }.distinct(),
            baseYaml = sourceParts.base,
            proxiesYaml = sourceParts.proxies,
            rulesYaml = sourceParts.rules,
            routingMode = uiState.routingMode,
            globalProxyGroup = uiState.globalProxyGroup,
            globalProxyChain = uiState.globalProxyChain,
            globalSelectedAppsOnly = uiState.globalSelectedAppsOnly,
            byeDpiEnabled = bye.enabled,
            byeDpiArgs = bye.args,
            byeDpiSni = bye.selectedSni,
            updatedAtMs = now
        )
        val nextBindings = if (bindCurrentDevice) {
            col.deviceBindings + (sync.deviceName to created.id)
        } else {
            col.deviceBindings
        }
        val next = col.copy(
            profiles = col.profiles + created,
            deviceBindings = nextBindings,
            syncHistory = prependSyncHistoryEntry(col.syncHistory, created.name, sync.deviceName, now),
            updatedAtMs = now
        )
        saveCollection(context, next)
        maybeAutoWriteSharedFile(context)
        return next to created
    }

    fun updateProfileMeta(
        context: Context,
        profileId: String,
        name: String,
        deviceNames: List<String>,
        networkTrigger: NetworkTrigger,
        wifiSsids: List<String>,
        bindCurrentDevice: Boolean
    ): ProfileCollection {
        val currentParts = ConfigHistoryManager.loadOrMigrate(context.filesDir).parts
        val (col, sync) = ensureInitialized(context, currentParts)
        val now = System.currentTimeMillis()
        val updated = col.profiles.map { p ->
            if (p.id == profileId) {
                p.copy(
                    name = name.trim().ifEmpty { p.name },
                    deviceNames = deviceNames.map { it.trim() }.filter { it.isNotEmpty() }.distinct(),
                    networkTrigger = networkTrigger,
                    wifiSsids = wifiSsids.map { it.trim() }.filter { it.isNotEmpty() }.distinct(),
                    updatedAtMs = now
                )
            } else p
        }
        val nextBindings = if (bindCurrentDevice) {
            col.deviceBindings + (sync.deviceName to profileId)
        } else {
            col.deviceBindings
        }
        val targetName = updated.firstOrNull { it.id == profileId }?.name ?: name.trim()
        val next = col.copy(
            profiles = updated,
            deviceBindings = nextBindings,
            syncHistory = prependSyncHistoryEntry(col.syncHistory, targetName, sync.deviceName, now),
            updatedAtMs = now
        )
        saveCollection(context, next)
        maybeAutoWriteSharedFile(context)
        return next
    }

    fun bindProfileToCurrentDevice(context: Context, profileId: String): ProfileCollection {
        val currentParts = ConfigHistoryManager.loadOrMigrate(context.filesDir).parts
        val (col, sync) = ensureInitialized(context, currentParts)
        val now = System.currentTimeMillis()
        val targetName = col.profiles.firstOrNull { it.id == profileId }?.name ?: "Профиль ${sync.deviceName}"
        val next = col.copy(
            deviceBindings = col.deviceBindings + (sync.deviceName to profileId),
            syncHistory = prependSyncHistoryEntry(col.syncHistory, targetName, sync.deviceName, now),
            updatedAtMs = now
        )
        saveCollection(context, next)
        maybeAutoWriteSharedFile(context)
        return next
    }

    fun deleteProfile(context: Context, profileId: String): ProfileCollection? {
        val currentParts = ConfigHistoryManager.loadOrMigrate(context.filesDir).parts
        val (col, sync) = ensureInitialized(context, currentParts)
        if (col.profiles.size <= 1) return null
        val remaining = col.profiles.filterNot { it.id == profileId }
        if (remaining.isEmpty()) return null
        val cleanedBindings = col.deviceBindings.filterValues { it != profileId }
        val now = System.currentTimeMillis()
        val activeName = remaining.firstOrNull { it.id == sync.activeProfileId }?.name ?: remaining.first().name
        val next = col.copy(
            profiles = remaining,
            deviceBindings = cleanedBindings,
            syncHistory = prependSyncHistoryEntry(col.syncHistory, activeName, sync.deviceName, now),
            updatedAtMs = now
        )
        saveCollection(context, next)
        if (sync.activeProfileId == profileId) {
            prefs(context).edit().putString(KEY_ACTIVE_PROFILE_ID, remaining.first().id).commit()
        }
        maybeAutoWriteSharedFile(context)
        return next
    }

    fun activateProfile(
        context: Context,
        profileId: String,
        saveCurrentFirst: Boolean = true,
        currentPartsOverride: ConfigParts? = null
    ): AppProfile? {
        val currentParts = currentPartsOverride ?: ConfigHistoryManager.loadOrMigrate(context.filesDir).parts
        val col = if (saveCurrentFirst) {
            snapshotCurrentIntoActiveProfile(context, currentParts, triggerAutoSync = false)
        } else {
            ensureInitialized(context, currentParts).first
        }
        val target = col.profiles.firstOrNull { it.id == profileId } ?: return null
        val sync = loadSyncConfig(context)
        prefs(context).edit().putString(KEY_ACTIVE_PROFILE_ID, target.id).commit()

        val rawParts = target.toConfigParts()
        val (patchedProxies, _) = applyProxyPatchesForProfile(
            proxiesYaml = rawParts.proxies,
            patches = col.proxyPatches,
            profileId = target.id,
            profileName = target.name,
            deviceName = sync.deviceName
        )
        val nextParts = rawParts.copy(proxies = patchedProxies)
        val prevParts = ConfigHistoryManager.loadOrMigrate(context.filesDir).parts
        if (normYaml(nextParts.combineToConfigYaml()) != normYaml(prevParts.combineToConfigYaml())) {
            ConfigHistoryManager.saveParts(context.filesDir, nextParts, "Профиль: ${target.name}", isNamed = false)
        }
        CoreState.setRoutingMode(context, target.routingMode)
        CoreState.setMultiProxyMode(context, target.multiProxyMode)
        CoreState.setGlobalProxyGroup(context, target.globalProxyGroup)
        CoreState.setGlobalProxyChain(context, target.globalProxyChain)
        CoreState.setGlobalSelectedAppsOnly(context, target.globalSelectedAppsOnly)
        ByeDpiPrefs.save(
            context,
            ByeDpiSettings(
                enabled = target.byeDpiEnabled,
                args = target.byeDpiArgs,
                selectedSni = target.byeDpiSni
            )
        )
        if (col.deviceBindings[sync.deviceName] != target.id) {
            saveCollection(
                context,
                col.copy(deviceBindings = col.deviceBindings + (sync.deviceName to target.id))
            )
        }
        return target
    }

    fun resolveProfileForDevice(
        collection: ProfileCollection,
        deviceName: String,
        activeProfileId: String = ""
    ): AppProfile {
        val boundId = collection.deviceBindings.entries
            .firstOrNull { it.key.equals(deviceName, ignoreCase = true) }
            ?.value
        if (!boundId.isNullOrBlank()) {
            collection.profiles.firstOrNull { it.id == boundId }?.let { return it }
        }
        collection.profiles.firstOrNull { p ->
            p.deviceNames.any { it.equals(deviceName, ignoreCase = true) }
        }?.let { return it }
        if (activeProfileId.isNotBlank()) {
            collection.profiles.firstOrNull { it.id == activeProfileId }?.let { return it }
        }
        return collection.profiles.first()
    }

    fun resolveProfileForDeviceAndNetwork(
        collection: ProfileCollection,
        deviceName: String,
        isWifi: Boolean,
        wifiSsid: String = ""
    ): AppProfile? {
        if (collection.profiles.isEmpty()) return null
        val cleanSsid = wifiSsid.trim().removePrefix("\"").removeSuffix("\"")
        val matchesDevice: (AppProfile) -> Boolean = { p ->
            p.deviceNames.isEmpty() || p.deviceNames.any { it.equals(deviceName, ignoreCase = true) }
        }
        val exactDevice: (AppProfile) -> Boolean = { p ->
            p.deviceNames.any { it.equals(deviceName, ignoreCase = true) }
        }

        // 1. Точное совпадение по SSID (если Wi-Fi)
        if (isWifi && cleanSsid.isNotEmpty() && !cleanSsid.equals("<unknown ssid>", ignoreCase = true)) {
            collection.profiles.firstOrNull { p ->
                exactDevice(p) && p.wifiSsids.any { it.equals(cleanSsid, ignoreCase = true) }
            }?.let { return it }
            collection.profiles.firstOrNull { p ->
                matchesDevice(p) && p.wifiSsids.any { it.equals(cleanSsid, ignoreCase = true) }
            }?.let { return it }
        }

        // 2. Совпадение по типу сети (Wi-Fi / Мобильная) с приоритетом привязки к этому устройству
        val wantedTrigger = if (isWifi) NetworkTrigger.WIFI else NetworkTrigger.MOBILE
        collection.profiles.firstOrNull { p ->
            exactDevice(p) && p.networkTrigger == wantedTrigger
        }?.let { return it }
        collection.profiles.firstOrNull { p ->
            matchesDevice(p) && p.networkTrigger == wantedTrigger
        }?.let { return it }

        // 3. Фоллбэк на дефолтный профиль устройства
        return resolveProfileForDevice(collection, deviceName)
    }

    fun exportSharedBundleJson(
        context: Context,
        includeFullBackup: Boolean,
        bumpTimestamp: Boolean = false
    ): String = synchronized(syncIoLock) {
        val currentParts = ConfigHistoryManager.loadOrMigrate(context.filesDir).parts
        val col0 = snapshotCurrentIntoActiveProfile(
            context,
            currentParts,
            triggerAutoSync = false,
            bumpTimestamp = bumpTimestamp
        )
        val sync = loadSyncConfig(context)
        val activeProfName = col0.profiles.firstOrNull { it.id == sync.activeProfileId }?.name
            ?: col0.profiles.firstOrNull()?.name
            ?: "Профиль ${sync.deviceName}"
        val diskHistory = runCatching {
            if (sync.syncUri.isNotBlank()) {
                readFromTarget(context, sync.syncUri).getOrNull()?.let { raw ->
                    parseSyncHistoryArray(JSONObject(raw).optJSONArray("syncHistory"))
                } ?: emptyList()
            } else emptyList()
        }.getOrDefault(emptyList())
        val updatedHistory = prependSyncHistoryEntry(
            existing = mergeSyncHistoryLists(col0.syncHistory, diskHistory),
            profileName = activeProfName,
            deviceName = sync.deviceName,
            timestampMs = System.currentTimeMillis()
        )
        val col = if (updatedHistory != col0.syncHistory) {
            val withHist = col0.copy(syncHistory = updatedHistory)
            saveCollection(context, withHist)
            withHist
        } else col0
        val root = serializeCollectionJson(col)
        root.put("format", "mwExtendedRoutes-config-bundle")
        root.put("exportedAtMs", System.currentTimeMillis())
        root.put("sourcePlatform", "android")
        root.put("sourceDevice", sync.deviceName)
        root.put("lastModifiedByProfile", activeProfName)
        root.put("lastModifiedByDevice", sync.deviceName)

        if (includeFullBackup) {
            val extras = JSONObject()
            val pwdttArr = JSONArray()
            PwdttPrefs.loadProfiles(context).forEach { p ->
                pwdttArr.put(
                    JSONObject().apply {
                        put("id", p.id)
                        put("proxyName", p.proxyName)
                        put("groupName", p.groupName)
                        put("localPort", p.localPort)
                        put("peerAddr", p.peerAddr)
                        put("password", p.password)
                        put("hashes", JSONArray(p.hashes))
                        put("deviceId", p.deviceId)
                        put("workers", p.workers)
                        put("obfsMode", p.obfsMode)
                        put("turnTcp", p.turnTcp)
                        put("enabled", p.enabled)
                        put("rawLink", p.rawLink)
                    }
                )
            }
            extras.put("pwdttProfiles", pwdttArr)

            val customPresetsArr = JSONArray()
            ByeDpiPrefs.loadCustomPresets(context).forEach { pr ->
                customPresetsArr.put(
                    JSONObject().apply {
                        put("title", pr.title)
                        put("args", pr.args)
                    }
                )
            }
            extras.put("byeDpiCustomPresets", customPresetsArr)
            extras.put("byeDpiSniList", JSONArray(ByeDpiPrefs.loadSniList(context)))
            extras.put("byeDpiDisabledSni", JSONArray(ByeDpiPrefs.loadDisabledSniSet(context).toList()))
            extras.put("byeDpiFavoriteSni", JSONArray(ByeDpiPrefs.loadFavoriteSniSet(context).toList()))
            extras.put("subscriptions", SubscriptionManager.serializeSubscriptionsArray(SubscriptionManager.loadSubscriptions(context)))

            val uiState = CoreState.state.value
            extras.put(
                "systemSettings",
                JSONObject().apply {
                    put("lanBypassEnabled", uiState.lanBypassEnabled)
                    put("autoStartOnOpen", uiState.autoStartOnOpen)
                    put("autoStartOnBoot", uiState.autoStartOnBoot)
                    put("autoCheckUpdates", uiState.autoCheckUpdates)
                    put("autoSwitchByNetwork", sync.autoSwitchByNetwork)
                    put("themeMode", uiState.themeMode.key)
                    put("accentColorHex", uiState.accentColorHex)
                    put("accentColorHex2", uiState.accentColorHex2)
                    put("accentGradientEnabled", uiState.accentGradientEnabled)
                    put("accentButtonsStrength", uiState.accentButtonsStrength)
                    put("accentSurfacesStrength", uiState.accentSurfacesStrength)
                    put("uiScalePercent", uiState.uiScalePercent)
                    put("dnsEnhancedMode", uiState.dnsEnhancedMode.key)
                    put("multiProxyMode", uiState.multiProxyMode.key)
                    put("appsOnlyBlacklist", uiState.appsOnlyBlacklist)
                    put("appsOnlyProxyTarget", uiState.appsOnlyProxyTarget)
                    put("appsOnlyBlacklistPackages", JSONArray(uiState.appsOnlyBlacklistPackages))
                    put("topologySimTargets", JSONArray(uiState.topologySimTargets))
                    put("topologySimEnabled", uiState.topologySimEnabled)
                    put("geoAutoUpdateDays", uiState.geoAutoUpdateDays)
                }
            )
            val tgWs = TgWsPrefs.load(context)
            extras.put(
                "tgWsSettings",
                JSONObject().apply {
                    put("enabled", tgWs.enabled)
                    put("port", tgWs.port)
                    put("dcIps", tgWs.dcIps)
                    put("verbose", tgWs.verbose)
                }
            )
            root.put("backupExtras", extras)
        }
        return root.toString(2)
    }

    fun importSharedBundleJson(
        context: Context,
        rawJson: String,
        mergeProfiles: Boolean
    ): Result<ImportBundleResult> = synchronized(syncIoLock) {
        runCatching {
            val root = JSONObject(rawJson)
            val importedCol = parseCollectionJson(root)
            require(importedCol.profiles.isNotEmpty()) { "В файле не найдено ни одного профиля" }

            val currentParts = ConfigHistoryManager.loadOrMigrate(context.filesDir).parts
            val (localCol, sync) = ensureInitialized(context, currentParts)

            val mergedProfiles = if (mergeProfiles) {
                val byId = linkedMapOf<String, AppProfile>()
                localCol.profiles.forEach { byId[it.id] = it }
                importedCol.profiles.forEach { inc ->
                    val prev = byId[inc.id]
                    if (prev == null || inc.updatedAtMs >= prev.updatedAtMs) {
                        byId[inc.id] = inc
                    }
                }
                byId.values.toList()
            } else {
                importedCol.profiles
            }

            val mergedBindings = linkedMapOf<String, String>()
            if (mergeProfiles) mergedBindings.putAll(localCol.deviceBindings)
            mergedBindings.putAll(importedCol.deviceBindings)

            // Если в импортируемом файле не было привязки для текущего Android-устройства,
            // а локальная привязка указывает на авто생성 дефолт (который отсутствовал во внешнем файле),
            // выбираем импортированный профиль из внешнего файла и привязываем устройство к нему.
            val importedHasDeviceBinding = importedCol.deviceBindings.keys.any {
                it.equals(sync.deviceName, ignoreCase = true)
            } || importedCol.profiles.any { p ->
                p.deviceNames.any { it.equals(sync.deviceName, ignoreCase = true) }
            }
            val localBoundId = localCol.deviceBindings.entries
                .firstOrNull { it.key.equals(sync.deviceName, ignoreCase = true) }
                ?.value
            val importedContainsLocalBound = !localBoundId.isNullOrBlank() &&
                importedCol.profiles.any { it.id == localBoundId }
            if (!importedHasDeviceBinding && !importedContainsLocalBound) {
                val bestImported = importedCol.profiles.maxByOrNull { it.updatedAtMs }
                    ?: importedCol.profiles.first()
                mergedBindings[sync.deviceName] = bestImported.id
            }

            val mergedPatches = if (mergeProfiles) {
                mergeProxyPatchLists(localCol.proxyPatches, importedCol.proxyPatches)
            } else {
                importedCol.proxyPatches
            }

            val mergedHistory = mergeSyncHistoryLists(localCol.syncHistory, importedCol.syncHistory)

            val finalCol = ProfileCollection(
                schemaVersion = 1,
                profiles = mergedProfiles,
                deviceBindings = mergedBindings,
                proxyPatches = mergedPatches,
                syncHistory = mergedHistory,
                updatedAtMs = System.currentTimeMillis()
            )
            saveCollection(context, finalCol)

            var restoredExtras = false
            val extras = root.optJSONObject("backupExtras")
            if (extras != null) {
                restoredExtras = true
                extras.optJSONArray("pwdttProfiles")?.let { arr ->
                    val list = mutableListOf<PwdttProfile>()
                    for (i in 0 until arr.length()) {
                        val o = arr.optJSONObject(i) ?: continue
                        val hashesArr = o.optJSONArray("hashes")
                        val hashes = mutableListOf<String>()
                        if (hashesArr != null) {
                            for (h in 0 until hashesArr.length()) {
                                hashesArr.optString(h).trim().takeIf { it.isNotEmpty() }?.let { hashes.add(it) }
                            }
                        }
                        val pName = o.optString("proxyName").trim()
                        if (pName.isNotEmpty()) {
                            list.add(
                                PwdttProfile(
                                    id = o.optString("id").ifBlank { UUID.randomUUID().toString() },
                                    proxyName = pName,
                                    groupName = o.optString("groupName").ifBlank { "Proxy-$pName" },
                                    localPort = o.optInt("localPort", PwdttPrefs.DEFAULT_FIRST_PORT),
                                    peerAddr = o.optString("peerAddr"),
                                    password = o.optString("password"),
                                    hashes = hashes,
                                    deviceId = o.optString("deviceId").ifBlank { UUID.randomUUID().toString() },
                                    workers = o.optInt("workers", 18),
                                    obfsMode = o.optString("obfsMode", "audio"),
                                    turnTcp = o.optBoolean("turnTcp", false),
                                    enabled = o.optBoolean("enabled", true),
                                    rawLink = o.optString("rawLink")
                                )
                            )
                        }
                    }
                    if (list.isNotEmpty()) {
                        PwdttPrefs.saveProfiles(context, list)
                    }
                }
                extras.optJSONArray("byeDpiCustomPresets")?.let { arr ->
                    for (i in 0 until arr.length()) {
                        val o = arr.optJSONObject(i) ?: continue
                        val title = o.optString("title").trim()
                        val args = o.optString("args").trim()
                        if (title.isNotEmpty() && args.isNotEmpty()) {
                            ByeDpiPrefs.saveCustomPreset(context, title, args)
                        }
                    }
                }
                extras.optJSONArray("byeDpiSniList")?.let { arr ->
                    for (i in 0 until arr.length()) {
                        val s = arr.optString(i).trim()
                        if (s.isNotEmpty()) ByeDpiPrefs.addCustomSni(context, s)
                    }
                }
                extras.optJSONArray("byeDpiFavoriteSni")?.let { arr ->
                    val currentFavs = ByeDpiPrefs.loadFavoriteSniSet(context)
                    for (i in 0 until arr.length()) {
                        val s = arr.optString(i).trim()
                        if (s.isNotEmpty() && s !in currentFavs) {
                            ByeDpiPrefs.toggleFavoriteSni(context, s)
                        }
                    }
                }
                extras.optJSONArray("subscriptions")?.let { arr ->
                    val subs = SubscriptionManager.parseSubscriptionsArray(arr)
                    if (subs.isNotEmpty()) {
                        SubscriptionManager.saveSubscriptions(context, subs)
                    }
                }
                extras.optJSONObject("systemSettings")?.let { sys ->
                    if (sys.has("lanBypassEnabled")) CoreState.setLanBypassEnabled(context, sys.optBoolean("lanBypassEnabled", true))
                    if (sys.has("autoStartOnOpen")) CoreState.setAutoStartOnOpen(context, sys.optBoolean("autoStartOnOpen", false))
                    if (sys.has("autoStartOnBoot")) CoreState.setAutoStartOnBoot(context, sys.optBoolean("autoStartOnBoot", false))
                    if (sys.has("autoCheckUpdates")) CoreState.setAutoCheckUpdates(context, sys.optBoolean("autoCheckUpdates", true))
                    if (sys.has("autoSwitchByNetwork")) setAutoSwitchByNetwork(context, sys.optBoolean("autoSwitchByNetwork", false))
                    if (sys.has("themeMode")) CoreState.setThemeMode(context, AppThemeMode.fromKey(sys.optString("themeMode")))
                    if (sys.has("accentColorHex")) CoreState.setAccentColorHex(context, sys.optString("accentColorHex", ""))
                    if (sys.has("accentColorHex2")) CoreState.setAccentColorHex2(context, sys.optString("accentColorHex2", ""))
                    if (sys.has("accentGradientEnabled")) CoreState.setAccentGradientEnabled(context, sys.optBoolean("accentGradientEnabled", true))
                    if (sys.has("accentButtonsStrength")) {
                        CoreState.setAccentButtonsStrength(context, sys.optInt("accentButtonsStrength", CoreState.DEFAULT_ACCENT_BUTTONS_STRENGTH))
                    }
                    if (sys.has("accentSurfacesStrength")) {
                        CoreState.setAccentSurfacesStrength(context, sys.optInt("accentSurfacesStrength", CoreState.DEFAULT_ACCENT_SURFACES_STRENGTH))
                    }
                    if (sys.has("uiScalePercent")) {
                        CoreState.setUiScalePercent(context, sys.optInt("uiScalePercent", CoreState.DEFAULT_UI_SCALE_PERCENT))
                    }
                    if (sys.has("dnsEnhancedMode")) {
                        CoreState.setDnsEnhancedMode(context, DnsEnhancedMode.fromKey(sys.optString("dnsEnhancedMode")))
                    }
                    if (sys.has("multiProxyMode")) {
                        CoreState.setMultiProxyMode(context, MultiProxyMode.fromKey(sys.optString("multiProxyMode")))
                    }
                    if (sys.has("appsOnlyBlacklist")) {
                        CoreState.setAppsOnlyBlacklist(context, sys.optBoolean("appsOnlyBlacklist", false))
                    }
                    if (sys.has("appsOnlyProxyTarget")) {
                        CoreState.setAppsOnlyProxyTarget(context, sys.optString("appsOnlyProxyTarget", ""))
                    }
                    sys.optJSONArray("appsOnlyBlacklistPackages")?.let { arr ->
                        val pkgs = mutableListOf<String>()
                        for (i in 0 until arr.length()) {
                            arr.optString(i).trim().takeIf { it.isNotEmpty() }?.let { pkgs.add(it) }
                        }
                        CoreState.setAppsOnlyBlacklistPackages(context, pkgs)
                    }
                    sys.optJSONArray("topologySimTargets")?.let { arr ->
                        val sims = mutableListOf<String>()
                        for (i in 0 until arr.length()) {
                            arr.optString(i).trim().takeIf { it.isNotEmpty() }?.let { sims.add(it) }
                        }
                        CoreState.setTopologySimTargets(context, sims)
                    }
                    if (sys.has("topologySimEnabled")) {
                        CoreState.setTopologySimEnabled(context, sys.optBoolean("topologySimEnabled", true))
                    }
                    if (sys.has("geoAutoUpdateDays")) {
                        CoreState.setGeoAutoUpdateDays(context, sys.optInt("geoAutoUpdateDays", 0))
                    }
                }
                extras.optJSONObject("tgWsSettings")?.let { tg ->
                    TgWsPrefs.save(
                        context,
                        TgWsSettings(
                            enabled = tg.optBoolean("enabled", false),
                            port = tg.optInt("port", TgWsSettings.DEFAULT_PORT).coerceIn(1024, 65535),
                            dcIps = tg.optString("dcIps", TgWsSettings.DEFAULT_DC_IPS).ifBlank { TgWsSettings.DEFAULT_DC_IPS },
                            verbose = tg.optBoolean("verbose", false)
                        )
                    )
                }
            }

            val chosen = resolveProfileForDevice(finalCol, sync.deviceName, sync.activeProfileId)
            activateProfile(context, chosen.id, saveCurrentFirst = false)

            ImportBundleResult(
                collection = finalCol,
                selectedProfile = chosen,
                importedProfilesCount = importedCol.profiles.size,
                restoredBackupExtras = restoredExtras
            )
        }
    }

    fun writeToTarget(context: Context, uriOrPath: String, content: String): Result<Unit> = synchronized(syncIoLock) {
        runCatching {
            if (uriOrPath.startsWith("/")) {
                val f = File(uriOrPath)
                f.parentFile?.mkdirs()
                f.writeText(content, Charsets.UTF_8)
            } else {
                val uri = Uri.parse(uriOrPath)
                val resolver = context.contentResolver
                val stream = runCatching { resolver.openOutputStream(uri, "wt") }.getOrNull()
                    ?: runCatching { resolver.openOutputStream(uri, "rwt") }.getOrNull()
                    ?: runCatching { resolver.openOutputStream(uri, "w") }.getOrNull()
                    ?: resolver.openOutputStream(uri)
                    ?: error("Нет доступа на запись к выбранному файлу")
                stream.use { out ->
                    runCatching { (out as? java.io.FileOutputStream)?.channel?.truncate(0L) }
                    out.write(content.toByteArray(Charsets.UTF_8))
                    out.flush()
                }
            }
        }
    }

    fun readFromTarget(context: Context, uriOrPath: String): Result<String> = synchronized(syncIoLock) {
        runCatching {
            if (uriOrPath.startsWith("/")) {
                val f = File(uriOrPath)
                require(f.exists()) { "Файл не найден: $uriOrPath" }
                f.readText(Charsets.UTF_8)
            } else {
                val uri = Uri.parse(uriOrPath)
                val stream = context.contentResolver.openInputStream(uri)
                    ?: error("Нет доступа на чтение выбранного файла")
                stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            }
        }
    }

    private fun maybeAutoWriteSharedFile(context: Context): Unit = synchronized(syncIoLock) {
        val sync = loadSyncConfig(context)
        if (!sync.autoSyncOnSave || sync.syncUri.isBlank()) return
        val now = System.currentTimeMillis()
        runCatching {
            val currentParts = ConfigHistoryManager.loadOrMigrate(context.filesDir).parts
            val payload = exportSharedBundleJson(context, includeFullBackup = true, bumpTimestamp = false)
            writeToTarget(context, sync.syncUri, payload).onSuccess {
                val onDiskHash = readFromTarget(context, sync.syncUri).getOrNull()?.let { sha256Hex(it) } ?: sha256Hex(payload)
                markSyncedState(context, onDiskHash, computeLocalFingerprint(context, currentParts))
                recordSyncStatus(context, "Автосохранено", now, errorMsg = "")
            }.onFailure { err ->
                val errText = err.message?.takeIf { it.isNotBlank() } ?: "IO"
                recordSyncStatus(context, "Ошибка автозаписи: $errText", now, errorMsg = "ошибка записи: $errText")
            }
        }.onFailure { err ->
            val errText = err.message?.takeIf { it.isNotBlank() } ?: "IO"
            recordSyncStatus(context, "Ошибка автозаписи: $errText", now, errorMsg = "ошибка записи: $errText")
        }
        Unit
    }

    fun serializeSyncHistoryArray(entries: List<SyncHistoryEntry>): JSONArray {
        val arr = JSONArray()
        entries.take(MAX_SYNC_HISTORY).forEach { e ->
            arr.put(
                JSONObject().apply {
                    put("timestampMs", e.timestampMs)
                    put("profileName", e.profileName)
                    put("deviceName", e.deviceName)
                    put("platform", e.platform)
                }
            )
        }
        return arr
    }

    fun parseSyncHistoryArray(arr: JSONArray?): List<SyncHistoryEntry> {
        if (arr == null) return emptyList()
        val out = mutableListOf<SyncHistoryEntry>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val ts = o.optLong("timestampMs", 0L)
            val prof = o.optString("profileName", "").trim()
            val dev = o.optString("deviceName", "").trim()
            val plat = o.optString("platform", "").trim().ifBlank { "unknown" }
            if (ts > 0L && (prof.isNotEmpty() || dev.isNotEmpty())) {
                out.add(SyncHistoryEntry(ts, prof, dev, plat))
            }
        }
        return dedupAndLimitSyncHistory(out)
    }

    private fun dedupAndLimitSyncHistory(list: List<SyncHistoryEntry>): List<SyncHistoryEntry> {
        return list
            .sortedByDescending { it.timestampMs }
            .fold(mutableListOf<SyncHistoryEntry>()) { acc, item ->
                val dup = acc.any {
                    it.actorLabel.equals(item.actorLabel, ignoreCase = true) &&
                        kotlin.math.abs(it.timestampMs - item.timestampMs) < 1500L
                }
                if (!dup) acc.add(item)
                acc
            }
            .take(MAX_SYNC_HISTORY)
    }

    fun prependSyncHistoryEntry(
        existing: List<SyncHistoryEntry>,
        profileName: String,
        deviceName: String,
        timestampMs: Long = System.currentTimeMillis(),
        platform: String = "android"
    ): List<SyncHistoryEntry> {
        val base = dedupAndLimitSyncHistory(existing)
        val entry = SyncHistoryEntry(
            timestampMs = timestampMs,
            profileName = profileName.trim(),
            deviceName = deviceName.trim(),
            platform = platform
        )
        val top = base.firstOrNull()
        val combined = if (top != null &&
            top.actorLabel.equals(entry.actorLabel, ignoreCase = true) &&
            kotlin.math.abs(timestampMs - top.timestampMs) < 2500L
        ) {
            listOf(entry) + base.drop(1)
        } else {
            listOf(entry) + base
        }
        return dedupAndLimitSyncHistory(combined)
    }

    fun mergeSyncHistoryLists(
        local: List<SyncHistoryEntry>,
        incoming: List<SyncHistoryEntry>
    ): List<SyncHistoryEntry> = dedupAndLimitSyncHistory(incoming + local)

    fun mergeExternalSyncHistoryOnly(context: Context, rawJson: String): ProfileCollection? = runCatching {
        val root = JSONObject(rawJson)
        val incoming = parseCollectionJson(root).syncHistory
        if (incoming.isEmpty()) return@runCatching loadCollection(context)
        val local = loadCollection(context) ?: return@runCatching null
        val merged = mergeSyncHistoryLists(local.syncHistory, incoming)
        if (merged != local.syncHistory) {
            val updated = local.copy(syncHistory = merged)
            saveCollection(context, updated)
            updated
        } else {
            local
        }
    }.getOrNull()

    private fun serializeCollectionJson(col: ProfileCollection): JSONObject {
        val root = JSONObject()
        root.put("schemaVersion", col.schemaVersion)
        root.put("updatedAtMs", col.updatedAtMs)

        val bindingsObj = JSONObject()
        col.deviceBindings.forEach { (dev, profId) -> bindingsObj.put(dev, profId) }
        root.put("deviceBindings", bindingsObj)
        root.put("proxyPatches", serializeProxyPatchesArray(col.proxyPatches))
        root.put("syncHistory", serializeSyncHistoryArray(col.syncHistory))

        val arr = JSONArray()
        col.profiles.forEach { p ->
            arr.put(
                JSONObject().apply {
                    put("id", p.id)
                    put("name", p.name)
                    put("deviceNames", JSONArray(p.deviceNames))
                    put("networkTrigger", p.networkTrigger.key)
                    put("wifiSsids", JSONArray(p.wifiSsids))
                    put("baseYaml", p.baseYaml)
                    put("proxiesYaml", p.proxiesYaml)
                    put("rulesYaml", p.rulesYaml)
                    put("routingMode", p.routingMode.key)
                    put("multiProxyMode", p.multiProxyMode.key)
                    put("globalProxyGroup", p.globalProxyGroup)
                    put("globalProxyChain", JSONArray(p.globalProxyChain))
                    put("globalSelectedAppsOnly", p.globalSelectedAppsOnly)
                    put("byeDpiEnabled", p.byeDpiEnabled)
                    put("byeDpiArgs", p.byeDpiArgs)
                    put("byeDpiSni", p.byeDpiSni)
                    put("updatedAtMs", p.updatedAtMs)
                }
            )
        }
        root.put("profiles", arr)
        return root
    }

    private fun parseCollectionJson(root: JSONObject): ProfileCollection {
        val arr = root.optJSONArray("profiles") ?: JSONArray()
        val profiles = mutableListOf<AppProfile>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val devArr = o.optJSONArray("deviceNames")
            val devices = mutableListOf<String>()
            if (devArr != null) {
                for (d in 0 until devArr.length()) {
                    devArr.optString(d).trim().takeIf { it.isNotEmpty() }?.let { devices.add(it) }
                }
            }
            val ssidArr = o.optJSONArray("wifiSsids")
            val ssids = mutableListOf<String>()
            if (ssidArr != null) {
                for (s in 0 until ssidArr.length()) {
                    ssidArr.optString(s).trim().takeIf { it.isNotEmpty() }?.let { ssids.add(it) }
                }
            }
            val chainArr = o.optJSONArray("globalProxyChain")
            val chain = mutableListOf<String>()
            if (chainArr != null) {
                for (c in 0 until chainArr.length()) {
                    chainArr.optString(c).trim().takeIf { it.isNotEmpty() }?.let { chain.add(it) }
                }
            }
            val rawCombined = o.optString("configYaml").trim()
            val fallbackParts = if (rawCombined.isNotEmpty()) parseModularYaml(rawCombined) else Triple(null, null, null)
            profiles.add(
                AppProfile(
                    id = o.optString("id").ifBlank { "prof-" + UUID.randomUUID().toString().take(8) },
                    name = o.optString("name").ifBlank { "Профиль ${i + 1}" },
                    deviceNames = devices,
                    networkTrigger = NetworkTrigger.fromKey(o.optString("networkTrigger")),
                    wifiSsids = ssids,
                    baseYaml = o.optString("baseYaml").ifBlank { fallbackParts.first ?: CoreState.defaultBaseConfigYaml },
                    proxiesYaml = o.optString("proxiesYaml").ifBlank { fallbackParts.second ?: CoreState.defaultProxiesConfigYaml },
                    rulesYaml = o.optString("rulesYaml").ifBlank { fallbackParts.third ?: CoreState.defaultRulesConfigYaml },
                    routingMode = RoutingMode.fromKey(o.optString("routingMode")),
                    multiProxyMode = MultiProxyMode.fromKey(o.optString("multiProxyMode")),
                    globalProxyGroup = o.optString("globalProxyGroup"),
                    globalProxyChain = chain,
                    globalSelectedAppsOnly = o.optBoolean("globalSelectedAppsOnly", false),
                    byeDpiEnabled = o.optBoolean("byeDpiEnabled", true),
                    byeDpiArgs = o.optString("byeDpiArgs").ifBlank { ByeDpiSettings.DEFAULT_ARGS },
                    byeDpiSni = o.optString("byeDpiSni").ifBlank { ByeDpiSettings.DEFAULT_FAKE_SNI },
                    updatedAtMs = o.optLong("updatedAtMs", System.currentTimeMillis())
                )
            )
        }
        val bindings = linkedMapOf<String, String>()
        root.optJSONObject("deviceBindings")?.let { bObj ->
            val keys = bObj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val v = bObj.optString(k)
                if (k.isNotBlank() && v.isNotBlank()) {
                    bindings[k] = v
                }
            }
        }
        val patches = root.optJSONArray("proxyPatches")?.let { parseProxyPatchesArray(it) } ?: emptyList()
        val parsedHistory = parseSyncHistoryArray(root.optJSONArray("syncHistory"))
        val effectiveHistory = if (parsedHistory.isNotEmpty()) {
            parsedHistory
        } else {
            val fallbackDev = root.optString("lastModifiedByDevice", root.optString("sourceDevice", "")).trim()
            val fallbackProf = root.optString("lastModifiedByProfile", profiles.firstOrNull()?.name.orEmpty()).trim()
            val fallbackTs = root.optLong("updatedAtMs", root.optLong("updatedAt", root.optLong("exportedAtMs", System.currentTimeMillis())))
            val fallbackPlat = root.optString("sourcePlatform", "unknown").trim()
            if (fallbackDev.isNotEmpty() || fallbackProf.isNotEmpty()) {
                listOf(SyncHistoryEntry(fallbackTs, fallbackProf, fallbackDev, fallbackPlat))
            } else emptyList()
        }
        return ProfileCollection(
            schemaVersion = root.optInt("schemaVersion", 1),
            profiles = profiles,
            deviceBindings = bindings,
            proxyPatches = patches,
            syncHistory = effectiveHistory,
            updatedAtMs = root.optLong("updatedAtMs", System.currentTimeMillis())
        )
    }

    // ---- Модульный экспорт / импорт чистого YAML по 3 символическим частям ----

    const val MARKER_PART_1 = "### === MW_PART_1_BASE ==="
    const val MARKER_PART_2 = "### === MW_PART_2_PROXIES ==="
    const val MARKER_PART_3 = "### === MW_PART_3_RULES ==="

    fun exportModularYaml(
        parts: ConfigParts,
        includePart1: Boolean = true,
        includePart2: Boolean = true,
        includePart3: Boolean = true
    ): String {
        return buildString {
            if (includePart1 && parts.base.isNotBlank()) {
                appendLine(MARKER_PART_1)
                appendLine(parts.base.trim())
                appendLine()
            }
            if (includePart2 && parts.proxies.isNotBlank()) {
                appendLine(MARKER_PART_2)
                appendLine(parts.proxies.trim())
                appendLine()
            }
            if (includePart3 && parts.rules.isNotBlank()) {
                appendLine(MARKER_PART_3)
                appendLine(parts.rules.trim())
                appendLine()
            }
        }.trimEnd() + "\n"
    }

    fun parseModularYaml(rawText: String): Triple<String?, String?, String?> {
        val normalized = rawText.replace("\r\n", "\n")
        val hasMarkers = normalized.contains(MARKER_PART_1) ||
            normalized.contains(MARKER_PART_2) ||
            normalized.contains(MARKER_PART_3)
        if (hasMarkers) {
            val buckets = mutableMapOf<Int, MutableList<String>>()
            var active: Int? = null
            for (line in normalized.lines()) {
                val t = line.trim()
                when (t) {
                    MARKER_PART_1 -> { active = 1; buckets.getOrPut(1) { mutableListOf() } }
                    MARKER_PART_2 -> { active = 2; buckets.getOrPut(2) { mutableListOf() } }
                    MARKER_PART_3 -> { active = 3; buckets.getOrPut(3) { mutableListOf() } }
                    else -> if (active != null) buckets.getOrPut(active!!) { mutableListOf() }.add(line)
                }
            }
            return Triple(
                buckets[1]?.joinToString("\n")?.trim()?.takeIf { it.isNotEmpty() },
                buckets[2]?.joinToString("\n")?.trim()?.takeIf { it.isNotEmpty() },
                buckets[3]?.joinToString("\n")?.trim()?.takeIf { it.isNotEmpty() }
            )
        }
        val p1 = mutableListOf<String>()
        val p2 = mutableListOf<String>()
        val p3 = mutableListOf<String>()
        var section = 1
        for (line in normalized.lines()) {
            val t = line.trim()
            val isTop = line.isNotEmpty() && line[0] != ' ' && line[0] != '\t' && !t.startsWith("#") && t.contains(":")
            if (isTop) {
                val key = t.substringBefore(":").trim()
                section = when (key) {
                    "proxies", "proxy-providers" -> 2
                    "proxy-groups", "rules", "rule-providers" -> 3
                    else -> if (section == 1) 1 else section
                }
            } else if (t.startsWith("# Прокси (подключения)")) {
                section = 2
            } else if (t.startsWith("# Группы прокси")) {
                section = 3
            }
            when (section) {
                1 -> p1.add(line)
                2 -> p2.add(line)
                else -> p3.add(line)
            }
        }
        return Triple(
            p1.joinToString("\n").trim().takeIf { it.isNotEmpty() },
            p2.joinToString("\n").trim().takeIf { it.isNotEmpty() },
            p3.joinToString("\n").trim().takeIf { it.isNotEmpty() }
        )
    }

    fun mergeSelectiveYamlImport(
        current: ConfigParts,
        importedText: String,
        applyPart1: Boolean,
        applyPart2: Boolean,
        applyPart3: Boolean
    ): Pair<ConfigParts, List<String>> {
        val (imp1, imp2, imp3) = parseModularYaml(importedText)
        val applied = mutableListOf<String>()
        val next1 = if (applyPart1 && !imp1.isNullOrBlank()) { applied.add("1. База"); imp1 } else current.base
        val next2 = if (applyPart2 && !imp2.isNullOrBlank()) { applied.add("2. Прокси"); imp2 } else current.proxies
        val next3 = if (applyPart3 && !imp3.isNullOrBlank()) { applied.add("3. Группы и правила"); imp3 } else current.rules
        return ConfigParts(base = next1, proxies = next2, rules = next3) to applied
    }

    // ---- Точечные патчи прокси (версии конкретного прокси для каждого профиля) ----

    fun enforceProxyBlockName(rawBlock: String, targetProxyName: String): String {
        val cleanName = targetProxyName.trim().replace("\"", "")
        if (cleanName.isEmpty()) return rawBlock.trimEnd()
        val lines = rawBlock.replace("\r\n", "\n").trimEnd().lines().toMutableList()
        if (lines.isEmpty()) return rawBlock
        val nameLineRx = Regex("^(\\s*#?\\s*-\\s+name\\s*:\\s*)(.+)$")
        for (i in lines.indices) {
            val m = nameLineRx.matchEntire(lines[i])
            if (m != null) {
                lines[i] = "${m.groupValues[1]}\"$cleanName\""
                return lines.joinToString("\n")
            }
        }
        return lines.joinToString("\n")
    }

    fun serializeProxyPatchesArray(patches: List<ProxyPatchEntry>): JSONArray {
        val arr = JSONArray()
        patches.forEach { p ->
            arr.put(
                JSONObject().apply {
                    put("proxyName", p.proxyName)
                    put("profileKey", p.profileKey)
                    put("profileLabel", p.profileLabel)
                    put("proxyYamlBlock", p.proxyYamlBlock)
                    put("updatedAtMs", p.updatedAtMs)
                }
            )
        }
        return arr
    }

    fun parseProxyPatchesArray(arr: JSONArray): List<ProxyPatchEntry> {
        val out = mutableListOf<ProxyPatchEntry>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val proxyName = o.optString("proxyName").trim()
            val profileKey = o.optString("profileKey").trim()
            val block = o.optString("proxyYamlBlock").trimEnd()
            if (proxyName.isNotEmpty() && profileKey.isNotEmpty() && block.isNotBlank()) {
                out.add(
                    ProxyPatchEntry(
                        proxyName = proxyName,
                        profileKey = profileKey,
                        profileLabel = o.optString("profileLabel").trim().ifBlank { profileKey },
                        proxyYamlBlock = block,
                        updatedAtMs = o.optLong("updatedAtMs", System.currentTimeMillis())
                    )
                )
            }
        }
        return out
    }

    private fun mergeProxyPatchLists(
        base: List<ProxyPatchEntry>,
        incoming: List<ProxyPatchEntry>
    ): List<ProxyPatchEntry> {
        val map = linkedMapOf<String, ProxyPatchEntry>()
        base.forEach { p ->
            map["${p.proxyName.lowercase(Locale.US)}::${p.profileKey.lowercase(Locale.US)}"] = p
        }
        incoming.forEach { inc ->
            val key = "${inc.proxyName.lowercase(Locale.US)}::${inc.profileKey.lowercase(Locale.US)}"
            val prev = map[key]
            if (prev == null || inc.updatedAtMs >= prev.updatedAtMs) {
                map[key] = inc
            }
        }
        return map.values.toList()
    }

    fun upsertProxyPatch(
        context: Context,
        proxyName: String,
        profileKey: String,
        profileLabel: String,
        proxyYamlBlock: String
    ): ProfileCollection {
        val currentParts = ConfigHistoryManager.loadOrMigrate(context.filesDir).parts
        val (col, _) = ensureInitialized(context, currentParts)
        val cleanProxy = proxyName.trim()
        val cleanKey = profileKey.trim()
        val cleanBlock = enforceProxyBlockName(proxyYamlBlock, cleanProxy)
        val now = System.currentTimeMillis()
        val filtered = col.proxyPatches.filterNot {
            it.proxyName.equals(cleanProxy, ignoreCase = true) && it.profileKey.equals(cleanKey, ignoreCase = true)
        }
        val next = col.copy(
            proxyPatches = filtered + ProxyPatchEntry(
                proxyName = cleanProxy,
                profileKey = cleanKey,
                profileLabel = profileLabel.trim().ifBlank { cleanKey },
                proxyYamlBlock = cleanBlock,
                updatedAtMs = now
            ),
            updatedAtMs = now
        )
        saveCollection(context, next)
        maybeAutoWriteSharedFile(context)
        return next
    }

    fun deleteProxyPatch(
        context: Context,
        proxyName: String,
        profileKey: String
    ): ProfileCollection {
        val currentParts = ConfigHistoryManager.loadOrMigrate(context.filesDir).parts
        val (col, _) = ensureInitialized(context, currentParts)
        val next = col.copy(
            proxyPatches = col.proxyPatches.filterNot {
                it.proxyName.equals(proxyName.trim(), ignoreCase = true) && it.profileKey.equals(profileKey.trim(), ignoreCase = true)
            },
            updatedAtMs = System.currentTimeMillis()
        )
        saveCollection(context, next)
        maybeAutoWriteSharedFile(context)
        return next
    }

    fun exportProxyPatchesJson(patches: List<ProxyPatchEntry>): String {
        return JSONObject().apply {
            put("format", "mwExtendedRoutes-proxy-patches")
            put("schemaVersion", 1)
            put("exportedAtMs", System.currentTimeMillis())
            put("proxyPatches", serializeProxyPatchesArray(patches))
        }.toString(2)
    }

    fun importProxyPatchesJson(context: Context, rawJson: String): Result<Pair<ProfileCollection, Int>> = runCatching {
        val trimmed = rawJson.trim()
        val arr = if (trimmed.startsWith("[")) {
            JSONArray(trimmed)
        } else {
            val obj = JSONObject(trimmed)
            obj.optJSONArray("proxyPatches") ?: error("В файле не найден массив proxyPatches")
        }
        val parsed = parseProxyPatchesArray(arr)
        require(parsed.isNotEmpty()) { "В файле нет ни одного точечного патча прокси" }
        val currentParts = ConfigHistoryManager.loadOrMigrate(context.filesDir).parts
        val (col, _) = ensureInitialized(context, currentParts)
        val next = col.copy(
            proxyPatches = mergeProxyPatchLists(col.proxyPatches, parsed),
            updatedAtMs = System.currentTimeMillis()
        )
        saveCollection(context, next)
        maybeAutoWriteSharedFile(context)
        next to parsed.size
    }

    fun applyProxyPatchesForProfile(
        proxiesYaml: String,
        patches: List<ProxyPatchEntry>,
        profileId: String,
        profileName: String,
        deviceName: String
    ): Pair<String, List<String>> {
        if (patches.isEmpty()) return proxiesYaml to emptyList()
        val keys = listOf(profileId.trim(), profileName.trim(), deviceName.trim())
            .filter { it.isNotEmpty() }
        if (keys.isEmpty()) return proxiesYaml to emptyList()
        val byProxy = patches.groupBy { it.proxyName.lowercase(Locale.US) }
        var updated = proxiesYaml
        val applied = mutableListOf<String>()
        for ((_, variants) in byProxy) {
            val matched = keys.firstNotNullOfOrNull { k ->
                variants.firstOrNull {
                    it.profileKey.equals(k, ignoreCase = true) || it.profileLabel.equals(k, ignoreCase = true)
                }
            } ?: continue
            val (nextYaml, _) = ProxyLinkParser.replaceOrUpsertProxyBlock(
                proxiesYaml = updated,
                oldProxyName = matched.proxyName,
                rawNewBlock = enforceProxyBlockName(matched.proxyYamlBlock, matched.proxyName),
                enabled = true
            )
            updated = nextYaml
            applied.add(matched.proxyName)
        }
        return updated to applied
    }
}
