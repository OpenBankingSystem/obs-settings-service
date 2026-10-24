package ua.obs.settings.domain;

import java.net.InetAddress;
import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/** Bank employee as attributed by the trusted backoffice workload. Session and IP feed the audit only. */
public record Employee(UUID id, Set<Role> roles, String sessionId, String ipAddress) {
    private static final Pattern SESSION = Pattern.compile("[A-Za-z0-9._:-]{1,64}");

    public Employee {
        if (id == null) throw new InvalidValue("INVALID_EMPLOYEE");
        if (roles == null || roles.isEmpty()) throw new AccessDenied("EMPLOYEE_HAS_NO_ROLE");
        roles = Collections.unmodifiableSet(EnumSet.copyOf(roles));
        sessionId = sessionId == null || sessionId.isEmpty() ? null : sessionId;
        ipAddress = ipAddress == null || ipAddress.isEmpty() ? null : ipAddress;
        if (sessionId != null && !SESSION.matcher(sessionId).matches()) throw new InvalidValue("INVALID_SESSION_ID");
        if (ipAddress != null) {
            try {
                if (ipAddress.length() > 45 || ipAddress.contains("%")) throw new InvalidValue("INVALID_IP_ADDRESS");
                InetAddress.ofLiteral(ipAddress);
            } catch (IllegalArgumentException ex) {
                throw new InvalidValue("INVALID_IP_ADDRESS");
            }
        }
    }

    public boolean hasAny(Set<Role> wanted) { return !Collections.disjoint(roles, wanted); }
}
