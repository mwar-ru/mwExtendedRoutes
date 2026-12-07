package ru.mwar.extendedroutes.desktop

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.ServerSocket
import java.net.URL
import java.net.URLEncoder
import java.util.UUID

data class DesktopLogEntry(
    val time: String,
    val level: String,
    val tag: String,
    val message: String
)

data class DesktopProxyGroupLive(
    val name: String,
    val type: String,
    val now: String,
    val all: List<String>
)

data class DesktopConnectionItem(
    val id: String,
    val host: String,
    val dstIp: String,
    val dstPort: String,
    val process: String,
    val rule: String,
    val chains: List<String>,
    val upload: Long,
    val download: Long
) {
    val displayHost: String get() = host.ifBlank { dstIp }.ifBlank { "unknown" }
    val chainPath: String get() = chains.reversed().joinToString(" → ").ifBlank { "DIRECT" }
    val finalNode: String get() = chains.firstOrNull().orEmpty().ifBlank { "DIRECT" }
}

data class DesktopConnectionsSnapshot(
    val upSpeed: Long = 0L,
    val downSpeed: Long = 0L,
    val downloadTotal: Long = 0L,
    val uploadTotal: Long = 0L,
    val memoryBytes: Long = 0L,
    val connections: List<DesktopConnectionItem> = emptyList()
)

class DesktopCoreClient {
    private var process: Process? = null
    private var apiPort: Int = 19099
    private val token: String = UUID.randomUUID().toString().replace("-", "")

    private fun baseUrl(path: String): String = "http://127.0.0.1:$apiPort$path"

    @Synchronized
    fun ensureDaemonRunning(): Result<Unit> {
        val p = process
        if (p != null && p.isAlive && checkHealth()) {
            return Result.success(Unit)
        }
        val bin = DesktopDirs.resolveBin("mwcore-desktop")
        if (!bin.exists()) {
            return Result.failure(IllegalStateException("Бинарник ядра не найден: ${bin.absolutePath}"))
        }
        if (!DesktopPlatform.isWindows) {
            bin.setExecutable(true)
        }
        apiPort = runCatching { ServerSocket(0).use { it.localPort } }.getOrDefault(19099)
        val pb = ProcessBuilder(
            bin.absolutePath,
            "-listen", "127.0.0.1:$apiPort",
            "-token", token
        ).directory(DesktopDirs.dataDir)
        pb.redirectErrorStream(true)
        process = pb.start()

        repeat(30) {
            Thread.sleep(100)
            if (checkHealth()) return Result.success(Unit)
        }
        return Result.failure(IllegalStateException("mwcore-desktop не ответил на порту $apiPort"))
    }

    fun checkHealth(): Boolean = runCatching {
        val resp = request("GET", "/api/health", null)
        JSONObject(resp).optBoolean("ok", false)
    }.getOrDefault(false)

    fun startCore(configYaml: String): Result<String> {
        ensureDaemonRunning().onFailure { return Result.failure(it) }
        val payload = JSONObject().apply {
            put("homeDir", DesktopDirs.dataDir.absolutePath)
            put("configYaml", configYaml)
        }
        return runCatching {
            val resp = JSONObject(request("POST", "/api/start", payload.toString()))
            if (!resp.optBoolean("ok", false)) {
                error(resp.optString("error", "Неизвестная ошибка запуска mihomo"))
            }
            resp.optString("coreInfo", "mihomo desktop")
        }
    }

    fun reloadCore(configYaml: String): Result<Unit> {
        if (!checkHealth()) return Result.failure(IllegalStateException("Ядро не запущено"))
        val payload = JSONObject().put("configYaml", configYaml)
        return runCatching {
            val resp = JSONObject(request("POST", "/api/reload", payload.toString()))
            if (!resp.optBoolean("ok", false)) {
                error(resp.optString("error", "Ошибка reload"))
            }
        }
    }

    fun stopCore() {
        runCatching { request("POST", "/api/stop", "{}") }
    }

    fun startEmbeddedTgWs(listenAddr: String, dcIps: String, verbose: Boolean): Result<String> {
        ensureDaemonRunning().onFailure { return Result.failure(it) }
        val payload = JSONObject().apply {
            put("listenAddr", listenAddr)
            put("dcIps", dcIps)
            put("verbose", verbose)
        }
        return runCatching {
            val resp = JSONObject(request("POST", "/api/tgws/start", payload.toString()))
            if (!resp.optBoolean("ok", false)) {
                error(resp.optString("error", "Ошибка запуска TG-WS-Proxy"))
            }
            resp.optString("status", "Активен")
        }
    }

    fun stopEmbeddedTgWs() {
        runCatching { request("POST", "/api/tgws/stop", "{}") }
    }

    fun getConnectionsSnapshot(): DesktopConnectionsSnapshot {
        return runCatching {
            val j = JSONObject(request("GET", "/api/connections", null))
            val arr = j.optJSONArray("connections") ?: JSONArray()
            val list = ArrayList<DesktopConnectionItem>(arr.length())
            for (i in 0 until arr.length()) {
                val c = arr.optJSONObject(i) ?: continue
                val meta = c.optJSONObject("metadata") ?: JSONObject()
                val chainsArr = c.optJSONArray("chains") ?: JSONArray()
                val chains = (0 until chainsArr.length()).mapNotNull { chainsArr.optString(it).takeIf(String::isNotBlank) }
                val ruleBase = c.optString("rule", "")
                val rulePayload = c.optString("rulePayload", "")
                val ruleFull = if (rulePayload.isNotBlank()) "$ruleBase($rulePayload)" else ruleBase
                list.add(
                    DesktopConnectionItem(
                        id = c.optString("id"),
                        host = meta.optString("host", ""),
                        dstIp = meta.optString("destinationIP", ""),
                        dstPort = meta.optString("destinationPort", ""),
                        process = meta.optString("process", ""),
                        rule = ruleFull,
                        chains = chains,
                        upload = c.optLong("upload", 0L),
                        download = c.optLong("download", 0L)
                    )
                )
            }
            DesktopConnectionsSnapshot(
                upSpeed = j.optLong("upSpeed", 0L),
                downSpeed = j.optLong("downSpeed", 0L),
                downloadTotal = j.optLong("downloadTotal", 0L),
                uploadTotal = j.optLong("uploadTotal", 0L),
                memoryBytes = j.optLong("memory", 0L),
                connections = list
            )
        }.getOrDefault(DesktopConnectionsSnapshot())
    }

    fun closeAllConnections() {
        runCatching { request("POST", "/api/connections/close-all", "{}") }
    }

    fun closeConnection(id: String) {
        val enc = URLEncoder.encode(id, Charsets.UTF_8)
        runCatching { request("POST", "/api/connections/close?id=$enc", "{}") }
    }

    fun getProxyGroupsLive(): List<DesktopProxyGroupLive> = runCatching {
        val j = JSONObject(request("GET", "/api/proxies", null))
        val proxiesObj = j.optJSONObject("proxies") ?: j
        val out = mutableListOf<DesktopProxyGroupLive>()
        for (key in proxiesObj.keys()) {
            val item = proxiesObj.optJSONObject(key) ?: continue
            val allArr = item.optJSONArray("all") ?: continue
            val all = (0 until allArr.length()).mapNotNull { allArr.optString(it).takeIf(String::isNotBlank) }
            if (all.isEmpty()) continue
            out.add(
                DesktopProxyGroupLive(
                    name = item.optString("name", key),
                    type = item.optString("type", "Selector"),
                    now = item.optString("now", all.firstOrNull().orEmpty()),
                    all = all
                )
            )
        }
        out.sortedBy { it.name.lowercase() }
    }.getOrDefault(emptyList())

    fun selectProxyInGroup(groupName: String, proxyName: String): Boolean = runCatching {
        val payload = JSONObject().apply {
            put("group", groupName)
            put("proxy", proxyName)
        }
        val j = JSONObject(request("POST", "/api/proxies/select", payload.toString()))
        j.optBoolean("ok", false)
    }.getOrDefault(false)

    fun testProxyDelay(name: String, url: String = "https://www.gstatic.com/generate_204"): Int = runCatching {
        val enc = URLEncoder.encode(name, Charsets.UTF_8)
        val encUrl = URLEncoder.encode(url, Charsets.UTF_8)
        val j = JSONObject(request("GET", "/api/proxies/delay?name=$enc&url=$encUrl", null))
        j.optInt("delay", -1)
    }.getOrDefault(-1)

    fun fetchLogs(): List<DesktopLogEntry> = runCatching {
        val arr = JSONArray(request("GET", "/api/logs", null))
        (0 until arr.length()).mapNotNull { idx ->
            val o = arr.optJSONObject(idx) ?: return@mapNotNull null
            DesktopLogEntry(
                time = o.optString("time"),
                level = o.optString("level"),
                tag = o.optString("tag"),
                message = o.optString("message")
            )
        }
    }.getOrDefault(emptyList())

    fun shutdown() {
        runCatching { request("POST", "/api/shutdown", "{}") }
        runCatching { process?.destroy() }
        process = null
    }

    private fun request(method: String, path: String, body: String?): String {
        val conn = (URL(baseUrl(path)).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 5000
            readTimeout = 8000
            setRequestProperty("X-Mw-Token", token)
            if (body != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
        }
        return try {
            if (body != null) {
                conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
            val stream = if (conn.responseCode in 200..299) conn.inputStream else conn.errorStream
            stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
        } finally {
            conn.disconnect()
        }
    }
}

object SystemProxyHelper {
    private const val WIN_REG_KEY = "HKCU\\Software\\Microsoft\\Windows\\CurrentVersion\\Internet Settings"

    fun enable(port: Int) {
        when (DesktopPlatform.os) {
            DesktopOs.WINDOWS -> {
                runCmd("reg", "add", WIN_REG_KEY, "/v", "ProxyEnable", "/t", "REG_DWORD", "/d", "1", "/f")
                runCmd("reg", "add", WIN_REG_KEY, "/v", "ProxyServer", "/t", "REG_SZ", "/d", "127.0.0.1:$port", "/f")
                runCmd("reg", "add", WIN_REG_KEY, "/v", "ProxyOverride", "/t", "REG_SZ", "/d", "localhost;127.*;10.*;192.168.*;<local>", "/f")
            }
            DesktopOs.LINUX -> {
                runCmd("gsettings", "set", "org.gnome.system.proxy", "mode", "manual")
                runCmd("gsettings", "set", "org.gnome.system.proxy.http", "host", "127.0.0.1")
                runCmd("gsettings", "set", "org.gnome.system.proxy.http", "port", port.toString())
                runCmd("gsettings", "set", "org.gnome.system.proxy.https", "host", "127.0.0.1")
                runCmd("gsettings", "set", "org.gnome.system.proxy.https", "port", port.toString())
                runCmd("gsettings", "set", "org.gnome.system.proxy.socks", "host", "127.0.0.1")
                runCmd("gsettings", "set", "org.gnome.system.proxy.socks", "port", port.toString())
            }
            DesktopOs.MAC -> Unit
        }
    }

    fun disable() {
        when (DesktopPlatform.os) {
            DesktopOs.WINDOWS -> {
                runCmd("reg", "add", WIN_REG_KEY, "/v", "ProxyEnable", "/t", "REG_DWORD", "/d", "0", "/f")
            }
            DesktopOs.LINUX -> {
                runCmd("gsettings", "set", "org.gnome.system.proxy", "mode", "none")
            }
            DesktopOs.MAC -> Unit
        }
    }

    private fun runCmd(vararg args: String) {
        runCatching {
            ProcessBuilder(*args).redirectErrorStream(true).start().waitFor()
        }
    }
}
