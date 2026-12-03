package com.callforge.proposal;

import com.callforge.proposal.ProposalModel.Draft;
import com.callforge.proposal.ProposalModel.Snapshot;
import com.callforge.proposal.ProposalModel.Totals;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.jspecify.annotations.Nullable;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class ProposalViews {

    private ProposalViews() {
    }

    public record ProposalSummary(UUID id, String number, String title, ProposalStatus status, UUID leadId, String companyName,
                                  @Nullable UUID dealId, @Nullable UUID ownerId, String currency, BigDecimal netTotal,
                                  BigDecimal grossTotal, int currentVersion, @Nullable Instant sentAt, @Nullable Instant viewedAt,
                                  @Nullable Instant decidedAt, Instant createdAt, Instant updatedAt) {
    }

    public record ProposalVersionView(int versionNo, BigDecimal netTotal, BigDecimal grossTotal, @Nullable UUID createdBy, Instant createdAt) {
    }

    public record ProposalEventView(String type, @Nullable Integer versionNo, @Nullable UUID actorId, @Nullable String detail, Instant createdAt) {
    }

    public record ProposalDetails(ProposalSummary proposal, Draft draft, Totals totals, String publicPath,
                                  List<ProposalVersionView> versions, List<ProposalEventView> events, @Nullable Integer decidedVersion,
                                  @Nullable String decisionName, @Nullable String decisionNote, long version) {
    }

    /** What the customer sees on the public page. */
    public record PublicProposal(Snapshot snapshot, ProposalStatus status, boolean expired, boolean canDecide,
                                 @Nullable Integer decidedVersion, @Nullable String decisionName, @Nullable Instant decidedAt) {
    }

    public record CreateProposal(@NotNull UUID leadId, @Nullable UUID dealId, @NotBlank @Size(max = 200) String title,
                                 @Nullable @Size(min = 3, max = 3) String currency, @Nullable Draft draft) {
    }

    public record SaveProposal(@NotBlank @Size(max = 200) String title, @Nullable UUID dealId,
                               @Nullable @Size(min = 3, max = 3) String currency, @Valid @NotNull Draft draft,
                               @Nullable Long version) {
    }

    public record Decision(@Positive int versionNo, @NotBlank @Size(max = 120) String name, @Nullable @Size(max = 2000) String note) {
    }

    public record BrandingView(@Nullable @Size(max = 200) String companyName, @Nullable @Size(max = 500) String address,
                               @Nullable @Size(max = 50) String taxNumber, @Nullable @Size(max = 200) String email,
                               @Nullable @Size(max = 50) String phone, @Nullable @Size(max = 200) String website,
                               @Nullable @Pattern(regexp = "^#[0-9a-fA-F]{6}$") String accentColor,
                               @Nullable @Size(max = 1000) String footerText, @Nullable @Size(max = 10000) String defaultTerms,
                               @Nullable @DecimalMin("0") @DecimalMax("100") BigDecimal defaultVatRate) {
    }
}
