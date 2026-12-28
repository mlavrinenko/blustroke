# blustroke

[![CI](https://github.com/mlavrinenko/blustroke/actions/workflows/ci.yml/badge.svg)](https://github.com/mlavrinenko/blustroke/actions/workflows/ci.yml) [![License: MIT](https://img.shields.io/crates/l/blustroke.svg)](LICENSE-MIT)

Type on your phone, and your computer receives the text. A small USB dongle
appears as an ordinary keyboard, so Linux, Windows and macOS need no software
or driver. Speech recognition runs offline on the phone.

| | |
|:---:|:---:|
| ![Dictate](docs/screens/dictate.png) | ![Sessions](docs/screens/sessions.png) |
| ![Models](docs/screens/models.png) | ![Settings](docs/screens/settings.png) |

## Get started

You need the blustroke dongle, an arm64 Android phone, and a free USB port.

1. **Flash the dongle.** Download the firmware image and its `.sha256` from the
   [latest release](https://github.com/mlavrinenko/blustroke/releases/latest).
   Hold RESET, plug the dongle in, then verify and flash:

   ```bash
   cargo install nrfdfu --version 0.2.1 --locked
   sha256sum -c blustroke-firmware.elf.sha256 && nrfdfu blustroke-firmware.elf
   ```

2. **Install the app.** From a checkout, `just android install` builds it and
   pushes it over adb. Without the toolchain, sideload a built APK.

3. **Pair once.** Hold the dongle button until the LED blinks, then follow the
   pairing step in the app. A long press clears the pairing.

4. **Dictate.** Tap **Listen** and speak. Your words appear in the focused field
   on the computer. **Send Enter** and **Ctrl+Enter** submit them. **Models**
   downloads a speech model if the app has none yet.

## Privacy

Speech is recognized on the phone. No audio or transcript leaves the device.

## License

Blustroke's own code, including the host CLI and firmware, is [MIT](LICENSE-MIT).
The Android app links [TinyASR](docs/android-model-measurements.md#tinyasr) and
is distributed as a combined application under GPL-3.0-or-later.
