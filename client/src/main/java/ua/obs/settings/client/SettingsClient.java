package ua.obs.settings.client;

import io.grpc.Channel;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import ua.obs.settings.api.v1.GetSnapshotRequest;
import ua.obs.settings.api.v1.SettingsQueryServiceGrpc;

/**
 * Keeps the last good snapshot of the requested namespaces in memory. It polls with the version it holds (an unchanged
 * configuration costs one tiny response), and {@link #refresh()} may also be called on an obs.settings.changes.v1 hint.
 * When the settings service is unavailable the previous snapshot stays in force: callers keep working on known values
 * and can watch {@link #lastRefresh()} for staleness. Until the first load succeeds {@link #current()} throws, so a
 * consuming service should not report readiness before {@link #isLoaded()}.
 */
public final class SettingsClient implements AutoCloseable {
    private static final Logger LOG = LoggerFactory.getLogger(SettingsClient.class);
    private final SettingsQueryServiceGrpc.SettingsQueryServiceBlockingStub stub;
    private final List<String> namespaces;
    private final Duration interval;
    private final Duration deadline;
    private final Clock clock;
    private final AtomicReference<SettingsSnapshot> snapshot = new AtomicReference<>();
    private final AtomicReference<Instant> lastRefresh = new AtomicReference<>();
    private final ScheduledExecutorService scheduler;

    public SettingsClient(Channel channel, Set<String> namespaces, Duration interval, Duration deadline) {
        this(channel, namespaces, interval, deadline, Clock.systemUTC());
    }

    SettingsClient(Channel channel, Set<String> namespaces, Duration interval, Duration deadline, Clock clock) {
        if (namespaces.isEmpty() || namespaces.size() > 32) throw new IllegalArgumentException("1-32 namespaces required");
        if (interval.compareTo(Duration.ofSeconds(1)) < 0) throw new IllegalArgumentException("Refresh interval below 1 second");
        this.stub = SettingsQueryServiceGrpc.newBlockingStub(channel);
        this.namespaces = namespaces.stream().sorted().toList();
        this.interval = interval;
        this.deadline = deadline;
        this.clock = clock;
        this.scheduler = Executors.newSingleThreadScheduledExecutor(Thread.ofVirtual().name("obs-settings-refresh").factory());
    }

    /** First load (its failure is logged, not thrown) and periodic refresh. */
    public SettingsClient start() {
        refresh();
        scheduler.scheduleWithFixedDelay(this::refresh, interval.toMillis(), interval.toMillis(), TimeUnit.MILLISECONDS);
        return this;
    }

    /** Returns true when the snapshot is current after the call; never throws. */
    public boolean refresh() {
        try {
            var held = snapshot.get();
            var response = stub.withDeadlineAfter(deadline.toMillis(), TimeUnit.MILLISECONDS).getSnapshot(GetSnapshotRequest.newBuilder()
                    .addAllNamespaces(namespaces).setKnownVersion(held == null ? 0 : held.version()).build());
            if (!response.getNotModified()) {
                // Versions only grow; an older answer from a lagging replica must not replace a newer snapshot.
                snapshot.accumulateAndGet(new SettingsSnapshot(response), (old, fresh) -> old != null && old.version() > fresh.version() ? old : fresh);
            }
            lastRefresh.set(clock.instant());
            return true;
        } catch (RuntimeException failure) {
            LOG.warn("Settings refresh failed, keeping version {}: {}", snapshot.get() == null ? "none" : snapshot.get().version(),
                    failure.getClass().getSimpleName());
            return false;
        }
    }

    public boolean isLoaded() { return snapshot.get() != null; }

    public SettingsSnapshot current() {
        var current = snapshot.get();
        if (current == null) throw new IllegalStateException("Settings not loaded yet");
        return current;
    }

    public Instant lastRefresh() { return lastRefresh.get(); }

    @Override public void close() { scheduler.shutdownNow(); }
}
