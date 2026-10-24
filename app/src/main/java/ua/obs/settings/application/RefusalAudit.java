package ua.obs.settings.application;

import java.util.UUID;
import ua.obs.settings.domain.Employee;

/** Port for refused attempts, recorded after the business transaction rolled back. */
public interface RefusalAudit {
    void refused(Employee employee, ChangeAttempt attempt, UUID changeId, boolean denied, String reasonCode);
}
