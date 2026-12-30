# The contract between agent and game

Version **1.0** (`Observation.CONTRACT_VERSION`). It is written to every event log. Adding a field or an action raises the
minor number; changing or removing one raises the major number.

## Observation

An immutable snapshot, in tiles and items per second where it applies.

| Field | Contents |
| --- | --- |
| `tick`, `paused` | game time, 60 ticks per second |
| `sector` | campaign or not, planet, sector or map name |
| `waves` | whether they are on, number, countdown, enemies alive |
| `rules` | fog, price multiplier, and any rule that favours the player |
| `items`, `blocks` | what exists; for blocks: price, size, role, drill speed, unlocked or not, research still to pay |
| `terrain` | per tile: known, floor allows building, free, empty, ore, ore minable by hand |
| `cores`, `stock`, `capacity` | own cores and their contents |
| `buildings` | own and derelict ones, and those of others that are in sight |
| `units` | own units, and those of others that are in sight |
| `power` | own networks: production, need, satisfaction, stored |
| `player` | the unit: position, reach, what it is mining, plans still queued |

Not included: hidden terrain, enemies in the fog, the contents of enemy cores, and future waves.

## Actions

| Action | In the game |
| --- | --- |
| `MoveTo`, `Halt` | the player's unit flies or walks at its normal speed |
| `Place`, `Remove` | an entry in the player's build queue |
| `Configure` | changes a building, as in its menu |
| `Mine`, `StopMining` | hand mining |
| `CancelPlan`, `CancelAllPlans` | removes the agent's own entries from the queue |
| `Research` | spends core items in the technology tree |

`GamePort.execute` answers at once with *accepted* or with a reason:
`NO_UNIT`, `UNKNOWN_CONTENT`, `OUT_OF_BOUNDS`, `LOCKED_TECHNOLOGY`, `BANNED_BLOCK`, `INVALID_POSITION`, `HIDDEN_BY_FOG`,
`DUPLICATE`, `OUT_OF_RANGE`, `NOT_MINABLE`, `CARRYING_SOMETHING_ELSE`, `NOTHING_THERE`, `NOT_OWNED`, `NOT_CONFIGURABLE`, `INSUFFICIENT_ITEMS`,
`NOT_RESEARCHABLE`, `UNSUPPORTED` or `NOT_IN_CONTROL`.

*Accepted* means that the game took the order, not that it was carried out. Construction costs items and time and may
still fail, which is why the agent checks the world and not its orders.
