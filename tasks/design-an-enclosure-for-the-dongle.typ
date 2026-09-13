#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Design an enclosure for the dongle",
  priority: 3,
  tags: ("hardware",),
  status: cancelled(
    2026,
    9,
    13,
  )[already bought an enclosure; out of scope for the project for now],
  links: related("carry-blustroke-beyond-english-and-one-pc.typ")[beyond v1],
)

== AS-IS

- The dongle is a bare PCA10059. It is fragile on a desk, the button is hard to
  reach, and the LEDs are the only interface.

== TO-BE

- A simple case that keeps the USB-A plug, the button and the LEDs usable, and
  does not hide the LEDs.

== Plan

+ Measure the board and its connectors.
+ Model a two-part or snap-fit shell, print it, and iterate once.
+ Record the model and print notes in the repository so anyone can reproduce it.

== Acceptance

+ A printed case holds the dongle, leaves the button pressable and the LEDs
+ visible, and survives a plug/unplug cycle.

== Non-goals

- Injection-moulding or a production finish.

== Files

- var/ (working files, untracked)
- docs/ if the design notes are committed

== Risks

- 3D-printed tolerances vary; keep the design parametric.
