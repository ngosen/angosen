package io.github.ngosen.keyboard

import kotlin.math.roundToInt

/**
 * Where [count] alternates stand over a held key: up to three rows of three, filled from the
 * bottom. The first one, which letting go writes, is in the middle of the bottom row, so every
 * other is one step to a side and at most two up. With [oneRow] they go to the right of the
 * first instead, all in a row. [keyCentre] and [width] are in pixels across
 * the keyboard; [dp] is the size of a density-independent one.
 *
 * The finger chooses by how far it went from where it was when the grid opened, not by the cell
 * it is on: it stays below the letters it chooses among, its way is shorter than the cells are
 * wide, and a direction means the same letter on a key at the screen's edge.
 */
class AltGrid(keyCentre: Float, private val count: Int, private val width: Float, private val dp: Float, private val oneRow: Boolean = false) {
    private val perRow = if (oneRow) maxOf(count, 1) else COLUMNS
    private val columns = minOf(count, perRow)
    val rows = (count + perRow - 1) / perRow

    val cellWidth: Float = CELL_WIDTH_DP * dp
    val cellHeight: Float = CELL_HEIGHT_DP * dp
    val boxWidth = columns * cellWidth + 2 * PAD_DP * dp
    val boxHeight = rows * cellHeight + 2 * PAD_DP * dp

    val left: Float = (keyCentre - (column(0) + 0.5f) * cellWidth - PAD_DP * dp)
        .coerceAtMost(width - MARGIN_DP * dp - boxWidth).coerceAtLeast(MARGIN_DP * dp)

    /** The column of alternate [index], from the left. */
    fun column(index: Int): Int = when {
        // Two are a row of their own, the second to the right of the key.
        oneRow || count < COLUMNS -> index
        index / COLUMNS == 0 -> FIRST_ROW[index]
        // A row with one or two starts in the middle: straight up is its first.
        rowSize(index / COLUMNS) < COLUMNS -> index % COLUMNS + 1
        else -> index % COLUMNS
    }

    /** The row of alternate [index], from the bottom. */
    fun row(index: Int): Int = index / perRow

    /**
     * The alternate for a finger that went [dx] to the right and [dy] down since the grid opened
     * with it at [fromX]. Close to the screen's edge a step that way is shorter, to fit.
     */
    fun indexAt(dx: Float, dy: Float, fromX: Float = width / 2): Int {
        val room = if (dx < 0) fromX else width - fromX
        val step = minOf(STEP_DP * dp, room * EDGE_SHARE).coerceAtLeast(dp)
        val row = (-dy / (STEP_DP * dp)).roundToInt().coerceIn(0, rows - 1)
        val column = column(0) + (dx / step).roundToInt()
        val inRow = (row * perRow until minOf(count, (row + 1) * perRow))
        val last = inRow.maxOf(::column)
        return inRow.first { column(it) == column.coerceIn(inRow.minOf(::column), last) }
    }

    private fun rowSize(row: Int) = minOf(COLUMNS, count - row * COLUMNS)

    companion object {
        const val PAD_DP = 4
        const val MAX_ROWS = 3
        const val CELL_HEIGHT_DP = 40

        private const val COLUMNS = 3
        private const val MARGIN_DP = 4
        private const val CELL_WIDTH_DP = 44

        // From one cell to the next. Half of it, the way out of the first one, is past a
        // finger's drift while it holds.
        const val STEP_DP = 32

        // A step as a share of the room beside the finger: half of it chooses, well before the edge.
        private const val EDGE_SHARE = 1.2f

        // The first in the middle, then the one to its left.
        private val FIRST_ROW = intArrayOf(1, 0, 2)
    }
}
