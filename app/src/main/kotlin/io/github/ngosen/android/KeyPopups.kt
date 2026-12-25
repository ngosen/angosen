package io.github.ngosen.android

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.util.TypedValue
import io.github.ngosen.keyboard.AltGrid
import io.github.ngosen.keyboard.BubbleShape

/**
 * The pressed key's enlarged letter and a held key's alternates, drawn by the view that holds a
 * keyboard rather than by the keyboard, so a top-row bubble can rise over what stands above it:
 * the input method's bar, or the appearance page's strip.
 */
internal class KeyPopups(private val context: Context) {
    private val density = context.resources.displayMetrics.density
    private val face = RectF()
    private val bubble = RectF()
    private val glyph = Rect()
    private val bubblePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.getColor(R.color.key)
        setShadowLayer(8 * density, 0f, 6 * density, context.getColor(R.color.bubble_shadow))
    }
    private val bubbleTextSize =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, BUBBLE_TEXT_SP, context.resources.displayMetrics)
    private val bubbleText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.getColor(R.color.key_text)
        textAlign = Paint.Align.CENTER
        textSize = bubbleTextSize
    }

    private val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = context.getColor(R.color.key_action) }
    private val altTextSize =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, ALT_TEXT_SP, context.resources.displayMetrics)
    private val altText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = altTextSize
    }
    private val cell = RectF()
    private var lettering = Lettering.PHONE

    private fun use(new: Lettering) {
        if (lettering === new) return
        lettering = new
        new.dress(bubbleText)
        new.dress(altText)
        altText.textSize = altTextSize * new.font.scale
    }

    /** Whether [keyboard] has a bubble or alternates to draw. */
    fun shows(keyboard: KeyboardView) = keyboard.preview(face) != null || keyboard.alternates(bubble) != null

    /**
     * Draws [keyboard]'s pressed-key bubble and open alternates onto [canvas], where the keys
     * stand at [dx], [dy] in a parent [width] wide whose drawing may reach up to [top].
     */
    fun draw(canvas: Canvas, keyboard: KeyboardView, dx: Float, dy: Float, width: Float, top: Float = 0f) {
        use(keyboard.lettering)
        keyboard.alternates(bubble)?.let { drawAlternates(canvas, dx, dy, it, top) }
        val label = keyboard.preview(face) ?: return
        face.offset(dx, dy)
        // The letter must clear the finger: as on iOS 26, a tile larger than the key floats just
        // above it, over the row above. The headroom gives the top row the same room; the tile
        // is placed as if [top] were 0, since it stops only there.
        val tile = BubbleShape.tile(
            face.left, face.right, face.top - top, face.bottom - top, width, density, keyboard.previewOverKeys,
        )
        bubble.set(tile.left, tile.top + top, tile.right, tile.bottom + top)
        // After the lift it shrinks towards the key, to 95% wide and 90% tall, and fades, so it
        // ends unseen rather than vanishing at 90%.
        val left01 = keyboard.previewRemaining
        val save = if (left01 >= 1f) {
            canvas.save()
        } else {
            // The shadow's blur and its downward offset, so the layer cuts none of it.
            val reach = 24 * density
            canvas.saveLayerAlpha(
                bubble.left - reach, bubble.top - reach, bubble.right + reach, bubble.bottom + reach,
                (255 * left01).toInt(),
            )
        }
        canvas.scale(0.95f + 0.05f * left01, 0.9f + 0.1f * left01, bubble.centerX(), bubble.bottom)
        canvas.drawRoundRect(bubble, BUBBLE_RADIUS_DP * density, BUBBLE_RADIUS_DP * density, bubblePaint)
        // Short rows (landscape) make a short tile: the letter shrinks to stay inside it.
        bubbleText.textSize = minOf(bubbleTextSize, bubble.height() * BUBBLE_TEXT_FILL) * lettering.font.scale
        val wide = bubbleText.measureText(label)
        if (wide > bubble.width() * BUBBLE_TEXT_FILL) bubbleText.textSize *= bubble.width() * BUBBLE_TEXT_FILL / wide
        // A capital with stacked marks (Ấ) is taller than the font's line: it shrinks or moves
        // down to stay inside, other letters keep the line's centre.
        bubbleText.getTextBounds(label, 0, label.length, glyph)
        val room = bubble.height() * BUBBLE_GLYPH_FILL
        if (glyph.height() > room) {
            bubbleText.textSize *= room / glyph.height()
            bubbleText.getTextBounds(label, 0, label.length, glyph)
        }
        val margin = (bubble.height() - room) / 2
        val baseline = (bubble.centerY() + lettering.baseline(bubbleText))
            .coerceIn(bubble.top + margin - glyph.top, maxOf(bubble.top + margin - glyph.top, bubble.bottom - margin - glyph.bottom))
        val from = keyboard.previewFrom
        val drop = keyboard.previewDrop
        if (from == null || drop >= 1f) {
            canvas.drawText(label, bubble.centerX(), baseline, bubbleText)
        } else {
            drawMarkDrop(canvas, from, label, baseline, drop)
        }
        canvas.restoreToCount(save)
    }

    /**
     * [from] turning into [to] as the new mark lands, [drop] from 0 to 1. The letters stay where
     * they are and take on what changed inside them; what the new ones carry above or below the
     * old (the mark) falls in from a little higher.
     */
    private fun drawMarkDrop(canvas: Canvas, from: String, to: String, baseline: Float, drop: Float) {
        val x = bubble.centerX()
        bubbleText.getTextBounds(from, 0, from.length, glyph)
        val top = baseline + glyph.top
        val bottom = baseline + glyph.bottom
        val alpha = bubbleText.alpha
        canvas.drawText(from, x, baseline, bubbleText)
        // Inside the old letters' bounds (đ's stroke, a horn's root) the new ones fade in.
        bubbleText.alpha = (alpha * drop).toInt()
        canvas.save()
        canvas.clipRect(bubble.left, top, bubble.right, bottom)
        canvas.drawText(to, x, baseline, bubbleText)
        canvas.restore()
        // Above and below them, the mark falls and shows at once. One above falls onto the
        // letters; one below shows only under them, as if dropping out of them, never across.
        bubbleText.alpha = (alpha * minOf(1f, drop * 3)).toInt()
        val fall = (1 - drop) * MARK_FALL_DP * density
        drawBand(canvas, to, baseline, -fall, bubble.top + fall, top, clipFirst = false)
        drawBand(canvas, to, baseline, -fall, bottom, bubble.bottom, clipFirst = true)
        bubbleText.alpha = alpha
    }

    /**
     * [text] moved by [dy], cut to [top]..[bottom]: of the text before the move, or with
     * [clipFirst] of the place it is drawn at.
     */
    private fun drawBand(
        canvas: Canvas,
        text: String,
        baseline: Float,
        dy: Float,
        top: Float,
        bottom: Float,
        clipFirst: Boolean,
    ) {
        canvas.save()
        if (clipFirst) canvas.clipRect(bubble.left, top, bubble.right, bottom)
        canvas.translate(0f, dy)
        if (!clipFirst) canvas.clipRect(bubble.left, top, bubble.right, bottom)
        canvas.drawText(text, bubble.centerX(), baseline, bubbleText)
        canvas.restore()
    }

    private fun drawAlternates(canvas: Canvas, dx: Float, dy: Float, open: KeyboardView.OpenAlternates, top: Float) {
        bubble.offset(dx, dy)
        // A top-row popup may reach past the bar; keep it inside the window.
        if (bubble.top < top) bubble.offset(0f, top - bubble.top)
        canvas.drawRoundRect(bubble, 10 * density, 10 * density, bubblePaint)
        val pad = AltGrid.PAD_DP * density
        for ((i, alt) in open.letters.withIndex()) {
            val selected = i == open.selected
            val left = bubble.left + pad + open.grid.column(i) * open.grid.cellWidth
            val bottom = bubble.bottom - pad - open.grid.row(i) * open.grid.cellHeight
            cell.set(left, bottom - open.grid.cellHeight, left + open.grid.cellWidth, bottom)
            if (selected) canvas.drawRoundRect(cell, 7 * density, 7 * density, accentPaint)
            altText.color = context.getColor(if (selected) R.color.on_key_action else R.color.key_text)
            // At a large font setting a capital with stacked marks (Ễ) is taller than its cell: it
            // shrinks or moves to stay inside, as in the bubble.
            val size = altText.textSize
            altText.getTextBounds(alt, 0, alt.length, glyph)
            val room = cell.height() * BUBBLE_GLYPH_FILL
            if (glyph.height() > room) {
                altText.textSize = size * room / glyph.height()
                altText.getTextBounds(alt, 0, alt.length, glyph)
            }
            val highest = cell.centerY() - room / 2 - glyph.top
            val lowest = cell.centerY() + room / 2 - glyph.bottom
            val baseline = (cell.centerY() + lettering.baseline(altText)).coerceIn(highest, maxOf(highest, lowest))
            canvas.drawText(alt, cell.centerX(), baseline, altText)
            altText.textSize = size
        }
    }

    private companion object {
        const val BUBBLE_RADIUS_DP = 12

        // How far above its place a new mark starts to fall.
        const val MARK_FALL_DP = 10

        // About 80% of a row's height.
        const val BUBBLE_TEXT_SP = 42f

        // Of the tile's height (a glyph with ascender and descender spans about 1.2 em, so this
        // keeps "[" or "g" inside) and of its width.
        const val BUBBLE_TEXT_FILL = 0.68f

        // Of the tile's or the cell's height, for the letter as drawn, marks included.
        const val BUBBLE_GLYPH_FILL = 0.84f
        const val ALT_TEXT_SP = 22f
    }
}
