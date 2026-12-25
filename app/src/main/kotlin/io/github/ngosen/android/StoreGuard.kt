package io.github.ngosen.android

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build

/**
 * Stops a store that kills the keyboard while opening (native code aborts on a failed
 * allocation or a panic) from doing it at every start. After two opens in a row that never
 * finished, it tries again only once a day or after an app update: an ordinary process kill
 * while opening must not turn Đoán dấu off for good. Writes synchronously, so call it off the
 * main thread; nothing is left for the main thread to flush when the keyboard stops.
 */
internal class StoreGuard(private val context: Context) {
    private val prefs = context.getSharedPreferences("store", Context.MODE_PRIVATE)

    /** Whether to open the store now; if so, call [opened] once it is open or has failed cleanly. */
    fun mayOpen(now: Long = System.currentTimeMillis()): Boolean {
        // A failed lookup keeps the stored install rather than looking like an update.
        val installed = installed() ?: prefs.getLong(INSTALLED, -1L)
        // A new install or update starts the count again.
        val unfinished = if (prefs.getLong(INSTALLED, -1L) == installed) prefs.getInt(UNFINISHED, 0) else 0
        // A clock set back a little still counts as recent; a last try far in the future is bogus.
        val age = now - prefs.getLong(LAST_TRY, 0L)
        if (unfinished >= GIVE_UP_AFTER && age in -RETRY_AFTER_MS until RETRY_AFTER_MS) return false
        // On disk before opening, so a crash leaves the count up.
        return prefs.edit()
            .putLong(INSTALLED, installed)
            .putInt(UNFINISHED, unfinished + 1)
            .putLong(LAST_TRY, now)
            .commit()
    }

    fun opened(): Boolean = prefs.edit().putInt(UNFINISHED, 0).commit()

    // Changes with every install and update, splits included, unlike the base APK's file time.
    private fun installed(): Long? = runCatching {
        val pm = context.packageManager
        val info = if (Build.VERSION.SDK_INT >= 33) {
            pm.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(context.packageName, 0)
        }
        info.lastUpdateTime
    }.getOrNull()

    private companion object {
        const val INSTALLED = "installed"
        const val UNFINISHED = "unfinished"
        const val LAST_TRY = "last_try"
        const val GIVE_UP_AFTER = 2
        const val RETRY_AFTER_MS = 24L * 60 * 60 * 1000
    }
}
