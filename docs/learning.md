# How the agent learns

The agent chooses its next project with a *policy*. There are two: one written by hand and one that is trained by playing
in the real game. Both choose among the same projects, with the same information; planning, building and measuring are the
same code. This page fixes how the second is trained and how the two are compared. It was committed before the final
test was run, and the numbers in it are not changed afterwards: a change makes a new version and a new test.

## What is learned

Several times a minute the specialists propose projects: mine lead here, make graphite there, repair this line, gather
copper by hand, wait. Each one is described by 29 numbers between 0 and 1 ([`Features`](../core/src/main/java/mark/core/strategy/Features.java)):
10 say what type of project it is and 19 describe its circumstances, such as how scarce the product is, what the project
costs, how long until it pays for itself, how many other projects wait for the product, and how often it failed.

No number tells which map is being played, where anything is, or which seed produced it.

The score of a project is the weighted sum of its numbers, and the best score wins. **The weights are what is learned**,
together with one more number, the most drills a mine may have. A policy is a small JSON file with its weights, the
version of the features, where it came from and a digest that detects changes. During a match it never changes.

## How it is trained

The *cross-entropy method* needs only the final result of whole matches:

1. Start from weights drawn around zero, which prefer nothing in particular.
2. Let every policy of the generation play the same scenarios, one of each family.
3. Move the distribution of the weights 70 % of the way towards the best policies.
4. Every few generations, let the centre of the distribution play the validation scenarios. The policy that does best
   there is the result.

The control method, *random search*, plays the same number of matches with policies drawn from the first distribution, and
validates the best of them at the same moments. If training did not beat it, the method would have learned nothing.

Matches run in the real game without a window, 30 minutes of game time each, under the game's normal prices and times.
There are no waves in these matches, for there is no defence yet. Nobody changes the code between matches.

The same policy on the same scenario always gives the same result, whatever the process played before. A match that ends
in any other way than success or failure is played once more, and if that does not help, its scenario counts for nobody
in the generation; a policy that could not be validated on every scenario is not chosen.

| Setting | Value |
| --- | --- |
| Policies per generation, and best ones kept | 32, 8 |
| Generations | 20 |
| Scenarios per generation | 9, new ones each time |
| Training matches per method | 5760 |
| Validation | 27 scenarios, every 2 generations |

## The scenarios

Nine families of generated maps, each with a difficulty of its own: resources near, far or scarce, obstacles, narrow
passages, regions apart, fields that hinder each other, high demand for energy, and an industry that was damaged before
the match. A seed fixes everything about a map. The seed also decides what the map may be used for, and the code refuses
any other use:

| Seeds | Use |
| --- | --- |
| 1–999 | writing and debugging |
| 1000–19,999 | training |
| 20,000–89,999 | validation |
| 90,000 and above | the final test |

A test set is a file with the seeds and a digest of every map. It is created and committed before the test.

## The reward

The *industrial index* of one minute goes from 0 to 100 and adds up what the core received:

`index = 100 · Σ weight · (1 − e^(−rate / reference)) / Σ weight`

| Product | Weight | Reference rate, items per second |
| --- | --- | --- |
| copper | 1 | 3 |
| lead | 1 | 2 |
| titanium | 1 | 1 |
| graphite | 3 | 0.75 |
| silicon | 4 | 1 |

The index of a match is the average over all its minutes, so building early counts. The reward subtracts up to 5 points
each for machines that stand still, for value that is demolished or lost, and for orders that the game refuses.

- Rates come from the statistics the game keeps of deliveries by buildings, read by an auditor the agent has no access to.
  What the agent believes is recorded next to it, for comparison only.
- Each product saturates, so no flood of a single one replaces a balanced industry.
- What arrives at a full core counts although the game destroys it: the index measures what an industry can deliver, and
  there is nothing yet to spend it on. The game counts these deliveries too.
- Mining by hand and refunds do not count.
- When a map already has machines, the same map is also played with nobody touching it, and what it yields is subtracted.
- A match is a *success* when the core received at least 0.5 copper, 0.25 lead, 0.1 graphite and 0.1 silicon per second
  in each of its last two periods of five minutes, beyond what the map yields by itself. *Failure*,
  *inconclusive* (a crash, or a computer too slow), *incompatible* (a needed block is missing) and *impossible* (a needed
  ore cannot be reached) are told apart without asking the agent.

## The comparison

- **Primary measure:** mean industrial index over the test scenarios.
- **Competitors:** the policy written by hand (the reference), the untrained policy with all weights at zero, the best of
  random search and the best of training. All are frozen files, chosen on the validation scenarios.
- **Test set:** four new scenarios of each family, 36 in total. Every policy plays each one once.
- **Uncertainty:** 95 % interval of the mean difference, from 10,000 bootstrap samples of the scenarios.
- **Goal:** the trained policy is at least 10 % above the one written by hand, with an interval above zero.
- **Regressions:** no more refused orders than 1 %, no fewer successes, and no family in which the mean falls by more than
  10 %.

If the goal is missed the result is published as it is, and any new attempt gets new test scenarios. That happened: the
[second attempt](../experiments/phase-1/README.md#second-attempt) had new maps for training, validation and test. The
results of both are in [experiments](experiments.md).

## Doing it yourself

```sh
scripts/train.sh runs/cem                      # hours; run it again to continue after an interruption
scripts/train.sh runs/random method=random
scripts/evaluate.sh runs/test experiments/phase-1/test.json manual blank \
    runs/random/policies/best.json runs/cem/policies/best.json
```
