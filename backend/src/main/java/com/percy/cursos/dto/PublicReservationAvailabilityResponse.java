package com.percy.cursos.dto;

import java.math.BigDecimal;
import com.percy.cursos.model.*;
import java.util.List;

/**
 * Disponibilidad pública de zonas y mesas para una fecha/hora y reglas del local.
 */
public record PublicReservationAvailabilityResponse(
        String requestedDateTime,
        boolean dateBlocked,
        String blockReason,
        EventNotice eventNotice,
        PolicySummary policy,
        List<ZoneAvailability> zones,
        List<AvailableTable> tables) {

    public record EventNotice(
            Integer eventId,
            String eventName,
            String startTime,
            BigDecimal startingCoverPrice) {}

    public record PolicySummary(
            Integer autoConfirmMaxPartySize,
            Integer maxPartySize,
            Integer defaultGraceMinutes,
            String defaultPricingNotice,
            String dressCodeText,
            String entryRulesText,
            String birthdayPerkText,
            List<String> openDays,
            String openingTime,
            String arrivalCutoffTime,
            String noShowPolicyText,
            String whatsappContactPhone,
            String bookingCutoffTime,
            Integer paymentHoldMinutes,
            Integer refundDeadlineHours,
            Integer doorToleranceMinutes) {}

    public record ZoneAvailability(
            Integer id,
            String name,
            String icon,
            String description,
            BigDecimal minConsumption,
            boolean requiresApproval,
            boolean available,
            String blockedReason,
            int maxAvailableCapacity,
            PaymentMode paymentMode,
            DepositType depositType,
            BigDecimal depositValue,
            BigDecimal tablePrice,
            PaymentKind paymentKind,
            BigDecimal checkoutAmount) {}

    public record AvailableTable(
            Integer id,
            String tableNumber,
            Integer capacity,
            Integer maxCapacity,
            String zoneName,
            boolean available) {}
}
