import org.jetbrains.compose.desktop.application.dsl.TargetFormat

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
                menuGroup = "mwExtendedRoutes"
                shortcut = true
                dirChooser = true
                perUserInstall = false
            }
            linux {
                packageName = "mwextendedroutes"
                menuGroup = "Network"
            }
        }
    }
}
