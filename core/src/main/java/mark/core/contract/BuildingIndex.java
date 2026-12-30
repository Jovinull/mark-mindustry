package mark.core.contract;

import java.util.Collection;
import java.util.Iterator;
import java.util.NoSuchElementException;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;

/**
 * Immutable set of buildings, found by the tile of their origin.
 *
 * <p>The map is split in square chunks. Two snapshots share every chunk that did not change between them, so that the
 * cost of a snapshot follows what changed and not how much was built.
 */
public final class BuildingIndex implements Iterable<BuildingView> {
    private static final int SHIFT = 4;
    private static final int SIDE = 1 << SHIFT;
    private static final int MASK = SIDE - 1;

    private final int width;
    private final int height;
    private final int columns;
    /** Null for chunks without buildings. */
    private final BuildingView[][] chunks;
    private final int count;

    private BuildingIndex(int width, int height, BuildingView[][] chunks, int count) {
        this.width = width;
        this.height = height;
        this.columns = columns(width);
        this.chunks = chunks;
        this.count = count;
    }

    private static int columns(int tiles) {
        return (tiles + MASK) >> SHIFT;
    }

    public static BuildingIndex of(int width, int height, Collection<BuildingView> buildings) {
        Builder builder = new Builder(width, height);
        buildings.forEach(builder::put);
        return builder.snapshot();
    }

    /** The building whose origin is this tile, or null. */
    public BuildingView at(int x, int y) {
        if (x < 0 || y < 0 || x >= width || y >= height) return null;
        BuildingView[] chunk = chunks[(x >> SHIFT) + (y >> SHIFT) * columns];
        return chunk == null ? null : chunk[(x & MASK) + ((y & MASK) << SHIFT)];
    }

    public int size() {
        return count;
    }

    public Stream<BuildingView> stream() {
        return StreamSupport.stream(spliterator(), false);
    }

    @Override
    public Iterator<BuildingView> iterator() {
        return new Iterator<>() {
            private int chunk;
            private int slot = -1;
            private BuildingView next = advance();

            private BuildingView advance() {
                while (chunk < chunks.length) {
                    BuildingView[] current = chunks[chunk];
                    if (current != null) {
                        while (++slot < current.length) {
                            if (current[slot] != null) return current[slot];
                        }
                    }
                    slot = -1;
                    chunk++;
                }
                return null;
            }

            @Override
            public boolean hasNext() {
                return next != null;
            }

            @Override
            public BuildingView next() {
                if (next == null) throw new NoSuchElementException();
                BuildingView result = next;
                next = advance();
                return result;
            }
        };
    }

    /** Mutable counterpart that hands out snapshots. A chunk is copied only when it changes after being shared. */
    public static final class Builder {
        private final int width;
        private final int height;
        private final int columns;
        private final BuildingView[][] chunks;
        private final boolean[] shared;
        private final int[] occupied;
        private int count;
        private BuildingIndex last;

        public Builder(int width, int height) {
            this.width = width;
            this.height = height;
            this.columns = columns(width);
            this.chunks = new BuildingView[columns * columns(height)][];
            this.shared = new boolean[chunks.length];
            this.occupied = new int[chunks.length];
        }

        public BuildingView at(int x, int y) {
            BuildingView[] chunk = chunks[(x >> SHIFT) + (y >> SHIFT) * columns];
            return chunk == null ? null : chunk[(x & MASK) + ((y & MASK) << SHIFT)];
        }

        public void put(BuildingView building) {
            set(building.x(), building.y(), building);
        }

        public void remove(int x, int y) {
            set(x, y, null);
        }

        private void set(int x, int y, BuildingView building) {
            int id = (x >> SHIFT) + (y >> SHIFT) * columns;
            int slot = (x & MASK) + ((y & MASK) << SHIFT);
            BuildingView old = chunks[id] == null ? null : chunks[id][slot];
            if (building == null ? old == null : building.equals(old)) return;
            if (chunks[id] == null) chunks[id] = new BuildingView[SIDE * SIDE];
            else if (shared[id]) chunks[id] = chunks[id].clone();
            shared[id] = false;
            chunks[id][slot] = building;
            int change = (building == null ? 0 : 1) - (old == null ? 0 : 1);
            count += change;
            occupied[id] += change;
            if (occupied[id] == 0) chunks[id] = null;
            last = null;
        }

        /** The current content. Costs nothing when nothing changed since the previous call. */
        public BuildingIndex snapshot() {
            if (last == null) {
                java.util.Arrays.fill(shared, true);
                last = new BuildingIndex(width, height, chunks.clone(), count);
            }
            return last;
        }
    }
}
