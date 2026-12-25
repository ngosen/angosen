package io.github.ngosen.keyboard

/**
 * The practice screen's strokes as lines of JSON, one object a line, so a file only ever grows and
 * a torn last line loses one stroke. A `page` line gives the keys' centres for the strokes after it.
 * Only the words the screen asked for are ever in it, never what the user types elsewhere.
 */
object SwipeLog {
    const val VERSION = 1

    /** Where the letters are on [page], in px; [density] is px a dp. */
    fun page(page: Geometry, density: Float): String = buildString {
        append("{\"kind\":\"page\",\"v\":").append(VERSION)
        append(",\"density\":").append(density)
        append(",\"width\":").append(number(page.width)).append(",\"height\":").append(number(page.height))
        append(",\"keys\":{")
        page.keys.filter { it.key.kind == KeyKind.CHAR && it.key.text[0].isLetter() }.joinTo(this, ",") {
            "\"${it.key.text}\":[${number(it.centerX)},${number(it.centerY)},${number(it.right - it.left)},${number(it.bottom - it.top)}]"
        }
        append("}}")
    }

    /**
     * One swipe at [word], the [index]th of sentence [sentence]; [attempt] counts from 1 when the
     * user took the word back and swiped it again. Points are x, y and ms since the landing.
     */
    fun stroke(swipe: Swipe, word: String, sentence: Int, index: Int, attempt: Int): String = buildString {
        head("stroke", word, sentence, index, attempt)
        val t0 = swipe.points.first().ms
        append(",\"points\":[")
        swipe.points.joinTo(this, ",") { "[${number(it.x)},${number(it.y)},${it.ms - t0}]" }
        append("]}")
    }

    /** The finger was taken for a tap where [word] was to be swiped; on which key is not kept. */
    fun tap(word: String, sentence: Int, index: Int, attempt: Int): String = buildString {
        head("tap", word, sentence, index, attempt)
        append('}')
    }

    private fun StringBuilder.head(kind: String, word: String, sentence: Int, index: Int, attempt: Int) {
        append("{\"kind\":\"").append(kind).append("\",\"word\":").append(quoted(word))
        append(",\"sentence\":").append(sentence).append(",\"index\":").append(index).append(",\"try\":").append(attempt)
    }

    private fun quoted(s: String) = "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

    /** To a tenth of a pixel, with a point whatever the phone's language. */
    private fun number(v: Float): String {
        val tenths = Math.round(v * 10)
        return if (tenths % 10 == 0) "${tenths / 10}" else "${if (tenths < 0) "-" else ""}${Math.abs(tenths / 10)}.${Math.abs(tenths % 10)}"
    }
}
