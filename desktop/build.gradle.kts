import org.jetbrains.compose.desktop.application.dsl.TargetFormat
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

val appVersion = System.getenv("DESKTOP_VERSION_NAME")?.takeIf { it.isNotBlank() } ?: "0.6.0"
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

    val rootIconFile = listOf("Icon.png", "icon.png", "ICON.PNG")
        .map { rootProject.file(it) }
        .firstOrNull { it.exists() && it.isFile }

    val baseImg = BufferedImage(1024, 1024, BufferedImage.TYPE_INT_ARGB)
    run {
        val g = baseImg.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
        val loaded = rootIconFile?.let { runCatching { ImageIO.read(it) }.getOrNull() }
        if (loaded != null) {
            g.drawImage(loaded, 0, 0, 1024, 1024, null)
        } else {
            g.paint = GradientPaint(0f, 0f, Color(0x0B, 0x12, 0x20), 1024f, 1024f, Color(0x17, 0x25, 0x54))
            g.fill(RoundRectangle2D.Double(64.0, 64.0, 896.0, 896.0, 210.0, 210.0))
        }
        g.dispose()
    }

    fun qx(vx: Double): Double = 256.0 + (vx - 54.0) * 6.65
    fun qy(vy: Double): Double = 518.0 + (vy - 18.0) * 6.65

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
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
        g.drawImage(baseImg, 0, 0, 1024, 1024, null)
        g.color = Color(0x25, 0x63, 0xEB)
        g.fill(shieldPath)
        g.color = Color.WHITE
        g.fill(checkPath)
        g.dispose()
    }

    val png512 = BufferedImage(512, 512, BufferedImage.TYPE_INT_ARGB)
    run {
        val g = png512.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
        g.drawImage(colorComposite, 0, 0, 512, 512, null)
        g.dispose()
    }
    ImageIO.write(png512, "PNG", generatedIconPng)

    val png256 = BufferedImage(256, 256, BufferedImage.TYPE_INT_ARGB)
    run {
        val g = png256.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
        g.drawImage(colorComposite, 0, 0, 256, 256, null)
        g.dispose()
    }
    val baos = ByteArrayOutputStream()
    ImageIO.write(png256, "PNG", baos)
    val pngBytes = baos.toByteArray()
    val icoBuf = ByteBuffer.allocate(22 + pngBytes.size).order(ByteOrder.LITTLE_ENDIAN)
    icoBuf.putShort(0)
    icoBuf.putShort(1)
    icoBuf.putShort(1)
    icoBuf.put(0.toByte())
    icoBuf.put(0.toByte())
    icoBuf.put(0.toByte())
    icoBuf.put(0.toByte())
    icoBuf.putShort(1)
    icoBuf.putShort(32)
    icoBuf.putInt(pngBytes.size)
    icoBuf.putInt(22)
    icoBuf.put(pngBytes)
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
