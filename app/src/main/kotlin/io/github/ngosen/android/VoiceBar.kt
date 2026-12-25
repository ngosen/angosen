package io.github.ngosen.android

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.content.res.ColorStateList
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.roundToInt

/**
 * The bar while dictating, above keys that stay in reach. Its three places never move: the long
 * button that stops, goes on or says what is missing, the question mark, and the cross.
 */
@SuppressLint("ViewConstructor")
internal class VoiceBar(context: Context, private val listener: Listener) : LinearLayout(context) {
    interface Listener {
        /** The long button, whatever it now offers. */
        fun onMain()
        fun onQuestionMark()
        fun onClose()
    }

    private val density = resources.displayMetrics.density
    private val icon = ImageView(context).apply { setImageResource(R.drawable.ic_mic) }
    private val label = text("sans-serif-medium").apply { ellipsize = TextUtils.TruncateAt.END }
    private val waves = Waves(context)
    private val action = text("sans-serif-medium")
    private val face = GradientDrawable().apply { cornerRadius = HEIGHT_DP * density / 2 }

    private val pill = object : LinearLayout(context) {
        // The colour and the action also say that it listens: on a narrow row the label goes
        // first, then the waves.
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            if (live) {
                val room = MeasureSpec.getSize(widthMeasureSpec) - paddingLeft - paddingRight
                val any = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
                action.measure(any, any)
                label.measure(any, any)
                val least = dp(ICON_DP) + dp(GAP_DP) + action.measuredWidth
                val withWaves = least + dp(WAVES_DP) + dp(GAP_DP)
                waves.visibility = if (room >= withWaves) VISIBLE else GONE
                label.visibility = if (room >= withWaves + label.measuredWidth + dp(GAP_DP)) VISIBLE else GONE
            }
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        }

        override fun getAccessibilityClassName(): CharSequence = Button::class.java.name
    }.apply {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(14), 0, dp(14), 0)
        background = RippleDrawable(ColorStateList.valueOf(context.getColor(R.color.key_shadow)), face, null)
        isClickable = true
        isFocusable = true
        addView(icon, LayoutParams(dp(ICON_DP), dp(ICON_DP)).apply { marginEnd = dp(GAP_DP) })
        addView(label, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(GAP_DP) })
        addView(waves, LayoutParams(dp(WAVES_DP), dp(22)))
        addView(View(context), LayoutParams(0, 1, 1f))
        addView(action)
        setOnClickListener { listener.onMain() }
    }

    private val question = text("sans-serif").apply {
        setText(R.string.voice_question_mark)
        setTextSize(TypedValue.COMPLEX_UNIT_DIP, 24f)
        setTextColor(context.getColor(R.color.key_text))
        gravity = Gravity.CENTER
        background = RippleDrawable(
            ColorStateList.valueOf(context.getColor(R.color.key_pressed)),
            GradientDrawable().apply {
                cornerRadius = 10 * density
                setColor(context.getColor(R.color.key))
            },
            null,
        )
        setOnClickListener { listener.onQuestionMark() }
    }

    private var live = false

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(4), 0, 0, 0)
        addView(pill, LayoutParams(0, dp(HEIGHT_DP), 1f))
        addView(question, LayoutParams(dp(48), dp(HEIGHT_DP)).apply { marginStart = dp(6) })
        addView(
            ImageButton(context).apply {
                setImageResource(R.drawable.ic_close)
                contentDescription = context.getString(R.string.voice_close)
                val ripple = TypedValue()
                context.theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, ripple, true)
                setBackgroundResource(ripple.resourceId)
                setOnClickListener { listener.onClose() }
            },
            LayoutParams(dp(48), LayoutParams.MATCH_PARENT),
        )
    }

    fun show(state: Dictation.State) {
        live = state == Dictation.State.STARTING || state == Dictation.State.LISTENING
        val (says, offers) = when (state) {
            Dictation.State.STARTING -> R.string.voice_starting to R.string.voice_stop
            Dictation.State.LISTENING -> R.string.voice_listening to R.string.voice_stop
            Dictation.State.STOPPED -> R.string.voice_go_on to null
            Dictation.State.NO_PERMISSION -> R.string.voice_no_permission to R.string.voice_allow
            Dictation.State.NO_PACK -> R.string.voice_no_pack to R.string.voice_download
            Dictation.State.DOWNLOADING -> R.string.voice_downloading to R.string.voice_try
            Dictation.State.KEYBOARD_OFF -> R.string.voice_keyboard_off to R.string.voice_enable
            Dictation.State.FAILED -> R.string.voice_failed to R.string.voice_retry
        }
        label.setText(says)
        action.text = offers?.let(context::getString).orEmpty()
        action.visibility = if (offers == null) GONE else VISIBLE
        // Nothing was said yet to ask with a mark where dictation cannot run.
        question.visibility = if (live || state == Dictation.State.STOPPED) VISIBLE else GONE
        face.setColor(context.getColor(if (live) R.color.key_action else R.color.key))
        val ink = context.getColor(if (live) R.color.on_key_action else R.color.key_mark)
        label.setTextColor(ink)
        action.setTextColor(ink)
        icon.setColorFilter(ink)
        waves.ink = ink
        waves.level = 0f
        // While listening the pill's own measure decides these two.
        label.visibility = VISIBLE
        if (!live) waves.visibility = GONE
        (label.layoutParams as LayoutParams).apply {
            // A long message gives way to its action.
            width = if (live) LayoutParams.WRAP_CONTENT else 0
            weight = if (live) 0f else 1000f
        }
        pill.contentDescription = listOfNotNull(context.getString(says), offers?.let(context::getString)).joinToString(". ")
        pill.requestLayout()
    }

    fun level(level: Float) {
        waves.level = level
    }

    private fun text(font: String) = TextView(context).apply {
        // dp, not sp: a larger system font must not crowd the row.
        setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16f)
        typeface = android.graphics.Typeface.create(font, android.graphics.Typeface.NORMAL)
        maxLines = 1
    }

    private fun dp(v: Int) = (v * density).roundToInt()

    /** Bars that follow the voice, and lie flat while nothing is heard. */
    private class Waves(context: Context) : View(context) {
        private val density = resources.displayMetrics.density
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private var shown = 0f

        var ink = 0
            set(value) {
                field = value
                invalidate()
            }

        var level = 0f
            set(value) {
                field = value
                // Up at once, down gently, so a syllable is seen.
                shown = if (value == 0f) 0f else maxOf(value, shown * 0.7f)
                invalidate()
            }

        override fun onDraw(canvas: Canvas) {
            paint.color = ink
            val wide = 3 * density
            val step = (width - wide) / (SHAPE.size - 1)
            for ((i, share) in SHAPE.withIndex()) {
                val half = (wide + (height - wide) * share * shown) / 2
                canvas.drawRoundRect(i * step, height / 2f - half, i * step + wide, height / 2f + half, wide / 2, wide / 2, paint)
            }
        }

        private companion object {
            val SHAPE = floatArrayOf(0.35f, 0.65f, 1f, 0.55f, 0.85f, 0.4f)
        }
    }

    private companion object {
        const val HEIGHT_DP = 38
        const val ICON_DP = 22
        const val GAP_DP = 8
        const val WAVES_DP = 33
    }
}
