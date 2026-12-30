# 2. Pin one build of the game

*Accepted, December 2026*

**Situation.** Mods use the game's internal classes, which change between builds. The projects studied beforehand show the
result: two of the three did not compile against the current build.

**Decision.** Support exactly one stable build at a time: v8, build 160.9. The build downloads the official binaries and
checks their SHA-256.

**Consequences.** Results can be reproduced years later. Updating is a deliberate step, guided by integration tests that
run on the real game. Players of other builds are not supported.
