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

data class ReleaseUpdateInfo(
    val latestTag: String,
    val isNewer: Boolean,
    val directApkUrl: String,
    val releasePageUrl: String,
    val assetName: String,
    val assetSizeBytes: Long,
    val releaseNotes: String
)

object UpdateManager {
    val latestReleaseFallbackUrl: String =
        "https://github.com/${BuildConfig.GITHUB_OWNER}/${BuildConfig.GITHUB_REPO}/releases/latest"

    private val latestReleaseApiUrl: String =
        "https://api.github.com/repos/${BuildConfig.GITHUB_OWNER}/${BuildConfig.GITHUB_REPO}/releases/latest"

    @Volatile
    private var cachedEtag: String? = null

    @Volatile
    private var cachedInfo: ReleaseUpdateInfo? = null

    suspend fun checkLatestRelease(): Result<ReleaseUpdateInfo> = withContext(Dispatchers.IO) {
        runCatching {
            val conn = (URL(latestReleaseApiUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 10_000
                readTimeout = 10_000
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
                setRequestProperty("User-Agent", "mwExtendedRoutes/${BuildConfig.VERSION_NAME} (Android)")
                cachedEtag?.let { setRequestProperty("If-None-Match", it) }
            }

            val apiCode: Int
            var apiResult: ReleaseUpdateInfo? = null
            try {
                apiCode = conn.responseCode
                if (apiCode == 304 && cachedInfo != null) {
                    val cached = cachedInfo!!
                    CoreState.appendLog(
                        "INFO",
                        "Updater",
                        "GitHub API 304 (кэш): ${cached.latestTag} (текущий v${BuildConfig.VERSION_NAME})"
                    )
                    return@runCatching cached
                }
                if (apiCode == 200) {
                    val etag = conn.getHeaderField("ETag")
                    val body = conn.inputStream.bufferedReader().use { it.readText() }
                    val json = JSONObject(body)
                    val tag = json.optString("tag_name", "")
                    val htmlUrl = json.optString("html_url", latestReleaseFallbackUrl)
                    val notes = json.optString("body", "")
                    val assets = json.optJSONArray("assets")

                    var apkUrl = ""
                    var apkName = "mwExtendedRoutes-${tag.ifEmpty { "latest" }}-release.apk"
                    var apkSize = 0L

                    if (assets != null) {
                        for (i in 0 until assets.length()) {
                            val item = assets.getJSONObject(i)
                            val name = item.optString("name", "")
                            if (name.endsWith(".apk", ignoreCase = true)) {
                                apkUrl = item.optString("browser_download_url", "")
                                apkName = name
                                apkSize = item.optLong("size", 0L)
                                break
                            }
                        }
                    }

                    val finalApkUrl = apkUrl.ifBlank { htmlUrl }
                    val newer = isRemoteVersionNewer(tag, BuildConfig.VERSION_NAME)

                    CoreState.appendLog(
                        "INFO",
                        "Updater",
                        "Последний релиз GitHub: $tag (текущий v${BuildConfig.VERSION_NAME}) · APK: $finalApkUrl"
                    )

                    val info = ReleaseUpdateInfo(
                        latestTag = tag.ifBlank { "unknown" },
                        isNewer = newer,
                        directApkUrl = finalApkUrl,
                        releasePageUrl = htmlUrl,
                        assetName = apkName,
                        assetSizeBytes = apkSize,
                        releaseNotes = notes
                    )
                    if (!etag.isNullOrBlank()) {
                        cachedEtag = etag
                        cachedInfo = info
                    }
                    apiResult = info
                }
            } finally {
                conn.disconnect()
            }

            if (apiResult != null) {
                return@runCatching apiResult
            }

            // Резервный канал без лимита GitHub REST API (спасает при HTTP 403/429 на общих VPN/CGNAT IP)
            if (apiCode == 403 || apiCode == 429) {
                CoreState.appendLog(
                    "WARN",
                    "Updater",
                    "GitHub API вернул HTTP $apiCode (лимит IP) — переключение на резервную проверку через github.com/releases/latest"
                )
                return@runCatching checkLatestReleaseViaWebFallback()
            }

            error("GitHub API вернул HTTP $apiCode (если репо приватный — используйте прямую ссылку в браузере)")
        }
    }

    private fun checkLatestReleaseViaWebFallback(): ReleaseUpdateInfo {
        val owner = BuildConfig.GITHUB_OWNER
        val repo = BuildConfig.GITHUB_REPO
        val latestUrl = "https://github.com/$owner/$repo/releases/latest"
        var resolvedTag = ""
        var releasePageUrl = latestUrl

        val redirectConn = (URL(latestUrl).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            instanceFollowRedirects = false
            connectTimeout = 10_000
            readTimeout = 10_000
            setRequestProperty("User-Agent", "mwExtendedRoutes/${BuildConfig.VERSION_NAME} (Android)")
        }
        try {
            val code = redirectConn.responseCode
            val loc = redirectConn.getHeaderField("Location").orEmpty()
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
            } else if (code == 200) {
                val html = redirectConn.inputStream.bufferedReader().use { it.readText() }
                val m = Regex("/releases/tag/([^\"'?#/<>\\s]+)").find(html)
                if (m != null) {
                    resolvedTag = m.groupValues[1]
                    releasePageUrl = "https://github.com/$owner/$repo/releases/tag/$resolvedTag"
                }
            } else {
                error("Резервная проверка GitHub вернула HTTP $code")
            }
        } finally {
            redirectConn.disconnect()
        }

        if (resolvedTag.isBlank()) {
            error("Не удалось определить тег последнего релиза на github.com")
        }

        // Получаем список APK-файлов релиза через HTML-фрагмент expanded_assets (без лимита API)
        var apkUrl = ""
        var apkName = "$repo-$resolvedTag-release.apk"
        val assetsUrl = "https://github.com/$owner/$repo/releases/expanded_assets/$resolvedTag"
        runCatching {
            val assetsConn = (URL(assetsUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 10_000
                readTimeout = 10_000
                setRequestProperty("User-Agent", "mwExtendedRoutes/${BuildConfig.VERSION_NAME} (Android)")
            }
            try {
                if (assetsConn.responseCode == 200) {
                    val html = assetsConn.inputStream.bufferedReader().use { it.readText() }
                    val apkMatch = Regex("href=\"(/[^\"]+/releases/download/[^\"]+\\.apk)\"", RegexOption.IGNORE_CASE).find(html)
                    if (apkMatch != null) {
                        val relHref = apkMatch.groupValues[1]
                        apkUrl = "https://github.com$relHref"
                        apkName = relHref.substringAfterLast("/").ifBlank { apkName }
                    }
                }
            } finally {
                assetsConn.disconnect()
            }
        }

        if (apkUrl.isBlank()) {
            apkUrl = "https://github.com/$owner/$repo/releases/download/$resolvedTag/$apkName"
        }

        val newer = isRemoteVersionNewer(resolvedTag, BuildConfig.VERSION_NAME)
        val info = ReleaseUpdateInfo(
            latestTag = resolvedTag,
            isNewer = newer,
            directApkUrl = apkUrl,
            releasePageUrl = releasePageUrl,
            assetName = apkName,
            assetSizeBytes = 0L,
            releaseNotes = ""
        )
        cachedInfo = info
        CoreState.appendLog(
            "INFO",
            "Updater",
            "Последний релиз (веб-фолбэк): $resolvedTag (текущий v${BuildConfig.VERSION_NAME}) · APK: $apkUrl"
        )
        return info
    }

    suspend fun downloadApk(
        context: Context,
        info: ReleaseUpdateInfo,
        onProgress: (Int) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            require(info.directApkUrl.endsWith(".apk", ignoreCase = true) || info.directApkUrl.contains("/releases/download/")) {
                "Прямая ссылка на .apk не найдена в релизе — откройте страницу релиза в браузере."
            }

            val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
            updatesDir.listFiles()?.forEach { it.delete() }
            val outFile = File(updatesDir, info.assetName.ifBlank { "update.apk" })

            var currentUrl = info.directApkUrl
            var conn: HttpURLConnection? = null
            for (hop in 0 until 5) {
                val c = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = false
                    connectTimeout = 15_000
                    readTimeout = 30_000
                    setRequestProperty("User-Agent", "mwExtendedRoutes/${BuildConfig.VERSION_NAME}")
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
                val total = activeConn.contentLengthLong.takeIf { it > 0 } ?: info.assetSizeBytes
                var downloaded = 0L
                var lastPct = -1

                activeConn.inputStream.use { input ->
                    FileOutputStream(outFile).use { output ->
                        val buffer = ByteArray(16 * 1024)
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            output.write(buffer, 0, read)
                            downloaded += read
                            if (total > 0) {
                                val pct = ((downloaded * 100L) / total).toInt().coerceIn(0, 100)
                                if (pct != lastPct) {
                                    lastPct = pct
                                    withContext(Dispatchers.Main) { onProgress(pct) }
                                }
                            }
                        }
                    }
                }
                withContext(Dispatchers.Main) { onProgress(100) }
                CoreState.appendLog("INFO", "Updater", "APK загружен: ${outFile.name} (${outFile.length() / 1024} КБ)")
                outFile
            } finally {
                activeConn.disconnect()
            }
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
