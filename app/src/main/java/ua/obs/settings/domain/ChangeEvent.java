package ua.obs.settings.domain;

/** Facts a change request produces. Carries the request after the transition; the actor is null only for expiry. */
public sealed interface ChangeEvent {
    ChangeRequest change();
    Employee actor();

    record Proposed(ChangeRequest change, Employee actor) implements ChangeEvent { }
    record Approved(ChangeRequest change, Employee actor) implements ChangeEvent { }
    record Applied(ChangeRequest change, Employee actor) implements ChangeEvent { }
    record WentStale(ChangeRequest change, Employee actor) implements ChangeEvent { }
    record Rejected(ChangeRequest change, Employee actor) implements ChangeEvent { }
    record Cancelled(ChangeRequest change, Employee actor) implements ChangeEvent { }
    record Expired(ChangeRequest change) implements ChangeEvent {
        public Employee actor() { return null; }
    }
}
