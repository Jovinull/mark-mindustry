# 7. Fair play is enforced by the adapter

*Accepted, December 2026*

**Situation.** Results mean nothing if the agent can cheat, even by accident.

**Decision.** The rules live in the adapter, below the agent, in two places: `ObservationBuilder` decides what may be
known, and `MindustryPort` what may be done. The adapter never writes to the core, to buildings or to units; it only fills
the same queues and calls the same routines as the player's controls. There is no debugging entry that bypasses this.

Matches are marked as *development*, *training* or *evaluation*. In evaluation, the session refuses rules that favour the
player and ends if the rules, the difficulty or the fog change. Tests that interfere with a match, such as those that destroy
buildings, live in `lab` and are recorded as such.

**Consequences.** A new module cannot cheat without a visible change in the adapter. Some useful information, such as the
map behind the fog, is unavailable even for debugging.
