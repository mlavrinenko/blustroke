# The dongle firmware

Board: Nordic PCA10059 (nRF52840 Dongle). The factory Open Bootloader stays and
the app is linked at `0x1000`.

## Memory map

| Range | Use |
| --- | --- |
| `0x000000..0x001000` | MBR |
| `0x001000..0x0DE000` | application (this firmware) |
| `0x0DE000..0x0E0000` | bond store (two 4 KiB pages) |
| `0x0E0000..0x100000` | Open Bootloader |

`firmware/memory.x` and `firmware/src/store.rs` are one decision in two files:
the linker length ends where the store begins.

## Stack

`embassy-nrf` + `nrf-mpsl` + `nrf-sdc` (Nordic's prequalified SoftDevice
Controller, linked in as a blob — no separate SoftDevice image) + `trouble-host`
peripheral + `embassy-usb` HID. Features, versions and the pins' rationale:
`firmware/Cargo.toml`.

## Board facts

- SW1 is `P1.06`, active low, with no external pull-up — the internal one is
  required for a defined level when released.
- The reset button is `P0.18`, also wired to `P0.19`/`P0.21`/`P0.23`/`P0.25`;
  leave those pins alone.
- LEDs are active low: LD1 green `P0.06`; LD2 RGB red `P0.08`, green `P1.09`,
  blue `P0.12`. Both green channels read yellow-green on this board.

## Boot

1. `VTOR = 0x1000` and PRIMASK cleared before `embassy_nrf::init`: the Open
   Bootloader does not relocate the vector table, so interrupts would otherwise
   vector through the MBR and the first timer await would hang.
2. MPSL is taken `with_timeslots` (bond-store flash writes run in a timeslot so
   the controller keeps running), then the SDC is built.
3. USB uses `SoftwareVbusDetect`: MPSL owns `POWER`, so the hardware VBUS
   detector never reports ready and the pull-up would never rise.
4. Two green blips (40 ms on / 60 ms off) fire once the security RNG is seeded
   and advertising is about to start. If the seed is still failing 12 s in, the
   red channel pulses (three 300 ms pulses per retry) while the probe retries.
5. `just fw release --features stage-blink` replaces the blip with the
   diagnostic ladder: a fast green double-pulse once the LED is up (stage 0,
   busy-waited so it needs no timer — if only it blinks, the time driver is
   dead), then green 1-3 after embassy init / MPSL init / the SDC build,
   green 4-5 around the bond-store read, red 1 entering the GATT loop, red 2
   after the seed; 150 ms pulses with a 1.2 s gap between groups. A production
   image carries none of it.

## Security model

The protocol rules below are cited from the pinned documents indexed in
[references.md](references.md); fetch them with `just references` before
checking a claim.

- LESC Just Works. The dongle owns the bond truth, but the phone starts a
  fresh pairing: it publishes a one-byte state on the `…b7e4` characteristic
  (read+notify) and takes DISARM/RESUME/ARM on `…b7e5`. With the app armed,
  holding SW1 opens the window and latches `set_bondable`, because the peer
  samples the bonding bit when its Pairing Request arrives; the app then runs
  one `createBond()` while the window is open, which keeps Android to its
  single system dialog. The dongle asks for security itself only to resume a
  stored bond (on connect, or on the app's RESUME). The window closes after
  30 s or when the pairing ends, so Android never sits in "bonding".
- A write requires `is_bonded_peer() && security_level()?.encrypted()`; anything
  else is disconnected with ATT `0x0e`. The `0x07` clear-bond frame travels
  through the same gate.
- One bond. It persists in the store pages, survives an app-only DFU update, and
  a long SW1 press (3 s or more) clears RAM and flash and confirms with three
  green blinks; the `0x07` clear-bond frame runs that same clear, so the app's
  Forget and the button cannot diverge. A chip erase clears it.
- The control runner must seed the security RNG before advertising;
  `wait_for_seeded` is that guarantee, and it is what the red pattern reports.
- Never log a bond: `LongTermKey` and `BondInformation` format their keys.

## Flashing a release image

For the **Nordic nRF52840 Dongle (PCA10059)** only.

1. Download `blustroke-firmware.hex` from [Releases](https://github.com/mlavrinenko/blustroke/releases).
2. Install [nRF Connect for Desktop](https://www.nordicsemi.com/Products/Development-tools/nRF-Connect-for-Desktop),
   then install and open **Programmer** inside it.
3. Plug in the dongle. Press **RESET** (not **SW1**). The light should pulse red.
4. Click **Select device**, choose the dongle, then **Add file → Browse**.
   Open `blustroke-firmware.hex` and click **Write**.
5. The dongle restarts and disappears from Programmer. Leave it plugged in
   and [pair your phone](../README.md#on-your-computer-optional).

[See Nordic’s button diagram](https://github.com/NordicSemiconductor/pc-nrfconnect-programmer/blob/0d3f93bde748fb68f5c38c3b2328867a2361076b/doc/docs/programming_nrf52840_dongle.md).

### Command-line alternative

Download `blustroke-firmware.elf` and `blustroke-firmware.elf.sha256` from the
same release. Press **RESET**, then run:

    cargo install nrfdfu --version 0.2.1 --locked
    sha256sum -c blustroke-firmware.elf.sha256 && nrfdfu blustroke-firmware.elf

The checksum detects a damaged download, not a compromised release. An
app-only update keeps the pairing; a chip erase clears it.

## Flashing and diagnosing

- `just fw flash` builds the release image and writes it through the Open
  Bootloader; put the dongle in DFU first (hold RESET, replug). `just
  fw release` builds without flashing, and `just fw flash ELF=<path>` flashes
  another image, such as the `stage-blink` build.
- `just dongle state` shows the USB presence and this host's Bluetooth view;
  `just dongle scan` says whether the dongle advertises; `just dongle forget`
  removes this host's stale bond.
- `just dongle bond` pairs this host: it finds the address (or takes
  `$DONGLE_ADDR`, e.g. from the gitignored `.env`), waits for you to hold SW1,
  pairs and fails unless `Bonded: yes`. The dongle keeps one bond, so this
  evicts the phone's and the phone must re-pair afterwards.
- `just dongle chord-check` proves a chord arrives on the host: it grabs the
  dongle's keyboard node with `evtest`, sends right-Alt+Q, Gui+Space and the
  modifier-only Alt+Shift through the host CLI, and fails unless the kernel
  events show up. Run it after a flash that touches the modifier or HID path.
- A connected phone stops the dongle advertising, and a stale host-side bond
  hides it from discovery. Rule both out before blaming the firmware.

## Field notes

- A panic or hard fault resets the chip; DFU entry is always physical.
- The firmware types nothing at boot: the USB task blocks on the keyboard
  channel until a frame arrives.
