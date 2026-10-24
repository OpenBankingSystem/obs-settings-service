package ua.obs.settings.domain;

public enum ChangeStatus {
    PENDING_APPROVAL, APPLIED, REJECTED, CANCELLED, EXPIRED, STALE;

    public boolean terminal() { return this != PENDING_APPROVAL; }
}
