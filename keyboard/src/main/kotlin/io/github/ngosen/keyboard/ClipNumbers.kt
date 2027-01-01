package io.github.ngosen.keyboard

import java.text.Normalizer

/**
 * The account, card and phone numbers in a copied message, to paste one without the words around it.
 * A number cut short or run into its neighbour could send money to a stranger, so where its ends are
 * in doubt none is given.
 */
object ClipNumbers {
    /** The numbers of [text] as they are to be pasted, in order, each once. */
    fun find(text: String): List<String> {
        val found = LinkedHashSet<String>()
        val plain = Normalizer.normalize(text.take(MAX_SCAN), Normalizer.Form.NFC).let {
            // The scan may have stopped inside a number.
            if (text.length > MAX_SCAN) it.trimEnd { c -> !c.isWhitespace() } else it
        }
        for (line in LINK.replace(plain, "\n").lineSequence()) {
            val hits = CODED.findAll(line).filter { ACCOUNT.containsMatchIn(line.take(it.range.first)) }.map { it.range.first to listOf(it.value) } +
                RUN.findAll(line).map { it.range.first to inRun(line, it) }
            for ((_, numbers) in hits.sortedBy { it.first }) found += numbers
        }
        return found.toList()
    }

    private fun inRun(line: String, run: MatchResult): List<String> {
        if (TAX_BRANCH.matches(run.value)) return listOf(run.value)
        val called = ACCOUNT.containsMatchIn(line.take(run.range.first))
        val after = line.substring(run.range.last + 1)
        val plus = run.value.startsWith("+")
        val pieces = apart(run.value.removePrefix("+").split(' '))
        return pieces.mapIndexedNotNull { n, piece ->
            val first = n == 0
            number(piece, plus && first, called && first, if (n == pieces.lastIndex) after else "")
        }
    }

    /** Cuts words of digits where the numbers on both sides are whole by themselves. */
    private fun apart(words: List<String>): List<List<String>> {
        val cut = mutableListOf(mutableListOf<String>())
        for (word in words) {
            val last = cut.last().lastOrNull()
            val marked = cut.last().any { '.' in it || '-' in it }
            if (last != null && (DATE.matches(last) || whole(word) && (whole(last) || marked))) cut += mutableListOf<String>()
            cut.last() += word
        }
        return cut.flatMap { piece ->
            // Two phone numbers in groups.
            val at = (1 until piece.size).firstOrNull { PHONE.matches(digits(piece.take(it))) && PHONE.matches(digits(piece.drop(it))) }
            if (at == null) listOf(piece) else listOf(piece.take(at), piece.drop(at))
        }
    }

    private fun number(words: List<String>, plus: Boolean, called: Boolean, after: String): String? {
        val groups = alone(words, called || plus, after) ?: return null
        val written = groups.joinToString(" ")
        val marks = written.filter { it in " .-" }.toSet()
        val parts = written.split(' ', '.', '-')
        var digits = digits(groups)
        if (plus && digits.startsWith("84")) digits = "0" + digits.drop(2)
        val fits = digits.length in (if (called) MIN_CALLED else MIN)..MAX && marks.size <= 1 && !DATE.matches(written)
        val other = !called && !plus && (amount(digits, parts, after) || '.' in marks && parts.any { it.length > 4 } || parts.all(YEAR::matches))
        return digits.takeIf { fits && !other }
    }

    /**
     * [words] without a count beside the number ("Bàn 12 0987 654 321", "0123456789 2 cái"); null where
     * such a small group may as well belong to it. [starts] when the number is known to start with the first.
     */
    private fun alone(words: List<String>, starts: Boolean, after: String): List<String>? {
        if (words.size < 2 || words.size > 2 && words.all { it.length <= 2 }) return words
        val head = !starts && words.first().length <= 2
        val tail = words.last().length <= 2
        val rest = words.drop(if (head) 1 else 0).dropLast(if (tail) 1 else 0)
        return when {
            !head && !tail -> words.takeIf { starts || it.size > 2 || it.none(::whole) }
            starts && !COUNTED.containsMatchIn(after) -> words
            PHONE.matches(digits(rest)) || rest.size == 1 && whole(rest[0]) -> rest
            // Groups of four and what is left of them, unless a thing counted follows.
            !head && !COUNTED.containsMatchIn(after) -> words
            else -> null
        }
    }

    private fun amount(digits: String, parts: List<String>, after: String): Boolean {
        if (digits[0] == '0') return false
        val thousands = parts.size > 1 && parts[0].length <= 3 && parts.drop(1).all { it.length == 3 }
        return CURRENCY.containsMatchIn(after) || thousands && parts.last() == "000" ||
            parts.size == 1 && digits.length <= 10 && digits.endsWith("0000")
    }

    private fun digits(words: List<String>) = words.joinToString("").filter { it in '0'..'9' }

    private fun whole(word: String) = word.length >= MIN && (DATE.matches(word) || digits(listOf(word)).length >= MIN)

    /** Account numbers have from 8 digits, card numbers up to 19; an old short account only where it is called one. */
    private const val MIN = 8
    private const val MIN_CALLED = 6
    private const val MAX = 19
    private const val MAX_SCAN = 2_000

    // Letters by \p{L}, not \w or \b: those know only ASCII on the JVM the tests run on.
    private val LINK = Regex("""\S*(?:://|www\.|@)\S*|[\p{L}0-9_-]+(?:\.\p{L}[\p{L}0-9_-]*)+/\S*""")
    private val RUN = Regex("""(?<![\p{L}0-9_/+]|[0-9][:,.-])\+?[0-9]+(?:[ .-][0-9]+)*(?![\p{L}0-9_/]|[:,.-][0-9])""")
    private val CODED = Regex("""(?<![\p{L}0-9_])(?=[0-9]*\p{L})(?=[0-9\p{L}]*[0-9]{5})[0-9][0-9\p{L}]{7,18}(?![\p{L}0-9_])""")
    private val TAX_BRANCH = Regex("""[0-9]{10}-[0-9]{3}""")
    private val ACCOUNT = Regex("""(?<!\p{L})(?i:stk|tk|(?:số|so) tk|(?:số |so )?(?:tài khoản|tai khoan))\s*[:.-]?\s*(?:\p{Lu}\p{L}{1,11}\s*[:.-]?\s*)?$""")
    private val DATE = Regex("""[0-3]?[0-9]([.-])[01]?[0-9]\1(?:19|20)[0-9]{2}|(?:19|20)[0-9]{2}([.-])[01]?[0-9]\2[0-3]?[0-9]""")
    private val YEAR = Regex("""(?:19|20)[0-9]{2}""")
    private val PHONE = Regex("""0[0-9]{9}""")
    private val CURRENCY = Regex("""^ ?(?i:đ|đồng|vnd|vnđ|tr|triệu|tỷ|tỉ|usd)(?!\p{L})""")
    private val COUNTED = Regex("""^ (?!(?:vcb|tcb|mb|acb|bidv|vib|vpb|tpb|stb|shb|ctg|agribank)(?!\p{L}))\p{Ll}""")
}
