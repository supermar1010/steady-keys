# Steady Keys

<p>
<img src="docs/keyboard.png" width="250" alt="Steady Keys in light mode">
<img src="docs/keyboard-dark.png" width="250" alt="Steady Keys in dark mode">
<img src="docs/app-settings.png" width="250" alt="The settings screen">
</p>

I built this because I am constantly frustrated by the GBoard keyboard. Swipe gestures frequently suggest words that are entirely nonsensical, sometimes not even of the right part of speech, and preferring these over the correct match.

Secondly, GBoard uses predictive key target resizing. Letter by letter, it estimates what it thinks your next tap will be, and enlarges the hit target of favored keys. Perhaps it made sense as a crutch when smartphones were new and no one had yet adapted to touchscreen keyboards, but I think this is entirely inappropriate in 2026. Adaptive key resizing means that the targets are constantly moving, invisibly and unpredictably. Moreover it is often the case that common letters shadow the true letter choice, turning an otherwise valid tap into a typo. This gets worse earlier in words, where there is less disambiguating context.

Steady Keys addresses both of these issues. Swipe prediction uses a small language model, local to your phone. Word likelihoods are fused with gesture-based word candidates. Key targets never change size, making individual taps consistent and predictable. Mis-taps are then corrected at the end of the word, again based on full language model context and letter likelihoods from precise tap coordinates.

Correction heuristics were tuned on my own actual typing. This repo includes a game for typing sentences; the exact gestures and predictions are recorded for analysis. Additionally, a developer setting can be enabled which buffers all recent keystrokes and gestures, so that mispredictions can be captured and played back in slow motion in the moment, when they happen. This snapshot data is stored local to the phone, and deleted quickly unless explicitly snapshotted and saved.

I used these two gesture capturing methods to build up a library of many common typing and prediction algorithm errors. If the app feels bad in any way, you can use these tools too and turn your agent on fixing them. (If you make good improvements, send me a PR!) See below for making good use of the capture tools.

## What it does

- **Corrections that use context.** A small language model on the phone weighs where you touched against what makes sense in the sentence. It fixes several slips in one word, missing and stray spaces, and the previous word once the next one settles it: “were leaving” becomes “we’re leaving”, and “were you” stays.
- **German and English at once.** There is no language key. The words you already typed decide what fits next, for taps, swipes and predictions, so “Ich habe das Meeting verschoben” just works. Type `fur`, `Strasse` or `haus` for “für”, “Straße” and “Haus”. A letter you hold for its umlaut stays exactly as you chose it.
- **Easy to overrule.** Press backspace right after a correction to get back exactly what you typed. It takes the hint: a kind of fix you keep undoing has to make a clearer case before it applies again.
- **Fits your thumbs.** Where you actually touch each key shapes how your taps are read, without any key moving or changing size.
- **Keys that stay put.** Tap targets never move or resize behind your back.
- **Private.** The app requests no permissions and has no internet access. What you type is never sent anywhere. Learning from your typing keeps counts and averages: where each key gets touched, and which kinds of fix you undo. **Remember words** also keeps single words, the ones you had to fix and the ones the keyboard doesn’t know, never the sentence around them. Neither learns in a password, email or address field. Each has its own switch, and **Forget what I’ve typed** clears both. Nothing else is saved unless you add it to **My words** or record it with the developer tools.

This is experimental software. It knows German and English on a QWERTZ layout, and it isn’t ready for screen readers. It needs Android 12 or newer.

## Set it up

1. On your phone, download the `.apk` file from the [latest release](https://github.com/trbabb/steady-keys/releases/latest) and open it. Android asks you to allow installs from your browser the first time. You can also [build it from source](docs/DEVELOPING.md#install-a-development-build).
2. Open **Steady Keys** and tap **Turn on Steady Keys**. Android warns that a keyboard can see what you type. It shows this for every keyboard you add.
3. Go back and tap **Switch to Steady Keys**.

## Settings

Open them from the app icon, from Android’s keyboard list, or from the gear above Q.

**Autocorrection** has four levels. *Careful* only fixes clear typos. *Balanced* is the default. *Bold* suits fast typing, and changes more names and slang along the way. *Off* still shows suggestions above the keys. Add names and unusual words to **My words** to protect them at every level, with the capitals they need.

**Learn from my typing** lets the keyboard adjust to where you touch each key and ease off the kinds of correction you keep undoing. It stores counts and averages on this device, no words.

**Remember words** offers new words for **My words**: tap **+ word** above the keys after you undo a correction, or once you have used an unknown word on three different days. It also fills **What I had to fix**, a list of the words you corrected yourself, which you can read and save as a file. Both stay on this device. **Forget what I’ve typed** clears everything learned and remembered.

**Developer tools** turns on the practice screen and typing games used to measure the keyboard.

## Typing tips

- Hold the spacebar and drag to move the cursor.
- Hold A, O, U or S for ä, ö, ü or ß. Hold any letter for its other accents and digits.
- Hold backspace to delete whole words, or slide left from it to highlight several and lift to delete them.
- Tap inside a word you swiped to see other choices for it.
- Tap the smiley to browse or search emoji.

## Capture tools

Turn on **Developer tools** in the settings first.

- **[Play the games](docs/DEVELOPING.md#sky-routes-and-night-crossing)** to record sentences as you naturally type them, then [compare the results](docs/DEVELOPING.md#inspecting-rounds-on-the-mac) on a computer.
- **[Save a snapshot](docs/DEVELOPING.md#saving-and-reviewing-a-typing-issue)** when something goes wrong in everyday typing, and play it back in slow motion.

## Contributing

[Developing](docs/DEVELOPING.md) explains how to build the app, how it decides on a correction, and how to test a change against recorded and simulated typing. [Releasing](docs/RELEASING.md) covers signed builds.

## License and credits

Steady Keys is available under the [MIT License](LICENSE). The bundled language data has its own terms.

The English language model is the [WM Keyboard English model](https://huggingface.co/wasi-master/wmkeyboard-context-models) by Wasi Master (MIT). Spellings come from [SCOWL](https://wordlist.aspell.net/dicts/), and emoji names from [Unicode CLDR](https://github.com/unicode-org/cldr). German spellings come from [enz/german-wordlist](https://github.com/enz/german-wordlist) (CC0) and their frequencies from the [AOSP](https://android.googlesource.com/platform/packages/inputmethods/LatinIME/) word list (Apache 2.0). Their licenses ship in the app under **Open-source licenses**.

**The German language model is not under the MIT License.** [wmkeyboard-context-de](https://huggingface.co/wasi-master/wmkeyboard-context-de), trained by saen1a, is licensed under [CC BY-NC 4.0](app/src/main/assets/WM-GERMAN-LICENSE.txt). It isn’t in this repository. `./tools/fetch-german` downloads it for a build, and an app that contains it may only be used and shared non-commercially.
