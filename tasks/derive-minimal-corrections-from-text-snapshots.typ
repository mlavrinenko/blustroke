#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Derive minimal corrections from text snapshots",
  priority: 8,
  tags: ("proto", "diff"),
  status: done(2026, 9, 11),
  links: depends-on(
    "define-the-proto-frame-codec-and-golden-vectors.typ",
    "map-characters-to-us-hid-strokes-behind-a-layout-trait.typ",
  )
    + related(
      "ship-blustroke-phone-speech-to-any-pc-over-a-usb-dongle.typ",
    )[phase 2],
)

== AS-IS

Nothing turns a new text snapshot into keystrokes. Retyping the whole text on
every snapshot would fight the host cursor and multiply latency as the
dictation grows.


== TO-BE

A pure function `plan(old, new, layout, emit)` that emits strokes in typing
order without allocating: longest common prefix over `char`s, one Backspace
stroke per char to remove, then the layout strokes for the new tail. Identical
snapshots produce no strokes; a growing dictation produces only the appended
characters. The tail is validated before the first emit, so an untypable
character never leaves a half-typed plan.


== Plan

+ Implement the diff over `char` boundaries, never bytes, so multibyte text
  is never split.
+ Reuse the layout trait for the tail; surface `UnknownChar` as a defined
  error rather than dropping keystrokes.
+ Table-driven tests: append, replace the last word, delete a suffix, same
  text, empty old, empty new, and a non-ASCII tail.
+ `just fix-check`.


== Acceptance

+ `plan("", "hello")` is exactly the strokes for `hello`.
+ `plan("hello", "hello world")` is the strokes for ` world` and no
  Backspace.
+ A table-driven test pins each of the cases above; identical text yields an
  empty vector.
+ `just fix-check` is green.


== Non-goals

- Throttling or coalescing snapshots; the wire carries whatever the phone
  computes, and rate control is a phase 3 question.
- Grapheme clusters: v1 works per `char`; combining marks are phase 6.


== Files

- proto/src/diff.rs
- proto/src/lib.rs


== Risks

- Streaming partials can revise one word repeatedly; the diff is still
  correct but the wire traffic is quadratic in revisions. Phase 3 measures it
  before adding rate control.
- Backspace semantics assume the host has no text selected; the dongle must
  release all strokes before a snapshot is applied.

