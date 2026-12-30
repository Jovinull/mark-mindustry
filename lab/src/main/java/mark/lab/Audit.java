package mark.lab;

import arc.Events;
import arc.func.Cons;
import arc.util.Disposable;
import mark.core.util.Json;
import mindustry.Vars;
import mindustry.game.EventType.BlockBuildEndEvent;
import mindustry.game.EventType.BlockDestroyEvent;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.type.Item;
import mindustry.type.ItemStack;
import mindustry.world.Block;
import mindustry.world.blocks.power.ConsumeGenerator;
import mindustry.world.blocks.power.PowerGraph;
import mindustry.world.blocks.production.Drill;
import mindustry.world.blocks.production.GenericCrafter;
import mindustry.world.blocks.storage.CoreBlock.CoreBuild;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The laboratory's own bookkeeping of a match. It reads the game directly and knows nothing of the agent's memory, so it
 * can contradict it. Production, consumption, stock and deliveries are followed at the same time.
 */
final class Audit implements Disposable {
    private static final int SECOND = 60;
    private static final int MINUTE = 60 * SECOND;

    /** What happened in one minute, by item index. */
    private static final class Minute {
        final double[] delivered = new double[Vars.content.items().size];
        /** Deliveries that the core kept. */
        final double[] useful = new double[delivered.length];
        final double[] produced = new double[delivered.length];
        final double[] consumed = new double[delivered.length];
        final int[] stock = new int[delivered.length];
        double machines;
        double idle;
        double powerMade;
        double powerNeeded;
        double satisfaction;
        int powerSamples;
    }

    private final Team team;
    private final List<Minute> minutes = new ArrayList<>();
    private final int[] counted = new int[Vars.content.items().size];
    /** What was built during the match, by position. */
    private final Map<Integer, Block> built = new HashMap<>();
    private final Map<String, Long> firstUseful = new LinkedHashMap<>();
    private double builtValue;
    private double lostValue;
    private int blocksBuilt;
    private int blocksRemoved;
    private long ticks;
    private final Cons<BlockBuildEndEvent> onBuilt = this::built;
    private final Cons<BlockDestroyEvent> onDestroyed = event -> removed(event.tile.pos());

    Audit(Team team) {
        this.team = team;
        for (Item item : Vars.content.items()) counted[item.id] = LabRun.delivered(item);
        Events.on(BlockBuildEndEvent.class, onBuilt);
        Events.on(BlockDestroyEvent.class, onDestroyed);
    }

    @Override
    public void dispose() {
        Events.remove(BlockBuildEndEvent.class, onBuilt);
        Events.remove(BlockDestroyEvent.class, onDestroyed);
    }

    private void built(BlockBuildEndEvent event) {
        if (event.team != team) return;
        if (event.breaking) {
            removed(event.tile.pos());
            return;
        }
        Block block = event.tile.block();
        built.put(event.tile.build == null ? event.tile.pos() : event.tile.build.pos(), block);
        builtValue += value(block);
        blocksBuilt++;
    }

    private void removed(int position) {
        Block block = built.remove(position);
        if (block == null) return;
        lostValue += value(block);
        blocksRemoved++;
    }

    private static double value(Block block) {
        double value = 0;
        for (ItemStack stack : block.requirements) value += stack.amount;
        return value;
    }

    /** Call after every tick of the game. */
    void tick() {
        if (ticks % MINUTE == 0) minutes.add(new Minute());
        Minute minute = minutes.get(minutes.size() - 1);
        CoreBuild core = team.core();
        for (Item item : Vars.content.items()) {
            int count = LabRun.delivered(item);
            int arrived = count - counted[item.id];
            if (arrived == 0) continue;
            counted[item.id] = count;
            minute.delivered[item.id] += arrived;
            if (core == null || core.items.get(item) >= core.storageCapacity) continue;
            minute.useful[item.id] += arrived;
            firstUseful.putIfAbsent(item.name, ticks);
        }
        if (ticks % SECOND == 0) sample(minute, core);
        ticks++;
    }

    private void sample(Minute minute, CoreBuild core) {
        Set<PowerGraph> graphs = new HashSet<>();
        for (Building building : team.data().buildings) {
            boolean working;
            if (building instanceof Drill.DrillBuild drill) {
                working = drill.lastDrillSpeed > 0;
                if (working && drill.dominantItem != null) {
                    minute.produced[drill.dominantItem.id] += drill.lastDrillSpeed * SECOND;
                }
            } else if (building instanceof GenericCrafter.GenericCrafterBuild) {
                working = building.efficiency > 0 && building.shouldConsume();
                if (working) craft(minute, building);
            } else if (building instanceof ConsumeGenerator.ConsumeGeneratorBuild generator) {
                working = generator.productionEfficiency > 0;
            } else {
                continue;
            }
            if (building.power != null) graphs.add(building.power.graph);
            if (built.get(building.pos()) != building.block) continue;
            minute.machines += value(building.block);
            if (!working) minute.idle += value(building.block);
        }
        for (PowerGraph graph : graphs) {
            minute.powerMade += graph.getLastPowerProduced() * SECOND;
            minute.powerNeeded += graph.getLastPowerNeeded() * SECOND;
            if (graph.getLastPowerNeeded() <= 0) continue;
            minute.satisfaction += graph.getSatisfaction();
            minute.powerSamples++;
        }
        for (int i = 0; i < minute.stock.length; i++) minute.stock[i] = core == null ? 0 : core.items.get(i);
    }

    private static void craft(Minute minute, Building building) {
        GenericCrafter block = (GenericCrafter) building.block;
        double crafts = building.efficiency * building.timeScale() * SECOND / block.craftTime;
        if (block.outputItems != null) {
            for (ItemStack stack : block.outputItems) minute.produced[stack.item.id] += stack.amount * crafts;
        }
        for (var consumer : block.consumers) {
            if (!(consumer instanceof mindustry.world.consumers.ConsumeItems items)) continue;
            for (ItemStack stack : items.items) minute.consumed[stack.item.id] += stack.amount * crafts;
        }
    }

    int minutes() {
        return minutes.size();
    }

    /** Useful deliveries of an item in a minute, in items per second. */
    double useful(int minute, Item item) {
        return minutes.get(minute).useful[item.id] / 60;
    }

    /** All deliveries of an item over the last minutes, in items per second. */
    double lately(Item item, int last) {
        return average(item, minutes.size() - last, minutes.size());
    }

    /** All deliveries of an item between two minutes, in items per second. */
    double average(Item item, int from, int to) {
        double sum = 0;
        for (int i = Math.max(0, from); i < to; i++) sum += minutes.get(i).delivered[item.id];
        return sum / Math.max(1, to - from) / 60;
    }

    double idle() {
        double machines = 0;
        double idle = 0;
        for (Minute minute : minutes) {
            machines += minute.machines;
            idle += minute.idle;
        }
        return machines == 0 ? 0 : idle / machines;
    }

    double rework() {
        return builtValue == 0 ? 0 : lostValue / builtValue;
    }

    private static final List<String> FOLLOWED = List.of("copper", "lead", "sand", "coal", "titanium", "graphite",
        "silicon");

    /** Everything measured, minute by minute and in total. */
    Map<String, Object> report() {
        Map<String, Object> items = Json.map();
        for (String name : FOLLOWED) {
            int id = Vars.content.item(name).id;
            items.put(name, Json.map("useful", series(minute -> minute.useful[id]),
                "delivered", series(minute -> minute.delivered[id]), "produced", series(minute -> minute.produced[id]),
                "consumed", series(minute -> minute.consumed[id]), "stock", series(minute -> minute.stock[id])));
        }
        return Json.map("items", items, "first_useful_tick", new LinkedHashMap<>(firstUseful),
            "idle_share", series(minute -> minute.machines == 0 ? 0 : minute.idle / minute.machines),
            "power_made", series(minute -> minute.powerMade / 60), "power_needed", series(minute -> minute.powerNeeded / 60),
            "power_satisfaction", series(minute -> minute.powerSamples == 0 ? 1 : minute.satisfaction / minute.powerSamples),
            "built_value", builtValue, "lost_value", lostValue, "blocks_built", blocksBuilt, "blocks_removed", blocksRemoved);
    }

    private List<Double> series(java.util.function.ToDoubleFunction<Minute> value) {
        return minutes.stream().map(minute -> Math.round(value.applyAsDouble(minute) * 100) / 100.0).toList();
    }
}
