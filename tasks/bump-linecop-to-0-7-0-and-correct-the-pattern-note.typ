#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Bump linecop to 0.7.0 and correct the pattern note",
  priority: 3,
  tags: (),
  status: done(2026, 10, 7)[linecop --version prints 0.7.0; just check passed],
)

== AS-IS

The flake gets linecop 0.4.0 through qahq. The comment above `overrides` in
`.linecop.yaml` says patterns are matched against the `./`-prefixed path,
"hence the leading `**/`". linecop 0.7.0 (qahq v0.5.0) reads a pattern as a
`.gitignore` line from the config file's directory: a bare `CHANGELOG.md`
matches at any depth, `*` stays inside one directory, and `./x` or `/x`
anchors to the root. The comment now explains a rule that no longer exists.


== TO-BE

The flake carries linecop 0.7.0, and the comment states the 0.7.0 rule.


== Plan

+ `nix flake update qahq`; check: `just check` passes (checked ahead with
  0.7.0: this repo's verdict and every file's limit are unchanged).
+ Rewrite the comment; check: it no longer mentions the `./` prefix.


== Acceptance

- `linecop --version` in the dev shell prints 0.7.0.
- The `.linecop.yaml` comment describes `.gitignore` pattern rules.


== Non-goals

- Rewriting the patterns. `**/CHANGELOG.md` and `CHANGELOG.md` now match the
  same files; `**/android/README.md` would narrow if anchored, so leave it.


== Files

- `flake.lock`
- `.linecop.yaml`


== Risks

- none
