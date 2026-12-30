# Dependencies and licences

| Component | Version | Licence | Use | In the released jar |
| --- | --- | --- | --- | --- |
| [Mindustry](https://github.com/Anuken/Mindustry) | v160.9 | GPL-3.0 | compiled against, run in the laboratory | no |
| [Arc](https://github.com/Anuken/Arc) | the one inside Mindustry v160.9 | Apache-2.0 | through Mindustry | no |
| [JUnit](https://junit.org) | 5.13.4 | EPL-2.0 | tests | no |
| [Gradle](https://gradle.org) | 9.9.4 (wrapper) | Apache-2.0 | build | no |

The game binaries come from its official GitHub release. Their SHA-256 values are in `gradle/game.sha256`, and the build
fails if one differs. The jar of M.A.R.K. contains only code from this repository.

M.A.R.K. calls the game's classes directly and is therefore published under the same licence, GPL-3.0.

## Projects studied

These were read while designing M.A.R.K. **No code was taken from any of them.**

| Project | Licence | Note |
| --- | --- | --- |
| [MindustryJavaModTemplate](https://github.com/Anuken/MindustryJavaModTemplate) | none stated | how a Java mod is packaged |
| [mindustry_ai](https://github.com/Lambda14/mindustry_ai) | MIT | agent as an external process over HTTP; does not compile against 160.9 |
| [Mindustry-Autobuild](https://github.com/Parallelopiped/Mindustry-Autobuild) | CC-BY-NC-SA-4.0 | snapshot, plan and commit in separate steps; its licence does not allow reuse here |
| [mindybot](https://github.com/ob1-s/mindybot) | none | language model driving the game through a server; no licence, so no reuse |

## Changing the game version

1. Change `mindustryVersion` in `gradle.properties` and the checksums in `gradle/game.sha256`.
2. Run `./gradlew build`. The integration tests run on the real game and show what changed.
3. Repeat the experiments and update their page.
