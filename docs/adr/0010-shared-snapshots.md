# 10. Snapshots share what did not change

*Accepted, December 2026. Refines [record 5](0005-snapshots.md).*

**Situation.** Copying every building into each snapshot took 8 ms with 20,000 of them, half a frame, several times per
second.

**Decision.** Buildings live in square chunks. A snapshot shares every chunk and the whole terrain with the one before
unless something in them changed, which the adapter learns from the game's events. A slow sweep corrects whatever no event
announced. Planners keep distances and ore fields for as long as the terrain they came from.

**Consequences.** The cost of observing follows what changed. In exchange the adapter must know every way in which the
game changes a building, and the tests compare its view with a complete one after random events.
