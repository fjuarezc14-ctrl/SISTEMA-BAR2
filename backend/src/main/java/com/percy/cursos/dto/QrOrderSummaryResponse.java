package com.percy.cursos.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * Vista operativa completa de una orden QR para Mozos y Caja (incluye URL segura del voucher).
 */
public record QrOrderSummaryResponse(
        Integer qrPaymentId,
        Integer orderId,
        Integer sessionId,
        Integer tableId,
        String tableNumber,
        String sessionStatus,
        Integer assignedWaiterId,
        String assignedWaiterName,
        String assignedWaiterUsername,
        String orderStatus,
        String paymentMode,
        String paymentStatus,
        String digitalChannel,
        BigDecimal totalAmount,
        BigDecimal reservationCredit,
        BigDecimal digitalAmount,
        BigDecimal cashAmount,
        BigDecimal cashReceived,
        String payerName,
        String operationCode,
        String receiptUrl,
        String collectedByName,
        String verifiedByName,
        String rejectionReason,
        LocalDateTime createdAt,
        long waitingMinutes,
        boolean requiresHandover,
        List<ItemSummary> items) {

    public record ItemSummary(
            String productName,
            Integer quantity,
            BigDecimal subtotal,
            String notes,
            String preparationStatus) {}
}
