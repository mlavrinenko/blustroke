# The dongle on the desk: typing through it, pairing it, and diagnosing the
# Bluetooth link. The host-side scripts live in scripts/ and preflight
# themselves, so a missing dongle is a plain message rather than a stack trace.

set shell := ["bash", "-eo", "pipefail", "-c"]
set quiet := true
set ignore-comments := true
set working-directory := '..'

# Type via paired device.
type something="hi from blustroke" pause="3":
    sleep {{ pause }}
    cargo run -- type "{{ something }}"

# Use for the append/replace/delete desk test, e.g.
# `just dongle revise "hi" "hi again" "hel"`. The `type` recipe takes one text,
# so this is a separate recipe rather than a retarget of it. `$@` (via
# positional-arguments) forwards each text as one argv entry: interpolating the
# variadic directly would split a text containing spaces.

# Type snapshots in one session: one Reset, then each text in order.
[positional-arguments]
revise +snapshots:
    sleep 3
    cargo run -- type "$@"

# Bonding is only possible while SW1 is held, so the script connects first,
# waits for the button, then asks BlueZ to pair. btleplug has no Linux pairing
# API, so the CLI cannot do this itself.

# Pair a fresh dongle.
pair mac="":
    scripts/pair.sh "{{ mac }}"

# The cut exercises the firmware's release-all. Focus the editor during the
# pause; the cut happens `CUT_DELAY` seconds after the link comes up, so
# `CUT_PAUSE=3 CUT_DELAY=1 just dongle cut "…"`. A long snapshot gives the cut
# more typing to land in, e.g. a couple of sentences. The CLI's error on the
# dropped link is expected; check the editor for a repeating character or a
# stuck modifier afterwards.

# Type snapshots, then cut the BLE link mid-typing.
[positional-arguments]
cut +snapshots:
    scripts/cut.sh "$@"

# Only meaningful while no phone is connected: a connected peripheral stops
# advertising, so a working dongle linked to the app is invisible here. A stale
# host bond can hide it too; `forget` clears that. If nothing is connected and
# this still sees nothing, the dongle is not advertising — busy, hung or out of
# range — and it is not a phone problem.

# Scan from this host and say whether the dongle advertises.
scan:
    scripts/dongle-scan.sh

# A stale host bond can hide the dongle from discovery and can compete with the
# phone for the link, so clear it before debugging a "missing" dongle.

# Remove this host's bond to the dongle.
forget:
    scripts/dongle-forget.sh

# Print the dongle's USB presence and this host's Bluetooth view of it.
state:
    scripts/dongle-state.sh

# The dongle keeps one bond and is only bondable while SW1 is held, so the
# script discovers the address (or takes $DONGLE_ADDR, e.g. from the gitignored
# .env), waits for you to hold the button, then pairs. Pairing evicts the
# phone's bond: re-pair the phone afterwards.

# Bond this host to the dongle.
bond:
    scripts/dongle-bond.sh

# Grab the dongle's keyboard node, send right-Alt+Q and Gui+Space through the
# CLI, and fail unless the kernel events arrive. Needs `just dongle bond` and a
# free dongle (a connected phone stops it advertising).

# Prove the host receives chord modifiers end to end.
chord-check:
    scripts/dongle-chord-check.sh
