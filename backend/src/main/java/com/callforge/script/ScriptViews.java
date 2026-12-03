package com.callforge.script;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class ScriptViews {

    private ScriptViews() {
    }

    public record ScriptSummary(UUID id, String name, @Nullable String description, int currentVersion,
                                boolean archived, List<UUID> campaignIds, Instant updatedAt) {
    }

    public record VersionSummary(int versionNo, @Nullable String changeNote, @Nullable UUID createdBy, Instant createdAt) {
    }

    public record ScriptDetails(ScriptSummary script, ScriptContent content, List<VersionSummary> versions, long version) {
    }

    public record ScriptVersionView(UUID scriptId, int versionNo, ScriptContent content, @Nullable String changeNote, Instant createdAt) {
    }

    /** What the calling screen needs: the campaign's script at its current version. */
    public record CallScript(UUID scriptId, String name, int versionNo, ScriptContent content) {
    }

    public record VersionStats(int versionNo, long calls, long contacts, long positive, double contactRate, double positiveRate) {
    }

    public record SaveScript(@NotBlank @Size(max = 120) String name, @Nullable @Size(max = 1000) String description,
                             @Valid @NotNull ScriptContent content, @Nullable @Size(max = 300) String changeNote,
                             @Nullable Long version) {
    }

    public record ObjectionView(UUID id, String objection, String response, @Nullable String category, int sortOrder) {
    }

    public record SaveObjection(@NotBlank @Size(max = 500) String objection, @NotBlank @Size(max = 3000) String response,
                                @Nullable @Size(max = 60) String category, @Nullable Integer sortOrder) {
    }
}
