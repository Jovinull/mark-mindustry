package mark.core.planning;

import mark.core.contract.Amounts;

import java.util.ArrayList;
import java.util.List;
import java.util.function.UnaryOperator;

/**
 * An industrial installation: what to build, where, and what it should yield.
 *
 * <p>Every installation is a set of {@linkplain Section sections} that move one item each, plus the machines they feed
 * and the nodes that bring power. A mine is a single section that ends at a core; a factory has one section per input
 * and, unless it touches a core, one more that takes its product away.
 *
 * @param product      name of the item it delivers, or null for a power plant
 * @param machines     factories and generators
 * @param nodes        power nodes, from the source to the consumer
 * @param cost         total price of the pieces that did not stand when it was designed
 * @param expectedRate items per second it should deliver, according to the game's own formulas
 * @param powerUse     power units per second it needs
 * @param powerMade    power units per second it generates
 */
public record Blueprint(Purpose purpose, String product, List<Section> sections, List<Placement> machines,
                        List<Placement> nodes, Amounts cost, float expectedRate, float powerUse, float powerMade) {

    public enum Purpose { MINE, FACTORY, FEED, POWER }

    /**
     * Drills and the belt that carries their output, ordered from the drills to the destination. The belt is empty when
     * the drills touch the destination; there are no drills when a machine feeds the belt.
     */
    public record Section(String item, List<Placement> belt, List<Placement> drills, float rate) {
        public Section {
            belt = List.copyOf(belt);
            drills = List.copyOf(drills);
        }
    }

    public Blueprint {
        sections = List.copyOf(sections);
        machines = List.copyOf(machines);
        nodes = List.copyOf(nodes);
    }

    public static Blueprint mine(String item, List<Placement> belt, List<Placement> drills, Amounts cost, float rate) {
        return new Blueprint(Purpose.MINE, item, List.of(new Section(item, belt, drills, rate)), List.of(), List.of(),
            cost, rate, 0, 0);
    }

    /** Short name, for humans. */
    public String title() {
        return switch (purpose) {
            case MINE -> product + " mine";
            case FACTORY -> product + " factory";
            case FEED -> "extra " + sections.get(0).item() + " supply";
            case POWER -> "power plant";
        };
    }

    /** Every transport block, section by section. */
    public List<Placement> conveyors() {
        return sections.stream().flatMap(section -> section.belt.stream()).toList();
    }

    public List<Placement> drills() {
        return sections.stream().flatMap(section -> section.drills.stream()).toList();
    }

    /** Every placement in construction order: whatever sets items in motion comes after everything they go through. */
    public List<Placement> placements() {
        List<Placement> all = new ArrayList<>();
        for (Section section : sections) {
            if (section.drills.isEmpty()) addBelt(section, all);
        }
        all.addAll(machines);
        all.addAll(nodes);
        for (Section section : sections) {
            if (!section.drills.isEmpty()) addBelt(section, all);
        }
        for (Section section : sections) all.addAll(section.drills);
        return all;
    }

    /** A junction where two sections cross belongs to both, but is one block. */
    private void addBelt(Section section, List<Placement> all) {
        for (Placement piece : section.belt) {
            boolean shared = !piece.rotates() && all.contains(piece) && sections.stream()
                .anyMatch(other -> other != section && other.belt.contains(piece));
            if (!shared) all.add(piece);
        }
    }

    /** The same installation with some pieces exchanged for others. */
    public Blueprint map(UnaryOperator<Placement> change) {
        return new Blueprint(purpose, product, sections.stream().map(section -> new Section(section.item,
            section.belt.stream().map(change).toList(), section.drills.stream().map(change).toList(), section.rate))
            .toList(), machines.stream().map(change).toList(), nodes.stream().map(change).toList(), cost, expectedRate,
            powerUse, powerMade);
    }

    public Blueprint withCost(Amounts price) {
        return new Blueprint(purpose, product, sections, machines, nodes, price, expectedRate, powerUse, powerMade);
    }
}
