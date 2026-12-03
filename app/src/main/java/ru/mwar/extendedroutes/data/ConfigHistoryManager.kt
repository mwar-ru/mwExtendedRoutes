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
    val file: File
)

object ConfigHistoryManager {
    private const val HISTORY_DIR = "config_history"
    private const val FILE_BASE = "config_base.yaml"
    private const val FILE_PROXIES = "config_proxies.yaml"
    private const val FILE_RULES = "config_rules.yaml"
    private const val FILE_MIGRATION_FLAG = "config_migration_notice.flag"

    private const val MARKER_TITLE_PREFIX = "### === MW_VERSION_TITLE:"
    private const val MARKER_TITLE_SUFFIX = "==="
    private const val MARKER_BASE = "### === MW_PART_1_BASE ==="
    private const val MARKER_PROXIES = "### === MW_PART_2_PROXIES ==="
    private const val MARKER_RULES = "### === MW_PART_3_RULES ==="

    const val MAX_VERSIONS = 20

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
            val parts = ConfigParts(
                base = baseFile.readText(),
                proxies = proxiesFile.readText(),
                rules = rulesFile.readText()
            )
            if (!mergedFile.exists()) {
                mergedFile.writeText(parts.combineToConfigYaml())
            }
            if (listVersions(filesDir).isEmpty()) {
                saveVersionSnapshot(filesDir, parts, "Исходная")
            }
            return ConfigLoadResult(parts, flagFile.exists())
        }

        // Проверяем, был ли у пользователя конфиг из предыдущей версии (v0.2.0 - v0.2.3)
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
                // Важно: mergedFile (config.yaml) НЕ перезаписываем до нажатия «Сохранить»,
                // чтобы VPN продолжал работать со старым конфигом, пока пользователь разбивает его по 3 вкладкам.
                saveVersionSnapshot(filesDir, migratedParts, "Миграция v0.2.4")
                return ConfigLoadResult(migratedParts, migrationWarningPending = true)
            }
        }

        // Чистая установка: создаём 3 дефолтных раздела и единый config.yaml
        val defaults = ConfigParts(
            base = CoreState.defaultBaseConfigYaml,
            proxies = CoreState.defaultProxiesConfigYaml,
            rules = CoreState.defaultRulesConfigYaml
        )
        baseFile.writeText(defaults.base)
        proxiesFile.writeText(defaults.proxies)
        rulesFile.writeText(defaults.rules)
        mergedFile.writeText(defaults.combineToConfigYaml())
        saveVersionSnapshot(filesDir, defaults, "Исходная")
        return ConfigLoadResult(defaults, migrationWarningPending = false)
    }

    fun dismissMigrationNotice(filesDir: File) {
        val flagFile = File(filesDir, FILE_MIGRATION_FLAG)
        if (flagFile.exists()) {
            runCatching { flagFile.delete() }
        }
    }

    fun saveParts(filesDir: File, parts: ConfigParts, note: String = "Сохранено"): List<ConfigVersion> {
        File(filesDir, FILE_BASE).writeText(parts.base)
        File(filesDir, FILE_PROXIES).writeText(parts.proxies)
        File(filesDir, FILE_RULES).writeText(parts.rules)
        File(filesDir, MwVpnService.CONFIG_FILE_NAME).writeText(parts.combineToConfigYaml())
        dismissMigrationNotice(filesDir)
        saveVersionSnapshot(filesDir, parts, note)
        return listVersions(filesDir)
    }

    fun saveVersionSnapshot(filesDir: File, parts: ConfigParts, note: String = "Сохранено"): ConfigVersion {
        val dir = getHistoryDir(filesDir)
        val cleanTitle = sanitizeTitle(note)
        val serialized = serializeSnapshot(parts, cleanTitle)
        val existing = listVersions(filesDir)
        val latest = existing.firstOrNull()
        if (latest != null) {
            val latestContent = runCatching { latest.file.readText() }.getOrNull()
            if (latestContent == serialized) {
                return latest
            }
        }

        val now = System.currentTimeMillis()
        val safeNote = cleanTitle.replace(Regex("[^a-zA-Zа-яА-Я0-9_-]"), "_").take(24).ifBlank { "saved" }
        val fileName = "v_${now}_${safeNote}.yaml"
        val outFile = File(dir, fileName)
        outFile.writeText(serialized)

        pruneOldVersions(dir)

        val combined = parts.combineToConfigYaml()
        val lines = if (combined.isEmpty()) 0 else combined.count { it == '\n' } + 1
        return ConfigVersion(
            id = fileName,
            timestampMs = now,
            formattedTime = displayFmt.format(Date(now)),
            sizeBytes = combined.toByteArray(Charsets.UTF_8).size,
            lineCount = lines,
            note = cleanTitle,
            file = outFile
        )
    }

    fun renameVersion(filesDir: File, version: ConfigVersion, newTitle: String): List<ConfigVersion> {
        if (!version.file.exists()) return listVersions(filesDir)
        val cleanTitle = sanitizeTitle(newTitle)
        val parts = readVersionParts(version)
        version.file.writeText(serializeSnapshot(parts, cleanTitle))
        return listVersions(filesDir)
    }

    fun listVersions(filesDir: File): List<ConfigVersion> {
        val dir = getHistoryDir(filesDir)
        val files = dir.listFiles { f -> f.isFile && f.name.endsWith(".yaml") } ?: return emptyList()
        return files.mapNotNull { f ->
            val ts = parseTimestamp(f.name) ?: f.lastModified()
            val raw = runCatching { f.readText() }.getOrDefault("")
            val note = parseTitleFromSnapshot(raw) ?: parseNote(f.name)
            val parts = parseSnapshot(raw)
            val combined = parts.combineToConfigYaml()
            val lines = if (combined.isEmpty()) 0 else combined.count { it == '\n' } + 1
            ConfigVersion(
                id = f.name,
                timestampMs = ts,
                formattedTime = displayFmt.format(Date(ts)),
                sizeBytes = combined.toByteArray(Charsets.UTF_8).size,
                lineCount = lines,
                note = note,
                file = f
            )
        }.sortedByDescending { it.timestampMs }.take(MAX_VERSIONS)
    }

    fun readVersionParts(version: ConfigVersion): ConfigParts {
        val raw = runCatching { version.file.readText() }.getOrDefault("")
        return parseSnapshot(raw)
    }

    private fun sanitizeTitle(raw: String): String {
        return raw.replace('\n', ' ').replace('\r', ' ').trim().take(48).ifBlank { "Сохранено" }
    }

    private fun serializeSnapshot(parts: ConfigParts, title: String): String {
        return buildString {
            append(MARKER_TITLE_PREFIX).append(' ').append(sanitizeTitle(title)).append(' ').append(MARKER_TITLE_SUFFIX).append('\n')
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
        // Обратная совместимость со старыми однофайловыми снимками
        return ConfigParts(
            base = CoreState.defaultBaseConfigYaml,
            proxies = CoreState.defaultProxiesConfigYaml,
            rules = raw
        )
    }

    private fun pruneOldVersions(dir: File) {
        val files = dir.listFiles { f -> f.isFile && f.name.endsWith(".yaml") } ?: return
        val sorted = files.sortedByDescending { parseTimestamp(it.name) ?: it.lastModified() }
        if (sorted.size > MAX_VERSIONS) {
            sorted.drop(MAX_VERSIONS).forEach { runCatching { it.delete() } }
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
