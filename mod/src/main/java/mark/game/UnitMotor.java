package mark.game;

import arc.math.geom.Vec2;
import mindustry.gen.Unit;

/** Steers the player's unit towards a point, frame by frame, with the same call the keyboard controls use. */
public final class UnitMotor {
    /** Distance, in world units, over which the unit slows down. */
    private static final float BRAKING = 40f;
    private static final float ARRIVED = 4f;

    private final Vec2 target = new Vec2();
    private final Vec2 movement = new Vec2();
    private boolean active;

    void go(float worldX, float worldY) {
        target.set(worldX, worldY);
        active = true;
    }

    void halt() {
        active = false;
    }

    /** Must run once per frame while the agent controls the unit. */
    public void apply(Unit unit) {
        movement.setZero();
        if (active && !unit.within(target, ARRIVED)) {
            movement.set(target).sub(unit).scl(1f / BRAKING).limit(1f).scl(unit.speed());
        }
        unit.controlWeapons(false);
        unit.lookAt(unit.prefRotation());
        unit.movePref(movement);
    }
}
