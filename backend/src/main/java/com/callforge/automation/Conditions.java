package com.callforge.automation;

import com.callforge.automation.AutomationModel.Condition;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

/** Evaluates rule conditions against the facts of an event. All conditions must hold. */
final class Conditions {

    private Conditions() {
    }

    /** The conditions that do not hold (empty when the rule matches). */
    static List<Condition> failing(List<Condition> conditions, Map<String, ?> facts) {
        List<Condition> failed = new ArrayList<>();
        for (Condition c : conditions) {
            if (!holds(c, facts.get(c.field()))) failed.add(c);
        }
        return failed;
    }

    static boolean holds(Condition c, Object actual) {
        String a = actual == null ? null : actual.toString();
        String v = c.value() == null ? "" : c.value().trim();
        return switch (c.op()) {
            case IS_SET -> a != null && !a.isBlank();
            case IS_TRUE -> "true".equalsIgnoreCase(a);
            case IS_FALSE -> a == null || "false".equalsIgnoreCase(a);
            case EQUALS -> a != null && a.equalsIgnoreCase(v);
            case NOT_EQUALS -> a == null || !a.equalsIgnoreCase(v);
            case IN -> a != null && Arrays.stream(v.split(",")).map(String::trim).anyMatch(a::equalsIgnoreCase);
            case GREATER_THAN -> compare(a, v) > 0;
            case LESS_THAN -> a != null && compare(a, v) < 0;
        };
    }

    private static int compare(String a, String v) {
        if (a == null) return -1;
        try {
            return new BigDecimal(a).compareTo(new BigDecimal(v));
        } catch (NumberFormatException e) {
            return a.compareToIgnoreCase(v);
        }
    }
}
