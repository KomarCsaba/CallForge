package com.callforge.proposal;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.jspecify.annotations.Nullable;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Proposal content and the money arithmetic shared by drafts, versions and PDFs. */
public final class ProposalModel {

    private ProposalModel() {
    }

    public record Item(@NotBlank @Size(max = 200) String name, @Nullable @Size(max = 2000) String description,
                       @NotNull @DecimalMin("0") BigDecimal quantity, @Nullable @Size(max = 20) String unit,
                       @NotNull @DecimalMin("0") BigDecimal unitPrice,
                       @NotNull @DecimalMin("0") @DecimalMax("100") BigDecimal vatRate,
                       @Nullable @DecimalMin("0") @DecimalMax("100") BigDecimal discountPercent) {
    }

    public record Draft(@Nullable @Size(max = 5000) String intro, @Valid @NotNull @Size(max = 100) List<Item> items,
                        @Nullable @DecimalMin("0") BigDecimal discountAmount, @Nullable @Size(max = 10000) String terms,
                        @Nullable LocalDate validUntil) {
    }

    public record LineTotal(Item item, BigDecimal amount, BigDecimal discount, BigDecimal net) {
    }

    public record VatLine(BigDecimal rate, BigDecimal base, BigDecimal vat) {
    }

    public record Totals(List<LineTotal> lines, BigDecimal subtotal, BigDecimal discount, BigDecimal net,
                         List<VatLine> vat, BigDecimal vatTotal, BigDecimal gross) {
    }

    public record Party(@Nullable String name, @Nullable String address, @Nullable String taxNumber, @Nullable String email,
                        @Nullable String phone, @Nullable String website, @Nullable String contactName) {
    }

    /** Everything needed to show or print a sent version, frozen at sending time. */
    public record Snapshot(String number, String title, int versionNo, Instant issuedAt, @Nullable LocalDate validUntil,
                           String currency, String locale, Party issuer, Party customer, @Nullable String intro,
                           Totals totals, @Nullable String terms, @Nullable String accentColor, @Nullable String footerText) {
    }

    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    private static BigDecimal money(BigDecimal value) {
        return value.setScale(2, RoundingMode.HALF_UP);
    }

    /**
     * Line net = quantity × unit price − line discount. The proposal-level discount is taken off the
     * subtotal and spread over the lines in proportion to their net, so VAT is charged on what the
     * customer actually pays.
     */
    public static Totals compute(Draft draft) {
        List<LineTotal> lines = new ArrayList<>();
        BigDecimal subtotal = BigDecimal.ZERO;
        for (Item item : draft.items()) {
            BigDecimal amount = money(item.quantity().multiply(item.unitPrice()));
            BigDecimal percent = item.discountPercent() == null ? BigDecimal.ZERO : item.discountPercent();
            BigDecimal discount = money(amount.multiply(percent).divide(HUNDRED, 10, RoundingMode.HALF_UP));
            BigDecimal net = amount.subtract(discount);
            lines.add(new LineTotal(item, amount, discount, net));
            subtotal = subtotal.add(net);
        }
        BigDecimal discount = draft.discountAmount() == null ? BigDecimal.ZERO : money(draft.discountAmount().min(subtotal));
        BigDecimal net = subtotal.subtract(discount);

        Map<BigDecimal, BigDecimal> baseByRate = new TreeMap<>();
        for (LineTotal line : lines) {
            BigDecimal share = subtotal.signum() == 0 ? BigDecimal.ZERO
                    : line.net().multiply(net).divide(subtotal, 10, RoundingMode.HALF_UP);
            baseByRate.merge(line.item().vatRate().stripTrailingZeros(), share, BigDecimal::add);
        }
        List<VatLine> vat = new ArrayList<>();
        BigDecimal vatTotal = BigDecimal.ZERO;
        for (var e : baseByRate.entrySet()) {
            BigDecimal base = money(e.getValue());
            BigDecimal amount = money(e.getValue().multiply(e.getKey()).divide(HUNDRED, 10, RoundingMode.HALF_UP));
            vat.add(new VatLine(e.getKey(), base, amount));
            vatTotal = vatTotal.add(amount);
        }
        return new Totals(lines, money(subtotal), discount, money(net), vat, vatTotal, money(net.add(vatTotal)));
    }
}
