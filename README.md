# Steady Keys

An English keyboard for Android that lets you type fast and sloppily and fixes the mistakes. Tap or swipe. It runs entirely on your phone, requests no permissions and has no internet access.

<p>
<img src="docs/keyboard.png" width="250" alt="Steady Keys in light mode">
<img src="docs/keyboard-dark.png" width="250" alt="Steady Keys in dark mode">
<img src="docs/app-settings.png" width="250" alt="The settings screen">
</p>

- **Corrections that use context.** A small language model on the phone weighs where you touched against what makes sense in the sentence. It fixes several slips in one word, missing and stray spaces, and the previous word once the next one settles it: “were leaving” becomes “we’re leaving”, and “were you” stays.
- **Easy to overrule.** Press backspace right after a correction to get back exactly what you typed.
- **Keys that stay put.** Tap targets never move or resize behind your back.
- **Private.** What you type is never sent anywhere or used to learn about you. Nothing is saved unless you add it to **My words** or record it with the developer tools.

This is experimental software. It only knows English and the QWERTY layout, and it isn’t ready for screen readers. It needs Android 12 or newer.

## Set it up

1. On your phone, download the `.apk` file from the [latest release](https://github.com/trbabb/steady-keys/releases/latest) and open it. Android asks you to allow installs from your browser the first time. You can also [build it from source](docs/DEVELOPING.md#install-a-development-build).
2. Open **Steady Keys** and tap **Turn on Steady Keys**. Android warns that a keyboard can see what you type. It shows this for every keyboard you add.
3. Go back and tap **Switch to Steady Keys**.

## Settings

Open them from the app icon, from Android’s keyboard list, or from the gear above Q.

**Autocorrection** has four levels. *Careful* only fixes clear typos. *Balanced* is the default. *Bold* suits fast typing, and changes more names and slang along the way. *Off* still shows suggestions above the keys. Add names and unusual words to **My words** to protect them at every level.

**Developer tools** turns on the practice screen and typing games used to measure the keyboard.

## Typing tips

- Hold the spacebar and drag to move the cursor.
- Hold a letter for accents and digits.
- Hold backspace to delete whole words.
- Tap inside a word you swiped to see other choices for it.
- Tap the smiley to browse or search emoji.

## Contributing

[Developing](docs/DEVELOPING.md) explains how to build the app, how it decides on a correction, and how to test a change against recorded and simulated typing. [Releasing](docs/RELEASING.md) covers signed builds.

## License and credits

Steady Keys is available under the [MIT License](LICENSE). The bundled language data has its own terms.

The language model is the [WM Keyboard English model](https://huggingface.co/wasi-master/wmkeyboard-context-models) by Wasi Master (MIT). Spellings come from [SCOWL](https://wordlist.aspell.net/dicts/), and emoji names from [Unicode CLDR](https://github.com/unicode-org/cldr). Their licenses ship in the app under **Open-source licenses**.
