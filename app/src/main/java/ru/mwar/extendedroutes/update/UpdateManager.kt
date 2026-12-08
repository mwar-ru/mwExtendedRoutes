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
import ru.mwar.extendedroutes.data.CoreState
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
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
    val rateLimitNotice: String = ""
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

    private fun resolveViaLatestRedirect(): ReleaseUpdateInfo {
        val owner = BuildConfig.GITHUB_OWNER
        val repo = BuildConfig.GITHUB_REPO
        val latestUrl = "https://github.com/$owner/$repo/releases/latest"
        var resolvedTag = ""
        var releasePageUrl = latestUrl

        // Сначала лёгкий HEAD без редиректа; если сервер не отдаёт Location на HEAD — пробуем GET
        for (method in listOf("HEAD", "GET")) {
            val conn = (URL(latestUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = method
                instanceFollowRedirects = false
                connectTimeout = 10_000
                readTimeout = 10_000
                setRequestProperty("User-Agent", userAgent)
            }
            try {
                val code = conn.responseCode
                val loc = conn.getHeaderField("Location").orEmpty()
                if (code in listOf(301, 302, 303, 307, 308) && loc.isNotBlank()) {
                    val absLoc = URL(URL(latestUrl), loc).toString()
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
                    val html = conn.inputStream.bufferedReader().use { it.readText() }
                    val m = Regex("/releases/tag/([^\"'?#/<>\\s]+)").find(html)
                    if (m != null) {
                        resolvedTag = m.groupValues[1]
                        releasePageUrl = "https://github.com/$owner/$repo/releases/tag/$resolvedTag"
                    }
                    break
                } else if (method == "GET") {
                    error("Проверка github.com/releases/latest вернула HTTP $code")
                }
            } finally {
                conn.disconnect()
            }
        }

        if (resolvedTag.isBlank()) {
            error("Не удалось определить тег последнего релиза на github.com (откройте Releases в браузере)")
        }

        val versionedName = "$repo-$resolvedTag-release.apk"
        val versionedUrl = "https://github.com/$owner/$repo/releases/download/$resolvedTag/$versionedName"
        return ReleaseUpdateInfo(
            latestTag = resolvedTag,
            isNewer = isRemoteVersionNewer(resolvedTag, BuildConfig.VERSION_NAME),
            directApkUrl = predictableLatestDownloadUrl,
            fallbackApkUrl = versionedUrl,
            releasePageUrl = releasePageUrl,
            assetName = versionedName,
            assetSizeBytes = 0L,
            releaseNotes = ""
        )
    }

    private fun tryFetchReleaseNotesFromApi(
        prefs: android.content.SharedPreferences,
        baseInfo: ReleaseUpdateInfo,
        savedEtag: String?,
        cached: ReleaseUpdateInfo?
    ): Pair<ReleaseUpdateInfo, String?>? {
        return runCatching {
            val conn = (URL(latestReleaseApiUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 8_000
                readTimeout = 8_000
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
                setRequestProperty("User-Agent", userAgent)
                if (!savedEtag.isNullOrBlank()) {
                    setRequestProperty("If-None-Match", savedEtag)
                }
            }
            try {
                val code = conn.responseCode
                if (code == 304) {
                    val notes = cached?.releaseNotes.orEmpty()
                    val size = cached?.assetSizeBytes ?: baseInfo.assetSizeBytes
                    return@runCatching Pair(
                        baseInfo.copy(releaseNotes = notes, assetSizeBytes = size),
                        savedEtag
                    )
                }
                if (code == 200) {
                    val etag = conn.getHeaderField("ETag")
                    val body = conn.inputStream.bufferedReader().use { it.readText() }
                    val json = JSONObject(body)
                    val notes = json.optString("body", "")
                    val htmlUrl = json.optString("html_url", baseInfo.releasePageUrl)
                    val assets = json.optJSONArray("assets")
                    var bestUrl = baseInfo.directApkUrl
                    var fallbackUrl = baseInfo.fallbackApkUrl
                    var assetName = baseInfo.assetName
                    var assetSize = 0L
                    if (assets != null) {
                        for (i in 0 until assets.length()) {
                            val item = assets.getJSONObject(i)
                            val name = item.optString("name", "")
                            val dl = item.optString("browser_download_url", "")
                            if (name.equals(PREDICTABLE_APK_NAME, ignoreCase = true) && dl.isNotBlank()) {
                                bestUrl = dl
                                assetSize = item.optLong("size", assetSize)
                            } else if (name.endsWith(".apk", ignoreCase = true) && dl.isNotBlank()) {
                                fallbackUrl = dl
                                assetName = name
                                if (assetSize == 0L) assetSize = item.optLong("size", 0L)
                            }
                        }
                    }
                    return@runCatching Pair(
                        baseInfo.copy(
                            directApkUrl = bestUrl,
                            fallbackApkUrl = fallbackUrl,
                            releasePageUrl = htmlUrl,
                            assetName = assetName,
                            assetSizeBytes = assetSize,
                            releaseNotes = notes
                        ),
                        etag
                    )
                }
                if (code == 403 || code == 429) {
                    val retryAfterSec = conn.getHeaderField("Retry-After")?.trim()?.toLongOrNull()
                    val resetEpochSec = conn.getHeaderField("X-RateLimit-Reset")?.trim()?.toLongOrNull()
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
                        "GitHub API вернул HTTP $code — квота ограничена; используется прямой канал releases/latest"
                    )
                    return@runCatching Pair(
                        baseInfo.copy(
                            rateLimitNotice = "Лимит GitHub API (HTTP $code): версия и прямая ссылка на APK получены без API, подробности доступны на странице Releases."
                        ),
                        savedEtag
                    )
                }
                null
            } finally {
                conn.disconnect()
            }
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
            require(candidates.isNotEmpty()) {
                "Прямая ссылка на .apk не найдена в релизе — откройте страницу релиза в браузере."
            }

            val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
            updatesDir.listFiles()?.forEach { it.delete() }
            val outFile = File(updatesDir, info.assetName.ifBlank { PREDICTABLE_APK_NAME })

            var lastError: Throwable? = null
            for (candidateUrl in candidates) {
                val attempt = runCatching {
                    downloadSingleUrl(candidateUrl, outFile, info.assetSizeBytes, onProgress, onDetail)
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

    private suspend fun downloadSingleUrl(
        startUrl: String,
        outFile: File,
        fallbackSizeBytes: Long,
        onProgress: (Int) -> Unit,
        onDetail: (String) -> Unit = {}
    ): File {
        var currentUrl = startUrl
        var conn: HttpURLConnection? = null
        for (hop in 0 until 6) {
            val c = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 15_000
                readTimeout = 30_000
                setRequestProperty("User-Agent", userAgent)
            }
            val code = c.responseCode
            if (code in listOf(301, 302, 303, 307, 308)) {
                val loc = c.getHeaderField("Location")
                c.disconnect()
                if (loc.isNullOrBlank()) error("Пустой redirect при загрузке APK (HTTP $code)")
                currentUrl = URL(URL(currentUrl), loc).toString()
                continue
            }
            conn = c
            break
        }

        val activeConn = conn ?: error("Слишком много перенаправлений при загрузке APK")
        try {
            val code = activeConn.responseCode
            if (code !in 200..299) {
                error("Ошибка загрузки APK: HTTP $code")
            }
            val total = activeConn.contentLengthLong.takeIf { it > 0L } ?: fallbackSizeBytes
            var downloaded = 0L
            var lastEmitMs = System.currentTimeMillis()
            var lastWindowMs = lastEmitMs
            var lastWindowBytes = 0L
            var smoothedSpeed = 0L

            activeConn.inputStream.use { input ->
                FileOutputStream(outFile).use { output ->
                    val buffer = ByteArray(16 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        output.write(buffer, 0, read)
                        downloaded += read
                        val now = System.currentTimeMillis()
                        val dtWin = now - lastWindowMs
                        if (dtWin >= 250L) {
                            val instant = (((downloaded - lastWindowBytes) * 1000L) / dtWin).coerceAtLeast(0L)
                            smoothedSpeed = if (smoothedSpeed <= 0L) instant else ((smoothedSpeed * 6L + instant * 4L) / 10L)
                            lastWindowMs = now
                            lastWindowBytes = downloaded
                        }
                        if (now - lastEmitMs >= 150L || (total > 0L && downloaded >= total)) {
                            lastEmitMs = now
                            val pct = if (total > 0L) ((downloaded * 100L) / total).toInt().coerceIn(0, 100) else 0
                            val sizePart = if (total > 0L) "${fmtUpdateSize(downloaded)} / ${fmtUpdateSize(total)}" else fmtUpdateSize(downloaded)
                            val speedPart = if (smoothedSpeed > 0L) " · ${fmtUpdateSpeed(smoothedSpeed)}" else ""
                            val detail = "$pct% · $sizePart$speedPart"
                            withContext(Dispatchers.Main) {
                                onProgress(pct)
                                onDetail(detail)
                            }
                        }
                    }
                }
            }
            val finalSize = fmtUpdateSize(downloaded)
            val finalDetail = "100% · $finalSize / ${if (total > 0L) fmtUpdateSize(total) else finalSize}"
            withContext(Dispatchers.Main) {
                onProgress(100)
                onDetail(finalDetail)
            }
            CoreState.appendLog("INFO", "Updater", "APK загружен: ${outFile.name} (${outFile.length() / 1024} КБ)")
            return outFile
        } finally {
            activeConn.disconnect()
        }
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
