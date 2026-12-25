package io.github.ngosen.android

/** Licence files as the build packs them, made to read on a narrow screen. */
object LicenceText {
    /** A list item, a numbered clause or a copyright line: each starts a line of its own. */
    private val ITEM = Regex("""^(\(?[0-9a-zA-Z]{1,3}[.)]\s|[-*•]\s|Copyright\b|©)""")

    /**
     * Hard-wrapped lines are this long. A shorter one ends a heading, a name or an address; a
     * longer one is a whole paragraph already (texts that are not wrapped, like CC BY-SA's).
     */
    private val WRAPPED = 50..110

    /**
     * Joins the lines that only wrap a paragraph, so the text flows at any width, and drops the
     * indentation, which a proportional font cannot keep anyway. A line stays on its own after a
     * blank or short line, when it is indented more than the one before, or when it starts an item
     * or a copyright line.
     */
    fun reflow(text: String): String {
        val out = StringBuilder()
        var prev: String? = null
        for (raw in text.replace("\r\n", "\n").lines()) {
            val line = raw.trimEnd()
            val body = line.trimStart()
            val p = prev
            val joins = p != null && p.isNotBlank() && body.isNotEmpty() &&
                p.trim().length in WRAPPED && indent(line) <= indent(p) && !ITEM.containsMatchIn(body)
            if (joins) {
                out.append(' ').append(body)
            } else {
                if (p != null) out.append('\n')
                out.append(body)
            }
            prev = line
        }
        return out.toString().trimEnd() + "\n"
    }

    /** The licence a notice names in its `SPDX-License-Identifier` line, if it has one. */
    fun spdx(text: String): String? = text.lineSequence()
        .map { it.trim() }
        .firstOrNull { it.startsWith(SPDX) }
        ?.removePrefix(SPDX)?.trim()?.takeIf { it.isNotEmpty() }

    /** How many crates a notices file from the build describes: each starts with its licence line. */
    fun crates(text: String): Int = text.lineSequence().count { it.startsWith("Licence: ") }

    /**
     * Splits a long text at paragraph breaks into pieces of at least [size] characters, the
     * last one shorter. Each piece but the last keeps one newline of the break, so the pieces
     * read as the text did, and joined with a newline they are the text again.
     */
    fun chunks(text: String, size: Int): List<String> {
        val out = mutableListOf<String>()
        var start = 0
        while (text.length - start > size) {
            val cut = text.indexOf("\n\n", start + size)
            if (cut < 0) break
            out += text.substring(start, cut + 1)
            start = cut + 2
        }
        out += text.substring(start)
        return out
    }

    /** A repository the build names in `licenses/source.txt`, at the commit linked. */
    data class Source(val name: String, val repository: String, val commit: String, val licence: String) {
        /** The tree at that commit on GitHub, else the repository. */
        val url: String get() =
            if (commit.isEmpty() || !repository.startsWith("https://github.com/")) repository else "$repository/tree/$commit"
    }

    /** The lines of `licenses/source.txt`: name, repository, commit and licence, tab-separated. */
    fun sources(text: String): List<Source> = text.lineSequence()
        .map { it.split('\t') }
        .filter { it.size == 4 && it[1].startsWith("https://") }
        .map { Source(it[0], it[1], it[2], it[3]) }
        .toList()

    private fun indent(line: String) = line.length - line.trimStart().length

    private const val SPDX = "SPDX-License-Identifier:"
}
