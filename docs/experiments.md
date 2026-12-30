# Experiments, phase 0

December 2026, Mindustry v8 build 160.9, on a laptop (Intel i5-1335U, Iris Xe, 16 GB, Fedora). The commands are in
[development](development.md). Everything is judged by the game's own statistics of items received at the core.

## Kinds of match

| Kind | Rules | Used for |
| --- | --- | --- |
| Development | any; deviations are logged | writing and debugging |
| Laboratory | the game's normal prices and times, without enemies on generated maps, faster than real time | the batches below |
| Evaluation | normal rules, checked before and during the match | the two demonstrations below |

There is no training, because nothing is learned.

## Evaluation in the visual game

| Match | Goals | Result | Duration | Measured against expected flow |
| --- | --- | --- | --- | --- |
| Campaign, Ground Zero, new save | copper | success | 50 s | 2.24 of 2.22 per second |
| The same campaign after restarting the game | lead | success | 44 s | 1.99 of 2.03 per second |
| `frozenForest` | lead, copper | success | 84 s | 2.00 of 1.94, and 2.20 of 2.12 |

In the campaign the agent starts with an empty technology tree. It mines copper by hand, researches the conveyor and the
mechanical drill, builds, and verifies. The second match opens the same save in a new process.

## Laboratory batches

| Batch | Matches | Success | Orders | Refused | Replans |
| --- | --- | --- | --- | --- | --- |
| One resource, generated maps, seeds 1–200 | 200 | 200 | 7921 | 0 | 0 |
| Two resources, seeds 1–60 | 60 | 60 | 4761 | 0 | 0 |
| With accidents, seeds 1–150 | 150 | 148 | 7051 | 0 | 124 |
| Every map that comes with the game | 114 | 73 | 6402 | 0 | 16 |

- **Accidents** are 596 interventions during construction: 52 rocks placed on the route, 135 pieces destroyed, 204 deaths of
  the unit, 205 thefts from the core. In the two failures (seeds 70 and 134) the stock was gone and the only ore was out of
  reach for hand mining. The agent does not dismantle its own pieces to recover their price.
- **Accuracy.** The flow that the agent believes in differs from the real one by 3.5 % on average and 12.5 % at most in the
  first batch.
- Repeating the first three batches gave the same number of orders in every one.

### The maps where nothing was achieved

The log of each match says why.

| Maps | Reason |
| --- | --- |
| 20 | no known ore that an available drill can extract: all 17 maps of Erekir, whose blocks are different, and three more |
| 15 | nothing needed: these sectors start with a full stock |
| 4 | enemies kept destroying the line, and it was given up |
| 2 | enemies destroyed the core |

By group: 30 of the 32 maps of Serpulo, 25 of its 46 numbered sectors, 18 of 19 default maps, none of the 17 of Erekir.

## Performance

The computer was shared with other work during these measurements, so they are noisy and rather pessimistic.

| Measure | Result |
| --- | --- |
| Visual game at its normal limit of 60 frames per second | 59 with the agent |
| Without a limit | not conclusive, see below |
| Observing, six times per second | median 0.16–0.21 ms, p95 at most 0.49 ms |
| Deciding | median 0.10–0.12 ms, p95 at most 0.50 ms; one decision per match takes 20–36 ms |
| Designing a line, in another thread | 74–234 ms in the visual game, once per line; about 10 ms in the warm laboratory |
| Memory of the whole game | 490–545 MB with the agent, 470–545 MB without it |
| Laboratory | 739 times real speed without the agent, 322 with it |

Without a limit of frames, twelve pairs of equal runs were compared. In `groundZero`, where the agent builds a line, five of
six pairs had fewer frames with it (median −17 %, from −35 % to +31 %). In `default/domain`, where it observes and decides
but finds nothing to build, three pairs went each way (median −2 %, from −27 % to +30 %). Runs without the agent already
differ from each other by as much, so its effect on frames is not established. What is measured directly is its own time:
0.5–0.8 ms per decision on average, six times per second, less than 0.5 % of the time.

Observation rebuilds its list of buildings every time. In the largest enemy bases, of 15 to 20 thousand buildings, that
takes up to 8 ms at the median and 23 ms at p95, which is too much for a real game. It has to become incremental before the agent plays such sectors.

## What these numbers do not show

- Generated maps are simple. They measure whether plans are right, not whether the agent can survive.
- One sector of the campaign, at its beginning, says nothing about conquering it.
- How far the greedy placement of drills is from the best one has not been measured.
- Matches with fog are not repeatable, because the game uncovers it in real time.
