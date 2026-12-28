<h1 align="center"><img src="docs/logo.svg" alt="" width="42" height="42" align="texttop"> blustroke</h1>

Turn speech into text offline on your Android phone. Copy it, share it, or send it to your computer with an optional USB dongle.

<p align="center">
  <img src="docs/screens/dictate.png" alt="Dictate: a conversation with each speaker’s words in a different color" width="42%">
  <img src="docs/screens/models.png" alt="Models: choose a speech model by language" width="42%">
</p>

## On your phone

1. Download the APK from [Releases](https://github.com/mlavrinenko/blustroke/releases) and tap it to install (Android 10+, arm64).
2. Open blustroke. No dongle? Tap **Skip for now**.
3. Tap **Download model** for English (73 MB), or choose another language in **Models**.
4. Tap **Listen** and speak.

Recording is off by default. To save audio and transcripts, turn on
**Keep recordings** in **Settings → Sessions**.

## On your computer (optional)

The dongle receives text from your phone over Bluetooth and types it like
an ordinary USB keyboard. No desktop app is needed after setup.

1. [Flash a Nordic nRF52840 Dongle (PCA10059)](docs/firmware.md#flashing-a-release-image) and leave it plugged in.
2. Turn on Bluetooth and tap **Pair now** or **Settings → Pairing → Connect**.
3. When asked, hold **SW1** until your phone shows a pairing prompt, then confirm.
4. Click in a text box on your computer and tap **Listen** on your phone.

Tested on Linux, including non-US keyboard layouts.

[MIT](LICENSE-MIT) for blustroke’s own code. The Android app includes
[TinyASR](docs/android-model-measurements.md#tinyasr) and ships under
[GPL-3.0-or-later](https://www.gnu.org/licenses/gpl-3.0.html).
