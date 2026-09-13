#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Add a dotenv for local endpoints",
  priority: 4,
  tags: ("tooling",),
  status: done(2026, 9, 13),
)

== AS-IS

`scripts/say.sh` reads `$TTS_URL` and friends from the environment only, so
every run spells the endpoint out inline or exports it by hand, and a
machine's preference cannot be saved anywhere tracked-free.


== TO-BE

A gitignored `.env` carries a machine's endpoint, `.envrc` loads it through
direnv, the script sources it as a fallback, and a committed `.env.example`
documents the keys. An exported variable still wins over the file.


== Plan

+ Commit `.env.example` with TTS_URL, TTS_MODEL and TTS_VOICE.
+ Ignore `.env` and load it from `.envrc` and from `scripts/say.sh`.
+ Document the file in the android README and the development guide.


== Acceptance

+ `just android-samples` with only a `.env` set reaches the endpoint.
+ An inline `TTS_URL=... just android-samples` overrides `.env`.


== Non-goals

- none

== Files

- .env.example
- .envrc
- .gitignore
- scripts/say.sh
- android/README.md
- docs/development.md


== Risks

- A shell-format `.env` is not a full dotenv parser; keep it to KEY=VALUE.


== Outcome

- A gitignored `.env` carries TTS_URL, TTS_MODEL and TTS_VOICE; `.envrc` loads
  it through direnv and `scripts/say.sh` sources it for runs outside the dev
  shell, with an exported variable winning in both. `.env.example` documents
  the keys and the README and development guide point at it.
- Verified: direnv exports the local endpoint, an inline `TTS_URL=... direnv
  exec` still wins, and `just android-samples` regenerated a fixture through
  the configured endpoint.
- Commit 476e661.
