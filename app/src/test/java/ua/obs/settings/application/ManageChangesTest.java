package ua.obs.settings.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.SimpleTransactionStatus;
import ua.obs.settings.domain.*;

class ManageChangesTest {
    static final SettingKey MIN_LENGTH = new SettingKey("auth.password.min-length");
    static final SettingKey INSTANT = new SettingKey("payments.instant.enabled");
    final MutableClock clock = new MutableClock(Instant.parse("2026-10-24T10:00:00Z"));
    final InMemorySettings settings = new InMemorySettings();
    final InMemoryChanges changes = new InMemoryChanges();
    final List<String> audit = new ArrayList<>();
    final List<Long> events = new ArrayList<>();
    final ManageChanges manage = new ManageChanges(settings, changes, new AuditLog() {
        @Override public void employee(Employee e, String action, String op, UUID id, long rev, String outcome, String reason, Map<String, String> a) {
            audit.add(action + ":" + outcome + (reason == null ? "" : ":" + reason));
        }
        @Override public void system(String job, String action, String op, UUID id) { audit.add(action + ":SYSTEM"); }
    }, (change, version, at) -> events.add(version), new Transactions(new NoTransactions()), clock, Duration.ofHours(72));
    final Employee manager = employee(Role.MANAGER);
    final Employee admin = employee(Role.ADMIN);
    final Employee security = employee(Role.SECURITY);

    @Test void standardChangeAppliesAtOnce() {
        var flag = new SettingValue.FlagValue(new FeatureFlagRule(true, 10, Set.of(), Set.of(), Set.of()));
        var change = manage.propose(manager, new IdempotencyKey("k1"), List.of(set(INSTANT, flag, 0)), "PAY-12 pilot");
        assertThat(change.status()).isEqualTo(ChangeStatus.APPLIED);
        assertThat(change.appliedVersion()).isEqualTo(1);
        assertThat(settings.value(INSTANT)).isEqualTo(flag);
        assertThat(events).containsExactly(1L);
        assertThat(audit).containsExactly("SETTINGS_CHANGE_PROPOSED:SUCCESS", "SETTINGS_CHANGE_APPLIED:SUCCESS");
    }

    @Test void securityChangeWaitsForASecondEmployee() {
        var change = manage.propose(admin, new IdempotencyKey("k2"), List.of(set(MIN_LENGTH, new SettingValue.IntValue(14), 0)), "SEC-7");
        assertThat(change.status()).isEqualTo(ChangeStatus.PENDING_APPROVAL);
        assertThat(settings.value(MIN_LENGTH)).isNull();

        assertThatThrownBy(() -> manage.approve(admin, change.id(), null)).isInstanceOf(AccessDenied.class);
        assertThat(audit).contains("SETTINGS_CHANGE_APPROVED:DENIED:FOUR_EYES_REQUIRED");

        var approved = manage.approve(security, change.id(), "ok");
        assertThat(approved.status()).isEqualTo(ChangeStatus.APPLIED);
        assertThat(approved.decidedBy()).isEqualTo(security.id());
        assertThat(settings.value(MIN_LENGTH)).isEqualTo(new SettingValue.IntValue(14));
        // A retried approval returns the stored result instead of failing.
        assertThat(manage.approve(security, change.id(), "ok").appliedVersion()).isEqualTo(approved.appliedVersion());
    }

    @Test void managersCannotTouchSecuritySettings() {
        assertThatThrownBy(() -> manage.propose(manager, new IdempotencyKey("k3"), List.of(set(MIN_LENGTH, new SettingValue.IntValue(14), 0)), "x"))
                .isInstanceOf(AccessDenied.class);
        assertThat(audit).containsExactly("SETTINGS_CHANGE_PROPOSED:DENIED:SECURITY_SETTING_CHANGE_DENIED");
    }

    @Test void idempotencyKeyReplaysOrConflicts() {
        var items = List.of(set(MIN_LENGTH, new SettingValue.IntValue(14), 0));
        var first = manage.propose(admin, new IdempotencyKey("k4"), items, "SEC-8");
        assertThat(manage.propose(admin, new IdempotencyKey("k4"), items, "SEC-8").id()).isEqualTo(first.id());
        assertThatThrownBy(() -> manage.propose(admin, new IdempotencyKey("k4"), List.of(set(MIN_LENGTH, new SettingValue.IntValue(16), 0)), "SEC-8"))
                .isInstanceOf(Conflict.class);
    }

    @Test void secondApprovalOfTheSameSlotGoesStale() {
        var first = manage.propose(admin, new IdempotencyKey("a"), List.of(set(MIN_LENGTH, new SettingValue.IntValue(14), 0)), "SEC-9");
        var second = manage.propose(employee(Role.ADMIN), new IdempotencyKey("b"), List.of(set(MIN_LENGTH, new SettingValue.IntValue(16), 0)), "SEC-10");
        manage.approve(security, first.id(), null);
        var stale = manage.approve(security, second.id(), null);
        assertThat(stale.status()).isEqualTo(ChangeStatus.STALE);
        assertThat(settings.value(MIN_LENGTH)).isEqualTo(new SettingValue.IntValue(14));
    }

    @Test void outdatedRevisionIsRefusedOnProposal() {
        manage.propose(manager, new IdempotencyKey("c"), List.of(set(INSTANT, new SettingValue.FlagValue(FeatureFlagRule.off()), 0)), "x");
        assertThatThrownBy(() -> manage.propose(manager, new IdempotencyKey("d"),
                List.of(set(INSTANT, new SettingValue.FlagValue(FeatureFlagRule.off()), 0)), "y")).isInstanceOf(Conflict.class);
    }

    @Test void undecidedRequestsExpire() {
        var change = manage.propose(admin, new IdempotencyKey("e"), List.of(set(MIN_LENGTH, new SettingValue.IntValue(14), 0)), "SEC-11");
        clock.advance(Duration.ofHours(73));
        assertThat(manage.approve(security, change.id(), null).status()).isEqualTo(ChangeStatus.EXPIRED);
        assertThat(settings.value(MIN_LENGTH)).isNull();
        assertThat(audit).contains("SETTINGS_CHANGE_EXPIRED:SYSTEM");
    }

    @Test void valuesOutsideGuardrailsAreRefused() {
        assertThatThrownBy(() -> manage.propose(admin, new IdempotencyKey("f"), List.of(set(MIN_LENGTH, new SettingValue.IntValue(4), 0)), "x"))
                .isInstanceOf(InvalidValue.class);
    }

    private static ChangeItem set(SettingKey key, SettingValue value, long revision) {
        return new ChangeItem(key, Scope.GLOBAL, ChangeOperation.SET, value, revision);
    }

    private static Employee employee(Role role) { return new Employee(UUID.randomUUID(), Set.of(role), null, null); }

    static final class MutableClock extends Clock {
        private Instant now;
        MutableClock(Instant now) { this.now = now; }
        void advance(Duration by) { now = now.plus(by); }
        @Override public Instant instant() { return now; }
        @Override public java.time.ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(java.time.ZoneId zone) { return this; }
    }

    static final class NoTransactions implements PlatformTransactionManager {
        @Override public TransactionStatus getTransaction(TransactionDefinition definition) { return new SimpleTransactionStatus(); }
        @Override public void commit(TransactionStatus status) { }
        @Override public void rollback(TransactionStatus status) { }
    }

    static final class InMemorySettings implements SettingsRepository {
        record Slot(SettingValue value, long revision) { }
        final Map<SettingKey, SettingDefinition> definitions = new LinkedHashMap<>();
        final Map<String, Slot> slots = new HashMap<>();
        long version;

        InMemorySettings() {
            definitions.put(MIN_LENGTH, new SettingDefinition(MIN_LENGTH, "obs-auth-service", SettingType.INTEGER, Criticality.SECURITY,
                    Set.of(ScopeType.GLOBAL), new SettingValue.IntValue(12), new Constraints(8L, 128L, null, null, null, null, List.of(), null),
                    "min", false));
            definitions.put(INSTANT, new SettingDefinition(INSTANT, "obs-payment-service", SettingType.FEATURE_FLAG, Criticality.STANDARD,
                    Set.of(ScopeType.GLOBAL), new SettingValue.FlagValue(FeatureFlagRule.off()), Constraints.NONE, "instant", false));
        }

        SettingValue value(SettingKey key) {
            var slot = slots.get(key + "@global");
            return slot == null ? null : slot.value();
        }

        @Override public Map<SettingKey, SettingDefinition> definitions(Collection<SettingKey> keys) {
            var found = new HashMap<SettingKey, SettingDefinition>();
            keys.forEach(k -> { if (definitions.containsKey(k)) found.put(k, definitions.get(k)); });
            return found;
        }
        @Override public List<Setting> settings(Collection<String> namespaces) { return List.of(); }
        @Override public Optional<Setting> setting(SettingKey key) { return Optional.empty(); }
        @Override public Map<String, Long> revisions(Collection<ChangeItem> items) {
            var result = new HashMap<String, Long>();
            items.forEach(i -> { if (slots.containsKey(i.slot())) result.put(i.slot(), slots.get(i.slot()).revision()); });
            return result;
        }
        @Override public long lockVersion() { return version; }
        @Override public long version() { return version; }
        @Override public long apply(ChangeRequest change, UUID approver, Instant now) {
            version++;
            for (var item : change.items()) {
                long revision = slots.containsKey(item.slot()) ? slots.get(item.slot()).revision() + 1 : 1;
                slots.put(item.slot(), new Slot(item.value(), revision));
            }
            return version;
        }
        @Override public List<HistoryEntry> history(SettingKey key, Long beforeSequence, int limit) { return List.of(); }
    }

    static final class InMemoryChanges implements ChangeRequestRepository {
        final Map<UUID, ChangeRequest> byId = new LinkedHashMap<>();
        final Map<String, Receipt> byKey = new HashMap<>();

        @Override public boolean insert(ChangeRequest change, String key, String fingerprint) {
            if (byKey.containsKey(change.author() + key)) return false;
            byId.put(change.id(), change);
            byKey.put(change.author() + key, new Receipt(change, fingerprint));
            return true;
        }
        @Override public Optional<Receipt> byIdempotencyKey(UUID author, String key) {
            var receipt = byKey.get(author + key);
            return receipt == null ? Optional.empty() : Optional.of(new Receipt(byId.get(receipt.change().id()), receipt.fingerprint()));
        }
        @Override public Optional<ChangeRequest> find(UUID id) { return Optional.ofNullable(byId.get(id)); }
        @Override public Optional<ChangeRequest> lock(UUID id) { return find(id); }
        @Override public void update(ChangeRequest change) {
            if (byId.get(change.id()).status() != ChangeStatus.PENDING_APPROVAL) throw new IllegalStateException("not pending");
            byId.put(change.id(), change);
        }
        @Override public Page list(Set<ChangeStatus> statuses, Long before, int limit) { return new Page(List.copyOf(byId.values()), null); }
        @Override public List<ChangeRequest> lockExpired(Instant now, int limit) {
            return byId.values().stream().filter(c -> c.expiredAt(now)).limit(limit).toList();
        }
    }
}
