# Experiment definitions, phase 1

The scenarios were committed before training began, and the policies before the test. How they are used is in [how the
agent learns](../../docs/learning.md).

| File | Contents |
| --- | --- |
| `validation.json`, `validation-2.json` | 27 and 54 scenarios that select the policy, three and six of each family |
| `test.json`, `test-2.json` | 36 and 72 scenarios for the final comparisons, four and eight of each family, each played once after everything else is frozen |
| `policies/` | what training produced, chosen on the validation scenarios and frozen before the test: `initial.json` (all weights zero), `random.json` (best of random search), `cem.json` (best of the cross-entropy method) and `cem-2.json` (best of the second attempt, the one that comes with the mod) |

Each scenario carries the SHA-256 of its map. The laboratory draws the map again from its family and seed and refuses to
play it if the digest differs.

Both methods run with the same settings; only the method differs:

```sh
scripts/train.sh runs/cem    method=cem    seed=1 population=32 elites=8 generations=20 minutes=30 validateEach=2 validation=3
scripts/train.sh runs/random method=random seed=1 population=32 elites=8 generations=20 minutes=30 validateEach=2 validation=3
```

## Second attempt

The first test missed the goal: 4.9 % above the manual policy instead of 10 %, and no better than random search. That
result stands. Its maps can no longer judge anything, for they have been looked at.

The training records show why it stopped improving. From about the eighth generation on, half or more of the difference
between the policies of most generations was the noise of judging each on nine maps. The second attempt gives every
policy more maps and searches around the best one again. The agent, the features, the reward, the measure, the goal and
the rules of the comparison stay the same. This text was committed before the attempt began; the sentence about the
noise was made more exact afterwards.

| | First attempt | Second attempt |
| --- | --- | --- |
| Start | all weights zero, spread 1 | cross-entropy: `policies/cem.json`, spread 0.5; random search: as before |
| Scenarios per generation | 9 | 18, none of them used before |
| Generations | 20, validated every second one | 7, validated every time |
| Training matches per method | 5760 | 4032 more |
| Validation | 27 scenarios | 54, `validation-2.json`, which contains the first 27 |
| Test | `test.json`, 36 scenarios | `test-2.json`, 72 new scenarios |

Random search goes on drawing from its first distribution, and its best policy of both attempts, by the 54 validation
scenarios, goes to the test. The cross-entropy method is treated the same way, so it may keep the policy it started
from. There is no third attempt in this phase. Whatever the second test says is reported next to the first.

```sh
scripts/train.sh runs/cem-2    method=cem    seed=2 start=experiments/phase-1/policies/cem.json spread=0.5 \
    batches=2 generations=7 validateEach=1 validation=6 firstMap=2000
scripts/train.sh runs/random-2 method=random seed=2 batches=2 generations=7 validateEach=1 validation=6 firstMap=2000
```

### What goes to the second test

Mean reward on the 54 validation scenarios, commit `f3f8729`:

| Method | First attempt | Second attempt | Goes to the test |
| --- | --- | --- | --- |
| Cross-entropy | 52.2, `policies/cem.json` | **52.9**, `policies/cem-2.json` | the second |
| Random search | **51.2**, `policies/random.json` | 44.4 | the first |

The manual policy has 48.7. The verdict compares `cem-2.json` with it, by the same rules as the first test. The policy
before training and `cem.json` play too, only to describe what the training and the second attempt changed.

```sh
scripts/evaluate.sh runs/test-2 experiments/phase-1/test-2.json manual experiments/phase-1/policies/{initial,random,cem,cem-2}.json
```

## Maps of the game

The generated scenarios of the test are new, but they come from the same generator as those of the training. As a
further check, the policies also play the maps that ship with the game, which people drew. `game-maps.txt` holds every
one of them that has no enemy buildings and has copper, lead, sand and coal within reach, a rule that looks at no result
of a policy in this match. Waves are off, as in all scenarios of this phase. This check decides nothing: it is reported
whatever it says.

```sh
scripts/lab.sh episode runs/game manual 30 $(sed 's/^/map:/' experiments/phase-1/game-maps.txt)
```
