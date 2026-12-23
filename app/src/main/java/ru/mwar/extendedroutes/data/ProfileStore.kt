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
    val updatedAtMs: Long = System.currentTimeMillis(),
    // Переопределения профиля (применяются только на этом профиле/устройстве в рантайме, не меняют единый базовый YAML)
    val overrideRulesYaml: String = "",
    val overrideProxiesYaml: String = "",
    val routingModeOverride: String = "",
    val dnsModeOverride: String = "",
    val globalProxyOverride: String = "",
    val wdttLinkOverride: String = "",
    val wdttLastWorkingLink: String = "",
    val wdttLastWorkingDeviceId: String = ""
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
    val lastSyncError: String = "",
    val profilesEnabled: Boolean = false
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
    private const val KEY_PROFILES_ENABLED = "profiles_enabled"
    private const val KEY_LAST_SYNC_MS = "last_sync_ms"
    private const val KEY_LAST_SYNC_STATUS = "last_sync_status"
    private const val KEY_LAST_SYNC_ERROR = "last_sync_error"

    private val timeFmt = SimpleDateFormat("dd.MM HH:mm:ss", Locale.getDefault())

    private val syncIoLock = Any()
    private val syncWriteExecutor = java.util.concurrent.Executors.newSingleThreadExecutor { r ->
        Thread(r, "mw-sync-writer").apply { isDaemon = true }
    }
    @Volatile private var lastKnownFileHash: String? = null
    @Volatile private var lastKnownLocalFp: String? = null
    @Volatile private var lastLocalWriteMs: Long = 0L
    @Volatile private var lastPreWriteFileHash: String? = null

    fun markLocalWriteCompleted(context: Context, writtenContent: String, localFp: String) {
        val sp = prefs(context)
        lastPreWriteFileHash = lastKnownFileHash ?: sp.getString(KEY_LAST_SYNCED_FILE_HASH, null)
        lastLocalWriteMs = System.currentTimeMillis()
        markSyncedState(context, sha256Hex(writtenContent), localFp)
    }

    const val DEFAULT_SYNC_FILE_NAME = "mwExtendedRoutes-sync.json"

    fun isTreeSyncUri(uri: Uri): Boolean =
        runCatching { android.provider.DocumentsContract.isTreeUri(uri) }.getOrDefault(false)

    private fun findTreeChildDocumentId(context: Context, treeUri: Uri, targetName: String): String? {
        return runCatching {
            val treeDocId = android.provider.DocumentsContract.getTreeDocumentId(treeUri)
            val childrenUri = android.provider.DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, treeDocId)
            val projection = arrayOf(
                android.provider.DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                android.provider.DocumentsContract.Document.COLUMN_DISPLAY_NAME
            )
            context.contentResolver.query(childrenUri, projection, null, null, null)?.use { c ->
                while (c.moveToNext()) {
                    val docId = c.getString(0) ?: continue
                    val disp = c.getString(1) ?: ""
                    if (disp.equals(targetName, ignoreCase = true)) return@runCatching docId
                }
            }
            null
        }.getOrNull()
    }

    private fun resolveOrCreateTreeChildUri(
        context: Context,
        treeUri: Uri,
        createIfMissing: Boolean
    ): Uri? {
        val existingId = findTreeChildDocumentId(context, treeUri, DEFAULT_SYNC_FILE_NAME)
        if (!existingId.isNullOrBlank()) {
            return android.provider.DocumentsContract.buildDocumentUriUsingTree(treeUri, existingId)
        }
        if (!createIfMissing) return null
        return runCatching {
            val treeDocId = android.provider.DocumentsContract.getTreeDocumentId(treeUri)
            val parentDocUri = android.provider.DocumentsContract.buildDocumentUriUsingTree(treeUri, treeDocId)
            android.provider.DocumentsContract.createDocument(
                context.contentResolver,
                parentDocUri,
                "application/json",
                DEFAULT_SYNC_FILE_NAME
            )
        }.getOrNull()
    }

    private fun recreateTreeChildUri(context: Context, treeUri: Uri): Uri? {
        return runCatching {
            val existingId = findTreeChildDocumentId(context, treeUri, DEFAULT_SYNC_FILE_NAME)
            if (!existingId.isNullOrBlank()) {
                val oldDocUri = android.provider.DocumentsContract.buildDocumentUriUsingTree(treeUri, existingId)
                runCatching { android.provider.DocumentsContract.deleteDocument(context.contentResolver, oldDocUri) }
            }
            val treeDocId = android.provider.DocumentsContract.getTreeDocumentId(treeUri)
            val parentDocUri = android.provider.DocumentsContract.buildDocumentUriUsingTree(treeUri, treeDocId)
            android.provider.DocumentsContract.createDocument(
                context.contentResolver,
                parentDocUri,
                "application/json",
                DEFAULT_SYNC_FILE_NAME
            )
        }.getOrNull()
    }

    fun canWriteToUri(context: Context, uri: Uri): Boolean {
        val hasPersistedWrite = runCatching {
            context.contentResolver.persistedUriPermissions.any { it.uri == uri && it.isWritePermission }
        }.getOrDefault(false)
        if (isTreeSyncUri(uri)) return hasPersistedWrite
        val docSupportsWrite = runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(android.provider.DocumentsContract.Document.COLUMN_FLAGS),
                null,
                null,
                null
            )?.use { c ->
                if (c.moveToFirst()) {
                    val flags = c.getInt(0)
                    (flags and android.provider.DocumentsContract.Document.FLAG_SUPPORTS_WRITE) != 0
                } else true
            } ?: true
        }.getOrDefault(true)
        return hasPersistedWrite && docSupportsWrite
    }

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
            lastSyncError = sp.getString(KEY_LAST_SYNC_ERROR, "").orEmpty(),
            profilesEnabled = sp.getBoolean(KEY_PROFILES_ENABLED, false)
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

    fun setProfilesEnabled(context: Context, enabled: Boolean): SyncConfig {
        prefs(context).edit().putBoolean(KEY_PROFILES_ENABLED, enabled).commit()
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
        // Облачные провайдеры (OneDrive / Google Drive) после записи через SAF могут отдавать старый кэш ещё 10-30 секунд.
        if (sync.syncUri.startsWith("content://") &&
            (System.currentTimeMillis() - lastLocalWriteMs) < 30_000L &&
            lastPreWriteFileHash != null &&
            extHash == lastPreWriteFileHash
        ) {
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

    fun exportJsonToDownloads(
        context: Context,
        jsonText: String,
        filePrefix: String = "mwExtendedRoutes-backup"
    ): Result<String> = runCatching {
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        val fileName = "$filePrefix-$stamp.json"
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
        if (isTreeSyncUri(uri)) {
            val folderName = runCatching {
                val treeDocId = android.provider.DocumentsContract.getTreeDocumentId(uri)
                val docUri = android.provider.DocumentsContract.buildDocumentUriUsingTree(uri, treeDocId)
                context.contentResolver.query(docUri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                    if (c.moveToFirst()) c.getString(0)?.takeIf { it.isNotBlank() } else null
                }
            }.getOrNull()
                ?: runCatching { android.provider.DocumentsContract.getTreeDocumentId(uri).substringAfterLast(':').substringAfterLast('/') }.getOrNull()
                ?: "Папка"
            return "Папка $folderName/$DEFAULT_SYNC_FILE_NAME"
        }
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
        val activeProfName = if (sync.profilesEnabled) {
            updatedProfiles.firstOrNull { it.id == sync.activeProfileId }?.name
                ?: updatedProfiles.firstOrNull()?.name
                ?: sync.deviceName
        } else {
            sync.deviceName
        }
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
            scheduleAutoWriteSharedFile(context, parts)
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

    fun recordProfileWorkingWdttPair(
        context: Context,
        profileId: String,
        link: String,
        deviceId: String
    ) {
        val cleanLink = link.trim()
        val cleanDev = deviceId.trim()
        if (profileId.isBlank() || cleanLink.isEmpty() || cleanDev.isEmpty()) return
        synchronized(syncIoLock) {
            val col = loadCollection(context) ?: return
            val target = col.profiles.firstOrNull { it.id == profileId } ?: return
            if (target.wdttLastWorkingLink == cleanLink && target.wdttLastWorkingDeviceId == cleanDev) {
                return
            }
            val now = System.currentTimeMillis()
            val updated = col.profiles.map { p ->
                if (p.id == profileId) {
                    p.copy(
                        wdttLastWorkingLink = cleanLink,
                        wdttLastWorkingDeviceId = cleanDev,
                        updatedAtMs = now
                    )
                } else p
            }
            saveCollection(context, col.copy(profiles = updated, updatedAtMs = now))
            maybeAutoWriteSharedFile(context)
        }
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

    fun getActiveProfile(context: Context): AppProfile? {
        val col = loadCollection(context) ?: return null
        val sync = loadSyncConfig(context)
        return col.profiles.firstOrNull { it.id == sync.activeProfileId }
            ?: resolveProfileForDevice(col, sync.deviceName, sync.activeProfileId)
    }

    fun getActiveProfileIfEnabled(context: Context): AppProfile? {
        if (!loadSyncConfig(context).profilesEnabled) return null
        return getActiveProfile(context)
    }

    fun updateProfileOverrides(
        context: Context,
        profileId: String,
        overrideRulesYaml: String,
        routingModeOverride: String,
        dnsModeOverride: String,
        globalProxyOverride: String,
        overrideProxiesYaml: String = "",
        wdttLinkOverride: String = ""
    ): ProfileCollection {
        val currentParts = ConfigHistoryManager.loadOrMigrate(context.filesDir).parts
        val (col, _) = ensureInitialized(context, currentParts)
        val now = System.currentTimeMillis()
        val cleanRules = overrideRulesYaml.replace("\r\n", "\n").replace("\r", "\n").trimEnd()
        val cleanProxies = overrideProxiesYaml.replace("\r\n", "\n").replace("\r", "\n").trimEnd()
        val cleanWdttLink = wdttLinkOverride.trim()
        val updated = col.profiles.map { p ->
            if (p.id == profileId) {
                p.copy(
                    overrideRulesYaml = cleanRules,
                    overrideProxiesYaml = cleanProxies,
                    routingModeOverride = routingModeOverride.trim(),
                    dnsModeOverride = dnsModeOverride.trim(),
                    globalProxyOverride = globalProxyOverride.trim(),
                    wdttLinkOverride = cleanWdttLink,
                    updatedAtMs = now
                )
            } else p
        }
        val next = col.copy(profiles = updated, updatedAtMs = now)
        // Сохраняем в профилях и синхронизируем в общий JSON-бандл (единый sharedConfigYaml не затрагивается,
        // а переопределения применяются в рантайме ТОЛЬКО на устройстве с выбранным этим профилем).
        saveCollection(context, next)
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
        val col = ensureInitialized(context, currentParts).first
        val target = col.profiles.firstOrNull { it.id == profileId } ?: return null
        val sync = loadSyncConfig(context)
        prefs(context).edit().putString(KEY_ACTIVE_PROFILE_ID, target.id).commit()

        // Единый базовый YAML не перезаписывается и не форкается при смене профиля!
        // Переопределения профиля (overrideRulesYaml, routingModeOverride, dnsModeOverride, globalProxyOverride)
        // применяются на лету при сборке runtime YAML в MwVpnService.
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
        bumpTimestamp: Boolean = false,
        recordHistoryEntry: Boolean = true
    ): String = synchronized(syncIoLock) {
        val currentParts = ConfigHistoryManager.loadOrMigrate(context.filesDir).parts
        val col0 = snapshotCurrentIntoActiveProfile(
            context,
            currentParts,
            triggerAutoSync = false,
            bumpTimestamp = bumpTimestamp
        )
        val sync = loadSyncConfig(context)
        val activeProfName = if (sync.profilesEnabled) {
            col0.profiles.firstOrNull { it.id == sync.activeProfileId }?.name
                ?: col0.profiles.firstOrNull()?.name
                ?: sync.deviceName
        } else {
            sync.deviceName
        }
        val diskHistory = runCatching {
            if (sync.syncUri.isNotBlank()) {
                readFromTarget(context, sync.syncUri).getOrNull()?.let { raw ->
                    parseSyncHistoryArray(JSONObject(raw).optJSONArray("syncHistory"))
                } ?: emptyList()
            } else emptyList()
        }.getOrDefault(emptyList())
        val col = if (recordHistoryEntry) {
            val updatedHistory = prependSyncHistoryEntry(
                existing = mergeSyncHistoryLists(col0.syncHistory, diskHistory),
                profileName = activeProfName,
                deviceName = sync.deviceName,
                timestampMs = System.currentTimeMillis()
            )
            if (updatedHistory != col0.syncHistory) {
                val withHist = col0.copy(syncHistory = updatedHistory)
                saveCollection(context, withHist)
                withHist
            } else col0
        } else {
            val merged = mergeSyncHistoryLists(col0.syncHistory, diskHistory)
            if (merged != col0.syncHistory) col0.copy(syncHistory = merged) else col0
        }
        val root = serializeCollectionJson(col)
        root.put("format", "mwExtendedRoutes-config-bundle")
        root.put("sharedConfigYaml", currentParts.combineToConfigYaml())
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
                        put("vkTeams", p.vkTeams)
                        put("turnSni", p.turnSni)
                        if (p.lastWorkingLink.isNotBlank()) put("lastWorkingLink", p.lastWorkingLink)
                        if (p.lastWorkingDeviceId.isNotBlank()) put("lastWorkingDeviceId", p.lastWorkingDeviceId)
                    }
                )
            }
            extras.put("pwdttProfiles", pwdttArr)
            val knownPairsObj = JSONObject()
            PwdttPrefs.loadKnownPairs(context).forEach { (lnk, devId) ->
                if (lnk.isNotBlank() && devId.isNotBlank()) {
                    knownPairsObj.put(lnk, devId)
                }
            }
            if (knownPairsObj.length() > 0) {
                extras.put("wdttKnownPairs", knownPairsObj)
            }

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
                    put("ipv6InterceptEnabled", uiState.ipv6InterceptEnabled)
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
                    put("quicBlockMode", uiState.quicBlockMode.key)
                    put("quicBlockDomains", JSONArray(uiState.quicBlockDomains))
                    put("quicExcludeDomains", JSONArray(uiState.quicExcludeDomains))
                    put("geoAutoUpdateDays", uiState.geoAutoUpdateDays)
                    put("dpiSmartMode", ByeDpiPrefs.loadSmartModeEnabled(context))
                    put("dpiSmartAutoUpdateRules", ByeDpiPrefs.loadSmartAutoUpdateRules(context))
                    put("smartPriorityGroups", JSONArray().apply {
                        ByeDpiPrefs.loadSmartPriorityGroups(context).forEach { tier -> put(JSONArray(tier)) }
                    })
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
            CoreState.loadPendingChangeFromDisk(context)?.let { pending ->
                extras.put("pendingHotChange", pending.toJson())
            }
            val sharedNamedArr = ConfigHistoryManager.exportSharedNamedVersionsJson(context.filesDir)
            if (sharedNamedArr.length() > 0) {
                extras.put("namedConfigVersions", sharedNamedArr)
            }
            val deletedNamedObj = ConfigHistoryManager.exportDeletedNamedVersionsJson(context.filesDir)
            if (deletedNamedObj.length() > 0) {
                extras.put("deletedNamedConfigVersions", deletedNamedObj)
            }
            ConfigHistoryManager.resolveActiveManualNamedVersion(context.filesDir)?.let { activeNamed ->
                extras.put("sourceActiveNamedVersionKey", activeNamed.syncKey.ifBlank { activeNamed.id })
                extras.put("sourceActiveNamedVersionTitle", activeNamed.note)
            }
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
                    if (prev == null) {
                        byId[inc.id] = inc
                    } else if (inc.updatedAtMs >= prev.updatedAtMs) {
                        // Если входящий профиль свежее — принимаем его переопределения (если они есть в новом формате),
                        // иначе сохраняем локальные переопределения устройства.
                        val incHasAnyOv = inc.overrideRulesYaml.isNotBlank() ||
                            inc.overrideProxiesYaml.isNotBlank() ||
                            inc.routingModeOverride.isNotBlank() ||
                            inc.dnsModeOverride.isNotBlank() ||
                            inc.globalProxyOverride.isNotBlank() ||
                            inc.wdttLinkOverride.isNotBlank()
                        byId[inc.id] = if (incHasAnyOv) {
                            inc.copy(
                                wdttLastWorkingLink = inc.wdttLastWorkingLink.ifBlank { prev.wdttLastWorkingLink },
                                wdttLastWorkingDeviceId = inc.wdttLastWorkingDeviceId.ifBlank { prev.wdttLastWorkingDeviceId }
                            )
                        } else {
                            inc.copy(
                                overrideRulesYaml = prev.overrideRulesYaml,
                                overrideProxiesYaml = prev.overrideProxiesYaml,
                                routingModeOverride = prev.routingModeOverride,
                                dnsModeOverride = prev.dnsModeOverride,
                                globalProxyOverride = prev.globalProxyOverride,
                                wdttLinkOverride = prev.wdttLinkOverride,
                                wdttLastWorkingLink = inc.wdttLastWorkingLink.ifBlank { prev.wdttLastWorkingLink },
                                wdttLastWorkingDeviceId = inc.wdttLastWorkingDeviceId.ifBlank { prev.wdttLastWorkingDeviceId }
                            )
                        }
                    } else if (inc.wdttLastWorkingLink.isNotBlank() && prev.wdttLastWorkingLink.isBlank()) {
                        byId[inc.id] = prev.copy(
                            wdttLastWorkingLink = inc.wdttLastWorkingLink,
                            wdttLastWorkingDeviceId = inc.wdttLastWorkingDeviceId.ifBlank { prev.wdttLastWorkingDeviceId }
                        )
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
                    val existingById = PwdttPrefs.loadProfiles(context).associateBy { it.id }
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
                        val rawPName = o.optString("proxyName").trim()
                        val pName = if (rawPName.equals("PWDTT", ignoreCase = true)) PwdttPrefs.DEFAULT_FIRST_PROXY_NAME else rawPName
                        if (pName.isNotEmpty()) {
                            val itemId = o.optString("id").ifBlank { UUID.randomUUID().toString() }
                            val prevItem = existingById[itemId]
                            val incWorkLink = o.optString("lastWorkingLink", "").trim()
                            val incWorkDev = o.optString("lastWorkingDeviceId", "").trim()
                            val resolvedWorkLink = incWorkLink.ifBlank { prevItem?.lastWorkingLink.orEmpty() }
                            val resolvedWorkDev = incWorkDev.ifBlank { prevItem?.lastWorkingDeviceId.orEmpty() }
                            list.add(
                                PwdttProfile(
                                    id = itemId,
                                    proxyName = pName,
                                    groupName = "",
                                    localPort = o.optInt("localPort", PwdttPrefs.DEFAULT_FIRST_PORT),
                                    peerAddr = o.optString("peerAddr"),
                                    password = o.optString("password"),
                                    hashes = hashes,
                                    deviceId = o.optString("deviceId").ifBlank { UUID.randomUUID().toString() },
                                    workers = o.optInt("workers", 18),
                                    obfsMode = o.optString("obfsMode", "video").ifBlank { "video" },
                                    turnTcp = o.optBoolean("turnTcp", false),
                                    enabled = o.optBoolean("enabled", true),
                                    rawLink = o.optString("rawLink"),
                                    vkTeams = o.optBoolean("vkTeams", true),
                                    turnSni = o.optString("turnSni", ""),
                                    lastWorkingLink = resolvedWorkLink,
                                    lastWorkingDeviceId = resolvedWorkDev
                                )
                            )
                            if (resolvedWorkLink.isNotBlank() && resolvedWorkDev.isNotBlank()) {
                                PwdttPrefs.recordWorkingPair(context, resolvedWorkLink, resolvedWorkDev)
                            }
                        }
                    }
                    if (list.isNotEmpty()) {
                        PwdttPrefs.saveProfiles(context, list)
                    }
                }
                extras.optJSONObject("wdttKnownPairs")?.let { kpObj ->
                    val incomingPairs = linkedMapOf<String, String>()
                    val keys = kpObj.keys()
                    while (keys.hasNext()) {
                        val k = keys.next().trim()
                        val v = kpObj.optString(k, "").trim()
                        if (k.isNotEmpty() && v.isNotEmpty()) {
                            incomingPairs[k] = v
                        }
                    }
                    if (incomingPairs.isNotEmpty()) {
                        PwdttPrefs.mergeKnownPairs(context, incomingPairs)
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
                    if (sys.has("ipv6InterceptEnabled")) CoreState.setIpv6InterceptEnabled(context, sys.optBoolean("ipv6InterceptEnabled", true))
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
                    if (sys.has("quicBlockMode") || sys.has("quicBlockDomains") || sys.has("quicExcludeDomains")) {
                        val curUi = CoreState.state.value
                        val nextQuicMode = if (sys.has("quicBlockMode")) {
                            QuicBlockMode.fromKey(sys.optString("quicBlockMode"))
                        } else curUi.quicBlockMode
                        val nextQuicDomains = sys.optJSONArray("quicBlockDomains")?.let { arr ->
                            (0 until arr.length()).mapNotNull { arr.optString(it).trim().takeIf { s -> s.isNotEmpty() } }.distinct()
                        } ?: curUi.quicBlockDomains
                        val nextQuicExcludes = sys.optJSONArray("quicExcludeDomains")?.let { arr ->
                            (0 until arr.length()).mapNotNull { arr.optString(it).trim().takeIf { s -> s.isNotEmpty() } }.distinct()
                        } ?: curUi.quicExcludeDomains
                        CoreState.setQuicBlockConfig(context, nextQuicMode, nextQuicDomains, nextQuicExcludes)
                    }
                    if (sys.has("appsOnlyBlacklist")) {
                        CoreState.setAppsOnlyBlacklist(context, sys.optBoolean("appsOnlyBlacklist", true))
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
                    if (sys.has("dpiSmartMode")) {
                        ByeDpiPrefs.saveSmartModeEnabled(
                            context,
                            sys.optBoolean("dpiSmartMode", ByeDpiPrefs.loadSmartModeEnabled(context))
                        )
                    }
                    if (sys.has("dpiSmartAutoUpdateRules")) {
                        ByeDpiPrefs.saveSmartAutoUpdateRules(
                            context,
                            sys.optBoolean("dpiSmartAutoUpdateRules", ByeDpiPrefs.loadSmartAutoUpdateRules(context))
                        )
                    }
                    sys.optJSONArray("smartPriorityGroups")?.let { arr ->
                        val tiers = mutableListOf<List<String>>()
                        for (ti in 0 until arr.length()) {
                            val sub = arr.optJSONArray(ti) ?: continue
                            val doms = mutableListOf<String>()
                            for (di in 0 until sub.length()) {
                                sub.optString(di).trim().lowercase(Locale.US).takeIf { it.isNotEmpty() }?.let { doms.add(it) }
                            }
                            if (doms.isNotEmpty()) tiers.add(doms.distinct())
                        }
                        if (tiers.isNotEmpty()) {
                            ByeDpiPrefs.saveSmartPriorityGroups(context, tiers)
                        }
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
                extras.optJSONObject("pendingHotChange")?.let { pObj ->
                    PendingChangeRecord.fromJson(pObj)?.let { incomingPending ->
                        val localPending = CoreState.loadPendingChangeFromDisk(context)
                        if (localPending == null || incomingPending.timestampMs >= localPending.timestampMs) {
                            CoreState.persistPendingChange(context, incomingPending)
                        }
                    }
                }
            }

            val namedMerge = ConfigHistoryManager.mergeSharedNamedVersions(
                filesDir = context.filesDir,
                incomingArr = extras?.optJSONArray("namedConfigVersions"),
                incomingDeletedObj = extras?.optJSONObject("deletedNamedConfigVersions")
            )
            val localActiveNamed = ConfigHistoryManager.resolveActiveManualNamedVersion(context.filesDir)
            val srcNamedKey = extras?.optString("sourceActiveNamedVersionKey", "")?.trim().orEmpty()
            val srcNamedTitle = extras?.optString("sourceActiveNamedVersionTitle", "")?.trim().orEmpty()

            val chosen = resolveProfileForDevice(finalCol, sync.deviceName, sync.activeProfileId)
            // Применяем единый общий YAML из файла синхронизации с учётом выбранной на устройстве именованной версии:
            // 1) если в общих версиях обновилась именно активная на этом устройстве именованная версия — сразу применяем её;
            // 2) если на этом устройстве выбрана своя именованная версия, а правки были в другой — рабочий конфиг не трогаем;
            // 3) если оба устройства работают с одной и той же версией (или без именованной версии) — подтягиваем sharedConfigYaml.
            val sharedYamlRaw = root.optString("sharedConfigYaml", "").trim()
            val rawImportedSharedParts = if (sharedYamlRaw.isNotEmpty()) {
                val sp = parseModularYaml(sharedYamlRaw)
                ConfigParts(
                    base = sp.first ?: CoreState.defaultBaseConfigYaml,
                    proxies = sp.second ?: CoreState.defaultProxiesConfigYaml,
                    rules = sp.third ?: CoreState.defaultRulesConfigYaml
                )
            } else {
                (importedCol.profiles.maxByOrNull { it.updatedAtMs } ?: chosen).toConfigParts()
            }
            when {
                namedMerge.updatedActiveParts != null -> {
                    val upd = namedMerge.updatedActiveParts
                    if (normYaml(upd.combineToConfigYaml()) != normYaml(currentParts.combineToConfigYaml())) {
                        ConfigHistoryManager.writeActivePartsWithoutSnapshot(context.filesDir, upd)
                        namedMerge.updatedActiveVersionId?.let { id ->
                            ConfigHistoryManager.setActiveVersionId(context.filesDir, id, preserveLastManual = false)
                        }
                    }
                }
                localActiveNamed != null && (srcNamedKey.isNotEmpty() || srcNamedTitle.isNotEmpty()) -> {
                    val localKey = localActiveNamed.syncKey.ifBlank { localActiveNamed.id }
                    val sameNamed = (srcNamedKey.isNotEmpty() && localKey == srcNamedKey) ||
                        (srcNamedTitle.isNotEmpty() && localActiveNamed.note.trim().equals(srcNamedTitle, ignoreCase = true))
                    if (sameNamed && normYaml(rawImportedSharedParts.combineToConfigYaml()) != normYaml(currentParts.combineToConfigYaml())) {
                        ConfigHistoryManager.saveParts(context.filesDir, rawImportedSharedParts, "Синхронизация (единый YAML)", isNamed = false)
                    }
                }
                else -> {
                    if (normYaml(rawImportedSharedParts.combineToConfigYaml()) != normYaml(currentParts.combineToConfigYaml())) {
                        ConfigHistoryManager.saveParts(context.filesDir, rawImportedSharedParts, "Синхронизация (единый YAML)", isNamed = false)
                    }
                }
            }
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
            val bytes = content.toByteArray(Charsets.UTF_8)
            if (uriOrPath.startsWith("/")) {
                val f = File(uriOrPath)
                f.parentFile?.mkdirs()
                f.writeBytes(bytes)
            } else {
                val uri = Uri.parse(uriOrPath)
                val resolver = context.contentResolver
                val errors = mutableListOf<String>()

                fun writeBytesToDocUri(docUri: Uri): Boolean {
                    fun tryStreamMode(mode: String?): Boolean {
                        return try {
                            val stream = if (mode != null) resolver.openOutputStream(docUri, mode) else resolver.openOutputStream(docUri)
                            if (stream == null) {
                                errors.add("${mode ?: "default"}=null")
                                false
                            } else {
                                stream.use { out ->
                                    out.write(bytes)
                                    out.flush()
                                    if (out is java.io.FileOutputStream) {
                                        runCatching { out.channel.truncate(bytes.size.toLong()) }
                                        runCatching { out.fd.sync() }
                                    }
                                }
                                true
                            }
                        } catch (t: Throwable) {
                            errors.add("${mode ?: "default"}:${t.javaClass.simpleName}:${t.message ?: ""}")
                            false
                        }
                    }

                    fun tryPfdRwRewrite(): Boolean {
                        return try {
                            val pfd = resolver.openFileDescriptor(docUri, "rw")
                            if (pfd == null) {
                                errors.add("pfd(rw)=null")
                                false
                            } else {
                                pfd.use { d ->
                                    java.io.FileOutputStream(d.fileDescriptor).use { fos ->
                                        runCatching { fos.channel.position(0L) }
                                        fos.write(bytes)
                                        fos.flush()
                                        runCatching { fos.channel.truncate(bytes.size.toLong()) }
                                        runCatching { fos.fd.sync() }
                                    }
                                }
                                true
                            }
                        } catch (t: Throwable) {
                            errors.add("pfd(rw):${t.javaClass.simpleName}:${t.message ?: ""}")
                            false
                        }
                    }

                    fun tryPfdMode(mode: String): Boolean {
                        return try {
                            val pfd = resolver.openFileDescriptor(docUri, mode)
                            if (pfd == null) {
                                errors.add("pfd($mode)=null")
                                false
                            } else {
                                android.os.ParcelFileDescriptor.AutoCloseOutputStream(pfd).use { out ->
                                    out.write(bytes)
                                    out.flush()
                                }
                                true
                            }
                        } catch (t: Throwable) {
                            errors.add("pfd($mode):${t.javaClass.simpleName}:${t.message ?: ""}")
                            false
                        }
                    }

                    // Облачные SAF-провайдеры (OneDrive / Google Drive) часто отдают EBADF на "wt" и на pre-truncate!
                    // Пробуем сначала "rwt", затем ParcelFileDescriptor("rw") + post-truncate, затем "w", default, "wt", pfd("w").
                    return tryStreamMode("rwt") ||
                        tryPfdRwRewrite() ||
                        tryStreamMode("w") ||
                        tryStreamMode(null) ||
                        tryStreamMode("wt") ||
                        tryPfdMode("w") ||
                        tryPfdMode("wt")
                }

                val ok = if (isTreeSyncUri(uri)) {
                    val childUri = resolveOrCreateTreeChildUri(context, uri, createIfMissing = true)
                    if (childUri != null && writeBytesToDocUri(childUri)) {
                        true
                    } else {
                        // Запасной путь для OneDrive: пересоздание файла в выбранной папке гарантированно обходит EBADF на перезаписи
                        val freshUri = recreateTreeChildUri(context, uri)
                        freshUri != null && writeBytesToDocUri(freshUri)
                    }
                } else {
                    writeBytesToDocUri(uri)
                }

                if (!ok) {
                    val detail = errors.distinct().take(3).joinToString(" | ").take(180).ifBlank { "нет прав на запись" }
                    error("Нет доступа на запись в синхронизацию ($detail). Для OneDrive выберите папку («Выбрать папку») или создайте новый файл кнопкой «Создать файл».")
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
                val targetUri = if (isTreeSyncUri(uri)) {
                    resolveOrCreateTreeChildUri(context, uri, createIfMissing = false)
                        ?: error("В выбранной папке ещё нет файла $DEFAULT_SYNC_FILE_NAME — нажмите «Записать»")
                } else {
                    uri
                }
                val stream = context.contentResolver.openInputStream(targetUri)
                    ?: error("Нет доступа на чтение выбранного файла")
                stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            }
        }
    }

    private fun scheduleAutoWriteSharedFile(context: Context, partsOverride: ConfigParts? = null) {
        val appCtx = context.applicationContext
        val task = Runnable {
            performAutoWriteSharedFile(appCtx, partsOverride)
        }
        // Облачные SAF-провайдеры (OneDrive) выполняют сетевой I/O и падают/блокируются на Main Thread!
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) {
            syncWriteExecutor.execute(task)
        } else {
            task.run()
        }
    }

    private fun performAutoWriteSharedFile(context: Context, partsOverride: ConfigParts? = null) = synchronized(syncIoLock) {
        val sync = loadSyncConfig(context)
        if (!sync.autoSyncOnSave || sync.syncUri.isBlank()) return
        val now = System.currentTimeMillis()
        runCatching {
            val currentParts = partsOverride ?: ConfigHistoryManager.loadOrMigrate(context.filesDir).parts
            val payload = exportSharedBundleJson(context, includeFullBackup = true, bumpTimestamp = false)
            writeToTarget(context, sync.syncUri, payload).onSuccess {
                markLocalWriteCompleted(context, payload, computeLocalFingerprint(context, currentParts))
                recordSyncStatus(context, "Автосохранено", now, errorMsg = "")
                CoreState.appendLog("INFO", "Sync", "Изменения записаны во внешний файл (${sync.syncDisplayName.ifBlank { "JSON" }}, ${payload.length} байт)")
            }.onFailure { err ->
                val errText = err.message?.takeIf { it.isNotBlank() } ?: "IO"
                recordSyncStatus(context, "Ошибка автозаписи: $errText", now, errorMsg = "ошибка записи: $errText")
                CoreState.appendLog("WARN", "Sync", "Не удалось записать изменения во внешний файл: $errText")
            }
        }.onFailure { err ->
            val errText = err.message?.takeIf { it.isNotBlank() } ?: "IO"
            recordSyncStatus(context, "Ошибка автозаписи: $errText", now, errorMsg = "ошибка записи: $errText")
            CoreState.appendLog("WARN", "Sync", "Ошибка автозаписи синхронизации: $errText")
        }
        Unit
    }

    private fun maybeAutoWriteSharedFile(context: Context) {
        scheduleAutoWriteSharedFile(context, partsOverride = null)
    }

    fun notifyNamedVersionsChanged(context: Context) {
        scheduleAutoWriteSharedFile(context, partsOverride = null)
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
        val incomingCol = parseCollectionJson(root)
        val local = loadCollection(context) ?: return@runCatching null
        val mergedHistory = mergeSyncHistoryLists(local.syncHistory, incomingCol.syncHistory)
        var profilesChanged = false
        val byId = linkedMapOf<String, AppProfile>()
        local.profiles.forEach { byId[it.id] = it }
        incomingCol.profiles.forEach { inc ->
            val prev = byId[inc.id]
            if (prev == null) {
                byId[inc.id] = inc
                profilesChanged = true
            } else if (inc.updatedAtMs > prev.updatedAtMs) {
                val incHasAnyOv = inc.overrideRulesYaml.isNotBlank() ||
                    inc.overrideProxiesYaml.isNotBlank() ||
                    inc.routingModeOverride.isNotBlank() ||
                    inc.dnsModeOverride.isNotBlank() ||
                    inc.globalProxyOverride.isNotBlank() ||
                    inc.wdttLinkOverride.isNotBlank()
                val nextWorkLink = inc.wdttLastWorkingLink.ifBlank { prev.wdttLastWorkingLink }
                val nextWorkDev = inc.wdttLastWorkingDeviceId.ifBlank { prev.wdttLastWorkingDeviceId }
                if (incHasAnyOv && (
                        inc.overrideRulesYaml != prev.overrideRulesYaml ||
                        inc.overrideProxiesYaml != prev.overrideProxiesYaml ||
                        inc.routingModeOverride != prev.routingModeOverride ||
                        inc.dnsModeOverride != prev.dnsModeOverride ||
                        inc.globalProxyOverride != prev.globalProxyOverride ||
                        inc.wdttLinkOverride != prev.wdttLinkOverride ||
                        nextWorkLink != prev.wdttLastWorkingLink ||
                        nextWorkDev != prev.wdttLastWorkingDeviceId
                    )
                ) {
                    byId[inc.id] = prev.copy(
                        overrideRulesYaml = inc.overrideRulesYaml,
                        overrideProxiesYaml = inc.overrideProxiesYaml,
                        routingModeOverride = inc.routingModeOverride,
                        dnsModeOverride = inc.dnsModeOverride,
                        globalProxyOverride = inc.globalProxyOverride,
                        wdttLinkOverride = inc.wdttLinkOverride,
                        wdttLastWorkingLink = nextWorkLink,
                        wdttLastWorkingDeviceId = nextWorkDev,
                        updatedAtMs = inc.updatedAtMs
                    )
                    profilesChanged = true
                } else if (inc.wdttLastWorkingLink.isNotBlank() && prev.wdttLastWorkingLink.isBlank()) {
                    byId[inc.id] = prev.copy(
                        wdttLastWorkingLink = inc.wdttLastWorkingLink,
                        wdttLastWorkingDeviceId = inc.wdttLastWorkingDeviceId.ifBlank { prev.wdttLastWorkingDeviceId }
                    )
                    profilesChanged = true
                }
            }
        }
        if (mergedHistory != local.syncHistory || profilesChanged) {
            val updated = local.copy(
                profiles = byId.values.toList(),
                syncHistory = mergedHistory
            )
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
                    if (p.overrideRulesYaml.isNotBlank()) put("overrideRulesYaml", p.overrideRulesYaml)
                    if (p.overrideProxiesYaml.isNotBlank()) put("overrideProxiesYaml", p.overrideProxiesYaml)
                    if (p.routingModeOverride.isNotBlank()) put("routingModeOverride", p.routingModeOverride)
                    if (p.dnsModeOverride.isNotBlank()) put("dnsModeOverride", p.dnsModeOverride)
                    if (p.globalProxyOverride.isNotBlank()) put("globalProxyOverride", p.globalProxyOverride)
                    if (p.wdttLinkOverride.isNotBlank()) put("wdttLinkOverride", p.wdttLinkOverride)
                    if (p.wdttLastWorkingLink.isNotBlank()) put("wdttLastWorkingLink", p.wdttLastWorkingLink)
                    if (p.wdttLastWorkingDeviceId.isNotBlank()) put("wdttLastWorkingDeviceId", p.wdttLastWorkingDeviceId)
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
                    updatedAtMs = o.optLong("updatedAtMs", System.currentTimeMillis()),
                    overrideRulesYaml = o.optString("overrideRulesYaml", ""),
                    overrideProxiesYaml = o.optString("overrideProxiesYaml", ""),
                    routingModeOverride = o.optString("routingModeOverride", ""),
                    dnsModeOverride = o.optString("dnsModeOverride", ""),
                    globalProxyOverride = o.optString("globalProxyOverride", ""),
                    wdttLinkOverride = o.optString("wdttLinkOverride", "").trim(),
                    wdttLastWorkingLink = o.optString("wdttLastWorkingLink", "").trim(),
                    wdttLastWorkingDeviceId = o.optString("wdttLastWorkingDeviceId", "").trim()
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

object ConfigAnonymizer {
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
                if (c == '{' || c == '[') depth++
                else if (c == '}' || c == ']') depth = (depth - 1).coerceAtLeast(0)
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
        val nextNum = proxyMap.values.count { it.startsWith("Proxy") && it.removePrefix("Proxy").let { s -> s.isNotEmpty() && s.all(Char::isDigit) } } + 1
        proxyMap[key] = "Proxy$nextNum"
    }

    private fun registerGroupName(rawName: String, groupMap: MutableMap<String, String>) {
        val clean = rawName.trim()
        if (clean.isEmpty()) return
        val key = clean.lowercase(Locale.US)
        if (groupMap.containsKey(key)) return
        if (clean.uppercase(Locale.US) in BUILTIN_TARGETS) return
        val nextNum = groupMap.values.count { it.startsWith("ProxyGroup") && it.removePrefix("ProxyGroup").let { s -> s.isNotEmpty() && s.all(Char::isDigit) } } + 1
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
                    ConfigParts(
                        p.optString("baseYaml", ""),
                        p.optString("proxiesYaml", ""),
                        p.optString("rulesYaml", "")
                    ).combineToConfigYaml()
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
                    ConfigParts(
                        p.optString("baseYaml", ""),
                        p.optString("proxiesYaml", ""),
                        p.optString("rulesYaml", "")
                    ).combineToConfigYaml()
                }
                val anonYaml = anonymizeYaml(fullYaml, proxyMap, groupMap)
                val parts = ProfileStore.parseModularYaml(anonYaml)
                if (p.has("configYaml")) p.put("configYaml", anonYaml)
                p.put("baseYaml", parts.first.orEmpty())
                p.put("proxiesYaml", parts.second.orEmpty())
                p.put("rulesYaml", parts.third.orEmpty())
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
                    if (p.has("lastWorkingLink")) p.put("lastWorkingLink", maskUrlToken(p.optString("lastWorkingLink", "")))
                    if (p.has("lastWorkingDeviceId")) p.put("lastWorkingDeviceId", maskDeterministic(p.optString("lastWorkingDeviceId", "")))
                    p.optJSONArray("hashes")?.let { hArr ->
                        val mh = JSONArray()
                        for (h in 0 until hArr.length()) mh.put(maskDeterministic(hArr.optString(h, "")))
                        p.put("hashes", mh)
                    }
                }
            }
            extras.optJSONObject("wdttKnownPairs")?.let { kp ->
                val masked = JSONObject()
                val keys = kp.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val v = kp.optString(k, "")
                    masked.put(maskUrlToken(k), maskDeterministic(v))
                }
                extras.put("wdttKnownPairs", masked)
            }
            extras.optJSONArray("namedConfigVersions")?.let { nvArr ->
                for (i in 0 until nvArr.length()) {
                    val nv = nvArr.optJSONObject(i) ?: continue
                    nv.put("syncKey", "ver-${i + 1}")
                    nv.put("title", "Version${i + 1}")
                    val fullNvYaml = nv.optString("yaml", "").ifBlank {
                        listOf(
                            nv.optString("baseYaml", "").trim(),
                            nv.optString("proxiesYaml", "").trim(),
                            nv.optString("rulesYaml", "").trim()
                        ).filter { it.isNotEmpty() }.joinToString("\n\n")
                    }
                    val anonNvYaml = anonymizeYaml(fullNvYaml, proxyMap, groupMap)
                    val parts = ProfileStore.parseModularYaml(anonNvYaml)
                    nv.put("yaml", anonNvYaml)
                    nv.put("baseYaml", parts.first.orEmpty())
                    nv.put("proxiesYaml", parts.second.orEmpty())
                    nv.put("rulesYaml", parts.third.orEmpty())
                }
            }
            extras.remove("deletedNamedConfigVersions")
            if (extras.has("sourceActiveNamedVersionKey")) extras.put("sourceActiveNamedVersionKey", "ver-active")
            if (extras.has("sourceActiveNamedVersionTitle")) extras.put("sourceActiveNamedVersionTitle", "ActiveVersion")
        }

        return root.toString(2)
    }
}
