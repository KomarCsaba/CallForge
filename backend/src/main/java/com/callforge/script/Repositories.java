package com.callforge.script;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

interface ScriptRepository extends JpaRepository<Script, UUID> {
    List<Script> findByWorkspaceIdOrderByName(UUID workspaceId);

    Optional<Script> findByIdAndWorkspaceId(UUID id, UUID workspaceId);
}

interface ScriptVersionRepository extends JpaRepository<ScriptVersion, UUID> {
    List<ScriptVersion> findByScriptIdOrderByVersionNoDesc(UUID scriptId);

    Optional<ScriptVersion> findByScriptIdAndVersionNo(UUID scriptId, int versionNo);
}

interface ObjectionRepository extends JpaRepository<Objection, UUID> {
    List<Objection> findByWorkspaceIdOrderBySortOrderAscCreatedAtAsc(UUID workspaceId);

    Optional<Objection> findByIdAndWorkspaceId(UUID id, UUID workspaceId);
}
