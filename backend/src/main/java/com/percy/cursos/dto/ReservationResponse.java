package com.percy.cursos.dto;

import java.math.BigDecimal;
import com.percy.cursos.model.*;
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
        LocalDateTime arrivalDeadline,
        Integer partySize,
        Integer mesaId,
        String tableNumber,
        List<AssignedTableView> assignedTables,
        String zonePreference,
        String occasion,
        BigDecimal minConsumption,
        BigDecimal coverPricePerPerson,
        String notes,
        String status,
        Integer graceMinutes,
        String openingTime,
        String arrivalCutoffTime,
        String noShowPolicyText,
        String dressCodeText,
        String entryRulesText,
        int checkedInCount,
        LocalDateTime createdAt,
        BigDecimal amountDue,
        BigDecimal amountPaid,
        BigDecimal balance,
        BigDecimal checkoutAmount,
        PaymentKind paymentKind,
        ReservationPaymentStatus paymentStatus,
        LocalDateTime paidAt,
        LocalDateTime paymentExpiresAt,
        Integer refundDeadlineHours,
        String checkoutToken,
        String paymentChannel,
        LocalDateTime receiptUploadedAt,
        String paymentRejection,
        boolean receiptAvailable,
        List<GuestView> guests) {

    public record AssignedTableView(
            Integer id,
            String tableNumber,
            String zoneName) {}

    public record GuestView(
            Integer id,
            String guestName,
            String documentNumber,
            boolean isHost,
            boolean checkedIn,
            LocalDateTime checkedInAt) {}
}
