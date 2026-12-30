package mark.core.contract;

/** Wave information shown to every player on the HUD. {@code goal} is the wave that wins the match, or 0. */
public record WaveView(boolean enabled, int wave, float countdownTicks, int visibleEnemies, int goal) {
}
