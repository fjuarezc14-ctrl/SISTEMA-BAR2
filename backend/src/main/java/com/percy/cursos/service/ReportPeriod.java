package com.percy.cursos.service;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import com.percy.cursos.exception.BadRequestException;

public record ReportPeriod(LocalDateTime from, LocalDateTime to) {
    public static ReportPeriod parse(String from, String to) {
        LocalDateTime start;
        LocalDateTime end;
        try {
            start = from.length() == 10 ? LocalDate.parse(from).atStartOfDay() : LocalDateTime.parse(from);
            end = to.length() == 10 ? LocalDate.parse(to).plusDays(1).atStartOfDay() : LocalDateTime.parse(to);
        } catch (DateTimeException exception) {
            throw new BadRequestException("Ingresa fechas válidas en formato AAAA-MM-DD, con hora local opcional");
        }
        if (!start.isBefore(end)) {
            throw new BadRequestException("La fecha de inicio debe ser anterior al final del periodo");
        }
        return new ReportPeriod(start, end);
    }

    public LocalDate lastDate() {
        return to.minusNanos(1).toLocalDate();
    }
}
