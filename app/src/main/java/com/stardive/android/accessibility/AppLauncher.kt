package com.stardive.android.accessibility

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import kotlinx.coroutines.delay

/**
 * Resolves spoken English/Hinglish app names (e.g. "File Manager", "Files", "My Files",
 * "Maps", "Calculator", "WhatsApp", "X") to installed Android packages using a cached
 * [PackageManager] index, OEM aliases, and token-overlap fuzzy matching.
 */
object AppLauncher {
    private val fileManagerPackages = listOf(
        "com.google.android.apps.nbu.files",
        "com.sec.android.app.myfiles",
        "com.mi.android.globalFileexplorer",
        "com.android.fileexplorer",
        "com.coloros.filemanager",
        "com.oneplus.filemanager",
        "com.vivo.filemanager",
        "com.android.documentsui",
        "com.alphainventor.filemanager",
        "com.cxinventor.file.explorer",
        "ru.zdevs.zarchiver",
    )

    private val aliases = mapOf(
        "x" to listOf("com.twitter.android"),
        "twitter" to listOf("com.twitter.android"),
        "chrome" to listOf("com.android.chrome"),
        "browser" to listOf("com.android.chrome", "org.mozilla.firefox", "com.sec.android.app.sbrowser", "com.brave.browser"),
        "brave" to listOf("com.brave.browser"),
        "firefox" to listOf("org.mozilla.firefox"),
        "edge" to listOf("com.microsoft.emmx"),
        "maps" to listOf("com.google.android.apps.maps"),
        "google maps" to listOf("com.google.android.apps.maps"),
        "youtube" to listOf("com.google.android.youtube"),
        "yt" to listOf("com.google.android.youtube"),
        "gmail" to listOf("com.google.android.gm"),
        "mail" to listOf("com.google.android.gm"),
        "email" to listOf("com.google.android.gm"),
        "whatsapp" to listOf("com.whatsapp", "com.whatsapp.w4b"),
        "instagram" to listOf("com.instagram.android"),
        "insta" to listOf("com.instagram.android"),
        "facebook" to listOf("com.facebook.katana", "com.facebook.lite"),
        "fb" to listOf("com.facebook.katana", "com.facebook.lite"),
        "snapchat" to listOf("com.snapchat.android"),
        "linkedin" to listOf("com.linkedin.android"),
        "reddit" to listOf("com.reddit.frontpage"),
        "calculator" to listOf("com.google.android.calculator", "com.android.calculator2", "com.sec.android.app.popupcalculator", "com.miui.calculator"),
        "calc" to listOf("com.google.android.calculator", "com.android.calculator2", "com.sec.android.app.popupcalculator"),
        "clock" to listOf("com.google.android.deskclock", "com.android.deskclock", "com.sec.android.app.clockpackage", "com.android.deskclock"),
        "alarm" to listOf("com.google.android.deskclock", "com.android.deskclock", "com.sec.android.app.clockpackage"),
        "calendar" to listOf("com.google.android.calendar", "com.android.calendar", "com.samsung.android.calendar"),
        "camera" to listOf("com.google.android.GoogleCamera", "com.android.camera", "com.sec.android.app.camera", "com.oneplus.camera"),
        "photos" to listOf("com.google.android.apps.photos", "com.sec.android.gallery3d", "com.miui.gallery"),
        "gallery" to listOf("com.google.android.apps.photos", "com.sec.android.gallery3d", "com.miui.gallery", "com.coloros.gallery3d"),
        "file manager" to fileManagerPackages,
        "files" to fileManagerPackages,
        "my files" to fileManagerPackages,
        "file explorer" to fileManagerPackages,
        "file" to fileManagerPackages,
        "documents" to fileManagerPackages,
        "downloads" to fileManagerPackages,
        "zarchiver" to listOf("ru.zdevs.zarchiver"),
        "settings" to listOf("com.android.settings"),
        "messages" to listOf("com.google.android.apps.messaging", "com.android.mms", "com.samsung.android.messaging"),
        "sms" to listOf("com.google.android.apps.messaging", "com.android.mms"),
        "phone" to listOf("com.google.android.dialer", "com.android.dialer", "com.samsung.android.dialer"),
        "dialer" to listOf("com.google.android.dialer", "com.android.dialer"),
        "contacts" to listOf("com.google.android.contacts", "com.android.contacts", "com.samsung.android.app.contacts"),
        "spotify" to listOf("com.spotify.music"),
        "music" to listOf("com.spotify.music", "com.google.android.apps.youtube.music", "com.sec.android.app.music"),
        "translate" to listOf("com.google.android.apps.translate"),
        "google translate" to listOf("com.google.android.apps.translate"),
        "chatgpt" to listOf("com.openai.chatgpt"),
        "gemini" to listOf("com.google.android.apps.bard"),
        "notes" to listOf("com.google.android.keep", "com.samsung.android.app.notes", "com.miui.notes"),
        "keep" to listOf("com.google.android.keep"),
        "play store" to listOf("com.android.vending"),
        "telegram" to listOf("org.telegram.messenger"),
        "recorder" to listOf("com.google.android.apps.recorder", "com.sec.android.app.voicenote", "com.android.soundrecorder"),
        "paytm" to listOf("net.one97.paytm"),
        "gpay" to listOf("com.google.android.apps.nbu.paisa.user"),
        "google pay" to listOf("com.google.android.apps.nbu.paisa.user"),
        "phonepe" to listOf("com.phonepe.app"),
        "bhim" to listOf("in.org.npci.upiapp"),
        "cred" to listOf("com.dreamplug.androidapp"),
        "swiggy" to listOf("in.swiggy.android"),
        "zomato" to listOf("com.application.zomato"),
        "blinkit" to listOf("com.grofers.customerapp"),
        "zepto" to listOf("com.zeptoconsumerapp"),
        "amazon" to listOf("in.amazon.mShop.android.shopping", "com.amazon.mShop.android.shopping"),
        "flipkart" to listOf("com.flipkart.android"),
        "meesho" to listOf("com.meesho.supply"),
        "myntra" to listOf("com.myntra.android"),
        "uber" to listOf("com.ubercab"),
        "ola" to listOf("com.olacabs.customer"),
        "rapido" to listOf("com.rapido.passenger"),
        "netflix" to listOf("com.netflix.mediaclient"),
        "prime video" to listOf("com.amazon.avod.thirdpartyclient"),
        "hotstar" to listOf("in.startv.hotstar"),
        "truecaller" to listOf("com.truecaller"),
    )

    private data class AppEntry(
        val packageName: String,
        val label: String,
        val lowerLabel: String,
        val tokens: Set<String>,
    )

    @Volatile
    private var cachedApps: List<AppEntry> = emptyList()

    @Volatile
    private var cachedAtMs: Long = 0L
    private const val CACHE_TTL_MS = 120_000L

    fun prewarm(context: Context) {
        getApps(context, forceRefresh = true)
    }

    /** Returns a friendly label for a package name (e.g. "YouTube" instead of "com.google.android.youtube"). */
    fun friendlyAppName(packageName: String): String {
        if (packageName.isBlank()) return ""
        cachedApps.firstOrNull { it.packageName == packageName }?.let { return it.label }
        return packageName.substringAfterLast('.').replaceFirstChar { it.uppercase() }
    }

    private fun getApps(context: Context, forceRefresh: Boolean = false): List<AppEntry> {
        val now = System.currentTimeMillis()
        val existing = cachedApps
        if (!forceRefresh && existing.isNotEmpty() && now - cachedAtMs < CACHE_TTL_MS) {
            return existing
        }
        val pm = context.packageManager
        val mainIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val built = runCatching {
            pm.queryIntentActivities(mainIntent, PackageManager.MATCH_DEFAULT_ONLY).map { resolve ->
                val pkg = resolve.activityInfo.packageName
                val label = resolve.loadLabel(pm).toString().trim()
                val lower = label.lowercase()
                val tokens = (lower.split(Regex("[^\\p{L}\\p{N}]+")) + pkg.split('.'))
                    .filter { it.length >= 2 }
                    .toSet()
                AppEntry(pkg, label, lower, tokens)
            }
        }.getOrDefault(existing)
        cachedApps = built
        cachedAtMs = now
        return built
    }

    suspend fun launch(context: Context, appName: String): Result<String> {
        val pm = context.packageManager
        val normalized = appName.trim().lowercase()
        if (normalized.isEmpty()) return Result.failure(IllegalArgumentException("Empty app name"))

        // 1. Direct alias lookup (zero PM scan)
        aliases[normalized]?.forEach { pkg ->
            pm.getLaunchIntentForPackage(pkg)?.let { intent ->
                startIntent(context, intent)
                awaitForeground(pkg)
                return Result.success(pkg)
            }
        }

        // 2. Cached launcher app index with exact + prefix + substring + token overlap scoring
        val apps = getApps(context)
        val queryTokens = normalized.split(Regex("[^\\p{L}\\p{N}]+")).filter { it.length >= 2 }
        val match = apps.firstOrNull { it.lowerLabel == normalized }
            ?: apps.firstOrNull { it.packageName.equals(normalized, ignoreCase = true) }
            ?: apps.firstOrNull { it.lowerLabel.startsWith(normalized) }
            ?: apps.firstOrNull { it.lowerLabel.contains(normalized) }
            ?: apps.firstOrNull { normalized.contains(it.lowerLabel) && it.lowerLabel.length >= 3 }
            ?: findBestFuzzyMatch(apps, queryTokens)

        if (match == null) {
            return Result.failure(IllegalStateException("App \"$appName\" not found on this phone."))
        }

        val launchIntent = pm.getLaunchIntentForPackage(match.packageName)
            ?: return Result.failure(IllegalStateException("Cannot launch ${match.label}."))
        startIntent(context, launchIntent)
        awaitForeground(match.packageName)
        return Result.success(match.packageName)
    }

    private fun findBestFuzzyMatch(apps: List<AppEntry>, queryTokens: List<String>): AppEntry? {
        if (queryTokens.isEmpty()) return null
        return apps
            .mapNotNull { entry ->
                val score = scoreTokens(entry.lowerLabel, entry.tokens, queryTokens)
                if (score >= 2) Pair(entry, score) else null
            }
            .maxByOrNull { it.second }
            ?.first
    }

    internal fun scoreTokens(lowerLabel: String, entryTokens: Set<String>, queryTokens: List<String>): Int {
        var score = 0
        for (qt in queryTokens) {
            when {
                qt in entryTokens -> score += 3
                entryTokens.any { it.startsWith(qt) || (qt.length >= 4 && qt.startsWith(it)) } -> score += 2
                lowerLabel.contains(qt) && qt.length >= 3 -> score += 1
            }
        }
        return score
    }

    private suspend fun awaitForeground(targetPkg: String) {
        val deadline = System.currentTimeMillis() + 500L
        while (System.currentTimeMillis() < deadline) {
            val current = StardiveAccessibilityService.instance.value?.lastForegroundPackage
            if (current == targetPkg) {
                delay(60L)
                return
            }
            delay(40L)
        }
    }

    private fun startIntent(context: Context, intent: Intent) {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        context.startActivity(intent)
    }
}
