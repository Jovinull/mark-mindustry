package mark.core.contract;

/**
 * What a machine does at full speed.
 *
 * @param inputs     items consumed per second, per item index; all of them are needed
 * @param fuels      for generators, positive for every item that can be burnt; any single one is enough
 * @param fuelRate   items burnt per second
 * @param output     item index of the product, or -1
 * @param outputRate items produced per second
 * @param powerUse   power units consumed per second
 * @param powerMade  power units generated per second
 */
public record Recipe(Rates inputs, Rates fuels, float fuelRate, int output, float outputRate, float powerUse,
                     float powerMade) {
    public boolean burns(int item) {
        return fuels.get(item) > 0;
    }
}
