package ua.obs.settings.infrastructure.audit;

import com.google.protobuf.InvalidProtocolBufferException;
import com.google.protobuf.Timestamp;
import com.google.protobuf.util.JsonFormat;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import ua.obs.audit.api.v1.AuditAccess;
import ua.obs.audit.api.v1.AuditActor;
import ua.obs.audit.api.v1.AuditActorType;
import ua.obs.audit.api.v1.AuditChannel;
import ua.obs.audit.api.v1.AuditEvent;
import ua.obs.audit.api.v1.AuditOperation;
import ua.obs.audit.api.v1.AuditOutcome;
import ua.obs.audit.api.v1.AuditResource;
import ua.obs.settings.application.AuditLog;
import ua.obs.settings.domain.Employee;
import ua.obs.settings.infrastructure.outbox.EventIds;
import ua.obs.settings.infrastructure.outbox.OutboxStore;

/**
 * AuditEvent v1 to obs.audit.events.v1 through the outbox. Only technical metadata leaves the service:
 * the change id, its counts and namespaces, never values, reasons or comments.
 */
@Component
public class OutboxAuditLog implements AuditLog {
    static final String TOPIC = "obs.audit.events.v1";
    private static final Pattern OPAQUE = Pattern.compile("[A-Za-z0-9._:-]{1,64}");
    private final OutboxStore outbox;
    private final Clock clock;
    private final String source;

    public OutboxAuditLog(OutboxStore outbox, Clock clock, @Value("${spring.application.name:obs-settings-service}") String source) {
        this.outbox = outbox;
        this.clock = clock;
        this.source = source;
    }

    @Override public void employee(Employee employee, String action, String operation, UUID changeId, long revision, String outcome,
            String reason, Map<String, String> attributes) {
        var access = AuditAccess.newBuilder().setChannel(AuditChannel.AUDIT_CHANNEL_BACKOFFICE);
        if (employee.sessionId() != null && OPAQUE.matcher(employee.sessionId()).matches()) access.setSessionId(employee.sessionId());
        if (employee.ipAddress() != null) access.setIpAddress(InetAddress.ofLiteral(employee.ipAddress()).getHostAddress());
        var actor = AuditActor.newBuilder().setType(AuditActorType.AUDIT_ACTOR_TYPE_EMPLOYEE).setId(employee.id().toString());
        append(actor, access, action, operation, changeId, revision, outcome, reason, attributes);
    }

    @Override public void system(String job, String action, String operation, UUID changeId) {
        var actor = AuditActor.newBuilder().setType(AuditActorType.AUDIT_ACTOR_TYPE_SYSTEM).setId(job);
        append(actor, AuditAccess.newBuilder().setChannel(AuditChannel.AUDIT_CHANNEL_SYSTEM), action, operation, changeId, 0, "SUCCESS",
                null, Map.of());
    }

    private void append(AuditActor.Builder actor, AuditAccess.Builder access, String action, String operation, UUID changeId, long revision,
            String outcome, String reason, Map<String, String> attributes) {
        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        UUID id = EventIds.next(now);
        var event = AuditEvent.newBuilder().setSchemaVersion(1).setEventId(id.toString())
                .setOccurredAt(Timestamp.newBuilder().setSeconds(now.getEpochSecond()).setNanos(now.getNano()))
                .setSource(source).setAction(action).setOperation(AuditOperation.valueOf("AUDIT_OPERATION_" + operation))
                .setOutcome(AuditOutcome.valueOf("AUDIT_OUTCOME_" + outcome)).setActor(actor).setAccess(access).putAllAttributes(attributes);
        if (reason != null) event.setReasonCode(reason);
        if (changeId != null) {
            var resource = AuditResource.newBuilder().setType("SETTINGS_CHANGE").setId(changeId.toString());
            if (revision > 0) resource.setRevision(revision);
            event.setResource(resource);
        }
        try {
            String json = JsonFormat.printer().omittingInsignificantWhitespace().print(event.build());
            if (json.getBytes(StandardCharsets.UTF_8).length > 65536) throw new IllegalStateException("AUDIT_RECORD_TOO_LARGE");
            outbox.append(new OutboxStore.Message(id, TOPIC, actor.getId(), json));
        } catch (InvalidProtocolBufferException failure) {
            throw new IllegalStateException("AUDIT_SERIALIZATION_FAILED", failure);
        }
    }
}
