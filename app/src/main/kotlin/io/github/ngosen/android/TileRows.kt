package io.github.ngosen.android

import android.app.Activity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout

/**
 * Lays [tiles] in rows [widthDp] wide in all: as many in a row as the first of [columns] that leaves
 * a name its room, or the last.
 */
internal fun layTiles(page: Activity, into: LinearLayout, tiles: List<View>, widthDp: Int, columns: List<Int>) {
    val room = TILE_DP * page.resources.configuration.fontScale
    val across = columns.firstOrNull { (widthDp - (it - 1) * GAP_DP) / it >= room } ?: columns.last()
    for (row in tiles.chunked(across)) {
        val line = LinearLayout(page).apply {
            dividerDrawable = page.getDrawable(R.drawable.gap_8)
            showDividers = LinearLayout.SHOW_DIVIDER_MIDDLE
            isBaselineAligned = false
        }
        for (tile in row) line.addView(tile, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        // A last row cut short keeps its tiles as wide as those above. The blanks fill the height
        // too: with any other, the row would take theirs over the tiles'.
        repeat(across - row.size) {
            line.addView(View(page), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        }
        into.addView(line, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }
}

private const val GAP_DP = 8

// The narrowest tile whose name stays on two lines, at the standard text size.
private const val TILE_DP = 70
