# M.A.R.K.

**Mindustry Autonomous Reasoning Kernel**: an autonomous agent that plays [Mindustry](https://github.com/Anuken/Mindustry)
by its normal rules, on your own computer, with no cloud service involved.

*[Resumo em português](#em-português)*

The long-term goal is an agent that conquers the Serpulo and Erekir campaigns by itself. This repository is at
**phase 1**: it runs an industry by itself, and what to build next is decided by a policy learned from matches in the real
game.

## What it does today

Given a match on Serpulo that it has never seen, the agent

1. reads the terrain, the core and the technology available to the player;
2. proposes projects: mines, graphite presses, silicon smelters and other simple factories, generators and power nodes,
   better drills, extensions, repairs, clearing of ruins;
3. chooses among them with a policy, and changes its mind when the situation does;
4. designs the project around what stands there, with junctions and bridges where belts have to cross;
5. builds it with the player's own unit, paying the normal price in the normal time, and mines by hand or researches in
   the campaign when something is missing;
6. measures what really arrives at the core, for as long as the match lasts, and
7. acts on what it measures: a machine that lacks input is fed, one that lacks power gets a generator, a broken line is
   repaired.

It does not defend itself, fight, produce units or choose sectors yet. See the [roadmap](docs/roadmap.md).

## What is learned, and what is not

A policy gives a score to every project from 29 general features, such as how scarce the product is, what it costs and
how long it takes. **Its weights are learned** by the cross-entropy method from thousands of matches of half an hour, on
generated maps that change every generation. Policies are chosen on a second set of maps and judged once on a third.
[How the agent learns](docs/learning.md) explains the method.

Training more than doubles the result of the policy it starts from and brings it to the level of one written by hand, but
not the 10 % above it that was the goal. [Experiments](docs/experiments.md) has the numbers.

How to build is not learned. A hierarchical task network breaks projects down, Dijkstra's algorithm finds routes, and
searches place drills, factories and power nodes. The learned policy runs in microseconds, with no network and no graphics
card.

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
- [How the agent learns](docs/learning.md)
- [Experiments and results](docs/experiments.md)
- [Decisions](docs/adr/README.md)
- [Dependencies and licences](docs/dependencies.md)
- [Roadmap](docs/roadmap.md)

## Em português

O M.A.R.K. é um agente autônomo que joga Mindustry pelas regras normais, no seu computador e sem depender de nuvem. Na
fase atual ele administra uma indústria em Serpulo: abre minas, fabrica grafite e silício, gera energia, troca brocas,
conserta o que quebra e mede o que de fato chega ao núcleo. Na campanha, também minera à mão e pesquisa as tecnologias que
faltam. Ainda não se defende nem combate.

A escolha do próximo projeto é feita por uma política cujos pesos foram aprendidos em milhares de partidas no motor real
do jogo. Como construir continua sendo planejamento clássico. O [método](docs/learning.md) e os
[resultados](docs/experiments.md) estão documentados em inglês. Para jogar, rode `./gradlew :mod:runGame` e aperte
<kbd>F6</kbd> dentro de uma partida. <kbd>F7</kbd> interrompe o agente, e mover a unidade devolve o controle a você.

## Licence

[GPL-3.0](LICENSE), the same as the game. M.A.R.K. is an independent project, not affiliated with Anuken or Mindustry.
