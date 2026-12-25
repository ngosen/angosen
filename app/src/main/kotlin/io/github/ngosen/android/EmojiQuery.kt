package io.github.ngosen.android

import io.github.ngosen.keyboard.BeforeCaret
import io.github.ngosen.keyboard.Composer
import io.github.ngosen.keyboard.Field
import io.github.ngosen.keyboard.Fixing
import io.github.ngosen.keyboard.Touch

/**
 * The words typed into the emoji search, kept here and not in the app's field. They go through
 * an engine of their own, so Telex or VNI work in the search as in the field ("cuowif" gives
 * "cười") and the word being typed in the field is left as it was. No suggestions, no guessing,
 * nothing learned.
 */
internal class EmojiQuery : AutoCloseable {
    private val text = StringBuilder()
    private val engine = CoreWord(Core.TELEX)

    private val field = object : Field {
        override fun textBeforeCursor(length: Int): CharSequence =
            text.substring(maxOf(0, text.length - length))

        override fun beforeCaret(length: Int) = BeforeCaret(text.length, textBeforeCursor(length).toString())

        override fun replace(delete: Int, text: String) {
            val t = this@EmojiQuery.text
            t.setLength(maxOf(0, t.length - delete))
            t.append(text)
        }

        override fun sendBackspace() {
            val t = text
            if (t.isEmpty()) return
            t.setLength(t.length - Character.charCount(t.codePointBefore(t.length)))
        }
    }

    private val composer = Composer(engine, field).apply { doubleSpacePeriod = false }

    /** [Composer.preview] for the query's own word. */
    fun preview(s: String) = composer.preview(s)

    /** [Composer.letterBefore] in the query. */
    fun letterBefore() = composer.letterBefore()

    val value: String get() = text.toString()

    /** Starts empty, typing as the field does: [method] is the engine's, [vietnamese] false for English. */
    fun start(method: Int, vietnamese: Boolean) {
        text.setLength(0)
        engine.setMethod(method)
        engine.setGuessing(false, Fixing.OFF)
        engine.setChanging(false)
        composer.start(0, vietnamese)
    }

    fun text(s: String, near: Touch) = after { composer.text(s, near) }

    // Nothing to delete: left alone, or the engine would lose track of the next key.
    fun backspace() {
        if (text.isNotEmpty()) after { composer.backspace() }
    }

    fun deleteWord() {
        if (text.isNotEmpty()) after { composer.deleteWord() }
    }

    /** English or Vietnamese, switched while searching. */
    fun switchTo(vietnamese: Boolean) = after { composer.switchTo(vietnamese) }

    fun swapLast(alt: String) = after { composer.swapLast(alt) }

    // The caret is always at the end, and no app reports it: report it as an app would after an
    // edit. A report with nothing edited would read as the caret moved and end the word.
    private fun after(edit: () -> Unit) {
        val before = value
        edit()
        if (value != before) composer.selectionChanged(text.length, text.length)
    }

    override fun close() = engine.close()
}
