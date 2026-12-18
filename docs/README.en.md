# P26_Keyboard

[简体中文](../README.md) · **English** · [日本語](README.ja.md) · [한국어](README.ko.md) · [繁體中文（香港）](README.zh-HK.md)

An offline Android input method for the **Zinwa P26 physical keyboard**. A single row of buttons sits at the bottom, with a candidate row above it only while you type, which leaves the rest of the display for the app you are typing in.

It also supports the **Unihertz Titan 2 Elite**: choose it under Settings → Device (guessed from the phone model the first time). In Titan mode there is no button row, only the candidate row; Sym opens the symbol panel, Fn opens emoji, and Alt + a key types the symbol printed on it. In both modes `Z + P` / `Z + Backspace` turn the candidate pages.

[Download APK](https://github.com/coffeemirror/P26_Keyboard/releases/latest) · [Changelog](../CHANGELOG.md)

## Input modes

| Settings language | Available input | Typical use |
| --- | --- | --- |
| 简体中文 | Wubi 86 and English | Continue beyond four keys. Space picks the first visible candidate, and Enter inserts the raw code. |
| English | English | Tap an offline completion or spelling suggestion to replace the current word. |
| 日本語 | Japanese and English | Type romaji `nihon` → `日本`. Space picks a conversion, and Enter inserts kana. |
| 한국어 | Korean and English | Type `dkssud` → `안녕` with the 2-set layout. Space commits with a space, and Enter commits the word. |
| 繁體中文（香港） | Quick (速成) and English | Type `ofvdrfhello` in one go, then tap a candidate or press `Z + Q…O` to pick `你好嗎hello`. From four letters, Space picks the first candidate; shorter runs and Enter commit the letters as English. See the [behaviour spec](quick-spec.md). |

Use the globe button in Settings to change the interface and input profile. In the Chinese, Japanese, and Korean profiles, `Z + Space` switches between the primary mode and English.

## Physical keyboard

| Keys | Action |
| --- | --- |
| Hold a letter | Type uppercase in Wubi or English, or a doubled consonant in Korean |
| Hold `Z`, then press a letter | Type a number or symbol. Customize each key with text, a character, or an emoji. |
| `Z + Enter` | Insert a newline |
| With an empty composition, hold `X` before `A / C / V` | Select all, copy, or paste |
| With an empty composition, hold `X` before `J / L / K / I` | Move the cursor left, right, down, or up |

## On-screen button row

| Key | Use |
| --- | --- |
| Shift | One tap makes the next letter an English capital. A double tap locks capitals until the next tap |
| 😊 | Opens the emoji pane: the first tab is the recently used emoji, then one tab per group; scroll up and down, tap to type. The physical keys type as usual while it is open. Tap `⌄` to close it. The small mark in the key's corner (五 / 速 / EN) is the current input mode; a long press opens the system input method picker |
| `, ' : ! ? .` | Types the plain ASCII character. Long-press `,` to switch between the language and English |
| `@123` | Opens the symbol panel (two pages; the dots on the right switch page). While it is open, each physical letter key types the symbol shown on its key, and Space, Enter and Backspace work as usual. Tap `⌄` to close it |

The candidate row appears only while letters are composing or there are candidates or a hint to show.

The Wubi candidate row fits words by their rendered width and shows hints for the next letter. English has about **30,000 offline words** and separate switches for next-word predictions, autocorrection on Space, spacing after a candidate, sentence capitalization, and double-space punctuation. Settings include light and dark themes and text and password test fields.

## Dictionaries

Use the **Dictionaries** card to import, export, edit, or reload individual word lists. Imports validate UTF-8 text before replacing the active dictionary.

| Dictionary | Line format | Example |
| --- | --- | --- |
| Wubi 86 | `code,candidate1,candidate2` | `gggg,琵琶` |
| English words | One lowercase word | `keyboard` |
| English next words | Previous word and candidates separated by tabs | `thank → you` |
| Japanese | `hiragana,candidate1,candidate2` | `にほん,日本,二本` |
| Korean | `Hangul,candidate1,candidate2` | `안녕,안녕하세요` |

Japanese conversion works one word at a time. Japanese and Korean come with small starter dictionaries. The Quick data is read-only and updates with the app. All data sources are listed in [third-party data](../THIRD_PARTY.md).

## Install and build

1. Download the `.apk` from [GitHub Releases](https://github.com/coffeemirror/P26_Keyboard/releases/latest), install it on the phone, and open **P26_Keyboard**.
2. In the **System setup** card, enable the input method and choose it as the current keyboard.

Local builds use JDK 21 and Android SDK 36. On Windows, run `.\gradlew.bat testDebugUnitTest assembleDebug` from the repo root. The debug APK is at `app/build/outputs/apk/debug/app-debug.apk`.
