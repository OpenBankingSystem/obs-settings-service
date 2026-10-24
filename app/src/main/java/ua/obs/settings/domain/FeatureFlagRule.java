package ua.obs.settings.domain;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

/**
 * Targeting of a feature flag. Client sets are sorted so that equal rules have equal canonical forms.
 * The evaluation order is part of the public contract (settings.proto) and implemented by obs-settings-client.
 */
public record FeatureFlagRule(boolean enabled, int rolloutPercent, Set<UUID> allowedClients, Set<UUID> deniedClients,
        Set<Channel> channels) {
    public static final int MAX_TARGETED_CLIENTS = 1000;

    public FeatureFlagRule {
        if (rolloutPercent < 0 || rolloutPercent > 100) throw new InvalidValue("INVALID_ROLLOUT_PERCENT");
        allowedClients = sorted(allowedClients);
        deniedClients = sorted(deniedClients);
        if (allowedClients.size() + deniedClients.size() > MAX_TARGETED_CLIENTS) throw new InvalidValue("TOO_MANY_TARGETED_CLIENTS");
        if (!Collections.disjoint(allowedClients, deniedClients)) throw new InvalidValue("CLIENT_BOTH_ALLOWED_AND_DENIED");
        channels = channels == null || channels.isEmpty() ? Set.of() : Collections.unmodifiableSet(EnumSet.copyOf(channels));
    }

    public static FeatureFlagRule off() { return new FeatureFlagRule(false, 0, Set.of(), Set.of(), Set.of()); }

    private static Set<UUID> sorted(Set<UUID> clients) {
        if (clients == null || clients.isEmpty()) return Set.of();
        var sorted = new TreeSet<UUID>();
        for (UUID client : clients) {
            if (client == null) throw new InvalidValue("INVALID_CLIENT_ID");
            sorted.add(client);
        }
        return Collections.unmodifiableSet(sorted);
    }
}
