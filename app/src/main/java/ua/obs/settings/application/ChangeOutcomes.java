package ua.obs.settings.application;

import java.util.List;
import org.springframework.stereotype.Component;
import ua.obs.settings.domain.ChangeOutcome;
import ua.obs.settings.domain.ChangeRequest;
import ua.obs.settings.domain.ChangeRequestRepository;
import ua.obs.settings.domain.SettingStore;

/** Stores what a transition decided and hands its events to the listeners, all in the caller's transaction. */
@Component
public class ChangeOutcomes {
    private final SettingStore store;
    private final ChangeRequestRepository changes;
    private final List<ChangeEventListener> listeners;

    public ChangeOutcomes(SettingStore store, ChangeRequestRepository changes, List<ChangeEventListener> listeners) {
        this.store = store;
        this.changes = changes;
        this.listeners = List.copyOf(listeners);
    }

    /** For a transition of a stored request. */
    public ChangeRequest commit(ChangeOutcome outcome) {
        if (!outcome.changed()) return outcome.change();
        if (outcome.applied() != null) store.save(outcome.applied());
        changes.update(outcome.change());
        publish(outcome);
        return outcome.change();
    }

    /** For a new request the caller has just inserted. */
    public void publish(ChangeOutcome outcome) {
        for (var event : outcome.events()) for (var listener : listeners) listener.on(event);
    }
}
