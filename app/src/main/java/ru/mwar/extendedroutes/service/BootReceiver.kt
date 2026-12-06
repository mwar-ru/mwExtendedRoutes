package ru.mwar.extendedroutes.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.VpnService
import ru.mwar.extendedroutes.data.CoreState

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED &&
            action != "android.intent.action.QUICKBOOT_POWERON" &&
            action != "com.htc.intent.action.QUICKBOOT_POWERON"
        ) {
            return
        }
        CoreState.initPrefs(context)
        if (!CoreState.state.value.autoStartOnBoot) return
        if (VpnService.prepare(context) != null) {
            CoreState.appendLog("WARN", "Boot", "Автозапуск после загрузки пропущен: нет разрешения VpnService")
            return
        }
        runCatching {
            val svcIntent = Intent(context, MwVpnService::class.java).setAction(MwVpnService.ACTION_START)
            context.startForegroundService(svcIntent)
            CoreState.appendLog("INFO", "Boot", "Автозапуск VPN после загрузки Android выполнен")
        }.onFailure { err ->
            CoreState.appendLog("ERROR", "Boot", "Ошибка автозапуска после загрузки: ${err.message ?: err.javaClass.simpleName}")
        }
    }
}
