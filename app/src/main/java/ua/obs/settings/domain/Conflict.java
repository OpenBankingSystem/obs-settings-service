package ua.obs.settings.domain;

/** Idempotency key reuse with another payload, or a revision the employee did not see. */
public final class Conflict extends Rejection {
    public Conflict(String code) { super(code); }
}
