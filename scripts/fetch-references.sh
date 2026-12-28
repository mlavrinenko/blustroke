#!/usr/bin/env bash
# `just references` — fetch the official documents this repo cites into the
# gitignored `var/reference/`, pinned by URL and sha256.
set -euo pipefail

scripts/fetch.sh "https://www.bluetooth.com/wp-content/uploads/Files/Specification/HTML/Core-62/out/en/host/security-manager-specification.html" "var/reference/core-6.2-part-h-security-manager.html" "6adb0bed64d801aaa8dbbfe480276714c18292746876b6a1904b1acafe98c272"
scripts/fetch.sh "https://www.bluetooth.com/wp-content/uploads/Files/Specification/HTML/Core-62/out/en/host/generic-attribute-profile--gatt-.html" "var/reference/core-6.2-part-g-gatt.html" "002ee39efb95fcf2a145b336812fe24a144d0e4efc09faaffc76e5858c91ff4d"
scripts/fetch.sh "https://docs.zephyrproject.org/3.7.0/doxygen/html/group__bt__conn.html" "var/reference/zephyr-3.7-bt-conn.html" "76185c5cf3f020e39bae0542f01daa8e3d2824d286dfd5080eec61880e9b36f8"
scripts/fetch.sh "https://docs.zephyrproject.org/3.7.0/connectivity/bluetooth/bluetooth-le-host.html" "var/reference/zephyr-3.7-bluetooth-le-host.html" "3125c6f2048860e6a8194151e70d9654f5f9bc7754036b438c0493fbc072b15e"
scripts/fetch.sh "https://raw.githubusercontent.com/NordicSemiconductor/pc-nrfconnect-programmer/0d3f93bde748fb68f5c38c3b2328867a2361076b/doc/docs/programming_nrf52840_dongle.md" "var/reference/programming_nrf52840_dongle.md" "732d743a4d9140f8655820ae2780b95b63ae47539e7b1019433540d8bdccb247"
# Nordic's portal 403s with Cloudflare 1009 (country block) from this host.
# Wired unpinned so the first fetch from an allowed network records the
# hashes; see docs/references.md.
scripts/fetch.sh "https://docs.nordicsemi.com/bundle/ug_nrf52840_dongle/page/UG/nrf52840_Dongle/hw_description.html" "var/reference/nrf52840-dongle-hw-description.html" "unpinned"
scripts/fetch.sh "https://docs.nordicsemi.com/bundle/ug_nrf52840_dongle/page/UG/nrf52840_Dongle/hw_button_led.html" "var/reference/nrf52840-dongle-hw-button-led.html" "unpinned"
