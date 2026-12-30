package mark.game;

/** Purpose of a session. Recorded with its results, so that they are never mistaken for one another. */
public enum RunMode {
    /** Technical tests; anything goes, as long as it is recorded. */
    DEVELOPMENT,
    /** Experiments whose results feed back into the agent. */
    TRAINING,
    /** Official results: refused under rules that favour the agent. */
    EVALUATION
}
