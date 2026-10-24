package ua.obs.settings.application;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import ua.obs.settings.domain.ChangePolicy;
import ua.obs.settings.domain.ChangeRequest;
import ua.obs.settings.domain.ChangeRequestRepository;
import ua.obs.settings.domain.ChangeStatus;
import ua.obs.settings.domain.Employee;
import ua.obs.settings.domain.HistoryEntry;
import ua.obs.settings.domain.InvalidValue;
import ua.obs.settings.domain.NotFound;
import ua.obs.settings.domain.Setting;
import ua.obs.settings.domain.SettingKey;
import ua.obs.settings.domain.SettingsRepository;

/** Backoffice reads. Every backoffice role may read; nothing here is a secret. */
@Service
public class SettingsQueries {
    public record Listing(List<Setting> settings, long version) { }
    public record HistoryPage(List<HistoryEntry> entries, Long nextCursor) { }

    private final SettingsRepository settings;
    private final ChangeRequestRepository changes;
    private final Transactions transactions;

    public SettingsQueries(SettingsRepository settings, ChangeRequestRepository changes, Transactions transactions) {
        this.settings = settings;
        this.changes = changes;
        this.transactions = transactions;
    }

    public Listing list(Employee employee, Set<String> namespaces) {
        ChangePolicy.requireReader(employee);
        validate(namespaces, 0);
        return transactions.read(() -> new Listing(settings.settings(namespaces), settings.version()));
    }

    public Setting get(Employee employee, SettingKey key) {
        ChangePolicy.requireReader(employee);
        return settings.setting(key).orElseThrow(() -> new NotFound("SETTING_NOT_FOUND"));
    }

    public HistoryPage history(Employee employee, SettingKey key, PageRequest page) {
        ChangePolicy.requireReader(employee);
        return transactions.read(() -> {
            if (settings.definitions(List.of(key)).isEmpty()) throw new NotFound("SETTING_NOT_FOUND");
            var rows = settings.history(key, page.cursor(), page.size() + 1);
            boolean more = rows.size() > page.size();
            var entries = more ? rows.subList(0, page.size()) : rows;
            return new HistoryPage(entries, more ? entries.getLast().sequence() : null);
        });
    }

    public ChangeRequest change(Employee employee, UUID id) {
        ChangePolicy.requireReader(employee);
        return changes.find(id).orElseThrow(() -> new NotFound("CHANGE_NOT_FOUND"));
    }

    public ChangeRequestRepository.Page changes(Employee employee, Set<ChangeStatus> statuses, PageRequest page) {
        ChangePolicy.requireReader(employee);
        return changes.list(statuses, page.cursor(), page.size());
    }

    /** Snapshot for consuming workloads: equal version answers "not modified" without reading the values. */
    public Snapshot snapshot(Set<String> namespaces, long knownVersion) {
        validate(namespaces, 1);
        if (knownVersion < 0) throw new InvalidValue("INVALID_KNOWN_VERSION");
        return transactions.read(() -> {
            long version = settings.version();
            if (knownVersion > 0 && version == knownVersion) return new Snapshot(version, true, List.of());
            return new Snapshot(version, false, settings.settings(namespaces));
        });
    }

    private static void validate(Set<String> namespaces, int minimum) {
        if (namespaces.size() < minimum || namespaces.size() > 32) throw new InvalidValue("INVALID_NAMESPACES");
        namespaces.forEach(SettingKey::namespace);
    }
}
