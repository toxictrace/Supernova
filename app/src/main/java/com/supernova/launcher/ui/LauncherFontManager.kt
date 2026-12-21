package com.supernova.launcher.ui

import android.app.Activity
import android.app.Application
import android.graphics.Typeface
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import com.supernova.launcher.R
import com.supernova.launcher.data.LauncherPreferences
import com.supernova.launcher.data.Pref
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Collections
import java.util.WeakHashMap

/** Applies a selected typeface to launcher-owned TextViews. */
object LauncherFontManager : Application.ActivityLifecycleCallbacks {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val resumedActivities = Collections.newSetFromMap(WeakHashMap<Activity, Boolean>())
    private val appliedRoots = Collections.newSetFromMap(WeakHashMap<View, Boolean>())
    @Volatile private var typeface: Typeface? = null
    @Volatile private var installed = false

    fun install(application: Application, preferences: LauncherPreferences) {
        if (installed) return
        installed = true
        application.registerActivityLifecycleCallbacks(this)
        scope.launch {
            preferences.flow.map { it.customFontFile }.distinctUntilChanged().collectLatest { name ->
                val loaded = withContext(Dispatchers.IO) {
                    if (name.isBlank()) {
                        null
                    } else {
                        val file = File(application.filesDir, "fonts/$name")
                        if (!file.isFile) {
                            preferences.set(Pref.customFontFile, "")
                            null
                        } else {
                            runCatching { Typeface.createFromFile(file) }
                                .getOrElse {
                                    preferences.set(Pref.customFontFile, "")
                                    null
                                }
                        }
                    }
                }
                typeface = loaded
                val roots = synchronized(appliedRoots) { appliedRoots.toList() }
                roots.forEach(::applyTree)
                synchronized(resumedActivities) { resumedActivities.toList() }
                    .forEach { activity -> apply(activity.window.decorView) }
            }
        }
    }

    fun currentTypeface(): Typeface? = typeface

    fun apply(view: View) {
        synchronized(appliedRoots) { appliedRoots.add(view) }
        applyTree(view)
    }

    private fun applyTree(view: View) {
        val selected = typeface
        if (view is TextView && view.getTag(R.id.tag_skip_launcher_font) != true) {
            val original = view.getTag(R.id.tag_original_typeface) as? Typeface
            if (selected != null) {
                if (original == null) view.setTag(R.id.tag_original_typeface, view.typeface)
                val styled = original?.let { Typeface.create(selected, it.weight, it.isItalic) } ?: selected
                if (view.typeface != styled) view.typeface = styled
            } else if (original != null) {
                view.typeface = original
                view.setTag(R.id.tag_original_typeface, null)
            }
        }
        if (view is ViewGroup) {
            if (view.getTag(R.id.tag_font_hierarchy_listener) != true) {
                view.setTag(R.id.tag_font_hierarchy_listener, true)
                view.setTag(R.id.tag_font_child_views, (0 until view.childCount).map(view::getChildAt))
                view.addOnLayoutChangeListener { changed, _, _, _, _, _, _, _, _ ->
                    val group = changed as ViewGroup
                    @Suppress("UNCHECKED_CAST")
                    val previous = group.getTag(R.id.tag_font_child_views) as? List<View> ?: emptyList()
                    val current = (0 until group.childCount).map(group::getChildAt)
                    current.filter { child -> previous.none { it === child } }.forEach(::applyTree)
                    group.setTag(R.id.tag_font_child_views, current)
                }
            }
            for (index in 0 until view.childCount) applyTree(view.getChildAt(index))
        }
    }

    override fun onActivityResumed(activity: Activity) {
        synchronized(resumedActivities) { resumedActivities.add(activity) }
        val decor = activity.window.decorView
        decor.post {
            apply(decor)
            val observer = decor.viewTreeObserver
            if (observer.isAlive) {
                val listener = object : android.view.ViewTreeObserver.OnGlobalLayoutListener {
                    override fun onGlobalLayout() {
                        if (decor.viewTreeObserver.isAlive) decor.viewTreeObserver.removeOnGlobalLayoutListener(this)
                        apply(decor)
                    }
                }
                observer.addOnGlobalLayoutListener(listener)
            }
        }
    }

    override fun onActivityPaused(activity: Activity) {
        synchronized(resumedActivities) { resumedActivities.remove(activity) }
    }

    override fun onActivityCreated(activity: Activity, state: Bundle?) = Unit
    override fun onActivityStarted(activity: Activity) = Unit
    override fun onActivityStopped(activity: Activity) = Unit
    override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) = Unit
    override fun onActivityDestroyed(activity: Activity) {
        synchronized(resumedActivities) { resumedActivities.remove(activity) }
    }
}