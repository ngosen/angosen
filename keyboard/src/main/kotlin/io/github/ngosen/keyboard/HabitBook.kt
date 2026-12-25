package io.github.ngosen.keyboard

/**
 * The touch habits of each way of typing. Chuẩn learns where a finger lands, the lift mode where
 * the finger chose its key, so each keeps its own: one would pull the other's keys off. One thumb
 * on keys kept to a side lands otherwise than two, so each side keeps its own too, and so do a
 * screen held sideways and a wide one. Only the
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

    /** Where the habits in use are kept. */
    private var current = CHUAN

    /** The habits in use. */
    var habits: TouchHabits = load(current)
        private set

    /**
     * Uses the habits kept under [key] for this way of typing, saving the ones left if they
     * changed: the process may be killed before the keyboard hides again. Whether the habits in
     * use changed.
     */
    fun use(
        lift: Boolean,
        hand: KeyboardFit.Hand = KeyboardFit.Hand.BOTH,
        floating: Boolean = false,
        split: Boolean = false,
        landscape: Boolean = false,
        wide: Boolean = false,
    ): Boolean {
        val key = key(lift, hand, floating, split, landscape, wide)
        if (key == current) return false
        save()
        this.lift = lift
        current = key
        habits = load(key)
        return true
    }

    /** The habits in use learned something. */
    fun changed() {
        changed += current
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

        /** Set once the habits kept before screens were told apart have been given their screen. */
        const val SETTLED = "habits-screens"

        /** A key's touches kept from habits that may not fit: enough to help, few enough to be outgrown. */
        const val FEW = 40

        /**
         * Where the habits of [lift] or Chuẩn are kept, with the keys on [hand]'s side, [floating]
         * or [split], held in [landscape] or not, on a [wide] screen (a tablet, an unfolded phone).
         * Told apart only where the fingers are: the floating board is one size however the
         * screen is held, and keys keep to a side only on an upright phone. An upright phone's
         * habits, and a phone's split ones, keep the keys they had before screens were told apart.
         */
        fun key(
            lift: Boolean,
            hand: KeyboardFit.Hand = KeyboardFit.Hand.BOTH,
            floating: Boolean = false,
            split: Boolean = false,
            landscape: Boolean = false,
            wide: Boolean = false,
        ): String {
            val mode = if (lift) LIFT else CHUAN
            if (floating) return "$mode-float"
            if (!split && hand != KeyboardFit.Hand.BOTH) return "$mode-${hand.id}"
            val keys = if (split) "$mode-split" else mode
            return when {
                wide && landscape -> "$keys-wide-land"
                wide -> "$keys-wide"
                // A phone's keys split only held sideways: nothing to tell apart.
                landscape && !split -> "$keys-land"
                else -> keys
            }
        }

        /** Every key habits may be kept under, for forgetting them all. */
        val ALL_KEYS: List<String> = listOf(false, true).flatMap { lift ->
            KeyboardFit.Hand.entries.map { key(lift, it) } + key(lift, floating = true) +
                listOf(false, true).flatMap { split ->
                    listOf(false, true).flatMap { wide ->
                        listOf(false, true).map { key(lift, split = split, landscape = it, wide = wide) }
                    }
                }
        }.distinct()

        /**
         * Once, before the first [HabitBook] on [store]: habits a [wide] screen learned while all
         * screens shared a key start both of its ways of holding, as few touches, since the two
         * are mixed in them. A phone's stay where they are.
         */
        fun settle(store: Store, wide: Boolean) {
            if (store.read(SETTLED) != null) return
            if (wide) {
                for (lift in listOf(false, true)) for (split in listOf(false, true)) {
                    val old = key(lift, split = split)
                    val habits = TouchHabits.decode(store.read(old) ?: continue)
                    // Emptied by a move cut short before it was marked done.
                    if (habits.isEmpty()) continue
                    for (landscape in listOf(false, true)) {
                        store.write(key(lift, split = split, landscape = landscape, wide = true), habits.capped(FEW).encode())
                    }
                    store.write(old, TouchHabits().encode())
                }
            }
            store.write(SETTLED, "1")
        }
    }
}
