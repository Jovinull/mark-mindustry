# The contract between agent and game

Version **2.0** (`Observation.CONTRACT_VERSION`). It is written to every event log. Adding a field or an action raises the
minor number; changing or removing one raises the major number.

## Observation

An immutable snapshot, in tiles and items per second where it applies. Snapshots share whatever did not change between
them, so the cost of one follows what happened since the last and not the size of the base.

| Field | Contents |
| --- | --- |
| `tick`, `paused` | game time, 60 ticks per second |
| `sector` | campaign or not, planet, sector or map name |
| `waves` | whether they are on, number, countdown, enemies alive |
| `rules` | fog, price multiplier, and any rule that favours the player |
| `items`, `blocks` | what exists; for items: hardness and whether one ever reached a core; for blocks: price, building time, size, role, drill speed, what a transport block carries, reach and links, recipe, unlocked or not, research still to pay |
| `terrain` | per tile: known, floor allows building, free, empty, ore, ore minable by hand |
| `cores`, `stock`, `capacity` | own cores and their contents |
| `delivered` | items that buildings have brought to the cores since the match began, from the game's statistics |
| `buildings` | own and derelict ones, and those of others that are in sight |
| `units` | own units, and those of others that are in sight |
| `power` | own networks: production, need, satisfaction, stored |
| `player` | the unit: position, reach, what it is mining and carrying, plans still queued |

A *recipe* gives what a machine consumes, burns, makes and needs in power at full speed. For own buildings the snapshot
adds what their owner can see by clicking on them: working, starved (and of which item), unpowered or blocked, the rate
the game displays, links and power network.

Block roles are `CONVEYOR`, `JUNCTION`, `BRIDGE`, `DRILL`, `FACTORY`, `GENERATOR`, `NODE` and `OTHER`. The agent builds
nothing of the last role.

Not included: hidden terrain, enemies in the fog, the contents of enemy cores, future waves, and the measurements by which
the laboratory judges the agent.

## Actions

| Action | In the game |
| --- | --- |
| `MoveTo`, `Halt` | the player's unit flies or walks at its normal speed |
| `Place`, `Remove` | an entry in the player's build queue; a bridge may name the bridge it leads to |
| `Link` | connects a bridge or power node to another building, as by clicking on both |
| `Configure` | changes a building, as in its menu |
| `Mine`, `StopMining` | hand mining |
| `Deposit` | hands what the unit carries to a core within reach |
| `CancelPlan`, `CancelAllPlans` | removes the agent's own entries from the queue |
| `Research` | spends core items in the technology tree |

`GamePort.execute` answers at once with *accepted* or with a reason:
`NO_UNIT`, `UNKNOWN_CONTENT`, `OUT_OF_BOUNDS`, `LOCKED_TECHNOLOGY`, `BANNED_BLOCK`, `INVALID_POSITION`, `HIDDEN_BY_FOG`,
`DUPLICATE`, `OUT_OF_RANGE`, `NOT_MINABLE`, `CARRYING_SOMETHING_ELSE`, `NOTHING_THERE`, `DESTINATION_FULL`, `NOT_OWNED`,
`NOT_CONFIGURABLE`, `INSUFFICIENT_ITEMS`, `NOT_RESEARCHABLE`, `UNSUPPORTED` or `NOT_IN_CONTROL`.

*Accepted* means that the game took the order, not that it was carried out. Construction costs items and time and may
still fail, which is why the agent checks the world and not its orders.
