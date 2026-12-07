# UI text

Every string the app shows lives in
[`android/app/src/main/res/values/strings.xml`](../android/app/src/main/res/values/strings.xml),
with `values-ru/` and `values-zh-rCN/` beside it. `ui/LocalizationTest` keeps
the three in step: every locale carries the default key set, every translation
keeps the default's format placeholders, and no Compose `Text` or
`contentDescription` takes a hard-coded literal.

The English is a gate. `just android labels-check` runs Vale over the default
locale and then holds every rule of the style at `error`, so a rule cannot sit
at a level no gate enforces. `just android labels` writes the same strings to
`var/labels.md` for review.

## Reviewing the text

`just android labels` writes `var/labels.md`: one entry per string, in file
order, grouped by the `<!-- section -->` comments, with the English first, the
key beside it, and a translation only where it differs from the English. Read
it top to bottom, fix what reads badly in the XML, and re-run. The document is
generated and gitignored; never edit it.

A correction goes to `values/strings.xml`. When the meaning moves, the
translation moves with it: `LocalizationTest` catches a dropped placeholder but
cannot tell that a Russian sentence now says something else.

Check the claim, not only the wording. A note that names a control, an order of
steps or a model capability is a statement about the code, and the code is the
authority. A count that can be one is a `<plurals>`, not a `<string>`: `%1$d
entries` reads "1 entries".

## The standard

The English follows [ASD-STE100](https://www.asd-ste100.org/), the Simplified
Technical English standard, with one deliberate exception: a domain word the
reader already knows stays. "Dongle", "hotword", "diarization" and "transducer"
are the app's own vocabulary, and a plain paraphrase would cost the reader more
than it saves. Everything else the standard asks for applies.

- **One idea per sentence.** A sentence that needs a second pass is two
  sentences, or one sentence with a clause cut.
- **Twenty words at most.** `Prose.SentenceLength` is the repo's own rule at
  20, not the upstream 30. A label is read at a glance.
- **The imperative for an action, the active voice for a state.** "Tap Pair",
  not "Pairing should be tapped". "The app rejects a color below 4.5:1", not
  "a color below 4.5:1 is refused".
- **The short form.** "didn't", not "did not". `Prose.Contraction` holds the
  list.
- **The plain word.** "guess", not "hypothesis"; "sentence", not "utterance";
  "saved on this phone", not "written to this phone's app storage".
- **The name on the screen.** A note calls a control what the control is
  called. "Outline", not "boundary"; "key usage", not "usage ID". A term the
  screen never shows is a puzzle.
- **No puzzle.** A metaphor, a colon-and-aside or a four-word noun stack makes
  the reader stop. "Beam search trades speed for accuracy" is a puzzle; "Beam
  search is slower and a little more accurate" is not.

## The gate

`just android labels-check` is two steps.

`vale --config=.config/vale-ui.ini` reads the default locale. Vale has no
Android-resource reader, so the file goes through the HTML one, which is the
only reader that keeps the file's own line numbers and drops what is not prose:
an XML comment, a `name` attribute and a `<resources>` tag never reach a rule,
while the text inside `<string>` and `<item>` does. The Markdown reader is not
an option: it reads the four-space indent after the first blank line as a code
block and silently skips the rest of the file.

`scripts/check-vale-levels.sh` then reads every `.config/vale*.ini` and
requires `MinAlertLevel = error`, every rule line at `error` or `NO`, and every
rule of every style a section enables. It also compares `.config/vale/local/`
with the built copy, so a cached dev shell cannot keep linting yesterday's
rules. A control fixture runs first: a parser that stopped reading sections
would report a clean tree, which is what a correct gate reports too.

## The style

The rules come from four pinned flake inputs, built by
[`nix/vale-styles.nix`](../nix/vale-styles.nix) and linked at
`target/vale/styles` by the dev shell:

| Input | Rules |
| --- | --- |
| `tbhb/vale-ai-tells` | the AI-tell patterns: filler, hedging, promotional puffery, pseudo-clefts, overused vocabulary |
| `vale-cli/Google` | `Latin` |
| `vale-cli/Microsoft` | `Semicolon`, `Wordiness`, `PassiveVoice` |
| `vale-cli/write-good` | `Weasel` |

The build strips each upstream `level` so `.config/vale-ui.ini` owns every
level, and overlays the repo's own rules from `.config/vale/local/Prose/`:
`Contraction`, `EmDash`, `History`, `ProductName`, `SentenceLength`, `Shouting`
and `Spelling`. `SentenceLength` replaces the upstream rule, which allows 30
words.

Two rules are dropped, at `NO` in the config with the reason beside them.
`PassiveVoice` fires on 23 strings, nearly all of them right: a label describes
a state ("Saved") or an event the user did not cause ("Pairing was canceled"),
and the passive is the correct voice for both. `NegatedSubject` fires on the
three empty states, whose job is to name the absence.

## What the gate enforces

- Sentence case. The keybar's `CAPS ON`, `EDITING KEYS` and `LOCKED` are the
  exception: they are printed on a drawn keycap, where caps is the affordance.
- A comma, a colon or a full stop instead of an em dash. A label is one line
  with no room for the aside an em dash introduces.
- Two sentences instead of a semicolon.
- American English: "color", "recognizer", "diarization", "canceled".
  `Vale.Avoid` rejects the British forms so a regression fails the gate.
- `blustroke`, lowercase, wherever the name appears, including inside an
  example.
- No history. "no longer", "used to" and "formerly" describe a version the
  reader never saw. Bare "now" is allowed: "Pair now" is a button.
- No filler, hedging or promotional puffery. "tends to", "several" and "tiny"
  are the words the rules were tuned to leave alone, because in a label they
  name an exact quantity.

## Adding a word

A name whose case is part of the name goes in
`.config/vale/local/config/vocabularies/Prose/accept.txt`, one per line.
`Vale.Terms` enforces that exact case and every rule treats the entry as an
exception, so a name never trips the shouting or spelling rule. A common noun
stays out: "Diarization" opens a settings section and "dongle" opens a
sentence, and `Vale.Terms` would reject both.

A word the American dictionary lacks goes in
`.config/vale/local/Prose/words.txt`, one per line, case-insensitive.

A spelling the app never uses goes in the vocabulary's `reject.txt`, where
`Vale.Avoid` reports it as an error.
