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
}
