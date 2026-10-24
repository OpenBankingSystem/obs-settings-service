package ua.obs.settings.domain;

import java.util.EnumSet;
import java.util.Set;

/**
 * Who may do what. Reading is open to every backoffice role; STANDARD values belong to the business administrators;
 * SECURITY values are proposed by administrators or security officers and approved by a different security officer
 * or super administrator. REGULATOR only reads.
 */
public final class ChangePolicy {
    static final Set<Role> READERS = EnumSet.allOf(Role.class);
    static final Set<Role> STANDARD_EDITORS = EnumSet.of(Role.MANAGER, Role.ADMIN, Role.SUPER_ADMIN);
    static final Set<Role> SECURITY_PROPOSERS = EnumSet.of(Role.ADMIN, Role.SUPER_ADMIN, Role.SECURITY);
    static final Set<Role> SECURITY_APPROVERS = EnumSet.of(Role.SECURITY, Role.SUPER_ADMIN);

    private ChangePolicy() { }

    public static void requireReader(Employee employee) {
        if (!employee.hasAny(READERS)) throw new AccessDenied("SETTINGS_READ_DENIED");
    }

    public static void requireProposer(Employee employee, Criticality criticality) {
        boolean allowed = switch (criticality) {
            case STANDARD -> employee.hasAny(STANDARD_EDITORS);
            case SECURITY -> employee.hasAny(SECURITY_PROPOSERS);
        };
        if (!allowed) throw new AccessDenied(criticality == Criticality.SECURITY ? "SECURITY_SETTING_CHANGE_DENIED" : "SETTING_CHANGE_DENIED");
    }

    public static void requireApprover(Employee employee, ChangeRequest change) {
        if (change.author().equals(employee.id())) throw new AccessDenied("FOUR_EYES_REQUIRED");
        if (!employee.hasAny(SECURITY_APPROVERS)) throw new AccessDenied("APPROVAL_DENIED");
    }
}
