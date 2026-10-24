package ua.obs.settings.domain;

import java.util.List;

/** Result of a transition: the new state, the writes to store when it applied, and the events it raised. */
public record ChangeOutcome(ChangeRequest change, AppliedChange applied, List<ChangeEvent> events) {
    public ChangeOutcome { events = List.copyOf(events); }

    /** A retried decision: nothing to store, nothing to announce. */
    public static ChangeOutcome unchanged(ChangeRequest change) { return new ChangeOutcome(change, null, List.of()); }

    public boolean changed() { return !events.isEmpty(); }
}
