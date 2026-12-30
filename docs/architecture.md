# Architecture

```
            core  (pure Java, knows nothing about the game's classes)
  ┌──────────────────────────────────────────────────────────────────┐
  │  MarkKernel: perceive → choose goal → plan → execute → verify    │
  │     │                │            │          │          │        │
  │  Observation    AgentModule      HTN       Task     telemetry    │
  │  (snapshot)     (industry)    + planners           + memory      │
  └──────┬─────────────────────────────────────────────────┬─────────┘
         │ observe()                             execute(GameAction)
  ┌──────┴─────────────────────────────────────────────────┴─────────┐
  │  GamePort   implemented by   mod/mark.game.MindustryPort         │
  └──────┬───────────────────────────────────────────────────┬───────┘
         │                                                   │
   mod/mark.client                                       lab/mark.lab
   visual game: keys, overlay,                  the same game without a window:
   research screen, unattended runs             fixed steps, seeds, accelerated
```

| Module | Contents | Depends on |
| --- | --- | --- |
| `core` | The agent: contract, planners, tasks, memory, telemetry | nothing |
| `mod` | `mark.game` adapts the game to the contract; `mark.client` binds it to the visual game | `core`, the game |
| `lab` | Headless harness, generated maps, experiments and integration tests | `core`, `mod`, the server build of the game |
| `check` | A second mod that presses the real keys in the visual game to test the controls | the game |

Only one file is installed, `mark-mindustry.jar`, holding `core` and `mod`. The agent runs inside the game's process. The
`lab` and `check` modules are never shipped.

## One decision

The kernel is called every 10 game ticks (six times per second).

1. **Perceive.** `ObservationBuilder` takes an immutable snapshot. It is the only place that decides what the agent may
   know; everything hidden by the fog is removed there. Terrain is cached and updated from the game's tile events.
2. **Choose.** Every `AgentModule` proposes goals with a utility from 0 to 1. The industry module multiplies the
   importance of the item, how little of it is in stock and how little of it is being produced. A goal that failed waits
   a minute before it can be chosen again.
3. **Plan.** The module turns the goal into a list of tasks. In the visual game this happens in a low-priority thread that
   works only on the snapshot, so a long search never freezes a frame. The world moves on meanwhile, so the finished plan
   is checked against the live game before use.
4. **Execute.** The current task looks at the newest snapshot and issues actions.
5. **Verify.** A line counts as done only after the core has received the expected flow. What already arrived without the
   line is subtracted: the agent knows the measured rate of its own lines, and when any other machine touches the core it
   measures the inflow for 20 seconds before building. If the core is full, no flow can be seen; the line is then kept
   and logged as `core_full_unverified`.

## Planning a line

`IndustryDomain` is an HTN. A line needs its blocks to be available, its price in the core, construction and verification.
Each need has alternatives, such as "already unlocked" or "gather and research", so the same network gives two tasks in a
sandbox match and seven in a new campaign.

`MiningPlanner` designs the line:

1. `OreCounter` applies the game's own rule for which ore a drill extracts from mixed tiles, giving every useful position.
2. `RouteField` runs Dijkstra once from the core outwards over (tile, direction) states, with a price for turns and for
   covering ore. One search yields the best route from every tile.
3. For the 96 most promising starting points it adds drills along the route, richest first, up to the capacity of the
   conveyor.
4. Each candidate is scored by what it delivers in four minutes minus its price. Missing materials weigh more. Drills are
   dropped until the line costs no more than can be obtained, and pieces that already stand are free. Drills are never
   placed next to a machine of another line, or of the human player, because they would push ore into it.

`BlueprintValidator` then checks the result independently: every conveyor leads to the next, the last one feeds the core,
every drill touches the line, and nothing overlaps.

## Execution by reconciliation

`ConstructTask` does not follow a script. At each decision it compares the blueprint with what stands and orders only what
is missing, a few pieces at a time and within reach. Lost orders, destroyed pieces and pauses therefore need no special
handling. It fails, naming the culprits, when a tile is taken, when an order is refused repeatedly, or when as many pieces
have been destroyed as the whole line has.

After a failure, the pieces that still stand become free material for the next plan. Tiles that refused construction and
drills that delivered nothing are avoided for two minutes. After four failed attempts the goal is abandoned.

## Memory

One JSON file per world keeps the finished lines, their measured rate and the unfinished draft. On loading, each entry is
compared with the world: whatever no longer stands is either repaired or forgotten. This is what lets the agent continue
after the game restarts. A line returns only when most of it still stands, and a memory from a much later moment than the
game's own clock belongs to another match on the same map: it is discarded. A damaged file is reported and ignored.

## Safety

- The kernel stops by itself after three consecutive internal errors, or when no core is left, and releases the unit.
- Pausing or stopping cancels the plans the agent queued, stops mining and ends movement. Plans queued by the human stay.
  The game remembers the plans of a dead unit and hands them to the next one, so they are withdrawn from there too.
- A movement key pauses the agent at once. When the human holds construction back with the game's own key, the agent
  pauses instead of overriding it.
- An evaluation ends when the rules, the difficulty or the fog change, or when its log can no longer be written.
- Every order, refusal, failure and plan goes to an event log, one JSON object per line.

## Where the next modules fit

Economy, energy, defence, units, research, exploration and campaign are future `AgentModule`s: they propose goals and turn
them into tasks, using the same observation, actions and memory. A strategic layer would replace the simple "highest
utility wins" rule in the kernel. Neither needs a change in `mod`, except for new observations or actions.
