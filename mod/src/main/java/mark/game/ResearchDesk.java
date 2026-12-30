package mark.game;

import mindustry.content.TechTree.TechNode;

/** Pays for a technology. The research rules live in the game's interface, so each front end brings its own. */
public interface ResearchDesk {
    /** For environments without a research screen. */
    ResearchDesk NONE = node -> false;

    /** Spends core items on a node. Returns false when this environment cannot do research. */
    boolean spend(TechNode node);
}
