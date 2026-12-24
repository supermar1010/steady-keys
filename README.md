# Steady Keys

An experimental English QWERTY [Android keyboard](https://developer.android.com/develop/ui/views/touch-and-input/creating-input-method) for Android 12 and newer. Every tap uses the same key rectangles as the drawing code. A local transformer helps resolve ambiguous swipes. The app requests no Android permissions and can run offline.

## Try it on a Pixel

Install JDK 17 and Android SDK 35 with Build Tools 35.0.0 and Platform Tools. Set `JAVA_HOME` and `ANDROID_HOME` and add `$ANDROID_HOME/platform-tools` to your `PATH`. The Gradle wrapper is included.

1. On the Pixel, tap **Settings → About phone → Build number** seven times. In **Settings → System → Developer options**, turn on **USB debugging**. Connect a data cable and allow debugging from your computer. [Google's device setup guide](https://developer.android.com/studio/debug/dev-options) covers the settings.
2. Run this command from the repository root. The installer targets one USB device, opens the practice screen and leaves the system keyboard choice to you.

   ```sh
   ./tools/install-pixel
   ```

3. On the practice screen, swipe **W → E → R → E**, including the turn back to E. Try the **They** and **I think** prompts. Expect “They were” and “I think we’re”. Try M → E → T after “Yesterday I” and “Tomorrow we will” for a second example.
4. To try it in other apps, tap **Enable** at the top of the [practice screen](docs/practice.png) and turn on **Steady Keys** in Android settings. Return to the app and tap **Choose** to open the keyboard picker. Enabling alone leaves the current keyboard selected. The header shows **In use** when Steady Keys is selected. Look for the [gray swipe logo on the spacebar](docs/keyboard.png). Leave another keyboard enabled. Tap the gear above Q and choose **Switch keyboard** to switch back. You can turn USB debugging off after installation.

The APK is at `app/build/outputs/apk/debug/app-debug.apk`. This is a debug build. Use the practice editor first and keep a trusted keyboard available for sensitive work.

## Tap Routes

Open **Tap Routes → Start typing** and type each [sentence](docs/tap-routes.png) at your usual speed. Include spaces and punctuation. Capitalization is ignored. Use the suggestion strip, backspace and your regular tap autocorrection setting as usual. The embedded keyboard treats touches as taps and provides an apostrophe beside the spacebar. Press **Next** or **Save & next** to keep the sentence, even with mistakes. Each round has six sentences from the Sky Routes deck. **Next round** keeps serving fresh prompts. **Pause** keeps your draft.

The score shows exact sentences and character accuracy. Each insertion, deletion or substitution costs one edit. The game compares the final text with the target after lowercasing. The target never goes into prediction. **Review round** shows the submitted text beside the prompt.

Tap Routes records independently of the developer buffer. Each submitted sentence has a target, final text, edit distance and a list of input segments. Resuming a draft starts another segment. Each segment records its keyboard dimensions, correction strength, version and up to 512 actions, including key identity, normalized points, relative timing, visible suggestions, edit operations and outcomes. This keeps mistakes even when autocorrection or manual edits repair them. Only submitted attempts appear in **Export all rounds**. Swipe calibration and swipe comparisons exclude these sentences. The host command `./tools/rounds --file /path/to/archive.db --all` shows the tap sequence and final text for each sentence.

## Sky Routes and Night Crossing

Open **Sky Routes** on the practice screen and tap **Start flight**. No system keyboard permission is needed. [Preview a flight](docs/sky-routes.png). A balloon travels over the mountains as you swipe six sentences. Each **Next flight** serves another round and automatically keeps the earlier ones. The offline [sentence deck](app/src/main/java/dev/steady/keys/core/SkyRoutes.java) contains 12 opening sentences and 2,304 combinations of 36 sentence patterns. The 386 rounds cycle after 2,316 distinct sentences. **Night Crossing** remains available with its original 12 sentences and 88 target words for repeatable comparisons.

- Swipe each highlighted word once. Lift between words. Spaces, punctuation and capitalization are automatic. Use your natural pace and grip. Each swipe advances the scene even if the first choice is wrong.
- The middle suggestion shows the keyboard’s first choice. The other slots show alternatives. Green means the first choice matched. An amber result reads **target → guess**, with a rank if the target appeared among the alternatives. Very short movements and starts off the letters are identified separately.
- Scores count first choices and matches anywhere in the strip. The game uses the same decoder, dictionary, personal words, swipe threshold and gesture filtering as the keyboard. It supplies the intended preceding text so a miss does not cascade. The model never receives the highlighted target or the rest of the sentence. Scores describe isolated swipes under that condition.
- Leave ordinary misses in the round. Use **Undo** or backspace when you attempted the wrong word. The archive keeps the old attempt marked inactive, out of scores and calibration. **Skip word** saves a gap. **Pause** and reopening the app both support resuming. **Round history** opens past results for either game and includes their original predictions.
- The three letter rows reserve the left and right edges for swipes, including P and Q. Android’s [gesture exclusion API](https://developer.android.com/develop/ui/views/touch-and-input/gestures/gesturenav) leaves Back available above the keys.

### Saving and calibration

The app saves one SQLite row per game attempt in its private no-backup directory. It imports the previous version’s saved Night Crossing on first use and leaves the original file intact. Those old attempts are labeled as unscored because that version did not record predictions. After the upgrade, every new round gets its own ID. The archive grows with play until the device runs out of storage. Uninstalling or clearing app data removes the local archive. **Export all rounds** saves an optional JSON Lines copy with Android’s file picker. A copy may include personal dictionary suggestions and inactive retries, so choose a private destination.

Outside the games, saving traces requires a manual snapshot. The normal keyboard temporarily holds recent gestures in memory for revisiting words in the same editor. In swipe games, single-finger strokes of at least 0.18 key units are saved, including historical touch points and near-taps. Canceled and multi-touch gestures are discarded. Each record includes the intended word, sentence, preceding words, key dimensions, and a series of [column, row, elapsed milliseconds] triples relative to touch-down. The origin is the top left of the first letter row. One x unit spans a key and one y unit spans a row. Live records include the input route, up to three choices and the number of calibration examples used. New strokes also carry the decoder version from 0.5 onward. No wall clock or device identifier is recorded.

**Use tap calibration** is on by default. [TapProfile](app/src/main/java/dev/steady/keys/core/TapProfile.java) estimates a center and spread for each letter, Space and period. It uses up to 96 submitted sentences from completed Tap Routes rounds and skips ambiguous alignments. Rare keys stay close to the default model. Space retains a broad component across the whole bar. Turning the setting off restores the generic touch model and leaves the saved games intact.

During ordinary typing, the keyboard keeps touch-down coordinates for the active run of taps in memory. The key you hit always determines the initial character. Touch position changes the ranking of spelling and spacing candidates. Try typing `thenone` with the first N [near the center](docs/n-centered.png) and [near Space](docs/n-low.png). In Bold mode, a clear edge miss and strong contextual evidence can also correct a dictionary word once at least 100 calibration taps are available. Backspace still undoes the correction. Only Tap Routes supplies calibration data.

**Use swipe calibration** is on by default. The practice pad and keyboard use up to 2,048 recent active game swipes that traveled at least 0.68 key units, with 20 required to fit a profile. When opening a game round, calibration uses only earlier round IDs. Within a flight the model stays fixed. Turning the switch off keeps all the data. [SwipeProfile](app/src/main/java/dev/steady/keys/core/SwipeProfile.java) fits horizontal and vertical scale, offset and error spread separately at touch-down and lift. These estimates apply only to scoring swipe gestures. Tap targets stay fixed.

### Inspecting rounds on the Mac

With USB debugging authorized, pause the game and run the following commands from the project root. The first takes a private snapshot named by its content under Git-ignored `.local/calibration/`. Earlier snapshots are retained. You can also pass an exported JSON Lines file or a saved database to the second command.

```sh
./tools/rounds --usb
./tools/rounds --file /path/to/steady-rounds.jsonl --all
./tools/test-calibration
```

For a tap accuracy check, run `./tools/compare-rounds /path/to/rounds.db --taps --all`. It compares recorded results to the current decoder with the base dictionary, using each segment’s correction strength. It compares the same keys with and without their coordinates. In the spatial pass, calibration uses completed earlier rounds only. Use `--tap-folds` instead of `--taps` to calibrate each round from all other complete rounds. Those results measure generalization of the touch profile, though the decoder rules may have been tuned on these sentences. The held-out prompts stay out of prediction. The host compares the result with the prompt afterward, ignoring case and counting spaces and punctuation. Use `--version 0.13.0` to select fresh rounds. The tool skips resumed sentences, explicit cursor actions, holds and suggestion picks. A replay assumes ordinary taps at the end of the field and repeats the same backspaces. It cannot predict how you would respond to a different correction.

The comparison tool replays versions 0.4, 0.5 and 0.6 alongside timing and adaptive weighting alone. It uses the recorded timestamps and earlier rounds for calibration. Versions 0.7 through 0.13 use the same first-pass swipe decoder as 0.6. Use `--version 0.13.0` to score only new captures while retaining the earlier calibration data. It ignores undone attempts, excludes skips and uses older unscored swipes only to fit the profile. It reads the intended left context, so a miss cannot affect the next prediction. A profile count mismatch can indicate missing or edited history. The tool uses the base dictionary, so a phone with personal entries may produce different suggestions.

```sh
./tools/compare-rounds /path/to/steady-rounds.jsonl --all
```

The original Night Crossing replay remains available for version 1 JSON files. Its USB mode reads only the original pre-upgrade file. Use `./tools/rounds` for new games.

```sh
./tools/calibration --file .local/calibration/crossing-v1.json --all
./tools/calibration --file .local/calibration/crossing-v1.json --generic
```

Replay requires Java 17 and Python 3.10+. For each swipe it withholds the entire sentence from profile fitting, then runs the Java decoder without manual entries. The optional `--generic` flag disables personalization. The report compares path alone, path plus the sentence-start prior, and path plus the intended preceding words. A rank of zero means the target missed the final 128 candidates. A run used to develop the scoring rules gives a development estimate even with held-out profile fits. For an independent check, use a fresh flight.

## Keyboard controls

- Tap a key to type its letter. Tap Shift to toggle capitalization for the next letter or swipe. Hold it with one finger while tapping with another to type acronyms. Releasing Shift ends the hold. Hold backspace to erase one word at a time. The first deletion happens after 400 ms. The repeat interval drops smoothly from 240 ms to 73 ms over the next 0.9 seconds. Lifting your finger resets the speed. Trailing spaces go with the word. Punctuation and emoji are separate stops.
- Hold a letter to reveal [alternate characters](docs/alternates.png). Release for the highlighted choice or slide sideways to pick another. Q through P default to 1 through 0. Try E for é, T for ™, P for π, O for °, X for × and ÷, and = for ≠ and ≈. Hold the comma for an em dash. On the second symbol page, hold < for ← or > for →. Use Shift for uppercase variants.
- Use **?123** for digits and punctuation. In ordinary text, `!`, `?`, `'`, `"`, `:` and `;` return you to letters. Numbers, decimal points, commas and other symbols keep the current page open. Special fields and emoji search keep the page you chose.
- While you tap, the strip shows [completions and spelling corrections](docs/tap-suggestions.png). Tap a suggestion to replace the word. For example, type “teh” and tap “the”. Use the **Tap autocorrect** slider under the gear to set Off, Careful, Balanced (default) or Bold. Off keeps manual suggestions. The language model can prefer “met” for “me” after “Yesterday I” and “meet” after “Tomorrow we will”.
- Autocorrect only applies to a fresh sequence of taps when you enter a space, period, comma, question mark, exclamation mark, colon or semicolon. Backspace immediately after an automatic correction restores the literal taps and removes the separator. Press Space again to keep your original spelling. Autocorrect leaves completions, personal words, swipes and revisited text alone.
- In Bold mode the decoder can repair two nearby-key mistakes in a word, such as “badwment” → “basement”. It can also handle a letter error alongside a mistyped space, or two spaces that landed on B, N or M. The keyboard keeps all tap targets fixed. These alternatives compete only in suggestions and word correction.
- Try [joined words](docs/split.png) such as “hellothere” or “hellonthere”. The decoder tests splits with and without a stray B, N, M or period and scores the second word in the context of the first. It also considers a spelling edit on either side of a missing space, as in “but whatwoukd” → “but what would”. For an extra space, the decoder can remove it or substitute a nearby letter. In Bold mode try “nor al” → “normal”. A merge can only affect the previous freshly tapped word and the one being typed. The other suggestions still replace just the current word. A question mark triggers the same correction pass as Space, so “do.next?” can become “do next?”. Personal spellings and common domain suffixes have guards. Short words, names and URLs can be ambiguous.
- In ordinary text, the strip offers [next words](docs/next-words.png) at the beginning of an empty field, after a space or punctuation, and after choosing a suggestion. Tap a prediction to insert it and see another set. The keyboard adds a leading space when needed. Start tapping letters or digits after a prediction to begin a new word with one space. Punctuation still attaches directly to the prediction. To see predictions immediately after a swipe, tap the center word to confirm it.
- In ordinary text, a fresh lowercase “i” becomes “I” at a word boundary, even with sentence capitalization off. Space, punctuation, Enter and a following swipe can complete it. Typing an apostrophe gives “I’m”, “I’ll”, “I’d” and “I’ve” their capital. Continuing with letters keeps words like “inside” lowercase. This rule also applies to suggested and swiped pronoun contractions.
- [Number fields](docs/numbers.png) show a keypad with a minus sign and decimal point when allowed by the editor. [Phone fields](docs/phone.png) include +, * and #. [Email fields](docs/email.png) keep QWERTY and put `_`, `@` and `.com` beside the spacebar. These layouts use literal taps.
- Tap the keyboard icon at the top right of a special layout, or **Gear → Field layout** on any layout. Choose [Letters, Email, Numbers or Phone](docs/layouts.png) for the current editor session. **Automatic** restores the app’s choice. Letters enables swipe and predictions except in password or unspecified raw inputs. The receiving app can still reject characters.
- Tap the gear above Q to open [keyboard settings](docs/settings.png). From there you can change **Capitalize sentences** or open the keyboard picker. Sentence capitalization is on by default for ordinary text. Disabling it leaves sentence starts lowercase unless you use Shift or type the pronoun “I”. The setting persists locally.
- The keyboard and emoji picker follow the system theme. [Light mode](docs/keyboard.png) and [dark mode](docs/keyboard-dark.png) use the same tap targets. The keyboard reserves space for Android’s dismiss and keyboard-picker buttons below the bottom row.
- The [swipe trail](docs/swipe-trail.png) widens as you slow down and narrows as you speed up. It tapers behind your finger and fades after lift when Android animations are enabled. The keyboard and games use the original touch samples for recognition.
- Swipe to insert a word. The center suggestion is the inserted word. Tap either alternate to replace it. Backspace immediately after a swipe undoes the whole word and its automatic leading space. Tap a space yourself when switching from swiping to letter-by-letter typing.
- Tap inside a recent swipe, select the whole word, or move the cursor back to it with the spacebar. The keyboard replays the gesture and uses the surrounding words to [rank suggestions again](docs/revisited.png). For example, swipe M → E → T after “We”, add “every Friday”, then return to “met”. Tap “meet” to change just that word. Backspace after navigating retains its ordinary editor behavior.
- Hold the spacebar for 260 ms until **Cursor** appears. Drag slowly left or right to move by character, or up and down to move between lines. A longer, faster drag accelerates. Slow down or reverse direction to fine-tune the position. Lift to finish without typing a space. The keyboard sets the selection within the field so you can reverse at either edge. On Android 14 and later it uses visual lines when the editor supplies text bounds. Other editors use explicit line breaks. Editors that hide their selection or reject selection changes may limit movement.
- Tap the smiley left of the spacebar to [browse emoji](docs/emoji.png). Select a category and scroll, or tap **Search emoji** and tap or swipe English keywords. Swiping again adds a space between search terms. Tap Backspace immediately after a swipe to undo the whole term and its automatic spaces, just as in the main keyboard. Tap inside the [search box](docs/emoji-search.png) to reposition the caret. The results strip scrolls horizontally. Tap a match to insert it or **Find** to see the full grid. **ABC** returns to typing. Search stays in the keyboard and is cleared when you close the picker or leave the editor. Available glyphs depend on the system font.
- **My words** saves up to 500 explicit spellings in this app's local preferences. Entries use 2–24 English letters and optional internal apostrophes. They are lowercased. To remove a word, edit it out and save again. No words are automatically learned.

## Saving and reviewing a typing issue

1. Open **Gear → Developer · Snapshots & replay**. Turn on **Keep snapshot buffer on** and choose [50, 100 or 200 actions](docs/snapshots.png). The default is 100. One action is a tap, swipe, suggestion pick, long press or drag. Both preferences persist when you close the keyboard or restart the app.
2. The red camera marks an active buffer. Tap it to save, or use **Snapshot last …** in the developer panel. The keyboard briefly flashes lavender after a successful save. Turning the switch off, changing fields or hiding the keyboard clears unsaved actions. With the switch enabled, each eligible field starts with a fresh buffer. Saving leaves the buffer running.
3. Open **Saved replays** from the keyboard or practice screen. Select a time, press Play and tap the speed control to cycle between half speed, quarter speed and normal. Drag the timeline or tap a recorded action to inspect the [path and result](docs/replay.png). The text box accumulates the keyboard’s edits starting at the first saved action. The strip shows the recorded suggestions before and after each action when available. If you typed faster than suggestions appeared, there may be no suggestions for that step. Snapshots from 0.11.0 only have action labels and some suggestions, so their text is approximate. Playback does not retype text, retrain the decoder or rerun inference. Very short taps are stretched, pauses are shortened and long gestures are capped at 384 points and 10 seconds.
4. Saved files can reveal typed words. Snapshots include touch positions, timing, keys, keyboard edits, displayed suggestions and correction results. The log does not copy the editor contents or app name. It excludes emoji search, special fields, password fields and editors marked for no personalized learning. Recording is off by default. Saved replays stay in local, private storage until you delete them from the player or clear app data.

## How a swipe becomes a word

1. [Board](app/src/main/java/dev/steady/keys/core/Board.java) defines the fixed QWERTY geometry in key-width and row-height units. [KeysView](app/src/main/java/dev/steady/keys/KeysView.java) uses the same rectangles for drawing, taps and gesture coordinates. A movement of 0.68 key units from the press point starts a swipe. Screen size and an explicit layer change can change the layout. Language predictions never move a boundary.
2. [Swipe](app/src/main/java/dev/steady/keys/core/Swipe.java) keeps the filtered path and the time of each touch sample separately. [GestureTiming](app/src/main/java/dev/steady/keys/core/GestureTiming.java) samples motion every 10 ms and finds low-speed intervals between movements. A candidate gets a small penalty for a pause far from its letters at that point in the stroke. A straight glide with a pause is ambiguous even if several keys line up perfectly. When the finger moves quickly in the last 60–100 ms, the decoder tolerates a larger miss along that direction. Missing or invalid timestamps fall back to spatial scoring.
3. [Decoder](app/src/main/java/dev/steady/keys/core/Decoder.java) resamples the stroke at 24 equally spaced positions. It searches 83,702 base spellings using heavy-tailed endpoint errors, length and how close the stroke came to each letter. Up to 192 geometry candidates and 96 context-assisted candidates go to detailed alignment. This keeps a route open for unusual words as well as words with uncertain endpoints.
4. Banded dynamic time warping compares position and travel direction in keyboard coordinates. The decoder tries sharp and rounded turns and can shorten or extend the final segment. For plausible endpoints it also considers one missing interior letter or one reversed pair of neighboring interior letters. Each extra hypothesis carries a penalty. The lowest-cost alignment wins for each word.
5. [WordModel](app/src/main/java/dev/steady/keys/core/WordModel.java) runs the [MIT-licensed WM Keyboard English model](https://huggingface.co/wasi-master/wmkeyboard-context-models) with 10.3 million parameters and 8-bit weights. Its six transformer layers see up to 36 preceding word or subword tokens from the current sentence. A bounded language score helps both candidate search and final ranking. A precise path reduces the language weight. When the two best combined scores are close and the path is uncertain, the decoder increases the contrast between their language scores by up to 50%. A word more than 0.22 cost units behind the best gesture fit cannot win, even with a personal-word preference. These scores approximate relative evidence and are not calibrated probabilities.
6. When a rival within 0.10 of the leading score has a raw language-model logit at least 3 higher, the decoder measures language bonuses relative to the strongest nearby word. This preserves differences that can be lost when two bonuses are near the 0.22 cap. It leaves the decision alone for a very precise winning path, a winner outside the model's vocabulary or a close contender in **My words**.
7. [Typing](app/src/main/java/dev/steady/keys/Typing.java) queues input while the worker decodes. Before inserting or replacing text it checks the active editor and surrounding text when available. The IME uses Android's [InputConnection](https://developer.android.com/reference/android/view/inputmethod/InputConnection). Without surrounding text, predictions use the start-of-sentence prior and replacement and whole-word undo are unavailable.

### Revisiting words and tap suggestions

[SwipeHistory](app/src/main/java/dev/steady/keys/core/SwipeHistory.java) matches recent swipes by document position and spelling. An accepted correction can change word length, so the keyboard shifts later entries by the difference. When you move back to a word, the decoder scores the gesture against the new left context. For up to five close matches it also scores the next three tokens in the same sentence, using normalized probabilities for each continuation. The candidate’s own language score matters too. This second pass only changes the strip. New input cancels pending results, and the editor and surrounding text must still match when you choose a replacement.

[TapSuggestions](app/src/main/java/dev/steady/keys/core/TapSuggestions.java) searches for prefix completions and single edits, including swapped letters, missed apostrophes and neighboring-key mistakes. It combines those with the preceding sentence and explicit personal spellings. These suggestions are also available for words that have no matching swipe. For next-word predictions, the same transformer scores whole English words in its output vocabulary. The keyboard shows the top three and cancels stale requests when a new gesture starts.

### Privacy and limits

The app has no network permission or telemetry. In ordinary text fields, it keeps up to 32 recent swipes, their words and positions in memory. Hiding the keyboard or ending the editor session clears that buffer. The keyboard requests up to 256 UTF-16 units before the selection and 128 after it. Apps that omit the surrounding text or its document offset can limit gesture recall. A later swipe never rewrites committed text.

Outside the games, only explicitly saved snapshots, the **My words** list and keyboard preferences persist in private app storage excluded from Android backup. Email addresses, URLs and non-text fields default to literal taps with no predictions or gesture history. Choosing Letters explicitly enables regular text features for that session. Passwords and raw input stay literal even after switching layouts. The keyboard does not request surrounding password text. Word deletion in those fields relies on the editor handling Ctrl+Backspace. In ordinary chat fields, Android’s [no suggestions](https://developer.android.com/reference/android/text/InputType#TYPE_TEXT_FLAG_NO_SUGGESTIONS) flag is common even in general-purpose chat fields. Steady Keys honors your tap correction preference in those fields and supports swipes and manual suggestions. There is no automatic learning from editor text, including in fields that request [no personalized learning](https://developer.android.com/reference/android/view/inputmethod/EditorInfo#IME_FLAG_NO_PERSONALIZED_LEARNING). This depends on apps labeling their fields accurately.

The lexicon is broader than the neural model's whole-word vocabulary. Extra spellings can win on shape, but receive a neutral language score if there is no output token. A one-key word needs a tap. Consecutive repeated letters and apostrophes can produce identical paths, so a plausible alternative can still win. Multilingual layouts and full screen-reader support are still missing.

## Build and verify

On another machine, install JDK 17 and Android SDK Platform 35, Build Tools 35.0.0 and Platform Tools. Set `JAVA_HOME` and `ANDROID_HOME` and add `platform-tools` to `PATH`. The Gradle wrapper retrieves build dependencies on first use. Model and dictionary assets are already included.

```sh
. ./tools/env.sh
./tools/test
./gradlew assembleDebug lintDebug
```

The [timing tests](tests/dev/steady/keys/core/TimingTest.java) cover pause evidence, repeated events, fast and settled releases, confidence limits and consistent predictions across input paths. The [JVM test](tests/dev/steady/keys/core/DecoderTest.java) needs only Java 17. It checks tap boundaries, model logits against an independent NumPy evaluation, cache invalidation, seven context pairs, uncommon spellings, manual vocabulary and the maximum language bonus. Its 344 synthetic paths are 43 hand-selected phrases with eight seeded variations in key-center error, rounded turns and sampling. A run gave 272 first choices correct from geometry alone, 342 with context and 343 in the top three. [Profile tests](tests/dev/steady/keys/core/SwipeProfileTest.java) cover withholding entire sentences, switching back to the generic model, early lift, missing letters and transpositions. The set deliberately includes ambiguous words. It estimates neither human typing accuracy nor performance against another keyboard.

For an Android smoke test, use a disposable Pixel 7 Pro API 35 emulator named `SteadyTest`. The expected alternatives assume a fresh keyboard or a representative calibration profile. Artificially repeating one gesture for different targets will bias an enabled profile. The test changes the keyboard selection on that emulator and uses a separate editor APK. Launch the AVD and wait for Android to boot.

```sh
. ./tools/env.sh
"$ANDROID_HOME/emulator/emulator" -avd SteadyTest -no-snapshot &
./tools/test-emulator
./tools/test-edges
```

For model development, use separate calibration and evaluation sentences. Compare on the same held-out paths, check top choice and top-three recall, then measure correction rate and finger-up to insertion latency on device.

## Data and attribution

- [WM Keyboard model and training credits](https://huggingface.co/wasi-master/wmkeyboard-context-models/tree/c7e776defa148faa3204accb039f6a6bb9c34f4a) by Wasi Master. The original [MIT license](app/src/main/assets/WM-LICENSE.txt) ships in the APK. The inference implementation targets that exact WMLM export.
- The additional word list comes from the [SCOWL American English dictionary](https://wordlist.aspell.net/dicts/) dated 2026-02-25, filtered to lowercase ASCII words of 2–24 letters. [SCOWL copyright and credits](app/src/main/assets/SCOWL-LICENSE.txt) ship in the APK.
- The offline picker combines the [Unicode Emoji 17.0 list](https://www.unicode.org/Public/17.0.0/emoji/emoji-test.txt) and [English CLDR 48 annotations](https://github.com/unicode-org/cldr/tree/release-48/common/annotations), including derived annotations. The [Unicode License v3](app/src/main/assets/UNICODE-LICENSE.txt) ships with the app. Run `python3 tools/emoji_assets.py` to regenerate the bundled keyword index.
- `python3 tools/assets.py` optionally refreshes these pinned assets and checks their SHA-256 digests. A normal build does not download a model.
