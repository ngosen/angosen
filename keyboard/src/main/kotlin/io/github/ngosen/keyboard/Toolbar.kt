package io.github.ngosen.keyboard

import kotlin.math.roundToInt

/** Which tool buttons the bar above the keys shows, and where they sit. */
object Toolbar {
    /** The buttons; [id] is how the settings store them. */
    enum class Tool(val id: String) {
        GRID("grid"),
        CLIPS("clips"),
        VOICE("voice"),
        EDIT("edit"),
        UNDO("undo"),
        REDO("redo"),
        ONE_HAND("one_hand"),
        FLOAT("float"),
        SPLIT("split"),
        APPEARANCE("appearance"),
        METHOD("method"),
        TELEX_WORD("telex_word"),
        SOUND("sound"),
        VIBRATION("vibration"),
        SETTINGS("settings"),
        HIDE("hide"),
        EMOJI("emoji"),
    }

    const val BUTTON_DP = 48

    /** Left free after the last button. */
    const val PAD_DP = 4

    /** What the user may put in the bar between the grid's button and the smiley. */
    val CHOICES = Tool.entries - Tool.GRID - Tool.EMOJI

    /** HIDE is not here: unless chosen, it shows only on phones without a button of their own. */
    val DEFAULT = listOf(Tool.CLIPS, Tool.VOICE, Tool.ONE_HAND, Tool.SETTINGS)

    fun encode(chosen: List<Tool>): String = chosen.joinToString(",") { it.id }

    /** The tools stored as [ids]; the default when none were ever stored, unlike an empty choice. */
    fun decode(ids: String?): List<Tool> {
        val stored = ids?.split(',') ?: return DEFAULT
        return stored.mapNotNull { id -> CHOICES.find { it.id == id } }.distinct()
    }

    /** Every tool in the order its button stands: the grid's first, those [chosen], the smiley last. */
    fun order(chosen: List<Tool>): List<Tool> = listOf(Tool.GRID) + chosen + (CHOICES - chosen.toSet()) + Tool.EMOJI

    /**
     * [chosen] with [tool] dropped at [slot], counted among the other chosen ones that are
     * [visible]. With [room] tools chosen already, a new one takes the place of the one there.
     */
    fun move(chosen: List<Tool>, tool: Tool, slot: Int, visible: Set<Tool>, room: Int): List<Tool> {
        val others = chosen - tool
        val seen = others.filter { it in visible }
        if (tool !in chosen && chosen.size >= room) {
            val out = seen.getOrNull(slot.coerceAtMost(seen.lastIndex)) ?: return chosen
            return chosen.map { if (it == out) tool else it }
        }
        val at = when {
            slot < seen.size -> others.indexOf(seen[slot])
            seen.isEmpty() -> others.size
            else -> others.indexOf(seen.last()) + 1
        }
        return others.take(at) + tool + others.drop(at)
    }

    /**
     * The slot under [x] in a bar [width] wide of [total] buttons [button] wide, [inner] of them
     * between the grid's and the smiley; 0 is the first after the grid's.
     */
    fun slotAt(x: Float, width: Int, button: Int, inner: Int, total: Int): Int {
        if (total < 2 || width <= button) return 0
        val step = (width - button) / (total - 1f)
        return (((x - button / 2f) / step).roundToInt() - 1).coerceIn(0, (inner - 1).coerceAtLeast(0))
    }

    /** How many of [CHOICES] fit in a bar [widthDp] wide, beside the two buttons always there. */
    fun roomFor(widthDp: Int): Int = ((widthDp - PAD_DP) / BUTTON_DP - 2).coerceIn(1, CHOICES.size)

    /**
     * Those of [wanted], in the order they stand, that fit in [roomDp]: the last give way first.
     * The rest are still in the grid; the grid's own button and the smiley keep both ends
     * whatever the room. [spare], shown without the user choosing it, never takes the place of
     * one they chose.
     */
    fun fit(wanted: List<Tool>, roomDp: Float, oneHanded: Boolean, spare: Tool? = null): Set<Tool> {
        val shown = wanted.toMutableSet()
        // One-handed keys have buttons of their own beside them to expand.
        val first = listOfNotNull(spare, Tool.ONE_HAND.takeIf { oneHanded })
        for (tool in first + wanted.reversed().filter { it in CHOICES }) {
            if (shown.size * BUTTON_DP <= roomDp) break
            shown -= tool
        }
        return shown
    }

    /**
     * [shown] split between the columns left and right of sideways keys, top to bottom, at most
     * [most] in each: those that write text on the left, the rest on the right, evened out when
     * one side is full. What fits in neither is dropped as [fit] does.
     */
    fun beside(shown: List<Tool>, most: Int, spare: Tool? = null): Pair<List<Tool>, List<Tool>> {
        val kept = fit(shown, (2 * most * BUTTON_DP).toFloat(), oneHanded = false, spare)
        val (left, right) = shown.filter { it in kept }.partition { it <= Tool.REDO }
        val all = left + right
        val split = left.size.coerceIn((all.size - most).coerceAtLeast(0), most)
        return all.take(split) to all.drop(split)
    }

    /** The left edges of [count] buttons [button] px wide, spread over [width] from end to end. */
    fun spread(width: Int, button: Int, count: Int): IntArray =
        IntArray(count) { if (count == 1) 0 else (width - button) * it / (count - 1) }

    /**
     * Whether Android itself shows a button that hides the keyboard: in the strip it draws under
     * the keys with gesture navigation, or as Back with the three buttons, whose bar is taller
     * than the gesture line's. Some makers draw no strip; the toolbar keeps its button there.
     */
    fun systemHides(captionDp: Float, navigationDp: Float): Boolean = captionDp > 0f || navigationDp >= BUTTON_BAR_DP

    private const val BUTTON_BAR_DP = 40f
}
