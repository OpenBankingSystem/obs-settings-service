package ua.obs.settings.application;

import java.util.Map;
import java.util.UUID;
import ua.obs.settings.domain.Employee;

/** Port to the central audit. Calls join the current transaction, so a rollback removes the event with the change. */
public interface AuditLog {
    void employee(Employee employee, String action, String operation, UUID changeId, long revision, String outcome, String reason,
            Map<String, String> attributes);

    void system(String job, String action, String operation, UUID changeId);
}
