# M.A.R.K.

**Mindustry Autonomous Reasoning Kernel**: an autonomous agent that plays [Mindustry](https://github.com/Anuken/Mindustry)
by its normal rules, on your own computer, with no cloud service involved.

*[Resumo em português](#em-português)*

The long-term goal is an agent that conquers the Serpulo and Erekir campaigns by itself. This repository is at
**phase 0**: a solid base and one complete skill.

## What it does today

Given a match it has never seen, the agent

1. reads the terrain, the core and the technology available to the player;
2. chooses the ore that is most useful right now;
3. designs a line of drills and conveyors to the core, around the obstacles it finds;
4. mines by hand, and researches blocks in the campaign, when something is missing;
5. builds the line with the player's own unit, paying the normal price in the normal time;
6. measures what really arrives at the core, and
7. replans when something goes wrong: a blocked tile, a destroyed conveyor, a stolen stock, the death of its unit.

It does not fight, manage power, produce units or choose sectors yet. See the [roadmap](docs/roadmap.md).

**There is no machine learning here.** The agent uses utility scores to choose goals, a hierarchical task network (HTN) to
break them down, Dijkstra's algorithm for routes, and a greedy search to place drills. Results and their limits are in
[experiments](docs/experiments.md).

## Playing with it

You need Java 17 or newer to play and Java 25 to build. The only supported game version is **v8, build 160.9**, on
desktop.

```sh
git clone https://github.com/Jovinull/mark-mindustry
cd mark-mindustry
./gradlew :mod:runGame
```

This downloads the pinned game, checks its SHA-256 and opens it with the mod installed, in the `.game` folder. Your own
saves are not touched. To use the mod in your own copy of the game instead, run `./gradlew :mod:jar` and copy
`mod/build/libs/mark-mindustry.jar` to the game's `mods` folder.

| Key | Action |
| --- | --- |
| <kbd>F6</kbd> | start, pause or resume the agent |
| <kbd>F7</kbd> | stop it at once |
| movement keys | take the unit back; the agent pauses |

The keys can be changed in the game's own settings. A small panel in the corner shows what the agent is doing.

## Fair play

- The agent sees what the player can see. Terrain and enemies hidden by the fog of war are hidden from it too.
- It acts through the same routines as a player: build queue, hand mining, technology tree. It never creates resources,
  skips costs, or uses administrator commands.
- *Evaluation mode* refuses matches whose rules favour the player, and ends if they change along the way.
- It only plays local matches. It refuses to start in multiplayer.

## Documentation

- [Architecture](docs/architecture.md) and [the contract between agent and game](docs/contract.md)
- [Building, testing and running experiments](docs/development.md)
- [Experiments and results](docs/experiments.md)
- [Decisions](docs/adr/README.md)
- [Dependencies and licences](docs/dependencies.md)
- [Roadmap](docs/roadmap.md)

## Em português

O M.A.R.K. é um agente autônomo que joga Mindustry pelas regras normais, no seu computador e sem depender de nuvem. Na
fase atual ele domina uma habilidade completa: observa o mapa, escolhe um minério, projeta e constrói uma linha de
extração até o núcleo, confere se os recursos chegam de verdade e replaneja quando algo dá errado. Na campanha, também
minera à mão e pesquisa as tecnologias que faltam.

Não há aprendizado de máquina: as decisões vêm de planejamento clássico, documentado neste repositório. Para jogar, rode
`./gradlew :mod:runGame` e aperte <kbd>F6</kbd> dentro de uma partida. <kbd>F7</kbd> interrompe o agente, e mover a
unidade devolve o controle a você.

## Licence

[GPL-3.0](LICENSE), the same as the game. M.A.R.K. is an independent project, not affiliated with Anuken or Mindustry.
