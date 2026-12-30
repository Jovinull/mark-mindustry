package mark.game;

import arc.Events;
import arc.func.Cons;
import arc.struct.IntIntMap;
import arc.struct.IntSeq;
import arc.struct.IntSet;
import arc.util.Disposable;
import mark.core.contract.BuildingIndex;
import mark.core.contract.BuildingView;
import mark.core.contract.PowerGridView;
import mindustry.Vars;
import mindustry.game.EventType.BlockBuildBeginEvent;
import mindustry.game.EventType.BlockBuildEndEvent;
import mindustry.game.EventType.BuildRotateEvent;
import mindustry.game.EventType.BuildTeamChangeEvent;
import mindustry.game.EventType.ConfigEvent;
import mindustry.game.EventType.TileChangeEvent;
import mindustry.game.EventType.WorldLoadEvent;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.world.Tile;
import mindustry.world.blocks.ConstructBlock.ConstructBuild;
import mindustry.world.blocks.distribution.ItemBridge.ItemBridgeBuild;
import mindustry.world.blocks.power.PowerGraph;
import mindustry.world.blocks.power.PowerNode.PowerNodeBuild;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Keeps the agent's view of the buildings up to date without reading them all at every observation.
 *
 * <p>Read at every observation: what the game reported as changed (and the belts beside it), construction sites, the
 * team's own machines and the last block of each of its belts. Connections and power grids of its own buildings are
 * compared, because they change without any event. Everything else is read in turns, so that each building is seen
 * again within {@link #ROTATION} observations. The cost therefore does not grow with the length of the belts.
 *
 * <p>Exact at every observation: which buildings stand in plain sight and where, their rotation, team, construction,
 * connections and grid, what own machines are doing, and what the ends of own belts carry. May be that many
 * observations old: health and stored items of everything else, including the middle of a belt, and what the fog hides
 * or reveals.
 */
final class BuildingWatcher implements Disposable {
    /** Observations within which every building is read again. */
    static final int ROTATION = 60;

    /** Every building standing, seen or not, by tile index. */
    private final Positions all = new Positions();
    private final Positions sites = new Positions();
    private final Positions machines = new Positions();
    /** Own belt blocks that hand over to something that is not a belt; arrival of a line is judged there. */
    private final Positions ends = new Positions();
    /** Own bridges and power nodes. */
    private final Positions wired = new Positions();
    /** Own buildings that are part of a power grid. */
    private final Positions powered = new Positions();
    private final IntSet dirty = new IntSet();
    private BuildingIndex.Builder index;
    private Team team;
    private int width;
    private int height;
    private boolean stale = true;

    private final Cons<TileChangeEvent> onTile = e -> changed(e.tile);
    private final Cons<BuildTeamChangeEvent> onTeam = e -> changed(e.build.tile);
    private final Cons<BuildRotateEvent> onRotate = e -> changed(e.build.tile);
    private final Cons<BlockBuildBeginEvent> onBegin = e -> changed(e.tile);
    private final Cons<BlockBuildEndEvent> onEnd = e -> changed(e.tile);
    private final Cons<ConfigEvent> onConfig = e -> changed(e.tile.tile);
    private final Cons<WorldLoadEvent> onWorld = e -> stale = true;

    BuildingWatcher() {
        Events.on(TileChangeEvent.class, onTile);
        Events.on(BuildTeamChangeEvent.class, onTeam);
        Events.on(BuildRotateEvent.class, onRotate);
        Events.on(BlockBuildBeginEvent.class, onBegin);
        Events.on(BlockBuildEndEvent.class, onEnd);
        Events.on(ConfigEvent.class, onConfig);
        Events.on(WorldLoadEvent.class, onWorld);
    }

    @Override
    public void dispose() {
        Events.remove(TileChangeEvent.class, onTile);
        Events.remove(BuildTeamChangeEvent.class, onTeam);
        Events.remove(BuildRotateEvent.class, onRotate);
        Events.remove(BlockBuildBeginEvent.class, onBegin);
        Events.remove(BlockBuildEndEvent.class, onEnd);
        Events.remove(ConfigEvent.class, onConfig);
        Events.remove(WorldLoadEvent.class, onWorld);
    }

    private void changed(Tile tile) {
        if (!stale && tile != null && tile.x >= 0 && tile.y >= 0 && tile.x < width && tile.y < height) {
            dirty.add(tile.x + tile.y * width);
        }
    }

    /** The buildings as {@code viewer} knows them now. */
    BuildingIndex update(Team viewer) {
        if (stale || viewer != team || width != Vars.world.width() || height != Vars.world.height()) {
            reset(viewer);
            return index.snapshot();
        }
        dirty.each(this::readChange);
        dirty.clear();
        // Backwards, because reading a building may drop it from the set.
        for (int i = sites.size() - 1; i >= 0; i--) read(sites.get(i));
        for (int i = machines.size() - 1; i >= 0; i--) read(machines.get(i));
        for (int i = ends.size() - 1; i >= 0; i--) read(ends.get(i));
        for (int i = wired.size() - 1; i >= 0; i--) {
            int position = wired.get(i);
            Building building = Vars.world.tiles.geti(position).build;
            BuildingView seen = seen(position);
            if (seen == null || building == null || !seen.links().equals(BuildingViews.links(building))) read(position);
        }
        for (int i = powered.size() - 1; i >= 0; i--) {
            int position = powered.get(i);
            Building building = Vars.world.tiles.geti(position).build;
            BuildingView seen = seen(position);
            if (seen == null || building == null || seen.grid() != BuildingViews.grid(building)) read(position);
        }
        for (int turns = (all.size() + ROTATION - 1) / ROTATION; turns > 0 && all.size() > 0; turns--) read(all.next());
        return index.snapshot();
    }

    /**
     * Reads the whole map anew, sharing nothing with the incremental view. It is the reference the incremental view is
     * tested against.
     */
    BuildingIndex fullScan(Team viewer) {
        BuildingIndex.Builder full = new BuildingIndex.Builder(Vars.world.width(), Vars.world.height());
        Vars.world.tiles.eachTile(tile -> {
            Building building = tile.build;
            if (building != null && building.tile == tile && visible(building, viewer)) {
                full.put(BuildingViews.view(building, viewer));
            }
        });
        return full.snapshot();
    }

    /** The power grids of the team's own buildings, as of the last {@link #update}. */
    List<PowerGridView> grids() {
        List<PowerGridView> views = new ArrayList<>();
        IntSet listed = new IntSet();
        for (int i = 0; i < powered.size(); i++) {
            Building building = Vars.world.tiles.geti(powered.get(i)).build;
            if (building == null || building.power == null || !listed.add(building.power.graph.getID())) continue;
            PowerGraph graph = building.power.graph;
            views.add(new PowerGridView(graph.getID(), graph.getPowerProduced() * 60, graph.getPowerNeeded() * 60,
                graph.getBatteryStored(), graph.getTotalBatteryCapacity(), graph.getSatisfaction()));
        }
        views.sort(Comparator.comparingInt(PowerGridView::id));
        return views;
    }

    private static boolean visible(Building building, Team viewer) {
        return building.team == viewer || !building.inFogTo(viewer);
    }

    private void reset(Team viewer) {
        team = viewer;
        width = Vars.world.width();
        height = Vars.world.height();
        index = new BuildingIndex.Builder(width, height);
        all.clear();
        sites.clear();
        machines.clear();
        ends.clear();
        wired.clear();
        powered.clear();
        dirty.clear();
        stale = false;
        Vars.world.tiles.eachTile(tile -> {
            if (tile.build != null && tile.build.tile == tile) read(tile.array());
        });
    }

    private BuildingView seen(int position) {
        return index.at(position % width, position / width);
    }

    /** What stands beside a change may start or stop being the end of a belt because of it. */
    private void readChange(int position) {
        read(position);
        Tile tile = Vars.world.tiles.geti(position);
        // Every tile a block leaves or takes is reported, so the belt that fed this one is among its four sides.
        for (int side = 0; side < 4; side++) {
            Building beside = tile.nearbyBuild(side);
            if (beside != null && beside.team == team && BuildingViews.transport(beside)) read(beside.tile.array());
        }
    }

    private void read(int position) {
        Tile tile = Vars.world.tiles.geti(position);
        Building building = tile.build;
        boolean stands = building != null && building.tile == tile;
        boolean own = stands && building.team == team;
        all.set(position, stands);
        sites.set(position, stands && building instanceof ConstructBuild);
        machines.set(position, own && BuildingViews.machine(building));
        ends.set(position, own && BuildingViews.lineEnd(building));
        wired.set(position, own && (building instanceof ItemBridgeBuild || building instanceof PowerNodeBuild));
        powered.set(position, own && building.power != null);
        if (stands && visible(building, team)) index.put(BuildingViews.view(building, team));
        else index.remove(tile.x, tile.y);
    }

    /** Set of tile indices that can be walked by number, or a few at a time in turns. */
    private static final class Positions {
        private final IntSeq items = new IntSeq();
        private final IntIntMap slots = new IntIntMap();
        /** Where the current turn is. */
        private int cursor;

        int size() {
            return items.size;
        }

        int get(int slot) {
            return items.get(slot);
        }

        void set(int position, boolean present) {
            int slot = slots.get(position, -1);
            if (present && slot < 0) {
                slots.put(position, items.size);
                items.add(position);
            } else if (!present && slot >= 0) {
                remove(position, slot);
            }
        }

        private void remove(int position, int slot) {
            slots.remove(position);
            // Those still waiting for their turn stay after the cursor, so that none is skipped.
            if (slot < cursor) {
                cursor--;
                move(cursor, slot);
                slot = cursor;
            }
            move(items.size - 1, slot);
            items.size--;
        }

        private void move(int from, int to) {
            if (from == to) return;
            int position = items.get(from);
            items.set(to, position);
            slots.put(position, to);
        }

        /** The next in turn; the set must not be empty. */
        int next() {
            if (cursor >= items.size) cursor = 0;
            return items.get(cursor++);
        }

        void clear() {
            items.clear();
            slots.clear();
            cursor = 0;
        }
    }
}
