package com.percy.cursos.dto;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * DTO de salida para consultar eventos de auditoría de Puerta.
 */
public record DoorAuditEventResponse(
        Integer id,
        String eventType,
        String operatorUsername,
        String operatorName,
        String action,
        Integer reservationId,
        String reason,
        LocalDate serviceDate,
        LocalDateTime createdAt) {}
