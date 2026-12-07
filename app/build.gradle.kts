import java.awt.AlphaComposite
import java.awt.BasicStroke
import java.awt.Color
import java.awt.GradientPaint
import java.awt.RenderingHints
import java.awt.geom.GeneralPath
import java.awt.geom.RoundRectangle2D
import java.awt.image.BufferedImage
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
        versionCode = 29
        versionName = System.getenv("ANDROID_VERSION_NAME")?.takeIf { it.isNotBlank() } ?: "0.6.0"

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
    description = "Composites root Icon.png (1024x1024) with bottom-left blue shield badge and generates launcher + monochrome notification/tile icons"
    doLast {
        System.setProperty("java.awt.headless", "true")
        val resDir = project.file("src/main/res")
        // Удаляем старые векторные заглушки, чтобы anydpi не перекрывал сгенерированные PNG
        project.file("src/main/res/drawable/ic_vpn_tile.xml").delete()
        project.file("src/main/res/drawable/ic_launcher_foreground.xml").delete()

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

        // Координаты исходного синего щита с галочкой в левой нижней четверти (x: 0..512, y: 512..1024 на всю четверть)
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

        // 1. Полноцветная композитная иконка 1024x1024 (Icon.png + синий щит с галочкой в левой нижней четверти)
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

        // 2. Монохромная иконка 1024x1024 для статус-бара, центра уведомлений и Quick Settings Tile
        val monoComposite = BufferedImage(1024, 1024, BufferedImage.TYPE_INT_ARGB)
        for (y in 0 until 1024) {
            for (x in 0 until 1024) {
                val argb = baseImg.getRGB(x, y)
                val a = (argb ushr 24) and 0xFF
                if (a >= 20) {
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
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
            // Прозрачный контур вокруг щита, чтобы он чётко отделялся от монохромной подложки Icon.png
            g.composite = AlphaComposite.Clear
            g.stroke = BasicStroke(28f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
            g.draw(shieldPath)
            // Белый силуэт щита
            g.composite = AlphaComposite.SrcOver
            g.color = Color.WHITE
            g.fill(shieldPath)
            // Прозрачный вырез галочки внутри щита
            g.composite = AlphaComposite.Clear
            g.fill(checkPath)
            g.dispose()
        }

        fun writeScaledPng(src: BufferedImage, outFile: java.io.File, size: Int, insetRatio: Double = 1.0) {
            outFile.parentFile?.mkdirs()
            val dst = BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB)
            val g = dst.createGraphics()
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
            val drawSize = (size * insetRatio).toInt().coerceAtLeast(1)
            val offset = (size - drawSize) / 2
            g.drawImage(src, offset, offset, drawSize, drawSize, null)
            g.dispose()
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
            writeScaledPng(colorComposite, java.io.File(resDir, "$folder/ic_launcher.png"), px, 1.0)
            writeScaledPng(colorComposite, java.io.File(resDir, "$folder/ic_launcher_round.png"), px, 1.0)
        }
        // Слои для Adaptive Icon (API 26+) с безопасным отступом 70% внутри 108dp маски
        writeScaledPng(colorComposite, java.io.File(resDir, "mipmap-xxxhdpi/ic_launcher_fg.png"), 432, 0.70)
        writeScaledPng(monoComposite, java.io.File(resDir, "mipmap-xxxhdpi/ic_launcher_mono.png"), 432, 0.70)

        val notifySizes = listOf(
            "drawable-mdpi" to 24,
            "drawable-hdpi" to 36,
            "drawable-xhdpi" to 48,
            "drawable-xxhdpi" to 72,
            "drawable-xxxhdpi" to 96
        )
        for ((folder, px) in notifySizes) {
            writeScaledPng(monoComposite, java.io.File(resDir, "$folder/ic_vpn_tile.png"), px, 0.94)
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
