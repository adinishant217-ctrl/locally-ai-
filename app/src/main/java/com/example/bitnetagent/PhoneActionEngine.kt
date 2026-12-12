package com.example.bitnetagent

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.provider.Settings
import android.provider.AlarmClock
import android.content.pm.PackageManager
import java.util.Locale

/**
 * Small, deterministic Android API tool set. It intentionally does not use shell commands.
 * Protected operations open the relevant Android settings page instead of bypassing consent.
 */
object PhoneActionEngine {
    fun execute(context: Context, rawText: String): String? {
        val text = rawText.trim().lowercase(Locale.ROOT)
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val accessibility = AssistantAccessibilityService.instance

        when {
            contains(text, "go back", "press back", "back karo") ->
                return if (accessibility?.globalAction("back") == true) "Went back."
                else "Enable the assistant Accessibility service to use Back."
            contains(text, "go home", "press home", "home screen kholo") ->
                return if (accessibility?.globalAction("home") == true) "Went to the home screen."
                else "Enable the assistant Accessibility service to use Home."
            contains(text, "open recent apps", "show recent apps", "recent apps kholo") ->
                return if (accessibility?.globalAction("recents") == true) "Opened recent apps."
                else "Enable the assistant Accessibility service to open Recents."
            contains(text, "open notifications", "show notifications", "notification kholo") ->
                return if (accessibility?.globalAction("notifications") == true) "Opened notifications."
                else "Enable the assistant Accessibility service to open notifications."
            contains(text, "open quick settings", "show quick settings", "quick settings kholo") ->
                return if (accessibility?.globalAction("quick_settings") == true) "Opened Quick Settings."
                else "Enable the assistant Accessibility service to open Quick Settings."
        }

        val clickTarget = Regex("^(?:tap|click|press)\\s+(.+)$").find(text)?.groupValues?.get(1)
        if (!clickTarget.isNullOrBlank()) {
            return if (accessibility?.clickVisibleText(clickTarget) == true) {
                "Tapped the visible control labelled '$clickTarget'."
            } else {
                "I couldn't find a visible clickable control named '$clickTarget'. Check Accessibility permission and ensure the target is visible."
            }
        }
        if (contains(text, "scroll down", "page down", "neeche scroll karo")) {
            return if (accessibility?.scroll(down = true) == true) "Scrolled down."
            else "No scrollable screen was available. Check Accessibility permission."
        }
        if (contains(text, "scroll up", "page up", "upar scroll karo")) {
            return if (accessibility?.scroll(down = false) == true) "Scrolled up."
            else "No scrollable screen was available. Check Accessibility permission."
        }

        if (contains(text, "volume up", "increase volume", "volume badha", "awaz badha")) {
            audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI)
            return "Media volume increased."
        }
        if (contains(text, "volume down", "decrease volume", "volume kam", "awaz kam")) {
            audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI)
            return "Media volume decreased."
        }
        if (contains(text, "open settings", "phone settings", "settings kholo")) {
            context.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return "Opened Android Settings."
        }
        if (contains(text, "wifi settings", "internet settings", "wifi kholo", "internet kholo")) {
            val panel = Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY)
            if (panel.resolveActivity(context.packageManager) != null) {
                context.startActivity(panel.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } else {
                context.startActivity(Intent(Settings.ACTION_WIFI_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            return "Opened the Internet panel. Android requires you to confirm Wi-Fi changes there."
        }
        if (contains(text, "bluetooth settings", "bluetooth kholo")) {
            val panel = Intent(Settings.Panel.ACTION_BLUETOOTH)
            if (panel.resolveActivity(context.packageManager) != null) {
                context.startActivity(panel.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } else {
                context.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            return "Opened the Bluetooth panel. Confirm the change in Android."
        }
        if (contains(text, "battery saver", "power saving mode", "battery saving")) {
            context.startActivity(
                Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            return "Opened Battery Saver settings. Android controls the final toggle."
        }
        if (contains(text, "display settings", "brightness settings")) {
            context.startActivity(
                Intent(Settings.ACTION_DISPLAY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            return "Opened Display settings."
        }

        val openApp = Regex("^(?:open|launch|kholo)\\s+(.+)$").find(text)?.groupValues?.get(1)
        if (!openApp.isNullOrBlank()) {
            return launchApp(context, openApp)
        }

        val alarm = Regex("(?:alarm|wake me|remind me)\\s+(?:at\\s+)?(\\d{1,2})(?::(\\d{2}))?\\s*(am|pm)?")
            .find(text)
        if (alarm != null) {
            val hourRaw = alarm.groupValues[1].toIntOrNull() ?: return null
            val minute = alarm.groupValues[2].ifBlank { "0" }.toIntOrNull() ?: 0
            if (hourRaw !in 1..12 || minute !in 0..59) return null
            val suffix = alarm.groupValues[3]
            val hour = when (suffix) {
                "am" -> if (hourRaw == 12) 0 else hourRaw
                "pm" -> if (hourRaw == 12) 12 else hourRaw + 12
                else -> hourRaw
            }
            context.startActivity(
                Intent(AlarmClock.ACTION_SET_ALARM)
                    .putExtra(AlarmClock.EXTRA_HOUR, hour)
                    .putExtra(AlarmClock.EXTRA_MINUTES, minute)
                    .putExtra(AlarmClock.EXTRA_MESSAGE, "Assistant alarm")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            return "Opened the alarm confirmation screen for %02d:%02d.".format(hour, minute)
        }

        return null
    }

    private fun launchApp(context: Context, requestedName: String): String {
        val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val candidates = context.packageManager.queryIntentActivities(
            launcherIntent,
            PackageManager.MATCH_DEFAULT_ONLY,
        )
        val match = candidates.firstOrNull {
            it.loadLabel(context.packageManager).toString().equals(requestedName, ignoreCase = true)
        } ?: candidates.firstOrNull {
            it.loadLabel(context.packageManager).toString().contains(requestedName, ignoreCase = true)
        } ?: return "I couldn't find an installed app named '$requestedName'."

        val packageName = match.activityInfo.packageName
        val launch = context.packageManager.getLaunchIntentForPackage(packageName)
            ?: return "Android did not provide a launch action for that app."
        context.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        return "Opened ${match.loadLabel(context.packageManager)}."
    }

    private fun contains(value: String, vararg phrases: String): Boolean =
        phrases.any(value::contains)
}
