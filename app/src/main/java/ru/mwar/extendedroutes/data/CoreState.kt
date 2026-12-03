package ru.mwar.extendedroutes.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class CoreLogItem(
    val time: String,
    val level: String,
    val tag: String,
    val message: String
)

data class CoreUiState(
    val running: Boolean = false,
    val statusText: String = "Остановлен",
    val coreInfo: String = "libmwcore.so (MetaCubeX/mihomo)",
    val protectedSockets: Long = 0,
    val cachedPackages: Int = 0,
    val logs: List<CoreLogItem> = emptyList()
)

object CoreState {
    private val _state = MutableStateFlow(CoreUiState())
    val state: StateFlow<CoreUiState> = _state.asStateFlow()

    private val timeFmt = SimpleDateFormat("HH:mm:ss", Locale.US)

    fun setRunning(running: Boolean, status: String) {
        _state.update { it.copy(running = running, statusText = status) }
    }

    fun setCoreInfo(info: String) {
        _state.update { it.copy(coreInfo = info) }
    }

    fun incProtectedSockets() {
        _state.update { it.copy(protectedSockets = it.protectedSockets + 1) }
    }

    fun setCachedPackages(count: Int) {
        _state.update { it.copy(cachedPackages = count) }
    }

    fun appendLog(level: String, tag: String, message: String) {
        val entry = CoreLogItem(
            time = timeFmt.format(Date()),
            level = level.uppercase(Locale.US),
            tag = tag,
            message = message
        )
        _state.update { current ->
            current.copy(logs = (listOf(entry) + current.logs).take(300))
        }
    }

    fun clearLogs() {
        _state.update { it.copy(logs = emptyList()) }
    }

    val defaultConfigYaml: String = """
# mwExtendedRoutes v0.2.3 — базовый стартовый config.yaml (mihomo latest + Non-Root PROCESS-NAME)
# Вставьте сюда любой свой конфиг от mihomo / Clash Verge / FlClash (VLESS, Hysteria2, WG и т.д.)
mixed-port: 7890
allow-lan: false
mode: rule
log-level: info
find-process-mode: always
external-controller: 127.0.0.1:9090

sniffer:
  enable: true
  parse-pure-ip: true
  sniff:
    TLS:
      ports: [443, 8443]
    QUIC:
      ports: [443, 8443]
    HTTP:
      ports: [80, 8080-8880]

dns:
  enable: true
  ipv6: false
  listen: 198.18.0.2:53
  enhanced-mode: fake-ip
  fake-ip-range: 198.18.0.1/16
  nameserver:
    - 1.1.1.1
    - 8.8.8.8

proxies: []

proxy-groups:
  - name: "PROXY"
    type: select
    proxies:
      - DIRECT

rules:
  # Проверка Non-Root PROCESS-NAME (Android packageName через ConnectivityManager):
  - PROCESS-NAME,ru.sberbankmobile,DIRECT
  - PROCESS-NAME,com.android.chrome,DIRECT
  - DOMAIN-SUFFIX,local,DIRECT
  - MATCH,PROXY
""".trimIndent()
}
