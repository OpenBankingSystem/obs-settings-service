package ua.obs.settings.domain;

/** The employee's roles do not allow the operation. */
public final class AccessDenied extends Rejection {
    public AccessDenied(String code) { super(code); }
}
