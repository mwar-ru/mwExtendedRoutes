package ru.mwar.extendedroutes.desktop

import androidx.compose.runtime.*
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

private object MwTrayIconPainter : Painter() {
    override val intrinsicSize = Size(32f, 32f)
    override fun DrawScope.onDraw() {
        drawCircle(color = Color(0xFF2563EB))
        drawCircle(color = Color.White, radius = size.minDimension * 0.24f)
    }
}

fun main() = application {
    val controller = remember { DesktopAppController() }
    var windowVisible by remember { mutableStateOf(true) }
    val scope = rememberCoroutineScope()

    DisposableEffect(Unit) {
        val hook = Thread { controller.shutdown() }
        Runtime.getRuntime().addShutdownHook(hook)
        onDispose {
            runCatching { Runtime.getRuntime().removeShutdownHook(hook) }
            controller.shutdown()
        }
    }

    if (isTraySupported) {
        Tray(
            icon = MwTrayIconPainter,
            tooltip = "mwExtendedRoutes — ${controller.statusText}",
            onAction = { windowVisible = true },
            menu = {
                Item("Открыть окно") { windowVisible = true }
                Separator()
                Item(if (controller.running) "Остановить маршрутизатор" else "Запустить маршрутизатор") {
                    scope.launch(Dispatchers.IO) {
                        if (controller.running) controller.stopAll() else controller.startAll()
                    }
                }
                Separator()
                Item("Выход") {
                    controller.shutdown()
                    exitApplication()
                }
            }
        )
    }

    if (windowVisible) {
        Window(
            onCloseRequest = {
                if (controller.settings.minimizeToTray && isTraySupported) {
                    windowVisible = false
                } else {
                    controller.shutdown()
                    exitApplication()
                }
            },
            title = "mwExtendedRoutes v${DesktopPlatform.appVersion}",
            state = rememberWindowState(width = 1040.dp, height = 720.dp)
        ) {
            DesktopAppRoot(controller)
        }
    }
}
