package com.percy.cursos.dto;

import java.math.BigDecimal;
import java.util.List;

/**
 * Carga inicial pública del kiosco QR para una mesa física:
 * información de la mesa, estado de su sesión, categorías/productos y canales Yape/Plin habilitados.
 */
public record PublicKioskMenuResponse(
        Integer tableId,
        String tableNumber,
        Integer capacity,
        String tableStatus,
        boolean qrEnabled,
        Integer activeSessionId,
        String sessionStatus,
        String assignedWaiterName,
        List<CategoryItem> categories,
        List<ProductItem> products,
        List<PublicPaymentMethodResponse> paymentMethods) {

    public record CategoryItem(Integer id, String name, String description, String station) {}

    public record ProductItem(
            Integer id,
            Integer categoryId,
            String name,
            BigDecimal price,
            Integer stock) {}
}
