package com.callforge.ai;

import com.callforge.ai.AiModel.CompanyBrief;
import com.callforge.ai.AiModel.EmailDraft;
import com.callforge.ai.AiModel.LeadScore;
import com.callforge.ai.AiModel.NoteSummary;
import com.callforge.ai.AiModel.ObjectionAnswer;
import com.callforge.ai.AiModel.ObjectionHelp;
import com.callforge.ai.AiModel.Rating;
import com.callforge.ai.AiModel.ScriptDraft;
import com.callforge.ai.AiModel.Sentiment;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Canned answers for development and end-to-end tests ({@code callforge.ai.dev=true}); never calls a model.
 * A prompt containing {@code [decline]} is declined, to exercise the error path.
 */
@Component
@ConditionalOnProperty(name = "callforge.ai.dev", havingValue = "true")
class DevAiProvider implements AiProvider {

    private volatile String lastSystem = "";
    private volatile String lastPrompt = "";

    @Override
    public boolean configured() {
        return true;
    }

    @Override
    public <T> Result<T> generate(String system, String user, Class<T> type) {
        lastSystem = system;
        lastPrompt = user;
        if (user.contains("[decline]")) {
            throw new AiException("ai-declined", "The AI model declined this request", null);
        }
        Object value;
        if (type == LeadScore.class) {
            value = new LeadScore(72, Rating.WARM, List.of("[dev] Decision maker is known", "[dev] Recent positive call"),
                    "[dev] Call back and propose a demo");
        } else if (type == CompanyBrief.class) {
            value = new CompanyBrief("[dev] Summary of the company from the CRM data.",
                    List.of("[dev] Ask about their current supplier", "[dev] Mention the trial"),
                    List.of("[dev] Number of employees"));
        } else if (type == EmailDraft.class) {
            value = new EmailDraft("[dev] Follow-up on our call", "[dev] Hello,\n\nThank you for your time today.\n\n[Name]");
        } else if (type == NoteSummary.class) {
            value = new NoteSummary("[dev] Two calls, interested in a demo.", List.of("[dev] Send the price list"),
                    Sentiment.POSITIVE);
        } else if (type == ScriptDraft.class) {
            value = new ScriptDraft("[dev] Cold call script", "[dev] Hello {{contact}}, I am calling from …",
                    List.of("[dev] How do you handle this today?", "[dev] What would you improve?"),
                    "[dev] We help companies like {{company}} …",
                    List.of(new ObjectionAnswer("[dev] Not interested", "[dev] I understand. May I ask why?")),
                    "[dev] Shall we book a 15-minute demo this week?");
        } else if (type == ObjectionHelp.class) {
            value = new ObjectionHelp(List.of("[dev] I understand, many of our customers felt the same at first.",
                    "[dev] What would need to be true for this to be worth a look?"), "[dev] When would be a better time?");
        } else {
            throw new IllegalArgumentException("No canned answer for " + type);
        }
        return new Result<>(type.cast(value), user.length() / 4, 100);
    }

    /** The last prompt, so tests can check what would have been sent. */
    String lastPrompt() {
        return lastPrompt;
    }

    String lastSystem() {
        return lastSystem;
    }
}
