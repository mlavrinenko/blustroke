#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: slot("title", prompt: "Task title"),
  priority: slot("priority", kind: "int", default: 5),
  tags: slot("tags", kind: "list", default: ()),
  estimate: slot("estimate", kind: "text", default: "(turns: 1)"),
)

== AS-IS

#slot("as-is", kind: "raw", prompt: "What we do not know yet")

== TO-BE

#slot("to-be", kind: "raw", prompt: "The decision this task will have reached")

== Time-box

#slot("time-box", kind: "raw", default: "(turns: 1)")

== Plan

#slot("plan", kind: "raw", prompt: "Method: what to measure or try")

== Acceptance

#slot("acceptance", kind: "raw", prompt: "What makes the decision trustworthy")

== Outcome

#slot("outcome", kind: "raw", default: "- TODO: the decision, with the measurement behind it")

== Non-goals

#slot("non-goals", kind: "raw", default: "- none")

== Files

#slot("files", kind: "raw", default: "- TODO: paths this task expects to touch")

== Risks

#slot("risks", kind: "raw", default: "- none")
