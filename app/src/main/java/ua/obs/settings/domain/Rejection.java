package ua.obs.settings.domain;

/** A business refusal with a stable UPPER_SNAKE_CASE code; the message never echoes request content. */
public abstract class Rejection extends RuntimeException {
    private final String code;

    protected Rejection(String code) {
        super(code, null, false, false);
        this.code = code;
    }

    public String code() { return code; }
}
