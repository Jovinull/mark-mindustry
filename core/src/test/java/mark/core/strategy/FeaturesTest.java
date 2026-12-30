package mark.core.strategy;

import mark.core.TestMap;
import mark.core.contract.Amounts;
import mark.core.contract.Observation;
import mark.core.strategy.Candidate.Type;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FeaturesTest {
    private static final String[] ROWS = {
        "cc......",
        "cc...kk.",
        "...CCC..",
        "...CCC..",
        "ll.CCCss"};

    private static List<Candidate> candidates(Random random) {
        List<Candidate> candidates = new ArrayList<>();
        for (int i = 1 + random.nextInt(8); i > 0; i--) {
            Type type = Type.values()[random.nextInt(Type.values().length)];
            String product = random.nextBoolean() ? TestMap.ITEMS.get(random.nextInt(7)).name() : null;
            Amounts cost = TestMap.stock(random.nextInt(3) * random.nextInt(100_000), random.nextInt(500));
            candidates.add(new Candidate("m", type, "s" + i, product, new Estimate(cost, random.nextDouble() * 100,
                random.nextDouble() * 2, random.nextDouble() * 1000, random.nextDouble() * 1e5, random.nextDouble(),
                random.nextBoolean())));
        }
        return candidates;
    }

    @Test
    void namesCoverEveryFeatureOnce() {
        assertEquals(Features.SIZE, Features.NAMES.size());
        assertEquals(Features.SIZE, new HashSet<>(Features.NAMES).size());
        assertEquals("is_mine", Features.NAMES.get(Features.index(Type.MINE)));
        assertEquals("commitment", Features.NAMES.get(Features.index(Features.Context.COMMITMENT)));
    }

    @Test
    void everyValueIsBetweenZeroAndOne() {
        TestMap map = TestMap.parse(ROWS);
        for (int seed = 0; seed < 300; seed++) {
            Random random = new Random(seed);
            List<Candidate> candidates = candidates(random);
            Observation obs = Situations.observation(map, "test", random.nextInt(3) * random.nextInt(5000), 4, 2);
            Situation situation = Situations.situation(random.nextInt(2) * random.nextDouble() * 50,
                Map.of(candidates.get(0).key(), random.nextInt(20)), candidates.get(0).key());
            List<double[]> features = Features.of(candidates, obs, situation);
            assertEquals(candidates.size(), features.size());
            for (double[] x : features) {
                for (int i = 0; i < x.length; i++) {
                    assertTrue(x[i] >= 0 && x[i] <= 1, "seed " + seed + " " + Features.NAMES.get(i) + " = " + x[i]);
                }
            }
        }
    }

    @Test
    void featuresFollowTheOrderOfTheCandidates() {
        Observation obs = Situations.observation(TestMap.parse(ROWS), "test", 100, 4, 2);
        List<Candidate> candidates = new ArrayList<>(candidates(new Random(7)));
        List<double[]> features = Features.of(candidates, obs, Situations.situation(1, Map.of(), null));
        for (int i = 0; i < candidates.size(); i++) {
            assertEquals(1, features.get(i)[Features.index(candidates.get(i).type())]);
        }
    }

    @Test
    void neitherMapNameNorPositionMatters() {
        int dx = 11;
        List<String> moved = new ArrayList<>();
        for (int i = 0; i < 6; i++) moved.add("?".repeat(dx + ROWS[0].length()));
        for (String row : ROWS) moved.add("?".repeat(dx) + row);
        for (int i = 0; i < 9; i++) moved.add("?".repeat(dx + ROWS[0].length()));
        Observation here = Situations.observation(TestMap.parse(ROWS), "one", 30, 4, 2);
        Observation there = Situations.observation(TestMap.parse(moved.toArray(String[]::new)), "two", 30, 4 + dx, 11);
        for (int seed = 0; seed < 40; seed++) {
            List<Candidate> candidates = candidates(new Random(seed));
            Situation situation = Situations.situation(0, Map.of(), null);
            List<double[]> first = Features.of(candidates, here, situation);
            List<double[]> second = Features.of(candidates, there, situation);
            for (int i = 0; i < first.size(); i++) assertArrayEquals(first.get(i), second.get(i), "seed " + seed);
        }
    }
}
