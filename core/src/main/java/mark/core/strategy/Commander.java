package mark.core.strategy;

import mark.core.contract.Observation;
import mark.core.util.Json;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

/**
 * Arbitrates between all the projects the specialists propose. It computes the features, asks the policy for the scores
 * and explains the outcome; it has no preferences of its own.
 */
public final class Commander {
    private static final int EXPLAINED = 3;

    /** A candidate with its score. */
    public record Ranked(Candidate candidate, double score, double[] features) {
    }

    /** All candidates, best first, and why the first one won. */
    public record Decision(List<Ranked> ranking, String reason) {
        public Ranked best() {
            return ranking.isEmpty() ? null : ranking.get(0);
        }

        public Ranked of(String key) {
            return ranking.stream().filter(one -> one.candidate.key().equals(key)).findFirst().orElse(null);
        }

        /** Scores by project, for the log. */
        public Map<String, Object> summary(int most) {
            Map<String, Object> scores = Json.map();
            ranking.stream().limit(most).forEach(one -> scores.put(one.candidate.key(), Math.round(one.score * 1e3) / 1e3));
            return scores;
        }
    }

    private final Policy policy;

    public Commander(Policy policy) {
        this.policy = policy;
    }

    public Policy policy() {
        return policy;
    }

    public Decision decide(List<Candidate> candidates, Observation obs, Situation situation) {
        List<double[]> features = Features.of(candidates, obs, situation);
        List<Ranked> ranking = new ArrayList<>(IntStream.range(0, candidates.size())
            .mapToObj(i -> new Ranked(candidates.get(i), policy.score(features.get(i)), features.get(i))).toList());
        ranking.sort(Comparator.comparingDouble(Ranked::score).reversed().thenComparing(one -> one.candidate.key()));
        return new Decision(List.copyOf(ranking), ranking.isEmpty() ? "nothing to do" : explain(ranking));
    }

    /** The circumstances that speak most for the winner, compared with the runner-up. */
    private String explain(List<Ranked> ranking) {
        double[] best = ranking.get(0).features;
        double[] second = ranking.size() > 1 ? ranking.get(1).features : new double[best.length];
        record Term(String name, double effect) { }
        List<Term> terms = new ArrayList<>();
        for (int i = 0; i < best.length; i++) {
            if (best[i] == second[i]) continue;
            double[] without = best.clone();
            without[i] = second[i];
            double effect = policy.score(best) - policy.score(without);
            if (effect > 1e-6) terms.add(new Term(Features.NAMES.get(i), effect));
        }
        terms.sort(Comparator.comparingDouble(Term::effect).reversed());
        if (terms.isEmpty()) return ranking.size() == 1 ? "only option" : "as good as the next one";
        StringBuilder text = new StringBuilder();
        for (Term term : terms.subList(0, Math.min(EXPLAINED, terms.size()))) {
            if (!text.isEmpty()) text.append(", ");
            text.append(term.name).append(String.format(java.util.Locale.ROOT, " +%.2f", term.effect));
        }
        return text.toString();
    }
}
