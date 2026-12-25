package io.github.ngosen.android

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.util.TypedValue
import io.github.ngosen.keyboard.CornerRoom
import io.github.ngosen.keyboard.KeyKind
import kotlin.math.roundToInt

/** Draws keys as rendered ceramic keycaps, from the pictures tools/glazed-keys.py makes. */
internal class KeyGlaze private constructor(private val context: Context, look: Look) {
    enum class Cap { LETTER, SIDE, ACTION }

    /** The pictures of each look, named by its tint: the caps in [Cap]'s order, up and held, and what lies over them. */
    private enum class Look(
        val id: String,
        val up: List<Int>,
        val held: List<Int>,
        val texture: Int? = null,
        val corners: Int? = null,
        val spray: Int? = null,
    ) {
        CELADON(
            "celadon",
            listOf(R.drawable.glazed_celadon_key, R.drawable.glazed_celadon_mod, R.drawable.glazed_celadon_action),
            listOf(R.drawable.glazed_celadon_key_pressed, R.drawable.glazed_celadon_mod_pressed, R.drawable.glazed_celadon_action_pressed),
            texture = R.drawable.glazed_celadon_crackle,
        ),
        COBALT(
            "cobalt",
            listOf(R.drawable.glazed_cobalt_key, R.drawable.glazed_cobalt_mod, R.drawable.glazed_cobalt_action),
            listOf(R.drawable.glazed_cobalt_key_pressed, R.drawable.glazed_cobalt_mod_pressed, R.drawable.glazed_cobalt_action_pressed),
            corners = R.drawable.glazed_cobalt_corners,
            spray = R.drawable.glazed_cobalt_spray,
        ),
        EEL(
            "eel",
            listOf(R.drawable.glazed_eel_key, R.drawable.glazed_eel_mod, R.drawable.glazed_eel_action),
            listOf(R.drawable.glazed_eel_key_pressed, R.drawable.glazed_eel_mod_pressed, R.drawable.glazed_eel_action_pressed),
            texture = R.drawable.glazed_eel_mottle,
        ),
    }

    private val density = context.resources.displayMetrics.density
    private val up = look.up.map(::picture)
    private val held = look.held.map(::picture)
    private val tile = look.texture?.let(::bitmap)
    private val texture = tile?.let {
        Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            shader = BitmapShader(it, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
        }
    }
    private val corners = look.corners?.let(::bitmap)
    private val spray = look.spray?.let(::bitmap)
    private val brush = Paint(Paint.FILTER_BITMAP_FLAG)
    private val from = Rect()
    private val to = RectF()

    private fun picture(id: Int) = requireNotNull(context.getDrawable(id))

    private fun bitmap(id: Int): Bitmap = BitmapFactory.decodeResource(context.resources, id)

    /** Whether keys carry paintings, which must know where the labels are. */
    val painted: Boolean get() = corners != null || spray != null

    /**
     * The [n]th key, a [kind] one, over [face], around a label within [ink]. The picture reaches
     * past the face by the shadow it holds.
     */
    fun draw(canvas: Canvas, face: RectF, ink: RectF, cap: Cap, kind: KeyKind, pressed: Boolean, n: Int) {
        val picture = (if (pressed) held else up)[cap.ordinal]
        picture.setBounds(
            (face.left - LEFT_DP * density).roundToInt(), (face.top - TOP_DP * density).roundToInt(),
            (face.right + RIGHT_DP * density).roundToInt(), (face.bottom + BOTTOM_DP * density).roundToInt(),
        )
        picture.draw(canvas)
        if (cap != Cap.ACTION) texture(canvas, face, n)
        if (kind == KeyKind.SPACE) sprays(canvas, face, ink) else if (kind == KeyKind.CHAR && cap == Cap.LETTER) corner(canvas, face, ink, n)
    }

    private fun texture(canvas: Canvas, face: RectF, n: Int) {
        val paint = texture ?: return
        val tile = tile ?: return
        // Each key wears another piece of the tile: one net running on from key to key looks printed.
        val dx = tile.width * (n * STEP_X % 1f)
        val dy = tile.height * (n * STEP_Y % 1f)
        val inset = EDGE_DP * density
        val radius = (RADIUS_DP - EDGE_DP) * density
        canvas.save()
        canvas.translate(-dx, -dy)
        canvas.drawRoundRect(
            face.left + inset + dx, face.top + inset + dy, face.right - inset + dx, face.bottom - inset + dy, radius, radius, paint,
        )
        canvas.restore()
    }

    /** One of the small paintings in a lower corner, clear of the letter. */
    private fun corner(canvas: Canvas, face: RectF, ink: RectF, n: Int) {
        val strip = corners ?: return
        val which = (n * 5 + n / 7) % CORNERS
        // Counted, not measured: scaled to the screen, the strip is no longer a whole number of squares.
        from.set(strip.width * which / CORNERS, 0, strip.width * (which + 1) / CORNERS, strip.height)
        val mirrored = n % 2 == 1
        val beside = if (mirrored) face.right - ink.right else ink.left - face.left
        val inset = CORNER_IN_DP * density
        val most = minOf(CORNER_DP * density, face.height() * CORNER_SHARE)
        val size = CornerRoom.size(beside, face.bottom - ink.bottom, inset, most, CORNER_LEAST_DP * density) ?: return
        painted(canvas, strip, face, size, size, inset, mirrored)
    }

    /** The lotus at both ends of the space bar, facing in to the name, or none where it leaves no room. */
    private fun sprays(canvas: Canvas, face: RectF, ink: RectF) {
        val picture = spray ?: return
        from.set(0, 0, picture.width, picture.height)
        val inset = SPRAY_IN_DP * density
        val across = minOf(face.width() * SPRAY_SHARE, ink.left - face.left - inset)
        val scale = minOf(1f, (face.height() - 2 * inset) / picture.height, across / picture.width)
        if (scale < SPRAY_LEAST) return
        for (mirrored in listOf(false, true)) {
            painted(canvas, picture, face, picture.width * scale, picture.height * scale, inset, mirrored)
        }
    }

    /** The part [from] of [picture] in the lower left corner of [face], or mirrored in the right one. */
    private fun painted(canvas: Canvas, picture: Bitmap, face: RectF, width: Float, height: Float, inset: Float, mirrored: Boolean) {
        to.set(face.left + inset, face.bottom - inset - height, face.left + inset + width, face.bottom - inset)
        canvas.save()
        if (mirrored) canvas.scale(-1f, 1f, face.centerX(), 0f)
        canvas.drawBitmap(picture, from, to, brush)
        canvas.restore()
    }

    companion object {
        /** The glaze of [context]'s colours, or null when their keys are flat. */
        fun of(context: Context): KeyGlaze? {
            val id = TypedValue()
            context.theme.resolveAttribute(R.attr.glaze, id, true)
            return Look.entries.find { it.id == id.string?.toString() }?.let { KeyGlaze(context, it) }
        }

        // The shadow's room in the pictures, as in tools/glazed-keys.py.
        private const val LEFT_DP = 3
        private const val TOP_DP = 3
        private const val RIGHT_DP = 4
        private const val BOTTOM_DP = 7

        private const val RADIUS_DP = 7.5f
        private const val EDGE_DP = 1.5f

        // Far from any simple fraction, so near keys never share a piece.
        private const val STEP_X = 0.618f
        private const val STEP_Y = 0.414f

        // Side by side in their picture.
        private const val CORNERS = 6
        private const val CORNER_DP = 11f
        private const val CORNER_LEAST_DP = 4.5f
        private const val CORNER_SHARE = 0.26f
        private const val CORNER_IN_DP = 3.4f
        private const val SPRAY_LEAST = 0.4f
        private const val SPRAY_SHARE = 0.25f
        private const val SPRAY_IN_DP = 4f
    }
}
