package com.stardive.android.accessibility

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.provider.AlarmClock
import android.provider.Settings
import android.view.KeyEvent
import java.net.URLEncoder
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Direct native Android system controls (<20ms, zero LLM, never opens full Settings app!).
 * Handles volume, brightness (or Quick Settings fallback), flashlight/torch, media keys,
 * alarms, timers, safe dialer (ACTION_DIAL), direct domains/URLs, compound app search,
 * RAM diagnostics, and Android Settings Panels.
 */
object SystemActions {

    fun setVolume(context: Context, mode: String): Result<String> = runCatching {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val stream = AudioManager.STREAM_MUSIC
        val max = am.getStreamMaxVolume(stream).coerceAtLeast(1)
        val current = am.getStreamVolume(stream)
        val clean = mode.trim().lowercase().removeSuffix("%")

        when (clean) {
            "up", "increase", "+" -> {
                val step = (max * 0.14f).roundToInt().coerceAtLeast(1)
                val target = (current + step).coerceAtMost(max)
                am.setStreamVolume(stream, target, AudioManager.FLAG_SHOW_UI)
                "Volume ${percentOf(target, max)}%"
            }
            "down", "decrease", "-" -> {
                val step = (max * 0.14f).roundToInt().coerceAtLeast(1)
                val target = (current - step).coerceAtLeast(0)
                am.setStreamVolume(stream, target, AudioManager.FLAG_SHOW_UI)
                "Volume ${percentOf(target, max)}%"
            }
            "max", "full", "high" -> {
                am.setStreamVolume(stream, max, AudioManager.FLAG_SHOW_UI)
                "Volume 100%"
            }
            "mute", "silent", "zero", "off" -> {
                am.adjustStreamVolume(stream, AudioManager.ADJUST_MUTE, AudioManager.FLAG_SHOW_UI)
                "Volume muted"
            }
            "unmute", "on" -> {
                am.adjustStreamVolume(stream, AudioManager.ADJUST_UNMUTE, AudioManager.FLAG_SHOW_UI)
                val after = am.getStreamVolume(stream)
                if (after == 0) {
                    val safe = (max * 0.35f).roundToInt().coerceAtLeast(1)
                    am.setStreamVolume(stream, safe, AudioManager.FLAG_SHOW_UI)
                    "Volume ${percentOf(safe, max)}%"
                } else {
                    "Volume unmuted"
                }
            }
            else -> {
                val pct = clean.toIntOrNull()
                    ?: error("Unsupported volume mode: $mode")
                val clamped = pct.coerceIn(0, 100)
                val target = (max * clamped / 100.0).roundToInt().coerceIn(0, max)
                am.setStreamVolume(stream, target, AudioManager.FLAG_SHOW_UI)
                "Volume $clamped%"
            }
        }
    }

    fun setBrightness(context: Context, mode: String, service: StardiveAccessibilityService?): Result<String> = runCatching {
        if (!Settings.System.canWrite(context)) {
            if (service?.openQuickSettings() == true) {
                return@runCatching "Opened Quick Settings for brightness"
            }
            val intent = Intent(Settings.ACTION_DISPLAY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            return@runCatching "Opened Display settings"
        }

        val resolver = context.contentResolver
        val current = runCatching {
            Settings.System.getInt(resolver, Settings.System.SCREEN_BRIGHTNESS)
        }.getOrDefault(128)
        val clean = mode.trim().lowercase().removeSuffix("%")

        runCatching {
            Settings.System.putInt(
                resolver,
                Settings.System.SCREEN_BRIGHTNESS_MODE,
                Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL,
            )
        }

        val target = when (clean) {
            "up", "increase", "+" -> (current + 45).coerceAtMost(255)
            "down", "decrease", "-" -> (current - 45).coerceAtLeast(10)
            "max", "full", "high" -> 255
            "low", "min", "dim" -> 20
            else -> {
                val pct = clean.toIntOrNull() ?: error("Unsupported brightness mode: $mode")
                (pct.coerceIn(5, 100) * 255 / 100.0).roundToInt().coerceIn(10, 255)
            }
        }
        Settings.System.putInt(resolver, Settings.System.SCREEN_BRIGHTNESS, target)
        "Brightness ${percentOf(target, 255)}%"
    }

    fun setTorch(context: Context, enabled: Boolean): Result<String> = runCatching {
        val cm = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        val cameraId = cm.cameraIdList.firstOrNull { id ->
            val chars = cm.getCameraCharacteristics(id)
            chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true &&
                chars.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
        } ?: cm.cameraIdList.firstOrNull { id ->
            cm.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        } ?: error("No flashlight available on this device")

        cm.setTorchMode(cameraId, enabled)
        if (enabled) "Flashlight on" else "Flashlight off"
    }

    fun dispatchMedia(context: Context, command: String): Result<String> = runCatching {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val keyCode = when (command.trim().lowercase()) {
            "play" -> KeyEvent.KEYCODE_MEDIA_PLAY
            "pause" -> KeyEvent.KEYCODE_MEDIA_PAUSE
            "toggle", "play_pause" -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
            "next", "skip" -> KeyEvent.KEYCODE_MEDIA_NEXT
            "prev", "previous" -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
            else -> error("Unsupported media command: $command")
        }
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
        "Media: ${command.lowercase()}"
    }

    fun setAlarm(context: Context, hour: Int, minute: Int, label: String = "Stardive"): Result<String> = runCatching {
        val h = hour.coerceIn(0, 23)
        val m = minute.coerceIn(0, 59)
        val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
            putExtra(AlarmClock.EXTRA_HOUR, h)
            putExtra(AlarmClock.EXTRA_MINUTES, m)
            putExtra(AlarmClock.EXTRA_MESSAGE, label.ifBlank { "Stardive Alarm" })
            putExtra(AlarmClock.EXTRA_SKIP_UI, true)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        String.format(Locale.US, "Alarm %02d:%02d", h, m)
    }

    fun setTimer(context: Context, seconds: Int, label: String = "Stardive Timer"): Result<String> = runCatching {
        val secs = seconds.coerceAtLeast(1)
        val intent = Intent(AlarmClock.ACTION_SET_TIMER).apply {
            putExtra(AlarmClock.EXTRA_LENGTH, secs)
            putExtra(AlarmClock.EXTRA_MESSAGE, label.ifBlank { "Stardive Timer" })
            putExtra(AlarmClock.EXTRA_SKIP_UI, true)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        if (secs >= 60 && secs % 60 == 0) "Timer ${secs / 60}m" else "Timer ${secs}s"
    }

    /** Safe dialer: opens phone dialer pre-filled (ACTION_DIAL), never auto-places a call. */
    fun dialNumber(context: Context, number: String): Result<String> = runCatching {
        val cleaned = number.filter { it.isDigit() || it == '+' }
        if (cleaned.length < 3) error("Invalid phone number")
        val intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:$cleaned")).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        "Dial $cleaned"
    }

    fun openUrl(context: Context, rawUrl: String): Result<String> = runCatching {
        val trimmed = rawUrl.trim()
        val fullUrl = if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
            trimmed
        } else {
            "https://$trimmed"
        }
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(fullUrl)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        "Opened $trimmed"
    }

    /**
     * Compound search collapse: opens YouTube, Maps, Play Store, Google, Spotify, Amazon, etc.
     * directly with the search query in a single step (zero extra LLM round-trips).
     */
    fun openSearch(context: Context, app: String, query: String): Result<String> = runCatching {
        val q = URLEncoder.encode(query.trim(), "UTF-8")
        val appKey = app.trim().lowercase()
        val uri = when (appKey) {
            "youtube", "yt" -> "https://www.youtube.com/results?search_query=$q"
            "maps", "google maps" -> "geo:0,0?q=$q"
            "play store", "playstore" -> "market://search?q=$q"
            "spotify" -> "https://open.spotify.com/search/$q"
            "amazon" -> "https://www.amazon.in/s?k=$q"
            "flipkart" -> "https://www.flipkart.com/search?q=$q"
            else -> "https://www.google.com/search?q=$q"
        }
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(uri)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            when (appKey) {
                "youtube", "yt" -> setPackage("com.google.android.youtube")
                "maps", "google maps" -> setPackage("com.google.android.apps.maps")
                "play store", "playstore" -> setPackage("com.android.vending")
                "spotify" -> setPackage("com.spotify.music")
            }
        }
        val pm = context.packageManager
        if (intent.resolveActivity(pm) != null) {
            context.startActivity(intent)
        } else {
            // Fallback to browser / generic handler if native package isn't installed
            val fallbackUrl = when (appKey) {
                "maps", "google maps" -> "https://www.google.com/maps/search/$q"
                "play store", "playstore" -> "https://play.google.com/store/search?q=$q"
                else -> uri
            }
            context.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse(fallbackUrl)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
        "Search $app: $query"
    }

    fun ramStatus(context: Context): String {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val info = ActivityManager.MemoryInfo()
        am.getMemoryInfo(info)
        val availMb = info.availMem / (1024L * 1024L)
        val totalMb = info.totalMem / (1024L * 1024L)
        return "RAM free: ${availMb} MB / ${totalMb} MB"
    }

    fun openPanel(context: Context, panel: String, service: StardiveAccessibilityService?): Result<String> = runCatching {
        val clean = panel.trim().lowercase()
        val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            when (clean) {
                "wifi", "wi-fi" -> Intent(Settings.Panel.ACTION_WIFI)
                "internet", "data", "mobile_data", "mobile data" -> Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY)
                "volume", "sound", "audio" -> Intent(Settings.Panel.ACTION_VOLUME)
                "nfc" -> Intent(Settings.Panel.ACTION_NFC)
                "bluetooth", "bt" -> Intent(Settings.ACTION_BLUETOOTH_SETTINGS)
                "airplane", "flight" -> Intent(Settings.ACTION_AIRPLANE_MODE_SETTINGS)
                "hotspot" -> {
                    if (service?.openQuickSettings() == true) return@runCatching "Quick Settings opened"
                    Intent(Settings.ACTION_WIRELESS_SETTINGS)
                }
                else -> {
                    if (service?.openQuickSettings() == true) return@runCatching "Quick Settings opened"
                    Intent(Settings.ACTION_SETTINGS)
                }
            }
        } else {
            when (clean) {
                "wifi", "wi-fi", "internet" -> Intent(Settings.ACTION_WIFI_SETTINGS)
                "bluetooth", "bt" -> Intent(Settings.ACTION_BLUETOOTH_SETTINGS)
                "volume", "sound", "audio" -> Intent(Settings.ACTION_SOUND_SETTINGS)
                else -> Intent(Settings.ACTION_SETTINGS)
            }
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        "Opened $clean panel"
    }

    private fun percentOf(value: Int, max: Int): Int =
        if (max <= 0) 0 else ((value * 100.0) / max).roundToInt().coerceIn(0, 100)
}
