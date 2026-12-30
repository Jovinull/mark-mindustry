# 3. Classical planning, no machine learning yet

*Accepted, December 2026*

**Situation.** The first skill is to design and build a line from an ore to the core. The rules of the game are known
exactly, a wrong tile makes the whole line useless, and the reason for each decision must be visible.

**Decision.** Utility scores choose goals, a hierarchical task network breaks them down, Dijkstra finds routes, and a
greedy search places drills.

**Why not the others.**
- *Reinforcement learning* would need millions of matches to approximate what a search finds in some 10 ms, without a guarantee.
- *Language models* are slow, not reproducible, and bad at exact positions.
- *Exact optimisation* could improve drill placement. How far the greedy result is from the best one has not been
  measured. It is a better match for factories, where parts depend on each other.
- *Behaviour trees* react well but do not reason about prices and prerequisites, which is what a campaign needs.

**Consequences.** Plans are explainable, repeatable and fast. The quality of the agent is limited by its models of the
game, which people have to write. Learning remains an option for skills that resist this, above all combat.
