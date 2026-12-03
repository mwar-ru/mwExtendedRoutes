package ru.mwar.extendedroutes.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.net.ConnectivityManager
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import android.service.quicksettings.TileService
import android.system.OsConstants
import ru.mwar.extendedroutes.MainActivity
import ru.mwar.extendedroutes.R
import ru.mwar.extendedroutes.data.CoreState
import ru.mwar.extendedroutes.jni.CoreBridge
import java.io.File
import java.net.InetSocketAddress
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

class MwVpnService : VpnService() {

    private var tunInterface: ParcelFileDescriptor? = null
    private val uidPackageCache = ConcurrentHashMap<Int, String>()
    private val executor = Executors.newSingleThreadExecutor()
    private lateinit var connectivityManager: ConnectivityManager

    override fun onCreate() {
        super.onCreate()
        connectivityManager = getSystemService(ConnectivityManager::class.java)
        ensureNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                executor.execute {
                    stopEngine("Остановлен")
                    teardownForeground()
                }
                return START_NOT_STICKY
            }
            ACTION_RELOAD -> {
                executor.execute { reloadYaml() }
                return START_STICKY
            }
            else -> {
                startInForeground("Запуск libmwcore.so (mihomo)...")
                executor.execute { startEngine() }
                return START_STICKY
            }
        }
    }

    private fun startEngine() {
        if (!CoreBridge.isNativeLoaded()) {
            CoreState.appendLog("ERROR", "VpnService", "Библиотека libmwcore.so не загружена")
            stopEngine("Ошибка: libmwcore.so не найден")
            teardownForeground()
            return
        }

        try {
            stopEngine("Перезапуск...", silent = true)

            val configFile = ensureConfigFile()
            val yamlText = configFile.readText()

            val builder = Builder()
                .setSession("mwExtendedRoutes")
                .setMtu(9000)
                .addAddress("198.18.0.1", 16)
                .addDnsServer("198.18.0.2")
                .addRoute("0.0.0.0", 0)
                .setBlocking(false)

            runCatching { builder.addDisallowedApplication(packageName) }

            val pfd = builder.establish() ?: error("VpnService.Builder.establish() вернул null")
            tunInterface = pfd

            val coreTunFd = ParcelFileDescriptor.dup(pfd.fileDescriptor).detachFd()

            CoreBridge.setProtectCallback { fd ->
                val ok = protect(fd)
                if (ok) CoreState.incProtectedSockets()
                ok
            }
            CoreBridge.setUidResolver { ipProto, srcIp, srcPort, dstIp, dstPort ->
                resolvePackageName(ipProto, srcIp, srcPort, dstIp, dstPort)
            }
            CoreBridge.setLogCallback { level, msg ->
                CoreState.appendLog(level, "mihomo", msg)
            }

            CoreState.setCoreInfo(CoreBridge.nativeGetCoreInfo())
            CoreState.appendLog("INFO", "VpnService", "tun0 создан (fd=$coreTunFd, MTU=9000, 198.18.0.1/16)")

            // При ошибке парсинга Go сам закрывает coreTunFd (syscall.Close),
            // а здесь мы закрываем tunInterface и полностью завершаем foreground-сервис,
            // чтобы значок VPN (ключик) в статус-баре Android сразу исчезал.
            val err = CoreBridge.nativeStartCore(coreTunFd, filesDir.absolutePath, yamlText)
            if (err.isNotEmpty()) {
                CoreState.appendLog("ERROR", "mihomo", "Ошибка запуска: $err")
                stopEngine("Ошибка YAML / ядра")
                teardownForeground()
                return
            }

            CoreState.setRunning(true, "Активен · tun0 198.18.0.1/16")
            CoreState.appendLog("INFO", "VpnService", "Ядро mihomo успешно запущено")
            updateNotification("Активен · mihomo + PROCESS-NAME")
            requestTileSync()
        } catch (t: Throwable) {
            CoreState.appendLog("ERROR", "VpnService", "Сбой запуска: ${t.message}")
            stopEngine("Ошибка: ${t.message}")
            teardownForeground()
        }
    }

    private fun reloadYaml() {
        val configFile = ensureConfigFile()
        val err = CoreBridge.nativeReloadYaml(configFile.readText())
        if (err.isNotEmpty()) {
            CoreState.appendLog("ERROR", "mihomo", "ReloadYaml ошибка: $err")
        } else {
            CoreState.appendLog("INFO", "mihomo", "Конфигурация config.yaml применена без перезапуска tun0")
        }
    }

    private fun stopEngine(finalStatus: String = "Остановлен", silent: Boolean = false) {
        if (CoreBridge.isNativeLoaded()) {
            runCatching { CoreBridge.nativeStopCore() }
        }
        runCatching { tunInterface?.close() }
        tunInterface = null
        uidPackageCache.clear()
        CoreState.setCachedPackages(0)
        CoreState.setRunning(false, finalStatus)
        if (!silent) {
            CoreState.appendLog("INFO", "VpnService", "Служба VPN остановлена, tun0 закрыт")
        }
        requestTileSync()
    }

    private fun teardownForeground() {
        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
        stopSelf()
        requestTileSync()
    }

    private fun requestTileSync() {
        runCatching {
            TileService.requestListeningState(
                this,
                ComponentName(this, MwTileService::class.java)
            )
        }
    }

    private fun resolvePackageName(
        ipProto: Int,
        srcIp: String,
        srcPort: Int,
        dstIp: String,
        dstPort: Int
    ): String {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return ""
        return try {
            val proto = if (ipProto == 17) OsConstants.IPPROTO_UDP else OsConstants.IPPROTO_TCP
            val uid = connectivityManager.getConnectionOwnerUid(
                proto,
                InetSocketAddress(srcIp, srcPort),
                InetSocketAddress(dstIp, dstPort)
            )
            if (uid <= 0) return ""
            val pkg = uidPackageCache.computeIfAbsent(uid) { targetUid ->
                packageManager.getPackagesForUid(targetUid)?.firstOrNull().orEmpty()
            }
            CoreState.setCachedPackages(uidPackageCache.size)
            pkg
        } catch (_: Throwable) {
            ""
        }
    }

    private fun ensureConfigFile(): File {
        val f = File(filesDir, CONFIG_FILE_NAME)
        if (!f.exists()) {
            f.writeText(CoreState.defaultConfigYaml)
        }
        return f
    }

    override fun onRevoke() {
        executor.execute {
            stopEngine("Отключено системой")
            teardownForeground()
        }
        super.onRevoke()
    }

    override fun onDestroy() {
        executor.execute { stopEngine("Остановлен", silent = true) }
        executor.shutdown()
        super.onDestroy()
    }

    private fun ensureNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Служба mwExtendedRoutes",
            NotificationManager.IMPORTANCE_LOW
        )
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    private fun startInForeground(text: String) {
        val notif = buildNotification(text)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIFICATION_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIFICATION_ID, notif)
        }
    }

    private fun updateNotification(text: String) {
        getSystemService(NotificationManager::class.java)
            .notify(NOTIFICATION_ID, buildNotification(text))
    }

    private fun buildNotification(text: String): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, MwVpnService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_vpn_tile)
            .setContentTitle("mwExtendedRoutes")
            .setContentText(text)
            .setContentIntent(openIntent)
            .addAction(
                Notification.Action.Builder(
                    Icon.createWithResource(this, R.drawable.ic_vpn_tile),
                    "Остановить",
                    stopIntent
                ).build()
            )
            .setOngoing(true)
            .build()
    }

    companion object {
        const val ACTION_START = "ru.mwar.extendedroutes.START"
        const val ACTION_STOP = "ru.mwar.extendedroutes.STOP"
        const val ACTION_RELOAD = "ru.mwar.extendedroutes.RELOAD"
        const val CONFIG_FILE_NAME = "config.yaml"
        private const val CHANNEL_ID = "mw_vpn_channel"
        private const val NOTIFICATION_ID = 1001
    }
}
