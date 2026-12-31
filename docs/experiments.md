# Experiments, phase 1

December 2026, Mindustry v8 build 160.9, on a laptop (Intel i5-1335U, 12 threads, Iris Xe, 16 GB, Fedora). The commands
are in [development](development.md), the method in [how the agent learns](learning.md), and the frozen scenarios and
policies in [`experiments/phase-1`](../experiments/phase-1/README.md).

## The question

Does a policy that learned from matches run an industry better than the one written by hand, on maps that nobody has
seen?

The measure was fixed before the training: the **industrial index**, from 0 to 100, the mean over a match of 30 minutes
of what reaches the core per second. Graphite and silicon weigh most, and every product saturates. The game's own
statistics provide the numbers, not the agent. The goal was **at least 10 % above the manual policy**, with the 95 %
interval of the paired difference above zero, no more refused orders than 1 %, no fewer successes, and no family of maps
more than 10 % worse.

All policies share the same agent. They only choose among the projects that it proposes.

## The answer

| | First test, 36 maps | Second test, 72 maps | Maps of the game, 29 |
| --- | --- | --- | --- |
| Learned policy against a policy without training | +118 % | +114 % | |
| **Learned policy against the manual one** | **+4.9 %** (0.1 to 4.9 points) | **+2.4 %** (−0.4 to 2.8 points) | **+2.8 %** (−1.0 to 4.5 points) |
| Learned policy against random search | +0.6 % (−2.1 to 3.1 points) | +0.2 % (−1.9 to 2.0 points) | +5.3 % (0.7 to 5.6 points) |

**The goal of 10 % was not reached, in either attempt.** Training works: it doubles the mean index of a policy that
begins with no preference at all, and brings it to the level of the one written by hand. For the policy that comes with
the mod, an advantage over the manual one is not demonstrated, neither on the test maps nor on those of the game. On the
test maps it cannot be told apart from the best of random search either.

## First attempt

5760 training matches for each method, 20 generations.

| Validation, 27 maps | Generation 2 | 4 | 8 | 12 | 16 | 20 |
| --- | --- | --- | --- | --- | --- | --- |
| Cross-entropy, mean reward | 44.0 | 46.6 | 49.7 | 49.5 | 49.6 | **50.5** |
| Random search | 37.1 | 43.9 | 38.4 | 34.6 | 37.2 | **48.2** |

On the same maps the manual policy has 46.3, and the policy that both began with, 22.5.

The test, on 36 maps never used before, played once:

| Policy | Mean index | Matches with all four products sustained | Graphite sustained | Silicon sustained | Refused orders |
| --- | --- | --- | --- | --- | --- |
| Before training | 24.0 | 0 of 36 | 36 | 0 | 0 |
| Manual | 49.8 | 26 | 27 | 35 | 0 |
| Random search | 52.0 | 28 | 36 | 28 | 0 |
| Cross-entropy | 52.3 | 27 | 31 | 34 | 0 |

| Paired difference | Mean | 95 % interval | Relative |
| --- | --- | --- | --- |
| Cross-entropy − before training | +28.3 | 25.2 to 31.4 | +118 % |
| **Cross-entropy − manual** | **+2.5** | **0.1 to 4.9** | **+4.9 %** |
| Cross-entropy − random search | +0.3 | −2.1 to 3.1 | +0.6 % |
| Random search − manual | +2.1 | 0.1 to 4.0 | +4.3 % |

Learning works: the mean index doubles, and the learned policy is better than the untrained one on all 36 maps. It ends
a little above the manual policy, **which misses the goal of 10 %**, and cannot be told apart from random search with
the same number of matches.

## Second attempt

The first test had failed its goal, so a second attempt was laid down, with new maps for everything, before it began:
twice as many maps for each policy, starting from the best policy so far, 4032 more training matches for each method, a
validation set of 54 maps, and a test of 72. The [protocol](../experiments/phase-1/README.md#second-attempt) says what
changed and why, and that there would be no third.

On the new validation maps the policy that the cross-entropy method started from has a reward of 52.2, the manual one
48.7. Seven more generations reached 52.9. Random search, drawn anew, found nothing better than 44.4, below the manual
policy, while its winner of the first attempt has 51.2 on these maps. It seems to depend more on luck. The validation
maps sent the new cross-entropy policy and the old random one to the test, played once:

| Policy | Mean index | All four products sustained | Graphite sustained | Silicon sustained | Refused orders |
| --- | --- | --- | --- | --- | --- |
| Before training | 23.5 | 0 of 72 | 72 | 0 | 0 |
| Manual | 49.1 | 52 | 60 | 64 | 0 |
| Random search | 50.2 | 49 | 72 | 49 | 0 |
| Cross-entropy, first attempt | 51.3 | 53 | 62 | 64 | 0 |
| **Cross-entropy, second attempt** | **50.3** | 53 | 64 | 60 | 0 |

| Paired difference | Mean | 95 % interval | Relative |
| --- | --- | --- | --- |
| **Second attempt − manual** | **+1.2** | **−0.4 to 2.8** | **+2.4 %** |
| Second attempt − before training | +26.8 | 24.3 to 29.1 | +114 % |
| Second attempt − random search | +0.1 | −1.9 to 2.0 | +0.2 % |
| First attempt − manual | +2.3 | 0.9 to 3.7 | +4.7 % |
| First attempt − second attempt | +1.1 | −0.4 to 2.6 | +2.2 % |

The policy chosen by the validation is not measurably better than the manual one, and this test rules out a gain of 10 %
for it. The policy of the first attempt is ahead by about as much as in its own test: over the 108 maps of both, 2.3
points (1.1 to 3.6), or 4.8 %. That sum was made after seeing the results, and the two learned policies cannot be told
apart either. The mod ships the one that the validation chose, because taking the other one now would be choosing by the
test.

Continuing the training did not help. Whether that is the ceiling of a linear policy, a local optimum, or the set of
projects that the planner can offer is not known. In 12 of the 72 maps no policy sustained both graphite and silicon. In
the others the choice of projects decided.

## Maps of the game

The generated maps of the test are new, but come from the same generator as those of the training. The maps that ship
with the game were drawn by people. All 29 that have no enemy buildings and have copper, lead, sand and coal within
reach were played once by each policy, without waves. The list was fixed before.

| Policy | Mean index | All four products sustained | Refused orders | Index against the manual policy |
| --- | --- | --- | --- | --- |
| Manual | 60.5 | 28 of 29 | 0 | |
| Random search | 59.1 | 25 | 0 | −1.4 (−4.4 to 1.5) |
| Cross-entropy, first attempt | 60.5 | 25 | 0 | 0.0 (−3.1 to 3.1) |
| **Cross-entropy, second attempt** | **62.2** | **28** | 0 | **+1.7** (−1.0 to 4.5) |

The economy works on maps of a kind that no policy was trained on. The learned policy that comes with the mod is as
reliable as the manual one here and slightly ahead, but 29 maps can neither confirm nor rule out an advantage of about 5
%. The one of the first attempt shows none, and lets lead fall below the required flow in four maps. The maps are new to
the policies, not to the code, which had been tested on them.

## The same agent on the tasks of phase 0

| Batch | Matches | Success | Phase 0 |
| --- | --- | --- | --- |
| One resource, generated maps | 200 | 200 | 200 |
| Two resources | 60 | 60 | 60 |
| With accidents during construction | 150 | 150 | 148 |
| Every map that comes with the game | 114 | 90 | 73 |

None of 90,355 orders was refused. Of the 24 maps without success, 18 have nothing that the agent can mine (all 17 of
Erekir and one more). The other six are sectors with large enemy bases, which destroyed the core in three and left no
line proven in the rest. The judge is not the same as in phase 0. It asks for more, at least 0.2 items per second and 60
% of the plan, and it waits until every resource has a proven line or the time is up, because the agent now works on
several at once.

## In the visual game

Played by the learned policy in the original game, in evaluation mode, at its normal limit of 60 frames per second.

| Session | Length | Frames per second | Deciding, p95 | What it built |
| --- | --- | --- | --- | --- |
| Damaged base, `damaged-20008` | 13 min | 59.9 | 0.74 ms | lead, copper, titanium, silicon after 1.2 minutes, graphite after 2.1, two metaglass factories, with their power, then better drills and extra supplies |
| Industry, `energy-20007` | 33 min | 59.9 | 0.65 ms | five copper mines, lead, sand and graphite; two changes of priority and one repair. **No silicon**: the only coal within reach feeds the graphite press, as in the laboratory |
| Campaign, Ground Zero, new save | 8 min | 59.9 | 0.81 ms | researches conveyor and drill, copper after 0.8 minutes, lead after 1.3, five more copper mines. The sector allows nothing further |

Once nothing more can be built the agent mines by hand, which in Ground Zero includes scrap that it has no use for.

## Performance

| Measure, six times per second | 500 buildings | 5,000 | 20,000 |
| --- | --- | --- | --- |
| Observing, p95 | 0.16–0.19 ms | 0.28 ms | 0.43 ms |
| Deciding, p95 | 0.35–0.45 ms | 0.29 ms | 0.24 ms |

Designing happens in another thread: p95 of 5–6 ms with 500 buildings. The slowest single decision took 7.8 ms. In phase
0, observing 15 to 20 thousand buildings took 23 ms.

The laboratory runs a developed industry at 737 times real speed with the agent and 1275 times without it, in one
process (medians). A match of 30 minutes takes 4 to 7 seconds when four run at once.

## What these numbers do not show

- **One training from scratch per method.** The intervals describe how results vary between maps, not between trainings.
- **Two looks at one question.** There were two tests, and the interval of the first clears zero by only 0.1 points.
- **The maps are generated**, and simpler than those that people draw.
- **No enemies.** Waves are off, so an economy that cannot survive them looks as good as one that can.
- **A coal field serves one factory.** The agent gives every factory its own mines, so where there is a single field either
  graphite or silicon stays at zero. How many of the failures this causes has not been measured.
- **Ground Zero allows copper and lead only.** Graphite and silicon need a sector that has to be captured first, and
  capturing needs a defence.

## Phase 0

The results of the first phase are in this file at the tag
[`fase-00`](https://github.com/Jovinull/mark-mindustry/blob/fase-00/docs/experiments.md).
