package com.percy.cursos.dto;

import java.time.LocalDateTime;

/**
 * Estado resumido de una sesión de mesa para la bolsa de mozos y mapa del salón.
 */
public record TableSessionResponse(
        Integer id,
        Integer tableId,
        String tableNumber,
        Integer assignedWaiterId,
        String assignedWaiterName,
        String assignedWaiterUsername,
        String status,
        LocalDateTime openedAt,
        LocalDateTime claimedAt,
        long waitingMinutes,
        int pendingQrOrdersCount,
        boolean hasOpenPosOrder,
        Integer reservationId,
        String reservationCode) {}
