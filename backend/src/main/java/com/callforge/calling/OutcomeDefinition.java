package com.callforge.calling;

import com.callforge.lead.LeadStatus;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** Editable properties of a call outcome. */
public record OutcomeDefinition(@NotBlank @Size(max = 100) String labelHu,
                                @NotBlank @Size(max = 100) String labelEn,
                                boolean reachedContact,
                                boolean positive,
                                boolean finalOutcome,
                                boolean requiresCallback,
                                boolean suppress,
                                boolean invalidNumber,
                                LeadStatus leadStatus,
                                @Pattern(regexp = "^[0-9a-z]?$") String hotkey,
                                int sortOrder,
                                boolean active) {
}
