## Unicode App

- An Android app for searching, viewing, and copying characters from Unicode.
- Kotlin, minSdk 23, UI with code and custom views, minimal dependencies, single activity.

## General

- Application-scoped singletons `unicodeStorage`, `userConfig`, `recentRepository`, `favoriteRepository` provided via the `UnicodeApp` companion object.
- `favoriteRepository` is main-thread only and notifies listeners synchronously; a view adds its listener in `onAttachedToWindow` and removes it in `onDetachedFromWindow`, never as other state changes, so the singleton never holds a dead Activity.
- Data comes from one flat file, `assets/u18.bin`, written by `vadiole/generator` (`build.sh`) and read into memory once per process by `UnicodeStorage` (`data/UnicodeData.kt`); CJK meanings are read on demand.
- Search is an in-memory word index (`search/`, plain Kotlin) built on the device, cached in `filesDir/cache/search` and queried on its own thread by `unicodeStorage.search`; see `docs/search.md`.
- Startup: `TableController.preload` reads the table snapshot (`filesDir/cache/table`: shown chars, abbreviations, blocks, scroll scale) from `UnicodeApp`, so the first frame binds rows without decoding `u18.bin`; without a snapshot the table shows `DotsLoader` until a preview of rows around the saved position is ready; `UnicodeActivity` starts search after the first frame.
- Screens extend `Screen : FrameLayout, CoroutineScope` and cancel their scope in `onDetachedFromWindow`.
- UI is views in kotlin, navigation via custom `NavigationView : FrameLayout`.
- `Nav` manages the screen stack and screen transitions, including predictive back; `NavigationView` coordinates screens and the character details sheet.
- Motion uses our own springs (`ui/common/Spring.kt` core, `SpringAnimator` frame driver), rounded surfaces use Squircle.
- A plain `Controller` class owns data for a screen; a `Delegate` interface forwards events up.
- Performance is high: no heavy operations in often called methods like drawing or touch.
- Memory usage: no boxing for large data, object reuse if possible.
- `ui/common/`: UI component library, e.g. `Dimensions.kt`, `View.kt`, `Typeface.kt`, `Screen.kt`, `Squircle.kt`, `TopBar.kt` etc.
- colors in `colors.xml`
- no xml layouts, no compose, no ContextCompat
- Tests are JVM tests in `app/src/testDebug`, run with `./gradlew testDebugUnitTest`, JUnit the only test dependency: the search regression suite (`docs/search.md`) with `SearchQueueTest`, the spring contract (`SpringTest`), and approved tests for pure keyboard, letter styles, favorites and keyboard setup logic (`ui/keyboard/*Test`, `FavoriteListTest`, `CrashGuardTest`, `ui/settings/SetupStateTest`, `PreviewScriptTest`). Keep them and extend them when that logic changes; ask before adding tests anywhere else.
- After changing search or its data run `tools/search-golden.sh verify <serial>`.
- After completing a task or fix, build and launch the app: `./gradlew installDebug && adb shell am start -n vadiole.unicode.debug/vadiole.unicode.ui.UnicodeActivity` 
- Lint (`./gradlew lintDebug`, also in CI) loads our shared rules from the sibling repo `../android-lint` as a composite build; change a rule there, following its `AGENTS.md`.
- Device testing (debug config presets, per-app language, screenshots, search goldens): `docs/testing.md`.
- Release: `./gradlew assembleRelease bundleRelease`, signed from `unicode.signing.*` in `~/.gradle/gradle.properties`; the R8 mapping is copied to `app/mapping/`.
- Alpha (`./gradlew assembleAlpha`, `vadiole.unicode.alpha`): release with R8, debug-signed and profileable, without `src/debug`. CI sends the alpha APK to Telegram on every push outside `master`.

## Keyboard

- `UnicodeKeyboardService` is the input method: it builds `KeyboardView` in `onCreateInputView` with a context in the app's per-app language, rebuilds it when that language changes, and owns all `InputConnection` writes, recents and the crash fallback key.
- `KeyboardView` is the grid: `TableView` rows of `CharRow(typing = true)` sharing `TableController` with the app, with Suggested, Favorites and Recents rows on top (`KeyboardTopRows`; while favorites are empty and the user hasn't added one, `KeyboardHintRow` holds the Favorites place), `KeyboardHeader` for the block title and the hold-to-identify peek with its star, `KeyboardBlocksView` behind the title (Favorites always first, entries built by `LeadingBlock` and shared with the app's block list), `KeyPreview` bubbles and the bottom key row (`KeyView`).
- Keys and typing cells press on touch-down with a flat fill and the `KeyPreview` bubble and follow one active pointer: a second finger on the same key or row commits the first press and takes over; `KeyFeedback` is the one haptic table (press, hold, throttled tick), `KeyTiming` the hold, repeat and preview timings, `KeyVariants` the keyboard's taste-call variants, read on each open. `KeyPreview` draws the bubble in the keyboard window's overlay when it fits inside the window, and otherwise in one popup band fixed above the keyboard, so a bubble moves by redrawing and never by moving a window, whose new position lands a frame after its content.
- Hold, then slide: a held typing cell keeps its fill and bubble while `KeyboardView` hit-tests the finger across rows and moves the mark, bubble and peek together, and the last cell keeps a ring while the peek lingers. One `KeyRoll` per surface (grid and bottom row, search, styles) types a pending cell or key before the next press, and its slide keys hand a QWERTY press to the key under the finger.
- Space bar cursor (`SpaceCursor`, a `KeyView.DragTracker` on the grid and styles space keys): a 20 dp horizontal drag or a hold enters it, every 14 dp sends one arrow key (Gboard's pace; 12 and 10 dp on a chip) through `UnicodeKeyboardService.onMoveCursor`, which waits for the selection each key caused before the next (`CursorGate`, an arrow moves a whole grapheme). At the end of the text `CursorGate` learns which arrow is forward from the field itself, per input session: the arrow that brought the cursor there, one that moved it away, or one the field left unanswered; until then it guesses from the last strong character the keyboard typed in that session (a wrong guess costs one unanswered arrow, then the field teaches it), and with nothing typed both arrows may try, because a locale guess would lock bilingual users out of moving back. The service reads only the one character after the cursor (both halves of a surrogate pair), only while moving, to stop at the end of the text, and stops at the start from the tracked selection; `keyboard_setup_note` promises exactly this, so any other read of the field rewrites that note in every locale.
- Panels implement `KeyboardPanel` and replace the grid with a crossfade: `KeyboardSearchView` (own QWERTY from `KeyboardLetters`, `SearchController` shared with app search, sized by `KeyboardSearchSizing`) and `KeyboardStylesView`.
- Letter styles: `LetterStyle` maps letters and digits to each styled alphabet, `LetterStylesController` holds the live run, shift and automatic capitals and writes through its `Output`, `StyleChipCell` draws the style chips and `KeyPopup` the hold-for-punctuation row.
- Favorites: `FavoriteList` is the pure ordered list, `FavoriteRepository` persists it and notifies listeners, `ui/favorites/FavoritesScreen` copies, reorders and removes them. A favorite can be a sequence (a flag, an emoji with a skin tone, a letter with a combining mark): the keyboard's favorites row gives it a cell above U+10FFFF from `SequenceCells`, which `CharRow` draws, peeks and types as its text, and `FavoriteText` names it from its parts.
- Setup screen: `ui/settings/KeyboardSetupScreen` with `KeyboardStatus` and `KeyboardTryField`, moving through `SetupState` (off, on, ready); `KeyboardPreview` plays the pure `PreviewScript`, `FoldBox` folds on into ready, and the Things to try rows (`LessonCell`) tick from `UnicodeApp.keyboardLessons` (`KeyboardLessons` bitmask, shared with the service).
- Taste-call variants are `Prototype` entries (`data/config/Prototype.kt`), read through `userConfig.prototype()`, which returns the first option in release; debug and alpha builds show a chip row per entry at the bottom of Settings. Add a variant as one entry, and remove the entry and its reads once the owner picks one.

## UI interaction quality

- Hit area ≥ 44dp even when the visual is smaller — expand touch, not visuals.
- Edge-adjacent draggables: set `systemGestureExclusionRects` (max 200 dp) so the system gesture doesn't steal the touch.
- Haptics on meaningful boundaries (selection change, threshold cross), throttled (~17ms on API 34+, ~30ms below).
- Non-spring motion uses overshoot/decelerate interpolators; linear only for cross-fades.
- Direct manipulation: when grabbing an existing element, preserve the touch offset so it stays under the finger;
- Reference: `ui/table/FastScrollView.kt`.

## Git

- `dev` is the default branch to branch from
- Name branches simply, after the user's request. Each branch is a new scope, so agree on the name with the user first.
- Commit finished work, scoped so the history reads like a changelog; amend or squash when it makes sense. Messages are one-line, lowercase, high-level goals or outcomes, e.g. `added the new settings screen with customization options`, `fixed caching`, `simplified code so it's easier to support`.
- Stage explicit paths; don't commit unrelated changes.
- Create PRs on explicit request from the user, or with an explicit ok when it's the only step left.
- PR description is a minimal one-sentence summary of the outcome, plus risks or critical info.

## Meta rules

- Suggest reasonable updates to AGENTS.md and docs as the project evolves.