# Roadmap

Each phase ends with measured results, and the next one starts only after they are reviewed.

| Phase | Goal | Done when |
| --- | --- | --- |
| 0. Foundation (done) | Safe integration and one autonomous skill: a working resource line | Real flow to the core on unseen maps and in the campaign's first sector |
| 1. Economy (done, under review) | Several resources, simple factories (graphite, silicon), power, repairs, and a learned policy that chooses what comes next | A growing economy for 30 minutes without help on several maps, and a trained policy compared with a manual one on maps never played |
| 2. Survival | Turrets with ammunition, repair, reaction to waves | Holds a sector against its waves until capture |
| 3. Campaign | Research order, launch pads, choice of sectors | Captures the first sectors of Serpulo without help |
| 4. Combat | Unit factories, escorts, attacks on bases | Wins attack maps |
| 5. Serpulo and Erekir | Both campaigns, including Erekir's different economy | Complete campaigns |

Techniques are chosen by need. The choice of projects is learned with the cross-entropy method since phase 1. Simulation is
a candidate for judging defences, and reinforcement learning for controlling units in combat, where good behaviour is hard
to write by hand. Neither is in use yet, and neither will be described as in use before it is.
