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
import java.awt.Frame
import java.awt.Image
import java.awt.Toolkit
import java.awt.Window
import java.io.File
import java.io.RandomAccessFile
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.channels.FileChannel
import java.nio.channels.FileLock
import javax.imageio.ImageIO
import javax.swing.SwingUtilities

/**
 * Защита от запуска нескольких экземпляров приложения (Windows / Linux).
 * Удерживает системную файловую блокировку ~/.mwExtendedRoutes/instance.lock и локальный
 * loopback-сокет 127.0.0.1:<port> (instance.port). При попытке открыть второй экземпляр
 * передаёт команду SHOW уже запущенному процессу (который разворачивает окно из трея/панели задач
 * и выводит его на передний план поверх всех окон), после чего второй процесс мгновенно завершается.
 */
object DesktopSingleInstanceGuard {
    private val lockFile: File by lazy { File(DesktopDirs.dataDir, "instance.lock") }
    private val portFile: File by lazy { File(DesktopDirs.dataDir, "instance.port") }

    @Volatile
    private var raf: RandomAccessFile? = null
    @Volatile
    private var fileChannel: FileChannel? = null
    @Volatile
    private var fileLock: FileLock? = null
    @Volatile
    private var serverSocket: ServerSocket? = null

    @Volatile
    var onActivateWindow: (() -> Unit)? = null
    @Volatile
    var onQuitRequested: (() -> Unit)? = null

    fun acquireOrForwardAndExit(args: Array<String>) {
        val replaceExisting = args.any { it.equals("--replace-instance", ignoreCase = true) }
        DesktopDirs.dataDir.mkdirs()

        if (replaceExisting) {
            sendIpcCommand("QUIT", timeoutMs = 500)
            val deadline = System.currentTimeMillis() + 5000L
            while (System.currentTimeMillis() < deadline) {
                if (tryAcquireFileLock()) {
                    startIpcServer()
                    return
                }
                Thread.sleep(100)
            }
            startIpcServer()
            return
        }

        // 1. Если активный экземпляр отвечает по loopback IPC (работает даже между обычным юзером и UAC Admin) —
        // он сам разворачивает своё окно на передний план, а текущий дубликат сразу закрывается.
        if (sendIpcCommand("SHOW", timeoutMs = 600)) {
            kotlin.system.exitProcess(0)
        }

        // 2. Пытаемся захватить эксклюзивный OS FileLock
        if (!tryAcquireFileLock()) {
            // Другой экземпляр прямо сейчас стартует — подождём появления порта и попросим его показать окно
            repeat(8) {
                Thread.sleep(100)
                if (sendIpcCommand("SHOW", timeoutMs = 400)) {
                    kotlin.system.exitProcess(0)
                }
            }
            kotlin.system.exitProcess(0)
        }

        // 3. Мы — единственный основной экземпляр: поднимаем локальный IPC-сервер активации окна
        startIpcServer()
    }

    private fun tryAcquireFileLock(): Boolean {
        return runCatching {
            val f = RandomAccessFile(lockFile, "rw")
            val ch = f.channel
            val lck = ch.tryLock()
            if (lck != null) {
                raf = f
                fileChannel = ch
                fileLock = lck
                true
            } else {
                runCatching { ch.close() }
                runCatching { f.close() }
                false
            }
        }.getOrDefault(false)
    }

    private fun sendIpcCommand(cmd: String, timeoutMs: Int): Boolean {
        val port = runCatching { portFile.takeIf { it.exists() }?.readText(Charsets.UTF_8)?.trim()?.toIntOrNull() }.getOrNull()
            ?: return false
        if (port !in 1024..65535) return false
        return runCatching {
            Socket().use { sock ->
                sock.soTimeout = timeoutMs
                sock.connect(InetSocketAddress(InetAddress.getByName("127.0.0.1"), port), timeoutMs)
                sock.getOutputStream().write((cmd + "\n").toByteArray(Charsets.UTF_8))
                sock.getOutputStream().flush()
                val resp = sock.getInputStream().bufferedReader(Charsets.UTF_8).readLine()?.trim().orEmpty()
                resp.startsWith("OK")
            }
        }.getOrDefault(false)
    }

    private fun startIpcServer() {
        runCatching {
            val srv = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))
            serverSocket = srv
            portFile.writeText(srv.localPort.toString(), Charsets.UTF_8)
            Thread({
                while (!srv.isClosed) {
                    val client = runCatching { srv.accept() }.getOrNull() ?: break
                    runCatching {
                        client.use { sock ->
                            sock.soTimeout = 1000
                            val line = sock.getInputStream().bufferedReader(Charsets.UTF_8).readLine()?.trim().orEmpty()
                            sock.getOutputStream().write("OK\n".toByteArray(Charsets.UTF_8))
                            sock.getOutputStream().flush()
                            when {
                                line.equals("SHOW", ignoreCase = true) -> {
                                    onActivateWindow?.invoke()
                                }
                                line.equals("QUIT", ignoreCase = true) -> {
                                    release()
                                    onQuitRequested?.invoke()
                                }
                            }
                        }
                    }
                }
            }, "mw-single-instance-ipc").apply {
                isDaemon = true
                start()
            }
        }
    }

    fun release() {
        runCatching { serverSocket?.close() }
        serverSocket = null
        runCatching { if (portFile.exists()) portFile.delete() }
        runCatching { fileLock?.release() }
        fileLock = null
        runCatching { fileChannel?.close() }
        fileChannel = null
        runCatching { raf?.close() }
        raf = null
    }
}

private fun forceWindowToForeground(w: Window) {
    runCatching {
        if (!w.isVisible) {
            w.isVisible = true
        }
        if (w is Frame) {
            // Снимаем состояние ICONIFIED (свёрнуто в панель задач), сохраняя MAXIMIZED_BOTH если было развёрнуто
            w.extendedState = w.extendedState and Frame.ICONIFIED.inv()
            if (w.state == Frame.ICONIFIED) {
                w.state = Frame.NORMAL
            }
        }
        // На Windows кратковременный импульс isAlwaysOnTop обходит блокировку ForegroundLockTimeout
        // и гарантированно выводит окно поверх всех остальных приложений
        val prevAlwaysOnTop = w.isAlwaysOnTop
        w.isAlwaysOnTop = true
        w.toFront()
        w.requestFocus()
        w.requestFocusInWindow()
        w.isAlwaysOnTop = prevAlwaysOnTop
    }
}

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

fun main(args: Array<String>) {
    // Блокируем запуск второго экземпляра: если приложение уже открыто или свёрнуто в трей/панель задач,
    // разворачиваем существующее окно на передний план и сразу завершаем дублирующий процесс.
    DesktopSingleInstanceGuard.acquireOrForwardAndExit(args)

    application {
        val controller = remember { DesktopAppController() }
        val trayIconPainter = remember { loadTrayIconPainter() }
        val windowIconPainter = remember { loadWindowFallbackPainter() }
        val multiResAwtIcons = remember { loadMultiResAwtIcons() }
        val launchedMinimized = remember {
            args.any { it.equals("--minimized", ignoreCase = true) || it.equals("--autostart", ignoreCase = true) }
        }
        var windowVisible by remember { mutableStateOf(!(launchedMinimized && isTraySupported)) }
        var activationSeq by remember { mutableIntStateOf(0) }
        val windowState = rememberWindowState(width = 1040.dp, height = 720.dp)
        var awtWindowRef by remember { mutableStateOf<Window?>(null) }
        val scope = rememberCoroutineScope()

        val restoreAndFocusWindow = remember {
            {
                SwingUtilities.invokeLater {
                    windowVisible = true
                    windowState.isMinimized = false
                    activationSeq++
                    awtWindowRef?.let { w -> forceWindowToForeground(w) }
                }
            }
        }

        DisposableEffect(Unit) {
            DesktopSingleInstanceGuard.onActivateWindow = { restoreAndFocusWindow() }
            DesktopSingleInstanceGuard.onQuitRequested = {
                SwingUtilities.invokeLater {
                    controller.shutdown()
                    DesktopSingleInstanceGuard.release()
                    exitApplication()
                }
            }
            val hook = Thread {
                DesktopSingleInstanceGuard.release()
                controller.shutdown()
            }
            Runtime.getRuntime().addShutdownHook(hook)
            onDispose {
                DesktopSingleInstanceGuard.onActivateWindow = null
                DesktopSingleInstanceGuard.onQuitRequested = null
                runCatching { Runtime.getRuntime().removeShutdownHook(hook) }
                DesktopSingleInstanceGuard.release()
                controller.shutdown()
            }
        }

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

        if (isTraySupported) {
            Tray(
                icon = trayIconPainter,
                tooltip = "mwExtendedRoutes — ${controller.statusText}",
                onAction = { restoreAndFocusWindow() },
                menu = {
                    Item(if (windowVisible && !windowState.isMinimized) "Свернуть в трей" else "Открыть окно") {
                        if (windowVisible && !windowState.isMinimized) {
                            windowVisible = false
                        } else {
                            restoreAndFocusWindow()
                        }
                    }
                    Separator()
                    Item(if (controller.running) "Остановить маршрутизатор" else "Запустить маршрутизатор") {
                        scope.launch(Dispatchers.IO) {
                            if (controller.running) controller.stopAll() else controller.startAll()
                        }
                    }
                    Separator()
                    Item("Выход") {
                        DesktopSingleInstanceGuard.release()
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
                        DesktopSingleInstanceGuard.release()
                        controller.shutdown()
                        exitApplication()
                    }
                },
                icon = windowIconPainter,
                title = "mwExtendedRoutes v${DesktopPlatform.appVersion}",
                state = windowState
            ) {
                LaunchedEffect(window, activationSeq) {
                    awtWindowRef = window
                    DesktopMiddleMouseAutoScroller.attachWindow(window)
                    window.minimumSize = java.awt.Dimension(360, 540)
                    if (multiResAwtIcons.isNotEmpty()) {
                        window.iconImages = multiResAwtIcons
                    }
                    if (activationSeq > 0) {
                        windowState.isMinimized = false
                        SwingUtilities.invokeLater {
                            forceWindowToForeground(window)
                        }
                    }
                }
                DesktopAppRoot(controller)
            }
        }
    }
}
