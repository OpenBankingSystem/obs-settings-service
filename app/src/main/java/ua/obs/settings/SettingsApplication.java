package ua.obs.settings;

import java.time.Clock;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.scheduling.annotation.EnableScheduling;
import ua.obs.settings.interfaces.grpc.WorkloadAccessProperties;
import ua.obs.tls.HybridTls;

/**
 * Layers: {@code domain} (catalogue, values, change requests, four-eyes policy), {@code application} (use cases and ports),
 * {@code infrastructure} (PostgreSQL, outbox to Kafka, audit) and {@code interfaces} (mTLS gRPC, scheduled jobs, health).
 */
@SpringBootApplication
@EnableScheduling
@EnableConfigurationProperties(WorkloadAccessProperties.class)
public class SettingsApplication {
    public static void main(String[] args) {
        HybridTls.require();
        SpringApplication.run(SettingsApplication.class, args);
    }

    @Bean Clock clock() { return Clock.systemUTC(); }
}
