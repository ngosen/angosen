package io.github.ngosen.keyboard

/** How the field being typed in treats the learned words; [core] is the value the core takes. */
enum class Learning(val core: Int) {
    /** The user switched learning off: nothing learned, and what was counted is dropped. */
    OFF(0),

    /**
     * A field that must not teach the store (passwords, private tabs, addresses): it learns
     * nothing and keeps what other fields counted, such as take-backs toward keeping a word.
     */
    FROZEN(1),
    LEARN(2),
    ;

    companion object {
        /** With the user's switch [on], a field learns where [here] says it may. */
        fun of(on: Boolean, here: Boolean): Learning = when {
            !on -> OFF
            here -> LEARN
            else -> FROZEN
        }
    }
}
