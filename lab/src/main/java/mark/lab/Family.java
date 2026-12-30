package mark.lab;

/** Kinds of industrial maps. Each one stresses a different part of the economy. */
public enum Family {
    /** Every resource a few steps from the core, on open ground. */
    NEAR,
    /** Long belts to everything. */
    FAR,
    /** Small ore fields and little to start with. */
    SCARCE,
    /** Much rock between the core and the ore. */
    OBSTACLES,
    /** The core sits in a chamber with a few narrow exits, which all belts must share. */
    NARROW,
    /** The map is cut into regions by water and rock, and the resources lie in different ones. */
    REGIONS,
    /** Coal and sand lie behind copper and lead, so that belts have to cross. */
    CROSSING,
    /** One small, distant coal field has to serve presses, smelters and generators. */
    ENERGY,
    /** An older base stands there, partly destroyed. */
    DAMAGED
}
