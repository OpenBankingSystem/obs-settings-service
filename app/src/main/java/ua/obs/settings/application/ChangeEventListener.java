package ua.obs.settings.application;

import ua.obs.settings.domain.ChangeEvent;

/** Port for reactions to domain events (audit, change notifications). Runs inside the committing transaction. */
public interface ChangeEventListener {
    void on(ChangeEvent event);
}
