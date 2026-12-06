package com.supernova.launcher.data

import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.supernova.launcher.PerformanceLogger
import com.supernova.launcher.runLogged
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

// One queued render serves every visible holder waiting for the same icon.
private data class IconRenderKey(
    val userSerial: Long,
    val packageName: String,
    val className: String,
    val edit: AppOverride?,
    val large: Boolean
)

// Renders icons away from the main thread and records queue and render timings in performance builds.
object IconThread {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val queued = AtomicInteger()
    private val pendingLock = Any()
    private val pending = mutableMapOf<IconRenderKey, MutableList<(Drawable?) -> Unit>>()
    private val executor = Executors.newSingleThreadExecutor { task ->
        Thread(task, "icon-render").apply { isDaemon = true }
    }

    fun renderAll(catalog: AppCatalog, icons: List<Pair<LaunchableApp, AppOverride?>>, onReady: () -> Unit) =
        renderAll(icons.map { (app, edit) -> { catalog.iconFor(app, edit) } }, onReady)

    fun renderAll(renders: List<() -> Drawable?>, onReady: () -> Unit) {
        if (renders.isEmpty()) return
        val queuedAt = SystemClock.elapsedRealtimeNanos()
        val queueSize = queued.incrementAndGet()
        executor.execute {
            val startedAt = SystemClock.elapsedRealtimeNanos()
            val queueWait = startedAt - queuedAt
            var rendered = 0
            try {
                rendered = renders.count { render -> runLogged("render icon") { render() }.getOrNull() != null }
            } finally {
                queued.decrementAndGet()
            }
            PerformanceLogger.recordDuration(
                "icons.batch", SystemClock.elapsedRealtimeNanos() - startedAt,
                "requested=${renders.size}; rendered=$rendered; queue_wait_ms=${queueWait / 1_000_000.0}; queue_depth=$queueSize"
            )
            if (rendered > 0) mainHandler.post(onReady)
        }
    }

    fun render(catalog: AppCatalog, app: LaunchableApp, onReady: (Drawable?) -> Unit) =
        render(catalog, app, null, large = false, onReady)

    fun render(
        catalog: AppCatalog,
        app: LaunchableApp,
        itemEdit: AppOverride?,
        large: Boolean,
        onReady: (Drawable?) -> Unit
    ) {
        val key = IconRenderKey(app.userSerial, app.packageName, app.className, itemEdit, large)
        val shouldQueue = synchronized(pendingLock) {
            val callbacks = pending[key]
            if (callbacks != null) {
                callbacks += onReady
                false
            } else {
                pending[key] = mutableListOf(onReady)
                true
            }
        }
        if (!shouldQueue) return

        val queuedAt = SystemClock.elapsedRealtimeNanos()
        val queueSize = queued.incrementAndGet()
        executor.execute {
            val startedAt = SystemClock.elapsedRealtimeNanos()
            val queueWait = startedAt - queuedAt
            val icon = try {
                runLogged("render icon") { catalog.iconFor(app, itemEdit, large) }.getOrNull()
            } finally {
                queued.decrementAndGet()
            }
            PerformanceLogger.recordDuration(
                "icons.single", SystemClock.elapsedRealtimeNanos() - startedAt,
                "queue_wait_ms=${queueWait / 1_000_000.0}; queue_depth=$queueSize; success=${icon != null}"
            )
            val callbacks = synchronized(pendingLock) { pending.remove(key).orEmpty() }
            mainHandler.post { callbacks.forEach { callback -> callback(icon) } }
        }
    }
}
