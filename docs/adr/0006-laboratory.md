# 6. Test on the real game, deterministically

*Accepted, December 2026*

**Situation.** Simulated games hide exactly the errors that matter. The official dedicated server runs in real time, has
no local player and does not support the campaign's menus.

**Decision.** `lab` starts the game's own simulation without a window, gives it a local player, and advances it in fixed
steps as fast as the processor allows. The same `AgentSession` runs there and in the visual game.

Two sources of randomness had to be removed. The game's clock is reset between matches. The neighbours of a building are
visited in the order of their identity hash, which the JVM draws at random, so the laboratory runs with a constant hash
(`-XX:hashCode=2`).

**Consequences.** Equal seeds give equal matches, and hundreds of matches take seconds. Limits: fog is uncovered by
threads that follow the real clock, so matches with fog are not repeatable; research and the choice of sectors need the
visual game.
