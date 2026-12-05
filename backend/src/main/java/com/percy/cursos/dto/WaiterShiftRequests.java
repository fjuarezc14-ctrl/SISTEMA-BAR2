package com.percy.cursos.dto;

import java.math.BigDecimal;
import java.util.Map;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

public final class WaiterShiftRequests {
    private WaiterShiftRequests() {}

    public record Open(@PositiveOrZero @Digits(integer = 8, fraction = 2) BigDecimal openingFloat,
            @Size(max = 11) Map<String, BigDecimal> denominations) {}

    public record FloatGrant(@NotNull @Positive @Digits(integer = 8, fraction = 2) BigDecimal openingFloat,
            @Size(max = 11) Map<String, BigDecimal> denominations) {}

    public record Receive(@Size(max = 200) String note) {}

    public record ForceClose(@NotBlank @Size(max = 200) String reason,
            @NotBlank @Size(max = 30) String adminPin) {}

    public record Close(@NotNull @PositiveOrZero @Digits(integer = 8, fraction = 2) BigDecimal countedCash,
            @NotNull @Size(max = 11) Map<String, BigDecimal> denominations) {}
}
