package com.passport.wubi86

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EmojiCatalogTest {
    @Test
    fun parsesGroupsAndSkipsCommentsAndEmptyGroups() {
        val groups = EmojiCatalog.parse(
            sequenceOf("# note", "@ 😀 Smileys & Emotion", "😀 😃", "", "😄", "@ 🏁 Flags", "@ 👋 People & Body", "👋"),
        )
        assertEquals(
            listOf(
                EmojiGroup("😀", "Smileys & Emotion", listOf("😀", "😃", "😄")),
                EmojiGroup("👋", "People & Body", listOf("👋")),
            ),
            groups,
        )
    }

    @Test
    fun theShippedListHasNineGroupsWithNoRepeatsAndNoSkinTones() {
        val groups = File("src/main/assets/${EmojiCatalog.ASSET}").useLines { EmojiCatalog.parse(it) }
        assertEquals(9, groups.size)
        assertEquals("Smileys & Emotion", groups.first().name)
        assertEquals("😀", groups.first().emoji.first())
        val all = groups.flatMap { it.emoji }
        assertTrue(all.size > 1_500)
        assertEquals(all.size, all.toSet().size)
        assertFalse(all.any { emoji -> emoji.codePoints().anyMatch { it in 0x1F3FB..0x1F3FF } })
    }

    @Test
    fun aUsedEmojiMovesToTheFrontOfTheRecentsOnce() {
        var recents = emptyList<String>()
        listOf("😀", "👍", "😀").forEach { recents = EmojiRecents.add(recents, it) }
        assertEquals(listOf("😀", "👍"), recents)
        assertEquals(recents, EmojiRecents.decode(EmojiRecents.encode(recents)))
        assertEquals(emptyList<String>(), EmojiRecents.decode(null))
    }

    @Test
    fun theRecentsKeepOnlyTheNewest() {
        var recents = emptyList<String>()
        repeat(EmojiRecents.LIMIT + 5) { recents = EmojiRecents.add(recents, "e$it") }
        assertEquals(EmojiRecents.LIMIT, recents.size)
        assertEquals("e${EmojiRecents.LIMIT + 4}", recents.first())
        assertEquals("e5", recents.last())
    }
}
