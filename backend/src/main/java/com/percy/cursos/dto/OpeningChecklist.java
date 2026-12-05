package com.percy.cursos.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

public record OpeningChecklist(BigDecimal suggestedOpeningFloat, BigDecimal openingTolerance,
        PreviousShift previousShift, List<String> warnings) {
    public record PreviousShift(Integer id, LocalDateTime closedAt, String cashierName, BigDecimal countedCash) {}
}
