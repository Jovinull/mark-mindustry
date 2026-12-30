package mark.game;

import arc.Events;
import arc.func.Cons;
import arc.util.Disposable;
import mark.core.contract.BlockSpec;
import mark.core.contract.ItemSpec;
import mindustry.Vars;
import mindustry.content.TechTree.TechNode;
import mindustry.game.EventType.UnlockEvent;
import mindustry.game.EventType.WorldLoadEvent;
import mindustry.type.Item;
import mindustry.type.ItemStack;
import mindustry.world.Block;
import mindustry.world.blocks.distribution.Conveyor;
import mindustry.world.blocks.production.Drill;

import java.util.ArrayList;
import java.util.List;

/** Describes the game's items and blocks, including what is unlocked and what research still costs. */
final class BlockCatalog implements Disposable {
    /** Rules can change in the middle of a match, so the catalogue is rebuilt now and then. */
    private static final float REFRESH_TICKS = 300;

    private List<BlockSpec> blocks;
    private List<ItemSpec> items;
    private double builtAt;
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
    }

    List<ItemSpec> items() {
        if (items == null) {
            items = new ArrayList<>();
            for (Item item : Vars.content.items()) {
                items.add(new ItemSpec(item.id, item.name, item.hardness, item.lowPriority));
            }
        }
        return items;
    }

    List<BlockSpec> blocks() {
        double now = Vars.state.tick;
        if (blocks == null || now - builtAt > REFRESH_TICKS || now < builtAt) {
            builtAt = now;
            blocks = new ArrayList<>();
            for (Block block : Vars.content.blocks()) {
                if (block.isFloor() || block.requirements.length == 0 || !block.isPlaceable()
                    || !block.environmentBuildable()) continue;
                blocks.add(describe(block));
            }
        }
        return blocks;
    }

    private BlockSpec describe(Block block) {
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
        return new BlockSpec(block.name, kind, block.size, block.rotate, cost, unlocked, researchable, research,
            drillTicks(block, kind, count), kind == BlockSpec.Kind.CONVEYOR ? ((Conveyor) block).displayedSpeed : 0);
    }

    private static BlockSpec.Kind kind(Block block) {
        // Subclasses such as armoured conveyors or burst drills follow other rules, so the exact class matters. The game
        // declares its blocks as anonymous classes.
        Class<?> type = block.getClass().isAnonymousClass() ? block.getClass().getSuperclass() : block.getClass();
        if (type == Conveyor.class) return BlockSpec.Kind.CONVEYOR;
        boolean selfSufficient = block.nonOptionalConsumers.length == 0;
        if (type == Drill.class && selfSufficient) return BlockSpec.Kind.DRILL;
        return BlockSpec.Kind.OTHER;
    }

    private static float[] drillTicks(Block block, BlockSpec.Kind kind, int count) {
        float[] ticks = new float[count];
        for (Item item : Vars.content.items()) {
            boolean minable = kind == BlockSpec.Kind.DRILL && item.hardness <= ((Drill) block).tier
                && (((Drill) block).blockedItems == null || !((Drill) block).blockedItems.contains(item));
            ticks[item.id] = minable ? ((Drill) block).getDrillTime(item) : Float.NaN;
        }
        return ticks;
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
