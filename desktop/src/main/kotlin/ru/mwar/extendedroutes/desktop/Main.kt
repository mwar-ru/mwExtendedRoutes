package ru.mwar.extendedroutes.desktop

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.*
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt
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
import java.util.Locale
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

        // 1. Сначала мгновенно пытаемся захватить эксклюзивный OS FileLock (<1 мс):
        // при обычном запуске и после сбоя это полностью исключает ожидание таймаута мёртвого порта.
        if (tryAcquireFileLock()) {
            runCatching { if (portFile.exists()) portFile.delete() }
            startIpcServer()
            return
        }

        // 2. Файл занят активным экземпляром — просим его показать окно по loopback IPC
        // (работает даже между обычным пользователем и UAC Admin).
        if (sendIpcCommand("SHOW", timeoutMs = 600)) {
            kotlin.system.exitProcess(0)
        }

        // 3. Другой экземпляр прямо сейчас стартует — подождём появления порта и попросим его показать окно
        repeat(8) {
            Thread.sleep(100)
            if (sendIpcCommand("SHOW", timeoutMs = 400)) {
                kotlin.system.exitProcess(0)
            }
        }
        kotlin.system.exitProcess(0)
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

private val DESKTOP_ICON_MIPMAP_SIZES = listOf(16, 20, 24, 28, 30, 32, 36, 40, 48, 64, 72, 96, 128, 256)

/**
 * Состояния подключения для динамической подсветки иконки системного трея на ПК:
 * - НЕ уменьшая саму иконку, рисует мягкое свечение по её контуру (переходящее в полную прозрачность)
 * - и одновременно окрашивает внутреннюю часть шилдика в левой нижней четверти этим же цветом,
 *   оставляя фирменный фиолетовый контур (#8924C4) вокруг шилдика.
 */
enum class DesktopTrayConnectionState(
    val colorRgb: Int,
    val label: String
) {
    TUN_FAKE_IP(0x8924C4, "Подключено · TUN · fake-ip"),
    TUN_REDIR_HOST(0x00B4D8, "Подключено · TUN · redir-host"),
    SYS_PROXY_FAKE_IP(0x10B981, "Подключено · Системный прокси · fake-ip"),
    SYS_PROXY_REDIR_HOST(0xF59E0B, "Подключено · Системный прокси · redir-host"),
    STANDALONE_ONLY(0x2AABEE, "Вспомогательные службы (ByeDPI / TG-WS)"),
    DISCONNECTED(0x788296, "Отключено"),
    ERROR(0xEF4444, "Ошибка");

    companion object {
        fun resolve(controller: DesktopAppController): DesktopTrayConnectionState {
            val s = controller.settings
            val st = controller.statusText
            val hasError = st.contains("Ошибка", ignoreCase = true) ||
                st.contains("сбой", ignoreCase = true) ||
                (controller.bannerText.isNotBlank() && !controller.running)
            if (hasError) return ERROR
            if (!controller.running) {
                return if (controller.zapretRunning || controller.tgWsRunning) {
                    STANDALONE_ONLY
                } else {
                    DISCONNECTED
                }
            }
            return when (s.trafficMode) {
                DesktopTrafficMode.TUN -> {
                    if (s.dnsEnhancedMode == DesktopDnsEnhancedMode.FAKE_IP) TUN_FAKE_IP else TUN_REDIR_HOST
                }
                DesktopTrafficMode.SYSTEM_PROXY -> {
                    if (s.dnsEnhancedMode == DesktopDnsEnhancedMode.FAKE_IP) SYS_PROXY_FAKE_IP else SYS_PROXY_REDIR_HOST
                }
            }
        }
    }
}

private object MwTrayIconPainter : Painter() {
    override val intrinsicSize = Size(32f, 32f)
    override fun DrawScope.onDraw() {
        drawCircle(color = Color(0xFF8924C4))
        drawCircle(color = Color.White, radius = size.minDimension * 0.24f)
    }
}

private fun loadResourceImage(name: String): java.awt.image.BufferedImage? = runCatching {
    DesktopAppController::class.java.classLoader.getResourceAsStream(name)?.use { ImageIO.read(it) }
}.getOrNull()

/**
 * Загружает полный стек из 14 пред-отфильтрованных мипмапов (16..256px), созданных через Lanczos-3
 * + 4x SSAA векторный шилдик #8924C4. Windows/Linux подбирает точный размер под текущий DPI (100%..300%)
 * для панели задач, заголовка окна и Alt-Tab без замыливания и искажений.
 */
/**
 * Быстрая загрузка только 2 базовых иконок (32px + 48px) для мгновенного старта окна и трея (< 2 мс).
 * Полный стек мипмапов (16..256px) догружается асинхронно на Dispatchers.IO уже после первого кадра.
 */
private fun loadFastStartupAwtIcons(): Map<Int, java.awt.image.BufferedImage> {
    val map = LinkedHashMap<Int, java.awt.image.BufferedImage>(2)
    for (sz in listOf(32, 48)) {
        val img = loadResourceImage("icon-$sz.png")
        if (img != null) map[sz] = img
    }
    if (map.isNotEmpty()) return map
    return loadBaseRawAwtIcons(maxSize = 64)
}

private fun loadBaseRawAwtIcons(
    maxSize: Int = Int.MAX_VALUE,
    existing: Map<Int, java.awt.image.BufferedImage> = emptyMap()
): Map<Int, java.awt.image.BufferedImage> {
    val map = LinkedHashMap<Int, java.awt.image.BufferedImage>(existing)
    for (sz in DESKTOP_ICON_MIPMAP_SIZES) {
        if (sz > maxSize || map.containsKey(sz)) continue
        val img = loadResourceImage("icon-$sz.png")
        if (img != null) {
            map[sz] = img
        }
    }
    if (map.isNotEmpty()) return map
    val fallback = loadResourceImage("icon.png")
        ?: runCatching { File(DesktopDirs.appDir, "Icon.png").takeIf { it.exists() }?.let { ImageIO.read(it) } }.getOrNull()
    if (fallback != null) {
        map[fallback.width] = fallback
    }
    return map
}

/**
 * Строит вариант иконки для системного трея БЕЗ уменьшения базовой иконки:
 * 1) Мягкая контурная подсветка цветом состояния, повторяющая точный силуэт (альфа-канал) иконки
 *    и плавно переходящая в полную прозрачность к краям и вовнутрь.
 * 2) Векторный шилдик в левой нижней четверти в 4x SSAA: снаружи сохраняется небольшой фирменный
 *    фиолетовый контур (#8924C4), а внутренняя заливка шилдика окрашивается тем же цветом состояния
 *    с чёткой белой галочкой поверх.
 */
private fun renderTrayIconWithContourAndBadge(
    baseImg: java.awt.image.BufferedImage,
    stateColorRgb: Int,
    isDarkTheme: Boolean = true
): java.awt.image.BufferedImage {
    val w = baseImg.width
    val h = baseImg.height
    val srcPixels = IntArray(w * h)
    baseImg.getRGB(0, 0, w, h, srcPixels, 0, w)

    val rawR = (stateColorRgb ushr 16) and 0xFF
    val rawG = (stateColorRgb ushr 8) and 0xFF
    val rawB = stateColorRgb and 0xFF
    // В светлой теме слегка углубляем оттенок контура и бейджа для высокого контраста на светлой панели задач
    val themeScale = if (isDarkTheme) 1.0f else 0.72f
    val cR = (rawR * themeScale).roundToInt().coerceIn(0, 255)
    val cG = (rawG * themeScale).roundToInt().coerceIn(0, 255)
    val cB = (rawB * themeScale).roundToInt().coerceIn(0, 255)

    // 1. Вычисляем мягкое контурное свечение на основе градиента альфа-канала иконки
    val radius = (w * 0.14).roundToInt().coerceIn(2, 12)
    val radF = radius.toDouble()
    val alphaArr = FloatArray(w * h) { i -> ((srcPixels[i] ushr 24) and 0xFF) / 255f }
    val outPixels = IntArray(w * h)

    for (y in 0 until h) {
        val rowOff = y * w
        for (x in 0 until w) {
            val idx = rowOff + x
            val aCenter = alphaArr[idx]
            var maxOutside = 0f
            var maxInside = 0f

            val yMin = (y - radius).coerceAtLeast(0)
            val yMax = (y + radius).coerceAtMost(h - 1)
            val xMin = (x - radius).coerceAtLeast(0)
            val xMax = (x + radius).coerceAtMost(w - 1)

            for (ny in yMin..yMax) {
                val dy = (ny - y).toDouble()
                val nRow = ny * w
                for (nx in xMin..xMax) {
                    val dx = (nx - x).toDouble()
                    val dist = kotlin.math.sqrt(dx * dx + dy * dy)
                    if (dist > radF) continue
                    // Плавное затухание в полную прозрачность (smooth cubic falloff)
                    val t = (1.0 - dist / radF).coerceIn(0.0, 1.0)
                    val falloff = (t * t * (3.0 - 2.0 * t)).toFloat()
                    val nA = alphaArr[nRow + nx]
                    val inContrib = nA * falloff
                    if (inContrib > maxInside) maxInside = inContrib
                    val outContrib = (1f - nA) * falloff
                    if (outContrib > maxOutside) maxOutside = outContrib
                }
            }
            // Внешние прозрачные края вокруг силуэта получают мягкое свечение наружу до полной прозрачности,
            // а внутренний край силуэта — мягкий переход подсветки вдоль самого контура без уменьшения иконки.
            val outerGlow = ((1f - aCenter) * maxInside * 0.92f).coerceIn(0f, 1f)
            val innerRim = (aCenter * maxOutside * 0.68f).coerceIn(0f, 1f)

            val srcArgb = srcPixels[idx]
            val sR = (srcArgb ushr 16) and 0xFF
            val sG = (srcArgb ushr 8) and 0xFF
            val sB = srcArgb and 0xFF

            // Смешиваем оригинальный пиксель (с мягким внутренним ободком контура) поверх внешнего ореола
            val rimMix = innerRim
            val bodyR = (sR * (1f - rimMix) + cR * rimMix).roundToInt().coerceIn(0, 255)
            val bodyG = (sG * (1f - rimMix) + cG * rimMix).roundToInt().coerceIn(0, 255)
            val bodyB = (sB * (1f - rimMix) + cB * rimMix).roundToInt().coerceIn(0, 255)

            val outA = (aCenter + outerGlow * (1f - aCenter)).coerceIn(0f, 1f)
            val aByte = (outA * 255f + 0.5f).toInt().coerceIn(0, 255)
            if (aByte <= 0) {
                outPixels[idx] = 0
            } else {
                val bodyW = aCenter / outA
                val glowW = (outerGlow * (1f - aCenter)) / outA
                val rByte = (bodyR * bodyW + cR * glowW).roundToInt().coerceIn(0, 255)
                val gByte = (bodyG * bodyW + cG * glowW).roundToInt().coerceIn(0, 255)
                val bByte = (bodyB * bodyW + cB * glowW).roundToInt().coerceIn(0, 255)
                outPixels[idx] = (aByte shl 24) or (rByte shl 16) or (gByte shl 8) or bByte
            }
        }
    }

    val glowingBase = java.awt.image.BufferedImage(w, h, java.awt.image.BufferedImage.TYPE_INT_ARGB)
    glowingBase.setRGB(0, 0, w, h, outPixels, 0, w)

    // 2. Перерисовываем векторный шилдик в левой нижней четверти в 4x SSAA:
    // оставляем фирменный фиолетовый контур (#8924C4) вокруг шилдика, а внутри заливаем цветом состояния.
    val ssFactor = if (w <= 128) 4 else 2
    val ssSize = w * ssFactor
    val k = ssSize / 1024.0
    fun qx(vx: Double): Double = (256.0 + (vx - 54.0) * 6.55) * k
    fun qy(vy: Double): Double = (520.0 + (vy - 18.0) * 6.55) * k

    fun buildShieldPath(insetUnits: Double): java.awt.geom.GeneralPath {
        val cx = 54.0
        val cy = 55.5
        val scale = ((30.0 - insetUnits) / 30.0).coerceIn(0.45, 1.0)
        fun sx(vx: Double) = qx(cx + (vx - cx) * scale)
        fun sy(vy: Double) = qy(cy + (vy - cy) * scale)
        return java.awt.geom.GeneralPath().apply {
            moveTo(sx(54.0), sy(18.0))
            lineTo(sx(84.0), sy(30.0))
            lineTo(sx(84.0), sy(54.0))
            curveTo(sx(84.0), sy(73.0), sx(71.0), sy(87.0), sx(54.0), sy(93.0))
            curveTo(sx(37.0), sy(87.0), sx(24.0), sy(73.0), sx(24.0), sy(54.0))
            lineTo(sx(24.0), sy(30.0))
            closePath()
        }
    }

    val outerShield = buildShieldPath(0.0)
    // Внутренняя область шилдика (оставляет аккуратный фиолетовый ободок #8924C4 по периметру шилдика)
    val innerShield = buildShieldPath(4.6)
    val checkPath = java.awt.geom.GeneralPath().apply {
        moveTo(qx(40.0), qy(56.0))
        lineTo(qx(50.0), qy(66.0))
        lineTo(qx(70.0), qy(44.0))
        lineTo(qx(65.5), qy(39.5))
        lineTo(qx(50.0), qy(57.0))
        lineTo(qx(44.5), qy(51.5))
        closePath()
    }

    val badgeHighRes = java.awt.image.BufferedImage(ssSize, ssSize, java.awt.image.BufferedImage.TYPE_INT_ARGB)
    run {
        val g = badgeHighRes.createGraphics()
        g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON)
        g.setRenderingHint(java.awt.RenderingHints.KEY_RENDERING, java.awt.RenderingHints.VALUE_RENDER_QUALITY)
        g.setRenderingHint(java.awt.RenderingHints.KEY_STROKE_CONTROL, java.awt.RenderingHints.VALUE_STROKE_PURE)

        // Внешний фиолетовый корпус шилдика (#8924C4)
        val baseViolet = java.awt.Color(0x89, 0x24, 0xC4)
        g.color = baseViolet
        g.fill(outerShield)
        g.stroke = java.awt.BasicStroke((9.0 * k).toFloat().coerceAtLeast(1.2f), java.awt.BasicStroke.CAP_ROUND, java.awt.BasicStroke.JOIN_ROUND)
        g.draw(outerShield)

        // Внутренняя заливка шилдика цветом текущего режима подключения
        val stateAwtColor = java.awt.Color(cR, cG, cB)
        g.color = stateAwtColor
        g.fill(innerShield)

        // Белая галочка поверх
        val checkBoost = if (w <= 24) 11.0 else if (w <= 40) 7.5 else 4.5
        g.color = java.awt.Color.WHITE
        g.fill(checkPath)
        g.stroke = java.awt.BasicStroke((checkBoost * k).toFloat().coerceAtLeast(1.0f), java.awt.BasicStroke.CAP_ROUND, java.awt.BasicStroke.JOIN_ROUND)
        g.draw(checkPath)
        g.dispose()
    }

    // Линейный даунсемплинг 4x SSAA шилдика в размер мипмапа
    val badgeScaled = java.awt.image.BufferedImage(w, h, java.awt.image.BufferedImage.TYPE_INT_ARGB)
    run {
        val gB = badgeScaled.createGraphics()
        gB.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BILINEAR)
        gB.setRenderingHint(java.awt.RenderingHints.KEY_RENDERING, java.awt.RenderingHints.VALUE_RENDER_QUALITY)
        gB.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON)
        gB.drawImage(badgeHighRes, 0, 0, w, h, null)
        gB.dispose()
    }

    val gOut = glowingBase.createGraphics()
    gOut.composite = java.awt.AlphaComposite.SrcOver
    gOut.drawImage(badgeScaled, 0, 0, null)
    gOut.dispose()
    return glowingBase
}

/**
 * Ленивый адаптивный Painter для системного трея: рендерит 4x SSAA + контурное свечение ТОЛЬКО для того
 * физического размера (например, 16/24/32px), который реально запросила ОС в onDraw(), вместо 10-кратного
 * синхронного рендера всех мипмапов на EDT при запуске и смене состояния.
 */
private class LazyMultiResTrayIconPainter(
    private val rawBySizeProvider: () -> Map<Int, java.awt.image.BufferedImage>,
    private val stateColorRgb: Int,
    private val isDarkTheme: Boolean
) : Painter() {
    private val renderedCache = java.util.concurrent.ConcurrentHashMap<Int, ImageBitmap>()

    override val intrinsicSize: Size
        get() {
            val maxSz = rawBySizeProvider().keys.maxOrNull() ?: 32
            return Size(maxSz.toFloat(), maxSz.toFloat())
        }

    override fun DrawScope.onDraw() {
        val rawMap = rawBySizeProvider()
        val sortedSizes = rawMap.keys.sorted()
        val dw = size.width.roundToInt().coerceAtLeast(1)
        val dh = size.height.roundToInt().coerceAtLeast(1)
        val targetPx = maxOf(dw, dh)
        val bestSize = sortedSizes.firstOrNull { it >= targetPx } ?: sortedSizes.lastOrNull()
        val bmp = bestSize?.let { sz ->
            renderedCache.computeIfAbsent(sz) {
                val raw = rawMap[sz]!!
                renderTrayIconWithContourAndBadge(raw, stateColorRgb, isDarkTheme).toComposeImageBitmap()
            }
        }
        if (bmp != null) {
            val exactMatch = bmp.width == dw && bmp.height == dh
            drawImage(
                image = bmp,
                dstOffset = IntOffset.Zero,
                dstSize = IntSize(dw, dh),
                filterQuality = if (exactMatch) FilterQuality.None else FilterQuality.High
            )
        } else {
            drawCircle(color = Color(0xFF8924C4))
            drawCircle(color = Color.White, radius = size.minDimension * 0.24f)
        }
    }
}

private class LazyTrayPainterCache(
    initialRawIcons: Map<Int, java.awt.image.BufferedImage>
) {
    @Volatile
    private var traySubset: Map<Int, java.awt.image.BufferedImage> =
        initialRawIcons.filterKeys { it <= 64 }.ifEmpty { initialRawIcons }
    private val cache = mutableMapOf<Pair<DesktopTrayConnectionState, Boolean>, Painter>()

    fun updateRawIcons(allIcons: Map<Int, java.awt.image.BufferedImage>) {
        val next = allIcons.filterKeys { it <= 64 }.ifEmpty { allIcons }
        if (next.size > traySubset.size) {
            traySubset = next
        }
    }

    fun painterFor(state: DesktopTrayConnectionState, isDarkTheme: Boolean): Painter {
        if (traySubset.isEmpty()) return MwTrayIconPainter
        return cache.getOrPut(state to isDarkTheme) {
            LazyMultiResTrayIconPainter(
                rawBySizeProvider = { traySubset },
                stateColorRgb = state.colorRgb,
                isDarkTheme = isDarkTheme
            )
        }
    }
}

fun main(args: Array<String>) {
    // Запускаем фоновую проверку прав администратора с первых миллисекунд, не блокируя старт
    DesktopPlatform.prefetchAdminAsync()
    // Гарантируем честный Per-Monitor HiDPI и субпиксельное сглаживание шрифтов ДО инициализации AWT/Skiko
    System.setProperty("sun.java2d.dpiaware", "true")
    System.setProperty("sun.java2d.uiScale.enabled", "true")
    System.setProperty("awt.useSystemAAFontSettings", "lcd")
    System.setProperty("swing.aatext", "true")
    val earlySettings = runCatching { DesktopSettingsStore.load() }.getOrElse { DesktopSettings() }
    runCatching {
        val api = earlySettings.renderApi.uppercase(Locale.US)
        DesktopPlatform.bootRenderApi = if (api in setOf("AUTO", "OPENGL", "SOFTWARE_FAST", "DIRECT3D")) api else "AUTO"
        if (api in setOf("OPENGL", "SOFTWARE_FAST", "DIRECT3D") && System.getProperty("skiko.renderApi").isNullOrBlank()) {
            System.setProperty("skiko.renderApi", api)
        }
    }

    // Инициализируем безлимитное логирование последней сессии (logs/session-warns.log и logs/session-errors.log)
    DesktopSessionLogger.init()

    // Блокируем запуск второго экземпляра: если приложение уже открыто или свёрнуто в трей/панель задач,
    // разворачиваем существующее окно на передний план и сразу завершаем дублирующий процесс.
    DesktopSingleInstanceGuard.acquireOrForwardAndExit(args)

    val launchedMinimized = args.any { it.equals("--minimized", ignoreCase = true) }
    val launchedFromAutostart = args.any { it.equals("--autostart", ignoreCase = true) } || launchedMinimized
    val resumeRouterOnLaunch = args.any { it.equals("--resume-router", ignoreCase = true) }
    val willAutoStartRouter = earlySettings.autoStartRouter || resumeRouterOnLaunch

    // Создаём контроллер ОДИН раз (без повторного чтения settings.json).
    val controller = DesktopAppController(initialSettings = earlySettings)

    // Если во время тихого старта бэкенда пользователь снова откроет ярлык — запоминаем, чтобы сразу показать окно
    val pendingRestoreOnUiReady = java.util.concurrent.atomic.AtomicBoolean(false)
    DesktopSingleInstanceGuard.onActivateWindow = {
        pendingRestoreOnUiReady.set(true)
    }
    DesktopSingleInstanceGuard.onQuitRequested = {
        DesktopSingleInstanceGuard.release()
        controller.shutdown()
        DesktopSessionLogger.close()
        kotlin.system.exitProcess(0)
    }
    val earlyShutdownHook = Thread {
        DesktopSingleInstanceGuard.release()
        controller.shutdown()
        DesktopSessionLogger.close()
    }
    Runtime.getRuntime().addShutdownHook(earlyShutdownHook)

    // Приоритетный старт бэкенда и VPN в тихом headless-режиме ДО инициализации AWT/Swing/Skiko/трея/окна:
    // используется и при автозагрузке Windows, и при штатном запуске, если включено автовключение VPN.
    if (willAutoStartRouter) {
        val prevPriority = Thread.currentThread().priority
        runCatching { Thread.currentThread().priority = Thread.MAX_PRIORITY }
        controller.addLog("INFO", "Router", "Приоритетный старт бэкенда (UI/трей загрузятся после поднятия VPN)...")
        val backendThread = Thread({
            runCatching {
                controller.ensureProxyPatchesLoadedForStartup()
                if (launchedFromAutostart) {
                    val t0 = System.currentTimeMillis()
                    controller.addLog("INFO", "Router", "Автозапуск с ОС: быстрая проверка готовности сети...")
                    val netReady = DesktopPlatform.waitForNetworkReady(15_000L)
                    if (netReady && System.currentTimeMillis() - t0 > 200L) {
                        Thread.sleep(250L)
                    }
                }
                if (!controller.running) {
                    controller.startAll()
                }
            }.onFailure { err ->
                controller.addLog("ERROR", "Router", "Ошибка приоритетного старта бэкенда: ${err.message}")
            }
        }, "mw-priority-backend-start").apply {
            isDaemon = true
            priority = Thread.MAX_PRIORITY
            start()
        }
        // Ждём завершения запуска бэкенда (с защитным лимитом, чтобы UI всё равно поднялся при зависании драйвера)
        runCatching { backendThread.join(25_000L) }
        runCatching { Thread.currentThread().priority = prevPriority }
    }

    // Отложенная подгрузка остальных сторов (история/подписки/очистка) выполняется уже после старта VPN
    controller.hydrateDeferredStoresAsync()

    // На Linux задаём WM_CLASS только перед инициализацией AWT/Swing окна (чтобы не грузить Toolkit раньше бэкенда)
    DesktopLinuxMenuIntegration.initWmClass()

    application {
        // Синхронно грузим только 2 крошечные иконки (32/48px, <2 мс); весь 14-уровневый стек подтянется асинхронно
        val fastRawIcons = remember { loadFastStartupAwtIcons() }
        var fullRawIcons by remember { mutableStateOf(fastRawIcons) }
        val trayPainterCache = remember { LazyTrayPainterCache(fastRawIcons) }
        val multiResAwtIcons: List<Image> = remember(fullRawIcons) { fullRawIcons.values.toList() }
        val currentTrayState = DesktopTrayConnectionState.resolve(controller)
        val trayDarkTheme = when (controller.settings.themeMode) {
            DesktopThemeMode.DARK -> true
            DesktopThemeMode.LIGHT -> false
            DesktopThemeMode.SYSTEM -> isSystemInDarkTheme()
        }
        val trayIconPainter = remember(trayPainterCache, currentTrayState, trayDarkTheme) {
            trayPainterCache.painterFor(currentTrayState, trayDarkTheme)
        }
        var windowVisible by remember {
            mutableStateOf(pendingRestoreOnUiReady.get() || !(launchedMinimized && isTraySupported))
        }
        var activationSeq by remember { mutableIntStateOf(if (pendingRestoreOnUiReady.getAndSet(false)) 1 else 0) }
        val windowState = rememberWindowState(width = 1040.dp, height = 720.dp)
        var awtWindowRef by remember { mutableStateOf<Window?>(null) }
        val scope = rememberCoroutineScope()

        LaunchedEffect(windowVisible) {
            val targetMax = if (windowVisible) Int.MAX_VALUE else 64
            if (fullRawIcons.size < (if (windowVisible) DESKTOP_ICON_MIPMAP_SIZES.size else 10)) {
                val expanded = withContext(Dispatchers.IO) {
                    loadBaseRawAwtIcons(maxSize = targetMax, existing = fullRawIcons)
                }
                if (expanded.size > fullRawIcons.size) {
                    trayPainterCache.updateRawIcons(expanded)
                    fullRawIcons = expanded
                }
            }
        }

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
            runCatching { Runtime.getRuntime().removeShutdownHook(earlyShutdownHook) }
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
                DesktopSessionLogger.close()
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
                if (!willAutoStartRouter) {
                    // Убираем возможные осиротевшие ciadpi.exe с прошлого запуска, если маршрутизатор не запущен
                    controller.byeDpiManager.stop()
                    controller.byeDpiRunning = false
                    controller.byeDpiStatus = when {
                        !s.byeDpiEnabled -> "Отключён"
                        s.isZapretActiveStrategy -> "Неактивен (выбрана стратегия Zapret)"
                        else -> "Готов (запустится с маршрутизатором · :${s.byeDpiPort})"
                    }
                    if (s.tgWsEnabled && !controller.tgWsRunning) {
                        controller.syncTgWs(s)
                    }
                    if (s.byeDpiEnabled && s.isZapretActiveStrategy && !controller.zapretRunning) {
                        controller.syncZapret(s)
                    }
                }
                // Отдаём приоритет первому кадру интерфейса перед фоновым обслуживанием (проверка обновлений, автозапуск, GeoDB)
                delay(1400L)
                DesktopLinuxMenuIntegration.ensureInstalled { lvl, msg ->
                    controller.addLog(lvl, "Linux", msg)
                }
                DesktopAutoStartManager.upgradeExistingTaskPriorityIfAdmin()?.let { msg ->
                    controller.addLog("INFO", "Autostart", "Задача автозапуска Windows обновлена до высокого приоритета: $msg")
                }
                controller.refreshModuleVersions()
                val geoDays = s.geoAutoUpdateDays
                if (geoDays > 0) {
                    val nowMs = System.currentTimeMillis()
                    val intervalMs = geoDays.toLong() * 86_400_000L
                    if (nowMs - s.geoLastUpdatedMs >= intervalMs) {
                        controller.addLog("INFO", "GeoDB", "Автообновление Geo-баз (раз в $geoDays дн.)...")
                        DesktopStoreManager.updateGeoDatabases {}.fold(
                            onSuccess = {
                                controller.updateSettings(controller.settings.copy(geoLastUpdatedMs = System.currentTimeMillis()))
                                controller.addLog("INFO", "GeoDB", "Geo-базы автоматически обновлены")
                            },
                            onFailure = { err ->
                                controller.addLog("WARN", "GeoDB", "Автообновление Geo-баз не удалось (старые базы сохранены): ${err.message}")
                            }
                        )
                    }
                }
                val subsHours = s.subsAutoUpdateHours
                if (subsHours > 0) {
                    val nowMs = System.currentTimeMillis()
                    val intervalMs = subsHours.toLong() * 3_600_000L
                    val currentSubs = controller.subscriptions.ifEmpty { DesktopStoreManager.loadSubscriptions() }
                    val dueSubs = currentSubs.filter { it.url.isNotBlank() && (nowMs - it.lastUpdated >= intervalMs) }
                    if (dueSubs.isNotEmpty()) {
                        controller.addLog("INFO", "Subs", "Автообновление подписок (${dueSubs.size}, интервал $subsHours ч)...")
                        var curYaml = controller.configYaml
                        var nextSubs = currentSubs
                        var okCnt = 0
                        for (sub in dueSubs) {
                            DesktopStoreManager.fetchAndMergeSubscription(sub, curYaml).fold(
                                onSuccess = { applied ->
                                    curYaml = applied.mergedYaml
                                    nextSubs = nextSubs.map { if (it.id == sub.id) applied.subscription else it }
                                    okCnt++
                                },
                                onFailure = { err ->
                                    nextSubs = nextSubs.map {
                                        if (it.id == sub.id) it.copy(lastError = err.message ?: "Ошибка") else it
                                    }
                                    controller.addLog("WARN", "Subs", "Автообновление «${sub.name}» не удалось: ${err.message}")
                                }
                            )
                        }
                        controller.subscriptions = nextSubs
                        DesktopStoreManager.saveSubscriptions(nextSubs)
                        if (okCnt > 0) {
                            controller.saveConfigYaml(curYaml, "Автообновление подписок ($okCnt)")
                            controller.addLog("INFO", "Subs", "Автоматически обновлено подписок: $okCnt")
                            if (controller.running) controller.reloadIfRunning()
                        }
                    }
                }
            }
        }

        if (isTraySupported) {
            Tray(
                icon = trayIconPainter,
                tooltip = "mwExtendedRoutes — ${currentTrayState.label} (${controller.statusText})",
                onAction = { restoreAndFocusWindow() },
                menu = {
                    val st = controller.settings
                    Item("Режим: ${currentTrayState.label}") {
                        restoreAndFocusWindow()
                    }
                    Separator()
                    Item(if (windowVisible && !windowState.isMinimized) "Свернуть в трей" else "Открыть окно") {
                        if (windowVisible && !windowState.isMinimized) {
                            windowVisible = false
                        } else {
                            restoreAndFocusWindow()
                        }
                    }
                    Item(if (controller.running) "Остановить маршрутизатор" else "Запустить маршрутизатор") {
                        scope.launch(Dispatchers.IO) {
                            if (controller.running) controller.stopAll() else controller.startAll()
                        }
                    }
                    Separator()
                    Menu("Маршрутизация (${st.routingMode.label})") {
                        DesktopRoutingMode.entries.forEach { rm ->
                            val prefix = if (st.routingMode == rm) "✓ " else "   "
                            Item("$prefix${rm.label}") {
                                val next = controller.settings.copy(routingMode = rm)
                                controller.updateSettings(next)
                                if (controller.running) {
                                    scope.launch(Dispatchers.IO) { controller.reloadIfRunning() }
                                }
                            }
                        }
                    }
                    if (controller.profiles.size > 1) {
                        val activeProf = controller.profiles.firstOrNull { it.id == st.activeProfileId }
                        Menu("Профиль (${activeProf?.name ?: "Основной"})") {
                            controller.profiles.forEach { p ->
                                val prefix = if (p.id == st.activeProfileId) "✓ " else "   "
                                Item("$prefix${p.name}") {
                                    controller.switchProfile(p.id)
                                }
                            }
                        }
                    }
                    Item(if (st.byeDpiEnabled) "ByeDPI: Вкл ✓" else "ByeDPI: Выкл") {
                        val nextEn = !controller.settings.byeDpiEnabled
                        val next = controller.settings.copy(
                            byeDpiEnabled = nextEn,
                            zapretEnabled = nextEn && controller.settings.isZapretActiveStrategy
                        )
                        controller.updateSettings(next)
                        scope.launch(Dispatchers.IO) {
                            controller.syncDpiEngine(next)
                            if (controller.running) controller.reloadIfRunning()
                        }
                    }
                    Menu("Тема (${st.themeMode.label})") {
                        DesktopThemeMode.entries.forEach { tm ->
                            val prefix = if (st.themeMode == tm) "✓ " else "   "
                            Item("$prefix${tm.label}") {
                                controller.updateSettings(controller.settings.copy(themeMode = tm))
                            }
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
                // Передаём icon = null, чтобы Compose Desktop не затирал window.iconImages одиночным 32x32 битмапом
                icon = null,
                title = "mwExtendedRoutes v${DesktopPlatform.appVersion}",
                state = windowState,
                onPreviewKeyEvent = { ev -> DesktopShortcutRegistry.onWindowPreviewKeyEvent?.invoke(ev) == true }
            ) {
                SideEffect {
                    if (multiResAwtIcons.isNotEmpty() && window.iconImages.size != multiResAwtIcons.size) {
                        window.iconImages = multiResAwtIcons
                    }
                }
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
                DesktopAppRoot(controller, isWindowActive = windowVisible && !windowState.isMinimized)
            }
        }
    }
}
