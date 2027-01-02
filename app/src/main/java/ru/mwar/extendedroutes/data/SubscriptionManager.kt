package ru.mwar.extendedroutes.data

import android.content.Context
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

data class ProxySubscription(
    val id: String,
    val name: String,
    val url: String,
    val enabled: Boolean = true,
    val lastUpdatedMs: Long = 0L,
    val proxyCount: Int = 0,
    val uploadBytes: Long = 0L,
    val downloadBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val expireEpochSec: Long = 0L,
    val lastError: String = "",
    val proxyNames: List<String> = emptyList()
) {
    val usedBytes: Long get() = (uploadBytes + downloadBytes).coerceAtLeast(0L)
}

data class SubscriptionApplyResult(
    val subscription: ProxySubscription,
    val updatedProxiesYaml: String,
    val updatedRulesYaml: String,
    val groupName: String
)

data class GeoFileInfo(
    val fileName: String,
    val downloadUrl: String,
    val exists: Boolean,
    val sizeBytes: Long,
    val lastModifiedMs: Long
)

object SubscriptionManager {
    private const val PREF_NAME = "mw_subscriptions_prefs"
    private const val KEY_SUBS_JSON = "subscriptions_json"
    private val dateFmt = SimpleDateFormat("dd.MM.yyyy", Locale.getDefault())
    private val timeFmt = SimpleDateFormat("dd.MM HH:mm", Locale.getDefault())

    private val GEO_SPECS = listOf(
        "geoip.metadb" to "https://github.com/MetaCubeX/meta-rules-dat/releases/latest/download/geoip.metadb",
        "geosite.dat" to "https://github.com/MetaCubeX/meta-rules-dat/releases/latest/download/geosite.dat",
        "country.mmdb" to "https://github.com/MetaCubeX/meta-rules-dat/releases/latest/download/country.mmdb"
    )

    fun loadSubscriptions(context: Context): List<ProxySubscription> {
        val raw = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .getString(KEY_SUBS_JSON, null) ?: return emptyList()
        return runCatching { parseSubscriptionsArray(JSONArray(raw)) }.getOrDefault(emptyList())
    }

    fun saveSubscriptions(context: Context, list: List<ProxySubscription>) {
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_SUBS_JSON, serializeSubscriptionsArray(list).toString())
            .apply()
    }

    fun serializeSubscriptionsArray(list: List<ProxySubscription>): JSONArray {
        val arr = JSONArray()
        list.forEach { s ->
            arr.put(
                JSONObject().apply {
                    put("id", s.id)
                    put("name", s.name)
                    put("url", s.url)
                    put("enabled", s.enabled)
                    put("lastUpdatedMs", s.lastUpdatedMs)
                    put("proxyCount", s.proxyCount)
                    put("uploadBytes", s.uploadBytes)
                    put("downloadBytes", s.downloadBytes)
                    put("totalBytes", s.totalBytes)
                    put("expireEpochSec", s.expireEpochSec)
                    put("lastError", s.lastError)
                    put("proxyNames", JSONArray(s.proxyNames))
                }
            )
        }
        return arr
    }

    fun parseSubscriptionsArray(arr: JSONArray): List<ProxySubscription> {
        val out = mutableListOf<ProxySubscription>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val url = o.optString("url").trim()
            if (url.isEmpty()) continue
            val pArr = o.optJSONArray("proxyNames")
            val names = mutableListOf<String>()
            if (pArr != null) {
                for (j in 0 until pArr.length()) {
                    pArr.optString(j).trim().takeIf { it.isNotEmpty() }?.let { names.add(it) }
                }
            }
            out.add(
                ProxySubscription(
                    id = o.optString("id").ifBlank { UUID.randomUUID().toString().take(8) },
                    name = o.optString("name").ifBlank { "Подписка ${i + 1}" },
                    url = url,
                    enabled = o.optBoolean("enabled", true),
                    lastUpdatedMs = o.optLong("lastUpdatedMs", 0L),
                    proxyCount = o.optInt("proxyCount", names.size),
                    uploadBytes = o.optLong("uploadBytes", 0L),
                    downloadBytes = o.optLong("downloadBytes", 0L),
                    totalBytes = o.optLong("totalBytes", 0L),
                    expireEpochSec = o.optLong("expireEpochSec", 0L),
                    lastError = o.optString("lastError"),
                    proxyNames = names
                )
            )
        }
        return out
    }

    fun formatBytesShort(bytes: Long): String {
        if (bytes <= 0L) return "0 Б"
        val kb = 1024.0
        val mb = kb * 1024.0
        val gb = mb * 1024.0
        return when {
            bytes >= gb -> String.format(Locale.US, "%.2f ГБ", bytes / gb)
            bytes >= mb -> String.format(Locale.US, "%.1f МБ", bytes / mb)
            bytes >= kb -> String.format(Locale.US, "%.0f КБ", bytes / kb)
            else -> "$bytes Б"
        }
    }

    fun formatExpireDate(epochSec: Long): String {
        if (epochSec <= 0L) return ""
        return dateFmt.format(Date(epochSec * 1000L))
    }

    fun formatUpdated(ms: Long): String {
        if (ms <= 0L) return "не обновлялась"
        return timeFmt.format(Date(ms))
    }

    private fun startMarker(subId: String) = "  # === SUB:$subId:START ==="
    private fun endMarker(subId: String) = "  # === SUB:$subId:END ==="

    fun groupNameForSubscription(sub: ProxySubscription): String {
        val clean = ProxyLinkParser.sanitizeProxyName(sub.name).ifEmpty { "Subscription" }
        return "Sub-$clean"
    }

    fun isExpiringSoon(expireEpochSec: Long): Boolean {
        if (expireEpochSec <= 0L) return false
        val remainSec = expireEpochSec - (System.currentTimeMillis() / 1000L)
        return remainSec <= 3L * 86_400L
    }

    fun isExpired(expireEpochSec: Long): Boolean {
        if (expireEpochSec <= 0L) return false
        return expireEpochSec <= (System.currentTimeMillis() / 1000L)
    }

    fun isQuotaLow(usedBytes: Long, totalBytes: Long): Boolean {
        if (totalBytes <= 0L) return false
        return usedBytes.toDouble() / totalBytes.toDouble() >= 0.85
    }

    private fun openHttpConnection(
        urlStr: String,
        userAgent: String,
        connectTimeoutMs: Int,
        readTimeoutMs: Int,
        proxyPort: Int
    ): HttpURLConnection {
        val url = URL(urlStr)
        val conn = if (proxyPort in 1..65535) {
            url.openConnection(Proxy(Proxy.Type.HTTP, InetSocketAddress("127.0.0.1", proxyPort))) as HttpURLConnection
        } else {
            url.openConnection() as HttpURLConnection
        }
        return conn.apply {
            requestMethod = "GET"
            connectTimeout = connectTimeoutMs
            readTimeout = readTimeoutMs
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", userAgent)
            setRequestProperty("Accept", "*/*")
        }
    }

    private fun resolveFallbackMixedPort(): Int {
        return if (CoreState.state.value.running) 7897 else 0
    }

    private fun openWithFallback(
        urlStr: String,
        userAgent: String,
        connectTimeoutMs: Int,
        readTimeoutMs: Int
    ): HttpURLConnection {
        val localPort = resolveFallbackMixedPort()
        var firstErr: Throwable? = null
        // 1. Прямая попытка (быстро если ресурс доступен напрямую)
        try {
            val conn = openHttpConnection(urlStr, userAgent, connectTimeoutMs, readTimeoutMs, 0)
            val code = conn.responseCode
            if (code in 200..299 || localPort <= 0) return conn
            conn.disconnect()
            firstErr = IllegalStateException("HTTP $code")
        } catch (t: Throwable) {
            firstErr = t
            if (localPort <= 0) throw t
        }
        // 2. Фоллбэк через локальный Mihomo mixed-port (само приложение исключено из TUN VPN)
        return try {
            openHttpConnection(urlStr, userAgent, connectTimeoutMs, readTimeoutMs, localPort).also {
                it.responseCode // прогреваем соединение
            }
        } catch (proxyErr: Throwable) {
            throw (firstErr ?: proxyErr)
        }
    }

    suspend fun fetchAndApplySubscription(
        sub: ProxySubscription,
        currentProxiesYaml: String,
        currentRulesYaml: String
    ): Result<SubscriptionApplyResult> = withContext(Dispatchers.IO) {
        runCatching {
            val conn = openWithFallback(
                urlStr = sub.url,
                userAgent = "clash-verge/v2.0.0 mihomo/1.19 mwExtendedRoutes/1.3.10",
                connectTimeoutMs = 15_000,
                readTimeoutMs = 20_000
            )
            val code = conn.responseCode
            val userInfoHeader = conn.getHeaderField("subscription-userinfo")
                ?: conn.getHeaderField("Subscription-Userinfo")
                ?: ""
            val body = try {
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            } finally {
                conn.disconnect()
            }
            require(code in 200..299) { "HTTP $code при загрузке подписки" }
            require(body.isNotBlank()) { "Сервер вернул пустой ответ" }

            var upload = sub.uploadBytes
            var download = sub.downloadBytes
            var total = sub.totalBytes
            var expire = sub.expireEpochSec
            if (userInfoHeader.isNotBlank()) {
                userInfoHeader.split(";").forEach { part ->
                    val kv = part.trim().split("=", limit = 2)
                    if (kv.size == 2) {
                        val v = kv[1].trim().toLongOrNull() ?: return@forEach
                        when (kv[0].trim().lowercase(Locale.US)) {
                            "upload" -> upload = v
                            "download" -> download = v
                            "total" -> total = v
                            "expire" -> expire = v
                        }
                    }
                }
            }

            val parsedBlocks = extractProxyBlocksFromPayload(body, sub.name)
            require(parsedBlocks.isNotEmpty()) { "Не удалось распознать ни одного прокси (поддерживаются Clash YAML и Base64 URI)" }

            val proxyNames = parsedBlocks.map { it.first }
            val joinedBlocks = buildString {
                appendLine(startMarker(sub.id))
                parsedBlocks.forEach { (_, yamlBlock) ->
                    appendLine(yamlBlock.trimEnd())
                }
                append(endMarker(sub.id))
            }

            val nextProxies = replaceManagedSection(currentProxiesYaml, sub.id, joinedBlocks, ensureHeader = "proxies:")
            val grpName = groupNameForSubscription(sub)
            val groupBlock = ProxyLinkParser.buildProxyGroupYaml(grpName, "select", proxyNames)
            val managedGroup = buildString {
                appendLine(startMarker(sub.id))
                appendLine(groupBlock.trimEnd())
                append(endMarker(sub.id))
            }
            val nextRules = replaceManagedGroupSection(currentRulesYaml, sub.id, managedGroup)

            val updatedSub = sub.copy(
                lastUpdatedMs = System.currentTimeMillis(),
                proxyCount = proxyNames.size,
                uploadBytes = upload,
                downloadBytes = download,
                totalBytes = total,
                expireEpochSec = expire,
                lastError = "",
                proxyNames = proxyNames
            )
            SubscriptionApplyResult(
                subscription = updatedSub,
                updatedProxiesYaml = nextProxies,
                updatedRulesYaml = nextRules,
                groupName = grpName
            )
        }
    }

    fun removeSubscriptionFromYaml(
        sub: ProxySubscription,
        currentProxiesYaml: String,
        currentRulesYaml: String
    ): Pair<String, String> {
        val nextProxies = stripManagedSection(currentProxiesYaml, sub.id)
        val nextRules = stripManagedSection(currentRulesYaml, sub.id)
        return nextProxies to nextRules
    }

    private fun extractProxyBlocksFromPayload(rawBody: String, subName: String): List<Pair<String, String>> {
        val trimmed = rawBody.trim()
        val usedNames = hashSetOf<String>()

        fun makeUnique(base: String): String {
            val clean = ProxyLinkParser.sanitizeProxyName(base).ifEmpty { "Node" }
            var candidate = clean
            var idx = 2
            while (!usedNames.add(candidate.lowercase(Locale.US))) {
                candidate = "$clean-$idx"
                idx++
            }
            return candidate
        }

        // 1. Clash/mihomo YAML формат (содержит верхнеуровневый ключ proxies:)
        if (Regex("^proxies\\s*:", RegexOption.MULTILINE).containsMatchIn(trimmed)) {
            val entries = ProxyLinkParser.extractProxiesFromYaml(trimmed).filter { it.enabled }
            if (entries.isNotEmpty()) {
                return entries.map { e ->
                    val uniqueName = makeUnique(e.name)
                    val block = if (uniqueName == e.name) {
                        e.uncommentedBlock.trimEnd()
                    } else {
                        e.uncommentedBlock.replaceFirst(e.name, uniqueName).trimEnd()
                    }
                    uniqueName to block
                }
            }
        }

        // 2. Прямой список URI или Base64-кодированный список URI
        val decodedLines = run {
            val directHasUri = trimmed.contains("://")
            val textToScan = if (directHasUri) {
                trimmed
            } else {
                val compact = trimmed.replace("\\s".toRegex(), "")
                runCatching {
                    val bytes = Base64.decode(compact, Base64.DEFAULT or Base64.URL_SAFE)
                    String(bytes, Charsets.UTF_8)
                }.getOrDefault(trimmed)
            }
            textToScan.lines().map { it.trim() }.filter { it.contains("://") && !it.startsWith("#") }
        }

        val out = mutableListOf<Pair<String, String>>()
        val prefix = ProxyLinkParser.sanitizeProxyName(subName).take(10)
        decodedLines.forEachIndexed { idx, line ->
            val parsed = ProxyLinkParser.parseProxyLink(line).getOrNull() ?: return@forEachIndexed
            val baseName = parsed.suggestedName.ifBlank { "${prefix.ifEmpty { "Sub" }}-${idx + 1}" }
            val unique = makeUnique(baseName)
            out.add(unique to parsed.buildYamlForName(unique).trimEnd())
        }
        return out
    }

    private fun stripManagedSection(yaml: String, subId: String): String {
        val start = startMarker(subId).trim()
        val end = endMarker(subId).trim()
        val lines = yaml.replace("\r\n", "\n").split("\n")
        val out = mutableListOf<String>()
        var skipping = false
        for (line in lines) {
            val t = line.trim()
            if (t == start) {
                skipping = true
                continue
            }
            if (skipping) {
                if (t == end) skipping = false
                continue
            }
            out.add(line)
        }
        return out.joinToString("\n").trimEnd() + "\n"
    }

    private fun replaceManagedSection(yaml: String, subId: String, block: String, ensureHeader: String): String {
        val cleaned = stripManagedSection(yaml, subId).trimEnd()
        return if (cleaned.contains(ensureHeader)) {
            "$cleaned\n\n$block\n"
        } else {
            "$ensureHeader\n$block\n"
        }
    }

    private fun replaceManagedGroupSection(rulesYaml: String, subId: String, groupBlock: String): String {
        val cleaned = stripManagedSection(rulesYaml, subId)
        val lines = cleaned.replace("\r\n", "\n").split("\n").toMutableList()
        val rulesIdx = lines.indexOfFirst { line ->
            line.isNotEmpty() && line[0] != ' ' && line[0] != '\t' && line.trim().startsWith("rules:")
        }
        val groupsIdx = lines.indexOfFirst { line ->
            line.isNotEmpty() && line[0] != ' ' && line[0] != '\t' && line.trim().startsWith("proxy-groups:")
        }
        val blockLines = groupBlock.split("\n")
        return when {
            rulesIdx >= 0 && groupsIdx >= 0 && rulesIdx > groupsIdx -> {
                lines.addAll(rulesIdx, listOf("") + blockLines + listOf(""))
                lines.joinToString("\n").trimEnd() + "\n"
            }
            groupsIdx >= 0 -> {
                lines.add("")
                lines.addAll(blockLines)
                lines.joinToString("\n").trimEnd() + "\n"
            }
            else -> {
                "proxy-groups:\n$groupBlock\n\n${cleaned.trimStart()}"
            }
        }
    }

    fun getGeoFilesStatus(filesDir: File): List<GeoFileInfo> {
        return GEO_SPECS.map { (fileName, url) ->
            val f = File(filesDir, fileName)
            GeoFileInfo(
                fileName = fileName,
                downloadUrl = url,
                exists = f.exists() && f.length() > 0L,
                sizeBytes = if (f.exists()) f.length() else 0L,
                lastModifiedMs = if (f.exists()) f.lastModified() else 0L
            )
        }
    }

    suspend fun downloadGeoFiles(
        filesDir: File,
        onProgress: (String) -> Unit
    ): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            var downloaded = 0
            GEO_SPECS.forEachIndexed { idx, (fileName, url) ->
                onProgress("[${idx + 1}/${GEO_SPECS.size}] Загрузка $fileName...")
                val conn = openWithFallback(
                    urlStr = url,
                    userAgent = "mwExtendedRoutes-Android/1.3.10",
                    connectTimeoutMs = 15_000,
                    readTimeoutMs = 45_000
                )
                val code = conn.responseCode
                if (code !in 200..299) {
                    conn.disconnect()
                    error("HTTP $code при загрузке $fileName")
                }
                val tmp = File(filesDir, "$fileName.tmp")
                val target = File(filesDir, fileName)
                try {
                    conn.inputStream.use { input ->
                        tmp.outputStream().use { output ->
                            input.copyTo(output, bufferSize = 32 * 1024)
                        }
                    }
                } finally {
                    conn.disconnect()
                }
                if (tmp.length() > 100 * 1024L) {
                    if (target.exists()) target.delete()
                    if (!tmp.renameTo(target)) {
                        tmp.copyTo(target, overwrite = true)
                        tmp.delete()
                    }
                    downloaded++
                } else {
                    tmp.delete()
                    error("Файл $fileName повреждён или слишком мал (< 100 КБ)")
                }
            }
            downloaded
        }
    }
}
