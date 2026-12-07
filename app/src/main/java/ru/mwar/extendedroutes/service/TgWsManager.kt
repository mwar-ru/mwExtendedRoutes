package ru.mwar.extendedroutes.service

import android.content.Context
import org.json.JSONObject
import ru.mwar.extendedroutes.data.CoreState
import ru.mwar.extendedroutes.data.ProxyLinkParser
import ru.mwar.extendedroutes.jni.CoreBridge
import java.net.HttpURLConnection
import java.net.URL

data class TgWsSettings(
    val enabled: Boolean = false,
    val port: Int = 10810,
    val dcIps: String = DEFAULT_DC_IPS,
    val verbose: Boolean = false
) {
    companion object {
        const val RECOMMENDED_VERSION = "1.12.0"
        const val PROXY_NAME = "TG-WS-Proxy"
        const val DEFAULT_PORT = 10810
        const val DEFAULT_DC_IPS = "2:149.154.167.220,4:149.154.167.220"
    }
}

data class TgWsReleaseCheck(
    val currentVersion: String = TgWsSettings.RECOMMENDED_VERSION,
    val latestVersion: String = "",
    val hasUpdate: Boolean = false,
    val releaseUrl: String = "https://github.com/Flowseal/tg-ws-proxy/releases",
    val message: String = ""
)

object TgWsPrefs {
    private const val PREFS_NAME = "mw_tgws_prefs"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_PORT = "port"
    private const val KEY_DC_IPS = "dc_ips"
    private const val KEY_VERBOSE = "verbose"

    fun load(context: Context): TgWsSettings {
        val sp = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return TgWsSettings(
            enabled = sp.getBoolean(KEY_ENABLED, false),
            port = sp.getInt(KEY_PORT, TgWsSettings.DEFAULT_PORT).coerceIn(1024, 65535),
            dcIps = sp.getString(KEY_DC_IPS, TgWsSettings.DEFAULT_DC_IPS)
                ?.takeIf { it.isNotBlank() } ?: TgWsSettings.DEFAULT_DC_IPS,
            verbose = sp.getBoolean(KEY_VERBOSE, false)
        )
    }

    fun save(context: Context, settings: TgWsSettings) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_ENABLED, settings.enabled)
            .putInt(KEY_PORT, settings.port.coerceIn(1024, 65535))
            .putString(KEY_DC_IPS, settings.dcIps.trim().ifBlank { TgWsSettings.DEFAULT_DC_IPS })
            .putBoolean(KEY_VERBOSE, settings.verbose)
            .apply()
    }
}

class TgWsManager(private val context: Context) {

    /**
     * Проверяет, присутствует ли TG-WS-Proxy в YAML исключительно в закомментированном виде.
     * Если пользователь явно закомментировал узел в YAML — не запускаем процесс и не тратим ресурсы.
     */
    fun isExplicitlyCommentedOutInYaml(rawYaml: String): Boolean {
        val entries = ProxyLinkParser.extractProxiesFromYaml(rawYaml)
            .filter { it.name.equals(TgWsSettings.PROXY_NAME, ignoreCase = true) }
        return entries.isNotEmpty() && entries.none { it.enabled }
    }

    fun shouldRun(settings: TgWsSettings, rawYaml: String): Boolean {
        if (!settings.enabled) return false
        if (isExplicitlyCommentedOutInYaml(rawYaml)) return false
        return true
    }

    fun startIfActive(settings: TgWsSettings, rawYaml: String): Boolean {
        if (!settings.enabled) {
            stop(silent = true)
            CoreState.setTgWsState(false, "Отключён (v${TgWsSettings.RECOMMENDED_VERSION})")
            return false
        }
        if (isExplicitlyCommentedOutInYaml(rawYaml)) {
            stop(silent = true)
            CoreState.setTgWsState(false, "Закомментирован в YAML")
            CoreState.appendLog("INFO", "TG-WS", "TG-WS-Proxy закомментирован в YAML — запуск пропущен")
            return false
        }
        if (!CoreBridge.isNativeLoaded()) {
            CoreState.setTgWsState(false, "libmwcore.so не загружен")
            return false
        }
        val listenAddr = "127.0.0.1:${settings.port}"
        val err = CoreBridge.startTgWs(listenAddr, settings.dcIps, settings.verbose)
        return if (err.isBlank()) {
            CoreState.setTgWsState(true, "Активен :${settings.port} (v${TgWsSettings.RECOMMENDED_VERSION})")
            CoreState.appendLog("INFO", "TG-WS", "Встроенный TG-WS-Proxy v${TgWsSettings.RECOMMENDED_VERSION} запущен на $listenAddr")
            true
        } else {
            CoreState.setTgWsState(false, "Ошибка: $err")
            CoreState.appendLog("ERROR", "TG-WS", "Ошибка запуска: $err")
            false
        }
    }

    fun stop(silent: Boolean = false) {
        if (CoreBridge.isNativeLoaded()) {
            CoreBridge.stopTgWs()
        }
        val settings = TgWsPrefs.load(context)
        val status = if (settings.enabled) {
            "Ожидает запуска VPN (v${TgWsSettings.RECOMMENDED_VERSION})"
        } else {
            "Отключён (v${TgWsSettings.RECOMMENDED_VERSION})"
        }
        CoreState.setTgWsState(false, status)
        if (!silent) {
            CoreState.appendLog("INFO", "TG-WS", "TG-WS-Proxy остановлен")
        }
    }

    companion object {
        /**
         * Автоматически добавляет TG-WS-Proxy в runtime-YAML при явном включении,
         * если узел отсутствует в пользовательском конфиге (и не закомментирован вручную).
         */
        fun ensureInjectedInRuntimeYaml(rawYaml: String, settings: TgWsSettings): String {
            if (!settings.enabled) return rawYaml
            val entries = ProxyLinkParser.extractProxiesFromYaml(rawYaml)
                .filter { it.name.equals(TgWsSettings.PROXY_NAME, ignoreCase = true) }
            if (entries.isNotEmpty()) {
                // Если уже есть (активный или намеренно закомментированный) — уважаем YAML пользователя
                return rawYaml
            }
            val block = buildString {
                append("  - name: \"${TgWsSettings.PROXY_NAME}\"\n")
                append("    type: socks5\n")
                append("    server: 127.0.0.1\n")
                append("    port: ${settings.port}\n")
                append("    udp: false")
            }
            val lines = rawYaml.replace("\r\n", "\n").split("\n").toMutableList()
            val proxiesIdx = lines.indexOfFirst {
                it.isNotEmpty() && it[0] != ' ' && it[0] != '\t' && it.trim().startsWith("proxies:")
            }
            if (proxiesIdx >= 0) {
                lines.add(proxiesIdx + 1, block)
                return lines.joinToString("\n")
            }
            return rawYaml + "\nproxies:\n" + block + "\n"
        }

        fun checkLatestRelease(): TgWsReleaseCheck {
            val current = TgWsSettings.RECOMMENDED_VERSION
            val apiUrl = "https://api.github.com/repos/Flowseal/tg-ws-proxy/releases/latest"
            var conn: HttpURLConnection? = null
            return try {
                conn = (URL(apiUrl).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 7000
                    readTimeout = 7000
                    setRequestProperty("User-Agent", "mwExtendedRoutes/0.6.0")
                    setRequestProperty("Accept", "application/vnd.github+json")
                }
                if (conn.responseCode in 200..299) {
                    val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                    val json = JSONObject(body)
                    val tag = json.optString("tag_name", "").trim().removePrefix("v")
                    val htmlUrl = json.optString("html_url", "https://github.com/Flowseal/tg-ws-proxy/releases")
                    val newer = tag.isNotBlank() && compareSemver(tag, current) > 0
                    TgWsReleaseCheck(
                        currentVersion = current,
                        latestVersion = tag.ifBlank { current },
                        hasUpdate = newer,
                        releaseUrl = htmlUrl,
                        message = if (newer) {
                            "Доступна новая версия Flowseal/tg-ws-proxy v$tag (встроена v$current)"
                        } else {
                            "Используется актуальная база v$current"
                        }
                    )
                } else {
                    TgWsReleaseCheck(
                        currentVersion = current,
                        message = "GitHub HTTP ${conn.responseCode}"
                    )
                }
            } catch (t: Throwable) {
                TgWsReleaseCheck(
                    currentVersion = current,
                    message = "Ошибка проверки: ${t.message ?: t.javaClass.simpleName}"
                )
            } finally {
                runCatching { conn?.disconnect() }
            }
        }

        fun compareSemver(a: String, b: String): Int {
            val pa = a.removePrefix("v").split('.').map { it.takeWhile(Char::isDigit).toIntOrNull() ?: 0 }
            val pb = b.removePrefix("v").split('.').map { it.takeWhile(Char::isDigit).toIntOrNull() ?: 0 }
            val maxLen = maxOf(pa.size, pb.size)
            for (i in 0 until maxLen) {
                val da = pa.getOrElse(i) { 0 }
                val db = pb.getOrElse(i) { 0 }
                if (da != db) return da.compareTo(db)
            }
            return 0
        }
    }
}
