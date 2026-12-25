package io.github.ngosen.keyboard

import java.text.Normalizer

/** One emoji: its [text], the [name] TalkBack reads, and the [words] a search can find it by. */
class Emoji(val text: String, val name: String, val words: List<String>)

/** A word an emoji may stand in for: still being [typing], or just ended by a Space. */
data class EmojiWord(val word: String, val typing: Boolean)

/**
 * The emoji panel's tabs, in order, and the Unicode groups each shows. Smileys and people share
 * one tab, as on the iPhone, so nine tabs leave each wide enough for a finger.
 */
enum class EmojiTab(val groups: List<String>) {
    RECENT(emptyList()),
    SMILEYS(listOf("smileys", "people")),
    ANIMALS(listOf("animals")),
    FOOD(listOf("food")),
    TRAVEL(listOf("travel")),
    ACTIVITIES(listOf("activities")),
    OBJECTS(listOf("objects")),
    SYMBOLS(listOf("symbols")),
    FLAGS(listOf("flags")),
}

/**
 * The emoji the panel offers, by Unicode group, read from the app's `emoji/emoji.txt` (made by
 * `tools/emoji-data.py`): `=group` starts a group, then one `emoji<TAB>name<TAB>word|word` line
 * per emoji.
 */
class EmojiList private constructor(private val groups: Map<String, List<Emoji>>) {
    private val byText = groups.values.flatten().associateBy { it.text }

    /** The emoji [tab] shows, in Unicode's order; none for [EmojiTab.RECENT], which the user's use fills. */
    fun of(tab: EmojiTab): List<Emoji> = tab.groups.flatMap { groups[it].orEmpty() }

    /** The emoji written [text], or null for one the list does not hold. */
    fun find(text: String): Emoji? = byText[text]

    val size get() = byText.size

    // Each emoji's words with and without marks, made on the first search.
    private val index by lazy { groups.values.flatten().map(::Indexed) }

    /**
     * The emoji whose name or words fit [query], best first: typed with or without marks ("cuoi"
     * finds what "cười" does), each word of the query starting a word of the emoji's. A query
     * typed with marks puts the emoji with those marks first, so "cưới" leads with a wedding.
     * Then a whole name or word equal to the query, then whole words, then beginnings; within
     * each, Unicode's order, which puts the common ones first.
     */
    fun search(query: String, limit: Int = SEARCH_LIMIT): List<Emoji> {
        val marked = query.lowercase().replace(NOT_WORD, " ").trim()
        val plain = fold(marked)
        val tokens = plain.split(' ').filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return emptyList()
        // Only the words typed with marks say which marks were meant: "cờ thai" wants cờ, any thai.
        val markedTokens = marked.split(' ').filter { it.isNotEmpty() && fold(it) != it }
        return index.mapIndexedNotNull { order, e ->
            if (!tokens.all { t -> e.plainWords.any { it.startsWith(t) } }) return@mapIndexedNotNull null
            val level = when {
                plain in e.plainPhrases -> 0
                tokens.all { it in e.plainWords } -> 1
                else -> 2
            }
            val misses = markedTokens.count { t -> e.words.none { it.startsWith(t) } }
            Triple(misses * 10 + level, order, e.emoji)
        }.sortedWith(compareBy({ it.first }, { it.second })).take(limit).map { it.third }
    }

    /**
     * The emoji to offer for [word] as typed, or null: our own chat words first ("haha" 😂,
     * "tim" ❤️), then an emoji whose CLDR name or word is [word] itself, marks and all. Only a
     * whole match counts, unlike [search]: an offer that is often wrong is noise in the strip.
     */
    fun suggest(word: String): Emoji? {
        val w = word.lowercase()
        if (w.isEmpty()) return null
        CHAT[w]?.let { chat -> return find(chat) ?: Emoji(chat, "", emptyList()) }
        return byPhrase[w]
    }

    // Each whole name and word, to the first emoji in Unicode's order with it: looked up per key.
    private val byPhrase by lazy {
        HashMap<String, Emoji>().also { m -> for (e in index) for (p in e.phrases) m.putIfAbsent(p, e.emoji) }
    }

    private class Indexed(val emoji: Emoji) {
        // "cờ: Việt Nam" reads as the words cờ, việt, nam.
        val phrases = (emoji.words + emoji.name)
            .map { it.lowercase().replace(NOT_WORD, " ").trim() }.filter { it.isNotEmpty() }
        val words = phrases.flatMap { it.split(' ') }.filter { it.isNotEmpty() }.toSet()
        val plainPhrases = phrases.map(::fold).toSet()
        val plainWords = words.map(::fold).toSet()
    }

    companion object {
        const val SEARCH_LIMIT = 80

        // Words of Vietnamese chats CLDR has no emoji for, or a less likely one ("tim" would find
        // 💜 through "tím"). Written for this keyboard.
        private val CHAT = mapOf(
            "haha" to "😂", "hahaha" to "😂", "hihi" to "😆", "hehe" to "😁", "huhu" to "😭",
            "hic" to "😢", "hix" to "😢", "lol" to "🤣", "wow" to "😮",
            "cười" to "😂", "khóc" to "😭", "buồn" to "😢", "vui" to "😄", "giận" to "😠",
            "tức" to "😤", "sợ" to "😱", "mệt" to "😩", "ngủ" to "😴", "ngon" to "😋", "đói" to "🤤",
            "yêu" to "❤️", "tim" to "❤️", "thương" to "🥰", "hôn" to "😘", "ôm" to "🤗",
            "like" to "👍", "ok" to "👌", "oke" to "👌", "okela" to "👌",
            "tết" to "🧧", "hoa" to "🌸", "quà" to "🎁", "tiền" to "💰", "nhà" to "🏠",
            "mưa" to "🌧️", "nắng" to "☀️", "bia" to "🍺", "cafe" to "☕", "trà" to "🍵",
            "mèo" to "🐱", "chó" to "🐶",
        )

        /** [s] in lower case without its marks, đ as d: what someone typing without marks types. */
        fun fold(s: String): String =
            Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(MARKS, "").replace('đ', 'd')

        private val MARKS = Regex("\\p{Mn}+")
        private val NOT_WORD = Regex("[^\\p{L}\\p{M}\\p{N}]+")

        fun parse(lines: Sequence<String>): EmojiList {
            val groups = linkedMapOf<String, MutableList<Emoji>>()
            var group: MutableList<Emoji>? = null
            for (line in lines) {
                if (line.isEmpty()) continue
                if (line.startsWith("=")) {
                    group = groups.getOrPut(line.substring(1)) { mutableListOf() }
                    continue
                }
                val parts = line.split('\t')
                val emoji = parts[0]
                if (group == null || emoji.isEmpty()) continue
                val name = parts.getOrElse(1) { "" }
                val words = parts.getOrElse(2) { "" }.split('|').filter { it.isNotEmpty() }
                group += Emoji(emoji, name, words)
            }
            return EmojiList(groups)
        }
    }
}

/**
 * The emoji the user picked from the strip for each word, so that word offers it again first:
 * at most [max] words, the least lately used dropped; stored as one `word<TAB>emoji` line each.
 */
class EmojiPicks(stored: String?, private val max: Int = MAX) {
    private val picks = LinkedHashMap<String, String>(16, 0.75f, true).apply {
        stored?.lineSequence()?.forEach { line ->
            val tab = line.indexOf('\t')
            if (tab > 0 && tab < line.length - 1) put(line.substring(0, tab), line.substring(tab + 1))
        }
    }

    init {
        trim()
    }

    /** The emoji picked last for [word], whatever its capitals. */
    fun of(word: String): String? = picks[word.lowercase()]

    /** [emoji] was picked for [word]. */
    fun use(word: String, emoji: String) {
        val w = word.lowercase()
        if (w.isEmpty() || '\t' in w || '\n' in w || emoji.isEmpty() || '\n' in emoji) return
        picks[w] = emoji
        trim()
    }

    fun encode(): String = picks.entries.joinToString("\n") { "${it.key}\t${it.value}" }

    private fun trim() {
        val it = picks.keys.iterator()
        while (picks.size > max && it.hasNext()) {
            it.next()
            it.remove()
        }
    }

    companion object {
        const val MAX = 200

        /** Both as one, stored: for a word in both, and when they are too many, [mine] stay. */
        fun merged(mine: String?, theirs: String): String = EmojiPicks(theirs).apply {
            for ((word, emoji) in EmojiPicks(mine).picks) use(word, emoji)
        }.encode()
    }
}

/** The emoji the user picked lately, newest first, at most [max]; stored as one line each. */
class EmojiRecents(stored: String?, private val max: Int = MAX) {
    var list: List<String> = decode(stored).take(max)
        private set

    /** [emoji] was just picked: it goes first. */
    fun use(emoji: String) {
        list = (listOf(emoji) + list.filter { it != emoji }).take(max)
    }

    fun encode(): String = list.joinToString("\n")

    companion object {
        const val MAX = 40

        private fun decode(stored: String?): List<String> =
            stored?.split('\n')?.filter { it.isNotEmpty() }?.distinct().orEmpty()
    }
}
