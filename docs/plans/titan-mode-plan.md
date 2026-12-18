# Development plan: Titan 2 Elite mode, no candidate arrows, keyboard paging

Source paths are under `app/src/main/java/com/passport/wubi86/`; tests under `app/src/test/java/com/passport/wubi86/`. Run `./gradlew :app:testDebugUnitTest` after every milestone. One commit per milestone.

## M0 — Device verification on the Titan (no code; can start at once)
- Install the current debug APK on the Titan, enable the IME, run `adb logcat -s PassportKey:D` and press: Sym, Shift+Sym, left/right Shift alone, Alt+letter, Alt tapped then a letter, Fn, and slide on the keyboard surface.
- Record: does Sym reach the IME at all, and its `keyCode` int and name (expect scan 253 on device `TitanKey`); the meta state on Shift+letter and Alt+letter; whether a tapped (not held) Alt or Shift still sets meta on the next letter; what `touchPad` sends.
- If Sym never reaches the IME (system intercepts it), use Fn (scancode 251, FUNC3) instead: Fn toggles the panel, Shift+Fn opens emoji (decided 2026-12-18).
- Write the results into a new "Titan 2 Elite" section of `docs/device-keymap.md`. M4 depends on this.

## M1 — Device mode setting (independent of M0 and M2)
- New `DeviceMode.kt`: `enum DeviceMode { P26, TITAN }` with `suggestFor(model: String)` (`"Titan_2"` prefix → TITAN, else P26).
- `InputPreferences.kt`: `deviceMode` (key `device_mode`); when nothing is saved, use `suggestFor(Build.MODEL)` and save it once. Add `val deviceMode` to `SessionPreferences` in `SessionPorts.kt`; update the fake in `SessionHarness.kt`.
- `SettingsActivity.kt`: a "Device" action with a two-choice dialog in the first card (same pattern as the theme picker, :163). Strings in all 5 `values*/strings.xml`.
- `WubiImeService.kt`: on a `device_mode` change, rebuild the input view (`setInputView(onCreateInputView())`) and reset the session's panes.
- Tests: `suggestFor` cases; the preference default and round trip.

## M2 — Remove the arrows; Z+P and Z+Backspace paging (both modes; independent of M0/M1)
- `CandidateStripView.kt`: delete `previousButton`, `nextButton`, `navButton`, `ARROW_WIDTH_DP`; the scroll view fills the row; fix the width fallback at :139. Add `showPreviousPage()`.
- `CandidatePager.kt`: add `previousOrLast()` (wraps, mirror of `nextOrFirst`). `SessionView` gets `showPreviousPage()`; pass it through `KeyboardBarView.kt` and `WubiImeService.kt` (:72).
- `KeyInterpreter.kt`: Z+Backspace emits a new `Action.FnBackspace` (also on auto-repeat) instead of `Action.Backspace`.
- `QuickBehavior.kt` / `InputSession.kt`: `FnBackspace` → previous page when candidates show, otherwise exactly Backspace. Z+P → next page whenever a composition has candidates in Wubi, Japanese and Korean too (today only 速成, `QuickBehavior.kt:164`); otherwise it types its Z output.
- Decided: English-mode word suggestions are NOT paged by Z+P / Z+Backspace, so `abc` then Z+P still types `0`.
- Tests: `CandidatePagerTest` (wrap both ways), `KeyInterpreterTest` (Z+Backspace action and repeat), `QuickSessionTest` and `InputSessionTest` (paging in 速成 and Wubi; plain Backspace when no candidates; English unchanged).

## M3 — Titan bar layout (after M1)
- `KeyboardBarView.kt`: takes the device mode; in TITAN the button row is `GONE`, so the bar is the candidate row plus the panel or emoji pane when open; no mode label, no IME-picker key. P26 is unchanged.
- `SymbolPanelLayout.kt` / `InputSession.kt`: page count depends on the mode — Titan has the two symbol pages only (the letter page exists for the P26 hardware freeze). The page-dots icon follows the count.
- `InputSession.kt`: in TITAN, ignore the P26 surface rules (slide-down toggle, slide-left delete).
- Check on the device that an empty bar takes no height and that the panel can still be closed (Sym in M4; until then the page key and focus change).
- Tests: `ToolbarSessionTest` and `SymbolPanelLayoutTest` for the Titan page count; P26 cases unchanged.

## M4 — Titan hardware keys: Sym, Shift, Alt (built: Shift+Sym is swallowed by the system, and a double-tap Sym did not work on the device, so Fn opens emoji; right Shift arrives as Ctrl and is treated as Shift) (after M0, M1, M3; same files as M3, so build in sequence)
- `KeyMapper.kt`: `isSym(event)` = device name `TitanKey` with scanCode 253, or keyCode equal to `KeyEvent.keyCodeFromString("KEYCODE_AGUI_SYM")` when that is known, or `KEYCODE_SYM`. `KeyInput` gains `sym` and `alt`; fill them in `WubiImeService.keyInput()` (:287).
- `InputSession.onKeyDown/onKeyUp`, TITAN only: Sym (first down, not a repeat) toggles the symbol panel; Shift+Sym toggles the emoji pane; Sym also closes whichever pane is open. Down and up are both consumed.
- Alt+letter, TITAN only: bypass `KeyInterpreter`; commit what is composing, then the kcm character (`unicodeChar`) as a literal, also while the panel is open. If `unicodeChar` is 0, let the key through.
- Hardware Shift in 速成: pass `key.shift` into the quick path so `LetterDown` / `Letter` capitalise (`InputSession.kt:538-551`); long-press capitals stay.
- Only if M0 shows tapped Shift/Alt do not stick: feed hardware Shift taps into the existing `ShiftLatch` and add a one-shot Alt latch. Fn, Back, Home and App-switch are never consumed.
- Tests: `InputSessionTest`/`QuickSessionTest` — Sym toggle, Shift+Sym emoji, Sym ignored in P26, Alt+A types `*` and commits `raw` first, Shift+letter capital in 速成; `KeyInterpreterTest` unchanged.

## M5 — Docs (last)
- `docs/quick-spec.md`: key table (Z+P in all profiles, Z+Backspace), candidate row without arrows, a "Titan 2 Elite mode" section (no button row, Sym, Shift+Sym, Alt symbols, two panel pages).
- `guide_shortcuts` in all 5 locales: add Z+P / Z+Backspace paging and the Titan Sym shortcuts. `docs/device-keymap.md`: finish the Titan section. `CHANGELOG.md` and the README files: one entry each.

## Parallel work
- M0 (device, no code), M1 and M2 can run at the same time. M1 and M2 share only `SessionPorts.kt`, `SessionHarness.kt` and `WubiImeService.kt` (different lines), so give M2 its own worktree and merge M1 first.
- M3 → M4 → M5 are sequential in one session: they all edit `InputSession.kt` and `KeyboardBarView.kt`.
- Final check on both phones: paging with Z+P / Z+Backspace, P26 bar unchanged apart from the arrows, Titan bar with Sym, Shift+Sym, Alt symbols and Shift capitals in 速成.
