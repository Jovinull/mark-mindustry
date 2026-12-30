package mark.core.strategy;

import mark.core.contract.Amounts;

/**
 * Rough consequences of a project, cheap enough to compute for every candidate.
 *
 * @param cost         price of what is missing
 * @param rate         items of the product per second it would add
 * @param lost         share of an existing installation's output that is lost until this is done
 * @param distance     tiles of belt between the resource and its destination
 * @param buildSeconds time to build it, once the materials are there
 * @param progress     share already built
 * @param shortOfPower whether it needs power that no existing grid can give
 */
public record Estimate(Amounts cost, double rate, double lost, double distance, double buildSeconds, double progress,
                       boolean shortOfPower) {
}
