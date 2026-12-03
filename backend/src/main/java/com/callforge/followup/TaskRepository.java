package com.callforge.followup;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

interface TaskRepository extends JpaRepository<Task, UUID> {

    Optional<Task> findByIdAndWorkspaceId(UUID id, UUID workspaceId);

    boolean existsBySourceCallId(UUID callId);

    @Query("""
            select t from Task t where t.workspaceId = ?1 and t.assignedTo = ?2 and t.completedAt is null
               and t.dueAt < ?3 order by t.dueAt""")
    List<Task> openDueBefore(UUID workspaceId, UUID userId, Instant before);

    @Query("""
            select t from Task t where t.workspaceId = ?1 and t.assignedTo = ?2
               and t.dueAt >= ?3 and t.dueAt < ?4 order by t.dueAt""")
    List<Task> between(UUID workspaceId, UUID userId, Instant from, Instant to);

    @Query("select t from Task t where t.workspaceId = ?1 and t.leadId = ?2 order by t.dueAt desc")
    List<Task> forLead(UUID workspaceId, UUID leadId);

    @Query("""
            select t from Task t where t.workspaceId = ?1 and t.leadId = ?2 and t.assignedTo = ?3
               and t.type = com.callforge.followup.TaskType.CALLBACK and t.completedAt is null""")
    List<Task> openCallbacks(UUID workspaceId, UUID leadId, UUID userId);
}
