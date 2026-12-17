package ru.mwar.extendedroutes.service

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import ru.mwar.extendedroutes.data.CoreState
import ru.mwar.extendedroutes.jni.CoreBridge
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.Socket
import java.net.URL
import java.util.Locale
import java.util.concurrent.Callable
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.roundToInt

enum class ByeDpiTestScope(val label: String) {
    ALL("Все"),
    FAVORITES("Включённые"),
    CURRENT("Текущая"),
    SNI_ONLY("Только SNI")
}

enum class ByeDpiResultSort(val label: String) {
    SCORE("По рейтингу"),
    LATENCY("По пингу"),
    SPEED("По скорости")
}

enum class ByeDpiTestSniMode(val label: String) {
    CURRENT("Текущий"),
    ENABLED("Включённые"),
    ALL("Все")
}

data class ByeDpiPreset(
    val title: String,
    val description: String,
    val args: String,
    val isCustom: Boolean = false,
    val isSynced: Boolean = false
)

data class ByeDpiSiteCheckResult(
    val domain: String,
    val ok: Boolean,
    val statusLabel: String,
    val latencyMs: Long
)

data class ByeDpiSpeedTestResult(
    val ok: Boolean,
    val youtubeMbps: Double,
    val youtubeBytes: Long,
    val youtubeStalled: Boolean,
    val cdnMbps: Double,
    val cdnBytes: Long,
    val cdnStalled: Boolean,
    val effectiveMbps: Double,
    val summaryLabel: String
)

data class ByeDpiStrategyTestResult(
    val title: String,
    val args: String,
    val resolvedArgs: String,
    val sni: String,
    val successCount: Int,
    val totalCount: Int,
    val scorePercent: Int,
    val avgLatencyMs: Long,
    val siteResults: List<ByeDpiSiteCheckResult>,
    val usesSni: Boolean = true,
    val speedTest: ByeDpiSpeedTestResult? = null
) {
    fun targetHitsCount(targets: List<String>): Int {
        if (targets.isEmpty()) return 0
        return targets.count { t ->
            val norm = ByeDpiSettings.normalizeTargetDomain(t)
            siteResults.any { sc ->
                sc.ok && ByeDpiSettings.domainMatchesTarget(sc.domain, norm)
            }
        }
    }

    fun targetAvgLatencyMs(targets: List<String>): Long {
        if (targets.isEmpty()) return if (avgLatencyMs > 0L) avgLatencyMs else Long.MAX_VALUE
        val matched = targets.mapNotNull { t ->
            val norm = ByeDpiSettings.normalizeTargetDomain(t)
            siteResults.firstOrNull { sc ->
                sc.ok && ByeDpiSettings.domainMatchesTarget(sc.domain, norm)
            }?.latencyMs?.takeIf { it > 0L }
        }
        return if (matched.isNotEmpty()) matched.sum() / matched.size else Long.MAX_VALUE
    }

    fun tierHitsList(priorityGroups: List<List<String>>): List<Int> {
        if (priorityGroups.isEmpty()) return emptyList()
        return priorityGroups.map { tier -> targetHitsCount(tier) }
    }

    fun reachedAllTiers(priorityGroups: List<List<String>>): Boolean {
        if (priorityGroups.isEmpty()) return successCount > 0 && successCount >= totalCount
        return priorityGroups.all { tier -> tier.isNotEmpty() && targetHitsCount(tier) >= tier.size }
    }

    fun effectiveSpeedMbps(): Double {
        val sp = speedTest ?: return 0.0
        if (!sp.ok || sp.youtubeStalled) return 0.0
        return sp.effectiveMbps.takeIf { !it.isNaN() && it > 0.0 } ?: 0.0
    }

    fun priorityAvgLatencyMs(priorityGroups: List<List<String>>): Long {
        val flat = priorityGroups.flatten().distinct()
        if (flat.isNotEmpty()) {
            val tLat = targetAvgLatencyMs(flat)
            if (tLat in 1L until Long.MAX_VALUE) return tLat
        }
        return if (avgLatencyMs > 0L) avgLatencyMs else Long.MAX_VALUE
    }
}

enum class ByeDpiScanKind(val key: String, val label: String) {
    MANUAL("manual", "Ручной"),
    AUTO_FULL("auto_full", "Авто-полный"),
    AUTO_TOP20("auto_top20", "Топ-20");

    companion object {
        fun fromKey(k: String?): ByeDpiScanKind =
            entries.firstOrNull { it.key.equals(k, ignoreCase = true) } ?: MANUAL
    }
}

data class ByeDpiManualScanFilter(
    val enabled: Boolean = true,
    val best: Boolean = true,
    val blacklisted: Boolean = false
) {
    val all: Boolean get() = enabled && best && blacklisted
    val hasAny: Boolean get() = enabled || best || blacklisted
}

data class ByeDpiStrategyScanEntry(
    val timestampMs: Long,
    val scanKind: ByeDpiScanKind,
    val tierHits: List<Int>,
    val tierTotals: List<Int>,
    val passed: Int,
    val total: Int,
    val avgLatencyMs: Long,
    val speedMbps: Double,
    val bestSni: String,
    val resolvedArgs: String,
    val passedPrimaryTier: Boolean
) {
    fun shortLabel(): String {
        val tierStr = if (tierHits.isNotEmpty() && tierTotals.isNotEmpty()) {
            tierHits.zip(tierTotals).joinToString("|") { (h, t) -> "$h/$t" }
        } else {
            "$passed/$total"
        }
        val spdStr = if (speedMbps > 0.0) " · " + String.format(Locale.US, "%.1fM", speedMbps) else ""
        val msStr = if (avgLatencyMs in 1L..99998L) " · ${avgLatencyMs}мс" else ""
        return "[$tierStr$spdStr$msStr]"
    }
}

data class ByeDpiStrategyHistoryRecord(
    val strategyKey: String,
    val title: String,
    val templateArgs: String,
    val usesSni: Boolean,
    val lastScans: List<ByeDpiStrategyScanEntry> = emptyList(),
    val consecutiveFails: Int = 0,
    val blacklisted: Boolean = false,
    val blacklistReason: String = ""
) {
    val latestScan: ByeDpiStrategyScanEntry? get() = lastScans.firstOrNull()

    fun avgTierHits(tierIndex: Int): Double {
        val vals = lastScans.mapNotNull { it.tierHits.getOrNull(tierIndex) }
        return if (vals.isNotEmpty()) vals.average() else 0.0
    }

    fun avgSpeedMbps(): Double {
        val vals = lastScans.map { it.speedMbps }.filter { it > 0.0 }
        return if (vals.isNotEmpty()) vals.average() else 0.0
    }

    fun avgLatencyMs(): Long {
        val vals = lastScans.map { it.avgLatencyMs }.filter { it in 1L..99998L }
        return if (vals.isNotEmpty()) vals.sum() / vals.size else Long.MAX_VALUE
    }

    fun summary3ScansLabel(): String {
        if (lastScans.isEmpty()) return "Нет сканирований"
        return lastScans.take(3).joinToString(" ← ") { it.shortLabel() }
    }
}

data class ByeDpiHistoryStoreData(
    val records: Map<String, ByeDpiStrategyHistoryRecord> = emptyMap(),
    val lastAutoFullScanMs: Long = 0L,
    val lastNetworkFullScanMs: Long = 0L,
    val lastMiniScanMs: Long = 0L
)

data class ByeDpiTestPlanItem(
    val strategyKey: String,
    val title: String,
    val rawArgs: String,
    val sni: String,
    val usesSni: Boolean
)

data class ByeDpiStrategyGroupResult(
    val strategyKey: String,
    val title: String,
    val templateArgs: String,
    val usesSni: Boolean,
    val bestResult: ByeDpiStrategyTestResult,
    val sniResults: List<ByeDpiStrategyTestResult>
)

data class ByeDpiSniSummaryItem(
    val sni: String,
    val runsCount: Int,
    val avgScorePercent: Int,
    val bestScorePercent: Int,
    val avgLatencyMs: Long,
    val avgSpeedMbps: Double = 0.0
)

data class ByeDpiSavedTestCache(
    val groupedResults: List<ByeDpiStrategyGroupResult> = emptyList(),
    val sniSummaries: List<ByeDpiSniSummaryItem> = emptyList(),
    val savedAtMs: Long = 0L
)

data class ByeDpiGithubSyncResult(
    val ok: Boolean,
    val addedStrategies: Int,
    val totalSyncedStrategies: Int,
    val addedTestSites: Int,
    val totalTestSites: Int,
    val message: String
)

data class ByeDpiSettings(
    val enabled: Boolean = true,
    val args: String = DEFAULT_ARGS,
    val selectedSni: String = DEFAULT_FAKE_SNI
) {
    companion object {
        const val LISTEN_HOST = "127.0.0.1"
        const val LISTEN_PORT = 10809
        const val TEST_PORT = 10819
        const val TEST_PARALLEL_WORKERS = 4
        const val DEFAULT_ARGS = "--split 1 --disorder 3 --oob 1 --tlsrec 3+h"
        const val DEFAULT_FAKE_SNI = "gosuslugi.ru"

        // 5 закреплённых рекомендуемых SNI (всегда вверху списка, стандартные не удаляются, но могут отключаться)
        val PINNED_RECOMMENDED_SNI: List<String> = listOf(
            "gosuslugi.ru",
            "ya.ru",
            "vk.com",
            "st.ozone.ru",
            "google.com"
        )

        val DEFAULT_SNI_LIST: List<String> = PINNED_RECOMMENDED_SNI + listOf(
            "yandex.ru",
            "sberbank.ru",
            "mail.ru",
            "rutube.ru",
            "ok.ru",
            "rzd.ru",
            "wb.ru",
            "avito.ru",
            "dzen.ru",
            "2gis.ru",
            "hh.ru",
            "lenta.ru",
            "www.google.com",
            "gstatic.com",
            "www.gstatic.com",
            "googleapis.com",
            "cloudflare.com",
            "one.one.one.one"
        )

        // Целевые сайты по умолчанию для Умного режима стратегий (Приоритет #1: YouTube + медиа-домены)
        val DEFAULT_SMART_TARGETS: List<String> = listOf(
            "youtube.com",
            "googlevideo.com",
            "i.ytimg.com"
        )

        val DEFAULT_SMART_PRIORITY_GROUPS: List<List<String>> = listOf(
            listOf("youtube.com", "googlevideo.com", "i.ytimg.com")
        )

        // Только реальные DPI-блокируемые/замедляемые сайты (исключены геоблокировки вроде ChatGPT/Netflix/Spotify/TikTok)
        val SMART_TARGET_PRESETS: List<Pair<String, List<String>>> = listOf(
            "YouTube" to listOf("youtube.com", "googlevideo.com", "i.ytimg.com"),
            "Discord" to listOf("discord.com", "gateway.discord.gg"),
            "Instagram" to listOf("instagram.com"),
            "Facebook" to listOf("facebook.com"),
            "Telegram Web" to listOf("telegram.org"),
            "X / Twitter" to listOf("x.com"),
            "Twitch" to listOf("twitch.tv"),
            "SoundCloud" to listOf("soundcloud.com"),
            "RuTracker" to listOf("rutracker.org")
        )

        fun normalizeTargetDomain(raw: String): String =
            raw.trim()
                .lowercase()
                .removePrefix("https://")
                .removePrefix("http://")
                .substringBefore("/")
                .substringBefore("?")
                .substringBefore(":")
                .removePrefix("www.")
                .trim()

        fun domainMatchesTarget(siteDomain: String, targetDomain: String): Boolean {
            val s = normalizeTargetDomain(siteDomain)
            val t = normalizeTargetDomain(targetDomain)
            if (s.isEmpty() || t.isEmpty()) return false
            return s == t || s.endsWith(".$t") || t.endsWith(".$s")
        }

        // Актуальная база DPI-проверяемых доменов (без сервисов с серверной/геоблокировкой IP)
        val DEFAULT_TEST_SITES: List<String> = listOf(
            "youtube.com",
            "i.ytimg.com",
            "redirector.googlevideo.com",
            "discord.com",
            "cdn.discordapp.com",
            "gateway.discord.gg",
            "instagram.com",
            "x.com",
            "facebook.com",
            "threads.net",
            "telegram.org",
            "twitch.tv",
            "soundcloud.com",
            "rutracker.org",
            "ntc.party",
            "medium.com",
            "cloudflare-ech.com"
        )

        private val BASE_PRESETS = listOf(
            ByeDpiPreset(
                title = "Сбалансированный (YouTube + соцсети)",
                description = "Split + Disorder + OOB + TLS Record (универсальный)",
                args = "--split 1 --disorder 3 --oob 1 --tlsrec 3+h"
            ),
            ByeDpiPreset(
                title = "Быстрый TLS Record + Disorder",
                description = "Минимальная задержка, хорошо работает на Wi-Fi и роутерах",
                args = "--disorder 1 --tlsrec 1+s"
            ),
            ByeDpiPreset(
                title = "Мобильный 4G/5G (OOB + Split)",
                description = "Усиленное разбиение SNI для мобильных операторов",
                args = "--split 2 --disorder 3 --oob 1 --tlsrec 1+s"
            ),
            ByeDpiPreset(
                title = "Строгий DPI (Fake TTL + Disorder)",
                description = "Подмена TTL=8 + Disorder для жёсткой фильтрации",
                args = "--fake -1 --ttl 8 --disorder 1 --tlsrec 1+s"
            ),
            ByeDpiPreset(
                title = "Авто-подбор (torst fallback)",
                description = "Применяет обход только при RST или таймауте от провайдера",
                args = "--auto=torst --disorder 1 --tlsrec 1+s --oob 1"
            ),
            ByeDpiPreset(
                title = "ByeByeDPI #9 (Каскад Split + Disorder + OOB)",
                description = "Рекомендуемая стратегия #L9 из romanvht/ByeByeDPI (d1 + q2 + каскад 3..35+s)",
                args = "-d1 -q2 -a1 -At,r,s,c -s5 -o1+s -d3+s -s6+s -d9+s -s12+s -d15+s -s20+s -d25+s -s30+s -d35+s -a1"
            )
        )

        // Полный набор стратегий из romanvht/ByeByeDPI (app/src/main/assets/proxytest_strategies.list)
        private val BYEBYEDPI_STRATEGIES: List<Pair<Int, String>> = listOf(
            1 to "-s3:5:2+sm -f-200 -Qr -a1 -At,r,s,c -d1 -s4+sm -s8+sm -d10:3:4+sm -a1 -At,r,s,c -o2 -f-30 -At,r,s,c -Mh -r6+s -s2:7:2+sm -s16:6:3+sm -f-250 -a1 -At,r,s,c -s3+sm -s6+sm -s7+sm -q30+sm -a1",
            2 to "-d1 -d3:5:3+s -r1+s -a1",
            3 to "-q2 -s4 -s3+s -r3+s -s5+s -s6+s -s7+s -s9+s -Mh,d,r -a1 -At,r,s,c -s2+s -r2+s -d4+s -d5+s -s6+s -s7+s -d8+s -a1",
            4 to "-o1 -a1 -At,r,s,c -s1 -s5+s -s10+s -s15+s -s20+s -r1+s -a1 -At,r,s,c -s1 -s5+s -s10+s -s15+s -s20+s -a1",
            5 to "-n {sni} -Qr -s1+sm -f-204 -a1 -At,r,s,c -d1 -s3+s -s5+s -a1 -At,r,s,c -o2 -f-43 -a1 -At,r,s,c -r6 -Mh -s1+s -s3+sm -a1",
            6 to "-n {sni} -Qr -f-205 -a1 -At,r,s,c -s1:3:2+sm -a1 -At,r,s,c -s5:8:2+sm -a1 -At,r,s,c -d3 -q7 -r6 -Mh -f-43 -a1",
            7 to "-d1+s -s50+s -a1 -At,r,s,c -f20 -r2+s -a1 -At,r,s,c -d2 -s1+s -s5+s -s10+s -s15+s -s25+s -s35+s -s50+s -s60+s -a1",
            8 to "-o1 -a1 -At,r,s,c -f-1 -a1 -At,r,s,c -d1+sm -a1 -At,r,s,c -n {sni} -Qr -f1 -d1+sm -s2+sm -S -a1",
            10 to "-f1+nm -t6 -a1 -At,r,s,c -s1+sm -a1 -At,r,s,c -s5+sm -a1 -At,r,s,c -d3 -q7 -r6 -Mh -a1",
            11 to "-d1 -s1+s -d3+s -s6+s -d9+s -s12+s -d15+s -s20+s -d25+s -s30+s -d35+s -a1",
            12 to "-d1 -s1+s -d2+s -s3+s -d6+s -s12+s -d14+s -s20+s -d24+s -s30+s -a1",
            13 to "-o1 -a1 -At,r,s,c -f-1 -a1 -At,r,s,c -o1 -a1 -At,r,s,c -r1+s -f-1 -t6 -a1",
            14 to "-d1 -s1+s -s3+s -s6+s -s9+s -s12+s -s15+s -s20+s -s30+s -a1",
            15 to "-d1 -d3+s -s5+s -d6+s -s7+s -d8+s -s10+s -a1 -t12 -At,r,s,c -r6",
            16 to "-q1 -f2 -q3+h -n {sni} -Qr -r1+s -t15 -a1",
            17 to "-n {sni} -o2 -d2:5:2+h -o50+s -f-4 -r2+s -a1",
            18 to "-f-1 -Qr -a1 -At,r,s,c -r1+s -d8+s -a1",
            19 to "-r-1+s -s3:7:2+sm -d16:3:1+sm -o20+sm -f300+s -f-1 -Qr -a1",
            20 to "-o2 -O4 -a1 -At,r,s,c -s5 -o1+s -r20+s -a1",
            21 to "-o1 -r-5+se -a1 -At,r,s,c -d1 -n {sni} -Qr -f-1 -a1",
            22 to "-f-1 -a1",
            23 to "-n {sni} -Qr -d2 -o3 -f6 -d11 -f9+hm -t7 -a1",
            24 to "-r5+s -s25+s -a1 -At,r,s,c -s50 -r5+s -s50+s -a1",
            25 to "-d1 -d3+s -s6+s -d9+s -s20+s -d25+s -s30+s -a1",
            26 to "-d9+s -q20+s -s25+s -t5 -a1 -At,r,s,c -r1+s -a1",
            27 to "-q1+s -o5+s -s14+s -s29+s -s30+s -f-1 -S -a1",
            28 to "-d1 -s1+s -o2+s -r1+s -e1 -m1 -f-1 -t2 -a1",
            29 to "-d1 -o2 -a1 -At,r,s,c -o1 -a1 -At,r,s,c -f-1 -r1+s -a1",
            30 to "-d1 -s4 -d8 -s1+s -d5+s -s10+s -d20+s -a1",
            31 to "-f-1 -n {sni} -Qr -r6 -t4 -a1",
            32 to "-d5+sm -t4 -a1",
            33 to "-o1 -a1 -At,r,s,c -q1 -a1 -At,r,s,c -f-1 -r1+s -a1",
            34 to "-q1 -a1 -At,r,s,c -o1 -a1 -At,r,s,c -f-1 -r1+s -a1",
            35 to "-s4+s -r9+s -a1",
            36 to "-o1 -r1+s -s1+s -d3+s -a1",
            37 to "-q1+s -o5+s -s29+s -f-1 -S -a1",
            38 to "-n {sni} -Qr -m2 -f-1 -a1",
            39 to "-d1 -s1+s -r1+s -f-1 -t8 -a1",
            40 to "-o1 -a1 -At,r,s,c -f1+nm -t6 -a1",
            41 to "-n {sni} -Qr -f-1 -r1+s -a1",
            42 to "-n {sni} -Qr -d1 -f-1 -a1",
            43 to "-s1 -d3+s -a1 -At,r,s,c -r1+s -a1",
            44 to "-f-1 -t8 -n {sni} -a1",
            46 to "-f64+se -n {sni} -t5 -a1",
            47 to "-o1 -a1 -At,r,s,c -d1 -a1",
            48 to "-d1+s -r6 -a1",
            49 to "-r8 -o2 -s7 -q4+s -a1",
            50 to "-o1 -f-1 -r-5+se -a1",
            51 to "-o2 -d6+s -q5+hm -a1",
            52 to "-s5+s -s35+s -m3 -a1",
            53 to "-f-1+sm -t7 -m2 -a1",
            54 to "-o1 -r-5+se -a1",
            55 to "-o1+s -d3+s -a1",
            56 to "-o1 -s4 -s6 -a1",
            57 to "-q1 -r25+s -a1",
            58 to "-d1 -s3+s -a1",
            59 to "-o3 -d7 -a1",
            60 to "-d7 -a1"
        )

        val PRESETS: List<ByeDpiPreset> = BASE_PRESETS + BYEBYEDPI_STRATEGIES.map { (lineNum, rawStrategy) ->
            val hasSni = rawStrategy.contains("{sni}")
            val resolvedArgs = rawStrategy.replace("{sni}", DEFAULT_FAKE_SNI)
            ByeDpiPreset(
                title = "ByeByeDPI #$lineNum",
                description = if (hasSni) {
                    "Стратегия #$lineNum из proxytest_strategies.list (поддерживает смену Fake SNI)"
                } else {
                    "Стратегия #$lineNum из romanvht/ByeByeDPI (proxytest_strategies.list)"
                },
                args = resolvedArgs
            )
        }

        fun applySniToArgs(rawArgs: String, sni: String, injectIfMissing: Boolean = false): String {
            val cleanSni = sni.trim().ifEmpty { DEFAULT_FAKE_SNI }
            val trimmed = rawArgs.trim()
            if (trimmed.contains("{sni}")) {
                return trimmed.replace("{sni}", cleanSni)
            }
            val dashNRegex = Regex("(^|\\s)(-n|--fake-sni)\\s+([^\\s]+)")
            if (dashNRegex.containsMatchIn(trimmed)) {
                return dashNRegex.replace(trimmed) { m ->
                    "${m.groupValues[1]}${m.groupValues[2]} $cleanSni"
                }
            }
            return if (injectIfMissing) {
                when {
                    trimmed.isEmpty() -> "-n $cleanSni -Qr -f-1 -a1"
                    Regex("(^|\\s)-f").containsMatchIn(trimmed) -> "-n $cleanSni $trimmed"
                    else -> "-n $cleanSni -Qr -f-1 $trimmed"
                }
            } else {
                trimmed
            }
        }

        fun extractSniFromArgs(rawArgs: String, fallbackSni: String = DEFAULT_FAKE_SNI): String {
            val dashNRegex = Regex("(^|\\s)(?:-n|--fake-sni)\\s+([^\\s]+)")
            val match = dashNRegex.find(rawArgs) ?: return fallbackSni
            val token = match.groupValues[2].trim().trim('"', '\'')
            return if (token.isNotEmpty() && token != "{sni}") token else fallbackSni
        }

        fun usesFakeSni(rawArgs: String): Boolean {
            val trimmed = rawArgs.trim()
            if (trimmed.contains("{sni}")) return true
            return Regex("(^|\\s)(?:-n|--fake-sni)\\s+([^\\s]+)").containsMatchIn(trimmed)
        }

        fun normalizeStrategyTemplate(args: String): String {
            val dashNRegex = Regex("(^|\\s)(?:-n|--fake-sni)\\s+([^\\s]+)")
            return dashNRegex.replace(args.trim().replace(Regex("\\s+"), " ")) { m ->
                "${m.groupValues[1]}-n {sni}"
            }
        }
    }
}

object ByeDpiPrefs {
    private const val PREF_NAME = "mw_byedpi_prefs"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_ARGS = "args"
    private const val KEY_SELECTED_SNI = "selected_sni"
    private const val KEY_CUSTOM_PRESETS = "custom_presets_json"
    private const val KEY_SYNCED_PRESETS = "synced_presets_json"
    private const val KEY_RECENT_PRESETS = "recent_presets_json"
    private const val KEY_FAVORITE_PRESETS = "favorite_presets_json"
    private const val KEY_SNI_LIST = "sni_list_json"
    private const val KEY_FAVORITE_SNI = "favorite_sni_json"
    private const val KEY_DISABLED_SNI = "disabled_sni_json"
    private const val KEY_SNI_TEST_STATS = "sni_test_stats_json"
    private const val KEY_TEST_SITES = "test_sites_json"
    private const val KEY_SPEED_TEST_ENABLED = "tester_speed_test_enabled"
    private const val KEY_SPEED_TEST_TOP_N = "tester_speed_test_top_n"
    private const val KEY_SMART_MODE_ENABLED = "smart_mode_enabled"
    private const val KEY_SMART_AUTO_UPDATE_RULES = "smart_auto_update_rules"
    private const val KEY_SMART_TARGETS = "smart_targets_json"
    private const val KEY_SMART_PRIORITY_GROUPS = "smart_priority_groups_json"
    private const val KEY_SMART_AUTO_TESTED = "smart_auto_tested"

    fun loadSmartModeEnabled(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        return prefs.getBoolean(KEY_SMART_MODE_ENABLED, true)
    }

    fun saveSmartModeEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_SMART_MODE_ENABLED, enabled)
            .apply()
    }

    fun loadSmartAutoUpdateRules(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        return prefs.getBoolean(KEY_SMART_AUTO_UPDATE_RULES, false)
    }

    fun saveSmartAutoUpdateRules(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_SMART_AUTO_UPDATE_RULES, enabled)
            .apply()
    }

    fun loadSmartPriorityGroups(context: Context): List<List<String>> {
        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val rawGroups = prefs.getString(KEY_SMART_PRIORITY_GROUPS, null)
        if (!rawGroups.isNullOrBlank()) {
            val parsed = runCatching {
                val outer = JSONArray(rawGroups)
                val tiers = mutableListOf<List<String>>()
                for (i in 0 until outer.length()) {
                    val inner = outer.optJSONArray(i) ?: continue
                    val doms = LinkedHashSet<String>()
                    for (j in 0 until inner.length()) {
                        val norm = ByeDpiSettings.normalizeTargetDomain(inner.optString(j))
                        if (norm.isNotEmpty()) doms.add(norm)
                    }
                    if (doms.isNotEmpty()) tiers.add(doms.toList())
                }
                tiers
            }.getOrDefault(emptyList())
            if (parsed.isNotEmpty()) return parsed
        }
        val legacyFlat = loadSmartTargetsLegacy(context)
        return if (legacyFlat.isNotEmpty()) listOf(legacyFlat) else ByeDpiSettings.DEFAULT_SMART_PRIORITY_GROUPS
    }

    fun saveSmartPriorityGroups(context: Context, groups: List<List<String>>): List<List<String>> {
        val cleaned = groups.mapNotNull { tier ->
            val doms = tier.map { ByeDpiSettings.normalizeTargetDomain(it) }
                .filter { it.isNotEmpty() }
                .distinct()
            doms.takeIf { it.isNotEmpty() }
        }.ifEmpty { ByeDpiSettings.DEFAULT_SMART_PRIORITY_GROUPS }
        val outer = JSONArray()
        cleaned.forEach { tier ->
            val inner = JSONArray()
            tier.forEach { inner.put(it) }
            outer.put(inner)
        }
        val flat = cleaned.flatten().distinct()
        val flatArr = JSONArray()
        flat.forEach { flatArr.put(it) }
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_SMART_PRIORITY_GROUPS, outer.toString())
            .putString(KEY_SMART_TARGETS, flatArr.toString())
            .apply()
        return cleaned
    }

    private fun loadSmartTargetsLegacy(context: Context): List<String> {
        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_SMART_TARGETS, null)
        if (!raw.isNullOrBlank()) {
            val parsed = runCatching {
                val arr = JSONArray(raw)
                val out = LinkedHashSet<String>()
                for (i in 0 until arr.length()) {
                    val norm = ByeDpiSettings.normalizeTargetDomain(arr.optString(i))
                    if (norm.isNotEmpty()) out.add(norm)
                }
                out.toList()
            }.getOrDefault(emptyList())
            if (parsed.isNotEmpty()) return parsed
        }
        return emptyList()
    }

    fun loadSmartTargets(context: Context): List<String> =
        loadSmartPriorityGroups(context).flatten().distinct().ifEmpty { ByeDpiSettings.DEFAULT_SMART_TARGETS }

    fun saveSmartTargets(context: Context, targets: List<String>): List<String> {
        val clean = targets.map { ByeDpiSettings.normalizeTargetDomain(it) }
            .filter { it.isNotEmpty() }
            .distinct()
            .ifEmpty { ByeDpiSettings.DEFAULT_SMART_TARGETS }
        saveSmartPriorityGroups(context, listOf(clean))
        return clean
    }

    fun loadSmartAutoTested(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        return prefs.getBoolean(KEY_SMART_AUTO_TESTED, false)
    }

    fun saveSmartAutoTested(context: Context, done: Boolean) {
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_SMART_AUTO_TESTED, done)
            .apply()
    }

    private fun strategyHistoryFile(context: Context): File =
        File(context.filesDir, "byedpi_strategy_history.json")

    fun loadStrategyHistory(context: Context): ByeDpiHistoryStoreData {
        val f = strategyHistoryFile(context)
        if (!f.exists()) return ByeDpiHistoryStoreData()
        return runCatching {
            val root = JSONObject(f.readText(Charsets.UTF_8))
            val map = LinkedHashMap<String, ByeDpiStrategyHistoryRecord>()
            val recArr = root.optJSONArray("records") ?: JSONArray()
            for (i in 0 until recArr.length()) {
                val o = recArr.optJSONObject(i) ?: continue
                val key = o.optString("strategyKey", "").trim()
                if (key.isEmpty()) continue
                val scansArr = o.optJSONArray("lastScans") ?: JSONArray()
                val scans = mutableListOf<ByeDpiStrategyScanEntry>()
                for (j in 0 until scansArr.length()) {
                    val s = scansArr.optJSONObject(j) ?: continue
                    val hitsArr = s.optJSONArray("tierHits") ?: JSONArray()
                    val totsArr = s.optJSONArray("tierTotals") ?: JSONArray()
                    val tHits = (0 until hitsArr.length()).map { hitsArr.optInt(it, 0) }
                    val tTots = (0 until totsArr.length()).map { totsArr.optInt(it, 0) }
                    scans.add(
                        ByeDpiStrategyScanEntry(
                            timestampMs = s.optLong("timestampMs", 0L),
                            scanKind = ByeDpiScanKind.fromKey(s.optString("scanKind")),
                            tierHits = tHits,
                            tierTotals = tTots,
                            passed = s.optInt("passed", 0),
                            total = s.optInt("total", 0),
                            avgLatencyMs = s.optLong("avgLatencyMs", 0L),
                            speedMbps = s.optDouble("speedMbps", 0.0).let { if (it.isNaN() || it < 0.0) 0.0 else it },
                            bestSni = s.optString("bestSni", ""),
                            resolvedArgs = s.optString("resolvedArgs", ""),
                            passedPrimaryTier = s.optBoolean("passedPrimaryTier", false)
                        )
                    )
                }
                map[key] = ByeDpiStrategyHistoryRecord(
                    strategyKey = key,
                    title = o.optString("title", key),
                    templateArgs = o.optString("templateArgs", key),
                    usesSni = o.optBoolean("usesSni", false),
                    lastScans = scans.take(3),
                    consecutiveFails = o.optInt("consecutiveFails", 0).coerceAtLeast(0),
                    blacklisted = o.optBoolean("blacklisted", false),
                    blacklistReason = o.optString("blacklistReason", "")
                )
            }
            ByeDpiHistoryStoreData(
                records = map,
                lastAutoFullScanMs = root.optLong("lastAutoFullScanMs", 0L),
                lastNetworkFullScanMs = root.optLong("lastNetworkFullScanMs", 0L),
                lastMiniScanMs = root.optLong("lastMiniScanMs", 0L)
            )
        }.getOrDefault(ByeDpiHistoryStoreData())
    }

    fun saveStrategyHistory(context: Context, data: ByeDpiHistoryStoreData) {
        runCatching {
            val root = JSONObject()
            root.put("lastAutoFullScanMs", data.lastAutoFullScanMs)
            root.put("lastNetworkFullScanMs", data.lastNetworkFullScanMs)
            root.put("lastMiniScanMs", data.lastMiniScanMs)
            val recArr = JSONArray()
            data.records.values.forEach { rec ->
                val scansArr = JSONArray()
                rec.lastScans.take(3).forEach { sc ->
                    scansArr.put(JSONObject().apply {
                        put("timestampMs", sc.timestampMs)
                        put("scanKind", sc.scanKind.key)
                        put("tierHits", JSONArray(sc.tierHits))
                        put("tierTotals", JSONArray(sc.tierTotals))
                        put("passed", sc.passed)
                        put("total", sc.total)
                        put("avgLatencyMs", sc.avgLatencyMs)
                        put("speedMbps", sc.speedMbps)
                        put("bestSni", sc.bestSni)
                        put("resolvedArgs", sc.resolvedArgs)
                        put("passedPrimaryTier", sc.passedPrimaryTier)
                    })
                }
                recArr.put(JSONObject().apply {
                    put("strategyKey", rec.strategyKey)
                    put("title", rec.title)
                    put("templateArgs", rec.templateArgs)
                    put("usesSni", rec.usesSni)
                    put("lastScans", scansArr)
                    put("consecutiveFails", rec.consecutiveFails)
                    put("blacklisted", rec.blacklisted)
                    put("blacklistReason", rec.blacklistReason)
                })
            }
            root.put("records", recArr)
            strategyHistoryFile(context).writeText(root.toString(), Charsets.UTF_8)
        }
    }

    fun updateWatchdogTimestamps(
        context: Context,
        lastAutoFullScanMs: Long? = null,
        lastNetworkFullScanMs: Long? = null,
        lastMiniScanMs: Long? = null
    ) {
        val cur = loadStrategyHistory(context)
        saveStrategyHistory(
            context,
            cur.copy(
                lastAutoFullScanMs = lastAutoFullScanMs ?: cur.lastAutoFullScanMs,
                lastNetworkFullScanMs = lastNetworkFullScanMs ?: cur.lastNetworkFullScanMs,
                lastMiniScanMs = lastMiniScanMs ?: cur.lastMiniScanMs
            )
        )
    }

    fun setStrategyBlacklisted(
        context: Context,
        strategyKey: String,
        blacklisted: Boolean,
        reason: String = ""
    ): ByeDpiHistoryStoreData {
        val cur = loadStrategyHistory(context)
        val map = LinkedHashMap(cur.records)
        val existing = map[strategyKey] ?: return cur
        map[strategyKey] = existing.copy(
            blacklisted = blacklisted,
            consecutiveFails = if (blacklisted) existing.consecutiveFails.coerceAtLeast(3) else 0,
            blacklistReason = if (blacklisted) reason.ifBlank { "Добавлена вручную в ЧС" } else ""
        )
        val next = cur.copy(records = map)
        saveStrategyHistory(context, next)
        return next
    }

    /**
     * Обновляет скользящую историю до 3 последних сканирований, Топ-20 и Чёрный список.
     * Работает и для автоматических, и для ручных тестов.
     * Логика ЧС: если есть стратегии, прошедшие Приоритет #1 (или ниже по цепочке, если #1 не прошёл никто),
     * то стратегии, не прошедшие этот эффективный приоритет 3 полных/ручных скана подряд, уходят в ЧС.
     */
    fun recordScanIntoHistory(
        context: Context,
        groupedResults: List<ByeDpiStrategyGroupResult>,
        priorityGroups: List<List<String>>,
        scanKind: ByeDpiScanKind,
        countsForBlacklist: Boolean
    ): ByeDpiHistoryStoreData {
        val cur = loadStrategyHistory(context)
        if (groupedResults.isEmpty()) return cur
        val tiers = priorityGroups.filter { it.isNotEmpty() }.ifEmpty { ByeDpiSettings.DEFAULT_SMART_PRIORITY_GROUPS }
        val tierTotals = tiers.map { it.size }
        val nowMs = System.currentTimeMillis()

        // Определяем наивысший достижимый приоритет в этом сканировании (Приоритет #1, если никто не достиг — #2 и т.д.)
        var effectiveTierIdx = -1
        var effectiveRequireFull = true
        for (idx in tiers.indices) {
            if (groupedResults.any { it.bestResult.targetHitsCount(tiers[idx]) >= tiers[idx].size }) {
                effectiveTierIdx = idx
                effectiveRequireFull = true
                break
            }
        }
        if (effectiveTierIdx < 0) {
            for (idx in tiers.indices) {
                if (groupedResults.any { it.bestResult.targetHitsCount(tiers[idx]) > 0 }) {
                    effectiveTierIdx = idx
                    effectiveRequireFull = false
                    break
                }
            }
        }
        val anyPassedAnything = groupedResults.any { it.bestResult.successCount > 0 }

        val map = LinkedHashMap(cur.records)
        for (grp in groupedResults) {
            val br = grp.bestResult
            val tHits = br.tierHitsList(tiers)
            val passedTier1 = tiers.isNotEmpty() && (tHits.firstOrNull() ?: 0) >= tiers[0].size
            val passedEffective = when {
                effectiveTierIdx >= 0 && effectiveRequireFull -> (tHits.getOrNull(effectiveTierIdx) ?: 0) >= tiers[effectiveTierIdx].size
                effectiveTierIdx >= 0 -> (tHits.getOrNull(effectiveTierIdx) ?: 0) > 0
                else -> br.successCount > 0
            }
            val entry = ByeDpiStrategyScanEntry(
                timestampMs = nowMs,
                scanKind = scanKind,
                tierHits = tHits,
                tierTotals = tierTotals,
                passed = br.successCount,
                total = br.totalCount,
                avgLatencyMs = br.priorityAvgLatencyMs(tiers).let { if (it == Long.MAX_VALUE) br.avgLatencyMs else it },
                speedMbps = br.effectiveSpeedMbps(),
                bestSni = br.sni,
                resolvedArgs = br.resolvedArgs,
                passedPrimaryTier = passedTier1 || passedEffective
            )
            val prev = map[grp.strategyKey]
            val nextScans = (listOf(entry) + (prev?.lastScans ?: emptyList())).take(3)
            var nextFails = prev?.consecutiveFails ?: 0
            var nextBlacklisted = prev?.blacklisted ?: false
            var nextReason = prev?.blacklistReason ?: ""

            if (passedTier1 || (effectiveTierIdx >= 0 && passedEffective)) {
                nextFails = 0
                nextBlacklisted = false
                nextReason = ""
            } else if (countsForBlacklist && anyPassedAnything) {
                nextFails += 1
                if (nextFails >= 3) {
                    nextBlacklisted = true
                    val tierNum = if (effectiveTierIdx >= 0) effectiveTierIdx + 1 else 1
                    nextReason = "Не достигла Приоритет #$tierNum в $nextFails сканах подряд"
                }
            }

            map[grp.strategyKey] = ByeDpiStrategyHistoryRecord(
                strategyKey = grp.strategyKey,
                title = grp.title,
                templateArgs = grp.templateArgs,
                usesSni = grp.usesSni,
                lastScans = nextScans,
                consecutiveFails = nextFails,
                blacklisted = nextBlacklisted,
                blacklistReason = nextReason
            )
        }
        val next = cur.copy(records = map)
        saveStrategyHistory(context, next)
        return next
    }

    /** Формирует Топ-20 лучших стратегий по сводке за последние до 3 сканирований (исключая ЧС). */
    fun computeTop20Records(
        history: ByeDpiHistoryStoreData,
        priorityGroups: List<List<String>>,
        limit: Int = 20
    ): List<ByeDpiStrategyHistoryRecord> {
        val tiers = priorityGroups.filter { it.isNotEmpty() }.ifEmpty { ByeDpiSettings.DEFAULT_SMART_PRIORITY_GROUPS }
        return history.records.values
            .filter { !it.blacklisted && it.lastScans.isNotEmpty() }
            .filter { rec -> rec.lastScans.any { sc -> sc.passed > 0 || sc.tierHits.any { h -> h > 0 } } }
            .sortedWith { a, b ->
                // Вариант А по среднему числу попаданий в каждом приоритетном уровне за последние 3 скана
                for (i in tiers.indices) {
                    val diff = b.avgTierHits(i).compareTo(a.avgTierHits(i))
                    if (diff != 0) return@sortedWith diff
                }
                // Скорость с порогом 35%, иначе пинг
                val sA = a.avgSpeedMbps()
                val sB = b.avgSpeedMbps()
                if (sA > 0.0 || sB > 0.0) {
                    val maxS = maxOf(sA, sB)
                    val minS = minOf(sA, sB)
                    if (minS <= 0.0 || (maxS - minS) / maxS > 0.35) {
                        val spDiff = sB.compareTo(sA)
                        if (spDiff != 0) return@sortedWith spDiff
                    }
                }
                val latDiff = a.avgLatencyMs().compareTo(b.avgLatencyMs())
                if (latDiff != 0) return@sortedWith latDiff
                val passA = a.lastScans.map { it.passed }.average()
                val passB = b.lastScans.map { it.passed }.average()
                passB.compareTo(passA)
            }
            .take(limit)
    }

    fun getTop20StrategyKeys(context: Context, priorityGroups: List<List<String>> = loadSmartPriorityGroups(context)): Set<String> =
        computeTop20Records(loadStrategyHistory(context), priorityGroups, 20).map { it.strategyKey }.toSet()

    fun getBlacklistedKeys(context: Context): Set<String> =
        loadStrategyHistory(context).records.values.filter { it.blacklisted }.map { it.strategyKey }.toSet()

    fun loadSpeedTestEnabled(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        return prefs.getBoolean(KEY_SPEED_TEST_ENABLED, true)
    }

    fun saveSpeedTestEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_SPEED_TEST_ENABLED, enabled)
            .apply()
    }

    fun loadSpeedTestTopN(context: Context): Int {
        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getInt(KEY_SPEED_TEST_TOP_N, 5)
        return if (raw <= 0) 0 else raw.coerceIn(1, 100)
    }

    fun saveSpeedTestTopN(context: Context, topN: Int) {
        val normalized = if (topN <= 0) 0 else topN.coerceIn(1, 100)
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_SPEED_TEST_TOP_N, normalized)
            .apply()
    }

    fun load(context: Context): ByeDpiSettings {
        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val enabled = prefs.getBoolean(KEY_ENABLED, true)
        val args = prefs.getString(KEY_ARGS, ByeDpiSettings.DEFAULT_ARGS)
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: ByeDpiSettings.DEFAULT_ARGS
        val savedSni = prefs.getString(KEY_SELECTED_SNI, null)?.trim()?.takeIf { it.isNotEmpty() }
            ?: ByeDpiSettings.extractSniFromArgs(args, ByeDpiSettings.DEFAULT_FAKE_SNI)
        return ByeDpiSettings(enabled = enabled, args = args, selectedSni = savedSni)
    }

    fun save(context: Context, settings: ByeDpiSettings) {
        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        prefs.edit()
            .putBoolean(KEY_ENABLED, settings.enabled)
            .putString(KEY_ARGS, settings.args.trim().ifEmpty { ByeDpiSettings.DEFAULT_ARGS })
            .putString(KEY_SELECTED_SNI, settings.selectedSni.trim().ifEmpty { ByeDpiSettings.DEFAULT_FAKE_SNI })
            .apply()
    }

    fun isPinnedSni(sni: String): Boolean =
        ByeDpiSettings.PINNED_RECOMMENDED_SNI.any { it.equals(sni.trim(), ignoreCase = true) }

    fun isBuiltInSni(sni: String): Boolean =
        ByeDpiSettings.DEFAULT_SNI_LIST.any { it.equals(sni.trim(), ignoreCase = true) }

    fun isCustomSni(sni: String): Boolean = !isBuiltInSni(sni)

    fun loadSniList(context: Context): List<String> {
        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_SNI_LIST, null)
        // Все стандартные SNI всегда сохраняются в списке (их можно отключить, но нельзя удалить)
        val out = LinkedHashSet<String>(ByeDpiSettings.PINNED_RECOMMENDED_SNI)
        if (!raw.isNullOrBlank()) {
            runCatching {
                val arr = JSONArray(raw)
                for (i in 0 until arr.length()) {
                    val item = arr.optString(i).trim().lowercase()
                    if (item.isNotEmpty()) out.add(item)
                }
            }
        }
        out.addAll(ByeDpiSettings.DEFAULT_SNI_LIST)
        return out.toList()
    }

    fun loadDisabledSniSet(context: Context): Set<String> {
        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_DISABLED_SNI, null) ?: return emptySet()
        return runCatching {
            val arr = JSONArray(raw)
            val out = LinkedHashSet<String>()
            for (i in 0 until arr.length()) {
                val item = arr.optString(i).trim().lowercase()
                if (item.isNotEmpty()) out.add(item)
            }
            out
        }.getOrDefault(emptySet())
    }

    fun setSniEnabled(context: Context, sni: String, enabled: Boolean): Set<String> {
        val clean = sni.trim().lowercase()
        if (clean.isEmpty()) return loadDisabledSniSet(context)
        val current = LinkedHashSet<String>(loadDisabledSniSet(context))
        if (enabled) {
            current.remove(clean)
        } else {
            current.add(clean)
        }
        persistStringList(context, KEY_DISABLED_SNI, current.toList())
        return current
    }

    fun toggleSniEnabled(context: Context, sni: String): Set<String> {
        val clean = sni.trim().lowercase()
        if (clean.isEmpty()) return loadDisabledSniSet(context)
        val current = LinkedHashSet<String>(loadDisabledSniSet(context))
        if (!current.remove(clean)) {
            current.add(clean)
        }
        persistStringList(context, KEY_DISABLED_SNI, current.toList())
        return current
    }

    fun saveDisabledSniSet(context: Context, disabled: Collection<String>): Set<String> {
        val normalized = LinkedHashSet<String>()
        disabled.forEach { raw ->
            val clean = raw.trim().lowercase()
            if (clean.isNotEmpty()) normalized.add(clean)
        }
        persistStringList(context, KEY_DISABLED_SNI, normalized.toList())
        return normalized
    }

    fun loadEnabledSniList(context: Context): List<String> {
        val disabled = loadDisabledSniSet(context)
        return loadSniList(context).filter { it.lowercase() !in disabled }
    }

    fun addCustomSni(context: Context, rawSni: String): List<String> {
        val clean = rawSni.trim()
            .removePrefix("https://")
            .removePrefix("http://")
            .substringBefore("/")
            .substringBefore(":")
            .trim()
            .lowercase()
        if (clean.isEmpty() || !clean.contains(".")) return loadSniList(context)
        val pinned = ByeDpiSettings.PINNED_RECOMMENDED_SNI
        val others = loadSniList(context).filterNot { item ->
            pinned.any { it.equals(item, ignoreCase = true) } || item.equals(clean, ignoreCase = true)
        }
        val updated = if (isPinnedSni(clean)) {
            pinned + others
        } else {
            pinned + listOf(clean) + others
        }
        persistStringList(context, KEY_SNI_LIST, updated)
        // Если добавили ранее отключённый SNI — сразу включаем его
        setSniEnabled(context, clean, true)
        return updated
    }

    fun removeSni(context: Context, sni: String): List<String> {
        // Стандартные SNI не удаляются — удалять можно только добавленные вручную
        if (isBuiltInSni(sni)) return loadSniList(context)
        val current = loadSniList(context)
        val updated = current.filterNot { it.equals(sni, ignoreCase = true) }
        persistStringList(context, KEY_SNI_LIST, updated)
        val favs = loadFavoriteSniSet(context)
        if (favs.any { it.equals(sni, ignoreCase = true) }) {
            persistStringList(context, KEY_FAVORITE_SNI, favs.filterNot { it.equals(sni, ignoreCase = true) })
        }
        val disabled = loadDisabledSniSet(context)
        if (disabled.any { it.equals(sni, ignoreCase = true) }) {
            persistStringList(context, KEY_DISABLED_SNI, disabled.filterNot { it.equals(sni, ignoreCase = true) })
        }
        return updated
    }

    fun resetDefaultSniList(context: Context): List<String> {
        val merged = LinkedHashSet<String>(ByeDpiSettings.PINNED_RECOMMENDED_SNI)
        merged.addAll(loadSniList(context))
        merged.addAll(ByeDpiSettings.DEFAULT_SNI_LIST)
        val list = merged.toList()
        persistStringList(context, KEY_SNI_LIST, list)
        return list
    }

    fun loadFavoriteSniSet(context: Context): Set<String> {
        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_FAVORITE_SNI, null) ?: return emptySet()
        return runCatching {
            val arr = JSONArray(raw)
            val out = LinkedHashSet<String>()
            for (i in 0 until arr.length()) {
                val item = arr.optString(i).trim().lowercase()
                if (item.isNotEmpty()) out.add(item)
            }
            out
        }.getOrDefault(emptySet())
    }

    fun toggleFavoriteSni(context: Context, sni: String): Set<String> {
        val clean = sni.trim().lowercase()
        if (clean.isEmpty()) return loadFavoriteSniSet(context)
        val current = LinkedHashSet<String>(loadFavoriteSniSet(context))
        if (!current.remove(clean)) {
            current.add(clean)
        }
        persistStringList(context, KEY_FAVORITE_SNI, current.toList())
        return current
    }

    fun loadSniTestStats(context: Context): Map<String, ByeDpiSniSummaryItem> {
        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_SNI_TEST_STATS, null) ?: return emptyMap()
        return runCatching {
            val arr = JSONArray(raw)
            val out = LinkedHashMap<String, ByeDpiSniSummaryItem>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val sni = obj.optString("sni").trim().lowercase()
                if (sni.isEmpty()) continue
                out[sni] = ByeDpiSniSummaryItem(
                    sni = sni,
                    runsCount = obj.optInt("runsCount", 1).coerceAtLeast(1),
                    avgScorePercent = obj.optInt("avgScorePercent", 0).coerceIn(0, 100),
                    bestScorePercent = obj.optInt("bestScorePercent", 0).coerceIn(0, 100),
                    avgLatencyMs = obj.optLong("avgLatencyMs", 0L).coerceAtLeast(0L),
                    avgSpeedMbps = obj.optDouble("avgSpeedMbps", 0.0).let { if (it.isNaN() || it < 0.0) 0.0 else it }
                )
            }
            out
        }.getOrDefault(emptyMap())
    }

    fun saveSniTestStats(
        context: Context,
        summaries: List<ByeDpiSniSummaryItem>
    ): Map<String, ByeDpiSniSummaryItem> {
        val merged = LinkedHashMap<String, ByeDpiSniSummaryItem>(loadSniTestStats(context))
        for (item in summaries) {
            val key = item.sni.trim().lowercase()
            if (key.isNotEmpty()) {
                val prev = merged[key]
                val effectiveSpeed = if (item.avgSpeedMbps > 0.0) item.avgSpeedMbps else (prev?.avgSpeedMbps ?: 0.0)
                merged[key] = item.copy(sni = key, avgSpeedMbps = effectiveSpeed)
            }
        }
        val arr = JSONArray()
        for (item in merged.values) {
            val obj = JSONObject()
            obj.put("sni", item.sni)
            obj.put("runsCount", item.runsCount)
            obj.put("avgScorePercent", item.avgScorePercent)
            obj.put("bestScorePercent", item.bestScorePercent)
            obj.put("avgLatencyMs", item.avgLatencyMs)
            obj.put("avgSpeedMbps", item.avgSpeedMbps)
            arr.put(obj)
        }
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_SNI_TEST_STATS, arr.toString())
            .apply()
        return merged
    }

    fun loadRecentPresets(context: Context): List<ByeDpiPreset> {
        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_RECENT_PRESETS, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            val list = mutableListOf<ByeDpiPreset>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val title = obj.optString("title").trim()
                val args = obj.optString("args").trim()
                if (title.isNotEmpty() && args.isNotEmpty()) {
                    list.add(
                        ByeDpiPreset(
                            title = title,
                            description = "Недавно выбранный пресет",
                            args = args
                        )
                    )
                }
            }
            list
        }.getOrDefault(emptyList())
    }

    fun recordRecentPreset(context: Context, title: String, args: String): List<ByeDpiPreset> {
        val cleanArgs = args.trim()
        val cleanTitle = title.trim().ifEmpty { "Пресет ByeDPI" }
        if (cleanArgs.isEmpty()) return loadRecentPresets(context)
        val normKey = ByeDpiSettings.normalizeStrategyTemplate(cleanArgs)
        val filtered = loadRecentPresets(context).filterNot {
            ByeDpiSettings.normalizeStrategyTemplate(it.args) == normKey
        }
        val updated = (listOf(ByeDpiPreset(cleanTitle, "Недавно выбранный пресет", cleanArgs)) + filtered).take(6)
        val arr = JSONArray()
        for (p in updated) {
            val obj = JSONObject()
            obj.put("title", p.title)
            obj.put("args", p.args)
            arr.put(obj)
        }
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_RECENT_PRESETS, arr.toString())
            .apply()
        return updated
    }

    fun loadFavoritePresetKeys(context: Context): Set<String> {
        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_FAVORITE_PRESETS, null) ?: return emptySet()
        return runCatching {
            val arr = JSONArray(raw)
            val out = LinkedHashSet<String>()
            for (i in 0 until arr.length()) {
                val item = arr.optString(i).trim()
                if (item.isNotEmpty()) out.add(item)
            }
            out
        }.getOrDefault(emptySet())
    }

    fun toggleFavoritePreset(context: Context, args: String): Set<String> {
        val normKey = ByeDpiSettings.normalizeStrategyTemplate(args)
        if (normKey.isEmpty()) return loadFavoritePresetKeys(context)
        val current = LinkedHashSet<String>(loadFavoritePresetKeys(context))
        if (!current.remove(normKey)) {
            current.add(normKey)
        }
        persistStringList(context, KEY_FAVORITE_PRESETS, current.toList())
        return current
    }

    fun saveFavoritePresetKeys(context: Context, keys: Collection<String>): Set<String> {
        val normalized = LinkedHashSet<String>()
        keys.forEach { raw ->
            val clean = ByeDpiSettings.normalizeStrategyTemplate(raw)
            if (clean.isNotEmpty()) normalized.add(clean)
        }
        persistStringList(context, KEY_FAVORITE_PRESETS, normalized.toList())
        return normalized
    }

    fun loadTestSites(context: Context): List<String> {
        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_TEST_SITES, null)
        if (raw.isNullOrBlank()) return ByeDpiSettings.DEFAULT_TEST_SITES
        return runCatching {
            val arr = JSONArray(raw)
            val out = LinkedHashSet<String>()
            for (i in 0 until arr.length()) {
                val item = arr.optString(i).trim().lowercase()
                if (item.isNotEmpty()) out.add(item)
            }
            if (out.isEmpty()) ByeDpiSettings.DEFAULT_TEST_SITES else out.toList()
        }.getOrDefault(ByeDpiSettings.DEFAULT_TEST_SITES)
    }

    fun saveTestSites(context: Context, sites: List<String>): List<String> {
        val clean = LinkedHashSet<String>()
        sites.forEach { raw ->
            val dom = raw.trim()
                .removePrefix("https://")
                .removePrefix("http://")
                .substringBefore("/")
                .substringBefore(":")
                .trim()
                .lowercase()
            if (dom.isNotEmpty() && dom.contains(".")) clean.add(dom)
        }
        val finalList = if (clean.isEmpty()) ByeDpiSettings.DEFAULT_TEST_SITES else clean.toList()
        persistStringList(context, KEY_TEST_SITES, finalList)
        return finalList
    }

    fun resetTestSites(context: Context): List<String> {
        persistStringList(context, KEY_TEST_SITES, ByeDpiSettings.DEFAULT_TEST_SITES)
        return ByeDpiSettings.DEFAULT_TEST_SITES
    }

    private fun testResultsCacheFile(context: Context): File =
        File(context.filesDir, "last_byedpi_test_results.json")

    fun saveLastTestResults(
        context: Context,
        groupedResults: List<ByeDpiStrategyGroupResult>,
        sniSummaries: List<ByeDpiSniSummaryItem>,
        savedAtMs: Long = System.currentTimeMillis()
    ) {
        runCatching {
            fun serializeRun(r: ByeDpiStrategyTestResult): JSONObject = JSONObject().apply {
                put("title", r.title)
                put("args", r.args)
                put("resolvedArgs", r.resolvedArgs)
                put("sni", r.sni)
                put("successCount", r.successCount)
                put("totalCount", r.totalCount)
                put("scorePercent", r.scorePercent)
                put("avgLatencyMs", r.avgLatencyMs)
                put("usesSni", r.usesSni)
                val sitesArr = JSONArray()
                r.siteResults.forEach { sc ->
                    sitesArr.put(JSONObject().apply {
                        put("domain", sc.domain)
                        put("ok", sc.ok)
                        put("statusLabel", sc.statusLabel)
                        put("latencyMs", sc.latencyMs)
                    })
                }
                put("siteResults", sitesArr)
                r.speedTest?.let { sp ->
                    put("speedTest", JSONObject().apply {
                        put("ok", sp.ok)
                        put("youtubeMbps", sp.youtubeMbps)
                        put("youtubeBytes", sp.youtubeBytes)
                        put("youtubeStalled", sp.youtubeStalled)
                        put("cdnMbps", sp.cdnMbps)
                        put("cdnBytes", sp.cdnBytes)
                        put("cdnStalled", sp.cdnStalled)
                        put("effectiveMbps", sp.effectiveMbps)
                        put("summaryLabel", sp.summaryLabel)
                    })
                }
            }
            val root = JSONObject()
            root.put("savedAtMs", savedAtMs)
            val groupsArr = JSONArray()
            groupedResults.forEach { g ->
                groupsArr.put(JSONObject().apply {
                    put("strategyKey", g.strategyKey)
                    put("title", g.title)
                    put("templateArgs", g.templateArgs)
                    put("usesSni", g.usesSni)
                    put("bestResult", serializeRun(g.bestResult))
                    val runsArr = JSONArray()
                    g.sniResults.forEach { runsArr.put(serializeRun(it)) }
                    put("sniResults", runsArr)
                })
            }
            root.put("groupedResults", groupsArr)
            val sniArr = JSONArray()
            sniSummaries.forEach { s ->
                sniArr.put(JSONObject().apply {
                    put("sni", s.sni)
                    put("runsCount", s.runsCount)
                    put("avgScorePercent", s.avgScorePercent)
                    put("bestScorePercent", s.bestScorePercent)
                    put("avgLatencyMs", s.avgLatencyMs)
                    put("avgSpeedMbps", s.avgSpeedMbps)
                })
            }
            root.put("sniSummaries", sniArr)
            testResultsCacheFile(context).writeText(root.toString(), Charsets.UTF_8)
        }
    }

    fun clearLastTestResults(context: Context) {
        runCatching { testResultsCacheFile(context).delete() }
    }

    fun loadLastTestResults(context: Context): ByeDpiSavedTestCache {
        val f = testResultsCacheFile(context)
        if (!f.exists()) return ByeDpiSavedTestCache()
        return runCatching {
            fun parseRun(o: JSONObject): ByeDpiStrategyTestResult {
                val sitesArr = o.optJSONArray("siteResults") ?: JSONArray()
                val sites = (0 until sitesArr.length()).mapNotNull { idx ->
                    val sc = sitesArr.optJSONObject(idx) ?: return@mapNotNull null
                    ByeDpiSiteCheckResult(
                        domain = sc.optString("domain", ""),
                        ok = sc.optBoolean("ok", false),
                        statusLabel = sc.optString("statusLabel", ""),
                        latencyMs = sc.optLong("latencyMs", 0L)
                    )
                }
                val spObj = o.optJSONObject("speedTest")
                val speed = spObj?.let {
                    ByeDpiSpeedTestResult(
                        ok = it.optBoolean("ok", false),
                        youtubeMbps = it.optDouble("youtubeMbps", 0.0),
                        youtubeBytes = it.optLong("youtubeBytes", 0L),
                        youtubeStalled = it.optBoolean("youtubeStalled", false),
                        cdnMbps = it.optDouble("cdnMbps", 0.0),
                        cdnBytes = it.optLong("cdnBytes", 0L),
                        cdnStalled = it.optBoolean("cdnStalled", false),
                        effectiveMbps = it.optDouble("effectiveMbps", 0.0),
                        summaryLabel = it.optString("summaryLabel", "")
                    )
                }
                return ByeDpiStrategyTestResult(
                    title = o.optString("title", ""),
                    args = o.optString("args", ""),
                    resolvedArgs = o.optString("resolvedArgs", ""),
                    sni = o.optString("sni", ""),
                    successCount = o.optInt("successCount", 0),
                    totalCount = o.optInt("totalCount", 0),
                    scorePercent = o.optInt("scorePercent", 0),
                    avgLatencyMs = o.optLong("avgLatencyMs", 0L),
                    siteResults = sites,
                    usesSni = o.optBoolean("usesSni", true),
                    speedTest = speed
                )
            }
            val root = JSONObject(f.readText(Charsets.UTF_8))
            val savedAtMs = root.optLong("savedAtMs", 0L)
            val groupsArr = root.optJSONArray("groupedResults") ?: JSONArray()
            val groups = (0 until groupsArr.length()).mapNotNull { idx ->
                val g = groupsArr.optJSONObject(idx) ?: return@mapNotNull null
                val bestObj = g.optJSONObject("bestResult") ?: return@mapNotNull null
                val runsArr = g.optJSONArray("sniResults") ?: JSONArray()
                val runs = (0 until runsArr.length()).mapNotNull { rIdx ->
                    runsArr.optJSONObject(rIdx)?.let { parseRun(it) }
                }
                val best = parseRun(bestObj)
                ByeDpiStrategyGroupResult(
                    strategyKey = g.optString("strategyKey", ""),
                    title = g.optString("title", ""),
                    templateArgs = g.optString("templateArgs", ""),
                    usesSni = g.optBoolean("usesSni", true),
                    bestResult = best,
                    sniResults = runs.ifEmpty { listOf(best) }
                )
            }
            val sniArr = root.optJSONArray("sniSummaries") ?: JSONArray()
            val snis = (0 until sniArr.length()).mapNotNull { idx ->
                val s = sniArr.optJSONObject(idx) ?: return@mapNotNull null
                val dom = s.optString("sni", "").trim()
                if (dom.isEmpty()) null else ByeDpiSniSummaryItem(
                    sni = dom,
                    runsCount = s.optInt("runsCount", 0),
                    avgScorePercent = s.optInt("avgScorePercent", 0),
                    bestScorePercent = s.optInt("bestScorePercent", 0),
                    avgLatencyMs = s.optLong("avgLatencyMs", 0L),
                    avgSpeedMbps = s.optDouble("avgSpeedMbps", 0.0)
                )
            }
            ByeDpiSavedTestCache(groupedResults = groups, sniSummaries = snis, savedAtMs = savedAtMs)
        }.getOrDefault(ByeDpiSavedTestCache())
    }

    private fun persistStringList(context: Context, key: String, items: List<String>) {
        val arr = JSONArray()
        for (item in items) {
            arr.put(item)
        }
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(key, arr.toString())
            .apply()
    }

    fun loadCustomPresets(context: Context): List<ByeDpiPreset> {
        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_CUSTOM_PRESETS, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            val list = mutableListOf<ByeDpiPreset>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val title = obj.optString("title").trim()
                val args = obj.optString("args").trim()
                if (title.isNotEmpty() && args.isNotEmpty()) {
                    list.add(
                        ByeDpiPreset(
                            title = title,
                            description = "Пользовательский пресет",
                            args = args,
                            isCustom = true
                        )
                    )
                }
            }
            list
        }.getOrDefault(emptyList())
    }

    fun loadSyncedPresets(context: Context): List<ByeDpiPreset> {
        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_SYNCED_PRESETS, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            val list = mutableListOf<ByeDpiPreset>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val title = obj.optString("title").trim()
                val description = obj.optString("description").trim().ifEmpty { "Синхронизировано с GitHub (ByeByeDPI)" }
                val args = obj.optString("args").trim()
                if (title.isNotEmpty() && args.isNotEmpty()) {
                    list.add(
                        ByeDpiPreset(
                            title = title,
                            description = description,
                            args = args,
                            isCustom = false,
                            isSynced = true
                        )
                    )
                }
            }
            list
        }.getOrDefault(emptyList())
    }

    private fun persistSyncedPresets(context: Context, presets: List<ByeDpiPreset>) {
        val arr = JSONArray()
        for (p in presets) {
            val obj = JSONObject()
            obj.put("title", p.title)
            obj.put("description", p.description)
            obj.put("args", p.args)
            arr.put(obj)
        }
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_SYNCED_PRESETS, arr.toString())
            .apply()
    }

    fun syncFromGithub(context: Context, activeSni: String = ByeDpiSettings.DEFAULT_FAKE_SNI): ByeDpiGithubSyncResult {
        val strategiesUrls = listOf(
            "https://raw.githubusercontent.com/romanvht/ByeByeDPI/master/app/src/main/assets/proxytest_strategies.list",
            "https://raw.githubusercontent.com/romanvht/ByeByeDPI/main/app/src/main/assets/proxytest_strategies.list"
        )
        val siteListUrls = listOf(
            "https://raw.githubusercontent.com/romanvht/ByeByeDPI/master/app/src/main/assets/proxytest_general.sites",
            "https://raw.githubusercontent.com/romanvht/ByeByeDPI/master/app/src/main/assets/proxytest_youtube.sites",
            "https://raw.githubusercontent.com/romanvht/ByeByeDPI/master/app/src/main/assets/proxytest_discord.sites",
            "https://raw.githubusercontent.com/romanvht/ByeByeDPI/master/app/src/main/assets/proxytest_googlevideo.sites",
            "https://raw.githubusercontent.com/romanvht/ByeByeDPI/master/app/src/main/assets/proxytest_social.sites",
            "https://raw.githubusercontent.com/romanvht/ByeByeDPI/master/app/src/main/assets/proxytest_cloudflare.sites"
        )

        return try {
            var strategiesBody: String? = null
            var lastErr = ""
            for (u in strategiesUrls) {
                val res = fetchTextUrl(u)
                if (res.first != null) {
                    strategiesBody = res.first
                    break
                } else {
                    lastErr = res.second
                }
            }
            if (strategiesBody.isNullOrBlank()) {
                return ByeDpiGithubSyncResult(
                    ok = false,
                    addedStrategies = 0,
                    totalSyncedStrategies = loadSyncedPresets(context).size,
                    addedTestSites = 0,
                    totalTestSites = loadTestSites(context).size,
                    message = "Не удалось загрузить proxytest_strategies.list: $lastErr"
                )
            }

            val existingTemplates = HashSet<String>()
            for (p in ByeDpiSettings.PRESETS) {
                existingTemplates.add(ByeDpiSettings.normalizeStrategyTemplate(p.args))
            }
            val currentSynced = loadSyncedPresets(context).toMutableList()
            for (p in currentSynced) {
                existingTemplates.add(ByeDpiSettings.normalizeStrategyTemplate(p.args))
            }

            var addedStrategies = 0
            val lines = strategiesBody.replace("\r\n", "\n").lines()
            for ((idx, rawLine) in lines.withIndex()) {
                val lineNum = idx + 1
                val trimmed = rawLine.trim()
                if (trimmed.isEmpty() || trimmed.startsWith("#")) continue
                val norm = ByeDpiSettings.normalizeStrategyTemplate(trimmed)
                if (norm !in existingTemplates) {
                    existingTemplates.add(norm)
                    val resolved = trimmed.replace("{sni}", activeSni.ifBlank { ByeDpiSettings.DEFAULT_FAKE_SNI })
                    currentSynced.add(
                        ByeDpiPreset(
                            title = "GitHub ByeByeDPI #$lineNum",
                            description = "Новая стратегия #$lineNum из romanvht/ByeByeDPI (GitHub)",
                            args = resolved,
                            isCustom = false,
                            isSynced = true
                        )
                    )
                    addedStrategies++
                }
            }
            persistSyncedPresets(context, currentSynced)

            // Подтягиваем также списки тестовых доменов из ByeByeDPI
            val currentSites = LinkedHashSet<String>(loadTestSites(context))
            val beforeSites = currentSites.size
            for (siteUrl in siteListUrls) {
                val body = fetchTextUrl(siteUrl).first ?: continue
                for (rawDomain in body.replace("\r\n", "\n").lines()) {
                    val domain = rawDomain.trim()
                        .removePrefix("https://")
                        .removePrefix("http://")
                        .substringBefore("/")
                        .trim()
                        .lowercase()
                    if (domain.isNotEmpty() && !domain.startsWith("#") && domain.contains(".")) {
                        currentSites.add(domain)
                    }
                }
            }
            val addedSites = (currentSites.size - beforeSites).coerceAtLeast(0)
            persistStringList(context, KEY_TEST_SITES, currentSites.toList())
            resetDefaultSniList(context)

            val msg = if (addedStrategies > 0 || addedSites > 0) {
                "Синхронизировано с GitHub: новых стратегий +$addedStrategies, доменов проверки +$addedSites"
            } else {
                "Список стратегий актуален (совпадает с romanvht/ByeByeDPI на GitHub, проверено ${lines.count { it.trim().isNotEmpty() }} шт.)"
            }
            ByeDpiGithubSyncResult(
                ok = true,
                addedStrategies = addedStrategies,
                totalSyncedStrategies = currentSynced.size,
                addedTestSites = addedSites,
                totalTestSites = currentSites.size,
                message = msg
            )
        } catch (t: Throwable) {
            ByeDpiGithubSyncResult(
                ok = false,
                addedStrategies = 0,
                totalSyncedStrategies = loadSyncedPresets(context).size,
                addedTestSites = 0,
                totalTestSites = loadTestSites(context).size,
                message = "Ошибка синхронизации с GitHub: ${t.message}"
            )
        }
    }

    private fun fetchTextUrl(urlStr: String): Pair<String?, String> {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 7000
                readTimeout = 7000
                setRequestProperty("User-Agent", "mwExtendedRoutes-Android/0.6.0")
                setRequestProperty("Accept", "text/plain,*/*")
            }
            val code = conn.responseCode
            if (code in 200..299) {
                val text = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                text to ""
            } else {
                null to "HTTP $code"
            }
        } catch (t: Throwable) {
            null to (t.message ?: t.javaClass.simpleName)
        } finally {
            runCatching { conn?.disconnect() }
        }
    }

    fun saveCustomPreset(context: Context, title: String, args: String): List<ByeDpiPreset> {
        val cleanTitle = title.trim().take(48)
        val cleanArgs = args.trim()
        if (cleanTitle.isEmpty() || cleanArgs.isEmpty()) return loadCustomPresets(context)
        val current = loadCustomPresets(context).filterNot { it.title.equals(cleanTitle, ignoreCase = true) }
        val updated = listOf(
            ByeDpiPreset(
                title = cleanTitle,
                description = "Пользовательский пресет",
                args = cleanArgs,
                isCustom = true
            )
        ) + current
        persistCustomPresets(context, updated)
        return updated
    }

    fun deleteCustomPreset(context: Context, title: String): List<ByeDpiPreset> {
        val updated = loadCustomPresets(context).filterNot { it.title == title }
        persistCustomPresets(context, updated)
        return updated
    }

    private fun persistCustomPresets(context: Context, presets: List<ByeDpiPreset>) {
        val arr = JSONArray()
        for (p in presets) {
            val obj = JSONObject()
            obj.put("title", p.title)
            obj.put("args", p.args)
            arr.put(obj)
        }
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_CUSTOM_PRESETS, arr.toString())
            .apply()
    }
}

object ByeDpiTester {
    private val portLocks = Array(8) { Any() }

    fun runParallelPlan(
        context: Context,
        plan: List<ByeDpiTestPlanItem>,
        sites: List<String>,
        cancelFlag: AtomicBoolean,
        workerCount: Int = ByeDpiSettings.TEST_PARALLEL_WORKERS,
        onItemCompleted: (done: Int, total: Int, item: ByeDpiTestPlanItem, result: ByeDpiStrategyTestResult) -> Unit
    ) {
        if (plan.isEmpty()) return
        val total = plan.size
        val queue = ConcurrentLinkedQueue<ByeDpiTestPlanItem>(plan)
        val completed = AtomicInteger(0)
        val workers = workerCount.coerceIn(1, 6).coerceAtMost(total)
        val targetSites = sites.distinct().take(18).ifEmpty { ByeDpiSettings.DEFAULT_TEST_SITES }

        val threads = (0 until workers).map { workerIndex ->
            val port = ByeDpiSettings.TEST_PORT + workerIndex
            Thread({
                while (!cancelFlag.get()) {
                    val item = queue.poll() ?: break
                    val res = testSingleStrategy(
                        context = context,
                        title = item.title,
                        rawArgs = item.rawArgs,
                        sni = item.sni,
                        sites = targetSites,
                        cancelFlag = cancelFlag,
                        port = port,
                        usesSni = item.usesSni
                    )
                    if (cancelFlag.get()) break
                    val done = completed.incrementAndGet()
                    onItemCompleted(done, total, item, res)
                }
            }, "mw-byedpi-tester-$workerIndex").apply {
                isDaemon = true
                start()
            }
        }
        for (t in threads) {
            runCatching { t.join() }
        }
    }

    fun testSingleStrategy(
        context: Context,
        title: String,
        rawArgs: String,
        sni: String,
        sites: List<String> = ByeDpiPrefs.loadTestSites(context),
        cancelFlag: AtomicBoolean? = null,
        port: Int = ByeDpiSettings.TEST_PORT,
        usesSni: Boolean = ByeDpiSettings.usesFakeSni(rawArgs)
    ): ByeDpiStrategyTestResult {
        val lock = portLocks[(port - ByeDpiSettings.TEST_PORT).coerceIn(0, portLocks.lastIndex)]
        synchronized(lock) {
            val cleanSni = sni.trim().ifEmpty { ByeDpiSettings.DEFAULT_FAKE_SNI }
            val resolvedArgs = ByeDpiSettings.applySniToArgs(rawArgs, cleanSni, injectIfMissing = false)
            val bin = File(context.applicationInfo.nativeLibraryDir, "libciadpi.so")
            if (!bin.exists()) {
                return ByeDpiStrategyTestResult(
                    title = title,
                    args = rawArgs,
                    resolvedArgs = resolvedArgs,
                    sni = if (usesSni) cleanSni else "",
                    successCount = 0,
                    totalCount = sites.size,
                    scorePercent = 0,
                    avgLatencyMs = 0L,
                    siteResults = sites.map {
                        ByeDpiSiteCheckResult(it, false, "libciadpi.so не найден", 0L)
                    },
                    usesSni = usesSni
                )
            }

            val parsedExtraArgs = ByeDpiManager.sanitizeArgsStatic(
                ByeDpiManager.splitShellArgsStatic(resolvedArgs),
                cleanSni
            )
            val cmd = mutableListOf(
                bin.absolutePath,
                "--ip", ByeDpiSettings.LISTEN_HOST,
                "--port", port.toString()
            )
            cmd.addAll(parsedExtraArgs)

            var proc: Process? = null
            return try {
                proc = ProcessBuilder(cmd)
                    .directory(context.filesDir)
                    .redirectErrorStream(true)
                    .start()

                var listening = false
                for (attempt in 0 until 8) {
                    if (cancelFlag?.get() == true) break
                    if (!proc.isAlive) break
                    if (ByeDpiManager.probePortStatic(ByeDpiSettings.LISTEN_HOST, port)) {
                        listening = true
                        break
                    }
                    Thread.sleep(35)
                }

                if (!listening || !proc.isAlive) {
                    val code = runCatching { proc.exitValue() }.getOrDefault(-1)
                    return ByeDpiStrategyTestResult(
                        title = title,
                        args = rawArgs,
                        resolvedArgs = resolvedArgs,
                        sni = if (usesSni) cleanSni else "",
                        successCount = 0,
                        totalCount = sites.size,
                        scorePercent = 0,
                        avgLatencyMs = 0L,
                        siteResults = sites.map {
                            ByeDpiSiteCheckResult(it, false, "Ошибка аргументов (код $code)", 0L)
                        },
                        usesSni = usesSni
                    )
                }

                val targetSites = sites.distinct().take(18).ifEmpty { ByeDpiSettings.DEFAULT_TEST_SITES }
                val pool = Executors.newFixedThreadPool(targetSites.size.coerceIn(4, 14))
                val tasks = targetSites.map { domain ->
                    Callable {
                        if (cancelFlag?.get() == true) {
                            ByeDpiSiteCheckResult(domain, false, "Отменено", 0L)
                        } else {
                            checkSiteThroughSocks(domain, ByeDpiSettings.LISTEN_HOST, port)
                        }
                    }
                }
                val siteResults = try {
                    pool.invokeAll(tasks, 5500, TimeUnit.MILLISECONDS).mapIndexed { index, fut ->
                        runCatching { fut.get() }.getOrElse {
                            ByeDpiSiteCheckResult(targetSites[index], false, "Таймаут", 2200L)
                        }
                    }
                } finally {
                    pool.shutdownNow()
                }

                val okResults = siteResults.filter { it.ok }
                val successCount = okResults.size
                val totalCount = siteResults.size.coerceAtLeast(1)
                val scorePercent = ((successCount * 100.0) / totalCount).toInt()
                val avgLatency = if (okResults.isNotEmpty()) {
                    okResults.sumOf { it.latencyMs } / okResults.size
                } else {
                    0L
                }

                ByeDpiStrategyTestResult(
                    title = title,
                    args = rawArgs,
                    resolvedArgs = resolvedArgs,
                    sni = if (usesSni) cleanSni else "",
                    successCount = successCount,
                    totalCount = totalCount,
                    scorePercent = scorePercent,
                    avgLatencyMs = avgLatency,
                    siteResults = siteResults,
                    usesSni = usesSni
                )
            } catch (t: Throwable) {
                ByeDpiStrategyTestResult(
                    title = title,
                    args = rawArgs,
                    resolvedArgs = resolvedArgs,
                    sni = if (usesSni) cleanSni else "",
                    successCount = 0,
                    totalCount = sites.size,
                    scorePercent = 0,
                    avgLatencyMs = 0L,
                    siteResults = sites.map {
                        ByeDpiSiteCheckResult(it, false, "Ошибка: ${t.message}", 0L)
                    },
                    usesSni = usesSni
                )
            } finally {
                if (proc != null) {
                    runCatching {
                        proc.destroy()
                        if (!proc.waitFor(150, TimeUnit.MILLISECONDS)) {
                            proc.destroyForcibly()
                            proc.waitFor(100, TimeUnit.MILLISECONDS)
                        }
                    }
                    for (attempt in 0 until 4) {
                        if (!ByeDpiManager.probePortStatic(ByeDpiSettings.LISTEN_HOST, port)) break
                        runCatching { Thread.sleep(25) }
                    }
                }
            }
        }
    }

    fun probeTargetsThroughRunningProxy(
        targets: List<String>,
        socksHost: String = ByeDpiSettings.LISTEN_HOST,
        socksPort: Int = ByeDpiSettings.LISTEN_PORT,
        connectTimeoutMs: Int = 2600,
        readTimeoutMs: Int = 2600
    ): List<ByeDpiSiteCheckResult> {
        val cleanTargets = targets.map { ByeDpiSettings.normalizeTargetDomain(it) }
            .filter { it.isNotEmpty() }
            .distinct()
            .ifEmpty { ByeDpiSettings.DEFAULT_SMART_TARGETS }
        if (!ByeDpiManager.probePortStatic(socksHost, socksPort)) {
            return cleanTargets.map { ByeDpiSiteCheckResult(it, false, "SOCKS5 не слушает", 0L) }
        }
        val pool = Executors.newFixedThreadPool(cleanTargets.size.coerceIn(1, 4))
        return try {
            val tasks = cleanTargets.map { domain ->
                Callable {
                    checkSiteThroughSocks(domain, socksHost, socksPort, connectTimeoutMs, readTimeoutMs)
                }
            }
            pool.invokeAll(tasks, 5800, TimeUnit.MILLISECONDS).mapIndexed { idx, fut ->
                runCatching { fut.get() }.getOrElse {
                    ByeDpiSiteCheckResult(cleanTargets[idx], false, "Таймаут", connectTimeoutMs.toLong())
                }
            }
        } catch (_: Throwable) {
            cleanTargets.map { ByeDpiSiteCheckResult(it, false, "Сбой проверки", 0L) }
        } finally {
            pool.shutdownNow()
        }
    }

    fun buildSmartPlan(
        context: Context,
        overrideSnis: List<String> = emptyList(),
        excludeBlacklisted: Boolean = true
    ): List<ByeDpiTestPlanItem> {
        val cur = ByeDpiPrefs.load(context)
        val currentSni = cur.selectedSni.trim().ifEmpty { ByeDpiSettings.DEFAULT_FAKE_SNI }
        val targetSnis = overrideSnis
            .map { it.trim().lowercase() }
            .filter { it.isNotEmpty() }
            .distinct()
            .ifEmpty { listOf(currentSni) }
        val blacklistKeys = if (excludeBlacklisted) ByeDpiPrefs.getBlacklistedKeys(context) else emptySet()

        val currentPreset = ByeDpiPreset(
            title = "Текущая стратегия",
            description = "Активные аргументы",
            args = cur.args.ifBlank { ByeDpiSettings.DEFAULT_ARGS }
        )
        val candidates = buildList {
            add(currentPreset)
            addAll(ByeDpiPrefs.loadCustomPresets(context))
            addAll(ByeDpiSettings.PRESETS)
            addAll(ByeDpiPrefs.loadSyncedPresets(context))
        }.distinctBy { ByeDpiSettings.normalizeStrategyTemplate(it.args) }
            .filter { preset ->
                val key = ByeDpiSettings.normalizeStrategyTemplate(preset.args)
                !excludeBlacklisted || key !in blacklistKeys
            }

        return buildList {
            for (preset in candidates) {
                val strategyKey = ByeDpiSettings.normalizeStrategyTemplate(preset.args)
                val usesSni = ByeDpiSettings.usesFakeSni(preset.args)
                if (usesSni) {
                    for (sni in targetSnis) {
                        add(
                            ByeDpiTestPlanItem(
                                strategyKey = strategyKey,
                                title = preset.title,
                                rawArgs = preset.args,
                                sni = sni,
                                usesSni = true
                            )
                        )
                    }
                } else if (overrideSnis.isEmpty()) {
                    add(
                        ByeDpiTestPlanItem(
                            strategyKey = strategyKey,
                            title = preset.title,
                            rawArgs = preset.args,
                            sni = currentSni,
                            usesSni = false
                        )
                    )
                }
            }
        }
    }

    fun buildFilteredManualPlan(
        context: Context,
        filter: ByeDpiManualScanFilter,
        snis: List<String>,
        fallbackSni: String
    ): List<ByeDpiTestPlanItem> {
        val history = ByeDpiPrefs.loadStrategyHistory(context)
        val priorityGroups = ByeDpiPrefs.loadSmartPriorityGroups(context)
        val top20Keys = ByeDpiPrefs.computeTop20Records(history, priorityGroups, 20).map { it.strategyKey }.toSet()
        val blacklistKeys = history.records.values.filter { it.blacklisted }.map { it.strategyKey }.toSet()
        val favKeys = ByeDpiPrefs.loadFavoritePresetKeys(context)
        val cur = ByeDpiPrefs.load(context)
        val targetSnis = snis.map { it.trim().lowercase() }.filter { it.isNotEmpty() }.distinct()
            .ifEmpty { listOf(fallbackSni.ifBlank { ByeDpiSettings.DEFAULT_FAKE_SNI }) }

        val allPresets = buildList {
            add(ByeDpiPreset("Текущая стратегия", "Активные аргументы", cur.args.ifBlank { ByeDpiSettings.DEFAULT_ARGS }))
            addAll(ByeDpiPrefs.loadCustomPresets(context))
            addAll(ByeDpiSettings.PRESETS)
            addAll(ByeDpiPrefs.loadSyncedPresets(context))
        }.distinctBy { ByeDpiSettings.normalizeStrategyTemplate(it.args) }

        val filtered = allPresets.filter { preset ->
            val key = ByeDpiSettings.normalizeStrategyTemplate(preset.args)
            val isBlacklisted = key in blacklistKeys
            val isTop20 = key in top20Keys || key in favKeys
            when {
                filter.all -> true
                else -> {
                    val matchBlack = filter.blacklisted && isBlacklisted
                    val matchBest = filter.best && isTop20 && !isBlacklisted
                    val matchEnabled = filter.enabled && !isBlacklisted
                    matchBlack || matchBest || matchEnabled
                }
            }
        }

        return buildList {
            for (preset in filtered) {
                val strategyKey = ByeDpiSettings.normalizeStrategyTemplate(preset.args)
                val usesSni = ByeDpiSettings.usesFakeSni(preset.args)
                if (usesSni) {
                    for (sni in targetSnis) {
                        add(ByeDpiTestPlanItem(strategyKey, preset.title, preset.args, sni, true))
                    }
                } else {
                    add(ByeDpiTestPlanItem(strategyKey, preset.title, preset.args, fallbackSni.ifBlank { ByeDpiSettings.DEFAULT_FAKE_SNI }, false))
                }
            }
        }
    }

    fun speedRankScore(st: ByeDpiSpeedTestResult?): Int = when {
        st == null -> 0
        st.ok && !st.youtubeStalled && st.effectiveMbps > 0.0 -> (st.effectiveMbps * 10.0).roundToInt().coerceAtLeast(1)
        st.youtubeStalled || st.cdnStalled -> -100
        else -> -50
    }

    /**
     * Вариант А по приоритетным группам целей + финальный выбор:
     * 1) Строго сверху вниз по Приоритету #1, #2, #3... (каждый уровень — массив целей)
     * 2) При равенстве целей: скорость, если лидер обгоняет более чем на 35% (иначе — минимальный пинг)
     */
    fun compareSmartResults(
        a: ByeDpiStrategyTestResult,
        b: ByeDpiStrategyTestResult,
        priorityGroups: List<List<String>>
    ): Int {
        val tiers = priorityGroups.filter { it.isNotEmpty() }
        if (tiers.isNotEmpty()) {
            for (tier in tiers) {
                val hitsA = a.targetHitsCount(tier)
                val hitsB = b.targetHitsCount(tier)
                if (hitsA != hitsB) return hitsB.compareTo(hitsA)
            }
        } else {
            val pctDiff = b.scorePercent.compareTo(a.scorePercent)
            if (pctDiff != 0) return pctDiff
            val cntDiff = b.successCount.compareTo(a.successCount)
            if (cntDiff != 0) return cntDiff
        }

        val sA = a.effectiveSpeedMbps()
        val sB = b.effectiveSpeedMbps()
        if (sA > 0.0 || sB > 0.0) {
            val maxS = maxOf(sA, sB)
            val minS = minOf(sA, sB)
            if (minS <= 0.0 || (maxS - minS) / maxS > 0.35) {
                val spDiff = sB.compareTo(sA)
                if (spDiff != 0) return spDiff
            }
        } else {
            val stallDiff = speedRankScore(b.speedTest).compareTo(speedRankScore(a.speedTest))
            if (stallDiff != 0) return stallDiff
        }

        val latA = a.priorityAvgLatencyMs(tiers)
        val latB = b.priorityAvgLatencyMs(tiers)
        if (latA != latB) return latA.compareTo(latB)

        val pctDiff = b.scorePercent.compareTo(a.scorePercent)
        if (pctDiff != 0) return pctDiff
        return b.successCount.compareTo(a.successCount)
    }

    fun aggregateResults(
        entries: List<Pair<ByeDpiTestPlanItem, ByeDpiStrategyTestResult>>,
        smartTargets: List<String> = emptyList(),
        priorityGroups: List<List<String>> = if (smartTargets.isNotEmpty()) listOf(smartTargets) else emptyList()
    ): Pair<List<ByeDpiStrategyGroupResult>, List<ByeDpiSniSummaryItem>> {
        val effectiveTiers = priorityGroups.filter { it.isNotEmpty() }
            .ifEmpty { if (smartTargets.isNotEmpty()) listOf(smartTargets) else emptyList() }
        val runComparator = Comparator<ByeDpiStrategyTestResult> { a, b ->
            compareSmartResults(a, b, effectiveTiers)
        }

        val grouped = entries
            .groupBy { it.first.strategyKey }
            .values
            .map { bucket ->
                val firstItem = bucket.first().first
                val sortedRuns = bucket.map { it.second }.sortedWith(runComparator)
                ByeDpiStrategyGroupResult(
                    strategyKey = firstItem.strategyKey,
                    title = firstItem.title,
                    templateArgs = firstItem.rawArgs,
                    usesSni = firstItem.usesSni,
                    bestResult = sortedRuns.first(),
                    sniResults = sortedRuns
                )
            }
            .sortedWith(Comparator { a, b -> compareSmartResults(a.bestResult, b.bestResult, effectiveTiers) })

        val sniSummaries = entries
            .filter { it.first.usesSni && it.second.sni.isNotBlank() }
            .groupBy { it.second.sni.lowercase() }
            .map { (_, list) ->
                val displaySni = list.first().second.sni
                val scores = list.map { it.second.scorePercent }
                val latencies = list.map { it.second.avgLatencyMs }.filter { it > 0L }
                val speeds = list.mapNotNull { it.second.speedTest?.effectiveMbps?.takeIf { sp -> sp > 0.0 } }
                ByeDpiSniSummaryItem(
                    sni = displaySni,
                    runsCount = list.size,
                    avgScorePercent = if (scores.isNotEmpty()) scores.sum() / scores.size else 0,
                    bestScorePercent = scores.maxOrNull() ?: 0,
                    avgLatencyMs = if (latencies.isNotEmpty()) latencies.sum() / latencies.size else 0L,
                    avgSpeedMbps = if (speeds.isNotEmpty()) speeds.sum() / speeds.size else 0.0
                )
            }
            .sortedWith(
                compareByDescending<ByeDpiSniSummaryItem> { it.avgScorePercent }
                    .thenByDescending { it.bestScorePercent }
                    .thenByDescending { (it.avgSpeedMbps * 10.0).roundToInt() }
                    .thenBy { if (it.avgLatencyMs <= 0L) Long.MAX_VALUE else it.avgLatencyMs }
            )

        return grouped to sniSummaries
    }

    private fun checkSiteThroughSocks(
        domain: String,
        socksHost: String,
        socksPort: Int,
        connectTimeoutMs: Int = 2200,
        readTimeoutMs: Int = 2200
    ): ByeDpiSiteCheckResult {
        val startNs = System.nanoTime()
        var conn: HttpURLConnection? = null
        return try {
            val proxy = Proxy(Proxy.Type.SOCKS, InetSocketAddress(socksHost, socksPort))
            val probeHost = if (ByeDpiSettings.normalizeTargetDomain(domain) == "googlevideo.com") {
                "redirector.googlevideo.com"
            } else {
                domain.trim()
            }
            val url = URL("https://$probeHost/")
            conn = (url.openConnection(proxy) as HttpURLConnection).apply {
                requestMethod = "GET"
                instanceFollowRedirects = false
                connectTimeout = connectTimeoutMs
                readTimeout = readTimeoutMs
                setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/124.0.0.0 Mobile Safari/537.36")
                setRequestProperty("Connection", "close")
            }
            val code = conn.responseCode
            val elapsedMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
            if (code in 100..599) {
                ByeDpiSiteCheckResult(domain, true, "HTTP $code", elapsedMs)
            } else {
                ByeDpiSiteCheckResult(domain, false, "Код $code", elapsedMs)
            }
        } catch (t: Throwable) {
            val elapsedMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
            val errShort = (t.message ?: t.javaClass.simpleName)
                .substringAfterLast(":")
                .trim()
                .take(32)
            ByeDpiSiteCheckResult(domain, false, errShort.ifEmpty { "Сбой TLS/TCP" }, elapsedMs)
        } finally {
            runCatching { conn?.disconnect() }
        }
    }

    private data class StreamMeasure(
        val ok: Boolean,
        val bytesRead: Long,
        val elapsedMs: Long,
        val mbps: Double,
        val stalled: Boolean
    )

    private const val SPEED_MAX_YT_BYTES = 2_621_440L
    private const val SPEED_MAX_CDN_BYTES = 2_097_152L
    private const val SPEED_STALL_THRESHOLD_BYTES = 49_152L
    private const val SPEED_MAX_DURATION_MS = 4_500L

    /**
     * Финальный последовательный замер скорости в 1 поток для конкретной стратегии + SNI.
     * Проверяет реальный крупный ресурс YouTube (актуальный бандл плеера base.js ~2-3 МБ)
     * + контрольный 2 МБ CDN-поток для измерения чистой пропускной способности и отлова
     * ТСПУ-троттлинга («залипание после 16-32 КБ»).
     */
    fun testStrategySpeed(
        context: Context,
        rawArgs: String,
        sni: String,
        cancelFlag: AtomicBoolean? = null,
        port: Int = ByeDpiSettings.TEST_PORT
    ): ByeDpiSpeedTestResult {
        val lock = portLocks[(port - ByeDpiSettings.TEST_PORT).coerceIn(0, portLocks.lastIndex)]
        synchronized(lock) {
            val cleanSni = sni.trim().ifEmpty { ByeDpiSettings.DEFAULT_FAKE_SNI }
            val resolvedArgs = ByeDpiSettings.applySniToArgs(rawArgs, cleanSni, injectIfMissing = false)
            val bin = File(context.applicationInfo.nativeLibraryDir, "libciadpi.so")
            if (!bin.exists()) {
                return ByeDpiSpeedTestResult(
                    ok = false,
                    youtubeMbps = 0.0,
                    youtubeBytes = 0L,
                    youtubeStalled = false,
                    cdnMbps = 0.0,
                    cdnBytes = 0L,
                    cdnStalled = false,
                    effectiveMbps = 0.0,
                    summaryLabel = "libciadpi.so не найден"
                )
            }

            val parsedExtraArgs = ByeDpiManager.sanitizeArgsStatic(
                ByeDpiManager.splitShellArgsStatic(resolvedArgs),
                cleanSni
            )
            val cmd = mutableListOf(
                bin.absolutePath,
                "--ip", ByeDpiSettings.LISTEN_HOST,
                "--port", port.toString()
            )
            cmd.addAll(parsedExtraArgs)

            var proc: Process? = null
            return try {
                proc = ProcessBuilder(cmd)
                    .directory(context.filesDir)
                    .redirectErrorStream(true)
                    .start()

                var listening = false
                for (attempt in 0 until 8) {
                    if (cancelFlag?.get() == true) break
                    if (!proc.isAlive) break
                    if (ByeDpiManager.probePortStatic(ByeDpiSettings.LISTEN_HOST, port)) {
                        listening = true
                        break
                    }
                    Thread.sleep(35)
                }

                if (!listening || !proc.isAlive || cancelFlag?.get() == true) {
                    return ByeDpiSpeedTestResult(
                        ok = false,
                        youtubeMbps = 0.0,
                        youtubeBytes = 0L,
                        youtubeStalled = false,
                        cdnMbps = 0.0,
                        cdnBytes = 0L,
                        cdnStalled = false,
                        effectiveMbps = 0.0,
                        summaryLabel = if (cancelFlag?.get() == true) "Отменено" else "Ошибка запуска"
                    )
                }

                val yt = measureYouTubeSpeedThroughSocks(ByeDpiSettings.LISTEN_HOST, port, cancelFlag)
                val cdn = if (cancelFlag?.get() == true) {
                    StreamMeasure(false, 0L, 0L, 0.0, false)
                } else {
                    measureCdnSpeedThroughSocks(ByeDpiSettings.LISTEN_HOST, port, cancelFlag)
                }

                val ytFmt = String.format(Locale.US, "%.1f", yt.mbps)
                val cdnFmt = String.format(Locale.US, "%.1f", cdn.mbps)

                val effectiveMbps = when {
                    yt.ok && !yt.stalled && yt.mbps > 0.0 -> yt.mbps
                    yt.stalled && cdn.ok && !cdn.stalled && cdn.mbps > 0.0 -> (cdn.mbps * 0.25).coerceAtMost(2.5)
                    !yt.ok && cdn.ok && !cdn.stalled && cdn.mbps > 0.0 -> cdn.mbps * 0.65
                    else -> 0.0
                }

                val summaryLabel = when {
                    yt.ok && !yt.stalled && yt.mbps > 0.0 && cdn.ok && !cdn.stalled && cdn.mbps > 0.0 ->
                        "YT $ytFmt Мбит/с · CDN $cdnFmt"
                    yt.ok && !yt.stalled && yt.mbps > 0.0 ->
                        "YT $ytFmt Мбит/с"
                    yt.stalled && cdn.ok && !cdn.stalled && cdn.mbps > 0.0 ->
                        "YT троттлинг (<32КБ) · CDN $cdnFmt Мбит/с"
                    yt.stalled ->
                        "YT троттлинг (<32КБ)"
                    cdn.ok && !cdn.stalled && cdn.mbps > 0.0 ->
                        "CDN $cdnFmt Мбит/с (YT недост.)"
                    cdn.stalled ->
                        "Троттлинг (<32КБ)"
                    else ->
                        "Нет скорости"
                }

                ByeDpiSpeedTestResult(
                    ok = (yt.ok && !yt.stalled) || (cdn.ok && !cdn.stalled),
                    youtubeMbps = yt.mbps,
                    youtubeBytes = yt.bytesRead,
                    youtubeStalled = yt.stalled,
                    cdnMbps = cdn.mbps,
                    cdnBytes = cdn.bytesRead,
                    cdnStalled = cdn.stalled,
                    effectiveMbps = effectiveMbps,
                    summaryLabel = summaryLabel
                )
            } catch (t: Throwable) {
                ByeDpiSpeedTestResult(
                    ok = false,
                    youtubeMbps = 0.0,
                    youtubeBytes = 0L,
                    youtubeStalled = false,
                    cdnMbps = 0.0,
                    cdnBytes = 0L,
                    cdnStalled = false,
                    effectiveMbps = 0.0,
                    summaryLabel = "Сбой замера"
                )
            } finally {
                if (proc != null) {
                    runCatching {
                        proc.destroy()
                        if (!proc.waitFor(150, TimeUnit.MILLISECONDS)) {
                            proc.destroyForcibly()
                            proc.waitFor(100, TimeUnit.MILLISECONDS)
                        }
                    }
                    for (attempt in 0 until 4) {
                        if (!ByeDpiManager.probePortStatic(ByeDpiSettings.LISTEN_HOST, port)) break
                        runCatching { Thread.sleep(25) }
                    }
                }
            }
        }
    }

    private fun extractYouTubePlayerAssetPath(html: String): String? {
        val normalized = html.replace("\\/", "/")
        val baseJsRegex = Regex("(/s/player/[A-Za-z0-9_-]+/[^\"'\\s<>]*base\\.js)")
        baseJsRegex.find(normalized)?.groupValues?.getOrNull(1)?.let { return it }
        val anyPlayerJsRegex = Regex("(/s/player/[A-Za-z0-9_-]+/[^\"'\\s<>]+\\.js)")
        anyPlayerJsRegex.find(normalized)?.groupValues?.getOrNull(1)?.let { return it }
        val desktopJsRegex = Regex("(/s/desktop/[A-Za-z0-9_-]+/[^\"'\\s<>]+\\.js)")
        return desktopJsRegex.find(normalized)?.groupValues?.getOrNull(1)
    }

    private fun measureYouTubeSpeedThroughSocks(
        socksHost: String,
        socksPort: Int,
        cancelFlag: AtomicBoolean?
    ): StreamMeasure {
        if (cancelFlag?.get() == true) return StreamMeasure(false, 0L, 0L, 0.0, false)
        var conn: HttpURLConnection? = null
        var assetPath: String? = null
        var pageBytes = 0L
        var pageStartNs = System.nanoTime()
        var pageElapsedMs = 1L
        try {
            val proxy = Proxy(Proxy.Type.SOCKS, InetSocketAddress(socksHost, socksPort))
            conn = (URL("https://www.youtube.com/?hl=ru").openConnection(proxy) as HttpURLConnection).apply {
                requestMethod = "GET"
                instanceFollowRedirects = true
                connectTimeout = 3000
                readTimeout = 2800
                setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/125.0.0.0 Safari/537.36")
                setRequestProperty("Accept-Encoding", "identity")
                setRequestProperty("Connection", "close")
            }
            val code = conn.responseCode
            if (code in 200..399) {
                pageStartNs = System.nanoTime()
                val sb = StringBuilder()
                val buf = ByteArray(8192)
                val maxHtml = 520_000L
                val deadline = pageStartNs + 3_200_000_000L
                runCatching {
                    conn.inputStream.use { input ->
                        while (pageBytes < maxHtml && System.nanoTime() < deadline && cancelFlag?.get() != true) {
                            val n = input.read(buf)
                            if (n <= 0) break
                            pageBytes += n
                            if (sb.length < 220_000) {
                                sb.append(String(buf, 0, n, Charsets.UTF_8))
                            }
                            if (pageBytes >= 65_536L && sb.indexOf("base.js") >= 0) {
                                assetPath = extractYouTubePlayerAssetPath(sb.toString())
                                if (assetPath != null && pageBytes >= 131_072L) break
                            }
                        }
                    }
                }
                pageElapsedMs = ((System.nanoTime() - pageStartNs) / 1_000_000L).coerceAtLeast(1L)
                if (assetPath == null) {
                    assetPath = extractYouTubePlayerAssetPath(sb.toString())
                }
            }
        } catch (_: Throwable) {
            pageElapsedMs = ((System.nanoTime() - pageStartNs) / 1_000_000L).coerceAtLeast(1L)
        } finally {
            runCatching { conn?.disconnect() }
        }

        if (cancelFlag?.get() == true) return StreamMeasure(false, 0L, 0L, 0.0, false)

        val pageMeasure = if (pageBytes >= 16_384L) {
            val pageMbps = (pageBytes * 8.0) / (pageElapsedMs * 1000.0)
            StreamMeasure(true, pageBytes, pageElapsedMs, pageMbps, false)
        } else {
            StreamMeasure(false, pageBytes, pageElapsedMs, 0.0, pageBytes in 1L..16_383L)
        }

        if (!assetPath.isNullOrBlank()) {
            val assetMeasure = downloadStreamMeasure(
                urlStr = "https://www.youtube.com$assetPath",
                socksHost = socksHost,
                socksPort = socksPort,
                maxBytes = SPEED_MAX_YT_BYTES,
                connectTimeoutMs = 3000,
                readTimeoutMs = 2800,
                maxDurationMs = SPEED_MAX_DURATION_MS,
                cancelFlag = cancelFlag
            )
            if (assetMeasure.ok && assetMeasure.mbps >= pageMeasure.mbps) return assetMeasure
            if (pageMeasure.ok) return pageMeasure
        }

        val googleCdnMeasure = downloadStreamMeasure(
            urlStr = "https://ajax.googleapis.com/ajax/libs/threejs/r128/three.min.js",
            socksHost = socksHost,
            socksPort = socksPort,
            maxBytes = SPEED_MAX_YT_BYTES,
            connectTimeoutMs = 2800,
            readTimeoutMs = 2800,
            maxDurationMs = 3400L,
            cancelFlag = cancelFlag
        )
        if (googleCdnMeasure.ok && googleCdnMeasure.mbps >= pageMeasure.mbps) return googleCdnMeasure

        val ytImgMeasure = downloadStreamMeasure(
            urlStr = "https://i.ytimg.com/vi/aqz-KE-bpKQ/maxresdefault.jpg",
            socksHost = socksHost,
            socksPort = socksPort,
            maxBytes = SPEED_MAX_YT_BYTES,
            connectTimeoutMs = 2800,
            readTimeoutMs = 2800,
            maxDurationMs = 3000L,
            cancelFlag = cancelFlag
        )
        return listOf(pageMeasure, googleCdnMeasure, ytImgMeasure)
            .filter { it.ok }
            .maxByOrNull { it.mbps }
            ?: ytImgMeasure
    }

    private fun measureCdnSpeedThroughSocks(
        socksHost: String,
        socksPort: Int,
        cancelFlag: AtomicBoolean?
    ): StreamMeasure {
        val jsDelivr = downloadStreamMeasure(
            urlStr = "https://cdn.jsdelivr.net/npm/monaco-editor@0.45.0/min/vs/editor/editor.main.js",
            socksHost = socksHost,
            socksPort = socksPort,
            maxBytes = SPEED_MAX_CDN_BYTES,
            connectTimeoutMs = 2800,
            readTimeoutMs = 2800,
            maxDurationMs = SPEED_MAX_DURATION_MS,
            cancelFlag = cancelFlag
        )
        if ((jsDelivr.ok && !jsDelivr.stalled && jsDelivr.mbps > 0.0) || cancelFlag?.get() == true) {
            return jsDelivr
        }
        val cf = downloadStreamMeasure(
            urlStr = "https://speed.cloudflare.com/__down?bytes=2097152",
            socksHost = socksHost,
            socksPort = socksPort,
            maxBytes = SPEED_MAX_CDN_BYTES,
            connectTimeoutMs = 2800,
            readTimeoutMs = 2800,
            maxDurationMs = SPEED_MAX_DURATION_MS,
            cancelFlag = cancelFlag
        )
        if (cf.ok && cf.mbps >= jsDelivr.mbps) return cf
        return if (jsDelivr.ok) jsDelivr else cf
    }

    private fun downloadStreamMeasure(
        urlStr: String,
        socksHost: String,
        socksPort: Int,
        maxBytes: Long,
        connectTimeoutMs: Int,
        readTimeoutMs: Int,
        maxDurationMs: Long,
        cancelFlag: AtomicBoolean?
    ): StreamMeasure {
        var currentUrl = urlStr
        var redirects = 0
        while (redirects <= 3) {
            if (cancelFlag?.get() == true) return StreamMeasure(false, 0L, 0L, 0.0, false)
            var conn: HttpURLConnection? = null
            var bytesRead = 0L
            var connectedOk = false
            var reachedEof = false
            var startTransferNs = System.nanoTime()
            try {
                val proxy = Proxy(Proxy.Type.SOCKS, InetSocketAddress(socksHost, socksPort))
                conn = (URL(currentUrl).openConnection(proxy) as HttpURLConnection).apply {
                    requestMethod = "GET"
                    instanceFollowRedirects = false
                    connectTimeout = connectTimeoutMs
                    readTimeout = readTimeoutMs
                    setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/125.0.0.0 Safari/537.36")
                    setRequestProperty("Accept", "*/*")
                    setRequestProperty("Accept-Encoding", "identity")
                    setRequestProperty("Connection", "close")
                    if (currentUrl.contains("cloudflare.com", ignoreCase = true)) {
                        setRequestProperty("Referer", "https://speed.cloudflare.com/")
                        setRequestProperty("Origin", "https://speed.cloudflare.com")
                    }
                }
                val code = conn.responseCode
                if (code in listOf(301, 302, 303, 307, 308)) {
                    val loc = conn.getHeaderField("Location")?.trim().orEmpty()
                    runCatching { conn.disconnect() }
                    if (loc.isEmpty()) return StreamMeasure(false, 0L, 0L, 0.0, false)
                    currentUrl = URL(URL(currentUrl), loc).toString()
                    redirects++
                    continue
                }
                if (code !in 200..299) {
                    return StreamMeasure(false, 0L, 0L, 0.0, false)
                }
                connectedOk = true
                startTransferNs = System.nanoTime()
                val deadlineNs = startTransferNs + maxDurationMs * 1_000_000L
                val buf = ByteArray(8192)
                runCatching {
                    conn.inputStream.use { input ->
                        while (bytesRead < maxBytes && System.nanoTime() < deadlineNs && cancelFlag?.get() != true) {
                            val n = input.read(buf)
                            if (n <= 0) {
                                reachedEof = true
                                break
                            }
                            bytesRead += n
                        }
                    }
                }
                val elapsedMs = ((System.nanoTime() - startTransferNs) / 1_000_000L).coerceAtLeast(1L)
                val mbps = if (bytesRead > 0L) (bytesRead * 8.0) / (elapsedMs * 1000.0) else 0.0
                val stalled = !reachedEof && bytesRead in 1L..8_191L
                val ok = bytesRead >= 8_192L && !stalled
                return StreamMeasure(
                    ok = ok,
                    bytesRead = bytesRead,
                    elapsedMs = elapsedMs,
                    mbps = if (ok) mbps else 0.0,
                    stalled = stalled
                )
            } catch (_: Throwable) {
                val elapsedMs = ((System.nanoTime() - startTransferNs) / 1_000_000L).coerceAtLeast(1L)
                if (connectedOk && bytesRead >= 8_192L) {
                    val mbps = (bytesRead * 8.0) / (elapsedMs * 1000.0)
                    return StreamMeasure(true, bytesRead, elapsedMs, mbps, false)
                }
                val stalled = connectedOk && bytesRead in 0L..8_191L
                return StreamMeasure(false, bytesRead, elapsedMs, 0.0, stalled)
            } finally {
                runCatching { conn?.disconnect() }
            }
        }
        return StreamMeasure(false, 0L, 0L, 0.0, false)
    }
}

data class ByeDpiRouteProbeMetrics(
    val domain: String,
    val ok: Boolean,
    val pingMs: Int,
    val speedMbps: Double
)

data class SmartRulesOptResult(
    val checkedCount: Int,
    val changedDomains: List<String>,
    val changedDetails: List<String>,
    val namedVersionTitle: String = "",
    val summary: String = ""
)

object SmartRulesOptimizer {
    private val runningGuard = AtomicBoolean(false)

    fun normalizeRuleDomain(raw: String): String {
        var s = raw.trim().lowercase(java.util.Locale.US)
            .removePrefix("https://")
            .removePrefix("http://")
            .substringBefore("/")
            .substringBefore("?")
            .substringBefore("#")
            .substringBefore(":")
            .trimEnd('.')
        if (s.startsWith("www.") && s.count { it == '.' } >= 2) {
            s = s.removePrefix("www.")
        }
        return s
    }

    fun extractMixedPort(baseYaml: String): Int {
        for (line in baseYaml.lines()) {
            val t = line.trim()
            if (t.startsWith("#")) continue
            if (t.startsWith("mixed-port:") || t.startsWith("port:")) {
                val p = t.substringAfter(":").trim().takeWhile(Char::isDigit).toIntOrNull()
                if (p != null && p in 1024..65535) return p
            }
        }
        return 7897
    }

    fun probeDomainRouteMetrics(
        rawDomain: String,
        proxy: Proxy,
        timeoutMs: Int = 2800
    ): ByeDpiRouteProbeMetrics {
        val domain = normalizeRuleDomain(rawDomain)
        if (domain.isEmpty()) return ByeDpiRouteProbeMetrics(domain, false, 9999, 0.0)
        val initialUrl = when (domain) {
            "googlevideo.com" -> "https://redirector.googlevideo.com/generate_204"
            "i.ytimg.com" -> "https://i.ytimg.com/generate_204"
            else -> "https://$domain/"
        }
        var currentUrl = initialUrl
        var lastOk = false
        var lastPing = 9999
        var lastSpeed = 0.0

        for (hop in 0..1) {
            var conn: HttpURLConnection? = null
            try {
                val t0 = System.currentTimeMillis()
                conn = (URL(currentUrl).openConnection(proxy) as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = timeoutMs
                    readTimeout = timeoutMs
                    instanceFollowRedirects = false
                    useCaches = false
                    setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36")
                    setRequestProperty("Accept-Encoding", "identity")
                    setRequestProperty("Connection", "close")
                }
                val code = conn.responseCode
                val tHeaders = System.currentTimeMillis()
                val pingMs = (tHeaders - t0).toInt().coerceAtLeast(1)
                if (code in 300..399 && hop == 0) {
                    val loc = conn.getHeaderField("Location").orEmpty().trim()
                    val nextUrl = runCatching { URL(URL(currentUrl), loc).toString() }.getOrNull()
                    val nextHost = runCatching { java.net.URI(nextUrl ?: "").host?.lowercase(java.util.Locale.US).orEmpty() }.getOrDefault("")
                    if (!nextUrl.isNullOrBlank() && (nextHost == domain || nextHost.endsWith(".$domain"))) {
                        lastOk = true
                        lastPing = pingMs
                        currentUrl = nextUrl
                        continue
                    }
                }
                val ok = code in 200..499
                var speedMbps = 0.0
                if (ok) {
                    val maxBytes = 512 * 1024
                    val maxReadWindowMs = 1800L
                    val buf = ByteArray(16 * 1024)
                    var totalBytes = 0L
                    val readStart = System.currentTimeMillis()
                    runCatching {
                        val stream = if (code in 200..399) conn.inputStream else conn.errorStream
                        stream?.use { inp ->
                            while (totalBytes < maxBytes) {
                                if (System.currentTimeMillis() - readStart >= maxReadWindowMs) break
                                val n = inp.read(buf)
                                if (n <= 0) break
                                totalBytes += n
                            }
                        }
                    }
                    val readMs = (System.currentTimeMillis() - readStart).coerceAtLeast(1L)
                    if (totalBytes >= 16_384L) {
                        speedMbps = (totalBytes.toDouble() * 8.0) / (readMs.toDouble() * 1000.0)
                    }
                }
                lastOk = ok
                lastPing = if (ok) pingMs else 9999
                lastSpeed = speedMbps
                break
            } catch (_: Throwable) {
                if (hop == 0) {
                    lastOk = false
                    lastPing = 9999
                    lastSpeed = 0.0
                }
                break
            } finally {
                runCatching { conn?.disconnect() }
            }
        }
        return ByeDpiRouteProbeMetrics(domain, lastOk, lastPing, lastSpeed)
    }

    fun shouldDpiWinOverCurrentRule(
        cur: ByeDpiRouteProbeMetrics,
        dpi: ByeDpiRouteProbeMetrics
    ): Pair<Boolean, String> {
        if (!dpi.ok) return false to "DPI недоступен на проверке"
        if (!cur.ok) {
            return true to "по rules недоступен, через DPI OK (${dpi.pingMs}мс)"
        }
        if (dpi.speedMbps > 0.0 && cur.speedMbps > 0.0) {
            val maxS = maxOf(dpi.speedMbps, cur.speedMbps)
            val minS = minOf(dpi.speedMbps, cur.speedMbps)
            if ((maxS - minS) / maxS > 0.35) {
                val dpiFaster = dpi.speedMbps > cur.speedMbps
                val pct = (((maxS - minS) / minS) * 100.0).toInt().coerceAtLeast(36)
                val dpiStr = String.format(java.util.Locale.US, "%.1f", dpi.speedMbps)
                val curStr = String.format(java.util.Locale.US, "%.1f", cur.speedMbps)
                return if (dpiFaster) {
                    true to "DPI быстрее по скорости (+$pct%: $dpiStr vs $curStr Mbps)"
                } else {
                    false to "rules быстрее по скорости (+$pct%: $curStr vs $dpiStr Mbps)"
                }
            }
        }
        val dpiBetterPing = dpi.pingMs in 1..9998 && (cur.pingMs !in 1..9998 || dpi.pingMs < cur.pingMs)
        return if (dpiBetterPing) {
            true to "DPI быстрее по пингу (${dpi.pingMs}мс vs ${cur.pingMs}мс)"
        } else {
            false to "rules оптимальны по пингу (${cur.pingMs}мс vs ${dpi.pingMs}мс)"
        }
    }

    private const val SMART_RULES_VERSION_PREFIX = "Автоматическое улучшение:"
    private const val SMART_RULES_CHANGES_SEP = " · Изменения: "

    private fun buildNamedSnapshotTitle(
        context: Context,
        sourceParts: ru.mwar.extendedroutes.data.ConfigParts,
        changedDomains: List<String>
    ): Pair<String, Boolean> {
        val versions = ru.mwar.extendedroutes.data.ConfigHistoryManager.listVersions(context.filesDir)
        val existingAuto = versions.firstOrNull { it.isNamed && it.note.startsWith(SMART_RULES_VERSION_PREFIX) }
        val sourceMatchesAuto = existingAuto != null &&
            ru.mwar.extendedroutes.data.ConfigHistoryManager.readVersionParts(existingAuto) == sourceParts

        val baseOrigin: String
        val mergedShown: List<String>
        val totalCount: Int

        if (sourceMatchesAuto && existingAuto != null) {
            val body = existingAuto.note.removePrefix(SMART_RULES_VERSION_PREFIX).trim()
            baseOrigin = body.substringBefore(SMART_RULES_CHANGES_SEP).trim()
            val prevChanges = body.substringAfter(SMART_RULES_CHANGES_SEP, "")
            val prevTotal = Regex("\\+(\\d+)").find(prevChanges)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
            val insideParens = prevChanges.substringAfter("(", "").substringBeforeLast(")", "")
            val prevDomains = insideParens
                .split(",")
                .map { it.trim().replace(Regex("\\s*\\+\\d+$"), "").trim() }
                .filter { it.isNotEmpty() && it.contains(".") }
            val newlyAdded = changedDomains.filter { d -> prevDomains.none { it.equals(d, ignoreCase = true) } }
            mergedShown = (prevDomains + newlyAdded).distinct()
            totalCount = maxOf(prevTotal + newlyAdded.size, mergedShown.size)
        } else {
            val sourceCombined = sourceParts.combineToConfigYaml()
            val sourceLines = if (sourceCombined.isEmpty()) 0 else sourceCombined.count { it == '\n' } + 1
            val sourceBytes = sourceCombined.toByteArray(Charsets.UTF_8).size
            val matchedVer = versions.firstOrNull { v ->
                !(v.isNamed && v.note.startsWith(SMART_RULES_VERSION_PREFIX)) &&
                    ru.mwar.extendedroutes.data.ConfigHistoryManager.readVersionParts(v) == sourceParts
            }
            val syncCfg = ru.mwar.extendedroutes.data.ProfileStore.loadSyncConfig(context)
            val activeProfName = ru.mwar.extendedroutes.data.ProfileStore.loadCollection(context)?.profiles
                ?.firstOrNull { it.id == syncCfg.activeProfileId }?.name
                ?.takeIf { it.isNotBlank() } ?: "Основной"
            val rawBaseName = matchedVer?.note?.trim()?.takeIf { it.isNotEmpty() } ?: activeProfName
            val baseName = rawBaseName.removePrefix(SMART_RULES_VERSION_PREFIX).substringBefore(SMART_RULES_CHANGES_SEP).trim()
                .ifEmpty { activeProfName }
            val fmt = java.text.SimpleDateFormat("dd.MM.yyyy HH:mm:ss", java.util.Locale.getDefault())
            val fallbackDate = fmt.format(
                java.util.Date(
                    File(context.filesDir, MwVpnService.CONFIG_FILE_NAME).lastModified().takeIf { it > 0L }
                        ?: System.currentTimeMillis()
                )
            )
            val baseDate = matchedVer?.formattedTime?.trim()?.takeIf { it.isNotEmpty() } ?: fallbackDate
            baseOrigin = "$baseName, $baseDate, $sourceLines строк, $sourceBytes байт"
            mergedShown = changedDomains.distinct()
            totalCount = mergedShown.size
        }

        val previewList = mergedShown.take(3)
        val overflow = (totalCount - previewList.size).coerceAtLeast(0)
        val overflowSuffix = if (overflow > 0) " +$overflow" else ""
        val changeSummary = "+$totalCount → ByeDPI (${previewList.joinToString(", ")}$overflowSuffix)"
        return "$SMART_RULES_VERSION_PREFIX $baseOrigin$SMART_RULES_CHANGES_SEP$changeSummary" to (existingAuto != null)
    }

    /**
     * «Умное обновление Rules» для Android:
     * сравнивает доступ к сайтам, прошедшим DPI-тест, через текущие rules (127.0.0.1:mixed-port)
     * против активного ByeDPI (127.0.0.1:10809) по правилу скорости (>35%) или пинга.
     * При улучшении обновляет rules, создаёт Именованную версию в Истории версий,
     * применяет конфиг на горячую и показывает предупреждение пользователю.
     */
    fun optimizeRulesForDomains(
        context: Context,
        candidateDomains: List<String>,
        onProgress: ((String) -> Unit)? = null
    ): SmartRulesOptResult {
        val appCtx = context.applicationContext
        val ui = CoreState.state.value
        if (!ui.running || ui.routingMode != ru.mwar.extendedroutes.data.RoutingMode.RULE) {
            return SmartRulesOptResult(0, emptyList(), emptyList(), summary = "Доступно при запущенном VPN в режиме Правила (Rules)")
        }
        if (!ByeDpiPrefs.load(appCtx).enabled) {
            return SmartRulesOptResult(0, emptyList(), emptyList(), summary = "ByeDPI отключён")
        }
        if (!runningGuard.compareAndSet(false, true)) {
            return SmartRulesOptResult(0, emptyList(), emptyList(), summary = "Проверка Rules уже выполняется")
        }
        return try {
            val normalizedCandidates = candidateDomains
                .map { normalizeRuleDomain(it) }
                .filter { it.isNotEmpty() && it.contains(".") }
                .distinct()
            if (normalizedCandidates.isEmpty()) {
                return SmartRulesOptResult(0, emptyList(), emptyList(), summary = "Нет доменов для проверки Rules")
            }

            val sourceParts = ru.mwar.extendedroutes.data.ConfigHistoryManager.loadOrMigrate(appCtx.filesDir).parts
            val domainsToCheck = normalizedCandidates.filter { domain ->
                ru.mwar.extendedroutes.data.ProxyLinkParser.applySmartRuleForDomain(
                    rulesYaml = sourceParts.rules,
                    domain = domain,
                    newProxyTarget = "ByeDPI"
                ).changed
            }
            if (domainsToCheck.isEmpty()) {
                val msg = "Все ${normalizedCandidates.size} проверенных сайтов уже идут через ByeDPI"
                CoreState.appendLog("INFO", "SmartRules", msg)
                return SmartRulesOptResult(0, emptyList(), emptyList(), summary = msg)
            }

            val mixedPort = extractMixedPort(sourceParts.base)
            val rulesProxy = Proxy(Proxy.Type.HTTP, InetSocketAddress("127.0.0.1", mixedPort))
            val dpiProxy = Proxy(Proxy.Type.SOCKS, InetSocketAddress(ByeDpiSettings.LISTEN_HOST, ByeDpiSettings.LISTEN_PORT))

            var workingRules = sourceParts.rules
            val changedDomains = mutableListOf<String>()
            val changedDetails = mutableListOf<String>()

            for ((idx, domain) in domainsToCheck.withIndex()) {
                onProgress?.invoke("✨ Умное обновление Rules [${idx + 1}/${domainsToCheck.size}]: $domain...")
                val curM = probeDomainRouteMetrics(domain, rulesProxy, timeoutMs = 2800)
                val dpiM = probeDomainRouteMetrics(domain, dpiProxy, timeoutMs = 2800)
                val (dpiWins, reason) = shouldDpiWinOverCurrentRule(curM, dpiM)
                CoreState.appendLog(
                    "INFO",
                    "SmartRules",
                    "$domain: rules=${if (curM.ok) "${curM.pingMs}мс/${String.format(java.util.Locale.US, "%.1f", curM.speedMbps)}Mbps" else "FAIL"} vs DPI=${if (dpiM.ok) "${dpiM.pingMs}мс/${String.format(java.util.Locale.US, "%.1f", dpiM.speedMbps)}Mbps" else "FAIL"} → ${if (dpiWins) "обновить → ByeDPI" else "оставить"} ($reason)"
                )
                if (dpiWins) {
                    val res = ru.mwar.extendedroutes.data.ProxyLinkParser.applySmartRuleForDomain(
                        rulesYaml = workingRules,
                        domain = domain,
                        newProxyTarget = "ByeDPI"
                    )
                    if (res.changed) {
                        workingRules = res.rulesYaml
                        val label = if (res.ruleType == "GEOSITE") "GEOSITE:${res.ruleValue}" else domain
                        changedDomains.add(label)
                        changedDetails.add("$label → ByeDPI ($reason)")
                    }
                }
            }

            if (changedDomains.isNotEmpty() && workingRules != sourceParts.rules) {
                val updatedParts = sourceParts.copy(rules = workingRules)
                val (namedTitle, wasUpdated) = buildNamedSnapshotTitle(appCtx, sourceParts, changedDomains)
                ru.mwar.extendedroutes.data.ConfigHistoryManager.savePartsUpsertingNamedByPrefix(
                    filesDir = appCtx.filesDir,
                    parts = updatedParts,
                    prefix = SMART_RULES_VERSION_PREFIX,
                    note = namedTitle
                )
                ru.mwar.extendedroutes.data.ProfileStore.snapshotCurrentIntoActiveProfile(appCtx, updatedParts)

                val baseline = CoreState.getSessionBaseline()
                val beforeSnap = baseline?.parts ?: sourceParts
                val syncCfg = ru.mwar.extendedroutes.data.ProfileStore.loadSyncConfig(appCtx)
                val activeProf = ru.mwar.extendedroutes.data.ProfileStore.loadCollection(appCtx)?.profiles
                    ?.firstOrNull { it.id == syncCfg.activeProfileId }
                CoreState.recordPendingChange(
                    context = appCtx,
                    requiresRestart = false,
                    beforeParts = beforeSnap,
                    profileId = activeProf?.id ?: syncCfg.activeProfileId,
                    profileName = activeProf?.name ?: "Основной",
                    summary = namedTitle,
                    beforeRoutingMode = baseline?.routingMode ?: CoreState.state.value.routingMode,
                    beforeMultiProxyMode = baseline?.multiProxyMode ?: CoreState.state.value.multiProxyMode,
                    beforeGlobalGroup = baseline?.globalProxyGroup ?: CoreState.state.value.globalProxyGroup,
                    beforeGlobalChain = baseline?.globalProxyChain ?: CoreState.state.value.globalProxyChain,
                    currentParts = updatedParts
                )
                CoreState.refreshHotReloadState(updatedParts, "Умное обновление Rules (${changedDomains.size})", appCtx)
                runCatching {
                    appCtx.startService(
                        android.content.Intent(appCtx, MwVpnService::class.java)
                            .setAction(MwVpnService.ACTION_RELOAD)
                    )
                }
                changedDomains.forEach { d ->
                    runCatching { ru.mwar.extendedroutes.data.MihomoMonitor.closeAndClearConnectionsForTarget(d, false) }
                }
                val verAction = if (wasUpdated) "обновлена именованная версия" else "создана именованная версия"
                val notice = "Конфиг обновлён по результатам умного тестирования Rules (оптимизировано доменов: ${changedDomains.size}). В Истории версий $verAction: «$namedTitle»"
                CoreState.setSmartRulesUpdateNotice(notice, changedDetails)
                CoreState.bumpConfigExternalRevision()
                CoreState.appendLog("WARN", "SmartRules", notice)
                SmartRulesOptResult(domainsToCheck.size, changedDomains, changedDetails, namedTitle, notice)
            } else {
                val msg = "Проверка Rules завершена: текущие правила уже оптимальны (${domainsToCheck.size} доменов)"
                CoreState.appendLog("INFO", "SmartRules", msg)
                SmartRulesOptResult(domainsToCheck.size, emptyList(), emptyList(), summary = msg)
            }
        } finally {
            runningGuard.set(false)
        }
    }

    /**
     * Локальная валидация умных правил, пришедших через синхронизацию (например, с ПК):
     * проверяет на ЭТОМ устройстве, действительно ли ByeDPI оптимален для доменов,
     * которые раньше шли через другой прокси/группу. Если на телефоне ByeDPI хуже или не работает —
     * сохраняет локальную подмену ТОЛЬКО для этих строк (не затрагивая общий файл синхронизации).
     */
    fun validatePendingSyncedRules(context: Context): Int {
        val appCtx = context.applicationContext
        val ui = CoreState.state.value
        if (!ui.running || ui.routingMode != ru.mwar.extendedroutes.data.RoutingMode.RULE) return 0
        val pending = LocalSmartRuleOverrides.getPendingValidation(appCtx)
        if (pending.isEmpty()) return 0
        if (!runningGuard.compareAndSet(false, true)) return 0
        return try {
            val fallbacks = LocalSmartRuleOverrides.getFallbackTargets(appCtx)
            val byeEnabled = ByeDpiPrefs.load(appCtx).enabled
            val dpiProxy = Proxy(Proxy.Type.SOCKS, InetSocketAddress(ByeDpiSettings.LISTEN_HOST, ByeDpiSettings.LISTEN_PORT))
            val overrides = LocalSmartRuleOverrides.getOverrides(appCtx).toMutableMap()
            var changedOverrides = 0
            val logItems = mutableListOf<String>()

            for (rawDomain in pending) {
                val domain = normalizeRuleDomain(rawDomain)
                val fallback = fallbacks[domain]?.trim().orEmpty()
                if (domain.isEmpty() || fallback.isEmpty()) {
                    LocalSmartRuleOverrides.clearPending(appCtx, domain)
                    continue
                }
                val testUrl = when (domain) {
                    "googlevideo.com" -> "https://redirector.googlevideo.com/generate_204"
                    "i.ytimg.com" -> "https://i.ytimg.com/generate_204"
                    else -> "https://$domain/"
                }
                val dpiM = if (byeEnabled) {
                    probeDomainRouteMetrics(domain, dpiProxy, timeoutMs = 2600)
                } else {
                    ByeDpiRouteProbeMetrics(domain, false, 9999, 0.0)
                }

                val fallbackPingMs: Int = if (fallback.equals("DIRECT", ignoreCase = true)) {
                    val directM = probeDomainRouteMetrics(domain, Proxy.NO_PROXY, timeoutMs = 2600)
                    if (directM.ok) directM.pingMs else -1
                } else {
                    ru.mwar.extendedroutes.jni.CoreBridge.testProxyDelay(fallback, testUrl, 2800)
                }

                val dpiIsOptimal = when {
                    !dpiM.ok -> false
                    fallbackPingMs <= 0 -> true
                    else -> dpiM.pingMs <= fallbackPingMs + 45
                }

                if (dpiIsOptimal) {
                    if (overrides.remove(domain) != null) changedOverrides++
                    logItems.add("$domain: ByeDPI OK (${dpiM.pingMs}мс vs $fallback ${if (fallbackPingMs > 0) "${fallbackPingMs}мс" else "FAIL"})")
                } else {
                    if (overrides[domain] != fallback) {
                        overrides[domain] = fallback
                        changedOverrides++
                    }
                    logItems.add("$domain → локально $fallback (ByeDPI ${if (dpiM.ok) "${dpiM.pingMs}мс" else "FAIL"} vs ${if (fallbackPingMs > 0) "${fallbackPingMs}мс" else "—"})")
                }
                LocalSmartRuleOverrides.clearPending(appCtx, domain)
            }

            LocalSmartRuleOverrides.saveOverrides(appCtx, overrides)
            if (logItems.isNotEmpty()) {
                CoreState.appendLog("INFO", "SmartRules-Local", "Локальная проверка синхронизированных правил: ${logItems.joinToString("; ")}")
            }
            if (changedOverrides > 0) {
                runCatching {
                    appCtx.startService(
                        android.content.Intent(appCtx, MwVpnService::class.java)
                            .setAction(MwVpnService.ACTION_RELOAD)
                    )
                }
            }
            changedOverrides
        } finally {
            runningGuard.set(false)
        }
    }
}

/**
 * Локальные подмены строк rules для умных доменов (хранятся только на этом устройстве,
 * НЕ попадают в JSON синхронизации — исключают конфликт стратегий между ПК и телефоном).
 */
object LocalSmartRuleOverrides {
    private const val PREF_NAME = "mw_local_smart_rule_overrides"
    private const val KEY_OVERRIDES = "overrides_json"
    private const val KEY_FALLBACKS = "fallbacks_json"
    private const val KEY_PENDING = "pending_json"

    private fun isByeDpiTarget(target: String): Boolean {
        val t = target.trim()
        return t.equals("ByeDPI", ignoreCase = true) || t.equals("Proxy-ByeDPI", ignoreCase = true)
    }

    fun getSmartManagedDomains(context: Context): Set<String> {
        val out = LinkedHashSet<String>()
        ByeDpiSettings.DEFAULT_SMART_TARGETS.forEach { d ->
            SmartRulesOptimizer.normalizeRuleDomain(d).takeIf { it.isNotEmpty() }?.let { out.add(it) }
        }
        ByeDpiPrefs.loadSmartTargets(context).forEach { d ->
            SmartRulesOptimizer.normalizeRuleDomain(d).takeIf { it.isNotEmpty() }?.let { out.add(it) }
        }
        ByeDpiPrefs.loadSmartPriorityGroups(context).flatten().forEach { d ->
            SmartRulesOptimizer.normalizeRuleDomain(d).takeIf { it.isNotEmpty() }?.let { out.add(it) }
        }
        return out
    }

    fun getOverrides(context: Context): Map<String, String> = readMap(context, KEY_OVERRIDES)
    fun getFallbackTargets(context: Context): Map<String, String> = readMap(context, KEY_FALLBACKS)
    fun getPendingValidation(context: Context): Set<String> = readSet(context, KEY_PENDING)

    fun saveOverrides(context: Context, map: Map<String, String>) = writeMap(context, KEY_OVERRIDES, map)

    fun clearPending(context: Context, domain: String) {
        val key = SmartRulesOptimizer.normalizeRuleDomain(domain)
        if (key.isEmpty()) return
        val next = readSet(context, KEY_PENDING).toMutableSet()
        if (next.remove(key)) writeSet(context, KEY_PENDING, next)
    }

    fun clearOverridesForUserManualEdit(context: Context, prevRulesYaml: String, nextRulesYaml: String) {
        val smartDomains = getSmartManagedDomains(context)
        val prevMap = extractSmartRuleTargets(prevRulesYaml, smartDomains)
        val nextMap = extractSmartRuleTargets(nextRulesYaml, smartDomains)
        val curOverrides = readMap(context, KEY_OVERRIDES).toMutableMap()
        val curPending = readSet(context, KEY_PENDING).toMutableSet()
        var ovChanged = false
        var pendChanged = false
        for (d in smartDomains) {
            if (prevMap[d] != nextMap[d]) {
                if (curOverrides.remove(d) != null) ovChanged = true
                if (curPending.remove(d)) pendChanged = true
            }
        }
        if (ovChanged) writeMap(context, KEY_OVERRIDES, curOverrides)
        if (pendChanged) writeSet(context, KEY_PENDING, curPending)
    }

    /**
     * Вызывается при получении rules из внешнего файла синхронизации:
     * если для умного домена пришёл ByeDPI вместо прежнего прокси — запоминаем прежний таргет
     * и ставим домен в очередь локальной проверки (на этом телефоне).
     */
    fun onIncomingSyncedRules(context: Context, prevRulesYaml: String, incomingRulesYaml: String): List<String> {
        val smartDomains = getSmartManagedDomains(context)
        if (smartDomains.isEmpty()) return emptyList()
        val prevMap = extractSmartRuleTargets(prevRulesYaml, smartDomains)
        val nextMap = extractSmartRuleTargets(incomingRulesYaml, smartDomains)
        val fallbacks = readMap(context, KEY_FALLBACKS).toMutableMap()
        val overrides = readMap(context, KEY_OVERRIDES).toMutableMap()
        val pending = readSet(context, KEY_PENDING).toMutableSet()
        val newlyQueued = mutableListOf<String>()

        for (d in smartDomains) {
            val prevTarget = prevMap[d]?.trim().orEmpty()
            val nextTarget = nextMap[d]?.trim().orEmpty()
            if (nextTarget.isEmpty()) continue
            if (isByeDpiTarget(nextTarget)) {
                val effectivePrev = when {
                    prevTarget.isNotEmpty() && !isByeDpiTarget(prevTarget) -> prevTarget
                    else -> fallbacks[d].orEmpty()
                }
                if (effectivePrev.isNotEmpty() && !isByeDpiTarget(effectivePrev)) {
                    fallbacks[d] = effectivePrev
                    pending.add(d)
                    newlyQueued.add(d)
                }
            } else {
                overrides.remove(d)
                pending.remove(d)
                fallbacks[d] = nextTarget
            }
        }
        writeMap(context, KEY_FALLBACKS, fallbacks)
        writeMap(context, KEY_OVERRIDES, overrides)
        writeSet(context, KEY_PENDING, pending)
        return newlyQueued
    }

    /**
     * Подменяет ТОЛЬКО строки умных доменов (у которых в конфиге ByeDPI) в runtime YAML для mihomo.
     * Исходный config.yaml и JSON синхронизации при этом остаются нетронутыми.
     */
    fun applyLocalOverridesToYaml(context: Context, fullYaml: String): Pair<String, Int> {
        val overrides = readMap(context, KEY_OVERRIDES)
        if (overrides.isEmpty()) return fullYaml to 0
        val smartDomains = getSmartManagedDomains(context)
        val validTargets = LinkedHashSet<String>().apply {
            add("DIRECT")
            add("REJECT")
            ru.mwar.extendedroutes.data.ProxyLinkParser.extractProxiesFromYaml(fullYaml)
                .filter { it.enabled }.forEach { add(it.name) }
            ru.mwar.extendedroutes.data.ProxyLinkParser.extractProxyGroupsDetailed(fullYaml)
                .filter { it.enabled }.forEach { add(it.name) }
        }
        val lines = fullYaml.replace("\r\n", "\n").lines()
        var inRules = false
        var replaced = 0
        val out = ArrayList<String>(lines.size)
        for (line in lines) {
            val t = line.trim()
            if (line.isNotEmpty() && line[0] != ' ' && line[0] != '\t' && !t.startsWith("#") && t.contains(":")) {
                inRules = t.startsWith("rules:")
                out.add(line)
                continue
            }
            if (!inRules || t.isEmpty() || t.startsWith("#") || !t.startsWith("-")) {
                out.add(line)
                continue
            }
            val codePart = line.substringBefore("#")
            val commentPart = if (line.contains("#")) "#" + line.substringAfter("#") else ""
            val dashIdx = codePart.indexOf('-')
            if (dashIdx < 0) {
                out.add(line)
                continue
            }
            val prefix = codePart.substring(0, dashIdx + 1) + " "
            val ruleBody = codePart.substring(dashIdx + 1).trim()
            val parts = ruleBody.split(",").map { it.trim() }
            if (parts.size >= 3) {
                val rType = parts[0].uppercase(java.util.Locale.US)
                val rVal = SmartRulesOptimizer.normalizeRuleDomain(parts[1])
                val rTarget = parts[2]
                val overrideTarget = if (rType in setOf("DOMAIN-SUFFIX", "DOMAIN") && rVal in smartDomains && isByeDpiTarget(rTarget)) {
                    overrides[rVal]
                } else null
                if (!overrideTarget.isNullOrBlank() && validTargets.any { it.equals(overrideTarget, ignoreCase = true) }) {
                    val rebuilt = (listOf(parts[0], parts[1], overrideTarget) + parts.drop(3)).joinToString(",")
                    val suffix = if (commentPart.isNotEmpty()) " $commentPart" else ""
                    out.add("$prefix$rebuilt$suffix")
                    replaced++
                    continue
                }
            }
            out.add(line)
        }
        return if (replaced > 0) out.joinToString("\n") to replaced else fullYaml to 0
    }

    private fun extractSmartRuleTargets(rulesYaml: String, smartDomains: Set<String>): Map<String, String> {
        val result = linkedMapOf<String, String>()
        for (line in rulesYaml.replace("\r\n", "\n").lines()) {
            val t = line.trim()
            if (t.isEmpty() || t.startsWith("#") || !t.startsWith("-")) continue
            val body = t.removePrefix("-").substringBefore("#").trim()
            val parts = body.split(",").map { it.trim() }
            if (parts.size < 3) continue
            val rType = parts[0].uppercase(java.util.Locale.US)
            if (rType != "DOMAIN-SUFFIX" && rType != "DOMAIN") continue
            val d = SmartRulesOptimizer.normalizeRuleDomain(parts[1])
            if (d in smartDomains && d !in result) {
                result[d] = parts[2]
            }
        }
        return result
    }

    private fun readMap(context: Context, key: String): Map<String, String> {
        val raw = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).getString(key, null).orEmpty()
        if (raw.isBlank()) return emptyMap()
        return runCatching {
            val obj = JSONObject(raw)
            val out = linkedMapOf<String, String>()
            val it = obj.keys()
            while (it.hasNext()) {
                val k = it.next()
                val v = obj.optString(k, "").trim()
                if (k.isNotBlank() && v.isNotEmpty()) out[k] = v
            }
            out
        }.getOrElse { emptyMap() }
    }

    private fun writeMap(context: Context, key: String, map: Map<String, String>) {
        val obj = JSONObject()
        map.forEach { (k, v) -> if (k.isNotBlank() && v.isNotBlank()) obj.put(k, v) }
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit().putString(key, obj.toString()).apply()
    }

    private fun readSet(context: Context, key: String): Set<String> {
        val raw = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).getString(key, null).orEmpty()
        if (raw.isBlank()) return emptySet()
        return runCatching {
            val arr = JSONArray(raw)
            val out = LinkedHashSet<String>()
            for (i in 0 until arr.length()) {
                val s = arr.optString(i, "").trim()
                if (s.isNotEmpty()) out.add(s)
            }
            out
        }.getOrElse { emptySet() }
    }

    private fun writeSet(context: Context, key: String, set: Set<String>) {
        val arr = JSONArray()
        set.forEach { if (it.isNotBlank()) arr.put(it) }
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit().putString(key, arr.toString()).apply()
    }
}

class ByeDpiManager(private val context: Context) {
    @Volatile
    private var process: Process? = null

    @Volatile
    private var logThread: Thread? = null

    @Synchronized
    fun start(settings: ByeDpiSettings): Boolean {
        stop(silent = true)

        if (!settings.enabled) {
            CoreState.setByeDpiState(false, "Отключён в настройках")
            return false
        }

        val bin = File(context.applicationInfo.nativeLibraryDir, "libciadpi.so")
        if (!bin.exists()) {
            val msg = "Бинарник libciadpi.so не найден в ${context.applicationInfo.nativeLibraryDir}"
            CoreState.appendLog("ERROR", "ByeDPI", msg)
            CoreState.setByeDpiState(false, "Ошибка: libciadpi.so не найден")
            CoreState.reportErrorBanner("ByeDPI", "Бинарник libciadpi.so не найден")
            return false
        }

        val parsedExtraArgs = sanitizeArgsStatic(splitShellArgsStatic(settings.args), settings.selectedSni)
        val cmd = mutableListOf(
            bin.absolutePath,
            "--ip", ByeDpiSettings.LISTEN_HOST,
            "--port", ByeDpiSettings.LISTEN_PORT.toString()
        )
        cmd.addAll(parsedExtraArgs)

        return try {
            CoreState.appendLog("INFO", "ByeDPI", "Запуск: ciadpi --ip 127.0.0.1 --port 10809 ${parsedExtraArgs.joinToString(" ")}")
            val proc = ProcessBuilder(cmd)
                .directory(context.filesDir)
                .redirectErrorStream(true)
                .start()
            process = proc
            val lastErrorLine = java.util.concurrent.atomic.AtomicReference<String?>(null)
            val lastOutputLine = java.util.concurrent.atomic.AtomicReference<String?>(null)
            val startedFlag = java.util.concurrent.atomic.AtomicBoolean(false)

            val reader = Thread({
                try {
                    BufferedReader(InputStreamReader(proc.inputStream)).use { br ->
                        var line: String?
                        while (br.readLine().also { line = it } != null) {
                            val text = line?.trim().orEmpty()
                            if (text.isNotEmpty()) {
                                lastOutputLine.set(text)
                                val isErr = text.contains("error", ignoreCase = true) ||
                                    text.contains("invalid", ignoreCase = true) ||
                                    text.contains("unrecognized", ignoreCase = true) ||
                                    text.contains("unknown", ignoreCase = true) ||
                                    text.contains("fail", ignoreCase = true) ||
                                    text.contains("cannot", ignoreCase = true) ||
                                    text.contains("address already in use", ignoreCase = true)
                                if (isErr) {
                                    lastErrorLine.set(text)
                                }
                                val lvl = if (isErr) "ERROR" else "INFO"
                                CoreState.appendLog(lvl, "ByeDPI", text)
                            }
                        }
                    }
                } catch (_: Throwable) {
                } finally {
                    if (process === proc) {
                        val code = runCatching { proc.exitValue() }.getOrNull()
                        if (code != null) {
                            CoreState.setByeDpiState(false, "Завершён (код $code)")
                            CoreState.appendLog("WARN", "ByeDPI", "Процесс libciadpi.so завершился (код $code)")
                            if (startedFlag.get() && code != 0) {
                                val detail = lastErrorLine.get() ?: lastOutputLine.get()
                                val reason = if (!detail.isNullOrBlank()) {
                                    "$detail (код $code)"
                                } else {
                                    "Процесс libciadpi.so завершился неожиданно (код $code)"
                                }
                                CoreState.reportErrorBanner("ByeDPI", reason)
                            }
                        }
                    }
                }
            }, "mw-byedpi-log").apply {
                isDaemon = true
                start()
            }
            logThread = reader

            // Ждём до 450мс, пока SOCKS5 откроет порт 127.0.0.1:10809
            var listening = false
            for (attempt in 0 until 9) {
                if (!proc.isAlive) break
                if (probePortStatic(ByeDpiSettings.LISTEN_HOST, ByeDpiSettings.LISTEN_PORT)) {
                    listening = true
                    break
                }
                Thread.sleep(50)
            }

            if (!proc.isAlive) {
                runCatching { reader.join(100) }
                val exitCode = runCatching { proc.exitValue() }.getOrDefault(-1)
                val detail = lastErrorLine.get() ?: lastOutputLine.get()
                val reason = if (!detail.isNullOrBlank()) {
                    "$detail (код $exitCode)"
                } else {
                    "Некорректные аргументы запуска (код $exitCode)"
                }
                CoreState.setByeDpiState(false, "Ошибка аргументов (код $exitCode)")
                CoreState.appendLog("ERROR", "ByeDPI", "Не удалось запустить ByeDPI: $reason")
                CoreState.reportErrorBanner("ByeDPI", reason)
                false
            } else {
                startedFlag.set(true)
                val statusLabel = if (listening) {
                    "Активен · 127.0.0.1:10809"
                } else {
                    "Запущен · 127.0.0.1:10809"
                }
                CoreState.setByeDpiState(true, statusLabel)
                CoreState.appendLog("INFO", "ByeDPI", "SOCKS5 готов на 127.0.0.1:10809 (исключён из tun0 через UID)")
                true
            }
        } catch (t: Throwable) {
            val errText = t.message?.takeIf { it.isNotBlank() } ?: t.javaClass.simpleName
            CoreState.appendLog("ERROR", "ByeDPI", "Сбой запуска: $errText")
            CoreState.setByeDpiState(false, "Ошибка: $errText")
            CoreState.reportErrorBanner("ByeDPI", errText)
            false
        }
    }

    @Synchronized
    fun stop(silent: Boolean = false) {
        val proc = process
        process = null
        if (proc != null) {
            runCatching {
                proc.destroy()
                if (!proc.waitFor(350, TimeUnit.MILLISECONDS)) {
                    proc.destroyForcibly()
                    proc.waitFor(200, TimeUnit.MILLISECONDS)
                }
            }
            // Ждём фактического освобождения локального порта 10809, чтобы быстрый перезапуск не ловил EADDRINUSE
            for (attempt in 0 until 6) {
                if (!probePortStatic(ByeDpiSettings.LISTEN_HOST, ByeDpiSettings.LISTEN_PORT)) {
                    break
                }
                runCatching { Thread.sleep(50) }
            }
            if (!silent) {
                CoreState.appendLog("INFO", "ByeDPI", "Локальный SOCKS5 127.0.0.1:10809 остановлен")
            }
        }
        logThread?.interrupt()
        logThread = null
        CoreState.setByeDpiState(false, "Остановлен")
    }

    companion object {
        fun probePortStatic(host: String, port: Int): Boolean {
            return try {
                Socket().use { s ->
                    s.connect(InetSocketAddress(host, port), 120)
                    true
                }
            } catch (_: Throwable) {
                false
            }
        }

        fun sanitizeArgsStatic(tokens: List<String>, activeSni: String = ByeDpiSettings.DEFAULT_FAKE_SNI): List<String> {
            val cleanSni = activeSni.trim().ifEmpty { ByeDpiSettings.DEFAULT_FAKE_SNI }
            val out = mutableListOf<String>()
            var i = 0
            if (tokens.isNotEmpty() && (tokens[0] == "ciadpi" || tokens[0] == "./ciadpi" || tokens[0].endsWith("libciadpi.so"))) {
                i = 1
            }
            while (i < tokens.size) {
                val t = tokens[i]
                // Не даём переопределить локальный адрес/порт из аргументов
                if (t == "-i" || t == "--ip" || t == "-p" || t == "--port") {
                    i += 2
                    continue
                }
                if (t.startsWith("--ip=") || t.startsWith("--port=")) {
                    i += 1
                    continue
                }
                val cleanedToken = if (t == "{sni}" || t == "\"{sni}\"") {
                    cleanSni
                } else {
                    t.replace("{sni}", cleanSni)
                }
                out.add(cleanedToken)
                i += 1
            }
            return out
        }

        fun splitShellArgsStatic(raw: String): List<String> {
            val tokens = mutableListOf<String>()
            val cur = StringBuilder()
            var quote: Char? = null
            for (ch in raw.trim()) {
                when {
                    quote != null -> {
                        if (ch == quote) quote = null else cur.append(ch)
                    }
                    ch == '"' || ch == '\'' -> quote = ch
                    ch.isWhitespace() -> {
                        if (cur.isNotEmpty()) {
                            tokens.add(cur.toString())
                            cur.setLength(0)
                        }
                    }
                    else -> cur.append(ch)
                }
            }
            if (cur.isNotEmpty()) {
                tokens.add(cur.toString())
            }
            return tokens
        }
    }
}
