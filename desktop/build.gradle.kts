import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import java.awt.BasicStroke
import java.awt.Color
import java.awt.GradientPaint
import java.awt.RenderingHints
import java.awt.geom.GeneralPath
import java.awt.geom.RoundRectangle2D
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.imageio.ImageIO

plugins {
    id("org.jetbrains.kotlin.jvm")
    id("org.jetbrains.compose")
    id("org.jetbrains.kotlin.plugin.compose")
}

val appVersion = System.getenv("DESKTOP_VERSION_NAME")?.takeIf { it.isNotBlank() } ?: "0.6.1"
val jpackageVersion = run {
    val parts = appVersion.substringBefore("-").split(".").mapNotNull { it.toIntOrNull() }
    val maj = (parts.getOrNull(0) ?: 1).coerceAtLeast(1)
    val min = parts.getOrNull(1) ?: 0
    val pat = parts.getOrNull(2) ?: 0
    "$maj.$min.$pat"
}

val generatedIconPng = project.file("src/main/resources/icon.png")
val generatedIconIco = project.file("src/main/resources/icon.ico")

fun ensureCompositeDesktopIcons() {
    System.setProperty("java.awt.headless", "true")
    generatedIconPng.parentFile?.mkdirs()

    fun applyQualityHints(g: java.awt.Graphics2D) {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDERING_QUALITY)
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
        g.setRenderingHint(RenderingHints.KEY_ALPHA_INTERPOLATION, RenderingHints.VALUE_ALPHA_INTERPOLATION_QUALITY)
        g.setRenderingHint(RenderingHints.KEY_COLOR_RENDERING, RenderingHints.VALUE_COLOR_RENDER_QUALITY)
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE)
    }

    fun gaussianSmoothPremultiplied(img: BufferedImage): BufferedImage {
        val w = img.width
        val h = img.height
        val srcPixels = IntArray(w * h)
        img.getRGB(0, 0, w, h, srcPixels, 0, w)
        val dstPixels = IntArray(w * h)
        val kernel = intArrayOf(
            1, 2, 1,
            2, 4, 2,
            1, 2, 1
        )
        for (y in 0 until h) {
            for (x in 0 until w) {
                var sumA = 0.0
                var sumPr = 0.0
                var sumPg = 0.0
                var sumPb = 0.0
                var kIdx = 0
                for (ky in -1..1) {
                    val sy = (y + ky).coerceIn(0, h - 1)
                    val rowOffset = sy * w
                    for (kx in -1..1) {
                        val sx = (x + kx).coerceIn(0, w - 1)
                        val weight = kernel[kIdx++]
                        val argb = srcPixels[rowOffset + sx]
                        val a = (argb ushr 24) and 0xFF
                        val r = (argb ushr 16) and 0xFF
                        val g = (argb ushr 8) and 0xFF
                        val b = argb and 0xFF
                        val af = a / 255.0
                        sumA += a * weight
                        sumPr += (r * af) * weight
                        sumPg += (g * af) * weight
                        sumPb += (b * af) * weight
                    }
                }
                val outA = (sumA / 16.0).toInt().coerceIn(0, 255)
                if (outA <= 0) {
                    dstPixels[y * w + x] = 0
                } else {
                    val normA = (sumA / 16.0) / 255.0
                    val outR = ((sumPr / 16.0) / normA).toInt().coerceIn(0, 255)
                    val outG = ((sumPg / 16.0) / normA).toInt().coerceIn(0, 255)
                    val outB = ((sumPb / 16.0) / normA).toInt().coerceIn(0, 255)
                    dstPixels[y * w + x] = (outA shl 24) or (outR shl 16) or (outG shl 8) or outB
                }
            }
        }
        val out = BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB)
        out.setRGB(0, 0, w, h, dstPixels, 0, w)
        return out
    }

    fun smoothDownscale(src: BufferedImage, targetSize: Int): BufferedImage {
        var current = gaussianSmoothPremultiplied(src)
        var curW = current.width
        while (curW / 2 >= targetSize && curW > 32) {
            val nextW = curW / 2
            val preFiltered = gaussianSmoothPremultiplied(current)
            val stepImg = BufferedImage(nextW, nextW, BufferedImage.TYPE_INT_ARGB)
            val g = stepImg.createGraphics()
            applyQualityHints(g)
            g.drawImage(preFiltered, 0, 0, nextW, nextW, null)
            g.dispose()
            current = stepImg
            curW = nextW
        }
        if (curW != targetSize) {
            val preFiltered = gaussianSmoothPremultiplied(current)
            val finalImg = BufferedImage(targetSize, targetSize, BufferedImage.TYPE_INT_ARGB)
            val g = finalImg.createGraphics()
            applyQualityHints(g)
            g.drawImage(preFiltered, 0, 0, targetSize, targetSize, null)
            g.dispose()
            current = finalImg
        }
        return current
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
            g.drawImage(loaded, 0, 0, 1024, 1024, null)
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

    val png512 = smoothDownscale(colorComposite, 512)
    ImageIO.write(png512, "PNG", generatedIconPng)

    // Мульти-размерный ICO (256, 64, 48, 32, 24, 16) с предварительным сглаживанием для трея, заголовка окна и панели задач Windows
    val icoSizes = listOf(256, 64, 48, 32, 24, 16)
    val frames = icoSizes.map { sz ->
        val img = smoothDownscale(colorComposite, sz)
        val baos = ByteArrayOutputStream()
        ImageIO.write(img, "PNG", baos)
        sz to baos.toByteArray()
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
