package ua.obs.settings.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static ua.obs.settings.domain.SettingDefinitionTest.assertCode;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ChangeRequestTest {
    static final Instant NOW = Instant.parse("2026-10-24T10:00:00Z");
    final Employee admin = new Employee(UUID.randomUUID(), Set.of(Role.ADMIN), null, null);
    final Employee security = new Employee(UUID.randomUUID(), Set.of(Role.SECURITY), null, "192.0.2.1");
    final Employee manager = new Employee(UUID.randomUUID(), Set.of(Role.MANAGER), null, null);
    final Employee regulator = new Employee(UUID.randomUUID(), Set.of(Role.REGULATOR), null, null);
    final ChangeItem item = new ChangeItem(new SettingKey("auth.password.min-length"), Scope.GLOBAL, ChangeOperation.SET,
            new SettingValue.IntValue(14), 0);

    @Test void securityChangesNeedAnotherApprover() {
        ChangePolicy.requireProposer(admin, Criticality.SECURITY);
        ChangePolicy.requireProposer(security, Criticality.SECURITY);
        assertCode(() -> ChangePolicy.requireProposer(manager, Criticality.SECURITY), "SECURITY_SETTING_CHANGE_DENIED");
        assertCode(() -> ChangePolicy.requireProposer(regulator, Criticality.STANDARD), "SETTING_CHANGE_DENIED");
        assertCode(() -> ChangePolicy.requireProposer(security, Criticality.STANDARD), "SETTING_CHANGE_DENIED");

        var bySecurity = ChangeRequest.propose(UUID.randomUUID(), List.of(item), "SEC-1", security, true, NOW, Duration.ofHours(72));
        assertCode(() -> ChangePolicy.requireApprover(security, bySecurity), "FOUR_EYES_REQUIRED");
        assertCode(() -> ChangePolicy.requireApprover(admin, bySecurity), "APPROVAL_DENIED");
        var superAdmin = new Employee(UUID.randomUUID(), Set.of(Role.SUPER_ADMIN), null, null);
        ChangePolicy.requireApprover(superAdmin, bySecurity);
    }

    @Test void terminalStatesNeverChange() {
        var change = ChangeRequest.propose(UUID.randomUUID(), List.of(item), "SEC-2", admin, true, NOW, Duration.ofHours(1));
        var applied = change.applied(security.id(), null, NOW, 7);
        assertThat(applied.status()).isEqualTo(ChangeStatus.APPLIED);
        assertThat(applied.alreadyDecided(security, ChangeStatus.APPLIED)).isTrue();
        assertCode(() -> applied.rejected(security.id(), "late", NOW), "CHANGE_ALREADY_DECIDED");
        assertCode(() -> change.rejected(security.id(), " ", NOW), "REJECTION_COMMENT_REQUIRED");
        assertCode(() -> change.cancelled(security, null, NOW), "ONLY_AUTHOR_CANCELS");
        assertThat(change.expiredAt(NOW.plus(Duration.ofHours(1)))).isTrue();
        assertThat(change.expired().decidedAt()).isEqualTo(change.expiresAt());
    }

    @Test void oneValuePerSlot() {
        assertCode(() -> ChangeRequest.propose(UUID.randomUUID(), List.of(item, item), "x", admin, true, NOW, Duration.ofHours(1)),
                "DUPLICATE_CHANGE_SLOT");
        assertCode(() -> ChangeRequest.propose(UUID.randomUUID(), List.of(item), " ", admin, true, NOW, Duration.ofHours(1)), "INVALID_REASON");
        assertCode(() -> new ChangeItem(item.key(), Scope.GLOBAL, ChangeOperation.RESET, new SettingValue.IntValue(1), 1), "INVALID_CHANGE_ITEM");
    }

    @Test void employeesWithoutKnownRolesAreRefused() {
        assertCode(() -> new Employee(UUID.randomUUID(), Set.of(), null, null), "EMPLOYEE_HAS_NO_ROLE");
        assertCode(() -> new Employee(UUID.randomUUID(), Set.of(Role.ADMIN), null, "not-an-ip"), "INVALID_IP_ADDRESS");
    }
}
