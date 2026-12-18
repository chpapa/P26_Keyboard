package com.passport.quickcore

import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt

/** One learned (code, text) preference, as stored. */
data class UserEntryRow(
    /** [UserModel.SCOPE_EN], [UserModel.SCOPE_CJ3] or [UserModel.SCOPE_CJ5]. */
    val scope: Int,
    /** The letters typed; lower case except for a pinned text whose letters had capitals. */
    val code: String,
    val text: String,
    /** Decayed count as of [lastDay]. */
    val weight: Double,
    /** Days since 1970-01-01. Nothing finer than a day is kept. */
    val lastDay: Int,
    /** [UserModel.FLAG_PIN] and/or [UserModel.FLAG_ARC]. */
    val flags: Int,
)

/** One learned "this text after that text" preference, as stored. */
data class UserPairRow(val prev: String, val text: String, val weight: Double, val lastDay: Int)

/** Where changes to the user model are persisted. Called on the thread that uses the model. */
interface UserModelSink {
    fun entryChanged(row: UserEntryRow) {}
    fun entryRemoved(scope: Int, code: String, text: String) {}
    fun pairChanged(row: UserPairRow) {}
    fun pairRemoved(prev: String, text: String) {}
    fun cleared() {}

    object None : UserModelSink
}

/**
 * What the keyboard has learned from the user's explicit picks, held in memory.
 *
 * It stores only (letters, text) and (previous text, text) counts with a day stamp: no sentences,
 * no app names, no times. Counts halve every [ENTRY_HALF_LIFE_DAYS] / [PAIR_HALF_LIFE_DAYS] days.
 * Not thread-safe: use it on one thread.
 */
class UserModel(
    /** Today as days since 1970-01-01. */
    private val today: () -> Int,
    /** True if the lower-case word is in the shipped English list. */
    private val isKnownEnglish: (String) -> Boolean,
    private val sink: UserModelSink = UserModelSink.None,
) {
    private data class EntryKey(val scope: Int, val code: String, val text: String)
    private data class CodeKey(val scope: Int, val code: String)
    private data class PairKey(val prev: String, val text: String)
    private class Stat(var weight: Double, var lastDay: Int, var flags: Int = 0)

    private class PendingPick(
        val raw: String, val picked: Candidate, val prev: String?, val scope: Int, val best: Candidate?,
    )

    private val entries = HashMap<EntryKey, Stat>()
    private val byCode = HashMap<CodeKey, MutableList<EntryKey>>()
    private val pairs = HashMap<PairKey, Stat>()
    private var pending: PendingPick? = null
    private var maintainedDay = Int.MIN_VALUE

    /** Changes whenever an answer of this model may have changed. */
    var revision: Int = 0
        private set

    val entryCount: Int get() = entries.size
    val pairCount: Int get() = pairs.size

    /** Replaces the contents with stored rows; nothing is sent to the sink. */
    fun load(entryRows: List<UserEntryRow>, pairRows: List<UserPairRow>) {
        entries.clear()
        byCode.clear()
        pairs.clear()
        pending = null
        for (row in entryRows) {
            val key = EntryKey(row.scope, row.code, row.text)
            entries[key] = Stat(row.weight, row.lastDay, row.flags)
            byCode.getOrPut(CodeKey(row.scope, row.code)) { ArrayList(1) }.add(key)
        }
        for (row in pairRows) pairs[PairKey(row.prev, row.text)] = Stat(row.weight, row.lastDay)
        revision++
    }

    /** Forgets everything. */
    fun clear() {
        entries.clear()
        byCode.clear()
        pairs.clear()
        pending = null
        revision++
        sink.cleared()
    }

    /** The view of this model the decoder of one variant uses. */
    fun learning(variant: QuickVariant): QuickLearning = VariantView(variant)

    /** Applies the last pick, which was held back in case Backspace undid it. */
    fun flush() {
        val pick = pending ?: return
        pending = null
        apply(pick)
    }

    // ---- events ----

    private fun picked(raw: String, picked: Candidate, prev: String?, scope: Int, best: Candidate?) {
        flush()
        pending = PendingPick(raw, picked, prev, scope, best)
    }

    private fun undone() {
        pending = null
    }

    private fun rawCommitted(raw: String) {
        flush()
        if (raw.length !in 2..QuickFormat.MAX_ENGLISH_LETTERS || !raw.all { it in 'a'..'z' || it in 'A'..'Z' }) return
        maintainIfNewDay()
        val code = raw.lowercase()
        val key = EntryKey(SCOPE_EN, code, raw)
        val stat = bump(key, 1.0)
        // A word the shipped list does not have is offered by the decoder from its second use on.
        if (stat.flags and FLAG_ARC == 0 && effective(stat, ENTRY_HALF_LIFE_DAYS) >= 2.0 - EPSILON && !isKnownEnglish(code)) {
            stat.flags = stat.flags or FLAG_ARC
        }
        publish(key, stat)
        revision++
    }

    private fun apply(pick: PendingPick) {
        maintainIfNewDay()
        val consumed = pick.raw.take(pick.picked.consumed)
        val described = pick.picked.segments.isNotEmpty() &&
            pick.picked.segments.joinToString("") { it.text } == pick.picked.text &&
            pick.picked.segments.all { it.start in 0 until it.end && it.end <= consumed.length }
        val segments = if (described) pick.picked.segments else {
            listOf(Segment(0, consumed.length, pick.picked.text, langOf(pick.picked.text)))
        }
        // Only corrections are learned: a segment the decoder's own first reading already had, in
        // the same place, tells nothing new, and counting it would tilt every other sentence.
        val best = pick.best
        val agreed = best != null && best.text == pick.picked.text && best.consumed == pick.picked.consumed
        var prev = pick.prev
        var changed = false
        for (segment in segments) {
            val confirmed = best == null || agreed ||
                best.segments.any { it.start == segment.start && it.end == segment.end && it.text == segment.text }
            if (!confirmed) {
                val english = segment.lang == Segment.Lang.EN
                val code = consumed.substring(segment.start, segment.end).lowercase()
                val key = EntryKey(if (english) SCOPE_EN else pick.scope, code, segment.text)
                val stat = bump(key, 1.0)
                // A Chinese reading the user chose is always offered for its code from now on.
                if (!english) stat.flags = stat.flags or FLAG_ARC
                publish(key, stat)
                if (prev != null) {
                    val pairKey = PairKey(prev, segment.text)
                    val pair = pairs.getOrPut(pairKey) { Stat(0.0, today()) }
                    pair.weight = effective(pair, PAIR_HALF_LIFE_DAYS) + 1.0
                    pair.lastDay = today()
                    sink.pairChanged(UserPairRow(pairKey.prev, pairKey.text, pair.weight, pair.lastDay))
                }
                changed = true
            }
            prev = segment.text
        }
        // "Shown first next time" is only for the same letters: a pick of the first part of a
        // longer run says nothing about those letters typed alone.
        if (best != null && !agreed && pick.picked.consumed == pick.raw.length) {
            pin(pick.scope, consumed, pick.picked.text, arc = segments.size > 1)
            changed = true
        }
        if (changed) revision++
    }

    /** Makes [text] the one shown first for exactly [code] in this scope. */
    private fun pin(scope: Int, code: String, text: String, arc: Boolean) {
        val codeKey = CodeKey(scope, code)
        for (other in byCode[codeKey].orEmpty()) {
            val stat = entries[other] ?: continue
            if (other.text != text && stat.flags and FLAG_PIN != 0) {
                stat.flags = stat.flags and FLAG_PIN.inv()
                publish(other, stat)
            }
        }
        val key = EntryKey(scope, code, text)
        val stat = entries[key] ?: bump(key, 1.0)
        stat.flags = stat.flags or FLAG_PIN or (if (arc) FLAG_ARC else 0)
        publish(key, stat)
    }

    private fun bump(key: EntryKey, delta: Double): Stat {
        val stat = entries.getOrPut(key) {
            byCode.getOrPut(CodeKey(key.scope, key.code)) { ArrayList(1) }.add(key)
            Stat(0.0, today())
        }
        stat.weight = effective(stat, ENTRY_HALF_LIFE_DAYS) + delta
        stat.lastDay = today()
        return stat
    }

    private fun publish(key: EntryKey, stat: Stat) =
        sink.entryChanged(UserEntryRow(key.scope, key.code, key.text, stat.weight, stat.lastDay, stat.flags))

    private fun effective(stat: Stat, halfLifeDays: Int): Double {
        val age = today() - stat.lastDay
        return if (age <= 0) stat.weight else stat.weight * 0.5.pow(age.toDouble() / halfLifeDays)
    }

    // ---- maintenance ----

    private fun maintainIfNewDay() {
        val day = today()
        if (day == maintainedDay) return
        maintainedDay = day
        maintain()
    }

    /** Drops rows that have faded away and the weakest rows above the caps. */
    fun maintain(maxEntries: Int = MAX_ENTRIES, maxPairs: Int = MAX_PAIRS) {
        val entryWeights = entries.map { (key, stat) -> key to effective(stat, ENTRY_HALF_LIFE_DAYS) }
            .sortedByDescending { it.second }
        entryWeights.forEachIndexed { index, (key, weight) ->
            if (weight < MIN_WEIGHT || index >= maxEntries) removeEntry(key)
        }
        val pairWeights = pairs.map { (key, stat) -> key to effective(stat, PAIR_HALF_LIFE_DAYS) }
            .sortedByDescending { it.second }
        pairWeights.forEachIndexed { index, (key, weight) ->
            if (weight < MIN_WEIGHT || index >= maxPairs) {
                pairs.remove(key)
                sink.pairRemoved(key.prev, key.text)
            }
        }
        revision++
    }

    private fun removeEntry(key: EntryKey) {
        entries.remove(key)
        val codeKey = CodeKey(key.scope, key.code)
        byCode[codeKey]?.let { list ->
            list.remove(key)
            if (list.isEmpty()) byCode.remove(codeKey)
        }
        sink.entryRemoved(key.scope, key.code, key.text)
    }

    // ---- answers ----

    private fun bonus(prev: String?, text: String, lang: Segment.Lang, code: String, scope: Int): Int {
        if (entries.isEmpty() && pairs.isEmpty()) return 0
        var units = 0.0
        val entryScope = if (lang == Segment.Lang.EN) SCOPE_EN else scope
        entries[EntryKey(entryScope, code.lowercase(), text)]?.let { stat ->
            units += minOf(ENTRY_MAX_NATS, ENTRY_NATS * ln(1.0 + effective(stat, ENTRY_HALF_LIFE_DAYS)))
        }
        if (prev != null) {
            pairs[PairKey(prev, text)]?.let { stat ->
                units += minOf(PAIR_MAX_NATS, PAIR_NATS * ln(1.0 + effective(stat, PAIR_HALF_LIFE_DAYS)))
            }
        }
        return (units * QuickFormat.COST_SCALE).roundToInt()
    }

    private fun pinnedFor(raw: String, scope: Int): String? =
        byCode[CodeKey(scope, raw)]?.firstOrNull { (entries[it]?.flags ?: 0) and FLAG_PIN != 0 }?.text

    private fun wordsFor(code: String, scope: Int): List<QuickLearning.Word> {
        if (byCode.isEmpty()) return emptyList()
        var out: ArrayList<QuickLearning.Word>? = null
        fun collect(key: CodeKey) {
            for (entry in byCode[key] ?: return) {
                if ((entries[entry]?.flags ?: 0) and FLAG_ARC == 0) continue
                val lang = langOf(entry.text)
                val cost = if (lang == Segment.Lang.EN) USER_ENGLISH_COST else USER_CHINESE_COST
                val list = out ?: ArrayList<QuickLearning.Word>(2).also { out = it }
                if (list.none { it.text == entry.text }) list.add(QuickLearning.Word(entry.text, lang, cost))
            }
        }
        collect(CodeKey(scope, code))
        collect(CodeKey(SCOPE_EN, code.lowercase()))
        return out ?: emptyList()
    }

    private fun usedEnglish(code: String): Boolean =
        byCode[CodeKey(SCOPE_EN, code.lowercase())]?.any { key -> entries[key]?.let { effective(it, ENTRY_HALF_LIFE_DAYS) >= 1.0 - EPSILON } == true } == true

    private fun langOf(text: String): Segment.Lang =
        if (text.all { it.code < 0x80 }) Segment.Lang.EN else Segment.Lang.ZH

    private inner class VariantView(variant: QuickVariant) : QuickLearning {
        private val scope = if (variant == QuickVariant.CJ5) SCOPE_CJ5 else SCOPE_CJ3

        override val revision: Int get() = this@UserModel.revision

        override fun arcBonus(prev: String?, text: String, lang: Segment.Lang, code: String): Int =
            bonus(prev, text, lang, code, scope)

        override fun pickedFor(raw: String, variant: QuickVariant): String? = pinnedFor(raw, scope)

        override fun wordsFor(code: String): List<QuickLearning.Word> = wordsFor(code, scope)

        override fun usedEnglish(code: String): Boolean = this@UserModel.usedEnglish(code)

        override fun onPicked(raw: String, picked: Candidate, prev: String?, variant: QuickVariant, best: Candidate?) =
            picked(raw, picked, prev, scope, best)

        override fun onRawCommitted(raw: String) = rawCommitted(raw)

        override fun onUndo() = undone()
    }

    companion object {
        const val SCOPE_EN = 0
        const val SCOPE_CJ3 = 1
        const val SCOPE_CJ5 = 2

        /** Shown first for exactly its code. */
        const val FLAG_PIN = 1
        /** Offered by the decoder as a reading of its code, wherever the code occurs. */
        const val FLAG_ARC = 2

        const val ENTRY_HALF_LIFE_DAYS = 90
        const val PAIR_HALF_LIFE_DAYS = 45
        const val MAX_ENTRIES = 20_000
        const val MAX_PAIRS = 40_000

        private const val MIN_WEIGHT = 0.05
        private const val EPSILON = 1e-6

        // Bonus = nats per ln(1 + count), capped. Evidence in a context counts double.
        private const val ENTRY_NATS = 0.1
        private const val ENTRY_MAX_NATS = 0.4
        private const val PAIR_NATS = 3.0
        private const val PAIR_MAX_NATS = 8.0

        /** Cost (nats x 8) of a learned word before its bonus: like a mid-frequency shipped word. */
        private const val USER_ENGLISH_COST = 84
        private const val USER_CHINESE_COST = 100
    }
}
