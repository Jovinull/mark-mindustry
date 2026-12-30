package mark.core.strategy;

import mark.core.TestMap;
import mark.core.contract.Observation;
import mark.core.strategy.Candidate.Type;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CommanderTest {
    private static final Observation OBS = Situations.observation(TestMap.parse("..CCC", "..CCC", "..CCC"), "test", 0,
        1, 1);
    private static final Situation SITUATION = Situations.situation(0, Map.of(), null);

    private static Candidate repair(String subject, double lost, double distance) {
        return new Candidate("m", Type.REPAIR, subject, null,
            new Estimate(TestMap.stock(), 0, lost, distance, 0, 0, false));
    }

    private static Commander weighing(Features.Context first, double one, Features.Context second, double two) {
        double[] parameters = new double[LinearPolicy.PARAMETERS];
        parameters[Features.index(first)] = one;
        parameters[Features.index(second)] = two;
        return new Commander(new LinearPolicy("p", parameters));
    }

    private static List<String> keys(Commander.Decision decision) {
        return decision.ranking().stream().map(one -> one.candidate().subject()).toList();
    }

    @Test
    void tiesAreBrokenByKeyWhateverTheOrderGiven() {
        Commander commander = new Commander(LinearPolicy.blank());
        List<Candidate> candidates = List.of(repair("b", 0, 0), repair("c", 0, 0), repair("a", 0, 0));
        assertEquals(List.of("a", "b", "c"), keys(commander.decide(candidates, OBS, SITUATION)));
        assertEquals(List.of("a", "b", "c"), keys(commander.decide(
            List.of(candidates.get(2), candidates.get(1), candidates.get(0)), OBS, SITUATION)));
    }

    @Test
    void ranksBestFirstAndFindsByKey() {
        Commander commander = weighing(Features.Context.SEVERITY, 1, Features.Context.DISTANCE, 0);
        Commander.Decision decision = commander.decide(
            List.of(repair("a", 0.1, 0), repair("b", 0.9, 0), repair("c", 0.5, 0)), OBS, SITUATION);
        assertEquals(List.of("b", "c", "a"), keys(decision));
        assertEquals("b", decision.best().candidate().subject());
        assertEquals(0.5, decision.of("m/repair/c").score(), 1e-9);
        assertNull(decision.of("m/repair/z"));
        assertEquals(List.of("m/repair/b", "m/repair/c"), List.copyOf(decision.summary(2).keySet()));
    }

    @Test
    void reasonNamesTheDecidingFeaturesStrongestFirst() {
        Commander commander = weighing(Features.Context.SEVERITY, 2, Features.Context.DISTANCE, 0.1);
        String reason = commander.decide(List.of(repair("a", 0.9, 40), repair("b", 0.1, 0)), OBS, SITUATION).reason();
        assertTrue(reason.startsWith("severity +1.60"), reason);
        assertTrue(reason.endsWith("distance +0.05"), reason);
    }

    @Test
    void reasonForASoleCandidateAndForNone() {
        Commander commander = new Commander(LinearPolicy.blank());
        assertEquals("only option", commander.decide(List.of(repair("a", 0, 0)), OBS, SITUATION).reason());
        Commander.Decision empty = commander.decide(List.of(), OBS, SITUATION);
        assertEquals("nothing to do", empty.reason());
        assertNull(empty.best());
    }
}
