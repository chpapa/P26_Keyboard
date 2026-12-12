package com.passport.wubi86

/** One tab of the emoji pane: its [icon], its Unicode group [name] and its emoji in keyboard order. */
data class EmojiGroup(val icon: String, val name: String, val emoji: List<String>)

/** Reads `assets/Emoji.txt`, which `data/emoji/make_emoji.py` writes from Unicode's emoji list. */
object EmojiCatalog {
    const val ASSET = "Emoji.txt"

    /** `@ icon name` starts a group, `#` a comment; any other line lists emoji separated by spaces. */
    fun parse(lines: Sequence<String>): List<EmojiGroup> {
        val groups = ArrayList<EmojiGroup>()
        var icon = ""
        var name = ""
        var emoji = ArrayList<String>()
        fun close() {
            if (emoji.isNotEmpty()) groups += EmojiGroup(icon, name, emoji)
            emoji = ArrayList()
        }
        lines.map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }.forEach { line ->
            if (line.startsWith("@")) {
                close()
                val parts = line.removePrefix("@").trim().split(' ', limit = 2)
                icon = parts[0]
                name = parts.getOrElse(1) { "" }
            } else {
                emoji += line.split(' ').filter { it.isNotEmpty() }
            }
        }
        close()
        return groups
    }
}

/** The recently used emoji, newest first, kept as one string in the preferences. */
object EmojiRecents {
    /** Four rows of the pane. */
    const val LIMIT = 40

    fun add(recents: List<String>, emoji: String): List<String> =
        (listOf(emoji) + recents.filter { it != emoji }).take(LIMIT)

    fun encode(recents: List<String>): String = recents.joinToString(" ")

    fun decode(saved: String?): List<String> = saved.orEmpty().split(' ').filter { it.isNotEmpty() }.take(LIMIT)
}
