# Reference documents

The pairing and GATT behavior this repo depends on is specified outside it, and
a wrong claim about it is expensive: Android's SMP consent step and trouble's
bond semantics each cost a wrong design once. So the official sources are
pinned by URL and sha256 like the model payloads, fetched into the gitignored
`var/reference/` by `just references`, and cited by local file name from code
and docs instead of from memory.

The pins live in the `references` recipe in the [Justfile](../Justfile); a hash
mismatch means upstream changed, so review the citation before bumping the pin.
The recipe needs network and is deliberately not a `just check` arm.

| Local file | What it answers | Cite it for |
| --- | --- | --- |
| `core-6.2-part-h-security-manager.html` | Bluetooth Core 6.2, Vol 3 Part H | Security Request rules (§2.4.6), bonding flags (Table 3.6), retry waiting intervals (§2.3.6), LESC association models |
| `core-6.2-part-g-gatt.html` | Bluetooth Core 6.2, Vol 3 Part G | CCCD requirements (Table 3.5), notify vs indicate, per-characteristic authentication |
| `zephyr-3.7-bt-conn.html` | Zephyr 3.7 `bt_conn` API | `bt_conn_set_bondable` is one-shot; security levels |
| `zephyr-3.7-bluetooth-le-host.html` | Zephyr 3.7 LE host guide | pairing triggered by GATT security properties or `bt_conn_set_security` |

The Core spec is one HTML file per part with stable section numbers; cite the
section, never a page number, and name the local file so the reader can check
it directly under `var/reference/`.

## Not fetchable

- Nordic's nRF52840 Dongle User Guide (`docs.nordicsemi.com`,
  `infocenter.nordicsemi.com`) answers 403 to both curl and the fetch tool from
  this host. The board facts in [firmware.md](firmware.md) are therefore pinned
  by `firmware/src/main.rs` and `firmware/src/led.rs` plus observation on the
  attached dongle; download the guide in a browser when a hardware claim needs
  Nordic's word.
- The Android developer reference regenerates on every publish, so its hash is
  not stable (checked: same URL, two fetches, different length). Android
  framework behavior is verified against the AOSP sources instead — for the
  pairing work, the `android_packages_modules_Bluetooth` clone at LineageOS
  `lineage-22.0`, which is what the code comments cite.
