package ua.obs.settings.domain;

import java.time.Instant;
import java.util.UUID;

/** One applied slot change. A null value means "no override". */
public record HistoryEntry(long sequence, Scope scope, SettingValue oldValue, SettingValue newValue, long revision, UUID changeId,
        long version, UUID author, UUID approver, Instant appliedAt) { }
