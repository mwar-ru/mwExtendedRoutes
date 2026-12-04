package ru.mwar.extendedroutes.data

import android.util.Base64
import org.json.JSONObject
import java.net.URI
import java.net.URLDecoder

data class ParsedProxyLink(
    val protocolLabel: String,
    val suggestedName: String,
    val serverSummary: String,
    val buildYamlForName: (String) -> String
)

object ProxyLinkParser {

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
            else -> error("Неподдерживаемая схема: ${scheme.ifEmpty { "неизвестно" }}. Поддерживаются vless://, hy2://, wg://, awg://, trojan://, ss://, vmess://, tuic://, socks5://")
        }
    }

    private fun parseVless(raw: String): ParsedProxyLink {
        val uri = parseLooseUri(raw)
        val uuid = decodeUrl(uri.userInfo.orEmpty()).trim()
        val host = stripBrackets(uri.host.orEmpty())
        val port = if (uri.port > 0) uri.port else 443
        require(uuid.isNotEmpty() && host.isNotEmpty()) { "Некорректная ссылка vless:// (ожидается vless://uuid@host:port)" }

        val q = parseQuery(uri.rawQuery)
        val security = q["security"].orEmpty().lowercase()
        val netType = q["type"].orEmpty().lowercase().ifEmpty { "tcp" }
        val sni = q["sni"].orEmpty().ifEmpty { q["servername"].orEmpty() }
        val fp = q["fp"].orEmpty().ifEmpty { q["fingerprint"].orEmpty() }
        val flow = q["flow"].orEmpty()
        val pbk = q["pbk"].orEmpty()
        val sid = q["sid"].orEmpty()
        val path = q["path"].orEmpty()
        val wsHost = q["host"].orEmpty()
        val serviceName = q["serviceName"].orEmpty().ifEmpty { q["servicename"].orEmpty() }
        val alpnList = q["alpn"].orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }
        val insecure = q["allowinsecure"] == "1" || q["insecure"] == "1" || q["allowinsecure"].equals("true", true)
        val remark = decodeUrl(uri.rawFragment.orEmpty()).trim()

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
                    if (security == "tls" || security == "reality") {
                        appendLine("    tls: true")
                    }
                    if (flow.isNotEmpty()) {
                        appendLine("    flow: ${yamlQuote(flow)}")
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
                    if (security == "reality" && pbk.isNotEmpty()) {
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
        val uri = parseLooseUri(raw)
        val password = decodeUrl(uri.userInfo.orEmpty()).trim()
        val host = stripBrackets(uri.host.orEmpty())
        val port = if (uri.port > 0) uri.port else 443
        require(password.isNotEmpty() && host.isNotEmpty()) { "Некорректная ссылка hy2:// (ожидается hy2://password@host:port)" }

        val q = parseQuery(uri.rawQuery)
        val sni = q["sni"].orEmpty()
        val obfs = q["obfs"].orEmpty()
        val obfsPass = q["obfs-password"].orEmpty()
        val insecure = q["insecure"] == "1" || q["allowinsecure"] == "1" || q["insecure"].equals("true", true)
        val alpnList = q["alpn"].orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }
        val up = q["up"].orEmpty().ifEmpty { q["upmbps"].orEmpty() }
        val down = q["down"].orEmpty().ifEmpty { q["downmbps"].orEmpty() }
        val remark = decodeUrl(uri.rawFragment.orEmpty()).trim()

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
                    appendLine("    password: ${yamlQuote(password)}")
                    if (sni.isNotEmpty()) appendLine("    sni: ${yamlQuote(sni)}")
                    if (insecure) appendLine("    skip-cert-verify: true")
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
        // Поддерживаем wg://privateKey@host:port?... И wg://host:port?privateKey=...&publicKey=...
        val afterScheme = raw.substringAfter("://")
        val fragment = afterScheme.substringAfter('#', "")
        val withoutFrag = afterScheme.substringBefore('#')
        val authority = withoutFrag.substringBefore('?').trimEnd('/')
        val rawQuery = withoutFrag.substringAfter('?', "")
        val q = parseQuery(rawQuery)

        val userPart: String
        val hostPortPart: String
        val atIdx = authority.lastIndexOf('@')
        if (atIdx >= 0) {
            userPart = decodeUrl(authority.substring(0, atIdx)).trim()
            hostPortPart = authority.substring(atIdx + 1).trim()
        } else {
            userPart = ""
            hostPortPart = authority.trim()
        }

        val (host, port) = splitHostPort(hostPortPart, 51820)
        val privKey = userPart.ifEmpty {
            q["privatekey"].orEmpty().ifEmpty { q["private-key"].orEmpty().ifEmpty { q["secretkey"].orEmpty() } }
        }
        val pubKey = q["publickey"].orEmpty().ifEmpty { q["public-key"].orEmpty().ifEmpty { q["pubkey"].orEmpty().ifEmpty { q["pk"].orEmpty() } } }
        val psk = q["presharedkey"].orEmpty().ifEmpty { q["pre-shared-key"].orEmpty().ifEmpty { q["psk"].orEmpty() } }
        val addressRaw = q["address"].orEmpty().ifEmpty { q["ip"].orEmpty() }.ifEmpty { "10.8.0.2/32" }
        val ipv4 = addressRaw.split(',').map { it.trim() }.firstOrNull { !it.contains(':') && it.isNotEmpty() } ?: "10.8.0.2/32"
        val ipv6 = addressRaw.split(',').map { it.trim() }.firstOrNull { it.contains(':') && it.isNotEmpty() }.orEmpty()
        val mtu = q["mtu"]?.toIntOrNull()?.coerceIn(576, 1500) ?: 1420
        val keepalive = q["keepalive"]?.toIntOrNull() ?: q["persistent-keepalive"]?.toIntOrNull() ?: 25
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
            "Некорректная ссылка WireGuard (нужны host:port, privateKey и publicKey)"
        }

        val remark = decodeUrl(fragment).trim()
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
                        val nums = reservedRaw.split(',').mapNotNull { it.trim().toIntOrNull() }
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
        val uri = parseLooseUri(raw)
        val password = decodeUrl(uri.userInfo.orEmpty()).trim()
        val host = stripBrackets(uri.host.orEmpty())
        val port = if (uri.port > 0) uri.port else 443
        require(password.isNotEmpty() && host.isNotEmpty()) { "Некорректная ссылка trojan://" }

        val q = parseQuery(uri.rawQuery)
        val sni = q["sni"].orEmpty().ifEmpty { q["peer"].orEmpty() }
        val fp = q["fp"].orEmpty()
        val netType = q["type"].orEmpty().lowercase()
        val path = q["path"].orEmpty()
        val wsHost = q["host"].orEmpty()
        val serviceName = q["servicename"].orEmpty()
        val insecure = q["allowinsecure"] == "1" || q["insecure"] == "1"
        val remark = decodeUrl(uri.rawFragment.orEmpty()).trim()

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
                    if (netType == "ws") {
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
        val body = after.substringBefore('#').substringBefore('?')

        val method: String
        val password: String
        val host: String
        val port: Int

        if (body.contains('@')) {
            val userRaw = body.substringBefore('@')
            val hp = body.substringAfter('@')
            val pair = splitHostPort(hp, 8388)
            host = pair.first
            port = pair.second
            val decodedUser = if (userRaw.contains(':')) decodeUrl(userRaw) else decodeBase64String(userRaw)
            val colon = decodedUser.indexOf(':')
            require(colon > 0) { "Некорректные учётные данные ss://" }
            method = decodedUser.substring(0, colon)
            password = decodedUser.substring(colon + 1)
        } else {
            val decoded = decodeBase64String(body)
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
        val encoded = raw.substringAfter("://").substringBefore('#').trim()
        val jsonStr = decodeBase64String(encoded)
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
                    }
                    if (netType == "ws") {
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
        val uri = parseLooseUri(raw)
        val userInfo = decodeUrl(uri.userInfo.orEmpty())
        val uuid = userInfo.substringBefore(':').trim()
        val password = userInfo.substringAfter(':', "").trim()
        val host = stripBrackets(uri.host.orEmpty())
        val port = if (uri.port > 0) uri.port else 443
        require(uuid.isNotEmpty() && host.isNotEmpty()) { "Некорректная ссылка tuic://" }

        val q = parseQuery(uri.rawQuery)
        val sni = q["sni"].orEmpty()
        val cc = q["congestion_control"].orEmpty().ifEmpty { "bbr" }
        val alpnList = q["alpn"].orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }
        val insecure = q["allow_insecure"] == "1" || q["insecure"] == "1"
        val remark = decodeUrl(uri.rawFragment.orEmpty()).trim()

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
        val uri = parseLooseUri(raw)
        val host = stripBrackets(uri.host.orEmpty())
        val defaultPort = if (type == "socks5") 1080 else 8080
        val port = if (uri.port > 0) uri.port else defaultPort
        require(host.isNotEmpty()) { "Некорректная ссылка $type://" }
        val userInfo = decodeUrl(uri.userInfo.orEmpty())
        val user = if (userInfo.contains(':')) userInfo.substringBefore(':') else userInfo
        val pass = if (userInfo.contains(':')) userInfo.substringAfter(':') else ""
        val remark = decodeUrl(uri.rawFragment.orEmpty()).trim()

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

    /**
     * Вставляет или обновляет прокси в разделе «2. Прокси» (proxies:).
     * Если прокси с таким именем уже есть — заменяет его блок на месте.
     */
    fun upsertProxyInProxiesYaml(proxiesYaml: String, proxyName: String, proxyBlockYaml: String): String {
        val normalized = proxiesYaml.replace("\r\n", "\n")
        val lines = normalized.split("\n").toMutableList()
        val blockLines = proxyBlockYaml.trimEnd().split("\n")

        val nameLineRegex = Regex("""^\s*-\s*name\s*:\s*["']?([^"'#]+?)["']?\s*(#.*)?$""")
        var inProxies = false
        var proxiesHeaderIdx = -1
        var proxiesEndIdx = lines.size
        var matchStart = -1
        var matchEnd = -1

        for (i in lines.indices) {
            val line = lines[i]
            val trimmed = line.trim()
            val isTopLevel = line.isNotEmpty() && line[0] != ' ' && line[0] != '\t' && !trimmed.startsWith("#") && trimmed.contains(":")
            if (isTopLevel) {
                if (trimmed.startsWith("proxies:")) {
                    inProxies = true
                    proxiesHeaderIdx = i
                    continue
                } else if (inProxies) {
                    proxiesEndIdx = i
                    inProxies = false
                }
            }
            if (inProxies) {
                val m = nameLineRegex.find(line)
                if (m != null) {
                    val found = m.groupValues[1].trim()
                    if (matchStart >= 0 && matchEnd < 0) {
                        matchEnd = i
                    }
                    if (found == proxyName && matchStart < 0) {
                        matchStart = i
                    }
                }
            }
        }
        if (matchStart >= 0 && matchEnd < 0) {
            matchEnd = proxiesEndIdx
        }

        if (matchStart >= 0) {
            while (matchEnd > matchStart + 1 && lines[matchEnd - 1].isBlank()) {
                matchEnd--
            }
            val updated = ArrayList<String>(lines.size + blockLines.size)
            updated.addAll(lines.subList(0, matchStart))
            updated.addAll(blockLines)
            updated.addAll(lines.subList(matchEnd, lines.size))
            return updated.joinToString("\n")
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
     * Если группа с таким именем уже существует и активна — оставляет её как есть.
     */
    fun upsertProxyGroupInRulesYaml(rulesYaml: String, groupName: String, proxyName: String): String {
        val normalized = rulesYaml.replace("\r\n", "\n")
        val lines = normalized.split("\n").toMutableList()
        val groupLineRegex = Regex("""^\s*-\s*name\s*:\s*["']?([^"'#]+?)["']?\s*(#.*)?$""")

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

    private fun parseLooseUri(raw: String): URI {
        return try {
            URI(raw)
        } catch (_: Throwable) {
            val sanitized = raw.replace(" ", "%20").replace("|", "%7C")
            URI(sanitized)
        }
    }

    private fun parseQuery(rawQuery: String?): Map<String, String> {
        if (rawQuery.isNullOrBlank()) return emptyMap()
        val out = LinkedHashMap<String, String>()
        rawQuery.split('&').forEach { pair ->
            if (pair.isBlank()) return@forEach
            val eq = pair.indexOf('=')
            if (eq > 0) {
                val k = decodeUrl(pair.substring(0, eq)).lowercase()
                val v = decodeUrl(pair.substring(eq + 1))
                out[k] = v
            }
        }
        return out
    }

    private fun splitHostPort(hp: String, defaultPort: Int): Pair<String, Int> {
        val clean = hp.trim()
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

    private fun decodeUrl(s: String): String =
        runCatching { URLDecoder.decode(s, "UTF-8") }.getOrElse { s }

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
}
