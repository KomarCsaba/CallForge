package com.callforge.calling;

import com.callforge.lead.LeadStatus;

import java.util.LinkedHashMap;
import java.util.Map;

/** The out-of-the-box outcome set; every workspace gets its own editable copy. */
final class DefaultOutcomes {

    private DefaultOutcomes() {
    }

    static Map<String, OutcomeDefinition> all() {
        Map<String, OutcomeDefinition> m = new LinkedHashMap<>();
        //                                        labelHu, labelEn, reached, positive, final, callback, suppress, invalid, status, key, order
        m.put("INTERESTED", d("Érdeklődik", "Interested", true, true, true, false, false, false, LeadStatus.INTERESTED, "1", 10));
        m.put("NOT_INTERESTED", d("Nem érdekli", "Not interested", true, false, true, false, false, false, LeadStatus.LOST, "2", 20));
        m.put("NO_ANSWER", d("Nem vette fel", "No answer", false, false, false, false, false, false, null, "3", 30));
        m.put("CALLBACK", d("Visszahívás szükséges", "Call back", true, false, false, true, false, false, LeadStatus.CONTACTED, "4", 40));
        m.put("PROPOSAL_REQUESTED", d("Ajánlatot kér", "Requested a proposal", true, true, true, false, false, false, LeadStatus.PROPOSAL_REQUESTED, "5", 50));
        m.put("WRONG_NUMBER", d("Hibás telefonszám", "Wrong number", false, false, true, false, false, true, null, "6", 60));
        m.put("HAS_PROVIDER", d("Már van szolgáltatója", "Already has a provider", true, false, true, false, false, false, LeadStatus.LOST, "7", 70));
        m.put("DO_NOT_CALL", d("Ne keressük többet", "Do not call again", true, false, true, false, true, false, LeadStatus.DISQUALIFIED, "8", 80));
        m.put("NOT_DECISION_MAKER", d("Nem döntéshozó", "Not the decision maker", true, false, false, false, false, false, LeadStatus.CONTACTED, "9", 90));
        m.put("WON", d("Sikeres üzlet", "Deal won", true, true, true, false, false, false, LeadStatus.WON, "0", 100));
        return m;
    }

    private static OutcomeDefinition d(String hu, String en, boolean reached, boolean positive, boolean finalOutcome,
                                       boolean callback, boolean suppress, boolean invalid, LeadStatus status,
                                       String hotkey, int order) {
        return new OutcomeDefinition(hu, en, reached, positive, finalOutcome, callback, suppress, invalid, status,
                hotkey, order, true);
    }
}
