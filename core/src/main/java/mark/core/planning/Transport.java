package mark.core.planning;

import mark.core.contract.BlockSpec;
import mark.core.contract.Terrain;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The blocks a belt can be made of.
 *
 * @param bridge   null when the agent cannot build any
 * @param junction null when the agent cannot build any
 */
public record Transport(BlockSpec conveyor, BlockSpec bridge, BlockSpec junction) {
    public int bridgeRange() {
        return bridge == null ? 0 : (int) bridge.range();
    }

    public BlockSpec spec(RouteField.Element element) {
        return switch (element.kind()) {
            case BELT -> conveyor;
            case BRIDGE -> bridge;
            case JUNCTION -> junction;
        };
    }

    public List<Placement> placements(List<RouteField.Element> route, int width) {
        List<Placement> placements = new ArrayList<>(route.size());
        for (RouteField.Element element : route) {
            Placement block = Placement.of(spec(element), element.tile() % width, element.tile() / width,
                element.rotation());
            placements.add(element.link() < 0 ? block : block.linkedTo(element.link() % width, element.link() / width));
        }
        return placements;
    }

    /**
     * Whether the route can be built as it is: no tile is used twice, and no bridge ends beside another part of the same
     * route, which would take the items back.
     */
    public static boolean sound(List<RouteField.Element> route, Terrain terrain) {
        Map<Integer, Integer> position = new HashMap<>();
        for (int i = 0; i < route.size(); i++) {
            if (position.put(route.get(i).tile(), i) != null) return false;
        }
        for (int i = 0; i < route.size(); i++) {
            RouteField.Element element = route.get(i);
            if (element.kind() != RouteField.Element.Kind.BRIDGE || element.link() >= 0) continue;
            for (int side = 0; side < 4; side++) {
                Integer beside = position.get(element.tile() + Terrain.DX[side] + Terrain.DY[side] * terrain.width);
                if (beside != null && beside != i + 1 && beside != i - 1) return false;
            }
        }
        return true;
    }
}
