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
import java.util.stream.Collectors;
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
import ua.obs.settings.application.ChangeAttempt;
import ua.obs.settings.application.ChangeEventListener;
import ua.obs.settings.application.RefusalAudit;
import ua.obs.settings.domain.ChangeEvent;
import ua.obs.settings.domain.ChangeRequest;
import ua.obs.settings.domain.Employee;
import ua.obs.settings.infrastructure.outbox.EventIds;
import ua.obs.settings.infrastructure.outbox.OutboxStore;

/**
 * AuditEvent v1 to obs.audit.events.v1 through the outbox. Only technical metadata leaves the service:
 * the change id, its counts and namespaces, never values, reasons or comments.
 */
@Component
public class OutboxAuditTrail implements ChangeEventListener, RefusalAudit {
    static final String TOPIC = "obs.audit.events.v1";
    private static final String EXPIRY_JOB = "settings-change-expiry";
    private static final Pattern OPAQUE = Pattern.compile("[A-Za-z0-9._:-]{1,64}");
    private record Action(String name, AuditOperation operation) { }
    private final OutboxStore outbox;
    private final Clock clock;
    private final String source;

    public OutboxAuditTrail(OutboxStore outbox, Clock clock, @Value("${spring.application.name:obs-settings-service}") String source) {
        this.outbox = outbox;
        this.clock = clock;
        this.source = source;
    }

    @Override public void on(ChangeEvent event) {
        var change = event.change();
        var attributes = attributes(change);
        switch (event) {
            case ChangeEvent.Proposed e -> employee(e.actor(), action("PROPOSED", AuditOperation.AUDIT_OPERATION_SUBMIT), change.id(), 0,
                    null, attributes);
            case ChangeEvent.Approved e -> employee(e.actor(), action("APPROVED", AuditOperation.AUDIT_OPERATION_SIGN), change.id(), 0,
                    null, attributes);
            case ChangeEvent.Applied e -> employee(e.actor(), action("APPLIED", AuditOperation.AUDIT_OPERATION_UPDATE), change.id(),
                    change.appliedVersion(), null, attributes);
            case ChangeEvent.WentStale e -> employee(e.actor(), action("STALE", AuditOperation.AUDIT_OPERATION_UPDATE), change.id(), 0,
                    "CHANGE_STALE", attributes);
            case ChangeEvent.Rejected e -> employee(e.actor(), action("REJECTED", AuditOperation.AUDIT_OPERATION_CANCEL), change.id(), 0,
                    null, Map.of());
            case ChangeEvent.Cancelled e -> employee(e.actor(), action("CANCELLED", AuditOperation.AUDIT_OPERATION_CANCEL), change.id(), 0,
                    null, Map.of());
            case ChangeEvent.Expired e -> append(AuditActor.newBuilder().setType(AuditActorType.AUDIT_ACTOR_TYPE_SYSTEM).setId(EXPIRY_JOB),
                    AuditAccess.newBuilder().setChannel(AuditChannel.AUDIT_CHANNEL_SYSTEM),
                    action("EXPIRED", AuditOperation.AUDIT_OPERATION_CANCEL), change.id(), 0, AuditOutcome.AUDIT_OUTCOME_SUCCESS, null, Map.of());
        }
    }

    @Override public void refused(Employee employee, ChangeAttempt attempt, UUID changeId, boolean denied, String reasonCode) {
        var action = switch (attempt) {
            case PROPOSE -> action("PROPOSED", AuditOperation.AUDIT_OPERATION_SUBMIT);
            case APPROVE -> action("APPROVED", AuditOperation.AUDIT_OPERATION_SIGN);
            case REJECT -> action("REJECTED", AuditOperation.AUDIT_OPERATION_CANCEL);
            case CANCEL -> action("CANCELLED", AuditOperation.AUDIT_OPERATION_CANCEL);
        };
        append(actor(employee), access(employee), action, changeId, 0,
                denied ? AuditOutcome.AUDIT_OUTCOME_DENIED : AuditOutcome.AUDIT_OUTCOME_FAILED, reasonCode, Map.of());
    }

    private void employee(Employee employee, Action action, UUID changeId, long revision, String failure, Map<String, String> attributes) {
        append(actor(employee), access(employee), action, changeId, revision,
                failure == null ? AuditOutcome.AUDIT_OUTCOME_SUCCESS : AuditOutcome.AUDIT_OUTCOME_FAILED, failure, attributes);
    }

    private static Action action(String suffix, AuditOperation operation) { return new Action("SETTINGS_CHANGE_" + suffix, operation); }

    private static AuditActor.Builder actor(Employee employee) {
        return AuditActor.newBuilder().setType(AuditActorType.AUDIT_ACTOR_TYPE_EMPLOYEE).setId(employee.id().toString());
    }

    private static AuditAccess.Builder access(Employee employee) {
        var access = AuditAccess.newBuilder().setChannel(AuditChannel.AUDIT_CHANNEL_BACKOFFICE);
        if (employee.sessionId() != null && OPAQUE.matcher(employee.sessionId()).matches()) access.setSessionId(employee.sessionId());
        if (employee.ipAddress() != null) access.setIpAddress(InetAddress.ofLiteral(employee.ipAddress()).getHostAddress());
        return access;
    }

    private static Map<String, String> attributes(ChangeRequest change) {
        String namespaces = change.items().stream().map(i -> i.key().namespace()).distinct().sorted().collect(Collectors.joining(","));
        return Map.of("settings.criticality", change.requiresApproval() ? "SECURITY" : "STANDARD",
                "settings.items", Integer.toString(change.items().size()),
                "settings.namespaces", namespaces.length() > 200 ? namespaces.substring(0, 200) : namespaces);
    }

    private void append(AuditActor.Builder actor, AuditAccess.Builder access, Action action, UUID changeId, long revision,
            AuditOutcome outcome, String reason, Map<String, String> attributes) {
        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        UUID id = EventIds.next(now);
        var event = AuditEvent.newBuilder().setSchemaVersion(1).setEventId(id.toString())
                .setOccurredAt(Timestamp.newBuilder().setSeconds(now.getEpochSecond()).setNanos(now.getNano()))
                .setSource(source).setAction(action.name()).setOperation(action.operation()).setOutcome(outcome)
                .setActor(actor).setAccess(access).putAllAttributes(attributes);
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
