# 5. Plan on snapshots, in another thread

*Accepted, December 2026*

**Situation.** The game is single-threaded and its state may not be read from elsewhere. Designing a line takes about
10 ms when warm, and more than 50 ms the first time: several frames.

**Decision.** The game thread takes an immutable snapshot, and a single low-priority thread plans on it. Everything else
runs in the game thread. A finished plan is checked against the live game before use.

**Consequences.** There are no locks and no torn reads. A plan may be out of date by some ticks, which the check and the
reconciliation absorb. In the laboratory planning runs in place, so matches are repeatable.
