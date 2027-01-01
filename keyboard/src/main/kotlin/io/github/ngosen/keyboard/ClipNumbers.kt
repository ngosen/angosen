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
        val start = text.take(MAX_SCAN).let {
            // The scan may have stopped inside a number.
            if (text.length > MAX_SCAN) it.trimEnd { c -> !c.isWhitespace() }.trimEnd { c -> !c.isLetter() } else it
        }
        val plain = Normalizer.normalize(start, Normalizer.Form.NFC).replace(HIDDEN_BREAK, " ").replace(HIDDEN, "").replace(SPACES, " ").replace(DASHES, "-")
            .replace("+84 (0) ", "+84 ").replace("+84 (0)", "+84 ").replace(PREFIX, "$1 ")
        for (line in LINK.replace(plain, "\n").lineSequence()) {
            val hits = CODED.findAll(line).filter { coded(line, it) }.map { it.range.first to listOf(it.value) } +
                RUN.findAll(line).map { it.range.first to inRun(line, it) }
            for ((_, numbers) in hits.sortedBy { it.first }) found += numbers
        }
        return found.toList()
    }

    /** Whether [before] ends by calling what follows an account, the bank's name between or not. */
    private fun account(before: String) =
        ACCOUNT.containsMatchIn(before.lowercase()) || ACCOUNT.containsMatchIn(before.replace(BANK, "").lowercase())

    private fun coded(line: String, hit: MatchResult) =
        account(before(line, hit)) && !CODE_GOES_ON.containsMatchIn(after(line, hit))

    // No more than a label or a unit: a long line has many numbers, each looking around itself.
    private fun before(line: String, hit: MatchResult) = line.substring(maxOf(0, hit.range.first - AROUND), hit.range.first)

    private fun after(line: String, hit: MatchResult) = line.substring(hit.range.last + 1).take(AROUND)

    private fun inRun(line: String, run: MatchResult): List<String> {
        val words = run.value.removePrefix("+").split(' ')
        val before = before(line, run)
        val after = after(line, run)
        val start = GLUED_BEFORE.containsMatchIn(before)
        val end = GLUED_AFTER.containsMatchIn(after)
        if (!start && !end && TAX_BRANCH.matches(run.value)) return listOf(run.value)
        if (start || end) {
            // Only a time, a date or a sum is surely not its first or last group.
            if (start && !(TIME_BEFORE.containsMatchIn(before) && words.first().length in listOf(2, 4))) return emptyList()
            if (end && !(TIME_AFTER.containsMatchIn(after.lowercase()) && words.last().length <= 3)) return emptyList()
            // "0123456789 14:30" has a number beside the time; "1903 2345 6789TCB" may not lose its end.
            val left = words.drop(if (start) 1 else 0).dropLast(if (end) 1 else 0)
            val whole = left.size == 1 && whole(left[0]) || phone(left)
            return if (whole && !run.value.startsWith("+")) listOfNotNull(number(left, plus = false, called = false, after = "")) else emptyList()
        }
        if (DASHED_BEFORE.containsMatchIn(before) || DASHED_AFTER.containsMatchIn(after)) {
            // "1903 2345 - 6789 01": one number or two.
            if (!PHONE.matches(digits(listOf(run.value))) && run.value.any { it in " .-" }) return emptyList()
        }
        // A card number in halves, or two accounts.
        if (words.zipWithNext().any { (a, b) -> HALF.matches(a) && HALF.matches(b) }) return emptyList()
        val called = account(before)
        val sum = SUM.containsMatchIn(before.lowercase())
        val plus = run.value.startsWith("+")
        val pieces = apart(words, called)
        return pieces.mapIndexedNotNull { n, piece ->
            val first = n == 0
            if (sum && first && !piece[0].startsWith("0")) return@mapIndexedNotNull null
            number(piece, plus && first, called && first, if (n == pieces.lastIndex) after else "")
        }
    }

    /** Cuts words of digits where the numbers on both sides are whole by themselves. */
    private fun apart(words: List<String>, called: Boolean): List<List<String>> {
        val cut = mutableListOf(mutableListOf<String>())
        for (word in words) {
            val last = cut.last().lastOrNull()
            val marked = cut.last().any { '.' in it || '-' in it }
            if (last != null && (DATE.matches(last) || whole(word) && (whole(last) || marked))) cut += mutableListOf<String>()
            cut.last() += word
        }
        return cut.flatMapIndexed { n, piece ->
            // A phone number in groups beside another number.
            val at = (1 until piece.size).firstOrNull {
                val (a, b) = piece.take(it) to piece.drop(it)
                phone(a) && digits(b).length >= MIN || phone(b) && digits(a).length >= MIN
            }
            when {
                at == null -> listOf(piece)
                // An account in groups may begin as a phone number does, or end as one.
                called && n == 0 && at > 1 -> emptyList()
                else -> listOf(piece.take(at), piece.drop(at))
            }
        }
    }

    private fun number(words: List<String>, plus: Boolean, called: Boolean, after: String): String? {
        val groups = (if (plus && words.size == 2 && words[0].length <= 3) words else alone(words, called || plus, after)) ?: return null
        // A whole number among groups is another one beside them, where they meet unknown.
        if (!plus && groups.size > 1 && groups.any(::whole)) return null
        val written = groups.joinToString(" ")
        val marks = written.filter { it in " .-" }.toSet()
        val parts = written.split(' ', '.', '-')
        var digits = digits(groups)
        if (plus) digits = if (digits.startsWith("84")) "0" + digits.drop(2).removePrefix("0") else "+$digits"
        if (plus && !ABROAD.matches(digits) && !(digits[0] == '0' && digits.length in 10..11)) return null
        val fits = digits.count { it != '+' } in (if (called) MIN_CALLED else MIN)..MAX && marks.size <= 1 && !DATE.matches(written)
        val other = !called && !plus && (amount(digits, parts, '.' in marks, after) || '.' in marks && parts.any { it.length > 4 } || parts.all(YEAR::matches))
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
        val one = rest.size == 1 && whole(rest[0])
        val thing = THING.containsMatchIn(after.lowercase())
        return when {
            !head && !tail -> words.takeIf { it.size > 2 || it.none(::whole) }
            !starts && phone(rest) -> rest
            head -> null
            // "0123456789 01 nguyen van a": the end of the account, or not.
            one -> rest.takeIf { thing }
            // Even groups and what is left of them, unless a thing counted follows.
            else -> words.takeIf { !thing && !COUNTED.containsMatchIn(after) && rest.all { it.length == rest[0].length } }
        }
    }

    private fun amount(digits: String, parts: List<String>, dotted: Boolean, after: String): Boolean {
        if (digits[0] == '0') return false
        val thousands = parts.size > 1 && parts[0].length <= 3 && parts.drop(1).all { it.length == 3 }
        return CURRENCY.containsMatchIn(after.lowercase()) || thousands && (dotted || parts.last() == "000") ||
            parts.size == 1 && digits.length <= 10 && digits.endsWith("0000")
    }

    /** Grouped as phone numbers are: ten digits from the middle of an account in even groups are not one. */
    private fun phone(words: List<String>) =
        PHONE.matches(digits(words)) && (words.size == 1 || words.joinToString("") { "${it.length}" } in PHONE_GROUPS)

    private fun digits(words: List<String>) = words.joinToString("").filter { it in '0'..'9' }

    private fun whole(word: String) = word.length >= MIN && (DATE.matches(word) || digits(listOf(word)).length >= MIN)

    /** Account numbers have from 8 digits, card numbers up to 19; an old short account only where it is called one. */
    private const val MIN = 8
    private const val MIN_CALLED = 6
    private const val MAX = 19
    private const val MAX_SCAN = 2_000
    private const val AROUND = 40

    // Letters by \p{L}, not \w or \b: those know only ASCII on the JVM the tests run on.
    private val LINK = Regex("""(?<!\S)\S*(?:://|www\.|@)\S*|(?<![\p{L}0-9_.-])[\p{L}0-9_-]++(?:\.\p{L}[\p{L}0-9_-]*)+/\S*""")
    private val RUN = Regex("""(?<![0-9])\+?[0-9]++(?:[ .-][0-9]++)*+""")
    private val GLUED_BEFORE = Regex("""(?:[\p{L}_/+•]|[0-9][:,.-]|\*{3})$""")
    private val GLUED_AFTER = Regex("""^(?:[\p{L}_/•]|[:,.-][0-9]|\*{3})""")

    private val TIME_BEFORE = Regex("""[0-9][:/h]$""")
    private val TIME_AFTER = Regex("""^(?:[:/][0-9]|(?:h|g|k|tr|đ)(?![\p{L}]))""")

    // One country code is known to take ten digits after it; the rest take up to fifteen in all.
    private val ABROAD = Regex("""\+(?:1[0-9]{10}|[2-9][0-9]{7,14})""")

    // "(028) 3822 1234", "(+84) 987 654 321"
    private val PREFIX = Regex("""\((\+[0-9]{1,3}|0[0-9]{1,3})\) ?""")
    private val CODED = Regex("""(?<![\p{L}0-9_])(?=[0-9]*\p{L})(?=[0-9\p{L}]*[0-9]{5})[0-9][0-9\p{L}]{7,18}(?![\p{L}0-9_])""")
    private val CODE_GOES_ON = Regex("""^(?:[ ]?[*•]|[./-][\p{L}0-9])""")
    private val TAX_BRANCH = Regex("""[0-9]{10}-[0-9]{3}""")
    // Matched in lower case: ignoring case leaves out accented letters on the JVM the tests run on.
    private val ACCOUNT = Regex("""(?<!\p{L})(?:stk|tk|(?:số |so )?(?:tài khoản|tai khoan))\s*[:.-]?\s*$""")
    private val BANK = Regex("""\p{Lu}\p{L}{1,11}\s*[:.-]?\s*$""")
    private val DATE = Regex("""[0-3]?[0-9]([.-])[01]?[0-9]\1(?:19|20)[0-9]{2}|(?:19|20)[0-9]{2}([.-])[01]?[0-9]\2[0-3]?[0-9]""")
    private val YEAR = Regex("""(?:19|20)[0-9]{2}""")
    private val PHONE = Regex("""0[0-9]{9}""")
    private val PHONE_GROUPS = setOf("433", "334", "343", "4222", "3322", "3223", "3232")
    private val CURRENCY = Regex("""^ ?(?:đ|₫|đồng|vnd|vnđ|tr|triệu|tỷ|tỉ|usd)(?!\p{L})""")
    private val SUM = Regex("""(?<!\p{L})(?:số tiền|so tien|tổng cộng|tổng tiền|tổng|thành tiền|giá)\s*(?:là\s*)?[:.-]?\s*$""")
    private val DASHED_BEFORE = Regex("""(?<![0-9])(?:[0-9][ .]?){1,7} - ?$""")
    private val DASHED_AFTER = Regex("""^ - ?(?:[0-9][ .]?){1,7}(?![0-9])""")

    // Spaces that do not break and doubled ones still hold a number together.
    private val SPACES = Regex("""[ \t\u00A0\u2000-\u200B\u202F]+""")
    // A zero-width space parts words; the other unseen characters only shape them.
    private val HIDDEN_BREAK = Regex("""[\u200B\u2063]""")
    private val HIDDEN = Regex("""\p{Cf}""")
    private val HALF = Regex("""[0-9]{8}""")
    private val DASHES = Regex("""[\u2010-\u2015\u2212]""")
    private val THING = Regex("""^ (?:cái|chiếc|người|con|hộp|thùng|bàn|lần|ngày|tháng|kg)(?!\p{L})""")
    private val COUNTED = Regex("""^ (?!(?:vcb|tcb|mb|acb|bidv|vib|vpb|tpb|stb|shb|ctg|agribank)(?!\p{L}))\p{Ll}""")
}
