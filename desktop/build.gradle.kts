import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import java.awt.BasicStroke
import java.awt.Color
import java.awt.GradientPaint
import java.awt.Graphics2D
import java.awt.RenderingHints
import java.awt.geom.GeneralPath
import java.awt.geom.RoundRectangle2D
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.imageio.ImageIO
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor

plugins {
    id("org.jetbrains.kotlin.jvm")
    id("org.jetbrains.compose")
    id("org.jetbrains.kotlin.plugin.compose")
}

val appVersion = System.getenv("DESKTOP_VERSION_NAME")?.takeIf { it.isNotBlank() } ?: "0.6.5"
val jpackageVersion = run {
    val parts = appVersion.substringBefore("-").split(".").mapNotNull { it.toIntOrNull() }
    val maj = (parts.getOrNull(0) ?: 1).coerceAtLeast(1)
    val min = parts.getOrNull(1) ?: 0
    val pat = parts.getOrNull(2) ?: 0
    "$maj.$min.$pat"
}

val generatedIconDir = project.file("src/main/resources")
val generatedIconPng = project.file("src/main/resources/icon.png")
val generatedIconIco = project.file("src/main/resources/icon.ico")

fun ensureCompositeDesktopIcons() {
    System.setProperty("java.awt.headless", "true")
    generatedIconDir.mkdirs()

    fun applyQualityHints(g: Graphics2D) {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
        g.setRenderingHint(RenderingHints.KEY_ALPHA_INTERPOLATION, RenderingHints.VALUE_ALPHA_INTERPOLATION_QUALITY)
        g.setRenderingHint(RenderingHints.KEY_COLOR_RENDERING, RenderingHints.VALUE_COLOR_RENDER_QUALITY)
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE)
    }

    // sRGB <-> Linear LUT для физически корректного сглаживания без тёмных ореолов и артефактов резкости
    val srgbToLin = DoubleArray(256) { i ->
        val c = i / 255.0
        if (c <= 0.04045) c / 12.92 else Math.pow((c + 0.055) / 1.055, 2.4)
    }
    fun linToSrgbByte(lin: Double): Int {
        val clamped = lin.coerceIn(0.0, 1.0)
        val s = if (clamped <= 0.0031308) clamped * 12.92 else 1.055 * Math.pow(clamped, 1.0 / 2.4) - 0.055
        return (s * 255.0 + 0.5).toInt().coerceIn(0, 255)
    }

    // Ядро Mitchell-Netravali (B=1/3, C=1/3): устраняет и алиасинг, и перешарп/звон краёв Java Bicubic
    fun mitchellWeight(xIn: Double): Double {
        val x = abs(xIn)
        val b = 1.0 / 3.0
        val c = 1.0 / 3.0
        return when {
            x < 1.0 -> ((12.0 - 9.0 * b - 6.0 * c) * x * x * x +
                (-18.0 + 12.0 * b + 6.0 * c) * x * x +
                (6.0 - 2.0 * b)) / 6.0
            x < 2.0 -> ((-b - 6.0 * c) * x * x * x +
                (6.0 * b + 30.0 * c) * x * x +
                (-12.0 * b - 48.0 * c) * x +
                (8.0 * b + 24.0 * c)) / 6.0
            else -> 0.0
        }
    }

    // Сепарабельный 2-проходный ресемплер в линейном premultiplied-alpha пространстве
    fun resampleMitchellLinear(src: BufferedImage, targetSize: Int): BufferedImage {
        val sw = src.width
        val sh = src.height
        val srcPixels = IntArray(sw * sh)
        src.getRGB(0, 0, sw, sh, srcPixels, 0, sw)

        val srcA = DoubleArray(sw * sh)
        val srcR = DoubleArray(sw * sh)
        val srcG = DoubleArray(sw * sh)
        val srcB = DoubleArray(sw * sh)
        for (i in srcPixels.indices) {
            val argb = srcPixels[i]
            val a = ((argb ushr 24) and 0xFF) / 255.0
            srcA[i] = a
            srcR[i] = srgbToLin[(argb ushr 16) and 0xFF] * a
            srcG[i] = srgbToLin[(argb ushr 8) and 0xFF] * a
            srcB[i] = srgbToLin[argb and 0xFF] * a
        }

        // Проход 1: горизонтальный (sw -> targetSize)
        val scaleX = sw.toDouble() / targetSize.toDouble()
        val filterScaleX = maxOf(1.0, scaleX)
        val radiusX = 2.0 * filterScaleX
        val tmpA = DoubleArray(targetSize * sh)
        val tmpR = DoubleArray(targetSize * sh)
        val tmpG = DoubleArray(targetSize * sh)
        val tmpB = DoubleArray(targetSize * sh)

        for (dx in 0 until targetSize) {
            val center = (dx + 0.5) * scaleX - 0.5
            val left = floor(center - radiusX).toInt().coerceAtLeast(0)
            val right = ceil(center + radiusX).toInt().coerceAtMost(sw - 1)
            val weights = DoubleArray(right - left + 1)
            var wSum = 0.0
            for (sx in left..right) {
                val w = mitchellWeight((sx - center) / filterScaleX)
                weights[sx - left] = w
                wSum += w
            }
            if (wSum == 0.0) wSum = 1.0
            for (y in 0 until sh) {
                var a = 0.0; var r = 0.0; var g = 0.0; var b = 0.0
                val rowOff = y * sw
                for (sx in left..right) {
                    val w = weights[sx - left]
                    if (w == 0.0) continue
                    val idx = rowOff + sx
                    a += srcA[idx] * w
                    r += srcR[idx] * w
                    g += srcG[idx] * w
                    b += srcB[idx] * w
                }
                val dstIdx = y * targetSize + dx
                tmpA[dstIdx] = a / wSum
                tmpR[dstIdx] = r / wSum
                tmpG[dstIdx] = g / wSum
                tmpB[dstIdx] = b / wSum
            }
        }

        // Проход 2: вертикальный (sh -> targetSize)
        val scaleY = sh.toDouble() / targetSize.toDouble()
        val filterScaleY = maxOf(1.0, scaleY)
        val radiusY = 2.0 * filterScaleY
        val dstPixels = IntArray(targetSize * targetSize)

        for (dy in 0 until targetSize) {
            val center = (dy + 0.5) * scaleY - 0.5
            val top = floor(center - radiusY).toInt().coerceAtLeast(0)
            val bottom = ceil(center + radiusY).toInt().coerceAtMost(sh - 1)
            val weights = DoubleArray(bottom - top + 1)
            var wSum = 0.0
            for (sy in top..bottom) {
                val w = mitchellWeight((sy - center) / filterScaleY)
                weights[sy - top] = w
                wSum += w
            }
            if (wSum == 0.0) wSum = 1.0
            val dstRowOff = dy * targetSize
            for (dx in 0 until targetSize) {
                var a = 0.0; var r = 0.0; var g = 0.0; var b = 0.0
                for (sy in top..bottom) {
                    val w = weights[sy - top]
                    if (w == 0.0) continue
                    val idx = sy * targetSize + dx
                    a += tmpA[idx] * w
                    r += tmpR[idx] * w
                    g += tmpG[idx] * w
                    b += tmpB[idx] * w
                }
                val outA = (a / wSum).coerceIn(0.0, 1.0)
                val aByte = (outA * 255.0 + 0.5).toInt().coerceIn(0, 255)
                if (aByte <= 0) {
                    dstPixels[dstRowOff + dx] = 0
                } else {
                    val invA = 1.0 / outA
                    val rByte = linToSrgbByte((r / wSum) * invA)
                    val gByte = linToSrgbByte((g / wSum) * invA)
                    val bByte = linToSrgbByte((b / wSum) * invA)
                    dstPixels[dstRowOff + dx] = (aByte shl 24) or (rByte shl 16) or (gByte shl 8) or bByte
                }
            }
        }
        val out = BufferedImage(targetSize, targetSize, BufferedImage.TYPE_INT_ARGB)
        out.setRGB(0, 0, targetSize, targetSize, dstPixels, 0, targetSize)
        return out
    }

    // Стандартный 32-битный BGRA DIB-фрейм для Windows ICO (идеальное отображение в Explorer/Taskbar/Alt-Tab на любых DPI)
    fun encodeIcoBmpFrame(img: BufferedImage): ByteArray {
        val w = img.width
        val h = img.height
        val maskStride = ((w + 31) / 32) * 4
        val pixelBytesSize = w * h * 4
        val maskBytesSize = maskStride * h
        val buf = ByteBuffer.allocate(40 + pixelBytesSize + maskBytesSize).order(ByteOrder.LITTLE_ENDIAN)
        // BITMAPINFOHEADER (40 bytes)
        buf.putInt(40)
        buf.putInt(w)
        buf.putInt(h * 2) // XOR + AND mask height
        buf.putShort(1)   // planes
        buf.putShort(32)  // bpp
        buf.putInt(0)     // BI_RGB
        buf.putInt(pixelBytesSize + maskBytesSize)
        buf.putInt(0)
        buf.putInt(0)
        buf.putInt(0)
        buf.putInt(0)
        // Bottom-up BGRA pixels
        val pixels = IntArray(w * h)
        img.getRGB(0, 0, w, h, pixels, 0, w)
        for (y in h - 1 downTo 0) {
            val rowOff = y * w
            for (x in 0 until w) {
                val argb = pixels[rowOff + x]
                buf.put((argb and 0xFF).toByte())
                buf.put(((argb ushr 8) and 0xFF).toByte())
                buf.put(((argb ushr 16) and 0xFF).toByte())
                buf.put(((argb ushr 24) and 0xFF).toByte())
            }
        }
        // Bottom-up 1bpp AND mask (transparent where alpha == 0)
        val maskRow = ByteArray(maskStride)
        for (y in h - 1 downTo 0) {
            maskRow.fill(0)
            val rowOff = y * w
            for (x in 0 until w) {
                val alpha = (pixels[rowOff + x] ushr 24) and 0xFF
                if (alpha == 0) {
                    maskRow[x / 8] = (maskRow[x / 8].toInt() or (1 shl (7 - (x % 8)))).toByte()
                }
            }
            buf.put(maskRow)
        }
        return buf.array()
    }

    val rootIconFile = listOf("Icon.png", "icon.png", "ICON.PNG")
        .map { rootProject.file(it) }
        .firstOrNull { it.exists() && it.isFile }

    val baseImg = BufferedImage(1024, 1024, BufferedImage.TYPE_INT_ARGB)
    run {
        val g = baseImg.createGraphics()
        applyQualityHints(g)
        val loaded = rootIconFile?.let { runCatching { ImageIO.read(it) }.getOrNull() }
        if (loaded != null) {
            val resampledBase = if (loaded.width == 1024 && loaded.height == 1024) loaded else resampleMitchellLinear(loaded, 1024)
            g.drawImage(resampledBase, 0, 0, 1024, 1024, null)
        } else {
            g.paint = GradientPaint(0f, 0f, Color(0x0B, 0x12, 0x20), 1024f, 1024f, Color(0x17, 0x25, 0x54))
            g.fill(RoundRectangle2D.Double(64.0, 64.0, 896.0, 896.0, 210.0, 210.0))
        }
        g.dispose()
    }

    fun qx(vx: Double): Double = 256.0 + (vx - 54.0) * 6.55
    fun qy(vy: Double): Double = 520.0 + (vy - 18.0) * 6.55

    val shieldPath = GeneralPath().apply {
        moveTo(qx(54.0), qy(18.0))
        lineTo(qx(84.0), qy(30.0))
        lineTo(qx(84.0), qy(54.0))
        curveTo(qx(84.0), qy(73.0), qx(71.0), qy(87.0), qx(54.0), qy(93.0))
        curveTo(qx(37.0), qy(87.0), qx(24.0), qy(73.0), qx(24.0), qy(54.0))
        lineTo(qx(24.0), qy(30.0))
        closePath()
    }
    val checkPath = GeneralPath().apply {
        moveTo(qx(40.0), qy(56.0))
        lineTo(qx(50.0), qy(66.0))
        lineTo(qx(70.0), qy(44.0))
        lineTo(qx(65.5), qy(39.5))
        lineTo(qx(50.0), qy(57.0))
        lineTo(qx(44.5), qy(51.5))
        closePath()
    }

    val colorComposite = BufferedImage(1024, 1024, BufferedImage.TYPE_INT_ARGB)
    run {
        val g = colorComposite.createGraphics()
        applyQualityHints(g)
        g.drawImage(baseImg, 0, 0, 1024, 1024, null)
        g.color = Color(0x00, 0x00, 0x00, 38)
        g.stroke = BasicStroke(18f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
        g.draw(shieldPath)
        g.color = Color(0x25, 0x63, 0xEB, 120)
        g.stroke = BasicStroke(10f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
        g.draw(shieldPath)
        g.color = Color(0x25, 0x63, 0xEB)
        g.fill(shieldPath)
        g.stroke = BasicStroke(6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
        g.draw(shieldPath)
        g.color = Color.WHITE
        g.fill(checkPath)
        g.stroke = BasicStroke(4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
        g.draw(checkPath)
        g.dispose()
    }

    val png512 = resampleMitchellLinear(colorComposite, 512)
    ImageIO.write(png512, "PNG", generatedIconPng)

    // Полный набор DPI-размеров Windows (100%, 125%, 150%, 175%, 200%): 256, 128, 96, 64, 48, 40, 32, 24, 20, 16
    val icoSizes = listOf(256, 128, 96, 64, 48, 40, 32, 24, 20, 16)
    val frames = icoSizes.map { sz ->
        val img = resampleMitchellLinear(colorComposite, sz)
        // Сохраняем отдельные мипмапы в resources для window.iconImages и трея без runtime-сжатия
        ImageIO.write(img, "PNG", File(generatedIconDir, "icon-$sz.png"))
        val bytes = if (sz >= 256) {
            val baos = ByteArrayOutputStream()
            ImageIO.write(img, "PNG", baos)
            baos.toByteArray()
        } else {
            encodeIcoBmpFrame(img)
        }
        sz to bytes
    }
    val headerSize = 6 + 16 * frames.size
    val totalSize = headerSize + frames.sumOf { it.second.size }
    val icoBuf = ByteBuffer.allocate(totalSize).order(ByteOrder.LITTLE_ENDIAN)
    icoBuf.putShort(0)
    icoBuf.putShort(1)
    icoBuf.putShort(frames.size.toShort())
    var offset = headerSize
    for ((sz, bytes) in frames) {
        val dimByte = if (sz >= 256) 0.toByte() else sz.toByte()
        icoBuf.put(dimByte)
        icoBuf.put(dimByte)
        icoBuf.put(0.toByte())
        icoBuf.put(0.toByte())
        icoBuf.putShort(1)
        icoBuf.putShort(32)
        icoBuf.putInt(bytes.size)
        icoBuf.putInt(offset)
        offset += bytes.size
    }
    for ((_, bytes) in frames) {
        icoBuf.put(bytes)
    }
    generatedIconIco.writeBytes(icoBuf.array())
}

ensureCompositeDesktopIcons()

val generateDesktopCompositeIcons by tasks.registering {
    doLast {
        ensureCompositeDesktopIcons()
    }
}

tasks.named("processResources") {
    dependsOn(generateDesktopCompositeIcons)
}

dependencies {
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.9.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.9.0")
    implementation("org.json:json:20240303")
}

kotlin {
    jvmToolchain(17)
}

compose.desktop {
    application {
        mainClass = "ru.mwar.extendedroutes.desktop.MainKt"

        jvmArgs += listOf(
            "-Dfile.encoding=UTF-8",
            "-Dsun.java2d.dpiaware=true",
            "-Dawt.useSystemAAFontSettings=lcd",
            "-Dswing.aatext=true",
            "-Dskiko.vsync.enabled=true",
            "-Dmw.app.version=$appVersion",
            "-Dmw.github.owner=mwar-ru",
            "-Dmw.github.repo=mwExtendedRoutes"
        )

        nativeDistributions {
            targetFormats(TargetFormat.Msi, TargetFormat.Deb)
            packageName = "mwExtendedRoutes"
            packageVersion = jpackageVersion
            description = "mwExtendedRoutes Desktop Router (mihomo + ByeDPI + Zapret + TG-WS-Proxy + PWDTT)"
            vendor = "mwar-ru"

            modules("java.instrument", "java.logging", "java.management", "java.naming", "java.net.http", "java.prefs", "jdk.unsupported")

            windows {
                iconFile.set(generatedIconIco)
                menuGroup = "mwExtendedRoutes"
                shortcut = true
                dirChooser = true
                perUserInstall = false
            }
            linux {
                iconFile.set(generatedIconPng)
                packageName = "mwextendedroutes"
                menuGroup = "Network"
            }
        }
    }
}
