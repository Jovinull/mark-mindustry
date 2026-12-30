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
  the agent believes. They cover autonomy, the rules of the game, recovery from accidents, evaluation mode, fog, scoring, and training
  with its resumption.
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
| `play` | `sector:<name>` for the campaign, `map:serpulo/<name>` for a single match, `file:<path>` for a map file |
| `mode` | `DEVELOPMENT` (default), `TRAINING` or `EVALUATION` |
| `policy` | policy file to play with, or `manual`, instead of the one that comes with the mod |
| `goals` | exit after this many goals; 0 plays until the time is up |
| `timeout` | seconds before giving up, 600 by default |
| `agent` | `false` plays without the agent, to compare performance |
| `uncapped` | `true` removes the frame limit |
| `data` | data directory of the game, `.game` by default |

An unattended run leaves a screenshot of each step and `result.json` in `<data>/mark/unattended`. The event log is in
`<data>/mark/logs` and the memory in `<data>/mark/memory`. Start from a new `data` directory for a new campaign.

## Training and comparing policies

```sh
scripts/train.sh runs/cem generations=20 workers=4
scripts/evaluate.sh runs/compare experiments/phase-1/validation.json manual runs/cem/policies/best.json
./gradlew :mod:runGame -Ppolicy=runs/cem/policies/best.json     # play with it
```

Each script builds the laboratory, puts a copy of it aside and runs that, so that editing the code does not disturb a
training that takes hours. `train.sh` with the same output continues where an interrupted run stopped; it refuses to do so
with other settings or another version of the code. What the methods do is in [how the agent learns](learning.md).

| Setting of `train.sh` | Default | |
| --- | --- | --- |
| `method` | `cem` | or `random`, the control |
| `seed` | 1 | of the random numbers |
| `start`, `spread` | blank, 1 | centre of the first generation, which may be a policy file, and standard deviation around it |
| `firstMap` | 1000 | seed of the first training scenario; a second run should begin after the last one of the first |
| `population`, `elites` | 32, 8 | policies per generation, and how many the next one learns from |
| `generations` | 20 | |
| `batches` | 1 | scenarios of each family per generation |
| `minutes` | 30 | game time of a match |
| `validateEach`, `validation` | 2, 3 | generations between validations, and scenarios of each family in one |
| `workers`, `heap` | 4, 900 | processes, and megabytes for each; 8 were not faster than 4 on a laptop |
| `hours` | 12 | stops after the generation in which this time is up |

The output holds `settings.json`, the state after every generation, `curve.jsonl` with one line per generation,
`episodes.jsonl` with one line per match, and `policies/` with the first, the validated and the best policy.

## The laboratory

```sh
scripts/lab.sh episode runs/one manual 30 near-1 damaged-2   # industrial matches with their event logs
scripts/lab.sh episode runs/two manual 30 map:default/fork   # the same on a map of the game, without its waves
scripts/lab.sh manifest set.json validation 20000 3          # fixes a set of scenarios, three of each family
scripts/lab.sh export  runs/maps near-1                      # a scenario as a map file: -Pplay=file:<path>
scripts/lab.sh batch   runs/batch 1 200                      # one mining line on each of 200 generated maps
scripts/lab.sh batch   runs/two 1 60 2                       # two resources in each match
scripts/lab.sh chaos   runs/chaos 1 150                      # with accidents during construction
scripts/lab.sh maps    runs/maps serpulo/groundZero serpulo/frozenForest
scripts/lab.sh bench   runs/bench                            # speed of the simulation; run it alone
scripts/lab.sh latency runs/latency manual                   # how long the agent holds the game; run it alone
```

A scenario is a family (`near`, `far`, `scarce`, `obstacles`, `narrow`, `regions`, `crossing`, `energy`, `damaged`) and a
seed. Equal seeds give equal results on the same version, whatever the process played before, except on maps with fog and
in `latency`, which plans in another thread.

In the matches of `batch`, `chaos` and `maps` success means that the agent finished its goals *and* the game's statistics,
read for 20 more seconds with the agent paused, show items arriving.

## Rules for changes

- Anything the agent may know goes through `ObservationBuilder`; anything it may do, through `MindustryPort`.
- `core` never imports the game.
- A change in behaviour comes with a test in `lab` that checks the game, and not only the agent.
- Compiler warnings are errors.
