package io.github.ngosen.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Mark keys typed with the caret inside a word. "|" is the caret. */
class MarkInsideWordTest {
    private class TextField(marked: String) : Field {
        var caret = marked.indexOf('|')
        var text = marked.replace("|", "")
        var answersAfter = true
        var selected = false
        val marked get() = text.take(caret) + "|" + text.drop(caret)

        override fun textBeforeCursor(length: Int) = text.take(caret).takeLast(length)
        override fun textAfterCursor(length: Int) = if (answersAfter) text.drop(caret).take(length) else null
        override fun beforeCaret(length: Int) =
            BeforeCaret(caret, if (selected) "" else textBeforeCursor(length), selected)

        override fun replace(delete: Int, text: String) = replaceAround(delete, text, 0, "")

        override fun replaceAround(delete: Int, text: String, deleteAfter: Int, after: String) {
            this.text = this.text.take(caret - delete) + text + after + this.text.drop(caret + deleteAfter)
            caret += text.length - delete
        }

        override fun sendBackspace() = replace(1, "")
    }

    /** Answers as the real engine does for these words; any other letter is added. */
    private class Engine : WordEngine {
        private var word = ""
        private var commit = ""
        var rebuilds = 0
        private val marks = mapOf(
            "muốn" to 'f' to "muồn", "muồn" to 's' to "muốn", "mu" to 'f' to "mù",
            "bàn" to 's' to "bán", "bàn" to 'f' to "banf", "BÀN" to 's' to "BÁN",
            "việt" to 's' to "viết", "vi" to 's' to "ví", "vi" to 'j' to "vị", "việt" to 'j' to "viêtj",
            "toàn" to 's' to "toán", "toà" to 's' to "toá",
            "muon" to 'w' to "mươn", "mu" to 'w' to "mư",
            "cưới" to 'r' to "cuơir", "cư" to 'r' to "cử",
            "bứ" to 'x' to "bữ", "bức" to 'x' to "bưcx",
            "tên" to 'r' to "tển", "trai" to 'r' to "trải", "mốn" to 'f' to "mồn",
        )

        override fun newField() = reset()
        override fun key(codePoint: Int): Boolean {
            if (codePoint == ' '.code) {
                commit = word
                word = ""
                return false
            }
            word = peek(codePoint)
            return true
        }

        override fun peek(codePoint: Int) = marks[word to codePoint.toChar()] ?: (word + codePoint.toChar())
        override fun peekIn(word: String, codePoint: Int) =
            marks[word to codePoint.toChar()] ?: (word + codePoint.toChar())

        override fun backspace(): Boolean { word = word.dropLast(1); return true }
        override fun enter() = false
        override fun preedit() = word
        override fun takeCommit() = commit.also { commit = "" }
        override fun takeDroppedWord() = ""
        override fun commitWord() { commit = word; word = "" }
        override fun reset() { word = "" }
        override fun rebuild(before: String) = before.takeLastWhile(Char::isLetter).also { word = it; rebuilds++ }
        override fun reopen(word: String) { this.word = word }
    }

    private fun typed(marked: String, keys: String, set: TextField.() -> Unit = {}): String {
        val field = TextField(marked).apply(set)
        val composer = Composer(Engine(), field)
        composer.start(field.caret, vietnamese = true)
        for (k in keys) composer.text(k.toString())
        return field.marked
    }

    @Test
    fun aToneReplacesTheOneAfterTheCaret() {
        assertEquals("mu|ồn", typed("mu|ốn", "f"))
        assertEquals("vi|ết", typed("vi|ệt", "s"))
        assertEquals("b|án", typed("b|àn", "s"))
        assertEquals("B|ÁN", typed("B|ÀN", "s"))
    }

    @Test
    fun theLettersAroundTheWordStay() = assertEquals("anh mu|ồn đi", typed("anh mu|ốn đi", "f"))

    @Test
    fun anotherToneRightAfterReplacesItAgain() = assertEquals("mu|ốn", typed("mu|ốn", "fs"))

    @Test
    fun aMarkOnBothSidesOfTheCaret() = assertEquals("mư|ơn", typed("mu|on", "w"))

    @Test
    fun aMarkBeforeTheCaretStillWorks() = assertEquals("toá|n", typed("toà|n", "s"))

    @Test
    fun lettersTypedInsideTheWordCount() = assertEquals("mu|ồn", typed("m|ốn", "u" + "f"))

    @Test
    fun aToneTheWordHasOrCannotTakeChangesNothing() {
        assertEquals("b|àn", typed("b|àn", "f"))
        assertEquals("vi|ệt", typed("vi|ệt", "j"))
        assertEquals("cư|ới", typed("cư|ới", "r"))
    }

    @Test
    fun aToneOnlyTheLettersBeforeCanTakeGoesThere() = assertEquals("bữ|c", typed("bứ|c", "x"))

    @Test
    fun aKeyThatMarksNothingLeavesTheEngineAlone() {
        val engine = Engine()
        val field = TextField("mu|ốn")
        val composer = Composer(engine, field)
        composer.start(field.caret, vietnamese = true)
        composer.text("h")
        composer.text("1")
        assertEquals("muh1|ốn", field.marked)
        assertEquals(1, engine.rebuilds)
    }

    @Test
    fun marksWrittenApartAreLeftAlone() = assertEquals("bs|a\u0300n", typed("b|a\u0300n", "s"))

    @Test
    fun aLetterLeftOutStillGoesIn() {
        assertEquals("tr|ên", typed("t|ên", "r"))
        assertEquals("t|rải", typed("t|rai", "r"))
        assertEquals("cr|op", typed("c|op", "r"))
        assertEquals("muh|ốn", typed("mu|ốn", "h"))
    }

    @Test
    fun atTheEndOfAWordNothingChanges() {
        assertEquals("muồn|", typed("muốn|", "f"))
        assertEquals("muồn| đi", typed("muốn| đi", "f"))
    }

    @Test
    fun aNewWordTypedBeforeAnotherIsItsOwn() = assertEquals("mu mù|ốn", typed("mu |ốn", "muf"))

    @Test
    fun aWordTypedAfterAPastedSpaceIsItsOwn() {
        val field = TextField("mu|ốn")
        val composer = Composer(Engine(), field)
        composer.start(field.caret, vietnamese = true)
        composer.text("h")
        composer.paste(" ")
        for (k in "muf") composer.text(k.toString())
        assertEquals("muh mù|ốn", field.marked)
    }

    @Test
    fun anEditorThatDoesNotSayKeepsTheOldWay() {
        assertEquals("mù|ốn", typed("mu|ốn", "f") { answersAfter = false })
    }

    @Test
    fun noPreviewOfAMarkThatMayLandAfterTheCaret() {
        val field = TextField("mu|ốn")
        val composer = Composer(Engine(), field)
        composer.start(field.caret, vietnamese = true)
        composer.text("h")
        assertNull(composer.preview("f"))
    }
}
