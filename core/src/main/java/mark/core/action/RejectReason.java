package mark.core.action;

/** Why the adapter refused an action. A refused action has no effect on the game. */
public enum RejectReason {
    NO_UNIT,
    UNKNOWN_CONTENT,
    OUT_OF_BOUNDS,
    LOCKED_TECHNOLOGY,
    BANNED_BLOCK,
    INVALID_POSITION,
    HIDDEN_BY_FOG,
    DUPLICATE,
    OUT_OF_RANGE,
    NOT_MINABLE,
    CARRYING_SOMETHING_ELSE,
    NOTHING_THERE,
    DESTINATION_FULL,
    NOT_OWNED,
    NOT_CONFIGURABLE,
    INSUFFICIENT_ITEMS,
    NOT_RESEARCHABLE,
    UNSUPPORTED,
    NOT_IN_CONTROL
}
