package io.github.ngosen.android

import android.content.Context
import android.os.Build
import android.view.accessibility.AccessibilityManager

/** How long an undo stays offered in a panel. */
internal object SnackTime {
    private const val LEAST = 5000

    /** As long as the user's accessibility settings ask for, at least five seconds. */
    fun millis(context: Context): Long {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return LEAST.toLong()
        val am = context.getSystemService(AccessibilityManager::class.java) ?: return LEAST.toLong()
        val flags = AccessibilityManager.FLAG_CONTENT_TEXT or AccessibilityManager.FLAG_CONTENT_CONTROLS
        return maxOf(am.getRecommendedTimeoutMillis(LEAST, flags), LEAST).toLong()
    }
}
