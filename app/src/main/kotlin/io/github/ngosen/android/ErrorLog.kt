package io.github.ngosen.android

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.content.pm.ApplicationInfo
import android.os.Build
import io.github.ngosen.keyboard.Crash
import io.github.ngosen.keyboard.CrashLog
import io.github.ngosen.keyboard.CrashTrace
import io.github.ngosen.keyboard.ErrorReport
import io.github.ngosen.keyboard.ExitTrace
import io.github.ngosen.keyboard.ReportWords
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Crashes kept for the error report a tester copies from settings: there is no network
 * permission, so nothing is sent. Only where the code broke is kept, never a message.
 *
 * A crash only writes a small marker, with no lock and no read, so it is handed on to Android
 * at once; the next start moves markers into the log. A marker older than the installed build
 * came from the build before it and is dropped.
 */
internal object ErrorLog {
    private const val LOG = "errors.txt"
    private const val CRASH = "crash-pending.txt"
    private const val PANIC = "core-panic.txt"
    private const val WAIT_MS = 300L
    private const val MAX_EXITS = 16
    private const val MAX_TRACE_BYTES = 1 shl 20
    // Enough for the lines before the process's dump, which say when the hang was caught.
    private const val HEADER_BYTES = 64 shl 10

    /** Where the core writes a panic's place; set before the core loads, read by [Core]. */
    @Volatile var panicPath: String? = null
        private set

    @Volatile private var dir: File? = null
    @Volatile private var installed: () -> Long = { 0L }

    /** When this build was installed: it names the build, and markers from before it are not its own. */
    private val installedAt: Long by lazy { runCatching { installed() }.getOrDefault(0L) }

    /** Called first thing in the process, so a crash anywhere after it is kept. */
    fun install(context: Context) {
        val dir = context.filesDir
        this.dir = dir
        val packages = context.packageManager
        val name = context.packageName
        installed = { packages.getPackageInfo(name, 0).lastUpdateTime }
        panicPath = File(dir, PANIC).path
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                val text = CrashTrace.of(error).joinToString("\n")
                // A stalled disk must not keep a crashed keyboard from being restarted: the
                // write gets a moment on its own thread, then the crash goes on regardless.
                Thread { runCatching { File(dir, CRASH).writeText(text) } }.apply {
                    isDaemon = true
                    start()
                    join(WAIT_MS)
                }
            } catch (_: Throwable) {
                // Out of memory or a full disk: the crash still goes on to Android below.
            } finally {
                previous?.uncaughtException(thread, error)
            }
        }
        // Rare: only after a crash. The usual start costs two file checks.
        if (File(dir, CRASH).exists() || File(dir, PANIC).exists()) runCatching { takeMarkers(dir) }
    }

    @Synchronized
    private fun takeMarkers(dir: File) {
        val now = System.currentTimeMillis()
        val log = read(dir, now)
        val crash = File(dir, CRASH)
        val panic = File(dir, PANIC)
        val found = buildList {
            if (crash.exists() && crash.lastModified() >= installedAt) {
                add(Crash(Crash.Kind.KOTLIN, crash.readText().lines().filter { it.isNotEmpty() }, crash.lastModified()))
            }
            if (panic.exists() && panic.lastModified() >= installedAt) {
                add(Crash(Crash.Kind.RUST, listOf("panic", "  " + CrashTrace.panicPlace(panic.readText())), panic.lastModified()))
            }
        }
        // Oldest first, so the newest ends up on top.
        found.sortedBy { it.first }.forEach { log.add(it.kind, it.lines, it.first) }
        // Only once the log is safely written, so a full disk or a failed rename loses neither.
        if (write(dir, log)) {
            crash.delete()
            panic.delete()
        }
    }

    private fun read(dir: File, now: Long): CrashLog {
        val file = File(dir, LOG)
        return CrashLog.read(file.takeIf { it.exists() }?.readText(), installedAt.toString(), now)
    }

    /** Whole or not at all: a write cut short leaves the old log, not half of a new one. */
    private fun write(dir: File, log: CrashLog): Boolean {
        val temp = File(dir, "$LOG.tmp")
        temp.writeText(log.text())
        if (temp.renameTo(File(dir, LOG))) return true
        temp.delete()
        return false
    }

    @Synchronized
    fun crashes(now: Long = System.currentTimeMillis()): List<Crash> {
        val dir = dir ?: return emptyList()
        return runCatching { read(dir, now).crashes }.getOrDefault(emptyList())
    }

    /**
     * Hangs and native crashes Android kept for this build, Android 11 and later. Not stored:
     * Android already keeps them. Asks the system and, with [traces], reads hang dumps, so it is
     * called off the main thread. The description Android keeps is never read: it can name the
     * app being typed into.
     */
    private fun exits(context: Context, traces: Boolean, now: Long): List<Crash> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return emptyList()
        val activities = context.getSystemService(ActivityManager::class.java) ?: return emptyList()
        val found = runCatching { activities.getHistoricalProcessExitReasons(context.packageName, 0, MAX_EXITS) }
            .getOrDefault(emptyList())
        return found.filter { it.timestamp >= installedAt && now - it.timestamp <= CrashLog.MAX_AGE_MS }.mapNotNull {
            // A native crash's stream is its tombstone, registers and memory: never opened.
            if (it.reason == ApplicationExitInfo.REASON_CRASH_NATIVE) {
                return@mapNotNull Crash(Crash.Kind.NATIVE, ExitTrace.signal(it.status), it.timestamp)
            }
            // A hang the user waited out leaves its dump on whatever exit comes later.
            val dump = dump(it, if (traces) MAX_TRACE_BYTES else HEADER_BYTES)
            ExitTrace.hang(it.reason == ApplicationExitInfo.REASON_ANR, dump, it.timestamp, traces, since = installedAt)
        }
    }

    /** The first [bytes] of the hang dump Android kept with [exit], or null when there is none. */
    private fun dump(exit: ApplicationExitInfo, bytes: Int): String? = runCatching {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        exit.traceInputStream?.use { stream ->
            // The main thread comes first in a dump; the rest of a large one is not needed.
            val buffer = ByteArray(bytes)
            var n = 0
            while (n < buffer.size) {
                val read = stream.read(buffer, n, buffer.size - n)
                if (read < 0) break
                n += read
            }
            String(buffer, 0, n, Charsets.UTF_8)
        }
    }.getOrNull()

    private fun everything(context: Context, traces: Boolean, now: Long) =
        ExitTrace.combine(crashes(now), exits(context, traces, now))

    /** The settings row's line: how many failures are known and when the last was. Off the main thread. */
    fun summary(context: Context, now: Long = System.currentTimeMillis()): String {
        val kept = everything(context, traces = false, now)
        val newest = kept.firstOrNull() ?: return context.getString(R.string.report_summary_none)
        val zone = ZoneId.systemDefault()
        val then = Instant.ofEpochMilli(newest.last).atZone(zone)
        val today = then.toLocalDate() == Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val time = if (today) context.getString(R.string.report_today, then.format(HOUR)) else then.format(DAY_HOUR)
        return context.resources.getQuantityString(R.plurals.report_summary, kept.size, kept.size, time)
    }

    /** The whole report. Reads hang dumps: off the main thread. */
    fun report(context: Context, settings: String): String {
        val header = listOf(
            "Ngó Sen ${versionName(context)} (${commits(context)}, ${buildType(context)})",
            "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) · ${Build.MANUFACTURER} ${Build.MODEL}",
            settings,
        ) + if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) listOf(context.getString(R.string.report_no_hangs)) else emptyList()
        val words = ReportWords(
            none = context.getString(R.string.report_none),
            count = { context.resources.getQuantityString(R.plurals.report_count, it, it) },
            crashed = context.getString(R.string.report_crashed),
            crashedInCore = context.getString(R.string.report_crashed_core),
            crashedNative = context.getString(R.string.report_crashed_native),
            hung = context.getString(R.string.report_hung),
            repeated = { times, since -> context.getString(R.string.report_repeated, times, since) },
        )
        val zone = ZoneId.systemDefault()
        val now = System.currentTimeMillis()
        return ErrorReport.text(header, everything(context, traces = true, now), words) { Instant.ofEpochMilli(it).atZone(zone).format(DAY_HOUR) }
    }

    fun versionName(context: Context) =
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "?"

    private fun buildType(context: Context) =
        if (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) "debug" else "release"

    /**
     * This app's commit and the core's, from the source list the build writes: test builds
     * share a version, so the commit is what tells them apart. "local" for a build of changed files.
     */
    private fun commits(context: Context): String {
        val sources = runCatching {
            context.assets.open("licenses/source.txt").bufferedReader().use { LicenceText.sources(it.readText()) }
        }.getOrDefault(emptyList())
        fun commit(name: String) = sources.firstOrNull { it.name == name }?.commit?.take(7)?.ifEmpty { "local" } ?: "?"
        return "${commit("ngosen-android")}, ngosen-bamboo ${commit("ngosen-bamboo")}"
    }

    private val HOUR by lazy { DateTimeFormatter.ofPattern("HH:mm") }
    private val DAY_HOUR by lazy { DateTimeFormatter.ofPattern("dd/MM HH:mm") }
}
