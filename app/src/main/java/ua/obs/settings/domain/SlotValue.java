package ua.obs.settings.domain;

import java.time.Instant;
import java.util.UUID;

/** Current override of one (key, scope) slot. */
public record SlotValue(Scope scope, SettingValue value, long revision, Instant updatedAt, UUID updatedBy, UUID changeId) { }
