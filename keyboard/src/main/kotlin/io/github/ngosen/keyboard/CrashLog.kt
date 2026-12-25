package io.github.ngosen.keyboard

/**
 * One failure kept for the error report: where the code broke, never what it was working on.
 * The same failure again is counted, from [first] to [last].
 */
data class Crash(
    val kind: Kind,
    val lines: List<String>,
    val first: Long,
    val last: Long = first,
    val times: Int = 1,
) {
    /** Kotlin and Rust crashes are kept by the app; hangs and native crashes are what Android kept. */
    enum class Kind { KOTLIN, RUST, ANR, NATIVE }
}

object CrashTrace {
    const val MAX_FRAMES = 12

    /** For the whole trace, however many errors were suppressed along the way. */
    const val MAX_LINES = 60

    // A deeper chain adds nothing a tester's report needs, and a long one costs the crash write.
    private const val MAX_DEPTH = 4

    /**
     * The class names and frames of [error], its causes and the errors suppressed with it.
     * Messages are left out, and so is `toString()`, which carries them: a message can quote
     * the text being typed.
     */
    fun of(error: Throwable): List<String> {
        val out = ArrayList<String>()
        val seen = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<Throwable, Boolean>())
        fun add(t: Throwable, label: String, depth: Int) {
            if (depth > MAX_DEPTH || out.size >= MAX_LINES || !seen.add(t)) return
            out += label + t.javaClass.name
            val frames = t.stackTrace
            for (i in 0 until minOf(frames.size, MAX_FRAMES)) out += "  " + frame(frames[i])
            if (frames.size > MAX_FRAMES) out += "  …"
            for (s in t.suppressed) add(s, "suppressed: ", depth + 1)
            t.cause?.let { add(it, "caused by: ", depth + 1) }
        }
        add(error, "", 0)
        // Checked per error above, so the last error may overrun; cut it here.
        return if (out.size <= MAX_LINES) out else out.take(MAX_LINES - 1) + "  …"
    }

    /** `Class.method:line`: the file is almost always named for the class, and lines stay short. */
    fun frame(e: StackTraceElement): String {
        val at = when {
            e.isNativeMethod -> " (native)"
            e.lineNumber >= 0 -> ":${e.lineNumber}"
            else -> ""
        }
        return "${e.className.substringAfterLast('.')}.${e.methodName}$at"
    }

    /**
     * A Rust panic's `file:line` cut to its last three parts: the full path names folders on the
     * machine the core was built on.
     */
    fun panicPlace(location: String): String =
        location.trim().split('/').filter { it.isNotEmpty() }.takeLast(3).joinToString("/").ifEmpty { "?" }
}

/**
 * The failures kept between runs, newest first, as plain text. A crash in a loop is counted
 * rather than kept again, so it cannot push older, different failures out.
 */
class CrashLog private constructor(private val version: String, private val kept: MutableList<Crash>) {
    val crashes: List<Crash> get() = kept

    fun add(kind: Crash.Kind, lines: List<String>, at: Long) {
        val newest = kept.firstOrNull()
        if (newest != null && newest.kind == kind && newest.lines == lines) {
            kept[0] = newest.copy(last = at, times = newest.times + 1)
            return
        }
        kept.add(0, Crash(kind, lines, at))
        while (kept.size > MAX) kept.removeAt(kept.size - 1)
    }

    fun text(): String = buildString {
        append(version).append('\n')
        for (c in kept) {
            append("@ ").append(c.kind.name).append(' ').append(c.first).append(' ')
                .append(c.last).append(' ').append(c.times).append('\n')
            for (line in c.lines) append("| ").append(line).append('\n')
        }
    }

    companion object {
        const val MAX = 5
        const val MAX_AGE_MS = 30L * 24 * 3600 * 1000

        /**
         * The log kept in [text] for this [version]; an update starts it afresh, since its
         * failures were in code that is gone. Failures last seen over 30 days before [now] are
         * dropped, and a damaged log reads as empty.
         */
        fun read(text: String?, version: String, now: Long): CrashLog {
            val empty = CrashLog(version, ArrayList())
            if (text == null) return empty
            val lines = text.split('\n')
            if (lines.first() != version) return empty
            val kept = ArrayList<Crash>()
            for (line in lines.drop(1)) {
                when {
                    line.startsWith("@ ") -> {
                        val f = line.split(' ')
                        if (f.size != 5) return empty
                        val kind = Crash.Kind.entries.firstOrNull { it.name == f[1] } ?: return empty
                        val first = f[2].toLongOrNull() ?: return empty
                        val last = f[3].toLongOrNull() ?: return empty
                        val times = f[4].toIntOrNull() ?: return empty
                        kept += Crash(kind, emptyList(), first, last, times)
                    }
                    line.startsWith("| ") -> {
                        val c = kept.lastOrNull() ?: return empty
                        kept[kept.size - 1] = c.copy(lines = c.lines + line.substring(2))
                    }
                    line.isEmpty() -> {}
                    else -> return empty
                }
            }
            kept.retainAll { now - it.last <= MAX_AGE_MS }
            return CrashLog(version, kept.take(MAX).toMutableList())
        }
    }
}

/** What Android kept of the process's past exits, made safe for the report. */
object ExitTrace {
    // A panic's abort is a native crash too; the panic hook already recorded it.
    private const val SAME_EXIT_MS = 3_000L
    private const val MAX_EXITS = 3

    // A whole `at` line and nothing else: a name, then a file and line, native or unknown.
    // ART writes the dex pc after "unavailable" when it has no line, so that number is dropped.
    private val FRAME = Regex(
        """^\s+at ([A-Za-z0-9_$.<>-]+)\.([A-Za-z0-9_$<>-]+)\((?:Native method|Unknown Source|unavailable(?::-?\d+)?|[A-Za-z0-9_$. -]+:(-?\d+))\)$""",
    )

    /**
     * The main thread's frames in an ANR dump, read by allow-list: only whole `at` lines of the
     * `"main"` block. Headers, lock lines, native frames and other threads are dropped unread.
     */
    private const val SIGABRT = 6

    /** A native crash's lines: its signal, or nothing when Android had none to give (0). */
    fun signal(status: Int): List<String> = if (status > 0) listOf("signal $status") else emptyList()

    // A panic ends in abort(); any other signal is a crash of its own.
    private fun mayBeAbort(c: Crash) = c.lines.isEmpty() || c.lines == signal(SIGABRT)

    // "----- pid 4321 at 2026-12-11 11:32:00.123456789+0700 -----" (Android 11: no fraction or
    // offset), or, when the runtime could not
    // dump itself, the kernel's "----- Waiting Channels: pid 4321 at … -----".
    private val DUMP_START = Regex("""^----- (?:Waiting Channels: )?pid \d+ at (\d{4}-\d\d-\d\d) (\d\d:\d\d:\d\d)(?:\.(\d{1,9}))?([+-]\d{4})? -----$""")

    /**
     * When the hang was caught, from the line that opens the process's dump; null when it has none. A process can
     * live on long after a hang, so the time it exited is not the time it hung.
     */
    fun hangTime(trace: String, zone: java.time.ZoneId = java.time.ZoneId.systemDefault()): Long? {
        // Newer Android puts a subject, memory and CPU lines before the process's own dump.
        val m = trace.lineSequence().filter { it.startsWith("----- ") }.firstNotNullOfOrNull { DUMP_START.matchEntire(it.trim()) }
            ?: return null
        val (date, time, fraction, offset) = m.destructured
        return runCatching {
            // Android 11 writes whole seconds and no offset: the device's own time then.
            val at = java.time.LocalDateTime.parse("${date}T$time")
            val instant = if (offset.isEmpty()) at.atZone(zone).toInstant() else at.toInstant(java.time.ZoneOffset.of(offset))
            instant.toEpochMilli() + fraction.padEnd(9, '0').take(3).toLong()
        }.getOrNull()
    }

    /**
     * The hang an exit stands for. An ANR exit is one, dump or not. Any other exit is one only
     * when Android kept a hang dump with it, from a hang the user waited out; the stream is then
     * checked to be such a dump. [frames] is false for the summary, which needs no frames.
     */
    fun hang(anr: Boolean, dump: String?, exitedAt: Long, frames: Boolean, since: Long = Long.MIN_VALUE): Crash? {
        // A dump from before [since] (this build's install) is the build before's.
        val caught = dump?.let { hangTime(it) }?.takeIf { it >= since }
        if (!anr && caught == null) return null
        val lines = if (frames && caught != null && dump != null) mainFrames(dump) else emptyList()
        return Crash(Crash.Kind.ANR, lines, caught ?: exitedAt)
    }

    fun mainFrames(trace: String): List<String> {
        val lines = trace.lines()
        val start = lines.indexOfFirst { it.startsWith("\"main\" ") }
        if (start < 0) return emptyList()
        val out = ArrayList<String>()
        for (line in lines.drop(start + 1)) {
            if (line.isBlank()) break
            val m = FRAME.matchEntire(line) ?: continue
            if (out.size == CrashTrace.MAX_FRAMES) {
                out += "  …"
                break
            }
            val (cls, method, number) = m.destructured
            val at = when {
                line.endsWith("(Native method)") -> " (native)"
                number.isNotEmpty() && !number.startsWith("-") -> ":$number"
                else -> ""
            }
            out += "  ${cls.substringAfterLast('.')}.$method$at"
        }
        return out
    }

    /**
     * The crashes kept, joined by the newest [exits] Android reports, newest first. A native
     * crash right after a kept panic is that panic's abort and is left out.
     */
    fun combine(kept: List<Crash>, exits: List<Crash>): List<Crash> {
        // Each panic hides one native exit: the first that follows it closely. The hook writes
        // before the abort, so the abort is never earlier than the panic.
        // A repeated panic is one row with its first and last time, so it may hide one abort per
        // occurrence, anywhere from its first time to just after its last.
        val left = exits.toMutableList()
        for (panic in kept.filter { it.kind == Crash.Kind.RUST }) {
            repeat(panic.times) {
                val abort = left.filter {
                    it.kind == Crash.Kind.NATIVE && mayBeAbort(it) &&
                        it.last - panic.first in 0..(panic.last - panic.first + SAME_EXIT_MS)
                }.minByOrNull { it.last } ?: return@repeat
                left.remove(abort)
            }
        }
        val fresh = left.sortedByDescending { it.last }.take(MAX_EXITS)
        return (kept + fresh).sortedByDescending { it.last }
    }
}

/** The words of the report, from the app's resources. */
class ReportWords(
    val none: String,
    val count: (Int) -> String,
    val crashed: String,
    val crashedInCore: String,
    val crashedNative: String,
    val hung: String,
    val repeated: (times: Int, since: String) -> String,
)

/** The text a tester copies: the [header] about the build and phone, then each failure kept. */
object ErrorReport {
    fun text(header: List<String>, crashes: List<Crash>, words: ReportWords, time: (Long) -> String): String =
        buildString {
            header.forEach { append(it).append('\n') }
            append('\n')
            if (crashes.isEmpty()) {
                append(words.none)
                return@buildString
            }
            append(words.count(crashes.size))
            crashes.forEachIndexed { i, c ->
                append("\n\n[").append(i + 1).append("] ").append(time(c.last)).append(" · ")
                append(
                    when (c.kind) {
                        Crash.Kind.KOTLIN -> words.crashed
                        Crash.Kind.RUST -> words.crashedInCore
                        Crash.Kind.NATIVE -> words.crashedNative
                        Crash.Kind.ANR -> words.hung
                    },
                )
                if (c.times > 1) append(", ").append(words.repeated(c.times, time(c.first)))
                c.lines.forEach { append('\n').append(it) }
            }
        }
}
