package io.github.ngosen.keyboard

import kotlin.math.exp

/**
 * The other letters a touch may have meant, each with how likely it is against the letter typed
 * (0 to 1), for the core to fix a slip once the word ends.
 */
class Touch(val letters: String, val odds: DoubleArray) {
    companion object {
        val NONE = Touch("", DoubleArray(0))
    }
}

/**
 * The key a touch typed, whether the word scores made it differ from distance alone, and the
 * letters [near] it.
 */
class Choice(val key: PlacedKey, val byWords: Boolean, val near: Touch = Touch.NONE)

/**
 * Which letter, or the space bar, a touch meant. A touch in the middle of a key always types that
 * key. On a key's edge, each nearby letter is weighed by how close the touch is to it, with keys
 * moved toward where this user tends to touch them, times how well it continues the word
 * ([choose]'s `rank`); the space bar is weighed by how well the word ends there. With nothing
 * learned and no word scores, this is exactly [Geometry.keyAt].
 *
 * [floor] and [wordCore] are open for the tap bench (tools/tap-bench), which tuned them.
 */
class KeyChooser(
    private val habits: TouchHabits,
    private val floor: Double = FLOOR,
    private val wordCore: Float = WORD_CORE,
) {
    /** A key in reach: [weight] with this user's habits, [still] by the keys as drawn. */
    private class Near(val key: PlacedKey, val weight: Double, val still: Double, val tie: Float) {
        val space get() = key.key.kind == KeyKind.SPACE
    }

    /**
     * The key for a touch at ([x], [y]) on [g]. [rank] scores the keys in reach, letters and
     * " " for the space bar, one score each on any scale (0 = no word goes on with it, or ends
     * there), in one call; null, or all zero, when there is nothing to go on. An answer of the
     * wrong size, or with a negative or non-finite score, counts as none.
     */
    fun choose(g: Geometry, x: Float, y: Float, rank: ((List<String>) -> DoubleArray?)?): Choice {
        val c = pickKey(g, x, y, rank)
        return Choice(c.key, c.byWords, near(g, x, y, c.key))
    }

    /**
     * The letters near a touch on a key's edge, by distance and habits, against [chosen]: none
     * for a touch in the middle of a key, or one that typed no letter.
     */
    private fun near(g: Geometry, x: Float, y: Float, chosen: PlacedKey): Touch {
        if (chosen.key.kind != KeyKind.CHAR || !typable(chosen)) return Touch.NONE
        val under = g.keyAt(x, y)
        if (under === chosen && inCore(under, x, y, wordCore)) return Touch.NONE
        val still = under.key.kind == KeyKind.SPACE || inCore(under, x, y, CORE)
        fun weight(k: PlacedKey) = weightAt(k, if (still) STILL else habits.offset(k.key.text), x, y)
        val own = weight(chosen) ?: return Touch.NONE
        val letters = StringBuilder()
        val odds = ArrayList<Double>(4)
        for (k in g.keys) {
            if (k === chosen || k.key.kind != KeyKind.CHAR || !typable(k)) continue
            val w = weight(k) ?: continue
            letters.append(k.key.text[0])
            odds += minOf(1.0, w / own)
        }
        return Touch(letters.toString(), odds.toDoubleArray())
    }

    private fun pickKey(g: Geometry, x: Float, y: Float, rank: ((List<String>) -> DoubleArray?)?): Choice {
        val under = g.keyAt(x, y)
        if (!typable(under) || inCore(under, x, y, wordCore)) return Choice(under, false)
        // Between the two cores only the words may change the key, not the habits alone.
        val onSpace = under.key.kind == KeyKind.SPACE
        val wordsOnly = onSpace || inCore(under, x, y, CORE)
        if (rank == null && (wordsOnly || habits.isEmpty())) return Choice(under, false)
        val near = ArrayList<Near>(6)
        for (k in g.keys) {
            if (!typable(k)) continue
            // A slip between a letter and the space bar happens only over the bar: past its ends
            // are the keys above punctuation.
            val space = k.key.kind == KeyKind.SPACE
            // Half a pixel of slack: key edges are sums of floats and need not meet exactly.
            if (space && !onSpace && (x < k.left + 0.5f || x >= k.right - 0.5f)) continue
            if (onSpace && (k.right <= under.left + 0.5f || k.left >= under.right - 0.5f)) continue
            // Habits move no key there: the words alone may change it, against plain distance.
            val o = if (wordsOnly || space) STILL else habits.offset(k.key.text)
            // A key in reach either as drawn or as moved: the first decides Space, the second
            // which letter.
            val moved = weightAt(k, o, x, y)
            val still = if (o === STILL) moved else weightAt(k, STILL, x, y)
            if (moved == null && still == null) continue
            val weight = moved ?: 0.0
            // Two moved keys can overlap: the touch then goes to the nearer centre.
            val w = k.right - k.left
            val h = k.bottom - k.top
            val cx = (x - (k.left + o.dx * w + w / 2)) / w
            val cy = (y - (k.top + o.dy * h + h / 2)) / h
            near += Near(k, weight, still ?: 0.0, cx * cx + cy * cy)
        }
        // With nothing learned the distance answer is the key under the finger, borders included.
        val byShape = if (wordsOnly || habits.isEmpty()) {
            under
        } else {
            best(near, under, null) { if (near[it].space) 0.0 else near[it].weight }
        }
        // One letter in reach leaves nothing to weigh: the core is not asked.
        if (rank == null || near.size < 2) return Choice(byShape, false)
        val scores = rank(near.map { if (it.space) " " else it.key.key.text })
        if (scores == null || scores.size != near.size) return Choice(byShape, false)
        if (scores.any { !it.isFinite() || it < 0.0 }) return Choice(byShape, false)
        val top = scores.max()
        if (!(top > 0.0)) return Choice(byShape, false)
        fun byWords(i: Int, weight: Double, top: Double) = weight * (floor + (1 - floor) * scores[i] / top)
        // On an even weight the distance answer stays.
        if (onSpace) return pick(best(near, under, byShape) { byWords(it, near[it].weight, top) }, byShape)
        // Whether the touch types Space is settled on the keys as drawn, with no habit in it: a
        // habit, learned on letters only, moves which letters are near and so what the best
        // letter scores. The space bar wins on the words alone, with no floor, against every
        // letter in reach as drawn.
        val s = near.indexOfFirst { it.space }
        if (s >= 0 && scores[s] > 0.0) {
            val topStill = near.indices.filter { near[it].still > 0.0 }.maxOf { scores[it] }
            val space = near[s].still * scores[s] / topStill
            val letters = near.indices.filter { !near[it].space && near[it].still > 0.0 }
            if (letters.all { space > byWords(it, near[it].still, topStill) }) {
                return pick(near[s].key, byShape)
            }
        }
        // Otherwise habits pick among the letters, weighed against each other only: a space bar
        // that lost must not lower how far the best letter stands above the rest.
        // Only letters in reach as moved: one a habit took away sets no ceiling either.
        val topLetters = near.indices.filter { !near[it].space && near[it].weight > 0.0 }.maxOfOrNull { scores[it] } ?: 0.0
        if (!(topLetters > 0.0)) return Choice(byShape, false)
        return pick(best(near, under, byShape) { if (near[it].space) 0.0 else byWords(it, near[it].weight, topLetters) }, byShape)
    }

    private fun pick(key: PlacedKey, byShape: PlacedKey) = Choice(key, key !== byShape)

    /** How much a touch at ([x], [y]) weighs for [k] moved by [o]; null when out of reach. */
    private fun weightAt(k: PlacedKey, o: TouchHabits.Offset, x: Float, y: Float): Double? {
        val w = k.right - k.left
        val h = k.bottom - k.top
        val left = k.left + o.dx * w
        val top = k.top + o.dy * h
        val dx = maxOf(left - x, 0f, x - (left + w)) / w
        val dy = maxOf(top - y, 0f, y - (top + h)) / h
        if (dx > REACH || dy > REACH) return null
        return exp(-0.5 * ((dx / SPREAD) * (dx / SPREAD) + (dy / SPREAD) * (dy / SPREAD)))
    }

    /** The key with the top [score]; [keep], when in reach, loses only to a higher one. */
    private fun best(near: List<Near>, under: PlacedKey, keep: PlacedKey?, score: (Int) -> Double): PlacedKey {
        var best = under
        var bestScore = 0.0
        var bestTie = Float.MAX_VALUE
        val kept = near.indexOfFirst { it.key === keep }
        if (kept >= 0) {
            best = near[kept].key
            bestScore = score(kept)
            bestTie = -1f
        }
        for ((i, n) in near.withIndex()) {
            val s = score(i)
            if (s > bestScore || (s == bestScore && s > 0.0 && n.tie < bestTie)) {
                best = n.key
                bestScore = s
                bestTie = n.tie
            }
        }
        return best
    }

    // Letters and the space bar: VNI's digits are marks, and punctuation is never a slip for a
    // letter.
    private fun typable(k: PlacedKey) = k.key.kind == KeyKind.SPACE ||
        (k.key.kind == KeyKind.CHAR && k.key.text.length == 1 && k.key.text[0].isLetter())

    private fun inCore(k: PlacedKey, x: Float, y: Float, core: Float): Boolean {
        val my = (k.bottom - k.top) * (1 - core) / 2
        if (y < k.top + my || y >= k.bottom - my) return false
        // Beside the space bar are punctuation and page keys, never weighed against it.
        if (k.key.kind == KeyKind.SPACE) return true
        val mx = (k.right - k.left) * (1 - core) / 2
        return x >= k.left + mx && x < k.right - mx
    }

    private companion object {
        /** The middle part of a key, by width and height, that habits alone never change. */
        const val CORE = 0.8f
        /**
         * The middle part that always types the key. Between it and [CORE] the words can still
         * change the key: on the tap bench at 32 px this let 35% of key slips be fixed instead
         * of 27%, with no more good touches changed.
         */
        const val WORD_CORE = 0.7f
        val STILL = TouchHabits.Offset(0f, 0f)
        /** How far outside a key, in key sizes, a touch can still count for it. */
        const val REACH = 0.5f
        /** How quickly a key's weight falls off outside its box, in key sizes. */
        const val SPREAD = 0.2f
        /**
         * The share of a letter's weight kept when no word goes on with it, so that a word the
         * core does not know (a name, a code) can still be typed on a key's edge. Most fixes
         * need only a nudge: on the tap bench, 0.75 kept every fix that 0 made and changed
         * fewer good touches.
         */
        const val FLOOR = 0.75
    }
}
