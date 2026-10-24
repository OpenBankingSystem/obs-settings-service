package ua.obs.settings.infrastructure.outbox;

import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.serialization.StringSerializer;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.kafka.autoconfigure.KafkaProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(KafkaProperties.class)
@ConditionalOnProperty(prefix = "settings.outbox", name = "relay-enabled", havingValue = "true", matchIfMissing = true)
public class OutboxConfiguration {
    @Bean("outboxKafkaProducerFactory")
    DefaultKafkaProducerFactory<String, String> outboxKafkaProducerFactory(KafkaProperties properties,
            @Value("${settings.outbox.publish-timeout-ms:10000}") long timeoutMillis) {
        var config = properties.buildProducerProperties();
        config.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        config.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        config.put(ProducerConfig.ACKS_CONFIG, "all");
        config.put(ProducerConfig.ENABLE_IDEMPOTENCE_CONFIG, true);
        config.put(ProducerConfig.MAX_IN_FLIGHT_REQUESTS_PER_CONNECTION, 1);
        config.put(ProducerConfig.RETRIES_CONFIG, Integer.MAX_VALUE);
        config.put(ProducerConfig.MAX_BLOCK_MS_CONFIG, timeoutMillis);
        config.put(ProducerConfig.DELIVERY_TIMEOUT_MS_CONFIG, Math.toIntExact(timeoutMillis));
        config.put(ProducerConfig.REQUEST_TIMEOUT_MS_CONFIG, Math.toIntExact(Math.min(5000, timeoutMillis - 100)));
        config.put(ProducerConfig.LINGER_MS_CONFIG, 5);
        config.put(ProducerConfig.MAX_REQUEST_SIZE_CONFIG, 131072);
        return new DefaultKafkaProducerFactory<>(config);
    }

    @Bean("outboxKafkaTemplate")
    KafkaTemplate<String, String> outboxKafkaTemplate(@Qualifier("outboxKafkaProducerFactory") DefaultKafkaProducerFactory<String, String> factory) {
        return new KafkaTemplate<>(factory);
    }

    @Bean
    OutboxRelay outboxRelay(OutboxStore store, @Qualifier("outboxKafkaTemplate") KafkaTemplate<String, String> kafka,
            @Value("${settings.outbox.batch-size:100}") int batchSize, @Value("${settings.outbox.publish-timeout-ms:10000}") long timeoutMillis) {
        return new OutboxRelay(store, kafka, batchSize, timeoutMillis);
    }
}
