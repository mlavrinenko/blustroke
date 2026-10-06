#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: slot("title", prompt: "Verb-first title, e.g. \"Wire the cross target\"", example: "Wire the cross target"),
  priority: slot("priority", kind: "int", default: 5),
  tags: slot("tags", kind: "list", default: ()),
)

== AS-IS

#slot("as-is", kind: "raw", prompt: "What we do not know yet", example: "We do not know whether the model streams on this device.")

== TO-BE

#slot("to-be", kind: "raw", prompt: "The decision this task will have reached", example: "We know whether to adopt the model, with numbers behind it.")

== Time-box

#slot("time-box", kind: "raw", default: "- TODO: the wall-clock budget before we stop")

== Plan

#slot("plan", kind: "raw", prompt: "Method: what to measure or try", example: "+ Run the model on one recording.\n+ Record RTF and memory.")

== Acceptance

#slot("acceptance", kind: "raw", prompt: "What makes the decision trustworthy", example: "The measurement is reproducible, on this phone.")

== Outcome

#slot("outcome", kind: "raw", default: "- TODO: the decision, with the measurement behind it")

== Non-goals

#slot("non-goals", kind: "raw", default: "- none")

== Files

#slot("files", kind: "raw", default: "- TODO: paths this task expects to touch")

== Risks

#slot("risks", kind: "raw", default: "- none")
