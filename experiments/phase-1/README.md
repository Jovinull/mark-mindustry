# Experiment definitions, phase 1

Committed before training began. How they are used is in [how the agent learns](../../docs/learning.md).

| File | Contents |
| --- | --- |
| `validation.json` | 27 scenarios that select the policy, three of each family |
| `test.json` | 36 scenarios for the final comparison, four of each family, played once after everything else is frozen |

Each scenario carries the SHA-256 of its map. The laboratory draws the map again from its family and seed and refuses to
play it if the digest differs.

Both methods run with the same settings; only the method differs:

```sh
scripts/train.sh runs/cem    method=cem    seed=1 population=32 elites=8 generations=20 minutes=30 validateEach=2 validation=3
scripts/train.sh runs/random method=random seed=1 population=32 elites=8 generations=20 minutes=30 validateEach=2 validation=3
```
