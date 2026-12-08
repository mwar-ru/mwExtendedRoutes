package ru.mwar.extendedroutes.desktop

import androidx.compose.runtime.*
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.awt.Image
import java.awt.Toolkit
import java.io.File
import javax.imageio.ImageIO

private object MwTrayIconPainter : Painter() {
    override val intrinsicSize = Size(32f, 32f)
    override fun DrawScope.onDraw() {
        drawCircle(color = Color(0xFF2563EB))
        drawCircle(color = Color.White, radius = size.minDimension * 0.24f)
    }
}

private fun loadResourceImage(name: String): java.awt.image.BufferedImage? = runCatching {
    DesktopAppController::class.java.classLoader.getResourceAsStream(name)?.use { ImageIO.read(it) }
}.getOrNull()

/**
 * Загружает полный стек пред-отфильтрованных мипмапов (16..256px), созданных через Mitchell-Netravali
 * в линейном sRGB пространстве. Windows/Linux подбирает точный размер под текущий DPI (100%..200%)
 * без грубого даунскейла на лету.
 */
private fun loadMultiResAwtIcons(): List<Image> {
    val sizes = listOf(16, 20, 24, 32, 40, 48, 64, 96, 128, 256)
    val imgs = sizes.mapNotNull { sz -> loadResourceImage("icon-$sz.png") }
    if (imgs.isNotEmpty()) return imgs
    val fallback = loadResourceImage("icon.png")
        ?: runCatching { File(DesktopDirs.appDir, "Icon.png").takeIf { it.exists() }?.let { ImageIO.read(it) } }.getOrNull()
    return if (fallback != null) listOf(fallback) else emptyList()
}

private fun loadTrayIconPainter(): Painter {
    return runCatching {
        val dpi = runCatching { Toolkit.getDefaultToolkit().screenResolution }.getOrDefault(96)
        val trayTarget = when {
            dpi >= 180 -> 32
            dpi >= 136 -> 24
            dpi >= 112 -> 20
            else -> 16
        }
        val img = loadResourceImage("icon-$trayTarget.png")
            ?: loadResourceImage("icon-32.png")
            ?: loadResourceImage("icon.png")
            ?: File(DesktopDirs.appDir, "Icon.png").takeIf { it.exists() }?.let { ImageIO.read(it) }
        if (img != null) return BitmapPainter(img.toComposeImageBitmap(), filterQuality = FilterQuality.High)
        MwTrayIconPainter
    }.getOrDefault(MwTrayIconPainter)
}

private fun loadWindowFallbackPainter(): Painter {
    return runCatching {
        val img = loadResourceImage("icon-64.png")
            ?: loadResourceImage("icon-48.png")
            ?: loadResourceImage("icon.png")
        if (img != null) return BitmapPainter(img.toComposeImageBitmap(), filterQuality = FilterQuality.High)
        MwTrayIconPainter
    }.getOrDefault(MwTrayIconPainter)
}

fun main(args: Array<String>) = application {
    val controller = remember { DesktopAppController() }
    val trayIconPainter = remember { loadTrayIconPainter() }
    val windowIconPainter = remember { loadWindowFallbackPainter() }
    val multiResAwtIcons = remember { loadMultiResAwtIcons() }
    val launchedMinimized = remember {
        args.any { it.equals("--minimized", ignoreCase = true) || it.equals("--autostart", ignoreCase = true) }
    }
    var windowVisible by remember { mutableStateOf(!(launchedMinimized && isTraySupported)) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            val s = controller.settings
            if (s.autoStartRouter && !controller.running) {
                controller.startAll()
            } else {
                if (s.tgWsEnabled && !controller.tgWsRunning) {
                    controller.syncTgWs(s)
                }
                if (s.zapretEnabled && !controller.zapretRunning) {
                    controller.syncZapret(s)
                }
            }
            DesktopUpdateManager.checkLatestRelease().onSuccess { info ->
                controller.releaseInfo = info
            }
        }
    }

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
            icon = trayIconPainter,
            tooltip = "mwExtendedRoutes — ${controller.statusText}",
            onAction = { windowVisible = true },
            menu = {
                Item(if (windowVisible) "Свернуть в трей" else "Открыть окно") {
                    windowVisible = !windowVisible
                }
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
            icon = windowIconPainter,
            title = "mwExtendedRoutes v${DesktopPlatform.appVersion}",
            state = rememberWindowState(width = 1040.dp, height = 720.dp)
        ) {
            LaunchedEffect(Unit) {
                window.minimumSize = java.awt.Dimension(360, 540)
                if (multiResAwtIcons.isNotEmpty()) {
                    window.iconImages = multiResAwtIcons
                }
            }
            DesktopAppRoot(controller)
        }
    }
}
