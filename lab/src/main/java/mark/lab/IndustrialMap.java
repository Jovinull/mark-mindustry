package mark.lab;

import arc.struct.StringMap;
import arc.util.noise.Simplex;
import mindustry.Vars;
import mindustry.content.Blocks;
import mindustry.content.Items;
import mindustry.game.Rules;
import mindustry.game.Team;
import mindustry.maps.Map;
import mindustry.type.ItemStack;
import mindustry.world.Block;
import mindustry.world.Tile;
import mindustry.world.Tiles;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Random;
import java.util.Set;

/**
 * A map for the industrial phase, drawn from a family and a seed: copper, lead, sand, coal and sometimes titanium around
 * a small core, under the ordinary rules of the game. A drawing whose resources cannot be reached is thrown away and the
 * next one is tried, always in the same order, so that the same seed always gives the same map.
 */
public final class IndustrialMap implements Scenario {
    private static final int CORE_CLEARING = 6;
    private static final int MARGIN = 7;
    private static final int ATTEMPTS = 200;

    private final Family family;
    private final long seed;
    private Drawing drawing;

    public IndustrialMap(Family family, long seed) {
        this.family = family;
        this.seed = seed;
    }

    /** The scenario with this name, as given by {@link #name()}. */
    public static IndustrialMap named(String name) {
        int dash = name.lastIndexOf('-');
        return new IndustrialMap(Family.valueOf(name.substring(0, dash).toUpperCase(java.util.Locale.ROOT)),
            Long.parseLong(name.substring(dash + 1)));
    }

    public Family family() {
        return family;
    }

    @Override
    public String name() {
        return family.name().toLowerCase(java.util.Locale.ROOT) + "-" + seed;
    }

    @Override
    public long seed() {
        return seed;
    }

    @Override
    public void start(LabGame game) {
        Drawing map = drawing();
        // A map that does not say which filters it has gets the default ones when it is opened, with ores of their own.
        Vars.state.map = new Map(StringMap.of("name", name(), "genfilters", "{}"));
        Vars.state.rules = new Rules();
        Vars.state.rules.waves = false;
        Vars.state.rules.canGameOver = false;
        Vars.state.rules.loadout = ItemStack.list(Items.copper, map.copper, Items.lead, map.lead);
        Vars.world.loadGenerator(map.size, map.size, map::copy);
        game.play();
    }

    /** SHA-256 of everything that defines the map. */
    public String digest() {
        return drawing().digest();
    }

    private Drawing drawing() {
        for (int attempt = 0; drawing == null; attempt++) {
            if (attempt == ATTEMPTS) throw new IllegalStateException("no usable drawing for " + name());
            Drawing candidate = new Drawing(new Random((seed * 0x9E3779B97F4A7C15L) ^ (family.ordinal() * 0xC2B2AE3D27D4EB4FL)
                ^ (attempt * 0x165667B19E3779F9L)));
            if (candidate.usable()) drawing = candidate;
        }
        return drawing;
    }

    /** A piece of the older base. */
    private record Piece(Block block, int x, int y, int rotation) {
    }

    private record Field(int x, int y, int radius) {
    }

    private final class Drawing {
        private static final int[] DX = {1, 0, -1, 0};
        private static final int[] DY = {0, 1, 0, -1};

        final Random random;
        final int size;
        final int copper;
        final int lead;
        final int coreX;
        final int coreY;
        private final Block[] floor;
        private final Block[] overlay;
        private final Block[] wall;
        private final List<Piece> ruins = new ArrayList<>();
        private final List<Block> wanted = new ArrayList<>(List.of(Blocks.oreCopper, Blocks.oreLead, Blocks.sand,
            Blocks.oreCoal));

        Drawing(Random random) {
            this.random = random;
            this.size = switch (family) {
                case FAR, ENERGY -> between(130, 160);
                case NEAR, SCARCE, DAMAGED -> between(80, 110);
                default -> between(100, 130);
            };
            this.copper = family == Family.SCARCE ? between(60, 120) : between(150, 300);
            this.lead = family == Family.SCARCE ? 0 : between(0, 100);
            this.coreX = between(size * 2 / 5, size * 3 / 5);
            this.coreY = between(size * 2 / 5, size * 3 / 5);
            this.floor = new Block[size * size];
            this.overlay = new Block[size * size];
            this.wall = new Block[size * size];
            ground();
            if (family == Family.NARROW) chamber();
            if (family == Family.REGIONS) regions();
            resources();
            clearCore();
        }

        private int between(int low, int high) {
            return low + random.nextInt(high - low + 1);
        }

        private void ground() {
            double rock = switch (family) {
                case NEAR, DAMAGED -> 0.05 + random.nextDouble() * 0.15;
                case OBSTACLES -> 0.32 + random.nextDouble() * 0.12;
                default -> 0.1 + random.nextDouble() * 0.2;
            };
            double depth = family == Family.OBSTACLES ? 0.72 : 0.85;
            int noise = random.nextInt(1 << 20);
            for (int y = 0; y < size; y++) {
                for (int x = 0; x < size; x++) {
                    int tile = x + y * size;
                    boolean water = Simplex.noise2d(noise + 1, 2, 0.5, 1 / 22.0, x, y) > depth;
                    floor[tile] = water ? Blocks.deepwater : Blocks.stone;
                    overlay[tile] = Blocks.air;
                    wall[tile] = Blocks.air;
                    if (water) continue;
                    if (Simplex.noise2d(noise, 3, 0.5, 1 / 14.0, x, y) > 1 - rock) wall[tile] = Blocks.stoneWall;
                    else if (random.nextInt(80) == 0) wall[tile] = Blocks.boulder;
                }
            }
        }

        /** A thick wall around the core, with two or three exits two or three tiles wide. */
        private void chamber() {
            int radius = between(10, 14);
            int exits = between(2, 3);
            double turn = random.nextDouble() * Math.PI * 2;
            double half = between(2, 3) / 2.0;
            for (int y = 0; y < size; y++) {
                for (int x = 0; x < size; x++) {
                    double dx = x - coreX;
                    double dy = y - coreY;
                    double distance = Math.hypot(dx, dy);
                    if (distance < radius || distance > radius + 3) continue;
                    boolean exit = false;
                    for (int i = 0; i < exits; i++) {
                        double angle = turn + Math.PI * 2 * i / exits;
                        double along = dx * Math.cos(angle) + dy * Math.sin(angle);
                        double across = Math.abs(dx * Math.sin(angle) - dy * Math.cos(angle));
                        exit |= along > 0 && across <= half;
                    }
                    int tile = x + y * size;
                    floor[tile] = Blocks.stone;
                    wall[tile] = exit ? Blocks.air : Blocks.stoneWall;
                }
            }
        }

        /** Bands of water and rock from side to side, each with one or two passages. */
        private void regions() {
            band(true, coreX + (random.nextBoolean() ? 1 : -1) * between(11, 18));
            band(false, coreY + (random.nextBoolean() ? 1 : -1) * between(11, 18));
            if (random.nextBoolean()) band(true, coreX + (random.nextBoolean() ? 1 : -1) * between(24, 32));
        }

        private void band(boolean vertical, int position) {
            int thickness = between(2, 5);
            Block barrier = random.nextBoolean() ? Blocks.deepwater : Blocks.stoneWall;
            int[] passages = {random.nextInt(size), random.nextBoolean() ? random.nextInt(size) : -100};
            int width = between(3, 5);
            for (int along = 0; along < size; along++) {
                boolean passage = false;
                for (int at : passages) passage |= Math.abs(along - at) <= width / 2;
                for (int i = 0; i < thickness; i++) {
                    int across = position + i;
                    if (across < 0 || across >= size) continue;
                    int tile = vertical ? across + along * size : along + across * size;
                    floor[tile] = !passage && barrier == Blocks.deepwater ? Blocks.deepwater : Blocks.stone;
                    wall[tile] = !passage && barrier == Blocks.stoneWall ? Blocks.stoneWall : Blocks.air;
                }
            }
        }

        private void resources() {
            double turn = random.nextDouble() * Math.PI * 2;
            double quarter = Math.PI / 2;
            switch (family) {
                case NEAR, DAMAGED -> around(turn, 11, 19, 4, 6);
                case FAR -> around(turn, 30, 48, 4, 6);
                case OBSTACLES, NARROW -> around(turn, 18, 30, 4, 6);
                case REGIONS -> around(turn, 20, 34, 4, 6);
                case SCARCE -> {
                    around(turn, 12, 22, 2, 3);
                    around(turn + quarter / 2, 18, 34, 2, 3);
                }
                case CROSSING -> {
                    double side = turn + quarter * (1 + random.nextDouble());
                    field(Blocks.oreCopper, turn, between(12, 16), between(3, 5));
                    field(Blocks.oreLead, side, between(12, 16), between(3, 5));
                    field(Blocks.sand, turn + (random.nextDouble() - 0.5) * 0.5, between(26, 34), between(4, 6));
                    field(Blocks.oreCoal, side + (random.nextDouble() - 0.5) * 0.5, between(26, 34), between(4, 6));
                }
                case ENERGY -> {
                    field(Blocks.oreCopper, turn, between(12, 20), between(4, 6));
                    field(Blocks.oreLead, turn + quarter, between(12, 20), between(4, 6));
                    field(Blocks.sand, turn + 2 * quarter, between(14, 24), between(4, 6));
                    field(Blocks.oreCoal, turn + 3 * quarter, between(30, 45), 3);
                }
            }
            if (random.nextBoolean()) {
                wanted.add(Blocks.oreTitanium);
                field(Blocks.oreTitanium, turn + quarter * random.nextDouble() * 4, between(22, 36), between(3, 5));
            }
            if (family == Family.DAMAGED) olderBase();
        }

        /** The four basic resources in four directions, in random order. */
        private void around(double turn, int near, int far, int small, int large) {
            List<Block> order = new ArrayList<>(List.of(Blocks.oreCopper, Blocks.oreLead, Blocks.sand, Blocks.oreCoal));
            java.util.Collections.shuffle(order, random);
            for (int i = 0; i < 4; i++) {
                double angle = turn + Math.PI / 2 * i + (random.nextDouble() - 0.5) * 0.7;
                field(order.get(i), angle, between(near, far), between(small, large));
            }
        }

        private final List<Field> fields = new ArrayList<>();

        private void field(Block ore, double angle, int distance, int radius) {
            int x = clamp(coreX + (int) Math.round(Math.cos(angle) * distance));
            int y = clamp(coreY + (int) Math.round(Math.sin(angle) * distance));
            fields.add(new Field(x, y, radius));
            for (int dy = -radius; dy <= radius; dy++) {
                for (int dx = -radius; dx <= radius; dx++) {
                    if (Math.hypot(dx, dy) > radius * (0.65 + random.nextDouble() * 0.35)) continue;
                    int tile = x + dx + (y + dy) * size;
                    if (floor[tile] == Blocks.deepwater || overlay[tile] != Blocks.air || floor[tile] == Blocks.sand) continue;
                    if (ore == Blocks.sand) floor[tile] = Blocks.sand;
                    else overlay[tile] = ore;
                }
            }
        }

        private int clamp(int value) {
            return Math.max(MARGIN, Math.min(size - MARGIN - 1, value));
        }

        /**
         * Two mining lines as a hasty player would have built them, after an attack: each lost at random between a
         * quarter and two thirds of its pieces.
         */
        private void olderBase() {
            Set<Integer> taken = new HashSet<>();
            for (int i = 0; i < 2; i++) {
                List<Piece> line = line(fields.get(random.nextInt(4)));
                double lost = 0.25 + random.nextDouble() * 0.4;
                for (Piece piece : line) {
                    List<Integer> tiles = tiles(piece);
                    if (random.nextDouble() < lost || tiles.stream().anyMatch(taken::contains)) continue;
                    taken.addAll(tiles);
                    ruins.add(piece);
                }
            }
        }

        private List<Integer> tiles(Piece piece) {
            List<Integer> tiles = new ArrayList<>();
            for (int dx = 0; dx < piece.block.size; dx++) {
                for (int dy = 0; dy < piece.block.size; dy++) tiles.add(piece.x + dx + (piece.y + dy) * size);
            }
            return tiles;
        }

        /** A belt with one corner from the middle of the field to the core, with drills on both sides. */
        private List<Piece> line(Field field) {
            List<Piece> pieces = new ArrayList<>();
            int x = field.x;
            int y = field.y;
            int stepX = Integer.signum(coreX - x);
            int stepY = Integer.signum(coreY - y);
            int length = 0;
            while (x != coreX && Math.abs(x - coreX) + Math.abs(y - coreY) > 2) {
                belt(pieces, x, y, stepX > 0 ? 0 : 2, length++);
                x += stepX;
            }
            while (Math.abs(y - coreY) > 1) {
                belt(pieces, x, y, stepY > 0 ? 1 : 3, length++);
                y += stepY;
            }
            return pieces;
        }

        private void belt(List<Piece> pieces, int x, int y, int rotation, int position) {
            open(x, y);
            pieces.add(new Piece(Blocks.conveyor, x, y, rotation));
            if (position > 5 || position % 2 == 1) return;
            // A drill of two by two covers its origin and the tiles above and to the right of it.
            for (int beside : new int[]{1, -2}) {
                Piece drill = rotation % 2 == 0 ? new Piece(Blocks.mechanicalDrill, x, y + beside, 0)
                    : new Piece(Blocks.mechanicalDrill, x + beside, y, 0);
                for (int tile : tiles(drill)) open(tile % size, tile / size);
                pieces.add(drill);
            }
        }

        private void open(int x, int y) {
            int tile = x + y * size;
            wall[tile] = Blocks.air;
            if (floor[tile] == Blocks.deepwater) floor[tile] = Blocks.stone;
        }

        private void clearCore() {
            for (int y = coreY - CORE_CLEARING; y <= coreY + CORE_CLEARING; y++) {
                for (int x = coreX - CORE_CLEARING; x <= coreX + CORE_CLEARING; x++) {
                    int tile = x + y * size;
                    wall[tile] = Blocks.air;
                    if (floor[tile] == Blocks.deepwater) floor[tile] = Blocks.stone;
                }
            }
        }

        /** Whether enough of every resource can be reached over ground where belts fit. */
        boolean usable() {
            boolean[] seen = new boolean[size * size];
            Deque<Integer> queue = new ArrayDeque<>(List.of(coreX + coreY * size));
            seen[coreX + coreY * size] = true;
            int[] reached = new int[wanted.size()];
            while (!queue.isEmpty()) {
                int tile = queue.poll();
                for (int i = 0; i < wanted.size(); i++) {
                    if (overlay[tile] == wanted.get(i) || floor[tile] == wanted.get(i)) reached[i]++;
                }
                for (int side = 0; side < 4; side++) {
                    int x = tile % size + DX[side];
                    int y = tile / size + DY[side];
                    if (x < 0 || y < 0 || x >= size || y >= size) continue;
                    int next = x + y * size;
                    if (seen[next] || wall[next] == Blocks.stoneWall || floor[next] == Blocks.deepwater) continue;
                    seen[next] = true;
                    queue.add(next);
                }
            }
            int enough = family == Family.SCARCE || family == Family.ENERGY ? 10 : 20;
            return Arrays.stream(reached).allMatch(tiles -> tiles >= enough);
        }

        void copy(Tiles tiles) {
            for (int y = 0; y < size; y++) {
                for (int x = 0; x < size; x++) {
                    int tile = x + y * size;
                    tiles.set(x, y, new Tile(x, y, floor[tile], overlay[tile], wall[tile]));
                }
            }
            tiles.getn(coreX, coreY).setBlock(Blocks.coreShard, Team.sharded, 0);
            for (Piece piece : ruins) {
                tiles.getn(piece.x, piece.y).setBlock(piece.block, Team.sharded, piece.rotation);
            }
        }

        String digest() {
            StringBuilder text = new StringBuilder().append(size).append(' ').append(coreX).append(' ').append(coreY)
                .append(' ').append(copper).append(' ').append(lead);
            for (int i = 0; i < floor.length; i++) {
                text.append(floor[i].name).append(',').append(overlay[i].name).append(',').append(wall[i].name).append(';');
            }
            for (Piece piece : ruins) {
                text.append(piece.block.name).append(piece.x).append(',').append(piece.y).append(',').append(piece.rotation);
            }
            try {
                return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(text.toString().getBytes(StandardCharsets.UTF_8)));
            } catch (NoSuchAlgorithmException e) {
                throw new IllegalStateException(e);
            }
        }
    }
}
