package ua.obs.settings.domain;

/** A definition or change request does not exist. */
public final class NotFound extends Rejection {
    public NotFound(String code) { super(code); }
}
