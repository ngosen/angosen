package io.github.ngosen.android

import android.content.res.Configuration
import android.content.res.Resources
import android.os.Build
import io.github.ngosen.keyboard.KeyboardFit

/** Whether the screen is a tablet's held sideways, where the keys are arranged for it. */
internal fun Resources.tabletSideways(): Boolean = configuration.let {
    KeyboardFit.tabletSideways(
        it.screenWidthDp, it.smallestScreenWidthDp, it.orientation == Configuration.ORIENTATION_LANDSCAPE,
    )
}

/** Whether the screen is such a tablet's, whichever way it is held now. */
internal fun Resources.isTablet(): Boolean = configuration.let {
    // From Android 15 on a screen's size takes in the bars.
    val withoutBars = Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM
    KeyboardFit.isTablet(it.screenWidthDp, it.screenHeightDp, it.smallestScreenWidthDp, withoutBars)
}
