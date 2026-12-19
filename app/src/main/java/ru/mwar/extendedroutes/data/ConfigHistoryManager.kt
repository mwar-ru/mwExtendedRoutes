package ru.mwar.extendedroutes.data

import ru.mwar.extendedroutes.service.MwVpnService
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class ConfigParts(
    val base: String,
    val proxies: String,
    val rules: String
) {
    fun combineToConfigYaml(): String {
        return listOf(base.trim(), proxies.trim(), rules.trim())
            .filter { it.isNotEmpty() }
            .joinToString("\n\n") + "\n"
    }

    companion object {
        fun splitFromConfigYaml(yaml: String): ConfigParts {
            val normalized = yaml.replace("\r\n", "\n")
            val lines = normalized.lines()
            val p1 = mutableListOf<String>()
            val p2 = mutableListOf<String>()
            val p3 = mutableListOf<String>()
            var section = 1
            for (line in lines) {
                val t = line.trim()
                if (t == "### === MW_PART_1_BASE ===") { section = 1; continue }
                if (t == "### === MW_PART_2_PROXIES ===") { section = 2; continue }
                if (t == "### === MW_PART_3_RULES ===") { section = 3; continue }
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
            return ConfigParts(
                base = p1.joinToString("\n").trim(),
                proxies = p2.joinToString("\n").trim(),
                rules = p3.joinToString("\n").trim()
            )
        }
    }
}

data class ConfigLoadResult(
    val parts: ConfigParts,
    val migrationWarningPending: Boolean
)

data class ConfigVersion(
    val id: String,
    val timestampMs: Long,
    val formattedTime: String,
    val sizeBytes: Int,
    val lineCount: Int,
    val note: String,
    val isNamed: Boolean,
    val file: File
)

object ConfigHistoryManager {
    private const val HISTORY_DIR = "config_history"
    private const val FILE_BASE = "config_base.yaml"
    private const val FILE_PROXIES = "config_proxies.yaml"
    private const val FILE_RULES = "config_rules.yaml"
    private const val FILE_MIGRATION_FLAG = "config_migration_notice.flag"
    private const val FILE_ACTIVE_VERSION_ID = "config_active_version_id.txt"
    private const val FILE_LAST_MANUAL_VERSION_ID = "config_last_manual_version_id.txt"

    const val REFERENCE_VERSION_ID = "__reference_default__"
    const val SMART_RULES_VERSION_PREFIX = "Автоматическое улучшение:"

    private const val MARKER_TITLE_PREFIX = "### === MW_VERSION_TITLE:"
    private const val MARKER_NAMED_PREFIX = "### === MW_VERSION_NAMED:"
    private const val MARKER_TITLE_SUFFIX = "==="
    private const val MARKER_BASE = "### === MW_PART_1_BASE ==="
    private const val MARKER_PROXIES = "### === MW_PART_2_PROXIES ==="
    private const val MARKER_RULES = "### === MW_PART_3_RULES ==="

    const val MAX_UNNAMED_VERSIONS = 20

    fun getActiveVersionId(filesDir: File): String? {
        val f = File(filesDir, FILE_ACTIVE_VERSION_ID)
        if (!f.exists()) return null
        return runCatching { f.readText(Charsets.UTF_8).trim().ifBlank { null } }.getOrNull()
    }

    fun getLastManualVersionId(filesDir: File): String? {
        val f = File(filesDir, FILE_LAST_MANUAL_VERSION_ID)
        if (!f.exists()) return null
        return runCatching { f.readText(Charsets.UTF_8).trim().ifBlank { null } }.getOrNull()
    }

    fun setActiveVersionId(filesDir: File, id: String?, preserveLastManual: Boolean = false) {
        val clean = id?.trim().orEmpty()
        val f = File(filesDir, FILE_ACTIVE_VERSION_ID)
        runCatching {
            if (clean.isEmpty()) {
                if (f.exists()) f.delete()
            } else {
                f.writeText(clean, Charsets.UTF_8)
            }
        }
        if (!preserveLastManual) {
            val mf = File(filesDir, FILE_LAST_MANUAL_VERSION_ID)
            if (clean.isEmpty() || clean == REFERENCE_VERSION_ID) {
                runCatching { if (mf.exists()) mf.delete() }
            } else {
                val matched = listVersions(filesDir).firstOrNull { it.id == clean }
                if (matched != null && matched.isNamed && !matched.note.startsWith(SMART_RULES_VERSION_PREFIX)) {
                    runCatching { mf.writeText(clean, Charsets.UTF_8) }
                }
            }
        }
    }

    private val displayFmt = SimpleDateFormat("dd.MM.yyyy HH:mm:ss", Locale.getDefault())

    private fun getHistoryDir(filesDir: File): File {
        val dir = File(filesDir, HISTORY_DIR)
        if (!dir.exists()) {
            dir.mkdirs()
        }
        return dir
    }

    fun loadOrMigrate(filesDir: File): ConfigLoadResult {
        val baseFile = File(filesDir, FILE_BASE)
        val proxiesFile = File(filesDir, FILE_PROXIES)
        val rulesFile = File(filesDir, FILE_RULES)
        val flagFile = File(filesDir, FILE_MIGRATION_FLAG)
        val mergedFile = File(filesDir, MwVpnService.CONFIG_FILE_NAME)

        if (baseFile.exists() && proxiesFile.exists() && rulesFile.exists()) {
            val rawProxies = proxiesFile.readText()
            val rawRules = rulesFile.readText()
            val (cleanProxies, cleanRules) = ProxyLinkParser.cleanupLegacyPwdtt(rawProxies, rawRules)
            val parts = ConfigParts(
                base = baseFile.readText(),
                proxies = cleanProxies,
                rules = cleanRules
            )
            if (cleanProxies != rawProxies || cleanRules != rawRules) {
                proxiesFile.writeText(cleanProxies)
                rulesFile.writeText(cleanRules)
                mergedFile.writeText(parts.combineToConfigYaml())
            } else if (!mergedFile.exists()) {
                mergedFile.writeText(parts.combineToConfigYaml())
            }
            if (listVersions(filesDir).isEmpty()) {
                saveVersionSnapshot(filesDir, parts, note = "Исходная", isNamed = false)
            }
            return ConfigLoadResult(parts, flagFile.exists())
        }

        if (mergedFile.exists()) {
            val legacyYaml = mergedFile.readText()
            if (legacyYaml.isNotBlank()) {
                val migratedParts = ConfigParts(
                    base = CoreState.defaultBaseConfigYaml,
                    proxies = CoreState.defaultProxiesConfigYaml,
                    rules = legacyYaml
                )
                baseFile.writeText(migratedParts.base)
                proxiesFile.writeText(migratedParts.proxies)
                rulesFile.writeText(migratedParts.rules)
                flagFile.writeText("pending")
                saveVersionSnapshot(filesDir, migratedParts, note = "Миграция v0.2.4", isNamed = true)
                return ConfigLoadResult(migratedParts, migrationWarningPending = true)
            }
        }

        val defaults = ConfigParts(
            base = CoreState.defaultBaseConfigYaml,
            proxies = CoreState.defaultProxiesConfigYaml,
            rules = CoreState.defaultRulesConfigYaml
        )
        baseFile.writeText(defaults.base)
        proxiesFile.writeText(defaults.proxies)
        rulesFile.writeText(defaults.rules)
        mergedFile.writeText(defaults.combineToConfigYaml())
        saveVersionSnapshot(filesDir, defaults, note = "Исходная", isNamed = false, markActive = false)
        setActiveVersionId(filesDir, REFERENCE_VERSION_ID)
        return ConfigLoadResult(defaults, migrationWarningPending = false)
    }

    fun dismissMigrationNotice(filesDir: File) {
        val flagFile = File(filesDir, FILE_MIGRATION_FLAG)
        if (flagFile.exists()) {
            runCatching { flagFile.delete() }
        }
    }

    fun saveParts(
        filesDir: File,
        parts: ConfigParts,
        note: String = "Сохранено",
        isNamed: Boolean = false
    ): List<ConfigVersion> {
        File(filesDir, FILE_BASE).writeText(parts.base)
        File(filesDir, FILE_PROXIES).writeText(parts.proxies)
        File(filesDir, FILE_RULES).writeText(parts.rules)
        File(filesDir, MwVpnService.CONFIG_FILE_NAME).writeText(parts.combineToConfigYaml())
        dismissMigrationNotice(filesDir)
        saveVersionSnapshot(filesDir, parts, note, isNamed)
        return listVersions(filesDir)
    }

    fun saveVersionSnapshot(
        filesDir: File,
        parts: ConfigParts,
        note: String = "Сохранено",
        isNamed: Boolean = false,
        markActive: Boolean = true
    ): ConfigVersion {
        val dir = getHistoryDir(filesDir)
        val cleanTitle = sanitizeTitle(note)
        val serialized = serializeSnapshot(parts, cleanTitle, isNamed)
        val existing = listVersions(filesDir)
        val latest = existing.firstOrNull()
        if (latest != null && !isNamed && !latest.isNamed) {
            val latestParts = readVersionParts(latest)
            if (latestParts == parts) {
                if (markActive) setActiveVersionId(filesDir, latest.id, preserveLastManual = true)
                return latest
            }
        }

        val now = System.currentTimeMillis()
        val safeNote = cleanTitle.replace(Regex("[^a-zA-Zа-яА-Я0-9_-]"), "_").take(24).ifBlank { "saved" }
        val fileName = "v_${now}_${safeNote}.yaml"
        val outFile = File(dir, fileName)
        outFile.writeText(serialized)

        pruneOldUnnamedVersions(dir)

        val combined = parts.combineToConfigYaml()
        val lines = if (combined.isEmpty()) 0 else combined.count { it == '\n' } + 1
        val created = ConfigVersion(
            id = fileName,
            timestampMs = now,
            formattedTime = displayFmt.format(Date(now)),
            sizeBytes = combined.toByteArray(Charsets.UTF_8).size,
            lineCount = lines,
            note = cleanTitle,
            isNamed = isNamed,
            file = outFile
        )
        if (markActive) {
            val isManualNamed = isNamed && !cleanTitle.startsWith(SMART_RULES_VERSION_PREFIX)
            setActiveVersionId(filesDir, created.id, preserveLastManual = !isManualNamed)
        }
        return created
    }

    fun savePartsUpsertingNamedByPrefix(
        filesDir: File,
        parts: ConfigParts,
        prefix: String,
        note: String
    ): List<ConfigVersion> {
        File(filesDir, FILE_BASE).writeText(parts.base)
        File(filesDir, FILE_PROXIES).writeText(parts.proxies)
        File(filesDir, FILE_RULES).writeText(parts.rules)
        File(filesDir, MwVpnService.CONFIG_FILE_NAME).writeText(parts.combineToConfigYaml())
        dismissMigrationNotice(filesDir)
        listVersions(filesDir)
            .filter { it.isNamed && it.note.startsWith(prefix) }
            .forEach { old ->
                if (old.file.exists()) runCatching { old.file.delete() }
            }
        val created = saveVersionSnapshot(filesDir, parts, note, isNamed = true, markActive = false)
        setActiveVersionId(filesDir, created.id, preserveLastManual = true)
        return listVersions(filesDir)
    }

    fun renameVersion(filesDir: File, version: ConfigVersion, newTitle: String): List<ConfigVersion> {
        if (!version.file.exists()) return listVersions(filesDir)
        val trimmed = newTitle.replace('\n', ' ').replace('\r', ' ').trim().take(240)
        val isNowNamed = trimmed.isNotEmpty()
        val finalTitle = if (isNowNamed) trimmed else "Сохранено"
        val parts = readVersionParts(version)
        version.file.writeText(serializeSnapshot(parts, finalTitle, isNowNamed))
        pruneOldUnnamedVersions(getHistoryDir(filesDir))
        if (getActiveVersionId(filesDir) == version.id && isNowNamed && !finalTitle.startsWith(SMART_RULES_VERSION_PREFIX)) {
            runCatching { File(filesDir, FILE_LAST_MANUAL_VERSION_ID).writeText(version.id, Charsets.UTF_8) }
        }
        return listVersions(filesDir)
    }

    fun overwriteVersion(
        filesDir: File,
        version: ConfigVersion,
        parts: ConfigParts,
        markActive: Boolean = true
    ): List<ConfigVersion> {
        val dir = getHistoryDir(filesDir)
        val cleanTitle = sanitizeTitle(version.note)
        val serialized = serializeSnapshot(parts, cleanTitle, version.isNamed)
        val now = System.currentTimeMillis()
        val safeNote = cleanTitle.replace(Regex("[^a-zA-Zа-яА-Я0-9_-]"), "_").take(24).ifBlank { "saved" }
        val fileName = "v_${now}_${safeNote}.yaml"
        val outFile = File(dir, fileName)
        outFile.writeText(serialized)
        if (version.file.exists() && version.file.absolutePath != outFile.absolutePath) {
            runCatching { version.file.delete() }
        }
        pruneOldUnnamedVersions(dir)
        if (markActive || getActiveVersionId(filesDir) == version.id) {
            val isManualNamed = version.isNamed && !cleanTitle.startsWith(SMART_RULES_VERSION_PREFIX)
            setActiveVersionId(filesDir, fileName, preserveLastManual = !isManualNamed)
        } else if (getLastManualVersionId(filesDir) == version.id) {
            runCatching { File(filesDir, FILE_LAST_MANUAL_VERSION_ID).writeText(fileName, Charsets.UTF_8) }
        }
        return listVersions(filesDir)
    }

    fun writeActivePartsWithoutSnapshot(filesDir: File, parts: ConfigParts) {
        File(filesDir, FILE_BASE).writeText(parts.base)
        File(filesDir, FILE_PROXIES).writeText(parts.proxies)
        File(filesDir, FILE_RULES).writeText(parts.rules)
        File(filesDir, MwVpnService.CONFIG_FILE_NAME).writeText(parts.combineToConfigYaml())
        dismissMigrationNotice(filesDir)
    }

    fun deleteVersion(filesDir: File, version: ConfigVersion): List<ConfigVersion> {
        if (version.file.exists()) {
            runCatching { version.file.delete() }
        }
        if (getActiveVersionId(filesDir) == version.id) {
            setActiveVersionId(filesDir, null, preserveLastManual = true)
        }
        if (getLastManualVersionId(filesDir) == version.id) {
            runCatching {
                val mf = File(filesDir, FILE_LAST_MANUAL_VERSION_ID)
                if (mf.exists()) mf.delete()
            }
        }
        return listVersions(filesDir)
    }

    /** Удаляет только авто-версии (без заданного пользователем имени) по набору ID. */
    fun deleteUnnamedVersionsByIds(filesDir: File, ids: Set<String>): List<ConfigVersion> {
        if (ids.isEmpty()) return listVersions(filesDir)
        listVersions(filesDir).forEach { v ->
            if (v.id in ids && !v.isNamed && v.file.exists()) {
                runCatching { v.file.delete() }
            }
        }
        if (getActiveVersionId(filesDir) in ids) {
            setActiveVersionId(filesDir, null, preserveLastManual = true)
        }
        return listVersions(filesDir)
    }

    fun listVersions(filesDir: File): List<ConfigVersion> {
        val dir = getHistoryDir(filesDir)
        val files = dir.listFiles { f -> f.isFile && f.name.endsWith(".yaml") } ?: return emptyList()
        return files.mapNotNull { f ->
            val ts = parseTimestamp(f.name) ?: f.lastModified()
            val raw = runCatching { f.readText() }.getOrDefault("")
            val title = parseTitleFromSnapshot(raw) ?: parseNote(f.name)
            val named = parseNamedFlagFromSnapshot(raw, title)
            val parts = parseSnapshot(raw)
            val combined = parts.combineToConfigYaml()
            val lines = if (combined.isEmpty()) 0 else combined.count { it == '\n' } + 1
            ConfigVersion(
                id = f.name,
                timestampMs = ts,
                formattedTime = displayFmt.format(Date(ts)),
                sizeBytes = combined.toByteArray(Charsets.UTF_8).size,
                lineCount = lines,
                note = title,
                isNamed = named,
                file = f
            )
        }.sortedByDescending { it.timestampMs }
    }

    fun readVersionParts(version: ConfigVersion): ConfigParts {
        val raw = runCatching { version.file.readText() }.getOrDefault("")
        return parseSnapshot(raw)
    }

    private fun sanitizeTitle(raw: String): String {
        return raw.replace('\n', ' ').replace('\r', ' ').trim().take(240).ifBlank { "Сохранено" }
    }

    private fun serializeSnapshot(parts: ConfigParts, title: String, isNamed: Boolean): String {
        return buildString {
            append(MARKER_TITLE_PREFIX).append(' ').append(sanitizeTitle(title)).append(' ').append(MARKER_TITLE_SUFFIX).append('\n')
            append(MARKER_NAMED_PREFIX).append(' ').append(if (isNamed) "1" else "0").append(' ').append(MARKER_TITLE_SUFFIX).append('\n')
            append(MARKER_BASE).append('\n')
            append(parts.base).append('\n')
            append(MARKER_PROXIES).append('\n')
            append(parts.proxies).append('\n')
            append(MARKER_RULES).append('\n')
            append(parts.rules)
        }
    }

    private fun parseTitleFromSnapshot(raw: String): String? {
        val firstLine = raw.lineSequence().firstOrNull()?.trim() ?: return null
        if (!firstLine.startsWith(MARKER_TITLE_PREFIX) || !firstLine.endsWith(MARKER_TITLE_SUFFIX)) {
            return null
        }
        val inner = firstLine
            .removePrefix(MARKER_TITLE_PREFIX)
            .removeSuffix(MARKER_TITLE_SUFFIX)
            .trim()
        return inner.ifBlank { null }
    }

    private fun parseNamedFlagFromSnapshot(raw: String, title: String): Boolean {
        for (line in raw.lineSequence().take(4)) {
            val trimmed = line.trim()
            if (trimmed.startsWith(MARKER_NAMED_PREFIX) && trimmed.endsWith(MARKER_TITLE_SUFFIX)) {
                val inner = trimmed
                    .removePrefix(MARKER_NAMED_PREFIX)
                    .removeSuffix(MARKER_TITLE_SUFFIX)
                    .trim()
                return inner == "1" || inner.equals("true", ignoreCase = true)
            }
        }
        val autoTitles = setOf("Сохранено", "Исходная", "До сброса", "Сброс раздела", "Сброс всех", "Откат")
        return title !in autoTitles && !title.startsWith("Откат:")
    }

    private fun parseSnapshot(raw: String): ConfigParts {
        val idxBase = raw.indexOf(MARKER_BASE)
        val idxProxies = raw.indexOf(MARKER_PROXIES)
        val idxRules = raw.indexOf(MARKER_RULES)
        if (idxBase >= 0 && idxProxies > idxBase && idxRules > idxProxies) {
            val base = raw.substring(idxBase + MARKER_BASE.length, idxProxies).trim('\n', '\r')
            val proxies = raw.substring(idxProxies + MARKER_PROXIES.length, idxRules).trim('\n', '\r')
            val rules = raw.substring(idxRules + MARKER_RULES.length).trim('\n', '\r')
            return ConfigParts(base = base, proxies = proxies, rules = rules)
        }
        return ConfigParts(
            base = CoreState.defaultBaseConfigYaml,
            proxies = CoreState.defaultProxiesConfigYaml,
            rules = raw
        )
    }

    // Именованные версии храним БЕЗ ОГРАНИЧЕНИЙ; удаляем только старые безымянные (сверх 20)
    private fun pruneOldUnnamedVersions(dir: File) {
        val files = dir.listFiles { f -> f.isFile && f.name.endsWith(".yaml") } ?: return
        val unnamed = files.filter { f ->
            val raw = runCatching { f.readText() }.getOrDefault("")
            val title = parseTitleFromSnapshot(raw) ?: parseNote(f.name)
            !parseNamedFlagFromSnapshot(raw, title)
        }.sortedByDescending { parseTimestamp(it.name) ?: it.lastModified() }
        if (unnamed.size > MAX_UNNAMED_VERSIONS) {
            unnamed.drop(MAX_UNNAMED_VERSIONS).forEach { runCatching { it.delete() } }
        }
    }

    private fun parseTimestamp(name: String): Long? {
        val parts = name.removeSuffix(".yaml").split("_")
        return if (parts.size >= 2) parts[1].toLongOrNull() else null
    }

    private fun parseNote(name: String): String {
        val parts = name.removeSuffix(".yaml").split("_")
        return if (parts.size >= 3) {
            parts.drop(2).joinToString(" ").replace("_", " ").ifBlank { "Сохранено" }
        } else {
            "Сохранено"
        }
    }
}
