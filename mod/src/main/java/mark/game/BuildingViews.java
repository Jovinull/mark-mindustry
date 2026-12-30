package mark.game;

import arc.math.geom.Point2;
import arc.struct.IntSeq;
import mark.core.contract.BuildingView;
import mark.core.contract.BuildingView.Activity;
import mark.core.contract.Relation;
import mindustry.Vars;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.type.ItemStack;
import mindustry.world.Tile;
import mindustry.world.blocks.ConstructBlock.ConstructBuild;
import mindustry.world.blocks.defense.turrets.Turret;
import mindustry.world.blocks.distribution.Conveyor.ConveyorBuild;
import mindustry.world.blocks.distribution.ItemBridge;
import mindustry.world.blocks.distribution.ItemBridge.ItemBridgeBuild;
import mindustry.world.blocks.distribution.Junction.JunctionBuild;
import mindustry.world.blocks.payloads.PayloadRouter;
import mindustry.world.blocks.power.ConsumeGenerator.ConsumeGeneratorBuild;
import mindustry.world.blocks.power.PowerNode.PowerNodeBuild;
import mindustry.world.blocks.production.Drill.DrillBuild;
import mindustry.world.blocks.production.GenericCrafter;
import mindustry.world.blocks.production.GenericCrafter.GenericCrafterBuild;
import mindustry.world.consumers.Consume;
import mindustry.world.consumers.ConsumeItems;

import java.util.ArrayList;
import java.util.List;

/**
 * Reads one building. Contents, activity, connections and power grid are told only for the agent's own team, and only
 * as far as the game shows them to the owner. Whether the building may be seen at all is the caller's business.
 */
final class BuildingViews {
    /** Power satisfaction below which a machine stands still for lack of power. */
    private static final float NO_POWER = 0.01f;

    private record Doing(Activity activity, float rate, int lacks) {
        private static final Doing NOTHING = new Doing(Activity.NONE, 0, -1);
        private static final Doing STARVED = new Doing(Activity.STARVED, 0, -1);
        private static final Doing UNPOWERED = new Doing(Activity.UNPOWERED, 0, -1);
        private static final Doing BLOCKED = new Doing(Activity.BLOCKED, 0, -1);
    }

    private BuildingViews() {
    }

    static BuildingView view(Building building, Team viewer) {
        Relation relation = building.team == viewer ? Relation.OWN
            : building.team == Team.derelict ? Relation.DERELICT : Relation.ENEMY;
        String name = building.block.name;
        boolean constructing = false;
        float progress = 1;
        if (building instanceof ConstructBuild site) {
            constructing = true;
            progress = site.progress;
            if (site.current != null) name = site.current.name;
        }
        boolean own = relation == Relation.OWN;
        // Whoever cannot see the inside of a building must not learn its contents.
        int items = own && building.items != null ? building.items.total() : 0;
        Doing doing = own ? doing(building) : Doing.NOTHING;
        return new BuildingView(building.tileX(), building.tileY(), name, building.block.size, facing(building),
            relation, constructing, progress, building.healthf(), items, doing.activity, doing.rate, doing.lacks,
            own ? links(building) : List.of(), own ? grid(building) : -1);
    }

    /** Some blocks turn on their own while they work; their heading is not part of what was built. */
    private static int facing(Building building) {
        return building.block instanceof Turret || building.block instanceof PayloadRouter ? 0 : building.rotation;
    }

    static int grid(Building building) {
        return building.power == null ? -1 : building.power.graph.getID();
    }

    /** Where a bridge leads, or what a power node is wired to, as tile indices. */
    static List<Integer> links(Building building) {
        if (building instanceof ItemBridgeBuild bridge && building.block instanceof ItemBridge block) {
            Tile other = Vars.world.tile(bridge.link);
            // The same test the game uses to decide whether to draw the bridge.
            return block.linkValid(building.tile, other) ? List.of(other.array()) : List.of();
        }
        if (!(building instanceof PowerNodeBuild)) return List.of();
        IntSeq wired = building.power.links;
        List<Integer> links = new ArrayList<>(wired.size);
        for (int i = 0; i < wired.size; i++) {
            int position = wired.get(i);
            links.add(Point2.x(position) + Point2.y(position) * Vars.world.width());
        }
        return links;
    }

    /** Whether the building is a machine whose state changes from one moment to the next. */
    static boolean machine(Building building) {
        return building instanceof DrillBuild || building instanceof GenericCrafterBuild
            || building instanceof ConsumeGeneratorBuild;
    }

    /** Whether the building carries items along a line, instead of using or keeping them. */
    static boolean transport(Building building) {
        return building instanceof ConveyorBuild || building instanceof JunctionBuild
            || building instanceof ItemBridgeBuild;
    }

    /**
     * Whether a line is seen delivering here: the block holds items and does not hand them to further transport. A
     * junction is never one, as it shows nothing of what passes through it.
     */
    static boolean lineEnd(Building building) {
        if (building instanceof ConveyorBuild) {
            Building next = building.front();
            return next == null || next.team != building.team || !transport(next);
        }
        // A bridge that leads nowhere unloads onto whatever stands around it.
        return building instanceof ItemBridgeBuild bridge
            && !((ItemBridge) building.block).linkValid(building.tile, Vars.world.tile(bridge.link));
    }

    private static Doing doing(Building building) {
        if (building instanceof DrillBuild drill) return drilling(drill);
        if (building instanceof GenericCrafterBuild crafter) return crafting(crafter);
        if (building instanceof ConsumeGeneratorBuild generator) {
            return generator.productionEfficiency > 0
                ? new Doing(Activity.WORKING, generator.productionEfficiency, -1) : Doing.STARVED;
        }
        return Doing.NOTHING;
    }

    private static Doing drilling(DrillBuild drill) {
        if (drill.items.total() >= drill.block.itemCapacity) return Doing.BLOCKED;
        // The number on the drill's own bar.
        float rate = drill.lastDrillSpeed * 60 * drill.timeScale();
        if (rate > 0) return new Doing(Activity.WORKING, rate, -1);
        return unpowered(drill) ? Doing.UNPOWERED : Doing.STARVED;
    }

    private static Doing crafting(GenericCrafterBuild crafter) {
        GenericCrafter block = (GenericCrafter) crafter.block;
        if (!crafter.enabled) return Doing.NOTHING;
        // Apart from being disabled, the only reason a crafter declines to consume is a full output.
        if (!crafter.shouldConsume()) return Doing.BLOCKED;
        int lacks = missing(crafter);
        if (lacks >= 0) return new Doing(Activity.STARVED, 0, lacks);
        if (unpowered(crafter)) return Doing.UNPOWERED;
        // Something other than items is missing, such as a liquid.
        if (crafter.efficiency <= 0) return Doing.STARVED;
        float rate = block.outputItems == null ? 0
            : block.outputItems[0].amount * 60f / block.craftTime * crafter.efficiency * crafter.timeScale();
        return new Doing(Activity.WORKING, rate, -1);
    }

    private static boolean unpowered(Building building) {
        return building.block.consPower != null && !building.block.consPower.buffered
            && building.power.status < NO_POWER;
    }

    /** The first input item there is not enough of for one batch, or -1. */
    private static int missing(Building building) {
        for (Consume consumer : building.block.nonOptionalConsumers) {
            if (!(consumer instanceof ConsumeItems needs)) continue;
            for (ItemStack stack : needs.items) {
                if (building.items.get(stack.item) < Math.round(stack.amount * consumer.multiplier.get(building))) {
                    return stack.item.id;
                }
            }
        }
        return -1;
    }
}
