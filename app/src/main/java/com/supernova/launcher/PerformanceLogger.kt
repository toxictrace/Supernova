package com.supernova.launcher

import android.content.Context
import android.os.Build
import android.os.Debug
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.view.FrameMetrics
import android.view.Window
import java.io.OutputStream
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.ceil

/** In-memory performance recorder. File I/O happens only when the tester exports the report. */
object PerformanceLogger {
    private const val MAX_EVENTS = 20_000
    private const val MAX_FRAMES = 60_000
    private val enabled get() = BuildConfig.PERFORMANCE_DIAGNOSTICS

    private data class Event(val elapsedNs: Long, val name: String, val detail: String)
    private data class Frame(
        val total: Long, val input: Long, val layout: Long, val draw: Long,
        val sync: Long, val commands: Long, val swap: Long, val unknown: Long, val deadline: Long
    )

    private val lock = Any()
    private val events = ArrayDeque<Event>()
    private val frames = ArrayList<Frame>()
    private var sessionStartNs = 0L
    private var wallStart = Instant.EPOCH
    private var droppedFrameReports = 0L
    private var attachedWindow: Window? = null
    private var frameThread: HandlerThread? = null
    private var frameListener: Window.OnFrameMetricsAvailableListener? = null
    private var appVersion = "unknown"

    fun start(context: Context) {
        if (!enabled) return
        synchronized(lock) {
            if (sessionStartNs != 0L) return
            sessionStartNs = SystemClock.elapsedRealtimeNanos()
            wallStart = Instant.now()
            appVersion = BuildConfig.VERSION_NAME
            addLocked("process.start", "pid=${Process.myPid()}")
        }
    }

    fun mark(name: String, detail: String = "") {
        if (!enabled) return
        synchronized(lock) {
            ensureStartedLocked()
            addLocked(name, withThread(detail))
        }
    }

    fun <T> measure(name: String, block: () -> T): T {
        if (!enabled) return block()
        val started = SystemClock.elapsedRealtimeNanos()
        try {
            return block()
        } finally {
            recordDuration(name, SystemClock.elapsedRealtimeNanos() - started)
        }
    }

    fun recordDuration(name: String, durationNs: Long, detail: String = "") {
        if (!enabled) return
        synchronized(lock) {
            ensureStartedLocked()
            addLocked(name, "duration_ms=${durationNs / 1_000_000.0}; ${withThread(detail)}")
        }
    }

    private fun withThread(detail: String): String {
        val thread = Thread.currentThread()
        val threadInfo = "thread=${thread.name}; thread_id=${thread.id}; main_thread=${thread === Looper.getMainLooper().thread}"
        return if (detail.isBlank()) threadInfo else "$threadInfo; $detail"
    }

    fun attachWindow(window: Window) {
        if (!enabled || attachedWindow === window) return
        detachWindow()
        val thread = HandlerThread("performance-frames").apply { start() }
        val listener = Window.OnFrameMetricsAvailableListener { _, metrics, dropped ->
            val sample = Frame(
                metrics.getMetric(FrameMetrics.TOTAL_DURATION),
                metrics.getMetric(FrameMetrics.INPUT_HANDLING_DURATION),
                metrics.getMetric(FrameMetrics.LAYOUT_MEASURE_DURATION),
                metrics.getMetric(FrameMetrics.DRAW_DURATION),
                metrics.getMetric(FrameMetrics.SYNC_DURATION),
                metrics.getMetric(FrameMetrics.COMMAND_ISSUE_DURATION),
                metrics.getMetric(FrameMetrics.SWAP_BUFFERS_DURATION),
                metrics.getMetric(FrameMetrics.UNKNOWN_DELAY_DURATION),
                if (Build.VERSION.SDK_INT >= 31) metrics.getMetric(FrameMetrics.DEADLINE) else 0L
            )
            synchronized(lock) {
                if (frames.size < MAX_FRAMES) frames += sample else droppedFrameReports++
                droppedFrameReports += dropped.toLong()
            }
        }
        frameThread = thread
        frameListener = listener
        attachedWindow = window
        window.addOnFrameMetricsAvailableListener(listener, Handler(thread.looper))
        mark("frames.monitor.attached", "refresh_hz=${window.decorView.display?.refreshRate ?: 0f}")
    }

    fun detachWindow() {
        if (!enabled) return
        val window = attachedWindow
        val listener = frameListener
        if (window != null && listener != null) runCatching {
            window.removeOnFrameMetricsAvailableListener(listener)
        }
        attachedWindow = null
        frameListener = null
        frameThread?.quitSafely()
        frameThread = null
    }

    private fun ensureStartedLocked() {
        if (sessionStartNs == 0L) {
            sessionStartNs = SystemClock.elapsedRealtimeNanos()
            wallStart = Instant.now()
        }
    }

    private fun addLocked(name: String, detail: String) {
        if (events.size >= MAX_EVENTS) events.removeFirst()
        events.addLast(Event(SystemClock.elapsedRealtimeNanos() - sessionStartNs, name, detail))
    }

    fun suggestedFileName(): String = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss")
        .withZone(ZoneId.systemDefault()).format(Instant.now()) + ".txt"

    fun writeTo(output: OutputStream, context: Context) {
        val eventCopy: List<Event>
        val frameCopy: List<Frame>
        val start: Instant
        val version: String
        val lost: Long
        synchronized(lock) {
            eventCopy = events.toList()
            frameCopy = frames.toList()
            start = wallStart
            version = appVersion
            lost = droppedFrameReports
        }
        val runtime = Runtime.getRuntime()
        val memoryInfo = Debug.MemoryInfo()
        Debug.getMemoryInfo(memoryInfo)
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as android.view.WindowManager
        val refresh = wm.defaultDisplay.refreshRate
        val deadlineNs = if (refresh > 0f) (1_000_000_000.0 / refresh).toLong() else 16_666_667L
        val totals = frameCopy.map { it.total }.filter { it > 0 }.sorted()
        fun percentile(values: List<Long>, p: Double): Long =
            if (values.isEmpty()) 0L else values[ceil((values.size - 1) * p).toInt().coerceIn(values.indices)]
        fun ms(value: Long) = "%.3f".format(java.util.Locale.US, value / 1_000_000.0)
        val janky = frameCopy.count { frame ->
            frame.total > 0 && frame.total > (frame.deadline.takeIf { it > 0 } ?: deadlineNs)
        }
        val gcStats = listOf(
            "art.gc.gc-count",
            "art.gc.gc-time",
            "art.gc.blocking-gc-count",
            "art.gc.blocking-gc-time",
            "art.gc.bytes-allocated",
            "art.gc.bytes-freed"
        ).associateWith { key -> runCatching { Debug.getRuntimeStat(key) }.getOrNull() }
        val report = buildString {
            appendLine("Supernova performance log")
            appendLine("Started: $start")
            appendLine("Exported: ${Instant.now()}")
            appendLine("Version: $version")
            appendLine("Build: performance")
            appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL}")
            appendLine("Android: ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})")
            appendLine("ABIs: ${Build.SUPPORTED_ABIS.joinToString()}")
            appendLine("PID: ${Process.myPid()}")
            appendLine("Refresh rate: $refresh Hz")
            appendLine("Frame deadline: ${ms(deadlineNs)} ms")
            appendLine("Heap max: ${runtime.maxMemory() / 1024 / 1024} MiB")
            appendLine("Heap used: ${(runtime.totalMemory() - runtime.freeMemory()) / 1024 / 1024} MiB")
            appendLine("Native heap: ${Debug.getNativeHeapAllocatedSize() / 1024 / 1024} MiB")
            appendLine("PSS: ${memoryInfo.totalPss} KiB")
            appendLine("[Runtime / GC]")
            gcStats.forEach { (key, value) -> appendLine("$key: ${value ?: "unavailable"}") }
            appendLine()
            appendLine("[Frame metrics]")
            appendLine("Frames: ${totals.size}")
            appendLine("Janky frames: $janky (${if (totals.isEmpty()) 0.0 else janky * 100.0 / totals.size}%)")
            appendLine("Jank rule: TOTAL_DURATION > per-frame DEADLINE; fallback to display refresh deadline when unavailable")
            appendLine("Dropped frame reports: $lost")
            appendLine("Total duration ms: p50=${ms(percentile(totals, .50))}, p90=${ms(percentile(totals, .90))}, p95=${ms(percentile(totals, .95))}, p99=${ms(percentile(totals, .99))}, max=${ms(totals.lastOrNull() ?: 0L)}")
            appendLine("input_ms,layout_measure_ms,draw_ms,sync_ms,command_issue_ms,swap_buffers_ms,unknown_delay_ms,total_ms,deadline_ms")
            frameCopy.forEach { frame ->
                appendLine(listOf(frame.input, frame.layout, frame.draw, frame.sync, frame.commands, frame.swap, frame.unknown, frame.total, frame.deadline)
                    .joinToString(",") { ms(it) })
            }
            appendLine()
            appendLine("[Events]")
            appendLine("elapsed_ms,event,details")
            eventCopy.forEach { event ->
                appendLine("${ms(event.elapsedNs)},${event.name},${event.detail.replace('\n', ' ')}")
            }
        }
        output.bufferedWriter(Charsets.UTF_8).use { it.write(report) }
    }
}
