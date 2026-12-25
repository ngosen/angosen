package io.github.ngosen.android

import android.app.Activity
import android.app.Instrumentation
import android.os.Bundle
import io.github.ngosen.keyboard.Geometry
import io.github.ngosen.keyboard.KeyKind
import io.github.ngosen.keyboard.Layouts
import io.github.ngosen.keyboard.Learning
import java.io.File
import java.text.Normalizer
import kotlin.random.Random

/**
 * Times `rankKeys` on a device: types the tap bench's sentences (tools/tap-bench/sentences.txt)
 * in Telex and, before every letter after a word's first, ranks that letter and its four nearest
 * letters, as the key chooser does on an edge touch, and before every Space ranks the space bar
 * with the letters above it, timed apart: Space is tried on a copy of the engine. Learning is on, so the store grows and
 * every save has words to write. Each pass runs with and without a thread saving all along,
 * first on the store the sentences taught, then after teaching it `-e taught N` made-up words
 * (default 20000). Runs in its own store folder; reports percentiles only, never text.
 *
 *   ./gradlew installDebug installDebugAndroidTest
 *   adb -s DEVICE shell am instrument -w io.github.ngosen.android.test/io.github.ngosen.android.RankTiming
 */
class RankTiming : Instrumentation() {
    private var args = Bundle()

    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        args = arguments ?: Bundle()
        start()
    }

    override fun onStart() {
        val out = Bundle()
        var ok = true
        val report = try {
            run()
        } catch (e: Throwable) {
            ok = false
            "failed: ${e.javaClass.simpleName}"
        }
        out.putString(Instrumentation.REPORT_KEY_STREAMRESULT, report + "\n")
        finish(if (ok) Activity.RESULT_OK else Activity.RESULT_CANCELED, out)
    }

    private fun run(): String {
        val taught = args.getString("taught")?.toInt() ?: 20000
        val sentences = context.assets.open("sentences.txt").bufferedReader().readLines()
            .filter { it.isNotBlank() && !it.startsWith("#") }
            .map { s -> words(s).mapNotNull(::telex) }
        val near = nearestLetters()
        val dir = File(targetContext.cacheDir, "rank-timing").apply { deleteRecursively() }
        val report = StringBuilder()
        val lists = CoreLists(
            targetContext.assets.open("words/english-common.txt").use { it.readBytes() },
            targetContext.assets.open("words/keep-words.txt").use { it.readBytes() },
        )
        try {
            val store = checkNotNull(CoreStore.open(targetContext.assets, dir)) { "the store did not open" }
            try {
                // Learning on throughout, so every save has newly typed words to write.
                store.setLearning(Learning.LEARN)
                // A first pass warms the caches and the JIT; it is not counted.
                pass(lists, store, sentences, near, null)
                for (teach in listOf(0, taught)) {
                    val label = if (teach > 0) "after typing ${teach(lists, store, teach)} made-up syllables" else "first store"
                    check(store.saveAndWait()) { "the store did not save" }
                    val size = dir.walk().filter { it.isFile }.sumOf { it.length() }
                    for (saving in listOf(false, true)) {
                        val saves = if (saving) Saves() else null
                        val (ns, space) = pass(lists, store, sentences, near, saves)
                        report.appendLine("$label (${size / 1024} KiB on disk), ${if (saving) "saving all along" else "no save"}: ${stats(ns)}")
                        report.appendLine("  with the space bar: ${stats(space)}")
                        if (saves != null) {
                            report.appendLine("  saves taking 0.1 ms or more: ${stats(saves.wrote.toLongArray())}; shorter: ${saves.idle}")
                        }
                    }
                }
            } finally {
                store.close()
            }
        } finally {
            lists.close()
            dir.deleteRecursively()
        }
        return report.toString()
    }

    /** Nanoseconds for each ranking of one pass over the sentences: of letters, of the space bar. */
    private fun pass(
        lists: CoreLists,
        store: CoreStore,
        sentences: List<List<String>>,
        near: Map<Char, String>,
        saves: Saves?,
    ): Pair<LongArray, LongArray> {
        val times = ArrayList<Long>(20000)
        val spaceTimes = ArrayList<Long>(5000)
        val stop = java.util.concurrent.atomic.AtomicBoolean(false)
        // The length of each save that wrote, to show saves ran while the ranking did. Saves with
        // nothing new return at once, millions of times: only their count is kept.
        val saver = if (saves == null) null else Thread {
            while (!stop.get()) {
                val t = System.nanoTime()
                store.saveAndWait()
                val took = System.nanoTime() - t
                if (took >= SAVE_WROTE) saves.wrote += took else saves.idle++
            }
        }.apply { start() }
        try {
            CoreWord(Core.TELEX).use { w ->
                w.setLists(lists)
                w.setStore(store)
                w.newField()
                for (sentence in sentences) {
                    for (word in sentence) {
                        for ((i, c) in word.withIndex()) {
                            val keys = near[c]
                            if (i > 0 && keys != null) {
                                val t = System.nanoTime()
                                w.rankKeys(keys, true)
                                times += System.nanoTime() - t
                            }
                            w.key(c.code)
                            w.takeCommit()
                        }
                        val t = System.nanoTime()
                        w.rankKeys(SPACE_AND_ABOVE, true)
                        spaceTimes += System.nanoTime() - t
                        w.key(' '.code)
                        w.takeCommit()
                    }
                    w.key('.'.code)
                    w.takeCommit()
                }
            }
        } finally {
            stop.set(true)
            saver?.join()
        }
        return times.toLongArray() to spaceTimes.toLongArray()
    }

    /**
     * Types up to [n] made-up syllables, so the learned words are as many as a heavy user's;
     * returns how many it typed (about 10,000 at most; a few repeat or go unlearned).
     */
    private fun teach(lists: CoreLists, store: CoreStore, n: Int): Int {
        val onsets = listOf("", "b", "c", "ch", "d", "dd", "g", "gh", "gi", "h", "k", "kh", "l", "m", "n", "ng", "nh", "p",
            "ph", "qu", "r", "s", "t", "th", "tr", "v", "x")
        val rhymes = listOf("a", "ai", "am", "an", "ang", "anh", "ao", "au", "ay", "aw", "awm", "awn", "awng", "aa", "aam",
            "aan", "aang", "aau", "aay", "e", "em", "en", "eng", "eo", "ee", "eem", "een", "eenh", "eeu", "i", "im", "in",
            "inh", "iu", "o", "oi", "om", "on", "ong", "oo", "ooi", "oom", "oon", "oong", "ow", "owi", "owm", "own", "u",
            "ui", "um", "un", "ung", "uw", "uwa", "uwi", "uwng", "uow", "uown", "uowng", "y")
        val tones = listOf("", "s", "f", "r", "x", "j")
        val all = onsets.flatMap { o -> rhymes.flatMap { r -> tones.map { t -> o + r + t } } }.shuffled(Random(7)).take(n)
        store.setLearning(Learning.LEARN)
        CoreWord(Core.TELEX).use { w ->
            w.setLists(lists)
            w.setStore(store)
            w.newField()
            for ((i, word) in all.withIndex()) {
                for (c in word) {
                    w.key(c.code)
                    w.takeCommit()
                }
                w.key((if (i % 8 == 7) '.' else ' ').code)
                w.takeCommit()
            }
        }
        return all.size
    }

    /** Each letter with its four nearest letters on the letters page, as one string. */
    private fun nearestLetters(): Map<Char, String> {
        val g = Geometry(Layouts.LETTERS, 1080f, 4 * 169f)
        val letters = g.keys.filter { it.key.kind == KeyKind.CHAR && it.key.text.length == 1 && it.key.text[0].isLetter() }
        return letters.associate { k ->
            val others = letters.filter { it !== k }.sortedBy {
                val dx = it.centerX - k.centerX
                val dy = it.centerY - k.centerY
                dx * dx + dy * dy
            }
            k.key.text[0] to (k.key.text + others.take(4).joinToString("") { it.key.text })
        }
    }

    /** The saver thread's counts; read after it has stopped. */
    private class Saves(val wrote: ArrayList<Long> = ArrayList(), var idle: Long = 0)

    private fun stats(ns: LongArray): String {
        if (ns.isEmpty()) return "none"
        ns.sort()
        fun at(p: Double) = ns[((ns.size - 1) * p).toInt()] / 1e6
        return "n %d, p50 %.3f ms, p99 %.3f ms, max %.3f ms".format(ns.size, at(0.5), at(0.99), ns.last() / 1e6)
    }

    private fun words(s: String) =
        Normalizer.normalize(s.lowercase(), Normalizer.Form.NFC).split(Regex("[^\\p{L}]+")).filter { it.isNotEmpty() }

    /** Canonical Telex, as taps.py writes it: marks as typed, ươ as `uow`, the tone key last. */
    private fun telex(word: String): String? {
        var tone = ""
        val base = StringBuilder()
        for (c in Normalizer.normalize(word, Normalizer.Form.NFD)) {
            when (c) {
                '́' -> tone = "s"
                '̀' -> tone = "f"
                '̉' -> tone = "r"
                '̃' -> tone = "x"
                '̣' -> tone = "j"
                else -> base.append(c)
            }
        }
        val b = Normalizer.normalize(base, Normalizer.Form.NFC)
        if (!b.matches(Regex("[a-zăâêôơưđ]+")) || b.contains(Regex("[fjwz]"))) return null
        val marks = mapOf('ă' to "aw", 'â' to "aa", 'ê' to "ee", 'ô' to "oo", 'ơ' to "ow", 'ư' to "uw", 'đ' to "dd")
        return b.replace("ươ", "uow").map { marks[it] ?: it.toString() }.joinToString("") + tone
    }

    private companion object {
        /** Saves with nothing new return in microseconds; longer ones are counted as writing. */
        const val SAVE_WROTE = 100_000L
        /** The space bar and the letters right above it, as the key chooser asks at its edge. */
        const val SPACE_AND_ABOVE = " vbn"
    }
}
