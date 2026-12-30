# 1. Run inside the game as a Java mod

*Accepted, December 2026*

**Situation.** The agent needs complete and current information, and must act only as a player can.

| Option | For | Against |
| --- | --- | --- |
| **Java mod, agent in the same process** | direct access to the game's own validation; one file to install; debuggable as one program | shares the frame budget; tied to the JVM |
| Mod plus external process | any language; a crash is isolated | a protocol, a second program and stale data, with no present need |
| Fork of the game | anything is possible | must follow every release; players must trust another game |
| Dedicated server | fast, no window | no player, research screen or campaign menu |
| Reading the screen and moving the mouse | no integration | slow and fragile, for no gain |

**Decision.** A Java mod. The agent itself lives in `core`, which does not know the game's classes and speaks only through
`GamePort`.

**Consequences.** One jar is enough. If a later technique needs another process, such as a Python training loop,
`GamePort` and the versioned contract are the place to cut. The mod must keep its share of each frame small, and that is
measured.
