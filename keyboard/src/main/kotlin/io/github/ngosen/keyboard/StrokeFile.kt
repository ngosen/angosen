package io.github.ngosen.keyboard

import java.io.File
import java.io.RandomAccessFile

/** The [SwipeLog] lines in [file]. Not safe to use from two threads at once. */
class StrokeFile(val file: File) {
    /** How many swipes were kept, and whether anything was, swipe or not. */
    data class Kept(val strokes: Int, val any: Boolean)

    // The keys the last lines in the file were drawn over.
    private var page: Geometry? = null

    /** Adds [line], drawn over [on], whose `page` line goes first where the file does not end on it. */
    fun add(line: String, on: Geometry, density: Float) {
        val torn = torn()
        val known = page === on && !torn
        // Until this is whole, nothing is known of what the file ends on.
        page = null
        file.appendText((if (torn) "\n" else "") + (if (known) "" else SwipeLog.page(on, density) + "\n") + line + "\n")
        page = on
    }

    fun kept(): Kept =
        if (file.exists()) Kept(file.useLines { l -> l.count { it.startsWith("{\"kind\":\"stroke\"") } }, file.length() > 0) else Kept(0, false)

    /** False when the file is still there. */
    fun clear(): Boolean {
        page = null
        return file.delete() || !file.exists()
    }

    /** A write cut short left a line without its end. */
    private fun torn(): Boolean {
        if (!file.exists() || file.length() == 0L) return false
        return RandomAccessFile(file, "r").use {
            it.seek(it.length() - 1)
            it.read() != '\n'.code
        }
    }
}
