package app.zapert.core

import android.content.Context
import androidx.core.content.edit

enum class ThemeMode { System, Dark, Light }

/** "system" follows the phone; otherwise a BCP-47 tag of a bundled translation. */
enum class AppLanguage(val tag: String) {
    System("system"), Russian("ru"), English("en");

    companion object {
        fun of(tag: String?) = entries.firstOrNull { it.tag == tag } ?: System
    }
}

class Prefs(context: Context) {
    private val sp = context.applicationContext.getSharedPreferences("zapret", Context.MODE_PRIVATE)

    var strategyId: String
        get() = sp.getString("strategy", DEFAULT_STRATEGY) ?: DEFAULT_STRATEGY
        set(v) = sp.edit { putString("strategy", v) }

    /**
     * Flowseal's "YouTube WS" profile (wssize on googlevideo). Off by default: on the phone it needs
     * every outgoing HTTPS packet to go through nfqws2 (more CPU and battery); turn it on only if
     * YouTube does not load at all without it.
     */
    var youtubeWs: Boolean
        get() = sp.getBoolean("youtube_ws", false)
        set(v) = sp.edit { putBoolean("youtube_ws", v) }

    /** Start on boot if it was running before. */
    var autostart: Boolean
        get() = sp.getBoolean("autostart", true)
        set(v) = sp.edit { putBoolean("autostart", v) }

    /** "zapert is on" notification with a Stop button while it runs. */
    var notification: Boolean
        get() = sp.getBoolean("notification", true)
        set(v) = sp.edit { putBoolean("notification", v) }

    /** The notification permission was asked once (Android 13+): after that, only from settings. */
    var notificationAsked: Boolean
        get() = sp.getBoolean("notification_asked", false)
        set(v) = sp.edit { putBoolean("notification_asked", v) }

    /** Last state the user asked for (used by autostart). */
    var wantRunning: Boolean
        get() = sp.getBoolean("want_running", false)
        set(v) = sp.edit { putBoolean("want_running", v) }

    /** Strategies the user marked as working on their network. */
    var workingStrategies: Set<String>
        get() = sp.getStringSet("working", emptySet()).orEmpty().toSet()
        set(v) = sp.edit { putStringSet("working", v) }

    var theme: ThemeMode
        get() = runCatching { ThemeMode.valueOf(sp.getString("theme", null) ?: "") }.getOrDefault(ThemeMode.System)
        set(v) = sp.edit { putString("theme", v.name) }

    /** Material You colors from the wallpaper (Android 12+). Off by default: the app's own palette. */
    var dynamicColor: Boolean
        get() = sp.getBoolean("dynamic_color", false)
        set(v) = sp.edit { putBoolean("dynamic_color", v) }

    var language: AppLanguage
        get() = AppLanguage.of(sp.getString("language", null))
        set(v) = sp.edit { putString("language", v.tag) }

    companion object {
        /** Flowseal's base strategy. Which one works depends on the operator, so no other default is assumed. */
        const val DEFAULT_STRATEGY = "general"
    }
}
