package mark.lab;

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
}
