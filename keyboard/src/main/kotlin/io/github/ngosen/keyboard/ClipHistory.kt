package io.github.ngosen.keyboard

/**
 * Text and pictures the user copied lately, newest first, and the texts the user pinned. Recent
 * copies are kept in memory only, a picture's file by whoever listens to [onChanged], and go once they are [keepMillis] old, by default an hour, as Android clears
 * its own clipboard; pinned ones stay until unpinned, and [onPinnedChanged] hands them to whoever
 * stores them. [now] is a clock that only moves forward (the device's time since boot).
 */
class ClipHistory(
    private val now: () -> Long,
    keepMillis: Long = HOUR,
    private val max: Int = MAX_CLIPS,
) {
    /**
     * A copied picture: the file [id] stands for, its [mime] type, and the [digest] of its bytes,
     * by which the same picture copied again is known.
     */
    class Picture(val id: Long, val mime: String, val digest: String)

    /**
     * A copied text, or a [picture] with no text; [sensitive] when the app that copied it marked it so, to be shown masked.
     * [at] is when it was copied, for a recent one.
     */
    class Clip(
        val text: String,
        val sensitive: Boolean,
        val at: Long,
        val pinned: Boolean = false,
        val picture: Picture? = null,
    ) {
        // Which copy this was, and when it was last made; a pin is copied again without a new clip.
        internal var turn = 0
        internal var copiedAt = at

        // One of its numbers was pasted: the field after an account number is often the amount.
        internal var spent = false

        internal fun sameCopyAs(other: Clip) = apply {
            turn = other.turn
            copiedAt = other.copiedAt
            spent = other.spent
        }

        internal val key get() = (picture != null) to (picture?.digest ?: text)

        /** The numbers to paste without the rest; none when the copy is nothing else, or must not be shown. */
        val numbers: List<String> by lazy(LazyThreadSafetyMode.NONE) {
            if (sensitive || picture != null) emptyList() else ClipNumbers.find(text).filter { it != text.trim() }
        }
    }

    /** What a removal took, to put back with [undo]: recent clips, and pinned ones by place. */
    class Removed internal constructor(
        internal val recent: List<Clip>,
        internal val pinned: List<Pair<Int, Clip>> = emptyList(),
    ) {
        val count get() = recent.size + pinned.size
    }

    /** How long a recent copy is kept. */
    var keepMillis: Long = keepMillis
        set(value) {
            // What the old time had ended stays gone under a longer one.
            expire()
            field = value
            expire()
            onChanged?.invoke()
        }

    /** Called whenever the pictures still needed, or when the next one expires, may have changed. */
    var onChanged: (() -> Unit)? = null

    private var recent = listOf<Clip>()
        set(value) {
            field = value
            onChanged?.invoke()
        }

    // What the last removal took: its pictures are still needed while it may be undone.
    private var taken: Removed? = null

    private var pins = listOf<Clip>()

    /** Called with the pinned texts, newest pin first, whenever they change. */
    var onPinnedChanged: ((List<String>) -> Unit)? = null

    /** The recent clips still kept, newest first. */
    val clips: List<Clip>
        get() {
            expire()
            return recent
        }

    private val withPicture get() = (clips + taken?.recent.orEmpty().filter { it.at > now() - keepMillis }).filter { it.picture != null }

    /** The pictures whose files are still needed: those kept, and those an undo may bring back. */
    val pictures: List<Picture> get() = withPicture.mapNotNull { it.picture }

    /** How long until the next of [pictures] expires, in milliseconds; null with none. */
    fun pictureLeft(): Long? = withPicture.minOfOrNull { it.at + keepMillis - now() }

    /** The pinned clips, newest pin first. */
    val pinned: List<Clip> get() = pins

    private var offer: Clip? = null
    private var offerAt = 0L

    /**
     * The copy just made, offered for a one-tap paste for [OFFER_MILLIS], until dismissed or no
     * longer kept.
     */
    val offered: Clip?
        get() {
            val clip = offer ?: return null
            if (now() - offerAt >= OFFER_MILLIS || (clips + pins).none { it === clip }) offer = null
            return offer
        }

    /** How long the offer has left, in milliseconds; 0 with none. */
    fun offerLeft(): Long = if (offered == null) 0L else OFFER_MILLIS - (now() - offerAt)

    /** Ends the offer: a key was typed, or it was pasted. */
    fun dismissOffer() {
        offer = null
        again = false
    }

    // Whether the offer is one made again for a number field.
    private var again = false

    private var turns = 0

    /** Something was copied, kept or not: what was copied before is no longer the last copy. */
    fun copied() {
        turns++
        if (again) dismissOffer()
    }

    private fun tookTurn(clip: Clip, at: Long) {
        copied()
        clip.turn = turns
        clip.copiedAt = at
        clip.spent = false
    }

    /**
     * A field was opened; [takes] says which numbers it takes, null where it is not one for numbers. It is
     * offered the last copy again when it has any, even after typing elsewhere: between a message and the
     * account field lies a bank app's password.
     */
    fun fieldOpened(takes: ((String) -> Boolean)?) {
        if (again) dismissOffer()
        if (takes == null || offered != null) return
        val last = (clips + pins).firstOrNull { it.turn == turns && it.turn > 0 && !it.spent && it.copiedAt > now() - keepMillis }
        if (last == null || last.numbers.none(takes)) return
        offer = last
        offerAt = now()
        again = true
    }

    /** One of [clip]'s numbers was pasted. */
    fun numberPasted(clip: Clip) {
        clip.spent = true
        dismissOffer()
    }

    /**
     * Keeps [text], copied [ago] milliseconds before now, and returns the clip that now holds it, or null when it is
     * not kept: blank text, or text too long to be worth keeping. Copying the same text again
     * moves it to the top; a text already pinned stays where it is, pinned, unless this copy is
     * marked sensitive: then it is taken off the pins, and so off the disk.
     */
    fun add(text: String, sensitive: Boolean, ago: Long = 0): Clip? {
        copied()
        if (text.isBlank() || text.length > MAX_CHARS) return null
        if (sensitive && pins.any { it.text == text }) {
            pins = pins.filter { it.text != text }
            pinnedChanged()
        }
        val clip = pins.firstOrNull { it.text == text } ?: Clip(text, sensitive, now() - ago).also { new ->
            recent = (listOf(new) + recent.filter { it.text != text }).take(max)
            expire()
        }
        tookTurn(clip, now() - ago)
        offer = clip
        offerAt = now() - ago
        again = false
        return clip
    }

    /**
     * Keeps [picture], copied [at] and read since; offered for pasting when [offered]. The same
     * picture copied again replaces the older copy. Null when it expired while being read, or a
     * later copy of it was read sooner.
     */
    fun add(picture: Picture, at: Long, offered: Boolean): Clip? {
        if (at <= now() - keepMillis) return null
        val clip = Clip("", sensitive = false, at = at, picture = picture)
        if (recent.any { it.key == clip.key && it.at > at }) return null
        // By age: a text may have been copied while the picture was read.
        recent = trimmed((listOf(clip) + recent.filter { it.key != clip.key }).sortedByDescending { it.at })
        if (recent.none { it === clip }) return null
        if (offered) {
            tookTurn(clip, at)
            offer = clip
            offerAt = at
            again = false
        }
        return clip
    }

    private fun trimmed(all: List<Clip>): List<Clip> {
        var pictures = 0
        return all.filter { it.picture == null || ++pictures <= MAX_PICTURES }.take(max)
    }

    /**
     * Whether [clip] may be pinned: not a picture, nor a sensitive copy, which is never written to disk, nor
     * one too long to store, and not while the pins are full.
     */
    fun canPin(clip: Clip): Boolean =
        !clip.pinned && clip.picture == null && !clip.sensitive && clip.text.length <= MAX_PIN_CHARS && pins.size < MAX_PINNED

    /** Pins [clip], out of the recent ones; false, changing nothing, when it may not be. */
    fun pin(clip: Clip): Boolean {
        if (!canPin(clip) || recent.none { it === clip }) return false
        recent = recent.filter { it !== clip }
        pins = listOf(Clip(clip.text, sensitive = false, at = clip.at, pinned = true).sameCopyAs(clip)) + pins
        pinnedChanged()
        return true
    }

    /** Unpins [clip]: it goes back to the recent ones as if copied now, so it has its full time. */
    fun unpin(clip: Clip) {
        if (pins.none { it === clip }) return
        pins = pins.filter { it !== clip }
        recent = (listOf(Clip(clip.text, sensitive = false, at = now()).sameCopyAs(clip)) + recent.filter { it.text != clip.text })
            .take(max)
        pinnedChanged()
    }

    fun remove(clip: Clip): Removed {
        val at = pins.indexOfFirst { it === clip }
        if (at >= 0) {
            pins = pins.filter { it !== clip }
            pinnedChanged()
            return Removed(emptyList(), listOf(at to clip))
        }
        val removed = Removed(listOf(clip))
        taken = removed
        recent = recent.filter { it !== clip }
        return removed
    }

    /** Removes every recent clip; pinned ones stay. */
    fun clear(): Removed {
        val all = clips
        val removed = Removed(all)
        taken = removed
        recent = emptyList()
        return removed
    }

    /** The last removal can no longer be undone. */
    fun settle() {
        if (taken == null) return
        taken = null
        onChanged?.invoke()
    }

    /**
     * Puts back what [removed] took: recent clips in their place by age, unless they expired
     * since or the same text was copied again meanwhile; pinned ones where they were, even past
     * [MAX_PINNED]: an undo never drops another pin.
     */
    fun undo(removed: Removed) {
        val there = (recent + pins).mapTo(HashSet()) { it.key }
        taken = null
        recent = trimmed((recent + removed.recent.filter { it.key !in there }).sortedByDescending { it.at })
        expire()
        val back = removed.pinned.filter { it.second.key !in there }
        if (back.isEmpty()) return
        val list = pins.toMutableList()
        for ((at, clip) in back.sortedBy { it.first }) list.add(at.coerceAtMost(list.size), clip)
        pins = list
        pinnedChanged()
    }

    /**
     * Puts back pins stored earlier, newest first, without calling [onPinnedChanged]. All of
     * them: an undo may have left one more than [MAX_PINNED].
     */
    fun restorePinned(texts: List<String>) {
        pins = texts.filter { it.isNotBlank() && it.length <= MAX_PIN_CHARS }
            .distinct()
            .map { Clip(it, sensitive = false, at = 0L, pinned = true) }
        recent = recent.filter { r -> pins.none { it.text == r.text } }
    }

    /** Drops everything, pins included, as when the user turns the history off. */
    fun forget() {
        taken = null
        recent = emptyList()
        offer = null
        if (pins.isEmpty()) return
        pins = emptyList()
        pinnedChanged()
    }

    /** Drops the pictures, as when the user turns keeping them off. */
    fun forgetPictures() {
        taken = null
        recent = recent.filter { it.picture == null }
    }

    private fun pinnedChanged() {
        onPinnedChanged?.invoke(pins.map { it.text })
    }

    private fun expire() {
        val cutoff = now() - keepMillis
        if (recent.any { it.at <= cutoff }) recent = recent.filter { it.at > cutoff }
    }

    companion object {
        const val HOUR = 60 * 60 * 1000L
        const val MAX_CLIPS = 30
        const val MAX_PINNED = 50

        /** Pictures are files, some of many megabytes. */
        const val MAX_PICTURES = 10

        /** How long a copy just made is offered in the strip. */
        const val OFFER_MILLIS = 60 * 1000L

        /**
         * How long ago a copy made at [copied] is, by the clock's [now], when it is recent enough
         * to still be offered; null for an older one, one without a time or one from the future.
         */
        fun age(copied: Long, now: Long): Long? = (now - copied).takeIf { copied != 0L && it in 0 until OFFER_MILLIS }

        /**
         * Whether a copy made at [copied] is from before [mark]. A mark later than [now] was set
         * before the clock was turned back and tells nothing.
         */
        fun before(copied: Long, mark: Long, now: Long): Boolean = copied != 0L && copied < mark && mark <= now

        /** A longer copy (a whole document) is pasted where it was copied, not from here. */
        const val MAX_CHARS = 100_000

        /** A pin is a snippet to reuse; a longer copy is not stored on disk. */
        const val MAX_PIN_CHARS = 5_000
    }
}
