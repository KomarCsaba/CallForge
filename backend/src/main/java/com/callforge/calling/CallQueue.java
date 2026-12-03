package com.callforge.calling;

import com.callforge.shared.Ids;
import jakarta.persistence.EntityManager;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * SQL side of the call queue. Claiming uses {@code FOR UPDATE SKIP LOCKED}, so any number of
 * reps can pull from the same campaign concurrently without ever receiving the same lead and
 * without blocking each other. Expired locks (a rep closed the tab) are reclaimed automatically.
 */
@Component
class CallQueue {

    private final JdbcClient jdbc;
    private final EntityManager entityManager;

    CallQueue(JdbcClient jdbc, EntityManager entityManager) {
        this.jdbc = jdbc;
        this.entityManager = entityManager;
    }

    /** The item the user already holds in this campaign, if the lock has not expired. */
    Optional<UUID> currentLock(UUID workspaceId, UUID campaignId, UUID userId) {
        return jdbc.sql("""
                        select id from call_queue_items
                        where workspace_id = :ws and campaign_id = :campaign and status = 'IN_PROGRESS'
                          and locked_by = :user and locked_until > now()
                        order by updated_at desc limit 1
                        """)
                .param("ws", workspaceId).param("campaign", campaignId).param("user", userId)
                .query(UUID.class).optional();
    }

    /**
     * Atomically claims the next callable lead. Order: callbacks assigned to this rep that are due,
     * then higher lead priority, then fewer attempts, then queue order.
     */
    Optional<UUID> claimNext(UUID workspaceId, UUID campaignId, UUID userId, Duration lockFor) {
        return jdbc.sql("""
                        update call_queue_items q
                           set status = 'IN_PROGRESS', locked_by = :user,
                               locked_until = now() + make_interval(secs => :lockSeconds), updated_at = now()
                         where q.id = (
                               select qi.id
                                 from call_queue_items qi
                                 join leads l on l.id = qi.lead_id
                                where qi.workspace_id = :ws
                                  and qi.campaign_id = :campaign
                                  and ((qi.status = 'PENDING' and (qi.next_attempt_at is null or qi.next_attempt_at <= now()))
                                    or (qi.status = 'IN_PROGRESS' and qi.locked_until < now()))
                                  and (qi.assigned_to is null or qi.assigned_to = :user)
                                  and (l.owner_id is null or l.owner_id = :user)
                                  and l.do_not_contact = false
                                  and l.archived_at is null
                                order by (qi.assigned_to is not null) desc, l.priority desc, qi.attempts asc,
                                         qi.created_at asc, qi.id asc
                                limit 1
                                for update of qi skip locked)
                        returning q.id
                        """)
                .param("ws", workspaceId).param("campaign", campaignId).param("user", userId)
                .param("lockSeconds", (double) lockFor.toSeconds())
                .query(UUID.class).optional();
    }

    /** Releases a claimed item without counting an attempt ("skip for now"). */
    int release(UUID workspaceId, UUID itemId, UUID userId, Duration retryAfter) {
        return jdbc.sql("""
                        update call_queue_items
                           set status = 'PENDING', locked_by = null, locked_until = null,
                               next_attempt_at = now() + make_interval(secs => :delay), updated_at = now()
                         where id = :id and workspace_id = :ws and status = 'IN_PROGRESS' and locked_by = :user
                        """)
                .param("id", itemId).param("ws", workspaceId).param("user", userId)
                .param("delay", (double) retryAfter.toSeconds())
                .update();
    }

    /** Idempotently adds leads (already verified to belong to the workspace) to the campaign queue. */
    int enqueue(UUID workspaceId, UUID campaignId, List<UUID> leadIds) {
        entityManager.flush(); // leads created by JPA in this transaction must be visible to plain SQL
        int inserted = 0;
        for (int from = 0; from < leadIds.size(); from += 1000) {
            List<UUID> chunk = leadIds.subList(from, Math.min(from + 1000, leadIds.size()));
            UUID[] ids = chunk.stream().map(x -> Ids.newId()).toArray(UUID[]::new);
            inserted += jdbc.sql("""
                            insert into call_queue_items (id, workspace_id, campaign_id, lead_id, status, attempts,
                                                          created_at, updated_at)
                            select ids.id, :ws, :campaign, ids.lead_id, 'PENDING', 0, clock_timestamp(), now()
                              from unnest(:ids::uuid[], :leads::uuid[]) as ids(id, lead_id)
                            on conflict (campaign_id, lead_id) do update
                               set status = 'PENDING', updated_at = now()
                             where call_queue_items.status = 'REMOVED'
                            """)
                    .param("ws", workspaceId).param("campaign", campaignId)
                    .param("ids", pgArray(List.of(ids))).param("leads", pgArray(chunk))
                    .update();
        }
        return inserted;
    }

    /** PostgreSQL array literal; values are UUIDs, so no quoting is required. */
    private static String pgArray(List<UUID> ids) {
        return ids.stream().map(UUID::toString).collect(Collectors.joining(",", "{", "}"));
    }

    int remove(UUID workspaceId, UUID campaignId, UUID leadId) {
        return jdbc.sql("""
                        update call_queue_items set status = 'REMOVED', locked_by = null, locked_until = null,
                               updated_at = now()
                         where workspace_id = :ws and campaign_id = :campaign and lead_id = :lead
                           and status in ('PENDING', 'IN_PROGRESS')
                        """)
                .param("ws", workspaceId).param("campaign", campaignId).param("lead", leadId).update();
    }

    QueueStats stats(UUID workspaceId, UUID campaignId) {
        Map<String, Long> counts = jdbc.sql("""
                        select status, count(*) as n from call_queue_items
                         where workspace_id = :ws and campaign_id = :campaign group by status
                        """)
                .param("ws", workspaceId).param("campaign", campaignId)
                .query((rs, i) -> Map.entry(rs.getString("status"), rs.getLong("n")))
                .list().stream().collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
        long due = jdbc.sql("""
                        select count(*) from call_queue_items
                         where workspace_id = :ws and campaign_id = :campaign and status = 'PENDING'
                           and (next_attempt_at is null or next_attempt_at <= now())
                        """)
                .param("ws", workspaceId).param("campaign", campaignId).query(Long.class).single();
        return new QueueStats(counts.getOrDefault("PENDING", 0L), due, counts.getOrDefault("IN_PROGRESS", 0L),
                counts.getOrDefault("DONE", 0L), counts.getOrDefault("EXHAUSTED", 0L),
                counts.getOrDefault("REMOVED", 0L));
    }
}
