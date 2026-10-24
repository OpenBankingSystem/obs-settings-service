package ua.obs.settings.domain;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Aggregate root of a proposed change set. STANDARD-only sets are applied by their author right after the proposal;
 * a set touching a SECURITY definition waits for a second employee and expires if nobody decides in time.
 * State changes only through the transitions below, each returning the events it raised; terminal states never change.
 */
public final class ChangeRequest {
    public static final int MAX_ITEMS = 50;
    private final UUID id;
    private final ChangeStatus status;
    private final List<ChangeItem> items;
    private final String reason;
    private final UUID author;
    private final Instant createdAt;
    private final Instant expiresAt;
    private final boolean requiresApproval;
    private final UUID decidedBy;
    private final Instant decidedAt;
    private final String decisionComment;
    private final long appliedVersion;

    private ChangeRequest(UUID id, ChangeStatus status, List<ChangeItem> items, String reason, UUID author, Instant createdAt,
            Instant expiresAt, boolean requiresApproval, UUID decidedBy, Instant decidedAt, String decisionComment, long appliedVersion) {
        if (id == null || status == null || items == null || author == null || createdAt == null || expiresAt == null
                || !expiresAt.isAfter(createdAt)) throw new IllegalStateException("INCOMPLETE_CHANGE_REQUEST");
        this.items = List.copyOf(items);
        if (this.items.isEmpty() || this.items.size() > MAX_ITEMS) throw new InvalidValue("INVALID_CHANGE_ITEM_COUNT");
        var slots = new HashSet<String>();
        for (ChangeItem item : this.items) if (!slots.add(item.slot())) throw new InvalidValue("DUPLICATE_CHANGE_SLOT");
        if ((status == ChangeStatus.PENDING_APPROVAL) != (decidedAt == null)
                || (status == ChangeStatus.APPLIED) != (appliedVersion > 0)
                || (status.terminal() && status != ChangeStatus.EXPIRED && decidedBy == null)
                || (requiresApproval && status == ChangeStatus.APPLIED && author.equals(decidedBy)))
            throw new IllegalStateException("INCONSISTENT_CHANGE_REQUEST");
        this.id = id;
        this.status = status;
        this.reason = text(reason, true, "INVALID_REASON");
        this.author = author;
        this.createdAt = createdAt;
        this.expiresAt = expiresAt;
        this.requiresApproval = requiresApproval;
        this.decidedBy = decidedBy;
        this.decidedAt = decidedAt;
        this.decisionComment = text(decisionComment, false, "INVALID_COMMENT");
        this.appliedVersion = appliedVersion;
    }

    public static ChangeOutcome propose(UUID id, ChangeSet set, Map<String, SlotState> slots, String reason, Employee author,
            Instant now, Duration approvalWindow) {
        set.requireProposer(author);
        if (!set.current(slots)) throw new Conflict("REVISION_MISMATCH");
        var change = new ChangeRequest(id, ChangeStatus.PENDING_APPROVAL, set.items(), reason, author.id(), now, now.plus(approvalWindow),
                set.requiresApproval(), null, null, null, 0);
        return new ChangeOutcome(change, null, List.of(new ChangeEvent.Proposed(change, author)));
    }

    /** Rebuilds a stored request; refuses a state no transition could have produced. */
    public static ChangeRequest restore(UUID id, ChangeStatus status, List<ChangeItem> items, String reason, UUID author, Instant createdAt,
            Instant expiresAt, boolean requiresApproval, UUID decidedBy, Instant decidedAt, String decisionComment, long appliedVersion) {
        return new ChangeRequest(id, status, items, reason, author, createdAt, expiresAt, requiresApproval, decidedBy, decidedAt,
                decisionComment, appliedVersion);
    }

    /** STANDARD-only set: the author applies it in the proposing transaction. */
    public ChangeOutcome applyImmediately(Employee proposer, ChangeSet set, Map<String, SlotState> slots, long version, Instant now) {
        requirePending();
        if (requiresApproval) throw new PreconditionFailed("APPROVAL_REQUIRED");
        if (!author.equals(proposer.id())) throw new AccessDenied("ONLY_AUTHOR_APPLIES");
        return apply(proposer, set, slots, version, null, now, new ArrayList<>());
    }

    /** A second employee applies the set, or it goes STALE when its slots or the catalogue moved meanwhile. */
    public ChangeOutcome approve(Employee approver, Optional<ChangeSet> set, Map<String, SlotState> slots, long version, String comment,
            Instant now) {
        if (alreadyDecided(approver, ChangeStatus.APPLIED) || alreadyDecided(approver, ChangeStatus.STALE)) return ChangeOutcome.unchanged(this);
        if (expiredAt(now)) return expire();
        requirePending();
        ChangePolicy.requireApprover(approver, this);
        if (set.isEmpty() || !set.get().current(slots)) {
            var stale = decide(ChangeStatus.STALE, approver.id(), null, now, 0);
            return new ChangeOutcome(stale, null, List.of(new ChangeEvent.WentStale(stale, approver)));
        }
        var events = new ArrayList<ChangeEvent>();
        events.add(new ChangeEvent.Approved(this, approver));
        return apply(approver, set.get(), slots, version, comment, now, events);
    }

    public ChangeOutcome reject(Employee approver, String comment, Instant now) {
        if (alreadyDecided(approver, ChangeStatus.REJECTED)) return ChangeOutcome.unchanged(this);
        if (expiredAt(now)) return expire();
        requirePending();
        ChangePolicy.requireApprover(approver, this);
        if (comment == null || comment.isBlank()) throw new InvalidValue("REJECTION_COMMENT_REQUIRED");
        var rejected = decide(ChangeStatus.REJECTED, approver.id(), comment, now, 0);
        return new ChangeOutcome(rejected, null, List.of(new ChangeEvent.Rejected(rejected, approver)));
    }

    public ChangeOutcome cancel(Employee employee, String comment, Instant now) {
        if (alreadyDecided(employee, ChangeStatus.CANCELLED)) return ChangeOutcome.unchanged(this);
        if (expiredAt(now)) return expire();
        requirePending();
        if (!author.equals(employee.id())) throw new AccessDenied("ONLY_AUTHOR_CANCELS");
        var cancelled = decide(ChangeStatus.CANCELLED, employee.id(), comment, now, 0);
        return new ChangeOutcome(cancelled, null, List.of(new ChangeEvent.Cancelled(cancelled, employee)));
    }

    /** Closes a request whose approval window has passed. */
    public ChangeOutcome expireAt(Instant now) {
        if (!expiredAt(now)) throw new PreconditionFailed("CHANGE_NOT_EXPIRED");
        return expire();
    }

    public boolean expiredAt(Instant now) { return status == ChangeStatus.PENDING_APPROVAL && !now.isBefore(expiresAt); }

    private ChangeOutcome expire() {
        var expired = decide(ChangeStatus.EXPIRED, null, null, expiresAt, 0);
        return new ChangeOutcome(expired, null, List.of(new ChangeEvent.Expired(expired)));
    }

    private ChangeOutcome apply(Employee decider, ChangeSet set, Map<String, SlotState> slots, long version, String comment, Instant now,
            List<ChangeEvent> events) {
        long next = version + 1;
        var applied = decide(ChangeStatus.APPLIED, decider.id(), comment, now, next);
        events.add(new ChangeEvent.Applied(applied, decider));
        return new ChangeOutcome(applied, new AppliedChange(id, author, decider.id(), next, now, set.writes(slots)), events);
    }

    private boolean alreadyDecided(Employee employee, ChangeStatus decision) {
        return status == decision && employee.id().equals(decidedBy);
    }

    private void requirePending() {
        if (status.terminal()) throw new PreconditionFailed("CHANGE_ALREADY_DECIDED");
    }

    private ChangeRequest decide(ChangeStatus next, UUID who, String comment, Instant when, long version) {
        requirePending();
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

    public UUID id() { return id; }
    public ChangeStatus status() { return status; }
    public List<ChangeItem> items() { return items; }
    public String reason() { return reason; }
    public UUID author() { return author; }
    public Instant createdAt() { return createdAt; }
    public Instant expiresAt() { return expiresAt; }
    public boolean requiresApproval() { return requiresApproval; }
    public UUID decidedBy() { return decidedBy; }
    public Instant decidedAt() { return decidedAt; }
    public String decisionComment() { return decisionComment; }
    public long appliedVersion() { return appliedVersion; }
}
