package mark.core.planning;

import mark.core.contract.BlockSpec;

import java.util.ArrayList;
import java.util.List;

/**
 * A block to be built at a tile. The origin follows the game's convention for even sizes.
 *
 * @param linkX tile a bridge leads to, or {@link #NO_LINK}
 */
public record Placement(String block, int size, int x, int y, int rotation, boolean rotates, int linkX, int linkY) {
    public static final int NO_LINK = -1;

    public Placement(String block, int size, int x, int y, int rotation, boolean rotates) {
        this(block, size, x, y, rotation, rotates, NO_LINK, NO_LINK);
    }

    public static Placement of(BlockSpec spec, int x, int y, int rotation) {
        return new Placement(spec.name(), spec.size(), x, y, spec.rotates() ? rotation : 0, spec.rotates());
    }

    public Placement linkedTo(int tx, int ty) {
        return new Placement(block, size, x, y, rotation, rotates, tx, ty);
    }

    public Placement withoutLink() {
        return linkedTo(NO_LINK, NO_LINK);
    }

    public boolean linked() {
        return linkX != NO_LINK;
    }

    public int minX() {
        return x - BlockSpec.offset(size);
    }

    public int minY() {
        return y - BlockSpec.offset(size);
    }

    public boolean covers(int tx, int ty) {
        return tx >= minX() && ty >= minY() && tx < minX() + size && ty < minY() + size;
    }

    public boolean overlaps(Placement other) {
        return minX() < other.minX() + other.size && other.minX() < minX() + size
            && minY() < other.minY() + other.size && other.minY() < minY() + size;
    }

    /** Whether the tile shares an edge with this block (corners do not count). */
    public boolean touches(int tx, int ty) {
        boolean inColumns = tx >= minX() && tx < minX() + size;
        boolean inRows = ty >= minY() && ty < minY() + size;
        return inColumns && (ty == minY() - 1 || ty == minY() + size)
            || inRows && (tx == minX() - 1 || tx == minX() + size);
    }

    /** Indices of the covered tiles in a grid of the given width. */
    public List<Integer> tiles(int width) {
        List<Integer> tiles = new ArrayList<>(size * size);
        for (int dy = 0; dy < size; dy++) {
            for (int dx = 0; dx < size; dx++) {
                tiles.add(minX() + dx + (minY() + dy) * width);
            }
        }
        return tiles;
    }

    /** Centre of the block, in tiles. */
    public float centerX() {
        return minX() + (size - 1) / 2f;
    }

    public float centerY() {
        return minY() + (size - 1) / 2f;
    }
}
