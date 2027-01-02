import java.awt.AlphaComposite
import java.awt.BasicStroke
import java.awt.Color
import java.awt.GradientPaint
import java.awt.Graphics2D
import java.awt.RenderingHints
import java.awt.geom.GeneralPath
import java.awt.geom.RoundRectangle2D
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.sin

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "ru.mwar.extendedroutes"
    compileSdk = 35

    defaultConfig {
        applicationId = "ru.mwar.extendedroutes"
        minSdk = 26
        targetSdk = 35
        versionCode = 100
        versionName = System.getenv("ANDROID_VERSION_NAME")?.takeIf { it.isNotBlank() } ?: "1.3.10"

        buildConfigField("String", "GITHUB_OWNER", "\"mwar-ru\"")
        buildConfigField("String", "GITHUB_REPO", "\"mwExtendedRoutes\"")

        ndk {
            abiFilters += listOf("arm64-v8a", "x86_64")
        }
    }

    signingConfigs {
        create("release") {
            val ksPath = System.getenv("ANDROID_KEYSTORE_PATH")
            if (!ksPath.isNullOrBlank() && file(ksPath).exists()) {
                storeFile = file(ksPath)
                storePassword = System.getenv("ANDROID_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("ANDROID_KEY_ALIAS")
                keyPassword = System.getenv("ANDROID_KEY_PASSWORD")
                enableV1Signing = true
                enableV2Signing = true
                enableV3Signing = true
            }
        }
    }

    buildTypes {
        getByName("release") {
            isMinifyEnabled = false
            isShrinkResources = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            val ksPath = System.getenv("ANDROID_KEYSTORE_PATH")
            if (!ksPath.isNullOrBlank() && file(ksPath).exists()) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        jniLibs {
            useLegacyPackaging = true
        }
    }
}

base {
    archivesName.set("mwExtendedRoutes-v${android.defaultConfig.versionName}")
}

val generateCompositeAppIcons by tasks.registering {
    description = "Composites root Icon.png with crisp Lanczos-3 downscaling + bottom-left #8924C4 shield badge and monochrome notification/tile icons"
    doLast {
        System.setProperty("java.awt.headless", "true")
        val resDir = project.file("src/main/res")
        // Удаляем старые векторные заглушки, чтобы anydpi не перекрывал сгенерированные PNG
        project.file("src/main/res/drawable/ic_vpn_tile.xml").delete()
        project.file("src/main/res/drawable/ic_launcher_foreground.xml").delete()

        fun applyQualityHints(g: Graphics2D) {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
            g.setRenderingHint(RenderingHints.KEY_ALPHA_INTERPOLATION, RenderingHints.VALUE_ALPHA_INTERPOLATION_QUALITY)
            g.setRenderingHint(RenderingHints.KEY_COLOR_RENDERING, RenderingHints.VALUE_COLOR_RENDER_QUALITY)
            g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE)
        }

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
        fun lanczosWeight(xIn: Double, a: Double): Double {
            val x = abs(xIn)
            if (x >= a) return 0.0
            return sinc(x) * sinc(x / a)
        }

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

        val rootIconFile = listOf("Icon.png", "icon.png", "ICON.PNG")
            .map { rootProject.file(it) }
            .firstOrNull { it.exists() && it.isFile }

        val baseImg = BufferedImage(1024, 1024, BufferedImage.TYPE_INT_ARGB)
        run {
            val g = baseImg.createGraphics()
            applyQualityHints(g)
            val loaded = rootIconFile?.let { runCatching { ImageIO.read(it) }.getOrNull() }
            if (loaded != null) {
                val side = maxOf(loaded.width, loaded.height)
                val sq = if (loaded.width == loaded.height) loaded else BufferedImage(side, side, BufferedImage.TYPE_INT_ARGB).also { b ->
                    val gb = b.createGraphics()
                    applyQualityHints(gb)
                    gb.drawImage(loaded, (side - loaded.width) / 2, (side - loaded.height) / 2, null)
                    gb.dispose()
                }
                val resampled = resampleLanczosLinear(sq, 1024)
                g.drawImage(resampled, 0, 0, 1024, 1024, null)
            } else {
                g.paint = GradientPaint(0f, 0f, Color(0x0B, 0x12, 0x20), 1024f, 1024f, Color(0x17, 0x25, 0x54))
                g.fill(RoundRectangle2D.Double(64.0, 64.0, 896.0, 896.0, 210.0, 210.0))
            }
            g.dispose()
        }

        // Координаты фиолетового щита (#8924C4) с галочкой в левой нижней четверти (x: 0..512, y: 512..1024)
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

        // 1. Полноцветная композитная иконка 1024x1024 с фиолетовым шилдиком #8924C4 в левой нижней четверти
        val colorComposite = BufferedImage(1024, 1024, BufferedImage.TYPE_INT_ARGB)
        run {
            val g = colorComposite.createGraphics()
            applyQualityHints(g)
            g.drawImage(baseImg, 0, 0, 1024, 1024, null)
            g.color = Color(0x00, 0x00, 0x00, 76)
            g.stroke = BasicStroke(20f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
            g.draw(shieldPath)
            g.color = Color(0x89, 0x24, 0xC4)
            g.fill(shieldPath)
            g.stroke = BasicStroke(7f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
            g.draw(shieldPath)
            g.color = Color.WHITE
            g.fill(checkPath)
            g.stroke = BasicStroke(5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
            g.draw(checkPath)
            g.dispose()
        }

        // 2. Монохромная иконка 1024x1024 для статус-бара, центра уведомлений и Quick Settings Tile
        val monoComposite = BufferedImage(1024, 1024, BufferedImage.TYPE_INT_ARGB)
        for (y in 0 until 1024) {
            for (x in 0 until 1024) {
                val argb = baseImg.getRGB(x, y)
                val a = (argb ushr 24) and 0xFF
                if (a >= 16) {
                    val r = (argb ushr 16) and 0xFF
                    val gr = (argb ushr 8) and 0xFF
                    val b = argb and 0xFF
                    val lum = (0.299 * r + 0.587 * gr + 0.114 * b) / 255.0
                    val outA = ((a / 255.0) * (0.30 + 0.70 * lum) * 255.0).toInt().coerceIn(0, 255)
                    monoComposite.setRGB(x, y, (outA shl 24) or 0x00FFFFFF)
                }
            }
        }
        run {
            val g = monoComposite.createGraphics()
            applyQualityHints(g)
            g.composite = AlphaComposite.Clear
            g.stroke = BasicStroke(30f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
            g.draw(shieldPath)
            g.composite = AlphaComposite.SrcOver
            g.color = Color.WHITE
            g.fill(shieldPath)
            g.stroke = BasicStroke(6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
            g.draw(shieldPath)
            g.composite = AlphaComposite.Clear
            g.fill(checkPath)
            g.dispose()
        }

        fun writeScaledPng(src: BufferedImage, outFile: File, size: Int, insetRatio: Double = 1.0) {
            outFile.parentFile?.mkdirs()
            val dst = if (insetRatio < 0.999) {
                val innerPx = (size * insetRatio).toInt().coerceAtLeast(1)
                val innerImg = resampleLanczosLinear(src, innerPx)
                val padded = BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB)
                val g = padded.createGraphics()
                g.composite = AlphaComposite.SrcOver
                val ox = (size - innerPx) / 2
                val oy = (size - innerPx) / 2
                g.drawImage(innerImg, ox, oy, null)
                g.dispose()
                padded
            } else {
                resampleLanczosLinear(src, size)
            }
            ImageIO.write(dst, "PNG", outFile)
        }

        val mipmapSizes = listOf(
            "mipmap-mdpi" to 48,
            "mipmap-hdpi" to 72,
            "mipmap-xhdpi" to 96,
            "mipmap-xxhdpi" to 144,
            "mipmap-xxxhdpi" to 192
        )
        for ((folder, px) in mipmapSizes) {
            writeScaledPng(colorComposite, File(resDir, "$folder/ic_launcher.png"), px, 1.0)
            writeScaledPng(colorComposite, File(resDir, "$folder/ic_launcher_round.png"), px, 1.0)
        }
        // Слои для Adaptive Icon (API 26+) с безопасным отступом 70% внутри 108dp маски
        writeScaledPng(colorComposite, File(resDir, "mipmap-xxxhdpi/ic_launcher_fg.png"), 432, 0.70)
        writeScaledPng(monoComposite, File(resDir, "mipmap-xxxhdpi/ic_launcher_mono.png"), 432, 0.70)

        val notifySizes = listOf(
            "drawable-mdpi" to 24,
            "drawable-hdpi" to 36,
            "drawable-xhdpi" to 48,
            "drawable-xxhdpi" to 72,
            "drawable-xxxhdpi" to 96
        )
        for ((folder, px) in notifySizes) {
            writeScaledPng(monoComposite, File(resDir, "$folder/ic_vpn_tile.png"), px, 0.94)
        }
    }
}

tasks.named("preBuild") {
    dependsOn(generateCompositeAppIcons)
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.10.01")
    implementation(composeBom)

    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.material3:material3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("com.google.zxing:core:3.5.3")
    implementation("com.journeyapps:zxing-android-embedded:4.3.0")
}
