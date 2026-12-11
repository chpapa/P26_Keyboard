package com.passport.dictgen

import java.text.Normalizer

/** Derivation of Quick (速成) codes and of the character set. */
object QuickCodes {
    /** Quick reduction: first and last letter of the Cangjie code; one- and two-letter codes unchanged. */
    fun quickOf(cangjie: String): String =
        if (cangjie.length <= 2) cangjie else "${cangjie[0]}${cangjie[cangjie.length - 1]}"

    fun quickSet(cangjieCodes: Iterable<String>): Set<String> = cangjieCodes.mapTo(LinkedHashSet()) { quickOf(it) }

    /** CJK unified ideographs (URO, extensions, and the twelve unified characters in the compatibility block). */
    fun isIdeograph(cp: Int): Boolean =
        cp in 0x3400..0x4DBF || cp in 0x4E00..0x9FFF || cp in 0x20000..0x3FFFD ||
            cp == 0xFA0E || cp == 0xFA0F || cp == 0xFA11 || cp == 0xFA13 || cp == 0xFA14 || cp == 0xFA1F ||
            cp == 0xFA21 || cp == 0xFA23 || cp == 0xFA24 || cp in 0xFA27..0xFA29

    enum class Drop { NOT_IDEOGRAPH, NOT_NFC, SIMPLIFIED_ONLY }

    /**
     * Character set = Big5 (Unihan kBigFive) plus the HKSCS-2016 list, ideographs only.
     * A character is dropped as simplified-only when Unihan gives it a traditional variant other than
     * itself and it is neither in Big5, nor in kHKGlyph, nor a Hong Kong form produced by OpenCC t2hk.
     */
    fun characterSet(
        bigFive: Set<String>,
        hkscs: Collection<String>,
        hkGlyph: Set<String>,
        traditionalVariants: Map<String, Set<String>>,
        hkForms: Set<String>,
        dropped: MutableMap<String, Drop>? = null,
    ): Set<String> {
        val out = java.util.TreeSet<String>(compareBy { it.codePointAt(0) })
        for (ch in bigFive + hkscs) {
            if (!isSingleCodePoint(ch)) continue
            val reason = when {
                !isIdeograph(ch.codePointAt(0)) -> Drop.NOT_IDEOGRAPH
                !Normalizer.isNormalized(ch, Normalizer.Form.NFC) -> Drop.NOT_NFC
                ch !in bigFive && ch !in hkGlyph && ch !in hkForms &&
                    traditionalVariants[ch]?.let { ch !in it && it.isNotEmpty() } == true -> Drop.SIMPLIFIED_ONLY
                else -> null
            }
            if (reason == null) out.add(ch) else dropped?.put(ch, reason)
        }
        return out
    }

    enum class Cj3Status { UNIHAN, VOTED, NO_UNIHAN }

    class Cj3Decision(val code: String, val status: Cj3Status)

    /**
     * Cangjie 3 Quick code by majority vote. Unihan kCangjie is the primary source and is kept unless
     * another code is supported by at least two sources and by more sources than Unihan's own code.
     * A source that lists alternates supports each of them. Without a Unihan code the best supported
     * code wins; ties go to the earlier source in [others] (pass them in priority order).
     *
     * @param unihanQuick Quick code from Unihan, or null
     * @param others for each cross-check source that has the character: the Quick codes it lists
     */
    fun voteCj3(unihanQuick: String?, others: List<Set<String>>): Cj3Decision? {
        val support = LinkedHashMap<String, Int>()
        if (unihanQuick != null) support[unihanQuick] = 1
        for (codes in others) for (code in codes) support[code] = (support[code] ?: 0) + 1
        if (support.isEmpty()) return null
        if (unihanQuick != null) {
            // LinkedHashMap keeps first-seen order, so maxByOrNull prefers earlier sources on ties.
            val rival = support.entries.filter { it.key != unihanQuick }.maxByOrNull { it.value }
            return if (rival != null && rival.value >= 2 && rival.value > support.getValue(unihanQuick)) {
                Cj3Decision(rival.key, Cj3Status.VOTED)
            } else {
                Cj3Decision(unihanQuick, Cj3Status.UNIHAN)
            }
        }
        return Cj3Decision(support.entries.maxByOrNull { it.value }!!.key, Cj3Status.NO_UNIHAN)
    }

    /** Cangjie 5 tables park alternates and simplified forms under `x...` and collision codes under `z...`. */
    fun isCj5SpecialCode(cangjie: String): Boolean =
        cangjie.length > 1 && (cangjie[0] == 'x' || cangjie[0] == 'z')

    /**
     * Cangjie 5 Quick codes of one character from its full codes in table order: `x...`/`z...` entries
     * are dropped before reduction. The primary (first) code is the Cangjie 3 Quick code when the table
     * also lists it, so that the two variants differ only where Cangjie 5 really does; any other codes
     * follow as alternates.
     */
    fun cj5QuickCodes(fullCodes: List<String>, cj3Quick: String?): List<String> {
        val quick = quickSet(fullCodes.filterNot { isCj5SpecialCode(it) }).toMutableList()
        if (cj3Quick != null && quick.remove(cj3Quick)) quick.add(0, cj3Quick)
        return quick
    }
}
