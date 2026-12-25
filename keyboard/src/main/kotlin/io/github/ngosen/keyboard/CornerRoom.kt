package io.github.ngosen.keyboard

/** How large a painting may be in the lower corner of a key without running into its label. */
object CornerRoom {
    // The paintings fan out from the corner and leave the far one of their square mostly empty, so
    // the label may reach a little way in there.
    private const val FAN = 0.7f

    /**
     * The side of its square, at [most], for a label whose ink stays [beside] far from the
     * key's edge and leaves [below] free under it; null when less than [least] is left.
     */
    fun size(beside: Float, below: Float, inset: Float, most: Float, least: Float): Float? {
        val across = (beside - inset).coerceAtLeast(0f)
        val up = (below - inset).coerceAtLeast(0f)
        return minOf(most, maxOf(across, up, (across + up) * FAN)).takeIf { it >= least }
    }
}
