package ru.mwar.extendedroutes.service

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import ru.mwar.extendedroutes.data.CoreState
import java.io.File
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URLDecoder
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

data class ParsedWdttLink(
    val suggestedName: String,
    val peerAddr: String,
    val password: String,
    val hashes: List<String>,
    val workers: Int
)

data class PwdttProfile(
    val id: String,
    val proxyName: String,
    val groupName: String,
    val localPort: Int,
    val peerAddr: String,
    val password: String,
    val hashes: List<String>,
    val deviceId: String = UUID.randomUUID().toString(),
    val workers: Int = 18,
    val obfsMode: String = "audio",
    val turnTcp: Boolean = false,
    val enabled: Boolean = true,
    val rawLink: String = ""
)

object PwdttPrefs {
    private const val PREF_NAME = "mw_pwdtt_prefs"
    private const val KEY_PROFILES = "pwdtt_profiles_json"
    const val DEFAULT_FIRST_PROXY_NAME = "PWDTT"
    const val DEFAULT_FIRST_GROUP_NAME = "Proxy-PWDTT"
    const val DEFAULT_FIRST_PORT = 10808
    private const val BYEDPI_RESERVED_PORT = 10809

    fun loadProfiles(context: Context): List<PwdttProfile> {
        val raw = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .getString(KEY_PROFILES, null)
            .orEmpty()
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            val list = ArrayList<PwdttProfile>(arr.length())
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val hashesArr = obj.optJSONArray("hashes")
                val hashes = mutableListOf<String>()
                if (hashesArr != null) {
                    for (j in 0 until hashesArr.length()) {
                        val h = hashesArr.optString(j, "").trim()
                        if (h.isNotEmpty()) hashes.add(h)
                    }
                }
                val proxyName = obj.optString("proxyName", DEFAULT_FIRST_PROXY_NAME).trim()
                    .ifEmpty { DEFAULT_FIRST_PROXY_NAME }
                val groupName = obj.optString("groupName", "Proxy-$proxyName").trim()
                    .ifEmpty { "Proxy-$proxyName" }
                val port = obj.optInt("localPort", DEFAULT_FIRST_PORT)
                val peer = obj.optString("peerAddr", "").trim()
                val pass = obj.optString("password", "").trim()
                if (peer.isEmpty() || pass.isEmpty()) continue
                list.add(
                    PwdttProfile(
                        id = obj.optString("id", UUID.randomUUID().toString()),
                        proxyName = proxyName,
                        groupName = groupName,
                        localPort = port,
                        peerAddr = peer,
                        password = pass,
                        hashes = hashes,
                        deviceId = obj.optString("deviceId", UUID.randomUUID().toString())
                            .ifBlank { UUID.randomUUID().toString() },
                        workers = obj.optInt("workers", 18).coerceIn(9, 108),
                        obfsMode = if (obj.optString("obfsMode", "audio") == "video") "video" else "audio",
                        turnTcp = obj.optBoolean("turnTcp", false),
                        enabled = obj.optBoolean("enabled", true),
                        rawLink = obj.optString("rawLink", "")
                    )
                )
            }
            list
        }.getOrElse { emptyList() }
    }

    fun saveProfiles(context: Context, profiles: List<PwdttProfile>) {
        val arr = JSONArray()
        profiles.forEach { p ->
            val hashesArr = JSONArray()
            p.hashes.forEach { hashesArr.put(it) }
            arr.put(
                JSONObject().apply {
                    put("id", p.id)
                    put("proxyName", p.proxyName)
                    put("groupName", p.groupName)
                    put("localPort", p.localPort)
                    put("peerAddr", p.peerAddr)
                    put("password", p.password)
                    put("hashes", hashesArr)
                    put("deviceId", p.deviceId)
                    put("workers", p.workers)
                    put("obfsMode", p.obfsMode)
                    put("turnTcp", p.turnTcp)
                    put("enabled", p.enabled)
                    put("rawLink", p.rawLink)
                }
            )
        }
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_PROFILES, arr.toString())
            .apply()
    }

    fun nextAvailablePort(existing: List<PwdttProfile>): Int {
        val used = existing.map { it.localPort }.toSet()
        if (DEFAULT_FIRST_PORT !in used) return DEFAULT_FIRST_PORT
        var port = 10810
        while (port in used || port == BYEDPI_RESERVED_PORT) {
            port++
        }
        return port
    }

    fun normalizeHashToken(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        val marker = "/call/join/"
        val idx = trimmed.indexOf(marker, ignoreCase = true)
        val extracted = if (idx >= 0) {
            trimmed.substring(idx + marker.length)
                .substringBefore('?')
                .substringBefore('#')
                .substringBefore('/')
        } else {
            trimmed
        }
        return extracted.trim()
    }

    fun parseHashesInput(raw: String): List<String> {
        return raw.split(',', '\n', ';', ' ')
            .map { normalizeHashToken(it) }
            .filter { it.isNotEmpty() }
            .distinct()
            .take(4)
    }

    /**
     * Точный парсер ссылок luminescq/PWDTT:
     * 1) wdtt://<IP>:<DTLS_PORT>:<WG_PORT>:<PROXY_PORT>:<PASSWORD>[:<HASH1>,<HASH2>,...][#name]
     * 2) qwdtt://config?name=X&peer=IP:PORT&hashes=H1,H2&workers=N&port=PORT&pass=SECRET
     */
    fun parseWdttLink(raw: String): ParsedWdttLink? {
        val trimmed = raw.trim()
        return when {
            trimmed.startsWith("qwdtt://config?", ignoreCase = true) -> parseQwdttConfig(trimmed)
            trimmed.startsWith("wdtt://", ignoreCase = true) -> parseLegacyWdtt(trimmed)
            else -> null
        }
    }

    private fun parseQwdttConfig(raw: String): ParsedWdttLink? {
        val query = raw.substringAfter('?', "")
        if (query.isBlank()) return null
        val params = mutableMapOf<String, String>()
        query.split('&').forEach { pair ->
            if (pair.isBlank()) return@forEach
            val idx = pair.indexOf('=')
            if (idx > 0) {
                val k = decodeUrlPart(pair.substring(0, idx)).lowercase()
                val v = decodeUrlPart(pair.substring(idx + 1))
                params[k] = v
            }
        }
        val peer = params["peer"].orEmpty().trim()
        val pass = params["pass"].orEmpty().trim()
        if (peer.isEmpty() || pass.isEmpty()) return null
        val name = params["name"].orEmpty().trim()
        val hashes = parseHashesInput(params["hashes"].orEmpty())
        val workers = params["workers"]?.trim()?.toIntOrNull()?.takeIf { it in 9..108 } ?: 18
        return ParsedWdttLink(
            suggestedName = name,
            peerAddr = peer,
            password = pass,
            hashes = hashes,
            workers = workers
        )
    }

    private fun parseLegacyWdtt(raw: String): ParsedWdttLink? {
        val stripped = raw.substring(7).trim()
        val parts = stripped.split(':')
        if (parts.size < 5) return null
        val ip = parts[0].trim()
        val dtlsPort = parts[1].trim()
        val tail = parts.drop(4).joinToString(":")
        var name = ""
        val hashIdx = tail.lastIndexOf('#')
        val passwordAndHashes = if (hashIdx >= 0) {
            name = decodeUrlPart(tail.substring(hashIdx + 1)).trim()
            tail.substring(0, hashIdx)
        } else {
            tail
        }
        val colonIdx = passwordAndHashes.lastIndexOf(':')
        val password: String
        val hashes: List<String>
        if (colonIdx >= 0) {
            password = passwordAndHashes.substring(0, colonIdx).trim()
            hashes = parseHashesInput(passwordAndHashes.substring(colonIdx + 1))
        } else {
            password = passwordAndHashes.trim()
            hashes = emptyList()
        }
        if (ip.isEmpty() || dtlsPort.isEmpty() || password.isEmpty()) return null
        return ParsedWdttLink(
            suggestedName = name,
            peerAddr = "$ip:$dtlsPort",
            password = password,
            hashes = hashes,
            workers = 18
        )
    }

    private fun decodeUrlPart(s: String): String =
        runCatching { URLDecoder.decode(s, "UTF-8") }.getOrElse { s }

    fun buildShareLink(profile: PwdttProfile): String {
        val raw = profile.rawLink.trim()
        val parsedRaw = if (raw.isNotEmpty()) parseWdttLink(raw) else null
        if (parsedRaw != null &&
            parsedRaw.peerAddr == profile.peerAddr &&
            parsedRaw.password == profile.password &&
            parsedRaw.hashes == profile.hashes &&
            parsedRaw.workers == profile.workers
        ) {
            return raw
        }
        fun enc(v: String): String = runCatching {
            java.net.URLEncoder.encode(v, "UTF-8").replace("+", "%20")
        }.getOrDefault(v)
        val params = mutableListOf<String>()
        if (profile.proxyName.isNotBlank()) params.add("name=${enc(profile.proxyName)}")
        params.add("peer=${enc(profile.peerAddr)}")
        if (profile.hashes.isNotEmpty()) params.add("hashes=${enc(profile.hashes.joinToString(","))}")
        params.add("workers=${profile.workers}")
        params.add("port=${profile.localPort}")
        params.add("pass=${enc(profile.password)}")
        return "qwdtt://config?" + params.joinToString("&")
    }
}

class PwdttManager(private val context: Context) {

    private data class RunningProc(
        val profile: PwdttProfile,
        val process: Process,
        val logThread: Thread
    )

    private val running = ConcurrentHashMap<String, RunningProc>()

    private fun resolveBinary(): File? {
        val libDir = context.applicationInfo.nativeLibraryDir ?: return null
        val bin = File(libDir, "libpwdtt.so")
        return if (bin.exists()) bin else null
    }

    @Synchronized
    fun startAll(profiles: List<PwdttProfile>): Int {
        stopAll(silent = true)

        if (profiles.isEmpty()) {
            CoreState.setPwdttState(false, "Не настроен")
            return 0
        }

        val activeProfiles = profiles.filter { it.enabled }
        if (activeProfiles.isEmpty()) {
            CoreState.setPwdttState(false, "Отключён")
            return 0
        }

        val bin = resolveBinary()
        if (bin == null) {
            CoreState.appendLog("WARN", "PWDTT", "Бинарник libpwdtt.so не найден в nativeLibraryDir")
            CoreState.setPwdttState(false, "libpwdtt.so не найден")
            CoreState.reportErrorBanner("PWDTT", "Бинарник libpwdtt.so не найден")
            return 0
        }

        var startedCount = 0
        var reportedError = false
        val startedLabels = mutableListOf<String>()

        for (profile in activeProfiles) {
            if (profile.hashes.isEmpty()) {
                val msg = "Профиль ${profile.proxyName}: не заданы VK-хеши звонка"
                CoreState.appendLog("WARN", "PWDTT", msg)
                CoreState.reportErrorBanner("PWDTT · ${profile.proxyName}", "Не заданы VK-хеши звонка (ссылка wdtt://)")
                reportedError = true
                continue
            }
            val listenAddr = "127.0.0.1:${profile.localPort}"
            val cmd = mutableListOf(
                bin.absolutePath,
                "-name", profile.proxyName,
                "-peer", profile.peerAddr,
                "-password", profile.password,
                "-hashes", profile.hashes.joinToString(","),
                "-socks", listenAddr,
                "-device-id", profile.deviceId,
                "-workers", profile.workers.toString(),
                "-obfs", profile.obfsMode
            )
            if (profile.turnTcp) {
                cmd.add("-turn-tcp")
            }

            runCatching {
                val pb = ProcessBuilder(cmd)
                    .directory(context.filesDir)
                    .redirectErrorStream(true)
                val proc = pb.start()
                val lastErrorLine = java.util.concurrent.atomic.AtomicReference<String?>(null)
                val lastOutputLine = java.util.concurrent.atomic.AtomicReference<String?>(null)
                val readerThread = Thread {
                    try {
                        proc.inputStream.bufferedReader().useLines { lines ->
                            lines.forEach { line ->
                                val trimmed = line.trim()
                                if (trimmed.isNotEmpty()) {
                                    lastOutputLine.set(trimmed)
                                    val isErr = trimmed.contains("[ERROR]") ||
                                        trimmed.contains("fatal", ignoreCase = true) ||
                                        trimmed.contains("panic", ignoreCase = true) ||
                                        trimmed.contains("address already in use", ignoreCase = true)
                                    if (isErr) {
                                        lastErrorLine.set(trimmed.removePrefix("[ERROR]").trim())
                                    }
                                    val lvl = when {
                                        isErr -> "ERROR"
                                        trimmed.contains("[WARN]") -> "WARN"
                                        else -> "INFO"
                                    }
                                    CoreState.appendLog(lvl, "PWDTT", trimmed)
                                }
                            }
                        }
                    } catch (_: Throwable) {
                    }
                }.apply {
                    isDaemon = true
                    name = "pwdtt-log-${profile.proxyName}"
                    start()
                }

                var portReady = false
                for (attempt in 0 until 12) {
                    if (!proc.isAlive) break
                    if (probePort("127.0.0.1", profile.localPort)) {
                        portReady = true
                        break
                    }
                    runCatching { Thread.sleep(50) }
                }

                if (!proc.isAlive) {
                    runCatching { readerThread.join(100) }
                    val exitCode = runCatching { proc.exitValue() }.getOrDefault(-1)
                    val detail = lastErrorLine.get() ?: lastOutputLine.get()
                    val reason = if (!detail.isNullOrBlank()) {
                        "$detail (код $exitCode)"
                    } else {
                        "Процесс завершился сразу (код $exitCode)"
                    }
                    CoreState.appendLog("ERROR", "PWDTT", "Процесс ${profile.proxyName} не запустился: $reason")
                    CoreState.reportErrorBanner("PWDTT · ${profile.proxyName}", reason)
                    reportedError = true
                } else {
                    running[profile.id] = RunningProc(profile, proc, readerThread)
                    startedCount++
                    startedLabels.add("${profile.proxyName}:${profile.localPort}")
                    CoreState.appendLog(
                        "INFO",
                        "PWDTT",
                        "Запущен ${profile.proxyName} -> 127.0.0.1:${profile.localPort} (peer=${profile.peerAddr}, ready=$portReady)"
                    )
                }
            }.onFailure { t ->
                val errText = t.message?.takeIf { it.isNotBlank() } ?: t.javaClass.simpleName
                CoreState.appendLog("ERROR", "PWDTT", "Сбой запуска ${profile.proxyName}: $errText")
                CoreState.reportErrorBanner("PWDTT · ${profile.proxyName}", errText)
                reportedError = true
            }
        }

        if (startedCount > 0) {
            CoreState.setPwdttState(true, "Активен · ${startedLabels.joinToString(", ")}")
        } else {
            CoreState.setPwdttState(false, "Ошибка запуска")
            if (!reportedError) {
                CoreState.reportErrorBanner("PWDTT", "Не удалось запустить туннель PWDTT")
            }
        }
        return startedCount
    }

    @Synchronized
    fun stopAll(silent: Boolean = false) {
        val entries = running.values.toList()
        running.clear()
        for (item in entries) {
            runCatching {
                item.process.destroy()
                if (!item.process.waitFor(350, TimeUnit.MILLISECONDS)) {
                    item.process.destroyForcibly()
                    item.process.waitFor(200, TimeUnit.MILLISECONDS)
                }
            }
            for (attempt in 0 until 6) {
                if (!probePort("127.0.0.1", item.profile.localPort)) break
                runCatching { Thread.sleep(50) }
            }
            item.logThread.interrupt()
        }
        if (entries.isNotEmpty() && !silent) {
            CoreState.appendLog("INFO", "PWDTT", "Остановлено туннелей PWDTT: ${entries.size}")
        }
        CoreState.setPwdttState(false, "Остановлен")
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
}
