package ua.obs.settings.infrastructure.events;

import com.google.protobuf.InvalidProtocolBufferException;
import com.google.protobuf.Timestamp;
import com.google.protobuf.util.JsonFormat;
import java.time.Instant;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import org.springframework.stereotype.Component;
import ua.obs.settings.api.v1.ConfigurationChanged;
import ua.obs.settings.application.ConfigurationEvents;
import ua.obs.settings.domain.ChangeItem;
import ua.obs.settings.domain.ChangeRequest;
import ua.obs.settings.infrastructure.outbox.EventIds;
import ua.obs.settings.infrastructure.outbox.OutboxStore;

/** One ConfigurationChanged per touched namespace, keyed by namespace so a consumer sees them in version order. */
@Component
public class OutboxConfigurationEvents implements ConfigurationEvents {
    static final String TOPIC = "obs.settings.changes.v1";
    private final OutboxStore outbox;

    public OutboxConfigurationEvents(OutboxStore outbox) { this.outbox = outbox; }

    @Override public void applied(ChangeRequest change, long version, Instant appliedAt) {
        Map<String, TreeSet<String>> byNamespace = new TreeMap<>();
        for (ChangeItem item : change.items())
            byNamespace.computeIfAbsent(item.key().namespace(), n -> new TreeSet<>()).add(item.key().value());
        byNamespace.forEach((namespace, keys) -> {
            var event = ConfigurationChanged.newBuilder().setVersion(version).setNamespace(namespace).addAllKeys(keys)
                    .setAppliedAt(Timestamp.newBuilder().setSeconds(appliedAt.getEpochSecond()).setNanos(appliedAt.getNano())).build();
            try {
                outbox.append(new OutboxStore.Message(EventIds.next(appliedAt), TOPIC, namespace,
                        JsonFormat.printer().omittingInsignificantWhitespace().print(event)));
            } catch (InvalidProtocolBufferException failure) {
                throw new IllegalStateException("SETTINGS_EVENT_SERIALIZATION_FAILED", failure);
            }
        });
    }
}
