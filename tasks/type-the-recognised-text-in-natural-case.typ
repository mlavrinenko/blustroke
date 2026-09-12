#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Type the recognised text in natural case",
  priority: 8,
  tags: ("android", "stt"),
  status: done(2026, 9, 12)[sentence-case normaliser applied at the source],
  links: related(
    "ship-blustroke-phone-speech-to-any-pc-over-a-usb-dongle.typ",
  )[quality]
    + related("rebuild-the-dictate-screen.typ")[display],
)

== AS-IS

- The English zipformer tokenizer is uppercase: both
  `android/models/sherpa/zipformer-en-int8/tokens.txt` and the fp32 set carry
  495 tokens with uppercase letters and only 3 with lowercase, so the
  recogniser emits `THE QUICK BROWN FOX`. The app sends that, the dongle types
  it, and the transcript shows the same all-caps text.

== TO-BE

- The app displays and types natural case. At minimum sentence case: lowercase
  the recognised text, then capitalise the first letter of each sentence and
  the pronoun `I`.
- The transform is pure and unit-tested, and it runs once, at the source, so
  the transcript, the shadow and the wire cannot disagree.

== Plan

+ Add a `CaseNormalizer` in the app: pure Kotlin, JVM-testable, deterministic.
+ Apply it to `Recognition.display` and `Recognition.segment` where the
  recogniser result is turned into state, not at each consumer.
+ Table-test sentence starts, `I` and `i'm`, text without punctuation and empty
  input.
+ Keep the normaliser even if a cased model is adopted later, so a model switch
  cannot reintroduce all caps.

== Acceptance

+ Dictating "the quick brown fox. i am here" types "The quick brown fox. I am
  here".
+ The transcript and the typed text have identical case.
+ Unit tests cover the rules, and `just android-test` and `just check` are
  green.


== Outcome

- Commits 647dcb6 (normaliser) and 1d07595 (apply it at the source).
- `CaseNormalizer` is a pure Kotlin object: locale-invariant lowercase, then
  capitalise the first letter, after `.`/`?`/`!`/newline, and standalone `i`
  with `i'm`/`i've`/`i'll`/`i'd` (straight and curly apostrophes). Only case
  changes; spacing and length are preserved, and it is idempotent.
- Applied once in `SherpaSession`: `display()` normalises the joined text and
  `currentSegment()` is the normalised full text minus the normalised committed
  prefix, so the transcript and the wire agree by construction.
- `CaseNormalizerTest` tables the rules; `just android-test`, `just
  android-build` and `just check` are green. The on-device install and the
  spoken host check are the maintainer's.


== Non-goals
- Punctuation restoration, inverse text normalisation or number formatting.
- A per-user case setting (lowercase or as-is); that can follow later.

== Files

- android/app/src/main/java/com/blustroke/app/
- android/app/src/test/java/com/blustroke/app/

== Risks

- Case cannot be recovered perfectly; sentence case is a heuristic and can
  capitalise after an abbreviation. It is still far better than all caps.
