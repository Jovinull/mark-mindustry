# 8. A learned policy chooses projects; planners build them

*Accepted, December 2026. Replaces the part of [record 3](0003-classical-planning.md) that chose goals by fixed scores.*

**Situation.** With several products and machines, what to do next has no exact answer: another copper line now or the
graphite press first? It depends on the map and its effects appear many minutes later. How to build a line, in contrast,
is a search with a known best answer.

**Decision.** Specialists propose projects and describe each with 29 numbers. A policy scores them. One policy is a
formula written by hand. The other is a weighted sum of the same numbers, whose weights come from the cross-entropy
method, playing whole matches in the real game. Searches keep doing the designing, and the policy cannot make them break
a rule.

**Why not the others.**
- *Deep reinforcement learning* over tiles or orders needs far more matches than a laptop can play, and would have to learn
  geometry that a search already knows.
- *A larger model* for the same choice has more to learn from the same few thousand matches, and its reasons are hard to
  read. A weighted sum explains each decision by its largest terms, which the event log records.
- *Gradient methods* need a signal for each decision. Here only the end of the match says how good the choices were.

**Consequences.** Training takes hours on a laptop and playing costs microseconds. The policy cannot express that a number
matters only together with another. It inherits the limits of the projects it is offered.
