package ru.mwar.extendedroutes.desktop

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.URI
import java.net.URL
import java.net.URLDecoder
import java.text.SimpleDateFormat
import java.util.Base64
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.ZipInputStream

data class DesktopReleaseInfo(
    val tagName: String,
    val cleanVersion: String,
    val currentVersion: String,
    val isNewer: Boolean,
    val releaseTitle: String,
    val releaseNotes: String,
    val htmlUrl: String,
    val assetName: String,
    val downloadUrl: String?,
    val downloadSizeMb: Double,
    val checkedVia: String = ""
)

data class DesktopUpdateFetchResult(
    val statusCode: Int,
    val body: String,
    val location: String = "",
    val routeUsed: String = "DIRECT",
    val attemptedRoutes: List<String> = emptyList()
)

object DesktopUpdateManager {
    @Volatile
    private var boundCoreClient: DesktopCoreClient? = null

    @Volatile
    private var boundLogger: ((String, String) -> Unit)? = null

    fun bindCoreClient(client: DesktopCoreClient) {
        boundCoreClient = client
    }

    fun bindLogger(logger: (String, String) -> Unit) {
        boundLogger = logger
    }

    private fun logUpdater(level: String, message: String) {
        runCatching { boundLogger?.invoke(level, message) }
    }

    private fun directHttpFetch(
        url: String,
        method: String,
        headers: Map<String, String>,
        timeoutMs: Int,
        followRedirects: Boolean
    ): DesktopProxyHttpResponse {
        return runCatching {
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = method
                instanceFollowRedirects = followRedirects
                connectTimeout = timeoutMs
                readTimeout = timeoutMs
                headers.forEach { (k, v) -> setRequestProperty(k, v) }
            }
            try {
                val code = conn.responseCode
                val body = if (method == "HEAD") {
                    ""
                } else {
                    (if (code in 200..299) conn.inputStream else conn.errorStream)
                        ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                }
                DesktopProxyHttpResponse(
                    ok = true,
                    statusCode = code,
                    body = body,
                    location = conn.getHeaderField("Location").orEmpty(),
                    etag = conn.getHeaderField("ETag").orEmpty(),
                    retryAfter = conn.getHeaderField("Retry-After").orEmpty(),
                    rateLimitReset = conn.getHeaderField("X-RateLimit-Reset").orEmpty(),
                    proxyUsed = "DIRECT"
                )
            } finally {
                conn.disconnect()
            }
        }.getOrElse { err ->
            DesktopProxyHttpResponse(
                ok = false,
                proxyUsed = "DIRECT",
                error = err.message ?: err.javaClass.simpleName
            )
        }
    }

    /**
     * Принудительный режим приоритета ТОЛЬКО для проверки обновлений (игнорирует все правила):
     * перебирает по порядку: DIRECT → активные proxy-groups → оставшиеся активные прокси (не входящие в группы).
     */
    fun fetchUrlWithFailover(
        url: String,
        method: String = "GET",
        headers: Map<String, String> = mapOf(
            "User-Agent" to "mwExtendedRoutes-Desktop/${DesktopPlatform.appVersion}",
            "Accept" to "application/vnd.github+json"
        ),
        timeoutMs: Int = 6500,
        followRedirects: Boolean = true,
        acceptStatus: (Int) -> Boolean = { it in 200..299 }
    ): Result<DesktopUpdateFetchResult> {
        val client = boundCoreClient
        val (coreRunning, candidates) = client?.getUpdateRouteCandidates() ?: (false to listOf("DIRECT"))
        val routes = candidates.ifEmpty { listOf("DIRECT") }
        val tried = mutableListOf<String>()
        var lastError = ""

        for (route in routes) {
            tried.add(route)
            val resp = if (coreRunning && client != null) {
                client.fetchUrlViaProxy(
                    proxyName = route,
                    method = method,
                    url = url,
                    headers = headers,
                    timeoutMs = timeoutMs,
                    followRedirects = followRedirects
                )
            } else {
                directHttpFetch(url, method, headers, timeoutMs, followRedirects)
            }

            if (resp.ok && acceptStatus(resp.statusCode)) {
                if (!route.equals("DIRECT", ignoreCase = true)) {
                    logUpdater("INFO", "Обновления: запрос к ${URL(url).host} выполнен через $route (после ошибки DIRECT)")
                }
                return Result.success(
                    DesktopUpdateFetchResult(
                        statusCode = resp.statusCode,
                        body = resp.body,
                        location = resp.location,
                        routeUsed = route,
                        attemptedRoutes = tried.toList()
                    )
                )
            }

            lastError = if (!resp.ok) {
                resp.error.ifBlank { "ошибка соединения" }
            } else {
                "HTTP ${resp.statusCode}"
            }
            if (routes.size > 1) {
                logUpdater("WARN", "Обновления: маршрут $route не ответил ($lastError), пробуем следующий...")
            }
        }

        val routeSummary = if (tried.size > 1) {
            "проверены: ${tried.joinToString(" → ")}"
        } else {
            "маршрут: ${tried.firstOrNull() ?: "DIRECT"}"
        }
        return Result.failure(IllegalStateException("$lastError ($routeSummary)"))
    }

    private fun resolveTagViaWebRedirectWithFailover(repoPath: String): Result<Triple<String, String, String>> {
        val latestUrl = "https://github.com/$repoPath/releases/latest"
        val headers = mapOf("User-Agent" to "mwExtendedRoutes-Desktop/${DesktopPlatform.appVersion}")
        val headRes = fetchUrlWithFailover(
            url = latestUrl,
            method = "HEAD",
            headers = headers,
            timeoutMs = 6500,
            followRedirects = false,
            acceptStatus = { it in listOf(301, 302, 303, 307, 308) }
        )
        headRes.onSuccess { res ->
            val absLoc = runCatching { URL(URL(latestUrl), res.location).toString() }.getOrDefault(res.location)
            val marker = "/releases/tag/"
            val idx = absLoc.indexOf(marker)
            if (idx >= 0) {
                val tag = absLoc.substring(idx + marker.length).substringBefore("?").substringBefore("#").trim('/')
                if (tag.isNotBlank()) {
                    return Result.success(Triple(tag, absLoc, res.routeUsed))
                }
            }
        }
        val getRes = fetchUrlWithFailover(
            url = latestUrl,
            method = "GET",
            headers = headers,
            timeoutMs = 6500,
            followRedirects = false,
            acceptStatus = { it in listOf(200, 301, 302, 303, 307, 308) }
        )
        return getRes.mapCatching { res ->
            val marker = "/releases/tag/"
            if (res.location.isNotBlank()) {
                val absLoc = runCatching { URL(URL(latestUrl), res.location).toString() }.getOrDefault(res.location)
                val idx = absLoc.indexOf(marker)
                if (idx >= 0) {
                    val tag = absLoc.substring(idx + marker.length).substringBefore("?").substringBefore("#").trim('/')
                    if (tag.isNotBlank()) return@mapCatching Triple(tag, absLoc, res.routeUsed)
                }
            }
            val m = Regex("/releases/tag/([^\"'?#/<>\\s]+)").find(res.body)
            val tag = m?.groupValues?.getOrNull(1).orEmpty().trim()
            if (tag.isBlank()) error("Не удалось извлечь тег релиза из ответа github.com")
            Triple(tag, "https://github.com/$repoPath/releases/tag/$tag", res.routeUsed)
        }
    }

    fun fetchLatestGitHubTagWithFailover(repoPath: String): Result<Triple<String, String, String>> {
        val apiRes = fetchUrlWithFailover(
            url = "https://api.github.com/repos/$repoPath/releases/latest",
            method = "GET",
            headers = mapOf(
                "User-Agent" to "mwExtendedRoutes-Desktop/${DesktopPlatform.appVersion}",
                "Accept" to "application/vnd.github+json"
            ),
            timeoutMs = 6000,
            followRedirects = true,
            acceptStatus = { it in 200..299 }
        )
        apiRes.onSuccess { res ->
            val parsed = runCatching {
                val obj = JSONObject(res.body)
                val tag = obj.optString("tag_name", "").trim()
                val htmlUrl = obj.optString("html_url", "https://github.com/$repoPath/releases").trim()
                if (tag.isBlank()) error("Пустой tag_name в ответе GitHub API")
                Triple(tag, htmlUrl, res.routeUsed)
            }
            if (parsed.isSuccess) return parsed
        }
        val apiErr = apiRes.exceptionOrNull()?.message.orEmpty()
        // Если на всех маршрутах сработал лимит GitHub REST API (403/429), пробуем лёгкий web-редирект по тому же приоритету
        if (apiErr.contains("HTTP 403") || apiErr.contains("HTTP 429")) {
            val webRes = resolveTagViaWebRedirectWithFailover(repoPath)
            if (webRes.isSuccess) return webRes
        }
        return Result.failure(apiRes.exceptionOrNull() ?: IllegalStateException("Ошибка проверки $repoPath"))
    }

    fun checkLatestRelease(): Result<DesktopReleaseInfo> = runCatching {
        val owner = DesktopPlatform.githubOwner
        val repo = DesktopPlatform.githubRepo
        val apiUrl = "https://api.github.com/repos/$owner/$repo/releases/latest"
        val current = DesktopPlatform.appVersion.removePrefix("v").removePrefix("V").trim()

        val apiRes = fetchUrlWithFailover(
            url = apiUrl,
            method = "GET",
            headers = mapOf(
                "Accept" to "application/vnd.github+json",
                "User-Agent" to "mwExtendedRoutes-Desktop/${DesktopPlatform.appVersion}"
            ),
            timeoutMs = 7000,
            followRedirects = true,
            acceptStatus = { it in 200..299 }
        )

        if (apiRes.isSuccess) {
            val res = apiRes.getOrThrow()
            val json = JSONObject(res.body)
            val tagName = json.optString("tag_name", "").trim()
            val cleanLatest = tagName.removePrefix("v").removePrefix("V").trim()
            val releaseTitle = json.optString("name", tagName).ifBlank { tagName }
            val releaseNotes = json.optString("body", "").trim()
            val htmlUrl = json.optString("html_url", "https://github.com/$owner/$repo/releases")

            val assets = json.optJSONArray("assets") ?: JSONArray()
            var assetName = ""
            var assetUrl: String? = null
            var assetBytes = 0L

            for (i in 0 until assets.length()) {
                val a = assets.optJSONObject(i) ?: continue
                val name = a.optString("name", "")
                val lower = name.lowercase(Locale.US)
                val matchesOs = if (DesktopPlatform.isWindows) {
                    lower.contains("windows") && (lower.endsWith(".zip") || lower.endsWith(".msi"))
                } else {
                    lower.contains("linux") && (lower.endsWith(".tar.gz") || lower.endsWith(".deb"))
                }
                if (matchesOs) {
                    val preferPortable = (DesktopPlatform.isWindows && lower.endsWith(".zip")) ||
                        (!DesktopPlatform.isWindows && lower.endsWith(".tar.gz"))
                    if (assetUrl == null || preferPortable) {
                        assetName = name
                        assetUrl = a.optString("browser_download_url", "").takeIf { it.isNotBlank() }
                        assetBytes = a.optLong("size", 0L)
                    }
                }
            }

            return@runCatching DesktopReleaseInfo(
                tagName = tagName,
                cleanVersion = cleanLatest,
                currentVersion = current,
                isNewer = isSemverNewer(cleanLatest, current),
                releaseTitle = releaseTitle,
                releaseNotes = releaseNotes,
                htmlUrl = htmlUrl,
                assetName = assetName,
                downloadUrl = assetUrl,
                downloadSizeMb = (assetBytes.toDouble() / (1024.0 * 1024.0)),
                checkedVia = res.routeUsed
            )
        }

        val apiErr = apiRes.exceptionOrNull()?.message.orEmpty()
        if (apiErr.contains("HTTP 403") || apiErr.contains("HTTP 429")) {
            val webRes = resolveTagViaWebRedirectWithFailover("$owner/$repo")
            if (webRes.isSuccess) {
                val (tagName, htmlUrl, routeUsed) = webRes.getOrThrow()
                val cleanLatest = tagName.removePrefix("v").removePrefix("V").trim()
                var assetName = if (DesktopPlatform.isWindows) {
                    "mwExtendedRoutes-windows-x64-$tagName.zip"
                } else {
                    "mwExtendedRoutes-linux-x64-$tagName.tar.gz"
                }
                var assetUrl: String? = "https://github.com/$owner/$repo/releases/download/$tagName/$assetName"
                runCatching {
                    val expUrl = "https://github.com/$owner/$repo/releases/expanded_assets/$tagName"
                    val expRes = fetchUrlWithFailover(
                        url = expUrl,
                        method = "GET",
                        headers = mapOf("User-Agent" to "mwExtendedRoutes-Desktop/${DesktopPlatform.appVersion}"),
                        timeoutMs = 8000,
                        followRedirects = true
                    )
                    val expBody = expRes.getOrNull()?.body.orEmpty()
                    if (expBody.isNotBlank()) {
                        val rx = Regex("href=\"(/[^\"]+/releases/download/[^\"]+)\"")
                        val hrefs = rx.findAll(expBody).map { it.groupValues[1] }.distinct().toList()
                        val matched = if (DesktopPlatform.isWindows) {
                            hrefs.firstOrNull { it.lowercase(Locale.US).let { u -> u.contains("windows") && u.endsWith(".zip") } }
                                ?: hrefs.firstOrNull { it.lowercase(Locale.US).endsWith(".zip") }
                        } else {
                            hrefs.firstOrNull { it.lowercase(Locale.US).let { u -> u.contains("linux") && u.endsWith(".tar.gz") } }
                                ?: hrefs.firstOrNull { it.lowercase(Locale.US).endsWith(".tar.gz") }
                        }
                        if (matched != null) {
                            assetUrl = "https://github.com$matched"
                            assetName = matched.substringAfterLast('/')
                        } else if (hrefs.isNotEmpty()) {
                            assetUrl = null
                            assetName = ""
                        }
                    }
                }
                return@runCatching DesktopReleaseInfo(
                    tagName = tagName,
                    cleanVersion = cleanLatest,
                    currentVersion = current,
                    isNewer = isSemverNewer(cleanLatest, current),
                    releaseTitle = tagName,
                    releaseNotes = "",
                    htmlUrl = htmlUrl,
                    assetName = assetName,
                    downloadUrl = assetUrl,
                    downloadSizeMb = 0.0,
                    checkedVia = routeUsed
                )
            }
        }

        throw apiRes.exceptionOrNull() ?: IllegalStateException("Ошибка проверки GitHub Releases")
    }

    fun openReleasePage(url: String) {
        runCatching {
            if (java.awt.Desktop.isDesktopSupported()) {
                java.awt.Desktop.getDesktop().browse(URI(url))
            } else if (DesktopPlatform.isWindows) {
                ProcessBuilder("rundll32", "url.dll,FileProtocolHandler", url).start()
            } else {
                ProcessBuilder("xdg-open", url).start()
            }
        }
    }

    fun openFileInDefaultApp(file: File): Result<Unit> = runCatching {
        if (!file.exists()) error("Файл не найден: ${file.absolutePath}")
        val openedViaAwt = runCatching {
            if (java.awt.Desktop.isDesktopSupported()) {
                val dt = java.awt.Desktop.getDesktop()
                if (dt.isSupported(java.awt.Desktop.Action.OPEN)) {
                    dt.open(file)
                    true
                } else false
            } else false
        }.getOrDefault(false)
        if (!openedViaAwt) {
            when (DesktopPlatform.os) {
                DesktopOs.WINDOWS -> ProcessBuilder("cmd", "/c", "start", "", file.absolutePath).start()
                DesktopOs.MAC -> ProcessBuilder("open", file.absolutePath).start()
                DesktopOs.LINUX -> ProcessBuilder("xdg-open", file.absolutePath).start()
            }
        }
    }

    private fun parseContentRangeTotal(header: String?): Long {
        if (header.isNullOrBlank()) return 0L
        val slash = header.lastIndexOf('/')
        if (slash < 0 || slash + 1 >= header.length) return 0L
        return header.substring(slash + 1).trim().toLongOrNull()?.takeIf { it > 0L } ?: 0L
    }

    private fun openDownloadConnection(
        startUrl: String,
        rangeStart: Long,
        userAgent: String
    ): HttpURLConnection {
        return DesktopNetHelper.openConnectionWithFallback(
            startUrl = startUrl,
            headers = mapOf(
                "User-Agent" to userAgent,
                "Accept-Encoding" to "identity"
            ),
            connectTimeoutMs = 20_000,
            readTimeoutMs = 35_000,
            rangeStart = rangeStart,
            preferLocalProxy = DesktopNetHelper.activeLocalMixedPort > 0
        )
    }

    fun downloadAndApplyUpdate(
        info: DesktopReleaseInfo,
        beforeLaunchInstaller: () -> Unit = {},
        resumeRouter: Boolean = false,
        onProgress: (Int, String) -> Unit
    ): Result<String> = runCatching {
        val url = info.downloadUrl ?: error("В релизе ${info.tagName} не найден архив для вашей ОС")
        val updatesDir = File(DesktopDirs.dataDir, "updates").apply { mkdirs() }
        val fileName = info.assetName.ifBlank {
            if (DesktopPlatform.isWindows) "mwExtendedRoutes-windows-x64-${info.tagName}.zip"
            else "mwExtendedRoutes-linux-x64-${info.tagName}.tar.gz"
        }
        val archiveFile = File(updatesDir, fileName)
        val partFile = File(updatesDir, "$fileName.part")
        val metaFile = File(updatesDir, "$fileName.meta")

        // Удаляем временные файлы от других версий, но НЕ трогаем .part/.meta текущей версии (для докачки!)
        updatesDir.listFiles()?.forEach { f ->
            if (f.isFile && f.name != archiveFile.name && f.name != partFile.name && f.name != metaFile.name &&
                (f.name.endsWith(".part") || f.name.endsWith(".meta") || f.name.endsWith(".zip") || f.name.endsWith(".tar.gz"))
            ) {
                runCatching { f.delete() }
            }
        }

        fun fmtSize(bytes: Long): String = when {
            bytes >= 1024L * 1024L -> String.format(Locale.US, "%.1f МБ", bytes / (1024.0 * 1024.0))
            bytes >= 1024L -> String.format(Locale.US, "%.0f КБ", bytes / 1024.0)
            else -> "$bytes Б"
        }

        fun fmtSpeed(bps: Long): String = when {
            bps >= 1024L * 1024L -> String.format(Locale.US, "%.1f МБ/с", bps / (1024.0 * 1024.0))
            bps >= 1024L -> String.format(Locale.US, "%.0f КБ/с", bps / 1024.0)
            else -> "$bps Б/с"
        }

        fun readMeta(): Pair<String, Long> {
            if (!metaFile.exists()) return "" to 0L
            val lines = runCatching { metaFile.readLines(Charsets.UTF_8) }.getOrDefault(emptyList())
            val savedUrl = lines.getOrNull(0).orEmpty()
            val savedTotal = lines.getOrNull(1)?.toLongOrNull() ?: 0L
            return savedUrl to savedTotal
        }

        fun writeMeta(totalBytes: Long) {
            runCatching { metaFile.writeText("$url\n$totalBytes\n${info.tagName}", Charsets.UTF_8) }
        }

        val (savedUrl, savedTotal) = readMeta()
        if (savedUrl.isNotBlank() && savedUrl != url) {
            runCatching { partFile.delete() }
            runCatching { archiveFile.delete() }
            runCatching { metaFile.delete() }
        }

        var expectedTotal = savedTotal.takeIf { it > 0L }
            ?: (info.downloadSizeMb * 1024.0 * 1024.0).toLong().takeIf { it > 0L }
            ?: 0L

        // Если архив уже полностью скачан ранее (например, прошлый запуск прервался на установке) — проверяем и не качаем заново
        val alreadyComplete = archiveFile.exists() && archiveFile.length() > 1024L * 100L &&
            (expectedTotal <= 0L || archiveFile.length() == expectedTotal) &&
            if (archiveFile.name.endsWith(".zip", ignoreCase = true)) {
                runCatching { java.util.zip.ZipFile(archiveFile).use { it.size() > 0 } }.getOrDefault(false)
            } else true

        if (!alreadyComplete) {
            val userAgent = "mwExtendedRoutes-Desktop/${DesktopPlatform.appVersion}"
            val maxAttempts = 10
            var attempt = 0
            var completed = false
            var lastErr: Throwable? = null

            while (attempt < maxAttempts && !completed) {
                attempt++
                val existingBytes = if (partFile.exists()) partFile.length() else 0L
                val startPct = if (expectedTotal > 0L && existingBytes > 0L) {
                    ((existingBytes * 100L) / expectedTotal).toInt().coerceIn(0, 99)
                } else 0
                if (existingBytes > 0L) {
                    onProgress(startPct, "Докачка с ${fmtSize(existingBytes)} (попытка $attempt/$maxAttempts)...")
                } else {
                    onProgress(0, if (attempt == 1) "Подключение к серверу загрузок..." else "Повторное подключение ($attempt/$maxAttempts)...")
                }

                var conn: HttpURLConnection? = null
                try {
                    conn = openDownloadConnection(url, existingBytes, userAgent)
                    val code = conn.responseCode
                    if (code == 416) {
                        val rangeTotal = parseContentRangeTotal(conn.getHeaderField("Content-Range"))
                        if (rangeTotal > 0L && existingBytes >= rangeTotal) {
                            expectedTotal = rangeTotal
                            completed = true
                            break
                        }
                        runCatching { partFile.delete() }
                        runCatching { metaFile.delete() }
                        continue
                    }
                    if (code !in listOf(200, 206)) {
                        error("HTTP $code при скачивании архива обновления")
                    }

                    val appendMode = (code == 206 && existingBytes > 0L)
                    var downloaded = if (appendMode) existingBytes else 0L
                    val respLen = conn.contentLengthLong.takeIf { it > 0L } ?: 0L
                    val exactTotal = when {
                        code == 206 -> parseContentRangeTotal(conn.getHeaderField("Content-Range")).takeIf { it > 0L }
                            ?: if (respLen > 0L) existingBytes + respLen else expectedTotal
                        respLen > 0L -> respLen
                        else -> expectedTotal
                    }
                    if (exactTotal > 0L) {
                        expectedTotal = exactTotal
                        writeMeta(expectedTotal)
                    } else if (existingBytes == 0L) {
                        writeMeta(0L)
                    }

                    var lastEmitMs = System.currentTimeMillis()
                    var lastWindowMs = lastEmitMs
                    var lastWindowBytes = downloaded
                    var smoothedSpeed = 0L

                    conn.inputStream.use { inp ->
                        FileOutputStream(partFile, appendMode).use { out ->
                            val buf = ByteArray(64 * 1024)
                            while (true) {
                                val n = inp.read(buf)
                                if (n <= 0) break
                                out.write(buf, 0, n)
                                downloaded += n
                                val now = System.currentTimeMillis()
                                val dtWin = now - lastWindowMs
                                if (dtWin >= 250L) {
                                    val instant = (((downloaded - lastWindowBytes) * 1000L) / dtWin).coerceAtLeast(0L)
                                    smoothedSpeed = if (smoothedSpeed <= 0L) instant else ((smoothedSpeed * 6L + instant * 4L) / 10L)
                                    lastWindowMs = now
                                    lastWindowBytes = downloaded
                                }
                                if (now - lastEmitMs >= 150L || (expectedTotal > 0L && downloaded >= expectedTotal)) {
                                    lastEmitMs = now
                                    val pct = if (expectedTotal > 0L) ((downloaded * 100L) / expectedTotal).toInt().coerceIn(0, 99) else 0
                                    val sizePart = if (expectedTotal > 0L) "${fmtSize(downloaded)} / ${fmtSize(expectedTotal)}" else fmtSize(downloaded)
                                    val speedPart = if (smoothedSpeed > 0L) " · ${fmtSpeed(smoothedSpeed)}" else ""
                                    onProgress(pct, "Скачивание: $pct% · $sizePart$speedPart")
                                }
                            }
                            out.flush()
                        }
                    }

                    if (expectedTotal > 0L && downloaded < expectedTotal) {
                        throw java.io.EOFException("Обрыв загрузки на ${fmtSize(downloaded)} из ${fmtSize(expectedTotal)}")
                    }
                    completed = true
                } catch (err: Throwable) {
                    lastErr = err
                    val savedNow = if (partFile.exists()) partFile.length() else 0L
                    val curPct = if (expectedTotal > 0L && savedNow > 0L) ((savedNow * 100L) / expectedTotal).toInt().coerceIn(0, 99) else 0
                    if (attempt < maxAttempts) {
                        val backoffMs = (1500L * attempt).coerceAtMost(8_000L)
                        onProgress(curPct, "Разрыв связи на $curPct% — автодокачка через ${backoffMs / 1000}с ($attempt/$maxAttempts)...")
                        runCatching { Thread.sleep(backoffMs) }
                    }
                } finally {
                    runCatching { conn?.disconnect() }
                }
            }

            if (!completed) {
                val savedNow = if (partFile.exists()) partFile.length() else 0L
                val resumeHint = if (savedNow > 0L) " (сохранено ${fmtSize(savedNow)} — повторное нажатие продолжит докачку)" else ""
                throw IllegalStateException((lastErr?.message ?: "Не удалось завершить загрузку") + resumeHint, lastErr)
            }

            // Проверяем целостность zip до замены старого архива
            if (archiveFile.name.endsWith(".zip", ignoreCase = true)) {
                val zipOk = runCatching { java.util.zip.ZipFile(partFile).use { it.size() > 0 } }.getOrDefault(false)
                if (!zipOk) {
                    runCatching { partFile.delete() }
                    runCatching { metaFile.delete() }
                    error("Скачанный ZIP-архив повреждён — попробуйте обновить ещё раз")
                }
            }
            if (archiveFile.exists()) runCatching { archiveFile.delete() }
            if (!partFile.renameTo(archiveFile)) {
                partFile.copyTo(archiveFile, overwrite = true)
                runCatching { partFile.delete() }
            }
            runCatching { metaFile.delete() }
            val finalSize = fmtSize(archiveFile.length())
            onProgress(92, "Скачано: 100% · $finalSize")
        } else {
            onProgress(92, "Используется ранее скачанный архив (${fmtSize(archiveFile.length())})...")
        }

        val stageDir = File(updatesDir, "staged_${info.cleanVersion}").apply {
            if (exists()) deleteRecursively()
            mkdirs()
        }
        onProgress(94, "Распаковка обновления...")
        if (archiveFile.name.endsWith(".zip", ignoreCase = true)) {
            unzipArchive(archiveFile, stageDir)
        } else if (archiveFile.name.endsWith(".tar.gz", ignoreCase = true)) {
            val code = ProcessBuilder("tar", "-xzf", archiveFile.absolutePath, "-C", stageDir.absolutePath)
                .redirectErrorStream(true).start().waitFor()
            if (code != 0) error("Ошибка распаковки tar.gz (код $code)")
        } else {
            // Если скачан инсталлятор .msi или .deb — открываем его
            openReleasePage(archiveFile.toURI().toString())
            return@runCatching "Инсталлятор сохранён: ${archiveFile.absolutePath}"
        }

        // Определяем корневую папку внутри распакованного архива
        val subDirs = stageDir.listFiles()?.filter { it.isDirectory }.orEmpty()
        val unpackedRoot = if (subDirs.size == 1 && !File(stageDir, "bin").exists()) subDirs.first() else stageDir

        onProgress(96, "Подготовка автообновления и остановка ядра...")
        val targetAppDir = DesktopDirs.appDir
        // Обновляем папку zapret при обновлении приложения ТОЛЬКО если версия zapret в обновлении
        // выше установленной у пользователя (при этом сохраняем пользовательские списки lists/*-user.txt).
        val existingZapretDir = File(targetAppDir, "zapret")
        val stagedZapretDir = File(unpackedRoot, "zapret")
        fun readZapretVersionFromDir(dir: File): String {
            val vf = File(dir, ZapretManager.VERSION_FILE_NAME)
            if (vf.exists()) {
                val txt = runCatching { vf.readText(Charsets.UTF_8).trim().removePrefix("v").removePrefix("V") }.getOrDefault("")
                if (txt.isNotEmpty() && txt.first().isDigit()) return txt
            }
            val serviceBat = File(dir, "service.bat")
            if (serviceBat.exists()) {
                val batTxt = runCatching { serviceBat.readText(Charsets.UTF_8) }.getOrDefault("")
                val m = Regex("""LOCAL_VERSION\s*=\s*["']?v?([0-9]+\.[0-9]+(?:\.[0-9]+)?)""", RegexOption.IGNORE_CASE).find(batTxt)
                if (m != null) return m.groupValues[1]
            }
            return ""
        }
        val hasExistingZapret = existingZapretDir.exists() && existingZapretDir.isDirectory && (existingZapretDir.listFiles()?.isNotEmpty() == true)
        if (hasExistingZapret && stagedZapretDir.exists()) {
            val installedZapretVer = readZapretVersionFromDir(existingZapretDir)
            val stagedZapretVer = readZapretVersionFromDir(stagedZapretDir)
            val shouldUpdateZapret = stagedZapretVer.isNotBlank() && installedZapretVer.isNotBlank() && isSemverNewer(stagedZapretVer, installedZapretVer)
            if (shouldUpdateZapret) {
                val existingLists = File(existingZapretDir, "lists")
                val stagedLists = File(stagedZapretDir, "lists").apply { mkdirs() }
                existingLists.listFiles { f -> f.isFile && f.name.endsWith("-user.txt", ignoreCase = true) }?.forEach { uf ->
                    runCatching { uf.copyTo(File(stagedLists, uf.name), overwrite = true) }
                }
            } else {
                runCatching { stagedZapretDir.deleteRecursively() }
            }
        }

        // Останавливаем ядро и дочерние процессы ДО запуска скрипта замены, чтобы файлы на Windows не были заблокированы
        runCatching { beforeLaunchInstaller() }

        val currentPid = runCatching { ProcessHandle.current().pid() }.getOrDefault(0L)
        val updateLogFile = DesktopSessionLogger.updateLogFile
        runCatching {
            DesktopSessionLogger.logsDir.mkdirs()
            updateLogFile.writeText(
                "=== mwExtendedRoutes auto-update -> v${info.cleanVersion} ===\n" +
                    "Время: ${SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())}\n" +
                    "Текущая версия: ${DesktopPlatform.appVersion}\n" +
                    "ОС: ${System.getProperty("os.name")} (${System.getProperty("os.arch")})\n" +
                    "parentPid: $currentPid\n" +
                    "src: ${unpackedRoot.absolutePath}\n" +
                    "dst: ${targetAppDir.absolutePath}\n" +
                    "archive: ${archiveFile.absolutePath}\n" +
                    "========================================\n",
                Charsets.UTF_8
            )
        }

        if (DesktopPlatform.isWindows) {
            val psScript = File(updatesDir, "apply-update.ps1")
            val exeCandidate = File(targetAppDir, "mwExtendedRoutes.exe")
            val needsElevation = runCatching {
                val probe = File(targetAppDir, ".mw-update-write-test-${System.currentTimeMillis()}")
                val ok = probe.createNewFile()
                if (ok) probe.delete()
                !ok
            }.getOrDefault(true)
            fun psEsc(path: String): String = path.replace("'", "''")
            val srcPs = psEsc(unpackedRoot.absolutePath)
            val dstPs = psEsc(targetAppDir.absolutePath)
            val exePs = psEsc(exeCandidate.absolutePath)
            val logPs = psEsc(updateLogFile.absolutePath)
            val arcPs = psEsc(archiveFile.absolutePath)
            val stgPs = psEsc(stageDir.absolutePath)
            val rcLogPs = psEsc(File(updatesDir, "robocopy-update.log").absolutePath)
            val psBody = """
                ${'$'}ErrorActionPreference = 'Continue'
                ${'$'}log = '$logPs'
                ${'$'}rcLog = '$rcLogPs'
                function LogMsg(${'$'}m) {
                    try { Add-Content -LiteralPath ${'$'}log -Value ("[" + (Get-Date -Format 'HH:mm:ss') + "] " + ${'$'}m) -Encoding UTF8 } catch {}
                }
                ${'$'}parentPid = $currentPid
                ${'$'}dst = '$dstPs'
                ${'$'}src = '$srcPs'
                ${'$'}exe = '$exePs'
                LogMsg "Старт apply-update.ps1 (v${info.cleanVersion}, parentPid=${'$'}parentPid, elevated=$([bool]([Security.Principal.WindowsPrincipal][Security.Principal.WindowsIdentity]::GetCurrent()).IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)))"
                if (-not (Test-Path -LiteralPath ${'$'}src)) {
                    LogMsg "ERROR: Не найдена распакованная папка источника: ${'$'}src"
                    exit 2
                }
                if (${'$'}parentPid -gt 0) {
                    for (${'$'}w = 0; ${'$'}w -lt 40; ${'$'}w++) {
                        if (-not (Get-Process -Id ${'$'}parentPid -ErrorAction SilentlyContinue)) { break }
                        Start-Sleep -Milliseconds 350
                    }
                    if (Get-Process -Id ${'$'}parentPid -ErrorAction SilentlyContinue) {
                        LogMsg "Принудительное завершение родительского процесса PID ${'$'}parentPid"
                        Stop-Process -Id ${'$'}parentPid -Force -ErrorAction SilentlyContinue
                        Start-Sleep -Milliseconds 700
                    }
                } else {
                    Start-Sleep -Milliseconds 1500
                }
                foreach (${'$'}procName in @('mwExtendedRoutes', 'mwcore-desktop', 'mihomo', 'ciadpi', 'winws', 'winws2', 'pwdtt', 'wdtt-plus', 'tg-ws-proxy')) {
                    Get-Process -Name ${'$'}procName -ErrorAction SilentlyContinue | ForEach-Object {
                        try {
                            ${'$'}pPath = ${'$'}_.Path
                            if (-not ${'$'}pPath -or ${'$'}pPath.StartsWith(${'$'}dst, [System.StringComparison]::OrdinalIgnoreCase)) {
                                LogMsg ("Остановка процесса " + ${'$'}procName + " (PID " + ${'$'}_.Id + ")")
                                Stop-Process -Id ${'$'}_.Id -Force -ErrorAction SilentlyContinue
                            }
                        } catch {}
                    }
                }
                ${'$'}dstNorm = ${'$'}dst.TrimEnd('\') + '\'
                Get-Process -ErrorAction SilentlyContinue | ForEach-Object {
                    try {
                        if (${'$'}_.Id -ne ${'$'}PID -and ${'$'}_.Path -and ${'$'}_.Path.StartsWith(${'$'}dstNorm, [System.StringComparison]::OrdinalIgnoreCase)) {
                            LogMsg ("Остановка процесса из каталога установки: " + ${'$'}_.ProcessName + " (PID " + ${'$'}_.Id + ")")
                            Stop-Process -Id ${'$'}_.Id -Force -ErrorAction SilentlyContinue
                        }
                    } catch {}
                }
                if (Test-Path -LiteralPath (Join-Path ${'$'}src 'zapret')) {
                    foreach (${'$'}svcName in @('zapret', 'WinDivert', 'WinDivert14')) {
                        try { & sc.exe stop ${'$'}svcName 2>${'$'}null | Out-Null } catch {}
                    }
                }
                Start-Sleep -Milliseconds 800
                Get-ChildItem -LiteralPath ${'$'}dst -Filter '*.mwold.*' -Recurse -File -ErrorAction SilentlyContinue | ForEach-Object {
                    try { Remove-Item -LiteralPath ${'$'}_.FullName -Force -ErrorAction SilentlyContinue } catch {}
                }
                ${'$'}srcAppDir = Join-Path ${'$'}src 'app'
                ${'$'}dstAppDir = Join-Path ${'$'}dst 'app'
                if ((Test-Path -LiteralPath ${'$'}srcAppDir) -and (Test-Path -LiteralPath ${'$'}dstAppDir)) {
                    ${'$'}newJars = @(Get-ChildItem -LiteralPath ${'$'}srcAppDir -Filter 'desktop-*.jar' -File -ErrorAction SilentlyContinue | ForEach-Object { ${'$'}_.Name })
                    Get-ChildItem -LiteralPath ${'$'}dstAppDir -Filter 'desktop-*.jar' -File -ErrorAction SilentlyContinue | ForEach-Object {
                        if (${'$'}newJars -notcontains ${'$'}_.Name) {
                            try {
                                Remove-Item -LiteralPath ${'$'}_.FullName -Force -ErrorAction Stop
                                LogMsg ("Удалён старый JAR: " + ${'$'}_.Name)
                            } catch {
                                try {
                                    Move-Item -LiteralPath ${'$'}_.FullName -Destination (${'$'}_.FullName + '.mwold.' + ${'$'}PID) -Force -ErrorAction Stop
                                    LogMsg ("Старый JAR переименован в .mwold: " + ${'$'}_.Name)
                                } catch {
                                    LogMsg ("WARN: Не удалось удалить старый JAR " + ${'$'}_.Name + ": " + ${'$'}_.Exception.Message)
                                }
                            }
                        }
                    }
                }
                ${'$'}copied = ${'$'}false
                ${'$'}copyErrors = 0
                ${'$'}robocopyExe = Join-Path ${'$'}env:SystemRoot 'System32\robocopy.exe'
                for (${'$'}try = 1; ${'$'}try -le 3; ${'$'}try++) {
                    try {
                        if (Test-Path -LiteralPath ${'$'}robocopyExe) {
                            Remove-Item -LiteralPath ${'$'}rcLog -Force -ErrorAction SilentlyContinue
                            & ${'$'}robocopyExe (${'$'}src.TrimEnd('\')) (${'$'}dst.TrimEnd('\')) /E /R:3 /W:1 /NP /NFL /NDL /NJH /NJS /LOG:${'$'}rcLog | Out-Null
                            ${'$'}rc = ${'$'}LASTEXITCODE
                            if (${'$'}rc -ge 0 -and ${'$'}rc -le 7) {
                                ${'$'}copied = ${'$'}true
                                LogMsg ("Robocopy завершён успешно (code=" + ${'$'}rc + ", попытка " + ${'$'}try + ")")
                                break
                            } else {
                                LogMsg ("WARN: Robocopy вернул код " + ${'$'}rc + " (попытка " + ${'$'}try + ")")
                                if (Test-Path -LiteralPath ${'$'}rcLog) {
                                    Get-Content -LiteralPath ${'$'}rcLog -Tail 20 -ErrorAction SilentlyContinue | ForEach-Object { LogMsg ("  robocopy: " + ${'$'}_) }
                                }
                            }
                        }
                    } catch {
                        LogMsg ("WARN: Robocopy исключение (попытка " + ${'$'}try + "): " + ${'$'}_.Exception.Message)
                    }
                    Start-Sleep -Milliseconds 1000
                }
                if (-not ${'$'}copied) {
                    LogMsg "Переход на умное пофайловое копирование (SHA256-пропуск + rename-aside .mwold)..."
                    ${'$'}copyErrors = 0
                    Get-ChildItem -LiteralPath ${'$'}src -Recurse -File | ForEach-Object {
                        ${'$'}rel = ${'$'}_.FullName.Substring(${'$'}src.Length).TrimStart('\', '/')
                        ${'$'}outPath = Join-Path ${'$'}dst ${'$'}rel
                        try {
                            ${'$'}outParent = Split-Path -Path ${'$'}outPath -Parent
                            if (-not (Test-Path -LiteralPath ${'$'}outParent)) { New-Item -ItemType Directory -Path ${'$'}outParent -Force | Out-Null }
                            if (Test-Path -LiteralPath ${'$'}outPath) {
                                ${'$'}dstItem = Get-Item -LiteralPath ${'$'}outPath -ErrorAction SilentlyContinue
                                if (${'$'}dstItem -and ${'$'}dstItem.Length -eq ${'$'}_.Length) {
                                    ${'$'}h1 = (Get-FileHash -LiteralPath ${'$'}_.FullName -Algorithm SHA256 -ErrorAction SilentlyContinue).Hash
                                    ${'$'}h2 = (Get-FileHash -LiteralPath ${'$'}outPath -Algorithm SHA256 -ErrorAction SilentlyContinue).Hash
                                    if (${'$'}h1 -and ${'$'}h1 -eq ${'$'}h2) { return }
                                }
                            }
                            try {
                                Copy-Item -LiteralPath ${'$'}_.FullName -Destination ${'$'}outPath -Force -ErrorAction Stop
                            } catch {
                                if (Test-Path -LiteralPath ${'$'}outPath) {
                                    ${'$'}moved = ${'$'}outPath + '.mwold.' + ${'$'}PID
                                    Move-Item -LiteralPath ${'$'}outPath -Destination ${'$'}moved -Force -ErrorAction Stop
                                    Copy-Item -LiteralPath ${'$'}_.FullName -Destination ${'$'}outPath -Force -ErrorAction Stop
                                    LogMsg ("Заменён через rename-aside (.mwold): " + ${'$'}rel)
                                } else {
                                    throw
                                }
                            }
                        } catch {
                            ${'$'}copyErrors++
                            LogMsg ("ERROR: Не удалось скопировать " + ${'$'}rel + ": " + ${'$'}_.Exception.Message)
                        }
                    }
                    if (${'$'}copyErrors -eq 0) {
                        ${'$'}copied = ${'$'}true
                        LogMsg "Умное пофайловое копирование завершено без ошибок"
                    } else {
                        LogMsg ("ERROR: Пофайловое копирование завершено с ошибками: " + ${'$'}copyErrors)
                    }
                }
                if (${'$'}copied) {
                    try { Remove-Item -LiteralPath '$arcPs' -Force -ErrorAction SilentlyContinue } catch {}
                    try { Remove-Item -LiteralPath '$stgPs' -Recurse -Force -ErrorAction SilentlyContinue } catch {}
                    try { Remove-Item -LiteralPath ${'$'}rcLog -Force -ErrorAction SilentlyContinue } catch {}
                } else {
                    LogMsg "ERROR: Обновление не применено полностью в ${'$'}dst"
                }
                if (Test-Path -LiteralPath ${'$'}exe) {
                    ${'$'}exeInfo = Get-Item -LiteralPath ${'$'}exe -ErrorAction SilentlyContinue
                    LogMsg ("Запуск приложения: " + ${'$'}exe + " (ver=" + ${'$'}exeInfo.VersionInfo.FileVersion + ", size=" + ${'$'}exeInfo.Length + ")")
                    Start-Process -FilePath ${'$'}exe -ArgumentList ${if (resumeRouter) "@('--replace-instance', '--resume-router')" else "'--replace-instance'"} -WorkingDirectory ${'$'}dst
                } else {
                    LogMsg ("ERROR: Не найден исполняемый файл: " + ${'$'}exe)
                }
                """.trimIndent()
            // Пишем apply-update.ps1 в UTF-8 С BOM, чтобы Windows PowerShell 5.1 корректно читал кириллицу в путях и логах
            val utf8Bom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())
            psScript.writeBytes(utf8Bom + psBody.toByteArray(Charsets.UTF_8))

            // Запускаем отвязанный PowerShell через -EncodedCommand (UTF-16LE Base64) без риска ошибок экранирования кавычек
            val scriptPs = psEsc(psScript.absolutePath)
            val updatesDirPs = psEsc(updatesDir.absolutePath)
            val verbPart = if (needsElevation) " -Verb RunAs" else ""
            val psLauncher = """
                ${'$'}ErrorActionPreference = 'Stop'
                ${'$'}sp = '$scriptPs'
                ${'$'}wd = '$updatesDirPs'
                ${'$'}lp = '$logPs'
                try {
                    Start-Process -FilePath 'powershell.exe' -ArgumentList @('-NoProfile', '-ExecutionPolicy', 'Bypass', '-WindowStyle', 'Hidden', '-File', ('"' + ${'$'}sp + '"')) -WorkingDirectory ${'$'}wd -WindowStyle Hidden$verbPart
                    Add-Content -LiteralPath ${'$'}lp -Value ('[' + (Get-Date -Format 'HH:mm:ss') + '] [launcher] Start-Process OK (elevation=$needsElevation)') -Encoding UTF8
                } catch {
                    Add-Content -LiteralPath ${'$'}lp -Value ('[' + (Get-Date -Format 'HH:mm:ss') + '] [launcher ERROR] ' + ${'$'}_.Exception.Message) -Encoding UTF8
                    [Console]::Error.WriteLine(${'$'}_.Exception.Message)
                    exit 1
                }
            """.trimIndent()
            val encodedLauncher = java.util.Base64.getEncoder()
                .encodeToString(psLauncher.toByteArray(Charsets.UTF_16LE))
            val launcher = ProcessBuilder(
                "powershell.exe", "-NoProfile", "-NonInteractive", "-WindowStyle", "Hidden",
                "-EncodedCommand", encodedLauncher
            )
                .directory(updatesDir)
                .redirectErrorStream(true)
                .start()
            val launcherOut = java.io.ByteArrayOutputStream()
            val drainThread = Thread {
                runCatching { launcher.inputStream.copyTo(launcherOut) }
            }.apply { isDaemon = true; start() }
            val waitSec = if (needsElevation) 60L else 15L
            val finished = launcher.waitFor(waitSec, java.util.concurrent.TimeUnit.SECONDS)
            runCatching { drainThread.join(500) }
            if (!finished) {
                val msg = "Таймаут запуска установщика обновления (apply-update.ps1)"
                DesktopSessionLogger.appendUpdateTrace("ERROR: $msg")
                DesktopSessionLogger.record("ERROR", "Updater", msg)
                error(msg)
            }
            if (launcher.exitValue() != 0) {
                val detail = launcherOut.toString(Charsets.UTF_8).trim().ifBlank { "exit=${launcher.exitValue()}" }
                val msg = if (needsElevation) "Отменено или не удалось запустить обновление с правами администратора: $detail"
                else "Не удалось запустить установщик обновления: $detail"
                DesktopSessionLogger.appendUpdateTrace("ERROR: $msg")
                DesktopSessionLogger.record("ERROR", "Updater", msg)
                error(msg)
            }
        } else {
            val shScript = File(updatesDir, "apply-update.sh")
            val binHintFile = DesktopPlatform.resolveLauncherExecutable()
                ?: listOf(
                    File(targetAppDir, "bin/mwextendedroutes"),
                    File(targetAppDir, "bin/mwExtendedRoutes")
                ).firstOrNull { it.exists() }
                ?: File(targetAppDir, "bin/mwextendedroutes")
            val coreCandidate = File(targetAppDir, "bin/mwcore-desktop")
            val desktopFile = DesktopLinuxMenuIntegration.desktopEntryFile()
            val desktopFileName = desktopFile.name
            val iconFile = DesktopLinuxMenuIntegration.ensureIconsExtracted()
            val iconVal = iconFile?.absolutePath ?: File(targetAppDir, "mwextendedroutes.png").absolutePath
            val isRootNow = DesktopPlatform.isAdmin
            val needsWriteElevation = !isRootNow && runCatching {
                val probe = File(targetAppDir, ".mw-update-write-test-${System.currentTimeMillis()}")
                val ok = probe.createNewFile()
                if (ok) probe.delete()
                !ok
            }.getOrDefault(true)
            val hadTunCaps = DesktopPlatform.hasLinuxFileCapabilitiesOnly() && !isRootNow
            val needsPolkit = !DesktopPlatform.hasLinuxResolvedPolkitRule() && !isRootNow
            val curLinuxUser = DesktopPlatform.currentLinuxUserName()
            val localPolkitStamp = DesktopPlatform.linuxPolkitLocalStampFile()
            val polkitSnippet = DesktopPlatform.buildLinuxPolkitInstallSnippet(curLinuxUser)
            val launchArgsStr = if (resumeRouter) "--replace-instance --resume-router" else "--replace-instance"
            fun shEsc(s: String): String = s.replace("'", "'\\''")

            val scriptPart1 = """
                |#!/usr/bin/env sh
                |LOG='${shEsc(updateLogFile.absolutePath)}'
                |log_msg() {
                |    echo "[${'$'}(date '+%H:%M:%S')] ${'$'}*" >> "${'$'}LOG" 2>/dev/null || true
                |}
                |PARENT_PID="$currentPid"
                |SRC='${shEsc(unpackedRoot.absolutePath)}'
                |DST='${shEsc(targetAppDir.absolutePath)}'
                |BIN_HINT='${shEsc(binHintFile.absolutePath)}'
                |CORE='${shEsc(coreCandidate.absolutePath)}'
                |UPDATES_DIR='${shEsc(updatesDir.absolutePath)}'
                |ARCHIVE='${shEsc(archiveFile.absolutePath)}'
                |STAGE_DIR='${shEsc(stageDir.absolutePath)}'
                |IS_ROOT="${if (isRootNow) "1" else "0"}"
                |NEEDS_WRITE_ELEV="${if (needsWriteElevation) "1" else "0"}"
                |HAD_TUN_CAPS="${if (hadTunCaps) "1" else "0"}"
                |NEEDS_POLKIT="${if (needsPolkit) "1" else "0"}"
                |CUR_USER='${shEsc(curLinuxUser)}'
                |LOCAL_POLKIT_STAMP='${shEsc(localPolkitStamp.absolutePath)}'
                |LAUNCH_ARGS='$launchArgsStr'
                |log_msg "Старт apply-update.sh (v${info.cleanVersion}, parentPid=${'$'}PARENT_PID, root=${'$'}IS_ROOT, writeElev=${'$'}NEEDS_WRITE_ELEV, hadCaps=${'$'}HAD_TUN_CAPS, needsPolkit=${'$'}NEEDS_POLKIT)"
                |if [ ! -d "${'$'}SRC" ]; then
                |    log_msg "ERROR: Не найден каталог источника: ${'$'}SRC"
                |    exit 2
                |fi
                |if [ -n "${'$'}PARENT_PID" ] && [ "${'$'}PARENT_PID" -gt 0 ] 2>/dev/null; then
                |    i=0
                |    while [ "${'$'}i" -lt 40 ]; do
                |        kill -0 "${'$'}PARENT_PID" 2>/dev/null || break
                |        sleep 0.4
                |        i=${'$'}((i + 1))
                |    done
                |    if kill -0 "${'$'}PARENT_PID" 2>/dev/null; then
                |        log_msg "Завершение родительского процесса PID ${'$'}PARENT_PID"
                |        kill -TERM "${'$'}PARENT_PID" 2>/dev/null || true
                |        sleep 1
                |        kill -KILL "${'$'}PARENT_PID" 2>/dev/null || true
                |        sleep 0.4
                |    fi
                |else
                |    sleep 2
                |fi
                |for pname in mwcore-desktop ciadpi pwdtt tg-ws-proxy nfqws nfqws2; do
                |    pkill -f "${'$'}DST/.*/${'$'}pname" 2>/dev/null || true
                |done
                |sleep 0.4
                |GETCAP_BIN="${'$'}(command -v getcap 2>/dev/null || ([ -x /usr/sbin/getcap ] && echo /usr/sbin/getcap) || ([ -x /sbin/getcap ] && echo /sbin/getcap) || true)"
                |SETCAP_BIN="${'$'}(command -v setcap 2>/dev/null || ([ -x /usr/sbin/setcap ] && echo /usr/sbin/setcap) || ([ -x /sbin/setcap ] && echo /sbin/setcap) || true)"
                |CAPS_FILE="${'$'}UPDATES_DIR/saved-caps.list"
                |rm -f "${'$'}CAPS_FILE" 2>/dev/null || true
                |NEED_REAPPLY_CAPS=0
                |CORE_HAD_CAPS="${'$'}HAD_TUN_CAPS"
                |CORE_PRESERVED=0
                |sha256_of() {
                |    if command -v sha256sum >/dev/null 2>&1; then
                |        sha256sum "${'$'}1" 2>/dev/null | awk '{print ${'$'}1}'
                |    elif command -v shasum >/dev/null 2>&1; then
                |        shasum -a 256 "${'$'}1" 2>/dev/null | awk '{print ${'$'}1}'
                |    else
                |        echo ""
                |    fi
                |}
                |scan_caps_dir() {
                |    rel_dir="${'$'}1"
                |    [ -n "${'$'}GETCAP_BIN" ] && [ -d "${'$'}DST/${'$'}rel_dir" ] || return 0
                |    for f in "${'$'}DST/${'$'}rel_dir"/*; do
                |        [ -f "${'$'}f" ] || continue
                |        bn="${'$'}(basename "${'$'}f")"
                |        cap_line="${'$'}("${'$'}GETCAP_BIN" "${'$'}f" 2>/dev/null || true)"
                |        if [ -n "${'$'}cap_line" ]; then
                |            cap_val="${'$'}(printf '%s' "${'$'}cap_line" | sed -E 's/^.* ([a-z0-9_,+=-]+)${'$'}/\1/' | sed 's/^=//')"
                |            if [ "${'$'}rel_dir" = "bin" ] && [ "${'$'}bn" = "mwcore-desktop" ]; then CORE_HAD_CAPS=1; fi
                |            src_f="${'$'}SRC/${'$'}rel_dir/${'$'}bn"
                |            if [ -f "${'$'}src_f" ]; then
                |                h_old="${'$'}(sha256_of "${'$'}f")"
                |                h_new="${'$'}(sha256_of "${'$'}src_f")"
                |                if [ -n "${'$'}h_old" ] && [ "${'$'}h_old" = "${'$'}h_new" ]; then
                |                    rm -f "${'$'}src_f" 2>/dev/null || true
                |                    if [ "${'$'}rel_dir" = "bin" ] && [ "${'$'}bn" = "mwcore-desktop" ]; then CORE_PRESERVED=1; fi
                |                    log_msg "Сохранены прежние права (setcap) на неизменившемся бинарнике: ${'$'}rel_dir/${'$'}bn"
                |                else
                |                    printf '%s|%s\n' "${'$'}f" "${'$'}cap_val" >> "${'$'}CAPS_FILE"
                |                    NEED_REAPPLY_CAPS=1
                |                fi
                |            fi
                |        fi
                |    done
                |}
                |scan_caps_dir bin
                |scan_caps_dir zapret/bin
                |if [ -d "${'$'}DST/zapret/lists" ] && [ -d "${'$'}SRC/zapret/lists" ]; then
                |    for ulist in "${'$'}DST/zapret/lists"/*-user.txt; do
                |        [ -f "${'$'}ulist" ] || continue
                |        bn="${'$'}(basename "${'$'}ulist")"
                |        rm -f "${'$'}SRC/zapret/lists/${'$'}bn" 2>/dev/null || true
                |    done
                |fi
                |if [ "${'$'}CORE_HAD_CAPS" = "1" ] && [ "${'$'}CORE_PRESERVED" = "0" ]; then
                |    NEED_REAPPLY_CAPS=1
                |fi
                |if [ "${'$'}CORE_HAD_CAPS" = "1" ] && [ "${'$'}NEEDS_POLKIT" = "1" ]; then
                |    NEED_REAPPLY_CAPS=1
                |fi
                |COPIED=0
                |if [ "${'$'}IS_ROOT" = "1" ] || [ "${'$'}NEEDS_WRITE_ELEV" = "0" ]; then
                |    if [ -d "${'$'}SRC/lib/app" ] && [ -d "${'$'}DST/lib/app" ]; then
                |        for oldjar in "${'$'}DST/lib/app"/desktop-*.jar; do
                |            [ -f "${'$'}oldjar" ] || continue
                |            bn="${'$'}(basename "${'$'}oldjar")"
                |            if [ ! -f "${'$'}SRC/lib/app/${'$'}bn" ]; then
                |                rm -f "${'$'}oldjar" 2>/dev/null && log_msg "Удалён старый JAR: ${'$'}bn" || log_msg "WARN: Не удалось удалить ${'$'}bn"
                |            fi
                |        done
                |    fi
                |    if cp -af --remove-destination "${'$'}SRC/." "${'$'}DST/" >> "${'$'}LOG" 2>&1 || cp -rf "${'$'}SRC/." "${'$'}DST/" >> "${'$'}LOG" 2>&1; then
                |        COPIED=1
                |        log_msg "Копирование файлов завершено успешно"
                |    else
                |        RC=${'$'}?
                |        log_msg "ERROR: Копирование завершилось с кодом ${'$'}RC"
                |    fi
                |    chmod +x "${'$'}DST/bin/"* "${'$'}DST/lib/runtime/bin/"* "${'$'}DST/lib/runtime/lib/jspawnhelper" 2>/dev/null || true
                |fi
                |NEED_PRIV=0
                |if [ "${'$'}NEEDS_WRITE_ELEV" = "1" ] || [ "${'$'}NEED_REAPPLY_CAPS" = "1" ]; then NEED_PRIV=1; fi
                |if [ "${'$'}NEED_PRIV" = "1" ]; then
                |    TMP_PRIV="${'$'}UPDATES_DIR/apply-priv-once.sh"
                |    cat > "${'$'}TMP_PRIV" << 'EOF_PRIV_HEAD'
                |#!/usr/bin/env sh
                |set -e
                |EOF_PRIV_HEAD
                |    if [ "${'$'}NEEDS_WRITE_ELEV" = "1" ]; then
                |        printf "SRC='%s'\nDST='%s'\n" '${shEsc(unpackedRoot.absolutePath)}' '${shEsc(targetAppDir.absolutePath)}' >> "${'$'}TMP_PRIV"
                |        cat >> "${'$'}TMP_PRIV" << 'EOF_PRIV_COPY'
                |if [ -d "${'$'}SRC/lib/app" ] && [ -d "${'$'}DST/lib/app" ]; then
                |    for oldjar in "${'$'}DST/lib/app"/desktop-*.jar; do
                |        [ -f "${'$'}oldjar" ] || continue
                |        bn="${'$'}(basename "${'$'}oldjar")"
                |        if [ ! -f "${'$'}SRC/lib/app/${'$'}bn" ]; then rm -f "${'$'}oldjar" 2>/dev/null || true; fi
                |    done
                |fi
                |cp -af --remove-destination "${'$'}SRC/." "${'$'}DST/" || cp -rf "${'$'}SRC/." "${'$'}DST/"
                |chmod +x "${'$'}DST/bin/"* "${'$'}DST/lib/runtime/bin/"* "${'$'}DST/lib/runtime/lib/jspawnhelper" 2>/dev/null || true
                |EOF_PRIV_COPY
                |    fi
                |    if [ "${'$'}NEED_REAPPLY_CAPS" = "1" ]; then
                |        if [ -n "${'$'}SETCAP_BIN" ] && [ "${'$'}CORE_HAD_CAPS" = "1" ] && [ "${'$'}CORE_PRESERVED" = "0" ]; then
                |            printf '"%s" cap_net_admin,cap_net_bind_service,cap_net_raw=+ep "%s" || true\n' "${'$'}SETCAP_BIN" "${'$'}CORE" >> "${'$'}TMP_PRIV"
                |        fi
                |        if [ -n "${'$'}SETCAP_BIN" ] && [ -s "${'$'}CAPS_FILE" ]; then
                |            while IFS='|' read -r cap_path cap_spec; do
                |                [ -n "${'$'}cap_path" ] && [ -n "${'$'}cap_spec" ] || continue
                |                [ "${'$'}cap_path" = "${'$'}CORE" ] && continue
                |                printf '"%s" "%s" "%s" || true\n' "${'$'}SETCAP_BIN" "${'$'}cap_spec" "${'$'}cap_path" >> "${'$'}TMP_PRIV"
                |            done < "${'$'}CAPS_FILE"
                |        fi
                |        if [ "${'$'}CORE_HAD_CAPS" = "1" ] || [ "${'$'}NEEDS_POLKIT" = "1" ]; then
                |            cat >> "${'$'}TMP_PRIV" << 'EOF_PRIV_POLKIT'
            """.trimMargin("|")

            val scriptPart2 = """
                |EOF_PRIV_POLKIT
                |        fi
                |    fi
                |    chmod 755 "${'$'}TMP_PRIV" 2>/dev/null || true
                |    if [ "${'$'}IS_ROOT" = "1" ]; then
                |        if /bin/sh "${'$'}TMP_PRIV" >> "${'$'}LOG" 2>&1; then
                |            [ "${'$'}NEEDS_WRITE_ELEV" = "1" ] && COPIED=1
                |            log_msg "Привилегированный шаг выполнен напрямую (root)"
                |        else
                |            log_msg "WARN: Ошибка привилегированного шага (root)"
                |        fi
                |    elif command -v pkexec >/dev/null 2>&1; then
                |        log_msg "Запрос pkexec для сохранения прав TUN / обновления файлов..."
                |        if pkexec /bin/sh "${'$'}TMP_PRIV" >> "${'$'}LOG" 2>&1; then
                |            [ "${'$'}NEEDS_WRITE_ELEV" = "1" ] && COPIED=1
                |            if [ "${'$'}CORE_HAD_CAPS" = "1" ] || [ "${'$'}NEEDS_POLKIT" = "1" ]; then
                |                mkdir -p "${'$'}(dirname "${'$'}LOCAL_POLKIT_STAMP")" 2>/dev/null || true
                |                printf 'user=%s\nv=2\n' "${'$'}CUR_USER" > "${'$'}LOCAL_POLKIT_STAMP" 2>/dev/null || true
                |            fi
                |            log_msg "Права TUN (setcap) и Polkit успешно восстановлены через pkexec"
                |        else
                |            log_msg "WARN: pkexec не выполнен (отменён или недоступен агент авторизации)"
                |        fi
                |    else
                |        log_msg "WARN: pkexec не найден, пропуск восстановления прав"
                |    fi
                |    rm -f "${'$'}TMP_PRIV" 2>/dev/null || true
                |fi
                |rm -f "${'$'}CAPS_FILE" 2>/dev/null || true
                |BIN=""
                |for cand in "${'$'}BIN_HINT" "${'$'}DST/bin/mwextendedroutes" "${'$'}DST/bin/mwExtendedRoutes" "${'$'}DST/mwextendedroutes" "${'$'}DST/mwExtendedRoutes"; do
                |    if [ -f "${'$'}cand" ]; then
                |        BIN="${'$'}cand"
                |        break
                |    fi
                |done
                |if [ -z "${'$'}BIN" ] && [ -d "${'$'}DST/bin" ]; then
                |    BIN="${'$'}(find "${'$'}DST/bin" -maxdepth 1 -type f -iname 'mwextendedroutes' 2>/dev/null | head -n 1 || true)"
                |fi
                |if [ -n "${'$'}BIN" ]; then
                |    chmod +x "${'$'}BIN" 2>/dev/null || true
                |fi
                |if [ "${'$'}COPIED" = "1" ]; then
                |    rm -f "${'$'}ARCHIVE" 2>/dev/null || true
                |    rm -rf "${'$'}STAGE_DIR" 2>/dev/null || true
                |fi
                |if [ -n "${'$'}BIN" ] && [ "${'$'}IS_ROOT" = "0" ]; then
                |    DESK_DIR='${shEsc(desktopFile.parentFile.absolutePath)}'
                |    DESK_FILE='${shEsc(desktopFile.absolutePath)}'
                |    mkdir -p "${'$'}DESK_DIR" 2>/dev/null || true
                |    for f in "${'$'}DESK_DIR"/*.desktop; do
                |        [ -f "${'$'}f" ] || continue
                |        bn="${'$'}(basename "${'$'}f")"
                |        [ "${'$'}bn" = '${shEsc(desktopFileName)}' ] && continue
                |        if grep -qiE '^(Name|StartupWMClass)=mwExtendedRoutes|mwExtendedRoutes' "${'$'}f" 2>/dev/null; then
                |            rm -f "${'$'}f" 2>/dev/null || true
                |        fi
                |    done
                |    cat > "${'$'}DESK_FILE" << EOF_DESKTOP
                |[Desktop Entry]
                |Type=Application
                |Version=1.0
                |Name=mwExtendedRoutes
                |GenericName=Proxy & DPI Router
                |Comment=Маршрутизатор Mihomo + ByeDPI + Zapret + TG-WS + WDTT
                |Exec="${'$'}BIN"
                |TryExec=${'$'}BIN
                |Path=${'$'}DST
                |Icon=${iconVal}
                |Terminal=false
                |Categories=Network;Security;Utility;
                |Keywords=proxy;vpn;mihomo;byedpi;zapret;routing;mwextendedroutes;
                |StartupNotify=true
                |StartupWMClass=${DesktopLinuxMenuIntegration.resolvedWmClass}
                |EOF_DESKTOP
                |    chmod +x "${'$'}DESK_FILE" 2>/dev/null || true
                |    update-desktop-database "${'$'}DESK_DIR" 2>/dev/null || true
                |    xdg-desktop-menu forceupdate 2>/dev/null || true
                |    kbuildsycoca6 --noincremental 2>/dev/null || kbuildsycoca5 --noincremental 2>/dev/null || true
                |fi
                |if [ -n "${'$'}BIN" ] && [ -x "${'$'}BIN" ]; then
                |    cd "${'$'}DST" 2>/dev/null || true
                |    LAUNCH_LOG="${'$'}UPDATES_DIR/last-relaunch.log"
                |    rm -f "${'$'}LAUNCH_LOG" 2>/dev/null || true
                |    log_msg "Запуск приложения: ${'$'}BIN ${'$'}LAUNCH_ARGS (cwd=${'$'}(pwd), user=${'$'}(id -un 2>/dev/null || true), DISPLAY=${'$'}DISPLAY, WAYLAND=${'$'}WAYLAND_DISPLAY)"
                |    nohup "${'$'}BIN" ${'$'}LAUNCH_ARGS >"${'$'}LAUNCH_LOG" 2>&1 </dev/null &
                |    NEW_PID=${'$'}!
                |    sleep 1.5
                |    if kill -0 "${'$'}NEW_PID" 2>/dev/null || pgrep -f "${'$'}BIN" >/dev/null 2>&1; then
                |        log_msg "Приложение успешно запущено после обновления (PID ${'$'}NEW_PID)"
                |    else
                |        log_msg "WARN: Первый запуск завершился слишком быстро (PID ${'$'}NEW_PID), повторный запуск..."
                |        [ -s "${'$'}LAUNCH_LOG" ] && cat "${'$'}LAUNCH_LOG" >> "${'$'}LOG" 2>/dev/null || true
                |        if command -v setsid >/dev/null 2>&1; then
                |            setsid "${'$'}BIN" ${'$'}LAUNCH_ARGS >>"${'$'}LOG" 2>&1 </dev/null &
                |        else
                |            "${'$'}BIN" ${'$'}LAUNCH_ARGS >>"${'$'}LOG" 2>&1 </dev/null &
                |        fi
                |        RETRY_PID=${'$'}!
                |        sleep 1.5
                |        if kill -0 "${'$'}RETRY_PID" 2>/dev/null || pgrep -f "${'$'}BIN" >/dev/null 2>&1; then
                |            log_msg "Повторный запуск успешен (PID ${'$'}RETRY_PID)"
                |        else
                |            log_msg "ERROR: Не удалось запустить приложение после обновления: ${'$'}BIN"
                |        fi
                |    fi
                |else
                |    log_msg "ERROR: Не найден исполняемый файл приложения в ${'$'}DST (binHint=${'$'}BIN_HINT)"
                |fi
            """.trimMargin("|")

            val scriptContent = scriptPart1 + "\n" + polkitSnippet + "\n" + scriptPart2 + "\n"

            shScript.writeText(scriptContent, Charsets.UTF_8)
            shScript.setExecutable(true)
            val setsidBin = DesktopPlatform.resolveLinuxTool("setsid")
            val launcherCmd = if (File(setsidBin).let { it.isFile && it.canExecute() }) {
                listOf(setsidBin, "/bin/sh", shScript.absolutePath)
            } else {
                listOf("/bin/sh", shScript.absolutePath)
            }
            ProcessBuilder(launcherCmd)
                .directory(updatesDir)
                .redirectInput(ProcessBuilder.Redirect.from(File("/dev/null")))
                .redirectOutput(ProcessBuilder.Redirect.appendTo(updateLogFile))
                .redirectErrorStream(true)
                .start()
            DesktopSessionLogger.appendUpdateTrace("[launcher] apply-update.sh запущен (${launcherCmd.first()})")
        }

        onProgress(100, "Перезапуск в v${info.cleanVersion}...")
        Thread {
            runCatching { Thread.sleep(600) }
            DesktopSessionLogger.close()
            DesktopSingleInstanceGuard.release()
            kotlin.system.exitProcess(0)
        }.apply { isDaemon = false }.start()
        "Обновление v${info.cleanVersion} установлено, перезапуск приложения..."
    }

    private fun unzipArchive(zipFile: File, destDir: File) {
        ZipInputStream(zipFile.inputStream().buffered()).use { zis ->
            var entry = zis.nextEntry
            val destCanonical = destDir.canonicalPath
            while (entry != null) {
                val outFile = File(destDir, entry.name)
                if (!outFile.canonicalPath.startsWith(destCanonical)) {
                    zis.closeEntry()
                    entry = zis.nextEntry
                    continue
                }
                if (entry.isDirectory) {
                    outFile.mkdirs()
                } else {
                    outFile.parentFile?.mkdirs()
                    FileOutputStream(outFile).use { zis.copyTo(it) }
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
    }

    fun isSemverNewer(candidate: String, current: String): Boolean {
        val cParts = candidate.split(".", "-").mapNotNull { it.toIntOrNull() }
        val curParts = current.split(".", "-").mapNotNull { it.toIntOrNull() }
        val maxLen = maxOf(cParts.size, curParts.size)
        for (i in 0 until maxLen) {
            val a = cParts.getOrElse(i) { 0 }
            val b = curParts.getOrElse(i) { 0 }
            if (a > b) return true
            if (a < b) return false
        }
        return false
    }
}

enum class DesktopDpiEngineType(val badge: String) {
    BYEDPI("ByeDPI"),
    ZAPRET("Zapret")
}

enum class DesktopUnifiedTestScope(val label: String) {
    ALL("Все движки"),
    ENABLED("Включённые"),
    BYEDPI_ONLY("Только ByeDPI"),
    ZAPRET_ONLY("Только Zapret"),
    CURRENT("Текущая"),
    SNI_ONLY("Только SNI")
}

enum class DesktopByeDpiTestScope(val label: String) {
    CURRENT("Текущая"),
    ENABLED("Включённые"),
    ALL("Все")
}

enum class DesktopByeDpiSniMode(val label: String) {
    CURRENT("Текущий"),
    ENABLED("Включённые"),
    ALL("Все")
}

enum class DesktopDpiResultSort(val label: String) {
    SCORE("По рейтингу"),
    LATENCY("По пингу"),
    SPEED("По скорости")
}

data class DesktopByeDpiSiteCheck(
    val domain: String,
    val ok: Boolean,
    val latencyMs: Int
)

data class DesktopByeDpiTestResult(
    val preset: DesktopByeDpiPreset,
    val sni: String,
    val resolvedArgs: String,
    val usesSni: Boolean,
    val passed: Int,
    val total: Int,
    val avgLatencyMs: Int = 9999,
    val siteChecks: List<DesktopByeDpiSiteCheck> = emptyList(),
    val speedMbps: Double? = null
) {
    val scorePercent: Int get() = if (total <= 0) 0 else ((passed * 100.0) / total).toInt().coerceIn(0, 100)
}

data class DesktopUnifiedDpiResult(
    val engine: DesktopDpiEngineType,
    val key: String,
    val title: String,
    val subtitle: String,
    val sni: String = "",
    val resolvedArgs: String = "",
    val usesSni: Boolean = false,
    val byeDpiPreset: DesktopByeDpiPreset? = null,
    val zapretStrategy: ZapretStrategyItem? = null,
    val passed: Int,
    val total: Int,
    val avgLatencyMs: Int = 9999,
    val siteChecks: List<DesktopByeDpiSiteCheck> = emptyList(),
    val speedMbps: Double? = null,
    val speedTested: Boolean = false
) {
    val scorePercent: Int get() = if (total <= 0) 0 else ((passed * 100.0) / total).toInt().coerceIn(0, 100)
    val effectiveSpeedMbps: Double get() = speedMbps ?: 0.0
    fun matchesRequiredSites(requiredDomains: Set<String>): Boolean {
        if (requiredDomains.isEmpty()) return true
        return targetHitsCount(requiredDomains.toList()) >= requiredDomains.size
    }
    fun targetHitsCount(targets: List<String>): Int {
        if (targets.isEmpty()) return 0
        val passedDomains = siteChecks.filter { it.ok }.map { it.domain.lowercase(Locale.US) }
        return targets.count { rawTarget ->
            val clean = ZapretManager.displaySiteName(rawTarget).lowercase(Locale.US)
            passedDomains.any { d -> d == clean || d.endsWith(".$clean") || clean.endsWith(".$d") }
        }
    }
    fun tierHitsList(priorityGroups: List<List<String>>): List<Int> =
        priorityGroups.map { tier -> targetHitsCount(tier) }
    fun reachedAllTiers(priorityGroups: List<List<String>>): Boolean {
        if (priorityGroups.isEmpty()) return passed > 0
        return priorityGroups.all { tier -> tier.isEmpty() || targetHitsCount(tier) >= tier.size }
    }
    fun priorityAvgLatencyMs(priorityGroups: List<List<String>>): Int {
        val allPriority = priorityGroups.flatten().distinct()
        if (allPriority.isEmpty()) return avgLatencyMs
        return targetAvgLatencyMs(allPriority)
    }
    fun targetAvgLatencyMs(targets: List<String>): Int {
        if (targets.isEmpty()) return avgLatencyMs
        val matchedLatencies = targets.mapNotNull { rawTarget ->
            val clean = ZapretManager.displaySiteName(rawTarget).lowercase(Locale.US)
            siteChecks.filter { c ->
                if (!c.ok) return@filter false
                val d = c.domain.lowercase(Locale.US)
                d == clean || d.endsWith(".$clean") || clean.endsWith(".$d")
            }.map { it.latencyMs }.minOrNull()
        }
        return if (matchedLatencies.isNotEmpty()) matchedLatencies.average().toInt() else 9999
    }
    fun avgLatencyForSites(requiredDomains: Set<String>): Int {
        if (requiredDomains.isEmpty()) return avgLatencyMs
        return targetAvgLatencyMs(requiredDomains.toList())
    }
}

data class DesktopSniSummary(
    val sni: String,
    val runs: List<DesktopUnifiedDpiResult>,
    val bestPassed: Int,
    val totalSites: Int,
    val avgScorePercent: Int,
    val bestScorePercent: Int,
    val avgLatencyMs: Int,
    val bestSpeedMbps: Double?
)

fun buildDesktopSniSummaries(
    results: List<DesktopUnifiedDpiResult>,
    sniScores: Map<String, Int>,
    fallbackSitesCount: Int
): List<DesktopSniSummary> {
    val grouped = linkedMapOf<String, MutableList<DesktopUnifiedDpiResult>>()
    results.filter { it.usesSni && it.sni.isNotBlank() }.forEach { r ->
        grouped.getOrPut(r.sni.trim()) { mutableListOf() }.add(r)
    }
    val allSniKeys = linkedSetOf<String>()
    allSniKeys.addAll(grouped.keys)
    allSniKeys.addAll(sniScores.keys.map { it.trim() }.filter { it.isNotBlank() })

    return allSniKeys.map { sniKey ->
        val runs = (grouped[sniKey] ?: emptyList()).sortedWith(
            compareByDescending<DesktopUnifiedDpiResult> { it.scorePercent }
                .thenByDescending { it.passed }
                .thenByDescending { it.speedMbps ?: -1.0 }
                .thenBy { it.avgLatencyMs }
        )
        if (runs.isNotEmpty()) {
            val totalSites = runs.maxOf { it.total }.coerceAtLeast(fallbackSitesCount.coerceAtLeast(1))
            val bestPassed = maxOf(runs.maxOf { it.passed }, sniScores[sniKey] ?: 0).coerceAtMost(totalSites)
            val bestPct = runs.maxOf { it.scorePercent }
            val avgPct = runs.map { it.scorePercent }.average().toInt().coerceIn(0, 100)
            val validLat = runs.filter { it.passed > 0 && it.avgLatencyMs < 9999 }.map { it.avgLatencyMs }
            val avgLat = if (validLat.isNotEmpty()) validLat.average().toInt() else 9999
            val bestSpd = runs.mapNotNull { it.speedMbps }.filter { it > 0.0 }.maxOrNull()
            DesktopSniSummary(
                sni = sniKey,
                runs = runs,
                bestPassed = bestPassed,
                totalSites = totalSites,
                avgScorePercent = avgPct,
                bestScorePercent = bestPct,
                avgLatencyMs = avgLat,
                bestSpeedMbps = bestSpd
            )
        } else {
            val totalSites = fallbackSitesCount.coerceAtLeast(1)
            val bestPassed = (sniScores[sniKey] ?: 0).coerceIn(0, totalSites)
            val pct = ((bestPassed * 100.0) / totalSites).toInt().coerceIn(0, 100)
            DesktopSniSummary(
                sni = sniKey,
                runs = emptyList(),
                bestPassed = bestPassed,
                totalSites = totalSites,
                avgScorePercent = pct,
                bestScorePercent = pct,
                avgLatencyMs = 9999,
                bestSpeedMbps = null
            )
        }
    }.sortedWith(
        compareByDescending<DesktopSniSummary> { it.bestScorePercent }
            .thenByDescending { it.avgScorePercent }
            .thenByDescending { it.bestSpeedMbps ?: -1.0 }
            .thenBy { it.avgLatencyMs }
    )
}

data class DesktopDpiTestCache(
    val results: List<DesktopUnifiedDpiResult> = emptyList(),
    val sniScores: Map<String, Int> = emptyMap(),
    val savedAtMs: Long = 0L
)

object DesktopDpiTestCacheStore {
    private val cacheFile: File get() = File(DesktopDirs.dataDir, "last_dpi_test_results.json")

    fun save(results: List<DesktopUnifiedDpiResult>, sniScores: Map<String, Int>, savedAtMs: Long = System.currentTimeMillis()) {
        runCatching {
            val root = JSONObject()
            root.put("savedAtMs", savedAtMs)
            val resArr = JSONArray()
            results.forEach { r ->
                val o = JSONObject()
                o.put("engine", r.engine.name)
                o.put("key", r.key)
                o.put("title", r.title)
                o.put("subtitle", r.subtitle)
                o.put("sni", r.sni)
                o.put("resolvedArgs", r.resolvedArgs)
                o.put("usesSni", r.usesSni)
                o.put("passed", r.passed)
                o.put("total", r.total)
                o.put("avgLatencyMs", r.avgLatencyMs)
                if (r.speedMbps != null) o.put("speedMbps", r.speedMbps)
                o.put("speedTested", r.speedTested)
                r.byeDpiPreset?.let { p ->
                    o.put("byeDpiPreset", JSONObject().apply {
                        put("title", p.title)
                        put("args", p.args)
                        put("description", p.description)
                        put("isCustom", p.isCustom)
                    })
                }
                r.zapretStrategy?.let { z ->
                    o.put("zapretStrategy", JSONObject().apply {
                        put("fileName", z.fileName)
                        put("displayName", z.displayName)
                        put("winwsArgs", JSONArray(z.winwsArgs))
                    })
                }
                val checksArr = JSONArray()
                r.siteChecks.forEach { c ->
                    checksArr.put(JSONObject().apply {
                        put("domain", c.domain)
                        put("ok", c.ok)
                        put("latencyMs", c.latencyMs)
                    })
                }
                o.put("siteChecks", checksArr)
                resArr.put(o)
            }
            root.put("results", resArr)
            val sniObj = JSONObject()
            sniScores.forEach { (k, v) -> sniObj.put(k, v) }
            root.put("sniScores", sniObj)
            cacheFile.writeText(root.toString(2), Charsets.UTF_8)
        }
    }

    fun load(): DesktopDpiTestCache {
        val f = cacheFile
        if (!f.exists()) return DesktopDpiTestCache()
        return runCatching {
            val root = JSONObject(f.readText(Charsets.UTF_8))
            val savedAtMs = root.optLong("savedAtMs", 0L)
            val results = mutableListOf<DesktopUnifiedDpiResult>()
            val resArr = root.optJSONArray("results") ?: JSONArray()
            for (i in 0 until resArr.length()) {
                val o = resArr.optJSONObject(i) ?: continue
                val engine = runCatching { DesktopDpiEngineType.valueOf(o.optString("engine", "BYEDPI")) }
                    .getOrDefault(DesktopDpiEngineType.BYEDPI)
                val pObj = o.optJSONObject("byeDpiPreset")
                val byePreset = pObj?.let {
                    DesktopByeDpiPreset(
                        title = it.optString("title", ""),
                        args = it.optString("args", ""),
                        description = it.optString("description", ""),
                        isCustom = it.optBoolean("isCustom", false)
                    )
                }
                val zObj = o.optJSONObject("zapretStrategy")
                val zapStrat = zObj?.let {
                    val argsArr = it.optJSONArray("winwsArgs") ?: JSONArray()
                    val wArgs = (0 until argsArr.length()).mapNotNull { idx -> argsArr.optString(idx) }
                    ZapretStrategyItem(
                        fileName = it.optString("fileName", ""),
                        displayName = it.optString("displayName", ""),
                        winwsArgs = wArgs
                    )
                }
                val checksArr = o.optJSONArray("siteChecks") ?: JSONArray()
                val checks = (0 until checksArr.length()).mapNotNull { idx ->
                    val c = checksArr.optJSONObject(idx) ?: return@mapNotNull null
                    val dom = c.optString("domain", "").trim()
                    if (dom.isEmpty()) null else DesktopByeDpiSiteCheck(
                        domain = dom,
                        ok = c.optBoolean("ok", false),
                        latencyMs = c.optInt("latencyMs", 0)
                    )
                }
                results.add(
                    DesktopUnifiedDpiResult(
                        engine = engine,
                        key = o.optString("key", ""),
                        title = o.optString("title", ""),
                        subtitle = o.optString("subtitle", ""),
                        sni = o.optString("sni", ""),
                        resolvedArgs = o.optString("resolvedArgs", ""),
                        usesSni = o.optBoolean("usesSni", false),
                        byeDpiPreset = byePreset,
                        zapretStrategy = zapStrat,
                        passed = o.optInt("passed", 0),
                        total = o.optInt("total", 0),
                        avgLatencyMs = o.optInt("avgLatencyMs", 9999),
                        siteChecks = checks,
                        speedMbps = if (o.has("speedMbps") && !o.isNull("speedMbps")) o.optDouble("speedMbps") else null,
                        speedTested = o.optBoolean("speedTested", false)
                    )
                )
            }
            val sniScores = linkedMapOf<String, Int>()
            val sniObj = root.optJSONObject("sniScores")
            if (sniObj != null) {
                val keys = sniObj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    sniScores[k] = sniObj.optInt(k, 0)
                }
            }
            DesktopDpiTestCache(results = results, sniScores = sniScores, savedAtMs = savedAtMs)
        }.getOrDefault(DesktopDpiTestCache())
    }
}

enum class DesktopDpiScanKind(val key: String) {
    MANUAL("manual"),
    SMART_FULL("smart_full"),
    SMART_TOP20("smart_top20"),
    SMART_NETWORK("smart_network")
}

data class DesktopManualScanFilter(
    val enabled: Boolean = true,
    val best: Boolean = true,
    val blacklisted: Boolean = false
) {
    val allChecked: Boolean get() = enabled && best && blacklisted
    val anySelected: Boolean get() = enabled || best || blacklisted
}

data class DesktopDpiScanEntry(
    val timestampMs: Long,
    val scanKind: String,
    val passed: Int,
    val total: Int,
    val avgLatencyMs: Int,
    val speedMbps: Double?,
    val tierHits: List<Int>,
    val tierTotals: List<Int>,
    val reachedPrimary: Boolean
)

data class DesktopDpiHistoryRecord(
    val key: String,
    val engine: DesktopDpiEngineType,
    val title: String,
    val subtitle: String,
    val sni: String = "",
    val resolvedArgs: String = "",
    val usesSni: Boolean = false,
    val zapretFileName: String = "",
    val scans: List<DesktopDpiScanEntry> = emptyList(),
    val consecutivePrimaryFails: Int = 0,
    val blacklisted: Boolean = false,
    val blacklistedAtMs: Long = 0L,
    val blacklistReason: String = ""
) {
    fun avgTierHitRatio(tierIdx: Int): Double {
        if (scans.isEmpty()) return 0.0
        val vals = scans.mapNotNull { s ->
            val tot = s.tierTotals.getOrNull(tierIdx) ?: return@mapNotNull null
            if (tot <= 0) null else (s.tierHits.getOrNull(tierIdx) ?: 0).toDouble() / tot.toDouble()
        }
        return if (vals.isNotEmpty()) vals.average() else 0.0
    }

    fun avgSpeedMbps(): Double {
        val sp = scans.mapNotNull { it.speedMbps }.filter { it > 0.0 }
        return if (sp.isNotEmpty()) sp.average() else 0.0
    }

    fun avgLatencyMs(): Int {
        val lt = scans.map { it.avgLatencyMs }.filter { it in 1..9998 }
        return if (lt.isNotEmpty()) lt.average().toInt() else 9999
    }

    fun avgPassedRatio(): Double {
        val vals = scans.filter { it.total > 0 }.map { it.passed.toDouble() / it.total.toDouble() }
        return if (vals.isNotEmpty()) vals.average() else 0.0
    }
}

data class DesktopDpiHistoryData(
    val records: Map<String, DesktopDpiHistoryRecord> = emptyMap(),
    val lastAutoFullScanMs: Long = 0L,
    val lastNetworkFullScanMs: Long = 0L,
    val lastTop20CheckMs: Long = 0L
)

object DesktopDpiHistoryStore {
    const val MAX_SCANS_PER_STRATEGY = 3
    const val TOP_BEST_LIMIT = 20
    const val BLACKLIST_FAIL_STREAK = 3
    const val AUTO_FULL_SCAN_COOLDOWN_MS = 8L * 60L * 60L * 1000L
    const val NETWORK_FULL_SCAN_COOLDOWN_MS = 1L * 60L * 60L * 1000L
    const val TOP20_MINI_SCAN_INTERVAL_MS = 30L * 60L * 1000L

    private val historyFile: File get() = File(DesktopDirs.dataDir, "dpi_strategy_history.json")

    @Synchronized
    fun load(): DesktopDpiHistoryData {
        val f = historyFile
        if (!f.exists()) return DesktopDpiHistoryData()
        return runCatching {
            val root = JSONObject(f.readText(Charsets.UTF_8))
            val recMap = linkedMapOf<String, DesktopDpiHistoryRecord>()
            val recArr = root.optJSONArray("records") ?: JSONArray()
            for (i in 0 until recArr.length()) {
                val o = recArr.optJSONObject(i) ?: continue
                val key = o.optString("key", "").trim()
                if (key.isEmpty()) continue
                val engine = runCatching { DesktopDpiEngineType.valueOf(o.optString("engine", "BYEDPI")) }
                    .getOrDefault(DesktopDpiEngineType.BYEDPI)
                val scansArr = o.optJSONArray("scans") ?: JSONArray()
                val scans = mutableListOf<DesktopDpiScanEntry>()
                for (si in 0 until scansArr.length()) {
                    val so = scansArr.optJSONObject(si) ?: continue
                    val hitsArr = so.optJSONArray("tierHits") ?: JSONArray()
                    val totArr = so.optJSONArray("tierTotals") ?: JSONArray()
                    val hits = (0 until hitsArr.length()).map { hitsArr.optInt(it, 0) }
                    val tots = (0 until totArr.length()).map { totArr.optInt(it, 0) }
                    scans.add(
                        DesktopDpiScanEntry(
                            timestampMs = so.optLong("timestampMs", 0L),
                            scanKind = so.optString("scanKind", "manual"),
                            passed = so.optInt("passed", 0),
                            total = so.optInt("total", 0),
                            avgLatencyMs = so.optInt("avgLatencyMs", 9999),
                            speedMbps = if (so.has("speedMbps") && !so.isNull("speedMbps")) so.optDouble("speedMbps") else null,
                            tierHits = hits,
                            tierTotals = tots,
                            reachedPrimary = so.optBoolean("reachedPrimary", false)
                        )
                    )
                }
                recMap[key] = DesktopDpiHistoryRecord(
                    key = key,
                    engine = engine,
                    title = o.optString("title", ""),
                    subtitle = o.optString("subtitle", ""),
                    sni = o.optString("sni", ""),
                    resolvedArgs = o.optString("resolvedArgs", ""),
                    usesSni = o.optBoolean("usesSni", false),
                    zapretFileName = o.optString("zapretFileName", ""),
                    scans = scans.takeLast(MAX_SCANS_PER_STRATEGY),
                    consecutivePrimaryFails = o.optInt("consecutivePrimaryFails", 0),
                    blacklisted = o.optBoolean("blacklisted", false),
                    blacklistedAtMs = o.optLong("blacklistedAtMs", 0L),
                    blacklistReason = o.optString("blacklistReason", "")
                )
            }
            DesktopDpiHistoryData(
                records = recMap,
                lastAutoFullScanMs = root.optLong("lastAutoFullScanMs", 0L),
                lastNetworkFullScanMs = root.optLong("lastNetworkFullScanMs", 0L),
                lastTop20CheckMs = root.optLong("lastTop20CheckMs", 0L)
            )
        }.getOrDefault(DesktopDpiHistoryData())
    }

    @Synchronized
    fun save(data: DesktopDpiHistoryData) {
        runCatching {
            val root = JSONObject()
            root.put("lastAutoFullScanMs", data.lastAutoFullScanMs)
            root.put("lastNetworkFullScanMs", data.lastNetworkFullScanMs)
            root.put("lastTop20CheckMs", data.lastTop20CheckMs)
            val recArr = JSONArray()
            data.records.values.forEach { rec ->
                val o = JSONObject().apply {
                    put("key", rec.key)
                    put("engine", rec.engine.name)
                    put("title", rec.title)
                    put("subtitle", rec.subtitle)
                    put("sni", rec.sni)
                    put("resolvedArgs", rec.resolvedArgs)
                    put("usesSni", rec.usesSni)
                    put("zapretFileName", rec.zapretFileName)
                    put("consecutivePrimaryFails", rec.consecutivePrimaryFails)
                    put("blacklisted", rec.blacklisted)
                    put("blacklistedAtMs", rec.blacklistedAtMs)
                    put("blacklistReason", rec.blacklistReason)
                    val sArr = JSONArray()
                    rec.scans.takeLast(MAX_SCANS_PER_STRATEGY).forEach { s ->
                        sArr.put(JSONObject().apply {
                            put("timestampMs", s.timestampMs)
                            put("scanKind", s.scanKind)
                            put("passed", s.passed)
                            put("total", s.total)
                            put("avgLatencyMs", s.avgLatencyMs)
                            if (s.speedMbps != null) put("speedMbps", s.speedMbps)
                            put("tierHits", JSONArray(s.tierHits))
                            put("tierTotals", JSONArray(s.tierTotals))
                            put("reachedPrimary", s.reachedPrimary)
                        })
                    }
                    put("scans", sArr)
                }
                recArr.put(o)
            }
            root.put("records", recArr)
            historyFile.parentFile?.mkdirs()
            historyFile.writeText(root.toString(2), Charsets.UTF_8)
        }
    }

    @Synchronized
    fun updateWatchdogTimestamps(
        lastAutoFullScanMs: Long? = null,
        lastNetworkFullScanMs: Long? = null,
        lastTop20CheckMs: Long? = null
    ): DesktopDpiHistoryData {
        val cur = load()
        val next = cur.copy(
            lastAutoFullScanMs = lastAutoFullScanMs ?: cur.lastAutoFullScanMs,
            lastNetworkFullScanMs = lastNetworkFullScanMs ?: cur.lastNetworkFullScanMs,
            lastTop20CheckMs = lastTop20CheckMs ?: cur.lastTop20CheckMs
        )
        save(next)
        return next
    }

    @Synchronized
    fun setBlacklisted(key: String, blacklisted: Boolean, reason: String = ""): DesktopDpiHistoryData {
        val cur = load()
        val rec = cur.records[key] ?: return cur
        val updated = cur.records.toMutableMap()
        updated[key] = rec.copy(
            blacklisted = blacklisted,
            consecutivePrimaryFails = if (blacklisted) rec.consecutivePrimaryFails.coerceAtLeast(BLACKLIST_FAIL_STREAK) else 0,
            blacklistedAtMs = if (blacklisted) System.currentTimeMillis() else 0L,
            blacklistReason = if (blacklisted) reason.ifBlank { "Добавлена в ЧС вручную" } else ""
        )
        val next = cur.copy(records = updated)
        save(next)
        return next
    }

    /**
     * Записывает результаты сканирования в кольцевую историю (последние 3 скана),
     * обновляет счетчик провалов и ЧС (3 провала подряд по базовому достижимому приоритету).
     * Если ни одна стратегия в скане ничего не пробила — ЧС не пополняется (защита от обрыва интернета).
     */
    @Synchronized
    fun recordScan(
        results: List<DesktopUnifiedDpiResult>,
        priorityGroups: List<List<String>>,
        scanKind: DesktopDpiScanKind,
        countsForBlacklist: Boolean = true
    ): DesktopDpiHistoryData {
        if (results.isEmpty()) return load()
        val now = System.currentTimeMillis()
        val cur = load()
        val updated = cur.records.toMutableMap()
        val tierTotals = priorityGroups.map { it.size }

        // Определяем опорный приоритет: самый высокий тир, по которому хотя бы одна стратегия в этом скане дала > 0 хитов
        var evalTierIdx = -1
        for (ti in priorityGroups.indices) {
            if (results.any { it.targetHitsCount(priorityGroups[ti]) > 0 }) {
                evalTierIdx = ti
                break
            }
        }
        val anyStrategyPassedAnything = results.any { it.passed > 0 }
        val allowBlacklistUpdate = countsForBlacklist && anyStrategyPassedAnything

        for (r in results) {
            val hitsList = r.tierHitsList(priorityGroups)
            val reachedPrimary = when {
                evalTierIdx >= 0 -> (hitsList.getOrNull(evalTierIdx) ?: 0) > 0
                else -> r.passed > 0
            }
            val entry = DesktopDpiScanEntry(
                timestampMs = now,
                scanKind = scanKind.key,
                passed = r.passed,
                total = r.total,
                avgLatencyMs = r.priorityAvgLatencyMs(priorityGroups),
                speedMbps = r.speedMbps,
                tierHits = hitsList,
                tierTotals = tierTotals,
                reachedPrimary = reachedPrimary
            )
            val prev = updated[r.key]
            val newScans = ((prev?.scans ?: emptyList()) + entry).takeLast(MAX_SCANS_PER_STRATEGY)
            var failStreak = prev?.consecutivePrimaryFails ?: 0
            var isBlacklisted = prev?.blacklisted ?: false
            var blAt = prev?.blacklistedAtMs ?: 0L
            var blReason = prev?.blacklistReason ?: ""

            if (reachedPrimary) {
                failStreak = 0
                isBlacklisted = false
                blAt = 0L
                blReason = ""
            } else if (allowBlacklistUpdate) {
                failStreak += 1
                if (failStreak >= BLACKLIST_FAIL_STREAK && !isBlacklisted) {
                    isBlacklisted = true
                    blAt = now
                    val tierLabel = if (evalTierIdx >= 0) "приоритет №${evalTierIdx + 1}" else "базовые сайты"
                    blReason = "Не пробила $tierLabel $failStreak скана подряд"
                }
            }
            updated[r.key] = DesktopDpiHistoryRecord(
                key = r.key,
                engine = r.engine,
                title = r.title,
                subtitle = r.subtitle,
                sni = r.sni,
                resolvedArgs = r.resolvedArgs,
                usesSni = r.usesSni,
                zapretFileName = r.zapretStrategy?.fileName ?: (prev?.zapretFileName ?: ""),
                scans = newScans,
                consecutivePrimaryFails = failStreak,
                blacklisted = isBlacklisted,
                blacklistedAtMs = blAt,
                blacklistReason = blReason
            )
        }
        val next = cur.copy(records = updated)
        save(next)
        return next
    }

    fun compareHistoryRecords(
        a: DesktopDpiHistoryRecord,
        b: DesktopDpiHistoryRecord,
        priorityTierCount: Int
    ): Int {
        for (ti in 0 until priorityTierCount) {
            val ra = a.avgTierHitRatio(ti)
            val rb = b.avgTierHitRatio(ti)
            if (kotlin.math.abs(ra - rb) > 0.001) return rb.compareTo(ra)
        }
        // Speed > 35% beats Ping; otherwise lower Ping
        val sa = a.avgSpeedMbps()
        val sb = b.avgSpeedMbps()
        if (sa > 0.0 && sb > 0.0) {
            val maxS = maxOf(sa, sb)
            val minS = minOf(sa, sb)
            if ((maxS - minS) / maxS > 0.35) return sb.compareTo(sa)
        } else if ((sa > 0.0) != (sb > 0.0)) {
            return sb.compareTo(sa)
        }
        val la = a.avgLatencyMs()
        val lb = b.avgLatencyMs()
        if (la != lb) return la.compareTo(lb)
        return b.avgPassedRatio().compareTo(a.avgPassedRatio())
    }

    fun computeTop20(
        priorityGroups: List<List<String>>,
        engineFilter: DesktopDpiEngineType? = null
    ): List<DesktopDpiHistoryRecord> {
        val data = load()
        return data.records.values
            .filter { !it.blacklisted && it.scans.isNotEmpty() }
            .filter { engineFilter == null || it.engine == engineFilter }
            .sortedWith { a, b -> compareHistoryRecords(a, b, priorityGroups.size) }
            .take(TOP_BEST_LIMIT)
    }

    fun getTop20Keys(
        priorityGroups: List<List<String>>,
        engineFilter: DesktopDpiEngineType? = null
    ): Set<String> = computeTop20(priorityGroups, engineFilter).map { it.key }.toSet()

    fun getBlacklistedRecords(): List<DesktopDpiHistoryRecord> =
        load().records.values.filter { it.blacklisted }.sortedByDescending { it.blacklistedAtMs }

    fun getBlacklistedKeys(): Set<String> =
        load().records.values.filter { it.blacklisted }.map { it.key }.toSet()
}

object DesktopNetworkSignatureHelper {
    fun currentSignature(): String = runCatching {
        val parts = mutableListOf<String>()
        val ifaces = java.net.NetworkInterface.getNetworkInterfaces()
        while (ifaces != null && ifaces.hasMoreElements()) {
            val nif = ifaces.nextElement()
            if (!nif.isUp || nif.isLoopback || nif.isVirtual) continue
            val nLower = nif.name.lowercase(Locale.US)
            if (nLower.contains("tun") || nLower.contains("tap") || nLower.contains("wintun") || nLower.contains("mihomo")) continue
            val addrs = nif.inetAddresses
            while (addrs.hasMoreElements()) {
                val addr = addrs.nextElement()
                if (addr.isLoopbackAddress || addr.isLinkLocalAddress) continue
                val host = addr.hostAddress?.substringBefore('%') ?: continue
                parts.add("${nif.name}=$host")
            }
        }
        parts.sorted().joinToString("|")
    }.getOrDefault("")
}

data class DesktopRouteProbeMetrics(
    val domain: String,
    val ok: Boolean,
    val pingMs: Int,
    val speedMbps: Double
)

class DesktopByeDpiManager {
    companion object {
        const val DEFAULT_FAKE_SNI = "gosuslugi.ru"
        const val TEST_PARALLEL_WORKERS = 4
        private const val TEST_PORT_BASE = 11810

        val PINNED_RECOMMENDED_SNIS = listOf(
            "gosuslugi.ru",
            "ya.ru",
            "vk.com",
            "st.ozone.ru",
            "google.com"
        )

        val DEFAULT_SNIS = PINNED_RECOMMENDED_SNIS + listOf(
            "yandex.ru",
            "sberbank.ru",
            "mail.ru",
            "rutube.ru",
            "ok.ru",
            "rzd.ru",
            "wb.ru",
            "avito.ru",
            "dzen.ru",
            "2gis.ru",
            "hh.ru",
            "lenta.ru",
            "eh.vk.com",
            "www.google.com",
            "gstatic.com",
            "googleapis.com",
            "cloudflare.com",
            "one.one.one.one"
        )

        private val BASE_PRESETS = listOf(
            DesktopByeDpiPreset(
                title = "Сбалансированный (YouTube + соцсети)",
                args = "--split 1 --disorder 3 --oob 1 --tlsrec 3+h",
                description = "Split + Disorder + OOB + TLS Record (универсальный)"
            ),
            DesktopByeDpiPreset(
                title = "Быстрый TLS Record + Disorder",
                args = "--disorder 1 --tlsrec 1+s",
                description = "Минимальная задержка для домашнего интернета"
            ),
            DesktopByeDpiPreset(
                title = "Усиленный OOB + Split",
                args = "--split 2 --disorder 3 --oob 1 --tlsrec 1+s",
                description = "Усиленное разбиение SNI"
            ),
            DesktopByeDpiPreset(
                title = "Строгий DPI (Fake TTL + Disorder)",
                args = "-s1+s --tlsrec 1+s -At -f-1 --ttl 8 -n {sni}",
                description = "Подмена TTL=8 + Fake SNI + TLSRec для жёсткой фильтрации"
            ),
            DesktopByeDpiPreset(
                title = "Авто-подбор (torst fallback)",
                args = "--auto=torst --disorder 1 --tlsrec 1+s --oob 1",
                description = "Применяет обход только при RST или таймауте"
            ),
            DesktopByeDpiPreset(
                title = "ByeByeDPI #9 (Каскад Split + Disorder + OOB)",
                args = "-d1 -q2 -a1 -At,r,s,c -s5 -o1+s -d3+s -s6+s -d9+s -s12+s -d15+s -s20+s -d25+s -s30+s -d35+s -a1",
                description = "Рекомендуемая стратегия #L9 из romanvht/ByeByeDPI"
            )
        )

        // Полный набор стратегий из romanvht/ByeByeDPI (proxytest_strategies.list — паритет с Android)
        private val BYEBYEDPI_STRATEGIES: List<Pair<Int, String>> = listOf(
            1 to "-s3:5:2+sm -f-200 -Qr -a1 -At,r,s,c -d1 -s4+sm -s8+sm -d10:3:4+sm -a1 -At,r,s,c -o2 -f-30 -At,r,s,c -Mh -r6+s -s2:7:2+sm -s16:6:3+sm -f-250 -a1 -At,r,s,c -s3+sm -s6+sm -s7+sm -q30+sm -a1",
            2 to "-d1 -d3:5:3+s -r1+s -a1",
            3 to "-q2 -s4 -s3+s -r3+s -s5+s -s6+s -s7+s -s9+s -Mh,d,r -a1 -At,r,s,c -s2+s -r2+s -d4+s -d5+s -s6+s -s7+s -d8+s -a1",
            4 to "-o1 -a1 -At,r,s,c -s1 -s5+s -s10+s -s15+s -s20+s -r1+s -a1 -At,r,s,c -s1 -s5+s -s10+s -s15+s -s20+s -a1",
            5 to "-n {sni} -Qr -s1+sm -f-204 -a1 -At,r,s,c -d1 -s3+s -s5+s -a1 -At,r,s,c -o2 -f-43 -a1 -At,r,s,c -r6 -Mh -s1+s -s3+sm -a1",
            6 to "-n {sni} -Qr -f-205 -a1 -At,r,s,c -s1:3:2+sm -a1 -At,r,s,c -s5:8:2+sm -a1 -At,r,s,c -d3 -q7 -r6 -Mh -f-43 -a1",
            7 to "-d1+s -s50+s -a1 -At,r,s,c -f20 -r2+s -a1 -At,r,s,c -d2 -s1+s -s5+s -s10+s -s15+s -s25+s -s35+s -s50+s -s60+s -a1",
            8 to "-o1 -a1 -At,r,s,c -f-1 -a1 -At,r,s,c -d1+sm -a1 -At,r,s,c -n {sni} -Qr -f1 -d1+sm -s2+sm -S -a1",
            10 to "-f1+nm -t6 -a1 -At,r,s,c -s1+sm -a1 -At,r,s,c -s5+sm -a1 -At,r,s,c -d3 -q7 -r6 -Mh -a1",
            11 to "-d1 -s1+s -d3+s -s6+s -d9+s -s12+s -d15+s -s20+s -d25+s -s30+s -d35+s -a1",
            12 to "-d1 -s1+s -d2+s -s3+s -d6+s -s12+s -d14+s -s20+s -d24+s -s30+s -a1",
            13 to "-o1 -a1 -At,r,s,c -f-1 -a1 -At,r,s,c -o1 -a1 -At,r,s,c -r1+s -f-1 -t6 -a1",
            14 to "-d1 -s1+s -s3+s -s6+s -s9+s -s12+s -s15+s -s20+s -s30+s -a1",
            15 to "-d1 -d3+s -s5+s -d6+s -s7+s -d8+s -s10+s -a1 -t12 -At,r,s,c -r6",
            16 to "-q1 -f2 -q3+h -n {sni} -Qr -r1+s -t15 -a1",
            17 to "-n {sni} -o2 -d2:5:2+h -o50+s -f-4 -r2+s -a1",
            18 to "-f-1 -Qr -a1 -At,r,s,c -r1+s -d8+s -a1",
            19 to "-r-1+s -s3:7:2+sm -d16:3:1+sm -o20+sm -f300+s -f-1 -Qr -a1",
            20 to "-o2 -O4 -a1 -At,r,s,c -s5 -o1+s -r20+s -a1",
            21 to "-o1 -r-5+se -a1 -At,r,s,c -d1 -n {sni} -Qr -f-1 -a1",
            22 to "-f-1 -a1",
            23 to "-n {sni} -Qr -d2 -o3 -f6 -d11 -f9+hm -t7 -a1",
            24 to "-r5+s -s25+s -a1 -At,r,s,c -s50 -r5+s -s50+s -a1",
            25 to "-d1 -d3+s -s6+s -d9+s -s20+s -d25+s -s30+s -a1",
            26 to "-d9+s -q20+s -s25+s -t5 -a1 -At,r,s,c -r1+s -a1",
            27 to "-q1+s -o5+s -s14+s -s29+s -s30+s -f-1 -S -a1",
            28 to "-d1 -s1+s -o2+s -r1+s -e1 -m1 -f-1 -t2 -a1",
            29 to "-d1 -o2 -a1 -At,r,s,c -o1 -a1 -At,r,s,c -f-1 -r1+s -a1",
            30 to "-d1 -s4 -d8 -s1+s -d5+s -s10+s -d20+s -a1",
            31 to "-f-1 -n {sni} -Qr -r6 -t4 -a1",
            32 to "-d5+sm -t4 -a1",
            33 to "-o1 -a1 -At,r,s,c -q1 -a1 -At,r,s,c -f-1 -r1+s -a1",
            34 to "-q1 -a1 -At,r,s,c -o1 -a1 -At,r,s,c -f-1 -r1+s -a1",
            35 to "-s4+s -r9+s -a1",
            36 to "-o1 -r1+s -s1+s -d3+s -a1",
            37 to "-q1+s -o5+s -s29+s -f-1 -S -a1",
            38 to "-n {sni} -Qr -m2 -f-1 -a1",
            39 to "-d1 -s1+s -r1+s -f-1 -t8 -a1",
            40 to "-o1 -a1 -At,r,s,c -f1+nm -t6 -a1",
            41 to "-n {sni} -Qr -f-1 -r1+s -a1",
            42 to "-n {sni} -Qr -d1 -f-1 -a1",
            43 to "-s1 -d3+s -a1 -At,r,s,c -r1+s -a1",
            44 to "-f-1 -t8 -n {sni} -a1",
            46 to "-f64+se -n {sni} -t5 -a1",
            47 to "-o1 -a1 -At,r,s,c -d1 -a1",
            48 to "-d1+s -r6 -a1",
            49 to "-r8 -o2 -s7 -q4+s -a1",
            50 to "-o1 -f-1 -r-5+se -a1",
            51 to "-o2 -d6+s -q5+hm -a1",
            52 to "-s5+s -s35+s -m3 -a1",
            53 to "-f-1+sm -t7 -m2 -a1",
            54 to "-o1 -r-5+se -a1",
            55 to "-o1+s -d3+s -a1",
            56 to "-o1 -s4 -s6 -a1",
            57 to "-q1 -r25+s -a1",
            58 to "-d1 -s3+s -a1",
            59 to "-o3 -d7 -a1",
            60 to "-d7 -a1"
        )

        val BUILTIN_PRESETS: List<DesktopByeDpiPreset> = BASE_PRESETS + BYEBYEDPI_STRATEGIES.map { (lineNum, rawStrategy) ->
            val hasSni = rawStrategy.contains("{sni}")
            DesktopByeDpiPreset(
                title = "ByeByeDPI #$lineNum",
                args = rawStrategy,
                description = if (hasSni) "Стратегия #$lineNum из ByeByeDPI (поддержка Fake SNI)" else "Стратегия #$lineNum из romanvht/ByeByeDPI"
            )
        }

        fun usesFakeSni(rawArgs: String): Boolean {
            val trimmed = rawArgs.trim()
            if (trimmed.contains("{sni}")) return true
            return Regex("(^|\\s)(?:-n|--fake-sni)\\s+([^\\s]+)").containsMatchIn(trimmed)
        }

        fun normalizeStrategyTemplate(args: String): String {
            val dashNRegex = Regex("(^|\\s)(?:-n|--fake-sni)\\s+([^\\s]+)")
            return dashNRegex.replace(args.trim().replace(Regex("\\s+"), " ")) { m ->
                "${m.groupValues[1]}-n {sni}"
            }
        }

        fun applySniToArgs(rawArgs: String, sni: String, injectIfMissing: Boolean = false): String {
            val cleanSni = sni.trim().ifEmpty { DEFAULT_FAKE_SNI }
            val trimmed = rawArgs.trim()
            if (trimmed.contains("{sni}")) {
                return trimmed.replace("{sni}", cleanSni)
            }
            val dashNRegex = Regex("(^|\\s)(-n|--fake-sni)\\s+([^\\s]+)")
            if (dashNRegex.containsMatchIn(trimmed)) {
                return dashNRegex.replace(trimmed) { m ->
                    "${m.groupValues[1]}${m.groupValues[2]} $cleanSni"
                }
            }
            return if (injectIfMissing) {
                when {
                    trimmed.isEmpty() -> "-n $cleanSni -Qr -f-1 --ttl 8 -a1"
                    Regex("(^|\\s)-f").containsMatchIn(trimmed) -> "-n $cleanSni $trimmed"
                    else -> "-n $cleanSni -Qr -f-1 $trimmed"
                }
            } else {
                trimmed
            }
        }

        fun ensureTtlGuard(rawArgs: String): String {
            val hasFake = Regex("(^|\\s)-f").containsMatchIn(rawArgs)
            val hasFooling = Regex("(^|\\s)(--ttl|-t\\d*|-Qr|-S|--md5sig|--fake-seq|--auto-ttl)(\\s|=|$)").containsMatchIn(rawArgs)
            return if (hasFake && !hasFooling) {
                if (rawArgs.trimEnd().endsWith("-a1")) {
                    rawArgs.trimEnd().removeSuffix("-a1").trimEnd() + " --ttl 8 -a1"
                } else {
                    "$rawArgs --ttl 8"
                }
            } else {
                rawArgs
            }
        }

        fun syncPresetsFromGithub(): Result<List<DesktopByeDpiPreset>> = runCatching {
            val urls = listOf(
                "https://raw.githubusercontent.com/romanvht/ByeByeDPI/master/app/src/main/assets/proxytest_strategies.list",
                "https://raw.githubusercontent.com/romanvht/ByeByeDPI/main/app/src/main/assets/proxytest_strategies.list"
            )
            var text: String? = null
            var lastErr = "нет ответа"
            for (u in urls) {
                runCatching {
                    val conn = (URL(u).openConnection() as HttpURLConnection).apply {
                        connectTimeout = 7000
                        readTimeout = 9000
                        setRequestProperty("User-Agent", "mwExtendedRoutes-Desktop")
                    }
                    if (conn.responseCode in 200..299) {
                        text = conn.inputStream.bufferedReader(Charsets.UTF_8).readText()
                    } else {
                        lastErr = "HTTP ${conn.responseCode}"
                    }
                    conn.disconnect()
                }.onFailure { lastErr = it.message ?: "ошибка сети" }
                if (!text.isNullOrBlank()) break
            }
            val raw = text ?: error("Не удалось загрузить proxytest_strategies.list: $lastErr")
            val builtinTemplates = BUILTIN_PRESETS.map { normalizeStrategyTemplate(it.args) }.toSet()
            val out = mutableListOf<DesktopByeDpiPreset>()
            raw.lineSequence().forEachIndexed { idx, line ->
                val clean = line.trim()
                if (clean.isEmpty() || clean.startsWith("#")) return@forEachIndexed
                val normalized = normalizeStrategyTemplate(clean)
                if (normalized !in builtinTemplates) {
                    out.add(
                        DesktopByeDpiPreset(
                            title = "GitHub #${idx + 1}",
                            args = normalized,
                            description = "Синхронизировано из romanvht/ByeByeDPI"
                        )
                    )
                }
            }
            out
        }

        fun normalizeRuleDomain(raw: String): String {
            var s = raw.trim().lowercase(Locale.US)
                .removePrefix("https://")
                .removePrefix("http://")
                .substringBefore("/")
                .substringBefore("?")
                .substringBefore("#")
                .substringBefore(":")
                .trimEnd('.')
            if (s.startsWith("www.") && s.count { it == '.' } >= 2) {
                s = s.removePrefix("www.")
            }
            return s
        }

        fun probeDomainRouteMetrics(
            rawDomain: String,
            proxy: Proxy,
            timeoutMs: Int = 2800
        ): DesktopRouteProbeMetrics {
            val domain = normalizeRuleDomain(rawDomain)
            if (domain.isEmpty()) return DesktopRouteProbeMetrics(domain, false, 9999, 0.0)
            val initialUrl = when (domain) {
                "googlevideo.com" -> "https://redirector.googlevideo.com/generate_204"
                "i.ytimg.com" -> "https://i.ytimg.com/generate_204"
                else -> "https://$domain/"
            }
            var currentUrl = initialUrl
            var lastOk = false
            var lastPing = 9999
            var lastSpeed = 0.0

            for (hop in 0..1) {
                var conn: HttpURLConnection? = null
                try {
                    val t0 = System.currentTimeMillis()
                    conn = (URL(currentUrl).openConnection(proxy) as HttpURLConnection).apply {
                        requestMethod = "GET"
                        connectTimeout = timeoutMs
                        readTimeout = timeoutMs
                        instanceFollowRedirects = false
                        useCaches = false
                        setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36")
                        setRequestProperty("Accept-Encoding", "identity")
                        setRequestProperty("Connection", "close")
                    }
                    val code = conn.responseCode
                    val tHeaders = System.currentTimeMillis()
                    val pingMs = (tHeaders - t0).toInt().coerceAtLeast(1)
                    if (code in 300..399 && hop == 0) {
                        val loc = conn.getHeaderField("Location").orEmpty().trim()
                        val nextUrl = runCatching { URL(URL(currentUrl), loc).toString() }.getOrNull()
                        val nextHost = runCatching { URI(nextUrl ?: "").host?.lowercase(Locale.US).orEmpty() }.getOrDefault("")
                        if (!nextUrl.isNullOrBlank() && (nextHost == domain || nextHost.endsWith(".$domain"))) {
                            lastOk = true
                            lastPing = pingMs
                            currentUrl = nextUrl
                            continue
                        }
                    }
                    val ok = code in 200..499
                    var speedMbps = 0.0
                    if (ok) {
                        val maxBytes = 512 * 1024
                        val maxReadWindowMs = 1800L
                        val buf = ByteArray(16 * 1024)
                        var totalBytes = 0L
                        val readStart = System.currentTimeMillis()
                        runCatching {
                            val stream = if (code in 200..399) conn.inputStream else conn.errorStream
                            stream?.use { inp ->
                                while (totalBytes < maxBytes) {
                                    if (System.currentTimeMillis() - readStart >= maxReadWindowMs) break
                                    val n = inp.read(buf)
                                    if (n <= 0) break
                                    totalBytes += n
                                }
                            }
                        }
                        val readMs = (System.currentTimeMillis() - readStart).coerceAtLeast(1L)
                        if (totalBytes >= 16_384L) {
                            speedMbps = (totalBytes.toDouble() * 8.0) / (readMs.toDouble() * 1000.0)
                        }
                    }
                    lastOk = ok
                    lastPing = if (ok) pingMs else 9999
                    lastSpeed = speedMbps
                    break
                } catch (_: Throwable) {
                    if (hop == 0) {
                        lastOk = false
                        lastPing = 9999
                        lastSpeed = 0.0
                    }
                    break
                } finally {
                    runCatching { conn?.disconnect() }
                }
            }
            return DesktopRouteProbeMetrics(domain, lastOk, lastPing, lastSpeed)
        }

        /**
         * Сравнение маршрута по текущим rules пользователя и маршрута через DPI-стратегию:
         * - если rules не открывают сайт, а DPI открывает -> побеждает DPI;
         * - если оба открывают и измерена скорость с разрывом > 35% -> побеждает более быстрый по скорости;
         * - иначе (разрыв <= 35% или скорость не измеряется) -> побеждает меньший пинг.
         */
        fun shouldDpiWinOverCurrentRule(
            cur: DesktopRouteProbeMetrics,
            dpi: DesktopRouteProbeMetrics
        ): Pair<Boolean, String> {
            if (!dpi.ok) return false to "DPI недоступен на проверке"
            if (!cur.ok) {
                return true to "по rules недоступен, через DPI OK (${dpi.pingMs}мс)"
            }
            if (dpi.speedMbps > 0.0 && cur.speedMbps > 0.0) {
                val maxS = maxOf(dpi.speedMbps, cur.speedMbps)
                val minS = minOf(dpi.speedMbps, cur.speedMbps)
                if ((maxS - minS) / maxS > 0.35) {
                    val dpiFaster = dpi.speedMbps > cur.speedMbps
                    val pct = (((maxS - minS) / minS) * 100.0).toInt().coerceAtLeast(36)
                    val dpiStr = String.format(Locale.US, "%.1f", dpi.speedMbps)
                    val curStr = String.format(Locale.US, "%.1f", cur.speedMbps)
                    return if (dpiFaster) {
                        true to "DPI быстрее по скорости (+$pct%: $dpiStr vs $curStr Mbps)"
                    } else {
                        false to "rules быстрее по скорости (+$pct%: $curStr vs $dpiStr Mbps)"
                    }
                }
            }
            val dpiBetterPing = dpi.pingMs in 1..9998 && (cur.pingMs !in 1..9998 || dpi.pingMs < cur.pingMs)
            return if (dpiBetterPing) {
                true to "DPI быстрее по пингу (${dpi.pingMs}мс vs ${cur.pingMs}мс)"
            } else {
                false to "rules оптимальны по пингу (${cur.pingMs}мс vs ${dpi.pingMs}мс)"
            }
        }
    }

    private var proc: Process? = null
    private var activeSignature: String = ""
    private val pidFile: File get() = File(DesktopDirs.dataDir, "ciadpi.pid")
    @Volatile var isRunning: Boolean = false
        private set
    @Volatile var statusText: String = "Остановлен"
        private set

    private fun killStaleCiadpi(onLog: (String, String) -> Unit = { _, _ -> }) {
        val ownPid = proc?.pid()
        runCatching {
            if (pidFile.exists()) {
                val oldPid = pidFile.readText(Charsets.UTF_8).trim().toLongOrNull()
                if (oldPid != null && oldPid != ownPid) {
                    ProcessHandle.of(oldPid).ifPresent { ph ->
                        if (ph.info().command().orElse("").lowercase().contains("ciadpi")) {
                            ph.destroy()
                            Thread.sleep(100)
                            if (ph.isAlive) ph.destroyForcibly()
                        }
                    }
                }
                pidFile.delete()
            }
            ProcessHandle.allProcesses().forEach { ph ->
                if (ph.pid() == ownPid || !ph.isAlive) return@forEach
                val base = ph.info().command().orElse("")
                    .substringAfterLast('\\').substringAfterLast('/').lowercase().removeSuffix(".exe")
                if (base == "ciadpi") {
                    onLog("WARN", "ByeDPI: остановка конфликтующего процесса ciadpi (PID ${ph.pid()})")
                    ph.destroy()
                    Thread.sleep(80)
                    if (ph.isAlive) ph.destroyForcibly()
                }
            }
        }
    }

    @Synchronized
    fun start(settings: DesktopSettings, onLog: (String, String) -> Unit): Boolean {
        if (!settings.byeDpiEnabled || settings.isZapretActiveStrategy) {
            stop()
            statusText = if (settings.byeDpiEnabled && settings.isZapretActiveStrategy) {
                "Неактивен (работает Zapret)"
            } else {
                "Отключён"
            }
            return false
        }
        val rawArgs = ensureTtlGuard(applySniToArgs(settings.byeDpiArgs, settings.byeDpiSni, injectIfMissing = false))
        val sig = "${settings.byeDpiPort}|$rawArgs"
        if (isProcessAlive() && activeSignature == sig) {
            return true
        }
        stop()
        killStaleCiadpi(onLog)
        val bin = DesktopDirs.resolveBin("ciadpi")
        if (!bin.exists()) {
            statusText = "ciadpi не найден"
            onLog("WARN", "ByeDPI: бинарник не найден (${bin.absolutePath})")
            return false
        }
        if (!DesktopPlatform.isWindows) bin.setExecutable(true)
        val tokens = rawArgs.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        return try {
            val cmd = listOf(bin.absolutePath, "-i", "127.0.0.1", "-p", settings.byeDpiPort.toString()) + tokens
            val p = ProcessBuilder(cmd).redirectErrorStream(true).start()
            var portReady = false
            for (step in 0 until 30) {
                if (!p.isAlive) break
                portReady = runCatching {
                    java.net.Socket().use { s ->
                        s.connect(InetSocketAddress("127.0.0.1", settings.byeDpiPort), 120)
                        true
                    }
                }.getOrDefault(false)
                if (portReady) break
                Thread.sleep(50)
            }
            if (!p.isAlive) {
                val errOut = runCatching { p.inputStream.bufferedReader().readText().take(260) }.getOrDefault("")
                statusText = "Ошибка запуска ciadpi"
                onLog("ERROR", "ByeDPI завершился сразу: $errOut")
                return false
            }
            runCatching { pidFile.writeText(p.pid().toString(), Charsets.UTF_8) }
            Thread {
                runCatching { p.inputStream.use { inp -> val buf = ByteArray(4096); while (inp.read(buf) >= 0) {} } }
            }.apply { isDaemon = true; name = "ciadpi-stdout-drain" }.start()
            proc = p
            activeSignature = sig
            isRunning = true
            statusText = "Активен :${settings.byeDpiPort} (SNI: ${settings.byeDpiSni})"
            val readyNote = if (portReady) "" else " [ожидание порта]"
            onLog("INFO", "ByeDPI запущен на 127.0.0.1:${settings.byeDpiPort} (SNI: ${settings.byeDpiSni})$readyNote")
            true
        } catch (t: Throwable) {
            statusText = "Ошибка: ${t.message}"
            onLog("ERROR", "ByeDPI сбой запуска: $statusText")
            false
        }
    }

    fun isProcessAlive(): Boolean {
        val p = proc
        val alive = p != null && p.isAlive
        if (!alive && isRunning) {
            proc = null
            activeSignature = ""
            isRunning = false
            statusText = "Остановлен"
        }
        return alive
    }

    @Synchronized
    fun stop() {
        val p = proc
        proc = null
        activeSignature = ""
        isRunning = false
        if (p != null) {
            runCatching { p.destroy() }
            runCatching { if (p.isAlive) p.destroyForcibly() }
        }
        // Гарантированно вычищаем зависшие/осиротевшие ciadpi.exe на Windows, чтобы ByeDPI не оставался висеть в фоне
        killStaleCiadpi()
        runCatching { pidFile.delete() }
        statusText = "Остановлен"
    }

    fun probeSitesDetailed(sites: List<String>, proxy: Proxy, timeoutMs: Int, cancelFlag: AtomicBoolean? = null): List<DesktopByeDpiSiteCheck> {
        val pool = Executors.newFixedThreadPool(minOf(8, sites.size.coerceAtLeast(1)))
        return try {
            val futures = sites.map { rawSite ->
                val url = ZapretManager.normalizeTestUrl(rawSite)
                val label = ZapretManager.displaySiteName(rawSite)
                pool.submit<DesktopByeDpiSiteCheck> {
                    if (cancelFlag?.get() == true) return@submit DesktopByeDpiSiteCheck(label, false, 9999)
                    val t0 = System.currentTimeMillis()
                    runCatching {
                        val c = (URL(url).openConnection(proxy) as HttpURLConnection).apply {
                            requestMethod = "HEAD"
                            connectTimeout = timeoutMs
                            readTimeout = timeoutMs
                            instanceFollowRedirects = false
                            setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36")
                        }
                        val ok = c.responseCode in 200..499
                        c.disconnect()
                        val ms = (System.currentTimeMillis() - t0).toInt().coerceAtLeast(1)
                        DesktopByeDpiSiteCheck(label, ok, if (ok) ms else 9999)
                    }.getOrDefault(DesktopByeDpiSiteCheck(label, false, 9999))
                }
            }
            futures.map { f ->
                runCatching { f.get((timeoutMs + 1600).toLong(), TimeUnit.MILLISECONDS) }
                    .getOrDefault(DesktopByeDpiSiteCheck("timeout", false, 9999))
            }
        } finally {
            pool.shutdownNow()
        }
    }

    private val speedPortSeq = AtomicInteger(0)

    private fun waitForLocalPort(port: Int, proc: Process, maxWaitMs: Long = 750L): Boolean {
        val deadline = System.currentTimeMillis() + maxWaitMs
        while (System.currentTimeMillis() < deadline) {
            if (!proc.isAlive) return false
            val ok = runCatching {
                java.net.Socket().use { s ->
                    s.connect(InetSocketAddress("127.0.0.1", port), 90)
                    true
                }
            }.getOrDefault(false)
            if (ok) return true
            Thread.sleep(35)
        }
        return false
    }

    private fun measureSpeedViaProxy(proxy: Proxy, cancelFlag: AtomicBoolean? = null): Double {
        return ZapretManager.measureResilientSpeedMbps(proxy, cancelFlag)
    }

    fun testSingleStrategySpeed(
        rawArgs: String,
        sni: String,
        cancelFlag: AtomicBoolean = AtomicBoolean(false)
    ): Double {
        val bin = DesktopDirs.resolveBin("ciadpi")
        if (!bin.exists()) return 0.0
        if (!DesktopPlatform.isWindows) bin.setExecutable(true)
        val testPort = TEST_PORT_BASE + 10 + (speedPortSeq.getAndIncrement() and 0x7)
        val resolved = ensureTtlGuard(applySniToArgs(rawArgs, sni, injectIfMissing = false))
        val tokens = resolved.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        val p = runCatching {
            ProcessBuilder(listOf(bin.absolutePath, "-i", "127.0.0.1", "-p", testPort.toString()) + tokens)
                .redirectErrorStream(true).start()
        }.getOrNull() ?: return 0.0
        return try {
            Thread { runCatching { p.inputStream.use { inp -> val b = ByteArray(2048); while (inp.read(b) >= 0) {} } } }.apply { isDaemon = true }.start()
            val ready = waitForLocalPort(testPort, p, maxWaitMs = 750L)
            if (!ready || !p.isAlive || cancelFlag.get()) return 0.0
            val proxy = Proxy(Proxy.Type.SOCKS, InetSocketAddress("127.0.0.1", testPort))
            measureSpeedViaProxy(proxy, cancelFlag)
        } finally {
            runCatching {
                p.destroy()
                if (!p.waitFor(120, TimeUnit.MILLISECONDS)) {
                    p.destroyForcibly()
                    p.waitFor(80, TimeUnit.MILLISECONDS)
                }
            }
        }
    }

    fun testSingleStrategySpeedAndPing(
        rawArgs: String,
        sni: String,
        sites: List<String> = ZapretManager.DEFAULT_TEST_SITES,
        cancelFlag: AtomicBoolean = AtomicBoolean(false)
    ): DesktopSingleSpeedAndPingResult {
        val activeSites = sites.ifEmpty { ZapretManager.DEFAULT_TEST_SITES }
        val failedChecks = activeSites.map { DesktopByeDpiSiteCheck(ZapretManager.displaySiteName(it), false, 9999) }
        val bin = DesktopDirs.resolveBin("ciadpi")
        if (!bin.exists()) return DesktopSingleSpeedAndPingResult(0.0, 0, activeSites.size, 9999, failedChecks)
        if (!DesktopPlatform.isWindows) bin.setExecutable(true)
        val testPort = TEST_PORT_BASE + 10 + (speedPortSeq.getAndIncrement() and 0x7)
        val resolved = ensureTtlGuard(applySniToArgs(rawArgs, sni, injectIfMissing = false))
        val tokens = resolved.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        val p = runCatching {
            ProcessBuilder(listOf(bin.absolutePath, "-i", "127.0.0.1", "-p", testPort.toString()) + tokens)
                .redirectErrorStream(true).start()
        }.getOrNull() ?: return DesktopSingleSpeedAndPingResult(0.0, 0, activeSites.size, 9999, failedChecks)
        return try {
            Thread { runCatching { p.inputStream.use { inp -> val b = ByteArray(2048); while (inp.read(b) >= 0) {} } } }.apply { isDaemon = true }.start()
            val ready = waitForLocalPort(testPort, p, maxWaitMs = 750L)
            if (!ready || !p.isAlive || cancelFlag.get()) {
                return DesktopSingleSpeedAndPingResult(0.0, 0, activeSites.size, 9999, failedChecks)
            }
            val proxy = Proxy(Proxy.Type.SOCKS, InetSocketAddress("127.0.0.1", testPort))
            val siteChecks = probeSitesDetailed(activeSites, proxy, 3600, cancelFlag)
            val passed = siteChecks.count { it.ok }
            val avgMs = siteChecks.filter { it.ok }.map { it.latencyMs }.average().takeIf { !it.isNaN() }?.toInt() ?: 9999
            val spd = if (cancelFlag.get()) 0.0 else measureSpeedViaProxy(proxy, cancelFlag)
            DesktopSingleSpeedAndPingResult(spd, passed, activeSites.size, avgMs, siteChecks)
        } finally {
            runCatching {
                p.destroy()
                if (!p.waitFor(120, TimeUnit.MILLISECONDS)) {
                    p.destroyForcibly()
                    p.waitFor(80, TimeUnit.MILLISECONDS)
                }
            }
        }
    }

    fun testSnis(
        currentArgs: String,
        snis: List<String>,
        sites: List<String> = ZapretManager.DEFAULT_TEST_SITES,
        cancelFlag: AtomicBoolean = AtomicBoolean(false),
        onProgress: (String) -> Unit
    ): Map<String, Int> {
        val bin = DesktopDirs.resolveBin("ciadpi")
        if (!bin.exists()) return emptyMap()
        if (!DesktopPlatform.isWindows) bin.setExecutable(true)
        val activeSites = sites.ifEmpty { ZapretManager.DEFAULT_TEST_SITES }
        val scores = linkedMapOf<String, Int>()
        val lock = Any()
        val queue = ConcurrentLinkedQueue<String>(snis)
        val done = AtomicInteger(0)
        val workers = minOf(TEST_PARALLEL_WORKERS, snis.size.coerceAtLeast(1))
        val threads = (0 until workers).map { wi ->
            val port = TEST_PORT_BASE + wi
            Thread({
                while (!cancelFlag.get()) {
                    val sni = queue.poll() ?: break
                    val resolved = ensureTtlGuard(applySniToArgs(currentArgs, sni, injectIfMissing = true))
                    val tokens = resolved.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
                    val p = runCatching {
                        ProcessBuilder(listOf(bin.absolutePath, "-i", "127.0.0.1", "-p", port.toString()) + tokens)
                            .redirectErrorStream(true).start()
                    }.getOrNull()
                    if (p != null) {
                        Thread { runCatching { p.inputStream.use { inp -> val b = ByteArray(2048); while (inp.read(b) >= 0) {} } } }.apply { isDaemon = true }.start()
                        Thread.sleep(180)
                        val proxy = Proxy(Proxy.Type.SOCKS, InetSocketAddress("127.0.0.1", port))
                        val checks = probeSitesDetailed(activeSites, proxy, 3000, cancelFlag)
                        runCatching { p.destroyForcibly() }
                        val passed = checks.count { it.ok }
                        synchronized(lock) { scores[sni] = passed }
                        val c = done.incrementAndGet()
                        onProgress("Тест Fake SNI $c/${snis.size}: $sni → $passed/${activeSites.size}")
                    }
                }
            }, "desktop-sni-test-$wi").apply { isDaemon = true; start() }
        }
        threads.forEach { runCatching { it.join() } }
        return scores
    }

    /**
     * Полноценный параллельный тестер ByeDPI (паритет с Android):
     * 4 потока ciadpi, выбор охвата стратегий и SNI, отмена на ходу, живые результаты и этап замера скорости Топ-N.
     */
    fun runParallelTester(
        presets: List<DesktopByeDpiPreset>,
        snis: List<String>,
        fallbackSni: String,
        sites: List<String>,
        speedTopCount: Int, // -1 = выкл, 0 = все, 3/5/10 = топ-N
        cancelFlag: AtomicBoolean,
        onUpdate: (done: Int, total: Int, status: String, results: List<DesktopByeDpiTestResult>, sniScores: Map<String, Int>) -> Unit
    ): List<DesktopByeDpiTestResult> {
        val bin = DesktopDirs.resolveBin("ciadpi")
        if (!bin.exists()) {
            onUpdate(0, 0, "ciadpi не найден", emptyList(), emptyMap())
            return emptyList()
        }
        if (!DesktopPlatform.isWindows) bin.setExecutable(true)
        val activeSites = sites.ifEmpty { ZapretManager.DEFAULT_TEST_SITES }
        val effectiveSnis = snis.distinct().ifEmpty { listOf(fallbackSni.ifBlank { DEFAULT_FAKE_SNI }) }

        data class PlanItem(val preset: DesktopByeDpiPreset, val sni: String, val usesSni: Boolean)
        val plan = buildList {
            for (p in presets) {
                val uSni = usesFakeSni(p.args)
                if (uSni) {
                    for (s in effectiveSnis) add(PlanItem(p, s, true))
                } else {
                    add(PlanItem(p, fallbackSni.ifBlank { DEFAULT_FAKE_SNI }, false))
                }
            }
        }
        if (plan.isEmpty()) return emptyList()

        val resultComp = compareByDescending<DesktopByeDpiTestResult> { it.passed }
            .thenByDescending { it.speedMbps ?: -1.0 }
            .thenBy { it.avgLatencyMs }

        val collected = mutableListOf<DesktopByeDpiTestResult>()
        val sniPassAcc = linkedMapOf<String, MutableList<Int>>()
        val lock = Any()
        val queue = ConcurrentLinkedQueue<PlanItem>(plan)
        val done = AtomicInteger(0)
        val total = plan.size
        val workers = minOf(TEST_PARALLEL_WORKERS, total.coerceAtLeast(1))

        onUpdate(0, total, "Этап 1/2 · Проверка $total тестов в $workers потока (${activeSites.size} сайтов)...", emptyList(), emptyMap())

        val threads = (0 until workers).map { wi ->
            val port = TEST_PORT_BASE + wi
            Thread({
                while (!cancelFlag.get()) {
                    val item = queue.poll() ?: break
                    val resolved = ensureTtlGuard(applySniToArgs(item.preset.args, item.sni, injectIfMissing = false))
                    val tokens = resolved.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
                    val p = runCatching {
                        ProcessBuilder(listOf(bin.absolutePath, "-i", "127.0.0.1", "-p", port.toString()) + tokens)
                            .redirectErrorStream(true).start()
                    }.getOrNull()
                    val res = if (p != null) {
                        Thread { runCatching { p.inputStream.use { inp -> val b = ByteArray(2048); while (inp.read(b) >= 0) {} } } }.apply { isDaemon = true }.start()
                        Thread.sleep(180)
                        val proxy = Proxy(Proxy.Type.SOCKS, InetSocketAddress("127.0.0.1", port))
                        val checks = if (p.isAlive && !cancelFlag.get()) probeSitesDetailed(activeSites, proxy, 3000, cancelFlag) else emptyList()
                        runCatching { p.destroyForcibly() }
                        val passed = checks.count { it.ok }
                        val avgMs = checks.filter { it.ok }.map { it.latencyMs }.average().takeIf { !it.isNaN() }?.toInt() ?: 9999
                        DesktopByeDpiTestResult(
                            preset = item.preset,
                            sni = if (item.usesSni) item.sni else "",
                            resolvedArgs = resolved,
                            usesSni = item.usesSni,
                            passed = passed,
                            total = activeSites.size,
                            avgLatencyMs = avgMs,
                            siteChecks = checks
                        )
                    } else {
                        DesktopByeDpiTestResult(item.preset, if (item.usesSni) item.sni else "", resolved, item.usesSni, 0, activeSites.size)
                    }
                    if (cancelFlag.get()) break
                    val d = done.incrementAndGet()
                    val (sortedSnap, sniMapSnap) = synchronized(lock) {
                        collected.add(res)
                        if (item.usesSni && item.sni.isNotBlank()) {
                            sniPassAcc.getOrPut(item.sni) { mutableListOf() }.add(res.passed)
                        }
                        val sniBest = sniPassAcc.mapValues { (_, list) -> list.maxOrNull() ?: 0 }
                        collected.sortedWith(resultComp) to sniBest
                    }
                    val sniTag = if (item.usesSni) " · ${item.sni}" else ""
                    onUpdate(d, total, "Этап 1/2 [$d/$total] ${item.preset.title}$sniTag → ${res.passed}/${res.total} (${res.avgLatencyMs}ms)", sortedSnap, sniMapSnap)
                }
            }, "desktop-byedpi-worker-$wi").apply { isDaemon = true; start() }
        }
        threads.forEach { runCatching { it.join() } }

        val ranked = synchronized(lock) { collected.sortedWith(resultComp) }
        val finalSniMap = synchronized(lock) { sniPassAcc.mapValues { (_, list) -> list.maxOrNull() ?: 0 } }
        if (cancelFlag.get() || speedTopCount < 0) return ranked

        val working = ranked.filter { it.passed > 0 }
        val speedTargets = if (speedTopCount == 0) working else working.take(speedTopCount)
        if (speedTargets.isEmpty()) return ranked

        val speedMap = mutableMapOf<String, Double>()
        for ((idx, target) in speedTargets.withIndex()) {
            if (cancelFlag.get()) break
            val key = target.preset.title + "|" + target.sni + "|" + target.resolvedArgs
            val sniTag = if (target.usesSni && target.sni.isNotBlank()) " · ${target.sni}" else ""
            onUpdate(idx, speedTargets.size, "Этап 2/2 · Скорость [${idx + 1}/${speedTargets.size}]: ${target.preset.title}$sniTag...", ranked.map { r ->
                val k = r.preset.title + "|" + r.sni + "|" + r.resolvedArgs
                speedMap[k]?.let { r.copy(speedMbps = it) } ?: r
            }.sortedWith(resultComp), finalSniMap)

            val mbps = testSingleStrategySpeed(target.resolvedArgs, target.sni.ifBlank { fallbackSni }, cancelFlag)
            if (cancelFlag.get()) break
            speedMap[key] = mbps
            val updated = ranked.map { r ->
                val k = r.preset.title + "|" + r.sni + "|" + r.resolvedArgs
                speedMap[k]?.let { r.copy(speedMbps = it) } ?: r
            }.sortedWith(resultComp)
            onUpdate(idx + 1, speedTargets.size, "Этап 2/2 [${idx + 1}/${speedTargets.size}] ${target.preset.title}$sniTag → ${String.format(Locale.US, "%.1f Mbps", mbps)}", updated, finalSniMap)
        }

        return ranked.map { r ->
            val k = r.preset.title + "|" + r.sni + "|" + r.resolvedArgs
            speedMap[k]?.let { r.copy(speedMbps = it) } ?: r
        }.sortedWith(resultComp)
    }

    /**
     * Единый тестер стратегий ByeDPI + Zapret:
     * - Тестирует ByeDPI (в 4 параллельных потока ciadpi) и/или Zapret (с ускоренным запуском без лишних вызовов sc.exe);
     * - Записывает детальную статистику по каждому сайту (siteChecks) и для ByeDPI, и для Zapret;
     * - На этапе замера скорости гарантированно проверяет скорость как у лучших Топ-N стратегий ByeDPI,
     *   так и у лучших Топ-N стратегий Zapret (даже если один из движков занял весь общий топ по числу сайтов/пингу).
     */
    fun compareSmartUnifiedResults(
        a: DesktopUnifiedDpiResult,
        b: DesktopUnifiedDpiResult,
        priorityGroups: List<List<String>>
    ): Int {
        // 1. Вариант А по приоритетным группам: строго сравниваем Тир 1, затем Тир 2, Тир 3...
        for (tier in priorityGroups) {
            if (tier.isEmpty()) continue
            val ha = a.targetHitsCount(tier)
            val hb = b.targetHitsCount(tier)
            if (ha != hb) return hb.compareTo(ha)
        }
        // 2. При равенстве приоритетов — скорость в приоритете, если разница > 35%; иначе пинг
        val sa = a.effectiveSpeedMbps
        val sb = b.effectiveSpeedMbps
        if (sa > 0.0 && sb > 0.0) {
            val maxS = maxOf(sa, sb)
            val minS = minOf(sa, sb)
            if ((maxS - minS) / maxS > 0.35) {
                return sb.compareTo(sa)
            }
        } else if ((sa > 0.0) != (sb > 0.0)) {
            return sb.compareTo(sa)
        }
        // 3. Пинг по приоритетным целям (или общий пинг)
        val la = if (priorityGroups.isNotEmpty()) a.priorityAvgLatencyMs(priorityGroups) else a.avgLatencyMs
        val lb = if (priorityGroups.isNotEmpty()) b.priorityAvgLatencyMs(priorityGroups) else b.avgLatencyMs
        if (la != lb) return la.compareTo(lb)
        // 4. Общее число пробитых сайтов
        if (a.passed != b.passed) return b.passed.compareTo(a.passed)
        // 5. Fallback: скорость и общий пинг
        if (sa != sb) return sb.compareTo(sa)
        return a.avgLatencyMs.compareTo(b.avgLatencyMs)
    }

    suspend fun runUnifiedDpiTester(
        byeDpiPresets: List<DesktopByeDpiPreset>,
        zapretStrategies: List<ZapretStrategyItem>,
        zapretDir: File,
        zapretManager: ZapretManager,
        snis: List<String>,
        fallbackSni: String,
        sites: List<String>,
        speedTopCount: Int, // -1 = выкл, 0 = все, 3/5/10 = топ-N каждого движка
        cancelFlag: AtomicBoolean,
        injectSniIfMissing: Boolean = false,
        smartTargets: List<String> = emptyList(),
        priorityGroups: List<List<String>> = emptyList(),
        onLog: (String, String) -> Unit,
        onLiveLeader: ((DesktopUnifiedDpiResult) -> Unit)? = null,
        onUpdate: (done: Int, total: Int, status: String, results: List<DesktopUnifiedDpiResult>, sniScores: Map<String, Int>) -> Unit
    ): List<DesktopUnifiedDpiResult> = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        val effectivePriorityGroups: List<List<String>> = priorityGroups.map { tier ->
            tier.map { ZapretManager.displaySiteName(it).lowercase(Locale.US) }.filter { it.isNotBlank() }.distinct()
        }.filter { it.isNotEmpty() }.ifEmpty {
            val flat = smartTargets.map { ZapretManager.displaySiteName(it).lowercase(Locale.US) }.filter { it.isNotBlank() }.distinct()
            if (flat.isNotEmpty()) listOf(flat) else emptyList()
        }
        val cleanSmartTargets = effectivePriorityGroups.flatten().distinct()
        fun smartProbeUrl(domain: String): String = when (domain.lowercase(Locale.US)) {
            "googlevideo.com" -> "https://redirector.googlevideo.com/generate_204"
            "i.ytimg.com" -> "https://i.ytimg.com/generate_204"
            "youtube.com" -> "https://www.youtube.com/generate_204"
            else -> ZapretManager.normalizeTestUrl(domain)
        }
        val baseSites = sites.map { ZapretManager.normalizeTestUrl(it) }.distinct().ifEmpty { ZapretManager.DEFAULT_TEST_SITES }
        val activeSites = (cleanSmartTargets.map { smartProbeUrl(it) } + baseSites).distinctBy {
            ZapretManager.displaySiteName(it).lowercase(Locale.US)
        }
        val effectiveSnis = snis.distinct().ifEmpty { listOf(fallbackSni.ifBlank { DEFAULT_FAKE_SNI }) }

        data class ByePlan(val preset: DesktopByeDpiPreset, val sni: String, val usesSni: Boolean)
        val byePlan = buildList {
            for (p in byeDpiPresets) {
                val uSni = injectSniIfMissing || usesFakeSni(p.args)
                if (uSni) {
                    for (s in effectiveSnis) add(ByePlan(p, s, true))
                } else {
                    add(ByePlan(p, fallbackSni.ifBlank { DEFAULT_FAKE_SNI }, false))
                }
            }
        }

        val totalTests = byePlan.size + zapretStrategies.size
        if (totalTests == 0) {
            onUpdate(0, 0, "Нет выбранных стратегий для теста", emptyList(), emptyMap())
            return@withContext emptyList()
        }

        val unifiedComp = Comparator<DesktopUnifiedDpiResult> { a, b ->
            compareSmartUnifiedResults(a, b, effectivePriorityGroups)
        }

        val collected = mutableListOf<DesktopUnifiedDpiResult>()
        val sniPassAcc = linkedMapOf<String, MutableList<Int>>()
        val lock = Any()
        var doneCount = 0
        var liveBestCandidate: DesktopUnifiedDpiResult? = null

        fun maybeEmitLiveLeader(candidate: DesktopUnifiedDpiResult) {
            if (onLiveLeader == null || effectivePriorityGroups.isEmpty()) return
            val anyHit = candidate.targetHitsCount(cleanSmartTargets) > 0
            if (!anyHit) return
            val prev = liveBestCandidate
            val isStrictlyBetter = when {
                prev == null -> true
                else -> compareSmartUnifiedResults(candidate, prev, effectivePriorityGroups) < 0
            }
            if (isStrictlyBetter) {
                liveBestCandidate = candidate
                runCatching { onLiveLeader(candidate) }
            }
        }

        // 1. Этап 1A: параллельный прогон ByeDPI (не трогает глобальный стек ОС)
        if (byePlan.isNotEmpty() && !cancelFlag.get()) {
            val bin = DesktopDirs.resolveBin("ciadpi")
            if (bin.exists()) {
                if (!DesktopPlatform.isWindows) bin.setExecutable(true)
                val queue = ConcurrentLinkedQueue<ByePlan>(byePlan)
                val workers = minOf(TEST_PARALLEL_WORKERS, byePlan.size.coerceAtLeast(1))
                val smartSuffix = if (cleanSmartTargets.isNotEmpty()) " · 🎯 ${cleanSmartTargets.joinToString(", ")}" else ""
                onUpdate(0, totalTests, "Этап 1/2 · ByeDPI: параллельная проверка ${byePlan.size} тестов (${activeSites.size} сайтов)$smartSuffix...", emptyList(), emptyMap())
                val threads = (0 until workers).map { wi ->
                    val port = TEST_PORT_BASE + wi
                    Thread({
                        while (!cancelFlag.get()) {
                            val item = queue.poll() ?: break
                            val resolved = ensureTtlGuard(applySniToArgs(item.preset.args, item.sni, injectIfMissing = injectSniIfMissing))
                            val tokens = resolved.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
                            val p = runCatching {
                                ProcessBuilder(listOf(bin.absolutePath, "-i", "127.0.0.1", "-p", port.toString()) + tokens)
                                    .redirectErrorStream(true).start()
                            }.getOrNull()
                            val checks = if (p != null) {
                                Thread { runCatching { p.inputStream.use { inp -> val b = ByteArray(2048); while (inp.read(b) >= 0) {} } } }.apply { isDaemon = true }.start()
                                Thread.sleep(160)
                                val proxy = Proxy(Proxy.Type.SOCKS, InetSocketAddress("127.0.0.1", port))
                                val c = if (p.isAlive && !cancelFlag.get()) probeSitesDetailed(activeSites, proxy, 2600, cancelFlag) else emptyList()
                                runCatching { p.destroyForcibly() }
                                c
                            } else {
                                activeSites.map { DesktopByeDpiSiteCheck(ZapretManager.displaySiteName(it), false, 9999) }
                            }
                            if (cancelFlag.get()) break
                            val passed = checks.count { it.ok }
                            val avgMs = checks.filter { it.ok }.map { it.latencyMs }.average().takeIf { !it.isNaN() }?.toInt() ?: 9999
                            val sniVal = if (item.usesSni) item.sni else ""
                            val key = "BYEDPI|${item.preset.title}|$sniVal|$resolved"
                            val uRes = DesktopUnifiedDpiResult(
                                engine = DesktopDpiEngineType.BYEDPI,
                                key = key,
                                title = item.preset.title,
                                subtitle = resolved,
                                sni = sniVal,
                                resolvedArgs = resolved,
                                usesSni = item.usesSni,
                                byeDpiPreset = item.preset,
                                passed = passed,
                                total = activeSites.size,
                                avgLatencyMs = avgMs,
                                siteChecks = checks
                            )
                            val (dNow, sortedSnap, sniSnap) = synchronized(lock) {
                                doneCount++
                                collected.add(uRes)
                                if (item.usesSni && item.sni.isNotBlank()) {
                                    sniPassAcc.getOrPut(item.sni) { mutableListOf() }.add(passed)
                                }
                                maybeEmitLiveLeader(uRes)
                                val sniBest = sniPassAcc.mapValues { (_, list) -> list.maxOrNull() ?: 0 }
                                Triple(doneCount, collected.sortedWith(unifiedComp), sniBest)
                            }
                            val sniTag = if (item.usesSni) " · ${item.sni}" else ""
                            val tgtTag = if (cleanSmartTargets.isNotEmpty()) {
                                " · 🎯 ${uRes.targetHitsCount(cleanSmartTargets)}/${cleanSmartTargets.size}"
                            } else ""
                            onUpdate(dNow, totalTests, "Этап 1/2 [$dNow/$totalTests] [ByeDPI] ${item.preset.title}$sniTag → $passed/${activeSites.size}$tgtTag (${avgMs}ms)", sortedSnap, sniSnap)
                        }
                    }, "unified-byedpi-$wi").apply { isDaemon = true; start() }
                }
                threads.forEach { runCatching { it.join() } }
            }
        }

        // 2. Этап 1B: быстрый прогон стратегий Zapret с поштучной статистикой сайтов
        if (zapretStrategies.isNotEmpty() && !cancelFlag.get()) {
            zapretManager.stopConflictingZapretInstances(onLog, allowElevation = DesktopPlatform.isAdmin)
            for (strat in zapretStrategies) {
                if (cancelFlag.get()) break
                val started = zapretManager.startStrategy(zapretDir, strat, onLog, skipConflictScan = true)
                val checks = if (started) {
                    Thread.sleep(160)
                    coroutineScope {
                        activeSites.map { url ->
                            async(Dispatchers.IO) {
                                zapretManager.probeSiteDetailed(url, timeoutMs = 1700)
                            }
                        }.map { it.await() }
                    }
                } else {
                    activeSites.map { DesktopByeDpiSiteCheck(ZapretManager.displaySiteName(it), false, 9999) }
                }
                zapretManager.stop(silent = true)
                if (cancelFlag.get()) break
                val passed = checks.count { it.ok }
                val avgMs = checks.filter { it.ok }.map { it.latencyMs }.average().takeIf { !it.isNaN() }?.toInt() ?: 9999
                val key = "ZAPRET|${strat.fileName}"
                val uRes = DesktopUnifiedDpiResult(
                    engine = DesktopDpiEngineType.ZAPRET,
                    key = key,
                    title = strat.displayName,
                    subtitle = "${strat.fileName} (${strat.winwsArgs.size} арг.)",
                    zapretStrategy = strat,
                    passed = passed,
                    total = activeSites.size,
                    avgLatencyMs = avgMs,
                    siteChecks = checks
                )
                val (dNow, sortedSnap, sniSnap) = synchronized(lock) {
                    doneCount++
                    collected.add(uRes)
                    maybeEmitLiveLeader(uRes)
                    val sniBest = sniPassAcc.mapValues { (_, list) -> list.maxOrNull() ?: 0 }
                    Triple(doneCount, collected.sortedWith(unifiedComp), sniBest)
                }
                val tgtTag = if (cleanSmartTargets.isNotEmpty()) {
                    " · 🎯 ${uRes.targetHitsCount(cleanSmartTargets)}/${cleanSmartTargets.size}"
                } else ""
                onUpdate(dNow, totalTests, "Этап 1/2 [$dNow/$totalTests] [Zapret] ${strat.displayName} → $passed/${activeSites.size}$tgtTag (${avgMs}ms)", sortedSnap, sniSnap)
            }
        }

        val ranked = synchronized(lock) { collected.sortedWith(unifiedComp) }
        val finalSniMap = synchronized(lock) { sniPassAcc.mapValues { (_, list) -> list.maxOrNull() ?: 0 } }
        if (cancelFlag.get() || speedTopCount < 0) return@withContext ranked

        // 3. Этап 2: Сбалансированный замер скорости для Топ-N лучших стратегий ByeDPI И Топ-N лучших стратегий Zapret!
        val workingBye = ranked.filter { it.engine == DesktopDpiEngineType.BYEDPI && it.passed > 0 }
        val workingZap = ranked.filter { it.engine == DesktopDpiEngineType.ZAPRET && it.passed > 0 }
        val topBye = if (speedTopCount == 0) workingBye else workingBye.take(speedTopCount)
        val topZap = if (speedTopCount == 0) workingZap else workingZap.take(speedTopCount)
        val speedTargets = (topBye + topZap).distinctBy { it.key }
        if (speedTargets.isEmpty()) return@withContext ranked

        val speedMap = mutableMapOf<String, Double>()
        for ((idx, target) in speedTargets.withIndex()) {
            if (cancelFlag.get()) break
            val sniTag = if (target.usesSni && target.sni.isNotBlank()) " · ${target.sni}" else ""
            onUpdate(
                idx,
                speedTargets.size,
                "Этап 2/2 · Скорость [${idx + 1}/${speedTargets.size}] [${target.engine.badge}] ${target.title}$sniTag...",
                ranked.map { r -> speedMap[r.key]?.let { r.copy(speedMbps = it, speedTested = true) } ?: r }.sortedWith(unifiedComp),
                finalSniMap
            )
            val mbps = when (target.engine) {
                DesktopDpiEngineType.BYEDPI -> testSingleStrategySpeed(
                    target.resolvedArgs,
                    target.sni.ifBlank { fallbackSni },
                    cancelFlag
                )
                DesktopDpiEngineType.ZAPRET -> {
                    val zs = target.zapretStrategy
                    if (zs != null) zapretManager.testSingleStrategySpeed(zapretDir, zs, onLog) else 0.0
                }
            }
            if (cancelFlag.get()) break
            speedMap[target.key] = mbps
            val updated = ranked.map { r ->
                speedMap[r.key]?.let { r.copy(speedMbps = it, speedTested = true) } ?: r
            }.sortedWith(unifiedComp)
            onUpdate(
                idx + 1,
                speedTargets.size,
                "Этап 2/2 [${idx + 1}/${speedTargets.size}] [${target.engine.badge}] ${target.title}$sniTag → ${String.format(Locale.US, "%.1f Mbps", mbps)}",
                updated,
                finalSniMap
            )
        }

        ranked.map { r ->
            speedMap[r.key]?.let { r.copy(speedMbps = it, speedTested = true) } ?: r
        }.sortedWith(unifiedComp)
    }
}

data class DesktopParsedWdttLink(
    val peerHost: String,
    val peerPort: Int,
    val password: String,
    val hashes: List<String>,
    val suggestedName: String = "",
    val workers: Int = 18,
    val vkTeams: Boolean = false,
    val turnTcp: Boolean = false,
    val turnSni: String = ""
) {
    val peerAddr: String get() = "$peerHost:$peerPort"
}

class DesktopPwdttManager {
    companion object {
        const val PROXY_NAME = "WDTT"
        const val DEFAULT_WORKERS = 18

        fun normalizeWorkers(raw: Int): Int {
            if (raw <= 8) return DEFAULT_WORKERS
            val clamped = raw.coerceIn(9, 108)
            val rounded = ((clamped + 4) / 9) * 9
            return rounded.coerceIn(9, 108)
        }

        fun parseHashesInput(raw: String): List<String> {
            return raw.split(',', ';', ' ', '\n', '\t', '|')
                .map { token ->
                    val t = token.trim()
                    when {
                        t.contains("vk.com/call/join/") -> t.substringAfter("vk.com/call/join/").substringBefore("?").substringBefore("#").trim()
                        t.contains("vk.ru/call/join/") -> t.substringAfter("vk.ru/call/join/").substringBefore("?").substringBefore("#").trim()
                        else -> t
                    }
                }
                .filter { it.isNotBlank() }
                .distinct()
        }

        private fun urlDecode(s: String): String =
            runCatching { java.net.URLDecoder.decode(s, "UTF-8") }.getOrDefault(s)

        private fun parseQueryParams(query: String): Map<String, String> {
            val map = LinkedHashMap<String, String>()
            for (pair in query.split('&')) {
                if (pair.isBlank()) continue
                val eq = pair.indexOf('=')
                if (eq > 0) {
                    map[urlDecode(pair.substring(0, eq)).lowercase(Locale.US)] = urlDecode(pair.substring(eq + 1))
                }
            }
            return map
        }

        fun parseWdttLink(rawLink: String): DesktopParsedWdttLink? {
            val trimmed = rawLink.trim()
            if (trimmed.isEmpty()) return null
            val lower = trimmed.lowercase(Locale.US)
            if (!lower.startsWith("wdtt://") && !lower.startsWith("tarvis://") && !lower.startsWith("qwdtt://")) {
                return null
            }

            val fragName = if ('#' in trimmed) urlDecode(trimmed.substringAfter('#')).trim() else ""
            val bodyNoFrag = trimmed.substringBefore('#')
            val afterScheme = bodyNoFrag.substringAfter("://")

            // Официальный формат Ivan4537/WDTT-Plus (TARVIS): wdtt://connect?v=1&host=...&dtls=...&password=...&hashes=...
            // Поддерживаем также склеенный параметр без «&» перед hashes= (например: password=PaSsW0RDhashes=)
            if (afterScheme.contains('?')) {
                val q = parseQueryParams(afterScheme.substringAfter('?'))
                val host = (q["host"] ?: q["server"] ?: q["ip"] ?: "").trim()
                val peerRaw = (q["peer"] ?: "").trim()
                val finalHost = when {
                    host.isNotBlank() -> host
                    peerRaw.contains(':') -> peerRaw.substringBeforeLast(':').trim('[', ']')
                    else -> ""
                }
                val finalPort = (q["dtls"] ?: q["port"] ?: q["peer_port"] ?: peerRaw.substringAfterLast(':', "")).toIntOrNull()
                    ?.takeIf { it in 1..65535 } ?: 56000
                var password = (q["password"] ?: q["pass"] ?: q["key"] ?: "").trim()
                var hashesRaw = (q["hashes"] ?: q["hash"] ?: q["vk_hashes"] ?: "").trim()
                if (hashesRaw.isEmpty()) {
                    val gluedIdx = password.indexOf("hashes=", ignoreCase = true)
                    if (gluedIdx >= 0) {
                        hashesRaw = password.substring(gluedIdx + "hashes=".length).trim()
                        password = password.substring(0, gluedIdx).trim()
                    } else {
                        val gluedSingle = password.indexOf("hash=", ignoreCase = true)
                        if (gluedSingle >= 0) {
                            hashesRaw = password.substring(gluedSingle + "hash=".length).trim()
                            password = password.substring(0, gluedSingle).trim()
                        }
                    }
                }
                val hashes = parseHashesInput(hashesRaw)
                val workers = normalizeWorkers((q["max_workers"] ?: q["workers"] ?: q["n"] ?: "").toIntOrNull() ?: DEFAULT_WORKERS)
                val explicitTeams = (q["vk_teams"] ?: q["teams"] ?: "").trim()
                val vkTeams = when {
                    explicitTeams.equals("false", true) || explicitTeams == "0" -> hashes.isEmpty()
                    explicitTeams.equals("true", true) || explicitTeams == "1" -> true
                    else -> hashes.isEmpty()
                }
                val turnTcp = (q["turn_tcp"] ?: q["turn_stream_first"] ?: q["tcp"] ?: "").let { it.equals("true", true) || it == "1" }
                val turnSni = (q["turn_sni"] ?: q["sni"] ?: "").trim()
                val name = (q["name"] ?: q["label"] ?: fragName).trim()
                if (finalHost.isBlank()) return null
                return DesktopParsedWdttLink(
                    peerHost = finalHost,
                    peerPort = finalPort,
                    password = password,
                    hashes = hashes,
                    suggestedName = name,
                    workers = workers,
                    vkTeams = vkTeams,
                    turnTcp = turnTcp,
                    turnSni = turnSni
                )
            }

            // Legacy формат: wdtt://IP:DTLS:WG:PROXY:PASS[:HASH1,HASH2][#Name]
            val parts = afterScheme.split(':')
            if (parts.size < 5) return null
            val host = parts[0].trim()
            val dtlsPort = parts[1].trim().toIntOrNull()?.takeIf { it in 1..65535 } ?: return null
            val password = parts[4].trim()
            val hashes = if (parts.size >= 6) parseHashesInput(parts.drop(5).joinToString(":")) else emptyList()
            if (host.isBlank()) return null
            return DesktopParsedWdttLink(
                peerHost = host,
                peerPort = dtlsPort,
                password = password,
                hashes = hashes,
                suggestedName = fragName,
                workers = DEFAULT_WORKERS,
                vkTeams = hashes.isEmpty()
            )
        }

        private fun getOrCreatePersistentSecret(fileName: String, generator: () -> String): String {
            return runCatching {
                val f = File(DesktopDirs.dataDir, fileName)
                if (f.exists() && f.isFile) {
                    val existing = f.readText(Charsets.UTF_8).trim()
                    if (existing.isNotBlank()) return existing
                }
                val created = generator()
                f.parentFile?.mkdirs()
                f.writeText(created, Charsets.UTF_8)
                created
            }.getOrElse { generator() }
        }

        fun getOrCreateTeamsKey(): String = getOrCreatePersistentSecret("wdtt_teams_key.txt") {
            val bytes = ByteArray(32)
            java.security.SecureRandom().nextBytes(bytes)
            java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
        }

        fun getOrCreateLocalDeviceId(): String = getOrCreatePersistentSecret("wdtt_device_id.txt") {
            java.util.UUID.randomUUID().toString()
        }

        fun getOrCreateDeviceId(settings: DesktopSettings? = null): String {
            val fromSettings = settings?.pwdttDeviceId?.trim().orEmpty()
            return if (fromSettings.isNotBlank()) fromSettings else getOrCreateLocalDeviceId()
        }

        /**
         * На Windows go_client из Ivan4537/WDTT-Plus требует -underlay-v4 <ifIndex> и -underlay-dns <ipv4>,
         * указывающие на физический сетевой интерфейс (не Wintun/Mihomo/TAP/Loopback).
         */
        fun detectWindowsUnderlay(): Pair<Int, String>? {
            if (!DesktopPlatform.isWindows) return null
            return runCatching {
                // В TARVIS v23 go_client ужесточил валидацию -underlay-dns: запрещены 0.*, 127.*, multicast (224..255.*),
                // APIPA 169.254.*, FakeIP 198.18.* и placeholder IPv6 fec0:0:0:ffff::1..3.
                val script =
                    "\$routes = Get-NetRoute -AddressFamily IPv4 -DestinationPrefix '0.0.0.0/0' -ErrorAction SilentlyContinue | Sort-Object RouteMetric, InterfaceMetric; " +
                    "\$picked = \$null; " +
                    "foreach (\$strict in @(\$true, \$false)) { " +
                    "  foreach (\$r in \$routes) { " +
                    "    \$a = Get-NetAdapter -InterfaceIndex \$r.InterfaceIndex -ErrorAction SilentlyContinue; " +
                    "    if (\$null -eq \$a -or \$a.Status -ne 'Up') { continue }; " +
                    "    \$txt = (\$a.Name + ' ' + \$a.InterfaceDescription).ToLower(); " +
                    "    if (\$txt -match 'wintun|mihomo|mwar|tarvis|loopback') { continue }; " +
                    "    if (\$strict -and \$txt -match 'wireguard|tailscale|zerotier|tap-windows|openvpn|vethernet|hyper-v|vpn') { continue }; " +
                    "    \$dns = (Get-DnsClientServerAddress -InterfaceIndex \$r.InterfaceIndex -AddressFamily IPv4 -ErrorAction SilentlyContinue).ServerAddresses | Where-Object { " +
                    "      \$_ -and \$_ -match '^\\d+\\.\\d+\\.\\d+\\.\\d+$' -and " +
                    "      \$_ -notmatch '^(0|127)\\.' -and \$_ -notmatch '^169\\.254\\.' -and " +
                    "      \$_ -notmatch '^198\\.18\\.' -and \$_ -notmatch '^(22[4-9]|23[0-9]|24[0-9]|25[0-5])\\.' " +
                    "    } | Select-Object -First 1; " +
                    "    if (-not \$dns) { \$dns = '77.88.8.8' }; " +
                    "    \$picked = (\$r.InterfaceIndex.ToString() + '|' + \$dns); break " +
                    "  }; " +
                    "  if (\$picked) { break } " +
                    "}; " +
                    "if (\$picked) { Write-Output \$picked }"
                val p = ProcessBuilder(
                    "powershell.exe", "-NoProfile", "-NonInteractive", "-WindowStyle", "Hidden",
                    "-Command", script
                ).redirectErrorStream(true).start()
                val out = p.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }.trim()
                p.waitFor(4, java.util.concurrent.TimeUnit.SECONDS)
                val line = out.lines().map { it.trim() }.firstOrNull { it.contains('|') } ?: return@runCatching null
                val idx = line.substringBefore('|').trim().toIntOrNull() ?: return@runCatching null
                val rawDns = line.substringAfter('|').trim()
                val dns = if (
                    rawDns.matches(Regex("^\\d+\\.\\d+\\.\\d+\\.\\d+$")) &&
                    !rawDns.startsWith("0.") &&
                    !rawDns.startsWith("127.") &&
                    !rawDns.startsWith("169.254.") &&
                    !rawDns.startsWith("198.18.")
                ) rawDns else "77.88.8.8"
                if (idx in 1..0xffffff) idx to dns else null
            }.getOrNull()
        }

        private fun translateRuntimeError(line: String, port: Int): String? {
            return when {
                line.startsWith("SERVER_REJECTED_V1|") -> {
                    when (line.substringAfter("SERVER_REJECTED_V1|").trim()) {
                        "wrong_password" -> "Неверный пароль сервера"
                        "expired" -> "Срок действия ключа истёк"
                        "device_mismatch" -> "Ключ привязан к другому устройству"
                        "deactivated" -> "Доступ деактивирован на сервере"
                        "server_storage" -> "Ошибка хранилища на сервере"
                        else -> "Сервер отклонил подключение"
                    }
                }
                line.startsWith("RUNTIME_ERROR_V1|") -> {
                    when (line.substringAfter("RUNTIME_ERROR_V1|").trim()) {
                        "underlay" -> "Не найден физический сетевой адаптер Windows"
                        "proxy_port" -> "Порт 127.0.0.1:$port уже занят"
                        "server_dns" -> "Не удалось определить IP сервера"
                        "server_address" -> "Некорректный адрес сервера"
                        "transport_socket" -> "Ошибка локального UDP-сокета"
                        else -> "Ошибка запуска (${line.substringAfter("RUNTIME_ERROR_V1|").trim()})"
                    }
                }
                line.startsWith("PROXY_ERROR|") -> {
                    val tail = line.substringAfter("PROXY_ERROR|").trim()
                    if (tail.startsWith("port_in_use")) "Порт 127.0.0.1:$port уже занят"
                    else "Ошибка SOCKS5-прокси ($tail)"
                }
                line.startsWith("VK_ACCOUNT_V1|") -> {
                    when (line.substringAfter("VK_ACCOUNT_V1|").trim()) {
                        "ANON_BLOCKED" -> "VK отклонил анонимный вход по хешу (используйте режим «Без аккаунта»)"
                        "CALL_UNAVAILABLE" -> "VK не разрешил присоединиться к звонку (повторите позже или смените ссылку)"
                        "CALL_FULL" -> "VK-звонок переполнен"
                        "VK_7", "VK_15", "VK_1051", "AUTH_REQUIRED" -> "VK не разрешил действие; проверьте вход или включите «Без аккаунта · VK Teams»"
                        "SESSION_RECOVERY_WAIT" -> "Восстановление сессии звонков VK (ожидание паузы)"
                        else -> "Ошибка VK (${line.substringAfter("VK_ACCOUNT_V1|").trim()})"
                    }
                }
                line.startsWith("USER_INTERACTION_REQUIRED_V1|") -> "Требуется прохождение капчи (включите режим «Без аккаунта · VK Teams»)"
                line.contains("[ERROR]") || line.contains("[ФАТАЛ]") || line.contains("FATAL", true) || line.contains("panic:", true) -> line.take(140)
                else -> null
            }
        }
    }

    private var proc: Process? = null
    private var stdinWriter: java.io.BufferedWriter? = null
    private var activeSignature: String = ""
    @Volatile var isRunning: Boolean = false
        private set
    @Volatile var statusText: String = "Отключён"
        private set

    @Synchronized
    fun startIfActive(
        settings: DesktopSettings,
        onLog: (String, String) -> Unit = { _, _ -> },
        onStatusChange: (Boolean, String) -> Unit = { _, _ -> },
        linkOverride: String = "",
        profileLastWorkingLink: String = "",
        profileLastWorkingDeviceId: String = "",
        onWorkingPairConfirmed: (effectiveLink: String, effectiveDeviceId: String, isOverride: Boolean) -> Unit = { _, _, _ -> }
    ): Boolean {
        val cleanOverride = linkOverride.trim()
        val effectiveLink = if (cleanOverride.isNotBlank()) cleanOverride else settings.pwdttLink.trim()
        val usingOverrideLink = cleanOverride.isNotBlank() && cleanOverride != settings.pwdttLink.trim()
        val effectiveDeviceId = if (usingOverrideLink) {
            settings.pwdttKnownPairs[cleanOverride]?.trim()?.takeIf { it.isNotBlank() }
                ?: profileLastWorkingDeviceId.trim().takeIf { profileLastWorkingLink.trim() == cleanOverride && it.isNotBlank() }
                ?: getOrCreateLocalDeviceId()
        } else {
            getOrCreateDeviceId(settings)
        }
        if (!settings.pwdttEnabled || effectiveLink.isBlank()) {
            stop(onStatusChange)
            statusText = "Отключён"
            onStatusChange(false, statusText)
            return false
        }
        val parsed = parseWdttLink(effectiveLink)
        if (parsed == null) {
            stop(onStatusChange)
            statusText = "Неверная ссылка wdtt:// или tarvis://"
            onStatusChange(false, statusText)
            onLog("WARN", "WDTT-Plus: не удалось разобрать ссылку — ожидается wdtt://connect?... или tarvis://connect?...")
            return false
        }
        if (parsed.password.isBlank()) {
            stop(onStatusChange)
            statusText = "В ссылке не указан пароль"
            onStatusChange(false, statusText)
            onLog("WARN", "WDTT-Plus: в ссылке отсутствует параметр password")
            return false
        }
        val workers = normalizeWorkers(settings.pwdttWorkers)
        // По умолчанию всегда работаем в режиме «Без аккаунта» (VK Teams), как в TARVIS;
        // режим VK-хешей включается только если пользователь явно выключил VK Teams И в ссылке есть хеши.
        val useVkTeams = settings.pwdttVkTeams || parsed.hashes.isEmpty()
        val useTurnTcp = settings.pwdttTurnTcp || parsed.turnTcp
        val turnSni = settings.pwdttTurnSni.trim().ifBlank { parsed.turnSni }
        val sig = "${settings.pwdttPort}|$effectiveLink|$effectiveDeviceId|$workers|$useVkTeams|$useTurnTcp|$turnSni"
        if (proc?.isAlive == true && activeSignature == sig) {
            onStatusChange(isRunning, statusText)
            return true
        }
        stop(onStatusChange)
        val bin = DesktopDirs.resolveBin("pwdtt")
        if (!bin.exists()) {
            statusText = "Бинарник WDTT-Plus не найден"
            onStatusChange(false, statusText)
            onLog("WARN", "WDTT-Plus: бинарник не найден (${bin.absolutePath})")
            return false
        }
        if (!DesktopPlatform.isWindows) bin.setExecutable(true)
        return try {
            DesktopDirs.dataDir.mkdirs()
            val cmd = mutableListOf(
                bin.absolutePath,
                "-peer", parsed.peerAddr,
                "-startup-config-stdin=true",
                "-mode", "socks5",
                "-socks-listen", "127.0.0.1:${settings.pwdttPort}",
                "-socks-udp=true",
                "-listen", "127.0.0.1:0",
                "-n", workers.toString(),
                "-device-id", effectiveDeviceId,
                "-captcha-mode", "auto",
                "-fingerprint", "firefox",
                "-turn-stream-first=${if (useTurnTcp) "true" else "false"}"
            )
            if (turnSni.isNotBlank()) {
                cmd += listOf("-turn-sni", turnSni)
            }
            if (useVkTeams) {
                cmd += "-vk-teams=true"
            } else if (parsed.hashes.size > 1) {
                cmd += "-hash-fallback=true"
            }
            if (DesktopPlatform.isWindows) {
                val underlay = detectWindowsUnderlay()
                if (underlay != null) {
                    cmd += listOf("-underlay-v4", underlay.first.toString(), "-underlay-dns", underlay.second)
                    onLog("INFO", "WDTT-Plus Windows underlay: ifIndex=${underlay.first}, dns=${underlay.second}")
                } else {
                    onLog("WARN", "WDTT-Plus: не удалось определить физический адаптер Windows (-underlay-v4)")
                }
            }

            val teamsStoreFile = File(DesktopDirs.dataDir, "wdtt_teams_store.dat")
            // ВАЖНО: в Ivan4537/WDTT-Plus go_client поле vk_hashes имеет тип string (через запятую), а НЕ JSON-массив!
            val startPayload = JSONObject().apply {
                put("vk_hashes", if (useVkTeams) "" else parsed.hashes.joinToString(","))
                put("connection_password", parsed.password)
                if (useVkTeams) {
                    put("teams_store", teamsStoreFile.absolutePath)
                    put("teams_key", getOrCreateTeamsKey())
                }
            }.toString()
            val startB64 = java.util.Base64.getUrlEncoder().withoutPadding()
                .encodeToString(startPayload.toByteArray(Charsets.UTF_8))

            val modeTag = buildString {
                if (useVkTeams) append("Без аккаунта · VK Teams") else append("${parsed.hashes.size} хеш.")
                if (useTurnTcp) append(" · TCP")
            }

            val p = ProcessBuilder(cmd)
                .directory(DesktopDirs.dataDir)
                .redirectErrorStream(true)
                .start()

            // Держим stdin открытым на всё время жизни процесса (на Windows EOF на stdin завершает go_client!)
            val writer = p.outputStream.bufferedWriter(Charsets.UTF_8)
            writer.write("START_CONFIG|$startB64\n")
            writer.flush()

            val lastErrorRef = java.util.concurrent.atomic.AtomicReference<String?>(null)
            val lastNonBannerRef = java.util.concurrent.atomic.AtomicReference<String?>(null)
            val proxyReadyRef = java.util.concurrent.atomic.AtomicBoolean(false)

            val readerThread = Thread {
                try {
                    p.inputStream.bufferedReader(Charsets.UTF_8).use { reader ->
                        var line: String?
                        while (reader.readLine().also { line = it } != null) {
                            val t = line!!.trim()
                            if (t.isEmpty()) continue
                            val isBanner = t.startsWith("WDTT_RUNTIME_V1|")
                            if (!isBanner) {
                                lastNonBannerRef.set(t)
                            }
                            val translatedErr = translateRuntimeError(t, settings.pwdttPort)
                            if (translatedErr != null) {
                                lastErrorRef.set(translatedErr)
                                if (proc === p) {
                                    statusText = "Ошибка: $translatedErr"
                                    onStatusChange(isRunning, statusText)
                                }
                            } else if (t.startsWith("PROXY_READY|")) {
                                proxyReadyRef.set(true)
                                runCatching { onWorkingPairConfirmed(effectiveLink, effectiveDeviceId, usingOverrideLink) }
                                if (proc === p) {
                                    isRunning = true
                                    statusText = "Активен 127.0.0.1:${settings.pwdttPort} (w:$workers · $modeTag)"
                                    onStatusChange(true, statusText)
                                }
                            } else if (t.startsWith("[CONNECTION] READY") && !proxyReadyRef.get() && proc === p) {
                                statusText = "Подключён 127.0.0.1:${settings.pwdttPort} (w:$workers · $modeTag)"
                                onStatusChange(true, statusText)
                            }
                            val lvl = when {
                                translatedErr != null -> "WARN"
                                t.contains("[WARN]") -> "WARN"
                                else -> "INFO"
                            }
                            onLog(lvl, t.take(260))
                        }
                    }
                } catch (_: Throwable) {
                } finally {
                    if (proc === p && !p.isAlive) {
                        val exitCode = runCatching { p.exitValue() }.getOrDefault(-1)
                        val errMsg = lastErrorRef.get()
                        isRunning = false
                        statusText = if (!errMsg.isNullOrBlank()) {
                            "Ошибка: $errMsg"
                        } else {
                            "Остановлен (код $exitCode)"
                        }
                        onStatusChange(false, statusText)
                    }
                }
            }.apply { isDaemon = true; name = "wdtt-plus-log-reader"; start() }

            for (attempt in 0 until 10) {
                if (!p.isAlive || proxyReadyRef.get()) break
                runCatching { Thread.sleep(55) }
            }
            if (!p.isAlive) {
                runCatching { readerThread.join(140) }
                runCatching { writer.close() }
                val exitCode = runCatching { p.exitValue() }.getOrDefault(-1)
                val reason = lastErrorRef.get()
                    ?: lastNonBannerRef.get()?.take(120)
                    ?: "процесс завершился сразу после запуска (код $exitCode)"
                isRunning = false
                statusText = "Ошибка запуска: $reason"
                onStatusChange(false, statusText)
                onLog("ERROR", "WDTT-Plus завершился сразу после старта: $reason (exit=$exitCode)")
                return false
            }

            proc = p
            stdinWriter = writer
            activeSignature = sig
            isRunning = true
            statusText = if (proxyReadyRef.get()) {
                "Активен 127.0.0.1:${settings.pwdttPort} (w:$workers · $modeTag)"
            } else {
                "Подключение 127.0.0.1:${settings.pwdttPort} (w:$workers · $modeTag)..."
            }
            onStatusChange(true, statusText)
            onLog("INFO", "WDTT-Plus (TARVIS) запущен на 127.0.0.1:${settings.pwdttPort} -> ${parsed.peerAddr} (w=$workers, $modeTag)")
            true
        } catch (t: Throwable) {
            isRunning = false
            statusText = "Ошибка: ${t.message}"
            onStatusChange(false, statusText)
            onLog("ERROR", "WDTT-Plus ошибка запуска: ${t.message}")
            false
        }
    }

    @Synchronized
    fun stop(onStatusChange: (Boolean, String) -> Unit = { _, _ -> }) {
        val w = stdinWriter
        val p = proc
        stdinWriter = null
        proc = null
        activeSignature = ""
        isRunning = false
        if (w != null) {
            runCatching {
                w.write("STOP\n")
                w.flush()
            }
            runCatching { w.close() }
        }
        if (p != null) {
            runCatching { p.waitFor(400, java.util.concurrent.TimeUnit.MILLISECONDS) }
            runCatching { if (p.isAlive) p.destroy() }
            runCatching { if (p.isAlive) p.destroyForcibly() }
        }
        statusText = "Остановлен"
        onStatusChange(false, statusText)
    }
}

data class DesktopTgWsVersionCheck(
    val currentVersion: String = "1.12.0",
    val latestVersion: String = "",
    val hasUpdate: Boolean = false,
    val message: String = ""
)

class DesktopTgWsManager(private val coreClient: DesktopCoreClient) {
    companion object {
        const val PROXY_NAME = "TG-WS-Proxy"
        const val RECOMMENDED_VERSION = "1.12.0"

        fun tgSocksLink(port: Int): String = "tg://socks?server=127.0.0.1&port=$port"
        fun webSocksLink(port: Int): String = "https://t.me/socks?server=127.0.0.1&port=$port"

        fun copyLinkToClipboard(link: String) {
            runCatching {
                val sel = java.awt.datatransfer.StringSelection(link)
                java.awt.Toolkit.getDefaultToolkit().systemClipboard.setContents(sel, null)
            }
        }

        private fun findRunningTelegramDesktopWindows(): Pair<String, List<String>>? {
            val tgNames = setOf("telegram.exe", "ayugram.exe", "64gram.exe", "kotatogram.exe", "materialgram.exe")
            return runCatching {
                val handles = ProcessHandle.allProcesses().collect(java.util.stream.Collectors.toList())
                for (ph in handles) {
                    val cmd = ph.info().command().orElse("").trim()
                    if (cmd.isEmpty()) continue
                    val file = File(cmd)
                    if (file.name.lowercase(Locale.US) in tgNames && file.exists()) {
                        val extraArgs = mutableListOf<String>()
                        val argsOpt = ph.info().arguments()
                        if (argsOpt.isPresent) {
                            val args = argsOpt.get()
                            val wdIdx = args.indexOfFirst { it.equals("-workdir", ignoreCase = true) }
                            if (wdIdx >= 0 && wdIdx + 1 < args.size) {
                                extraArgs.add("-workdir")
                                extraArgs.add(args[wdIdx + 1])
                            }
                        }
                        return@runCatching file.absolutePath to extraArgs
                    }
                }
                null
            }.getOrNull()
        }

        private fun findRegisteredTelegramExeWindows(): String? {
            val browserNames = setOf("chrome.exe", "msedge.exe", "firefox.exe", "opera.exe", "browser.exe", "yandex.exe", "brave.exe", "vivaldi.exe", "iexplore.exe")
            val regKeys = listOf(
                "HKCU\\Software\\Classes\\tg\\shell\\open\\command",
                "HKCU\\Software\\Classes\\tdesktop.tg\\shell\\open\\command",
                "HKCR\\tg\\shell\\open\\command",
                "HKCR\\tdesktop.tg\\shell\\open\\command"
            )
            val exeRx = Regex("\"([^\"]+\\.exe)\"|([^\\s\"]+\\.exe)", RegexOption.IGNORE_CASE)
            for (key in regKeys) {
                val found = runCatching {
                    val p = ProcessBuilder("reg", "query", key, "/ve").redirectErrorStream(true).start()
                    val out = p.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                    p.waitFor(2, java.util.concurrent.TimeUnit.SECONDS)
                    val m = exeRx.find(out) ?: return@runCatching null
                    val path = (m.groupValues[1].ifBlank { m.groupValues[2] }).trim()
                    val f = File(path)
                    if (f.exists() && f.name.lowercase(Locale.US) !in browserNames) f.absolutePath else null
                }.getOrNull()
                if (found != null) return found
            }
            val appData = System.getenv("APPDATA").orEmpty()
            val localAppData = System.getenv("LOCALAPPDATA").orEmpty()
            val candidates = listOf(
                File(appData, "Telegram Desktop\\Telegram.exe"),
                File(localAppData, "Telegram Desktop\\Telegram.exe"),
                File("C:\\Program Files\\Telegram Desktop\\Telegram.exe"),
                File("C:\\Program Files (x86)\\Telegram Desktop\\Telegram.exe")
            )
            return candidates.firstOrNull { it.exists() }?.absolutePath
        }

        fun openInTelegramApp(port: Int): Boolean {
            val tgUrl = tgSocksLink(port)
            val webUrl = webSocksLink(port)
            if (DesktopPlatform.isWindows) {
                // 1. Если Telegram Desktop / AyuGram / 64Gram уже запущен — передаём tg:// напрямую (работает даже для portable-версий)
                val running = findRunningTelegramDesktopWindows()
                if (running != null) {
                    val ok = runCatching {
                        ProcessBuilder(listOf(running.first) + running.second + listOf("--", tgUrl)).start()
                        true
                    }.getOrDefault(false)
                    if (ok) return true
                }
                // 2. Ищем установленный Telegram.exe в реестре (tg://) или стандартных папках
                val exePath = findRegisteredTelegramExeWindows()
                if (exePath != null) {
                    val ok = runCatching {
                        ProcessBuilder(exePath, "--", tgUrl).start()
                        true
                    }.getOrDefault(false)
                    if (ok) return true
                }
                // 3. Для Store/UWP-клиентов (например, Unigram) запускаем tg:// через PowerShell Start-Process (одинарные кавычки сохраняют '&')
                val psOk = runCatching {
                    val p = ProcessBuilder(
                        "powershell.exe", "-NoProfile", "-NonInteractive", "-WindowStyle", "Hidden",
                        "-Command", "Start-Process -FilePath '$tgUrl'"
                    ).redirectErrorStream(true).start()
                    p.waitFor(4, java.util.concurrent.TimeUnit.SECONDS) && p.exitValue() == 0
                }.getOrDefault(false)
                if (psOk) return true

                // 4. Если Telegram не найден — копируем tg:// и открываем корректную https://t.me/socks?... (никакой пустой вкладки!)
                copyLinkToClipboard(tgUrl)
                runCatching {
                    if (java.awt.Desktop.isDesktopSupported() && java.awt.Desktop.getDesktop().isSupported(java.awt.Desktop.Action.BROWSE)) {
                        java.awt.Desktop.getDesktop().browse(java.net.URI(webUrl))
                    }
                }
                return false
            }

            if (DesktopPlatform.isLinux) {
                val xdgOk = runCatching {
                    val p = ProcessBuilder("xdg-open", tgUrl).redirectErrorStream(true).start()
                    p.waitFor(3, java.util.concurrent.TimeUnit.SECONDS) && p.exitValue() == 0
                }.getOrDefault(false)
                if (xdgOk) return true
                val tgBinOk = runCatching {
                    ProcessBuilder("telegram-desktop", "--", tgUrl).start()
                    true
                }.getOrDefault(false)
                if (tgBinOk) return true
                copyLinkToClipboard(tgUrl)
                return false
            }

            return runCatching {
                ProcessBuilder("open", tgUrl).start()
                true
            }.getOrElse {
                copyLinkToClipboard(tgUrl)
                false
            }
        }
    }

    @Volatile var isRunning: Boolean = false
        private set
    @Volatile var statusText: String = "Отключён (v$RECOMMENDED_VERSION)"
        private set

    fun startIfActive(
        settings: DesktopSettings,
        rawYaml: String = "",
        onLog: (String, String) -> Unit = { _, _ -> }
    ): Boolean {
        if (!settings.tgWsEnabled) {
            stop()
            statusText = "Отключён (v$RECOMMENDED_VERSION)"
            return false
        }
        val res = coreClient.startEmbeddedTgWs(
            listenAddr = "127.0.0.1:${settings.tgWsPort}",
            dcIps = settings.tgWsDcIps,
            verbose = settings.tgWsVerbose
        )
        return res.fold(
            onSuccess = { st ->
                isRunning = true
                statusText = st
                true
            },
            onFailure = { err ->
                isRunning = false
                statusText = "Ошибка: ${err.message}"
                onLog("ERROR", "TG-WS-Proxy: ${err.message}")
                false
            }
        )
    }

    fun stop() {
        coreClient.stopEmbeddedTgWs()
        isRunning = false
        statusText = "Остановлен (v$RECOMMENDED_VERSION)"
    }

    fun checkLatestRelease(): DesktopTgWsVersionCheck {
        return DesktopUpdateManager.fetchLatestGitHubTagWithFailover("Flowseal/tg-ws-proxy").fold(
            onSuccess = { (rawTag, _, route) ->
                val tag = rawTag.removePrefix("v").removePrefix("V")
                val newer = tag.isNotBlank() && compareSemver(tag, RECOMMENDED_VERSION) > 0
                val viaNote = if (route.isNotBlank() && !route.equals("DIRECT", ignoreCase = true)) " (через $route)" else ""
                DesktopTgWsVersionCheck(
                    currentVersion = RECOMMENDED_VERSION,
                    latestVersion = tag,
                    hasUpdate = newer,
                    message = if (newer) {
                        "Доступна новая версия Flowseal/tg-ws-proxy v$tag (встроена v$RECOMMENDED_VERSION)$viaNote"
                    } else {
                        "Актуальная встроенная версия v$RECOMMENDED_VERSION$viaNote"
                    }
                )
            },
            onFailure = { t ->
                DesktopTgWsVersionCheck(RECOMMENDED_VERSION, "", false, "Ошибка проверки: ${t.message}")
            }
        )
    }

    private fun compareSemver(a: String, b: String): Int {
        val pa = a.removePrefix("v").split('.').map { it.takeWhile(Char::isDigit).toIntOrNull() ?: 0 }
        val pb = b.removePrefix("v").split('.').map { it.takeWhile(Char::isDigit).toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(pa.size, pb.size)) {
            val da = pa.getOrElse(i) { 0 }
            val db = pb.getOrElse(i) { 0 }
            if (da != db) return da.compareTo(db)
        }
        return 0
    }
}

data class DesktopModuleVersionItem(
    val id: String,
    val title: String,
    val currentVersion: String,
    val latestVersion: String = "",
    val hasUpdate: Boolean = false,
    val canSelfUpdate: Boolean = false,
    val checked: Boolean = false,
    val releaseUrl: String = "",
    val errorMsg: String = ""
)

object DesktopModuleVersionChecker {
    const val DEFAULT_MIHOMO_VERSION = "1.19.36"
    const val DEFAULT_TGWS_VERSION = DesktopTgWsManager.RECOMMENDED_VERSION
    const val DEFAULT_BYEDPI_VERSION = "0.17.3"
    const val DEFAULT_ZAPRET_VERSION = ZapretManager.RECOMMENDED_VERSION
    const val DEFAULT_PWDTT_VERSION = "24"

    private val REPO_BY_ID = mapOf(
        "mihomo" to "MetaCubeX/mihomo",
        "tgws" to "Flowseal/tg-ws-proxy",
        "byedpi" to "hufrea/byedpi",
        "zapret" to "Flowseal/zapret-discord-youtube",
        "pwdtt" to "Ivan4537/WDTT-Plus"
    )

    private fun releasesUrlFor(id: String, latest: Boolean = false): String {
        val repo = REPO_BY_ID[id].orEmpty()
        if (repo.isBlank()) return ""
        return if (latest) "https://github.com/$repo/releases/latest" else "https://github.com/$repo/releases"
    }

    /** Мгновенный список версий без файлового I/O на холодном старте (реальные версии подтягиваются в IO-потоке). */
    fun fastPlaceholderModules(): List<DesktopModuleVersionItem> = listOf(
        DesktopModuleVersionItem(id = "mihomo", title = "mihomo", currentVersion = DEFAULT_MIHOMO_VERSION, releaseUrl = releasesUrlFor("mihomo")),
        DesktopModuleVersionItem(id = "tgws", title = "tg-ws", currentVersion = DEFAULT_TGWS_VERSION, releaseUrl = releasesUrlFor("tgws")),
        DesktopModuleVersionItem(id = "byedpi", title = "byedpi", currentVersion = DEFAULT_BYEDPI_VERSION, releaseUrl = releasesUrlFor("byedpi")),
        DesktopModuleVersionItem(id = "zapret", title = "zapret", currentVersion = DEFAULT_ZAPRET_VERSION, canSelfUpdate = true, releaseUrl = releasesUrlFor("zapret")),
        DesktopModuleVersionItem(id = "pwdtt", title = "wdtt-plus", currentVersion = DEFAULT_PWDTT_VERSION, releaseUrl = releasesUrlFor("pwdtt"))
    )

    private fun readBundledManifest(): Map<String, String> {
        val candidates = listOf(
            File(DesktopDirs.appDir, "bin/modules.version.json"),
            File(DesktopDirs.appDir, "modules.version.json")
        )
        val file = candidates.firstOrNull { it.exists() && it.isFile } ?: return emptyMap()
        return runCatching {
            val j = JSONObject(file.readText(Charsets.UTF_8))
            buildMap {
                j.keys().forEach { k ->
                    val v = j.optString(k, "").trim().removePrefix("v").removePrefix("V")
                    if (v.isNotBlank()) put(k, v)
                }
            }
        }.getOrDefault(emptyMap())
    }

    private fun cleanVer(raw: String, fallback: String): String {
        val s = raw.trim().removePrefix("v").removePrefix("V")
        val m = Regex("""(d+(?:.d+){0,2})""").find(s)
        return m?.groupValues?.getOrNull(1) ?: s.ifBlank { fallback }
    }

    fun initialModules(zapretManager: ZapretManager, zapretDir: File, coreInfo: String = ""): List<DesktopModuleVersionItem> {
        val manifest = readBundledManifest()
        val mihomoFromCore = Regex("""v?(d+.d+.d+)""").find(coreInfo)?.groupValues?.getOrNull(1).orEmpty()
        val mihomoCur = cleanVer(mihomoFromCore.ifBlank { manifest["mihomo"].orEmpty() }, DEFAULT_MIHOMO_VERSION)
        val tgwsCur = cleanVer(manifest["tgws"].orEmpty(), DEFAULT_TGWS_VERSION)
        val byedpiCur = cleanVer(manifest["byedpi"].orEmpty(), DEFAULT_BYEDPI_VERSION)
        val zapretRaw = zapretManager.readInstalledVersion(zapretDir)
        val zapretCur = if (zapretRaw.firstOrNull()?.isDigit() == true) cleanVer(zapretRaw, DEFAULT_ZAPRET_VERSION) else DEFAULT_ZAPRET_VERSION
        val pwdttCur = cleanVer(manifest["pwdtt"].orEmpty(), DEFAULT_PWDTT_VERSION)

        return listOf(
            DesktopModuleVersionItem(id = "mihomo", title = "mihomo", currentVersion = mihomoCur, releaseUrl = releasesUrlFor("mihomo")),
            DesktopModuleVersionItem(id = "tgws", title = "tg-ws", currentVersion = tgwsCur, releaseUrl = releasesUrlFor("tgws")),
            DesktopModuleVersionItem(id = "byedpi", title = "byedpi", currentVersion = byedpiCur, releaseUrl = releasesUrlFor("byedpi")),
            DesktopModuleVersionItem(id = "zapret", title = "zapret", currentVersion = zapretCur, canSelfUpdate = true, releaseUrl = releasesUrlFor("zapret")),
            DesktopModuleVersionItem(id = "pwdtt", title = "wdtt-plus", currentVersion = pwdttCur, releaseUrl = releasesUrlFor("pwdtt"))
        )
    }

    private fun fetchLatestReleaseTag(repoPath: String): Result<Pair<String, String>> {
        return DesktopUpdateManager.fetchLatestGitHubTagWithFailover(repoPath).map { (tag, htmlUrl, _) ->
            tag.removePrefix("v").removePrefix("V") to htmlUrl
        }
    }

    private fun compareSemver(a: String, b: String): Int {
        val pa = a.removePrefix("v").removePrefix("V").split('.').map { it.takeWhile(Char::isDigit).toIntOrNull() ?: 0 }
        val pb = b.removePrefix("v").removePrefix("V").split('.').map { it.takeWhile(Char::isDigit).toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(pa.size, pb.size)) {
            val da = pa.getOrElse(i) { 0 }
            val db = pb.getOrElse(i) { 0 }
            if (da != db) return da.compareTo(db)
        }
        return 0
    }

    fun checkAllModules(zapretManager: ZapretManager, zapretDir: File, coreInfo: String = ""): List<DesktopModuleVersionItem> {
        val base = initialModules(zapretManager, zapretDir, coreInfo)
        return base.map { item ->
            if (item.id == "zapret") {
                val zInfo = zapretManager.checkLatestVersion(zapretDir)
                val instClean = if (zInfo.installedVersion.firstOrNull()?.isDigit() == true) {
                    cleanVer(zInfo.installedVersion, item.currentVersion)
                } else item.currentVersion
                val failed = zInfo.latestVersion.isBlank()
                val latestClean = zInfo.latestVersion.removePrefix("v").removePrefix("V").ifBlank { instClean }
                val hasUpd = !failed && zInfo.hasUpdate && latestClean.isNotBlank() && latestClean != instClean
                item.copy(
                    currentVersion = instClean,
                    latestVersion = latestClean,
                    hasUpdate = hasUpd,
                    canSelfUpdate = true,
                    checked = !failed,
                    releaseUrl = releasesUrlFor("zapret", latest = hasUpd),
                    errorMsg = if (failed) zInfo.message.ifBlank { "Ошибка проверки" } else ""
                )
            } else {
                val repo = REPO_BY_ID[item.id].orEmpty()
                val res = if (repo.isNotBlank()) fetchLatestReleaseTag(repo) else Result.failure(IllegalStateException("Нет репозитория"))
                res.fold(
                    onSuccess = { (tag, htmlUrl) ->
                        val latestClean = if (tag.isNotBlank()) cleanVer(tag, item.currentVersion) else item.currentVersion
                        val newer = tag.isNotBlank() && compareSemver(latestClean, item.currentVersion) > 0
                        item.copy(
                            latestVersion = latestClean,
                            hasUpdate = newer,
                            checked = true,
                            releaseUrl = htmlUrl.ifBlank { releasesUrlFor(item.id, latest = newer) },
                            errorMsg = ""
                        )
                    },
                    onFailure = { err ->
                        item.copy(
                            latestVersion = item.currentVersion,
                            hasUpdate = false,
                            checked = false,
                            releaseUrl = releasesUrlFor(item.id, latest = false),
                            errorMsg = err.message ?: "Ошибка проверки"
                        )
                    }
                )
            }
        }
    }
}

data class DesktopProfileEntry(
    val id: String,
    val name: String,
    val configYaml: String,
    val updatedAt: Long = System.currentTimeMillis(),
    val deviceNames: List<String> = emptyList(),
    val networkTrigger: String = "any",
    val wifiSsids: List<String> = emptyList(),
    val overrideRulesYaml: String = "",
    val overrideProxiesYaml: String = "",
    val routingModeOverride: String = "",
    val dnsModeOverride: String = "",
    val globalProxyOverride: String = "",
    val wdttLinkOverride: String = "",
    val wdttLastWorkingLink: String = "",
    val wdttLastWorkingDeviceId: String = ""
)

data class DesktopSubscriptionEntry(
    val id: String,
    val name: String,
    val url: String,
    val lastUpdated: Long = 0L,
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

data class DesktopSubscriptionApplyResult(
    val subscription: DesktopSubscriptionEntry,
    val mergedYaml: String,
    val groupName: String
)

data class DesktopProxyPatchEntry(
    val proxyName: String,
    val profileKey: String,
    val profileLabel: String,
    val proxyYamlBlock: String,
    val updatedAtMs: Long = System.currentTimeMillis()
)

data class DesktopYamlSnapshot(
    val id: String,
    val label: String,
    val timestamp: String,
    val yaml: String,
    val isNamed: Boolean = false,
    val updatedAtMs: Long = 0L
)

data class DesktopNamedVersionsMergeResult(
    val changed: Boolean = false,
    val activeNamedKey: String? = null,
    val activeNamedTitle: String? = null,
    val updatedActiveYaml: String? = null,
    val updatedActiveVersionId: String? = null
)

data class DesktopSyncHistoryEntry(
    val timestampMs: Long,
    val profileName: String,
    val deviceName: String,
    val platform: String = if (DesktopPlatform.isWindows) "windows" else "linux"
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

object DesktopStoreManager {
    const val MAX_SYNC_HISTORY = 50
    const val REFERENCE_VERSION_ID = "__reference_default__"
    const val SMART_RULES_VERSION_PREFIX = "Автоматическое улучшение:"
    private val profilesFile: File get() = File(DesktopDirs.dataDir, "profiles.json")
    private val subsFile: File get() = File(DesktopDirs.dataDir, "subscriptions.json")
    private val historyFile: File get() = File(DesktopDirs.dataDir, "yaml_history.json")
    private val activeVersionFile: File get() = File(DesktopDirs.dataDir, "yaml_active_version.txt")
    private val lastManualVersionFile: File get() = File(DesktopDirs.dataDir, "yaml_last_manual_version.txt")
    private val proxyPatchesFile: File get() = File(DesktopDirs.dataDir, "proxy_patches.json")
    private val syncHistoryFile: File get() = File(DesktopDirs.dataDir, "sync_history.json")
    private val deletedNamedVersionsFile: File get() = File(DesktopDirs.dataDir, "deleted_named_versions.json")

    fun loadSyncHistory(): List<DesktopSyncHistoryEntry> {
        if (!syncHistoryFile.exists()) return emptyList()
        return runCatching {
            parseSyncHistoryArray(JSONArray(syncHistoryFile.readText(Charsets.UTF_8)))
        }.getOrDefault(emptyList())
    }

    fun saveSyncHistory(entries: List<DesktopSyncHistoryEntry>) {
        val trimmed = entries.take(MAX_SYNC_HISTORY)
        syncHistoryFile.writeText(serializeSyncHistoryArray(trimmed).toString(2), Charsets.UTF_8)
    }

    fun serializeSyncHistoryArray(entries: List<DesktopSyncHistoryEntry>): JSONArray {
        val arr = JSONArray()
        entries.take(MAX_SYNC_HISTORY).forEach { e ->
            arr.put(JSONObject().apply {
                put("timestampMs", e.timestampMs)
                put("profileName", e.profileName)
                put("deviceName", e.deviceName)
                put("platform", e.platform)
            })
        }
        return arr
    }

    fun parseSyncHistoryArray(arr: JSONArray?): List<DesktopSyncHistoryEntry> {
        if (arr == null) return emptyList()
        val out = mutableListOf<DesktopSyncHistoryEntry>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val ts = o.optLong("timestampMs", 0L)
            val prof = o.optString("profileName", "").trim()
            val dev = o.optString("deviceName", "").trim()
            val plat = o.optString("platform", "").trim().ifBlank { "unknown" }
            if (ts > 0L && (prof.isNotEmpty() || dev.isNotEmpty())) {
                out.add(DesktopSyncHistoryEntry(ts, prof, dev, plat))
            }
        }
        return dedupAndLimitSyncHistory(out)
    }

    private fun dedupAndLimitSyncHistory(list: List<DesktopSyncHistoryEntry>): List<DesktopSyncHistoryEntry> {
        return list
            .sortedByDescending { it.timestampMs }
            .fold(mutableListOf<DesktopSyncHistoryEntry>()) { acc, item ->
                val dup = acc.any {
                    it.actorLabel.equals(item.actorLabel, ignoreCase = true) &&
                        kotlin.math.abs(it.timestampMs - item.timestampMs) < 1500L
                }
                if (!dup) acc.add(item)
                acc
            }
            .take(MAX_SYNC_HISTORY)
    }

    fun recordSyncHistoryModification(
        profileName: String,
        deviceName: String,
        timestampMs: Long = System.currentTimeMillis(),
        existingExternal: List<DesktopSyncHistoryEntry> = emptyList()
    ): List<DesktopSyncHistoryEntry> {
        val base = dedupAndLimitSyncHistory(existingExternal + loadSyncHistory())
        val entry = DesktopSyncHistoryEntry(
            timestampMs = timestampMs,
            profileName = profileName.trim(),
            deviceName = deviceName.trim(),
            platform = if (DesktopPlatform.isWindows) "windows" else "linux"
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
        val finalHistory = dedupAndLimitSyncHistory(combined)
        saveSyncHistory(finalHistory)
        return finalHistory
    }

    fun mergeAndSaveExternalSyncHistory(incoming: List<DesktopSyncHistoryEntry>): List<DesktopSyncHistoryEntry> {
        val merged = dedupAndLimitSyncHistory(incoming + loadSyncHistory())
        saveSyncHistory(merged)
        return merged
    }

    fun loadProxyPatches(): List<DesktopProxyPatchEntry> {
        if (!proxyPatchesFile.exists()) return emptyList()
        return runCatching {
            parseProxyPatchesArray(JSONArray(proxyPatchesFile.readText(Charsets.UTF_8)))
        }.getOrDefault(emptyList())
    }

    fun saveProxyPatches(patches: List<DesktopProxyPatchEntry>) {
        proxyPatchesFile.writeText(serializeProxyPatchesArray(patches).toString(2), Charsets.UTF_8)
    }

    fun serializeProxyPatchesArray(patches: List<DesktopProxyPatchEntry>): JSONArray {
        val arr = JSONArray()
        patches.forEach { p ->
            arr.put(JSONObject().apply {
                put("proxyName", p.proxyName)
                put("profileKey", p.profileKey)
                put("profileLabel", p.profileLabel)
                put("proxyYamlBlock", p.proxyYamlBlock)
                put("updatedAtMs", p.updatedAtMs)
            })
        }
        return arr
    }

    fun parseProxyPatchesArray(arr: JSONArray): List<DesktopProxyPatchEntry> {
        val out = mutableListOf<DesktopProxyPatchEntry>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val proxyName = o.optString("proxyName").trim()
            val profileKey = o.optString("profileKey").trim()
            val block = o.optString("proxyYamlBlock").trimEnd()
            if (proxyName.isNotEmpty() && profileKey.isNotEmpty() && block.isNotBlank()) {
                out.add(
                    DesktopProxyPatchEntry(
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

    fun upsertProxyPatch(
        current: List<DesktopProxyPatchEntry>,
        proxyName: String,
        profileKey: String,
        profileLabel: String,
        proxyYamlBlock: String
    ): List<DesktopProxyPatchEntry> {
        val cleanProxy = proxyName.trim()
        val cleanKey = profileKey.trim()
        val cleanBlock = DesktopYamlHelper.enforceProxyBlockName(proxyYamlBlock, cleanProxy)
        val filtered = current.filterNot {
            it.proxyName.equals(cleanProxy, ignoreCase = true) && it.profileKey.equals(cleanKey, ignoreCase = true)
        }
        val next = filtered + DesktopProxyPatchEntry(
            proxyName = cleanProxy,
            profileKey = cleanKey,
            profileLabel = profileLabel.trim().ifBlank { cleanKey },
            proxyYamlBlock = cleanBlock,
            updatedAtMs = System.currentTimeMillis()
        )
        saveProxyPatches(next)
        return next
    }

    fun deleteProxyPatch(
        current: List<DesktopProxyPatchEntry>,
        proxyName: String,
        profileKey: String
    ): List<DesktopProxyPatchEntry> {
        val next = current.filterNot {
            it.proxyName.equals(proxyName.trim(), ignoreCase = true) && it.profileKey.equals(profileKey.trim(), ignoreCase = true)
        }
        saveProxyPatches(next)
        return next
    }

    fun mergeAndSaveProxyPatches(incoming: List<DesktopProxyPatchEntry>): List<DesktopProxyPatchEntry> {
        val byComposite = linkedMapOf<String, DesktopProxyPatchEntry>()
        loadProxyPatches().forEach { p ->
            byComposite["${p.proxyName.lowercase(Locale.US)}::${p.profileKey.lowercase(Locale.US)}"] = p
        }
        incoming.forEach { inc ->
            val k = "${inc.proxyName.lowercase(Locale.US)}::${inc.profileKey.lowercase(Locale.US)}"
            val prev = byComposite[k]
            if (prev == null || inc.updatedAtMs >= prev.updatedAtMs) {
                byComposite[k] = inc
            }
        }
        val merged = byComposite.values.toList()
        saveProxyPatches(merged)
        return merged
    }

    fun exportProxyPatchesJson(patches: List<DesktopProxyPatchEntry>): String {
        return JSONObject().apply {
            put("format", "mwExtendedRoutes-proxy-patches")
            put("schemaVersion", 1)
            put("exportedAtMs", System.currentTimeMillis())
            put("proxyPatches", serializeProxyPatchesArray(patches))
        }.toString(2)
    }

    fun importProxyPatchesJson(rawJson: String): Result<List<DesktopProxyPatchEntry>> = runCatching {
        val trimmed = rawJson.trim()
        val arr = if (trimmed.startsWith("[")) {
            JSONArray(trimmed)
        } else {
            val obj = JSONObject(trimmed)
            obj.optJSONArray("proxyPatches") ?: error("В файле не найден массив proxyPatches")
        }
        val parsed = parseProxyPatchesArray(arr)
        require(parsed.isNotEmpty()) { "В файле нет ни одного точечного патча прокси" }
        mergeAndSaveProxyPatches(parsed)
    }

    /**
     * Применяет все зарезервированные версии прокси, подходящие для данного профиля (по ID, имени профиля или имени устройства).
     * Возвращает пару (обновлённый YAML, список применённых имён прокси).
     */
    fun applyProxyPatchesForProfile(
        yaml: String,
        patches: List<DesktopProxyPatchEntry>,
        profileId: String,
        profileName: String,
        deviceName: String
    ): Pair<String, List<String>> {
        if (patches.isEmpty()) return yaml to emptyList()
        val keys = listOf(profileId.trim(), profileName.trim(), deviceName.trim())
            .filter { it.isNotEmpty() }
        if (keys.isEmpty()) return yaml to emptyList()
        val byProxy = patches.groupBy { it.proxyName.lowercase(Locale.US) }
        var updated = yaml
        val applied = mutableListOf<String>()
        for ((_, variants) in byProxy) {
            val matched = keys.firstNotNullOfOrNull { k ->
                variants.firstOrNull {
                    it.profileKey.equals(k, ignoreCase = true) || it.profileLabel.equals(k, ignoreCase = true)
                }
            } ?: continue
            updated = DesktopYamlHelper.replaceOrUpsertProxyBlock(updated, matched.proxyName, matched.proxyYamlBlock)
            applied.add(matched.proxyName)
        }
        return updated to applied
    }

    private fun defaultProfileTitle(): String {
        val savedDevName = runCatching { DesktopSettingsStore.load().deviceName.trim() }.getOrNull()
        val dev = savedDevName?.takeIf { it.isNotEmpty() } ?: DesktopSettings.defaultDeviceName()
        return "Профиль $dev"
    }

    fun loadProfiles(currentYaml: String): List<DesktopProfileEntry> {
        val defTitle = defaultProfileTitle()
        if (!profilesFile.exists()) {
            val def = listOf(DesktopProfileEntry("desktop-default", defTitle, currentYaml))
            saveProfiles(def)
            return def
        }
        return runCatching {
            val arr = JSONArray(profilesFile.readText(Charsets.UTF_8))
            var migratedLegacyDefault = false
            val list = (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val devArr = o.optJSONArray("deviceNames")
                val devs = if (devArr != null) {
                    (0 until devArr.length()).mapNotNull { devArr.optString(it).trim().takeIf(String::isNotBlank) }.distinct()
                } else emptyList()
                val ssidArr = o.optJSONArray("wifiSsids")
                val ssids = if (ssidArr != null) {
                    (0 until ssidArr.length()).mapNotNull { ssidArr.optString(it).trim().takeIf(String::isNotBlank) }.distinct()
                } else emptyList()
                val id = o.optString("id", "profile-$i")
                val rawName = o.optString("name", "Профиль #${i + 1}")
                val effectiveName = if (id == "desktop-default" && (rawName == "Основной профиль" || rawName == "Основной")) {
                    migratedLegacyDefault = true
                    defTitle
                } else {
                    rawName
                }
                DesktopProfileEntry(
                    id = id,
                    name = effectiveName,
                    configYaml = o.optString("configYaml", currentYaml),
                    updatedAt = o.optLong("updatedAt", System.currentTimeMillis()),
                    deviceNames = devs,
                    networkTrigger = o.optString("networkTrigger", "any").ifBlank { "any" },
                    wifiSsids = ssids,
                    overrideRulesYaml = o.optString("overrideRulesYaml", ""),
                    overrideProxiesYaml = o.optString("overrideProxiesYaml", ""),
                    routingModeOverride = o.optString("routingModeOverride", ""),
                    dnsModeOverride = o.optString("dnsModeOverride", ""),
                    globalProxyOverride = o.optString("globalProxyOverride", ""),
                    wdttLinkOverride = o.optString("wdttLinkOverride", "").trim(),
                    wdttLastWorkingLink = o.optString("wdttLastWorkingLink", "").trim(),
                    wdttLastWorkingDeviceId = o.optString("wdttLastWorkingDeviceId", "").trim()
                )
            }
            if (migratedLegacyDefault && list.isNotEmpty()) {
                saveProfiles(list)
            }
            list.ifEmpty { listOf(DesktopProfileEntry("desktop-default", defTitle, currentYaml)) }
        }.getOrElse { listOf(DesktopProfileEntry("desktop-default", defTitle, currentYaml)) }
    }

    fun saveProfiles(profiles: List<DesktopProfileEntry>) {
        val arr = JSONArray()
        profiles.forEach { p ->
            arr.put(JSONObject().apply {
                put("id", p.id)
                put("name", p.name)
                put("configYaml", p.configYaml)
                put("updatedAt", p.updatedAt)
                put("deviceNames", JSONArray(p.deviceNames))
                put("networkTrigger", p.networkTrigger)
                put("wifiSsids", JSONArray(p.wifiSsids))
                if (p.overrideRulesYaml.isNotBlank()) put("overrideRulesYaml", p.overrideRulesYaml)
                if (p.overrideProxiesYaml.isNotBlank()) put("overrideProxiesYaml", p.overrideProxiesYaml)
                if (p.routingModeOverride.isNotBlank()) put("routingModeOverride", p.routingModeOverride)
                if (p.dnsModeOverride.isNotBlank()) put("dnsModeOverride", p.dnsModeOverride)
                if (p.globalProxyOverride.isNotBlank()) put("globalProxyOverride", p.globalProxyOverride)
                if (p.wdttLinkOverride.isNotBlank()) put("wdttLinkOverride", p.wdttLinkOverride)
                if (p.wdttLastWorkingLink.isNotBlank()) put("wdttLastWorkingLink", p.wdttLastWorkingLink)
                if (p.wdttLastWorkingDeviceId.isNotBlank()) put("wdttLastWorkingDeviceId", p.wdttLastWorkingDeviceId)
            })
        }
        profilesFile.writeText(arr.toString(2), Charsets.UTF_8)
    }

    fun loadSubscriptions(): List<DesktopSubscriptionEntry> {
        if (!subsFile.exists()) return emptyList()
        return runCatching {
            val arr = JSONArray(subsFile.readText(Charsets.UTF_8))
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val namesArr = o.optJSONArray("proxyNames")
                val names = if (namesArr != null) {
                    (0 until namesArr.length()).mapNotNull { idx -> namesArr.optString(idx).trim().takeIf(String::isNotBlank) }
                } else emptyList()
                DesktopSubscriptionEntry(
                    id = o.optString("id", UUID.randomUUID().toString()),
                    name = o.optString("name", "Подписка #${i + 1}"),
                    url = o.optString("url", ""),
                    lastUpdated = o.optLong("lastUpdated", 0L),
                    proxyCount = o.optInt("proxyCount", 0),
                    uploadBytes = o.optLong("uploadBytes", 0L),
                    downloadBytes = o.optLong("downloadBytes", 0L),
                    totalBytes = o.optLong("totalBytes", 0L),
                    expireEpochSec = o.optLong("expireEpochSec", 0L),
                    lastError = o.optString("lastError", ""),
                    proxyNames = names
                )
            }
        }.getOrDefault(emptyList())
    }

    fun saveSubscriptions(subs: List<DesktopSubscriptionEntry>) {
        val arr = JSONArray()
        subs.forEach { s ->
            arr.put(JSONObject().apply {
                put("id", s.id)
                put("name", s.name)
                put("url", s.url)
                put("lastUpdated", s.lastUpdated)
                put("proxyCount", s.proxyCount)
                put("uploadBytes", s.uploadBytes)
                put("downloadBytes", s.downloadBytes)
                put("totalBytes", s.totalBytes)
                put("expireEpochSec", s.expireEpochSec)
                put("lastError", s.lastError)
                put("proxyNames", JSONArray(s.proxyNames))
            })
        }
        subsFile.writeText(arr.toString(2), Charsets.UTF_8)
    }

    private fun subStartMarker(id: String): String = "# >>> mw-sub-start:$id"
    private fun subEndMarker(id: String): String = "# <<< mw-sub-end:$id"

    fun groupNameForSubscription(sub: DesktopSubscriptionEntry): String {
        val safe = sub.name.trim().replace(Regex("[^A-Za-zА-Яа-я0-9_.-]"), "_").trim('_').ifBlank { "Sub" }
        return if (safe.startsWith("Sub-", true)) safe else "Sub-$safe"
    }

    fun formatBytesShort(bytes: Long): String {
        if (bytes <= 0L) return "0 Б"
        val kb = 1024.0
        val mb = kb * 1024.0
        val gb = mb * 1024.0
        val tb = gb * 1024.0
        return when {
            bytes >= tb -> String.format(Locale.US, "%.2f ТБ", bytes / tb)
            bytes >= gb -> String.format(Locale.US, "%.1f ГБ", bytes / gb)
            bytes >= mb -> String.format(Locale.US, "%.0f МБ", bytes / mb)
            bytes >= kb -> String.format(Locale.US, "%.0f КБ", bytes / kb)
            else -> "$bytes Б"
        }
    }

    fun formatExpireDate(epochSec: Long): String {
        if (epochSec <= 0L) return ""
        return runCatching {
            SimpleDateFormat("dd.MM.yyyy", Locale.getDefault()).format(Date(epochSec * 1000L))
        }.getOrDefault("")
    }

    fun formatSubUpdated(ms: Long): String {
        if (ms <= 0L) return "не обновлялась"
        return runCatching {
            SimpleDateFormat("dd.MM HH:mm", Locale.getDefault()).format(Date(ms))
        }.getOrDefault("")
    }

    fun isSubscriptionExpiringSoon(sub: DesktopSubscriptionEntry): Boolean {
        if (sub.expireEpochSec <= 0L) return false
        val remainSec = sub.expireEpochSec - (System.currentTimeMillis() / 1000L)
        return remainSec <= 3L * 86400L
    }

    fun isSubscriptionQuotaLow(sub: DesktopSubscriptionEntry): Boolean {
        if (sub.totalBytes <= 0L) return false
        return sub.usedBytes.toDouble() / sub.totalBytes.toDouble() >= 0.85
    }

    private fun stripMarkedSubBlock(lines: MutableList<String>, subId: String): Int {
        val startM = subStartMarker(subId)
        val endM = subEndMarker(subId)
        val startIdx = lines.indexOfFirst { it.trim() == startM }
        if (startIdx < 0) return -1
        val endIdx = lines.indexOfFirst { it.trim() == endM }
        val removeEnd = if (endIdx >= startIdx) endIdx else startIdx
        for (i in removeEnd downTo startIdx) {
            lines.removeAt(i)
        }
        return startIdx
    }

    private fun replaceManagedSectionInYaml(
        fullYaml: String,
        rootSectionKey: String,
        subId: String,
        newBlockLines: List<String>
    ): String {
        val lines = fullYaml.replace("\r\n", "\n").lines().toMutableList()
        val startM = subStartMarker(subId)
        val endM = subEndMarker(subId)

        // Находим диапазон нужной корневой секции (proxies: или proxy-groups:)
        var secStart = lines.indexOfFirst { l ->
            l.isNotEmpty() && l[0] != ' ' && l[0] != '\t' && l.trim().startsWith("$rootSectionKey:")
        }
        if (secStart < 0) {
            if (newBlockLines.isEmpty()) return fullYaml
            if (lines.isNotEmpty() && lines.last().isNotBlank()) lines.add("")
            lines.add("$rootSectionKey:")
            secStart = lines.lastIndex
        }
        var secEnd = lines.size
        for (i in (secStart + 1) until lines.size) {
            val l = lines[i]
            val t = l.trim()
            if (l.isNotEmpty() && l[0] != ' ' && l[0] != '\t' && !t.startsWith("#") && t.contains(":")) {
                secEnd = i
                break
            }
        }
        // Удаляем старый управляемый блок именно внутри этой секции
        var insertAt = -1
        val subSliceStart = (secStart + 1 until secEnd).firstOrNull { lines[it].trim() == startM } ?: -1
        if (subSliceStart >= 0) {
            val subSliceEnd = (subSliceStart until secEnd).firstOrNull { lines[it].trim() == endM } ?: subSliceStart
            for (i in subSliceEnd downTo subSliceStart) {
                lines.removeAt(i)
                secEnd--
            }
            insertAt = subSliceStart
        }
        if (newBlockLines.isNotEmpty()) {
            val pos = if (insertAt >= 0) insertAt else {
                var p = secEnd
                while (p > secStart + 1 && lines[p - 1].isBlank()) p--
                p
            }
            val wrapped = buildList {
                add("  $startM")
                addAll(newBlockLines)
                add("  $endM")
            }
            lines.addAll(pos, wrapped)
        }
        return lines.joinToString("\n")
    }

    fun removeSubscriptionFromYaml(sub: DesktopSubscriptionEntry, currentYaml: String): String {
        var next = replaceManagedSectionInYaml(currentYaml, "proxies", sub.id, emptyList())
        next = replaceManagedSectionInYaml(next, "proxy-groups", sub.id, emptyList())
        return next
    }

    fun fetchAndMergeSubscription(
        sub: DesktopSubscriptionEntry,
        currentYaml: String
    ): Result<DesktopSubscriptionApplyResult> = runCatching {
        val conn = DesktopNetHelper.openConnectionWithFallback(
            startUrl = sub.url.trim(),
            headers = mapOf(
                "User-Agent" to "clash-verge/v2.0.0 mihomo/1.19",
                "Accept" to "*/*"
            ),
            connectTimeoutMs = 15_000,
            readTimeoutMs = 20_000
        )
        val userInfoHeader: String
        val body = try {
            val code = conn.responseCode
            userInfoHeader = conn.getHeaderField("subscription-userinfo")
                ?: conn.getHeaderField("Subscription-Userinfo")
                ?: ""
            if (code !in 200..299) error("HTTP $code при загрузке подписки")
            conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }.trim()
        } finally {
            conn.disconnect()
        }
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

        val decoded = if (!body.contains("proxies:") && !body.contains("://")) {
            runCatching { String(Base64.getDecoder().decode(body.replace("\\s".toRegex(), "")), Charsets.UTF_8) }.getOrDefault(body)
        } else body

        val extracted = mutableListOf<Pair<String, String>>()
        val seenNames = LinkedHashSet<String>()
        if (decoded.contains("proxies:")) {
            DesktopYamlHelper.parseProxyEntries(decoded).forEach { p ->
                val baseName = p.name.trim().ifBlank { "${sub.name}-${extracted.size + 1}" }
                if (seenNames.add(baseName.lowercase(Locale.US))) {
                    extracted.add(baseName to p.rawBlock.trimEnd())
                }
            }
        }
        if (extracted.isEmpty() && decoded.contains("://")) {
            decoded.lines().map { it.trim() }.filter { it.contains("://") }.forEach { uri ->
                val block = DesktopYamlHelper.buildProxyBlockFromUri(uri) ?: return@forEach
                val baseName = DesktopYamlHelper.extractProxyBlockName(block).ifBlank { "${sub.name}-${extracted.size + 1}" }
                if (seenNames.add(baseName.lowercase(Locale.US))) {
                    extracted.add(baseName to block.trimEnd())
                }
            }
        }
        require(extracted.isNotEmpty()) { "Не удалось распознать ни одного прокси (поддерживаются Clash YAML и Base64 URI)" }

        val proxyNames = extracted.map { it.first }
        val proxyLines = extracted.flatMap { (_, rawBlock) -> rawBlock.lines() }
        val grpName = groupNameForSubscription(sub)
        val groupLines = buildList {
            add("  - name: $grpName")
            add("    type: select")
            add("    proxies:")
            proxyNames.forEach { pn -> add("      - $pn") }
        }

        var updatedYaml = replaceManagedSectionInYaml(currentYaml, "proxies", sub.id, proxyLines)
        updatedYaml = replaceManagedSectionInYaml(updatedYaml, "proxy-groups", sub.id, groupLines)

        val updatedSub = sub.copy(
            lastUpdated = System.currentTimeMillis(),
            proxyCount = proxyNames.size,
            uploadBytes = upload,
            downloadBytes = download,
            totalBytes = total,
            expireEpochSec = expire,
            lastError = "",
            proxyNames = proxyNames
        )
        DesktopSubscriptionApplyResult(
            subscription = updatedSub,
            mergedYaml = updatedYaml,
            groupName = grpName
        )
    }

    fun updateGeoDatabases(onProgress: (String) -> Unit): Result<String> = runCatching {
        val files = listOf(
            "geoip.metadb" to "https://github.com/MetaCubeX/meta-rules-dat/releases/download/latest/geoip.metadb",
            "geosite.dat" to "https://github.com/MetaCubeX/meta-rules-dat/releases/download/latest/geosite.dat",
            "country.mmdb" to "https://github.com/MetaCubeX/meta-rules-dat/releases/download/latest/country.mmdb"
        )
        for ((name, url) in files) {
            onProgress("Скачивание $name...")
            val conn = DesktopNetHelper.openConnectionWithFallback(
                startUrl = url,
                headers = mapOf("User-Agent" to "mwExtendedRoutes-Desktop/${DesktopPlatform.appVersion}"),
                connectTimeoutMs = 15_000,
                readTimeoutMs = 35_000,
                preferLocalProxy = DesktopNetHelper.activeLocalMixedPort > 0
            )
            val tmp = File(DesktopDirs.dataDir, "$name.tmp")
            val target = File(DesktopDirs.dataDir, name)
            try {
                if (conn.responseCode !in 200..299) error("Ошибка HTTP ${conn.responseCode} для $name")
                conn.inputStream.use { inp -> FileOutputStream(tmp).use { inp.copyTo(it) } }
                if (tmp.length() <= 100 * 1024L) {
                    tmp.delete()
                    error("Файл $name повреждён или слишком мал (< 100 КБ)")
                }
                if (target.exists()) target.delete()
                if (!tmp.renameTo(target)) {
                    tmp.copyTo(target, overwrite = true)
                    tmp.delete()
                }
            } catch (e: Throwable) {
                runCatching { tmp.delete() }
                throw e
            } finally {
                conn.disconnect()
            }
        }
        "Geo-базы (geoip.metadb, geosite.dat, country.mmdb) успешно обновлены"
    }

    fun geoStatusSummary(): String {
        val names = listOf("geoip.metadb", "geosite.dat", "country.mmdb")
        val present = names.mapNotNull { n ->
            val f = File(DesktopDirs.dataDir, n)
            if (f.exists() && f.length() > 0) "$n (${String.format(Locale.US, "%.1f", f.length() / (1024.0 * 1024.0))} МБ)" else null
        }
        return if (present.isEmpty()) "Geo-базы ещё не скачаны" else present.joinToString(" · ")
    }

    private fun parseSnapshotTimestampMs(timestamp: String): Long {
        if (timestamp.isBlank()) return 0L
        return runCatching {
            SimpleDateFormat("dd.MM.yyyy HH:mm:ss", Locale.getDefault()).parse(timestamp)?.time ?: 0L
        }.getOrDefault(0L)
    }

    private fun formatSnapshotTimestamp(ms: Long): String {
        val safe = if (ms > 0L) ms else System.currentTimeMillis()
        return SimpleDateFormat("dd.MM.yyyy HH:mm:ss", Locale.getDefault()).format(Date(safe))
    }

    fun isManualNamedSnapshot(s: DesktopYamlSnapshot): Boolean =
        s.isNamed && !s.label.startsWith(SMART_RULES_VERSION_PREFIX)

    fun resolveActiveManualNamedSnapshot(): DesktopYamlSnapshot? {
        val list = loadYamlHistory()
        val activeId = loadActiveVersionId()
        if (!activeId.isNullOrBlank()) {
            val active = list.firstOrNull { it.id == activeId }
            if (active != null && isManualNamedSnapshot(active)) return active
        }
        val lastManualId = loadLastManualVersionId()
        if (!lastManualId.isNullOrBlank()) {
            val manual = list.firstOrNull { it.id == lastManualId }
            if (manual != null && isManualNamedSnapshot(manual)) return manual
        }
        return null
    }

    private fun titleTombstoneKey(label: String): String =
        "title:" + label.trim().lowercase(Locale.US)

    private fun loadDeletedNamedVersions(): MutableMap<String, Long> {
        if (!deletedNamedVersionsFile.exists()) return linkedMapOf()
        return runCatching {
            val obj = JSONObject(deletedNamedVersionsFile.readText(Charsets.UTF_8))
            val out = linkedMapOf<String, Long>()
            val cutoff = System.currentTimeMillis() - 90L * 24L * 3600L * 1000L
            val keys = obj.keys()
            while (keys.hasNext()) {
                val k = keys.next().trim()
                val ts = obj.optLong(k, 0L)
                if (k.isNotEmpty() && ts >= cutoff) out[k] = ts
            }
            out
        }.getOrDefault(linkedMapOf())
    }

    private fun saveDeletedNamedVersions(map: Map<String, Long>) {
        val cutoff = System.currentTimeMillis() - 90L * 24L * 3600L * 1000L
        val trimmed = map.entries
            .filter { it.key.isNotBlank() && it.value >= cutoff }
            .sortedByDescending { it.value }
            .take(200)
        val obj = JSONObject()
        trimmed.forEach { (k, v) -> obj.put(k, v) }
        runCatching { deletedNamedVersionsFile.writeText(obj.toString(2), Charsets.UTF_8) }
    }

    private fun clearNamedTombstones(id: String?, label: String?) {
        val map = loadDeletedNamedVersions()
        if (map.isEmpty()) return
        var changed = false
        if (!id.isNullOrBlank() && map.remove(id.trim()) != null) changed = true
        if (!label.isNullOrBlank() && map.remove(titleTombstoneKey(label)) != null) changed = true
        if (changed) saveDeletedNamedVersions(map)
    }

    private fun recordNamedTombstone(id: String, label: String, nowMs: Long = System.currentTimeMillis()) {
        val map = loadDeletedNamedVersions()
        if (id.isNotBlank()) map[id.trim()] = maxOf(map[id.trim()] ?: 0L, nowMs)
        if (label.isNotBlank()) {
            val tk = titleTombstoneKey(label)
            map[tk] = maxOf(map[tk] ?: 0L, nowMs)
        }
        saveDeletedNamedVersions(map)
    }

    fun serializeSharedNamedVersionsArray(): JSONArray {
        val arr = JSONArray()
        loadYamlHistory()
            .filter { isManualNamedSnapshot(it) }
            .forEach { s ->
                val parts = DesktopYamlHelper.splitYamlInto3Parts(s.yaml)
                val tsMs = if (s.updatedAtMs > 0L) s.updatedAtMs else parseSnapshotTimestampMs(s.timestamp)
                arr.put(JSONObject().apply {
                    put("syncKey", s.id)
                    put("title", s.label)
                    put("yaml", s.yaml)
                    put("baseYaml", parts.first)
                    put("proxiesYaml", parts.second)
                    put("rulesYaml", parts.third)
                    put("updatedAtMs", tsMs)
                })
            }
        return arr
    }

    fun serializeDeletedNamedVersionsObject(): JSONObject {
        val obj = JSONObject()
        loadDeletedNamedVersions().forEach { (k, v) -> obj.put(k, v) }
        return obj
    }

    fun mergeSharedNamedVersions(
        incomingArr: JSONArray?,
        incomingDeletedObj: JSONObject?
    ): DesktopNamedVersionsMergeResult {
        if (incomingArr == null && incomingDeletedObj == null) {
            val active = resolveActiveManualNamedSnapshot()
            return DesktopNamedVersionsMergeResult(
                changed = false,
                activeNamedKey = active?.id,
                activeNamedTitle = active?.label
            )
        }
        val tombstones = loadDeletedNamedVersions()
        var tombstonesChanged = false
        if (incomingDeletedObj != null) {
            val keys = incomingDeletedObj.keys()
            while (keys.hasNext()) {
                val k = keys.next().trim()
                val ts = incomingDeletedObj.optLong(k, 0L)
                if (k.isNotEmpty() && ts > (tombstones[k] ?: 0L)) {
                    tombstones[k] = ts
                    tombstonesChanged = true
                }
            }
        }
        if (tombstonesChanged) {
            saveDeletedNamedVersions(tombstones)
        }

        val current = loadYamlHistory().toMutableList()
        val localActive = resolveActiveManualNamedSnapshot()
        var listChanged = false
        var updatedActiveYaml: String? = null
        var updatedActiveVersionId: String? = null
        var activeTitle = localActive?.label
        var activeKey = localActive?.id

        // 1. Применяем tombstones к локальным именованным версиям (без изменения текущего рабочего конфига!)
        if (tombstones.isNotEmpty()) {
            val iter = current.iterator()
            while (iter.hasNext()) {
                val snap = iter.next()
                if (!isManualNamedSnapshot(snap)) continue
                val snapTs = if (snap.updatedAtMs > 0L) snap.updatedAtMs else parseSnapshotTimestampMs(snap.timestamp)
                val delTs = maxOf(tombstones[snap.id] ?: 0L, tombstones[titleTombstoneKey(snap.label)] ?: 0L)
                if (delTs > snapTs) {
                    iter.remove()
                    listChanged = true
                    if (loadActiveVersionId() == snap.id) saveActiveVersionId(null, preserveLastManual = true)
                    if (loadLastManualVersionId() == snap.id) {
                        runCatching { if (lastManualVersionFile.exists()) lastManualVersionFile.delete() }
                    }
                }
            }
        }

        // 2. Мержим входящие именованные версии (по syncKey или по названию без учёта регистра)
        if (incomingArr != null) {
            for (i in 0 until incomingArr.length()) {
                val o = incomingArr.optJSONObject(i) ?: continue
                val incTitle = o.optString("title", "").replace('\n', ' ').replace('\r', ' ').trim().take(240)
                if (incTitle.isEmpty() || incTitle.startsWith(SMART_RULES_VERSION_PREFIX)) continue
                val incYamlRaw = o.optString("yaml", "").trim().ifBlank {
                    val p1 = o.optString("baseYaml", "").trim()
                    val p2 = o.optString("proxiesYaml", "").trim()
                    val p3 = o.optString("rulesYaml", "").trim()
                    if (p1.isNotEmpty() || p2.isNotEmpty() || p3.isNotEmpty()) {
                        DesktopYamlHelper.mergeYaml3Parts(p1, p2, p3)
                    } else ""
                }
                if (incYamlRaw.isBlank()) continue
                val incYaml = DesktopYamlHelper.normalizeYaml(incYamlRaw)
                val incKey = o.optString("syncKey", "").trim().ifBlank { UUID.randomUUID().toString() }
                val incTs = o.optLong("updatedAtMs", 0L).let { if (it > 0L) it else System.currentTimeMillis() }

                val delTs = maxOf(tombstones[incKey] ?: 0L, tombstones[titleTombstoneKey(incTitle)] ?: 0L)
                if (delTs > incTs) continue

                val existingIdx = current.indexOfFirst { s ->
                    isManualNamedSnapshot(s) && (s.id == incKey || s.label.trim().equals(incTitle, ignoreCase = true))
                }
                if (existingIdx >= 0) {
                    val prev = current[existingIdx]
                    val prevTs = if (prev.updatedAtMs > 0L) prev.updatedAtMs else parseSnapshotTimestampMs(prev.timestamp)
                    val prevNorm = DesktopYamlHelper.normalizeYaml(prev.yaml)
                    val isLocalActive = localActive != null && (prev.id == localActive.id || prev.label.trim().equals(localActive.label.trim(), ignoreCase = true))
                    if (incTs > prevTs || (incTs == prevTs && incYaml != prevNorm) || (prev.id != incKey && incTs >= prevTs)) {
                        val mergedSnap = prev.copy(
                            id = incKey,
                            label = incTitle,
                            timestamp = formatSnapshotTimestamp(incTs),
                            yaml = incYaml,
                            isNamed = true,
                            updatedAtMs = incTs
                        )
                        current[existingIdx] = mergedSnap
                        listChanged = true
                        if (isLocalActive) {
                            if (prev.id != incKey) {
                                if (loadActiveVersionId() == prev.id) saveActiveVersionId(incKey, preserveLastManual = true)
                                if (loadLastManualVersionId() == prev.id) {
                                    runCatching { lastManualVersionFile.writeText(incKey, Charsets.UTF_8) }
                                }
                            }
                            activeKey = incKey
                            activeTitle = incTitle
                            if (incYaml != prevNorm) {
                                updatedActiveYaml = incYaml
                                updatedActiveVersionId = incKey
                            }
                        }
                    }
                } else {
                    current.add(
                        0,
                        DesktopYamlSnapshot(
                            id = incKey,
                            label = incTitle,
                            timestamp = formatSnapshotTimestamp(incTs),
                            yaml = incYaml,
                            isNamed = true,
                            updatedAtMs = incTs
                        )
                    )
                    listChanged = true
                }
            }
        }

        if (listChanged) {
            val named = current.filter { it.isNamed }.sortedByDescending {
                if (it.updatedAtMs > 0L) it.updatedAtMs else parseSnapshotTimestampMs(it.timestamp)
            }
            val auto = current.filter { !it.isNamed }.take(25)
            saveYamlHistoryList(named + auto)
        }

        return DesktopNamedVersionsMergeResult(
            changed = listChanged,
            activeNamedKey = activeKey,
            activeNamedTitle = activeTitle,
            updatedActiveYaml = updatedActiveYaml,
            updatedActiveVersionId = updatedActiveVersionId
        )
    }

    fun loadYamlHistory(): List<DesktopYamlSnapshot> {
        if (!historyFile.exists()) return emptyList()
        return runCatching {
            val arr = JSONArray(historyFile.readText(Charsets.UTF_8))
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val tsStr = o.optString("timestamp", "")
                val tsMs = o.optLong("updatedAtMs", 0L).let { if (it > 0L) it else parseSnapshotTimestampMs(tsStr) }
                DesktopYamlSnapshot(
                    id = o.optString("id", "snap-$i"),
                    label = o.optString("label", "Сохранение"),
                    timestamp = tsStr,
                    yaml = o.optString("yaml", ""),
                    isNamed = o.optBoolean("isNamed", false),
                    updatedAtMs = tsMs
                )
            }
        }.getOrDefault(emptyList())
    }

    private fun saveYamlHistoryList(list: List<DesktopYamlSnapshot>) {
        val arr = JSONArray()
        list.forEach { s ->
            val tsMs = if (s.updatedAtMs > 0L) s.updatedAtMs else parseSnapshotTimestampMs(s.timestamp)
            arr.put(JSONObject().apply {
                put("id", s.id)
                put("label", s.label)
                put("timestamp", s.timestamp)
                put("yaml", s.yaml)
                put("isNamed", s.isNamed)
                put("updatedAtMs", tsMs)
            })
        }
        runCatching { historyFile.writeText(arr.toString(2), Charsets.UTF_8) }
    }

    fun loadActiveVersionId(): String? {
        if (!activeVersionFile.exists()) return null
        return runCatching { activeVersionFile.readText(Charsets.UTF_8).trim().ifBlank { null } }.getOrNull()
    }

    fun loadLastManualVersionId(): String? {
        if (!lastManualVersionFile.exists()) return null
        return runCatching { lastManualVersionFile.readText(Charsets.UTF_8).trim().ifBlank { null } }.getOrNull()
    }

    fun saveActiveVersionId(id: String?, preserveLastManual: Boolean = false) {
        val clean = id?.trim().orEmpty()
        runCatching {
            if (clean.isEmpty()) {
                if (activeVersionFile.exists()) activeVersionFile.delete()
            } else {
                activeVersionFile.writeText(clean, Charsets.UTF_8)
            }
        }
        if (!preserveLastManual) {
            if (clean.isEmpty() || clean == REFERENCE_VERSION_ID) {
                runCatching { if (lastManualVersionFile.exists()) lastManualVersionFile.delete() }
            } else {
                val snap = loadYamlHistory().firstOrNull { it.id == clean }
                if (snap != null && snap.isNamed && !snap.label.startsWith(SMART_RULES_VERSION_PREFIX)) {
                    runCatching { lastManualVersionFile.writeText(clean, Charsets.UTF_8) }
                }
            }
        }
    }

    fun recordYamlSnapshot(
        yaml: String,
        label: String = "Изменение конфига",
        isNamed: Boolean = false,
        markActive: Boolean = true
    ): String? {
        val current = loadYamlHistory().toMutableList()
        val latestAuto = current.firstOrNull { !it.isNamed }
        if (!isNamed && latestAuto?.yaml == yaml) {
            if (markActive) saveActiveVersionId(latestAuto.id, preserveLastManual = true)
            return null
        }
        val nowMs = System.currentTimeMillis()
        val ts = formatSnapshotTimestamp(nowMs)
        val newId = UUID.randomUUID().toString()
        val isManualNamed = isNamed && !label.startsWith(SMART_RULES_VERSION_PREFIX)
        if (isManualNamed) {
            clearNamedTombstones(newId, label)
        }
        current.add(0, DesktopYamlSnapshot(newId, label, ts, yaml, isNamed = isNamed, updatedAtMs = nowMs))
        // Сохраняем все именованные версии + до 25 авто-снимков
        val named = current.filter { it.isNamed }
        val auto = current.filter { !it.isNamed }.take(25)
        val merged = current.filter { it in named || it in auto }
        saveYamlHistoryList(merged)
        if (markActive) {
            saveActiveVersionId(newId, preserveLastManual = !isManualNamed)
        }
        return newId
    }

    fun upsertNamedYamlSnapshotByPrefix(yaml: String, prefix: String, label: String): String {
        val current = loadYamlHistory()
            .filterNot { it.isNamed && it.label.startsWith(prefix) }
            .toMutableList()
        val nowMs = System.currentTimeMillis()
        val ts = formatSnapshotTimestamp(nowMs)
        val newId = UUID.randomUUID().toString()
        current.add(0, DesktopYamlSnapshot(newId, label, ts, yaml, isNamed = true, updatedAtMs = nowMs))
        val named = current.filter { it.isNamed }
        val auto = current.filter { !it.isNamed }.take(25)
        val merged = current.filter { it in named || it in auto }
        saveYamlHistoryList(merged)
        saveActiveVersionId(newId, preserveLastManual = true)
        return newId
    }

    fun renameYamlSnapshot(id: String, newLabel: String): List<DesktopYamlSnapshot> {
        val clean = newLabel.trim()
        if (clean.isEmpty()) return loadYamlHistory()
        val nowMs = System.currentTimeMillis()
        val updated = loadYamlHistory().map { s ->
            if (s.id == id) {
                if (!clean.startsWith(SMART_RULES_VERSION_PREFIX)) {
                    clearNamedTombstones(s.id, clean)
                }
                s.copy(label = clean, isNamed = true, updatedAtMs = nowMs)
            } else s
        }
        saveYamlHistoryList(updated)
        if (loadActiveVersionId() == id && !clean.startsWith(SMART_RULES_VERSION_PREFIX)) {
            runCatching { lastManualVersionFile.writeText(id, Charsets.UTF_8) }
        }
        return updated
    }

    fun overwriteYamlSnapshot(id: String, newYaml: String, markActive: Boolean = true): List<DesktopYamlSnapshot> {
        val nowMs = System.currentTimeMillis()
        val ts = formatSnapshotTimestamp(nowMs)
        val updated = loadYamlHistory().map { s ->
            if (s.id == id) {
                if (isManualNamedSnapshot(s)) clearNamedTombstones(s.id, s.label)
                s.copy(yaml = newYaml, timestamp = ts, updatedAtMs = nowMs)
            } else s
        }
        saveYamlHistoryList(updated)
        if (markActive) {
            saveActiveVersionId(id, preserveLastManual = false)
        }
        return updated
    }

    fun deleteYamlSnapshot(id: String): List<DesktopYamlSnapshot> {
        val existing = loadYamlHistory()
        val victim = existing.firstOrNull { it.id == id }
        if (victim != null && isManualNamedSnapshot(victim)) {
            recordNamedTombstone(victim.id, victim.label)
        }
        val updated = existing.filterNot { it.id == id }
        saveYamlHistoryList(updated)
        if (loadActiveVersionId() == id) {
            saveActiveVersionId(null, preserveLastManual = true)
        }
        if (loadLastManualVersionId() == id) {
            runCatching { if (lastManualVersionFile.exists()) lastManualVersionFile.delete() }
        }
        return updated
    }

    /** Удаляет только автоматические (неименованные) версии из указанного набора ID — закреплённые пользователем сохраняются. */
    fun deleteUnnamedSnapshotsByIds(ids: Set<String>): List<DesktopYamlSnapshot> {
        if (ids.isEmpty()) return loadYamlHistory()
        val updated = loadYamlHistory().filterNot { it.id in ids && !it.isNamed }
        saveYamlHistoryList(updated)
        if (loadActiveVersionId() in ids) {
            saveActiveVersionId(null, preserveLastManual = true)
        }
        return updated
    }
}

data class RunningProcessItem(
    val processName: String,
    val fullPath: String,
    val count: Int
) {
    val name: String get() = processName
    val instances: Int get() = count
}

typealias DesktopProcessItem = RunningProcessItem

object DesktopProcessScanner {
    fun listRunningProcesses(): List<RunningProcessItem> {
        val grouped = linkedMapOf<String, Pair<String, Int>>()
        runCatching {
            ProcessHandle.allProcesses().forEach { ph ->
                val cmd = ph.info().command().orElse("").trim()
                if (cmd.isNotEmpty()) {
                    val name = File(cmd).name
                    if (name.isNotBlank()) {
                        val prev = grouped[name]
                        grouped[name] = (prev?.first ?: cmd) to ((prev?.second ?: 0) + 1)
                    }
                }
            }
        }
        return grouped.entries
            .map { (name, pair) -> RunningProcessItem(name, pair.first, pair.second) }
            .sortedBy { it.processName.lowercase() }
    }

    fun scanRunningProcesses(): List<RunningProcessItem> = listRunningProcesses()
}

data class DesktopProxyEntry(
    val name: String,
    val type: String,
    val server: String,
    val port: Int,
    val commented: Boolean,
    val rawBlock: String
)

data class DesktopProxyGroupEntry(
    val name: String,
    val type: String,
    val proxies: List<String>,
    val commented: Boolean,
    val rawBlock: String
)

data class DesktopTargetRuleItem(
    val type: String,
    val value: String,
    val target: String,
    val rawLine: String,
    val commented: Boolean = false
)

data class DesktopRuleEntry(
    val lineIndex: Int,
    val enabled: Boolean,
    val type: String,
    val value: String,
    val target: String,
    val modifiers: String = "",
    val inlineComment: String = "",
    val rawLine: String
)

object DesktopYamlHelper {
    /**
     * Прямой TCP-пинг host:port — используется для пинга закомментированных прокси,
     * а также как фолбек, если ядро Mihomo остановлено или не вернуло задержку.
     */
    fun tcpPingHostPort(host: String, port: Int, timeoutMs: Int = 2500): Int {
        val cleanHost = host.trim().trim('[', ']')
        if (cleanHost.isEmpty() || port !in 1..65535) return -1
        return runCatching {
            val start = System.nanoTime()
            java.net.Socket().use { sock ->
                sock.connect(java.net.InetSocketAddress(cleanHost, port), timeoutMs.coerceIn(500, 6000))
            }
            ((System.nanoTime() - start) / 1_000_000L).toInt().coerceAtLeast(1)
        }.getOrDefault(-1)
    }

    fun extractAllTargetsForPicker(yaml: String): List<String> = extractAllTargetCandidates(yaml)

    fun extractAllTargetCandidates(yaml: String): List<String> {
        val out = LinkedHashSet<String>()
        val nameRegex = Regex("^\\s*-\\s+(?:\\{\\s*)?name\\s*:\\s*(.+)$")
        var section = ""
        for (line in yaml.replace("\r\n", "\n").lines()) {
            val t = line.trim()
            if (t.isEmpty() || t.startsWith("#")) continue
            if (line.isNotEmpty() && line[0] != ' ' && line[0] != '\t' && line[0] != '-' && t.contains(":")) {
                section = t.substringBefore(":").trim()
                continue
            }
            if (section == "proxies" || section == "proxy-groups") {
                val m = nameRegex.matchEntire(line) ?: continue
                val n = m.groupValues[1].trim().trim('"', '\'').substringBefore(" #").substringBefore(",").substringBefore("}").trim()
                if (n.isNotEmpty()) out.add(n)
            }
        }
        out.add("ByeDPI")
        out.add(ZapretManager.PROXY_NAME)
        out.add(DesktopTgWsManager.PROXY_NAME)
        out.add(DesktopPwdttManager.PROXY_NAME)
        out.add("DIRECT")
        out.add("REJECT")
        return out.toList()
    }

    fun extractProxyGroupNames(yaml: String): List<String> {
        val out = LinkedHashSet<String>()
        val nameRegex = Regex("^\\s*-\\s+(?:\\{\\s*)?name\\s*:\\s*(.+)$")
        var section = ""
        for (line in yaml.replace("\r\n", "\n").lines()) {
            val t = line.trim()
            if (t.isEmpty() || t.startsWith("#")) continue
            if (line.isNotEmpty() && line[0] != ' ' && line[0] != '\t' && line[0] != '-' && t.contains(":")) {
                section = t.substringBefore(":").trim()
                continue
            }
            if (section == "proxy-groups") {
                val m = nameRegex.matchEntire(line) ?: continue
                val n = m.groupValues[1].trim().trim('"', '\'').substringBefore(" #").substringBefore(",").substringBefore("}").trim()
                if (n.isNotEmpty()) out.add(n)
            }
        }
        if (out.isEmpty()) out.add("PROXY")
        return out.toList()
    }

    const val MARKER_PART_1 = "### === MW_PART_1_BASE ==="
    const val MARKER_PART_2 = "### === MW_PART_2_PROXIES ==="
    const val MARKER_PART_3 = "### === MW_PART_3_RULES ==="

    fun splitYamlInto3Parts(yaml: String): Triple<String, String, String> {
        val normalized = yaml.replace("\r\n", "\n")
        val lines = normalized.lines()
        val p1 = mutableListOf<String>()
        val p2 = mutableListOf<String>()
        val p3 = mutableListOf<String>()
        var section = 1
        for (line in lines) {
            val t = line.trim()
            if (t == MARKER_PART_1) { section = 1; continue }
            if (t == MARKER_PART_2) { section = 2; continue }
            if (t == MARKER_PART_3) { section = 3; continue }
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
            p1.joinToString("\n").trim(),
            p2.joinToString("\n").trim(),
            p3.joinToString("\n").trim()
        )
    }

    fun normalizeYaml(yaml: String): String =
        yaml.replace("\r\n", "\n").replace("\r", "\n").trimEnd()

    fun mergeYaml3Parts(part1: String, part2: String, part3: String): String {
        return listOf(
            part1.replace("\r\n", "\n").replace("\r", "\n").trim(),
            part2.replace("\r\n", "\n").replace("\r", "\n").trim(),
            part3.replace("\r\n", "\n").replace("\r", "\n").trim()
        )
            .filter { it.isNotEmpty() }
            .joinToString("\n\n")
    }

    fun joinYaml3Parts(part1: String, part2: String, part3: String): String =
        mergeYaml3Parts(part1, part2, part3)

    fun exportModularYaml(
        yaml: String,
        includePart1: Boolean = true,
        includePart2: Boolean = true,
        includePart3: Boolean = true
    ): String {
        val (p1, p2, p3) = splitYamlInto3Parts(yaml)
        return buildString {
            if (includePart1 && p1.isNotBlank()) {
                appendLine(MARKER_PART_1)
                appendLine(p1)
                appendLine()
            }
            if (includePart2 && p2.isNotBlank()) {
                appendLine(MARKER_PART_2)
                appendLine(p2)
                appendLine()
            }
            if (includePart3 && p3.isNotBlank()) {
                appendLine(MARKER_PART_3)
                appendLine(p3)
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
        val (p1, p2, p3) = splitYamlInto3Parts(normalized)
        return Triple(
            p1.takeIf { it.isNotBlank() },
            p2.takeIf { it.isNotBlank() },
            p3.takeIf { it.isNotBlank() }
        )
    }

    fun mergeSelectiveYamlImport(
        currentYaml: String,
        importedText: String,
        applyPart1: Boolean,
        applyPart2: Boolean,
        applyPart3: Boolean
    ): Pair<String, List<String>> {
        val (cur1, cur2, cur3) = splitYamlInto3Parts(currentYaml)
        val (imp1, imp2, imp3) = parseModularYaml(importedText)
        val applied = mutableListOf<String>()
        val next1 = if (applyPart1 && !imp1.isNullOrBlank()) { applied.add("1. База"); imp1 } else cur1
        val next2 = if (applyPart2 && !imp2.isNullOrBlank()) { applied.add("2. Прокси"); imp2 } else cur2
        val next3 = if (applyPart3 && !imp3.isNullOrBlank()) { applied.add("3. Группы и правила"); imp3 } else cur3
        return mergeYaml3Parts(next1, next2, next3) to applied
    }

    fun extractProxyBlockName(rawBlock: String): String {
        for (l in rawBlock.replace("\r\n", "\n").lines()) {
            val clean = l.trim().removePrefix("#").trim().removePrefix("-").trim()
            if (clean.startsWith("name:")) {
                return clean.substringAfter("name:").trim().trim('"', '\'').substringBefore(" #").trim()
            }
        }
        return ""
    }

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

    fun replaceOrUpsertProxyBlock(yaml: String, targetProxyName: String, rawNewBlock: String): String {
        val cleanBlock = enforceProxyBlockName(rawNewBlock, targetProxyName).trimEnd()
        if (cleanBlock.isBlank()) return yaml
        val lines = yaml.replace("\r\n", "\n").lines()
        val out = mutableListOf<String>()
        var inProxies = false
        var replacing = false
        var replaced = false
        val targetStartRx = Regex("^\\s*#?\\s*-\\s+name\\s*:\\s*[\"']?${Regex.escape(targetProxyName)}[\"']?(\\s|#|$)", RegexOption.IGNORE_CASE)
        val anyStartRx = Regex("^\\s*#?\\s*-\\s+name\\s*:")
        for (line in lines) {
            val t = line.trim()
            val isTop = line.isNotEmpty() && line[0] != ' ' && line[0] != '\t' && !t.startsWith("#") && t.contains(":")
            if (isTop) {
                inProxies = t.startsWith("proxies:")
                replacing = false
            } else if (inProxies) {
                if (targetStartRx.containsMatchIn(line)) {
                    if (!replaced) {
                        out.addAll(cleanBlock.lines())
                        replaced = true
                    }
                    replacing = true
                    continue
                } else if (replacing && (anyStartRx.containsMatchIn(line) || t.isEmpty())) {
                    replacing = false
                }
            }
            if (!replacing) out.add(line)
        }
        if (replaced) return out.joinToString("\n")
        return ensureProxyPresent(yaml, targetProxyName, cleanBlock)
    }

    /**
     * Обновляет блок прокси и при переименовании узла синхронно обновляет ссылки в proxy-groups: и rules:
     */
    fun renameProxyEverywhere(yaml: String, oldName: String, newName: String, newRawBlock: String): String {
        val cleanNew = newName.trim().ifBlank { oldName }
        val normalizedBlock = enforceProxyBlockName(newRawBlock, cleanNew).trimEnd()
        val lines = yaml.replace("\r\n", "\n").lines()
        val out = mutableListOf<String>()
        var section = ""
        var replacingProxy = false
        var replacedProxy = false
        val targetStartRx = Regex("^\\s*#?\\s*-\\s+name\\s*:\\s*[\"']?${Regex.escape(oldName)}[\"']?(\\s|#|$)", RegexOption.IGNORE_CASE)
        val anyStartRx = Regex("^\\s*#?\\s*-\\s+name\\s*:")

        for (line in lines) {
            val t = line.trim()
            val isTop = line.isNotEmpty() && line[0] != ' ' && line[0] != '\t' && !t.startsWith("#") && t.contains(":")
            if (isTop) {
                section = t.substringBefore(":").trim()
                replacingProxy = false
                out.add(line)
                continue
            }
            if (section == "proxies") {
                if (targetStartRx.containsMatchIn(line)) {
                    if (!replacedProxy) {
                        out.addAll(normalizedBlock.lines())
                        replacedProxy = true
                    }
                    replacingProxy = true
                    continue
                } else if (replacingProxy && (anyStartRx.containsMatchIn(line) || t.isEmpty())) {
                    replacingProxy = false
                }
                if (!replacingProxy) out.add(line)
            } else if (section == "proxy-groups" && !oldName.equals(cleanNew, ignoreCase = false)) {
                val listItemRx = Regex("^(\\s*#?\\s*-\\s+)[\"']?${Regex.escape(oldName)}[\"']?(\\s*)$")
                val m = listItemRx.matchEntire(line)
                if (m != null) {
                    out.add("${m.groupValues[1]}\"$cleanNew\"${m.groupValues[2]}")
                } else {
                    out.add(line)
                }
            } else if (section == "rules" && !oldName.equals(cleanNew, ignoreCase = false)) {
                val cleanRule = t.removePrefix("#").trim()
                if (cleanRule.startsWith("-")) {
                    val parts = cleanRule.removePrefix("-").trim().split(",").map { it.trim() }.toMutableList()
                    var changed = false
                    for (idx in 1 until parts.size) {
                        if (parts[idx].equals(oldName, ignoreCase = true)) {
                            parts[idx] = cleanNew
                            changed = true
                        }
                    }
                    if (changed) {
                        val prefix = line.substringBefore("-") + "- "
                        out.add(prefix + parts.joinToString(","))
                    } else {
                        out.add(line)
                    }
                } else {
                    out.add(line)
                }
            } else {
                out.add(line)
            }
        }
        return out.joinToString("\n")
    }

    fun buildProxyBlockFromUri(rawUri: String, forcedName: String = ""): String? {
        val u = rawUri.trim()
        if (!u.contains("://")) return null
        val scheme = u.substringBefore("://").lowercase(Locale.US)
        return runCatching {
            if (scheme == "vmess") {
                val b64 = u.substringAfter("://").trim()
                val jsonStr = String(Base64.getDecoder().decode(b64), Charsets.UTF_8)
                val obj = JSONObject(jsonStr)
                val host = obj.optString("add").trim().takeIf { it.isNotEmpty() } ?: return@runCatching null
                val port = obj.optString("port").toIntOrNull() ?: obj.optInt("port", 443)
                val uuid = obj.optString("id").trim()
                val aid = obj.optString("aid").toIntOrNull() ?: obj.optInt("aid", 0)
                val net = obj.optString("net", "tcp").ifBlank { "tcp" }
                val tls = obj.optString("tls", "").equals("tls", true)
                val sni = obj.optString("sni").ifBlank { obj.optString("host").ifBlank { host } }
                val ps = obj.optString("ps").trim()
                val name = forcedName.trim().ifBlank { ps.ifBlank { "VMESS-$host:$port" } }.replace("\"", "")
                return@runCatching buildString {
                    append("  - name: \"$name\"\n")
                    append("    type: vmess\n")
                    append("    server: $host\n")
                    append("    port: $port\n")
                    append("    uuid: $uuid\n")
                    append("    alterId: $aid\n")
                    append("    cipher: auto\n")
                    append("    udp: true\n")
                    if (tls) {
                        append("    tls: true\n")
                        append("    servername: $sni\n")
                    }
                    append("    network: $net")
                }
            }
            val uri = URI(u)
            val fragment = uri.rawFragment?.let { URLDecoder.decode(it, "UTF-8") }?.trim().orEmpty()
            val host = uri.host?.takeIf { it.isNotBlank() } ?: return@runCatching null
            val port = if (uri.port > 0) uri.port else 443
            val userInfo = uri.rawUserInfo?.let { URLDecoder.decode(it, "UTF-8") }.orEmpty()
            val queryMap = linkedMapOf<String, String>()
            uri.rawQuery?.split("&")?.forEach { kv ->
                val k = kv.substringBefore("=").trim()
                val v = URLDecoder.decode(kv.substringAfter("=", ""), "UTF-8").trim()
                if (k.isNotEmpty()) queryMap[k] = v
            }
            val name = forcedName.trim().ifBlank { fragment.ifBlank { "${scheme.uppercase()}-$host:$port" } }.replace("\"", "")
            when (scheme) {
                "vless" -> {
                    val sni = queryMap["sni"] ?: queryMap["servername"] ?: host
                    val fp = queryMap["fp"] ?: "chrome"
                    val pbk = queryMap["pbk"].orEmpty()
                    val sid = queryMap["sid"].orEmpty()
                    val flow = queryMap["flow"].orEmpty()
                    val net = queryMap["type"] ?: "tcp"
                    buildString {
                        append("  - name: \"$name\"\n")
                        append("    type: vless\n")
                        append("    server: $host\n")
                        append("    port: $port\n")
                        append("    uuid: $userInfo\n")
                        append("    udp: true\n")
                        append("    tls: true\n")
                        if (flow.isNotEmpty()) append("    flow: $flow\n")
                        append("    network: $net\n")
                        append("    servername: $sni\n")
                        append("    client-fingerprint: $fp\n")
                        if (pbk.isNotEmpty()) {
                            append("    reality-opts:\n")
                            append("      public-key: $pbk\n")
                            if (sid.isNotEmpty()) append("      short-id: $sid\n")
                        }
                    }.trimEnd()
                }
                "hy2", "hysteria2" -> {
                    val sni = queryMap["sni"] ?: host
                    buildString {
                        append("  - name: \"$name\"\n")
                        append("    type: hysteria2\n")
                        append("    server: $host\n")
                        append("    port: $port\n")
                        append("    password: $userInfo\n")
                        append("    sni: $sni\n")
                        append("    udp: true")
                    }
                }
                "tuic" -> {
                    val sni = queryMap["sni"] ?: host
                    val uuid = userInfo.substringBefore(":")
                    val pass = userInfo.substringAfter(":", "")
                    buildString {
                        append("  - name: \"$name\"\n")
                        append("    type: tuic\n")
                        append("    server: $host\n")
                        append("    port: $port\n")
                        append("    uuid: $uuid\n")
                        if (pass.isNotEmpty()) append("    password: \"$pass\"\n")
                        append("    sni: $sni\n")
                        append("    udp: true")
                    }
                }
                "trojan" -> {
                    val sni = queryMap["sni"] ?: host
                    buildString {
                        append("  - name: \"$name\"\n")
                        append("    type: trojan\n")
                        append("    server: $host\n")
                        append("    port: $port\n")
                        append("    password: $userInfo\n")
                        append("    sni: $sni\n")
                        append("    udp: true")
                    }
                }
                "socks", "socks5" -> {
                    buildString {
                        append("  - name: \"$name\"\n")
                        append("    type: socks5\n")
                        append("    server: $host\n")
                        append("    port: $port\n")
                        if (userInfo.contains(":")) {
                            append("    username: ${userInfo.substringBefore(":")}\n")
                            append("    password: ${userInfo.substringAfter(":")}\n")
                        }
                        append("    udp: true")
                    }
                }
                "http", "https" -> {
                    buildString {
                        append("  - name: \"$name\"\n")
                        append("    type: http\n")
                        append("    server: $host\n")
                        append("    port: $port")
                    }
                }
                "ss" -> {
                    val decodedUser = if (!userInfo.contains(":")) {
                        runCatching { String(Base64.getUrlDecoder().decode(userInfo), Charsets.UTF_8) }.getOrDefault(userInfo)
                    } else userInfo
                    val cipher = decodedUser.substringBefore(":").ifBlank { "aes-256-gcm" }
                    val pass = decodedUser.substringAfter(":", "")
                    buildString {
                        append("  - name: \"$name\"\n")
                        append("    type: ss\n")
                        append("    server: $host\n")
                        append("    port: $port\n")
                        append("    cipher: $cipher\n")
                        append("    password: \"$pass\"\n")
                        append("    udp: true")
                    }
                }
                "wg", "wireguard", "awg", "amneziawg" -> {
                    val privKey = queryMap["privatekey"] ?: queryMap["pk"] ?: userInfo
                    val pubKey = queryMap["publickey"] ?: queryMap["pubkey"].orEmpty()
                    val ipAddr = (queryMap["address"] ?: queryMap["ip"] ?: "10.0.0.2/32").substringBefore(",").substringBefore("/")
                    val mtu = queryMap["mtu"]?.toIntOrNull() ?: 1280
                    buildString {
                        append("  - name: \"$name\"\n")
                        append("    type: wireguard\n")
                        append("    server: $host\n")
                        append("    port: $port\n")
                        append("    ip: $ipAddr\n")
                        append("    private-key: \"$privKey\"\n")
                        append("    public-key: \"$pubKey\"\n")
                        append("    mtu: $mtu\n")
                        append("    udp: true")
                    }
                }
                else -> null
            }
        }.getOrNull()
    }

    /**
     * Генерирует URI-ссылку подключения из YAML-блока прокси Mihomo
     * (vless://, vmess://, trojan://, ss://, hysteria2://, tuic://, wg://, awg://, socks5://, http://).
     */
    fun buildProxyShareUri(entry: DesktopProxyEntry): String {
        val uncommented = entry.rawBlock.replace("\r\n", "\n").lines().joinToString("\n") { line ->
            val t = line.trimStart()
            if (t.startsWith("#")) {
                val lead = line.takeWhile { it == ' ' || it == '\t' }
                val after = t.removePrefix("#")
                lead + if (after.startsWith(" ")) after.substring(1) else after
            } else line
        }.trim()
        val fields = linkedMapOf<String, String>()
        val firstLine = uncommented.lines().firstOrNull()?.trim().orEmpty()
        if (firstLine.startsWith("-") && firstLine.contains("{") && firstLine.contains("}")) {
            val inner = firstLine.substringAfter("{").substringBeforeLast("}")
            inner.split(",").forEach { kv ->
                val idx = kv.indexOf(':')
                if (idx > 0) {
                    val k = kv.substring(0, idx).trim().lowercase()
                    val v = kv.substring(idx + 1).trim().trim('"', '\'')
                    if (k.isNotEmpty() && v.isNotEmpty()) fields[k] = v
                }
            }
        } else {
            val stack = mutableListOf<Pair<Int, String>>()
            for (rawLine in uncommented.lines()) {
                val trimmed = rawLine.trim()
                if (trimmed.isEmpty() || trimmed.startsWith("#")) continue
                val lead = rawLine.takeWhile { it == ' ' || it == '\t' }.length
                val body = if (trimmed.startsWith("- ")) trimmed.removePrefix("- ").trim() else trimmed
                val effIndent = if (trimmed.startsWith("- ")) lead + 2 else lead
                val colon = body.indexOf(':')
                if (colon <= 0) continue
                val key = body.substring(0, colon).trim().lowercase()
                val valueRaw = body.substring(colon + 1).substringBefore(" #").trim().trim('"', '\'')
                while (stack.isNotEmpty() && stack.last().first >= effIndent) {
                    stack.removeAt(stack.lastIndex)
                }
                val fullKey = if (stack.isEmpty()) key else stack.joinToString(".") { it.second } + "." + key
                if (valueRaw.isEmpty()) stack.add(effIndent to key) else fields[fullKey] = valueRaw
            }
        }
        val type = (fields["type"] ?: entry.type).lowercase()
        val server = (fields["server"] ?: entry.server).trim()
        val port = (fields["port"]?.toIntOrNull() ?: entry.port).takeIf { it > 0 } ?: 443
        val name = (fields["name"] ?: entry.name).trim()
        if (server.isEmpty()) return uncommented

        fun enc(v: String): String = runCatching {
            java.net.URLEncoder.encode(v, "UTF-8").replace("+", "%20")
        }.getOrDefault(v)
        fun truthy(v: String?): Boolean = v?.lowercase() in setOf("true", "1", "yes")
        fun hostPart(h: String): String = if (h.contains(":") && !h.startsWith("[")) "[$h]" else h
        val frag = if (name.isNotEmpty()) "#${enc(name)}" else ""

        return when (type) {
            "vless" -> {
                val uuid = fields["uuid"].orEmpty()
                if (uuid.isEmpty()) return uncommented
                val q = mutableListOf<String>()
                val pbk = fields["reality-opts.public-key"] ?: fields["public-key"].orEmpty()
                val sid = fields["reality-opts.short-id"] ?: fields["short-id"].orEmpty()
                val sec = when {
                    pbk.isNotEmpty() -> "reality"
                    truthy(fields["tls"]) -> "tls"
                    else -> "none"
                }
                q.add("security=$sec")
                val net = fields["network"].orEmpty().ifEmpty { "tcp" }
                q.add("type=${enc(net)}")
                val sni = fields["servername"] ?: fields["sni"].orEmpty()
                if (sni.isNotEmpty()) q.add("sni=${enc(sni)}")
                val fp = fields["client-fingerprint"].orEmpty()
                if (fp.isNotEmpty()) q.add("fp=${enc(fp)}")
                val flow = fields["flow"].orEmpty()
                if (flow.isNotEmpty()) q.add("flow=${enc(flow)}")
                if (pbk.isNotEmpty()) q.add("pbk=${enc(pbk)}")
                if (sid.isNotEmpty()) q.add("sid=${enc(sid)}")
                val wsPath = fields["ws-opts.path"] ?: fields["grpc-opts.grpc-service-name"].orEmpty()
                if (wsPath.isNotEmpty()) {
                    if (net == "grpc") q.add("serviceName=${enc(wsPath)}") else q.add("path=${enc(wsPath)}")
                }
                val wsHost = fields["ws-opts.headers.host"].orEmpty()
                if (wsHost.isNotEmpty()) q.add("host=${enc(wsHost)}")
                if (truthy(fields["skip-cert-verify"])) q.add("allowInsecure=1")
                "vless://${enc(uuid)}@${hostPart(server)}:$port?${q.joinToString("&")}$frag"
            }
            "vmess" -> {
                val uuid = fields["uuid"].orEmpty()
                if (uuid.isEmpty()) return uncommented
                val obj = org.json.JSONObject().apply {
                    put("v", "2")
                    put("ps", name)
                    put("add", server)
                    put("port", port.toString())
                    put("id", uuid)
                    put("aid", fields["alterid"] ?: "0")
                    put("scy", fields["cipher"] ?: "auto")
                    put("net", fields["network"] ?: "tcp")
                    put("type", "none")
                    put("host", fields["ws-opts.headers.host"] ?: fields["servername"] ?: "")
                    put("path", fields["ws-opts.path"] ?: fields["grpc-opts.grpc-service-name"] ?: "")
                    put("tls", if (truthy(fields["tls"])) "tls" else "")
                    put("sni", fields["servername"] ?: "")
                }
                val b64 = Base64.getEncoder().encodeToString(obj.toString().toByteArray(Charsets.UTF_8))
                "vmess://$b64"
            }
            "trojan" -> {
                val pass = fields["password"].orEmpty()
                if (pass.isEmpty()) return uncommented
                val q = mutableListOf<String>()
                val sni = fields["sni"] ?: fields["servername"].orEmpty()
                if (sni.isNotEmpty()) q.add("sni=${enc(sni)}")
                val fp = fields["client-fingerprint"].orEmpty()
                if (fp.isNotEmpty()) q.add("fp=${enc(fp)}")
                if (truthy(fields["skip-cert-verify"])) q.add("allowInsecure=1")
                val qs = if (q.isNotEmpty()) "?" + q.joinToString("&") else ""
                "trojan://${enc(pass)}@${hostPart(server)}:$port$qs$frag"
            }
            "ss", "shadowsocks" -> {
                val cipher = fields["cipher"].orEmpty()
                val pass = fields["password"].orEmpty()
                if (cipher.isEmpty()) return uncommented
                val userInfo = Base64.getUrlEncoder().withoutPadding()
                    .encodeToString("$cipher:$pass".toByteArray(Charsets.UTF_8))
                "ss://$userInfo@${hostPart(server)}:$port$frag"
            }
            "hysteria2", "hy2" -> {
                val pass = fields["password"].orEmpty()
                if (pass.isEmpty()) return uncommented
                val q = mutableListOf<String>()
                val sni = fields["sni"] ?: fields["servername"].orEmpty()
                if (sni.isNotEmpty()) q.add("sni=${enc(sni)}")
                val obfs = fields["obfs"].orEmpty()
                if (obfs.isNotEmpty()) q.add("obfs=${enc(obfs)}")
                val obfsPass = fields["obfs-password"].orEmpty()
                if (obfsPass.isNotEmpty()) q.add("obfs-password=${enc(obfsPass)}")
                if (truthy(fields["skip-cert-verify"])) q.add("insecure=1")
                val qs = if (q.isNotEmpty()) "?" + q.joinToString("&") else ""
                "hysteria2://${enc(pass)}@${hostPart(server)}:$port$qs$frag"
            }
            "tuic" -> {
                val uuid = fields["uuid"].orEmpty()
                val pass = fields["password"].orEmpty()
                if (uuid.isEmpty()) return uncommented
                val q = mutableListOf<String>()
                val sni = fields["sni"] ?: fields["servername"].orEmpty()
                if (sni.isNotEmpty()) q.add("sni=${enc(sni)}")
                val cc = fields["congestion-controller"].orEmpty()
                if (cc.isNotEmpty()) q.add("congestion_control=${enc(cc)}")
                if (truthy(fields["skip-cert-verify"])) q.add("allow_insecure=1")
                val qs = if (q.isNotEmpty()) "?" + q.joinToString("&") else ""
                val auth = if (pass.isNotEmpty()) "${enc(uuid)}:${enc(pass)}" else enc(uuid)
                "tuic://$auth@${hostPart(server)}:$port$qs$frag"
            }
            "wireguard", "wg", "awg" -> {
                val priv = fields["private-key"].orEmpty()
                val pub = fields["public-key"].orEmpty()
                val isAwg = fields.keys.any { it.startsWith("amnezia-wg-option.") }
                val scheme = if (isAwg) "awg" else "wg"
                val q = mutableListOf<String>()
                if (pub.isNotEmpty()) q.add("publickey=${enc(pub)}")
                val ip = fields["ip"].orEmpty()
                if (ip.isNotEmpty()) q.add("address=${enc(ip)}")
                val mtu = fields["mtu"].orEmpty()
                if (mtu.isNotEmpty()) q.add("mtu=${enc(mtu)}")
                val psk = fields["pre-shared-key"].orEmpty()
                if (psk.isNotEmpty()) q.add("presharedkey=${enc(psk)}")
                for (k in listOf("jc", "jmin", "jmax", "s1", "s2", "h1", "h2", "h3", "h4")) {
                    val v = fields["amnezia-wg-option.$k"].orEmpty()
                    if (v.isNotEmpty()) q.add("$k=${enc(v)}")
                }
                val qs = if (q.isNotEmpty()) "?" + q.joinToString("&") else ""
                val auth = if (priv.isNotEmpty()) "${enc(priv)}@" else ""
                "$scheme://$auth${hostPart(server)}:$port$qs$frag"
            }
            "socks5", "socks" -> {
                val u = fields["username"].orEmpty()
                val p = fields["password"].orEmpty()
                val auth = when {
                    u.isNotEmpty() && p.isNotEmpty() -> "${enc(u)}:${enc(p)}@"
                    u.isNotEmpty() -> "${enc(u)}@"
                    else -> ""
                }
                "socks5://$auth${hostPart(server)}:$port$frag"
            }
            "http", "https" -> {
                val u = fields["username"].orEmpty()
                val p = fields["password"].orEmpty()
                val auth = when {
                    u.isNotEmpty() && p.isNotEmpty() -> "${enc(u)}:${enc(p)}@"
                    u.isNotEmpty() -> "${enc(u)}@"
                    else -> ""
                }
                val sc = if (truthy(fields["tls"])) "https" else "http"
                "$sc://$auth${hostPart(server)}:$port$frag"
            }
            else -> uncommented
        }
    }

    private data class YamlSectionItemSpan(
        val name: String,
        val startIdx: Int,
        val endExclusive: Int,
        val commented: Boolean
    )

    private fun extractYamlLineUncommentedInfo(line: String): Triple<Boolean, Int, String> {
        val leadLen = line.takeWhile { it == ' ' || it == '\t' }.length
        val trimmed = line.drop(leadLen)
        if (!trimmed.startsWith("#")) {
            return Triple(false, leadLen, trimmed)
        }
        val afterHash = trimmed.removePrefix("#")
        val strippedOneSpace = if (afterHash.startsWith(" ")) afterHash.substring(1) else afterHash
        val innerLead = strippedOneSpace.takeWhile { it == ' ' || it == '\t' }.length
        val effectiveIndent = if (leadLen > 0) leadLen + innerLead else innerLead
        return Triple(true, effectiveIndent, strippedOneSpace.drop(innerLead))
    }

    private fun extractItemNameFromLines(lines: List<String>, startIdx: Int, endExclusive: Int): String {
        val flowNameRx = Regex("\\bname\\s*:\\s*(?:\"([^\"]+)\"|'([^']+)'|([^,}\\s#][^,}]*))", RegexOption.IGNORE_CASE)
        val firstInfo = extractYamlLineUncommentedInfo(lines[startIdx])
        val firstBody = firstInfo.third.removePrefix("-").trim()
        if (firstBody.startsWith("{")) {
            val m = flowNameRx.find(firstBody)
            if (m != null) {
                return (m.groupValues[1].ifEmpty { m.groupValues[2].ifEmpty { m.groupValues[3] } }).trim().trim('"', '\'')
            }
        }
        for (idx in startIdx until endExclusive) {
            val (_, _, body) = extractYamlLineUncommentedInfo(lines[idx])
            if (body.isEmpty() || body.startsWith("#")) continue
            val clean = if (idx == startIdx) body.removePrefix("-").trim() else body
            if (clean.startsWith("name:", ignoreCase = true)) {
                val raw = clean.substringAfter(":").trim()
                return when {
                    raw.startsWith("\"") -> raw.substring(1).substringBefore("\"").trim()
                    raw.startsWith("'") -> raw.substring(1).substringBefore("'").trim()
                    else -> raw.substringBefore(" #").trim()
                }
            }
        }
        return ""
    }

    private fun findSectionItemSpans(lines: List<String>, sectionKey: String): List<YamlSectionItemSpan> {
        val result = mutableListOf<YamlSectionItemSpan>()
        val headerWithColon = "$sectionKey:"
        var sectionStart = -1
        var sectionEnd = lines.size
        for (i in lines.indices) {
            val line = lines[i]
            val t = line.trim()
            val isTop = line.isNotEmpty() && line[0] != ' ' && line[0] != '\t' && !t.startsWith("#") && t.contains(":")
            if (isTop) {
                if (sectionStart < 0) {
                    if (t.startsWith(headerWithColon)) {
                        sectionStart = i
                    }
                } else {
                    sectionEnd = i
                    break
                }
            }
        }
        if (sectionStart < 0) return emptyList()

        val itemMappingRx = Regex("^-\\s*(?:\\{|[A-Za-z0-9_.-]+\\s*:)")
        var curStart = -1
        var curLastBody = -1
        var curCommented = false
        var curIndent = -1
        var curInlineFlow = false

        fun flush() {
            if (curStart < 0) return
            val endExcl = (curLastBody + 1).coerceAtLeast(curStart + 1)
            val name = extractItemNameFromLines(lines, curStart, endExcl)
            if (name.isNotBlank()) {
                result.add(YamlSectionItemSpan(name, curStart, endExcl, curCommented))
            }
            curStart = -1
            curLastBody = -1
            curCommented = false
            curIndent = -1
            curInlineFlow = false
        }

        for (i in (sectionStart + 1) until sectionEnd) {
            val line = lines[i]
            val t = line.trim()
            if (t.isEmpty()) continue
            val (isCommented, effIndent, body) = extractYamlLineUncommentedInfo(line)

            if (curStart >= 0 && curInlineFlow) {
                flush()
            }

            val isDashMapping = body.startsWith("-") && !body.startsWith("---") && itemMappingRx.containsMatchIn(body)
            val isNewItemStart = when {
                curStart < 0 -> isDashMapping
                !isCommented && body.startsWith("-") && !body.startsWith("---") && effIndent <= curIndent -> true
                isDashMapping && effIndent <= curIndent -> true
                else -> false
            }

            if (isNewItemStart) {
                flush()
                curStart = i
                curLastBody = i
                curCommented = isCommented
                curIndent = effIndent
                val afterDash = body.removePrefix("-").trim()
                curInlineFlow = afterDash.startsWith("{") && afterDash.contains("}")
                if (curInlineFlow) flush()
                continue
            }

            if (curStart < 0) continue

            if (!curCommented) {
                if (!isCommented) {
                    if (effIndent <= curIndent) {
                        flush()
                    } else {
                        // В YAML отступ > curIndent принадлежит текущему блоку даже после пустых строк и комментариев
                        curLastBody = i
                    }
                }
                // Комментарии внутри активного блока не сбрасывают блок; если после них пойдут поля блока,
                // curLastBody сдвинется за них, иначе они останутся нетронутыми перед следующим блоком.
            } else {
                if (!isCommented) {
                    if (effIndent <= curIndent) {
                        flush()
                    } else {
                        // Если часть полей (например, reality-opts:) уже была случайно оставлена незакомментированной
                        curLastBody = i
                    }
                } else {
                    val isNestedComment = body.startsWith("#")
                    val isYamlFieldOrList = body.startsWith("- ") ||
                        Regex("^[A-Za-z0-9_.-]+\\s*:").containsMatchIn(body)
                    if (effIndent > curIndent && (isYamlFieldOrList || isNestedComment)) {
                        curLastBody = i
                    } else if (effIndent <= curIndent && !isYamlFieldOrList && !isNestedComment) {
                        flush()
                    }
                }
            }
        }
        flush()
        return result
    }

    private fun toggleSectionItemRange(
        lines: MutableList<String>,
        startIdx: Int,
        endExclusive: Int,
        enable: Boolean,
        wasCommented: Boolean
    ) {
        if (enable && !wasCommented) return
        if (!enable && wasCommented) {
            // Если блок уже частично закомментирован (например, осталась активная строка reality-opts:), докомментируем незакомментированные строки
            for (i in startIdx until endExclusive) {
                val line = lines[i]
                val t = line.trim()
                if (t.isNotEmpty() && !t.startsWith("#")) {
                    val indent = line.takeWhile { it == ' ' || it == '\t' }
                    lines[i] = "$indent# ${line.drop(indent.length)}"
                }
            }
            return
        }
        for (i in startIdx until endExclusive) {
            val line = lines[i]
            if (line.isBlank()) continue
            if (enable) {
                lines[i] = line.replaceFirst(Regex("^(\\s*)#\\s?"), "$1")
            } else {
                // Комментируем КАЖДУЮ непустую строку (включая внутренние # комментарии -> # # ...),
                // чтобы при обратном включении внутренние комментарии не раскомментировались случайно
                val indent = line.takeWhile { it == ' ' || it == '\t' }
                lines[i] = "$indent# ${line.drop(indent.length)}"
            }
        }
    }

    fun parseProxyEntries(yaml: String): List<DesktopProxyEntry> {
        val lines = yaml.replace("\r\n", "\n").lines()
        val spans = findSectionItemSpans(lines, "proxies")
        return spans.mapNotNull { span ->
            val blockLines = lines.subList(span.startIdx, span.endExclusive)
            val raw = blockLines.joinToString("\n")
            var type = "proxy"
            var server = ""
            var port = 0
            val firstBody = extractYamlLineUncommentedInfo(blockLines.first()).third.removePrefix("-").trim()
            if (firstBody.startsWith("{")) {
                Regex("\\btype\\s*:\\s*([^,}]+)", RegexOption.IGNORE_CASE).find(firstBody)?.let {
                    type = it.groupValues[1].trim().trim('"', '\'')
                }
                Regex("\\bserver\\s*:\\s*([^,}]+)", RegexOption.IGNORE_CASE).find(firstBody)?.let {
                    server = it.groupValues[1].trim().trim('"', '\'')
                }
                Regex("\\bport\\s*:\\s*(\\d+)", RegexOption.IGNORE_CASE).find(firstBody)?.let {
                    port = it.groupValues[1].toIntOrNull() ?: 0
                }
            } else {
                for (l in blockLines) {
                    val (_, _, body) = extractYamlLineUncommentedInfo(l)
                    val clean = body.removePrefix("-").trim()
                    if (clean.startsWith("type:", ignoreCase = true)) type = clean.substringAfter(":").trim().trim('"', '\'').substringBefore(" #").trim()
                    else if (clean.startsWith("server:", ignoreCase = true)) server = clean.substringAfter(":").trim().trim('"', '\'').substringBefore(" #").trim()
                    else if (clean.startsWith("port:", ignoreCase = true)) port = clean.substringAfter(":").trim().takeWhile(Char::isDigit).toIntOrNull() ?: 0
                }
            }
            if (span.name.isNotBlank()) {
                DesktopProxyEntry(span.name, type, server, port, span.commented, raw)
            } else null
        }
    }

    fun parseProxyGroupEntries(yaml: String): List<DesktopProxyGroupEntry> {
        val lines = yaml.replace("\r\n", "\n").lines()
        val spans = findSectionItemSpans(lines, "proxy-groups")
        return spans.mapNotNull { span ->
            val blockLines = lines.subList(span.startIdx, span.endExclusive)
            val raw = blockLines.joinToString("\n")
            var type = "select"
            val members = mutableListOf<String>()
            var inProxiesList = false
            for (l in blockLines) {
                val (_, _, clean) = extractYamlLineUncommentedInfo(l)
                if (clean.isEmpty() || clean.startsWith("#")) continue
                val noDash = clean.removePrefix("-").trim()
                if (clean.startsWith("- name:", ignoreCase = true) || clean.startsWith("name:", ignoreCase = true)) {
                    inProxiesList = false
                } else if (noDash.startsWith("type:", ignoreCase = true)) {
                    type = noDash.substringAfter(":").trim().trim('"', '\'').substringBefore(" #").trim()
                    inProxiesList = false
                } else if (noDash.startsWith("proxies:", ignoreCase = true)) {
                    inProxiesList = true
                    val inline = noDash.substringAfter(":").trim()
                    if (inline.startsWith("[") && inline.endsWith("]")) {
                        inline.removeSurrounding("[", "]").split(",").map { it.trim().trim('"', '\'') }.filter { it.isNotEmpty() }.forEach { members.add(it) }
                        inProxiesList = false
                    }
                } else if (inProxiesList && clean.startsWith("-")) {
                    val m = clean.removePrefix("-").trim().trim('"', '\'').substringBefore(" #").trim()
                    if (m.isNotEmpty()) members.add(m)
                } else if (!clean.startsWith("-") && clean.contains(":")) {
                    inProxiesList = false
                }
            }
            if (span.name.isNotBlank()) {
                DesktopProxyGroupEntry(span.name, type, members, span.commented, raw)
            } else null
        }
    }

    fun upsertProxyGroupBlock(yaml: String, oldName: String?, rawBlock: String): String {
        val cleanBlock = rawBlock.replace("\r\n", "\n").trimEnd()
        if (cleanBlock.isBlank()) return yaml
        val targetName = oldName?.takeIf { it.isNotBlank() } ?: extractProxyBlockName(cleanBlock)
        val lines = yaml.replace("\r\n", "\n").lines()
        val span = if (targetName.isNotBlank()) {
            findSectionItemSpans(lines, "proxy-groups").firstOrNull { it.name.equals(targetName, ignoreCase = true) }
        } else null
        if (span != null) {
            val out = ArrayList<String>(lines.size + 16)
            out.addAll(lines.subList(0, span.startIdx))
            out.addAll(cleanBlock.lines())
            out.addAll(lines.subList(span.endExclusive, lines.size))
            return out.joinToString("\n")
        }
        val mLines = lines.toMutableList()
        val gIdx = mLines.indexOfFirst { it.isNotEmpty() && it[0] != ' ' && it[0] != '\t' && it.trim().startsWith("proxy-groups:") }
        return if (gIdx >= 0) {
            mLines.addAll(gIdx + 1, cleanBlock.lines())
            mLines.joinToString("\n")
        } else {
            yaml.trimEnd() + "\n\nproxy-groups:\n" + cleanBlock + "\n"
        }
    }

    fun toggleProxyGroupCommented(yaml: String, groupName: String, enabled: Boolean): String {
        val lines = yaml.replace("\r\n", "\n").lines().toMutableList()
        val matches = findSectionItemSpans(lines, "proxy-groups").filter { it.name.equals(groupName, ignoreCase = true) }
        if (matches.isEmpty()) return yaml
        matches.forEach { span ->
            toggleSectionItemRange(lines, span.startIdx, span.endExclusive, enabled, span.commented)
        }
        return lines.joinToString("\n")
    }

    fun deleteProxyGroupByName(yaml: String, groupName: String, redirectTarget: String? = null): String {
        val lines = yaml.replace("\r\n", "\n").lines()
        val span = findSectionItemSpans(lines, "proxy-groups").firstOrNull { it.name.equals(groupName, ignoreCase = true) }
        val withoutGroup = if (span != null) {
            val tmp = ArrayList<String>(lines.size)
            tmp.addAll(lines.subList(0, span.startIdx))
            tmp.addAll(lines.subList(span.endExclusive, lines.size))
            tmp.joinToString("\n")
        } else yaml
        if (redirectTarget.isNullOrBlank()) return withoutGroup
        return redirectActiveRulesForTarget(withoutGroup, groupName, redirectTarget).first
    }

    fun toggleProxyCommented(yaml: String, proxyName: String, enabled: Boolean): String {
        val lines = yaml.replace("\r\n", "\n").lines().toMutableList()
        val matches = findSectionItemSpans(lines, "proxies").filter { it.name.equals(proxyName, ignoreCase = true) }
        if (matches.isEmpty()) return yaml
        matches.forEach { span ->
            toggleSectionItemRange(lines, span.startIdx, span.endExclusive, enabled, span.commented)
        }
        return lines.joinToString("\n")
    }

    fun deleteProxyByName(yaml: String, proxyName: String): String {
        val lines = yaml.replace("\r\n", "\n").lines()
        val span = findSectionItemSpans(lines, "proxies").firstOrNull { it.name.equals(proxyName, ignoreCase = true) }
            ?: return yaml
        val out = ArrayList<String>(lines.size)
        out.addAll(lines.subList(0, span.startIdx))
        out.addAll(lines.subList(span.endExclusive, lines.size))
        return out.joinToString("\n")
    }

    /**
     * Полностью очищает устаревшие следы PWDTT и авто-групп Proxy-PWDTT / Proxy-WDTT из YAML:
     * - удаляет группы Proxy-PWDTT и Proxy-WDTT (даже если они закомментированы);
     * - перенаправляет правила с Proxy-PWDTT / Proxy-WDTT / PWDTT на WDTT;
     * - удаляет закомментированный прокси PWDTT (и комментарий-заголовок прямо над ним);
     * - активный прокси PWDTT переименовывает в WDTT (или удаляет дубликат, если WDTT уже есть);
     * - очищает/обновляет ссылки «- "PWDTT"» внутри остальных proxy-groups.
     */
    fun cleanupLegacyPwdttFromYaml(yaml: String): String {
        var cur = yaml.replace("\r\n", "\n")
        // 1. Удаляем Proxy-PWDTT и Proxy-WDTT (включая закомментированные) и перенаправляем правила -> WDTT
        listOf("Proxy-PWDTT", "Proxy-WDTT").forEach { legacyGroup ->
            cur = deleteProxyGroupByName(cur, legacyGroup, redirectTarget = DesktopPwdttManager.PROXY_NAME)
        }
        // 2. Обрабатываем прокси PWDTT в секции proxies:
        val lines = cur.lines()
        val proxySpans = findSectionItemSpans(lines, "proxies")
        val hasWdtt = proxySpans.any { it.name.equals(DesktopPwdttManager.PROXY_NAME, ignoreCase = true) }
        val pwdttSpan = proxySpans.firstOrNull { it.name.equals("PWDTT", ignoreCase = true) }
        if (pwdttSpan != null) {
            if (pwdttSpan.commented || hasWdtt) {
                var cutStart = pwdttSpan.startIdx
                if (cutStart > 0 && lines[cutStart - 1].trim().startsWith("#") && lines[cutStart - 1].contains("PWDTT", ignoreCase = true)) {
                    cutStart--
                }
                val out = ArrayList<String>(lines.size)
                out.addAll(lines.subList(0, cutStart))
                out.addAll(lines.subList(pwdttSpan.endExclusive, lines.size))
                cur = out.joinToString("\n")
            } else {
                val out = lines.toMutableList()
                val hdr = out[pwdttSpan.startIdx]
                out[pwdttSpan.startIdx] = hdr.replace(Regex("(?i)PWDTT"), DesktopPwdttManager.PROXY_NAME)
                if (pwdttSpan.startIdx > 0 && out[pwdttSpan.startIdx - 1].trim().startsWith("#") && out[pwdttSpan.startIdx - 1].contains("PWDTT", ignoreCase = true)) {
                    out[pwdttSpan.startIdx - 1] = out[pwdttSpan.startIdx - 1].replace(Regex("(?i)PWDTT"), DesktopPwdttManager.PROXY_NAME)
                }
                cur = out.joinToString("\n")
            }
        }
        // 3. Перенаправляем правила, указывающие напрямую на PWDTT -> WDTT
        cur = redirectActiveRulesForTarget(cur, "PWDTT", DesktopPwdttManager.PROXY_NAME).first
        // 4. Убираем/обновляем упоминания - "PWDTT" внутри списков участников proxy-groups:
        val wdttActiveNow = parseProxyEntries(cur).any { it.name.equals(DesktopPwdttManager.PROXY_NAME, ignoreCase = true) && !it.commented }
        val gLines = cur.lines()
        val cleanedLines = ArrayList<String>(gLines.size)
        var inGroups = false
        val pwdttMemberRx = Regex("""^\s*(?:#\s*)?-\s*["']?PWDTT["']?\s*(#.*)?$""", RegexOption.IGNORE_CASE)
        for (line in gLines) {
            val t = line.trim()
            if (line.isNotEmpty() && line[0] != ' ' && line[0] != '\t' && !t.startsWith("#") && t.contains(":")) {
                inGroups = t.startsWith("proxy-groups:")
            }
            if (inGroups && pwdttMemberRx.matches(line)) {
                if (wdttActiveNow && !t.startsWith("#")) {
                    cleanedLines.add(line.replace(Regex("(?i)PWDTT"), DesktopPwdttManager.PROXY_NAME))
                }
                // Если WDTT не активен или строка закомментирована — удаляем устаревшую ссылку на PWDTT
                continue
            }
            cleanedLines.add(line)
        }
        return cleanedLines.joinToString("\n")
    }

    /**
     * Синхронизирует встроенный прокси WDTT в пользовательском config.yaml (без создания proxy-group):
     * - всегда вычищает устаревшие PWDTT / Proxy-PWDTT / Proxy-WDTT;
     * - при enabled=true добавляет/раскомментирует и обновляет порт прокси "WDTT";
     * - при enabled=false комментирует прокси "WDTT" (если он присутствует).
     */
    fun syncWdttProxyInConfig(yaml: String, enabled: Boolean, port: Int): String {
        var cur = cleanupLegacyPwdttFromYaml(yaml)
        val wdttBlock = "  - name: \"${DesktopPwdttManager.PROXY_NAME}\"\n    type: socks5\n    server: 127.0.0.1\n    port: $port\n    udp: true"
        cur = if (enabled) {
            // Удаляем старый (в том числе закомментированный) блок WDTT перед вставкой, чтобы не плодить дубликаты
            val withoutOld = deleteProxyByName(cur, DesktopPwdttManager.PROXY_NAME)
            upsertProxyDefinition(withoutOld, DesktopPwdttManager.PROXY_NAME, wdttBlock)
        } else {
            toggleProxyCommented(cur, DesktopPwdttManager.PROXY_NAME, false)
        }
        return normalizeYaml(cur)
    }

    fun insertRawProxyBlock(yaml: String, name: String, block: String): String {
        var updated = ensureProxyPresent(yaml, name, block)
        val lines = updated.split("\n").toMutableList()
        var inGroups = false
        var inProxyGroup = false
        for (i in lines.indices) {
            val l = lines[i]
            val t = l.trim()
            val isTop = l.isNotEmpty() && l[0] != ' ' && l[0] != '\t' && !t.startsWith("#") && t.contains(":")
            if (isTop) {
                inGroups = t.startsWith("proxy-groups:")
                inProxyGroup = false
                continue
            }
            if (inGroups && t.startsWith("- name:")) {
                inProxyGroup = t.contains("PROXY")
            } else if (inGroups && inProxyGroup && t.startsWith("proxies:")) {
                val already = lines.drop(i + 1).take(12).any { it.trim().removePrefix("-").trim().trim('"', '\'').equals(name, true) }
                if (!already) {
                    lines.add(i + 1, "      - \"$name\"")
                }
                break
            }
        }
        updated = lines.joinToString("\n")
        val autoGroupName = "Proxy-$name"
        val existingGroups = parseProxyGroupEntries(updated)
        if (existingGroups.none { it.name.equals(autoGroupName, ignoreCase = true) }) {
            val groupBlock = buildString {
                append("  - name: \"$autoGroupName\"\n")
                append("    type: select\n")
                append("    proxies:\n")
                append("      - \"$name\"\n")
                append("      - DIRECT")
            }
            updated = upsertProxyGroupBlock(updated, autoGroupName, groupBlock)
        }
        return updated
    }

    fun appendProxyFromUri(yaml: String, rawUri: String): Pair<String, String>? {
        val block = buildProxyBlockFromUri(rawUri) ?: return null
        val name = extractProxyBlockName(block)
        if (name.isBlank()) return null
        return insertRawProxyBlock(yaml, name, block) to name
    }

    fun extractActiveRuleTargets(yaml: String): List<String> {
        val out = LinkedHashSet<String>()
        var inRules = false
        for (line in yaml.replace("\r\n", "\n").lines()) {
            val t = line.trim()
            if (line.isNotEmpty() && line[0] != ' ' && line[0] != '\t' && !t.startsWith("#") && t.contains(":")) {
                inRules = t.startsWith("rules:")
                continue
            }
            if (!inRules || t.isEmpty() || t.startsWith("#") || !t.startsWith("-")) continue
            val rawRule = t.removePrefix("-").substringBefore("#").trim()
            if (rawRule.isEmpty()) continue
            val parts = rawRule.split(",").map { it.trim() }
            if (parts.size < 2) continue
            val ruleType = parts[0].uppercase(Locale.US)
            val targets = when {
                ruleType in setOf("AND", "OR", "NOT", "SUB-RULE") -> {
                    val afterParen = rawRule.substringAfterLast(')', "")
                    if (afterParen.isNotBlank()) {
                        afterParen.split(",").map { it.trim() }.filter { it.isNotEmpty() }
                    } else emptyList()
                }
                ruleType == "MATCH" -> parts.drop(1)
                else -> parts.drop(2)
            }
            targets
                .filterNot { it.equals("no-resolve", true) || it.equals("src", true) }
                .filter { it.isNotEmpty() }
                .forEach { out.add(it) }
        }
        return out.toList()
    }

    data class DesktopTopologyRerouteResult(
        val yaml: String,
        val changed: Boolean,
        val modifiedExisting: Boolean,
        val ruleType: String,
        val ruleValue: String,
        val targetProxy: String,
        val summary: String
    )

    data class DesktopMatchedTopologyRule(
        val lineIndex: Int,
        val rawLine: String,
        val ruleType: String,
        val ruleValue: String,
        val currentTarget: String,
        val isExactSingleTarget: Boolean
    )

    private fun parseObservedRuleToken(raw: String): Pair<String, String>? {
        val clean = raw.trim().removePrefix("-").trim().trim('"', '\'')
        if (clean.isEmpty() || clean == "—") return null
        val parenIdx = clean.indexOf('(')
        if (parenIdx > 0 && clean.endsWith(")")) {
            val t = clean.substring(0, parenIdx).trim().uppercase(Locale.US)
            val v = clean.substring(parenIdx + 1, clean.length - 1).trim().trim('"', '\'')
            if (t.isNotEmpty() && t != "MATCH" && t != "FINAL" && v.isNotEmpty()) return t to v
        }
        val parts = clean.split(",").map { it.trim() }
        if (parts.size >= 2) {
            val t = parts[0].uppercase(Locale.US)
            val v = parts[1].trim('"', '\'')
            if (t.isNotEmpty() && t != "MATCH" && t != "FINAL" && v.isNotEmpty() && !t.contains(" ")) return t to v
        }
        return null
    }

    fun findMatchingRulesForTopologyTarget(
        yaml: String,
        targetValue: String,
        isProcess: Boolean,
        observedRules: List<String> = emptyList()
    ): List<DesktopMatchedTopologyRule> {
        val cleanVal = targetValue.trim()
        if (cleanVal.isEmpty()) return emptyList()
        val hostNorm = cleanVal.lowercase(Locale.US).removeSuffix(".")
        val ipv4Regex = Regex("^\\d{1,3}(\\.\\d{1,3}){3}$")
        val isIpv4 = !isProcess && ipv4Regex.matches(hostNorm)
        val isIpv6 = !isProcess && !isIpv4 && hostNorm.contains(":")

        val observedParsed = observedRules.mapNotNull { parseObservedRuleToken(it) }
        val lines = yaml.replace("\r\n", "\n").lines()
        val trailingModSet = setOf("no-resolve", "src")

        var inRules = false
        val byObserved = mutableListOf<DesktopMatchedTopologyRule>()
        val byStatic = mutableListOf<DesktopMatchedTopologyRule>()
        val seenLines = HashSet<Int>()

        for (i in lines.indices) {
            val line = lines[i]
            val trimmed = line.trim()
            val isTopLevel = line.isNotEmpty() && line[0] != ' ' && line[0] != '\t' && !trimmed.startsWith("#") && trimmed.contains(":")
            if (isTopLevel) {
                inRules = trimmed.startsWith("rules:")
                continue
            }
            if (!inRules) continue
            if (trimmed.isEmpty() || trimmed.startsWith("#") || !trimmed.startsWith("-")) continue

            val hashPos = line.indexOf('#')
            val codePart = if (hashPos >= 0) line.substring(0, hashPos) else line
            val rawRule = codePart.trim().removePrefix("-").trim().trim('"', '\'')
            if (rawRule.isEmpty()) continue
            val parts = rawRule.split(",").map { it.trim() }
            if (parts.size < 2) continue
            val rType = parts[0].uppercase(Locale.US)
            if (rType == "MATCH" || rType == "FINAL") continue

            val isLogicRule = rType in setOf("AND", "OR", "NOT", "SUB-RULE")
            val targets = if (isLogicRule) {
                val afterParen = rawRule.substringAfterLast(')', "")
                if (afterParen.isNotBlank()) {
                    afterParen.split(",").map { it.trim() }.filter { it.isNotEmpty() && it.lowercase(Locale.US) !in trailingModSet }
                } else emptyList()
            } else if (parts.size >= 3) {
                parts.drop(2).filter { it.isNotEmpty() && it.lowercase(Locale.US) !in trailingModSet }
            } else emptyList()
            if (targets.isEmpty()) continue

            val rValRaw = if (isLogicRule) {
                val lp = rawRule.indexOf('(')
                val rp = rawRule.lastIndexOf(')')
                if (lp >= 0 && rp > lp) rawRule.substring(lp, rp + 1).trim() else parts.getOrNull(1).orEmpty()
            } else {
                parts.getOrNull(1).orEmpty().trim().trim('"', '\'')
            }
            val rValNorm = rValRaw.lowercase(Locale.US).removeSuffix(".")
            val targetJoined = targets.joinToString(",")

            val isExact = if (!isLogicRule && parts.size >= 3) {
                when {
                    isProcess -> rType == "PROCESS-NAME" && rValRaw.equals(cleanVal, ignoreCase = true)
                    isIpv4 -> rType == "IP-CIDR" && (rValNorm.equals(hostNorm, ignoreCase = true) || rValNorm.equals("$hostNorm/32", ignoreCase = true))
                    isIpv6 -> rType == "IP-CIDR6" && (rValNorm.equals(hostNorm, ignoreCase = true) || rValNorm.equals("$hostNorm/128", ignoreCase = true))
                    else -> (rType == "DOMAIN" || rType == "DOMAIN-SUFFIX" || rType == "DOMAIN-KEYWORD") &&
                        rValNorm.equals(hostNorm, ignoreCase = true)
                }
            } else false

            val matchesObserved = observedParsed.any { (ot, ov) ->
                val ovNorm = ov.lowercase(Locale.US).removeSuffix(".")
                ot == rType && (
                    rValNorm == ovNorm ||
                        (ot == "IP-CIDR" && (rValNorm == "$ovNorm/32" || "$rValNorm/32" == ovNorm)) ||
                        (ot == "IP-CIDR6" && (rValNorm == "$ovNorm/128" || "$rValNorm/128" == ovNorm))
                    )
            }
            if (matchesObserved && seenLines.add(i)) {
                byObserved.add(
                    DesktopMatchedTopologyRule(
                        lineIndex = i,
                        rawLine = rawRule,
                        ruleType = rType,
                        ruleValue = rValRaw,
                        currentTarget = targetJoined,
                        isExactSingleTarget = isExact
                    )
                )
                continue
            }

            val matchesStatic = when {
                isProcess -> (rType == "PROCESS-NAME" && rValRaw.equals(cleanVal, ignoreCase = true)) ||
                    (rType == "PROCESS-PATH" && rValRaw.contains(cleanVal, ignoreCase = true))
                isIpv4 -> rType == "IP-CIDR" && (rValNorm == hostNorm || rValNorm == "$hostNorm/32")
                isIpv6 -> rType == "IP-CIDR6" && (rValNorm == hostNorm || rValNorm == "$hostNorm/128")
                else -> when (rType) {
                    "DOMAIN" -> rValNorm == hostNorm
                    "DOMAIN-SUFFIX" -> rValNorm.isNotEmpty() && (hostNorm == rValNorm || hostNorm.endsWith(".$rValNorm"))
                    "DOMAIN-KEYWORD" -> rValNorm.isNotEmpty() && hostNorm.contains(rValNorm)
                    else -> false
                }
            }
            if (matchesStatic && seenLines.add(i)) {
                byStatic.add(
                    DesktopMatchedTopologyRule(
                        lineIndex = i,
                        rawLine = rawRule,
                        ruleType = rType,
                        ruleValue = rValRaw,
                        currentTarget = targetJoined,
                        isExactSingleTarget = isExact
                    )
                )
            }
        }
        return (byObserved + byStatic).take(8)
    }

    fun applyTopologyEditExistingRule(
        yaml: String,
        ruleType: String,
        ruleValue: String,
        expectedCurrentTarget: String,
        newProxyTarget: String
    ): DesktopTopologyRerouteResult {
        val cleanProxy = newProxyTarget.trim()
        val wantType = ruleType.trim().uppercase(Locale.US)
        val wantValNorm = ruleValue.trim().lowercase(Locale.US).removeSuffix(".")
        if (cleanProxy.isEmpty() || wantType.isEmpty() || wantValNorm.isEmpty()) {
            return DesktopTopologyRerouteResult(yaml, false, false, wantType, ruleValue, cleanProxy, "")
        }

        val normalized = yaml.replace("\r\n", "\n")
        val lines = normalized.lines().toMutableList()
        val trailingModSet = setOf("no-resolve", "src")
        var inRules = false
        var bestIdx = -1
        var fallbackIdx = -1

        for (i in lines.indices) {
            val line = lines[i]
            val trimmed = line.trim()
            val isTopLevel = line.isNotEmpty() && line[0] != ' ' && line[0] != '\t' && !trimmed.startsWith("#") && trimmed.contains(":")
            if (isTopLevel) {
                inRules = trimmed.startsWith("rules:")
                continue
            }
            if (!inRules) continue
            if (trimmed.isEmpty() || trimmed.startsWith("#") || !trimmed.startsWith("-")) continue

            val hashPos = line.indexOf('#')
            val codePart = if (hashPos >= 0) line.substring(0, hashPos) else line
            val rawRule = codePart.trim().removePrefix("-").trim().trim('"', '\'')
            val parts = rawRule.split(",").map { it.trim() }
            if (parts.size < 2) continue
            val rType = parts[0].uppercase(Locale.US)
            if (rType != wantType) continue
            val isLogicRule = rType in setOf("AND", "OR", "NOT", "SUB-RULE")
            val rValRaw = if (isLogicRule) {
                val lp = rawRule.indexOf('(')
                val rp = rawRule.lastIndexOf(')')
                if (lp >= 0 && rp > lp) rawRule.substring(lp, rp + 1).trim() else parts.getOrNull(1).orEmpty()
            } else {
                parts.getOrNull(1).orEmpty().trim().trim('"', '\'')
            }
            if (rValRaw.lowercase(Locale.US).removeSuffix(".") != wantValNorm) continue

            val curTargets = if (isLogicRule) {
                rawRule.substringAfterLast(')', "").split(",").map { it.trim() }
                    .filter { it.isNotEmpty() && it.lowercase(Locale.US) !in trailingModSet }
            } else {
                parts.drop(2).filter { it.isNotEmpty() && it.lowercase(Locale.US) !in trailingModSet }
            }
            val curJoined = curTargets.joinToString(",")
            if (expectedCurrentTarget.isNotBlank() && curJoined.equals(expectedCurrentTarget.trim(), ignoreCase = true)) {
                bestIdx = i
                break
            }
            if (fallbackIdx < 0) fallbackIdx = i
        }

        val idx = if (bestIdx >= 0) bestIdx else fallbackIdx
        if (idx < 0) {
            return DesktopTopologyRerouteResult(yaml, false, false, wantType, ruleValue, cleanProxy, "Правило $wantType,$ruleValue не найдено")
        }

        val line = lines[idx]
        val hashPos = line.indexOf('#')
        val codePart = if (hashPos >= 0) line.substring(0, hashPos) else line
        val inlineComment = if (hashPos >= 0) line.substring(hashPos).trimEnd() else ""
        val indent = line.takeWhile { it == ' ' || it == '\t' }.ifEmpty { "  " }
        val rawRule = codePart.trim().removePrefix("-").trim().trim('"', '\'')
        val isLogicRule = wantType in setOf("AND", "OR", "NOT", "SUB-RULE")
        val commentStr = if (inlineComment.isNotEmpty()) " $inlineComment" else ""

        val updatedLine: String
        val curJoined: String
        if (isLogicRule) {
            val rp = rawRule.lastIndexOf(')')
            val headExpr = if (rp > 0) rawRule.substring(0, rp + 1) else rawRule
            val afterTokens = rawRule.substringAfterLast(')', "").split(",").map { it.trim() }.filter { it.isNotEmpty() }
            val mods = afterTokens.filter { it.lowercase(Locale.US) in trailingModSet }
            curJoined = afterTokens.filter { it.lowercase(Locale.US) !in trailingModSet }.joinToString(",")
            val modsStr = if (mods.isNotEmpty()) "," + mods.joinToString(",") else ""
            updatedLine = "$indent- $headExpr,$cleanProxy$modsStr$commentStr"
        } else {
            val parts = rawRule.split(",").map { it.trim() }
            val rValRaw = parts.getOrNull(1).orEmpty().trim().trim('"', '\'')
            val mods = parts.drop(2).filter { it.lowercase(Locale.US) in trailingModSet }
            curJoined = parts.drop(2).filter { it.isNotEmpty() && it.lowercase(Locale.US) !in trailingModSet }.joinToString(",")
            val modsStr = if (mods.isNotEmpty()) "," + mods.joinToString(",") else ""
            updatedLine = "$indent- $wantType,$rValRaw,$cleanProxy$modsStr$commentStr"
        }

        if (curJoined.equals(cleanProxy, ignoreCase = true)) {
            return DesktopTopologyRerouteResult(
                yaml = yaml,
                changed = false,
                modifiedExisting = true,
                ruleType = wantType,
                ruleValue = ruleValue,
                targetProxy = cleanProxy,
                summary = "Уже настроено: $wantType,$ruleValue → $cleanProxy"
            )
        }
        lines[idx] = updatedLine
        return DesktopTopologyRerouteResult(
            yaml = lines.joinToString("\n"),
            changed = true,
            modifiedExisting = true,
            ruleType = wantType,
            ruleValue = ruleValue,
            targetProxy = cleanProxy,
            summary = "Изменено правило: $wantType,$ruleValue → $cleanProxy"
        )
    }

    /**
     * Обновляет или добавляет правило маршрутизации для перетащенной в Топологии связи:
     * 1) Если уже есть активное конкретное правило, затрагивающее ТОЛЬКО этот адрес/процесс — меняет в нём прокси
     *    (и при наличии вышестоящего перехватывающего правила поднимает его выше, чтобы оно гарантированно срабатывало).
     * 2) Иначе добавляет новое правило (PROCESS-NAME / IP-CIDR / IP-CIDR6 / DOMAIN-SUFFIX / DOMAIN-KEYWORD)
     *    выше первого перехватывающего правила (или сразу после последнего правила выбранного прокси, если конфликтов выше нет).
     */
    fun applyTopologyRerouteRule(
        yaml: String,
        targetValue: String,
        isProcess: Boolean,
        newProxyTarget: String
    ): DesktopTopologyRerouteResult {
        val cleanProxy = newProxyTarget.trim()
        val cleanVal = targetValue.trim()
        if (cleanProxy.isEmpty() || cleanVal.isEmpty()) {
            return DesktopTopologyRerouteResult(yaml, false, false, "", cleanVal, cleanProxy, "")
        }

        val hostNorm = cleanVal.lowercase(Locale.US).removeSuffix(".")
        val ipv4Regex = Regex("^\\d{1,3}(\\.\\d{1,3}){3}$")
        val isIpv4 = !isProcess && ipv4Regex.matches(hostNorm)
        val isIpv6 = !isProcess && !isIpv4 && hostNorm.contains(":")

        val (autoType, autoVal, autoMods) = when {
            isProcess -> Triple("PROCESS-NAME", cleanVal, "")
            isIpv4 -> Triple("IP-CIDR", "$hostNorm/32", ",no-resolve")
            isIpv6 -> Triple("IP-CIDR6", "$hostNorm/128", ",no-resolve")
            hostNorm.contains(".") -> Triple("DOMAIN-SUFFIX", hostNorm, "")
            else -> Triple("DOMAIN-KEYWORD", hostNorm, "")
        }

        val normalized = yaml.replace("\r\n", "\n")
        val lines = normalized.lines().toMutableList()

        var inRules = false
        var rulesHeaderIdx = -1
        var rulesEndIdx = lines.size
        var firstMatchIdx = -1
        var lastForProxyIdx = -1
        var lastForProxyIndent = "  "
        var firstBlockingIdx = -1
        var firstBlockingIndent = "  "

        var specificRuleIdx = -1
        var specificIndent = "  "
        var specificType = ""
        var specificVal = ""
        var specificTrailingMods = emptyList<String>()
        var specificInlineComment = ""
        var specificCurrentTarget = ""

        val trailingModSet = setOf("no-resolve", "src")
        val opaqueRuleTypes = setOf(
            "GEOSITE", "RULE-SET", "GEOIP", "DOMAIN-REGEX",
            "AND", "OR", "NOT", "SUB-RULE", "DST-PORT", "SRC-IP-CIDR", "NETWORK", "IN-TYPE"
        )

        for (i in lines.indices) {
            val line = lines[i]
            val trimmed = line.trim()
            val isTopLevel = line.isNotEmpty() && line[0] != ' ' && line[0] != '\t' && !trimmed.startsWith("#") && trimmed.contains(":")
            if (isTopLevel) {
                if (inRules) {
                    rulesEndIdx = i
                    inRules = false
                }
                if (trimmed.startsWith("rules:")) {
                    inRules = true
                    rulesHeaderIdx = i
                    rulesEndIdx = lines.size
                }
                continue
            }
            if (!inRules) continue
            if (trimmed.isEmpty() || trimmed.startsWith("#") || !trimmed.startsWith("-")) continue

            val hashPos = line.indexOf('#')
            val codePart = if (hashPos >= 0) line.substring(0, hashPos) else line
            val inlineComment = if (hashPos >= 0) line.substring(hashPos).trimEnd() else ""
            val indent = line.takeWhile { it == ' ' || it == '\t' }.ifEmpty { "  " }
            val rawRule = codePart.trim().removePrefix("-").trim().trim('"', '\'')
            if (rawRule.isEmpty()) continue

            val parts = rawRule.split(",").map { it.trim() }
            if (parts.size < 2) continue
            val rType = parts[0].uppercase(Locale.US)

            if (rType == "MATCH") {
                if (firstMatchIdx < 0) firstMatchIdx = i
                continue
            }

            val targets = when {
                rType in setOf("AND", "OR", "NOT", "SUB-RULE") -> {
                    val afterParen = rawRule.substringAfterLast(')', "")
                    if (afterParen.isNotBlank()) {
                        afterParen.split(",").map { it.trim() }.filter { it.isNotEmpty() && it.lowercase(Locale.US) !in trailingModSet }
                    } else emptyList()
                }
                parts.size >= 3 -> {
                    parts.drop(2).filter { it.isNotEmpty() && it.lowercase(Locale.US) !in trailingModSet }
                }
                else -> emptyList()
            }

            if (targets.any { it.equals(cleanProxy, ignoreCase = true) }) {
                lastForProxyIdx = i
                lastForProxyIndent = indent
            }

            val rValRaw = if (parts.size >= 2) parts[1].trim().trim('"', '\'') else ""
            val rValNorm = rValRaw.lowercase(Locale.US).removeSuffix(".")
            val targetJoined = targets.joinToString(",")
            val isSameTarget = targetJoined.equals(cleanProxy, ignoreCase = true)

            val isExactSingleTarget = if (parts.size >= 3) {
                when {
                    isProcess -> rType == "PROCESS-NAME" && rValRaw.equals(cleanVal, ignoreCase = true)
                    isIpv4 -> rType == "IP-CIDR" && (rValNorm.equals(hostNorm, ignoreCase = true) || rValNorm.equals("$hostNorm/32", ignoreCase = true))
                    isIpv6 -> rType == "IP-CIDR6" && (rValNorm.equals(hostNorm, ignoreCase = true) || rValNorm.equals("$hostNorm/128", ignoreCase = true))
                    else -> (rType == "DOMAIN" || rType == "DOMAIN-SUFFIX" || rType == "DOMAIN-KEYWORD") &&
                        rValNorm.equals(hostNorm, ignoreCase = true)
                }
            } else false

            if (specificRuleIdx < 0 && isExactSingleTarget) {
                specificRuleIdx = i
                specificIndent = indent
                specificType = rType
                specificVal = rValRaw
                specificTrailingMods = parts.drop(2).filter { it.lowercase(Locale.US) in trailingModSet }
                specificInlineComment = inlineComment
                specificCurrentTarget = targetJoined
            }

            val isUdp443RejectGuard = rType == "AND" &&
                targetJoined.uppercase(Locale.US).startsWith("REJECT") &&
                rValNorm.replace(" ", "").contains("(network,udp)") &&
                rValNorm.replace(" ", "").contains("(dst-port,443)")
            if (firstBlockingIdx < 0 && !isExactSingleTarget && !isSameTarget && !isUdp443RejectGuard) {
                val couldIntercept = when {
                    rType in opaqueRuleTypes -> true
                    isProcess -> rType == "PROCESS-PATH" && rValRaw.contains(cleanVal, ignoreCase = true)
                    isIpv4 || isIpv6 -> rType == "IP-CIDR" || rType == "IP-CIDR6"
                    else -> when (rType) {
                        "DOMAIN-SUFFIX" -> rValNorm.isNotEmpty() && (hostNorm == rValNorm || hostNorm.endsWith(".$rValNorm"))
                        "DOMAIN-KEYWORD" -> rValNorm.isNotEmpty() && hostNorm.contains(rValNorm)
                        "DOMAIN" -> hostNorm == rValNorm
                        else -> false
                    }
                }
                if (couldIntercept) {
                    firstBlockingIdx = i
                    firstBlockingIndent = indent
                }
            }
        }

        if (specificRuleIdx >= 0) {
            val needsMoveUp = firstBlockingIdx in 0 until specificRuleIdx
            if (specificCurrentTarget.equals(cleanProxy, ignoreCase = true) && !needsMoveUp) {
                return DesktopTopologyRerouteResult(
                    yaml = yaml,
                    changed = false,
                    modifiedExisting = true,
                    ruleType = specificType,
                    ruleValue = specificVal,
                    targetProxy = cleanProxy,
                    summary = "Уже настроено: $specificType,$specificVal → $cleanProxy"
                )
            }
            val modsStr = if (specificTrailingMods.isNotEmpty()) "," + specificTrailingMods.joinToString(",") else ""
            val commentStr = if (specificInlineComment.isNotEmpty()) " $specificInlineComment" else ""
            val updatedLine = "$specificIndent- $specificType,$specificVal,$cleanProxy$modsStr$commentStr"
            if (needsMoveUp) {
                lines.removeAt(specificRuleIdx)
                lines.add(firstBlockingIdx, updatedLine)
            } else {
                lines[specificRuleIdx] = updatedLine
            }
            return DesktopTopologyRerouteResult(
                yaml = lines.joinToString("\n"),
                changed = true,
                modifiedExisting = true,
                ruleType = specificType,
                ruleValue = specificVal,
                targetProxy = cleanProxy,
                summary = "Изменено правило: $specificType,$specificVal → $cleanProxy"
            )
        }

        val preferredIdx = when {
            lastForProxyIdx >= 0 -> lastForProxyIdx + 1
            firstMatchIdx >= 0 -> firstMatchIdx
            rulesHeaderIdx >= 0 -> {
                var insertAt = rulesEndIdx.coerceAtMost(lines.size)
                while (insertAt > rulesHeaderIdx + 1 && lines[insertAt - 1].isBlank()) {
                    insertAt--
                }
                insertAt
            }
            else -> -1
        }
        val insertIndent = if (firstBlockingIdx in 0 until preferredIdx) firstBlockingIndent else lastForProxyIndent
        val newLine = "$insertIndent- $autoType,$autoVal,$cleanProxy$autoMods"

        when {
            preferredIdx >= 0 && firstBlockingIdx in 0 until preferredIdx -> {
                lines.add(firstBlockingIdx, newLine)
            }
            preferredIdx >= 0 -> {
                lines.add(preferredIdx, newLine)
            }
            else -> {
                if (lines.isNotEmpty() && lines.last().isNotBlank()) lines.add("")
                lines.add("rules:")
                lines.add(newLine)
            }
        }

        return DesktopTopologyRerouteResult(
            yaml = lines.joinToString("\n"),
            changed = true,
            modifiedExisting = false,
            ruleType = autoType,
            ruleValue = autoVal,
            targetProxy = cleanProxy,
            summary = "Добавлено правило: $autoType,$autoVal,$cleanProxy"
        )
    }

    private val GEOSITE_SERVICE_DOMAINS: Map<String, Set<String>> = mapOf(
        "youtube" to setOf("youtube.com", "youtu.be", "googlevideo.com", "ytimg.com", "yt3.ggpht.com", "youtube-nocookie.com"),
        "discord" to setOf("discord.com", "discord.gg", "discordapp.com", "discordapp.net", "discord.media", "discordcdn.com"),
        "instagram" to setOf("instagram.com", "cdninstagram.com", "ig.me"),
        "twitter" to setOf("twitter.com", "x.com", "t.co", "twimg.com"),
        "openai" to setOf("openai.com", "chatgpt.com", "oaistatic.com", "oaiusercontent.com"),
        "telegram" to setOf("telegram.org", "t.me", "telegram.me"),
        "twitch" to setOf("twitch.tv", "ttvnw.net", "jtvnw.net"),
        "netflix" to setOf("netflix.com", "nflxvideo.net", "nflxext.com", "nflximg.net"),
        "spotify" to setOf("spotify.com", "scdn.co", "spoti.fi"),
        "rutracker" to setOf("rutracker.org", "rutracker.net", "rutracker.cc"),
        "facebook" to setOf("facebook.com", "fbcdn.net", "fb.com", "messenger.com"),
        "tiktok" to setOf("tiktok.com", "tiktokcdn.com", "tiktokv.com", "musical.ly"),
        "steam" to setOf("steampowered.com", "steamcommunity.com", "steamstatic.com", "steamcontent.com"),
        "github" to setOf("github.com", "githubusercontent.com", "githubassets.com"),
        "reddit" to setOf("reddit.com", "redd.it", "redditstatic.com", "redditmedia.com"),
        "whatsapp" to setOf("whatsapp.com", "whatsapp.net"),
        "anthropic" to setOf("anthropic.com", "claude.ai"),
        "notion" to setOf("notion.so", "notion.site"),
        "medium" to setOf("medium.com"),
        "soundcloud" to setOf("soundcloud.com", "sndcdn.com"),
        "patreon" to setOf("patreon.com"),
        "canva" to setOf("canva.com"),
        "figma" to setOf("figma.com")
    )

    fun geositeCategoryCoversDomain(category: String, domain: String): Boolean {
        val cat = category.trim().lowercase(Locale.US)
        val host = domain.trim().lowercase(Locale.US).removeSuffix(".")
        val mapped = GEOSITE_SERVICE_DOMAINS[cat] ?: return false
        return mapped.any { d -> host == d || host.endsWith(".$d") }
    }

    /**
     * Geo-совместимое умное обновление правила для домена:
     * - если выше в rules уже стоит односервисное правило GEOSITE (например GEOSITE,youtube,ProxyA),
     *   обновляет именно его на newProxyTarget (чтобы YouTube и его CDN googlevideo/ytimg не расщеплялись),
     *   либо пропускает, если GEOSITE уже ведёт в newProxyTarget (без дублирования DOMAIN-SUFFIX);
     * - для широких GEOSITE/GEOIP/RULE-SET или при наличии явного доменного правила делегирует в applyTopologyRerouteRule,
     *   поднимая точечное DOMAIN-SUFFIX правило выше перехватывающих правил.
     */
    fun applySmartRuleForDomain(
        yaml: String,
        domain: String,
        newProxyTarget: String
    ): DesktopTopologyRerouteResult {
        val hostNorm = domain.trim().lowercase(Locale.US).removeSuffix(".")
        val cleanProxy = newProxyTarget.trim()
        if (hostNorm.isEmpty() || cleanProxy.isEmpty()) {
            return DesktopTopologyRerouteResult(yaml, false, false, "", domain, cleanProxy, "")
        }
        val normalized = normalizeYaml(yaml)
        val lines = normalized.split("\n").toMutableList()
        var inRules = false
        val trailingModSet = setOf("no-resolve", "src", "udp", "tcp")

        for (i in lines.indices) {
            val line = lines[i]
            val trimmed = line.trim()
            if (!inRules) {
                if (!trimmed.startsWith("#") && trimmed.matches(Regex("^rules\\s*:.*"))) {
                    inRules = true
                }
                continue
            }
            if (trimmed.isNotEmpty() && !trimmed.startsWith("#") && !trimmed.startsWith("-") &&
                !line.startsWith(" ") && !line.startsWith("\t") && trimmed.contains(":")
            ) {
                break
            }
            if (trimmed.isEmpty() || trimmed.startsWith("#") || !trimmed.startsWith("-")) continue

            val hashPos = line.indexOf('#')
            val codePart = if (hashPos >= 0) line.substring(0, hashPos) else line
            val inlineComment = if (hashPos >= 0) line.substring(hashPos).trimEnd() else ""
            val indent = line.takeWhile { it == ' ' || it == '\t' }.ifEmpty { "  " }
            val rawRule = codePart.trim().removePrefix("-").trim().trim('"', '\'')
            val parts = rawRule.split(",").map { it.trim() }
            if (parts.size < 3) continue
            val rType = parts[0].uppercase(Locale.US)
            val rValRaw = parts[1].trim().trim('"', '\'')
            val rValNorm = rValRaw.lowercase(Locale.US).removeSuffix(".")
            val targets = parts.drop(2).filter { it.isNotEmpty() && it.lowercase(Locale.US) !in trailingModSet }
            val trailingMods = parts.drop(2).filter { it.lowercase(Locale.US) in trailingModSet }
            val targetJoined = targets.joinToString(",")

            val isExplicitDomainMatch = when (rType) {
                "DOMAIN" -> hostNorm == rValNorm
                "DOMAIN-SUFFIX" -> rValNorm.isNotEmpty() && (hostNorm == rValNorm || hostNorm.endsWith(".$rValNorm"))
                "DOMAIN-KEYWORD" -> rValNorm.isNotEmpty() && hostNorm.contains(rValNorm)
                else -> false
            }
            if (isExplicitDomainMatch) {
                break
            }
            if (rType == "GEOSITE" && geositeCategoryCoversDomain(rValNorm, hostNorm)) {
                if (targetJoined.equals(cleanProxy, ignoreCase = true)) {
                    return DesktopTopologyRerouteResult(
                        yaml = yaml,
                        changed = false,
                        modifiedExisting = true,
                        ruleType = "GEOSITE",
                        ruleValue = rValRaw,
                        targetProxy = cleanProxy,
                        summary = "Уже покрыто правилом GEOSITE,$rValRaw → $cleanProxy"
                    )
                }
                val modsStr = if (trailingMods.isNotEmpty()) "," + trailingMods.joinToString(",") else ""
                val commentStr = if (inlineComment.isNotEmpty()) " $inlineComment" else ""
                lines[i] = "$indent- GEOSITE,$rValRaw,$cleanProxy$modsStr$commentStr"
                return DesktopTopologyRerouteResult(
                    yaml = lines.joinToString("\n"),
                    changed = true,
                    modifiedExisting = true,
                    ruleType = "GEOSITE",
                    ruleValue = rValRaw,
                    targetProxy = cleanProxy,
                    summary = "Обновлено Geo-правило: GEOSITE,$rValRaw → $cleanProxy"
                )
            }
        }

        return applyTopologyRerouteRule(
            yaml = yaml,
            targetValue = hostNorm,
            isProcess = false,
            newProxyTarget = cleanProxy
        )
    }

    private data class DesktopParsedRuleLine(
        val prefixKey: String,
        val targets: List<String>,
        val leading: String,
        val quoteChar: String,
        val beforeTargets: String,
        val afterTargets: String,
        val inlineComment: String
    )

    private fun parseActiveRuleLineForRedirect(line: String): DesktopParsedRuleLine? {
        val trimmedStart = line.trimStart()
        if (trimmedStart.isEmpty() || trimmedStart.startsWith("#") || !trimmedStart.startsWith("-")) return null
        val dashIdx = line.indexOf('-')
        if (dashIdx < 0) return null
        val afterDash = line.substring(dashIdx + 1)
        val wsLen = afterDash.indexOfFirst { !it.isWhitespace() }.let { if (it < 0) afterDash.length else it }
        val leading = line.substring(0, dashIdx + 1 + wsLen)
        val rest = afterDash.substring(wsLen)
        if (rest.isEmpty()) return null

        var inSingle = false
        var inDouble = false
        var commentIdx = -1
        for (i in rest.indices) {
            val ch = rest[i]
            if (ch == '\'' && !inDouble) inSingle = !inSingle
            else if (ch == '"' && !inSingle) inDouble = !inDouble
            else if (ch == '#' && !inSingle && !inDouble && (i == 0 || rest[i - 1].isWhitespace())) {
                commentIdx = i
                break
            }
        }
        val bodyRaw = (if (commentIdx >= 0) rest.substring(0, commentIdx) else rest).trimEnd()
        val inlineComment = if (commentIdx >= 0) rest.substring(commentIdx - (rest.substring(0, commentIdx).length - bodyRaw.length)) else ""
        if (bodyRaw.isEmpty()) return null

        val quoteChar = when {
            bodyRaw.length >= 2 && bodyRaw.startsWith("\"") && bodyRaw.endsWith("\"") -> "\""
            bodyRaw.length >= 2 && bodyRaw.startsWith("'") && bodyRaw.endsWith("'") -> "'"
            else -> ""
        }
        val inner = if (quoteChar.isNotEmpty()) bodyRaw.substring(1, bodyRaw.length - 1) else bodyRaw
        val parts = inner.split(',')
        if (parts.size < 2) return null

        val ruleType = parts[0].trim().uppercase(Locale.US)
        val firstTargetIdx = when {
            ruleType == "MATCH" -> 1
            ruleType in setOf("AND", "OR", "NOT", "SUB-RULE") -> {
                val closeParenIdx = inner.lastIndexOf(')')
                if (closeParenIdx < 0) return null
                val beforeParen = inner.substring(0, closeParenIdx + 1)
                val afterParen = inner.substring(closeParenIdx + 1).removePrefix(",")
                val tailParts = afterParen.split(',').map { it.trim() }.filter { it.isNotEmpty() }
                if (tailParts.isEmpty()) return null
                var lastT = tailParts.lastIndex
                while (lastT > 0 && (tailParts[lastT].equals("no-resolve", true) || tailParts[lastT].equals("src", true))) {
                    lastT--
                }
                val tList = tailParts.subList(0, lastT + 1)
                val mods = if (lastT + 1 <= tailParts.lastIndex) "," + tailParts.subList(lastT + 1, tailParts.size).joinToString(",") else ""
                return DesktopParsedRuleLine(
                    prefixKey = beforeParen.trim(),
                    targets = tList,
                    leading = leading,
                    quoteChar = quoteChar,
                    beforeTargets = beforeParen,
                    afterTargets = mods,
                    inlineComment = inlineComment
                )
            }
            else -> 2
        }
        if (firstTargetIdx > parts.lastIndex) return null
        var lastTargetIdx = parts.lastIndex
        while (lastTargetIdx > firstTargetIdx && (parts[lastTargetIdx].trim().equals("no-resolve", true) || parts[lastTargetIdx].trim().equals("src", true))) {
            lastTargetIdx--
        }
        val targets = parts.subList(firstTargetIdx, lastTargetIdx + 1).map { it.trim() }.filter { it.isNotEmpty() }
        if (targets.isEmpty()) return null
        val beforeParts = parts.subList(0, firstTargetIdx)
        val afterParts = if (lastTargetIdx + 1 <= parts.lastIndex) parts.subList(lastTargetIdx + 1, parts.size) else emptyList()
        return DesktopParsedRuleLine(
            prefixKey = beforeParts.joinToString(",") { it.trim() },
            targets = targets,
            leading = leading,
            quoteChar = quoteChar,
            beforeTargets = beforeParts.joinToString(","),
            afterTargets = if (afterParts.isNotEmpty()) "," + afterParts.joinToString(",") else "",
            inlineComment = inlineComment
        )
    }

    private fun findRulesSectionRange(lines: List<String>): IntRange? {
        val startHeader = lines.indexOfFirst {
            val t = it.trim()
            !t.startsWith("#") && it.firstOrNull()?.isWhitespace() != true && t.startsWith("rules:")
        }
        if (startHeader < 0) return null
        var end = lines.size
        for (i in (startHeader + 1) until lines.size) {
            val raw = lines[i]
            val t = raw.trim()
            if (t.isNotEmpty() && !t.startsWith("#") && !raw.first().isWhitespace() && t.endsWith(":")) {
                end = i
                break
            }
        }
        return (startHeader + 1) until end
    }

    fun countActiveRulesTargeting(yaml: String, targetName: String): Int {
        if (targetName.isBlank()) return 0
        val lines = yaml.replace("\r\n", "\n").lines()
        val range = findRulesSectionRange(lines) ?: return 0
        var count = 0
        for (i in range) {
            val parsed = parseActiveRuleLineForRedirect(lines[i]) ?: continue
            if (parsed.targets.any { it.equals(targetName, ignoreCase = true) }) count++
        }
        return count
    }

    fun redirectActiveRulesForTarget(
        yaml: String,
        fromTarget: String,
        toTarget: String
    ): Pair<String, List<String>> {
        if (fromTarget.isBlank() || toTarget.isBlank() || fromTarget.equals(toTarget, ignoreCase = true)) {
            return yaml to emptyList()
        }
        val lines = yaml.replace("\r\n", "\n").lines().toMutableList()
        val range = findRulesSectionRange(lines) ?: return yaml to emptyList()
        val redirectedPrefixes = ArrayList<String>()
        for (i in range) {
            val parsed = parseActiveRuleLineForRedirect(lines[i]) ?: continue
            if (parsed.targets.any { it.equals(fromTarget, ignoreCase = true) }) {
                redirectedPrefixes.add(parsed.prefixKey)
                val newTargets = parsed.targets.map { if (it.equals(fromTarget, ignoreCase = true)) toTarget else it }.distinct()
                val newInner = "${parsed.beforeTargets},${newTargets.joinToString(",")}${parsed.afterTargets}"
                lines[i] = "${parsed.leading}${parsed.quoteChar}$newInner${parsed.quoteChar}${parsed.inlineComment}"
            }
        }
        return lines.joinToString("\n") to redirectedPrefixes
    }

    fun countRestorableRulesForTarget(yaml: String, backup: DesktopRuleRedirectBackup): Int {
        if (backup.redirectedTo.isBlank()) return 0
        val allPairs = mutableListOf<Pair<String, Set<String>>>()
        if (backup.rulePrefixes.isNotEmpty()) {
            allPairs.add(backup.disabledTarget to backup.rulePrefixes.toHashSet())
        }
        backup.extraGroupRules.forEach { (grp, list) ->
            if (list.isNotEmpty()) allPairs.add(grp to list.toHashSet())
        }
        if (allPairs.isEmpty()) return 0
        val lines = yaml.replace("\r\n", "\n").lines()
        val range = findRulesSectionRange(lines) ?: return 0
        var count = 0
        for (i in range) {
            val parsed = parseActiveRuleLineForRedirect(lines[i]) ?: continue
            if (parsed.targets.any { it.equals(backup.redirectedTo, ignoreCase = true) } &&
                allPairs.any { (_, set) -> parsed.prefixKey in set }
            ) {
                count++
            }
        }
        return count
    }

    fun restoreRedirectedRulesForTarget(
        yaml: String,
        backup: DesktopRuleRedirectBackup
    ): Pair<String, Int> {
        if (backup.redirectedTo.isBlank()) return yaml to 0
        val prefixToOriginal = LinkedHashMap<String, String>()
        backup.rulePrefixes.forEach { prefixToOriginal[it] = backup.disabledTarget }
        backup.extraGroupRules.forEach { (grp, list) ->
            list.forEach { prefixToOriginal[it] = grp }
        }
        if (prefixToOriginal.isEmpty()) return yaml to 0
        val lines = yaml.replace("\r\n", "\n").lines().toMutableList()
        val range = findRulesSectionRange(lines) ?: return yaml to 0
        var restored = 0
        for (i in range) {
            val parsed = parseActiveRuleLineForRedirect(lines[i]) ?: continue
            val origTarget = prefixToOriginal[parsed.prefixKey] ?: continue
            if (parsed.targets.any { it.equals(backup.redirectedTo, ignoreCase = true) }) {
                val newTargets = parsed.targets.map { if (it.equals(backup.redirectedTo, ignoreCase = true)) origTarget else it }.distinct()
                val newInner = "${parsed.beforeTargets},${newTargets.joinToString(",")}${parsed.afterTargets}"
                lines[i] = "${parsed.leading}${parsed.quoteChar}$newInner${parsed.quoteChar}${parsed.inlineComment}"
                restored++
            }
        }
        return lines.joinToString("\n") to restored
    }

    /**
     * Находит активные прокси из секции proxies:, которые используются ИСКЛЮЧИТЕЛЬНО указанной группой
     * (не участвуют ни в одной другой активной proxy-group и не используются напрямую в активных rules:).
     */
    fun findExclusiveActiveMemberProxies(yaml: String, groupName: String): List<String> {
        val groups = parseProxyGroupEntries(yaml)
        val proxies = parseProxyEntries(yaml)
        val targetGroup = groups.firstOrNull { it.name.equals(groupName, ignoreCase = true) } ?: return emptyList()
        val activeProxyNames = proxies.filterNot { it.commented }.map { it.name }
        if (activeProxyNames.isEmpty()) return emptyList()
        val builtins = setOf("DIRECT", "REJECT")
        val otherActiveGroups = groups.filter { !it.commented && !it.name.equals(groupName, ignoreCase = true) }
        val activeRuleTargets = extractActiveRuleTargets(yaml)

        return targetGroup.proxies
            .map { it.trim() }
            .filter { m -> m.isNotEmpty() && m.uppercase(Locale.US) !in builtins }
            .distinctBy { it.lowercase(Locale.US) }
            .mapNotNull { member -> activeProxyNames.firstOrNull { it.equals(member, ignoreCase = true) } }
            .filter { proxyName ->
                val usedInOtherGroup = otherActiveGroups.any { g ->
                    g.proxies.any { it.equals(proxyName, ignoreCase = true) }
                }
                val usedDirectlyInRules = activeRuleTargets.any { it.equals(proxyName, ignoreCase = true) }
                !usedInOtherGroup && !usedDirectlyInRules
            }
    }

    /**
     * Находит активные proxy-groups, жёстко привязанные к конкретному прокси
     * (группа с именем Proxy-<proxyName> либо группа, где этот прокси — единственный несистемный участник).
     */
    fun findLinkedGroupsForProxy(yaml: String, proxyName: String, onlyActive: Boolean = true): List<String> {
        val groups = parseProxyGroupEntries(yaml)
        val builtins = setOf("DIRECT", "REJECT")
        return groups.filter { g ->
            (!onlyActive || !g.commented) && run {
                val nonBuiltin = g.proxies.filterNot { it.uppercase(Locale.US) in builtins }
                g.name.equals("Proxy-$proxyName", ignoreCase = true) ||
                    (nonBuiltin.size == 1 && nonBuiltin.first().equals(proxyName, ignoreCase = true))
            }
        }.map { it.name }
    }

    private val RULE_TRAILING_MODIFIERS = setOf("no-resolve", "src")

    fun parseTargetWithMode(rawTarget: String): Pair<DesktopRuleMultiHopMode, List<String>> {
        if (rawTarget.isBlank()) return DesktopRuleMultiHopMode.DEFAULT to emptyList()
        val tokens = rawTarget.split(",")
            .map { it.trim() }
            .filter { it.isNotEmpty() && it.lowercase(Locale.US) !in RULE_TRAILING_MODIFIERS }
        if (tokens.isEmpty()) return DesktopRuleMultiHopMode.DEFAULT to emptyList()
        val explicit = DesktopRuleMultiHopMode.fromTokenOrNull(tokens.first())
        val mode = explicit ?: DesktopRuleMultiHopMode.DEFAULT
        val rawHops = if (explicit != null) tokens.drop(1) else tokens
        val out = mutableListOf<String>()
        for (h in rawHops) {
            if (DesktopRuleMultiHopMode.isModeToken(h)) continue
            if (out.none { it.equals(h, ignoreCase = true) }) out.add(h)
        }
        return mode to out
    }

    fun hasExplicitModeToken(rawTarget: String): Boolean {
        val first = rawTarget.split(",")
            .map { it.trim() }
            .firstOrNull { it.isNotEmpty() && it.lowercase(Locale.US) !in RULE_TRAILING_MODIFIERS }
            ?: return false
        return DesktopRuleMultiHopMode.fromTokenOrNull(first) != null
    }

    fun formatTargetWithMode(hops: List<String>, mode: DesktopRuleMultiHopMode = DesktopRuleMultiHopMode.DEFAULT): String {
        val clean = mutableListOf<String>()
        for (raw in hops) {
            val h = raw.trim()
            if (h.isEmpty() || DesktopRuleMultiHopMode.isModeToken(h) || h.lowercase(Locale.US) in RULE_TRAILING_MODIFIERS) continue
            if (clean.none { it.equals(h, ignoreCase = true) }) clean.add(h)
        }
        if (clean.isEmpty()) return ""
        return if (clean.size >= 2 && (mode == DesktopRuleMultiHopMode.CHAIN || mode == DesktopRuleMultiHopMode.PRIO)) {
            "${mode.token},${clean.joinToString(",")}"
        } else {
            clean.joinToString(",")
        }
    }

    fun formatTargetDisplay(rawTarget: String, globalPriorityMode: Boolean = false): String {
        val (mode, hops) = parseTargetWithMode(rawTarget)
        if (hops.isEmpty()) return rawTarget.trim()
        if (hops.size == 1) return hops.first()
        val isPrio = when (mode) {
            DesktopRuleMultiHopMode.CHAIN -> false
            DesktopRuleMultiHopMode.PRIO -> true
            DesktopRuleMultiHopMode.DEFAULT -> globalPriorityMode
        }
        val sep = if (isPrio) " > " else " → "
        val prefix = when (mode) {
            DesktopRuleMultiHopMode.CHAIN -> "[Цепь] "
            DesktopRuleMultiHopMode.PRIO -> "[Приор.] "
            DesktopRuleMultiHopMode.DEFAULT -> ""
        }
        return prefix + hops.joinToString(sep)
    }

    fun splitTopLevelCommas(raw: String): List<String> {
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
                if (c == '{' || c == '[' || c == '(') depth++
                else if (c == '}' || c == ']' || c == ')') depth = (depth - 1).coerceAtLeast(0)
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

    fun parseRuleLine(line: String, lineIndex: Int): DesktopRuleEntry? {
        val trimmedStart = line.trimStart()
        if (trimmedStart.isEmpty()) return null
        val enabled = !trimmedStart.startsWith("#")
        val afterComment = if (enabled) trimmedStart else trimmedStart.removePrefix("#").trimStart()
        if (!afterComment.startsWith("-")) return null
        val rest = afterComment.substring(1).trimStart()
        if (rest.isEmpty()) return null

        var inS = false
        var inD = false
        var cut = rest.length
        for (i in rest.indices) {
            val c = rest[i]
            if (c == '\'' && !inD) inS = !inS
            else if (c == '"' && !inS) inD = !inD
            else if (c == '#' && !inS && !inD && (i == 0 || rest[i - 1].isWhitespace())) {
                cut = i
                break
            }
        }
        val bodyRaw = rest.substring(0, cut).trim()
        val inlineComment = if (cut < rest.length) rest.substring(cut).trimEnd() else ""
        if (bodyRaw.isEmpty()) return null
        val inner = bodyRaw.removeSurrounding("\"").removeSurrounding("'")
        val parts = splitTopLevelCommas(inner).map { it.trim() }
        if (parts.size < 2) return null
        val rType = parts[0].uppercase(Locale.US)
        if (rType.isEmpty() || !rType.all { it.isLetterOrDigit() || it == '-' }) return null
        if (rType != "MATCH" && parts.size < 3) return null
        val targetStart = if (rType == "MATCH") 1 else 2
        var targetEnd = parts.lastIndex
        val mods = mutableListOf<String>()
        while (targetEnd > targetStart && parts[targetEnd].lowercase(Locale.US) in RULE_TRAILING_MODIFIERS) {
            mods.add(0, parts[targetEnd])
            targetEnd--
        }
        val value = if (rType == "MATCH") "" else parts[1]
        val targetParts = parts.subList(targetStart, targetEnd + 1).filter { it.isNotEmpty() }
        if (targetParts.isEmpty()) return null
        return DesktopRuleEntry(
            lineIndex = lineIndex,
            enabled = enabled,
            type = rType,
            value = value,
            target = targetParts.joinToString(","),
            modifiers = mods.joinToString(","),
            inlineComment = inlineComment,
            rawLine = inner
        )
    }

    fun formatRuleLine(
        enabled: Boolean,
        ruleType: String,
        value: String,
        target: String,
        modifiers: String = "",
        inlineComment: String = ""
    ): String {
        val cleanType = ruleType.trim().uppercase(Locale.US).ifEmpty { "DOMAIN-SUFFIX" }
        val cleanVal = value.trim()
        val cleanTarget = target.trim().ifEmpty { "DIRECT" }
        val cleanMods = modifiers.trim().trimStart(',')
        val body = buildString {
            append(cleanType)
            if (cleanType != "MATCH") {
                append(',')
                append(cleanVal)
            }
            append(',')
            append(cleanTarget)
            if (cleanMods.isNotEmpty()) {
                append(',')
                append(cleanMods)
            }
        }
        val safeBody = if (body.contains(": ") || body.contains(" #") || body.endsWith(":")) yamlQuoteSafe(body) else body
        val prefix = if (enabled) "  - " else "  # - "
        val cmt = if (inlineComment.isNotBlank()) " ${inlineComment.trim()}" else ""
        return "$prefix$safeBody$cmt"
    }

    fun extractAllRules(yaml: String): List<DesktopRuleEntry> {
        val out = mutableListOf<DesktopRuleEntry>()
        var inRules = false
        val lines = yaml.replace("\r\n", "\n").split("\n")
        for (i in lines.indices) {
            val line = lines[i]
            val t = line.trim()
            if (line.isNotEmpty() && line[0] != ' ' && line[0] != '\t' && !t.startsWith("#") && t.contains(":")) {
                inRules = t.startsWith("rules:")
                continue
            }
            if (!inRules) continue
            val parsed = parseRuleLine(line, i) ?: continue
            out.add(parsed)
        }
        return out
    }

    fun updateRuleLineAt(
        yaml: String,
        lineIndex: Int,
        enabled: Boolean,
        ruleType: String,
        value: String,
        target: String,
        modifiers: String = "",
        inlineComment: String = ""
    ): String {
        val lines = yaml.replace("\r\n", "\n").split("\n").toMutableList()
        if (lineIndex !in lines.indices) return yaml
        lines[lineIndex] = formatRuleLine(enabled, ruleType, value, target, modifiers, inlineComment)
        return lines.joinToString("\n")
    }

    fun toggleRuleLineAt(yaml: String, lineIndex: Int, enabled: Boolean): String {
        val lines = yaml.replace("\r\n", "\n").split("\n").toMutableList()
        if (lineIndex !in lines.indices) return yaml
        val parsed = parseRuleLine(lines[lineIndex], lineIndex) ?: return yaml
        lines[lineIndex] = formatRuleLine(enabled, parsed.type, parsed.value, parsed.target, parsed.modifiers, parsed.inlineComment)
        return lines.joinToString("\n")
    }

    fun deleteRuleLineAt(yaml: String, lineIndex: Int): String {
        val lines = yaml.replace("\r\n", "\n").split("\n").toMutableList()
        if (lineIndex !in lines.indices) return yaml
        lines.removeAt(lineIndex)
        return lines.joinToString("\n")
    }

    fun upsertRuleEntry(
        yaml: String,
        ruleType: String,
        value: String,
        target: String,
        modifiers: String = "",
        enabled: Boolean = true
    ): String {
        val cleanType = ruleType.trim().uppercase(Locale.US).ifEmpty { "DOMAIN-SUFFIX" }
        val cleanVal = if (cleanType == "MATCH") "" else value.trim()
        val cleanTarget = target.trim().ifEmpty { "DIRECT" }
        val lines = yaml.replace("\r\n", "\n").split("\n").toMutableList()
        var inRules = false
        var rulesIdx = -1
        var matchIdx = -1
        for (i in lines.indices) {
            val line = lines[i]
            val t = line.trim()
            if (line.isNotEmpty() && line[0] != ' ' && line[0] != '\t' && !t.startsWith("#") && t.contains(":")) {
                if (t.startsWith("rules:")) {
                    inRules = true
                    rulesIdx = i
                } else {
                    inRules = false
                }
                continue
            }
            if (!inRules) continue
            val parsed = parseRuleLine(line, i) ?: continue
            if (parsed.type == "MATCH" && matchIdx < 0) matchIdx = i
            val sameType = parsed.type.equals(cleanType, ignoreCase = true)
            val sameVal = if (cleanType == "MATCH") true else parsed.value.equals(cleanVal, ignoreCase = true)
            if (sameType && sameVal) {
                lines[i] = formatRuleLine(enabled, cleanType, cleanVal, cleanTarget, modifiers.ifBlank { parsed.modifiers }, parsed.inlineComment)
                return lines.joinToString("\n")
            }
        }
        val autoMods = modifiers.ifBlank {
            if (cleanType in setOf("IP-CIDR", "IP-CIDR6", "GEOIP")) "no-resolve" else ""
        }
        val newLine = formatRuleLine(enabled, cleanType, cleanVal, cleanTarget, autoMods)
        when {
            matchIdx >= 0 -> lines.add(matchIdx, newLine)
            rulesIdx >= 0 -> lines.add(rulesIdx + 1, newLine)
            else -> {
                lines.add("rules:")
                lines.add(newLine)
                lines.add("  - MATCH,DIRECT")
            }
        }
        return lines.joinToString("\n")
    }

    fun extractRulesForTarget(yaml: String, targetName: String): List<DesktopTargetRuleItem> {
        val out = mutableListOf<DesktopTargetRuleItem>()
        var inRules = false
        for (line in yaml.replace("\r\n", "\n").lines()) {
            val t = line.trim()
            if (line.isNotEmpty() && line[0] != ' ' && line[0] != '\t' && !t.startsWith("#") && t.contains(":")) {
                inRules = t.startsWith("rules:")
                continue
            }
            if (!inRules) continue
            val parsed = parseRuleLine(line, 0) ?: continue
            val hops = parseTargetWithMode(parsed.target).second
            if (hops.any { it.equals(targetName, true) }) {
                out.add(DesktopTargetRuleItem(parsed.type, parsed.value, parsed.target, parsed.rawLine, commented = !parsed.enabled))
            }
        }
        return out
    }

    fun toggleRuleLineCommented(yaml: String, rawRule: String, enabled: Boolean): String {
        val targetClean = rawRule.trim()
        val lines = yaml.replace("\r\n", "\n").lines().toMutableList()
        var inRules = false
        for (i in lines.indices) {
            val line = lines[i]
            val t = line.trim()
            if (line.isNotEmpty() && line[0] != ' ' && line[0] != '\t' && !t.startsWith("#") && t.contains(":")) {
                inRules = t.startsWith("rules:")
                continue
            }
            if (!inRules) continue
            val uncommented = t.removePrefix("#").trim()
            if (!uncommented.startsWith("-")) continue
            val body = uncommented.removePrefix("-").trim()
            if (body.equals(targetClean, ignoreCase = true)) {
                val indent = line.takeWhile { it == ' ' || it == '\t' }.ifEmpty { "  " }
                lines[i] = if (enabled) "$indent- $body" else "$indent# - $body"
                break
            }
        }
        return lines.joinToString("\n")
    }

    fun replaceRuleLineTarget(yaml: String, rawRule: String, newTargetChain: String): String {
        val targetClean = rawRule.trim()
        val cleanChain = newTargetChain.trim()
        if (cleanChain.isEmpty()) return yaml
        val lines = yaml.replace("\r\n", "\n").lines().toMutableList()
        var inRules = false
        for (i in lines.indices) {
            val line = lines[i]
            val t = line.trim()
            if (line.isNotEmpty() && line[0] != ' ' && line[0] != '\t' && !t.startsWith("#") && t.contains(":")) {
                inRules = t.startsWith("rules:")
                continue
            }
            if (!inRules) continue
            val isCommented = t.startsWith("#")
            val uncommented = t.removePrefix("#").trim()
            if (!uncommented.startsWith("-")) continue
            val body = uncommented.removePrefix("-").trim()
            if (body.equals(targetClean, ignoreCase = true)) {
                val parts = splitTopLevelCommas(body).map { it.trim() }
                val indent = line.takeWhile { it == ' ' || it == '\t' }.ifEmpty { "  " }
                if (parts.isNotEmpty() && parts[0].equals("MATCH", ignoreCase = true)) {
                    val newBody = "MATCH,$cleanChain"
                    lines[i] = if (isCommented) "$indent# - $newBody" else "$indent- $newBody"
                } else if (parts.size >= 3) {
                    val modifiers = parts.drop(2).filter { it.equals("no-resolve", true) || it.equals("src", true) }
                    val newBody = (listOf(parts[0], parts[1], cleanChain) + modifiers).joinToString(",")
                    lines[i] = if (isCommented) "$indent# - $newBody" else "$indent- $newBody"
                }
                break
            }
        }
        return lines.joinToString("\n")
    }

    fun addRuleForTarget(yaml: String, ruleType: String, ruleValue: String, targetChain: String): String {
        val cleanVal = ruleValue.trim()
        if (cleanVal.isEmpty()) return yaml
        val lines = yaml.replace("\r\n", "\n").split("\n").toMutableList()
        var rulesIdx = -1
        var matchIdx = -1
        var inRules = false
        for (i in lines.indices) {
            val line = lines[i]
            val t = line.trim()
            if (line.isNotEmpty() && line[0] != ' ' && line[0] != '\t' && !t.startsWith("#") && t.contains(":")) {
                if (t.startsWith("rules:")) {
                    inRules = true
                    rulesIdx = i
                } else {
                    inRules = false
                }
                continue
            }
            if (inRules && t.startsWith("-")) {
                val p0 = t.removePrefix("-").trim().substringBefore(",").trim()
                if (p0.equals("MATCH", true)) matchIdx = i
            }
        }
        val suffix = if (ruleType.equals("IP-CIDR", true)) ",no-resolve" else ""
        val newLine = "  - ${ruleType.uppercase()},$cleanVal,$targetChain$suffix"
        when {
            matchIdx >= 0 -> lines.add(matchIdx, newLine)
            rulesIdx >= 0 -> lines.add(rulesIdx + 1, newLine)
            else -> {
                lines.add("rules:")
                lines.add(newLine)
                lines.add("  - MATCH,DIRECT")
            }
        }
        return lines.joinToString("\n")
    }

    fun removeRuleLine(yaml: String, rawRule: String): String {
        val lines = yaml.replace("\r\n", "\n").lines()
        return lines.filterNot {
            it.trim().removePrefix("#").trim().removePrefix("-").trim().equals(rawRule.trim(), ignoreCase = true)
        }.joinToString("\n")
    }

    fun isProxyExplicitlyCommentedOut(yaml: String, proxyName: String): Boolean {
        var inProxies = false
        var hasActive = false
        var hasCommented = false
        val activeRx = Regex("^\\s*-\\s+name\\s*:\\s*[\"']?${Regex.escape(proxyName)}[\"']?(\\s|#|$)", RegexOption.IGNORE_CASE)
        val commentRx = Regex("^\\s*#\\s*-\\s+name\\s*:\\s*[\"']?${Regex.escape(proxyName)}[\"']?(\\s|#|$)", RegexOption.IGNORE_CASE)
        for (line in yaml.replace("\r\n", "\n").lines()) {
            val t = line.trim()
            if (line.isNotEmpty() && line[0] != ' ' && line[0] != '\t' && !t.startsWith("#") && t.contains(":")) {
                inProxies = t.startsWith("proxies:")
                continue
            }
            if (!inProxies) continue
            if (activeRx.containsMatchIn(line)) hasActive = true
            else if (commentRx.containsMatchIn(line)) hasCommented = true
        }
        return !hasActive && hasCommented
    }

    fun extractDomainsRoutedTo(yaml: String, targetName: String): List<String> {
        val out = LinkedHashSet<String>()
        var inRules = false
        for (line in yaml.replace("\r\n", "\n").lines()) {
            val t = line.trim()
            if (line.isNotEmpty() && line[0] != ' ' && line[0] != '\t' && !t.startsWith("#") && t.contains(":")) {
                inRules = t.startsWith("rules:")
                continue
            }
            if (!inRules || t.isEmpty() || t.startsWith("#") || !t.startsWith("-")) continue
            val parts = t.removePrefix("-").trim().split(",").map { it.trim() }
            if (parts.size >= 3 && (parts[0].equals("DOMAIN-SUFFIX", true) || parts[0].equals("DOMAIN", true))) {
                if (parts.drop(2).any { it.equals(targetName, ignoreCase = true) }) {
                    out.add(parts[1])
                }
            }
        }
        return out.toList()
    }

    fun extractProcessRules(yaml: String): Map<String, String> {
        val out = linkedMapOf<String, String>()
        var inRules = false
        for (line in yaml.replace("\r\n", "\n").lines()) {
            val t = line.trim()
            if (line.isNotEmpty() && line[0] != ' ' && line[0] != '\t' && !t.startsWith("#") && t.contains(":")) {
                inRules = t.startsWith("rules:")
                continue
            }
            if (!inRules || t.isEmpty() || t.startsWith("#") || !t.startsWith("-")) continue
            val parts = t.removePrefix("-").trim().split(",").map { it.trim() }
            if (parts.size >= 3 && parts[0].equals("PROCESS-NAME", true)) {
                val target = parts.drop(2).filterNot { it.equals("no-resolve", true) || it.equals("src", true) }.joinToString(",")
                if (parts[1].isNotEmpty() && target.isNotEmpty()) {
                    out[parts[1]] = target
                }
            }
        }
        return out
    }

    fun upsertProcessRule(yaml: String, processName: String, targetChain: String): String {
        val lines = yaml.replace("\r\n", "\n").split("\n").toMutableList()
        var rulesIdx = -1
        var existingIdx = -1
        var matchIdx = -1
        var inRules = false
        for (i in lines.indices) {
            val line = lines[i]
            val t = line.trim()
            if (line.isNotEmpty() && line[0] != ' ' && line[0] != '\t' && !t.startsWith("#") && t.contains(":")) {
                if (t.startsWith("rules:")) {
                    inRules = true
                    rulesIdx = i
                } else {
                    inRules = false
                }
                continue
            }
            if (!inRules || t.isEmpty() || t.startsWith("#") || !t.startsWith("-")) continue
            val parts = t.removePrefix("-").trim().split(",").map { it.trim() }
            if (parts.size >= 3 && parts[0].equals("PROCESS-NAME", true) && parts[1].equals(processName, true)) {
                existingIdx = i
            } else if (parts.isNotEmpty() && parts[0].equals("MATCH", true)) {
                matchIdx = i
            }
        }
        val newLine = "  - PROCESS-NAME,$processName,$targetChain"
        when {
            targetChain.isBlank() && existingIdx >= 0 -> lines.removeAt(existingIdx)
            existingIdx >= 0 -> lines[existingIdx] = newLine
            targetChain.isBlank() -> Unit
            matchIdx >= 0 -> lines.add(matchIdx, newLine)
            rulesIdx >= 0 -> lines.add(rulesIdx + 1, newLine)
            else -> {
                lines.add("rules:")
                lines.add(newLine)
                lines.add("  - MATCH,DIRECT")
            }
        }
        return lines.joinToString("\n")
    }

    fun extractAllProcessRules(yamlText: String): List<Pair<String, String>> {
        val out = mutableListOf<Pair<String, String>>()
        var inRules = false
        for (line in yamlText.replace("\r\n", "\n").lines()) {
            val t = line.trim()
            if (line.isNotEmpty() && line[0] != ' ' && line[0] != '\t' && !t.startsWith("#") && t.contains(":")) {
                inRules = t.startsWith("rules:")
                continue
            }
            if (!inRules || !t.startsWith("-")) continue
            val parts = t.removePrefix("-").trim().split(",").map { it.trim() }
            if (parts.size >= 3 && parts[0].equals("PROCESS-NAME", true)) {
                out.add(parts[1] to parts.drop(2).joinToString(","))
            }
        }
        return out
    }

    private val LOOP_GUARD_RULES = listOf(
        "PROCESS-NAME,ciadpi.exe,DIRECT",
        "PROCESS-NAME,ciadpi,DIRECT",
        "PROCESS-NAME,pwdtt.exe,DIRECT",
        "PROCESS-NAME,pwdtt,DIRECT",
        "PROCESS-NAME,mwcore-desktop.exe,DIRECT",
        "PROCESS-NAME,mwcore-desktop,DIRECT",
        "PROCESS-NAME,winws.exe,DIRECT",
        "PROCESS-NAME,winws2.exe,DIRECT"
    )

    fun extractDnsListenPort(yaml: String): Int {
        var inDns = false
        for (line in yaml.replace("\r\n", "\n").lines()) {
            val t = line.trim()
            val isTop = line.isNotEmpty() && line[0] != ' ' && line[0] != '\t' && !t.startsWith("#") && t.contains(":")
            if (isTop) {
                inDns = t.startsWith("dns:")
                continue
            }
            if (inDns && !t.startsWith("#") && t.startsWith("listen:")) {
                val raw = t.substringAfter("listen:").trim().trim('"', '\'')
                val port = raw.substringAfterLast(":").takeWhile(Char::isDigit).toIntOrNull()
                if (port != null && port in 1..65535) return port
            }
        }
        return 1053
    }

    private fun replaceDnsListenPort(yaml: String, port: Int): String {
        val lines = yaml.split("\n").toMutableList()
        var inDns = false
        for (i in lines.indices) {
            val line = lines[i]
            val t = line.trim()
            val isTop = line.isNotEmpty() && line[0] != ' ' && line[0] != '\t' && !t.startsWith("#") && t.contains(":")
            if (isTop) {
                inDns = t.startsWith("dns:")
                continue
            }
            if (inDns && !t.startsWith("#") && t.startsWith("listen:")) {
                val indent = line.takeWhile { it == ' ' || it == '\t' }.ifEmpty { "  " }
                lines[i] = "${indent}listen: 127.0.0.1:$port"
                return lines.joinToString("\n")
            }
        }
        return yaml
    }

    private fun prependLoopGuardRules(yaml: String, extraDirectProcesses: Set<String> = emptySet()): String {
        val guardRules = (
            LOOP_GUARD_RULES +
                extraDirectProcesses.map { it.trim() }
                    .filter { it.isNotEmpty() }
                    .map { "PROCESS-NAME,$it,DIRECT" }
            ).distinctBy { it.lowercase(Locale.US) }
        val lines = yaml.split("\n").toMutableList()
        val rulesIdx = lines.indexOfFirst {
            it.isNotEmpty() && it[0] != ' ' && it[0] != '\t' && !it.trim().startsWith("#") && it.trim().startsWith("rules:")
        }
        if (rulesIdx < 0) {
            return yaml + "\nrules:\n" + guardRules.joinToString("\n") { "  - $it" } + "\n  - MATCH,DIRECT\n"
        }
        val existing = lines.drop(rulesIdx + 1).take(40).map { it.trim().removePrefix("-").trim().lowercase(Locale.US) }.toSet()
        val toInsert = guardRules.filterNot { it.lowercase(Locale.US) in existing }
        if (toInsert.isNotEmpty()) {
            lines.addAll(rulesIdx + 1, toInsert.map { "  - $it" })
        }
        return lines.joinToString("\n")
    }

    fun countProfileOverrideRules(overrideRulesYaml: String): Int {
        if (overrideRulesYaml.isBlank()) return 0
        return overrideRulesYaml.replace("\r\n", "\n").lineSequence()
            .map { it.trim() }
            .count { l -> l.isNotEmpty() && !l.startsWith("#") && !l.equals("rules:", ignoreCase = true) }
    }

    private fun extractRulePriorityMatchKey(rawRuleLine: String): String? {
        val cleaned = rawRuleLine.trim().removePrefix("-").trim().trim('"').trim('\'')
        if (cleaned.isEmpty() || cleaned.startsWith("#")) return null
        val parts = cleaned.split(",").map { it.trim() }
        if (parts.isEmpty()) return null
        val kind = parts[0].uppercase(Locale.US)
        if (kind == "MATCH") return "MATCH"
        if (parts.size < 2 || parts[1].isEmpty()) return null
        return "$kind::${parts[1].lowercase(Locale.US)}"
    }

    /**
     * Вставляет локальные правила активного профиля в САМОЕ НАЧАЛО секции rules: (приоритет выше глобальных)
     * и подавляет дублирующиеся глобальные правила с тем же типом и адресом только в runtime YAML.
     */
    fun mergeProfileOverrideRules(baseYaml: String, overrideRulesYaml: String): Pair<String, Int> {
        if (overrideRulesYaml.isBlank()) return baseYaml to 0
        val overrideEntries = overrideRulesYaml.replace("\r\n", "\n").lines()
            .map { it.trim() }
            .filter { l -> l.isNotEmpty() && !l.startsWith("#") && !l.equals("rules:", ignoreCase = true) }
            .map { l -> "  - " + l.removePrefix("-").trim() }
        if (overrideEntries.isEmpty()) return baseYaml to 0
        val overrideKeys = overrideEntries.mapNotNull { extractRulePriorityMatchKey(it) }.toSet()

        val lines = baseYaml.replace("\r\n", "\n").split('\n')
        val out = ArrayList<String>(lines.size + overrideEntries.size + 4)
        var inRules = false
        var inserted = false
        for (line in lines) {
            val t = line.trim()
            val isTop = line.isNotEmpty() && line[0] != ' ' && line[0] != '\t' && !t.startsWith("#") && t.contains(":")
            if (isTop) {
                if (t.startsWith("rules:")) {
                    inRules = true
                    out.add(line)
                    if (!inserted) {
                        out.addAll(overrideEntries)
                        inserted = true
                    }
                    continue
                } else {
                    inRules = false
                }
            }
            if (inRules && t.startsWith("-")) {
                val key = extractRulePriorityMatchKey(t)
                if (key != null && key in overrideKeys) {
                    continue
                }
            }
            out.add(line)
        }
        if (!inserted) {
            out.add("rules:")
            out.addAll(overrideEntries)
        }
        return out.joinToString("\n") to overrideEntries.size
    }

    private data class DesktopProfileProxyOverrideSpec(
        val name: String,
        val fields: LinkedHashMap<String, List<String>>
    )

    private fun splitTopLevelFlowPairs(inner: String): List<String> {
        val parts = mutableListOf<String>()
        val cur = StringBuilder()
        var depthBrace = 0
        var depthBracket = 0
        var inSingle = false
        var inDouble = false
        for (ch in inner) {
            when {
                ch == '\'' && !inDouble -> { inSingle = !inSingle; cur.append(ch) }
                ch == '"' && !inSingle -> { inDouble = !inDouble; cur.append(ch) }
                !inSingle && !inDouble && ch == '{' -> { depthBrace++; cur.append(ch) }
                !inSingle && !inDouble && ch == '}' -> { if (depthBrace > 0) depthBrace--; cur.append(ch) }
                !inSingle && !inDouble && ch == '[' -> { depthBracket++; cur.append(ch) }
                !inSingle && !inDouble && ch == ']' -> { if (depthBracket > 0) depthBracket--; cur.append(ch) }
                !inSingle && !inDouble && depthBrace == 0 && depthBracket == 0 && ch == ',' -> {
                    val s = cur.toString().trim()
                    if (s.isNotEmpty()) parts.add(s)
                    cur.setLength(0)
                }
                else -> cur.append(ch)
            }
        }
        val tail = cur.toString().trim()
        if (tail.isNotEmpty()) parts.add(tail)
        return parts
    }

    private fun parseProfileProxyOverrideSpecs(overrideProxiesYaml: String): List<DesktopProfileProxyOverrideSpec> {
        if (overrideProxiesYaml.isBlank()) return emptyList()
        val rawLines = overrideProxiesYaml.replace("\r\n", "\n").replace("\r", "\n").lines()
        val rawBlocks = mutableListOf<MutableList<String>>()
        var curBlock: MutableList<String>? = null
        var itemIndent = -1
        for (line in rawLines) {
            val t = line.trim()
            if (t.isEmpty() || t.startsWith("#")) continue
            if (curBlock == null && t.equals("proxies:", ignoreCase = true)) continue
            val lead = line.takeWhile { it == ' ' || it == '\t' }.length
            if (t.startsWith("- ") && (curBlock == null || lead <= itemIndent)) {
                itemIndent = lead
                curBlock = mutableListOf(line)
                rawBlocks.add(curBlock)
            } else if (curBlock != null) {
                curBlock.add(line)
            }
        }
        val out = mutableListOf<DesktopProfileProxyOverrideSpec>()
        for (block in rawBlocks) {
            val firstTrim = block.first().trim()
            val fields = linkedMapOf<String, List<String>>()
            var name = ""
            if (firstTrim.startsWith("-") && firstTrim.contains("{") && firstTrim.contains("}")) {
                val inner = firstTrim.substringAfter("{").substringBeforeLast("}")
                for (pair in splitTopLevelFlowPairs(inner)) {
                    val cIdx = pair.indexOf(':')
                    if (cIdx <= 0) continue
                    val k = pair.substring(0, cIdx).trim()
                    val v = pair.substring(cIdx + 1).trim()
                    val kl = k.lowercase(Locale.US)
                    if (kl == "name") {
                        name = v.trim().trim('"', '\'')
                    } else if (kl.isNotEmpty()) {
                        fields[kl] = listOf("$k: $v")
                    }
                }
            } else {
                val expanded = mutableListOf<Pair<Int, String>>()
                val baseLead = block.first().takeWhile { it == ' ' || it == '\t' }.length
                val firstAfterDash = firstTrim.removePrefix("-").trim()
                if (firstAfterDash.isNotEmpty()) {
                    expanded.add((baseLead + 2) to firstAfterDash)
                }
                for (idx in 1 until block.size) {
                    val l = block[idx]
                    val lt = l.trim()
                    if (lt.isEmpty() || lt.startsWith("#")) continue
                    val ind = l.takeWhile { it == ' ' || it == '\t' }.length
                    expanded.add(ind to lt)
                }
                val topFieldIndent = expanded.firstOrNull()?.first ?: (baseLead + 2)
                var i = 0
                while (i < expanded.size) {
                    val (ind, text) = expanded[i]
                    val cIdx = text.indexOf(':')
                    if (cIdx <= 0) {
                        i++
                        continue
                    }
                    val k = text.substring(0, cIdx).trim()
                    val kl = k.lowercase(Locale.US)
                    val v = text.substring(cIdx + 1).trim()
                    val collected = mutableListOf<String>()
                    collected.add(if (v.isEmpty()) "$k:" else "$k: $v")
                    var j = i + 1
                    while (j < expanded.size && expanded[j].first > ind) {
                        val relSpaces = (expanded[j].first - ind).coerceAtLeast(2)
                        collected.add(" ".repeat(relSpaces) + expanded[j].second)
                        j++
                    }
                    if (kl == "name") {
                        name = v.substringBefore(" #").trim().trim('"', '\'')
                    } else if (ind <= topFieldIndent && kl.isNotEmpty()) {
                        fields[kl] = collected
                    }
                    i = j
                }
            }
            if (name.isNotBlank() && fields.isNotEmpty()) {
                out.add(DesktopProfileProxyOverrideSpec(name = name, fields = fields))
            }
        }
        return out
    }

    fun countProfileProxyOverrides(overrideProxiesYaml: String): Int =
        parseProfileProxyOverrideSpecs(overrideProxiesYaml).size

    private fun extractProxyItemName(itemLines: List<String>): String {
        for (line in itemLines) {
            val t = line.trim()
            if (t.isEmpty() || t.startsWith("#")) continue
            if (t.startsWith("-") && t.contains("{") && t.contains("}")) {
                val inner = t.substringAfter("{").substringBeforeLast("}")
                for (pair in splitTopLevelFlowPairs(inner)) {
                    val cIdx = pair.indexOf(':')
                    if (cIdx <= 0) continue
                    if (pair.substring(0, cIdx).trim().equals("name", ignoreCase = true)) {
                        return pair.substring(cIdx + 1).trim().trim('"', '\'')
                    }
                }
                return ""
            }
            val cleaned = if (t.startsWith("- ")) t.removePrefix("- ").trim() else t
            val cIdx = cleaned.indexOf(':')
            if (cIdx > 0 && cleaned.substring(0, cIdx).trim().equals("name", ignoreCase = true)) {
                return cleaned.substring(cIdx + 1).substringBefore(" #").trim().trim('"', '\'')
            }
        }
        return ""
    }

    private fun applyProxyOverrideToItemLines(
        itemLines: List<String>,
        spec: DesktopProfileProxyOverrideSpec
    ): List<String> {
        if (itemLines.isEmpty()) return itemLines
        val firstLine = itemLines.first()
        val firstTrim = firstLine.trim()
        val itemLeadSpaces = firstLine.takeWhile { it == ' ' || it == '\t' }.length
        val itemIndent = " ".repeat(itemLeadSpaces)
        val fieldIndent = " ".repeat(itemLeadSpaces + 2)

        val normalizedBlock: List<String> = if (firstTrim.startsWith("-") && firstTrim.contains("{") && firstTrim.contains("}")) {
            val inner = firstTrim.substringAfter("{").substringBeforeLast("}")
            val pairs = splitTopLevelFlowPairs(inner)
            val expanded = mutableListOf<String>()
            pairs.forEachIndexed { idx, p ->
                expanded.add(if (idx == 0) "${itemIndent}- $p" else "${fieldIndent}$p")
            }
            if (expanded.isEmpty()) itemLines else expanded
        } else {
            itemLines
        }

        val remaining = LinkedHashMap<String, List<String>>(spec.fields)
        val out = mutableListOf<String>()
        var idx = 0
        while (idx < normalizedBlock.size) {
            val line = normalizedBlock[idx]
            val t = line.trim()
            if (t.isEmpty() || t.startsWith("#")) {
                out.add(line)
                idx++
                continue
            }
            val isDashLine = idx == 0 && t.startsWith("- ")
            val lead = line.takeWhile { it == ' ' || it == '\t' }.length
            val effIndent = if (isDashLine) lead + 2 else lead
            val body = if (isDashLine) t.removePrefix("- ").trim() else t
            val cIdx = body.indexOf(':')
            val keyLower = if (cIdx > 0) body.substring(0, cIdx).trim().lowercase(Locale.US) else ""
            if (keyLower.isNotEmpty() && keyLower != "name" && remaining.containsKey(keyLower)) {
                val repl = remaining.remove(keyLower)!!
                repl.forEachIndexed { rIdx, rLine ->
                    if (isDashLine && rIdx == 0) {
                        out.add("${itemIndent}- $rLine")
                    } else {
                        out.add("${fieldIndent}$rLine")
                    }
                }
                idx++
                while (idx < normalizedBlock.size) {
                    val nt = normalizedBlock[idx].trim()
                    if (nt.isEmpty() || nt.startsWith("#")) break
                    val nLead = normalizedBlock[idx].takeWhile { it == ' ' || it == '\t' }.length
                    if (nLead > effIndent) {
                        idx++
                    } else {
                        break
                    }
                }
            } else {
                out.add(line)
                idx++
            }
        }
        for ((_, extraLines) in remaining) {
            for (rLine in extraLines) {
                out.add("${fieldIndent}$rLine")
            }
        }
        return out
    }

    fun mergeProfileProxyOverrides(baseYaml: String, overrideProxiesYaml: String): Pair<String, Int> {
        val specs = parseProfileProxyOverrideSpecs(overrideProxiesYaml)
        if (specs.isEmpty()) return baseYaml to 0
        val specByName = linkedMapOf<String, DesktopProfileProxyOverrideSpec>()
        for (s in specs) {
            specByName[s.name.lowercase(Locale.US)] = s
        }
        val matchedKeys = mutableSetOf<String>()
        var appliedCount = 0

        val lines = baseYaml.replace("\r\n", "\n").split('\n')
        var proxiesHeaderIdx = -1
        var proxiesEndIdx = lines.size
        for (i in lines.indices) {
            val line = lines[i]
            val t = line.trim()
            val isTop = line.isNotEmpty() && line[0] != ' ' && line[0] != '\t' && !t.startsWith("#") && t.contains(":")
            if (isTop) {
                if (proxiesHeaderIdx < 0 && t.startsWith("proxies:")) {
                    proxiesHeaderIdx = i
                } else if (proxiesHeaderIdx >= 0) {
                    proxiesEndIdx = i
                    break
                }
            }
        }

        fun formatStandaloneSpec(spec: DesktopProfileProxyOverrideSpec): List<String> {
            val safeName = if (spec.name.any { it == ':' || it == '#' || it == ',' }) "\"${spec.name.replace("\"", "")}\"" else spec.name
            val res = mutableListOf("  - name: $safeName")
            for ((_, fl) in spec.fields) {
                for (l in fl) res.add("    $l")
            }
            return res
        }

        val out = ArrayList<String>(lines.size + specs.size * 6)
        if (proxiesHeaderIdx < 0) {
            out.addAll(lines)
            val additions = specs.filter { it.fields.containsKey("type") && it.fields.containsKey("server") }
            if (additions.isNotEmpty()) {
                out.add("proxies:")
                for (sp in additions) {
                    out.addAll(formatStandaloneSpec(sp))
                    appliedCount++
                }
            }
            return out.joinToString("\n") to appliedCount
        }

        for (i in 0..proxiesHeaderIdx) out.add(lines[i])

        val sectionLines = lines.subList(proxiesHeaderIdx + 1, proxiesEndIdx)
        var baseItemIndent = -1
        var i = 0
        while (i < sectionLines.size) {
            val line = sectionLines[i]
            val t = line.trim()
            val lead = line.takeWhile { it == ' ' || it == '\t' }.length
            val isItemStart = t.startsWith("- ") && (baseItemIndent < 0 || lead <= baseItemIndent)
            if (!isItemStart) {
                out.add(line)
                i++
                continue
            }
            if (baseItemIndent < 0) baseItemIndent = lead
            val itemLines = mutableListOf(line)
            i++
            while (i < sectionLines.size) {
                val nl = sectionLines[i]
                val nt = nl.trim()
                val nLead = nl.takeWhile { it == ' ' || it == '\t' }.length
                if (nt.startsWith("- ") && nLead <= baseItemIndent) break
                itemLines.add(nl)
                i++
            }
            val pName = extractProxyItemName(itemLines)
            val key = pName.lowercase(Locale.US)
            val spec = if (key.isNotEmpty()) specByName[key] else null
            if (spec != null) {
                out.addAll(applyProxyOverrideToItemLines(itemLines, spec))
                matchedKeys.add(key)
                appliedCount++
            } else {
                out.addAll(itemLines)
            }
        }

        for (spec in specs) {
            val key = spec.name.lowercase(Locale.US)
            if (key !in matchedKeys && spec.fields.containsKey("type") && spec.fields.containsKey("server")) {
                out.addAll(formatStandaloneSpec(spec))
                appliedCount++
            }
        }

        for (k in proxiesEndIdx until lines.size) out.add(lines[k])
        return out.joinToString("\n") to appliedCount
    }

    fun buildRuntimeYaml(
        rawYaml: String,
        settings: DesktopSettings,
        effectiveMixedPort: Int = settings.mixedPort,
        effectiveDnsPort: Int? = null,
        extraDirectProcesses: Set<String> = emptySet(),
        activeProfile: DesktopProfileEntry? = null,
        proxyPatches: List<DesktopProxyPatchEntry> = emptyList()
    ): String {
        val effProf = if (settings.profilesEnabled) activeProfile else null
        val effectiveRoutingMode = effProf?.routingModeOverride?.takeIf { it.isNotBlank() }
            ?.let { DesktopRoutingMode.fromKey(it) } ?: settings.routingMode
        val effectiveDnsMode = effProf?.dnsModeOverride?.takeIf { it.isNotBlank() }
            ?.let { DesktopDnsEnhancedMode.fromKey(it) } ?: settings.dnsEnhancedMode
        val effectiveGlobalGroup = effProf?.globalProxyOverride?.takeIf { it.isNotBlank() }
            ?: settings.globalSelectedGroup

        var yaml = cleanupLegacyPwdttFromYaml(rawYaml.replace("\r\n", "\n"))
        if (effProf != null && proxyPatches.isNotEmpty()) {
            yaml = DesktopStoreManager.applyProxyPatchesForProfile(
                yaml = yaml,
                patches = proxyPatches,
                profileId = effProf.id,
                profileName = effProf.name,
                deviceName = settings.deviceName
            ).first
        }
        // 0. Переопределения прокси и приоритетные правила активного профиля (только в runtime)
        if (effProf != null && effProf.overrideProxiesYaml.isNotBlank()) {
            yaml = mergeProfileProxyOverrides(yaml, effProf.overrideProxiesYaml).first
        }
        if (effProf != null && effProf.overrideRulesYaml.isNotBlank()) {
            yaml = mergeProfileOverrideRules(yaml, effProf.overrideRulesYaml).first
        }
        // 1. Обновляем mode, mixed-port, dns.listen (если порт занят) и DNS enhanced-mode (fake-ip / redir-host)
        val topMode = if (effectiveRoutingMode == DesktopRoutingMode.APPS_ONLY) "rule" else effectiveRoutingMode.key
        yaml = replaceTopLevelScalar(yaml, "mode", topMode)
        yaml = replaceTopLevelScalar(yaml, "mixed-port", effectiveMixedPort.toString())
        if (effectiveDnsPort != null) {
            yaml = replaceDnsListenPort(yaml, effectiveDnsPort)
        }
        yaml = applyDesktopDnsEnhancedMode(yaml, effectiveDnsMode)

        // 2. Управляем блоком tun: в зависимости от режима трафика (Системный прокси vs TUN).
        //    Когда включён TG-WS-Proxy, исключаем целевые DC IP (по умолчанию 149.154.167.220/32) из маршрута TUN
        //    и добавляем skip-domain/skip-dst-address в sniffer, чтобы mihomo не подменял 149.154.167.220 на
        //    SNI kws*.web.telegram.org (который резолвится в заблокированный 149.154.167.99 и рвёт WSS по таймауту).
        val tgWsExcludeIps = if (settings.tgWsEnabled) extractTgWsTargetIps(settings.tgWsDcIps) else emptyList()
        yaml = upsertDesktopTunBlock(
            yaml = yaml,
            enabled = settings.trafficMode == DesktopTrafficMode.TUN,
            tunStack = settings.tunStack,
            excludeIps = tgWsExcludeIps
        )
        if (settings.tgWsEnabled) {
            yaml = ensureSnifferSkipsTelegramWss(yaml, tgWsExcludeIps)
        }

        // 3. Единый блок ByeDPI + Zapret на уровне конфига всегда представлен как прокси "ByeDPI":
        //    - если обход DPI выключен ИЛИ выбрана стратегия Zapret: прокси "ByeDPI" переключается в type: direct,
        //      чтобы трафик правил ByeDPI / Proxy-ByeDPI шёл напрямую через стек ОС (под WinDivert / напрямую) и НЕ упирался в 127.0.0.1:10809;
        //    - если обход DPI включён и выбрана стратегия ByeDPI: прокси "ByeDPI" работает как socks5 (127.0.0.1:byeDpiPort).
        if (!settings.byeDpiEnabled || settings.isZapretActiveStrategy) {
            yaml = upsertProxyDefinition(
                yaml, "ByeDPI",
                "  - name: \"ByeDPI\"\n    type: direct"
            )
            if (settings.byeDpiEnabled && settings.isZapretActiveStrategy) {
                yaml = ensureProxyPresent(
                    yaml, ZapretManager.PROXY_NAME,
                    "  - name: \"${ZapretManager.PROXY_NAME}\"\n    type: direct"
                )
            }
        } else {
            yaml = upsertProxyDefinition(
                yaml, "ByeDPI",
                "  - name: \"ByeDPI\"\n    type: socks5\n    server: 127.0.0.1\n    port: ${settings.byeDpiPort}\n    udp: false"
            )
        }
        if (settings.tgWsEnabled) {
            yaml = ensureProxyPresent(
                yaml, DesktopTgWsManager.PROXY_NAME,
                "  - name: \"${DesktopTgWsManager.PROXY_NAME}\"\n    type: socks5\n    server: 127.0.0.1\n    port: ${settings.tgWsPort}\n    udp: false"
            )
        }
        val effectiveWdttLink = effProf?.wdttLinkOverride?.trim()?.ifBlank { settings.pwdttLink } ?: settings.pwdttLink
        if (settings.pwdttEnabled && effectiveWdttLink.isNotBlank()) {
            yaml = upsertProxyDefinition(
                yaml, DesktopPwdttManager.PROXY_NAME,
                "  - name: \"${DesktopPwdttManager.PROXY_NAME}\"\n    type: socks5\n    server: 127.0.0.1\n    port: ${settings.pwdttPort}\n    udp: true"
            )
        }

        // 4a. Режим Direct — заменяем rules на MATCH,DIRECT, чтобы пользовательские правила не ломали парсер mihomo
        if (effectiveRoutingMode == DesktopRoutingMode.DIRECT) {
            yaml = replaceRules(yaml, listOf("MATCH,DIRECT"))
        }

        // 4. Режим Global (выбор группы ИЛИ цепочки + фильтр «Туннелировать только выбранные приложения»)
        if (effectiveRoutingMode == DesktopRoutingMode.GLOBAL) {
            val target = if (activeProfile?.globalProxyOverride?.isNotBlank() == true) {
                effectiveGlobalGroup
            } else if (settings.globalProxyChain.size >= 2) {
                settings.globalProxyChain.joinToString(",")
            } else if (settings.globalProxyChain.size == 1) {
                settings.globalProxyChain.first()
            } else {
                effectiveGlobalGroup.ifBlank { "PROXY" }
            }
            if (settings.globalProxyChain.isNotEmpty() ||
                settings.globalTunnelAppsOnly ||
                !target.equals("GLOBAL", true) ||
                settings.trafficMode == DesktopTrafficMode.TUN ||
                extraDirectProcesses.isNotEmpty() ||
                settings.quicBlockMode != DesktopQuicBlockMode.OFF
            ) {
                yaml = replaceTopLevelScalar(yaml, "mode", "rule")
                if (settings.globalTunnelAppsOnly) {
                    val selectedProcs = (settings.globalTunnelProcesses +
                        extractAllProcessRules(yaml).filter { !it.second.equals("DIRECT", true) }.map { it.first }).distinct()
                    val rules = selectedProcs.map { proc -> "PROCESS-NAME,$proc,$target" } + listOf("MATCH,DIRECT")
                    yaml = replaceRules(yaml, rules)
                } else {
                    yaml = replaceRules(yaml, listOf("MATCH,$target"))
                }
            }
        }

        // 5. Режим «Только приложения» (Белый список / Чёрный список)
        if (effectiveRoutingMode == DesktopRoutingMode.APPS_ONLY) {
            yaml = replaceTopLevelScalar(yaml, "mode", "rule")
            val procRules = extractAllProcessRules(yaml)
            if (!settings.appsOnlyBlacklist) {
                val whitelistLines = procRules
                    .filter { (_, target) ->
                        val hops = parseTargetWithMode(target).second
                        hops.isNotEmpty() && !(hops.size == 1 && (hops.first().equals("DIRECT", true) || hops.first().equals("REJECT", true)))
                    }
                    .map { (proc, target) -> "PROCESS-NAME,$proc,$target" }
                yaml = replaceRules(yaml, whitelistLines + listOf("MATCH,DIRECT"))
            } else {
                val target = settings.appsOnlyProxyTarget.ifBlank {
                    extractAllTargetsForPicker(yaml).firstOrNull() ?: "DIRECT"
                }
                val excluded = (settings.appsOnlyBlacklistProcesses +
                    procRules.filter { (_, t) ->
                        val hops = parseTargetWithMode(t).second
                        hops.size == 1 && hops.first().equals("DIRECT", true)
                    }.map { it.first }).distinct()
                val blRules = excluded.map { proc -> "PROCESS-NAME,$proc,DIRECT" } + listOf("MATCH,$target")
                yaml = replaceRules(yaml, blRules)
            }
        }

        // 6. Анти-петля TUN и временный DIRECT-обход процесса тестера DPI:
        //    процессы локальных движков (ciadpi, pwdtt, winws, mwcore-desktop) и (на время теста) сам процесс тестера всегда идут DIRECT
        yaml = prependLoopGuardRules(yaml, extraDirectProcesses)

        // 7. Программная защита QUIC (UDP:443 → TCP) из 4-й группы — инжектится только в runtime,
        //    строго после анти-петли и LAN DIRECT, но выше всех правил доменов и приложений (config.yaml остаётся чистым).
        //    В режиме SELECTED дополнительно гарантируем QUIC-сниффинг в sniffer, чтобы UDP:443 пакеты на реальные IP
        //    (из DNS HTTPS/SVCB ipv4hint) корректно определяли домен до оценки правил.
        if (settings.quicBlockMode == DesktopQuicBlockMode.SELECTED && settings.quicBlockDomains.isNotEmpty()) {
            yaml = ensureSnifferQuicEnabled(yaml)
        }
        yaml = injectManagedQuicRules(
            yaml = yaml,
            mode = settings.quicBlockMode,
            domains = settings.quicBlockDomains,
            excludes = settings.quicExcludeDomains
        )

        val preSanitized = sanitizeUnknownTargetsToDirect(yaml).first
        val expanded = expandMultiHopRules(
            yaml = preSanitized,
            priorityMode = settings.multiProxyMode == DesktopMultiProxyMode.PRIORITY,
            byeDpiDisabled = !settings.byeDpiEnabled
        )
        return sanitizeUnknownTargetsToDirect(expanded, stripUnexpandedModePrefixes = true).first
    }

    private fun ensureSnifferQuicEnabled(yaml: String): String {
        val lines = yaml.split("\n").toMutableList()
        val snifferStart = lines.indexOfFirst {
            it.isNotEmpty() && it[0] != ' ' && it[0] != '\t' && !it.trim().startsWith("#") && it.trim().startsWith("sniffer:")
        }
        if (snifferStart < 0) {
            return yaml + "\nsniffer:\n  enable: true\n  sniff:\n    QUIC:\n      ports: [443]\n"
        }
        var snifferEnd = lines.size
        for (i in (snifferStart + 1) until lines.size) {
            val l = lines[i]
            val t = l.trim()
            if (l.isNotEmpty() && l[0] != ' ' && l[0] != '\t' && !t.startsWith("#") && t.contains(":")) {
                snifferEnd = i
                break
            }
        }
        var hasEnable = false
        var sniffIdx = -1
        var hasQuic = false
        for (i in (snifferStart + 1) until snifferEnd) {
            val t = lines[i].trim()
            if (t.startsWith("#")) continue
            if (t.startsWith("enable:")) {
                hasEnable = true
                if (t.substringAfter(":").trim().equals("false", ignoreCase = true)) {
                    val ind = lines[i].takeWhile { it == ' ' || it == '\t' }
                    lines[i] = "${ind}enable: true"
                }
            } else if (t == "sniff:" || t.startsWith("sniff:")) {
                sniffIdx = i
            } else if (t.startsWith("QUIC:")) {
                hasQuic = true
            }
        }
        if (!hasEnable) {
            lines.add(snifferStart + 1, "  enable: true")
            snifferEnd++
            if (sniffIdx >= 0) sniffIdx++
        }
        if (!hasQuic) {
            if (sniffIdx >= 0) {
                val ind = lines[sniffIdx].takeWhile { it == ' ' || it == '\t' }
                lines.addAll(sniffIdx + 1, listOf("${ind}  QUIC:", "${ind}    ports: [443]"))
            } else {
                lines.addAll(snifferEnd, listOf("  sniff:", "    QUIC:", "      ports: [443]"))
            }
        }
        return lines.joinToString("\n")
    }

    private fun replaceTopLevelScalar(yaml: String, key: String, value: String): String {
        val lines = yaml.split("\n").toMutableList()
        val idx = lines.indexOfFirst { it.isNotEmpty() && it[0] != ' ' && it[0] != '\t' && it.trim().startsWith("$key:") }
        if (idx >= 0) lines[idx] = "$key: $value" else lines.add(0, "$key: $value")
        return lines.joinToString("\n")
    }

    private fun applyDesktopDnsEnhancedMode(yaml: String, dnsMode: DesktopDnsEnhancedMode): String {
        val lines = yaml.split("\n").toMutableList()
        var inDns = false
        var inProfile = false
        var dnsIdx = -1
        var profileIdx = -1
        var enhancedIdx = -1
        var hasStoreFakeIp = false
        var hasSnifferTop = false
        for (i in lines.indices) {
            val line = lines[i]
            val t = line.trim()
            val isTop = line.isNotEmpty() && line[0] != ' ' && line[0] != '\t' && !t.startsWith("#") && t.contains(":")
            if (isTop) {
                inDns = t.startsWith("dns:")
                inProfile = t.startsWith("profile:")
                if (inDns && dnsIdx < 0) dnsIdx = i
                if (inProfile && profileIdx < 0) profileIdx = i
                if (t.startsWith("sniffer:")) hasSnifferTop = true
                continue
            }
            if (inDns && !t.startsWith("#") && t.startsWith("enhanced-mode:")) {
                enhancedIdx = i
            }
            if (inProfile && !t.startsWith("#") && t.startsWith("store-fake-ip:")) {
                hasStoreFakeIp = true
            }
        }
        if (enhancedIdx >= 0) {
            val indent = lines[enhancedIdx].takeWhile { it == ' ' || it == '\t' }.ifEmpty { "  " }
            lines[enhancedIdx] = "${indent}enhanced-mode: ${dnsMode.key}"
        } else if (dnsIdx >= 0) {
            lines.add(dnsIdx + 1, "  enhanced-mode: ${dnsMode.key}")
            if (profileIdx > dnsIdx) profileIdx++
        }
        if (dnsMode == DesktopDnsEnhancedMode.FAKE_IP && !hasStoreFakeIp) {
            if (profileIdx >= 0) {
                lines.add(profileIdx + 1, "  store-fake-ip: true")
            } else if (dnsIdx >= 0) {
                lines.add(dnsIdx, "profile:\n  store-fake-ip: true")
            } else {
                lines.add(0, "profile:\n  store-fake-ip: true")
            }
        }
        var out = lines.joinToString("\n")
        if (dnsMode == DesktopDnsEnhancedMode.REDIR_HOST && !hasSnifferTop) {
            out += "\nsniffer:\n  enable: true\n  force-dns-mapping: true\n  parse-pure-ip: true\n  sniff:\n    HTTP:\n      ports: [80, 8080-8880]\n      override-destination: true\n    TLS:\n      ports: [443, 8443]\n"
        }
        return out
    }

    private fun extractTgWsTargetIps(dcIpsCsv: String): List<String> {
        val ipv4Rx = Regex("^(\\d{1,3}\\.){3}\\d{1,3}$")
        val out = LinkedHashSet<String>()
        out.add("149.154.167.220")
        for (token in dcIpsCsv.split(',', ';', ' ', '\n', '\r')) {
            val part = token.trim()
            if (part.isEmpty()) continue
            val candidate = if (part.contains(':')) part.substringAfter(':').trim() else part
            if (ipv4Rx.matches(candidate)) {
                out.add(candidate)
            }
        }
        return out.toList()
    }

    private fun ensureSnifferSkipsTelegramWss(yaml: String, dcIps: List<String>): String {
        val lines = yaml.split("\n").toMutableList()
        val snifferStart = lines.indexOfFirst {
            it.isNotEmpty() && it[0] != ' ' && it[0] != '\t' && !it.trim().startsWith("#") && it.trim().startsWith("sniffer:")
        }
        if (snifferStart < 0) return yaml
        var snifferEnd = lines.size
        for (i in (snifferStart + 1) until lines.size) {
            val l = lines[i]
            val t = l.trim()
            if (l.isNotEmpty() && l[0] != ' ' && l[0] != '\t' && !t.startsWith("#") && t.contains(":")) {
                snifferEnd = i
                break
            }
        }
        // Убираем некорректный шаблон "kws*.web.telegram.org" (mihomo требует, чтобы '*' занимал весь label целиком;
        // "+.web.telegram.org" уже покрывает и web.telegram.org, и все kws2/kws4/kws4-1.web.telegram.org).
        var removeIdx = snifferStart + 1
        while (removeIdx < snifferEnd) {
            val cleaned = lines[removeIdx].trim().removePrefix("-").trim().trim('"', '\'').lowercase(Locale.US)
            if (cleaned == "kws*.web.telegram.org") {
                lines.removeAt(removeIdx)
                snifferEnd--
            } else {
                removeIdx++
            }
        }
        val reqDomains = listOf("+.web.telegram.org")
        val reqCidrs = dcIps.map { "$it/32" }

        fun injectListKey(keyName: String, requiredItems: List<String>) {
            if (requiredItems.isEmpty()) return
            var keyIdx = -1
            for (i in (snifferStart + 1) until snifferEnd) {
                val t = lines[i].trim()
                if (!t.startsWith("#") && t.startsWith("$keyName:")) {
                    keyIdx = i
                    break
                }
            }
            if (keyIdx >= 0) {
                val keyIndent = lines[keyIdx].takeWhile { it == ' ' || it == '\t' }
                val existing = mutableSetOf<String>()
                var j = keyIdx + 1
                while (j < snifferEnd) {
                    val l = lines[j]
                    val t = l.trim()
                    if (t.isEmpty() || t.startsWith("#")) {
                        j++
                        continue
                    }
                    val ind = l.takeWhile { it == ' ' || it == '\t' }.length
                    if (ind <= keyIndent.length && !t.startsWith("-")) break
                    if (t.startsWith("-")) {
                        existing.add(t.removePrefix("-").trim().trim('"', '\'').lowercase(Locale.US))
                    }
                    j++
                }
                val missing = requiredItems.filter { it.lowercase(Locale.US) !in existing }
                if (missing.isNotEmpty()) {
                    val toAdd = missing.map { "${keyIndent}  - \"$it\"" }
                    lines.addAll(keyIdx + 1, toAdd)
                    snifferEnd += toAdd.size
                }
            } else {
                val toAdd = listOf("  $keyName:") + requiredItems.map { "    - \"$it\"" }
                lines.addAll(snifferEnd, toAdd)
                snifferEnd += toAdd.size
            }
        }

        injectListKey("skip-domain", reqDomains)
        injectListKey("skip-dst-address", reqCidrs)
        return lines.joinToString("\n")
    }

    private fun upsertDesktopTunBlock(
        yaml: String,
        enabled: Boolean,
        tunStack: DesktopTunStack = DesktopTunStack.GVISOR,
        excludeIps: List<String> = emptyList()
    ): String {
        val lines = yaml.split("\n")
        val out = mutableListOf<String>()
        var skipping = false
        for (line in lines) {
            val t = line.trim()
            val top = line.isNotEmpty() && line[0] != ' ' && line[0] != '\t' && !t.startsWith("#") && t.contains(":")
            if (top) {
                if (t.startsWith("tun:")) {
                    skipping = true
                    continue
                }
                skipping = false
            }
            if (!skipping) out.add(line)
        }
        val tunYaml = if (enabled) {
            val excl = if (excludeIps.isNotEmpty()) {
                "  route-exclude-address:\n" + excludeIps.distinct().joinToString("\n") { "    - $it/32" } + "\n"
            } else {
                ""
            }
            // На Linux ядро ограничивает имя сетевого интерфейса (IFNAMSIZ - 1) 15 символами:
            // имя "mwExtendedRoutes" (16 символов) вызывает ioctl(TUNSETIFF) ERANGE ("numerical result out of range").
            val tunDevice = if (DesktopPlatform.isLinux) "mwar0" else "mwExtendedRoutes"
            val stackKey = tunStack.key
            "\ntun:\n  enable: true\n  device: $tunDevice\n  stack: $stackKey\n  endpoint-independent-nat: true\n  auto-route: true\n  auto-detect-interface: true\n  dns-hijack:\n    - \"any:53\"\n    - \"tcp://any:53\"\n$excl"
        } else {
            "\ntun:\n  enable: false\n"
        }
        return out.joinToString("\n") + tunYaml
    }

    private fun findProxyEntryInProxiesSection(lines: List<String>, name: String): Pair<Int, Boolean> {
        val esc = Regex.escape(name)
        val blockRx = Regex("^\\s*-\\s+name\\s*:\\s*[\"']?$esc[\"']?(\\s|#|$)", RegexOption.IGNORE_CASE)
        val subNameRx = Regex("^\\s+name\\s*:\\s*[\"']?$esc[\"']?(\\s|#|$)", RegexOption.IGNORE_CASE)
        val flowRx = Regex("^\\s*-\\s*\\{[^}]*\\bname\\s*:\\s*[\"']?$esc[\"']?(\\s*,|\\s*\\})", RegexOption.IGNORE_CASE)
        var inProxies = false
        var currentItemStart = -1
        var currentItemIndent = -1
        for (i in lines.indices) {
            val line = lines[i]
            val t = line.trim()
            val isTop = line.isNotEmpty() && line[0] != ' ' && line[0] != '\t' && !t.startsWith("#") && t.contains(":")
            if (isTop) {
                inProxies = t.startsWith("proxies:")
                currentItemStart = -1
                currentItemIndent = -1
                continue
            }
            if (!inProxies || t.isEmpty() || t.startsWith("#")) continue
            if (flowRx.containsMatchIn(line)) return i to true
            if (blockRx.containsMatchIn(line)) return i to false
            val indent = line.takeWhile { it == ' ' || it == '\t' }.length
            if (t.startsWith("-")) {
                currentItemStart = i
                currentItemIndent = indent
            } else if (currentItemStart >= 0 && indent > currentItemIndent && subNameRx.containsMatchIn(line)) {
                return currentItemStart to false
            }
        }
        return -1 to false
    }

    private fun upsertProxyDefinition(yaml: String, name: String, block: String): String {
        val lines = yaml.split("\n")
        val (matchIdx, isFlowInline) = findProxyEntryInProxiesSection(lines, name)
        if (matchIdx < 0) {
            return ensureProxyPresent(yaml, name, block)
        }
        val out = mutableListOf<String>()
        var i = 0
        val itemIndent = lines[matchIdx].takeWhile { it == ' ' || it == '\t' }.length
        while (i < lines.size) {
            if (i == matchIdx) {
                out.addAll(block.split("\n"))
                i++
                if (!isFlowInline) {
                    while (i < lines.size) {
                        val l = lines[i]
                        val t = l.trim()
                        if (t.isEmpty() || t.startsWith("#")) {
                            i++
                            continue
                        }
                        val curIndent = l.takeWhile { it == ' ' || it == '\t' }.length
                        if (curIndent <= itemIndent || (curIndent == itemIndent && t.startsWith("-"))) {
                            break
                        }
                        i++
                    }
                }
            } else {
                out.add(lines[i])
                i++
            }
        }
        return out.joinToString("\n")
    }

    private fun ensureProxyPresent(yaml: String, name: String, block: String): String {
        val lines = yaml.split("\n").toMutableList()
        if (findProxyEntryInProxiesSection(lines, name).first >= 0) return yaml
        val idx = lines.indexOfFirst { it.isNotEmpty() && it[0] != ' ' && it[0] != '\t' && it.trim().startsWith("proxies:") }
        return if (idx >= 0) {
            lines.add(idx + 1, block)
            lines.joinToString("\n")
        } else {
            yaml + "\nproxies:\n" + block + "\n"
        }
    }

    private fun replaceRules(yaml: String, rules: List<String>): String {
        val lines = yaml.split("\n")
        val out = mutableListOf<String>()
        var skipping = false
        for (line in lines) {
            val t = line.trim()
            val top = line.isNotEmpty() && line[0] != ' ' && line[0] != '\t' && !t.startsWith("#") && t.contains(":")
            if (top) {
                if (t.startsWith("rules:")) {
                    skipping = true
                    continue
                }
                skipping = false
            }
            if (!skipping) out.add(line)
        }
        return out.joinToString("\n") + "\nrules:\n" + rules.joinToString("\n") { "  - $it" } + "\n"
    }

    private fun yamlQuoteSafe(value: String): String =
        "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

    private fun extractConcreteProxyBlocks(yaml: String): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        val lines = yaml.replace("\r\n", "\n").split("\n")
        var inProxies = false
        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            val t = line.trim()
            val isTop = line.isNotEmpty() && line[0] != ' ' && line[0] != '\t' && !t.startsWith("#") && t.contains(":")
            if (isTop) {
                inProxies = t.startsWith("proxies:")
                i++
                continue
            }
            if (!inProxies || t.isEmpty() || t.startsWith("#")) {
                i++
                continue
            }
            if (t.startsWith("-")) {
                val itemIndent = line.takeWhile { it == ' ' || it == '\t' }.length
                val afterDash = t.removePrefix("-").trim()
                if (afterDash.startsWith("{")) {
                    val m = Regex("\\bname\\s*:\\s*([^,}]+)").find(afterDash)
                    val nm = m?.groupValues?.getOrNull(1)?.trim()?.trim('"', '\'').orEmpty()
                    if (nm.isNotEmpty()) out[nm] = line
                    i++
                } else {
                    val blockLines = mutableListOf(line)
                    var nm = if (afterDash.startsWith("name:")) {
                        afterDash.substringAfter("name:").substringBefore("#").trim().trim('"', '\'')
                    } else ""
                    i++
                    while (i < lines.size) {
                        val l = lines[i]
                        val lt = l.trim()
                        val lTop = l.isNotEmpty() && l[0] != ' ' && l[0] != '\t' && !lt.startsWith("#") && lt.contains(":")
                        if (lTop) break
                        val curIndent = l.takeWhile { it == ' ' || it == '\t' }.length
                        if (lt.isNotEmpty() && !lt.startsWith("#") && (curIndent < itemIndent || (curIndent == itemIndent && lt.startsWith("-")))) {
                            break
                        }
                        if (nm.isEmpty() && lt.startsWith("name:")) {
                            nm = lt.substringAfter("name:").substringBefore("#").trim().trim('"', '\'')
                        }
                        blockLines.add(l)
                        i++
                    }
                    if (nm.isNotEmpty()) out[nm] = blockLines.joinToString("\n")
                }
            } else {
                i++
            }
        }
        return out
    }

    private fun extractGroupMembersMap(yaml: String): Map<String, List<String>> {
        val out = LinkedHashMap<String, MutableList<String>>()
        val lines = yaml.replace("\r\n", "\n").split("\n")
        var inGroups = false
        var curGroup: String? = null
        var inProxiesList = false
        for (line in lines) {
            val t = line.trim()
            if (t.isEmpty() || t.startsWith("#")) continue
            val indent = line.takeWhile { it == ' ' || it == '\t' }.length
            if (indent == 0 && t.contains(":")) {
                inGroups = t.startsWith("proxy-groups:")
                curGroup = null
                inProxiesList = false
                continue
            }
            if (!inGroups) continue
            if (t.startsWith("-") && indent <= 2) {
                val after = t.removePrefix("-").trim()
                if (after.startsWith("name:")) {
                    curGroup = after.substringAfter("name:").substringBefore("#").trim().trim('"', '\'')
                    out[curGroup] = mutableListOf()
                    inProxiesList = false
                }
            } else if (curGroup != null) {
                if (t.startsWith("proxies:")) {
                    val rest = t.substringAfter("proxies:").trim()
                    if (rest.startsWith("[") && rest.endsWith("]")) {
                        rest.removePrefix("[").removeSuffix("]").split(',')
                            .map { it.trim().trim('"', '\'') }
                            .filter { it.isNotEmpty() }
                            .forEach { out[curGroup]?.add(it) }
                        inProxiesList = false
                    } else {
                        inProxiesList = true
                    }
                } else if (inProxiesList && t.startsWith("-")) {
                    val m = t.removePrefix("-").substringBefore("#").trim().trim('"', '\'')
                    if (m.isNotEmpty()) out[curGroup]?.add(m)
                } else if (!t.startsWith("-") && t.contains(":")) {
                    inProxiesList = false
                }
            }
        }
        return out
    }

    private fun cloneDesktopProxyBlockWithDialer(block: String, newName: String, dialerProxy: String): String {
        val trimmed = block.trim()
        if (trimmed.startsWith("-") && trimmed.removePrefix("-").trim().startsWith("{")) {
            val indent = block.takeWhile { it == ' ' || it == '\t' }.ifEmpty { "  " }
            var body = trimmed.removePrefix("-").trim().removePrefix("{").removeSuffix("}").trim()
            body = body.replace(Regex("\\bname\\s*:\\s*[^,}]+"), "name: ${yamlQuoteSafe(newName)}")
            body = body.replace(Regex(",?\\s*dialer-proxy\\s*:\\s*[^,}]+"), "")
            return "${indent}- { $body, dialer-proxy: ${yamlQuoteSafe(dialerProxy)} }"
        }
        val lines = block.split("\n")
        val out = mutableListOf<String>()
        var replacedName = false
        var fieldIndent = "    "
        var hasDetectedFieldIndent = false
        for (rawLine in lines) {
            val t = rawLine.trim()
            if (t.startsWith("dialer-proxy:")) continue
            if (!replacedName && (t.startsWith("- name:") || t.startsWith("name:"))) {
                val lead = rawLine.takeWhile { it == ' ' || it == '\t' }
                if (t.startsWith("- name:")) {
                    out.add("${lead}- name: ${yamlQuoteSafe(newName)}")
                    fieldIndent = lead + "  "
                } else {
                    out.add("${lead}name: ${yamlQuoteSafe(newName)}")
                    fieldIndent = lead
                }
                replacedName = true
            } else {
                if (t.isNotEmpty() && !t.startsWith("-") && !t.startsWith("#")) {
                    val sp = rawLine.takeWhile { it == ' ' || it == '\t' }
                    if (sp.length >= 2 && (!hasDetectedFieldIndent || sp.length < fieldIndent.length)) {
                        fieldIndent = sp
                        hasDetectedFieldIndent = true
                    }
                }
                out.add(rawLine)
            }
        }
        out.add("${fieldIndent}dialer-proxy: ${yamlQuoteSafe(dialerProxy)}")
        return out.joinToString("\n")
    }

    private fun appendDesktopProxyGroups(yaml: String, groupBlocks: List<String>): String {
        if (groupBlocks.isEmpty()) return yaml
        val lines = yaml.replace("\r\n", "\n").split("\n").toMutableList()
        val pgIdx = lines.indexOfFirst { line ->
            val t = line.trim()
            line.isNotEmpty() && line[0] != ' ' && line[0] != '\t' && !t.startsWith("#") && t.startsWith("proxy-groups:")
        }
        if (pgIdx >= 0) {
            var insertAt = pgIdx + 1
            while (insertAt < lines.size) {
                val l = lines[insertAt]
                val t = l.trim()
                val isTop = l.isNotEmpty() && l[0] != ' ' && l[0] != '\t' && !t.startsWith("#") && t.contains(":")
                if (isTop) break
                insertAt++
            }
            lines.addAll(insertAt, groupBlocks)
            return lines.joinToString("\n")
        }
        val rulesIdx = lines.indexOfFirst { line ->
            val t = line.trim()
            line.isNotEmpty() && line[0] != ' ' && line[0] != '\t' && !t.startsWith("#") && t.startsWith("rules:")
        }
        val section = listOf("proxy-groups:") + groupBlocks
        if (rulesIdx >= 0) lines.addAll(rulesIdx, section) else lines.addAll(section)
        return lines.joinToString("\n")
    }

    private fun resolveDesktopPrioProbeSpec(
        ruleType: String,
        rawValue: String,
        firstHopIsLocal: Boolean
    ): Triple<String, String, String>? {
        val rt = ruleType.trim().uppercase(Locale.US)
        if (rt != "DOMAIN" && rt != "DOMAIN-SUFFIX") return null
        val d = rawValue.trim()
            .lowercase(Locale.US)
            .removePrefix("https://")
            .removePrefix("http://")
            .substringBefore("/")
            .substringBefore("?")
            .substringBefore("#")
            .substringBefore(":")
            .removePrefix("*.")
            .trimStart('.')
            .trimEnd('.')
        if (d.length < 4 || !d.contains('.')) return null
        if (d.endsWith(".local") || d.endsWith(".lan") || d.endsWith(".arpa") || d == "localhost") return null
        if (Regex("^\\d+\\.\\d+\\.\\d+\\.\\d+$").matches(d)) return null
        if (!Regex("^[a-z0-9]([a-z0-9-]*[a-z0-9])?(\\.[a-z0-9]([a-z0-9-]*[a-z0-9])?)+$").matches(d)) return null
        val status = if (firstHopIsLocal) "200-399/401/404/405" else "200-450"
        return when (d) {
            "googlevideo.com" -> Triple(d, "https://redirector.googlevideo.com/generate_204", "204")
            "ytimg.com", "i.ytimg.com" -> Triple(d, "https://i.ytimg.com/generate_204", "204")
            "ggpht.com" -> Triple(d, "https://yt3.ggpht.com/favicon.ico", status)
            "gstatic.com" -> Triple(d, "https://www.gstatic.com/generate_204", "204")
            else -> Triple(d, "https://$d/", status)
        }
    }

    private fun expandMultiHopRules(
        yaml: String,
        priorityMode: Boolean,
        byeDpiDisabled: Boolean = false
    ): String {
        val lines = yaml.replace("\r\n", "\n").split("\n").toMutableList()
        val proxyBlocks = extractConcreteProxyBlocks(yaml)
        val groupMembers = extractGroupMembersMap(yaml)
        val builtins = setOf("DIRECT", "REJECT", "REJECT-DROP", "PASS")

        fun resolveConcreteBlock(hopName: String, visited: MutableSet<String> = HashSet()): String? {
            proxyBlocks[hopName]?.let { return it }
            if (!visited.add(hopName)) return null
            val members = groupMembers[hopName] ?: return null
            for (m in members) {
                if (m.uppercase(Locale.US) in builtins) continue
                resolveConcreteBlock(m, visited)?.let { return it }
            }
            return null
        }

        val generatedProxyBlocks = LinkedHashMap<String, Pair<String, String>>() // lowerName -> (synthName, block)
        val generatedGroupBlocks = mutableListOf<String>()
        val targetByKey = LinkedHashMap<String, String>()
        val usedNamesLower = HashSet<String>().apply {
            proxyBlocks.keys.forEach { add(it.lowercase(Locale.US)) }
            groupMembers.keys.forEach { add(it.lowercase(Locale.US)) }
        }
        fun allocUniqueName(baseName: String): String {
            var candidate = baseName
            var suffix = 2
            while (candidate.lowercase(Locale.US) in usedNamesLower) {
                candidate = "$baseName #$suffix"
                suffix++
            }
            usedNamesLower.add(candidate.lowercase(Locale.US))
            return candidate
        }
        val validNamesLower = HashSet<String>().apply {
            builtins.forEach { add(it.lowercase(Locale.US)) }
            add("compatible")
            proxyBlocks.keys.forEach { add(it.lowercase(Locale.US)) }
            groupMembers.keys.forEach { add(it.lowercase(Locale.US)) }
        }
        var inRules = false
        var prioGroupCounter = 0

        for (i in lines.indices) {
            val line = lines[i]
            val t = line.trim()
            if (line.isNotEmpty() && line[0] != ' ' && line[0] != '\t' && !t.startsWith("#") && t.contains(":")) {
                inRules = t.startsWith("rules:")
                continue
            }
            if (!inRules || !t.startsWith("-")) continue
            val afterDashAll = t.removePrefix("-").trim()
            val hashIdx = findInlineCommentIndexDesktop(afterDashAll)
            val codeOnly = (if (hashIdx >= 0) afterDashAll.substring(0, hashIdx) else afterDashAll).trim()
            val rawAfterDash = if ((codeOnly.startsWith("\"") && codeOnly.endsWith("\"") && codeOnly.length >= 2) ||
                (codeOnly.startsWith("'") && codeOnly.endsWith("'") && codeOnly.length >= 2)
            ) codeOnly.substring(1, codeOnly.length - 1).trim() else codeOnly
            val parts = splitTopLevelCommas(rawAfterDash).map { it.trim() }
            val ruleType = parts.firstOrNull().orEmpty().uppercase(Locale.US)
            if (ruleType == "AND" || ruleType == "OR" || ruleType == "NOT" || ruleType == "SUB-RULE") continue
            val isMatch = ruleType == "MATCH"
            val targetStart = if (isMatch) 1 else 2
            val ruleValue = if (!isMatch && parts.size >= 2) parts[1] else ""
            val tail = parts.drop(targetStart)
            val modifiers = tail.filter { it.equals("no-resolve", true) || it.equals("src", true) }
            val rawTargetJoined = tail.filterNot { it.equals("no-resolve", true) || it.equals("src", true) }.joinToString(",")
            val explicitMode = hasExplicitModeToken(rawTargetJoined)
            val (ruleMode, rawHops) = parseTargetWithMode(rawTargetJoined)
            if (rawHops.isEmpty()) continue
            var hops = rawHops.filter { it.lowercase(Locale.US) in validNamesLower }
            if (hops.isEmpty()) {
                val rebuiltDirect = (parts.take(targetStart) + listOf("DIRECT") + modifiers).joinToString(",")
                val safeDirect = if (rebuiltDirect.contains(": ") || rebuiltDirect.contains(" #") || rebuiltDirect.endsWith(":")) {
                    yamlQuoteSafe(rebuiltDirect)
                } else {
                    rebuiltDirect
                }
                lines[i] = "  - $safeDirect"
                continue
            }

            val effectivePriority = when (ruleMode) {
                DesktopRuleMultiHopMode.CHAIN -> false
                DesktopRuleMultiHopMode.PRIO -> true
                DesktopRuleMultiHopMode.DEFAULT -> priorityMode
            }
            var skippedDisabledByeDpi = false
            if (effectivePriority && byeDpiDisabled && hops.size >= 2) {
                val withoutByeDpi = hops.filterNot { it.equals("ByeDPI", ignoreCase = true) }
                if (withoutByeDpi.isNotEmpty() && withoutByeDpi.size < hops.size) {
                    hops = withoutByeDpi
                    skippedDisabledByeDpi = true
                }
            }
            if (hops.size < 2) {
                if (explicitMode || hops.size != rawHops.size || skippedDisabledByeDpi) {
                    val rebuiltSingle = (parts.take(targetStart) + listOf(hops.first()) + modifiers).joinToString(",")
                    val safeSingle = if (rebuiltSingle.contains(": ") || rebuiltSingle.contains(" #") || rebuiltSingle.endsWith(":")) {
                        yamlQuoteSafe(rebuiltSingle)
                    } else {
                        rebuiltSingle
                    }
                    lines[i] = "  - $safeSingle"
                }
                continue
            }

            val firstHopLower = hops.first().lowercase(Locale.US)
            val firstHopIsLocal = firstHopLower == "direct" || firstHopLower == "byedpi" || firstHopLower == "zapret"
            val domainProbe = if (effectivePriority) {
                resolveDesktopPrioProbeSpec(ruleType, ruleValue, firstHopIsLocal)
            } else {
                null
            }
            val key = if (effectivePriority) {
                val domainPart = domainProbe?.first.orEmpty()
                "prio:$domainPart:" + hops.joinToString("->") { it.lowercase(Locale.US) }
            } else {
                "chain:" + hops.joinToString("->") { it.lowercase(Locale.US) }
            }
            val finalTarget = targetByKey[key] ?: run {
                if (effectivePriority) {
                    prioGroupCounter++
                    val domainSuffix = if (domainProbe != null) " (${domainProbe.first})" else ""
                    val baseGroup = "Приоритет · " + hops.joinToString(" | ") + domainSuffix
                    val synthGroup = allocUniqueName(baseGroup)
                    val membersYaml = hops.joinToString("\n") { "      - ${yamlQuoteSafe(it)}" }
                    val checkUrl = domainProbe?.second ?: "https://www.gstatic.com/generate_204"
                    val expectedStatus = domainProbe?.third ?: "204"
                    val intervalSec = if (domainProbe != null) 20 else 15
                    val lazyFlag = prioGroupCounter > 30
                    val block = buildString {
                        append("  - name: ${yamlQuoteSafe(synthGroup)}\n")
                        append("    type: fallback\n")
                        append("    url: $checkUrl\n")
                        append("    expected-status: $expectedStatus\n")
                        append("    interval: $intervalSec\n")
                        append("    timeout: 2000\n")
                        append("    max-failed-times: 1\n")
                        append("    lazy: $lazyFlag\n")
                        append("    proxies:\n")
                        append(membersYaml)
                    }
                    generatedGroupBlocks.add(block)
                    targetByKey[key] = synthGroup
                    synthGroup
                } else {
                    var prevDialer = hops.first()
                    var valid = true
                    for (hopIdx in 1 until hops.size) {
                        val hopName = hops[hopIdx]
                        if (prevDialer.equals("DIRECT", ignoreCase = true)) {
                            // DIRECT — это уже прямое подключение: обёртка dialer-proxy: "DIRECT" не нужна и может ломать mihomo
                            prevDialer = hopName
                            continue
                        }
                        val prefixHops = hops.take(hopIdx + 1).dropWhile { it.equals("DIRECT", ignoreCase = true) }
                        val prefixKey = "chain:" + prefixHops.joinToString("->") { it.lowercase(Locale.US) }
                        val existingPrefixTarget = targetByKey[prefixKey]
                        if (existingPrefixTarget != null) {
                            prevDialer = existingPrefixTarget
                            continue
                        }
                        val concrete = resolveConcreteBlock(hopName)
                        if (concrete == null) {
                            valid = false
                            break
                        }
                        val baseChainName = "Цепочка · " + prefixHops.joinToString(" » ")
                        val synthName = allocUniqueName(baseChainName)
                        val cloned = cloneDesktopProxyBlockWithDialer(concrete, synthName, prevDialer)
                        generatedProxyBlocks[synthName.lowercase(Locale.US)] = synthName to cloned
                        targetByKey[prefixKey] = synthName
                        prevDialer = synthName
                    }
                    val resolved = when {
                        valid && prevDialer.lowercase(Locale.US) in usedNamesLower || valid && prevDialer.uppercase(Locale.US) in builtins -> prevDialer
                        hops.last().lowercase(Locale.US) in validNamesLower -> hops.last()
                        else -> "DIRECT"
                    }
                    targetByKey[key] = resolved
                    resolved
                }
            }

            val rebuilt = (parts.take(targetStart) + listOf(finalTarget) + modifiers).joinToString(",")
            val safeRebuilt = if (rebuilt.contains(": ") || rebuilt.contains(" #") || rebuilt.endsWith(":")) {
                yamlQuoteSafe(rebuilt)
            } else {
                rebuilt
            }
            lines[i] = "  - $safeRebuilt"
        }

        var updated = lines.joinToString("\n")
        for ((synthName, block) in generatedProxyBlocks.values) {
            updated = upsertProxyDefinition(updated, synthName, block)
        }
        if (generatedGroupBlocks.isNotEmpty()) {
            updated = appendDesktopProxyGroups(updated, generatedGroupBlocks)
        }
        return updated
    }

    /**
     * Заменяет любые несуществующие прокси и прокси-группы в runtime-конфиге (в proxy-groups и rules)
     * на DIRECT, чтобы удаление прокси/групп никогда не вызывало критическую ошибку запуска mihomo
     * ни в одном режиме маршрутизации (Rules / Приложения / Global / Direct).
     */
    fun sanitizeUnknownTargetsToDirect(
        yaml: String,
        stripUnexpandedModePrefixes: Boolean = false
    ): Pair<String, List<String>> {
        val norm = yaml.replace("\r\n", "\n")
        val lines = norm.split("\n").toMutableList()
        val builtinsLower = setOf("direct", "reject", "reject-drop", "pass", "compatible")
        val knownNamesLower = HashSet<String>(builtinsLower)
        val definedProxies = extractConcreteProxyBlocks(norm).keys
        val definedGroups = extractGroupMembersMap(norm).keys
        definedProxies.forEach { knownNamesLower.add(it.lowercase(Locale.US)) }
        definedGroups.forEach { knownNamesLower.add(it.lowercase(Locale.US)) }

        val replaced = LinkedHashSet<String>()
        val outLines = ArrayList<String>(lines.size)
        var sec = ""
        var i = 0
        while (i < lines.size) {
            val raw = lines[i]
            val t = raw.trim()
            if (raw.isNotEmpty() && raw[0] != ' ' && raw[0] != '\t' && !t.startsWith("#") && t.contains(":")) {
                sec = t.substringBefore(":").trim().lowercase(Locale.US)
                outLines.add(raw)
                i++
                continue
            }

            if (sec == "proxy-groups" && !t.startsWith("#")) {
                // Inline список: proxies: [a, b] или { ..., proxies: [a, b] }
                val inlineMatch = Regex("""(proxies\s*:\s*\[)([^\]]*)(\])""").find(raw)
                if (inlineMatch != null) {
                    val items = inlineMatch.groupValues[2].split(",").map { it.trim() }.filter { it.isNotEmpty() }
                    val kept = mutableListOf<String>()
                    var changed = false
                    for (item in items) {
                        val clean = item.removeSurrounding("\"").removeSurrounding("'").trim()
                        if (clean.lowercase(Locale.US) in knownNamesLower) {
                            kept.add(item)
                        } else if (clean.isNotEmpty()) {
                            replaced.add(clean)
                            changed = true
                        }
                    }
                    if (changed) {
                        val finalItems = if (kept.isEmpty()) listOf("DIRECT") else kept
                        val patched = raw.replaceRange(
                            inlineMatch.range,
                            inlineMatch.groupValues[1] + finalItems.joinToString(", ") + inlineMatch.groupValues[3]
                        )
                        outLines.add(patched)
                        i++
                        continue
                    }
                }
                // Блочный список proxies:
                if (t == "proxies:" || (t.startsWith("proxies:") && t.substringAfter("proxies:").trim().startsWith("#"))) {
                    val keyIndent = raw.takeWhile { it == ' ' || it == '\t' }.length
                    outLines.add(raw)
                    var j = i + 1
                    val keptItems = mutableListOf<String>()
                    var itemIndent = " ".repeat(keyIndent + 2)
                    var hadAnyItem = false
                    while (j < lines.size) {
                        val nl = lines[j]
                        val nt = nl.trim()
                        if (nt.isEmpty() || nt.startsWith("#")) {
                            keptItems.add(nl)
                            j++
                            continue
                        }
                        val nIndent = nl.takeWhile { it == ' ' || it == '\t' }.length
                        if (nIndent <= keyIndent) break
                        if (nt.startsWith("-")) {
                            hadAnyItem = true
                            itemIndent = nl.takeWhile { it == ' ' || it == '\t' }
                            val rawVal = nt.removePrefix("-").trim().substringBefore(" #").trim()
                            val clean = rawVal.removeSurrounding("\"").removeSurrounding("'").trim()
                            if (clean.isEmpty() || clean.lowercase(Locale.US) in knownNamesLower) {
                                keptItems.add(nl)
                            } else {
                                replaced.add(clean)
                            }
                            j++
                        } else {
                            break
                        }
                    }
                    val hasActiveKept = keptItems.any { it.trim().startsWith("-") }
                    outLines.addAll(keptItems)
                    if (hadAnyItem && !hasActiveKept) {
                        outLines.add("$itemIndent- DIRECT")
                    }
                    i = j
                    continue
                }
            }

            if (sec == "rules" && t.startsWith("-")) {
                val rawAfterDash = t.removePrefix("-").trim()
                val hashIdx = findInlineCommentIndexDesktop(rawAfterDash)
                val codeOnly = (if (hashIdx >= 0) rawAfterDash.substring(0, hashIdx) else rawAfterDash).trim()
                val commentSuffix = if (hashIdx >= 0) " " + rawAfterDash.substring(hashIdx).trim() else ""
                val unquoted = if ((codeOnly.startsWith("\"") && codeOnly.endsWith("\"") && codeOnly.length >= 2) ||
                    (codeOnly.startsWith("'") && codeOnly.endsWith("'") && codeOnly.length >= 2)
                ) codeOnly.substring(1, codeOnly.length - 1).trim() else codeOnly
                val parts = splitTopLevelCommas(unquoted).map { it.trim() }
                val ruleType = parts.firstOrNull().orEmpty().uppercase(Locale.US)
                if (parts.size >= 2 && ruleType != "SUB-RULE") {
                    val isMatch = ruleType == "MATCH"
                    val isCompound = ruleType == "AND" || ruleType == "OR" || ruleType == "NOT"
                    val targetStart = when {
                        isMatch -> 1
                        isCompound -> 2
                        else -> 2
                    }
                    if (parts.size > targetStart) {
                        val tail = parts.drop(targetStart)
                        val modifiers = tail.filter { it.equals("no-resolve", true) || it.equals("src", true) }
                        val rawTargetJoined = tail.filterNot { it.equals("no-resolve", true) || it.equals("src", true) }.joinToString(",")
                        val hasModePrefix = hasExplicitModeToken(rawTargetJoined)
                        val (rMode, hops) = parseTargetWithMode(rawTargetJoined)
                        if (hops.isNotEmpty()) {
                            val missing = hops.filter { it.lowercase(Locale.US) !in knownNamesLower }
                            val needsStrip = stripUnexpandedModePrefixes && (hasModePrefix || hops.size > 1)
                            if (missing.isNotEmpty() || needsStrip) {
                                missing.forEach { replaced.add(it) }
                                val validHops = hops.filter { it.lowercase(Locale.US) in knownNamesLower }
                                val newTargetTokens = when {
                                    validHops.isEmpty() -> listOf("DIRECT")
                                    stripUnexpandedModePrefixes -> listOf(validHops.first())
                                    validHops.size == 1 -> listOf(validHops.first())
                                    else -> {
                                        val modePrefix = when (rMode) {
                                            DesktopRuleMultiHopMode.PRIO -> listOf("PRIO")
                                            DesktopRuleMultiHopMode.CHAIN -> listOf("CHAIN")
                                            DesktopRuleMultiHopMode.DEFAULT -> emptyList()
                                        }
                                        modePrefix + validHops
                                    }
                                }
                                val rebuilt = (parts.take(targetStart) + newTargetTokens + modifiers).joinToString(",")
                                val safeRebuilt = if (rebuilt.contains(": ") || rebuilt.contains(" #") || rebuilt.endsWith(":")) {
                                    yamlQuoteSafe(rebuilt)
                                } else {
                                    rebuilt
                                }
                                val indent = raw.takeWhile { it == ' ' || it == '\t' }.ifEmpty { "  " }
                                outLines.add("$indent- $safeRebuilt$commentSuffix")
                                i++
                                continue
                            }
                        } else if (hasModePrefix) {
                            val rebuilt = (parts.take(targetStart) + listOf("DIRECT") + modifiers).joinToString(",")
                            val safeRebuilt = if (rebuilt.contains(": ") || rebuilt.contains(" #") || rebuilt.endsWith(":")) {
                                yamlQuoteSafe(rebuilt)
                            } else {
                                rebuilt
                            }
                            val indent = raw.takeWhile { it == ' ' || it == '\t' }.ifEmpty { "  " }
                            outLines.add("$indent- $safeRebuilt$commentSuffix")
                            i++
                            continue
                        }
                    }
                }
            }

            outLines.add(raw)
            i++
        }

        return outLines.joinToString("\n") to replaced.toList()
    }

    private fun findInlineCommentIndexDesktop(s: String): Int {
        var inSingle = false
        var inDouble = false
        for (idx in s.indices) {
            val c = s[idx]
            when {
                c == '\'' && !inDouble -> inSingle = !inSingle
                c == '"' && !inSingle -> inDouble = !inDouble
                c == '#' && !inSingle && !inDouble && (idx == 0 || s[idx - 1].isWhitespace()) -> return idx
            }
        }
        return -1
    }

    data class ConfigSectionCounts(
        val rules: Int,
        val proxies: Int,
        val proxyGroups: Int,
        val fakeIpFilter: Int
    )

    fun countConfigSections(yaml: String): ConfigSectionCounts {
        val norm = yaml.replace("\r\n", "\n")
        val lines = norm.split("\n")
        var rules = 0
        var proxies = 0
        var proxyGroups = 0
        var fakeIpFilter = 0
        var sec = ""
        var inFakeIp = false
        var fakeIpIndent = 0
        for (raw in lines) {
            val t = raw.trim()
            if (t.isEmpty() || t.startsWith("#")) continue
            if (raw[0] != ' ' && raw[0] != '\t' && t.contains(":")) {
                sec = t.substringBefore(":").trim().lowercase(Locale.US)
                inFakeIp = false
                continue
            }
            val indent = raw.takeWhile { it == ' ' || it == '\t' }.length
            if (sec == "dns") {
                if (t.startsWith("fake-ip-filter:")) {
                    inFakeIp = true
                    fakeIpIndent = indent
                    val rest = t.substringAfter("fake-ip-filter:").trim()
                    if (rest.startsWith("[") && rest.endsWith("]")) {
                        val inner = rest.substring(1, rest.length - 1).trim()
                        if (inner.isNotEmpty()) fakeIpFilter += inner.split(",").count { it.trim().isNotEmpty() }
                        inFakeIp = false
                    }
                    continue
                }
                if (inFakeIp) {
                    if (indent <= fakeIpIndent) {
                        inFakeIp = false
                    } else if (t.startsWith("-")) {
                        fakeIpFilter++
                    }
                }
            } else if (sec == "proxies" && t.startsWith("-") && indent <= 4) {
                proxies++
            } else if (sec == "proxy-groups" && t.startsWith("-") && (t.contains("name:") || indent <= 2)) {
                if (indent <= 2) proxyGroups++
            } else if (sec == "rules" && t.startsWith("-")) {
                rules++
            }
        }
        return ConfigSectionCounts(rules = rules, proxies = proxies, proxyGroups = proxyGroups, fakeIpFilter = fakeIpFilter)
    }

    /** Быстрая очистка выбранных секций конфига (rules / proxies / proxy-groups / dns.fake-ip-filter). */
    fun clearConfigSections(
        yaml: String,
        clearRules: Boolean,
        clearProxies: Boolean,
        clearProxyGroups: Boolean,
        clearFakeIpFilter: Boolean
    ): String {
        var result = yaml.replace("\r\n", "\n")
        if (clearFakeIpFilter) {
            result = replaceFakeIpFilterSection(result, listOf("  fake-ip-filter: []"))
        }
        if (clearProxies) {
            result = replaceTopLevelSectionRaw(result, "proxies", listOf("proxies: []"))
        }
        if (clearProxyGroups) {
            result = replaceTopLevelSectionRaw(result, "proxy-groups", listOf("proxy-groups: []"))
        }
        if (clearRules) {
            result = replaceTopLevelSectionRaw(result, "rules", listOf("rules:", "  - MATCH,DIRECT"))
        }
        return normalizeYaml(result)
    }

    /** Выборочное подтягивание секций из стандартного шаблона в текущий конфиг. */
    fun restoreSectionsFromDefault(
        currentYaml: String,
        defaultYaml: String,
        restoreBase: Boolean,
        restoreFakeIpFilter: Boolean,
        restoreProxies: Boolean,
        restoreProxyGroups: Boolean,
        restoreRules: Boolean
    ): String {
        if (restoreBase && restoreFakeIpFilter && restoreProxies && restoreProxyGroups && restoreRules) {
            return normalizeYaml(defaultYaml)
        }
        val curNorm = currentYaml.replace("\r\n", "\n")
        val defNorm = defaultYaml.replace("\r\n", "\n")
        val curFakeIp = extractFakeIpFilterSection(curNorm)
        val defFakeIp = extractFakeIpFilterSection(defNorm)
        val curParts = splitYamlInto3Parts(curNorm)
        val defParts = splitYamlInto3Parts(defNorm)

        var result = if (restoreBase) {
            val merged = mergeYaml3Parts(defParts.first, curParts.second, curParts.third)
            if (!restoreFakeIpFilter && curFakeIp.isNotEmpty()) {
                replaceFakeIpFilterSection(merged, curFakeIp)
            } else {
                merged
            }
        } else {
            curNorm
        }
        if (!restoreBase && restoreFakeIpFilter && defFakeIp.isNotEmpty()) {
            result = replaceFakeIpFilterSection(result, defFakeIp)
        }
        if (restoreProxies) {
            val defProxies = extractTopLevelSectionRaw(defNorm, "proxies").ifEmpty { listOf("proxies: []") }
            result = replaceTopLevelSectionRaw(result, "proxies", defProxies)
        }
        if (restoreProxyGroups) {
            val defGroups = extractTopLevelSectionRaw(defNorm, "proxy-groups").ifEmpty { listOf("proxy-groups: []") }
            result = replaceTopLevelSectionRaw(result, "proxy-groups", defGroups)
        }
        if (restoreRules) {
            val defRules = extractTopLevelSectionRaw(defNorm, "rules").ifEmpty { listOf("rules:", "  - MATCH,DIRECT") }
            result = replaceTopLevelSectionRaw(result, "rules", defRules)
        }
        return normalizeYaml(result)
    }

    private fun extractTopLevelSectionRaw(yaml: String, sectionKey: String): List<String> {
        val lines = yaml.replace("\r\n", "\n").split("\n")
        val start = lines.indexOfFirst { l ->
            val t = l.trim()
            l.isNotEmpty() && l[0] != ' ' && l[0] != '\t' && !t.startsWith("#") &&
                t.substringBefore(":").trim().equals(sectionKey, ignoreCase = true) && t.contains(":")
        }
        if (start < 0) return emptyList()
        var end = start + 1
        while (end < lines.size) {
            val l = lines[end]
            val t = l.trim()
            if (l.isNotEmpty() && l[0] != ' ' && l[0] != '\t' && !t.startsWith("#") && t.contains(":")) break
            end++
        }
        while (end > start + 1 && lines[end - 1].isBlank()) end--
        return lines.subList(start, end)
    }

    private fun replaceTopLevelSectionRaw(yaml: String, sectionKey: String, newBlock: List<String>): String {
        val lines = yaml.replace("\r\n", "\n").split("\n").toMutableList()
        val start = lines.indexOfFirst { l ->
            val t = l.trim()
            l.isNotEmpty() && l[0] != ' ' && l[0] != '\t' && !t.startsWith("#") &&
                t.substringBefore(":").trim().equals(sectionKey, ignoreCase = true) && t.contains(":")
        }
        if (start >= 0) {
            var end = start + 1
            while (end < lines.size) {
                val l = lines[end]
                val t = l.trim()
                if (l.isNotEmpty() && l[0] != ' ' && l[0] != '\t' && !t.startsWith("#") && t.contains(":")) break
                end++
            }
            while (end > start + 1 && lines[end - 1].isBlank()) end--
            lines.subList(start, end).clear()
            lines.addAll(start, newBlock)
            return lines.joinToString("\n")
        }
        val insertBeforeKeys = when (sectionKey.lowercase(Locale.US)) {
            "proxies" -> setOf("proxy-groups", "rules")
            "proxy-groups" -> setOf("rules")
            else -> emptySet()
        }
        val insertIdx = if (insertBeforeKeys.isEmpty()) -1 else lines.indexOfFirst { l ->
            val t = l.trim()
            l.isNotEmpty() && l[0] != ' ' && l[0] != '\t' && !t.startsWith("#") && t.contains(":") &&
                t.substringBefore(":").trim().lowercase(Locale.US) in insertBeforeKeys
        }
        if (insertIdx >= 0) {
            lines.addAll(insertIdx, newBlock + listOf(""))
        } else {
            if (lines.isNotEmpty() && lines.last().isNotBlank()) lines.add("")
            lines.addAll(newBlock)
        }
        return lines.joinToString("\n")
    }

    private fun extractFakeIpFilterSection(yaml: String): List<String> {
        val lines = yaml.replace("\r\n", "\n").split("\n")
        val dnsStart = lines.indexOfFirst { l ->
            val t = l.trim()
            l.isNotEmpty() && l[0] != ' ' && l[0] != '\t' && !t.startsWith("#") && t.startsWith("dns:")
        }
        if (dnsStart < 0) return emptyList()
        var dnsEnd = dnsStart + 1
        while (dnsEnd < lines.size) {
            val l = lines[dnsEnd]
            val t = l.trim()
            if (l.isNotEmpty() && l[0] != ' ' && l[0] != '\t' && !t.startsWith("#") && t.contains(":")) break
            dnsEnd++
        }
        for (idx in (dnsStart + 1) until dnsEnd) {
            val l = lines[idx]
            val t = l.trim()
            if (!t.startsWith("#") && t.startsWith("fake-ip-filter:")) {
                val baseIndent = l.takeWhile { it == ' ' || it == '\t' }.length
                var end = idx + 1
                while (end < dnsEnd) {
                    val nl = lines[end]
                    val nt = nl.trim()
                    if (nt.isEmpty() || nt.startsWith("#")) {
                        end++
                        continue
                    }
                    val nIndent = nl.takeWhile { it == ' ' || it == '\t' }.length
                    if (nIndent <= baseIndent) break
                    end++
                }
                while (end > idx + 1 && lines[end - 1].isBlank()) end--
                return lines.subList(idx, end)
            }
        }
        return emptyList()
    }

    private fun replaceFakeIpFilterSection(yaml: String, newBlock: List<String>): String {
        val lines = yaml.replace("\r\n", "\n").split("\n").toMutableList()
        val dnsStart = lines.indexOfFirst { l ->
            val t = l.trim()
            l.isNotEmpty() && l[0] != ' ' && l[0] != '\t' && !t.startsWith("#") && t.startsWith("dns:")
        }
        if (dnsStart < 0) return yaml
        var dnsEnd = dnsStart + 1
        while (dnsEnd < lines.size) {
            val l = lines[dnsEnd]
            val t = l.trim()
            if (l.isNotEmpty() && l[0] != ' ' && l[0] != '\t' && !t.startsWith("#") && t.contains(":")) break
            dnsEnd++
        }
        for (idx in (dnsStart + 1) until dnsEnd) {
            val l = lines[idx]
            val t = l.trim()
            if (!t.startsWith("#") && t.startsWith("fake-ip-filter:")) {
                val baseIndent = l.takeWhile { it == ' ' || it == '\t' }.length
                var end = idx + 1
                while (end < dnsEnd) {
                    val nl = lines[end]
                    val nt = nl.trim()
                    if (nt.isEmpty() || nt.startsWith("#")) {
                        end++
                        continue
                    }
                    val nIndent = nl.takeWhile { it == ' ' || it == '\t' }.length
                    if (nIndent <= baseIndent) break
                    end++
                }
                while (end > idx + 1 && lines[end - 1].isBlank()) end--
                lines.subList(idx, end).clear()
                lines.addAll(idx, newBlock)
                return lines.joinToString("\n")
            }
        }
        var insertAt = dnsEnd
        while (insertAt > dnsStart + 1 && lines[insertAt - 1].isBlank()) insertAt--
        lines.addAll(insertAt, newBlock)
        return lines.joinToString("\n")
    }

    /** Извлекает структурный отпечаток ядра (порты, tun, dns.enhanced-mode/listen), смена которого требует полного перезапуска. */
    fun extractStructuralCoreFingerprint(yaml: String): String {
        val norm = normalizeYaml(yaml)
        val out = StringBuilder()
        var section = ""
        for (line in norm.lines()) {
            val t = line.trim()
            if (t.isEmpty() || t.startsWith("#")) continue
            val isTop = line[0] != ' ' && line[0] != '\t'
            if (isTop) {
                val key = t.substringBefore(":").trim().lowercase(Locale.US)
                section = key
                if (key in setOf("mixed-port", "port", "socks-port", "redir-port", "tproxy-port", "allow-lan", "bind-address", "external-controller")) {
                    out.append(t).append('\n')
                }
            } else if (section == "tun") {
                out.append("tun:").append(t).append('\n')
            } else if (section == "dns") {
                val subKey = t.substringBefore(":").trim().lowercase(Locale.US)
                if (subKey in setOf("enable", "listen", "enhanced-mode", "fake-ip-range", "ipv6")) {
                    out.append("dns:").append(t).append('\n')
                }
            }
        }
        return out.toString()
    }

    /** Проверка синтаксиса YAML и целостности ссылок mihomo (ошибки + предупреждения по номерам строк 1..N). */
    fun validateYaml(
        yaml: String,
        globalPriorityMode: Boolean = false
    ): List<DesktopYamlValidationIssue> =
        runCatching { validateYamlInternal(yaml, globalPriorityMode) }.getOrDefault(emptyList())

    private fun validateYamlInternal(
        yaml: String,
        globalPriorityMode: Boolean = false
    ): List<DesktopYamlValidationIssue> {
        val issues = mutableListOf<DesktopYamlValidationIssue>()
        val lines = yaml.replace("\r\n", "\n").replace("\r", "\n").split("\n")
        val definedProxies = LinkedHashSet<String>()
        val definedGroups = LinkedHashSet<String>()
        val seenNames = HashMap<String, String>() // lowerName -> section ("proxies" / "proxy-groups")
        val builtins = setOf(
            "DIRECT", "REJECT", "REJECT-DROP", "PASS", "COMPATIBLE", "GLOBAL",
            "ByeDPI", "Zapret", "TG-WS", "TG-WS-Proxy", "TG_WS", "WDTT", "PWDTT"
        )
        val localOnlyNames = setOf("byedpi", "wdtt", "pwdtt", "tg-ws", "tg-ws-proxy", "tg_ws", "zapret")

        var section = ""
        var matchSeen = false
        val ruleRefs = mutableListOf<Triple<Int, String, String>>() // lineNo, ruleLabel, target

        fun stripQuotes(v: String): String =
            v.trim().removeSurrounding("\"").removeSurrounding("'").trim()

        fun formatRuleLabel(rType: String, rValue: String): String {
            val shortVal = if (rValue.length > 36) rValue.take(35) + "…" else rValue
            return when (rType) {
                "MATCH" -> "MATCH"
                "DOMAIN", "DOMAIN-SUFFIX", "DOMAIN-KEYWORD", "DOMAIN-REGEX",
                "PROCESS-NAME", "PROCESS-PATH", "IP-CIDR", "IP-CIDR6",
                "SRC-IP-CIDR", "GEOIP", "GEOSITE", "DST-PORT", "SRC-PORT",
                "RULE-SET", "UID" -> shortVal.ifBlank { rType }
                else -> if (shortVal.isNotBlank()) "$rType,$shortVal" else rType
            }
        }

        val proxyNameRegexInline = Regex("""^-\s*(?:\{\s*)?name\s*:\s*("(?:[^"\\]|\\.)*"|'(?:[^'\\]|\\.)*'|[^,}]+)""")
        val proxyNameRegexLine = Regex("""^name\s*:\s*("(?:[^"\\]|\\.)*"|'(?:[^'\\]|\\.)*'|[^,}]+)""")

        for (idx in lines.indices) {
            val lineNo = idx + 1
            val raw = lines[idx]
            val trimmed = raw.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("#")) continue

            val leading = raw.takeWhile { it == ' ' || it == '\t' }
            if (leading.contains('\t')) {
                issues.add(
                    DesktopYamlValidationIssue(
                        lineNo,
                        DesktopYamlIssueSeverity.ERROR,
                        "Отступ сделан табуляцией (Tab) — YAML требует обычные пробелы",
                        trimmed.take(40)
                    )
                )
            }

            // Разбираем строку без комментария после пробел+#, одновременно проверяя незакрытые кавычки и скобки вне кавычек
            var inS = false
            var inD = false
            var escaped = false
            var openBr = 0
            var openCur = 0
            var cut = raw.length
            for (i in raw.indices) {
                val c = raw[i]
                if (inD) {
                    if (escaped) {
                        escaped = false
                    } else if (c == '\\') {
                        escaped = true
                    } else if (c == '"') {
                        inD = false
                    }
                    continue
                }
                if (inS) {
                    if (c == '\'') inS = false
                    continue
                }
                when (c) {
                    '\'' -> inS = true
                    '"' -> inD = true
                    '#' -> if (i == 0 || raw[i - 1].isWhitespace()) {
                        cut = i
                        break
                    }
                    '[' -> openBr++
                    ']' -> openBr--
                    '{' -> openCur++
                    '}' -> openCur--
                }
            }
            val codePart = raw.substring(0, cut).trim()
            if (codePart.isNotEmpty()) {
                val snippet = codePart.take(40)
                if (inD) {
                    issues.add(
                        DesktopYamlValidationIssue(
                            lineNo,
                            DesktopYamlIssueSeverity.ERROR,
                            "Незакрытая двойная кавычка \" — добавьте закрывающую кавычку в конце значения",
                            snippet
                        )
                    )
                }
                if (openBr != 0) {
                    issues.add(
                        DesktopYamlValidationIssue(
                            lineNo,
                            DesktopYamlIssueSeverity.ERROR,
                            "Несбалансированные квадратные скобки [ ] — проверьте открытие и закрытие списка",
                            snippet
                        )
                    )
                }
                if (openCur != 0) {
                    issues.add(
                        DesktopYamlValidationIssue(
                            lineNo,
                            DesktopYamlIssueSeverity.ERROR,
                            "Несбалансированные фигурные скобки { } — проверьте открытие и закрытие блока",
                            snippet
                        )
                    )
                }
            }

            val isTop = raw[0] != ' ' && raw[0] != '\t'
            if (isTop) {
                if (codePart == "---" || codePart == "...") continue
                if (!codePart.contains(":")) {
                    issues.add(
                        DesktopYamlValidationIssue(
                            lineNo,
                            DesktopYamlIssueSeverity.ERROR,
                            "На верхнем уровне ожидается ключ вида «key: value» (или добавьте отступ пробелами)",
                            codePart.take(40)
                        )
                    )
                } else {
                    section = codePart.substringBefore(":").trim().lowercase(Locale.US)
                }
                continue
            }

            if (section == "proxies" || section == "proxy-groups") {
                val m = proxyNameRegexInline.find(codePart) ?: proxyNameRegexLine.find(codePart)
                if (m != null) {
                    val name = stripQuotes(m.groupValues[1])
                    if (name.isNotBlank()) {
                        val key = name.lowercase(Locale.US)
                        val prevSec = seenNames[key]
                        if (prevSec != null) {
                            val msg = if (prevSec == section) {
                                val kind = if (section == "proxies") "прокси" else "группа"
                                "Имя «$name» уже используется выше — каждый $kind должен иметь уникальное имя"
                            } else {
                                val otherSec = if (prevSec == "proxies") "2. Прокси" else "3. Группы и правила"
                                "Имя «$name» уже занято в разделе «$otherSec» — mihomo не допускает одинаковые имена прокси и групп"
                            }
                            issues.add(
                                DesktopYamlValidationIssue(
                                    lineNo,
                                    DesktopYamlIssueSeverity.ERROR,
                                    msg,
                                    if (section == "proxies") "Прокси «$name»" else "Группа «$name»"
                                )
                            )
                        } else {
                            seenNames[key] = section
                        }
                        if (section == "proxies") definedProxies.add(name) else definedGroups.add(name)
                    }
                }
            } else if (section == "rules") {
                if (codePart.startsWith("-")) {
                    val body = stripQuotes(codePart.removePrefix("-").trim())
                    if (body.isEmpty()) {
                        issues.add(
                            DesktopYamlValidationIssue(
                                lineNo,
                                DesktopYamlIssueSeverity.ERROR,
                                "Пустая строка правила после «-» — удалите её или допишите правило",
                                "-"
                            )
                        )
                        continue
                    }
                    val parts = splitTopLevelCommas(body).map { it.trim() }
                    val rType = parts.firstOrNull().orEmpty().uppercase(Locale.US)
                    val ruleLabel = formatRuleLabel(rType, parts.getOrNull(1).orEmpty())
                    if (matchSeen) {
                        val afterMatchMsg = if (rType == "MATCH") {
                            "Дубликат правила MATCH — первое правило MATCH выше уже перехватывает весь остальной трафик"
                        } else {
                            "Правило стоит ниже «MATCH» и никогда не сработает — перенесите его выше «MATCH»"
                        }
                        issues.add(
                            DesktopYamlValidationIssue(
                                lineNo,
                                DesktopYamlIssueSeverity.WARNING,
                                afterMatchMsg,
                                ruleLabel
                            )
                        )
                    }
                    if (rType == "AND" || rType == "OR" || rType == "NOT" || rType == "SUB-RULE") continue

                    fun checkMultiHopSemantics(
                        ruleMode: DesktopRuleMultiHopMode,
                        rawHops: List<String>,
                        hops: List<String>
                    ) {
                        if (rawHops.any { it.isBlank() }) {
                            issues.add(
                                DesktopYamlValidationIssue(
                                    lineNo,
                                    DesktopYamlIssueSeverity.WARNING,
                                    "Лишняя запятая в списке узлов — уберите пустой элемент между запятыми",
                                    ruleLabel
                                )
                            )
                        }
                        val seenHops = HashSet<String>()
                        val dupHop = rawHops.firstOrNull { it.isNotBlank() && !seenHops.add(it.lowercase(Locale.US)) }
                        if (dupHop != null) {
                            issues.add(
                                DesktopYamlValidationIssue(
                                    lineNo,
                                    DesktopYamlIssueSeverity.WARNING,
                                    "Узел «$dupHop» указан в правиле больше одного раза — уберите дубликат",
                                    "$ruleLabel · ${rawHops.filter { it.isNotBlank() }.joinToString(", ")}"
                                )
                            )
                        }
                        if (hops.size < 2) return
                        val effectivePrio = when (ruleMode) {
                            DesktopRuleMultiHopMode.PRIO -> true
                            DesktopRuleMultiHopMode.CHAIN -> false
                            DesktopRuleMultiHopMode.DEFAULT -> globalPriorityMode
                        }
                        val sep = if (effectivePrio) " > " else " → "
                        val modeTag = when (ruleMode) {
                            DesktopRuleMultiHopMode.PRIO -> "PRIO"
                            DesktopRuleMultiHopMode.CHAIN -> "Цепочка"
                            DesktopRuleMultiHopMode.DEFAULT -> if (effectivePrio) "Приоритет (глоб.)" else "Цепочка (глоб.)"
                        }
                        val hopSummary = "$ruleLabel · $modeTag: ${hops.joinToString(sep)}"

                        if (effectivePrio) {
                            val rejectHop = hops.firstOrNull { it.equals("REJECT", true) || it.equals("REJECT-DROP", true) }
                            if (rejectHop != null) {
                                issues.add(
                                    DesktopYamlValidationIssue(
                                        lineNo,
                                        DesktopYamlIssueSeverity.WARNING,
                                        "«$rejectHop» не работает как шаг в режиме «Приоритет» — уберите его из списка или задайте «$rejectHop» единственной целью",
                                        hopSummary
                                    )
                                )
                            }
                            val isDomainRule = rType == "DOMAIN" || rType == "DOMAIN-SUFFIX"
                            if (hops.first().equals("DIRECT", ignoreCase = true) && !isDomainRule) {
                                val nextHop = hops.getOrNull(1).orEmpty()
                                val swapHint = if (nextHop.isNotBlank()) " (например, PRIO,$nextHop,DIRECT)" else ""
                                issues.add(
                                    DesktopYamlValidationIssue(
                                        lineNo,
                                        DesktopYamlIssueSeverity.WARNING,
                                        "«DIRECT» стоит первым для правила не по домену: mihomo проверяет доступность по gstatic.com и почти всегда останется на DIRECT, даже если приложение/IP не работает напрямую. Поставьте прокси первым$swapHint или используйте доменное правило",
                                        hopSummary
                                    )
                                )
                            }
                        } else {
                            val hasDirect = hops.any { it.equals("DIRECT", ignoreCase = true) }
                            val rejectHop = hops.firstOrNull { it.equals("REJECT", true) || it.equals("REJECT-DROP", true) }
                            if (rejectHop != null) {
                                issues.add(
                                    DesktopYamlValidationIssue(
                                        lineNo,
                                        DesktopYamlIssueSeverity.WARNING,
                                        "«$rejectHop» нельзя использовать внутри цепочки — оставьте «$rejectHop» единственной целью или уберите его из списка узлов",
                                        hopSummary
                                    )
                                )
                            } else if (hasDirect) {
                                val otherHops = hops.filterNot { it.equals("DIRECT", true) }
                                val cleanHint = if (otherHops.isNotEmpty()) otherHops.joinToString(",") else "прокси"
                                val prioHint = "PRIO,${hops.joinToString(",")}"
                                issues.add(
                                    DesktopYamlValidationIssue(
                                        lineNo,
                                        DesktopYamlIssueSeverity.WARNING,
                                        "В режиме «Цепочка» узел «DIRECT» лишний (прокси и так подключается напрямую). Оставьте «$cleanHint» или переключите правило в «Приоритет» ($prioHint)",
                                        hopSummary
                                    )
                                )
                            }
                            for (hIdx in 1 until hops.size) {
                                val h = hops[hIdx]
                                if (h.lowercase(Locale.US) in localOnlyNames) {
                                    issues.add(
                                        DesktopYamlValidationIssue(
                                            lineNo,
                                            DesktopYamlIssueSeverity.WARNING,
                                            "Локальный прокси «$h» (127.0.0.1) стоит ${hIdx + 1}-м в цепочке: удалённый узел «${hops[hIdx - 1]}» не достучится до вашего 127.0.0.1. Поставьте «$h» первым или переключите правило в «Приоритет» (PRIO,${hops.joinToString(",")})",
                                            hopSummary
                                        )
                                    )
                                }
                            }
                        }
                    }

                    if (rType == "MATCH") {
                        matchSeen = true
                        val tailRaw = parts.drop(1).filterNot { it.lowercase(Locale.US) in RULE_TRAILING_MODIFIERS }
                        val explicitMode = DesktopRuleMultiHopMode.fromTokenOrNull(tailRaw.firstOrNull())
                        val rawHops = if (explicitMode != null) tailRaw.drop(1) else tailRaw
                        val (rMode, hops) = parseTargetWithMode(tailRaw.joinToString(","))
                        if (hops.isEmpty()) {
                            issues.add(
                                DesktopYamlValidationIssue(
                                    lineNo,
                                    DesktopYamlIssueSeverity.ERROR,
                                    "Не указана цель после MATCH (например, MATCH,DIRECT)",
                                    "MATCH"
                                )
                            )
                        } else {
                            checkMultiHopSemantics(rMode, rawHops, hops)
                            hops.forEach { hop -> if (hop.isNotBlank()) ruleRefs.add(Triple(lineNo, ruleLabel, hop)) }
                        }
                    } else {
                        if (parts.size < 3 || parts[1].isBlank() || parts[2].isBlank()) {
                            issues.add(
                                DesktopYamlValidationIssue(
                                    lineNo,
                                    DesktopYamlIssueSeverity.ERROR,
                                    "Неполный формат правила — ожидается ТИП,ЗНАЧЕНИЕ,ЦЕЛЬ (например, DOMAIN-SUFFIX,example.com,DIRECT)",
                                    body.take(44)
                                )
                            )
                        } else {
                            val tailRaw = parts.drop(2).filterNot { it.lowercase(Locale.US) in RULE_TRAILING_MODIFIERS }
                            val explicitMode = DesktopRuleMultiHopMode.fromTokenOrNull(tailRaw.firstOrNull())
                            val rawHops = if (explicitMode != null) tailRaw.drop(1) else tailRaw
                            val (rMode, hops) = parseTargetWithMode(tailRaw.joinToString(","))
                            if (hops.isEmpty()) {
                                issues.add(
                                    DesktopYamlValidationIssue(
                                        lineNo,
                                        DesktopYamlIssueSeverity.ERROR,
                                        "После режима маршрута не указан прокси (например, ...,PRIO,DIRECT,Proxy1)",
                                        ruleLabel
                                    )
                                )
                            } else {
                                checkMultiHopSemantics(rMode, rawHops, hops)
                                hops.forEach { hop ->
                                    if (hop.isNotBlank()) ruleRefs.add(Triple(lineNo, ruleLabel, hop))
                                }
                            }
                        }
                    }
                } else if (!codePart.startsWith("#")) {
                    issues.add(
                        DesktopYamlValidationIssue(
                            lineNo,
                            DesktopYamlIssueSeverity.ERROR,
                            "В разделе «rules» каждая строка правила должна начинаться с «- »",
                            codePart.take(40)
                        )
                    )
                }
            }
        }

        val knownLower = (definedProxies + definedGroups + builtins).map { it.lowercase(Locale.US) }.toSet()
        for ((lineNo, ruleLabel, target) in ruleRefs) {
            if (target.lowercase(Locale.US) !in knownLower) {
                issues.add(
                    DesktopYamlValidationIssue(
                        lineNo,
                        DesktopYamlIssueSeverity.WARNING,
                        "Прокси или группа «$target» не найдены в разделах «2. Прокси» и «3. Группы» — при запуске пойдёт через DIRECT",
                        ruleLabel
                    )
                )
            }
        }
        return issues.sortedWith(compareBy<DesktopYamlValidationIssue> { it.severity.ordinal }.thenBy { it.line })
    }

    /**
     * Преобразует техническую ошибку парсинга/перезагрузки mihomo (например,
     * «reload parse config.yaml: proxy X is the duplicate name», «proxy 3: REALITY requires TLS»,
     * «yaml: line 42: ...», «Proxy [X] not found») в понятное пояснение с разделом и номером строки
     * в пользовательском config.yaml (а не во временном runtime-конфиге).
     */
    fun explainMihomoConfigError(
        rawError: String,
        userYaml: String,
        runtimeYaml: String = userYaml
    ): DesktopMihomoErrorDiagnosis {
        val cleanRaw = rawError.replace("\r\n", "\n").trim()
        if (cleanRaw.isEmpty()) {
            return DesktopMihomoErrorDiagnosis("Неизвестная ошибка конфигурации ядра mihomo")
        }
        val stripped = cleanRaw
            .replace(Regex("""^(?:reload\s+)?(?:parse\s+config\.yaml\s*:\s*)+""", RegexOption.IGNORE_CASE), "")
            .trim()
        val userLines = userYaml.replace("\r\n", "\n").split("\n")
        val runtimeLines = runtimeYaml.replace("\r\n", "\n").split("\n")

        fun sectionTitleForLine(lines: List<String>, oneBasedLine: Int): String {
            var sec = "1. База"
            val limit = oneBasedLine.coerceAtMost(lines.size)
            for (i in 0 until limit) {
                val l = lines[i]
                val t = l.trim()
                if (l.isNotEmpty() && l[0] != ' ' && l[0] != '\t' && !t.startsWith("#") && t.contains(":")) {
                    val key = t.substringBefore(":").trim().lowercase(Locale.US)
                    sec = when (key) {
                        "proxies", "proxy-providers" -> "2. Прокси"
                        "proxy-groups", "rules", "rule-providers" -> "3. Группы и правила"
                        else -> if (sec == "1. База") "1. База" else sec
                    }
                }
            }
            return sec
        }

        fun snippetAt(lines: List<String>, oneBasedLine: Int): String =
            lines.getOrNull(oneBasedLine - 1)?.trim()?.take(80).orEmpty()

        fun stripQuotes(v: String): String =
            v.trim().removeSurrounding("\"").removeSurrounding("'").trim()

        data class NamedDecl(val name: String, val line: Int, val section: String, val isGroup: Boolean)

        fun collectNamedDecls(lines: List<String>): List<NamedDecl> {
            val out = mutableListOf<NamedDecl>()
            var sec = ""
            for (idx in lines.indices) {
                val raw = lines[idx]
                val t = raw.trim()
                if (t.isEmpty() || t.startsWith("#")) continue
                if (raw[0] != ' ' && raw[0] != '\t' && t.contains(":")) {
                    sec = t.substringBefore(":").trim().lowercase(Locale.US)
                    continue
                }
                if (sec == "proxies" || sec == "proxy-groups") {
                    val m = Regex("""^-\s*(?:\{\s*)?name\s*:\s*([^,}#]+)""").find(t)
                        ?: Regex("""^name\s*:\s*([^,}#]+)""").find(t)
                    if (m != null) {
                        val nm = stripQuotes(m.groupValues[1])
                        if (nm.isNotBlank()) {
                            out.add(
                                NamedDecl(
                                    name = nm,
                                    line = idx + 1,
                                    section = if (sec == "proxies") "2. Прокси" else "3. Группы и правила",
                                    isGroup = sec == "proxy-groups"
                                )
                            )
                        }
                    }
                }
            }
            return out
        }

        fun findRuleLinesMentioningHops(lines: List<String>, hops: List<String>): List<Int> {
            if (hops.isEmpty()) return emptyList()
            val expectedLower = hops.map { it.trim().lowercase(Locale.US) }.filter { it.isNotEmpty() }
            if (expectedLower.isEmpty()) return emptyList()
            val found = mutableListOf<Int>()
            var inRules = false
            for (idx in lines.indices) {
                val raw = lines[idx]
                val t = raw.trim()
                if (t.isEmpty() || t.startsWith("#")) continue
                if (raw[0] != ' ' && raw[0] != '\t' && t.contains(":")) {
                    inRules = t.startsWith("rules:")
                    continue
                }
                if (!inRules || !t.startsWith("-")) continue
                val body = stripQuotes(t.removePrefix("-").trim())
                val parts = splitTopLevelCommas(body).map { it.trim() }
                val rType = parts.firstOrNull().orEmpty().uppercase(Locale.US)
                val targetStart = if (rType == "MATCH") 1 else 2
                if (parts.size <= targetStart) continue
                val tailRaw = parts.drop(targetStart).filterNot { it.equals("no-resolve", true) || it.equals("src", true) }
                val parsedHops = parseTargetWithMode(tailRaw.joinToString(",")).second.map { it.lowercase(Locale.US) }
                if (parsedHops == expectedLower ||
                    (parsedHops.size >= expectedLower.size && parsedHops.take(expectedLower.size) == expectedLower)
                ) {
                    found.add(idx + 1)
                }
            }
            return found
        }

        fun findLinesReferencingTarget(lines: List<String>, targetName: String): List<Int> {
            val wantLower = targetName.trim().lowercase(Locale.US)
            if (wantLower.isEmpty()) return emptyList()
            val found = mutableListOf<Int>()
            var sec = ""
            for (idx in lines.indices) {
                val raw = lines[idx]
                val t = raw.trim()
                if (t.isEmpty() || t.startsWith("#")) continue
                if (raw[0] != ' ' && raw[0] != '\t' && t.contains(":")) {
                    sec = t.substringBefore(":").trim().lowercase(Locale.US)
                    continue
                }
                if (sec == "rules" && t.startsWith("-")) {
                    val body = stripQuotes(t.removePrefix("-").trim())
                    val parts = splitTopLevelCommas(body).map { it.trim() }
                    val rType = parts.firstOrNull().orEmpty().uppercase(Locale.US)
                    val targetStart = if (rType == "MATCH") 1 else 2
                    if (parts.size > targetStart) {
                        val tailRaw = parts.drop(targetStart).filterNot { it.equals("no-resolve", true) || it.equals("src", true) }
                        val hops = parseTargetWithMode(tailRaw.joinToString(",")).second
                        if (hops.any { it.equals(wantLower, ignoreCase = true) }) {
                            found.add(idx + 1)
                        }
                    }
                } else if (sec == "proxy-groups" && t.startsWith("-")) {
                    val item = stripQuotes(t.removePrefix("-").substringBefore("#").trim())
                    if (item.equals(wantLower, ignoreCase = true)) {
                        found.add(idx + 1)
                    }
                }
            }
            return found
        }

        val userDecls = collectNamedDecls(userLines)

        // 1. Дубликат имени прокси или прокси-группы: "proxy <name> is the duplicate name" / "proxy group <name> is the duplicate name"
        val dupRx = Regex("""(?:proxy\s+group|proxy)\s+(.+?)\s+is\s+the\s+duplicate\s+name""", RegexOption.IGNORE_CASE)
        dupRx.find(stripped)?.let { m ->
            val dupName = stripQuotes(m.groupValues[1])
            val matches = userDecls.filter { it.name.equals(dupName, ignoreCase = true) }
            val isSynthetic = dupName.startsWith("Цепочка ·") || dupName.startsWith("Приоритет ·")
            val synthRuleLines = if (isSynthetic) {
                val hopsStr = dupName
                    .removePrefix("Цепочка ·")
                    .removePrefix("Приоритет ·")
                    .replace(Regex("""\s+#\d+$"""), "")
                    .trim()
                val hops = hopsStr.split(Regex("""\s*(?:»>|»|\|)\s*""")).map { it.trim() }.filter { it.isNotEmpty() }
                findRuleLinesMentioningHops(userLines, hops)
            } else emptyList()

            val primaryLine = when {
                matches.size >= 2 -> matches[1].line
                matches.size == 1 -> matches[0].line
                synthRuleLines.isNotEmpty() -> synthRuleLines.first()
                else -> null
            }
            val msg = when {
                matches.size >= 2 -> {
                    val locs = matches.take(4).joinToString(", ") { "стр. ${it.line} (${it.section})" }
                    "Дубликат имени «$dupName»: встречается в $locs — переименуйте или удалите лишнюю запись"
                }
                matches.size == 1 && synthRuleLines.isNotEmpty() -> {
                    val ruleLocs = synthRuleLines.take(3).joinToString(", ") { "стр. $it" }
                    "Конфликт имени «$dupName»: объявлено в стр. ${matches[0].line} (${matches[0].section}) и совпадает с автоцепочкой из правил ($ruleLocs)"
                }
                synthRuleLines.isNotEmpty() -> {
                    val ruleLocs = synthRuleLines.take(3).joinToString(", ") { "стр. $it" }
                    val preview = snippetAt(userLines, synthRuleLines.first())
                    val tail = if (preview.isNotEmpty()) " («$preview»)" else ""
                    "Дубликат автоцепочки «$dupName» из правил (раздел 3. Группы и правила, $ruleLocs$tail)"
                }
                matches.size == 1 -> {
                    "Дубликат имени «$dupName» (стр. ${matches[0].line}, ${matches[0].section}) — совпадает с другой записью в runtime-конфиге"
                }
                else -> {
                    "Дубликат имени прокси/группы «$dupName» в конфиге — проверьте разделы «2. Прокси» и «3. Группы и правила»"
                }
            }
            return DesktopMihomoErrorDiagnosis(msg, primaryLine, cleanRaw)
        }

        // 2. Ссылка на несуществующий прокси/группу: "Proxy [X] not found" / "proxy X not found"
        val notFoundRx = Regex("""(?:proxy|group)\s*(?:\[([^\]]+)\]|"([^"]+)"|'([^']+)'|([^\s:]+))\s+(?:not\s+found|does\s+not\s+exist)""", RegexOption.IGNORE_CASE)
        notFoundRx.find(stripped)?.let { m ->
            val missing = (1..4).firstNotNullOfOrNull { idx -> m.groupValues.getOrNull(idx)?.takeIf { it.isNotBlank() } }?.trim().orEmpty()
            if (missing.isNotEmpty()) {
                val refLines = findLinesReferencingTarget(userLines, missing)
                val firstLine = refLines.firstOrNull()
                val modHint = if (missing.lowercase(Locale.US) in setOf("wdtt", "byedpi", "tg-ws", "zapret")) {
                    " (возможно, модуль «$missing» выключен на Главной)"
                } else ""
                val msg = if (firstLine != null) {
                    val locs = refLines.take(3).joinToString(", ") { "стр. $it" }
                    val sec = sectionTitleForLine(userLines, firstLine)
                    val preview = snippetAt(userLines, firstLine)
                    val tail = if (preview.isNotEmpty()) " («$preview»)" else ""
                    "Не найден прокси/группа «$missing»$modHint — используется в $sec ($locs$tail)"
                } else {
                    "Не найден прокси/группа «$missing»$modHint — проверьте, что он не отключён в «2. Прокси» или «3. Группы и правила»"
                }
                return DesktopMihomoErrorDiagnosis(msg, firstLine, cleanRaw)
            }
        }

        // 3. Ошибка конкретного прокси/группы по индексу (0-based): "proxy 3: REALITY requires TLS" / "proxy group 1: ..."
        val indexedRx = Regex("""^(proxy\s+group|proxy)\s+(\d+)\s*:\s*(.+)$""", RegexOption.IGNORE_CASE)
        indexedRx.find(stripped)?.let { m ->
            val isGroup = m.groupValues[1].contains("group", ignoreCase = true)
            val idx0 = m.groupValues[2].toIntOrNull()
            val reason = m.groupValues[3].trim()
            if (idx0 != null) {
                val rtDecls = collectNamedDecls(runtimeLines).filter { it.isGroup == isGroup }
                val rtMatch = rtDecls.getOrNull(idx0)
                val userMatch = rtMatch?.let { rt ->
                    userDecls.firstOrNull { it.isGroup == isGroup && it.name.equals(rt.name, ignoreCase = true) }
                } ?: userDecls.filter { it.isGroup == isGroup }.getOrNull(idx0)
                val kindLabel = if (isGroup) "Группа" else "Прокси"
                val secLabel = if (isGroup) "3. Группы и правила" else "2. Прокси"
                val resolvedName = userMatch?.name ?: rtMatch?.name
                val lineNo = userMatch?.line
                val msg = when {
                    resolvedName != null && lineNo != null ->
                        "$kindLabel «$resolvedName» (стр. $lineNo, $secLabel): $reason"
                    resolvedName != null ->
                        "$kindLabel «$resolvedName» ($secLabel): $reason"
                    else ->
                        "$kindLabel #${idx0 + 1} ($secLabel): $reason"
                }
                return DesktopMihomoErrorDiagnosis(msg, lineNo, cleanRaw)
            }
        }

        // 4. Ошибка YAML с номером строки: "yaml: line 42: ..." / "line 42: ..."
        val yamlLineRx = Regex("""(?:yaml:\s*)?line\s+(\d+)\s*:\s*(.+)""", RegexOption.IGNORE_CASE)
        yamlLineRx.find(stripped)?.let { m ->
            val rtLineNo = m.groupValues[1].toIntOrNull()
            val reason = m.groupValues[2].lines().firstOrNull()?.trim().orEmpty()
            if (rtLineNo != null && rtLineNo > 0) {
                val rtText = runtimeLines.getOrNull(rtLineNo - 1)?.trim().orEmpty()
                val mappedUserLine = if (rtText.isNotEmpty()) {
                    userLines.indexOfFirst { it.trim() == rtText }.takeIf { it >= 0 }?.plus(1)
                } else null
                val finalLine = mappedUserLine ?: rtLineNo.coerceAtMost(userLines.size.coerceAtLeast(1))
                val sec = sectionTitleForLine(userLines, finalLine)
                val preview = snippetAt(userLines, finalLine)
                val tail = if (preview.isNotEmpty()) " («$preview»)" else ""
                val msg = "Ошибка синтаксиса YAML (стр. $finalLine, $sec): $reason$tail"
                return DesktopMihomoErrorDiagnosis(msg, finalLine, cleanRaw)
            }
        }

        // 5. Ошибка правила: "rules[12] ..." / "rule 12: ..." / "unsupported rule type ..."
        val ruleIdxRx = Regex("""rules?(?:\[(\d+)\]|\s+(\d+))\s*[:\-]\s*(.+)""", RegexOption.IGNORE_CASE)
        ruleIdxRx.find(stripped)?.let { m ->
            val rIdx = (m.groupValues[1].ifEmpty { m.groupValues[2] }).toIntOrNull()
            val reason = m.groupValues[3].trim()
            if (rIdx != null) {
                val rtRules = mutableListOf<String>()
                var inR = false
                for (l in runtimeLines) {
                    val t = l.trim()
                    if (t.isEmpty() || t.startsWith("#")) continue
                    if (l[0] != ' ' && l[0] != '\t' && t.contains(":")) { inR = t.startsWith("rules:"); continue }
                    if (inR && t.startsWith("-")) rtRules.add(t)
                }
                val targetRuleText = rtRules.getOrNull(rIdx).orEmpty()
                val userRuleLine = if (targetRuleText.isNotEmpty()) {
                    userLines.indexOfFirst { it.trim() == targetRuleText }.takeIf { it >= 0 }?.plus(1)
                } else null
                val msg = if (userRuleLine != null) {
                    "Ошибка в правиле (стр. $userRuleLine, 3. Группы и правила): $reason («${targetRuleText.take(70)}»)"
                } else {
                    "Ошибка в правиле #${rIdx + 1} (3. Группы и правила): $reason"
                }
                return DesktopMihomoErrorDiagnosis(msg, userRuleLine, cleanRaw)
            }
        }

        // 6. Fallback: подсветим первую найденную ошибку валидатора userYaml, если она есть
        val firstErr = validateYaml(userYaml).firstOrNull { it.severity == DesktopYamlIssueSeverity.ERROR }
        return if (firstErr != null) {
            val sec = sectionTitleForLine(userLines, firstErr.line)
            val subj = if (firstErr.subject.isNotBlank()) "[${firstErr.subject}] " else ""
            DesktopMihomoErrorDiagnosis(
                userMessage = "$stripped · вероятная причина: стр. ${firstErr.line} ($sec) — $subj${firstErr.message}",
                primaryLine = firstErr.line,
                detail = cleanRaw
            )
        } else {
            DesktopMihomoErrorDiagnosis(stripped.ifEmpty { cleanRaw }, null, cleanRaw)
        }
    }

    private fun ipv4ToLong(ip: String): Long? {
        val parts = ip.trim().split(".")
        if (parts.size != 4) return null
        var acc = 0L
        for (p in parts) {
            val n = p.toIntOrNull() ?: return null
            if (n !in 0..255) return null
            acc = (acc shl 8) or n.toLong()
        }
        return acc
    }

    private fun matchIpv4Cidr(ip: String, cidr: String): Boolean {
        val ipVal = ipv4ToLong(ip) ?: return false
        val parts = cidr.trim().split("/")
        val netVal = ipv4ToLong(parts.firstOrNull().orEmpty()) ?: return false
        val prefix = parts.getOrNull(1)?.toIntOrNull() ?: 32
        if (prefix !in 0..32) return false
        val mask = if (prefix == 0) 0L else (0xFFFFFFFFL shl (32 - prefix)) and 0xFFFFFFFFL
        return (ipVal and mask) == (netVal and mask)
    }

    /** Симулирует маршрутизацию домена или IP по текущему config.yaml и режиму маршрутизации. */
    fun simulateRoute(
        yaml: String,
        rawAddress: String,
        routingMode: DesktopRoutingMode,
        globalGroup: String,
        globalChain: List<String>,
        liveGroups: List<DesktopProxyGroupLive> = emptyList(),
        priorityMode: Boolean = false
    ): DesktopSimulatedRoute = runCatching {
        simulateRouteInternal(yaml, rawAddress, routingMode, globalGroup, globalChain, liveGroups, priorityMode)
    }.getOrElse {
        val safeHost = rawAddress.trim().take(80).ifBlank { "invalid" }
        DesktopSimulatedRoute(safeHost, "Ошибка разбора", "DIRECT", listOf("DIRECT"))
    }

    private fun simulateRouteInternal(
        yaml: String,
        rawAddress: String,
        routingMode: DesktopRoutingMode,
        globalGroup: String,
        globalChain: List<String>,
        liveGroups: List<DesktopProxyGroupLive> = emptyList(),
        priorityMode: Boolean = false
    ): DesktopSimulatedRoute {
        val cleanInput = rawAddress.trim()
            .trim { it == '"' || it == '\'' || it == '{' || it == '}' || it == '[' || it == ']' || it == '(' || it == ')' || it == ',' || it == ';' }
            .removePrefix("https://")
            .removePrefix("http://")
            .substringBefore("/")
            .substringBefore("?")
            .substringBefore("#")
            .trim()
        val hostOnly = if (cleanInput.contains(":") && !cleanInput.startsWith("[") && cleanInput.count { it == ':' } == 1) {
            cleanInput.substringBefore(":")
        } else {
            cleanInput.removePrefix("[").substringBefore("]")
        }
        val hostLower = hostOnly.lowercase(Locale.US)
        val isIpv4 = ipv4ToLong(hostOnly) != null

        val liveMap = liveGroups.associateBy({ it.name }, { it.now })
        val liveMapLower = liveGroups.associateBy({ it.name.trim().lowercase(Locale.US) }, { it.now })
        val staticGroupFirst = linkedMapOf<String, String>()
        run {
            var inGroups = false
            var curGroup = ""
            var inMembers = false
            for (line in normalizeYaml(yaml).lines()) {
                val t = line.trim()
                if (t.isEmpty() || t.startsWith("#")) continue
                if (line[0] != ' ' && line[0] != '\t') {
                    inGroups = t.startsWith("proxy-groups:")
                    curGroup = ""
                    inMembers = false
                    continue
                }
                if (!inGroups) continue
                val nm = Regex("""^-\s*(?:\{\s*)?name\s*:\s*([^,}]+)""").find(t)
                if (nm != null) {
                    curGroup = nm.groupValues[1].trim().removeSurrounding("\"").removeSurrounding("'")
                    inMembers = false
                    continue
                }
                if (t.startsWith("proxies:")) {
                    inMembers = true
                    val inline = t.substringAfter("[").substringBefore("]", "")
                    if (inline.isNotBlank() && curGroup.isNotBlank()) {
                        val first = inline.split(",").firstOrNull()?.trim()?.removeSurrounding("\"")?.removeSurrounding("'").orEmpty()
                        if (first.isNotBlank()) staticGroupFirst.putIfAbsent(curGroup, first)
                        inMembers = false
                    }
                    continue
                }
                if (inMembers && t.startsWith("-") && curGroup.isNotBlank()) {
                    val m = t.removePrefix("-").trim().removeSurrounding("\"").removeSurrounding("'")
                    if (m.isNotBlank()) {
                        staticGroupFirst.putIfAbsent(curGroup, m)
                        inMembers = false
                    }
                } else if (t.contains(":")) {
                    inMembers = false
                }
            }
        }

        fun expandChain(target: String): List<String> {
            val out = mutableListOf<String>()
            var cur = target.trim().ifBlank { "DIRECT" }
            val visited = HashSet<String>()
            while (cur.isNotBlank() && visited.add(cur)) {
                out.add(cur)
                val next = liveMap[cur]?.takeIf { it.isNotBlank() }
                    ?: liveMapLower[cur.lowercase(Locale.US)]?.takeIf { it.isNotBlank() }
                    ?: staticGroupFirst[cur]
                if (next.isNullOrBlank() || next == cur) break
                cur = next
            }
            return out
        }

        fun resolveMultiHopTarget(
            ruleMode: DesktopRuleMultiHopMode,
            hops: List<String>,
            ruleType: String = "",
            ruleValue: String = ""
        ): Pair<String, List<String>> {
            val cleanHops = hops.filter { it.isNotBlank() }
            if (cleanHops.isEmpty()) return "DIRECT" to listOf("DIRECT")
            if (cleanHops.size == 1) {
                val single = cleanHops.first()
                return single to expandChain(single)
            }
            val effectivePriority = when (ruleMode) {
                DesktopRuleMultiHopMode.PRIO -> true
                DesktopRuleMultiHopMode.CHAIN -> false
                DesktopRuleMultiHopMode.DEFAULT -> priorityMode
            }
            return if (effectivePriority) {
                val probeDomain = resolveDesktopPrioProbeSpec(ruleType, ruleValue, true)?.first
                val basePrioName = "Приоритет · " + cleanHops.joinToString(" | ")
                val domainPrioName = if (probeDomain != null) "$basePrioName ($probeDomain)" else null
                val prioName = domainPrioName ?: basePrioName
                val liveSelected = (if (domainPrioName != null) {
                    liveMap[domainPrioName]?.takeIf { it.isNotBlank() }
                        ?: liveMapLower[domainPrioName.lowercase(Locale.US)]?.takeIf { it.isNotBlank() }
                } else null)
                    ?: liveMap[basePrioName]?.takeIf { it.isNotBlank() }
                    ?: liveMapLower[basePrioName.lowercase(Locale.US)]?.takeIf { it.isNotBlank() }
                    ?: cleanHops.first()
                val branch = expandChain(liveSelected)
                prioName to (listOf(prioName) + branch)
            } else {
                cleanHops.first() to cleanHops
            }
        }

        if (routingMode == DesktopRoutingMode.DIRECT) {
            return DesktopSimulatedRoute(hostOnly, "Режим Direct", "DIRECT", listOf("DIRECT"))
        }
        if (routingMode == DesktopRoutingMode.GLOBAL) {
            val hops = globalChain.filter { it.isNotBlank() }
            val target = when {
                hops.isNotEmpty() -> hops.joinToString(" → ")
                globalGroup.isNotBlank() -> globalGroup
                else -> "GLOBAL"
            }
            val chain = if (hops.size >= 2) hops else expandChain(target)
            return DesktopSimulatedRoute(hostOnly, "Режим Global", chain.firstOrNull() ?: target, chain)
        }

        // Режим Rule: сканируем активные правила сверху вниз
        var inRules = false
        for (line in normalizeYaml(yaml).lines()) {
            val t = line.trim()
            if (t.isEmpty() || t.startsWith("#")) continue
            if (line[0] != ' ' && line[0] != '\t') {
                inRules = t.startsWith("rules:")
                continue
            }
            if (!inRules || !t.startsWith("-")) continue
            val body = t.removePrefix("-").trim().removeSurrounding("\"").removeSurrounding("'")
            val parts = body.split(",").map { it.trim() }
            val rType = parts.firstOrNull().orEmpty().uppercase(Locale.US)
            if (rType == "MATCH") {
                val (rMode, tail) = parseTargetWithMode(parts.drop(1).joinToString(","))
                val (target, chain) = resolveMultiHopTarget(rMode, tail, rType, "")
                return DesktopSimulatedRoute(hostOnly, "MATCH", target, chain)
            }
            if (parts.size < 3) continue
            val rVal = parts[1]
            val rValLower = rVal.lowercase(Locale.US)
            val (rMode, tail) = parseTargetWithMode(parts.drop(2).joinToString(","))
            val matched = when (rType) {
                "DOMAIN" -> hostLower == rValLower
                "DOMAIN-SUFFIX" -> hostLower == rValLower || hostLower.endsWith(".$rValLower")
                "DOMAIN-KEYWORD" -> rValLower.isNotEmpty() && hostLower.contains(rValLower)
                "DOMAIN-REGEX" -> runCatching { Regex(rVal, RegexOption.IGNORE_CASE).containsMatchIn(hostOnly) }.getOrDefault(false)
                "IP-CIDR" -> isIpv4 && matchIpv4Cidr(hostOnly, rVal)
                "IP-CIDR6" -> !isIpv4 && hostLower.contains(":") && hostLower.startsWith(rValLower.substringBefore("/").trimEnd(':'))
                "GEOIP" -> (rValLower == "private" || rValLower == "lan") && isIpv4 && (
                    matchIpv4Cidr(hostOnly, "10.0.0.0/8") ||
                        matchIpv4Cidr(hostOnly, "172.16.0.0/12") ||
                        matchIpv4Cidr(hostOnly, "192.168.0.0/16") ||
                        matchIpv4Cidr(hostOnly, "127.0.0.0/8")
                    )
                else -> false
            }
            if (matched) {
                val (target, chain) = resolveMultiHopTarget(rMode, tail, rType, rVal)
                return DesktopSimulatedRoute(hostOnly, "$rType,$rVal", target, chain)
            }
        }
        return DesktopSimulatedRoute(hostOnly, "По умолчанию (DIRECT)", "DIRECT", listOf("DIRECT"))
    }

    private val TWO_PART_PSL = setOf(
        "co.uk", "org.uk", "ac.uk", "gov.uk", "me.uk",
        "com.au", "net.au", "org.au", "com.br", "com.tr",
        "com.cn", "net.cn", "org.cn", "co.jp", "ne.jp", "or.jp",
        "co.kr", "com.tw", "com.hk", "com.sg", "com.ua", "org.ua", "net.ua",
        "co.za", "co.in", "net.in", "org.in", "com.mx", "com.ar", "co.il",
        "org.ru", "net.ru", "com.ru", "pp.ru", "msk.ru", "spb.ru"
    )
    private val SHARED_HOST_PARENTS = setOf(
        "amazonaws.com", "cloudfront.net", "herokuapp.com", "appspot.com",
        "workers.dev", "pages.dev", "github.io", "gitlab.io",
        "googleusercontent.com", "azurewebsites.net", "vercel.app",
        "netlify.app", "firebaseapp.com", "web.app", "blogspot.com",
        "wordpress.com", "tumblr.com"
    )
    private val UDP_QUIC_LOG_ERROR_HINTS = listOf(
        "i/o timeout", "context deadline exceeded", "connection refused",
        "eof", "reset", "broken pipe", "closed network connection", "handshake"
    )
    private val UDP_QUIC_LOG_HOST_RX = Regex("""(?:-->|to)\s+([A-Za-z0-9.-]+):443(?:\b|\s|$)""")

    fun extractSuggestedDomainSuffix(rawHost: String): String {
        val clean = rawHost.trim()
            .removePrefix("https://")
            .removePrefix("http://")
            .substringBefore("/")
            .substringBefore(":")
            .trim()
            .lowercase(Locale.US)
            .removeSuffix(".")
            .removePrefix(".")
        if (clean.isEmpty() || !clean.contains('.')) return ""
        if (clean == "localhost" || clean.endsWith(".lan") || clean.endsWith(".local") ||
            clean.endsWith(".arpa") || clean.endsWith(".internal") ||
            clean.startsWith("198.18.") || clean.startsWith("198.19.") ||
            clean.startsWith("127.") || clean.startsWith("10.") || clean.startsWith("192.168.")
        ) return ""
        if (ipv4ToLong(clean) != null || clean.contains(':')) return ""
        if (clean.startsWith("stun.") || clean.startsWith("ntp.") ||
            clean in setOf("dns.google", "dns.quad9.net", "one.one.one.one", "cloudflare-dns.com")
        ) return ""
        val labels = clean.split('.').filter { it.isNotEmpty() }
        if (labels.size < 2) return ""
        val lastTwo = "${labels[labels.size - 2]}.${labels[labels.size - 1]}"
        return when {
            labels.size >= 3 && (lastTwo in TWO_PART_PSL || lastTwo in SHARED_HOST_PARENTS) ->
                "${labels[labels.size - 3]}.$lastTwo"
            else -> lastTwo
        }
    }

    fun hasUdp443RejectRule(yaml: String, suffix: String): Boolean {
        val clean = suffix.trim().lowercase(Locale.US).removePrefix(".").removeSuffix(".")
        if (clean.isEmpty()) return false
        val rules = extractAllRules(yaml)
        val domainSuffixRx = Regex("""\(\s*DOMAIN-SUFFIX\s*,\s*([^)\s]+)\s*\)""", RegexOption.IGNORE_CASE)
        val domainExactRx = Regex("""\(\s*DOMAIN\s*,\s*([^)\s]+)\s*\)""", RegexOption.IGNORE_CASE)
        val domainKwRx = Regex("""\(\s*DOMAIN-KEYWORD\s*,\s*([^)\s]+)\s*\)""", RegexOption.IGNORE_CASE)
        return rules.any { r ->
            if (!r.enabled || !r.type.equals("AND", ignoreCase = true)) return@any false
            val targetUpper = parseTargetWithMode(r.target).second.firstOrNull().orEmpty().uppercase(Locale.US)
            if (targetUpper != "REJECT" && targetUpper != "REJECT-DROP") return@any false
            val exprUpper = r.value.uppercase(Locale.US).replace(" ", "")
            if (!exprUpper.contains("(NETWORK,UDP)") || !exprUpper.contains("(DST-PORT,443)")) return@any false
            val sMatches = domainSuffixRx.findAll(r.value).map { it.groupValues[1].trim().lowercase(Locale.US).removePrefix(".") }.toList()
            val dMatches = domainExactRx.findAll(r.value).map { it.groupValues[1].trim().lowercase(Locale.US).removePrefix(".") }.toList()
            val kMatches = domainKwRx.findAll(r.value).map { it.groupValues[1].trim().lowercase(Locale.US) }.toList()
            if (sMatches.isEmpty() && dMatches.isEmpty() && kMatches.isEmpty()) return@any true
            sMatches.any { s -> clean == s || clean.endsWith(".$s") } ||
                dMatches.any { d -> clean == d } ||
                kMatches.any { k -> k.isNotEmpty() && clean.contains(k) }
        }
    }

    fun insertUdp443RejectRule(yaml: String, suffix: String): Pair<String, Boolean> {
        val clean = suffix.trim().lowercase(Locale.US).removePrefix(".").removeSuffix(".")
        if (clean.isEmpty()) return yaml to false
        if (hasUdp443RejectRule(yaml, clean)) return yaml to false
        val newLine = "  - AND,((NETWORK,UDP),(DST-PORT,443),(DOMAIN-SUFFIX,$clean)),REJECT"
        val normalized = yaml.replace("\r\n", "\n")
        val lines = normalized.split("\n").toMutableList()
        var inRules = false
        var rulesHeaderIdx = -1
        var rulesEndIdx = lines.size
        var firstMatchingDomainIdx = -1
        var firstNonLoopGuardRuleIdx = -1
        var matchIdx = -1
        val loopGuardNames = LOOP_GUARD_RULES.map { it.substringBefore(",").trim().lowercase(Locale.US) }.toSet()

        for (i in lines.indices) {
            val line = lines[i]
            val t = line.trim()
            val isTop = line.isNotEmpty() && line[0] != ' ' && line[0] != '\t' && !t.startsWith("#") && t.contains(":")
            if (isTop) {
                if (t.startsWith("rules:")) {
                    inRules = true
                    rulesHeaderIdx = i
                } else if (inRules) {
                    rulesEndIdx = i
                    break
                }
                continue
            }
            if (!inRules) continue
            val parsed = parseRuleLine(line, i) ?: continue
            if (!parsed.enabled) continue
            if (parsed.type == "MATCH" && matchIdx < 0) matchIdx = i
            if (parsed.type == "AND") continue
            val targetHops = parseTargetWithMode(parsed.target).second
            val isDirectOnly = targetHops.all { it.equals("DIRECT", true) }
            val isLoopGuardProc = parsed.type == "PROCESS-NAME" && isDirectOnly && parsed.value.lowercase(Locale.US) in loopGuardNames
            if (!isLoopGuardProc && firstNonLoopGuardRuleIdx < 0) {
                if (parsed.type in setOf("GEOSITE", "RULE-SET", "PROCESS-NAME", "PROCESS-PATH", "IP-CIDR", "GEOIP", "DST-PORT") && !isDirectOnly) {
                    firstNonLoopGuardRuleIdx = i
                }
            }
            val vLower = parsed.value.trim().lowercase(Locale.US).removeSuffix(".")
            val matchesDomain = when (parsed.type) {
                "DOMAIN" -> vLower == clean || vLower.endsWith(".$clean")
                "DOMAIN-SUFFIX" -> clean == vLower || clean.endsWith(".$vLower") || vLower.endsWith(".$clean")
                "DOMAIN-KEYWORD" -> vLower.isNotEmpty() && clean.contains(vLower)
                else -> false
            }
            if (matchesDomain && firstMatchingDomainIdx < 0) {
                firstMatchingDomainIdx = i
            }
        }

        val insertAt = when {
            firstMatchingDomainIdx >= 0 && firstNonLoopGuardRuleIdx >= 0 -> minOf(firstMatchingDomainIdx, firstNonLoopGuardRuleIdx)
            firstMatchingDomainIdx >= 0 -> firstMatchingDomainIdx
            firstNonLoopGuardRuleIdx >= 0 -> firstNonLoopGuardRuleIdx
            matchIdx >= 0 -> matchIdx
            rulesHeaderIdx >= 0 -> rulesEndIdx.coerceIn(rulesHeaderIdx + 1, lines.size)
            else -> -1
        }
        if (insertAt >= 0) {
            lines.add(insertAt, newLine)
            return lines.joinToString("\n") to true
        }
        val suffixJoin = if (normalized.isBlank() || normalized.endsWith("\n")) "" else "\n"
        return (normalized + suffixJoin + "rules:\n$newLine\n  - MATCH,DIRECT\n") to true
    }

    fun normalizeQuicDomain(raw: String): String {
        val cleaned = raw.trim()
            .removePrefix("https://")
            .removePrefix("http://")
            .substringBefore('/')
            .substringBefore(':')
            .trim()
            .lowercase(Locale.US)
            .removePrefix("*.")
            .removePrefix("+.")
            .removePrefix(".")
            .removeSuffix(".")
        if (cleaned.isEmpty() || !cleaned.contains('.')) return ""
        if (cleaned.any { !(it in 'a'..'z' || it in '0'..'9' || it == '.' || it == '-') }) return ""
        return cleaned
    }

    fun hasGlobalUdp443RejectRule(yaml: String): Boolean {
        val lines = yaml.replace("\r\n", "\n").split("\n")
        var inRules = false
        for (line in lines) {
            val t = line.trim()
            val isTop = line.isNotEmpty() && line[0] != ' ' && line[0] != '\t' && !t.startsWith("#")
            if (isTop) {
                inRules = t.startsWith("rules:")
                continue
            }
            if (!inRules || !t.startsWith("-")) continue
            val item = t.removePrefix("-").trim().trim('"', '\'')
            val up = item.uppercase(Locale.US)
            val isReject = up.endsWith(",REJECT") || up.endsWith(",REJECT-DROP")
            if (!isReject || !up.startsWith("AND,")) continue
            if (up.contains("NETWORK,UDP") && up.contains("DST-PORT,443") &&
                !up.contains("DOMAIN-SUFFIX,") && !up.contains("DOMAIN,") && !up.contains("DOMAIN-KEYWORD,")
            ) {
                return true
            }
        }
        return false
    }

    fun buildManagedQuicRuleLines(
        mode: DesktopQuicBlockMode,
        domains: List<String>,
        excludes: List<String>,
        existingYaml: String = ""
    ): List<String> {
        return when (mode) {
            DesktopQuicBlockMode.OFF -> emptyList()
            DesktopQuicBlockMode.ALL -> {
                if (existingYaml.isNotBlank() && hasGlobalUdp443RejectRule(existingYaml)) return emptyList()
                val cleanExcludes = excludes.map { normalizeQuicDomain(it) }.filter { it.isNotEmpty() }.distinct()
                if (cleanExcludes.isEmpty()) {
                    listOf("AND,((NETWORK,UDP),(DST-PORT,443)),REJECT")
                } else {
                    val notClauses = cleanExcludes.joinToString(",") { "(NOT,((DOMAIN-SUFFIX,$it)))" }
                    listOf("AND,((NETWORK,UDP),(DST-PORT,443),$notClauses),REJECT")
                }
            }
            DesktopQuicBlockMode.SELECTED -> {
                domains.map { normalizeQuicDomain(it) }
                    .filter { it.isNotEmpty() }
                    .distinct()
                    .filter { d -> existingYaml.isBlank() || !hasUdp443RejectRule(existingYaml, d) }
                    .map { d -> "AND,((NETWORK,UDP),(DST-PORT,443),(DOMAIN-SUFFIX,$d)),REJECT" }
            }
        }
    }

    private fun isPreQuicBoundaryRule(ruleItem: String): Boolean {
        val up = ruleItem.trim().trim('"', '\'').uppercase(Locale.US)
        if (!up.endsWith(",DIRECT") && !up.endsWith(",DIRECT,NO-RESOLVE")) return false
        if (up.startsWith("GEOIP,PRIVATE,") || up.startsWith("GEOIP,LAN,")) return true
        if (up.startsWith("IP-CIDR,127.") || up.startsWith("IP-CIDR,10.") ||
            up.startsWith("IP-CIDR,192.168.") || up.startsWith("IP-CIDR,172.16.") ||
            up.startsWith("IP-CIDR,169.254.") || up.startsWith("IP-CIDR6,::1/") ||
            up.startsWith("IP-CIDR6,FC00:") || up.startsWith("IP-CIDR6,FE80:")
        ) return true
        if (up.startsWith("PROCESS-NAME,") || up.startsWith("PROCESS-NAME-REGEX,")) {
            val proc = up.substringAfter(",").substringBefore(",").trim()
            val loopNames = setOf(
                "CIADPI", "CIADPI.EXE", "PWDTT", "PWDTT.EXE",
                "MWCORE-DESKTOP", "MWCORE-DESKTOP.EXE",
                "WINWS", "WINWS.EXE", "WINWS2", "WINWS2.EXE",
                "TG-WS-PROXY", "TG-WS-PROXY.EXE",
                "MWEXTENDEDROUTES", "MWEXTENDEDROUTES.EXE",
                "RU.MWAR.EXTENDEDROUTES"
            )
            if (proc in loopNames) return true
        }
        return false
    }

    fun injectManagedQuicRules(
        yaml: String,
        mode: DesktopQuicBlockMode,
        domains: List<String>,
        excludes: List<String>
    ): String {
        val rulesToInsert = buildManagedQuicRuleLines(mode, domains, excludes, existingYaml = yaml)
        if (rulesToInsert.isEmpty()) return yaml
        val normalized = yaml.replace("\r\n", "\n")
        val lines = normalized.split("\n").toMutableList()
        var rulesHeaderIdx = -1
        var rulesEndIdx = lines.size
        for (i in lines.indices) {
            val line = lines[i]
            val t = line.trim()
            val isTop = line.isNotEmpty() && line[0] != ' ' && line[0] != '\t' && !t.startsWith("#")
            if (isTop) {
                if (rulesHeaderIdx >= 0) {
                    rulesEndIdx = i
                    break
                }
                if (t.startsWith("rules:")) {
                    rulesHeaderIdx = i
                }
            }
        }
        if (rulesHeaderIdx < 0) {
            val suffixJoin = if (normalized.isBlank() || normalized.endsWith("\n")) "" else "\n"
            val block = rulesToInsert.joinToString("\n") { "  - $it" }
            return normalized + suffixJoin + "rules:\n$block\n  - MATCH,DIRECT\n"
        }
        var insertAt = rulesHeaderIdx + 1
        var i = rulesHeaderIdx + 1
        while (i < rulesEndIdx) {
            val t = lines[i].trim()
            if (t.isEmpty() || t.startsWith("#")) {
                i++
                continue
            }
            if (t.startsWith("-")) {
                val item = t.removePrefix("-").trim()
                if (isPreQuicBoundaryRule(item)) {
                    insertAt = i + 1
                    i++
                    continue
                }
            }
            break
        }
        val formatted = rulesToInsert.map { "  - $it" }
        lines.addAll(insertAt, formatted)
        return lines.joinToString("\n")
    }

    fun detectUdp443QuicSuggestions(
        connections: List<DesktopConnectionItem>,
        logs: List<DesktopLogEntry>,
        yaml: String,
        dismissedSuffixesLower: Set<String> = emptySet(),
        quicBlockMode: DesktopQuicBlockMode = DesktopQuicBlockMode.OFF,
        quicBlockDomains: List<String> = emptyList(),
        quicExcludeDomains: List<String> = emptyList(),
        nowMs: Long = System.currentTimeMillis()
    ): List<DesktopUdpQuicSuggestion> {
        val managedBlocked = quicBlockDomains.map { normalizeQuicDomain(it) }.filter { it.isNotEmpty() }.toSet()
        val managedExcluded = quicExcludeDomains.map { normalizeQuicDomain(it) }.filter { it.isNotEmpty() }.toSet()
        fun isCoveredByManagedQuic(suffix: String): Boolean = when (quicBlockMode) {
            DesktopQuicBlockMode.OFF -> false
            DesktopQuicBlockMode.ALL -> managedExcluded.none { suffix == it || suffix.endsWith(".$it") }
            DesktopQuicBlockMode.SELECTED -> managedBlocked.any { suffix == it || suffix.endsWith(".$it") }
        }

        data class Acc(
            val hosts: LinkedHashSet<String> = LinkedHashSet(),
            var sampleProcess: String = "",
            var failedConns: Int = 0,
            var logErrors: Int = 0,
            var healthyActive: Boolean = false
        )
        val bySuffix = linkedMapOf<String, Acc>()

        for (c in connections) {
            if (!c.network.equals("UDP", ignoreCase = true) || c.dstPort != "443") continue
            val host = c.host.trim()
            if (host.isEmpty()) continue
            val suffix = extractSuggestedDomainSuffix(host)
            if (suffix.isEmpty() || suffix in dismissedSuffixesLower) continue
            val acc = bySuffix.getOrPut(suffix) { Acc() }
            if (c.isActive && c.download >= 64L * 1024L) {
                acc.healthyActive = true
            }
            val finalUp = c.finalNode.uppercase(Locale.US)
            val isRejected = c.chains.any { it.equals("REJECT", true) || it.equals("REJECT-DROP", true) }
            if (isRejected || finalUp == "DIRECT") continue
            val durationMs = if (c.startMs > 0L) (nowMs - c.startMs).coerceAtLeast(0L) else 0L
            val stalledActive = c.isActive && c.upload > 0L && c.download == 0L && durationMs >= 3_000L
            val failedClosed = !c.isActive && c.upload > 0L && c.download == 0L
            val handshakeChurn = c.upload >= 500L && c.download < 1_500L && (c.download * 2L < c.upload)
            if (stalledActive || failedClosed || handshakeChurn) {
                acc.failedConns++
                acc.hosts.add(host)
                if (acc.sampleProcess.isBlank() && c.process.isNotBlank()) {
                    acc.sampleProcess = c.process
                }
            }
        }

        for (entry in logs.take(250)) {
            val lvl = DesktopProxyColorPalette.normalizeLogLevel(entry.level, entry.message)
            if (lvl != "WARN" && lvl != "ERROR") continue
            val msg = entry.message
            if (!msg.contains("[UDP]", ignoreCase = true) || !msg.contains(":443")) continue
            val msgLower = msg.lowercase(Locale.US)
            if (UDP_QUIC_LOG_ERROR_HINTS.none { msgLower.contains(it) }) continue
            val host = UDP_QUIC_LOG_HOST_RX.find(msg)?.groupValues?.getOrNull(1)?.trim().orEmpty()
            if (host.isEmpty()) continue
            val suffix = extractSuggestedDomainSuffix(host)
            if (suffix.isEmpty() || suffix in dismissedSuffixesLower) continue
            val acc = bySuffix.getOrPut(suffix) { Acc() }
            acc.logErrors++
            acc.hosts.add(host)
        }

        val out = mutableListOf<DesktopUdpQuicSuggestion>()
        for ((suffix, acc) in bySuffix) {
            if (acc.healthyActive && acc.logErrors < 2) continue
            val triggered = acc.logErrors >= 2 ||
                (acc.logErrors >= 1 && acc.failedConns >= 1) ||
                acc.failedConns >= 2
            if (!triggered) continue
            if (isCoveredByManagedQuic(suffix) || hasUdp443RejectRule(yaml, suffix)) continue
            val parts = mutableListOf<String>()
            if (acc.failedConns > 0) parts.add("${acc.failedConns} соед. UDP:443 без ответа")
            if (acc.logErrors > 0) parts.add("таймауты UDP:443 в логах (${acc.logErrors})")
            out.add(
                DesktopUdpQuicSuggestion(
                    suffix = suffix,
                    sampleHosts = acc.hosts.take(3),
                    sampleProcess = acc.sampleProcess,
                    issueCount = acc.failedConns + acc.logErrors,
                    fromLogs = acc.logErrors > 0,
                    fromConnections = acc.failedConns > 0,
                    reasonSummary = parts.joinToString(" · ").ifBlank { "Зависание UDP:443 (QUIC)" }
                )
            )
        }
        return out.sortedByDescending { it.issueCount }.take(6)
    }
}

data class DesktopUdpQuicSuggestion(
    val suffix: String,
    val sampleHosts: List<String>,
    val sampleProcess: String = "",
    val issueCount: Int = 0,
    val fromLogs: Boolean = false,
    val fromConnections: Boolean = false,
    val reasonSummary: String = ""
) {
    val ruleLine: String get() = "- AND,((NETWORK,UDP),(DST-PORT,443),(DOMAIN-SUFFIX,$suffix)),REJECT"
}

enum class DesktopYamlIssueSeverity { ERROR, WARNING }

data class DesktopYamlValidationIssue(
    val line: Int,
    val severity: DesktopYamlIssueSeverity,
    val message: String,
    val subject: String = ""
)

data class DesktopMihomoErrorDiagnosis(
    val userMessage: String,
    val primaryLine: Int? = null,
    val detail: String = ""
)

data class DesktopSimulatedRoute(
    val address: String,
    val ruleText: String,
    val targetProxy: String,
    val resolvedChain: List<String>
)

data class DesktopSimDiagnostic(
    val level: String, // "ERROR" | "WARN" | "INFO"
    val category: String,
    val message: String,
    val detail: String = ""
)

data class DesktopSimValidationReport(
    val sourceName: String,
    val isAnonymizedDetected: Boolean,
    val anonymizedFieldsAccepted: Int,
    val errorCount: Int,
    val warnCount: Int,
    val diagnostics: List<DesktopSimDiagnostic>,
    val summaryLine: String
)

data class DesktopSimParsedBundle(
    val settings: DesktopSettings,
    val configYaml: String,
    val profiles: List<DesktopProfileEntry>,
    val proxyPatches: List<DesktopProxyPatchEntry>,
    val syncHistory: List<DesktopSyncHistoryEntry>,
    val report: DesktopSimValidationReport
)

/**
 * Песочница симуляции обезличенного JSON (только Desktop):
 * - Разбирает JSON полностью в памяти, не затрагивая локальные файлы пользователя и запущенное ядро;
 * - Принимает обезличенные значения (A/a/0, a00.a00.a00.a00, 0000, Proxy1, AAAA...=) как валидные заглушки;
 * - Выявляет реальные структурные и синтаксические ошибки в необезличенных данных (YAML, REALITY+TLS,
 *   ссылки в rules/proxy-groups, незакавыченные двоеточия, битые dialer-proxy, дубликаты и т.д.);
 * - Строит имитацию активных групп, задержек и живых соединений для просмотра Главной и Топологии.
 */
object DesktopAnonymizedSimulator {
    private val BUILTIN_TARGETS = setOf("DIRECT", "REJECT", "REJECT-DROP", "PASS", "COMPATIBLE")
    private val KNOWN_RULE_TYPES = setOf(
        "DOMAIN", "DOMAIN-SUFFIX", "DOMAIN-KEYWORD", "DOMAIN-REGEX", "GEOSITE",
        "IP-CIDR", "IP-CIDR6", "SRC-IP-CIDR", "GEOIP", "DST-PORT", "SRC-PORT",
        "PROCESS-NAME", "PROCESS-PATH", "PROCESS-NAME-REGEX", "PROCESS-PATH-REGEX",
        "RULE-SET", "NETWORK", "UID", "IN-TYPE", "IN-USER", "IN-NAME",
        "AND", "OR", "NOT", "SUB-RULE", "MATCH"
    )
    private val KNOWN_GROUP_TYPES = setOf("select", "url-test", "fallback", "load-balance", "relay")
    private val ANON_TOKEN_RX = Regex("""(?:^|[^A-Za-z0-9])(?:Proxy\d+|ProxyGroup\d+|Profile\d+|Device\d+|WiFi\d+|AAAA{3,}|aaaa{3,}|0000{2,})(?:$|[^A-Za-z0-9])""")

    private fun isAnonymizedPlaceholder(rawVal: String): Boolean {
        val v = rawVal.trim().trim('"', '\'')
        if (v.isEmpty()) return false
        if (v == "0" || v == "00" || v == "000" || v == "0000" || v == "00000") return true
        if (v.all { it == 'A' || it == 'a' || it == '0' || it == '=' || it == '-' || it == '.' || it == ':' || it == '/' || it == '+' }) {
            if (v.any { it == 'A' || it == 'a' || it == '0' } && v.length >= 2) return true
        }
        if (v.startsWith("Proxy", ignoreCase = false) && v.drop(5).all { it.isDigit() } && v.length > 5) return true
        if (v.startsWith("ProxyGroup", ignoreCase = false) && v.drop(10).all { it.isDigit() } && v.length > 10) return true
        if (v.endsWith(".example") || v.contains("a00.a00")) return true
        return false
    }

    fun parseAndValidate(
        rawJson: String,
        sourceName: String,
        baseSettings: DesktopSettings
    ): DesktopSimParsedBundle {
        val diagnostics = mutableListOf<DesktopSimDiagnostic>()
        val root = JSONObject(rawJson)
        val isAnonMarked = root.optBoolean("anonymized", false) ||
            ANON_TOKEN_RX.containsMatchIn(rawJson)

        val profilesArr = root.optJSONArray("profiles")
        val parsedProfiles = mutableListOf<DesktopProfileEntry>()
        if (profilesArr != null) {
            for (i in 0 until profilesArr.length()) {
                val o = profilesArr.optJSONObject(i) ?: continue
                val yaml = o.optString("configYaml").trim().ifEmpty {
                    val p1 = o.optString("baseYaml").trim()
                    val p2 = o.optString("proxiesYaml").trim()
                    val p3 = o.optString("rulesYaml").trim()
                    if (p1.isNotEmpty() || p2.isNotEmpty() || p3.isNotEmpty()) {
                        DesktopYamlHelper.mergeYaml3Parts(p1, p2, p3)
                    } else ""
                }
                parsedProfiles.add(
                    DesktopProfileEntry(
                        id = o.optString("id", "sim-prof-${i + 1}").ifBlank { "sim-prof-${i + 1}" },
                        name = o.optString("name", "Profile${i + 1}").ifBlank { "Profile${i + 1}" },
                        configYaml = yaml,
                        updatedAt = o.optLong("updatedAt", System.currentTimeMillis())
                    )
                )
            }
        }
        val chosenProfileObj = profilesArr?.optJSONObject(0)
        val parsedSyncHistory = DesktopStoreManager.parseSyncHistoryArray(root.optJSONArray("syncHistory"))
        val parsedPatches = root.optJSONArray("proxyPatches")?.let { DesktopStoreManager.parseProxyPatchesArray(it) } ?: emptyList()

        val extras = root.optJSONObject("backupExtras")
        val sys = extras?.optJSONObject("systemSettings")
        val tg = extras?.optJSONObject("tgWsSettings")
        val zap = extras?.optJSONObject("zapretSettings")

        val simSettings = baseSettings.copy(
            activeProfileId = parsedProfiles.firstOrNull()?.id ?: baseSettings.activeProfileId,
            routingMode = baseSettings.routingMode,
            byeDpiEnabled = chosenProfileObj?.optBoolean("byeDpiEnabled", baseSettings.byeDpiEnabled) ?: baseSettings.byeDpiEnabled,
            byeDpiArgs = chosenProfileObj?.optString("byeDpiArgs", baseSettings.byeDpiArgs)?.ifBlank { baseSettings.byeDpiArgs } ?: baseSettings.byeDpiArgs,
            byeDpiSni = chosenProfileObj?.optString("byeDpiSni", baseSettings.byeDpiSni)?.ifBlank { baseSettings.byeDpiSni } ?: baseSettings.byeDpiSni,
            lanBypassEnabled = sys?.optBoolean("lanBypassEnabled", baseSettings.lanBypassEnabled) ?: baseSettings.lanBypassEnabled,
            quicBlockMode = sys?.optString("quicBlockMode", "")?.takeIf { it.isNotBlank() }?.let { DesktopQuicBlockMode.fromKey(it) } ?: baseSettings.quicBlockMode,
            quicBlockDomains = sys?.optJSONArray("quicBlockDomains")?.let { arr ->
                (0 until arr.length()).mapNotNull { arr.optString(it).trim().lowercase(Locale.US).takeIf(String::isNotBlank) }.distinct()
            } ?: baseSettings.quicBlockDomains,
            quicExcludeDomains = sys?.optJSONArray("quicExcludeDomains")?.let { arr ->
                (0 until arr.length()).mapNotNull { arr.optString(it).trim().lowercase(Locale.US).takeIf(String::isNotBlank) }.distinct()
            } ?: baseSettings.quicExcludeDomains,
            tgWsEnabled = tg?.optBoolean("enabled", baseSettings.tgWsEnabled) ?: baseSettings.tgWsEnabled,
            tgWsPort = tg?.optInt("port", baseSettings.tgWsPort)?.coerceIn(1024, 65535) ?: baseSettings.tgWsPort,
            dpiActiveEngine = zap?.optString("dpiActiveEngine", baseSettings.dpiActiveEngine)?.ifBlank { baseSettings.dpiActiveEngine } ?: baseSettings.dpiActiveEngine,
            zapretEnabled = zap?.optBoolean("enabled", baseSettings.zapretEnabled) ?: baseSettings.zapretEnabled,
            zapretStrategy = zap?.optString("strategy", baseSettings.zapretStrategy)?.ifBlank { baseSettings.zapretStrategy } ?: baseSettings.zapretStrategy
        )

        val rawYaml = parsedProfiles.firstOrNull()?.configYaml
            ?: root.optString("configYaml").trim()
        if (rawYaml.isBlank()) {
            diagnostics.add(DesktopSimDiagnostic("ERROR", "JSON", "В JSON не найден configYaml (ни в profiles[], ни в корне)"))
        }
        val effectiveYaml = if (rawYaml.isNotBlank()) DesktopYamlHelper.normalizeYaml(rawYaml) else ""
        val effectiveProfiles = if (parsedProfiles.isNotEmpty()) {
            parsedProfiles
        } else {
            listOf(DesktopProfileEntry("sim-1", "Simulated Profile", effectiveYaml))
        }

        val report = validateSimulatedYaml(
            yaml = effectiveYaml,
            sourceName = sourceName,
            isAnonymizedDetected = isAnonMarked,
            extraDiagnostics = diagnostics,
            settings = simSettings
        )
        return DesktopSimParsedBundle(
            settings = simSettings,
            configYaml = effectiveYaml,
            profiles = effectiveProfiles,
            proxyPatches = parsedPatches,
            syncHistory = parsedSyncHistory,
            report = report
        )
    }

    fun validateSimulatedYaml(
        yaml: String,
        sourceName: String,
        isAnonymizedDetected: Boolean = true,
        extraDiagnostics: List<DesktopSimDiagnostic> = emptyList(),
        settings: DesktopSettings = DesktopSettings()
    ): DesktopSimValidationReport {
        val diagnostics = extraDiagnostics.toMutableList()
        var acceptedAnonCount = 0

        if (yaml.isBlank()) {
            val errs = diagnostics.count { it.level == "ERROR" }
            val warns = diagnostics.count { it.level == "WARN" }
            return DesktopSimValidationReport(
                sourceName = sourceName,
                isAnonymizedDetected = isAnonymizedDetected,
                anonymizedFieldsAccepted = 0,
                errorCount = errs,
                warnCount = warns,
                diagnostics = diagnostics,
                summaryLine = "Пустой YAML · Ошибок: $errs"
            )
        }

        // 1. Базовая проверка синтаксиса YAML (отступы, табы, незакрытые кавычки)
        DesktopYamlHelper.validateYaml(
            yaml,
            globalPriorityMode = settings.multiProxyMode == DesktopMultiProxyMode.PRIORITY
        ).forEach { issue ->
            val lvl = if (issue.severity == DesktopYamlIssueSeverity.ERROR) "ERROR" else "WARN"
            val subj = if (issue.subject.isNotBlank()) "[${issue.subject}] " else ""
            diagnostics.add(DesktopSimDiagnostic(lvl, "YAML", "Строка ${issue.line}: $subj${issue.message}"))
        }

        val lines = yaml.lines()
        val hasProxiesSection = lines.any { it.startsWith("proxies:") }
        val hasGroupsSection = lines.any { it.startsWith("proxy-groups:") }
        val hasRulesSection = lines.any { it.startsWith("rules:") }
        if (!hasProxiesSection) diagnostics.add(DesktopSimDiagnostic("WARN", "Секции", "Отсутствует корневая секция proxies:"))
        if (!hasGroupsSection) diagnostics.add(DesktopSimDiagnostic("WARN", "Секции", "Отсутствует корневая секция proxy-groups:"))
        if (!hasRulesSection) diagnostics.add(DesktopSimDiagnostic("ERROR", "Секции", "Отсутствует корневая секция rules:"))

        // 2. Разбор прокси и проверка реальных ошибок (REALITY без TLS, отсутствующие поля, дубли, битый dialer-proxy)
        val proxyEntries = DesktopYamlHelper.parseProxyEntries(yaml)
        val activeProxyNames = linkedSetOf<String>()
        val seenActiveProxies = linkedSetOf<String>()
        val allKnownProxyNames = linkedSetOf("ByeDPI", "TG-WS-Proxy", "WDTT")
        if (settings.byeDpiEnabled) activeProxyNames.add("ByeDPI")
        if (settings.tgWsEnabled) activeProxyNames.add("TG-WS-Proxy")
        if (settings.pwdttEnabled) activeProxyNames.add("WDTT")

        val proxyDialerRefs = mutableListOf<Pair<String, String>>()
        var activeProxyIdx = 0
        for (entry in proxyEntries) {
            allKnownProxyNames.add(entry.name)
            if (entry.commented) continue
            val proxyOrdinal = activeProxyIdx++
            if (!seenActiveProxies.add(entry.name.lowercase(Locale.US))) {
                diagnostics.add(DesktopSimDiagnostic("ERROR", "Прокси", "Дубликат активного прокси «${entry.name}» (proxy $proxyOrdinal)"))
            }
            activeProxyNames.add(entry.name)

            val blockLines = entry.rawBlock.lines()
            val kvMap = linkedMapOf<String, String>()
            var hasRealityOpts = false
            for (bl in blockLines) {
                val trimmed = bl.trim()
                if (trimmed.isEmpty() || trimmed.startsWith("#")) continue
                val clean = if (trimmed.startsWith("- ")) trimmed.removePrefix("- ").trim() else trimmed
                val colon = clean.indexOf(':')
                if (colon > 0) {
                    val k = clean.substring(0, colon).trim().lowercase(Locale.US)
                    val v = clean.substring(colon + 1).trim()
                    if (k == "reality-opts") hasRealityOpts = true
                    kvMap[k] = v
                    if (isAnonymizedPlaceholder(v)) acceptedAnonCount++
                }
            }
            val type = kvMap["type"]?.trim('"', '\'')?.lowercase(Locale.US).orEmpty()
            val tlsVal = kvMap["tls"]?.trim('"', '\'')?.lowercase(Locale.US).orEmpty()
            if (type.isBlank()) {
                diagnostics.add(DesktopSimDiagnostic("ERROR", "Прокси", "proxy $proxyOrdinal («${entry.name}»): не указан обязательный параметр type"))
            }
            if (hasRealityOpts && tlsVal != "true") {
                diagnostics.add(
                    DesktopSimDiagnostic(
                        "ERROR",
                        "Прокси (mihomo)",
                        "proxy $proxyOrdinal («${entry.name}»): REALITY requires TLS",
                        "В блоке указан reality-opts, но отсутствует tls: true — mihomo откажется загружать конфиг."
                    )
                )
            }
            val serverVal = kvMap["server"]?.trim('"', '\'').orEmpty()
            val portVal = kvMap["port"]?.trim('"', '\'').orEmpty()
            if (serverVal.isBlank() && type != "direct" && type != "reject") {
                diagnostics.add(DesktopSimDiagnostic("ERROR", "Прокси", "proxy $proxyOrdinal («${entry.name}»): отсутствует поле server"))
            }
            if (portVal.isBlank() && type != "direct" && type != "reject") {
                diagnostics.add(DesktopSimDiagnostic("ERROR", "Прокси", "proxy $proxyOrdinal («${entry.name}»): отсутствует поле port"))
            } else if (portVal.isNotBlank() && !isAnonymizedPlaceholder(portVal)) {
                val pNum = portVal.toIntOrNull()
                if (pNum == null || pNum !in 1..65535) {
                    diagnostics.add(DesktopSimDiagnostic("ERROR", "Прокси", "proxy $proxyOrdinal («${entry.name}»): некорректный порт «$portVal»"))
                }
            }
            if (type == "wireguard") {
                if (kvMap["private-key"].isNullOrBlank()) {
                    diagnostics.add(DesktopSimDiagnostic("ERROR", "Прокси", "proxy $proxyOrdinal («${entry.name}»): WireGuard без private-key"))
                }
                if (kvMap["public-key"].isNullOrBlank() && !entry.rawBlock.contains("peers:", ignoreCase = true)) {
                    diagnostics.add(DesktopSimDiagnostic("ERROR", "Прокси", "proxy $proxyOrdinal («${entry.name}»): WireGuard без public-key / peers"))
                }
            }
            val dialer = kvMap["dialer-proxy"]?.trim('"', '\'').orEmpty()
            if (dialer.isNotBlank()) {
                proxyDialerRefs.add(entry.name to dialer)
            }
        }

        // 3. Проверка proxy-groups
        val groupEntries = DesktopYamlHelper.parseProxyGroupEntries(yaml)
        val activeGroupNames = linkedSetOf<String>()
        val seenActiveGroups = linkedSetOf<String>()
        for (grp in groupEntries) {
            if (grp.commented) continue
            if (!seenActiveGroups.add(grp.name.lowercase(Locale.US))) {
                diagnostics.add(DesktopSimDiagnostic("ERROR", "Группы", "Дубликат активной прокси-группы «${grp.name}»"))
            }
            activeGroupNames.add(grp.name)
            if (grp.type.lowercase(Locale.US) !in KNOWN_GROUP_TYPES) {
                diagnostics.add(DesktopSimDiagnostic("ERROR", "Группы", "Группа «${grp.name}»: неизвестный type «${grp.type}»"))
            }
            if (grp.proxies.isEmpty()) {
                diagnostics.add(DesktopSimDiagnostic("ERROR", "Группы", "Группа «${grp.name}»: пустой список участников proxies:"))
            }
        }

        val validTargetsLower = (activeProxyNames + activeGroupNames + BUILTIN_TARGETS).map { it.lowercase(Locale.US) }.toSet()
        for ((pName, dialer) in proxyDialerRefs) {
            if (dialer.lowercase(Locale.US) !in validTargetsLower) {
                diagnostics.add(DesktopSimDiagnostic("ERROR", "Цепочка", "Прокси «$pName»: dialer-proxy ссылается на несуществующий/выключенный узел «$dialer»"))
            }
        }
        for (grp in groupEntries) {
            if (grp.commented) continue
            for (member in grp.proxies) {
                if (member.lowercase(Locale.US) !in validTargetsLower) {
                    val isDisabled = member.lowercase(Locale.US) in allKnownProxyNames.map { it.lowercase(Locale.US) }
                    val detail = if (isDisabled) "Узел «$member» закомментирован (выключен), но всё ещё указан в группе." else "Узел не найден среди активных proxies/proxy-groups."
                    diagnostics.add(DesktopSimDiagnostic("ERROR", "Группы", "Группа «${grp.name}»: недоступный участник «$member»", detail))
                }
            }
        }

        // 4. Проверка секции rules: (незакавыченные ': ', несуществующие цели, неизвестные типы, отсутствие MATCH)
        var inRules = false
        var hasMatchRule = false
        for (i in lines.indices) {
            val line = lines[i]
            val t = line.trim()
            val isTop = line.isNotEmpty() && line[0] != ' ' && line[0] != '\t' && !t.startsWith("#") && t.contains(":")
            if (isTop) {
                inRules = t.startsWith("rules:")
                continue
            }
            if (!inRules || t.isEmpty() || t.startsWith("#")) continue
            if (!t.startsWith("-")) continue
            val rawRule = t.removePrefix("-").trim()
            val isQuoted = (rawRule.startsWith('"') && rawRule.endsWith('"')) || (rawRule.startsWith('\'') && rawRule.endsWith('\''))
            if (!isQuoted && (rawRule.contains(": ") || rawRule.endsWith(":"))) {
                diagnostics.add(
                    DesktopSimDiagnostic(
                        "ERROR",
                        "Правила (YAML)",
                        "Строка ${i + 1}: незакавыченное «: » в правиле — вызовет yaml: cannot unmarshal !!map into string",
                        rawRule.take(120)
                    )
                )
            }
            val cleanRule = rawRule.trim('"', '\'').substringBefore(" #").trim()
            val parts = cleanRule.split(",").map { it.trim() }.filter { it.isNotEmpty() }
            if (parts.size < 2) {
                diagnostics.add(DesktopSimDiagnostic("ERROR", "Правила", "Строка ${i + 1}: некорректное правило «$cleanRule»"))
                continue
            }
            val rType = parts[0].uppercase(Locale.US)
            if (rType !in KNOWN_RULE_TYPES) {
                diagnostics.add(DesktopSimDiagnostic("WARN", "Правила", "Строка ${i + 1}: нестандартный тип правила «$rType»"))
            }
            if (rType == "MATCH") {
                hasMatchRule = true
            }
            val targetStart = if (rType == "MATCH") 1 else 2
            val targets = parts.drop(targetStart).filterNot { it.equals("no-resolve", true) || it.equals("src", true) }
            if (targets.isEmpty()) {
                diagnostics.add(DesktopSimDiagnostic("ERROR", "Правила", "Строка ${i + 1}: в правиле не указана целевая группа/прокси", cleanRule))
            } else {
                for (tgt in targets) {
                    if (tgt.lowercase(Locale.US) !in validTargetsLower && !tgt.startsWith("Цепочка ·") && !tgt.startsWith("Приоритет ·")) {
                        diagnostics.add(
                            DesktopSimDiagnostic(
                                "ERROR",
                                "Правила",
                                "Строка ${i + 1}: цель «$tgt» отсутствует или выключена",
                                cleanRule.take(120)
                            )
                        )
                    }
                }
            }
        }
        if (hasRulesSection && !hasMatchRule) {
            diagnostics.add(DesktopSimDiagnostic("WARN", "Правила", "В секции rules: нет завершающего правила MATCH,DIRECT / MATCH,..."))
        }

        // 5. Проверка сборки рабочего runtime YAML и раскрытия цепочек (как при реальном старте ядра)
        runCatching {
            DesktopYamlHelper.buildRuntimeYaml(yaml, settings)
        }.onFailure { err ->
            diagnostics.add(
                DesktopSimDiagnostic(
                    "ERROR",
                    "Цепочки / Runtime",
                    err.message ?: "Ошибка сборки runtime YAML"
                )
            )
        }

        if (isAnonymizedDetected || acceptedAnonCount > 0) {
            diagnostics.add(
                0,
                DesktopSimDiagnostic(
                    "INFO",
                    "Обезличивание",
                    "Обезличенные данные распознаны и приняты как валидные заглушки ($acceptedAnonCount полей).",
                    "Ключи (AAAA...=), серверы (a00.a00...), порты (0000) и имена (Proxy1/ProxyGroup1) не считаются ошибками."
                )
            )
        }

        val errCnt = diagnostics.count { it.level == "ERROR" }
        val warnCnt = diagnostics.count { it.level == "WARN" }
        val summary = when {
            errCnt == 0 && warnCnt == 0 -> "Ошибок не найдено · принято $acceptedAnonCount обезличенных полей"
            errCnt == 0 -> "Ошибок: 0 · предупреждений: $warnCnt · обезличенных полей: $acceptedAnonCount"
            else -> "Найдено ошибок: $errCnt · предупреждений: $warnCnt · обезличенных полей: $acceptedAnonCount"
        }
        return DesktopSimValidationReport(
            sourceName = sourceName,
            isAnonymizedDetected = isAnonymizedDetected || acceptedAnonCount > 0,
            anonymizedFieldsAccepted = acceptedAnonCount,
            errorCount = errCnt,
            warnCount = warnCnt,
            diagnostics = diagnostics,
            summaryLine = summary
        )
    }

    fun buildSimulatedRuntime(
        yaml: String,
        settings: DesktopSettings
    ): Triple<DesktopConnectionsSnapshot, List<DesktopProxyGroupLive>, Map<String, Int>> {
        val groups = DesktopYamlHelper.parseProxyGroupEntries(yaml).filter { !it.commented }
        val proxies = DesktopYamlHelper.parseProxyEntries(yaml).filter { !it.commented }
        val liveGroups = groups.map { g ->
            DesktopProxyGroupLive(
                name = g.name,
                type = g.type,
                now = g.proxies.firstOrNull() ?: "DIRECT",
                all = g.proxies
            )
        }
        val delays = linkedMapOf<String, Int>()
        proxies.forEachIndexed { idx, p -> delays[p.name] = 32 + (idx * 17) % 110 }
        groups.forEachIndexed { idx, g -> delays[g.name] = 28 + (idx * 19) % 95 }
        if (settings.byeDpiEnabled) delays["ByeDPI"] = 41
        if (settings.tgWsEnabled) delays["TG-WS-Proxy"] = 68

        val sampleHosts = listOf(
            "youtube.com" to "chrome.exe",
            "googlevideo.com" to "chrome.exe",
            "discord.com" to "Discord.exe",
            "web.telegram.org" to "Telegram.exe",
            "github.com" to "git.exe",
            "ya.ru" to "browser.exe"
        )
        val simConns = sampleHosts.mapIndexed { idx, (host, proc) ->
            val route = DesktopYamlHelper.simulateRoute(
                yaml = yaml,
                rawAddress = host,
                routingMode = settings.routingMode,
                globalGroup = settings.globalSelectedGroup,
                globalChain = settings.globalProxyChain,
                liveGroups = liveGroups
            )
            val chainList = route.resolvedChain.ifEmpty { listOf(route.targetProxy.ifBlank { "DIRECT" }) }
            DesktopConnectionItem(
                id = "sim-conn-$idx",
                host = host,
                dstIp = "198.18.0.${10 + idx}",
                dstPort = "443",
                process = proc,
                network = if (host.contains("googlevideo", ignoreCase = true) || host.contains("discord", ignoreCase = true)) "UDP" else "TCP",
                rule = route.ruleText,
                chains = chainList.reversed(),
                upload = 12_400L * (idx + 1),
                download = 185_000L * (idx + 1),
                upSpeed = 4_200L * (idx + 1),
                downSpeed = 48_000L * (idx + 1),
                isActive = true
            )
        }
        val snap = DesktopConnectionsSnapshot(
            upSpeed = simConns.sumOf { it.upSpeed },
            downSpeed = simConns.sumOf { it.downSpeed },
            downloadTotal = simConns.sumOf { it.download },
            uploadTotal = simConns.sumOf { it.upload },
            memoryBytes = 24L * 1024L * 1024L,
            connections = simConns
        )
        return Triple(snap, liveGroups, delays)
    }
}
