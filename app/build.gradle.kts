import java.awt.AlphaComposite
import java.awt.BasicStroke
import java.awt.Color
import java.awt.GradientPaint
import java.awt.RenderingHints
import java.awt.geom.GeneralPath
import java.awt.geom.RoundRectangle2D
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO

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
        versionCode = 30
        versionName = System.getenv("ANDROID_VERSION_NAME")?.takeIf { it.isNotBlank() } ?: "0.6.1"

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
    description = "Composites root Icon.png (1024x1024) with bottom-left blue shield badge and generates multi-step smoothed launcher + monochrome notification/tile icons"
    doLast {
        System.setProperty("java.awt.headless", "true")
        val resDir = project.file("src/main/res")
        // Удаляем старые векторные заглушки, чтобы anydpi не перекрывал сгенерированные PNG
        project.file("src/main/res/drawable/ic_vpn_tile.xml").delete()
        project.file("src/main/res/drawable/ic_launcher_foreground.xml").delete()

        fun applyQualityHints(g: java.awt.Graphics2D) {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDERING_QUALITY)
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
            g.setRenderingHint(RenderingHints.KEY_ALPHA_INTERPOLATION, RenderingHints.VALUE_ALPHA_INTERPOLATION_QUALITY)
            g.setRenderingHint(RenderingHints.KEY_COLOR_RENDERING, RenderingHints.VALUE_COLOR_RENDER_QUALITY)
            g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE)
        }

        // 3x3 Гауссово сглаживание в premultiplied-alpha пространстве (убирает резкие пиксельные «ступеньки» и ореолы на прозрачном фоне)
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

        // Многоступенчатое прогрессивное уменьшение (1024 -> 512 -> 256 -> 128 -> ...) с предварительной фильтрацией на каждом шаге
        fun smoothDownscale(src: BufferedImage, targetSize: Int, insetRatio: Double = 1.0): BufferedImage {
            var current = if (insetRatio < 0.999) {
                val padded = BufferedImage(src.width, src.height, BufferedImage.TYPE_INT_ARGB)
                val g = padded.createGraphics()
                applyQualityHints(g)
                val drawW = (src.width * insetRatio).toInt().coerceAtLeast(1)
                val drawH = (src.height * insetRatio).toInt().coerceAtLeast(1)
                val ox = (src.width - drawW) / 2
                val oy = (src.height - drawH) / 2
                g.drawImage(src, ox, oy, drawW, drawH, null)
                g.dispose()
                padded
            } else {
                src
            }
            current = gaussianSmoothPremultiplied(current)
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

        // Координаты исходного синего щита с галочкой в левой нижней четверти (x: 0..512, y: 512..1024 на всю четверть)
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

        // 1. Полноцветная композитная иконка 1024x1024 с мягким антиалиасингом контура щита и скруглёнными углами
        val colorComposite = BufferedImage(1024, 1024, BufferedImage.TYPE_INT_ARGB)
        run {
            val g = colorComposite.createGraphics()
            applyQualityHints(g)
            g.drawImage(baseImg, 0, 0, 1024, 1024, null)
            // Мягкая полупрозрачная тень-ореол для плавного перехода между щитом и базовой иконкой
            g.color = Color(0x00, 0x00, 0x00, 38)
            g.stroke = BasicStroke(18f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
            g.draw(shieldPath)
            g.color = Color(0x25, 0x63, 0xEB, 120)
            g.stroke = BasicStroke(10f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
            g.draw(shieldPath)
            // Основная заливка щита со скруглённым обводом
            g.color = Color(0x25, 0x63, 0xEB)
            g.fill(shieldPath)
            g.stroke = BasicStroke(6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
            g.draw(shieldPath)
            // Белая галочка с мягким скруглением углов
            g.color = Color.WHITE
            g.fill(checkPath)
            g.stroke = BasicStroke(4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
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
            // Прозрачный контур вокруг щита, чтобы он чётко отделялся от монохромной подложки Icon.png
            g.composite = AlphaComposite.Clear
            g.stroke = BasicStroke(30f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
            g.draw(shieldPath)
            // Белый силуэт щита
            g.composite = AlphaComposite.SrcOver
            g.color = Color.WHITE
            g.fill(shieldPath)
            g.stroke = BasicStroke(6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
            g.draw(shieldPath)
            // Прозрачный вырез галочки внутри щита
            g.composite = AlphaComposite.Clear
            g.fill(checkPath)
            g.dispose()
        }

        fun writeScaledPng(src: BufferedImage, outFile: File, size: Int, insetRatio: Double = 1.0) {
            outFile.parentFile?.mkdirs()
            val dst = smoothDownscale(src, size, insetRatio)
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
}
