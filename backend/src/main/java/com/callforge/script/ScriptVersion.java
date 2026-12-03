package com.callforge.script;

import com.callforge.shared.AbstractEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.UUID;

/** Immutable: rows are only ever inserted. */
@Entity
@Table(name = "script_versions")
class ScriptVersion extends AbstractEntity {

    @Column(name = "script_id", nullable = false, updatable = false)
    private UUID scriptId;

    @Column(name = "workspace_id", nullable = false, updatable = false)
    private UUID workspaceId;

    @Column(name = "version_no", nullable = false, updatable = false)
    private int versionNo;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false, updatable = false, columnDefinition = "jsonb")
    private String content;

    @Column(name = "change_note", updatable = false)
    private String changeNote;

    @Column(name = "created_by", updatable = false)
    private UUID createdBy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected ScriptVersion() {
    }

    ScriptVersion(UUID scriptId, UUID workspaceId, int versionNo, String content, String changeNote, UUID createdBy) {
        this.scriptId = scriptId;
        this.workspaceId = workspaceId;
        this.versionNo = versionNo;
        this.content = content;
        this.changeNote = changeNote;
        this.createdBy = createdBy;
        this.createdAt = Instant.now();
    }

    int getVersionNo() { return versionNo; }
    String getContent() { return content; }
    String getChangeNote() { return changeNote; }
    UUID getCreatedBy() { return createdBy; }
    Instant getCreatedAt() { return createdAt; }
}
