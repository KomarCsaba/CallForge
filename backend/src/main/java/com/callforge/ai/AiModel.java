package com.callforge.ai;

import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.UUID;

/** Requests and the structured answers of the AI assistant. The answer records double as JSON schemas for Claude. */
public final class AiModel {

    private AiModel() {
    }

    public enum Task { LEAD_SCORE, COMPANY_BRIEF, EMAIL_DRAFT, NOTE_SUMMARY, SCRIPT_DRAFT, OBJECTION }

    public record AiStatus(boolean enabled, boolean configured, int dailyQuota, int usedToday) {
    }

    // ------------------------------------------------------------------ requests

    /** {@code language} is the language of the answer: {@code hu} or {@code en} (default: Hungarian). */
    public record LeadTaskRequest(@Pattern(regexp = "hu|en") @Nullable String language) {
    }

    public record EmailRequest(@Pattern(regexp = "hu|en") @Nullable String language,
                               @Size(max = 500) @Nullable String goal) {
    }

    public record ScriptRequest(@Pattern(regexp = "hu|en") @Nullable String language,
                                @Nullable UUID campaignId,
                                @NotBlank @Size(max = 300) String offer,
                                @Size(max = 300) @Nullable String audience,
                                @Size(max = 300) @Nullable String goal) {
    }

    public record ObjectionRequest(@Pattern(regexp = "hu|en") @Nullable String language,
                                   @NotBlank @Size(max = 500) String objection,
                                   @Nullable UUID leadId,
                                   @Nullable UUID campaignId) {
    }

    // ------------------------------------------------------------------ answers

    public enum Rating { HOT, WARM, COLD }

    public enum Sentiment { POSITIVE, NEUTRAL, NEGATIVE }

    public record LeadScore(
            @JsonPropertyDescription("0-100, how promising the lead is for a sale now") int score,
            Rating rating,
            @JsonPropertyDescription("2-4 short reasons, each grounded in the CRM data given") List<String> reasons,
            @JsonPropertyDescription("The single most useful next action for the sales rep") String nextStep) {
    }

    public record CompanyBrief(
            @JsonPropertyDescription("2-3 sentences on what is known about the company, from the CRM data only") String summary,
            @JsonPropertyDescription("3-5 talking points for the next call") List<String> talkingPoints,
            @JsonPropertyDescription("Facts the rep should find out because the data does not say") List<String> openQuestions) {
    }

    public record EmailDraft(String subject,
                             @JsonPropertyDescription("Plain text body with a greeting and a sign-off placeholder") String body) {
    }

    public record NoteSummary(
            @JsonPropertyDescription("A short summary of the conversation history") String summary,
            @JsonPropertyDescription("Concrete open action items") List<String> actionItems,
            Sentiment sentiment) {
    }

    public record ObjectionAnswer(String objection, String response) {
    }

    public record ScriptDraft(String title,
                              @JsonPropertyDescription("Opening lines, may use {{contact}} and {{company}}") String opening,
                              @JsonPropertyDescription("3-5 open discovery questions") List<String> discoveryQuestions,
                              String pitch,
                              @JsonPropertyDescription("3-5 typical objections with answers") List<ObjectionAnswer> objections,
                              @JsonPropertyDescription("Closing that asks for a concrete next step") String close) {
    }

    public record ObjectionHelp(
            @JsonPropertyDescription("2-3 alternative short answers the rep can say out loud") List<String> responses,
            @JsonPropertyDescription("One question that keeps the conversation going") String followUpQuestion) {
    }
}
