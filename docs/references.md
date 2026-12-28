# Reference documents

The pairing and GATT behavior this repo depends on is specified outside it, and
a wrong claim about it is expensive: Android's SMP consent step and trouble's
bond semantics each cost a wrong design once. So the official sources are
pinned by URL and sha256 like the model payloads, fetched into the gitignored
`var/reference/` by `just references`, and cited by local file name from code
and docs instead of from memory.

The pins live in [fetch-references.sh](../scripts/fetch-references.sh); a hash
mismatch means upstream changed, so review the citation before bumping the pin.
The recipe needs network and is deliberately not a `just check` arm.

| Local file | What it answers | Cite it for |
| --- | --- | --- |
| `core-6.2-part-h-security-manager.html` | Bluetooth Core 6.2, Vol 3 Part H | Security Request rules (§2.4.6), bonding flags (Table 3.6), retry waiting intervals (§2.3.6), LESC association models |
| `core-6.2-part-g-gatt.html` | Bluetooth Core 6.2, Vol 3 Part G | CCCD requirements (Table 3.5), notify vs indicate, per-characteristic authentication |
| `zephyr-3.7-bt-conn.html` | Zephyr 3.7 `bt_conn` API | `bt_conn_set_bondable` is one-shot; security levels |
| `zephyr-3.7-bluetooth-le-host.html` | Zephyr 3.7 LE host guide | pairing triggered by GATT security properties or `bt_conn_set_security` |
| `programming_nrf52840_dongle.md` | Nordic Programmer guide | RESET, pulsing red LED and writing a HEX file |
| `nrf52840-dongle-hw-description.html` | Nordic nRF52840 Dongle User Guide, hardware description | board summary (LD1 green, LD2 RGB, SW1/SW2) |
| `nrf52840-dongle-hw-button-led.html` | Nordic nRF52840 Dongle User Guide, Buttons and LEDs | SW1 `P1.06`, LD1 `P0.06`, LD2 red `P0.08` / green `P1.09` / blue `P0.12` |

The two hardware rows are wired with an `unpinned` hash: their portal answers
Cloudflare error 1009 (country block) from this host, so `just references` fails
on them here, and the first successful fetch prints the sha256 to paste into the
recipe. Do not work around it with a hand-downloaded copy: the point is that the
recipe fetches it.

The Core spec is one HTML file per part with stable section numbers; cite the
section, never a page number, and name the local file so the reader can check
it directly under `var/reference/`.

## Not fetchable

- The Android developer reference regenerates on every publish, so its hash is
  not stable (checked: same URL, two fetches, different length). Android
  framework behavior is verified against the AOSP sources instead — for the
  pairing work, the `android_packages_modules_Bluetooth` clone at LineageOS
  `lineage-22.0`, which is what the code comments cite.
