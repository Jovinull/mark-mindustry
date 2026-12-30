package mark.lab;

import mindustry.Vars;

/** A reproducible starting point: everything about it follows from its fields. */
public interface Scenario {
    String name();

    long seed();

    /** Loads the world and starts the match. The game was just reset. */
    void start(LabGame game);

    /** Whether the scenario departs from how the game is normally played, and how; null when it does not. */
    default String deviation() {
        return null;
    }

    /** One of the maps that ship with the game, as a custom match. */
    static Scenario map(String map, long seed) {
        return new Scenario() {
            @Override
            public String name() {
                return map;
            }

            @Override
            public long seed() {
                return seed;
            }

            @Override
            public void start(LabGame game) {
                game.playMap(map);
            }
        };
    }

    /** The same scenario without enemy waves, which the agent cannot answer yet. */
    static Scenario peaceful(Scenario scenario) {
        return new Scenario() {
            @Override
            public String name() {
                return scenario.name();
            }

            @Override
            public long seed() {
                return scenario.seed();
            }

            @Override
            public void start(LabGame game) {
                scenario.start(game);
                Vars.state.rules.waves = false;
            }

            @Override
            public String deviation() {
                return "no waves";
            }
        };
    }
}
