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
        const val DEFAULT_FAKE_SNI = "google.com"

        private val BASE_PRESETS = listOf(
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
            ),
            ByeDpiPreset(
                title = "ByeByeDPI #9 ★ (Каскад Split + Disorder + OOB)",
                description = "Рекомендуемая стратегия #L9 из romanvht/ByeByeDPI (d1 + q2 + каскад 3..35+s)",
                args = "-d1 -q2 -a1 -At,r,s,c -s5 -o1+s -d3+s -s6+s -d9+s -s12+s -d15+s -s20+s -d25+s -s30+s -d35+s -a1"
            )
        )

        // Полный набор стратегий из romanvht/ByeByeDPI (app/src/main/assets/proxytest_strategies.list)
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

        val PRESETS: List<ByeDpiPreset> = BASE_PRESETS + BYEBYEDPI_STRATEGIES.map { (lineNum, rawStrategy) ->
            val hasSni = rawStrategy.contains("{sni}")
            val resolvedArgs = rawStrategy.replace("{sni}", DEFAULT_FAKE_SNI)
            ByeDpiPreset(
                title = "ByeByeDPI #$lineNum",
                description = if (hasSni) {
                    "Стратегия #$lineNum из proxytest_strategies.list (Fake SNI: $DEFAULT_FAKE_SNI)"
                } else {
                    "Стратегия #$lineNum из romanvht/ByeByeDPI (proxytest_strategies.list)"
                },
                args = resolvedArgs
            )
        }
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
            val cleanedToken = if (t == "{sni}" || t == "\"{sni}\"") {
                ByeDpiSettings.DEFAULT_FAKE_SNI
            } else {
                t.replace("{sni}", ByeDpiSettings.DEFAULT_FAKE_SNI)
            }
            out.add(cleanedToken)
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
