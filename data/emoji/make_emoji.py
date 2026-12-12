#!/usr/bin/env python3
"""Writes app/src/main/assets/Emoji.txt from Unicode's emoji-test.txt.

    curl -o emoji-test.txt https://unicode.org/Public/emoji/15.1/emoji-test.txt
    python3 data/emoji/make_emoji.py emoji-test.txt app/src/main/assets/Emoji.txt

Kept: every fully-qualified emoji, in Unicode's keyboard order, one line per subgroup.
Left out: the Component group and the skin tone variants (the plain form stays).
"""
import re
import sys

# The tab of each group, in the order of the file.
ICONS = {
    "Smileys & Emotion": "😀", "People & Body": "👋", "Animals & Nature": "🐻",
    "Food & Drink": "🍔", "Travel & Places": "🚗", "Activities": "⚽",
    "Objects": "💡", "Symbols": "🔣", "Flags": "🏁",
}
SKIN_TONES = range(0x1F3FB, 0x1F400)


def main(source, target):
    version = None
    out = []
    line_items = []
    group = None

    def flush():
        if line_items:
            out.append(" ".join(line_items))
            line_items.clear()

    for line in open(source, encoding="utf-8"):
        line = line.rstrip("\n")
        if line.startswith("# Version:"):
            version = line.split(":")[1].strip()
        elif line.startswith("# group:"):
            flush()
            group = line.split(":", 1)[1].strip()
            if group in ICONS:
                out.append(f"@ {ICONS[group]} {group}")
        elif line.startswith("# subgroup:"):
            flush()
        elif group in ICONS and not line.startswith("#") and line.strip():
            match = re.match(r"([0-9A-F ]+); fully-qualified", line)
            if not match:
                continue
            points = [int(p, 16) for p in match.group(1).split()]
            if any(p in SKIN_TONES for p in points):
                continue
            line_items.append("".join(map(chr, points)))
    flush()
    header = [
        f"# Emoji for the emoji pane, from Unicode emoji-test.txt {version}. Made by data/emoji/make_emoji.py.",
        "# © Unicode, Inc. Unicode License v3: https://www.unicode.org/license.txt",
        "# '@ icon name' starts a group; the lines after it list its emoji, separated by spaces.",
    ]
    with open(target, "w", encoding="utf-8") as f:
        f.write("\n".join(header + out) + "\n")


if __name__ == "__main__":
    main(sys.argv[1], sys.argv[2])
