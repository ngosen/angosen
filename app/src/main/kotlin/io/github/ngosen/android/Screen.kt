package io.github.ngosen.android

import android.content.res.Configuration
import android.content.res.Resources
import io.github.ngosen.keyboard.KeyboardFit

/** Whether the screen is a tablet's held sideways, where the keys are arranged for it. */
internal fun Resources.tabletSideways(): Boolean = configuration.let {
    KeyboardFit.tabletSideways(
        it.screenWidthDp, it.smallestScreenWidthDp, it.orientation == Configuration.ORIENTATION_LANDSCAPE,
    )
}

/** Whether the screen is such a tablet's, whichever way it is held now. */
internal fun Resources.isTablet(): Boolean =
    configuration.let { KeyboardFit.isTablet(it.screenWidthDp, it.screenHeightDp, it.smallestScreenWidthDp) }
