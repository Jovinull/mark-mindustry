package mark.core.strategy;

/** Decides how attractive a project is. It sees only the features, never the world. */
public interface Policy {
    /** Name and version, recorded with every decision and every result. */
    String id();

    /** The candidate with the highest score is chosen. */
    double score(double[] features);

    /** Most drills a single installation gets for each item it needs. */
    int maxDrills();
}
