package io.github.ngosen.keyboard

import java.util.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A field with a caret or a selection, whose reports wait until [report], as an editor's come late. */
private class CaretField(var text: String = "", var caret: Int = text.length) : Field {
    /** The selection goes from [caret] to here. */
    var end = caret
    private val due = ArrayDeque<Pair<Int, Int>>()

    override fun beforeCaret(length: Int) =
        if (end != caret) BeforeCaret(caret, "", selected = true) else BeforeCaret(caret, text.take(caret).takeLast(length))

    override fun textBeforeCursor(length: Int): CharSequence = text.take(caret).takeLast(length)
    override fun textAfterCursor(length: Int): CharSequence = text.drop(end).take(length)

    // As Android's: what is deleted lies outside the selection, and only text put in replaces it.
    override fun replace(delete: Int, text: String) {
        val from = maxOf(0, caret - delete)
        val selected = if (text.isEmpty()) this.text.substring(caret, end) else ""
        this.text = this.text.take(from) + text + selected + this.text.drop(end)
        caret = from + text.length
        end = caret + selected.length
        due += caret to end
    }

    /** Takes the selection, or a whole emoji. */
    override fun sendBackspace() {
        val from = if (end != caret || caret == 0) caret else text.offsetByCodePoints(caret, -1)
        text = text.take(from) + text.drop(end)
        move(from)
    }

    fun move(to: Int, until: Int = to) {
        caret = minOf(to, until).coerceIn(0, text.length)
        end = maxOf(to, until).coerceIn(0, text.length)
        due += caret to end
    }

    fun state() = Triple(text, caret, end)

    fun report(composer: Composer) {
        while (due.isNotEmpty()) due.removeFirst().let { (from, to) -> composer.selectionChanged(from, to) }
    }
}

class ComposerEnglishTest {
    private val list = EnglishWords(
        sequenceOf(
            "the\tsame", "you\tare", "thank\tyou", "to\tthe", "tomorrow\tnight", "google\tmaps", "maps\t", "don't\tknow",
            "help\t", "hello\t", "are\t", "night\t", "same\t", "know\t",
        ),
    )

    private fun composer(field: CaretField, english: Boolean = true, address: Boolean = false, takesMarks: Boolean = true) =
        Composer(EnglishEngine(), field, english = EnglishEngine().also { it.words = list }).also {
            it.address = address
            it.plainChosen = takesMarks && english
            it.start(field.caret, takesMarks && !english)
            it.suggesting = true
        }

    private fun Composer.type(field: CaretField, keys: String) {
        for (k in keys) {
            text(k.toString())
            field.report(this)
        }
    }

    @Test
    fun `offers words while typing and takes the one picked`() {
        val f = CaretField()
        val c = composer(f)
        c.type(f, "tom")
        assertEquals("tom", f.text)
        assertEquals(listOf("tomorrow"), c.suggestions)
        assertTrue(c.pick("tomorrow"))
        f.report(c)
        assertEquals("tomorrow ", f.text)
        assertEquals(listOf("night"), c.suggestions)
        assertTrue(c.pick("night"))
        assertEquals("tomorrow night ", f.text)
    }

    @Test
    fun `offers the word after a typed one, none at the start of a sentence`() {
        val f = CaretField()
        val c = composer(f)
        assertEquals(emptyList<String>(), c.suggestions)
        c.type(f, "thank ")
        assertEquals(listOf("you"), c.suggestions)
        c.type(f, "you. ")
        assertEquals(emptyList<String>(), c.suggestions)
    }

    @Test
    fun `a next word takes the capital Shift shows`() {
        val f = CaretField()
        val c = composer(f)
        c.type(f, "thank ")
        c.shift = Shift.Mode.ONCE
        assertEquals(listOf("You"), c.suggestions)
    }

    @Test
    fun `a closing mark after a pick takes its Space's place`() {
        val f = CaretField()
        val c = composer(f)
        c.type(f, "tom")
        c.pick("tomorrow")
        c.type(f, ", ")
        assertEquals("tomorrow, ", f.text)
        assertEquals(listOf("night"), c.suggestions)
    }

    @Test
    fun `a Space after a pick is the pick's own, the next one is typed`() {
        val f = CaretField()
        val c = composer(f)
        c.type(f, "tom")
        c.pick("tomorrow")
        c.type(f, " ")
        assertEquals("tomorrow ", f.text)
        assertEquals(listOf("night"), c.suggestions)
        c.type(f, " ")
        assertEquals("tomorrow  ", f.text)
    }

    @Test
    fun `two typed Spaces make no period`() {
        val f = CaretField()
        composer(f).type(f, "you  ")
        assertEquals("you  ", f.text)
    }

    @Test
    fun `Backspace after a pick opens the word and offers what was typed`() {
        val f = CaretField()
        val c = composer(f)
        c.type(f, "dont")
        assertTrue(c.pick("don't"))
        f.report(c)
        c.backspace()
        f.report(c)
        assertEquals("don't", f.text)
        assertEquals("dont", c.suggestions.first())
        assertTrue(c.pick("dont"))
        assertEquals("dont", f.text)
    }

    @Test
    fun `words are still offered after a letter is deleted`() {
        val f = CaretField()
        val c = composer(f)
        c.type(f, "tox")
        assertEquals(emptyList<String>(), c.suggestions)
        c.backspace()
        f.report(c)
        assertEquals("to", f.text)
        assertEquals(listOf("tomorrow"), c.suggestions)
    }

    @Test
    fun `text already in the field is read at the next key`() {
        val f = CaretField("thank y")
        val c = composer(f)
        c.type(f, "o")
        assertEquals(listOf("you"), c.suggestions)
        c.pick("you")
        assertEquals("thank you ", f.text)
    }

    @Test
    fun `nothing is offered inside a word`() {
        val f = CaretField("hello", 2)
        val c = composer(f)
        c.type(f, "l")
        assertEquals("helllo", f.text)
        assertEquals(emptyList<String>(), c.suggestions)
        assertFalse(c.pick("help"))
    }

    @Test
    fun `a mark typed inside a word leaves its rest without offers, a Space does not`() {
        val f = CaretField("hello", 2)
        val c = composer(f)
        c.type(f, "!t")
        assertEquals(emptyList<String>(), c.suggestions)
        c.type(f, " t")
        assertEquals("the", c.suggestions.first())
    }

    @Test
    fun `a next word waits for the Space before it`() {
        val f = CaretField()
        val c = composer(f)
        c.type(f, "thank,")
        assertEquals(emptyList<String>(), c.suggestions)
        c.type(f, " ")
        assertEquals(listOf("you"), c.suggestions)
    }

    @Test
    fun `nothing is offered inside a contraction, but is before a closing quote`() {
        for ((after, offered) in listOf("'ll" to false, "' " to true)) {
            val f = CaretField("to$after", 2)
            val c = composer(f)
            c.type(f, "m")
            assertEquals(after, offered, "tomorrow" in c.suggestions)
        }
    }

    @Test
    fun `nothing is offered for a key that replaces part of a word`() {
        for ((from, to) in listOf(1 to 3, 0 to 3, 3 to 5)) {
            val f = CaretField("hello")
            val c = composer(f)
            f.move(from, to)
            f.report(c)
            c.type(f, "t")
            assertEquals("$from..$to", emptyList<String>(), c.suggestions)
        }
        val f = CaretField("hello you")
        val c = composer(f)
        f.move(6, 9)
        f.report(c)
        c.type(f, "t")
        assertEquals("the", c.suggestions.first())
    }

    @Test
    fun `next words are offered again once the word is deleted`() {
        val f = CaretField()
        val c = composer(f)
        c.type(f, "thank y")
        c.backspace()
        f.report(c)
        assertEquals("thank ", f.text)
        assertEquals(listOf("you"), c.suggestions)
        assertTrue(c.pick("you"))
        assertEquals("thank you ", f.text)
    }

    @Test
    fun `a next word offered after a pick, a comma and a Space can be picked in either language`() {
        for (english in listOf(false, true)) {
            val f = CaretField()
            val c = Composer(EnglishEngine().also { it.words = list }, f, english = EnglishEngine().also { it.words = list })
            c.plainChosen = english
            c.start(0, !english)
            c.suggesting = true
            c.type(f, "tom")
            c.pick("tomorrow")
            c.type(f, ", ")
            assertTrue("english $english", c.pick("night"))
            assertEquals("tomorrow, night ", f.text)
        }
    }

    @Test
    fun `nothing is offered in what is no word`() {
        for (typed in listOf("3t", "a@t", "google.t", "#t", "http://t")) {
            val f = CaretField()
            val c = composer(f)
            c.type(f, typed)
            assertEquals(typed, emptyList<String>(), c.suggestions)
            c.type(f, " t")
            assertEquals(typed, "the", c.suggestions.first())
        }
    }

    @Test
    fun `an address field offers nothing`() {
        val f = CaretField()
        val c = composer(f, address = true)
        c.type(f, "goog")
        assertEquals(emptyList<String>(), c.suggestions)
    }

    @Test
    fun `a password field offers nothing, whatever the language`() {
        val f = CaretField()
        val c = composer(f, takesMarks = false)
        c.type(f, "tom")
        assertEquals(emptyList<String>(), c.suggestions)
        // The language key there leaves the field as it is.
        c.switchTo(false)
        c.type(f, "o")
        assertEquals(emptyList<String>(), c.suggestions)
        assertFalse(c.pick("tomorrow"))
    }

    @Test
    fun `turning words off stops the offers and keeps the text`() {
        val f = CaretField()
        val c = composer(f)
        c.type(f, "tom")
        c.offersWords = false
        assertEquals(emptyList<String>(), c.suggestions)
        c.type(f, "o")
        c.backspace()
        assertEquals("tom", f.text)
        c.offersWords = true
        f.report(c)
        c.type(f, "o")
        assertEquals(listOf("tomorrow"), c.suggestions)
    }

    @Test
    fun `a caret moved unreported gets no pick`() {
        val f = CaretField()
        val c = composer(f)
        c.type(f, "you tom")
        f.move(3)
        assertFalse(c.pick("tomorrow"))
        assertEquals("you tom", f.text)
    }

    @Test
    fun `switching language mid-word reads the word again`() {
        val f = CaretField()
        val c = composer(f, english = false)
        c.type(f, "tom")
        c.switchTo(false)
        c.type(f, "o")
        assertEquals("tomo", f.text)
        assertEquals(listOf("tomorrow"), c.suggestions)
    }

    @Test
    fun `keys write the same text with offers as without`() {
        val keys = "thetomyou'.,!?3@- \n".map { it.toString() } + listOf("é", ".com")
        for (seed in 0L until 4000L) {
            val r = Random(seed)
            val fields = List(2) { CaretField(if (seed % 3 == 0L) "hello 😀 you" else "") }
            val composers = fields.mapIndexed { i, f -> composer(f).also { it.offersWords = i == 0 } }
            val done = StringBuilder()
            repeat(40) {
                val what = r.nextInt(24)
                val key = keys[r.nextInt(keys.size)]
                val to = r.nextInt(fields[0].text.length + 1)
                val until = if (r.nextInt(3) == 0) r.nextInt(fields[0].text.length + 1) else to
                val late = r.nextInt(3) == 0
                done.append(
                    when {
                        what < 15 -> "[$key]"
                        what < 19 -> "<"
                        what == 19 -> "|$to..$until|"
                        what == 20 -> "{switch}"
                        what == 21 -> "{word}"
                        what == 22 -> "{$key held}"
                        else -> "{enter}"
                    },
                )
                fields.zip(composers).forEach { (f, c) ->
                    when {
                        what < 15 -> c.text(key)
                        what < 19 -> c.backspace()
                        what == 19 -> f.move(to, until)
                        what == 20 -> c.switchTo(!c.vietnamese)
                        what == 21 -> c.deleteWord()
                        what == 22 -> {
                            // Held long enough for every report to be in.
                            f.report(c)
                            c.text(key)
                            f.report(c)
                            c.swapLast("é")
                        }
                        else -> if (c.enter()) f.replace(0, "\n")
                    }
                    if (!late) f.report(c)
                }
                assertEquals("seed $seed: $done", fields[1].state(), fields[0].state())
            }
        }
    }

    @Test
    fun `fixing misspellings is set for Vietnamese while typing English`() {
        val told = mutableListOf<Boolean>()
        val vietnamese = object : WordEngine by EnglishEngine() {
            override fun setFixingMisspellings(on: Boolean) {
                told += on
            }
        }
        val f = CaretField()
        val c = Composer(vietnamese, f, english = EnglishEngine().also { it.words = list })
        c.plainChosen = true
        c.start(f.caret, false)
        c.suggesting = true
        c.fixesMisspellings = false
        assertEquals(listOf(false), told)
    }
}
