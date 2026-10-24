package ua.obs.settings.application;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import ua.obs.settings.domain.ChangePolicy;
import ua.obs.settings.domain.ChangeRequest;
import ua.obs.settings.domain.ChangeRequestReadModel;
import ua.obs.settings.domain.ChangeStatus;
import ua.obs.settings.domain.Employee;
import ua.obs.settings.domain.HistoryEntry;
import ua.obs.settings.domain.NotFound;
import ua.obs.settings.domain.Setting;
import ua.obs.settings.domain.SettingKey;
import ua.obs.settings.domain.SettingReadModel;

/** Backoffice reads. Every backoffice role may read; nothing here is a secret. */
@Service
public class SettingsQueries {
    public record Listing(List<Setting> settings, long version) { }
    public record HistoryPage(List<HistoryEntry> entries, Long nextCursor) { }

    private final SettingReadModel settings;
    private final ChangeRequestReadModel changes;
    private final Transactions transactions;

    public SettingsQueries(SettingReadModel settings, ChangeRequestReadModel changes, Transactions transactions) {
        this.settings = settings;
        this.changes = changes;
        this.transactions = transactions;
    }

    public Listing list(Employee employee, Set<String> namespaces) {
        ChangePolicy.requireReader(employee);
        Namespaces.validate(namespaces, 0);
        return transactions.read(() -> new Listing(settings.settings(namespaces), settings.version()));
    }

    public Setting get(Employee employee, SettingKey key) {
        ChangePolicy.requireReader(employee);
        return transactions.read(() -> settings.setting(key).orElseThrow(() -> new NotFound("SETTING_NOT_FOUND")));
    }

    public HistoryPage history(Employee employee, SettingKey key, PageRequest page) {
        ChangePolicy.requireReader(employee);
        return transactions.read(() -> {
            if (settings.setting(key).isEmpty()) throw new NotFound("SETTING_NOT_FOUND");
            var rows = settings.history(key, page.cursor(), page.size() + 1);
            boolean more = rows.size() > page.size();
            var entries = more ? rows.subList(0, page.size()) : rows;
            return new HistoryPage(entries, more ? entries.getLast().sequence() : null);
        });
    }

    public ChangeRequest change(Employee employee, UUID id) {
        ChangePolicy.requireReader(employee);
        return transactions.read(() -> changes.find(id).orElseThrow(() -> new NotFound("CHANGE_NOT_FOUND")));
    }

    public ChangeRequestReadModel.Page changes(Employee employee, Set<ChangeStatus> statuses, PageRequest page) {
        ChangePolicy.requireReader(employee);
        return transactions.read(() -> changes.list(statuses, page.cursor(), page.size()));
    }
}
