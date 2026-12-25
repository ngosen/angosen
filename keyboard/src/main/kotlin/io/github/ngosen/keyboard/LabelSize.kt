package io.github.ngosen.keyboard

/**
 * The size of the letters on the keys, set in percent of the standard size. The user's setting
 * scales the letters and their share of the key alike, so a larger setting still shrinks with
 * rows shrunk to fit; past [MAX_FACE_SHARE] of the key's face the letters would crowd its edges.
 */
object LabelSize {
    const val MIN_PERCENT = 80
    const val MAX_PERCENT = 130
    const val STEP_PERCENT = 5
    const val DEFAULT_PERCENT = 100

    /**
     * Letter size at 100%, kept for every height unless rows are shrunk to fit. 13% above 0.1's
     * 22.7 dp: side by side on a phone, Laban's letters measured 50 px against our 44 on equal keys.
     */
    const val LABEL_DP = 25.7f

    /** The label against a 48 dp key face at 100%; shrunk rows keep this ratio. */
    const val FACE_SHARE = 0.54f

    /** The most of the face a label may take at any setting. */
    const val MAX_FACE_SHARE = 0.72f

    /** A stored [percent] put back on the setting's steps and range. */
    fun clamp(percent: Int): Int {
        val stepped = (percent - MIN_PERCENT) / STEP_PERCENT * STEP_PERCENT + MIN_PERCENT
        return stepped.coerceIn(MIN_PERCENT, MAX_PERCENT)
    }

    /**
     * A label [textWidth] px wide at [size] shrunk to fit [room] px across its key: word labels
     * (?123, Gửi) at a large setting on a narrow phone. A key with no room leaves it as it is.
     */
    fun fitWidth(size: Float, textWidth: Float, room: Float): Float =
        if (room <= 0f || textWidth <= room) size else size * room / textWidth

    /** The label size in px at [percent], for keys whose face is [face] px tall. */
    fun px(percent: Int, density: Float, face: Float): Float {
        val scale = clamp(percent) / 100f
        return minOf(LABEL_DP * density * scale, face * FACE_SHARE * scale, face * MAX_FACE_SHARE)
    }
}
