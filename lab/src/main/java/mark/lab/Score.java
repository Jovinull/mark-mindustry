package mark.lab;

import mark.core.util.Json;
import mindustry.content.Items;
import mindustry.type.Item;

import java.util.List;
import java.util.Map;

/**
 * How well an economy did, from what the game counted and never from what the agent believes.
 *
 * <p>The industrial index of a minute adds up what reached the core of each product. Every product saturates, so neither
 * a flood of copper nor any other single product can stand in for a balanced industry, and processed products weigh more
 * than ore. Raw sand and coal weigh nothing: they count as the graphite and silicon made of them.
 */
public final class Score {
    /** Changes whenever a number below does; scores of different versions cannot be compared. */
    public static final int VERSION = 1;

    /** A product, how much it matters and the rate, in items per second, that yields 63% of its worth. */
    public record Product(Item item, double weight, double reference) {
    }

    public static final List<Product> PRODUCTS = List.of(new Product(Items.copper, 1, 3), new Product(Items.lead, 1, 2),
        new Product(Items.titanium, 1, 1), new Product(Items.graphite, 3, 0.75), new Product(Items.silicon, 4, 1));

    private static final double TOTAL_WEIGHT = PRODUCTS.stream().mapToDouble(Product::weight).sum();
    private static final double IDLE = 5;
    private static final double REWORK = 5;
    private static final double REFUSED = 5;
    /** Share of refused orders at which their penalty is complete. */
    private static final double REFUSED_LIMIT = 0.05;

    private Score() {
    }

    /** Industrial index of a period, from 0 to 100, given the rate of each product in items per second. */
    public static double index(double[] rates) {
        double sum = 0;
        for (int i = 0; i < rates.length; i++) {
            Product product = PRODUCTS.get(i);
            sum += product.weight * (1 - Math.exp(-Math.max(0, rates[i]) / product.reference));
        }
        return 100 * sum / TOTAL_WEIGHT;
    }

    /**
     * What a match is worth to the training.
     *
     * @param index   mean industrial index of all minutes
     * @param idle    share of the value of the machines that stood still, averaged over time
     * @param rework  value demolished or lost, as a share of everything built
     * @param refused share of the orders that the game refused
     */
    public static double reward(double index, double idle, double rework, double refused) {
        return index - IDLE * idle - REWORK * Math.min(1, rework) - REFUSED * Math.min(1, refused / REFUSED_LIMIT);
    }

    /** All the numbers of this class, to be stored with every experiment. */
    public static Map<String, Object> describe() {
        Map<String, Object> products = Json.map();
        for (Product product : PRODUCTS) {
            products.put(product.item.name, Json.map("weight", product.weight, "reference", product.reference));
        }
        return Json.map("version", VERSION, "products", products, "idle_penalty", IDLE, "rework_penalty", REWORK,
            "refused_penalty", REFUSED, "refused_limit", REFUSED_LIMIT);
    }
}
