#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Clamp the brand bar model line to one line",
  priority: 5,
  tags: ("android", "ui"),
  status: done(
    2026,
    9,
    19,
  )[one-line clamp, tap tooltip and x2 badge landed; android-screens captures both states and asserts line height, badge and tooltip dismissal on the API 35 AVD],
)

== AS-IS

The brand bar's second line joins the live model and the second pass with
" & " and allows two lines. A long name or pair wraps, so the header's
height follows the catalog, and the second-pass name can fall off the end.


== TO-BE

The model line is always exactly one line, ellipsized from the right. A tap
on the line opens a plain tooltip with the full names, one per line. When a
second pass is configured, an `x2` badge sits in the gutter under the mark
on the same line, so a two-pass install is told apart even when the second
name is hidden by the ellipsis. `just android-screens` captures both states
as review evidence.


== Plan

- Pure `brandBarUi(active, secondPass)` state (line, tooltip, badge) with
  JVM tests, written first.
- BrandBar: one-line Text with ellipsis, a TooltipBox/PlainTooltip on tap, the
  `x2` badge in the 28 dp gutter under the mark; strings in the three
  locales.
- Extend scripts/android-screens.sh: find the model line in the hierarchy,
  assert one-line height, capture the tooltip in the fresh state, then seed a
  long two-pass install through run-as, assert the `x2` badge, capture the
  tooltip with both names.
- `just android-test`, `just android-check`, `just android-screens`.


== Acceptance

- In the seeded long state the model line's hierarchy node is one text line
  high, and var/screens/model-tip-x2.png shows the ellipsis and the `x2`
  badge.
- var/screens/model-tip.png and model-tip-x2.png show the tooltip with the
  full name(s), one per line; it dismisses on its own.
- The `x2` badge node is present exactly when a second pass is configured.
- `just android-test`, `just android-check` and `just android-screens` are
  green.


== Non-goals

- none

== Files

- android/app/src/main/java/com/blustroke/app/ui/AppShell.kt
- android/app/src/main/java/com/blustroke/app/ui/BrandBarState.kt
- android/app/src/test/java/com/blustroke/app/ui/BrandBarStateTest.kt
- android/app/src/main/res/values/strings.xml
- scripts/android-screens.sh


== Risks

- Seeding SharedPreferences through run-as needs the debug build and must
  not leak into the fresh screenshots; the script clears app data first.


== Outcome

- `BrandBarState` holds the one-line `&`-join, the newline-split tooltip and
  the badge rule, unit-tested on the JVM; the bar renders the line with
  `maxLines = 1`, taps open a `PlainTooltip`, and the `x2` badge sits in the
  28 dp gutter under the mark.
- `just android-screens` captured `model-tip.png` and `model-tip-x2.png` on
  the API 35 AVD and asserted: the model line's hierarchy node is 63 px (one
  24 sp line box), the seeded pair's node carries the full joined text, the
  `x2` node renders, and the tooltip's Pop-Up window opens on tap and
  dismisses itself. Both PNGs reviewed: the seeded line ellipsizes and the
  tooltip shows both full names.
- `just android-test`, `just fix-check` and `just check` green.

