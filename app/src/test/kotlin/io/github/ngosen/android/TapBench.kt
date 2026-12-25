package io.github.ngosen.android

import io.github.ngosen.keyboard.AutoCaps
import io.github.ngosen.keyboard.BeforeCaret
import io.github.ngosen.keyboard.Composer
import io.github.ngosen.keyboard.Field
import io.github.ngosen.keyboard.Fixing
import io.github.ngosen.keyboard.Geometry
import io.github.ngosen.keyboard.KeyChooser
import io.github.ngosen.keyboard.KeyKind
import io.github.ngosen.keyboard.Layouts
import io.github.ngosen.keyboard.Learning
import io.github.ngosen.keyboard.PlacedKey
import io.github.ngosen.keyboard.Presses
import io.github.ngosen.keyboard.Shift
import io.github.ngosen.keyboard.Timers
import io.github.ngosen.keyboard.Touch
import io.github.ngosen.keyboard.TouchHabits
import io.github.ngosen.keyboard.TouchLearner
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * The sloppy-tap bench: types the sentences of tools/tap-bench through the keyboard's own key
 * chooser, touch learner and composer, with the real core built for this machine. Only the
 * finger is simulated. Run it with tools/tap-bench/run.sh; skipped otherwise.
 *
 * Both sides type as the app does with its default settings ([TypingSetup], the lift mode, capitals
 * at sentence starts, the chat shorthand), so the bench measures what users get. Each `ngosen.bench`
 * switch below turns one part off or changes it, for comparing: `fixes=off` (no word changes),
 * `wide=off`, `marks=off` (no added marks), `misspellings=off`,
 * `choosing=off` (no slip choices), `moving=off` (keys
 * stay on their side of a Space), `lift=off`, `caps=off`, `shorthand=off`, `fixing=cautious|medium|strong`,
 * `slip=<margin>|off` and `offer=<margin>|off`. Deliberately not as the app: the store learns
 * nothing while typing (see `teach`), so a run does not depend on the order of its sentences.
 * The slip choices the strip would show go to `NAME.choices.tsv`.
 *
 * `ngosen.bench.habits` says what the finger habits learn: `fixed` (default) as when the user
 * fixes every key that came out wrong, so no touch on a wrong key is learned (also when the core
 * repaired the word, which a user would not have fixed); `all` as when nothing is ever fixed;
 * `off` for none. The baseline has no key chooser and so passes no near letters, so a word
 * changed only on one side measures the chooser and the touch-informed fixes together. Offers
 * of a fix once the next word ends go to `NAME.offers.tsv` with the field as it then was, and
 * none is taken.
 *
 * `ngosen.bench.learn` lists tap files typed first, as practice: the habits learn from them, then
 * the `taps` files are typed with the habits learned and frozen, named `…-tested`, so a test
 * measures what was learned and not the practice typing. Without it each tap file learns on its
 * own as it is typed. Two more modes act like a user while learning: `real` fixes a letter that
 * came out wrong right away, with Backspace and the letter meant, as often as
 * `ngosen.bench.fixRate` says (default 1); with `ngosen.bench.falseFixRate` (default 0) it also
 * erases a right letter typed off its core and types the letter nearest the touch instead, as a
 * user who changed their mind. Only a key that added its letter is fixed, so one Backspace takes
 * it back, and the fix is typed in the middle of the key. `labels` does the same and also teaches each erased touch to the
 * letter typed after it, where the touch lies in that key grown by 0.15 of a key and in no other
 * key's core. `ngosen.bench.fixSeed` (default 1) seeds those draws. A practice file writes only
 * `NAME.keys.txt`, counting the keys typed first, and `NAME.fixes.txt`; its words are not scored.
 *
 * Every sentence is also typed with the key under the finger, through its own composer and core,
 * as the baseline. Writes, per taps file, `<name>.run.tsv` (keys under the finger, keys chosen,
 * the baseline's text, the field's text) for taps.py to score by word, and `<name>.keys.txt` with
 * counts per tap.
 *
 * The outputs copy the keys and text of their inputs: text a person wrote is for measuring on
 * this machine only, its tap files and outputs kept out of the repository (taps.py).
 */
class TapBench {
    private fun prop(name: String): String? = System.getProperty("ngosen.bench.$name")

    // The chat shorthand the core ships, counting in a folder of the bench's own.
    private var shorthand = 0L

    @Test
    fun typeTheTapFiles() {
        val taps = prop("taps")
        assumeTrue("tap bench not requested", taps != null)
        val out = File(prop("out")!!).apply { mkdirs() }
        val lists = CoreLists(File(prop("english")!!).readBytes(), File(prop("keep")!!).readBytes())
        // The store learns nothing here but needs a folder: one of its own, made and removed here.
        val dir = Files.createTempDirectory("ngosen-tap-bench").toFile()
        try {
            val store = CoreStore.open(File(prop("names")!!).readBytes(), dir) { File(prop("table")!!).inputStream() }
                ?: error("the table did not open")
            try {
                shorthand = Core.openShorthand(File(dir, "chat-shorthand").path)
                prop("probe")?.let { probe(File(it), File(out, "probe.txt"), lists, store) }
                // Sentences typed right with learning on, then frozen: what the store learns from a
                // user's own typing, measured apart from the finger habits.
                prop("teach")?.takeIf { it.isNotEmpty() }?.let {
                    store.setLearning(Learning.LEARN)
                    teach(File(it), lists, store)
                    store.setLearning(Learning.FROZEN)
                }
                val practice = files(prop("learn"))
                // Learned once and kept for every test file; without practice each file learns alone.
                val learned = if (practice.isEmpty()) null else TouchHabits()
                // One draw sequence through every practice file, so file boundaries pick no fixes.
                val draws = java.util.Random(prop("fixSeed")?.toLong() ?: 1L)
                for (f in practice) practise(f, out, lists, store, learned!!, draws)
                for (f in files(taps)) run(f, out, lists, store, learned)
            } finally {
                store.close()
            }
        } finally {
            lists.close()
            dir.deleteRecursively()
        }
    }

    /**
     * For each line `typed<TAB>letters` of [file]: the core's score for each letter after the keys
     * typed, and the word each letter would show.
     */
    private fun probe(file: File, out: File, lists: CoreLists, store: CoreStore) {
        out.printWriter().use { w ->
            for (line in file.readLines().filter { it.isNotBlank() }) {
                val (typed, letters) = line.split('\t')
                var before = ""
                val scores = Typist(lists, store, null).use { t ->
                    t.start()
                    for (c in typed) t.composer.text(c.toString())
                    before = t.engine.preedit()
                    t.composer.rankKeys(letters.map { it.toString() })
                }
                val shown = letters.map { c ->
                    Typist(lists, store, null).use { t ->
                        t.start()
                        for (k in typed + c) t.composer.text(k.toString())
                        t.engine.preedit()
                    }
                }
                w.println("$typed [$before] | " + letters.indices.joinToString("  ") { "${letters[it]}=%.4g→${shown[it]}".format(scores?.get(it)) })
            }
        }
    }

    /** Types each sentence of [file] key by key in the middle of its keys, then Enter, so the store learns it. */
    private fun teach(file: File, lists: CoreLists, store: CoreStore) {
        Typist(lists, store, null).use { typist ->
            setUp(typist, null)
            // Taught as typed: a fix would teach a word the sentence does not have.
            typist.composer.changing = false
            for (s in read(file)) {
                // Taps drawn with MISS, EXTRA or SWAP no longer spell the sentence: centring them
                // would teach the slips.
                // Compared key for key: an edit key such as Backspace would change the text taught.
                require(s.taps.joinToString("") { it.key }.trimEnd() == s.keys.trimEnd()) {
                    "${file.name}: taps differ from the sentence's keys; teach from taps drawn without MISS, EXTRA or SWAP"
                }
                typist.start()
                for (t in s.taps) {
                    val meant = g.keys.first { symbol(it) == t.key }
                    typist.tap(meant.centerX, meant.centerY)
                    typist.reportCaret()
                }
                typist.composer.enter()
            }
            typist.start()
        }
    }

    private fun files(list: String?) = list.orEmpty().split(',').filter { it.isNotEmpty() }.map(::File)

    private class Sentence(val words: List<String>, val keys: String = "", val taps: MutableList<Tap> = mutableListOf())

    private class Tap(val key: String, val dx: Float, val dy: Float)

    private fun read(file: File): List<Sentence> {
        val sentences = mutableListOf<Sentence>()
        for (line in file.readLines()) {
            val parts = line.split('\t')
            when (parts[0]) {
                "s" -> sentences += Sentence(parts[1].split(' '), parts.getOrElse(2) { "" })
                "t" -> sentences.last().taps += Tap(parts[1], parts[2].toFloat(), parts[3].toFloat())
            }
        }
        return sentences
    }

    /**
     * A keyboard being typed on: its own engine, field and composer, and what it learns. Its keys
     * go through the keyboard's own [Presses], each tap landing and lifting before the next.
     */
    private class Typist(lists: CoreLists, store: CoreStore, val learner: TouchLearner?, val shorthand: Long = 0L) : AutoCloseable {
        val field = BenchField()

        /** Capitals at sentence starts, as a chat field asks for them. */
        var autoCaps = false
        val engine = CoreWord(Core.TELEX).apply {
            setLists(lists)
            setStore(store)
        }
        val composer = Composer(engine, field)

        // A steady four taps a second; only Shift's double tap reads the clock.
        private val timers = object : Timers {
            var ms = 0L

            override fun now() = ms

            // Every tap lifts before the next, which cancels what its press started.
            override fun post(action: Runnable, delayMs: Long) = Unit

            override fun cancel(action: Runnable) = Unit
        }

        val presses = Presses(Shift(), timers, object : Presses.Output {
            override fun text(text: String, near: Touch) = composer.text(text, near)

            override fun swap(alt: String) {
                composer.swapLast(alt)
            }

            override fun backspace() = composer.backspace()

            // In a field with no action key, as most chat boxes are, the app gets a new line.
            override fun enter() {
                if (composer.enter()) field.newLine()
            }

            override fun enterHeld() = false

            override fun switchLanguage() = Unit

            // The keyboard would show another page and stop following the word; the bench stays
            // on the letters, as its taps are drawn there, so later taps of the word still type letters.
            override fun page(kind: KeyKind) {
                learner?.reset()
            }

            override fun feel(long: Boolean) = Unit

            override fun pressed(k: PlacedKey, label: String) = Unit

            override fun lifted(k: PlacedKey, held: Boolean) = Unit

            override fun alternatesOpened() = Unit

            override fun alternatesChanged() = Unit

            override fun learned() = Unit
        }, 0f).apply {
            letters = Layouts.LETTERS
            learner = this@Typist.learner
        }

        fun start() {
            field.clear()
            composer.start(0, vietnamese = true)
            learner?.reset()
            // A new field: a Shift tapped at the end of the last sentence does not carry over.
            with(presses.shift) {
                autoCapitalize(false)
                if (active) tap(timers.now())
            }
            capitalize()
        }

        /** Shift as the app sets it after each edit, from the text before the caret. */
        private fun capitalize() {
            if (autoCaps) presses.shift.autoCapitalize(AutoCaps.here(CHAT_FIELD, field.text, field.text.length))
        }

        /** One tap at ([x], [y]): the key it pressed. */
        fun tap(x: Float, y: Float): PlacedKey {
            val k = presses.press(0, x, y)!!
            presses.lift(0, x, y)
            timers.ms += TAP_MS
            return k
        }

        /** The caret reports the editor sends after its edits, in order, once the key is handled. */
        fun reportCaret() {
            while (field.moves.isNotEmpty()) {
                val at = field.moves.removeFirst()
                composer.selectionChanged(at, at)
            }
            capitalize()
        }

        override fun close() = engine.close()

        private companion object {
            const val TAP_MS = 250L

            // A chat box: text that capitalizes sentences (InputType's class text and cap sentences).
            const val CHAT_FIELD = 0x00000001 or 0x00004000
        }
    }

    // 108 px per letter key across and 169 px per row, as measured on the emulator, so the
    // offsets taps.py draws in pixels mean the same here.
    private val g = Geometry(Layouts.LETTERS, 1080f, 4 * 169f)
    private val mode get() = prop("habits") ?: "fixed"
    private val words get() = prop("words") != "off"

    // Overrides for tuning; the defaults are KeyChooser's own.
    private val core get() = prop("core")?.toFloat()

    private fun chooser(habits: TouchHabits): KeyChooser {
        val floor = prop("floor")?.toDouble()
        val core = core
        return when {
            floor != null && core != null -> KeyChooser(habits, floor, core)
            floor != null -> KeyChooser(habits, floor = floor)
            core != null -> KeyChooser(habits, wordCore = core)
            else -> KeyChooser(habits)
        }
    }

    private fun off(name: String) = prop(name) == "off"

    /** A margin switch's value: null for `off`. */
    private fun margin(name: String): Double? = prop(name)?.takeIf { it != "off" }?.toDouble()

    /** Sets [t] up as the app types; [chooser] null for the baseline, which types the key under the finger. */
    private fun setUp(t: Typist, chooser: KeyChooser?) {
        val fixing = prop("fixing")?.let { id ->
            requireNotNull(Fixing.entries.firstOrNull { it.id == id }) { "no fixing level $id" }
        }
        TypingSetup(
            // On, though new installs start with it off: runs stay comparable with the earlier ones.
            addsMarks = !off("marks"),
            fixing = fixing ?: Fixing.fromId(null),
            fixMisspellings = !off("misspellings") && !off("fixes"),
            changes = !off("fixes"),
            shorthand = if (off("shorthand") || !TypingSetup.CHAT_SHORTHAND) 0L else t.shorthand,
        ).applyTo(t.engine, t.composer)
        if (off("wide")) t.engine.setWideFixing(false)
        if (off("choosing")) t.engine.setSlipChoosing(false)
        if (off("moving")) {
            t.engine.setMovingSlippedKeys(false)
            t.engine.setMovingKeysAtOnce(false)
        }
        prop("slip")?.let { t.engine.setSlipFixing(margin("slip")) }
        prop("offer")?.let { t.engine.setSlipOffering(margin("offer")) }
        t.autoCaps = !off("caps")
        t.presses.onLift = !off("lift")
        t.presses.geometry = g
        if (chooser == null) return
        t.presses.chooser = chooser
        if (words) t.presses.rankKeys = t.composer::rankKeys
    }

    /**
     * Types [file] as practice into [habits], acting as a user would ([mode] `real` or `labels`):
     * fixing slips at once, and changing their mind as often as asked. Other modes learn as [run].
     */
    private fun practise(file: File, out: File, lists: CoreLists, store: CoreStore, habits: TouchHabits, draws: java.util.Random) {
        val mode = mode
        val acts = mode == "real" || mode == "labels"
        val fixRate = prop("fixRate")?.toDouble() ?: 1.0
        val falseFixRate = prop("falseFixRate")?.toDouble() ?: 0.0
        val counts = Counts(core ?: 0.7f)
        var fixed = 0
        var changedMind = 0
        var labelled = 0
        var notOneKey = 0
        var missed = 0
        val name = file.name.removeSuffix(".tsv") + "-" + mode + (if (words) "" else "-nowords") + "-practice" + (prop("tag")?.let { "-$it" } ?: "")
        val backspace = g.keys.first { it.key.kind == KeyKind.BACKSPACE }
        Typist(lists, store, TouchLearner(habits).apply { enabled = mode != "off" }).use { typist ->
            setUp(typist, chooser(habits))
            for (s in read(file)) {
                typist.start()
                for (t in s.taps) {
                    val meant = g.keys.first { symbol(it) == t.key }
                    val x = (meant.centerX + t.dx).coerceIn(0f, g.width - 1)
                    val y = (meant.centerY + t.dy).coerceIn(0f, g.height - 1)
                    val before = typist.engine.preedit()
                    val k = typist.tap(x, y)
                    counts.add(meant, g.keyAt(x, y), k, x, y)
                    typist.reportCaret()
                    if (!acts) {
                        if (mode == "fixed" && k !== meant) typist.learner?.corrected()
                        continue
                    }
                    if (!letter(meant) || !letter(k)) continue
                    // One Backspace takes back only a key that added its letter: one that rewrote
                    // the word (Telex `a` after `a` makes `â`) would take more, so it is left.
                    if (!typist.engine.preedit().equals(before + k.key.text, ignoreCase = true)) {
                        if (k !== meant) notOneKey++
                        continue
                    }
                    val instead = when {
                        k !== meant && draws.nextDouble() < fixRate -> meant
                        k === meant && !inCore(meant, x, y, core ?: WORD_CORE) && draws.nextDouble() < falseFixRate ->
                            nearestOther(meant, x, y)
                        else -> continue
                    }
                    typist.tap(backspace.centerX, backspace.centerY)
                    typist.reportCaret()
                    // What the key should make of the word now, a tone key's mark included.
                    val expected = if (typist.engine.preedit() == before) typist.engine.peek(instead.key.text.codePointAt(0)) else null
                    // Retyped with care, in the middle of the key, which always types it.
                    val again = typist.tap(instead.centerX, instead.centerY)
                    typist.reportCaret()
                    // Caps Lock types the capital the preview does not show.
                    if (again !== instead || expected == null || !typist.engine.preedit().equals(expected, ignoreCase = true)) {
                        missed++
                        continue
                    }
                    if (instead === meant) fixed++ else changedMind++
                    if (mode == "labels" && slipLabel(instead, x, y)) {
                        habits.learn(instead.key.text, (x - instead.centerX) / (instead.right - instead.left), (y - instead.centerY) / (instead.bottom - instead.top))
                        labelled++
                    }
                }
                typist.composer.leave()
            }
        }
        File(out, "$name.keys.txt").writeText(counts.report())
        File(out, "$name.fixes.txt").writeText(
            "slips fixed $fixed\nright letters changed (changed mind) $changedMind\nlabels taught $labelled\n" +
                "slips left: not one key for Backspace $notOneKey\nfixes that did not come out as meant $missed\n",
        )
    }

    // A touch the step-3 rule would teach to [k]: in [k] grown by 0.15 of a key, in no other key's core.
    private fun slipLabel(k: PlacedKey, x: Float, y: Float): Boolean {
        val w = (k.right - k.left) * LABEL_GROW
        val h = (k.bottom - k.top) * LABEL_GROW
        if (x < k.left - w || x >= k.right + w || y < k.top - h || y >= k.bottom + h) return false
        return g.keys.none { it !== k && inCore(it, x, y, core ?: WORD_CORE) }
    }

    private fun letter(k: PlacedKey) = k.key.kind == KeyKind.CHAR && k.key.text[0].isLetter()

    private fun inCore(k: PlacedKey, x: Float, y: Float, core: Float): Boolean {
        val mx = (k.right - k.left) * (1 - core) / 2
        val my = (k.bottom - k.top) * (1 - core) / 2
        return x >= k.left + mx && x < k.right - mx && y >= k.top + my && y < k.bottom - my
    }

    private fun nearestOther(k: PlacedKey, x: Float, y: Float) =
        g.keys.filter { it !== k && letter(it) }.minBy { it.distanceSquared(x, y) }

    private fun run(file: File, out: File, lists: CoreLists, store: CoreStore, learned: TouchHabits?) {
        val habits = learned ?: TouchHabits()
        val tested = learned != null
        val mode = mode
        require(tested || mode != "real" && mode != "labels") { "$mode acts only in practice: set ngosen.bench.learn" }
        val chooser = chooser(habits)
        val counts = Counts(core ?: 0.7f)
        val name = file.name.removeSuffix(".tsv") + "-" + mode + (if (words) "" else "-nowords") +
            (if (tested) "-tested" else "") + (prop("tag")?.let { "-$it" } ?: "")
        // The baseline types the key under the finger through the same composer and core, so a
        // word's change between the two is the chooser's doing alone.
        Typist(lists, store, null, shorthand).use { base ->
            // A test types with what practice learned, as it was.
            Typist(lists, store, TouchLearner(habits).apply { enabled = mode != "off" && !tested }, shorthand).use { typist ->
                // Both sides as the app would type, so a word Đoán dấu changes in both is no rescue.
                setUp(base, null)
                setUp(typist, chooser)
                val offers = File(out, "$name.offers.tsv").printWriter()
                offers.println("# sentence\tword offered for\tfix\tfield then")
                val choices = File(out, "$name.choices.tsv").printWriter()
                choices.println("# sentence\ttext the choices replace\twords offered\tfield then")
                File(out, "$name.run.tsv").printWriter().use { w ->
                    w.println("# sentence\tkeys under the finger\tkeys chosen\tbaseline field\tfield")
                    for ((i, s) in read(file).withIndex()) {
                        base.start()
                        typist.start()
                        val raw = StringBuilder()
                        val chosen = StringBuilder()
                        var lastOffer: Composer.Offer? = null
                        var lastChoices: List<Pair<String, String>> = emptyList()
                        for (t in s.taps) {
                            val meant = g.keys.first { symbol(it) == t.key }
                            val x = (meant.centerX + t.dx).coerceIn(0f, g.width - 1)
                            val y = (meant.centerY + t.dy).coerceIn(0f, g.height - 1)
                            val under = base.tap(x, y)
                            val k = typist.tap(x, y)
                            counts.add(meant, under, k, x, y)
                            raw.append(symbol(under))
                            chosen.append(symbol(k))
                            base.reportCaret()
                            typist.reportCaret()
                            val offer = typist.composer.offer
                            if (offer != null && offer !== lastOffer) {
                                offers.println("$i\t${offer.was}\t${offer.made}\t${clean(typist.field.text)}")
                            }
                            lastOffer = offer
                            // One row per set of choices, as for offers.
                            val offered = typist.engine.slipChoices()
                            if (offered.isNotEmpty() && offered != lastChoices) {
                                val words = offered.joinToString(",") { it.second.trim() }
                                choices.println("$i\t${offered.first().first.trim()}\t$words\t${clean(typist.field.text)}")
                            }
                            lastChoices = offered
                            // A user who fixes what came out wrong leaves no wrong touch to learn.
                            if (mode == "fixed" && k !== meant) typist.learner?.corrected()
                        }
                        base.composer.leave()
                        typist.composer.leave()
                        w.println("$i\t$raw\t$chosen\t${clean(base.field.text)}\t${clean(typist.field.text)}")
                    }
                }
                offers.close()
                choices.close()
            }
        }
        File(out, "$name.keys.txt").writeText(counts.report())
    }

    private companion object {
        // KeyChooser's word core: the middle of a key a touch always types.
        const val WORD_CORE = 0.7f

        // How far past a key the step-3 rule takes a touch as a slip toward it.
        const val LABEL_GROW = 0.15f
    }

    // A new line from Enter separates words as a space would; the file keeps one line a sentence.
    private fun clean(text: String) = text.replace('\n', ' ').replace('\t', ' ')

    private fun symbol(k: PlacedKey) = when (k.key.kind) {
        KeyKind.CHAR -> k.key.text
        KeyKind.SPACE -> " "
        KeyKind.BACKSPACE -> "<"
        KeyKind.SHIFT -> "^"
        KeyKind.ENTER -> "|"
        else -> "#"
    }

    private class Counts(val core: Float) {
        var taps = 0
        var rawWrong = 0
        var chosenWrong = 0
        var rescued = 0
        var spoiled = 0
        var atRisk = 0
        var reachable = 0

        // Slips between a letter and the space bar, under the finger and chosen.
        var spaceAsLetter = 0
        var letterAsSpace = 0
        var chosenSpaceAsLetter = 0
        var chosenLetterAsSpace = 0
        var pageKeys = 0

        fun add(meant: PlacedKey, under: PlacedKey, chosen: PlacedKey, x: Float, y: Float) {
            taps++
            if (under !== meant) rawWrong++
            if (chosen !== meant) chosenWrong++
            if (under !== meant && chosen === meant) rescued++
            if (under === meant && chosen !== meant) spoiled++
            if (chosen.key.kind !in TYPED) pageKeys++
            if (meant.key.kind == KeyKind.SPACE && letter(under)) spaceAsLetter++
            if (letter(meant) && under.key.kind == KeyKind.SPACE) letterAsSpace++
            if (meant.key.kind == KeyKind.SPACE && letter(chosen)) chosenSpaceAsLetter++
            if (letter(meant) && chosen.key.kind == KeyKind.SPACE) chosenLetterAsSpace++
            if (!letter(meant)) return
            if (under === meant && !inCore(meant, x, y)) atRisk++
            // A wrong letter the chooser could still fix: off its core, the meant key within reach.
            if (under !== meant && letter(under) && !inCore(under, x, y) && inReach(meant, x, y)) reachable++
        }

        private fun letter(k: PlacedKey) = k.key.kind == KeyKind.CHAR && k.key.text[0].isLetter()

        // The key chooser moves only touches on letters outside the middle of the key.
        private fun inCore(k: PlacedKey, x: Float, y: Float): Boolean {
            val mx = (k.right - k.left) * (1 - core) / 2
            val my = (k.bottom - k.top) * (1 - core) / 2
            return x >= k.left + mx && x < k.right - mx && y >= k.top + my && y < k.bottom - my
        }

        // KeyChooser's REACH, half a key, with no habits.
        private fun inReach(k: PlacedKey, x: Float, y: Float): Boolean {
            val dx = maxOf(k.left - x, 0f, x - k.right) / (k.right - k.left)
            val dy = maxOf(k.top - y, 0f, y - k.bottom) / (k.bottom - k.top)
            return dx <= 0.5f && dy <= 0.5f
        }

        fun report() = buildString {
            appendLine("taps $taps")
            appendLine("key errors: under the finger $rawWrong, chosen $chosenWrong")
            appendLine("taps rescued $rescued; right key under the finger but changed $spoiled")
            appendLine("right letter under the finger outside its core (at risk of a change) $atRisk")
            appendLine("wrong letter under the finger outside its core, the right one in reach (can be fixed) $reachable")
            appendLine("page or Shift keys chosen (the bench stays on the letters) $pageKeys")
            appendLine("space typed as a letter: under the finger $spaceAsLetter, chosen $chosenSpaceAsLetter")
            appendLine("letter typed as space: under the finger $letterAsSpace, chosen $chosenLetterAsSpace")
        }

        private companion object {
            val TYPED = setOf(KeyKind.CHAR, KeyKind.SPACE, KeyKind.BACKSPACE, KeyKind.ENTER)
        }
    }

    /**
     * A field that holds its text and answers like a well-behaved editor, which reports the caret
     * after each edit, later than the edit itself.
     */
    private class BenchField : Field {
        var text = ""
        val moves = ArrayDeque<Int>()

        override fun textBeforeCursor(length: Int): CharSequence = text.takeLast(length)

        override fun beforeCaret(length: Int) = BeforeCaret(text.length, text.takeLast(length))

        // The last caret reported; an edit that leaves it in place is not reported, as on Android.
        private var reported = 0

        override fun replace(delete: Int, text: String) {
            this.text = this.text.dropLast(delete) + text
            moved()
        }

        override fun sendBackspace() {
            text = text.dropLast(1)
            moved()
        }

        /** The new line the app puts in after Enter. */
        fun newLine() {
            text += "\n"
            moved()
        }

        fun clear() {
            text = ""
            moves.clear()
            reported = 0
        }

        private fun moved() {
            if (text.length == reported) return
            reported = text.length
            moves.addLast(reported)
        }
    }
}
