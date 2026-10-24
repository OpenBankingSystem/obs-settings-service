package ua.obs.settings.infrastructure.events;

import com.google.protobuf.InvalidProtocolBufferException;
import com.google.protobuf.Timestamp;
import com.google.protobuf.util.JsonFormat;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import org.springframework.stereotype.Component;
import ua.obs.settings.api.v1.ConfigurationChanged;
import ua.obs.settings.application.ChangeEventListener;
import ua.obs.settings.domain.ChangeEvent;
import ua.obs.settings.domain.ChangeItem;
import ua.obs.settings.infrastructure.outbox.EventIds;
import ua.obs.settings.infrastructure.outbox.OutboxStore;

/** One ConfigurationChanged per touched namespace after an apply, keyed by namespace so consumers see version order. */
@Component
public class ConfigurationChangePublisher implements ChangeEventListener {
    static final String TOPIC = "obs.settings.changes.v1";
    private final OutboxStore outbox;

    public ConfigurationChangePublisher(OutboxStore outbox) { this.outbox = outbox; }

    @Override public void on(ChangeEvent event) {
        if (!(event instanceof ChangeEvent.Applied applied)) return;
        var change = applied.change();
        var at = change.decidedAt();
        Map<String, TreeSet<String>> byNamespace = new TreeMap<>();
        for (ChangeItem item : change.items())
            byNamespace.computeIfAbsent(item.key().namespace(), n -> new TreeSet<>()).add(item.key().value());
        byNamespace.forEach((namespace, keys) -> {
            var message = ConfigurationChanged.newBuilder().setVersion(change.appliedVersion()).setNamespace(namespace).addAllKeys(keys)
                    .setAppliedAt(Timestamp.newBuilder().setSeconds(at.getEpochSecond()).setNanos(at.getNano())).build();
            try {
                outbox.append(new OutboxStore.Message(EventIds.next(at), TOPIC, namespace,
                        JsonFormat.printer().omittingInsignificantWhitespace().print(message)));
            } catch (InvalidProtocolBufferException failure) {
                throw new IllegalStateException("SETTINGS_EVENT_SERIALIZATION_FAILED", failure);
            }
        });
    }
}
