package ru.mwar.extendedroutes.data

import android.content.Context
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLDecoder
import java.util.Locale

data class RuleRedirectBackup(
    val disabledGroup: String,
    val redirectedTo: String,
    val rulePrefixes: List<String>,
    val isProxy: Boolean = false,
    val autoDisabledProxies: List<String> = emptyList(),
    val autoDisabledGroups: List<String> = emptyList(),
    val extraGroupRules: Map<String, List<String>> = emptyMap()
)

object ProxyGroupRuleBackupPrefs {
    private const val PREFS_NAME = "mw_group_rule_backups"

    private fun prefKey(name: String, isProxy: Boolean): String =
        (if (isProxy) "proxy_" else "grp_") + name

    fun saveBackup(context: Context, backup: RuleRedirectBackup) {
        if (backup.disabledGroup.isBlank()) return
        if (backup.rulePrefixes.isEmpty() && backup.autoDisabledProxies.isEmpty() && backup.autoDisabledGroups.isEmpty() && backup.extraGroupRules.isEmpty()) return
        val obj = JSONObject().apply {
            put("disabledGroup", backup.disabledGroup)
            put("redirectedTo", backup.redirectedTo)
            put("isProxy", backup.isProxy)
            val arr = JSONArray()
            backup.rulePrefixes.distinct().forEach { arr.put(it) }
            put("rulePrefixes", arr)
            put("autoDisabledProxies", JSONArray().apply { backup.autoDisabledProxies.distinct().forEach { put(it) } })
            put("autoDisabledGroups", JSONArray().apply { backup.autoDisabledGroups.distinct().forEach { put(it) } })
            val extraObj = JSONObject()
            backup.extraGroupRules.forEach { (grp, list) ->
                if (grp.isNotBlank() && list.isNotEmpty()) {
                    extraObj.put(grp, JSONArray().apply { list.distinct().forEach { put(it) } })
                }
            }
            put("extraGroupRules", extraObj)
        }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(prefKey(backup.disabledGroup, backup.isProxy), obj.toString())
            .apply()
    }

    fun loadBackup(context: Context, groupName: String, isProxy: Boolean = false): RuleRedirectBackup? {
        if (groupName.isBlank()) return null
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(prefKey(groupName, isProxy), null) ?: return null
        return runCatching {
            val obj = JSONObject(raw)
            fun readStrList(arr: JSONArray?): List<String> {
                if (arr == null) return emptyList()
                val out = ArrayList<String>(arr.length())
                for (i in 0 until arr.length()) {
                    val p = arr.optString(i, "").trim()
                    if (p.isNotEmpty()) out.add(p)
                }
                return out
            }
            val prefixes = readStrList(obj.optJSONArray("rulePrefixes"))
            val autoProxies = readStrList(obj.optJSONArray("autoDisabledProxies"))
            val autoGroups = readStrList(obj.optJSONArray("autoDisabledGroups"))
            val extraMap = LinkedHashMap<String, List<String>>()
            val extraObj = obj.optJSONObject("extraGroupRules")
            if (extraObj != null) {
                val keys = extraObj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val list = readStrList(extraObj.optJSONArray(k))
                    if (list.isNotEmpty()) extraMap[k] = list
                }
            }
            val redirectedTo = obj.optString("redirectedTo", "").trim()
            if (prefixes.isEmpty() && autoProxies.isEmpty() && autoGroups.isEmpty() && extraMap.isEmpty()) null
            else RuleRedirectBackup(
                disabledGroup = obj.optString("disabledGroup", groupName),
                redirectedTo = redirectedTo,
                rulePrefixes = prefixes,
                isProxy = obj.optBoolean("isProxy", isProxy),
                autoDisabledProxies = autoProxies,
                autoDisabledGroups = autoGroups,
                extraGroupRules = extraMap
            )
        }.getOrNull()
    }

    fun clearBackup(context: Context, groupName: String, isProxy: Boolean = false) {
        if (groupName.isBlank()) return
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .remove(prefKey(groupName, isProxy))
            .apply()
    }
}

data class ParsedProxyLink(
    val protocolLabel: String,
    val suggestedName: String,
    val serverSummary: String,
    val buildYamlForName: (String) -> String
)

data class ProxyYamlEntry(
    val name: String,
    val type: String,
    val server: String,
    val port: Int,
    val enabled: Boolean,
    val rawBlock: String
) {
    val serverSummary: String
        get() = when {
            server.isNotEmpty() && port > 0 -> "$server:$port"
            server.isNotEmpty() -> server
            else -> ""
        }

    val uncommentedBlock: String
        get() = ProxyLinkParser.uncommentYamlBlock(rawBlock)
}

data class ProxyGroupYamlEntry(
    val name: String,
    val type: String,
    val members: List<String>,
    val enabled: Boolean,
    val rawBlock: String
) {
    val uncommentedBlock: String
        get() = ProxyLinkParser.uncommentYamlBlock(rawBlock)
}

enum class RuleMultiHopMode(val token: String, val label: String, val shortLabel: String) {
    DEFAULT("DEFAULT", "По умолч.", "По умолч."),
    CHAIN("CHAIN", "Цепочка", "Цепочка"),
    PRIO("PRIO", "Приоритет", "Приоритет");

    companion object {
        fun fromTokenOrNull(raw: String?): RuleMultiHopMode? = when (raw?.trim()?.uppercase(Locale.US)) {
            "DEFAULT" -> DEFAULT
            "CHAIN" -> CHAIN
            "PRIO", "PRIORITY", "FALLBACK" -> PRIO
            else -> null
        }

        fun isModeToken(raw: String?): Boolean = fromTokenOrNull(raw) != null
    }
}

data class EditableRuleEntry(
    val lineIndex: Int,
    val enabled: Boolean,
    val ruleType: String,
    val value: String,
    val target: String,
    val modifiers: String,
    val inlineComment: String,
    val rawLine: String
)

data class ProxyChainExpandResult(
    val yaml: String,
    val expandedChainsCount: Int,
    val warnings: List<String> = emptyList(),
    val errorMessage: String? = null
)

data class TopologyRerouteResult(
    val rulesYaml: String,
    val changed: Boolean,
    val modifiedExisting: Boolean,
    val ruleType: String,
    val ruleValue: String,
    val targetProxy: String,
    val summary: String
)

data class UdpQuicSuggestion(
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

object ProxyLinkParser {

    private data class SplitUri(
        val scheme: String,
        val userInfo: String,
        val host: String,
        val port: Int,
        val path: String,
        val query: Map<String, String>,
        val fragment: String
    )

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

    fun sanitizeProxyName(raw: String): String {
        return raw.trim()
            .replace("\"", "")
            .replace("'", "")
            .replace("\r", "")
            .replace("\n", "")
            .trim()
    }

    fun buildSocks5ProxyYaml(name: String, port: Int, host: String = "127.0.0.1", udp: Boolean = true): String {
        val safeName = sanitizeProxyName(name)
        return buildString {
            appendLine("  - name: ${yamlQuote(safeName)}")
            appendLine("    type: socks5")
            appendLine("    server: $host")
            appendLine("    port: $port")
            append("    udp: $udp")
        }
    }

    fun parseProxyLink(rawInput: String): Result<ParsedProxyLink> = runCatching {
        val raw = rawInput.trim()
        require(raw.isNotEmpty()) { "Вставьте ссылку подключения" }
        val scheme = raw.substringBefore("://", "").lowercase()
        when (scheme) {
            "vless" -> parseVless(raw)
            "hy2", "hysteria2" -> parseHysteria2(raw)
            "wg", "wireguard", "awg", "amneziawg" -> parseWireGuard(raw, scheme)
            "trojan" -> parseTrojan(raw)
            "ss" -> parseShadowsocks(raw)
            "vmess" -> parseVmess(raw)
            "tuic" -> parseTuic(raw)
            "socks5", "socks" -> parseSocksOrHttp(raw, "socks5")
            "http", "https" -> parseSocksOrHttp(raw, "http")
            else -> error("Неподдерживаемая схема: ${scheme.ifEmpty { "неизвестно" }}. Поддерживаются vless://, hy2://, wg://, awg://, wdtt://, trojan://, ss://, vmess://, tuic://, socks5://")
        }
    }

    private fun parseVless(raw: String): ParsedProxyLink {
        val u = splitStandardUri(raw, 443)
        val uuid = u.userInfo.trim()
        val host = u.host
        val port = u.port
        require(uuid.isNotEmpty() && host.isNotEmpty()) { "Некорректная ссылка vless:// (ожидается vless://uuid@host:port)" }

        val q = u.query
        val security = q["security"].orEmpty().lowercase()
        val netType = (q["type"] ?: q["net"]).orEmpty().lowercase().ifEmpty { "tcp" }
        val sni = (q["sni"] ?: q["servername"] ?: q["peer"]).orEmpty()
        val fp = (q["fp"] ?: q["fingerprint"] ?: q["clientfingerprint"]).orEmpty()
        val flow = q["flow"].orEmpty()
        val pbk = (q["pbk"] ?: q["publickey"]).orEmpty()
        val sid = (q["sid"] ?: q["shortid"]).orEmpty()
        val path = (q["path"] ?: u.path.takeIf { it.isNotEmpty() && it != "/" }).orEmpty()
        val wsHost = (q["host"] ?: q["wshost"] ?: q["obfsparam"]).orEmpty()
        val serviceName = (q["servicename"] ?: q["path"]).orEmpty()
        val packetEncoding = q["packetencoding"].orEmpty()
        val alpnList = q["alpn"].orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }
        val insecure = isTruthy(q["allowinsecure"]) || isTruthy(q["insecure"]) || isTruthy(q["skipcertverify"])
        val remark = u.fragment.trim()

        return ParsedProxyLink(
            protocolLabel = "VLESS",
            suggestedName = sanitizeProxyName(remark).ifEmpty { "vless-$host" },
            serverSummary = "$host:$port",
            buildYamlForName = { name ->
                val safeName = sanitizeProxyName(name)
                buildString {
                    appendLine("  - name: ${yamlQuote(safeName)}")
                    appendLine("    type: vless")
                    appendLine("    server: $host")
                    appendLine("    port: $port")
                    appendLine("    uuid: ${yamlQuote(uuid)}")
                    appendLine("    udp: true")
                    if (security == "tls" || security == "reality" || security == "xtls") {
                        appendLine("    tls: true")
                    }
                    if (flow.isNotEmpty()) {
                        appendLine("    flow: ${yamlQuote(flow)}")
                    }
                    if (packetEncoding.isNotEmpty()) {
                        appendLine("    packet-encoding: ${yamlQuote(packetEncoding)}")
                    }
                    if (sni.isNotEmpty()) {
                        appendLine("    servername: ${yamlQuote(sni)}")
                    }
                    if (fp.isNotEmpty()) {
                        appendLine("    client-fingerprint: ${yamlQuote(fp)}")
                    }
                    if (insecure) {
                        appendLine("    skip-cert-verify: true")
                    }
                    if (alpnList.isNotEmpty()) {
                        appendLine("    alpn:")
                        alpnList.forEach { appendLine("      - ${yamlQuote(it)}") }
                    }
                    if ((security == "reality" || pbk.isNotEmpty()) && pbk.isNotEmpty()) {
                        appendLine("    reality-opts:")
                        appendLine("      public-key: ${yamlQuote(pbk)}")
                        if (sid.isNotEmpty()) {
                            appendLine("      short-id: ${yamlQuote(sid)}")
                        }
                    }
                    when (netType) {
                        "ws", "httpupgrade" -> {
                            appendLine("    network: ws")
                            appendLine("    ws-opts:")
                            appendLine("      path: ${yamlQuote(path.ifEmpty { "/" })}")
                            if (netType == "httpupgrade") {
                                appendLine("      v2ray-http-upgrade: true")
                            }
                            if (wsHost.isNotEmpty()) {
                                appendLine("      headers:")
                                appendLine("        Host: ${yamlQuote(wsHost)}")
                            }
                        }
                        "grpc" -> {
                            appendLine("    network: grpc")
                            if (serviceName.isNotEmpty()) {
                                appendLine("    grpc-opts:")
                                appendLine("      grpc-service-name: ${yamlQuote(serviceName)}")
                            }
                        }
                        "h2", "http" -> {
                            appendLine("    network: h2")
                            appendLine("    h2-opts:")
                            if (wsHost.isNotEmpty()) {
                                appendLine("      host:")
                                appendLine("        - ${yamlQuote(wsHost)}")
                            }
                            appendLine("      path: ${yamlQuote(path.ifEmpty { "/" })}")
                        }
                    }
                }.trimEnd()
            }
        )
    }

    private fun parseHysteria2(raw: String): ParsedProxyLink {
        val u = splitStandardUri(raw, 443)
        val q = u.query
        val password = u.userInfo.trim().ifEmpty { (q["password"] ?: q["auth"]).orEmpty().trim() }
        val host = u.host
        val port = u.port
        require(password.isNotEmpty() && host.isNotEmpty()) { "Некорректная ссылка hy2:// (ожидается hy2://password@host:port)" }

        val sni = (q["sni"] ?: q["peer"] ?: q["servername"]).orEmpty()
        val obfs = q["obfs"].orEmpty()
        val obfsPass = q["obfspassword"].orEmpty()
        val mport = (q["mport"] ?: q["ports"]).orEmpty()
        val pinSha256 = q["pinsha256"].orEmpty()
        val insecure = isTruthy(q["insecure"]) || isTruthy(q["allowinsecure"]) || isTruthy(q["skipcertverify"])
        val alpnList = q["alpn"].orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }
        val up = (q["up"] ?: q["upmbps"]).orEmpty()
        val down = (q["down"] ?: q["downmbps"]).orEmpty()
        val remark = u.fragment.trim()

        return ParsedProxyLink(
            protocolLabel = "Hysteria2",
            suggestedName = sanitizeProxyName(remark).ifEmpty { "hy2-$host" },
            serverSummary = "$host:$port",
            buildYamlForName = { name ->
                val safeName = sanitizeProxyName(name)
                buildString {
                    appendLine("  - name: ${yamlQuote(safeName)}")
                    appendLine("    type: hysteria2")
                    appendLine("    server: $host")
                    appendLine("    port: $port")
                    if (mport.isNotEmpty()) appendLine("    ports: ${yamlQuote(mport)}")
                    appendLine("    password: ${yamlQuote(password)}")
                    if (sni.isNotEmpty()) appendLine("    sni: ${yamlQuote(sni)}")
                    if (insecure) appendLine("    skip-cert-verify: true")
                    if (pinSha256.isNotEmpty()) appendLine("    fingerprint: ${yamlQuote(pinSha256)}")
                    if (alpnList.isNotEmpty()) {
                        appendLine("    alpn:")
                        alpnList.forEach { appendLine("      - ${yamlQuote(it)}") }
                    }
                    if (obfs.isNotEmpty() && !obfs.equals("none", true)) {
                        appendLine("    obfs: ${yamlQuote(obfs)}")
                        if (obfsPass.isNotEmpty()) appendLine("    obfs-password: ${yamlQuote(obfsPass)}")
                    }
                    if (up.isNotEmpty()) appendLine("    up: ${yamlQuote(if (up.all { it.isDigit() }) "$up Mbps" else up)}")
                    if (down.isNotEmpty()) appendLine("    down: ${yamlQuote(if (down.all { it.isDigit() }) "$down Mbps" else down)}")
                }.trimEnd()
            }
        )
    }

    private fun parseWireGuard(raw: String, scheme: String): ParsedProxyLink {
        // Полная поддержка NekoBox, Sing-box, AmneziaWG и стандартных wg:// ссылок:
        // wg://81.11.11.111:51820?private_key=...&peer_public_key=...&local_address=11.44.55.55/32#name
        // wg://privateKey@host:port?publicKey=...&address=...
        val u = splitStandardUri(raw, 51820)
        val q = u.query
        val host = u.host
        val port = u.port

        val privKey = u.userInfo.ifEmpty {
            (q["privatekey"] ?: q["privkey"] ?: q["secretkey"] ?: q["secret"]).orEmpty()
        }.trim()
        val pubKey = (
            q["publickey"]
                ?: q["peerpublickey"]
                ?: q["serverpublickey"]
                ?: q["pubkey"]
                ?: q["pk"]
                ?: q["peerkey"]
            ).orEmpty().trim()
        val psk = (
            q["presharedkey"]
                ?: q["psk"]
                ?: q["sharedkey"]
            ).orEmpty().trim()
        val addressRaw = (
            q["localaddress"]
                ?: q["address"]
                ?: q["ip"]
                ?: q["clientip"]
                ?: q["addresses"]
            ).orEmpty().ifEmpty { "10.8.0.2/32" }

        val addrParts = addressRaw.split(',', ';').map { it.trim() }.filter { it.isNotEmpty() }
        val ipv4 = addrParts.firstOrNull { !it.contains(':') } ?: "10.8.0.2/32"
        val ipv6 = addrParts.firstOrNull { it.contains(':') }.orEmpty()
        val mtu = q["mtu"]?.toIntOrNull()?.coerceIn(576, 9000) ?: 1420
        val keepalive = (q["persistentkeepalive"] ?: q["keepalive"])?.toIntOrNull() ?: 25
        val reservedRaw = q["reserved"].orEmpty()

        val jc = q["jc"].orEmpty()
        val jmin = q["jmin"].orEmpty()
        val jmax = q["jmax"].orEmpty()
        val s1 = q["s1"].orEmpty()
        val s2 = q["s2"].orEmpty()
        val h1 = q["h1"].orEmpty()
        val h2 = q["h2"].orEmpty()
        val h3 = q["h3"].orEmpty()
        val h4 = q["h4"].orEmpty()
        val isAmnezia = scheme == "awg" || scheme == "amneziawg" ||
            listOf(jc, jmin, jmax, s1, s2, h1, h2, h3, h4).any { it.isNotEmpty() }

        require(host.isNotEmpty() && privKey.isNotEmpty() && pubKey.isNotEmpty()) {
            "Некорректная ссылка WireGuard (нужны host:port, private_key и peer_public_key/publicKey)"
        }

        val remark = u.fragment.trim()
        val label = if (isAmnezia) "AmneziaWG" else "WireGuard"

        return ParsedProxyLink(
            protocolLabel = label,
            suggestedName = sanitizeProxyName(remark).ifEmpty { (if (isAmnezia) "awg-" else "wg-") + host },
            serverSummary = "$host:$port",
            buildYamlForName = { name ->
                val safeName = sanitizeProxyName(name)
                buildString {
                    appendLine("  - name: ${yamlQuote(safeName)}")
                    appendLine("    type: wireguard")
                    appendLine("    server: $host")
                    appendLine("    port: $port")
                    appendLine("    ip: $ipv4")
                    if (ipv6.isNotEmpty()) appendLine("    ipv6: $ipv6")
                    appendLine("    private-key: ${yamlQuote(privKey)}")
                    appendLine("    public-key: ${yamlQuote(pubKey)}")
                    if (psk.isNotEmpty()) appendLine("    pre-shared-key: ${yamlQuote(psk)}")
                    if (reservedRaw.isNotEmpty()) {
                        val nums = reservedRaw.split(',', ' ').mapNotNull { it.trim().toIntOrNull() }
                        if (nums.size == 3) {
                            appendLine("    reserved: [${nums.joinToString(", ")}]")
                        }
                    }
                    appendLine("    mtu: $mtu")
                    appendLine("    persistent-keepalive: $keepalive")
                    appendLine("    remote-dns-resolve: true")
                    appendLine("    udp: true")
                    if (isAmnezia) {
                        appendLine("    amnezia-wg-option:")
                        appendLine("      version: 2")
                        if (jc.isNotEmpty()) appendLine("      jc: $jc")
                        if (jmin.isNotEmpty()) appendLine("      jmin: $jmin")
                        if (jmax.isNotEmpty()) appendLine("      jmax: $jmax")
                        if (s1.isNotEmpty()) appendLine("      s1: $s1")
                        if (s2.isNotEmpty()) appendLine("      s2: $s2")
                        if (h1.isNotEmpty()) appendLine("      h1: ${if (h1.contains('-')) yamlQuote(h1) else h1}")
                        if (h2.isNotEmpty()) appendLine("      h2: ${if (h2.contains('-')) yamlQuote(h2) else h2}")
                        if (h3.isNotEmpty()) appendLine("      h3: ${if (h3.contains('-')) yamlQuote(h3) else h3}")
                        if (h4.isNotEmpty()) appendLine("      h4: ${if (h4.contains('-')) yamlQuote(h4) else h4}")
                    }
                }.trimEnd()
            }
        )
    }

    private fun parseTrojan(raw: String): ParsedProxyLink {
        val u = splitStandardUri(raw, 443)
        val q = u.query
        val password = u.userInfo.trim().ifEmpty { q["password"].orEmpty().trim() }
        val host = u.host
        val port = u.port
        require(password.isNotEmpty() && host.isNotEmpty()) { "Некорректная ссылка trojan://" }

        val sni = (q["sni"] ?: q["peer"] ?: q["servername"]).orEmpty()
        val fp = (q["fp"] ?: q["fingerprint"] ?: q["clientfingerprint"]).orEmpty()
        val netType = (q["type"] ?: q["net"]).orEmpty().lowercase()
        val path = (q["path"] ?: u.path.takeIf { it.isNotEmpty() && it != "/" }).orEmpty()
        val wsHost = (q["host"] ?: q["wshost"]).orEmpty()
        val serviceName = q["servicename"].orEmpty()
        val alpnList = q["alpn"].orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }
        val insecure = isTruthy(q["allowinsecure"]) || isTruthy(q["insecure"]) || isTruthy(q["skipcertverify"])
        val remark = u.fragment.trim()

        return ParsedProxyLink(
            protocolLabel = "Trojan",
            suggestedName = sanitizeProxyName(remark).ifEmpty { "trojan-$host" },
            serverSummary = "$host:$port",
            buildYamlForName = { name ->
                val safeName = sanitizeProxyName(name)
                buildString {
                    appendLine("  - name: ${yamlQuote(safeName)}")
                    appendLine("    type: trojan")
                    appendLine("    server: $host")
                    appendLine("    port: $port")
                    appendLine("    password: ${yamlQuote(password)}")
                    appendLine("    udp: true")
                    if (sni.isNotEmpty()) appendLine("    sni: ${yamlQuote(sni)}")
                    if (fp.isNotEmpty()) appendLine("    client-fingerprint: ${yamlQuote(fp)}")
                    if (insecure) appendLine("    skip-cert-verify: true")
                    if (alpnList.isNotEmpty()) {
                        appendLine("    alpn:")
                        alpnList.forEach { appendLine("      - ${yamlQuote(it)}") }
                    }
                    if (netType == "ws" || netType == "httpupgrade") {
                        appendLine("    network: ws")
                        appendLine("    ws-opts:")
                        appendLine("      path: ${yamlQuote(path.ifEmpty { "/" })}")
                        if (wsHost.isNotEmpty()) {
                            appendLine("      headers:")
                            appendLine("        Host: ${yamlQuote(wsHost)}")
                        }
                    } else if (netType == "grpc") {
                        appendLine("    network: grpc")
                        if (serviceName.isNotEmpty()) {
                            appendLine("    grpc-opts:")
                            appendLine("      grpc-service-name: ${yamlQuote(serviceName)}")
                        }
                    }
                }.trimEnd()
            }
        )
    }

    private fun parseShadowsocks(raw: String): ParsedProxyLink {
        val after = raw.substringAfter("://")
        val remark = decodeUrl(after.substringAfter('#', "")).trim()
        val body = after.substringBefore('#').substringBefore('?').trimEnd('/')

        val method: String
        val password: String
        val host: String
        val port: Int

        if (body.contains('@')) {
            val userRaw = body.substringBeforeLast('@')
            val hp = body.substringAfterLast('@')
            val pair = splitHostPort(hp, 8388)
            host = pair.first
            port = pair.second
            val decodedUser = if (userRaw.contains(':')) {
                decodeUrl(userRaw)
            } else {
                runCatching { decodeBase64String(decodeUrl(userRaw)) }.getOrElse { decodeUrl(userRaw) }
            }
            val colon = decodedUser.indexOf(':')
            require(colon > 0) { "Некорректные учётные данные ss://" }
            method = decodedUser.substring(0, colon)
            password = decodedUser.substring(colon + 1)
        } else {
            val decoded = decodeBase64String(decodeUrl(body))
            val at = decoded.lastIndexOf('@')
            require(at > 0) { "Некорректная ссылка ss://" }
            val creds = decoded.substring(0, at)
            val hp = decoded.substring(at + 1)
            val pair = splitHostPort(hp, 8388)
            host = pair.first
            port = pair.second
            val colon = creds.indexOf(':')
            require(colon > 0) { "Некорректный формат method:password в ss://" }
            method = creds.substring(0, colon)
            password = creds.substring(colon + 1)
        }

        require(host.isNotEmpty() && method.isNotEmpty()) { "Некорректная ссылка ss://" }

        return ParsedProxyLink(
            protocolLabel = "Shadowsocks",
            suggestedName = sanitizeProxyName(remark).ifEmpty { "ss-$host" },
            serverSummary = "$host:$port",
            buildYamlForName = { name ->
                val safeName = sanitizeProxyName(name)
                buildString {
                    appendLine("  - name: ${yamlQuote(safeName)}")
                    appendLine("    type: ss")
                    appendLine("    server: $host")
                    appendLine("    port: $port")
                    appendLine("    cipher: ${yamlQuote(method)}")
                    appendLine("    password: ${yamlQuote(password)}")
                    append("    udp: true")
                }
            }
        )
    }

    private fun parseVmess(raw: String): ParsedProxyLink {
        val after = raw.substringAfter("://")
        // Поддержка как стандартного vmess://base64(json), так и URI-формата vmess://uuid@host:port?...
        if (after.contains('@') && !after.substringBefore('@').startsWith("{")) {
            val u = splitStandardUri(raw, 443)
            val userPart = if (u.userInfo.contains(':')) u.userInfo.substringAfter(':') else u.userInfo
            val host = u.host
            val port = u.port
            val q = u.query
            val netType = (q["type"] ?: q["net"]).orEmpty().lowercase().ifEmpty { "tcp" }
            val security = (q["security"] ?: q["tls"]).orEmpty().lowercase()
            val tls = security == "tls" || isTruthy(q["tls"])
            val sni = (q["sni"] ?: q["servername"] ?: q["peer"]).orEmpty()
            val wsHost = (q["host"] ?: q["wshost"]).orEmpty()
            val path = (q["path"] ?: u.path.takeIf { it.isNotEmpty() && it != "/" }).orEmpty()
            val fp = (q["fp"] ?: q["fingerprint"]).orEmpty()
            val remark = u.fragment.trim()
            require(host.isNotEmpty() && userPart.isNotEmpty()) { "Некорректная ссылка vmess://" }
            return buildVmessParsed(
                host = host,
                port = port,
                uuid = userPart,
                aid = q["aid"]?.toIntOrNull() ?: 0,
                cipher = (q["scy"] ?: q["cipher"]).orEmpty().ifEmpty { "auto" },
                netType = netType,
                tls = tls,
                sni = sni,
                wsHost = wsHost,
                path = path,
                fp = fp,
                insecure = isTruthy(q["allowinsecure"]) || isTruthy(q["insecure"]),
                remark = remark
            )
        }

        val encoded = after.substringBefore('#').trim()
        val jsonStr = decodeBase64String(decodeUrl(encoded))
        val obj = JSONObject(jsonStr)
        val host = obj.optString("add", "").trim()
        val port = obj.optString("port", "443").toIntOrNull() ?: 443
        val uuid = obj.optString("id", "").trim()
        val aid = obj.optString("aid", "0").toIntOrNull() ?: 0
        val cipher = obj.optString("scy", "auto").ifBlank { "auto" }
        val netType = obj.optString("net", "tcp").lowercase()
        val tls = obj.optString("tls", "").equals("tls", true)
        val sni = obj.optString("sni", "").ifBlank { obj.optString("host", "") }
        val wsHost = obj.optString("host", "")
        val path = obj.optString("path", "")
        val fp = obj.optString("fp", "")
        val remark = obj.optString("ps", "").trim()
        require(host.isNotEmpty() && uuid.isNotEmpty()) { "Некорректная ссылка vmess://" }

        return buildVmessParsed(host, port, uuid, aid, cipher, netType, tls, sni, wsHost, path, fp, false, remark)
    }

    private fun buildVmessParsed(
        host: String,
        port: Int,
        uuid: String,
        aid: Int,
        cipher: String,
        netType: String,
        tls: Boolean,
        sni: String,
        wsHost: String,
        path: String,
        fp: String,
        insecure: Boolean,
        remark: String
    ): ParsedProxyLink {
        return ParsedProxyLink(
            protocolLabel = "VMess",
            suggestedName = sanitizeProxyName(remark).ifEmpty { "vmess-$host" },
            serverSummary = "$host:$port",
            buildYamlForName = { name ->
                val safeName = sanitizeProxyName(name)
                buildString {
                    appendLine("  - name: ${yamlQuote(safeName)}")
                    appendLine("    type: vmess")
                    appendLine("    server: $host")
                    appendLine("    port: $port")
                    appendLine("    uuid: ${yamlQuote(uuid)}")
                    appendLine("    alterId: $aid")
                    appendLine("    cipher: ${yamlQuote(cipher)}")
                    appendLine("    udp: true")
                    if (tls) {
                        appendLine("    tls: true")
                        if (sni.isNotEmpty()) appendLine("    servername: ${yamlQuote(sni)}")
                        if (fp.isNotEmpty()) appendLine("    client-fingerprint: ${yamlQuote(fp)}")
                        if (insecure) appendLine("    skip-cert-verify: true")
                    }
                    if (netType == "ws" || netType == "httpupgrade") {
                        appendLine("    network: ws")
                        appendLine("    ws-opts:")
                        appendLine("      path: ${yamlQuote(path.ifEmpty { "/" })}")
                        if (wsHost.isNotEmpty()) {
                            appendLine("      headers:")
                            appendLine("        Host: ${yamlQuote(wsHost)}")
                        }
                    } else if (netType == "grpc") {
                        appendLine("    network: grpc")
                        if (path.isNotEmpty()) {
                            appendLine("    grpc-opts:")
                            appendLine("      grpc-service-name: ${yamlQuote(path)}")
                        }
                    }
                }.trimEnd()
            }
        )
    }

    private fun parseTuic(raw: String): ParsedProxyLink {
        val u = splitStandardUri(raw, 443)
        val q = u.query
        val userInfo = u.userInfo
        val uuid = userInfo.substringBefore(':').trim().ifEmpty { q["uuid"].orEmpty().trim() }
        val password = if (userInfo.contains(':')) {
            userInfo.substringAfter(':').trim()
        } else {
            q["password"].orEmpty().trim()
        }
        val host = u.host
        val port = u.port
        require(uuid.isNotEmpty() && host.isNotEmpty()) { "Некорректная ссылка tuic://" }

        val sni = (q["sni"] ?: q["servername"] ?: q["peer"]).orEmpty()
        val cc = q["congestioncontrol"].orEmpty().ifEmpty { "bbr" }
        val udpMode = q["udprelaymode"].orEmpty()
        val alpnList = q["alpn"].orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }
        val insecure = isTruthy(q["allowinsecure"]) || isTruthy(q["insecure"]) || isTruthy(q["skipcertverify"])
        val remark = u.fragment.trim()

        return ParsedProxyLink(
            protocolLabel = "TUIC",
            suggestedName = sanitizeProxyName(remark).ifEmpty { "tuic-$host" },
            serverSummary = "$host:$port",
            buildYamlForName = { name ->
                val safeName = sanitizeProxyName(name)
                buildString {
                    appendLine("  - name: ${yamlQuote(safeName)}")
                    appendLine("    type: tuic")
                    appendLine("    server: $host")
                    appendLine("    port: $port")
                    appendLine("    uuid: ${yamlQuote(uuid)}")
                    appendLine("    password: ${yamlQuote(password)}")
                    appendLine("    congestion-controller: ${yamlQuote(cc)}")
                    if (udpMode.isNotEmpty()) appendLine("    udp-relay-mode: ${yamlQuote(udpMode)}")
                    if (sni.isNotEmpty()) appendLine("    sni: ${yamlQuote(sni)}")
                    if (insecure) appendLine("    skip-cert-verify: true")
                    if (alpnList.isNotEmpty()) {
                        appendLine("    alpn:")
                        alpnList.forEach { appendLine("      - ${yamlQuote(it)}") }
                    }
                }.trimEnd()
            }
        )
    }

    private fun parseSocksOrHttp(raw: String, type: String): ParsedProxyLink {
        val defaultPort = if (type == "socks5") 1080 else 8080
        val u = splitStandardUri(raw, defaultPort)
        val host = u.host
        val port = u.port
        require(host.isNotEmpty()) { "Некорректная ссылка $type://" }

        val rawUser = u.userInfo
        val decodedUser = if (rawUser.isNotEmpty() && !rawUser.contains(':')) {
            runCatching {
                val b64 = decodeBase64String(rawUser)
                if (b64.contains(':')) b64 else rawUser
            }.getOrElse { rawUser }
        } else {
            rawUser
        }
        val user = if (decodedUser.contains(':')) decodedUser.substringBefore(':') else decodedUser
        val pass = if (decodedUser.contains(':')) decodedUser.substringAfter(':') else ""
        val remark = u.fragment.trim()

        return ParsedProxyLink(
            protocolLabel = type.uppercase(),
            suggestedName = sanitizeProxyName(remark).ifEmpty { "$type-$host" },
            serverSummary = "$host:$port",
            buildYamlForName = { name ->
                val safeName = sanitizeProxyName(name)
                buildString {
                    appendLine("  - name: ${yamlQuote(safeName)}")
                    appendLine("    type: $type")
                    appendLine("    server: $host")
                    appendLine("    port: $port")
                    if (user.isNotEmpty()) appendLine("    username: ${yamlQuote(user)}")
                    if (pass.isNotEmpty()) appendLine("    password: ${yamlQuote(pass)}")
                    if (type == "socks5") appendLine("    udp: true")
                    if (raw.startsWith("https://", ignoreCase = true)) appendLine("    tls: true")
                }.trimEnd()
            }
        )
    }

    private val YAML_ITEM_NAME_REGEX = Regex("""^\s*(#\s*)?-\s*(?:\{\s*)?name\s*:\s*(.+)$""")
    private val YAML_KV_REGEX = Regex("""^([a-zA-Z0-9_.-]+)\s*:\s*(.*)$""")

    private fun extractYamlScalarName(rawAfterColon: String): String {
        val trimmed = rawAfterColon.trim()
        return when {
            trimmed.startsWith("\"") -> {
                val end = trimmed.indexOf('"', 1)
                if (end > 1) trimmed.substring(1, end).trim() else trimmed.trim('"').trim()
            }
            trimmed.startsWith("'") -> {
                val end = trimmed.indexOf('\'', 1)
                if (end > 1) trimmed.substring(1, end).trim() else trimmed.trim('\'').trim()
            }
            else -> trimmed.substringBefore(" #").substringBefore(",").substringBefore("}").trim()
        }
    }

    private fun isCommentedYamlItemBodyLine(line: String): Boolean {
        val trimmed = line.trim()
        if (!trimmed.startsWith("#")) return false
        val body = trimmed.removePrefix("#").trimStart()
        if (body.isEmpty() || body.startsWith("---")) return false
        if (body.startsWith("#")) return true
        if (body.startsWith("- ")) return true
        val kv = YAML_KV_REGEX.matchEntire(body) ?: return false
        val key = kv.groupValues[1]
        return key.all { it.isLetterOrDigit() || it == '-' || it == '_' || it == '.' }
    }

    fun uncommentYamlBlock(block: String): String {
        return block.replace("\r\n", "\n")
            .split("\n")
            .joinToString("\n") { line ->
                val trimmed = line.trimStart()
                if (!trimmed.startsWith("#")) {
                    line
                } else {
                    val lead = line.takeWhile { it == ' ' || it == '\t' }
                    val afterHash = trimmed.removePrefix("#")
                    val stripped = if (afterHash.startsWith(" ")) afterHash.substring(1) else afterHash
                    lead + stripped
                }
            }.trimEnd()
    }

    fun commentYamlBlock(block: String, preserveInnerComments: Boolean = false): String {
        val source = if (preserveInnerComments) {
            block.replace("\r\n", "\n").trimEnd()
        } else {
            uncommentYamlBlock(block)
        }
        return source.split("\n").joinToString("\n") { line ->
            if (line.isBlank()) {
                line
            } else if (line.startsWith("  ")) {
                "  # " + line.substring(2)
            } else {
                "# $line"
            }
        }
    }

    fun extractFirstNameFromYamlBlock(block: String): String {
        val clean = uncommentYamlBlock(block)
        for (line in clean.lines()) {
            val m = YAML_ITEM_NAME_REGEX.matchEntire(line)
            if (m != null) {
                val n = extractYamlScalarName(m.groupValues[2])
                if (n.isNotEmpty()) return n
            }
        }
        return ""
    }

    fun buildManualProxyYaml(
        name: String,
        type: String,
        server: String,
        port: Int,
        username: String = "",
        password: String = ""
    ): String {
        val safeName = sanitizeProxyName(name)
        val safeType = type.trim().lowercase().ifEmpty { "socks5" }
        val safeServer = server.trim().ifEmpty { "127.0.0.1" }
        val safePort = port.coerceIn(1, 65535)
        return buildString {
            appendLine("  - name: ${yamlQuote(safeName)}")
            appendLine("    type: $safeType")
            appendLine("    server: $safeServer")
            appendLine("    port: $safePort")
            if (username.isNotBlank()) appendLine("    username: ${yamlQuote(username.trim())}")
            if (password.isNotBlank()) appendLine("    password: ${yamlQuote(password.trim())}")
            if (safeType == "socks5" || safeType == "vless" || safeType == "trojan" || safeType == "ss" || safeType == "wireguard") {
                appendLine("    udp: true")
            }
        }.trimEnd()
    }

    fun buildProxyGroupYaml(
        name: String,
        type: String,
        members: List<String>,
        testUrl: String = "",
        intervalSec: Int = 300
    ): String {
        val safeName = sanitizeProxyName(name)
        val safeType = type.trim().lowercase().ifEmpty { "select" }
        val cleanMembers = members.map { sanitizeProxyName(it) }.filter { it.isNotEmpty() }.distinct()
            .ifEmpty { listOf("DIRECT") }
        return buildString {
            appendLine("  - name: ${yamlQuote(safeName)}")
            appendLine("    type: $safeType")
            appendLine("    proxies:")
            cleanMembers.forEach { m ->
                appendLine("      - ${yamlQuote(m)}")
            }
            if (safeType == "url-test" || safeType == "fallback" || safeType == "load-balance") {
                val url = testUrl.trim().ifEmpty { "https://www.gstatic.com/generate_204" }
                appendLine("    url: ${yamlQuote(url)}")
                appendLine("    interval: ${intervalSec.coerceIn(30, 3600)}")
            }
        }.trimEnd()
    }

    /**
     * Извлекает список всех прокси (активных и закомментированных, блочных и inline { ... })
     * из раздела «2. Прокси» (proxies:) для полноценного отображения, переключения и редактирования.
     */
    fun extractProxiesFromYaml(proxiesYaml: String): List<ProxyYamlEntry> {
        val lines = proxiesYaml.replace("\r\n", "\n").split("\n")
        val result = mutableListOf<ProxyYamlEntry>()
        val inlineTypeRegex = Regex("""\btype\s*:\s*["']?([^"',}\s]+)["']?""", RegexOption.IGNORE_CASE)
        val inlineServerRegex = Regex("""\bserver\s*:\s*["']?([^"',}\s]+)["']?""", RegexOption.IGNORE_CASE)
        val inlinePortRegex = Regex("""\bport\s*:\s*(\d+)""", RegexOption.IGNORE_CASE)

        var inProxies = false
        var curName: String? = null
        var curEnabled = true
        var curType = ""
        var curServer = ""
        var curPort = 0
        var curIsInline = false
        val curBlock = mutableListOf<String>()

        fun flushCurrent() {
            val name = curName?.trim().orEmpty()
            if (name.isNotEmpty()) {
                result.add(
                    ProxyYamlEntry(
                        name = name,
                        type = curType.ifEmpty { "proxy" },
                        server = curServer,
                        port = curPort,
                        enabled = curEnabled,
                        rawBlock = curBlock.joinToString("\n").trimEnd()
                    )
                )
            }
            curName = null
            curType = ""
            curServer = ""
            curPort = 0
            curIsInline = false
            curBlock.clear()
        }

        for (line in lines) {
            val trimmed = line.trim()
            val isTopLevel = line.isNotEmpty() && line[0] != ' ' && line[0] != '\t' && !trimmed.startsWith("#") && trimmed.contains(":")
            if (isTopLevel) {
                if (trimmed.startsWith("proxies:")) {
                    inProxies = true
                    continue
                } else if (inProxies) {
                    flushCurrent()
                    inProxies = false
                }
            }
            if (!inProxies) continue

            val nameMatch = YAML_ITEM_NAME_REGEX.matchEntire(line)
            if (nameMatch != null) {
                flushCurrent()
                curEnabled = nameMatch.groupValues[1].isBlank()
                curName = extractYamlScalarName(nameMatch.groupValues[2])
                curBlock.add(line)
                val body = trimmed.removePrefix("#").trimStart()
                if (body.startsWith("- {") || body.startsWith("-{")) {
                    curIsInline = true
                    inlineTypeRegex.find(body)?.let { curType = it.groupValues[1].trim() }
                    inlineServerRegex.find(body)?.let { curServer = it.groupValues[1].trim() }
                    inlinePortRegex.find(body)?.let { curPort = it.groupValues[1].toIntOrNull() ?: 0 }
                    flushCurrent()
                }
                continue
            }

            if (curName != null && !curIsInline) {
                if (trimmed.isEmpty()) {
                    flushCurrent()
                    continue
                }
                if (curEnabled) {
                    if (trimmed.startsWith("#")) {
                        // Не глотаем внешние комментарии-разделители между блоками
                        if (!line.startsWith("    ")) {
                            flushCurrent()
                            continue
                        }
                        curBlock.add(line)
                        continue
                    }
                    curBlock.add(line)
                    val kv = YAML_KV_REGEX.matchEntire(trimmed)
                    if (kv != null) {
                        val k = kv.groupValues[1].lowercase()
                        val v = extractYamlScalarName(kv.groupValues[2])
                        when (k) {
                            "type" -> if (curType.isEmpty()) curType = v
                            "server" -> if (curServer.isEmpty()) curServer = v
                            "port" -> if (curPort == 0) curPort = v.toIntOrNull() ?: 0
                        }
                    }
                } else {
                    if (!isCommentedYamlItemBodyLine(line)) {
                        flushCurrent()
                        continue
                    }
                    curBlock.add(line)
                    val body = trimmed.removePrefix("#").trimStart()
                    val kv = YAML_KV_REGEX.matchEntire(body)
                    if (kv != null) {
                        val k = kv.groupValues[1].lowercase()
                        val v = extractYamlScalarName(kv.groupValues[2])
                        when (k) {
                            "type" -> if (curType.isEmpty()) curType = v
                            "server" -> if (curServer.isEmpty()) curServer = v
                            "port" -> if (curPort == 0) curPort = v.toIntOrNull() ?: 0
                        }
                    }
                }
            }
        }
        flushCurrent()
        return result
    }

    /**
     * Извлекает все proxy-groups (активные и закомментированные, ручные и созданные автоматически).
     */
    fun extractProxyGroupsDetailed(rulesYaml: String): List<ProxyGroupYamlEntry> {
        val lines = rulesYaml.replace("\r\n", "\n").split("\n")
        val result = mutableListOf<ProxyGroupYamlEntry>()
        val inlineTypeRegex = Regex("""\btype\s*:\s*["']?([^"',}\s]+)["']?""", RegexOption.IGNORE_CASE)
        val inlineProxiesRegex = Regex("""\bproxies\s*:\s*\[([^\]]*)\]""", RegexOption.IGNORE_CASE)

        var inGroups = false
        var curName: String? = null
        var curEnabled = true
        var curType = ""
        var curInMembers = false
        val curMembers = mutableListOf<String>()
        val curBlock = mutableListOf<String>()

        fun flushCurrent() {
            val name = curName?.trim().orEmpty()
            if (name.isNotEmpty()) {
                result.add(
                    ProxyGroupYamlEntry(
                        name = name,
                        type = curType.ifEmpty { "select" },
                        members = curMembers.toList(),
                        enabled = curEnabled,
                        rawBlock = curBlock.joinToString("\n").trimEnd()
                    )
                )
            }
            curName = null
            curType = ""
            curInMembers = false
            curMembers.clear()
            curBlock.clear()
        }

        for (line in lines) {
            val trimmed = line.trim()
            val isTopLevel = line.isNotEmpty() && line[0] != ' ' && line[0] != '\t' && !trimmed.startsWith("#") && trimmed.contains(":")
            if (isTopLevel) {
                if (trimmed.startsWith("proxy-groups:")) {
                    inGroups = true
                    continue
                } else if (inGroups) {
                    flushCurrent()
                    inGroups = false
                }
            }
            if (!inGroups) continue

            val nameMatch = YAML_ITEM_NAME_REGEX.matchEntire(line)
            if (nameMatch != null) {
                flushCurrent()
                curEnabled = nameMatch.groupValues[1].isBlank()
                curName = extractYamlScalarName(nameMatch.groupValues[2])
                curBlock.add(line)
                val body = trimmed.removePrefix("#").trimStart()
                if (body.startsWith("- {") || body.startsWith("-{")) {
                    inlineTypeRegex.find(body)?.let { curType = it.groupValues[1].trim() }
                    inlineProxiesRegex.find(body)?.let { pm ->
                        pm.groupValues[1].split(",").forEach { token ->
                            val clean = token.trim().trim('"', '\'')
                            if (clean.isNotEmpty()) curMembers.add(clean)
                        }
                    }
                    flushCurrent()
                }
                continue
            }

            if (curName != null) {
                if (trimmed.isEmpty()) {
                    flushCurrent()
                    continue
                }
                val body = if (curEnabled) {
                    if (trimmed.startsWith("#")) {
                        if (!line.startsWith("    ")) {
                            flushCurrent()
                            continue
                        }
                        curBlock.add(line)
                        continue
                    }
                    curBlock.add(line)
                    trimmed
                } else {
                    if (!isCommentedYamlItemBodyLine(line)) {
                        flushCurrent()
                        continue
                    }
                    curBlock.add(line)
                    trimmed.removePrefix("#").trimStart()
                }

                if (body.startsWith("- ")) {
                    if (curInMembers) {
                        val member = extractYamlScalarName(body.removePrefix("-").trim())
                        if (member.isNotEmpty()) curMembers.add(member)
                    }
                } else {
                    val kv = YAML_KV_REGEX.matchEntire(body)
                    if (kv != null) {
                        val k = kv.groupValues[1].lowercase()
                        val v = kv.groupValues[2].trim()
                        when (k) {
                            "type" -> {
                                curInMembers = false
                                if (curType.isEmpty()) curType = extractYamlScalarName(v)
                            }
                            "proxies" -> {
                                curInMembers = true
                                if (v.startsWith("[")) {
                                    v.trim('[', ']').split(",").forEach { token ->
                                        val clean = token.trim().trim('"', '\'')
                                        if (clean.isNotEmpty()) curMembers.add(clean)
                                    }
                                    curInMembers = false
                                }
                            }
                            else -> curInMembers = false
                        }
                    }
                }
            }
        }
        flushCurrent()
        return result
    }

    /**
     * Комментирует или раскомментирует блок конкретного прокси в разделе «2. Прокси».
     */
    fun toggleProxyEnabledInYaml(proxiesYaml: String, proxyName: String, enable: Boolean): String {
        val lines = proxiesYaml.replace("\r\n", "\n").split("\n").toMutableList()
        val (startIdx, endIdx) = findSectionItemBlockRange(lines, "proxies:", proxyName)
        if (startIdx < 0) return proxiesYaml
        val blockLines = lines.subList(startIdx, endIdx)
        val firstCommented = blockLines.firstOrNull()?.trimStart()?.startsWith("#") == true
        if (enable && !firstCommented) return proxiesYaml
        val block = blockLines.joinToString("\n")
        val nextLines = when {
            enable -> uncommentYamlBlock(block).split("\n")
            !firstCommented -> commentYamlBlock(block, preserveInnerComments = true).split("\n")
            else -> blockLines.map { l ->
                val t = l.trim()
                if (t.isNotEmpty() && !t.startsWith("#")) {
                    val lead = l.takeWhile { it == ' ' || it == '\t' }
                    "$lead# ${l.substring(lead.length)}"
                } else l
            }
        }
        val updated = ArrayList<String>(lines.size)
        updated.addAll(lines.subList(0, startIdx))
        updated.addAll(nextLines)
        updated.addAll(lines.subList(endIdx, lines.size))
        return updated.joinToString("\n")
    }

    /**
     * Синхронно включает/выключает связанную proxy-group при переключении прокси:
     * - группу с именем Proxy-<proxyName>
     * - либо любую группу, у которой этот прокси является единственным участником (не считая DIRECT/REJECT).
     */
    fun syncProxyGroupsForProxyToggle(rulesYaml: String, proxyName: String, enable: Boolean): String {
        val groups = extractProxyGroupsDetailed(rulesYaml)
        var updated = rulesYaml
        val builtins = setOf("DIRECT", "REJECT")
        for (g in groups) {
            val nonBuiltin = g.members.filterNot { it.uppercase() in builtins }
            val matchesDefaultName = g.name.equals("Proxy-$proxyName", ignoreCase = true)
            val isSoleMember = nonBuiltin.size == 1 && nonBuiltin.first().equals(proxyName, ignoreCase = true)
            if (matchesDefaultName || isSoleMember) {
                updated = toggleProxyGroupBlockInRulesYaml(updated, g.name, enable)
            }
        }
        return updated
    }

    fun toggleProxyGroupBlockInRulesYaml(rulesYaml: String, groupName: String, enable: Boolean): String {
        val lines = rulesYaml.replace("\r\n", "\n").split("\n").toMutableList()
        val (startIdx, endIdx) = findSectionItemBlockRange(lines, "proxy-groups:", groupName)
        if (startIdx < 0) return rulesYaml
        val blockLines = lines.subList(startIdx, endIdx)
        val firstCommented = blockLines.firstOrNull()?.trimStart()?.startsWith("#") == true
        if (enable && !firstCommented) return rulesYaml
        val block = blockLines.joinToString("\n")
        val nextLines = when {
            enable -> uncommentYamlBlock(block).split("\n")
            !firstCommented -> commentYamlBlock(block, preserveInnerComments = true).split("\n")
            else -> blockLines.map { l ->
                val t = l.trim()
                if (t.isNotEmpty() && !t.startsWith("#")) {
                    val lead = l.takeWhile { it == ' ' || it == '\t' }
                    "$lead# ${l.substring(lead.length)}"
                } else l
            }
        }
        val updated = ArrayList<String>(lines.size)
        updated.addAll(lines.subList(0, startIdx))
        updated.addAll(nextLines)
        updated.addAll(lines.subList(endIdx, lines.size))
        return updated.joinToString("\n")
    }

    /**
     * Заменяет или добавляет блок прокси в разделе «2. Прокси» (поддерживает переименование и смену вкл/выкл).
     */
    fun replaceOrUpsertProxyBlock(
        proxiesYaml: String,
        oldProxyName: String?,
        rawNewBlock: String,
        enabled: Boolean
    ): Pair<String, String> {
        val cleanBlock = uncommentYamlBlock(rawNewBlock).trimEnd()
        val finalName = extractFirstNameFromYamlBlock(cleanBlock).ifEmpty { oldProxyName.orEmpty().trim() }
        val formattedBlock = if (enabled) cleanBlock else commentYamlBlock(cleanBlock)
        val lookupName = oldProxyName?.trim().takeIf { !it.isNullOrEmpty() } ?: finalName
        val normalized = proxiesYaml.replace("\r\n", "\n")
        val lines = normalized.split("\n").toMutableList()
        val (startIdx, endIdx) = findSectionItemBlockRange(lines, "proxies:", lookupName)
        if (startIdx >= 0) {
            val blockLines = formattedBlock.split("\n")
            val updated = ArrayList<String>(lines.size + blockLines.size)
            updated.addAll(lines.subList(0, startIdx))
            updated.addAll(blockLines)
            updated.addAll(lines.subList(endIdx, lines.size))
            return updated.joinToString("\n") to finalName
        }
        return upsertProxyInProxiesYaml(normalized, finalName, formattedBlock) to finalName
    }

    /**
     * Заменяет или добавляет блок proxy-group в разделе «3. Группы и правила».
     */
    fun replaceOrUpsertProxyGroupBlock(
        rulesYaml: String,
        oldGroupName: String?,
        rawNewBlock: String,
        enabled: Boolean
    ): Pair<String, String> {
        val cleanBlock = uncommentYamlBlock(rawNewBlock).trimEnd()
        val finalName = extractFirstNameFromYamlBlock(cleanBlock).ifEmpty { oldGroupName.orEmpty().trim() }
        val formattedBlock = if (enabled) cleanBlock else commentYamlBlock(cleanBlock)
        val lookupName = oldGroupName?.trim().takeIf { !it.isNullOrEmpty() } ?: finalName
        val normalized = rulesYaml.replace("\r\n", "\n")
        val lines = normalized.split("\n").toMutableList()
        val (startIdx, endIdx) = findSectionItemBlockRange(lines, "proxy-groups:", lookupName)
        val blockLines = formattedBlock.split("\n")
        if (startIdx >= 0) {
            val updated = ArrayList<String>(lines.size + blockLines.size)
            updated.addAll(lines.subList(0, startIdx))
            updated.addAll(blockLines)
            updated.addAll(lines.subList(endIdx, lines.size))
            return updated.joinToString("\n") to finalName
        }

        // Вставка новой группы в конец секции proxy-groups: или перед rules:
        var inGroups = false
        var groupsHeaderIdx = -1
        var groupsEndIdx = -1
        var rulesHeaderIdx = -1
        for (i in lines.indices) {
            val line = lines[i]
            val trimmed = line.trim()
            val isTopLevel = line.isNotEmpty() && line[0] != ' ' && line[0] != '\t' && !trimmed.startsWith("#") && trimmed.contains(":")
            if (isTopLevel) {
                when {
                    trimmed.startsWith("proxy-groups:") -> {
                        inGroups = true
                        groupsHeaderIdx = i
                    }
                    trimmed.startsWith("rules:") -> {
                        if (inGroups && groupsEndIdx < 0) groupsEndIdx = i
                        inGroups = false
                        rulesHeaderIdx = i
                    }
                    else -> {
                        if (inGroups && groupsEndIdx < 0) groupsEndIdx = i
                        inGroups = false
                    }
                }
            }
        }
        if (groupsHeaderIdx >= 0) {
            var insertAt = if (groupsEndIdx >= 0) groupsEndIdx else lines.size
            while (insertAt > groupsHeaderIdx + 1 && lines[insertAt - 1].isBlank()) {
                insertAt--
            }
            val updated = ArrayList<String>(lines.size + blockLines.size + 2)
            updated.addAll(lines.subList(0, insertAt))
            if (insertAt > groupsHeaderIdx + 1 && lines[insertAt - 1].isNotBlank()) updated.add("")
            updated.addAll(blockLines)
            if (insertAt < lines.size && lines[insertAt].isNotBlank()) updated.add("")
            updated.addAll(lines.subList(insertAt, lines.size))
            return updated.joinToString("\n") to finalName
        }
        val insertAt = if (rulesHeaderIdx >= 0) rulesHeaderIdx else 0
        val updated = ArrayList<String>(lines.size + blockLines.size + 3)
        updated.addAll(lines.subList(0, insertAt))
        updated.add("proxy-groups:")
        updated.addAll(blockLines)
        updated.add("")
        updated.addAll(lines.subList(insertAt, lines.size))
        return updated.joinToString("\n") to finalName
    }

    /**
     * Обновляет ссылки на имя прокси внутри секции proxy-groups: при переименовании прокси.
     */
    fun renameProxyReferencesInRulesYaml(rulesYaml: String, oldName: String, newName: String): String {
        if (oldName.isBlank() || newName.isBlank() || oldName == newName) return rulesYaml
        val lines = rulesYaml.replace("\r\n", "\n").split("\n").toMutableList()
        var inGroups = false
        val memberRegex = Regex("""^(\s*(?:#\s*)?-\s*)(["']?)${Regex.escape(oldName)}(["']?)(\s*(?:#.*)?)$""")
        for (i in lines.indices) {
            val line = lines[i]
            val trimmed = line.trim()
            val isTopLevel = line.isNotEmpty() && line[0] != ' ' && line[0] != '\t' && !trimmed.startsWith("#") && trimmed.contains(":")
            if (isTopLevel) {
                inGroups = trimmed.startsWith("proxy-groups:")
                continue
            }
            if (!inGroups) continue
            val m = memberRegex.matchEntire(line)
            if (m != null) {
                val qOpen = m.groupValues[2]
                val qClose = m.groupValues[3]
                val replaced = if (qOpen.isNotEmpty() && qClose.isNotEmpty()) {
                    "${m.groupValues[1]}$qOpen$newName$qClose${m.groupValues[4]}"
                } else {
                    "${m.groupValues[1]}${yamlQuote(newName)}${m.groupValues[4]}"
                }
                lines[i] = replaced
            }
        }
        return lines.joinToString("\n")
    }

    /**
     * Обновляет ссылки на имя proxy-group в секции rules: при переименовании группы.
     */
    fun renameProxyGroupReferencesInRulesYaml(rulesYaml: String, oldGroupName: String, newGroupName: String): String {
        if (oldGroupName.isBlank() || newGroupName.isBlank() || oldGroupName == newGroupName) return rulesYaml
        val lines = rulesYaml.replace("\r\n", "\n").split("\n").toMutableList()
        var inRules = false
        val suffixRegex = Regex("""(,)(\s*)${Regex.escape(oldGroupName)}(\s*(?:,no-resolve)?\s*(?:#.*)?)$""")
        for (i in lines.indices) {
            val line = lines[i]
            val trimmed = line.trim()
            val isTopLevel = line.isNotEmpty() && line[0] != ' ' && line[0] != '\t' && !trimmed.startsWith("#") && trimmed.contains(":")
            if (isTopLevel) {
                inRules = trimmed.startsWith("rules:")
                continue
            }
            if (!inRules) continue
            if (suffixRegex.containsMatchIn(line)) {
                lines[i] = suffixRegex.replace(line) { m ->
                    "${m.groupValues[1]}${m.groupValues[2]}$newGroupName${m.groupValues[3]}"
                }
            }
        }
        return lines.joinToString("\n")
    }

    /**
     * Удаляет блок прокси из раздела «2. Прокси».
     */
    fun deleteProxyFromYaml(proxiesYaml: String, proxyName: String): String {
        val lines = proxiesYaml.replace("\r\n", "\n").split("\n").toMutableList()
        val (startIdx, endIdx) = findSectionItemBlockRange(lines, "proxies:", proxyName)
        if (startIdx < 0) return proxiesYaml
        val updated = ArrayList<String>(lines.size)
        updated.addAll(lines.subList(0, startIdx))
        updated.addAll(lines.subList(endIdx, lines.size))
        return updated.joinToString("\n")
    }

    /**
     * Удаляет proxy-group из раздела «3. Группы и правила».
     */
    fun deleteProxyGroupFromRulesYaml(rulesYaml: String, groupName: String): String {
        if (groupName.isBlank()) return rulesYaml
        val lines = rulesYaml.replace("\r\n", "\n").split("\n").toMutableList()
        val (startIdx, endIdx) = findSectionItemBlockRange(lines, "proxy-groups:", groupName)
        if (startIdx < 0) return rulesYaml
        val updated = ArrayList<String>(lines.size)
        updated.addAll(lines.subList(0, startIdx))
        updated.addAll(lines.subList(endIdx, lines.size))
        return updated.joinToString("\n")
    }

    /**
     * Автоматически очищает устаревшие записи PWDTT и авто-группы Proxy-PWDTT / Proxy-WDTT:
     * - удаляет группы Proxy-PWDTT и Proxy-WDTT из rulesYaml (включая закомментированные) и перенаправляет правила -> WDTT;
     * - удаляет закомментированный прокси PWDTT из proxiesYaml (включая заголовок-комментарий);
     * - активный прокси PWDTT переименовывает в WDTT (или удаляет дубликат, если WDTT уже присутствует);
     * - удаляет/обновляет ссылки «- "PWDTT"» внутри остальных proxy-groups.
     */
    fun cleanupLegacyPwdtt(proxiesYaml: String, rulesYaml: String): Pair<String, String> {
        var curProxies = proxiesYaml.replace("\r\n", "\n")
        var curRules = rulesYaml.replace("\r\n", "\n")

        // 1. Удаляем Proxy-PWDTT и Proxy-WDTT (даже если закомментированы) и перенаправляем правила -> WDTT
        listOf("Proxy-PWDTT", "Proxy-WDTT").forEach { legacyGroup ->
            curRules = deleteProxyGroupFromRulesYaml(curRules, legacyGroup)
            curRules = redirectActiveRulesForGroup(curRules, legacyGroup, "WDTT").first
        }

        // 2. Обрабатываем прокси PWDTT в proxiesYaml
        val entries = extractProxiesFromYaml(curProxies)
        val hasWdtt = entries.any { it.name.equals("WDTT", ignoreCase = true) }
        val pwdttEntry = entries.firstOrNull { it.name.equals("PWDTT", ignoreCase = true) }
        if (pwdttEntry != null) {
            val lines = curProxies.split("\n")
            val (startIdx, endIdx) = findSectionItemBlockRange(lines, "proxies:", "PWDTT")
            if (startIdx >= 0) {
                if (!pwdttEntry.enabled || hasWdtt) {
                    var cutStart = startIdx
                    if (cutStart > 0 && lines[cutStart - 1].trim().startsWith("#") && lines[cutStart - 1].contains("PWDTT", ignoreCase = true)) {
                        cutStart--
                    }
                    val out = ArrayList<String>(lines.size)
                    out.addAll(lines.subList(0, cutStart))
                    out.addAll(lines.subList(endIdx, lines.size))
                    curProxies = out.joinToString("\n")
                } else {
                    val out = lines.toMutableList()
                    out[startIdx] = out[startIdx].replace(Regex("(?i)PWDTT"), "WDTT")
                    if (startIdx > 0 && out[startIdx - 1].trim().startsWith("#") && out[startIdx - 1].contains("PWDTT", ignoreCase = true)) {
                        out[startIdx - 1] = out[startIdx - 1].replace(Regex("(?i)PWDTT"), "WDTT")
                    }
                    curProxies = out.joinToString("\n")
                }
            }
        }

        // 3. Перенаправляем правила PWDTT -> WDTT и очищаем списки участников proxy-groups
        curRules = redirectActiveRulesForGroup(curRules, "PWDTT", "WDTT").first
        val wdttActive = extractProxiesFromYaml(curProxies).any { it.name.equals("WDTT", ignoreCase = true) && it.enabled }
        val rLines = curRules.split("\n")
        val cleanedRules = ArrayList<String>(rLines.size)
        var inGroups = false
        val pwdttMemberRx = Regex("""^\s*(?:#\s*)?-\s*["']?PWDTT["']?\s*(#.*)?$""", RegexOption.IGNORE_CASE)
        for (line in rLines) {
            val t = line.trim()
            if (line.isNotEmpty() && line[0] != ' ' && line[0] != '\t' && !t.startsWith("#") && t.contains(":")) {
                inGroups = t.startsWith("proxy-groups:")
            }
            if (inGroups && pwdttMemberRx.matches(line)) {
                if (wdttActive && !t.startsWith("#")) {
                    cleanedRules.add(line.replace(Regex("(?i)PWDTT"), "WDTT"))
                }
                continue
            }
            cleanedRules.add(line)
        }
        curRules = cleanedRules.joinToString("\n")
        return curProxies to curRules
    }

    private fun findProxyBlockRange(lines: List<String>, proxyName: String): Pair<Int, Int> =
        findSectionItemBlockRange(lines, "proxies:", proxyName)

    private fun findSectionItemBlockRange(lines: List<String>, sectionHeader: String, itemName: String): Pair<Int, Int> {
        var inSection = false
        var sectionEnd = lines.size
        var matchStart = -1
        var matchLastBody = -1
        var matchCommented = false
        var matchIndent = -1
        val itemMappingRx = Regex("""^-\s*(?:\{|[A-Za-z0-9_.-]+\s*:)""")

        fun lineUncommentInfo(line: String): Triple<Boolean, Int, String> {
            val leadLen = line.takeWhile { it == ' ' || it == '\t' }.length
            val trimmed = line.drop(leadLen)
            if (!trimmed.startsWith("#")) return Triple(false, leadLen, trimmed)
            val afterHash = trimmed.removePrefix("#")
            val stripped = if (afterHash.startsWith(" ")) afterHash.substring(1) else afterHash
            val innerLead = stripped.takeWhile { it == ' ' || it == '\t' }.length
            val effIndent = if (leadLen > 0) leadLen + innerLead else innerLead
            return Triple(true, effIndent, stripped.drop(innerLead))
        }

        for (i in lines.indices) {
            val line = lines[i]
            val trimmed = line.trim()
            val isTopLevel = line.isNotEmpty() && line[0] != ' ' && line[0] != '\t' && !trimmed.startsWith("#") && trimmed.contains(":")
            if (isTopLevel) {
                if (trimmed.startsWith(sectionHeader)) {
                    inSection = true
                    continue
                } else if (inSection) {
                    sectionEnd = i
                    break
                }
            }
            if (!inSection) continue
            if (trimmed.isEmpty()) continue

            val (isCommented, effIndent, body) = lineUncommentInfo(line)
            val m = YAML_ITEM_NAME_REGEX.matchEntire(line)
            if (m != null) {
                val found = extractYamlScalarName(m.groupValues[2])
                if (matchStart >= 0) {
                    return matchStart to (matchLastBody + 1).coerceAtLeast(matchStart + 1)
                }
                if (found.equals(itemName, ignoreCase = true)) {
                    matchStart = i
                    matchLastBody = i
                    matchCommented = isCommented
                    matchIndent = effIndent
                    val afterDash = body.removePrefix("-").trim()
                    if (afterDash.startsWith("{") && afterDash.contains("}")) {
                        return matchStart to (matchStart + 1)
                    }
                }
                continue
            }

            if (matchStart >= 0) {
                val isOtherItemStart = body.startsWith("-") && !body.startsWith("---") &&
                    effIndent <= matchIndent && (!isCommented || itemMappingRx.containsMatchIn(body))
                if (isOtherItemStart) {
                    return matchStart to (matchLastBody + 1).coerceAtLeast(matchStart + 1)
                }
                if (!matchCommented) {
                    if (!isCommented) {
                        if (effIndent <= matchIndent) {
                            return matchStart to (matchLastBody + 1).coerceAtLeast(matchStart + 1)
                        }
                        // В YAML строки с отступом > matchIndent принадлежат блоку даже после пустых строк и комментариев
                        matchLastBody = i
                    }
                } else {
                    if (!isCommented) {
                        if (effIndent <= matchIndent) {
                            return matchStart to (matchLastBody + 1).coerceAtLeast(matchStart + 1)
                        }
                        matchLastBody = i
                    } else if (effIndent > matchIndent && isCommentedYamlItemBodyLine(line)) {
                        matchLastBody = i
                    } else if (effIndent <= matchIndent && !isCommentedYamlItemBodyLine(line)) {
                        return matchStart to (matchLastBody + 1).coerceAtLeast(matchStart + 1)
                    }
                }
            }
        }
        if (matchStart < 0) return -1 to -1
        return matchStart to (matchLastBody + 1).coerceAtLeast(matchStart + 1).coerceAtMost(sectionEnd)
    }

    private fun trimTrailingBlankLines(lines: List<String>, startIdx: Int, endExclusive: Int): Int {
        var cleanEnd = endExclusive
        while (cleanEnd > startIdx + 1 && lines[cleanEnd - 1].isBlank()) {
            cleanEnd--
        }
        return cleanEnd
    }

    /**
     * Вставляет или обновляет прокси в разделе «2. Прокси» (proxies:).
     * Если прокси с таким именем уже есть (вкл или закомментирован) — заменяет его блок на месте.
     */
    fun upsertProxyInProxiesYaml(proxiesYaml: String, proxyName: String, proxyBlockYaml: String): String {
        val normalized = proxiesYaml.replace("\r\n", "\n")
        val lines = normalized.split("\n").toMutableList()
        val blockLines = proxyBlockYaml.trimEnd().split("\n")

        val (matchStart, matchEnd) = findProxyBlockRange(lines, proxyName)
        if (matchStart >= 0) {
            val updated = ArrayList<String>(lines.size + blockLines.size)
            updated.addAll(lines.subList(0, matchStart))
            updated.addAll(blockLines)
            updated.addAll(lines.subList(matchEnd, lines.size))
            return updated.joinToString("\n")
        }

        var proxiesHeaderIdx = -1
        var proxiesEndIdx = lines.size
        var inProxies = false
        for (i in lines.indices) {
            val line = lines[i]
            val trimmed = line.trim()
            val isTopLevel = line.isNotEmpty() && line[0] != ' ' && line[0] != '\t' && !trimmed.startsWith("#") && trimmed.contains(":")
            if (isTopLevel) {
                if (trimmed.startsWith("proxies:")) {
                    inProxies = true
                    proxiesHeaderIdx = i
                } else if (inProxies) {
                    proxiesEndIdx = i
                    break
                }
            }
        }

        if (proxiesHeaderIdx < 0) {
            val prefix = if (normalized.isBlank()) "" else normalized.trimEnd() + "\n\n"
            return prefix + "proxies:\n" + blockLines.joinToString("\n") + "\n"
        }

        var insertAt = proxiesEndIdx
        while (insertAt > proxiesHeaderIdx + 1 && lines[insertAt - 1].isBlank()) {
            insertAt--
        }
        val updated = ArrayList<String>(lines.size + blockLines.size + 2)
        updated.addAll(lines.subList(0, insertAt))
        if (insertAt > proxiesHeaderIdx + 1 && lines[insertAt - 1].isNotBlank()) {
            updated.add("")
        }
        updated.addAll(blockLines)
        updated.addAll(lines.subList(insertAt, lines.size))
        return updated.joinToString("\n")
    }

    /**
     * Вставляет новую proxy-group (Proxy-<Имя>) в раздел «3. Группы и правила» перед rules:.
     * Если группа с таким именем уже существует — оставляет её как есть.
     */
    fun upsertProxyGroupInRulesYaml(rulesYaml: String, groupName: String, proxyName: String): String {
        val normalized = rulesYaml.replace("\r\n", "\n")
        val lines = normalized.split("\n").toMutableList()
        val groupLineRegex = Regex("""^\s*(?:#\s*)?-\s*name\s*:\s*["']?([^"'#]+?)["']?\s*(#.*)?$""")

        var inGroups = false
        var groupsHeaderIdx = -1
        var groupsEndIdx = -1
        var rulesHeaderIdx = -1

        for (i in lines.indices) {
            val line = lines[i]
            val trimmed = line.trim()
            val isTopLevel = line.isNotEmpty() && line[0] != ' ' && line[0] != '\t' && !trimmed.startsWith("#") && trimmed.contains(":")
            if (isTopLevel) {
                when {
                    trimmed.startsWith("proxy-groups:") -> {
                        inGroups = true
                        groupsHeaderIdx = i
                        continue
                    }
                    trimmed.startsWith("rules:") -> {
                        if (inGroups && groupsEndIdx < 0) groupsEndIdx = i
                        inGroups = false
                        rulesHeaderIdx = i
                        continue
                    }
                    else -> {
                        if (inGroups && groupsEndIdx < 0) groupsEndIdx = i
                        inGroups = false
                    }
                }
            }
            if (inGroups) {
                val m = groupLineRegex.find(line)
                if (m != null && m.groupValues[1].trim() == groupName) {
                    return normalized
                }
            }
        }

        val newGroupBlock = listOf(
            "  - name: ${yamlQuote(groupName)}",
            "    type: select",
            "    proxies:",
            "      - ${yamlQuote(proxyName)}"
        )

        if (groupsHeaderIdx >= 0) {
            var insertAt = if (groupsEndIdx >= 0) groupsEndIdx else lines.size
            while (insertAt > groupsHeaderIdx + 1 && lines[insertAt - 1].isBlank()) {
                insertAt--
            }
            val updated = ArrayList<String>(lines.size + newGroupBlock.size + 2)
            updated.addAll(lines.subList(0, insertAt))
            if (insertAt > groupsHeaderIdx + 1 && lines[insertAt - 1].isNotBlank()) {
                updated.add("")
            }
            updated.addAll(newGroupBlock)
            if (insertAt < lines.size && lines[insertAt].isNotBlank()) {
                updated.add("")
            }
            updated.addAll(lines.subList(insertAt, lines.size))
            return updated.joinToString("\n")
        }

        val insertAt = if (rulesHeaderIdx >= 0) rulesHeaderIdx else 0
        val updated = ArrayList<String>(lines.size + newGroupBlock.size + 3)
        updated.addAll(lines.subList(0, insertAt))
        updated.add("proxy-groups:")
        updated.addAll(newGroupBlock)
        updated.add("")
        updated.addAll(lines.subList(insertAt, lines.size))
        return updated.joinToString("\n")
    }

    private data class ParsedRuleLine(
        val prefixKey: String,
        val target: String,
        val leading: String,
        val quoteChar: String,
        val beforeTarget: String,
        val afterTarget: String,
        val inlineComment: String
    )

    private fun parseActiveRuleLine(line: String): ParsedRuleLine? {
        val trimmedStart = line.trimStart()
        if (trimmedStart.isEmpty() || trimmedStart.startsWith("#") || !trimmedStart.startsWith("-")) return null
        val dashIdx = line.indexOf('-')
        if (dashIdx < 0) return null
        val afterDash = line.substring(dashIdx + 1)
        val wsLen = afterDash.indexOfFirst { !it.isWhitespace() }.let { if (it < 0) afterDash.length else it }
        val leading = line.substring(0, dashIdx + 1 + wsLen)
        val rest = afterDash.substring(wsLen)
        if (rest.isEmpty()) return null

        // Отделяем inline-комментарий (вне кавычек)
        var inSingle = false
        var inDouble = false
        var commentIdx = -1
        for (i in rest.indices) {
            val ch = rest[i]
            if (ch == '\'' && !inDouble) inSingle = !inSingle
            else if (ch == '\"' && !inSingle) inDouble = !inDouble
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

        val ruleType = parts[0].trim().uppercase()
        val targetIdx = if (ruleType == "MATCH") {
            1
        } else {
            // Игнорируем модификаторы вроде no-resolve / src в хвосте
            var idx = parts.lastIndex
            while (idx > 1 && (parts[idx].trim().equals("no-resolve", ignoreCase = true) || parts[idx].trim().equals("src", ignoreCase = true))) {
                idx--
            }
            idx
        }
        if (targetIdx < 1 || targetIdx > parts.lastIndex) return null

        val target = parts[targetIdx].trim()
        if (target.isEmpty()) return null
        val beforeParts = parts.subList(0, targetIdx)
        val afterParts = if (targetIdx + 1 <= parts.lastIndex) parts.subList(targetIdx + 1, parts.size) else emptyList()
        val prefixKey = beforeParts.joinToString(",") { it.trim() }
        val beforeTarget = beforeParts.joinToString(",")
        val afterTarget = if (afterParts.isNotEmpty()) "," + afterParts.joinToString(",") else ""

        return ParsedRuleLine(
            prefixKey = prefixKey,
            target = target,
            leading = leading,
            quoteChar = quoteChar,
            beforeTarget = beforeTarget,
            afterTarget = afterTarget,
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

    fun countActiveRulesTargetingGroup(rulesYaml: String, groupName: String): Int {
        if (groupName.isBlank()) return 0
        val lines = rulesYaml.replace("\r\n", "\n").split('\n')
        val range = findRulesSectionRange(lines) ?: return 0
        var count = 0
        for (i in range) {
            val parsed = parseActiveRuleLine(lines[i]) ?: continue
            if (parsed.target.equals(groupName, ignoreCase = true)) count++
        }
        return count
    }

    fun redirectActiveRulesForGroup(
        rulesYaml: String,
        fromGroup: String,
        toTarget: String
    ): Pair<String, List<String>> {
        if (fromGroup.isBlank() || toTarget.isBlank() || fromGroup.equals(toTarget, ignoreCase = true)) {
            return rulesYaml to emptyList()
        }
        val lines = rulesYaml.replace("\r\n", "\n").split('\n').toMutableList()
        val range = findRulesSectionRange(lines) ?: return rulesYaml to emptyList()
        val redirectedPrefixes = ArrayList<String>()
        for (i in range) {
            val parsed = parseActiveRuleLine(lines[i]) ?: continue
            if (parsed.target.equals(fromGroup, ignoreCase = true)) {
                redirectedPrefixes.add(parsed.prefixKey)
                val newInner = "${parsed.beforeTarget},$toTarget${parsed.afterTarget}"
                lines[i] = "${parsed.leading}${parsed.quoteChar}$newInner${parsed.quoteChar}${parsed.inlineComment}"
            }
        }
        return lines.joinToString("\n") to redirectedPrefixes
    }

    fun countRestorableRules(rulesYaml: String, backup: RuleRedirectBackup): Int {
        if (backup.redirectedTo.isBlank()) return 0
        val prefixSet = HashSet<String>(backup.rulePrefixes)
        backup.extraGroupRules.values.forEach { prefixSet.addAll(it) }
        if (prefixSet.isEmpty()) return 0
        val lines = rulesYaml.replace("\r\n", "\n").split('\n')
        val range = findRulesSectionRange(lines) ?: return 0
        var count = 0
        for (i in range) {
            val parsed = parseActiveRuleLine(lines[i]) ?: continue
            if (parsed.target.equals(backup.redirectedTo, ignoreCase = true) && prefixSet.contains(parsed.prefixKey)) {
                count++
            }
        }
        return count
    }

    fun restoreRedirectedRulesForGroup(
        rulesYaml: String,
        backup: RuleRedirectBackup
    ): Pair<String, Int> {
        if (backup.redirectedTo.isBlank()) return rulesYaml to 0
        val prefixToOriginal = LinkedHashMap<String, String>()
        backup.rulePrefixes.forEach { prefixToOriginal[it] = backup.disabledGroup }
        backup.extraGroupRules.forEach { (grp, list) ->
            list.forEach { prefixToOriginal[it] = grp }
        }
        if (prefixToOriginal.isEmpty()) return rulesYaml to 0
        val lines = rulesYaml.replace("\r\n", "\n").split('\n').toMutableList()
        val range = findRulesSectionRange(lines) ?: return rulesYaml to 0
        var restored = 0
        for (i in range) {
            val parsed = parseActiveRuleLine(lines[i]) ?: continue
            val origTarget = prefixToOriginal[parsed.prefixKey] ?: continue
            if (parsed.target.equals(backup.redirectedTo, ignoreCase = true)) {
                val newInner = "${parsed.beforeTarget},$origTarget${parsed.afterTarget}"
                lines[i] = "${parsed.leading}${parsed.quoteChar}$newInner${parsed.quoteChar}${parsed.inlineComment}"
                restored++
            }
        }
        return lines.joinToString("\n") to restored
    }

    /**
     * Находит активные прокси из proxiesYaml, которые используются ИСКЛЮЧИТЕЛЬНО указанной группой
     * (не участвуют ни в одной другой активной группе и не указаны напрямую в активных правилах).
     */
    fun findExclusiveActiveMemberProxies(
        proxiesYaml: String,
        rulesYaml: String,
        groupName: String
    ): List<String> {
        val groups = extractProxyGroupsDetailed(rulesYaml)
        val proxies = extractProxiesFromYaml(proxiesYaml)
        val targetGroup = groups.firstOrNull { it.name.equals(groupName, ignoreCase = true) } ?: return emptyList()
        val activeProxyNames = proxies.filter { it.enabled }.map { it.name }
        if (activeProxyNames.isEmpty()) return emptyList()
        val builtins = setOf("DIRECT", "REJECT")
        val otherActiveGroups = groups.filter { it.enabled && !it.name.equals(groupName, ignoreCase = true) }
        return targetGroup.members
            .map { it.trim() }
            .filter { m -> m.isNotEmpty() && m.uppercase(Locale.US) !in builtins }
            .distinctBy { it.lowercase(Locale.US) }
            .mapNotNull { member -> activeProxyNames.firstOrNull { it.equals(member, ignoreCase = true) } }
            .filter { proxyName ->
                val usedInOtherGroup = otherActiveGroups.any { g ->
                    g.members.any { it.equals(proxyName, ignoreCase = true) }
                }
                val usedDirectlyInRules = countActiveRulesTargetingGroup(rulesYaml, proxyName) > 0
                !usedInOtherGroup && !usedDirectlyInRules
            }
    }

    /**
     * Находит группы, привязанные к конкретному прокси (Proxy-<name> или единственный несистемный участник).
     */
    fun findLinkedGroupsForProxy(rulesYaml: String, proxyName: String, onlyActive: Boolean = true): List<String> {
        val groups = extractProxyGroupsDetailed(rulesYaml)
        val builtins = setOf("DIRECT", "REJECT")
        return groups.filter { g ->
            (!onlyActive || g.enabled) && run {
                val nonBuiltin = g.members.filterNot { it.uppercase(Locale.US) in builtins }
                g.name.equals("Proxy-$proxyName", ignoreCase = true) ||
                    (nonBuiltin.size == 1 && nonBuiltin.first().equals(proxyName, ignoreCase = true))
            }
        }.map { it.name }
    }

    val SUPPORTED_RULE_TYPES: List<String> = listOf(
        "DOMAIN-SUFFIX",
        "DOMAIN",
        "DOMAIN-KEYWORD",
        "DOMAIN-REGEX",
        "PROCESS-NAME",
        "IP-CIDR",
        "IP-CIDR6",
        "GEOIP",
        "GEOSITE",
        "DST-PORT",
        "AND",
        "RULE-SET",
        "MATCH"
    )

    private val RULE_TRAILING_MODIFIERS = setOf("no-resolve", "src")

    private fun splitTopLevelCommas(raw: String): List<String> {
        val out = mutableListOf<String>()
        val sb = StringBuilder()
        var parenDepth = 0
        var inSingle = false
        var inDouble = false
        for (ch in raw) {
            when {
                ch == '\'' && !inDouble -> {
                    inSingle = !inSingle
                    sb.append(ch)
                }
                ch == '\"' && !inSingle -> {
                    inDouble = !inDouble
                    sb.append(ch)
                }
                ch == '(' && !inSingle && !inDouble -> {
                    parenDepth++
                    sb.append(ch)
                }
                ch == ')' && !inSingle && !inDouble -> {
                    if (parenDepth > 0) parenDepth--
                    sb.append(ch)
                }
                ch == ',' && parenDepth == 0 && !inSingle && !inDouble -> {
                    out.add(sb.toString())
                    sb.setLength(0)
                }
                else -> sb.append(ch)
            }
        }
        out.add(sb.toString())
        return out
    }

    private fun splitRuleBodyAndInlineComment(rest: String): Pair<String, String> {
        var inSingle = false
        var inDouble = false
        var commentIdx = -1
        for (i in rest.indices) {
            val ch = rest[i]
            if (ch == '\'' && !inDouble) inSingle = !inSingle
            else if (ch == '\"' && !inSingle) inDouble = !inDouble
            else if (ch == '#' && !inSingle && !inDouble && (i == 0 || rest[i - 1].isWhitespace())) {
                commentIdx = i
                break
            }
        }
        if (commentIdx < 0) return rest.trimEnd() to ""
        val before = rest.substring(0, commentIdx)
        val bodyRaw = before.trimEnd()
        val trailingWsLen = before.length - bodyRaw.length
        val inlineComment = rest.substring(commentIdx - trailingWsLen)
        return bodyRaw to inlineComment
    }

    /**
     * Парсит строку правила mihomo (активную или закомментированную '#'),
     * включая многозвенные цепочки прокси: - DOMAIN-SUFFIX,google.com,Proxy-1,Proxy-2,Proxy-3
     */
    fun parseRuleLineAny(line: String, lineIndex: Int): EditableRuleEntry? {
        val trimmedStart = line.trimStart()
        if (trimmedStart.isEmpty()) return null
        val enabled = !trimmedStart.startsWith("#")
        val afterComment = if (enabled) trimmedStart else trimmedStart.removePrefix("#").trimStart()
        if (!afterComment.startsWith("-")) return null
        val rest = afterComment.substring(1).trimStart()
        if (rest.isEmpty()) return null

        val (bodyRaw, inlineComment) = splitRuleBodyAndInlineComment(rest)
        if (bodyRaw.isEmpty()) return null

        val quoteChar = when {
            bodyRaw.length >= 2 && bodyRaw.startsWith("\"") && bodyRaw.endsWith("\"") -> "\""
            bodyRaw.length >= 2 && bodyRaw.startsWith("'") && bodyRaw.endsWith("'") -> "'"
            else -> ""
        }
        val inner = if (quoteChar.isNotEmpty()) bodyRaw.substring(1, bodyRaw.length - 1) else bodyRaw
        val parts = splitTopLevelCommas(inner)
        if (parts.size < 2) return null

        val ruleType = parts[0].trim().uppercase()
        if (ruleType.isEmpty() || !ruleType.all { it.isLetterOrDigit() || it == '-' }) return null
        if (ruleType != "MATCH" && parts.size < 3) return null

        val targetStartIdx = if (ruleType == "MATCH") 1 else 2
        var targetEndIdx = parts.lastIndex
        val modList = mutableListOf<String>()
        while (targetEndIdx > targetStartIdx && parts[targetEndIdx].trim().lowercase() in RULE_TRAILING_MODIFIERS) {
            modList.add(0, parts[targetEndIdx].trim())
            targetEndIdx--
        }

        val value = if (ruleType == "MATCH") "" else parts[1].trim()
        val targetHops = parts.subList(targetStartIdx, targetEndIdx + 1).map { it.trim() }.filter { it.isNotEmpty() }
        if (targetHops.isEmpty()) return null

        return EditableRuleEntry(
            lineIndex = lineIndex,
            enabled = enabled,
            ruleType = ruleType,
            value = value,
            target = targetHops.joinToString(","),
            modifiers = modList.joinToString(","),
            inlineComment = inlineComment,
            rawLine = line
        )
    }

    /**
     * Разбирает целевую часть правила с опциональным префиксом режима:
     * - "CHAIN,Proxy1,Proxy2" -> (CHAIN, [Proxy1, Proxy2])
     * - "PRIO,Proxy1,Proxy2" -> (PRIO, [Proxy1, Proxy2])
     * - "DEFAULT,Proxy1,Proxy2" или "Proxy1,Proxy2" -> (DEFAULT, [Proxy1, Proxy2])
     */
    fun parseTargetWithMode(rawTarget: String): Pair<RuleMultiHopMode, List<String>> {
        if (rawTarget.isBlank()) return RuleMultiHopMode.DEFAULT to emptyList()
        val tokens = rawTarget.split(',')
            .map { it.trim() }
            .filter { it.isNotEmpty() && it.lowercase(Locale.US) !in RULE_TRAILING_MODIFIERS }
        if (tokens.isEmpty()) return RuleMultiHopMode.DEFAULT to emptyList()
        val explicit = RuleMultiHopMode.fromTokenOrNull(tokens.first())
        val mode = explicit ?: RuleMultiHopMode.DEFAULT
        val rawHops = if (explicit != null) tokens.drop(1) else tokens
        val out = mutableListOf<String>()
        for (h in rawHops) {
            if (RuleMultiHopMode.isModeToken(h)) continue
            if (out.none { it.equals(h, ignoreCase = true) }) {
                out.add(h)
            }
        }
        return mode to out
    }

    fun hasExplicitModeToken(rawTarget: String): Boolean {
        val first = rawTarget.split(',')
            .map { it.trim() }
            .firstOrNull { it.isNotEmpty() && it.lowercase(Locale.US) !in RULE_TRAILING_MODIFIERS }
            ?: return false
        return RuleMultiHopMode.fromTokenOrNull(first) != null
    }

    fun formatTargetWithMode(hops: List<String>, mode: RuleMultiHopMode = RuleMultiHopMode.DEFAULT): String {
        val clean = mutableListOf<String>()
        for (raw in hops) {
            val h = raw.trim()
            if (h.isEmpty() || RuleMultiHopMode.isModeToken(h) || h.lowercase(Locale.US) in RULE_TRAILING_MODIFIERS) continue
            if (clean.none { it.equals(h, ignoreCase = true) }) clean.add(h)
        }
        if (clean.isEmpty()) return ""
        return if (clean.size >= 2 && (mode == RuleMultiHopMode.CHAIN || mode == RuleMultiHopMode.PRIO)) {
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
            RuleMultiHopMode.CHAIN -> false
            RuleMultiHopMode.PRIO -> true
            RuleMultiHopMode.DEFAULT -> globalPriorityMode
        }
        val sep = if (isPrio) " > " else " → "
        val prefix = when (mode) {
            RuleMultiHopMode.CHAIN -> "[Цепь] "
            RuleMultiHopMode.PRIO -> "[Приор.] "
            RuleMultiHopMode.DEFAULT -> ""
        }
        return prefix + hops.joinToString(sep)
    }

    /**
     * Возвращает ВСЕ правила из секции rules: (активные и закомментированные).
     */
    fun extractAllRules(rulesYaml: String): List<EditableRuleEntry> {
        val lines = rulesYaml.replace("\r\n", "\n").split('\n')
        val range = findRulesSectionRange(lines) ?: (0 until lines.size)
        val out = mutableListOf<EditableRuleEntry>()
        for (i in range) {
            val parsed = parseRuleLineAny(lines[i], i) ?: continue
            out.add(parsed)
        }
        return out
    }

    /**
     * Обновляет существующее правило (ruleType + value) на месте либо вставляет новое перед MATCH.
     */
    fun upsertPathRule(
        rulesYaml: String,
        ruleType: String,
        value: String,
        target: String,
        modifiers: String = "",
        enabled: Boolean = true
    ): Pair<String, Boolean> {
        val cleanType = ruleType.trim().uppercase(Locale.US).ifEmpty { "DOMAIN-SUFFIX" }
        val cleanVal = if (cleanType == "MATCH") "" else value.trim()
        val cleanTarget = target.trim().ifEmpty { "DIRECT" }
        val normalized = rulesYaml.replace("\r\n", "\n")
        val lines = normalized.split('\n').toMutableList()
        val range = findRulesSectionRange(lines) ?: (0 until lines.size)
        for (i in range) {
            val parsed = parseRuleLineAny(lines[i], i) ?: continue
            val sameType = parsed.ruleType.equals(cleanType, ignoreCase = true)
            val sameVal = if (cleanType == "MATCH") true else parsed.value.equals(cleanVal, ignoreCase = true)
            if (sameType && sameVal) {
                lines[i] = formatRuleLine(
                    enabled = enabled,
                    ruleType = cleanType,
                    value = cleanVal,
                    target = cleanTarget,
                    modifiers = modifiers.ifBlank { parsed.modifiers },
                    inlineComment = parsed.inlineComment
                )
                return lines.joinToString("\n") to true
            }
        }
        val autoMods = modifiers.ifBlank {
            if (cleanType in setOf("IP-CIDR", "IP-CIDR6", "GEOIP")) "no-resolve" else ""
        }
        val newLine = formatRuleLine(
            enabled = enabled,
            ruleType = cleanType,
            value = cleanVal,
            target = cleanTarget,
            modifiers = autoMods
        )
        val matchIdx = range.firstOrNull { idx ->
            val p = parseRuleLineAny(lines[idx], idx)
            p != null && p.ruleType == "MATCH"
        }
        val rulesRange = findRulesSectionRange(lines)
        if (rulesRange != null) {
            val insertAt = matchIdx ?: (rulesRange.last + 1).coerceAtMost(lines.size)
            lines.add(insertAt, newLine)
            return lines.joinToString("\n") to false
        }
        val prefix = if (normalized.isBlank()) "" else normalized.trimEnd() + "\n\n"
        return (prefix + "rules:\n$newLine\n  - MATCH,DIRECT\n") to false
    }

    /**
     * Возвращает ВСЕ правила (активные и закомментированные), обращающиеся к данному подключению
     * или к любой из его связанных прокси-групп (включая цепочки прокси).
     */
    fun extractRulesForConnection(
        rulesYaml: String,
        proxyName: String,
        linkedGroupNames: List<String>
    ): List<EditableRuleEntry> {
        val targetsLower = LinkedHashSet<String>()
        if (proxyName.isNotBlank()) targetsLower.add(proxyName.trim().lowercase())
        linkedGroupNames.forEach { g ->
            if (g.isNotBlank()) targetsLower.add(g.trim().lowercase())
        }
        if (targetsLower.isEmpty()) return emptyList()

        val lines = rulesYaml.replace("\r\n", "\n").split('\n')
        val range = findRulesSectionRange(lines) ?: return emptyList()
        val out = mutableListOf<EditableRuleEntry>()
        for (i in range) {
            val parsed = parseRuleLineAny(lines[i], i) ?: continue
            val hops = parseTargetWithMode(parsed.target).second.map { it.lowercase() }
            if (hops.any { it in targetsLower }) {
                out.add(parsed)
            }
        }
        return out
    }

    fun formatRuleLine(
        enabled: Boolean,
        ruleType: String,
        value: String,
        target: String,
        modifiers: String = "",
        inlineComment: String = ""
    ): String {
        val cleanType = ruleType.trim().uppercase().ifEmpty { "DOMAIN-SUFFIX" }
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
        val safeBody = if (body.contains(": ") || body.contains(" #") || body.endsWith(":")) yamlQuote(body) else body
        val prefix = if (enabled) "  - " else "  # - "
        return "$prefix$safeBody$inlineComment"
    }

    fun updateRuleLineAt(
        rulesYaml: String,
        lineIndex: Int,
        enabled: Boolean,
        ruleType: String,
        value: String,
        target: String,
        modifiers: String = "",
        inlineComment: String = ""
    ): String {
        val lines = rulesYaml.replace("\r\n", "\n").split('\n').toMutableList()
        if (lineIndex !in lines.indices) return rulesYaml
        lines[lineIndex] = formatRuleLine(
            enabled = enabled,
            ruleType = ruleType,
            value = value,
            target = target,
            modifiers = modifiers,
            inlineComment = inlineComment
        )
        return lines.joinToString("\n")
    }

    /**
     * Вставляет новое правило СТРОГО в следующую строку после afterLineIndex.
     * Если afterLineIndex < 0, вставляет в начало секции rules: (перед MATCH).
     */
    fun insertRuleLineAfter(
        rulesYaml: String,
        afterLineIndex: Int,
        ruleType: String,
        value: String,
        target: String,
        enabled: Boolean = true
    ): String {
        val normalized = rulesYaml.replace("\r\n", "\n")
        val lines = normalized.split('\n').toMutableList()
        val newLine = formatRuleLine(
            enabled = enabled,
            ruleType = ruleType,
            value = value,
            target = target
        )
        if (afterLineIndex in lines.indices) {
            lines.add(afterLineIndex + 1, newLine)
            return lines.joinToString("\n")
        }
        val range = findRulesSectionRange(lines)
        if (range != null) {
            val matchIdx = range.firstOrNull { idx ->
                val p = parseRuleLineAny(lines[idx], idx)
                p != null && p.ruleType == "MATCH"
            }
            val insertAt = matchIdx ?: (range.last + 1).coerceAtMost(lines.size)
            lines.add(insertAt, newLine)
            return lines.joinToString("\n")
        }
        val prefix = if (normalized.isBlank()) "" else normalized.trimEnd() + "\n\n"
        return prefix + "rules:\n$newLine\n"
    }

    fun deleteRuleLineAt(rulesYaml: String, lineIndex: Int): String {
        val lines = rulesYaml.replace("\r\n", "\n").split('\n').toMutableList()
        if (lineIndex !in lines.indices) return rulesYaml
        lines.removeAt(lineIndex)
        return lines.joinToString("\n")
    }

    private fun cloneProxyBlockWithDialer(
        uncommentedBlock: String,
        newName: String,
        dialerProxyName: String
    ): String {
        val lines = uncommentedBlock.replace("\r\n", "\n").split('\n').filter { it.isNotBlank() }
        if (lines.isEmpty()) return uncommentedBlock
        val firstTrimmed = lines.first().trim()
        if (lines.size == 1 && (firstTrimmed.startsWith("- {") || firstTrimmed.startsWith("-{"))) {
            var inline = firstTrimmed
            val inlineNameRegex = Regex("""(\bname\s*:\s*)(?:"[^"]*"|'[^']*'|[^,}]+)""")
            val inlineMatch = inlineNameRegex.find(inline)
            if (inlineMatch != null) {
                inline = inline.replaceRange(
                    inlineMatch.range,
                    "${inlineMatch.groupValues[1]}${yamlQuote(newName)}"
                )
            }
            inline = Regex(""",\s*dialer-proxy\s*:\s*(?:"[^"]*"|'[^']*'|[^,}]+)""", RegexOption.IGNORE_CASE)
                .replace(inline, "")
            val closeBrace = inline.lastIndexOf('}')
            return if (closeBrace > 0) {
                "  " + inline.substring(0, closeBrace).trimEnd() + ", dialer-proxy: ${yamlQuote(dialerProxyName)} }"
            } else {
                "  $inline"
            }
        }

        val out = mutableListOf<String>()
        var nameReplaced = false
        var fieldIndent = "    "
        val nameKeyRegex = Regex("""^(\s*-\s*name\s*:\s*)(.+)$""")
        val dialerKeyRegex = Regex("""^\s*dialer-proxy\s*:""", RegexOption.IGNORE_CASE)
        for ((idx, rawLine) in lines.withIndex()) {
            if (dialerKeyRegex.containsMatchIn(rawLine)) continue
            val nameMatch = if (!nameReplaced) nameKeyRegex.find(rawLine) else null
            if (nameMatch != null) {
                out.add("${nameMatch.groupValues[1]}${yamlQuote(newName)}")
                nameReplaced = true
            } else {
                if (idx > 0 && rawLine.trim().isNotEmpty() && !rawLine.trimStart().startsWith("#") && !rawLine.trimStart().startsWith("-")) {
                    val spaces = rawLine.takeWhile { it == ' ' }
                    if (spaces.length >= 2 && spaces.length < fieldIndent.length) {
                        fieldIndent = spaces
                    } else if (spaces.length >= 2 && idx == 1) {
                        fieldIndent = spaces
                    }
                }
                out.add(rawLine)
            }
        }
        out.add("${fieldIndent}dialer-proxy: ${yamlQuote(dialerProxyName)}")
        return out.joinToString("\n")
    }

    private fun resolvePrioProbeSpec(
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

    /**
     * Разворачивает многоузловые правила (- TYPE,VAL,Proxy-1,Proxy-2,Proxy-3)
     * только в памяти (runtimeYaml), не изменяя исходный config.yaml пользователя:
     * - priorityMode = false: нативные mihomo-цепочки через dialer-proxy;
     * - priorityMode = true: группы отказоустойчивого приоритета type: fallback
     *   (для DOMAIN / DOMAIN-SUFFIX проверяется сам целевой домен, а не только gstatic.com).
     */
    fun expandProxyChainsInRuntimeYaml(
        fullYaml: String,
        priorityMode: Boolean = false,
        byeDpiDisabled: Boolean = false
    ): ProxyChainExpandResult {
        val normalized = fullYaml.replace("\r\n", "\n")
        val lines = normalized.split('\n').toMutableList()
        val rulesRange = findRulesSectionRange(lines)
            ?: return ProxyChainExpandResult(yaml = normalized, expandedChainsCount = 0)

        val activeProxies = extractProxiesFromYaml(normalized).filter { it.enabled }
        val activeGroups = extractProxyGroupsDetailed(normalized).filter { it.enabled }
        val proxyByName = activeProxies.associateBy { it.name }
        val groupByName = activeGroups.associateBy { it.name }
        val builtins = setOf("DIRECT", "REJECT", "REJECT-DROP", "PASS")

        fun resolveConcreteProxy(hopName: String, visited: MutableSet<String> = HashSet()): ProxyYamlEntry? {
            if (hopName in proxyByName) return proxyByName[hopName]
            if (!visited.add(hopName)) return null
            val grp = groupByName[hopName] ?: return null
            for (member in grp.members) {
                if (member.uppercase() in builtins) continue
                val resolved = resolveConcreteProxy(member, visited)
                if (resolved != null) return resolved
            }
            return null
        }

        val generatedBlocks = LinkedHashMap<String, String>() // lowerName -> block
        val generatedGroupBlocks = mutableListOf<String>()
        val chainTargetByKey = LinkedHashMap<String, String>()
        val usedNamesLower = HashSet<String>().apply {
            proxyByName.keys.forEach { add(it.lowercase()) }
            groupByName.keys.forEach { add(it.lowercase()) }
        }
        fun allocUniqueName(baseName: String): String {
            var candidate = baseName
            var suffix = 2
            while (candidate.lowercase() in usedNamesLower) {
                candidate = "$baseName #$suffix"
                suffix++
            }
            usedNamesLower.add(candidate.lowercase())
            return candidate
        }
        val validNamesLower = HashSet<String>().apply {
            builtins.forEach { add(it.lowercase()) }
            add("compatible")
            proxyByName.keys.forEach { add(it.lowercase()) }
            groupByName.keys.forEach { add(it.lowercase()) }
        }
        val warnings = mutableListOf<String>()
        var chainCounter = 0
        var prioGroupCounter = 0
        var strippedModeOnly = false

        for (i in rulesRange) {
            val line = lines[i]
            val parsed = parseRuleLineAny(line, i) ?: continue
            if (!parsed.enabled) continue
            val explicitMode = hasExplicitModeToken(parsed.target)
            val (ruleMode, rawHops) = parseTargetWithMode(parsed.target)
            if (rawHops.isEmpty()) continue
            val missingHops = rawHops.filter { it.lowercase() !in validNamesLower }
            var hops = rawHops.filter { it.lowercase() in validNamesLower }
            if (missingHops.isNotEmpty()) {
                warnings.add("Стр. ${i + 1}: неизвестный узел «${missingHops.joinToString(", ")}» заменён на DIRECT/пропущен")
            }
            if (hops.isEmpty()) {
                lines[i] = formatRuleLine(
                    enabled = true,
                    ruleType = parsed.ruleType,
                    value = parsed.value,
                    target = "DIRECT",
                    modifiers = parsed.modifiers,
                    inlineComment = parsed.inlineComment
                )
                strippedModeOnly = true
                continue
            }

            val effectivePriority = when (ruleMode) {
                RuleMultiHopMode.CHAIN -> false
                RuleMultiHopMode.PRIO -> true
                RuleMultiHopMode.DEFAULT -> priorityMode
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
                if (explicitMode || missingHops.isNotEmpty() || skippedDisabledByeDpi) {
                    lines[i] = formatRuleLine(
                        enabled = true,
                        ruleType = parsed.ruleType,
                        value = parsed.value,
                        target = hops.first(),
                        modifiers = parsed.modifiers,
                        inlineComment = parsed.inlineComment
                    )
                    strippedModeOnly = true
                }
                continue
            }

            val firstHopLower = hops.first().lowercase(Locale.US)
            val firstHopIsLocal = firstHopLower == "direct" || firstHopLower == "byedpi" || firstHopLower == "zapret"
            val domainProbe = if (effectivePriority) {
                resolvePrioProbeSpec(parsed.ruleType, parsed.value, firstHopIsLocal)
            } else {
                null
            }
            val chainKey = if (effectivePriority) {
                val domainPart = domainProbe?.first.orEmpty()
                "prio:$domainPart:" + hops.joinToString("->") { it.lowercase() }
            } else {
                "chain:" + hops.joinToString("->") { it.lowercase() }
            }
            val finalTarget = chainTargetByKey[chainKey] ?: run {
                if (effectivePriority) {
                    chainCounter++
                    prioGroupCounter++
                    val domainSuffix = if (domainProbe != null) " (${domainProbe.first})" else ""
                    val baseGroupName = "Приоритет · " + hops.joinToString(" | ") + domainSuffix
                    val synthGroupName = allocUniqueName(baseGroupName)
                    val proxiesListYaml = hops.joinToString("\n") { "      - ${yamlQuote(it)}" }
                    val checkUrl = domainProbe?.second ?: "https://www.gstatic.com/generate_204"
                    val expectedStatus = domainProbe?.third ?: "204"
                    val intervalSec = if (domainProbe != null) 20 else 15
                    val lazyFlag = prioGroupCounter > 30
                    val groupBlock = buildString {
                        append("  - name: ${yamlQuote(synthGroupName)}\n")
                        append("    type: fallback\n")
                        append("    url: $checkUrl\n")
                        append("    expected-status: $expectedStatus\n")
                        append("    interval: $intervalSec\n")
                        append("    timeout: 2000\n")
                        append("    max-failed-times: 1\n")
                        append("    lazy: $lazyFlag\n")
                        append("    proxies:\n")
                        append(proxiesListYaml)
                    }
                    generatedGroupBlocks.add(groupBlock)
                    chainTargetByKey[chainKey] = synthGroupName
                    synthGroupName
                } else {
                    val firstHop = hops.first()
                    chainCounter++
                    var prevDialer = firstHop
                    var chainValid = true
                    for (hopIdx in 1 until hops.size) {
                        val hopName = hops[hopIdx]
                        if (prevDialer.equals("DIRECT", ignoreCase = true)) {
                            prevDialer = hopName
                            continue
                        }
                        val prefixHops = hops.take(hopIdx + 1).dropWhile { it.equals("DIRECT", ignoreCase = true) }
                        val prefixKey = "chain:" + prefixHops.joinToString("->") { it.lowercase() }
                        val existingPrefix = chainTargetByKey[prefixKey]
                        if (existingPrefix != null) {
                            prevDialer = existingPrefix
                            continue
                        }
                        val concrete = resolveConcreteProxy(hopName)
                        if (concrete == null) {
                            warnings.add("Цепочка (стр. ${i + 1}): узел «$hopName» не раскрывается в конкретный прокси — использован ближайший рабочий узел")
                            chainValid = false
                            break
                        }
                        if (concrete.server == "127.0.0.1" || concrete.server.equals("localhost", ignoreCase = true)) {
                            warnings.add("Узел #${hopIdx + 1} «$hopName» локальный (127.0.0.1) — локальные ByeDPI/WDTT работают только первым звеном цепочки")
                        }
                        val baseChainName = "Цепочка · " + prefixHops.joinToString(" » ")
                        val syntheticName = allocUniqueName(baseChainName)
                        val cloned = cloneProxyBlockWithDialer(
                            uncommentedBlock = concrete.uncommentedBlock,
                            newName = syntheticName,
                            dialerProxyName = prevDialer
                        )
                        generatedBlocks[syntheticName.lowercase()] = cloned
                        chainTargetByKey[prefixKey] = syntheticName
                        prevDialer = syntheticName
                    }
                    val resolved = when {
                        chainValid -> prevDialer
                        prevDialer.lowercase() in usedNamesLower || prevDialer.uppercase() in builtins -> prevDialer
                        else -> "DIRECT"
                    }
                    chainTargetByKey[chainKey] = resolved
                    resolved
                }
            }

            lines[i] = formatRuleLine(
                enabled = true,
                ruleType = parsed.ruleType,
                value = parsed.value,
                target = finalTarget,
                modifiers = parsed.modifiers,
                inlineComment = parsed.inlineComment
            )
        }

        if (generatedBlocks.isEmpty() && generatedGroupBlocks.isEmpty() && !strippedModeOnly) {
            return ProxyChainExpandResult(yaml = normalized, expandedChainsCount = 0, warnings = warnings.distinct())
        }

        var updatedYaml = lines.joinToString("\n")
        for ((idx, block) in generatedBlocks.values.withIndex()) {
            val synthName = extractFirstNameFromYamlBlock(block).ifEmpty { "__mw_chain_gen_$idx" }
            updatedYaml = upsertProxyInProxiesYaml(updatedYaml, synthName, block)
        }
        if (generatedGroupBlocks.isNotEmpty()) {
            updatedYaml = appendProxyGroupBlocksToYaml(updatedYaml, generatedGroupBlocks)
        }

        return ProxyChainExpandResult(
            yaml = updatedYaml,
            expandedChainsCount = chainCounter,
            warnings = warnings.distinct(),
            errorMessage = null
        )
    }

    /**
     * Заменяет все ссылки на удалённые/неизвестные прокси и прокси-группы (в proxy-groups и rules)
     * на DIRECT, чтобы mihomo гарантированно запускался в любом режиме маршрутизации.
     */
    fun sanitizeUnknownTargetsToDirect(
        fullYaml: String,
        stripUnexpandedModePrefixes: Boolean = false
    ): Pair<String, List<String>> {
        val norm = fullYaml.replace("\r\n", "\n")
        val lines = norm.split('\n')
        val builtinsLower = setOf("direct", "reject", "reject-drop", "pass", "compatible")
        val knownNamesLower = HashSet<String>(builtinsLower)
        extractProxiesFromYaml(norm).filter { it.enabled }.forEach { knownNamesLower.add(it.name.lowercase()) }
        extractProxyGroupsDetailed(norm).filter { it.enabled }.forEach { knownNamesLower.add(it.name.lowercase()) }

        val replaced = LinkedHashSet<String>()
        val outLines = ArrayList<String>(lines.size)
        var sec = ""
        var i = 0
        while (i < lines.size) {
            val raw = lines[i]
            val t = raw.trim()
            if (raw.isNotEmpty() && raw[0] != ' ' && raw[0] != '\t' && !t.startsWith("#") && t.contains(":")) {
                sec = t.substringBefore(":").trim().lowercase()
                outLines.add(raw)
                i++
                continue
            }

            if (sec == "proxy-groups" && !t.startsWith("#")) {
                val inlineMatch = Regex("""(proxies\s*:\s*\[)([^\]]*)(\])""").find(raw)
                if (inlineMatch != null) {
                    val items = inlineMatch.groupValues[2].split(",").map { it.trim() }.filter { it.isNotEmpty() }
                    val kept = mutableListOf<String>()
                    var changed = false
                    for (item in items) {
                        val clean = item.removeSurrounding("\"").removeSurrounding("'").trim()
                        if (clean.lowercase() in knownNamesLower) {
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
                            if (clean.isEmpty() || clean.lowercase() in knownNamesLower) {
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
                val parsed = parseRuleLineAny(raw, i)
                if (parsed != null && parsed.enabled && parsed.ruleType.uppercase() != "SUB-RULE") {
                    val hasModePrefix = hasExplicitModeToken(parsed.target)
                    val (rMode, hops) = parseTargetWithMode(parsed.target)
                    if (hops.isNotEmpty()) {
                        val missing = hops.filter { it.lowercase() !in knownNamesLower }
                        val needsStrip = stripUnexpandedModePrefixes && (hasModePrefix || hops.size > 1)
                        if (missing.isNotEmpty() || needsStrip) {
                            missing.forEach { replaced.add(it) }
                            val validHops = hops.filter { it.lowercase() in knownNamesLower }
                            val newTarget = when {
                                validHops.isEmpty() -> "DIRECT"
                                stripUnexpandedModePrefixes -> validHops.first()
                                validHops.size == 1 -> validHops.first()
                                else -> {
                                    val prefix = when (rMode) {
                                        RuleMultiHopMode.PRIO -> "PRIO,"
                                        RuleMultiHopMode.CHAIN -> "CHAIN,"
                                        RuleMultiHopMode.DEFAULT -> ""
                                    }
                                    prefix + validHops.joinToString(",")
                                }
                            }
                            outLines.add(
                                formatRuleLine(
                                    enabled = true,
                                    ruleType = parsed.ruleType,
                                    value = parsed.value,
                                    target = newTarget,
                                    modifiers = parsed.modifiers,
                                    inlineComment = parsed.inlineComment
                                )
                            )
                            i++
                            continue
                        }
                    } else if (hasModePrefix) {
                        outLines.add(
                            formatRuleLine(
                                enabled = true,
                                ruleType = parsed.ruleType,
                                value = parsed.value,
                                target = "DIRECT",
                                modifiers = parsed.modifiers,
                                inlineComment = parsed.inlineComment
                            )
                        )
                        i++
                        continue
                    }
                }
            }

            outLines.add(raw)
            i++
        }
        return outLines.joinToString("\n") to replaced.toList()
    }

    data class AndroidConfigSectionCounts(
        val rules: Int,
        val proxies: Int,
        val proxyGroups: Int,
        val fakeIpFilter: Int
    )

    fun countConfigSections(fullYaml: String): AndroidConfigSectionCounts {
        val lines = fullYaml.replace("\r\n", "\n").split('\n')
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
                sec = t.substringBefore(":").trim().lowercase()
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
            } else if (sec == "proxy-groups" && t.startsWith("-") && indent <= 2) {
                proxyGroups++
            } else if (sec == "rules" && t.startsWith("-")) {
                rules++
            }
        }
        return AndroidConfigSectionCounts(rules = rules, proxies = proxies, proxyGroups = proxyGroups, fakeIpFilter = fakeIpFilter)
    }

    fun clearConfigSections(
        fullYaml: String,
        clearRules: Boolean,
        clearProxies: Boolean,
        clearProxyGroups: Boolean,
        clearFakeIpFilter: Boolean
    ): String {
        var result = fullYaml.replace("\r\n", "\n")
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
        return result.trimEnd() + "\n"
    }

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
            return defaultYaml.replace("\r\n", "\n").trimEnd() + "\n"
        }
        val curNorm = currentYaml.replace("\r\n", "\n")
        val defNorm = defaultYaml.replace("\r\n", "\n")
        val curFakeIp = extractFakeIpFilterSection(curNorm)
        val defFakeIp = extractFakeIpFilterSection(defNorm)

        var result = if (restoreBase) {
            val curProxies = extractTopLevelSectionRaw(curNorm, "proxies")
            val curGroups = extractTopLevelSectionRaw(curNorm, "proxy-groups")
            val curRules = extractTopLevelSectionRaw(curNorm, "rules")
            var merged = defNorm
            if (!restoreFakeIpFilter && curFakeIp.isNotEmpty()) {
                merged = replaceFakeIpFilterSection(merged, curFakeIp)
            }
            if (!restoreProxies && curProxies.isNotEmpty()) {
                merged = replaceTopLevelSectionRaw(merged, "proxies", curProxies)
            }
            if (!restoreProxyGroups && curGroups.isNotEmpty()) {
                merged = replaceTopLevelSectionRaw(merged, "proxy-groups", curGroups)
            }
            if (!restoreRules && curRules.isNotEmpty()) {
                merged = replaceTopLevelSectionRaw(merged, "rules", curRules)
            }
            merged
        } else {
            curNorm
        }

        if (!restoreBase && restoreFakeIpFilter && defFakeIp.isNotEmpty()) {
            result = replaceFakeIpFilterSection(result, defFakeIp)
        }
        if (!restoreBase && restoreProxies) {
            val defProxies = extractTopLevelSectionRaw(defNorm, "proxies").ifEmpty { listOf("proxies: []") }
            result = replaceTopLevelSectionRaw(result, "proxies", defProxies)
        }
        if (!restoreBase && restoreProxyGroups) {
            val defGroups = extractTopLevelSectionRaw(defNorm, "proxy-groups").ifEmpty { listOf("proxy-groups: []") }
            result = replaceTopLevelSectionRaw(result, "proxy-groups", defGroups)
        }
        if (!restoreBase && restoreRules) {
            val defRules = extractTopLevelSectionRaw(defNorm, "rules").ifEmpty { listOf("rules:", "  - MATCH,DIRECT") }
            result = replaceTopLevelSectionRaw(result, "rules", defRules)
        }
        return result.trimEnd() + "\n"
    }

    private fun extractTopLevelSectionRaw(yaml: String, sectionKey: String): List<String> {
        val lines = yaml.replace("\r\n", "\n").split('\n')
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
        val lines = yaml.replace("\r\n", "\n").split('\n').toMutableList()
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
        val insertBeforeKeys = when (sectionKey.lowercase()) {
            "proxies" -> setOf("proxy-groups", "rules")
            "proxy-groups" -> setOf("rules")
            else -> emptySet()
        }
        val insertIdx = if (insertBeforeKeys.isEmpty()) -1 else lines.indexOfFirst { l ->
            val t = l.trim()
            l.isNotEmpty() && l[0] != ' ' && l[0] != '\t' && !t.startsWith("#") && t.contains(":") &&
                t.substringBefore(":").trim().lowercase() in insertBeforeKeys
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
        val lines = yaml.replace("\r\n", "\n").split('\n')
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
        val lines = yaml.replace("\r\n", "\n").split('\n').toMutableList()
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

    private fun appendProxyGroupBlocksToYaml(fullYaml: String, groupBlocks: List<String>): String {
        val lines = fullYaml.replace("\r\n", "\n").split('\n').toMutableList()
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
        if (rulesIdx >= 0) {
            lines.addAll(rulesIdx, section)
        } else {
            lines.addAll(section)
        }
        return lines.joinToString("\n")
    }

    /**
     * Подсчёт активных строк правил в блоке локальных переопределений профиля.
     */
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
        val kind = parts[0].uppercase(java.util.Locale.US)
        if (kind == "MATCH") return "MATCH"
        if (parts.size < 2 || parts[1].isEmpty()) return null
        return "$kind::${parts[1].lowercase(java.util.Locale.US)}"
    }

    /**
     * Применяет локальные правила профиля поверх единого базового YAML только в памяти (runtime):
     * правила профиля вставляются в САМОЕ НАЧАЛО секции rules:, а дублирующиеся глобальные правила
     * с тем же типом и адресом (например DOMAIN-SUFFIX,example.com) автоматически подавляются.
     */
    fun mergeProfileOverrideRules(baseYaml: String, overrideRulesYaml: String): Pair<String, Int> {
        if (overrideRulesYaml.isBlank()) return baseYaml to 0
        val overrideEntries = overrideRulesYaml.replace("\r\n", "\n").lines()
            .map { it.trim() }
            .filter { l -> l.isNotEmpty() && !l.startsWith("#") && !l.equals("rules:", ignoreCase = true) }
            .map { l ->
                val noDash = l.removePrefix("-").trim()
                "  - $noDash"
            }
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

    private data class ProfileProxyOverrideSpec(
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

    private fun parseProfileProxyOverrideSpecs(overrideProxiesYaml: String): List<ProfileProxyOverrideSpec> {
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
        val out = mutableListOf<ProfileProxyOverrideSpec>()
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
                    val kl = k.lowercase(java.util.Locale.US)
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
                    val kl = k.lowercase(java.util.Locale.US)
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
                out.add(ProfileProxyOverrideSpec(name = name, fields = fields))
            }
        }
        return out
    }

    /**
     * Подсчёт блоков переопределения прокси в профиле.
     */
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
        spec: ProfileProxyOverrideSpec
    ): List<String> {
        if (itemLines.isEmpty()) return itemLines
        val firstLine = itemLines.first()
        val firstTrim = firstLine.trim()
        val itemLeadSpaces = firstLine.takeWhile { it == ' ' || it == '\t' }.length
        val itemIndent = " ".repeat(itemLeadSpaces)
        val fieldIndent = " ".repeat(itemLeadSpaces + 2)

        // Если прокси записан в одну строку flow-форматом (- {name: ..., server: ...}), аккуратно разворачиваем в block-формат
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
            val keyLower = if (cIdx > 0) body.substring(0, cIdx).trim().lowercase(java.util.Locale.US) else ""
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

    /**
     * Применяет локальные переопределения параметров прокси профиля поверх единого базового YAML только в рантайме:
     * - если прокси с таким именем есть в proxies:, заменяет/добавляет указанные поля (server, port, sni, reality-opts и т.п.);
     * - если такого имени нет, но в блоке заданы type и server, добавляет прокси только для этого устройства.
     */
    fun mergeProfileProxyOverrides(baseYaml: String, overrideProxiesYaml: String): Pair<String, Int> {
        val specs = parseProfileProxyOverrideSpecs(overrideProxiesYaml)
        if (specs.isEmpty()) return baseYaml to 0
        val specByName = linkedMapOf<String, ProfileProxyOverrideSpec>()
        for (s in specs) {
            specByName[s.name.lowercase(java.util.Locale.US)] = s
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

        fun formatStandaloneSpec(spec: ProfileProxyOverrideSpec): List<String> {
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

        // Парсим элементы внутри секции proxies:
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
            val key = pName.lowercase(java.util.Locale.US)
            val spec = if (key.isNotEmpty()) specByName[key] else null
            if (spec != null) {
                out.addAll(applyProxyOverrideToItemLines(itemLines, spec))
                matchedKeys.add(key)
                appliedCount++
            } else {
                out.addAll(itemLines)
            }
        }

        // Добавляем автономные прокси устройства (если указаны type + server и такого имени ещё не было)
        for (spec in specs) {
            val key = spec.name.lowercase(java.util.Locale.US)
            if (key !in matchedKeys && spec.fields.containsKey("type") && spec.fields.containsKey("server")) {
                out.addAll(formatStandaloneSpec(spec))
                appliedCount++
            }
        }

        for (k in proxiesEndIdx until lines.size) out.add(lines[k])
        return out.joinToString("\n") to appliedCount
    }


    /**
     * Надёжный парсер URI без java.net.URI (не падает на кириллице, пробелах, скобках и не портит '+' в Base64-ключах).
     */
    private fun splitStandardUri(raw: String, defaultPort: Int): SplitUri {
        val scheme = raw.substringBefore("://", "").lowercase()
        val afterScheme = raw.substringAfter("://")
        val hashIdx = afterScheme.indexOf('#')
        val fragmentRaw = if (hashIdx >= 0) afterScheme.substring(hashIdx + 1) else ""
        val beforeHash = if (hashIdx >= 0) afterScheme.substring(0, hashIdx) else afterScheme

        val qIdx = beforeHash.indexOf('?')
        val queryRaw = if (qIdx >= 0) beforeHash.substring(qIdx + 1) else ""
        val authorityAndPath = if (qIdx >= 0) beforeHash.substring(0, qIdx) else beforeHash

        val slashIdx = authorityAndPath.indexOf('/')
        val authority = if (slashIdx >= 0) authorityAndPath.substring(0, slashIdx) else authorityAndPath
        val path = if (slashIdx >= 0) authorityAndPath.substring(slashIdx) else ""

        val atIdx = authority.lastIndexOf('@')
        val userInfoRaw = if (atIdx >= 0) authority.substring(0, atIdx) else ""
        val hostPortRaw = if (atIdx >= 0) authority.substring(atIdx + 1) else authority

        val (host, port) = splitHostPort(hostPortRaw, defaultPort)
        return SplitUri(
            scheme = scheme,
            userInfo = decodeUrl(userInfoRaw),
            host = stripBrackets(host),
            port = port,
            path = decodeUrl(path),
            query = parseQuery(queryRaw),
            fragment = decodeUrl(fragmentRaw)
        )
    }

    private fun parseQuery(rawQuery: String?): Map<String, String> {
        if (rawQuery.isNullOrBlank()) return emptyMap()
        val out = LinkedHashMap<String, String>()
        rawQuery.split('&').forEach { pair ->
            if (pair.isBlank()) return@forEach
            val eq = pair.indexOf('=')
            if (eq > 0) {
                val rawKey = decodeUrl(pair.substring(0, eq)).trim().lowercase()
                val normKey = rawKey.replace("_", "").replace("-", "")
                val v = decodeUrl(pair.substring(eq + 1)).trim()
                out[rawKey] = v
                out[normKey] = v
            }
        }
        return out
    }

    private fun isTruthy(v: String?): Boolean {
        if (v == null) return false
        return v == "1" || v.equals("true", ignoreCase = true) || v.equals("yes", ignoreCase = true)
    }

    private fun splitHostPort(hp: String, defaultPort: Int): Pair<String, Int> {
        val clean = hp.trim().trimEnd('/')
        if (clean.startsWith("[")) {
            val end = clean.indexOf(']')
            if (end > 0) {
                val host = clean.substring(1, end)
                val portStr = clean.substring(end + 1).removePrefix(":")
                return host to (portStr.toIntOrNull() ?: defaultPort)
            }
        }
        val colon = clean.lastIndexOf(':')
        return if (colon > 0) {
            clean.substring(0, colon) to (clean.substring(colon + 1).toIntOrNull() ?: defaultPort)
        } else {
            clean to defaultPort
        }
    }

    private fun stripBrackets(host: String): String =
        host.removePrefix("[").removeSuffix("]")

    /**
     * Декодирует %XX в URI, СОХРАНЯЯ символ '+' (чтобы Base64-ключи private_key / peer_public_key не повреждались).
     */
    private fun decodeUrl(s: String): String =
        runCatching { URLDecoder.decode(s.replace("+", "%2B"), "UTF-8") }.getOrElse { s }

    private fun decodeBase64String(input: String): String {
        val clean = input.trim().replace('-', '+').replace('_', '/')
        val padded = when (clean.length % 4) {
            2 -> clean + "=="
            3 -> clean + "="
            else -> clean
        }
        return String(Base64.decode(padded, Base64.DEFAULT), Charsets.UTF_8)
    }

    private fun yamlQuote(value: String): String {
        val escaped = value.replace("\\", "\\\\").replace("\"", "\\\"")
        return "\"$escaped\""
    }

    data class MatchedTopologyRule(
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
        yamlOrRules: String,
        targetValue: String,
        isProcess: Boolean,
        observedRules: List<String> = emptyList()
    ): List<MatchedTopologyRule> {
        val cleanVal = targetValue.trim()
        if (cleanVal.isEmpty()) return emptyList()
        val hostNorm = cleanVal.lowercase(Locale.US).removeSuffix(".")
        val ipv4Regex = Regex("^\\d{1,3}(\\.\\d{1,3}){3}$")
        val isIpv4 = !isProcess && ipv4Regex.matches(hostNorm)
        val isIpv6 = !isProcess && !isIpv4 && hostNorm.contains(":")

        val observedParsed = observedRules.mapNotNull { parseObservedRuleToken(it) }
        val lines = yamlOrRules.replace("\r\n", "\n").lines()
        val hasRulesHeader = lines.any { line ->
            val t = line.trim()
            line.isNotEmpty() && line[0] != ' ' && line[0] != '\t' && !t.startsWith("#") && t.startsWith("rules:")
        }
        val trailingModSet = setOf("no-resolve", "src")

        var inRules = !hasRulesHeader
        val byObserved = mutableListOf<MatchedTopologyRule>()
        val byStatic = mutableListOf<MatchedTopologyRule>()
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
                    MatchedTopologyRule(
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
                    MatchedTopologyRule(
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
        rulesYaml: String,
        ruleType: String,
        ruleValue: String,
        expectedCurrentTarget: String,
        newProxyTarget: String
    ): TopologyRerouteResult {
        val cleanProxy = newProxyTarget.trim()
        val wantType = ruleType.trim().uppercase(Locale.US)
        val wantValNorm = ruleValue.trim().lowercase(Locale.US).removeSuffix(".")
        if (cleanProxy.isEmpty() || wantType.isEmpty() || wantValNorm.isEmpty()) {
            return TopologyRerouteResult(rulesYaml, false, false, wantType, ruleValue, cleanProxy, "")
        }

        val normalized = rulesYaml.replace("\r\n", "\n")
        val lines = normalized.lines().toMutableList()
        val hasRulesHeader = lines.any { line ->
            val t = line.trim()
            line.isNotEmpty() && line[0] != ' ' && line[0] != '\t' && !t.startsWith("#") && t.startsWith("rules:")
        }
        val trailingModSet = setOf("no-resolve", "src")
        var inRules = !hasRulesHeader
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
            return TopologyRerouteResult(rulesYaml, false, false, wantType, ruleValue, cleanProxy, "Правило $wantType,$ruleValue не найдено")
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
            return TopologyRerouteResult(
                rulesYaml = rulesYaml,
                changed = false,
                modifiedExisting = true,
                ruleType = wantType,
                ruleValue = ruleValue,
                targetProxy = cleanProxy,
                summary = "Уже настроено: $wantType,$ruleValue → $cleanProxy"
            )
        }
        lines[idx] = updatedLine
        return TopologyRerouteResult(
            rulesYaml = lines.joinToString("\n"),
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
     * 1) Если уже есть активное конкретное правило, затрагивающее ТОЛЬКО этот адрес/процесс — меняет в нём прокси.
     * 2) Иначе добавляет новое правило (PROCESS-NAME / IP-CIDR / IP-CIDR6 / DOMAIN-SUFFIX / DOMAIN-KEYWORD)
     *    в следующую строку сразу после последнего активного правила (кроме MATCH) для выбранного прокси/группы.
     */
    fun applyTopologyRerouteRule(
        rulesYaml: String,
        targetValue: String,
        isProcess: Boolean,
        newProxyTarget: String
    ): TopologyRerouteResult {
        val cleanProxy = newProxyTarget.trim()
        val cleanVal = targetValue.trim()
        if (cleanProxy.isEmpty() || cleanVal.isEmpty()) {
            return TopologyRerouteResult(rulesYaml, false, false, "", cleanVal, cleanProxy, "")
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

        val normalized = rulesYaml.replace("\r\n", "\n")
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

            val isUdp443RejectGuard = rType == "AND" && run {
                val upperBody = rawRule.uppercase(Locale.US).replace(" ", "")
                val tUpper = targets.firstOrNull().orEmpty().uppercase(Locale.US)
                (tUpper == "REJECT" || tUpper == "REJECT-DROP") &&
                    upperBody.contains("(NETWORK,UDP)") &&
                    upperBody.contains("(DST-PORT,443)")
            }

            if (firstBlockingIdx < 0 && !isExactSingleTarget && !isSameTarget) {
                val couldIntercept = when {
                    isUdp443RejectGuard -> false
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
                return TopologyRerouteResult(
                    rulesYaml = rulesYaml,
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
            return TopologyRerouteResult(
                rulesYaml = lines.joinToString("\n"),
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

        return TopologyRerouteResult(
            rulesYaml = lines.joinToString("\n"),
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
     * Geo-совместимое умное обновление правила для домена (Android):
     * - если в rules выше стоит односервисное GEOSITE-правило (например GEOSITE,youtube,ProxyA),
     *   обновляет именно его на newProxyTarget (чтобы весь сервис + CDN не расщеплялись),
     *   либо пропускает, если GEOSITE уже указывает на newProxyTarget (без дублирования DOMAIN-SUFFIX);
     * - иначе делегирует в applyTopologyRerouteRule (размещая DOMAIN-SUFFIX выше широких GEOSITE/GEOIP/RULE-SET).
     */
    fun applySmartRuleForDomain(
        rulesYaml: String,
        domain: String,
        newProxyTarget: String
    ): TopologyRerouteResult {
        val hostNorm = domain.trim().lowercase(Locale.US).removeSuffix(".")
        val cleanProxy = newProxyTarget.trim()
        if (hostNorm.isEmpty() || cleanProxy.isEmpty()) {
            return TopologyRerouteResult(rulesYaml, false, false, "", domain, cleanProxy, "")
        }
        val lines = rulesYaml.replace("\r\n", "\n").replace("\r", "\n").split("\n").toMutableList()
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
                    return TopologyRerouteResult(
                        rulesYaml = rulesYaml,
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
                return TopologyRerouteResult(
                    rulesYaml = lines.joinToString("\n"),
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
            rulesYaml = rulesYaml,
            targetValue = hostNorm,
            isProcess = false,
            newProxyTarget = cleanProxy
        )
    }

    /**
     * Генерирует стандартную URI-ссылку подключения из YAML-блока прокси Mihomo
     * (vless://, vmess://, trojan://, ss://, hysteria2://, tuic://, wg://, awg://, socks5://, http://).
     * Если тип нестандартный — возвращает очищенный YAML-блок.
     */
    fun buildShareUri(entry: ProxyYamlEntry): String {
        val block = entry.uncommentedBlock.trim()
        val fields = parseFlatYamlProxyFields(block)
        val type = (fields["type"] ?: entry.type).lowercase()
        val server = (fields["server"] ?: entry.server).trim()
        val port = (fields["port"]?.toIntOrNull() ?: entry.port).takeIf { it > 0 } ?: 443
        val name = (fields["name"] ?: entry.name).trim()
        if (server.isEmpty()) return block

        fun enc(v: String): String = runCatching {
            java.net.URLEncoder.encode(v, "UTF-8").replace("+", "%20")
        }.getOrDefault(v)
        fun hostPart(h: String): String = if (h.contains(":") && !h.startsWith("[")) "[$h]" else h
        val frag = if (name.isNotEmpty()) "#${enc(name)}" else ""

        return when (type) {
            "vless" -> {
                val uuid = fields["uuid"].orEmpty()
                if (uuid.isEmpty()) return block
                val q = mutableListOf<String>()
                val pbk = fields["reality-opts.public-key"] ?: fields["public-key"].orEmpty()
                val sid = fields["reality-opts.short-id"] ?: fields["short-id"].orEmpty()
                val tls = isTruthy(fields["tls"]) || pbk.isNotEmpty()
                val sec = when {
                    pbk.isNotEmpty() -> "reality"
                    tls -> "tls"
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
                if (isTruthy(fields["skip-cert-verify"])) q.add("allowInsecure=1")
                "vless://${enc(uuid)}@${hostPart(server)}:$port?${q.joinToString("&")}$frag"
            }
            "vmess" -> {
                val uuid = fields["uuid"].orEmpty()
                if (uuid.isEmpty()) return block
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
                    put("tls", if (isTruthy(fields["tls"])) "tls" else "")
                    put("sni", fields["servername"] ?: "")
                }
                val b64 = android.util.Base64.encodeToString(
                    obj.toString().toByteArray(Charsets.UTF_8),
                    android.util.Base64.NO_WRAP
                )
                "vmess://$b64"
            }
            "trojan" -> {
                val pass = fields["password"].orEmpty()
                if (pass.isEmpty()) return block
                val q = mutableListOf<String>()
                val sni = fields["sni"] ?: fields["servername"].orEmpty()
                if (sni.isNotEmpty()) q.add("sni=${enc(sni)}")
                val fp = fields["client-fingerprint"].orEmpty()
                if (fp.isNotEmpty()) q.add("fp=${enc(fp)}")
                if (isTruthy(fields["skip-cert-verify"])) q.add("allowInsecure=1")
                val qs = if (q.isNotEmpty()) "?" + q.joinToString("&") else ""
                "trojan://${enc(pass)}@${hostPart(server)}:$port$qs$frag"
            }
            "ss", "shadowsocks" -> {
                val cipher = fields["cipher"].orEmpty()
                val pass = fields["password"].orEmpty()
                if (cipher.isEmpty()) return block
                val userInfo = android.util.Base64.encodeToString(
                    "$cipher:$pass".toByteArray(Charsets.UTF_8),
                    android.util.Base64.URL_SAFE or android.util.Base64.NO_WRAP or android.util.Base64.NO_PADDING
                )
                "ss://$userInfo@${hostPart(server)}:$port$frag"
            }
            "hysteria2", "hy2" -> {
                val pass = fields["password"].orEmpty()
                if (pass.isEmpty()) return block
                val q = mutableListOf<String>()
                val sni = fields["sni"] ?: fields["servername"].orEmpty()
                if (sni.isNotEmpty()) q.add("sni=${enc(sni)}")
                val obfs = fields["obfs"].orEmpty()
                if (obfs.isNotEmpty()) q.add("obfs=${enc(obfs)}")
                val obfsPass = fields["obfs-password"].orEmpty()
                if (obfsPass.isNotEmpty()) q.add("obfs-password=${enc(obfsPass)}")
                if (isTruthy(fields["skip-cert-verify"])) q.add("insecure=1")
                val qs = if (q.isNotEmpty()) "?" + q.joinToString("&") else ""
                "hysteria2://${enc(pass)}@${hostPart(server)}:$port$qs$frag"
            }
            "tuic" -> {
                val uuid = fields["uuid"].orEmpty()
                val pass = fields["password"].orEmpty()
                if (uuid.isEmpty()) return block
                val q = mutableListOf<String>()
                val sni = fields["sni"] ?: fields["servername"].orEmpty()
                if (sni.isNotEmpty()) q.add("sni=${enc(sni)}")
                val cc = fields["congestion-controller"].orEmpty()
                if (cc.isNotEmpty()) q.add("congestion_control=${enc(cc)}")
                if (isTruthy(fields["skip-cert-verify"])) q.add("allow_insecure=1")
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
                val sc = if (isTruthy(fields["tls"])) "https" else "http"
                "$sc://$auth${hostPart(server)}:$port$frag"
            }
            else -> block
        }
    }

    private fun parseFlatYamlProxyFields(block: String): Map<String, String> {
        val out = linkedMapOf<String, String>()
        val cleanBlock = block.replace("\r\n", "\n").trim()
        val firstLine = cleanBlock.lines().firstOrNull()?.trim().orEmpty()
        if (firstLine.startsWith("-") && firstLine.contains("{") && firstLine.contains("}")) {
            val inner = firstLine.substringAfter("{").substringBeforeLast("}")
            inner.split(",").forEach { kv ->
                val idx = kv.indexOf(':')
                if (idx > 0) {
                    val k = kv.substring(0, idx).trim().lowercase()
                    val v = kv.substring(idx + 1).trim().trim('"', '\'')
                    if (k.isNotEmpty() && v.isNotEmpty()) out[k] = v
                }
            }
            return out
        }
        val sectionStack = mutableListOf<Pair<Int, String>>()
        for (rawLine in cleanBlock.lines()) {
            val trimmed = rawLine.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("#")) continue
            val lead = rawLine.takeWhile { it == ' ' || it == '\t' }.length
            val body = if (trimmed.startsWith("- ")) trimmed.removePrefix("- ").trim() else trimmed
            val effIndent = if (trimmed.startsWith("- ")) lead + 2 else lead
            val colon = body.indexOf(':')
            if (colon <= 0) continue
            val key = body.substring(0, colon).trim().lowercase()
            val valueRaw = body.substring(colon + 1).substringBefore(" #").trim().trim('"', '\'')
            while (sectionStack.isNotEmpty() && sectionStack.last().first >= effIndent) {
                sectionStack.removeAt(sectionStack.lastIndex)
            }
            val fullKey = if (sectionStack.isEmpty()) key else sectionStack.joinToString(".") { it.second } + "." + key
            if (valueRaw.isEmpty()) {
                sectionStack.add(effIndent to key)
            } else {
                out[fullKey] = valueRaw
            }
        }
        return out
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

    private fun isIpv4LiteralHost(host: String): Boolean {
        val parts = host.split('.')
        if (parts.size != 4) return false
        return parts.all { p -> p.isNotEmpty() && p.all { it.isDigit() } && (p.toIntOrNull() in 0..255) }
    }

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
        if (isIpv4LiteralHost(clean) || clean.contains(':')) return ""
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

    fun hasUdp443RejectRule(rulesYaml: String, suffix: String): Boolean {
        val clean = suffix.trim().lowercase(Locale.US).removePrefix(".").removeSuffix(".")
        if (clean.isEmpty()) return false
        val rules = extractAllRules(rulesYaml)
        val domainSuffixRx = Regex("""\(\s*DOMAIN-SUFFIX\s*,\s*([^)\s]+)\s*\)""", RegexOption.IGNORE_CASE)
        val domainExactRx = Regex("""\(\s*DOMAIN\s*,\s*([^)\s]+)\s*\)""", RegexOption.IGNORE_CASE)
        val domainKwRx = Regex("""\(\s*DOMAIN-KEYWORD\s*,\s*([^)\s]+)\s*\)""", RegexOption.IGNORE_CASE)
        return rules.any { r ->
            if (!r.enabled || !r.ruleType.equals("AND", ignoreCase = true)) return@any false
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

    fun insertUdp443RejectRule(rulesYaml: String, suffix: String): Pair<String, Boolean> {
        val clean = suffix.trim().lowercase(Locale.US).removePrefix(".").removeSuffix(".")
        if (clean.isEmpty()) return rulesYaml to false
        if (hasUdp443RejectRule(rulesYaml, clean)) return rulesYaml to false
        val newLine = "  - AND,((NETWORK,UDP),(DST-PORT,443),(DOMAIN-SUFFIX,$clean)),REJECT"
        val normalized = rulesYaml.replace("\r\n", "\n")
        val lines = normalized.split('\n').toMutableList()
        val rulesRange = findRulesSectionRange(lines)
        val scanRange = rulesRange ?: (0 until lines.size)

        var firstMatchingDomainIdx = -1
        var firstNonLoopGuardRuleIdx = -1
        var matchIdx = -1
        val loopGuardNames = setOf(
            "ciadpi", "pwdtt", "libciadpi.so", "libpwdtt.so",
            "ru.mwar.extendedroutes", "mwextendedroutes"
        )

        for (i in scanRange) {
            val parsed = parseRuleLineAny(lines[i], i) ?: continue
            if (!parsed.enabled) continue
            if (parsed.ruleType.equals("MATCH", ignoreCase = true) && matchIdx < 0) {
                matchIdx = i
            }
            if (parsed.ruleType.equals("AND", ignoreCase = true)) continue
            val targetHops = parseTargetWithMode(parsed.target).second
            val isDirectOnly = targetHops.all { it.equals("DIRECT", true) }
            val isLoopGuardProc = parsed.ruleType.equals("PROCESS-NAME", ignoreCase = true) &&
                isDirectOnly && parsed.value.trim().lowercase(Locale.US) in loopGuardNames
            if (!isLoopGuardProc && firstNonLoopGuardRuleIdx < 0) {
                if (parsed.ruleType.uppercase(Locale.US) in setOf("GEOSITE", "RULE-SET", "PROCESS-NAME", "PROCESS-PATH", "IP-CIDR", "IP-CIDR6", "GEOIP", "DST-PORT") && !isDirectOnly) {
                    firstNonLoopGuardRuleIdx = i
                }
            }
            val vLower = parsed.value.trim().lowercase(Locale.US).removeSuffix(".")
            val matchesDomain = when (parsed.ruleType.uppercase(Locale.US)) {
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
            rulesRange != null -> (rulesRange.last + 1).coerceIn(rulesRange.first, lines.size)
            else -> -1
        }
        if (insertAt >= 0) {
            lines.add(insertAt, newLine)
            return lines.joinToString("\n") to true
        }
        val prefix = if (normalized.isBlank()) "" else normalized.trimEnd() + "\n\n"
        return (prefix + "rules:\n$newLine\n  - MATCH,DIRECT\n") to true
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
        val lines = yaml.replace("\r\n", "\n").split('\n')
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
        modeKey: String,
        domains: List<String>,
        excludes: List<String>,
        existingYaml: String = ""
    ): List<String> {
        return when (modeKey.trim().lowercase(Locale.US)) {
            "off" -> emptyList()
            "all" -> {
                if (existingYaml.isNotBlank() && hasGlobalUdp443RejectRule(existingYaml)) return emptyList()
                val cleanExcludes = excludes.map { normalizeQuicDomain(it) }.filter { it.isNotEmpty() }.distinct()
                if (cleanExcludes.isEmpty()) {
                    listOf("AND,((NETWORK,UDP),(DST-PORT,443)),REJECT")
                } else {
                    val notClauses = cleanExcludes.joinToString(",") { "(NOT,((DOMAIN-SUFFIX,$it)))" }
                    listOf("AND,((NETWORK,UDP),(DST-PORT,443),$notClauses),REJECT")
                }
            }
            else -> {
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
                "CIADPI", "LIBCIADPI.SO", "PWDTT", "LIBPWDTT.SO",
                "RU.MWAR.EXTENDEDROUTES", "MWEXTENDEDROUTES"
            )
            if (proc in loopNames) return true
        }
        return false
    }

    fun injectManagedQuicRules(
        yaml: String,
        modeKey: String,
        domains: List<String>,
        excludes: List<String>
    ): String {
        val rulesToInsert = buildManagedQuicRuleLines(modeKey, domains, excludes, existingYaml = yaml)
        if (rulesToInsert.isEmpty()) return yaml
        val normalized = yaml.replace("\r\n", "\n")
        val lines = normalized.split('\n').toMutableList()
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
}
