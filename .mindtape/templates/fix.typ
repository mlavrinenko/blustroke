#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: slot("title", prompt: "Task title"),
  priority: slot("priority", kind: "int", default: 5),
  tags: slot("tags", kind: "list", default: ()),
  estimate: slot("estimate", kind: "text", default: "(turns: 1)"),
)

== Repro

#slot("repro", kind: "raw", prompt: "The failing input, and the command that shows it")

== AS-IS

#slot("as-is", kind: "raw", prompt: "How it works today, and what hurts")

== TO-BE

#slot("to-be", kind: "raw", prompt: "The end state after this task")

== Plan

#slot("plan", kind: "raw", prompt: "Steps, each ending in a check")

== Acceptance

#slot("acceptance", kind: "raw", prompt: "Checkable conditions for done")

== Non-goals

#slot("non-goals", kind: "raw", default: "- none")

== Files

#slot("files", kind: "raw", default: "- TODO: paths this task expects to touch")

== Risks

#slot("risks", kind: "raw", default: "- none")
