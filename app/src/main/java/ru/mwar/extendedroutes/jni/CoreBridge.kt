package ru.mwar.extendedroutes.jni

object CoreBridge {
    private var loaded = false

    init {
        try {
            System.loadLibrary("mwcore")
            loaded = true
        } catch (_: UnsatisfiedLinkError) {
            loaded = false
        }
    }

    fun isNativeLoaded(): Boolean = loaded

    @Volatile
    private var protectFn: ((Int) -> Boolean)? = null

    @Volatile
    private var uidResolverFn: ((Int, String, Int, String, Int) -> String)? = null

    @Volatile
    private var logFn: ((String, String) -> Unit)? = null

    fun setProtectCallback(cb: ((Int) -> Boolean)?) {
        protectFn = cb
    }

    fun setUidResolver(cb: ((Int, String, Int, String, Int) -> String)?) {
        uidResolverFn = cb
    }

    fun setLogCallback(cb: ((String, String) -> Unit)?) {
        logFn = cb
    }

    @JvmStatic
    fun onProtectSocket(fd: Int): Boolean {
        return protectFn?.invoke(fd) ?: true
    }

    @JvmStatic
    fun onResolveUidPackage(
        ipProto: Int,
        srcIp: String,
        srcPort: Int,
        dstIp: String,
        dstPort: Int
    ): String {
        return uidResolverFn?.invoke(ipProto, srcIp, srcPort, dstIp, dstPort).orEmpty()
    }

    @JvmStatic
    fun onCoreLog(level: String, message: String) {
        logFn?.invoke(level, message)
    }

    external fun nativeStartCore(tunFd: Int, homeDir: String, configYaml: String): String
    external fun nativeStopCore()
    external fun nativeReloadYaml(configYaml: String): String
    external fun nativeGetCoreInfo(): String
    external fun nativeGetConnectionsSnapshot(): String
    external fun nativeCloseAllConnections()
    external fun nativeCloseConnection(id: String): Boolean
    external fun nativeGetProxiesJson(): String
    external fun nativeSelectProxy(groupName: String, proxyName: String): String
    external fun nativeTestProxyDelay(proxyName: String, testUrl: String, timeoutMs: Int): Int
    external fun nativeStartTgWs(listenAddr: String, dcIpsCsv: String, verbose: Boolean): String
    external fun nativeStopTgWs()
    external fun nativeGetTgWsInfo(): String
    external fun nativeFlushDnsAndFakeIp(): String
    external fun nativeGetUpdateRoutesJson(): String
    external fun nativeFetchUrlViaProxy(
        proxyName: String,
        method: String,
        targetUrl: String,
        headersJson: String,
        timeoutMs: Int,
        followRedirects: Boolean
    ): String
    external fun nativeTestProxySpeed(
        proxyName: String,
        testUrl: String,
        maxBytes: Int,
        timeoutMs: Int
    ): String
    external fun nativeProbeWhoAmI(
        proxyName: String,
        timeoutMs: Int
    ): String

    fun flushDnsAndFakeIp(): String {
        if (!isNativeLoaded()) return "libmwcore.so не загружен"
        return runCatching { nativeFlushDnsAndFakeIp() }.getOrDefault("Ошибка сброса DNS/FakeIP")
    }

    fun startTgWs(listenAddr: String, dcIpsCsv: String, verbose: Boolean): String {
        if (!isNativeLoaded()) return "libmwcore.so не загружен"
        return runCatching { nativeStartTgWs(listenAddr, dcIpsCsv, verbose) }.getOrDefault("Ошибка JNI")
    }

    fun stopTgWs() {
        if (!isNativeLoaded()) return
        runCatching { nativeStopTgWs() }
    }

    fun getTgWsInfo(): String {
        if (!isNativeLoaded()) return "tg-ws-proxy 1.12.0"
        return runCatching { nativeGetTgWsInfo() }.getOrDefault("tg-ws-proxy 1.12.0")
    }

    fun getConnectionsSnapshotJson(): String {
        if (!isNativeLoaded()) return "{}"
        return runCatching { nativeGetConnectionsSnapshot() }.getOrDefault("{}")
    }

    fun closeAllConnections() {
        if (!isNativeLoaded()) return
        runCatching { nativeCloseAllConnections() }
    }

    fun closeConnection(id: String): Boolean {
        if (!isNativeLoaded() || id.isBlank()) return false
        return runCatching { nativeCloseConnection(id) }.getOrDefault(false)
    }

    fun getProxiesJson(): String {
        if (!isNativeLoaded()) return "{}"
        return runCatching { nativeGetProxiesJson() }.getOrDefault("{}")
    }

    fun selectProxy(groupName: String, proxyName: String): String {
        if (!isNativeLoaded() || groupName.isBlank() || proxyName.isBlank()) return "Ядро не загружено"
        return runCatching { nativeSelectProxy(groupName, proxyName) }.getOrDefault("Ошибка JNI")
    }

    fun testProxyDelay(
        proxyName: String,
        testUrl: String = "https://www.gstatic.com/generate_204",
        timeoutMs: Int = 5000
    ): Int {
        if (!isNativeLoaded() || proxyName.isBlank()) return -1
        return runCatching { nativeTestProxyDelay(proxyName, testUrl, timeoutMs) }.getOrDefault(-1)
    }

    fun getUpdateRoutesJson(): String {
        if (!isNativeLoaded()) return """{"running":false,"routes":["DIRECT"]}"""
        return runCatching { nativeGetUpdateRoutesJson() }
            .getOrDefault("""{"running":false,"routes":["DIRECT"]}""")
    }

    fun fetchUrlViaProxy(
        proxyName: String,
        method: String = "GET",
        targetUrl: String,
        headersJson: String = "{}",
        timeoutMs: Int = 7000,
        followRedirects: Boolean = true
    ): String {
        if (!isNativeLoaded()) return """{"ok":false,"error":"libmwcore.so не загружен"}"""
        return runCatching {
            nativeFetchUrlViaProxy(proxyName, method, targetUrl, headersJson, timeoutMs, followRedirects)
        }.getOrElse { err ->
            val safe = (err.message ?: "Ошибка JNI").replace("\\", "\\\\").replace("\"", "\\\"")
            """{"ok":false,"error":"$safe"}"""
        }
    }

    fun testProxySpeed(
        proxyName: String,
        testUrl: String = "",
        maxBytes: Int = 2_500_000,
        timeoutMs: Int = 12_000
    ): String {
        if (!isNativeLoaded()) return """{"ok":false,"error":"libmwcore.so не загружен"}"""
        return runCatching {
            nativeTestProxySpeed(proxyName, testUrl, maxBytes, timeoutMs)
        }.getOrElse { err ->
            val safe = (err.message ?: "Ошибка JNI").replace("\\", "\\\\").replace("\"", "\\\"")
            """{"ok":false,"error":"$safe"}"""
        }
    }

    fun probeWhoAmI(
        proxyName: String = "",
        timeoutMs: Int = 8_000
    ): String {
        if (!isNativeLoaded()) return """{"ok":false,"error":"libmwcore.so не загружен"}"""
        return runCatching {
            nativeProbeWhoAmI(proxyName, timeoutMs)
        }.getOrElse { err ->
            val safe = (err.message ?: "Ошибка JNI").replace("\\", "\\\\").replace("\"", "\\\"")
            """{"ok":false,"error":"$safe"}"""
        }
    }
}
