package ua.obs.settings.interfaces.grpc;

import java.util.Set;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** Exact SPIFFE URI SAN allowlists. An empty list denies the service. */
@ConfigurationProperties("settings.grpc")
public record WorkloadAccessProperties(Set<String> administrators, Set<String> readers) {
    public WorkloadAccessProperties {
        administrators = administrators == null ? Set.of() : Set.copyOf(administrators);
        readers = readers == null ? Set.of() : Set.copyOf(readers);
    }
}
