package io.github.ngosen.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class CrashExitsTest {
    // The shape of an Android ANR dump: a header, then one block per thread.
    private val trace = """
        ----- pid 4321 at 2026-12-11 11:32:00.123456789+0700 -----
        Cmd line: io.github.ngosen.android
        Build fingerprint: 'google/sdk_gphone64_x86_64/emu64x:17/AB12/123:userdebug/dev-keys'
        ABI: 'x86_64'

        DALVIK THREADS (25):
        "main" prio=5 tid=1 Blocked
          | group="main" sCount=1 ucsCount=0 flags=1 obj=0x72d1f9b8 self=0xb400007a
          | sysTid=4321 nice=-10 cgrp=top-app sched=0/0 handle=0x7c0d
          | held mutexes=
          native: #00 pc 000000000004e0c8  /apex/com.android.runtime/lib64/bionic/libc.so (syscall+24)
          at android.os.BinderProxy.transactNative(Native method)
          at android.os.BinderProxy.transact(BinderProxy.java:592)
          - waiting to lock <0x0a1b2c3d> (a java.lang.Object) held by thread 12
          at com.android.internal.inputmethod.IRemoteInputConnection${'$'}Stub${'$'}Proxy.getTextBeforeCursor(IRemoteInputConnection.java:400)
          at io.github.ngosen.android.NgoSenIme.beforeCaret(NgoSenIme.kt:479)
          at io.github.ngosen.android.NgoSenIme${'$'}onKey${'$'}1.invoke(NgoSenIme.kt:300)
          at a.B.c(B.kt:1) mật khẩu 1234
          at io.github.ngosen.keyboard.Composer.text(Unknown Source:12)

        "Signal Catcher" daemon prio=10 tid=4 Runnable
          at io.github.ngosen.android.Other.thread(Other.kt:1)
    """.trimIndent()

    @Test
    fun anAnrKeepsOnlyTheMainThreadsFrames() {
        assertEquals(
            listOf(
                "  BinderProxy.transactNative (native)",
                "  BinderProxy.transact:592",
                "  IRemoteInputConnection\$Stub\$Proxy.getTextBeforeCursor:400",
                "  NgoSenIme.beforeCaret:479",
                "  NgoSenIme\$onKey\$1.invoke:300",
                "  Composer.text:12",
            ),
            ExitTrace.mainFrames(trace),
        )
    }

    @Test
    fun nothingButFramesComesThrough() {
        val text = ExitTrace.mainFrames(trace).joinToString("\n")
        for (leak in listOf("1234", "mật", "fingerprint", "4321", "Signal", "Other", "lock")) {
            assertFalse(leak, text.contains(leak))
        }
    }

    @Test
    fun aHangIsDatedByItsDump() {
        // 2026-12-11 11:32:00.123 at +07:00.
        assertEquals(1_796_963_520_123L, ExitTrace.hangTime(trace))
        // Newer Android puts a subject and other lines before the process's own dump.
        val wrapped = "Subject: Input dispatching timed out (a window)\nRSS: 1\n\n" + trace
        assertEquals(1_796_963_520_123L, ExitTrace.hangTime(wrapped))
        // A process that could not dump itself: only the kernel's wait channels, as on API 37.
        val kernel = "Subject: x\n----- dumping pid: 9 at 322274517\n" +
            "----- Waiting Channels: pid 9 at 2026-12-11 11:32:00.123456789+0700 -----"
        assertEquals(1_796_963_520_123L, ExitTrace.hangTime(kernel))
        // Memory and CPU lines can run long before the dump starts.
        val long = "Subject: x\n" + (1..120).joinToString("\n") { "  $it% 9/system_server: 1% user" } + "\n" + trace
        assertEquals(1_796_963_520_123L, ExitTrace.hangTime(long))
        // Android 11 writes whole seconds in the device's own time zone.
        val plain = "----- pid 9 at 2026-12-11 11:32:00 -----"
        assertEquals(1_796_963_520_000L, ExitTrace.hangTime(plain, java.time.ZoneOffset.ofHours(7)))
        assertEquals(null, ExitTrace.hangTime("Cmd line: x\n----- pid 1 at yesterday -----"))
    }

    @Test
    fun onlyARealDumpMakesAnotherExitAHang() {
        val anr = ExitTrace.hang(anr = true, dump = null, exitedAt = 5, frames = true)
        assertEquals(Crash(Crash.Kind.ANR, emptyList(), first = 5), anr)
        val waited = ExitTrace.hang(anr = false, dump = trace, exitedAt = 5, frames = true)
        assertEquals(1_796_963_520_123L, waited?.first)
        assertEquals(6, waited?.lines?.size)
        assertEquals(emptyList<String>(), ExitTrace.hang(anr = false, dump = trace, exitedAt = 5, frames = false)?.lines)
        // A tombstone or anything else Android keeps is not a hang.
        val binary = "\u0008\u0003\u0012Sgoogle/x\u001a2026-12-11 12:43:08.689815729+0700("
        assertEquals(null, ExitTrace.hang(anr = false, dump = binary, exitedAt = 5, frames = true))
        assertEquals(null, ExitTrace.hang(anr = false, dump = null, exitedAt = 5, frames = true))
        // A dump from before this build was installed belongs to the build before.
        assertEquals(null, ExitTrace.hang(anr = false, dump = trace, exitedAt = 5, frames = true, since = 1_796_963_520_124L))
        // An ANR exit of this build is still a hang; only the old dump is not its own.
        assertEquals(
            Crash(Crash.Kind.ANR, emptyList(), first = 1_796_963_520_200L),
            ExitTrace.hang(anr = true, dump = trace, exitedAt = 1_796_963_520_200L, frames = true, since = 1_796_963_520_124L),
        )
    }

    @Test
    fun anAnrKeepsTwelveFrames() {
        val many = "\"main\" prio=5 tid=1 Native\n" + (1..30).joinToString("\n") { "  at a.B.m$it(B.kt:$it)" }
        val frames = ExitTrace.mainFrames(many)
        assertEquals(13, frames.size)
        assertEquals("  …", frames.last())
    }

    @Test
    fun aTraceWithoutAMainThreadHasNoFrames() {
        assertEquals(emptyList<String>(), ExitTrace.mainFrames("garbage\n  at a.B.c(B.kt:1)"))
    }

    @Test
    fun aPanicsAbortIsNotCountedTwice() {
        val panic = Crash(Crash.Kind.RUST, listOf("panic", "  src/store.rs:149"), first = 100_000)
        val abort = Crash(Crash.Kind.NATIVE, emptyList(), first = 101_000)
        val other = Crash(Crash.Kind.NATIVE, emptyList(), first = 500_000)
        val anr = Crash(Crash.Kind.ANR, listOf("  A.b:1"), first = 300_000)
        assertEquals(listOf(other, anr, panic), ExitTrace.combine(listOf(panic), listOf(abort, other, anr)))
    }

    @Test
    fun aPanicHidesOnlyItsOwnAbort() {
        val panic = Crash(Crash.Kind.RUST, listOf("panic", "  src/store.rs:149"), first = 100_000)
        val abort = Crash(Crash.Kind.NATIVE, emptyList(), first = 100_800)
        val next = Crash(Crash.Kind.NATIVE, emptyList(), first = 104_000)
        val before = Crash(Crash.Kind.NATIVE, emptyList(), first = 99_000)
        assertEquals(listOf(next, panic, before), ExitTrace.combine(listOf(panic), listOf(abort, next, before)))
    }

    @Test
    fun aPanicHidesOnlyAnAbort() {
        val panic = Crash(Crash.Kind.RUST, listOf("panic"), first = 100_000)
        val segv = Crash(Crash.Kind.NATIVE, listOf("signal 11"), first = 101_500)
        assertEquals(listOf(segv, panic), ExitTrace.combine(listOf(panic), listOf(segv)))
    }

    @Test
    fun aRepeatedPanicHidesEachOfItsAborts() {
        val panic = Crash(Crash.Kind.RUST, listOf("panic"), first = 100_000, last = 104_000, times = 2)
        val aborts = listOf(100_100L, 104_100L).map { Crash(Crash.Kind.NATIVE, listOf("signal 6"), first = it) }
        assertEquals(listOf(panic), ExitTrace.combine(listOf(panic), aborts))
    }

    @Test
    fun anUnmappedFrameShowsNoLine() {
        val dump = "\"main\" prio=5 tid=1 Native\n  at a.B.c(unavailable:24)"
        assertEquals(listOf("  B.c"), ExitTrace.mainFrames(dump))
    }

    @Test
    fun malformedOrUnavailableFramesReadSafely() {
        val dump = "\"main\" prio=5 tid=1 Native\n" +
            "  at a.B.c(unavailable:-1)\n" +
            "  at a.B.d(customer8675309)\n" +
            "  at a.B.e(B.kt:7)"
        assertEquals(listOf("  B.c", "  B.e:7"), ExitTrace.mainFrames(dump))
    }

    @Test
    fun atMostThreeExitsJoinTheKeptCrashes() {
        val kept = listOf(Crash(Crash.Kind.KOTLIN, listOf("E"), first = 1))
        val exits = (2L..9L).map { Crash(Crash.Kind.ANR, emptyList(), first = it * 100_000) }
        val all = ExitTrace.combine(kept, exits)
        assertEquals(4, all.size)
        assertEquals(listOf(900_000L, 800_000L, 700_000L, 1L), all.map { it.last })
    }
}
