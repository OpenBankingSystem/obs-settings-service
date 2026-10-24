package ua.obs.settings.domain;

/** The change request is not in a state that allows the transition. */
public final class PreconditionFailed extends Rejection {
    public PreconditionFailed(String code) { super(code); }
}
