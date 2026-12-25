package io.github.ngosen.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CrashLogTest {
    private val secret = "mật khẩu 1234"
    private val day = 24L * 3600 * 1000
    private val words = ReportWords(
        none = "Chưa ghi nhận lỗi nào.",
        count = { "$it lỗi, mới nhất trước" },
        crashed = "sập",
        crashedInCore = "sập trong lõi",
        crashedNative = "sập native",
        hung = "đứng (ANR)",
        repeated = { times, since -> "$times lần từ $since" },
    )

    private fun thrown(message: String = secret): IllegalStateException =
        try {
            error(message)
        } catch (e: IllegalStateException) {
            e
        }

    @Test
    fun messagesNeverReachTheReport() {
        val top = IllegalArgumentException(secret, thrown("cause $secret"))
        top.addSuppressed(RuntimeException("suppressed $secret"))
        val lines = CrashTrace.of(top)
        val text = ErrorReport.text(listOf("head"), listOf(Crash(Crash.Kind.KOTLIN, lines, 0)), words) { "t" }
        assertFalse(text, text.contains("1234"))
        assertFalse(text, text.contains("mật"))
        assertTrue(text, lines.any { it == "java.lang.IllegalArgumentException" })
        assertTrue(text, lines.any { it == "caused by: java.lang.IllegalStateException" })
        assertTrue(text, lines.any { it == "suppressed: java.lang.RuntimeException" })
    }

    @Test
    fun aFrameIsClassMethodAndLine() {
        val frame = StackTraceElement("io.github.ngosen.keyboard.Composer", "swapWord", "Composer.kt", 812)
        assertEquals("Composer.swapWord:812", CrashTrace.frame(frame))
        val native = StackTraceElement("android.os.BinderProxy", "transactNative", null, -2)
        assertEquals("BinderProxy.transactNative (native)", CrashTrace.frame(native))
    }

    @Test
    fun aTraceKeepsTwelveFramesPerError() {
        val e = RuntimeException()
        e.stackTrace = Array(40) { StackTraceElement("a.B", "m$it", "B.kt", it) }
        val lines = CrashTrace.of(e)
        assertEquals(listOf("java.lang.RuntimeException") + (0 until 12).map { "  B.m$it:$it" } + "  …", lines)
    }

    @Test
    fun manySuppressedErrorsStayWithinTheLineBudget() {
        val e = RuntimeException()
        e.stackTrace = emptyArray()
        val frames = Array(13) { StackTraceElement("a.B", "m$it", "B.kt", it) }
        repeat(500) { e.addSuppressed(IllegalStateException().apply { stackTrace = frames }) }
        val lines = CrashTrace.of(e)
        assertTrue(lines.size.toString(), lines.size <= CrashTrace.MAX_LINES)
    }

    @Test
    fun aCauseLoopEnds() {
        val a = RuntimeException()
        val b = IllegalStateException(a)
        a.initCause(b)
        a.stackTrace = emptyArray()
        b.stackTrace = emptyArray()
        assertEquals(listOf("java.lang.RuntimeException", "caused by: java.lang.IllegalStateException"), CrashTrace.of(a))
    }

    @Test
    fun theSameCrashAgainIsCountedNotKeptTwice() {
        val log = CrashLog.read(null, "v1", now = 0)
        log.add(Crash.Kind.KOTLIN, listOf("X"), at = 10)
        log.add(Crash.Kind.KOTLIN, listOf("Y"), at = 20)
        repeat(9) { log.add(Crash.Kind.KOTLIN, listOf("Y"), at = 30L + it) }
        assertEquals(2, log.crashes.size)
        assertEquals(Crash(Crash.Kind.KOTLIN, listOf("Y"), first = 20, last = 38, times = 10), log.crashes[0])
        assertEquals(listOf("X"), log.crashes[1].lines)
    }

    @Test
    fun fiveCrashesAreKeptNewestFirst() {
        val log = CrashLog.read(null, "v1", now = 0)
        for (i in 1..7) log.add(Crash.Kind.KOTLIN, listOf("E$i"), at = i.toLong())
        assertEquals((7 downTo 3).map { listOf("E$it") }, log.crashes.map { it.lines })
    }

    @Test
    fun aLogSurvivesBeingWrittenAndRead() {
        val log = CrashLog.read(null, "v1", now = 0)
        log.add(Crash.Kind.KOTLIN, listOf("java.lang.Error", "  A.b:1", "caused by: x.Y"), at = 5)
        log.add(Crash.Kind.RUST, listOf("panic", "  src/store.rs:149"), at = 6)
        log.add(Crash.Kind.RUST, listOf("panic", "  src/store.rs:149"), at = 7)
        val again = CrashLog.read(log.text(), "v1", now = 8)
        assertEquals(log.crashes, again.crashes)
    }

    @Test
    fun anUpdateOrAMonthClearsTheLog() {
        val log = CrashLog.read(null, "v1", now = 0)
        log.add(Crash.Kind.KOTLIN, listOf("old"), at = 0)
        log.add(Crash.Kind.KOTLIN, listOf("new"), at = 20 * day)
        assertEquals(0, CrashLog.read(log.text(), "v2", now = 20 * day).crashes.size)
        assertEquals(listOf(listOf("new")), CrashLog.read(log.text(), "v1", now = 31 * day).crashes.map { it.lines })
    }

    @Test
    fun aDamagedLogReadsAsEmpty() {
        assertEquals(0, CrashLog.read("v1\n@ KOTLIN nonsense", "v1", now = 0).crashes.size)
        assertEquals(0, CrashLog.read("garbage", "v1", now = 0).crashes.size)
    }

    @Test
    fun theReportListsCrashesNewestFirst() {
        val crashes = listOf(
            Crash(Crash.Kind.RUST, listOf("panic", "  src/store.rs:149"), first = 2, last = 3, times = 7),
            Crash(Crash.Kind.KOTLIN, listOf("java.lang.Error", "  A.b:1"), first = 1),
        )
        val text = ErrorReport.text(listOf("Ngó Sen 0.1.0", "Android 16"), crashes, words) { "t$it" }
        assertEquals(
            """
            Ngó Sen 0.1.0
            Android 16

            2 lỗi, mới nhất trước

            [1] t3 · sập trong lõi, 7 lần từ t2
            panic
              src/store.rs:149

            [2] t1 · sập
            java.lang.Error
              A.b:1
            """.trimIndent(),
            text,
        )
        assertEquals("Ngó Sen 0.1.0\n\nChưa ghi nhận lỗi nào.", ErrorReport.text(listOf("Ngó Sen 0.1.0"), emptyList(), words) { "" })
    }

    @Test
    fun aPanicPlaceKeepsOnlyTheEndOfItsPath() {
        assertEquals(
            "ngosen-bamboo/src/store.rs:149",
            CrashTrace.panicPlace("/home/dev/.cargo/git/checkouts/ngosen-1a2b/ab12cd/ngosen-bamboo/src/store.rs:149"),
        )
        assertEquals("src/lib.rs:7", CrashTrace.panicPlace("src/lib.rs:7"))
        assertEquals("?", CrashTrace.panicPlace(""))
    }
}
