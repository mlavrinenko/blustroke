#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Resolve per-OS layout maps by device OS",
  priority: 5,
  tags: ("android",),
  status: done(
    2026,
    9,
    19,
  )[Layouts.loadOverlay reads layouts-\<os>.txt and tolerates an absent or empty map; LayoutCatalog merges by HostOs and resolve(id, os) picks it at both sites (deviceLanguages, session choices); pickers stay base-only; app and proto tests green],
  links: related(
    "support-macos-option-host-layouts.typ",
  )[the machinery this pair captures maps against]
    + related(
      "support-windows-altgr-host-layouts.typ",
    )[the machinery this pair captures maps against],
)

== AS-IS

The asset `layouts.txt` is one XKB-derived map per layout and the app has no
way to read a second map for the same id. `Device.os` is carried but unused:
a macOS device currently resolves `de` to the Linux table.


== TO-BE

A captured per-OS map is a classpath resource beside the asset
(`layouts-macos.txt`, `layouts-windows.txt`), written by the host harness in
the asset's own block format. `LayoutCatalog` merges every map this build
ships, keyed by OS, and a device resolves each layout id through `Device.os`
first: the map's section for that id when the OS has one, the base section
otherwise. Pickers keep listing only base layouts, and a map that names an
unknown id changes nothing.


== Plan

+ Widen `Layouts.parse` to accept an empty registry and add
  `Layouts.loadOverlay(os)`, which yields no layouts when the resource is
  absent, so a build with no captured map behaves exactly as today.
+ Merge overlays into `LayoutCatalog`: `load` reads one per `HostOs`,
  `parse` takes overlay texts for tests, and `resolve(id, os)` picks the
  map before the base while `resolve(id)` stays the OS-less lookup.
+ Pass `device.os` at the two resolution sites: `deviceLanguages` and the
  session's layout choices in `DictationService`.
+ Test: a synthetic macOS map shifts `de`'s chord and the device OS picks
  it; an unknown id, an unknown OS and an empty or missing map change
  nothing; the picker lists no overlay entries; the proto loader treats an
  absent map as empty.


== Acceptance

+ A device whose OS has a captured map types through it; one whose OS has
  none types through the base map unchanged.
+ `android-test` (app and proto) and `just check` stay green with no
  overlay resources committed.
+ The only host dependency left is producing the map file, owned by the
  two capture tasks.


== Non-goals

- Capturing the real macOS or Windows map (the two host tasks).
- Per-character fallback between maps: a section's absence is per layout.
- User-layout copies keep the bytes they were copied from.


== Files

- android/proto/src/main/kotlin/com/blustroke/proto/Layouts.kt
- android/proto/src/test/kotlin/com/blustroke/proto/LayoutsTest.kt
- android/app/src/main/java/com/blustroke/app/LayoutCatalog.kt
- android/app/src/main/java/com/blustroke/app/Device.kt
- android/app/src/main/java/com/blustroke/app/DictationService.kt
- android/app/src/test/java/com/blustroke/app/LayoutCatalogTest.kt
- android/app/src/test/java/com/blustroke/app/DeviceBookTest.kt


== Risks

- An overlay must never shadow a user layout or invent an id; both are
  filtered against the base registry when merged.

