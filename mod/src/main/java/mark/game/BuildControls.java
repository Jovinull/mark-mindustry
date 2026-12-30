package mark.game;

import mindustry.entities.units.BuildPlan;

import java.util.function.Predicate;

/**
 * The part of the game's interface that also deals with construction plans: it remembers them, to hand them to the
 * player's next unit, and can hold construction back.
 */
public interface BuildControls {
    /** For games without an interface. */
    BuildControls NONE = new BuildControls() {
        @Override
        public boolean resume() {
            return true;
        }

        @Override
        public boolean remembers(BuildPlan plan) {
            return false;
        }

        @Override
        public void forget(Predicate<BuildPlan> plans) {
        }
    };

    /** Ends an automatic pause of construction. Returns false when the human player paused it, which is respected. */
    boolean resume();

    boolean remembers(BuildPlan plan);

    /** Drops remembered plans, so that they do not come back with the next unit. */
    void forget(Predicate<BuildPlan> plans);
}
