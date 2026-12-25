package io.github.ngosen.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyChooserTest {
    // 1000 x 400: four 100 px rows; q spans [0, 100), o [800, 900), p [900, 1000).
    private val g = Geometry(Layouts.LETTERS, 1000f, 400f)

    /** A ranker that scores each letter with [score], as the core does in one call. */
    private fun each(score: (String) -> Double): (List<String>) -> DoubleArray =
        { keys -> DoubleArray(keys.size) { score(keys[it]) } }

    private fun chosen(c: KeyChooser, x: Float, y: Float, score: ((String) -> Double)? = null) =
        c.choose(g, x, y, score?.let(::each)).key.key.let { if (it.kind == KeyKind.CHAR) it.text else it.kind.name }

    @Test
    fun withNothingLearnedAndNoWordScoresEveryTouchTypesTheKeyUnderIt() {
        for (layout in listOf(Layouts.LETTERS, Layouts.LETTERS_WITH_DIGITS)) {
            val geo = Geometry(layout, 1080f, 640f)
            val c = KeyChooser(TouchHabits())
            var y = -10f
            while (y < 650f) {
                var x = -10f
                while (x < 1090f) {
                    assertEquals("($x, $y)", geo.keyAt(x, y), c.choose(geo, x, y, null).key)
                    x += 7f
                }
                y += 7f
            }
        }
    }

    @Test
    fun aTouchInTheMiddleOfAKeyTypesThatKeyWhateverWasLearned() {
        val h = TouchHabits()
        repeat(500) { h.learn("o", 0.45f, 0f) }
        val c = KeyChooser(h)
        // p's middle 70 %: [915, 985) across, [15, 85) down.
        assertEquals("p", chosen(c, 916f, 50f) { if (it == "o") 1.0 else 0.0 })
        assertEquals("p", chosen(c, 950f, 16f) { if (it == "o") 1.0 else 0.0 })
    }

    @Test
    fun betweenTheMiddle70And80PercentOnlyTheWordsChangeTheKey() {
        val h = TouchHabits()
        repeat(500) { h.learn("o", 0.45f, 0f) }
        val c = KeyChooser(h)
        // 912 is inside p's middle 80 % ([910, 990)) but outside its middle 70 %; o's box has
        // moved over it.
        assertEquals("p", chosen(c, 912f, 50f))
        assertEquals("p", chosen(c, 912f, 50f) { 1.0 })
        assertEquals("o", chosen(c, 912f, 50f) { if (it == "o") 1.0 else 0.0 })
    }

    @Test
    fun aLetterTheWordsLikeLessKeepsMostOfItsWeight() {
        val halfP: (String) -> Double = { if (it == "o") 1.0 else if (it == "p") 0.5 else 0.0 }
        // 12 % of a key into p: o is twice as likely, but p is nearer.
        assertEquals("p", chosen(KeyChooser(TouchHabits()), 912f, 50f, halfP))
        assertEquals("o", chosen(KeyChooser(TouchHabits(), floor = 0.0), 912f, 50f, halfP))
        // Next to the line between them, o.
        assertEquals("o", chosen(KeyChooser(TouchHabits()), 903f, 50f, halfP))
    }

    @Test
    fun aHabitOfHittingTheRightSideOfOTakesAnEdgeTouchOnPAsO() {
        val h = TouchHabits()
        repeat(500) { h.learn("o", 0.35f, 0f) }
        val c = KeyChooser(h)
        assertEquals(0.25f, h.offset("o").dx, 1e-4f)
        // 905 is inside p but outside its core; o's box has moved from [800, 900) to [825, 925).
        assertEquals("o", chosen(c, 905f, 50f))
        assertEquals("p", chosen(KeyChooser(TouchHabits()), 905f, 50f))
        // Past the moved box, p again, even at p's bottom edge next to l.
        assertEquals("p", chosen(c, 927f, 95f))
    }

    @Test
    fun wordScoresDecideATouchOnTheEdgeBetweenTwoLetters() {
        val c = KeyChooser(TouchHabits())
        val likesO: (String) -> Double = { if (it == "o") 0.9 else 0.01 }
        assertEquals("o", chosen(c, 905f, 50f, likesO))
        assertEquals("p", chosen(c, 950f, 50f, likesO))
    }

    @Test
    fun keysThatAreNotLettersAreNeverChosenForALetterNorChanged() {
        val h = TouchHabits()
        repeat(500) { h.learn("m", 0f, 0.4f) }
        val c = KeyChooser(h)
        val loves: (String) -> Double = { 1.0 }
        // Space, Shift, Backspace and the comma stay what is under the finger.
        for (k in g.keys.filter { it.key.kind != KeyKind.CHAR || !it.key.text[0].isLetter() }) {
            val x = k.left + 2f
            val y = k.top + 2f
            assertEquals(k, c.choose(g, x, y, each(loves)).key)
        }
        // A letter is never turned into punctuation: the bottom edge of m, above the full stop, stays m.
        assertEquals("m", chosen(c, 800f, 298f, loves))
    }

    @Test
    fun digitsAreNeverChanged() {
        // VNI's digit row types the marks: a habit must not turn one mark into another.
        val geo = Geometry(Layouts.LETTERS_WITH_DIGITS, 1000f, 500f)
        val h = TouchHabits()
        repeat(500) { h.learn("1", 0.45f, 0f) }
        val c = KeyChooser(h)
        assertEquals("2", c.choose(geo, 105f, 50f, each { 1.0 }).key.key.text)
    }

    @Test
    fun theLettersInReachAreRankedInOneCall() {
        val c = KeyChooser(TouchHabits())
        val asked = mutableListOf<List<String>>()
        c.choose(g, 905f, 50f) { keys -> asked += keys; DoubleArray(keys.size) { 1.0 } }
        assertEquals(listOf(listOf("o", "p", "l")), asked)
    }

    @Test
    fun theCoreIsNotAskedInAKeysMiddleOrWithOneLetterInReach() {
        val c = KeyChooser(TouchHabits())
        var asked = 0
        val rank: (List<String>) -> DoubleArray = { keys -> asked++; DoubleArray(keys.size) { 1.0 } }
        c.choose(g, 950f, 50f, rank)
        // The left edge of q, away from a: no other letter in reach.
        assertEquals("q", c.choose(g, 5f, 20f, rank).key.key.text)
        assertEquals(0, asked)
    }

    @Test
    fun aChoiceSaysWhetherTheWordsChangedTheKey() {
        val c = KeyChooser(TouchHabits())
        val likesO = each { if (it == "o") 0.9 else 0.01 }
        assertEquals(true, c.choose(g, 905f, 50f, likesO).byWords)
        assertEquals(false, c.choose(g, 895f, 50f, likesO).byWords)
        assertEquals(false, c.choose(g, 950f, 50f, likesO).byWords)
    }

    @Test
    fun anAnswerThatDoesNotFitLeavesDistanceToDecide() {
        val c = KeyChooser(TouchHabits())
        assertEquals("p", c.choose(g, 905f, 50f) { null }.key.key.text)
        assertEquals("p", c.choose(g, 905f, 50f) { doubleArrayOf(1.0) }.key.key.text)
    }

    @Test
    fun aWordScoreOfZeroEverywhereLeavesTheKeyUnderTheFinger() {
        val c = KeyChooser(TouchHabits())
        assertEquals("p", chosen(c, 905f, 50f) { 0.0 })
    }

    @Test
    fun withNothingLearnedAnAnswerlessCoreLeavesTheKeyUnderTheFingerEvenOnABorder() {
        val c = KeyChooser(TouchHabits())
        val answerless = listOf<(List<String>) -> DoubleArray?>(
            { null },
            { keys -> DoubleArray(keys.size) },
            { doubleArrayOf(1.0) },
        )
        for (rank in answerless) {
            // Every 4 px, so the touches land on the borders between keys and rows too.
            var y = 0f
            while (y < 400f) {
                var x = 0f
                while (x < 1000f) {
                    assertEquals("($x, $y)", g.keyAt(x, y), c.choose(g, x, y, rank).key)
                    x += 4f
                }
                y += 4f
            }
        }
    }

    @Test
    fun aWordScoreOfZeroEverywhereLeavesTheHabitsToDecide() {
        val h = TouchHabits()
        repeat(500) { h.learn("o", 0.45f, 0f) }
        // Outside p's middle 80 %, where the habit of hitting o's right side takes the touch.
        assertEquals("o", chosen(KeyChooser(h), 905f, 50f))
        assertEquals("o", chosen(KeyChooser(h), 905f, 50f) { 0.0 })
    }

    @Test
    fun scoresThatAreNegativeOrNotNumbersLeaveDistanceToDecide() {
        val c = KeyChooser(TouchHabits())
        for (bad in listOf(-1.0, Double.NaN, Double.POSITIVE_INFINITY)) {
            // o, p, l in reach: a bad score for p must not sink it below a letter no word wants.
            assertEquals("$bad", "p", chosen(c, 905f, 50f) { if (it == "p") bad else if (it == "l") 1.0 else 0.0 })
        }
    }

    // The bottom rows: b spans [550, 650) x [200, 300), the space bar [250, 750) x [300, 400).

    @Test
    fun aTouchOnTheBottomEdgeOfBTypesSpaceWhenTheWordEndsThere() {
        val c = KeyChooser(TouchHabits())
        val asked = mutableListOf<String>()
        val endsHere: (List<String>) -> DoubleArray = { keys ->
            asked += keys
            DoubleArray(keys.size) { if (keys[it] == " ") 1.0 else if (keys[it] == "b") 0.1 else 0.0 }
        }
        assertEquals(KeyKind.SPACE, c.choose(g, 600f, 295f, endsHere).key.key.kind)
        assertEquals(true, " " in asked)
        assertEquals("b", chosen(c, 600f, 295f))
    }

    @Test
    fun aTouchOnTheTopEdgeOfTheSpaceBarTypesALetterTheWordGoesOnWith() {
        val c = KeyChooser(TouchHabits())
        assertEquals("b", chosen(c, 600f, 305f) { if (it == "b") 1.0 else 0.0 })
        assertEquals("SPACE", chosen(c, 600f, 305f))
        assertEquals("SPACE", chosen(c, 600f, 305f) { 0.0 })
    }

    @Test
    fun theMiddleOfTheSpaceBarTypesSpaceEvenAtItsEnds() {
        val c = KeyChooser(TouchHabits())
        val never: (List<String>) -> DoubleArray = { error("the middle of the space bar asks no words") }
        for (x in listOf(255f, 600f, 745f)) {
            assertEquals("$x", KeyKind.SPACE, c.choose(g, x, 350f, never).key.key.kind)
        }
        assertEquals(KeyKind.SPACE, c.choose(g, 600f, 316f, never).key.key.kind)
    }

    @Test
    fun habitsAloneNeverMoveATouchBetweenALetterAndTheSpaceBar() {
        val low = TouchHabits()
        repeat(500) { low.learn("b", 0f, 0.45f) }
        assertEquals("SPACE", chosen(KeyChooser(low), 600f, 305f))
        val high = TouchHabits()
        repeat(500) { high.learn("b", 0f, -0.45f) }
        assertEquals("b", chosen(KeyChooser(high), 600f, 295f))
    }

    @Test
    fun aHabitMovingALetterAwayNeverHandsTheTouchToASpaceNoWordEndsWith() {
        val h = TouchHabits()
        repeat(500) { h.learn("n", 0f, -0.45f) }
        assertEquals("n", chosen(KeyChooser(h), 700f, 295f) { if (it == "n") 1.0 else 0.0 })
        // A word ending there that the words like far less than n is no reason either.
        assertEquals("n", chosen(KeyChooser(h), 700f, 295f) { if (it == "n") 1.0 else if (it == " ") 0.012 else 0.0 })
        // Nor one the words like nearly as much: with nothing learned it is n, so it stays n.
        val close: (String) -> Double = { if (it == "n") 1.0 else if (it == " ") 0.7 else 0.0 }
        assertEquals("n", chosen(KeyChooser(TouchHabits()), 700f, 295f, close))
        assertEquals("n", chosen(KeyChooser(h), 700f, 295f, close))
    }

    @Test
    fun aTouchOnTheSpaceBarNeverBecomesALetterAboveThePunctuation() {
        // 740 is under n ([650, 750)); m starts at 750, above the period key.
        val c = KeyChooser(TouchHabits())
        assertEquals("SPACE", chosen(c, 740f, 309f) { if (it == "m") 1.0 else 0.0 })
        assertEquals("n", chosen(c, 740f, 309f) { if (it == "n") 1.0 else 0.0 })
        // A letter beside the one above, over the bar too, is still a slip a step aside.
        assertEquals("b", chosen(c, 655f, 309f) { if (it == "b") 1.0 else 0.0 })
    }

    @Test
    fun habitsNeverDecideWhetherATouchTypesSpace() {
        val score: (String) -> Double = {
            when (it) {
                "n" -> 1.0
                "b" -> 0.3
                "v" -> 0.2
                " " -> 0.5
                else -> 0.05
            }
        }
        val fresh = KeyChooser(TouchHabits())
        val learned = listOf(Triple("n", 0f, -0.45f), Triple("n", -0.45f, 0f), Triple("b", 0f, 0.45f), Triple("b", 0.45f, 0f))
            .map { (key, dx, dy) -> KeyChooser(TouchHabits().also { h -> repeat(500) { h.learn(key, dx, dy) } }) }
        for (x in 560..740 step 15) {
            for (y in 280..299 step 3) {
                val space = chosen(fresh, x.toFloat(), y.toFloat(), score) == "SPACE"
                for (c in learned) assertEquals("($x, $y)", space, chosen(c, x.toFloat(), y.toFloat(), score) == "SPACE")
            }
        }
    }

    @Test
    fun theSpaceBarsEndsHoldAtAnyWidth() {
        // At 768 px m starts a rounding error before the bar ends.
        val geo = Geometry(Layouts.LETTERS, 768f, 400f)
        val key = KeyChooser(TouchHabits()).choose(geo, 570f, 305f, each { if (it == "m") 1.0 else 0.0 }).key.key
        assertEquals(KeyKind.SPACE, key.kind)
    }

    @Test
    fun aSpaceBarThatLosesNeverChangesWhichLetterWins() {
        val letters: (String) -> Double = {
            when (it) {
                "n" -> 0.5
                "v" -> 0.3
                "b" -> 0.1
                " " -> 0.0
                else -> 0.05
            }
        }
        val withSpace: (String) -> Double = { if (it == " ") 1.0 else letters(it) }
        val c = KeyChooser(TouchHabits())
        for (x in 560..740 step 5) {
            for (y in 205..299 step 6) {
                val got = chosen(c, x.toFloat(), y.toFloat(), withSpace)
                if (got != "SPACE") assertEquals("($x, $y)", chosen(c, x.toFloat(), y.toFloat(), letters), got)
            }
        }
    }

    @Test
    fun aLetterPastTheSpaceBarsEndNeverAsksAboutItAtAnyWidth() {
        // At 768 px m starts a rounding error before the bar ends.
        val geo = Geometry(Layouts.LETTERS, 768f, 400f)
        val key = KeyChooser(TouchHabits()).choose(geo, 575.99994f, 295f, each { if (it == " ") 1.0 else 0.0 }).key.key
        assertEquals("m", key.text)
    }

    @Test
    fun aLetterHabitsMovedOutOfReachSetsNoScoreForTheRest() {
        // v moved a quarter left is out of reach from x 590..600, though near there as drawn.
        // No Space score: as drawn v may rightly weigh on whether the touch is Space.
        val far: (String) -> Double = { if (it == "v") 100.0 else if (it == "n") 1.0 else 0.0 }
        val none: (String) -> Double = { if (it == "v") 0.0 else far(it) }
        for (up in 20..40) {
            val h = TouchHabits()
            repeat(500) { h.learn("b", 0f, -up / 100f) }
            repeat(500) { h.learn("v", -0.25f, 0f) }
            repeat(500) { h.learn("n", -0.25f, 0f) }
            val c = KeyChooser(h)
            for (x in 590..600) {
                for (y in 296..299) {
                    assertEquals("$up ($x, $y)", chosen(c, x.toFloat(), y.toFloat(), none), chosen(c, x.toFloat(), y.toFloat(), far))
                }
            }
        }
    }

    @Test
    fun aTouchOnTheSpaceBarsVeryEndCanStillBeALetter() {
        assertEquals("x", chosen(KeyChooser(TouchHabits()), 250f, 305f) { if (it == "x") 1.0 else 0.0 })
    }

    @Test
    fun aTouchPastTheEndOfTheSpaceBarNeverAsksAboutIt() {
        val c = KeyChooser(TouchHabits())
        val asked = mutableListOf<String>()
        val endsHere: (List<String>) -> DoubleArray = { keys ->
            asked += keys
            DoubleArray(keys.size) { if (keys[it] == " ") 1.0 else 0.0 }
        }
        // 10 px right of the bar's end, on m's bottom edge.
        assertEquals("m", c.choose(g, 760f, 295f, endsHere).key.key.text)
        assertEquals(false, " " in asked)
    }

    @Test
    fun aLetterBesideTheSpaceBarsEndIsNotNearIt() {
        // m spans [750, 850), above the period key, not the space bar.
        val c = KeyChooser(TouchHabits())
        assertEquals("m", chosen(c, 800f, 295f) { if (it == " ") 1.0 else 0.0 })
    }

    /** The letters a touch passes on as near, with their odds, by letter. */
    private fun near(c: KeyChooser, x: Float, y: Float, score: ((String) -> Double)? = null): Map<Char, Double> =
        c.choose(g, x, y, score?.let(::each)).near.let { t -> t.letters.indices.associate { t.letters[it] to t.odds[it] } }

    @Test
    fun aTouchInTheMiddleOfAKeyPassesNoLetterOn() {
        assertEquals(emptyMap<Char, Double>(), near(KeyChooser(TouchHabits()), 600f, 250f))
    }

    @Test
    fun aTouchOnAnEdgePassesTheLettersNearItOnWithTheirOdds() {
        // On b's right edge, next to n: n is nearly as likely; v, a key away, is out of reach.
        val odds = near(KeyChooser(TouchHabits()), 645f, 250f)
        assertEquals(setOf('n'), odds.keys.filter { odds[it]!! > 0.1 }.toSet())
        assertTrue(odds['n']!! in 0.5..1.0)
        // Words that choose n make b the letter passed on.
        val byWords = near(KeyChooser(TouchHabits()), 645f, 250f) { if (it == "n") 1.0 else 0.0 }
        assertTrue('b' in byWords && 'n' !in byWords)
        assertTrue(byWords.values.all { it in 0.0..1.0 })
    }

    @Test
    fun theSpaceBarIsNeverPassedOnAsALetter() {
        val odds = near(KeyChooser(TouchHabits()), 600f, 297f)
        assertFalse(' ' in odds)
        // Nor does a touch the space bar takes pass any letter on.
        assertEquals(emptyMap<Char, Double>(), near(KeyChooser(TouchHabits()), 600f, 305f) { if (it == " ") 1.0 else 0.0 })
    }

    @Test
    fun aHabitMovingALetterAwayLowersItsOdds() {
        val h = TouchHabits()
        repeat(500) { h.learn("n", 0.25f, 0f) }
        assertTrue(near(KeyChooser(h), 640f, 250f)['n']!! < near(KeyChooser(TouchHabits()), 640f, 250f)['n']!!)
    }
}
