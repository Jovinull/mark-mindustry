package mark.core.contract;

/**
 * Where the match takes place.
 *
 * @param campaign whether the match belongs to the campaign
 * @param planet   planet name, or null outside the campaign
 * @param name     sector name in the campaign, map name otherwise
 */
public record SectorView(boolean campaign, String planet, String name) {
}
