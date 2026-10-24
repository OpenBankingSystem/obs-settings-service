package ua.obs.settings.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static ua.obs.settings.domain.SettingDefinitionTest.assertCode;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ChangeRequestTest {
    static final Instant NOW = Instant.parse("2026-10-24T10:00:00Z");
    static final Duration WINDOW = Duration.ofHours(72);
    final Employee admin = employee(Role.ADMIN);
    final Employee security = new Employee(UUID.randomUUID(), Set.of(Role.SECURITY), null, "192.0.2.1");
    final Employee manager = employee(Role.MANAGER);
    final Employee regulator = employee(Role.REGULATOR);
    final ChangeItem minLength = new ChangeItem(SettingDefinitionTest.PASSWORD_MIN.key(), Scope.GLOBAL, ChangeOperation.SET,
            new SettingValue.IntValue(14), 0);
    final ChangeSet securitySet = ChangeSet.of(List.of(minLength), Map.of(minLength.key(), SettingDefinitionTest.PASSWORD_MIN));

    @Test void proposerRolesFollowCriticality() {
        ChangePolicy.requireProposer(admin, Criticality.SECURITY);
        ChangePolicy.requireProposer(security, Criticality.SECURITY);
        assertCode(() -> ChangePolicy.requireProposer(manager, Criticality.SECURITY), "SECURITY_SETTING_CHANGE_DENIED");
        assertCode(() -> ChangePolicy.requireProposer(regulator, Criticality.STANDARD), "SETTING_CHANGE_DENIED");
        assertCode(() -> ChangePolicy.requireProposer(security, Criticality.STANDARD), "SETTING_CHANGE_DENIED");
        assertCode(() -> ChangeRequest.propose(UUID.randomUUID(), securitySet, Map.of(), "x", manager, NOW, WINDOW),
                "SECURITY_SETTING_CHANGE_DENIED");
    }

    @Test void approvalComputesWritesAndRaisesEvents() {
        var proposal = ChangeRequest.propose(UUID.randomUUID(), securitySet, Map.of(), "SEC-1", security, NOW, WINDOW);
        assertThat(proposal.events()).singleElement().isInstanceOf(ChangeEvent.Proposed.class);
        var pending = proposal.change();
        assertThat(pending.requiresApproval()).isTrue();
        assertCode(() -> pending.approve(security, Optional.of(securitySet), Map.of(), 4, null, NOW), "FOUR_EYES_REQUIRED");
        assertCode(() -> pending.approve(admin, Optional.of(securitySet), Map.of(), 4, null, NOW), "APPROVAL_DENIED");
        assertCode(() -> pending.applyImmediately(security, securitySet, Map.of(), 4, NOW), "APPROVAL_REQUIRED");

        var approver = employee(Role.SUPER_ADMIN);
        var outcome = pending.approve(approver, Optional.of(securitySet), Map.of(), 4, "ok", NOW);
        assertThat(outcome.change().status()).isEqualTo(ChangeStatus.APPLIED);
        assertThat(outcome.change().appliedVersion()).isEqualTo(5);
        assertThat(outcome.applied().writes()).singleElement().satisfies(w -> {
            assertThat(w.oldValue()).isNull();
            assertThat(w.revision()).isEqualTo(1);
        });
        assertThat(outcome.events()).map(e -> e.getClass().getSimpleName()).containsExactly("Approved", "Applied");
        // A retried approval changes nothing and raises nothing.
        assertThat(outcome.change().approve(approver, Optional.of(securitySet), Map.of(), 5, "ok", NOW).changed()).isFalse();
    }

    @Test void movedSlotsOrCatalogueMakeTheRequestStale() {
        var pending = ChangeRequest.propose(UUID.randomUUID(), securitySet, Map.of(), "SEC-2", admin, NOW, WINDOW).change();
        var moved = Map.of(minLength.slot(), new SlotState(new SettingValue.IntValue(16), 1));
        assertThat(pending.approve(security, Optional.of(securitySet), moved, 1, null, NOW).change().status()).isEqualTo(ChangeStatus.STALE);
        assertThat(pending.approve(security, Optional.empty(), Map.of(), 1, null, NOW).applied()).isNull();
        assertCode(() -> ChangeRequest.propose(UUID.randomUUID(), securitySet, moved, "SEC-3", admin, NOW, WINDOW), "REVISION_MISMATCH");
    }

    @Test void terminalStatesNeverChange() {
        var pending = ChangeRequest.propose(UUID.randomUUID(), securitySet, Map.of(), "SEC-4", admin, NOW, Duration.ofHours(1)).change();
        assertCode(() -> pending.reject(security, " ", NOW), "REJECTION_COMMENT_REQUIRED");
        assertCode(() -> pending.cancel(security, null, NOW), "ONLY_AUTHOR_CANCELS");
        var rejected = pending.reject(security, "no ticket", NOW).change();
        assertCode(() -> rejected.cancel(admin, null, NOW), "CHANGE_ALREADY_DECIDED");
        var expired = pending.approve(security, Optional.of(securitySet), Map.of(), 0, null, NOW.plus(Duration.ofHours(2)));
        assertThat(expired.change().status()).isEqualTo(ChangeStatus.EXPIRED);
        assertThat(expired.events()).singleElement().isInstanceOf(ChangeEvent.Expired.class);
        assertCode(() -> pending.expireAt(NOW), "CHANGE_NOT_EXPIRED");
    }

    @Test void restoreRefusesStatesNoTransitionProduces() {
        UUID author = UUID.randomUUID();
        assertThatThrownBy(() -> ChangeRequest.restore(UUID.randomUUID(), ChangeStatus.APPLIED, List.of(minLength), "x", author, NOW,
                NOW.plus(WINDOW), true, author, NOW, null, 3)).hasMessage("INCONSISTENT_CHANGE_REQUEST");
        assertThatThrownBy(() -> ChangeRequest.restore(UUID.randomUUID(), ChangeStatus.APPLIED, List.of(minLength), "x", author, NOW,
                NOW.plus(WINDOW), false, author, NOW, null, 0)).hasMessage("INCONSISTENT_CHANGE_REQUEST");
        assertThatThrownBy(() -> ChangeRequest.restore(UUID.randomUUID(), ChangeStatus.PENDING_APPROVAL, List.of(minLength), "x", author,
                NOW, NOW.plus(WINDOW), true, null, NOW, null, 0)).hasMessage("INCONSISTENT_CHANGE_REQUEST");
    }

    @Test void oneValuePerSlot() {
        var twice = ChangeSet.of(List.of(minLength, minLength), Map.of(minLength.key(), SettingDefinitionTest.PASSWORD_MIN));
        assertCode(() -> ChangeRequest.propose(UUID.randomUUID(), twice, Map.of(), "x", admin, NOW, WINDOW), "DUPLICATE_CHANGE_SLOT");
        assertCode(() -> ChangeRequest.propose(UUID.randomUUID(), securitySet, Map.of(), " ", admin, NOW, WINDOW), "INVALID_REASON");
        assertCode(() -> new ChangeItem(minLength.key(), Scope.GLOBAL, ChangeOperation.RESET, new SettingValue.IntValue(1), 1),
                "INVALID_CHANGE_ITEM");
        assertCode(() -> ChangeSet.of(List.of(minLength), Map.of()), "SETTING_NOT_FOUND");
    }

    @Test void employeesWithoutKnownRolesAreRefused() {
        assertCode(() -> new Employee(UUID.randomUUID(), Set.of(), null, null), "EMPLOYEE_HAS_NO_ROLE");
        assertCode(() -> new Employee(UUID.randomUUID(), Set.of(Role.ADMIN), null, "not-an-ip"), "INVALID_IP_ADDRESS");
    }

    private static Employee employee(Role role) { return new Employee(UUID.randomUUID(), Set.of(role), null, null); }
}
