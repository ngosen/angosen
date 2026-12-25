package io.github.ngosen.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class EmojiTest {
    private val sample = """
        =smileys
        😂	mặt cười với nước mắt vui sướng	cười|nước mắt
        ☺️	mặt cười
        =people
        👋	vẫy tay	tay|vẫy
        =component
        =flags
        🇻🇳	cờ: Việt Nam	cờ
    """.trimIndent()

    private val list = EmojiList.parse(sample.lineSequence())

    @Test
    fun smileysAndPeopleShareATab() {
        assertEquals(listOf("😂", "☺️", "👋"), list.of(EmojiTab.SMILEYS).map { it.text })
        assertEquals(listOf("🇻🇳"), list.of(EmojiTab.FLAGS).map { it.text })
        assertEquals(emptyList<Emoji>(), list.of(EmojiTab.RECENT))
    }

    @Test
    fun anEmojiCarriesItsNameAndWords() {
        val e = list.find("😂")!!
        assertEquals("mặt cười với nước mắt vui sướng", e.name)
        assertEquals(listOf("cười", "nước mắt"), e.words)
        assertEquals(emptyList<String>(), list.find("☺️")!!.words)
        assertNull(list.find("🙂"))
    }

    @Test
    fun theShippedListHasEveryTabFilledAndNamed() {
        val file = File("../app/src/main/assets/emoji/emoji.txt")
        val shipped = EmojiList.parse(file.readLines().asSequence())
        assertTrue(shipped.size > 1800)
        for (tab in EmojiTab.entries.drop(1)) assertTrue("$tab is empty", shipped.of(tab).isNotEmpty())
        val all = EmojiTab.entries.flatMap { shipped.of(it) }
        assertEquals(shipped.size, all.size)
        assertTrue(all.all { it.name.isNotEmpty() })
        assertEquals("mặt cười với nước mắt vui sướng", shipped.find("😂")!!.name)
    }

    @Test
    fun aPickedEmojiGoesFirstOnce() {
        val recents = EmojiRecents(null)
        recents.use("😂")
        recents.use("❤️")
        recents.use("😂")
        assertEquals(listOf("😂", "❤️"), recents.list)
        assertEquals(listOf("😂", "❤️"), EmojiRecents(recents.encode()).list)
    }

    @Test
    fun recentsKeepAtMostTheirLimit() {
        val recents = EmojiRecents(null, max = 3)
        for (e in listOf("1️⃣", "2️⃣", "3️⃣", "4️⃣")) recents.use(e)
        assertEquals(listOf("4️⃣", "3️⃣", "2️⃣"), recents.list)
        assertEquals(listOf("a", "b"), EmojiRecents("a\n\nb\na\nc", max = 2).list)
    }

    private val words = EmojiList.parse(
        """
        =smileys
        😀	mặt cười toe toét	cười toe toét|mặt
        😂	mặt cười ra nước mắt	cười|nước mắt
        =people
        👰	người đội khăn voan	cô dâu|cưới
        =travel
        💒	đám cưới	nhà thờ nhỏ
        🌊	sóng nước	đại dương|sóng
        """.trimIndent().lineSequence(),
    )

    private fun find(q: String) = words.search(q).map { it.text }

    @Test
    fun searchIgnoresMarksAndCase() {
        assertEquals("cuoi duong dau", EmojiList.fold("Cười Đường Đầu"))
        assertEquals(listOf("😂", "👰", "😀", "💒"), find("cuoi"))
        assertEquals(find("cuoi"), find("  CUOI "))
    }

    @Test
    fun marksTypedPutTheirOwnWordFirst() {
        assertEquals(listOf("👰", "💒", "😂", "😀"), find("cưới"))
        assertEquals(listOf("😂", "😀", "👰", "💒"), find("cười"))
    }

    @Test
    fun everyWordOfTheQueryMustBeginAWord() {
        assertEquals(listOf("😂"), find("cuoi nuoc"))
        assertEquals(listOf("😂", "🌊"), find("nu"))
        assertEquals(listOf("🌊"), find("dai d"))
        assertEquals(emptyList<String>(), find("cuoix"))
        assertEquals(emptyList<String>(), find("   "))
    }

    @Test
    fun aWordIsOfferedOnlyAWholeMatch() {
        assertEquals("😂", words.suggest("cười")?.text)
        assertEquals("👰", words.suggest("Cưới")?.text)
        assertEquals("💒", words.suggest("đám cưới")?.text)
        // Without marks or cut short a word is still being typed; no guess at what it becomes.
        assertNull(words.suggest("cuoi"))
        assertNull(words.suggest("cườ"))
        assertNull(words.suggest(""))
        // Our own chat words, even where the list has no such emoji.
        assertEquals("😂", words.suggest("haha")?.text)
        assertEquals("❤️", words.suggest("tim")?.text)
    }

    @Test
    fun picksFromABackupComeAfterTheOnesHere() {
        val got = EmojiPicks(EmojiPicks.merged("vui\t😄", "vui\t🥳\nmưa\t☔"))
        assertEquals("😄", got.of("vui"))
        assertEquals("☔", got.of("mưa"))
        assertEquals("mưa\t☔", EmojiPicks.merged(null, "mưa\t☔"))
        // Too many together: the ones here stay.
        fun many(name: String) = (1..EmojiPicks.MAX).joinToString("\n") { "$name$it\t☔" }
        assertEquals(many("a"), EmojiPicks.merged(many("a"), many("b")))
    }

    @Test
    fun aWordOffersWhatWasPickedForItLast() {
        val picks = EmojiPicks(null, max = 2)
        picks.use("Vui", "🥳")
        assertEquals("🥳", picks.of("vui"))
        picks.use("buồn", "😞")
        picks.of("vui")
        picks.use("mưa", "☔")
        // The least lately used goes first.
        assertNull(picks.of("buồn"))
        assertEquals("🥳", EmojiPicks(picks.encode()).of("VUI"))
        assertEquals("☔", EmojiPicks("bad\n\ttab\nmưa\t☔\nx\t").of("mưa"))
    }

    @Test
    fun theShippedListFindsTypicalChatWords() {
        val shipped = EmojiList.parse(File("../app/src/main/assets/emoji/emoji.txt").readLines().asSequence())
        for (q in listOf("cuoi", "khoc", "tim", "meo", "cho", "co viet nam", "hoa", "bia")) {
            assertTrue("nothing for $q", shipped.search(q).isNotEmpty())
        }
        assertEquals("🇻🇳", shipped.search("co viet nam").first().text)
        // A word typed without marks does not cancel the marks typed on the other.
        assertEquals("🇹🇭", shipped.search("cờ thai").first().text)
        // CLDR gives the lotus "Việt Nam" as a word of its own.
        assertTrue(shipped.search("viet nam").map { it.text }.containsAll(listOf("🪷", "🇻🇳")))
    }
}
