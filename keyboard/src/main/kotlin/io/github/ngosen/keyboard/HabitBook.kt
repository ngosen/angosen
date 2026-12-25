package io.github.ngosen.keyboard

/**
 * The touch habits of each way of typing. Chuẩn learns where a finger lands, the lift mode where
 * the finger chose its key, so each keeps its own: one would pull the other's keys off. One thumb
 * on keys kept to a side lands otherwise than two, so each side keeps its own too. Only the
 * habits of a mode once used are read or written, so the lift mode's are never touched while it
 * stays off. Chuẩn's keep the key they always had, so an upgrade keeps what was learned.
 */
class HabitBook(private val store: Store) {
    /** Where the habits are kept, by key. */
    interface Store {
        /** The text kept under [key], or null when there is none or it cannot be read. */
        fun read(key: String): String?

        fun write(key: String, value: String)
    }

    private val loaded = HashMap<String, TouchHabits>()
    private val changed = HashSet<String>()

    /** Whether the lift mode's habits are in use. */
    var lift = false
        private set

    /** The side the keys keep to, whose habits are in use. */
    var hand = KeyboardFit.Hand.BOTH
        private set

    /** Whether the habits in use are the floating board's, whose keys are smaller. */
    var floating = false
        private set

    /** Whether the habits in use are those of keys split in two halves. */
    var split = false
        private set

    /** The habits in use. */
    var habits: TouchHabits = load(key(false))
        private set

    /**
     * Uses the habits of the lift mode or of Chuẩn, with the keys on [hand]'s side [floating] or
     * [split], saving the ones left if they changed: the process may be killed before the keyboard hides again.
     * Whether the habits in use changed.
     */
    fun use(
        lift: Boolean,
        hand: KeyboardFit.Hand = KeyboardFit.Hand.BOTH,
        floating: Boolean = false,
        split: Boolean = false,
    ): Boolean {
        if (lift == this.lift && hand == this.hand && floating == this.floating && split == this.split) return false
        save()
        this.lift = lift
        this.hand = hand
        this.floating = floating
        this.split = split
        habits = load(key(lift, hand, floating, split))
        return true
    }

    /** The habits in use learned something. */
    fun changed() {
        changed += key(lift, hand, floating, split)
    }

    /** Writes the habits that changed since they were read or last saved. */
    fun save() {
        for (key in changed) store.write(key, loaded.getValue(key).encode())
        changed.clear()
    }

    /** Forgets every mode's habits held here; the store's copies are removed by whoever forgot. */
    fun forget() {
        for (h in loaded.values) h.forget()
        changed.clear()
    }

    // A damaged value must not stop the keyboard from starting.
    private fun load(key: String): TouchHabits = loaded.getOrPut(key) {
        runCatching { TouchHabits.decode(store.read(key) ?: "") }.getOrElse { TouchHabits() }
    }

    companion object {
        /** Chuẩn's habits, under the key they had before there were two modes. */
        const val CHUAN = "habits"

        /** The lift mode's habits. */
        const val LIFT = "habits-lift"

        /** Where the habits of [lift] or Chuẩn are kept, with the keys on [hand]'s side, [floating] or [split]. */
        fun key(
            lift: Boolean,
            hand: KeyboardFit.Hand = KeyboardFit.Hand.BOTH,
            floating: Boolean = false,
            split: Boolean = false,
        ): String {
            val mode = if (lift) LIFT else CHUAN
            if (floating) return "$mode-float"
            if (split) return "$mode-split"
            return if (hand == KeyboardFit.Hand.BOTH) mode else "$mode-${hand.id}"
        }

        /** Every key habits may be kept under, for forgetting them all. */
        val ALL_KEYS: List<String> = listOf(false, true).flatMap { lift ->
            KeyboardFit.Hand.entries.map { key(lift, it) } + key(lift, floating = true) + key(lift, split = true)
        }
    }
}
