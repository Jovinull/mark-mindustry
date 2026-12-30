package mark.core.contract;

import java.util.Arrays;

/**
 * Immutable tile grid as known by the agent's team. Tiles that the fog of war hides carry no information at all:
 * neither {@link #KNOWN} nor ore.
 */
public final class Terrain {
    /** The team has discovered this tile. */
    public static final int KNOWN = 1;
    /** The floor accepts buildings (not deep, not a void, not in the map's dark border). */
    public static final int FLOOR_OK = 1 << 1;
    /** No block, or only a prop the game removes when something is placed over it. */
    public static final int FREE = 1 << 2;
    /** No block at all. */
    public static final int EMPTY = 1 << 3;
    /** A player unit may mine the ore of this tile by hand. */
    public static final int HAND_MINABLE = 1 << 4;

    /** Value of {@link #ore} for tiles without ore. */
    public static final int NO_ORE = -1;

    /** Deltas of the four rotations, in the game's order: right, up, left, down. */
    public static final int[] DX = {1, 0, -1, 0};
    public static final int[] DY = {0, 1, 0, -1};

    private static final int BUILDABLE = KNOWN | FLOOR_OK | FREE;

    public final int width;
    public final int height;
    /** Changes every time any tile changes. */
    public final long version;
    private final byte[] flags;
    private final byte[] ore;
    /** Tiles of every ore, grouped by item; the same for every terrain with the same ore. */
    private volatile int[][] deposits;

    /** Takes ownership of the arrays; callers must not modify them afterwards. */
    public Terrain(int width, int height, long version, byte[] flags, byte[] ore) {
        if (flags.length != width * height || ore.length != width * height) {
            throw new IllegalArgumentException("grid size mismatch");
        }
        this.width = width;
        this.height = height;
        this.version = version;
        this.flags = flags;
        this.ore = ore;
    }

    public boolean inside(int x, int y) {
        return x >= 0 && y >= 0 && x < width && y < height;
    }

    public int index(int x, int y) {
        return x + y * width;
    }

    public int size() {
        return flags.length;
    }

    public boolean has(int index, int mask) {
        return (flags[index] & mask) == mask;
    }

    public boolean has(int x, int y, int mask) {
        return inside(x, y) && has(index(x, y), mask);
    }

    public boolean known(int x, int y) {
        return has(x, y, KNOWN);
    }

    public boolean buildable(int x, int y) {
        return has(x, y, BUILDABLE);
    }

    public boolean buildable(int index) {
        return has(index, BUILDABLE);
    }

    /** Item index of the ore at a tile, or {@link #NO_ORE}. */
    public int ore(int x, int y) {
        return inside(x, y) ? ore[index(x, y)] : NO_ORE;
    }

    public int ore(int index) {
        return ore[index];
    }

    /** Every tile with ore of an item, in ascending order. The array is shared and must not be changed. */
    public int[] deposits(int item) {
        int[][] all = deposits;
        if (all == null) {
            int[] count = new int[Byte.MAX_VALUE + 1];
            for (byte one : ore) if (one >= 0) count[one]++;
            all = new int[count.length][];
            for (int i = 0; i < all.length; i++) {
                all[i] = new int[count[i]];
                count[i] = 0;
            }
            for (int tile = 0; tile < ore.length; tile++) if (ore[tile] >= 0) all[ore[tile]][count[ore[tile]]++] = tile;
            deposits = all;
        }
        return all[item];
    }

    /**
     * The terrain after something may have changed. What stayed the same is shared, and when nothing changed this very
     * object is returned, so that whatever was derived from it can be recognised as still valid. Takes ownership of the
     * arrays.
     */
    public Terrain changedTo(byte[] nextFlags, byte[] nextOre) {
        boolean sameOre = Arrays.equals(ore, nextOre);
        if (sameOre && Arrays.equals(flags, nextFlags)) return this;
        Terrain next = new Terrain(width, height, version + 1, nextFlags, sameOre ? ore : nextOre);
        if (sameOre) next.deposits = deposits;
        return next;
    }

    private Terrain with(byte[] changed) {
        Terrain copy = new Terrain(width, height, version, changed, ore);
        copy.deposits = deposits;
        return copy;
    }

    /** A terrain whose tiles in {@code blocked} (tile indices) can no longer be built on. */
    public Terrain withBlocked(Iterable<Integer> blocked) {
        byte[] copy = flags.clone();
        for (int index : blocked) {
            copy[index] &= ~(FREE | EMPTY);
        }
        return with(copy);
    }

    /** A terrain whose tiles in {@code freed} (tile indices) count as free. */
    public Terrain withFreed(Iterable<Integer> freed) {
        byte[] copy = flags.clone();
        for (int index : freed) {
            copy[index] |= FREE;
        }
        return with(copy);
    }
}
