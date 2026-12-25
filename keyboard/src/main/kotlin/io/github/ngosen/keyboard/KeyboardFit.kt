package io.github.ngosen.keyboard

/**
 * Keeps the keyboard from taking over the screen: the chosen key height, VNI's digit row or a
 * small or sideways screen must still leave room for the app being typed into.
 */
object KeyboardFit {
    /** Share of the screen height the keyboard may use when the phone is upright. */
    const val MAX_SHARE_PORTRAIT = 0.58f

    /**
     * Sideways the screen is short. Half left four rows under the 32 dp floor once the top bar
     * and the system's 48 dp button strip were counted; 60% gives rows of about 37 dp.
     */
    const val MAX_SHARE_LANDSCAPE = 0.6f

    /** Upper end of the raise setting; Laban lets its band grow to about the same. */
    const val MAX_RAISE_DP = 120

    /** The raise moves in steps of this many dp, in the settings and on the keyboard. */
    const val RAISE_STEP_DP = 2

    /**
     * The raise as users see it: a level, one per step. A length in millimetres would be wrong
     * on many phones, whose reported density is a rounded bucket.
     */
    fun raiseLevel(dp: Int): Int = dp / RAISE_STEP_DP

    /**
     * Upright the keyboard starts lifted so that, with the 44 dp top bar, it stands about as tall
     * as Laban's out of the box. Sideways there is no height to spare.
     */
    fun defaultRaiseDp(landscape: Boolean): Int = if (landscape) 0 else 26

    /**
     * Sideways a key is this many rows wide, gap included, as on the iPhone: 40 pt rows and
     * about 61 pt per letter, measured on an iOS 26 photo where ten letters span 72% of the
     * screen. Stretched across the whole width the keys come out flat and far apart.
     */
    const val LANDSCAPE_KEY_SHAPE = 1.52f

    /**
     * The blank a side needs sideways for the tool buttons there: a 48 dp button and a little
     * margin. Wider levels stop short of it rather than push the tools back above the keys.
     */
    const val SIDE_TOOLS_DP = 56f

    /** Letters in the widest row: the key area keeps its width on every page. */
    const val KEY_COLUMNS = 10

    /**
     * The width the keys use in a keyboard [width] px wide with rows [rowHeight] px tall: all of
     * it upright; sideways, centred, from the iPhone's shape at the default [stretch]
     * (SidewaysWidth) up to that shape times the widest stretch. A wider level still leaves
     * [sideRoom] px on each side, for the tools there, but never makes the keys narrower than
     * the iPhone's shape.
     */
    fun keyAreaWidth(
        width: Float,
        rowHeight: Float,
        landscape: Boolean,
        stretch: Float = 1f,
        sideRoom: Float = 0f,
    ): Float {
        if (!landscape) return width
        val shape = KEY_COLUMNS * rowHeight * LANDSCAPE_KEY_SHAPE
        // The levels split what is there evenly, from the shape up to its widest stretch or the
        // room the tools beside the keys leave, whichever is less: tall rows hit that room early,
        // and a fixed stretch would leave the top levels all the same.
        val top = minOf(shape * SidewaysWidth.WIDEST.stretch, maxOf(shape, width - 2 * sideRoom))
        val step = ((stretch - 1f) / (SidewaysWidth.WIDEST.stretch - 1f)).coerceIn(0f, 1f)
        return minOf(width, shape + (top - shape) * step)
    }

    /** The blank left and right of the keys, in px. */
    data class Sides(val left: Float, val right: Float)

    /** The side the keys keep to for typing with one hand, or [BOTH] for the whole width. */
    enum class Hand(val id: String) {
        BOTH("both"),
        LEFT("left"),
        RIGHT("right");

        companion object {
            fun fromId(id: String?): Hand = entries.firstOrNull { it.id == id } ?: BOTH
        }
    }

    /**
     * Share of the width the keys keep with one hand. On a 360 dp phone a key is then about
     * 30 dp apart, against 36 dp across the whole width; at 70% it would be 25 dp, too small.
     */
    const val ONE_HAND_SHARE = 0.82f

    /**
     * Widest keyboard, in dp, that one hand applies to. A tablet or an unfolded phone is wider:
     * 82% of it is still no reach for one thumb.
     */
    const val ONE_HAND_MAX_DP = 600f

    /**
     * The side the keys keep to for the [chosen] one, in a keyboard [widthDp] wide: sideways the
     * keys already sit centred, and a wide screen keeps its whole width.
     */
    fun hand(chosen: Hand, landscape: Boolean, widthDp: Float): Hand =
        if (oneHandFits(landscape, widthDp)) chosen else Hand.BOTH

    /** Whether keys may keep to one side in a keyboard [widthDp] wide: upright, on a phone. */
    fun oneHandFits(landscape: Boolean, widthDp: Float): Boolean = !landscape && widthDp < ONE_HAND_MAX_DP

    /** Narrowest keyboard, in dp, whose keys can split in two halves. */
    const val SPLIT_MIN_DP = 600f

    /** A letter's width in a half, gap included: Gboard's, within a dp, on both sizes measured. */
    const val SPLIT_KEY_DP = 55f

    /** Letters across a half. */
    private const val SPLIT_KEYS = 5

    /** The gap is never narrower than this many letters, or the two halves read as one. */
    private const val SPLIT_MIN_GAP_KEYS = 1.5f

    /** Whether keys may split in a keyboard [widthDp] wide: on a phone, only held sideways. */
    fun splitFits(widthDp: Float): Boolean = widthDp >= SPLIT_MIN_DP

    /**
     * Whether keys split until the user says otherwise, on a screen whose shorter side is
     * [smallestDp]: a tablet, or a phone unfolded. A phone held sideways keeps its keys centred.
     */
    fun splitAtFirst(smallestDp: Int): Boolean = smallestDp >= SPLIT_MIN_DP

    /** The narrowest screen, sideways, that takes a tablet's keys: an unfolded phone is narrower. */
    const val TABLET_MIN_DP = 960

    /**
     * Whether a screen [widthDp] wide now, its shorter side [smallestDp], is a tablet held
     * sideways: it lies on a table more than in two hands, and gets tall keys across its width.
     */
    fun tabletSideways(widthDp: Int, smallestDp: Int, landscape: Boolean): Boolean =
        landscape && smallestDp >= SPLIT_MIN_DP && widthDp >= TABLET_MIN_DP

    /**
     * Whether a screen is such a tablet's whichever way it is held, for the settings of that way.
     * Its height is [withoutBars] when Android leaves the system's bars out of it.
     */
    fun isTablet(widthDp: Int, heightDp: Int, smallestDp: Int, withoutBars: Boolean): Boolean =
        tabletSideways(maxOf(widthDp, heightDp + if (withoutBars) BARS_DP else 0), smallestDp, landscape = true)

    /** The status and navigation bars together. */
    private const val BARS_DP = 72

    /** The width of one half in a key area [area] px wide, where [dp] px make a dp. */
    fun splitHalf(area: Float, dp: Float): Float =
        SPLIT_KEYS * minOf(SPLIT_KEY_DP * dp, area / (2 * SPLIT_KEYS + SPLIT_MIN_GAP_KEYS))

    /**
     * Where the keys go in a keyboard [width] px wide whose window runs under a camera cutout
     * [cutLeft] or [cutRight] px deep on a side: [keyAreaWidth] centred on the screen, or against
     * the side of [hand], out of the cutout, narrower only if the screen left beside it is.
     */
    fun sides(
        width: Float,
        rowHeight: Float,
        landscape: Boolean,
        cutLeft: Float = 0f,
        cutRight: Float = 0f,
        hand: Hand = Hand.BOTH,
        stretch: Float = 1f,
        sideRoom: Float = 0f,
        tabletShare: Float? = null,
    ): Sides {
        // A cutout narrows nothing here: a camera hole is a small spot beside the bar or the top
        // row, which ToolColumn keeps the side buttons clear of; the keys only stay out of it.
        val wanted = when {
            hand != Hand.BOTH -> width * ONE_HAND_SHARE
            tabletShare != null -> width * tabletShare
            else -> keyAreaWidth(width, rowHeight, landscape, stretch, sideRoom)
        }
        val area = minOf(wanted, width - cutLeft - cutRight)
        val left = when (hand) {
            Hand.BOTH -> (width - area) / 2
            Hand.LEFT -> cutLeft
            Hand.RIGHT -> width - cutRight - area
        }.coerceIn(cutLeft, width - cutRight - area)
        return Sides(left, width - left - area)
    }

    /**
     * Whether a touch at [x] in a keyboard [width] px wide lands in the blank beside keys kept to
     * [hand]'s side, more than [slack] px past them: the hand's rest, which types nothing. Keys
     * across the width (sideways too) take every touch, the nearest key catching the blank.
     */
    fun beside(x: Float, width: Float, sides: Sides, hand: Hand, slack: Float): Boolean =
        hand != Hand.BOTH && (x < sides.left - slack || x > width - sides.right + slack)

    /** What fits: the row height to draw and how far to lift the keys above the screen's bottom edge. */
    data class Fit(val rowHeight: Float, val raise: Float)

    /**
     * Fits [wantedRaise] (the user's lift, a blank band under the keys) as well as the rows. The
     * raise gives way first, since it is only comfort; rows shrink only once it is gone. The
     * raise never goes below [raiseFloor]: space the system draws its own buttons in.
     */
    fun fit(
        wantedRow: Float,
        rows: Int,
        extra: Float,
        wantedRaise: Float,
        screenHeight: Float,
        landscape: Boolean,
        minRow: Float,
        raiseFloor: Float = 0f,
    ): Fit {
        val share = if (landscape) MAX_SHARE_LANDSCAPE else MAX_SHARE_PORTRAIT
        val fixed = extra + raiseFloor
        val optional = (wantedRaise - raiseFloor).coerceAtLeast(0f)
        val room = screenHeight * share - fixed - rows * wantedRow
        if (room >= 0) return Fit(wantedRow, raiseFloor + minOf(optional, room))
        return Fit(rowHeight(wantedRow, rows, fixed, screenHeight, landscape, minRow), raiseFloor)
    }

    /**
     * The row height to draw: [wanted] unless [rows] rows plus [extra] (padding, bars) would pass
     * the cap for [screenHeight]. Never below [minRow], where keys become too small to hit.
     * All sizes in the same unit.
     */
    fun rowHeight(
        wanted: Float,
        rows: Int,
        extra: Float,
        screenHeight: Float,
        landscape: Boolean,
        minRow: Float,
    ): Float {
        val share = if (landscape) MAX_SHARE_LANDSCAPE else MAX_SHARE_PORTRAIT
        val most = (screenHeight * share - extra) / rows
        return minOf(wanted, most).coerceAtLeast(minRow)
    }
}
