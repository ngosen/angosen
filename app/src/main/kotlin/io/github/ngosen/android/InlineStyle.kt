package io.github.ngosen.android

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.util.Size
import android.util.TypedValue
import android.view.inputmethod.InlineSuggestionsRequest
import android.widget.inline.InlinePresentationSpec
import kotlin.math.roundToInt

/**
 * How autofill suggestions should look in the bar. Autofill services read the look from a bundle
 * in the format of the androidx.autofill library, version 1; it is written here by hand, as the
 * library would be a dependency for these few keys.
 */
@SuppressLint("NewApi") // Android 11 on
internal object InlineStyle {
    private const val VERSIONS = "androidx.autofill.inline.ui.version:key"
    private const val V1 = "androidx.autofill.inline.ui.version:v1"

    const val HEIGHT_DP = 36
    private const val LEAST_WIDTH_DP = 36
    private const val MOST_WIDTH_DP = 240
    private const val MOST = 8

    // One spec would do by the documentation, the last being used for the rest; other keyboards
    // found password managers that want one for each suggestion.
    private const val SPECS = 3

    /** [colours] is in the keyboard's chosen colours, which may not be the phone's. */
    fun request(colours: Context): InlineSuggestionsRequest {
        val density = colours.resources.displayMetrics.density
        fun px(dp: Int) = (dp * density).roundToInt()
        val spec = InlinePresentationSpec.Builder(
            Size(px(LEAST_WIDTH_DP), px(HEIGHT_DP)),
            Size(px(MOST_WIDTH_DP), px(HEIGHT_DP)),
        ).setStyle(style(colours, ::px)).build()
        return InlineSuggestionsRequest.Builder(List(SPECS) { spec }).setMaxSuggestionCount(MOST).build()
    }

    private fun style(context: Context, px: (Int) -> Int): Bundle {
        val background = Icon.createWithResource(context, R.drawable.inline_chip).setTint(context.getColor(R.color.key))
        fun chip(side: Int) = Bundle().apply {
            putBoolean("view_style", true)
            putParcelable("background", background)
            putIntArray("padding", intArrayOf(px(side), 0, px(side), 0))
        }
        // In dp: the bar keeps its height at any font size, and two lines must fit in it.
        fun text(size: Float, colour: Int) = Bundle().apply {
            putBoolean("text_view_style", true)
            putInt("text_size_unit", TypedValue.COMPLEX_UNIT_DIP)
            putFloat("text_size", size)
            putInt("text_color", context.getColor(colour))
            putString("text_font_family", "sans-serif")
            putInt("text_font_style", 0)
            putBoolean("view_style", true)
            putIntArray("padding", intArrayOf(0, 0, 0, 0))
        }
        // No tint: the icon is often the service's logo.
        val icon = Bundle().apply {
            putBoolean("image_view_style", true)
            putInt("image_max_width", px(20))
            putInt("image_max_height", px(20))
        }
        val v1 = Bundle().apply {
            putBoolean("style_v1", true)
            putBundle("chip_style", chip(8))
            putBundle("title_style", text(13f, R.color.key_text))
            putBundle("subtitle_style", text(11f, R.color.key_hint))
            putBundle("start_icon_style", icon)
            putBundle("end_icon_style", icon)
            putBundle("single_icon_chip_style", chip(8))
        }
        return Bundle().apply {
            putStringArrayList(VERSIONS, arrayListOf(V1))
            putBundle(V1, v1)
        }
    }
}
