package com.callforge.script;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import org.jspecify.annotations.Nullable;

import java.util.List;

/**
 * A script is a small conversation graph: the rep reads a step, picks the prospect's response and
 * the script continues at that response's next step (or ends when it has none).
 * Step bodies may contain {@code {{company}}}, {@code {{contact}}}, {@code {{rep}}}, {@code {{offer}}},
 * {@code {{city}}} and {@code {{industry}}}, filled in by the calling screen.
 */
public record ScriptContent(@NotBlank String startStepId, @Valid @NotEmpty @Size(max = 100) List<Step> steps) {

    public record Step(@NotBlank @Size(max = 40) String id, @NotBlank @Size(max = 120) String title,
                       @Size(max = 5000) String body, @Valid @Size(max = 12) List<Response> responses) {
    }

    public record Response(@NotBlank @Size(max = 120) String label, @Nullable String nextStepId) {
    }
}
