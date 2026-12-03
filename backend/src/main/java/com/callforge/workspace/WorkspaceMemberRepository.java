package com.callforge.workspace;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.UUID;

interface WorkspaceMemberRepository extends JpaRepository<WorkspaceMember, WorkspaceMember.Id> {

    @Query("select m from WorkspaceMember m where m.id.userId = ?1 order by m.joinedAt")
    List<WorkspaceMember> findByUser(UUID userId);

    @Query("select m from WorkspaceMember m where m.id.workspaceId = ?1 order by m.joinedAt")
    List<WorkspaceMember> findByWorkspace(UUID workspaceId);

    @Query("select count(m) from WorkspaceMember m where m.id.workspaceId = ?1 and m.role = com.callforge.workspace.WorkspaceRole.OWNER")
    long countOwners(UUID workspaceId);
}
