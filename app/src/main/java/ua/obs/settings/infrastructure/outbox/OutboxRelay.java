package ua.obs.settings.infrastructure.outbox;

import java.util.ArrayList;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.scheduling.annotation.Scheduled;

/** At-least-once delivery: a row is PUBLISHED only after the broker acknowledged it; sends run outside lock transactions. */
public class OutboxRelay {
    private static final Logger LOG = LoggerFactory.getLogger(OutboxRelay.class);
    private final OutboxStore outbox;
    private final KafkaTemplate<String, String> kafka;
    private final int batchSize;
    private final long timeoutMillis;

    public OutboxRelay(OutboxStore outbox, KafkaTemplate<String, String> kafka, int batchSize, long timeoutMillis) {
        if (batchSize < 1 || batchSize > 1000 || timeoutMillis < 1000 || timeoutMillis > 60000)
            throw new IllegalArgumentException("OUTBOX_INVALID_RELAY_BOUNDS");
        this.outbox = outbox; this.kafka = kafka; this.batchSize = batchSize; this.timeoutMillis = timeoutMillis;
    }

    @Scheduled(fixedDelayString = "${settings.outbox.poll-interval-ms:1000}", initialDelayString = "${settings.outbox.initial-delay-ms:1000}")
    public void publishPending() {
        try {
            int sent = 0;
            while (sent < batchSize) {
                var rows = outbox.claim(batchSize - sent, timeoutMillis + 30000);
                if (rows.isEmpty()) return;
                var sends = new ArrayList<CompletableFuture<SendResult<String, String>>>();
                RuntimeException unavailable = null;
                for (var row : rows) {
                    if (unavailable != null) { sends.add(CompletableFuture.failedFuture(unavailable)); continue; }
                    try { sends.add(kafka.send(row.topic(), row.key(), row.payload())); }
                    catch (RuntimeException failure) { unavailable = failure; sends.add(CompletableFuture.failedFuture(failure)); }
                }
                long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMillis);
                boolean failed = false;
                for (int i = 0; i < rows.size(); i++) {
                    var row = rows.get(i);
                    try {
                        sends.get(i).get(Math.max(1L, deadline - System.nanoTime()), TimeUnit.NANOSECONDS);
                        if (!outbox.published(row)) LOG.warn("Outbox lease lost for {}", row.eventId());
                    } catch (InterruptedException interrupted) {
                        for (int pending = i; pending < rows.size(); pending++) outbox.retry(rows.get(pending));
                        Thread.currentThread().interrupt();
                        return;
                    } catch (Exception failure) {
                        outbox.retry(row);
                        failed = true;
                        LOG.warn("Outbox {} retry {}: {}", row.eventId(), row.attempts(), failure.getClass().getSimpleName());
                    }
                }
                sent += rows.size();
                if (failed) return;
            }
        } catch (RuntimeException failure) { LOG.error("Outbox relay unavailable: {}", failure.getClass().getSimpleName()); }
    }
}
