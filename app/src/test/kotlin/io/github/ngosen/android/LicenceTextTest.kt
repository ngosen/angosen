package io.github.ngosen.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LicenceTextTest {
    @Test
    fun joinsTheLinesOfAWrappedParagraph() {
        val text = """
            |  The GNU General Public License is a free, copyleft license for
            |software and other kinds of works.
            |
            |  The licenses for most software and other practical works are designed
            |to take away your freedom to share and change the works.
        """.trimMargin()
        assertEquals(
            "The GNU General Public License is a free, copyleft license for software and other kinds of works.\n" +
                "\n" +
                "The licenses for most software and other practical works are designed to take away your freedom to share and change the works.\n",
            LicenceText.reflow(text),
        )
    }

    @Test
    fun keepsHeadingsNamesAndItemsOnTheirOwnLines() {
        val text = """
            |The MIT License (MIT)
            |
            |Copyright (C) 2018 Someone <someone@example.org>
            |Copyright (C) 2024 Someone Else
            |
            |    a) The work must carry prominent notices stating that you modified
            |    it, and giving a relevant date.
            |    b) The work must carry prominent notices stating that it is
            |    released under this License.
        """.trimMargin()
        assertEquals(
            "The MIT License (MIT)\n" +
                "\n" +
                "Copyright (C) 2018 Someone <someone@example.org>\n" +
                "Copyright (C) 2024 Someone Else\n" +
                "\n" +
                "a) The work must carry prominent notices stating that you modified it, and giving a relevant date.\n" +
                "b) The work must carry prominent notices stating that it is released under this License.\n",
            LicenceText.reflow(text),
        )
    }

    @Test
    fun keepsEachCopyrightLineOnItsOwn() {
        val text = "Copyright (C) 2018 Luong Thanh Lam <someone@example.org>, and others\n" +
            "Copyright (C) 2024 nguien <someone.else@example.org>\n"
        assertEquals(text, LicenceText.reflow(text))
    }

    @Test
    fun aMoreIndentedLineStartsAnew() {
        val text = "Licensed under the Apache License, Version 2.0, available at the address\n" +
            "      http://www.apache.org/licenses/LICENSE-2.0\n"
        assertEquals(
            "Licensed under the Apache License, Version 2.0, available at the address\n" +
                "http://www.apache.org/licenses/LICENSE-2.0\n",
            LicenceText.reflow(text),
        )
    }

    @Test
    fun aLineThatIsAWholeParagraphIsNotContinued() {
        val text = "     c.\tYou must comply with the conditions in Section 3(a) if You Share all or a substantial portion of the contents of the database.\n" +
            "For the avoidance of doubt, this Section 4 supplements and does not replace Your obligations under this Public License.\n"
        assertEquals(
            "c.\tYou must comply with the conditions in Section 3(a) if You Share all or a substantial portion of the contents of the database.\n" +
                "For the avoidance of doubt, this Section 4 supplements and does not replace Your obligations under this Public License.\n",
            LicenceText.reflow(text),
        )
    }

    @Test
    fun splitsALongTextAtParagraphs() {
        val text = (1..40).joinToString("\n\n") { "Paragraph $it, which is about forty characters." }
        val parts = LicenceText.chunks(text, 200)
        assertTrue(parts.size > 1)
        assertEquals(text, parts.joinToString("\n"))
        for (part in parts.dropLast(1)) {
            assertTrue(part.length >= 200)
            assertTrue(part.endsWith(".\n"))
        }
        assertEquals(listOf("short"), LicenceText.chunks("short", 200))
    }

    @Test
    fun readsTheSourceList() {
        val text = "ngosen-android\thttps://github.com/ngosen/angosen\t5f6bd0d82f94\tPolyForm-Noncommercial-1.0.0\n" +
            "timsen\thttps://github.com/ngosen/timsen\t\tGPL-3.0-or-later\n" +
            "broken line\n"
        val sources = LicenceText.sources(text)
        assertEquals(listOf("ngosen-android", "timsen"), sources.map { it.name })
        assertEquals("https://github.com/ngosen/angosen/tree/5f6bd0d82f94", sources[0].url)
        // Without a commit the repository itself.
        assertEquals("https://github.com/ngosen/timsen", sources[1].url)
        // Elsewhere than GitHub the tree address is not known.
        val other = LicenceText.Source("x", "https://example.org/x", "abc", "MIT")
        assertEquals("https://example.org/x", other.url)
    }

    @Test
    fun readsTheSpdxLine() {
        assertEquals("CC-BY-SA-4.0 AND ODC-By-1.0", LicenceText.spdx("The counts…\n\nSPDX-License-Identifier: CC-BY-SA-4.0 AND ODC-By-1.0\n"))
        assertEquals(null, LicenceText.spdx("no identifier here\n"))
    }

    @Test
    fun countsTheCratesOfANoticesFile() {
        val text = "bamboo-core 0.6.1\nLicence: MIT\n\nLICENSE:\n\n…\n\n\nphf 0.13.1\nLicence: MIT\n"
        assertEquals(2, LicenceText.crates(text))
    }
}
