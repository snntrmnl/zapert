package app.zapert.core

import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.LocaleList
import java.util.Locale

/**
 * In-app language. Android 13+: the system per-app language (also in system settings; the system
 * recreates the activity). Android 10-12: every component wraps its own context with the chosen locale
 * (activity, tile; app-level strings go through [localized]), the activity is recreated by hand.
 * The process-wide default Locale is never touched.
 */
object AppLocale {
    val systemHandlesIt get() = Build.VERSION.SDK_INT >= 33

    fun apply(context: Context, language: AppLanguage) {
        if (Build.VERSION.SDK_INT >= 33) {
            context.getSystemService(LocaleManager::class.java).applicationLocales =
                if (language == AppLanguage.System) LocaleList.getEmptyLocaleList()
                else LocaleList.forLanguageTags(language.tag)
        }
    }

    /** For attachBaseContext on Android 10-12; returns [base] unchanged on 13+ or for System. */
    fun wrap(base: Context, language: AppLanguage): Context {
        if (systemHandlesIt || language == AppLanguage.System) return base
        val config = Configuration(base.resources.configuration)
        config.setLocales(LocaleList(Locale.forLanguageTag(language.tag)))
        return base.createConfigurationContext(config)
    }

    /** A context whose resources are in the app language, for strings built outside an activity. */
    fun localized(context: Context): Context = wrap(context, Prefs(context).language)

    /** What the app shows right now (on 13+ the user may change it in system settings). */
    fun current(context: Context): AppLanguage {
        val saved = Prefs(context).language
        if (Build.VERSION.SDK_INT < 33) return saved
        val tags = context.getSystemService(LocaleManager::class.java).applicationLocales.toLanguageTags()
        return if (tags.isEmpty()) AppLanguage.System else AppLanguage.of(tags.substringBefore(',').substringBefore('-'))
    }

    /**
     * Once on 13+: a language chosen on Android 12 (saved in prefs only) moves to LocaleManager,
     * unless the user already picked one in system settings.
     */
    fun migrate(context: Context) {
        if (Build.VERSION.SDK_INT < 33) return
        val prefs = Prefs(context)
        if (prefs.language == AppLanguage.System) return
        val lm = context.getSystemService(LocaleManager::class.java)
        if (lm.applicationLocales.isEmpty) apply(context, prefs.language)
    }
}
