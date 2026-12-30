package mark.core.contract;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Random;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

class BuildingIndexTest {
    private static BuildingView building(int x, int y, int items) {
        return new BuildingView(x, y, "conveyor", 1, 0, Relation.OWN, false, 1, 1, items);
    }

    @Test
    void findsBuildingsByTheirOrigin() {
        BuildingView one = building(17, 3, 0);
        BuildingIndex index = BuildingIndex.of(40, 20, List.of(one));
        assertEquals(one, index.at(17, 3));
        assertNull(index.at(16, 3));
        assertNull(index.at(-1, 3));
        assertNull(index.at(40, 3));
        assertNull(index.at(3, 20));
    }

    @Test
    void emptyIndexIteratesNothing() {
        BuildingIndex index = BuildingIndex.of(40, 40, List.of());
        assertEquals(0, index.size());
        assertFalse(index.iterator().hasNext());
        assertThrows(NoSuchElementException.class, () -> index.iterator().next());
    }

    @Test
    void snapshotsDoNotChangeWithTheBuilder() {
        BuildingIndex.Builder builder = new BuildingIndex.Builder(40, 40);
        builder.put(building(1, 1, 0));
        builder.put(building(33, 33, 0));
        BuildingIndex first = builder.snapshot();
        assertSame(first, builder.snapshot());
        builder.put(building(1, 1, 5));
        builder.put(building(2, 1, 0));
        builder.remove(33, 33);
        BuildingIndex second = builder.snapshot();
        assertEquals(2, first.size());
        assertEquals(0, first.at(1, 1).items());
        assertNull(first.at(2, 1));
        assertEquals(building(33, 33, 0), first.at(33, 33));
        assertEquals(2, second.size());
        assertEquals(5, second.at(1, 1).items());
        assertNull(second.at(33, 33));
    }

    @Test
    void agreesWithAMapUnderRandomOperations() {
        int width = 50;
        int height = 37;
        Random random = new Random(11);
        BuildingIndex.Builder builder = new BuildingIndex.Builder(width, height);
        Map<Integer, BuildingView> model = new HashMap<>();
        Map<BuildingIndex, Map<Integer, BuildingView>> taken = new java.util.IdentityHashMap<>();
        for (int step = 0; step < 4000; step++) {
            int x = random.nextInt(width);
            int y = random.nextInt(random.nextBoolean() ? 3 : height);
            if (random.nextInt(3) == 0) {
                builder.remove(x, y);
                model.remove(x + y * width);
            } else {
                BuildingView building = building(x, y, random.nextInt(3));
                builder.put(building);
                model.put(x + y * width, building);
            }
            assertEquals(model.get(x + y * width), builder.at(x, y));
            if (step % 97 == 0) taken.put(builder.snapshot(), new HashMap<>(model));
        }
        taken.forEach((snapshot, expected) -> {
            assertEquals(expected.size(), snapshot.size());
            Set<BuildingView> listed = snapshot.stream().collect(Collectors.toSet());
            assertEquals(new HashSet<>(expected.values()), listed);
            assertEquals(expected.size(), snapshot.stream().count());
            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; x++) assertEquals(expected.get(x + y * width), snapshot.at(x, y));
            }
        });
    }
}
