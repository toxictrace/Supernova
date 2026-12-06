package com.supernova.launcher

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.os.LocaleList
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import java.util.Locale

// The app's language, separate from the phone's, for Android 12 and older.
object AppLanguage {
    class Language(val tag: String, val name: String)

    val LANGUAGES = listOf(
        Language("de", "Deutsch"),
        Language("en-US", "English"),
        Language("ru", "Русский")
    )

    fun current(): String? =
        AppCompatDelegate.getApplicationLocales().takeUnless { it.isEmpty }?.get(0)?.toLanguageTag()

    fun indexOf(tag: String?): Int {
        if (tag.isNullOrEmpty()) return -1
        val language = Locale.forLanguageTag(tag).language
        return LANGUAGES.indexOfFirst { it.tag.equals(tag, ignoreCase = true) }.takeIf { it >= 0 }
            ?: LANGUAGES.indexOfFirst { Locale.forLanguageTag(it.tag).language == language }
    }

    fun nameOf(tag: String): String {
        LANGUAGES.getOrNull(indexOf(tag))?.let { return it.name }
        val locale = Locale.forLanguageTag(tag)
        return locale.getDisplayName(locale).replaceFirstChar { it.titlecase(locale) }
    }

    val offered: Boolean get() = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU

    fun set(context: Context, tag: String?) {
        if (tag == current()) return
        val locales = tag?.let(LocaleListCompat::forLanguageTags) ?: LocaleListCompat.getEmptyLocaleList()
        (context.applicationContext as? SupernovaApp)?.useLanguage(locales.toLanguageTags())
        AppCompatDelegate.setApplicationLocales(locales)
    }

    fun install(app: SupernovaApp) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) return
        app.registerActivityLifecycleCallbacks(object : ActivityEvents() {
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {
                app.useLanguage(AppCompatDelegate.getApplicationLocales().toLanguageTags())
            }
        })
    }

    private open class ActivityEvents : Application.ActivityLifecycleCallbacks {
        override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
        override fun onActivityStarted(activity: Activity) = Unit
        override fun onActivityResumed(activity: Activity) = Unit
        override fun onActivityPaused(activity: Activity) = Unit
        override fun onActivityStopped(activity: Activity) = Unit
        override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
        override fun onActivityDestroyed(activity: Activity) = Unit
    }

    fun overrideFor(tags: String): Configuration = Configuration().apply {
        fontScale = 0f
        setLocales(LocaleList.forLanguageTags(tags))
    }
}
