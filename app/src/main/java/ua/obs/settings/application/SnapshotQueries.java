package ua.obs.settings.application;

import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Service;
import ua.obs.settings.domain.InvalidValue;
import ua.obs.settings.domain.SettingReadModel;

/** Snapshot for consuming workloads. An equal known version answers "not modified" without reading values. */
@Service
public class SnapshotQueries {
    private final SettingReadModel settings;
    private final Transactions transactions;

    public SnapshotQueries(SettingReadModel settings, Transactions transactions) {
        this.settings = settings;
        this.transactions = transactions;
    }

    public Snapshot snapshot(Set<String> namespaces, long knownVersion) {
        Namespaces.validate(namespaces, 1);
        if (knownVersion < 0) throw new InvalidValue("INVALID_KNOWN_VERSION");
        return transactions.read(() -> {
            long version = settings.version();
            if (knownVersion > 0 && version == knownVersion) return new Snapshot(version, true, List.of());
            return new Snapshot(version, false, settings.settings(namespaces));
        });
    }
}
