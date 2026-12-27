package ru.mwar.extendedroutes.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import ru.mwar.extendedroutes.BuildConfig
import ru.mwar.extendedroutes.data.ConfigHistoryManager
import ru.mwar.extendedroutes.data.CoreState
import ru.mwar.extendedroutes.jni.CoreBridge
import ru.mwar.extendedroutes.service.SmartRulesOptimizer
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.URL
import java.util.Locale

data class ReleaseUpdateInfo(
    val latestTag: String,
    val isNewer: Boolean,
    val directApkUrl: String,
    val fallbackApkUrl: String = "",
    val releasePageUrl: String,
    val assetName: String,
    val assetSizeBytes: Long,
    val releaseNotes: String,
    val rateLimitNotice: String = "",
    val checkedVia: String = ""
)

object UpdateManager {
    private const val PREFS_NAME = "mw_updater_prefs"
    private const val KEY_LAST_CHECK_MS = "last_check_ms"
    private const val KEY_RATE_LIMIT_UNTIL_MS = "rate_limit_until_ms"
    private const val KEY_CACHED_ETAG = "cached_etag"
    private const val KEY_CACHED_TAG = "cached_tag"
    private const val KEY_CACHED_APK_URL = "cached_apk_url"
    private const val KEY_CACHED_FALLBACK_URL = "cached_fallback_url"
    private const val KEY_CACHED_PAGE_URL = "cached_page_url"
    private const val KEY_CACHED_ASSET_NAME = "cached_asset_name"
    private const val KEY_CACHED_ASSET_SIZE = "cached_asset_size"
    private const val KEY_CACHED_NOTES = "cached_notes"

    private const val AUTO_CHECK_TTL_MS = 6L * 60L * 60L * 1000L // 6 часов
    private const val PREDICTABLE_APK_NAME = "mwExtendedRoutes-latest.apk"

    val latestReleaseFallbackUrl: String =
        "https://github.com/${BuildConfig.GITHUB_OWNER}/${BuildConfig.GITHUB_REPO}/releases/latest"

    private val latestReleaseApiUrl: String =
        "https://api.github.com/repos/${BuildConfig.GITHUB_OWNER}/${BuildConfig.GITHUB_REPO}/releases/latest"

    private val predictableLatestDownloadUrl: String =
        "https://github.com/${BuildConfig.GITHUB_OWNER}/${BuildConfig.GITHUB_REPO}/releases/latest/download/$PREDICTABLE_APK_NAME"

    private val userAgent: String = "mwExtendedRoutes/${BuildConfig.VERSION_NAME} (Android)"

    fun loadCachedRelease(context: Context): ReleaseUpdateInfo? {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val tag = prefs.getString(KEY_CACHED_TAG, "").orEmpty()
        if (tag.isBlank()) return null
        val apkUrl = prefs.getString(KEY_CACHED_APK_URL, "").orEmpty().ifBlank { predictableLatestDownloadUrl }
        val fallbackUrl = prefs.getString(KEY_CACHED_FALLBACK_URL, "").orEmpty()
        val pageUrl = prefs.getString(KEY_CACHED_PAGE_URL, latestReleaseFallbackUrl).orEmpty()
        val assetName = prefs.getString(KEY_CACHED_ASSET_NAME, PREDICTABLE_APK_NAME).orEmpty()
        val assetSize = prefs.getLong(KEY_CACHED_ASSET_SIZE, 0L)
        val notes = prefs.getString(KEY_CACHED_NOTES, "").orEmpty()
        return ReleaseUpdateInfo(
            latestTag = tag,
            isNewer = isRemoteVersionNewer(tag, BuildConfig.VERSION_NAME),
            directApkUrl = apkUrl,
            fallbackApkUrl = fallbackUrl,
            releasePageUrl = pageUrl,
            assetName = assetName,
            assetSizeBytes = assetSize,
            releaseNotes = notes
        )
    }

    private fun saveCachedRelease(context: Context, info: ReleaseUpdateInfo, etag: String? = null) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val edit = prefs.edit()
            .putLong(KEY_LAST_CHECK_MS, System.currentTimeMillis())
            .putString(KEY_CACHED_TAG, info.latestTag)
            .putString(KEY_CACHED_APK_URL, info.directApkUrl)
            .putString(KEY_CACHED_FALLBACK_URL, info.fallbackApkUrl)
            .putString(KEY_CACHED_PAGE_URL, info.releasePageUrl)
            .putString(KEY_CACHED_ASSET_NAME, info.assetName)
            .putLong(KEY_CACHED_ASSET_SIZE, info.assetSizeBytes)
            .putString(KEY_CACHED_NOTES, info.releaseNotes)
        if (!etag.isNullOrBlank()) {
            edit.putString(KEY_CACHED_ETAG, etag)
        }
        edit.apply()
    }

    /**
     * Основная проверка обновлений БЕЗ расхода квоты GitHub REST API:
     * 1) При фоновой автопроверке (force = false) уважает 6-часовой TTL и rateLimitUntilMs.
     * 2) Сначала делает HEAD/GET (без авторедиректа) на github.com/.../releases/latest
     *    и извлекает тег v* из Location + предсказуемый URL releases/latest/download/mwExtendedRoutes-latest.apk.
     * 3) Для release notes опционально запрашивает api.github.com с User-Agent, Accept и кэшированным ETag (If-None-Match).
     *    При 403/429 учитывает Retry-After / X-RateLimit-Reset и возвращает уже найденный релиз с понятной пометкой.
     */
    suspend fun checkLatestRelease(
        context: Context,
        force: Boolean = true
    ): Result<ReleaseUpdateInfo> = withContext(Dispatchers.IO) {
        runCatching {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val now = System.currentTimeMillis()
            val lastCheckMs = prefs.getLong(KEY_LAST_CHECK_MS, 0L)
            val rateLimitUntilMs = prefs.getLong(KEY_RATE_LIMIT_UNTIL_MS, 0L)
            val cached = loadCachedRelease(context)

            if (!force) {
                if (now - lastCheckMs < AUTO_CHECK_TTL_MS && cached != null) {
                    return@runCatching cached
                }
                if (now < rateLimitUntilMs) {
                    if (cached != null) return@runCatching cached
                    error("Фоновая проверка отложена до сброса лимита GitHub")
                }
            }

            // Шаг 1: Первичная проверка без траты квоты REST API через редирект /releases/latest
            val webInfo = resolveViaLatestRedirect()
            var finalInfo = webInfo

            // Если тег совпадает с кэшем и уже есть releaseNotes — не беспокоим REST API вообще
            if (cached != null && cached.latestTag == webInfo.latestTag && cached.releaseNotes.isNotBlank()) {
                finalInfo = webInfo.copy(
                    releaseNotes = cached.releaseNotes,
                    assetSizeBytes = cached.assetSizeBytes.takeIf { it > 0L } ?: webInfo.assetSizeBytes
                )
                saveCachedRelease(context, finalInfo)
                CoreState.appendLog(
                    "INFO",
                    "Updater",
                    "Проверка релиза (releases/latest + кэш): ${finalInfo.latestTag} (текущий v${BuildConfig.VERSION_NAME})"
                )
                return@runCatching finalInfo
            }

            // Шаг 2: Опциональное обогащение release notes через GitHub API с ETag / If-None-Match
            if (now >= rateLimitUntilMs) {
                val savedEtag = prefs.getString(KEY_CACHED_ETAG, null)
                val enriched = tryFetchReleaseNotesFromApi(prefs, webInfo, savedEtag, cached)
                if (enriched != null) {
                    finalInfo = enriched.first
                    saveCachedRelease(context, finalInfo, enriched.second)
                } else {
                    saveCachedRelease(context, finalInfo)
                }
            } else {
                val minsLeft = ((rateLimitUntilMs - now) / 60_000L).coerceAtLeast(1L)
                finalInfo = finalInfo.copy(
                    rateLimitNotice = "Описание изменений временно недоступно (лимит GitHub API ещё ~$minsLeft мин), но APK можно скачать напрямую."
                )
                saveCachedRelease(context, finalInfo)
            }

            CoreState.appendLog(
                "INFO",
                "Updater",
                "Последний релиз GitHub: ${finalInfo.latestTag} (текущий v${BuildConfig.VERSION_NAME}) · APK: ${finalInfo.directApkUrl}"
            )
            finalInfo
        }
    }

    private data class ProxyHttpResult(
        val ok: Boolean,
        val statusCode: Int = 0,
        val body: String = "",
        val location: String = "",
        val etag: String = "",
        val retryAfter: String = "",
        val rateLimitReset: String = "",
        val routeUsed: String = "DIRECT",
        val error: String = ""
    )

    private fun getUpdateRoutes(): Pair<Boolean, List<String>> = runCatching {
        val raw = CoreBridge.getUpdateRoutesJson()
        val j = JSONObject(raw)
        val running = j.optBoolean("running", false)
        val arr = j.optJSONArray("routes")
        val list = if (arr != null) {
            (0 until arr.length()).mapNotNull { idx -> arr.optString(idx).trim().takeIf { it.isNotEmpty() } }
        } else {
            listOf("DIRECT")
        }
        running to list.ifEmpty { listOf("DIRECT") }
    }.getOrDefault(false to listOf("DIRECT"))

    private fun directHttpRequest(
        method: String,
        url: String,
        headers: Map<String, String>,
        timeoutMs: Int,
        followRedirects: Boolean
    ): ProxyHttpResult = runCatching {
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
                    ?.bufferedReader()?.use { it.readText() }.orEmpty()
            }
            ProxyHttpResult(
                ok = true,
                statusCode = code,
                body = body,
                location = conn.getHeaderField("Location").orEmpty(),
                etag = conn.getHeaderField("ETag").orEmpty(),
                retryAfter = conn.getHeaderField("Retry-After").orEmpty(),
                rateLimitReset = conn.getHeaderField("X-RateLimit-Reset").orEmpty(),
                routeUsed = "DIRECT"
            )
        } finally {
            conn.disconnect()
        }
    }.getOrElse { err ->
        ProxyHttpResult(ok = false, routeUsed = "DIRECT", error = err.message ?: err.javaClass.simpleName)
    }

    private fun executeRequestOnRoute(
        coreRunning: Boolean,
        route: String,
        method: String,
        url: String,
        headers: Map<String, String>,
        timeoutMs: Int,
        followRedirects: Boolean
    ): ProxyHttpResult {
        if (!coreRunning) {
            return directHttpRequest(method, url, headers, timeoutMs, followRedirects)
        }
        return runCatching {
            val hObj = JSONObject()
            headers.forEach { (k, v) -> hObj.put(k, v) }
            val raw = CoreBridge.fetchUrlViaProxy(
                proxyName = route,
                method = method,
                targetUrl = url,
                headersJson = hObj.toString(),
                timeoutMs = timeoutMs,
                followRedirects = followRedirects
            )
            val j = JSONObject(raw)
            ProxyHttpResult(
                ok = j.optBoolean("ok", false),
                statusCode = j.optInt("statusCode", 0),
                body = j.optString("body", ""),
                location = j.optString("location", ""),
                etag = j.optString("etag", ""),
                retryAfter = j.optString("retryAfter", ""),
                rateLimitReset = j.optString("rateLimitReset", ""),
                routeUsed = j.optString("proxyUsed", route).ifBlank { route },
                error = j.optString("error", "")
            )
        }.getOrElse { err ->
            ProxyHttpResult(ok = false, routeUsed = route, error = err.message ?: "Ошибка JNI")
        }
    }

    /**
     * Принудительный приоритетный перебор для проверки обновлений любого GitHub-репозитория:
     * DIRECT → активные proxy-groups → оставшиеся активные прокси (не входящие в группы), игнорируя все правила.
     */
    fun fetchLatestGitHubTagWithFailover(repoPath: String): Result<Triple<String, String, String>> {
        val (coreRunning, routes) = getUpdateRoutes()
        val apiUrl = "https://api.github.com/repos/$repoPath/releases/latest"
        val headers = mapOf(
            "User-Agent" to userAgent,
            "Accept" to "application/vnd.github+json"
        )
        val tried = mutableListOf<String>()
        var lastError = ""
        var sawRateLimit = false

        for (route in routes) {
            tried.add(route)
            val resp = executeRequestOnRoute(coreRunning, route, "GET", apiUrl, headers, 7000, true)
            if (resp.ok && resp.statusCode in 200..299) {
                val parsed = runCatching {
                    val json = JSONObject(resp.body)
                    val tag = json.optString("tag_name", "").trim()
                    val htmlUrl = json.optString("html_url", "https://github.com/$repoPath/releases").trim()
                    if (tag.isBlank()) error("Пустой tag_name")
                    Triple(tag, htmlUrl, route)
                }
                if (parsed.isSuccess) {
                    if (!route.equals("DIRECT", ignoreCase = true)) {
                        CoreState.appendLog("INFO", "Updater", "Проверка $repoPath выполнена через $route")
                    }
                    return parsed
                }
            }
            if (resp.ok && (resp.statusCode == 403 || resp.statusCode == 429)) {
                sawRateLimit = true
            }
            lastError = if (!resp.ok) resp.error.ifBlank { "ошибка соединения" } else "HTTP ${resp.statusCode}"
        }

        if (sawRateLimit) {
            val latestUrl = "https://github.com/$repoPath/releases/latest"
            for (route in routes) {
                for (method in listOf("HEAD", "GET")) {
                    val resp = executeRequestOnRoute(
                        coreRunning, route, method, latestUrl,
                        mapOf("User-Agent" to userAgent), 7000, false
                    )
                    if (!resp.ok) break
                    val marker = "/releases/tag/"
                    if (resp.statusCode in listOf(301, 302, 303, 307, 308) && resp.location.isNotBlank()) {
                        val absLoc = runCatching { URL(URL(latestUrl), resp.location).toString() }.getOrDefault(resp.location)
                        val idx = absLoc.indexOf(marker)
                        if (idx >= 0) {
                            val tag = absLoc.substring(idx + marker.length).substringBefore("?").substringBefore("#").trim('/')
                            if (tag.isNotBlank()) return Result.success(Triple(tag, absLoc, route))
                        }
                        break
                    } else if (method == "GET" && resp.statusCode == 200) {
                        val m = Regex("/releases/tag/([^\"'?#/<>\\s]+)").find(resp.body)
                        val tag = m?.groupValues?.getOrNull(1).orEmpty().trim()
                        if (tag.isNotBlank()) {
                            return Result.success(Triple(tag, "https://github.com/$repoPath/releases/tag/$tag", route))
                        }
                    }
                }
            }
        }

        val routeSummary = if (tried.size > 1) "проверены: ${tried.joinToString(" → ")}" else "маршрут: ${tried.firstOrNull() ?: "DIRECT"}"
        return Result.failure(IllegalStateException("$lastError ($routeSummary)"))
    }

    private fun resolveViaLatestRedirect(): ReleaseUpdateInfo {
        val owner = BuildConfig.GITHUB_OWNER
        val repo = BuildConfig.GITHUB_REPO
        val latestUrl = "https://github.com/$owner/$repo/releases/latest"
        val (coreRunning, routes) = getUpdateRoutes()
        val tried = mutableListOf<String>()
        var lastError = "нет ответа от github.com"

        for (route in routes) {
            tried.add(route)
            var resolvedTag = ""
            var releasePageUrl = latestUrl
            var routeErr = ""

            for (method in listOf("HEAD", "GET")) {
                val resp = executeRequestOnRoute(
                    coreRunning = coreRunning,
                    route = route,
                    method = method,
                    url = latestUrl,
                    headers = mapOf("User-Agent" to userAgent),
                    timeoutMs = 7500,
                    followRedirects = false
                )
                if (!resp.ok) {
                    routeErr = resp.error.ifBlank { "ошибка соединения" }
                    break
                }
                val code = resp.statusCode
                val loc = resp.location
                if (code in listOf(301, 302, 303, 307, 308) && loc.isNotBlank()) {
                    val absLoc = runCatching { URL(URL(latestUrl), loc).toString() }.getOrDefault(loc)
                    releasePageUrl = absLoc
                    val tagMarker = "/releases/tag/"
                    val idx = absLoc.indexOf(tagMarker)
                    if (idx >= 0) {
                        resolvedTag = absLoc.substring(idx + tagMarker.length)
                            .substringBefore("?")
                            .substringBefore("#")
                            .trim('/')
                    }
                    break
                } else if (method == "GET" && code == 200) {
                    val m = Regex("/releases/tag/([^\"'?#/<>\\s]+)").find(resp.body)
                    if (m != null) {
                        resolvedTag = m.groupValues[1]
                        releasePageUrl = "https://github.com/$owner/$repo/releases/tag/$resolvedTag"
                    } else {
                        routeErr = "тег релиза не найден в ответе"
                    }
                    break
                } else if (method == "GET") {
                    routeErr = "HTTP $code"
                }
            }

            if (resolvedTag.isNotBlank()) {
                if (!route.equals("DIRECT", ignoreCase = true)) {
                    CoreState.appendLog("INFO", "Updater", "Проверка обновлений выполнена через $route (после сбоя предыдущих маршрутов)")
                }
                val versionedName = "$repo-$resolvedTag-release.apk"
                val versionedUrl = "https://github.com/$owner/$repo/releases/download/$resolvedTag/$versionedName"
                return ReleaseUpdateInfo(
                    latestTag = resolvedTag,
                    isNewer = isRemoteVersionNewer(resolvedTag, BuildConfig.VERSION_NAME),
                    directApkUrl = versionedUrl,
                    fallbackApkUrl = predictableLatestDownloadUrl,
                    releasePageUrl = releasePageUrl,
                    assetName = versionedName,
                    assetSizeBytes = 0L,
                    releaseNotes = "",
                    checkedVia = route
                )
            }

            lastError = routeErr.ifBlank { "не удалось получить тег релиза" }
            if (routes.size > 1) {
                CoreState.appendLog("WARN", "Updater", "Проверка обновлений через $route не удалась ($lastError), пробуем следующий...")
            }
        }

        val routeSummary = if (tried.size > 1) {
            "проверены: ${tried.joinToString(" → ")}"
        } else {
            "маршрут: ${tried.firstOrNull() ?: "DIRECT"}"
        }
        error("Ошибка поиска обновлений: $lastError ($routeSummary)")
    }

    private fun tryFetchReleaseNotesFromApi(
        prefs: android.content.SharedPreferences,
        baseInfo: ReleaseUpdateInfo,
        savedEtag: String?,
        cached: ReleaseUpdateInfo?
    ): Pair<ReleaseUpdateInfo, String?>? {
        return runCatching {
            val (coreRunning, routes) = getUpdateRoutes()
            val headers = buildMap {
                put("Accept", "application/vnd.github+json")
                put("X-GitHub-Api-Version", "2022-11-28")
                put("User-Agent", userAgent)
                if (!savedEtag.isNullOrBlank()) {
                    put("If-None-Match", savedEtag)
                }
            }
            var lastRateLimitResp: ProxyHttpResult? = null

            for (route in routes) {
                val resp = executeRequestOnRoute(
                    coreRunning = coreRunning,
                    route = route,
                    method = "GET",
                    url = latestReleaseApiUrl,
                    headers = headers,
                    timeoutMs = 7000,
                    followRedirects = true
                )
                if (!resp.ok) continue
                val code = resp.statusCode
                if (code == 304) {
                    val notes = cached?.releaseNotes.orEmpty()
                    val size = cached?.assetSizeBytes ?: baseInfo.assetSizeBytes
                    return@runCatching Pair(
                        baseInfo.copy(releaseNotes = notes, assetSizeBytes = size, checkedVia = baseInfo.checkedVia.ifBlank { route }),
                        savedEtag
                    )
                }
                if (code == 200) {
                    val etag = resp.etag.takeIf { it.isNotBlank() }
                    val json = JSONObject(resp.body)
                    val notes = json.optString("body", "")
                    val htmlUrl = json.optString("html_url", baseInfo.releasePageUrl)
                    val assets = json.optJSONArray("assets")
                    var versionedUrl = ""
                    var versionedName = ""
                    var versionedSize = 0L
                    var predictableUrl = ""
                    var predictableSize = 0L
                    if (assets != null) {
                        for (i in 0 until assets.length()) {
                            val item = assets.getJSONObject(i)
                            val name = item.optString("name", "")
                            val dl = item.optString("browser_download_url", "")
                            if (!name.endsWith(".apk", ignoreCase = true) || dl.isBlank()) continue
                            val size = item.optLong("size", 0L)
                            if (name.equals(PREDICTABLE_APK_NAME, ignoreCase = true)) {
                                predictableUrl = dl
                                predictableSize = size
                            } else {
                                versionedUrl = dl
                                versionedName = name
                                versionedSize = size
                            }
                        }
                    }
                    val bestUrl = when {
                        versionedUrl.isNotBlank() -> versionedUrl
                        predictableUrl.isNotBlank() -> predictableUrl
                        else -> baseInfo.directApkUrl
                    }
                    val fallbackUrl = when {
                        versionedUrl.isNotBlank() && predictableUrl.isNotBlank() -> predictableUrl
                        versionedUrl.isNotBlank() -> baseInfo.fallbackApkUrl
                        else -> baseInfo.fallbackApkUrl
                    }
                    val assetName = if (versionedName.isNotBlank()) versionedName else baseInfo.assetName
                    val assetSize = if (versionedSize > 0L) versionedSize else predictableSize
                    return@runCatching Pair(
                        baseInfo.copy(
                            directApkUrl = bestUrl,
                            fallbackApkUrl = fallbackUrl,
                            releasePageUrl = htmlUrl,
                            assetName = assetName,
                            assetSizeBytes = assetSize,
                            releaseNotes = notes,
                            checkedVia = baseInfo.checkedVia.ifBlank { route }
                        ),
                        etag
                    )
                }
                if (code == 403 || code == 429) {
                    lastRateLimitResp = resp
                    // Пробуем следующий активный маршрут — возможно, у него лимит GitHub API не исчерпан
                    continue
                }
            }

            if (lastRateLimitResp != null) {
                val retryAfterSec = lastRateLimitResp.retryAfter.trim().toLongOrNull()
                val resetEpochSec = lastRateLimitResp.rateLimitReset.trim().toLongOrNull()
                val now = System.currentTimeMillis()
                val untilMs = when {
                    retryAfterSec != null && retryAfterSec > 0 -> now + retryAfterSec * 1000L
                    resetEpochSec != null && resetEpochSec * 1000L > now -> resetEpochSec * 1000L
                    else -> now + 30L * 60L * 1000L
                }
                prefs.edit().putLong(KEY_RATE_LIMIT_UNTIL_MS, untilMs).apply()
                CoreState.appendLog(
                    "WARN",
                    "Updater",
                    "GitHub API вернул HTTP ${lastRateLimitResp.statusCode} на всех маршрутах — используется прямой канал releases/latest"
                )
                return@runCatching Pair(
                    baseInfo.copy(
                        rateLimitNotice = "Лимит GitHub API (HTTP ${lastRateLimitResp.statusCode}): версия и прямая ссылка на APK получены без API, подробности доступны на странице Releases."
                    ),
                    savedEtag
                )
            }
            null
        }.getOrNull()
    }

    suspend fun downloadApk(
        context: Context,
        info: ReleaseUpdateInfo,
        onProgress: (Int) -> Unit,
        onDetail: (String) -> Unit = {}
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val candidates = listOf(info.directApkUrl, info.fallbackApkUrl)
                .map { it.trim() }
                .filter { it.isNotBlank() && (it.endsWith(".apk", ignoreCase = true) || it.contains("/releases/")) }
                .distinct()
                // Реальные версионированные APK всегда пробуем раньше резервного mwExtendedRoutes-latest.apk
                .sortedBy { if (it.endsWith("/$PREDICTABLE_APK_NAME", ignoreCase = true)) 1 else 0 }
            require(candidates.isNotEmpty()) {
                "Прямая ссылка на .apk не найдена в релизе — откройте страницу релиза в браузере."
            }

            val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
            val preferredFileName = candidates.firstOrNull()
                ?.substringAfterLast('/')
                ?.substringBefore('?')
                ?.takeIf { it.endsWith(".apk", ignoreCase = true) && !it.equals(PREDICTABLE_APK_NAME, ignoreCase = true) }
            val targetName = preferredFileName ?: info.assetName.ifBlank { PREDICTABLE_APK_NAME }
            val outFile = File(updatesDir, targetName)
            val partFile = File(updatesDir, "$targetName.part")
            val metaFile = File(updatesDir, "$targetName.meta")
            // Очищаем только файлы от старых версий, сохраняя .part/.meta текущей версии для докачки
            updatesDir.listFiles()?.forEach { f ->
                if (f.name != outFile.name && f.name != partFile.name && f.name != metaFile.name) {
                    runCatching { f.delete() }
                }
            }
            if (outFile.exists() && outFile.length() > 100_000L && (info.assetSizeBytes <= 0L || outFile.length() == info.assetSizeBytes)) {
                val finalSize = fmtUpdateSize(outFile.length())
                withContext(Dispatchers.Main) {
                    onProgress(100)
                    onDetail("100% · $finalSize (уже загружен)")
                }
                return@runCatching outFile
            }

            val downloadRoutes = buildDownloadRoutes(context)
            var lastError: Throwable? = null
            for (candidateUrl in candidates) {
                val attempt = runCatching {
                    downloadSingleUrl(candidateUrl, downloadRoutes, outFile, partFile, metaFile, info.assetSizeBytes, onProgress, onDetail)
                }
                if (attempt.isSuccess) {
                    return@runCatching attempt.getOrThrow()
                }
                lastError = attempt.exceptionOrNull()
                CoreState.appendLog(
                    "WARN",
                    "Updater",
                    "Не удалось скачать $candidateUrl (${lastError?.message}), пробуем резервную ссылку..."
                )
            }
            throw lastError ?: IllegalStateException("Ошибка загрузки APK")
        }
    }

    private class NonRetriableDownloadException(message: String) : IllegalStateException(message)

    /**
     * Маршруты скачивания APK:
     * Поскольку MwVpnService исключает собственное приложение из TUN (addDisallowedApplication),
     * при активном VPN сначала используем локальный HTTP mixed-port ядра mihomo (чтобы загрузка
     * шла тем же маршрутом и правилами, что и трафик устройства/ПК), а затем — прямое соединение.
     */
    private fun buildDownloadRoutes(context: Context): List<Pair<String, Proxy>> {
        if (!CoreState.state.value.running) {
            return listOf("прямое" to Proxy.NO_PROXY)
        }
        val mixedPort = runCatching {
            val baseYaml = ConfigHistoryManager.loadOrMigrate(context.filesDir).parts.base
            SmartRulesOptimizer.extractMixedPort(baseYaml)
        }.getOrDefault(7897)
        return listOf(
            "VPN :$mixedPort" to Proxy(Proxy.Type.HTTP, InetSocketAddress("127.0.0.1", mixedPort)),
            "прямое" to Proxy.NO_PROXY
        )
    }

    private fun fmtUpdateSize(bytes: Long): String = when {
        bytes >= 1024L * 1024L -> String.format(Locale.US, "%.1f МБ", bytes / (1024.0 * 1024.0))
        bytes >= 1024L -> String.format(Locale.US, "%.0f КБ", bytes / 1024.0)
        else -> "$bytes Б"
    }

    private fun fmtUpdateSpeed(bps: Long): String = when {
        bps >= 1024L * 1024L -> String.format(Locale.US, "%.1f МБ/с", bps / (1024.0 * 1024.0))
        bps >= 1024L -> String.format(Locale.US, "%.0f КБ/с", bps / 1024.0)
        else -> "$bps Б/с"
    }

    private fun parseContentRangeTotal(header: String?): Long {
        if (header.isNullOrBlank()) return 0L
        val idx = header.lastIndexOf('/')
        if (idx < 0 || idx + 1 >= header.length) return 0L
        return header.substring(idx + 1).trim().toLongOrNull()?.takeIf { it > 0L } ?: 0L
    }

    private suspend fun downloadSingleUrl(
        startUrl: String,
        routes: List<Pair<String, Proxy>>,
        outFile: File,
        partFile: File,
        metaFile: File,
        fallbackSizeBytes: Long,
        onProgress: (Int) -> Unit,
        onDetail: (String) -> Unit = {}
    ): File {
        val savedLines = if (metaFile.exists()) runCatching { metaFile.readLines(Charsets.UTF_8) }.getOrDefault(emptyList()) else emptyList()
        val savedUrl = savedLines.getOrNull(0).orEmpty()
        var expectedTotal = savedLines.getOrNull(1)?.toLongOrNull()?.takeIf { it > 0L } ?: fallbackSizeBytes
        if (savedUrl.isNotBlank() && savedUrl != startUrl) {
            runCatching { partFile.delete() }
            runCatching { metaFile.delete() }
            expectedTotal = fallbackSizeBytes
        }

        val activeRoutes = routes.ifEmpty { listOf("прямое" to Proxy.NO_PROXY) }
        var routeIdx = 0
        val maxAttempts = 8
        var attempt = 0
        var completed = false
        var lastErr: Throwable? = null
        var lastRouteLabel = activeRoutes.first().first

        while (attempt < maxAttempts && !completed) {
            attempt++
            val (routeLabel, routeProxy) = activeRoutes[routeIdx % activeRoutes.size]
            lastRouteLabel = routeLabel
            val existingBytes = if (partFile.exists()) partFile.length() else 0L
            var madeProgressThisAttempt = false
            if (existingBytes > 0L) {
                val pct = if (expectedTotal > 0L) ((existingBytes * 100L) / expectedTotal).toInt().coerceIn(0, 99) else 0
                withContext(Dispatchers.Main) {
                    onProgress(pct)
                    onDetail("Докачка ($routeLabel) с ${fmtUpdateSize(existingBytes)} (попытка $attempt/$maxAttempts)...")
                }
            } else {
                withContext(Dispatchers.Main) {
                    onDetail("Подключение ($routeLabel)...")
                }
            }

            var activeConn: HttpURLConnection? = null
            try {
                var currentUrl = startUrl
                for (hop in 0 until 8) {
                    val c = (URL(currentUrl).openConnection(routeProxy) as HttpURLConnection).apply {
                        instanceFollowRedirects = false
                        connectTimeout = 20_000
                        readTimeout = 35_000
                        setRequestProperty("User-Agent", userAgent)
                        setRequestProperty("Accept-Encoding", "identity")
                        setRequestProperty("Connection", "close")
                        if (existingBytes > 0L) {
                            setRequestProperty("Range", "bytes=$existingBytes-")
                        }
                    }
                    val code = c.responseCode
                    if (code in listOf(301, 302, 303, 307, 308)) {
                        val loc = c.getHeaderField("Location")
                        c.disconnect()
                        if (loc.isNullOrBlank()) error("Пустой redirect при загрузке APK (HTTP $code)")
                        currentUrl = URL(URL(currentUrl), loc).toString()
                        continue
                    }
                    activeConn = c
                    break
                }

                val conn = activeConn ?: error("Слишком много перенаправлений при загрузке APK")
                val code = conn.responseCode
                if (code == 416) {
                    val rt = parseContentRangeTotal(conn.getHeaderField("Content-Range"))
                    if (rt > 0L && existingBytes >= rt) {
                        expectedTotal = rt
                        completed = true
                        break
                    }
                    runCatching { partFile.delete() }
                    runCatching { metaFile.delete() }
                    continue
                }
                if (code in listOf(400, 401, 404, 410)) {
                    throw NonRetriableDownloadException("Ошибка загрузки APK: HTTP $code")
                }
                if (code !in listOf(200, 206)) {
                    error("Ошибка загрузки APK: HTTP $code")
                }

                val appendMode = (code == 206 && existingBytes > 0L)
                var downloaded = if (appendMode) existingBytes else 0L
                val respLen = conn.contentLengthLong.takeIf { it > 0L } ?: 0L
                val total = when {
                    code == 206 -> parseContentRangeTotal(conn.getHeaderField("Content-Range")).takeIf { it > 0L }
                        ?: if (respLen > 0L) existingBytes + respLen else expectedTotal
                    respLen > 0L -> respLen
                    else -> expectedTotal
                }
                if (total > 0L) {
                    expectedTotal = total
                    runCatching { metaFile.writeText("$startUrl\n$expectedTotal", Charsets.UTF_8) }
                }

                var lastEmitMs = System.currentTimeMillis()
                var lastWindowMs = lastEmitMs
                var lastWindowBytes = downloaded
                var smoothedSpeed = 0L

                conn.inputStream.use { input ->
                    FileOutputStream(partFile, appendMode).use { output ->
                        val buffer = ByteArray(32 * 1024)
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            output.write(buffer, 0, read)
                            downloaded += read
                            madeProgressThisAttempt = true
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
                                val sizePart = if (expectedTotal > 0L) "${fmtUpdateSize(downloaded)} / ${fmtUpdateSize(expectedTotal)}" else fmtUpdateSize(downloaded)
                                val speedPart = if (smoothedSpeed > 0L) " · ${fmtUpdateSpeed(smoothedSpeed)}" else ""
                                val detail = "$pct% · $sizePart$speedPart · $routeLabel"
                                withContext(Dispatchers.Main) {
                                    onProgress(pct)
                                    onDetail(detail)
                                }
                            }
                        }
                        output.flush()
                    }
                }
                if (expectedTotal > 0L && downloaded < expectedTotal) {
                    throw java.io.EOFException("Обрыв загрузки APK на ${fmtUpdateSize(downloaded)} из ${fmtUpdateSize(expectedTotal)}")
                }
                completed = true
            } catch (err: NonRetriableDownloadException) {
                throw err
            } catch (err: Throwable) {
                lastErr = err
                val savedNow = if (partFile.exists()) partFile.length() else 0L
                val curPct = if (expectedTotal > 0L && savedNow > 0L) ((savedNow * 100L) / expectedTotal).toInt().coerceIn(0, 99) else 0
                val switchedRoute = !madeProgressThisAttempt && activeRoutes.size > 1
                if (switchedRoute) {
                    routeIdx++
                }
                if (attempt < maxAttempts) {
                    val nextLabel = activeRoutes[routeIdx % activeRoutes.size].first
                    val backoffMs = if (switchedRoute) 800L else (1500L * attempt).coerceAtMost(7_000L)
                    CoreState.appendLog(
                        "WARN",
                        "Updater",
                        "Сбой скачивания через $routeLabel (${err.message}), следующая попытка через $nextLabel ($attempt/$maxAttempts)"
                    )
                    withContext(Dispatchers.Main) {
                        onProgress(curPct)
                        val msg = if (switchedRoute) {
                            "Обрыв ($routeLabel) — пробуем $nextLabel ($attempt/$maxAttempts)..."
                        } else {
                            "Обрыв на $curPct% — автодокачка ($attempt/$maxAttempts)..."
                        }
                        onDetail(msg)
                    }
                    kotlinx.coroutines.delay(backoffMs)
                }
            } finally {
                runCatching { activeConn?.disconnect() }
            }
        }

        if (!completed) {
            val savedNow = if (partFile.exists()) partFile.length() else 0L
            val hint = if (savedNow > 0L) " (сохранено ${fmtUpdateSize(savedNow)} — повторное нажатие продолжит докачку)" else ""
            throw IllegalStateException((lastErr?.message ?: "Ошибка загрузки APK") + hint, lastErr)
        }
        if (outFile.exists()) runCatching { outFile.delete() }
        if (!partFile.renameTo(outFile)) {
            partFile.copyTo(outFile, overwrite = true)
            runCatching { partFile.delete() }
        }
        runCatching { metaFile.delete() }

        val finalSize = fmtUpdateSize(outFile.length())
        val finalDetail = "100% · $finalSize / ${if (expectedTotal > 0L) fmtUpdateSize(expectedTotal) else finalSize}"
        withContext(Dispatchers.Main) {
            onProgress(100)
            onDetail(finalDetail)
        }
        CoreState.appendLog("INFO", "Updater", "APK загружен через $lastRouteLabel: ${outFile.name} (${outFile.length() / 1024} КБ)")
        return outFile
    }

    fun canInstallPackages(context: Context): Boolean {
        return context.packageManager.canRequestPackageInstalls()
    }

    fun createInstallPermissionIntent(context: Context): Intent {
        return Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}")
        )
    }

    fun openInstallPermissionSettings(context: Context) {
        context.startActivity(createInstallPermissionIntent(context).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun launchApkInstaller(context: Context, apkFile: File) {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    fun openUrlInBrowser(context: Context, url: String) {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }

    private fun isRemoteVersionNewer(remoteTag: String, currentVersion: String): Boolean {
        val remoteParts = parseSemver(remoteTag)
        val localParts = parseSemver(currentVersion)
        for (i in 0 until maxOf(remoteParts.size, localParts.size)) {
            val r = remoteParts.getOrElse(i) { 0 }
            val l = localParts.getOrElse(i) { 0 }
            if (r != l) return r > l
        }
        return false
    }

    private fun parseSemver(raw: String): List<Int> {
        val cleaned = raw.trim().removePrefix("v").removePrefix("V").substringBefore("-")
        return cleaned.split(".").map { it.toIntOrNull() ?: 0 }
    }
}
