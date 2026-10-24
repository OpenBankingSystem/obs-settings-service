package ua.obs.settings.domain;

/** The request carries a value the catalogue or the contract does not accept. */
public final class InvalidValue extends Rejection {
    public InvalidValue(String code) { super(code); }
}
