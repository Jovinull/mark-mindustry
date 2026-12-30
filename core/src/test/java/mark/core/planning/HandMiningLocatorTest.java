package mark.core.planning;

import mark.core.TestMap;
import mark.core.contract.PlayerView;
import mark.core.contract.TilePos;
import mark.core.contract.Terrain;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HandMiningLocatorTest {
    // The core origin is (1, 1); copper at distance 4 and 8 along the row.
    private final TestMap map = TestMap.parse(
        "CCC..........",
        "CCC..c...c..t",
        "CCC..........");

    private static PlayerView player(boolean alive, float mine, float transfer, int tier) {
        return new PlayerView(alive, "alpha", 1, 1, true, 27, mine, transfer, tier, null, List.of());
    }

    private HandMiningLocator.Spot find(PlayerView player, int item) {
        return HandMiningLocator.find(map.observation(0, TestMap.stock(), List.of(), player), item);
    }

    @Test
    void picksTheClosestOreAndHoversWithinBothRanges() {
        HandMiningLocator.Spot spot = find(player(true, 4, 4, 1), TestMap.COPPER);
        assertNotNull(spot);
        assertEquals(new TilePos(5, 1), spot.tile());
        double toOre = Math.hypot(spot.hoverX() - 5, spot.hoverY() - 1);
        double toCore = Math.hypot(spot.hoverX() - 1, spot.hoverY() - 1);
        assertTrue(toOre <= 4 * 0.75 + 1e-4, "ore " + toOre);
        assertTrue(toCore <= 4 * 0.9 + 1e-4, "core " + toCore);
    }

    @Test
    void oreBeyondTheCombinedSafeRangesHasToBeCarried() {
        assertFalse(find(player(true, 4, 4, 1), TestMap.COPPER).remote());
        // Safe reach is 1.5 + 1.8 = 3.3, short of the ore at distance 4.
        HandMiningLocator.Spot spot = find(player(true, 2, 2, 1), TestMap.COPPER);
        assertTrue(spot.remote());
        assertEquals(new TilePos(5, 1), spot.tile());
        assertTrue(Math.hypot(spot.hoverX() - 5, spot.hoverY() - 1) <= 2 * 0.75 + 1e-4);
    }

    @Test
    void requiresTheHandMinableFlagAndAnEmptyTile() {
        int near = map.width + 5;
        int far = map.width + 9;
        map.flags[near] &= ~Terrain.HAND_MINABLE;
        assertEquals(new TilePos(9, 1), find(player(true, 8, 8, 1), TestMap.COPPER).tile());
        map.flags[far] &= ~Terrain.EMPTY;
        assertNull(find(player(true, 8, 8, 1), TestMap.COPPER));
    }

    @Test
    void requiresTierAndALivingUnit() {
        assertNull(find(player(true, 20, 20, 2), TestMap.TITANIUM));
        assertNotNull(find(player(true, 20, 20, 3), TestMap.TITANIUM));
        assertNull(find(player(false, 20, 20, 3), TestMap.COPPER));
    }
}
