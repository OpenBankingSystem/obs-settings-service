package ua.obs.settings.domain;

import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;

/**
 * A change set the employee proposed. STANDARD-only sets are applied on proposal; a set touching a SECURITY
 * definition waits for a second employee and expires if nobody decides in time. Terminal states never change.
 */
public record ChangeRequest(UUID id, ChangeStatus status, List<ChangeItem> items, String reason, UUID author, Instant createdAt,
        Instant expiresAt, boolean requiresApproval, UUID decidedBy, Instant decidedAt, String decisionComment, long appliedVersion) {
    public static final int MAX_ITEMS = 50;

    public ChangeRequest {
        items = List.copyOf(items);
        if (items.isEmpty() || items.size() > MAX_ITEMS) throw new InvalidValue("INVALID_CHANGE_ITEM_COUNT");
        var slots = new HashSet<String>();
        for (ChangeItem item : items) if (!slots.add(item.slot())) throw new InvalidValue("DUPLICATE_CHANGE_SLOT");
        reason = text(reason, true, "INVALID_REASON");
        decisionComment = text(decisionComment, false, "INVALID_COMMENT");
    }

    public static ChangeRequest propose(UUID id, List<ChangeItem> items, String reason, Employee author, boolean requiresApproval,
            Instant now, Duration approvalWindow) {
        return new ChangeRequest(id, ChangeStatus.PENDING_APPROVAL, items, reason, author.id(), now, now.plus(approvalWindow),
                requiresApproval, null, null, null, 0);
    }

    public boolean expiredAt(Instant now) { return status == ChangeStatus.PENDING_APPROVAL && !now.isBefore(expiresAt); }

    /** True when the same employee already reached the same decision: a retry, answered with the stored result. */
    public boolean alreadyDecided(Employee employee, ChangeStatus decision) {
        return status == decision && employee.id().equals(decidedBy);
    }

    public ChangeRequest applied(UUID approver, String comment, Instant now, long version) {
        return decide(ChangeStatus.APPLIED, approver, comment, now, version);
    }

    public ChangeRequest stale(UUID approver, Instant now) { return decide(ChangeStatus.STALE, approver, null, now, 0); }

    public ChangeRequest rejected(UUID approver, String comment, Instant now) {
        if (comment == null || comment.isBlank()) throw new InvalidValue("REJECTION_COMMENT_REQUIRED");
        return decide(ChangeStatus.REJECTED, approver, comment, now, 0);
    }

    public ChangeRequest cancelled(Employee employee, String comment, Instant now) {
        if (!author.equals(employee.id())) throw new AccessDenied("ONLY_AUTHOR_CANCELS");
        return decide(ChangeStatus.CANCELLED, employee.id(), comment, now, 0);
    }

    public ChangeRequest expired() { return decide(ChangeStatus.EXPIRED, null, null, expiresAt, 0); }

    private ChangeRequest decide(ChangeStatus next, UUID who, String comment, Instant when, long version) {
        if (status.terminal()) throw new PreconditionFailed("CHANGE_ALREADY_DECIDED");
        return new ChangeRequest(id, next, items, reason, author, createdAt, expiresAt, requiresApproval, who, when, comment, version);
    }

    private static String text(String value, boolean required, String code) {
        if (value == null || value.isBlank()) {
            if (required) throw new InvalidValue(code);
            return null;
        }
        String stripped = value.strip();
        if (stripped.length() > 500 || stripped.codePoints().anyMatch(c -> Character.isISOControl(c) && c != '\n')) throw new InvalidValue(code);
        return stripped;
    }
}
