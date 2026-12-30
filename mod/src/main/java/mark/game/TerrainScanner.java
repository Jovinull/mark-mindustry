package mark.game;

import arc.Events;
import arc.func.Cons;
import arc.struct.Bits;
import arc.util.Disposable;
import mark.core.contract.Terrain;
import mindustry.Vars;
import mindustry.content.Blocks;
import mindustry.game.EventType.TileChangeEvent;
import mindustry.game.EventType.TileFloorChangeEvent;
import mindustry.game.EventType.TileOverlayChangeEvent;
import mindustry.game.EventType.WorldLoadEvent;
import mindustry.game.Team;
import mindustry.type.Item;
import mindustry.world.Tile;

/**
 * Keeps the terrain grid up to date. The whole map is read once; afterwards only the tiles the game reports as changed
 * are read again. Snapshots are shared until something changes.
 */
final class TerrainScanner implements Disposable {
    private byte[] flags = {};
    private byte[] ore = {};
    private boolean stale = true;
    private boolean dirty = true;
    private Terrain snapshot;

    private final Cons<TileChangeEvent> onTile = e -> changed(e.tile);
    private final Cons<TileFloorChangeEvent> onFloor = e -> changed(e.tile);
    private final Cons<TileOverlayChangeEvent> onOverlay = e -> changed(e.tile);
    private final Cons<WorldLoadEvent> onWorld = e -> stale = true;

    TerrainScanner() {
        Events.on(TileChangeEvent.class, onTile);
        Events.on(TileFloorChangeEvent.class, onFloor);
        Events.on(TileOverlayChangeEvent.class, onOverlay);
        Events.on(WorldLoadEvent.class, onWorld);
    }

    @Override
    public void dispose() {
        Events.remove(TileChangeEvent.class, onTile);
        Events.remove(TileFloorChangeEvent.class, onFloor);
        Events.remove(TileOverlayChangeEvent.class, onOverlay);
        Events.remove(WorldLoadEvent.class, onWorld);
    }

    private void changed(Tile tile) {
        if (stale) return;
        if (Vars.world.isGenerating() || Vars.world.width() * Vars.world.height() != flags.length) {
            stale = true;
            return;
        }
        // Only the origin of a large block reports the change.
        tile.getLinkedTiles(this::read);
        read(tile);
        dirty = true;
    }

    private void read(Tile tile) {
        int index = tile.array();
        int value = 0;
        if (tile.floor().placeableOn && !tile.floor().isDeep() && Vars.world.getDarkness(tile.x, tile.y) < 3) {
            value |= Terrain.FLOOR_OK;
        }
        if (tile.block() == Blocks.air) value |= Terrain.FREE | Terrain.EMPTY;
        else if (tile.block().alwaysReplace) value |= Terrain.FREE;
        boolean byOverlay = tile.overlay().itemDrop != null;
        if (!(byOverlay ? tile.overlay() : tile.floor()).playerUnmineable) value |= Terrain.HAND_MINABLE;
        flags[index] = (byte) value;
        Item drop = tile.block().isStatic() ? null : tile.drop();
        ore[index] = (byte) (drop == null ? Terrain.NO_ORE : drop.id);
    }

    /** The terrain as {@code team} knows it. */
    Terrain snapshot(Team team) {
        int width = Vars.world.width();
        int height = Vars.world.height();
        if (stale || flags.length != width * height) {
            flags = new byte[width * height];
            ore = new byte[width * height];
            Vars.world.tiles.eachTile(this::read);
            stale = false;
            dirty = true;
        }
        boolean fog = Vars.state.rules.fog;
        if (!dirty && !fog && snapshot != null) return snapshot;
        dirty = false;
        byte[] knownFlags = flags.clone();
        byte[] knownOre = ore.clone();
        if (fog) {
            hide(team, knownFlags, knownOre);
        } else {
            for (int i = 0; i < knownFlags.length; i++) knownFlags[i] |= Terrain.KNOWN;
        }
        boolean comparable = snapshot != null && snapshot.width == width && snapshot.height == height;
        snapshot = comparable ? snapshot.changedTo(knownFlags, knownOre) : new Terrain(width, height, 1, knownFlags, knownOre);
        return snapshot;
    }

    private void hide(Team team, byte[] knownFlags, byte[] knownOre) {
        Bits discovered = Vars.state.rules.staticFog ? Vars.fogControl.getDiscovered(team) : null;
        for (int i = 0; i < knownFlags.length; i++) {
            if (Vars.state.rules.staticFog && (discovered == null || !discovered.get(i))) {
                knownFlags[i] = 0;
                knownOre[i] = Terrain.NO_ORE;
                continue;
            }
            knownFlags[i] |= Terrain.KNOWN;
            // A building the fog hides must not betray itself through the tiles it occupies.
            Tile tile = Vars.world.tiles.geti(i);
            if (tile.build != null && tile.team() != team && tile.build.inFogTo(team)) {
                knownFlags[i] |= Terrain.FREE | Terrain.EMPTY;
            }
        }
    }
}
