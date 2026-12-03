package com.callforge.workspace;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

interface WorkspaceRepository extends JpaRepository<Workspace, UUID> {
}
