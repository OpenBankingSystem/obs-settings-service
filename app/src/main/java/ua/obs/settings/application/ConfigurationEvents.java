package ua.obs.settings.application;

import java.time.Instant;
import ua.obs.settings.domain.ChangeRequest;

/** Port for "refresh your snapshot" hints to consuming services, written in the applying transaction. */
public interface ConfigurationEvents {
    void applied(ChangeRequest change, long version, Instant appliedAt);
}
