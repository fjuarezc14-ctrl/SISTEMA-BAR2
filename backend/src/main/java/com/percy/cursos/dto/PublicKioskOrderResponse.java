package com.percy.cursos.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * Vista pública de una orden QR para seguimiento en el celular del comensal.
 */
public record PublicKioskOrderResponse(
        Integer orderId,
        Integer sessionId,
        String orderStatus,
        String paymentMode,
        String paymentStatus,
        String digitalChannel,
        BigDecimal totalAmount,
        BigDecimal digitalAmount,
        BigDecimal cashAmount,
        String assignedWaiterName,
        String rejectionReason,
        LocalDateTime createdAt,
        List<OrderItemView> items) {

    public record OrderItemView(
            String productName,
            Integer quantity,
            BigDecimal subtotal,
            String notes,
            String preparationStatus) {}
}
