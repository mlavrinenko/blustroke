#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Carry the host OS on each device",
  priority: 5,
  tags: ("android",),
  status: done(
    2026,
    9,
    18,
  )[HostOs on Device: persisted as chord,os, editor chips, summary and signature; old records read as Linux, the fixture pins macOS, android-test and android-check green],
)

== AS-IS

A device names its host layouts and its switch chord but not the machine's
operating system (`Device.kt`). The typing tables are one XKB-derived map
per layout, so the macOS Option divergence has no way in: even once a
macOS table exists, the plan cannot tell whether a device is a Mac.


== TO-BE

`Device` carries a `HostOs` — Linux, Windows or macOS — persisted with the
device and chosen in the editor, and a stored device without the field
reads as Linux. The OS threads through the codec, the editor and the
device summary, and the layout signature moves with it, so the per-OS
layout table the macOS task adds has a key to resolve against.


== Plan

+ Add `HostOs` and the defaulted `os` field to `Device`; widen the record's
+ typing field to `chord,os`, so an old record without the comma reads as
+ Linux and an old build reads the chord it knows.
+ Thread `os` through `DeviceBook.add`/`update`, `deviceDraft` and
+ `layoutSignature`, show it in the editor as chips and in the summary
+ when it is not Linux.
+ Refresh `android/fixtures/devices.txt` and test: round-trip, missing-OS
+ default, legacy profile default, signature moves with the OS.


== Acceptance

+ A device round-trips its OS; a record without the field reads as Linux
+ and keeps its chord.
+ The editor offers the three OSes; the summary names a non-Linux host.
+ `android-test`, `android-check` and `just check` stay green.


== Non-goals

- Selecting a per-OS layout table or detecting the host OS over USB; the
  macOS task owns the consumer.
- Per-OS modifier semantics beyond the table choice.


== Files

- android/app/src/main/java/com/blustroke/app/Device.kt
- android/app/src/main/java/com/blustroke/app/ui/devices/DeviceEditor.kt
- android/app/src/main/java/com/blustroke/app/ui/settings/DevicesSection.kt
- android/app/src/main/java/com/blustroke/app/ui/models/ModelsScreen.kt
- android/app/src/main/res/values/strings.xml
- android/app/src/main/res/values-ru/strings.xml
- android/app/src/main/res/values-zh-rCN/strings.xml
- android/fixtures/devices.txt
- android/app/src/test/java/com/blustroke/app/DeviceBookTest.kt


== Risks

- The store format stays append-only-compatible: a comma in the typing
  field must read as the old chord on an older build, never corrupt a
  device.

