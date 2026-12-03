package com.callforge.calling;

import com.callforge.lead.LeadStatus;

import java.util.UUID;

public record OutcomeView(UUID id, String code, String labelHu, String labelEn, boolean reachedContact,
                          boolean positive, boolean finalOutcome, boolean requiresCallback, boolean suppress,
                          boolean invalidNumber, LeadStatus leadStatus, String hotkey, int sortOrder, boolean active) {
}
