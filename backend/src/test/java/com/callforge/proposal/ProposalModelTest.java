package com.callforge.proposal;

import com.callforge.proposal.ProposalModel.Draft;
import com.callforge.proposal.ProposalModel.Item;
import com.callforge.proposal.ProposalModel.Totals;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ProposalModelTest {

    private static Item item(String qty, String price, String vat, String discount) {
        return new Item("x", null, new BigDecimal(qty), "db", new BigDecimal(price), new BigDecimal(vat),
                discount == null ? null : new BigDecimal(discount));
    }

    @Test
    void sumsLinesAndVat() {
        // The spec's sample: 80 000 + 120 000 + 100 000 − 50 000 = 250 000 net.
        Totals t = ProposalModel.compute(new Draft(null, List.of(item("1", "80000", "27", null),
                item("1", "120000", "27", null), item("1", "100000", "27", null)), new BigDecimal("50000"), null, null));
        assertThat(t.subtotal()).isEqualByComparingTo("300000");
        assertThat(t.net()).isEqualByComparingTo("250000");
        assertThat(t.vatTotal()).isEqualByComparingTo("67500");
        assertThat(t.gross()).isEqualByComparingTo("317500");
    }

    @Test
    void spreadsTheProposalDiscountOverVatRates() {
        Totals t = ProposalModel.compute(new Draft(null, List.of(item("2", "50", "27", "10"), item("1", "100", "0", null)),
                new BigDecimal("19"), null, null));
        // Lines: 100 − 10% = 90 at 27%, 100 at 0%; subtotal 190, discount 19 → net 171 (90% of each line).
        assertThat(t.lines().getFirst().net()).isEqualByComparingTo("90");
        assertThat(t.net()).isEqualByComparingTo("171");
        assertThat(t.vat()).hasSize(2);
        assertThat(t.vat().stream().filter(v -> v.rate().compareTo(BigDecimal.valueOf(27)) == 0).findFirst().orElseThrow().base())
                .isEqualByComparingTo("81");
        assertThat(t.vatTotal()).isEqualByComparingTo("21.87");
        assertThat(t.gross()).isEqualByComparingTo("192.87");
    }

    @Test
    void discountNeverExceedsTheSubtotal() {
        Totals t = ProposalModel.compute(new Draft(null, List.of(item("1", "100", "27", null)), new BigDecimal("500"), null, null));
        assertThat(t.net()).isEqualByComparingTo("0");
        assertThat(t.gross()).isEqualByComparingTo("0");
    }
}
