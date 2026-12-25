// Android's own reader of the camera's turn is unsafe only before Android 8.
@file:SuppressLint("ExifInterface")

package io.github.ngosen.android

import android.annotation.SuppressLint
import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import io.github.ngosen.keyboard.BackupThemes
import io.github.ngosen.keyboard.OwnTheme
import io.github.ngosen.keyboard.PhotoFit
import java.io.File
import java.io.IOException
import java.util.concurrent.Executors
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** The darkest and lightest colour in each cell of a coarse grid over the photo. */
internal class Spots(val darkest: IntArray, val lightest: IntArray, val wide: Int) {
    val high get() = darkest.size / wide
}

/** The photo as drawn, and its spots: for all of it first, then finer ones for when it is enlarged. */
internal class Photo(val version: Int, val picture: Bitmap, private val levels: List<Spots>) {
    fun spots(zoom: Float): Spots = levels[(if (zoom <= 1f) 0 else if (zoom <= 2f) 1 else 2).coerceAtMost(levels.lastIndex)]
}

/**
 * The user's photo behind the keys: the app's own copy, made small, in private storage that backups
 * leave out. The keyboard and the settings share the one kept in memory. Used from the main thread.
 */
internal object Photos {
    private const val TAG = "NgoSenPhoto"

    // Enough to enlarge a part of it and still know the picture; about 12 MB in memory.
    private const val MOST_PIXELS = 3_000_000
    private const val THUMB_LONG = 200

    // A detail smaller than a letter's stroke does not hide it: a spot is the mean of about that much.
    // Enlarged, the photo has more of them.
    private val SPOTS_LONG = listOf(1024, 512, 256)
    private const val CELL = 8
    private const val QUALITY = 90

    private val work = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private var kept: Photo? = null
    private val thumbs = mutableMapOf<Int, Bitmap>()
    private var thumbsAsked = 0

    private fun file(context: Context, version: Int) = File(context.filesDir, "photo-$version.jpg")

    /** Gives [done] the photo of [version], at once when it is in memory, null when it cannot be read. */
    fun load(context: Context, version: Int, done: (Photo?) -> Unit) {
        kept?.takeIf { it.version == version }?.let { return done(it) }
        val from = file(context, version)
        work.execute {
            val read = attempt { BitmapFactory.decodeFile(from.path)?.let { photo(context, version, it) } }
            main.post {
                if (read != null) kept = read
                done(read)
            }
        }
    }

    /** Forgets the photo in memory; its file stays. */
    fun release() {
        kept = null
    }

    /** Copies the picture at [uri] in as [version]; [done] hears whether it could be read. */
    fun save(context: Context, uri: Uri, version: Int, done: (Boolean) -> Unit) {
        work.execute {
            val saved = attempt {
                val picture = small(read(context, uri))
                val part = File(context.filesDir, "photo.part")
                try {
                    part.outputStream().use { check(picture.compress(Bitmap.CompressFormat.JPEG, QUALITY, it)) }
                    check(part.renameTo(file(context, version)))
                } finally {
                    part.delete()
                }
                true
            }
            main.post { done(saved == true) }
        }
    }

    /** The app's own copy of the photo of [version], to carry in a backup. */
    fun copy(context: Context, version: Int): File = file(context, version)

    /** Whether [file] is a photo as the app keeps them. */
    fun isCopy(file: File): Boolean {
        val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, size)
        // Each side was rounded, so the whole may be a little over.
        return size.outMimeType == "image/jpeg" && size.outWidth > 0 && size.outHeight > 0 &&
            size.outWidth.toLong() * size.outHeight <= MOST_PIXELS + size.outWidth + size.outHeight
    }

    /**
     * Copies in the photos of the themes of a backup that [mine] lack, from [folder] where each has its
     * number for a name; they get the numbers from [first] on. [done] hears what came of it, with
     * nothing copied when it is null.
     */
    fun takeIn(context: Context, themes: BackupThemes, folder: File, mine: List<OwnTheme>, first: Int, done: (OwnTheme.Merged?) -> Unit) {
        fun theirs(theme: OwnTheme) = File(folder, "${theme.photo}")
        fun number(theme: OwnTheme) = first + theme.photo - 1
        work.execute {
            val merged = attempt {
                OwnTheme.merged(mine, themes.all, themes.worn) { a, b ->
                    val ours = file(context, a.photo)
                    ours.length() == theirs(b).length() && ours.readBytes().contentEquals(theirs(b).readBytes())
                }.also { all ->
                    val part = File(context.filesDir, "photo.part")
                    try {
                        for (theme in all.taken) {
                            theirs(theme).copyTo(part, overwrite = true)
                            check(part.renameTo(file(context, number(theme))))
                        }
                    } catch (e: IOException) {
                        for (theme in all.taken) file(context, number(theme)).delete()
                        throw e
                    } finally {
                        part.delete()
                    }
                }
            }
            main.post { done(merged) }
        }
    }

    /** Deletes every copy up to [last] that is not one of [wanted]; a later one may still be on its way in. */
    fun clean(context: Context, wanted: Set<Int>, last: Int) {
        if (kept?.version !in wanted) kept = null
        thumbs.keys.retainAll(wanted)
        work.execute {
            context.filesDir.listFiles()?.forEach { f ->
                val version = f.name.removeSurrounding("photo-", ".jpg").toIntOrNull()
                if (version != null && version <= last && version !in wanted) f.delete()
            }
        }
    }

    /** Gives [done] a small copy of the photo of [version] for its tile, kept while the settings are open. */
    fun thumb(context: Context, version: Int, done: (Bitmap?) -> Unit) {
        thumbs[version]?.let { return done(it) }
        val from = file(context, version)
        val asked = thumbsAsked
        work.execute {
            val read = attempt {
                val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(from.path, size)
                val less = BitmapFactory.Options().apply {
                    inSampleSize = 1
                    while (maxOf(size.outWidth, size.outHeight) / (inSampleSize * 2) >= THUMB_LONG) inSampleSize *= 2
                }
                BitmapFactory.decodeFile(from.path, less)
            }
            main.post {
                // Not kept once the page that wanted it is gone.
                if (read != null && asked == thumbsAsked) thumbs[version] = read
                done(read)
            }
        }
    }

    fun releaseThumbs() {
        thumbs.clear()
        thumbsAsked++
    }

    // A photo may be damaged, gone, or too large for this phone: any of it means no photo.
    private fun <T> attempt(what: () -> T?): T? = try {
        what()
    } catch (e: Exception) {
        Log.w(TAG, "photo not read: ${e.javaClass.simpleName}")
        null
    } catch (e: OutOfMemoryError) {
        Log.w(TAG, "photo too large: ${e.javaClass.simpleName}")
        null
    }

    private fun shrink(width: Int, height: Int) = sqrt(MOST_PIXELS.toDouble() / (width.toDouble() * height)).coerceAtMost(1.0)

    private fun read(context: Context, uri: Uri): Bitmap {
        val from = context.contentResolver
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            return ImageDecoder.decodeBitmap(ImageDecoder.createSource(from, uri)) { decoder, info, _ ->
                val scale = shrink(info.size.width, info.size.height)
                decoder.setTargetSize(
                    (info.size.width * scale).roundToInt().coerceAtLeast(1), (info.size.height * scale).roundToInt().coerceAtLeast(1),
                )
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
        }
        val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        from.openInputStream(uri).use { BitmapFactory.decodeStream(it, null, size) }
        check(size.outWidth > 0 && size.outHeight > 0)
        val halves = BitmapFactory.Options().apply {
            inSampleSize = 1
            while (shrink(size.outWidth / (inSampleSize * 2), size.outHeight / (inSampleSize * 2)) < 1) inSampleSize *= 2
        }
        val picture = checkNotNull(from.openInputStream(uri).use { BitmapFactory.decodeStream(it, null, halves) })
        // Before Android 9 the decoder leaves the camera's turn to the app.
        val turn = Matrix()
        when (from.openInputStream(uri)!!.use { ExifInterface(it) }.getAttributeInt(ExifInterface.TAG_ORIENTATION, 1)) {
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> turn.setScale(-1f, 1f)
            ExifInterface.ORIENTATION_ROTATE_180 -> turn.setRotate(180f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> turn.setScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> turn.apply { setRotate(90f); postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_ROTATE_90 -> turn.setRotate(90f)
            ExifInterface.ORIENTATION_TRANSVERSE -> turn.apply { setRotate(-90f); postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_ROTATE_270 -> turn.setRotate(-90f)
        }
        return if (turn.isIdentity) picture else Bitmap.createBitmap(picture, 0, 0, picture.width, picture.height, turn, true)
    }

    // On white, as a see-through picture shows elsewhere; JPEG would make it black.
    private fun small(picture: Bitmap): Bitmap {
        val scale = shrink(picture.width, picture.height)
        if (scale == 1.0 && !picture.hasAlpha()) return picture
        val w = (picture.width * scale).roundToInt().coerceAtLeast(1)
        val h = (picture.height * scale).roundToInt().coerceAtLeast(1)
        return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also {
            it.eraseColor(Color.WHITE)
            Canvas(it).drawBitmap(Bitmap.createScaledBitmap(picture, w, h, true), 0f, 0f, null)
        }
    }

    private fun photo(context: Context, version: Int, picture: Bitmap): Photo {
        // Halved step by step, so each spot is the mean of what it stands for.
        var tiny = picture
        val levels = SPOTS_LONG.map { long ->
            while (maxOf(tiny.width, tiny.height) > long) {
                tiny = Bitmap.createScaledBitmap(tiny, (tiny.width / 2).coerceAtLeast(1), (tiny.height / 2).coerceAtLeast(1), true)
            }
            spots(tiny)
        }
        // On the graphics side only, instead of a copy there and one here; a phone short of memory
        // draws keyboards without the graphics chip, which cannot use such a copy.
        val low = context.getSystemService(ActivityManager::class.java)?.isLowRamDevice == true
        return Photo(version, if (low) picture else picture.copy(Bitmap.Config.HARDWARE, false) ?: picture, levels.reversed())
    }

    private fun spots(tiny: Bitmap): Spots {
        val colours = IntArray(tiny.width * tiny.height)
        tiny.getPixels(colours, 0, tiny.width, 0, 0, tiny.width, tiny.height)
        val wide = (tiny.width + CELL - 1) / CELL
        val high = (tiny.height + CELL - 1) / CELL
        val darkest = IntArray(wide * high) { Color.WHITE }
        val lightest = IntArray(wide * high) { Color.BLACK }
        val least = DoubleArray(wide * high) { 2.0 }
        val most = DoubleArray(wide * high) { -1.0 }
        colours.forEachIndexed { i, colour ->
            val cell = i / tiny.width / CELL * wide + i % tiny.width / CELL
            val light = PhotoFit.luminance(colour)
            if (light < least[cell]) {
                least[cell] = light
                darkest[cell] = colour
            }
            if (light > most[cell]) {
                most[cell] = light
                lightest[cell] = colour
            }
        }
        return Spots(darkest, lightest, wide)
    }
}
