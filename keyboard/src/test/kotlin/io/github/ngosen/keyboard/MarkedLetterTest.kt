package io.github.ngosen.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Letters written with their mark by a held key. "|" is the caret. */
class MarkedLetterTest {
    private class TextField(marked: String) : Field {
        var caret = marked.indexOf('|')
        var text = marked.replace("|", "")
        val marked get() = text.take(caret) + "|" + text.drop(caret)

        override fun textBeforeCursor(length: Int) = text.take(caret).takeLast(length)
        override fun beforeCaret(length: Int) = BeforeCaret(caret, textBeforeCursor(length), false)

        override fun replace(delete: Int, text: String) {
            this.text = this.text.take(caret - delete) + text + this.text.drop(caret)
            caret += text.length - delete
        }

        override fun sendBackspace() = replace(1, "")
    }

    /** Adds letters, reads back any word but one with [unread], and knows no other key. */
    private class Engine(private val unread: Char) : WordEngine {
        private var word = ""
        private var commit = ""

        override fun newField() = reset()
        override fun key(codePoint: Int): Boolean {
            if (!Character.isLetter(codePoint)) {
                commit = word
                word = ""
                return false
            }
            word += codePoint.toChar()
            return true
        }

        override fun backspace(): Boolean { word = word.dropLast(1); return true }
        override fun enter() = false
        override fun preedit() = word
        override fun takeCommit() = commit.also { commit = "" }
        override fun takeDroppedWord() = ""
        override fun commitWord() { word = "" }
        override fun reset() { word = "" }
        override fun rebuild(before: String): String {
            val last = before.takeLastWhile(Char::isLetter)
            word = last.replace(unread, 'a')
            return last
        }
        override fun reopen(word: String) { this.word = word }
    }

    private val engine = Engine(unread = 'ä')

    private fun typed(marked: String, vararg keys: String, vietnamese: Boolean = true, held: Boolean = true): String {
        val field = TextField(marked)
        val composer = Composer(engine, field)
        composer.start(field.caret, vietnamese)
        for (k in keys) {
            if (held && k[0].code > 127) composer.letterBefore()
            composer.text(k)
        }
        return field.marked
    }

    @Test
    fun aMarkedLetterJoinsTheWordBeingTyped() {
        assertEquals("bán|", typed("|", "b", "á", "n"))
        assertEquals("bán", engine.preedit())
        assertEquals("đi|", typed("|", "đ", "i"))
        assertEquals("đi", engine.preedit())
    }

    @Test
    fun aToneOfTheHatBeforeTheCaretTakesItsPlace() {
        assertEquals("cấ|", typed("câ|", "ấ"))
        assertEquals("cầ|", typed("câ|", "ấ", "ầ"))
        assertEquals("Ấ|", typed("Â|", "ấ"))
        assertEquals("đườ|", typed("đươ|", "ờ"))
    }

    @Test
    fun anyOtherLetterGoesIn() {
        assertEquals("câắ|", typed("câ|", "ắ"))
        assertEquals("ươ|", typed("ư|", "ơ"))
        assertEquals("th|m", typed("t|m", "h"))
        assertEquals("thâ|m", typed("th|m", "â"))
    }

    @Test
    fun aHatInAWordTheEngineCannotReadIsStillReplaced() {
        assertEquals("äcấ|", typed("äcâ|", "ấ"))
        assertEquals("", engine.preedit())
    }

    @Test
    fun textTheEditorChangedIsNotReplaced() {
        val field = TextField("|")
        val composer = Composer(engine, field)
        composer.start(0, vietnamese = true)
        for (k in listOf("c", "â")) composer.text(k)
        field.text = "cx"
        assertNull(composer.letterBefore())
        composer.text("ấ")
        assertEquals("cxấ|", field.marked)
    }

    @Test
    fun theSameLetterFromAPhysicalKeyboardIsTyped() {
        assertEquals("câấ|", typed("câ|", "ấ", held = false))
        assertEquals("câấ|", typed("|", "c", "â", "ấ", held = false))
    }

    @Test
    fun englishAndPasswordsTakeTheLetterAsItIs() {
        assertEquals("câấ|", typed("câ|", "ấ", vietnamese = false))
    }

    @Test
    fun twoSpacesAfterAMarkedLetterStillEndTheSentence() {
        val field = TextField("|")
        val composer = Composer(engine, field)
        composer.start(0, vietnamese = true)
        composer.doubleSpacePeriod = true
        for (k in listOf("b", "ò", " ", " ")) composer.text(k)
        assertEquals("bò. |", field.marked)
    }

    @Test
    fun theLetterBeforeIsReadWhereTheCaretWent() {
        val field = TextField("câ|")
        val composer = Composer(engine, field)
        composer.start(field.caret, vietnamese = true)
        assertEquals('â', composer.letterBefore())
        composer.text("n")
        assertEquals('n', composer.letterBefore())
    }
}
