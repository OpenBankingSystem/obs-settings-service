package ua.obs.settings.infrastructure.persistence;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import ua.obs.settings.domain.ChangeItem;
import ua.obs.settings.domain.ChangeOperation;
import ua.obs.settings.domain.ChangeRequest;
import ua.obs.settings.domain.ChangeRequestRepository;
import ua.obs.settings.domain.ChangeStatus;
import ua.obs.settings.domain.SettingKey;
import ua.obs.settings.domain.SettingType;

@Repository
public class JdbcChangeRequestRepository implements ChangeRequestRepository {
    private static final String COLUMNS = "SELECT sequence,id,status,author_employee_id,request_fingerprint,reason,requires_approval,"
            + "created_at,expires_at,decided_by,decided_at,decision_comment,applied_version FROM settings.change_requests";
    private record Row(long sequence, UUID id, ChangeStatus status, UUID author, String fingerprint, String reason, boolean requiresApproval,
            Instant createdAt, Instant expiresAt, UUID decidedBy, Instant decidedAt, String comment, long appliedVersion) { }
    private final JdbcClient jdbc;

    public JdbcChangeRequestRepository(JdbcClient jdbc) { this.jdbc = jdbc; }

    @Override public boolean insert(ChangeRequest change, String idempotencyKey, String fingerprint) {
        int inserted = jdbc.sql("""
                INSERT INTO settings.change_requests (id,status,author_employee_id,idempotency_key,request_fingerprint,reason,
                    requires_approval,created_at,expires_at)
                VALUES (:id,:status,:author,:key,:fingerprint,:reason,:approval,:created,:expires)
                ON CONFLICT (author_employee_id,idempotency_key) DO NOTHING""")
                .param("id", change.id()).param("status", change.status().name()).param("author", change.author())
                .param("key", idempotencyKey).param("fingerprint", fingerprint).param("reason", change.reason())
                .param("approval", change.requiresApproval()).param("created", at(change.createdAt())).param("expires", at(change.expiresAt()))
                .update();
        if (inserted == 0) return false;
        for (int position = 0; position < change.items().size(); position++) {
            var item = change.items().get(position);
            jdbc.sql("""
                    INSERT INTO settings.change_items (change_id,position,key,scope_type,scope_value,operation,value,expected_revision)
                    VALUES (:change,:position,:key,:type,:scope,:operation,CAST(:value AS jsonb),:expected)""")
                    .param("change", change.id()).param("position", position).param("key", item.key().value())
                    .param("type", item.scope().type().name()).param("scope", item.scope().value()).param("operation", item.operation().name())
                    .param("value", ValueJson.write(item.value())).param("expected", item.expectedRevision()).update();
        }
        return true;
    }

    @Override public Optional<Receipt> byIdempotencyKey(UUID author, String idempotencyKey) {
        return jdbc.sql(COLUMNS + " WHERE author_employee_id=:author AND idempotency_key=:key")
                .param("author", author).param("key", idempotencyKey).query(JdbcChangeRequestRepository::row).optional()
                .map(row -> new Receipt(assemble(List.of(row)).getFirst(), row.fingerprint()));
    }

    @Override public Optional<ChangeRequest> find(UUID id) { return one(COLUMNS + " WHERE id=:id", id); }

    @Override public Optional<ChangeRequest> lock(UUID id) { return one(COLUMNS + " WHERE id=:id FOR UPDATE", id); }

    @Override public void update(ChangeRequest change) {
        int updated = jdbc.sql("""
                UPDATE settings.change_requests SET status=:status,decided_by=:by,decided_at=:at,decision_comment=:comment,
                    applied_version=:version WHERE id=:id AND status='PENDING_APPROVAL'""")
                .param("status", change.status().name()).param("by", change.decidedBy()).param("at", at(change.decidedAt()))
                .param("comment", change.decisionComment()).param("version", change.appliedVersion()).param("id", change.id()).update();
        if (updated != 1) throw new IllegalStateException("SETTINGS_CHANGE_NOT_PENDING");
    }

    @Override public Page list(Set<ChangeStatus> statuses, Long beforeCursor, int limit) {
        var sql = new StringBuilder(COLUMNS).append(" WHERE (CAST(:before AS bigint) IS NULL OR sequence < :before)");
        if (!statuses.isEmpty()) sql.append(" AND status IN (:statuses)");
        sql.append(" ORDER BY sequence DESC LIMIT :limit");
        var statement = jdbc.sql(sql.toString()).param("before", beforeCursor).param("limit", limit + 1);
        if (!statuses.isEmpty()) statement = statement.param("statuses", statuses.stream().map(Enum::name).toList());
        var rows = statement.query(JdbcChangeRequestRepository::row).list();
        boolean more = rows.size() > limit;
        var page = more ? rows.subList(0, limit) : rows;
        return new Page(assemble(page), more ? page.getLast().sequence() : null);
    }

    @Override public List<ChangeRequest> lockExpired(Instant now, int limit) {
        var rows = jdbc.sql(COLUMNS + " WHERE status='PENDING_APPROVAL' AND expires_at<=:now ORDER BY expires_at LIMIT :limit FOR UPDATE SKIP LOCKED")
                .param("now", at(now)).param("limit", limit).query(JdbcChangeRequestRepository::row).list();
        return assemble(rows);
    }

    private Optional<ChangeRequest> one(String sql, UUID id) {
        var rows = jdbc.sql(sql).param("id", id).query(JdbcChangeRequestRepository::row).list();
        return rows.isEmpty() ? Optional.empty() : Optional.of(assemble(rows).getFirst());
    }

    private List<ChangeRequest> assemble(List<Row> rows) {
        if (rows.isEmpty()) return List.of();
        var items = new HashMap<UUID, List<ChangeItem>>();
        jdbc.sql("""
                SELECT i.change_id,i.key,i.scope_type,i.scope_value,i.operation,i.value::text AS value,i.expected_revision,d.type
                FROM settings.change_items i JOIN settings.setting_definitions d ON d.key=i.key
                WHERE i.change_id IN (:ids) ORDER BY i.change_id,i.position""")
                .param("ids", rows.stream().map(Row::id).toList())
                .query((rs, n) -> Map.entry(rs.getObject("change_id", UUID.class), new ChangeItem(new SettingKey(rs.getString("key")),
                        JdbcSettingsRepository.scope(rs), ChangeOperation.valueOf(rs.getString("operation")),
                        ValueJson.read(SettingType.valueOf(rs.getString("type")), rs.getString("value")), rs.getLong("expected_revision"))))
                .list().forEach(e -> items.computeIfAbsent(e.getKey(), k -> new ArrayList<>()).add(e.getValue()));
        return rows.stream().map(r -> new ChangeRequest(r.id(), r.status(), items.getOrDefault(r.id(), List.of()), r.reason(), r.author(),
                r.createdAt(), r.expiresAt(), r.requiresApproval(), r.decidedBy(), r.decidedAt(), r.comment(), r.appliedVersion())).toList();
    }

    private static Row row(ResultSet rs, int n) throws SQLException {
        return new Row(rs.getLong("sequence"), rs.getObject("id", UUID.class), ChangeStatus.valueOf(rs.getString("status")),
                rs.getObject("author_employee_id", UUID.class), rs.getString("request_fingerprint"), rs.getString("reason"),
                rs.getBoolean("requires_approval"), JdbcSettingsRepository.instant(rs, "created_at"),
                JdbcSettingsRepository.instant(rs, "expires_at"), rs.getObject("decided_by", UUID.class),
                JdbcSettingsRepository.instant(rs, "decided_at"), rs.getString("decision_comment"), rs.getLong("applied_version"));
    }

    private static OffsetDateTime at(Instant instant) { return instant == null ? null : OffsetDateTime.ofInstant(instant, ZoneOffset.UTC); }
}
