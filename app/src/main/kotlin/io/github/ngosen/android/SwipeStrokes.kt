package io.github.ngosen.android

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import io.github.ngosen.keyboard.Geometry
import io.github.ngosen.keyboard.StrokeFile
import java.util.concurrent.Executors

/**
 * The strokes the practice screen saved, in one file of this app's own. Reads and writes run in
 * order on one thread, also across a screen that was turned; answers come back on the main one.
 */
internal class SwipeStrokes(context: Context, private val density: Float) {
    private val store = store(context)
    private val resolver = context.applicationContext.contentResolver
    private val main = Handler(Looper.getMainLooper())

    /** Adds [line], drawn over [on], then says what is kept, or null when it could not be written. */
    fun add(line: String, on: Geometry, then: (StrokeFile.Kept?) -> Unit) = run(then) {
        store.add(line, on, density)
        store.kept()
    }

    fun count(then: (StrokeFile.Kept?) -> Unit) = run(then) { store.kept() }

    /** Deletes the file; false when it is still there. */
    fun clear(then: (Boolean?) -> Unit) = run(then) { store.clear() }

    /** Copies the file to [to], a place the user picked. */
    fun export(to: Uri, then: (Boolean?) -> Unit) = run(then) {
        resolver.openOutputStream(to, "wt")!!.use { out -> store.file.inputStream().use { it.copyTo(out) } }
        true
    }

    private fun <T> run(then: (T?) -> Unit, task: () -> T) = worker.execute {
        val got = runCatching(task).getOrNull()
        main.post { then(got) }
    }

    private companion object {
        // One of each for the process: a screen left with writes still queued shares them with the next.
        val worker = Executors.newSingleThreadExecutor()
        private var shared: StrokeFile? = null

        fun store(context: Context): StrokeFile =
            shared ?: StrokeFile(context.filesDir.resolve("swipe-strokes.jsonl")).also { shared = it }
    }
}
