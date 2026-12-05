package com.percy.cursos.util;

import java.math.BigDecimal;
import java.util.Map;
import java.util.Set;
import java.util.StringJoiner;
import com.percy.cursos.exception.BadRequestException;

public final class CashDenominations {
    private static final Set<String> VALUES = Set.of(
            "200", "100", "50", "20", "10", "5", "2", "1", "0.50", "0.20", "0.10");

    private CashDenominations() {}

    public record Count(BigDecimal total, String json) {}

    public static Count count(Map<String, BigDecimal> denominations) {
        BigDecimal total = BigDecimal.ZERO;
        StringJoiner json = new StringJoiner(",", "{", "}");
        for (var entry : denominations.entrySet()) {
            String denomination = entry.getKey();
            BigDecimal quantity = entry.getValue();
            if (!VALUES.contains(denomination) || quantity == null || quantity.signum() < 0
                    || quantity.compareTo(BigDecimal.valueOf(999999999)) > 0
                    || quantity.stripTrailingZeros().scale() > 0) {
                throw new BadRequestException("Revisa las denominaciones y cantidades del conteo.");
            }
            int units = quantity.intValueExact();
            total = total.add(new BigDecimal(denomination).multiply(BigDecimal.valueOf(units)));
            json.add("\"" + denomination + "\":" + units);
        }
        return new Count(total, json.toString());
    }
}
