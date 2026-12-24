import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import java.awt.AlphaComposite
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
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

plugins {
    id("org.jetbrains.kotlin.jvm")
    id("org.jetbrains.compose")
    id("org.jetbrains.kotlin.plugin.compose")
}

val appVersion = System.getenv("DESKTOP_VERSION_NAME")?.takeIf { it.isNotBlank() } ?: "1.2.1"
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
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
        g.setRenderingHint(RenderingHints.KEY_ALPHA_INTERPOLATION, RenderingHints.VALUE_ALPHA_INTERPOLATION_QUALITY)
        g.setRenderingHint(RenderingHints.KEY_COLOR_RENDERING, RenderingHints.VALUE_COLOR_RENDER_QUALITY)
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE)
    }

    // sRGB <-> Linear LUT для физически точного ресемплинга без тёмных ореолов и замыливания
    val srgbToLin = DoubleArray(256) { i ->
        val c = i / 255.0
        if (c <= 0.04045) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
    }
    fun linToSrgbByte(lin: Double): Int {
        val clamped = lin.coerceIn(0.0, 1.0)
        val s = if (clamped <= 0.0031308) clamped * 12.92 else 1.055 * clamped.pow(1.0 / 2.4) - 0.055
        return (s * 255.0 + 0.5).toInt().coerceIn(0, 255)
    }

    fun sinc(x: Double): Double {
        if (abs(x) < 1e-8) return 1.0
        val px = PI * x
        return sin(px) / px
    }

    // Ядро Lanczos (a=3 для чёткого RGB без замыливания, a=2 для чистой альфы без ореолов)
    fun lanczosWeight(xIn: Double, a: Double): Double {
        val x = abs(xIn)
        if (x >= a) return 0.0
        return sinc(x) * sinc(x / a)
    }

    // Сепарабельный 2-проходный Lanczos-3 ресемплер в линейном premultiplied-alpha пространстве
    fun resampleLanczosLinear(src: BufferedImage, targetSize: Int): BufferedImage {
        val sw = src.width
        val sh = src.height
        if (sw == targetSize && sh == targetSize) return src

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

        val rgbA = 3.0
        val alphaA = 2.0

        // Проход 1: горизонтальный (sw -> targetSize)
        val scaleX = sw.toDouble() / targetSize.toDouble()
        val filterScaleX = maxOf(1.0, scaleX)
        val radiusX = rgbA * filterScaleX
        val tmpA = DoubleArray(targetSize * sh)
        val tmpR = DoubleArray(targetSize * sh)
        val tmpG = DoubleArray(targetSize * sh)
        val tmpB = DoubleArray(targetSize * sh)

        for (dx in 0 until targetSize) {
            val center = (dx + 0.5) * scaleX - 0.5
            val left = floor(center - radiusX).toInt().coerceAtLeast(0)
            val right = ceil(center + radiusX).toInt().coerceAtMost(sw - 1)
            val count = right - left + 1
            val wRgb = DoubleArray(count)
            val wAlp = DoubleArray(count)
            var sumRgb = 0.0
            var sumAlp = 0.0
            for (sx in left..right) {
                val u = (sx - center) / filterScaleX
                val wr = lanczosWeight(u, rgbA)
                val wa = lanczosWeight(u, alphaA)
                wRgb[sx - left] = wr
                wAlp[sx - left] = wa
                sumRgb += wr
                sumAlp += wa
            }
            if (abs(sumRgb) < 1e-9) sumRgb = 1.0
            if (abs(sumAlp) < 1e-9) sumAlp = 1.0
            for (y in 0 until sh) {
                var a = 0.0; var r = 0.0; var g = 0.0; var b = 0.0
                val rowOff = y * sw
                for (sx in left..right) {
                    val iW = sx - left
                    val wr = wRgb[iW]
                    val wa = wAlp[iW]
                    val idx = rowOff + sx
                    if (wa != 0.0) a += srcA[idx] * wa
                    if (wr != 0.0) {
                        r += srcR[idx] * wr
                        g += srcG[idx] * wr
                        b += srcB[idx] * wr
                    }
                }
                val dstIdx = y * targetSize + dx
                tmpA[dstIdx] = (a / sumAlp).coerceIn(0.0, 1.0)
                tmpR[dstIdx] = (r / sumRgb).coerceIn(0.0, 1.0)
                tmpG[dstIdx] = (g / sumRgb).coerceIn(0.0, 1.0)
                tmpB[dstIdx] = (b / sumRgb).coerceIn(0.0, 1.0)
            }
        }

        // Проход 2: вертикальный (sh -> targetSize)
        val scaleY = sh.toDouble() / targetSize.toDouble()
        val filterScaleY = maxOf(1.0, scaleY)
        val radiusY = rgbA * filterScaleY
        val dstPixels = IntArray(targetSize * targetSize)

        for (dy in 0 until targetSize) {
            val center = (dy + 0.5) * scaleY - 0.5
            val top = floor(center - radiusY).toInt().coerceAtLeast(0)
            val bottom = ceil(center + radiusY).toInt().coerceAtMost(sh - 1)
            val count = bottom - top + 1
            val wRgb = DoubleArray(count)
            val wAlp = DoubleArray(count)
            var sumRgb = 0.0
            var sumAlp = 0.0
            for (sy in top..bottom) {
                val u = (sy - center) / filterScaleY
                val wr = lanczosWeight(u, rgbA)
                val wa = lanczosWeight(u, alphaA)
                wRgb[sy - top] = wr
                wAlp[sy - top] = wa
                sumRgb += wr
                sumAlp += wa
            }
            if (abs(sumRgb) < 1e-9) sumRgb = 1.0
            if (abs(sumAlp) < 1e-9) sumAlp = 1.0
            val dstRowOff = dy * targetSize
            for (dx in 0 until targetSize) {
                var a = 0.0; var r = 0.0; var g = 0.0; var b = 0.0
                for (sy in top..bottom) {
                    val iW = sy - top
                    val wr = wRgb[iW]
                    val wa = wAlp[iW]
                    val idx = sy * targetSize + dx
                    if (wa != 0.0) a += tmpA[idx] * wa
                    if (wr != 0.0) {
                        r += tmpR[idx] * wr
                        g += tmpG[idx] * wr
                        b += tmpB[idx] * wr
                    }
                }
                val outA = (a / sumAlp).coerceIn(0.0, 1.0)
                val aByte = (outA * 255.0 + 0.5).toInt().coerceIn(0, 255)
                if (aByte <= 0) {
                    dstPixels[dstRowOff + dx] = 0
                } else {
                    val invA = 1.0 / outA
                    val rByte = linToSrgbByte((r / sumRgb).coerceIn(0.0, outA) * invA)
                    val gByte = linToSrgbByte((g / sumRgb).coerceIn(0.0, outA) * invA)
                    val bByte = linToSrgbByte((b / sumRgb).coerceIn(0.0, outA) * invA)
                    dstPixels[dstRowOff + dx] = (aByte shl 24) or (rByte shl 16) or (gByte shl 8) or bByte
                }
            }
        }
        val out = BufferedImage(targetSize, targetSize, BufferedImage.TYPE_INT_ARGB)
        out.setRGB(0, 0, targetSize, targetSize, dstPixels, 0, targetSize)
        return out
    }

    // Деликатная микро-резкость по яркости для мелких размеров (16..64px), без ореолов на альфе
    fun applySubtleCrispness(img: BufferedImage, strength: Double): BufferedImage {
        if (strength <= 0.0) return img
        val w = img.width
        val h = img.height
        val src = IntArray(w * h)
        img.getRGB(0, 0, w, h, src, 0, w)
        val dst = src.copyOf()
        for (y in 1 until h - 1) {
            for (x in 1 until w - 1) {
                val idx = y * w + x
                val argb = src[idx]
                val a = (argb ushr 24) and 0xFF
                if (a < 24) continue
                val r = (argb ushr 16) and 0xFF
                val g = (argb ushr 8) and 0xFF
                val b = argb and 0xFF
                var nR = 0.0; var nG = 0.0; var nB = 0.0; var wSum = 0.0
                for (ky in -1..1) {
                    for (kx in -1..1) {
                        if (kx == 0 && ky == 0) continue
                        val nArgb = src[(y + ky) * w + (x + kx)]
                        val na = (nArgb ushr 24) and 0xFF
                        if (na < 16) continue
                        val kw = if (kx == 0 || ky == 0) 2.0 else 1.0
                        val wt = kw * (na / 255.0)
                        nR += ((nArgb ushr 16) and 0xFF) * wt
                        nG += ((nArgb ushr 8) and 0xFF) * wt
                        nB += (nArgb and 0xFF) * wt
                        wSum += wt
                    }
                }
                if (wSum <= 0.0) continue
                val avgR = nR / wSum
                val avgG = nG / wSum
                val avgB = nB / wSum
                val dLum = 0.299 * (r - avgR) + 0.587 * (g - avgG) + 0.114 * (b - avgB)
                val boost = (dLum * strength).coerceIn(-22.0, 22.0)
                val outR = (r + boost).roundToInt().coerceIn(0, 255)
                val outG = (g + boost).roundToInt().coerceIn(0, 255)
                val outB = (b + boost).roundToInt().coerceIn(0, 255)
                dst[idx] = (a shl 24) or (outR shl 16) or (outG shl 8) or outB
            }
        }
        val out = BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB)
        out.setRGB(0, 0, w, h, dst, 0, w)
        return out
    }

    // Точное 4x4 (или 2x2) линейное усреднение SSAA-слоя векторного шилдика в целевой размер
    fun downsampleBoxLinear(src: BufferedImage, factor: Int): BufferedImage {
        val dstW = src.width / factor
        val dstH = src.height / factor
        val srcPixels = IntArray(src.width * src.height)
        src.getRGB(0, 0, src.width, src.height, srcPixels, 0, src.width)
        val dstPixels = IntArray(dstW * dstH)
        val area = (factor * factor).toDouble()
        for (dy in 0 until dstH) {
            for (dx in 0 until dstW) {
                var sumA = 0.0; var sumR = 0.0; var sumG = 0.0; var sumB = 0.0
                for (oy in 0 until factor) {
                    val rowOff = (dy * factor + oy) * src.width + dx * factor
                    for (ox in 0 until factor) {
                        val argb = srcPixels[rowOff + ox]
                        val a = ((argb ushr 24) and 0xFF) / 255.0
                        if (a > 0.0) {
                            sumA += a
                            sumR += srgbToLin[(argb ushr 16) and 0xFF] * a
                            sumG += srgbToLin[(argb ushr 8) and 0xFF] * a
                            sumB += srgbToLin[argb and 0xFF] * a
                        }
                    }
                }
                val outA = (sumA / area).coerceIn(0.0, 1.0)
                val aByte = (outA * 255.0 + 0.5).toInt().coerceIn(0, 255)
                if (aByte <= 0) {
                    dstPixels[dy * dstW + dx] = 0
                } else {
                    val invA = 1.0 / outA
                    val rByte = linToSrgbByte((sumR / area) * invA)
                    val gByte = linToSrgbByte((sumG / area) * invA)
                    val bByte = linToSrgbByte((sumB / area) * invA)
                    dstPixels[dy * dstW + dx] = (aByte shl 24) or (rByte shl 16) or (gByte shl 8) or bByte
                }
            }
        }
        val out = BufferedImage(dstW, dstH, BufferedImage.TYPE_INT_ARGB)
        out.setRGB(0, 0, dstW, dstH, dstPixels, 0, dstW)
        return out
    }

    // Стандартный 32-битный BGRA DIB-фрейм для Windows ICO (без искажений на любых DPI и в проводнике)
    fun encodeIcoBmpFrame(img: BufferedImage): ByteArray {
        val w = img.width
        val h = img.height
        val maskStride = ((w + 31) / 32) * 4
        val pixelBytesSize = w * h * 4
        val maskBytesSize = maskStride * h
        val buf = ByteBuffer.allocate(40 + pixelBytesSize + maskBytesSize).order(ByteOrder.LITTLE_ENDIAN)
        buf.putInt(40)
        buf.putInt(w)
        buf.putInt(h * 2) // XOR + AND mask height
        buf.putShort(1)   // planes
        buf.putShort(32)  // bpp
        buf.putInt(0)     // BI_RGB
        buf.putInt(0)     // biSizeImage = 0 для несжатого BI_RGB по спецификации Win32
        buf.putInt(0)
        buf.putInt(0)
        buf.putInt(0)
        buf.putInt(0)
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

    // Сохраняем оригинальное разрешение и точные пропорции Icon.png (без двойного ресемплинга и растягивания)
    val loadedRoot = rootIconFile?.let { runCatching { ImageIO.read(it) }.getOrNull() }
    val baseSource: BufferedImage = if (loadedRoot != null) {
        if (loadedRoot.width == loadedRoot.height) {
            loadedRoot
        } else {
            val side = maxOf(loadedRoot.width, loadedRoot.height)
            val sq = BufferedImage(side, side, BufferedImage.TYPE_INT_ARGB)
            val g = sq.createGraphics()
            applyQualityHints(g)
            val ox = (side - loadedRoot.width) / 2
            val oy = (side - loadedRoot.height) / 2
            g.drawImage(loadedRoot, ox, oy, loadedRoot.width, loadedRoot.height, null)
            g.dispose()
            sq
        }
    } else {
        BufferedImage(1024, 1024, BufferedImage.TYPE_INT_ARGB).also { fb ->
            val g = fb.createGraphics()
            applyQualityHints(g)
            g.paint = GradientPaint(0f, 0f, Color(0x0B, 0x12, 0x20), 1024f, 1024f, Color(0x17, 0x25, 0x54))
            g.fill(RoundRectangle2D.Double(64.0, 64.0, 896.0, 896.0, 210.0, 210.0))
            g.dispose()
        }
    }

    // Рендерим целевой размер одним точным проходом Lanczos-3 + векторный шилдик #8924C4 в 4x SSAA
    fun renderCompositeAtSize(targetSize: Int): BufferedImage {
        val scaledBase = resampleLanczosLinear(baseSource, targetSize)
        val crispStrength = when {
            targetSize <= 24 -> 0.28
            targetSize <= 40 -> 0.22
            targetSize <= 64 -> 0.14
            else -> 0.0
        }
        val crispBase = applySubtleCrispness(scaledBase, crispStrength)

        val ssFactor = if (targetSize <= 128) 4 else 2
        val ssSize = targetSize * ssFactor
        val k = ssSize / 1024.0
        fun qx(vx: Double): Double = (256.0 + (vx - 54.0) * 6.55) * k
        fun qy(vy: Double): Double = (520.0 + (vy - 18.0) * 6.55) * k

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

        val badgeHighRes = BufferedImage(ssSize, ssSize, BufferedImage.TYPE_INT_ARGB)
        run {
            val g = badgeHighRes.createGraphics()
            applyQualityHints(g)
            // Чёткий тёмный контур отделения от подложки (читаемость и на светлой, и на тёмной панели задач)
            g.color = Color(0x00, 0x00, 0x00, 88)
            g.stroke = BasicStroke((20.0 * k).toFloat().coerceAtLeast(1.5f), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
            g.draw(shieldPath)
            // Фиолетовый шилдик #8924C4 в левой нижней четверти
            val badgeViolet = Color(0x89, 0x24, 0xC4)
            g.color = badgeViolet
            g.fill(shieldPath)
            g.stroke = BasicStroke((7.0 * k).toFloat().coerceAtLeast(1.0f), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
            g.draw(shieldPath)
            // Белая галочка (слегка усиленный контур на сверхмалых размерах 16..24px для кристальной читаемости)
            val checkBoost = if (targetSize <= 24) 11.0 else if (targetSize <= 40) 7.5 else 4.5
            g.color = Color.WHITE
            g.fill(checkPath)
            g.stroke = BasicStroke((checkBoost * k).toFloat().coerceAtLeast(1.0f), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
            g.draw(checkPath)
            g.dispose()
        }

        val badgeScaled = downsampleBoxLinear(badgeHighRes, ssFactor)
        val composed = BufferedImage(targetSize, targetSize, BufferedImage.TYPE_INT_ARGB)
        val gOut = composed.createGraphics()
        gOut.composite = AlphaComposite.SrcOver
        gOut.drawImage(crispBase, 0, 0, null)
        gOut.drawImage(badgeScaled, 0, 0, null)
        gOut.dispose()
        return composed
    }

    val png512 = renderCompositeAtSize(512)
    ImageIO.write(png512, "PNG", generatedIconPng)

    // Полный набор точных DPI-размеров Windows 10/11 и Linux (100%..300% включая 28/30/36/72px для панели задач и трея)
    val icoSizes = listOf(256, 128, 96, 72, 64, 48, 40, 36, 32, 30, 28, 24, 20, 16)
    val frames = icoSizes.map { sz ->
        val img = renderCompositeAtSize(sz)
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
    implementation("com.google.zxing:core:3.5.3")
}

kotlin {
    jvmToolchain(17)
}

compose.desktop {
    application {
        mainClass = "ru.mwar.extendedroutes.desktop.MainKt"

        jvmArgs += listOf(
            "-Xms48m",
            "-Xmx256m",
            "-XX:+UseG1GC",
            "-XX:MaxGCPauseMillis=25",
            "-XX:MinHeapFreeRatio=10",
            "-XX:MaxHeapFreeRatio=25",
            "-XX:G1PeriodicGCInterval=30000",
            "-XX:+G1PeriodicGCInvokesConcurrent",
            "-XX:SoftRefLRUPolicyMSPerMB=0",
            "-XX:CICompilerCount=2",
            "-Xshare:auto",
            "-Dfile.encoding=UTF-8",
            "-Dsun.java2d.dpiaware=true",
            "-Dsun.java2d.uiScale.enabled=true",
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
            description = "mwExtendedRoutes Desktop Router (mihomo + ByeDPI + Zapret + TG-WS-Proxy + WDTT)"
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
