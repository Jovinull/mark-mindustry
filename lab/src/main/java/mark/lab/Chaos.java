package mark.lab;

import mark.core.planning.Blueprint;
import mark.core.planning.Placement;
import mindustry.Vars;
import mindustry.content.Blocks;
import mindustry.gen.Building;

import java.util.List;
import java.util.Random;

/**
 * Accidents during construction, to test recovery. This tampers with the match, so it belongs in technical tests only
 * and the results say so.
 */
final class Chaos {
    static final int ACCIDENTS = 4;

    private final LabRun run;
    private final Random random;
    private int left = ACCIDENTS;
    private int wait;
    final int[] counts = new int[4];

    Chaos(LabRun run, long seed) {
        this.run = run;
        this.random = new Random(seed);
        this.wait = 20 + random.nextInt(60);
    }

    /** Call once per tick. */
    void step() {
        Blueprint blueprint = run.session.kernel().status().blueprint();
        if (left == 0 || blueprint == null || run.game.player.dead() || --wait > 0) return;
        List<Placement> placements = blueprint.placements();
        Placement target = placements.get(random.nextInt(placements.size()));
        Building building = Vars.world.build(target.x(), target.y());
        int kind = random.nextInt(4);
        switch (kind) {
            case 0 -> {
                if (building != null) return;
                Vars.world.tile(target.x(), target.y()).setBlock(Blocks.stoneWall);
            }
            case 1 -> {
                if (building == null) return;
                building.kill();
            }
            case 2 -> run.game.player.unit().kill();
            default -> run.game.player.core().items.clear();
        }
        counts[kind]++;
        left--;
        wait = 30 + random.nextInt(300);
    }
}
