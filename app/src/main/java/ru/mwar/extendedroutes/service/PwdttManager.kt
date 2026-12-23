package ru.mwar.extendedroutes.service

import android.content.Context
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import ru.mwar.extendedroutes.data.CoreState
import java.io.File
import java.io.OutputStreamWriter
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URLDecoder
import java.security.SecureRandom
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

data class ParsedWdttLink(
    val suggestedName: String,
    val peerAddr: String,
    val password: String,
    val hashes: List<String>,
    val workers: Int,
    val vkTeams: Boolean = false,
    val turnSni: String = ""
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
    val workers: Int = 24,
    val obfsMode: String = "audio",
    val turnTcp: Boolean = false,
    val enabled: Boolean = true,
    val rawLink: String = "",
    val vkTeams: Boolean = true,
    val turnSni: String = "",
    val lastWorkingLink: String = "",
    val lastWorkingDeviceId: String = ""
)

object PwdttPrefs {
    private const val PREF_NAME = "mw_pwdtt_prefs"
    private const val KEY_PROFILES = "pwdtt_profiles_json"
    private const val KEY_TEAMS_KEY = "wdtt_teams_key_b64url"
    private const val KEY_LOCAL_DEVICE_ID = "wdtt_local_device_id"
    private const val KEY_KNOWN_PAIRS = "wdtt_known_pairs_json"
    const val DEFAULT_FIRST_PROXY_NAME = "WDTT"
    const val DEFAULT_FIRST_GROUP_NAME = ""
    const val DEFAULT_FIRST_PORT = 10808
    private const val BYEDPI_RESERVED_PORT = 10809

    fun getOrCreateLocalDeviceId(context: Context): String {
        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val existing = prefs.getString(KEY_LOCAL_DEVICE_ID, null).orEmpty().trim()
        if (existing.isNotEmpty()) return existing
        val created = UUID.randomUUID().toString()
        prefs.edit().putString(KEY_LOCAL_DEVICE_ID, created).apply()
        return created
    }

    fun loadKnownPairs(context: Context): Map<String, String> {
        val raw = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .getString(KEY_KNOWN_PAIRS, null) ?: return emptyMap()
        return runCatching {
            val obj = JSONObject(raw)
            buildMap {
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val k = keys.next().trim()
                    val v = obj.optString(k, "").trim()
                    if (k.isNotEmpty() && v.isNotEmpty()) put(k, v)
                }
            }
        }.getOrDefault(emptyMap())
    }

    fun lookupWorkingDeviceId(context: Context, link: String): String {
        val clean = link.trim()
        if (clean.isEmpty()) return ""
        return loadKnownPairs(context)[clean].orEmpty().trim()
    }

    fun recordWorkingPair(context: Context, link: String, deviceId: String) {
        val cleanLink = link.trim()
        val cleanDev = deviceId.trim()
        if (cleanLink.isEmpty() || cleanDev.isEmpty()) return
        val map = LinkedHashMap<String, String>(loadKnownPairs(context))
        map[cleanLink] = cleanDev
        val obj = JSONObject()
        map.forEach { (k, v) -> obj.put(k, v) }
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_KNOWN_PAIRS, obj.toString())
            .apply()
    }

    fun mergeKnownPairs(context: Context, incoming: Map<String, String>) {
        if (incoming.isEmpty()) return
        val map = LinkedHashMap<String, String>(loadKnownPairs(context))
        var changed = false
        incoming.forEach { (k, v) ->
            val ck = k.trim()
            val cv = v.trim()
            if (ck.isNotEmpty() && cv.isNotEmpty() && map[ck] != cv) {
                map[ck] = cv
                changed = true
            }
        }
        if (changed) {
            val obj = JSONObject()
            map.forEach { (k, v) -> obj.put(k, v) }
            context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_KNOWN_PAIRS, obj.toString())
                .apply()
        }
    }

    fun recordProfileWorkingPair(context: Context, profileId: String, link: String, deviceId: String) {
        val cleanLink = link.trim()
        val cleanDev = deviceId.trim()
        if (cleanLink.isEmpty() || cleanDev.isEmpty()) return
        recordWorkingPair(context, cleanLink, cleanDev)
        val current = loadProfiles(context)
        val updated = current.map { p ->
            if (p.id == profileId && (p.lastWorkingLink != cleanLink || p.lastWorkingDeviceId != cleanDev)) {
                p.copy(lastWorkingLink = cleanLink, lastWorkingDeviceId = cleanDev)
            } else p
        }
        if (updated != current) {
            saveProfiles(context, updated)
        }
    }

    fun resolveEffectiveProfiles(
        context: Context,
        profiles: List<PwdttProfile>,
        activeProfileWdttLinkOverride: String,
        profileLastWorkingLink: String = "",
        profileLastWorkingDeviceId: String = ""
    ): List<PwdttProfile> {
        val cleanOverride = activeProfileWdttLinkOverride.trim()
        if (cleanOverride.isBlank()) return profiles
        val parsed = parseWdttLink(cleanOverride) ?: return profiles
        if (parsed.password.isBlank()) return profiles
        val knownDevId = lookupWorkingDeviceId(context, cleanOverride)
            .ifBlank {
                if (profileLastWorkingLink.trim() == cleanOverride) profileLastWorkingDeviceId.trim() else ""
            }
        val localDevId = getOrCreateLocalDeviceId(context)
        if (profiles.isEmpty()) {
            return listOf(
                PwdttProfile(
                    id = "wdtt-profile-override",
                    proxyName = DEFAULT_FIRST_PROXY_NAME,
                    groupName = "",
                    localPort = DEFAULT_FIRST_PORT,
                    peerAddr = parsed.peerAddr,
                    password = parsed.password,
                    hashes = parsed.hashes,
                    deviceId = knownDevId.ifBlank { localDevId },
                    workers = normalizeWorkers(parsed.workers),
                    obfsMode = "video",
                    turnTcp = false,
                    enabled = true,
                    rawLink = cleanOverride,
                    vkTeams = parsed.vkTeams || parsed.hashes.isEmpty(),
                    turnSni = parsed.turnSni
                )
            )
        }
        val targetIdx = profiles.indexOfFirst { it.enabled }.takeIf { it >= 0 } ?: 0
        return profiles.mapIndexed { idx, p ->
            if (idx != targetIdx) p
            else {
                val sameLink = p.rawLink.trim() == cleanOverride
                val resolvedDev = when {
                    knownDevId.isNotBlank() -> knownDevId
                    sameLink && p.deviceId.isNotBlank() -> p.deviceId
                    else -> localDevId
                }
                p.copy(
                    peerAddr = parsed.peerAddr,
                    password = parsed.password,
                    hashes = parsed.hashes,
                    deviceId = resolvedDev,
                    workers = normalizeWorkers(parsed.workers),
                    turnTcp = p.turnTcp,
                    rawLink = cleanOverride,
                    vkTeams = parsed.vkTeams || parsed.hashes.isEmpty(),
                    turnSni = parsed.turnSni.ifBlank { p.turnSni },
                    enabled = true
                )
            }
        }
    }

    fun getOrCreateTeamsKey(context: Context): String {
        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val existing = prefs.getString(KEY_TEAMS_KEY, null).orEmpty().trim()
        if (existing.length >= 40) return existing
        val bytes = ByteArray(32)
        SecureRandom().nextBytes(bytes)
        val encoded = Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
        prefs.edit().putString(KEY_TEAMS_KEY, encoded).apply()
        return encoded
    }

    fun normalizeWorkers(raw: Int): Int {
        val clamped = raw.coerceIn(9, 108)
        return ((clamped / 9) * 9).coerceAtLeast(9)
    }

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
                val rawProxyName = obj.optString("proxyName", DEFAULT_FIRST_PROXY_NAME).trim()
                    .ifEmpty { DEFAULT_FIRST_PROXY_NAME }
                val proxyName = if (rawProxyName.equals("PWDTT", ignoreCase = true)) {
                    DEFAULT_FIRST_PROXY_NAME
                } else {
                    rawProxyName
                }
                val port = obj.optInt("localPort", DEFAULT_FIRST_PORT)
                val peer = obj.optString("peerAddr", "").trim()
                val pass = obj.optString("password", "").trim()
                if (peer.isEmpty() || pass.isEmpty()) continue
                list.add(
                    PwdttProfile(
                        id = obj.optString("id", UUID.randomUUID().toString()),
                        proxyName = proxyName,
                        groupName = "",
                        localPort = port,
                        peerAddr = peer,
                        password = pass,
                        hashes = hashes,
                        deviceId = obj.optString("deviceId", UUID.randomUUID().toString())
                            .ifBlank { UUID.randomUUID().toString() },
                        workers = normalizeWorkers(obj.optInt("workers", 18)),
                        obfsMode = if (obj.optString("obfsMode", "audio") == "video") "video" else "audio",
                        turnTcp = obj.optBoolean("turnTcp", false),
                        enabled = obj.optBoolean("enabled", true),
                        rawLink = obj.optString("rawLink", ""),
                        vkTeams = obj.optBoolean("vkTeams", true) || hashes.isEmpty(),
                        turnSni = obj.optString("turnSni", "").trim(),
                        lastWorkingLink = obj.optString("lastWorkingLink", "").trim(),
                        lastWorkingDeviceId = obj.optString("lastWorkingDeviceId", "").trim()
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
                    put("workers", normalizeWorkers(p.workers))
                    put("obfsMode", p.obfsMode)
                    put("turnTcp", p.turnTcp)
                    put("enabled", p.enabled)
                    put("rawLink", p.rawLink)
                    put("vkTeams", p.vkTeams)
                    put("turnSni", p.turnSni)
                    if (p.lastWorkingLink.isNotBlank()) put("lastWorkingLink", p.lastWorkingLink.trim())
                    if (p.lastWorkingDeviceId.isNotBlank()) put("lastWorkingDeviceId", p.lastWorkingDeviceId.trim())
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
     * Универсальный парсер ссылок Ivan4537/WDTT-Plus (TARVIS) + обратная совместимость:
     * 1) wdtt://connect?v=1&host=IP&dtls=PORT&wg=PORT&local=PORT&password=PASS&hashes=H1,H2&name=X&max_workers=N
     * 2) tarvis://connect?...
     * 3) wdtt://<IP>:<DTLS_PORT>:<WG_PORT>:<PROXY_PORT>:<PASSWORD>[:<HASH1>,<HASH2>,...][#name]
     * 4) qwdtt://config?name=X&peer=IP:PORT&hashes=H1,H2&workers=N&port=PORT&pass=SECRET
     */
    fun parseWdttLink(raw: String): ParsedWdttLink? {
        val trimmed = raw.trim()
        return when {
            trimmed.startsWith("wdtt://connect?", ignoreCase = true) ||
                trimmed.startsWith("tarvis://connect?", ignoreCase = true) -> parseWdttPlusConnect(trimmed)
            trimmed.startsWith("qwdtt://config?", ignoreCase = true) -> parseQwdttConfig(trimmed)
            trimmed.startsWith("wdtt://", ignoreCase = true) ||
                trimmed.startsWith("tarvis://", ignoreCase = true) -> parseLegacyWdtt(trimmed)
            else -> null
        }
    }

    private fun parseQueryMap(raw: String): Map<String, String> {
        val query = raw.substringAfter('?', "")
        if (query.isBlank()) return emptyMap()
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
        return params
    }

    private fun parseWdttPlusConnect(raw: String): ParsedWdttLink? {
        val params = parseQueryMap(raw)
        val host = params["host"].orEmpty().trim()
        val dtls = params["dtls"]?.trim()?.toIntOrNull()
        val peer = params["peer"].orEmpty().trim().ifEmpty {
            if (host.isNotEmpty() && dtls != null) "$host:$dtls" else ""
        }
        var pass = params["password"].orEmpty().ifEmpty { params["pass"].orEmpty() }.trim()
        var hashesRaw = params["hashes"].orEmpty().ifEmpty { params["hash"].orEmpty() }.trim()
        if (hashesRaw.isEmpty()) {
            val gluedIdx = pass.indexOf("hashes=", ignoreCase = true)
            if (gluedIdx >= 0) {
                hashesRaw = pass.substring(gluedIdx + "hashes=".length).trim()
                pass = pass.substring(0, gluedIdx).trim()
            } else {
                val gluedSingle = pass.indexOf("hash=", ignoreCase = true)
                if (gluedSingle >= 0) {
                    hashesRaw = pass.substring(gluedSingle + "hash=".length).trim()
                    pass = pass.substring(0, gluedSingle).trim()
                }
            }
        }
        if (peer.isEmpty() || pass.isEmpty()) return null
        val name = params["name"].orEmpty().trim()
        val hashes = parseHashesInput(hashesRaw)
        val rawWorkers = params["max_workers"]?.trim()?.toIntOrNull()
            ?: params["workers"]?.trim()?.toIntOrNull()
            ?: 18
        val explicitTeams = (params["vk_teams"] ?: params["teams"]).orEmpty().trim()
        val vkTeams = when {
            explicitTeams.equals("false", true) || explicitTeams == "0" -> hashes.isEmpty()
            explicitTeams.equals("true", true) || explicitTeams == "1" -> true
            else -> hashes.isEmpty()
        }
        val turnSni = params["sni"].orEmpty().ifEmpty { params["turn_sni"].orEmpty() }.trim()
        return ParsedWdttLink(
            suggestedName = name,
            peerAddr = peer,
            password = pass,
            hashes = hashes,
            workers = normalizeWorkers(rawWorkers),
            vkTeams = vkTeams,
            turnSni = turnSni
        )
    }

    private fun parseQwdttConfig(raw: String): ParsedWdttLink? {
        val params = parseQueryMap(raw)
        val peer = params["peer"].orEmpty().trim()
        val pass = params["pass"].orEmpty().ifEmpty { params["password"].orEmpty() }.trim()
        if (peer.isEmpty() || pass.isEmpty()) return null
        val name = params["name"].orEmpty().trim()
        val hashes = parseHashesInput(params["hashes"].orEmpty())
        val workers = normalizeWorkers(params["workers"]?.trim()?.toIntOrNull() ?: 24)
        return ParsedWdttLink(
            suggestedName = name,
            peerAddr = peer,
            password = pass,
            hashes = hashes,
            workers = workers,
            vkTeams = hashes.isEmpty()
        )
    }

    private fun parseLegacyWdtt(raw: String): ParsedWdttLink? {
        val stripped = raw.substringAfter("://").trim()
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
            workers = 24,
            vkTeams = hashes.isEmpty()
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
            parsedRaw.workers == normalizeWorkers(profile.workers)
        ) {
            return raw
        }
        fun enc(v: String): String = runCatching {
            java.net.URLEncoder.encode(v, "UTF-8").replace("+", "%20")
        }.getOrDefault(v)
        val hostPart = profile.peerAddr.substringBeforeLast(':').trim()
        val dtlsPart = profile.peerAddr.substringAfterLast(':', "56000").trim()
        val params = mutableListOf(
            "v=1",
            "host=${enc(hostPart)}",
            "dtls=${enc(dtlsPart)}",
            "wg=51820",
            "local=${profile.localPort}",
            "password=${enc(profile.password)}",
            "hashes=${enc(profile.hashes.joinToString(","))}"
        )
        if (profile.proxyName.isNotBlank()) params.add("name=${enc(profile.proxyName)}")
        params.add("max_workers=${normalizeWorkers(profile.workers)}")
        return "wdtt://connect?" + params.joinToString("&")
    }
}

class PwdttManager(private val context: Context) {

    private data class RunningProc(
        val profile: PwdttProfile,
        val process: Process,
        val stdinWriter: OutputStreamWriter?,
        val logThread: Thread
    )

    private val running = ConcurrentHashMap<String, RunningProc>()

    private fun resolveBinary(): File? {
        val libDir = context.applicationInfo.nativeLibraryDir ?: return null
        val bin = File(libDir, "libpwdtt.so")
        return if (bin.exists()) bin else null
    }

    @Synchronized
    fun startAll(
        profiles: List<PwdttProfile>,
        activeProfileIdForOverride: String? = null,
        overrideLinkForProfile: String = ""
    ): Int {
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
            CoreState.appendLog("WARN", "WDTT-Plus", "Бинарник libpwdtt.so не найден в nativeLibraryDir")
            CoreState.setPwdttState(false, "libpwdtt.so не найден")
            CoreState.reportErrorBanner("WDTT-Plus", "Бинарник libpwdtt.so не найден")
            return 0
        }

        var startedCount = 0
        var reportedError = false
        val startedLabels = mutableListOf<String>()

        for (profile in activeProfiles) {
            val useVkTeams = profile.vkTeams || profile.hashes.isEmpty()
            val workers = PwdttPrefs.normalizeWorkers(profile.workers)
            val listenAddr = "127.0.0.1:${profile.localPort}"
            val cmd = mutableListOf(
                bin.absolutePath,
                "-peer", profile.peerAddr,
                "-startup-config-stdin=true",
                "-mode", "socks5",
                "-socks-listen", listenAddr,
                "-socks-udp=true",
                "-listen", "127.0.0.1:0",
                "-n", workers.toString(),
                "-device-id", profile.deviceId,
                "-captcha-mode", "auto",
                "-fingerprint", "android",
                "-turn-stream-first=${profile.turnTcp}"
            )
            if (profile.turnSni.isNotBlank()) {
                cmd.add("-turn-sni")
                cmd.add(profile.turnSni.trim())
            }
            if (useVkTeams) {
                cmd.add("-vk-teams=true")
            } else if (profile.hashes.size > 1) {
                cmd.add("-hash-fallback=true")
            }

            runCatching {
                val pb = ProcessBuilder(cmd)
                    .directory(context.filesDir)
                    .redirectErrorStream(true)
                val proc = pb.start()

                // Передаём секреты запуска (хеши, пароль, хранилище VK Teams) по официальному контракту WDTT-Plus через stdin
                val secretsJson = JSONObject().apply {
                    put("vk_hashes", if (useVkTeams) "" else profile.hashes.joinToString(","))
                    put("connection_password", profile.password)
                    if (useVkTeams) {
                        val storeFile = File(context.filesDir, "wdtt_teams_${profile.id}.dat")
                        put("teams_store", storeFile.absolutePath)
                        put("teams_key", PwdttPrefs.getOrCreateTeamsKey(context))
                    }
                }
                val encodedSecrets = Base64.encodeToString(
                    secretsJson.toString().toByteArray(Charsets.UTF_8),
                    Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING
                )
                val stdinWriter = OutputStreamWriter(proc.outputStream, Charsets.UTF_8)
                stdinWriter.write("START_CONFIG|$encodedSecrets\n")
                stdinWriter.flush()

                val lastErrorLine = java.util.concurrent.atomic.AtomicReference<String?>(null)
                val lastOutputLine = java.util.concurrent.atomic.AtomicReference<String?>(null)
                val proxyReadyRef = java.util.concurrent.atomic.AtomicBoolean(false)
                val readerThread = Thread {
                    try {
                        proc.inputStream.bufferedReader().useLines { lines ->
                            lines.forEach { line ->
                                val trimmed = line.trim()
                                if (trimmed.isNotEmpty()) {
                                    val isBanner = trimmed.startsWith("WDTT_RUNTIME_V1|")
                                    if (!isBanner) {
                                        lastOutputLine.set(trimmed)
                                    }
                                    val mappedErr = when {
                                        trimmed.startsWith("SERVER_REJECTED_V1|") -> {
                                            when (trimmed.substringAfter("SERVER_REJECTED_V1|").trim()) {
                                                "wrong_password" -> "Неверный пароль сервера"
                                                "expired" -> "Срок действия ключа истёк"
                                                "device_mismatch" -> "Ключ привязан к другому устройству на сервере (одна ссылка = 1 устройство при активной привязке)"
                                                "deactivated" -> "Доступ деактивирован на сервере"
                                                "server_storage" -> "Ошибка хранилища на сервере"
                                                else -> "Сервер отклонил подключение"
                                            }
                                        }
                                        trimmed.startsWith("RUNTIME_ERROR_V1|") -> {
                                            when (trimmed.substringAfter("RUNTIME_ERROR_V1|").trim()) {
                                                "underlay" -> "Ошибка внешнего сетевого маршрута"
                                                "proxy_port" -> "Порт 127.0.0.1:${profile.localPort} занят"
                                                "server_dns" -> "Не удалось определить IP сервера"
                                                "server_address" -> "Некорректный адрес сервера"
                                                "transport_socket" -> "Ошибка локального UDP-сокета"
                                                else -> "Ошибка запуска (${trimmed.substringAfter("RUNTIME_ERROR_V1|").trim()})"
                                            }
                                        }
                                        trimmed.startsWith("VK_ACCOUNT_V1|") -> {
                                            when (trimmed.substringAfter("VK_ACCOUNT_V1|").trim()) {
                                                "ANON_BLOCKED" -> "VK отклонил анонимный вход по хешу (включите режим «Без аккаунта · VK Teams»)"
                                                "CALL_UNAVAILABLE" -> "VK не разрешил присоединиться к звонку (повторите позже или смените ссылку)"
                                                "CALL_FULL" -> "VK-звонок переполнен"
                                                "VK_7", "VK_15", "VK_1051", "AUTH_REQUIRED" -> "VK не разрешил действие; проверьте вход или включите «Без аккаунта · VK Teams»"
                                                "SESSION_RECOVERY_WAIT" -> "Восстановление сессии звонков VK (ожидание паузы)"
                                                else -> "Ошибка VK (${trimmed.substringAfter("VK_ACCOUNT_V1|").trim()})"
                                            }
                                        }
                                        trimmed.startsWith("USER_INTERACTION_REQUIRED_V1|") -> "Требуется капча VK (включите режим «Без аккаунта · VK Teams»)"
                                        trimmed.contains("TEAMS_ERROR") -> trimmed.take(160)
                                        trimmed.contains("[ERROR]") ||
                                            trimmed.contains("[ФАТАЛ]") ||
                                            trimmed.contains("PROXY_ERROR") ||
                                            trimmed.contains("SERVER_REJECTED") ||
                                            trimmed.contains("fatal", ignoreCase = true) ||
                                            trimmed.contains("panic", ignoreCase = true) ||
                                            trimmed.contains("address already in use", ignoreCase = true) -> trimmed
                                        else -> null
                                    }
                                    if (mappedErr != null) {
                                        lastErrorLine.set(mappedErr)
                                    } else if (trimmed.startsWith("PROXY_READY|")) {
                                        proxyReadyRef.set(true)
                                        val effLink = profile.rawLink.trim().ifBlank { PwdttPrefs.buildShareLink(profile) }
                                        runCatching {
                                            val isOv = !activeProfileIdForOverride.isNullOrBlank() &&
                                                overrideLinkForProfile.trim().isNotBlank() &&
                                                profile.rawLink.trim() == overrideLinkForProfile.trim()
                                            if (isOv) {
                                                PwdttPrefs.recordWorkingPair(context, effLink, profile.deviceId)
                                                ru.mwar.extendedroutes.data.ProfileStore.recordProfileWorkingWdttPair(
                                                    context,
                                                    activeProfileIdForOverride!!,
                                                    effLink,
                                                    profile.deviceId
                                                )
                                            } else {
                                                PwdttPrefs.recordProfileWorkingPair(context, profile.id, effLink, profile.deviceId)
                                            }
                                        }
                                        if (running[profile.id]?.process === proc) {
                                            val modeTag = if (useVkTeams) "VK Teams" else "VK хеши (${profile.hashes.size})"
                                            CoreState.setPwdttState(true, "Активен · ${profile.proxyName}:${profile.localPort} ($modeTag)")
                                        }
                                    }
                                    val lvl = when {
                                        mappedErr != null -> "ERROR"
                                        trimmed.contains("[WARN]") || trimmed.contains("TEAMS_RETRY") -> "WARN"
                                        else -> "INFO"
                                    }
                                    CoreState.appendLog(lvl, "WDTT", "[${profile.proxyName}] $trimmed")
                                }
                            }
                        }
                    } catch (_: Throwable) {
                    } finally {
                        val current = running[profile.id]
                        if (current != null && current.process === proc && !proc.isAlive) {
                            running.remove(profile.id, current)
                            val exitCode = runCatching { proc.exitValue() }.getOrDefault(-1)
                            val detail = lastErrorLine.get() ?: lastOutputLine.get()
                            val reason = if (!detail.isNullOrBlank()) "$detail (код $exitCode)" else "Процесс завершился (код $exitCode)"
                            CoreState.appendLog("ERROR", "WDTT", "[${profile.proxyName}] Остановился: $reason")
                            if (running.isEmpty()) {
                                CoreState.setPwdttState(false, "Ошибка: $detail".take(90))
                            }
                            CoreState.reportErrorBanner("WDTT · ${profile.proxyName}", reason)
                        }
                    }
                }.apply {
                    isDaemon = true
                    name = "wdtt-plus-log-${profile.proxyName}"
                    start()
                }

                var portReady = false
                for (attempt in 0 until 20) {
                    if (!proc.isAlive) break
                    if (proxyReadyRef.get() || probePort("127.0.0.1", profile.localPort)) {
                        portReady = true
                        break
                    }
                    runCatching { Thread.sleep(60) }
                }

                if (!proc.isAlive) {
                    runCatching { readerThread.join(140) }
                    val exitCode = runCatching { proc.exitValue() }.getOrDefault(-1)
                    val detail = lastErrorLine.get() ?: lastOutputLine.get()
                    val reason = if (!detail.isNullOrBlank()) {
                        "$detail (код $exitCode)"
                    } else {
                        "Процесс завершился сразу (код $exitCode)"
                    }
                    CoreState.appendLog("ERROR", "WDTT", "Процесс ${profile.proxyName} не запустился: $reason")
                    CoreState.reportErrorBanner("WDTT · ${profile.proxyName}", reason)
                    reportedError = true
                } else {
                    running[profile.id] = RunningProc(profile, proc, stdinWriter, readerThread)
                    startedCount++
                    startedLabels.add("${profile.proxyName}:${profile.localPort}")
                    val modeTag = if (useVkTeams) "VK Teams" else "VK хеши (${profile.hashes.size})"
                    CoreState.appendLog(
                        "INFO",
                        "WDTT",
                        "Запущен ${profile.proxyName} -> 127.0.0.1:${profile.localPort} (peer=${profile.peerAddr}, $modeTag, w=$workers, ready=$portReady)"
                    )
                }
            }.onFailure { t ->
                val errText = t.message?.takeIf { it.isNotBlank() } ?: t.javaClass.simpleName
                CoreState.appendLog("ERROR", "WDTT", "Сбой запуска ${profile.proxyName}: $errText")
                CoreState.reportErrorBanner("WDTT · ${profile.proxyName}", errText)
                reportedError = true
            }
        }

        if (startedCount > 0) {
            CoreState.setPwdttState(true, "Активен · ${startedLabels.joinToString(", ")}")
        } else {
            CoreState.setPwdttState(false, "Ошибка запуска")
            if (!reportedError) {
                CoreState.reportErrorBanner("WDTT-Plus", "Не удалось запустить туннель WDTT-Plus")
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
                item.stdinWriter?.let { w ->
                    w.write("STOP\n")
                    w.flush()
                    w.close()
                }
            }
            runCatching {
                if (!item.process.waitFor(450, TimeUnit.MILLISECONDS)) {
                    item.process.destroy()
                    if (!item.process.waitFor(350, TimeUnit.MILLISECONDS)) {
                        item.process.destroyForcibly()
                        item.process.waitFor(200, TimeUnit.MILLISECONDS)
                    }
                }
            }
            for (attempt in 0 until 6) {
                if (!probePort("127.0.0.1", item.profile.localPort)) break
                runCatching { Thread.sleep(50) }
            }
            item.logThread.interrupt()
        }
        if (entries.isNotEmpty() && !silent) {
            CoreState.appendLog("INFO", "WDTT-Plus", "Остановлено туннелей WDTT-Plus: ${entries.size}")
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
