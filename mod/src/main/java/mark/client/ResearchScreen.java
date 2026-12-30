package mark.client;

import arc.util.Log;
import mark.game.ResearchDesk;
import mindustry.Vars;
import mindustry.content.TechTree.TechNode;
import mindustry.type.Planet;
import mindustry.ui.dialogs.ResearchDialog;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

/**
 * Researches through the game's own screen, as if its button had been pressed. That way the game itself decides which
 * sectors pay and how much. The two methods behind the button are not public, hence the reflection.
 */
final class ResearchScreen implements ResearchDesk {
    @Override
    public boolean spend(TechNode node) {
        Planet planet = Vars.state.getPlanet();
        if (planet == null || planet.techTree == null) return false;
        ResearchDialog screen = Vars.ui.research;
        screen.switchTree(planet.techTree);
        screen.rebuildItems();
        try {
            Method canSpend = ResearchDialog.View.class.getDeclaredMethod("canSpend", TechNode.class);
            Method spend = ResearchDialog.View.class.getDeclaredMethod("spend", TechNode.class);
            canSpend.setAccessible(true);
            spend.setAccessible(true);
            if (!(boolean) canSpend.invoke(screen.view, node)) return false;
            spend.invoke(screen.view, node);
            return true;
        } catch (NoSuchMethodException | IllegalAccessException e) {
            Log.err("[MARK] This version of the game has a different research screen.", e);
            return false;
        } catch (InvocationTargetException e) {
            throw new IllegalStateException("research failed", e.getCause());
        }
    }
}
