package mark.client;

import arc.Core;
import mark.game.AgentSession;
import mark.game.BuildControls;
import mindustry.entities.units.BuildPlan;
import mindustry.gen.Unit;
import mindustry.input.Binding;
import mindustry.input.DesktopInput;

import java.util.function.Predicate;

/** The game's own controls, except that the agent flies the unit while it is in charge. */
final class MarkInput extends DesktopInput implements BuildControls {
    private final MarkMod mark;

    MarkInput(MarkMod mark) {
        this.mark = mark;
    }

    @Override
    protected void updateMovement(Unit unit) {
        AgentSession session = mark.session();
        if (session != null && session.inControl()) {
            if (!playerIsSteering()) {
                session.port().motor().apply(unit);
                return;
            }
            mark.playerTookOver();
        }
        super.updateMovement(unit);
    }

    /** Whether the human player pressed the key that holds construction back. */
    boolean constructionHeld() {
        return !isBuilding && !buildWasAutoPaused;
    }

    @Override
    public boolean resume() {
        if (constructionHeld()) return false;
        isBuilding = true;
        return true;
    }

    @Override
    public boolean remembers(BuildPlan plan) {
        return lastPlans.indexOf(plan, true) >= 0;
    }

    @Override
    public void forget(Predicate<BuildPlan> plans) {
        for (int i = lastPlans.size - 1; i >= 0; i--) {
            if (plans.test(lastPlans.get(i))) lastPlans.removeIndex(i);
        }
    }

    private static boolean playerIsSteering() {
        return Core.input.axis(Binding.moveX) != 0 || Core.input.axis(Binding.moveY) != 0
            || Core.input.keyDown(Binding.mouseMove);
    }
}
