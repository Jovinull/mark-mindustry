package mark.core.planning;

import mark.core.contract.BlockSpec;
import mark.core.contract.CoreView;

/** A square of tiles that receives items: a core or a machine. */
public record Area(int minX, int minY, int size) {
    public static Area of(CoreView core) {
        return new Area(core.minX(), core.minY(), core.size());
    }

    public static Area of(Placement placement) {
        return new Area(placement.minX(), placement.minY(), placement.size());
    }

    public boolean covers(int x, int y) {
        return x >= minX && y >= minY && x < minX + size && y < minY + size;
    }

    /** Whether the tile shares an edge with the area (corners do not count). */
    public boolean touches(int x, int y) {
        boolean inColumns = x >= minX && x < minX + size;
        boolean inRows = y >= minY && y < minY + size;
        return inColumns && (y == minY - 1 || y == minY + size) || inRows && (x == minX - 1 || x == minX + size);
    }

    /** Whether some tile of the placement shares an edge with the area. */
    public boolean touches(Placement placement) {
        for (int dy = 0; dy < placement.size(); dy++) {
            for (int dx = 0; dx < placement.size(); dx++) {
                if (touches(placement.minX() + dx, placement.minY() + dy)) return true;
            }
        }
        return false;
    }

    /** Tile the game considers the position of a building that covers this area. */
    public int originX() {
        return minX + BlockSpec.offset(size);
    }

    public int originY() {
        return minY + BlockSpec.offset(size);
    }

    public double centerX() {
        return minX + (size - 1) / 2.0;
    }

    public double centerY() {
        return minY + (size - 1) / 2.0;
    }
}
