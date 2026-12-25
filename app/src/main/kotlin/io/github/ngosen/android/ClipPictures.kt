// Android's own reader of the camera's turn is unsafe only before Android 8.
@file:SuppressLint("ExifInterface")

package io.github.ngosen.android

import android.annotation.SuppressLint
import android.content.ContentProvider
import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.content.res.AssetFileDescriptor
import android.database.Cursor
import android.database.MatrixCursor
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.provider.OpenableColumns
import android.system.Os
import android.system.OsConstants
import android.system.StructPollfd
import android.util.Log
import io.github.ngosen.keyboard.ClipHistory
import java.io.File
import java.io.FileNotFoundException
import java.security.MessageDigest
import java.util.concurrent.Executors
import kotlin.concurrent.thread
import kotlin.math.abs

/**
 * The files of the copied pictures in the clipboard history: the app's own copies, in private
 * storage that backups leave out, deleted once the history no longer needs them. One pasted is
 * kept for [GIVEN_MILLIS] more, since the app it went to may read it only when the user sends it.
 * Used from the main thread, except by [ClipProvider].
 */
internal object ClipPictures {
    private const val TAG = "NgoSenClips"
    private const val GIVEN = "given-"
    private const val PART = ".part"

    /** How long a picture stays readable after it was pasted. */
    private const val GIVEN_MILLIS = 60 * 60 * 1000L

    private const val MAX_BYTES = 20_000_000L
    private const val MAX_PIXELS = 120_000_000L
    private const val READ_MILLIS = 20_000L

    // An app that never answers holds its thread: only so many may.
    private const val MAX_READS = 3
    private const val THUMB_SHORT = 360

    // Only types an app may ask for by name, each with the ending that stands for it in a file's name.
    private val endings = mapOf(
        "image/png" to "png",
        "image/jpeg" to "jpg",
        "image/gif" to "gif",
        "image/webp" to "webp",
        "image/heif" to "heif",
        "image/heic" to "heic",
        "image/avif" to "avif",
    )
    private val name = Regex("""(\d{1,18})\.([a-z]{3,4})""")

    private val main = Handler(Looper.getMainLooper())
    private val disk = Executors.newSingleThreadExecutor()
    private class Store(val folder: File, val resolver: ContentResolver, val authority: String)
    private var store: Store? = null

    // Past every number an earlier process used: an app may still hold the address of one of those.
    private var last = System.currentTimeMillis()
    private val coming = mutableSetOf<Long>()
    private var reads = 0
    private val thumbs = mutableMapOf<Long, Bitmap>()
    private val sweepLater = Runnable { sweep() }

    private fun folder(context: Context) = File(context.noBackupFilesDir, "clips")

    /** Starts keeping files for the history, without those an earlier process left. */
    fun open(context: Context) {
        val app = context.applicationContext
        store = Store(folder(app), app.contentResolver, ClipProvider.authority(app))
        // The clock may have been set back since an earlier process numbered its files by it.
        last = maxOf(last, folder(app).list().orEmpty().maxOfOrNull(::number) ?: 0L)
        Clips.history.onChanged = ::sweep
        sweep()
    }

    /** Deletes what is past its time, at once: the timer stands still while the phone sleeps. */
    fun tidy() = sweep()

    fun thumb(picture: ClipHistory.Picture): Bitmap? = thumbs[picture.id]

    enum class Outcome { KEPT, TOO_BIG, NOT_READ }

    /**
     * Copies in the picture at [uri], just put on the clipboard. [done] hears what came of it,
     * with the picture when it was kept: the caller must hand that to the history at once.
     */
    fun save(uri: Uri, done: (Outcome, ClipHistory.Picture?) -> Unit) {
        val store = store ?: return
        // The keyboard reads this as itself: an address of its own files must not get them copied.
        if (uri.scheme != "content" || uri.authority?.substringAfterLast('@') == store.authority) return
        if (reads >= MAX_READS) return
        reads++
        val id = ++last
        coming += id
        thread(name = "clip-picture") {
            var outcome = Outcome.NOT_READ
            var saved: Pair<ClipHistory.Picture, Bitmap>? = null
            try {
                saved = read(store, uri, id)
                outcome = Outcome.KEPT
            } catch (_: TooBig) {
                outcome = Outcome.TOO_BIG
            } catch (e: Exception) {
                Log.w(TAG, "picture not read: ${e.javaClass.simpleName}")
            } catch (e: OutOfMemoryError) {
                Log.w(TAG, "picture too large: ${e.javaClass.simpleName}")
            }
            main.post {
                reads--
                // Not wanted any more when the user turned the pictures off meanwhile.
                if (coming.remove(id)) {
                    saved?.let { (picture, thumb) -> thumbs[picture.id] = thumb }
                    done(outcome, saved?.first)
                }
                sweep()
            }
        }
    }

    /** Lets go of pictures still being read. */
    fun cancel() {
        coming.clear()
        sweep()
    }

    /**
     * Hands [picture] to another app by the address [hand] gets, its file kept for a while from
     * now; false when the picture is gone or the app refused it.
     */
    fun give(picture: ClipHistory.Picture, hand: (Uri) -> Boolean): Boolean {
        val store = store ?: return false
        val name = "${picture.id}.${endings[picture.mime]}"
        val from = find(store.folder, name) ?: return false
        val to = File(store.folder, GIVEN + name)
        if (from != to && !from.renameTo(to)) return false
        to.setLastModified(System.currentTimeMillis())
        val taken = hand(Uri.Builder().scheme("content").authority(store.authority).appendPath(name).build())
        // Refused, it has no reader to be kept for, unless an app took it before.
        if (!taken && from != to) to.renameTo(from)
        // The hour of one handed out is counted now that there is one to count.
        sweep()
        return taken
    }

    /** The file for [name], from an address, only ever one of the pictures. */
    fun find(context: Context, name: String): File? = find(folder(context), name)

    private fun find(folder: File, name: String): File? {
        if (type(name) == null) return null
        val kept = File(folder, name)
        val given = File(folder, GIVEN + name)
        // Renamed between the two looks at worst, and only in that direction.
        return listOf(kept, given).firstOrNull { it.isFile }
    }

    /** The file for [name] while an app may read it: past its time it may still wait for the keyboard to delete it. */
    fun readable(context: Context, name: String): File? =
        find(context, name)?.takeIf { age(it) < GIVEN_MILLIS }

    // A clock set back must not keep a file for longer.
    private fun age(file: File) = abs(System.currentTimeMillis() - file.lastModified())

    fun type(name: String): String? {
        val ending = this.name.matchEntire(name)?.groupValues?.get(2) ?: return null
        return endings.entries.firstOrNull { it.value == ending }?.key
    }

    private fun number(file: String) = file.removePrefix(GIVEN).substringBefore('.').toLongOrNull() ?: 0L

    // Deletes every file nothing needs, and comes back when the next one is due.
    private fun sweep() {
        val folder = store?.folder ?: return
        val wanted = Clips.history.pictures.mapTo(HashSet()) { it.id } + coming
        // An open panel must not go on showing what has expired.
        if (thumbs.keys.retainAll(wanted)) main.post { Clips.shown?.invoke() }
        val upTo = last
        main.removeCallbacks(sweepLater)
        Clips.history.pictureLeft()?.let { main.postDelayed(sweepLater, it + 1_000) }
        disk.execute {
            var next = Long.MAX_VALUE
            folder.listFiles()?.forEach { f ->
                val id = number(f.name)
                if (id > upTo || id in wanted) return@forEach
                val age = age(f)
                if (f.name.startsWith(GIVEN) && age < GIVEN_MILLIS) next = minOf(next, GIVEN_MILLIS - age) else f.delete()
            }
            if (next != Long.MAX_VALUE) main.postDelayed(sweepLater, next + 1_000)
        }
    }

    private class TooBig : Exception()

    private fun read(store: Store, uri: Uri, id: Long): Pair<ClipHistory.Picture, Bitmap> {
        val folder = store.folder
        check(folder.isDirectory || folder.mkdirs() || folder.isDirectory)
        val part = File(folder, "$id$PART")
        try {
            val digest = copy(store.resolver, uri, part)
            val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(part.path, size)
            // What the bytes are, not what the app says they are.
            val mime = size.outMimeType
            val ending = checkNotNull(endings[mime])
            check(size.outWidth > 0 && size.outHeight > 0)
            if (size.outWidth.toLong() * size.outHeight > MAX_PIXELS) throw TooBig()
            val thumb = thumb(part, size)
            check(part.renameTo(File(folder, "$id.$ending")))
            return ClipHistory.Picture(id, mime, digest) to thumb
        } finally {
            part.delete()
        }
    }

    /** Copies what [uri] holds into [to], within the limits of size and time, and returns the digest of it. */
    private fun copy(resolver: ContentResolver, uri: Uri, to: File): String {
        val until = SystemClock.elapsedRealtime() + READ_MILLIS
        val stop = CancellationSignal()
        val timeout = Runnable { stop.cancel() }
        main.postDelayed(timeout, READ_MILLIS)
        try {
            val from = checkNotNull(resolver.openAssetFileDescriptor(uri, "r", stop))
            from.use {
                if (from.length > MAX_BYTES) throw TooBig()
                val sha = MessageDigest.getInstance("SHA-256")
                val input = from.createInputStream()
                to.outputStream().use { out ->
                    val buffer = ByteArray(64 * 1024)
                    var total = 0L
                    while (true) {
                        ready(from, until)
                        val n = input.read(buffer)
                        if (n < 0) break
                        total += n
                        if (total > MAX_BYTES) throw TooBig()
                        sha.update(buffer, 0, n)
                        out.write(buffer, 0, n)
                    }
                }
                return sha.digest().joinToString("") { "%02x".format(it) }
            }
        } finally {
            main.removeCallbacks(timeout)
        }
    }

    // A pipe may stay open and never bring anything: a plain read would wait on it for ever.
    private fun ready(from: AssetFileDescriptor, until: Long) {
        val left = until - SystemClock.elapsedRealtime()
        val poll = StructPollfd().apply {
            fd = from.fileDescriptor
            events = OsConstants.POLLIN.toShort()
        }
        check(left > 0 && Os.poll(arrayOf(poll), left.toInt()) > 0)
    }

    private fun thumb(from: File, size: BitmapFactory.Options): Bitmap {
        val less = BitmapFactory.Options().apply {
            inSampleSize = 1
            while (minOf(size.outWidth, size.outHeight) / (inSampleSize * 2) >= THUMB_SHORT) inSampleSize *= 2
        }
        // A strip thousands long and a few wide is not made smaller by that.
        while (maxOf(size.outWidth, size.outHeight) / less.inSampleSize > THUMB_SHORT * 8) less.inSampleSize *= 2
        val picture = checkNotNull(BitmapFactory.decodeFile(from.path, less))
        val turn = runCatching { ExifInterface(from.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1) }.getOrDefault(1)
        val degrees = when (turn) {
            ExifInterface.ORIENTATION_ROTATE_90, ExifInterface.ORIENTATION_TRANSPOSE -> 90f
            ExifInterface.ORIENTATION_ROTATE_180, ExifInterface.ORIENTATION_FLIP_VERTICAL -> 180f
            ExifInterface.ORIENTATION_ROTATE_270, ExifInterface.ORIENTATION_TRANSVERSE -> 270f
            else -> return picture
        }
        return Bitmap.createBitmap(picture, 0, 0, picture.width, picture.height, Matrix().apply { setRotate(degrees) }, true)
    }
}

/** Lets the app a picture was pasted into read it, and only what Android was told to let it read. */
class ClipProvider : ContentProvider() {
    override fun onCreate() = true

    override fun getType(uri: Uri): String? = name(uri)?.let(ClipPictures::type)

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (mode != "r") throw FileNotFoundException("read only")
        return ParcelFileDescriptor.open(file(uri) ?: throw FileNotFoundException(), ParcelFileDescriptor.MODE_READ_ONLY)
    }

    // Apps ask for a name and a size before they upload.
    override fun query(uri: Uri, projection: Array<String>?, selection: String?, args: Array<String>?, order: String?): Cursor? {
        val file = file(uri) ?: return null
        val columns = (projection ?: arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE))
            .filter { it == OpenableColumns.DISPLAY_NAME || it == OpenableColumns.SIZE }
        return MatrixCursor(columns.toTypedArray(), 1).apply {
            addRow(columns.map { if (it == OpenableColumns.SIZE) file.length() else name(uri) })
        }
    }

    private fun name(uri: Uri) = uri.pathSegments.singleOrNull()

    private fun file(uri: Uri) = context?.let { c -> name(uri)?.let { ClipPictures.readable(c, it) } }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<String>?) = 0
    override fun delete(uri: Uri, selection: String?, args: Array<String>?) = 0

    internal companion object {
        fun authority(context: Context) = "${context.packageName}.clips"
    }
}
