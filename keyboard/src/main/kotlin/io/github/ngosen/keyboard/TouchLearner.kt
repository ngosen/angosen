package io.github.ngosen.keyboard

/**
 * Collects where the keys of the word being typed were touched and teaches [habits] once the
 * word ends without a correction: only then is each touch known to belong to its key.
 */
class TouchLearner(private val habits: TouchHabits) {
    /** Off in password fields and where the app asks for no personalised learning. */
    var enabled = true
        set(value) {
            field = value
            if (!value) reset()
        }

    private val keys = ArrayList<String>()
    private val dx = ArrayList<Float>()
    private val dy = ArrayList<Float>()
    private var corrected = false

    /** A letter key [k] was typed by a touch at ([x], [y]); other keys are not learned. */
    fun letter(k: PlacedKey, x: Float, y: Float) {
        val t = k.key.text
        if (!enabled || corrected || k.key.kind != KeyKind.CHAR || t.length != 1 || !t[0].isLetter()) return
        // A run this long is not a word (a code, a key mash): drop it rather than keep growing.
        if (keys.size >= MAX_WORD) {
            corrected = true
            return
        }
        keys += t
        dx += (x - k.centerX) / (k.right - k.left)
        dy += (y - k.centerY) / (k.bottom - k.top)
    }

    /**
     * Backspace or a swapped alternate: the word was fixed by hand, so its touches may be wrong.
     * Before the word's first letter it deletes earlier text and says nothing about this word.
     */
    fun corrected() {
        if (keys.isNotEmpty()) corrected = true
    }

    /**
     * An alternate took the place of a letter of this word, its first one too: the touches of a
     * word fixed by hand may be wrong.
     */
    fun swapped() {
        corrected = true
    }

    /** Space or punctuation ended the word. Returns whether anything was learned. */
    fun wordEnded(): Boolean {
        val learn = enabled && !corrected && keys.isNotEmpty()
        if (learn) for (i in keys.indices) habits.learn(keys[i], dx[i], dy[i])
        reset()
        return learn
    }

    /** A new field, page or caret position, or forgotten habits: the word is not followed any more. */
    fun reset() {
        keys.clear()
        dx.clear()
        dy.clear()
        corrected = false
    }

    private companion object {
        const val MAX_WORD = 48
    }
}
