package ua.obs.settings.interfaces.scheduling;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import ua.obs.settings.application.ExpireChanges;

/** Closes approval requests nobody decided in time; replicas share the work through SKIP LOCKED. */
@Component
@ConditionalOnProperty(name = "settings.expiry.enabled", havingValue = "true", matchIfMissing = true)
public class ChangeExpiryJob {
    private static final Logger LOG = LoggerFactory.getLogger(ChangeExpiryJob.class);
    private final ExpireChanges changes;

    public ChangeExpiryJob(ExpireChanges changes) { this.changes = changes; }

    @Scheduled(fixedDelayString = "${settings.expiry.interval-ms:60000}", initialDelayString = "${settings.expiry.initial-delay-ms:30000}")
    public void expire() {
        try {
            int closed = changes.expireDue(100);
            if (closed > 0) LOG.info("Expired {} settings change requests", closed);
        } catch (RuntimeException failure) {
            LOG.warn("Settings change expiry unavailable: {}", failure.getClass().getSimpleName());
        }
    }
}
