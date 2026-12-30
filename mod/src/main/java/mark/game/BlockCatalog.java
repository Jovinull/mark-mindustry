package mark.game;

import arc.Events;
import arc.func.Cons;
import arc.util.Disposable;
import mark.core.contract.Amounts;
import mark.core.contract.BlockSpec;
import mark.core.contract.ItemSpec;
import mark.core.contract.Rates;
import mark.core.contract.Recipe;
import mindustry.Vars;
import mindustry.content.TechTree.TechNode;
import mindustry.game.EventType.UnlockEvent;
import mindustry.game.EventType.WorldLoadEvent;
import mindustry.game.Team;
import mindustry.type.Item;
import mindustry.type.ItemStack;
import mindustry.world.Block;
import mindustry.world.blocks.distribution.BufferedItemBridge;
import mindustry.world.blocks.distribution.Conveyor;
import mindustry.world.blocks.distribution.Junction;
import mindustry.world.blocks.power.ConsumeGenerator;
import mindustry.world.blocks.power.PowerNode;
import mindustry.world.blocks.production.Drill;
import mindustry.world.blocks.production.GenericCrafter;
import mindustry.world.consumers.Consume;
import mindustry.world.consumers.ConsumeItemExplode;
import mindustry.world.consumers.ConsumeItemFlammable;
import mindustry.world.consumers.ConsumeItems;
import mindustry.world.consumers.ConsumePower;

import java.util.ArrayList;
import java.util.List;

/** Describes the game's items and blocks, including what is unlocked and what research still costs. */
final class BlockCatalog implements Disposable {
    /** Rules can change in the middle of a match, so the catalogue is rebuilt now and then. */
    private static final float REFRESH_TICKS = 300;
    /** Ticks between two attempts of a buffered bridge to hand an item over, fixed in the game's code. */
    private static final float BRIDGE_TIMER = 4;

    private List<BlockSpec> blocks;
    private List<ItemSpec> items;
    private double builtAt;
    private Team builtFor;
    private final Cons<UnlockEvent> onUnlock = e -> invalidate();
    private final Cons<WorldLoadEvent> onWorld = e -> invalidate();

    BlockCatalog() {
        Events.on(UnlockEvent.class, onUnlock);
        Events.on(WorldLoadEvent.class, onWorld);
    }

    @Override
    public void dispose() {
        Events.remove(UnlockEvent.class, onUnlock);
        Events.remove(WorldLoadEvent.class, onWorld);
    }

    void invalidate() {
        blocks = null;
        items = null;
    }

    List<ItemSpec> items() {
        if (items == null) {
            List<ItemSpec> described = new ArrayList<>();
            for (Item item : Vars.content.items()) {
                described.add(new ItemSpec(item.id, item.name, item.hardness, item.lowPriority, item.unlockedNowHost()));
            }
            items = List.copyOf(described);
        }
        return items;
    }

    /** The blocks as {@code team} may build them: the rules can make its construction faster or slower. */
    List<BlockSpec> blocks(Team team) {
        double now = Vars.state.tick;
        if (blocks == null || team != builtFor || now - builtAt > REFRESH_TICKS || now < builtAt) {
            builtAt = now;
            builtFor = team;
            List<BlockSpec> described = new ArrayList<>();
            for (Block block : Vars.content.blocks()) {
                if (block.isFloor() || block.requirements.length == 0 || !block.isPlaceable()
                    || !block.environmentBuildable()) continue;
                described.add(describe(block, team));
            }
            blocks = List.copyOf(described);
        }
        return blocks;
    }

    private BlockSpec describe(Block block, Team team) {
        int count = Vars.content.items().size;
        int[] cost = new int[count];
        for (ItemStack stack : block.requirements) {
            cost[stack.item.id] = Math.round(stack.amount * Vars.state.rules.buildCostMultiplier);
        }
        boolean unlocked = block.unlockedNowHost();
        int[] research = new int[count];
        boolean researchable = !unlocked && researchable(block.techNode);
        if (researchable) {
            for (int i = 0; i < block.techNode.requirements.length; i++) {
                ItemStack price = block.techNode.requirements[i];
                research[price.item.id] = Math.max(0, price.amount - block.techNode.finishedRequirements[i].amount);
            }
        }
        BlockSpec.Kind kind = kind(block);
        float range = switch (kind) {
            case BRIDGE -> ((BufferedItemBridge) block).range;
            case NODE -> ((PowerNode) block).laserRange;
            default -> 0;
        };
        int maxLinks = kind == BlockSpec.Kind.NODE ? ((PowerNode) block).maxNodes : 0;
        // What a construction site costs in work, divided by how fast the rules let this team work.
        float buildTicks = block.buildTime * Vars.state.rules.buildCostMultiplier
            / Math.max(Vars.state.rules.buildSpeed(team), 0.001f);
        return new BlockSpec(block.name, kind, block.size, block.rotate, Amounts.of(cost), unlocked, researchable,
            Amounts.of(research), drillTicks(block, kind, count), throughput(block, kind), range, maxLinks, buildTicks,
            recipe(block, kind, count));
    }

    private static BlockSpec.Kind kind(Block block) {
        // Subclasses such as armoured conveyors or burst drills follow other rules, so the exact class matters. The game
        // declares its blocks as anonymous classes.
        Class<?> type = block.getClass().isAnonymousClass() ? block.getClass().getSuperclass() : block.getClass();
        if (type == Conveyor.class) return BlockSpec.Kind.CONVEYOR;
        if (type == Junction.class) return BlockSpec.Kind.JUNCTION;
        if (type == BufferedItemBridge.class) return BlockSpec.Kind.BRIDGE;
        if (type == PowerNode.class) return BlockSpec.Kind.NODE;
        boolean selfSufficient = block.nonOptionalConsumers.length == 0;
        if (type == Drill.class && selfSufficient) return BlockSpec.Kind.DRILL;
        if (type == GenericCrafter.class && simple((GenericCrafter) block)) return BlockSpec.Kind.FACTORY;
        if (type == ConsumeGenerator.class && burner((ConsumeGenerator) block)) return BlockSpec.Kind.GENERATOR;
        return BlockSpec.Kind.OTHER;
    }

    /** One item out, items and perhaps power in, no liquid either way. */
    private static boolean simple(GenericCrafter block) {
        if (block.outputItems == null || block.outputItems.length != 1 || block.outputLiquids != null
            || block.hasLiquids) return false;
        for (Consume consumer : block.consumers) {
            boolean power = consumer.getClass() == ConsumePower.class && !((ConsumePower) consumer).buffered;
            if (!power && consumer.getClass() != ConsumeItems.class) return false;
        }
        return true;
    }

    /** Burns any item that is flammable enough and needs nothing else. */
    private static boolean burner(ConsumeGenerator block) {
        if (block.outputLiquid != null || block.hasLiquids || !(block.filterItem instanceof ConsumeItemFlammable)) {
            return false;
        }
        for (Consume consumer : block.nonOptionalConsumers) {
            // The second one only makes explosive fuel dangerous; it takes nothing.
            if (consumer != block.filterItem && !(consumer instanceof ConsumeItemExplode)) return false;
        }
        return true;
    }

    private static float throughput(Block block, BlockSpec.Kind kind) {
        return switch (kind) {
            case CONVEYOR -> ((Conveyor) block).displayedSpeed;
            case JUNCTION -> ((Junction) block).capacity * 60 / ((Junction) block).speed;
            case BRIDGE -> throughput((BufferedItemBridge) block);
            default -> 0;
        };
    }

    /**
     * Each item waits {@code speed} ticks in one of {@code bufferCapacity} slots and leaves on a beat of the 4-tick
     * accept timer; a slot is filled again the tick after it empties. It is therefore held for {@code speed + 1} ticks
     * rounded up to the timer: 60 * min(1 / 4, bufferCapacity / held), 11.05 for the bridge conveyor.
     */
    private static float throughput(BufferedItemBridge bridge) {
        float held = BRIDGE_TIMER * (float) Math.ceil((bridge.speed + 1) / BRIDGE_TIMER);
        return 60 * Math.min(1 / BRIDGE_TIMER, bridge.bufferCapacity / held);
    }

    private static Recipe recipe(Block block, BlockSpec.Kind kind, int count) {
        float[] inputs = new float[count];
        float[] fuels = new float[count];
        if (kind == BlockSpec.Kind.FACTORY) {
            GenericCrafter crafter = (GenericCrafter) block;
            float batches = 60 / crafter.craftTime;
            for (Consume consumer : crafter.consumers) {
                if (!(consumer instanceof ConsumeItems needs)) continue;
                for (ItemStack stack : needs.items) inputs[stack.item.id] += stack.amount * batches;
            }
            ItemStack output = crafter.outputItems[0];
            float powerUse = crafter.consPower == null ? 0 : crafter.consPower.usage * 60;
            return new Recipe(Rates.of(inputs), Rates.of(fuels), 0, output.item.id, output.amount * batches, powerUse,
                0);
        }
        if (kind == BlockSpec.Kind.GENERATOR) {
            ConsumeGenerator generator = (ConsumeGenerator) block;
            float least = ((ConsumeItemFlammable) generator.filterItem).minFlammability;
            for (Item item : Vars.content.items()) {
                if (item.flammability >= least) fuels[item.id] = item.flammability;
            }
            return new Recipe(Rates.of(inputs), Rates.of(fuels), 60 / generator.itemDuration, -1, 0, 0,
                generator.powerProduction * 60);
        }
        return null;
    }

    private static Rates drillTicks(Block block, BlockSpec.Kind kind, int count) {
        float[] ticks = new float[count];
        for (Item item : Vars.content.items()) {
            boolean minable = kind == BlockSpec.Kind.DRILL && item.hardness <= ((Drill) block).tier
                && (((Drill) block).blockedItems == null || !((Drill) block).blockedItems.contains(item));
            ticks[item.id] = minable ? ((Drill) block).getDrillTime(item) : Float.NaN;
        }
        return Rates.of(ticks);
    }

    /** The research screen offers a node when its ancestors are unlocked and its objectives are complete. */
    static boolean researchable(TechNode node) {
        if (node == null || !Vars.state.isCampaign() || node.objectives.contains(o -> !o.complete())) return false;
        for (TechNode parent = node.parent; parent != null; parent = parent.parent) {
            if (!parent.content.unlockedHost()) return false;
        }
        return true;
    }
}
