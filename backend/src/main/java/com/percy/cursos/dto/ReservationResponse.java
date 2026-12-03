package com.percy.cursos.dto;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Pase digital de reserva y detalle nominal de check-in para puerta.
 */
public record ReservationResponse(
        Integer id,
        String reservationCode,
        String qrToken,
        String contactName,
        String contactPhone,
        LocalDateTime reservationDateTime,
        Integer partySize,
        Integer mesaId,
        String tableNumber,
        String zonePreference,
        String notes,
        String status,
        Integer graceMinutes,
        int checkedInCount,
        LocalDateTime createdAt,
        List<GuestView> guests) {

    public record GuestView(
            Integer id,
            String guestName,
            String documentNumber,
            boolean isHost,
            boolean checkedIn,
            LocalDateTime checkedInAt) {}
}
