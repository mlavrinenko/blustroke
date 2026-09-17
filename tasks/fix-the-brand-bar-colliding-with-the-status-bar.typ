#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Fix the brand bar colliding with the status bar",
  priority: 6,
  tags: ("android", "ui"),
  status: done(2026, 9, 18)[landed in be39eae],
)

== AS-IS

targetSdk is 36 and MainActivity never opts into edge-to-edge. On Android 15+
the platform enforces it anyway: the status bar turns transparent and content
is laid out behind it, so the brand bar's mark and model line sit under the
clock and icons. The Honor runs Android 10, where the window is still inset by
the decor, so the phone cannot show the bug. Verified against AOSP
PhoneWindow.java (change 309578419, @EnabledSince VANILLA_ICE_CREAM), the
Android 15 behavior-changes section "Edge-to-edge enforcement", and Android
16's "Edge to edge opt-out going away".


== TO-BE

The shell is edge-to-edge on every supported API: MainActivity calls
enableEdgeToEdge with dark system-bar styles, and the brand bar pads its
content by the top and horizontal safe-drawing insets while its black
background still reaches the screen edge. `just android-screens` on the API 35
AVD shows the clock clear of the mark on all three destinations.


== Plan

- Call enableEdgeToEdge(SystemBarStyle.dark(...)) in MainActivity.onCreate,
  before super, so API below 35 handles insets the same way.
- Pad BrandBar with WindowInsets.safeDrawing (top + horizontal) after its
  background and before the content padding.
- Run `just android-screens` and compare the PNG against the old overlap;
  then `just android-check`.


== Acceptance

- var/screens/dictate.png, models.png and settings.png on the API 35 AVD show
  the status-bar clock clear of the brand mark and model line, with the bar's
  background still black behind the status bar.
- System-bar icons stay light on the always-dark theme, and the Android 10
  path applies the same insets instead of double padding.
- just check stays green.


== Non-goals

- none

== Files

- android/app/src/main/java/com/blustroke/app/MainActivity.kt
- android/app/src/main/java/com/blustroke/app/ui/AppShell.kt


== Risks

- enableEdgeToEdge changes Android 10 from decor-inset to app-handled insets;
  the Scaffold body and the pairing overlay already consume their own insets,
  but only a screenshot on API 35 is available as evidence here.


== Outcome

- Commit be39eae. The API 35 screenshots show the clock clear of the mark on
  all three destinations with the bar still black behind it; `just check` green.

