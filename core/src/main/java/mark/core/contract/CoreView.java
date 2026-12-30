package mark.core.contract;

/** A core of the agent's team. Coordinates are tiles. */
public record CoreView(int x, int y, int size, String block) {
    public int minX() {
        return x - BlockSpec.offset(size);
    }

    public int minY() {
        return y - BlockSpec.offset(size);
    }

    public boolean covers(int tx, int ty) {
        return tx >= minX() && ty >= minY() && tx < minX() + size && ty < minY() + size;
    }
}
