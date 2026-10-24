package ua.obs.settings.application;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.EnumSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import ua.obs.settings.domain.AccessDenied;
import ua.obs.settings.domain.ChangeItem;
import ua.obs.settings.domain.ChangePolicy;
import ua.obs.settings.domain.ChangeRequest;
import ua.obs.settings.domain.ChangeRequestRepository;
import ua.obs.settings.domain.ChangeStatus;
import ua.obs.settings.domain.Conflict;
import ua.obs.settings.domain.Criticality;
import ua.obs.settings.domain.Employee;
import ua.obs.settings.domain.NotFound;
import ua.obs.settings.domain.Rejection;
import ua.obs.settings.domain.SettingDefinition;
import ua.obs.settings.domain.SettingKey;
import ua.obs.settings.domain.SettingsRepository;

/**
 * Change sets of configuration values. Every apply holds the configuration version lock, so revisions checked
 * under it cannot move before the write, and the version a consumer sees always covers whole change sets.
 */
@Service
public class ManageChanges {
    private static final Logger LOG = LoggerFactory.getLogger(ManageChanges.class);
    private static final String EXPIRY_JOB = "settings-change-expiry";
    private final SettingsRepository settings;
    private final ChangeRequestRepository changes;
    private final AuditLog audit;
    private final ConfigurationEvents events;
    private final Transactions transactions;
    private final Clock clock;
    private final Duration approvalWindow;

    public ManageChanges(SettingsRepository settings, ChangeRequestRepository changes, AuditLog audit, ConfigurationEvents events,
            Transactions transactions, Clock clock, @Value("${settings.approval-window:PT72H}") Duration approvalWindow) {
        if (approvalWindow.compareTo(Duration.ofMinutes(5)) < 0 || approvalWindow.compareTo(Duration.ofDays(30)) > 0)
            throw new IllegalArgumentException("SETTINGS_INVALID_APPROVAL_WINDOW");
        this.settings = settings;
        this.changes = changes;
        this.audit = audit;
        this.events = events;
        this.transactions = transactions;
        this.clock = clock;
        this.approvalWindow = approvalWindow;
    }

    public ChangeRequest propose(Employee employee, IdempotencyKey key, List<ChangeItem> items, String reason) {
        return audited(employee, "SETTINGS_CHANGE_PROPOSED", "SUBMIT", null,
                () -> transactions.write(() -> doPropose(employee, key, items, reason)));
    }

    public ChangeRequest approve(Employee employee, UUID id, String comment) {
        return audited(employee, "SETTINGS_CHANGE_APPROVED", "SIGN", id, () -> transactions.write(() -> {
            var change = locked(id);
            if (change.alreadyDecided(employee, ChangeStatus.APPLIED) || change.alreadyDecided(employee, ChangeStatus.STALE)) return change;
            if (change.expiredAt(now())) return expire(change);
            ChangePolicy.requireApprover(employee, change);
            var definitions = definitions(change.items());
            Instant now = now();
            settings.lockVersion();
            if (!stillValid(change, definitions)) {
                var stale = change.stale(employee.id(), now);
                changes.update(stale);
                audit.employee(employee, "SETTINGS_CHANGE_STALE", "UPDATE", id, 0, "FAILED", "CHANGE_STALE", attributes(stale, definitions));
                return stale;
            }
            audit.employee(employee, "SETTINGS_CHANGE_APPROVED", "SIGN", id, 0, "SUCCESS", null, attributes(change, definitions));
            return apply(employee, change, comment, definitions, now);
        }));
    }

    public ChangeRequest reject(Employee employee, UUID id, String comment) {
        return audited(employee, "SETTINGS_CHANGE_REJECTED", "CANCEL", id, () -> transactions.write(() -> {
            var change = locked(id);
            if (change.alreadyDecided(employee, ChangeStatus.REJECTED)) return change;
            if (change.expiredAt(now())) return expire(change);
            ChangePolicy.requireApprover(employee, change);
            var rejected = change.rejected(employee.id(), comment, now());
            changes.update(rejected);
            audit.employee(employee, "SETTINGS_CHANGE_REJECTED", "CANCEL", id, 0, "SUCCESS", null, Map.of());
            return rejected;
        }));
    }

    public ChangeRequest cancel(Employee employee, UUID id, String comment) {
        return audited(employee, "SETTINGS_CHANGE_CANCELLED", "CANCEL", id, () -> transactions.write(() -> {
            var change = locked(id);
            if (change.alreadyDecided(employee, ChangeStatus.CANCELLED)) return change;
            if (change.expiredAt(now())) return expire(change);
            var cancelled = change.cancelled(employee, comment, now());
            changes.update(cancelled);
            audit.employee(employee, "SETTINGS_CHANGE_CANCELLED", "CANCEL", id, 0, "SUCCESS", null, Map.of());
            return cancelled;
        }));
    }

    /** Closes pending requests whose approval window passed; returns how many it closed. */
    public int expireDue(int limit) {
        return transactions.write(() -> {
            var due = changes.lockExpired(now(), limit);
            due.forEach(this::expire);
            return due.size();
        });
    }

    private ChangeRequest doPropose(Employee employee, IdempotencyKey key, List<ChangeItem> items, String reason) {
        String fingerprint = fingerprint(items, reason);
        var replay = changes.byIdempotencyKey(employee.id(), key.value());
        if (replay.isPresent()) return replayed(replay.get(), fingerprint);
        var definitions = definitions(items);
        for (var item : items) definitions.get(item.key()).validate(item.scope(), item.value());
        var criticalities = definitions.values().stream().map(SettingDefinition::criticality)
                .collect(Collectors.toCollection(() -> EnumSet.noneOf(Criticality.class)));
        criticalities.forEach(criticality -> ChangePolicy.requireProposer(employee, criticality));
        boolean requiresApproval = criticalities.contains(Criticality.SECURITY);
        Instant now = now();
        var change = ChangeRequest.propose(UUID.randomUUID(), items, reason, employee, requiresApproval, now, approvalWindow);
        // Immediate applies serialize on the version lock before reading revisions; approvals re-check later.
        if (!requiresApproval) settings.lockVersion();
        if (!revisionsMatch(items)) throw new Conflict("REVISION_MISMATCH");
        if (!changes.insert(change, key.value(), fingerprint)) {
            return replayed(changes.byIdempotencyKey(employee.id(), key.value()).orElseThrow(() -> new Conflict("IDEMPOTENCY_KEY_REUSED")),
                    fingerprint);
        }
        audit.employee(employee, "SETTINGS_CHANGE_PROPOSED", "SUBMIT", change.id(), 0, "SUCCESS", null, attributes(change, definitions));
        return requiresApproval ? change : apply(employee, change, null, definitions, now);
    }

    private ChangeRequest apply(Employee decider, ChangeRequest change, String comment, Map<SettingKey, SettingDefinition> definitions,
            Instant now) {
        long version = settings.apply(change, decider.id(), now);
        var applied = change.applied(decider.id(), comment, now, version);
        changes.update(applied);
        events.applied(applied, version, now);
        audit.employee(decider, "SETTINGS_CHANGE_APPLIED", "UPDATE", change.id(), version, "SUCCESS", null, attributes(applied, definitions));
        return applied;
    }

    private ChangeRequest expire(ChangeRequest change) {
        var expired = change.expired();
        changes.update(expired);
        audit.system(EXPIRY_JOB, "SETTINGS_CHANGE_EXPIRED", "CANCEL", change.id());
        return expired;
    }

    private boolean stillValid(ChangeRequest change, Map<SettingKey, SettingDefinition> definitions) {
        try {
            for (var item : change.items()) definitions.get(item.key()).validate(item.scope(), item.value());
        } catch (Rejection catalogueChanged) {
            return false;
        }
        return revisionsMatch(change.items());
    }

    private boolean revisionsMatch(List<ChangeItem> items) {
        var current = settings.revisions(items);
        return items.stream().allMatch(item -> current.getOrDefault(item.slot(), 0L) == item.expectedRevision());
    }

    private Map<SettingKey, SettingDefinition> definitions(List<ChangeItem> items) {
        var keys = items.stream().map(ChangeItem::key).distinct().toList();
        var found = settings.definitions(keys);
        if (found.size() != keys.size()) throw new NotFound("SETTING_NOT_FOUND");
        return found;
    }

    private ChangeRequest locked(UUID id) { return changes.lock(id).orElseThrow(() -> new NotFound("CHANGE_NOT_FOUND")); }

    private static ChangeRequest replayed(ChangeRequestRepository.Receipt receipt, String fingerprint) {
        if (!receipt.fingerprint().equals(fingerprint)) throw new Conflict("IDEMPOTENCY_KEY_REUSED");
        return receipt.change();
    }

    private static Map<String, String> attributes(ChangeRequest change, Map<SettingKey, SettingDefinition> definitions) {
        boolean security = definitions.values().stream().anyMatch(d -> d.criticality() == Criticality.SECURITY);
        String namespaces = change.items().stream().map(i -> i.key().namespace()).distinct().sorted().collect(Collectors.joining(","));
        return Map.of("settings.criticality", security ? "SECURITY" : "STANDARD", "settings.items", Integer.toString(change.items().size()),
                "settings.namespaces", namespaces.length() > 200 ? namespaces.substring(0, 200) : namespaces);
    }

    /** A refused attempt is recorded after the rollback in its own transaction, then the refusal propagates. */
    private <T> T audited(Employee employee, String action, String operation, UUID changeId, Supplier<T> work) {
        try {
            return work.get();
        } catch (Rejection refused) {
            String outcome = refused instanceof AccessDenied ? "DENIED" : "FAILED";
            try {
                transactions.independently(() -> audit.employee(employee, action, operation, changeId, 0, outcome, refused.code(), Map.of()));
            } catch (RuntimeException unavailable) {
                LOG.error("Audit of refused {} unavailable: {}", action, unavailable.getClass().getSimpleName());
            }
            throw refused;
        }
    }

    private static String fingerprint(List<ChangeItem> items, String reason) {
        var canonical = new StringBuilder();
        for (var item : items) canonical.append(item.canonical()).append('\n');
        canonical.append(reason == null ? "" : reason.strip());
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(canonical.toString().getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    private Instant now() { return clock.instant(); }
}
