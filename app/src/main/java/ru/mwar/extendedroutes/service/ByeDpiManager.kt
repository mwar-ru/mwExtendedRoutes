package ru.mwar.extendedroutes.service

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import ru.mwar.extendedroutes.data.CoreState
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.TimeUnit

data class ByeDpiPreset(
    val title: String,
    val description: String,
    val args: String,
    val isCustom: Boolean = false
)

data class ByeDpiSettings(
    val enabled: Boolean = true,
    val args: String = DEFAULT_ARGS
) {
    companion object {
        const val LISTEN_HOST = "127.0.0.1"
        const val LISTEN_PORT = 10809
        const val DEFAULT_ARGS = "--split 1 --disorder 3 --oob 1 --tlsrec 3+h"

        val PRESETS = listOf(
            ByeDpiPreset(
                title = "Сбалансированный (YouTube + соцсети)",
                description = "Split + Disorder + OOB + TLS Record (универсальный)",
                args = "--split 1 --disorder 3 --oob 1 --tlsrec 3+h"
            ),
            ByeDpiPreset(
                title = "Быстрый TLS Record + Disorder",
                description = "Минимальная задержка, хорошо работает на Wi-Fi и роутерах",
                args = "--disorder 1 --tlsrec 1+s"
            ),
            ByeDpiPreset(
                title = "Мобильный 4G/5G (OOB + Split)",
                description = "Усиленное разбиение SNI для мобильных операторов",
                args = "--split 2 --disorder 3 --oob 1 --tlsrec 1+s"
            ),
            ByeDpiPreset(
                title = "Строгий DPI (Fake TTL + Disorder)",
                description = "Подмена TTL=8 + Disorder для жёсткой фильтрации",
                args = "--fake -1 --ttl 8 --disorder 1 --tlsrec 1+s"
            ),
            ByeDpiPreset(
                title = "Авто-подбор (torst fallback)",
                description = "Применяет обход только при RST или таймауте от провайдера",
                args = "--auto=torst --disorder 1 --tlsrec 1+s --oob 1"
            )
        )
    }
}

object ByeDpiPrefs {
    private const val PREF_NAME = "mw_byedpi_prefs"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_ARGS = "args"
    private const val KEY_CUSTOM_PRESETS = "custom_presets_json"

    fun load(context: Context): ByeDpiSettings {
        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val enabled = prefs.getBoolean(KEY_ENABLED, true)
        val args = prefs.getString(KEY_ARGS, ByeDpiSettings.DEFAULT_ARGS)
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: ByeDpiSettings.DEFAULT_ARGS
        return ByeDpiSettings(enabled = enabled, args = args)
    }

    fun save(context: Context, settings: ByeDpiSettings) {
        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        prefs.edit()
            .putBoolean(KEY_ENABLED, settings.enabled)
            .putString(KEY_ARGS, settings.args.trim().ifEmpty { ByeDpiSettings.DEFAULT_ARGS })
            .apply()
    }

    fun loadCustomPresets(context: Context): List<ByeDpiPreset> {
        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_CUSTOM_PRESETS, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            val list = mutableListOf<ByeDpiPreset>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val title = obj.optString("title").trim()
                val args = obj.optString("args").trim()
                if (title.isNotEmpty() && args.isNotEmpty()) {
                    list.add(
                        ByeDpiPreset(
                            title = title,
                            description = "Пользовательский пресет",
                            args = args,
                            isCustom = true
                        )
                    )
                }
            }
            list
        }.getOrDefault(emptyList())
    }

    fun saveCustomPreset(context: Context, title: String, args: String): List<ByeDpiPreset> {
        val cleanTitle = title.trim().take(48)
        val cleanArgs = args.trim()
        if (cleanTitle.isEmpty() || cleanArgs.isEmpty()) return loadCustomPresets(context)
        val current = loadCustomPresets(context).filterNot { it.title.equals(cleanTitle, ignoreCase = true) }
        val updated = listOf(
            ByeDpiPreset(
                title = cleanTitle,
                description = "Пользовательский пресет",
                args = cleanArgs,
                isCustom = true
            )
        ) + current
        persistCustomPresets(context, updated)
        return updated
    }

    fun deleteCustomPreset(context: Context, title: String): List<ByeDpiPreset> {
        val updated = loadCustomPresets(context).filterNot { it.title == title }
        persistCustomPresets(context, updated)
        return updated
    }

    private fun persistCustomPresets(context: Context, presets: List<ByeDpiPreset>) {
        val arr = JSONArray()
        for (p in presets) {
            val obj = JSONObject()
            obj.put("title", p.title)
            obj.put("args", p.args)
            arr.put(obj)
        }
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_CUSTOM_PRESETS, arr.toString())
            .apply()
    }
}

class ByeDpiManager(private val context: Context) {
    @Volatile
    private var process: Process? = null

    @Volatile
    private var logThread: Thread? = null

    @Synchronized
    fun start(settings: ByeDpiSettings): Boolean {
        stop(silent = true)

        if (!settings.enabled) {
            CoreState.setByeDpiState(false, "Отключён в настройках")
            return false
        }

        val bin = File(context.applicationInfo.nativeLibraryDir, "libciadpi.so")
        if (!bin.exists()) {
            val msg = "Бинарник libciadpi.so не найден в ${context.applicationInfo.nativeLibraryDir}"
            CoreState.appendLog("ERROR", "ByeDPI", msg)
            CoreState.setByeDpiState(false, "Ошибка: libciadpi.so не найден")
            return false
        }

        val parsedExtraArgs = sanitizeUserArgs(splitShellArgs(settings.args))
        val cmd = mutableListOf(
            bin.absolutePath,
            "--ip", ByeDpiSettings.LISTEN_HOST,
            "--port", ByeDpiSettings.LISTEN_PORT.toString()
        )
        cmd.addAll(parsedExtraArgs)

        return try {
            CoreState.appendLog("INFO", "ByeDPI", "Запуск: ciadpi --ip 127.0.0.1 --port 10809 ${parsedExtraArgs.joinToString(" ")}")
            val proc = ProcessBuilder(cmd)
                .directory(context.filesDir)
                .redirectErrorStream(true)
                .start()
            process = proc

            val reader = Thread({
                try {
                    BufferedReader(InputStreamReader(proc.inputStream)).use { br ->
                        var line: String?
                        while (br.readLine().also { line = it } != null) {
                            val text = line?.trim().orEmpty()
                            if (text.isNotEmpty()) {
                                val lvl = if (text.contains("error", ignoreCase = true) || text.contains("invalid", ignoreCase = true)) "ERROR" else "INFO"
                                CoreState.appendLog(lvl, "ByeDPI", text)
                            }
                        }
                    }
                } catch (_: Throwable) {
                } finally {
                    if (process === proc) {
                        val code = runCatching { proc.exitValue() }.getOrNull()
                        if (code != null) {
                            CoreState.setByeDpiState(false, "Завершён (код $code)")
                            CoreState.appendLog("WARN", "ByeDPI", "Процесс libciadpi.so завершился (код $code)")
                        }
                    }
                }
            }, "mw-byedpi-log").apply {
                isDaemon = true
                start()
            }
            logThread = reader

            // Ждём до 450мс, пока SOCKS5 откроет порт 127.0.0.1:10809
            var listening = false
            for (attempt in 0 until 9) {
                if (!proc.isAlive) break
                if (probePort(ByeDpiSettings.LISTEN_HOST, ByeDpiSettings.LISTEN_PORT)) {
                    listening = true
                    break
                }
                Thread.sleep(50)
            }

            if (!proc.isAlive) {
                val exitCode = runCatching { proc.exitValue() }.getOrDefault(-1)
                CoreState.setByeDpiState(false, "Ошибка аргументов (код $exitCode)")
                CoreState.appendLog("ERROR", "ByeDPI", "Не удалось запустить ByeDPI (код $exitCode) — проверьте аргументы в Логах")
                false
            } else {
                val statusLabel = if (listening) {
                    "Активен · 127.0.0.1:10809"
                } else {
                    "Запущен · 127.0.0.1:10809"
                }
                CoreState.setByeDpiState(true, statusLabel)
                CoreState.appendLog("INFO", "ByeDPI", "SOCKS5 готов на 127.0.0.1:10809 (исключён из tun0 через UID)")
                true
            }
        } catch (t: Throwable) {
            CoreState.appendLog("ERROR", "ByeDPI", "Сбой запуска: ${t.message}")
            CoreState.setByeDpiState(false, "Ошибка: ${t.message}")
            false
        }
    }

    @Synchronized
    fun stop(silent: Boolean = false) {
        val proc = process
        process = null
        if (proc != null) {
            runCatching {
                proc.destroy()
                if (!proc.waitFor(350, TimeUnit.MILLISECONDS)) {
                    proc.destroyForcibly()
                    proc.waitFor(200, TimeUnit.MILLISECONDS)
                }
            }
            // Ждём фактического освобождения локального порта 10809, чтобы быстрый перезапуск не ловил EADDRINUSE
            for (attempt in 0 until 6) {
                if (!probePort(ByeDpiSettings.LISTEN_HOST, ByeDpiSettings.LISTEN_PORT)) {
                    break
                }
                runCatching { Thread.sleep(50) }
            }
            if (!silent) {
                CoreState.appendLog("INFO", "ByeDPI", "Локальный SOCKS5 127.0.0.1:10809 остановлен")
            }
        }
        logThread?.interrupt()
        logThread = null
        CoreState.setByeDpiState(false, "Остановлен")
    }

    private fun probePort(host: String, port: Int): Boolean {
        return try {
            Socket().use { s ->
                s.connect(InetSocketAddress(host, port), 120)
                true
            }
        } catch (_: Throwable) {
            false
        }
    }

    private fun sanitizeUserArgs(tokens: List<String>): List<String> {
        val out = mutableListOf<String>()
        var i = 0
        if (tokens.isNotEmpty() && (tokens[0] == "ciadpi" || tokens[0] == "./ciadpi" || tokens[0].endsWith("libciadpi.so"))) {
            i = 1
        }
        while (i < tokens.size) {
            val t = tokens[i]
            // Не даём переопределить локальный адрес/порт 127.0.0.1:10809 из конфига mihomo
            if (t == "-i" || t == "--ip" || t == "-p" || t == "--port") {
                i += 2
                continue
            }
            if (t.startsWith("--ip=") || t.startsWith("--port=")) {
                i += 1
                continue
            }
            out.add(t)
            i += 1
        }
        return out
    }

    private fun splitShellArgs(raw: String): List<String> {
        val tokens = mutableListOf<String>()
        val cur = StringBuilder()
        var quote: Char? = null
        for (ch in raw.trim()) {
            when {
                quote != null -> {
                    if (ch == quote) quote = null else cur.append(ch)
                }
                ch == '"' || ch == '\'' -> quote = ch
                ch.isWhitespace() -> {
                    if (cur.isNotEmpty()) {
                        tokens.add(cur.toString())
                        cur.setLength(0)
                    }
                }
                else -> cur.append(ch)
            }
        }
        if (cur.isNotEmpty()) {
            tokens.add(cur.toString())
        }
        return tokens
    }
}
