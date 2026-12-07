package ru.mwar.extendedroutes.desktop

import androidx.compose.runtime.*
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.io.File
import javax.imageio.ImageIO

private object MwTrayIconPainter : Painter() {
    override val intrinsicSize = Size(32f, 32f)
    override fun DrawScope.onDraw() {
        drawCircle(color = Color(0xFF2563EB))
        drawCircle(color = Color.White, radius = size.minDimension * 0.24f)
    }
}

private fun loadCompositeAppIconPainter(): Painter {
    return runCatching {
        val stream = DesktopAppController::class.java.classLoader.getResourceAsStream("icon.png")
            ?: File(DesktopDirs.appDir, "Icon.png").takeIf { it.exists() }?.inputStream()
        if (stream != null) {
            stream.use { s ->
                val img = ImageIO.read(s)
                if (img != null) return BitmapPainter(img.toComposeImageBitmap())
            }
        }
        MwTrayIconPainter
    }.getOrDefault(MwTrayIconPainter)
}

fun main() = application {
    val controller = remember { DesktopAppController() }
    val appIconPainter = remember { loadCompositeAppIconPainter() }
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
            icon = appIconPainter,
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
            icon = appIconPainter,
            title = "mwExtendedRoutes v${DesktopPlatform.appVersion}",
            state = rememberWindowState(width = 1040.dp, height = 720.dp)
        ) {
            DesktopAppRoot(controller)
        }
    }
}
