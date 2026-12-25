package io.github.ngosen.keyboard

/** A saved setting: its name in storage, what it holds, and whether a backup carries it. */
data class SettingKey(val name: String, val kind: Kind, val goes: Goes) {
    enum class Kind { FLAG, NUMBER, FRACTION, TEXT }

    enum class Goes {
        /** To any phone. */
        ANYWHERE,

        /** Only to a phone of the same model: it fits this screen or the way this phone is held. */
        SAME_MODEL,

        /** Nowhere as a setting of its own. */
        NOWHERE,
    }
}
