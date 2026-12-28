# blustroke

Speak into your Android phone. A USB dongle types your words wherever the
cursor is on your computer. No desktop app required.

## Get started

1. On your phone (Android 10+, arm64), download `blustroke.apk` from
   [Releases](https://github.com/mlavrinenko/blustroke/releases) and tap it to install.
2. [Set up a Nordic nRF52840 Dongle (PCA10059)](docs/firmware.md#flashing-a-release-image)
   on your computer. To try the app without a dongle, tap **Skip for now** and go to step 4.
3. Turn on Bluetooth and tap **Pair now**. When asked, hold **SW1** on the
   dongle until the phone shows a pairing prompt, then confirm.
4. Tap **Download model** for English (73 MB), or choose another language in
   **Models**. After that, speech recognition runs offline on your phone.
5. Click in a text box on your computer. On your phone, tap **Listen** and speak.

The app saves recordings and transcripts by default. To turn this off, go to
**Settings → Sessions → Keep recordings**.

<img src="docs/screens/dictate.png" alt="Dictate with the Listen button and keyboard shortcuts" width="240"> <img src="docs/screens/models.png" alt="Speech models and supported languages" width="240">

[MIT](LICENSE-MIT) for blustroke’s own code. The Android app includes
[TinyASR](docs/android-model-measurements.md#tinyasr) and ships under
[GPL-3.0-or-later](https://www.gnu.org/licenses/gpl-3.0.html).
