# Architecture

```
            core  (pure Java, knows nothing about the game's classes)
  ┌──────────────────────────────────────────────────────────────────┐
  │                          MarkKernel                              │
  │  perceive → propose → choose → plan → execute → measure          │
  │     │          │         │       │        │        │             │
  │ Observation Industry  Commander planners Tasks   Ledger,         │
  │ (snapshot)  Module    + Policy                   Memory          │
  └──────┬─────────────────────────────────────────────────┬─────────┘
         │ observe()                             execute(GameAction)
  ┌──────┴─────────────────────────────────────────────────┴─────────┐
  │  GamePort   implemented by   mod/mark.game.MindustryPort         │
  └──────┬───────────────────────────────────────────────────┬───────┘
         │                                                   │
   mod/mark.client                                       lab/mark.lab
   visual game: keys, panel,                     the same game without a window:
   research screen, unattended runs              matches, audit, training, tests
```

| Module | Contents | Depends on |
| --- | --- | --- |
| `core` | The agent: contract, strategy, planners, tasks, measurement, memory | nothing |
| `mod` | `mark.game` adapts the game to the contract; `mark.client` binds it to the visual game | `core`, the game |
| `lab` | Matches without a window, generated maps, the auditor, training and evaluation | `core`, `mod`, the server build of the game |
| `check` | A second mod that presses the real keys in the visual game to test the controls | the game |

Only `mark-mindustry.jar` is installed. It holds `core` and `mod` and runs inside the game's process.

## Eight steps, eight owners

| Step | Owner | What it may not do |
| --- | --- | --- |
| 1. Observe | `ObservationBuilder` | show what the player cannot see |
| 2. Propose projects | `IndustryModule` | rank them |
| 3. Choose | `Commander` with a `Policy` | know the map, or design anything |
| 4. Plan | HTN and the planners | touch the game; they see one snapshot |
| 5. Validate | `BlueprintValidator`, then the game's own rules | share code with the planners |
| 6. Execute | the tasks | give an order the player could not give |
| 7. Measure | `Ledger` and `Meter` | credit an estimate |
| 8. Learn | the laboratory, between matches | change a policy during a match |

**Observation.** Snapshots are immutable. Terrain and buildings are updated from the game's events, and only the parts that
changed are copied, so a base of 20 thousand buildings costs a few milliseconds. The kernel runs every 10 game ticks.

**Projects.** A project is one of: mine, factory, feed a factory, power, upgrade, extend, repair, reclaim, gather by hand,
wait. Every one comes with an estimate of its price, yield, duration and distance.

**Choice.** The commander describes every project with the same general features and lets the policy score them. It looks
again every five seconds while a project is under way, and may switch: the project left behind is suspended, and what
stands of it counts as progress when it is proposed again. A project that failed waits before it can return. The panel and
the log show the choice and the features that decided it. [How the agent learns](learning.md) describes the policies.

**Planning.** It runs in a low-priority thread, so a long search never freezes a frame. As the world moves on meanwhile, the
finished plan is checked against the live game before use.

| Question | Method |
| --- | --- |
| Which steps does a project need? | hierarchical task network (`IndustryDomain`) |
| How do items get there? | `RouteField`: one Dijkstra search backwards from the destination gives the best belt from every tile, with junctions through other belts and bridges over obstacles |
| Where do the drills go? | `MiningPlanner`: the best starting points of a trunk belt, with drills added greedily, richest first |
| Where does a factory go? | `FactoryPlanner`: sites ranked by distance to the ores; the best ones are designed completely, with one mine per input, the way out and the power |
| Where does power come from? | `PowerPlanner`: generators fed directly by drills on a fuel field, and a best-first search for the chain of nodes |

**Execution by reconciliation.** `ConstructTask` follows no script. It compares the blueprint with what stands and orders
what is missing, a few pieces at a time and within reach. Lost orders, destroyed pieces and interruptions therefore need no
special handling.

**Measurement.** A new line counts only after its own last belt has delivered the expected flow; what arrives by other ways
is not credited to it. Later the `Ledger` keeps measuring every installation. One that yields less than it did is examined:
a machine can lack input or power, or be blocked, and each has its own remedy.

## Memory

One JSON file per world, experiment and policy keeps the installations, their measured rates and unfinished drafts. On
loading, each entry is compared with the world: what no longer stands is repaired or forgotten. Matches of training and
evaluation share nothing. A damaged file is reported and ignored.

## Safety

- The kernel stops by itself after three consecutive internal errors, or when no core is left, and releases the unit. An
  error in the planners costs the project, not the match.
- Pausing or stopping withdraws the plans the agent queued, stops mining and ends movement. The human's own plans stay.
- A movement key pauses the agent at once. When the human holds construction back with the game's own key, the agent
  pauses.
- An evaluation ends when the rules, the difficulty or the fog change, or when its log can no longer be written.
- The agent dismantles only what it built, or belts and drills that already led nowhere when it came. What the player
  lays during the match is left alone, even when it is unfinished.
- Every choice, order, refusal, failure and plan goes to an event log, one JSON object per line.

## Where the next modules fit

Defence, units, exploration and the campaign are future `AgentModule`s: they propose projects, which compete with those of
industry before the same commander.
