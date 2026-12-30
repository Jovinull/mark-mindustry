package mark.game;

import arc.Events;
import arc.func.Cons;
import arc.math.geom.Point2;
import arc.util.Disposable;
import mark.core.action.ActionResult;
import mark.core.action.GameAction;
import mark.core.action.GamePort;
import mark.core.action.RejectReason;
import mark.core.contract.BuildingIndex;
import mark.core.contract.Observation;
import mark.core.planning.Placement;
import mark.core.telemetry.Metrics;
import mindustry.Vars;
import mindustry.content.Blocks;
import mindustry.content.TechTree.TechNode;
import mindustry.entities.units.BuildPlan;
import mindustry.game.EventType.BlockBuildBeginEvent;
import mindustry.game.EventType.BlockBuildEndEvent;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.gen.Call;
import mindustry.gen.Player;
import mindustry.gen.Unit;
import mindustry.type.Item;
import mindustry.type.ItemStack;
import mindustry.world.Block;
import mindustry.world.Build;
import mindustry.world.Tile;
import mindustry.world.blocks.ConstructBlock.ConstructBuild;
import mindustry.world.blocks.distribution.ItemBridge;
import mindustry.world.blocks.distribution.ItemBridge.ItemBridgeBuild;
import mindustry.world.blocks.power.PowerNode;
import mindustry.world.blocks.power.PowerNode.PowerNodeBuild;
import mindustry.world.blocks.storage.CoreBlock.CoreBuild;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static mark.core.action.ActionResult.ACCEPTED;
import static mark.core.action.ActionResult.rejected;
import static mindustry.Vars.tilesize;

/**
 * Executes the agent's actions through the player's own unit: construction goes through its build queue, mining through
 * its mining beam and movement through its engines. The game charges every cost and enforces every limit; the checks
 * here only turn what the game would silently ignore into explicit answers.
 */
public final class MindustryPort implements GamePort, Disposable {
    private final Player player;
    private final ResearchDesk research;
    private final Metrics metrics;
    private final BuildControls controls;
    private final ObservationBuilder observations = new ObservationBuilder();
    private final UnitMotor motor = new UnitMotor();
    /** Plans queued by the agent, to tell them from the human player's. */
    private final Set<BuildPlan> ownPlans = Collections.newSetFromMap(new IdentityHashMap<>());
    private final Map<Integer, long[]> awaitingBegin = new HashMap<>();
    private final Map<Integer, long[]> awaitingEnd = new HashMap<>();
    private Tile ownMineTile;
    /** The unit that holds the agent's plans; the player may have left it for another one. */
    private Unit builder;

    private final Cons<BlockBuildBeginEvent> onBegin = e -> built(e.tile, e.team, awaitingBegin, "begin");
    private final Cons<BlockBuildEndEvent> onEnd = e -> built(e.tile, e.team, awaitingEnd, "end");

    public MindustryPort(Player player, ResearchDesk research, Metrics metrics, BuildControls controls) {
        this.player = player;
        this.research = research;
        this.metrics = metrics;
        this.controls = controls;
        Events.on(BlockBuildBeginEvent.class, onBegin);
        Events.on(BlockBuildEndEvent.class, onEnd);
    }

    @Override
    public void dispose() {
        Events.remove(BlockBuildBeginEvent.class, onBegin);
        Events.remove(BlockBuildEndEvent.class, onEnd);
        observations.dispose();
    }

    public UnitMotor motor() {
        return motor;
    }

    private void built(Tile tile, Team team, Map<Integer, long[]> awaiting, String stage) {
        if (team != player.team()) return;
        long[] issued = awaiting.remove(tile.pos());
        if (issued == null) return;
        metrics.sample("order_to_" + stage + "_ticks", Vars.state.tick - issued[0]);
        metrics.sample("order_to_" + stage + "_ms", (System.nanoTime() - issued[1]) / 1e6);
    }

    @Override
    public Observation observe() {
        return observations.build(player);
    }

    /**
     * The buildings read from scratch, to check that what {@link #observe()} keeps up to date agrees with the game. Far
     * too slow for play.
     */
    public BuildingIndex fullScan() {
        return observations.fullScan(player.team());
    }

    @Override
    public ActionResult execute(GameAction action) {
        if (action instanceof GameAction.Research order) return research(order);
        if (action instanceof GameAction.Configure order) return configure(order);
        if (action instanceof GameAction.Link order) return link(order);
        Unit unit = player.unit();
        if (player.dead() || unit == null) {
            // Letting go of a unit that no longer exists is already done.
            boolean release = action instanceof GameAction.Halt || action instanceof GameAction.StopMining
                || action instanceof GameAction.CancelAllPlans;
            if (!release) return rejected(RejectReason.NO_UNIT);
            motor.halt();
            if (action instanceof GameAction.CancelAllPlans) withdrawPlans();
            ownMineTile = null;
            return ACCEPTED;
        }
        if (action instanceof GameAction.MoveTo order) return move(order);
        if (action instanceof GameAction.Place order) return place(unit, order);
        if (action instanceof GameAction.Remove order) return remove(unit, order);
        if (action instanceof GameAction.Mine order) return mine(unit, order);
        if (action instanceof GameAction.Deposit order) return deposit(unit, order);
        if (action instanceof GameAction.CancelPlan order) return cancel(unit, order);
        if (action instanceof GameAction.Halt) {
            motor.halt();
            return ACCEPTED;
        }
        if (action instanceof GameAction.StopMining) {
            if (unit.mineTile != null && unit.mineTile == ownMineTile) unit.mineTile = null;
            ownMineTile = null;
            return ACCEPTED;
        }
        if (action instanceof GameAction.CancelAllPlans) {
            withdrawPlans();
            return ACCEPTED;
        }
        throw new IllegalStateException("unhandled action " + action);
    }

    /** Removes the agent's plans from every place that could still carry them out. */
    private void withdrawPlans() {
        if (player.unit() != null) removeOwnPlans(player.unit());
        if (builder != null) removeOwnPlans(builder);
        controls.forget(ownPlans::contains);
        ownPlans.clear();
        builder = null;
    }

    private void removeOwnPlans(Unit unit) {
        for (int i = unit.plans.size - 1; i >= 0; i--) {
            if (ownPlans.contains(unit.plans.get(i))) unit.plans.removeIndex(i);
        }
    }

    private ActionResult move(GameAction.MoveTo order) {
        if (!(order.x() >= 0 && order.y() >= 0 && order.x() < Vars.world.width() && order.y() < Vars.world.height())) {
            return rejected(RejectReason.OUT_OF_BOUNDS);
        }
        motor.go(order.x() * tilesize, order.y() * tilesize);
        return ACCEPTED;
    }

    private ActionResult place(Unit unit, GameAction.Place order) {
        if (!unit.canBuild()) return rejected(RejectReason.NO_UNIT);
        Block block = Vars.content.block(order.block());
        if (block == null || block == Blocks.air) return rejected(RejectReason.UNKNOWN_CONTENT);
        Tile tile = Vars.world.tile(order.x(), order.y());
        if (tile == null) return rejected(RejectReason.OUT_OF_BOUNDS);
        if (!block.unlockedNowHost()) return rejected(RejectReason.LOCKED_TECHNOLOGY);
        if (!block.isPlaceable() || !block.environmentBuildable()) return rejected(RejectReason.BANNED_BLOCK);
        if (!Vars.fogControl.isDiscovered(player.team(), order.x(), order.y())) {
            return rejected(RejectReason.HIDDEN_BY_FOG);
        }
        int rotation = Math.floorMod(order.rotation(), 4);
        Point2 lead = null;
        if (order.linked()) {
            if (!(block instanceof ItemBridge bridge)) return rejected(RejectReason.UNSUPPORTED);
            if (Vars.world.tile(order.linkX(), order.linkY()) == null) return rejected(RejectReason.OUT_OF_BOUNDS);
            lead = new Point2(order.linkX() - order.x(), order.linkY() - order.y());
            if ((lead.x == 0 && lead.y == 0)
                || !bridge.positionsValid(order.x(), order.y(), order.linkX(), order.linkY())) {
                return rejected(RejectReason.OUT_OF_RANGE);
            }
        }
        for (BuildPlan plan : unit.plans) {
            if (!plan.breaking && plan.x == order.x() && plan.y == order.y() && plan.block == block
                && plan.rotation == rotation) return rejected(RejectReason.DUPLICATE);
        }
        Building existing = tile.build;
        if (existing != null && existing.tile == tile && existing.team == player.team() && existing.block == block
            && (!block.rotate || existing.rotation == rotation)) return rejected(RejectReason.DUPLICATE);
        if (!Build.validPlace(block, player.team(), order.x(), order.y(), rotation)) {
            return rejected(RejectReason.INVALID_POSITION);
        }
        if (!controls.resume()) return rejected(RejectReason.NOT_IN_CONTROL);
        // The configuration of a player's bridge plan: where it leads, relative to itself.
        enqueue(unit, new BuildPlan(order.x(), order.y(), rotation, block, lead));
        long[] now = {(long) Vars.state.tick, System.nanoTime()};
        boolean started = existing instanceof ConstructBuild;
        if (!started) awaitingBegin.putIfAbsent(Point2.pack(order.x(), order.y()), now);
        awaitingEnd.putIfAbsent(Point2.pack(order.x(), order.y()), now);
        return ACCEPTED;
    }

    private ActionResult remove(Unit unit, GameAction.Remove order) {
        if (!unit.canBuild()) return rejected(RejectReason.NO_UNIT);
        Tile tile = Vars.world.tile(order.x(), order.y());
        if (tile == null) return rejected(RejectReason.OUT_OF_BOUNDS);
        if (tile.build == null) return rejected(RejectReason.NOTHING_THERE);
        if (tile.build.inFogTo(player.team())) return rejected(RejectReason.HIDDEN_BY_FOG);
        if (tile.team() != player.team() && tile.team() != Team.derelict) return rejected(RejectReason.NOT_OWNED);
        if (!Build.validBreak(player.team(), order.x(), order.y())) return rejected(RejectReason.INVALID_POSITION);
        int x = tile.build.tileX();
        int y = tile.build.tileY();
        for (BuildPlan plan : unit.plans) {
            if (plan.breaking && plan.x == x && plan.y == y) return rejected(RejectReason.DUPLICATE);
        }
        if (!controls.resume()) return rejected(RejectReason.NOT_IN_CONTROL);
        enqueue(unit, new BuildPlan(x, y));
        return ACCEPTED;
    }

    private void enqueue(Unit unit, BuildPlan plan) {
        if (builder != null && builder != unit) removeOwnPlans(builder);
        builder = unit;
        ownPlans.removeIf(old -> unit.plans.indexOf(old, true) < 0 && !controls.remembers(old));
        ownPlans.add(plan);
        unit.addBuild(plan);
    }

    private ActionResult cancel(Unit unit, GameAction.CancelPlan order) {
        for (int i = 0; i < unit.plans.size; i++) {
            BuildPlan plan = unit.plans.get(i);
            if (plan.x == order.x() && plan.y == order.y() && ownPlans.remove(plan)) {
                unit.plans.removeIndex(i);
                return ACCEPTED;
            }
        }
        return rejected(RejectReason.NOTHING_THERE);
    }

    private ActionResult mine(Unit unit, GameAction.Mine order) {
        Tile tile = Vars.world.tile(order.x(), order.y());
        if (tile == null) return rejected(RejectReason.OUT_OF_BOUNDS);
        if (!Vars.fogControl.isDiscovered(player.team(), order.x(), order.y())) {
            return rejected(RejectReason.HIDDEN_BY_FOG);
        }
        if (!unit.canMine() || !unit.validMine(tile, false)) return rejected(RejectReason.NOT_MINABLE);
        // Some floors, such as sand, are not minable by a player's click under the default controls.
        boolean byOverlay = tile.overlay().itemDrop != null;
        if ((byOverlay ? tile.overlay() : tile.floor()).playerUnmineable) return rejected(RejectReason.NOT_MINABLE);
        if (!unit.validMine(tile)) return rejected(RejectReason.OUT_OF_RANGE);
        if (!unit.acceptsItem(unit.getMineResult(tile))) return rejected(RejectReason.CARRYING_SOMETHING_ELSE);
        unit.mineTile = tile;
        ownMineTile = tile;
        return ACCEPTED;
    }

    /** What a player does by dragging the items of the unit onto the core. */
    private ActionResult deposit(Unit unit, GameAction.Deposit order) {
        Building core = Vars.world.build(order.x(), order.y());
        if (!(core instanceof CoreBuild) || unit.stack.amount <= 0) return rejected(RejectReason.NOTHING_THERE);
        if (core.team != player.team()) return rejected(RejectReason.NOT_OWNED);
        if (!player.within(core, Vars.itemTransferRange)) return rejected(RejectReason.OUT_OF_RANGE);
        if (core.acceptStack(unit.item(), unit.stack.amount, unit) <= 0) return rejected(RejectReason.DESTINATION_FULL);
        Call.transferInventory(player, core);
        return ACCEPTED;
    }

    private ActionResult configure(GameAction.Configure order) {
        Building building = Vars.world.build(order.x(), order.y());
        if (building == null) return rejected(RejectReason.NOTHING_THERE);
        if (building.inFogTo(player.team())) return rejected(RejectReason.HIDDEN_BY_FOG);
        if (building.team != player.team()) return rejected(RejectReason.NOT_OWNED);
        Item item = order.item() == null ? null : Vars.content.item(order.item());
        if (order.item() != null && item == null) return rejected(RejectReason.UNKNOWN_CONTENT);
        if (!building.block.configurable || !building.block.configurations.containsKey(Item.class)) {
            return rejected(RejectReason.NOT_CONFIGURABLE);
        }
        building.configure(item);
        return ACCEPTED;
    }

    /**
     * Connects a bridge or power node as a player does by tapping it and then the target. Tapping can also disconnect;
     * the agent never does that, so every case in which it would is answered here.
     */
    private ActionResult link(GameAction.Link order) {
        Building from = Vars.world.build(order.x(), order.y());
        Building to = Vars.world.build(order.targetX(), order.targetY());
        if (from == null || to == null) return rejected(RejectReason.NOTHING_THERE);
        if (from.inFogTo(player.team()) || to.inFogTo(player.team())) return rejected(RejectReason.HIDDEN_BY_FOG);
        if (from.team != player.team() || to.team != player.team()) return rejected(RejectReason.NOT_OWNED);
        if (from instanceof ItemBridgeBuild bridge && from.block instanceof ItemBridge block) {
            if (bridge.link == to.pos()) return ACCEPTED;
            // It leads somewhere else; the tap would take that connection away.
            if (block.linkValid(from.tile, Vars.world.tile(bridge.link))) return rejected(RejectReason.DUPLICATE);
            // Also refuses a target that already leads here, which the tap would turn around.
            if (!block.linkValid(from.tile, to.tile)) return rejected(RejectReason.INVALID_POSITION);
        } else if (from instanceof PowerNodeBuild && from.block instanceof PowerNode node) {
            if (from.power.links.contains(to.pos())) return ACCEPTED;
            // The game ignores a connection beyond the limit without saying so.
            if (!node.linkValid(from, to) || from.power.links.size >= node.maxNodes) {
                return rejected(RejectReason.INVALID_POSITION);
            }
        } else {
            return rejected(RejectReason.NOT_CONFIGURABLE);
        }
        from.configure(to.pos());
        return ACCEPTED;
    }

    private ActionResult research(GameAction.Research order) {
        Block block = Vars.content.block(order.block());
        if (block == null) return rejected(RejectReason.UNKNOWN_CONTENT);
        if (block.unlockedNowHost()) return rejected(RejectReason.DUPLICATE);
        TechNode node = block.techNode;
        if (!BlockCatalog.researchable(node)) return rejected(RejectReason.NOT_RESEARCHABLE);
        for (int i = 0; i < node.requirements.length; i++) {
            ItemStack price = node.requirements[i];
            int missing = price.amount - node.finishedRequirements[i].amount;
            if (player.core() == null || !player.core().items.has(price.item, missing)) {
                return rejected(RejectReason.INSUFFICIENT_ITEMS);
            }
        }
        boolean done = research.spend(node);
        observations.catalog.invalidate();
        return done ? ACCEPTED : rejected(RejectReason.UNSUPPORTED);
    }

    /**
     * The game's own placement test, which allows replacing in place; only units standing there are not held against.
     */
    @Override
    public List<Placement> findInvalid(List<Placement> placements) {
        List<Placement> invalid = new ArrayList<>();
        for (Placement placement : placements) {
            Block block = Vars.content.block(placement.block());
            if (block == null || !Build.validPlaceIgnoreUnits(block, player.team(), placement.x(), placement.y(),
                placement.rotation(), true, true)) invalid.add(placement);
        }
        return invalid;
    }
}
