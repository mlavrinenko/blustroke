# The dongle on the desk: typing through it, pairing it, and diagnosing the
# Bluetooth link. The host-side scripts preflight themselves, so a missing
# dongle is a plain message rather than a stack trace.

set shell := ["bash", "-eo", "pipefail", "-c"]
set quiet := true
set ignore-comments := true
set working-directory := '..'

[doc("Type via paired device.")]
type something="hi from blustroke" pause="3":
    sleep {{ pause }}
    cargo run -- type "{{ something }}"

# `$@` forwards each text as one argv entry; interpolating the variadic directly
# would split a text containing spaces.
[doc("Type snapshots in one session: one Reset, then each text in order.")]
[positional-arguments]
revise +snapshots:
    sleep 3
    cargo run -- type "$@"

# Bonding is only possible while SW1 is held, so the script connects first,
# waits for the button, then asks BlueZ to pair. btleplug has no Linux pairing
# API, so the CLI cannot do this itself.
[doc("Pair a fresh dongle.")]
pair mac="":
    scripts/pair.sh "{{ mac }}"

# The cut exercises the firmware's release-all. Focus the editor during the
# pause; the cut happens `CUT_DELAY` seconds after the link comes up.
[doc("Type snapshots, then cut the BLE link mid-typing.")]
[positional-arguments]
cut +snapshots:
    scripts/cut.sh "$@"

# Only meaningful while no phone is connected: a connected peripheral stops
# advertising, so a working dongle linked to the app is invisible here.
[doc("Scan from this host and say whether the dongle advertises.")]
scan:
    scripts/dongle-scan.sh

# A stale host bond can hide the dongle from discovery and can compete with the
# phone for the link.
[doc("Remove this host's bond to the dongle.")]
forget:
    scripts/dongle-forget.sh

[doc("Print the dongle's USB presence and this host's Bluetooth view of it.")]
state:
    scripts/dongle-state.sh

# The dongle keeps one bond and is only bondable while SW1 is held. Pairing
# evicts the phone's bond: re-pair the phone afterwards.
[doc("Bond this host to the dongle.")]
bond:
    scripts/dongle-bond.sh

# Needs `just dongle bond` and a free dongle (a connected phone stops it
# advertising).
[doc("Prove the host receives chord modifiers end to end.")]
chord-check:
    scripts/dongle-chord-check.sh
