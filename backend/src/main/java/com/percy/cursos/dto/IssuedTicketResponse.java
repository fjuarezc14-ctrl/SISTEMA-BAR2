package com.percy.cursos.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * Ticket QR emitido en puerta o preventa.
 */
public record IssuedTicketResponse(
        Integer id,
        Integer eventId,
        String eventName,
        String tierName,
        BigDecimal price,
        String ticketCode,
        String qrToken,
        String attendeeName,
        String attendeeDni,
        String status,
        LocalDateTime issuedAt,
        LocalDateTime usedAt,
        String scannedByName) {}
