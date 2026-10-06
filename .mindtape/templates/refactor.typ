#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: slot("title", prompt: "Verb-first title, e.g. \"Wire the cross target\"", example: "Wire the cross target"),
  priority: slot("priority", kind: "int", default: 5),
  tags: slot("tags", kind: "list", default: ()),
)

== AS-IS

#slot("as-is", kind: "raw", prompt: "How it works today, and what hurts", example: "Today this path is hardcoded, and a second case means a code change.")

== TO-BE

#slot("to-be", kind: "raw", prompt: "The end state after this task", example: "The behavior comes from config; no code change per case.")

== Plan

#slot("plan", kind: "raw", prompt: "Steps, each ending in a check", example: "+ Reproduce the gap.\n+ Change the seam.\n+ Run `just check`.")

== Acceptance

#slot("acceptance", kind: "raw", prompt: "Checkable conditions for done", example: "`just check` is green, and a test covers the new case.")

== Invariants

#slot("invariants", kind: "raw", prompt: "Behavior and gates that must not change", example: "The CLI output stays byte-identical for existing inputs.")

== Non-goals

#slot("non-goals", kind: "raw", default: "- none")

== Files

#slot("files", kind: "raw", default: "- TODO: paths this task expects to touch")

== Risks

#slot("risks", kind: "raw", default: "- none")
