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

# Type a sequence of snapshots in one session, one Reset then each text in
# order. Use for the append/replace/delete desk test, e.g.
# `just dongle revise "hi" "hi again" "hel"`. The `type` recipe takes one text, so
# this is a separate recipe rather than a retarget of it. `$@` (via
# positional-arguments) forwards each text as one argv entry: interpolating
# the variadic directly would split a text containing spaces.
[positional-arguments]
revise +snapshots:
    sleep 3
    cargo run -- type "$@"

# Pair a fresh dongle. Bonding is only possible while SW1 is held, so the
# script connects first, waits for the button, then asks BlueZ to pair.
# btleplug has no Linux pairing API, so the CLI cannot do this itself.
pair mac="":
    scripts/pair.sh "{{ mac }}"

# Type snapshots, then cut the BLE link mid-typing to exercise the firmware's
# release-all. Focus the editor during the pause; the cut happens `CUT_DELAY`
# seconds after the link comes up, so `CUT_PAUSE=3 CUT_DELAY=1 just dongle cut "…"`.
# A long snapshot gives the cut more typing to land in, e.g. a couple of
# sentences. The CLI's error on the dropped link is expected; check the editor
# for a repeating character or a stuck modifier afterwards.
[positional-arguments]
cut +snapshots:
    scripts/cut.sh "$@"

# Scan from this host and say whether the dongle advertises. Only meaningful
# while no phone is connected: a connected peripheral stops advertising, so a
# working dongle linked to the app is invisible here. A stale host bond can
# hide it too; `forget` clears that. If nothing is connected and this still
# sees nothing, the dongle is not advertising — busy, hung or out of range —
# and it is not a phone problem.
scan:
    scripts/dongle-scan.sh

# Remove this host's bond to the dongle. A stale host bond can hide the dongle
# from discovery and can compete with the phone for the link, so clear it
# before debugging a "missing" dongle.
forget:
    scripts/dongle-forget.sh

# Print the dongle's USB presence and this host's Bluetooth view of it.
state:
    scripts/dongle-state.sh

# Bond this host to the dongle. The dongle keeps one bond and is only bondable
# while SW1 is held, so the script discovers the address (or takes
# $DONGLE_ADDR, e.g. from the gitignored .env), waits for you to hold the
# button, then pairs. Pairing evicts the phone's bond: re-pair the phone
# afterwards.
bond:
    scripts/dongle-bond.sh

# Prove the host receives chord modifiers end to end: grab the dongle's
# keyboard node, send right-Alt+Q and Gui+Space through the CLI, and fail
# unless the kernel events arrive. Needs `just dongle bond` and a free dongle
# (a connected phone stops it advertising).
chord-check:
    scripts/dongle-chord-check.sh
