# Building, testing and running experiments

Requirements: Java 25, Git and an internet connection for the first build. Gradle comes with the repository. Developed on
Fedora Linux; Windows and macOS have not been tried.

## Build and test

```sh
./gradlew build                 # compiles, runs every test, produces mod/build/libs/mark-mindustry.jar
./gradlew :core:test            # the agent alone, seconds
./gradlew :lab:test             # inside the real game, without a window
```

The first build downloads three official game files, about 120 MB, and checks them.

- **`core` tests** cover planners, tasks, memory and the kernel. Property tests design lines on hundreds of random maps
  and follow every item with an independent simulation.
- **`lab` tests** play the real game. They judge the agent by the game's own statistics of items received, never by what
  the agent believes. They cover autonomy, the rules of the game, recovery from accidents, evaluation mode and fog.

- **`check`** is a second mod, never released, for what only the visual game can show. `./gradlew :check:checkControls`
  opens the game for a minute and presses the real keys: pause, stop, movement, stop while the unit is dead, and the
  game's own key that holds construction back. It needs a screen, so CI does not run it.

## The visual game

```sh
./gradlew :mod:runGame                                                        # normal game with the mod
./gradlew :mod:runGame -Pplay=sector:groundZero -Pmode=EVALUATION -Pgoals=1   # plays by itself and exits
./gradlew :mod:runGame -Pplay=map:serpulo/frozenForest -Pgoals=2
```

| Property | Meaning |
| --- | --- |
| `play` | `sector:<name>` for the campaign, `map:serpulo/<name>` for a single match |
| `mode` | `DEVELOPMENT` (default), `TRAINING` or `EVALUATION` |
| `goals` | exit after this many goals; 0 plays until the time is up |
| `timeout` | seconds before giving up, 600 by default |
| `agent` | `false` plays without the agent, to compare performance |
| `uncapped` | `true` removes the frame limit |
| `data` | data directory of the game, `.game` by default |

An unattended run leaves a screenshot of each step and `result.json` in `<data>/mark/unattended`. The event log is in
`<data>/mark/logs` and the memory in `<data>/mark/memory`. Start from a new `data` directory for a new campaign.

## The laboratory

```sh
./gradlew :lab:installDist
lab=lab/build/install/lab/bin/lab
$lab batch runs/batch 1 200        # one match on each of 200 generated maps
$lab batch runs/two 1 60 2         # two resources in each match
$lab chaos runs/chaos 1 150        # with accidents during construction
$lab maps  runs/maps serpulo/groundZero serpulo/frozenForest
$lab bench runs/bench              # speed of the simulation; run it alone
```

Each match adds a line to `results*.jsonl` and leaves its event log in `logs/`. Seeds can be divided among processes. Equal
seeds give equal results on the same version, except on maps with fog.

A match succeeds when the agent finishes its goals *and* the game's statistics, read for 20 more seconds with the agent
paused, show items arriving.

## Rules for changes

- Anything the agent may know goes through `ObservationBuilder`; anything it may do, through `MindustryPort`.
- `core` never imports the game.
- A change in behaviour comes with a test in `lab` that checks the game, and not only the agent.
- Compiler warnings are errors.
